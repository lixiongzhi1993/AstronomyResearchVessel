# BUG-0369 握拳被一帧剑指判决打掉抓握键

- 首次报告：2026-12-11（`CabinFistKeysTest.握拳抖动不掉抓握键` 红）
- 模块：`gesture/GripHold`、`tablet/CabinFistKeys`
- 状态：已修复 · JVM 已验证 · 真机复验未做

## 1. 现象

**关键词**：抓握键闪断 / 推杆推到一半被放开 / `CABIN-HAND: 握拳结束` 紧跟 `握拳开始` / 推杆推不动 / 握拳抖动 / 剑指 / `SWORD` / `blockedByOtherGesture` / `GripHold`

可观察行为：

- 玩家握拳抓住推杆或物体后，手形抖动的那几帧里抓握键变成 `false`，物体被放开，再握回去重新建偏移 —— 观感是"推杆推不动 / 抓着抓着掉了"。
- `CabinFistKeysTest.握拳抖动不掉抓握键` 失败（断言"0.25 s 内的手形抖动不能松手"）。

**不成立的行为**（用于排除误解）：

- 不是"捏合把抓握抢走"：`PinchHold` 给的是去抖后的稳定值，稳定捏合仍应立刻松手。
- 不是手部数据缺失：用例里手部数据逐帧都在（`valid = true`）。
- 不是分类器把四指全蜷判成剑指（那是 [BUG-0305](BUG-0305-cabin-grab-never-enters-hit-test.md)）。

## 2. 复现条件

- 环境：JVM（确定性，`FakeClock` + `HandGestureSynthesis`）
- 前置：`GripHold` 已持有（连续 8 帧 FIST）
- 步骤：让后续 5 帧分类成 `HandGesture.SWORD`（真机握拳抖动的实际形态：食指 / 中指伸直、无名指与小指蜷起）
- 必现

## 3. 根因

`HandGripSignalReader.of` 把**分类器这一帧的瞬时判决**当成"被别的语义占住"：

```kotlin
val blocked = evidence.gesture == HandGesture.PINCH || evidence.gesture == HandGesture.SWORD
```

而 `GripHold.next` 对 `blockedByOtherGesture` 的处理是**立刻**松手（`ended = true`）。
于是剑指闪一帧 ⇒ 抓握掉一帧；真机实测 3 s 内出现 8 次握拳进入（2026-12-09），
每次抖动都会打断一次抓握。

同文件正上方的注释本身就写着相反的意图：

> 分类器已经按优先级挑过……所以"判决不是握拳但有手指蜷着"就是过渡姿势，不算被别的语义占住。

**代码与它自己写明的设计口径冲突** —— 按 [`design-first-bugfix.mdc`](../../.cursor/rules/design-first-bugfix.mdc) 判 A（设计已覆盖，实现偏离）。

## 4. 修复

- `HandGripSignalReader.of`：不再按瞬时判决置 `blockedByOtherGesture`（恒 `false`）。
  剑指 / 手枪指向按连续量（蜷起根数）处理：剑指是 2 根蜷起 ≥ `HOLD_MIN_CURLED`，属于"继续持有"。
- "同一帧只允许一个语义"改由**调用方**用去抖后的信号挡：`CabinFistKeys` 传的是 `PinchHold` 的稳定捏合。
- 测试 `握拳抖动不掉抓握键` 的抖动形态由 `OPEN_PALM` 改为 `SWORD`：
  整只张开（0 根蜷起）是**真的松手**，其判据在 `持续张开后抓握键会松开`；
  若继续用 `OPEN_PALM`，等于要求"张开手 0.25 s 内也不许松"，会把"放不下"锁成合法行为。

**不变式**（可断言）：已持有的抓握在"剑指闪帧"下必须保持，在"稳定捏合"下必须当帧松开。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests com.spacetraveler.tablet.CabinFistKeysTest --tests com.spacetraveler.gesture.*` | 全绿（含改形后的抖动用例） | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | 通过 | JVM 已验证 |
| 真机握拳抖动 | 未做 | 未验证 |

## 6. 复测清单

1. `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.tablet.CabinFistKeysTest" --tests "com.spacetraveler.gesture.*"`
2. 真机：握住推杆持续 5 s，日志里 `CABIN-HAND: 握拳结束` 不应出现"抖动式"连续进入 / 结束。

## 7. 踩坑教训

- **"立刻"两个字要和判据的稳定性匹配**：设计写"同帧出现捏合 / 剑指时立刻松手"，
  但输入是**单帧分类结果**时，"立刻"就等于"任何一帧误判都生效"。
  要么判据先去抖，要么这条规则只对去抖后的信号生效 —— 不能拿瞬时值执行"立刻"。
- **读文档不能只读代码**：这次代码上方的注释已经写对了意图，代码却是旧口径，
  `--check` 与全量测试是对照两者的唯一手段。所以"编译后必跑全量"不是形式。

> 如果只能留一句：**对单帧判决执行"立刻松手"的规则，等于把分类噪声直接接到状态机上。**
