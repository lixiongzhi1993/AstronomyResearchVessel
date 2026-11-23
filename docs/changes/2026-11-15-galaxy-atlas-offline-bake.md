# 修改报告：星系贴图改用离线烘焙的真星系像素（P1）

- 日期：2026-11-15
- 触发：用户需求「所有星系贴图都换成子项目的星系贴图或者模型……这样更美观，
  但是如果模型太消耗性能则允许一些不重要的地方使用星系贴图」
- 影响面：需求 · 设计 · 代码（`com.spacetraveler.galaxy`、`com.spacetraveler.universe`、
  `com.spacetraveler.tablet` 的组合根一行、`assets/deepsky/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 深空形态图集的 26 个星系格由解析函数 `deepSkyTileIntensity` 逐像素算 | 同样 26 格由 `GalaxyBake.impostor` 渲染真星系（三层：弥散光视线积分 + 尘埃 + 星点精灵） | 用户需求；P1 阶段定义（`galaxy-model-and-approach.md` §6） |
| 2 | 设计 | 图集在运行时 CPU 生成（< 20 ms） | 图集是**入库资产** `assets/deepsky/deep_sky_atlas.bin`（393 KB），运行时读一次 | 实测：26 格 × 64 px × 2 倍超采样 ≈ 15 s（JVM），进启动路径不可接受 |
| 3 | 设计 | 贴片亮度只做"峰值归一 255" | 先进**线性曝光归一**（峰值 → 1）再进 ACES；再按旧解析格均值做 **gamma 标定** | 实测：ACES 在 `x≈1` 并顶，某格 25% 像素被压成 255；26 格均值 35–127 而旧版 3.6–32 |
| 4 | 设计 | — | 资产格式定为**裸 RGB + 10 字节头**（`DeepSkyAtlasFile`），不用 PNG | 主源码禁 `java.awt`/`javax.imageio`，单测 classpath 也没有后者 |
| 5 | 需求 | 单张 512² 烘焙 ≤ 400 ms 作为 P1 验收 | 该指标**被实测否决**（16.3 s，差 40 倍）。预算改为：运行时只烘 ≤ 128²；更大尺寸用入库资产或点云 | `GalaxyBakeTimingTest` 实测（§7.1） |
| 6 | 代码 | `sharedDeepSkyAtlasTexture()` 无数参 | `sharedDeepSkyAtlasTexture(context: Context? = null)`；`PortholeSpace` 收 `deepSkyAtlasProvider` | 资产要 `Context`，领域层不认识 `Context`，由组合根决定读哪份 |

## 2. 每条变更的展开

### 2.1 星系格换成真星系像素

- **原来的设计**：`docs/design/universe-visuals.md` §6.14 —— "形状真值只有一个函数
  （`deepSkyTileIntensity`）：椭圆 = `r^(1/4)` 核；旋涡 = 指数盘 + 两条对数螺旋臂；
  棒旋 = 旋臂 + 棒"。§6.16 又把色度烘进同一张图集。
- **新的设计**：同一个 32 格条带、同一套 UV（`deepSkyTileUvRect`）、同一套格号
  （`deepSkyTileOf`），0–25 格改由 `GalaxyBake.impostor(DeepSkyGalaxyRecipe.tileRecipeOf(tile), 64, supersample = 2)`
  渲染；26–31 格（辉光 / 星团颗粒 / 四种星云）**不变**，仍走解析函数。
  于是"远处星系的图案"与"将来贴脸模型 / 内部天球"来自同一份 `GalaxyParameters`。
- **为什么改**：用户明确要求；并且解析函数画不出尘埃带、HII 结、核球与盘面的亮度差 ——
  这三样是"这是真星系"的直接观感来源。
- **影响**：`universe/DeepSkyAtlas.kt`（读资产 + 兜底）、新增 `universe/DeepSkyAtlasFile.kt`、
  `galaxy/GalaxyPlate.kt`（曝光归一 + 均值标定）、`tablet/PortholeEditorHost.kt`（组合根一行）、
  `universe/PortholeSpace.kt`（图集入口改成 provider）、`assets/deepsky/`（新增资产 + `SOURCE.md`）。
  **不改**：`DeepSkyMesh` / `DeepSkyAppearance` / `VoidGalaxyMesh` / 顶点色链路 —— 图集布局与语义没变。
- **没覆盖的**：内部天球（`GalaxySkyTexture`，P4）与贴脸模型（P2）本轮不动。

### 2.2 离线烘 + 入库裸 RGB 资产

- **原来的设计**：`DeepSkyAtlas.kt` 头部"烘成 PNG 进 assets"被列为**不采用**的方案，理由是多一份
  二进制、多一次解码、改参数要重跑脚本。
- **新的设计**：正因为这条理由只在"CPU 生成 < 20 ms"时成立 —— 换成真星系渲染后单格 596 ms、
  26 格约 15 s，理由反转。资产是 `DSAT` + 版本 + 宽 + 高 + 行优先 RGB（`DeepSkyAtlasFile`），
  生成入口是 `GalaxyAtlasBakeTest`（设 `DEEPSKY_BAKE_DIR` 时运行）。
- **为什么不用 PNG**：`java.awt` / `javax.imageio` 都不能用（主源码要能在 Android 上跑；
  单测的 classpath 就是 android.jar）。省 240 KB 不值得写一个 PNG 编解码器。
- **影响**：APK 多 393 KB；`DeepSkyAtlasAssetTest` / `DeepSkyAtlasFileTest` 是新回归锁。
- **没覆盖的**：不做资产压缩、不做分块（32 格一次读入，0.5 MB 贴图）。

### 2.3 亮度：先曝光归一，再按旧格均值标定

- **原来的设计**：`GalaxyPlate.fromHdr` 只在**显示空间**做峰值归一（"最亮通道 = 255"）。
- **新的设计**：色调映射**之前**先把线性峰值拉到 1.0（`exposureLinearPeak`），
  之后仍做峰值归一；再用 `adjustedToMeanLevel(旧解析格均值)` 在 256 级直方图上二分 gamma。
- **为什么改**（两条都是实测）：
  1. ACES 拟合在 `x≈1` 并顶（`x=1→0.80`、`x=4→0.98`），渲染器给的线性峰值常在 3–30，
     不归一就会把核球整片压成白斑；8 位空间里再压 gamma 也救不回来（像素已经是 255）。
  2. 加法混合下"这个天体在天上多亮" ≈ **格均值 × 屏幕面积**，不是峰值。
     按要求标定后 26 格均值落在 15–40（旧版 3.6–32），天球整体曝光不因换贴图而变。
- **影响**：`GalaxyPlateTest` / `GalaxyBakeTest` 的像素断言仍过（峰值仍 255）；
  `DeepSkyAtlasAssetTest` 新锁"均值 ≤ 60、星系格极差 ≤ 6 倍"。
- **没覆盖的**：真机上窗内三四十像素能否读出旋臂 —— `未验证`（模拟器截图抓不到空间层，KB C20）。

### 2.4 P1 的 512² 预算被实测否决

- **原来的设计**：`galaxy-model-and-approach.md` §6 P1 验收"单张 512² 烘焙 ≤ 400 ms（JVM）"，
  §1 表里写"后台烘 32–512²，一次 15–300 ms（JVM 估算）"。
- **新的设计**：§7.1 给出实测曲线（32²=14 ms … 512²×1=16.3 s、512²×2=61.8 s），
  预算改为"运行时只烘 ≤128²（594 ms JVM ≈ 2–3 s 设备）；更大的一律入库或点云"。
- **为什么改**：耗时 ≈ 渲染边长² × 步进次数，边长翻倍是 8 倍，不是线性。
  原估算是按"像素数线性"推的，少了步进那一维。
- **影响**：P2 的"逼近期后台烘 512² 底盘"方案必须换（点云或预烘入库）；
  §2.1 底盘、§1 阈值表、§6 P2 行都改了指向。
- **没覆盖的**：设备侧（ART）真实耗时 —— 未量，只按 KB 06 的经验给 3–5 倍区间。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/universe-visuals.md` | §6.14 验证状态补一行指向新做法；新增 **§6.19**（旧/新对照、四条取舍、验证状态、回归锁） |
| `docs/design/galaxy-model-and-approach.md` | 头部状态 → P0/P1 已落地；§1 贴片成本与 128 px 上限；§2.1 底盘尺寸；§6 P1 行改为 ✅（含否决说明）；§7 R3 改为已实测 + 新增 **§7.1 实测表** |
| `app/src/main/assets/deepsky/SOURCE.md` | 新增图集的来源与生成方式（自研，无第三方许可）、重新生成命令 |
| `docs/art/deep-sky-atlas/` | 新增 `analytic-before.png` / `baked-after.png`（同一批格、同一布局，可就地对比） |
| `tools/deep-sky/export_atlas_preview.py` | 新增：把入库 `.bin` 导出成 8×4 评审 PNG |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | 187 个测试类 / 1759 条全绿（含新增 `DeepSkyAtlasAssetTest` 2 条、`DeepSkyAtlasFileTest` 4 条、`GalaxyAtlasBakeTest` 1 条、`GalaxyBakeTimingTest` 1 条） | `模拟器已验证`（JVM 与设备加载都验了） |
| 模拟器装包 + 进 Stage | 日志 `DEEP-SKY: 烘焙图集 deepsky/deep_sky_atlas.bin 已注册`，随后 `网格 2068 个天体，图集使用 0:63 4:207 …` | `模拟器已验证`（读到并注册，未判观感） |
| 付费观感（窗内三四十像素的旋臂） | 模拟器 `screencap` 抓不到空间层（KB C20），只有离线对比图 | `未验证` |
| 烘焙耗时 | `GalaxyBakeTimingTest` 实测 32²–512² × 超采样 1/2 共 10 个点 | JVM 数字，非设备档位 |

## 5. 未决问题

1. **真机观感**：窗内三四十像素的星系，烘焙版是否比解析版更"像星系"？只能戴头显看。
2. **格均值标定的目标值**是否该继续用旧解析版（而不是重新定一个美术目标）？
   本轮选"不变"是为了让"换贴图"这件事在曝光上可归零；若策划要更亮，改一个常量重烘即可。
3. **P2 的贴片尺寸**（≤128²）会不会不够贴脸？P2 首测要量：128² 贴片放到"出框"是几倍放大、
   是否看得出像素块。若不够，只能预烘入库（每个形态格几张尺寸）。
