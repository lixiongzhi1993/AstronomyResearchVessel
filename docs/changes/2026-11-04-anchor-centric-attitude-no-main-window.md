# 修改报告：取消「主窗」概念 · 飞船姿态、天球与星尘全部绑到锚点模型

- 日期：2026-11-04
- 触发：用户纠正 —— 「并没有『主窗』这个概念，甚至可以没有舷窗；舷窗只是观察窗口或装饰物，不承担其他功能职能」
- 影响面：设计 · 代码（`navigation` / `tablet` / `universe` / `window/render`）· 单测 · 文档

## 1. 一句话

> **舷窗从"定义船头"降级为"墙上的洞"。**
> 船头、天球基准、星尘流向、导航球球心与朝向，全部只由**锚点模型**（`ShipAnchorPose` =
> `navAnchorPositionM` + `FlightState.attitude`，其位姿**刚性绑定飞船本体**）决定；
> 把任意一扇窗、整组窗、甚至全部窗删掉，飞行姿态与窗外画面**都不会变**。

## 2. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 概念删除 | `PortholeEditorHost` 用**前墙平面**算出 `shipFrame = quatFromBasis(前墙右 / 上 / 法线)`，全场景共用，注释里写"多扇窗共用同一个姿态，所以只有主窗方向（`shipFrame` 的 −Z）严格居中" | `shipFrame` 成员与整套基底计算**删除**。船体坐标 = `FlightState.attitude`（= 锚点模型姿态） | 用户 2026-11-04 原话 |
| 2 | 参数重命名 | `SkyFlightRig(portholeFrame = …)`、`skyRotation(attitude, portholeFrame)` | `SkyFlightRig(cabinFrame = FlightQuat.IDENTITY)`、`skyRotation(attitude, cabinFrame = IDENTITY)`。语义从"某一面墙的坐标系"改成"**舱室相对 Stage 的安装朝向**（标定常量）" | 同上 |
| 3 | 星尘几何 | 2D 厚片，挂在窗面坐标系 `P` 的 −Z 前方 0.8–3.8 m（160 颗、6.4×3.2×3.0 m） | **以锚点为中心的 3D 体空间** 10.0×6.4×10.0 m（±5.0 / ±3.2 / ±5.0，1400 颗），朝向 = `A` | 舷窗可能开在四面墙 / 天花板 / 地板；"窗前一片"会让侧墙的星尘穿墙 |
| 4 | 星尘接线 | `applyDustField(P)`（窗面坐标系，固定） | `applyDustField(A, anchor)`（船体姿态 + 锚点位置） | 姿态由锚点决定，不由窗决定 |
| 5 | 抖动作用面 | 天球 + 星尘**都**叠 `S`（星尘临时用 `P · S`） | **只有天球**叠 `S`（`R = cabinFrame · A⁻¹ · S`）；星尘只挂 `A` | 抖动表达"船体结构在震"；让近处尘埃一起晃会变成"尘埃跟着船抖" |
| 6 | 眼位换算 | `eyeBody = P⁻¹ · (eye − 窗心)` | `eyeBody = A⁻¹ · (eye − 锚点)` | 星尘的"以眼睛为中心淡出"必须相对船体原点，而不是某扇窗 |
| 7 | 新增长期约束 | 无 | `nav anchor rot <yaw> <pitch> <roll>` 改锚点姿态 ⇒ `session.resetAttitude(...)` ⇒ 下一帧船头、天球、星尘、导航球准星**同时**转 | 让"锚点模型位姿刚性绑定飞船本体"成为可运行时核对的读数（**不是**"锚点即本体"），而不是文档承诺 |

## 3. 每条变更的展开

### 3.1 为什么 `frontSurface.frame` 是个错误假设

旧代码从"第一面大墙"取平面，构造 `shipFrame`：
右 = 墙的右方向、上 = 墙的上方向、前 = −墙法线（伸进房间）。

这在**只有一扇正前方窗**时恰好等价于"船头朝窗外"，所以早期所有测试都过。
但设计上一旦出现下面任一情况，它立刻自相矛盾：

| 情况 | 旧行为 | 现在 |
| --- | --- | --- |
| 换一面墙装大窗 | "船头"跟着换方向，明明锚点没动 | 船头不变 |
| 同时开 2 扇不同朝向的窗 | 只有一扇能对齐，其余必然是"歪的" —— 这就是"主窗"概念偷偷长出来的地方 | 两扇都只是观察口，谁都不定义朝向 |
| 一扇窗都不开 | `frontSurface` 为 null ⇒ 没有船头 | 照常飞 |
| 玩家用握持键转锚点模型 | 锚点转了，窗外星空不跟着转 | 同步转 |

**判据**：只要"删掉所有舷窗"这个操作会改变飞行姿态，就说明姿态被错误地绑到了舷窗上。

### 3.2 现在谁是"飞船"

飞船位姿有**唯一真值源**；锚点模型只是它的可抓握替身（位姿**刚性绑定**，不是本体本身）：

```
ShipAnchorPose(
  positionM = navAnchorPositionM,   // 绑定飞船几何中心（= 导航球球心）
  attitude  = FlightState.attitude  // 绑定船体姿态（= 飞船姿态）
)
```

三件东西**刚性**绑在它上面，共用同一个 `ShipAnchorPose`：

| 层 | 绑定点 | 代码入口 |
| --- | --- | --- |
| 导航球面（准星 / 逃逸圆环 / 距离文本） | 球心 = 锚点位置，球面朝向 = 锚点姿态 | `NavSphereRenderState(centerM, attitude, …)` |
| 窗外天球 | `R = A⁻¹`（`cabinFrame` 默认单位阵） | `SkyFlightRig.apply(state)` |
| 星尘场 | 整团按 `A` 摆放，原点 = 锚点位置 | `PortholeSpace.applyDustField(A, anchor)` |
| **将来的飞船外壳模型** | 几何中心 = 锚点位置，朝向 = 锚点姿态 | 尚未接入；接入时只挂到同一个 `ShipAnchorPose` |

舷窗、墙面、房间尺寸在这张表里**一次都没出现**。

### 3.3 为什么星尘必须换成 3D 体空间

"速度快到能看出在飞"这件事，只能靠**近处**物体的相对流动表达（远处星光在纯平移下本来就不动，
见 `flight-controls.md` §6.1）。近处物体得有地方待：

- 旧方案把尘埃放在"窗面坐标系的 −Z 前方"，等于认定"只有正前方有尘埃"。
  侧墙 / 天花板的窗看进去，尘埃是从墙里穿出来的（用户 2026-11-04 反馈"轨迹方向不对"）。
- 现在体积以**锚点**为中心向六个方向各铺 3.2–5 m，比房间净空还大：
  任何一面墙上的窗，看到的都是"同一团尘埃"的不同视角，且**视线越出体积才没有粒子**，
  不会出现"尘埃从窗框里钻进来"。

参数与取舍（含"为什么不用真实的 100 km/s"）见 [`design/flight-controls.md`](../design/flight-controls.md) §6.3。

### 3.4 三条只读不写的红线

为了避免"主窗"以别的名字再长回来，代码里现在守三条：

1. **舷窗层不得产生姿态**：`PortholeVisual` / `PortholeScene` 只读写材质与 Portal 开关，
   不允许写 `FlightState`。
2. **姿态层不得读舷窗**：`SkyFlightRig` / `StarDustField` / `NavSphere*` 的入参里
   没有任何窗面位姿；`cabinFrame` 是常量参数，不是每帧从几何算的值。
3. **导航球不得绑房间**：球心取 `navAnchorPositionM`（可被玩家拖动、可被 `nav anchor` 指令改写），
   房间重建 / 换房型不影响它。

## 4. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/flight-controls.md`](../design/flight-controls.md) | §3 明确 `R = cabinFrame · A⁻¹`（`cabinFrame` = 舱室标定常量，与墙无关）；§6.1 星尘层参考系改成"船体坐标 + 锚点为中心"；§6.3 换成新几何与参数；§6.4 接线图重画；§6.5 抖动只作用于天球；§8 加"拖尾方向 = 船头反向"的量化行与 `STAR-DUST 方向:` 实测 |
| [`docs/design/navigation.md`](../design/navigation.md) | 头部"整墙舷窗 = 船头"改为"整墙舷窗"（不再赋予定义船头的职能） |
| [`docs/design/universe-visuals.md`](../design/universe-visuals.md) | §6.18 的 `skyRotation(attitude, portholeFrame)` 改为 `skyRotation(attitude)` |
| [`docs/index/files.md`](../index/files.md) | `SkyFlightRig.kt` 关键词与摘要更新（`R = cabinFrame·A⁻¹·S`，与舷窗无关） |
| [`docs/index/symbols.md`](../index/symbols.md) / `symbols.json` | 用 `tools/index/build_index.py` 重新生成（`portholeFrame` 符号已消失） |
| [`docs/changes/README.md`](README.md) | 加本报告一行 |

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **1219 例全通过**（含 `StarDustFieldTest` 16 条：方向 / 越长 / 越短 / 不越界 / 确定性 / 回收后重算速度） | JVM |
| `STAR-DUST 方向:` 日志（油门 100%、未转向） | `船头(Stage)=(-0.01,-0.51,0.86) 拖尾(Stage)=(0.01,0.51,-0.86) 船头·拖尾=-1.00` | 模拟器已验证（量化） |
| 同上，执行 `turn 90 0` 之后 | `船头(Stage)=(-1.00,0.03,0.01) 拖尾(Stage)=(1.00,-0.03,-0.01) 船头·拖尾=-1.00` | 模拟器已验证（量化） |
| `nav anchor rot 45 0 0` → 读 `status` / `STAR-DUST 方向` | 船头与拖尾同时绕轴转，点积仍 −1.00；窗外天球同步旋转 | 模拟器已验证（量化） |
| 舷窗背面透明（同批改动） | `porthole force back` ⇒ `Portal 已关闭，窗面切换为玻璃`；前后截图像素差 40.6%，暗色开孔（均值 31.3）被室内画面（均值 147.8）替换 | 模拟器已验证 |
| 星尘 / 导航球面的**实际观感**（粗细、亮度、透过窗好不好看） | 模拟器 `screencap` 取不到空间层（KB C20），只能真机看 | 未验证 |

## 6. 未决问题

| # | 项 | 说明 |
| --- | --- | --- |
| 1 | 飞船外壳模型 | 接入时挂到 `ShipAnchorPose`（几何中心 = 锚点、朝向 = 姿态），**不得**再从任何墙面推导一次朝向 |
| 2 | `cabinFrame` 是否需要非单位值 | 目前恒为单位四元数。若将来房间扫描带整体倾角（例如倾斜甲板），再把它设成那个常量；语义仍是"舱室安装朝向" |
| 3 | 无舷窗房间 | 逻辑上已支持（姿态与窗无关），但没有窗就看不到天球与星尘 —— 是否给"无窗房间"一个保底观测手段（观察屏 B 模式已有雏形）待定 |
| 4 | 星尘密度在真机上的观感 | 1400 颗是否过密 / 过亮，需真机调（`StarDustField` 顶部常量集中，改一处即可） |
