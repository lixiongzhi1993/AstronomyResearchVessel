# BUG-0362：反复进出地表 Stage 后 Java 堆打满、进程被 OutOfMemoryError 打死

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-11 |
| 最后更新 | 2026-12-11 |
| 状态 | **观察中（根因未定位）** |
| 复现次数 | 1（2026-12-11 模拟器，传送出口验收过程中撞上） |
| 影响模块 | `surface`（T3 贴地带）/ `egress`（Stage 切换） |
| 回归锁 | 无 JVM 锁；判据是 `res status` 的 `Java=` 读数与 `logcat -b crash`（见 §6） |
| 相关文档 | `docs/bugs/BUG-0092-starmap-teardown-never-wired.md`（同族：进出 Stage 内存涨，已修）、`docs/bugs/BUG-0005-lowmemory-crash.md`（LMK 版闪退）、`docs/design/egress.md` |

## 1. 现象（关键词优先，写用户原话）

> **开发人员原话**：无（本轮由 Agent 在模拟器验收「传送出口 + 单确认按钮」时自己撞上）

| 关键词 | 说明 |
| --- | --- |
| `OutOfMemoryError` | `crash` 缓冲区里的异常类型 |
| `Failed to allocate a 24 byte allocation` | 堆已耗尽（不是大对象分配失败） |
| `target footprint 201326592, growth limit 201326592` | 上限 192 MB（模拟器 App 默认堆） |
| `Clamp target GC heap from 215MB to 192MB` | 平台把目标堆从 215 MB 压回 192 MB |
| `ST-Schedule-1` | 抛异常的线程（`com.pico.spatial.core.thread` 的调度池） |
| `SIG: 9` / `notifyJavaCrash` / `StabdCatchException` | 崩溃后平台侧收尾 |
| `UniverseStage` / `destroy container, reason: onTaskRemoved` | 进程死后 Stage 被容器管理回收 |

**可观察的行为**：

- 在同一次模拟器会话里反复「舱内降落 → `egress` 出舱 → `board` 回舱」之后，
  某一轮点「确认」回舱时整个 app 消失、回到系统桌面；`pidof com.spacetraveler` 为空。
- `logcat -b crash` 抓到：`FATAL EXCEPTION: ST-Schedule-1` +
  `java.lang.OutOfMemoryError: Failed to allocate a 24 byte allocation with 504528 free bytes
  and 492KB until OOM, target footprint 201326592, growth limit 201326592`。
- 崩溃前 1 s 的 GC 日志已经是 `0% free, 191MB/192MB`。

**不成立的行为**：

- **不是** GPU / 驱动挂死（对照 `BUG-0344`：那条是 `stabd` 的 `GPU_NO_RETIRE`，本条是 Java 堆）。
- **不是** 被 LMK 杀（对照 `BUG-0005`：那条是 `Kill self because of LowMemory`，本条进程自己抛 OOM）。
- **不是** 传送出口 GLB 的加载失败（同一次会话前后两次 `HATCH: 传送出口 GLB 已挂上` 都成功）。
- **不是** 单次操作的必崩：冷启动后重做一遍「降落 → 出舱 → 走开走回 → 点确认回舱」，进程全程存活（§5）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，`pico_spaceos_emulator_x86_64`，App 堆上限 192 MB） |
| 前置 | 冷启动进 Stage（`am start … --ez com.spacetraveler.extra.OPEN_STAGE true`）；火星 5 m 停靠（`land 5 3` → `landing start` 到 `DOCKED`） |
| 步骤 | 1. `egress` 出舱 → 2. `avatar travel 3 90` 走出光圈 → 3. `avatar travel 3 270` 走回光圈（弹窗出现）→ 4. `spatial tap 0 1.72 -1.16` 点确认回舱 → 5. 重复 1–4 |
| 触发概率 | 未定量。第 1 次那轮在第 4–5 个来回、会话开始约 33 分钟后崩；冷进程单轮必定存活 |

## 3. 根因

**一句话**：Java 堆在反复「T3 地表 ↔ 舱内」切换后单调爬升，爬到 192 MB 上限后在平台调度线程里连 24 B 都分配不出。

已确认的事实（不是推断）：

- 崩溃前 `Java=191MB/192MB`、`0% free`；`Native=182.1MB`、`PSS=561.4MB`（`res status` 同期读数）。
- 舱内 `DOCKED` 时 `Java=68.4MB`；一次 `egress` 后 `Java=120.8MB`；再 `board` 回舱 `Java=126.7MB`；
  第二轮 `egress` 后 `Java=153.2MB`。**同一进程内不回落**（`board` 只回收一小部分）。
- 抛异常的栈只有 `ThreadPoolExecutor.runWorker`，是"分配时堆已满"，不含具体分配点 ⇒
  真正的持有者（哪个对象把堆占着）**未定位**。

候选方向（都还没验证，不许当成结论）：

- 根因 A（最可疑）：T3 贴地带的地形数据（`terrain` 槽位 / 顶点缓冲）在 Java 侧持有，
  `closeStage()` 后仍被某处引用（静态缓存 / 协程 / 池），与 `BUG-0092` 同族但换到了地表；
- 根因 B：每次 Stage 切换都新建一套舱内世界（含 2026-12-11 新增的传送出口 GLB），
  旧实例的 `destroy()` 只摘实体、不还 Java 侧资源；
- 根因 C：模拟器宿主侧堆上限只有 192 MB，正常内容量已接近上限（崩溃前 Native 182 MB），
  属于"空间不够"而不是"泄漏"。

**为什么以前没发现**：`res status` 的 `Java=` 读数平时没人连续盯；只有连续做 4 次以上 Stage
切换才会接近上限，日常单轮验收（出舱一次、回舱一次）看不到。

## 4. 修复

**未修复（本轮只记录，不改）**。下一轮先用"同一进程内连续 3 轮 Stage 切换 + 每轮读 `Java=`"
把根因 A/B/C 分清，再定修法；在此之前**不要**为了让读数下来去改地形或 GLB 的加载路径。

**不变式**（修复后必须一直成立的那句话）：

> 同一进程内连续 3 轮「`egress` → `board`」之后，`res status` 的 `Java=` 与第一轮相比偏差 ≤ 20 MB，
> 且第 4 轮 `spatial tap` 确认回舱后 `pidof com.spacetraveler` 不变。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志（`logcat -b crash`） | 抓到 `OutOfMemoryError` 全文，堆上限 192 MB | `模拟器已验证` |
| 读数（`res status`） | Java 堆随 Stage 切换爬升：68.4 → 120.8 → 126.7 → 153.2 MB | `模拟器已验证` |
| 冷进程重做单轮 | 降落 → 出舱 → 走开走回 → 点确认回舱，进程存活、Stage 切回舱内 | `模拟器已验证` |
| 真机 | 未测 | `未验证` |

**未验证的部分**：

- 根因（谁持有那 100+ MB）—— 未定位；
- 需要几轮才必崩 —— 未定量；
- 真机（堆上限更大，可能根本看不到）—— 未验证。

## 6. 复测清单（每次编译后）

```powershell
# 1) 进 Stage 后先读一次基线
.\tools\debug\send-command.ps1 "res status"     # 记 Java=
# 2) 做一轮「land 5 3 → landing start 到 DOCKED → egress → board」，再读
.\tools\debug\send-command.ps1 "res status"
# 3) 崩溃判据（必须为空）
adb -s emulator-5554 logcat -d -b crash | Select-String "OutOfMemoryError"
```

人工 / 日志判据：

- 连续 3 轮后 `Java=` 不单调爬升（判据见 §4 的不变式）；
- 第 4 轮点确认回舱后 `pidof com.spacetraveler` 仍有值。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`board` 之后堆不会回到基线**：`126.7MB` vs 出发时 `68.4MB`，说明"切 Stage 会全部回收"是错觉。
2. **判据要用数字，不要用"还能不能点"**：崩溃前画面一切正常（`HUD_PROMPT` 正常显示与命中），
   堆已经 `0% free`；只有 `res status` 与 `-b crash` 能提前看到。
3. **模拟器的 192 MB 是硬上限**：宿主内存再大也压不住这条；
   真机（8 GB 级）上的表现不能拿这个读数外推。

**如果只能留一句**：连续做 Stage 切换的验收时，每轮读一次 `res status` 的 `Java=`，
它就是"下一轮会不会崩"的唯一预告。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-11 | 模拟器 | 火星 5 m 停靠，反复 `egress` / `board` 4–5 次后点确认回舱 | —（首次） | — |

## 9. 未决 / 边界

- 与 `BUG-0092`（星图桌 teardown 未接线）是否同族未定：那条修的是星图桌资源，
  本条读数爬升发生在"进 T3 再回来"的路径上，星图桌并不是每轮都重建。
- 若确认是模拟器堆上限问题（根因 C），则本条应降级为"环境限制"，
  在 `docs/knowledge-base/pico-emulator/05-observed-limits.md` 记一条，
  本项目不做修复，只写进"长期验收需中途重启应用"的注意事项。
