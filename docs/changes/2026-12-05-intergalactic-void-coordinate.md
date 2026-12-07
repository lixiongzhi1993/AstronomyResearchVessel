# 修改报告：团外深空的位置口径（锚点 + 向量位移）与读档还原

- 日期：2026-12-05
- 触发：用户选题（BUG-0198 方案 B1 拍板）+ 实现过程中的两次实测发现
- 影响面：设计 · 代码（`math` / `galaxy` / `warp` / `flight` / `tablet`）；不改存档格式

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 团外深空（三级层级全空）**没有位置表达**：`StarMapTargets.positionOfLocation` 返回 `null` | 位置 = **越界锚点 + 盘外位移向量**，由 `FlightSession.intergalacticPositionLy()` 给出 | BUG-0198 §10 方案 B1；用户 2026-12-05 选定 `b1` |
| 2 | 设计新增 | 写盘在"星图无坐标"时跳过 | 团外深空用会话坐标写盘，**不再跳过** | 同上（玩家回不了家的直接原因） |
| 3 | 设计新增 | 读档只认"有行星系"的存档 | 新增"三级全空 + 坐标有效"分支：拆掉默认开局的太阳系、装回锚点、`SkyProfile.VOID` | 同上 |
| 4 | 口径收紧 | `resolveRestoredVoidScene` 判 `systemId == null` 就算团外深空 | **只认三级全空**（`BodyAddress.isEmpty`） | 2026-12-05 实测：团内虚空存档 `chart:group/95594 / - / -` 被当团外深空还原，窗外只剩深空（§2.2） |
| 5 | 口径补齐 | 锚点 = 星图位置缩放到盘外半径；位置在原点时**原样返回** | 位置落在原点（母星系）时按**航向 × 盘外半径**补方向 | 2026-12-05 实测：越界写盘 `全局=(0,0,0)`，重启被当坏数据丢掉（§2.3） |
| 6 | 术语 | 「团外深空」只在文档里出现，代码没有判据 | `WarpLocation.isIntergalacticVoid`（三级全空） | 反例：团内虚空的 `galaxyId` 也是 `null`，不能拿它当判据 |

## 2. 每条变更的展开

### 2.1 团外深空的位置表达

- **原来的设计**：层级三级是唯一的"位置身份"。三级全空 ⇒ 星图解析不出坐标 ⇒ 写盘 `skipSave("星图无坐标")`、`HomeReturnTargets` 两处更新点都进不去。`docs/bugs/BUG-0198` §1 记录了这一整条链。
- **新的设计**：
  - 越界那一帧（`crossGalaxyBoundary` / `exitWarpToVoid`）在**清层级之前**取一次**锚点**：`UniversalPosition`（光年，原点 = 银心）。
  - 之后每帧按 `艘位移 = Σ(船头方向 × 该帧光年)` 累加（`math/IntergalacticOffset`）。**不用**"标量里程 × 当前船头"：转一次向就会把走过的折线抹平。
  - `intergalacticPositionLy() = 锚点 + 位移`，只在 `isIntergalacticVoid` 为真时可用；一回到星系内就让位给星图口径（**不允许两份答案并存**）。
  - 写盘、返航目标、读档还原三处都读这一份。
- **为什么不是"加法位移向量"的锚点**：`GalacticOdometry` 追踪的是**半径**，判越界也用它；星图的原点就是星系中心，所以把"越界半径"套到"星图方向"上最省假设。切向分量的偏差已知并写在 `IntergalacticAnchor` 的 KDoc 里。
- **影响**：`flight/FlightSession.kt`、`galaxy/IntergalacticAnchor.kt`（新）、`math/IntergalacticOffset.kt`（新）、`tablet/PortholeEditorHost.kt`。
- **没覆盖的**：团外深空里"附近有哪些星系"仍是空（`SkyProfile.VOID` 的团成员列表在 `clusterId == null` 时为空），属 B2。

### 2.2 只有三级全空才拆世界层

- **原来的设计**：`resolveRestoredVoidScene` 的判据是 `save.address.systemId == null`。
- **新的设计**：再加 `BodyAddress.isEmpty`（`clusterId` / `galaxyId` / `systemId` 全为 `null`）。团内虚空（有 `clusterId`）、星系内（有 `galaxyId`）的存档**不**走这条分支。
- **为什么改**：2026-12-05 模拟器实测，旧存档 `chart:group/95594 / - / -` 被当成团外深空还原：`teardownSystemScene` 拆掉太阳系、窗外切 `VOID` —— 层级明明还在团里。
- **影响**：`PortholeEditorHost.resolveRestoredVoidScene`。
- **不变式**：**拆世界层的前提是"层级里什么都没有"**。

### 2.3 母星系在原点时按航向补半径

- **原来的设计**：`IntergalacticAnchor.of(base, targetRadiusKpc)` 在 `base` 半径 ≤ 1 ly 时原样返回（"没有方向可缩放"）。
- **新的设计**：加第三个参数 `fallbackDirection`（船头，天球系）；基线在原点时返回 `单位化(方向) × 目标半径`。方向为零向量时仍原样返回（不编方向）。
- **为什么改**：母星系的星图坐标**就是原点**。实测越界写盘 `全局=(0.000, 0.000, 0.000) ly`，重启按"距原点 1 ly 内 = 坏数据"丢掉 ⇒ 越界位移照样全丢。
- **口径统一**：组合根新增 `voidAnchorOf(location, heading)`，产品路径（`advanceGalaxyBoundary`）与调试路径（`galaxy boundary cross`）以及会话内注入（`exitWarpToVoid`）都走它；半径优先取 `GalacticOdometry.boundaryRadiusKpc`，未跟踪时按 `盘半径 × 1.30`。
- **影响**：`galaxy/IntergalacticAnchor.kt`、`PortholeEditorHost.voidAnchorOf`、`FlightSession` 构造注入。
- **踩坑**：第一版把"方向向量长度"与 `ORIGIN_TOLERANCE_LY`（光年）比较，单位向量长度 1.0 ≤ 1 ly ⇒ 永远补不上；单测抓到后改用独立的 `MIN_DIRECTION_LENGTH = 1e-6`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0198`](../bugs/BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md) | 状态 → 已修复；复现次数 1 → 2；新增 §11（实现清单 / 两个新缺陷 / 模拟器验证 / 复测清单 / 未覆盖） |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表与索引表两行更新（关键词补 `全局=(0,0,0) ly`、`SAVE: 已还原团外深空`；状态、锁、验证） |
| [`docs/changes/README.md`](../changes/README.md) | 本报告索引一行 |
| [`docs/design/navigation.md`](../design/navigation.md) §3.3 | 新增「团外深空的位置口径（2026-12-05 拍板并落地，方案 B）」8 条规则表 + 已知误差 |
| [`docs/requirements/index.md`](../requirements/index.md) 已定表 | 「团外深空的全局坐标」状态：未实现 → 已实现方案 B（`模拟器已验证`） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` | 全量 **586 套 / 5 496 例 / 0 失败 / 1 跳过**（2026-12-06 03:00 复跑，含本轮新增 20 例） | `模拟器已验证`（JVM 部分） |
| 纯函数锁 | `IntergalacticAnchorTest` 8 例 + `IntergalacticOffsetTest` 6 例 + `FlightSessionIntergalacticVoidTest` 6 例 | `模拟器已验证`（JVM） |
| 模拟器：越界 → 写盘 | `地址=- / - / - 全局=(0.000, -41581.015, -41581.019) ly`，\|r\| = 58 804 ly = 18.03 kpc × 3261.56，方向 = 船头 | `模拟器已验证` |
| 模拟器：重启还原 | `SAVE: 已还原团外深空 距离银心=58804.4 ly` + `SKY-PROFILE: 已应用虚空档`；写盘不再跳过 | `模拟器已验证` |
| 模拟器：返航目标 | `target find Milky` 命中，`target angle` 距离 59 千 ly，`target lock` 成功 | `模拟器已验证` |
| 真机 | — | `未验证` |

## 5. 未决问题

1. **团内虚空 / 星系内（有上层 id、没有行星系）的存档还原**：本轮只堵住"被误判成团外深空"，它们仍退默认开局。需要一个独立的还原分支（层级 + 星图坐标，不拆太阳系以外的东西）→ [BUG-0286](../bugs/BUG-0286-upper-level-only-save-restores-to-default.md)。
2. **切向锚点误差**：只按半径缩放，切向位移丢失（最大约一个盘半径）。要精确需先定"天球 → 星图"的方向契约。
3. **B2**：团外深空按坐标渲染邻近星系（`SkyProfile.VOID` 的团成员列表），属模拟扩展而非缺陷。
