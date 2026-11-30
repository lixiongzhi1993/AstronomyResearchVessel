# 修改报告：地形近景底图换成真摄影测量 + 宏观变异层

- 日期：2026-11-29
- 触发：用户反馈（「之前那个更细的石子贴图效果可以，想找更好的地形贴图」）→ 六张候选对比图挑选 →
  用户拍板 `Ground103`（实拍扫描）+ 「两尺度宏观变异，和换图一起落地」+ 「暂不试程序化/AI」
- 影响面：需求（素材选型口径）· 设计（§6.6.3 → §6.6.4）· 代码
  （`surface` 模块 / `editor-asset` 材质 / `debug` 指令）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产 | ambientCG `Gravel022`（`PBRProcedural`，1.5 m） | ambientCG `Ground103`（`PBRPhotogrammetry`，3.0 m） | 用户挑选（六张对比图），见 `plans/2026-11-29-terrain-texture-candidates.md` |
| 2 | 数值 | `TILE_M = 1.5`、`MEAN_LUMINANCE = 0.1979` | `TILE_M = 3.0`、`MEAN_LUMINANCE = 0.1483`、`--contrast 1.7` | `ground/detail.txt` 实测读数 |
| 3 | 材质 | 细节层单尺度取样 | 追加 **宏观层**（同图 3.7× 尺度）+ 乘性归一 `mix(1.0, macroRel, w)` | 3 m 网格在 30 m 外可辨；UE Landscape macro variation 同源做法 |
| 4 | 调试 | `surface texture <0–1>` | 追加 `surface macro <0–1>\|on\|off\|status` | 同机位 A/B（BUG-0220 纪律） |
| 5 | 默认值 | 无宏观层 | `MACRO_STRENGTH = 0.55`（调试开关默认值与之逐位相等） | 本轮扫 0 / 0.55 / 1.0 的读数（§4） |

## 2. 每条变更的展开

### 2.1 底图换 `Ground103`

- **原来的设计**：`docs/design/t3-terrain-implementation-plan.md` §6.6.3 —— 「资产：ambientCG `Gravel022`
  （CC0 1.0，物理边长 1.5 m）」，`--contrast 1.0`，线性均值 0.1979。
- **新的设计**：`Ground103`（CC0 1.0，物理边长 3.0 m），`--contrast 1.7`，线性均值 0.1483。
- **为什么改**：`Gravel022` 的 ambientCG 元数据是 `creationMethod = PBRProcedural` —— 扫描件被**重新拼贴**成
  程序化图，土体的连贯起伏与灌缝被抹掉，近景读成"浮着一层石子"。`Ground103` 是 `PBRPhotogrammetry`，
  细土、压实痕、嵌在土里的碎石在同一张图里连续。同时它的原始对比度更低（sRGB σ 0.0623 vs 0.1060），
  所以 `--contrast 1.7` 用在**换图这一步**，免得 A/B 里把"换图"读成"变淡"。
- **影响**：`app/src/main/assets/ground/{detail_albedo_512.png,detail_normal_512.png,detail.txt,SOURCE.md}`、
  `GroundDetailTextures.{TILE_M, MEAN_LUMINANCE}`、`TerrainChunkScene.usda` 里 `TexEastDot/TexNorthDot` 的兜底值
  （1/1.5 → 1/3.0）、`TerrainDetailTextureShaderTest` 的读数锁。
- **没覆盖的**：火星 / 冰原的第二套底图（B2 仍挂在 `plans/2026-11-29-terrain-nearfield-contrast.md`）。

### 2.2 宏观变异层

- **原来的设计**：无。细节层单尺度平铺，`§6.6.3` 只写了「10 m 起淡、160 m 淡完」。
- **新的设计**：见 §6.6.4 的公式与常量表 —— 同图 3.7× 尺度（11.1 m）再采一次，亮度除以 `detailTexMean` 后
  夹在 `0.60–1.70`，乘性混进 albedo，权重 `texWeight × clamp(strength)`。
- **为什么改**：3.0 m 的图在 30 m 外每一格都是同一块石子，人眼立刻读成网格。这一步不换资产、不加载新图，
  只多一次采样。
- **影响**：`terrainChunk.glsl`（形参 35/36，37 端口）、`TerrainChunkScene.usda`（`TexMacroScaleU/V`、
  `TexMacroU/V`、`TexMacroUv`、`DetailMacro`）、`TerrainMeshPool`（`DetailMacro_file`、`TexMacroU_in2`、
  `TexMacroV_in2`、`Default_36`）、`TerrainSurfaceRig`（宏观偏置按 **11.1 m** 单独算）。
- **没覆盖的**：像素级「网格感消失」的客观判据（见 §5 未决问题 1）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/t3-terrain-implementation-plan.md` | §6.6.3 资产段标注"已换"，新增 §6.6.4（T5）；§7 距离档表指向 T5 |
| `docs/plans/2026-11-29-terrain-texture-candidates.md` | 收尾节记下选型结果与实测读数 |
| `app/src/main/assets/ground/SOURCE.md` | 来源 / 许可 / 物理边长 / 对比度增益 / 线性均值 |
| `docs/changes/README.md` | 本文件索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `spatialbundle pack`（清材质缓存后） | 退出码 0，`editor-asset.bundle` 1 713 886 B；`parameterinfo` 含 `DetailMacro_file`、`TexMacroScaleU_in2 = 0.27027`、`TexMacroU_in2`、`Default_36` | 模拟器已验证 |
| 全量单测 `.\gradlew.bat :app:testDebugUnitTest` | 通过（含新增 4 条宏观层结构锁、端口 37 项） | 模拟器已验证（纯函数） |
| 装机 A/B：`surface macro 0` vs `0.55` vs `1.00`（地球落地，45° 太阳，同机位连拍） | 地面带均差 6.85 / 12.35 级，相对亮度中位 3.45% / 6.25%，随强度单调；均值 +0.61% | 模拟器已验证 |
| 漂移基线（macro 同为 0 的两次连拍） | 逐像素均差 0.00（`>2` 级 0.0%）⇒ 上面那组差值全部来自宏观层 | 模拟器已验证 |
| 人眼观感（近景是否读成土、30 m 外网格是否消失） | 未做 | 未验证 |

## 5. 未决问题

1. **「网格感消失」缺客观判据**。现在能量化的是"宏观层改变了多少"（均差 / 相对亮度），量不到"重复感降低了多少"。
   可行的下一步是对远景地面带做自相关 / 功率谱，找 3.0 m 周期峰在开/关前后的高度差；
   在做出这个判据之前，只能用**人眼**判读（`.tmp-shots/t5/ab-macro-far.png`）。
2. **真机帧成本**。多一次贴图采样 / 片元，未在真机量。
3. **宏观层是否该再降一档低通**。现在宏观层采的是**原始反照率**（含高频），所以它同时改了亮度与少量高频；
   若人眼觉得"远景有小石子放大"而不是"土色深浅不同"，就要先模糊再采（多一次降采样或一张 1/4 缩略图）。
