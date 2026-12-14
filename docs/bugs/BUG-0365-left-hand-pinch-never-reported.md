# BUG-0365：左手掐捏永远不生效（捏合只认主手）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-11 |
| 最后更新 | 2026-12-11 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1（2026-12-11 真机，用户实测） |
| 影响模块 | `tablet`（手势分类）/ `musicbox`（点选） |
| 回归锁 | `CabinFistKeysTest`（+2 例：`左手掐捏时捏合成立 且判定点用左手` / `右手掐捏时…`） |
| 相关文档 | [BUG-0330](BUG-0330-left-hand-cannot-grab-cockpit.md)（同一类缺陷的抓握侧）· [`changes/2026-12-11-gesture-routing-and-per-hand-state.md`](../changes/2026-12-11-gesture-routing-and-per-hand-state.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「手势操作无效，掐捏无法选中放大天体唱片」

| 关键词 | 说明 |
| --- | --- |
| `左手捏合` / `换成左手就没反应` | 单侧失效 |
| `primaryPinch` / `primaryGesture` / `rightFrame != null` | 代码符号 |
| `both_hands` / `两只手都用` | 真机用户习惯（2026-12-11 实测记录） |
| `CABIN-HAND: 捏合 → 排入一次点击` | 该行在左手捏合时从不出现 |

**可观察的行为**：

- 右手在视野里（哪怕只是自然垂着、张开），玩家用**左手**掐捏点缩略唱片 → 毫无反应；
- 同一姿势换成右手掐捏 → 有反应。

**不成立的行为**（用来排除误解）：

- **不是**左手没有关节数据：同一帧左手握拳能抓平板 / 锚点模型（BUG-0330 已修的部分）；
- **不是**捏合判据判不出来：右手做同样的手形能判出 `PINCH`；
- **不是**坐标没换算：`SPACE-FRAME` 读数正常（另见 BUG-0328）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro（`PB3110MGLB140225B`） |
| 前置 | 唱片机已召唤（`music info` → `summoned=true`），双手都在追踪视野内 |
| 步骤 | 1. 右手张开垂在身侧 2. 左手拇指 + 食指掐捏一颗 3–4.5 cm 缩略唱片 3. 观察 `music info` 与 `CABIN-HAND` 日志 |
| 触发概率 | 必现（整段会话 39 次捏合，无一次来自左手） |

## 3. 根因

**一句话**：`CabinFistKeys.update()` 把所有"单手势命令"都押在一只**主手**上
（右手优先），右手只要有数据，左手的捏合就永远不会被上报。

- 根因 A（`tablet/CabinFistKeys.kt`，`update()`）：
  ```kotlin
  val primaryGesture = if (rightFrame != null) rightGesture else leftGesture
  primaryPinch = primaryGesture == HandGesture.PINCH
  ```
  ⇒ 右手张开（`OPEN_PALM`）而左手掐捏时 `primaryPinch = false`。
- 根因 B（`tablet/PortholeEditorHost.kt`，音乐盒调用点）：
  ```kotlin
  val hand = cabinFistKeys.grabHand(sampleCabinHand())   // 右优先
  ```
  `grabHand` 在没有控制手时按"右优先"兜底 ⇒ 即使捏合标志成立，**判定点也来自右手**，
  与"左手指尖"相差一整只手的距离。

两条根因**同时成立**才造成"完全没反应"：A 让手势不上报，B 让位置用错手。
只修 A 会得到"标志对了、点还是不对"，所以必须一起修。

**为什么以前没发现**：单手势命令的历史消费者（放置确认 R13）只用右手；
判据里没有"每侧捏合"的读数，`primaryPinch` 恒 false 与"玩家没捏"在日志上无法区分。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 每侧独立捏合：`rightPinch` / `leftPinch` / `pinchSide`；`primaryPinch = 任意一侧` | `CabinFistKeys.update()` |
| 2 | 新增 `gestureHand(hands)`：捏合优先用**正在捏的那只手**，否则退回 `grabHand` | `CabinFistKeys.gestureHand()` |
| 3 | 音乐盒调用点改用 `gestureHand` | `PortholeEditorHost` 音乐盒段 |
| 4 | 注入 HUD 点击的判据由 `stable == PINCH` 改为 `primaryPinch`（任一侧） | `PortholeEditorHost.sampleCabinHand()` |

**不变式**：

> 任意一侧稳定掐捏都必须让 `primaryPinch = true`，且 `gestureHand()` 返回**该侧**的手；
> 两只手同时捏时取右手（主手口径不变）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `CabinFistKeysTest`（新增 2 例，共 9 例） | 全绿 | `模拟器已验证`（JVM） |
| 真机左手掐捏点唱片 | **未做** | `未验证` |

**未验证的部分**：

- 真机上"左手捏、右手张开"时 `music info` 的 `pinch=` 读数是否落在左手指尖；
- 两只手同时捏时是否按主手口径取右手（JVM 已锁，真机未验）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.tablet.CabinFistKeysTest"
```

真机 / 日志判据：

- 左手掐捏时 `CABIN-HAND: 捏合 → 排入一次点击` 必须出现；
- `music info` 的 `手势=PINCH` 与 `pinch=` 同时出现，且 `pinch=` 与左手位置一致。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"主手"是给单手势命令用的临时口径，不能推广到所有手势**。捏合是"哪只手做就用哪只"，
   与"谁是主手"无关。
2. **手势标志与判定点必须同源**：标志来自左手、位置来自右手，是比"没反应"更难查的形态
   （BUG-0328 的教训在这里第二次出现）。
3. **两只手的玩家是默认情形，不是边界情形**：真机实测 `both_hands`，任何"只认一只手"的
   实现都要先问"另一只手在做这事时会发生什么"。

**如果只能留一句**：手势标志与判定点必须由**同一只手**产生，任何"主手"兜底都要显式说明
它只约束抓握键。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-11 | 真机 | 右手张开、左手掐捏缩略唱片 | —（首次） | — |

## 9. 未决 / 边界

- 铃铛的"捏取"同样受益于本次修复，但没有单独的判据（与点选共用 `feedHand`）。
- 左手捏合与剑指互斥仍未分开判定（`cabinSword` 只看主手）：左手剑指不抑制右手捏合，
  这是可接受的（两只手各做一件事）。
