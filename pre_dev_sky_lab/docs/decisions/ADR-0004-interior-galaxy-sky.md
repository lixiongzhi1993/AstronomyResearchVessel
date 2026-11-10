# ADR-0004：天球 = 同一颗三维星系的**盘内视线积分**，且旋臂条数按「实测 / 形态 / 随机」三级来源

- 日期：2026-11-08
- 状态：已采纳（仅在本预研子项目内；父项目集成方式未定）
- 涉及：`sky/SkyModel`、`sky/InteriorGalaxySky`、`sky/SkyStarLayer`、`sky/SkyGalaxyField`、
  `sky/SkyGalaxyStamp`、`galaxy/GalaxyArmLayout`、`galaxy/GalaxyFactory`、`sky/SkyParameters`

## 背景

子项目里同时存在两套"星系"：

| 视角 | 实现 | 结果 |
| --- | --- | --- |
| 外面看一颗星系（`galaxy-scene`） | `GalaxyModel` + `GalaxySceneRenderer`，三维密度 + 尘埃 + 星点三层 | 有旋臂、有棒、有尘埃带 |
| 站在星系里看天球（`render galaxy`） | 上一版是**在 UV 图上画的**：一条高斯带 × 余弦相位 + fbm 星云 + fbm 尘埃 | 有"带"，但带与那颗星系的形态无关 |

第二套的问题是结构性的，不是调参能解决的：

1. 换 seed 只挪动带的位置与噪声，**臂的条数、宽度、暗纹位置**都不由物理决定；
2. 带内没有"视线穿过几条臂"的亮度起伏，看起来像一条均匀的发光滑带；
3. 用户上一轮已经指出过同类问题（"旋臂是黑色线条"）——UV 图上的明暗是画出来的，不是积出来的。

同时，天球上的成员星系（M31、M51、麦哲伦云、团成员）此前**全部按同一个默认配方**生成，
旋臂条数统一，看上去像"同一个星系复制几十份"。

## 选项

| 选项 | 结构真实性 | 与外部视角自洽 | 代价 |
| --- | --- | --- | --- |
| A. 继续调 UV 噪声（加 fbm 层、加相位扰动） | 差：仍是二维画出来的 | 无 | 低 |
| B. 用现成天空盒 / 摄影图 | 高 | 无（无法参数化、无法换 seed、许可有问题） | 违反 `.cursor/rules/asset-sourcing.mdc` |
| C. **盘内视线积分同一颗 `GalaxyModel`**（本决定） | 高：带是积出来的 | 有：里外是同一颗星系 | 每条视线 192 步；成员星系要多一套三维配方 |

## 决定

### 1. 一条视线 = 一次前向辐射转移

`InteriorGalaxySky` 观察者固定在模型坐标 `(R = 8.15 kpc, y = 0, z = 0)`（太阳位置），
沿视线只在 `|y| ≤ 4 kpc` 的薄层里步进（`marchSteps = 192`），**前向**累积：

```
out += stepColor * exp(-opticalDepth)   // 这一步的光要先穿过它前方的尘埃
opticalDepth += dust * stepLength * tauPerKpc
```

必须是前向而不是"最后整体乘一个透射率"：后者会把观察者身边的前景臂也算进背后暗纹里，
整片天一起变暗，失去"近处亮、远处被挡"的层次。

透射率有硬下限 `minimumTransmission = 0.10`（挡住 90% 已是真实天空里最黑的暗隙）。

于是三件事**不用画**：

| 现象 | 来源 |
| --- | --- |
| 银心方向一片亮团 | 视线穿过整个内盘 + 核球 |
| 银河带 | 沿银道面"切着"看，视线在盘里走 30 kpc 以上 |
| 大暗隙 / 煤袋 | `exp(-opticalDepth)`，与外部视角同一套尘埃密度 |

### 2. 天球上的成员星系：旋臂条数三级来源

`GalaxyArmLayout` 显式记录条数从哪来，`ArmCountSource` 只有三档：

| 档 | 含义 | 例 |
| --- | --- | --- |
| `CATALOGUE` | 有观测依据的结构描述 | 银河系 2 主 + 2 次（四臂）、M51 2、M101 5、M87 0 |
| `MORPHOLOGY` | 只有形态分类，按形态给有依据的条数 | 椭圆 / 透镜 0、不规则 1 |
| `RANDOM` | 无数据，按形态约束抽（权重反映真实分布） | 大设计 2（8% 为 3）、棒旋 2/3/4、多臂 3–6、絮状 3–4 |

关键约束：**条数不是 seed 的自由度**。seed 决定棒角、螺距、相位、臂宽 *形状*，
但不把 2 臂抽成 5 臂——条数由上面的来源决定。

`GalaxyFactory.build(...)` 在 `totalArmCount() == 0` 时强制 `armBoost = 0`、
`armYoungStarBoost = 0`，否则会画出一条"没有对应臂数"的亮弧（`GalaxyParameters` 的不变式）。

### 3. 星系贴片：能分辨就渲染三维，分辨不了就画光点

`SkyGalaxyStamp` 按天球角径分两条路径：

| 角径（像素） | 路径 | 代价 |
| --- | --- | --- |
| ≥ 3 px | 离屏渲染一颗三维星系（32–768 px，2× 超采样 + 合成时 2×2 平均） | 每颗毫秒–百毫秒 |
| 0.6–3 px | 各向异性高斯光点，按 `axisRatio` 压扁、按早型/晚型上色 | 微秒 |
| < 0.6 px | 不画（本来就不可见） | 0 |

判据 `MIN_PATCH_DIAMETER_PIXELS = 3.0`：低于它"是椭圆还是细长条"都看不出来，
颜色比形状更重要；团模式 220 个成员全做离屏渲染会让一次烘焙从几秒变成一分钟（实测 53 s / 128 面）。

## 影响

- `SkyModel.sampleInto` 分为两段：`InteriorGalaxySky.integrate` 给弥散光 + 透射率，
  星点 / 尘埃团 / HII / 球状星团 / 星系贴片在其后按顺序叠加。
- `SkyParameters.galaxy(seed)` 曝光定在 **0.10**（物理面亮度直接进 ACES 会把整片天压到中灰）；
  `SkyParameters.cluster(seed)` 曝光 **1.0**（团际没有银河盘）。
- `CubeFaceProjection.pixelFor` 对"面背后 / 面外"的方向返回 `NaN`，贴片与星点直接跳过。
- 成员星系从"解析椭圆 + 余弦旋臂"改为"每颗一颗真的 `GalaxyParameters`"，
  M31 / 麦哲伦云等在天球上的位置与角径用公开数据。
- 删除 `StarField`（二维网格哈希星场），星点改由 `SkyStarLayer` 按列密度 CDF 抽取。

## 复核条件

1. **集成降级顺序**（美术优先，本阶段不降；父项目接入时按此顺序砍）：
   ① `marchSteps` 192 → 96；② 星点按像素数裁剪；③ 局部尘埃团 → 0；
   ④ 贴片 2× 超采样 → 1×；⑤ 星系贴片全部降为光点。每降一档都要重新量亮度与对比度。
2. 若观测到"带上出现同心圆条带"，先查 `CoordinateHash` 抖动是否随分辨率失效，
   不要去加步数掩盖。
3. 若父项目要求天球与星表逐点一致（而不是观感优先），`RANDOM` 档必须整体删掉，
   只留 `CATALOGUE`——那会立刻失去"每颗星系都不一样"的效果，需要重新设计。
4. 旋臂条数的公开数据只作为量级参照，未逐条核对原始论文；
   若要写进对外文案，必须先按 `docs/findings/2026-11-08-sky-from-inside-galaxy-model.md` §5 的来源核一遍。

## 相关

- 本轮结果：[`../findings/2026-11-08-sky-from-inside-galaxy-model.md`](../findings/2026-11-08-sky-from-inside-galaxy-model.md)
- 外部视角三层结构：[`ADR-0003-external-galaxy-layers-and-normalization.md`](ADR-0003-external-galaxy-layers-and-normalization.md)
- 飞行期星点与天空范围切换：[`ADR-0002-flight-star-particles-and-sky-range.md`](ADR-0002-flight-star-particles-and-sky-range.md)
- 观感判据：[`.cursor/rules/sky-observable-truth.mdc`](../../.cursor/rules/sky-observable-truth.mdc)、
  [`.cursor/rules/sky-art-first.mdc`](../../.cursor/rules/sky-art-first.mdc)
