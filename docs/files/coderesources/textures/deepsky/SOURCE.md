# 深空天体星表（asset 来源与许可）

本目录的 `deep_sky_catalog.bin` **不是原创数据**，由两份公开天文数据编译而来，
必须履行各自的署名义务。**两份数据都没有被修改实质内容**，只做了筛选与定点编码。

| 数据 | 来源 | 维护者 | 许可证 | 获取日期 |
| --- | --- | --- | --- | --- |
| NGC / IC 深空天体 | OpenNGC <https://github.com/mattiaverga/OpenNGC> | Mattia Verga | **CC BY-SA 4.0** | 2026-11-01 |
| Abell 星系团 | HEASARC <https://heasarc.gsfc.nasa.gov/W3Browse/galaxy-catalog/abell.html> | NASA/GSFC HEASARC（Abell, Corwin & Olowin 1989） | NASA 数据，公共领域 | 2026-11-01 |

运行时文件共 **2068** 个天体。二进制格式见 `docs/astronomy/deep-sky-catalog.md`。

---

# 深空形态图集（asset 来源）

`deep_sky_atlas.png`（2048×64，32 格 × 64 px）**不是第三方资产**：
它由本项目的星系生成算法（`com.spacetraveler.galaxy`）在自己的 JVM 上渲染而成，
源代码即生成器，因此无外部许可义务。

| 格 | 内容 | 生成方式 |
| --- | --- | --- |
| 0–25 | 椭圆 E0–E7 / 旋涡 Sa–Sm / 棒旋 SBa–SBm / 透镜 / 不规则 | `GalaxyBake.impostor`（`DeepSkyGalaxyRecipe.tileRecipeOf` 的配方，64 px、2 倍超采样） |
| 26–31 | 弥散辉光 / 星团颗粒 / 行星状星云 / HII 团块 / 超新星遗迹 / 反射星云 | 解析函数 `deepSkyTileIntensity` / `deepSkyTileChroma`（与运行时兜底逐像素一致） |

亮度标定：每格先由 `GalaxyPlate.fromHdr` 把线性峰值归一到 1（防 ACES 并顶），
再按**原解析图集同一格的三通道均值**做 gamma 压缩（`GalaxyPlate.adjustedToMeanLevel`），
所以换贴图不会改变天球整体曝光。

## 重新生成

```powershell
$env:DEEPSKY_BAKE_DIR="E:/pico/SpaceTraveler/app/src/main/assets/deepsky"
.\gradlew.bat :app:testDebugUnitTest --tests "*GalaxyAtlasBakeTest*"
```

改了 `GalaxyFactory` / `DeepSkyGalaxyRecipe` / `GalaxyBake` 的任何形状或曝光参数，
都要重跑上面这条（生成耗时十几秒，属于离线烘，不进启动路径）。
`DeepSkyAtlasAssetTest` 会在每次单测时校验这张图的存在、尺寸与"格不空也不糊成一片"。

## 加工说明（属于二次创作）

1. OpenNGC：按类型白名单排除重复条目 / 不存在的条目 / 单星；按视星等 ≤ 12、
   长轴 ≥ 24′、或带梅西耶编号 / 常用名保留；坐标压成 16 位定点、星等压成 0.1 等、
   轴长压成 0.01 角分、名字截到 63 字节。
2. Abell：只保留红移 0–0.12 且成员数（richness）≥ 1 的团，按成员数排序取前 300；
   距离由红移按 **哈勃定律 `d = z·c/H₀`（H₀ = 70 km/s/Mpc）** 估算，是本项目自己算的，
   不是原始数据字段；角尺寸用固定符号大小（48′），Abell 表本身没有视直径字段。
3. 少数著名团用人工对照的常用名显示（Perseus / Coma / Leo / Hercules / Centaurus / Norma / Hydra），
   只改显示名，不改坐标与距离。

## 复现

```powershell
python tools/deep-sky/build_deep_sky_catalog.py
```

## 许可边界

- 本数据文件（以及由它派生的数据）按 **CC BY-SA 4.0** 释出；
- **项目源代码不受影响**（CC BY-SA 只覆盖数据本身及其派生数据）；
- Abell 部分来自 NASA，属公共领域，不引入额外限制。

## 不做什么

- ❌ 不读、不解析 `docs/example/`（SpaceEngine 安装目录）里的任何数据或参数
  （`algorithm-provenance.mdc` 明令禁止逆向商业软件）。
- ❌ 不把距离字段当成精确测量值：它是红移估算，只用于 HUD 读数。
