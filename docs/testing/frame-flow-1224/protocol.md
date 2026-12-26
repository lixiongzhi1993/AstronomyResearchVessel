# 复测方法

本轮沿用 [上一轮](../low-frames-1223/report.md) 的 Debug 运行方式，用独立的 PICO SpaceOS 模拟器，未覆盖日常模拟器和头显。镜像为 x86_64，4 个虚拟核，8 GiB 内存，启用 angle_indirect，ABI 列表 arm64-v8a、x86_64。每次覆盖安装均将设备内 base.apk 的 SHA-256 与本机对照。应用调用 OPEN_STAGE 直达，许可固定，保留一扇真实墙窗。升级前后都使用沉浸式星图。

## 构建和场景

- 离线执行 Gradle 的 `:app:assembleDebug` 和 `:app:testDebugUnitTest`。版本 1.0.2，versionCode 14。815 套共 7,382 项，7,381 通过，SurfaceViewPreviewTest 跳过 1 项，失败与错误均为 0。签名校验 v2 通过。各包 1,866 个 ZIP 条目的名称、CRC 和未压缩大小对照，双开实验包仅有 classes9、11、13、14、16.dex 变化，默认包还包括 classes15.dex，素材一致。
- [原脚本](scenario.txt) 的每行依次是编号、场景名、命令。先执行 00、01、02，飞行统计取 03 开始至 05 结束，06 为火星重启，07 快速切换，08 回读，09 复位。[反向复测](settled.txt) 在 00 多留 10 秒扫描，并将 06 保持延长到 45 秒，以观察全球图切换。它省略 07、08。[静态脚本](views.txt) 分别回读谷神星、火星、地球。
- 每段用设备日志 QAWindow 记 begin 和 end。数字代表等候秒数，restart 表示强停、重新打开、16 秒后起轮询 status 至飞行就绪再等 4 秒。finish 每 5 秒查 route status 直至停止。shot 调用项目 tools/emulator/shot.py 连拍并排除半帧。其余为 Debug 指令。启航前后无截图。
- A、B 为旧版早期轮次，应用帧明细未开。J 旧版前段和构建收尾重叠，08 截图失败，另补 Y。C、K 为第一次试验，V 为其定姿回读。G、W 换回旧版。D、F、L 为双开实验版。P、Q 用延长脚本先测双开版再测旧版。R 为默认版，U 为默认版定姿回读，Z 是谷神星重复验证。A、C、D 的 03、06、07 开系统跟踪，仅用于定位。各轮准备命令与房间就绪结果见 [qa.csv](qa.csv)。J、G 等准备条件有偏差的轮次完整保留。
- 应用帧使用同一会话相邻回调间隔，区间边缘不完整的帧排除。平均频率取 1000 除以平均间隔毫秒数。1% Low 和 0.1% Low 分别取最慢 1% 和 0.1% 间隔均值的倒数，样本数向上取整，少于 100 或 1000 帧时留空。帧体为应用内部逻辑计时，不能直接与本次回调之前的间隔相减求 GPU 时间。CPU 读取进程 stat 增量，单核满载为 100%，PSS 由 dumpsys meminfo 采样，均不覆盖独立渲染服务。跨进程重启的 00、06 不作为稳态帧率。
- 接管计时对齐同一设备的日志。以火星首次“分级计划要求低模球”作为可见请求，首次“球面代理 激活=1”作为激活，alpha=1 为淡入完成。全球图 ready 记录独立解码和上传结束，可能晚于场景切换。“全球图=918292-global.jpg”只记录准备给球面使用的时刻，不等于用户眼前已呈现。未出现的事件留空。适用范围仅限该路径。

## 对应构建

| 版本 | SHA-256 |
| --- | --- |
| 上一轮已验证包 | `38DF8BE801E5C2200A4361B5D1653363DA988D2CD1ACCE6CD3BA8F2B44EC8867` |
| 15 秒预留试验 | `1DE481AE68E7D2C140E1241D32D2ED71384DD78F515F193B0A0A0BC237577725` |
| 45 秒与严格校验，双开实验 | `3F1C67E95B71BA999F02FB5900699216F87CF7D6738682400136600A5D3E5405` |
| 默认构建 | `4DDEB97FB4883E191E3790401A29419BF1C105209E1931A93E89A68F60255635` |

双开实验安装包为加入独立开关前的实测制品。在 [DebugSwitches.kt](../../../app/src/main/java/com/spacetraveler/debug/DebugSwitches.kt) 中分别开启 DEBUG_PREALLOCATE_WINDOW_MESHES 与 DEBUG_ANTICIPATE_PLANET_PROXY 并重编可复核相应路径。默认值都为 false，保留原有媒体回舱复用、全球图预取、正常可见请求的后台采样和新的 MeshModel 打包与分段计时。首次引入开关时 HostBudgetTest 检测到多一行导入。改用完整限定名后无需更改 212 行导入上限。

## 系统跟踪复现

设备版 Perfetto 使用二进制配置。[trace.cfg](trace.cfg) 可用 Python 的 perfetto 0.60.0 与 protobuf 转换。本轮比对过转换字节与实测配置一致。

```python
from pathlib import Path
from google.protobuf import text_format
from perfetto.protos.perfetto.trace.perfetto_trace_pb2 import TraceConfig
cfg = text_format.Parse(Path("trace.cfg").read_text(), TraceConfig())
Path("flow.bin").write_bytes(cfg.SerializeToString())
```

在指定独立测试设备上执行以下命令，每次使用独立文件名。开始后执行对应场景，在 80 秒上限前停止。分析器为 Perfetto trace_processor_shell v60。

```powershell
adb -s $serial push flow.bin /data/local/tmp/flow.bin
adb -s $serial shell "cat /data/local/tmp/flow.bin | perfetto -c - --detach=flowrec -o /data/misc/perfetto-traces/flowD06"
# 执行 D06
adb -s $serial shell "perfetto --attach=flowrec --stop"
adb -s $serial pull /data/misc/perfetto-traces/flowD06 D06.pftrace
trace_processor_shell -q inspect.sql D06.pftrace
trace_processor_shell -q schedule.sql D06.pftrace
```

[inspect.sql](inspect.sql) 汇总各段、主线程状态、运行时等待和跨进程重叠。[schedule.sql](schedule.sql) 取每段最慢的三个 100 ms 以上 endFrame，并将采样、打包和上传与调度状态求交。统计以实际切片区间为限，父子切片和同时发生的多个等待不可求和。细分调用中超过 1 ms 的项进入运行时等待表。原始证据保存在工作区 artifacts/flow-1224/perf 下的分组目录内，含 responses.jsonl、log.txt、PNG 及 pftrace。

[schedule.sql](schedule.sql) 后两组查询对每段最长的 endFrame 和后台采样列出各核占用超过 5% 的线程，并保留指定关键线程与空闲。另列出每次超过 100 ms 的 endFrame 中应用进程 Slow、ST-Proxy、EarthTexture 的四核总容量占比及前三次最慢区间内 Slow 线程的图形切片。调度时间按 sched 真实占核交集求和，图形切片为墙钟区间，两者分别统计。priority 为内核记录的优先级。内核未提供唤醒者或阻塞函数时表中保留 NULL。

在 handoff.csv 中，window_wait_active_ms 和 window_wait_opaque_ms 从“灌窗面 已建成=1”计到激活和淡入完成，负差截为 0。restart_to_window_and_opaque_ms 从重启命令计到灌窗和淡入都完成。若望远镜或全球图在 06 之后才就绪，仍记录同一进程中的首个事件，并用 telescope_during_06 和 texture_ready_during_06 标出是否在 06 内。首次应用日志就绪不能代替实际呈现时间。
