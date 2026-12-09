# 交接：下一轮先做 HUD 眼手协同调试，再做飞行控制组件抓握

- 日期：2026-12-08 23:48
- 触发：开发人员要求「重新整理项目，交接会话」，并定下一轮顺序：
  > 「下一轮会话首要目的是完成对玩家 hud 手眼交互的调试，积累数据总结手眼交互开发经验，
  > 然后完成飞行控制组件的即时/自锁定抓握的开发调试。这两项完成后再处理其他需求」
- 本轮性质：**只整理文档、只定顺序**。不改代码、不装包、不碰真机。
- 下一轮入口（**先读这三份**）：
  1. 本文件
  2. [`requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md`](../requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md)
     —— 施工清单 + Gate H / Gate C + **待开发 / 待修正文档位置总表**（§3）
  3. [`design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md)
     —— 眼手协同的采集铁律、M1–M6 指标、E1–E9 经验、实验记录

---

## 1. 变更内容（本轮只动文档）

| 路径 | 改了什么 | 为什么 |
| --- | --- | --- |
| `docs/requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md` | **新建**：Phase H（H1–H10）→ Gate H → Phase C（C1–C10）→ Gate C → Phase X；§3 待开发 / 待修正文档位置总表 | 开发人员要求"交接注明待开发、待修正的需求/设计文档位置"，并强调顺序 |
| `docs/design/hand-eye-interaction-lessons.md` | **新建**：两条链路不许混、同刻同文件的采集铁律、M1–M6 指标、已知失败形态、E1–E9 经验、实验记录表 | 开发人员要求"积累数据总结手眼交互开发经验"；BUG-0307 已 3 次复现，需要一个长期台账 |
| `docs/requirements/notes-2026-12-08.md` | 追加 **§19**：S6–S8（顺序与口径）、A1–A5（经验文档 / 门槛指标化 / 前置闸 / 待开发总表） | 「整理项目」产出 |
| `docs/requirements/user-messages-and-decisions-2026-12-08.md` | 追加 **C-8 原话**、**D32 决策**；D30 标"已拍板保留单焦点"；§6 路径台账补本轮新文档 | 原话台账是需求真值，新决策必须落进去 |
| `docs/requirements/index.md` | 已定表 **+1 行**（下一轮顺序 + 经验文档 + 施工清单） | 让下一个会话从索引就能找到入口 |
| `docs/design/interaction-standard.md` | §2.3 / §2.4 各加一条"经验与数据台账"指针 | 防止 H2 / H3 的判据只活在任务表里 |
| `docs/design/grab-interaction.md` | §4.3 / §5 各加一条"Phase C 施工清单"指针 | 同上 |
| `docs/bugs/BUG-0307-hud4-tap-lands-one-row-low.md` | 新增 **§10**：下一轮首要目标、H1–H10 映射、必须补的两条纯函数锁 | 3 次复现的缺陷必须有明确的下一轮动作 |
| `docs/bugs/README.md` | BUG-0307 状态行补"下一轮首要" | 索引与记录同步 |
| `docs/requirements/tasks-2026-12-08-interaction-and-grab.md` | §9 增加"执行顺序改由 2026-12-09 任务表排定"的说明 | 防止两份任务表各自排期 |
| `docs/handover/handoff-2026-12-08-interaction-regression-and-debug-hand.md` | 顶部加横幅：下一轮入口已换成本文件 | 旧交接写着"优先用 §9.1"，会与新顺序打架 |

**没有改**：任何 `.kt`、`AndroidManifest`、构建脚本、资源；没有安装包；没有 adb 命令。

---

## 2. 开发总结（只写做过的）

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/index/build_index.py --check` | 退出码 **0**（无新增代码符号；文档改动不影响索引一致性） | 本机已验证 |
| 文档交叉核对 | 任务表 §3 的每条"现状"都能指到代码路径或缺陷记录；未新增未验证的结论 | 文档审查 |
| 代码 / 单测 / 构建 | **本轮未跑**（无代码改动） | 不适用 |
| 真机 | **本轮未碰**（无授权） | 不适用 |

> 上一轮的真机结论仍然有效，但**只是上一轮的**：四屏平台命中 `处理=true`（真机已验证）、
> hud-4 点击偏低与悬停断续（真机已验证，BUG-0307）、抓握 0 命中与合成手污染
> （真机已验证，BUG-0305 / 0323）。本轮没有复验任何一条。

---

## 3. 未完成工作（按硬顺序，不许跳）

### 3.1 前置闸（两阶段共用，先做）

| # | 事项 | 前置 / 判据 | 文档 |
| --- | --- | --- | --- |
| P-0 | **真机授权**（每轮一句明确"开始真机调试"） | 没有就只做 JVM / 模拟器可验部分 | `.cursor/rules/real-device-debug-gate.mdc` |
| P-1 | `cabin hand off` 并确认日志"调试手已关闭" | 每轮开工第一件事 | [BUG-0323](../bugs/BUG-0323-cabin-debug-hand-sticky-override.md) |
| P-2 | 调试手 **TTL / 让位 / 显式授权** | 合成手曾压过真手 78 条注入；不修则手眼与抓握读数都不可信 | 同上；任务表 §3.2 已标"例外：前置闸" |
| P-3 | `adb -s <目标>` 显式指定 | 可能同时有 USB / `IP:8020` / `emulator-5554` | `docs/testing/real-device-debugging.md` |

### 3.2 Phase H：HUD 眼手协同调试（**首要**）

任务条目：任务表 §1 的 **H1–H10**；门槛：**Gate H**（M1–M6）。

最短路径（若时间紧，至少做完这四件再谈达标）：

1. **H1** 统一读数一行（眼位 / 眼球方向 / HUD 眼位 / 头位 / 头向 / 悬停行 / 平台实体 / `uv` / kind）；
2. **H2** 先取证"眼追起点 / HUD 眼位是否同源"，再二选一（默认候选：射线起点取 HUD 眼位、只借眼追方向）；
3. **H3** 方向滤波（≥5 帧）+ 帧间夹角 > 12° 退回头朝向；
4. **H4** 实建 hud-4 的 16 个格实体（2 列 × 8 行；`HudRowEntities.nameOf` 已就绪，只差建实体 + 挂组件）。

必须同时量的指标：

| 指标 | 基线 | 目标 |
| --- | --- | --- |
| M1 跨行率 | 未逐次记（人眼报"偏低"） | ≤ 1/10，连续两轮 |
| M2 眼追 vs 手柄 `uv.v` 差 | **从未做** | ≤ 0.5 格 |
| M3 悬停跳动率 | 眼向相邻夹角 20.7°/28.3°/31.1°（≈1.35 s 间隔） | ≤ 1 次/秒 |
| M4 22 s 自动收起 | **5 次 / 22 s**（22:03:33–22:03:55） | 0 次 |
| M5 / M6 延迟 | 未测 | 100 ms / 50 ms（p95） |

产物：经验文档 §6 当轮行 + §5 新 E 条目 + `BUG-0307` 档位更新。
**不通过 Gate H 不许开 Phase C。**

### 3.3 Phase C：飞行控制组件（座舱三件套）即时 / 自锁定抓握

任务条目：任务表 §2 的 **C1–C10**；门槛：**Gate C**（§2.1 九项读数）。

必须覆盖：

| 类别 | 具体 | 判据 |
| --- | --- | --- |
| 即时 · 摇杆 | 右移右偏航 / 前推低头 / 后拉抬头 / 满舵 0.062 m / **松拳当帧回 0** | 每项一行日志 |
| 即时 · 推杆 | 前推加速 / 后拉减速 / 行程 0.070 m / **松手停位** | 同上 |
| 自锁定 · 底座 | 3 s 进度 0→100% / 换部位清零 / 搬整件不跳 / 跟手腕 1° / 存档 | `cockpit status` 的 `抓握= / 语义= / 目标= / 进度=` |
| 自锁定 · 仪表台 | 3 s + 整件 + 两端 0.23 m 可抓 | 同上 |
| **R15 即时优先** | 手横跨杆 + 底座 ⇒ `目标=杆`，底座进度恒 0；补纯函数 `grabPartPriority` | 纯函数锁 4 例 |
| 壳判据 | 杆 / 底座 6 方位贴面能抓、壳外 2 cm 不抓；日志 `gap=` | 每方位一行 |

**关键风险**：平板抓握判据被换壳缩到 **6.5 cm**（`0.055 + 0.010`，[BUG-0320](../bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md)）；
座舱杆是胶囊（半径 0.030），真人手掌尺度下可能同样偏紧。**先用 `gap` 读数判断，不要直接改 `HAND_RADIUS_M`。**

### 3.4 Phase X：两项都过闸之后

| 顺序 | 事项 | 文档 |
| --- | --- | --- |
| 1 | **R16 双手规则**（同件可双手 / 后抓者接管；已拍板按原话改） | `design/grab-interaction.md` §4.4；任务表 §9 R16；`changes/2026-12-08-record-player-scope-decisions.md` §2.4 |
| 2 | BUG-0321 剑指迟滞 / BUG-0322 望远镜仲裁 | 两条缺陷记录 |
| 3 | R18 / R19 星图三条手势 + 平移轮盘 | `design/immersive-star-map.md` §10.1 |
| 4 | 唱片机 O18（舱内点选放大 20 cm + 10 s）与 O1–O10 | `requirements/tasks-2026-12-08-record-player.md` |
| 5 | 其余在册缺陷 | `docs/bugs/README.md` |

### 3.5 待开发 / 待修正文档位置（摘要，完整表见任务表 §3）

| 类别 | 路径 |
| --- | --- |
| **本轮施工清单** | `docs/requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md` |
| **眼手经验/数据** | `docs/design/hand-eye-interaction-lessons.md` |
| 眼手设计口径 | `docs/design/interaction-standard.md` §2.3 / §2.4 |
| 眼手缺陷 | `docs/bugs/BUG-0307-hud4-tap-lands-one-row-low.md`（第 3 次复现） |
| 抓握设计 | `docs/design/grab-interaction.md` §1 / §2.1 / §4.3 / §4.4 / §5 |
| 抓握缺陷 | `docs/bugs/BUG-0320` / `BUG-0305` / `BUG-0304` / `BUG-0323` |
| 抓握变更 | `docs/changes/2026-12-08-cockpit-grab-shells.md` / `-grip-key-unification.md` / `-grab-rotation-follow.md` |
| 需求原话（真值） | `docs/requirements/user-messages-and-decisions-2026-12-08.md`（C-8 / D32） |

---

## 4. 注意事项（踩坑与硬约束）

1. **顺序是硬要求**：Phase H → Gate H → Phase C → Gate C → Phase X。上一轮的教训不是"不想按顺序做"，
   而是**顺序在交接中丢了**：任务表停在 R14、下一轮又没复述，于是出现了"用合成手读数当真人手感"的结论。
2. **同一时刻 = 同一份日志、相邻 ≤ 1 s**。`last-run.log` 与 `host-logcat.log` 的两行读数
   相隔 11 分 29 秒，**不能**当同刻证据（BUG-0307 §8.4 的 0.31 m 就是这样来的）。
3. **`host-logcat.log` 才是 22:16 之后的唯一证据**（217 MB）；0 字节的是 `host-logcat.err.log`。
4. **`cabin hand` 是粘住的**：注入一次一直有效且优先于真手；每轮开工先 `cabin hand off`。
5. **"手贴到 X（3 s 自锁定）" ≠ "抓住"**；`cockpit grab` 调试抓取跳过计时，不能当手感验收。
6. **自锁定 3 s 是用户定的产品值**（`GrabCatalog.SELF_LOCK_SECONDS` 唯一来源），改它要拍板 + `docs/changes/`。
7. **不许只改 `HAND_RADIUS_M`** 修抓握距离（会连带改所有物件）；薄板类按 BUG-0320 §4 建议 A 单独外扩。
8. **点击落点只认平台**：`targetEntity` 优先；自算悬停射线只做高亮。用悬停行判落点即错。
9. **hud-4 双列版式会放大角误差**：版式与偏差必须同轮验收（BUG-0307 §9）。
10. **眼追不可用时不要假装能测**：`EyeRaySource` 返回 `null` 会退回头朝向，读起来"能用"，
    实际是头朝向在跟。每轮先打一次眼追状态。
11. **索引结账**：下一轮只要新增/改名 `.kt`，收尾必须跑 `python tools/index/build_index.py --check` 到退出码 0。
12. **真机是独占资源**：授权按轮；说停立刻停（先收日志、断无线、还原 USB、给日志绝对路径）。

---

## 5. 不要做

- ❌ 跳过 Gate H 先做抓握（本轮的核心教训）
- ❌ 用模拟器读数填真机结论（眼手精度、抓握手感、3 s 计时都属真机）
- ❌ 用自算悬停射线判定"点了哪一行"
- ❌ 只改 `HAND_RADIUS_M`、或把 1 cm 壳外扩量写进手半径
- ❌ 用 `cockpit grab` 代替真人握拳验收
- ❌ 未 `cabin hand off` 就采信任何手部读数
- ❌ 把跨文件、相隔数分钟的两行读数当"同一时刻"
- ❌ 未拍板就改自锁定 3 s、点击宽容窗、双手语义
- ❌ 未经授权跑 `adb -s <真机>` 的命令
- ❌ 在 Phase H / C 未过闸时，按 R16 / 星图 / 唱片机的旧任务表开工

---

## 6. 交接提示词（给接手会话，逐字可用）

```markdown
# 交接

先理解下面的交接，确认后等待指令。不要开始下一项开发。

## 本轮起点（读这几份就够）
- docs/handover/handoff-2026-12-08-hud-hand-eye-and-cockpit-grab.md（本文件）
- docs/requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md
  —— 施工清单 + Gate H / Gate C + 待开发/待修正文档位置总表（§3）
- docs/design/hand-eye-interaction-lessons.md
  —— 采集铁律、M1–M6 指标、E1–E9 经验、实验记录
- docs/bugs/BUG-0307-hud4-tap-lands-one-row-low.md（§8.4 根因、§10 下一轮动作）
- docs/design/grab-interaction.md §1 / §2.1 / §4.3 / §5
- 班次：真机调试（DEVICE）。**真机授权按轮生效**，上一轮已结束；
  要碰设备必须由开发人员在本轮明确说一句「开始真机调试」。

## 硬顺序（不许跳）
1. **Phase H：HUD 眼手协同（手眼交互）调试** —— 首要目标。
   做完 H1–H10 并通过 Gate H（M1–M6 六项指标）之前，**不许**开 Phase C。
   同时把当轮读数填进经验文档 §6、把新发现写成 §5 的 E 条目。
2. **Phase C：飞行控制组件（座舱三件套）即时 / 自锁定抓握** —— 第二目标。
   覆盖摇杆杆 / 推杆（即时）、摇杆底座 / 推杆底座 / 中央仪表台（自锁定 3 s），
   外加 R15「即时优先于自锁定」；通过 Gate C（§2.1 九项读数）才算完成。
3. Phase X：R16 双手规则、BUG-0321 / 0322、星图 R18 / R19、唱片机 —— 两项过闸后才碰。

## 已完成（文档层）
- 建立两项的施工清单与量化门槛（Gate H / Gate C）；
- 建立眼手协同经验与数据台账（采集铁律 / M1–M6 / E1–E9 / 实验记录）；
- 建立"待开发 / 待修正"文档位置总表（任务表 §3）；
- 用户原话台账补 C-8 与 D32（下一轮顺序）；
- 索引 --check 退出码 0（本轮无代码改动）。

## 未完成（按顺序）
1. 前置闸：本轮真机授权；`cabin hand off`；BUG-0323 的调试手 TTL / 让位（必须在 Phase H 前或同轮修）。
2. Phase H：H1 统一读数一行 → H2 起点同源 → H3 滤波与退化 → H4 实建 16 个格实体 →
   H5 落点唯一静态守卫 → H6 双列版式与偏差同轮验收 → H7 眼追/手柄 A/B → H8 回写数据与经验 →
   H9 眼追状态自检 → H10 自动收起可解释。
   指标：M1 跨行率 ≤1/10、M2 A/B `uv.v` 差 ≤0.5 格、M3 悬停跳动 ≤1 次/秒、
   M4 22 s 自动收起 0 次（基线 5 次）、M5/M6 延迟 100/50 ms。
3. Phase C：C1 真手可信 → C2 壳与 gap 读数（6 方位）→ C3 摇杆即时四向 + 松手回 0 →
   C4 推杆行程 + 停位 → C5/C6 底座与仪表台 3 s 自锁 → C7 R15 即时优先（纯函数锁）→
   C8 跨启动存档 → C9 读数 → C10 记录。
4. Phase X：见任务表 §3.2。

## 验证状态
- 本轮：只改文档；索引 --check 0；未跑单测/构建（无代码改动）；未碰真机。
- 上一轮真机（仍是上一轮结论，本轮未复验）：
  四屏平台命中 处理=true；hud-4 点击偏低 + 悬停断续（BUG-0307 第 3 次复现，
  22 s 自动收起 5 次）；抓握 0 命中（BUG-0305）；合成手污染 78 条（BUG-0323）；
  舷窗玻璃/外框与平板（合成手）抓住；星图桌 / 传送门 / 唱片机未验。
- 从未做过：眼追 vs 手柄的同按钮 A/B（M2）；抓握 3 s 自锁的真机完整计时。

## 踩坑与注意事项
- 同一时刻 = 同一份日志、相邻 ≤1 s；跨文件相隔 11 分 29 秒的 0.31 m 不能当同刻证据。
- host-logcat.log 才是 22:16 之后的证据（217 MB）；0 字节的是 .err.log。
- cabin hand 注入是粘住的、优先于真手；不关闭就开始测 = 数据全废。
- 判据被换壳缩到 6.5 cm（0.055+0.010）；座舱杆/底座先用 gap 读数判断，不要直接改 HAND_RADIUS_M。
- 自锁定 3 s 是产品值（GrabCatalog.SELF_LOCK_SECONDS），改它要拍板 + docs/changes/。
- 点击落点只认平台 targetEntity；悬停射线只做反馈。
- hud-4 双列版式会放大角误差，版式与偏差同轮验收。
- 真机三路可能同时在线，adb 必须 -s；调试指令走 tools\debug\send-command.ps1。
- 需求有争议时以 docs/requirements/user-messages-and-decisions-2026-12-08.md 的原话为准。

## 不要做
- ❌ 未过 Gate H 就做 Phase C；未过 Gate C 就做 Phase X
- ❌ 用模拟器读数填真机结论
- ❌ 用自算悬停射线判"点了哪一行"
- ❌ 只改 HAND_RADIUS_M 修抓握距离
- ❌ 用 cockpit grab 代替真人握拳验收
- ❌ 未 cabin hand off 就采信手部读数
- ❌ 未授权跑 adb -s <真机>
- ❌ 未拍板改自锁定 3 s、点击宽容窗、双手语义
```

---

## 7. 与其它交接的关系

| 文件 | 关系 |
| --- | --- |
| [`handoff-2026-12-08-interaction-regression-and-debug-hand.md`](handoff-2026-12-08-interaction-regression-and-debug-hand.md) | 上一轮（真机取证 + 四条异常）**过程记录**；其 §9.1 提示词的"下一步顺序"**已被本文件取代**，其余事实仍有效 |
| [`handoff-2026-12-08-record-player.md`](handoff-2026-12-08-record-player.md) | 唱片机线；O1–O18 仍待做，但排在 Phase X |
| [`requirements/user-messages-and-decisions-2026-12-08.md`](../requirements/user-messages-and-decisions-2026-12-08.md) | 原话与决策真值；与本文件冲突时以它为准 |
