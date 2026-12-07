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

## 待补

- 无。`environment-setup.md` 已于 2026-10-30 补齐（安装步骤、版本配套关系、三个必踩的坑、
  换机清单），并承接了原先散落在 `README.md` 第 6 节的迁移细节。
