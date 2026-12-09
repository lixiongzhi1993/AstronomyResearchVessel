---
name: real-device-debug-stop
description: >-
  关闭局域网红外真机调试链路（PICO Space Pro / WiFi ADB，端口 8020）：
  断开 `IP:8020` → 让 adbd 还原 USB 模式 → 收掉测试会话（停在跑的 logcat）→
  把设备落盘日志拉回本地并给出路径。在开发人员说「停止调试」「停」「别测了」「拔了」时使用。
---

# 停止调试

**唯一入口：`powershell -File tools\device\wifi-debug.ps1 -Action stop`**

顺序不可颠倒：**先把还在跑的日志会话收干净 → 再断无线 → 最后还原 USB 模式**。
反过来会让最后几秒的日志既没写进设备文件、也没被拉回本地。

## 一、标准姿势

```powershell
# 1. 先看有没有正在跑的测试会话（有就先收，日志才拉得完整）
powershell -File tools\device\test-session.ps1 -Action status

# 2. 收会话：停双路日志 → 拉设备落盘 → 合并 → 打印摘要 → 强停应用
powershell -File tools\device\test-session.ps1 -Action finish
#    只关日志、让应用继续跑：-KeepAppRunning
#    设备侧日志没起来过：-NoDeviceLog

# 3. 断无线并还原 USB 模式
powershell -File tools\device\wifi-debug.ps1 -Action stop

# 4. 复核：8020 不应再出现
powershell -File tools\device\wifi-debug.ps1 -Action status
```

## 二、判据

| 判据 | 期望 | 怎么读 |
| --- | --- | --- |
| 无线端点消失 | `adb devices -l` 里没有 `IP:8020` | `wifi-debug.ps1 -Action status` |
| adbd 退出 TCP 模式 | 设备侧 `getprop service.adb.tcp.port` = `0` | `adb -s <USB序列号> shell getprop service.adb.tcp.port` |
| USB 侧仍可用 | 出现 `PB3110...  device` | `adb devices -l`（刚还原时会短暂 `unauthorized`，等 3–6 s） |
| 日志已落地 | 给出 `artifacts/device-logs/<会话>/` 路径 | `test-session.ps1 -Action finish` 的输出 |
| 设备临时文件已清 | `/sdcard/Download/SpaceTravelerLogs/live.log*` 不存在 | 设备侧 `ls` |
| 无残留转发 | 宿主 `netstat -ano \| Select-String ":8766"` 无 `LISTENING`（仅指 forward） | `adb forward --list` 为空 |

## 三、必须交代给用户的三件事

停止指令一旦发出，**立刻停**，不再执行任何"就差最后一步"的命令。然后按顺序说清：

1. 做了哪些操作（开过什么、装过什么、停在哪一步）；
2. 日志与截图落在哪个**绝对路径**（人要能自己去找）；
3. 设备上是否留下东西（应用是否还在跑、临时文件是否已清、USB 是否已还原）。

## 四、已知坑

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `stop` 后 USB 变 `unauthorized` | adbd 重启，授权短暂失效 | 等 3–6 s 自行恢复；不恢复在头显点『一律允许』 |
| `stop` 输出「本来就没连（adb: no such device），已跳过」 | 端点早已断开（换网段 / 设备重启 / 手工 `adb disconnect` 过） | **不是故障**：这是幂等分支，退出码仍是 0。见 [BUG-0291](../../../docs/bugs/BUG-0291-wifi-debug-stop-fails-when-offline.md)（2026-12-06 修：旧版这里会 `exit 1` 且不清状态文件） |
| `stop` 提示"USB 侧不在线，跳过 usb 还原" | 只连着无线、线已拔 | **不报错**：下次 `start` 会重设端口；如需彻底关，插回 USB 再跑一次 `stop` |
| `finish` 报"没有进行中的会话" | 本来就没开，或状态文件已清 | 不是故障；直接跑第 3 步 |
| 设备侧日志文件很大 | `-r 8192 -n 4` 滚动上限 | 正常；`finish` 会自动合并成 `device-log-combined.log` |
| `kill <pid>` 变 `kill 0` | 取不到设备侧 logcat 的 pid | 只在 pid > 0 时 kill（`test-session.ps1` 已内建该守卫） |
| `adb kill-server` 之后无线"自己好了" | 系统把调试图标/开关重置 | 以 `status` 的实际输出为准，不凭印象 |

## 五、不要做

- ❌ 用户说停还"顺便把这条命令跑完"
- ❌ 先断无线再收日志（最后一段日志会丢）
- ❌ 只断 `adb disconnect` 而不还原 USB 模式（adbd 仍在监听 TCP 端口）
- ❌ 拉完日志不告诉用户路径
- ❌ 把 `artifacts/` 下的日志 / 截图 / 录像提交进仓库
- ❌ 在设备离线时谎报"已还原 USB"（如实写"跳过，下次 start 重设"）
