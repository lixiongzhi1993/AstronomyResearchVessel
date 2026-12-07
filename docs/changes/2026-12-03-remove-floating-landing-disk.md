# 修改报告：删掉悬空的圆形全息地形盘，地形读数只留左托盘六边形

- 日期：2026-12-03
- 触发：用户反馈（截图：「如图所示，有一个悬空的额外降落地形显示面」）
- 影响面：设计（座舱地形读数位置）· 代码（`landing` / `tablet` / `debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计变更 | 舱内除左托盘六边形外，还有一块**凌空圆形全息盘**（`LandingHologram`，位置 `(0, 1.25, −0.62)`、半径 7.5 cm） | **删除这批实体**。舱内地形读数只剩中央仪表台左托盘上的六边形 | 用户 2026-12-03 截图 + 原话 |
| 2 | 调试通道退役 | `hologram status` / `hologram center|default` 两态 | 整条 `hologram` 指令退役（`DebugCommand.LandingDiskStatus` / `CenterLandingDisk`、解析器、帮助行、解析用例一并删除） | 被删的实体没了，读数与摆位都没有对象 |
| 3 | 文档口径 | `docs/design/landing-and-terrain.md` §7.4.3 与词汇表把"盘面位置"写成凌空 | 改成左托盘面 + 20 mm 抬升；词汇表词条改为**托盘地形六边形** | 同上 |

## 2. 每条变更的展开

### 2.1 删除 `LandingHologram`

- **原来的设计**：`docs/design/landing-and-terrain.md` §7.4.3 写"盘面位置 = 悬空 `(0, 1.25, −0.62)` m、
  法线指向眼睛（后续换到单独建模的操作台上）"。那是**操作台还没建模时的临时落点**。
- **新的设计**：地形读数只有一个物理落点 —— 中央仪表台**左托盘**上的六边形
  （`cockpit/CockpitTerrainHex.build`，外接圆半径 7.4 cm，与托盘圆面内切）。
  `PortholeEditorHost.updateLandingAssessment` 只把六边形喂给 `cockpitRig.showTerrain()`。
- **为什么改**：用户看到的是**两块一样的地形**（托盘一块、眼前悬空一块）。托盘已经承担了同一份
  采样，悬空盘属于重复显示，且它挡在舱内正视方向。
- **影响**：
  - 删除 `app/src/main/java/com/spacetraveler/landing/adapter/`（整个目录只有这一个文件）。
  - `PortholeEditorHost` 去掉 `landingHologram` 属性、`ensureLandingHologram`、
    `centerLandingDiskLine`、`landingDiskStatusLine`、`isSamePoint`，以及 `sync()` / `dispose()`
    里的挂接与释放。
  - 调试指令 `hologram …` 全部退役（含解析器与解析用例）。
- **没覆盖的**：托盘六边形的显示尺寸、配色、抬升量都没改（`TRAY_DISPLAY_LIFT_M = 20 mm`），
  本轮只删掉重复的那一块。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §7.4.3 | 盘面显示半径 / 配色 / 位置三行改成托盘；小节标题「全息地形盘」→「托盘地形六边形」 |
| `docs/glossary.md` | 词条「全息地形盘」→「托盘地形六边形」，旧名留作别称（降落盘 / 地形圆盘 / 网格盘） |
| `docs/index/*` | 按 `maintain-index` 重新生成 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `:app:testDebugUnitTest` 全量通过（`DebugCommandParserTest` 删除 `hologram` 用例后仍 0 失败） | `模拟器已验证`（JVM 侧） |
| 模拟器 `scene objects` | 重构前后实体总数 239 → 237（少 2 个：盘实体 + 它的网格容器），前视截图里"全息盘绿"像素 **0** | `模拟器已验证` |
| 模拟器 `cockpit status` | `托盘=地形+飞船壳(4515+969面) 托盘抬升=60.0mm`，托盘显示仍在 | `模拟器已验证` |

**未验证的部分**：真机上托盘六边形在阳光下的可读性（与删除前同一套材质，未改）。

## 5. 未决问题

- 无。若后续要给地形读数加"展开 / 放大"能力，应当在托盘件上做（同一份采样已在那里），不要再引入第二块凌空显示面。
