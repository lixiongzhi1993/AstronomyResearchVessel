# 交接：Loop 1（2026-11-27）—— 全量测试 / 模块审查 / 修复 / 验证

> 本文件是「测试 → 审查 → 修复 → 提交」循环**第 1 轮**的阶段性汇总。
> 落盘检查点（上下文压缩后从这里恢复）：`.tmp-cycle/loop1-checkpoint.md`。
> 修改清单与回滚方式：[`loop1-2026-11-27-modification-list.md`](loop1-2026-11-27-modification-list.md)。

## 1. 本轮范围

- 用户指令：全量全功能测试（模拟器）→ 记录 bug 不当场修 → 审查 bug 涉及模块 → 阶段性汇总 + 第一性原理计划 →
  实施 + 验证 → 提交 + 摘要 + 快照 → 重复，直到无新生 bug 或满 5 轮。
- 本轮不参与决策、不弹窗；**不做 Kotlin → C++ 性能重构**（决议见
  [`ADR-0030`](../architecture/ADR-0030-kotlin-vs-native-hot-paths.md)，迁移留待后续会话）。

## 2. 阶段 1 · 全量测试（模拟器 6.2.1 / SDK 6.2.8）

12 个域，逐域执行调试指令并留存日志（都在 `.tmp-cycle/`，`log-*` = logcat 切片，`steps-*` = 指令与回执）：

| # | 域 | 覆盖内容 | 结论 |
| --- | --- | --- | --- |
| 1 | 基线 / 冷启 | 进 Stage、`status`、`help`、索引读数 | 发现 E3/E4（光点层空云） |
| 2 | 飞行 | 档位、推力、自动锁定、速度读数 | 正常 |
| 3 | 舱内 / 房间 | 舷窗、窗内容、HUD 收起 | 正常 |
| 4 | 行星 / 地表 | `planet`、`surface where`、曲壳带 | 正常 |
| 5 | 降落 | `land 150` → `landing start` 全流程 | 发现 E5（`下降中=true`） |
| 6 | 停靠 | `DOCKED` 读数与再入闸门 | 同上 |
| 7 | 起飞 | `landing takeoff` → `TAKEOFF` → 超巡 | 同上 |
| 8 | 自动航线 | `route start` + 轮询 | 正常 |
| 9 | 出舱 | `egress` 全 Stage 白名单 | 正常 |
| 10 | 宇宙 / 目标 | `target find`、星表查询 | 正常 |
| 11 | 星图 | `starmap status` / `view` / `layer` / 航点 / 联动 | 发现 E1/E2（光点层永不出现 + 误报） |
| 12 | 跃迁 / 窗口 / 设置 | `warp`、`window`、`preset` | 发现 E6（脚本吞 400）、E7（预设偶发超时，未复现） |

E1–E7 的原始读数见 [`docs/review/loop1-audit-2026-11-27.md`](../review/loop1-audit-2026-11-27.md) §一。

## 3. 阶段 2 · 审查（bug 涉及模块）

权威文本：[`docs/review/loop1-audit-2026-11-27.md`](../review/loop1-audit-2026-11-27.md)。

| 项 | 结论 | 原则 |
| --- | --- | --- |
| A1 | 光点层只有"替换"出口、没有"创建"出口；开局空云后 `maybeRebuild` 永久短路 | **P2 画面**（整层不见）+ **P1 可恢复性** |
| A2 | 空云替换不记账 ⇒ 每个建件闸门白跑一次后台生成 | P1 因果连续 |
| A3 | 建件异常被 `runCatching` 吞掉，只表现为"没有这一层" | P3 可诊断性 |
| A4 | `landing status` 把"在接近流程里"读成"下降中" | P3 |
| A5 | `send-command.ps1` 遇 4xx 抛异常、吞掉回执正文 | P3（开发者体验） |
| A6 | 画质预设偶发 > 1.8 s，未复现 | — |

设计对照：`navigation.md` §2.4 第 152 行"缩小时收到 1 像素后消失，放大到该点自己的上限后停"
**隐含"放大后会回来"**，而实现回不来 ⇒ 实施偏离设计，不是风格差异。

## 4. 阶段 3 · 计划（第一性原理排序）

1. **P2**：`StarMapRig` 增加创建出口（`dotsMesh == null` 且取景变了 ⇒ 补建，与建件闸门同档 2.5 s，同签名不重复）。
2. **P1**：空云也写内容签名，止住重复后台生成。
3. **诊断**：`debugKnowsLayer` 区分"层名不认识"与"层还没建"。
4. **读数**：`下降中` 改为 `APPROACH/DESCENT` 才算（内部闸门语义不动）。
5. **工具**：脚本读 400 响应体并原样打印。
6. **不做**：预设贴图解码搬后台（与后续 C++ 迁移重叠，见 ADR-0030）。

## 5. 阶段 4 · 实施与验证

改动清单：[`loop1-2026-11-27-modification-list.md`](loop1-2026-11-27-modification-list.md)。
缺陷记录：BUG-0210（已修复）、BUG-0211（已修复）、BUG-0212（已修复）、BUG-0213（观察中）。

| 验证 | 结果 | 档位 |
| --- | --- | --- |
| 全量单测 | 432 类 / 4 152 例 / 0 失败 / 1 skipped | JVM 已验证 |
| 索引 | `python tools/index/build_index.py --check` 退出码 0 | 已验证 |
| 模拟器 · 补建 | 强制落空 → `starmap view 0.02` → 2.6 s 后 `245 点 / 980 顶点` | 模拟器已验证 |
| 模拟器 · 冷启 | `2746 点 / 10984 顶点（CLUSTER_REGION）` | 模拟器已验证 |
| 模拟器 · 读数 | `DESCENT` true / `DOCKED` false / `TAKEOFF` false | 模拟器已验证 |
| 模拟器 · 工具 | `nav target` → 原样打印 `error: …`，exit=1 | 模拟器已验证 |

**未验证**：真机全部项；`createWithMeshModel` 抛异常出口；A6 的冷启首次 4K 切换计时。

## 6. 阶段 5 · 提交与快照

- 提交：本轮工作树（代码 + 文档 + 索引）一次性提交，提交信息见 `git log --oneline -1`。
- 快照：`F:\gitsave\SpaceTraveler-snapshots\loop1\`
  - `SpaceTraveler-loop1.bundle`（`git bundle --all`，含历史，可独立 clone 验证）
  - `SpaceTraveler-loop1-tree.zip`（HEAD 的 tracked 文件树，直接解压对照）
  - `SNAPSHOT.md`（提交号、时间、校验）

## 7. 下一轮（Loop 2）计划

1. **回归全量测试**（重点）：星图（光点层冷启 / 空云补建 / 层诊断 / 联动）、降落-停靠-起飞读数、跃迁-到站、
   出舱、预设切换计时（A6 冷启首次 4K）。
2. 每个域都要在**本轮修复后的包**上重跑；重点判据：
   - 冷启日志必须有 `STARMAP: 光点层建好 N 点` 且 N > 0；
   - 若出现 `光点层为空`，`starmap view 0.2` 必须补建成功；
   - `landing status` 三段读数正确；
   - `preset standard` 首次切换 ≤ 800 ms（否则 A6 升级为立项）。
3. 若无新生 bug ⇒ 结束循环；若有 ⇒ 进入 Loop 2 的审查 / 计划 / 修复。

## 8. 注意事项（下一轮别踩）

- 进 Stage 必须 `am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true`。
- 调试通道：`powershell -ExecutionPolicy Bypass -File tools\debug\send-command.ps1 "<指令>"`；被拒时会原样打印原因。
- 补建与既有建件队列共用闸门：真机上补建可能顺延一档（真机复测时留意）。
- 临时强制落空的改动（`STARMAP-TEMP`）已全部撤回，勿再留在代码里。
- `.tmp-cycle/StarMapRig.kt.bak` 是实验前的备份，不属于仓库内容。
