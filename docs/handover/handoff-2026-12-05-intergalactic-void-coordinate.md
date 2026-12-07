# 交接：团外深空坐标闭环（BUG-0198 方案 B1，第十轮，2026-12-05）

> 会话范围：2026-12-05 23:4x → 2026-12-06 03:0x。承接第九轮的口径变更
> （[`changes/2026-12-05-scope-functionality-over-visuals.md`](../changes/2026-12-05-scope-functionality-over-visuals.md)：
> 观感归专门分支，本项目只认功能完整性 / 交互 / 架构 / 性能）。
> 条目索引 [`requirements/notes-2026-12-05.md`](../requirements/notes-2026-12-05.md) 第十轮；
> 设计变更 [`changes/2026-12-05-intergalactic-void-coordinate.md`](../changes/2026-12-05-intergalactic-void-coordinate.md)；
> 口径正文 [`design/navigation.md`](../design/navigation.md) §3.3「团外深空的位置口径」；
> 缺陷 [`bugs/BUG-0198`](../bugs/BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md)（§11 为本轮实现）。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

选题与方案由开发人员拍板：**b0198 + b1**（锚点 + 位移向量，不改存档格式），附加 `silent`
（本轮不做 HUD 返航引导，只要目标可锁、存档能还原）。

| # | 改动 | 路径 |
| --- | --- | --- |
| 1 | 新增 `WarpLocation.isIntergalacticVoid`：**三级全空**才算团外深空；团内虚空（`clusterId != null`）明确排除 | `app/src/main/java/com/spacetraveler/warp/WarpTargeting.kt` |
| 2 | 新增 `IntergalacticAnchor`：越界那一帧把"盘内径向距离"按半径比例折成星图光年坐标；`base` 在原点时用 `fallbackDirection × 盘外半径` 兜底 | `app/src/main/java/com/spacetraveler/galaxy/IntergalacticAnchor.kt`（新） |
| 3 | 新增 `IntergalacticOffset`：三分量光年位移，`advancedBy(航向, 本帧里程)` **按分量**累加（转向不丢已飞路径） | `app/src/main/java/com/spacetraveler/math/IntergalacticOffset.kt`（新） |
| 4 | `FlightSession`：构造参数 `chartPositionLyOf`；`crossGalaxyBoundary(anchorLy)` 在**清层级之前**取锚点；`exitWarpToVoid` 对团外深空查询锚点；`accumulateOdometer` 积分 `voidOffset`；新增唯一读出口 `intergalacticPositionLy()` | `app/src/main/java/com/spacetraveler/flight/FlightSession.kt` |
| 5 | 组合根：注入 `chartPositionLyOf` / `voidAnchorOf`；新增 `resolveRestoredVoidScene`（判据 `BodyAddress.isEmpty`）与 `applyRestoredVoidScene`；抽出 `teardownSystemScene`；`writeFlightSave` 在星图无坐标时回落到全局光年坐标 | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |
| 6 | 新增回归锁 20 例：`IntergalacticAnchorTest` 8、`IntergalacticOffsetTest` 6、`FlightSessionIntergalacticVoidTest` 6 | `app/src/test/java/com/spacetraveler/{galaxy,math,flight}/` |
| 7 | `HostBudgetTest` 棘轮：组合根函数上限 511 → **513**，逐条写 `voidAnchorOf` / `chartPositionLyOf` / `resolveRestoredVoidScene` / `applyRestoredVoidScene` / `teardownSystemScene` 的理由 | `app/src/test/java/com/spacetraveler/architecture/HostBudgetRules.kt` |
| 8 | 文档：BUG-0198 §11（实现 + D1/D2 两处过程缺陷 + 证据 + 未覆盖）、`bugs/README.md` 两表、修改报告、`design/navigation.md` §3.3、`requirements/index.md` 状态、notes 第十轮、索引 | 见文首链接 |
| 9 | 收尾时发现并修掉工具缺陷：索引生成器在 Windows 上把整份文件写成 CRLF（`git diff` 变几万行假改动）。三处 `write_text` 加 `newline="\n"`，`--check` 增 CRLF 告警，已污染文件按字节归一化 | `tools/index/build_index.py`、[BUG-0285](../bugs/BUG-0285-index-generator-writes-crlf.md) |

**没有改**：`FlightSave` 存档格式（仍是 v1 的 `address` + `positionLy`）、`HomeReturnTargets` 的接口、
任何地形 / 云 / 水体 / 着色器（按第九轮口径归专门分支）。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | **586 套 / 5 496 例 / 0 失败 / 1 跳过**（2026-12-06 03:00 复跑，本轮收尾前重跑一次） | `模拟器已验证`（JVM） |
| 越界写盘 | `FLIGHT-SAVE: 已写盘（层级变化）地址=- / - / - 全局=(0.000, -41581.015, -41581.019) ly`；`\|r\| = 58 804 ly = 18.03 kpc × 3261.56`，方向 = 船头 `(0, −0.707, −0.707)` | `模拟器已验证` |
| 冷启动还原 | `SAVE: 找到团外深空存档 … -> 可还原` → `已还原团外深空 全局=(同一点) 距离银心=58804.4 ly` → `SKY-PROFILE: 已应用虚空档` | `模拟器已验证` |
| 返航目标 | `target find Milky` → `Milky Way（星系, id=galaxy:Milky Way）`；`target angle` → 距离 59 千 ly；`target lock "galaxy:Milky Way"` 成功 | `模拟器已验证` |
| 团内虚空不被误判 | 构造 `chart:group/95594 / - / -` 存档冷启：不再拆成空深空（D1 修复后） | `模拟器已验证` |
| 母星系原点兜底 | 银河系星图坐标 = 原点，越界写盘不再是 `(0,0,0)`（D2 修复后），重启可还原 | `模拟器已验证` |
| 画面 | 截图能拍到空间层（只作"没黑"的证据，**不作观感判据**） | `模拟器已验证` |
| 真机 | 未验 | `未验证` |

复验入口：`tools/debug/send-command.ps1 "galaxy boundary cross"` → 看 `GALAXY-BOUNDARY` /
`FLIGHT-SAVE` / `SKY-PROFILE`；冷启用 `am force-stop` + `am start … --ez com.spacetraveler.extra.OPEN_STAGE true`。

## 3. 未完成工作

1. **团内虚空 / 星系内（有上层 id、无行星系）的读档还原** —— [BUG-0286](../bugs/BUG-0286-upper-level-only-save-restores-to-default.md)（观察中）。
   - 现象：这类存档冷启动走默认开局（太阳系）；本轮只堵住"被误判成团外深空"。
   - 前置决策：落在"有星系但没有行星系"的位置，窗外应该是**星系天图**（`SkyProfile` 哪一档）
     而不是空深空 —— 口径未定，定完再动 `resolveRestored*`。
2. **切向锚点误差**：只按半径缩放，锚点与真实越界点在切向上最多差约一个盘半径。
   要修需要盘面内真实方位角，本轮未做（BUG-0198 §11.6）。
3. **B2：团外深空按坐标渲染邻近星系**（现在 `SkyProfile.VOID` 团成员为空，窗外只有深空）。
4. **真机**：整条链路（越界、写盘、冷启动、返航锁定）全部未验。
5. 索引：本轮 `--check` 已通过；后续若再改这 5 个文件的相关函数，记得重跑。

## 4. 注意事项

- **判据只能是 `BodyAddress.isEmpty`（三级全空）**。写成 `systemId == null` 会把团内虚空存档
  （`chart:group/95594 / - / -`）当团外深空还原 —— 窗外会被拆成空深空（本轮 D1，实测复现过）。
- **锚点必须在清层级之前取**。`crossGalaxyBoundary` 里先算 `anchorLy` 再改 `location`；顺序反了就永久丢坐标。
- **位移必须按分量积分**。`IntergalacticOffset.advancedBy(航向, 里程)` 而不是「标量里程 × 当前船头」，
  否则每次转向都会把已飞路径"抹掉"（JVM 例：先向前再向右是折线而不是射线）。
- **母星系（Milky Way）的星图坐标就是原点**，纯半径缩放会得到 `(0,0,0)`；必须传 `fallbackDirection`
  （= 船头），否则写盘的坐标会被读档判成坏数据（本轮 D2）。
- **单位**：`GalacticOdometry.LIGHT_YEARS_PER_KPC = 3261.56`。`targetRadiusKpc` 是 kpc，`IntergalacticOffset` 是 ly，不要混。
- **组合根有结构棘轮**（`HostBudgetTest`）。往 `PortholeEditorHost.kt` 加函数要同步 `HostBudgetRules.kt`
  的预算数字与 `reason`，否则 `HostBudgetTest` 直接红。
- **⚠️ 本机编辑工具会把整份文件写成 CRLF**（本轮踩到，已按 [BUG-0285](../bugs/BUG-0285-index-generator-writes-crlf.md) 处理）：
  改完 `PortholeEditorHost.kt` / `FlightSession.kt` 后工作区变成全 CRLF，`git diff` 显示 **2.8 万行假改动**，
  `docs/index/files.md` / `symbols.json` 同样（那部分根因在索引生成器，已修：三处 `write_text` 显式 LF）。
  - 发现方法：`git ls-files --eol -- <文件>`，`w/crlf` 或 `w/mixed` 就是它；`--check` 现在也会对索引文件打 `[warn]`。
  - 修复：按字节删掉 `0x0D`（`.gitattributes` 钉的是 `eol=lf`）。
  - 判据：改完 markdown / kt 后 `git diff --stat` 的数字应当与"真正改的几行"同量级；
    出现几千行立刻查换行符，不要当成"索引过期"去重生成。
- **模拟器取证纪律**（沿用）：`panel hide` / `tablet hide` / `hud hide` 清场；出舱取证先
  `avatar travel` ≥15 m 再 `surface world ship off`；普通 `am start` 不进 Stage，
  必须带 `--ez com.spacetraveler.extra.OPEN_STAGE true`。

## 5. 建议的下一步（按优先级）

1. **功能完整性**：补「团内虚空 / 星系内无行星系」的读档还原（先定窗外该显示哪一档天图）。
2. **架构**：`docs/review/` R1 剩余（按 36 个 `advance*` 抽 `FrameContext`）、R2 的 19 包 SCC。
3. **性能**：[BUG-0116](../bugs/BUG-0116-terrain-field-replacement-quadruples-t2-raster-cost.md) 贴地 T2 光栅 4×、
   [BUG-0065](../bugs/BUG-0065-frame-rate-collapse-every-frame-rebuild.md) 超巡残余。
4. **观感类**（BUG-0123 剩余切片 / BUG-0153 波纹 / BUG-0167 云形态）：不在本项目排期内，
   需要时连同判据一起移交专门分支。
