# HUD-5 性能监测与局域网读取协议 v1

## 一次测试

1. 在平板「设置 → 其他设置 → 性能监测」开启。默认关闭，开关保存在本机。开启后设置页显示地址和访问码。
2. 电脑和头显加入同一可信局域网。在仓库根目录运行下方命令，用平板显示的地址替换示例值，按提示输入访问码。第一条看实时状态，第二条保存并复算，第三条只读本地文件。脚本只需要 Python 3 标准库。
3. 剑指上滑可隐藏整组 HUD，采样继续。下滑恢复显示。结束动作后多等一个采样窗口再下载，确认文件已保存在电脑后关闭开关。**关闭会断开连接并删除设备上的两段性能日志**，电脑副本保留。

```powershell
python tools/perf/performance.py --address 192.168.1.20:8767
python tools/perf/performance.py --address 192.168.1.20:8767 --save flight.jsonl
python tools/perf/performance.py --file flight.jsonl
```

自动化可用环境变量 `SPACETRAVELER_PERF_CODE` 传访问码。地址显示 `127.0.0.1` 时，可通过 USB 运行 `adb forward tcp:8767 tcp:8767`，再用 `--address 127.0.0.1:8767`。端口被占用时仍写本地日志。也可在关闭之前用 `adb pull /sdcard/Android/data/com.spacetraveler/files/performance.jsonl`，若已轮换，另取同目录的 `performance.previous.jsonl`。外部卷不可用时改写应用内部目录，通过接口下载。

## HTTP 接口

仅接收回环及私有地址的连接。每次请求带 `Authorization: Bearer <访问码>`，访问码不放进 URL。HTTP 明文传输，只在可信网络使用。关闭后再开启或进程重启会换码。一次处理一个连接，头部上限 4096 字节，空闲读取超时 2.5 秒，单次连接最长 30 秒。

| 请求 | 响应 |
| --- | --- |
| `GET /v1/status` | JSON 最新完整窗口。第一批到达前仅有 version、session、stage 和 frames=0 |
| `GET /v1/log` | UTF-8 JSONL，每行一个窗口。按旧段、新段的顺序读取请求开始时的完整内容，未采满时可为空 |
| 访问码缺失或错误 | 401 |
| 已鉴权但路径未知、方法不支持 | 分别为 404、405 |

接口只读。关闭、清档、游戏控制均不支持。原有 `8766/cmd` 仍由诊断构建控制，Release 不开启。每段日志约 16 MiB，按完整行轮换，保留最近两段。长测请定时保存，留意脚本报告的 `missing_frames`，它包含已轮换掉的早期样本。

## 数据与统计

| 字段 | 口径 |
| --- | --- |
| version、session、stage、time_ms | 版本 1、会话 UUID、cabin 或 surface、采样时间戳（Unix 毫秒）。切换舞台或舞台停止后重新开始会分段，保留旧日志 |
| frames、fps、min_fps、max_fps、avg_fps | 本段累计间隔数、最近约一秒的帧率、各非空窗口的最低和最高帧率、累计间隔数除以累计秒数 |
| tail_frames、low_1、low_01 | 最近最多 4096 个有效间隔。分别取最慢的 ⌈N/100⌉、⌈N/1000⌉ 个，先求平均间隔再取倒数。少于 100、1000 个时对应值为 null |
| worst_ms | 当前窗口内最长回调间隔，毫秒 |
| cpu_app_pct、gpu_pct、ram_pct | 主进程 CPU 时间占可用全部核心的比例、设备 GPU 忙碌率、整机 RAM 已用率。RAM 已用量取 totalMem 减 availMem |
| vram_pct、gpu_shared_ram_pct、app_graphics_mib | 专用显存占用率、KGSL 共享分配量占整机 RAM 的比例、主进程图形内存 MiB。HUD 按可用性依次显示 VRAM、GPU / RAM、GFX APP。数据缺失时 JSON 用 null，HUD 用「—」 |
| samples_ns | 仅日志提供。每项依次为当前帧单调时间、与上一帧的间隔、上一帧逻辑耗时，单位均为纳秒。首帧只建立基线 |

采样来自玩家舞台的 `withFrameNanos` 回调。它反映应用帧节奏，不能据此判定头显最终呈现帧率。电脑脚本按会话复算下载到的全部间隔，同时报告 P95、P99、超过 50/100 ms 的次数和最慢帧对应的上一帧逻辑耗时。超过 4096 帧后，全程 Low 和 HUD 滚动 Low 的统计范围不同。
