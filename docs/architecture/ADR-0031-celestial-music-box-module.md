# ADR-0031：天体音乐盒作为可整体摘除的独立模块（宏开关 + 单向依赖）

- 状态：**模块已接入，随包制片已验证（2026-12-16）**。关闭开关和物理移除的完整验收仍待验证。
- 决策者：项目负责人（提出需求与"必须有宏开关"的硬要求）、Agent（模块边界与开关形态）
- 触发：负责人 2026-12-08 提出「天体音乐播放器」九条需求，并明确要求
  「整个功能需要有一个宏开关来实现启用/禁用，避免出现实现效果不佳时，
  功能实现文件太散与其他模块过耦合导致污染整个项目」
- 关联设计：[`design/celestial-music-box.md`](../design/celestial-music-box.md)（详细设计）
- 关联变更：[`changes/2026-12-08-celestial-music-box.md`](../changes/2026-12-08-celestial-music-box.md)
- 关联规则：[`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc) ·
  [`gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc) ·
  [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)

---

## 0. 一句话

天体音乐盒是一个**自成一体的模块**（`com.spacetraveler.musicbox` + `.adapter` + `.ui`），
由一个编译期常量 `MusicBoxFeature.ENABLED` 决定是否装配。
关掉它时：**不建实体、不注册平板 app、不跑帧推进、不读偏好、不写文件**，
其余运行时模块无须修改。2026-12-16 增加了构建期制片任务，物理移除模块还需处理 §2.5 的构建依赖。

---

## 1. 为什么需要这个 ADR

这个功能与项目已有模块的交叠面**异常宽**：

| 交叠对象 | 交叠方式 |
| --- | --- |
| 天文外观管线（`celestial/appearance`、`celestial/shading`） | 收藏时需要把 `PlanetAppearance` 烘焙成贴图与图标 |
| 天体几何表（`universe/SystemBodyTable`） | 判定"玩家是否在某颗天体附近" |
| 平板（`tablet/TabletShell`、`tablet/ui/TabletApps`） | 新增一个 app 入口与一页界面 |
| 抓握引擎（`interaction/GrabCatalog`、`GrabHold`） | 全息体、铃铛、中心模型三处新抓握部位 |
| 帧循环（`tablet/PortholeEditorHost.advance*`） | 每帧推进轨道、自转、音频同步 |
| 空间音频（PICO SDK `ObjectAudioComponent`） | 新引入的能力面 |
| 文件系统（MediaStore、`ACTION_OPEN_DOCUMENT`） | 新引入的权限与 IO 面 |
| 调试通道（`debug/command`） | 验收需要能不下真机就复现 |

按最朴素的做法（把这些代码就近塞进既有文件），一旦观感不达标，回退就要在 8 个模块里
逐处删代码 —— 这正是负责人要避免的"污染整个项目"。

---

## 2. 决策

### 2.1 模块边界：三个包，一个方向

```text
com.spacetraveler.musicbox/          纯 Kotlin 领域层（零 SDK、零 Android）
com.spacetraveler.musicbox.adapter/  SDK / Android 适配层（唯一 import com.pico.spatial.* 的地方）
com.spacetraveler.musicbox.ui/       Compose 界面（只认 adapter 暴露的只读状态 + 回调）
```

依赖方向严格单向：`ui → adapter → musicbox`，且 `musicbox` **不 import 任何上层**。
组合根（`tablet/PortholeEditorHost`）是唯一同时认识这三者与既有模块的地方。

### 2.2 宏开关：一个常量 + 一处装配

```kotlin
// musicbox/MusicBoxFeature.kt —— 整个功能唯一的开关
object MusicBoxFeature {
    const val ENABLED: Boolean = true
}
```

装配点只有三处，且**每处都是一行 `if`**：

| 位置 | 关闭时的行为 |
| --- | --- |
| `PortholeEditorHost` 的 `musicBox` 字段 | `null`；所有 `musicBox?.advance(...)` 变成空操作（Kotlin 空安全，不加分支） |
| `TabletApps.INSTALLED_TABLET_APPS` | 不含 `MUSIC_BOX`，平板首页不出现图标，`TabletShell` 的 `when` 分支不可达 |
| `DebugCommandParser` 的 `music` 动词 | 集中在 `MusicBoxFeature.ENABLED` 的守卫里返回"功能已禁用" |

**明确不做的事**（避免开关变成第二套架构）：

- ❌ 不做运行时热切换（那是配置项，不是宏开关；`ENABLED` 是 `const val`）
- ❌ 不做 `if (enabled)` 散布到领域层内部 —— 领域层只被装配层调用，它不需要知道自己被开关控制
- ❌ 不为"以后可能开回来"预留接口层

### 2.3 配置项与宏开关分开

「钢琴 / 琵琶」「画质档」「播放模式」是**配置**（玩家可改、持久化），
与宏开关是两件事：配置项在 `settings/MusicBoxSettings.kt`，宏开关只管"这个功能存不存在"。

### 2.4 组合根只加四行

```kotlin
// 1) 字段
private val musicBox: MusicBoxSystem? =
    if (MusicBoxFeature.ENABLED) MusicBoxSystem(context, this::sceneRootOrNull) else null

// 2) 帧推进（在既有 advance 序列里一行）
musicBox?.advance(frameSeconds, hands, eyeM, headForward)

// 3) 场景拆除
musicBox?.dispose()

// 4) 平板 app 打开（TabletShell 的 when 分支里一行）
TabletAppId.MUSIC_BOX -> host.openMusicBoxApp()
```

### 2.5 随包唱片的构建边界

**2026-12-16 已采用，Debug 和 Release 已验证。** 开发人员要求整张地球唱片随 APK 交付。为让制片工具与游戏使用相同的地球身份、容器格式和校验规则，[Gradle](../../app/build.gradle.kts) 在各变体编译 Kotlin 后运行 [BuildEarthRecord](../../tools/musicbox/BuildEarthRecord.java)，复用该变体的类。桌面端的图像编码依赖只由构建工具使用。

这样可以避免维护第二套文件格式，也无需首次启动时复制整张唱片。代价是每次从干净工作区构建都需要[曲目表](../../tools/musicbox/earth-tracks.tsv)中的原始文件。运行时的 `MusicBoxFeature.ENABLED` 不控制 Gradle 的资源生成。若整体移除模块，还需移除制片任务、生成资源注册和对应测试输入。此移除流程未验证。

玩家可见行为见[唱片设计 §5.6](../design/celestial-music-box.md#56-随包的地球示例唱片)，构建证据见[交付报告](../changes/2026-12-16-earth-record.md#4-验证)。

---

### 2.6 收藏、轨道与唱片的身份边界

**2026-12-16 已采用**。开发人员要求中子星与黑洞可以上轨且无法制片。用唱片文件 ID 表示所有轨道会迫使这两类天体生成空唱片，或让播放器无法恢复它们的位置。

`CollectedBody.orbitId` 统一提供轨道键。普通唱片沿用原有 ID，保持旧存档可读。特殊天体从收藏指纹派生独立键，轨道恢复不依赖显示名、唱片文件或音频会话。`CollectRules.canMakeRecord` 只读天体类别，供平板、文件校验与播放器共用。轨道键只能证明可放置，选片与播放各自检查制片资格。

取舍是播放器可同时存在有曲目和无曲目的轨道，调用方不能再将每一个轨道键传给音频加载器。规则见[唱片设计 §3.2](../design/celestial-music-box.md#32-收藏贴图与显示尺寸)，重启验证见[修改报告 §4](../changes/2026-12-16-musicbox-special-bodies-and-rings.md#4-验证)。

## 3. 备选方案与否决理由

| 方案 | 代价 | 否决理由 |
| --- | --- | --- |
| **A. 独立模块 + 编译期常量开关**（采用） | 组合根三处接线；需要自建 `MusicBoxSystem` 生命周期 | — |
| B. 塞进既有模块（收藏进 `universe`、UI 进 `tablet`、播放进 `hud`） | 零新目录 | 回退要在 8 个模块里删代码；`grab`、`frame`、`audio` 三处会被迫引入该模块的类型 |
| C. 独立 Gradle module | 构建配置改动、跨 module 循环依赖风险 | 本项目目前单 module；为一个功能改构建结构，收益只有"物理隔离"，而 `ENABLED=false` 已经拿到等价效果 |
| D. 运行时开关（偏好项控制装配） | 玩家可关 | 关不掉"代码仍在帧循环里"的成本；且会让"某台设备开着、某台关着"的行为分叉，验收无法收敛 |
| E. 只做 UI 不做 3D（先在平板里放个播放器） | 便宜 | 违反需求第 5、6 条（唱片机、铃铛是核心交互） |

---

## 4. 关掉开关后的验收判据（可执行）

| 判据 | 怎么验 |
| --- | --- |
| 平板首页没有"音乐盒"图标 | 截图 / `TabletHomeScreen` 的 `apps` 长度 |
| 没有任何 musicbox 实体被创建 | 启动日志里搜不到 `MUSICBOX:` 前缀 |
| 帧循环里没有该模块的耗时切片 | `perf` 读数里没有 `ST/musicBox` |
| 调试指令返回"功能已禁用" | `music status` 的回复 |
| **整体移除后工程仍可构建** | 同时移除模块、组合根接线和 §2.5 的构建依赖后验证 `:app:assembleDebug`，仅编译 Kotlin 无法覆盖资源生成 |

最后一条是真正的守门判据 —— 它同时证明"没有反向依赖"。

---

## 5. 后果

**正面**

- 运行时停用只需改一个常量，物理移除的范围见 §4。
- 新人（或下一次会话）能靠 `musicbox` 一个包读完整个功能，不需要在 8 个模块里拼图；
- 抓握、音频、文件三块新能力被关在适配层内，不会渗进领域层。

**负面 / 代价（明说）**

- 组合根多一个可选字段，所有调用点必须写成 `musicBox?.`（空安全，不会漏判）；
- 平板 app 目录多一个枚举项，`TabletShell` 的 `when` 必须穷举（编译器强制）；
- 这个模块**不能**复用 `hud/adapter` 里的程序化网格工具（`HudCelestialModelRig` 的 `MeshSoup`
  是私有的），需要自带一份最小网格构造 —— 这是刻意的：共享会让两个模块一起被删。

---

## 6. 相关

- 详细设计（几何、数值、状态机、文件格式）：[`design/celestial-music-box.md`](../design/celestial-music-box.md)
- 变更报告：[`changes/2026-12-08-celestial-music-box.md`](../changes/2026-12-08-celestial-music-box.md)
- 空间音频 API 依据：`docs/knowledge-base/pico-spatial-runtime/`（`AudioResource` / `ObjectAudioComponent`）

## 7. 唱片与舱内物体共享抓握占用（2026-12-17）

**来源与状态**　开发人员要求重叠起抓有序，以下模块分工为 Agent 已实施的设计。

宿主通过 `GrabOwnerSnapshot` 保留既有持有者，读取 `MusicBoxSystem.activeGrabPartId()` 让乐器和唱片参与同帧占用。这样将唱片拿近平板时，平板不会中途抢走控制权。宿主只向唱片模块提供手和板的位姿及输入状态。轨道和实体两条松手路径共用 `HeldRecord.destination`，避免各自维护不同的回收规则。具体顺序与距离见[抓握规范](../design/grab-interaction.md)和[唱片设计](../design/celestial-music-box.md)。
