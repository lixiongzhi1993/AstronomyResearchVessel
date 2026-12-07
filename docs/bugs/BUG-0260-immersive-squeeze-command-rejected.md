# BUG-0260：`chart squeeze` 在最小展开尺度被判「现在不能挤压」，挤压坍缩验不了

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-03 |
| 最后更新 | 2026-12-03 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-03 模拟器自查） |
| 影响模块 | `starmap/immersive`（调试通道 / 验收路径，不是产品交互） |
| 回归锁 | 无 JVM 锁（缺陷在适配层传参，只能靠指令回执判）；复测清单给命令与判据 |
| 相关文档 | `docs/design/immersive-starmap.md`（需求第 3 条）、BUG-0259 |

## 1. 现象（关键词优先，写用户会说的词）

| 关键词 | 说明 |
| --- | --- |
| `现在不能挤压` | 指令回执原文 |
| `chart squeeze` | 触发指令 |
| `挤压进程` | 成功时的回执字段 |
| `squeezeReply` | 出问题的函数 |
| `scaleContainer` | 领域侧判定挤压进程的分支 |
| `factor = 1.0` | 传错的倍率 |

**可观察的行为**：

- 星图已展开到最小展开尺度（`帧缩放=5.00/1.00`，`相位=EXPANDED`），发
  `chart squeeze 0.05`，回执是 `现在不能挤压（相位 EXPANDED）`；
- 因此需求第 3 条的后半段（「挤压进程达 10 cm 坍缩回 20 cm 球壳 / 不足 10 cm 松手回弹」）
  在模拟器上**没有任何一条指令能触发**，验收断在这里。

**不成立的行为**（用来排除误解）：

- 不是相位错：同一时刻 `chart status` 明确是 `EXPANDED`，回执里的「相位 EXPANDED」自相矛盾；
- 不是半径没到底：`chart scale 0.001` 已把半径压到最小展开尺度（`帧缩放=5.00`）；
- 不是产品手势坏了：真实双手挤压传的倍率必然 < 1，领域侧那一条分支是通的。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），debug 包，`chart` 调试通道 |
| 前置 | 沉浸星图 `DEBUG_IMMERSIVE_STAR_MAP=true`；`chart select id cmb` → `chart expand` → `chart scale 0.001` |
| 步骤 | 1. 确认 `chart status` 为 `相位=EXPANDED 帧缩放=5.00/1.00`；2. 发 `chart squeeze 0.05` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：调试适配层把「挤压」模拟成 `scaleBy(factor = 1.0, handSpanDeltaM = -米)`，
而领域侧只在 `factor < 1.0` **且**半径已在最小展开尺度时才把间距变化记成挤压进程；
倍率 1.0 走进「半径没变 ⇒ 无变化」那一支，回执 `false` 被翻译成「现在不能挤压」。

- 根因（路径：`ImmersiveStarMapHost.kt:squeezeReply`）：`factor = 1.0` 常量写死。
- 判定处（路径：`ImmersiveChartSession.kt:scaleContainer`）：
  `if (factor < 1.0 && atMinimum)` 才累加 `squeezeProgressM`。

**为什么以前没发现**：领域侧单测直接调 `scaleBy(0.9, -0.05)` 之类的倍率，分支是通的；
只有调试通道这一条入口传了 1.0。而模拟器上挤压**只能**走调试通道（没有手柄位姿，
KB C13），所以缺陷刚好落在唯一的验收路径上。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `chart squeeze` 改用 `SQUEEZE_PROBE_FACTOR = 0.999`（< 1，足够走对分支，又不会真的缩小） | `ImmersiveStarMapHost.kt:squeezeReply` |
| 2 | 失败回执分开两种情况：相位不对 / 半径还没到最小展开尺度（并打印两个半径） | 同上 |

**不变式**：

> 星图在最小展开尺度时，`chart squeeze d` 必须让 `chart status` 的 `挤压=` 增加 d，
> 且 d < `squeezeDistanceM` 时不改变相位；d ≥ 阈值时立刻坍缩回壳态。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 调试指令（模拟器） | 修前：`chart squeeze 0.05` → `现在不能挤压（相位 EXPANDED）`；修后：`挤压进程 0.050 m（阈值 0.100 m）`，`chart status` 的 `挤压=0.050 m` 且相位仍 `EXPANDED` | `模拟器已验证` |
| 调试指令（回弹） | `chart release` → `挤压=0.000 m`，相位保持 `EXPANDED`（不足阈值松手回弹，需求第 3 条） | `模拟器已验证` |
| 调试指令（坍缩） | `chart squeeze 0.10` → 相位变 `SELECTED`，`边界圈=r=0.210 m`、`壳=不画`（回到 20 cm 球壳被圈住的状态） | `模拟器已验证` |

**未验证的部分**：

- 真实双手挤压手势（模拟器没有手柄位姿，见 KB `03-input-modes`）——`未验证`，需真机。
- 挤压缩放上限的橡皮筋余量在每一帧的视觉连续性（截图管道会返回确定性旧帧，判不出）——
  `未验证`，判据应落日志。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.immersive.*"
```

人工 / 日志判据（无法 JVM 化时）：

- `chart select id cmb` → `chart expand` → `chart scale 0.001` → `chart squeeze 0.05`
  必须回 `挤压进程 0.050 m`，不能回「现在不能挤压」；
- 再 `chart squeeze 0.10` 必须把相位打回 `SELECTED`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **调试通道也是一种输入生产者**：它必须按领域层的契约传参（这里是「向内挤 ⇒ 倍率 < 1」），
   不能只图方便传 1.0。契约写在 `scaleBy` 的注释里，写适配层时没读。
2. **回执文案要说清是哪一条前置不满足**：原文案「现在不能挤压（相位 EXPANDED）」自己打自己的脸，
   把「倍率不对」伪装成「相位不对」，白查了一轮。

**如果只能留一句**：领域函数的入参范围（`factor < 1` 才算挤）就是契约，调试入口也得遵守。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-03 | 模拟器 | 最小展开尺度发 `chart squeeze 0.05` | —（首次） | — |

## 9. 未决 / 边界

- 模拟器仍无法验证真实手势路径；真机首次实测时要把 `ImmersiveGesture` 的输出与
  `scaleBy(factor, handSpanDeltaM)` 的契约对齐一遍。
