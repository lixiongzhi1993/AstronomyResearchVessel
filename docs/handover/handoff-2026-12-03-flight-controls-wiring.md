# 交接：座舱操作件接入（速度推杆 / 飞行摇杆 / 中央仪表盘）

- 日期：2026-12-03
- 本轮会话性质：**只做模型与材料，0 行 Kotlin**（`app/` 未被改动）
- 下一轮任务：把三件接进项目（摆位 + 关节驱动 + 中央屏画面）
- 模型动作口径（规格）：[`design/flight-controls-model-motion.md`](../design/flight-controls-model-motion.md)
- 资产事实：[`tools/asset/out/flight_controls/SOURCE.md`](../../tools/asset/out/flight_controls/SOURCE.md)、
  [`assets/cockpit/SOURCE.md`](../../app/src/main/assets/cockpit/SOURCE.md)
- 部署参数（Tripo 版）：[`plans/2026-11-30-pending-model-deployment.md`](../plans/2026-11-30-pending-model-deployment.md)

---

## 1. 变更内容

| 路径 | 做了什么 | 为什么 |
| --- | --- | --- |
| `tools/asset/build_flight_controls.py` | 第三轮：两条握把之间加 **172 × 100 × 36 mm 抓握横梁**（四道 6 mm 指谷、前壁内缩 5 mm、8 mm 倒角），新增 `throttle_bridge_report` | 用户指出推杆"被分成了 2 块"，要求连成一件且贴合手型 |
| `tools/asset/out/flight_controls/flight_throttle_v3.glb` | 820 面 / 63.5 KB；`ThrottleBase` + `ThrottleSlide` + `ThrottleCarriage` | v2 作废 |
| `tools/asset/out/flight_controls/flight_stick_v3.glb` | 940 面 / 75.1 KB；`StickBase` + `StickPivot` + `StickLever` | 造型对齐现役 Tripo 版 |
| `tools/asset/out/flight_controls/SOURCE.md` | v3 产物、三版对照、横梁参数、关节契约、自检读数、复现命令 | 单点查询入口 |
| `docs/design/flight-controls-model-motion.md` | **新增**：节点树、静止位姿、`z = +0.035 − 0.070 × 杆位`、每轴 ±18° 与合成顺序、限位夹在哪、两步验证法、平移不出画的退路 | 本轮用户指定产出 |
| `docs/design/flight-controls.md` | §9 扩展表加一行指针 | 找到入口 |
| `docs/changes/2026-12-02-flight-controls-procedural.md` | §2.6（横梁）+ §3 文档同步两行 | 设计变更留痕 |
| `docs/requirements/index.md` | 该行补「模型动作口径」链接 | 需求状态入口 |
| `docs/knowledge-base/pico-emulator/06-api-surface.md` | 新增 **§7.5.1**：普通 glTF 节点（`skins = 0`）写 `setQuaternion` 会出画且**保留节点平移** | §7.5 只记了蒙皮骨骼，容易被误推成"所有关节都不能写" |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行 | 知识库变更记录 |

**没有做的事**：v3 两份 GLB **没有拷进 `app/src/main/assets/`**；没有任何 Kotlin；没有进模拟器。

---

## 2. 开发总结

### 已验证

| 项 | 依据 | 档位 |
| --- | --- | --- |
| v3 几何（面数 / 包络 / 底高 / 镜像 / 横梁连线） | `python tools/asset/build_flight_controls.py` 自检：推力杆 820 面、0.327×0.200×0.268 m；摇杆 940 面、0.204×0.290×0.196 m；镜像 0.000 mm；横梁跨 ±86 mm、中线上方 **24** 个顶点（v2 为 0）；行程两端净空 **5.0 mm**；对角极限最低点 y = 0.0811 m | 离线几何（**不是平台验证**） |
| 节点树与静止位姿 | 重载 GLB 读 JSON：`ThrottleSlide` 无变换；`StickPivot` 用 `matrix` 带 `(0, 0.086, 0)`；两者均 `skins = 0`，与底座**平级** | 离线几何 |
| 普通节点写**旋转**会出画 | 望远镜整机四关节 S3 探针（同机位 A/B：整机区 7.3% 像素变化 >60，其余 0%）；`telescope_rigged_v5.glb` 关节同名 | **模拟器已验证** |
| `setQuaternion` 不抹掉节点平移 | `YawJoint` 1.215 m / `PitchJoint` 0.240 m 转过之后仍在原位 | 模拟器已验证（推论） |

### 未验证（下一轮的第一件事）

| 项 | 现状 |
| --- | --- |
| 普通节点写**平移**是否出画 | **完全未知**。望远镜只验过旋转 ⇒ 推杆的整个方案压在这一条上 |
| 三件套（含 Tripo 版仪表台）进引擎后的观感 | 0 行 Kotlin，一次没进场景 |
| 2048² 内嵌贴图的首帧代价 | 未测（KB C87 只覆盖我们自己 CPU 建纹理那条路） |
| 真机 | — |

---

## 3. 未完成工作（下一轮工单，按顺序）

### 3.1 必须先向用户确认的四件（不要自己拍）

| # | 问题 | 建议 |
| --- | --- | --- |
| 1 | 三件摆在哪：真实房间的水平面（沿用 `cockpit-systems.md` §1.1 锚定规则）还是新的虚拟驾驶舱 Stage | 真实房间（与舷窗 / 望远镜 / 舱门同一套锚定，零新机制） |
| 2 | 摇杆两轴接哪两个自由度：`pitch + roll`（实体杆形态）还是 `pitch + yaw`（手柄形态） | `pitch + roll`，yaw 留给后续踏板 / 手柄 |
| 3 | 中央仪表盘先放什么：静态面 + 占位图 / 直接上虚拟屏文本 | 先占位图（`WindowContainer` 与 Stage 同屏未验证，见 `cockpit-systems.md` §5.3） |
| 4 | Tripo 单网格版 `cockpit/throttle.glb` / `joystick.glb` 是否下架 | 下架（同一位置两套同型件会互相穿模，且 `findEntity` 只取第一个同名节点） |

### 3.2 工单

| 步 | 做什么 | 前置 / 判据 |
| --- | --- | --- |
| **S0** | 拷资产：`flight_throttle_v3.glb` → `assets/cockpit/`，`flight_stick_v3.glb` → `assets/cockpit/`；同步 `ASSETS.md` 与 `cockpit/SOURCE.md` 的路径表 | `python tools/asset/build_flight_controls.py` 通过 |
| **S1** | **平移关节出画取证（先于一切）**：写一个 `debug/probe/cockpit/` 探针，照抄 `debug/probe/telescope/TelescopeRigProbe.kt` 的结构（REST 保持 25 s → 写 `z = −0.035` → 打日志），回读 + 同机位像素 A/B | 判据：滑架区变化、**未遮挡的底板区 0 变化**。失败 ⇒ 走 `flight-controls-model-motion.md` §9 方案 A（拆件 + 自建实体） |
| **S2** | 三件摆位：先仪表台（它决定另两件位置），锚到 `admittedHorizontal(...)`；朝向按 0° / 90° / 180° 各试一次再写死 | 判据：握把与面板朝玩家、底面贴面、不悬空不陷入 |
| **S3** | 关节跟状态：推杆 ← `session.throttleLever()`；摇杆 ← 见 3.1 决策 #2（若要镜像手柄 / 平板输入，`FlightControl` 需加一个只读 `axis(axis)`，带默认实现） | 判据：平板推杆拖动时实体推杆同帧跟随 |
| **S4** | 关节接输入（抓握）：`ShipHandling.requestThrustLever(lever)` / `requestAttitude(yaw, pitch, roll)` | **不许**新开一条飞控路径；抓握参考 `telescope/TelescopeScreenGrab.kt` |
| **S5** | 中央屏画面：仪表台中间面板区贴虚拟屏 | 前置：`WindowContainer` 能否与 Stage 同屏（`cockpit-systems.md` §5.3 未验证）；退路 = 3D 面 + `SceneCaptureComponent` 那类贴图（望远镜已跑通这条路） |
| **S6** | 调试指令 `cockpit`：`lever <0..1>` / `stick <pitchDeg> <rollDeg>` / `status` | 没有它，模拟器上无法驱动关节做 A/B |
| **S7** | 索引结账 + 交接 | `python tools/index/build_index.py --check` 退出码 0 |

---

## 4. 注意事项（踩坑与容易改错的约束）

### 4.1 v3 与 Tripo 版的部署参数**完全不同，不要混用**

| | Tripo 版（`cockpit/*.glb`） | v3（`cockpit/flight_*_v3.glb`） |
| --- | --- | --- |
| 单位 | 最长轴归一到 1.000 | **真实米** |
| 导入缩放 | 摇杆 ×0.2901 / 推杆 ×0.3274 / 仪表台 ×1.0944 | **×1.0（不要再缩放）** |
| 原点 | **几何中心**（要补 Y += 0.145 / 0.100 / 0.175） | **底面中心**（`min y = 0`，不补） |
| 关节 | 无（单网格） | `ThrottleSlide` / `StickPivot` |

把 `plans/2026-11-30-pending-model-deployment.md` 的缩放与落位补偿直接套到 v3 上，
会得到 0.29 m 高的推杆和陷进桌面的摇杆。

### 4.2 杆位的语义是"正中 = 零速"，不是"底部 = 零"

`ThrottleLever`：`0.00–0.03` 降档档位、`0.03–0.50` 后退区、`0.50` 零速、`0.50–0.96` 前进行程、`≥0.96` 越界档。
`FlightInputState` 的初始杆位就是 **0.5** ⇒ 关节静止 `z = 0` 正好对得上。
**不要把初始值写成 0**（那等于一进场景就请求降档）。

### 4.3 摇杆只写旋转

球心 0.086 m 在 `StickPivot` 的节点 `matrix` 上。任何 `setPosition` 都会把杆挪走。

### 4.4 限位夹一处

角度 / 杆位的权威限位只在功能层（`TelescopeMountRig` 的注释已经写明"本类不再夹一次"）。
模型动作层只做 `coerceIn` 兜底，不设第二个阈值。

### 4.5 每帧直写，不累乘、不自己记上一帧

无状态：每帧从"杆位 / 两个角"重算。累乘会漂移（回中后杆歪着），记上一帧会让切 Stage / 重载后"慢慢漂过去"。

### 4.6 装配根只允许均匀缩放

非均匀缩放会把圆角横梁与球关节剪切成歪的，四元数旋转也不再保角。

### 4.7 模拟器取证的两个坏帧来源（会直接毁掉 A/B）

- **C20**：应用正常出帧时，改状态不刷新截图 —— 两帧可能是同一张图；
- **C69**：空间层截图会出现"只合成上半幅"的半帧，按方差挑帧会优先挑中它。

做法：照抄 `TelescopeRigProbe` 的"REST 保持 → 写 → 日志"分段法，用 `emulator-screenshot` 技能的连拍筛帧，
两段各取多张、判据是"被驱动区变化 + 静止区 0 变化"。

### 4.8 `findEntity` 是深搜，同名节点只返回第一个

两台同型号同屏 ⇒ 先把两份挂到不同父实体，再在各自父实体上找。

---

## 5. 下一轮建议的「不要做」

- ❌ 不要先做抓握交互再验平移出画 —— 顺序反了，可能整套方案要重做
- ❌ 不要给摇杆写位置、不要给推杆写 x / y
- ❌ 不要用单锥夹紧（`clampedToMaxAngle`）夹摇杆（对角行程少 30%）
- ❌ 不要为接入新开一条飞控路径（必须走 `ShipHandling` / `FlightControl`）
- ❌ 不要把 `delay` / 定时协程当关节驱动（要在 Stage 的每帧 tick 里写）
- ❌ 不要把 Tripo 版的 `spatial.scale` 套到 v3 上
