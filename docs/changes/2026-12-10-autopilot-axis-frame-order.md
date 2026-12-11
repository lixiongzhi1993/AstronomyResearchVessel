# 修改报告：自动驾驶轴的帧内顺序（消费 → 释放 → 写）

- 日期：2026-12-10
- 触发：自查发现（BUG-0347 修完后症状仍在，继续排查定位）
- 影响面：设计（`docs/design/flight-controls.md` §1.6）· 代码（`tablet/PortholeEditorHost.kt` 组合根帧序）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补充 | §1.6 只写"自动驾驶：**每帧开头** `releaseSource(AUTOPILOT)`"，未规定相对唯一消费者的位置 | 显式固定「消费（`advanceBy`）→ 释放 → 写（航线段）→ 下一帧消费」 | 实测：写在消费之后时动力学恒读 0（[BUG-0348](../bugs/BUG-0348-autopilot-axis-released-before-consumer.md)） |
| 2 | 设计补充 | 未说明哪些轴源参与每帧释放 | 明确 **手 / 平板 / 轮盘源不参与**，其写 `0` 是"停在这"的意图，会压住自动驾驶 | [BUG-0347](../bugs/BUG-0347-debug-tablet-axis-zero-masks-autopilot.md) |
| 3 | 代码 | `releaseSource(AUTOPILOT)` 在 `advanceFlight` 开头（`advanceSession` 之前） | 移到 `advanceSystemCruise` 调用之前（消费之后、写者之前），原位留注释 | 同上 |

## 2. 每条变更的展开

### 2.1 `AUTOPILOT` 轴的帧内顺序

- **原来的设计**：「每帧开头 `releaseSource(AUTOPILOT)`，航线段结束用 `releaseAxis`，
  这样'这一帧没写'就等于'这一帧没有自动驾驶意图'。」
- **新的设计**：帧内顺序固定为

  ```
  消费（advanceBy → FlightDynamics.step） → 释放（releaseSource(AUTOPILOT)） → 写（advanceSystemCruise / advanceWaypointApproach） → 下一帧消费
  ```

  并写明"不要为了消掉这一帧延迟把航线写者挪到消费之前 —— 航线要读本帧状态"。
- **为什么改**：设计原文只约束了"相对帧边界"，没有约束"相对消费者"。实现按字面取"帧开头"，
  结果释放排在消费之前 ⇒ 动力学每帧读到 `NO_INTENT`，航线写下的转向晚一步、随即被清。
  实测见 BUG-0348（`FLIGHT-INPUT` 打出非零轴、`船头=` 逐位不变）。
- **影响**：`docs/design/flight-controls.md` §1.6；`PortholeEditorHost.advanceFlight` 的释放点。
  既有行为中"航线转向"从**完全不生效**恢复为生效；脚本轴比状态晚一帧被消费（≤1 帧）。
- **没覆盖的**：没有把"帧序"做成编译期 / 单测约束 —— 帧序在组合根，JVM 不可表达，
  只能靠设计条文 + 原位注释 + 日志判据（`船头=` 必须变化）。若后续再出现同类错位，
  应把帧序抽成一个显式的 `FramePhase` 枚举（组合根按枚举顺序执行），而不是继续靠注释。

### 2.2 哪些源参与每帧释放

- **原来的设计**：未写，只隐含在"实体杆每帧 `release`"与"平板轴跨帧有效"两处。
- **新的设计**：只有 `AUTOPILOT` 每帧释放；手 / 平板 / 轮盘意图跨帧有效直到显式 `releaseAxis`，
  因此高优先级源写 `0`（如 `tablet axis yaw 0`）等于"我要它停在 0"，必须走 `setAxisOrRelease`。
- **为什么改**：BUG-0347 的根因就是这条缺失（调试命令用 `setAxis(..., 0f)` 永久压住自动驾驶）。
- **影响**：`flight-controls.md` §1.6；`DebugCommandParser` 的 `tablet axis` 帮助文案。
- **没覆盖的**：轮盘 / 滑条在手指离开时的 `releaseAxis` 时机未在此次改动中复核（不在本次范围）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/flight-controls.md` | §1.6「每帧纪律」补显式帧序 + 轴源是否参与释放 + 反例指针 |
| `docs/bugs/BUG-0348-autopilot-axis-released-before-consumer.md` | 新建缺陷记录（现象 / 根因 / 修复 / 复测清单） |
| `docs/bugs/BUG-0347-debug-tablet-axis-zero-masks-autopilot.md` | 状态改为已修复；补"修完后症状仍在 → 暴露第二层根因 0348" |
| `docs/bugs/README.md` | 症状表 + 索引表各加 BUG-0348 一行；0347 状态与验证更新 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| A/B：`land 100 2` + `route start LAND\|火星\|0\|0` | 修前 `船头=` 12 s 逐位不变、卡 `SEEKING`；修后连续变化、升 `SUPERCRUISE` | 模拟器已验证 |
| 全流程到站 | `SEEKING → APPROACH（摆平）→ DESCENT → DOCKED`，`离面 5 m`、`阶段=FINISHED 停靠=true` | 模拟器已验证 |
| 单元测试 | `:app:testDebugUnitTest` 全绿 | 模拟器已验证 |

## 5. 未决问题

1. **帧序要不要变成显式阶段枚举**：现在的正确性只靠注释与设计条文。若再出现一次同类错位，
   建议抽 `FramePhase` 并在组合根按枚举顺序执行（代价：组合根大改，收益：可断言）。
2. **一帧延迟是否可接受**：比例控制下未观察到振荡（A/B 中姿态连续收敛、无过冲可见），
   但没做长航线（多航点）稳定性测量。
3. **真机同形态**：真机没有 `tablet axis` 入口，0347 的调试命令路径不适用；
   0348 的帧序问题与设备无关（纯组合根顺序），真机应同样受影响、同样已修，但未在真机复测。
