# BUG-0245：目镜孔里一直没有画面（像面挂在镜筒中段、且被孔壁挡死）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-02 |
| 最后更新 | 2026-12-03 |
| 状态 | 已修复（第 4 次复现做了结构性修复：侧向门槛按**头显位姿**口径重定 + 跟随间隙抬到近裁剪面之外 + 间隙可现场标定） |
| 复现次数 | 4（2026-12-02 孔内全黑；2026-12-03 用户「位置太深」；2026-12-03 用户「摄像机进筒后看不到画面」；2026-12-03 用户真机「自适应目镜显示屏未实现」） |
| 影响模块 | `telescope`（目镜像面 / 接近显隐 / 像面位置）· `debug`（截图 A/B 后门、`telescope eye` / `telescope gap`） |
| 回归锁 | `TelescopeEyepieceViewTest`「可见带覆盖玩家站位到目镜的常见距离」+ `TelescopeImageStyleTest` + **`TelescopeEyepiecePlaneTest`（12 分支，含 IPD/2 单眼贴目镜）** + 模拟器 `telescope image on|off` 同机位 A/B |
| 相关文档 | [修改报告](../changes/2026-12-02-telescope-real-observation-image.md)、[第三次的修改报告](../changes/2026-12-03-telescope-eyepiece-tracking-and-starfield-clarity.md)、方案 §5.10 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `目镜内没有画面` / `孔里是黑的` / `看不到星空` / `像面 顶点=492` 但画面全黑 / `eye on` 也没用 / `目镜锚点` / `EYEPIECE_OFFSET_Z_M` / **`头伸进目镜筒后画面没了` / `屏幕跑到相机后方` / `TelescopeEyepiecePlane`** / **`自适应目镜显示屏未实现` / `跟随=否` / `侧向=32` / IPD / 单眼贴目镜 / `telescope gap`** | 检索用 |

**可观察的行为**：

- 玩家贴近望远镜、低头看目镜孔（用户截图 1：整个眼杯占满画面），孔内**只有一片黑**，
  能看出"一个小黑柱"的轮廓，看不到任何星空 / 天体。
- `telescope status` 同时报 `像面 已应用=N帧 顶点=492`（网格确实建了、也写了），
  `telescope eye on`（强制距离 0 m、可见度 1.00）后**画面仍然不变**。

**不成立的行为**（排除误解）：

- 不是"没建网格"：`顶点=492`、`已应用` 帧数每帧递增。
- 不是"淡入淡出把它藏了"：`telescope eye on` 把可见度压到 1.00 后仍然黑。
- 不是"平台没画加法混合"：支架屏同一帧的星点画得出来（同一套 `UnlitMaterial(ADD)`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，Emulator 6.2.1 / SDK 6.2.8） |
| 前置 | 望远镜已装；`telescope eye on`（强制贴近目镜） |
| 步骤 | 1. `telescope`（读 `目镜锚点` 与 `像面`） 2. `telescope image off` 拍一张 3. `telescope image on` 再拍一张 4. `tools/emulator/shot.py --diff` |
| 触发概率 | 必现 |

## 3. 根因（四条，各自单独成立）

**一句话**：目镜锚点被放在镜筒**中段**（Z 少写 0.652 m），像面又被塞进 106 mm 深的孔里 30 mm，
再加上"从站位看就淡出"的距离口径 —— 三处叠加，孔里永远没有光。

### 3.1 主因：目镜锚点的 Z 写成 0（`TelescopeMountRig.EYEPIECE_OFFSET_Z_M`）

- 资产事实：眼杯在镜筒本地 `z = 0.625…0.679`（`tools/asset/build_telescope.py` 的
  `DIAGONAL_CENTER_Z_M = 0.652`；GLB 顶点实测 `z≈0.65` 处 `y = 0.125…0.145`）。
- 代码事实：`EYEPIECE_OFFSET_Z_M = 0f`，注释写"目镜就在俯仰轴正上方，不前后偏"。
- 后果：`TelescopeEyepieceAnchor` 落在镜筒中段上方 **3.5 cm 的空中**，像面盘、
  准星、接近距离全部跟着偏了 **0.652 m** —— 玩家从真目镜孔看进去，孔里当然什么都没有；
  那张盘则悬在镜筒上方（侧看是"孔外飘着一点星光"，见 §6 的取证）。
- 同一错误还传染到光学读数：`TelescopeObservation.EYEPIECE_SETBACK_M = 0.147`，
  把"眼杯高出俯仰轴的高度"当成了"沿光轴的后退量"。

### 3.2 像面嵌进孔内 30 mm ⇒ 接收角只有 31°

孔是 106 mm 深、内径 36 mm 的直筒。盘放在 30 mm 处时，只有视轴与孔轴夹角
`atan(18/30) ≈ 31°` 以内才看得见。玩家站在望远镜前低头看，视轴与孔轴差 **60–70°**
（眼高 1.6 m、眼杯 1.38 m、水平距 0.5 m）⇒ 孔里必然黑。

### 3.3 淡出带把站位排除在外（`TelescopeEyepieceView`）

旧口径 `≤0.38 m` 全显 / `≥0.62 m` 全隐，而实测站位到眼杯是 **0.57–0.67 m** ——
正好落在淡出带里（`可见度=0.37`，或干脆 0.00）。

### 3.4 显隐写在了没有 `ModelComponent` 的根实体上（取证后门也是坏的）

`applyVisibility()` 给 `root`（纯 `Entity()`）写 `isVisible`，而 `setEntityVisible`
在组件缺失时静默忽略 ⇒ **"离开望远镜就隐藏像面"从来没生效**，
`telescope image on|off` 的 A/B 也因为"关不掉"而得到 `平均差 = 0.000`，
把 3.1–3.3 的真实缺陷掩盖成了"看不出画没画"。

### 3.5 侧向门槛按"渲染眼"取，而平台给的是"两眼中点"（第 4 次复现的主因）

- 平台事实：`HMDTrackingProvider.latestData.hmdPose.position` 是**头显位姿**，
  近似两眼中点，不是左右眼各自的渲染位（`EyeTrackingProvider` 只有一个合成眼位，
  且真机是否给数据未核实 —— `docs/knowledge-base/pico-emulator/06-api-surface.md` §6.2）。
- 几何事实：玩家把**一只眼**贴到 36 mm 的孔口上时，两眼中点必然横向偏出孔轴
  `IPD/2 ≈ 0.031–0.035 m`（成年人瞳距 62–70 mm）。
- 代码事实（旧值）：`ENGAGE_LATERAL_M = 0.018`（= 观察孔半径）。`sqrt(x²+z²) ≈ 0.032 > 0.018`
  ⇒ `offsetY()` 直接返回静止位 ⇒ **像面一次都没跟随过**。
- 后果与第 3 次完全同形：相机一进筒就落在像面后面，头显里看到的是空筒；
  而且这次**没有任何日志报警**（`跟随=否` 只出现在 `telescope status` 里，用户看不到）。
  用户的原话因此是「自适应目镜显示屏未实现」——"跟没做一样"。

**为什么这条必然躲过单元测试**：第 3 次的 8 个分支全部用合成眼位 `(0, y, 0)`（侧向 = 0），
没有一个用例描述过"眼位横向偏出孔轴"这条路径；而真机上**所有**眼位都是偏的。

### 3.6 跟随间隙 5 mm 落在近裁剪面里侧（第 4 次的第二条独立风险）

- 像面是**几何面**，不是后期叠加的 UI。几何离相机比**近裁剪面**还近时会被整块切掉，
  玩家看到的不是"贴着眼的画面"而是"什么都没有" —— 与"没跟随"在头显里长得一模一样。
- 本平台的近裁剪面**不可设、也读不到**：深度精度反演给出 `0.043–0.086 m` 与 `0.11–0.14 m`
  两套不自洽的拟合值（`docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0.7），
  真值拿不到。5 mm 落在任何运行时的近裁剪面里侧。
- 这一条**不改变**"为什么用户什么都没看到"的判定（3.5 已经足够解释），但它决定
  "修完之后能不能真的看见" —— 所以必须同时处理，否则第 5 次复现只是时间问题。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `EYEPIECE_OFFSET_Z_M` `0 → 0.652`，`eyepieceWorldPositionM()` 的局部偏移补上 Z 分量 | `telescope/adapter/TelescopeMountRig.kt` |
| 2 | `EYEPIECE_SETBACK_M` `0.147 → 0.652`（沿光轴的后退量，不是高度） | `telescope/TelescopeObservation.kt` |
| 3 | 像面盘深度 `30 mm → 4 mm`（接收角 `31° → 77°`），盘边仍在孔壁内 | `telescope/adapter/TelescopeImageRig.kt` |
| 4 | 淡出带改成 `0.75 m` 全显 / `1.20 m` 全隐（站位可见） | `telescope/TelescopeEyepieceView.kt` |
| 5 | 显隐落到每个带 `ModelComponent` 的子实体上；隐藏时同时把材质不透明度压到 0 | 同上 `TelescopeImageRig` |
| 6 | 新增 `telescope image on|off` + `telescope` 读数里的 `目镜锚点=(x,y,z)m` | `debug/command/*`、`TelescopeAssemblyRig` |
| 7 | **（第 3 次复现的结构性修复）** 像面盘位置从"一次性写死"改成 **纯函数 + 每帧跟随**：`TelescopeEyepiecePlane.offsetY(eyeLocal)`（静止 `+0.5 mm`、贴眼恒定 `gap`、筒底 `−107 mm` 夹紧、侧向门槛内才跟随）；`TelescopeMountRig.stageToEyepieceLocalM()` 负责换系；`TelescopeAssemblyRig.update()` 每帧只写 `TransformComponent.Y`（不重建网格） | `telescope/TelescopeEyepiecePlane.kt`、`telescope/adapter/TelescopeImageRig.kt`、`TelescopeAssemblyRig.kt`、`TelescopeMountRig.kt` |
| 8 | **（第 4 次复现的结构性修复）** 侧向门槛 `0.018 → 0.050 m`：`IPD/2` 上界 `0.035` + 15 mm 对准余量。门槛的物理含义从"眼在孔半径内"改成"**头显中点**在孔轴附近"——平台给的位姿就是中点，门槛必须按中点定 | `telescope/TelescopeEyepiecePlane.kt`（`ENGAGE_LATERAL_M`） |
| 9 | 跟随间隙 `0.005 → 0.030 m`：把像面放到任何运行时近裁剪面之外，同时仍在孔内（孔深 106 mm 里还剩 76 mm 跟随行程） | 同上（`EYE_GAP_M`） |
| 10 | 新增 `ENGAGE_LOWEST_EYE_Y_M = −0.158`（筒底再低 5 cm）：门槛放宽到 50 mm 之后，"站在目镜轴线下方的头"也会落在侧向门槛内，必须按轴向高度补一条拒绝 | 同上 |
| 11 | 新增 `telescope gap <毫米>` 或 `off`（1…100 mm）：真机近裁剪面量不出来，只能在设备上逐档试 —— 5/30/60 mm 各试一次就能定档，公式不用改 | `debug/command/DebugCommand.kt`、`DebugCommandParser.kt`、`TelescopeAssemblyRig.debugForceEyeGap()`、`PortholeEditorHost` |

**不变式**（可断言）：

> 1. `目镜锚点` 的世界坐标必须落在资产眼杯上（镜筒本地 `(0, 0.147, 0.652)`）；
>    写成纯 +Y 偏移时，其到俯仰轴的水平距离必须是 `0.652 m` 而不是 0。
> 2. `opacityForDistance(0.66) == 1.0` 且 `opacityForDistance(1.5) == 0.0`。
> 3. `telescope image off` 与 `on` 的同机位截图**必须**求出非零差异（否则显隐链路又断了）。
> 4. **（第 3 次）** 像面盘位置只能是 `TelescopeEyepiecePlane.offsetY(eyeLocal)` 的结果：
>    `offsetY(null) == +0.0005`、`offsetY(眼在孔外) == +0.0005`、
>    `offsetY(y = 0) == −0.030`（= `−EYE_GAP_M`）、`offsetY(y ≤ −0.077) == −0.107`（触底后不再动）、
>    `lateral > 0.050` 一律回到 `+0.0005`。渲染层**不许**再出现像面 Y 的另一个来源。
> 5. **（第 4 次）** 侧向门槛必须按**头显中点**定：`offsetY(眼在 y = −0.020, x = 0.035) < +0.0005`（跟随），
>    且 `offsetY(眼在 y = −0.180, x = 0) == +0.0005`（站在轴线下不跟随）。
>    门槛若回到 `0.018`，这两条会同时失败 —— 这就是第 3 次为什么"公式对了、真机仍全黑"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `TelescopeEyepieceViewTest` | 可见带覆盖站位（0.66 m 全显、1.5 m 全隐） | 已通过（JVM） |
| `telescope` 读数 | `目镜锚点=(0.093, 1.384, -0.555)m`、`目镜 距离=0.572m 可见度=1.00`（旧：距离 2.02 m、可见度 0.00） | 模拟器已验证 |
| 同机位 A/B（`image off` vs `on`） | 差异块内平均差 `0.1 → 2.8`（像面深度 30 mm → 4 mm 时），最大单像素差 `169`；旧版 `0.000`（关不掉） | 模拟器已验证 |
| `TelescopeEyepiecePlaneTest`（第 3 次新增） | 8 分支全通过：静止 / 未进带 / 进带跟随 / 连续跟随 5 mm 间隙 / 触底夹紧 / 侧向拒绝 / NaN·Inf 保护 | 已通过（JVM） |
| `TelescopeEyepiecePlaneTest`（第 4 次新增 / 改写） | 12 分支全通过：新增「单眼贴目镜时两眼中点横向偏 `IPD/2 = 31 / 35 mm` 仍然跟随」「站在目镜轴线下方不跟随」；间隙类断言改为按 `EYE_GAP_M` 比较（不再硬编码 5 mm） | 已通过（JVM，`369 tests completed` 全绿） |
| 模拟器 `telescope gap` 后门 | `telescope gap 50` / `telescope gap off` 回执正确、`status` 的 `跟随间隙` 跟着变（这一条只证明后门通，不证明近裁剪面） | 模拟器已验证 |
| 真机「低头单眼贴目镜 → 孔里有画面」 | **需要用户在头显里复测**；若仍空筒，按 §6 用 `telescope gap 60` 继续抬间隙，并在回来时报告哪一档开始可见（= 真机近裁剪面） | 未验证 |
| 模拟器 `telescope eye` 扫描（第 3 次） | `0.05→像面 +0.5 mm`、`0.003→−4.0`、`0.000→−7.0`、`−0.05→−57.0`、`−0.100→−107.0`、`−0.150→−107.0`；跟随期间 `顶点=1953 / 上次重建=13.3 ms` 不变（不重建网格） | 模拟器已验证 |
| 人眼观感（孔里画面是否"像一张照片"） | — | 未验证 |

**未验证**：真机上"低头贴目镜"的实际视角（模拟器眼位固定）、画面亮度在人眼里的主观档位。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.telescope.TelescopeEyepieceViewTest" --tests "com.spacetraveler.telescope.TelescopeImageStyleTest" --tests "com.spacetraveler.telescope.TelescopeEyepiecePlaneTest"
.\tools\debug\send-command.ps1 "telescope"     # 读 目镜锚点 / 距离 / 可见度 / 像面y
# 第 3 次复现的回归判据：眼距扫描（负值 = 头伸进筒里）
foreach ($d in @("0.05","0.003","0.000","-0.05","-0.100","-0.150")) {
  .\tools\debug\send-command.ps1 "telescope eye $d"
  Start-Sleep -Milliseconds 400
  (.\tools\debug\send-command.ps1 "telescope status" | Select-String "像面").Line
}
.\tools\debug\send-command.ps1 "telescope eye off"
```

- 通过判据（间隙 = 产品值 `30 mm`）：`0.05 → +0.5 mm`、`0.003 → −27.0`、`0.000 → −30.0`、
  `−0.05 → −80.0`、更深的 `−0.100 / −0.150` 都停在 `−107.0`；任何一档"跟随期间 `上次重建` 变了"都算回归。
  改了 `EYE_GAP_M` 就按 `眼位 − 间隙` 重算这些数（判据是"每档都等于眼位减间隙，且不浅于筒底"）。

真机近裁剪面标定（**画面看不见时按顺序试**，只改间隙、不改公式）：

```powershell
.\tools\debug\send-command.ps1 "telescope gap 30"   # 产品值
.\tools\debug\send-command.ps1 "telescope gap 60"   # 仍看不见就往上抬
.\tools\debug\send-command.ps1 "telescope gap 90"
.\tools\debug\send-command.ps1 "telescope gap off"  # 回到产品值
```

- 通过判据：某一档开始"孔里出现星空" ⇒ 真机近裁剪面就在**上一档与这一档之间**，
  把 `EYE_GAP_M` 改成这一档（留 1 档余量）即可。全档都看不见 ⇒ 问题不在近裁剪面，
  回到 §3.5 查侧向门槛（看 `telescope status` 的 `侧向=` 与 `跟随=`）。

截图判据（必须两张都是"可用"帧，即没有半幅黑带）：

```powershell
.\tools\debug\send-command.ps1 "telescope image off"
python tools/emulator/shot.py .tmp-shots/x-off.png --burst 6
.\tools\debug\send-command.ps1 "telescope image on"
python tools/emulator/shot.py .tmp-shots/x-on.png --burst 6
python tools/emulator/shot.py --diff .tmp-shots/x-off.png .tmp-shots/x-on.png
```

- 通过判据：分块图里出现**一个**非零块（像面），且该块内平均差 ≥ 1.0；
  全 0 就是显隐链路又断了。

## 7. 踩坑教训

1. **锚点位置要对着资产量，不要对着"直觉"**：`+Y 0.147` 是"眼杯高出轴"，被当成了
   "眼杯的全部偏移"。凡是"某零件在资产里的位置"，都必须能从 GLB 顶点或构建脚本里读出三个分量。
2. **光学器件的可见性由几何决定**：一个 36 mm 的盘放在 106 mm 深的孔里，可见角度只有 31°。
   把盘放进孔里之前，先算接收角（`atan(r/depth)`），再决定放多深。
3. **"淡出带"要覆盖真实站位**：以"玩家会凑到 0.2 m"为假设设计的阈值，在模拟器 / 真机默认站位
   （0.6–0.7 m）下等于全隐。
4. **给没有 `ModelComponent` 的实体写 `isVisible` 是静默空操作**：这才是"取证后门也失效"的原因，
   它让 A/B 求差得到 0，差点把真实缺陷判成"画不出"。
5. **"眼位"要问清是哪只眼**：平台给的是**头显位姿（两眼中点）**，不是渲染眼。凡是拿眼位做
   空间判定的阈值（孔半径、对视距离、遮挡），都要按"中点离孔轴有 `IPD/2`"重算一遍；
   单测若只用 `(0, y, 0)` 合成眼位，就永远覆盖不到这条路径 —— 要显式加一例 `x = 0.035`。
6. **"贴脸 5 mm"在几何面上不是设计参数，是平台参数**：近裁剪面读不到时，任何小于它的
   距离都等于"没画"。先用可调后门（`telescope gap`）在目标设备上二分，再定常量。

**如果只能留一句**：先量资产、再算接收角、最后才谈显隐 —— 顺序错了，三个都对也会全黑。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-02 | 模拟器 | 站到望远镜前低头看目镜 | —（首次；上一轮只把可见度阈值放宽到 0.38 m，没查锚点位置与孔深） | 本次新增 `目镜锚点` 读数与 `telescope image` 后门，才量出 Z 少 0.652 m |
| 2 | 2026-12-03 | 模拟器 + 用户真机观感 | 凑到眼杯前看孔内 | 上一次只按"接收角"判据把盘放到孔内 1.5 mm（注释口径），**没扣掉锚点比眼杯顶高 2 mm 的账**（实际盘面已在孔口上方 0.5 mm，注释与读数都读错），也没算"盘面与顶圈几乎共面的构图" | 新增 `ANCHOR_ABOVE_RIM_M = 0.002` / `PLANE_ABOVE_RIM_M = 0.0025`：盘面抬到孔口**上方 2.5 mm**，日志改报 `孔口之上=2.5mm（锚点偏移 +0.5mm）` |
| 3 | 2026-12-03 | 用户真机（头显里把头伸进目镜筒） | 顺着孔轴贴眼看 → 盘面落在相机后方，画面整个消失（用户图 2 只有筒壁） | 前两次都在修"盘的**绝对位置**对不对"，从未把"眼位是变量"当输入：盘位置是一次性常量写进锚点，没有任何地方读眼位。**没有任何测试描述过"眼位越过盘面"这条路径** | 新增纯函数 `TelescopeEyepiecePlane`（眼位 → 盘偏移）+ 每帧跟随（静止 `+0.5 mm` / 贴眼恒定 `5 mm` / 筒底 `−107 mm` 夹紧 / 侧向 `18 mm` 不跟随）；`telescope eye` 放开负值以便在模拟器上扫描这条路径 |
| 4 | 2026-12-03 | 用户真机（装上新包后单眼贴目镜） | 孔里仍然空筒，用户判定「自适应目镜显示屏未实现」（截图：眼杯 + 深黑筒内壁，没有任何星空） | 第 3 次把"眼位是变量"补进来了，但**门槛是按"渲染眼在孔轴上"算的**：平台给的是两眼中点，单眼贴目镜时侧向恒为 `IPD/2 = 31–35 mm > 18 mm`，跟随分支一次都没进；而 8 条单测全用 `(0, y, 0)` 合成眼位，侧向恒为 0，**结构上不可能覆盖这条路径**。另外 5 mm 间隙落在近裁剪面里侧，即使跟随成功也可能什么都看不见 | ① 侧向门槛 `18 → 50 mm`（按头显中点口径重定）+ 新增轴向下限 `−0.158 m` 挡住"站在轴线下方的头"；② 跟随间隙 `5 → 30 mm`（抬到近裁剪面之外，孔内仍有 76 mm 路程）；③ 新增 `telescope gap <毫米>` 或 `off` 现场标定真机近裁剪面；④ 单测补 `IPD/2 = 31 / 35 mm` 两例与"轴线下不跟随"一例，间隙类断言全部改成引用 `EYE_GAP_M` |

## 9. 未决 / 边界

- **已定（2026-12-03 第三次）**：像面深度**不再是常量**，而是眼位的函数
  （`TelescopeEyepiecePlane.offsetY`）：眼在筒外 → 孔口**上方 2.5 mm**（静止位，与第二次的结论一致）；
  眼贴进筒内 → 恒定让出 `gap`；筒底 `−107 mm` 夹紧；侧向超门槛不跟随。
- **已定（2026-12-03 第四次）**：`gap` 的产品值 = `30 mm`（用户的 `5 mm` 在近裁剪面里侧，
  属于"写了也看不见"的取值）。门槛按**头显中点**定 = `50 mm`，另加轴向下限 `−0.158 m`。
- **未定**：真机的近裁剪面到底是多少 —— 只能靠 `telescope gap` 在设备上二分，
  这次没有设备读数，所以 `30 mm` 是"按拟合区间下限再打折"的选择，不是实测值。
- 支架屏与目镜像面现在共用 `TelescopeImageStyle`，且**光点尺寸也共用同一个公式**
  （`displayRadiusM`：点源 `1.8×`、最小可见半径 = 视场半径 `1.94%`、天体不乘增益）。
  支架屏的暗星因此比 2026-12-02 粗约 1.7 倍；2026-12-03 第三次把核心软边 / 光晕 / 星芒都收紧
  （详见[第三次的修改报告](../changes/2026-12-03-telescope-eyepiece-tracking-and-starfield-clarity.md) §2.2），
  人眼观感仍待确认。
- 两块屏的画面**亮度**口径尚未统一（几何与尺寸已统一）。
