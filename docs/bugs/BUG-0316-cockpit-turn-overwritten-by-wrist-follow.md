# BUG-0316：`cockpit turn` 写进去的姿态被跟手旋转下一帧抹掉

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-08 自查：验抓握壳跟随旋转时，转完 90° 抓握区没动） |
| 影响模块 | `cockpit`（`CockpitFixtureGrab` 调试通道） |
| 回归锁 | 无纯函数可锁（跟手旋转与调试转弯都在适配层）；复测见 §6 |
| 相关文档 | `docs/changes/2026-12-08-grab-rotation-follow.md`、`docs/design/grab-interaction.md` §2.1 / §5.3、BUG-0315 |

## 1. 现象（关键词优先）

> **自查时看到**：`cabin hand … fist` 抓住仪表台，再 `cockpit turn 90`，
> 回执说「转过 90°」，但抓握区一点没动、存档里的四元数还是旧值。

| 关键词 | 说明 |
| --- | --- |
| `cockpit turn 90` / `转过 90.0°` / `已重新锁定` | 调试转弯指令与回执 |
| `抓握姿态=` / `console:-90°` / `console:0°` | 2026-12-08 新增的探针读数（本次为查此缺陷而加） |
| `GrabRotation.following` / `grabStartRootQuat` / 1° 步进 | 跟手旋转（用户 2026-12-08 补充需求）的实现 |

**可观察的行为**：

- `cabin hand 0 0.60 -0.98 fist` 等 3 s → `抓住 console（自锁定）`。
- `cockpit turn 90` → 回执「console 转过 90.0°（已重新锁定）」，但
  `cockpit status` 的 `抓握姿态=console:-90°` 不变；`cockpit release` 之后
  `shared_prefs/cabin_layout.xml` 里仍是 `quat.y=-0.7071 / w=0.7071`（−90°）。
- 抓握壳的表现与旧朝向一致：世界 `X+0.45 m` 仍命中、世界 `Z+0.45 m` 仍不命中
  （仪表台长轴 1.09 m，短轴 0.60 m；两种朝向的判据正好相反）。

**不成立的行为**（排除误解）：

- 不是"壳没跟着转"：`GrabShell.rotatedBy` / `CockpitGrabEnvelope.shellsOf` 的纯函数用例通过；
  仪表台在**产品路径**（手腕旋转）下壳确实跟着转。
- 不是"转弯没写进去"：`debugTurn` 当帧真的调用了 `setQuat`；被抹掉的是**下一帧**。
- 不是"存档丢了"：存档写的就是读到的旧姿态，说明读到的时候已经被改回去了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（`LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true`） |
| 前置 | 舱内 Stage 就绪；`cabin hand` 注入调试手（**必须走调试手 + 握拳**，不能走 `cockpit grab`） |
| 步骤 | 1. `cabin hand 0 0.60 -0.98 fist`（3 s → 抓住 console）2. `cockpit turn 90` 3. `cockpit status` 看 `抓握姿态` 4. `cockpit release` 5. 读 `cabin_layout.xml` |
| 触发概率 | 必现（只要抓握还活着且手姿态没变） |

**反例（说明为什么以前没露）**：`cockpit grab console` + `cockpit turn 90` 是**好的** ——
`debugHeld = true` 时 `moveWhole` 直接返回（BUG-0315 的修复），跟手旋转根本没跑。
所以"调试抓握"这条路上转弯一直正常，问题只在"调试手 + 产品抓握路径"上。

## 3. 根因

**一句话**：跟手旋转按「相对抓握起点」计算，而 `debugTurn` 只改了当前姿态、没改起点，
于是下一帧把"手相对起点没转"重新写回去，等于每次转弯后立刻撤销。

- **根因**（`cockpit/adapter/CockpitFixtureGrab.moveWhole`）：

  ```kotlin
  val target = GrabRotation.following(startRoot, grabStartHandQuat, handRotation) ?: return
  fixture.setQuat(target)
  ```

  `startRoot = grabStartRootQuat` 是**抓住那一刻**的姿态。`debugTurn` 写的是
  `fixture.setQuat(δ · current)`，`grabStartRootQuat` 不动 —— 于是每帧算出的
  `target` 恒等于抓住时的姿态，转弯结果被覆盖。**单独成立**。

- 为什么产品路径没这个问题：真手上转弯 = 手姿态真的变了，`following` 会算出新姿态；
  只有"程序直接改根姿态、手却没转"的组合才会被撤销，而这个组合只有调试通道能造出来。

**为什么以前没发现**：跟手旋转是 2026-12-08 才加的（之前抓握只平移）；
加完之后第一次用 `cabin hand` + `cockpit turn` 取证就撞上了。BUG-0315 的
`debugHeld` 早退把 `cockpit grab` 那条路挡住了，恰好掩盖了这一条。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `debugTurn` 写完姿态后把 `grabStartRootQuat` 重设成**刚写进去的姿态**（同一个 `fixture` 才重设） | `cockpit/adapter/CockpitFixtureGrab.kt` |
| 2 | `cockpit status` 新增 `抓握姿态=<部位>:<偏航°>@<位置>` 读数 | `cockpit/adapter/CockpitAssemblyRig.kt`（`describeGrabPoses`） |

**不变式**：

> 抓住期间由 `cockpit turn` 写进去的转角必须留在整件的姿态里；之后的手腕旋转
> **相对这一新姿态**继续累加（不是相对抓握起点重算）。

**为什么改起点而不是"转弯时跳过跟手"**：跳过跟手会让下一次手腕旋转从旧起点算，
表现成"转完再扭手，整件跳回旧朝向"。重设起点是唯一保持"相对累计"语义的改法。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器读数 | `cabin hand 0 0.60 -0.98 fist` 3 s 抓住 → `cockpit turn 90` → `抓握姿态=console:0°@(0.00,0.40,-0.98)`（原 −90°），位置未动 | `模拟器已验证` |
| 模拟器存档 | `cockpit release` 后 `cabin_layout.xml` 的 `quat=(0,0,0,1)`（单位阵），与读数一致 | `模拟器已验证` |
| 模拟器抓握壳 | −90° 时 `X+0.45` 命中 / `Z+0.45` 不命中；转成 0° 后**反过来**（`X+0.45` 不命中 / `Z+0.45` 命中） | `模拟器已验证` |
| 真机 | 真机没有 `cockpit turn` 调试入口，产品路径（手腕旋转）不受影响 | `未验证`（不需要） |

**取证方法上的坑（写下来免得下次再绕）**：自锁定部位只要手一直握拳，
3 s 后会自动重新抓住，**移动手就会把整件拖走**；用"绝对坐标试探"会得到自相矛盾的结果。
本次最后一套做法是：每次试探前先把手移到远处 `(0, 1.20, 0.80) open` 复位，
再移到探针点 `fist` 0.8 s（短于 3 s，不会抓住），用 `cockpit status` 的
`抓握=CHARGING`（自锁定）/`GRABBED`（即时）判定是否命中。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.cockpit.CockpitGrabEnvelopeTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.interaction.GrabShellTest"
```

模拟器判据（三条都要看）：

1. `cabin hand 0 0.60 -0.98 fist` 等 3 s → `cockpit turn 90` → `cockpit status` 的
   `抓握姿态=console:` 必须从 `-90°` 变成 `0°`（不是回跳）。
2. `cockpit release` 后 `cabin_layout.xml` 的 `quat.w` 必须为 `1.0`。
3. 转弯前后用同一对探针点验证"长轴换了方向"（见 §5 第三行）。

## 7. 踩坑教训

1. **"相对起点"的增量写者，遇到"程序直接写绝对值"时必须重设起点**。
   只要两个写者共用一个基准，一个写绝对值就会把另一个的增量抵消掉，
   而日志看起来两边都成功了。
2. **调试后门要走产品同一条写路径，但要考虑产品路径的每帧补偿**。
   BUG-0315 的教训是"调试抓握被产品路径拽走"，这一条是"调试转弯被产品路径抹掉" ——
   同一类问题的两个方向。
3. **读数要覆盖"我以为它对"的量**。这次绕了七八轮试探，根因是 `cockpit status`
   没有姿态读数；加上一行 `抓握姿态=` 之后，一屏就看清了。

**如果只能留一句**：凡是按"相对抓握起点"累计的量，任何一次直接改绝对值的写入
都必须同时把起点挪过去，否则下一帧就被算回原样。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 模拟器 | `cabin hand … fist` 抓住 console + `cockpit turn 90` | —（首次） | — |

## 9. 未决 / 边界

- `cabin_layout` 没有"复位"调试指令（BUG-0315 §9 已记同样的问题）：本次清场仍靠
  `adb shell run-as com.spacetraveler rm -f shared_prefs/cabin_layout.xml` + 重启。
- 真机上如果将来出现"程序化改家具朝向"的功能（例如自动收纳），同样要遵守 §4 的不变式。
