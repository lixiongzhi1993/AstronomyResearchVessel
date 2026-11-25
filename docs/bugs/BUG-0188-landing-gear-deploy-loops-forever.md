# BUG-0188：飞船起落架展开后一直循环展开，动画不冻结在末帧

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-24 |
| 最后更新 | 2026-11-24 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（负责人出舱后目视报告） |
| 影响模块 | `egress`（适配层 `SurfaceShipRig`）、`surface`（地表世界装配层调用） |
| 回归锁 | 无 JVM 锁（动画播放是平台副作用）；判据 = 日志冻结行 + 冻结后 A/B 截图逐像素差（§6） |
| 相关文档 | `docs/changes/2026-11-24-ship-display-scale-and-deploy-freeze.md`、`docs/design/egress.md` §1.3 / §8、`docs/resources/starship_v1_rigged/README.md`（"收起 / 展开是一次性的"） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「飞船起落架当前展开后一直循环展开，展开后动画没有冻结」

| 关键词 | 说明 |
| --- | --- |
| `一直循环展开` / `动画没有冻结` | 用户口径 |
| `LandingGear_Deploy` | 播放的动画名（2.00 s） |
| `playAnimation` / `pause` / `setTime` / `getDuration` | 相关平台方法 |
| `起落架展开播放` / `起落架展开已冻结` | 日志串（修复前只有前者） |

**可观察的行为**：

- 出舱后站到地表，飞船停稳，起落架已经放下；此后**每隔约 2 s** 三条腿重新"放下"一次，
  永远在循环，不会停在"支好"的末帧。

**不成立的行为**：

- 不是"动画没播"（日志有 `起落架展开播放 anim=LandingGear_Deploy 时长=2.00s`、末帧姿态也在画面里动过）。
- 不是"模型只有循环动画资源"（资产三段动画 `LandingGear_Deploy` / `LandingGear_Retract` /
  `LandingGear_Cycle` 各自独立，前两段 2.0 s）。
- 不是"本类主动重播"（`deployPlayed` 守卫让 `playDeployOnce()` 第二次直接返回，不会二次发起）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator 6.2.1 / SDK 6.2.8（真机未测） |
| 前置 | 已降落（`DOCKED`，地板 5 m），执行 `egress` 进地表 Stage |
| 步骤 | 1. `land 9` → `landing start` → 等 `DOCKED` 2. `egress` 3. 落地后观察起落架 ≥ 6 s |
| 触发概率 | 必现（1/1，每次出舱） |

## 3. 根因

**一句话**：平台 `Entity.playAnimation(resource)` 播完会**从头再来**（默认循环），
而"展开是一次性动作"这件事代码里没有任何一处表达，谁也没在播完后停手。

- 根因（路径：`egress/adapter/SurfaceShipRig.kt:playDeployOnce`）：只调用
  `target.playAnimation(resource)` 并把控制器存下来，**没有**读 `getDuration()` 之后的任何动作：
  没 `pause`、没 `setTime(末帧)`、没订阅 `AnimationEvents.Completed`，也没在帧循环里推进它。
- 为什么不能用"等 `isComplete()` 再停"：循环播放时状态被回绕清掉，`isComplete()` 永远不为真，
  等它等于什么都不做（这也是本轮改成自己累计时间的原因）。

**为什么以前没发现**：这项能力从没在模拟器上连续观察过 2 s 以上 ——
之前只验到"动画能播、时长 2.00 s"（`docs/design/egress.md` §8 的旧判据），
"播完停不停"根本没有判据。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SurfaceShipRig.update(deltaSeconds)`：累计播放时间，到 `duration − 0.02 s` 时 `setTime(末帧)` + `pause()`，并打一行冻结日志 | `egress/adapter/SurfaceShipRig.kt` |
| 2 | 冻结后自愈：若控制器又被推进（`isPlaying` 且时刻偏离末帧 > 0.05 s），再写一次 `setTime(末帧)` | 同上 |
| 3 | `SurfaceWorldRig.update` 每帧转发 `deltaSeconds` 给飞船 rig | `surface/adapter/SurfaceWorldRig.kt` |
| 4 | `playDeployOnce()` 每次真正发起播放时清零累计时间与冻结标记（重播语义唯一） | `egress/adapter/SurfaceShipRig.kt` |
| 5 | `applyContent` 的"整机可见"日志追加 `冻结末帧=` 读数 | 同上 |

**不变式**：

> `LandingGear_Deploy` 播放开始后 `duration + 1 帧` 之内必须冻结；冻结之后
> **任意两帧之间**起落架骨架的位姿不再变化（画面 A/B 逐像素差为 0，除天气 / 云以外）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志 | `11:43:30.878 起落架展开播放 anim=LandingGear_Deploy 时长=2.00s` → `11:43:32.790 起落架展开已冻结在末帧 t=1.98s / 总长=2.00s（不再循环）`（间隔 1.91 s，符合时长） | `模拟器已验证` |
| A/B 截图（冻结后 1.5 s） | `gear-a.png` vs `gear-b.png`：逐像素平均差 **0.000**、最大 **0**、8×8 全 0 | `模拟器已验证` |
| 对照（证明船体确实在画面里） | `surface world ship off` 后与 `gear-b.png` 差 **10.649**、差异 > 8 的像素 **40.5%** ⇒ 上一行的 0 差不是"船不在视野" | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` 通过（含 `ShipLandingGearTest` / `ShipLandingPoseTest` 的缩放断言） | JVM 已验证 |

**未验证的部分**：

- 真机（同一份平台 API，真机行为未测）。
- "逐帧真的在动"仍未逐帧取证：本判据只证明**播完后不再动**；一帧帧动过由播放日志 + 画面变化间接支持。
- `pause()` 之后又一次 `playAnimation` 的第三方调用不存在，自愈分支是防御性代码，未触发过。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.landing.ShipLandingGearTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.egress.ShipLandingPoseTest"
```

人工 / 日志判据（无法 JVM 化）：

- `adb logcat -s SpaceTraveler | Select-String "起落架"` 必须出现
  `起落架展开已冻结在末帧`，且其时间戳与 `起落架展开播放` 相差 ≈ 动画时长。
- 冻结后 `python tools/emulator/shot.py a.png --burst 5`，隔 1.5 s 再拍 `b.png`，
  `shot.py --diff a b` 的逐像素平均差必须 < 0.5（关云 / 关穹顶后应为 0）。
- 必须做 `surface world ship off` 对照：差异 > 8 的像素占比要 > 20%，否则说明船不在画面里，A/B 无效。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"播一次"不是平台的默认语义**：`playAnimation` 是"播这段"，不是"播完停住"。
   凡是一次性动作（起落架、开门、挥手），代码里都必须有一处显式停手。
2. **不能用 `isComplete()` 当停止条件**：循环播放时它永远不为真。
   要停就自己数时间（累计 `deltaSeconds`），并且钉在 `duration − 一帧` 而不是 `duration`
   （平台可能把 `time == duration` 回绕成 0，会闪一帧绑定位姿）。
3. **A/B 必须带对照**：两张"差为 0"的图既可能是"冻结成功"，也可能是"船不在视野 / 画面没刷新"。
   本次用 `surface world ship off` 证明船体占 40.5% 像素，才让那个 0 有意义。

**如果只能留一句**：一次性动画播完必须由代码钉住末帧，别指望平台自己停。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-24 | 模拟器 6.2.1 / SDK 6.2.8 | `egress` 后观察 ≥ 6 s | —（首次） | — |

## 9. 未决 / 边界

- 真机待验。
- 如果将来要"收起起落架"（起飞前），同样必须用 `LandingGear_Retract` + 同一套末帧钉住，
  不要改成"反向播 Deploy"。
- `docs/resources/starship_v1_rigged/README.md` 提到 `AnimationResource.repeat(1)` 可驻留姿态；
  本轮**没有**走它（会新建资源，所有权 / 释放责任不清），改用控制器时间钉住。若真机证明
  `pause()` 不保姿态，再评估切换到 `repeat(1)`。
