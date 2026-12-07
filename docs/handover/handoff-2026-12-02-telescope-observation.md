# 交接 2026-12-02（天文望远镜：观察画面改「真实观感」+ 目镜孔修复）

- 本轮性质：**代码 + 单测 + 模拟器实测 + 文档 + 索引结账**。
- 同日另两份望远镜交接，互不重叠，**不要把本轮的未完成追加进那两份**：
  - [`handoff-2026-12-02-telescope.md`](handoff-2026-12-02-telescope.md)（v4 资产 / 握屏口径，零代码）
  - [`handoff-2026-12-02-telescope-impl.md`](handoff-2026-12-02-telescope-impl.md)（S1–S6 全链路接线）
- 唯一规格来源：
  - 施工图：[`docs/plans/2026-11-30-telescope-development-plan.md`](../plans/2026-11-30-telescope-development-plan.md)
    （§5.3 像面 / **§5.10.1 两块画面** / **§5.10.2 观察画面怎么画**）
  - 本轮设计变更：[`docs/changes/2026-12-02-telescope-real-observation-image.md`](../changes/2026-12-02-telescope-real-observation-image.md)
  - 本轮缺陷：[`BUG-0245`](../bugs/BUG-0245-eyepiece-image-not-visible.md)（目镜孔全黑）、
    [`BUG-0246`](../bugs/BUG-0246-avatar-commands-unhandled-in-cabin-stage.md)（舱内 `avatar` 指令无分支，**未修**）

---

## 1. 变更内容

### 1.1 新增

| # | 路径 | 是什么 |
| --- | --- | --- |
| 1 | `telescope/TelescopeImageStyle.kt` | **两块屏共用的一份显示画法**（纯函数，零 SDK）：光点分层（核心 / 光晕）、星芒按本帧亮度排名取前 6、径向 / 矩形暗角 |
| 2 | `telescope/TelescopeImageStyleTest.kt` | 8 例：分层门槛、星芒排名与下标对应、暗角单调与端点（含非有限数保护） |
| 3 | `debug/probe/telescope/` 之外的 `telescope image <on\|off>` 后门 | 截图 A/B 用（不是探针目录，落在 `DebugCommand` / `DebugCommandParser`） |

### 1.2 修改

| # | 路径 | 改了什么 | 为什么 |
| --- | --- | --- | --- |
| 1 | `telescope/adapter/TelescopePanelRig.kt` | 星点从"一块同色方块"改成**同心扇**（核心 `1.0 → 0.42`、光晕 `2.8×`、`0.22 → 0`）+ 最亮 6 颗十字星芒；天体铺满改成 `8 × 5` 细分 + 径向暗角 | 用户口径「显示屏画面由简略星图改为真实观察画面」（截图 2 是一块灰白板） |
| 2 | `telescope/adapter/TelescopeImageRig.kt` | 同一套分层画法；**删掉整块准星**（`reticleMaterial` 参数 / 准星实体 / 三条准星常量）；像面深度 `-0.030 → -0.004 m`；显隐落到每个带 `ModelComponent` 的子实体 | 目镜孔里恒黑（BUG-0245）；用户口径「准心是在支架显示屏上，不是目镜」 |
| 3 | `telescope/adapter/TelescopeMountRig.kt` | `EYEPIECE_OFFSET_Z_M` `0 → 0.652`，`eyepieceWorldPositionM()` 的局部偏移补 Z | 锚点原来落在镜筒中段上方 3.5 cm 的空中（像面 / 准星 / 接近距离一起偏 0.652 m） |
| 4 | `telescope/TelescopeObservation.kt` | `EYEPIECE_SETBACK_M` `0.147 → 0.652`（沿光轴的后退量，不是高度） | 同上；虚距 `d_v` 跟着变准 |
| 5 | `telescope/TelescopeEyepieceView.kt` | 全显 / 全隐 `0.38 / 0.62 → 0.75 / 1.20 m` | 站位到眼杯实测 0.57–0.67 m，旧值正好落在淡出带里 |
| 6 | `telescope/adapter/TelescopeAssemblyRig.kt` | `telescope` 读数追加 `目镜锚点=(x,y,z)m`、`像面强制隐藏` 标记；`telescope image` 接线 | 取证要能核对锚点，不要靠"看起来在对的位置" |
| 7 | `debug/command/DebugCommand.kt` / `DebugCommandParser.kt` / `DebugCommandParserTest.kt` | 新增 `telescope image <on\|off>`（+ 1 例解析锁），`help telescope` 一行 | 同上 |

### 1.3 文档

| 路径 | 做了什么 |
| --- | --- |
| `changes/2026-12-02-telescope-real-observation-image.md` | 新建：8 条变更 + 两条不变式 + 未验证项 |
| `bugs/BUG-0245-eyepiece-image-not-visible.md` | 新建：四条根因（锚点 / 孔深 / 淡出带 / 空操作显隐） |
| `bugs/BUG-0246-avatar-commands-unhandled-in-cabin-stage.md` | 新建：**未修**，含建议修法与区分"抢绑 8766"的判据 |
| `bugs/README.md` | 症状表 + 索引表各加两行 |
| `changes/README.md` | 一行摘要 |
| `plans/2026-11-30-telescope-development-plan.md` | §5.3 深度 / 锚点 / 淡出带；§5.10.1 表（目镜不带叠加）；**新增 §5.10.2**，原 §5.10.2–§5.10.5 顺延为 §5.10.3–§5.10.6 |
| `requirements/notes-2026-12-02.md` | 追加「天文望远镜观察画面」一节 |
| `requirements/index.md` | 望远镜那行状态列补本轮口径与两条遗留 |
| `README.md` 第 6 节 | 补一行：`adb` 不在 PATH 上，用仓库内 `docs/emulator/pico-sdk/platform-tools/adb.exe` |
| `index/files.md` / `symbols.*` | 两个新文件的人写探针 + 重生成 |

---

## 2. 开发总结（哪些是跑出来的）

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | **4879 例 / 0 失败 / 1 跳过**（520 个 XML） | JVM 已验证 |
| `python tools/index/build_index.py --check` | 退出码 0 | 已验证 |
| 模拟器：像面挂载日志 | `像面已挂上 半径=0.018m 孔内深度=0.004m 铺满盘=true（准星只在支架屏）` | 模拟器已验证 |
| 模拟器：`telescope` 读数 | `目镜锚点=(0.046, 1.634, -1.365)m`、`目镜 距离=0.572m 可见度=1.00 不透明度=1.00`（改前 `2.02 m / 0.00`） | 模拟器已验证（读数） |
| 模拟器：点支架屏准星 | `已锁定 阋神星（准星绿）` → 再点 `已解除锁定 · 准星黄` | 模拟器已验证 |
| 模拟器：`telescope image off` vs `on` 同机位求差 | 差异集中在像面所在分块，块内平均差 **2.8**、最大单像素 **169**（改前 `0.000`，因为显隐是空操作） | 模拟器已验证（数值） |
| 画面**观感**（星点是否读成带晕的星 / 铺满是否读成发光视面） | 只有我截的图，**没有人眼确认**；1× 档天体铺满时仍是一块带暗角的同色板 | 未验证 |
| 真机 | — | 未验证 |

---

## 3. 未完成工作（下一轮按此顺序）

| # | 事项 | 前置 / 入口 | 为什么排这个序 |
| --- | --- | --- | --- |
| 1 | **铺满天体的画面来源** | `SceneCaptureComponent` 的 P0 已验可用（[`changes/2026-12-02-telescope-scene-capture-p0.md`](../changes/2026-12-02-telescope-scene-capture-p0.md)）；退路 = 给 `SkyBody` 加相位 / 明暗界线 / 贴图来源 | 用户两张截图里 1× 档都是"一块板"。现在只有方向 + 角径 + 颜色三个量，**再改画法也不可能出细节** |
| 2 | 星点亮度 / 尺寸重新标定 | `TelescopePanelRig.SPOT_SIZE_GAIN = 1.8`、`MIN_DOT_RADIUS_M`；`TelescopeImageRig.MIN_DOT_HALF_M = 0.35 mm` | 截图里星点偏暗、偏小；上一轮的值是"看得见就行"，没按"像照片"标 |
| 3 | 两块屏的像素尺度分别标定 | 支架屏 ≈ 0.68 mm/pt、目镜 ≈ 1.2 mm/pt（相差约 1.8×） | 同一份 `TelescopeImageStyle` 常量同时喂两块屏，光晕 / 星芒的相对大小只对其中一块 |
| 4 | 目镜画面的**人眼**观感 | 模拟器相机固定，只能 `telescope eye on` 把距离压到 0；真机需要玩家低头贴目镜 | 数值可见度 1.00 只说明"画了"，不说明"看得到" |
| 5 | 舱内 `avatar` 指令（BUG-0246） | `PortholeEditorHost.executeDebugCommand` 加分支，或改成显式拒绝 | 模拟器上换不了观察位，取证只能靠改内容的指令；望远镜"走到目镜前"这条产品路径在模拟器上没有替代品 |
| 6 | 目镜内没有方位参照 | 准星已按用户口径移走；如果人眼觉得"不知道在看哪儿"，只有两个选项：目镜加极轻的视场刻度（**要用户拍板**）或完全靠支架屏 | 设计取舍，不是实现细节 |
| 7 | 真机全部 | 手柄射线拖刻度、握筒手感、扳机点准星 | 一直没有真机数据 |

---

## 4. 注意事项（下一轮最容易踩的）

1. **目镜偏移是三个分量**：`EYEPIECE_OFFSET_Y_M = 0.147`（眼杯高出俯仰轴）、`EYEPIECE_OFFSET_Z_M = 0.652`
   （沿光轴前移到眼杯）、X = 0。只写 Y 会让整块像面飘在镜筒中段上方 —— 这正是 BUG-0245 的主因。
   依据是资产（`build_telescope.py` 的 `DIAGONAL_CENTER_Z_M`，GLB 顶点实测眼杯 z ≈ 0.625–0.679）。
2. **像面深度要用接收角算**：孔深 106 mm、内径 36 mm 时 `atan(18/depth)`；`depth = 4 mm → 77°`，
   `30 mm → 31°`。真实站立视角与孔轴差 60–70°，所以 30 mm 必黑。
3. **`setEntityVisible` 只对带 `ModelComponent` 的实体生效**：给纯 `Entity()` 写 `isVisible` 是静默空操作。
   判据不是"代码调了"，而是"`telescope image off` 与 `on` 的截图有差异"。
4. **模拟器 `screencap` 会冻结**：相隔 2 s 的两张 `md5sum` 完全相同（KB C93）。取证一律
   `python tools/emulator/shot.py <out> --burst 4~6`，它会挑方差最高的可用帧。
5. **`adb` 不在 PATH 上**：用 `docs\emulator\pico-sdk\platform-tools\adb.exe`；
   `shot.py` / `send-command.ps1` 已经优先它，只有手敲 `adb` 才会失败。
6. **`avatar` 类指令在舱内不可用**（BUG-0246）：回执形如 `ok: avatar …` + `失败：这条指令不属于飞行类`。
   同秒 `panel hide` 正常 ⇒ 不是抢绑 8766，是"这一侧没有分支"。
7. **`TelescopeImageStyle` 的常量同时作用于两块屏**（设计如此）。只想改一块就**传参**，不要改常量。
8. **天体铺满时星点会被主动隐藏**（`TelescopeImageRig.apply` 的 full-frame 分支）：此时做 A/B
   只能看到铺满盘，看不到星点变化。要验星点先换一个不铺满的视场。

---

## 5. 不要做

- ❌ 给目镜像面再加准星 / 名字条 / 刻度（用户 2026-12-02 明确否决："准心在支架显示屏上"）。
- ❌ 用"整块同色矩形"画天体铺满（用户截图 2 判过的形态）。
- ❌ 把 `avatar travel` 当成"在舱内可行"的取证手段（BUG-0246 未修）。
- ❌ 用"读数可见度 1.00"论证"人眼看得见"。
- ❌ 动 `EYEPIECE_OFFSET_Z_M` 而不重跑 `telescope` 的 `目镜锚点` 核对。
- ❌ 拿模拟器截图当"画面真实感已验收"。

---

## 6. 交接提示词

```markdown
# 交接

先理解下面的交接，确认后等待指令。不要开始下一项开发。

## 已完成
- 望远镜两块观察画面改成"真实观感"画法：两块屏共用 `telescope/TelescopeImageStyle.kt`
  （核心软边 + 光晕 + 最亮 6 颗十字星芒 + 铺满视场的径向暗角）。
  报告：`docs/changes/2026-12-02-telescope-real-observation-image.md`；口径：方案 §5.10.2。
- 目镜孔全黑已修（`BUG-0245`）：锚点 Z 少写 0.652 m、像面深度 30 → 4 mm、淡出带 0.38/0.62 → 0.75/1.20 m、
  显隐落到带 ModelComponent 的子实体。
- 按用户口径把准星从目镜像面移走，准星 / 锁定色 / 名字条 / 刻度只在支架屏（命中区几何未动）。
- 新增 `telescope image on|off` 后门 + `telescope` 读数里的 `目镜锚点=(x,y,z)m`。

## 未完成
- **铺满天体的画面来源**（最优先）：现在只有方向 + 角径 + 颜色，1× 档是一块带暗角的同色板。
  入口：`SceneCaptureComponent`（P0 已验）或给 `SkyBody` 加相位 / 贴图。
- 星点亮度 / 尺寸重新标定（`SPOT_SIZE_GAIN = 1.8`、`MIN_DOT_HALF_M = 0.35 mm` 是"看得见就行"的值）。
- 两块屏像素尺度分别标定（支架屏 ≈0.68 mm/pt、目镜 ≈1.2 mm/pt）。
- 目镜画面的人眼观感、真机全部（手柄射线拖刻度 / 握筒 / 扳机点准星）。
- `BUG-0246`（未修）：舱内 Stage 的 `avatar` 类指令没有分支，无法在模拟器上换观察位。

## 验证状态
- 已实测（JVM）：4879 例 / 0 失败 / 1 跳过；`index/build_index.py --check` 退出码 0。
- 已实测（模拟器）：`目镜锚点=(0.046,1.634,-1.365)m`、`距离=0.572m 可见度=1.00`（改前 2.02 m / 0.00）；
  `telescope image off↔on` 块内平均差 2.8 / 最大 169（改前 0.000）；点支架屏准星 `已锁定 阋神星（准星绿）`
  → 再点 `已解除锁定 · 准星黄`。
- 未实测：画面"真实感"人眼确认、真机、`avatar` 修复后的行为。

## 踩坑与注意事项
- 目镜偏移是三个分量：Y 0.147（高出俯仰轴）+ Z 0.652（沿光轴到眼杯），少一个就飘 0.652 m。
- 像面深度按接收角算：`atan(18/depth)`，4 mm → 77°，30 mm → 31°；站立视角 60–70°。
- 给没有 ModelComponent 的实体写 isVisible 是空操作；判据看 A/B 差不是看代码。
- 模拟器 screencap 会冻结（两张 md5 相同），取证用 `shot.py --burst`。
- `adb` 不在 PATH，用 `docs/emulator/pico-sdk/platform-tools/adb.exe`。
- `TelescopeImageStyle` 常量同时作用于两块屏；只改一块要传参。
- 天体铺满时星点被主动隐藏，此时 A/B 看不到星点变化。

## 不要做
- 给目镜像面再加准星 / 名字条 / 刻度。
- 用整块同色矩形画天体铺满。
- 把 `avatar travel` 当舱内可用的取证手段。
- 用"读数可见度 1.00"论证"人眼看得见"。
- 拿模拟器截图当"画面真实感已验收"。
```
