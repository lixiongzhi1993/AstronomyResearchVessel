# BUG-0149：窗外地球圆面永远画同一半球 —— 12° 换到球面代理时大洲"挪了位置"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-20 |
| 最后更新 | 2026-11-20 |
| 状态 | **已修复**（模拟器已验证 / 真机未验证）—— 三条根因 A / B / C 全部落地，见 §4 |
| 复现次数 | 1 |
| 影响模块 | `universe`（T0 圆面 impostor · T1 球面代理）· `skin`（`EarthDiscBake`）· `math`（`SkyToBodyFrame`）· `tablet`（太阳相位） |
| 回归锁 | `SkyToBodyFrameTest`（6 例）· `SphereProxyEarthSkinTest`（4 例，含「天球系方向经映射后落在撒哈拉」） |
| 相关文档 | [ADR-0023](../architecture/ADR-0023-planet-skin-single-source.md) §4.3 · [修改报告 2026-11-20](../changes/2026-11-20-real-earth-skin.md) |

## 1. 现象（关键词优先，写用户原话）

> **负责人原话**（本轮需求的原始措辞）：「外部看到的不一样……外太空视角看到的地貌，在飞船逐渐靠近到降落的过程中需要逐帧根据距离变化精细化」。

| 关键词 | 说明 |
| --- | --- |
| `地球槽` `BodyDiscSkin.EARTH` `填错半球` `大洲挪位置` | 圆面贴图 |
| `EarthDiscBake` `surfaceLinearAt` `subObserverDirection` | 根因 A 所在 |
| `tangentBasis` `phaseBasis` `滚转` | 根因 B 所在 |
| `天球系` `天体固定系` `localDirectionOf` `170°W` `太平洋中部` | 根因 C 所在 |
| `12°` `T0_T1_BOUNDARY_DEG` `跨带` `换一颗星球` | 换层那一刻 |
| `地球圆面永远非洲` | 观感描述 |

**可观察的行为**：

- 角径 < 12°（T0 圆面）：地球恒为**以非洲 / 欧洲为中心**的那半球，无论飞船绕到地球哪一侧。
- 角径 ≥ 12°（T1 球面代理）：底色来自 `EarthSkin`，按真实天体固定系方向逐顶点取色。
- 12° 前后两层同帧共存（`CrossBandFade` 0.45 s 溶解），观感是**大洲在溶解过程中换位置**。

**不成立的行为**（用来排除误解）：

- 不是「T1 没读到真实皮肤」：`PORTHOLE-SPACE: 球面代理建网格 天体=地球 真实皮肤=true` 全档都打出来。
- 不是「T0 没烘上贴图」：圆面内色相分布与 `albedo_4096.png` 的定点色一致。
- 不是相位 / 明暗问题：同一帧 `sun phase 90` 下明暗正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），`DEBUG_EARTH_REAL_SKIN = true` |
| 前置 | `panel hide` / `hud hide` / `tablet hide`；`nav aim window`；`sun phase 90` |
| 步骤 | 1. `land 20000000 2 23 10` 2. 观察 `圆面图集: … 地球中心=` 3. 换落点重做一遍 |
| 触发概率 | 必现（由代码结构决定，与机位无关） |

## 3. 根因（三条，各自独立成立）

**一句话**：圆面（T0）与球面代理（T1）拿到的方向都是**天球系**的，而 `EarthSkin` 只认**天体固定系**；
两层还各自用了不同的切向基。三处任意一处错，都会让「窗外这颗球」和「落点经纬度」对不上。

- **根因 A（半球固定）**：`BodyImpostorTexture.fillEarthDiscSlot` → `EarthDiscBake.surfaceLinearAt(east, north, skin)`
  **没有观察者入参**，圆面坐标 `(east, north)` 直接映射成 `DoubleVec3(east, north, √(1−q²))`，
  于是同一个纹素永远对应天体固定系 `+Z`（非洲）。建一次图集 = 定终身。
- **根因 B（滚转错）**：`BodyImpostorMesh.createBodyImpostorMeshModel` 的四边形切平面基是
  `tangentBasis(direction)`（相对**视线**的基准），而球面代理用 `SphereProxy.phaseBasis(subObserverDirection)`。
  两个基准的「上」不同 ⇒ 即便半球凑巧对，大洲也是绕视线转着的。
- **根因 C（经度 180° 错）**：`SystemSkyFromCruise` 把天体局部系映到天球系用
  `localToStage(localDir, starForward, basis)`；到站船头 `(0,0,-1)` 时这个映射是 **`(x, y, z) → (−x, y, −z)`**，
  即**经度反号**。而 T0 的 `-earth.direction`、T1 的 `viewDirectionInSkyFrame(dir)` 都直接把天球系方向喂给
  `EarthSkin`，等于把「对跖点」当成了正对点。

**C 的实测证据**（2026-11-20，修 C 之前）：

```
surface where   → 纬度=+23.0000° 经度=10.0000°（撒哈拉）
圆面图集: … 地球中心=(-0.16, 0.39, -0.91)
```

`(−0.16, 0.39, −0.91)` 反解回经纬度是 **23°N / 170°W（太平洋中部）** —— 正好是撒哈拉的对跖点。
所以「永远非洲」这个观感，在到站船头 `(0,0,-1)` 的情形下其实是「永远**对跖于**落点的那半球」。

**为什么以前没发现**：只有一颗天体有真实皮肤；E4 之前 T0 是纯径向渐变，没有「大洲」可比；
日志也不打「这一帧圆面中心是哪一点」。

## 4. 修复

### 4.1 唯一的坐标系换算（`math/SkyToBodyFrame.kt`，新增）

天球系 ↔ 天体固定系 的**单点真相**，右手正交基：

- `forward = 到站船头方向（天体在 Stage 的方向）`，退化时用 `(0,0,-1)`；
- `right = cross(北极, forward)`（与极点重合时退到 `cross(+X, forward)`）；
- `up = cross(forward, right)`；
- `toBody(sky)` / `toSky(body)` / `basisToBody(skyBasis: PhaseBasis)`。

`SystemSkyFromCruise.localDirectionOf / localBasisOf` 改为委托它 —— 原来那套 `localToStage` 的映射
从此只有一份实现，浮点分支与退化处理也只在一处。

### 4.2 根因 A + B：圆面按观察者重烘、并与代理共用切向基

- `EarthDiscBake` 的 `earthView` 由 `DoubleVec3` 改为 **`PhaseBasis`**：`east / north` 决定贴图朝向，
  不再由函数内重新推导（推导一次就多一个漂移点）。
- `EarthDiscRefresher` 状态也换成 `PhaseBasis`（`appliedView / pendingView / request / noteApplied`），
  判据仍用 `outward` 夹角 10°（`EarthDiscRefreshPolicy`，纯函数）。
- `BodyImpostorMesh` 改用 `phaseBasisOf(...)`，与 `SphereProxy` 同一个基 ⇒ 四边形与球的「上」一致。

### 4.3 根因 C：所有皮肤采样先换系

| 路径 | 改动 |
| --- | --- |
| T0 圆面 | `PortholeSpace.requestEarthDiscRefresh`：`phaseBasisOf(−direction)` 之后经 `basisToBody` 再交给调度器 |
| T1 球面代理 | `SphereProxy.build / vertexColorAt` 新增 `skinFrame: SkyToBodyFrame?`；**方向 / 太阳 / 视线三者一起**换系后再采样，点积逐位不变 |
| 圆面缓存键 | 追加 `#body<量化船头方向>`：船头变了贴图朝向就得重烘 |
| T3/T2 太阳 | `PortholeEditorHost.surfaceSunDirectionOf` 把 `sunDirectionStage`（天球）换成天体固定系（修 BUG-0138 §9 留下的口径） |
| 太阳相位覆写 | `landingSunZenithBody`（天体固定系）先用 `toSky` 换回天球系再交给 `SurfaceSunPhase` |

**修复后成立的不变式**（可断言形式）：

1. 圆面中心：`EarthDiscBake` 收到的 `view.outward` 就是该落点的**天体固定系**单位方向 ——
   实测三个落点的烘图中心与该方向逐位相等（§5）。
2. 圆面「上」 == 球面代理「上」 == `phaseBasisOf(outward).north`。
3. 任意天球方向 `s` 与 `frame.toBody(s)` 采出的顶点色**逐位相等**（`SphereProxyEarthSkinTest` 断言 1e-6）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `SkyToBodyFrameTest` | 到站船头 `(0,0,-1)` 的映射是 `(−x, y, −z)`；`toSky(toBody(v)) == v`；所有船头方向（含与极点重合、零向量退化）都给出右手正交基；`basisToBody` 三轴逐一变换且保正交 | JVM 已验证 |
| JVM `SphereProxyEarthSkinTest` | 撒哈拉偏暖、太平洋偏蓝、真实皮肤 ≠ 程序化色板；「天球系方向经映射后落在撒哈拉」逐位相等，不加映射则采到蓝洋面（对跖点） | JVM 已验证 |
| `:app:testDebugUnitTest` | 全绿 | JVM 已验证 |
| 模拟器 `land 20000000 2 23 10` | `圆面图集 … 地球中心=(0.16, 0.39, 0.91)` / `地球圆面重烘生效 中心=(0.16, 0.39, 0.91) 累计=2`；`surface where` 读 23°N / 10°E —— **逐位相等** | `模拟器已验证` |
| 模拟器 `land 20000000 2 -35 170` | `地球中心=(0.14, -0.57, -0.81)`，即 35°S / 170°E | `模拟器已验证` |
| 模拟器 `land 20000000 2 40 -100` | `地球中心=(-0.75, 0.64, -0.13)`，即 40°N / 100°W | `模拟器已验证` |
| 模拟器 `sun phase 90` | `球面代理建网格 … 太阳方向=(-0.160, 0.391, -0.907)`：正在被照亮的一侧与烘图中心同源 | `模拟器已验证` |
| 模拟器 `landing start`（撒哈拉 5 m，`sun phase 90`） | `T3-DIAG … 锚向=(0.160, 0.391, 0.907) 太阳·地法线=1.00`：T3 的锚点方向**逐位等于** T0 烘图中心，且正午读数 = sin 90°。这条把 T0 → T1 → T3 串成同一条链（"一脉相承"的验收点） | `模拟器已验证` |
| 截图 A/B（太平洋 0°/200° vs 北美 40°N/100°W，同高度同机位） | 两帧逐像素平均差 **28.32**、差 > 8 的像素占 **52.0%** —— 画面内容随落点变化，"永远同一半球"的症状消失 | `模拟器已验证` |

**未验证的部分**：

- 真机未测（换系是纯数学，风险低，但档位只到模拟器）。
- 12° 跨带溶解那一帧的**逐帧**观感没有录像（按不变式 2 推断已一致）。
- 「人眼能认出是哪个大洲」这一档判据**没有取到**：模拟器帧里舱内墙面占了大部分像素，
  逐个落点裁剪后仍难以稳定框住圆面（本轮试过 3 组裁剪坐标与 2 次亮度网格定位）。
  所以本记录的验收证据是**数值链**（烘图中心 / 锚向 / 太阳点积），不是"看得出是非洲"。
- 重烘一次仍要约 300 ms（填充 + 上传在后台线程），**主线程只做一次换绑**；这一档的卡顿没有做帧时间测量。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.math.SkyToBodyFrameTest" --tests "com.spacetraveler.surface.SphereProxyEarthSkinTest"
```

模拟器人工 / 日志判据：

1. `land 20000000 2 23 10` → `地球中心` 必须 ≈ `(0.16, 0.39, 0.91)`；
   `land 20000000 2 40 -100` → ≈ `(-0.75, 0.64, -0.13)`。两个值相同 = 回归。
2. `圆面图集 … 地球中心=` 与 `surface where` 的经纬度必须能互相反解（≤ 1° 舍入）。
3. `球面代理建网格 … 真实皮肤=true`：掉成 `false` 说明 `EarthSkinSuitability` 或资产加载被改坏。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「同源」必须是「同一次求值」**：两份代码都读 `EarthSkin` 不等于同源 ——
   入参里少一个「观察者」，就是两颗星球。判断同源要盯**入参**，不是盯数据来源。
2. **单位向量不等于同一个坐标系**：`SkyBody.direction`、`EarthSkin` 的采样方向、`PhaseBasis` 的轴
   全都是「单位向量」，类型上毫无区别 —— 少一次换系就是 180° 经度。
   所以换算必须收敛到一个具名类型（`SkyToBodyFrame`），并且**在领域层之外**（`math`）实现。
3. **缓存粒度决定观感**：贴图为了省一次 `TextureResource.create` 而「建一次定终身」，
   代价就是它无法随观察者变化。缓存键里没有的量，画面上就一定不会跟着变。
4. **跨带验证要跨带比**：只拍单档截图永远看不出这类问题，必须拍「边界两侧同机位」。
5. **只在屏幕上对的坐标不算对**：这次是靠日志里那个 `地球中心` 三元组抓到的 ——
   画面「看起来还是一颗蓝绿球」，肉眼分不出撒哈拉与太平洋中部。**打点读数比截图便宜**。

**如果只能留一句**：一份皮肤不等于一次求值 —— 少一个入参，就少一个自由度；
而两个都叫「单位向量」的东西，未必在同一个坐标系里。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-20 | 模拟器 | `planet 8 2` → `planet 40 2` | —（首次） | — |
| 2（同一现象的不同表现，已随本次修复一并消失） | 2026-11-20 | 模拟器 | `land 50000000 2 23 10` | 根因 C 当时未被发现，A 的修法「按观察者重烘」只解决了「不随观察者变化」，没有解决「观察者方向本身在错误的坐标系里」 | 本次把 `SkyToBodyFrame` 提成 `math` 的唯一真相，并把 T0 / T1 / 太阳相位三条路径全部接上 |

## 9. 成本与边界（方案 A 的实测代价，保留备查）

| 方案 | 做法 | 代价 |
| --- | --- | --- |
| **A 按观察者重烘**（已实施） | 观察方向偏 > 10° 时后台重烘地球槽 | 填充 ≈ 150 ms + 上传 ≈ 158 ms，**全在后台线程**；主线程只有一次 `setBaseColorTexture` 换绑 |
| B 地球不用圆面 | T0 段也用球面代理 | 顶点色 4.3° 一档，12° 圆面上大洲会成块（丢轮廓，T0 存在的理由） |
| C 只修滚转 | 只统一切向基 | 半球仍然错（已否决，但作为根因 B 的一部分被吸收进 A） |

**剩余风险**：`TextureResource` 没有原地更新入口（`javap` 已核实，只有 `create(Bitmap)`），
所以每次重烘都要新建一张贴图并 `close` 旧的 —— 这是 BUG-0064 / 0112 / 0115 的高发区，
换绑失败必须自己 `close`（`EarthDiscRefresher.finish` 已做）。
