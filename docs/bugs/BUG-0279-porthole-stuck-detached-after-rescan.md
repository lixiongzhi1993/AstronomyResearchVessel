# BUG-0279：大舷窗只剩一层玻璃（不见星空）· 望远镜装到了房间中央

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-12（第八轮：真机复现「手绘窗掉墙无自愈路径」三扇整批掉墙，见 §8 第 8 行） |
| 状态 | **复现中（第 8 次，真机）** · 前七轮修复有效但**手绘窗掉墙无自愈路径**是结构性缺陷，待项目审查拍板 |
| 复现次数 | **8**（2026-12-05 用户报告；同日侧墙窗实测复现；2026-12-06 全功能测试冷启复现；2026-12-10 真机 ×3；2026-12-11 真机；**2026-12-12 真机**，见 §8 第 8 行） |
| 影响模块 | `window`（恢复 / 落面）、`room`（前墙选择）、`telescope`（墙面锚点）、`tablet`（宿主接线：恢复与前墙） |
| 回归锁 | `PortholeRestoreAttachmentTest`（10 例）、`PortholeRestoreWallMatchTest`（9 例）、`FrontWallChoiceTest`（4 例）、`TelescopeInstallPlacementTest` 的 `clampWallAnchorX` 3 例 |
| 相关文档 | [BUG-0255](BUG-0255-room-occluder-covers-convex-porthole.md)（同族：离墙窗被墙挡 / `墙=悬浮`）、[BUG-0030](BUG-0030-porthole-stuck-in-glass-on-return.md)（离墙窗两侧都是玻璃）、[BUG-0024](BUG-0024-porthole-backside-black.md)（窗面侧位） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「1.当前望远镜的窗口似乎没有贴墙，导致无法查看窗外星空，按照设计，望远镜必须贴墙放置；
> 2.当前大舷窗未透视窗外星空，是此舷窗没有贴墙，还是别的原因？3.用户的4个hud不见了；」

| 关键词 | 说明 |
| --- | --- |
| 大舷窗没透视窗外星空 / 只看到一层玻璃 / 窗里没有星星 | 整面墙那扇默认窗（注册表 #1） |
| 望远镜没有贴墙 / 望远镜摆在房间中间 / 装到床头板上 | 装配根落在玩家脚下附近，不在墙面上 |
| `墙=悬浮` | `porthole list` 的归属列：记录里没有宿主平面 |
| `DETACHED_GLASS` · `Portal=未挂` · `显示=玻璃` | 渲染侧对离墙窗的形态；`porthole side` 读数 |
| `PORTHOLE-RESTORE: …（悬浮 N）` · `planeId` · `reconcileHosts` | 代码侧称呼 |
| `bestWall` · `noseWall` · `SurfaceKind.FRONT` | 前墙选择的两个候选算子 |

**可观察的行为**：

- 冷启进 Stage 后，前墙位置画着那扇整墙窗，但窗里是**玻璃（淡雾）**，看不到星空；
  `porthole list` 写 `墙=悬浮`，`porthole side` 写 `显示=玻璃 Portal=未挂`，
  渲染日志写 `PORTHOLE-RENDER: 舷窗 id=1 窗面形态 -> DETACHED_GLASS`。
- 同一个存档里，望远镜被装在一面**离玩家约 0.66 m** 的平面上：
  `telescope status` 的 `装配根=(0.025, 0.000, 0.044)m 偏航=+30.1°`（几乎就在玩家脚下），
  于是"望远镜贴着的那面墙"不是玩家面前那面 6.55 m 宽的前墙，看不到它该看到的星空。

**不成立的行为**（用来排除误解）：

- 不是窗没建出来：`porthole list` 有 1 扇、`面可见=true`、`room carve` 也能挖孔。
- 不是没有星空可看：同一时刻 `PORTHOLE-SPACE: 天球跟眼` 正常、望远镜自己的取景里有 `星=143`。
- 不是 HUD 被代码隐藏：`hud status` 写 `面板=隐藏` 是上一轮调试脚本 `hud hide` 的遗留（见 §9），
  与本条两个症状无关。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`；真机同代码路径（未验） |
| 前置 | 曾保存过一扇舷窗（`porthole_layout` 存档里 `w=1;…` 那行**没有 `host=` 行**） |
| 步骤 | 1. 冷启进入宇宙场景 2. `porthole list` / `porthole side` 3. `telescope status` |
| 触发概率 | 必现（存档里的窗已经是 `host == null`） |

现场证据（修复前，2026-12-05 15:34）：

| 读数 | 值 |
| --- | --- |
| `PORTHOLE-RESTORE` | `已恢复 1 扇（悬浮 1）承载面=10` / `1 扇没匹配到原墙面（房间变了？）→ 转为悬浮` |
| `porthole list` | `#1 REAL 轮廓=4点 重心=(-0.452,0.099)m 墙=悬浮` |
| `porthole side` | `判定=房间侧 显示=玻璃 Portal=未挂` |
| `porthole_layout.xml` | `w=1;REAL;MEDIUM;BLACK;…`（**无 `host=` 行**）⇒ 悬浮状态本身被落盘 |
| `TELESCOPE-INSTALL` | `装配=(0.025, 0.000, 0.044) 偏航=+30.1°`（上一轮会话现场） |

## 3. 根因

### 3.1 根因 A：`planeId` 匹配失败一次 ⇒ 悬浮被落盘 ⇒ 此后永久悬浮（单独成立）

- `PortholeRegistryCodec.reconcileHosts` 只用 `planeId` 对齐墙面；
  `PlaneFrame.planeIdOf` 把**法线 + 平面偏移**量化到 1 cm 再哈希。
  模拟器的房间网格每次冷启都会重扫出**略有不同**的平面（本轮实测同一面墙：
  `origin=0.75,2.03,-3.31 平面=15881377` → 下一次 `origin=2.00,1.93,-4.20 平面=15434401`），
  于是 `planeId` 一变，窗就被判成"房间变了"。
- 判成悬浮后，`restorePortholesIfNeeded` 只把结果交给注册表，**没有任何"再挂回墙上"的路径**；
  而注册表变更会触发落盘，写 `encode` 时 `record.host == null` ⇒ **不写 `host=` 行**。
  从这一刻起，每次启动的输入都是"无宿主的窗"，`reconcileHosts` 连匹配的机会都没有。
- 离墙窗的渲染口径是 `DETACHED_GLASS`（`frameOfPorthole` 退回默认面 + `Portal` 不挂），
  所以玩家看到的是玻璃而不是星空 —— 症状与 BUG-0030 的"离墙窗两侧都是玻璃"一致。

### 3.2 根因 B：`SurfaceKind.FRONT` 会随"注册表是否为空"换成另一面墙（单独成立）

`sync()` 里选墙的口径是：

```kotlin
val wall = if (registry.snapshot().isEmpty()) {
    scan.noseWall() ?: scan.bestWall(...)   // 面积最大、朝向前方
} else {
    scan.bestWall(...)                       // 离玩家最近、且"在前方"
}
```

`bestWall` 的注释自己写明它服务的是"一扇 1.2 × 0.8 m 的小舷窗：要选离玩家最近的墙"，
它的首判据只是 `facingAngleDegrees / FACING_BUCKET_DEG` 的**粗分桶**，桶内取最近。
于是同一次运行里，只要"恢复出舷窗之后"再发生一次重扫（Stage 重建 / `room retry`），
`SurfaceKind.FRONT` 就可能从 6.55 m 的整面墙换成 0.66 m 外的一段（现场是床头板那种高度与语义都合格的平面），
`RoomSurfaceSet.first(FRONT)` 随之改变：

- 望远镜按 `surfaces.first(FRONT).frame` 安装 ⇒ 装到那一段上，读数就是"房间中央 + 偏航 30°"；
- 离墙窗的默认落面也是这个 FRONT ⇒ 窗跟着换墙。

旧注释声称"注册表非空时用 `bestWall`，否则每次启动都会把已有布置的宿主平面换到别的墙上"——
这条理由不成立：已有窗是按 `record.host.planeId` 落面的，`wall` 只决定哪一面被标成 FRONT。

### 3.3 根因 C：前墙兜底会把侧墙窗吸到前墙（2026-12-05 第二轮实测发现）
第一轮的 `attachFloatingToFrontWall` 对**所有** `host == null` 的窗只看"轮廓是否落在前墙矩形内"。
但 `anchor` / `outline` 是**某一面墙的平面坐标**，换一面墙解释就会整块挪位：

- 一扇原本挂**左墙**的整墙窗（左墙 4.54 × 3.40 m，窗轮廓 6.31 × 3.16 m，本来就超出墙边）
  在 `planeId` 失配后 `host = null`；
- 前墙 6.55 × 3.40 m，这个轮廓**恰好落在前墙矩形内** ⇒ 被兜底吸到前墙，
  等于把玩家挂在侧墙的窗挪到了前墙。

实测（2026-12-05 16:22，模拟器，注入不存在的平面 id 后冷启）：

```
PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 0 + 前墙兜底 1）
PORTHOLE-RESTORE: #1 REAL 轮廓=4点 重心=(-0.307,-0.033)m 墙=前墙(平面=16566481)
```

这违反 `reconcileHosts` 的既有口径"绝不挪到另一面墙"。所以侧墙窗需要单独的找回路径（根因 A 的
侧墙版本），前墙兜底必须收窄到"坐标确实属于前墙"的窗。

### 3.4 根因 D（2026-12-10 真机，新形态）：窗比墙宽 ⇒ 边缘悬空、"舷窗未贴合墙壁"

现场（PICO Space B3110，房间只扫到 **一面可承载墙 1.14 × 2.23 m**）：

```
MESH-SCAN: wall@-2.14,1.11,-2.33 n=(0.10,-0.01,1.00) WALL(mesh) 1.14x2.23 m
PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 1，重新吸附 0 = 按存档墙 0 + 前墙兜底 0）
PORTHOLE-RESTORE: 1 扇没匹配到原墙面（房间变了 / 轮廓出墙）→ 转为悬浮
porthole list → #1 REAL 轮廓=6点 重心=(-0.156,-0.000)m 墙=悬浮
porthole_layout.xml → w=1;REAL;MEDIUM;BLACK;-0.15554914;-3.2E-9（**没有 host= 行**）
                    → out=6; x∈[-1.098, +0.622]（宽 1.72 m）、y∈[-0.549, +1.098]（高 1.65 m）
```

**量化根因**：存档窗 1.72 m 宽，本次唯一那面墙 1.14 m 宽。

1. 存档里 `host == null`（上一轮已把"悬浮"落盘，见 §3.1），所以只有 `attachFloatingToFrontWall` 一条路；
2. 它判 `footprintFits`：容许范围 `halfWidth + 0.20 = 0.57 + 0.20 = 0.77 m`，
   而轮廓最左点 **−1.098 m** ⇒ 判"出墙"，**保持悬浮**（这是 §3.3 有意为之的保守口径）；
3. 渲染侧 `frameOfPorthole` 对 `host == null` 退回 `defaultFrame`（前墙平面），
   于是这扇 1.72 m 宽的窗被画在 1.14 m 宽的墙上，**左右各伸出 29 cm 悬在空中**；
4. `Portal` 不挂 ⇒ 窗内只剩玻璃（与前几轮同一条链路）。

用户原话：「舷窗未贴合墙壁」，以及「建议增加前后舷窗」。

**为什么本轮的修复拦不住**：现有两条自愈（按 id / 按存档尺寸）都以"**不会让窗挪位置**"为前提；
一旦窗**本身比墙大**，任何"原地吸附"都会让边缘留在墙外。缺的是一条"按当前墙尺寸重铺"的路径
（也缺"玩家自己画的小窗 vs 自动铺的整墙窗"的区分）。

   120|## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `attachFloatingToFrontWall(before, reconciled, frontSurface, slack=5 cm)`：只处理**坐标属于前墙**的 `host == null` 窗（存档无 `host` 行，或存档墙宽度与本次前墙相差 ≤ 5 cm），且**轮廓（无轮廓时用重心）全部落在前墙矩形内**才写回 `host = 前墙面`；位置保持原样 | `window/render/PortholePlaneFrames.kt` |
| 2 | 恢复流程接上它，并把"重新吸附"拆成日志两项（`按存档墙 N + 前墙兜底 M`） | `tablet/PortholeEditorHost.restorePortholesIfNeeded` |
| 3 | 选墙口径改为**一律** `noseWall() ?: bestWall(...)`，删掉"注册表非空 ⇒ `bestWall`"的分支，并抽成 `RoomScan.chooseFrontWall`（纯函数） | `room/FrontWallChoice.kt`、`tablet/PortholeEditorHost.sync` |
| 4 | 新增纯函数 `attachFloatingToStoredWall(before, reconciled, surfaces)`：对"原来有 `host`、本次 `planeId` 对不上"的窗，用存档半宽 + 半高找**唯一**尺寸一致的墙（±5 cm），轮廓仍在该墙矩形内才吸回；多面命中记 `ambiguousIds`、不吸 | `window/render/PortholePlaneFrames.kt` |
| 5 | 恢复顺序改为 `reconcileHosts` → `attachFloatingToStoredWall`（侧墙 / 后墙）→ `attachFloatingToFrontWall`（前墙兜底） | `tablet/PortholeEditorHost.restorePortholesIfNeeded` |
| 6 | 望远镜墙面锚点夹取抽成 `TelescopeInstallPlacement.clampWallAnchorX`（纯函数），适配层只调用 | `telescope/TelescopeInstallPlacement.kt`、`telescope/adapter/TelescopeInstallationRig.kt` |
| 7 | **2026-12-06**：轮廓出墙容差从 5 cm 拆成独立常量 `FOOTPRINT_OVERFLOW_SLACK_M = 0.20 m`（宽度匹配仍用 `DEFAULT_WALL_SLACK_M = 5 cm`），吸收前墙层高 19 cm 级漂移；新增 2 条 JVM 用例（7.5 cm 超出必须吸附 / 30 cm 推出必须悬浮） | `window/render/PortholePlaneFrames.kt`、`PortholeRestoreAttachmentTest` |

**不变式**（修复后必须一直成立）：

> 一扇 `host == null` 的舷窗，若它**原先挂在前墙**（存档无 `host` 行，或存档墙宽度与本次前墙相差 ≤ 5 cm），
> 且轮廓整体落在本次扫描前墙的矩形内（含 5 cm 容差），恢复后必须 `host != null`，
> 且 `anchor` / `outline` 与恢复前逐字节相同；轮廓出墙的窗必须保持 `host == null`。
> 一扇**原先挂在侧墙 / 后墙**的窗，只有本次扫描里**恰好一面**墙的尺寸与存档一致、且轮廓落在该墙矩形内，
> 才能被吸回那面墙；**任何情况下都不许把它吸到前墙**（`anchor` / `outline` 是另一面墙的平面坐标）。
> `SurfaceKind.FRONT` 只由 `chooseFrontWall()` 决定，与注册表是否为空无关。

判据：`PortholeRestoreAttachmentTest` 10 例 + `PortholeRestoreWallMatchTest` 9 例 +
`FrontWallChoiceTest` 4 例 + `TelescopeInstallPlacementTest` 的锚点夹取 3 例。
`PortholeRestoreWallMatchTest` 的「轮廓出墙的侧墙窗 两道自愈都不吸」是两道函数的**组合锁**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `PortholeRestoreAttachmentTest` 8 例全过（含"出墙不吸附""只重心在内也不吸附""5 cm 贴边"） | `模拟器已验证`（JVM） |
| 修复后冷启恢复 | `PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附回前墙 1）` + `#1 REAL … 墙=前墙(平面=15434401)` | `模拟器已验证` |
| 第三轮复现 + 修复后冷启（2026-12-06） | 修复前 `已恢复 1 扇（悬浮 1 …）` + `porthole side 显示=玻璃 Portal=未挂`；修复后 `已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 0 + 前墙兜底 1）` + `PORTHOLE-RENDER … -> UNIVERSE` + `porthole side 显示=星空 面=星空 Portal=开` | `模拟器已验证` |
| 渲染形态 | `PORTHOLE-RENDER: 舷窗 id=1 窗面形态 -> **UNIVERSE**`（修复前 `DETACHED_GLASS`） | `模拟器已验证` |
| 窗面读数 | `porthole side` → `显示=星空 面=星空 面可见=true Portal=开` | `模拟器已验证` |
| 挖孔 | `舷窗挖孔区 窗=1（吸附=1 离墙=0不挖） 望远镜=1 合计=2` → `挖掉三角形=3475` | `模拟器已验证` |
| 望远镜贴墙 | `装配=(0.340, 0.000, -3.730) 偏航=-5.20° 窗心=(0.396, 1.226, -4.348)`，前墙 `origin=2.00,1.93,-4.20 n=-0.09,0,1.00 6.55x3.21` ⇒ 窗心离面 < 5 mm | `模拟器已验证` |
| 前墙不再随注册表切换 | 恢复出舷窗之后再 `room retry`（注册表非空）：`EDITOR-HOST: 就绪 墙=…平面=15434401` 与恢复前同一面，舷窗仍 `墙=前墙(平面=15434401)` | `模拟器已验证` |
| 存档自愈 | `porthole_layout.xml` 重新落盘后含 `host=15434401;3.2756143;1.6039953` ⇒ 下次启动按 id 直接命中 | `模拟器已验证` |
| 第二次冷启（平面 id 又变了） | 15:56 冷启：平面 `15434401 → 15762102`，`PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附回前墙 1）`、`#1 … 墙=前墙(平面=15762102)`、`porthole side` 仍 `显示=星空 Portal=开` | `模拟器已验证` |
| 望远镜窗内星空（Portal 一侧） | 同一次冷启：`TELESCOPE-INSTALL: 墙=6.55x3.21 m`、`窗心=(-0.091, 1.226, -4.365)`、`Portal 已挂上（allowClipping=false）`、`TELESCOPE: 安装完成 关节=就位 Portal=true 窗框=true` ⇒ 望远镜窗不是"贴墙失败"，球冠内的宇宙世界已挂上 | `模拟器已验证` |
| 侧墙正路径（第二轮，平面 id 注入） | 虚拟小窗挂左墙（平面 `18558621`），注入 `host=99900001` 后冷启：`已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 1 + 前墙兜底 0）`、`#2 按存档墙面尺寸找回 → 左墙(平面=18558621)`、`porthole list 墙=左墙`；修复根因 C 之后用 `99900005` 复验同样通过（16:34） | `模拟器已验证` |
| 侧墙负路径（第二轮） | REAL 整墙窗挂左墙（轮廓 ±3.16 m > 左墙半宽 2.27 m），注入 `99900003`：`悬浮 1`、`#1 … 墙=悬浮`、`porthole side 显示=玻璃 Portal=未挂` ⇒ 轮廓出墙不吸（宁留玻璃） | `模拟器已验证` |
| 修复前对照（第二轮） | 同一布置、未修复的包：`按存档墙 0 + 前墙兜底 1`、`#1 … 墙=前墙` ⇒ 根因 C 可复现 | `模拟器已验证` |
| 前墙按尺寸找回（第二轮） | 前墙窗注入 `99900004`：`按存档墙 1 → 前墙(平面=16566481)`，`重心=(-0.307,-0.033)` 与存档一致 | `模拟器已验证` |
| 正常冷启 / 前墙稳定（第二轮） | 正常冷启 `按存档墙 0 + 前墙兜底 0`、`porthole side 显示=星空 Portal=开`；随后 `room retry` 仍 `FRONT#16566481 … 6.55x3.40 m` | `模拟器已验证` |
| 望远镜锚点夹取（第二轮） | `TELESCOPE-INSTALL: 墙=6.55x3.40 m 锚点x=-1.051 m`、`r=0.809m（限1.10）`、`Portal 已挂上` ⇒ 未退到墙心 | `模拟器已验证` |
| 全量单测（第二轮） | 569 套 / 5 401 例 / 0 失败 / 1 skipped | `模拟器已验证`（JVM） |
| `bestWall` 兜底分支 | **模拟器不可构造**（需要全屋墙高 1.75–1.8 m 的房间；模拟器与演示房间都有大墙）；JVM `FrontWallChoiceTest` 用 1.76 m 高的墙覆盖 | `未验证`（设备端） |
| 修复后真机重铺（2026-12-10 04:08，PB3110MGLB140225B） | 注入 v1 存档（单扇 5.00 × 3.00 m，无 `host=`）后冷启：`PORTHOLE-RESTORE: #1 自动整墙窗 5.00x3.00 m 放不进本次任何墙面（前墙 4.17x2.68 m）→ 丢弃，按当前墙重铺` → `已恢复 0 扇` → `DEFAULT-PORTHOLE: 前墙整墙窗 已装上（标点几何）id=3 面=FRONT#18561466 … 4.17x2.68 m` → `REAR-VIEWPORT: 本次扫描没有后墙 → 跳过后舷窗`；随后 `porthole list` = `#3 REAL 轮廓=5点 重心=(-0.338,0.092)m 墙=前墙(平面=18561466)`、`porthole side` = `显示=星空 Portal=开`，落盘含 `auto=1` 与 `host=18561466;2.086146;1.3379309` | `真机已验证` |
| 修复后真机正常存档 | 同一台机、正常存档（窗本就装得下）：`已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 0 + 前墙兜底 1）`，窗仍贴合前墙，未被误删 | `真机已验证` |

**未验证的部分**：

- **舷窗像素 A/B**：模拟器 `screencap` 拿不到空间层（KB C20），`shot.py` 连拍三帧均值 99.8、
  藏掉平板与默认窗口面板后完全不变 ⇒ 窗内星空只能靠 `PORTHOLE-RENDER` / `porthole side`
  两条内部读数判定，人眼观感待用户在真机确认。
- 真机房间扫描的平面漂移量：本轮 0.75 m / 0.9 m 的偏移是模拟器合成房间的数；
  真机若漂移更小，这条修复多半不会触发（但几何兜底仍成立）。
- **HUD 消失不是代码缺陷**：`hudPanelHidden` 只在内存里，来源是上一轮调试脚本的 `hud hide`；
  重启后 `hud status` 恢复 `实体=4/4`、`光标=显示`，本轮未改 HUD 代码。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.window.render.PortholeRestoreAttachmentTest" --tests "com.spacetraveler.window.render.PortholeRestoreWallMatchTest" --tests "com.spacetraveler.room.FrontWallChoiceTest" --tests "com.spacetraveler.telescope.TelescopeInstallPlacementTest"
```

日志判据（无法 JVM 化）：

- 冷启：`PORTHOLE-RESTORE: 已恢复 N 扇（悬浮 M，重新吸附 K = 按存档墙 A + 前墙兜底 B）`，
  且 `K = A + B`；`M + K` 等于"存档里 `host == null` 的扇数"。
- 写 `按存档墙 A` 时，每扇都必须有一行 `#id 按存档墙面尺寸找回 → <方位>(平面=…)`，
  方位必须与存档 `host` 的尺寸匹配的那面墙一致；**不许出现侧墙窗被 `前墙兜底` 吸走**。
- 多面墙尺寸相同时必须看到 `A 扇存档尺寸同时对上多面墙（id=…）→ 保持悬浮（不猜哪面墙）`。
- `PORTHOLE-RENDER: 舷窗 id=N 窗面形态` 必须是 `UNIVERSE`（吸附窗）或 `GLASS`（真正的离墙窗），
  不允许"该吸附的窗"停在 `DETACHED_GLASS`。
- `porthole side` 对吸附窗必须 `Portal=开` 且 `显示=星空`。
- 恢复之后再 `room retry`：`EDITOR-HOST: 就绪 墙=…` 的 `平面=` 必须与第一次相同。
- 望远镜：`TELESCOPE-INSTALL: 装配=…` 的 `装配根` 到 `窗心` 的水平距离应等于
  `TelescopeMountScale.apertureDistanceM`，且 `窗心` 到 `EDITOR-HOST: 就绪 墙=` 那面墙的
  离面距离 < 5 mm。
- **（第 4 次起）窗比墙宽**：`porthole list` 里任何一扇窗的 `墙=` 都不得是 `悬浮` 而把它画在墙上；
  判据 = `ROOM-SURFACE: FRONT#…  W × H m` 的 `W` / `H` 与该窗轮廓的外接宽高相比，
  若轮廓超出墙面，日志必须出现一条自愈/重铺记录（本轮修法落地后补确切日志串），
  且 `porthole side` 必须是 `显示=星空 Portal=开`。**不许**出现"窗画在墙上但轮廓伸出墙外"的静默状态。

## 7. 踩坑教训

1. **"悬浮"不是一种状态，而是三件事叠在一起**：匹配失败、被落盘、没有修复路径。
   只修匹配（或只修渲染）都会留下"下一次启动又变回玻璃"。
2. **按量化哈希做平面身份，就必须有几何兜底**：`planeId` 对 1 cm 量化敏感，
   而房间扫描本身有厘米级以上漂移 ⇒ 任何"只认 id"的恢复都注定偶发失配。
   兜底判据要用"轮廓是否真的落在墙里"，而不是"再猜一个 id"。
3. **一个默认面的选择，会同时决定三件事**：默认窗落在哪、望远镜装在哪、离墙窗的挖孔挖哪。
   所以它不能依赖"注册表当前是不是空的"这种与几何无关的运行时状态。
4. 修复要能解释现场读数：`装配根≈玩家脚下` 这种读数只有"装到了另一面近墙"能解释，
   不能归因于"模型没加载"。
5. **"兜底"必须带上"来源约束"**：同一个 `host == null` 有两种完全不同的来源
   （从来就悬浮 / 原墙失配），它们的 `anchor` 坐标属于不同的平面。只按几何落点兜底，
   会把后者从原墙吸到默认面（本轮实测：侧墙窗跳到前墙）。凡是"多来源合流"的处理，
   先问一句"这两个来源的坐标是不是同一个坐标系"。

**如果只能留一句**：舷窗的归属不能只认一个会漂的 id —— 匹配失败时要用几何判据把它挂回去，
但"挂回哪一面墙"必须由**来源证据**（存档尺寸 / 坐标所属平面）决定，不能只看落点。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 模拟器 | 冷启恢复一扇 `host == null` 的整墙窗；同一次运行里重扫前墙 | —（首次） | — |
| 2 | 2026-12-05 | 模拟器 | 把整墙窗 `porthole attach 1 left` 后冷启；平面 id 漂移（注入 `99900002/3`） | 第一轮的兜底只看"轮廓是否落在前墙内"，没问坐标属于哪面墙 | 追加根因 C；兜底收窄为"前墙坐标"；侧墙窗改走 `attachFloatingToStoredWall`（尺寸唯一命中）。修复后同条件 `悬浮 1 / 墙=悬浮`，不再跳到前墙 |
| 3 | 2026-12-06 | 模拟器（冷启） | 存档 `porthole_layout.xml` 里 1 扇 `host == null` 的 REAL 整墙窗；本次前墙 `6.55 × 3.21 m` | 兜底把"轮廓出墙容差"与"墙面尺寸匹配容差"共用 5 cm；默认大舷窗是房间真实窗洞描出来的，轮廓顶边 1.680 m，墙半高 1.605 m ⇒ 超出 **7.5 cm**，被 5 cm 判成出墙（前墙层高实测会在 3.21 / 3.40 m 间漂 19 cm） | 新增独立常量 `FOOTPRINT_OVERFLOW_SLACK_M = 0.20 m`（只用于轮廓出墙判定，宽度匹配仍 5 cm）；`attachFloatingToFrontWall` / `attachFloatingToStoredWall` 都改用它。修复后冷启：`已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 0 + 前墙兜底 1）`、`PORTHOLE-RENDER … -> UNIVERSE`、`porthole side 显示=星空 Portal=开` |
| 4 | 2026-12-10 | **真机**（PICO Space B3110，PB3110MGLB140225B） | 冷启 + `perf on`；房间只扫到 1 面可承载墙 `1.14 × 2.23 m`；存档窗 `1.72 × 1.65 m` 且无 `host=` 行 | 前三次修的都是"按 id / 按存档尺寸原地吸附"，隐含"窗 ≤ 墙"；**没有任何一条路径处理"窗比墙宽"**（§3.4 根因 D） | 现象从"窗里只有玻璃"变成"**窗框左右各伸出墙外 29 cm，悬在空中**"（用户原话「舷窗未贴合墙壁」）。**用户 2026-12-10 拍板选 ① 按当前墙重铺**，并限定"只对程序自动铺的窗生效、玩家画的窗形状不许改"，见 [`docs/changes/2026-12-10-porthole-refit-and-rear-porthole.md`](../changes/2026-12-10-porthole-refit-and-rear-porthole.md)；同轮按用户要求补默认后舷窗 |
| 5 | 2026-12-10 | **真机**（同机，复测修复） | 人工注入 v1 存档：单扇 `5.00 × 3.00 m` 无 `host=`（模拟"旧房间的大窗"），冷启 | 同上（修复前这条路径只会把窗留在悬浮态） | 修复后自愈成立：见 §5「修复后真机重铺」。**注意**：本条修复只覆盖"自动窗放不进当前房间"，玩家手绘窗仍按原口径留在悬浮态 |
| 6 | 2026-12-10 04:43 | **真机**（同机） | 冷启进 Stage；本次只扫到 `墙=1` + `FLOOR 0.79×1.41 m` + `CEILING 2.31×2.33 m`；存档里两扇 `auto=1` 的窗（前墙 1.38×2.17 m 矩形 + 侧墙 ⌀0.674 m 圆）冷启后**两扇都判悬浮**、窗外只剩玻璃（用户原话「舷窗未贴墙，无法看到外部画面，影响调试」） | 上一轮的 `staleAutoWindows` 把**所有承载面**都算进"放得下"的候选，而这块 2.31×2.33 m 的天花板容得下两扇窗 ⇒ 一扇都不判重铺；而 `attachFloatingToFrontWall` 只看前墙、又容不下它们 ⇒ 两条路径之间的缝里卡死。**地板 / 天花板本来就不是"窗外"**，这个前提在上一轮写判据时没有显式化 | 修复：`SurfaceKind.isWall`（FRONT/BACK/LEFT/RIGHT）+ `staleAutoWindows` 与 `attachFloatingToStoredWall` 都只在墙里找候选。修复后冷启：`已恢复 2 扇（悬浮 0，重新吸附 2 = 按存档墙 0 + 前墙兜底 2）`、`#4 墙=前墙(平面=16990071)`、`#5 墙=前墙(… )` → `porthole side` 两扇 `显示=星空 Portal=开`；随后 `porthole attach 5 left` 把圆窗挪回左墙并 `porthole save`，落盘 2 扇 |
| 7 | 2026-12-11 03:3x | **真机**（同机） | 冷启进 Stage 后悬停在 800 m；用户报告"舷窗右边有一层蓝色透明层，不贴合圆形舷窗，怀疑是玻璃材质"。`porthole list`：`#4 REAL 轮廓=4点 … 墙=悬浮`（0.82 × 2.06 m 矩形手绘窗）；`porthole side`：`#4 显示=玻璃`、法线与 `#2` 完全相同 ⇒ 悬浮态的 `DETACHED_GLASS`（`opacity 0.12` + 蓝偏色）被画在前墙默认面上，正好叠在圆窗 `#2`（半宽 0.264 m）之上 | 这是**玩家自绘窗**：按 §9 已拍板的口径，`staleAutoWindows` 只重铺 `auto=1` 的自动窗，手绘窗仍留在悬浮态 —— 修好的三条路径（按 id / 按尺寸 / 放不下就重铺自动窗）**都不覆盖手绘窗**，于是它既不掉也不挂 | 现象从"窗里只有玻璃"变成"**两块窗叠在一起，蓝玻璃挡住圆窗的星空**"。**产品后果比读日志严重**：悬浮窗按默认面（前墙）画，它会与真实前墙窗在屏幕上重叠，看起来像"多了一层玻璃"。**处置**：用户选「换到别的墙」，`porthole attach 4 left` → `已挂到左墙(平面=18324609)`，`porthole save` 落盘 3 扇；复测 `porthole side` 三扇全部 `判定=房间侧 / 显示=星空 / Portal=开`。**未决**：手绘窗掉墙后除了人工 `attach` 没有自愈路径，是否要给"悬浮窗不打默认面"（改成不画 / 画成不可透视的框）另立一条 |
| 8 | 2026-12-12 | **真机**（同机 PB3110MGLB140225B，覆盖安装新包后冷启） | 用户报告「舷窗无透视」。`porthole list`：3 扇 REAL 窗全部 `墙=悬浮`（#2 轮廓 96 点 重心 (0.216,0.194) / #4 轮廓 4 点 (0.041,−0.188) / #5 轮廓 96 点 (0.681,−0.179)）；`porthole side` 三扇 `Portal=未挂 显示=玻璃`；`PORTHOLE-RESTORE: 已恢复 3 扇（悬浮 3，重新吸附 0 = 按存档墙 0 + 前墙兜底 0）`；`PORTHOLE-RENDER: 窗面形态 -> DETACHED_GLASS` | 第 7 次的**未决项**直接复现：这 3 扇全是**手绘 REAL 窗**（非 `auto=1`），三条自愈路径（`reconcileHosts` 按 id / `attachFloatingToStoredWall` 按尺寸 / `attachFloatingToFrontWall` 前墙兜底）都不覆盖手绘窗。本次房间重扫把同一面墙扫成 **14 段碎墙**（最大 `4.53×2.63 m`，其余 1.0×1.46 ~ 2.98×2.40 m，大量 `DOOR`/`UNKNOWN` 小段），**没有稳定的大前墙** ⇒ 连按尺寸找回都因"多面候选 / 尺寸全不匹配"而失配 | 三扇手绘窗**整批掉墙**，窗外只剩玻璃。上一轮（第 7 次）是靠人工 `porthole attach` + `save` 临时救回的，本次换包重扫后**同样的手绘窗又掉**，证明人工 attach 不是自愈、只是延迟复发。**判定**：手绘窗掉墙无自愈路径是结构性缺陷，不是单次环境抖动；需在 §9 拍板「悬浮手绘窗不画成玻璃 / 给手绘窗一条按世界位置重吸附的路径」 |

## 9. 未决 / 边界

- **HUD**：`hud hide` 只改内存里的 `hudPanelHidden`，重启即恢复；本轮已确认 `实体=4/4`。
  但"调试脚本收尾没恢复 HUD"这件事本身会反复造成误报 —— 取证脚本收尾必须成对恢复
  （`panel show` / `tablet show` / **`hud show`**）。
- **真正的离墙窗**（玩家把窗推出墙外 / 调试悬浮对照窗）仍然只显示玻璃，这是 2026-12-03
  第四版口径，不是本条缺陷；若要"离墙也透视星空"，需要产品判断（ADR-0006 D10 之后另议）。
- **（2026-12-10 已拍板）"窗比墙宽"的自愈口径**：用户选 ① **按当前墙重铺一扇整墙窗**，
  并加上"只对程序自动铺的窗生效"的限定 —— 存档新增 `autoInstalled` / `auto=1`，
  `staleAutoWindows` 判「自动窗 + 无主 + 放不进任何当前墙面」才丢弃。玩家自绘窗仍按原口径
  留在悬浮态（形状不可被程序改）。落地记录见
  [`docs/changes/2026-12-10-porthole-refit-and-rear-porthole.md`](../changes/2026-12-10-porthole-refit-and-rear-porthole.md)。
  （落选方案留档：等比缩小轮廓塞进墙 —— 保比例不保尺寸，且会松掉 "REAL 窗不可改形状" 的口径；
  只把重心夹到墙心 —— 边缘仍出墙，用户看得见的"没贴合"仍在。）
- **恢复时的锚点随墙漂移**：`anchor` 是墙面坐标，墙心漂 0.9 m 时窗在世界里也跟着挪 0.9 m。
  本轮不处理（那是"房间变了"的既有语义）；若用户觉得窗"自己跑了"，需要另立一条，
  改成"按世界位置 + 最近墙面重新吸附"。
- **`bestWall` 兜底仍无设备端证据**：模拟器与演示房间都有 ≥ 1.8 m 的墙，构造不出
  "全部墙都矮"的房间。JVM 用 1.76 m 高的墙覆盖了选中逻辑与"墙太窄退墙心"的夹取；
  真机若出现这种房间，判据是 `TELESCOPE-INSTALL: 墙=… 锚点x=…` 是否被夹到 0。
- **侧墙找回的容差**（5 cm）只在小量样本上成立：实测同一面左墙两次扫描都是 4.54 × 3.40 m，
  前墙高度会变 19 cm（所以高度不参与前墙判定）。真机重扫漂移若更大，命中率会下降，
  届时再评估是否放宽 `sizeSlackM`。
