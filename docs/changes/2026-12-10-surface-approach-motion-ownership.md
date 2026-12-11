# 修改报告：地表接近段的位移所有权（杆位不参与）

- 日期：2026-12-10
- 触发：自查发现（BUG-0207 第 3 次复现，定位到根因）
- 影响面：设计（`docs/design/autopilot.md` §2）+ 代码（`autopilot/`、`tablet/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补写 | §2 只写了"速率走 `ReactionSpeedLaw`"与"宿主把船摆到目标高度"，**没写**接近段里杆位速度算不算 | 明确：`APPROACH / LEVEL / SCAN / DESCENT / HOVER` 的位移**归剖面所有**；执行分两半：**输入闸把速度钉在 0** + 摆位后每帧清零；`TAKEOFF` 不归 | 同一份设计 §1.1.1 已把该剖面列为允许的运动学控制；两条叠加必然产生 `h* = 5·v` 的假收敛 |
| 2 | 代码 | `acceptLanding` 只在受理那一帧清零速度，之后飞控按杆位重新加速 | `SurfacePhase.ownsMotion` 为唯一判据（`SurfaceCommand` / `SurfaceApproach` 转述）；`inputFilter` 走 `DockedInputGate.apply(docked = isDocked \|\| ownsMotion, held = 0)`，`advanceBy` 用 `holdsForwardSpeed` 把速度**钉在 0** | 同上；第 4 次复现证明"只清零不钉住"仍会每帧上浮 `a·dt²` |
| 3 | 代码 | `advanceSurfaceApproach` 里摆位后清零（保留） | 保留，并明确它只负责收拾"进入所有权那一帧"的残余速度 | 帧内顺序 `advanceBy → advanceSystemCruise → 摆位 → 清零`，清零晚于积分 |

## 2. 展开

### 2.1 为什么"位移归剖面"必须包含速度

设计 §1.1.1 允许 `SurfaceApproach` 的下降段是**运动学剖面**（位置随时间的连续剖面）。
宿主实现是 `atDirection`：每帧把船**摆到** `R + contactHeight + targetAltitude`。

问题在于同一帧 `FlightSession.advanceBy` 还在按杆位积分速度并推进位置。两个写者叠加后：

```
实际下降速率 = 律速(h) − v_船     ⇒ 不动点 h* = 5 · v_船
```

- 杆位 1.00、亚光速约 2.6 km/s ⇒ `h* ≈ 13 km`（模拟器实测 12 986 m 后回涨）。
- 受理那一帧清过速度（`acceptLanding`），但下一帧就被杆位加回来 —— 所以"清零一次"不够。

### 2.1.1 为什么"每帧清零"仍然不够（第 4 次复现的根因）

清零发生在**摆位之后**，而帧内顺序是：

```
advanceSession（速度从 0 斜坡到 a·dt，并按 v·dt 推进船位）
  → advanceSystemCruise（用同一个 v 推进系内船位）
  → advanceSurfaceApproach（摆到剖面高度）
  → haltForwardSpeed()（清零）
```

于是每帧**先上浮 `a·dt²`、再被摆回**，平衡点

```
h* ≈ 5 · a · dt      （真机 3 fps ⇒ ~28 km；50 fps ⇒ ~6.4 km）
```

速度读数还是 `0.0 km/s`（帧末被清零），所以"看速度是否为 0"无法判断修没修好。
正确做法是把判据前移到**输入链**：速度的唯一积分器 `advanceBy` 这一帧拿到的前进速度恒为 0。

### 2.2 为什么 `TAKEOFF` 不归剖面

设计 §2 的起飞入口判据是"背对天体 + 杆位 ≥ 0.60"：起飞是**松开地板、让杆位把船带走**。
若 TAKEOFF 也每帧清零，这条产品出口立刻失效（船起不来）。所以 `ownsMotion` 对
`IDLE / DOCKED / TAKEOFF` 都返回 `false`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/autopilot.md` | §2 阶段表后新增「位移所有权（2026-12-10，BUG-0207）」小节：归哪些阶段、**两半执行（输入闸 + 每帧清零）**、为什么只清零不够、读数口径 |
| `docs/bugs/BUG-0207-*.md` | 复现次数 2 → 3 → **4**；新增 §4.1 根因、§4.2 改法、§4.3 边界、**§4.4 根因 2（清零太晚）**；§8 追加第 3 / 第 4 行与判据；§5 验证补"真机已验证"；§6 复测清单补"修复后判据" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "com.spacetraveler.autopilot.*"` | 全绿（含 `下降侧阶段的位移归控制器_停靠与起飞不归`、`轨迹所有权在阶段上只有一处定义_命令与控制器同源`） | JVM |
| `:app:assembleDebug` | 通过 | JVM |
| 修复后模拟器端到端（`land 3000 2` → `landing start` → `DOCKED 5.000m`） | **未做**：当轮模拟器空间运行时进入空转（`LaunchActivity` 只画首帧、容器不再推进，两次截图字节相同），改在真机验 | 未验证 |
| **修复后真机端到端**（PICO Space Pro，Wi-Fi adb `:8020`） | `lever 1.00` → `land 3000 2` → `landing start`：3 000 → 920 → 333 → 239 → 212 → 203 → 134 → 43 → 16 → 8 → **`DOCKED 5.000m`**（单调，锁存保持 5.000 m） | **真机已验证** |
| 真机起飞对照 | `landing takeoff` 后杆位 1.00：5 m → 15 km → 83 km → 451 km，`TAKEOFF` 未被钉住 | **真机已验证** |

## 5. 未决问题

- 修复后 `status` 的 `速度` 在接近段里接近 0，与"画面在下降"存在读数上的观感差；
  是否要在 HUD 用"离地变化率"代替 `速度`，属于原则 3（交互）的事，本轮不动。
- `land` 调试摆位不重置杆位，摆位后会按满杆飞走（BUG-0184 同族），本轮不动。
