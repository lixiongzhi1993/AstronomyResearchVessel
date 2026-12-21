# 3D 资产索引（地表飞行器 / 传送门门框 / 天文望远镜 / 传送出口台 / 水晶钟）

> **署名义务去哪查**：所有需要声明的素材（CC BY / CC BY-SA）与逐字声明文本汇总在
> [`docs/asset-attribution.md`](../../../../docs/asset-attribution.md)，本文件不重复。

本文件只解决一件事：**要知道文件在哪、加载哪个、朝向和尺度是多少时看这里**。
每个资产的完整来历（提示词、额度、取舍、已知缺陷）在同目录 `SOURCE.md`，本文件不复述。

> 不在这几件之内的资产（飞行摇杆 / 中央仪表台 / 速度推杆 / 托盘线框）以
> [`cockpit/SOURCE.md`](cockpit/SOURCE.md) 为准：推杆与摇杆已换成为程序化 v3（真实米、底面中心、
> 带节点关节），**不要再套** [`docs/plans/2026-11-30-pending-model-deployment.md`](../../../../docs/plans/2026-11-30-pending-model-deployment.md)
> 里 Tripo 版的导入缩放。

| | 地表低空飞行器 | 矩形传送门门框 | 天文望远镜（**五份拆件 + 一份带关节整机**） |
| --- | --- | --- | --- |
| **工程内路径（加载这些）** | `app/src/main/assets/vehicle/hover_lowalt_v1.glb` | `app/src/main/assets/portal/portal_frame_slim_v1.glb` | 整机（**推荐**）`telescope/telescope_rigged_v5.glb`<br>拆件：底座 `telescope/telescope_base_v5.glb`<br>叉架 `telescope/telescope_fork_v5.glb`<br>镜筒 `telescope/telescope_tube_v5.glb`<br>连杆 `telescope/telescope_arm_v5.glb`<br>屏幕 `telescope/telescope_screen_v5.glb` |
| 文件大小 | 243,508 B（238 KB） | 944,172 B（922 KB） | 整机 606,852 B；拆件 247,044 + 217,396 + 296,644 + 205,172 + 210,488 B |
| sha256 前 16 位 | `fb22291cc9a18312` | `077c4823feec363a` | `1ec238ab42ae8e35`（整机）<br>`686e2cbdd9656fb3` / `c5a2081d95808bf8` / `fa1cb4956712e40b` / `87d5719ec7a1afb8` / `a2f7f55679a4c975` |
| **源资产** | Tripo：`tools/tripo3d/out/vehicle/hover_lowalt/v2.glb` | Tripo：`tools/tripo3d/out/portal/portal_frame_slim/v1_sym_fitted.glb` | **程序化**：`tools/asset/out/telescope/telescope_{base,fork,tube,arm,screen,rigged}_v5.glb`（`tools/asset/build_telescope.py`） |
| 三角面 / 材质 | 7,120 / 1 | 7,968 / 1 | 拆件合计 3,570 面 / 各 1 材质；整机 3,570 面 / 5 材质 |
| 贴图 | 1×1024²（底色 JPEG） | 2×1024²（底色 JPEG + 自发光） | 各 1×1024²（底色；屏幕那份多一张自发光） |
| 包围盒（X 宽 × Y 高 × Z 长/厚） | **4.600 × 2.564 × 4.600 m** | **1.700 × 2.200 × 0.300 m** | 整机 **0.846 × 1.602 × 1.391 m**<br>底座 **0.846 × 1.215 × 0.744 m**<br>叉架 **0.370 × 0.305 × 0.160 m**<br>镜筒 **0.274 × 0.246 × 1.391 m**<br>连杆 **0.236 × 0.045 × 0.236 m**<br>屏幕 **0.235 × 0.200 × 0.044 m**（含 60 mm 短杆） |
| 朝向 | 机头 **−Z**、+Y 向上、底面 `y=0`、水平居中 | 正面 **−Z**、+Y 向上、底面 `y=0`、X/Z 居中 | 镜筒前端 **−Z**、+Y 向上；底座底面 `y=0`；屏面法线 `(−0.191, +0.391, +0.900)`（朝观测者一侧） |
| 额外旋转 | **不需要**（导入直接用） | **不需要**（导入直接用） | 底座 / 叉架 / 镜筒 / 连杆：**不需要**（静止旋转 = 单位阵，初始朝向在网格里）。**屏幕**：整机里已挂在 `Screen` 节点上；拆件路线要在屏幕实体上写 `R0 = RotY(+168°) · RotX(+23°)`（详见下节） |
| 详细说明 | [`vehicle/SOURCE.md`](vehicle/SOURCE.md) | [`portal/SOURCE.md`](portal/SOURCE.md) | [`telescope/SOURCE.md`](telescope/SOURCE.md) |

## 地表传送出口台（`portal/teleport_pad_v1.glb`）

出舱后脚下那块**1 m 见方**的传送出口台，与上面的矩形门框无关，单独一件。

| 项 | 值 |
| --- | --- |
| 工程内路径 | `app/src/main/assets/portal/teleport_pad_v1.glb` |
| 文件大小 / sha256 前 16 位 | 671,096 B / `0322e000336258a1` |
| 源资产 | `docs/传送出口.glb`（Sketchfab 原样下载，CC BY 4.0） |
| 面数 / 材质 | 2,801 面 / 9 材质 |
| 包围盒（X 宽 × Y 高 × Z 深） | **1.000 × 0.1659 × 0.9776 m**，水平最大半径 **0.506 m** |
| 朝向 | **不需要**额外旋转；底面 `y = 0`、X/Z 居中 |
| 加载者 | `EgressHatchRig`（`PortholeEditorHost.ensureEgressPadModel`），仅降落后出现、起飞即隐藏 |
| 署名 / 许可 | **DevPoly3D, CC BY 4.0** —— 逐字文本见 [`docs/asset-attribution.md`](../../../../docs/asset-attribution.md) §1.1 P / §2.1 |
| 详细说明 | [`portal/SOURCE.md`](portal/SOURCE.md) 的"地表传送出口台"一节 |

## 载入前必须知道的三件事

1. **尺寸按真实米写死，别再缩放去"凑"**：飞行器最长水平轴 **4.6 m**（长宽比 1:1，翼展也是 4.6 m，
   比当初三视图参考的 2.35 m 宽一倍）。要塞进普通车库 / 门洞，把 `manifest` 里
   `spatial.scale` 乘 0.52（⇒ 2.4 m 见方），**几何不用重做**。
2. **传送门门洞净宽 1.190 m**（侧梁 0.255 m），但门槛有 **0.124 m** —— 走进去要抬脚。
   飞行器缩到 2.4 m 见方后**仍然穿不过这个门洞**，要同时用就再缩或换标准版。
3. **接线状态**：望远镜已接（`TelescopeMountRig` / `TelescopeImageRig` / `TelescopeAssemblyRig`），
   飞行器与门框仍无 Kotlin 加载。引擎内观感以各目录 `SOURCE.md` 的档位为准。

## 天文望远镜：拆件不是"五个资产"，是一套

整机、底座、叉架、镜筒、连杆、屏幕**共用同一套世界朝向与尺度**，拆开是为了「能转」「能换贴图」
「能只加载一部分」。**两条路线任选其一，不要同时加载**：

| 路线 | 加载什么 | 怎么让它转 |
| --- | --- | --- |
| **整机 + 关节**（推荐） | `telescope_rigged_v5.glb` | 按节点名找 `YawJoint` / `PitchJoint` / `ScreenArmJoint` / `ScreenWristJoint`，写它们的 `TransformComponent` |
| 拆件 | 五份各一个实体 | 各自的原点就是轴心（底座不动，叉架转方位，镜筒转俯仰且是叉架的子节点；连杆挂在球心、屏幕挂在腕球心） |

| 项 | 值 |
| --- | --- |
| 方位（yaw）轴 | 世界 / 本地 **+Y**，原点 `(0.000, 1.215, 0.000)`（立柱顶面中心） |
| 方位轴带谁 | 方位转台 + 叉座 + 两根叉臂 + 轴承 + 镜筒；**连杆、屏幕与三脚架不动** |
| 俯仰（pitch）轴 | 本地 **+X**，原点 `(0.000, 1.455, 0.000)`（两根轴承销的连线）；正角 = 抬头 |
| 镜筒原点 | **已经烘到俯仰轴** ⇒ 挂上去写 `position = 0`（拆件路线里是它在 `YawJoint` 的位置 `(0, 0.240, 0)`） |
| 目镜朝向（镜筒本地） | **+Y，垂直镜筒朝上**（90° 天顶镜构造，观测者低头看） |
| 目镜观察孔（v5） | 内径 **r = 0.018 m**（Ø36 mm），孔深 60 mm，内衬法线朝孔内；运行时像面盘半径 ≤ 0.018 m，挂在眼杯内 |
| 实测俯仰区间 | **−50° … +70°**（几何判据；+80° 起尾部扫进立柱、−60° 起前端扫到叉架基座。判据已把**屏幕**算进障碍物） |
| 连杆根部球关节 | 原点 `(0.0925, 1.105, 0.015)`（控制盒 +X 面外的承窝球心），**静止旋转 = 单位阵**；写任意轴旋转 = 绕球心摆，带起 `Arm` + 腕关节 + 屏幕 |
| 连杆锥形行程 | **半角 20°**（实测上界 35°，最坏方位是朝控制盒的 60° 一侧；其余方位 45°–60°）。20° 是出厂夹紧值 |
| 连杆长度 | **0.290 m，常量**：两个球关节只在原地转，球心距由 `ARM_LENGTH_M` 固定，几何上不会伸缩 |
| 屏幕腕关节 | 原点 `(0.2976, 1.119, 0.2201)`（连杆末端球心），**静止旋转 = 单位阵**；写任意轴旋转 = 绕腕球心翻转 |
| 屏幕旋转行程 | **半角 30°（任意轴）**（单轴实测上界 55°，四元数任意轴合成到 30° 时自动扫掠判据最大埋点 2 个 ≤ 阈值 4，PASS） |
| 屏幕姿态 | 静止时法线 ≈ `(−0.191, +0.391, +0.900)`（"绕 Y +168° 再本地 X +23°"）。整机里这组旋转挂在 **`Screen` 网格节点**上（关节仍是单位阵）；拆件路线要自己写在屏幕实体上 |
| 屏幕挂点（世界米） | `(0.3024, 1.174, 0.1971)` = **屏底面中心**，在腕球心上方 **60 mm**（短杆 `SCREEN_STALK_M`） |

**为什么屏幕底下要垫 60 mm 短杆**：屏底边到腕球心一旦小于短杆长度，屏绕腕球随便一转，
底边框就会扫到连杆顶面（实测 8 mm 座直接压屏时，腕关节只能转 6°）。60 mm 短杆把屏体抬离梁顶，
`screen_clip_report` 在 **±30° 两端各 26 个姿态**下量到"压住显示区 0 个顶点、埋进屏体 0.0 mm"。

**没有蒙皮骨架、没有 `skins`、没有 `animations`** —— 这是刻意的：
[ADR-0014](../../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3
规定机械刚性关节用 `TransformComponent` 转，不用骨骼；骨骼在运行时写关节变换不出画
（KB `06-api-surface.md` §7.5，模拟器实测）。`*_rigged_*` 这个名字只表示"带关节节点层级"。

### 拼装表（拆件路线照这张表装，整机路线就是它的已拼好版本）

单位米、装配根坐标系 = 底座底面中心、+Y 向上、镜筒前端 −Z。**每个轴心都在它自己那一层的原点**，
所以"转"只是给该节点写旋转，不需要补偏移。

| 节点 / 实体 | 父节点 | 局部平移 | 静止旋转 | 网格 |
| --- | --- | --- | --- | --- |
| `Base` | 装配根 | `(0, 0, 0)` | 单位阵 | `base`（三脚架 / 立柱 / 控制盒 / 承窝） |
| `YawJoint` | 装配根（整机里是根；等价于挂 `Base`，因 `Base` 静止） | `(0, 1.215, 0)` | 单位阵；运行时写 `RotY(ψ)` | —（空节点） |
| `Fork` | `YawJoint` | `(0, 0, 0)` | 单位阵 | `fork` |
| `PitchJoint` | `YawJoint` | `(0, 0.240, 0)` | 单位阵；运行时写 `RotX(φ)` | —（空节点） |
| `Tube` | `PitchJoint` | `(0, 0, 0)` | 单位阵 | `tube` |
| `ScreenArmJoint` | 装配根（等价挂 `Base`） | `(0.0925, 1.105, 0.015)` | 单位阵；运行时写 `qA` | —（空节点） |
| `Arm` | `ScreenArmJoint` | `(0, 0, 0)` | 单位阵（45° 方向已烘进网格） | `arm` |
| `ScreenWristJoint` | `ScreenArmJoint` | `(0.2051, 0.0140, 0.2051)` | 单位阵；运行时写 `qW` | —（空节点） |
| `Screen` | `ScreenWristJoint` | `(0, 0, 0)` | **`R0` = RotY(+168°) · RotX(+23°)**（整机已带；拆件必须写） | `screen`（原件在屏底 +Y 侧，原点 = 腕球心） |

**装的时候别做的四件事**：

1. ❌ 把 `ScreenWristJoint` 的局部平移改成 `(0, 0.290, 0)` —— 连杆朝 **+Z 偏 45°**，不是笔直向上；
   数值以本表为准（`腕球心 − 根部球心`，模长 0.2904 m）。
2. ❌ 把连杆挂到 `YawJoint` 下 —— 方位轴一转，连杆根部球就会从控制盒承窝里拔出来
   （实测 yaw 15°–345° 会立刻与静止的控制盒相撞；见 `telescope/SOURCE.md`）。
3. ❌ 给五份各自写 `scale` —— 尺度只写在装配根一层（整机与拆件共用一套世界尺度）。
4. ❌ 把 `Screen` 的 `R0` 与运行时的 `qW` 混成一个四元数存起来 —— 两者是**两个层级**：
   屏的可见朝向 = `qA · qW · R0`，`R0` 是资产常量，代码只写 `qA` / `qW`。

**装完自检三条**（不接 SDK 也能做）：镜筒前端朝 −Z；屏面法线 `(−0.191, +0.391, +0.900)`；
腕球心在 `(0.2976, 1.119, 0.2201)`、屏底面中心在 `(0.3024, 1.174, 0.1971)`。

## 水晶套装：校铃（`props/bell`）

与钢琴 / 琵琶同一套水晶光学参数（`transmission 0.68` / `ior 1.55` / 体积吸收 / 清漆 / 轻微薄膜干涉），
参数与坑见 [`docs/changes/2026-12-06-crystal-refraction-instruments.md`](../../../../docs/changes/2026-12-06-crystal-refraction-instruments.md)。

> 选型记录：最初误取了 3DAssets.dev 的「Chapel Bell」，用户 2026-12-08 指正为
> 带黑色高柄的黄铜校铃（Mint「Brass School Hand Bell」），已替换并删掉旧文件。

| 项 | 值 |
| --- | --- |
| 工程内路径（加载这个） | `app/src/main/assets/props/bell/handbell_crystal_v1.glb` |
| 文件大小 / sha256 前 16 位 | 109,792 B（107.2 KB） / `b63e886ef962c812` |
| 三角面 / 网格 / 材质 / 贴图 | **6,000** / 1 / 1 / **0**（原 19,140 面，减面到预算 8,000 的 75%） |
| 包围盒（宽 × 高 × 深） | **0.122 × 0.200 × 0.122 m**（真实校铃尺度：高 20 cm、铃口 12 cm） |
| 朝向 | +Y 向上，底面 `y = 0`，X/Z 居中；原点在铃口中心 |
| 扩展 | 五个 Khronos 材质扩展；**`extensionsRequired` 为空**（可被不认扩展的加载器安全降级） |
| 来源 | Mint「Brass School Hand Bell」CC0 1.0，**AI 生成**（Mint Modeler）→ 焊平 / 减面后水晶化 |
| 详细说明 / 许可原文 | [`props/bell/SOURCE.md`](props/bell/SOURCE.md) |
| 接线状态 | **尚未接线**：没有任何 Kotlin 代码加载它 |

加载：`?path=app/src/main/assets/props/bell/handbell_crystal_v1.glb`（查看器会自动打开折射检验室）。

## 模型查看器里查看（不接线也能看）
```powershell
# 服务已在跑就跳过；脚本会打印访问地址（默认 http://127.0.0.1:8777）
python tools/model-viewer/serve.py

# 打开指定模型（浏览器地址栏直接粘，路径用仓库内相对路径或绝对路径）
#   ?path=app/src/main/assets/vehicle/hover_lowalt_v1.glb
#   ?path=app/src/main/assets/portal/portal_frame_slim_v1.glb
#   ?path=app/src/main/assets/telescope/telescope_rigged_v5.glb   ← 望远镜整机（带关节层级）
```

望远镜的分件怎么看：**整机** `telescope_rigged_v5.glb` 就是拼好的（节点名
`Base` / `YawJoint` / `Fork` / `PitchJoint` / `Tube` / `ScreenArmJoint` / `Arm` /
`ScreenWristJoint` / `Screen`，在查看器里直接改 `YawJoint.rotation.y` /
`PitchJoint.rotation.x` / `ScreenArmJoint.quaternion` / `ScreenWristJoint.quaternion`
就能看四个轴转得对不对）；要单看某一份就加载 `telescope_{base,fork,tube,arm,screen}_v5.glb`。
预览图（软光栅，随脚本重出）：`telescope_preview_sheet.png`（侧 / 后 / 俯 / 等轴四联）、
`telescope_preview_head.png`（关节与目镜特写）、`telescope_preview_screen.png`（连杆—屏幕接头特写）。

## 目录里还有什么（别加载错）

| 路径 | 是什么 | 能不能用 |
| --- | --- | --- |
| `tools/asset/out/vehicle/hover_car/body_v1..v4.glb` | 早期按三视图程序化放样的飞行器，用户判「效果依然很差」 | ❌ 已作废，仅作对照 |
| `tools/tripo3d/out/vehicle/hover_lowalt{2,3}/` | 另两个 Tripo 候选（双吊舱 / 双体舱） | ❌ 未采用 |
| `tools/tripo3d/out/portal/portal_frame/v1_sym_fitted.glb` | 标准门框（净开口只 0.638 m，边框太厚被否） | ⚠️ 备查，**不要往 `assets/` 拷** |
| `tools/asset/out/portal/portal_frame_v1.glb` | 程序化门框，侧面接缝清不掉 | ❌ 已作废 |
| `tools/tripo3d/out/ship/telescope/v1.glb` + `tools/tripo3d/out/telescope/` | 望远镜的 **Tripo 版**（整机 + 拆成两件），支架缺件、叉架不是 U 形、没有屏幕 | ❌ 已作废，**不要往 `assets/` 拷** |
| `tools/tripo3d/out/telescope/telescope_{mount,tube,screen}_v2.glb` | 望远镜 **v2 程序化版**：连接杆与屏幕共面、穿模遮屏，且没有方位轴（叉架与镜筒不能左右转） | ❌ 已被 v3 取代（v2 文件已从仓库删除） |
| `tools/asset/out/telescope/telescope_*_v3.glb` | 望远镜 **v3**：方位轴 + 俯仰轴都对，但**连杆焊死在底座上**，不能摆、屏幕不能翻 | ⚠️ 备查，`assets/` 里已被 v5 取代（v5 = 目镜孔挖通） |
| `tools/asset/out/telescope/telescope_*_v4.glb` | 望远镜 **v4**：两个球关节对了，但**目镜口是实心黑镜片**，没法在里面做观察画面 | ⚠️ 备查，`assets/` 里已被 v5 取代 |

