# 调研：真机三个无缝降落画面缺陷的根因（T1）

- 日期：2026-12-13
- 现象（用户原话，2026-12-13 真机火星→地球降落观感）：
  1. 天体模型在一定的距离直接消失，后又加载出来；
  2. 天体未成功遮挡背后的星辰，反而显示在天体表面；
  3. 地块加载缓慢，仍能看出不同距离下交接替换的过程，无缝降落不完善（降落后地形完整）。

## 1. 已查（先查再动手，勿重复调研）

- bug 库：BUG-0359（天体接近消失，已修真机验证）、BUG-0147（灰白半透明球 GazeConeLod，已修）、
  BUG-0373（贴地天球层深度反了，已修待真机）、BUG-0350（LOD 换级阻塞 T3，已修）、
  BUG-0361（地形接缝，已修待真机）、BUG-0382（CDLOD morph 距离口径，已修待真机）。
- 设计：`render-target-tiers-and-leg-pacing.md`（七档 POINT…WORLD + 分级装载 + 滞回）、
  `seamless-landing-architecture.md`、`universe-visuals.md`。
- 代码：`PortholeSpace.kt`（天体建件/层级切换/球面代理摆放）、`SkyLayerDrawStyle.kt`（天球层混合策略）、
  `CelestialDepthCompression.kt`（角径保真径向压缩）、`CdlodNodeSelector.kt`（CDLOD 节点选择+morph）、
  `SphereProxyAdapter.kt`（球面代理材质 TRANSPARENT 不写深度）。

## 2. 关键事实（决定性发现）

### F1：真机飞行测试用的是 TILED 瓦片流（v2），不是 CDLOD v3
- `DebugSwitches.cdlodEnabled` 默认 **false**，注释原文「v3 尚未通过 R1-E 视觉验收，产品仍走旧 T3 瓦片流」。
- 真机 `surface cdlod rig status` = 「单一树 CDLOD 地形=关（rig 未建）」。
- `render tiers status` = `实际=15[贴片=14 世界=1]`：地球走 T3（TILED 瓦片流），其余 14 天体走 PLATE 贴片。
- ⇒ **问题 3（地块加载缓慢、交接替换可见）是 TILED 瓦片流的表现**；CDLOD v3（零顶点上传、一帧选节点+morph）
  正是为消灭这个观感而设计，但尚未通过真机视觉验收（R4 曾被绕过）。

### F2：天球层遮挡完全依赖「球半径比值」，不靠深度（问题 2 的核心）
- `SkyLayerDrawStyle`：背景银河带 OPAQUE（depthWrite=false）、星点/晕圈/深空/星尘 ADD（depthWrite=false）、
  天体层 ALPHA（depthWrite=false）。
- 注释原文：天体层球半径 `BODY_IMPOSTOR_RATIO=0.985` 严格小于星点 0.995 / 深空 0.992，
  半透明队列「由远到近」绘制 ⇒ 天体层必然最后画、盖在星点上面。
- **这个保证只对 impostor 圆面（PLATE，挂在 0.985 球壳）成立**。当天体升到 LOW/PROXY
  （SphereProxy 低模球，TRANSPARENT depthWrite=false）或 disc 圆面（ADR-0026 Phase B）时，
  走 `CelestialDepthCompression.placementOf` 动态摆位（球心距最大 `0.90×skyRadiusM`、半径 `d·sinθ`），
  **不再遵守 0.985 比值** ⇒ 半透明排序可能把天体排到星点之前，星点画在天体表面。
- 需实测确认：具体是哪个画法（impostor / disc / sphere proxy / 恒星真球）遮挡失败，以及排序口径。

### F3：问题 1（天体消失又加载）有两个候选根因
- (a) 层级切换间隙：`PortholeSpace` 注释「同一颗天体不能同时用两种画法…球面代理会同时被跳过 ⇒
  窗外只剩星空，读起来像天体消失了」。虽有 `CrossBandFade`+`applyPlanetProxyFade` 跨带淡化，
  但 disc↔proxy 之间、或 proxy 建件失败降级路径可能仍有空帧。
- (b) BUG-0359 残留：接近到 T3 接管角时天体消失（已修但「真机像素 A/B 未做」，可能有残留）。
- 需实测区分。

### F4：CDLOD morph 机制（问题 3 若归 CDLOD 的候选根因）
- `LOD_DIST_SCALE=5`、`MORPH_ZONE=0.15`；morph 区间占分级距离 15%。
- BUG-0382 已把 morph 距离口径改成「球面距离（不含地形高度）」，CPU/GPU 同口径。

## 3. 候选方案（按现象）

### 问题 1（天体消失）：修复层级切换间隙
- A1：给 disc↔proxy 切换补跨带淡化（沿用 CrossBandFade），确保任何一帧至少一层在画。
- A2：proxy 建件失败降级时**不立刻收掉旧层**，等新层就位。
- 需先实测定位消失发生在哪个层级边界。

### 问题 2（遮挡）：让天体真正遮挡星点
- B1：天体（sphere proxy / disc）材质 `setDepthWrite(true)`——但会破坏透明混合自遮挡、且
  alpha=0 像素也写深度（SkyLayerDrawStyle 注释已论证不可行），需评估。
- B2：确保天体实体在渲染排序上排在星点之后（更近）：把 sphere proxy / disc 的摆位距离钳到
  < 星点层半径（0.995×skyRadiusM），恢复「天体必然最后画」的不变式。
- B3：把星点/深空层在天体后方做深度裁剪（但天球层都是 depthWrite=false，难）。
- 需实测确认根因后再选；B2 最贴合现有「比值保证」的设计思路。

### 问题 3（地块交接）：两路
- C1（时间换空间）：调整 ApproachCorridor 减速曲线，接近天体更早、更缓降速（用户明确原则）。
- C2（内存换算力）：TILED 瓦片流预加载 + 缓存（更早装配、常驻全球壳、逐环换级兜底——BUG-0350/0359 已做）。
- C3（推动 CDLOD v3 验收）：在真机开 CDLOD rig 实测交接是否消失；若消失则走设计变更报告切产品路径。

## 4. 结论与验证方式

- 三个现象中，问题 1/2 属天球渲染层（与地形管线无关），问题 3 属地形管线（当前 TILED）。
- 验证顺序：先在模拟器复现三个现象并截图（`shot.py`），再决定每个现象的根因与方案。
- 问题 2 已接近锁定根因（F2），优先在模拟器用 `land <高>` 摆到接近天体处，A/B 对比
  「天体表面是否透出星辰」；再查 sphere proxy / disc 的实际渲染距离 vs 星点层半径。
