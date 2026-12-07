# PICO Space Pro 真机：连接、调试、取日志

- 建立时间：**2026-12-06**
- 适用设备：**PICO Space Pro**（PICO OS 6 / Android 16，是唯一能跑 OS 6 的真机；见官方 FAQ）
- 硬件规格与实测读数见 [`01-hardware.md`](01-hardware.md)
- **跨项目调试手册（端口改法 / 设备锁 / 共性踩坑 / 性能与开发注意 / 状态判读与冷进程）见 [`03-debug-playbook.md`](03-debug-playbook.md)**
- 地表性能基线与读数写法见 [`02-performance.md`](02-performance.md)
- 档位：本文每条都标了来源。**官方文档 ≠ 已验证**。
  2026-12-06 已接上真机（`PB3110MGLB140225B`，OS 6.3.0），
  下表中标注 `真机已验证` 的是当天在这台设备上跑通过的命令；其余仍是 `未验证`。

---

## 0. 一句话结论

**真机可以直接调试，不需要退化成"只能事后拷日志"。**

- 装包、启动、实时日志、截图、性能采集都有正式通道（`adb` + `pico-cli 1.0.0`）。
- 但**头显戴在头上测试时，USB 线并不总是可靠**（社区实测有 `UsbFfs` 反复断连的形态），
  所以推荐 **"实时 logcat 为主 + 设备端 `logcat -f` 落盘为兜底"** 两条同时开，
  而不是二选一。落盘那条不需要改应用代码。

---

## 1. 一次性准备（每台新设备做一次）

| 步 | 动作 | 判据 | 档位 |
| --- | --- | --- | --- |
| 1 | 头显：**设置 > 通用 > 关于本机**，光标对准「软件版本号」连续点击多次，直到左侧出现「开发者」 | 导航栏出现「开发者」 | 官方文档 |
| 2 | **设置 > 通用 > 开发者**，打开右上角 **USB 调试** | 开关为开 | 官方文档 |
| 3 | USB 数据线连 PC（需 **USB 3.0 及以上全功能线**，插主机后置口） | 头显内弹出「允许 USB 调试？」，勾「一律允许」并确定 | 官方文档 |
| 4 | PC 侧确认设备 | `adb devices -l` 出现一行以 `device` 结尾 | **真机已验证（2026-12-06）** |
| 5 | 驱动异常时先看设备管理器 | 应出现 **PICO Composite ADB Interface**；没有则装 `Streaming Runtime Service\drivers\picousb\picousb.inf` | 官方文档 |
| 6 | 确认 `adb` 版本 | **1.0.41 / 37.0.3**（本机仓库内 `docs/emulator/pico-sdk/platform-tools/adb.exe` 已是此版本） | 本机事实 |

> 设备管理器里还应有 **PICO Composite Streaming Interface**（串流用）。
> PDC 工具的实时预览走串流服务；只做 adb 调试不需要它。

---

## 2. 连接：USB 优先，无线兜底

### 2.1 USB

```
adb -s <serial> devices -l
```

`<serial>` 是 `adb devices` 第一列（形如 `PB3110...`）。

### 2.2 无线（两种，选一种）

| 方式 | 命令 | 特点 | 档位 |
| --- | --- | --- | --- |
| 经典 TCP（**本项目已用，端口 8091**） | 先 USB 连着执行 `adb -s <serial> tcpip 8091`，再 `adb connect <设备IP>:8091` | 端口固定、不依赖 mDNS；**设备重启后失效**，要重新 `tcpip` 一次 | **真机已验证（2026-12-06）** |
| Android 16 无线调试（TLS） | 头显：开发者 > 无线调试 > 使用配对码；PC：`adb pair <IP>:<配对端口> <6位码>`，再 `adb connect <IP>:<连接端口>` | 配对记录长期有效；Wi-Fi 掉线/频段切换可能把无线调试开关**自动关掉**，可用 `adb shell settings put global adb_wifi_enabled 1` 拉回 | 通用 Android 事实，真机未验证 |

**本机实测记录（2026-12-06）**：

```powershell
& adb -s PB3110MGLB140225B tcpip 8091   # → restarting in TCP mode port: 8091
& adb connect 192.168.31.124:8091        # → connected to 192.168.31.124:8091
& adb devices -l
#   PB3110MGLB140225B      device product:swan model:B3110 ...
#   192.168.31.124:8091    device product:swan model:B3110 ...
```

三条要点：

1. **`tcpip` 之后 USB 连接仍然可用**，两条连接**同时在线是正常的**。
2. 二者是**同一台物理机**（`ro.serialno` 都是 `PB3110MGLB140225B`），
   任何按 serial 做去重/加锁的逻辑都必须先归一，否则会当成两台设备。
3. `persist.adb.tcp.port` 为空 → **重启头显后 8091 失效**，要重新 `tcpip 8091`。

`pico-cli` 也支持直连：`pico-cli device connect <IP>:5555`。

### 2.3 掉线的处理顺序

1. 换线 / 换主机 USB 口（优先 3.0 后置口）；
2. `adb kill-server` → `adb devices`；
3. 还不行就走无线（上面 2.2）；
4. 无线也掉，说明这一轮只能靠**设备端落盘日志**（§5.2），测完再接回来拉。

---

## 3. 多设备：**本机最大的坑**

本机常驻一台模拟器（`emulator-5554`）。一旦真机也连上，**所有裸 `adb` / 裸 `pico-cli` 都可能打到模拟器上**：

| 工具 | 未指定设备时的行为 | 必须怎么做 |
| --- | --- | --- |
| `adb` | 多设备直接报 `more than one device` | 每条命令加 `-s <serial>` |
| `pico-cli` | 官方选择顺序是「显式参数 → **模拟器** → 唯一在线设备」 | `-d <serial>`，或设 `PICO_CLI_DEVICE=<serial>` |
| 本项目 `tools/debug/send-command.ps1` | 内部用裸 `adb forward` | 要么先关模拟器，要么给脚本加 `-Serial`（**当前不支持**） |

> **实测本机现状（2026-12-06，真机已接）**：
>
> ```
> PB3110MGLB140225B      device   ← 真机 USB
> 192.168.31.124:8091    device   ← 真机无线（同一台）
> emulator-5554          device   ← 常驻模拟器
> ```
>
> 也就是说 **`-s` / `-d` 从"建议"变成了硬要求**：不带就必然报 `more than one device`。
> 这里还多一层：`PB3110...` 与 `192.168.31.124:8091` 是**同一台**，
> 按 serial 计数会误判成"两台真机"。

### 3.1 跨项目仲裁：设备锁

多个项目共用这一台机器时，用一把**项目之外**的锁来排队
（锁在 `%USERPROFILE%\.pico\device-locks\`，不放在仓库里，否则别的项目看不见）：

```powershell
powershell -File tools\device\debug-session.ps1 status   # 看现在归谁
powershell -File tools\device\debug-session.ps1 start -Purpose "..."
powershell -File tools\device\debug-session.ps1 stop -Reason "..."
```

规则见 [`.cursor/rules/real-device-debug-gate.mdc`](../../../.cursor/rules/real-device-debug-gate.mdc)：
**未收到用户明确的开始指令不得开工**，用户说停必须立刻停。

---

## 4. 装包、启动、权限（本项目口径）

```powershell
# 1) 装包（-r 覆盖，-g 一次授予全部运行时权限）
pico-cli app install app\build\outputs\apk\debug\app-debug.apk -r -g -d <serial>

# 2) 启动并直接进宇宙 Stage（调试后门，仅 debuggable 包生效）
adb -s <serial> shell am start -n com.spacetraveler/.platform.LaunchActivity `
  --ez com.spacetraveler.extra.OPEN_STAGE true

# 3) 如果空间数据权限没被 -g 授予，补一次（真机是否接受 pm grant 未验证）
adb -s <serial> shell pm grant com.spacetraveler com.picovr.permission.SPATIAL_DATA
adb -s <serial> shell am force-stop com.spacetraveler
adb -s <serial> shell am start -n com.spacetraveler/.platform.LaunchActivity `
  --ez com.spacetraveler.extra.OPEN_STAGE true
```

判据（缺一个就不是"跑起来了"）：

| 判据 | 日志串 |
| --- | --- |
| 应用起来了 | `OPENING:` / `STAGE-OPEN[进入宇宙场景]: 平台接受` |
| 房间扫描拿到墙 | `ROOM-SCAN:` 且不是 `SPATIAL_DATA 在 ... 未授权` |
| 帧循环在跑 | `FRAME:` 周期出现 |
| 调试通道在监听 | `DEBUG-CMD: 指令通道已监听 0.0.0.0:8766` |

> 真机上也可以不用 `am start`，直接在空间启动器里点应用图标；自动化才需要上面这条。
> **`-g` 会授予 `com.picovr.permission.SPATIAL_DATA`：已验证（2026-12-06，真机 OS 6.3.0）。**
> `adb install -r -g` 后首次启动日志直接是 `ROOM-SCAN: SPATIAL_DATA 已授权`，
> 随后 `sense gave 4 WALL planes after 1000ms` —— 不需要再补 `pm grant`。
> （`pm grant` 这条备选路径仍未验证，因为它已经用不上了。）

### 4.1 真机装包速度（无线，实测）

| 项 | 读数 |
| --- | --- |
| 包体 | `app-debug.apk` **94.75 MB** |
| 方式 | `adb -s 192.168.31.124:8091 install -r -g`（streamed install，无线） |
| 用时 | **18.5 s**（约 5.1 MB/s） |
| 判据 | `Performing Streamed Install` → `Success`，退出码 0 |

⇒ 无线装包完全够用，**不需要为装包插 USB**。

### 4.2 应用显示名验证（改名后必须是它）

`dumpsys package` **查不到** label（PICO OS 6 不输出 `labelRes` / `nonLocalizedLabel`），
要用 `aapt2 dump badging` 读 APK：

```powershell
& C:\AndroidDev\sdk\build-tools\36.0.0\aapt2.exe dump badging `
  app\build\outputs\apk\debug\app-debug.apk | Select-String "application-label:|^package:"
```

判据：`application-label:'SpaceTravelerTest'`（2026-12-06 实测，全部 locale 都解析到它）
＋ `package: name='com.spacetraveler'`（包名不变，与主项目/模拟器同一包名，靠 label 区分）。

### 4.3 调试通道可以**不经 adb** 直连（真机专属便利）

真机与宿主在同一局域网时，`8766` 直接可达，**不需要 `adb forward`**：

```powershell
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=status" -UseBasicParsing   # 200, 约 0.6 s
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=res"    -UseBasicParsing   # 资源读数
```

实测（2026-12-06）：`status` / `res` / `res reset` 全部可用。
`res` 在真机上**有 GPU 读数**（`GPU 占用=65.1%`，来自 `/sys/class/kgsl/kgsl-3d0/gpubusy`）——
模拟器上这一项恒为 0，所以"GPU 占用"只能信真机。

---

## 5. 取日志：三层，按可靠性排序

### 5.1 第一层：宿主实时 logcat（调试默认）

```powershell
# 只看本项目标签，跟随并落宿主文件（Ctrl+C 或 --timeout 结束）
pico-cli log -f -t SpaceTraveler -o .tmp-logs\device-live.log --timeout 15m -d <serial>

# 等价的原始 adb（推荐加 -v threadtime，带时间戳与 PID/TID）
adb -s <serial> logcat -v threadtime -s SpaceTraveler AndroidRuntime ActivityManager
```

优点：立刻看到；缺点：**一断线就没**。所以只把它当"看"，不能当"存"。

### 5.2 第二层：设备端 `logcat -f` 落盘（兜底，推荐每轮都开）

```powershell
# 开新一轮（先清缓冲，再在设备上写文件；-r 4MB 轮转，-n 4 最多 4 个）
adb -s <serial> logcat -c
adb -s <serial> shell "logcat -v threadtime -f /data/local/tmp/st-run.log -r 4096 -n 4 -s SpaceTraveler AndroidRuntime ActivityManager"

# 测试结束后拉回（-r 轮转时还有 st-run.log.1 ... .3）
adb -s <serial> pull /data/local/tmp/st-run.log* .tmp-logs\
```

为什么放 `/data/local/tmp`：`shell` 身份可读写、不受分区存储限制、**设备重启仍在**、`adb pull` 不需要 root。

> 注意：这条 `logcat` 是 adb shell 拉起的子进程，**USB 重插 / adbd 重启会把它一起终止**。
> 但它已经写进文件的部分不会丢 —— 这正是"兜底"的含义：掉线只损失之后的部分，
> 之前的过程仍然可以事后拉取。

### 5.3 第三层：PICO 系统日志（排查平台侧 / 串流问题）

| 动作 | 命令 | 档位 |
| --- | --- | --- |
| 头显：**设置 > 通用 > 开启「日志记录」** | — | 官方文档 |
| 拉系统日志 | `adb -s <serial> pull /data/logs <本地目录>` | 官方文档 |
| Space Pro **不需要** `setprop persist.log.tag D`（4 Ultra 及 Space Pro 系列免此步） | — | 官方文档 |

### 5.4 崩溃

```powershell
adb -s <serial> logcat -b crash -d > .tmp-logs\device-crash.txt
pico-cli app watch-crash --start --activity .platform.LaunchActivity -d <serial>
```

---

## 6. 截图 / 录屏

| 目的 | 命令 | 说明 |
| --- | --- | --- |
| 空间画面（Stage 内 3D） | `pico-cli capture screenshot --spatial --size 1920x1080 -o shot.png -d <serial>` | `--spatial` **必须**配 `--size`；不传 `--layer-id` 取全视场 |
| 普通帧缓冲 | `adb -s <serial> exec-out screencap -p > shot.png` | 对立体 UI 可能只拿到 2D 层或黑图 |
| 录屏 | `pico-cli capture record -t 30 -o demo.mp4 -d <serial>` | 1–1800 s |

> 官方明确：**特定立体 UI 的截图效果取决于真机渲染路径，以真机为准**。
> 如果 `--spatial` 拿到的图与头显里看到的不一致，先记录，不要当成应用画错。

---

## 7. 性能（真机才作数）

```powershell
pico-cli perf live run -app com.spacetraveler -d <serial>   # Ctrl+C 结束
pico-cli perf doctor check                                  # 依赖缺失时先跑
```

- 模拟器的 GPU 指标恒为 0、帧率上限约 60，**不能外推**（官方明说）。
- 本项目在模拟器上已多次记录「CPU 重建块比宿主 JVM 慢 90–400×」（KB C91），
  同理不能反推真机预算。

---

## 8. 哪些事只有真机能验

| 项 | 原因 |
| --- | --- |
| 帧率 / 卡顿 / 发热 / 降频 | 与设备芯片、散热、FFR 有关 |
| 真实透视的几何校正、VST 延迟 | 模拟器是假透视 |
| 空间网格 / 平面的真实精度与召回率 | 模拟器是写死假房间 |
| 手柄 6DoF 位姿、真实手势手感 | 模拟器**从不输出**手柄位姿 |
| 眼动 / 眼手交互 | 模拟器只有"眼手模拟" |
| 佩戴时的视场、清晰度、舒适度 | 无法量化替代 |

来源：项目 [`../pico-emulator/01-capability.md`](../pico-emulator/01-capability.md) §2。

### 8.1 真机的 ANR 死法与模拟器**完全不同**（2026-12-06 实测，重要）

**事实**：模拟器上 ANR 是"弹窗 + 可以点等待"；真机上**前台一失焦就变成后台 ANR，静默处决**。

证据链（PICO Space Pro / OS 6.3.0 / 应用启动期主线程被占 6 s 级）：

```
11:14:58.668  wm_pause_activity: com.spacetraveler/SpatialStubActivity, userLeaving=true
              ↑ 系统把空间 Stage 收回，应用离开前台
11:14:59.181  wm_resume_activity: com.picoxr.launcher/.MainActivity
              ↑ 回到桌面
11:15:00.489  am_anr: Input dispatching timed out (... Waited 5000ms for
              FocusEvent(hasFocus=false), seq=116781.)
11:15:01.250  am_kill: [0,27248,com.spacetraveler,149,bg anr,465056]
              ↑ adj 149 = 后台；bg anr = 后台 ANR，无弹窗、无「等待」
```

**由此得到三条必须遵守的口径**：

| 口径 | 内容 |
| --- | --- |
| 判据 | 真机验收**不能只查 `am_anr` 为空**，必须同时查 `am_kill … bg anr` 为空、且没有 `wm_pause_activity: <我们的 activity>` |
| `hide_error_dialogs` | 与真机无关：后台 ANR 根本不弹窗，改这个设置什么都挡不住也什么都救不了 |
| 输入面 | 真机的**眼动游标持续产生 `HOVER_ENTER`**（`deviceId=7`），5 s 输入派发看门狗几乎一进 Stage 就武装；模拟器平时没有输入，等于没有看门狗 ⇒ 同样的阻塞在模拟器上"没事"、在真机上立刻超时 |

**拿 ANR 栈的路也不同**：OS 6.3.0 未 root 时

| 手段 | 结果 |
| --- | --- |
| `adb shell dumpsys activity lastanr` | 只有 ~80 行，**不含 `DALVIK THREADS`**，拿不到主线程栈 |
| `adb shell cat /data/anr/…` | `Permission denied` |
| `adb bugreport` | 可以拿，但体积大；且真机首启场景下未必来得及 |
| `logcat -b events` 的 `am_anr` | 只有 subject 字符串，没有栈 |

⇒ 真机上定位到"函数区间"容易（用应用自己日志的两侧边界夹），定位到"哪一行"很难。

---

## 9. 已知坑

| 现象 | 原因 / 处理 | 档位 |
| --- | --- | --- |
| `more than one device` | 模拟器 + 真机同时在 | 所有命令加 `-s`；`pico-cli` 加 `-d` |
| **同一台设备出现两个 serial** | USB 名与 `IP:8091` 同时在线，按名字计数会当成两台 | 用 `getprop ro.serialno` 归一；`tools/device/debug-session.ps1` 已内建 | 真机已验证（2026-12-06） |
| 8091 重启后失效 | `persist.adb.tcp.port` 为空 | 每次头显重启后重跑 `tcpip 8091` | 真机已验证（2026-12-06） |
| **无线连接突然 `device not found`，头显并没有重启** | **`adb kill-server` / adb server 自己重启会丢掉所有 TCP 连接**（server 起来时不读任何已存连接） | 重新 `adb connect 192.168.31.124:8091`；判据 `adb devices -l` 里 `product:swan` 且 `adb shell getprop ro.serialno` 有值 | 真机已验证（2026-12-06） |
| 无线调试自己关掉 | AOSP 在 Wi-Fi 断开时关闭 TLS 服务 | USB 或 5555 通道在时 `settings put global adb_wifi_enabled 1` 拉回 |
| `adb tcpip 5555` 重启后失效 | 端口写在非 persist 属性 | 每次重启后重做一次 |
| USB 反复断连（`UsbFfs` / `FUNCTIONFS_BIND` 超时） | 线材、接口、驱动 | 换 USB 3.0 全功能线 + 后置口；仍不行改无线 |
| 安装报签名不一致 | 模拟器里那份是别的 debug keystore 签的 | `adb uninstall com.spacetraveler` 再装（会丢舷窗布局/设置） |
| 截图黑 / 只有 2D 层 | `screencap` 抓不到立体合成 | 改用 `pico-cli capture screenshot --spatial --size` |
| PDC 实时预览连不上 | 串流服务异常，且不要与「PICO 互联」同时开 | 退出 PICO 互联；重装串流服务驱动 |

---

## 10. 来源

- 《PICO 开发者中心概览》<https://developer-cn.picoxr.com/document/pico-unreal-quickstart/pdc-tool/>
  （开发者模式、USB 调试、PDC 日志、`adb pull data/logs`）
- 《PDC 问题排查指南》<https://developer-cn.picoxr.com/document/pico-unreal-quickstart/pdc-faq/>
  （设备管理器、驱动、`persist.log.tag` 对 Space Pro 不需要）
- 《使用 PICO Emulator 运行和调试应用》<https://developer-cn.picoxr.com/document/pico-cli/emulator-guide/>
  （`app` / `log` / `files` / `capture` / `device` 同时适用于真机；多设备 `-d`；模拟器不能替代真机的清单）
- 《创建第一个 PICO Spatial SDK 应用》<https://developer-cn.picoxr.com/document/pico-cli/quickstart-spatial/>
  （真机部署三步：`device connect` → `device list` → `app install/launch/watch-crash`）
- PICO CLI 更新说明 <https://developer.picoxr.com/zh/document/pico-cli/release-notes/>
  （0.6.1 `--spatial`；0.7.0 `camera`；1.0.0 真机辅助命令）
- 《PICO Space Pro & PICO OS 6 常见问题》<https://developer-cn.picoxr.com/document/discover/faqs-for-project-swan-and-pico-os-6/>
  （OS 6 只跑在 Space Pro 与新版模拟器；MR 能力清单）
- 社区：`Boulea7/pico-space-pro-kit` <https://github.com/Boulea7/pico-space-pro-kit>
  （`UsbFfs` 断连、无线持久化；**第三方实测，未在本机复核**）
