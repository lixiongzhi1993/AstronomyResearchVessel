# BUG-0053：删窗 / 挪窗之后星尘逐窗状态串了（节拍错位、遥测报错窗）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-07 |
| 最后更新 | 2026-11-07 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1（架构审查发现，尚未被用户报告） |
| 影响模块 | `navigation`（`StarDustRig`）· `universe`（`PortholeSpace.starDustWindowFrames`） |
| 回归锁 | `StarDustRigWindowIdentityTest`（3 例：删窗重排 / 同下标换窗 / 顺序不变不重置） |
| 相关文档 | `docs/architecture/ADR-0017-tiered-activity-rendering.md` §6.5.3 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 删窗后星尘节拍不对 | 某扇窗的拖尾更新明显慢/快 |
| 挪窗后星尘跳一下 | 窗被拖到另一面墙 |
| `bakeCountsByWindow` 对不上窗 | 遥测数字报错窗 |
| `syncWindowTracking(count)` | 按**数量**对齐 |
| `bakeCountOf(index)` | 下标 ≠ 窗 |

**可观察的行为**：

- 删掉一扇舷窗后，剩下的窗里有一扇的重烘频率与其它窗明显不同（该烘的不烘、
  或者不该烘的抢着烘）；
- 把一扇窗拖到另一面墙（组合根 `skyRigs.remove(rig)` 后 `add`）后，刚挪的窗
  第一帧星尘方向是旧的，跳一下才对齐；
- `render` 读数里逐窗重烘次数与"哪扇窗是外周"对不上。

**不成立的行为**：

- 不是烘焙间隔常量的问题（§6.4 的 40 Hz / 10 Hz 是全局常量，改动会同时影响所有窗）；
- 不是"窗被删了但还在写变换"（那是 BUG-0027，已修）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机 |
| 前置 | ≥ 3 扇窗；飞行中（有星尘烘焙） |
| 步骤 | 1. 飞一会儿让各窗都烘过 2. 删掉中间那一扇窗 3. 观察剩余窗的节拍与逐窗计数 |
| 触发概率 | 必现（每次删窗 / 挪窗） |

## 3. 根因

**一句话**：逐窗状态按下标跟踪，而"下标 i 一直是同一扇窗"这个前提在删窗 / 挪窗时不成立。

- 根因 A（`StarDustRig.syncWindowTracking`）：只在 `count != trackedWindowCount` 时对齐，
  且对齐方式是**按下标前缀复制**。删掉中间那扇窗后，后面的窗下标各减一 ⇒
  B 继承 A 的 `secondsSinceBake` 与 `bakeCountsByWindow`、C 继承 B 的。
- 根因 B（同上）：`count` 不变但窗换了（删一扇 + 加一扇）时**直接早退**，
  新窗继承它顶替的那个下标的状态（包括"不脏"），于是第一帧不出网格。
- 两条都能单独造成现象；A 是常态路径（删窗），B 是挪窗路径。

**为什么以前没发现**：缺陷的表现是"节拍不对"，而节拍只有 `bakeCountOf` 读数能看见；
该读数当时被当作"调试信息"而不是"验收判据"。且窗数变化测试（`窗数变化时跟踪数对齐`）
只断言了 `windowCount`，没断言状态归属。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `StarDustWindowFrame` 增加 `windowId`（稳定标识，来自舷窗 `windowId`） | `navigation/StarDustRig.kt` |
| 2 | `StarDustRig` 记录 `trackedWindowIds`；对齐按 **id** 重排，不再按下标复制 | 同上 |
| 3 | 同 id ⇒ 继承状态；新 id ⇒ 立刻标脏（`bakeForced = true`，`secondsSinceBake` 置为间隔） | 同上 |
| 4 | 组合根两处帧构造补 `windowId`（`dustFrameOf`）；`StarDustField.streaks()` 的调试兜底单位窗用 `-1` | `universe/PortholeSpace.kt` · `navigation/StarDustField.kt` |

**不变式**：

> 逐窗状态（时钟 / 脏标记 / 档位 / 计数）的归属只由 `windowId` 决定；
> 同一 id 在任意位置、任意列表长度下都拿到自己上一次的状态；
> 出现新 id 的那一帧必须 `hasForcedBakePending() == true`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `StarDustRigWindowIdentityTest` | 3 例全绿：删中间窗后计数跟着窗走 / 同下标换窗从零且标脏 / 顺序不变不重置 | `模拟器已验证`（JVM） |
| 既有星尘回归族 | `StarDustRigTest` · `StarDustFieldTest` · `StarDustApertureTest` · 方向感 / 可见性族全绿 | `模拟器已验证`（JVM） |
| 全量单测 | 1412 例全绿 | `模拟器已验证`（JVM） |
| 模拟器人眼（删窗后节拍一致） | **未跑** | `未验证` |

**未验证的部分**：

- 模拟器上"删中间那扇窗 → 观察剩余窗 `bakeCountOf` 增速是否一致"；
- 真机挪窗（拖到另一面墙）后第一帧星尘方向是否无跳变。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navigation.StarDustRigWindowIdentityTest"
```

人工 / 读数判据：

1. 6 扇窗飞 10 s，记下 `render` 读数里逐窗重烘次数（应彼此相差 ≤ 1）；
2. 删掉第 3 扇窗，再飞 10 s；
3. 判据：剩余窗的**增量**仍彼此相差 ≤ 1，且不再出现"某扇窗增量为 0"。

## 7. 踩坑教训

1. **按下标对齐的并列数组，是"计数变了才对齐"最容易漏的地方**：只要集合可能
   换元素而不换长度（删一扇 + 加一扇、拖到另一面墙），早退条件就不成立。
2. **遥测数字本身要能当判据**。`bakeCountOf` 当初只当调试用，所以没人发现它报的是
   别的窗 —— 把它当验收量之后，缺陷立刻可见。

**如果只能留一句**：跨模块传"每扇窗一条"的数据时，第一个字段必须是稳定 id，不能靠顺序。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-07 | 代码审查 | 删中间窗 / 挪窗 | —（首次） | — |

## 9. 未决 / 边界

- `windowsPoseChanged` 仍按下标比较（窗集合变化时直接 `return true` ⇒ 全部标脏）。
  这在语义上安全（宁可多烘），但同样是"下标即身份"的写法；将来若出现"高频换窗"
  场景需要一并改。
- `dormantWindowFlags` / `peripheralWindowFlags` 仍是位置列表，由组合根与
  `starDustWindowFrames()` 同序生成；`syncWindowTracking` 已按 id 重排内部状态，
  所以列表顺序变化不再造成串窗。
