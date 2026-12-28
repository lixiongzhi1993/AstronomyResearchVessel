# 开发经验与交接记录

这里放几类文档，都是**过程记录**，不是规格：

| 文件 | 内容 | 谁写 |
| --- | --- | --- |
| `environment-setup.md` | 开发环境搭建、版本决策偏差、迁移到新机器的步骤 | 人工或 agent |
| `portable-dev-environment.md` | **搬机手册**：复制清单（哪些搬、哪些不搬、体积）、新机器 10 步、模拟器更新 3 条路径、逐子工程构建命令、验收清单、故障排查 | 人工或 agent |
| `handoff-YYYY-MM-DD.md` | 「交接会话」技能的产出：变更、总结、未完成、注意事项 | `handoff-session` 技能 |
| `handoff-YYYY-MM-DD-<主题>.md` | 同一天有多轮互不重叠的会话时各写一份，主题写本轮的核心（例：`-telescope`、`-session2`、`-blackhole-gasgiant`）。**不要追加到别人的那份里**，两轮的未完成工作会混在一起 | 同上 |
| `handoff-YYYY-MM-DD-loopN.md` + `loopN-YYYY-MM-DD-modification-list.md` | 自主循环任务（测试→审查→修复→提交）第 N 轮：阶段性汇总 + 修改摘要清单（含回滚方式） | agent |
| `iterations/<run-id>/` | 「自主迭代」技能运行账本：`state.json`（任务 / 卡点唯一状态源）、`ctx-NN.md`（上下文检查点）、`research-NN-*.md`（卡点调研）、`final-report.md`（收尾报告） | `autonomous-iteration` 技能 |

## 跨项目导出（可整文件复制）

| 文件 | 内容 | 何时用 |
| --- | --- | --- |
| `2026-11-14-gpu-and-emulator-upgrade-guide.md` | 模拟器 **6.1.0 → 6.2.1** 升级步骤 + GPU 能力报告、四条使用路线、验证方法与坑位 | 另一个旧项目要升级模拟器，或要使用 6.2 的 GPU API 时，整文件复制过去 |

> 导出件是**快照**，不是第二份知识库：平台事实仍以 `docs/knowledge-base/` 为准；
> 复制到旧项目后，若现场实测冲突，以旧项目实测为准，并回写旧项目自己的知识库。

## 唯一事实来源

不要把规格抄进这里，引用即可：

| 内容 | 权威位置 |
| --- | --- |
| 平台与赛道决策 | [`ADR-0001`](../architecture/ADR-0001-platform-and-track.md) |
| 算法来源与参数 | [`ADR-0002`](../architecture/ADR-0002-universe-generation.md) |
| 环境事实 | [`README.md` 第 6 节](../../README.md) |
| **搬机 / 重建环境** | [`portable-dev-environment.md`](portable-dev-environment.md) |
| 需求与状态 | [`docs/requirements/index.md`](../requirements/index.md) |
| 缺陷现象 / 根因 / 复现次数 / 回归锁 | [`docs/bugs/README.md`](../bugs/README.md) |

## 验证状态

- 2026-12-28 [项目交接与恢复入口](handoff-2026-12-28.md)汇总 [v1.0.3 签名包及辅助测试](../testing/release-103-rc4/report.md)与 [v1.0.4 首轮导航修正](../changes/2026-12-28-navigation-104.md)。前者整体验收未通过，后者仅完成定向验证。

- 2026-12-18 [行星光照](../bugs/BUG-0409-planet-disc-lighting.md)的 111 项相关单测及模拟器昼夜、翻滚对照通过，真机待验。索引校验已通过。[空间授权失焦](../bugs/BUG-0410-permission-focus-anr.md)有主线程同步装配记录，[浏览器子进程超时](../bugs/BUG-0400-browser-process-start-anr.md)第 2 次复现，具体阻塞函数待查。两项 ANR 均未修复。

- 2026-12-18 [飞越后中央屏航点显示](../bugs/BUG-0407-flyby-aim-preview.md)已通过模拟器读数和 JVM 回归，索引校验通过。真机待验。

- 2026-12-17 [恒星盘面朝向](../design/universe-visuals.md)已通过恒星模块 113 项单元测试。索引校验已通过，模拟器与真机视觉复验待做。

- 2026-12-17 [飞越、起降与跨系往返](../testing/flight-1217/README.md)已在模拟器复测，最终起飞至地球上空 100 m。索引校验已通过，真机待验。
- 2026-12-16 [沉浸式星图](../changes/2026-12-16-immersive-chart.md#4-验证)的索引校验已通过。脚本未提取 `TierTargetKind.kt` 的扩展属性和 `ContentSpaceInput.kt` 的可空接收者扩展函数，两个文件均可从[文件索引](../index/files.md)查找。

## 待补

- 无。`environment-setup.md` 已于 2026-10-30 补齐（安装步骤、版本配套关系、三个必踩的坑、
  换机清单），并承接了原先散落在 `README.md` 第 6 节的迁移细节。
