# BUG-0233：贴着视界停靠，远场那层"吸积盘阴影"把整扇窗糊成暖白盘

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-30 |
| 最后更新 | 2026-11-30 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1（2026-11-30 模拟器黑洞视界停靠） |
| 影响模块 | `porthole`（远场天体层 / T2 窗面接管） |
| 回归锁 | 无 JVM 锁（判据是日志行，见 §6）；`HorizonSurfacePreviewTest` 锁住窗面着色器本身 |
| 相关文档 | [BUG-0232](BUG-0232-center-body-t2-band-rejected-by-au-guard.md)、`docs/knowledge-base/pico-emulator/05-observed-limits.md` C93 |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| 整窗暖白 / 窗外一片发光 / 看不到黑地面 | 画面形态 |
| `视直径=176.15°` | `PORTHOLE-SPACE: 天体层已切换` 的读数 |
| `中心天体远场层已收起` 不出现 | 修复前日志判据 |
| 贴视界 / 贴星面 / `landing start` | 触发场景 |

**可观察的行为**：

- 黑洞 `BH-Test A` 视界上 5 m 停靠（`阶段=DOCKED`）时，舷窗里是一整块**暖白发光圆面**，
  看不到 `HorizonSurfacePainter` 该给的"纯黑地面 + 头顶一小块透镜天穹"。
- 同一时刻 `logcat` 每 8 s 打一次 `PORTHOLE-SPACE: 天体层已切换 天体数=1 顶点=4 首天体=BH-Test A 视直径=176.15°`。
- T2 窗面本身是好的：`surface gpu status` 报 `T2=激活 … 窗1[图=有…四边形=可见]`。

**不成立的行为**（用来排除误解）：

- 不是 T2 着色器画错：离线预览（`HorizonSurfacePreviewTest`）里同一 painter 在同一摆位下
  输出"黑地面 + 3.5° 逃逸锥"，色值范围 `R=0..255`（环是暖金、锥内是冷白）。
- 不是窗面没贴图：`图=有`、`四边形=可见`、`SURFACE-VIEW: 曲壳带窗面 128x59 覆盖=57.0%` 在刷。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器 6.2.1 / SDK 6.2.8 / 舱内 Stage |
| 前置 | 舷窗已挂墙（窗 rig 已建）；`landing start` 之前先 `bh` + `surface 5` |
| 步骤 | 1. `bh` 2. `surface 5` 3. `landing start` 4. 等 `DOCKED` 5. 看窗外 / 抓 logcat |
| 触发概率 | 必现（中心天体，恒星 / 黑洞都成立） |

## 3. 根因

**一句话**：行星代理早有"T2 窗面接管就别再画 3D/纸板"的判据，**中心天体没有**。

- 根因 A（`app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt:updateCruiseSkyBodies` / `showSkyBodies`）：

  ```kotlin
  // 修复前：impostor 合批里无条件带上中心天体
  val impostorBodies =
      (if (useCenterSphere) emptyList() else listOf(displayLead)) + impostorPlanets
  ```

  行星那条路会跳过 `surfaceViewBodyLabel`（`updatePlanetSphereProxies` 里 `if (sky.label == surfaceViewBodyLabel) return@forEach`），
  中心天体的 impostor / 真球两条路都**没有**这条判据。
- 为什么它会"糊满整窗"：远场那层圆面是按**发光区** `3 R_s` 定尺寸的（黑洞的吸积盘阴影，
  `CenterBodySurface` 的 `ACCRETION_SHADOW`）。站在 `1 R_s` 上时它的视直径是 **176°**，
  远场层于是把整扇窗占满，而 T2 窗面四边形画在它后面 ⇒ 窗面被完全遮住。

**为什么以前没发现**：中心天体 T2 窗面此前从没真正接管过（见 [BUG-0232](BUG-0232-center-body-t2-band-rejected-by-au-guard.md)），
所以"远场层没让位"这件事没有暴露的机会。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增判据 `t2PaneIsShowing(label)`：T2 已接管**且**确实有一扇窗的四边形带贴图且可见 | `PortholeSpace.kt` |
| 2 | 中心天体真球分支：被 T2 接管时不建 / 不摆位，`setVisible(false)` 收起星体层 | `updateCruiseSkyBodies` |
| 3 | impostor 合批：被 T2 接管的中心天体不进批次 | 同上 + `showSkyBodies` |
| 4 | 档位账本：T2 接管时记 `RenderTier.SHELL`（与行星代理同口径） | 同上 |
| 5 | `showSurfaceView` 开头加 `if (skyRigs.isEmpty()) return false`：没有窗 rig 时接管门不许"空真"通过 | `PortholeSpace.kt:showSurfaceView` |
| 6 | 新增去重日志 `PORTHOLE-SPACE: 中心天体远场层已收起（T2 窗面接管） 天体=<名>` / `…已恢复` | `logCenterFarField` |

**不变式**：

> T2 窗面正在画某颗中心天体（四边形有贴图且可见）时，窗外**不得**再出现该天体的
> impostor 纸板或星体层真球；反之窗面不可见时远场层必须恢复。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 logcat | `SURFACE-BAND: 进入曲壳带 天体=BH-Test A 类型=黑洞 半角=81.43°` → `PORTHOLE-SPACE: 中心天体远场层已收起（T2 窗面接管） 天体=BH-Test A` → `SURFACE-VIEW: 曲壳带窗面 128x59 覆盖=57.0% 纹素地距=12.6m` | `模拟器已验证` |
| 模拟器像素 A/B | 修复前窗区均值 **143**（暖白盘）→ 修复后 **34**（黑地面）；整帧均值 99.77 → 64.33 | `模拟器已验证` |
| 门控回归 | 未建窗 rig 时（窗挂"悬浮"位）不再宣布接管：`surfaceBandStatusText()` 为 `null`、`T2=未激活` | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 6. 复测清单

1. `bh` → `surface 5` → `landing start`，等 `阶段=DOCKED`。
2. `logcat` 必须有 `中心天体远场层已收起（T2 窗面接管） 天体=BH-Test A`，且**不再**出现
   `天体层已切换 … 视直径=176.15°` 的重复刷屏。
3. `surface gpu` 必须同时报 `T2=激活 … 窗1[图=有…四边形=可见]`。
4. 起飞 / 离开（`landing takeoff` 或 `surface 1000`）后必须出现 `…远场层已恢复`，窗外重新有星光。

## 7. 踩坑教训

- **"谁接管这颗天体"是一个判据，必须一处定义、所有层都读它**。行星代理有、中心天体没有，
  就是这次漏掉的全部原因。
- 接管门的 `all {}` 在集合为空时是**空真**：没有窗也会宣布"已接管"。
  凡是"每一扇窗都就绪"的判据，都要先挡住 `空集`。
- 模拟器截图在贴地场景会冻结（KB C93），这次是靠"窗区均值 143 → 34"的 A/B 才拿到像素证据；
  之后的复测优先看日志行，不要再花时间换截图通道。

如果只能留一句：**接管判据要覆盖到所有会画这颗天体的层，包括"远场那层纸板"。**
