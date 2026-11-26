# 交接：Loop 2（2026-11-27）—— 回归全量测试 / 审查 / 修复 / 验证

> 本文件是「测试 → 审查 → 修复 → 提交」循环**第 2 轮**的阶段性汇总。
> 修改清单与回滚方式：[`loop2-2026-11-27-modification-list.md`](loop2-2026-11-27-modification-list.md)。
> 上一轮：[`handoff-2026-11-27-loop1.md`](handoff-2026-11-27-loop1.md)。

## 1. 本轮范围

- 在 Loop 1 修复后的包上，按 Loop 1 §7 的计划做**回归全量测试**（模拟器 6.2.1 / SDK 6.2.8），
  覆盖 12 个域；测到新现象只记录，测试结束后再审查与修复。
- 仍然**不做 Kotlin → C++ 性能重构**（[`ADR-0030`](../architecture/ADR-0030-kotlin-vs-native-hot-paths.md)）。

## 2. 阶段 1 · 回归测试

| # | 域 | 覆盖内容 | 结论 |
| --- | --- | --- | --- |
| 1 | 基线 / 冷启 | 进 Stage、`status`、星图冷启 | 正常；冷启点云在壳后初始化（Loop 1 修复生效） |
| 2 | 飞行 | 档位升降、推力、速度与限速读数 | 正常 |
| 3 | 舱内 / HUD | 面板收起、语言 zh/en、文字缩放 | 正常 |
| 4 | 舷窗编辑 | `porthole list / stack / undo / redo / move / attach` | 正常；`list` 有 1843 ms 排队（BUG-0049 家族残留） |
| 5 | 行星 / 地表 | `planet`、曲壳带、`surface where` | 正常 |
| 6 | 自动降落 | `land` → `landing start` → `DESCENT` → `DOCKED 5.000m` | 正常 |
| 7 | 起飞 | `landing takeoff` → `TAKEOFF`、`下降中=false` | 正常（Loop 1 修复生效） |
| 8 | 自动航线 | `route add 月球` → `route start` → 自动飞行 → 触地 → 起飞 | 正常 |
| 9 | 出舱 / 回舱 | 全虚拟 Stage 月面行走 → `board` 回舱 | 正常 |
| 10 | 星图 | 冷启点云、`view` 放大到星系层出点、`layer` 开关、航点 | 正常（Loop 1 修复生效） |
| 11 | 跃迁 / 深空 | 起飞后直接跃迁到深空（触发 `SYSTEM-DETACH`） | **发现 BUG-0214**：干扰与降落读数冻结、逃逸圈不消失 |
| 12 | 设置 / 预设 | `window`、语言、文字缩放、`preset flow` / `preset standard` | 正常；2K→4K 首次 1220 ms（BUG-0213 次数 +1） |

原始读数见 [`docs/review/loop2-audit-2026-11-27.md`](../review/loop2-audit-2026-11-27.md) §一。

## 3. 阶段 2 · 审查

| 项 | 结论 | 原则 |
| --- | --- | --- |
| A1 | `SYSTEM-DETACH` 分支早退，跳过 `applyProximity` 与 `updateLandingAssessment` ⇒ 两个派生读数冻结 | **P2 画面**（窗内逃逸圈仍画）+ **P1 状态因果** |
| A2 | 预设 2K→4K 首次 1220 ms，卡顿与贴图解码相关（未证实是否主线程） | 性能（延后） |
| A3 | `porthole list` 排队 1843 ms，属 BUG-0049 家族 | 性能（延后） |

设计对照：[`nav-sphere.md`](../design/nav-sphere.md) §5「不在范围时**不画**」——拆场后画圈属实施偏离。

## 4. 阶段 3 · 计划与阶段 4 · 实施

1. **P2**：拆场分支 `return` 前显式 `setSurfaceInterference(false, false)` + `updateLandingAssessment(全空)`。
2. **P3**：BUG-0213 补定向复现证据，次数 1 → 2，保持观察。
3. **不做**：贴图解码搬后台、`porthole` 上传优化（性能轮）。

改动：`tablet/PortholeEditorHost.kt` +14 行；文档 4 份；无新增源文件。

## 5. 验证

| 验证 | 结果 | 档位 |
| --- | --- | --- |
| 全量单测 | 432 类 / 4 152 例 / 0 失败 / 1 skipped | JVM 已验证 |
| 模拟器 · 拆场后读数 | `干扰=否 锥=否 离地=无`；`判定=NO_TERRAIN 离地=NaNm 天体=—` | 模拟器已验证 |
| 模拟器 · 拆场后逃逸圈 | `锥=否`，窗内不再画圈 | 模拟器已验证 |
| 模拟器 · 降落 / 起飞 / 出舱 | `DOCKED 5.000m` → `TAKEOFF` → 月面 → `board` | 模拟器已验证 |
| 模拟器 · 星图 / 舷窗 / 设置 | 全部正常，无异常日志 | 模拟器已验证 |
| 索引 | `python tools/index/build_index.py --check` 退出码 0 | 已验证 |

**未验证**：真机全部项；预设解码线程归属（需 `perf` 采样）。

## 6. 提交与快照

- 提交信息：`fix(tablet): 拆场归零干扰与降落读数；Loop 2 测试审查`
- 快照：`F:\gitsave\SpaceTraveler-snapshots\loop2\`（bundle + tree zip + `SNAPSHOT.md`）

## 7. 下一轮（Loop 3）计划

1. **定向回归**（重点，不必再重跑全部 12 域）：
   - 起飞 → 跃迁深空 → 拆场读数与逃逸圈（BUG-0214 复测清单）；
   - 冷启首次 `preset standard` 计时（BUG-0213）；
   - 星图冷启 / 放大 / 层级开关（BUG-0210 复测清单）；
   - 降落三段读数（BUG-0211 复测清单）。
2. 若定向回归无新生 bug ⇒ 结束循环，写最终汇总；若命中 ⇒ 按同一流程进入修复。

## 8. 注意事项

- 调试通道：`powershell -ExecutionPolicy Bypass -File tools\debug\send-command.ps1 "<指令>"`。
- 进 Stage：`am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true`。
- 拆场后**不要**再依赖 `contactBodyLabel` 判断"有没有地"——它已为 `null`，用 `landing status` 的 `判定=`。
