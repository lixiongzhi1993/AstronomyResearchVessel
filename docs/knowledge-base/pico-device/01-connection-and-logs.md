# PICO Space Pro 真机：连接、装包与日志

- 建立时间：2026-12-06
- 适用设备：**PICO Space Pro**（B3110，PICO OS 6 / Android 16）
- 定位：真机开发环境事实。模拟器能力仍看 [`../pico-emulator/`](../pico-emulator/)；
  官方运行时设计看 [`../pico-spatial-runtime/`](../pico-spatial-runtime/)。
- 档位：每条都标；**没有真机实测前一律 `未验证`**，不要拿官方文档当已验证。

---

## 1. 开发者模式与 USB 调试

**事实**：PICO Space Pro 走 PICO 通用路径开启开发者模式。

1. 设置 > 通用 > 关于本机；
2. 连续点击「软件版本号」多次，直到左侧出现「开发者」；
3. 开发者 > 打开「USB 调试」；
4. USB 连接电脑，头显弹窗勾「一律允许」并确定。

**证据**：PICO 官方《调试与预览》
<https://developer-cn.picoxr.com/document/unreal/test-and-build/>。

**档位**：`未验证`（官方文档；本机尚未连接真机）。

**影响**：`adb devices -l` 的判据只看真机那一行是否 `device`；`unauthorized` 表示
授权弹窗没确认；只连着模拟器时 `emulator-5554` 不能代替真机。

---

## 2. 无线调试

**事实（2026-12-06 真机实测，本项目默认路径）**：经典 TCP 模式可用，本项目端口 **8020**。

```powershell
adb -s PB3110MGLB140225B tcpip 8020      # → restarting in TCP mode port: 8020
adb connect 192.168.31.124:8020          # → connected to 192.168.31.124:8020
adb -s 192.168.31.124:8020 shell getprop ro.serialno   # → PB3110MGLB140225B（与 USB 侧相同）
```

**证据**：本机 2026-12-06 全流程实测（开 → 关 → 再开）；关的时候 `adb usb` 之后
`getprop service.adb.tcp.port` 回到 `0`。

**档位**：`真机已验证`。

**三条硬事实**：
1. `tcpip` 之后 **USB 仍然可用**，两条连接同时在线是正常的；
2. 二者是**同一台物理机**（`ro.serialno` 相同），按 serial 计数会把一台当两台；
3. **设备重启后端口失效**（`persist.adb.tcp.port` 为空），必须重新 `tcpip` 一次。
   同理 `adb kill-server` 会丢掉所有 TCP 连接（server 启动时不读已存连接）。

**中间态**：`tcpip` / `usb` 会让 adbd 重启，USB 侧短暂变 `unauthorized`，
3–6 s 后自行恢复；期间 `adb connect` 可能回 `failed to authenticate`，重试即可。

**备选（未验证）**：Android 16「无线调试 > 使用配对码」的 TLS 通道，
`adb pair <ip>:<配对端口>` 后 `adb connect <连接端口>`。配对长期有效，
但 Wi-Fi 掉线时系统可能自动关闭该开关（可用 `settings put global adb_wifi_enabled 1` 拉回）。

**影响**：无线调试与 PDC / PICO 互联的串流服务可能互相抢设备；只用 adb 时不必开 PDC。
多设备（模拟器 + 真机 + 无线端点）并存时，所有命令必须显式 `-s` / `-d`。

---

## 3. 装包与启动

**事实**：debug APK 用 `adb install -r -g` 覆盖安装并授予运行时权限；
项目入口是 `com.spacetraveler/.platform.LaunchActivity`。带
`--ez com.spacetraveler.extra.OPEN_STAGE true` 可跳过 2D 首页直接进 Stage
（仅可调试包生效）。

**证据**：项目 `app/src/main/AndroidManifest.xml`、`Main.kt` 的 `EXTRA_OPEN_STAGE`；
模拟器上已按同一命令跑通。

**档位**：命令与入口为 `本机核实`；真机装包 / 启动 `未验证`。

**影响**：真机 ABI 是 arm64，debug APK 必须含 `arm64-v8a`；签名冲突时先
`adb uninstall com.spacetraveler`。

---

## 4. 日志

### 4.1 宿主机 logcat

**事实**：`adb logcat -v threadtime` 可把应用日志持续写到电脑文件；
`pico-cli app logcat -f -o <path>` 也支持持续落盘（`pico-cli 0.7.0`）。

**档位**：命令面 `本机已验证`（`pico-cli` 帮助）；真机日志内容 `未验证`。

**影响**：拔线 / 无线断开即停；需要「拔线后继续写」时用 §4.2。

### 4.2 设备侧滚动 logcat

**事实**：从 adb shell 用 `nohup logcat -f /sdcard/... -r 8192 -n 4` 起后台日志，
adb 会话断开后进程仍存活，滚动文件继续写。

**证据（2026-12-06，模拟器）**：

```text
adb shell "nohup logcat -v threadtime -f /sdcard/st-device-logtest.log -r 1024 -n 2 ..."
# pid 22332，文件 962 560 B
adb kill-server; adb start-server
# pid 22332 仍在，文件继续增长（765 952 B，发生滚动）
```

**档位**：`模拟器已验证`；**真机未验证**。

**影响**：
- 设备侧日志占 `/sdcard/Download/SpaceTravelerLogs/`，用 `adb pull` 拉回。
- `-r 8192 -n 4` 上限约 32 MB；长测要分段。
- 真机首轮必须确认一次「拔线 30 s 后 `kill -0 <pid>` 仍 alive」。

### 4.3 PICO 系统日志

**事实**：PICO 官方排查指南给的头戴端日志路径是 `data/logs`，用
`adb pull data/logs` 拉取；PICO 4 Ultra 与 PICO Space Pro 不需要
`setprop persist.log.tag D`。

**证据**：PICO 官方《PDC 问题排查指南》
<https://developer-cn.picoxr.com/document/pico-unreal-quickstart/pdc-faq/>。

**档位**：`未验证`（官方文档）。

**影响**：应用自己的 logcat 与系统 `data/logs` 是两套；应用问题优先看前者，
系统 / 串流 / 崩溃现场再看后者。

---

## 5. 对本项目的结论

| 结论 | 落点 |
| --- | --- |
| 真机可直接 adb 调试，不需要先做应用内日志文件 | `docs/testing/real-device-debugging.md` |
| 无线调试走经典 TCP **8020**，由 `tools/device/wifi-debug.ps1` 一键开关 | 同上 §1.4 |
| 每轮测试用 `tools/device/test-session.ps1` 把日志落到 `artifacts/device-logs/` | 同上 |
| 设备侧 `nohup logcat` 是拔线兜底；真机首轮要单独确认 | 同上 §6 |
| 不改 155 个文件 / 约 1900 处 `Log.*` 去做应用内落盘 | 同上 §4.3 |

---

## 6. 未核实

- 无线 8020 与 Android 16 TLS 无线调试**哪条更稳**（8020 已连通，长时稳定性未测）；
- 真机上 `nohup` / `logcat -r -n` 的行为是否与模拟器完全一致；
- USB 拔插后 adbd 是否重启、设备侧后台 logcat 是否被系统回收；
- `pico-cli device connect` 对 Android 16 TLS 配对的支持程度（命令存在，真机未测）；
- `pico-cli capture screenshot --spatial` 的图**是否等于头显所见**（官方明确"取决于真机渲染路径"）。
