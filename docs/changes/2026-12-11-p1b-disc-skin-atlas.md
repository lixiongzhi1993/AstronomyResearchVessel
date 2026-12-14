# 修改报告：天体远景皮肤图集接进 1.2°–60° 圆面（P1b）

- 日期：2026-12-11
- 触发：用户指出"天体应由同一份底色生成地表，远看要像回原来的样子"，选定 P1b 路线
- 影响面：设计（`galaxy-model-and-approach` / 天体远景皮肤）、材质端口契约、`surface` / `porthole` / `editor-asset`

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 材质端口 | `CustomFunction` 51 个输入端口，输出 `Default_52` | 追加第 52 个输入 `Default_52`（`float skinAtlas`），输出顺延 `Default_53` | 用户 2026-12-11 选定 P1b |
| 2 | 着色器判据 | `if (demRealElevation > 0.5)` 才用 `AlbedoImage` 当陆地底色 | `if (demRealElevation > 0.5 || skinAtlas > 0.5)` | 同上；两件事本来就不同（高程通道 vs 底色来源） |
| 3 | 皮肤投影 | 只有立方球六面图集（`BodySkinAtlas`，给 T1 代理 / S 壳） | 新增**等距圆柱**版（`BodySkinEquirect`），同一个 `SkinPainter` 取色 | 圆面按 `DemUv`（等距圆柱）采样，立方球图不能直接采 |
| 4 | 圆面贴图来源 | 只有组合根给的一份（地球真反照率） | 有图集时**按天体**绑自己的等距圆柱图；真 DEM 天体不覆盖 | 圆面材质本来就每天体一份（`planetDiscs[label]`） |

## 2. 展开

### 2.1 为什么不能复用 `DemRealElevation`

`DemRealElevation_in1` 同时决定"高程走不走真 DEM"。拿它当"这颗天体有图集"的开关，
在无真 DEM 的天体上会把几何通道也切过去（高度变成真 DEM 的值），画面与地形都会错。
所以新增一个**只影响底色来源**的端口。

### 2.2 等距圆柱图的朝向与上传

- `u = 经度/2π + 0.5`、`v = 纬度/π + 0.5`，**行 0 = 北纬 90°**（与 `assets/earth/albedo_*` 同序）。
- 上传前把行序翻一次：平台 image 采样是 bottom-up（`EarthAlbedoTexture` 同一条处理）。
- 方向 → 颜色的函数与立方球图集**共用** `SkinPainter`（原本写在 `bake` 循环里），
  否则"两种投影同源"只是口号。`BodySkinAtlasBakeTest` 用同一个 `directionOfEquirectTexel`
  逐纹素比对 `SphereProxy.baseColorAt` 的 sRGB，并断言行 0 落在北半球。

### 2.3 开关与降级

- 只在 `DebugSwitches.bodySkinAtlas` 打开时烘焙；关着时圆面维持旧画面（端口 `0`）。
- 真 DEM 天体（目前只有地球）不覆盖：程序化图集会顶掉真实皮肤，"真实数据"这一条会退化。
- 烘焙 / 上传失败返回 `null` ⇒ 用组合根给的那条（或不绑）⇒ 圆面继续走程序化色板，
  不会出现黑球；日志 `SURFACE-DISC: 圆面皮肤图集烘焙失败` / `SKIN-EQ: 烘焙失败`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/2026-12-11-p1b-disc-skin-atlas.md` | 本文 |
| `docs/bugs/BUG-0369-fist-grip-dropped-by-sword-transition.md` | 同轮的握拳抖动修复（独立缺陷记录） |

> 设计正文（`docs/design/galaxy-model-and-approach.md` 的天体远景一节）待 A/B 有数后一并更新：
> 现在写"圆面用程序化色板"的段落会在验完朝向后再改，避免把未验证口径写成设计。

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | JVM 已验证 |
| `PlanetSurfaceShaderParityTest`（端口顺序 / 两份材质 `Default_53` / `SkinAtlas` 连线） | 通过 | JVM 已验证 |
| `BodySkinAtlasBakeTest`（等距圆柱同源 + 行 0 在北半球 + 全不透明） | 通过 | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | 通过 | JVM 已验证 |
| `editor-asset.bundle` 重打，材质缓存中两份材质均出现 `SkinAtlas` | 通过 | 模拟器已验证（构建期） |
| 火星 25° 圆面「图集开 / 关」同机位像素 A/B | 未做（包已装进模拟器，A/B 未跑） | 未验证 |

## 5. 未决问题

1. **`demUvOffsetU/V` 与图集经度的对齐**：地球真反照率靠这两个偏移量把地理经度旋进天体固定系；
   程序化图集本身就在天体固定系里烤的，若材质仍按组合根给的偏移量平移，图集经度会整体偏转。
   A/B 时先看"大陆形状是否与 T1 代理一致"，不一致就先查这两个偏移量。
2. **气巨 / 冰巨**：它们的底色走条带分支，`skinAtlas` 分支不生效；本轮只验证岩质。
3. **性能**：512×256 上传（模拟器 `TextureResource.create` 单次 800–919 ms）只在建件时发生，
   是否影响进带一帧的掉帧，需要在模拟器上量一次。
