# BUG-0162：整段录像都看不到导航球（`hud hide` 把球面线条一起收掉）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-21 |
| 最后更新 | 2026-12-08（**第二次复现**，见 [BUG-0301](BUG-0301-hud-hide-also-hides-nav-sphere-lines.md)） |
| 状态 | **已修（2026-11-21）· 第二次复现已修（2026-12-08）**；真机复验仍未做 |
| 复现次数 | **2**（1 = 2026-11-21 录像；2 = 2026-12-08 真机剑指收起四屏） |
| 影响模块 | `navsphere`（`NavSphereRenderState` · `NavSphereLayerVisibility` · `navSphereLinesVisible`）· `debug`（`SetNavLinesVisible` / 解析器）· `tablet`（`PortholeEditorHost` 门控）· `tools/emulator/record.py`（取证流水线） |
| 回归锁 | `NavSphereLinesVisibilityTest`（5 例，2026-12-08 改口径：**锁默认值** `override = null` 必须常显；另锁整组同进同退 / 读数文本口径） |
| 相关文档 | **[BUG-0301](BUG-0301-hud-hide-also-hides-nav-sphere-lines.md)（第二次复现，入口是剑指手势）** · [nav-sphere.md](../design/nav-sphere.md) §10 · [BUG-0025](BUG-0025-nav-anchor-hidden-by-hud-hide.md)（`hud hide` 与锚点模型解耦）· [BUG-0047](BUG-0047-nav-sphere-target-marker-flicker.md)（球面线条单一路径） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「整个过程没有看到导航球的表现」（2026-11-21，看 `clip1-jump.mp4` / `clip2-cruise.mp4` / `clip3-autoland.mp4` 三段录像）

| 关键词 | 说明 |
| --- | --- |
| `导航球` / `准星` / `逃逸圈` / `目标光点` / `箭头` | 用户会说的词 |
| `看不到` / `全程没有` | 用户描述 |
| `hud hide` / `linesVisible` / `hudPanelHidden` | 门控 |
| `nav status` / `半径=` / `窗外侧=` / `锚点模型(GLB)=` | 读数 |
| `record.py` / `--hide-panels` | 取证流水线 |

**可观察的行为**：

- 三段录像里**没有任何一帧**出现导航球的可见元素：没有准星、没有逃逸圈、没有目标箭头 / 光点、没有读数；
- 同一时刻 `nav status` 显示导航球本身是活的：
  `半径=5.00 m … 逃逸圈=有（半角 30°） 可见范围=15.0°（全角 30.0°）`、`天球R 转角=67.0°`；
- `nav status` 同时给出 `锚点模型(GLB)=隐藏`、`窗外侧=0 扇窗`。

**不成立的行为**（用来排除误解）：

- 不是"导航球没建 / 没更新"：`nav status` 的半径、逃逸圈半角、天球旋转、不变式残差都正常；
- 不是 [BUG-0047](BUG-0047-nav-sphere-target-marker-flicker.md) 的闪烁 / 遮挡问题：那条的判据是
  "球半径 vs 眼到窗"，且已改成线条 `setDepthTest(false)` 的单一路径；
- 不是"这段飞行本来就不该有导航球"：跃迁 / 超巡 / 停靠全程都在飞行域内，设计上准星与逃逸圈都该在。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器；录像由 `tools/emulator/record.py` 驱动 |
| 前置 | 录制脚本按默认流程收起挡视野物件（`panel hide` / `tablet hide` / `hud hide` / `starmap layer … off`） |
| 步骤 | 1. `python tools/emulator/record.py …` 录任意一段飞行<br>2. 回看 |
| 触发概率 | 必现（脚本第 86 行固定发 `hud hide`） |

## 3. 根因

**一句话**：录制脚本为了"干净画面"发 `hud hide`，而导航球**所有可见元素**都挂在同一道门
`linesVisible = !hudPanelHidden` 上；再加上标定物被持久化设为隐藏，录像里导航球没有任何可见部分。

- **根因 A（球面线条被 `hud hide` 一起收掉）**：
  `PortholeEditorHost.kt:6705` 写 `linesVisible = !hudPanelHidden`；
  `NavSphereLayerVisibility` 里 `reticle / escapeRing / targetArrows / targetDots / targetReadout`
  全部以 `linesVisible` 为前提。`tools/emulator/record.py:86` 在录制开始时发 `hud hide`，
  录制结束才 `hud show` ⇒ **整段录制**球面线条为 `false`。
- **根因 B（锚点模型被持久化隐藏）**：`nav status` 的 `锚点模型(GLB)=隐藏` 说明
  `navSphereSettings.anchorVisible = false`（平板设置的值被持久化，非本次录制设置）。
  [BUG-0025](BUG-0025-nav-anchor-hidden-by-hud-hide.md) 已把锚点模型从 `linesVisible` 解耦，
  但它仍受自己的设置项门控 ⇒ 录像里连"飞船标定物"也没有。
- **根因 C（不是原因，但会让结论不一致）**：`窗外侧=0 扇窗` 表示镜像层未建立；
  这是 [BUG-0047](BUG-0047-nav-sphere-target-marker-flicker.md) 之后的有意设计（单一路径），
  在 `hud show` 时房间侧线条可见，因此不构成本次"看不到"的成因。

A 单独成立；B 让"就算线条可见也还是看不到飞船"；C 只需在复测时确认一次。

**为什么以前没发现**：`hud hide` 的语义被写成"拍一张干净的场景图"，而导航球线条在代码注释里
也被归为"叠加层"；从没有人**从录像回看**这条路径验收过导航球 —— 单人自测时都是看着实时画面（HUD 打开）。

## 4. 修复

**2026-11-21 已实施**（用户 2026-11-21 早先说过"先不修复"，晚间任务表把它列为待处理缺陷，故按记录 §4 的候选方向 1+2+3 合并落地）。

| # | 改了什么 | 文件 |
| --- | --- | --- |
| 1 | 新增独立调试指令 `nav lines <on\|off\|auto>`（`DebugCommand.SetNavLinesVisible(visible: Boolean?)`），与 `hud hide` 解耦 | `debug/command/DebugCommand.kt` · `DebugCommandParser.kt` |
| 2 | 门控抽成纯函数 `navSphereLinesVisible(hudPanelHidden, override)`：`override ?: !hudPanelHidden` | `navsphere/NavSphereRenderState.kt` |
| 3 | `PortholeEditorHost` 的 `linesVisible` 改用该纯函数；`nav status` 新增 `线条=开（强制）/关（强制）/跟随HUD（开/关）` 读数 | `tablet/PortholeEditorHost.kt` |
| 4 | `record.py` 默认 `--keep-nav`（新增 `--hide-nav` 才回到旧行为）：录制前 `nav lines on`，录完 `nav lines auto`；录制前读 `nav status` 的 `锚点模型(GLB)=` 并在收尾时恢复。另修好查询输出的解码（UTF-8 → GBK 回退），此前会抛 `UnicodeDecodeError` 让录制中断 | `tools/emulator/record.py` |
| 5 | 线条开关的读数文本收成纯函数 `navLinesModeText`（两处曾写成 `跟随HUD` / `跟随 HUD`，脚本按文本判断会漏匹配） | `navsphere/NavSphereRenderState.kt` · `PortholeEditorHost` |

**不变式**（已成立）：录制脚本收起"挡视野的 2D 物件"时不会改变球面线条的可见性（`nav lines on` 覆盖 `hud hide`）；
录完恢复 `nav lines auto` 与录制前的 `anchorVisible`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 录像 | 三段全程无准星 / 逃逸圈 / 目标光点 | `模拟器已验证`（现象） |
| 源码 | `record.py:86` 发 `hud hide`；`PortholeEditorHost:6705 linesVisible = !hudPanelHidden`；`NavSphereLayerVisibility` 全部门控 | 已核实（源码） |
| 读数 | `nav status`：导航球存活、`锚点模型(GLB)=隐藏`、`窗外侧=0 扇窗` | `模拟器已验证` |
| 回归锁 | `NavSphereLinesVisibilityTest` 4 例全绿（`hud hide` 下 `override=true` 仍画；`override=false` 不画；`null` 跟随 HUD；读数文本一处口径） | JVM 已验证 |
| 编译 | `:app:assembleDebug` 与 `:app:testDebugUnitTest --tests "com.spacetraveler.navsphere.*"` 退出码 0 | JVM 已验证 |
| 模拟器 A/B（`hud hide` 下） | `nav lines off` ↔ `nav lines on` 两帧逐像素平均差 **0.024**、最大 176、`>8` 的像素占比 **0.02%**，差异集中在窗心一块 ⇒ 只多出细线，不是整片变化 | `模拟器已验证` |
| 模拟器读数 | `nav status` 依次读到 `线条=关（强制）` / `开（强制）` / `跟随 HUD（开）`；`nav lines auto` 后 `hud hide` 时读 `跟随 HUD（关）` | `模拟器已验证` |
| 录像流水线 | `record.py 8`：录制前读 `锚点模型(GLB)=隐藏`，录中 `nav lines on`，录完回到 `跟随 HUD（开）`、锚点模型仍为隐藏；产出 2.2 MB / 8 s | `模拟器已验证` |

**未验证的部分**：

- 重录视频里线条的**人眼**可见性（本轮只做到"同一条件下截图有、开关能复原"；视频按纪律不由 AI 解码，留给人工看一次）；
- 真机上 `anchorVisible` 的持久化值与恢复路径是否一致。

## 6. 复测清单（每次编译后）

```powershell
# 1) 先看导航球本身是否活着（读数必须全在，含 `线条=` 一行）
python tools/debug/send-command.ps1 "nav status"

# 2) A/B：`hud hide` 之后显式开线条 vs 显式关线条
python tools/debug/send-command.ps1 "hud hide"
python tools/debug/send-command.ps1 "nav lines off"
python tools/emulator/shot.py .tmp-shots/nav-hidden.png --burst 6
python tools/debug/send-command.ps1 "nav lines on"
python tools/emulator/shot.py .tmp-shots/nav-shown.png --burst 6
python tools/emulator/shot.py --diff .tmp-shots/nav-hidden.png .tmp-shots/nav-shown.png
```

- `nav-hidden` 与 `nav-shown` 的逐像素差必须体现"只多出线条"（差异像素集中在细线，不是整片）；
- `nav status` 的 `线条=` 必须依次读到 `关（强制）` / `开（强制）` / `跟随HUD（关）`；
- 用 `record.py` 重录一段 30 s：**准星 / 逃逸圈必须在录像里可见**，且退出录制后 `nav status` 回到 `跟随HUD`、`锚点模型(GLB)=` 与录制前一致。

## 7. 踩坑教训

1. **取证工具自己也是"观察者"**：它改掉的每一份状态都必须写进判据；"画面干净"不能以删掉被验证对象为代价。
2. 一个开关（`hud hide`）同时管"面板"与"球面线条"时，注释写得再清楚也会在录制脚本里被误用；
   语义要用**独立指令**表达，不要用一个总开关。

**如果只能留一句**：录不到导航球，先查录制参数，不要先怀疑渲染。

**2026-12-08 补记（第二次复现时踩的坑）**：上面第 2 条只说"要用独立指令表达"，
但当时的修复把 `navSphereLinesVisible` 写成 `override ?: !hudPanelHidden` ——
**默认值仍是"跟随四屏"**，于是任何新的"收起四屏"入口（剑指手势）立刻把坑踩回去。
补一句：**修完要锁默认值（`override = null`），不要只锁"显式开能不能救"。**
详见 [BUG-0301](BUG-0301-hud-hide-also-hides-nav-sphere-lines.md)。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-21 | 模拟器 | `record.py` 默认参数录制整段飞行 | —（首次） | — |
| 2 | 2026-12-08 | 真机 | 剑指上滑收起四屏（产品路径） | **`override ?: !hudPanelHidden` 的默认值没改**，锁只验了 `override = true` 能救；产品路径传 `null`，于是 `hudPanelHidden = true` 直接收掉整组装饰层 | 入口从取证脚本换成产品手势；用户语义收窄为"HUD 仅那 4 块屏"。详见 [BUG-0301](BUG-0301-hud-hide-also-hides-nav-sphere-lines.md) |

## 9. 未决 / 边界

- 与 [BUG-0025](BUG-0025-nav-anchor-hidden-by-hud-hide.md) 的关系：那条解耦的是**锚点模型**（已修），
  本条是**球面线条**被同一道门收掉；现在两者都各自有独立开关，两条记录都保留。
- "录像里要不要出现 HUD 叠加层"：已按"默认保留导航球元素、2D 面板照旧收起"落地（`--keep-nav` 默认开）；
  若将来演示视频要求完全干净，用 `--hide-nav` 退回旧行为，不必改代码。
