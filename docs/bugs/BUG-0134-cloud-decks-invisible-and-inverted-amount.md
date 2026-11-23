# BUG-0134：行星云层「一层都看不见」，且云量写成反过来用

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 源码已修 · 画面待标定（见 §10：原「成片白云」的判据跑在旧着色器包上） |
| 复现次数 | 1（本轮修改云层时自查；尚未被用户作为独立现象报告） |
| 影响模块 | `celestial/shading`（T1 球面代理配色）· 着色器 `planetSurface.glsl` / `planetSurfaceLite.glsl`（T2 窗面） |
| 回归锁 | `PlanetSurfaceShaderDeterminismTest.云量越大晴空阈值越低且干旱天体不会满云` · `PlanetSurfaceShaderParityTest.云层是两张球壳且海面也被覆盖`（新增正则锁） |
| 相关文档 | [`docs/changes/2026-11-18-planet-surface-cloud-decks.md`](../changes/2026-11-18-planet-surface-cloud-decks.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「从外太空看，天体球体云层/地面没有层次感」「近地轨道看见的云层和天空又层次感，并且是体积云」

| 关键词 | 说明 |
| --- | --- |
| `云层看不见` / `没有云` / `密度 0` / `no cloud` | 画面上完全没有云，重打包 + 完全卸载重装后依旧 |
| `psApplyCloudDecks` / `psCloudShellHit` / `camBody` | 双壳体积云近似的函数名与关键中间量 |
| `cloudCoverage` / `cloudClearThreshold` / `0.07` | 云量字段与其派生阈值 |
| `火星满云` / `Earth 全白` | 阈值取反方向的另一种表现 |

**可观察的行为**：

- 火星 `planet 80 3`（离面约 52 km、日面），窗内是均匀赭色地面，**看不到任何云**；
  云量 0.07 按"阈值"解释时本应是"近满云"，与画面完全相反。
- 地球 `planet 80 2` 窗心是 (241,250,255) 的近纯白 —— 这一片**是**云，证明着色器链路本身是通的。

**不成立的行为**（用来排除误解）：

- 不是"独立显卡没画"：`surface gpu status` 报 `GPU=已建`、`GPU参数=有`；
  `surface gpu product off` 切回 CPU 光栅后画面显著变化（均值差 10.9/255）⇒ GPU 窗面确实在画。
- 不是"材质丢了"（BUG-0124）：bundle 从 610 712 B 长到 624 523 B，端口 `Default_32` 齐、
  材质能加载，没有 `NO_ENTRY`。
- 不是"设备端缓存"：先试了 `adb uninstall` + 重装，现象不变。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`planet 80 3` 火星 / `planet 80 2` 地球） |
| 前置 | `DEBUG_PLANET_SURFACE_PROBE = false`（产品窗面走 Lite 材质）；T2 带内 |
| 步骤 | 1. `planet 80 3` 2. `sun phase -55`（转到日面） 3. `shot.py --burst 5 --hide-panels` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：云壳求交把眼睛放到了星球背面，同时云量被当成"晴空阈值"用（方向也反了）。

- 根因 A（路径：`planetSurface.glsl` / `planetSurfaceLite.glsl` 的 `camBody`）：
  着色器里 `centerStage = centerDirStage * eyeDistanceM` 是**「眼 → 球心」**向量，
  而云壳求交要的是**眼睛相对球心**的位置，即它的**反向**。写成 `+centerStage` 等于把眼睛
  摆到球心另一侧 3.44×10⁶ m 处；此时 `psCloudShellHit` 的判别式对任何地表方向都为负 ⇒
  两层云壳全部 `continue`，云静默消失（没有日志、没有黑屏，只是"没画"）。
- 根因 B（路径：`PlanetSurfaceShader.kt:landSurfaceInto` 与两个 GLSL 的 `psCloudDensity`）：
  `cloudCoverage` 的字段语义是**云量**（0 = 无云、1 = 全云，见 `PlanetAppearance` 字段注释），
  但三条渲染路径都直接把它当 `smoothstep` 的**下界（晴空阈值）**。
  于是云量越低的干旱天体温阈值越低、云越多：火星 0.07 ⇒ 阈值 0.07 ⇒ 近满云；
  金星 0.94 ⇒ 阈值 0.94 ⇒ 几乎晴空。A 修好后这一条会立刻"显形"（火星变白球）。

两条根因**各自都能单独造成"画面不对"**：A 造成"完全没有云"，B 造成"云量方向相反"。
A 掩盖了 B —— 因为 A 让云层整体消失，B 的反向在画面上无从观察。

**为什么以前没发现**：

- 没有任何云层判据：T2 的判据一直看"地面有没有细节 / 肤色对不对"，云是叠加层，缺了不报错。
- 云量字段名与用法都叫 `cloudCoverage`，读代码时"云量"与"阈值"两个语义只差一个取反，
  不做单调性断言就不会暴露。
- T0/T1 远景里火星被 BUG-0132 的"灰白远景"盖住，云的观感从未被单独评估。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 云壳求交改用眼睛相对球心的位置（取负） | `planetSurface.glsl` · `planetSurfaceLite.glsl` |
| 2 | 云量 → 晴空阈值集中到一个属性 `cloudClearThreshold = clamp(1 − cloudCoverage, 0, 0.98)`，CPU / GPU 用同一口径 | `PlanetAppearance.kt` · `PlanetSurfaceShader.kt` · 两个 GLSL 的 `psCloudDensity` |
| 3 | 高云层云量改为 `coverage × 0.55`（原来在**阈值**口径上 `+0.18`，换成云量口径后会把高云加成比低云更满） | 两个 GLSL 的 `psApplyCloudDecks` |
| 4 | 新增回归锁：GLSL 必须出现 `1.0 - coverage`；JVM 锁单调性与三档阈值 | `PlanetSurfaceShaderParityTest` · `PlanetSurfaceShaderDeterminismTest` |

**不变式**：

> 同一天体上，`cloudCoverage` 增大 ⇒ 云覆盖面积单调不减；`cloudCoverage ≤ 0.12` 的天体
> （火星 / 沙漠）晴空阈值 ≥ 0.88，即画面主体仍是地表色而不是白色。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测（2 534 例） | 全绿；新增 1 例语义锁 + 1 条 GLSL 正则锁 | `JVM 已验证` |
| 模拟器截图 A/B（火星 80°，日面） | 修复前窗内无云；修复后地球窗心 (241,250,255) 为云、火星仍以赭色地表为主（云量 0.07 只剩稀薄絮状） | `模拟器已验证` |
| bundle 重建 | 624 523 → 640 757 B，`Default_32` 端口齐全，材质加载无报错 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

**未验证的部分**：

- 两层云壳的**视差量**没有量化判据（需要同一机位两个眼高做 A/B 求差，本轮只做了人眼观察）。
- 高云 / 低云的相对亮度（0.78 / 0.55）在真机 HDR 管线下是否仍能分出层次，未验。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.celestial.PlanetSurfaceShaderDeterminismTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.gpu.PlanetSurfaceShaderParityTest"
```

人工 / 日志判据：

- `planet 80 3` + `sun phase -55`：窗内**不应**出现大面积白色（火星云量 0.07）。
- `planet 80 2` + `sun phase -55`：窗内**应**出现成片白云（地球云量 0.50）——
  这是"云壳求交真的求到了"的阳性判据。
- `surface gpu status` 必须报 `GPU=已建 … GPU参数=有`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **坐标系的"反向"是这一类无声缺陷的常客**：`centerDir * distance` 这种量，
   名字里没有"从谁指向谁"，读代码时两种解释都通。凡是把它当"位置"用的地方，
   注释必须写明"谁相对谁"。
2. **一个字段的语义要在唯一一处落成代码**：`cloudCoverage` 的"云量 / 阈值"歧义
   同时在 Kotlin 与两份 GLSL 里各写一遍，改一处漏两处。收敛成
   `PlanetAppearance.cloudClearThreshold` 之后，至少 CPU 侧只有一个定义点，
   GLSL 侧用正则锁住写法。
3. **"没画"和"画错"要分开判**：先找一条**阳性判据**（地球必须是白云），
   它不成立时才是链路问题；火星"没有云"本身既可能是"该没有"也可能是"没画"。

**如果只能留一句**：写"位置"之前先问一句"谁相对谁" —— 一个负号能让整层效果静默消失。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | 模拟器 | 双壳体积云首次落地的同一天 | —（首次） | — |

## 9. 未决 / 边界

- 云层与 T3 地形（贴地）之间没有过渡：T3 接管后云完全不参与，贴地看不到"头顶的云"。
  这是已知未开发项（体积云需要 `sampler3D`，平台没有，见 KB 06 §4.0.2）。
- 云层噪声频率在着色器里写死（低 8.5 / 高 20），没有跟随 `PlanetAppearance.cloudScale`，
  与 T1 球面代理的云纹频率（用 `cloudScale`）不一致；要统一需要再加一个
  `CustomFunction_Default_33` 端口，本轮为控制风险没有加。

## 10. 证据更正（2026-11-18 晚，[BUG-0135](BUG-0135-t2-porthole-white-wash-stale-shader-bundle.md) 发现）

**§1 与 §5 里「地球窗心 (241,250,255) 是成片白云 ⇒ 云壳求交真的求到了」这条阳性判据
作废**：那张截图跑在一个**着色器是旧版**的包上（`MaterialCache` 未清，`.mat` 停在 17:57，
双壳云那 12 个函数一个都不在包里）。当时看到的 (241,250,255) 是**旧版单层云把半屏铺满**，
不是新双壳云。

- 本文 §3 的两条根因（`camBody` 符号、`cloudCoverage` 当阈值）**仍然成立**：它们在源码里，
  由 `PlanetSurfaceShaderParityTest` / `PlanetSurfaceShaderDeterminismTest` 的正则与单调性锁住。
- 但「修复后画面是什么样」**未验证过**：清缓存重打包后（bundle 641 908 → 652 012 B），
  地球 T2 窗区近白 0.0%、云壳平均 alpha 只有 **0.033**（`debug 11` 均值 (12,12,0)/255）
  ⇒ 云**偏少**，谈不上"成片白云"。
- 因此本文状态从「已修复 · 待真机人眼」改为 **「源码已修 · 画面待标定」**：
  云壳求交通不通要用 `debug 11`（有没有分层）判，不能再用最终色判。
- 云偏少的量化与成因（各频带云团遮罩**相乘**导致覆盖被乘没）见
  [BUG-0135](BUG-0135-t2-porthole-white-wash-stale-shader-bundle.md) §9。

