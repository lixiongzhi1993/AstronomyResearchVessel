# 修改报告：抵达动画从「原地放大」改成「真实逼近」

- 日期：2026-11-02
- 触发：负责人「继续实施，并调试」；阶段 E（[`../design/sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) §5）排期
- 影响面：设计（抵达动画的性质）· 代码（`star/`、`universe/`、`tablet/`、`debug/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 抵达动画 = 距离钉在 14.3 m、半径从 `0.05 R` 放大到 `R`（"贴纸在原地放气"） | 半径恒定、**距离**从 `d_start` 单调减到 `d_arrival`，角径由 `atan(R/d)` 派生 | 设计 §3.2 / §3.3：两者张角序列相同，差别只在视差 |
| 2 | 新增 | — | `star/StarApproach.kt`：纯数学时间线（半径 / 到站距离 / 起点距离的唯一真值） | 同上 |
| 3 | 行为 | `StarLayerLayout.placementOf` 用 `apparentScale` 乘半径 | 半径=常量；新增 `positionEyeWorldM`（定位眼）与 `eyeWorldM`（公告板朝向）分离 | 天球根跟眼（阶段 A）后，位置若也用实时眼，天体就成了"无限远贴纸" |
| 4 | 行为 | `StarLayerEntities.setApparentScale(scale)` | `setApproachProgress(progress)`；距离由时间线算，半径不动 | 让"动画量"只有一个入口 |
| 5 | 行为 | `PortholeSpace.starApparentScale` + `startStarArrivalZoom()` | `starApproachProgress` + `startStarArrivalApproach()`；每扇窗按自己的眼距生成时间线 | 每扇窗的眼到窗心距离不同 ⇒ 到站距离必须逐窗算 |
| 6 | 新增 | — | `PortholeEditorHost` 的 `DEBUG_APPROACH_DEMO` 时间线（退到远点 → 停 0.5 s → 走抵近 → 每 0.2 s 打读数） | 模拟器没有可自动化的"跃迁抵达"入口（KB C13） |
| 7 | 新增工具 | — | `tools/emulator-window-shot.py`（按窗口矩形截模拟器）、`tools/ascii-preview.py`（截图降采样成亮度图） | `adb screencap` 抓不到空间层（KB C20），只能截模拟器窗口再做像素统计 |

> 本报告**推翻**了 [`2026-11-02-star-anchor-and-arrival-window.md`](2026-11-02-star-anchor-and-arrival-window.md)
> §2.4 的一句结论「放大的是**缩放系数**而不是距离：位置由天球方向决定，改距离会把恒星推出窗外」。
> 那句在当时成立（距离被写死在 14.3 m），现在有了逐窗的到站距离与逼近时间线，
> 改距离正是要的效果；§2.4 的其余参数（1.4 s、三次缓出、起点 0.05）继续有效。

## 2. 每条变更的展开

### 2.1 动画量从半径换成距离

- **原来的设计**（`../design/sky-backdrop-and-approach.md` §3.1 原文）：`radiusM = photosphereRadiusM * scale`，
  `centerWorldM = eyeWorldM + direction * starDistanceM`（`starDistanceM` 是常量），
  `beginStarApproach()` 压到 `0.06`、`advanceStarArrivalZoom()` 用三次缓出升到 `1.0`，1.4 s。
- **新的设计**：`R = tan(θ_arrival) × d_arrival` 恒定；`d(p) = d_arrival / scale(p)`，
  其中 `scale(p) = s0 + (1 − s0) · easeOutCubic(p)`、`s0 = d_arrival / d_start`。
  于是 `θ(p) = atan(R / d(p))` 与旧实现**逐帧相同**（单测断言的差值 < 1e-9）。
  `d_start` 由"起点角径 = 到站角径 × 0.05"反算，再被 `APPROACH_MAX_START_DISTANCE_M = 300 m` 封顶。
- **为什么改**：旧做法在 VR 里能看出来 —— 立体视差恒为 0.25°、侧头 0.3 m 天体角位置一丝不动；
  真实的逼近应该从"视差≈0"连续增到"视差 0.25°/1.2°"（设计 §3.2 表）。
- **影响**：`star/StarLayerLayout.kt`（去掉 `apparentScale`、新增 `positionEyeWorldM`）、
  `star/adapter/StarLayer.kt`（冻结定位眼、`setApproachProgress`）、
  `universe/PortholeSpace.kt`（`starApproachProgress` / `starApproachReadout` / `hasStarLayer`）、
  `tablet/PortholeEditorHost.kt`（`startStarArrivalApproach()` 与演示状态机）、
  `app/src/test/.../StarLayerLayoutTest.kt`（半径恒定、球心随距离变）。
- **没覆盖的**：
  - **起点距离仍是暂定值**。设计 §3.4 要求"P0 远平面出数前不许写死 `d_start`"，本次的做法是
    "按 0.05 角径反算、再用 300 m 封顶"，14° 到站角下实际起点约 286 m。P0 出数后要么确认，
    要么把上限改成"实测远平面 × 0.8"，此时起点角径会变大（弹出更明显）。
  - **行星 / 星系层的"扑面"** 没动：它们仍是 `apparentScale` 那套，本次只改恒星层。

### 2.2 定位眼与实时眼分离

- **原来的设计**：位置与公告板朝向都用同一个实时眼位。
- **新的设计**：`StarLayerEntities.anchorEyeWorldM` 在挂上那一刻冻结，**只用于定位**；
  公告板法线仍用实时 `eyeWorldM`（板面必须正对玩家，否则日冕被看扁）。
- **为什么改**：阶段 A 让天球根跟着眼睛平移，如果位置也按实时眼算，天体永远贴在视野里 ——
  那是"无限远"的行为，"走动时角位置平移"这条视差判据就永远验不出来。
- **影响**：`StarLayerLayout.placementOf` 的两个眼位参数、`StarLayer.moveSkyRoot` 的说明。
- **没覆盖的**：真实视差**只能真机侧头验**（模拟器头姿位置恒为零，KB C34）。

### 2.3 演示时间线与读数

- **新增**：`DebugSwitches.DEBUG_APPROACH_DEMO`（默认 `false`，本次验收时临时为 `true`）。
  时间线：等 6 s → `beginStarApproach()` → 停 0.5 s → `startStarArrivalApproach()` →
  每 0.2 s 打一行 `APPROACH-DEMO` → 进度到 1 停下。
- **读数里为什么要有"光球局部坐标"**：距离是纯数学算出来的，**只有 ECS 坐标能证明实体真的被挪了**。
  模拟器截不到空间层（KB C20），日志是唯一现场证据。
- **没覆盖的**：人眼观感（起点的"亮盘"是否读得出、逼近的加速感是否对）仍 `未验证`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/sky-backdrop-and-approach.md` | §0 结论 3、§3.1 从"现状：是放大"改成"已改成逼近"；§5 阶段表 E 标 ✅ 并加进度段；**顺手修正 §5 的「G 的进度」**：③（按形态画）与 ⑤（普朗克 × CIE 星色）其实已完成，只有 ④（星云按发射线定色）没做 |
| `docs/design/universe-visuals.md` | §6.13 的"放大的是缩放系数而不是距离"等结论改成距离动画，并指向本报告 |
| `docs/changes/2026-11-02-star-anchor-and-arrival-window.md` | §2.4 的那句旧结论加"已被阶段 E 推翻"的指针 |
| `docs/changes/2026-11-02-data-fidelity-and-start-location.md` | §5 第 1 条加"同日后续 ③⑤ 已完成"的指针 |
| `docs/changes/README.md` | 加一行索引 |
| `docs/handover/handoff-2026-11-02.md` | 新增 §1.9（阶段 E），修正 §1.4 旧结论、单测条数与 `STAR_ARRIVAL_APPROACH_SECONDS` 名字 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `StarApproachTest`（11 条） | 半径反算、20 倍距离比、与旧三次缓出**逐帧角径一致**（<1e-9）、单调性、夹取/NaN、封顶、非法参数拒绝 | 模拟器已验证（JVM 单测） |
| 单测 `StarLayerLayoutTest`（7 条） | 半径恒定、球心随距离变、定位眼与实时眼分离 | 模拟器已验证（JVM 单测） |
| 全量单测 | 74 个测试类 / 788 条用例 / 0 失败 | 模拟器已验证（JVM 单测） |
| 模拟器日志（`DEBUG_START_IN_FRONT_OF_STAR` + `DEBUG_APPROACH_DEMO`） | `星体进入远点状态 逼近=0.00 距=200.0m 半角=1.35° 光球局部=(0.00,-0.05,-200.00)` → 1.4 s 内 `距` 单调 200→10 m、`半角` 1.35°→25.23°、`光球局部.z` 同步从 −200 走到 −10.00 | 模拟器已验证 |
| 人眼：起始角径读得出、逼近加速感、侧头视差 | 未做 | 未验证（需真机） |

## 5. 未决问题

1. **P0 远平面**：起点 286 m（14° 档）是否会被裁掉，模拟器判不了（KB C20/C21）。真机出数前
   `APPROACH_MAX_START_DISTANCE_M` 只是"保守猜测"，不是实测上限。
   **连带一条要看的现象**：起点距离（200–286 m）远在 10 m 天球背景壳**之外**。
   按设计 §2.1 的"背景不写深度、最先画"，它应当照样可见；但模拟器判不了。
   真机上如果起点那颗"亮星"看不见，说明"不透明队列里背景永远先画"这条假设不成立，
   要么把起点距离收回壳内，要么放大壳（受同一个远平面约束）。
2. **阶段 F（impostor ⇄ 真球 0.2 s 交叉）是否还需要**：现在真球在**逼近一开始**就挂上
   （0.7° 时已是真球），域切换点从 2° 移到了"抵达那一刻的 0.7°"，形状差只有几个像素。
   是否还要做交叉淡入，需要单独判断（星点层是批处理网格，单颗星淡出没有现成接口）。
3. **行星层的扑面**：同一套接口可以复用，但到达行星系时窗外主角是行星，compose 时机要单独设计。
