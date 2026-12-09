---
name: emulator-screenshot
description: >-
  在 PICO Emulator 上做截图取证：用 adb / 模拟器截图 API 拿到含空间画面的一帧，
  连拍筛帧、A/B 逐块求差、ASCII 预览、全黑全白故障判定，并说明模拟器视角（相机）
  没有可用设置 API、需要用「假想眼位 / 移动内容」代替。在需要截图、截屏、视觉回归、
  取证「画面到底画出来没有」、或想换一个观察视角时使用。
---

# 模拟器截图取证

**唯一入口：`python tools/emulator/shot.py`。不要抓模拟器窗口。**

它一次解决四件事：选对采集通道、连拍筛掉黑帧、判定这张图能不能用、A/B 对比。

## 一、为什么不能抓窗口（先看这张表，别再重走一遍）

| 方式 | 实测结果 | 档位 |
| --- | --- | --- |
| **`adb shell screencap -p`**（工具默认） | ✅ 2064×2208，含空间层 | `模拟器已验证` |
| **`adb emu screenrecord screenshot <绝对目录>`**（工具 `--method emu`） | ✅ 与上一条**内容一致**（同帧逐像素差 0.19/255） | `模拟器已验证`（2026-11-04） |
| 宿主 `ImageGrab` / `CopyFromScreen` 抓窗口 | ❌ **白屏**（均值 243/255、方差 27） | `模拟器已验证`（2026-11-04） |
| `adb shell screencap --spatial` | ❌ 本机 `screencap` 不认这个参数（`unrecognized option`） | `模拟器已验证`（2026-11-04） |
| `screencap -d 2`（那个 VirtualDisplay） | ❌ `Display Id '2' is not valid` | `模拟器已验证`（2026-11-04） |
| `PrintWindow` + `PW_RENDERFULLCONTENT` | ✅ 能拿到真画面，但只有窗口尺寸（682×761）；仅兜底 | `模拟器已验证`（2026-11-04） |

结论：**默认走 adb**；只有当 adb 连不上、或需要连模拟器工具栏一起看时才用 `--method window`。

## 二、标准姿势

```powershell
# 1. 单帧
python tools/emulator/shot.py .tmp-shots/shot.png

# 2. 连拍取证（做判断必须用这个）
python tools/emulator/shot.py .tmp-shots/review/best.png --burst 8 --hide-panels

# 3. 看不到图时先看 ASCII（比肉眼猜可靠）
python tools/emulator/shot.py .tmp-shots/shot.png --ascii 72

# 4. A/B：改了参数前后各拍一张，逐块求差
python tools/emulator/shot.py --diff .tmp-shots/before.png .tmp-shots/after.png

# 5. 只要局部（例如只看舷窗）
python tools/emulator/shot.py --crop 700,600,600,600 .tmp-shots/porthole.png
```

`--hide-panels` 会先发 `panel hide` + `tablet hide`，拍完自动恢复——这是本项目取证的默认姿势，
因为 2D 首页面板悬在正前方约 1.5 m，不收起会把窗内观感挡掉一半。

## 三、判读纪律（比工具本身重要）

| 情况 | 怎么判 |
| --- | --- |
| 全黑（均值 < 2） | **截图通道坏了**，不是应用没渲染。先截一次 2D 首页做对照（KB C21） |
| 全白（均值 > 235 且方差 < 12） | 宿主抓屏被 GPU 合成层挡住，改用 `--method adb` |
| 连拍 8 张全一样且都是房间 | 画面确实是静态房间，不是"空间层没进图" |
| 连拍全一样、**调试通道 8766 连不上**、logcat 里只有 `RES: 资源监视器已启动` | 很可能停在 **2D 启动界面**（「启动游戏」按钮），Stage 还没打开 ⇒ 没有 `DEBUG-CMD`、没有世界日志。先语义点击进门：`npx pico-cli interact act --package com.spacetraveler --text "启动游戏" --action click --format json`，再确认 `DEBUG-CMD: 指令通道已监听`（2026-12-08 实测） |
| 连拍全部逐像素相同（`mean|d| = 0`）但场景明明在变（`status` 里船头 / 距离在变、`PxrMetric FPS ≥ 50`） | **截图管道冻结**，不是应用没画（KB **C93**）：三条通道（`adb emu screenrecord screenshot` / `pico-cli capture screenshot` / 宿主 `PrintWindow`）会一起返回同一张旧帧，只有重建 Stage（`egress` / `board`）才换一张新的冻结帧。**5 s 量级的过程（扑面 / 换带 / 起降过渡）在本机拿不到逐帧证据**，判据落日志，别再换通道重试 |
| 单张截图里没看到某个物体 | **不能**下"没渲染出来"的结论（KB C20），必须连拍或做前后对比 |
| 改了参数 / 高度，连拍帧却几乎不动（如气巨 `land 3000` vs `land 20000` 只有 0.086/255），且改前那对帧 MD5 相同 | 长跑后截图管道已冻结（KB C93）：`land` 只挪船、**不重建 Stage**。每个机位前先 `egress` → `board` 重建一次 Stage（重建后 burst 内均值才会逐帧变化），再摆位取景 |

档位纪律：模拟器截图能证明「画出来了 / 位置对不对」，**不能**证明帧率、观感、真机效果。

### 3.1 一次只能有一个会话取证（2026-11-22 实测踩坑，KB C80）

`shot.py --burst` 把中间帧写在**共用的** `.tmp-shots/burst/f*.png`，最后把最佳帧拷到你给的目标名。
两个会话同时跑，对方会覆盖 `burst/`，你拷出来的"最佳帧"可能是**别人的帧** —— 而且看不出来。

实测证据：`verify-3Mm-0015.png` 与另一会话早 22 s 写的 `t2-30k-b.png` **MD5 完全相同**；
`ab-halo-on.png` 与 `sea-final.png` 同 MD5。两份"独立的 A/B"其实来自同一帧。

动手前做三件事：

1. `adb devices` 看有没有设备在被人用；再看 `.tmp-shots/` 有没有**别人刚写的名字**；
2. 拍完立刻 `Get-FileHash` 自己的图和最近的图对比，**MD5 重复就去查是谁写的**；
3. `burst/f*.png` 的 mtime 必须落在我这次 burst 的时间窗内。

## 四、想换一个观察视角怎么办（相机）

**模拟器没有可用的相机位姿 API。** 已查证（2026-11-04）：

> **2026-11-27 补正**：上面这句只对 `adb emu` 与模拟器窗口按钮成立 —— **`pico-cli capture camera move`
> 可以注入头部位姿**（`in-place` 增量转向 / `move` 平移），见 §4.2。需要"抬头看天 / 转到某个方位"时优先用它，
> 不必改内容。

- `adb emu help` 的 36 条控制台命令里没有任何 XR / 相机 / 位姿命令；`adb emu qemu monitor` 返回
  `QEMU support no longer available`。
- 官方模拟器文档四篇（是什么 / 与真机差异 / UI 调试 / 手部追踪）都没有视角设置。
- 模拟器窗口底部工具栏确实有 `camera_pitch_button` / `camera_rotation_button` /
  `horizontal_pan_button` / `vertical_pan_button` / `camera_reset_button`（UIA 可点到），
  但实测**打开它们并拖动宿主鼠标，画面逐像素不变**、应用侧眼位读数也不变（`porthole side`
  恒为 4.60 m）。**不要指望用它移动视点。**
- 宿主内部确有 `xr_head_rotation` / `xr_head_movement` / `xr_viewport_mode` 这条 QEMU 通道
  （`XrDeviceModel`），但它走的是模拟器前端 ↔ QEMU 的私有 qemud 链路，**没有对外暴露**。

所以换视角要靠**改内容**，不是改相机：

| 想看什么 | 用什么调试指令 |
| --- | --- |
| 舷窗报 `显示=玻璃 Portal=未挂` | **先 `porthole attach <id> front`**（窗面形态卡在 `DETACHED_GLASS` 时 Portal 根本不会挂，见下方 §四点五） |
| 站到墙外看舷窗 | `porthole side <x> <y> <z>`（假想眼位试算）+ `porthole force back` |
| 把某颗天体摆到正前方 | `face star` / `face body <下标>` |
| 把船掉头（整片星空跟着转） | `turn <偏航°> <俯仰°> [翻滚°]` |
| 准星对准某扇窗 | `nav aim window` |
| 让某个世界点出现在视野中心 | `nav aim <x> <y> <z>` |

### 四点五、舷窗取证：`Portal=未挂` 先查窗面形态，别去摆行星

2026-11-25 实测：`porthole side` 报 `显示=玻璃 Portal=未挂`，`porthole force back` 也不变，
logcat 里是 `PORTHOLE-RENDER: 舷窗 id=1 窗面形态 -> DETACHED_GLASS` ——
窗没挂在房间的准入墙上（模拟器房间扫描给的墙面和上次摆放的位置对不上），
**跟飞船贴在行星表面、离地多高都没有关系**。修法是重新挂一次：

```powershell
.\tools\debug\send-command.ps1 "room surfaces"          # 墙 10→准入 10 才有得挂
.\tools\debug\send-command.ps1 "porthole attach 1 front" # 换成前墙
.\tools\debug\send-command.ps1 "porthole side"           # 必须报 Portal=开 / 显示=星空
```

挂上之后再 `panel hide` + `tablet hide` + `face escape`，窗区亮度会从"玻璃/舱壁"的
0.5 以上掉到 **0.07 上下**（深空），这时取到的帧才是"窗外的天"。

**仍然拿不到的东西**：项目没有"把船头/窗面对准某个天球方向 (l, b)"的调试指令，
`face window` 只接 `body` / `star`。想拍银道带只能 `turn` 盲扫，而转艏会同时转动
太阳方向（舱壁受光变化）并可能把恒星本体摆进窗框（p90 = 1.000 饱和），
固定屏幕框里的亮度因此**不能**当作"带亮不亮"的判据。

**唯一可能"重放一段人工视角操作"的东西**是 `adb emu automation record <file>` /
`adb emu automation play <file>`（录制 / 回放设备状态宏）；本项目尚未用过，写结论前先实测。

### 4.2 相机位姿注入：`pico-cli capture camera move`（2026-11-27 实测可用）

```powershell
# 抬头 35°（增量，不是绝对俯仰）
Set-Content -Encoding ascii .tmp-shots\up35.json '{"version":1,"intent":{"kind":"in-place","view":{"horizontalDegrees":0,"verticalDegrees":35}}}'
pico-cli capture camera move --intent-json "@.tmp-shots/up35.json"

# 原地平移 3 m（⚠️ 移动的是物理头部，会触发护界）
Set-Content -Encoding ascii .tmp-shots\fwd3.json '{"version":1,"intent":{"kind":"move","direction":"forward","distanceMeters":3}}'
pico-cli capture camera move --intent-json "@.tmp-shots/fwd3.json"
```

| 项 | 事实 | 档位 |
| --- | --- | --- |
| 转向 | `verticalDegrees` / `horizontalDegrees` 是**增量**；应用侧 `surface world` 的 `forward` 逐次跟随（−0.01 → +0.56 ⇒ +34°） | `模拟器已验证` |
| 平移 | `kind=move` 改的是**头部物理位置**（Stage 位姿 z −0.02 → 2.886 对应 3 m） | `模拟器已验证` |
| 平移的副作用 | 越过安全区后 PICO OS `safeGuardOutOfBoundary=true`、`needsPass=true`，应用画面被整体清掉；之后所有截图都是同 MD5 的平画面 | `模拟器已验证`（KB C89） |

纪律：**换视角只用 `in-place`**；位移一律用 `avatar travel <米> [yaw°]`（世界平移，不触发护界）。
`pico-cli` 不在 PATH 时它装在 npm 全局，可用 `npx pico-cli ...` 或全路径调用。

### 4.3 出舱看外部环境：**先离开飞船，再关掉飞船**（硬规则）

出舱后的取证默认姿势是这两步，缺一步得到的帧就不能用：

```powershell
# ① 人走开：世界平移，不触发护界
.\tools\debug\send-command.ps1 "avatar travel 25 0"
.\tools\debug\send-command.ps1 "avatar status"        # 判据：累计平移 ≥ 15 m
# ② 船体图层关掉：走开之后船仍可能入画（见下表第 2 行）
.\tools\debug\send-command.ps1 "surface world ship off"
```

> **`yaw = 0` 有时正对舱外门**（2026-12-05 实测，BUG-0284）：舱外门就摆在出舱点沿船头方向
> 2 m 处（`EXTERIOR_DOOR_DISTANCE_M`），而 `avatar travel` 的 `0°` 就是船头方向。
> 传送跨过门平面**不再**把人送回舱内（2026-12-05 起），回执会写明
> `本方位跨过舱外门（偏移 2.00→-23.00m）…反向取证请用 yaw=180°` —— 看到这句就换 `180°`，
> 否则你取的"远处机位"仍在飞船正前方。

| 坑 | 症状 | 正确做法 |
| --- | --- | --- |
| **视线被船体挡住**（2026-11-27） | `egress` 后玩家站在停靠点**正下方**，船悬停在 5 m；直接抬头看到的是**船底** ⇒ 整幅 ≈15 级、天空 62.7 / 地面 130+ 都读不到 | `avatar travel 20 0`（≥15 m）+ `camera reset` → `camera move` |
| **调试平移把人扫回舱**（2026-12-05，BUG-0284） | `avatar travel 25 0` / `3 0` 后画面切回舱内，日志 `穿门 THROUGH … 偏移 +2.000→-1.000m` + `STAGE-SWITCH[穿门]` | 已修：传送**必须作废**穿门锚点（走路照常判穿门），`avatar travel` 现在只打 `是传送（一帧 25.00m）—— 已作废舱外门穿门锚点`、不回舱；**验证"走路能回舱"请用 `door walk 3`**（假设眼位逐帧走），不要用 `avatar travel` |
| **走开了也还有船**（2026-11-28） | `avatar travel 25 0` 后 `累计平移=(0.00, 25.00)`，转到某方位仍有一块**暖白饱和区**：峰值 249、核心约 5 px、外圈 10 px 内衰到天空色 —— 形状与配色都**酷似日盘**，一度被当成太阳 | 取证前一律 `surface world ship off`，并用同机位 A/B 确认：`ship off` 后该区域**整块消失**才是船；判据是「差分集中在船轮廓内」 |
| **增量当绝对用** | `verticalDegrees` 是**增量且累积**，同一条命令连发两次 = 转两倍 | 每档俯仰前先 `pico-cli capture camera reset`；用 `surface world` 的 `forward` 复核角度 |
| **拿"变暗"当"没渲染"** | 俯仰越高整幅越暗（15 → 12） | 真天空抬头时亮度应接近天顶读数且**不随俯仰大幅变化**；单调变暗先怀疑遮挡 |

判定句式：`avatar status` 的**累计平移 ≥ 15 m** + 船体图层已关，这两条同时成立，这张图才能用来断言
"天空里有什么 / 没有什么"。详见 `docs/bugs/BUG-0167-t3-has-no-volumetric-clouds.md` §20.5。

### 4.4 T3（地表 Stage）里能发什么指令：白名单比想象中宽，但**不含**飞行与 `terrain path`

贴地期间调试通道仍然通（仍是 8766），按 `DebugCommand` 类型分流；T3 认的是：

| 能发 | 不能发（回一句"地表 Stage 只处理 board / surface world / scene objects"） |
| --- | --- |
| `board`、`surface world …`（含 `ambient`）、`scene objects` | `status`、`res`、`sun phase`、`land`、`landing …`、`warp …` |
| `avatar …`（`travel` / `stick` / `jump` / `status` / `body` / `lamp` / `joint…`） | `terrain path …`、`terrain status`（**这两条只由舱内宿主处理**） |
| `cloud …`（`gpu` / `debug` / `coverage` / `freeze` / `status`） | 任何飞行类（档位、油门、目标锁定） |
| `surface shadow …`、`surface relief …`、`surface texture …`、`surface macro …` | — |

**判据（2026-11-30 补）**：舱内 `PortholeEditorHost` 与地表 `SurfaceStage` **各起一个 `DebugCommandServer`，
抢同一个 8766**，而 `ServerSocket.bind` **失败只打一行** `DEBUG-CMD: 指令通道启动失败 port=8766`
（`DebugCommandServer` 里没有重试）⇒ 后起的那个宿主**静默失聪**，指令仍被先绑的那个答。
所以"指令发出去了、回包却像舱内读数"本身就是判据 ——
在舱内发 `surface world status` 会回 `失败：这条指令不属于飞行类，检查 executeDebugCommand 的分流`，
在地表 Stage 发 `terrain status` 会被白名单拒。**别把回包正文当"当前在哪"的唯一依据，
用一条只在某侧成立的白名单指令去探**；`egress` 之后谁持有端口**未验证**（2026-11-30 那轮没进 T3），
进 T3 后先发一条 `avatar status`（T3 专属）探通再继续。

配套两条实测（2026-11-28）：

| 事实 | 后果 |
| --- | --- |
| `land <高> <序> <纬> <经>` 的回执里写 **`太阳相位=真实几何`** | 回舱设过 `sun phase N` 也会被 `land` **清掉**；顺序必须是 `land` → 等 `DOCKED` → `sun phase N` → `egress` |
| 进 T3 后再想改太阳 = 不可能（`sun phase` 被拒） | 要日面机位只能回舱设。**`board` 之后 `egress` 会被拒**（回执「需要先在 T3 贴地带」），必须重新走一遍下降：`landing takeoff` → `landing start` → 等 `DOCKED` → 再 `egress` |
| 60°S / 30°E 的真实几何太阳 = **地平线下 30°**（`SURFACE-WORLD` 交接单 `太阳方向·落点方向 = −0.499`） | 该落点默认是夜面。**取证前先读这条点积**，否则会把"夜面没日盘"误判成「日盘没画」——2026-11-28 就这样白扫了八方位 |
| `sun phase 30` 生效的判据是 `T3-DIAG 太阳·地法线=0.50`；`sun phase −20` 时天顶亮度从 69 掉到 14 | 穹顶**会**跟随太阳高度。看到"白天天空像暮光"先查这条点积，别先怀疑穹顶 |
| 仰视机位看不出穹顶梯度 | 抬头 20° 后整幅都落在高仰角区，天顶读数几乎不变（69 → 69）。**要判"有没有梯度"必须把镜头摆平**（`camera reset`，不加俯仰），再看 y=300 与 y=1050 的差（实测 69 → 193） |

日盘是否在画面里，先算再转：交接单给出**天体固定系**的 `太阳方向` 与 `落点方向`，
两者点积 = `sin(太阳高度角)`；子太阳点的经纬度由 `太阳方向` 反解（本项目约定
`x = cosφ·sinλ`、`y = sinφ`、`z = cosφ·cosλ`），据此直接挑白昼落点，比盲扫八方位省 3–4 分钟。

## 五、不要做

- ❌ 用 `ImageGrab` / 截图按钮 / 任何宿主抓屏当取证依据（白屏）
- ❌ 拿单张截图断言"没渲染出来"（KB C20）
- ❌ 全黑就去改渲染代码（KB C21：先做 2D 对照）
- ❌ 用连拍去证 5 s 级过程（扑面 / 换带 / 起降过渡）：本机截图管道会冻结成同一帧（KB C93），
  连拍 8 张全是同一张，判据只能落日志
- ❌ 为了换视角去折腾模拟器的相机按钮（无效），改用 `porthole side` / `face` / `turn`
- ❌ 把 `--method window` 的结果当分辨率证据（682×761，远低于设备 2064×2208）
- ❌ 引用 `screencap --spatial`（本机不支持，别照抄 pico-cli 的实现）
- ❌ 在另一个会话正在拍的时候抓图（`burst/` 共用，会拿到别人的帧，见 §3.1 / KB C80）
- ❌ 出舱后没 `avatar travel` 就抬头，然后把**船底**当成"天空没渲染"（§4.3，BUG-0167 §20.5）
- ❌ 把 `camera move` 的 `verticalDegrees` 当绝对俯仰（它是增量且累积）

## 六、相关

- 能力与坑：`docs/knowledge-base\pico-emulator\05-observed-limits.md`（C11 / C12 / C20 / C21 / C22）
- 调试指令全集：`python tools/debug/send-command.ps1 "help"`
- 星空专项筛帧：`tools/emulator/analyze_frames.py`（判据是「孤立亮点 + 深空黑」，
  只在验舷窗星空时用；通用取证不需要）
- 舷窗「窗内是天空还是地形」：`tools/emulator/window_content_stats.py`
  （**必须同机位**取 `porthole force room` / `force back` 两帧当窗面膜，再量测量帧：
  亮度 / 暗像素 / 最大亮连通块 / 船艏转过 45° 后的旋转不变份额。判据口径见
  `docs/bugs/BUG-0127-terrain-follows-warp.md` §6 第 6 条 —— 旧的「暗像素 ≥ 90%」不要再引用）
- 飞船各区域（机腹 / 受光面 / 下半球）的单独读数：`tools/emulator/ship_belly_stats.py`
  （用「飞船层 on/off」+「平行光 on/off」两张差分切出机腹，再逐帧报均值；出舱机位下
  `surface world ship off` 会把引光柱一起收起，所以不能只用轮廓均值当机腹。
  加 `--lower-on / --lower-off` 两张**只差下半球内容**的帧（产品默认 vs `surface world env bounce 0`）
  可切出**下半球掩码** = 法线朝下、只吃地面反弹的面，并报出下半球贡献的 Δ 与 `R−B` 色相判据；
  这组必须在白天拍，夜面有效份额为 0 时差分恒空）
