# 交接：舱内交互第二轮真机验收（2026-12-08）

- 会话主题：真机验收抓握 / hud-4 / 望远镜支架屏；只整理需求与缺陷，**不改代码**
- 设备：PICO Space Pro（局域网 ADB 8020，设备已断开，USB 模式已还原）
- 证据目录：`E:\pico\SpaceTraveler\artifacts\device-logs\20261208-024302-grab-accept`
  （`host-logcat.log` / `device-log-combined.log` / `device-final-snapshot.log` / `device\`）
- 本会话代码改动：**无**（`app/` 下 0 行改动；只有 `docs/`）

---

## 1. 变更内容

本会话**没有改产品代码**。变更全部是文档（需求 / 设计 / 缺陷 / 索引）：

| 文档 | 动作 |
| --- | --- |
| [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) | 新建：本轮 5 条反馈 → D1–D3 / R10–R13，含状态与落点 |
| [`requirements/tasks-2026-12-08-interaction-and-grab.md`](../requirements/tasks-2026-12-08-interaction-and-grab.md) | 更新 §1 状态（R1.1 / R5.2–R5.6 / R7 / R8 / R9）+ 新增 §6 真机读数表 + §7 新需求 |
| [`changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md`](../changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md) | 新建：hud-4 双列 / 包围盒虚影 / 沉浸星图立方体 / 星图贴墙落地 / 驾驶组件跟手 的口径与理由 |
| [`changes/README.md`](../changes/README.md) | 索引加一行 |
| [`design/navigation-hud.md`](../design/navigation-hud.md) | §5.3 加「2026-12-08 改版（已决定未做）」 |
| [`design/grab-interaction.md`](../design/grab-interaction.md) | §7 第 5 条改为"真机未通过"，新增 §7.1 验收结论 |
| [`bugs/BUG-0305`](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md) | 新建：抓握一次也没进入命中判定 |
| [`bugs/BUG-0306`](../bugs/BUG-0306-telescope-panel-frozen-blank-plate.md) | 新建：望远镜支架屏空白板（性能降级改画面） |
| [`bugs/BUG-0307`](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) | 新建：hud-4 眼追点击落点偏低 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加 3 行；补「BUG-0301..0304 无记录」的编号缺口说明 |
| [`requirements/index.md`](../requirements/index.md) | 已定表加一行指针 |

---

## 2. 开发总结（真机到底验了什么）

**已实测通过（真机）**

- 四屏 HUD 接平台命中：`SPATIAL-INPUT: 平台点击(GAZE_PINCH) … 面=hud.deck.panel 处理=true`（≥5 次），
  点击真的改变了 hud-4 的物品状态（`HUD-4: 星图 → 布置`、`天文望远镜 → 放出` 等）。
- 剑指下滑显示 / 上滑隐藏 HUD（上一轮已验，本轮继续成立）。
- 导航球准星解耦：`hud hide` 后 `nav status` 仍 `线条=开（默认）`。
- 握拳识别：右手 17 次 / 左手 6 次 `握拳开始（抓握）` 边沿日志。
- 性能健康：`85.7 fps`、帧体均 `8.6 ms`、GPU 66.1%、CPU 16.9%（8 核）、PSS 421 MB。

**已实测失败（真机）**

1. **抓握全链路 0 命中**：四个抓握适配器一条"手贴到 / 抓住"都没有；
   状态机全程 `IDLE`。→ [BUG-0305](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md)
2. **hud-4 眼追落点偏低**：`uv → 行` 映射已被两条日志证明正确，偏差在落点本身（约一行）。→
   [BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)
3. **望远镜支架屏空白板**：`目镜 距离=1.737m` + `支架屏 层=c1s0m1r1u0`
   ⇒ 2026-12-07 的 `TelescopeVisibilityGate` 在 `COVERED` 档把星场层关掉。→
   [BUG-0306](../bugs/BUG-0306-telescope-panel-frozen-blank-plate.md)

**未验证 / 不可验**

- 手柄握持键路径（本轮没有手柄事件）。
- 星图桌抓握（沉浸星图模式下白桌未建）、传送门门框抓握（`DEBUG_CABIN_DOOR = false`）。
- 抓握 3 s 自锁手感（从未进入 `CHARGING`）。
- 星图贴墙 / 落地两条形态（R12）：**代码已实现并 JVM 验过 `immersiveCubeCenterM`，真机形态未验**。
- R10 / R11 / R13 三条新设计：**2026-12-08 自主迭代轮已实现**（双列 hud-4 / 包围盒虚影 / 驾驶组件跟手 0.20 m），
  均有 JVM 用例，真机手感未验；R12 的贴墙 / 落地也一样。

**索引校验**：本会话结束时跑 `python tools/index/build_index.py --check`，退出码与结论见 §5。

---

## 3. 未完成工作（按建议顺序，交给下一个会话）

| 序 | 事项 | 前置条件 | 为什么排这里 |
| --- | --- | --- | --- |
| 1 | **抓握坐标口径取证**：打一条"掌心 / 眼位 / 各候选部位中心"的限频日志，判定关节坐标是不是 Stage 米 | 需要真机 + 开发人员批准开始真机调试 | 四个适配器全哑只可能共享输入出错；这一步能一次排除 3 个假设 |
| 2 | 按 1 的结论修 `HandPoseSource`（坐标空间）或掌心/容差（`TabletGrab` / `PortholeGrabGeometry`） | 1 的读数 | 抓握是 R5.2–R5.6 的前置，也是"手真的够到"的唯一通路 |
| 3 | **hud-4 双列改版**（每列 8 格、无状态文字、颜色表状态） | 无 | 用户明确要求；与 4 必须一起验收 |
| 4 | **hud-4 落点偏低**：眼追 vs 手柄射线 A/B，先量再改 | 3 落地后一起测（格高变矮更敏感） | 决定是修眼位还是修碰撞盒 |
| 5 | **放出虚影改包围盒**（12 条棱）+ 沉浸星图虚影用 `cubeEdgeM` | 无 | 用户明确要求；改动集中在 `SummonGhostRig` |
| 6 | **星图贴墙 / 落地两条形态真机验收** | 5 的虚影形态正确 | 代码已有 `WALL` / `FLOOR` 分支，缺的是验收 |
| 7 | **驾驶组件跟手放置**（右手前方 0.20 m、捏指确认） | 1 / 2 的结论（要手位可信） | 手位口径没定之前做跟手＝把错误坐标做成交互 |
| 8 | **望远镜支架屏**：只停取样、不改画面（撤 `setPreviewFrozen` / `setFrozenCover` 的画面改写） | 开发人员裁决"是否保留降级" | 这是本轮唯一"无需求异常改动"，用户明确不满 |
| 9 | ~~补建 / 改号 `BUG-0301..0304`~~ | — | **已结清（2026-12-08 自主迭代轮）**：四条均补建并接入 README 两表；`0301` = `0162` 第二次复现，`0162` 次数已改 2 |

---

## 4. 注意事项（踩坑与约束）

1. **不要再用"单测绿 = 真机可用"**：抓握的 JVM 用例两端都是同源构造，永远命中。
   验收必须有一条"**未命中也打**"的日志（BUG-0305 §4 第 4 条）。
2. **`HandPoseSource` 目前原样搬运 SDK 关节 `position`**，没有任何空间换算
   （`avatar/adapter/HandPoseSource.kt:216`）。本项目已有一次"平台给的不是 Stage 米"
   （BUG-0300 是视图像素）；先量再改，不要先调容差。
3. **hud-4 的 `uv → 行` 是对的**（已用两条日志反推）。不要再从"行号映射"入手；
   要量的是"落点本身"。
4. **性能降级只许降"没人看时的工作"，不许改"有人看时的画面"**（BUG-0306 的教训）。
   下一轮做任何降级都要附一张"降级前 / 后画面"的对照，不只是帧耗时。
5. **星图在沉浸模式下没有"白桌"**：`immersiveChartActive = true` 时 `starmap status` 会报
   `还没建（星表=就绪 内容=未接）`，这不是故障；`furniture status` 的 `可抓=[]` 同样不是故障。
6. **门框抓握不可验**：`DEBUG_CABIN_DOOR = false`，产品路径不建矩形门（2026-12-06 起）。
7. 真机收工已完成：`test-session -Action finish` → `wifi-debug -Action stop`
   （设备已断开、USB 模式已还原）。下一轮要说"开始真机调试"才允许再连。

---

## 5. 本轮校验记录

| 项 | 命令 | 结论 |
| --- | --- | --- |
| 单测（本条时点） | 未跑（本会话 0 行代码改动） | — |
| 单测（2026-12-08 自主迭代轮复跑） | `.\gradlew.bat :app:testDebugUnitTest` | **651 套 / 6035 例 / 0 失败 / 1 跳过**（本轮收尾实测） |
| 索引 | `python tools/index/build_index.py --check` | **退出码 0**，输出 `[ok] 索引校验通过`（另有 1 条既有 `[warn]`：`flight/TierTargetKind.kt` 无声明可抽，非本轮引入；自主迭代轮补了 5 个新文件的 `files.md` 探针后仍为 0） |
| 真机日志 | `host-logcat.log`（20261208-024302-grab-accept） | 已读，读数见 §2 |
| 空间截图 | `pico-cli capture screenshot --spatial` | 本轮取过舱内截图（人工看过），未做像素统计 |

> 自主迭代轮的完整校验与变更清单见
> [`handoff-2026-12-08-autonomous-iteration.md`](handoff-2026-12-08-autonomous-iteration.md)。

---

## 6. 下一步的第一步（给接续会话的具体动作）

1. 先读 [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) 与三个 BUG 的 §3 / §4；
2. 申请真机调试授权，只做 BUG-0305 §4 第 1 步（一条限频日志），拿读数后**停下汇报**；
3. 不要顺手改容差、不要顺手回退望远镜降级 —— 两条都需要先有读数 / 拍板。
