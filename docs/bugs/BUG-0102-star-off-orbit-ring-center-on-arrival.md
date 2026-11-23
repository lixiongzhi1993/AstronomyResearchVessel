# BUG-0102：跃迁到行星系后，恒星浮在轨道线外、四周还箍着一圈线

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-15 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1 |
| 影响模块 | `navigation` / `universe` / `tablet` |
| 回归锁 | `ArrivalApproachTest`（8 例，锁观测距时间线；**不锁现象**） |
| 相关文档 | [修改报告](../changes/2026-11-15-arrival-whole-system-approach.md) · `throttle-tiers-and-warp.md` §7.4 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「如图所示，当前跃迁到行星系恒心附近，似乎在恒心在更高位置的外圈轨道，而不是在星系中央」
>
> 追问后：「看起来是恒星整体在行星轨道平面上方，并且恒星四周有一圈轨道线」

| 关键词 | 说明 |
| --- | --- |
| 恒星不在中央 / 恒心在外圈 | 用户口语 |
| 恒星四周一圈线 | 截图里包住恒星的那个小环 |
| 轨道线错位 / 线与行星不连 | 同一现象的另一面 |
| `SystemSkyLayout` · `SystemOrbitRings` · `refreshOrbitRings` · `arrivalDistanceAu` | 代码符号 |

**可观察的行为**：

- 跃迁抵达某个行星系，第一眼看到恒星、行星、黄色同心轨道线同时出现在窗外。
- 恒星明显**不在这组同心环的圆心**：它偏在环心的一侧（用户描述为"上方"），而且恒星轮廓外还套着一个小环。
- 行星光点也不落在轨道线上（线与点各自一套排布）。

**不成立的行为**（用来排除误解）：

- 不是"恒星坐标算错了"：`SystemCruiseState.dockedAt` 给的是 `(0, 0, −d)`，恒星在原点，物理上它就是环心。
- 不是"轨道线没按船位重算"：`refreshOrbitRings(force = true)` 在抵达当帧确实用落点船位重建了。
- 不是"等一会儿会自愈"（待真机确认）：扑面结束、`advanceSystemCruise` 接管后会切到物理排布，
  这条 bug 只在**抵达后的过渡期**存在，但它正是玩家看到的第一眼。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（用户截图）；模拟器无法注入"锁定别的行星系再跃迁" |
| 前置 | 跃迁到任意行星系（有 ≥ 2 颗行星，落点距按 14° 半角反推） |
| 步骤 | 1. 锁定一个行星系 2. 升档跃迁 3. 退出跃迁抵达 4. 看窗外 |
| 触发概率 | 必现（只要抵达后第一眼还在过渡期） |

## 3. 根因

**一句话**：抵达当帧，**行星与恒星**按显示约定排布（`SystemSkyLayout`，角距 1.6°–34° 等分、
方位哈希 `fnv1a64("$id/sky")`），而**轨道线**按物理投影排布（`SystemOrbitRings`，半长轴 AU、
方位哈希 `systemId.hashCode()`）—— 两套排布连方位函数都不同源，恒星必然不在环心。

- 根因 A（路径：`tablet/PortholeEditorHost.kt:showArrivalOf`）：
  `SystemSkyLayout.bodiesOf(system, centerDirection, observerDistanceAu)` 摊天体。
- 根因 B（路径：`tablet/PortholeEditorHost.kt:showArrivalOf`）：
  同一函数末尾 `refreshOrbitRings(cruise = dockedAt(落点距), force = true)` 摊轨道线。
- 根因 C（路径：`navigation/SystemSkyFromCruise.kt:planetAzimuthRadians` 与
  `universe/SystemSkyLayout.kt:azimuthDegreesOf`）：两条方位公式用不同哈希、不同抖动幅度
  （35% vs 40% 扇格），所以即使角距口径相同也对不上。

A 与 B 各自都能单独造成"线与点不连"；C 让"即使想把两套对齐"也做不到。

**为什么以前没发现**：`SystemSkyLayout` 的类注释把"到站第一眼的显示约定"写成了**设计**，
于是"行星按显示约定、轨道线按物理"这种混用看起来像有意为之。真正的判据（"恒星必须在环心"）
没有写成任何断言，也没人把"两条方位公式不同源"当缺陷查过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `ArrivalApproach`（纯函数）：`far`/`near` 与观测距时间线（对数插值 + 缓出） | `navigation/ArrivalApproach.kt` |
| 2 | 抵达当帧用**物理**远点排布摊天体（不再是显示约定） | `tablet/PortholeEditorHost.kt:showArrivalOf` |
| 3 | 扑面期间每帧用同一份插值 `renderCruise` 更新天体与轨道线；轨道线按 12 格节流 | `tablet/PortholeEditorHost.kt:advanceArrivalApproach` |
| 4 | 扑面判定改由 `arrivalApproachElapsedSeconds` 驱动（不再读 `starApproachProgress`） | `tablet/PortholeEditorHost.kt:advanceSystemCruise` |
| 5 | 逼近进度推进提到 `starBody == null` 早退之前 | `universe/PortholeSpace.kt:updateStarAnimation` |

**不变式**：

> 抵达过渡期内，窗外**中心天体方向 == 轨道线投影的中心方向**，且每一颗行星的方向 == 它自己那条轨道线经过的方向；
> 三者的数据源必须是同一个 `SystemCruiseState` 实例。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ArrivalApproachTest` 8 例 | 端点 / 单调 / 对数中点 / 下限兜底 全过 | `模拟器已验证` |
| `:app:testDebugUnitTest` 全量 | 0 失败 | `模拟器已验证` |
| 模拟器 `installDebug` + 进空间 + `status` | 无异常；落点船位 `(0, 0, −0.01811) AU` | `模拟器已验证` |
| 真实抵达的扑面观感（恒星在环心 / 整体铺面） | **未拍到**：模拟器没有跃迁锁定注入入口 | `未验证` |

**未验证的部分**：

- 真机上"整个行星系一起扑面"的观感（用户要的正是这一条）。
- 扑面期间轨道线 12 格节流的帧时间（单次 79–95 ms 是超巡路径的实测值，抵达路径没量过）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navigation.ArrivalApproachTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 日志必须成对出现：`ARRIVAL: … 扑面起=<far>AU→<near>AU 5.0s` 与 `ARRIVAL-APPROACH: 扑面结束 …`。
- 抵达后 1 s 内截一帧：恒星圆面中心必须与最内侧可见轨道线的圆心重合（允许 < 1° 误差）。
- 5 s 后再截一帧：轨道线应比第一帧更"张开"（观测距更近），而不是更小。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"显示约定"只能有一份消费者**。一旦同一个东西（行星位置）有两个表示，另一个消费者
   （轨道线）就会悄悄用另一个表示，而且看起来两边都"符合各自的文档"。
2. **方位哈希不同源比角距不同源更隐蔽**：角距差异一眼能看出（环太大），方位差异看起来像
   "我记错了行星的位置"。做同一份数据的两个消费者时，先对齐**方位公式**。
3. 到站第一眼是**过渡期**，而过渡期最容易没有断言：所有测试都在测终态，没人测"第 0.3 秒该长什么样"。

**如果只能留一句**：同一屏里画同一份东西的两半时，先问"这两半的数据源是同一个实例吗"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 真机 | 跃迁抵达行星系 | —（首次） | — |

## 9. 未决 / 边界

- 扑面起点 `1.4 × 最外半长轴` 在紧凑系统会撞 `near × 2` 兜底，观感要真机人眼。
- `SystemSkyLayout` 仍被预加载（`ArrivalBodyPreload`）使用：那条路径挂上去后是隐藏的，
  抵达时会被物理排布覆盖。如果将来预加载要在窗口期可见，它也必须换成物理远点。
