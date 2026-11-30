# 修改报告：地表添加快照式贴地软影子（人偶 + 飞船）

- 日期：2026-11-29
- 触发：用户「为了真实感还应该要增加物体地面影子，包括地形暗部/影子，以及飞船和玩家模型影子，不需要光追影子，简单阴影即可」
- 影响面：设计（地表世界新增一层"贴地影子"）· 代码（`surface/`、`surface/adapter/`、`debug/command/`、`content/SurfaceStage.kt`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 地表只有地形自阴影（烘焙地平线图）与随身光池，**没有物体投影** | 新增一层**贴地软影子**：人偶与飞船各一块椭圆盘，随太阳方向偏移 / 拉伸 / 淡出 | 用户 2026-11-29；地形着色器不吃场景阴影贴图（KB 06 §4） |
| 2 | 设计新增 | 无 | 影子几何一律由纯函数 `GroundShadow.blobOf` 给（偏移 `h/tan(elev)`、长轴 `1/sin(elev)`、浓度 `opacityRamp`） | 模拟口径自洽（P1），影子方向与太阳圆盘同源（`lastSunStage`） |
| 3 | 代码 | 无 | 新增 `surface/GroundShadow.kt`（纯函数）、`surface/adapter/GroundShadowDisc.kt`（ECS 适配） | 解耦规则：领域层不 import SDK |
| 4 | 代码 | 无 | `SurfaceWorldRig` 每帧 `tickShadows()`；`applySky` 写 `lastSunStage`；`placeShip` 写 `lastShipXZ` / `lastShipCenterHeightM` | 与太阳圆盘 / 平行光同源 |
| 5 | 调试 | 无 | `surface world shadow [on\|off\|strength <f>\|status]` | 取证 A/B 的唯一切换入口 |

## 2. 每条变更的展开

### 2.1 为什么不用平台的阴影贴图 / `GroundShadowComponent`

- **地形不吃场景光**：T3 地形走自写 `ShaderGraphMaterial`（`terrainChunk.glsl`），`UnlitMaterial` 语义 ——
  平台的 `DirectionalLightComponent(castsShadowEnabled = true)` 与 `StageEnvironmentLightingComponent`
  都投不到它的片元上（实测 A/B：环境光指数 `0 → 8`，地形区恒 `212.07`）。
  所以"地形上出现物体的影子"只能由我们画一层贴地几何。
- **`GroundShadowComponent` 形状不对**：官方组件固定"影子在物体正下方"，不随太阳方位变；
  而需求是"随太阳动的影子"。用它会在低太阳时出现"影子在脚下、光从侧面来"的错位。

### 2.2 影子怎么算（可断言的口径）

设 `elev` = 太阳方向的 Stage 上分量（`sin`，`0.035…1`），物体**中心**离地 `h`：

| 量 | 公式 | 常量 / 上限 |
| --- | --- | --- |
| 中心水平偏移 | `min(40 m, h / tan(elev))` | `MAX_OFFSET_M = 40`（低太阳时停在 40 m，不跑出地形流式边界） |
| 长轴拉伸 | `clamp(1 / sin(elev), 1, 3.2)` | `MAX_STRETCH = 3.2`（再长就"看不见远处"） |
| 中心不透明度 | `0.62 × smoothstep(0.035, 0.34, elev)` | 地形直射/环境分为 `0.70 / 0.30`，全挡时 `0.70 / (0.30+0.70) ≈ 0.70`，取 0.62 留余量 |
| 偏移方向 | 水平面内**背太阳**（`−normalize(sunStageXZ)`） | 太阳在天顶时退化取 `+X`（偏移仅几厘米） |

太阳 `elev < 0.035`（≈2°）直接**不画**：此时地形本身已进暮光，黑影会读成"地上有一摊脏东西"。

### 2.3 影子盘怎么画（渲染口径）

- 椭圆环带网格：**6 环 × 24 段 + 中心 = 145 顶点**，`UnlitMaterial(BlendingMode.TRANSPARENT)`，
  `setDepthWrite(false)` / `setDepthTest(true)` / `setCullingMode(NONE)` / `setApplyToneMapping(false)`。
- 顶点色 `RGB = 0`、`alpha = opacity × edgeFade(半径份额)` —— 屏幕结果 `地形 × (1 − α)`，
  纯压暗、不盖纹理。`edgeFade` 从 `0.55` 半径起 smoothstep 到 0（对应半影 0.3–1 m）。
- 顶点 Y 逐点取 `groundSampler.stageGroundYAt`，抬高 `GROUND_OFFSET_M = 0.03 m`；
  采样失败退回中心地面高度（宁可平一点，也不要整块消失）。
- **顶点只在形状变到看得出来时重建**：中心移动 > 0.25 m / 尺寸变化 > 2% / 朝向 > 1° / 浓度 > 0.02。
- 隐藏不是 `isVisible` 来回切（KB 06 §5：反复切后不再恢复绘制），而是把根实体挪到 `y = −60 m`。

### 2.4 两块影子的输入

| 影子 | 中心 | 中心高度 | 半尺寸 |
| --- | --- | --- | --- |
| 人偶 | `lastLocomotion.avatarGround` | `0.85 m`（胸口） | `0.32 m`（半身宽）× `0.62`（厚/宽比） |
| 飞船 | `lastShipXZ`（`placeShip` 写入） | `(originHeightM − groundY) + MODEL_HEIGHT_M × DISPLAY_SCALE × 0.5` | `ShipLandingGear.hullHalfLengthM/hullHalfWidthM(DISPLAY_SCALE)` |

### 2.5 调试口

`surface world shadow on|off|strength <0..2>|status`（`DebugCommand.SetGroundShadow`）。
浓度 > 1 只用于判读"影子压在哪些像素"，产品值恒 `1`。
`surface world` 状态行追加 `shadowLine()`：开关 / 浓度 / 两块是否在画 / 太阳上分量。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/surface-world.md`](../design/surface-world.md) | 追加 §11「贴地软影子」：口径表、渲染约束、取证入口、未覆盖项 |
| [`docs/changes/README.md`](README.md) | 追加本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `com.spacetraveler.surface.GroundShadowTest`（10 例） | 全绿：天顶偏移 ≈0、45° 偏移 = `−h`、低太阳淡出、拉伸封顶、退化输入返回 `null` | 纯函数锁（`simulator` 无关） |
| 场景装配（模拟器） | `scene objects` 里出现 `AvatarGroundShadowDisc` / `AvatarGroundShadow`；`surface world` 读到 `人偶=在画 飞船=在画 太阳上分量=0.71`；`surface world shadow strength 2` 回执浓度生效 | `模拟器已验证`（装配层） |
| 像素 A/B（`shadow off` ↔ `on` 同机位） | **未取到可用差异**：本轮多次出现"拍完一张之后调试通道报『基础连接已经关闭』"，第二次 `shadow on` 落在断开的连接上，两张图实际是同一状态（逐像素差 `0`），不能据此判"影子没画"。**根因未定位**（可能是 `shot.py --hide-panels` 的收面板指令、也可能是应用/Stage 被反复切换后退出；同轮出现过 2 次应用进程消失） | `未验证` |

## 5. 没覆盖的

- **数值标定没做**：`MAX_OPACITY = 0.62` 是从地形着色器 `0.30/0.70` 直射环境比推出来的，
  没有在模拟器上量"影子中心压暗了多少级"（需要的 A/B 被上面的通道问题挡住）。
- **船体贴脸**：出舱玩家固定在船体下方约 6.25 m，默认视角下"船在地上的影子"大半在视野外，
  取证需要俯视 + 侧移（`pico-cli capture camera move` + `avatar travel` 组合），本轮未走通。
- **地形的"暗部"**：本轮**没有新增**地形自阴影 —— 已有的烘焙地平线图（`BakedHorizonShadowSource`）继续负责，
  见 [`docs/design/surface-world.md`](../design/surface-world.md) 与 `terrainChunk.glsl`。
- 真机 `未验证`（XR2 上多两块 145 顶点透明盘的代价预计可忽略，但没量）。

## 6. 未决问题

- 影子盘的 `TRANSPARENT` 混合在模拟器上是否严格按 `src×α + dst×(1−α)` 走（KB C90 记录过窗面输出的 sRGB 偏差，
  但那是着色器图通道，与 `UnlitMaterial` 顶点色不是同一条路）——要有可信 A/B 才能定。
- 要不要给地形也加"贴地物件的接触阴影"（船体与地面交界的一条实心暗带）——现在的椭圆盘在船腹与地面之间没有过渡。

---

## 7. 第二轮（同日）：椭圆盘 → 骨架子集剪影

- 触发：用户「影子不能是一层降低亮度的滤镜吗？滤镜做成有范围的，近似贴近角色/物体的轮廓？
  或者由你去调研相关技术，借鉴开源项目」
- 影响面：设计（§11.2 的形状口径整段替换）· 代码（`surface/GroundShadow.kt` 重写、
  `surface/adapter/GroundShadowDisc.kt` 重写、`SurfaceWorldRig.tickShadows()`、调试通道）

### 7.1 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 形状是**椭圆**（长轴 `1/sin` 拉伸，`halfLength/halfWidth` 两个标量） | 形状是**骨架投影的胶囊并集**：每根骨头（3D 圆柱）按自身高度沿背太阳方向平移后变成 2D 胶囊，取并集 | 椭圆只能画"一坨"；船体的机身/翼展、人偶的躯干/两腿在椭圆里全糊成一团 |
| 2 | 设计修正 | 低太阳的拉长靠 `clamp(1/s, 1, 3.2)` 拟合 | 拉长**由几何自身给出**：`shift = min(40, (h + y)/tan(elev))`，不同高度的骨架点偏移不同 | 拟合系数在太阳换角度时会失真；几何投影天然连续 |
| 3 | 设计新增 | 无 | 骨架预置 `GroundShadow.avatarBones()`（躯干+头+两腿）/ `shipBones(halfLength, halfWidth, halfHeight)`（机身+翼展+尾部） | 尺寸全部来自 `ShipLandingGear` 的派生函数，不另写一套船体数字 |
| 4 | 设计修正 | 网格是极坐标环带（145 顶点，只能表达星形轮廓） | 网格是**矩形采样网格**（人偶 20×20=400，飞船 26×26=676），覆盖度逐格采样 `coverageAt` | 极坐标表达不了"翼与翼之间""两腿之间"的缺口 |
| 5 | 调试新增 | 无 | `surface world shadow tint probe\|normal`：顶点 RGB 换成品红 | 把"几何没被光栅化"与"黑色压在深色地面上看不出来"分开（本轮就是靠它定位的） |
| 6 | 实现修正 | 包围盒参数写成 `(-r,-r,-r)` | 盒心 `Vector3.ZERO` | `BoundingBox` 是「中心 + 半尺寸」，见 BUG-0164 |
| 7 | 实现修正 | `setDepthTest(true)` | `setDepthTest(false)` | 开深度测试时船影被地形按深度咬掉（同机位 A/B 见 §7.3） |

### 7.2 调研结论（外部实现怎么做的）

| 参考 | 做法 | 与本项目的关系 |
| --- | --- | --- |
| [Unity-Planar-Shadows](https://github.com/frostbone25/Unity-Planar-Shadows) | 顶点着色器把 caster 网格沿光线投到**平面**，片元只输出一个半透明色 | 形状最准、最便宜，但只支持平面；本项目地形是起伏高度场，改成"逐顶点贴地"才可用（未采纳，留作 B 方案） |
| [Godot PR #84804](https://github.com/godotengine/godot/pull/84804)（MIT，算法源自 Inigo Quilez 的 MIT shadertoy） | 解析式 blob：球 / 胶囊并集，无贴图读取，面向移动端 + lightmap | 本轮采用的**形状模型**（胶囊并集、随高度缩淡）；它是片元着色器方案，本项目地形着色器改一次要过 bundle，所以搬到 CPU 侧用顶点色实现 |
| [Godot-Dynamic-Shadows](https://github.com/dinazaber/Godot-Dynamic-Shadows-For-Static-Lightmaps) | blob = 贴图 decal；真剪影 = 正交阴影投影 + 改接收方着色器 | "贴图 decal" 可作为 C 方案（离线烘轮廓当蒙版）；"改接收方着色器"风险最高，不采纳 |
| [splashedit-ng #203](https://github.com/psxsplash/splashedit-ng/issues/203) | 贴地四边形、subtractive 混合、随高度缩放淡出 | 与本项目的"透明黑压暗"同一思路，佐证混合口径 |

许可：Godot 与 Inigo Quilez 的胶囊距离场算法为 MIT；本轮只借用**数学口径**（点到线段距离 + smoothstep），
没有拷贝任何源码。Unity-Planar-Shadows 的仓库许可**未核实**，因此只作为技术参考列出，不移植代码。

### 7.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `GroundShadowTest`（10 例，重写） | 全绿：45° 偏移 = `−h`、低太阳长度 > 3×、翼尖覆盖 > 0.5 而翼外 2.6 m 为 0、人偶投影出 4 条胶囊且两腿分列两侧、浓度斜坡单调 | 纯函数锁 |
| 探针色 A/B（模拟器） | `tint probe` 后画面出现**十字形**两块（机身 + 翼展的并集）与脚下小块 ⇒ 几何被光栅化、轮廓是骨架形状 | `模拟器已验证` |
| 同机位像素 A/B（`shadow off` ↔ `on`，`avatar lamp off` 去掉加法光池干扰） | 差≥2 的像素 **1 390 323（30.51%）**，其中 **99.9% 变暗**，最大暗化 −90/255，包围盒 `y=414..2063`（两块都在画面内） | `模拟器已验证` |
| 深度测试对照（同机位、只改 `setDepthTest`） | 开：只有脚下小人影，船影整片消失，包围盒只到 `y=1617..2063`；关：两块都在 | `模拟器已验证` |

### 7.4 没覆盖的

- **船体剪影精度**：现在是 3 根胶囊组成的近似轮廓（机身 / 翼展 / 尾部），不是真网格投影。
  真剪影要离线烘多朝向轮廓多边形（B 方案），本轮没做。
- **人偶影子未做动作跟随**：骨架是静态站姿，跑步时影子不变形。
- `MAX_OPACITY = 0.62` 仍未做数值标定（中心压暗多少级没有逐点量）。
- 真机 `未验证`。

### 7.5 未决问题

- 关掉深度测试的代价（山脊挡在影子前面时影子会画到山脊上）是否需要用"每次采样地面高度 - 视线方向
  求交"来补，未定。
- 船影的 26×26 网格在低太阳 40 m 长轴上格距 1.5 m，翼尖会糊边；要不要按影子长度自适应加顶点，未定。
