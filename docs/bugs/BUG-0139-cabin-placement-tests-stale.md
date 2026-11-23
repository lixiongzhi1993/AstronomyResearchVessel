# BUG-0139：改了舱内默认摆位，`TabletPlacementTest` 还在断言"平板在正前方"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-19 |
| 最后更新 | 2026-11-19 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（`TabletPlacement`）、测试 |
| 回归锁 | `TabletPlacementTest`（7 例，断言"方位角 45°、在右手侧"） |
| 相关文档 | [2026-11-19 修改报告](../changes/2026-11-19-world-horizon-landing-and-cockpit-placement.md) §2.5 · `docs/design/cockpit-systems.md` §7.1 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `TabletPlacementTest` | 全量单测里唯一红的 suite |
| `assertEquals(0f, pose.positionM.x, 1e-4f)` | 失败断言原文：期望平板在正前方（x = 0） |
| `tablet sits in front of a player looking along minus Z` | 三个失败用例之一 |
| `tablet follows the player when they face plus X` | 同上 |
| `looking straight down still places the tablet horizontally ahead` | 同上 |

**可观察的行为**：

- `:app:compileDebugKotlin` 0 错误，但 `:app:testDebugUnitTest` 报
  `2591 tests completed, 4 failed`，其中 3 例来自 `TabletPlacementTest`。
- 失败断言读的都是"平板应在 x = 0 / z 不变 / facing = +Z"，即**旧的正前方摆位**。

**不成立的行为**：

- 不是摆位算错了：`tabletPoseNearViewer` 在 `headForward = −Z` 时给出的水平方位是 +45°，
  与需求 5b 的"中央 45° 全角清空、装置分在两侧"一致。
- 不是浮点抖动：期望值与实际值差 0.566 m（sin45° × 0.80 m），不是 1e-4f 量级。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM（`:app:testDebugUnitTest`） |
| 前置 | 已实施需求 5b（默认方位 `CABIN_SIDE_AZIMUTH_DEGREES = 45°`） |
| 步骤 | 1. `.\gradlew.bat :app:testDebugUnitTest` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：需求 5b 把默认摆位从"正前方"改成"右手侧 45°"，实现改了、**断言没改** ——
测试仍然把"x = 0、z 不变"当成正确行为。

- 根因 A（`app/src/test/java/com/spacetraveler/tablet/TabletPlacementTest.kt:17`）：
  三个用例写死了"正前方"的坐标。`tabletPoseNearViewer` 新增 `azimuthDegrees` 入参时
  （同一次改动）测试没有跟着参数化，于是同一次提交里"实现正确 + 测试过期"。

**为什么以前没发现**：改实现的那一轮只跑了 `:app:compileDebugKotlin`，
没有跑 `:app:testDebugUnitTest`；而编译通过给了"改完了"的错觉。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 三个用例改成断言**方位角**（45°）与"在右手侧"（面向 +X 时是 +Z 侧），不再写死坐标 | `app/src/test/java/com/spacetraveler/tablet/TabletPlacementTest.kt` |
| 2 | 新增 `azimuthDegrees(...)` 辅助函数（用 `atan2` 求"头 → 装置"相对前向的水平角） | 同上 |

**不变式**：

> `tabletPoseNearViewer(head, forward)` 的水平方位角恒等于 `CABIN_SIDE_AZIMUTH_DEGREES`，
> 且装置落在玩家的**右手侧**；中央 45° 全角视野内没有任何装置。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "com.spacetraveler.tablet.TabletPlacementTest"` | 7 例全绿 | `模拟器已验证` |
| `:app:testDebugUnitTest`（全量） | 2 591 例 0 失败 | `模拟器已验证` |
| 模拟器里"装置真的在两侧、中央视野空着" | **未做截图取证** | `未验证` |

**未验证的部分**：

- 装置在模拟器里的实际位置与面板可读性（平板近侧边缘只留 1.7° 余量）。
- 另一条同批失败是 `SurfaceViewPreviewTest > 单帧光栅化成本在可接受量级`（55 ms 粗筛），
  单独跑通过、全量并发时偶发超限 —— 属机器负载抖动，不在本记录范围内。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.tablet.TabletPlacementTest"
.\gradlew.bat :app:testDebugUnitTest
```

人工判据（模拟器）：

- `adb logcat -s SpaceTraveler | Select-String "CABIN-LAYOUT"`：应有读回 / 写回记录；
- 启动 Stage 后正前方 45° 全角内应看不到任何装置。

## 7. 踩坑教训

1. **"改实现不跑测试"是最常见的红基线来源**：编译通过只说明类型对，
   而摆位这类几何断言根本不在编译期检查范围内。
2. 断言要写在**产品口径**上（方位角、"在右手侧"），不要写死在坐标上 ——
   距离与下沉量这些会被视场推导反复微调的常量一改，坐标断言就全红。

**如果只能留一句**：改了默认摆位（或任何几何常量）的那一轮，必须把同名测试一起跑一遍。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-19 | JVM | 实施需求 5b 后跑全量单测 | —（首次） | — |

## 9. 未决 / 边界

- 平板与星图桌的**重启恢复**（`CabinLayoutStore`）只有 JVM 编译级验证，
  模拟器上"摆好 → 杀进程 → 重进"的读数未取证。
