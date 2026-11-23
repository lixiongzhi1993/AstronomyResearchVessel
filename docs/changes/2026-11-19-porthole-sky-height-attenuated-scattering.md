# 修改报告：舷窗天空改成高度衰减的 Rayleigh + Mie 散射

- 日期：2026-11-19（第二轮）
- 触发：用户 2026-11-19「星球效果依然很差」+ 选择「先修天空（BUG-0137）」
- 影响面：设计（舷窗天空模型）· 代码（`surface` 包 + 两份 GLSL + 材质包）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计：天空模型 | `psSky` v1 = 「有大气 → 恒亮天蓝 `mix((0.62,0.70,0.82),(0.20,0.38,0.68),pow(upness,0.6))`」+「无大气 → 黑」 | `psSky` v2 = 单次散射：Rayleigh + Mie 相位，辐亮度 ∝ **眼高处密度 `exp(−h/H)`** × 斜程 `1/max(cosθ,0.03)`，`1−exp(−L)` 曝光 | [BUG-0137](../bugs/BUG-0137-gpu-porthole-sky-is-flat-placeholder.md)；v1 无高度项 ⇒ 60 km 与 0 m 同色 |
| 2 | 设计：气候偏色 | 天空色是写死的地球蓝 | `hazeColor` 端口（气候档白昼天空色）以 45% 混进 Rayleigh / Mie 的**偏色**，不改亮度 | `GroundSkyPalette` 已按气候给色；火星落地时天空应偏暖 |
| 3 | 数值：`EDGE` 之外的观感常量 | — | `PS_SKY_SCALE_HEIGHT_M = 8500`、`PS_SKY_TAU_RAYLEIGH = (0.049,0.115,0.281)`、`PS_SKY_TAU_MIE = 0.040`、`PS_SKY_MIE_G = 0.76`、`GAIN_RAYLEIGH = 6`、`GAIN_MIE = 15`、`HAZE_MIX = 0.45`、`NIGHT_FLOOR = 0.012`、`SUN_TINT_MIX = 0.85`、`MIN_COS = 0.03` | 见 §2.2 |
| 4 | 新增：Kotlin 镜像 | 天空只有 GLSL 一份，JVM 测不了 | `surface/SurfaceSky.kt`（纯函数，含 `densityAtAltitude` / `sampleInto` / `luminance`）+ `SurfaceSkyTest`（11 例） | `coding-standards` + `modular-decoupling`：纯函数才能在 JVM 上锁行为 |
| 5 | 新增：回归锁 | 无（BUG-0137 只有人眼判据） | ① `SurfaceSkyTest` 解析两份 GLSL 的 `PS_SKY_*` 与 Kotlin 逐值比对；② 结构锁：两份都必须收 `eyeAltitudeM`、三处调用都传、v1 的 `mix(vec3(0.62,…))` 不许回来；③ `PlanetSurfaceShaderParityTest` 的常量必选表加入 10 个 `PS_SKY_*` | BUG-0136 教训：常量锁全绿而画面没变，所以再加行为锁（见 §2.4） |

## 2. 每条变更的展开

### 2.1 原来的设计（v1 原文）

```glsl
vec3 psSky(vec3 rayBody, vec3 sunDirBody, float hasAtmosphere)
{
    float upness = clamp(rayBody.y, 0.0, 1.0);
    vec3 sky = mix(vec3(0.62, 0.70, 0.82), vec3(0.20, 0.38, 0.68), pow(upness, 0.6));
    if (hasAtmosphere < 0.5) return vec3(0.02, 0.02, 0.03);
    float sunDisc = smoothstep(0.9990, 0.9997, dot(rayBody, sunDirBody));
    return sky + vec3(1.0, 0.95, 0.85) * sunDisc * 6.0;
}
```

它只有"仰角"一个自变量。视点高度、太阳高度、气候都不参与 ⇒ 60 km 与 0 m 抬头同色。

### 2.2 新的设计

```
density  = exp(−eyeAltitudeM / 8500)             // 60 km ⇒ 8.6e-4，20 km ⇒ 0.095
column   = density / max(rayUp, 0.03)            // 斜程，地平线封顶 33 倍垂直柱
τR       = (0.049, 0.115, 0.281) × column        // 逐通道：蓝先被散射掉
rayleigh = 6  × (1 − exp(−τR))   × (1 + μ²) × hazeTint
mie      = 15 × (1 − exp(−0.040·column)) × HG(μ; g=0.76) × hazeTint
L        = (rayleigh + mie) × sunTint(sunUp) × day(sunUp)
sky      = 1 − exp(−L)                            // 与 CPU 侧 AtmosphericSky 同一曝光
```

- **高度项**是这次的全部要点：它把"多高算太空"变成一条可判定的曲线。
- **斜程项**给出地平线亮带：`1/cosθ` 让地平线的光学厚度到 33 倍，蓝先饱和 ⇒ 地平线发白、天顶深蓝，
  这是"一块平板"与"一片天空"的分界。
- **尘埃色只偏色不改亮度**：先归一化到峰值 1 再混，避免亮气候把天空点爆。
- **太阳盘**保留 v1 的角半径与增益，但按太阳路径消光染色。

### 2.3 为什么现在做（而不是继续修云）

2026-11-19 第一轮修完云结构后（覆盖率 100% → 47.4%），窗内 56% 的像素仍是同一块
(203,218,236)、亮度 std 0.5，天空比星球还亮（星球块 (205,218,233)）—— 顺序是反的。
云的对比度再高，也会被这块底板抬起来，所以必须先压天空。用户在同一轮的选择里指定先做这条。

### 2.4 验收判据（都写进了测试）

| 判据 | 阈值 | 落在哪 |
| --- | --- | --- |
| 60 km 天顶亮度 | < 0.02（显示域） | `SurfaceSkyTest.60 公里天顶必须是太空黑` |
| 20 km vs 地面天顶 | 地面至少亮 5 倍 | `SurfaceSkyTest.天空亮度随高度单调下降…` |
| 0–60 km 单调 | 严格递减 | 同上 |
| 地面天顶色序 | 蓝 > 绿 > 红 | `SurfaceSkyTest.地面天顶偏蓝且地平线更亮` |
| 地平线 > 天顶 | 地面与 20 km 两档都要 | 同上 + `20 公里仍能看到一条地平线亮带…` |
| 无大气 | 常量色、无太阳盘 | `SurfaceSkyTest.无大气天体返回深空底色…` |
| 夜间 | 0.005 < 亮度 < 0.05 | `SurfaceSkyTest.夜间天空不许纯黑也不许发亮` |
| 火星偏暖 | `R/B` 大于地球档 | `SurfaceSkyTest.干旱气候的尘霾会把天空染暖` |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`bugs/BUG-0137`](../bugs/BUG-0137-gpu-porthole-sky-is-flat-placeholder.md) | 状态 → `已修（模拟器已验证，真机未验）`；§3 补"修法"；§5 补实测数字；§6 加 JVM 锁；§8 追加复现历史 #2；§9 未决项收敛 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 / 索引表两行同步 |
| [`requirements/notes-2026-11-19.md`](../requirements/notes-2026-11-19.md) | 用户"先修天空"的选择与落地结果 |
| [`handover/handoff-2026-11-19.md`](../handover/handoff-2026-11-19.md) | §7 本轮记录（改了什么 / 量了什么 / 剩什么） |
| `docs/index/` | `SurfaceSky.kt` / `SurfaceSkyTest.kt` 两行；`planetSurface*.glsl` 探针补天空 v2 关键词 |

**没有改** `docs/design/landing-and-terrain.md` §8.5：那里写的是 **T3 贴地天空**（`AtmosphericSky`，CPU），
本轮改的是 **T2 窗面天空**（GPU `psSky`）。两者是两条链，§2.5 说明了为什么这次不合并。

### 2.5 为什么不顺手把 CPU 链也换成同一个模型

`AtmosphericSky`（CPU，T3 贴地天空 + 窗面 CPU 退路）是另一条链：它有卷云 / 积云层、
有 `AtmosphericSkyTest` 的既有行为，并且 `GroundSkyPalette` 三处消费（地形块雾、CPU 顶点色雾、天空穹顶）
都按它的口径取色。这一轮把它一起换，等于同时改 T3 观感与三处取色，**无法判断画面变化归因于谁**。
所以本轮只统一 **GPU 窗面**这一条（用户实际看到的那条），CPU 链的差异记在 BUG-0137 §9。

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | **2 559 例 0 失败**（新增 `SurfaceSkyTest` 11 例） | `未验证`（JVM 只证明公式行为，不证明观感） |
| `PlanetSurfaceShaderParityTest` | 10 个 `PS_SKY_*` 两份同值；1–9 号调试分支仍在 | `未验证`（静态） |
| 材质包新鲜度 | `PlanetSurfaceScene*.mat` 含 `PS_SKY_SCALE_HEIGHT_M` ×2；bundle 679 041 B（上轮 658 595 B） | `模拟器已验证` |
| 60 km 舷窗（`land 60000 2` → `nav aim window` → `surface gpu product on`） | 天空块 **(15,15,22)**、亮度 **17.2**、std **0.3**；星球块 (194,209,227) 亮度 209.9、std 28.8；**星球/天空亮度比 12.2**（改前 ≈1.0） | `模拟器已验证` |
| 20 km 舷窗 | 天空块 (127,136,169) 亮度 143.8、std 7.5；星球块亮度 196.4；比值 1.37；整窗 (135,146,177)（改前 (170,186,198)） | `模拟器已验证` |
| 6 km 舷窗 | 天空是**低太阳时的暖白尘霾**（`hazeColor` 偏色生效）；随太阳高度变化明显（相隔数分钟的两次截图窗内均值 187 → 115） | `模拟器已验证`（只证明"会随太阳变"，**不证明好看**） |
| 1 km 舷窗 | GPU 路径关闭（足迹 < 64 m，走 CPU 光栅），本轮改动**不适用** | `模拟器已验证`（退路符合既有阈值） |
| 真机 | 未跑 | `未验证` |

## 5. 没覆盖的 / 未决

1. **低太阳高度下整片天会饱和到近白**（6 km 那一档）：这是长斜程的真实结果，但它把云的对比度又压回去。
   候选缓解：把 `MIN_COS` 从 0.03 提到 0.05（地平线封顶 20 倍），或给曝光加 shoulder。**未做，需人眼标定。**
2. **高空的星点**：60 km 天空压到 (15,15,22) 后，窗内几乎无星（天空块 std 0.3）。
   星尘层（`StarDustField`）是否被 T2 窗面挡住**未查**。若被挡住，"太空"会是纯黑背景 —— 需要单独一轮。
3. **水面反射的天空色**仍是 v1 常量 `(0.20,0.32,0.52)/(0.62,0.70,0.82)`，与 v2 天空在高空不一致。
4. **CPU 链与 GPU 链仍不同源**（§2.5）：CPU 窗面在 60 km 依旧偏亮，只是玩家走 GPU 路径时看不到。
5. 真机未验：`exp` / `pow` 在真机 GPU 上的开销，以及 `PS_SKY_*` 是否被真机驱动的精度影响。
