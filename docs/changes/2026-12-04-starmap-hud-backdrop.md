# 修改报告：星图 HUD 背景由"全透明"改为"半透明黑灰背板"

- 日期：2026-12-04
- 触发：用户需求（原话见 §2.1）
- 影响面：设计（沉浸星图 HUD §10）· 代码（`starmap/immersive` 适配层）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 面板贴图背景**全透明**（`ADD` 加法混合），星图直接透出来 | 面板贴图仍透明，但面板法线后方 **1.5 mm** 多一块**半透明黑灰背板**，负责把背景压暗 | 用户 2026-12-04：「星图的 hud 背景色有透明改为半透明黑灰色」 |
| 2 | 实现约束 | — | 背板的颜色与覆盖度写**顶点色**（RGB `0.09/0.10/0.11`、alpha `0.62`），不用材质 `setBaseColor` / `setOpacity` | 无贴图的 `UnlitMaterial` 实测忽略 `setBaseColor`（整片按白画） |

## 2. 展开

### 2.1 为什么要"再加一块"，而不是把贴图染色

- **原来的设计**（`docs/design/immersive-star-map.md` §10「背景全透明」）：
  贴图空白处 alpha = 0，材质走 `BlendingMode.ADD`；加法通道**不读 alpha**，纯黑底加 0 光不改变背景。
- **新的设计**：保留那张透明贴图，另加一块独立实体 `ImmersiveHudBackdrop`：
  圆角矩形（圆角 6.6 mm，与贴图边框同一比例）、无贴图、`TRANSPARENT`、
  `setDepthWrite(false)`、不写色调映射、沿面板反法线后退 1.5 mm。
- **为什么不能直接给贴图铺深色**：`ADD` 只会**加亮**背景，深色像素等于没画；
  而覆盖整片只能靠材质 / 顶点 alpha。背板必须是几何片，且颜色必须写在**顶点色**里
  （实测无贴图的 `UnlitMaterial` 忽略材质基色，整片按白 × 透明度画成一块灰白玻璃）。
- **为什么是 0.62**：背景压到约四成亮度，琥珀色（`ADD`）文字对比够；> 0.8 会把星图挡成暗板
  （退回 BUG-0262 的形态），< 0.45 在亮雾 / 亮星系上读不清。
- **影响**：`starmap/immersive/adapter/ImmersiveChartMesh.kt`（`hudBackdrop` 网格）、
  `ImmersiveStarMapRig.kt`（`buildHudBackdrop` / `updateHud` / `setHudPanelHidden` /
  `setHudPanelBlink` / `statusLine` 的 `背板实体=` 读数）、
  `docs/design/immersive-star-map.md` §10。
- **没覆盖的**：背板与面板的**软边过渡**（整片均匀 alpha，没有渐隐）；真机 GPU 上
  `TRANSPARENT` + 顶点 alpha 的混合结果只验过模拟器实体存在性，观感未逐像素取证。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/immersive-star-map.md`](../design/immersive-star-map.md) §10 | 新增「背景是半透明黑灰背板」小节（参数表 + 为什么必须独立实体 + 顶点色约束）；文首状态同步 |
| [`docs/changes/README.md`](README.md) | 本报告一行索引 |
| [`docs/requirements/notes-2026-12-04.md`](../requirements/notes-2026-12-04.md) | 第三轮清单补这条需求与状态 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码 / 实体层 | 背板随面板建件、随 `chart hud panel on\|off` 与闪烁取证同生共死；`chart status` 有 `背板实体=` 回读 | `模拟器已验证`（实体存在性） |
| "半透明黑灰"观感 | 未逐像素 A/B（模拟器截图拿不到空间层，KB C20） | `未验证` |
| 真机混合 | 未测 | `未验证` |

## 5. 未决问题

- 背板能否改成**边缘渐隐**（需要 `ShaderGraphMaterial` 或拆多层小四边形），未拍板。
- 0.62 的覆盖度是否需要按"背景亮度"自适应（亮雾 vs 深空），未拍板。
