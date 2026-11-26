# Loop 1 修改摘要清单（2026-11-27）

> 用途：本轮"测试 → 审查 → 修复 → 提交"循环的**回滚索引**。每条写清"改了什么 / 为什么 / 怎么验"。
> 回滚方式见 §5；项目级缺陷记录见 [`docs/bugs/BUG-0210`](../bugs/BUG-0210-starmap-dots-layer-never-built.md) 起三条。

## 1. 代码 · 新增

| 文件 | 内容 | 为什么 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/starmap/StarMapRebuildGate.kt` | `StarMapRebuildSignature` + `starMapSignature()` + `starMapNeedsRebuild()`；容差 `DOTS_REBUILD_ZOOM_TOLERANCE = 0.05` / `DOTS_REBUILD_FOCUS_TOLERANCE = 0.12` | 光点层的创建与替换必须共用一份"要不要重建"的判据；`null` 签名 = 还没有网格 ⇒ 必须重建（BUG-0210 根因） |
| `app/src/test/java/com/spacetraveler/starmap/StarMapRebuildGateTest.kt` | 8 例：空签名 / 缩放漂移 / 焦点漂移 / 层级切换 / 示踪版本 / 同取景不重建 | 把"永不出现"变成 JVM 可断言的回归锁 |

## 2. 代码 · 修改

| 文件 | 改了什么 | 为什么 / 风险 |
| --- | --- | --- |
| `starmap/adapter/StarMapRig.kt`（+259 行） | ① `builtSignature` 取代散的 `buildZoom/buildFocus...` 字段；② `maybeRebuild` 在没有网格时走 `requestDotsCreate`（建件闸门 2.5 s、队列非空先等、同一签名不重复发）；③ 新增 `createDotsLayer`：开局与补建共用，空云 / 建件失败 / 材质失败三条出口都写签名 + `Log`；④ `applyDots` 空云也写签名（止住每闸门重跑后台生成）；⑤ 新增 `debugKnowsLayer` / `debugLayerKey` | 唯一功能变化是"能补建"；上传/替换路径不动。风险点：补建与既有建件队列共用闸门，真机上可能顺延一档 |
| `starmap/adapter/StarMapSandboxHost.kt`（+15 行） | `debugSetLayerVisible` 改用 `debugKnowsLayer`：层名不认识 / 层还没建 分开报 | 诊断文案，无行为变化 |
| `tablet/PortholeEditorHost.kt`（+16 行） | 新增 `landingDescendingNow`（仅 `APPROACH`/`DESCENT`）；`landingModeStatusLine` / `landingDiskStatusLine` 的 `下降中=` 改用它 | 内部闸门仍用 `landingDescentActive`（`isActive`），语义未动 |
| `debug/command/DebugCommandParser.kt`（±2 行） | `starmap layer` 参数缺失提示补 `waypoints` | 提示与实现对齐 |
| `tools/debug/send-command.ps1`（+35 行） | `[System.Net.WebRequest]` + 读 `WebException.Response` 流；4xx 时原样打印服务端 `error: …` 并 `exit 1` | 排查 BUG-0210 时被 400 的壳挡住过一轮 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapPointCloudTest.kt`（+23 行） | 新增 `低质量群开局一个点都画不出放大后必须画出` | 锁住"空云合法但必须能补建"的取景前提 |

## 3. 文档

| 文件 | 内容 |
| --- | --- |
| `docs/bugs/BUG-0210-starmap-dots-layer-never-built.md` | 新：光点层可永久不出现（一级，已修复 · 模拟器已验证） |
| `docs/bugs/BUG-0211-landing-status-docked-read-as-descending.md` | 新：停靠 / 起飞读数报"下降中"（已修复） |
| `docs/bugs/BUG-0212-debug-script-swallows-http-400-body.md` | 新：调试脚本吞 400 正文（已修复） |
| `docs/bugs/README.md` | 症状表 +3 行、索引表 +3 行 |
| `docs/review/loop1-audit-2026-11-27.md` | 新：本轮审查报告（A1–A6） |
| `docs/changes/2026-11-27-starmap-dots-recovery-and-landing-readout.md` | 新：设计口径（空云合法 + 唯一创建出口 + 2.5 s 补建）与读数语义拆分 |
| `docs/changes/README.md` | 索引 +1 行 |
| `docs/design/navigation.md` §2.4 | 追加一条实现约束（同上） |
| `docs/architecture/ADR-0030-kotlin-vs-native-hot-paths.md` | 新：Kotlin → C++ 迁移的边界与时点（本轮不实施，仅记录决议） |
| `docs/index/files.md` / `symbols.md` / `symbols.json` | 索引：新增 2 个文件行（人写探针）+ 符号重生成；`--check` 通过 |
| `docs/handover/handoff-2026-11-27-loop1.md` | 新：本轮阶段性汇总（测试 / 审查 / 修复 / 下一轮计划） |
| 本文件 | 新：修改摘要清单 |

## 4. 验证结果

| 手段 | 结果 |
| --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **432 类 / 4 152 例 / 0 失败 / 1 skipped**（skip 为性能粗筛，按设计） |
| `python tools/index/build_index.py --check` | 退出码 **0** |
| 模拟器 · 光点层补建 | 强制落空 → `starmap view 0.02` → 2.6 s 后 `光点层建好 245 点 / 980 顶点`，`点云=` 出现实体且 `可见=true` |
| 模拟器 · 正常冷启 | `光点层建好 2746 点 / 10984 顶点（CLUSTER_REGION，视半径 56.65 Gly）` |
| 模拟器 · 起降读数 | `DESCENT` → `下降中=true`；`DOCKED` → `false`；`TAKEOFF` → `false` |
| 模拟器 · 诊断文案 | `starmap layer tier off` → "还没建出来（这一层存在…）" |
| 模拟器 · 调试脚本 | `nav target` → `error: nav target 需要子指令：…`，exit=1 |

未验证：真机全部项；`createWithMeshModel` 抛异常那条出口；A6 画质预设卡顿（未复现，仅建档观察）。

## 5. 回滚

| 方式 | 位置 |
| --- | --- |
| git 提交 | 本轮结束时的提交（见 `git log --oneline -1`；提交信息 `fix(starmap,tablet,debug): ...`） |
| 提交前状态 | 上一个提交 `9bc64bf`（纯文档） |
| 项目副本 | `F:\gitsave\SpaceTraveler-snapshots\loop1\SpaceTraveler-loop1.bundle`（`git bundle` 全历史）+ `SpaceTraveler-loop1-tree.zip`（tracked 文件树，可直接解压对照） |
| 回滚命令 | `git reset --hard 9bc64bf`（回到提交前）或 `git checkout <本轮提交>`；bundle 用 `git clone SpaceTraveler-loop1.bundle` 独立验证 |

不含 `docs/emulator/`（24 GB AVD 二进制，按规则不入库、不拷贝）。
