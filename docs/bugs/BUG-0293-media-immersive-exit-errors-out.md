# BUG-0293：退出沉浸后播放器再也播不动，读数停在 `phase=ERROR 错误=全景网格为空（平面）`

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-06 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `media`（`adapter/MediaImmersiveRig`） |
| 回归锁 | `MediaProjectionTest`（投影 → 是否全景）+ `PanoMeshTest`（半经度 0 ⇒ 空网格）；`MediaImmersiveRig` 的非全景守卫靠日志判据复测 |
| 相关文档 | [`changes/2026-12-06-media-panoramic-immersive.md`](../changes/2026-12-06-media-panoramic-immersive.md)、[`design/media-player-app.md`](../design/media-player-app.md) §3.4 |

## 1. 现象（关键词优先）

> **用户原话**：（自查发现，非用户报告）

| 关键词 | 说明 |
| --- | --- |
| `全景网格为空（平面）` | 会话状态里留下的一行错误文案，`media status` 直接可见 |
| `phase=ERROR` | 读数相位被错误态钉死，后续 `media play` 无效 |
| 退出沉浸 / 切回平面 / 播不动 | 触发动作 |
| `MEDIA-IMMERSIVE` | 相关日志通道前缀 |

**可观察的行为**：

- 360° / 180° 沉浸播放正常；切回平面（`media projection 2d`）之后，`media status` 读出
  `phase=ERROR 错误=全景网格为空（平面）`，之后再发 `media play` 也不出画面。
- `logcat` 里在那一帧前后有 `MEDIA-IMMERSIVE: 已建球面 …` 与退出沉浸的 Stage 日志。

**不成立的行为**（用来排除误解）：

- 不是播放器坏了：同一时刻 `MEDIA-PLAYER: onPrepared` / `onVideoSizeChanged` 仍在正常回调，
  窗口预览面也重建成功（`MEDIA-SCREEN: 已建预览面 …`）。
- 不是 Stage 切换失败：`MEDIA-STAGE[projection]: 已打开 UniverseStage（第 1 次）` 明确成功。
- 不是网格生成代码算错：`buildPanoMesh(90f)` / `buildPanoMesh(180f)` 的顶点数（2145）一直正确。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（Emulator 6.2.1 / Spatial SDK 6.2.8） |
| 前置 | 系统显示屏已打开，正在播 360° 全景（`immersive=是`） |
| 步骤 | 1. `media projection p360` → 2. 等沉浸 Stage 打开 → 3. `media projection 2d` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：切换回平面时，状态里的 `projection` **先**变成 `FLAT_MONO`，而
`MediaImmersivePage` 的**退出动画期间仍留在组合树里**，它按"半经度 0"重建网格，
得到 0 顶点，于是把"网格为空"当成一次**会话级错误**写进状态机 —— 而 `ERROR` 相位不会自己收回。

- 根因 A（`media/adapter/MediaImmersiveRig.kt:rebuild`）：只判"场景句柄在不在"，
  没判"这个投影该不该有球面网格"。`FLAT_MONO.halfLongitudeDegrees == 0f` ⇒
  `buildPanoMesh(0f, …)` 返回 0 顶点 ⇒ 走 `session.onError("全景网格为空（平面）")`。
- 根因 B（`media/adapter/MediaImmersiveRig.kt:attach`）：同一帧里 `attach` 也会重跑，
  同样没有非全景守卫，于是错误被写了不止一次（日志里同一条出现 3–4 次）。

两条**各自都能单独造成**现象：A 让错误被写下，B 让它被反复确认（即使 A 只写一次，
`ERROR` 也已经落在状态机里）。

**为什么以前没发现**：平面 ↔ 沉浸的往返从来没在本轮实现里跑过完整一圈；
第一次只验了"进沉浸"，退出用的是关窗口（走 `ON_DESTROY`，整份状态被丢掉，错误被一起清掉）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `attach()` 在 `!project.isPanoramic` 时**直接返回**，只打一行日志，不建网格、不报错 | `media/adapter/MediaImmersiveRig.kt` |
| 2 | `rebuild()` 加同样的守卫（兜底：`rebuild` 也会被 `onPlayerAttached` 直接调到） | `media/adapter/MediaImmersiveRig.kt` |
| 3 | `setProjection()` 对非全景返回 `false` 且**保持当前球面**，让调用方先退 Stage | `media/adapter/MediaImmersiveRig.kt` |

**不变式**：

> 只有 `projection.isPanoramic == true` 时才允许调用 `buildPanoMesh`；
> 非全景投影在任何时刻都**不产生**会话级错误。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `MediaProjectionTest` / `PanoMeshTest` 全绿；JVM 侧确认平面投影的半经度为 0 | `模拟器已验证` |
| 模拟器往返 | 平面 → 360 → 平面 → 180 → 180 SBS → 平面 → 隐藏 → 显示，全程 `media status` 无 `ERROR`；日志只剩 `MEDIA-IMMERSIVE: 收到非全景投影 平面，本页即将关闭，保持现状` | `模拟器已验证` |
| 截图 | 三形态（`verify_flat.png` / `verify_180.png` / `verify_360.png`）均有画面 | `模拟器已验证` |

**未验证的部分**：

- 180 SBS → 平面这条路径只跑过一次（同一守卫覆盖，但没有单独计数）。
- 真机未测。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.media.*"
```

人工 / 日志判据：

- `media projection p360` → 等 3 s → `media projection 2d` → `media status`，
  **不许**出现 `phase=ERROR`；
- `logcat | Select-String "全景网格为空"` 必须 **0 行**。

## 7. 踩坑教训

1. **"退出中的页面"是最容易报错的时刻**：投影状态已经翻页，而旧页面的组合树还在。
   任何"按当前状态重建资源"的代码都必须能处理"这个状态不该由我来表达"。
2. **会话级错误是有毒的单向门**：`onError` 一旦写进状态机，后续正常回调也拉不回来。
   凡是"守卫条件不满足"这种**预期内**的情况，只能打日志，不能用 `onError`。
3. 把"守卫"写成两个入口各一份很别扭，但 `rebuild` 确实会被 `onPlayerAttached` 绕过 `attach` 调到 ——
   只守 `attach` 是不够的。

**如果只能留一句**：退出沉浸那一帧的页面不是"错误现场"，而是"该安静退场的现场"——
不满足渲染条件就 return，绝不要写进会话错误。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-06 | 模拟器 6.2.1 | 360° 沉浸中切回平面 | —（首次） | — |

## 9. 未决 / 边界

- 无。这一条只涉及 `MediaImmersiveRig` 的两个入口；`MediaScreenRig` 只画平面网格，不受影响。
