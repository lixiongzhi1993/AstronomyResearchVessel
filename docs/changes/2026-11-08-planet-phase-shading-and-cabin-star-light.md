# 修改报告：行星 impostor 昼夜相位（B）+ 舱内中央恒星平行光（A）

- 日期：2026-11-08
- 触发：用户续做上一份报告 §5 的「B → A 光照方案」
  （[`2026-11-08-orbit-ring-planet-fade-and-star-glare.md`](2026-11-08-orbit-ring-planet-fade-and-star-glare.md) §5）
- 影响面：需求 · 设计 · 代码（`universe/`、`navigation/`、`lighting/`、`tablet/`、`debug/command/`）

---

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（阶段 B） | 大角径行星 = 一张 `UnlitMaterial` 平四边形，整体同一亮度 | 角径 ≥ 0.15° 的行星改画**极坐标圆盘**，逐顶点按"球面法线 · 恒星方向"做昼夜相位（晨昏线 + 夜面 6% 环境底） | 用户 2026-11-08："太阳在太阳系中应该是一个较大的光源" |
| 2 | 设计（阶段 A） | 舱内没有光源，窗框 / 玻璃靠 `emissive = 0.04` 保住轮廓，"永远一样亮" | Stage 世界挂一盏 `DirectionalLightComponent`，方向取**窗外那颗主星**、强度按光度/距离、颜色按色温 | 同上；上一份报告 §5 A 方案 |
| 3 | **事实修正** | 以为强度是 0–1 的"相对亮度"（产品值定 0.22–2.4） | 强度是**物理级光度**（官方示例 `2000f`）；1 AU 处产品值 **2000**、上限 4000、下限 200（可读性下限） | 实测 + 官方《动态光照》原文，见 §2.2 |
| 4 | **事实修正** | 以为平行光的照射轴是实体局部 `+Z`（猜的） | 官方原文：默认朝向 `(0, 0, -1)` ⇒ 照射轴 = 实体局部 **−Z** | 官方《动态光照》"Change the position and orientation of light sources" |
| 5 | 调试入口 | 无 | `light` / `light intensity <0..200000\|auto>` / `light dir <方位°> <仰角°\|auto>` | 标定需要"发一条、拍一张" |
| 6 | 需求确认（未改） | —— | **只有 `STAR` 才开这盏灯**；行星 / 黑洞不照亮舱内 | 反射光在 3D 预算里忽略；暗天体照亮房间会误导"哪里是光源" |

---

## 2. 每条变更的展开

### 2.1 阶段 B：行星 impostor 的昼夜相位

- **原来的设计**：`BodyImpostorMesh` 把所有天体画成面向眼睛的四边形（`UnlitMaterial`）。
  行星与恒星用同一套贴图逻辑，都是"整张圆面同一亮度"。
  ⇒ 地球在开局是**半相位**（相位角 90.02°、被照亮比例 0.500），但画面上是一整块均匀的球。
- **新的设计**：`universe/PlanetPhase.kt`（纯函数，可脱机单测）：

  | 量 | 公式 | 说明 |
  | --- | --- | --- |
  | 圆盘偏移 | `(u, v) = (x / halfSize, y / halfSize)`，`u² + v² ≤ 1` | 归一化到单位圆盘 |
  | 球面法线 | `n = u·T + v·B − √(1 − u² − v²)·V` | `T`/`B` 是切平面基，`V` 是视线方向 |
  | 亮度 | `b = ambient + (1 − ambient)·max(0, n · L)` | `L` = 行星 → 恒星（Stage 单位向量） |
  | 环境底 | `NIGHT_AMBIENT = 0.06` | 夜面不是纯黑：纯黑会让夜面轮廓"消失在空中" |

  - 只对 **角径 ≥ `PHASE_MIN_HALF_ANGLE_DEG = 0.15°`** 的行星生效。更小的行星在屏幕上
    只有 1–3 个像素，相位看不出来，却要多付 169 个顶点 × N 颗。
  - 几何：24 扇区 × 5 圈圆盘 + 2 圈光晕 = **169 顶点 / 936 索引**；小行星仍是 4 顶点四边形。
  - 光晕顶点把 `(u, v)` 钳到单位圆边界（`PlanetPhase.brightnessAt` 内部的钳制）：
    否则光晕外圈的 `n · L` 会因为 `√(1 − u² − v²)` 变虚而出现一圈**夜面亮环**。
- **为什么改**：用户指出"太阳应该是较大的光源"。恒星作为光源的第一层含义就是
  **行星被它照亮一半**；没有晨昏线，"太阳在这里"只能靠位置读，不能靠光影读。
- **影响**：`SkyBody` 新增 `sunDirectionStage: Vec3? = null`（`SystemSkyFromCruise` 填
  "行星 → 主星"的 Stage 方向）；`BodyImpostorMesh` 在 `sunDirectionStage != null` 且角径够大时
  走 `appendPhaseDisc`，否则维持原四边形。**天球 / 星系 / 星系团的天体** `sunDirectionStage`
  恒为 `null`，行为完全不变。
- **没覆盖的**：真空中的行星**没有大气边缘光**；卫星不参与（本轮只有主星方向）。

### 2.2 阶段 A：舱内中央恒星的平行光

- **原来的设计**（上一份报告 §5 的 A 方案）：舱内没有任何光源实体。
  `FrameMaterialPalette` 的 PBR 反照率永远不会被照亮，只能靠 `emissive = 0.04` 兜底。
- **新的设计**：

  | 组件 | 做法 |
  | --- | --- |
  | 实体 | `lighting/SystemLightRig`：`Entity` + `DirectionalLightComponent`，挂在 `SpatialViewContent` 根上（**不随舷窗场景重建**） |
  | 方向 | 取这一帧窗外那颗主星的方向（与 `SystemSkyFromCruise.bodiesOf` **同一个** `starDir`），光行进方向 = `−主星方向`；`quatFromTo(局部 −Z, 行进方向)` 写 `TransformComponent` |
  | 强度 | `SystemLightModel.intensityOf`：`x = L / d²`，`I = 4000 · x/(x+1)`，钳到 `[200, 4000]` |
  | 颜色 | `SystemLightModel.colorOf`：黑体拟合（与窗外那颗星同一个 `kelvinToRgb`）后**归一化到峰值 1**，亮度只由强度决定 |
  | 开关 | 只有 `SystemCenterKind.STAR` 且主星方向存在时开灯；否则 `hide()`（强度归零，不摘实体） |
  | 阈值 | 方向变化 < 0.05°、强度变化 < 1%、颜色变化 < 1% 时不写属性（避免每帧一次 ECS 写入） |
- **单位踩坑（本轮最重要的一条）**：最初把强度当"0–1 相对亮度"，产品值 0.22–2.4。
  2026-11-08 在模拟器上开 / 关这盏灯并逐像素比对整帧：**平均差 0.005 / 最大 2** —— 完全没有像素变化。
  官方《动态光照》示例给立方体打光用的是 `DirectionalLightComponent(Color4.WHITE, 2000f)`。
  改成调试指令扫描强度后才看清：200 才有可见变化，1000 以上画面基本饱和。
  ⇒ 1 AU 处产品值定为 **2000**（与官方示例同量级），上限 4000（0.3 AU 以内饱和），
  下限 200（可读性下限，**不是物理量**：30 AU 处真实阳光只有 1 AU 的 1/900，按物理走窗框会全黑）。
- **方向轴**：官方原文「The position and orientation of the light are determined by the transform
  of the entity it is added to, **with the default orientation being (0, 0, -1)**」。
  实现里的 `LIGHT_TRAVEL_LOCAL_AXIS` 因此是 `(0, 0, −1)`，不再靠猜。
- **为什么不用点光源**：恒星在 1 AU 处张角 0.27°，照到舷窗上时窗框各点的入射方向差别
  小于万分之一度；平行光不参与衰减 / 阴影距离计算，更便宜，且方向天然跟船位走。
- **影响**：`PortholeEditorHost` 新增 `ensureSystemLight` / `updateSystemLight`（每帧在系内超巡分支调用）
  与 `dispose()` 里的显式 `release()`（实体挂在根容器上，比舷窗场景活得久）。
- **没覆盖的**：行星反射光照亮舱内（预算里不做）；阴影（`castsShadow = false`，房间没有实体几何）。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`../design/universe-visuals.md`](../design/universe-visuals.md) §6.7.3 | 把"没做的（下一轮）：真正的 SDK 光照"改成指针（已实施，见本报告） |
| [`../design/universe-visuals.md`](../design/universe-visuals.md) §6.7.4 | 新增：行星 impostor 昼夜相位 |
| [`../design/universe-visuals.md`](../design/universe-visuals.md) §6.7.5 | 新增：舱内中央恒星平行光（含强度单位与方向轴两条事实） |
| `docs/knowledge-base\pico-emulator\05-observed-limits.md` | 新增 C45：`DirectionalLightComponent` 的强度是物理级光度；平行光照射轴 = 实体局部 −Z |
| `docs/knowledge-base\pico-emulator\05-observed-limits.md` | 新增 C46：模拟器上"开灯 / 关灯"不能用单帧 A/B 判定（同参数连拍亮度 9.6–41.9 抖动） |
| `docs/knowledge-base\CHANGELOG.md` | 追加两行 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | 绿（新增 `PlanetPhaseTest` 6 例、`SystemLightModelTest` 8 例、`DebugCommandParserTest` 的 `light` 用例） | `模拟器已验证`（JVM） |
| `light status`（1 AU，太阳系开局） | `灯=有 方向=(0.00, 0.00, -1.00) 强度=2000.00 色=(1.00, 0.94, 0.91) 来源=恒星` | `模拟器已验证` |
| `light dir 45 10` → `light status` | `方向=(0.70, 0.17, -0.70) … 来源=指令`；`light dir auto` 恢复 `(0.00, 0.00, -1.00)` | `模拟器已验证` |
| `planet 7`（换到另一个行星系，距主星 0.109 AU，K 型星） | `强度=1647.01 色=(1.00, 0.74, 0.45)` ⇒ 强度与色温都随中心天体变化 | `模拟器已验证` |
| 开 / 关灯逐像素 A/B | **无法判定**：同参数连拍整帧均值在 9.6–41.9 之间抖动（黑帧 + 自动曝光），光照差异被噪声淹没；分区中位数能看到"中间带 13–27 灰阶"的系统差异，但不稳定 | `未验证`（观感） |
| 行星昼夜相位的**观感** | 几何与纯函数有单测；截图无法在噪声里稳定读出晨昏线 | `未验证`（观感） |
| 太阳系方位与轨道线的独立复算 | 见 §5 | `模拟器已验证`（数学） |

### 4.1 太阳系方位 / 轨道线复核（本轮第二件事）

用 `.tmp-shots/solar_audit.py` 独立复算（镜像 Kotlin 公式但**不复用**它的采样结果）：

| 项 | 读数 | 判据 |
| --- | --- | --- |
| 船位 | 方位 92.771°、`r = 1.000000 AU`、离黄道面 29,920 km | 开局样本 |
| 地球 | 方位 92.72°（与船相差 0.05°）、距船 0.00082 AU、角径 5.921° | 正前方、角径与 `OPENING` 日志一致 |
| 地球相位角 | 90.02°，被照亮比例 0.500 | **正好半相位** ⇒ 阶段 B 的判据 |
| 8 条轨道与黄道大圆的偏离 | 除地球外 ≤ 0.041° | 共面 |
| 地球那条轨道 | 最大偏离 14.0° | **不是缺陷**：地球轨道半径 = 船半径，轨道圆从船脚下穿过；离船最近的那些点方向由"离面 2.99 万 km"主导，必然偏离黄道面 |
| 行星到自己的轨道线（2000 采样） | 内行星 ≤ 0.022°；地球 4.8° | 同上：按 θ 均匀采样在"轨道离船最近处"角步长被放大；Kotlin 侧对这段做了近弧二分加密 |
| 地球环线可见像素（`face body 2` + `count_yellow.py`） | 22,253 个黄色样本 | 线穿地球、不断开 |

---

## 5. 未决问题

1. **舱内平行光的观感**：模拟器的采帧噪声（黑帧 + 自动曝光）盖过了光照差异，
   只能等真机验。判据写在 KB C46：真机上 `light intensity 0` / `auto` 各拍 5 张、
   取中位数，中间带（窗框 / 舱壁）应当有单调可读的亮度差。
2. **强度上限 4000 是否适合真机**：模拟器上 1000 以上已经饱和，真机的曝光曲线可能不同。
   真机标定只改 `SystemLightModel.MAX_INTENSITY` 一个常数（1 AU 的读数 = 它的一半）。
3. **行星昼夜相位的晨昏线锐度**：现在是硬 `max(0, n·L)`，真实行星有大气散射导致的
   晨昏线柔化。本轮不做（要额外的散射近似），留待出现"行星边缘太硬"的反馈再开。
