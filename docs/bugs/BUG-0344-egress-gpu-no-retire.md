# BUG-0344：出舱进地表 Stage 后 GPU 停止 retire（Adreno 840 / Vulkan）→ 进程被内核杀掉

- 发现：2026-12-10 真机（PICO Space Pro `PB3110MGLB140225B`，Adreno 840，`GLES 3.2 V@0855`），
  用户场景：自动降落到火星 5 m → `egress` 出舱
- 所属模块：`content`（`SurfaceStage` 首帧装配）、`surface/adapter`（地形 / 天空 / 云材质）
- 与 [BUG-0343](BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md) 的关系：**不同现象**（那条是平台编译器
  `SIGABRT`，本条是 GPU 不提交完成信号后被内核杀进程），但**可能同源**（都指向"材质图在本机编译/执行不可靠"），
  目前**未定位到具体 shader**，两条记录互相引用但**不合并**。
- 档位：现象与杀进程机制 `真机已验证`；**根因 `未验证`**（需要逐个图层 A/B 才能指名）。

## 1. 现象

| 关键词 | 形态 |
| --- | --- |
| 一贴地就闪退 / 出舱后十几秒进程没了 / 回到系统桌面 | 用户可见 |
| `GPU_NO_RETIRE` / `STAB_GPU_REASON=GPU_NO_RETIRE` / `ctx_type: vulkan` | 内核 kgsl 事件 |
| `kill_attempted: 1` / `kill_success: 1` / `exit_confirmed: 1` | 内核直接杀进程，**没有** Java 异常 |
| `SURFACE-STAGE: 首批地形在画 块=1/63 …` 之后日志戛然而止 | 死前最后一条应用日志 |

**不成立的行为**：

- 不是 ANR：`am_anr` 事件里没有这一条；
- 不是 JS/Kotlin 崩溃：`logcat` 无 `FATAL EXCEPTION`、无 `AndroidRuntime`；
- 不是运行时被杀：同一次事故里 `com.pico.spatial.runtime` **存活**，只有我们的进程消失。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机，debug APK，无线 adb |
| 前置 | 舱内 → `land 8 3`（火星 8 m）→ `landing start` → 降到 10 m、判定 READY |
| 步骤 | `egress` → 等 `STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed, id=SurfaceStage）` |
| 频率 | **1/1**（本次会话唯一一次尝试；待复现次数累积） |

时间线（2026-12-10）：

```
05:21:59.761 STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed, id=SurfaceStage, 第 1 次）
05:22:01.107 SURFACE-STAGE: 地表世界已装配（交接：天体=火星 … 半径=3389372m 种子=918292 …）
05:22:04.173 SURFACE-STAGE: 已接手调试指令通道
05:22:06.370 SURFACE-STAGE: 飞船装配阶段结束（… curtain=LOADING, terrainReady=false）
05:22:07.540 SURFACE-STAGE: 形象装配阶段结束
05:22:09.637 SURFACE-STAGE: 首批地形在画 块=1/63 眼高=0.80m 遮罩=LOADING
05:22:25.625 am_proc_died: [0,31517,com.spacetraveler,0,2]
05:22:36     dropbox GPU_NO_RETIRE  pid=31517  thread_name=AndroidUI  ctx_type=vulkan
```

## 3. 根因

**已确定的机制**：kgsl（Adreno 840）在 11 s 内没等到 Vulkan 提交的 fence 完成信号，
判定 GPU 挂死，直接 `kill` 掉提交方进程（这是驱动级保护，进程内无法捕获）。

**未定位的部分**：是哪一次提交挂死。候选（按怀疑度排序）：

1. 地形块材质（T3 `TerrainChunkMaterial`，20 端口 + 32 位整数哈希噪声）首次上传；
2. 云穹顶（体积云 shader）；
3. 大气散射穹顶。

本次会话没有做逐层 A/B（`surface world terrain|dome|cloud … off`），所以**根因档位是 `未验证`**。

## 4. 修复

**尚未修复**。当前只有取证与隔离手段：

- 复现时立刻跑 `dumpsys dropbox --print <日期> <时间> GPU_NO_RETIRE`，确认 `STAB_GPU_PROCESS` 是我们；
- 下一次尝试要按 §6 的顺序做图层 A/B，才能指名到具体材质。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| dropbox `GPU_NO_RETIRE` | `pid=31517` / `thread_name: AndroidUI` / `ctx_type: vulkan` / `kill_success: 1` | `真机已验证` |
| logcat | 无 `FATAL`、无 `am_anr`，日志停在"首批地形在画" | `真机已验证` |
| 根因 | 未定位到具体图层 | `未验证` |

## 6. 复测清单（每次编译后 / 每次上真机贴地前）

1. 贴地前先 `perf on` + `perf reset`，出事后至少还有帧数据；
2. 进地表 Stage 后**不要立刻等它自己好**：先 `surface world terrain off`，
   若不再挂死 ⇒ 地形材质是第一嫌疑；否则再 `cloud off` / `dome off` 二分；
3. 每次尝试后 `dumpsys dropbox | tail -n 5` 看有没有新的 `GPU_NO_RETIRE`；
4. 判据：同一路线连续 3 次出舱、进程存活、`GPU_NO_RETIRE` 0 条，才算这条修复有效。

## 7. 复现历史

| # | 日期 | 环境 | 触发 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 05:22 | 真机 | `egress` 进地表 16 s 后 | —（首次建档） | — |

## 8. 踩坑教训

- "进程死了但 logcat 什么都没有"要先看 `dumpsys dropbox`，再看 `logcat -b events`；
  `am_proc_died` 只告诉你"死了"，不告诉你"为什么"。
- 出舱这条链上，我们的日志会在**地形首批在画**之后停 —— 这个位置本身就是线索，不要只看"最后一条日志是地形"。
- 真机上每 11 s 级别的挂死都会杀掉进程，**不能靠"多等一会儿"判断是不是偶发**。

如果只能留一句：**真机 GPU 挂死是内核杀进程，进程里没有栈可看，只能靠 dropbox 的 kgsl 事件和图层 A/B。**
