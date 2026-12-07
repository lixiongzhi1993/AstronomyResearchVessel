# BUG-0286：停在"有星系 / 有团、没有行星系"的位置，重启回默认开局

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-06 |
| 状态 | 观察中（已判玩家可达，还原分支未实现） |
| 复现次数 | 1（2026-12-05 构造 BUG-0198 D1 时暴露） |
| 影响模块 | `tablet`（组合根读档）/ `flight`（层级语义） |
| 回归锁 | 无。判据 = 构造这类存档冷启，日志不得出现 `走默认开局` |
| 相关文档 | [BUG-0198](BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md) §11.6 第 1 条；[`design/navigation.md`](../design/navigation.md) §3.3；[`changes/2026-12-05-intergalactic-void-coordinate.md`](../changes/2026-12-05-intergalactic-void-coordinate.md) §5 |

## 1. 现象（关键词优先）

> **本次发现**（修 BUG-0198 D1 时）：构造存档 `chart:group/95594 / - / -` 冷启动，窗外被拆成空深空；
> 堵住误判之后，这类存档又回到"默认开局（太阳系）"，玩家的位置直接丢了。

| 关键词 | 说明 |
| --- | --- |
| 停在团里重启回太阳系 / 星系内虚空重启丢位置 | 玩家会怎么说 |
| `chart:group/95594 / - / -` / `团/星系/-` / 只有上层 id | 存档地址形态 |
| `走默认开局` / `SAVE: 行星系 null` / 没有行星系就还原不了世界层 | 日志串 |
| `resolveRestoredFlightScene` 返回 null / `resolveRestoredVoidScene` 返回 null | 代码入口 |
| 团内虚空 / 星系内虚空 / 半路拉杆停下来的位置 | 触发场景 |

**可观察的行为**（代码路径已确认，模拟器只验到"不再拆世界层"）：

- 存档里有 `clusterId` 或 `galaxyId`、但没有 `systemId` 时，两个还原分支都拒收：
  - `resolveRestoredFlightScene`：`systemId == null` ⇒ 直接 `null`（KDoc 写明"半还原比不还原更糟"）；
  - `resolveRestoredVoidScene`：要求 `BodyAddress.isEmpty`（三级全空）⇒ 有上层 id 也不收。
- 结果走默认开局，`SkyProfile` 落回行星系，玩家上一轮的位置、姿态、档位全部丢失。

**不成立的行为**（用来排除误解）：

- 不是写盘丢了：`writeFlightSave` 正常写了 `address=chart:group/95594 / - / -` + `positionLy`。
- 不是团外深空那条分支的问题：那条已由 BUG-0198 修好，且判据互斥（三级全空才走）。
- 不是"存档格式坏了"：同样的地址在上一版会被误判成团外深空（D1），说明字段可读。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`） |
| 前置 | 飞到一个"有团 / 有星系、没有行星系"的位置（跃迁半路拉杆，或在虚空里飞一段）并落盘 |
| 步骤 | 1. `am force-stop com.spacetraveler` 2. `am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true` 3. 看 `SAVE:` 系列日志 |
| 触发概率 | 必现（代码路径确定：两个分支都返回 null） |

## 3. 根因

**一句话**：还原的判据只有"有行星系"和"三级全空"两种，**中间那一档（有上层 id、没有行星系）没有还原分支**。

- 根因 A（`PortholeEditorHost.resolveRestoredFlightScene`）：`systemId == null` 直接返回 `null`，
  连"层级还在、只是在星系内某处"这种情况也不看。
- 根因 B（`PortholeEditorHost.resolveRestoredVoidScene`）：判据收紧到 `BodyAddress.isEmpty`（BUG-0198 D1），
  把团内 / 星系内的虚空排除在外 —— 这是对的（它们不该被拆成空深空），但没给它们另一条路。
- 结构性原因：位置表达只有"行星系坐标"和"团外深空的锚点 + 位移"两套，
  **星系内 / 团内的位置**没有定义（`StarMapTargets.positionOfLocation` 对只有上层 id 的层级能给出什么，未确认）。

**为什么以前没发现**：越界档之前，半路拉杆停在"团/星系/行星系"这一级（有系统 id）能还原；
只有飞到"更空的层级"才暴露，而这需要主动越界或在虚空里飞。

## 4. 修复

**尚未修复**。前置要先把设计口径定下来（见 §9），再改还原分支。

**目标不变式**（写成可断言的形式）：

> 任何"写盘成功"的地址，冷启动后都必须能还原到同一层级、同一位置；不允许出现
> "写得出、读不回"的组合。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 读码：两个还原分支的判据 | 都拒收"有上层 id、无 `systemId`" | — |
| 模拟器：构造 `chart:group/95594 / - / -` 冷启 | 不再被拆成空深空（BUG-0198 D1 已修） | `模拟器已验证` |
| 模拟器：这类存档的完整还原 | 未做（修复后要重验） | `未验证` |

**未验证的部分**：真实的"星系内虚空"存档（由产品路径产生，而不是手改 XML）是否也带 `positionLy`；
团层与星系层还原时窗外该显示什么。

## 6. 复测清单（修好之后）

```powershell
# 1. 构造 / 取得一份"有上层 id、无行星系"的存档
adb shell "run-as com.spacetraveler cat shared_prefs/flight_save.xml"
# 2. 冷启
adb shell am force-stop com.spacetraveler
adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true
# 3. 判据
adb logcat -d | Select-String "SAVE:|SKY-PROFILE:"
```

人工 / 日志判据：

- 不得出现 `SAVE: … 走默认开局` / `行星系 null`；
- 必须出现一条"已还原 <层级>"的日志，且 `SKY-PROFILE` 与存档层级一致；
- `target find` 能给返航目标（有星系时该星系可锁）。

## 7. 踩坑教训

1. **"写得出、读不回"是最难被发现的存档缺陷**：写盘侧有日志（`FLIGHT-SAVE: 已写盘`），
   读档侧只在"还原成功"时打日志，失败就悄悄走默认开局。
2. **判据收紧时要同时问"那这种情况走哪条路"**：BUG-0198 D1 把团内虚空从团外深空分支踢出去是对的，
   但没给它落点，于是从"错还原"变成"不还原"。
3. **层级是位置身份的一部分**：只修坐标不修层级，或者只修层级不修窗外的天图，都会留下半还原。

**如果只能留一句**：写盘成功的每一种地址形态，都必须有对应的还原分支，否则就是在悄悄丢玩家的位置。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 模拟器 | 构造 `chart:group/95594 / - / -` 冷启 | —（首次） | — |

## 9. 未决 / 边界

- **窗外该显示哪一档**：团内虚空（有 `clusterId`）→ 团的天图？星系内（有 `galaxyId`、无 `systemId`）→
  星系天图（`SkyProfile.GALAXY`）？这是产品口径，**未定之前不要动还原分支**。
- **位置怎么表达**：层级 + `positionLy`（星图坐标）够不够？星系内的近距离位置（相对某颗恒星几十 ly）
  是否需要更细的表达，未定。
- **与 B2 的关系**：B2 是"团外深空渲染邻近星系"，本记录是"有上层 id 的虚空还原"。两者都要动
  `SkyProfile`，可以一起设计但不要混成一条修复。
