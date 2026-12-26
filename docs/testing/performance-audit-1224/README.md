# 性能审查的复算与像素实验

[综合方案](../../perf/2026-12-24-performance-audit.md) · [展开航次对照](compare.html) · [原始版本、设备与航线记录](../nonblocking-1224/report.md)

本目录仅含离线脚本和小型汇总结果。应用运行时不依赖它们。回调率、主线程墙钟时间、调度状态和真实呈现是四种不同的测量。

## 怎么复核

从仓库根目录运行。Python 3.10 以上，仅需标准库。[compare.py](compare.py) 只读仓库内的汇总 CSV，无需外部依赖或原始日志。[replay.py](replay.py) 默认读取本地归档 `artifacts/nonblocking-1224/perf`，其中有各航次 `log.txt`、`<航次>.jsonl`、`reboot.csv` 和 D03、E03、C03 的原始 Perfetto 跟踪。原始归档与二进制工具未复制进文档目录。可用 `--archive` 和 `--processor` 指定归档与 Perfetto trace processor shell 路径，`--flights-only` 只算航次。输出到独立目录时可直接与本目录核对。

```powershell
$a = 'docs/testing/performance-audit-1224'
$out = 'artifacts/performance-audit-1224/verify'
python "$a/replay.py" --output $out --processor artifacts/flow-1224/tp.exe
python "$a/compare.py" "$out/compare.html"
```

| 结果 | 定义与边界 |
| --- | --- |
| [intervals.csv](intervals.csv) | 以航线开始到完成为界，按同 PID 的 `epoch − uptime` 中位数对齐。去重后验证单一会话、逐帧连续、样本量、严格大于 100 ms 的间隔与帧体次数、最慢 1% 的平均间隔倒数均与[原表](../nonblocking-1224/metrics.csv)一致。`long_body_le33` 上界为 100/3 ms，包含在 `long_body_le50` 中。`near100` 为 100±0.5 ms。`all_body_gt_gap` 不限长间隔。`excess_ms_per_min` 为累计超额毫秒按覆盖时长归一到每分钟 |
| [markers.csv](markers.csv) | 航段内同 PID 首个天体远景图集完成日志与目标首次球面代理建网格日志。排除离场地球。`release_to_atlas_s` 为图集完成减计划解除，正数代表计划先结束。`near` 用回调时间戳落在标记 ±0.5 秒内的样本，`before`、`after` 为两侧相邻的等长窗口。帧体记在下一次回调上，边缘存在时间误差。超过 100 ms 的帧体在三个窗口分别为 6、20、2 个，涉及 4、15、2 趟。仅用于定位 |
| [wait.csv](wait.csv) | [wait.sql](wait.sql) 用 SPAN_JOIN 按各线程独立裁剪完整 endFrame。`gt_ms` 为严格下限，0、50、100 三组嵌套，无满足条件的行省略。`n` 是总切片数，`线程_n` 是该线程调度状态完整的切片数。每个线程以对应完整切片总时长为分母。主线程 1,601 个切片全部覆盖，运行时边界缺失的记录未计为 0。R 与 R+ 合并，S 单列，其余状态保留，分位数采用向上取整秩 |
| [work.csv](work.csv) | [work.sql](work.sql) 按主线程切片名称裁剪调度状态，`peak_*` 均取同一条最长切片。`coverage_pct` 为有调度状态的时长占墙钟时长，E03 的 HUD 为 99.922%。不同标签可能父子嵌套，不能相加。C03 峰值纹理创建为 ST/systemCruise 的直接子项。跟踪开始于地球离场，未覆盖目标接近 |
| [sky.csv](sky.csv) | 4 组订单的 JVM 核对，像素按 32 位 ARGB 整数逐个比较。`payload_bytes` 是写入净数据，`final_bytes` 是还原后的最终底图，不是峰值内存或磁盘文件总长度 |

`retained` 合并 N、M、R、S、F，`all` 合并 16 趟。仅描述次数和覆盖时长，不作为设备总体估计。Q、P、J、K 及被撤回的 X、Y、Z 保留在全样本中。D、E、C 是独立跟踪窗，不拼接到航线帧样本里。历史诊断窗和真实头显报告见综合方案。

## 复现无损中间图实验

[SkyRoundTrip.java](SkyRoundTrip.java) 调用工作区已有 Debug 字节码中的真实生成器、重放器与行星像素仓库。下例使用本次本机路径、JDK、Android 35 和 Kotlin 2.0.0。若构建输出位置变化，替换 `$cls`。探针使用当前 Debug 模块的 Kotlin 内部方法名。换构建变体时需核对方法名。编译输出放在独立目录。

```powershell
$a = 'docs/testing/performance-audit-1224'
$out = 'artifacts/performance-audit-1224/verify'
New-Item -ItemType Directory -Force $out | Out-Null
$cls = 'app/build/render-1224/tmp/kotlin-classes/debug'
$stdlib = (Get-ChildItem "$env:GRADLE_USER_HOME/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.0.0" -Recurse -Filter kotlin-stdlib-2.0.0.jar | Select-Object -First 1).FullName
$cp = "$cls;$stdlib;E:/AndroidDev/sdk/platforms/android-35/android.jar"
javac -proc:none -encoding UTF-8 -classpath $cp -d $out "$a/SkyRoundTrip.java"
java -Xmx512m -cp "$out;$cp" SkyRoundTrip
```

实验使用独立临时目录和手动推进的写队列。取生产路径放大前的精确整数副本，覆盖原工作缓冲，确认待备份内存可取且未入表，执行备份后确认热度表驻留位，再清理内存、读盘并新建仓库对象重开目录。要求两次都从磁盘命中，任何即时重生成均触发失败。临时键只在隔离实验有效，生产键必须包括模型、参数与算法版本。

此次没有强杀进程，没有并发修改工作缓冲，也没有上传到设备。测试只验证快照所有权与整数像素可还原性。模拟器排队、实机色彩和低帧仍需独立测试。
