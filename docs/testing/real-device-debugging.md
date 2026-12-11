# 真机测试：连接、部署与本机日志

- 建立时间：2026-12-06
- 目标设备：**PICO Space Pro**（B3110，PICO OS 6 / Android 16）
- 当前状态：**设备已到位；本文的连接步骤尚未在真机上跑过首轮**（档位见 §9）。
  工具链已按「adb 直连可用」设计，同时保留**设备侧滚动日志**作为拔线 / 断连的兜底。

---

## 0. 一句话结论

**真机可以直接调试**：PICO Space Pro 支持开发者模式 + USB 调试，`adb devices`
能看到设备，`adb install` / `adb logcat` 都能用；系统设置里还有 Android 16 的
「无线调试」，可用 `adb pair` 配对后脱离 USB。

但「戴着测试」和「坐在电脑前看 logcat」不能同时成立，所以本项目的做法是：
**测试开始就把日志写到本机文件，测完直接读文件**，不依赖测试当时盯着终端。

| 路径 | 用途 | 证据位置 |
| --- | --- | --- |
| 宿主机流式日志 | 有线 / 无线连接期间完整记录 | `artifacts/device-logs/<会话>/host-logcat.log` |
| 设备侧滚动日志 | 拔线 / adb 断开后仍继续写 | `artifacts/device-logs/<会话>/device-log-combined.log` |

两条日志都落在 `artifacts/` 下（已 gitignore，不进公开仓库）。

---

## 1. 第一次连接真机

### 1.1 打开开发者模式与 USB 调试

按 PICO 官方路径（[调试与预览](https://developer-cn.picoxr.com/document/unreal/test-and-build/)）：

1. 戴上头显，进入 **设置 > 通用 > 关于本机**；
2. 光标移到 **软件版本号**，连续点击多次，直到左侧导航栏出现 **开发者**；
3. 进入 **开发者**，打开 **USB 调试**；
4. 用**支持数据传输**的 USB 线连接电脑（纯充电线不行）；
5. 头显弹出「允许 USB 调试？」时勾选 **一律允许** 并确定。

> 关闭开发者模式：重复第 1–2 步，直到 **开发者** 选项消失。

### 1.2 用仓库里的 adb 确认

项目脚本优先用仓库内 platform-tools，不依赖 PATH：

```powershell
$adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
& $adb devices -l
```

判据只有一条：真机那一行的状态必须是 `device`。

| 状态 | 含义 | 下一步 |
| --- | --- | --- |
| `device` | 已授权，可调试 | 继续 |
| `unauthorized` | 头显没点「允许」 | 戴上头显确认弹窗；必要时重新插拔 |
| `offline` | 通信中断 | 换线 / 换 USB 口；`adb kill-server` 后重试 |
| 没有真机行 | 线或驱动/开关问题 | 先跑 `tools\device\doctor.ps1` 看提示 |

### 1.3 一台命令做自检

```powershell
powershell -File tools\device\doctor.ps1
```

它会打印：adb 路径、所有设备、真机型号 / 系统版本 / SDK / ABI、电量、存储、
屏幕分辨率，以及 `com.spacetraveler` 是否已安装、版本号。

`doctor.ps1` **只认真机**：只连着模拟器时它会明确报「没有检测到真机」并退出 2，
不会悄悄把包装到 `emulator-5554` 上。

### 1.4 无线调试（USB 不方便时）

**本项目的默认路径是经典 TCP 模式，端口 8020**（2026-12-06 真机实测可用，
实测装包 94.75 MB / 9.2 s，指令通道与空间截图同时可用）。一条命令开关：

```powershell
powershell -File tools\device\wifi-debug.ps1 -Action start    # 开（USB 先起一次 tcpip 8020）
powershell -File tools\device\wifi-debug.ps1 -Action status   # 看
powershell -File tools\device\wifi-debug.ps1 -Action stop     # 关 + 还原 USB 模式
```

脚本内部等价于：

```powershell
$adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
& $adb -s PB3110... tcpip 8020          # → restarting in TCP mode port: 8020
& $adb connect 192.168.31.124:8020       # → connected to 192.168.31.124:8020
```

三条实测事实：

1. `tcpip` 之后 **USB 仍可用**，两条连接同时在线是正常的；
2. 二者是**同一台物理机**（`ro.serialno` 相同），按 serial 计数会误判成两台；
3. **设备重启后 8020 失效**（`persist.adb.tcp.port` 为空），要重新 `-Action start`。

**`-Action stop` 是幂等的**（2026-12-06 修，见 [BUG-0291](../bugs/BUG-0291-wifi-debug-stop-fails-when-offline.md)）：
设备已离线 / 早已断开时它会输出「断开 …：本来就没连（adb: no such device），已跳过」，
**退出码仍是 0** 并且照样删掉状态文件。判据是"状态文件没了 + 8020 不再出现"，
不是"有没有真的断了一次连接"。

> 旧版这里会 `exit 1` 并留下状态文件 —— 根因是 `$ErrorActionPreference = 'Stop'` 把
> adb 写到 stderr 的 `no such device` 当成了终止错误，`trap` 直接退出，后面的清理没跑。
> 工具脚本里凡"对可能已不存在的对象操作"都走 `Invoke-SpaceTravelerAdbGlobal`（判 `ExitCode`）。

备选：Android 16 的 **TLS 无线调试**（配对码），配对长期有效，但 Wi-Fi 掉线时
系统可能自动关掉开关。本机未走这条路，需要时按下方命令操作：

1. 头显与电脑连**同一个 Wi-Fi**；
2. 头显：**开发者 > 无线调试**，允许当前网络；
3. 点 **使用配对码配对设备**，记下 IP、配对端口、6 位配对码；
4. 电脑：

```powershell
$adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
& $adb pair 192.168.x.x:<配对端口>
# 输入 6 位配对码
& $adb connect 192.168.x.x:<连接端口>   # 无线调试主页显示的另一个端口
& $adb devices -l
```

> 官方 PDC 工具与「PICO 互联」会抢占串流服务；只用 adb 时不需要装 PDC。
> 如果装过 PDC，先确认它没在后台占用设备。

---

## 2. 测试工具链

目录：`tools/device/`

| 脚本 | 做什么 | 什么时候用 |
| --- | --- | --- |
| `doctor.ps1` | 列设备、选定真机、打印系统 / 电量 / 应用版本 | 每次换线、换机器、装包前 |
| `install-run.ps1` | 构建 debug APK → `adb install -r -g` → 直接进 Stage | 部署新构建 |
| `test-session.ps1 -Action start` | 清日志、开宿主机流式日志、开设备侧滚动日志、可选部署 | **每轮测试开始** |
| `test-session.ps1 -Action status` | 看当前会话是否还在记录、日志多大 | 中途确认 |
| `test-session.ps1 -Action finish` | 停两条日志、拉回设备侧日志、合并、打印摘要 | **每轮测试结束** |
| `log-read.ps1` | 读一份 / 一目录日志，给时间范围、致命标记、关键事件、末尾行 | 测完复盘、把日志给 agent |
| `thermal-sample.ps1 -Serial <端点> -Seconds <N>` | 每 5 s 记一次 `thermal_zone0..2` + `gpubusy` + CPU7 频率，写 `artifacts/device-logs/thermal-*.csv` | **任何真机性能测量期间**（用于区分"跑满"与"降频"，见下） |

> **真机量性能必须同时记温度与频率**。同一句 `38 fps`，在满频（cpu7 = 1 497 600 kHz）与降频
> 是两件事、处置完全相反。`res status` 只回答"谁在跑"，不回答"是不是被降了"。
> 实测参照（2026-12-10，PICO Space Pro）：跃迁满负荷时 zone0 峰值 59.8 °C、cpu7 稳定在
> `1 497 600 kHz`（= `scaling_max_freq`）⇒ 未降频；降频点经验值 ~70 °C。

`test-session.ps1` 的会话状态存在 `artifacts/device-logs/session.json`，
同时只允许一轮会话；残留但进程已死的状态可以用 `-Force` 覆盖。

> `pico-cli 0.7.0` 也有同等能力（`device list` / `app install` / `log -f -o <file>` /
> `files pull`），多设备时同样要加 `-d <序列号>`。本目录脚本在它外面多包了三件事：
> **只认真机**、**会话状态**、**设备侧滚动日志**；日常临时看一眼用哪个都行。

---

## 3. 一轮测试的标准流程

```powershell
# 1) 部署 + 开始记录（构建、安装、直接进 Stage）
powershell -File tools\device\test-session.ps1 -Action start -Label "landing-A"

# 2) 戴上头显，按测试用例操作

# 3) 结束后停止记录、拉日志、打印摘要
powershell -File tools\device\test-session.ps1 -Action finish
```

如果这一轮只是复测、不重装：

```powershell
powershell -File tools\device\test-session.ps1 -Action start -SkipDeploy -Label "retest-1"
```

如果只想留宿主机日志（不写设备侧）：

```powershell
powershell -File tools\device\test-session.ps1 -Action start -NoDeviceLog
```

`finish` 默认会 `am force-stop com.spacetraveler`，保证下一轮是冷启；
想保留现场加 `-KeepAppRunning`。

---

## 4. 日志为什么要存两份

### 4.1 宿主机流式日志

`adb logcat -v threadtime` 由电脑侧持续写入文件。优点：字段完整、直接可读；
缺点：**拔线 / 无线断开就停**。

### 4.2 设备侧滚动日志（拔线兜底）

`test-session.ps1` 在设备上起一条后台 logcat：

```text
/sdcard/Download/SpaceTravelerLogs/live.log
（`nohup logcat -v threadtime -f live.log -r 8192 -n 4`，8 MB 滚动 × 4 份）
```

`nohup` 让它在 adb 会话断开后继续运行。**2026-12-06 模拟器已验证**：
`adb kill-server` 再 `start-server` 后，设备上的 logcat 进程仍在、滚动文件继续写。
真机是否同样成立**尚未验证**，首轮真机测试要专门确认一次（判据见 §6）。

设备侧日志只保留最近约 32 MB，长时间测试要中途 `finish` 一次再开新会话。

### 4.3 为什么不改应用代码去写日志文件

应用侧要捕获全部 `android.util.Log`，需要把 155 个文件的 `Log.*` 调用统一换成
可落盘的门面（约 1900 处），改动面大、收益只是「断连也能写」——而设备侧
logcat 已经能做到同一件事，且零侵入。**先用系统能力，别为测试改产品代码。**

---

## 5. 测完怎么读

```powershell
powershell -File tools\device\log-read.ps1 `
  -Path artifacts\device-logs\<会话>\host-logcat.log
```

输出包括：

| 项 | 用途 |
| --- | --- |
| 时间范围 / 总行数 | 确认这一轮覆盖了操作时段 |
| 应用相关行数 | 去掉系统噪声后的有效量 |
| 致命标记 | `FATAL EXCEPTION` / `ANR in` / 进程死亡 / `SIGSEGV` 等 |
| 关键事件计数 | `OPENING` / `CABIN-LAYOUT` / `FLIGHT-SAVE` / `DEBUG-CMD` / `ST-TRACE` / `NO_ENTRY` / `Exception` |
| 末尾 N 行 | 快速看最后发生了什么 |

退出码：`0` = 没发现致命标记；`1` = 有致命标记；`2` = 文件不存在 / 为空。
**`1` 就是这一轮不通过，不需要人再逐行找。**

按现象筛：

```powershell
powershell -File tools\device\log-read.ps1 `
  -Path artifacts\device-logs\<会话>\host-logcat.log `
  -Pattern "DOCK|SURFACE|NO_ENTRY|STAGE-OPEN"
```

设备侧日志用同一脚本读 `device-log-combined.log`。

---

## 6. 真机首轮要专门确认的事

这些是模拟器**证明不了**、必须在真机首轮拿日志或读数确认的：

| 项 | 判据 | 为什么模拟器不算 |
| --- | --- | --- |
| 真机 adb 可用 | `adb devices -l` 真机行 = `device` | 模拟器行是 `emulator-5554`，不能代替 |
| 设备侧 `nohup logcat` 活过断连 | 拔线 30 s 后用无线 / 重新插线 `adb shell "kill -0 <pid>"` 仍 alive，文件大小增长 | 只在模拟器验证过 |
| 应用能装、能起 | `install-run.ps1` 回 `Success`，`pidof` 有值 | 真机 ABI / 签名 / 系统权限可能不同 |
| Stage 能开 | 日志出现 `CABIN-LAYOUT: 进入 Stage` | 真机的空间能力 / 权限与模拟器不同 |
| 3D 实体可命中 / 可抓取 | 手柄射线命中日志、拖动后的回执 | 模拟器鼠标只给 2D 触摸（C15 / V12） |
| 真实房间网格与平面 | `room status` 到 `READY`，墙数 / 平面数 > 0 | 模拟器是预设房间（KB C51） |
| 帧率 | `res` 读 App/Sys FPS、CPU / GPU | 模拟器数字不能当真机预算 |
| 空间音频 | 声像随头部转动 | 模拟器没有可验证的声学环境 |
| 舒适度 / 眩晕 | 人眼判据 | 只能人戴 |

**先跑 `functional-suite-2026-12-06.md` 的 A（启动 / 房间）与 C（座舱 / 档位）两组**，
这两组最能暴露「真机与模拟器不是同一套环境」的问题；通过后再跑长链路（D/G/H）。

---

## 7. 常见问题

| 现象 | 先查 | 处理 |
| --- | --- | --- |
| `adb devices` 空 | `doctor.ps1` | 换数据线 / USB 口；确认 USB 调试开着；`adb kill-server` 后重试 |
| `unauthorized` | 头显弹窗 | 勾「一律允许」并确定；不行就撤销 USB 调试授权后重连 |
| 多台设备（模拟器 + 真机） | `adb devices -l` | 所有脚本用 `-Serial` 指定真机；不要用不带 `-s` 的 adb |
| 无线 `adb pair` 失败 | 是否同一 Wi-Fi / 配对端口是否过期 | 重新打开「使用配对码配对设备」拿新端口和码 |
| `install` 报签名冲突 | 之前装过不同签名的包 | `adb uninstall com.spacetraveler` 后重装 |
| 装上了但打不开 | `adb logcat -b crash -d` | 先看崩溃栈；再确认 ABI / 系统版本 |
| 日志里没有应用行 | 确认包名 / 进程 | `adb shell pidof com.spacetraveler`；`doctor.ps1` 看是否装上 |
| `test-session start` 说已有会话 | `-Action status` | 先 `finish`；确认旧进程已死后用 `-Force` |
| 设备侧日志没起来 | 看 start 的提示 | 可能 toybox 没有 `nohup`；宿主机日志仍有效，改用有线 / 无线保持连接 |
| 日志太大 | 会话目录大小 | 缩短单轮时长；设备侧自动滚动，宿主机日志手动清理 `artifacts/device-logs/` |

---

## 8. 证据纪律

1. **只有日志行 / 读数能当证据**；「画面看着对」不写进通过结论。
2. 每条结论带档位：`真机已验证` / `模拟器已验证` / `未验证`。
3. 引用日志时写清：会话目录、时间戳、TAG、原文关键字段。
4. 发现缺陷先查 `docs/bugs/`，判定是新 bug 还是旧 bug 复现，再修（规则见
   [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc)）。
5. 真机首轮如果发现「模拟器与真机行为不同」，把差异写进
   `docs/knowledge-base/`，项目文档只留指针。

---

## 9. 当前档位

| 项 | 档位 | 依据 |
| --- | --- | --- |
| PICO Space Pro 支持开发者模式 + USB 调试 | `真机已验证`（2026-12-06） | `adb devices -l` 出现 `PB3110MGLB140225B device` |
| 经典 TCP 无线调试（端口 8020） | `真机已验证`（2026-12-06） | `wifi-debug.ps1 -Action start` 全流程，两 serial 的 `ro.serialno` 相同 |
| `adb usb` 还原后 adbd 退出 TCP 模式 | `真机已验证`（2026-12-06） | `service.adb.tcp.port` 回到 `0` |
| 无线装包（94.75 MB → 9.2 s） | `真机已验证`（2026-12-06） | `install -r -g` 回 `Success`，退出码 0 |
| 无线启动进 Stage + 8766 直连 | `真机已验证`（2026-12-06） | `STAGE-OPEN[调试入口]: 平台接受（style=Mixed）`、`http://…:8766/cmd?c=status` 回 200 |
| `pico-cli capture screenshot --spatial` | `真机已验证`（文件产出）/ 画面一致性 `未验证` | 2.17 MB PNG；官方明确"取决于真机渲染路径" |
| Android 16 TLS 无线调试用 `adb pair` | `未验证`（官方文档） | [Android adb 无线连接](https://developer.android.com/tools/adb) |
| `pico-cli 0.7.0` 有 device / app / log / files 命令 | 本机已验证 | `pico-cli app logcat --help` |
| 设备侧 `nohup logcat` 活过 adb server 重启 | `模拟器已验证` | 2026-12-06，见 §4.2 |
| 真机帧率 / 持续负载 / 降频 | `未验证` | 尚未跑完整功能验收 |

---

## 10. 参考

- PICO《调试与预览》：<https://developer-cn.picoxr.com/document/unreal/test-and-build/>
- PICO《PDC 问题排查》（头戴端日志 `adb pull data/logs`）：<https://developer-cn.picoxr.com/document/pico-unreal-quickstart/pdc-faq/>
- PICO CLI《使用 PICO Emulator 运行和调试应用》（device / app / log / files / capture）：
  <https://developer-cn.picoxr.com/document/pico-cli/emulator-guide/>
- Android《Android 调试桥 (adb)》无线连接：<https://developer.android.com/tools/adb>
- 项目内：`docs/testing/functional-suite-2026-12-06.md`、`docs/knowledge-base/`
