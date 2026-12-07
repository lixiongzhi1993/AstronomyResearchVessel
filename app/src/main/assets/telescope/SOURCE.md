# 资料来源：`telescope`（天文望远镜：底座 + 叉架 + 镜筒 + 连杆 + 控制屏，五份拆件 + 一份带关节的整机）

- 生成日期：2026-12-02（v5 同日下午 = 目镜口挖通（开口 + 内衬 + 顶圈 + 底封），给"目镜内观察画面"让位；
  v4 同日上午 = 连杆与屏幕拆成两个球关节；v3 同日上午 = 加方位轴 / 俯仰轴但连杆焊死；v2 2026-11-30 无方位轴且悬臂穿屏，
  v1 是同日的 Tripo 版、已作废）
- 来源档位：**第 1 档「自建 / 程序化」**（`tools/asset/build_telescope.py`，0 额度、0 许可）
- 索引：路径 / 尺寸 / 朝向速查见 [`../ASSETS.md`](../ASSETS.md)
- 构建脚本：[`tools/asset/build_telescope.py`](../../../../../tools/asset/build_telescope.py)
- 变更报告：
  [`docs/changes/2026-12-02-telescope-eyepiece-observation.md`](../../../../../docs/changes/2026-12-02-telescope-eyepiece-observation.md)（v5）
  · [`docs/changes/2026-12-02-telescope-screen-arm-ball-joints.md`](../../../../../docs/changes/2026-12-02-telescope-screen-arm-ball-joints.md)（v4）
  · [`docs/changes/2026-12-02-telescope-screen-arm-and-rig.md`](../../../../../docs/changes/2026-12-02-telescope-screen-arm-and-rig.md)（v3）
  · [`docs/changes/2026-11-30-telescope-procedural-v2.md`](../../../../../docs/changes/2026-11-30-telescope-procedural-v2.md)（v2）
- 接线状态：`TelescopeMountRig` / `TelescopeImageRig` / `TelescopeAssemblyRig` 加载 v5；
  目镜内像面与控制器抓取已接，**真机观感 `未验证`**（模拟器只验到关节角度与可见性）

## 为什么从 Tripo 换成程序化

用户 2026-11-30 提了三条硬要求，且都是「构造式几何一行常量就能做对、提示词控不住」的类型：

| 要求（用户原话） | Tripo v1 的实际表现 | 程序化怎么做 |
| --- | --- | --- |
| 「支架灰黑色」 | 色相由提示词决定，实测生成物偏灰白 / 偏蓝，分色控不住 | 材质按面指定，色值写死（`CHARCOAL = (0.105, 0.112, 0.122)`） |
| 「镜筒前粗后细、成白色」 | 做出来了，但筒身与遮光罩的直径差不可控 | 遮光罩 0.190 > 筒身 0.164 > 尾部 0.140，三段递降 |
| 「目镜垂直镜筒朝上」 | 提示词写 `eyepiece points up` 得到的是「筒尾一根斜筒」，方向随机 | 镜筒局部 +Y 的一根圆柱，与筒轴严格 90° |
| 「支架上固定的显示屏，不跟镜筒动」 | 无法新增一块可单独换贴图的面板 | 独立 GLB，经球关节挂在控制盒侧面，自带屏幕材质 |
| 「支架不完整」（上一轮反馈） | 三脚架细、叉架退化成鞍座、缺轴承 | 三脚架 + 撑杆 + 立柱 + 法兰 + U 形叉臂 + 轴承座，逐件建模 |

另外当时 **Tripo 额度只剩 65**（单次 `text_to_model` 110），这条路本来就续不上。
按 [`asset-sourcing.mdc`](../../../../../.cursor/rules/asset-sourcing.mdc) 的优先级，
「自建 / 程序化」本来就排在「Tripo 生成」之前。

## 造型依据（真实专业折射镜）

「目镜朝上」不是造型偏好，是**折射镜的标准构造**：光束在镜筒尾部经 45° 天顶镜（star diagonal）
折 90°，观测者低头看目镜，从而在镜筒指向天顶时不至于扭脖子。

- BBC Sky at Night《A guide to star diagonals》：
  <https://www.skyatnightmagazine.com/advice/what-is-diagonal-telescope-used-for>
- Celestron 1.25" Star Diagonal 产品页（90° 折转、避免颈部劳损）：
  <https://www.celestron.com/products/star-diagonal-125in>
- Wikipedia《Star diagonal》：90° 折转、像上下正立左右反：
  <https://en.wikipedia.org/wiki/Star_diagonal>

因此本模型尾部是「调焦座 → 抽筒 → 天顶镜盒 → **竖直目镜**」，这是本资产与"玩具望远镜"的分界。

## 找过的公开模型（第 2 档，最终没用）

| 候选 | 许可 | 面数 / 贴图 | 为什么不用 |
| --- | --- | --- | --- |
| [3DAssets.dev 折射镜筒](https://3dassets.dev/assets/planetarium-and-optical-observatory-refracting-telesco-43387a5a)（CC0，4.2k 面）+ [赤道仪](https://3dassets.dev/assets/planetarium-and-optical-observatory-equatorial-mount-7582a95a)（CC0，3.1k 面） | CC0，可商用免署名 | 1.84 m 筒 + 0.99 m 支架 | 描述里写明「尾端接口留给独立调焦座」，即**没有目镜 / 天顶镜**；配色是"午夜蓝 + 象牙白"，与「灰黑支架 + 纯白镜筒」不符，重上色等于重做；两件的接口尺寸对不上本项目 1.6 m 整机 |
| [Grab3D 望远镜](https://grab3d.com/models/props/telescope/)（CC0） | CC0 | 11,051 面 / 4×2K 贴图 | 结构最接近（白筒 + 天顶镜 + 目镜 + 叉架，且**镜筒原点已在叉架水平轴上**），但：面数超 8,000 预算、4 张 2K 贴图超一体机预算、木三脚架 + 银色叉架 + 橙色旋钮的配色与需求相反、**没有控制屏** |
| [1DesignTool Observatory Telescope](https://1designtool.com/3d/models/observatory-telescope) | 站点自有许可（可商用） | 116,690 面 / 4.4 MB | 面数是预算的 14 倍，且许可只允许"使用"不允许"再分发文件"，赛事的公开仓库里放不进去 |
| [Sketchfab Comet seeker](https://sketchfab.com/3d-models/comet-seeker-51fbdc98be7c4c968c43bcc6a7526f7f) | 未确认 | 276k 面 | 博物馆藏品扫描，面数与风格都不适合；许可不明，按「不可商用」处理 |

结论：**没有一份能同时满足「8,000 面以内 + 1 张 1024 贴图 + 灰黑白配色 + 竖直目镜 + 支架固定控制屏」。**
按 `asset-sourcing` 的判据，这属于「风格冲突 + 超出预算」，回到第 1 档自建。

## 交付件

| 项 | 底座（静止） | 叉架（随方位轴转） | 镜筒（俯仰） | 连杆（绕根部球心摆） | 控制屏（绕腕球翻） | 整机（带关节） |
| --- | --- | --- | --- | --- | --- | --- |
| 资产 | `telescope_base_v5.glb` | `telescope_fork_v5.glb` | `telescope_tube_v5.glb` | `telescope_arm_v5.glb` | `telescope_screen_v5.glb` | `telescope_rigged_v5.glb` |
| 文件大小 | 247,044 B | 217,396 B | 296,644 B | 205,172 B | 210,488 B | 606,852 B |
| sha256 前 16 位 | `686e2cbdd9656fb3` | `c5a2081d95808bf8` | `fa1cb4956712e40b` | `87d5719ec7a1afb8` | `a2f7f55679a4c975` | `1ec238ab42ae8e35` |
| 三角面 / 材质 / 贴图 | 916 / 1 / 1×1024² | 432 / 1 / 1×1024² | 1,728 / 1 / 1×1024² | 252 / 1 / 1×1024² | 242 / 1 / 1×1024² 底色 + 1×1024² 自发光 | 3,570 / 5 / 5×1024² |
| 包围盒（X × Y × Z） | 0.846 × 1.215 × 0.744 m | 0.370 × 0.305 × 0.160 m | 0.274 × 0.246 × 1.391 m | 0.236 × 0.045 × 0.236 m | 0.235 × 0.200 × 0.044 m（含 60 mm 短杆） | 0.846 × 1.602 × 1.391 m（含关节变换） |
| 原点 | **底面中心**（`y = 0`，对称面 `x = 0`） | **方位轴** `(0, 1.215, 0)` | **俯仰关节轴心** | **根部球心** `(0.0925, 1.105, 0.015)` | **腕球心** `(0.2976, 1.119, 0.2201)` | 世界原点 |
| 朝向 | 镜筒前端 −Z | 同底座 | 目镜朝本地 +Y | 静止旋转 = **单位阵**（45° 扫角烘进网格） | 网格本身在"屏体朝 +Y、面朝本地 −Z"的姿态里；静止姿态 `R0` 挂在 **`Screen` 网格节点**上（整机），拆件时由代码写 | — |

五件共用同一套世界朝向：镜筒前端 **−Z**、+Y 向上，整机高 **1.602 m**（到目镜眼杯顶）。
拆件合计 **3,570 面**；`telescope_rigged_v5.glb` 是同一批几何的整机装配（不额外增加面数）。

**两种用法任选其一**（不要同时加载）：

1. **整机 + 关节**（推荐）——加载 `telescope_rigged_v5.glb`，按节点名找 `YawJoint` /
   `PitchJoint` / `ScreenArmJoint` / `ScreenWristJoint` 写旋转；
2. **拆件**——五份各挂一个实体，用各自的原点当轴心（底座不动）。

## 关节（接线时照这个写）

| 项 | 值 | 说明 |
| --- | --- | --- |
| **方位轴（yaw）** | 原点 `(0, 1.215, 0)`，转轴 **世界 / 本地 +Y** | 立柱顶面中心。转的是「方位转台 + 叉座 + 叉臂 + 轴承 + 镜筒」整体 |
| **俯仰轴（pitch）** | 原点 `(0, 1.455, 0)`，转轴 **本地 +X** | 两根轴承销的连线；只转镜筒 |
| **连杆根部球关节** | 原点 `(0.0925, 1.105, 0.015)`，**任意轴**，静止 = 单位阵 | 球心在控制盒 +X 面外侧（盒侧有 Ø50 承窝圈，球是 Ø40）。转它 = 连杆 + 腕关节 + 屏幕整体绕球心摆 |
| **屏幕腕关节** | 原点 `(0.2976, 1.119, 0.2201)`，**任意轴**，静止 = 单位阵 | 连杆末端的 Ø22 球头；屏幕经 60 mm 竖直短杆挂在球心上方。转它 = 只有屏幕翻，连杆不动 |
| 正角方向（俯仰） | 抬头 | 绕 +X 转 θ，前端（−Z）抬起 |
| 静止位姿 | 0° = 镜筒水平、方位 0° = 指向 −Z、连杆 45° 扫向 +Z、屏幕 168°/23° | 拆件与建模都按这个位姿 |
| 实测可用俯仰 | **−50° … +70°** | 射线奇偶判据逐 10°；+80° 起 34 点（尾部扫进立柱），−60° 起 8 点（前端扫到叉架基座）。判据已把**屏幕也算障碍物**（连杆朝目镜一侧后，镜筒抬高时尾部会朝屏幕扫过来） |
| 实测可用连杆锥角 | **半角 35°（出厂取 20°）** | 逐 5° 扫 12 个方位：最坏方位 60°（朝控制盒）只有 35°，其余 45°–60°。锥角是"绕球心往任意方向摆"的对称半角上界，所以按最坏方位取值 |
| 实测可用屏幕转角 | **半角 55°（出厂取 30°）** | 单轴 ±：俯仰 −X 方向 55°，其余 60°。同样按最坏方向夹紧；30° 时任意轴合成的组合行程最大埋点 2 个（阈值 ≤4） |
| 连杆长度 | **0.290 m（`ARM_LENGTH_M`，常量）** | 两个球关节原地转，球心距是几何常量；实测腕球心到根部球心 `|(0.2051, 0.014, 0.2051)| = 0.2904 m`，转任何角度都不变 |

```kotlin
// 整机路线：容器原点 = 地面上的摆放点
val model = Entity.loadSuspend("asset://telescope/telescope_rigged_v5.glb").getOrThrow()
val yaw = model.findChildByName("YawJoint")     // 项目里 AvatarRigEntity.findBoneEntity 就是这套遍历
val pitch = model.findChildByName("PitchJoint")
val arm = model.findChildByName("ScreenArmJoint")
val wrist = model.findChildByName("ScreenWristJoint")

yaw?.setLocalRotation(Quat.fromAxisAngle(Vector3(0f, 1f, 0f), yawRad))
pitch?.setLocalRotation(Quat.fromAxisAngle(Vector3(1f, 0f, 0f), pitchRad))

// 两个球关节的静止位是单位阵 ⇒ 写多少就是转多少，不需要再乘初始偏置
arm?.setLocalRotation(Quat.fromAxisAngle(armAxisWorldNormalized, armRad))     // 夹在 20° 以内
wrist?.setLocalRotation(Quat.fromAxisAngle(wristAxisWorldNormalized, wristRad)) // 夹在 30° 以内
```

```kotlin
// 拆件路线：五份各一个实体
tubeEntity.setLocalPosition(Vector3(0f, 1.455f, 0f))    // 关节已烘进镜筒原点
tubeEntity.setLocalRotation(Quat.fromAxisAngle(Vector3(1f, 0f, 0f), pitchRad))

forkEntity.setLocalPosition(Vector3(0f, 1.215f, 0f))    // 方位轴已烘进叉架原点
forkEntity.setLocalRotation(Quat.fromAxisAngle(Vector3(0f, 1f, 0f), yawRad))
// 镜筒必须是 forkEntity 的子节点 ⇒ 方位转动自动带上镜筒

armEntity.setLocalPosition(Vector3(0.0925f, 1.105f, 0.015f))        // 根部球心
armEntity.setLocalRotation(Quat.fromAxisAngle(armAxis, armRad))

screenEntity 必须挂成 armEntity 的子节点，且局部位置 = 腕球心相对球心的偏移
screenEntity.setLocalPosition(Vector3(0.2051f, 0.014f, 0.2051f))    // 相对根部球心
// 屏幕实体的局部旋转 = qW · R0：网格原点是腕球心（转它 = 绕腕球心翻），
// R0 = RotY(+168°) · RotX(+23°) 是资产的静止姿态常量，**必须乘在后面**，否则屏幕会朝墙。
screenEntity.setLocalRotation(qW * R0)
// 拆件路线里"连杆带到屏幕"靠的是父子关系，不需要每帧手算屏幕位置
```

**为什么不给机械关节绑 skin（蒙皮骨骼）**：ADR-0014 §2.3 明令禁止机械刚性关节用骨骼，
而且 KB `pico-emulator/06-api-surface.md` §7.5 实测「写骨架关节的 `TransformComponent`
**不出画**」（模拟器已验证）。这里的"骨骼"是 **glTF 节点层级**（四个空关节节点 + 五件网格），
运行时写节点变换一定生效，且文件名 `*_rigged_*` 只表示"带关节层级"。

**俯仰范围是怎么量出来的**：`python tools/asset/build_telescope.py --check-pitch`，
与 `tools/tripo3d/split_telescope.py` 共用同一套射线奇偶判据。区间两端都是**真实机械干涉**
（尾部撞立柱 / 前端撞叉架基座），不是保守取值；接线时应在这个范围内夹紧。
这份判据只算几何，**引擎里是否还有别的碰撞（比如舱壁）未验证**。

## 连杆与两个球关节（v4 新增）

用户 2026-12-02 第三条需求（原话）：

> 「屏幕连杆能否做成：可以绕支架连接点在一定锥形角度范围内旋转，显示屏随连杆移动，
> 并且可以绕显示屏与连杆连接点在一定角度内旋转/翻转？注意，连杆长度固定不变；」

v4 把 v3 的"焊死悬臂"拆成**两段关节 + 一个固定长度约束**：

| 关节 | 位置（世界米） | 转什么 | 自由度 |
| --- | --- | --- | --- |
| `ScreenArmJoint` | 根部球心 `(0.0925, 1.105, 0.015)` | `Arm` + `ScreenWristJoint` + `Screen` | 绕球心任意轴，锥形半角 **20°** |
| `ScreenWristJoint` | 腕球心 `(0.2976, 1.119, 0.2201)`，相对球心 `(0.2051, 0.014, 0.2051)` | 只有 `Screen` | 绕球心任意轴，半角 **30°** |

连杆长度 `ARM_LENGTH_M = 0.290` 是**常量**：球心距由几何决定，两个关节都只在原地转，
所以"摆到哪里长度都不变"不是靠约束求解保证的，而是拓扑本身保证的 —— 没有可伸缩的节点。

**机械形态**：控制盒 +X 面外凸一个 Ø50 × 10 mm 的承窝圈（`ARM_SOCKET_R_M`），连杆根部是
Ø40 的球头（`ARM_ROOT_BALL_R_M`，正好包住 30 × 22 mm 梁根截面，半对角 18.6 mm）；
连杆末端是 Ø22 球头（`WRIST_BALL_R_M`），埋进梁顶 8 mm 后向上伸 60 mm 的 Ø18 短杆
（`SCREEN_STALK_M` / `SCREEN_STALK_R_M`），再用球头座接屏底边框。
读起来就是"球装进座里"，且承窝比球大 5 mm，留出一圈可见的缝隙。

**为什么屏幕底下必须垫 60 mm**（这一条是量出来的，不是审美）：8 mm 短座时，
腕关节转到 **6°** 屏外底角就扫到连杆顶面；60 mm 之后 `screen_clip_report` 在 ±30° 两端
共 26 个姿态下量到"压住显示区 0 个顶点、埋进屏体 0.0 mm"。
换句话说短杆的长度就是"屏幕能不能自由翻"的唯一决定量。

**为什么两个球关节的静止旋转都是单位阵**：连杆的 45° 扫角**烘在 `Arm` 网格顶点里**；
屏幕的 168° + 23° **挂在 `Screen` 网格节点上**（节点旋转 = `R0`，网格顶点仍在"屏体朝 +Y"的局部姿态）。
两个关节节点本身都不带旋转，所以运行时 `Quat.fromAxisAngle(axis, θ)` 写进去就是"绕球心转到 θ"，
不需要再乘一个初始偏置；也不会出现"改了初始朝向、代码里的偏置常量忘了同步"这类漂移。
屏幕的可见朝向恒为 `qA · qW · R0`，那一项 `R0` 由资产带着，代码不用补。
拆件路线要自己把 `R0` 写在屏幕实体上（`setLocalRotation(qW · R0)`），整机路线不用。

**行程是怎么量出来的**：`python tools/asset/build_telescope.py --check-joints`（约 60 s），
对连杆扫 12 个方位 × 每 5° 一档，对屏幕扫 6 个正负轴 × 每 5° 一档，判据是射线奇偶埋点
（与 `--check-pitch` 同一实现，双向 ±2 mm 位移区分"贴面"与"真扎进去"）：

| 项 | 实测上界 | 出厂夹紧 | 量到的限制来自 |
| --- | --- | --- | --- |
| 连杆锥形半角 | **35°**（最坏方位 60°，朝控制盒一侧） | **20°** | 连杆往控制盒一侧摆过头会压到盒体上表面 |
| 屏幕旋转半角 | **55°**（俯仰 −X 方向） | **30°** | 屏底边框扫到连杆顶面 / 屏角碰叉架 |

出厂值取的是**组合行程**的安全值：`--check-joints` 最后会把「连杆锥角 20° × 屏幕任意轴 30°」
的全组合（12 方位 × 26 个屏幕朝向）跑一遍，当前最坏埋点 **2 个**（判据 ≤ 4，PASS）。
接线时按 20° / 30° 夹紧，**不要**按单关节上界 35° / 55° 放开 —— 两个关节同时到端点时会互相撞。

## 两个球关节的几何串联（手动的 2 级旋转）

按第一性原理，物理关系只有两条，v4 的节点树就是这两条的直译：

| 物理事实 | 节点树里是什么 | 谁跟着动 |
| --- | --- | --- |
| 连杆固定在**支架**上，以支架连接点为轴心转 | `Base`（承窝圈）→ `ScreenArmJoint` → `Arm` | 动它 = 连杆 + 腕关节 + 屏幕**整块**绕球心摆（屏幕刚性跟随） |
| 屏幕固定在**连杆顶端**，以顶端连接点为轴心转 | `ScreenArmJoint` → `ScreenWristJoint` → `Screen` | 动它 = **只有屏幕**绕腕球心翻，连杆不动 |

这就是两级串联：`ScreenArmJoint` 的旋转会传播到 `ScreenWristJoint` 与 `Screen`，
而 `ScreenWristJoint` 的旋转只影响 `Screen`。**不需要任何每帧求解**（不去算屏幕该在哪），
也不需要蒙皮骨骼 —— 刚性变换沿父子链自动累乘，这正是"连带运动规律"本身。

两个关节都由**玩家手动**驱动（不是自动对位），所以资产里**不内置限位**：
用户 2026-12-02 明确「旋转角度限位可以不在模型中做」。需要夹紧时由调用方按量到的上界做
（锥 35° / 腕 55° 是几何上界；出厂建议 20° / 30°）。

**为什么连杆挂在 `Base` 而不是 `YawJoint`**：这里的"支架"是三脚架 + 立柱 + 控制盒，
不是会转的方位转台。反证（2026-12-02 量过）：挂到 `YawJoint` 下，连杆绕方位轴扫一圈，
连杆最小水平半径 **0.074 m** < 控制盒最远角半径 **0.1066 m**，方位转过 **15°** 就开始埋进控制盒
（330° 时 18 个采样点），同时根部球会离开承窝（球心到方位轴只有 **0.0937 m**，球半径 0.020）。
要那样做得把控制盒挪进 `Fork` 并外移 **55 mm**，是形态变更，已否决。

## 屏幕姿态与视距（v4 沿用 v3 的取法）

- 屏幕静止姿态**写死**：绕 Y +168° 再本地 X +23°（法线 ≈ `(−0.191, +0.391, +0.900)`），
  与「挂点 → 观测者眼位」方向差 **8.3°**（`screen_aim_report()` 每次构建都打印，盯漂移）。
  姿态不跟着眼位实时反解：那样挂点一挪，屏幕仰角就会从 23° 变成 34°（屏"躺"下去）。
- 挂点 = 屏底面中心 `(0.3024, 1.174, 0.1971)`，在腕球心上方 60 mm；屏心 `(0.3081, 1.239, 0.170)`。
- 屏幕顶边 **1.306 m**，叉架底面 1.229 m；屏幕水平离轴 **0.239 m**，叉架横扫半径 0.197 m
  ⇒ 方位轴转一圈余量 **42 mm**（屏幕是**底座分支**的子节点，按上一条的物理口径不随方位轴转）。
- 观测眼位 `OBSERVER_EYE_M = (0.060, 1.520, 0.850)` 到屏心约 **0.78 m**：
  屏面张角 ≈ **15.6° × 10.2°**；「只能做读数、不能做主视图」的结论不变。

自检（每次构建都跑）：`screen_clip_report` 输出 `display_cover_vertices /
bezel_penetration_m` 及各自在 ±30° 端点下的最坏值，前两项必须为 0（当前全 0）。

## 屏幕（后续做「预览 + 精细调节」的落点）

- 屏幕面是一块 **0.186 × 0.112 m** 的单面四边形，贴图格 `TILE_SCREEN`（图集 0 起第 5 格），
  自发光贴图同格。待机画面是「深蓝底 + 细网格 + 中心十字」，运行时可用实时画面整张替换。
- 屏幕**自成一份 GLB**（`telescope_screen_v5.glb`，1 材质 + 1 自发光贴图），
  换画面 = 换这份资产里 1024² 图集的第 5 格；因为已经独立，不需要再为"可点"而拆分。
- 屏体侧面（不是机身）有一个 16 mm 旋钮、底部两颗按键，是"精细调节"的物理隐喻，
  目前**只是几何**，没有任何交互接线。

## 目镜观察孔（v5 新增）

用户 2026-12-02 要求「将目镜口的遮挡去掉，然后在目镜内置一个自适应的圆形观察区域」。
v4 的目镜顶端是一块 Ø36 mm 的黑色镜片盘 + 一圈顶盖，运行时无论怎么贴图都会被它挡在下面，
所以在 v5 里把顶端**挖通**，改成一个有内壁的孔：

| 尺寸 | 值 | 说明 |
| --- | --- | --- |
| 孔径（内壁半径） | **0.018 m** | `EYEPIECE_BORE_RADIUS_M`；运行时像面盘半径必须 ≤ 它 |
| 内衬半径 | 0.0185 m | `EYEPIECE_SLEEVE_RADIUS_M`，比孔大 0.5 mm，避免和孔壁面重合闪面 |
| 顶圈 | 内 0.018 → 外 0.024 m | 原眼杯顶盖去掉后，用一圈 6 mm 宽的环收口，看起来是"眼罩口沿" |
| 孔顶 | `y = 0.145 m` | 眼杯顶面（与 v4 总高一致，整机仍是 1.602 m） |
| 孔底封片 | `y = 0.085 m` | 深 60 mm 的黑底；运行时像面盘放在它上面，透光看是"看到镜片" |
| 面数 | 镜筒 **1,728**（v4 1,776） | 去掉两块顶盖 + 黑色镜片，加了内衬 / 顶圈 / 底片 |

内衬的法线朝**孔内**（`_add_inner_sleeve` 用 `(-cos, 0, -sin)`），所以在孔里从任何角度看都是
"管子内壁有厚度"，不会因为背面剔除看到天空。**顶圈与底片都是平面环 / 盘**，不是面片贴图。

判据（`tools/asset/verify_telescope_assets.py` + `build_telescope.py` 的 `_check_eyepiece_bore`）：
孔口 y>0.13、r<0.021 范围内**不存在任何三角面**（当前 0 个）；否则说明还有盖没挖干净。

运行时像面盘由 `TelescopeImageRig` 挂在 `EyepieceAnchor` 上：
半径 0.018 m、盘心 y ≈ +0.118 m（孔内 27 mm）、距玩家眼 ≤ 0.35 m 才淡入。
这一档是"真实孔内像"，不是把一张图贴在孔口 —— 验收时必须能看见内衬与底，不能只看见一张圆图。

## 重建

```powershell
# 五件 + 整机 + 三张预览图（约 3 s）
python tools/asset/build_telescope.py --render

# 顺带量俯仰安全区间（约 9 s）
python tools/asset/build_telescope.py --check-pitch

# 顺带量两个球关节行程 + 组合行程（约 60 s；**不要并发跑两份**，同一份脚本同时读几何又互相写
# 同一批输出文件，会卡到被外部超时杀掉，日志还是空的）
python tools/asset/build_telescope.py --check-joints

# 拷贝到工程
Copy-Item tools/asset/out/telescope/telescope_*_v5.glb app/src/main/assets/telescope/ -Force

# 拷完核对一遍：能不能解析、面数对不对、整机的四个关节节点在不在（只读，约 1 s）
python tools/asset/verify_telescope_assets.py
```

脚本自带验收：三角面、包围盒、镜像误差、文件大小、连杆穿模计数（含腕关节 ±30° 两端）、
屏面法线偏差；贴图预算用 `tools/tripo3d/validate_glb.py` 的 `check()` 口径复核
（每件 1 材质 / 1024² / < 8,000 面，整机 5 材质 / 3,570 面，全部 PASS，`skins = 0`）。

## 已知不足

| 项 | 说明 |
| --- | --- |
| 未接线 | 工程里没有任何 Kotlin 加载；观感只到"离线软光栅 + 模型查看器"这一档，PBR 与光照 `未验证` |
| 关节是节点不是蒙皮 | 想要"骨架动画片段"的话，本资产给不了；机械关节按 ADR-0014 就该用节点变换 |
| 两个球关节要自己夹紧 | 资产只是**几何**，没有内置限位（用户口径：限位不必在模型里做）。运行时若要不撞，需把连杆夹在 20° 锥内、屏幕夹在 30° 内；不夹也能转，只是会穿模 |
| 俯仰不吃满 | −50°…+70°；真实叉式支架同样会被立柱挡，但如果要"指向天顶"，需要把关节抬高或改成赤道仪形态 |
| 镜筒前伸 0.70 m | 关节在筒身中部，前端悬出三脚架 0.26 m；整机重心偏前，观感上像"随时要低头" |
| 屏面偏离眼位 8.3° | 姿态按用户要求写死，没有实时对准观测者；肉眼读数是够的，做"唯一主视图"就不够 |
| 屏离眼位只有 0.78 m | 连杆朝目镜一侧偏之后屏比 v2 近了 0.13 m（张角 11.2°×6.8° → 15.6°×10.2°）。若嫌太近，把 `ARM_SWEEP_DEG` 调回 30° 左右即可，判据会跟着重算 |
| 贴图是五份拷贝 | 底座 / 叉架 / 镜筒 / 连杆各带一张 1024²（内容相同）。显存吃紧时叉架那份可降到 512²（几乎全是平涂） |
| 目镜偏短 | 高出筒轴 0.147 m（筒半径 0.082），比真机的 2" 天顶镜 + 目镜短一些；抬高就要么加总高、要么压低关节，两种都要重排整机 |

## 预览

- `tools/asset/out/telescope/telescope_preview_sheet.png` —— 900 px 四联（侧 / 后 / 俯 / 等轴）
- `tools/asset/out/telescope/telescope_preview_head.png` —— 叉架与目镜特写
- `tools/asset/out/telescope/telescope_preview_screen.png` —— 连杆—腕关节—屏幕接头特写
- `tools/asset/out/telescope/telescope_pose_sheet.png` —— 四个姿态对照（静止 / 只摆连杆 / 只翻屏幕 / 两者到端点），
  用于人眼核验关节转动是否如预期（`tools/tmp/make_pose_sheet.py` 从查看器截屏拼图，需先手工摆位）
- `tools/asset/out/telescope/telescope_rigged_v5.glb` —— 带关节层级的整机（**同时也进 `assets/`**）
