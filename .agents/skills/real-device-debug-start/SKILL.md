---
name: real-device-debug-start
description: >-
  开启局域网红外真机调试链路（PICO Space Pro / WiFi ADB，本机端口 8020）：
  用 USB 起一次 `tcpip` 端口 → 连上 `IP:8020` → 归一同名设备 → 校验日志 / 调试通道 / 空间截图三条取证通道。
  在开发人员明确说「开始真机调试」「上真机」「用真机测一下」时使用。
  只开链路与取证通道，**不自动开始完整功能验收**。
---

# 开始真机调试

**唯一入口：`powershell -File tools\device\wifi-debug.ps1 -Action start`**

它做四件事：确认有一台可用真机 → 读出它在 Wi-Fi 上的 IP → 让设备 adbd 监听 8020 → 连上并校验
`ro.serialno` 与 USB 侧一致。**它不装包、不启动应用、不做任何画面判据。**

## 一、先过授权闸（硬规矩，不许跳）

| 用户原话 | 算不算开始指令 |
| --- | --- |
| 「开始真机调试」「上真机」「跑真机验收」「用真机测一下」 | ✅ 算 |
| 「真机插着」「设备连上了」「app 已打开」 | ❌ 只是环境信息 |
| 上一轮批准过、这一轮没说 | ❌ **每轮都要重新批准** |

拿不准就问一句「要现在开真机吗？」，**不要**用"反正他想让我测"推理出批准。
用户说「停」「别测了」「拔了」→ 立刻按 [`real-device-debug-stop`](../real-device-debug-stop/SKILL.md) 收工。

> 判据见 [`.cursor/rules/real-device-debug-gate.mdc`](../../rules/real-device-debug-gate.mdc)。
> 铁律：**模拟器能给出的结论不要占用真机**；模拟器的数字也不能当真机证据。

## 二、标准姿势

```powershell
# 1. 开链路（默认端口 8020；显式给序列号只在多台真机时用）
powershell -File tools\device\wifi-debug.ps1 -Action start

# 2. 看现状（设备有几条、无线端点、状态文件）
powershell -File tools\device\wifi-debug.ps1 -Action status

# 3. 起一轮测试会话（装包 + 双路日志 + 启动进 Stage）
powershell -File tools\device\test-session.ps1 -Action start -Label "本轮测什么"
```

`test-session.ps1` 会同时开：
宿主侧 `adb logcat`（写到 `artifacts/device-logs/<会话>/host-logcat.log`）
＋ 设备侧 `nohup logcat -f /sdcard/Download/SpaceTravelerLogs/live.log -r 8192 -n 4`
（拔线也继续写，这是"戴着头显测"时唯一的兜底）。

## 三、判据：缺一条就不算"链路通了"

| 判据 | 怎么读 | 通过形态 |
| --- | --- | --- |
| 无线端点在 | `wifi-debug.ps1 -Action status` | 出现 `192.168.x.x:8020  state=device` |
| 同一台物理机 | `adb -s <IP:8020> shell getprop ro.serialno` | 与 USB 侧 `PB3110...` **完全相同** |
| 应用起来了 | `adb -s <IP:8020> logcat -d -s SpaceTraveler` | `OPENING:` / `STAGE-OPEN[...]: 平台接受` |
| 帧循环在跑 | 同上 | `FRAME:` 周期出现 |
| 调试通道在监听 | 同上 | `DEBUG-CMD: 指令通道已监听 0.0.0.0:8766` |
| 空间数据已授权 | 同上 | `ROOM-SCAN: SPATIAL_DATA 已授权` |
| 通道能直连 | `Invoke-WebRequest http://<IP>:8766/cmd?c=status` | HTTP 200（真机**不需要** `adb forward`） |
| 截图通道 | `pico-cli capture screenshot --spatial --size 1920x1080 -o x.png -d <IP:8020>` | 文件非空、`Screenshot saved to` |
| 没有静默处决 | `logcat -d -b events` | `am_anr` / `am_kill … bg anr` / `wm_pause_activity: <我们的 activity>` **三条都为空** |

> 最后一条是真机专属陷阱：真机前台一失焦就变**后台 ANR 静默处决**，弹窗与「等待」都不存在。
> 只查 `am_anr` 为空**不算通过**。

## 四、已知坑（2026-12-06 真机实测）

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `more than one device` | 本机常驻 `emulator-5554` | 每条命令 `-s`；`pico-cli` 加 `-d`。**不带就必然报错** |
| 同一台设备两个 serial | USB 名与 `IP:8020` 同时在线 | 用 `getprop ro.serialno` 归一，别按名字计数 |
| `restarting in TCP mode` 后 USB 变 `unauthorized` | adbd 重启，授权状态短暂失效 | 等 3–6 s 自行恢复；不恢复就在头显点『一律允许』 |
| `failed to authenticate` 后马上又连上 | 上面那条的中间态 | 重跑 `-Action start`（幂等，已连会直接返回） |
| 设备重启后 8020 失效 | `persist.adb.tcp.port` 为空 | **每次重启都要重新 `-Action start`** |
| `adb kill-server` 后无线消失 | adb server 重启不读已存连接 | 重新 `-Action start` |
| `logcat -f` 把命令链卡死 | 设备侧是长跑进程，`adb shell` 会一直等 | 用 `Start-Process` 后台跑，或直接走 `test-session.ps1` |
| `screencap` 失败 / 只有 2D 层 | 抓不到立体合成 | 用 `pico-cli capture screenshot --spatial --size …` |
| `pico-cli` 只支持 0.7.0 | 本机版本 | `--spatial` 与 `--size` 必须成对 |

## 五、验收前必须知道的设备事实

| 事实 | 对本技能的影响 |
| --- | --- |
| 单眼 3840×3552 @ 90 Hz，帧预算 **11.1 ms** | 帧率判据按 90 Hz，不按 60 Hz |
| 8 核**没有小核** | 后台线程会与渲染抢核；主线程绝不阻塞 |
| 眼动游标持续产生输入事件 | 5 s 输入派发看门狗一进 Stage 就武装 |
| 空载 CPU 已 70.5 °C | 帧率必须与温度一起记，否则分不清"跑满"与"降频" |
| Shared Space 下 `PlaneTracking`/`MeshTracking` 是 `PAUSED` | 房间感知只在有 Stage 时可用 |

## 六、不要做

- ❌ 没有开发人员的明确开始指令就开工
- ❌ 用裸 `adb` / 裸 `pico-cli`（会打到模拟器上，结论挂错设备）
- ❌ 把模拟器读数当真机证据，或把 `-Action start` 的成功当成"应用验收通过"
- ❌ 首启那一轮就安排画面验收（冷进程首次可能 6 s 级阻塞 → 后台 ANR）
- ❌ 测完不关：收工必须走 [`real-device-debug-stop`](../real-device-debug-stop/SKILL.md)
- ❌ 把 `logs/`、截图、录像提交进仓库（`artifacts/` 已忽略）
