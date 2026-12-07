# 修改报告：离墙的舷窗不再被它画上去的那面墙遮挡

> **部分已被取代（同日）**：§1 第 1 条与 §2.1 的"离墙窗也挖默认面"被用户第四版口径推翻 ——
> 防墙壁遮挡区间**只在吸附状态生效**，离墙窗按普通虚拟物体被正常遮挡。
> 现行口径见 [`2026-12-03-porthole-prism-occlusion-zone.md`](2026-12-03-porthole-prism-occlusion-zone.md)。
> 本报告仍然有效的部分：§1 第 2 条（落面唯一来源 `frameOfPorthole`，渲染侧继续用）、
> §1 第 3 条（`room carve on|off` 取证开关）、以及 BUG-0255 #2 的根因分析。

- 日期：2026-12-03
- 触发：用户反馈（截图：两扇窗所在的墙面把窗整块盖住）
- 影响面：需求（遮挡口径）· 设计（§6.4 落面唯一来源）· 代码（`window/render`、`tablet`、`debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求口径澄清 | 「吸附在墙上（`host != null`）的舷窗，吸附区内的墙不遮挡」 | 「**画在某面墙上的**舷窗，那面墙在吸附区内的 mesh 一律不遮挡」——离墙窗（`host == null`）渲染侧照样画在默认面上，所以也算 | 用户 2026-12-03：「舷窗附着在某墙面上，则在遮挡判定时，如果遮挡舷窗的墙面 mesh 落在舷窗附着的区域内，则判定为不遮挡」 |
| 2 | 实现 | 挖孔侧自己判落面：`record.host?.planeId` 取不到就整扇跳过 | 落面抽成唯一来源 `frameOfPorthole(record, framesByPlane, detachedFrames, defaultFrame)`，渲染与挖孔都调它 | 同一个概念两份实现必然分叉（BUG-0255 #2） |
| 3 | 实现 | 没有只关挖孔的取证手段 | 新增调试指令 `room carve on|off`：只把墙面补回整块，其余遮挡机制不动 | `cockpit occluder off` 会让件级判定接管，不能当挖孔的 A/B |

## 2. 每条变更的展开

### 2.1 落面只有一个答案

- **原来的设计**（`docs/design/porthole-editor.md` §6.4 旧文）：
  「只要舷窗吸附在墙上（`host != null`）就把吸附区内的墙三角形挖掉」，
  并在同一节写「**没有墙面就没有这条规则**：悬浮窗（`host == null`）与平面 id 不在当前扫描里的窗一律跳过」。
- **新的设计**：挖孔区按「这扇窗**被画在哪面墙上**」生成，与它"书面上是否还贴墙"无关：
  1. 贴墙（`host != null`）→ 用 `host` 那面墙的坐标系；这次扫描里没有这面墙 → 退回默认面；
  2. 离墙（`host == null`）→ 用渲染侧给它的空中坐标系（多舷窗测试布置），没有 → 退回默认面。
  这条规则写在 `window/render/PortholePlaneFrames.kt` 的 `frameOfPorthole`，
  `PortholeScene.frameOf` 与 `PortholeApertures.aperturesOfPortholes` 都调它。
- **为什么改**：
  - 现场：存档里那扇整墙窗是 `墙=悬浮`，冷启恢复后日志是
    `舷窗挖孔区 触发=房间扫描换代 窗=0 望远镜=0 合计=0`，画面里窗的位置只有墙；
  - 结构原因：渲染侧对 `host == null` 的窗退回 `defaultFrame`（前墙）**照样画出来**，
    挖孔侧却按 `record.host` 整扇跳过 ⇒ 墙上画着一扇窗，没人挖那面墙；
  - 用户的澄清句正是要求"按遮挡区域判"，不是"按记录里有没有 host 判"。
- **影响**：`aperturesOfPortholes` 多两个参数（`defaultFrame` 必填、`detachedFrames` 可空）；
  `PortholeEditorHost` 新增 `portholeDetachedFrames` / `portholeCarvingEnabled` 两个字段；
  日志多一个 `（离墙=N）` 读数。既有"贴墙窗"的行为不变。
- **没覆盖的**：窗仍然保持"离墙"状态 ⇒ 窗面按设计是玻璃（`Portal=未挂`），
  挖孔之后看到的是淡雾而不是星空。**要不要在恢复时把重心已在墙内的离墙窗自动重新吸附，是产品判断，
  这次没做**（见 §5）。

### 2.2 `room carve on|off`

- **原来的设计**：只有 `cockpit occluder on|off` 能关整块逐像素遮挡。
- **新的设计**：`room carve off` 让 `refreshPortholeApertures` 以空表重算，
  `RoomMeshOccluder.carvePortholes(emptyList())` 把挖掉的三角形补回整块墙面；
  遮挡体本身、件级判定、窗的渲染一概不动。
- **为什么改**：这是唯一能把"墙有没有在窗上挖洞"当成单变量的取证手段。
- **影响**：调试指令多一条；`DebugCommand` 多一个 `RoomCarvingSwitch`。
- **没覆盖的**：只在调试包生效（与所有 `debug/command` 同一条闸）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/porthole-editor.md` §6.4 | 规则从"吸附在墙上"改成"被画在某面墙上"；补 `frameOfPorthole` 唯一来源与 `room carve` 取证开关；§10 参数表、§11 验证行 |
| `docs/bugs/BUG-0255-…md` | 复现次数 1 → 2、新增 §4 #6 / 不变式追加 / §5.1 #2 验证 / §6 复测清单加 A/B / §7 教训 5–6 / §8 复现历史 #2 |
| `docs/bugs/README.md` | BUG-0255 的症状表关键词与索引表（次数 / 状态 / 锁 / 最近验证） |
| `docs/changes/README.md` | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 复现（修复前） | 恢复存档 ⇒ `舷窗挖孔区 … 窗=0`、`PORTHOLE-RENDER … -> DETACHED_GLASS` | `模拟器已验证` |
| 修复后 | 同一存档 ⇒ `PORTHOLE-RESTORE #1 … 墙=悬浮` + `舷窗挖孔区 … 窗=1（离墙=1） 合计=2` + `挖孔 吸附区=2 重建锚点=10 挖掉三角形=3794` | `模拟器已验证` |
| 逐像素 A/B | `room carve off → on` 同机位：`逐像素平均差=0.367`、`差异>8=1.27%`，差异块只在窗面（其余 8×8 分块 0.0） | `模拟器已验证` |
| JVM | `PortholeAperturesTest` 7 例、`DebugCommandParserTest` 新增 `room carve` 5 例全绿 | `未验证`（只证口径） |

## 5. 未决问题

1. **离墙窗的观感**：按设计离墙窗只有玻璃。挖孔后它不再是"被墙盖住"，但也不是"窗里有星空"。
   若用户期望"窗回到墙上、能看见星空"，需要产品决定是否在**恢复时 / 半径判据满足时**自动重新吸附
   （ADR-0006 D10 现在写的是「重心出墙即脱离」，且「已悬浮的窗平移后仍是悬浮」）。
   这次只修遮挡判定，没有动吸附状态机。
2. 用户截图里那两块带斜撑的玻璃，经验证**不随舷窗移动、删窗后仍在**（是房间里的展示柜玻璃门），
   不是本项目的舷窗实体；已向用户确认口径。
3. 大窗（轮廓 6 m 级）挖孔半径 3.67 m，会连带挖掉窗前家具面 —— 这是 `docs/design/porthole-editor.md`
   §6.4「已知边界」里的老账，未在本轮处理。
