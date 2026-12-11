# BUG-0357：进疾驰档那一下卡三帧，船尾星系模型要建 0.65 s

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | 观察中（真机已量化，未修；设计未覆盖成本上限，需先补设计） |
| 复现次数 | 1 |
| 影响模块 | `tablet`（组合根）· `universe`（`GalaxyDepartureRig`） |
| 回归锁 | 无纯函数可锁（模型构建走平台 ECS）；用 `GALAXY-DEPARTURE: 开始 → 模型就绪` 的时间差复测 |
| 相关文档 | [`warp-vision-filter.md`](../design/warp-vision-filter.md) §2.3 / §5 判据 4 · [`2026-12-10-real-device-warp-frame-budget.md`](../perf/2026-12-10-real-device-warp-frame-budget.md) §4.1 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：（本轮为 Agent 自查，无用户口述；触发点为真机跃迁性能调试）

| 关键词 | 说明 |
| --- | --- |
| `GALAXY-DEPARTURE: 开始` / `GALAXY-DEPARTURE: 模型就绪` | 两条日志的时间差就是建模阻塞时长 |
| `WARP-SHEAR: 船尾星系后掠开始` | 建模的**前置**日志，它出现时模型还不可见 |
| `帧体=229 ms` / `帧体=205 ms` / `warpShear` | 长帧形态：`warpShear` 单切片吃掉 178–191 ms |
| 后掠 / 船尾星系 / 离别 | 玩家会说的词 |

**可观察的行为**：

- 真机进入疾驰档（`JUMP_SECTOR` 及以上）那一瞬间，连续 2–3 帧掉到 4–9 fps；
  画面表现为"卡一下，然后船尾的星系才开始后退"。
- 离开疾驰档再重新进入，会**再卡一次**（每次进档都要建一遍）。

**不成立的行为**：

- 不是"模型每帧重建"：建模只在 `startShearDeparture` 首次调用时发生，
  之后 `if (rig.isRunning) return` 早退，帧体回到 15–17 ms。
- 不是热降频：同窗口温度峰值 59.8 °C、CPU0/7 均在满频（1.90 / 1.50 GHz）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro（`PB3110MGLB140225B`，Wi-Fi `192.168.31.124:8020`） |
| 前置 | 舱内舷窗视角；`warp lock <远目标>` 已锁；杆位 1 |
| 步骤 | 1. `warp lock chart:group/10009` 2. `lever 1` 3. 等档位升到 `JUMP_SECTOR` |
| 触发概率 | **必现**（两次进档：650 ms / 673 ms） |

## 3. 根因

**一句话**：`startShearDeparture` 在**换档那一帧**同步构建整份星系网格模型，
这 650–673 ms 全落在主线程，被拆成 2–3 帧（每帧 178–191 ms 的 `warpShear`）。

- 根因 A（`tablet/PortholeEditorHost.kt:startShearDeparture`）：
  `shearActive` 翻转的同一帧里 `rig.start(galaxyId)`，`GalaxyDepartureRig` 建网格、
  材质、实体全在调用栈内同步完成。设计把它写成"复用离别收缩"，没有区分
  "复用**行为**"与"复用**一次性构建成本**"。
- 根因 B（设计缺口，B 类）：[`warp-vision-filter.md`](../design/warp-vision-filter.md) §5 判据 4
  只给了时间窗（「升档后 ≤1.2 s 内 `后掠开始`」），**没给建模成本上限**。
  没有条文，实现就按"够快就行"写，650 ms 也能算"在窗内"。

**为什么以前没发现**：模拟器同类建件是 255 ms（见 [BUG-0113](BUG-0113-warp-approach-model-sky-stage-frame-mix.md)），
在 60 fps 的容差里被当成"可以接受的入场顿挫"；真机是 2.6 倍，而且 `perf` 把它算进
`warpShear` 这个**每帧都有样本**的切片里，均摊后看不出来（均摊 1.62–3.13 ms/帧），
只有逐帧 `帧体` 快照才能看见。

## 4. 修复

**尚未修复**。按 [`design-first-bugfix.mdc`](../../.cursor/rules/design-first-bugfix.mdc) 的判定：

| 步 | 结 论 |
| --- | --- |
| 1 定位设计权威 | `docs/design/warp-vision-filter.md` §2.3（复用 `GalaxyDepartureRig`，方向改船尾，时钟 ×5）+ §5 判据 4（≤1.2 s 内开始） |
| 2 判定覆盖度 | **B 类：设计未覆盖** —— 有行为与时间窗，无成本上限 |
| 3 按判定选路径 | **先补设计**（本节 §9 列候选），再改实现；不得直接在 `startShearDeparture` 里加 `if` 特例 |

候选实现方向（等设计拍板后再选，不要先动手）：

| 方向 | 做法 | 代价 |
| --- | --- | --- |
| P-1 预建 | 在**进入疾驰档之前**（系内超巡 / 跃迁充能期间）的 daemon 线程把模型建好，进档时只挂实体 | 模型驻留内存；要处理"建好了但这次没进档"的回收 |
| P-2 分帧建 | 把建模拆成 N 段，按 `FrameBudgetGate` 每帧只放一段；首次进档时星系模型**先缺** 0.2–0.3 s | 观感：进档瞬间可能短暂看不到船尾星系（设计 §6 未决 1 已在讨论"后方的星系到底看不看得见"） |
| P-3 换更轻的形态 | 疾驰档船尾星系改用 impostor/程序化盘（`galaxyDiskUsesShader` 已有分支） | 观感变更，需 A/B 截图；属 P2 边界，要拍板 |

**不变式**（无论选哪条，修复后必须成立）：

> 进入 / 退出疾驰档的过程中，**不存在单帧 `warpShear` > 8 ms 的帧**，
> 且 `GALAXY-DEPARTURE: 开始 → 模型就绪` 的间隔 ≤ 3 帧预算。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机 `logcat` 时间戳 | 650 ms / 673 ms 两次一致 | `真机已验证` |
| 真机 `perf report raw` | `warpShear` 均摊 1.62–3.13 ms/帧（尖峰被均摊掉） | `真机已验证` |
| 真机 `res status` | 同窗口温度 59.8 °C 峰值、满频 ⇒ 排除降频 | `真机已验证` |
| 修好后的验收 | 待修 | `未验证` |

**未验证的部分**：

- 模拟器上的对应时长（本轮没在模拟器上重跑同一条回落路径）；
- 是否**其它**换档帧（106 / 138 / 143 ms 那三次）也由同一建模造成 ——
  时间戳上它们更早，且 `GALAXY-DEPARTURE: 开始` 只出现两次，说明另有来源
  （`applyExteriorLightGain` 的 2068 天体重着色 / `applySkyProfileOf` 换剖面），**尚未分离**。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

- 真机 + `perf on`，`warp lock` → `lever 1` 升到 `JUMP_SUPERCLUSTER`；
  1. `logcat -s SpaceTraveler | Select-String "GALAXY-DEPARTURE: (开始|模型就绪)"` 的时间差 ≤ 3 帧；
  2. `perf report raw`：`warpShear` 的 **max** ≤ 33 ms（不是均摊）；
  3. `FRAME:` 行中 `帧体` ≥ 100 ms 的条数在整段跃迁里 = 0。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **均摊指标会掩盖一次性尖峰**：`warpShear` 均摊 1.62 ms/帧看起来无害，
   真实形态是"平时 0.05 ms + 进档那帧 191 ms"。只看 `perf report` 的均摊列
   **永远查不到这个 bug** —— 必须同时看 `FRAME: 帧体=` 的单帧快照。
2. **"复用行为"不等于"复用成本"**：设计说"复用 `GalaxyDepartureRig`"，
   实现就照抄了整个 `start()`；但离别收缩是**低频**调用，疾驰档进出是**每次跃迁都发生**。
   复用某个组件时，要问一句"它的初始化成本原来藏在什么频率里"。
3. **设计给了时间窗不等于给了预算**：「≤1.2 s 内开始」这句让 650 ms 合法，
   于是没人会去优化它。凡是有"入场动画 / 瞬时特效"的地方，时间窗与**单帧成本上限**要成对写。

**如果只能留一句**：跃迁性能只看 `perf report` 的均摊列会漏掉换档尖峰，
必须同时抓 `FRAME: 帧体=` 的逐帧快照。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 真机 | `warp lock` + `lever 1` 升档进疾驰档 | —（首次） | — |

## 9. 未决 / 边界

- **需要补的设计条文**（按 [`design-change-report.mdc`](../../.cursor/rules/design-change-report.mdc) 走 `docs/changes/`）：
  疾驰档入场的**建模成本上限**取多少？建议与遮罩同一口径：单帧 ≤ 8 ms；
  并明确"预建时机"与"预建失败/未就绪时退化为什么"。
- 106 / 138 / 143 ms 那三次换档帧**来源未分离**：可能是 `setDeepSkyBrightness`（2068 天体重着色）
  或 `applySkyProfileOf`（换剖面 + 撤天球）。要单独加切片再测，不要与本节混为一谈。
- 本记录**不包含**"后方的星系到底该不该看得见"这类观感判断（见设计 §6 未决 1）。
