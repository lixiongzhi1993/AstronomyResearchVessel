# BUG-0225 云白得发光、没有颜色梯度（高光硬夹 + 起伏参照点漂移）

- 状态：已修复 · 模拟器已验证 · 待人工目视
- 首次记录：2026-11-29
- 复现次数：1（用户 2026-11-29 报告）
- 模块：`surface/cloud`（`cloudDome.glsl` / `CloudLayerSpec`）

## 1. 现象

用户原话：**「很多云的颜色太白了，似乎在白得发光，看起来没有颜色梯度」**。

关键词：白得发光 / 发白 / 云是白板 / 没有层次 / 没有明暗 / 云内部没有梯度 /
`CD_MAX_SCATTER` / `min(cloudRadiance` / `CD_SUN_GAIN` / `CD_RELIEF_MID`。

可观察行为（同一确定性机位、`cloud freeze on`、开云 A/B，`.tmp-shots/live/base.png`）：

| 指标 | 读数 |
| --- | --- |
| 天空带上半幅 ≥ 250（sRGB）的像素 | **27.5%** |
| 厚云亮度 p5 / p50 / p95 | 231 / 237 / **255** |
| 厚云亮度跨度 p5–p95 | **24 级**（σ = 8.4） |
| 云 − 天空 亮度差 | +3 … +10（几乎无差别） |

**不成立的行为**（用来排除误解）：不是"云量太多导致糊成一片"（云面积 0.72 时同样）、
不是"雾/空气洗色把对比拉平"（`haze` 与关云帧同值）、不是"缺少材质贴图"
（`cloudDome` 是纯程序化 shader，没有贴图通道）。

## 2. 复现条件

- 环境：PICO 模拟器（GPU 路径，`SurfaceSkyMaterial` bundle 已装）
- 前置：`surface world cloud on`、`cloud freeze on`、`surface relief` 默认；确定性机位（脚本里固定 `avatar pose`）
- 步骤：同机位取开云帧 → 按 §1 的带统计亮度分布
- 必现：是（每次构建都 ≥ 27% 顶在 250 以上）

## 3. 根因（三条同时成立）

### 3.1 直接太阳项把薄边推到远大于 1 的线性亮度

`phase = mix(HG(0.7), HG(−0.2), 0.5)` 的峰值 ≈ 2.5，乘 `CD_SUN_GAIN = 6.0` 后薄边
（`core ≈ 0`，只走 `CD_CLOUD_AMBIENT_EDGE` + 全额太阳项）单样本到 **10 以上线性**；
3 阶多次散射再乘 (1 + 0.5 + 0.25)。线性 1.0 已经等于 sRGB 255。

### 3.2 输出用 `min(x, CD_MAX_SCATTER)` 硬夹

`cloudDome` 与 `surfaceSky` 两处都是 `cloudRadiance = min(cloudRadiance, vec3(0.97))`。
**硬夹把 1.0 和 3.0 画成同一个值** ⇒ 云团内部、云顶与云边之间没有任何可分性，
只剩"夹平 / 没夹平"两种像素。这一条是"没有颜色梯度"的直接原因。

### 3.3 起伏参照点 `CD_RELIEF_MID` 是门控挪走之前标定的

`CD_GAP_GATE_LOW/HIGH` 从 0.10/0.42 抬到 0.72/0.86 之后，**幸存的云样本是相对密度偏高的那批**：
实测加权中位数 0.439。而 `relief = 1 + (relativeDensity − CD_RELIEF_MID) × GAIN` 里
`MID = 0.33` ⇒ 约 3/4 的样本越过上限 `CD_RELIEF_MAX = 1.20`，起伏调制退化成
"整片 +20% 提亮"，对明暗梯度**零贡献**（诊断脚本 `tools/debug/cloud_relief_stats.py` 可复算）。

## 4. 修复

不变式（可断言）：**任意输入亮度下输出单调、C¹ 连续，且 ≤ `CD_MAX_SCATTER`；
云内亮度跨度 ≥ 25 级；≥250 的天空像素 ≈ 0。**

| # | 改动 | 常量 |
| --- | --- | --- |
| 1 | 硬夹 → **高光肩部**：`x ≤ knee` 原样保留，以上 `knee + span·(1 − e^{−over/span})` 指数逼近 `cap` | `CD_HIGHLIGHT_KNEE = 0.70`、`CD_MAX_SCATTER = 0.93` |
| 2 | 太阳增益下调，薄边峰值 15 → 10 | `CD_SUN_GAIN 6.0 → 4.2` |
| 3 | 起伏参照点挪到加权中位数，增益/上下限重标 | `CD_RELIEF_MID 0.33 → 0.44`、`GAIN 1.15 → 1.00`、`MIN/MAX 0.84/1.20 → 0.78/1.22` |
| 4 | **云核埋深**：沿太阳方向的代理光学厚度 `τ_sun`（已算好，零新增采样）压太阳份额、抬天光份额 | `CD_CORE_BURIED_LOW/HIGH = 1.0/5.0`、`SHADE = 0.80`、`AMBIENT = 1.6` |
| 5 | 中/高云份额抬升（"云太低"的连带修复） | `CD_MID_COVERAGE_SCALE 0.50 → 0.70`、`HIGH 0.80 → 0.90` |

肩部函数（两处使用，GLSL）：

```glsl
vec3 cdHighlightShoulder(vec3 x)
{
    vec3 span = vec3(CD_MAX_SCATTER - CD_HIGHLIGHT_KNEE);
    vec3 over = max(x - vec3(CD_HIGHLIGHT_KNEE), vec3(0.0));
    return min(x, vec3(CD_HIGHLIGHT_KNEE)) + span * (vec3(1.0) - exp(-over / span));
}
```

拐点处斜率 = 1（与线性段 C¹ 连续），在云核线性值 0.913 处斜率 ≈ 0.40
⇒ 高光仍有层次，但不会撞墙。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 A/B（`sky_cloud_acceptance.py`，确定性机位 + `cloud freeze on`） | 见下表，5 条判据转绿 | 模拟器已验证 |
| JVM `CloudDomeShaderParityTest` | 新增肩部存在性 / 非硬夹 / knee-cap 关系 / 核值处斜率 ≥ 0.35 / `CD_RELIEF_MID` 区间 / 埋深常量镜像 | 已验证（JVM） |
| 人眼观感 | 未做 | 未验证 |

读数对比（同一带口径）：

| 指标 | 改前 | 改后 | 判据 |
| --- | --- | --- | --- |
| ≥ 250 的天空像素 | 27.5% | **0.0%** | 无大面积夹平 |
| ≥ 240 的天空像素 | — | **0.26%** | — |
| 云亮度 p10 / p50 / p95 | 231 / 237 / 255 | **202.0 / 216.7 / 237.0** | p95 ≥ 235 ✅ |
| 云内跨度（p10–p95） | 24 | **35.0** | ≥ 25 ✅ |
| 云 − 天空（中位） | +3…+10 | **+35.0** | ≥ 12 ✅ |
| 云蓝 − 云红（中位） | +2.5（饱和后无效） | **+6.0** | ≤ 8 ✅ |
| 最上一段天区云面积 | 0.00 | **0.23** | ≥ 0.08 ✅ |
| 整幅天空带云面积 | 13.4% | 23.6% | 25–55%（**口径不同，未通过**） |

## 6. 复测清单

1. `.\gradlew.bat :app:testDebugUnitTest --tests "*CloudDomeShaderParityTest*"`
2. 模拟器：`cloud freeze on` → 同机位开云帧 → `python tools/emulator/sky_cloud_acceptance.py <帧>`
   - 判据：`>=250` 占比 < 0.5%、云 p95 ≥ 235、跨度 ≥ 25、云−天空 ≥ 12、蓝−红 ≤ 8
3. 若改动了 `CD_SUN_GAIN` / `CD_MAX_SCATTER` / `CD_HIGHLIGHT_KNEE`：先跑
   `python tools/debug/cloud_shading_model.py` 预判，再上机

## 7. 踩坑教训

- **"偏白"不等于"太亮"**：真正的病是"顶到夹平值"，读数上表现为跨度塌到 24 级。
  只要看到"云亮度 p95 = 255 且 p50 ≥ 235"，先怀疑硬夹，不要先调反照率。
- **参照点常量必须跟着门控走**：门控（gap gate）改一次，幸存样本的分布就整体平移，
  任何"以相对密度为横轴"的映射都要重标，否则静默退化成常量偏移。
- 肩部函数要 C¹：只用 `smoothstep` 拼接会在拐点留下斜率断点，画面表现为一圈可见的"亮边环"。

**如果只能留一句**：云发白先关掉硬夹——把 `min()` 换成肩部，梯度自己就回来了。
