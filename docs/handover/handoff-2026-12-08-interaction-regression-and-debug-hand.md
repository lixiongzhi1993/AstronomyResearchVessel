# 交接：五类换壳 + 天体唱片机交互补完 + 首轮真机调试暴露的四条手势异常 2026-12-08

> ⚠️ **下一轮入口已换**（2026-12-08 23:48）：先读
> [`handoff-2026-12-08-hud-hand-eye-and-cockpit-grab.md`](handoff-2026-12-08-hud-hand-eye-and-cockpit-grab.md)
> 与 [`tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md`](../requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md)。
> 开发人员已定新顺序：**先 HUD 眼手协同调试（Gate H）→ 再飞行控制组件即时/自锁定抓握（Gate C）→ 其他**；
> 本文件 §9.1 提示词里的"下一步顺序"**已作废**，其余事实（取证、勘误、四条异常、漏项 M1–M6）仍有效。

- 会话主题：先把 `grab-interaction.md` §2.1 剩下的五类物件换成统一 `GrabShell`、接手天体唱片机的
  手眼交互；然后打通真机 Wi-Fi ADB 做**第一轮由 Agent 自行主持**的验收；用户在 22:04 亲自上手
  报出四条异常；最后按用户指令「记录所有问题 → 整理项目 → 交接会话」收尾。
- 班次：**真机调试（`DEVICE`）**。真机授权**按轮生效**，本轮的授权已随交接结束；
  下一轮要碰设备必须由开发人员**重新说一句**「开始真机调试 / 上真机 / 用真机测一下」。
- 设备：PICO Space Pro（`B3110` / serial `PB3110MGLB140225B` / OS 6.3.0），
  局域网 ADB `192.168.31.124:8020`（本机约定端口 **8020**）。
- 证据：`artifacts/device-logs/last-run.log`（564 242 B / 2 556 行，止于 **22:04:45**，22:04 现场的逐条回执）
  与收工拉回的 `artifacts/device-logs/20261208-213345-grab-shell-5cats-musicbox-interaction/`
  （`device-log-combined.log` 196 419 行，覆盖到 22:44；`host-logcat.log` **217 MB / 1 161 870 行**，
  覆盖 21:33:50–22:46:36；`host-logcat.err.log` 才是 0 字节）。
  **22:14 之后的证据只在 `host-logcat.log` 里**，`last-run.log` 已经结束。
- 本文件只记录过程与状态；缺陷的权威记录在 `docs/bugs/BUG-0320..0323`、`BUG-0305`、`BUG-0307`。

---

## 0.0 审计勘误（2026-12-08 23:20，**先读这节，覆盖下文所有冲突写法**）

> 由两个无历史上下文的审计 agent 只读核对「交接文档/提示词 ↔ 代码/日志」得出，均已复核。
> 本节优先于 §1–§9 的任何相反说法；§9 的 v1 提示词是**历史存档**，复制请改用 §9.1 的 v2。

| # | 原文（错的） | 实际（证据） | 处理 |
| --- | --- | --- | --- |
| E1 | §0/§1.3/§4：`host-logcat.log` **0 字节**、"宿主机日志没产出"、"证据只有 last-run.log" | `host-logcat.log` = 217 147 228 B / 1 161 870 行（21:33:50–22:46:36）；0 字节的是 `host-logcat.err.log`。22:16 的 `CABIN-HAND: 调试手已关闭`、`眼高=1.10m`、`目镜 距离=1.597m` **只在这份文件** | 已改头部；下文凡写"0 字节"一律按 E1 读 |
| E2 | §0-5 / §2.3 / BUG-0307 R4："同一份 last-run.log、同一时段" | `EYE-RAY 起点=(-0.35,1.00,-0.05)` 在 `last-run.log:2550`（22:04:44.141）；`眼高=1.10m 原始=(-0.04,1.10,-0.08)` 在 `host-logcat.log:753334`（22:16:13.423）。**跨文件、相隔 11 分 29 秒**；0.31 m ⇒ 19° 的算式本身成立 | 证据表两行各带自己的文件与时刻，不许再写"同一时段" |
| E3 | §1.3 / §4 / §9："连发 **156 条** cabin hand" | `DEBUG-CMD: 收到「cabin hand` **78 行**（21:56:52–22:04:42），`执行` 78 行；156 是把两种行都数了。中位间隔 1.67 s、最长停 128 s（不是"约 1 条/秒"） | 写 78 条；`bugs/README.md` 同步改 |
| E4 | §1.3 / BUG-0322 §5：`cabin hand off` 与 `telescope status` 在 **22:14** | 两条回执都在 **22:16:13**（`host-logcat.log:753322` / `:753365`）；22:14 没有任何 DEBUG-CMD 行 | 一律 22:16 |
| E5 | BUG-0322 的"正证"："22:04 出现手贴到支架 ⇒ 命中的那一刻眼距必 ≤1.2 m（ACTIVE）" | 那条 `TELESCOPE-GRAB: 手贴到支架` 来自 `tablet/CabinTelescopeGrab.kt:123` 的**另一条链路**（只受 `hudDeployedItems` 门控，不经 `TelescopeVisibilityGate`）⇒ **不能证明镜筒仲裁被进入过**；1.35 m 时镜筒是否被握仍**未验证** | BUG-0322 根因降为"代码路径可解释"，不是"日志已证" |
| E6 | §2.2："HUD 命中的『窗口A 行0』（35 行 HUD 命中）" | `HUD 自动收起（视线离开 5 s）` 35 行；`HUD 平台点击` 5 行、`HUD 落点读数` 5 行且**全部 `行实体=—`**（一次都没解析出行）；全文没有"窗口A 行0" | 改读法：35 是自动收起次数；落点行实体全部未解析 |
| E7 | BUG-0320 §1："日志里一次 `抓住平板` 都没有" | 全文件有 3 条（`last-run.log:14/34/54`，21:56:52–57，合成手）；**22:04 用户实测段内**才是 0 条 | 改成"实测段 0 条；全文件 3 条（合成手）" |
| E8 | §0-2 / §4-10：`GRASP_SLACK_M = 0.040`（像现存常量） | 该常量**已随换壳删除**（`app/src/main/java` 0 命中）；现为形参 `graspSlackM`，默认 `GRAB_SHELL_SLACK_M=0.010`（`GrabShell.kt:19`）⇒ 6.5 cm。9.5 cm 只是历史口径 | 写"旧常量已删除" |
| E9 | §0-3 / §3.3：剑指"真机读数 2.41–3.73"、"保持阈值 2.30 在 2.41–2.45 之下" | 2.41 是**无名指**的腕距比；`swordOf` 只吃食指+中指（样本 ≥3.55，阈值 2.60 并不紧）；BUG-0321 §4 建议的保持阈值是 **1.90 / `!= CURLED`** | §3.3 改 1.90；§0-3 改"掉出去的是 `indexPose/middlePose`、并拢、折指字段抖" |
| E10 | §0-4 / §3.4："**默认布局**眼到目镜 1.35–1.60 m ⇒ 正常站位永远抓不到" | 代码里没有"默认装配距离"常量（`DEFAULT_EYE_HEIGHT_M=1.600` 是眼高默认值、`EYECUP_TOP_AT_UNIT_M=1.602` 是眼杯顶）；本轮 5 次实测 1.350 / 1.380 / 1.426 / 1.597 / 1.740 m，装配根 `(-1.842,0,0.472)`、缩放被 `MIN_SCALE` 夹在 0.79 | 改成"本轮实测 1.35–1.75 m"，"永远"改"本轮站位下" |
| E11 | §3.4 / BUG-0322 §3：早退 `return` 在 **327** 行、仲裁 319–339 | 早退块 **326–336**，`return wrote` 在 **335**，`// ---- ① 握持仲裁` 在 **338**，`perfTrace` 在 **340** | 改行号 |
| E12 | §3.4：`PortholeEditorHost` **5332–5336** | 实际 **5330–5336**，`positionM = wrist.positionM` 在 **5333**（`HandFrame.palmM` 存在，改法仍成立） | 改 5330–5336 |
| E13 | §2.2："望远镜支架 … `真机已验证`"；四条异常"**全部**复现" | 支架那条只证明"1.35 m > FREEZE 1.20"，没证明"握持被跳过"；BUG-0320/0322 状态是「观察中（未修为）」。四条异常的现象全部有日志，但**根因**不是全部被日志证实 | 档位改成"读数已验证 / 根因部分未验证" |
| E14 | §8："应用相关 **7 336** 行"、"`adb devices` 只剩 …"、"BUILD SUCCESSFUL in 1s" | 7 336 口径不明（含 `SpaceTraveler` 7 190 行、含 pid 26 843 7 918 行）；设备与构建读数**本轮审计未复跑**（真机闸门未授权） | 写清口径；设备/构建读数标"未复验" |

### 0.0.1 审计还发现：上一轮交接写了、本轮交接**整段漏掉**的六件事

> 这六条是"需求丢失"的真正断点，下一轮必须当成正式任务做（已补进任务表）。

| # | 漏掉的项 | 口径出处 | 现在的状态 |
| --- | --- | --- | --- |
| M1 | **建议 3：即时抓握优先于自锁定**（手横跨两区时） | `grab-interaction.md` §4.3；原话 A-7 建议3 | **未实现**：`CockpitFixtureGrab.hitFixture` 取"最近"（`:570-583`），`GrabCatalog` 顺序表无调用方 |
| M2 | **建议 4：双手规则**（双手都能抓 / 单手只抓一件 / 同件可双手 / 无双手语义时后抓者接管） | `grab-interaction.md` §4.4；原话 A-7 建议4 | **实现与原话相反**：`HandOwnership` 先到者锁定 + 全局单控制手。**已拍板按原话改**（2026-12-08 23:5x） |
| M3 | **建议 5 + A-8：交互源开关**（眼手协同为唯一开放源） | `interaction-standard.md` §2.4 | **代码已实现**（`HoverRaySource` + `InputSourceSwitch`），**文档状态列仍写"未实施"** |
| M4 | **星图三条**（食指触碰选中 / 双手拉伸挤压 / 单手抓握平移） | `immersive-star-map.md` §10.1；原话 A-7 需求重提 | **未实现**：输入仍来自手柄 `currentHandPoses()`（`PortholeEditorHost.kt:19021`） |
| M5 | **星图 HUD 平移面板改轮盘** | `immersive-star-map.md:418-429`；原话 A-7 问题2b | **未实现且无任务** |
| M6 | **唱片机：舱内手指点选天体 → 放大 20 cm + 10 s**（`O18`）；**多颗可同时放大** | 原话 B-1 #6 / 尾段 | `O18` **未实现、已登记**；「多颗同时放大」**已拍板不做**（保留唯一焦点）。另三处改口径（立即缩回 / 唯一焦点 / 应用内列表）已确认保留 |

---

## 0. 先读这 8 条（新会话 5 分钟内必须建立的口径）

| # | 口径 | 一句话 |
| --- | --- | --- |
| 1 | **`cabin hand` 会顶掉真手** | `CabinHandProbe` 没有 TTL，`PortholeEditorHost` 里合成手**无条件优先**于真实手部。任何真机复测前第一条命令必须是 `cabin hand off`（本轮就是这么被污染的，[BUG-0323](../bugs/BUG-0323-cabin-debug-hand-sticky-override.md)） |
| 2 | **抓握判据现在是 6.5 cm，不是 9.5 cm** | 换壳把平板的 `GRASP_SLACK_M=0.040` 换成了统一的 `GRAB_SHELL_SLACK_M=0.010` ⇒ 可达距离 9.5 → 6.5 cm。这就是用户说的"平板抓握区域判定不准"（[BUG-0320](../bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md)）。**壳几何是对的，容差被砍了** |
| 3 | **剑指没有迟滞** | `swordOf` 进 / 出用同一个 `2.60`；真机读数在 2.41–3.73 之间抖 ⇒ 每 0.13–0.41 s 退出一次剑指，而 `SwordFingerSwipeDetector` 的宽限只有 0.12 s ⇒ 轨迹缓冲永远攒满不了（[BUG-0321](../bugs/BUG-0321-sword-gesture-flaps-out-before-swipe.md)） |
| 4 | **望远镜的冻结档把交互一起冻掉了** | `TelescopeAssemblyRig.update` 在 `!allowsCapture && gripFree` 时**先 return**，握持仲裁在其后；`FREEZE_M=1.20 m`，默认布局眼到目镜 1.35–1.60 m ⇒ 正常站位永远抓不到（[BUG-0322](../bugs/BUG-0322-telescope-grip-skipped-when-eye-far.md)） |
| 5 | **HUD 是两条独立链路** | 平台 `SpatialTapValue` 给的落点（判"点了哪一行"）与我们自算的 `EYE-RAY` 悬停射线（只该做高亮）**不同源**：本轮实测起点相差 0.31 m 横向 ⇒ 约 19° 角误差（[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) §8.4 R4） |
| 6 | **眼追方向确实在抖** | 相邻读数（约 1.35 s 间隔）夹角 20.7° / 28.3° / 31.1°，起点同时在漂（§8.4 R5）。"不点击也不灵敏"的直接原因就是悬停本身断续 |
| 7 | **抓握键 = 握拳，不是捏合** | 捏合归平台（点击 / 拖动）；握拳归我们的抓握体积。剑指是**第三种**手势，只服务划动类操作 |
| 8 | **`手贴到 X（握拳 3 s 自锁定）` ≠ 抓住** | 外框 / 支架是自锁定部位：贴住 3 s 才抓；玻璃 / 平板 / 镜筒是即时抓握，当帧生效。日志上别把"贴到"读成"抓住" |

---

## 1. 变更内容

### 1.1 代码：五类物件换 1 cm 抓握壳（本会话第 1 项任务）

| # | 物件 | 旧判据 | 新判据 | 文件 |
| --- | --- | --- | --- | --- |
| 1 | 平板 | 薄 OBB 正面距离场 + 4 cm 吸附带 | 薄盒 `(0.312, 0.216, 0.006)` 整体外扩 1 cm，正反 + 四边同权 | `tablet/TabletGrab.kt`（`shellOf` / `surfaceGapM`） |
| 2 | 望远镜 | 三处各自手调"水平距离 + 高度区间" | 镜筒胶囊 + 支架屏 OBB + 支架圆柱，统一 `REACH_M=0.065` | `telescope/TelescopeGrabShells.kt` |
| 3 | 舷窗 | 整块当一片抓 | 玻璃薄 OBB（沿墙）+ 外框 4 段 OBB 的 `Compound`，窗心为空 | `window/render/PortholeGrabGeometry.kt` |
| 4 | 星图桌 | 球近似 | 圆柱（桌面圆盘 + 立柱） | `starmap/StarMapTableShell.kt`、`starmap/adapter/StarMapTableGrab.kt` |
| 5 | 传送门 | 整框一个包围球 | 2 立柱 OBB + 1 横梁 OBB，门洞为空 | `portal/PortalFrameShell.kt`、`portal/adapter/PortalFrameGrab.kt` |

统一口径：`GrabShell.gapM(handM) ≤ GRAB_HAND_RADIUS_M (0.055) + GRAB_SHELL_SLACK_M (0.010) = 0.065`；
壳跟着部件姿态转（`GrabShell.rotatedBy`），所以自锁定部位转过 90° 之后仍然"看得见的才抓得到"。
设计口径在 [`design/grab-interaction.md`](../design/grab-interaction.md) §2.1，变更报告在
[`changes/2026-12-08-grab-shell-envelopes-and-record-player-interaction.md`](../changes/2026-12-08-grab-shell-envelopes-and-record-player-interaction.md)。

### 1.2 代码：天体唱片机手眼交互补完（本会话第 2 项任务）

| # | 内容 | 文件 | 状态 |
| --- | --- | --- | --- |
| 1 | 中心乐器**即时抓握**状态机：贴核心球当帧抓住、跟掌心带偏移、1.2 m **球面**夹取、手腕旋转 1° 量化、**姿态只写 `corePivot`**（行星北极仍竖直）、松手不回弹 | `musicbox/grab/InstrumentGrab.kt`（纯函数）+ `musicbox/adapter/MusicBoxSystem.kt`（`feedHand` / `advanceInstrumentGrab`） | 已落地；`InstrumentGrabTest` 9 例；模拟器已验证（读数） |
| 2 | 全息球握拳抓 / 5 cm 脱离换实体材质 / 槽位 0.12 m 放回 / 丢手按松手处理 | `musicbox/adapter/MusicBoxHologramRig.kt`（`placeDetached` / `hideDetached`）+ `MusicBoxSystem.hologramHandGrab` | 已落地；模拟器已验证 |
| 3 | 平板列表眼睛四态 `MusicBoxPreviewState`（`IN_LIBRARY` / `HOLOGRAM` / `TAKEN` / `IN_PLAYER`），必被拒的两态变灰但**仍可点**（点下去给拒因） | `musicbox/adapter/MusicBoxPanelAdapter.kt` | 已落地；图标只靠灰阶区分（未定） |
| 4 | `isInPlayer` 键不匹配修复（`orbits` 键是 `recordId`，旧代码拿天体指纹去查） | `MusicBoxSystem` | 已修 |

未完成的唱片机项（O1–O16）仍在 [`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md)，
本会话**没有推进**它们。

### 1.3 真机取证：本轮实际做了什么

| 时间 | 动作 | 结果 |
| --- | --- | --- |
| 21:35 | `test-session -Action start`（label `grab-shell-5cats-musicbox-interaction`） | session.json 已写；宿主机 logcat 文件 0 字节（未产出内容） |
| 21:56–22:04 | 连发 **156 条** `cabin hand <x> <y> <z> … open/fist` 探抓握壳 | 平板抓住多次（108 行 `TABLET-GRAB`）、舷窗玻璃即时抓 / 外框自锁定（23 行 `PORTHOLE-GRAB`）、望远镜支架 1 次 `手贴到`；星图桌 / 传送门 / 唱片机 **0 行**（没探到） |
| 21:57–22:04 | `porthole side` / `telescope status` / `hud ray` 等读数 | 舷窗正面 / 背面判定、望远镜档位、HUD 点击落点均已落盘 |
| 22:04 | 用户亲自上手复测 | 报四条异常（见 §2）；此时**调试手仍在位**，真手被顶掉 |
| 22:14 | 发 `cabin hand off` | 回执 `CABIN-HAND: 调试手已关闭（回到真实手部；抓握已松手）`；真手恢复 |

**调试通道怎么发**（下一轮照抄）：

```powershell
# 真机：直接打设备 IP，不走 adb forward
.\tools\debug\send-command.ps1 "cabin hand off" -HostName 192.168.31.124
.\tools\debug\send-command.ps1 "telescope status" -HostName 192.168.31.124
# 本机 adb 不在 PATH：用仓库内那份
docs\emulator\pico-sdk\platform-tools\adb.exe devices
```

### 1.4 文档（本会话收尾产出）

| 文档 | 动作 |
| --- | --- |
| [`bugs/BUG-0320`](../bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md) | 新建：平板判定 9.5 → 6.5 cm（换壳副作用） |
| [`bugs/BUG-0321`](../bugs/BUG-0321-sword-gesture-flaps-out-before-swipe.md) | 新建：剑指无迟滞 + 轨迹宽限太短 |
| [`bugs/BUG-0322`](../bugs/BUG-0322-telescope-grip-skipped-when-eye-far.md) | 新建：望远镜冻结档早退 + 腕 vs 掌心 + 支架壳顶 0.774 m + 默认布局 1.6 m |
| [`bugs/BUG-0323`](../bugs/BUG-0323-cabin-debug-hand-sticky-override.md) | 新建：合成调试手无 TTL、无条件优先于真手（本轮测试污染源） |
| [`bugs/BUG-0305`](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md) | 次数 4 → **5**，追加第 5 行复现历史（换壳后回归），状态退回观察中 |
| [`bugs/BUG-0307`](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) | 次数 2 → **3**，新增 §8.4（R4 起点不同源 / R5 方向抖动 + 自动收起计数） |
| [`bugs/README.md`](../bugs/README.md) | 症状表 +4 行、索引表 +4 行；更新 BUG-0305 / BUG-0307 的次数与状态 |
| [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) | 第五段 §13–§17：R20–R24、已完成代码、缺陷 D9–D12、Agent 改进 |
| 本文件 | 新建 |

---

## 2. 开发总结（只写做过的验证）

### 2.1 代码与单测

| 项 | 结论 | 档位 |
| --- | --- | --- |
| 五类壳 + 唱片机交互的全部单测 | `:app:testDebugUnitTest` **BUILD SUCCESSFUL**（含 `TabletGrabTest` / `TelescopeGrabShellsTest` / `PortholeGrabGeometryTest` / `StarMapTableShellTest` / `PortalFrameShellTest` / `InstrumentGrabTest`）。本轮收尾复核为 `UP-TO-DATE`（即本会话已跑过且通过，不是新改动） | `模拟器已验证`（JVM） |
| 中心乐器抓握读数 | `holding=true` → 中心跟手到 `(0.30, 1.45, -1.60)`；腕 0°→90° ⇒ `pivot` `(0,0,1)→(1,0,0)`；再回 30° ⇒ `(0.50, 0.00, 0.87)`；拉 2 m 停在距原点 **1.199 m**；开掌后 3 s 位姿不回弹 | `模拟器已验证` |
| 全息球抓 / 脱离 | 4 cm 不脱离；10 cm → `全息脱离（≥5cm）-> TAKEN`；松手在槽位 0.12 m 内重新吸附；手在 1 m 外握拳不误抓 | `模拟器已验证` |

### 2.2 真机（22:04 那一轮，全部来自 `last-run.log`）

| 项 | 结论 | 档位 |
| --- | --- | --- |
| 舷窗**玻璃**即时抓握（新薄 OBB） | `PORTHOLE-GRAB: 抓住玻璃 #1（即时抓握，只能沿当前墙面滑动）`，掌心 `(-2.08, 1.38, 0.93)` | `真机已验证`（合成手） |
| 舷窗**外框**自锁定 | `PORTHOLE-GRAB: 手贴到 #1 的外边框（握拳 3 s 自锁定）` → 后续 `抓住 #1 部位=porthole` | `真机已验证`（合成手） |
| 平板抓握（新薄盒壳） | 108 行 `TABLET-GRAB`，多次 `抓住平板（即时抓握）`；但用户真手边缘抓全部落空（见 §2.3） | `真机已验证`（合成手） |
| 望远镜支架 | 只有 1 行 `手贴到支架（握拳 3 s 自锁定）`，发生在 1.35 m 读数之后；1.35 m 期间**没有任何** `TELESCOPE-GRAB` 行 | `真机已验证`（读数） |
| 星图桌 / 传送门 / 唱片机 | **0 行抓握日志** —— 本轮探针没覆盖到，等于**没验** | `未验证` |
| 用户四条异常 | 全部复现；根因逐条定位到代码行（§3） | `真机已验证`（现象）+ 读码确认（根因） |

### 2.3 用户原话与判定

| # | 用户原话 | 判定 | 记录 |
| --- | --- | --- | --- |
| 1 | 「平板抓握区域判定不准，并未覆盖平板模型」 | 判定**缩小了 3 cm**：换壳把薄板吸附带换成 1 cm 外扩；真人指尖触 12 mm 厚板时掌心离玻璃 6–9 cm，6.5 cm 判据要求"掌心贴到玻璃" | BUG-0320 |
| 2 | 「剑指手势失效」 | 分类器无迟滞 + 轨迹宽限 0.12 s 短于抖动 0.24–0.41 s；且整轮测试期间调试手在位，剑指根本不可能出现 | BUG-0321（+ BUG-0323 叠加） |
| 3 | 「其他物体抓握无效」 | **两个独立原因**：① 调试手把真手完全顶掉（舷窗 / 望远镜 / 星图桌 / 传送门全都被同一只静止的合成手影响）；② 望远镜另有冻结档早退 | BUG-0323（主因）+ BUG-0322 |
| 4 | 「玩家 hud 的手眼交互依然不灵敏」 | 旧 bug 第 3 次复现；新增 R4（射线起点与 HUD 眼位差 0.31 m ≈ 19°）/ R5（方向相邻夹角 21°–31°）。**不点击也能复现**：22:03:33–22:03:55 内 `HUD 自动收起（视线离开 5 s）` 连续 5 次 | BUG-0307 §8.4 |

---

## 3. 未完成工作（下一轮按此顺序做）

### 3.0 动手前必须做的两件事

1. **`cabin hand off`**，并确认日志里有 `CABIN-HAND: 调试手已关闭`；否则你测到的全是合成手。
2. 确认装的是**本轮之后的新包**：`dumpsys package com.spacetraveler | findstr lastUpdateTime`
   与 `app\build\outputs\apk` 的 `LastWriteTime` 对照（旧包会让一切结论作废）。

### 3.1 P0：先把"调试输入污染"改成结构性防护（[BUG-0323](../bugs/BUG-0323-cabin-debug-hand-sticky-override.md)）

**这一步优先做**，否则下一轮的任何真机测试都可能再次被污染，而且你会以为"功能坏了"。

| 动作 | 位置 | 判据 |
| --- | --- | --- |
| 给合成手加 TTL（如 30 s 无新注入即自动 `off`，并打一行 `CABIN-HAND: 调试手超时自动关闭`） | `tablet/CabinHandProbe.kt` | 注入后静置 > TTL，日志必须出现自动关闭行；`frames()` 返回 `null` |
| **真手帧到达时合成手让位**（而不是无条件优先） | `tablet/PortholeEditorHost.kt` 里 `cabinHandProbe.frames()` 的分支 | 单测：合成手 + 真手同时有数据 ⇒ 用真手；日志一行 `手部数据源切换 → 真实手` |
| 只有在**显式调试会话**（`cabin hand …` 20 s 内的注入）期间才允许压过真手 | 同上 | 同上 |
| 取证脚本收尾**必须**发 `cabin hand off` | 本会话用的临时循环 | 收尾回执里要有那一行 |

### 3.2 P0：平板抓握判据回到"能抓边缘"（[BUG-0320](../bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md)）

**已给两条方案，推荐 A（小、可量化），B 是更忠实的长期方向（需写修改报告）：**

| 方案 | 做法 | 代价 | 判据 |
| --- | --- | --- | --- |
| **A（推荐）** | 保留 1 cm 壳几何，但给**薄板类**加重物侧外扩到 `0.025–0.035`（总 8.0–9.0 cm；04:45 用 9.5 cm 时真机抓住 6 轮）。只在薄板生效，不动其它壳 | 与"统一 1 cm"口径有偏差 ⇒ 必须写 `docs/changes/` 报告并在 `grab-interaction.md` §2.1 注明"薄板另有补偿，因为手球半径只代表掌宽" | 真机 `TABLET-GRAB 距=7–8.5 cm` 时能抓住；`距>10 cm` 不能抓 |
| B | 把"手"从单个球换成正手**掌心→指尖的胶囊**（用 `HandFrame` 的指尖关节），边缘抓由指尖段判定 | 改动大、影响所有适配器；需先做设计变更报告 | 六方位（正 / 背 / 左 / 右 / 上 / 下）各抓一次全中 |

**不要**只改 `HAND_RADIUS_M`（手侧量）去凑——它同时影响所有物件，会把"够不到"和"太灵敏"混在一起（这是既有教训）。

### 3.3 P0：剑指迟滞 + 轨迹宽限（[BUG-0321](../bugs/BUG-0321-sword-gesture-flaps-out-before-swipe.md)）

| 动作 | 数值建议 | 锁 |
| --- | --- | --- |
| `swordOf` 拆成进入 / 保持两个阈值 | 进入 `2.60`（现状）· 保持 `2.30`（真机蜷指 2.41–2.45 的下界之下） | `SwordHysteresisTest`：读数 2.45 抖动 10 帧，状态必须不变 |
| `SwordFingerSwipeDetector.LOST_GRACE_SECONDS` | `0.12 → 0.45`（覆盖实测最坏 0.41 s 抖动） | 单测：抖 0.4 s 后轨迹仍保留 |
| 加一行"剑指退出原因"日志（哪个阈值掉下去） | — | 真机复现时能直接读 |

### 3.4 P0：望远镜握持仲裁不许被冻结档跳过（[BUG-0322](../bugs/BUG-0322-telescope-grip-skipped-when-eye-far.md)）

| # | 动作 | 位置 |
| --- | --- | --- |
| 1 | 把 `if (!allowsCapture && gripFree) { setProximity; return }` 改成"只冻结取样 / 上屏 / 像面重建，**仍然**进入握持仲裁"（即 `return` 移到仲裁之后，或把冻结逻辑拆成 `freezeCapture()` 而不是 `return`） | `telescope/adapter/TelescopeAssemblyRig.kt` 319–339 |
| 2 | 手部喂入改掌心：`frame.palmM ?: wrist.positionM` | `tablet/PortholeEditorHost.kt` 5332–5336 |
| 3 | 支架壳顶 `0.98 × 0.790 = 0.774 m` → 抬到约 `1.10 m`（按站立手高），或按玩家肩高比例 | `telescope/TelescopeGrabShells.kt` |
| 4 | **需要开发人员拍板**：默认装配根 1.6 m 的布局下，玩家站定不动够不到；是"默认摆到 1.0 m 内"还是"加召回 / 拖近入口" | 设计变更，写 `docs/changes/` |

锁：`TelescopeGripOrderTest`（冻结档 + 未握持 + 手贴镜筒 ⇒ 必须进入仲裁）；`TelescopeHandPoseTest`（喂掌心）。

### 3.5 P1：HUD 手眼（[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) §8.4，已 3 次复现 ⇒ 强制补锁）

1. **同源**：自算悬停射线（`EyeRaySource`）的**起点固定取 HUD 用的眼位**（`head.positionM`），
   只借眼追的**方向**；或反过来把 HUD 摆位切到眼追原点。**二选一，不要两套源**。
2. **稳定化**：眼追方向做中值 / 低通（≥5 帧），帧间夹角 > 12° 时**退回头朝向**并打一行降级日志。
3. 悬停再加"连续 2–3 帧命中同一块才高亮"，避免闪烁。
4. **必须补两条纯函数锁**：`gazeOriginChoice(headEye, eyePose)`（起点选择唯一）、
   `gazeStability(prev, next)`（夹角超阈值即判不稳定）。
5. 复测 A/B：同一按钮分别用平台眼手协同与自算射线点，`uv.v` 差 ≤ 半格高；
   并且**同样 22 秒内不应再出现自动收起**（这是本轮新增的可判定指标）。

### 3.6 P2：本轮没验到的三样（星图桌 / 传送门 / 唱片机）

- 单测只锁形状，真机六方位可达性没量。下一轮真机复测矩阵：
  `平板 / 望远镜三件 / 舷窗玻璃 + 外框 / 星图桌桌面 + 立柱 / 传送门两立柱 + 横梁 / 唱片机核心球`
  各抓一次；每件都记 `距=…cm 判据=…cm`。
- 唱片机手感项仍是 O6（全息 5 cm 阈值是否"一抖就掉"）/ O7（改名对话框空间 IME），需要真人与真机。

### 3.7 与之无关但仍在册

- 唱片机 O1（产品收藏入口）、O2（召唤按钮）、O3（乐器设置落盘）、O5（配方级缓存 62 s → 0.2 s）等，
  见 [`tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md)。

---

## 4. 注意事项（踩坑 / 容易改错的地方）

1. **`cabin hand` 是"粘住的"**：注入一次就一直有效，且优先于真手。本轮 156 条命令把设备留在合成手状态，
   用户 22:04 的测试全部被顶掉——这不是"功能坏了"，是**测试工具坏了**。
   以后凡是要"真人测"，先 `cabin hand off` 并在日志里确认。
2. **`TabletGrab` 的注释是旧口径**：`FAR_FIST_RANGE_M` 的注释写着"判定仍是 `reachM` = 9.5 cm"，
   而实际 `reachM = 0.055 + 0.010 = 6.5 cm`。读代码时以 `reachM` 为准；修 BUG-0320 时顺手把注释改掉。
3. **`手贴到` ≠ `抓住`**：外框 / 支架 / 喇叭类是 **3 s 自锁定**；玻璃 / 平板 / 镜筒是即时。
   验收时务必看 `抓住 …` 那一行。
4. **望远镜 `目镜 距离=` 是到眼杯顶的距离**，不是到装配根。`FREEZE_M=1.20`、`FADED_OUT_M=2.20`，
   带 0.3 s 迟滞（走近立刻 ACTIVE、走远要持续 0.3 s）——A/B 时别把迟滞读成"没生效"。
5. **HUD 点击落点来自平台**：`HUD 平台点击：屏=hud-4 uv=(…)` 是平台给的，行映射已两次反证正确；
   不要因为"看着偏低"就去改 `HudInventoryLayout.rowRect`。要改的是**眼位 / 注视来源**（§3.5）。
6. **设备同一时刻有三路**：`PB3110MGLB140225B`（USB）、`192.168.31.124:8020`（TCP）、`emulator-5554`。
   任何 `adb` 命令**必须显式 `-s`**，否则结论会记到错的设备上。
7. **`adb` 不在 PATH**：用 `docs\emulator\pico-sdk\platform-tools\adb.exe`；
   调试指令走 `tools\debug\send-command.ps1`（默认走 `adb forward tcp:8766`，传 `-HostName` 则直连设备）。
8. **本会话的 host 侧日志是空文件**：`artifacts/device-logs/20261208-213345-…/host-logcat.log` 0 字节；
   证据只有 `artifacts/device-logs/last-run.log`（2 556 行）。不要按旧交接文档的路径去找 160 MB 那种大日志。
9. **`gripFree` 的定义陷阱**：它表示"当前没抓着"。把任何判定写成 `if (!允许 && gripFree) return`，
   都会让"第一次抓"永远进不去——这是 BUG-0322 的形态，改代码时优先检查这类组合。
10. **换壳会顺手改掉容差**：`GRASP_SLACK_M 0.040 → GRAB_SHELL_SLACK_M 0.010` 是**行为变化**，
    不是重构。以后改抓握几何必须同时给"几何覆盖"与"可达性"两条判据（BUG-0320 §7 教训）。

---

## 5. 不要做

- ❌ **不 `cabin hand off` 就开始真机手感测试**（本轮已被污染一次）
- ❌ 把"合成手在模拟器/真机把平板抓起来了"当成"真手抓得起来"
- ❌ 只改 `HAND_RADIUS_M` 去修平板边缘抓握（会连带改掉所有物件）
- ❌ 把平台 `SpatialTapValue` 的落点与自算 `EYE-RAY` 混着判"点了哪一行"
- ❌ 在 `!allowsCapture` 分支里 `return` 掉整段（会顺带关掉交互）
- ❌ 把 `TELESCOPE-GRAB: 手贴到支架` 读成"望远镜抓握已通过"
- ❌ 未授权时跑 `adb -s 192.168.31.124:8020 …`（真机授权按轮，本轮已随交接结束）
- ❌ 把模拟器的帧率 / 耗时数字写成真机结论
- ❌ 本轮继续开发（用户明确要求：整理 + 交接，下一会话再动手）

---

## 6. 下次开工的推荐步骤（真机班次）

```text
1) 读：本文件 §0（8 条口径）→ BUG-0320/0321/0322/0323 → BUG-0307 §8.4
2) 开工口令：等开发人员明确说「开始真机调试」
3) 链路：powershell -File tools\device\wifi-debug.ps1 -Action start
        powershell -File tools\device\test-session.ps1 -Action start -Label <本轮主题>
4) 装包：.\gradlew.bat :app:assembleDebug → adb -s 192.168.31.124:8020 install -r <apk>
5) 先做工，后取证：
   P0  BUG-0323 TTL / 让位（不修这个，后面前提不成立）
   P0  BUG-0320 薄板边缘抓握（方案 A）
   P0  BUG-0321 剑指迟滞 + 宽限
   P0  BUG-0322 冻结档不跳过仲裁 + 掌心喂入 + 支架壳顶
   P1  BUG-0307 R4/R5 同源 + 稳定化 + 两条纯函数锁
6) 每项都要 `.\gradlew.bat :app:testDebugUnitTest` + 新锁；BUG 记录同步次数 / 状态 / 复测清单
7) 收尾：test-session -Action finish → wifi-debug -Action stop → 索引 --check
```

---

## 7. 关键文件速查（下一轮打开就能改）

| 想改什么 | 文件 |
| --- | --- |
| 平板抓握判据 / 薄盒壳 / 补偿余量 | `app/src/main/java/com/spacetraveler/tablet/TabletGrab.kt` |
| 统一抓握壳几何与 1 cm 外扩 | `app/src/main/java/com/spacetraveler/interaction/GrabShell.kt` |
| 望远镜三件壳 / 支架壳顶 | `app/src/main/java/com/spacetraveler/telescope/TelescopeGrabShells.kt` |
| 望远镜帧顺序（冻结档 return） | `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeAssemblyRig.kt`（319–339） |
| 望远镜档位阈值 / 迟滞 | `app/src/main/java/com/spacetraveler/telescope/TelescopeVisibility.kt`（`FREEZE_M=1.20` / `2.20` / 0.3 s） |
| 舷窗玻璃 + 框条壳 | `app/src/main/java/com/spacetraveler/window/render/PortholeGrabGeometry.kt` |
| 星图桌 / 传送门壳 | `app/src/main/java/com/spacetraveler/starmap/StarMapTableShell.kt`、`portal/PortalFrameShell.kt` |
| 合成调试手（TTL / 让位） | `app/src/main/java/com/spacetraveler/tablet/CabinHandProbe.kt` + `PortholeEditorHost.kt` 的手源分支 |
| 手部喂入望远镜（腕 vs 掌心） | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt`（5332–5336） |
| 剑指判据 / 迟滞 | `app/src/main/java/com/spacetraveler/avatar/gesture/HandGestureClassifier.kt`（`swordOf`） |
| 剑指划动检测 | `app/src/main/java/com/spacetraveler/avatar/gesture/SwordFingerSwipe.kt`（`LOST_GRACE_SECONDS`） |
| 自算眼球射线（只该做悬停） | `app/src/main/java/com/spacetraveler/tablet/EyeRaySource.kt` |
| 中心乐器抓握 | `app/src/main/java/com/spacetraveler/musicbox/grab/InstrumentGrab.kt` |
| 唱片机手部总入口 | `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxSystem.kt`（`feedHand` / `advanceInstrumentGrab` / `hologramHandGrab`） |
| 本轮证据日志 | `artifacts/device-logs/last-run.log` |

---

## 8. 本会话末次读数

```text
.\gradlew.bat :app:testDebugUnitTest
BUILD SUCCESSFUL in 1s（36 tasks，UP-TO-DATE —— 本会话已跑过并通过）

.\gradlew.bat :app:assembleDebug
BUILD SUCCESSFUL in 46s（6 executed / 48 up-to-date）—— 收尾复核编译，源码与本轮文档口径一致

设备（**交接时已收工**）:
  powershell -File tools\device\test-session.ps1 -Action finish
    → 合并日志 196 419 行 / 应用相关 7 336 行 / 致命标记 0 / Killed 0
    → 证据目录 artifacts\device-logs\20261208-213345-grab-shell-5cats-musicbox-interaction
       （host-logcat.log · device-log-combined.log · device-final-snapshot.log · device\）
  powershell -File tools\device\wifi-debug.ps1 -Action stop
    → disconnected 192.168.31.124:8020；adbd 已 restarting in USB mode
  adb devices  : PB3110MGLB140225B（USB）+ emulator-5554；无 192.168.31.124:8020
  adb forward  : 空（8766 转发已清）

调试手状态：已 off（22:14 手工关闭），真手恢复
收工前最后一段实时日志（22:44–22:46，真手）:
  TABLET-GRAB: 握拳但未够到 平板：手=(0.23, 0.48, -0.01) 距=75.2cm 判据≤6.5cm
  握拳但场景里没有可抓的家具（登记 2 件 / 可用 0 件）
```

> 那两行的读法：① 用户当时手在膝盖高度（`y=0.48`）、离平板 75 cm，属正常"没伸手"；
> ② 「登记 2 件 / 可用 0 件」是本轮之后才出现的新读数，**未查**——下一轮顺手确认一次
> （可能是座舱三件套没召唤，也可能是家具抓握的可用性判据把两件都过滤了）。

---

## 9. 交接提示词（逐字存档）

> 之前这份提示词**只存在于聊天回复里**，新会话读不到文件就等于丢了。
> 2026-12-08 22:58 起逐字存在本节；复制时整段带走即可，不必重新改写。

```markdown
# 交接

先理解下面的交接，确认后等待指令。不要开始下一项开发。

## 本轮起点（读这几份就够）
- docs/handover/handoff-2026-12-08-interaction-regression-and-debug-hand.md（§0 八条口径 → §3 下一步）
- docs/bugs/BUG-0323 → BUG-0320 → BUG-0321 → BUG-0322 → BUG-0307 §8.4（按这个顺序读）
- docs/changes/2026-12-08-grab-shell-envelopes-and-record-player-interaction.md（本轮换壳与唱片机交互的完整口径）
- 班次：真机调试（DEVICE）。真机授权按轮生效，本轮已随交接结束，要碰设备必须重新给一句「开始真机调试」。

## 已完成
- 五类物件已换统一 1 cm 抓握壳（GrabShell）：平板 tablet/TabletGrab.kt、望远镜 telescope/TelescopeGrabShells.kt、舷窗 window/render/PortholeGrabGeometry.kt（玻璃薄 OBB + 4 段框条）、星图桌 starmap/StarMapTableShell.kt、传送门 portal/PortalFrameShell.kt；判据统一为 0.055 + 0.010 = 0.065 m，壳随部件姿态旋转。
- 天体唱片机手眼交互补完：musicbox/grab/InstrumentGrab.kt（即时抓 / 跟掌 / 1.2 m 球面夹取 / 1° 旋转量化 / 只写 corePivot 保住行星北极竖直 / 松手不回弹），全息球握拳抓 + 5 cm 脱离换实体材质 + 槽位 0.12 m 放回 + IN_PLAYER 互斥，平板列表眼睛四态；顺带修 isInPlayer 键不匹配。
- 首轮真机调试（Agent 自行主持）：打通 8020 链路，用 156 条 cabin hand 探壳——舷窗玻璃即时抓、外框自锁定、平板多次抓住均已复现；随后用户亲自复测报四条异常，全部定位到代码行并建档。
- 缺陷记录：新建 BUG-0320 / 0321 / 0322 / 0323；更新 BUG-0305（次数 5）、BUG-0307（次数 3，新增 §8.4）。需求笔记第五段（§13–§17）与 requirements/index.md 已同步。

## 未完成（按优先级；每条都有前置条件）
P0（不做则下一轮结论不可信）
1. BUG-0323 结构性修复：合成调试手加 TTL（30 s 无注入自动 off + 日志行）；真手帧到达时合成手让位（不再无条件优先）；只在显式注入会话内允许压过真手；取证脚本收尾必须发 cabin hand off。锁：DebugHandTtlTest。
2. BUG-0320 平板边缘抓握：按记录 §4 建议 A，薄板类物体侧外扩 0.025–0.035（总 8.0–9.0 cm），保留壳几何；改口径必须写 docs/changes/ 并回写 grab-interaction.md §2.1。判据：真机 距=7–8.5 cm 能抓、>10 cm 不能抓。
3. BUG-0321 剑指：进入 2.60 / 保持 2.30 双阈值；SwordFingerSwipe 的 LOST_GRACE_SECONDS 0.12 → 0.45；补 SwordHysteresisTest（读数 2.45 抖动 10 帧状态不变）。
4. BUG-0322 望远镜：把 !allowsCapture 的 return 移到握持仲裁之后（冻结只停取样/上屏）；PortholeEditorHost 5332–5336 改喂 frame.palmM ?: wrist；支架壳顶 0.774 → ~1.10 m；「默认装配 1.6 m 够不到」需开发人员拍板（默认摆 1.0 m 内 or 加召回入口），属设计变更。
P1
5. BUG-0307 已 3 次复现 ⇒ 强制补锁：自算悬停射线起点固定取 HUD 的眼位（只借眼追方向），眼追方向中值/低通（≥5 帧）+ 夹角 >12° 退回头朝向；补 gazeOriginChoice / gazeStability 两条纯函数锁；判据含「同样 22 秒内不得再出现 HUD 自动收起」。
P2
6. 本轮没验到的三样：星图桌、传送门、唱片机核心球的真机六方位抓握（0 行抓握日志），要按 matrix 各抓一次并记 距/判据。
7. 唱片机 O1（收藏入口）/ O2（召唤按钮）/ O3（乐器设置落盘）/ O5（配方级缓存 62 s→0.2 s）/ O6 O7（真机手感）仍在 tasks-2026-12-08-record-player.md。
8. 顺手确认一条新读数：「握拳但场景里没有可抓的家具（登记 2 件 / 可用 0 件）」——可能是三件套没召唤，也可能是可用性判据把两件都过滤了（未查）。

## 验证状态
- 已实测（真机 22:04，合成手）：舷窗玻璃即时抓（掌心 (-2.08,1.38,0.93)）、外框自锁定、平板 108 行 TABLET-GRAB 多次抓住、望远镜支架 1 次「手贴到」；1.35 m 期间零 TELESCOPE-GRAB 行。
- 已实测（模拟器/JVM）：InstrumentGrabTest 9 例 + 五套壳测试全绿；中心乐器跟手/1.199 m 夹取/90° 腕转/松手不回弹；全息 4 cm 不脱离、10 cm → TAKEN、0.12 m 放回；本轮收尾 :app:testDebugUnitTest 与 :app:assembleDebug 均 BUILD SUCCESSFUL，索引 --check 退出码 0。
- 未实测：星图桌 / 传送门 / 唱片机核心球抓握；真人手感（1° 量化、5 cm 全息阈值、6.5 cm 争议）；HUD R4/R5 修复后的效果；望远镜任何修复（一行未改）。
- 设备状态：wifi-debug stop 已断 TCP、adbd 已还原 USB；adb devices 只剩 PB3110MGLB140225B（USB）+ emulator-5554；8766 转发已清。

## 踩坑与注意事项
- cabin hand 是粘住的：注入一次就一直有效且优先于真手。任何真人测试前先 cabin hand off，并在日志确认「调试手已关闭」。
- TabletGrab 注释还写着 reachM = 9.5 cm，实际是 6.5 cm（旧口径残留），修 BUG-0320 时顺手改注释。
- 「手贴到 X（握拳 3 s 自锁定）」≠「抓住」；外框/支架是 3 s 自锁定，玻璃/平板/镜筒是即时。
- 望远镜「目镜 距离=」是到眼杯顶，FREEZE_M=1.20 / FADED_OUT_M=2.20，带 0.3 s 迟滞（走近立刻恢复、走远要持续）。
- HUD 落点来自平台（HUD 平台点击 uv=…），行映射已两次反证正确；不要改 HudInventoryLayout.rowRect，要改的是眼位/注视来源。
- 三路设备同时在线（USB / IP:8020 / emulator-5554），任何 adb 必须显式 -s；adb 不在 PATH，用 docs\emulator\pico-sdk\platform-tools\adb.exe；调试指令走 tools\debug\send-command.ps1 -HostName 192.168.31.124（走 adb 时留空）。
- 证据：artifacts/device-logs/last-run.log（2 556 行，命令回执逐条可读，优先引用）；收工合并日志在 artifacts/device-logs/20261208-213345-grab-shell-5cats-musicbox-interaction/device-log-combined.log（196 419 行）；host-logcat.log 是 0 字节，别去找。

## 不要做
- ❌ 不 cabin hand off 就开始真机手感测试
- ❌ 把「合成手把平板抓起来了」当成本轮换壳真机通过
- ❌ 只改 HAND_RADIUS_M 修平板边缘抓握（会连带改所有物件）
- ❌ 把平台 SpatialTapValue 落点与自算 EYE-RAY 混着判「点了哪一行」
- ❌ 在 !allowsCapture 分支里 return 掉整段（会顺带关掉交互）
- ❌ 把 TELESCOPE-GRAB「手贴到支架」读成望远镜抓握已通过
- ❌ 未授权时跑 adb -s 192.168.31.124:8020 的命令（真机授权按轮）
- ❌ 把模拟器的帧率/耗时写成真机结论
- ❌ 本轮继续开发（用户明确：整理 + 交接，下一会话再动手）
```

---

## 9.1 交接提示词 v2（2026-12-08 23:30，修正版；**优先用这份**）

> 与 v1 的差别：① 修正 `host-logcat` / 78 条 / 22:16 / 交叉日志 / 剑指阈值 / 望远镜行号；
> ② 补上 v1 漏掉的 M1–M6（即时优先 / 双手 / 源开关状态 / 星图三条 / 轮盘 / 唱片机两条）；
> ③ 明确"哪些是日志已证、哪些只是代码可解释"。

```markdown
# 交接

先理解下面的交接，确认后等待指令。不要开始下一项开发。

## 本轮起点（读这几份就够）
- docs/handover/handoff-2026-12-08-interaction-regression-and-debug-hand.md
  —— **先读 §0.0 审计勘误与 §0.0.1 漏掉的五件事**，再读 §0 八条口径、§3 下一步
- docs/requirements/user-messages-and-decisions-2026-12-08.md —— 用户原话与决策台账（需求真值）
- docs/bugs/BUG-0323 → BUG-0320 → BUG-0321 → BUG-0322 → BUG-0307 §8.4
- docs/changes/2026-12-08-grab-shell-envelopes-and-record-player-interaction.md
- 班次：真机调试（DEVICE）。真机授权按轮生效，本轮已结束；要碰设备必须重新给一句「开始真机调试」。

## 已完成
- 五类物件换统一 1 cm 抓握壳：tablet/TabletGrab.kt、telescope/TelescopeGrabShells.kt、
  window/render/PortholeGrabGeometry.kt（玻璃薄 OBB + 4 段框条）、starmap/StarMapTableShell.kt、
  portal/PortalFrameShell.kt；判据 0.055 + 0.010 = 0.065 m，壳随部件姿态旋转。
- 天体唱片机手眼交互三件套：musicbox/grab/InstrumentGrab.kt（即时抓 / 跟掌 / 1.2 m 夹取 /
  1° 量化 / 只写 corePivot / 松手不回弹）、全息球握拳抓 + 5 cm 脱离换实体 + 0.12 m 槽位放回 +
  IN_PLAYER 互斥、平板列表眼睛四态；修 isInPlayer 键不匹配。
- 首轮真机调试（Agent 自行主持）：打通 8020，用 **78 条** `cabin hand`（`收到`/`执行` 各 78 行）探壳；
  舷窗玻璃即时抓、外框自锁定、平板 3 次抓住（21:56:5x，合成手）均已复现；用户 22:04 亲自复测报四条异常。
- 新建 BUG-0320/0321/0322/0323；更新 BUG-0305（次数 5）、BUG-0307（次数 3，§8.4）。

## 未完成（按优先级）
P0（不做则下一轮结论不可信）
1. BUG-0323 结构性修复：合成调试手加 TTL（30 s 无注入自动 off + 日志）；真手帧到达时合成手让位；
   只在显式注入会话内允许压过真手；取证脚本收尾必须发 cabin hand off。锁：DebugHandTtlTest。
2. BUG-0320 平板边缘抓握：按记录 §4 建议 A，薄板类侧外扩 0.025–0.035（总 8.0–9.0 cm），保留壳几何；
   改口径必须写 docs/changes/ 并回写 grab-interaction.md §2.1。判据：真机 距=7–8.5 cm 能抓、>10 cm 不能抓。
   注意：`GRASP_SLACK_M` 常量已删除，现是形参 `graspSlackM`。
3. BUG-0321 剑指：进 2.60 / 持 **1.90**（`!= CURLED`）双阈值（不是 2.30，2.41 是无名指）；
   `SwordFingerSwipeDetector.LOST_GRACE_SECONDS` 0.12 → 0.45；补 SwordHysteresisTest。
4. BUG-0322 望远镜：早退块在 326–336（`return wrote` 335），把 `!allowsCapture` 的 return 移到握持仲裁之后；
   `PortholeEditorHost` 5330–5336 改喂 `frame.palmM ?: wrist.positionM`（腕在 5333）；
   支架壳顶 0.774 → ~1.10 m；"本轮实测 1.35–1.75 m 够不到"是否改默认布局需开发人员拍板（设计变更）。
   注意：22:04 那条 `手贴到支架` 来自 CabinTelescopeGrab 的另一条链路，不能当镜筒仲裁的正证。
5. 新补 M1：**即时抓握优先于自锁定**（原话建议 3）。现在 `CockpitFixtureGrab.hitFixture` 取"最近"；
   改成按 GrabCatalog 的部位优先级，并补纯函数锁。
6. 新补 M2：**双手规则**（原话建议 4）。现在 `HandOwnership` 是先到者锁定 + 全局单控制手，
   与原话"同件可双手 / 后抓者接管"相反。**开发人员已于 2026-12-08 23:5x 拍板：按原话改**
   （凭证 `docs/changes/2026-12-08-record-player-scope-decisions.md` §2.4）。
   做法：先落纯函数（每手一份状态 + 单手一次一件 + 同件双手 + 后抓者接管可逆），
   再让 `PortholeEditorHost` 每帧喂两只手，最后改 5 个适配器；
   有双手语义的物体（沉浸星图）不走接管。判据：左手握 A、右手再握同件 ⇒ 日志出现一次「接管 左→右」，物体不抖。
P1
7. BUG-0307（3 次复现，强制补锁）：自算悬停射线起点固定取 HUD 眼位（只借眼追方向），
   方向中值/低通（≥5 帧）+ 夹角 >12° 退回头朝向；补 gazeOriginChoice / gazeStability；
   判据含"同样 22 秒内不得再出现 HUD 自动收起"。
8. 新补 M3：交互源文档状态列过期——`HudPointerSource` 已改名 `HoverRaySource`、
   `InputSourceSwitch.PRODUCT` 已接 `SpatialClickRouter`；改 `requirements/index.md:13` 与
   `interaction-standard.md:140` 的"未实施 / 当前只开手势"。
9. 新补 M4/M5：星图三条（食指触碰选中 / 双手拉伸挤压 / 单手抓握平移）与 HUD 平移轮盘
   —— 输入源仍是手柄 `currentHandPoses()`，全部未实现，且此前不在任务表。
P2
10. 新补 M6：唱片机「舱内手指点选天体 → 放大 20 cm + 10 s」未实现（`O18`，仍要做）；
    「多颗可同时放大」**已拍板不做**（保留全局唯一焦点）。
    另三处主动改口径**已由开发人员确认保留现行实现**：立即缩回（不恢复 10 s）、唯一焦点、
    应用内 `MediaStore` 列表。凭证 `docs/changes/2026-12-08-record-player-scope-decisions.md`。
11. 本轮没验到的：星图桌、传送门、唱片机核心球的真机六方位抓握（0 行抓握日志）。
12. 唱片机 O1–O10/O17（收藏入口、召唤按钮、乐器设置落盘、进度反馈、配方缓存、导入赠予、星环…）
    与真机 O11–O16 见 tasks-2026-12-08-record-player.md。
13. 顺手确认新读数「握拳但场景里没有可抓的家具（登记 2 件 / 可用 0 件）」——未查。

## 验证状态
- 已有日志证据：舷窗玻璃即时抓（掌心 (-2.08,1.38,0.93)）、外框自锁定、平板 3 次抓住、108 行 TABLET-GRAB
  （抓住 3 / 未够到 101）、1.35 m 读数、HUD 自动收起 35 行、落点读数 5 行且行实体全部未解析。
- 代码可解释但**未被日志证实**：望远镜镜筒仲裁是否被跳过、真手帧是否被合成手顶掉、R4 的 0.31 m 差
  （两行读数跨文件、相隔 11 分 29 秒）。
- 模拟器/JVM：InstrumentGrabTest 9 例 + 五套壳测试全绿；收尾 testDebugUnitTest 与 assembleDebug 均成功；
  索引 --check 退出码 0（本轮审计未复跑，属"上次结论"）。
- 未实测：星图桌 / 传送门 / 唱片机核心球抓握；1° 量化手感；5 cm 全息阈值；6.5 cm 争议；HUD R4/R5 修复效果。
- 设备：wifi 已断、adbd 已还原 USB（审计未复验）。

## 踩坑与注意事项
- **22:14 之后的证据只在 `host-logcat.log`（217 MB）里**；`last-run.log` 22:04:45 就结束；
  0 字节的是 `host-logcat.err.log`。
- cabin hand 是粘住的：注入一次就一直有效且优先于真手；真人测试前先 `cabin hand off`，
  日志确认「调试手已关闭」（本轮是 22:16:13，不是 22:14）。
- 「手贴到 X（3 s 自锁定）」≠「抓住」；且支架那条走 CabinTelescopeGrab，与镜筒仲裁不是同一条链路。
- HUD 落点来自平台，行映射已两次反证正确；要改的是眼位/注视来源，不是 HudInventoryLayout.rowRect。
- 三路设备可能同时在线（USB / IP:8020 / emulator-5554），adb 必须显式 -s；adb 用
  docs\emulator\pico-sdk\platform-tools\adb.exe；调试指令走 tools\debug\send-command.ps1。
- 需求有争议时以 docs/requirements/user-messages-and-decisions-2026-12-08.md 的原话为准。

## 不要做
- ❌ 不 cabin hand off 就开始真机手感测试
- ❌ 把「合成手把平板抓起来了」当成本轮换壳真机通过
- ❌ 只改 HAND_RADIUS_M 修平板边缘抓握（会连带改所有物件）
- ❌ 把平台 SpatialTapValue 落点与自算悬停射线混着判「点了哪一行」
- ❌ 在 !allowsCapture 分支里 return 掉整段（会顺带关掉交互）
- ❌ 把 TELESCOPE-GRAB「手贴到支架」读成望远镜抓握已通过
- ❌ 未授权时跑 adb -s 192.168.31.124:8020 的命令（真机授权按轮）
- ❌ 把模拟器的帧率/耗时写成真机结论
- ❌ 直接改 HandOwnership 的语义而不写变更报告（已拍板要改，但报告与纯函数锁必须同轮到位）
```

---

## 10. 需求真值来源（与本文档互补）

`docs/handover/` 记"这一轮做了什么、下一步做什么"；
**用户原话与决策**另存一份、且优先于本文档：

- [`docs/requirements/user-messages-and-decisions-2026-12-08.md`](../requirements/user-messages-and-decisions-2026-12-08.md)
  —— 会话 A/B/C 的用户原话逐条 + 31 条决策台账（原话 → 设计落点 → 代码实现状态）。

两处冲突时以该台账的**原话**为准；本文档若与它不一致，改本文档。
