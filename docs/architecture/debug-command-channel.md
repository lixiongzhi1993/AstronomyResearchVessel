# 调试指令通道（局域网 → 帧循环）

- 状态：已实现，仅 **debug 包**可用
- 代码：`debug/command/`（协议 + 服务）、`tablet/PortholeEditorHost.kt`（执行）、
  `platform/DefaultContainerName.kt`（容器名反射）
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
DebugCommandServer（守护线程，单线程 accept，只解析文本）
   │  DebugCommandParser → DebugCommand（纯数据，可单测）
   ▼
DebugCommandInbox（ConcurrentLinkedQueue，跨线程交界）
   │  drain()，一回执一条
   ▼
PortholeEditorHost.advanceFlight() 最前面 drainDebugCommands()
   │  每帧起点执行 → 飞行状态与场景实体仍是**单写者**
   ▼
HTTP 响应里回一行执行结果（`DebugCommandRequest` 的 CountDownLatch，上限 1.8 s）
```

三条硬约束：

| 约束 | 原因 |
| --- | --- |
| 指令**只在帧循环**执行 | `FlightSession` / `PortholeSpace` 是单写者，跨线程写会偶发崩或"改了下一帧被覆盖" |
| 网络线程等待**有超时**（1.8 s） | 窗口失焦时帧循环会停，无超时会把网络线程挂死 |
| 只在 `FLAG_DEBUGGABLE` 包启动 | release 包连 `INTERNET` 权限都没有（`app/src/debug/AndroidManifest.xml`） |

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
| `tier <sublight\|super\|jump_system\|jump_galaxy\|jump_cluster>` | 直接换档（走 `FlightSession` 公开入口） |
| `lever <0..1>` | 推力杆位置（本档速度目标） |
| `turn <偏航°> <俯仰°> [翻滚°]` | 相对当前姿态转（船体局部轴） |
| `face <star\|body [下标]\|escape>` | 船头绝对对准某个窗外的东西 |

### 3.2 面板与平板（截图取证）

| 指令 | 作用 |
| --- | --- |
| `panel hide` / `panel show` | 收起 / 恢复**默认窗口容器**（房间里那张 2D 首页面板） |
| `tablet status`（`tablet` 等价） | 平板层级 / 当前页 / 背板可见性 / 最近一次导航 |
| `tablet show` / `tablet hide` | 召唤平板到眼前 / 搬到视野外（`y = −30 m`，不销毁实体） |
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
