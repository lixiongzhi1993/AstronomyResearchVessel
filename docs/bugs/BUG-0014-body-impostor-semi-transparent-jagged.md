# BUG-0014：远景行星半透明像没有实体，边缘锯齿严重

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1（首次报告） |
| 影响模块 | `universe`（`PortholeSpace` / `BodyImpostorTexture` / `SkyLayerDrawStyle`） |
| 回归锁 | `BodyImpostorShapeTest`（覆盖度单调、过渡带纹素数、20 px 圆面中间 alpha 数）、`SkyLayerDrawStyleTest`（`BODY_SOLID_DRAW_STYLE` 是 alpha over） |
| 相关文档 | 修改报告 [`docs/changes/2026-11-03-body-impostor-solid-alpha.md`](../changes/2026-11-03-body-impostor-solid-alpha.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前截图是某行星的远景，出现半透明的现象无实体，而且边缘锯齿严重」

| 关键词 | 说明 |
| --- | --- |
| `半透明`, `无实体`, `透过去` | 行星圆面能看见背后的星点与银河带 |
| `锯齿`, `毛边`, `边缘一格一格` | 圆面轮廓随视角轻微变化时边缘"爬行" |
| `远景`, `圆面`, `impostor` | 只在 impostor 阶段（球代理/真球之前）出现 |

**可观察的行为**：

- 系内超巡把某颗行星拉到 14°–30° 半角的距离上，窗外的行星圆面**是透的**：
  银河带的亮带仍然穿过行星画出来，行星边缘能看到背景星点在"行星身上"。
- 行星边缘不是一条光滑的弧线，而是有明显台阶；轻微转头（亚像素级移动）时台阶会跳动。

**不成立的行为**（用来排除误解）：

- 不是深度问题：行星没有被星点挡住或挡错，是**混合方式**把两层叠在一起。
- 不是贴图分辨率不足的整体模糊：行星内部是清楚的，只有**边缘**锯齿。
- 不是 `BUG-0003`（近距进球内）也不是 `BUG-0004`（到站只剩环）：那两条是天体"摆在哪/在不在"，
  这条是天体"画得实不实"。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机（与平台无关：混合模式是材质属性） |
| 前置 | 系内超巡，窗外有天体（行星或主星），处于 impostor 阶段 |
| 步骤 | 1. 进入某行星系并抵达；2. 船上超巡，让目标行星占据视野一角（半角 ≈ 14°–30°）；3. 观察行星圆面与轮廓 |
| 触发概率 | 必现（所有 impostor 天体） |

## 3. 根因

**一句话**：天体 impostor 沿用了星点那套**加法混合 + 常数 alpha 贴图**，
"实体"被混成了"发光贴纸"，而圆面轮廓本身没有抗锯齿。

- 根因 A（路径：`universe/PortholeSpace.kt:attachBodyImpostorIfReady`）：
  材质 blending 取 `SKY_ADDITIVE_DRAW_STYLE.blending`（`BlendingMode.ADD`）。
  加法混合下 `dst = src + dst`，行星圆面的 RGB 与背后的银河带、星点**相加**，
  亮度永远不可能"遮住"背景 —— 观感就是半透明。而且 `ADD` 不写深度，
  行星与背景之间没有任何遮挡语义。
- 根因 B（路径：`universe/BodyImpostorTexture.kt:createBodyImpostorTexture`）：
  贴图是给加法混合准备的 —— 强度写在 **RGB**，**alpha 恒为 255**。
  于是即使把 blending 换成 alpha over，圆面外那圈"本该透明"的方形区域也会变成
  一块实心黑/灰玻璃，把星点全挡住（这就是为什么不能只改 blending）。
- 根因 C（路径：`universe/BodyImpostorTexture.kt` 原贴图 64²）：
  贴片是 `BODY_HALO_SCALE = 2.6` 倍的"圆面 + 外发光"四边形，圆面半径只占半宽的
  `DISC_EDGE_RATIO = 1/2.6 ≈ 0.385`。64 纹素时圆面直径 ≈ 24.6 纹素，
  边缘过渡带（圆面半径的 10%）只剩 **2.5 纹素**；缩到屏幕（常见 3–5 倍）
  一块 20 像素的行星，过渡带不足 1 像素 → alpha 只能取到 0 或 1 = 台阶。

**三条各自都能单独造成现象**：A 造成半透明，B 造成改 blending 之后的新问题，
C 造成锯齿。所以三个必须一起改。

**为什么以前没发现**：设计阶段按"天体与星点同属天球贴片"处理，混合方式没有单独判据；
贴图尺寸只按下限（能看出是个盘）定，没有按"缩到屏幕后过渡带还剩几个纹素"定。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SkyLayerBlending.ALPHA`（`BlendingMode.TRANSPARENT`）与 `BODY_SOLID_DRAW_STYLE` | `universe/SkyLayerDrawStyle.kt` |
| 2 | 新增实体圆面贴图 `createBodyDiscTexture(256)`：alpha = 覆盖度，4×4 超采样 + smoothstep 过渡带 + 临边昏暗 | `universe/BodyImpostorTexture.kt` |
| 3 | 天体层改用 `BODY_SOLID_DRAW_STYLE` + 实体圆面贴图；`depthWrite = false` | `universe/PortholeSpace.kt` |
| 4 | 贴图创建失败（`INVALID_CONTENT`）退化回加法圆面，避免整层天体消失 | `universe/PortholeSpace.kt:resolveBodyLayerPresentation` |
**为什么 `depthWrite = false`**：alpha 材质进的是透明队列，透明采样只做**深度测试**、
不写深度。强行 `depthWrite = true` 会让"方形贴片"按绘制顺序互相切割，
行星互相之间出现方块状缺口（KB C30 同类现象）。天体之间的前后关系靠
`SkyLayerRadii.BODY_IMPOSTOR_RATIO = 0.985` 的绘制顺序保证（impostor 比星点/银河更近）。

**不变式**（写成可断言的形式）：

> 天体 impostor 的圆面内 alpha 恒为 1（完全遮挡背景），圆面外随半径单调降到 0；
> 沿任意半径方向，覆盖度**不得回弹**。

单测 `BodyImpostorShapeTest` 就是按这句话写的（含 20 px 屏幕上"中间值像素数 ≥ 2"）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`BodyImpostorShapeTest` | 覆盖度单调、圆面内亮/圆面外不再二次衰减、过渡带 ≥ 4 纹素、20 px 圆面 ≥ 2 个中间 alpha | `模拟器已验证`（JVM 层） |
| JVM：`SkyLayerDrawStyleTest` | `BODY_SOLID_DRAW_STYLE.blending == ALPHA`、`depthWrite == false`、impostor 半径比 > 星点层 | `模拟器已验证`（JVM 层） |
| JVM：全量 | 986 用例 0 失败 | `模拟器已验证`（JVM 层） |
| 模拟器：启动 | APK 装到 `emulator-5554`，`pid` 存活、无 `AndroidRuntime` 异常 | `模拟器已验证` |
| 模拟器：窗内人眼 | 本环境拿不到空间层画面（KB C20），**没有看到实际圆面** | `未验证` |
| 真机：人眼 | 需确认"行星是不透明的球、边缘光滑" | `未验证` |

**未验证的部分**：

- 圆面轮廓在真机上是否还需要更高的贴图分辨率（256² 是按"缩 3–5 倍"推的，
  真机 FOV 与窗口像素密度不同，可能需要 512²）。
- 实体圆面在**强光背景**（贴着恒星看行星）下临边昏暗的强度是否合适。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.BodyImpostorShapeTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyLayerDrawStyleTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 窗外行星圆面**不允许**透出银河带；把船头缓慢左移右移，轮廓不应出现台阶跳动。
- 日志里**不应**出现 `实体圆面贴图创建失败`（出现即走了退化路径，观感会退回半透明）。

## 7. 踩坑教训

1. **"天球上的贴片"不等于"都该用加法混合"**。星点是光，加法是对的；
   行星是实体，加法必然半透明。分层时要按"这东西遮不遮光"分，不按"它画在哪层"分。
2. **改混合方式必须同时改贴图**。加法贴图把强度放 RGB、alpha 恒 1；
   alpha over 贴图把覆盖度放 alpha。只换 blending 会得到一块实心方玻璃。
3. **抗锯齿要按"屏幕上还剩几个像素"算，不是按"纹素够不够"算**。
   64² 贴图看起来"够清楚"，缩 4 倍后过渡带不足 1 像素，锯齿就出来了。

**如果只能留一句**：加法混合只给纯发光体用，实体必须 alpha over + 覆盖度贴图。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 负责人截图（模拟器/真机未注明） | impostor 阶段的行星 | —（首次） | — |

## 9. 未决 / 边界

- 真机人眼未验收（上面已列）。
- 行星之间的遮挡：目前靠固定的球面半径排序，两颗天体靠到同一方向时仍是"后画的盖住先画的"，
  不是真正的深度排序。近距（真球阶段）由 `ModelEntity` 自己的深度测试处理，不受影响。
