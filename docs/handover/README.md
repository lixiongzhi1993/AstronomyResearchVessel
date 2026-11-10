# 开发经验与交接记录

这里放两类文档，都是**过程记录**，不是规格：

| 文件 | 内容 | 谁写 |
| --- | --- | --- |
| `environment-setup.md` | 开发环境搭建、版本决策偏差、迁移到新机器的步骤 | 人工或 agent |
| `portable-dev-environment.md` | **搬机手册**：复制清单（哪些搬、哪些不搬、体积）、新机器 10 步、模拟器更新 3 条路径、逐子工程构建命令、验收清单、故障排查 | 人工或 agent |
| `handoff-YYYY-MM-DD.md` | 「交接会话」技能的产出：变更、总结、未完成、注意事项 | `handoff-session` 技能 |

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
