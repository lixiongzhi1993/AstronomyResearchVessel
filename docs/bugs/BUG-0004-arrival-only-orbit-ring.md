# BUG-0004：跃迁到站后中心天体消失，窗外只剩一个轨道环

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | **2**（第一次修复后用户装包仍见圆环，日志暴露出第二根因） |
| 影响模块 | `navigation`（超巡）· `universe`（`PortholeSpec` / `StarApproach`）· `tablet` |
| 回归锁 | `navigation/SystemCruiseStateTest` · `navigation/SystemSkyFromCruiseTest` · `star/StarApproachTest` |
| 相关文档 | [`changes/2026-11-03-arrival-star-vs-cruise-overshoot.md`](../changes/2026-11-03-arrival-star-vs-cruise-overshoot.md) · [`changes/2026-11-03-sky-radius-oom-rollback.md`](../changes/2026-11-03-sky-radius-oom-rollback.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户反馈**：到站后窗外只有中心一个 **2D 环** + 外围虚线环，看不到真球。
> **复测反馈**：「装包后仍见圆环。」

| 关键词 | 说明 |
| --- | --- |
| `只剩轨道环` `只有虚线环` `中心天体消失` | 现象 |
| `视直径=0.05°` `窗数=0` `arrival≈2000` | 日志指纹 |
| `SystemSkyFromCruise` `APPROACH_MAX_START_DISTANCE_M` `gravityWell` | 代码检索词 |

**可观察的行为**：抵达窗口结束后，中心天体没有从光点涨成真球；窗外只剩 `OrbitProjection`
的虚线环。日志 `视直径=0.05°`，或 `窗数=0 / 星体=无`。

**不成立的行为**：不是轨道环画错（环是对的，是**天体被拆掉了**）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 + 用户装包 |
| 前置 | 跃迁到站；油门仍在巡航区；天球半径被调到 2000 m 的实验构建 |
| 步骤 | 1. 跃迁到站 2. 停靠归零油门 3. 看窗外 |
| 触发概率 | 必现（第二根因只在 2 km 半径构建上出现） |

## 3. 根因

**一句话**：两条独立路径都会把"刚建好的真球"拆掉 —— 一条是超巡在逼近未完成时改写半角，
一条是到站距超出逼近动画的起点上限导致构造失败。

- **根因 A（超巡抢先积分）**：超巡用 `atan(R/d)` 重算半角并 `showSkyBodies`。
  油门常仍在巡航区，停靠归零后下一帧可拉到 ~2001c（≈4 AU/s），0.2 s 内半角从 14° 塌到 ~0.03°，
  真球被拆成 impostor，只留下轨道环。
- **根因 B（起点上限）**：天球半径改成 2000 m 后 `arrival≈2000`，而
  `APPROACH_MAX_START_DISTANCE_M = 300`，`StarApproach.forArrival` 直接抛错 ⇒ **窗数=0**。
  这一条在 A 修好之后才暴露。

**为什么第一次修复没拦住**：只修了 A（逼近未完成不积分），没有检查"到站距是否在逼近动画的
合法区间内"；用户复测仍见圆环，日志里的 `窗数=0` 才指向 B。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `starApproachProgress < 1` 时跳过超巡积分 | `tablet/PortholeEditorHost.advanceSystemCruise` |
| 2 | 引力井限速：落点距 5× 以内截断语义步长（井底约 5% 落点距/秒） | `navigation/SystemCruiseState.kt` `GRAVITY_WELL_*` |
| 3 | 距离变化小于 `2e-4 AU` 时不重建层（只在变化沿换层） | 同上 |
| 4 | 逼近起点上限改为 `max(预算, 到站距)`，并兜底 `startScale = 1` | `star/StarApproach.forArrival` |

**不变式**：

> 逼近动画未完成时，任何"按距离重算半角"的路径都不许换层；
> 到站距永远落在逼近动画的合法起点区间内。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | 引力井截断 / 井外放行 / 逼近起点兜底 | `模拟器已验证`（JVM） |
| 模拟器人眼 | 到站仍见真球 | **未验证**（改完尚未重新装包确认） |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navigation.SystemCruiseStateTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navigation.SystemSkyFromCruiseTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.star.StarApproachTest"
```

日志判据：到站后 `窗数 > 0`、`视直径` 从光点连续涨到 14°；不出现 `OrbitProjection` 单独占场。

## 7. 踩坑教训

1. **"只剩一个环"通常是上层把天体拆了**，不是环本身画错。先查 `showSkyBodies` 的调用时机。
2. **一个症状两条根因**：第一次修复后必须**重看日志判据**（这里是 `窗数=0`），
   而不是等用户再报一次。
3. **常量上限与"实验参数"会打架**：把天球半径调到 2 km 会让到站距超出 300 m 的起点上限。
   改任何"距离类"参数时，要顺带检查所有以它为输入的上限。
4. 逼近动画的"起点距离"是**契约**，不是建议值；构造失败必须降级而不是抛错。

**如果只能留一句**：到站画面只有环，先问"天体是什么时候被拆的"，再问"环画得对不对"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 模拟器截图 | 到站 + 油门仍在巡航区 | —（首次） | 超巡抢先积分 |
| 2 | 2026-11-03 | 用户装包复测 | 同上 | 未检查到站距与逼近起点上限的关系 | 2 km 天球 ⇒ arrival 2000 > 300，构造抛错，窗数 0 |

## 9. 未决 / 边界

- 引力井 5% / 5× 是否按恒星类型分档，未定。
- 到站"双球嵌套 / 交叉淡入"是独立设计方案，不属本 bug。
