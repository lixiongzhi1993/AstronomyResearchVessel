# 待部署模型列表（2026-11-30）

本文件只回答一件事：**这些模型文件在哪、部署时要乘多少、朝哪、原点在哪、还欠什么**。
来历（提示词、额度、重做经过、已知缺陷）在各自目录的 `SOURCE.md`，本文不复述。

- 状态总口径：**全部已生成、全部未接线**（工程里没有任何 Kotlin 加载它们）。
  所以本表不是"已完成清单"，是**接线工单的输入**。
- 表内 8 个 GLB 体积合计 **8.96 MB**（第 3 项推杆属同批外设，未在需求里点名，一并列出）。
- 所有路径都是**仓库内相对路径**，工程内根目录是 `app/src/main/assets/`。

---

## 一、总表

| # | 模型 | 工程内路径（加载这个） | 体积 | 面数 / 材质 / 贴图 | 世界尺寸（米） |
| --- | --- | --- | --- | --- | --- |
| 1 | 飞行摇杆 | `app/src/main/assets/cockpit/joystick.glb` | 2.30 MB | 7,380 / 1 / 2048² + MR 1024² | 0.204 × 0.290 × 0.196 |
| 2 | 中央仪表台 | `app/src/main/assets/cockpit/console.glb` | 2.50 MB | 6,832 / 1 / 2048² + MR 1024² | 0.604 × 0.350 × 1.094 |
| 3 | 加速推杆（同批外设） | `app/src/main/assets/cockpit/throttle.glb` | 2.29 MB | 7,681 / 1 / 2048² + MR 1024² | 0.327 × 0.200 × 0.268 |
| 4 | 地面低空飞行器 | `app/src/main/assets/vehicle/hover_lowalt_v1.glb` | 0.23 MB | 7,120 / 1 / 1024² | 4.600 × 2.564 × 4.600 |
| 5 | 传送门门框（瘦身版） | `app/src/main/assets/portal/portal_frame_slim_v1.glb` | 0.90 MB | 7,968 / 1 / 2×1024²（底色 + 自发光） | 1.700 × 2.200 × 0.300 |
| 6a | 望远镜 · 整机（带 `YawJoint` / `PitchJoint` 节点层级，**推荐**） | `app/src/main/assets/telescope/telescope_rigged_v3.glb` | 0.58 MB | 3,274 / 4 / 各 1×1024² | 0.846 × 1.602 × 1.391 |
| 6b | 望远镜 · 底座（不转） | `app/src/main/assets/telescope/telescope_base_v3.glb` | 0.24 MB | 888 / 1 / 1024² | 0.846 × 1.215 × 0.744 |
| 6c | 望远镜 · 叉架（随方位轴转） | `app/src/main/assets/telescope/telescope_fork_v3.glb` | 0.21 MB | 432 / 1 / 1024² | 0.370 × 0.305 × 0.160 |
| 6d | 望远镜 · 镜筒（俯仰） | `app/src/main/assets/telescope/telescope_tube_v3.glb` | 0.29 MB | 1,776 / 1 / 1024² | 0.274 × 0.246 × 1.391 |
| 6e | 望远镜 · 控制屏（不转） | `app/src/main/assets/telescope/telescope_screen_v3.glb` | 0.20 MB | 178 / 1 / 1024² 底色 + 1024² 自发光 | 0.235 × 0.140 × 0.048 |

sha256（前 16 位，用于核对拷进包里的就是这一版）：

```
cockpit/joystick.glb                  40cc2389d7bfb409
cockpit/console.glb                   48b55429e1272789
cockpit/throttle.glb                  fcb5fd28d7fd439d
vehicle/hover_lowalt_v1.glb           fb22291cc9a18312
portal/portal_frame_slim_v1.glb       077c4823feec363a
telescope/telescope_base_v3.glb      447d26b57b141769
telescope/telescope_fork_v3.glb      c5a2081d95808bf8
telescope/telescope_tube_v3.glb      9c9ed3b00e3b9b7c
telescope/telescope_screen_v3.glb    a046f53428ad81a8
telescope/telescope_rigged_v3.glb    aadbeae46166623c
```

---

## 二、逐件部署参数

### 1. 飞行摇杆 `cockpit/joystick.glb`

| 项 | 值 | 说明 |
| --- | --- | --- |
| 导入缩放 | **× 0.2901** | 原始 GLB 最长轴归一到 1.000，不缩放就是 1 m 高的杆 |
| 落位补偿 | **Y += 0.145** | 原点在**几何中心**，不做这一步会陷进台面 |
| 朝向 | 本地 **+X** 为正面（推定） | Tripo 单图生成约定；**首次进场景先试 0° / 90° / 180° 三档**，确认握把朝玩家再写死 |
| 可动性 | **单网格，无独立杆节点** | 要做推拉 / 侧倾得本地切网格或另做骨架，当前不做，先接静态摆件 |
| 建议位置 | 玩家左前方 `(x=+0.38, z=−0.42)` 米（布局草图） | 按臂展再调 |

### 2. 中央仪表台 `cockpit/console.glb`

| 项 | 值 | 说明 |
| --- | --- | --- |
| 导入缩放 | **× 1.0944** | 目标高度 0.35 m |
| 落位补偿 | **Y += 0.175** | 原点在几何中心（Y ±0.160） |
| 朝向 | 本地 **+X** 为正面（推定） | 同上，先试三档 |
| 局部特征坐标 | 左托盘圆心 `Z≈+0.31, X≈−0.075, r≈0.124`<br>右托盘圆心 `Z≈−0.30, X≈−0.078, r≈0.134` | 单位米，**模型局部**；全息锚点放在盘面之上 2–4 cm |
| 中间屏幕 | 黑色面板上方留 3–5 mm | 虚拟屏（Compose 面板 / 贴图面）贴这里 |
| 联动 | 推杆 / 摇杆放仪表台**前缘之外**两侧 | 不塞进托盘 |

### 3. 加速推杆 `cockpit/throttle.glb`（同批，未单独要求但属同一套）

| 项 | 值 |
| --- | --- |
| 导入缩放 | **× 0.3274**（目标高度 0.20 m） |
| 落位补偿 | **Y += 0.100** |
| 朝向 | 本地 +X 为正面（推定，同摇杆） |
| **不要做** | 别在底座上补速度刻线 / 贴片：0.20 m 高铺 1024² 贴图，一道刻线只有 1–2 px，且刻度是会变的状态 ⇒ 读数归虚拟屏 / HUD |
| 建议位置 | 玩家右前方 `(x=+0.38, z=+0.42)` 米 |

### 4. 地面低空飞行器 `vehicle/hover_lowalt_v1.glb`

| 项 | 值 | 说明 |
| --- | --- | --- |
| 导入缩放 | **× 1.0（不要再缩放）** | 几何已按真实米建好，4.6 m 长宽 |
| 原点 | **底面 y = 0、水平居中** | 直接摆在落点即可 |
| 朝向 | 机头 **−Z**，+Y 向上 | 导入不需要额外旋转 |
| 已知 | 左右不对称（镜像顶点吻合 0.8%）、长宽比 1.0（翼展 = 机长 = 4.6 m） | 要塞进普通门洞 / 车库，按 `spatial.scale` ×0.52（⇒ 2.4 m 见方），**几何不用重做** |

### 5. 传送门门框（瘦身版）`portal/portal_frame_slim_v1.glb`

| 项 | 值 | 说明 |
| --- | --- | --- |
| 导入缩放 | **× 1.0** | 已是 1.700 × 2.200 × 0.300 m |
| 原点 | **底面 y = 0、X/Z 居中** | |
| 朝向 | 正面 **−Z**（穿过方向是 −Z → +Z） | |
| 门洞净尺寸 | **1.190 × 1.911 m**，门槛高 **0.124 m** | 走进去要抬脚；飞行器缩到 2.4 m 见方**仍穿不过**，要同时用就再缩 |
| 贴图 | 2 张 1024²（底色 + 自发光） | 自发光是门洞内壁 / 正面细边 |

### 6. 天文望远镜（三份一套，`telescope/`）

| 项 | 值 |
| --- | --- |
| 导入缩放 | **三份都是 × 1.0**（按真实米建，整机高 1.600 m） |
| 支架原点 | 底面中心 `y = 0`，对称面 `x = 0` |
| 镜筒原点 | **关节轴心**（已烘进去）⇒ 挂到支架下写 `position = (0, 0, 0)`，**不要**再加关节坐标 |
| 关节 | 支架本地 **`(0, 1.455, 0)` m**，绕**本地 X**，正角 = 抬头（前端 −Z 抬起） |
| 俯仰可用区间 | **−40° … +70°**（逐 10° 射线奇偶判据；+80° 尾部撞立柱、−50° 前端撞叉架基座） |
| 目镜朝向 | 镜筒本地 **+Y**（90° 天顶镜，垂直镜筒朝上） |
| 控制屏 | 支架子节点，枢轴 **`(0.318, 1.150, 0.055)`**；绕 Y +162°、再绕本地 X +24°，面向观测者站位 `(0.06, 1.52, 0.85)` |
| 控制屏用途 | 后续贴实时预览画面 + 精细调节；屏面 0.186 × 0.112 m 独占图集 `TILE_SCREEN` 格，换图只动那一格 |
| 不含 | **方位轴（绕 Y）**，应由外层容器承担 |

```kotlin
// 接线时的最小片段（关节已烘进镜筒原点）
tubeEntity.setLocalPosition(Vector3(0f, 0f, 0f))
tubeEntity.setLocalRotation(Quat.fromAxisAngle(Vector3(1f, 0f, 0f), pitchRad))  // pitch 夹在 −0.70…+1.22 rad
screenEntity.setLocalPosition(Vector3(0.318f, 1.150f, 0.055f))                 // 再叠「绕 Y 162° + 绕本地 X 24°」
```

---

## 三、部署前必查（按顺序）

1. **缩放在导入时就做掉**：三件外设是"原始单位 + scale"，飞行器 / 门框 / 望远镜是"真实米、scale = 1"。
   两套约定混用会出现 1 m 高的摇杆或 4 m 高的望远镜。
2. **外设的正面朝向未验证**：摇杆 / 仪表台 / 推杆都只是"推定 +X 朝前"。
   第一次进模拟器**只做一件事**：绕 Y 试 0° / 90° / 180°，看握把与面板是否朝玩家，然后把角度写死。
3. **2048² 贴图的首帧代价未测**：三件外设各 2×（albedo 2048² + MR 1024²），
   估约 48 MB 未压缩纹理。KB C87 量过我们自己 CPU 建 1024² 要 1.04–1.20 s 且在主线程；
   GLB 内嵌 2048² 由运行时加载是否同样阻塞**未测** —— 接进去第一件事就是量这一跳。
4. **望远镜俯仰要夹紧**（−40°…+70°），超了会穿进支架；**方位还要另外接一层**。
5. **传送门门槛 0.124 m**、门洞 1.190 m 宽：摆放时别让门槛与地面高差被忽略。

---

## 四、还没做的（不是文件缺失，是逻辑缺失）

| 缺什么 | 影响哪几件 |
| --- | --- |
| 没有任何 Kotlin 加载 / 摆位代码 | 全部 8 个 GLB |
| 仪表台三件的可动性（推拉 / 侧倾） | 摇杆、推杆（都是单网格，需切网格或派生骨架） |
| 仪表台屏幕 / 虚拟屏的贴图面与数据源 | 仪表台、推杆刻度 |
| 望远镜的方位 / 俯仰接线与屏幕贴图替换 | 望远镜五份（整机 + 四份拆件） |
| 传送门穿越判定 / 变色 / 过门事件 | 传送门 |
| 飞行器的悬停 / 起降 / 驾驶接入 | 飞行器 |

---

## 五、纯路径清单（拷给部署脚本用）

```
app/src/main/assets/cockpit/joystick.glb
app/src/main/assets/cockpit/console.glb
app/src/main/assets/cockpit/throttle.glb
app/src/main/assets/vehicle/hover_lowalt_v1.glb
app/src/main/assets/portal/portal_frame_slim_v1.glb
app/src/main/assets/telescope/telescope_rigged_v3.glb
app/src/main/assets/telescope/telescope_base_v3.glb
app/src/main/assets/telescope/telescope_fork_v3.glb
app/src/main/assets/telescope/telescope_tube_v3.glb
app/src/main/assets/telescope/telescope_screen_v3.glb
```

## 六、相关文档

| 文档 | 内容 |
| --- | --- |
| [`app/src/main/assets/ASSETS.md`](../../app/src/main/assets/ASSETS.md) | 三件选定资产的路径 / 尺寸 / 朝向速查 |
| [`app/src/main/assets/cockpit/SOURCE.md`](../../app/src/main/assets/cockpit/SOURCE.md) | 仪表台三件套的来历、材质三轮优化、缩放与摆放 |
| [`app/src/main/assets/vehicle/SOURCE.md`](../../app/src/main/assets/vehicle/SOURCE.md) | 飞行器提示词与归位过程 |
| [`app/src/main/assets/portal/SOURCE.md`](../../app/src/main/assets/portal/SOURCE.md) | 门框标准版 / 瘦身版取舍 |
| [`app/src/main/assets/telescope/SOURCE.md`](../../app/src/main/assets/telescope/SOURCE.md) | 望远镜造型依据、公开模型取舍、关节与屏幕约定 |
