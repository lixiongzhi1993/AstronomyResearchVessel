# BUG-0035 拖标定物会把"标定姿态"写进飞行姿态，转向后一拖就把航向重置

- 编号：BUG-0035
- 首次报告：2026-11-04（概念复核时自查发现，非用户报告）
- 模块：`tablet`（`PortholeEditorHost.updateNavSphere`）· `navsphere`（`NavAnchorPose` / `NavAnchorDrag`）
- 状态：**已修复**（2026-11-04 S5：写回改为 `session.setModelAttitude(...)`，只写 `Δ`）

## 1. 现象

| 项 | 内容 |
| --- | --- |
| 关键词 | 拖完标定物航向变了 / 抓一下飞船就不朝刚才那个方向了 / 转向后拖模型星空跳一下 / 窗外的星跑到别处 / 房间↔船相对位姿没存住 |
| 可观察行为 | 先用轮盘把船转向（例如偏航 60°），停稳，再抓标定物拖一下。松手瞬间窗外星空会**跳回开局朝向**（航向被重置），而不是保持转向后的朝向 |
| **不成立**的行为 | ① 不是"模型跟着轮盘转"（那是 [BUG-0033](BUG-0033-anchor-model-rotates-with-wheel.md)，已修）；② 不是"抓握没拦住飞行"（停稳门控有效）；③ 拖动本身的方向数学没问题（`NavAnchorPose` 的最小旋转是对的），错的是**写回到哪个量** |

## 2. 复现条件

- 环境：模拟器（`nav anchor grab` / `nav anchor release` 注入即可）。
- 前置：`session.state.attitude != initialFlightAttitude()`（先转向或先 `nav anchor rot`）。
- 步骤：① `turn 60 0`（或 `nav anchor rot 60`）；② `nav anchor grab` 拖动；③ 读 `SKY-FLIGHT` 的 `rotation=`。
- 必现程度：**必现**（只要 `Δ ≠ A`）。当 `Δ == A` 时（开局、且从未转向）看不出问题。

## 3. 根因

`PortholeEditorHost.updateNavSphere` 里，拖动以**模型姿态**为基准算新姿态，算完又把它
当作**飞行姿态**写回：

```kotlin
val pose = ShipAnchorPose(positionM = anchorPosition, attitude = navAnchorAttitude)
val dragged = navAnchorDrag.update(pointer, pose, gripHeld)
if (dragged != null) {
    navAnchorPositionM = dragged.positionM
    navAnchorAttitude = dragged.attitude          // 模型姿态（房间↔船）
    session.resetAttitude(dragged.attitude)       // ← 写进了飞行姿态（飞船↔宇宙）
}
```

（`PortholeEditorHost.kt` 3203 / 3220–3224）

`navAnchorDrag.update` 内部是 `newAttitude = (delta * basePose.attitude)`，基准就是传进去的
`pose.attitude`。2026-11-04 之前 `pose.attitude` 直接取 `state.attitude`，所以"基准 = 被写的量"，
两者同源、看不出问题；改成独立的 `navAnchorAttitude` 之后基准与写回目标**不再是同一个量**，
于是 `A := δ · Δ`，把此前由轮盘累积的航向整个丢掉。

量级：转向 60° 后再拖，等效于把 `A` 从"飞船在宇宙里的朝向"改成"模型在房间里的朝向"，
窗外星空按 `R = cabinFrame · skyMount · A⁻¹` 整体转掉 60°。

> 这条是 2026-11-04 引入的**回归**：修 BUG-0033 时只加了状态、没有同步写回路径。

## 4. 修复（已实施 2026-11-04 S5）

```kotlin
val dragged = navAnchorDrag.update(pointer, pose, gripHeld)
if (dragged != null) {
    navAnchorPositionM = dragged.positionM
    navAnchorAttitude = dragged.attitude
    session.setModelAttitude(dragged.attitude)   // ← 只写 Δ（船↔舱）；R 不动
}
```

- `resetAttitude` 已被 `FlightSession` 删掉，取而代之的是两个**互斥**入口：
  `setModelAttitude(Δ)`（抓握 / 标定）与 `resetShipAttitude(A)`（跃迁对准 / 重定位）。
- `A` 不再可写：它是 `shipAttitude` 只读属性 `= (R⁻¹Δ).normalized()`。
- `setModelAttitude` 只改 `modelAttitude`，**不碰 `skyRotation`** ⇒ 松手时窗外星空不跳。

> 修法定稿于 [ADR-0015](../architecture/ADR-0015-delta-sky-rotation-split.md)：
> 状态改成 `Δ`（`modelAttitude`）+ `R`（`skyRotation`），`A` 只读导出。
> **不要**退回"最小修法 `A := δ∘A`" —— 那只是把"写错量"换成"手工拼增量"。

**不变式**：

> 抓握标定前后 `skyRotation` 逐分量不变（窗外画面不跳）；
> `modelAttitude` 变成拖动结果；`A` 随之改变。
> 已写成 `DualFrameTest` 的两条：`抓握标定保持 R 逐分量不变` ·
> `抓握标定后 A = R⁻¹Δ`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码读证（基准与写回目标不同源） | 成立 | JVM 静态（读码） |
| 纯函数单测（抓握前后 `R` 恒定、`A` 改变） | `DualFrameTest` 2 条全绿 | `JVM 已验证` |
| 全量单测 | 126 类 / 1261 例 / 0 失败 | `JVM 已验证` |
| 模拟器：`turn 60 0` → `nav anchor grab` → 读 `SKY-FLIGHT rotation=` | 待跑 | `未验证` |

## 6. 复测清单（修完每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.*"
adb shell am broadcast ...   # 或调试指令：turn 60 0 / nav anchor grab / nav status
```

- 日志判据：拖动前后 `SKY-FLIGHT: rotation=` 不应回到开局那一行；`nav status` 的
  `天球(R)` 读数在拖动期间**逐位不变**，`模型(Δ)` 与 `船头(宇宙)` 变。
- 单测判据：`setModelAttitude` 只写 `Δ`；`R` 恒定（`DualFrameTest`）。

## 7. 踩坑教训

- **"加一个字段"不等于"改对了一个量"。** 加独立状态时必须同时检查：谁写它、谁读它、
  **谁把它写回别处**。这里就是第 3 条漏了。
- 两个旋转量（房间↔船、飞船↔宇宙）共用一个变量时，任何一边的改动都会污染另一边；
  症状会表现为"另一个功能突然坏了"，极难从现象反推到根因。

> 如果只能留一句：**一个量只允许一个所有者；写回路径要跟新增状态一起改。**
