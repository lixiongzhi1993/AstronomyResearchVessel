# BUG-0301：剑指收起四屏时球面线条 / 准星一起消失（BUG-0162 的第二次复现）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08（现象在真机验收当日出现；补建于同日记账时） |
| 最后更新 | 2026-12-08 |
| 状态 | **已修（2026-12-08，第二次修复；JVM 锁已改口径，真机复验未做）** |
| 复现次数 | **2**（1 = BUG-0162 2026-11-21；2 = 本条 2026-12-08 真机） |
| 影响模块 | `navsphere`（`NavSphereRenderState` 的 `navSphereLinesVisible`）· `tablet`（`PortholeEditorHost` 门控）· `tools/emulator/record.py` |
| 回归锁 | `NavSphereLinesVisibilityTest`（5 例，**锁的是默认值本身**：无 override 时与四屏显隐无关） |
| 相关文档 | **[BUG-0162](BUG-0162-nav-sphere-invisible-in-recording.md)（同一现象第一次，根因同源）** · [BUG-0025](BUG-0025-nav-anchor-hidden-by-hud-hide.md)（锚点模型解耦，更早一圈） |

> **这条记录的存在本身是 BUG-0162 的教训**：0162 当时只加了 override，**默认值仍是
> `!hudPanelHidden`**，所以任何"把四屏收起来"的新入口（这里是剑指上滑）立刻把同一个坑踩回去。
> 本次修的不是"再加一个 override"，而是把默认值改掉。

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「玩家 hud 仅那 4 块 hud 显示屏」（2026-12-08 真机反馈第 2 条）
> 现场：剑指上滑收起四屏 → 准星、逃逸圈、目标箭头、读数一起消失。

| 关键词 | 说明 |
| --- | --- |
| `收起四屏` / 剑指上滑 | 用户的动作 |
| `准星` / 逃逸圈 / 目标箭头 / 读数 | 一起消失的东西（整组球面装饰层） |
| `hudPanelHidden` | 旧默认值依赖的真值 |
| `navSphereLinesVisible(override)` | 判据函数 |
| `nav lines on\|off\|auto` | 独立开关（0162 加的，但默认值没改） |

**可观察的行为**：

- 剑指上滑收起四屏后，球面装饰层（准星 / 逃逸圈 / 目标箭头 / 目标光点 / 读数 / 跃迁提示）
  **整组**消失；
- 剑指下滑展开四屏，装饰层又回来；
- `hud hide`（调试）同样把装饰层收掉（与 0162 当时一条表现）；
- `nav lines on` 能让它回来（0162 的 override 仍然有效）。

**不成立的行为**（用来排除误解）：

- 不是渲染缺陷：`nav lines on` 立刻恢复，同一帧材质没变；
- 不是导航球整体消失：中央球与天体仍在；
- 不是剑指手势误判：四屏确实正确地收起了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Space Pro 真机（剑指上滑）；模拟器可用 `hud hide` 复现同一条门控 |
| 前置 | 四屏 HUD 已展开、`nav lines` 为 `auto`（未强制开） |
| 步骤 | 1. 剑指上滑收起四屏<br>2. 观察准星 / 逃逸圈<br>3. 剑指下滑展开 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`navSphereLinesVisible` 的**默认值**写成了 `!hudPanelHidden`；
0162 只补了 `override` 分支，没有动默认值 ⇒ 任何"把四屏收起来"的入口都会连带收掉整组球面装饰层。

- 根因（路径：`navsphere/NavSphereRenderState.navSphereLinesVisible(override)`）：
  旧实现 `override ?: !hudPanelHidden`。剑指上滑把 `hudPanelHidden` 写 `true`，
  于是"没有 override"这一档返回 `false`，`NavSphereLayerVisibility` 里
  `reticle / escapeRing / targetArrows / targetDots / targetReadout` 全部以它为前置 ⇒ 整组消失。
- 为什么 0162 的修复没拦住（**本次复现的关键字段**）：0162 的判据是
  "`hud hide` 时 `nav lines on` 能不能救"，救得回来就算过。它没有问
  "**不显式开**的时候，收起四屏会不会把它关掉"，也就是没有锁默认值。
  锁的写法是 `navSphereLinesVisible(override = true)`，而真正会踩坑的调用是
  `navSphereLinesVisible(override = null)`。
- 为什么 2026-12-08 会踩到：剑指收起四屏是**新入口**，它走的是产品路径（不是 `hud hide`），
  而且用户期望的语义从 0162 起就变过——"HUD" 只指那 4 块屏。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | **默认值改掉**：无 override 时球面装饰层**常显**，与 `hudPanelHidden` 完全解耦 | `navsphere/NavSphereRenderState.navSphereLinesVisible` |
| 2 | 只有显式 `nav lines off` 才收起（`override == false`） | 同上 |
| 3 | 读数文本三档固定：`开（默认）` / `开（强制）` / `关（强制）` | `navLinesModeText` |
| 4 | 回归锁**改口径**：从"override 能不能救"改成"默认值本身与四屏显隐无关"（`override = null` 必须为 true）；另锁"整组同进同退" | `app/src/test/java/com/spacetraveler/navsphere/NavSphereLinesVisibilityTest.kt` |
| 5 | `record.py` 的注释同步改口径（`hud hide` 不再被理解为"连线条一起关"） | `tools/emulator/record.py` |

**不变式**：

> `navSphereLinesVisible(null)` **恒为 `true`**。
> 球面线条的可见性只由显式开关（`nav lines`）决定，任何"收起四屏"的入口都不得改变它。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机（修复前） | 剑指上滑收起四屏 ⇒ 准星 / 逃逸圈 / 箭头 / 读数整组消失；下滑恢复 | `真机已验证` |
| 真机 `hud hide` 路径（修复后） | `nav status` 读 `线条=开（默认）`，`hud hide` 不再收掉装饰层 ⇒ **默认值修复确实生效** | `真机已验证`（见 [`handover/handoff-2026-12-08-device-grab-acceptance.md`](../handover/handoff-2026-12-08-device-grab-acceptance.md) §2） |
| 单测 `NavSphereLinesVisibilityTest` | 5 例全绿：`override=null` 恒 true、`override=false` 才 false、整组同进同退、读数三档 | `JVM 已验证`（2026-12-08 分组跑：`tests=5 fail=0 err=0`） |
| 修复后**剑指上滑**真机复验 | **未做** | `未验证` |

**未验证的部分**：

- 修复后真机**剑指**上滑 / 下滑一轮里装饰层是否始终在（`hud hide` 那条已验，产品手势那条没验）；
- 地表 Stage 是否同样受益（地表也注册了四屏与导航球，走同一条 `navSphereLinesVisible`）；
- 剑指手势本身的边沿判定（那是另一条链路，见 `SwordFingerSwipe`）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*NavSphereLinesVisibilityTest*"
```

人工 / 日志判据：

- 剑指上滑收起四屏后，准星 / 逃逸圈 / 箭头 / 读数**仍在**；
- `nav status` 的 `线条=` 在收起前后**不变**（应为 `开（默认）`）；
- `hud hide` 之后同一条判据；
- `nav lines off` 仍然能收起（确认没有把开关一起废掉）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"补一个 override" 不等于修好**：默认值才是产品路径走的那一支。
   回归锁必须锁**默认值**，不能只锁"显式开能不能救"。
2. **同一现象第二次出现时，先问"上次的锁为什么放过了这次"**。
   这里答案很具体：锁的入参是 `override = true`，而产品路径传的是 `null`。
3. "HUD" 这个词在产品语义里已经收窄成"那 4 块屏"（用户原话），
   任何以 `hudPanelHidden` 为前提的装饰层都要重新审一遍。
4. 收起 / 展开、显式开 / 显式关是**两对**状态，必须交叉验（4 种组合）。

**如果只能留一句**：锁默认值，不要锁 override。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-21 | 模拟器 | `record.py` 默认参数录制整段飞行（内含 `hud hide`） | —（首次，见 [BUG-0162](BUG-0162-nav-sphere-invisible-in-recording.md)） | 由录像回看发现 |
| 2 | 2026-12-08 | 真机 | 剑指上滑收起四屏（产品路径，非 `hud hide`） | 0162 的锁只验 `override=true` 能救，**默认值仍是 `!hudPanelHidden`**，没有锁 `override=null` | 入口换成产品手势；用户对 "HUD" 的语义已收窄成"那 4 块屏" |

## 9. 未决 / 边界

- 本记录是**补建**：代码与 `record.py` 早已引用 `BUG-0301`，但 `docs/bugs/` 下没有文件
  （见 [`README.md`](README.md) 的「编号缺口」已结清说明）。
- 为什么不直接把这条并进 0162：两条的**入口与判据**不同（0162 = 录制脚本 + override；
  0301 = 剑指手势 + 默认值），且 0301 的修复动了默认值语义。按"一个 ID 一件事"保留两条，
  互相在「相关文档」与「复现历史」里指到对方。
- 若将来出现第三次（>2），按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc)
  第三节必须做结构性修复：把所有"以 `hudPanelHidden` 为前提的装饰层"列出来逐个审，
  而不是再改一次判据。
