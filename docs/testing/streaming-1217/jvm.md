# 离线验证 · 2026-12-17

## 构建与单测

使用项目已有的 Spatial 资源包、Android Studio JBR 与本机 Gradle 缓存。原资产未改，避免在采集期间并发重烘大型 bundle。

```powershell
.\gradlew.bat :app:testDebugUnitTest --rerun :app:assembleDebug --continue --max-workers=2 -x :editor-asset:spatial_pack_task -x :ladder-asset:spatial_pack_task --offline --console=plain
```

地形调整版全量 7,164 项，7,163 通过。加上透镜分批注册后的最终全量 7,169 项，7,168 通过，0 失败，0 错误，1 默认跳过。另用相同编译产物以 JUnitCore 启用 `-Dspacetraveler.perf=true` 重跑 SurfaceViewPreviewTest，8/8 通过，最终版光栅 44.34 ms、参考项 5.93 ms、比值 7.5，限值 12。独立运行第一次手工指定类路径时漏了 Java 的 FastNoiseLite，补入 javac 输出后重跑成功。两次测试包含重复项，不相加。构建与测试记录在工作区 `.tmp-opt399/lens-build.log`、`.tmp-opt399/lens-perftest.txt`。

- PendingResourceTest 5 项覆盖同键合并、排队任务作废、建件中清理、已就绪未领取的资源回收、异常完成。
- StagedResourceBatchTest 5 项覆盖六张齐备才发布、同步执行器逐帧领取、取消、创建失败和校验失败。
- FrameBudgetGateTest 包括忙帧只推迟一次、首次放行、后片强制补齐与 reset。
- WarpRedshiftCurtainTest 25 项全部通过。新增的对照遍历 7 档、2 面、3 个相位、440 个顶点，共比对 18,480 个 RGB 值。半径变更不修改已输出几何。
- HostBudgetTest 因 PortholeSpace 拆出准备逻辑而报告限额过时，按实测将 216 个导入、135 个可变字段、235 个函数收紧至 212、134、234，一级包仍为 14。没有放宽任何性能断言。

## 逐纹素分配

[BUG-0011](../../bugs/BUG-0011-surface-view-alloc.md) 在两轮全量中报出相同的岩质 279,905 B/帧，另一次运行未超限。为区分 JIT 标量替换与源代码分配，单独关闭逃逸分析，另开诊断 JVM 关闭 TLAB 并记录 JFR 的 jdk.ObjectAllocationOutsideTLAB。

| 诊断栈 | 每次字节 | 次数 |
|---|---:|---:|
| vertexBandHeightM · Arrays.ArrayItr | 24 | 60,416 |
| heightMeters · AbstractList.ListItr | 32 | 60,416 |
| heightMeters · SubList 迭代器 | 24 | 60,416 |

一个 128×59 画面采样 7,552 次，预热 3 帧再测 5 帧，计数吻合。修前后在 `-XX:-DoEscapeAnalysis` 下分别为 642,428 和 38,268 B/帧，减少约 94%。最终全量常规运行气巨 38,259、岩质 38,268、光球 38,224 B/帧。全都低于原预算 65,536 B。此处没有测 Android GC 暂停时间。

用 [Height.java](Height.java) 在变更前后各自的类路径取 95,040 次 Double，以大端字节序累计 SHA-256。两个结果均为 `9e6c60bf1c2456828f0daa52a402999208f43daf282429f7ebb3a345a3a2f91d`。不代表所有输入遍历完毕。

## 水幕微基准

[CurtainBench.java](CurtainBench.java) 使用 JUMP_GROUP、前后交替、连续相位，完整读取返回的顶点和颜色。基线类按上一轮源码单独编译，在相同 JVM 与其余依赖下切换类路径。每次新进程预热 3,500 次，测 7 组各 1,500 次，列中位数。用 ThreadMXBean 量当前线程分配。测试与模拟器并行，耗时只作趋势，分配量与输出摘要更稳定。

| 顺序 | 微秒/片 | 分配 B/片 | 顶点和颜色滚动哈希 |
|---|---:|---:|---:|
| 原 1 | 80.719 | 19,624 | -7297365820189128168 |
| 新 1 | 56.600 | 7,264 | -7297365820189128168 |
| 新 2 | 46.009 | 7,264 | -7297365820189128168 |
| 原 2 | 78.600 | 19,624 | -7297365820189128168 |

单次分配减少 63%。这项试验不含 SDK 上传、空间合成或滑动相位的主观观感。航行实测见[主报告](report.md)。
