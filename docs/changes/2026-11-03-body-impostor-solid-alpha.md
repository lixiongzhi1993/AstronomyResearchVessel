# 修改报告：天体 impostor 改实体材质（alpha over + 覆盖度贴图）

- 日期：2026-11-03
- 触发：用户反馈（远景行星半透明无实体、边缘锯齿严重）
- 影响面：设计 · 代码（`universe`）

> 缺陷本身的现象 / 根因 / 复现历史见 [`docs/bugs/BUG-0014`](../bugs/BUG-0014-body-impostor-semi-transparent-jagged.md)。
> 本报告只记"设计从什么改到什么，为什么"。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 天体 impostor 与星点共用**加法混合**（`SKY_ADDITIVE_DRAW_STYLE`） | 独立 `BODY_SOLID_DRAW_STYLE`：**alpha over**（`SkyLayerBlending.ALPHA` → `TRANSPARENT`），`depthWrite = false` | 实体遮光，加法必然半透明 |
| 2 | 设计修正 | 贴图"强度写 RGB、alpha 恒 255"（加法口径） | 新增 `createBodyDiscTexture`：**alpha = 覆盖度**、RGB = 临边昏暗后的亮度 | alpha over 需要覆盖度 |
| 3 | 设计修正 | 贴图边长 64（只保"能看出是个盘"） | 实体圆面 **256²**，4×4 超采样 + smoothstep 过渡带（带宽 10% 圆面半径） | 缩到屏幕后过渡带必须 ≥ 4 纹素 |
| 4 | 观感新增 | 圆面是均匀色盘 | 圆面内部**临边昏暗**（边缘亮度 0.70×中心，`LIMB_DARKENING = 0.30`），圆面外保持临边亮度、由 alpha 承担衰减 | 避免"四周一圈黑边"看起来像贴纸 |
| 5 | 容错新增 | 贴图建不出来 → 实体创建抛异常 → **整层天体消失** | `resolveBodyLayerPresentation`：失败时退回加法圆面（观感半透明，但天体还在） | KB C30：全透明位图会被 `TextureResource.create` 拒绝 |

## 2. 每条变更的展开

### 2.1 混合方式：加法 → alpha over

- **原来的设计**：`universe/SkyLayerDrawStyle.kt` 只有两个策略，天体与星点/银河都用
  `SKY_ADDITIVE_DRAW_STYLE = SkyLayerDrawStyle(BlendingMode.ADD, depthWrite = false)`。
  理由是"天球上的一切都是发光贴片"。
- **新的设计**：新增第三种混合 `SkyLayerBlending.ALPHA`（映射到 SDK `BlendingMode.TRANSPARENT`）
  与 `BODY_SOLID_DRAW_STYLE = SkyLayerDrawStyle(blending = ALPHA, depthWrite = false)`。
  天体层材质一律用它。
- **为什么改**：加法混合 `dst = src + dst`，行星圆面与背后的银河带**相加**，
  永远不可能遮住背景 —— 这正是用户看到的"半透明、没有实体"
  （见 `BUG-0014` §3 根因 A）。
- **为什么 `depthWrite` 仍是 false**：alpha 材质走透明队列，透明阶段只做深度测试不写深度。
  在这条路径上写深度会把"方形贴片"的边界切出来（方块状缺口）。
  天体之间的前后关系改由 `SkyLayerRadii.BODY_IMPOSTOR_RATIO = 0.985`
  （比星点层 0.99 / 银河层 0.995 更近）的**绘制顺序**保证。
- **影响**：`SkyLayerDrawStyle.kt`、`PortholeSpace.kt`（`toSdkBlending` 多一个分支）。
- **没覆盖的**：真正需要"天体互相遮挡"的场景（两颗天体在同一方向、角距小于各自角径）
  仍由绘制顺序决定，没有逐像素深度排序。近距真球阶段不受影响（那走 `ModelEntity` 自己的深度测试）。

### 2.2 贴图口径：强度 → 覆盖度

- **原来的设计**：`createBodyImpostorTexture` 把圆面强度写进 **RGB**，alpha 恒 255。
  这在加法下等价于亮度，在 alpha over 下等价于"一张实心方玻璃"。
- **新的设计**：`createBodyDiscTexture(sizePx = 256)`：
  - 每个纹素 4×4 超采样，覆盖率 `bodyDiscCoverageAt(normalizedRadius)`：
    圆面内（归一化半径 ≤ `DISC_EDGE_RATIO − 半带宽`）alpha = 1，
    过渡带内 smoothstep 降到 0，圆面外 alpha = 0（**不留半透明光晕**，
    星点周围的光晕是另一层 `StarGlareTexture` 的事）。
  - 亮度 `bodyDiscBrightnessAt`：圆面内从 1.0 降到 0.70（临边昏暗，读起来像球而不是圆片），
    圆面外保持 0.70 —— 因为那里 alpha 已经趋 0，再压亮度会形成"暗环"。
- **为什么改**：alpha over 下"覆盖度"必须来自 alpha，否则圆面外那圈方形区域会挡住背景星点。
- **影响**：`BodyImpostorTexture.kt`（新增，旧 `createBodyImpostorTexture` 保留给退化路径与光晕类贴图）。
- **没覆盖的**：真实天体的大气边缘散射（行星的柔和光晕）没有做，当前边缘是"硬"的球面。

### 2.3 分辨率：64² → 256²

- **原来的设计**：64² 只保证"看得出是个盘"。
- **新的设计**：256²，并加了一条单测按**屏幕像素**核算：
  一个 20 px 半径的行星，沿半径方向的过渡带内必须有 ≥ 2 个中间 alpha 值。
- **为什么改**：64² 时圆面直径只有 ≈24.6 纹素（`DISC_EDGE_RATIO ≈ 0.385`），过渡带（10% 圆面半径）≈ 2.5 纹素，
  缩到屏幕 3–5 倍后不足 1 像素，alpha 只能取 0 或 1 → 台阶（用户说的"锯齿严重"）。
  256² 时过渡带 ≈ 24 纹素，缩 5 倍仍有 ~5 像素。
- **影响**：贴图内存 64²→256²，单张 RGBA 从 16 KB 到 256 KB，且**全局共享一张**
  （`sharedBodyDiscTexture()`），与天体的数量无关。
- **没覆盖的**：贴图生成成本（256² × 16 次采样 = 约 100 万次循环）只在首次挂天体时跑一次，
  未在真机上量过耗时；如果启动卡顿明显，可降到 128² 或改成 2×2 超采样。

### 2.4 容错：贴图建不出来时退化

- **原来的设计**：无。实体创建包在 `runCatching` 里，失败只是打一行日志，结果是
  **天体层整层消失**（玩家会以为"前面没有天体"）。
- **新的设计**：`resolveBodyLayerPresentation()`：先试实体圆面，失败则
  `Log.w` 一行 `实体圆面贴图创建失败，天体层退化回加法圆面` 并改用加法圆面 + 加法混合。
- **为什么改**：`TextureResource.create` 对"几乎全透明的位图"会返回 `INVALID_CONTENT`
  （KB C30）。实体圆面在贴片上的半径占半宽 `DISC_EDGE_RATIO ≈ 0.385`
  （贴片是 `BODY_HALO_SCALE = 2.6` 倍大气留白，圆面只占整片面积约 12%），
  圆心那部分是**完全 opaque** 的，正常不会被拒；但"整层消失"这个
  failure mode 的代价太大，值得一条退化路径。
- **影响**：`PortholeSpace.kt`（`bodyLayerPresentation` 懒解析）。
- **没覆盖的**：退化后没有界面提示，只有日志。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0014`](../bugs/BUG-0014-body-impostor-semi-transparent-jagged.md) | 新建缺陷记录 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |
| [`docs/changes/README.md`](README.md) | 索引加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测（`BodyImpostorShapeTest` / `SkyLayerDrawStyleTest`） | 覆盖度单调、过渡带 ≥ 4 纹素、20 px 圆面 ≥ 2 个中间 alpha、`depthWrite = false` | `模拟器已验证`（JVM 层） |
| JVM 全量 | 986 用例 0 失败 | `模拟器已验证`（JVM 层） |
| 模拟器启动 | `pid` 存活、无 `AndroidRuntime` 异常 | `模拟器已验证` |
| 模拟器窗内人眼 | 拿不到空间层画面（KB C20） | `未验证` |
| 真机人眼 | 需确认"不透明 + 边缘光滑" | `未验证` |

## 5. 未决问题

1. 真机人眼未验收；贴图分辨率是否够，要真机看了才知道（可能需 512²）。
2. 行星大气边缘（柔和散射）没做，当前边缘是硬的。
3. `createBodyImpostorTexture`（旧的加法圆面）现在只剩退化路径在用，
   天体层本身已经不需要它 —— 下一轮可以确认无其他调用方后删掉。
