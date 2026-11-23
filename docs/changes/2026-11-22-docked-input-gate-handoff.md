# 修改报告：停靠态真的锁住——中止接近加守卫、验闸入口与模拟器读数

- 日期：2026-11-22
- 触发：缺口补全计划 W1 / `P1-A3`；缺陷 [BUG-0170](../bugs/BUG-0170-docked-lock-was-only-a-log.md)（自查，来源 `review/module-gap-audit-2026-11-22` #6 / #15）
- 影响面：设计（停靠态的中止语义）· 代码（`autopilot` / `tablet` / `debug`）· 验证档位

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 行为修正 | `cancelLanding` 在 `DOCKED` 时仍把 `surfaceMode` 切成 `FLIGHT` 并清落点，留下"阶段停在地面、模式在飞" | `DOCKED` 早退并打拒绝日志；判据复用 `DockedInputGate.allowsLandingCancel` | 审查 #15；BUG-0170 §3 |
| 2 | 行为修正 | 停靠契约的 `abortLanding()` 直接透传给宿主 | 停靠时拒绝（`allowsLandingCancel=false`），未停靠时原样透传 | 与上一条同一判据，避免"契约层放行、组合根拒绝"的分叉 |
| 3 | 日志修正 | `LANDING: 已停靠 …（输入全锁，点「起飞」…）` 是概括句，曾被用来当"已锁"的证据 | 逐条写出两道闸的真实名字与行为：`DockedInputGate`（杆位/姿态/速度）、`ShipOperations`（档位/跃迁/导航/再降落） | 审查 #6；"日志不是证据" |
| 4 | 新增调试指令 | 无 | `shipops status` / `shipops tier <档位>` / `shipops abort`：**经 `ShipOperations` 契约**请求一次并回显受理/拒绝与前后值 | 验收需要"经契约"而非"经后门"的读数 |
| 5 | 需求澄清 | "停靠时输入全锁"没有写明中止接近算什么 | **停靠态不能中止接近**：离开停靠的唯一途径是起飞；中止的语义（切 `FLIGHT` + 清落点）与 `DOCKED` 互斥 | §2.1 |

## 2. 每条变更的展开

### 2.1 停靠态中止接近必须被拒

- **原来的设计**：`docs/design/landing-and-terrain.md` §7.4.3 只写"取消 / 丢目标时切回 `FLIGHT`"，
  没有例外；`SurfaceApproach.cancel()` 自己在 `DOCKED` 静默返回，但宿主随后照改 `surfaceMode`。
- **新的设计**：
  - `DockedInputGate.allowsLandingCancel(docked)` 是唯一判据；
  - 契约层 `DockedShipOperations.abortLanding()` 与组合根 `cancelLanding(reason): Boolean` 共用它；
  - `cancelLanding` 拒绝时写一行 `LANDING: 忽略中止接近（原因）——已停靠，离开停靠只有起飞`；
  - `landing cancel` 调试指令回一句明确拒绝，不再回报"已取消"。
- **为什么改**：两份状态各自为真就是缺陷；`route stop` 也走 `cancelLanding`，
  停靠后停航线会把船的状态改矛盾。
- **影响**：`docs/design/landing-and-terrain.md` §7.4.3、`docs/design/autopilot.md` §3–4；
  代码 `PortholeEditorHost.cancelLanding` / `hostShipOperations.abortLanding` / `DockedShipOperations`。
- **没覆盖的**：`DOCKED` 期间的姿态"贴合坡面"仍未实现（`levelAttitude=false`），属 A4 / 设计稿末段。

### 2.2 `shipops` 验闸入口

- **原来的设计**：没有"经契约请求一次"的入口；验闸只能读日志或读代码。
- **新的设计**：`shipops status|tier <档位>|abort` 三个子指令，走组合根里那份
  `dockedShipOperations()`（`DockedShipOperations` 包着宿主实现），回显受理/拒绝与前后值。
- **为什么改**：`tier` / `landing cancel` 是调试后门，直接写实现状态；用它们验闸等于拿后门验前门。
- **影响**：`debug/command/DebugCommand*`、组合根 dispatch；新增 `DebugCommandShipOpsParseTest` 6 例。
- **没覆盖的**：它**不是产品入口**，产品路径不得复用（`first-principles.mdc` §四）。

### 2.3 停靠日志改成"能逐条对应实现"

- **原来的设计**：`LANDING: 已停靠 …（输入全锁，点「起飞」…）` 是概括句，
  既不能看出锁了哪些通道，而且 A1 之前那句话是**假的**（闸零调用）。
- **新的设计**：逐条写真实闸门：`DockedInputGate`（杆位 / 姿态清零、前进速度保持）、
  `ShipOperations`（档位 / 导航 / 再降落拒绝）；跃迁写成"升不到跃迁档"而不是"契约直接拒绝跃迁"——
  契约里没有跃迁方法，跃迁的可达条件就是档位，这条必须如实。
- **为什么改**：日志是验收时第一手证据；写成实现里不存在的判断，等于把 BUG-0170 的教训再犯一次。
- **没覆盖的**：`DockedInputGate.allowsWarpJump` 目前没有直接调用点（跃迁只能经档位达到，
  已由 `requestTier` + 贴地安全出口挡住），保留它是给将来的显式跃迁入口。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/autopilot.md` §3 / §4 | `DOCKED` 行写明输入闸实测生效；§4 增 A3 两行（守卫 + 验闸入口） |
| `docs/design/landing-and-terrain.md` §7.4.3 | "取消切回 FLIGHT"补上 `DOCKED` 例外与判据指针 |
| `docs/bugs/BUG-0170-…md`（新建） | 现象 / 根因 / 修复 / 模拟器读数 / 复测清单 |
| `docs/bugs/README.md` | 症状表 + 索引表各一行（次数 1、状态已修复） |
| `docs/plans/2026-11-22-gap-closure-plan.md` §9 | A3 → 已完成；M0 补模拟器已验证备注 |
| `docs/changes/README.md` | 本报告一行索引 |
| `docs/handover/handoff-2026-11-22.md` | 追加 §14（本轮结论与未完成项） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测（全量） | **2931 例 / 1 skipped / 0 失败**（2026-11-22 15:07） | JVM 已验证 |
| 新增用例 | `DockedInputGateTest` +1、`DockedShipOperationsTest` +1（`abortLanding`）、`DebugCommandShipOpsParseTest` 6 例 | JVM 已验证 |
| 模拟器·停靠读数 | 地球 0°N/180°E 5.000 m：`shipops status` → `允许改档=false 允许中止=false 允许起飞=true` | `模拟器已验证` |
| 模拟器·契约拒绝 | `shipops tier super` → 拒绝、`SUBLIGHT→SUBLIGHT`；`shipops abort` → 拒绝、`LANDING→LANDING` / `DOCKED→DOCKED` | `模拟器已验证` |
| 模拟器·输入闸 A/B | 停靠时 `tablet axis yaw/pitch 1` 各 5 s：航向 `180.00°` 不变、离地 `5.0 m`；起飞后同样输入航向 `180.00°→279.40°` | `模拟器已验证` |
| 模拟器·M0 复核 | `route start` → `SEEKING` 15 s → `跳过 原因=航点不可达`，船位（太阳 45°N/180°E 1.48e13 m）前后逐位一致 | `模拟器已验证` |
| 模拟器·起飞未回归 | `landing takeoff` → `模式=FLIGHT 阶段=IDLE 离地=100.000m` | `模拟器已验证` |
| 索引 | `python tools/index/build_index.py --check` 退出码 0 | 工具 |

**未验证**：

- 真机全部项（无设备）。
- `route stop` 在停靠态的原样复现（需要 A2 让航线自己飞到停靠）；已覆盖同一函数入口 `landing cancel`。
- 玩家手柄 / 平板真实手感（模拟器只能注入轴值）。

## 5. 未决问题

- 停靠态是否也要把**调试后门** `tier` 挡掉？当前按"调试通道允许绕过"保留，产品路径不受影响。
  若要挡，应在 `DebugCommand` 层显式提示而不是改 `FlightSession`。
- `DOCKED` 姿态贴地（设计稿末段）仍未实现，属 A4 范围。
