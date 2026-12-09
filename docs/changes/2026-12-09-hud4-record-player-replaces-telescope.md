# 修改报告：hud-4 用「天体唱片机」替换「天文望远镜」

- 日期：2026-12-09
- 触发：用户反馈
- 影响面：需求 · 设计 · 代码（`hud` / `placement` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 舱内 hud-4 第四行是「天文望远镜」，进舱自动装在前墙 | 玩家清单第四行改为「天体唱片机」；进舱不再自动装望远镜 | 用户 2026-12-09：「玩家 hud-4 隐藏天文望远镜选项，替换为天体唱片机」 |

## 2. 每条变更的展开

### 2.1 清单第四行

- **原来的设计**（`docs/design/celestial-music-box.md` §8.1）：召唤入口是唱片工作室右下按钮，该按钮未做，只能 `music summon`。hud-4 第四行是天文望远镜，且 `HudInitialDeployment.cabin()` 含 `TELESCOPE`，进舱即装。
- **新的设计**：舱内可见四行是「平板电脑 / 星图 / 驾驶组件 / 天体唱片机」。点「天体唱片机」调用已有的 `MusicBoxSystem.summon`（眼前 1.6 m、高 1.2 m），再点调用 `dismiss`（收藏与唱片文件保留）。`TELESCOPE` 枚举、安装通道、`telescope` 调试指令保留，只是 `shipLabel` 置空，清单过滤掉空标签。进舱初始已放出集合不再含望远镜，避免没有按钮却装在墙上。
- **为什么改**：用户明确要求先做这一步，再做抓握标点。天体唱片机的召唤逻辑已经在 `MusicBoxSystem` 里。
- **影响**：`HudInventory.kt`、`PlacementRule.kt`（新增 `recordPlayer`，半尺寸 = 边界球半径 1.52 m，眼前出现、不进布置）、`PortholeEditorHost.deployRecordPlayer`、`HudDeckContentTest`、`ChartPresentationWiringTest`。设计 §8.1 / §15 与任务表 O2 同步。
- **没覆盖的**：唱片工作室右下「召唤」按钮仍未做。望远镜的安装、挖孔、抓握代码没有删。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/celestial-music-box.md` | §8.1 触发改为 hud-4；§7.1 图注与 §15 写明工作室按钮仍未做 |
| `docs/requirements/tasks-2026-12-08-record-player.md` | O2：hud-4 已接，工作室按钮仍开 |
| `docs/requirements/index.md` | 未完成项里的 O2 措辞 |
| `docs/changes/README.md` | 本行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 上述三套 | 通过（舱内四行文案、进舱不含望远镜与唱片机、每件物品都有放置行） | 未验证（头显上还没看这一行点下去是否召出装置） |

## 5. 未决问题

无。工作室里的召唤按钮按用户本轮范围不做。
