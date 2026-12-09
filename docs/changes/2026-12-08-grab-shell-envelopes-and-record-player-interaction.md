# 修改报告：五类物件换 1 cm 抓握壳 + 天体唱片机手眼交互补完

- 日期：2026-12-08
- 触发：用户 2026-12-08 交接指令（本轮第 1、2 项）
- 影响面：需求（无新增需求）· 设计（[`grab-interaction.md`](../design/grab-interaction.md) §2.1 实施进度、
  [`celestial-music-box.md`](../design/celestial-music-box.md) §7.2 / §7.4 / §8.6 / §9.4 / §12）·
  代码（`tablet/`、`telescope/`、`window/render/`、`starmap/`、`portal/`、`musicbox/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计实施 | 平板抓握只认薄 OBB 正面那一片距离场（§5.6） | 薄 OBB（厚 0.012 m）整体外扩 1 cm，正反 + 四边可达 | 用户 2026-12-08 06:04 原话（`grab-interaction.md` §2.1） |
| 2 | 设计实施 | 望远镜三处各自手调"水平距离 + 高度区间" | 镜筒胶囊 / 支架屏 OBB / 支架圆柱，统一 `REACH_M = 0.065` | 同上 |
| 3 | 设计实施 | 舷窗整块当一片抓 | 玻璃薄 OBB（沿墙）+ 外框 4 段 OBB 的 `Compound`，窗心是空的 | 同上 |
| 4 | 设计实施 | 星图桌按球近似 | 圆柱（桌面圆盘 + 立柱），不用胶囊（半球鼓出会算进桌面上方空气） | 同上 |
| 5 | 设计实施 | 传送门整框一个包围球 | 2 立柱 OBB + 1 横梁 OBB，门洞内为空 | 同上 |
| 6 | 交互补完 | 中心乐器只有"能选中"的描述，没有抓握状态机 | `InstrumentGrab`：即时抓 / 跟手 / 1.2 m 球面夹取 / 1° 旋转量化 / 只转 `corePivot` / 松手不回弹 | 设计 §8.6 |
| 7 | 交互补完 | 全息球握拳抓握只有代码骨架，材质不切换 | 握拳抓 + 4→10 cm 阈值 + 脱离换实体不透明材质 + 槽位 0.12 m 放回 + `IN_PLAYER` 互斥 | 设计 §7.3 / §7.4 |
| 8 | 交互补完 | 平板列表眼睛只有一个"亮/不亮" | 四态 `MusicBoxPreviewState`（`IN_LIBRARY` / `HOLOGRAM` / `TAKEN` / `IN_PLAYER`），必被拒的两态变灰、点了给拒因 | 设计 §7.2 |
| 9 | 缺陷修复 | `isInPlayer` 用 `orbits.containsKey(fingerprint)`，而 `orbits` 的键是 `recordId` | 先 `library.body(fingerprint)?.recordId` 再查 `orbits` | 代码审查（同一颗天体出现两份实体） |

## 2. 每条变更的展开

### 2.1 五类物件统一换壳（第 1–5 条）

- **原来的设计**：`grab-interaction.md` §2.1 已经写了"模型外扩 1 cm 近似壳"的口径，
  但实施进度表里只有座舱三件套打勾，平板 / 望远镜 / 舷窗 / 星图桌 / 传送门仍是各 rig 自己拍的近似。
- **新的设计**：五类各自登记凸体（形状见 §2.1 那张表），全部走 `GrabShell`：
  `gapM(handM) ≤ GRAB_HAND_RADIUS_M (0.055) + GRAB_SHELL_SLACK_M (0.010) = 0.065` 起抓；
  壳跟着部件根转（`GrabShell.rotatedBy`），所以自锁定部位转过 90° 之后仍然"看得见的才抓得到"。
- **为什么改**：用户原话指出"背面无法抓握"不是容差问题，而是判据只认了一个面；
  同一形态在五类物件上会反复产生"侧着/背面抓不到、空气能抓"的缺陷。
- **影响**：五个模块的命中判据与单测；`grab-interaction.md` §2.1 实施进度表。
- **没覆盖的**：HUD 面板、摇杆已抓（自锁定跟手）时对**其它**部位的命中不重算壳 —— 那是既有行为，本次不动。

### 2.2 中心乐器即时抓握（第 6 条）

- **原来的设计**：设计 §8.6 已写 `GrabMode.INSTANT` / 命中 0.13 m / 1.2 m 夹取 / 1° 量化 / 不进轨道计算，
  但没有状态机、没有写姿态的出口。
- **新的设计**：`musicbox/grab/InstrumentGrab.kt` 是纯状态机（无 SDK 依赖），
  组合根每帧喂「掌心位置 + 手腕姿态 + 握拳」，它回「整机中心 + 乐器姿态」。
  姿态**只写 `corePivot`**（乐器枢轴），轨道根 `root` 只平移 —— 所以抓着转手腕时
  行星北极仍竖直；抓着期间绕过 1 s 延迟跟随器，松手那帧 `follower.reset(centerM)`。
- **为什么这么拆**：`CenterFollower` 追的是 1 s 前的历史位置，乐器若也走它会"抓着却晚 1 s 才动"，
  但天体又必须继续公转；把"乐器姿态"与"整机位置"分开写是唯一不解散子树的办法。
- **影响**：`MusicBoxSystem.feedHand` / `advance` / `info`、`MusicBoxTurntableRig.setInstrumentRotation`。
- **没覆盖的**：真机手部关节噪声下的手感（1° 量化是否足够平滑）留真机。

### 2.3 全息球抓握与放回（第 7 条）

- **原来的设计**：§7.3 / §7.4 的五条规则（握拳抓、5 cm 脱离、换实体材质、0.12 m 放回、`IN_PLAYER` 排除）都已写。
- **新的设计**：与设计一致，无改动；这次是把"写了没做"的部分做完：
  - 脱离时材质从加色半透明切到实体不透明（否则进世界的球看起来还是投影）；
  - 放回判定看平板正面半球 + 槽位 0.12 m；
  - 手丢了（丢帧 / 调试手关闭）按"松手"处理，不留一个永远挂在手里的实体。
- **为什么**：同一颗天体同时出现在唱片机轨道与平板前，是玩家无法理解的画面；
  `IN_PLAYER` 互斥必须先修（见 2.5）。
- **没覆盖的**：全息球的**手势**（真手指捏 vs 握拳）在真机上是否顺手，留真机。

### 2.4 列表眼睛四态（第 8 条）

- **原来的设计**：§7.2 的四种状态（闭 / 睁 / 闭-禁用 / 禁用）。
- **新的设计**：`MusicBoxPreviewState` 由 `MusicBoxPanelAdapter` 按"全息 > 已拾取 > 在天体唱片机上"
  算出；界面据此决定眼睛颜色。**变灰但仍可点** —— 点下去状态栏给拒因，比"点了没反应"更符合
  本项目 `interactive-affordance` 的"单一事件"要求。
- **顺带**：上轨 / 下轨现在会 `uiVersion += 1`，否则"已经在唱片机上"这颗的眼睛颜色要等下一次
  其它操作才更新（平板是贴图轮询，没有 Compose 状态源）。
- **没覆盖的**：`TAKEN` 的"闭 / 禁用"图标与 `IN_LIBRARY` 用同一个字形（`◌`），只靠灰阶区分；
  要不要换成"∅"这类更强区分，等真机人眼判断。

### 2.5 `isInPlayer` 键不匹配（第 9 条）

- **现象**：`music eye <天体>` 对"已经在轨道上的唱片"没有拒绝，能开出第二份实体。
- **根因**：`orbits` 的键是 `CollectedBody.recordId`，而 `isInPlayer` 直接拿天体指纹去查。
- **修复**：`library.body(fingerprint)?.recordId` 再查 `orbits`；轨道分配保留期间（收起唱片机后）同样生效。
- **不变式**：`isInPlayer(f) == (orbits 里存在 f 的 recordId)`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/grab-interaction.md`](../design/grab-interaction.md) | §2 命中判据改为 `GrabShell.touches`；§2.1 标题与实施进度表：五类全部 ✅ |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) | §1 文件图加 `grab/InstrumentGrab.kt`；§7.2 / §7.4 / §8.6 / §9.4 各加"现状"；§12 的 P4 / P7 状态行更新 |
| [`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md) | 新增 C11–C14（交互已完成项）；O6 收窄为"手感待真机" |
| 本文件 | 新建 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿（含 `TabletGrabTest` / `TelescopeGrabShellsTest` / `PortholeGrabGeometryTest` / `StarMapTableShellTest` / `PortalFrameShellTest` / `InstrumentGrabTest`） | `模拟器已验证`（JVM） |
| 模拟器 `cabin hand` 抓中心乐器 | 握着 → `center` 跟手到 `(0.30, 1.45, -1.60)`；手腕 0°→90° ⇒ `pivot` (0,0,1)→(1,0,0)；再回 30° ⇒ (0.50,0,0.87)（绝对映射，不叠加）；松手 `holding=false` 且位姿不回弹 | `模拟器已验证` |
| 模拟器 `cabin hand` 拉 2 m | `center` 停在 `(1.19, 1.35, -1.60)`，即距召唤原点 1.199 m（1.2 m 球面夹取） | `模拟器已验证` |
| 模拟器全息球 | 4 cm 不脱离；10 cm → 日志 `全息脱离（≥5cm）-> TAKEN` + `music hologram` 显示 `已拾取=…`；松手回槽位 0.12 m 内 → `已拾取=无` 且全息重开；手在 1 m 外握拳 → 不抓 | `模拟器已验证` |
| 模拟器铃铛 | 捏取点 pinch → `MUSICBOX: 手捏到铃铛 赤砂`；拖到带附近松手 → `铃铛吸附 赤砂 带=1 纬度=53.5° 起点=7%` 并起播；拖到带外松手 → `松手没吸到带 lat=14.6°`，`music orbits` 读回铃底回到北极 | `模拟器已验证` |
| 模拟器 `music eye`（`IN_PLAYER`） | 修前能开（第二份实体）；修后回 `故乡 在天体唱片机中（先在唱片机上取下来）` | `模拟器已验证` |
| 真机 | 五类壳的抓握手感、5 cm 阈值是否"一抖就掉"、1° 旋转量化是否平滑、铃铛 2 cm 是否捏得住 | `未验证`（需当轮授权） |

## 5. 未决问题

1. **五类壳的模拟器级验证只有"抓得住"**：模拟器没有手柄与真实手部关节（KB C37），
   六方位可达性只能由 JVM 单测锁；真机验收时要按"正 / 背 / 左 / 右 / 上 / 下"六向各抓一次。
2. **`TAKEN` / `IN_PLAYER` 的眼睛图标只靠灰阶**：是否要换更强字形，等人眼。
3. **中心乐器的 1° 量化**：模拟器只能验"值对不对"，不能验"顺不顺"。
