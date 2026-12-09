# 拔 USB 后的 WiFi 调试链路（2026-12-08 03:30）

## 1. 链路事实

| 项 | 值 |
| --- | --- |
| 设备 | PICO Space Pro，`ro.serialno=PB3110MGLB140225B` |
| 无线端点 | `192.168.31.124:8020`（`adb devices` → `state=device`） |
| 与 USB 同一台 | 是：无线侧 `getprop ro.serialno` = USB 侧序列号 |
| 局域网 IP | `wlan0 = 192.168.31.124/24` |
| 调试通道 | `http://192.168.31.124:8766/cmd?c=…`（真机直连，**不需要** `adb forward`） |

开启方式：`powershell -File tools\device\wifi-debug.ps1 -Action start`（已执行，幂等）。

## 2. 三条取证通道（拔线后仍然可用）

| 通道 | 判据 | 本次结论 |
| --- | --- | --- |
| logcat | `adb -s 192.168.31.124:8020 logcat -s SpaceTraveler` | 通（读到 `PORTHOLE-RESTORE`、`DEBUG-CMD` 等） |
| 设备侧落盘日志 | `/sdcard/Download/SpaceTravelerLogs/app.log`（`-s SpaceTraveler:V -r 4096 -n 8`） | 已在写；**只含应用标签**，约 4 MB/卷，滚得慢 |
| 应用内调试通道 | `GET /cmd?c=status` | HTTP 200，返回 `ok: status` + 档位/船位一行 |
| 空间截图 | `pico-cli capture screenshot --spatial --size 1920x1080 -d 192.168.31.124:8020` | 通，PNG 2 016 526 B 非空 |

> 未过滤的全量 `logcat -f` 在本机**滚得太快**（3 s 内写满 5×8 MB，全是 `StreamingDeviceService` 刷屏），
> 会把应用日志冲掉。**设备侧务必带 `-s SpaceTraveler:V`**。

## 3. 拔线前发生的事（设备状态，与链路无关）

| 时间 | 事实 |
| --- | --- |
| 03:26:49 | 设备进入 sleep（`wm_pause_activity … sleep`），应用退到后台，帧循环停 → 此前的 `/cmd` 排队但 1800 ms 未执行 |
| 03:28 | `KEYCODE_WAKEUP` 唤醒；`screen_off_timeout=1800000`（30 min），减少再次睡死 |
| 03:28:31 | 冷启 `com.spacetraveler/.platform.LaunchActivity`，新 pid |
| 03:30:33 | `DEBUG-CMD: 指令通道已监听 0.0.0.0:8766` |
| 03:30:42 | `PORTHOLE-RESTORE` 恢复 1 扇 |

结论：**应用在后台时调试通道会排队不执行**（帧循环停），这是本轮之前 `/cmd` 三次超时的原因；
戴上头显 / 应用进 Stage 后自动恢复，不是链路故障。

## 4. 只能用 USB 做的一件事（下次插线时补）

`setprop persist.adb.tcp.port 8020` 在非 root 下**被拒**（`Failed to set property`）。
所以：

- 设备**重启后** 8020 不会自动监听，需要**插一次 USB** 再跑 `wifi-debug.ps1 -Action start`；
- 不重启则无线链路一直有效（`adb kill-server` 后需重跑 `-Action start`，因为 adb server 不读已存连接）。

## 5. 收工纪律

拔线 ≠ 收工。真正结束时仍要按 `real-device-debug-stop` 执行
`wifi-debug.ps1 -Action stop`（断 `IP:8020` + 还原 USB 模式）并拉回设备侧日志。
