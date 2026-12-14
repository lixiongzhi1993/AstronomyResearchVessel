# BUG-0380：贴地巡航中云团粒子烘焙风暴打满 Java 堆、进程被 OutOfMemoryError 打死

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-12 |
| 最后更新 | 2026-12-12 |
| 状态 | **观察中（由 R3 CDLOD 取代 TILED 消除，设计已覆盖 v3 §3.7）** |
| 复现次数 | 1（2026-12-12 模拟器，航线贴地巡航 APPROACH 阶段） |
| 影响模块 | `surface`（T3 贴地带云团烘焙）/ `tablet/surface`（SurfaceBandAssembly） |
    10| 回归锁 | 无 JVM 锁；判据是贴地巡航中 `T3-SKY: 云团粒子 开始后台烘焙` 的落点格变化频率与 `res status` 的 `Java=` 读数 |
| 相关文档 | `docs/bugs/BUG-0362-t3-stage-cycle-java-heap-oom.md`（同族：Java 堆 192 MB OOM，根因不同）、`docs/design/seamless-landing-v3-continuous-cdlod.md` §3.7（R3 大气壳取代 TILED 眼心穹顶） |

## 1. 现象（关键词优先，写用户原话）

> **开发人员原话**：无（本轮由 Agent 在模拟器验证 R3 预加载时，跑航线跃迁到地球后贴地巡航阶段撞上）

| 关键词 | 说明 |
| --- | --- |
| `OutOfMemoryError` | `crash` 缓冲区里的异常类型 |
    20| `Failed to allocate a 1209616 byte allocation` | 分配 1.2 MB 失败（`ArrayList<Int>(302400)`） |
| `target footprint 201326592, growth limit 201326592` | 上限 192 MB（模拟器 App 默认堆） |
| `CloudBake-粒子` | 抛异常的线程（`MeshBakeSlot` 起的云团粒子烘焙 daemon 线程） |
| `CloudPuffMesh.cloudPuffMeshModel` | 崩溃分配点（`CloudPuffMesh.kt:140` 的 `ArrayList<Int>`） |
| `T3-SKY: 云团粒子 开始后台烘焙 … 落点格=…` | 烘焙风暴的日志指纹，落点格每 1–2 s 变一次 |

**可观察的行为**：

- 航线 `route start LAND|地球|30.5|114.3` 跃迁到站后进入贴地巡航（APPROACH，离地 214 km、
    30|  横速 166.7 km/s），约 10–30 s 后整个 app 消失、回到系统桌面；`pidof com.spacetraveler` 为空。
- `logcat -b crash` 抓到：`FATAL EXCEPTION: CloudBake-粒子` +
  `java.lang.OutOfMemoryError: Failed to allocate a 1209616 byte allocation with 1809824 free bytes
  and 1767KB until OOM, target footprint 201326592, growth limit 201326592`。
- 崩溃前日志里 `T3-SKY: 云团粒子 开始后台烘焙 … 落点格=` 每 1–2 s 出现一次，
  落点格连续变化（`1668029086 → 1716918855 → 1833966088 …`）。

**不成立的行为**：

- **不是** BUG-0362 的"反复 egress/board Stage 切换"触发（本条全程无 Stage 切换，只在巡航）。
- **不是** 被 LMK 杀（对照 BUG-0005：那条是 `Kill self because of LowMemory`，本条进程自己抛 OOM）。
    40|  - **不是** 单次烘焙必崩：冷进程单轮烘焙能完成（对照 R2 云穹顶烘焙 2731 ms 能完成）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，`pico_spaceos_emulator_x86_64`，App 堆上限 192 MB） |
| 前置 | 冷启动进 Stage；`route start LAND|地球|30.5|114.3` 跃迁到地球（TILED 路径，`DebugSwitches.cdlodEnabled=false` 默认） |
| 步骤 | 1. 跃迁到站 → 2. 自动进入贴地巡航 APPROACH（离地 ~214 km、横速 ~166 km/s）→ 3. 观察 `T3-SKY: 云团粒子` 烘焙与 `res status` 的 `Java=` → 4. 约 10–30 s 后 OOM |
    50| 触发概率 | 必现（只要在 TILED 路径下贴地巡航横跨多个 1.8° 锚点格） |

## 3. 根因

**一句话**：云团粒子层的烘焙缓存键含**锚点方向量化格**（`cloudDomeAnchorKey`），贴地巡航时船高速移动，
锚点方向每 1–2 s 跨一格 ⇒ 烘焙键每 1–2 s 变一次 ⇒ `MeshBakeSlot.ensure` 放弃旧烘焙、起新烘焙，
而单次烘焙耗时 2.7 s（模拟器）> 键变化间隔 ⇒ 多个烘焙 daemon 线程并发堆积，
每个都在 `cloudPuffMeshModel` 里分配约 1.2 MB 的 `ArrayList` ⇒ Java 堆（192 MB 上限）打满 ⇒ OOM。

    60|- **根因 A（键粒度，主因）**：`SurfaceBandAssembly.cloudDomeAnchorKey`（`SurfaceBandAssembly.kt:875`）
  把锚点方向量化到 `CLOUD_DOME_ANCHOR_CELLS = 32` 格（约 1.8°/格）。这个粒度是为"飞船慢速移动
  或停靠时不重建 12k 顶点网格"设计的（注释明说"格数再大就会让飞船动一点就重建"），
  但它假设的是**慢速 / 停靠**场景；贴地巡航横速 166 km/s 时，锚点方向扫过地球表面
  每秒跨约 0.5–1 格，键每 1–2 s 变一次。
- **根因 B（烘焙风暴，放大器）**：`MeshBakeSlot.ensure`（`SurfaceBandAssembly.kt:188`）
  在键变化时 `pending = null` 直接放弃在跑的旧线程、立刻起新线程，**不限制 in-flight 数量**。
  键变化间隔（1–2 s）小于单次烘焙耗时（2.7 s），于是"旧的还没烘完、新的又起来"，
  `CloudBake-粒子` 线程堆积，堆上同时存在多份 1.2 MB 的中间 `ArrayList`。
    70|  - **根因 C（环境上限，前提）**：模拟器 App Java 堆上限 192 MB（`target footprint 201326592`）。
  若堆上限更大，堆积再多几份也能撑过去，崩溃会推迟但**不会消失**——A+B 的分配本身是实打实的。

三条**必须同时成立**才崩：C 给上限，A 给"键变太快"，B 给"旧的不收、新的照起"。

**为什么以前没发现**：日常验收走 `land <高> <行星>` 摆位（锚点不动，键不变，只烘一次）；
航线贴地巡航这条"锚点连续快速扫过地表"的路径，此前没有在 TILED 下长时间跑过。

## 4. 修复

**未即时修复（本轮只记录，不改 TILED）**。修复方向由 R3 承担：v3 设计 §3.7 已规定
    80|大气是**天体心**散射壳（以天体为心，不是眼心穹顶），其烘焙键不依赖锚点方向，
天然没有"锚点格变化 → 重建"这一条链；TILED 的眼心穹顶 + 云团粒子层整条被 R3 取代，
根因 A/B 随之消失。在 CDLOD 成为默认路径（R4 真机验证通过）之前，
模拟器验证航线贴地带须显式 `surface cdlod rig on` 避开 TILED 云团烘焙。

若要在 CDLOD 取代前给 TILED 止血（**非本轮范围**），两条轻量改法二选一：

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 限制 `MeshBakeSlot` 的 in-flight 烘焙数为 1：键变化时若旧线程未完成，**丢弃新请求**（用旧的）或**等旧的完成再烘新的** | `SurfaceBandAssembly.MeshBakeSlot.ensure` |
    90| 2 | 贴地巡航（横速超阈值）时跳过云团粒子层重建，直接复用最近一次结果 | `SurfaceBandAssembly.ensureCloudPuffs` 调用侧 |

**不变式**（修复后必须一直成立的那句话）：

> 贴地巡航（横速 > 50 km/s）期间，`T3-SKY: 云团粒子 开始后台烘焙` 的落点格变化**不触发**新的
> 烘焙线程（同 slot 同时最多 1 个 in-flight），`res status` 的 `Java=` 不随巡航时长单调爬升。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
    100| 日志（`logcat -b crash`） | 抓到 `OutOfMemoryError` 全文，堆上限 192 MB，线程 `CloudBake-粒子` | `模拟器已验证` |
| 日志（`logcat -s SpaceTraveler`） | `T3-SKY: 云团粒子 开始后台烘焙` 落点格每 1–2 s 变化，与横速 166 km/s 吻合 | `模拟器已验证` |
| 崩溃栈 | `CloudPuffMesh.cloudPuffMeshModel(CloudPuffMesh.kt:140)` 分配 `ArrayList<Int>` 1.2 MB 失败 | `模拟器已验证` |
| 真机 | 未测 | `未验证` |

**未验证的部分**：

- 需要横跨几个锚点格才必崩 —— 未定量（与堆上其它驻留对象的占用相关）；
- 真机（堆上限更大、烘焙更快）是否也会崩 —— 未验证。

   110|## 6. 复测清单（每次编译后）

```powershell
# 1) 冷启动进 Stage，读基线
.\tools\debug\send-command.ps1 "res status"      # 记 Java=
# 2) TILED 路径下跑贴地巡航（不开 cdlod rig）
.\tools\debug\send-command.ps1 "route start LAND|地球|30.5|114.3"
# 3) 崩溃判据（必须为空）
adb -s emulator-5554 logcat -d -b crash | Select-String "OutOfMemoryError"
```

人工 / 日志判据：

- 巡航期间 `T3-SKY: 云团粒子 开始后台烘焙` 的落点格**不应**每 1–2 s 变化并持续触发新线程；
    120|- `res status` 的 `Java=` 不随巡航时长单调爬升（对照 BUG-0362 的不变式）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **后台烘焙不等于没有成本**：烘焙挪出主线程只是不卡帧，不等于不占内存；
   "键变 → 放弃旧线程 → 起新线程"的槽设计在**键高频变化**时会变成无界并发。
2. **缓存键的量化粒度是按场景设计的**：`cloudDomeAnchorKey` 的 32 格是为慢速/停靠定的，
   贴地巡航是它没覆盖的输入（设计缺口，对应 `design-first-bugfix.mdc` 判定 B）。
3. **贴地巡航是 R4 验收的必经之路**：R4 要验"跃迁到站 → 贴地全程无缝"，若不切 CDLOD，
   TILED 路径会先在这里 OOM —— 这本身是"CDLOD 必须取代 TILED"的又一佐证。

**如果只能留一句**：贴地巡航期间盯 `T3-SKY: 云团粒子 开始后台烘焙` 的落点格是否连续变化，
它在变 = 烘焙风暴在跑 = 下一个 OOM 正在路上。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
    140| 1 | 2026-12-12 | 模拟器 | 航线跃迁到地球后贴地巡航 APPROACH（离地 214 km、横速 166 km/s） | —（首次） | — |

## 9. 未决 / 边界

- 与 BUG-0362 是否**同一根因**未定：那条的 Java 堆爬升发生在 egress/board 切换，
  本条发生在巡航云团烘焙；两者**可能叠加**（Stage 切换驻留 + 云团烘焙风暴一起把堆推到上限）。
  若后续确认 TILED 云团烘焙的中间对象在 Stage 切换后也不释放，两条可合并根因。
- R3 CDLOD 大气壳落地后，本条应在真机复核"贴地巡航 Java 堆稳定"后关闭；
  关闭前 TILED 路径的航线贴地验收统一用 `surface cdlod rig on` 规避。
