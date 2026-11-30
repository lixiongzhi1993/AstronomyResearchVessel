# 缺口补全开发计划（2026-11-22）

- 依据：审查结果 [`review/module-gap-audit-2026-11-22.md`](../review/module-gap-audit-2026-11-22.md)（34 条缺口）
  + 第一性原理规则 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)
- 目的：把 34 条缺口**全部**落到可执行项上，并给出顺序、前置、验收判据与验证档位
- 排序唯一口径：**原则 1 模拟 > 原则 2 画面 > 原则 3 交互**；工作量不参与排序
- 状态：**计划已定，尚未开工**。本文件随每期完成情况更新（见 §8）

> 本文件是**计划**，不是规格。每项落地后的"现在是什么"写进 `docs/design/`，
> 修的是缺陷就按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc) 先查库建档。

---

## 0. 一句话目标

**让"自动飞过去"这件事真的发生**：一条航线从 A 星系出发，靠飞船操作接口逐段飞行
（锁定 → 跃迁 → 逼近下潜 → 系内巡航 → 地表接近四段），在目标天体 5 m 停靠，
再起飞去下一点，**全程没有一帧是位置跳变**，且每一步都能在产品日志里指到。

这是原则 1 的最小可验证闭环。它同时是原则 3 的接口验收器（用户 2026-11-22 指定）。

---

## 1. 约束与前提（先认清，否则计划会走偏）

| 前提 | 现状 | 对计划的影响 |
| --- | --- | --- |
| **真机不可用** | `README.md` 第 2 节：真机验证 ❌ 无设备，一项都没跑 | 所有"真机"判据标 **阻塞**，不许用模拟器数字冒充；涉及性能的项先做**判据可复现**，不做真机承诺 |
| **组合根 14 268 行 / 218 字段** | `review/architecture-audit-2026-11-21.md` | 每项接线都要改它；**每项只允许加一处接线**，新增分支必须落在新文件 |
| **15 组双向依赖** | 同上 | 新增接口只能向下依赖；`autopilot` 不得 import `tablet` |
| **着色器图要走 bundle 回合** | `gpu-dual-path.mdc` | 原则 2 的贴图端口类任务（B4）排在 CPU 可验证项（B3）之后 |
| **知识库副本随仓库** | `shared-knowledge-base.mdc` | 新结论回写 `docs/knowledge-base/`，项目文档只留指针 |

---

## 2. 依赖关系（决定顺序，不是偏好）

```mermaid
graph TD
  A1["P0-A1 飞船操作接口契约"] --> A2["P1-A2 系内真实巡航接进航线"]
  A1 --> A3["P1-A3 停靠输入闸接线"]
  A1 --> C9["P3-C9 预留交互接口"]
  A1 --> A4["P1-A4 地表接近完备"]
  A3 --> A4
  A2 --> M1["M1 航线真实闭环"]
  A4 --> M1
  A5["P1-A5 跃迁完备"] --> M1
  A6["P1-A6 跨带一致性"] --> B2["P2-B2 远带同源配色"]
  A7["P1-A7 全局位置与存档"] --> 返航["返航可锁定"]
  A10["P1-A10 精度与常量归一"] --> A7
  A8["P1-A8 天体运动时间轴"] --> B8["P2-B8 过渡帧复核"]
  A3 --> C1["P3-C1 舷窗持久化/移动"]
  C1 --> C3["P3-C3 航线 UI"]
  A1 --> C3
  B1["P2-B1 T0 图集扩槽"] --> B2
  B3["P2-B3 裙边与接缝"] --> B4["P2-B4 片元贴图端口"]
```

**关键路径**：`A1 → A3 → A4 → A2 → M1`。
`A1` 不在关键路径上的分支（C1 / C9）可以并行，但**不许先于 A1** 做交互接线，
否则又会写出第二个"绕过操作接口"的消费者。

---

## 3. W0 地基：先把"驱动模型"改合法（最高优先）

> 依据：审查 §3.2 的定性——这段不是缺功能，是**驱动模型不合法**。

### P0-A1 飞船操作接口契约

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #5（航段是传送）、#6（停靠锁未接线）的前置 |
| 做法 | 在 `autopilot` 模块根定义**操作意图**契约（姿态增量 / 推力 / 档位请求 / 目标锁定 / 降落请求 / 起飞请求）+ **只读遥测**契约（离地 / 档位 / 相位 / 判定 / 是否停靠）。`RouteRunner` 只发意图、只读遥测，**不再调用任何宿主内部函数** |
| 禁止 | 契约里出现 `setPosition` / `setAltitude` / `teleport` 一类方法；`autopilot` 出现 `PortholeEditorHost` 引用 |
| 验收判据 | ① `rg "installDebugLand" app/src/main/java/com/spacetraveler/autopilot` 为 0；② 契约由**假实现**驱动时，`RouteRunner` 的状态转移全部可测；③ 把宿主里的摆位实现换成"空操作"后，航线**跑不完但过程可见**（走到 `WAITING_SITE` 超时并记原因）——跑不完是**正确结果** |
| 验证档位 | JVM 已验证（纯逻辑）／模拟器未验证 |
| 前置 | 无 |
| 规模 | M（新包内 4–6 个文件 + 组合根 1 处接线） |
| 附带产出 | **ADR-0027「飞船操作接口」**：契约分层、谁可写、跳变禁令 |

### P0-A1b 接线判据脚手架

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | 无（补测试债） |
| 做法 | 给"契约 → 组合根 → `FlightSession`"这条接线写**一个**可失败的用例：用假契约发"降落请求"，断言 `FlightSession` 收到的输入被 `DockedInputGate` 处理后与预期一致 |
| 为什么必须先做 | 审查 §3.2 指出 `advanceRoute` 任何分支都没有测试，接错不会变红。没有这条，A2/A3/A4 的"跑通了"都不可信 |
| 验收判据 | 故意把接线写错（例如把 `docked` 恒传 `false`），用例必须失败 |
| 验证档位 | JVM 已验证 |
| 规模 | S |

**W0 出口（M0）**：契约成立、摆位从航线路径上消失、接线有用例。
**M0 之后，任何"航线已打通"的结论都必须带中间过程证据**（日志/录像/截图），否则记 `未验证`。

---

## 4. W1 原则 1：模拟闭环

> 本批全部是对"模拟效果"的直接欠账，**按规则不得降到原则 2 / 3 之后**。

### P1-A3 停靠输入闸接线（先做，最便宜）

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #6（`DockedInputGate` 零调用、日志谎称"输入全锁"）、#15（`cancelLanding` 无 `DOCKED` 守卫） |
| 做法 | 在 `FlightSession` 的输入装饰链上接 `DockedInputGate.apply`（唯一写者仍在 `flight`）；`cancelLanding` 增加 `DOCKED` 早退；删掉/改写那条不实的日志 |
| 验收判据 | ① 停靠态下 `yaw/pitch/roll` 实测为 0（`surface attitude` 读数不变）；② 停靠态下发档位指令，档位不变；③ `route stop` 不再造成 `surfaceMode=FLIGHT` + 阶段 `DOCKED` 的自相矛盾；④ 日志说的与实际一致（打"输入已锁"必须真锁） |
| 验证档位 | 模拟器已验证（读数）+ JVM（纯函数已有 6 例） |
| 进度 | **完成（2026-11-22）**：`cancelLanding` 增加 `DOCKED` 早退、停靠日志逐条对应 `DockedInputGate` / `ShipOperations`、新增 `shipops status/tier/abort` 验闸入口。模拟器 `shipops status` 允许改档/中止 false、起飞 true；停靠推杆航向不变、起飞后同输入生效。见 [修改报告](../changes/2026-11-22-docked-input-gate-handoff.md) |
| 前置 | A1（否则又会在宿主里散落判断） |
| 规模 | S–M |
| 风险 | 停靠态仍有"物理出口"要保留（贴地强制亚光速等），别把闸写成万能锁 |

### P1-A6 跨带一致性（纯函数先红）

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #10（体固系按 `useEarthSkin` 分叉、无跨带一致性测试）+ §3.1 极区退化三套阈值 |
| 做法 | ① 先写用例：同一 `(天体, 纬度, 经度)` 在 T0/T1/T2/T3 四条路径求出的方向必须点积 ≥ 0.9999；② 把体固系判定从 `useEarthSkin` 解耦（所有天体统一走 `SkyToBodyFrame`）；③ 合并三套极区阈值到一个常量 |
| 验收判据 | 用例在改前**红**、改后**绿**；极点附近（88°–90°）东向不再出现两套答案 |
| 状态 | **已完成**（2026-11-22）：JVM 3 例全绿；模拟器 A/B 已验证「T0 圆面 ↔ T1 球面代理同片」（同一船位 / 经纬度 0°/180°，高通花纹相关 **+0.82**，绕心转 180° 后 **≈0**，工具 `tools/emulator/ab_cross_band.py`），T2 曲壳 `planet 65` 正常接管。见 [BUG-0171](../bugs/BUG-0171-cross-band-body-frame-fork.md) §5 |
| 验证档位 | JVM 已验证；**模拟器已验证**（T0/T1 同片 A/B + T2 出画；T2/T3 的像素级对照受视场尺度限制，由 JVM 点积锁覆盖） |
| 规模 | M |
| 为什么排这里 | 不改产品代码就能把"隐患"变成红灯，属于最低成本的正确性投资 |

### P1-A4 地表接近完备

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #12（`SCAN` 不可达）、#13（`DESCENDING`/`TAKING_OFF` 无超时）、#14（先改阶段再问产品、原因错记） |
| 做法 | ① `requestLanding` 分清"请求进入接近"与"要求已 READY"两件事，`SCAN` 可进入；② `DESCENDING`/`TAKING_OFF` 加超时并产出明确跳过原因；③ 先问产品再改阶段，产品拒绝时**重试一次并记真实原因**，不许记成 `SCAN_TIMEOUT` |
| 验收判据 | ① 从一个**非 READY** 的落点启动接近，日志出现 `SCAN` 且横向搜索后 `READY`；② 在虚空里启动航线，`NEED_PLACE` 超时并以"无落点"结束，不永久挂起；③ 产品拒绝后阶段不前进，原因与真实原因一致 |
| 验证档位 | JVM（状态机）+ 模拟器（读数） |
| 前置 | A1、A3 |
| 规模 | M–L |
| 已知约束 | `SCAN` 在 200 m 时 T3 未接管（门槛 87 m），扫描用的是 T2/T1 表征；不许为此把 T3 门槛硬改 |

### P1-A2 系内真实巡航接进航线

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #5 主体（跨系/系内超巡未接进航线） |
| 做法 | 航线每段 = 锁定目标 → 请求跃迁（跨系时）→ 出站后系内超巡 → 接近走廊限速 → 视界 → 地表接近。全部通过 A1 契约发意图，**由飞控自己决定**档位与速度 |
| 验收判据 | ① 一段跨行星系航线，日志逐段出现"锁定 / 充能 / 巡航 / 下潜 / 逼近 / 视界 / 接近 / 停靠"；② 中途取消（`route stop`）立即交还控制且船保持当前位置运动状态；③ **录像中间帧可看出船在飞**（原则 1 判据）；④ 同一段航线不许出现窗口号瞬变（位置连续性） |
| 验证档位 | 模拟器已验证（读数 + 录像供人工观看，AI 不抽帧） |
| 前置 | A1、A3、A4 |
| 规模 | L |
| 风险 | 系内超巡控制器本身未实现（审查 §3.2"未实现"），这项会变成"写一个控制器 + 接线"，别按"只接线"估工作量 |

### P1-A5 跃迁完备

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #7（窗口到期直接 `ARRIVED`，无 `PASSED_BY`）、#22（预加载无超时、天图失败保留旧底图） |
| 做法 | ① 窗口到期改 `PASSED_BY`（飞越：不停靠、不换天、按飞越结束航段）；② 抵达预加载加超时与降级；③ 天图烘焙失败时清空旧底图，不许把上一星系的天空当新星系 |
| 验收判据 | ① 从超远处锁一个点，抵达时窗口到期 → 状态是 `PASSED_BY` 且未换天；② 人为让预加载不完成，N 秒后以明确原因结束，不无限等；③ 天图失败后窗外是"无星底 + 星空层"，不是旧星系 |
| 验证档位 | 模拟器已验证（状态读数 + A/B 出图） |
| 规模 | M |
| 注意 | `PASSED_BY` 与 ADR-0020 的档位下潜语义要对齐；改状态机要先回读该 ADR |
| 进度 | **完成（2026-11-22，①②③）**。③ `ProceduralSkyFallback`（READY / BAKING / FAILED → 换图 / 保留 / 黑底）+ 组合根两处每帧判据 + 幂等；`sky fail [星系id]` 调试注入让失败分支可在模拟器验（`模拟器已验证`：`sky follow status` 报 `窗外键=-`、逐像素差只落在舷窗矩形内）。设计口径见 [`approach-pacing-and-sky-follow.md` §3.3c](../design/approach-pacing-and-sky-follow.md) |

### P1-A7 全局位置与存档

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #8（银河系不可锁定 → 不能返航）、#9（船位不持久化，重启回太阳系） |
| 做法 | ① ADR-0003 的 `UniversalPosition` 先落**最小可用版**（`ly` 双精度 + `BodyAddress` + 换系出口唯一），不追求完整 `SectorKey`/`nearestGalaxyOf`；② 母星系进跃迁目标表，允许锁定返航；③ 船位 + 当前星系 + 锁定目标写盘（版本号 + 失败回默认） |
| 验收判据 | ① 离开太阳系后能锁定银河系并跃迁回来；② `kill` 应用重启后读回原星系与位置（误差在渲染容差内）；③ 存档损坏 → 回默认并记日志，不崩 |
| 验证档位 | 模拟器已验证（重启读回）+ JVM（序列化往返） |
| 前置 | A10（常量与精度先归一，否则坐标一到 ly 级就漂） |
| 规模 | L |
| 附带产出 | **ADR-0003 修订**：最小版范围与"完整版暂不做"的理由 —— 已写进 [ADR-0003 §6](../architecture/ADR-0003-space-scale-and-coordinates.md) |
| 进度 | **完成（2026-11-22，①②③）**。① `UniversalPosition`（ly / Double）+ `BodyAddress`（三级字符串）+ `WarpAddress` 唯一双向转换；② `HomeReturnTargets` 在母星系外动态生成"返航目标"（`-positionLy` 方向），`WarpTargeting.priorityOf` 给 `HomeGalaxy.ID` 优先级 0；③ `FlightSave` v1 写盘 + `resolveRestoredFlightScene` 恢复（含 `frameForward` 参考轴、锁定目标、损坏回默认；**2026-11-22 晚升 v2 补船体上方向，见 [修改报告](../changes/2026-11-22-flight-save-v2-roll.md)**）。**模拟器已验证**：地表 150 m 处写盘 → `am force-stop` → 重启读回 `系内=(0.543774,0.000017,0.839273)AU / 离地 150 m / 船头一致 / 锁定恢复`；跃迁途中与 `1.395e+08 AU` 伪船位两次都**跳过写盘**并保留上一份有效存档（`adb shell run-as … cat shared_prefs/flight_save.xml` 逐字节核对）。JVM：`FlightSaveCodecTest` / `HomeReturnTargetsTest` / `HomeReturnTargetingTest`，全量 **2990 例 / 0 失败 / 1 skipped**。残留：`UniversalPosition` 目前只在行星系层被写（见 ADR-0003 §6.2） |

### P1-A8 天体运动时间轴

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #11（行星位置由 `systemId.hashCode()` 抖动、卫星固定偏移、开普勒实现只被测试引用） |
| 做法 | 二选一**必须先拍板**：① 接时间轴（自转 + 公转相位由统一星历推进）；② 明确"轨道与相位恒定"并**删掉**未被产品使用的开普勒代码 |
| 为什么不能拖 | 现状是"看起来在动，其实抖动"，属原则 2 掩盖原则 1；且两条路都便宜，只有"都不做"最贵 |
| 验收判据 | 选①：同一时刻两次读数逐位一致，时间推进 N 秒后角位置符合开普勒（JVM 可测）；选②：代码里不再有死开普勒，文档写明恒定并给出理由 |
| 验证档位 | JVM 已验证 |
| 规模 | S–M（选②更小） |
| 进度 | **完成（2026-11-22，选②）**：口径定为「轨道与相位恒定」+ 删除只被测试引用的开普勒求解（`celestial/orbit/OrbitalElements.kt`、`SolarSystemCatalog.kt` 及 `OrbitalMechanicsCatalogTest`，原件仍在 `pre_dev_celestial_lab@e56fa02`）。权威口径与"什么时候必须改回①"写在 [`planetary-orbit-model.md` §5](../design/planetary-orbit-model.md)；新增 JVM 锁"同一系统同一船位两次 `bodiesOf` 逐位一致"。**模拟器已验证**：同一落点间隔 60 s 两次 `target angle` 的夹角 / 方位 / 俯仰 / 距离逐位相同。修改报告：[`2026-11-22-orbital-phase-constant.md`](../changes/2026-11-22-orbital-phase-constant.md) |

### P1-A9 越界档语义

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #23（越界档冲过航点只清目标，被 `overdrive = false` 关闭） |
| 做法 | 先拍板语义（冲过即清目标 / 冲过即停 / 冲过即飞越），再把硬编码 `false` 打开 |
| 验收判据 | 越界档冲过目标后行为与拍板一致，且 HUD/日志能读到"为什么清目标" |
| 验证档位 | 模拟器已验证 |
| 规模 | S |
| 进度 | **完成（2026-11-22，复核收口）**：口径早已由 [BUG-0106](../bugs/BUG-0106-top-tier-arrival-white-flash-target-loss.md) 定 —— 杆位不参与抵达判定，生产路径 `overdrive = false`，`OVERSHOOT` 只留给"显式要求不停"。**模拟器实测（杆位 1.00 全程压在越界档）**：锁 `chart:group/1014` → 团 / 星系两级 `WARP-WAYPOINT` → 10 s 窗口走到 `0.0 s` → `ARRIVAL: … 落点距=0.000AU` → 档位 `SUBLIGHT 速度=0.0km/s 杆位=1.00`，事件计数 `waypoint=2 / arrival=1 / overshoot=0 / passed=0`，锁定仍在目标上。结论：**越界档不冲过、不清目标**，本项无需改代码。遗留的是另一件事（见下），不是本项欠账 |

### P1-A10 精度与常量归一

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | #33（AU / ly 常量四处重复、`AU_PER_LY` 只有 5 位有效数字、`land` 用 ±180 而读数用 0–360）+ §3.1"远距 Float" |
| 做法 | ① 常量收敛到 `math` 一处，`AU_PER_LY` 提到双精度足够位数；② `SystemSkyFromCruise` 的 AU 相减改双精度再算距离/角径；③ 调试 `land` 与读数统一 `[0,360)` |
| 验收判据 | 1 AU 处角径在 Float 相减与 Double 相减下差异消失；`rg` 常量只剩一处定义；`land -140` 与 `land 220` 落同一点 |
| 验证档位 | JVM 已验证 |
| 规模 | S |
| 进度 | **完成（2026-11-22）**：常量收敛到 `math`（`AU_PER_LY` 等），`SystemSkyFromCruise` 的距离/角径改双精度（`asin(R/d)`），`land` 经度统一 `[0,360)`。**模拟器**：`land 150 2 23 -140` 与 `land 150 2 23 220` 落点一致、读数 `[0,360)`；JVM 全绿 |

### P1-A11 真机一轮（阻塞项）

| 字段 | 内容 |
| --- | --- |
| 覆盖缺口 | 全部 P1 的"档位不可升级" |
| 做法 | 设备可用后按 `A2/A4/A5` 的复测清单跑一遍，把"模拟器已验证"改成"真机已验证"或写明差异 |
| 验收判据 | 每条 P1 项都有真机结论；没有就保持 `未验证`，**不许推定** |
| 验证档位 | 阻塞（无设备） |
| 规模 | — |

**W1 出口（M1）**：一条航线全程无跳变完成"跃迁 → 系内巡航 → 5 m 停靠 → 起飞"，
且停靠期间输入真的被锁、跃迁窗口到期会飞越、重启能回到原处。

---

## 5. W2 原则 2：画面表现

> 排在原则 1 之后，但**其中的 B3 是用例可锁的纯 CPU 项**，可与 W1 尾段并行。

| 编号 | 覆盖缺口 | 做什么 | 验收判据 | 档位 |
| --- | --- | --- | --- | --- |
| **P2-B1** | #18 | T0 圆面图集扩槽：气巨条带 / 冰巨 / 荒漠 / 冰质四类；让 `PlanetPreset.ICE` 可达 | 同一距离下四类天体圆面**肉眼可分**；`debug` 出图统计各槽位都有像素；`ICE` 有可达路径的用例 | 模拟器已验证（像素统计 / 路由）；**肉眼可分 `未验证`**（T0 档 1° 只有 ≈45 px，KB C81；判据开发人员 2026-11-23 决定与 **B6 大气/云壳**一起定，见 [修改报告 §5](../changes/2026-11-22-t0-disc-atlas-six-slots.md)） |
| **P2-B2** | #21b、#10 画面侧、#18 延伸 | 远带可区分：星图上"群 / 星系 / 行星系"三类有不同形态标记（不靠文字）；T1 顶点色与 T2 底色同源 | 缩到星图层最远档，三类标记形状不同；同一 `(φ,λ)` 的 T1/T2 色差 < 阈值 | 模拟器已验证（形态）+ JVM 已验证（配色）· **已完成（2026-11-23）**：`starmap status` 三态读数 `星系团 四角括号 8 段` / `星系 六边形环 6 段` / `行星系 三角环 3 段`（锁定 `chart:group/95594/g0/s0` 到达第三态），缩放 0.0101 m = 8 mm × 1.26；`StarMapTierMarksTest` 13 例 + `BandPaletteHomologyTest` 5 例（两带底色通道差 ≤ 1e-4）；全量单测绿。**人眼判据 `未验证`**（2 cm 标记 / 1.16 m 视距）；`PLANETARY_SYSTEM` 缩放层级受取景半径下限所限不可达，三角环靠锁定到达。见 [修改报告](../changes/2026-11-23-starmap-tier-marks-and-band-palette.md) |
| **P2-B3** | #17a | T3 裙边启用 + 接缝用例（纯 CPU 几何） | 跨级接缝处无裂缝（几何断言：相邻块边界顶点重合）；`skirt=true` 在产品路径上真的被传 | JVM 已验证 + 模拟器已验证（`T3贴地 … 裙边=36/36`）；**细缝的人眼判据 `未验证`** |
| **P2-B4** | #17b | T3 片元接 albedo / DEM 端口（GPU + bundle 重建回合） | 87 m 上下底色一致（同一落点 A/B 平均差 < 阈值）；bundle 打包无 `NO_ENTRY` | **`模拟器已验证`（2026-11-23 上午，A/B 逐通道差 0.0/255）**：真正的根因是 ⑥ **贴图行序镜像** —— `ND_image_color3` 的 v = 0 落在位图**末行**，而项目 uv 北在上 ⇒ 纬度被镜像，撒哈拉采到的是南纬 23° 的海盆（`(30,59,117)` = `albedo_4096` 在 lat −23° 的纹素，lat +23° 是 `(236,216,189)`）。修法：`flipRowsForBottomUpSampler` 在 `EarthDemTexture` / `EarthAlbedoTexture` 上传前翻行（Kotlin 侧，**不需要** Editor + `spatialbundle` 回合）+ 撤销 §10.6.2 的取负（`FACE-CHECK` 0.01° 时 `球心·窗心` 从 −0.988 变 +0.988）。验证：`debug 28` 窗内 `(235,214,187)`、`debug 1` = 190（`heightRatio = +0.49` 陆地）、`landing hover 88`（T2，`足迹=5.220m`）vs `86`（T2 未激活 / T3 接管）窗面底色逐通道差 **0.0/255**、全量单测退出码 0；真机 `未验证`。详见 [BUG-0154 §10.9](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md)。**以下为修前的定位过程，保留以便追溯**：`未验证`（2026-11-23 定位到真正的缺陷，A/B 仍未做）：拆开 [BUG-0154](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) 三步之后，**求交与 uv 链都没问题**，卡住的是「DEM 灰度 → 米」这条链——① **摆位**：`surface attitude` 读回与指令恒差 +46°/180°、`turn` 与当前姿态复合（同指令两次不同结果），所以一直没人拿到过命中；改用 `face window body 3`（`debug 16` 眼→球心 = (−0.05,−0.08,−1.00)，落在窗法线上）**第一次命中地面**；② **命中后仍无地表**：撒哈拉（CPU 接触面高 +334.9 m）`debug 20` 线性灰 0.0625、`debug 1` ⇒ `heightRatio = −0.398`、`debug 7` ⇒ `seaLevel01 = 0.503` ⇒ 判成水下、整窗平涂 (21,67,87)；喜马拉雅（CPU +4930.6 m）同样 `heightRatio = −0.32`。直接对拍资产 `height_2048.png`：撒哈拉字节 **149**、喜马拉雅 **215**，而着色器取到的等价字节只有 ~71 / ~97 ⇒ **DEM 采样/解码次数不对**（见 BUG-0154 §10.5.3 表）；③ 第 4 次的「装机 bundle 旧」**已推翻**：`debug 14/15/16/17` 逐个对上源码，0 与 3 同色只是「全部 miss」时同一个 `psSky` 出口。**下一步顺序**：用 `debug 25` + `debug 21` 对着 `height_2048.png` 标定解码次数（8 条灰带一次读完）→ 改一处（image 节点的 sRGB 标志或 `psDemMeters` 的逆变换，并把 `DEM_GRAY_IS_SRGB` 落成常量）→ 判据：`debug 20` 线性值 = `srgb_to_linear(资产字节/255)`（≤1 纹素滤波差）、撒哈拉 `heightRatio > 0.03`、喜马拉雅 `> 0.4`、大西洋 `< −0.2` → 再做 87 m 上下 A/B。**本轮没有改任何着色器 / USDA**，`DEBUG_PLANET_SURFACE_PROBE` 保持 `false`。 |
| **P2-B5 ✅** | #19 | 地貌类型成形器：陨石坑 / 峡谷 / 火山 / 沙丘（纯函数 + 随机种子） | 每种地貌有独立的可测统计量（坑密度 / 高差谱）；同种子可复现 | **`JVM 已验证` + `模拟器已验证（链路）`（2026-11-23）**：`TerrainLandformTest` / `PlanetSurfaceRecipeTest` 全绿、全量单测 0 失败；`[地貌巡测]` 六颗天体（火星坑+峡谷+沙丘、月球坑、鸟神星 / 阋神星 / 谷神星坑+火山、冥王星坑+火山）统计量非零；链条：火星 300 km `曲壳带窗面 覆盖=100.0% 纹素地距=3665.4m` + `地貌闸门(特征 420000m, 足迹 3642m)`，火星 5 m `T3 地形接管 天体=火星` / `T3-DIAG 在画=36/36 上传=97次 失败=0`。**"窗内看得出坑"的判据已改用离线出图**：`LandformPreviewTest` 直接调运行时同一条管线（`SurfaceViewRasterizer` + `TerrainSurfacePainter`）烘 PNG 到 `artifacts/t2/landform-mars-*.png`，同机位只差"叠不叠地貌"⇒ 2500 m 上 48.2% 像素差 ≥2 级（91.2% ≥1 级、0% ≥4 级）、300 km 上 0.9% ≥8 级；机位按窗内起伏自动挑（窗跨 1500 m 内起伏 412.5 m）。**模拟器截图判据仍 `未验证`**（取证摆位下舷窗成像矩形随舱室姿态漂移，`porthole force back` 会改整帧下半部分 ⇒ 不能用来标定）。**同一轮新事实**（已写进设计 §5.2.7）：T2 不位移几何，且 `detailWeightForTexel` 在纹素 > 2.16 m 时归零 ⇒ 2500 m / 300 km 上只剩径向法线，地貌在 T2 只能靠色带（1–3 级），坡向与阴影要到 T3 逐顶点几何。**已知代价**：闸门把有峡谷 / 火山的天体的 CPU 光栅带从 87 m–5 km 扩到整个接近走廊（火星 300 km 实测 `t2Raster=136 ms`、整帧 193 ms）⇒ 新增后续项 **B5b**。见 [修改报告](../changes/2026-11-23-terrain-landforms.md) |
| **P2-B5b ✅** | #19 收尾（**新增**） | 把四类地貌公式搬进 `planetSurface.glsl`（走 Editor + `spatialbundle` 构建回合），搬完删除 [`PlanetSurfaceRecipe.supportsGpuPath`](../../app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipe.kt) 的地貌闸门 | 同一机位 GPU / CPU 两条路径的窗面底色平均差 < 8/255；火星 300 km 帧体回落到 ≈30 ms（`t2Raster` 不再出现） | **`JVM 已验证` + `模拟器已验证`（2026-11-23）**：两份 `.glsl` 各加 17.8 KB 自足 `psLf*` 块（逐字节相同，`PlanetSurfaceLandformParityTest` 镜像锁 + 34 常量 + 3 盐 + 槽位），`.usda` 各加 5 个 `float3` 端口（输出顺延 `Default_48`），`supportsGpuPath` 的地貌闸门整条删除（只剩「五槽装不下这份配方」）。模拟器火星 300 km：`足迹 271 m`、`BAND-FADE … 路径=GPU`、**无 `t2Raster`**，`res` 帧体均 **21.8 ms** / 间隔均 37.3 ms / p95 50 ms（≈ **26.8 fps**；装包后同机位复测 32.2 ms / 19.4 fps，足迹 7776 m、两扇窗都在画；改前 136 / 193 ms）；`debug 29` 探针窗内均值 133.6/255（p5 34 / p95 159）vs `debug 0` 夜面 13.8。**未做**：真机开销与人眼；坑位逐点对拍（GPU 种子字序对调已修，见 [BUG-0177](../bugs/BUG-0177-gpu-landform-seed-word-order.md)）。**判据修订**：原定"GPU / CPU 底色平均差 < 8/255"没有做同机位 A/B —— 两侧高度场（3 段 vs 15 段）本来就不同源，底色差会被基础地形淹没；改用"地貌块逐字镜像 + 常量逐项相等 + `debug 29` 有起伏"三条。见 [修改报告](../changes/2026-11-23-gpu-procedural-landforms.md) |
| **P2-B6 ✅** | §3.3（不在 34 条） | 逐天体大气标高 / 成分 / 云壳高度；按天体插值而非 4 档常量 | 地球与火星的地平线色不同；参数表可追溯来源 | **`JVM 已验证`（配色）+ `模拟器已验证（参数）`（2026-11-23）**：新增 `planet/AtmosphereProfile`（原型 + `H = R·T/(μ·g)` + 按重力缩放 `τ`、按 `H` 缩放云壳，来源逐条注在 KDoc），`AtmosphericSky` 接 `profile` / `eyeAltitudeM` / 雾色；地平线实测地球 `(0.828, 0.949, 0.998)` `R−B=−0.170`、火星 `(0.524, 0.424, 0.294)` `R−B=+0.230`（冷暖差 0.40），60 km 亮度为地面 1/300。模拟器读数：火星 `H=10839 m · τM=0.902 · 云 15037–25062 m`、地球 `H=8433 m · τM=0.040 · 云 2000–13000 m`（`T3-RIG: 大气剖面`）。`AtmosphereProfileTest` 7 例 + `AtmosphericSkyProfileTest` 4 例 + 全量 3088 例 0 失败。**未做**：GPU 两份 GLSL 仍是地球常数（跟着 `P2-B5b` 的 bundle 回合一起改）；沙暴与时间变化；金星 / 气巨"观察高度在云里"的口径（留给 `P2-B9`）。见 [修改报告](../changes/2026-11-23-per-body-atmosphere-profile.md) |
| **P2-B7 ✅** | #28 | 非岩质天体平坦伪高度场 + 接触面语义（气巨**流体层顶 10 bar** / 恒星光球 / 白矮星与中子星星体半径 / 黑洞视界） | 气巨上 5 m 停靠成立（`contactHeightM` 恒 0、落点恒 READY）；黑洞视界的"地面"有明确画面定义。**2026-11-23 修订**：接触面从"云顶 × 1.02"改成流体层顶；**同一层的画面**改成光谱海（液态海面 + 种子选色）+ 云墙 + 贴身云团，见 [changes/2026-11-23](../changes/2026-11-23-gas-giant-liquid-sea-and-clouds.md)。**画面细节不足另立 B9** | **`模拟器已验证`（2026-11-23 下午）**：气巨 / 冰巨（前一轮）+ 恒星 / 中子星 / 白矮星（本轮，`surface 150` → `landing start` → `阶段=DOCKED 离地=5.000m 判定=READY`，天体=G 型黄星）；`FlatPseudoHeightFieldTest` / `CenterBodyLandingTest` 全绿。**黑洞不在范围内**（画面口径未定，`centerProfileOf` 返回 `null`；`landing start` 洁净回「脚下没有解析地形」）。细节 `未验证`（B9） |
| **P2-B8 ✅** | §3.3、原则 2 逐帧渐变 | 换带过渡复核（先读 [BUG-0157](../bugs/BUG-0157-surface-handover-black-frame.md) 现状）：淡出 < 上传时间会留黑帧 | 换带全程无黑帧（连拍逐帧亮度下限 > 阈值）；若已修，补一条回归用例 | **`模拟器已验证`（门顺序）+ `JVM 已验证`（回归锁）**：① 日志复核 2026-11-23 14:29（地球 1200 → 900 km）：`SURFACE-VIEW 已隐藏` → `T2-接管门: 等待（内容已齐 1/1，确认 1/2 帧）` → `接管（就绪 1/1，确认 2 帧）`，**没有** `退回代理` ⇒ 新规则不误触发；② 补上原 §9 未决的**接管可回收**：`T2TakeoverVerdict.RELEASE_TO_PROXY` + `T2TakeoverGate.RELEASE_CONFIRM_FRAMES = 3`，`T2TakeoverGateTest` 14 例（新增退回 / 防抖 / reset 三例）；③ 连拍 13 帧里 11 帧哈希相同 ⇒ 这台模拟器的空间层截图是冻结的（KB C20 / C62），**像素级"无黑帧"仍未验证**，不据此下结论。见 [修改报告](../changes/2026-11-23-t2-takeover-release.md) |
| **P2-B9 ✅** | **#35（新增）** | **气态行星画面细节**（结构已成立，本轮只记账不处理）：① 涟漪在贴地窗面上可辨（45 m 波长 vs 966 px 窗 ⇒ 现为亚像素）；② 贴身云团有轮廓（现在糊成一层亮雾，`p95 − p50 ≈ 10/255`）；③ 云团 / 涟漪尺度随天体半径自适应（11 R⊕ vs 3.9 R⊕）；④ 演化与风暴（风、时间相关密度、雷暴可选） | ① 贴地 5 m 窗面 `p95 − p50` 显著大于当前 10/255（阈值待人眼定，先给 A/B 图）；② 云团边界可分辨（同一帧内亮度梯度分位数判据）；③ 两个半径差 3 倍的天体在**同一眼高**下云团角尺寸一致；④ `seed + 时间` 决定密度，纯函数可测 | **①②③④ 已做（2026-11-30）**：涟漪改为四档物理波长 + 屏幕 LOD（细端 <1.5 px 关、粗端 >150 px 关）、波谷/波峰两档色 + 坡度受光；云团加逐团明暗（团心亮、边缘压暗）并按眼高 2 的幂分级；尺度只由眼高 / 距离决定（因此 11 R⊕ 与 3.9 R⊕ 在同一眼高下读数逐位相同）。离线光栅 144×108：`相邻差` 0.08→**1.06**（木星 5 m）、0.11→**1.00**（100 m）、0.02→**0.89**（20 km）；`p95−p50` 8.4→11.4 / 13.3→8.4 / 2.1→3.9。两份 GLSL 同步镜像，新增 `GasGiantSeaSkinParityTest` 锁 36 个常量（原注释声称有、实际没有）。④ 天气场：`atmosphere/GasGiantWeather`（纬向风 ±30–90 m/s + 行波 640 m + 3–6 个 0.5–1.8 km 涡旋，密度 = `(种子, 东, 北, 时间)` 纯函数），时间经 `SurfaceSample.timeSeconds` 冻进 `SliceJob`；A 方案（负责人选定）把涡旋半径翻倍、强度 0.60–0.90、行波 0.12、风带 0.24、涡旋场 4.5 km。离线 4 s 画面差：11.0（木星 5 m）/ 13.4（100 m）/ 3.7（20 km）/ 10.6 / 15.5 / 1.7；模拟器木星 100 m 同机位 15 s：窗区平均差 **6.0/255**、舱内 **0.0**（CPU 光栅，`NO_ENTRY` 退回）。`GasGiantWeatherTest` 9 例 + 演化探针 6 组，全量 4533 例通过。**GPU 路径仍无时间端口（真机高空走 GPU 时云是静止的）**。**人眼 A/B 与 GPU 档（20 km 以上）`未验证`**；气巨产品地板实测 **100 m**（`land 5 5` 也停在 100 m），所以 ① 的「5 m 窗面」只能离线评。见 [修改报告](../changes/2026-11-30-gas-giant-surface-detail-b9.md) |
| **P2-B10 ✅** | **#36（新增 2026-11-30）** | **气巨「下降过程」没有场景口径**：需求 / 设计只写了"停在 5 m 时看到什么"（§10.3），没写"45 km → 22 km 云底 → 200 m → 5 m 各看到什么"。现在天空是**完全不透明云墙** ⇒ 高度几乎不改变画面。另：出舱在气巨上未定（T3 永不接管 ⇒ 实际出不去舱） | 一条高度→画面表（每一档给可断言的像素判据，例如相邻两档窗区 `mean|d|` 必须 > 3/255）；"从球外进到云里"要么给出连续过渡、要么写清是平台边界硬切；气巨出舱口径一句结论（允许 / 拒绝 + 拒绝文案） | **已做（2026-11-30，用户拍板 `a_cloud_entry_plus_depth` + `stand_on_sea`）**：① 高度→画面四段表落进 `landing-and-terrain.md` §10.3.1（云顶之上 `PROXY` / 云层里白化 / 云层之下越深越暗 / 停靠）；② 三个纯函数 `GasGiantDescent.zoneOf` / `whiteout` / `depthGain`+`blueGain` 接进 `GasGiantSeaSkin` 的海面与天空两支；③ 云顶（1 bar 层，木星 85 km）之上 `dropSurfaceOwnership` ⇒ 退回 `PROXY`（不再有"恒定云墙"）。**模拟器实测**（木星 `land <h> 5`，窗区 = 左侧 5/8 幅）：3 km (130,83,141)/119.4 → 20 km (129,83,148)/119.6 → 45 km (166,142,182)/163.3 → 85 km (203,203,216)/208.3，相邻两档窗区差 **3.01 / 43.72 / 44.97**（判据 > 3/255 全过），3 km vs 45 km **43.93**（基线 2.5）；`land 95000 5` 读到 `SURFACE-EXIT: 撤贴地所有权（气巨云顶之上 眼高=95.0km 云顶=85.0km）`。④ 出舱：`publishGasGiantSeaHandover` 在 `T2 接管 + DOCKED + 眼高 ≤ 50 m` 时写交接单（不满足即置空），地表 Stage 用平坦伪高度场 + 光谱海色板 ⇒ 木星 / 海王星各多轮 `egress`→`board` 均通过。**剩余**：GPU 档未取证（两份 GLSL 里已有同式 `psGasDescent` + `GasGiantSeaSkinParityTest` 锁常量，但装包 `PlanetSurfaceLite` 报 `NO_ENTRY`、窗面退回 CPU 光栅）；GLSL 常数按气巨烘焙 ⇒ 冰巨 18–70 km 带晚 ≈15 km 白化；~~3→20 km 段 3.01/255 刚过判据~~（**同日第二轮已补足**：雾距随眼高 4 500 → 900 m，离线 20→3 km **11.97 / 11.90**，整幅模拟器 A/B **17.14**，见 [`changes/2026-11-30-gas-giant-altitude-haze.md`](../changes/2026-11-30-gas-giant-altitude-haze.md)）；出舱后海面没有下沉 / 水花。详见 [`changes/2026-11-30-gas-giant-descent-and-egress.md`](../changes/2026-11-30-gas-giant-descent-and-egress.md) |
| **P2-B11 ✅** | **#37（新增 2026-11-30）** | **黑洞的"地面画面"从未定过**：`PlanetLanding.centerProfileOf(BLACK_HOLE, …)` 返回 `null` ⇒ `landing start` 洁净回"脚下没有解析地形"；远场那层 `ACCRETION_SHADOW`（发光区 `3 R_s`）既不是可停靠面、也不能拿来当视界地面 | 接触面 = 事件视界 `R_s`；画面一句口径（地面 / 天空 / 锥外各是什么）；停靠 5 m 时窗里应该是**全黑**（不是缺陷）；真机 GPU 档与出舱口径明确写档位 | **已做（2026-11-30，用户拍板 `lensed_sky_black_ground`）**：① 新增 `LandingVisualProfile.HORIZON`（`R_s`）+ `LandingVisualProfiles.horizon`，`centerProfileOf` 对黑洞不再返回 `null`；`ACCRETION_SHADOW` 保留给远场圆面 / 光晕。② 新增 `blackhole/HorizonSky`（纯函数：`escapeConeHalfAngleRad` = `asin[(3√3/2)(R_s/r)√(1−R_s/r)]`、`brightness`、`colorInto`）与 `blackhole/HorizonSurfacePainter`（T2 窗面，地面恒黑、天空恒不透明）。③ 设计落进 `landing-and-terrain.md` **§7.5**（口径表 + 眼高表 + 为什么一片黑是对的 + 硬切理由）。**模拟器实测**（`3 M☉`、`R_s = 8.86 km`、`bh` → `surface 5` → `landing start`）：`阶段=DOCKED 判定=READY 离地=5.000m`；`SURFACE-BAND: 进入曲壳带 天体=BH-Test A 类型=黑洞 半角=81.43°`；`PORTHOLE-SPACE: 中心天体远场层已收起（T2 窗面接管）`；`SURFACE-VIEW: 曲壳带窗面 128x59 覆盖=57.0% 纹素地距=12.6m 窗跨=1610.8m`；窗区像素均值 **143 → 34**（暖白盘 → 黑地面）。**JVM**：`HorizonSkyTest` + `HorizonSurfacePreviewTest`（5 张离线 PNG：5 m 水平全黑 / 5 m 天顶 3.54° / 500 m 34.6° / 2 km 65.5°）+ `SurfaceBandCenterBodyTest`。**未验证**：真机 GPU 档（仍 CPU 光栅）、出舱拒绝文案、光子环人眼宽度。见 [修改报告](../changes/2026-11-30-black-hole-horizon-surface.md) |

---

## 6. W3 原则 3：交互体验

> 全部依赖 A1 的契约（不许直连宿主）。**这是"让能力交给玩家"，不是"让模拟变对"。**

| 编号 | 覆盖缺口 | 做什么 | 验收判据 | 档位 |
| --- | --- | --- | --- | --- |
| **P3-C1 ✅** | #1、#2 | 舷窗持久化（序列化 + 版本 + 失败回默认）+ 移动 / 换墙 / 删除真实窗 | 重启后窗数与位置一致；移动后的窗确实附到新墙（`host` 不为 null） | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：`PortholeSnapshot` v1 单键落盘（未知版本 / 截断 / NaN / 重复 id 整份拒绝回默认），恢复时按当前扫描重建宿主（平面消失或重心出墙 > 0.05 m ⇒ 转悬浮玻璃，不挪墙）；`moveWindow` / `attachWindowTo` / `deleteWindow` + 平板操作卡 + `porthole list\|move\|attach\|delete\|save\|clear`。实测：首次 `1 扇 · 存档=1 扇 · #1 前墙(15702528)` → `move 1 0.1 0.1` 重心 `(-0.234,0.165)→(-0.134,0.265)` 宿主保持 → `attach 1 back` `后墙(15696682)` → `force-stop` 重启后 id / 轮廓 / 重心 / 平面 id 逐项一致、不重复装默认窗 → `delete 1` 后重启回默认窗 → 存档改 `v=99` 打出 `布置存档无效（长度=46），回默认布置`。JVM `PortholeRegistryCodecTest` 17 例 + 新增 10 例，全量 0 失败。**未做**：真机、真正的空间锚点、3D 抓取拖动 |
| **P3-C2 ✅** | #3 | 房间扫描四态（扫描中 / 就绪 / 无墙 / 无权限）+ 重试 + 演示房间兜底 | 断开房间网格时进"无墙"并可重试，不永久"正在扫描" | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：`RoomScanPhase` 四态 + `RoomScanOutcome`（`status` / `scan` 分开）；失败态过渡页给「重新扫描 / 使用演示房间」，文案由纯函数 `scanGateCopy` 给出（`room status` 同源读 `出口=`）；重试走 `roomScanRetryToken` 递增让 `UniverseStage` 重跑；演示房间 6.0×5.2×2.6 m（`demo://fixed-room`）**不读不写**存档。实测：`pm revoke SPATIAL_DATA` → `相位=NO_PERMISSION ... 过渡页=缺少空间数据权限 出口=重新扫描,演示房间`；`pm grant` + `room retry` → `SCANNING` → `READY 墙=11` 且 `#1` 重心/墙从存档恢复；`room demo` → `墙=4 来源=demo://fixed-room`、`porthole save` 回执「跳过」。JVM：`RoomScanStatusTest` 8 / `DemoRoomTest` 8 / `ScanGateCopyTest` 7，全量 3166 例 0 失败。**未验证**：`NO_WALL` 的 live 触发（模拟器房间写死、只能切内置场景，每种都有可承载墙），真机 |
| **P3-C3 ✅** | #4 | 航线 UI（导航页加入 / 开始 / 停止）+ 航线持久化 | 不用调试指令也能建航线并跑通（依赖 M1） | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：新增 `autopilot/RouteDraft`（半成品航线，只描述想飞什么、不启动执行器；追加不去重 / 越界移除原样返回 / 编解码复用 `RoutePlan`）、`RouteRunInfo`（每帧只读快照）、`tablet/navigation/RoutePanelText`（行 + 四形态读数纯函数）、`platform/RoutePlanStore`（`SharedPreferences("route_plan")` 单键 + `commit()`；坏存档整份回空、空草稿连存档一起清）；平板导航页长出「航线」区（加入锁定目标 / 逐行移除 / 清空 / 开始 ⇄ 停止 / 反馈行），**运行中禁止改草稿**；调试通道补 `route draft\|add\|remove\|clear\|start`（无参 `start` = 启动草稿）。模拟器实测：`route add 火星` + `谷神星` → `航点=2` → `force-stop` 冷启动后**仍是 2 个**（存档回读）→ `route start` → `运行=true 阶段=SEEKING 航点=1/2` → 运行中 `add` / `remove` 被同一句拒绝 → `route stop` → `运行=false` → `remove 1` → 剩谷神星 → `clear` + 重启 → `航点=0`；`tablet navigation` 打开导航页无崩溃。JVM：`RouteDraftTest` 7 / `RouteRunInfoTest` 5 / `RoutePanelTextTest` 9 / `DebugCommandRouteParseTest` 14，全量 0 失败。**未验证**：平板航线区的像素 / 人眼判据（空间层截图冻结，`tablet show` vs `hide` 逐像素差 0.00%，KB C20 / C62）、面板按钮真实点击（KB C13）、真机。见 [修改报告](../changes/2026-11-23-route-ui-and-persistence.md) |
| **P3-C4 ✅** | #20 | 星图搜索（命中全部群）/ 书签 / 历史 / 距离与 ETA 读数 | 搜一个群名能定位并锁定；距离读数与星表一致 | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：新增 `starmap/StarMapSearch`（直接查全量 `ChartCatalog` 38 053 群：完整 id / 精确 PGC / PGC 前缀与包含；群 → 中心星系 → 前 8 个行星系展开；写明路径却查不到 = 空表）、`StarMapTargetReadouts`（距离复用 `formatLightYearDistance`；ETA = `WarpTransit` 起跳开销 13.6 s + 距离 ÷ 该档最高速；星体目标不给 ETA）、`StarMapTargetList`（有序 / 去重 / 有上限，`v=1\nids=…` 整份编解码，任一条不合法即整份作废）、`StarMapNavStore`（`SharedPreferences("starmap_nav")`：书签 32 / 最近访问 16，只存 id、不存锁定或航段状态）、`StarMapNavRows`；平板导航页新增「星图搜索」区（自绘 0–9 数字键盘 + `⌫ / 清空`、候选行、`★/☆`、最近访问、反馈行），锁定走既有 `lockNavigationTarget`；调试通道补 `starmap search\|lock\|bookmark\|nav\|history clear`。模拟器实测：`starmap search 1014` 命中 10 条（群 / 星系 / s0–s7），距离 `5.2 百万 ly` = 星表 `Dist=1.6 Mpc` × 3.2616e6、ETA `约 21 s`；`starmap lock chart:group/1014` 锁定并进最近访问；`starmap bookmark 1014` 后 `force-stop` 冷启，`starmap nav` 仍 `书签 1/32 · 最近访问 1/16`。JVM：新增 38 例（`StarMapSearchTest` 14 / `StarMapTargetListTest` 12 / `StarMapTargetReadoutsTest` 7 / `StarMapNavRowsTest` 5），其中一例用真实星表证明**抽样表之外的群也能搜到**；全量 **3256 例 / 0 失败**。**未验证**：平板星图区像素 / 人眼判据（KB C20 / C62）、面板按钮真实点击（KB C13）、名称搜索（星表只有 PGC）、真机。见 [修改报告](../changes/2026-11-23-starmap-search-bookmarks-eta.md) |
| **P3-C5** | #16、#24 | 航线进度 / 跳过原因上 HUD；`AUXILIARY` 接真实内容或删掉；导航球支持多目标不重叠 | 跳过时 HUD 有原因文本；两目标接近时标记不重叠 | **#16 + AUX 已完成（2026-11-23）**：`hud/HudRouteReadout`（9 字段 + 4 个格式化函数，`hudRouteReadoutOf` 唯一入口）挂进 `HudPanelExtras.route`；`FLIGHT` 多一行 `航线=1/2 站（阶段=SEEKING）`、`AUXILIARY` 的占位行换成 `跳过=1 站（金星:接近已取消）` + 提前结束时的 `结束` 行（AUX 转告警色）。模拟器实测三态：冷启动 `航线=未运行（草稿 1 站 · 导航页可开始）` → `route start` 后 `航线=1/1 站（阶段=SEEKING）` / `跳过=无（航点都走到了）` → `landing stop` 取消接近后 `航线=已结束（全部 1 站都被跳过）` / `跳过=1 站（金星:接近已取消）`。JVM：`HudRouteReadoutTest` 10 例 + 全量 **3219 例 / 0 失败 / 1 skipped**。见 [修改报告](../changes/2026-11-23-hud-route-progress.md)。**#24（导航球多目标不重叠）未做**：数据模型里只有 1 个锁定目标，`targetMarkers` 恒 1 条 ⇒ "两目标接近"在现网不可达；要接多目标须先拍板产品形态（见 `docs/design/nav-sphere.md` §12.8 #1）。**2026-11-23 负责人决定：先不接多目标，#24 记为待定**，`P3-C5` 视为按此口径收口 |
| **P3-C6** | #25 | 手柄摇杆 / ABXY / 震动 / 左手柄 | 每个轴与按钮都有实测映射读数 | 模拟器可测（平台限制见 KB），真机阻塞 |
| **P3-C7 ✅** | #26 | 设置补齐：画质预设 / 平板字号 / 天体视界圈 / 操作说明（音量 / 语言 / 舒适暗角见右） | 每项改完立刻生效并可持久化 | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：新增 `settings/TabletTextScaleSettings`（三档 0.90 / 1.00 / 1.15，`shift` 夹两端不绕回，键 `tablet.text_scale`；`TabletPanelDensity(fontScale)` 只缩 sp 不动 dp，`TabletMetrics` 137 处引用零改动）、`settings/GraphicsPreset`（**推导**而非独立状态：`targetOf` 写「星空贴图 + 注视分区」两项，`presetOf` 反推当前档 / `null`＝自定义；模拟器「精细」落 4K，8K 仅真机，KB C30）、`settings/WorldHorizonRingSettings`（默认显示，键 `horizon.ring_visible`；**只关画线**，`speedCapKmPerSecond` / `forcesSublevelAt` 一行未改）；设置页新增「画质预设」「显示与文字」两组与「操作说明」入口，新增 `tablet/help/HelpAppScreen` + `TabletRoute.HelpApp`（返回回设置页）；调试通道补 `textscale` / `preset` / `ring horizon on\|off` / `tablet help`。模拟器实测：`textscale` 默认 `标准（1.00 倍）` → `large` → 冷启仍 `大`；`preset` 初始 `自定义 · 2K · 注视分区=关` → `flow` 流畅 → `standard` 标准（4K）→ `fine` 精细（4K + 注视分区关）→ 冷启仍精细；`ring horizon off` ⇒ `视界线 显示=关`、`on` 回开；`tablet help` ⇒ `TABLET-UI: 打开 操作说明 route=HelpApp`、`tablet back` ⇒ `返回 设置`，无 `FATAL`。JVM：`TabletTextScaleTest` 6 / `GraphicsPresetTest` 6 / `DebugCommandSettingsParseTest` 7 / `TabletShellStateTest` +3，全量 **3280 例 / 0 失败 / 1 skipped**。**未验证**：平板与说明页的像素 / 人眼判据（KB C20 / C62）、面板按钮真实点击（KB C13）、真机。**不做**：音量（项目零音频 = 死控件）、语言（属 `P3-C8` 文案抽取）、舒适暗角（平台无后期管线、画面判据不可得）。见 [修改报告](../changes/2026-11-23-settings-completion.md) |
| **P3-C8 ✅** | #27 | 文案抽到 `strings.xml`、可本地化 | 玩家可见的平板界面文案清零（`rg` 判据）；切语言界面变化 | **`模拟器已验证` + `JVM 已验证`（2026-11-23，2026-11-24 尾项收口）**：新增 `settings/AppLanguageSettings`（`AppLanguage` ZH / EN，键 `app.language`；`localizedContext()` 用 `createConfigurationContext` 造改了 locale 的 Context，不依赖 AppCompat）、`tablet/ui/UiStrings.kt`（`tabletString(...)` 读 `LocalContext`）、`tablet/settings/SettingsLabels.kt` + `tablet/flight/FlightLabels.kt`（枚举 → 资源 id，**日志仍用中文名**）；`values/strings.xml` 扩到 ~200 条、新增 `values-en/strings.xml` 同量译文；设置页新增「语言」组；`TabletShell` 用 `CompositionLocalProvider(LocalContext provides localizedContext)` 包住整个平板；调试通道补 `locale zh\|en\|status`。模拟器实测：`locale en` ⇒ `TABLET-UI: 界面语言=English 设置页标题=Settings 飞行页标题=Flight deck`；`locale zh` 立刻变回；`force-stop` 冷启仍读回 `English`；英文下 `tablet settings` / `tablet help` 路由正常，无 `FATAL`。JVM：`AppLanguageTest` 5 / `DebugCommandSettingsParseTest` +2，全量 0 失败。**未完成（由 `P3-C8b` 接手）**：领域层拼好的读数（`FlightTelemetry` / `LandingReadout` / `routeReadoutText` / 星图状态行）与 HUD 面板仍为中文 —— 领域读数已于同日 23:4x 完成（见 `P3-C8b`），HUD 余 `P3-C8c`。**2026-11-24 全部收口**：`P3-C8c`（HUD 四面板）、`P3-C8d`（专名显示层）、`P3-C8e`（星图桌边面板 + 标签回填）均已完成，#27 无剩余项。**未验证**：英文界面像素 / 换行（KB C20）。见 [修改报告](../changes/2026-11-23-ui-localization.md) |
| **P3-C8b ✅** | #27 尾项 | 领域读数与 HUD 本地化 | 把中文断言改成结构化断言；英文界面无中文残留 | **`模拟器已验证` + `JVM 已验证`（2026-11-23 领域读数；2026-11-24 尾项收口）**：新增纯 Kotlin 包 `readout`（`ReadoutTexts` 中英相邻写、`TargetDistance` 四形态、`LandingReadouts`、`WarpStatusTexts`）+ `tablet/ui/LocalReadoutTexts`；`FlightTelemetry` / `LandingReadout` / `RouteRunInfo` / `StarMapTargetReading` / `StarMapNavRow` / `NavigationBodyRow` 改存 `TargetDistance` / `WarpStatus` / `RouteRowState` / 数值（不再存拼好的中文）；`WarpTransit.statusText()` 固定中文给日志，界面走 `warpStatusLine(texts)`；星图查询状态行 5 条资源键。模拟器实测：`locale en` ⇒ `NAV-UI: 读数语言=ENGLISH 锁定=Locked 星系群 PGC 1014 · cluster 本系首行=star Observed 0.72 AU 航线=Idle · draft 1 waypoint(s) (nothing starts until you tap Start route)`；`locale zh` 立刻变回。JVM：中文逐字不变 + 英文无汉字两类断言，全量 **3313 例 / 0 失败 / 1 skipped**；`ReadoutTextsTest` 12 / `FlightReadoutsTest` 8 / `NavigationListTest` 13 / `RoutePanelTextTest` 10 / `StarMapTargetReadoutsTest` 9。**未完成（记 `P3-C8c`）**：舱内 HUD 四面板仍为中文 —— 该项已于 2026-11-23 完成；其后专名与星图桌边面板分别由 `P3-C8d` / `P3-C8e` 收口。**未验证**：英文文案像素 / 换行（KB C20 / C62）、真机。见 [修改报告](../changes/2026-11-23-readout-localization.md) |
| **P3-C8c ✅** | #27 尾项 | 舱内 HUD 四面板本地化 | HUD 自己拼的文案零中文残留（专名当时按数据口径不译，随后由 `P3-C8d` 补显示层映射），且标签在行宽预算内 | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：`updateHud` 把 `readoutTextsOf(language)` 喂进 `hudPlanetRowsCached` / `HudSnapshot.of` / `hudDeckContents`（缓存键补 `hudCachedReadoutLanguage`，切语言当帧失效）；四面板标题与行标签取 3–4 字符缩写（标题 `NAV` / `FLY` / `SKY` / `AUX`，行 `LOCK` / `TIER` / `BODY` / `INTF` / `SYS` / `ROUTE` / `SKIP` / `END` / `DOCK`），中文态保持 `导航 · NAV` 双语对照；HUD 自己拼的三段读数改由 `ReadoutTexts` 出 —— `hudContactAltitude`（三档单位，英文 `Alt 100 m`）、锁定轨道走 `targetDistance`（`Orbit 0.39 AU`）、本系次读数的中心天体类型走 `hudSystemCenterLabel`（`G-type yellow star`）；英文航线次读数改走 `plural()`，修掉 `Draft 1 waypoints`。模拟器实测：`locale en` ⇒ `NAV \| LOCK=星系群 PGC 1014（5.2 Mly · Off 120° (out of view, turn to face)）\| planet=水星（Orbit 0.39 AU）`、`FLY \| ROUTE=Idle（Draft 1 waypoint · start from the nav page）`、`SKY \| BODY=金星（Half-angle 90.0° · Alt 100 m）`、`AUX \| SYS=8 planets + 5 dwarf + 1 moon（G-type yellow star）`；`nav lock 1` 后本系行 `Orbit 0.39 AU`；`locale zh` 中文逐字不变。JVM：`ReadoutTextsTest` +3（离面三档两语言 / 恒星与中心天体类型全枚举 / 航线次读数单复数），全量 **3318 例 / 0 失败 / 1 skipped**。**口径决定**：星表 / 天体**专名是数据**（`星系群 PGC 1014` / `水星` / `(虚拟)未知…`），不随界面语言变 —— `StarMapNavRows` 与 `SolarSystem` 原有注释已这么写，且 `StarMapSearch` 接受中文前缀作为输入。**未验证**：英文行在 640×288 上的像素 / 换行（KB C20 / C62）、真机。**遗留**：`HudPanelRasterizer.render(...)` 已无调用方（旧 640×576 单面板），其中 `方位` / `本系行星` / `已锁定` 三处中文不可达，建议连常量一起删。见 [修改报告](../changes/2026-11-23-hud-deck-localization.md) |
| **P3-C8d ✅** | #27 尾项 | 专名显示层双语 | 英文界面下天体名 / 星表名 / 虚拟名不再残留中文，且 id、存档、搜索输入不变 | **`模拟器已验证` + `JVM 已验证`（2026-11-23）**：`ReadoutTexts.displayName(raw)` = 真实天体表（太阳系 14 名：`水星`→`Mercury`…`月球`→`The Moon`）+ 命名前缀词表（`(虚拟)`→`(virtual) `、`未知`→`unknown `、类型词按长词在前替换，`星系群`→`cluster`）；中文界面早返回、逐字不变；未收录名（`LHS 283` / `M31`）原样返回。接线上：`navigationLocked` / `navigationDocked` / `warpHeadline` / `headingCandidate` / `warpStatus` / `skipRecord` 内部过映射；`NavigationBodyRow` / `HudPlanetRow` / `RouteDraftRow` / `StarMapNavRow` 的行构建多一个 `texts` 参数（默认中文）；`HudSnapshot.of` 的目标 / 贴近天体两格；准星读数先 `shortDisplayNameOf` 再 `displayName`；星图快照缓存键补 `language`；导航页标题改走 `hudSystemCenterLabel`。模拟器实测：`locale en` + `nav lock 2` + `hud status` ⇒ `LOCK=Venus` / `●planet=Venus` / `planet=Mercury` / `planet=Earth` / `BODY=Venus`；`locale zh` 逐字回到 `金星` / `水星` / `地球`；`tablet nav` ⇒ `NAV-UI … 锁定=Locked Venus · planet 本系首行=star The Sun Observed 0.72 AU`，切中文 ⇒ `已锁定 金星 · 行星 本系首行=恒星 太阳 观测 0.72 AU`。JVM：`ReadoutTextsTest` +3、`NavigationListTest` +2，全量 **3323 例 / 0 失败 / 1 skipped**。**未验证**：`cluster PGC …` 的实机行（星图搜索区无对应调试输入）、英文行宽 / 换行、真机。见 [修改报告](../changes/2026-11-23-proper-name-localization.md) |
| **P3-C8e ✅** | #27 尾项 | 星图桌边面板双语 + 列表标签回填搜索 | 面板文案与状态行零中文残留（英文态）；列表标签可原样粘回搜索框并解析到同一条 | **`模拟器已验证` + `JVM 已验证`（2026-11-24）**：面板六处文案进 `ReadoutTexts`（`starMapPanelTitle` / `starMapLockState` / `starMapLockAction` / `starMapLocate` / `starMapReset` / `starMapPadIdle` / `starMapPadBlocked` / `starMapOrbitHint`）；`StarMapControls.notice` 与 `StarMapSandboxHost.status` 由中文串改成结构化 `StarMapMessage`（25 变体，新增 `readout/StarMapMessage.kt`），句子只在 `ReadoutTexts.starMapMessage`，**日志与调试回执固定中文**；语言通道改为 `StarMapSandboxHost.panelTexts`（state，由 `PortholeEditorHost.registerPanel` 写）—— 实测「切语言后重新登记面板不会重跑登记 lambda」，`CompositionLocal` 注入无效；`StarMapSearch.parse` 接受 `· 星系` / `· galaxy` / `· 行星系 #<n>` / `· planetary system #<n>`（`·` 单独剥、序号仍限前 8 个），写明层级时 `search` 只回那一条，裸 PGC / 群标签仍展开成员。模拟器实测：`locale en` → `locale zh` 两次 `STARMAP: 控制面板文案 -> ENGLISH / CHINESE`；`starmap search cluster PGC 1014 · planetary system #4` ⇒ `命中 1 条` `chart:group/1014/g0/s4`；`starmap search 星系群 PGC 1014 · 星系` ⇒ `命中 1 条` `chart:group/1014/g0`。JVM：全量 **3329 例 / 0 失败 / 1 skipped**（`ReadoutTextsTest` +4、`StarMapSearchTest` +2；`StarMapSandboxTest` 4 条断言改读中文渲染）。**未验证**：面板英文排版 / 折行（面板在当前相机视野外；`starmap place` 只搬沙盘本体不搬桌沿面板，模拟器无视角 API，隐藏全部图层后 en/zh 逐像素差 `0.000` = 面板不在画面里）。**不做**：触摸端字母键盘（星图搜索区是数字键盘，标签回填只服务调试通道 / 将来的文本输入）。见 [修改报告](../changes/2026-11-24-starmap-panel-localization.md) |
| **P3-C9 ✅** | 新增需求（虚拟操纵杆 / 全息台） | **只做接口**：新增"意图生产者"并注册；不实现 UI | 用一个"假虚拟摇杆"生产者驱动飞船，领域层零改动；删掉该生产者后其余模块仍编译 | **JVM 已验证（2026-11-23）**：`autopilot/ShipIntentProducers.kt`（`ShipIntentProducer` / `ShipManeuverProducer` / `ShipManeuverIntent` / `ShipManeuverMixer`）；`ShipManeuverMixerTest` 11 例（假摇杆下发 / 越界夹紧 / 优先级与后注册者 / 松手与注销补一帧回中 / 停靠被拒不锁存 / 每帧只 poll 一次 / 重复 id 抛错），全量 328 类 3116 例 0 失败。**产品生产者 0 个（有意）**：玩家轮盘尚未注册，此时接自动驾驶转向会在到站"松手回中"跟玩家的手抢杆；接线分三步（玩家输入 → 自动驾驶 → 组合根三行 + 删三行直接写轴），见 [修改报告](../changes/2026-11-23-ship-intent-producers.md) §2.3 |

---

## 7. W4 结构与打磨

| 编号 | 覆盖缺口 | 做什么 | 验收判据 |
| --- | --- | --- | --- |
| **P4-D1 ✅** | #30 | 编辑撤销 / 重做；融合后重心出墙时给出合法 `host`（不许 `null` 悬空） | 连续 20 次编辑可逐步撤销；融合不进墙时拒绝并提示 —— **已完成（2026-11-24）**：`PortholeEditHistory` 快照栈（容量 50）+ 12 个写方法入栈 + 平板「保存与融合」页 `UndoRedoRow` + `porthole undo`/`redo`；模拟器 20 次 ±0.01 m 移动 → 20 次 undo 回 `(-0.184,0.165)` → 第 21 次回最初 `(-0.234,0.165)` → 21 次 redo 逐步复原（`模拟器已验证`）；融合重心出墙改 `MergeRefusal.CENTROID_OUT_OF_WALL` 拒绝，提示「融合后重心会出墙：先把这扇窗往墙内挪一点，再融合」（`JVM 已验证`，模拟器 UI 路径 `未验证`：无 `porthole merge` 指令）。`moveWindow` 出墙仍脱离墙面，留给 `P4-D2`。见 [修改报告](../changes/2026-11-24-porthole-undo-redo.md) |
| **P4-D2 ✅** | #31 | 尺寸上限与叠加夹取（右移 0.18 m 造成出墙时要夹回）/ 数量上限 | 叠到上限时不越界、不无限叠加 —— **已完成（2026-11-24）**：尺寸区间（外接半径 0.10–0.60 m）从平板滑块常量下沉到 `window/model/PortholeShapeLimits.kt`（`clampedToSizeRange` 三处入口统一夹取，凸包豁免）；`MAX_SHAPES_PER_WINDOW = 6`（并集实测 6 个 96 段圆 9.94 ms / 8 个 14.04 ms / 12 个 25.70 ms，按 16 ms 预算留余量）；叠加落点改由 `StackPlacement.stackedShapeCenterM` 算，夹到「整块图元在墙内」（四边留 5 cm），放不下返回 `null` 并提示；`addShape` 改返回 `AddShapeResult`，调试通道 `porthole stack <n>`。模拟器 `stack 8` ⇒ 6 块 + 上限回执 + 叠满后再 stack 不吃撤销步（`模拟器已验证`）；JVM 3359 例全通过。`moveWindow` 出墙**维持 D10 的脱离墙面**（决策记录见报告 §5）。见 [修改报告](../changes/2026-11-24-porthole-size-and-stack-limits.md) |
| **P4-D3 ✅** | #32 | 承载面判定：桌 / 床明确不承载；斜墙 45° 阈值；`DOOR`/`WINDOW` 不算墙 | 三类面各有用例；门框上放窗被拒绝 —— **已完成（2026-11-24）**：判定集中为 `room/HostSurfaceRules.kt` 纯函数（`WallPlane.rejection` / `RoomScan.hostWalls` / `floorReferenceYOf` / `HorizontalSurface.rejection` / `admittedHorizontals` / `RoomScan.admittedHorizontal` / `wallFacingOf` / `wallFacingAlignment` / `HostRejection.describe`）；语义白名单 `WALL`/`UNKNOWN`/`NONE`，`DOOR`/`WINDOW` 及其它一律 `NOT_STRUCTURAL`；墙 `\|n.y\| ≤ 0.7071`（45°）、水平面 `≥ 0.7071`，越界 `TOO_OBLIQUE`；高度相对**最低那块地板**（`FLOOR_LEVEL_BAND_M = 0.20` / `CEILING_MIN_HEADROOM_M = 1.80`）；`RoomScanStatus` 只认 `hostWalls()`；调试 `room surfaces`。模拟器实测 `墙 11→准入 11`、`地板基准=0.39m`、`room status` 仍 `READY 墙=11`（`模拟器已验证`）；JVM `HostSurfaceRulesTest` 23 例、全量 **3382 例 / 0 失败 / 1 skipped**。**门 / 坡面 / 桌面拒绝在模拟器不可达**（房间 11 面全是竖直 `WALL`/`UNKNOWN`，无家具候选），只有 JVM 覆盖。见 [修改报告](../changes/2026-11-24-hosting-surface-rules.md) |
| **P4-D4 ✅** | #34 | 组合根监听器摘除、`destroy()` 调用、`dispose()` 清 `routeRunner` | 反复进出场景 N 次，监听器注册数不增长 —— **已完成（2026-11-24）**：注册表订阅抽成 `window/session/PortholeRegistrySubscription.kt`（`subscribe` 幂等、换注册表先摘旧的、`detach` 幂等），`PortholeScene.attach/detach/destroy` 与 `PortholeEditorState.detach()` 成对；组合根重建场景时先 `scene.destroy()`（摘监听 + 销毁实体）→ 旧 `space.dispose()`（四份共用网格 / 材质，KB C30）→ 旧面板状态 `detach()`，`dispose()` 同样收尾；`PortholeRegistry.listenerCount` + `porthole list` 的 `监听=N` 作为唯一可读判据。模拟器连续 `room retry` ×3 与 `room demo → retry` 后恒 `监听=3`（持久化 / 面板 / 场景各 1），重建日志 `注册表监听=1`（只剩持久化），每次重建只入队 1 扇窗（无重复场景）；`porthole side` 复测 `窗=1 Portal=开 显示=星空`（`模拟器已验证`）。`routeRunner` 一项**已是旧账**：当前字段名 `routeDirector`，`dispose()` 早已 `stop() + null`。JVM `PortholeRegistrySubscriptionTest` 6 例 + `PortholeEditorStateTest` 脱开用例，全量 **3389 例 / 0 失败 / 1 skipped**。见 [修改报告](../changes/2026-11-24-scene-lifecycle-teardown.md) |
| **P4-D5 ✅** | #21a | 星表真实数据只到"群"的补齐调研与许可复核（Cosmicflows-4 `SOURCE.md` 曾标"许可未确认"） | **已完成（2026-11-24，纯调研，零代码改动）**：① **许可 = 可用**：之前查的是 CDS 许可总页（404），权利人是原刊；VizieR 规则页把商用条款推回原刊，而 CF4 于 **2022-08-29 录用**，AAS 自 2021-10-11 起对录用稿件一律 **CC BY 4.0**（允许商用，须署名）⇒ `assets/starmap/SOURCE.md` 从"未确认"改为确认并写入署名行 + 列裁剪说明。② **深度 = 到"单个星系"**：同一目录的 `table2` 有 **55 877 颗星系**（`1PGC` 归属 + 八种距离模数 + 三套坐标），`table3` 的 `Ngal` 原本就写着 "link to Table 2"；随包群表统计 `Ngal=1` 占 **85.5%**（32 549 群）、多成员群 5 474（23 315 颗）、最大 278 ⇒ "每群 1 个中心星系"对六分之五的群成立，`table2` 只对多成员群有增量，且 `Ngal` 已参与光点亮度 / 团直径，接入不改"多大、多亮"。③ **外圈写死不扩**：没有第二份全天、距离完备的群级星表；团表都是巡天局部天区且各有许可；星系名称不在本目录（`NED`/`Simbad` 只是 CDS 链接标记）。**未做**：`table2` 未接入（会改"一个光点 = 一个群"的口径与惰性展开预算，见 `P4-D5a`）。见 [修改报告](../changes/2026-11-24-star-catalog-license-and-depth.md) |
| **P4-D5a** | #21a 延伸 | **待决策**：是否接入 `table2`（真实群成员星系的位置 / 距离 / 归属，55 877 行，≈2 MB） | 需先定"星图光点是否允许同时表示群与星系"；代价 = `StarMapTargets` 的 PGC 解析、`ChartUniverse.targetsOf` 的惰性展开预算、`ChartCatalog` 的双表 join 与 13 颗"找不到群"的兜底都要重定。**建议不做**：星图尺度上富团内部方向不可见（属 P2 判据，未验证），而当前口径干净。若做，三条路径（只接多成员群 / 全接 / 只做搜索展开）写在报告 §5 |
| **P4-D6 ✅决策** | #29 | 行走 / 地表放置 / 刚体 —— **2026-11-24 已拍板做**，口径改为「走出舱外在地表活动」而不是「舱内行走 / 刚体堆叠」 | 需求与四项追问已定案，方案见 [`design/egress.md`](../design/egress.md) / [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md)；`design/core-experience.md` R5、`cockpit-systems.md` §6、`landing-and-terrain.md` T4 已同步。**拆分见下 7 项**，按 a→g 顺序开工 |
| **P4-D6a** | #29 | **真实米制的飞船外形与接地点**：接入 `starship_v1_rigged`（14.19 × 6.06 × 17.44 m，1:1 米制、不缩放）；起落架放下的着陆态；**在 Blender 的 `LandingGear_Deploy` 第 2.0 s 重测三点接地坐标 / 机腹净空 / 外接圆**，替换 `LandingFootprint` 的 3.333 m 旧值 | 三点接地点 y 相差 < 0.05 m 且几乎同高；外接圆半径与新值一致（单测锁）；机体包围盒随动画变化被记录。**旧值 3.333 m 与 14.40 倍缩放必须删除** |
| **P4-D6b** | #29 | **异空间高度解耦**：`SurfaceContact` 的 5 m 只服务驾驶舱；新增 `landingGearContactHeightM`（可读、只由模型给出）；两者永不相减 | 纯函数用例：改任一方另一方读数不变；`land` 后驾驶舱 5.000 m 与飞船接地点贴合同时成立 |
| **P4-D6c** | #29 | **`EgressGate` 契约 + 4 态状态机**（`IN_CABIN → EGRESSING → ON_SURFACE → BOARDING`）+ 舱内传送门（摆放 / 持久化 / 站入判定）+ 出舱点解算（中间出舱口投影、净空 < 2.2 m 时外移 ≤ 1 m、光柱竖直）+ 回舱点解算（光柱落点 0.6 m） | JVM：状态机非法迁移被拒、外移逻辑与回舱半径用纯函数锁；模拟器：`egress` 调试指令走完一个来回，日志逐段可见、无瞬移补位 |
| **P4-D6d** | #29 | **Stage 切换与地表世界装配**：`Mixed` → `Full`（0.8 s 黑幕）、地表地形与飞船整机与光柱上场、回舱反向；平台无相机 API ⇒ **世界平移**把落点对齐玩家脚下 | 模拟器：切换不闪白 / 不残留；出舱后立刻 `world` 日志给出平移量，玩家落点与光柱落点重合（可截图量） |
| **P4-D6e ✅** | #29 | **两套移动**：身体走（6DoF 跟随，虚拟形象跟头/手）不倒翁；全息移动（摇杆 → 抛物线 → 落点 → 人偶走过去 → 松杆世界平移） | 纯函数：`resolveAim` / 斜坡夹取 / 死区 0.15 全用例；模拟器：贴地行走时脚底不埋不飘（连拍量高度差）；全息移动中间帧能看到"走" —— **已完成（2026-11-24）**：`egress` → `avatar stick 0.5` 走（`WALK/walk`，速率 1.35）→ `stick 1` 跑（`RUN/run`）→ `avatar jump`（`JUMP/jump`）→ `stick 0` 对齐（`世界平移=(0.00, 8.00) 竖直=0.53m 累计=11.29m 脚下地面=-0.00m 形象-玩家=0.00m`）；指示弧 A/B 差分证明弧在画；`board` 回舱（`模拟器已验证`）。纯函数见 `HoloportTest` / `HoloportDriverTest` / `AvatarMotionTest`（10 例）。见 [修改报告](../changes/2026-11-24-avatar-rig-delivery.md) |
| **P4-D6f ✅资产** | #29 | **虚拟形象资产管线**：Tripo 二次元女性 → 绑定 51 骨（含 30 指骨）→ **6 段动作**（`Idle` / `Walk` / `Run` / `Jump` / `GestureOpen` / `GestureGrip`+`GesturePoint`）→ 过性能门（≤ 10 000 面 / ≤ 72 骨 / 1024² / ≤ 2 材质）→ 进 `editor-asset/` + `SOURCE.md` | 面数 / 骨数 / 材质数由脚本量出并写进 `SOURCE.md`；走跑跳在模拟器上播出来；**手势先按三档淡入**（SDK 写关节未验证）—— **资产 + 运行时已完成（2026-11-24）**：`crew_member_rigged_v1.glb`（7 671 面 / 1 材质 / 1024² / **55 关节含 30 指骨** / `idle` 15.37 s · `walk` 2.37 s · `run` 1.27 s · `jump` 2.23 s，`animate_in_place=true`，1.00 m 高、原点在脚底）；运行时 `avatar/AvatarRig.kt` + `AvatarMotion.kt` + `adapter/AvatarRigEntity.kt`（`动画`：速度→档位→片段→速率，缺片段降级、跳跃上升沿），模拟器 `AVATAR: 形象已加载 骨架根=1 片段=[idle, jump, run, walk] 缺必需骨=[无] 缩放=1.6`（`模拟器已验证`）。**未实现**：手势三段（Tripo 预设无手势；**V1 已判"ECS 关节写变换不出画"⇒ 只能预烘焙片段**，见 [修改报告](../changes/2026-11-24-avatar-joint-writability-verdict.md)）；真机帧开销。见 [修改报告](../changes/2026-11-24-avatar-rig-delivery.md) |
| **P4-D6g ✅** | #29 | **自定义形象上传契约**（只做判定，不做导入）：`avatar/AvatarImport.kt` —— `AvatarManifest`（15 项可量测字段）+ `AvatarImport.validate(manifest)` 纯函数，返回**全部**拒绝（15 类）+ **全部**警告（6 类）+ 换算后骨名 + `displayScale`；重定向映射表扩到 **21 根必需骨 × 两套 Mixamo 写法**（点号 `UpperArm.L` / 原生 `LeftArm`），`mixamorig:` 前缀只剥不换算；文档写明不做 FBT / 不做通用重定向 / 不做手指补齐 | 纯函数用例（超预算 / 缺骨 / 轴向 / 拓扑 / 多原因同时命中）—— **已完成（2026-11-24）**：`AvatarImportTest` **15 例**全绿（含"交付件本身 1.00 m 会被身高区间拒绝"这条不对称锁）；全量单测 **371 类 / 3581 例 / 0 失败 / 1 skipped**（`JVM 已验证`）。**未实现**：GLB 解析层（把字节流变成 `AvatarManifest`）、校验通过后替换资产、UI 上传入口。见 [修改报告](../changes/2026-11-24-avatar-import-contract.md) |

---

## 8. 里程碑与放行条件

| 里程碑 | 内容 | 放行条件（缺一不可） |
| --- | --- | --- |
| **M0** | A1 + A1b | ✅ **2026-11-22 已放行**：摆位从航线路径消失（`autopilot` 下 `installDebugLand` 0 命中）；契约接线有用例且故意写错会红；ADR-0027 落盘。**模拟器复核（2026-11-22）**：`route start` → `SEEKING` 15 s → 跳过 `航点不可达`，船位前后逐位一致；冷启画面正常 |
| **M1** | A3 / A6 / A4 / A2 / A5 | ✅ **2026-11-23 已放行**（模拟器；真机 `未验证`）。证据：跃迁进程序化行星系 `chart:group/1014/g0/s4`（团 → 星系 → 行星系三级下潜）后，两航点航线 `b → c` 与 `c → b` 均 `跳过=0`，每段都走完 `SEEKING → NAV-ARRIVE（72.5° 壳）→ DESCEND → DOCKED 离地=5.000m → 起飞 100.000m → 下一航点`；停靠态 `shipops status` 为 `允许改档=false / 允许中止=false / 允许起飞=true`，`shipops tier` 与 `shipops abort` 实测被拒且状态不变；飞越分支在本轮**真实触发过一次**（`warp lock` 后在 10 s 窗口内没拉杆 ⇒ 一路飞到 4.68 万 ly 外，随后重新锁定才回来），确认它存在且可归因；录像 4 段、共 133 MB（`.tmp-record/m1-warp-s3-to-s4.mp4` / `m1-route-s4-b-dock-takeoff.mp4` / `m1-route-two-legs-dock-takeoff.mp4` / `m1-m1-route-c-dock-takeoff.mp4`），**AI 未解码视频帧**（按 `emulator-video` 纪律交人工观看）；全量单测 **3172 例 / 0 失败 / 1 skipped**。本轮同时修 [BUG-0178](../bugs/BUG-0178-procedural-route-target-labels.md)（程序化系航线标签三处不同源）与 [BUG-0179](../bugs/BUG-0179-sky-follow-rebinds-every-frame.md)（天图每帧重绑刷屏） |
| **M2** | A7 / A8 / A9 / A10 | ✅ **2026-11-22 已放行**：能返航（母星系动态进目标表，JVM 3 例）；重启回到原处（`force-stop` 后地表 150 m / 船头 / 锁定逐项读回）；天体运动口径 = 「轨道与相位恒定」并删死开普勒（间隔 60 s 逐位相同）；精度与常量归一（`land -140` 与 `land 220` 同点、读数 `[0,360)`）。A9 复核：杆位 1.00 全程 → 2 航点 + 1 落点、`overshoot=0` |
| **M3** | W2（B1–B8） | ✅ **2026-11-23 已放行**：B1–B8 每项都有像素统计 / 纯函数锁或模拟器读数，且各自的「未验证 / 未做」清单已写进 §5 与修改报告（人眼判据、真机开销、坑位逐点对拍等）。B9 是放行**之后**新增的气巨画面细节缺口，负责人明确「只记账、先不处理」，不构成 M3 欠账 |
| **M4** | W3（C1–C9） | 不用调试指令能完成"布置 → 出航 → 抵达 → 观光 → 回舱"一轮 |

**每个里程碑收尾必须同时做**：

1. `.\gradlew.bat :app:testDebugUnitTest` 全绿（基线写在最近交接文档，不在此硬编码）
2. `python tools/index/build_index.py --check` 退出码 0
3. 更新本文件 §9 状态表 + 写交接
4. 缺陷按 `docs/bugs/` 建档/追加，**不许只改代码**

---

## 9. 状态表（随进度更新）

| 期 | 项 | 状态 | 最近验证 | 备注 |
| --- | --- | --- | --- | --- |
| W0 | A1 契约 | **已完成（2026-11-22）** | `autopilot` 包单测全绿；`rg installDebugLand` 在 `autopilot` 下 0 命中 | ADR-0027；导航消费者 A1 只受理不推进 |
| W0 | A1b 接线判据 | **已完成（2026-11-22）** | `DockedFlightInputTest`（停靠清零 / 未停靠原样）+ `DockedShipOperationsTest` | 闸接在 `FlightSession.inputFilter` 与契约装饰器 |
| W1 | A3 停靠闸 | **已完成（2026-11-22）** | 模拟器：`shipops status` 允许改档/中止 false、起飞 true；`shipops tier/abort` 拒绝且状态不变；停靠推杆航向不变、起飞后同输入生效 | 判据 `DockedInputGate.allowsLandingCancel`；修 BUG-0170 |
| W1 | A6 跨带一致性 | **已完成（JVM，2026-11-22）** | 改前红：程序化天体四档方向点积 **−1.0**、76.5° 东向夹角 **126.2°**；改后 `SurfaceBandBodyFrameConsistencyTest` 3 例全绿，全量 2934 例 / 0 失败 | 修 BUG-0171；判定 `SurfaceBandBodyFrame.bodyFrameFor` 只看档；极区判据合并到 `PoleGuard`。**模拟器人眼对照未做** |
| W1 | A4 接近完备 | **已完成（2026-11-22）** | JVM 6 例 + 全量 2955 例 / 1 skipped / 0 失败；**模拟器**：降落链 150 m→`DESCENT` 22 s→`DOCKED 5.000 m`；停靠态 `landing start` 回具体原因；两航点航线 地球停靠→自动起飞 19.8 s→谷神星跳过 `航点不可达`，终态 `FINISHED 跳过=1` | 修审查 #12/#13/#14；起飞超时按实测 19.8 s 定为 45 s。**非 READY 落点的 `SCAN` 与两个超时的真实触发未在模拟器造出**（JVM 覆盖） |
| W1 | A2 真实巡航 | **已完成（2026-11-22）** | JVM：`ApproachSteeringTest` 7 例 + `RouteDirectorTest` 进度超时 3 例 + `LandingTargetGuardTest` 4 例。**模拟器**：`LAND\|地球\|0\|0;LAND\|火星\|0\|0` → 两次 5 m 停靠、`跳过=0`、火星段 `SEEKING` 135 s 无假超时；31 AU（谷神星→海王星）连续飞 >400 s 不超时；海王星航点 `跳过=1` 且船位逐位不变 | 修 BUG-0172（抵达气巨后被拖到冥王星 9.5 AU）。跨行星系跃迁段仍不由航线驱动（A5 范围） |
| W1 | A5 跃迁完备 | **已完成（2026-11-22，①②③）** | ① 飞越记账：`PassedByRecord` + `releaseAfterWaypoint` 统一记账 + 组合根 `WARP-ARRIVE: 飞越 … 未换天`；JVM 锁"正常到站不误记飞越"2 例。② 预加载超时：`ArrivalPreloadTimeout`（15 s）+ `ArrivalBodyPreload` 超时降级为 `Failed` 放行；JVM 4 例（假时钟 + 永不执行的线程池）。③ 天图失败改黑底：`ProceduralSkyFallback` 三态 + 组合根两处每帧判据 + `SkyFollow.onDropped`；JVM 4 + 1 例。**模拟器**：`warp lock chart:group/1014` → 团/星系两级航点下潜 → `ARRIVAL-PRELOAD: 落点天体就绪（后台）` → `ARRIVAL:` 正常落点，全程无「预加载超时」；`sky procedural` 正常 `bind ok`；`sky fail` 注入后 `PORTHOLE-SPACE: 星空贴图已替换` + `SKY-PROFILE: … → 改黑底` 各 1 条、`窗外键=-`，同视角帧差只落在舷窗矩形（8×8 分块窗外全 0，窗内 13–25 → 0–5）。全量 **2968 例 / 0 失败 / 1 skipped** | **排查结论：`DEAD_END` 现网不可达**（无成员 = `TERMINAL`，星体不可跃迁，杆位判据已按 BUG-0106 删除），飞越是兜底路径，模拟器造不出 |
| W1 | A7 位置与存档 | **已完成（2026-11-22）** | 模拟器：地表 150 m 写盘 → `force-stop` → 重启读回 `离地 150 m / 船头一致 / 锁定恢复`；跃迁途中与 `1.4e+08 AU` 伪船位均跳过写盘（存档逐字节核对） | ADR-0003 §6 记落地范围与差额；`FlightSave` v1（2026-11-22 晚升 v2 补滚转，见 [修改报告](../changes/2026-11-22-flight-save-v2-roll.md)） |
| W1 | A8 天体运动 | **已完成（2026-11-22，选②）** | 口径「轨道与相位恒定」+ 删死开普勒（`import celestial.orbit` 与两处调用均 0 命中）；JVM 锁两次生成逐位一致；模拟器地球定点间隔 60 s 两次 `target angle 太阳/月球` 逐位相同 | 见 `planetary-orbit-model.md` §5 |
| W1 | A9 越界档 | **已完成（2026-11-22，复核收口）** | 模拟器：杆位 1.00 全程压在越界档跑完 `chart:group/1014` → 2 航点 + 1 落点（`overshoot=0 / passed=0`），到站自动 `SUBLIGHT 0.0km/s` 且锁定未清 | 口径由 BUG-0106 定；无需改代码。**「窗口到期不拉杆」仍按现网自动落点**，是否改飞越属产品取舍（交接 18.4 #2） |
| W1 | A10 精度与常量 | **已完成（2026-11-22）** | 模拟器 `land -140` 与 `land 220` 同点、读数 `[0,360)`；JVM 全绿 | 常量收敛到 `math` |
| W1 | A11 真机 | 阻塞 | — | 无设备 |
| W1 | **M1 放行** | ✅ **已放行（2026-11-23，模拟器）** | 程序化系 `chart:group/1014/g0/s4` 两航点航线全程 `跳过=0`、每段 `NAV-ARRIVE → DOCKED 5.000m → 起飞 100m`；停靠闸 `shipops` 实测拒绝改档/中止；飞越分支真实触发一次（飞到 4.68 万 ly 外后重锁才回来）；录像 3 段（268 MB）交人工观看，AI 未解码；修复后 logcat 244 s / 1503 行（修复前 92 s / 12 160 行全被天图重绑刷满） | 修 [BUG-0178](../bugs/BUG-0178-procedural-route-target-labels.md)、[BUG-0179](../bugs/BUG-0179-sky-follow-rebinds-every-frame.md)；新增 `RouteWaypointCheck` + 6 例。**真机与"人眼判据"未做**；D6 待决策 |
| W2 | B1–B9 | **B1 / B2 / B3 / B4 / B5 / B5b / B6 / B7 / B8 已完成**（2026-11-22 ~ 11-23）；**B9 已完成（2026-11-30 ①②③④）/ B10 已完成（气巨下降四段 + 出舱）/ B11 已完成（黑洞视界地面画面）** | B1：`disc atlas` 六槽都有像素 + `槽位=` 路由实测六类，静态槽缓存把地球重烘 298 ms → 37 ms，`BodyDiscSkinRulesTest` 9 例。B2：三态读数 `8 段 / 6 段 / 3 段`，`StarMapTierMarksTest` 13 例 + `BandPaletteHomologyTest` 5 例（通道差 ≤ 1e-4）。B3：`裙边=36/36`。B4：`hover 88`(T2) vs `86`(T3) 底色差 0.0/255。B5/B5b：火星 300 km GPU 路径无 `t2Raster`、帧体 21.8 ms（改前 193 ms），`debug 29` 有地貌起伏。B6：火星 / 地球地平线冷暖差 0.40。B7：恒星 5 m 停靠 `READY`。B8：接管可回收 + `T2TakeoverGateTest` 14 例 | B1「肉眼可分」`未验证`（T0 档 1° ≈45 px，KB C81）；B2 人眼判据 `未验证`（2 cm 标记 / 1.16 m）；B7 **黑洞已接入**（2026-11-30 `P2-B11`：接触面 = 事件视界 `R_s`，`centerProfileOf` 返回 `HORIZON`，窗面 `HorizonSurfacePainter`，`模拟器已验证`）；B9 是气巨**画面细节**缺口，负责人明确「先不处理，记录为缺口项」 |
| W3 | C1–C9 | **C1 / C2 / C3 / C4 / C7 / C8 / C9 / C8b / C8c / C8d / C8e 已完成**（2026-11-24）；**C5 已按"#16 做完、#24 待定"收口**（2026-11-23，负责人拍板先不接多目标）；C6 未开始（依赖真机手柄）；下一步：按负责人指定判据补测，或接新的缺口 | C1：模拟器 `1 扇 · 存档=1 扇` → 移动 / 换墙 → `force-stop` 重启逐项读回一致 → 删除回默认 → 坏存档回默认；JVM `PortholeRegistryCodecTest` 17 例 + 新增 10 例，全量 0 失败。C2：`pm revoke SPATIAL_DATA` → `相位=NO_PERMISSION 出口=重新扫描,演示房间`；授权 + `room retry` → `READY 墙=11` 且真实布置从存档恢复；演示房间 `porthole save` 回执「跳过」；JVM `RoomScanStatusTest` 8 / `DemoRoomTest` 8 / `ScanGateCopyTest` 7。C3：导航页「航线」区 + `RouteDraft` / `RouteRunInfo` / `RoutePlanStore` / `RoutePanelText`；模拟器 `航点=2` → `force-stop` 重启仍 2 个 → `route start` 到 `SEEKING 1/2` → 运行中禁改 → `stop` / `remove` / `clear` 逐项读回；JVM `RouteDraftTest` 7 / `RouteRunInfoTest` 5 / `RoutePanelTextTest` 9 / `DebugCommandRouteParseTest` 14。C9：`ShipManeuverMixerTest` 11 例 + 全量 3116 例 0 失败（**产品生产者 0 个，有意**）。**C4（#20）**：`StarMapSearch` 查全量 38 053 群（JVM 用例证明抽样表之外的群也能搜到）+ `StarMapNavStore` 书签 / 最近访问落盘；模拟器 `starmap search 1014` 命中 10 条、距离 `5.2 百万 ly` = 星表 1.6 Mpc、ETA `约 21 s`，锁定 / 收藏后 `force-stop` 冷启仍 `书签 1/32 · 最近访问 1/16`；JVM 新增 38 例、全量 3256 例 0 失败。**C5（#16）**：`HudRouteReadout` + `FLIGHT` 的 `航线` 行 + `AUX` 的 `跳过 / 结束` 行（占位行删除）；模拟器三态读数 `未运行（草稿 1 站 · 导航页可开始）` / `1/1 站（阶段=SEEKING）` / `已结束（全部 1 站都被跳过）` + `跳过=1 站（金星:接近已取消）`；JVM `HudRouteReadoutTest` 10 例 + 全量 3219 例 0 失败。**C7（#26）**：`TabletTextScaleSettings` / `GraphicsPreset` / `WorldHorizonRingSettings` + `TabletPanelDensity(fontScale)` + 设置页两组 + `HelpAppScreen`；模拟器 `textscale` 默认 标准 → 大 → 冷启仍大、`preset` 自定义 → 流畅 → 标准 → 精细 → 冷启仍精细、`ring horizon off` ⇒ `视界线 显示=关`、`tablet help` / `tablet back` 路由正确；JVM 新增 22 例、全量 **3280 例 0 失败 1 skipped**。**C8（#27，部分）**：`AppLanguageSettings`（ZH / EN，键 `app.language`，不跟随系统）+ `localizedContext()` + `tabletString(...)` + `SettingsLabels` / `FlightLabels` + `values-en/strings.xml`（~215 条）+ 设置页「语言」组 + `locale` 指令；模拟器 `locale en` ⇒ `设置页标题=Settings 飞行页标题=Flight deck`、`locale zh` 立刻变回、冷启仍英文、英文下 settings / help 路由正常；JVM `AppLanguageTest` 5 + 解析 2 例、全量 **3287 例 0 失败 1 skipped**；**领域读数已由 `P3-C8b` 于同日 23:4x 完成（3313 例 0 失败），HUD 面板余 `P3-C8c`** | C1 未做：真机、空间锚点存档、3D 抓取；C2 未做：`NO_WALL` 的 live 触发（模拟器房间写死）、真机；C3 未做：航线区的像素 / 人眼判据（空间层截图冻结 0.00%，KB C20/C62）、面板按钮真实点击（KB C13）、真机；C9 的接线三步留给虚拟操纵杆落地那一轮；**C5 未做**：导航球多目标（#24，`targetMarkers` 恒 1 条 ⇒ 判据无观测对象，负责人 2026-11-23 决定记为待定）、HUD 行的人眼判据；**C7 未做**：设置页与说明页的像素 / 人眼判据（KB C20 / C62）、面板点击（KB C13）、真机；**C7 明确不做**：音量（零音频）、语言（已由 C8 接手）、舒适暗角（无后期管线）；**C8 未做**（`P3-C8b` 的领域读数部分已于 2026-11-23 23:4x 完成：遥测 / 降落 / 航线 / 星图 / 导航读数双语，日志固定中文，全量 3313 例；**HUD 面板已于同日完成 `P3-C8c`：四面板标题 / 行标签 / 航线行 / 行星行全部跟语言，专名按数据口径不译，全量 3318 例**）：英文文案像素 / 换行未判读、真机 |
| 缺陷 | [BUG-0180](../bugs/BUG-0180-virtual-system-planet-proxy-never-engages.md) / [BUG-0182](../bugs/BUG-0182-virtual-body-disc-readout-says-not-in-table.md) / [BUG-0183](../bugs/BUG-0183-disc-skip-log-spam.md) | **已收口（2026-11-23）** | BUG-0180：生成系 `chart:group/1014/g0/s4` 里 `GAZE-CONE 锥内=1`、`行星球面代理 激活=1`、圆面实体按**生产者名**存在；端到端航线 4 800 000 km → `DOCKED 5.000 m` → `航线完成 跳过=0`。BUG-0182：`圆面…[]` 的 `现夹角` 由"天体不在表里"变成 `1.4°`。BUG-0183：修后正控 25 s 内 1 条、稳态 45 s 内 0 条（修前 537 行 / 5 s）；JVM 4 例 | 判据修正见 BUG-0180 §5.2：`窗数≥1` 在圆面接管后天然是 0，不能当认领判据。**虚拟系 ≥12° 的人眼观感 / 圆面降级分支仍未验** |
| W4 | D1–D6 | **D1 ✅ / D2 ✅ / D3 ✅ / D4 ✅ / D5 ✅（2026-11-24）**；**D6 已拍板（2026-11-24），拆成 `D6a`–`D6g`，方案已定、代码未动**；D5a 待决策 | D1：撤销栈容量 50，模拟器 20 次编辑逐条 undo / redo 与重心逐位回读一致；融合重心出墙改成拒绝（`MergeRefusal.CENTROID_OUT_OF_WALL`）。D2：单图元外接半径夹进 0.10–0.60 m、每窗 6 块上限（并集实测预算）、叠加落点夹进墙面，模拟器 `porthole stack 8` ⇒ 6 块止步。D3：承载面准入集中为 `room/HostSurfaceRules`（门 / 窗语义拒绝、45° 倾角分界、高度相对最低地板排除桌面床面），模拟器 `room surfaces` ⇒ `墙 11→准入 11` 且 `room status` 仍 READY。D4：订阅成对 + 重建按「场景 destroy → space dispose → 面板 detach」，模拟器反复重扫 `监听=3` 恒定。D5：纯调研 —— 许可 = ApJ CC BY 4.0（署名可商用）、深度下界 = 单个星系（`table2` 55 877 颗未接入）、外圈写死不扩。**D6（本轮只做方案）**：口径改为「出舱后的地表活动」，不是舱内行走 / 刚体堆叠；异空间高度解耦、飞船整机 + 起落架、3 个出舱口 + 中间接引光柱、可摆放传送门、`EgressGate`、两套移动、虚拟形象与自定义上传契约，全部写入 [`design/egress.md`](../design/egress.md) / [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md)。**未验证**：Stage 切换与地表装配、Tripo 角色预算、起落架放下帧的三点接地坐标（**SDK 写骨骼关节已验并判不可用**：2026-11-24 `avatar probe`，见 [修改报告](../changes/2026-11-24-avatar-joint-writability-verdict.md)） |

---

## 10. 缺口追溯矩阵（34 条 → 计划项，不许有漏项）

| 缺口 # | 模块 | 计划项 | 原则 |
| --- | --- | --- | --- |
| 1 | `window` 不持久化 | P3-C1 | 3 |（2026-11-23 已修：`PortholeSnapshot` v1 单键存档 + 先恢复再装默认窗 + 坏存档整份拒绝回默认；模拟器 `force-stop` 重启后 id / 轮廓 / 重心 / 平面 id 逐项读回一致，坏存档打出 `布置存档无效`。**真正的空间锚点仍未做**，现在存平面 id + 平面坐标） |
| 2 | `window` 不能移动 / 换墙 / 删除 | P3-C1 | 3 |（2026-11-23 已修：`moveWindow`（重心出墙即 `DETACHED_OUT_OF_WALL`）/ `attachWindowTo`（落点夹进目标墙留 5 cm）/ `deleteWindow`，平板「全部舷窗」操作卡 + `porthole move\|attach\|delete`；模拟器 `attach 1 back` → `后墙(15696682)`。**3D 抓取拖动仍未做**，入口在平板与调试通道） |
| 3 | `room` 扫描无降级 | P3-C2 | 3 |（2026-11-23 已修：四态 `SCANNING` / `READY` / `NO_WALL` / `NO_PERMISSION` + 失败态「重新扫描 / 演示房间」两个出口 + 演示房间 6.0×5.2×2.6 m 不读不写存档；模拟器 `pm revoke SPATIAL_DATA` → `NO_PERMISSION`、授权后 `room retry` → `READY 墙=11`。**`NO_WALL` 只有 JVM 覆盖**：模拟器房间写死、每种场景都有可承载墙） |
| 4 | `autopilot` 航点只能调试指令 | P3-C3 | 3 |（2026-11-23 已修：平板导航页「航线」区 = 加入锁定目标 / 逐行移除 / 清空 / 开始 ⇄ 停止 + 反馈行，草稿经 `SharedPreferences("route_plan")` 重启恢复、运行中禁改；调试通道 `route draft\|add\|remove\|clear\|start`。模拟器实测 `航点=2` → 重启仍 2 个 → `route start` 跑到 `SEEKING`；`tablet show` vs `hide` 逐像素差 0.00% ⇒ **航线区的像素 / 人眼判据未验证**） |
| 5 | `autopilot` 航段是传送 | **P0-A1 + P1-A2** | **1**（2026-11-22 已修：航段由系内巡航控制器逐帧推进，模拟器实测 地球↔火星 双站 `跳过=0`、31 AU 段不假超时；跨系跃迁段仍属 A5） |
| 6 | `autopilot` 停靠锁未接线 | **P0-A1 + P1-A3** | **1**（2026-11-22 已修：`FlightSession.inputFilter = DockedInputGate.apply` + 契约层 `DockedShipOperations`；`shipops status/tier/abort` 实测停靠态拒绝、起飞放行） |
| 7 | `warp` 缺 `PASSED_BY` | P1-A5 | 1 |（2026-11-22 已修：飞越有了独立记录与日志；`DEAD_END` 现网不可达 ⇒ 属兜底路径，见 A5 §） |
| 8 | `starmap` 不能返航 | P1-A7 | **1**（2026-11-22 已修：母星系在星系外时动态进目标表、优先级 0；JVM 3 例，`WarpTargeting.acquire` 实测可取到） |
| 9 | 船位不持久化 | P1-A7 | **1**（2026-11-22 已修：`FlightSave` v1 写/读回 + 损坏回默认；同日升 v2 补船体上方向（滚转），见 [BUG-0173](../bugs/BUG-0173-flight-save-drops-roll.md)） |
| 10 | 体固系分叉 / 无跨带测试 | P1-A6（+B2 画面侧） | **1**（2026-11-22 已修：JVM 全绿；模拟器 A/B 证明 T0↔T1 同片、T2 正常接管，见 BUG-0171） |
| 11 | 天体运动静态 | P1-A8 | 1 |（2026-11-22 已决：口径 = 轨道与相位恒定，不随时间演化；开普勒求解已移除，见 `planetary-orbit-model.md` §5） |
| 12 | `SCAN` 不可达 | P1-A4 | **1**（2026-11-22 已修：入口不再要求 `READY`；JVM 锁住，模拟器未造出非 READY 落点） |
| 13 | 接近段无超时 | P1-A4 | **1**（2026-11-22 已修：`DESCENDING` 120 s / `TAKING_OFF` 45 s；模拟器上产品正常完成，超时分支仅 JVM 覆盖） |
| 14 | 拒绝原因错记 | P1-A4 | **1**（2026-11-22 已修：三态 `LandingAttempt` + `RouteEvent.detail`；模拟器实测停靠态回"已停靠，离开停靠只有起飞"） |
| 15 | `cancelLanding` 无守卫 | P1-A3 | 1 |（2026-11-22 已修：`DOCKED` 早退，判据 = `DockedInputGate.allowsLandingCancel`；日志改为逐条对应闸的结论） |
| 16 | 航线进度零反馈 / AUX 占位 | P3-C5 | 3 |
| 17 | T3 无贴图端口 / 裙边未启用 | P2-B3 + P2-B4 | 2 |（`17a` 裙边 2026-11-23 已完成：产品路径每块都传 `skirt = true`，`TerrainChunkMeshTest` 两条几何锁 + 模拟器读数 `裙边=36/36`，见 [修改报告](../changes/2026-11-22-terrain-skirt-enabled.md)。`17b` 片元贴图端口仍未做） |
| 18 | T0 灰面 / 气巨无条带 / `ICE` 不可达 | P2-B1 | 2 |（2026-11-22 已完成：图集 6 槽 + 程序化烘 + `BodyDiscSkinRules` 单一入口 + 矮行星按平衡温度分冰质/荒漠；模拟器 `disc atlas` 与 `槽位=` 读数验过，见 [修改报告](../changes/2026-11-22-t0-disc-atlas-six-slots.md)。**肉眼可分未验证**，T0 档圆面只有 ≈45 px，见 KB C81） |
| 19 | 无地貌类型 | P2-B5（**已补 2026-11-23**；GPU 侧收尾见 B5b） | 2 |
| 20 | 星图无搜索 / 书签 / 距离 | P3-C4 | 3 |（2026-11-23 已修：搜全量 38 053 群 + 书签 32 / 最近访问 16 落盘 + 距离 / ETA；模拟器 `starmap search 1014` 10 条、`5.2 百万 ly` 对齐星表 1.6 Mpc、锁定与收藏 `force-stop` 后回读，见 [修改报告](../changes/2026-11-23-starmap-search-bookmarks-eta.md)） |
| 21 | 真实数据只到群 / 星图不可区分 | P4-D5（数据）+ P2-B2（可区分） | 1 + 2 |（2026-11-24 数据侧已给结论：**许可可用**（CC BY 4.0，署名即可）且**深度下界是"单个星系"**——同一星表的 `table2` 有 55 877 颗成员星系带归属与距离，未接入；外圈 2.52 Gly 以外**写死不扩**。接入与否见 `P4-D5a`（待决策，建议不做），见 [修改报告](../changes/2026-11-24-star-catalog-license-and-depth.md)） |
| 22 | 预加载无超时 / 天图失败留旧底图 | P1-A5 | 1 |（2026-11-22 已修：预加载 15 s 超时降级；天图烘不出来 / 绑不上去改黑底（`ProceduralSkyFallback`），模拟器 `sky fail` 注入验过） |
| 23 | 越界档规则被关闭 | P1-A9 | 1 |（2026-11-22 复核收口：口径由 BUG-0106 定，杆位不参与抵达判定；模拟器杆位 1.00 全程 → 2 航点 + 1 落点、`overshoot=0`，无需改代码） |
| 24 | 导航球单目标 / 重叠 | P3-C5 | 3 |（2026-11-23 负责人拍板：**先不接多目标，记为待定**。依据：会话只给 1 个锁定目标，`targetMarkers` 恒 1 条 ⇒ "两目标接近"没有观测对象；要接多目标须先定产品形态（锁定多个 / 自动标记附近天体 / 上限几个），见 `docs/design/nav-sphere.md` §12.8 #1。2026-11-23 已先做 P3-C4，随后做 P3-C7 / P3-C8；C6 依赖真机手柄，下一轮做 P3-C8b 或按负责人指定的判据补测） |
| 25 | 手柄只有扳机 | P3-C6 | 3 |
| 26 | 设置项缺失 | P3-C7 | 3 |（2026-11-23 已按负责人选定口径收口：新增 **画质预设 / 字号三档 / 天体视界圈开关 / 操作说明页** 四项；**音量 / 语言 / 舒适暗角记为缺口**——前两项无音频管线、语言属 P3-C8、暗角无后期管线。见 [修改报告](../changes/2026-11-23-settings-completion.md)与 [审查 Gap #26](../review/module-gap-audit-2026-11-22.md)） |
| 27 | 文案硬编码 | P3-C8 | 3 |（2026-11-24 **收口**：平板界面静态文案抽到 `strings.xml` + `values-en`，设置页可切语言、`locale` 指令可切、冷启回读（`P3-C8`）；领域读数结构化并双语（`P3-C8b`）；舱内 HUD 四面板双语（`P3-C8c`）；**专名走显示层映射**（`P3-C8d`：`displayName` 渲染时译、数据名 / id 不动）；**星图桌边面板 + 状态行双语，列表标签可回填搜索**（`P3-C8e`）。**收口后仍不做**：触摸端字母键盘（星图搜索区是数字键盘，标签回填只服务调试通道 / 将来的文本输入）。见 [界面文案](../changes/2026-11-23-ui-localization.md) / [领域读数](../changes/2026-11-23-readout-localization.md) / [HUD 面板](../changes/2026-11-23-hud-deck-localization.md) / [专名](../changes/2026-11-23-proper-name-localization.md) / [星图面板](../changes/2026-11-24-starmap-panel-localization.md) 五份报告） |
| 28 | 非岩质不可降 | P2-B7 | 2 |
| 29 | 无行走 / 放置 / 刚体 | P4-D6a → D6b → D6c → D6d → D6e → D6f → D6g | 1 + 2 + 3 |（2026-11-24 已拍板做，口径 = **出舱后的地表活动**，不是舱内行走 / 刚体堆叠。方案 [`design/egress.md`](../design/egress.md) / [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md)；拆分与判据见 §7） |
| 30 | 无撤销 / 融合悬空 | P4-D1 | 3 |（2026-11-24 已修：`PortholeEditHistory` 快照栈（容量 50）+ 平板撤销 / 重做 + `porthole undo\|redo`；融合重心出墙改拒绝（`MergeRefusal.CENTROID_OUT_OF_WALL`），不再产出 `host=null` 悬空窗。模拟器 20 次编辑 undo / redo 逐位回读；拒绝分支 JVM 锁住。见 [修改报告](../changes/2026-11-24-porthole-undo-redo.md)） |
| 31 | 尺寸上限 / 叠加无夹取 | P4-D2 | 3 |（2026-11-24 已修：尺寸区间下沉到 `window/model/PortholeShapeLimits.kt` 并在三个入口夹取（凸包豁免）；`MAX_SHAPES_PER_WINDOW = 6`（并集实测预算）；叠加落点 `StackPlacement.stackedShapeCenterM` 夹到整块图元在墙内、放不下返回 `null`；`addShape` 返回 `AddShapeResult`，调试口 `porthole stack <n>`。模拟器 `stack 8` ⇒ 6 块 + 上限回执；JVM 3359 例通过。`moveWindow` 出墙维持脱离墙面。见 [修改报告](../changes/2026-11-24-porthole-size-and-stack-limits.md)） |
| 32 | 承载面判定粗糙 | P4-D3 | 3 |（2026-11-24 已修：`room/HostSurfaceRules.kt` 收口判定 —— 门 / 窗 / 家具语义 `NOT_STRUCTURAL`、`|n.y|` 45° 分界 `TOO_OBLIQUE`、高度相对最低地板 `ABOVE_FLOOR_BAND`（桌面 / 床面）与 `BELOW_HEADROOM`（矮"天花板"）；`RoomScanStatus` 只认 `hostWalls()`；调试 `room surfaces`。模拟器 `墙 11→准入 11`、`地板基准=0.39m`、`room status` 仍 READY；JVM 23 例 + 全量 3382 例通过。门 / 坡面 / 桌面拒绝在模拟器不可达，只有 JVM 覆盖。见 [修改报告](../changes/2026-11-24-hosting-surface-rules.md)） |
| 33 | 常量重复 / 经纬口径 | P1-A10 | 1 |
| 34 | 组合根监听器 / dispose | P4-D4 | 3 |（2026-11-24 已修：订阅抽成 `PortholeRegistrySubscription`，`PortholeScene.destroy()` 先摘监听、`PortholeEditorState.detach()` 摘面板那条；重建场景时「旧场景 destroy → 旧 space dispose → 旧面板 detach」，`dispose()` 同样收尾；`porthole list` 增 `监听=N`。模拟器 `room retry` ×3 / `room demo → retry` 后恒 `监听=3`、每次重建只入队 1 扇窗。`routeRunner` 一项为旧账（现名 `routeDirector`，早已 `stop()+null`）。见 [修改报告](../changes/2026-11-24-scene-lifecycle-teardown.md)） |
| **35** | 气巨画面细节不足（涟漪亚像素 / 云团无轮廓 / 无演化 / 尺度不随半径） | **P2-B9** | **2**（2026-11-23 新增：结构已成立，负责人验收「细节不够」；**2026-11-30 已做**：四档物理波长 + 屏幕 LOD、云团逐团明暗、尺度只由眼高决定、天气场行波 + 涡旋，见 `P2-B9` 行） |
| **36** | 气巨 / 冰巨「下降过程」没有场景口径；出舱在气巨上未定 | **P2-B10** | **2**（2026-11-30 新增；**同日已做**：四段高度→画面表 + 三个纯函数 + 云顶之上退回 `PROXY` + `publishGasGiantSeaHandover`，见 `P2-B10` 行与 [`changes/2026-11-30-gas-giant-descent-and-egress.md`](../changes/2026-11-30-gas-giant-descent-and-egress.md)） |
| **37** | 黑洞「地面画面」从未定过（`centerProfileOf` 返回 `null`） | **P2-B11** | **2**（2026-11-30 新增；**同日已做**：接触面 = 事件视界 `R_s` + `HORIZON` 视觉档 + `HorizonSky` / `HorizonSurfacePainter`，见 `P2-B11` 行与 [`changes/2026-11-30-black-hole-horizon-surface.md`](../changes/2026-11-30-black-hole-horizon-surface.md)） |

**覆盖自检**：37 条全部有归属；其中 9 条最高级里 8 条落在 W0/W1（原则 1），
剩下 #1/#2（舷窗）按规则让位到 W3，理由记在 `changes/2026-11-22-first-principles-and-autopilot-control.md` §2.5。
**#35 是 2026-11-23 新增的第 35 条**（气巨画面细节），原先的「34 条」口径改为「34 条审查 + 1 条新记账」。
**#36 / #37 是 2026-11-30 新增并可当日收口的两条**（气巨下降过程、黑洞地面画面），总数 37。

---

## 11. 每项的通用开工清单（不用每项重复写）

1. **先查 bug 库**（`docs/bugs/README.md`）：命中旧 bug 就追加复现历史，不新开记录
2. **先写可失败的判据**（纯函数用例 / 日志串 / 像素统计），写完再改代码
3. **改动只允许**：新增文件 + 组合根一处接线 + （必要时）既有模块接口新增方法
4. **不许**用 `delay()` 对齐时序、不许在 UI 线程同步等、不许两个模块写同一份状态
5. **收尾三件**：单测全绿、索引 `--check` 通过、文档（设计 / 修改报告 / 缺陷 / 交接）同步

---

## 12. 风险与待决策

| # | 风险 / 待决 | 影响 | 建议 |
| --- | --- | --- | --- |
| 1 | **A2 实际是"写系内超巡控制器"**，不是接线 | 工期被低估 | 单独立项，先做"锁定 → 逼近走廊 → 视界"最小环，不做全物理 |
| 2 | 契约粒度未定（1 个 sink vs 按能力拆 4 个） | 影响 A1 与 C9 | 倾向按能力拆 4 + 组合，A1 时定并写进 ADR-0027 |
| 3 | 地表下降是否改推力动力学 | 若改，A4 要重做 | 当前判为合规的连续运动学；若改需单独立项 |
| 4 | 天体运动选①还是② | A8 规模差一倍 | 选②（恒定并删死代码）成本最低，但会失去"自转"观感；建议先选①的最小版（只加自转相位） |
| 5 | 真机永远不可得 | 全部"真机已验证"无法升级 | 所有涉及性能的判据先写成可复现脚本，别写成"等真机目测" |
| 6 | 舷窗那批是否插队 | 违反排序但用户可能更需要 | 要插队必须在任务表写明"服务原则 3，P1 欠账仍在" |
| 7 | ~~星表许可未确认（`SOURCE.md` 404）~~ | ~~参赛合规风险~~ | **2026-11-24 已核清**：CF4 走 ApJ CC BY 4.0（录用 2022-08-29），署名即可商用；`SOURCE.md` 已改为确认。剩余的是**产品内没有关于页**（四处 CC BY 署名只在 `SOURCE.md`），属 `P3`，未排期 |

### 12.1 `P2-B5b` 实施要点（2026-11-23 调研；**同日已实施，结论与本调研有出入，差异见下**）

> **实施后的修正（2026-11-23）**：调研估计"3 条配方 = 6 个 float、2 个 vec3 端口"，
> 实际取了**固定五槽**（大坑 / 中坑 / 峡谷 / 火山 / 沙丘，每个 slot 一个 `float3`）——
> 理由不是端口数，而是**语义认领**：坑有两个盐（`CRATER_SALT_LARGE` / `SMALL`），
> 若按"顺序塞"就分不清谁是谁；固定五槽让"端口 ↔ 配方"变成可测的映射
> （`PlanetSurfaceLandformPortsTest`）。压缩编码（`kind + density` 挤一个 float）因此没做。
> 另外 `.usda` 里用的是 `ND_add_vector3` 恒等节点（与 BUG-0155 的 `ND_constant_*` 降级无关）。
> 其余三条支撑事实（哈希可逐位复刻 / 盐写成常量 / 端口顺序）全部成立。

结论：**可行，但要新增材质端口**（原以为能复用 `p0..p4`，实测不行 —— 那 5 个 vec3 是
**岩石分支的 5 段生物群系色板**（`psBiome(heightRatio, seaLevel01, p0..p4)`），不是气巨专用）。三条支撑事实：

1. **哈希可逐位复刻**：`celestial/terrain/TerrainLandform.mix` 是 64 位 Long 混洗，但
   `planetSurface.glsl` 已经有 `psMul32` / `psXor64` / `psShr` 这一组 uvec2 模拟（`psHash3` 就是
   `ValueNoise3.hash` 的逐位复刻）。所以地貌哈希能在 GLSL 里写出同一份场，误差只来自最后一次
   按 16 位取字段的 float 舍入（毫米级），A/B 的 <8/255 判据可达。
2. **端口要新增，数量可压到最少**：地貌最多 3 条配方（无大气档 = 大坑 + 中坑 + 火山）。
   每条协议 4 个数（种类 / 强度 / 特征尺度 / 密度）。把「种类 + 密度」与「强度 + 特征尺度」
   各压成 1 个 float（`kind + density` 用整数位 + 小数位、`strength + log10(scale)` 解码两边同一条公式）
   ⇒ **3 条配方 = 6 个 float**，新增 2 个 vec3 端口即可。若不想压缩，就 4 个 vec3（12 个 float）。
   两条都可接受；压缩方案省端口但要写一对编码 / 解码函数（CPU 侧纯函数可单测）。
3. **盐可写成常量**：配方实际只用 `salt = 0`（火山额外 xor `VOLCANO_SALT`），峡谷 / 沙丘的
   噪声盐是 `fnv1a64("landform:canyon" / "dune-mask" / "dune-wiggle")` 三个常量 —— 与
   `ridgeSeed` / `cloudSeed` 一样直接以十六进制常量写进 GLSL。

改动面（预估）：`PlanetSurfaceScene.usda` 追加 2–4 个 `ND_add_vector3` 恒等节点并接到
`CustomFunction` 的新端口（**不许用 `ND_constant_*`，KB 06 §4.0.11 / BUG-0155：整份材质会静默降级**；
端口顺序必须与新函数签名一致）· `planetSurface.glsl` +≈250 行（四类公式 + `psLandformUnit`）·
`PlanetSurfaceRecipe` / `PlanetSurfaceShaderRequest` 多带一份配方表 · `PlanetSurfaceShaderSurface`
写新端口（按天体类型分支）· 删 `supportsGpuPath` 的地貌闸门与其两条单测 ·
`PlanetSurfaceShaderParityTest` 增"新端口都有写入口"的检查。
验证：`matc` 离线编译（KB 06 §4.0.18）→ 装包 → 火星 300 km 同机位 GPU / CPU 底色平均差 <8/255 →
`t2Raster` 不再出现、整帧 ≈30 ms（帧率读数需先把模拟器窗口置前台，KB C43）。

---

## 13. 相关

- 审查结果（缺口来源）：[`review/module-gap-audit-2026-11-22.md`](../review/module-gap-audit-2026-11-22.md)
- 第一性原理规则：[`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)
- 取舍留痕：[`changes/2026-11-22-first-principles-and-autopilot-control.md`](../changes/2026-11-22-first-principles-and-autopilot-control.md)
- 自动驾驶现行设计：[`design/autopilot.md`](../design/autopilot.md) §1.1
- 坐标体系取舍：[`architecture/ADR-0003-space-scale-and-coordinates.md`](../architecture/ADR-0003-space-scale-and-coordinates.md)
- 架构债（组合根 / 依赖环）：[`review/architecture-audit-2026-11-21.md`](../review/architecture-audit-2026-11-21.md)
