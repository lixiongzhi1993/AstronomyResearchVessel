# BUG-0171：同一颗行星跨过 12° / 60° 换了一片地貌（程序化天体的体固系分叉）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-22 |
| 最后更新 | 2026-11-22 |
| 状态 | 已修复 · JVM 已验证 · **模拟器已验证**（T0 圆面 ↔ T1 球面代理同片 A/B：花纹相关 +0.82，转 180° 后 ≈ 0；T2 曲壳正常接管，见 §5） |
| 复现次数 | 1（2026-11-22 自查，审查 §3.1 / 缺口 #10） |
| 影响模块 | `porthole`（T0 圆面 / T1 球面代理）、`surface`（气巨条带）、`math`（极区判据）、`navigation`（经纬度口径） |
| 回归锁 | `SurfaceBandBodyFrameConsistencyTest`（3 例：四档同向 / 判定只看档 / 极区东向一套答案）；`PhaseBasisTest` |
| 相关文档 | [`docs/changes/2026-11-22-cross-band-body-frame.md`](../changes/2026-11-22-cross-band-body-frame.md) · 审查 §3.1 · `math/PoleGuard.kt` |

## 1. 现象（关键词优先，写用户原话）

> 本次由自查发现（审查 `module-gap-audit-2026-11-22.md` §3.1 记录在案），没有用户截图；现象是"同一片地表在不同档不同位置"。

| 关键词 | 说明 |
| --- | --- |
| `跨带换脸` / `地貌挪位置` | 同一颗行星在 T0→T1→T2 交界处大洲 / 山脉换了一片 |
| `useEarthSkin` / `EarthSkinSuitability.applyTo` | 改前决定"要不要换算到天体固定系"的条件 |
| `天球系` / `天体固定系` / `SkyToBodyFrame` | 两个系的差别；到站船头 `(0,0,-1)` 时差 `(x,y,z)→(−x,y,−z)`（经度 180°） |
| `POLE_GUARD_DOT` / `POLE_ALIGNMENT_LIMIT` / `0.97` / `0.9995` | 极区退化三套阈值 |
| `极区东向不一致` / `76.5°` | 高纬地表纹理朝向与地形锚点东南北不是同一套 |

**可观察的行为**：

- 非地球（程序化）行星：角径 < 12° 的圆面着色器与 12°–60° 的球面代理用**天球系**方向查地表；
  60° 以上的曲壳 / 地形块用**天体固定系**。同一颗行星跨过 12° / 60° 时，同一片地貌落在不同经纬度
  （JVM 实测方向点积 **−1.0**，正好对跖）。
- 高纬（75.9°–88.2°）：圆面 UV / 云场切向基用 `+X` 当参考轴，而经纬度读数 / 地形锚点仍用真东
  `cross(+Y, d)` ⇒ 两处东向夹角实测 **126.2°**（76.5°）。

**不成立的行为**（用来排除误解）：

- 不是"圆面没跟观察者走"（那是 BUG-0149，已修，且只影响地球）。
- 不是"跨带淡入淡出没做"（`CrossBandFade` 正常）。
- 不是"贴图 / 色板不同"（同一档内两套底色本来就应该不同；这里错的是**坐标**）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM 纯函数（必现）；模拟器人眼（后） |
| 前置 | 任一**非地球**行星；到站船头 ≠ `(0,0,-1)` 时最明显 |
| 步骤 | 1. 把船摆到该行星半角 30°（T1）记下窗外地貌；2. 摆到 65°（T2）看同一片地貌是否在同位置 |
| 触发概率 | 必现（只要两个系不同向） |

## 3. 根因

**一句话**：四条渲染路径对"方向在哪个系"的判定挂在 `useEarthSkin` 上，只有真实地球皮肤才换算到天体固定系，其余天体把天球方向直接当地表方向。

- 根因 A（`porthole/PortholeSpace.kt:skyDiscRecipeOf`）：`bodyFrame = if (useEarthSkin) skyToBodyFrameOf() else null`；
  `null` 分支把 `+X/+Y/+Z` 直接当天体轴 ⇒ 程序化天体的 T0 圆面按天球系画地表。
- 根因 B（`porthole/PortholeSpace.kt` 球面代理缓存键处）：`skinFrame = if (useEarthSkin) skyToBodyFrameOf() else null`，
  `SphereProxy.vertexColorAt` 不换系 ⇒ T1 顶点色按天球系采高度场 / 色板。气巨的
  `buildBandedShell` 连 `skinFrame` 参数都没有，条带纬度直接读天球 `y`。
- 根因 C（极区）：`SurfaceGeo.POLE_GUARD_DOT = 0.9995`、`PhaseBasis.POLE_ALIGNMENT_LIMIT = 0.97`、
  `SkyToBodyFrame` 用"叉积长度平方 < 0.5"（45°）三套不同判据；`CloudField` 还抄了第四份 `0.97`。
  同一纬度上"东"从哪根参考轴算出来不同。

**为什么以前没发现**：判据缺失。跨带一致性没有 JVM 用例；地球路径（BUG-0149 修过）恰好是**唯一**
会换算的天体，所以模拟器上看起来"没问题"；高纬观感差异被"极区本来就是抽象"掩盖。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SurfaceBandBodyFrame.bodyFrameFor(band, frame)`：**只按档位**回答要不要换算，签名里没有天体身份 / 皮肤参数 | `surface/SurfaceBandBodyFrame.kt` |
| 2 | T0 圆面统一换算：删除 `useEarthSkin` 分叉，`toBodyX/Y/Z` 与 `sunDirectionBody` 都走同一个映射 | `porthole/PortholeSpace.kt:skyDiscRecipeOf` |
| 3 | T1 球面代理统一换算：`skinFrame` 恒为该映射；气巨 `buildBandedShell` / `bandedShellColorAt` 增加 `skinFrame` 参数 | `porthole/PortholeSpace.kt`、`surface/SphereProxy.kt` |
| 4 | 极区判据合并为一份：`PoleGuard.PARALLEL_DOT = 0.9995` + `isParallel/firstUsableAxis`；`SurfaceGeo` / `PhaseBasis` / `CloudField` / `SkyToBodyFrame` 全部调用它 | `math/PoleGuard.kt`、`math/PhaseBasis.kt`、`math/SkyToBodyFrame.kt`、`navigation/SurfaceGeography.kt`、`surface/CloudField.kt` |
| 5 | 代理建网格日志加 `体固系=已换算(…到站船头…)`，作为"接线真的发生"的读数 | `porthole/PortholeSpace.kt` |

**不变式**：

> 对任意 `(到站船头, 纬度, 经度)`，T0 圆面 / T1 球面代理 / T2 曲壳 / T3 地形块求出的天体固定系方向两两点积 ≥ 0.9999；
> 且 `phaseBasisOf(d).east` 与 `SurfaceGeo.enuOf(d).east` 对任意方向同向（|点积| ≥ 0.9999）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 用例（改前） | `同一经纬度在四档求出的方向必须同向` **红**：程序化天体 T0 与 T2/T3 点积 `−1.0`；`极区东向只有一套答案` **红**：76.5° 夹角 **126.2°** | `未验证`（红灯只是缺陷证据，不是验证结论） |
| JVM 用例（改后） | 上述 2 例 + `体固系判定只看档不看天体` 全绿；全量 **2934 例 / 0 失败 / 1 跳过**（BUG-0143 既有跳过） | `未验证`（纯函数通过不等于画面通过） |
| 模拟器（2026-11-22 15:33–15:37，`emulator-5554`，阋神星） | ① `planet 20` → T0 圆面正常出画（截图 `.tmp-shots/a6-t0-eris.png`，均值 45.5，非黑非白）；② `planet 70` → `SURFACE-BAND: 进入曲壳带 半角=70.00°` + `T2-接管门: 接管`，曲壳出画（`.tmp-shots/a6-t2-eris.png`）；③ 无异常 / 崩溃日志 | `模拟器已验证`（只证明这两档出画，不证明"同一片地貌"） |
| 模拟器（T1 分支） | 本构建里 GPU/CPU 圆面覆盖到 **66–68°**（日志 `圆面覆盖66.0°`），20° 时圆面直接接管，`行星球面代理 激活=1 窗数=0`；`surface gpu product off` 后仍由圆面接管。T1 代理只在圆面建件失败 / 被关闭时生效，属降级分支 | `未验证`（当轮未做 A/B；已于同日补做，见下两行） |
| 模拟器 A/B（2026-11-22 16:00 前后，`emulator-5554`，阋神星）：**构建 A** `SKY_DISC_PLANETS_ENABLED = true`（产品默认） | `tier lock sublight` + `lever 0` + `planet 20` → 船位 `(60.93732, 0, −29.67781) AU`、`surface where` = 纬度 `+0.0000°` / 经度 `180.0000°`；日志 `SURFACE-DISC: 圆面已接管 … 渲染半角=85.59°`；截图 `.tmp-shots/a6-ab-on-20.png`（6 帧同值，均值 45.35） | `模拟器已验证` |
| 模拟器 A/B：**构建 B** `SKY_DISC_PLANETS_ENABLED = false`（临时，验完已改回） | 同一摆位（船位与经纬度逐位相同，`离面=2235.0 km`）→ 日志 `球面代理建网格 天体=阋神星 … 体固系=已换算(0/0/-8)`（=**这条降级路径真的走了新映射**）；截图 `.tmp-shots/a6-ab-off-20.png`（6 帧同值，均值 43.34） | `模拟器已验证` |
| **跨带同片判据**（上面两张图，`python tools/emulator/ab_cross_band.py`） | 高通后同一屏幕网格相关：σ=24/48/90 px 分别为 **+0.8195 / +0.8162 / +0.8248**；把代理图绕圆心转 180° 后为 **+0.0045 / −0.0045 / +0.0080**。两图剪影半径 717 / 726 px（比 1.012）⇒ 几何一致；花纹逐点对上、且对位置敏感 ⇒ 同一片地貌。工具退出码 0 | `模拟器已验证` |
| 模拟器（T2 锚点） | `planet 65`（阋神星）→ `SURFACE-BAND: 进入曲壳带 半角=65.00°` + `T2-接管门: 接管`，曲壳出画（`.tmp-shots/a6-eris-t2-65.png`，均值 101.17）；同一经纬度 `(0°, 180°)` | `模拟器已验证`（曲壳照常，未参与 A/B：见下方「没覆盖的」） |

**没覆盖的**：

- 真机未验证。
- **T2/T3 没有参与这次像素 A/B**：曲壳（60°+）与地形块（85°+）的画面与圆面 / 代理的视场尺度差一个量级，
  像素级对齐需要另一套标定。它们的"同一片"由 JVM 用例锁（三条路径的推导互相独立，点积 ≥ 0.9999），
  模拟器上只验证了"照常接管、照常出画"。
- 圆面与代理的**绝对亮度 / 色相不可比**（着色器 vs 顶点色两套材质，实测中心色相差一档），
  所以判据只用高通后的**花纹位置**，不用色彩。
- 高纬观感变化（`PhaseBasis` 阈值 0.97 → 0.9995）用**同一片地表**换取极区纹理朝向一致，
  76°–88° 的圆面 UV 会与改前不同 —— 这是设计取舍，不是回归，需人眼确认没有出现"极点附近纹理被拉花"。
  本轮只做了 20° / 65° 的低纬摆位，**没有**专门拍 80°–89°。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceBandBodyFrameConsistencyTest" --tests "com.spacetraveler.math.PhaseBasisTest" --tests "com.spacetraveler.math.SkyToBodyFrameTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 模拟器 `planet 70`：`SURFACE-BAND: 进入曲壳带 …半角=70.00°` + `T2-接管门: 接管` 必须出现（曲壳出画）。
- 模拟器 `planet 20`：圆面出画（截图非黑非白）；日志里 `行星球面代理 … 窗数=0` 属正常（圆面覆盖到 66–68°）。
- `球面代理建网格 … 体固系=已换算(…)` 只在**圆面被关闭**这条降级路径上出现；要看它就把
  `PortholeSpace.SKY_DISC_PLANETS_ENABLED` 临时改 `false` 重装（**验完必须改回 `true`**）。
- 跨带同片 A/B（每题都跑，约 3 分钟）：正常构建拍 `planet 20` 一张 → 关圆面重装再拍一张 →
  `python tools/emulator/ab_cross_band.py 圆面.png 代理.png`。判据：`corr(原样) ≥ +0.30` 且
  `corr(绕心转180°)` 接近 0（本轮 +0.82 / +0.00）。两张图必须同机位：`status` 船位与
  `surface where` 经纬度一致，剪影半径比 ≤ 1.1。
- 89° / 近极点：圆面纹理没有拉花、没有"两套北"。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"哪个系"是契约，不是实现细节**。把它写成 `if (useEarthSkin)` 就等于把契约交给了资源是否存在。
2. **地球路径修好 ≠ 四档一致**：BUG-0149 修的是地球，而"其它天体不换算"被当成了默认行为，
   于是同一个缺陷在另外 90% 的天体上继续存在。
3. **极区阈值必须只有一个数**：三份不同阈值的代码各自都能"通过自己的直觉检查"，
   只有把两处的输出放在一起比才看得见 126° 的分歧。
4. 红灯要**先跑出来并留下数字**（`−1.0` / `126.2°`），否则"改了以后是绿的"证明不了什么。

**如果只能留一句**：同一个量在两处各写一份判据，最终一定会给出两个答案 —— 让它在类型上只能有一份。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-22 | JVM | 任一非地球行星；四档方向比对 / 极区东向比对 | —（首次，由 2026-11-22 审查 §3.1 提供线索） | — |

## 9. 未决 / 边界

- 天体**没有自转轴模型**：`SkyToBodyFrame` 的 `up` 是黄道法线、`+Z` 是到站船头，所谓"体固系"是叙事坐标。
  换真自转轴时只换 `SurfaceGeo.POLE_AXIS` / `PRIME_MERIDIAN` 与 `SkyToBodyFrame` 的基，本 bug 的判定不受影响。
- T4（落地 / 悬停）与 T3 共用体固系；`SurfaceBandBodyFrame` 已把它列进"恒等"，但 T4 没有独立视觉路径，
  未来接独立渲染时要重新回答"它的方向在哪个系"。
- 本轮 A/B 靠**临时关掉编译期开关** `SKY_DISC_PLANETS_ENABLED` 重装来让 T1 可见（改回 `true` 已确认）。
  若以后要频繁验 T1，建议加一个运行期调试指令（例：`surface disc off`）省掉构建回合；本轮没加，
  因为已有编译期开关可用，加指令还要连带索引与单测。
