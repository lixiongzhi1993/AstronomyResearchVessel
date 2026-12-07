# PICO Space Pro 真机调试手册（跨项目）

- 建立时间：**2026-12-06**
- 适用对象：**任何要在本机 / 本网络的真机 PICO Space Pro 上调试的应用**（不只 SpaceTraveler）
- 设备：PICO Space Pro，`ro.serialno = PB3110MGLB140225B`，OS **6.3.0** / Android **16 (API 36)**
- 档位：每条都标。**官方文档 ≠ 已验证**；`真机已验证` 指 2026-12-06 在这台设备上跑通过。
- 分工：本文是**操作手册 + 踩坑**。硬件规格见 [`01-hardware.md`](01-hardware.md)，
  性能基线见 [`02-performance.md`](02-performance.md)，连接细节见 [`00-index.md`](00-index.md)。

> **第 4 节是 SpaceTraveler 专属**，其他项目可以跳过；
> **第 1–3、5 节是通用的**（第 5 节是第二轮补的状态判读 / 冷进程 / Windows 脚本坑）。

---

## 0. 一句话结论

**真机能远程调试，但"独占"和"静默失败"是两件事必须先立规矩**：

1. 一台设备同一时刻**只许一个项目**调（用跨项目锁）；
2. 真机上的卡顿 / ANR 大多**不报错**——日志安静、画面在动、只是慢，或者进程被静默杀了。

---

## 1. 局域网 WiFi 调试配置

### 1.1 一次性准备（每台新设备一次）

| 步 | 动作 | 判据 | 档位 |
| --- | --- | --- | --- |
| 1 | 设置 > 通用 > 关于本机，连续点「软件版本号」直到出现「开发者」 | 导航栏出现「开发者」 | 官方 |
| 2 | 设置 > 通用 > 开发者 > 打开 **USB 调试** | 开关为开 | 官方 |
| 3 | USB 数据线连 PC（**USB 3.0 全功能线**，主机后置口） | 头显弹「允许 USB 调试？」，勾「一律允许」 | 官方 |
| 4 | PC 侧 `adb devices -l` | 出现一行以 `device` 结尾 | 真机已验证 |

驱动异常时看设备管理器：应出现 **PICO Composite ADB Interface**；
没有就装 `Streaming Runtime Service\drivers\picousb\picousb.inf`。

### 1.2 两条无线路径

| 方式 | 命令 | 特点 | 档位 |
| --- | --- | --- | --- |
| **经典 TCP（推荐，本项目用 8091）** | USB 连着先 `adb -s <serial> tcpip 8091`，再 `adb connect <IP>:8091` | 端口固定，不依赖 mDNS；**重启设备后失效** | 真机已验证 |
| Android 16 无线调试（TLS） | 头显「无线调试 > 使用配对码」，PC `adb pair <IP>:<配对端口> <6位码>` | 配对长期有效；Wi-Fi 掉线可能把开关**自动关掉** | 通用 Android 事实，真机未验证 |

**本机实测（2026-12-06）**：

```powershell
& adb -s PB3110MGLB140225B tcpip 8091   # → restarting in TCP mode port: 8091
& adb connect 192.168.31.124:8091        # → connected to 192.168.31.124:8091
```

两条硬事实：

1. `tcpip` 之后 **USB 仍然可用**，两条连接同时在线是正常的；
2. 二者是**同一台物理机**（`ro.serialno` 相同），任何按 serial 计数的逻辑都必须先归一。

### 1.3 端口号：三个端口，改法各不相同

调试链路上有**三个**端口，换项目 / 换机器时最容易漏：

| # | 端口 | 归谁 | 默认值 | 怎么改 | 漏改的症状 |
| --- | --- | --- | --- | --- | --- |
| 1 | **adb TCP 端口** | 设备端 adbd | `8091`（本项目）；AOSP 默认 `5555` | 设备侧 `adb -s <serial> tcpip <新端口>`，然后 `adb connect <IP>:<新端口>` | `adb devices` 里没有无线那一行 |
| 2 | **应用内调试指令通道** | 应用自己（HTTP） | `8766` | 改 `debug/command/DebugCommandServer.kt` 的 `DEBUG_COMMAND_PORT`；脚本用 `-Port` 显式传 | 脚本回 `error: 无法连接`；日志里是别的端口 |
| 3 | **adb forward 的本地端口** | 宿主机 | 与 #2 相同 | `adb forward tcp:<本地> tcp:<设备>`，两边**都要对** | 请求打到别人的服务上（曾经回 404） |

**为什么本项目把调试通道从 8765 改到 8766**：8765 在开发机上被一个无关进程
（`zhiyuan-agent.exe`）占着，`adb forward` 直接报 `cannot bind listener`，
于是请求被转发到别人的服务上、回 `404`——**看起来像"调试通道没起来"**。
选 87xx 是因为 PICO 工具链默认端口散落在 8000–9000，但不占 8766。

**改端口前的自检（必做）**：

```powershell
netstat -ano | Select-String ":8766"        # 有 LISTENING 就说明已被占
Get-Process -Id <pid>                        # 看清是哪个进程（别抢别人的）
```

判据：**看状态列是不是 `LISTENING`**。只看"端口出现过"会把 `TIME_WAIT`（`06`）
误判成"服务在"，这是本项目踩过的坑（KB C94）。

**三个端口的联动关系**（改一个必须改另外两个）：

```
设备 adbd  <--(1) 8091-->  宿主 adb  --(3) forward-->  宿主回环
                                                        |
应用内 DebugCommandServer  <----------(2)--------------+  8766
```

### 1.4 无线掉线的处理顺序

1. 换线 / 换主机 USB 口（优先 3.0 后置口）；
2. `adb kill-server` → `adb devices`；
3. 还不行切无线（§1.2）；
4. 无线也掉 → 这轮只能靠**设备端落盘日志**（§2.3），测完再接回来拉。

> ⚠️ **`adb kill-server` 会丢掉所有 TCP 连接**，且 adb server 重启时**不读任何已存连接**。
> 症状是"无线突然 `device not found`，但头显根本没重启"。修法：重新 `adb connect`。
> 档位：真机已验证。

### 1.5 多设备：`-s` / `-d` 是硬要求

本机常驻一台模拟器（`emulator-5554`）。一旦真机也连上：

| 工具 | 不指定设备时 | 必须怎么做 |
| --- | --- | --- |
| `adb` | 报 `more than one device` | 每条命令 `-s <serial>` |
| `pico-cli` | 选择顺序：显式参数 → **模拟器** → 唯一在线设备 | `-d <serial>`，或 `PICO_CLI_DEVICE=<serial>` |
| `send-command.ps1` | 内部用裸 `adb forward` | 真机必须传 `-HostName <IP>`，**或**先关模拟器 |

> 最容易出的事故：结论挂在真机名下，其实是模拟器跑出来的。
> 拿不到结论比拿错结论好——**先 `adb devices -l` 看清有几条**。

### 1.6 调试占用：跨项目设备锁

一台设备同一时刻只许一个项目调。锁放在**用户级共享目录**（不在任何仓库里，
否则别的项目看不见）：

```
%USERPROFILE%\.pico\device-locks\<物理序列号>.lock
%USERPROFILE%\.pico\device-locks\history.log    ← 谁什么时候用过、为什么停
```

| 动作 | 命令 | 退出码 |
| --- | --- | --- |
| 看现状 | `debug-session.ps1 status` | 0 |
| 开工 | `debug-session.ps1 start -Purpose "<这轮验什么>"` | 0 成功 / 2 被占 / 4 环境错 |
| 收工 | `debug-session.ps1 stop -Reason "<为什么停>"` | 0 |
| 接管 | `debug-session.ps1 force -Serial <serial> -Reason "<用户原话>"` | 0 |

设计上的四条约束（都已在脚本里实现）：

| 约束 | 为什么 |
| --- | --- |
| 锁按**物理序列号**归一（`getprop ro.serialno`） | 同一台机的 USB 名与 `IP:8091` 是两个名字，按名字加锁等于没锁 |
| **原子创建**（`FileMode.CreateNew`） | 两个进程同时 start 时只有一个能拿到 |
| **不自动接管、不自动回收 stale 锁** | 抢锁会让"正在验收的那一轮"数据作废，必须由人决定 |
| `stop` 容忍设备离线 | 用户说停时线可能已经拔了，要按"本项目持有的锁"兜底释放 |

**跨机器的边界（重要，容易被忽略）**：

> 锁是**按 PC 隔离**的（`%USERPROFILE%` 在各自机器上）。
> **两台电脑同时连同一台头显，锁拦不住**——它们各自看到"无锁"。
> 跨机器只能靠人协调：谁先开工谁先说，或者干脆约定一台机器专用于真机。

### 1.7 授权纪律（硬规矩）

| 说法 | 算不算开始指令 |
| --- | --- |
| 「开始真机调试」「用真机测一下」「跑真机验收」「上真机」 | ✅ 算 |
| 用户给了具体判据（「上真机看 8K 星空会不会崩」） | ✅ 算 |
| 「真机现在插着」「设备连上了」 | ❌ 只是环境信息 |
| 「看看这个 bug」「改一下 XXX」 | ❌ 不涉及设备 |
| 上一轮批准过、这一轮没说 | ❌ **每轮都要重新批准** |

- **只有开发人员发出准确指令才开始实机调试**。拿不准就问一句「要现在开真机吗？」，
  不要用"反正他想让我测"推理出批准。
- **发出停止指令立即停止**：「停」「别测了」「拔了」「先停一下」——
  立刻 `stop`，不再执行任何一条"就差最后一步"的命令，并交代：做了哪些操作、留下哪些日志/包。
- **凡是模拟器能给出的结论，不要占用真机**；模拟器的数字也不能当真机证据。

停止后必须做的三件事：

1. `stop` 释放锁（设备离线也能释放）；
2. 把设备端落盘日志拉回本地，**写出路径**（人要知道去哪找）；
3. 清掉自己留下的临时状态：`adb forward --remove`、设备端临时文件、非必要不停留的 `logcat -f` 进程。

---

## 2. 共性踩坑（跨项目，不限于本项目）

### 2.1 `logcat -f` 在前台会**一直不返回**，把整条命令链卡死

**现象**：一条组合命令（`... ; logcat -f ... ; am start ...`）里，`am start` 永远不执行，
应用就像"没启动"。

**原因**：`adb shell logcat -f /data/local/tmp/x.log ...` 在设备上是**长跑进程**，
`adb shell` 会一直等它，**不返回**。

**正确做法**（三选一）：

```powershell
# A) 后台跑（推荐；后续命令照常执行）
Start-Process -FilePath $adb -ArgumentList "-s $S shell logcat -f /data/local/tmp/st-run.log -r 4096 -n 4 -s SpaceTraveler" -WindowStyle Hidden

# B) 用 pico-cli（自带超时）
pico-cli log -f -t <TAG> -o .tmp-logs\live.log --timeout 15m -d <serial>

# C) 不开落盘，直接用缓冲区回溯（写一行就跑，不会挂住）
adb -s <serial> logcat -d -v brief -s <TAG>
```

> 这条不是 SpaceTraveler 专属：**任何项目**把 `logcat -f` 写进命令链都会中招。
> 判据：命令卡住超过 3 s 且没有输出 ⇒ 先怀疑这一条，不要怀疑应用没启动。

### 2.2 真机的 ANR 是「后台 ANR，静默处决」

| 环境 | ANR 形态 |
| --- | --- |
| 模拟器 | 弹窗 + 可以点「等待」 |
| **真机** | **前台一失焦 → 变后台 ANR → 无弹窗、无「等待」、直接 kill** |

证据链（真机 OS 6.3.0，主线程被占 6 s 级）：

```
wm_pause_activity: <我们的 activity>, userLeaving=true   ← Stage 被系统收回
wm_resume_activity: com.picoxr.launcher/.MainActivity    ← 回桌面
am_anr: Input dispatching timed out (... Waited 5000ms for FocusEvent(hasFocus=false))
am_kill: [0,<pid>,<pkg>,149,bg anr]                      ← adj 149 = 后台
```

**三条必守口径**：

| 口径 | 内容 |
| --- | --- |
| 判据 | 不能只查 `am_anr` 为空，**必须同时**查 `am_kill … bg anr` 为空、且没有 `wm_pause_activity: <我们的 activity>` |
| `hide_error_dialogs` | 与真机无关：后台 ANR 根本不弹窗，改这个设置既挡不住也救不了 |
| 输入面 | 真机**眼动游标持续产生 `HOVER_ENTER`**，5 s 输入派发看门狗几乎一进 Stage 就武装；模拟器平时没输入 = 没有看门狗 ⇒ **同样的阻塞在模拟器上没事、真机上立刻超时** |

> 具体检查脚本（R1–R4，45 s 内判"活没活过启动期"）见 **§5.3**。

**拿 ANR 栈**（OS 6.3.0 未 root）：

| 手段 | 结果 |
| --- | --- |
| `dumpsys activity lastanr` | 只有 ~80 行，**不含 `DALVIK THREADS`** |
| `cat /data/anr/…` | `Permission denied` |
| `adb bugreport` | 能拿，但体积大、首启场景未必来得及 |
| `logcat -b events` 的 `am_anr` | 只有 subject 字符串，没有栈 |

⇒ 真机上定位到"函数区间"容易（用应用自己日志的两侧边界夹），定位到"哪一行"很难。
**所以应用自己要打足够的时间戳日志**，不要指望事后从系统侧挖栈。

### 2.3 日志分三层，别只开一层

| 层 | 命令 | 优点 | 缺点 |
| --- | --- | --- | --- |
| 宿主实时 | `adb logcat -v threadtime -s <TAG> AndroidRuntime ActivityManager` | 立刻看到 | **一断线就没** |
| **设备落盘（兜底）** | `adb shell "logcat -v threadtime -f /data/local/tmp/x.log -r 4096 -n 4"` | adbd 重启只损失之后的部分 | 需要后台跑（§2.1） |
| 系统日志 | 头显开启「日志记录」后 `adb pull /data/logs` | 平台侧问题唯一线索 | 体积大 |

`/data/local/tmp` 的理由：`shell` 身份可读写、不受分区存储限制、**设备重启仍在**、`adb pull` 不需要 root。

### 2.4 截图：`screencap` 拿不到立体合成层

| 目的 | 命令 |
| --- | --- |
| 空间画面（Stage 内 3D） | `pico-cli capture screenshot --spatial --size 1920x1080 -o shot.png -d <serial>` |
| 普通帧缓冲 | `adb exec-out screencap -p > shot.png` |

- `--spatial` **必须配 `--size`**，缺了直接报 `Error: --size is required`。
- 官方明确：**特定立体 UI 的截图效果取决于真机渲染路径，以真机为准**。
  截图和头显里看到的不一致，先记录，不要当成应用画错。

### 2.5 装包与权限

```powershell
adb -s <serial> install -r -g app\build\outputs\apk\debug\app-debug.apk
```

| 坑 | 处理 |
| --- | --- |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 签名不一致（不同机器的 debug keystore）→ `adb uninstall` 再装（**会丢存档**） |
| `-g` 是否够用 | 本机实测 `-g` **能**授予 `com.picovr.permission.SPATIAL_DATA`（OS 6.3.0），不需要再 `pm grant` |
| 装完没变化 | `install -r` 会**复用旧容器**，Stage 的 `stageStyle` 等容器参数不会更新；改这些要卸载重装 |
| 无线装包速度 | 94.75 MB / **18.5 s**（≈5.1 MB/s），完全够用，不必为装包插 USB |

### 2.6 其他高频坑

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 端口"在"但连不上 | 看的是 `TIME_WAIT`（`06`）不是 `LISTENING` | 只看状态列 |
| 请求回 404 而不是连不上 | 端口被**别人的服务**占了，`forward` 静默转过去 | `netstat` 查 PID |
| 模拟器的性能数字不能外推 | GPU 指标恒 0、帧率上限约 60 | 性能结论只认真机 |
| 模拟器从不给手柄 6DoF | `latestData().left/right` 恒 `null` | 手柄相关只能真机验 |
| 长时间跑同一 Stage 截图会"冻结" | 三条截图通道一起回同一帧 | 重建 Stage 或改用 `screencap` |

---

## 3. 设备特性与开发注意事项

### 3.1 关键规格（实测 + 官方）

| 项 | 值 | 对本项目/任何 VR 应用的意义 |
| --- | --- | --- |
| SoC | **SM8850P**（骁龙至尊空间计算），8 核 | — |
| CPU | 2 × 4.608 GHz + 6 × 3.6288 GHz | **没有小核**：后台线程抢核会与渲染线程正面竞争 |
| 内存 | **16 GB 统一内存**（CPU/GPU 共享） | 大贴图不是问题，但"同时 N 扇窗 + 8K"要看峰值 |
| GPU | **Adreno 840**，GLES 3.2 / **Vulkan 1.4** | 可跑完整自定义着色器（体积步进、后处理） |
| 显示 | 单眼 **3840×3552 @ 90 Hz**；Android 层 **4160×2176** | 帧预算按 **11.1 ms** 算，不是 16.6 ms |
| FOV | 水平 105° × 垂直 85° | — |
| 光栅扩展 | `texture_foveated`、`multiview2`、`fragment_shading_rate`、`frame_extrapolation` | 注视点渲染有原生支持，不必左右眼各画一遍 |
| OS | **6.3.0** / Android **16 (API 36)** | — |

> 易错点：`wm size` 的 4160×2176 是**逻辑画布**，不是单眼面板分辨率（3840×3552）；
> 也不是 `8320×2176`（那是左右眼合成层）。引用"应用能拿到多大画布"用前者。

### 3.2 温度：空载就已经很热

| 热区 | 空载读数 |
| --- | --- |
| `cpu-0-3-1` | **70.5 °C** |
| `HMD_skin_total_max`（头显外壳） | **43.8 °C** |
| `box_skin_total_max`（计算盒外壳） | **44.1 °C** |
| 面板 | 44.3 / 45.8 °C |
| 电池 | 35.0 °C |

**必须记住**：

1. 这是**空载/刚启动**读数，不是跑应用时的读数；
2. 头显外壳 44 °C 已经"能明显感觉到温"，高负载会更高；
3. **不是所有热区都可解释**（有 `-40960` 这类无效值），别对单个热区下结论；
4. 真机帧率**必须连温度一起记**，否则"跑满 90"和"降频后 72"分不清。

**尚未采集**：跑应用 10 分钟后的持续频率、降频起始温度、计算盒 vs 头显温升差。

### 3.3 基于真机特点的开发注意事项

| # | 注意事项 | 依据 |
| --- | --- | --- |
| 1 | **主线程绝不阻塞**；8 核无小核，后台线程会直接抢渲染的核 | §3.1 |
| 2 | 帧预算按 **11.1 ms**（90 Hz）设计，不是 60 Hz 的 16.6 ms | §3.1 |
| 3 | 眼动游标会持续产生输入事件 ⇒ **5 s 输入看门狗在真机上一进场景就武装** | §2.2 |
| 4 | **不要用 `frame_extrapolation` 伪造流畅度**：那是用旧帧插值，画面不再逐帧成立 | §3.1 |
| 5 | 真机才有 GPU 读数（`/sys/class/kgsl/kgsl-3d0/gpubusy`），但 1 s 窗口**噪声极大** | §3.4 |
| 6 | 长时间高负载必须单独验降频；**不能假设能一直满频** | §3.2 |
| 7 | 立体 UI 的截图以真机为准，像素判据要留容差 | §2.4 |
| 8 | 装包后 Stage 的容器参数不会因 `install -r` 更新 | §2.5 |

### 3.4 性能读数怎么写才可信

```powershell
$base = "http://<设备IP>:8766/cmd?c="
Invoke-WebRequest ($base + "res%20reset") -UseBasicParsing | Out-Null
Start-Sleep -Seconds 10          # 不要更短：样本太少
(Invoke-WebRequest ($base + "res") -UseBasicParsing).Content
```

| 读数 | 可信度 |
| --- | --- |
| `帧 样本=… 间隔均=… 帧体均=… → Nfps` | **主判据** |
| `帧体均`（ms） | **主判据** |
| `GPU 占用`（gpubusy） | 只判"是否 GPU 端饱和"（99% = 饱和，64% = 未饱和）；同一版本连测三次能读到 51.7% / 90.6% / 99.1% |
| 模拟器的任何性能数 | ❌ 不可用 |

> 换档后**至少等 6 s** 再 `res reset`（脚本切换有延迟）。

---

## 4. SpaceTraveler 专属（其他项目可跳过）

### 4.1 出舱到地表「非常卡顿」的根因（BUG-0280）

**用户原话**：「测试发现，出舱非常卡顿」→「关闭体积云不卡顿，换用贴图云」→
「我注意到，当前添加**雾**特效，出舱无云层也会卡顿」。

#### 实测数据（真机，同一落点）

| 配置 | fps | 帧体 | GPU |
| --- | --- | --- | --- |
| 合成天空 + 体积云（默认，改动前） | **2.4** | 24.2 ms | 99.5% |
| 合成天空 + 云量 0 | **3.4** | — | 99.3% |
| 合成天空 + 关云层 | **10.7** | **64.9 ms** | 99.4% |
| 顶点色云 + 无云 | 32.7 | 21.8 ms | — |
| **贴图云（现默认）** | **27.3–35.8** | 21.5–24.0 ms | 99% |
| 贴图云 + **关地形** | 28.5 | 27.2 ms | **64.0%** |

#### 根因

**`ShaderDomeGpu` 把「大气散射 + 空气透视 + 体积云步进」放在同一个全屏片元着色器里。**
天穹铺满视野 ⇒ 等于整屏跑一次重负载片元。

- 关云只是让步进循环变短，**片元本身还在** ⇒ 3.4 fps / 10.7 fps；
- 用户读成"雾"的那层就是**大气散射渐变**，不是 `airDome` 空气透视层
  （`airDome` 是 3185 顶点薄片，开关对帧率无显著影响：27.2 vs 27.3 fps）。

#### 为什么以前没发现

判据一直放在"云画出来没有"（像素/覆盖率），**从没单独量过「关云之后的帧率」**。
前几轮的性能结论都被"模拟器帧率不能当真机用"带过去了。

### 4.2 优化重点（按收益排序）

| # | 方向 | 现状 | 建议 |
| --- | --- | --- | --- |
| 1 | **别让全屏片元成为默认路径** | 贴图云已设为默认（一次纹理采样） | 合成天空路径**保留但不做默认**；要恢复必须先解决全屏成本 |
| 2 | **地形是第二道瓶颈** | 63 tile 把 GPU 推到 99%；关地形降到 64%、28.5 fps | 下一项查 egress 期 **tile 预算与片元成本**（`T3-TILED`），不是继续动云 |
| 3 | **贵的东西放进预装期** | 贴图云烘焙 **17.4–20.8 s** | 必须在**停靠（还没穿门）**就起烘，否则玩家看到十几秒"没有云的天" |
| 4 | **"空闲"不等于"取消正在做的事"** | `CloudDomeTextureLayer.idle()` 曾取消进行中的烘焙，与预装期 `pump` 交替 ⇒ 反复取消、白付 8 s | 结果留着不要钱，但重做很贵 |
| 5 | 帧预算 | 27 fps 仍不满 72 Hz | 剩余成本在**地形**，不在云 |

**不变式**（修复后必须一直成立）：

> 在有大气的地表，只要 `cloudRenderMode != GPU_SKY`，天穹与云**不得**经过同一个全屏片元着色器；
> 且同一 `frame` + 同一云量下，贴图云与顶点色云对"哪一片天空有云"的判断必须一致。

**复测判据**：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*CloudDomeTextureTest*"
```

- 穿门后 `res` 的 fps **不得低于 20**（当前基线 27–36）；
- `cloud mode gpu` + `surface world cloud off` 必须**仍复现"关云也卡"**——
  如果不再复现，说明合成天空路径被改过，要重新确认默认值；
- `logcat -s SpaceTraveler | grep 贴图云`：`已就绪` 必须在**穿门前**出现。

### 4.3 项目专属的其他坑

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 出舱后调试通道连不上（`EADDRINUSE`） | 旧 Stage 的 `DebugCommandServer` 套接字**晚于**新 Stage 装配才释放 | 新 Stage 起通道要**重试**；`SO_REUSEADDR` 不能让两个同时在监听的套接字共用端口 |
| `closeStage()` 之后那段代码永远不跑 | 关 Stage 会**销毁发起切换的那棵组合树**，`rememberCoroutineScope` 随之取消 | 切换必须由**活得比两个 Stage 都长**的进程级对象发起（`EgressStageTransition`） |
| 改 Stage 的 `stageStyle` 没生效 | `install -r` 复用旧容器 | 卸载重装 |
| 默认窗口在 Stage 打开时"被收起" | 产品行为：`DEBUG-CMD: [panel] 默认窗口已收起` | 属预期；退出 Stage 后能否自动恢复**未验证** |
| 探针读数突然"变好" | 可能有人**手点了进场景**，那一轮其实是 Full Space | 见 §4.4 |

### 4.4 测量纪律：Shared Space 与 Full Space 的能力差异

**真机实测（2026-12-06，本次验收）**：只开默认 `WindowContainer`（**没有 Stage**）时——

| provider | Shared Space | 进 Stage（Full Space）后 |
| --- | --- | --- |
| `PlaneTrackingManager` | **`PAUSED`，15 s 内 `count=0`** | `RUNNING`，`count=38` |
| `MeshTrackingManager` | **`PAUSED`，15 s 内 `anchors=0`** | `RUNNING`，`anchors=38` |
| `SPATIAL_DATA` 权限 | `granted=true`（**已排除权限原因**） | 同 |

**推论**：

1. 房间感知（平面 / 网格 / 空间锚点）**只在有 Stage 时可用**。
2. "舱内改成 `WindowContainer` 换多应用共存"这条路**在感知层就断了**：
   没有网格 = 没有真实墙面，舷窗贴墙、传送门落地全部无从建立。
3. 空间锚点也是 Stage 专属 ⇒ 面板**钉不到真实墙上**。

**测量纪律（本次踩过）**：判"Shared Space 下能不能用"之前，必须先确认**一个 Stage 都没开**：

```powershell
adb -s <serial> shell dumpsys activity com.spacetraveler | Select-String "type=stage"
# 有输出 = 已经在 Full Space，这一轮读的不是 Shared Space
```

第一轮探针跑到一半有人手点了"进入宇宙场景"，读数变成 `RUNNING/count=38`，
**差点被当成 Shared Space 的证据**。

复测入口（仅 debug 包，产品路径不到）：

```powershell
adb -s <serial> shell am start -n com.spacetraveler/.platform.LaunchActivity `
  --ez com.spacetraveler.extra.SENSE_PROBE true
# 日志：SHARED-PROBE: 开始 … 结束
```

### 4.5 SpaceTraveler 的调试起点

```powershell
# 1) 默认 2D 窗口（Shared Space），8766 起
adb -s <serial> shell am start -n com.spacetraveler/.platform.LaunchActivity

# 2) 直接进宇宙 Stage（debuggable 包后门）
adb -s <serial> shell am start -n com.spacetraveler/.platform.LaunchActivity `
  --ez com.spacetraveler.extra.OPEN_STAGE true
```

判据（缺一个就不算跑起来）：

| 判据 | 日志串 |
| --- | --- |
| 应用起来了 | `OPENING:` / `STAGE-OPEN[进入宇宙场景]: 平台接受` |
| 房间扫描拿到墙 | `ROOM-SCAN:` 且不是 `SPATIAL_DATA … 未授权` |
| 帧循环在跑 | `FRAME:` 周期出现 |
| 调试通道在监听 | `DEBUG-CMD: 指令通道已监听 0.0.0.0:8766` |

> `am start` 不带 `OPEN_STAGE` 时停在 2D 窗口。**8766 只有在应用前台时才可达**；
> 应用没起 / 在后台时是 `connection refused`，不要当成"端口改错了"。

---

## 5. 补充经验（第二轮：状态判读、冷进程、Windows 脚本）

> 本节是第二轮真机验收（2026-12-06 下午）补出来的。**前四小节通用**（任何项目都会中），
> §5.5 的 `dumpsys` 读法通用但字段是 PICO Spatial 的，§5.6 是 Windows 宿主的坑。

### 5.1 应用"关掉了"不等于"没在运行"：缓存进程会一直占着端口

**现象**：用户已经退出应用，但 `pidof <pkg>` **仍有值**、`8766` 仍 `LISTEN`、
发调试指令回 `pending=1/2/3`（"已排队，下一帧执行"）——**永远不执行**。

**真相**：那个 pid 是系统的**缓存进程**（状态 `S` 休眠），不是还在跑场景。

```
dumpsys activity processes → ProcessRecord{… <pid>:<pkg> …}   ← 缓存进程
visible 计数 = 0                                              ← 没有任何可见窗口
```

**为什么会"命令排队但不动"**：指令在**下一帧**执行，而缓存进程**不渲染**，
所以永远等不到"下一帧"。队列只会一直挂着。

| 误判 | 实际 | 正确判据 |
| --- | --- | --- |
| `pidof` 有值 ⇒ 还在跑 | 可能是缓存进程 | 同时看 `dumpsys activity processes` 的 `visible` 与状态 |
| `8766` 在 LISTEN ⇒ 服务正常 | 缓存进程占着 socket | 端口只证明"有个进程持有"，不证明"在处理" |
| 指令回了 `pending` ⇒ 快执行了 | 不渲染就永远不执行 | 前台 + `FRAME:` 在增长 才算真在跑 |

⇒ **判断"应用在不在跑"的唯一可靠组合**：`pidof` 有值 **且** `dumpsys activity processes`
里它的 `visible` 计数 > 0（不在 cached 列表）**且** `FRAME:` 日志在增长。
三者缺一都不能下"在跑"的结论。

### 5.2 冷进程性能 ≠ 暖进程性能：同一段代码差 **55×**

**事实**（真机 + 模拟器对照，同一条链路：进程内首次在主线程逐像素烘焙 1792×256 图集）：

| 环境 | 耗时 | 说明 |
| --- | --- | --- |
| 模拟器（已暖过） | **117 ms** | BUG-0156 记的"117 ms 一档" |
| **真机（冷进程）** | **6 404 ms** | 458 752 个像素 × 逐像素程序化运算 |

差 **55×**。最可能的原因是**冷进程走 ART 解释器**，逐像素循环比 JIT 之后慢一到两个数量级
（这部分仍是 `未验证`）。

**这带来三条必须遵守的纪律**：

| # | 纪律 | 原因 |
| --- | --- | --- |
| 1 | **第一次运行的任何耗时数字都不能当基线** | 冷进程可能是暖进程的几十倍 |
| 2 | 性能验收前**先暖一次**（跑一遍再测） | 否则量到的是"首次烘焙"而不是稳态 |
| 3 | **"逐像素程序化烘焙在主线程"= 冷启动必然出事** | 真机上这条直接把启动帧压到 6 s 级 → ANR |

> 更隐蔽的一点：这段代码**以前在模拟器上只花 117 ms，所以从未被当成风险**。
> 教训是"**这段代码从未在冷启动路径上被真机量过**"，而不是"真机更慢"。

### 5.3 首启必 ANR：先确认"活过启动期"，再做任何验收

**现象**（本项目真机实测，2 次启动 2 次死）：全新安装后**首次**进 Stage，
在 **13–15 s** 内被系统处决，**一次画面都没看到**。

**为什么"能活下来"要单独验**：真机的前台失焦会把应用变成后台，后台 ANR 是**静默杀**
（见 §2.2），所以"没崩"和"没死"不是一回事。

**通用检查清单**（30 行的脚本就能跑，与具体项目无关）：

```powershell
$D = "<serial>"
adb -s $D logcat -c -b events
adb -s $D shell "am start -n <pkg>/<activity>"      # 或按项目自己的启动方式
Start-Sleep 45                                       # 真机在这之前就可能死

adb -s $D shell "pidof <pkg>"                        # R1 判据：必须有值
adb -s $D logcat -d -b events | Select-String "am_anr"                    # R2 前台 ANR
adb -s $D logcat -d -b events | Select-String "am_kill.*bg anr"           # R3 后台静默杀
adb -s $D logcat -d -b events | Select-String "wm_pause_activity.*<pkg>"  # R4 Stage 被收回
```

**通过判据 = 有 pid + R2/R3/R4 三条都为空**。只满足 R2 为空**不算通过**
——静默杀那一形态里 `am_anr` 是有的、但弹窗没有。

⚠️ **顺序纪律**：先确认"能活过启动期"，**再**谈截图 / 帧率 / 观感。
首启那一轮不要安排任何画面验收——它大概率活不到你要拍的那一刻。

### 5.4 系统浮层 ≠ 应用被挤到后台（`topResumedActivity` 会骗人）

**现象**：`dumpsys` 里 `topResumedActivity` 显示的是**别的应用**（投屏助手之类），
于是判"我们的应用被顶到后台了"。

**真相**：那是一个**系统浮层**，不是全屏应用：

```
Window{… picostreamassistant/…RemoteDisplayActivity}
  mAttrs={(0,0)(wrapxwrap) gr=TOP START CENTER ty=98 fmt=TRANSLUCENT
    fl=DIM_BEHIND NOT_FOCUSABLE NOT_TOUCH_MODAL LAYOUT_NO_LIMITS …}
  Requested w=1094 h=128
```

判据是三个属性：

| 属性 | 含义 |
| --- | --- |
| `ty=98` | 系统 overlay 窗口类型（不是 `ty=1/2/3` 那种应用窗口） |
| `NOT_FOCUSABLE` | **不抢输入焦点** ⇒ 不占前台 |
| `NOT_TOUCH_MODAL` | 不拦截触摸 ⇒ 下面的应用照常收事件 |

⇒ `topResumedActivity` 报它，**只因为它是 resumed 的浮层**，不代表它把你的应用顶掉了。
真正的判据是"我们的 activity 是 `STOPPED` 还是 `RESUMED` / `paused`"。

**但有一条真影响**：浮条本身几乎不花代价，**一旦"开始投屏"，它会用 MediaProjection 抓帧 +
硬件编码，和渲染抢同一个 GPU** ⇒ 帧率读数立刻失真。量性能前先查有没有活动捕获：

```powershell
adb -s $D shell "dumpsys media_projection | Select-String 'Media Projection'"   # 期望 null
```

### 5.5 读 Stage 容器状态：`dumpsys activity <pkg>` 的容器段

判"现在到底在哪个空间状态 / Stage 有没有真的开"的可靠手段，比看日志靠谱：

```powershell
adb -s $D shell "dumpsys activity <pkg>" 2>$null |
  Select-String -Pattern "Spatial Container" -Context 0,4 | Select-Object -First 1
```

**已核实存在的三个字段**（真机 dump 原文：`type=stage, visible=true, focus=true`）：

| 字段 | 怎么读 |
| --- | --- |
| `type=window_group` | 默认 2D 容器 ⇒ **Shared Space**（其他应用可共存） |
| `type=stage` | Stage ⇒ **Full Space**（独占，其他应用进后台） |
| `visible=` | **真正决定"看不看得见"**，比"曾经 `openStage` 过"可靠 |
| `focus=` | 是否持有输入焦点；失焦会被 `wm_pause_activity` 收回（见 §2.2） |

> ⚠️ 同一段 dump 里可能还带 `stageStyle` / `immersion` / `createTime` 之类的数字字段，
> 但**本项目没做过"数字 ↔ 枚举值"的对照实测**，所以不要把裸数字当判据。
> 要判 style，用应用自己的 `STAGE-OPEN: 平台接受（style=…）` 日志，或先跑一次已知配置做对照。

**两个高频用途**：

1. **判测量环境对不对**。要量"Shared Space 下某能力是否可用"，必须先确认
   `type=stage` **一条都没有**。实测踩过：探针跑到一半有人手点了进场景，
   读数从 `PAUSED/0` 变成 `RUNNING/38`，差点被当成 Shared Space 的证据。
2. **判容器是不是被复用了**。改 `stageStyle` / `immersion` 这类**容器参数**时，
   `install -r` 会**复用旧容器**，参数不更新（见 §2.5）；判据是"重新装一次前后，容器段是否是新建的那份"。

### 5.6 Windows 宿主侧脚本坑（与项目无关）

| 坑 | 现象 | 正确做法 |
| --- | --- | --- |
| **`$pid` 是只读内置变量** | `$pid = (adb … pidof …)` 报 `无法覆盖变量 PID，因为该变量为只读变量或常量`，且**脚本不中断**，后面报出的是**PowerShell 自己的 pid** | 用 `$appPid`；名字里带业务含义，别用单字母/系统名 |
| **两个 `logcat -f` 同时写同一个设备文件** | 日志出现重复行、行被截断，读起来像"应用重复执行了" | 开新一轮前先 `ps`/`kill` 掉旧的那个；判据是设备上只有一个 `logcat` 进程 |
| **`Set-Content -Encoding UTF8` 会写 BOM**（PowerShell 5） | 被原生工具读的配置文件首行带 `EF BB BF`，解析失败/行为异常 | 用无 BOM 写法：`[System.IO.File]::WriteAllText($p,$t,(New-Object System.Text.UTF8Encoding($false)))` |
| **`grep -m1` 造成 `Broken pipe`** | 输出里有 `Failed to write while dumping service activity: Broken pipe` | 这是"读一行就关管道"的正常现象，**不是故障**，别去修 |
| **大规模 `dumpsys` / `cat` 逐项执行** | 例如逐个 `cat` 192 个 `thermal_zone`，PowerShell 直接卡到超时 | 一次读一个关键项，或先 `Select-String` 过滤；不要对全量做逐条命令 |
| **`adb pull` 通配符** | 路径里的 `*` 在不同 shell 下行为不同 | 用引号包住整串：`"pull '/data/local/tmp/st-run.log*' .tmp-logs\"`，或先 `ls` 确认有哪些文件 |
| **`rg --type kt`** | 报 `unrecognized file type: kt` | 用 `rg --glob "*.kt"`（`--type` 只认内置类型表） |

### 5.7 帧率读数的前提：**画面必须在动**

引擎有**省电降帧策略**：`HMD 几乎静止 + 无交互输入 + 无内容更新` 三者同时成立时会主动降帧
（官方说法，实测在模拟器上能低到约 1 Hz）。

⇒ **静止画面读到的不是性能上限，是省电档。** 量帧率时必须保证：

| 要求 | 做法 |
| --- | --- |
| 画面在变 | 让相机/天体在动，或让 HUD 数值在刷新 |
| 头在动 | 真机上有自然眼动与微动；纯静止坐着会被判成"无输入" |
| **别同时开投屏** | 见 §5.4，MediaProjection 编码会和渲染抢 GPU |

判据：读数里 `帧 样本=` 的样本数要够（≥ 100），且前后两次读数不应出现"差一个数量级"的无解释跳变。

### 5.8 本轮仍未验证的两条（继续挂着）

| 项 | 状态 | 说明 |
| --- | --- | --- |
| `pico-cli capture screenshot --spatial` 得到的图**是否等于头显所见** | ⬜ 未验证 | 官方明确"取决于真机渲染路径"。**未做**人眼 A/B，所以任何"像素上看着对"的结论都只算 `未验证` |
| 无线 8091 与 Android 16 无线调试**哪条更稳** | ⬜ 未验证 | 8091 已连通，但**长时稳定性没测**（需各跑 30 min 数掉线次数） |

---

## 6. 来源与相关

| 内容 | 位置 |
| --- | --- |
| 硬件规格与热区读数 | [`01-hardware.md`](01-hardware.md) |
| 地表性能基线（含读数写法） | [`02-performance.md`](02-performance.md) |
| 连接 / 日志 / 截图全量说明 | [`00-index.md`](00-index.md) |
| 调试占用锁规则 | [`.cursor/rules/real-device-debug-gate.mdc`](../../../.cursor/rules/real-device-debug-gate.mdc) |
| 调试流程技能 | [`.cursor/skills/real-device-debug/SKILL.md`](../../../.cursor/skills/real-device-debug/SKILL.md) |
| 出舱卡顿缺陷记录 | [`docs/bugs/BUG-0280`](../../bugs/BUG-0280-surface-egress-stutter-volumetric-sky-shader.md) |
| 修改报告（贴图云） | [`docs/changes/2026-12-06-surface-cloud-texture-mode.md`](../../changes/2026-12-06-surface-cloud-texture-mode.md) |
| 空间状态与容器 | [`../pico-spatial-runtime/01-architecture.md`](../pico-spatial-runtime/01-architecture.md) §4 |
