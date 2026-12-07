# 天文望远镜：实施方案（自包含版 · 方案轮，未实施）

- 日期：2026-11-30（本轮重写：把"只有作者看得懂"的摘要补成"零上下文也能开工"的施工图）
- **2026-12-02 同步**：资产升级到 **v4**（两个球关节 + 一份带关节整机），新增 **§2.6 拼装与摆放**、
  **§5.9 屏幕/连杆的手动调节模型**（握持屏幕 → 连杆跟随 → 球面约束 → 绕腕球心转角）。
  资产文件名、关节名、尺寸全部以本文为准；旧 v2 / v3 结论已作废。
- **2026-12-02 进度**：门控 **P0 / P1 已通过**；**S1**（纯函数领域层，`telescope/` 7 文件 + 44 条单测）
  与 **S2**（追加式扩容 + 配方版本，7 条单测）**已落地**。下面 §7 各阶段的表格已按实际状态标注 ✅。
  门控与阶段验收记录都在 `docs/changes/2026-12-02-telescope-*.md`。
- 性质：**实施方案**。本轮**不写产品代码、不接资产、不改设计之外的代码**。
- 自包含声明：**本文不需要读者读过任何历史对话**。所有前置事实（资产在哪、多长、哪个面朝前、
  现有代码哪个文件能干什么、每个公式怎么算、每个数从哪来）都写在本文里。
  "为什么这么设计"的长推导在
  [`2026-11-30-telescope-feasibility-research.md`](2026-11-30-telescope-feasibility-research.md)（下称**研究稿**），
  本文引用章节号，并在关键处把结论直接抄成可执行的一句话，**读到结论不必翻研究稿**。
- 前置状态：项目里**没有** `telescope` 包、**没有**球冠舷窗几何、**没有**第二个 `RenderTierPump` 实例，
  望远镜六份 GLB（v4）**没有任何 Kotlin 加载**。本轮结束时依然如此。

---

## 0. 五分钟读懂

### 0.1 一句话需求

> 舱内墙边立一架天文望远镜，正前方墙上开一扇**外凸球面玻璃舷窗**；望远镜透过它看外面，
> 并在目镜处给出一个**可逐级放大的合成画面**（最多 3000×），玩家能在画面里锁定星系 / 行星系 / 天体，
> 锁定的目标直接成为飞船的跃迁目标。

### 0.2 玩家的一分钟流程（目标态）

1. 进舱，看到墙边一架望远镜（三脚架 + 立柱 + U 形叉架 + 白镜筒，立柱旁一块小控制屏，屏幕通过一根
   **朝目镜一侧偏 45° 的连杆**挂在控制盒侧面），正前方墙上有一扇 **鼓出来的圆形玻璃**，
   玻璃边缘与望远镜转轴之间严格满足"球面半径 = 转轴到窗缘距离"。
2. **想调屏幕就握住屏幕**：屏幕由两根串联的球关节托着（连杆根部球 + 屏幕腕球），
   连杆长度固定 ⇒ 屏幕只能在"以根部球心为圆心、连杆长 0.290 m 为半径"的**球面**上移动；
   屏幕自身的姿态只能绕**腕球心**转。松手后停在原处，**不自动回位、不自动对准、不跟着方位轴转**。
3. 走到目镜前（头显眼高 1.36–1.73 m 都能对上，整机与舷窗按身高**同比例**装配）。
4. 转头 / 推手柄 → 画面里的天区跟着转。**镜筒要么不动（0.5° 死区内），要么平滑追上**，
   绝不出现"画面在扫、筒子在抖"。
5. 逐级放大：30° → 10° → 3° → 1° → 0.3° → 0.1° →（空放大段，连续）→ 0.01°。
   - 到 1° 档：能看到星系内部 **64 个**行星系光点，能逐个点选；
   - 到 0.1° 档：像素分辨率 0.703″/px，已经贴住 0.19 m 口径的衍射极限（Airy 半径 0.728″）；
   - 再往下到 0.01°：**镜筒不转、星点不再增加**，点光源按 Airy 斑变大变糊（半径 10.4 px）。
6. 画面中央有准星；准星对上的结构可按"锁定"→ 该结构成为 `FlightSession` 的跃迁目标，
   星图上高亮同一个 id。
7. 层级深处（星系内 → 行星系内）**受"开启虚拟天体"开关约束**：开关关掉就走不进去，
   望远镜会明确显示"此处没有可解析的结构"，而不是凭空生成。

### 0.3 现在能做 / 不能做（先记住这三条，省掉一轮返工）

| 结论 | 依据 | 档位 |
| --- | --- | --- |
| 平台**没有** `CameraComponent`，但**有** `SceneCaptureComponent`（离屏相机 + 渲染贴图，可设视场）⇒ 放大可以走**真捕获** | P0 探针；KB `06-api-surface.md` §7.7 | 模拟器已验证（2026-12-02） |
| 捕获的默认值就是要用的那套（`INCLUDE_RENDER_LIST_ONLY` / `ENTITY_TRANSFORM` / `LOOP` / 0.33 s），所以产品侧**不需要反射**；代价是刷新只有 ≈3 Hz，且相机前向是实体 **+Z** | 同上 | 模拟器已验证（2026-12-02） |
| 本节后面仍保留"合成采样"的描述作为**退路**：真机若发现 3 Hz 不可接受，或渲染列表接不进分级管线的代理实体，就退回合成 | 本文 §5.3 末段 | 约定 |

### 0.4 文档地图

| 你想知道 | 读哪里 |
| --- | --- |
| 望远镜长什么样、文件在哪、多长、哪个面朝前 | **本文 §2**（唯一权威的接线速查） |
| 五份拆件怎么拼成一架能转的望远镜 | **本文 §2.6**（父子表 + 六步 + 自检） |
| 玩家怎么调屏幕、连杆怎么跟着动、限位怎么算 | **本文 §5.9**（握屏反解的三行公式） |
| 现有代码里哪个文件管舷窗 / 星空 / 跃迁 / 分级渲染 | **本文 §3、§4**（带文件路径与行号） |
| 公式与数表（窗半径、球冠、倍率、像素角、死区位移） | **本文 §5**（可直接抄进代码） |
| 一帧之内谁调谁 | **本文 §6** |
| 先做什么、后做什么、每步怎么验收 | **本文 §7** |
| 还没拍板的参数 | **本文 §11** |
| 长推导、PoC 清单细节、备选载体对比 | 研究稿 §2–§14 |
| 房间物件通用缩放（与本望远镜解耦） | [`2026-11-30-room-prop-scaling-research.md`](2026-11-30-room-prop-scaling-research.md) |

---

## 1. 术语表（读到不认识的词就查这里）

### 1.1 望远镜这条线新造的词

| 词 | 代码名（建议） | 一句话定义 |
| --- | --- | --- |
| **逻辑视向** | `TelescopePointing.logicalAxis` / 符号 `θ` | 玩家"想看的那个方向"。它驱动**画面**（合成视野采样），与镜筒实体**解耦** |
| **物理视向** | `TelescopePointing.physicalAxis` / 符号 `φ` | 镜筒网格实际指向。它驱动 `TransformComponent` 的俯仰角，受机械死区与限速约束 |
| **指向差** | `deltaDegrees` / 符号 `Δ` | `Δ = 角距(θ, φ)`，单位度。死区判据就是 `Δ < 0.5°` |
| **死区** | `MECHANICAL_DEADBAND_DEG = 0.5` | `Δ` 小于它时镜筒**完全不动**。目的：窄视场下不让手抖把 3.2 kg 的筒子抖成筛子 |
| **屏幕握持** | `TelescopeScreenGrab` | 玩家握住屏幕的那一段交互：抓取瞬间记下"手 → 腕球心"的刚体偏移，之后每帧由手的位姿反解屏幕的目标位姿。**不自动对准、不自动回位** |
| **连杆视向** | `armDirection` / `u` | 根部球心指向腕球心的单位向量，模长恒为 `ARM_LENGTH_M = 0.290 m`。静止方向 `u0 = (cos45°, 0, sin45°)` |
| **连杆约束球面** | `armConstraintSphere` | 以根部球心为球心、连杆长为半径的球面；屏幕（腕球心）只能落在它上面。玩家口语里的"弧面"就是它 |
| **腕关节角** | `qW` | 屏幕相对连杆的旋转，轴心 = 腕球心。屏幕姿态**只**由它决定（`qA` 只负责把球心带到位置） |
| **屏幕静止姿态** | `R0` | 资产常量：`RotY(+168°) · RotX(+23°)`。整机里挂在 `Screen` 网格节点上；拆件路线要自己乘在屏幕实体上 |
| **虚拟相机前移** | `virtualDistanceM` / 符号 `d_v` | 放大的本体语义：把"望远镜的虚拟相机"沿视线**前移** `d_v = (d + 0.147)/M`（`M = 1` 时相机在目镜处）。画面 = 求值"`d_v` 处、视场 `F` 的锥里有什么" |
| **视场档** | `fieldDegrees` / 符号 `F` | 当前画面的全角视场（度）。档位阶梯见 §5.4 |
| **空放大** | `emptyMagnification` | `F < 0.1°` 的区间：物理上不再有新信息（已到衍射极限），继续放大只是把 Airy 斑画大 |
| **可达层级** | `TelescopeReach` | 望远镜在当前宇宙状态下"能解析到哪一层"。**只由 `childrenOf` 与 `isDockingTerminal` 决定**，不自己判定 |
| **安装组合** | `TelescopeMountScale` / 符号 `s` | 整机 + 舷窗 + 窗心高度**共用一个缩放因子**的原子装配。`s` 一变，四样一起变 |
| **入瞳** | `entrancePupil` | 物镜（口径 0.190 m）。决定"窗要开多大"的是**它**，不是玩家的眼睛 |
| **球冠** | `sphericalCap` | 舷窗玻璃的形状：以**望远镜转轴**为球心、半径 `R` 的球面被墙面切下的一块 |
| **矢高** | `sagitta` / `sag` | 球冠顶点比窗缘凸出多少，`sag = R − d`。`d` = 转轴到墙面的垂直距离 |
| **像面 rig** | `TelescopeImageRig` | 挂在目镜前的一小块"假屏幕"：星点网格 + 准星 + 读数都在它上面。它**不是**相机 |
| **载体 A / B** | 目镜盘 / 支架控制屏 | A = 目镜处的圆盘（主视图）；B = 支架上那块 0.186×0.112 m 的屏（只做读数） |
| **配方版本** | `PROCEDURAL_RECIPE_VERSION` | 程序化宇宙的"算法版本号"。改了常数 / 哈希输入 / 公式才 +1；**不存 seed**，只存这个版本号 |

### 1.2 项目里已有、但极易叫错的词（口径以 [`docs/glossary.md`](../glossary.md) 为准）

| 不要写 | 应该写 | 为什么 |
| --- | --- | --- |
| 天空盒 | **天球** | 平台没有天空盒，星空是按方向采样的 |
| 主窗 / 舷窗 = 船头 | 船头只由**锚点模型**姿态决定 | 舷窗是房间里的窗，不是飞船的驾驶舱视角 |
| 裸说"锚点" | **锚点模型**（"锚点"单独出现一律指空间锚点） | 两个东西同名 |
| 行星系巡航 | **行星系超巡** | 档位名固定 |
| 干扰圈 | **逃逸圈** | 术语表 §15 |
| 导航球 | **中央球** | 术语表 §16 |
| 恒星系统（指行星系时） | **行星系**（UI 文案可写"恒星系"） | `WarpTargetKind.PLANETARY_SYSTEM.label = "恒星系"`，但代码与文档用"行星系" |
| L1 / L2 / L3（指跃迁级别） | **行星系跃迁 / 星系跃迁 / 星系团跃迁** | 裸编号与天球层 L0–L2 冲突 |

---

## 2. 资产：望远镜 v4（**五份拆件 + 一份带关节整机，接线照这一节写**）

### 2.1 文件位置（工程内路径）

| 件 | 工程内路径 | 大小 | 三角面 | 材质 / 贴图 | 包围盒（X × Y × Z，米） |
| --- | --- | --- | --- | --- | --- |
| **整机（推荐）**：`Base` + `Screen` + `YawJoint`(⊃`Fork` + `PitchJoint`⊃`Tube`) + `ScreenArmJoint`(⊃`Arm` + `ScreenWristJoint`⊃`Screen`) | `app/src/main/assets/telescope/telescope_rigged_v5.glb` | 606,852 B | 3,570 | 5 材质 / 各 1×1024² | 0.846 × 1.602 × 1.391 |
| 底座（三脚架 / 撑杆 / 立柱 / 法兰 / 控制盒 / 连杆承窝圈 / 垫板）——**不动** | `app/src/main/assets/telescope/telescope_base_v4.glb` | 247,044 B | 916 | 1 材质 / 1×1024² | 0.846 × 1.215 × 0.744 |
| 叉架（方位转台 / 叉座 / 两根叉臂 / 轴承座 / 横撑）——**随方位轴转** | `app/src/main/assets/telescope/telescope_fork_v4.glb` | 217,396 B | 432 | 1 材质 / 1×1024² | 0.370 × 0.305 × 0.160 |
| 镜筒（遮光罩 + 筒身 + 尾部 + 天顶镜 + 竖直目镜）——**俯仰** | `app/src/main/assets/telescope/telescope_tube_v4.glb` | 300,740 B | 1,776 | 1 材质 / 1×1024² | 0.274 × 0.246 × 1.391 |
| 连杆（根部球 + 30×22 梁 + 腕球）——**绕根部球心摆** | `app/src/main/assets/telescope/telescope_arm_v4.glb` | 205,172 B | 252 | 1 材质 / 1×1024² | 0.236 × 0.045 × 0.236 |
| 控制屏（屏体 + 60 mm 短杆 + 球头座）——**绕腕球心翻** | `app/src/main/assets/telescope/telescope_screen_v4.glb` | 210,488 B | 242 | 1 材质 / 1024² 底色 + 1024² 自发光 | 0.235 × 0.200 × 0.044（含 60 mm 短杆） |

sha256 前 16 位（用于确认工程里就是本文描述的这批文件）：
整机 `6a83d2e42bbeec40`；底座 `686e2cbdd9656fb3`、叉架 `c5a2081d95808bf8`、镜筒 `9c9ed3b00e3b9b7c`、
连杆 `87d5719ec7a1afb8`、屏幕 `a2f7f55679a4c975`。

**两种用法任选其一**：① 只加载 `telescope_rigged_v5.glb`，按节点名写四个关节（**推荐**，拼装已经做好）；
② 加载五份拆件，按 §2.6 的拼装表自己搭父子关系。两条路线**不要同时加载**。

配套文档（**先读这两个再接线**）：

- `app/src/main/assets/telescope/SOURCE.md` —— 造型依据、机械形态、关节与屏幕约定、行程怎么量出来的。
- `app/src/main/assets/ASSETS.md` §"天文望远镜：拆件不是"五个资产"，是一套" —— 尺寸 / 原点 / 拼装表速查。
- `docs/plans/2026-11-30-pending-model-deployment.md` §6 —— 导入约定（scale = 1.0）与"部署前必查"。
- 来源 / 许可：**第 1 档「自建 / 程序化」**，脚本 `tools/asset/build_telescope.py`，0 额度、0 许可、零外部素材。
  变更报告 [`docs/changes/2026-12-02-telescope-screen-arm-ball-joints.md`](../changes/2026-12-02-telescope-screen-arm-ball-joints.md)（v4 资产）
  · [`docs/changes/2026-12-02-telescope-screen-grip-interaction.md`](../changes/2026-12-02-telescope-screen-grip-interaction.md)（手动调节模型）。

> **务必注意**：v1（Tripo 生成的整机 / 两件拆分）、**v2**（三份、连接杆穿屏、没有方位轴）与
> **v3**（方位 + 俯仰都对，但连杆焊死在底座上）**都已作废**。v2 文件已从仓库删除；v3 只在
> `tools/asset/out/telescope/` 备查。**不要往 `assets/` 拷，也不要再引用。**

### 2.2 坐标与关节（**这十几行是接线时的唯一依据**）

| 项 | 值 | 说明 |
| --- | --- | --- |
| 导入缩放 | **每一份都 × 1.0** | 按**真实米**建，不是"原始单位 + scale"。混用会出现 4 m 高的望远镜 |
| 世界朝向 | 镜筒前端 **−Z**，**+Y 向上**，+X 向右 | 与项目 Stage 坐标一致（原点在脚下，Y 向上，−Z 正前） |
| 底座原点 | **底面中心**（`y = 0`，对称面 `x = 0`） | 挂到房间时只写 `position`，不要补底面偏移 |
| 方位（yaw）关节 | `YawJoint`，**本地 / 世界 +Y**，原点 `(0.000, 1.215, 0.000)` | 立柱顶面中心。带「方位转台 + 叉座 + 叉臂 + 轴承 + 镜筒」；**连杆、屏幕与三脚架不动** |
| 俯仰（pitch）关节 | `PitchJoint`，**本地 +X**，世界原点 `(0.000, 1.455, 0.000)` | `YawJoint` 的子节点（相对 `(0, 0.240, 0)`）；正角 = 抬头（前端 −Z 抬起） |
| 镜筒原点 | **俯仰轴心**（已烘进原点） | 挂上去写 `position = (0,0,0)`，**不要**再加 `(0,1.455,0)` |
| 叉架原点 | **方位轴**（已烘进原点） | 拆件路线里它在装配根下是 `(0, 1.215, 0)` |
| 连杆根部球关节 | `ScreenArmJoint`，**任意轴**，原点 `(0.0925, 1.105, 0.015)` | 控制盒 +X 面外 Ø50 承窝里的 Ø40 球头。静止旋转 = **单位阵**；转它 = 连杆 + 腕关节 + 屏幕整体绕球心摆 |
| 连杆长度 | **0.290 m（常量）** | 实测球心距 `\|(0.2051, 0.0140, 0.2051)\| = 0.2904 m`；几何上不可伸缩 |
| 腕部球关节 | `ScreenWristJoint`，**任意轴**，世界原点 `(0.2976, 1.119, 0.2201)` | `ScreenArmJoint` 下 `(0.2051, 0.0140, 0.2051)`；Ø22 球头。静止旋转 = **单位阵**；转它 = 只有屏幕翻 |
| 屏幕静止姿态 | `R0 = RotY(+168°) · RotX(+23°)`，法线 `(−0.191, +0.391, +0.900)` | **整机里挂在 `Screen` 网格节点上**（不是关节）；拆件路线要自己写在屏幕实体上。屏的可见朝向 = `qA · qW · R0` |
| 屏幕挂点 | 屏底面中心 `(0.3024, 1.174, 0.1971)` | 腕球心沿屏幕 +Y 抬 `SCREEN_STALK_M = 0.060 m` |
| 俯仰可用区间 | **−50° … +70°**（−0.873 … +1.222 rad） | 逐 10° 射线奇偶判据；+80° 尾部撞立柱、−60° 前端撞叉架基座。**判据已把屏幕算进障碍物；接线必须夹紧** |
| 连杆锥形半角 | 实测上界 **35°**（最坏方位朝控制盒），出厂夹紧 **20°** | 逐 5° × 12 方位；对称半角按最坏方位取值 |
| 屏幕旋转半角 | 实测上界 **55°**，出厂夹紧 **30°**（任意轴） | 组合行程「连杆 20° × 屏幕 30°」在 12 方位 × 26 个姿态下最大埋点 2 个（阈值 ≤4，PASS） |
| 方位可用区间 | **几何上无限制**（转一圈 0 干涉，余量 42 mm） | 绕到 180° 时屏幕会落在观测者与目镜之间，产品侧大概率要加软限位 |
| 整机高度 | **1.602 m**（到目镜眼杯顶） | 眼杯顶 = 关节 1.455 + 目镜高出轴 0.147 |
| 镜筒前伸 | 关节到遮光罩前端 **0.700 m** | 窗距公式里的 `d` 由它推 |
| 口径 | 遮光罩外径 **0.190 m**（半径 `ρ = 0.095 m`），筒身 0.164，尾部 0.140 | 三段递降 |
| 目镜朝向（镜筒本地） | **+Y，严格垂直于筒轴** | 90° 天顶镜构造，观测者低头看；**不要**改成"沿筒轴" |
| 屏面尺寸 | **0.186 × 0.112 m** 单面四边形 | 贴图格 `TILE_SCREEN`（图集第 5 格），自发光同格；待机画面是深蓝底 + 细网格 + 中心十字 |
| 骨骼 | **没有**骨骼 / `skins` / `animations`；关节是 **glTF 节点层级** | 刻意为之：机械刚性关节用 `TransformComponent` 转，不用骨骼（[ADR-0014](../architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3；KB `06-api-surface.md` §7.5：运行时写关节变换不出画）。`*_rigged_*` 只表示"带关节节点层级" |

### 2.3 接线骨架（可直接抄，含单位注释）

**路线 A：整机 + 四个关节（推荐）**

```kotlin
// 房间容器（Stage 坐标，米）：位置由"摆放点"决定，朝向 = 望远镜正面所对的墙面法线
val assembly = Entity().apply { setName("TelescopeAssembly") }
roomContent.addEntity(assembly)
// 安装组合（§5.2）：s ∈ [0.79, 1.02]，整机 + 舷窗 + 窗心高**共用**这一个值
assembly.setLocalScale(s)

// 整机：GLB 内已有节点层级（含屏幕的静止姿态 R0），不需要拆实体。
// 注意：装配体本身**只承载房间摆放朝向**，方位角不要写在这里（写了三脚架会跟着转）
val model = Entity.loadSuspend("asset://telescope/telescope_rigged_v5.glb").getOrThrow()
assembly.addEntity(model)

// 按名字取四个关节：写它们的本地变换一定生效（同 AvatarRigEntity.findBoneEntity 的遍历方式）
val yawJoint = model.findChildByName("YawJoint")            // (0, 1.215, 0)，轴 +Y
val pitchJoint = model.findChildByName("PitchJoint")        // YawJoint 下 (0, 0.240, 0)，轴 +X
val armJoint = model.findChildByName("ScreenArmJoint")      // (0.0925, 1.105, 0.015)，任意轴
val wristJoint = model.findChildByName("ScreenWristJoint")  // ScreenArmJoint 下 (0.2051, 0.0140, 0.2051)，任意轴

yawJoint?.setLocalRotation(Quat.fromAxisAngle(Vector3(0f, 1f, 0f), yawRad))
pitchJoint?.setLocalRotation(Quat.fromAxisAngle(Vector3(1f, 0f, 0f), pitchRad))
// pitchRad 必须夹在 [−0.873f, +1.222f]（−50° … +70°）

// 屏幕：qA 把腕球心带到目标位置，qW 让屏幕绕腕球心转（§5.9）
armJoint?.setLocalRotation(qA)      // 相对静止方向 u0 的旋转，锥角 ≤ 20°
wristJoint?.setLocalRotation(qW)    // 相对连杆的旋转，角度 ≤ 30°；R0 由 Screen 网格节点带着
```

**路线 B：五份拆件 + 自己拼（父子关系照 §2.6）**

```kotlin
// 装配根（底座）：原点 = 底面中心；屏幕的 R0 必须自己写（整机里它在 Screen 节点上）
baseEntity.setLocalPosition(Vector3(0f, 0f, 0f))

// 叉架：原点 = 方位轴 ⇒ 摆到 (0, 1.215, 0)，写方位角
forkEntity.setLocalPosition(Vector3(0f, 1.215f, 0f))
forkEntity.setLocalRotation(Quat.fromAxisAngle(Vector3(0f, 1f, 0f), yawRad))
// 镜筒必须是 forkEntity 的子节点 ⇒ 方位转动自动带上镜筒

// 镜筒：原点 = 俯仰轴心（已烘），所以在叉架下写 position = 0，只写俯仰
tubeEntity.setLocalPosition(Vector3(0f, 0f, 0f))
tubeEntity.setLocalRotation(Quat.fromAxisAngle(Vector3(1f, 0f, 0f), pitchRad))
// pitchRad 必须夹在 [-0.873f, 1.222f]

// 连杆：挂装配根（等价挂 Base），原点 = 根部球心
armEntity.setLocalPosition(Vector3(0.0925f, 1.105f, 0.015f))
armEntity.setLocalRotation(qA)

// 屏幕：必须是 armEntity 的子节点，原点 = 腕球心 ⇒ 旋转 = 绕腕球心翻
screenEntity.setLocalPosition(Vector3(0.2051f, 0.014f, 0.2051f))
screenEntity.setLocalRotation(qW * R0)   // R0 = RotY(+168°) · RotX(+23°)，别漏
```

**GLB 加载方式**（项目既有写法，`avatar/adapter/AvatarRigEntity.kt:396`）：

```kotlin
// `asset://` 根 = app/src/main/assets/；六份都不带骨骼，loadSuspend 后直接拿 ModelComponent
val model = Entity.loadSuspend("asset://telescope/telescope_rigged_v5.glb").getOrThrow()
```

### 2.4 怎么离线看、怎么重建（不接线也能核对造型）

```powershell
# 模型查看器（服务已在跑就跳过；默认 http://127.0.0.1:8777）
python tools/model-viewer/serve.py
#   ?path=app/src/main/assets/telescope/telescope_rigged_v5.glb   ← 整机（带四个关节，可直接转）
#   ?path=app/src/main/assets/telescope/telescope_screen_v4.glb   ← 单看屏幕 / 短杆 / 球头座

# 重建六份 + 预览图（约 3 s）
python tools/asset/build_telescope.py --render
# 复量俯仰安全区间（约 15 s）
python tools/asset/build_telescope.py --check-pitch
# 复量两个球关节的可用半角（约 60 s）
python tools/asset/build_telescope.py --check-joints
# 拷进工程并校验解析 / 面数 / 关节名
Copy-Item tools/asset/out/telescope/telescope_*_v4.glb app/src/main/assets/telescope/ -Force
python tools/asset/verify_telescope_assets.py
```

预览图（软光栅，随脚本重出）：`tools/asset/out/telescope/telescope_preview_sheet.png`（侧 / 后 / 俯 / 等轴四联）、
`telescope_preview_head.png`（关节与目镜特写）、`telescope_preview_screen.png`（连杆—屏幕接头特写）。

> **不要并发跑几何扫描**：`--check-pitch` / `--check-joints` 与 `--render` 同时跑会抢同一份输出文件，
> 2026-12-02 踩过一次（写入期间 300 s 超时、管道为空）。串行执行。

### 2.5 这份资产的已知边界

| 边界 | 影响 |
| --- | --- |
| 俯仰只到 −50°…+70° | 不能指天顶；要指天顶得抬关节或改赤道仪形态（本轮不做） |
| 方位几何上能转一圈 | 但绕到 180° 时屏幕会落在观测者与目镜之间，产品侧大概率要加软限位 |
| 连杆锥角只有 ±20°（几何上界 35°） | 屏幕可调范围是"球面上的一顶帽子"，不是整个球面；玩家会觉得行程偏紧 |
| 屏幕转角只有 ±30°（几何上界 55°） | 屏幕翻不到"横过来当平板"的姿态；这是为防屏底边扫到连杆顶面 |
| 镜筒前端悬出三脚架 0.26 m | 重心偏前，观感"随时要低头"；不影响功能 |
| 贴图五份拷贝（内容相同） | 显存吃紧时叉架那份可降到 512²（几乎全是平涂） |
| 目镜高出筒轴 0.147 m | 比真机 2" 天顶镜短；增高要么加总高、要么压低关节 |
| 站位距屏心约 1.2 m | 屏面张角 10° 级；"只能做读数、不能做主视图"的结论不变 |
| **工程里零加载** | 引擎内 PBR / 光照观感 `未验证`；S0/S3 第一次进模拟器就要确认六份是否同尺度、朝向是否正确、四个关节写变换是否出画 |

### 2.6 拼装与摆放（从"六份 GLB"到"一架能转的望远镜"）

**为什么要有这一节**：整机 GLB 是"已经拼好的版本"，但它把拼装结果藏在一个文件里。
拆件路线、以及将来"只换屏幕上贴图 / 只换镜筒"的变体，都必须知道**每个件挂在谁下面、偏多少**。
下表就是拼装的**唯一权威**（与 `tools/asset/build_telescope.py::rigged_scene` 逐行对应）。

| 节点 / 实体 | 父节点 | 局部平移（米） | 静止旋转 | 网格 |
| --- | --- | --- | --- | --- |
| `Base` | 装配根 | `(0, 0, 0)` | 单位阵 | `base` |
| `YawJoint` | 装配根（等价挂 `Base`，因 `Base` 静止） | `(0, 1.215, 0)` | 单位阵；运行时 `RotY(ψ)` | —（空节点） |
| `Fork` | `YawJoint` | `(0, 0, 0)` | 单位阵 | `fork` |
| `PitchJoint` | `YawJoint` | `(0, 0.240, 0)` | 单位阵；运行时 `RotX(φ)` | —（空节点） |
| `Tube` | `PitchJoint` | `(0, 0, 0)` | 单位阵 | `tube` |
| `ScreenArmJoint` | 装配根（等价挂 `Base`） | `(0.0925, 1.105, 0.015)` | 单位阵；运行时 `qA` | —（空节点） |
| `Arm` | `ScreenArmJoint` | `(0, 0, 0)` | 单位阵（45° 方向烘在网格里） | `arm`（原点 = 根部球心） |
| `ScreenWristJoint` | `ScreenArmJoint` | `(0.2051, 0.0140, 0.2051)` | 单位阵；运行时 `qW` | —（空节点） |
| `Screen` | `ScreenWristJoint` | `(0, 0, 0)` | **`R0`**（整机里已带；拆件必须自己写） | `screen`（原点 = 腕球心） |

**六步装法**（每步都能独立核对）：

1. **摆底座**：`Base` 放在墙前地面上，底面贴地（`y = 0`），正面（−Z）朝墙；整机的世界朝向只写在这一层。
2. **装方位轴**：在 `(0, 1.215, 0)` 建 `YawJoint`（空节点），把 `Fork` 作为它的子节点（局部 = 0）。
3. **装俯仰轴**：在 `YawJoint` 下 `(0, 0.240, 0)` 建 `PitchJoint`，`Tube` 作为子节点（局部 = 0）。
   此时"转 `YawJoint` 带动叉架 + 镜筒、转 `PitchJoint` 只动镜筒"已经成立，**不需要代码里补位置**。
4. **装连杆**：在装配根下 `(0.0925, 1.105, 0.015)` 建 `ScreenArmJoint`，`Arm` 作子节点（局部 = 0）。
   **不要挂到 `YawJoint` 下** —— 方位一转连杆根部球就会从控制盒承窝里拔出来。
5. **装腕关节与屏幕**：在 `ScreenArmJoint` 下 `(0.2051, 0.0140, 0.2051)` 建 `ScreenWristJoint`，
   `Screen` 作子节点（局部 = 0），并给 `Screen` 写 `R0 = RotY(+168°) · RotX(+23°)`。
6. **夹紧限位**：`pitch` 夹 `[−50°, +70°]`；`qA` 的旋转角 ≤ 20°；`qW` 的旋转角 ≤ 30°。
   限位**不写进几何**，全部由运行时代码判（见 §5.9）。

**装完自检三条**（离线就能做，不必进引擎）：

- 镜筒前端朝 **−Z**；目镜朝 **+Y**（从上方低头看）。
- 屏面法线 = `(−0.191, +0.391, +0.900)`；屏底面中心在 `(0.3024, 1.174, 0.1971)`。
- 腕球心在 `(0.2976, 1.119, 0.2201)`，与根部球心距离 = `0.2904 m`（转任意关节角都不变）。

**摆放进房间时只做两件事**：`assembly.setLocalPosition(摆放点)`、`assembly.setLocalRotation(墙面法线朝向)`；
`scale = s` 写在装配根一层（§5.2），**五份拆件不要各自缩放**。

---

## 3. 现有代码地图 · 舷窗与房间（本文要改的那一侧）

### 3.1 舷窗的数据模型

| 文件 | 关键声明（行号） | 你要用它做什么 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/window/model/PortholeModel.kt` | `HostPlane(planeId, halfWidthM, halfHeightM)` L30；`PortholeRecord(id, state, shapes, outline, style, host, anchor)` L117；`PortholeState` L94；`FrameThickness` L54；`FrameColor` L68 | 窗的**唯一数据结构**。`HostPlane` 的坐标系**以墙面中心为原点**、`x` 水平向右、`y` 竖直向上、单位米；`host == null` = 脱离墙面 |
| `window/model/PortholeShapeLimits.kt` | `MIN_SHAPE_RADIUS_M = 0.10f`、`MAX_SHAPE_RADIUS_M = 0.60f`（**外接半径**）、`MAX_SHAPES_PER_WINDOW = 6` L44、`enclosingRadiusMOf`、`clampedToSizeRange`（凸包豁免） | 窗半径 `r` 必须 ≤ 0.60 m —— 这是"±30° 指向"能不能成立的**硬天花板**（§5.1 表 A′）。注意它**只夹玩家输入**，`HullShape`（复制真实窗）绕过它 |
| `window/session/PortholeEditSession.kt` | `beginVirtual(firstShape, style, host): Long` L145；`addShape(shape): AddShapeResult` L178；`replaceShape(index, shape): Boolean` L194 | 新建 / 改窗的入口。望远镜的球冠窗**应当走同一条路**（否则尺寸夹取、撤销、锚点重算、融合规则会两套） |
| `window/shape/PortholeSolid.kt` | `Point3(x, y, z)` L15（`z` 沿**外法线**，`+z` 指向房间内侧）；`MeshTriangle3` L34（右手定则，法线指材质外侧） | 现有几何路径是**平面挤出**（`z ∈ [0, depthM]`）。球冠是**新几何路径**，但绕向 / 法线约定必须沿用它 |
| `window/shape/ConvexHull.kt` / `PlaneGeometry.kt` / `Triangulation.kt` / `PolygonUnion.kt` | 纯 2D 几何工具 | 球冠窗的**平面投影**（窗缘圆）可以复用；球面部分要新写 |
| `window/render/PortholeVisual.kt` | `attachPortal(surface)` L344；`PortalComponent(world)` L355；`allowClipping = false`（BUG-0056） | 窗面挂 Portal 的**唯一写法**。球冠窗如果要透出"真实星空"，也走这里；但望远镜的主视图**不走** Portal（§5.3） |
| `window/render/PortholeSurface.kt` / `PortholeScene.kt` / `PlaneFrame.kt` / `FrameMaterialPalette.kt` | 面 / 框 / 材质 | 球冠的窗框（环形带）与玻璃面要各自的材质路径 |

### 3.2 房间、眼位、面板

| 文件 | 关键声明 | 用途 |
| --- | --- | --- |
| `tablet/HmdPoseSource.kt` | `start(): Boolean` L70；`current`；`lastReadUsedFallbackPosition` | 读真实眼高。**首个 1–2 帧返回 `(0,0,0)`**，必须当"还不知道"，不能当眼高 0 |
| `tablet/TabletPlacement.kt` | `DEFAULT_EYE_HEIGHT_M`（项目统一站姿眼高，研究稿引作 1.600 m） | 眼高缺失时的显式默认值 |
| `window/demo/MultiPortholeLayout.kt` | `PLAYER_EYE_HEIGHT_M` | 同上，房间布局用的常量 |
| `starmap/adapter/StarMapPanelRegistration.kt` | `AttachmentPanel(key, IntSize(wDp, hDp), AttachmentPanelComponent.Alignment.CENTER) { … }` L43 | 载体 B（控制屏读数）的挂法。注意 `AttachmentPanel` 是 **dp 的 2D 面板**，不是世界贴图 |
| `tablet/PortholeEditorHost.kt` | 组合根（约 2.1 万行），`registerPanel`、每帧回调、调试指令分发都在这里 | 唯一允许"加一行注册"的地方 |

---

## 4. 现有代码地图 · 宇宙数据与渲染分级（本文要读的那一侧）

### 4.1 目标与层级

| 文件 | 关键声明（行号） | 说明 |
| --- | --- | --- |
| `universe/WarpTarget.kt` | `WarpTargetKind` L27（`PLANETARY_SYSTEM` / `GALAXY` / `GALAXY_CLUSTER` / `STAR` / `BLACK_HOLE` / `NEUTRON_STAR` / `WHITE_DWARF` / `PLANET` / `DWARF_PLANET` / 卫星等）；`WarpTarget(id, name, kind, direction, distanceLightYears, parentId, orbitalRadiusAu, memberCount)` L146 | **目标 = 天球方向 + 标量距离**，不是世界坐标（Float 会在宇宙尺度溢出，ADR-0003 §4）。方向是单位向量，赤经 0h → +X、赤纬 +90° → +Y |
| `universe/ProceduralUniverse.kt` | `GALAXIES_PER_CLUSTER = 6` L42；`SYSTEMS_PER_GALAXY = 5` L45；`CLUSTER_MEMBER_ANGULAR_RADIUS_DEG = 0.8f` L54；`GALAXY_MEMBER_ANGULAR_RADIUS_DEG = 0.06f` L57；`MEMBER_DISTANCE_SPREAD = 0.02` L60；`galaxiesOf(cluster)` L94；`systemsOf(galaxy)` L119；`expand(clusters, virtualBodies = true)` L148；`planetarySystemOf(systemId, seed)` L175 / `(target, seed)` L189；`offsetDirection` L248 | 团 → 星系 → 行星系**全部无条件生成**；"开不开虚拟天体"的**闸在 `expand` 里**，不在生成器里。种子拼法见 §5.7 |
| `universe/PlanetarySystem.kt` | `Planet(name, kind, semiMajorAxisAu, radiusEarth, massEarth, surfaceGravityG, equilibriumTemperatureK, albedo, orbitalPeriodYears)` L100；`PlanetarySystem(id, star, starMassSolar, starRadiusSolar, starTemperatureK, planets, centerKind, moons, companions, virtual)` L289 | 行星系内部数据。`virtual = true` 表示"生成物、无观测数据"，只影响**显示名**（走 `VirtualDesignation`），不影响 id / 种子 / 轨道 |
| `universe/VirtualDesignation.kt` | `of(tier, typeLabel, direction, key)` L165；`checkOf(key)`（Crockford base32 × 5 位，来自 `fnv1a64(key)`）；`star` / `planet` / `system` / `galaxy` / `cluster` 等便捷入口 | 程序化天体的**显示名**：`(虚拟)未知<类型>-<罗马数字>-<坐标>-<校验>`。完全无状态，不看任何计数器 ⇒ 望远镜怎么来回看都同名 |
| `universe/SystemSkyLayout.kt` | `bodiesOf(system, starDirection, observerDistanceAu)` L271；`STAR_HALF_ANGLE_FLOOR_DEG`；`PLANET_HALF_ANGLE_FLOOR_DEG = 0.35f`；`MAX_HALF_ANGLE_DEG = 60f`；`ARRIVAL_HALF_ANGLE_DEG = 30f` | 行星系内"谁在哪、多大"的**唯一摆位函数**（显示约定，不是真实轨道）。望远镜的行星系视图必须复用它，否则"窗外那颗"与"望远镜里那颗"会不是一个方向（同 BUG-0057 形态） |
| `universe/SystemBodyTable.kt` | `bodiesOf(system, starDir, planetCenters, moonEntries)` L44；`find(bodies, label)` L88 | 系内天体 → 可锁定目标（`Label` 是航点 / `systemBodyList()` / 日志的同一份） |

### 4.2 星表

| 文件 | 关键声明 | 说明 |
| --- | --- | --- |
| `universe/StarCatalog.kt` | `CatalogStar(rightAscensionHours, declinationDegrees, magnitude, colorIndex, distanceParsecs?)` L19；`StarCatalog(stars, source)` L76；`DEFAULT_ASSET_PATH = "stars/star_catalog.bin"`；`load(context, assetPath)` L106 | HYG v4.1，CC BY-SA 4.0（`docs/astronomy/SOURCE.md`）。**不做筛选 / 排序**，按赤经排好。读不到返回 `null`（星空应降级，不该让 Stage 起不来） |
| `universe/DeepSkyCatalog.kt` | `DeepSkyObject(name, type, rightAscensionHours, declinationDegrees, magnitude?, majorAxisArcmin, minorAxisArcmin?, positionAngleDegrees?, distanceLightYears?, morphology?, surfaceBrightness?, redshift?)` L132；`DeepSkyCatalog(objects, source)` L161；`DEFAULT_ASSET_PATH = "deepsky/deep_sky_catalog.bin"` | OpenNGC（CC BY-SA 4.0）+ Abell / HEASARC（NASA 公共领域）。`magnitude == null` **不是 0 等**，`distanceLightYears == null` 表示没有可靠距离 |

### 4.3 分级渲染（望远镜要复用、不能另造一套）

| 文件 | 关键声明 | 说明 |
| --- | --- | --- |
| `universe/RenderTiers.kt` | `POINT_BLOB_BOUNDARY_DEG = 0.05`；`BLOB_PLATE_BOUNDARY_DEG = 0.5`；`PLATE_LOW_BOUNDARY_DEG = 2.0`；`LOW_PROXY_BOUNDARY_DEG = 12.0`；`PROXY_SHELL_BOUNDARY_DEG = 60.0`；`SHELL_WORLD_BOUNDARY_DEG = 85.0`；`SURFACE_TIER_MAX_ALTITUDE_M = 40_000`；滞回 `UPSHIFT_RATIO = 1.10` / `DOWNSHIFT_RATIO = 0.90` / `HYSTERESIS_FLOOR_DEG = 0.02` / `UPSHIFT_MIN_DWELL_SECONDS = 0.5` / `DOWNSHIFT_MIN_DWELL_SECONDS = 1.0` | `tier = min(tierFromAngle, typeCeiling, roleCeiling, budgetCeiling)`。**表里是目标态**，与现行代码阈值不完全相等（`docs/design/render-target-tiers-and-leg-pacing.md` §11 第 6 条） |
| `universe/RenderTierPump.kt` | `RenderTierFrameInput(nowSeconds, deltaSeconds, candidates, forward, navTargetId, loadEstimateSeconds, arrivalTier, overBudget, budgetCeiling)` L19；`RenderTierFrameOutput(roles, tiers, primaryId, secondaryCount, ambientCount)` L40；`RenderTierPump(pipeline, budgetLatch, pipelineCeiling = PROXY, buildsPerTier = true)` L109；`mode: AUTO / OFF` L114 | 望远镜要**第二个实例**：`pipelineCeiling = PROXY`（`SHELL` / `WORLD` 一次都不建），`approachRate` / `halfAngleGrowthRate` 恒填 0（望远镜不动，不存在"逼近"） |
| `universe/RenderTargetClassifier.kt` | `RenderCandidate(id, direction, physicalHalfAngleDegrees, displayHalfAngleDegrees, kind, approachRateDegreesPerSecond, halfAngleGrowthRateDegreesPerSecond, altitudeAboveGroundM)` L23 | 纯几何输入，不含实体句柄 ⇒ 望远镜的候选可以在 JVM 里构造、单测 |
| `universe/RenderTiers.kt` 的 `RenderRole` / `RenderBodyKind` | `PRIMARY` / `SALIENT` / `SECONDARY` / `AMBIENT`；`STAR` / `BLACK_HOLE` / `GAS_GIANT` / `ROCKY` / `STRUCTURE` | 望远镜画面里"准星对上的那个" = `PRIMARY`（这是唯一的成本豁免） |

### 4.4 锁定与跃迁

| 文件 | 关键声明 | 说明 |
| --- | --- | --- |
| `warp/WarpTargeting.kt` | `WarpTargeting(targets: List<WarpTarget>)` L89；`childrenOf(parentId)` L115；`targetById(id)` L156；`acquire(heading, location, maxAngleDegrees = ACQUIRE_CONE_HALF_ANGLE_DEGREES)` L177；`acquireKind(heading, location, kind, maxAngleDegrees)` L218；`ACQUIRE_CONE_HALF_ANGLE_DEGREES = 8f` L424；`FALLBACK_CONE_HALF_ANGLE_DEGREES = 60f` | 两级检索：8° 瞄准锥 → 60° 兜底（只给"手动锁定按钮"用）。望远镜的准星锁定**应当复用这套优先级**，不要另写一套"最近的天体" |
| `warp/SystemBodyTargeting.kt` | `ACQUIRE_CONE_HALF_ANGLE_DEGREES = WarpTargeting.…`；`acquire(...)` | 系内天体锁定；与 `FlightSession.systemBodyList()` 同源 |
| `warp/WarpDescent.kt` | `isDockingTerminal(kind, id, childrenOf): Boolean` | "这一层还能不能继续往下进"的**唯一判据**。行星系恒 `true`；团 / 星系看 `childrenOf` 里有没有下一级 |
| `flight/FlightSession.kt` | `lockTarget(target): Boolean` L914（**只在 `IDLE` 相位生效**）；`addWarpTargets(extra): Int` L954；`systemBodyList(): List<WarpTarget>` L899 | 望远镜锁定目标的落点。`lockTarget` 会重置航程、定好落点、清预测；`addWarpTargets` 用于"目标表里还没有这个成员"（星图抽样外） |
| `settings/UniverseDataSettings.kt` | `virtualBodiesEnabled` L53；`setVirtualBodiesEnabled(enabled): Boolean` L62；`PREFERENCES_NAME = "spacetraveler_settings"`；`KEY_VIRTUAL_BODIES = "universe.virtual_bodies"`；`DEFAULT_VIRTUAL_BODIES_ENABLED = true` L100 | **唯一写者**。望远镜只读，不写 |

### 4.5 网格与调试

| 项 | 事实 |
| --- | --- |
| 建网格 | `MeshResource` / `MeshModel`（`universe/VoidGalaxyImpostor.kt:54` 是"单位四边形 + 实体缩放"的最小范式）；`replaceWithMeshModel` 约 **11.5 ms / 1000 顶点**（625→9.29 ms、5,329→66 ms、37,249→433 ms，模拟器实测）；`createWithMeshModel` **0.5–1 s/次** |
| 贴图 | `TextureResource.create` **800–919 ms/张**，且**没有原地更新像素的 API** ⇒ 不能每帧换图 |
| 调试指令 | `debug/command/DebugCommand.kt`（`sealed interface DebugCommand` L31，183+ 个 `data class` / `data object`）、`DebugCommandParser.kt`、`DebugCommandInbox.kt`；分发在 `tablet/PortholeEditorHost.kt` |
| 探针 | 已有 `debug/probe/porthole/PortalShapeProbe.kt`、`PortalWorldShareProbe.kt` 等，可作为 `TelescopeProbe` 的模板 |

---

## 5. 设计核心（每一条都写成可直接实现的公式）

### 5.1 光学与舷窗几何（**入瞳模型**，不是"用眼睛看"）

**先说清一个曾经算错、必须避免的坑**：舷窗窗框**不是视场光栏**。
望远镜的视场由**物镜**（口径 0.190 m，半径 `ρ`）决定，不是由玩家的瞳孔决定。
把窗框当视场光栏会得出"±30° 需要 1.26 m 窗半径"的结论（远超 0.60 m 上限），
从而误判"做不到"。正确的判据是"物镜整体始终落在窗孔内"。

符号：

| 符号 | 含义 | 单位 |
| --- | --- | --- |
| `d` | 望远镜**转轴**到墙面（窗所在平面）的垂直距离 | 米 |
| `θ` | 指向半角（相对墙面法线）；2026-12-02 起设计点 **±46°**（原为 ±25°，见 §11-2 修订） | 度 |
| `ρ` | 物镜半径 = 0.095 m（整机缩放后 `0.095·s`） | 米 |
| `a` | **物镜边缘**相对转轴的最大张角 = `θ + asin(ρ/R)` | 度 |
| `R` | 球冠半径，**球心在望远镜转轴上** | 米 |
| `r` | 窗缘半径 = `d·tan a` | 米 |
| `sag` | 矢高 = `R − d` | 米 |

隐式方程（`R` 在两边出现，数值解 5–8 次迭代即收敛）：

```
a = θ + asin(ρ / R),   R = d / cos a
r = d · tan a
sag = R − d = d · (1/cos a − 1)
恒等式：R = √(d² + r²)   ← 这就是需求原句"球面半径 = 转轴到窗缘距离"的字面表达
```

**表 A′：窗半径 `r`（米），`ρ = 0.095`，硬上限 0.60**（本轮脚本复算，`.tmp/dev_plan_numbers.py`）

| `d` | θ=20° | θ=25° | θ=30° | θ=33° | `θ_max`（`r` 撞 0.60 时） |
| --- | --- | --- | --- | --- | --- |
| 0.581 | 0.313 | 0.376 | **0.445** | 0.491 | 39.4° |
| 0.642 | 0.335 | 0.404 | **0.480** | 0.530 | 36.9° |
| 0.700 | 0.356 | 0.431 | 0.514 | 0.568 | 34.7° |
| 0.730 | 0.367 | 0.445 | 0.531 | 0.587 | 33.6° |
| 0.745 | 0.372 | 0.452 | 0.540 | 0.597 | 33.1° |
| 0.800 | 0.392 | 0.478 | 0.572 | 0.633 | 31.4° |
| 0.900 | 0.429 | 0.524 | 0.629 | 0.698 | 28.7° |

**表 B：球冠参数（θ=30°）**

| `d` | `a` | `R` | `r` | `sag` | `√(d²+r²)` |
| --- | --- | --- | --- | --- | --- |
| 0.581 | 37.46° | 0.732 | 0.445 | 0.151 | 0.732 |
| 0.642 | 36.80° | 0.802 | 0.480 | 0.160 | 0.802 |
| 0.730 | 36.04° | 0.903 | 0.531 | 0.173 | 0.903 |
| 0.745 | 35.93° | 0.920 | 0.540 | 0.175 | 0.920 |
| 0.900 | 34.96° | 1.098 | 0.629 | 0.198 | 1.098 |

**三条判据（写进单测）**：

1. `R` 恒等于 `hypot(d, r)`，误差 < 1e-9（需求原句在每个 `s` 上都字面成立，不需要近似）。
2. `r ≤ 0.60` ⇒ 给定 `d` 时 `θ` 有硬上限（表 A′ 最后一列）。`θ = 30°` 在 **`d > 0.849 m`** 时
   `r` 会顶到 0.60（余量归零）；`s = 1.0` 的参考几何 `d = 0.73` 时 `r = 0.531`，余量 **6.9 cm**。
   所以 ±30° 成立，但**身高越大余量越小**（`d` 随 `s` 增长）—— 这是建议设计点取 ±25° 的原因。
3. `r − d·tan θ` 是"窗框到光锥落点的余量"，全程 8.6–11.2 cm（§5.2 表 C）⇒
   "看不到舷窗边"有实打实的裕量，不是刚好擦边。

### 5.2 人因：整机与舷窗**同一个**缩放因子

事实基础（**不要把 2.84 m 当设计前提**）：

| 量 | 值 | 来源 | 档位 |
| --- | --- | --- | --- |
| 项目统一站姿眼高 | **1.600 m** | `tablet/TabletPlacement.DEFAULT_EYE_HEIGHT_M`、`window/demo/MultiPortholeLayout.PLAYER_EYE_HEIGHT_M` | 设计常量 |
| v4 眼杯顶（`s = 1`） | **1.602 m** | `tools/asset/build_telescope.py`（关节 1.455 + 目镜高出轴 0.147） | 资产事实 |
| 模拟器站立眼高读数 | 2.84 m（离地 2.45 m） | KB **C51** | 模拟器已验证（**但这是视点平移造成的现象**） |
| 模拟器默认眼高 | 1.65 m | KB **C34** | 模拟器已验证 |
| 实机眼高 | ≈ 0.937 × 身高（项目人物 1.45–1.85 m ⇒ 1.36–1.73 m） | 用户 2026-11-30 说明 | 待真机核实 |

剩下的**唯一**真约束：竖直目镜要求眼睛比眼杯顶高 10–15 cm，否则看到的是目镜边沿而不是孔。
所以整机必须可缩，且**舷窗必须跟着缩**（玻璃固定会让"球心在转轴上"失效）：

```
EYECUP_TOP_AT_UNIT = 1.602            // 资产事实（米，v4）
EYE_CLEARANCE      = 0.100            // 眼睛比眼杯顶高 0.10 m
s  = (eyeHeight − EYE_CLEARANCE) / EYECUP_TOP_AT_UNIT   夹在 [0.79, 1.02]
d  = 0.700 · s + 0.03                 // 0.700·s = 镜筒前伸；0.03 = 净空（米，不缩放）
ρ  = 0.095 · s
窗心高度 = 关节高度 = 1.455 · s       （相对地面）
窗半径 r、球冠 R、矢高 sag 由 §5.1 用缩放后的 d、ρ 重算
```

> 表 C / D / E 里的 `s` 是按分母 **1.600** 反解的（v4 资产实测眼杯顶 **1.602 m**）：
> 差 0.1% ⇒ `s` 差 ≤ 0.001、各长度差 < 0.3 mm，表值不重算；接线时以公式为准。

**表 C：按身高装配（θ = 30°）**

| 身高 | 眼高 | `s` | 眼杯顶 | 转轴 / 窗心高 | `d` | `ρ` | `a` | `r` | `R` | `sag` | 窗缘余量 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1.45 | 1.359 | 0.787 | 1.259 | 1.145 | 0.581 | 0.0748 | 36.0° | **0.422** | 0.718 | 0.137 | 0.086 |
| 1.55 | 1.452 | 0.845 | 1.352 | 1.230 | 0.622 | 0.0803 | 36.0° | 0.452 | 0.768 | 0.147 | 0.093 |
| 1.60 | 1.499 | 0.874 | 1.399 | 1.272 | 0.642 | 0.0831 | 36.0° | 0.467 | 0.794 | 0.152 | 0.096 |
| 1.70 | 1.593 | 0.933 | 1.493 | 1.358 | 0.683 | 0.0886 | 36.0° | 0.497 | 0.845 | 0.162 | 0.102 |
| 1.85 | 1.733 | 1.021 | 1.633 | 1.484 | 0.744 | 0.0969 | 36.0° | **0.541** | 0.920 | 0.176 | 0.112 |

**三条硬要求**：

1. 表中 `s` 是**夹取前**的解析值；实际生效值夹在 `[0.79, 1.02]`，两端各差 ≤ 0.003，
   `r` 差 ≤ 1 mm（不影响任何判据）。`±30°` 对 1.36–1.73 m 眼高**全部成立**，
   窗半径 0.42–0.54 m 全程低于 0.60 m。
2. **`scale` 一变，窗记录必须原子重算**（窗心 `y`、`r`、`R`、`sag` 一起改）。不许出现
   "望远镜缩了、窗没缩"的中间态 —— 转轴降了而窗不降，看水平方向会打在窗下的墙上。
3. 眼高缺失 / 首帧为 `(0,0,0)` 时走**显式默认 1.600 m**，并把 `s` 记进日志；
   不许把 0 当眼高（会把整机缩成 0）。

### 5.3 放大的本体：**虚拟相机沿视线前移**（不是"换一套内容画"）

> **P0 结果（2026-12-02）**：这条语义现在可以**真的用一台相机**实现 —— `SceneCaptureComponent`
> 的视场参数实测生效（同一白块在 60° / 20° 画面里占 4.1% / ≈51%），捕获实体放在"沿视线前移 `d_v`"
> 的位置、`setPerspectiveCameraParameters(F, …)` 就是本节要的求值器。合成采样（`TelescopeSkySampler`）
> 保留为退路：真机若 3 Hz 更新不可接受，或分级管线里的代理实体接不进渲染列表，就退回纯函数采样。
> 细节与坑见 KB [`06-api-surface.md` §7.7](../knowledge-base/pico-emulator/06-api-surface.md)。

平台事实（§0.3）：没有 `CameraComponent`，但有 `SceneCaptureComponent`。合成 / 捕获**必须**有
单一、连续、可复算的语义，否则会退化成"按档换内容表"（`when (fieldDegrees) { 1° -> … }`），
那是伪造观感。

**定义**：望远镜的虚拟相机在 `M = 1` 时位于**目镜处**（用户 2026-12-02 口径「画面缩小有最小值
（即不放大，虚拟相机位于望远镜目镜处）」）；放大到视场 `F` 时，相机沿逻辑视向 `v` 前移，使
**同一张全角 30° 的画面**恰好铺满 `F`：

```
M     = 30 / F                         // 放大倍数（无量纲）
d_v   = (d + 0.147) / M                // 前移距离（米，从目镜处起算）
```

`0.147 m` 是目镜眼杯顶相对俯仰轴的后退量（资产事实，`TelescopeObservation.EYEPIECE_SETBACK_M`）。
旧式 `d / M` 相当于把相机放在**俯仰轴**上，`M = 1` 时已经站在窗边，与"目镜处"差 0.147 m。

于是"画面里有什么"只有一件事要算：**在 `d_v` 处、以 `v` 为轴、半角 `F/2` 的锥里有什么**。

三种情形（这是求值器的全部分支，**第三种就是用户说的"相机附近没有天体时，看到的自然还是星空"**）：

| 情形 | 条件 | 画面内容 |
| --- | --- | --- |
| ① 轴上有一颗天体，且相机还没进去 | `R_body < d_v < d` | 天体模型按**放大后的视半角** `θ′ = asin(R_body / d_v)` 渲染，其余是背景星点。等价于 `θ′ ≈ M · asin(R_body / d)`（小角精确） |
| ② 相机穿进天体 | `d_v ≤ R_body` ⇔ `F ≤ θ_real`（`θ_real` = 该天体在转轴处的真实半角） | 逻辑上"已经到达 / 进入"该天体：相机视距**夹到** `d_v = R_body`，天体表面（低精度球面 / 贴片）铺满画面。**不许**继续往前穿（那会变成负距离） |
| ③ 锥里没有天体 | `d_min > d_v` | 深空星点背景：星表星 + 程序化补点（按该方向的天区密度场） |

**"角径放大"与"相机前移"是同一个东西**（证明只需一行）：
`asin(R/d_v) = asin(R·M/d)`，而 `M = 30/F` ⇒ 画面上的视半角恒等于"物理半角 × 倍率"。
所以实现时**只要实现前移求值**，不要另写一套"把角径乘 M"的分支（两套必然漂移）。

**捕获相机前移的是"代理空间"，不是真实千米数**（P0 之后的接线口径）：
分级渲染里天体画在**压缩过的代理距离** `D_proxy` 上（近带几米到几十米，远带贴片）。
捕获相机不能按物理 `d_v = d/M` 走（那是光年量级），而要按**同一比例**在代理空间走：
`d_v_proxy = D_proxy / M`，`M = 30 / F`。这样"画面里的角径放大 M 倍"与"相机前移"仍然等价，
只是换了坐标系。**禁止**把物理 `d_v` 直接写进 `TransformComponent`（会跑到代理几何外面，
画面变成"背景星点 + 什么都没有"，与"锥里没有天体"不可区分）。

**像面怎么摆**（载体 A 的尺寸依据，v5 资产口径）：目镜在 v5 里是**挖通的孔**（内径
`r = 0.018 m`，孔深 60 mm），像面圆盘半径就取 `0.018 m`、盘面沉在眼杯顶下 **4 mm**
（`TelescopeImageRig.DISK_RADIUS_M` / `PLANE_OFFSET_M`）。因此像面的视张角**随眼睛靠近而变大**
（贴到眼杯口时接近铺满视野），不是固定 0.20 m 观看距离下的常数视角。

> **2026-12-02 第三轮（深度与锚点）**：盘深 `30 mm → 4 mm`。孔深 106 mm、内径 36 mm 时，
> 30 mm 处的接收角只有 `atan(18/30) ≈ 31°`，而站立观察的视轴与孔轴差 60–70° ⇒ 孔里恒黑。
> 4 mm 处接收角 `≈ 77°`，盘边仍收在孔壁内。同一轮修掉**目镜锚点的 Z 少写 `0.652 m`**
> （像面 / 准星 / 接近距离一起偏到镜筒中段上方 3.5 cm 的空中），
> 以及"显隐写到无 `ModelComponent` 的根实体上"（静默空操作 ⇒ `telescope image off` 关不掉）。
> 见 [BUG-0245](../bugs/BUG-0245-eyepiece-image-not-visible.md)。

盘面像素预算 **512²**（这是所有"每像素多少角秒"的基准）。

**显隐口径**（`TelescopeEyepieceView`）：眼睛到眼杯顶的距离 `≤ 0.75 m` 全不透明，
`≥ 1.20 m` 全透明，中间线性淡入（防抖，不用硬开关）。距离未知（模拟器 / 无眼位）时按可见处理
—— 这是取证优先的降级，不是产品口径。进入 `0.62 m` 内（[`AT_EYEPIECE_M = 0.28 m`] 起
按"贴到目镜上"处理）同时把支架屏缩略图冻结，省一次全画幅绘制。
> **2026-12-02 第二轮**：旧值 `0.22 / 0.35 m` 在模拟器上等于"站在支架屏前就把目镜画面关了"，
> 玩家从支架屏走向目镜的整段路都看不到画面（用户截图："目镜内没有画面"）。改为 `0.38 / 0.62 m`。
> **第四轮**：实测站位到眼杯是 **0.57–0.67 m**，正好落在 `0.38 / 0.62 m` 的淡出带里
> ⇒ 再改 `0.75 / 1.20 m`（站位全显、退到房间另一侧才淡出）。"贴到目镜 = 冻结缩略图"
> 的门槛仍单独定在 `0.28 m`。
>
> **像面可读性**（同轮）：星点四边形最小半边长 `0.06 mm → 0.35 mm`（0.3 m 外不再是亚像素），
> 星等亮度过显示伽马 `γ = 0.45`（5–6.5 等不再塌成纯黑），暗底圆盘从纯黑改深海军蓝
> `(0.02, 0.035, 0.07)`（与镜筒内壁的黑区分开）。依据见
> [`docs/changes/2026-12-02-telescope-panel-fullscreen-and-eyepiece-legibility.md`](../changes/2026-12-02-telescope-panel-fullscreen-and-eyepiece-legibility.md)。


**像面盘上不许出现的东西**：舷窗玻璃、窗框、房间。它是"望远镜里看到的"，不是"房间里的窗"。

### 5.4 视场阶梯：哪几档是光学，哪几档是空放大

> **2026-12-02 口径更新**：倍率改为**连续**（右条刻度对数映射，`M ∈ [1, 3000]`，§5.10.3），
> 下面七个台阶只是读数与调试指令（`telescope zoom in|out` / `field`）用的采样点，
> **不再是"只允许这七档"**。连续倍率下仍成立的两条不变：衍射极限 `0.1°` 与空放大上限 `0.01°`。

```
L0 30°  (1×)      ← 基准档：望远镜的 1× 视野，也是合成求值的零点
L1 10°  (3×)
L2  3°  (10×)
L3  1°  (30×)     ← 星系内 64 个行星系可逐个点选（§5.6.1 的 61.4 px 盘）
L4 0.3° (100×)
L5  0.1° (300×)   ← 衍射极限档：0.703″/px vs Airy 半径 0.728″，几乎 1:1
L6 0.01° (3000×)  ← 倍率上限；0.1° → 0.01° 之间是**连续**的空放大段
                     （0.05° / 0.03° 只是段内的采样点，不是独立档位）
```

**衍射极限**（`λ = 550 nm`，口径 `D = 0.190 m`）：

```
θ_diff = 1.22 · λ / D = 1.22 × 550e-9 / 0.190 rad = 3.532e-6 rad = 0.728″（Airy 第一暗环半径）
```

**表 D：每档的像素角与 Airy 斑半径（512 px 圆盘；0.05° / 0.03° 为空放大段内采样点）**

| `F` | `M` | ″/px | Airy 半径 | `m_lim`（理论极限星等，示意） |
| --- | --- | --- | --- | --- |
| 30° | 1 | 210.94 | 0.00 px | 6.5 |
| 10° | 3 | 70.31 | 0.01 px | 8.9 |
| 3° | 10 | 21.09 | 0.03 px | 11.5 |
| 1° | 30 | 7.03 | 0.10 px | 13.9 |
| 0.3° | 100 | 2.11 | 0.34 px | 16.5 |
| **0.1°** | 300 | **0.703** | **1.03 px** | 18.9 |
| 0.05° | 600 | 0.352 | 2.07 px | 20.4 |
| 0.03° | 1000 | 0.211 | 3.45 px | 21.5 |
| 0.01° | 3000 | 0.070 | **10.35 px** | 23.9 |

`m_lim` 的示意公式（只用于读数，不是精确光度学）：`m_lim = 6.5 + 5·log10(M)`。

**空放大段的三条硬约束**（这是"诚实"的全部含义）：

1. **物理镜筒不转**：`φ` 在 `F < 0.1°` 时不再跟随 `θ`（否则 0.01° 档下筒子会以肉眼可见的速度抽搐）。
2. **不生成新星点**：星表 + 程序化补点的采样**阈值不随 `F` 下降**；`F` 变小只会让已有星点散开。
3. **点源必须变糊**：星点画成半径 `R_px ≈ 0.1035 / F` 的圆盘（0.1° 时 1.0 px，0.01° 时 10.4 px），
   且颜色按同一亮度积分摊薄 ⇒ 越放大越淡越糊。**画更细的星点 = 伪造观感**（`first-principles.mdc` §三）。

### 5.5 两级指向与 0.5° 死区

```
θ   逻辑视向（画面跟它）      —— 玩家输入直接驱动，连续、无死区
φ   物理视向（镜筒网格跟它）  —— 受死区、限速、静默对齐约束
Δ = 角距(θ, φ)               —— 度
```

**状态机**（`HOLD` / `PUSH` / `SETTLE`，三态，无第四态）：

| 状态 | 进入条件 | 每帧行为 | 退出 |
| --- | --- | --- | --- |
| `HOLD` | `Δ < 0.5°` 且无"静默超时" | `φ` **完全不写**（不写 `TransformComponent` = 零成本、零抖动） | `Δ ≥ 0.5°` ⇒ `PUSH`；静默 ≥ 0.5 s 且 `Δ > 0` ⇒ `SETTLE` |
| `PUSH` | `Δ ≥ 0.5°` | `φ` 以 0.2 s 指数缓动逼近 `θ`（`φ += (θ−φ)·(1−exp(−dt/0.2))`） | `Δ < 0.05°` ⇒ `HOLD` |
| `SETTLE` | 无输入 ≥ 0.5 s 且 `Δ > 0` | 同 `PUSH`，但缓动更慢（0.5 s），到位后 `HOLD` | `Δ < 0.05°` ⇒ `HOLD`；有新输入 ⇒ `PUSH` / `HOLD` |

**与空放大段的交互（必须写清，否则 S1 会出现两套矛盾的规则）**：`F < 0.1°` 时
`TelescopePointing` 被**强制冻结**（不写 `φ`，也不推进缓动），`Δ` 照常累积；
退档回 `F ≥ 0.1°` 时若 `Δ ≥ 0.5°` 直接进 `PUSH`。冻结是"不写实体"，不是"状态机变成第四态"。

**为什么 0.5° 在视觉上成立**（表 E，本轮脚本复算）：

| `s` | 力臂（转轴→镜筒前端） | 0.5° 对应前端位移 |
| --- | --- | --- |
| 0.787 | 0.551 m | **4.8 mm** |
| 0.874 | 0.612 m | **5.3 mm** |
| 1.021 | 0.715 m | **6.2 mm** |

窗面上的光斑中心位移同量级（5.1–6.5 mm），只有窗半径（422–542 mm）的 **1.2%** ⇒ 肉眼不可辨。

**两条禁令**：

- 不许"画面动了但筒子永远不动"（那是穿帮）；也不许"筒子每帧跟着抖"（那是抖动）。
- 不许用 `delay()` 制造对齐（`modular-decoupling.mdc` §三）；对齐必须由**每帧连续缓动**完成。

### 5.6 可达层级与「开启虚拟天体」开关

**这是最容易写出两套宇宙的地方**，规则只有一条：

> 望远镜**不许**自己调用 `ProceduralUniverse.galaxiesOf` / `systemsOf`。它们**无条件生成**。
> 开关的闸在 `expand(clusters, virtualBodies = …)` 里；望远镜要知道"这一层能不能进"，
> 只能问**已经建好的目标表**（`WarpTargeting.childrenOf`）或 `WarpDescent.isDockingTerminal`。

| 开关 | 团 → 星系 | 星系 → 行星系 | 行星系内部 |
| --- | --- | --- | --- |
| **ON**（默认，`DEFAULT_VIRTUAL_BODIES_ENABLED = true`） | 可达（6 个） | 可达（5 个，望远镜展开 64 个，§5.6.1） | 可达（`SystemSkyLayout` 摆位） |
| **OFF** | 只有星表里真有成员的团可继续；程序化团停在团 | **不可达**：望远镜显示"此星系没有可解析的成员" | 不可达 |

**判据代码形态**（纯函数，S1 就要能 JVM 测）：

```kotlin
// childrenOf 由调用方注入（组合根传 targeting::childrenOf），领域层不认识星图
fun canDescend(kind: WarpTargetKind, id: String, childrenOf: (String) -> List<WarpTarget>): Boolean =
    !WarpDescent.isDockingTerminal(kind, id, childrenOf)
```

`isDockingTerminal` 的真实语义（`warp/WarpDescent.kt`）：

- `PLANETARY_SYSTEM` → **恒 `true`**（行星系是终点，里面不再"跃迁"，只有系内飞行）；
- `GALAXY` / `GALAXY_CLUSTER` → 期望子级在 `childrenOf` 里**一个都没有**时算终点；
- 其他（恒星 / 行星 / 黑洞…）→ `false`（不是可进入的结构）。

#### 5.6.1 星系成员展开数 `TELESCOPE_SYSTEM_MARKERS = 64`

判据不是"越多越像"，而是"**在最小的那一档视场里还能不能分开点选**"。

- 像面 512 px / 30° ⇒ **17.07 px/deg**。
- `GALAXY_MEMBER_ANGULAR_RADIUS_DEG = 0.06°` **固定不动**（改它 = 整个星系换脸）。
- 成员盘在像面上的直径 = `0.06 × 2 × (30/F) × 17.07` px：

| `F` | `M` | 盘直径 | 盘面积 |
| --- | --- | --- | --- |
| 30° | 1 | 2.0 px | 3 px² |
| 3° | 10 | 20.5 px | 329 px² |
| **1°（L3）** | 30 | **61.4 px** | **2 965 px²** |
| 0.3° | 100 | 204.8 px | 32 942 px² |

在 61.4 px 的盘里放 `n` 个点，平均间距 `√(2965/n)`：`n=5` → 24.35 px；`n=32` → 9.63 px；
**`n=64` → 6.81 px**（可分辨且能逐个点选）；`n=128` → 4.81 px（勉强）；`n=256` → 3.40 px（糊）。

顶点代价：一个标记 4 顶点 ⇒ `64 × 4 = 256` 顶点 ⇒ **约 2.9 ms**（`11.5 ms/1000 顶点`）。

**结论**：`TELESCOPE_SYSTEM_MARKERS = 64`。**不做成玩家可调**（这是"能不能点选"的判据，不是画质档），
**不跟着视场变**（`F` 变小让 64 个点自然散开）。0.1° 档看到的不是 64 颗系，而是
"一片星系内核 + 若干可锁点" —— 这与真实望远镜看 2.5 Mly 外星系的观感一致。

### 5.7 种子与配方版本：**不存 seed**

现状（已核对源码，**不是运行验证**）：

```
团 → 星系：      seed = SplitMix64(fnv1a64("${cluster.id}/g$index"))
星系 → 行星系：  seed = SplitMix64(fnv1a64("${galaxy.id}/s$index"))
行星系内部：     SplitMix64(fnv1a64(systemId) xor universeSeed)   // 生产环境 universeSeed = 0
单天体 / 地形：  celestialBodySeedOf(path) = fnv1a64(path)        // CelestialSystemSource
虚拟显示名：     VirtualDesignation.checkOf(key) = fnv1a64(key) 的 5 个 base32 字符
```

⇒ **seed 是实体 id 的纯函数**。存 seed 既是冗余，也会在"算法一改，存档里的旧 seed 与新算法不一致"时
产生比不存更糟的结果。

**要记的是 `(entityId, recipeVersion)`**：

```kotlin
// universe/ProceduralRecipe.kt（S2 新增，一个文件只放这一件事）
const val PROCEDURAL_RECIPE_VERSION = 1
// +1 的条件（缺一不可判）：
//   - 改 SYSTEMS_PER_GALAXY / GALAXIES_PER_CLUSTER / CLUSTER_MEMBER_ANGULAR_RADIUS_DEG /
//     GALAXY_MEMBER_ANGULAR_RADIUS_DEG / MEMBER_DISTANCE_SPREAD
//   - 改任何 fnv1a64 的输入串拼法
//   - 换 SplitMix64 / fnv1a64 / 生成器公式
// 不改的条件：
//   - 纯追加式扩容（systemsOf(galaxy, count) 默认值不动，前 N 项逐字不变）
```

**本轮不做"已观测列表"落盘**：它还缺一个未定的东西 —— 存哪里（`FlightSave` 是飞行存档，
塞观测记录会让"写盘闸 / 版本兼容"多一条分支）。S5 只在读数里显示 `(id, recipeVersion)`。

### 5.8 锁定链路（望远镜 → 飞船目标）

```
准星对上的方向（逻辑视向 θ）
  ↓ 在天球上取"角距最小的可锁定结构"（复用 WarpTargeting 的两级优先级）
WarpAim(target, angularDistanceDegrees, viaFallback)
  ↓ 确认键
FlightSession.addWarpTargets(该结构的成员)      // 目标表里可能还没有（星图抽样外）
  ↓
FlightSession.lockTarget(target)                 // 只在 IDLE 相位生效
  ↓
星图高亮同一个 id（不是"看起来一样"）
```

**边界（先说清做不到的）**：望远镜**不能**直接锁定"某个远方行星"。它不在目标表里
（`systemBodyList()` 只给当前系），必须先跃迁进那个系。这不是实现遗漏，是
`WarpTargetKind` 与目标表的既有边界；要做就得给"远处天体"新增一层可锁定表示（牵动星图 / 跃迁 / 落点三处）。

**准星与倍率的关系**：准星是**屏幕空间**的固定十字（像面中心），**不随倍率变大变小**；
但"准星的角分辨率"随 `F` 变细（`F` 越小，同样的十字覆盖的天区越小）—— 这正是望远镜能精瞄的原因。

#### 5.8.1 点准星 = 自动对准 + 通知导航（单向通知 + 结果反馈）

2026-12-02 用户口径（原话见 [`docs/changes/2026-12-02-telescope-crosshair-aim-and-nav-link.md`](../changes/2026-12-02-telescope-crosshair-aim-and-nav-link.md)）：

| 状态 | 点准星做什么 | 准星颜色 |
| --- | --- | --- |
| 未锁定 | ① 取**整幅画面**里离准星最近、且有跃迁目标的那个光点；② 画面里没有可导航光点时，改在**整个指向锥**（`θ_max`，当前 ±56°）里取角距最近的目标；两种情况都**先把望远镜转过去**（受 `θ_max` 夹紧）→ 通知导航锁定 | 导航回执成功 = **绿**；被拒 / 无候选 = **黄** |
| 已锁定 | 通知导航解出目标（`clearWarpTarget`） | **黄** |

- **瞄准 ≠ 锁定**：准星中心 `AIM_RADIUS_NORMALIZED = 0.10`（视场半角的 10%）内只要有光点，
  旁边就显示它的名字 —— 包括**锁不了**的星表恒星（显示 "5.2 等星"）。名字条只读，不改变锁定态。
- **锁定的候选**：整幅画面（半径 1.0）里 `bodyId` 非空的最近光点；比它更近但没有 `bodyId` 的
  光点会写进 `跳过不可锁定光点 …`，让"为什么锁的是它"可追溯。
- **铺满视场的天体**（`TelescopeFrame.fullFrameSpot`）：天体把整幅画面盖住时它不在 `spots` 里，
  但准星仍然要能瞄准 / 锁定它 —— 否则"对着太阳时旁边没有名字、也锁不上太阳"。
- **单向联动的判定**：望远镜每帧只读一次 `FlightSession.warpTarget()?.id`。
  - 相等 → 保持绿（`STILL_LOCKED`）；
  - 导航改锁别的目标 → 立刻回黄（`NAV_SWITCHED`），**望远镜不跟过去瞄新目标**；
  - 导航清空 → 回黄（`NAV_CLEARED`）。
  状态机 `TelescopeCrosshairLink` 里**不存任何安装角度**，从结构上保证它无法驱动望远镜。
- **转不过去要说话**：自动瞄准被指向锥夹过 > `0.2°` 时，回执追加 `（超出指向锥，已夹到边界 X°）`，
  不假装已经居中。
- **画面里没有可导航光点时的兜底（2026-12-03 改）**：1× 档满屏恒星是常态，画面里往往一颗可导航
  天体都没有。原先兜底只在"视场/2（夹到 8°）"里检索，且命中也不摆镜筒 ⇒ 点准星看等于没反应。
  现在改成在整个指向锥里检索**并先把镜筒摆过去**再锁定；锥外目标摆不过去（机械事实），
  回执说明夹到边界。依据 = 用户 2026-12-03 原话「点击准心没有自动调整望远镜朝向并瞄准最近的目标」，
  记录见 [`BUG-0251`](../bugs/BUG-0251-reticle-click-routed-to-eyepiece-lock.md)。
- **点击分流按"射线落在哪"判，不按"人站得多近"判**：支架屏就装在目镜旁 0.25–0.35 m，
  眼距判据会把"点准星"误判成"目镜前扣扳机"。准星命中（`TelescopePanelZone.RETICLE`）优先。


---

### 5.9 屏幕与连杆的手动调节（**玩家握住屏幕**，不是自动对准）

这一节是 2026-12-02 用户补的交互口径（原话见下），也是 S3 之后唯一允许改屏幕位姿的路径：

> 「玩家使用方式是握持屏幕，移动屏幕位置并旋转屏幕姿态，这个过程中连杆会跟随旋转，
> 连杆长度会限制屏幕的移动范围（以连杆为半径的弧面），屏幕与连杆的连接点将作为屏幕姿态旋转的中心点，
> 限制屏幕姿态只能绕此点进行；以此实现模拟物理上用户调节屏幕位置的作用。屏幕/连杆的旋转限位，
> 将在项目实施中通过程序判断来实现。」

#### 5.9.1 自由度：只有 2 个旋转，没有平移

| 量 | 谁决定 | 值 / 范围 |
| --- | --- | --- |
| 连杆方向 `u` | 玩家移动屏幕（间接） | 单位向量；相对静止方向 `u0` 的夹角 ≤ **20°**（出厂），几何上界 35° |
| 屏幕相对连杆的旋转 `qW` | 玩家旋转屏幕 | 旋转角 ≤ **30°**（出厂，任意轴），几何上界 55° |
| 腕球心 `W` | **不由代码独立设置** | 恒等于 `A + L_asset · u`，`L_asset = 0.2904 m` |
| 屏的可见朝向 | `qA · qW · R0` | `R0` 是资产常量，代码不碰 |

**关键事实**：腕球心在资产里是 `ScreenWristJoint` 的**固定局部平移**（`(0.2051, 0.0140, 0.2051)`，
模长 `0.2904 m`）。所以"连杆长度不变"不是靠每帧积分或约束求解，而是**拓扑保证**的：
代码只写两个旋转，位置永远落在那个球面上。**不要**在代码里再算一次"腕球心 = A + L·u"然后写位置 ——
写了反而会和资产的 0.4 mm 差异打架（建模常量 `ARM_LENGTH_M = 0.290`，含球头嵌入后实测 0.2904）。

#### 5.9.2 抓取瞬间：记一个刚体偏移

设抓取时刻手的位置 `h0`、旋转 `Qh0`，此刻腕球心 `W0`、屏幕总的附加旋转 `Qs0 = qA0 · qW0`。
记下两个常量（松手即丢弃）：

```
手 → 腕球心（手坐标系）：  o   = Qh0⁻¹ · (W0 − h0)
抓取时的屏幕附加旋转：     Qs0 = qA0 · qW0
```

#### 5.9.3 每帧反解：三行公式

```
1) 目标：  W* = h + Qh · o            // 手把屏幕"带着走"；Q* = Qh · Qh0⁻¹ · Qs0
2) 连杆：  u* = normalize(W* − A)     // A = (0.0925, 1.105, 0.015)
           u  = clampToCone(u*, u0, 20°)
           qA = fromUnitVectors(u0, u)  // 静止方向 u0 由资产算：normalize(W_rest − A)
3) 腕部：  qW = qA⁻¹ · Q*
           qW = clampRotation(qW, 30°)  // 超限就按比例缩到 30°
```

其中：

- `u0 = normalize((0.2976, 1.119, 0.2201) − (0.0925, 1.105, 0.015)) = (0.7063, 0.0482, 0.7063)`。
  **不是**理想化的 `(cos45°, 0, sin45°)` —— 腕球比梁轴高 14 mm，差 2.76°。用资产算，别用习惯值。
- `fromUnitVectors(a, b)` = 最短弧旋转。退化：`b ≈ −a` 时轴不唯一，取任意与 `a` 垂直的轴、角度 π。
- `clampToCone`：`α = acos(u0 · u*)`；`α > α_max` 时绕 `axis = normalize(u0 × u*)` 把 `u*` 转回 `α_max`。
- `clampRotation`：由四元数取旋转角 `θ = 2·acos(clamp(|w|, 0, 1))`；`θ > θ_max` 时
  `qW = slerp(identity, qW, θ_max / θ)`。用 `|w|` 处理双重覆盖（`q` 与 `−q` 同姿态）。
- 写节点：`armJoint.setLocalRotation(qA)`、`wristJoint.setLocalRotation(qW)`；**不写位置**。

**先夹连杆、后夹腕部**：位置优先级高于姿态。手拉出锥角时，屏幕"被机械挡住"停在锥面上，
朝向仍按手的旋转走（再受 30° 腕角上限约束）—— 这就是真实球关节的手感，不要反过来先让步姿态。

#### 5.9.4 限位表（全部由代码判，几何里没有挡块）

| 关节 | 出厂夹紧 | 几何上界 | 超限时的行为 |
| --- | --- | --- | --- |
| `ScreenArmJoint` 锥角 | **20°** | 35°（最坏方位 60°，朝控制盒） | 方向被夹到锥面，屏幕停在锥面上；不打滑、不弹回 |
| `ScreenWristJoint` 转角 | **30°**（任意轴） | 55°（俯仰 −X 方向） | 缩到 30°，屏幕"顶住"但继续跟随手的旋转方向 |
| `PitchJoint` | **−50° … +70°** | 同左（真实干涉） | 夹在区间端点（与屏幕无关，另行处理） |
| `YawJoint` | 几何上无限制 | — | 暂不夹（软限位属产品取舍，§11） |

出厂值取的是**组合行程**的安全值：`--check-joints` 跑「连杆 20° × 屏幕任意轴 30°」的全组合
（12 方位 × 26 个姿态），最坏埋点 2 个、阈值 ≤4。改这两个数之前必须重跑 `--check-joints`。

#### 5.9.5 边界与失败分支（缺一个就会卡在 "抓不住 / 松不开"）

| 情形 | 处理 |
| --- | --- |
| 抓取射线打到的不是屏幕 | 不进入握持态（连杆 / 镜筒 / 叉架都不可抓） |
| 手部追踪丢帧 | **不释放**，保持上一帧位姿，累计超过 **0.15 s** 才松开（避免抖动导致脱手） |
| 已有一只手持屏，另一只手再抓 | 忽略第二次抓取（单所有者） |
| 抓取时 `W0 − h0` 近似为零 | 用上一帧的 `u` 作为方向，不进入退化分支 |
| 手拉到 `W*` 与 `A` 重合 | `u*` 无定义 ⇒ 保持上一帧 `u` |
| 松手 | 停在当前姿态；**不回位、不对齐、不吸附** |
| 玩家转方位轴 | 屏幕与连杆**不跟着转**（连杆挂在 `Base`，不在 `YawJoint` 下） |
| 整机缩放 `s` | 连杆长度、关节偏移同比缩放；限位角**不缩放**（角度与尺度无关） |

#### 5.9.6 不要做的事

1. ❌ 每帧"把屏幕放到眼睛正前方"——那是自动对准，用户明确说过"都是玩家手动的，不需要自动调整"。
2. ❌ 用 `delay()` / 平滑插值制造"跟手"——握持态必须每帧直接用手的位姿；要滤抖也只能滤**手**，
   且必须在日志里写清用了什么滤波。
3. ❌ 给腕球心写位置（`setLocalPosition`）—— 位置由连杆方向决定；写位置会破坏"长度不变"。
4. ❌ 把限位做进网格（加挡块 / 改几何）—— 用户明确要求程序判断；做进几何会让资产与代码各说一套。
5. ❌ 用欧拉角分解来夹 30°——球关节的限位是"旋转角"，欧拉分解会得到随坐标系变化的怪值。
6. ❌ 忘了 `R0`（拆件路线）—— 屏幕会朝墙，且 168° 的偏差看起来像"模型做反了"。

---

### 5.10 两块观察画面与三块刻度（2026-12-02 用户口径）

#### 5.10.1 两块画面：各自负责什么

| # | 画面 | 位置 | 何时可见 | 数据源 |
| --- | --- | --- | --- | --- |
| A | **目镜观察画面** | 目镜孔内（`r = 0.018 m` 圆盘，孔轴 = 镜筒光轴）。**位置是眼位的函数**：眼在筒外 → 孔口上方 **2.5 mm**（静止位）；眼贴进筒内 → 恒定让出 **30 mm** 间隙，夹在筒底上方 1 mm（`TelescopeEyepiecePlane.offsetY`；2026-12-03 第四次：间隙从 5 mm 抬到 30 mm 以躲开近裁剪面、侧向门槛按头显中点取 50 mm，见[修改报告](../changes/2026-12-03-telescope-eyepiece-ipd-gate-and-near-plane-gap.md)） | 眼睛进入 **1.20 m** 起淡入，`≤ 0.75 m` 全不透明；离开即淡出 | 同一份 `TelescopeFrame`（星表星 + 补点 + 天体），**只画画面，不带任何叠加图形** |
| B | **支架数字屏** | 控制屏显示区 `0.186 × 0.112 m`，**星空铺满整块显示区** | 常亮（贴到目镜 `≤ 0.28 m` 时冻结缩略图） | 同一份 `TelescopeFrame` 的缩略图 + 刻度 / 指针 / 准星 / 名字条（各自更靠近眼睛的一层） |

**支架屏的画面是"全屏"的**（2026-12-02 用户口径："显示屏应该是全屏显示画面，刻度标在画面之上
而不是挤压画面显示区域"）：星空缩略图的投影半径取面板**半对角线**
（`TelescopePanelLayout.fieldRadiusM() = √((W/2)² + (H/2)²) ≈ 0.1086 m`），圆形视场盖住矩形四角，
落在面板外的光点直接丢掉；刻度、指针、准星、名字条都是**独立的网格**，按层深叠在星空之上：

| 层 | `z`（米，越大越靠外/靠眼） |
| --- | --- |
| 底板（近黑蓝） | `+0.0002` |
| 星空 | `−0.0002` |
| 刻度 | `−0.0004` |
| 刻度指针 | `−0.0006` |
| 准星（默认黄 / 锁定绿） | `−0.0008` |
| 名字条 | `−0.0009` |


两块**共用一次取样**：取样结果 `TelescopeFrame` 由 `TelescopeSkySampler` 产出，像面与支架屏
各自把同一份结果画到自己的载体上。不允许"目镜一套星、支架屏另一套星"——那会在换档瞬间
出现两种天空（同 BUG-0057 形态）。

**叠加图形只属于支架屏**（2026-12-02 用户口径："准心是在支架显示屏上，不是目镜"）：
十字准星、锁定色（黄 / 绿）、目标名字条、三处刻度与指示块全部在支架屏的分层网格里；
目镜像面里**不放任何叠加** —— 目镜给的是"望远镜看到的天"，不是"仪器面板"。

目镜内**必须没有遮挡**：v5 资产把孔顶挖通（开口 + 内衬 + 顶圈 + 底封），孔内不再有黑色镜片盘；
像面盘挂在孔内、法线朝眼睛。**孔口不许贴任何"看起来像镜片"的暗面**——那会把像面藏在后面。

#### 5.10.2 观察画面怎么画（`TelescopeImageStyle`，两块屏共用）

用户 2026-12-02 口径：「显示屏画面由简略星图改为真实观察画面」。画法收在一个纯函数模块里，
`TelescopeImageRig`（目镜）与 `TelescopePanelRig`（支架屏）**只负责把它们拼成网格**：

| 元素 | 口径 | 依据 |
| --- | --- | --- |
| 核心 | 三角扇，半径 `1.0×`，中心 `1.0` → 边缘 `0.42` | 方块在 0.3 m 处只能读成示意图 |
| 光晕 | 三角扇，半径 `2.8×`，中心 `0.22` → 边缘 `0`；亮度 ≥ `0.30` 或天体 | 真实星点的点扩散函数有长尾 |
| 星芒 | 十字两根条：长 `5×`、半宽 `1.2×`、亮度 `0.30`；按**本帧亮度排名**取前 6、且亮度 ≥ `0.55`、非天体 | 副镜支架的衍射；按排名而非阈值，避免换挡时忽有忽无 |
| 铺满视场 | 中心 `1.0` → 四角 `0.45` 的径向暗角（支架屏 `8 × 5` 细分，目镜按半径） | 一整块同色读不成"发光的视面" |
| 暗底 | 深海军蓝 `(0.02, 0.035, 0.07)` + 目镜侧再加一圈 `0.25` 视场光阑 | 与镜筒内壁的黑区分开 |

**不变式**：同一帧 `TelescopeFrame` 在两块屏上的**星点集合、亮度、排名**必须一致（只有像素尺度不同）；
`spikeRanks` 的返回与输入下标一一对应，不许按排序后的序号重排星点。

#### 5.10.3 三块刻度：手势与映射

| 区域 | 归一化范围 | 手势 | 效果 | 满行程（`Δ = 1`） |
| --- | --- | --- | --- | --- |
| 左竖条 | `u ≤ 0.14` | 上滑抬头 / 下滑低头 | 俯仰 | `Δpitch = Δv · 2θ_max / M` |
| 下横条 | `v ≤ 0.18` | 右滑右转 / 左滑左转 | 方位 | `Δyaw = −Δu · 2θ_max / M` |
| 右竖条 | `u ≥ 0.86` | 上滑放大 / 下滑缩小 | 连续倍率 | `f = clamp(f₀ + Δv, 0, 1)`，`M = 3000^f` |

- 左下角同时属于左条与下条时**下条优先**（横向手势要能一次扫完整段方位）。
- **每格角度按屏宽高比缩**：刻度物理间距 8 mm，屏 `0.186 × 0.112 m` ⇒ 竖 14 格、横 23 格；
  每格俯仰 `= 满行程 × 8/112`，每格方位 `= 满行程 × 8/186`（相差 `186/112 ≈ 1.66` 倍）。
- **拖动用绝对映射**：抓取瞬间记 `(u₀, v₀)` 与该时刻的 `θ₀` / `f₀` / `M₀`，之后每帧只按
  `(u − u₀, v − v₀)` 重算目标。不能累加增量（逐帧累加会漂，且松手再抓会跳）。
- 拖动中的 `M` **冻结在抓取那一刻**：否则放大到 3000× 时"滑一下"会变成转 0.03°，
  玩家会以为刻度坏了。松手后再抓才按新 `M` 算。
- 倍率刻度走**对数**（`f = log₁₀M / log₁₀3000`）：线性映射会把 1×–10× 压成 0.3% 的行程。
  最小值 `M = 1` 对应虚拟相机正好在目镜处（§5.3）。

#### 5.10.4 镜筒抓取：左右手都能握，松手即锁

| 项 | 口径 |
| --- | --- |
| 触发 | 左 / 右手柄**握持键**按住，且手到镜筒轴线线段距离 `≤ 0.20 m × s` |
| 跟手 | 记抓取瞬间的相对旋转 `ΔQ = Q_ctrl · Q_ctrl,0⁻¹`，换算到装配根后作用在起点指向 `d₀` 上 |
| 限位 | 结果先夹进指向锥 `θ ≤ θ_max`（本轮口径 `±51.74°`，由窗缘几何反解），再夹机械俯仰区间 |
| 松手 | **立刻**停止写入并锁定当前角度；不回位、不缓动、不对准 |
| 与握屏仲裁 | 同一个按键：先比"手到屏心距离"与"手到镜筒轴线距离"，谁在各自半径内且更近就归谁 |
| 丢帧 | 手部追踪丢帧 `0.15 s` 才释放（与握屏同口径） |

指向锥 `θ_max` **不是常量**：由 `TelescopeApertureGeometry` 按 `d`、物镜半径、窗缘上限反解
（`θ_max = capAngle − asin(ρ/(d+…))`），换缩放 / 换窗就跟着变；刻度满行程用它。

#### 5.10.5 边界

| 情形 | 处理 |
| --- | --- |
| 射线打在缩略图区（中间） | 不进入拖动（只有三条刻度可拖） |
| 射线划出面板 | 仍按绝对映射跟手（`u`/`v` 允许越界），松手才结束 |
| 倍率已在端点 | 继续同向滑不产生任何变化（夹在 `[0, 1]`） |
| 目镜距离未知 | 按可见处理（取证优先），日志打"距离=未知" |
| 进入目镜淡入带 | 支架屏缩略图冻结，省一次全画幅绘制；离开后恢复 |

#### 5.10.6 不要做的事

1. ❌ 为了让手在模拟器上有输入，把产品路径改成"射线自动瞄准"——握屏 / 握筒都是**手动**；
   模拟器缺位姿只走调试指令，见 `DebugCommandParser` 的望远镜后门表。
2. ❌ 用 `SceneCaptureComponent` 做目镜像面：孔内只有 36 mm，捕获贴图在这个尺寸上
   等于白付一次全场景绘制（P0 的代理空间口径留给整窗 / 支架屏外的场景）。
3. ❌ 两块画面各取一次样（会出现两片不同的天空）。
4. ❌ 用 `delay()` / 缓动做"松手锁定"——用户口径是"松开即锁定当前角度"。
5. ❌ 把支架屏的星场换成平台托管面板（`AttachmentPanel`）——理由见 §5.10.7，
   平台面板不与背景相加、这块屏上的像素也换不出更多细节。

#### 5.10.7 屏的渲染通道与观看尺寸口径（2026-12-05）

用户 2026-12-05 提问：「天文望远镜上的显示屏换成系统显示屏，显示星空效果是否会更好？」
评估结论：**不换**（用户选择"保持网格星空"）。支架屏继续走
**网格 + 顶点色 + `BlendingMode.ADD`**，与中央仪表台中间屏改用平台面板的结论相反 ——
两块屏缺的东西不同，判据落在不同性质上：

| 判据 | 支架屏（星场） | 中间屏（读数 / 标签页） |
| --- | --- | --- |
| 内容形态 | 大量小亮点 + 叠加发光 | 文字、线框、按钮 |
| 平台面板能给什么 | 不透明 Compose 面，**不与场景相加**（代价见 [`design/cockpit-console-screen.md`](../design/cockpit-console-screen.md) §8） | 2.5 px/mm 矢量文字（`1 dp = 0.4 mm`，KB C96） |
| 换过去会失去什么 | 核 / 光晕 / 星芒三层加法叠加；与目镜同一套几何（同帧同星同亮度同排名的不变式） | — |
| 额外代价 | 面板不认父实体显隐（KB C95）⇒ 收起只能"搬走"；平台指针与我方光标要仲裁 | 已付过 |

**分辨率不是换的理由**：面板在这块约 147 mm 宽的屏上只有 **367 px**（2.5 px/mm），
与网格由 GPU 直接光栅化相比没有增益；2.5 px/mm 只在文字上才关键。

**"屏太小"的大半是模拟器口径，不是资产缺陷**（2026-12-05 模拟器实测 + 公式换算）：

| 量 | 模拟器读数 | 真机口径（`TelescopeMountScale.forEyeHeight`） |
| --- | --- | --- |
| 整机缩放 `s` | **0.790**（= `MIN_SCALE`；安装时眼高 ≤1.37 m） | 眼高 1.60 m ⇒ 0.936 / 1.73 m ⇒ 1.017 |
| 屏面（`0.186 × 0.112` × `s`） | **147 × 88 mm** | 174 × 105 mm / 189 × 114 mm |
| 站位 → 张角 | 站位约 2.7 m ⇒ **≈3.1°**（≈70 px @ 23 px/°） | 设计站位 1.2 m ⇒ **7.0°** |

**星点尺寸谱在设计站位上已经是"点 + 淡晕"**（`TelescopeImageStyle`，视场半径 `0.1086 × s`）：

| | 世界直径 | 1.2 m 处 | 屏幕像素（23 px/°） |
| --- | --- | --- | --- |
| 最暗星（`0.0194 × 0.80`） | 2.66 mm | 0.13° | ≈3 px |
| 最亮星核心（`0.0194 × 1.95`） | 6.49 mm | 0.31° | ≈7 px |
| 最亮星光晕（核心 `× 1.45`） | 9.41 mm | 0.45° | ≈10 px |

⇒ 继续放大星点会退回 2026-12-03 已被否决的"灰球 / 白十字"形态；要更多细节只能走目镜，
或**放大屏体资产**（连带连杆间隙与限位角，属设计变更，目前未动）。

**待办（未实现）**：`install()` 只在安装那一刻按眼高算 `s`
（`telescope/adapter/TelescopeInstallationRig.kt` 的 `install`），方案 §8 第 3 条
「眼高变化 → `telescope.onEyeHeightChanged(h)`」**一行未接线**。模拟器实测：把眼位抬高约
0.36 m 后 `telescope status` 的 `缩放` 仍为 **0.790**（按公式应约 1.01）⇒
换眼高必须**重建 Stage** 才会按新眼高重新安装。

---


## 6. 一帧的数据流（谁调谁，顺序不能乱）

```
[输入层] 手柄 / 头姿 / 扳机 / 握持键
  │  HmdPoseSource.current（眼位：目镜接近显隐、目镜方向都要用）
  │  左右手位姿（握屏 / 握筒时用；模拟器只给一条静态右手 ⇒ 走调试注入）
  │  手柄射线 + 扳机（拖支架屏刻度时用）
  ▼
[握持仲裁] 同一个握持键：手到屏心 vs 手到镜筒轴线，各自半径内更近者胜
  ├─ 握屏 → [TelescopeScreenGrab.update(handPose)]    每帧必跑（§5.9）
  │        qA / qW 写 armJoint / wristJoint；松手后零写入
  └─ 握筒 → [TelescopeTubeGripRig.update(...)]        每帧必跑（§5.10.4）
           ΔQ → 起点指向 d₀ → 夹进 θ_max → 得到新 θ；松手即锁
  ▼
[刻度拖动] 扳机按下时命中三分区之一（§5.10.3）
  │  TelescopePanelControl.begin(hit, θ, f, θ_max) 记 (u₀,v₀)/θ₀/f₀/M₀
  │  每帧 update(drag, u, v) → 绝对映射出 θ 或 f
  ▼
[TelescopePointing.update(dt, input)]
  │  θ ← 夹在指向锥内（±θ_max）
  │  状态机 HOLD / PUSH / SETTLE → 得到 φ（或"不写"）
  ▼
[TelescopeMountRig.apply(φ)]          每帧最多一次 TransformComponent 写入；HOLD 时零写入
  │
[TelescopeObservation(θ, F)]
  │  d_v = (d + 0.147) / M     （M = 1 时相机在目镜处，§5.3）
  │  采样：星表星（方向锥内） + 程序化补点（密度场） + 结构（childrenOf 逐级）
  ▼
[TelescopeSkySampler.sample(θ, F, catalogs, childrenOf) → TelescopeFrame]   ← 全帧只取一次样
  │  三种情形：① 天体在锥内且 d_v > R_body ② d_v ≤ R_body（夹住）
  │            ③ 锥内无天体（纯星空）
  ▼
[第二个 RenderTierPump.update(input)]
  │  candidates = 本帧锥内天体（approachRate = 0，halfAngleGrowthRate = 0）
  │  forward = θ；navTargetId = 当前锁定；pipelineCeiling = PROXY
  ▼
├─ [载体 A：目镜盘] TelescopeImageRig.apply(frame)
│    星点网格（512²、按档建一次） + 准星 + 读数
│    显隐：TelescopeEyepieceView.opacityForDistance(眼到眼杯顶) → 材质 opacity
└─ [载体 B：支架屏] TelescopePanelRig.apply(frame, θ, f, θ_max)
     静态刻度带（14 竖 / 23 横） + 星空缩略图 + 三条刻度指针
     目镜淡入带内冻结缩略图（省一次全画幅绘制）
  │
[锁定输入] → WarpTargeting.acquire → FlightSession.addWarpTargets + lockTarget → 星图高亮
```

**更新频率**（由实测成本决定，不许猜）：

| 量 | 允许频率 | 依据 |
| --- | --- | --- |
| `φ` 写入 | 每帧 | `TransformComponent` 是帧级成本 |
| `qA` / `qW` 写入 | **只在握持态每帧**；松手后零写入 | 与 `φ` 同理；握持态 = 玩家正在动，必须跟手 |
| 星点网格重建 | **仅换档 / 扫出当前片边缘时**（目标 5–10 Hz，且尽量放后台） | `replaceWithMeshModel` ≈ 11.5 ms/1000 顶点；`TextureResource.create` 800–919 ms 且无原地更新 |
| 读数文字 | 变化时（10 Hz 级） | Compose 重组成本 |
| 取样到锁定 | 玩家按键时 | 一次性 |

---

## 7. 阶段划分：每一步独立验收、独立回退

原则：**先纯函数、后实体**。S1 / S2 全部能在 JVM 上测完，不需要模拟器；S3 之后才碰 SDK。
每个阶段结束都要跑一次索引校验（§10），不要攒到最后。

### S0 · 探针门控（不写产品代码）

| 项 | 内容 |
| --- | --- |
| 目标 | 把研究稿 §10 的 9 个 PoC 跑完，决定"这条路成不成立" |
| 新增 | `debug/probe/telescope/TelescopeProbe.kt` —— **一个文件收 P1 / P2 / P5 / P6 / P7**（都要建实体，共用一套 rig 与清理）；一条 `telescope` 调试子指令分发（`DebugCommand` + `DebugCommandParser` + 组合根分发） |
| 不需要新文件 | P3（控制屏可读性）：现有 `AttachmentPanel` + 截图；P8（默认眼高）：读既有 `HMD-TRACK` 日志；P9（底盘退化）：连拍 + A/B；P4（跨层锁定）：走既有 `WarpTargeting` 调试指令 |
| 关键 PoC | **P0 `SceneCaptureComponent`：已通过（2026-12-02）** —— 视场参数生效（同一个 0.6 m 白块在 60° / 20° 面板里占 4.1% / ≈51%）、默认模式就是要用的那套、捕获不拍透传房间、模拟器上测不到每帧代价；细节见 KB §7.7 与本轮修改报告 `docs/changes/2026-12-02-telescope-scene-capture-p0.md`。**P1 球冠（非平面）挂 Portal：已通过（2026-12-02）** —— 球冠窗面正常出图、与同半径平面圆盘的屏幕轮廓逐行吻合（最大偏差 0.3%）、填充率 0.783 / 0.783 / 方板 1.000；细节见 KB §7.2 表行与 `docs/changes/2026-12-02-telescope-spherical-cap-portal-p1.md`。**P2** 目镜像面网格的帧成本；**P6** 分级管线的层级序列 |
| 退出 | **任一 PoC 失败 ⇒ 停在 S0**，按研究稿 §10 的"失败 ⇒ 退路"改包或改路线，不进产品 |
| 记账 | 新增 1 个文件 ⇒ **当场记一条 `维护索引：`**（`files.md` + `symbols.md`） |

### S1 · 纯函数领域层（新包 `telescope/`，**无 SDK import**）

| 新增文件 | 职责 | 纯函数判据 |
| --- | --- | --- |
| `telescope/TelescopeObservation.kt` | `axis` + `fieldDegrees`；`magnification` / `imageHalfAngleDegrees` / `virtualDistanceM` / `isSaturated` / `limitingMagnitude` / `airyDiameterPx` | §5.3 / §5.4 的公式逐条断言；`F=0.1°` ⇒ `M=300`、`0.703″/px`、Airy 1.03 px |
| `telescope/TelescopePointing.kt` | `θ` / `φ` / `Δ` 三态 `HOLD / PUSH / SETTLE` + 空放大段冻结 | §5.5 表：死区内 `φ` 逐帧不变；超限单调追上；静默 0.5 s 对齐；`F < 0.1°` 时零写入；**每帧位移有上限，不许跳变** |
| `telescope/TelescopeMountScale.kt` | `s = (眼高 − 0.10) / 1.600` 夹 `[0.79, 1.02]`；转轴高 / 窗心高 / `d` / `ρ` 全由 `s` 定 | 眼高 1.36–1.73 m 全区间单调；眼高 `null` ⇒ 显式 1.600 m + 标记 `usedDefault` |
| `telescope/TelescopeApertureGeometry.kt` | `a = θ + asin(ρ/R)`、`R = d/cos a`、`r = d·tan a`、`sag = R − d` | 表 A′ / 表 B 逐行复现（容差 1e-6）；`R == hypot(d, r)`；`r > 0.60` 时判失败并给 `θ_max` |
| `telescope/TelescopeReach.kt` | 可达层级：**只吃** `childrenOf` + `isDockingTerminal` 的结论 | 关虚拟天体时星系内部可达 = `false`；行星系恒为终点 |
| `telescope/TelescopeSystemMarkers.kt` | `TELESCOPE_SYSTEM_MARKERS = 64` + 从 `systemsOf` 取前 N 的形态 | `N=64` 与 `N=5` 的**前 5 项逐字段相同** |

测试（全部 JVM，不依赖模拟器）：`TelescopeObservationTest` / `TelescopePointingTest` /
`TelescopeMountScaleTest` / `TelescopeApertureGeometryTest` / `TelescopeReachTest` /
`TelescopeSystemMarkersTest`。

**入口 / 出口约定**（`modular-decoupling.mdc` §四）：领域层只认
`DoubleVec3`、`fieldDegrees: Double`、`eyeHeightM: Double?`、`childrenOf: (String) -> List<WarpTarget>`，
**不 import `com.pico.spatial.*`**。这就是"能脱离模拟器测试"的验金石。

### S2 · 程序化身份与追加式扩容（数据侧，先于望远镜接线）

| 文件 | 动作 |
| --- | --- |
| `universe/ProceduralRecipe.kt` | **已完成 2026-12-02**：`PROCEDURAL_RECIPE_VERSION = 1` + 注释写清"什么时候 +1"（§5.7 那张表） |
| `universe/ProceduralUniverse.kt` | **已完成 2026-12-02**：`systemsOf(galaxy, count: Int = SYSTEMS_PER_GALAXY)`；公式与 `"${galaxy.id}/s$index"` **逐字不动**，只让上限可变。`SYSTEMS_PER_GALAXY` 默认值保持 5（跃迁目标表规模不变） |
| `test/.../ProceduralUniverseAppendTest.kt` | **已完成 2026-12-02（7 条通过）**：三条判据（同 id 幂等 / 前 5 项逐字段相同 / `fnv1a64` 跨语言向量）+ 下标连续、`count ≤ 0`、非星系目标、版本常量 |

> 验收记录：`docs/changes/2026-12-02-telescope-s2-append-expansion.md`。

**不动 `galaxiesOf`**：团成员盘在 1° 档只有 41 px 半径，6 个成员本来就够（研究稿 §6.2 L1）。

### S3 · 安装组合与球冠舷窗（这一阶段开始依赖 §11 的 4 项）

| 文件 | 动作 | 依赖 |
| --- | --- | --- |
| `window/shape/SphericalCapPorthole.kt`（建议名） | **新增**：球冠几何（`PortholeSolid` 是平面挤出，球冠是**新几何路径**；绕向 / 法线约定沿用 §3.1） | P1 通过 ✅（2026-12-02） |
| `porthole/PortholeSpace.kt` | **修改**：曲面 Portal 挂到球冠上 | P1 通过 ✅（曲面窗面出图、轮廓与平面圆盘一致；**曲率的光学观感**仍 `未验证`，留给 S4/S5 用真实星图对比） |
| `telescope/adapter/TelescopeMountRig.kt` | **新增**：六份 GLB 加载（§2.3）、`ψ` 写 `YawJoint`、`φ` 写 `PitchJoint`、`qA`/`qW` 写两个球关节、`s` 一次算完窗心高 / 转轴高 | §11-2 / 3 / 4 / 11 |
| `telescope/TelescopeScreenGrab.kt`（纯函数）+ `telescope/adapter/TelescopeScreenRig.kt`（接线） | **新增**：§5.9 的握屏反解与限位；纯函数吃 `(handPose, grabOffset, u0, limits)`，返回 `(qA, qW)`，JVM 可测 | P0 之后的握持输入探针（手位姿是否可得） |
| `tablet/PortholeEditorHost.kt` | **修改**：组装（一行注册 + 把眼高喂给 `TelescopeMountScale`） | — |

**安装组合的硬约束**：`s` 是**一个值**同时决定四样（整机 / 转轴高 / 窗心高 / `r`、`R`、`sag`），
必须**原子重算**；不能出现"望远镜缩了、窗没缩"的中间态（§5.2）。

### S4 · 载体（目镜像面先做，控制屏作为退路）

> **落地现状（2026-12-02）**：只落了合成求值那条路（`TelescopeSkySampler` → `TelescopeImageRig`），
> `TelescopeCaptureRig`（真捕获）一行未写。理由与切换点见
> [`docs/changes/2026-12-02-telescope-lock-and-crosshair.md`](../changes/2026-12-02-telescope-lock-and-crosshair.md) §2.6
> （同 `gpu-dual-path` 的两版划分：模拟器版 = CPU 求值，真机 GPU 版 = 真捕获）。
>
> **P0 通过后的原口径**：像面盘的贴图**优先**来自 `SceneCaptureComponent`（真实捕获，主路），
> `TelescopeSkySampler` 合成的 `TelescopeFrame` 作为退路（同一材质接口，换贴图来源而已）。
> 两条路共用 `TelescopeImageRig`，只在组合根选一次（`gpu-dual-path` 的同型做法）。

| 文件 | 动作 |
| --- | --- |
| `telescope/adapter/TelescopeImageRig.kt` | **新增**：像面盘 rig（盘径 0.10 m、眼距 0.20 m，§5.3）；主路把 `setColorRenderTarget` 的贴图喂给它，退路喂 `TelescopeSkySampler` 生成的贴图 |
| `telescope/adapter/TelescopeCaptureRig.kt` | **新增**：一台捕获实体（局部 +Z = 视向 ⇒ 必须从场景 −Z 前向转 180°）+ `setPerspectiveCameraParameters(F, 1, 0.01, far)` + `addEntityToRenderList`；组件**先挂实体再设贴图**（KB §7.7 F4） |
| 第二个 `RenderTierPump` 实例 | **接线**（不新增类）：宿主 = 像面 rig，`approachRate` / `halfAngleGrowthRate` 恒填 0，封顶 `PROXY` |

判据：P6 的层级序列可复现（光点 → 光斑 → 贴片 → 低模），`SHELL` / `WORLD` 一次都不建。

### S5 · 合成视野求值（纯函数 + 一个生成器）

| 文件 | 动作 | 说明 |
| --- | --- | --- |
| `universe/ProceduralStarFill.kt` | **新增**：密度场 = `GalaxySkyRadianceSource`，身份 = `VirtualDesignation.star`，种子 = **天区格 key** | 放 `universe` 而不是 `telescope`：它是宇宙数据，望远镜只是消费者 |
| `telescope/TelescopeSkySampler.kt` | **新增**：`sample(θ, F, catalogs, childrenOf) → TelescopeFrame`，实现 §5.3 的"`d_v` 处锥里有什么" | 纯函数，可 JVM 测三种情形 |
| 底盘退化 | **修改**：按 P9 量出的阈值决定 `θ_img` 超过多少不画底盘 | §11-13 |
| 读数 | **修改**：`m_lim` 截顶、衍射极限、`(id, recipeVersion)`、真实数据边界 | §11-10 |

### S6 · 锁定与星图联动（**2026-12-02 已落地**）

| 文件 | 动作 |
| --- | --- |
| `telescope/TelescopeLock.kt` | **新增**（已落地）：纯函数，给定 `θ` + `F` + 目录 + `childrenOf`，给"该锁谁"的优先级（§5.8） |
| `tablet/PortholeEditorHost.kt` | **修改**（已落地）：`addWarpTargets` 展开 + `FlightSession.lockTarget`；锁定后在星图上高亮同一个目标 |

判据：望远镜锁的目标与星图锁的目标落到同一个 `WarpTarget.id`（不是"看起来一样"）。

落地时的两条修正（见 [`docs/changes/2026-12-02-telescope-lock-and-crosshair.md`](../changes/2026-12-02-telescope-lock-and-crosshair.md)）：

1. 准星锥定为 `F/2` 夹 **0.02°–8°**（`TelescopeLock.crosshairConeDegrees`）；
2. 上层结构**不走** `WarpTargeting.acquire`（它带 60° 兜底，实测在 3° 档锁到了 59.05° 外的目标），改走新增的 `acquireWithin`（单级锥）。

### S7 · （可选，不在本轮范围）已观测清单

只记 `(id, recipeVersion)`；**落盘位置另定**（§5.7 末段）。

---

## 8. 接线树与组合根（防止"接线时才发现层级搞错"）

```
Stage（原点 = 会话开始时的玩家脚下，Y 向上，−Z 为正前）
└── RoomRoot（房间网格 / 墙面）
    └── TelescopeAssembly            ← scale = s（§5.2）；只承载房间摆放朝向，**方位角写在 YawJoint 上**
        ├── TelescopeRigged（telescope_rigged_v5.glb，local = 0；**路线 A**）
        │   ├── Base             网格：三脚架 / 立柱 / 控制盒 / 连杆承窝（不动）
        │   ├── YawJoint         空节点，local = (0, 1.215, 0)，rotation = Quat(+Y, ψ)
        │   │   ├── Fork         网格：方位转台 / 叉座 / 叉臂 / 轴承（随 ψ 转）
        │   │   └── PitchJoint   空节点，local = (0, 0.240, 0)，rotation = Quat(+X, φ)
        │   │       └── Tube     网格：镜筒（原点 = 俯仰轴，local = 0）
        │   │                   └── EyepieceAnchor（不可见空实体，`local = (0, 0.147, 0)` ≈ 目镜眼杯）
        │   │                       └── ImageRig（像面盘：直径 0.10 m，垂直于目镜轴，距眼杯 0.20 m 朝观察者）
        │   │                           ├── StarMesh（512² 星点，按档建一次）
        │   │                           ├── Reticle（准星，屏幕空间固定）
        │   │                           └── Readout（读数面 / 或走载体 B 的 AttachmentPanel）
        │   └── ScreenArmJoint   空节点，local = (0.0925, 1.105, 0.015)，rotation = qA（锥角 ≤ 20°）
        │       ├── Arm          网格：连杆（根部球 + 梁 + 腕球，local = 0）
        │       └── ScreenWristJoint  空节点，local = (0.2051, 0.0140, 0.2051)，rotation = qW（≤ 30°）
        │           └── Screen   网格：控制屏（原点 = 腕球心，local = 0，**节点带 R0**）
        │   路线 B（拆件，二选一）：按 §2.6 的拼装表建同名节点，
        │   Screen 的 R0 由代码写（整机里资产已带）
        └── 关节夹紧：φ ∈ [−0.873, +1.222] rad；qA 旋转角 ≤ 20°；qW 旋转角 ≤ 30°；ψ 软限位待定
```

> 注意 `ScreenArmJoint` 在整机里是**根的子节点**（不是 `Base` 的子节点）。因为 `Base` 静止且不动，
> 两者等价；但若将来给 `Base` 写变换（例如整机搬动），必须改成挂在 `Base` 下，否则连杆不跟。

**组合根只允许改这几处**（`tablet/PortholeEditorHost.kt`）：

1. 注册（一行）：`telescope = TelescopeAssembly(...)`；
2. 每帧回调里在**既有顺序**中插一行 `telescope.update(dt, hmdPose, input, handPose)`；
3. 眼高变化（`HmdPoseSource` 首次拿到真实值时）→ `telescope.onEyeHeightChanged(h)`；
4. 调试指令分发加一个 `when` 分支（只在 S0 与后续调试期需要）。

**禁止**：在渲染循环里写 `if (telescopeActive) { … }` 包住既有逻辑；在领域层 `import com.pico.spatial.*`；
让望远镜直接持有 `FlightSession`（应通过组合根转发）。

---

## 9. 测试与验证手册（判据、命令、日志关键字）

### 9.1 JVM（不需要模拟器）

```powershell
# 全量单测（基线写在最近一份交接文档里，不要在本文硬编码）
.\gradlew.bat :app:testDebugUnitTest
```

判据：**退出码 0**；失败即停，不许"先跳过"。

### 9.2 模拟器（S3 之后）

```powershell
# 起模拟器与环境见知识库
# docs/knowledge-base/pico-emulator/02-environment.md
```

**每个阶段的最小冒烟**：

| 阶段 | 看什么 | 判据 |
| --- | --- | --- |
| S0 | 探针实体是否出现、层级序列是否推进 | 日志 `TELESCOPE-PROBE:` 行 + 截图（用 `emulator-screenshot` 技能） |
| S3 | 六份 GLB 是否同尺度、朝向对不对、四个关节写变换有没有出画、俯仰夹紧有没有生效 | 目镜在观察者前上方；屏面朝站位（法线 `(−0.191, +0.391, +0.900)`）；方位 / 俯仰各转一次都能看见；俯仰到 −50° / +70° 停住 |
| S3 | **握屏调节**：抓屏幕、移动、旋转、松手 | 腕球心到根部球心的距离**每帧都是 0.2904 m**（容差 1 mm）；截图连拍：屏幕沿球面走、连杆跟着摆；拉到锥角上限后停住不穿模；旋转到 30° 后停住；松手不回位 |
| S3 | 球冠是否真的鼓出来、边缘是否贴墙 | 侧视截图：玻璃顶点比窗缘凸出 `sag`（0.15–0.18 m） |
| S4 | 像面盘是否只在目镜处、不出现窗框 / 房间 | 截图里盘面全是星空 / 天体，**没有**窗框 |
| S5 | 换档时星点是否连续、有没有硬切 | 连拍（`emulator-screenshot` 技能）：换档前后星点位置连续，只有大小 / 模糊变化 |
| S6 | 锁定后星图是否同一个 id | 日志 `TELESCOPE: 已锁定 … id=<X>` 的 `<X>` 与星图选中行一致；**且角距 ≤ 准星锥**（`telescope status` 不含锁定状态，判据只认日志） |

**取证纪律**（技能里的硬规矩，别省）：

- 截图用 `.cursor/skills/emulator-screenshot/SKILL.md`（连拍筛帧、A/B 求差、ASCII 预览、全黑全白判定）。
- 出舱取证：**先 `avatar travel` 离开飞船 ≥15 m，再 `surface world ship off`**。
- 录像用 `.cursor/skills/emulator-video/SKILL.md`；**没有开发人员明确要求时，AI 不得读取 / 解码 / 抽帧 / 分析视频**。

### 9.3 关键日志关键字（**已按实现定稿，2026-12-02**）

> 下表是 `rg` 实际能命中的名字。计划早期拟的 `TELESCOPE-STEP` / `TELESCOPE-READOUT` / `TELESCOPE-LOCK`
> **没有单独建前缀**：换档、读数、锁定分别落在 `TELESCOPE-VIEW` / `TELESCOPE-IMAGE` / `TELESCOPE`（宿主 Tag）。

| 关键字 | 何时打 | 内容 |
| --- | --- | --- |
| `TELESCOPE-MOUNT:` | 装配 / 眼高变化时 | `s`、眼高、`usedDefault`、转轴高、窗心高、`d`、`r`、`R`、`sag` |
| `TELESCOPE-INSTALL:` | 六份 GLB 逐件加载 | 每件是否挂上、关节是否就位、缺失的件名 |
| `TELESCOPE-POINT:` | `φ` 真正写入时（HOLD 时不打，避免刷屏） | `θ` / `φ` / `Δ` / 状态 |
| `TELESCOPE-VIEW:` | 换档 / 调试注入 / 建好时 | `F` 前→后、`M`、`d_v`、重建耗时、调试指令回执 |
| `TELESCOPE-SCREEN:` | 抓取 / 松开 / 触到限位时（**不是每帧**） | `grab` / `release`、`u`、锥角、`qW` 角、是否被夹、`|W−A|` 自检值 |
| `TELESCOPE-IMAGE:` | 像面挂载成功 / 挂载与重建失败时 | 盘半径、眼距、失败原因（**正常帧不打日志**） |
| `TELESCOPE:`（宿主 Tag `ST-EDITOR-HOST`） | 安装完成 / 安装失败 / 目镜前扣扳机 → 锁定回执 | `id`、`name`、`kind`、角距、`viaSystemBody` |

> **读数不进日志**：`F` / `″/px` / Airy px / `m_lim` / 可达层级 / 星点数由 `telescope status` 按需打一行
> （`TelescopeAssemblyRig.describe()`）。10 Hz 打日志会淹没上面这些只出现一次的关键行。

---

## 10. 记账与文档义务（按规则，不做就是欠账）

| 动作 | 必须同时做 |
| --- | --- |
| 新增 / 删除 `.kt` 文件 | 任务表里加一条 `维护索引：…`；本轮最后一步跑 `python tools/index/build_index.py --check`（**退出码 0**） |
| 新增一级包 `com/spacetraveler/telescope/` | `docs/index/modules.md` 加一行 |
| 改设计 / 需求（不是修 bug） | 写 `docs/changes/YYYY-MM-DD-<主题>.md`（模板见规则），并更新 `docs/changes/README.md` 索引 |
| 发现 / 修复缺陷 | 先查 `docs/bugs/README.md`；旧 bug 复现要在「复现历史」追加"上次为何没拦住"；新 bug 建 `BUG-XXXX` 并更新索引表 |
| 得出平台事实（模拟器 / SDK） | 回写 `docs/knowledge-base/`，项目文档只留指针 |
| 改了名词 | 先改 `docs/glossary.md`，再改正文 |

**本轮（方案轮）不做任何代码改动** ⇒ `docs/index/` 无需重生成（`docs/**/*.md` 不在索引覆盖范围内）。

---

## 11. 未决参数（开工前要拍板；每条给了建议默认值）

| # | 问题 | 阻塞 | 建议默认 | 理由 |
| --- | --- | --- | --- | --- |
| 2 | 指向半角 θ 取多少 | S3 窗半径 | **±25°**（设计点 S1） | `d ≈ 0.64–0.68` 时 `r ≈ 0.40–0.50`，离 0.60 上限有 10–20 cm 余量；`±30°` 要 `d ≤ 0.849`（`d = 0.73` 时余量 6.9 cm，`d = 0.80` 时只剩 2.8 cm），高个子那档会贴边 |
| 3 | 是否允许 `r > 0.60` | S3 | **不允许** | `PortholeShapeLimits` 是单一来源；破例会让"玩家能拉的尺寸"与"望远镜要的尺寸"两套 |
| 4 | 复用现有 6 扇窗之一，还是新增第 7 扇 | S3 | **新增第 7 扇（专用）** | 复用会让"玩家自己开的窗"被望远镜的球冠锁死参数；模拟器 Portal 预算是 6 对，第 7 扇要先过 P1 |
| 10 | 补点的"诚实边界"怎么呈现 | S5 读数 | **读数标注"程序化补点"** | 不标注 = 把生成物当观测数据，违反原则 1 |
| 11 | 望远镜 `s` 由谁定 | S3 | **读眼高（主） + 手动微调（次）** | 读眼高是默认正确值；手动微调用来覆盖"玩家蹲下 / 坐姿"这类临时姿态，微调不写回 |
| 13 | 底盘退化阈值 | S5 | **等 P9 量出来** | 现在给数就是猜 |
| 15 | 0.5° 死区是否保留 | **S1（改接口形态）** | **保留** | 5 mm 级位移不可辨（§5.5 表 E）；去掉会让 0.01° 档完全不可用 |
| 16 | 屏幕握持的限位出厂值 | S3（改常量） | **连杆 20° / 腕部 30°** | 组合行程实测最坏埋点 2 个（阈值 ≤4）；要放宽必须先重跑 `--check-joints` |
| 17 | 松手后是否回弹 / 吸附到默认姿态 | S3 | **不回弹、不吸附** | 用户原话"模拟物理上用户调节"；真实支架不会自己转回去 |
| 18 | 方位轴是否加软限位 | S3 | **先不加**，只保证几何不打架 | 绕到 180° 屏幕会挡在观测者与目镜之间；等有试玩反馈再定 |

> **15 号必须在 S1 之前定**；2 / 3 / 4 / 11 / 16 / 17 在 S3 之前定；10 / 13 / 18 在 S5 之前定。

### 11.1 2026-12-02 修订（用户口径："舷窗半径扩大 1 倍左右"）

| # | 原拍板 | 现行口径 | 依据 |
| --- | --- | --- | --- |
| 2 | ±25° | **±46°** | 用户 2026-12-02 反馈"舷窗看起来太小"。默认眼高（`s≈0.936`、`d≈0.685`）下 `r = 0.838 m`（直径 1.68 m），是原 0.418 m 的 **2.0×**；`a = 50.7°`、`sag = 0.397 m`。软限位 `θ_max` 随之从 33.6° 升到 54.2° |
| 3 | 不允许 `r > 0.60` | **望远镜专用窗放宽到 1.10 m**，编辑器图元上限**仍是 0.60 m** | 望远镜这扇窗不进 `PortholeRegistry`（§11-4 第 7 扇专用），玩家改不了它，所以按物理上限（不碰地 / 不超天花板 / 不出墙）判。两条常量分开：`TelescopeApertureGeometry.MAX_RIM_RADIUS_M = 0.60`（编辑器）与 `TELESCOPE_RIM_RADIUS_LIMIT_M = 1.10`（专用窗） |

**没有做的（明确留账）**：
- "物镜贴住球面"**不可达**：贴合要求 `R = 镜筒前伸 = 0.655 m`，而球面必然 `R > r`。`r = 0.84` 之后物镜到球面间隙是 0.43 m（原 0.15 m）。原因与算式见 `docs/changes/2026-12-02-telescope-porthole-diameter-doubled.md` §2。整机也无法再向墙前移：`d` 已经是"镜筒前伸 + 3 cm 净空"的下限。
- 球冠网格分段改为**按几何尺寸自适应**（`sphericalCapTessellation`），旧口径仍得 48/12，翻倍口径得 96/20。

---

## 12. 不要做（这些都是踩过的坑或会直接违规）

1. ❌ **把窗框当视场光栏**（§5.1）—— 会得出"要 1.26 m 窗、做不到"的错误结论。
2. ❌ **把 2.84 m 当设计前提** —— 实机眼高 ≈1.6 m，2.84 是模拟器视点平移后的读数（KB C34 / C51）。
3. ❌ **只缩望远镜、不缩舷窗** —— "球心在转轴上"失效，最高身高那档光锥会压到窗框。
4. ❌ 在望远镜里**直连** `ProceduralUniverse.galaxiesOf` / `systemsOf` —— 关掉虚拟天体后照样能钻进去，
   玩家会看到"星图说没有、望远镜说有"的两套宇宙。
5. ❌ **改 `SYSTEMS_PER_GALAXY` 默认值 / `GALAXY_MEMBER_ANGULAR_RADIUS_DEG`** ——
   前者改跃迁目标表规模，后者让所有成员位置漂走。
6. ❌ **存 seed** —— 它是 `fnv1a64(id)` 的纯函数；要记账就记 `(id, recipeVersion)`。
7. ❌ **用 `when (fieldDegrees) { … }` 的内容表实现放大** —— 放大是虚拟相机前移（§5.3）。
8. ❌ **空放大段画更细的星点** —— 那是伪造观感（`first-principles.mdc` §三）。
9. ❌ **用 `delay()` / 摆位 / 传送让流程走通** —— 望远镜的"靠近"只能是连续推进。
10. ❌ **在领域层 `import com.pico.spatial.*`**，或在渲染循环里散布 `if (gpu)`。
11. ❌ **把 `AttachmentPanel` 当世界贴图** —— 它是 dp 的 2D 面板（`StarMapPanelRegistration.kt:43`）。
12. ❌ **把五份 GLB 各自缩放** —— 五份共用一套世界尺度，`scale` 只写在 `TelescopeAssembly` 一层。
13. ❌ **顺手开始下一项开发** —— 本文是方案轮，S0 之前还有 §11 的口径要拍板。
14. ❌ **自动对准 / 自动回位 / 自动跟方位轴** —— 屏幕与连杆是玩家手动调的（§5.9）；
    写"每帧把屏幕摆到眼前"或"松手回弹"都违反用户 2026-12-02 的口径。
15. ❌ **给腕球心写 `setLocalPosition`** —— 位置由连杆方向决定；写位置会让"长度不变"失效。
16. ❌ **把 20° / 30° 限位做进网格** —— 用户要求程序判断；做进几何会让资产与代码各说一套。
17. ❌ **拆件路线忘乘 `R0`** —— 屏会朝墙（差 154°），看起来像"模型做反了"。

---

## 13. 人工核对清单（接续会话在动第一行代码前逐条打勾）

```
[ ] 能说出六份 GLB 的工程内路径、各自原点、包围盒（rigged / base / fork / tube / arm / screen）
[ ] 知道四个关节的名字与轴心：YawJoint (0,1.215,0) 绕 +Y、PitchJoint（世界 1.455）绕 +X、
    ScreenArmJoint (0.0925,1.105,0.015) 任意轴、ScreenWristJoint（世界 0.2976,1.119,0.2201）任意轴
[ ] 知道镜筒原点 = 俯仰轴心（所以位置恒 0），叉架原点 = 方位轴心
[ ] 知道俯仰必须夹在 −50°…+70°（−0.873…+1.222 rad）
[ ] 知道目镜朝 +Y（不是沿筒轴），屏底面中心 (0.3024, 1.174, 0.1971)（腕球心上方 60 mm）
[ ] 知道连杆挂在 Base、不在 YawJoint 下；连杆方向 u0 = (0.7063, 0.0482, 0.7063)
[ ] 知道屏幕的可见朝向 = qA·qW·R0，R0 = RotY(168°)·RotX(23°)，整机里挂在 Screen 节点上
[ ] 知道能写出握屏反解：u = clampToCone(normalize(W* − A), u0, 20°)、qA = fromUnitVectors(u0, u)、
    qW = clampRotation(qA⁻¹·Q*, 30°)，且**不写位置**
[ ] 知道腕球心到根部球心恒为 0.2904 m（拓扑保证，不是积分出来的）
[ ] 能写出 r = d·tan(θ + asin(ρ/R))、R = d/cos a、sag = R − d
[ ] 知道窗半径硬上限 0.60 m，θ=30° 要求 d < 0.745
[ ] 能写出 s = (眼高 − 0.10)/1.600，且知道 s 一变窗必须原子重算
[ ] 知道放大 = 虚拟相机前移 d_v = (d + 0.147)/M（M = 1 时在目镜处），以及三种求值情形
[ ] 知道 0.1° 是衍射极限（0.703″/px vs 0.728″），0.01° 是空放大上限（Airy 10.4 px）
[ ] 知道死区 0.5° 对应前端位移 4.8–6.2 mm（不可辨）
[ ] 知道可达层级只有 childrenOf / isDockingTerminal 一处判据
[ ] 知道不存 seed、只记 (id, PROCEDURAL_RECIPE_VERSION)
[ ] 知道本轮零代码改动，S0 是第一个动作
```

---

## 14. 修订记录

| 日期 | 改了什么 | 触发 |
| --- | --- | --- |
| 2026-11-30（第一版） | 首版：结案 `count = 64` 与 `PROCEDURAL_RECIPE_VERSION = 1`；分 S0–S7 | 用户："按照你的建议分析并定开发方案" |
| 2026-11-30（本版） | **重写为自包含施工图**：新增 §0 五分钟导读、§1 术语表、§2 资产全量速查（路径 / 尺寸 / 原点 / 关节 / 俯仰 / 屏幕 / 加载片段 / 重建命令）、§3–§4 现有代码地图（文件 + 行号 + 真实签名）、§5 全部公式与表 A′/B/C/D/E、§6 一帧数据流、§8 接线树、§9 测试与日志关键字、§13 人工核对清单；把"引用研究稿章节"改成"结论直接写在这里 + 章节号可查" | 用户："文档整理和交接内容太粗糙了……包括天文望远镜的模型文件位置都未写明，重新详细编写方案和交接" |
| 2026-12-02（v3 同步） | 资产从**三份**改成**四份拆件 + 一份带关节整机**：新增 `YawJoint`（方位，(0,1.215,0) 绕 +Y）/ `PitchJoint`（俯仰，世界 1.455 绕 +X）节点层级；悬臂改为水平面内朝 **+Z（目镜一侧）** 偏 45°、末端 **竖柱顶屏底面**（压住显示区 0 个顶点）；俯仰区间 −40…+70 → **−50…+70**，整机高 1.600 → **1.602**，屏幕挂点 (0.318,1.150,0.055) → **(0.2876,1.100,0.2201)**（屏底面中心）且姿态改为写死常量（不再实时对准）；§2 / §5.2 / §8 / §13 全部同步 | 用户 2026-12-02 截图反馈「连接杆穿模」+「镜筒上下转 / 镜筒连同底座左右转」+「偏折方向应朝目镜」 |
| 2026-12-02（v4 + 握屏交互） | 资产改成**五份拆件 + 一份带关节整机**：连杆从"焊死悬臂"拆成 `ScreenArmJoint`（根部球 (0.0925,1.105,0.015)）+ `ScreenWristJoint`（腕球，相对 `(0.2051,0.0140,0.2051)`）；屏幕经 60 mm 短杆挂在腕球上方；新增 **§2.6 拼装与摆放**（父子表 + 六步 + 自检）与 **§5.9 屏幕/连杆手动调节**（握持刚体偏移、球面约束、`qA` / `qW` 反解、20°/30° 程序限位）；§0.2 / §1.1 / §2.1–2.5 / §6 / §8 / §9 / §11–§13 同步；修掉整机 GLB 里屏幕静止姿态缺失（法线差 154°） | 用户 2026-12-02「屏幕/连杆的转动都是玩家手动的」「握持屏幕…连杆长度限制移动范围…屏幕与连杆连接点作为姿态旋转中心」 |

