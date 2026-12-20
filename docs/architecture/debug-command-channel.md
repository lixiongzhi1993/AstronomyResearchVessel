# 调试指令通道（局域网 → 帧循环）

Release 性能测试请用[HUD-5 只读协议](performance-monitor.md)。该接口由平板开关控制，独立监听 8767，不执行本文的调试命令。

- 状态：已实现，当前 Debug、perf 可用，标准 Release 关闭
- 代码：`debug/command/`（协议 + 服务 + 端口归属）、`tablet/PortholeEditorHost.kt`（舱内执行）、
  `content/SurfaceStage.kt`（地表执行）、`platform/DefaultContainerName.kt`（容器名反射）
- 工具：`tools/debug/send-command.ps1`、`tools/emulator/capture-burst.ps1 -HidePanels`

## 1. 它解决什么问题

模拟器里**点不动、拖不动**空间面板与 3D 控件（KB C13：`detectSpatialDragGesture` 永不触发；
`adb shell input tap` 的坐标进不了空间窗口坐标系）。于是"摆到某颗行星旁边看一眼"
这件事只能靠改编译期开关（`debug/DebugSwitches.kt`）重编重装，一轮几分钟。

本通道把摆位 / 朝向 / 档位 / 面板显隐 / 平板导航变成**请求级**操作：
发一条指令，下一帧在应用里执行，结果直接回在 HTTP 响应里。

## 2. 结构

```
宿主 (PowerShell / curl / 浏览器)
   │  GET http://127.0.0.1:8766/cmd?c=<指令>      ← 模拟器先 adb forward
   ▼
DebugCommandChannel（进程内唯一：套接字只绑一次，Stage 交接时只换消费者）
   │  DebugCommandServer（守护线程，单线程 accept，只解析文本）
   │  DebugChannelOwnership（同一时刻最多一个活跃消费者，其余排队）
   ▼
DebugCommandParser → DebugCommand（纯数据，可单测）
   ▼
当前活跃 Stage 的 DebugCommandInbox（ConcurrentLinkedQueue，跨线程交界）
   │  drain()，一回执一条
   ▼
舱内 PortholeEditorHost.advanceFlight() 最前面 drainDebugCommands()
地表 SurfaceStage.frame() 最前面 drainDebugCommands()
   │  每帧起点执行 → 飞行状态与场景实体仍是**单写者**
   ▼
HTTP 响应里回一行执行结果（`DebugCommandRequest` 的 CountDownLatch，上限 1.8 s）
```

三条硬约束：

| 约束 | 原因 |
| --- | --- |
| 指令**只在帧循环**执行 | `FlightSession` / `PortholeSpace` 是单写者，跨线程写会偶发崩或"改了下一帧被覆盖" |
| 网络线程等待**有超时**（1.8 s） | 窗口失焦时帧循环会停，无超时会把网络线程挂死 |
| 按 [DiagnosticsGate](../../app/src/main/java/com/spacetraveler/platform/DiagnosticsGate.kt) 开启 | 可调试包或清单声明 `com.spacetraveler.diagnostics=true` 的包可以启动通道。后者用于 [perf](../../app/src/perf/AndroidManifest.xml)。主清单已有网络权限，不能据此判断通道开启。 |

### 2.1 端口归属：进程内唯一，交接只换消费者（2026-12-05）

**原来的做法**：舱内宿主与地表 Stage **各自** `new DebugCommandServer`，谁先绑上 8766 谁就是通道。
Stage 交接时两个套接字会重叠，后果有两类（审查 R10）：

1. 地表 Stage 首次绑定报 `EADDRINUSE`，靠“重试 8 次 × 200 ms”等舱内那条关闭；
2. 重叠窗口里发来的指令**落到即将销毁的那一侧** —— 回执是 ok，画面没变。

**现在的做法**：

| 角色 | 谁负责 | 说明 |
| --- | --- | --- |
| 套接字 | `DebugCommandChannel`（`object`，进程内唯一） | 第一次有人 `claim` 时绑定，之后**永不**因 Stage 关闭而释放 |
| 消费者 | `DebugChannelOwnership`（纯状态机，JVM 可测） | 同一时刻最多一个活跃所有者；后来者排队，前一个 `release` 时自动晋升 |
| 投递 | 每次请求时向 Channel 取**当前**活跃队列 | 不缓存“我在跟谁说话”，所以不会打到旧 Stage |

交接空窗期（旧已 `release`、新还没 `claim`）请求回 **503 交接中**，让脚本重试，
而不是投给任意一侧。实测（模拟器，2026-12-05）：

| 时刻 | 事件 |
| --- | --- |
| 19:47:43.629 | 舱内宿主交还身份，`交接完成` |
| 19:47:43.797 | 地表 Stage 接手（间隔 168 ms，套接字**全程不断**） |
| 19:48:12.731 | 回舱方向同样一次交接成功 |

同一轮 `egress → board → egress → board` 四段切换，logcat 里 `EADDRINUSE` **0 次**，
HTTP 侧没有任何 `连接被拒绝`。

> 与 KB C15（模拟器不能两个监听套接字共用端口，`SO_REUSEADDR` 无用）一致：
> 这条修的是**不该有两个**，不是让两个共存。

> ⚠ **端口映射只能是 `adb forward`，不能用 `adb reverse`。** 服务端在**设备里**监听
> `0.0.0.0:8766`；`adb forward tcp:8766 tcp:8766` 才是「宿主 8766 → 设备 8766」。
> `adb reverse` 方向反了：它会在**设备**的 8766 上再挂一个 adbd 监听器，与应用的
> `ServerSocket` 抢同一个端口，应用侧只留下一行
> `BindException: bind failed: EADDRINUSE (Address already in use)`，指令全部超时。
> 2026-11-23 踩过一次（同一坑在 BUG-0175 的复现历史 #4 里也出现过一次）。
> 排查手法：`adb reverse --list` 非空、且 `adb shell "cat /proc/net/tcp | grep :223A"`（8766 = 0x223A）
> 有两行 → 就是这个原因，先 `adb reverse --remove-all` 再 forward。

## 3. 指令表

`.\tools\debug\send-command.ps1 "help"` 随时可查。

### 3.1 摆位与飞行

| 指令 | 作用 |
| --- | --- |
| `status` | 档位 / 速度 / 杆位 / 干扰 / 逃逸锥 / 船位 / 天体数 / 弧数 |
| `arrival [主星半角°]` | 摆到到站位置并进入超巡（默认 14°） |
| `planet <半角°> [下标]` | 摆到某颗行星近旁（船位由 `d = R / sinθ` 反解） |
| `star <距离AU>` | 摆到中心天体正前方（只挂天体层） |
| `nearstar` | 摆到主星表面刷回高度 |
| `tier <sublight\|super\|jump_stellar\|jump_sector\|jump_galactic\|jump_intergalactic\|jump_group\|jump_cluster\|jump_supercluster\|jump_observable>` | 直接换档（走 `FlightSession` 公开入口） |
| `tier lock <档位>` | **1 类**：档位锁死，只有指令能改；贴地 / 抵达 / 逃逸锥等安全出口仍然生效 |
| `tier hold <档位>` | **2 类**：设定档位但允许系统覆盖（靠近目标 / 边界时自动降速降档） |
| `tier auto` | 解除锁死 / 保持，回到按杆位与速度自动判档（不动当前档位） |
| `target find <名称\|id>` | 在可导航目标里查找（本系天体 + 星图目标；精确 id → 名称精确 → 前缀 → 子串） |
| `target lock <名称\|id>` | 按名称 / id 锁定（多条同强度候选会列出来要求更精确；完整星图 id 走星表解析） |
| `target angle [名称\|id]` | 解算船头与目标的夹角 + 船体系方位 / 俯仰 + 距离（缺省 = 当前锁定目标） |
| `surface where` | 天体表面读数：纬度 / 经度 / 离地 / 航向 / 俯仰 / 翻滚 / 是否着陆 |
| `surface attitude <航向°> <俯仰°> [翻滚°]` | 解算并执行天体表面姿态（0 = 当地北、+90 = 东；执行后回读实际值） |
| `lever <0..1>` | 推力杆位置（本档速度目标） |
| `turn <偏航°> <俯仰°> [翻滚°]` | 相对当前姿态转（船体局部轴） |
| `face <star\|body [下标]\|escape>` | 船头绝对对准某个窗外的东西 |
| `shear curtain <normal\|flip>` | 把红移 / 蓝移水幕相对航向翻 180°（模拟器里舷窗永远朝航向看，翻过来才能看见船尾那片红幕） |
| `shear tier <档位名\|auto>` | 只覆盖**水幕**按哪一档画（不动飞行状态）。回执给"边缘 / 破碎 / 波速 / 渐变"。注意 2026-11-16 起外观按 **2 s 限速**过渡，切档后要等约 2 秒截图才是终值 |

### 3.2 面板与平板（截图取证）

| 指令 | 作用 |
| --- | --- |
| `panel hide` / `panel show` | 收起 / 恢复**默认窗口容器**（房间里那张 2D 首页面板） |
| `tablet status`（`tablet` 等价） | 平板层级 / 当前页 / 背板可见性 / 最近一次导航 |
| `tablet show` / `tablet hide` | 召唤平板到眼前 / 搬到视野外（`y = −30 m`，不销毁实体） |
| `room calibrate` | 与设置页共用房间校准，忙时合并。日志筛选 `[ROOM-CAL]` |
| `recenter` | 请求房间校准并召回飞控与飞船模型。仅模拟应用请求，不改变系统参考系 |
| `tablet <home\|flight\|porthole\|settings>` | 模拟点主屏上的应用图标 |
| `tablet page <overview\|shape\|frame\|save\|list\|copy>` | 舷窗应用内切页（未开舷窗应用时按产品规则忽略） |
| `tablet back` | 模拟按导航栏「返回」 |
| `tablet stop` | 模拟按驾驶台「全停」（同一条 `FlightControl.press(STOP)`） |
| `tablet axis <yaw\|pitch\|roll\|strafe_h\|strafe_v> <-1..1>` | 模拟推轮盘 / 翻滚条（**保持**，发 `0` 归零） |
| `tablet navigation`（`tablet nav`） | 等效于点平板主屏的「导航」应用图标 |
| `hud status` | 面板展开状态 / 贴图尺寸 / 方位 / 仰角 / 位姿 / 当前注视命中与落点 / 拖滑块状态 / 内容摘要 |
| `hud show` / `hud hide` / `hud toggle` | 展开 / 整块隐藏 / 切换（隐藏时不写实体，不是"只剩图标"） |
| `hud azimuth <度>` | 直接设定面板方位（`−180…180`，0 = Stage 正前方）；**替代注视拖滑块**，用于模拟器取证 |
| `hud elevation <度>` | 直接设定面板仰角（`−60…60`）。模拟器头姿水平直视，`−8°` 时视线从面板上沿之上掠过，不抬仰角注视链路一条都验不到 |

### 3.3 为什么 `panel hide` 必须带容器名

`SpatialNavigator.minimizeWindowContainer()` 的**无参重载作用于当前容器**
（`DefaultSpatialNavigator.currentContainerId`），在 Stage 里调它收的是 Stage 自己 ——
实测现象是"回 success、画面一点没变"。所以实现里先反射读
`SpatialContainerManager.defaultContainerName`（模拟器上是 `SpaceTravelerMainWindow`），
再走 `minimizeWindowContainer(name, null)`。详见 KB `06-api-surface.md` §2.2。

## 4. 典型流程：拍一张干净的窗内画面

```powershell
# 1) 摆位（示例：到站位置）
.\tools\debug\send-command.ps1 "arrival"

# 2) 一条命令收面板 + 连拍 + 自动恢复
powershell -File tools/emulator/capture-burst.ps1 -Count 8 -HidePanels
```

`-HidePanels` 会在拍之前发 `panel hide` + `tablet hide`，拍完发 `panel show` + `tablet show`；
连续拍多组时加 `-NoRestore`，避免中间闪一下面板。

判读截图前先想清楚 KB C20：静态场景连拍 10 张通常只有 1–2 张真含 3D 内容，
**单张没拍到不等于没渲染**。

## 5. 边界

- 没有鉴权：局域网内谁都能发。**不要带这个包去公开场合**。
- 只接受 `GET`，不落盘、不回传用户数据；能做的只有摆船 / 转向 / 换档 / 面板显隐 / 点平板。
- 真机走 `http://<设备 IP>:8766/cmd?c=...`（同一 Wi-Fi，`-HostName` 参数已支持）。
