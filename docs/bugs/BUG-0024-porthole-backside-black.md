# BUG-0024：舷窗背面是黑片（从房间外看窗内一片黑）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1 |
| 影响模块 | `window/render`（`PortholeVisual` / `PortholeScene`）、`tablet`（宿主接线） |
| 回归锁 | `PortholeFaceSideTest`（5 例，纯函数消抖）+ `porthole force back` 运行时日志判据 |
| 相关文档 | [修改报告](../changes/2026-11-04-porthole-backside-glass.md) · [`docs/design/cockpit-systems.md` §2.7](../design/cockpit-systems.md) · 后续缺陷 [BUG-0030](BUG-0030-porthole-stuck-in-glass-on-return.md)（回程不恢复） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「我注意到舷窗透视外部星空时，其背面是黑色不可见的，需要改为从背面看房间是是透明玻璃」

| 关键词 | 说明 |
| --- | --- |
| `背面` / `黑片` / `黑色不可见` | 用户措辞 |
| `doubleSide` | Portal 组件开关，`false` = 从背面不画 Portal |
| `PortalMaterial` | 窗面材质；Portal 不画时剩下的就是它 |
| `视线侧` / `背面玻璃已建立` | 修复后新增的日志串（复测判据） |

**可观察的行为**：

- 站在房间外（墙的另一侧）朝舷窗看：窗面是一块**纯黑/近纯黑的四边形**，
  既不是星空（Portal 背面不画），也不是玻璃（窗面是不透明 `PortalMaterial`）。
- 同一扇窗，站在房间里看：正常显示窗外星空。

**不成立的行为**（用来排除误解）：

- 不是"窗外星空球被裁掉"：房间侧同一时刻正常，Portal 与天球都在（`NAV 窗外侧` 读数正常）。
- 不是"窗面网格被隐藏 / 被墙挡住"：黑片尺寸与窗轮廓完全一致，是窗面本身在画。
- 不是材质颜色配错：把窗面换成玻璃材质后同一位置立刻变成透明（见 §5 的 `porthole force back`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（房间里走到墙外）/ 模拟器只能验判定与 ECS 层（头位挪不动，KB C34） |
| 前置 | 舷窗 `state=REAL` 且 `isAttachedToWall = true`（窗面形态 `UNIVERSE`） |
| 步骤 | 1. 建一扇真实舷窗并贴到墙上；2. 绕到该窗所在墙的**另一侧**；3. 回头看窗 |
| 触发概率 | 必现（只要走到背面） |

## 3. 根因

**一句话**：`PortalComponent.doubleSide` 默认 `false`，背面不画 Portal，
而窗面网格仍按不透明的 `PortalMaterial` 画出来 —— 背面剩下的就是那块黑底。

- 根因 A（`window/render/PortholeVisual.kt:updateFace` / `attachPortal`）：
  `PortalComponent(world)` 没有改 `doubleSide`，官方《渲染 Portal》写明 `false` = 从背面
  看不到 Portal 与内部世界。`docs/design/cockpit-systems.md` §2.2 当初正是按这个默认值
  写下「外墙看不到内部」—— 那条决策成立的是"看不到星空"，**没说**背面该显示什么。
- 根因 B（同一处）：窗面实体只有一个 `PortholeSurface`，材质在 `FaceMode.UNIVERSE` 下是
  `PortalMaterial`。Portal 不画之后，这个材质没有任何"玻璃"语义，只能是一块不透明面。

两条根因**同时成立**才形成黑片：只改 A（把 `doubleSide` 打开）会从背面看到同一个宇宙，
与需求相反（需求是看到房间）；只改 B（背面换玻璃）而不隐藏窗面，会和黑底面面相叠、
透明度与深度次序都不确定。所以修复必须"按侧切换两块面"，而不是调一个开关。

**为什么以前没发现**：验收一直在房间内做。房间外看进来这条路径既没有读数、
也没有测试，模拟器的头位又挪不动（KB C34），所以它只能被真机走一圈才会暴露。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 按眼位算"眼睛在窗面哪一侧"（有符号距离 + 2 cm 消抖） | `PortholeScene.updateFaceSide` / `viewedFromRoomSide` |
| 2 | 背面时**关 Portal 呈现 + 同一块窗面换玻璃材质**（不另建网格） | `PortholeVisual.setViewedFromRoom` / `applyFacePresentation` / `setPortalEnabled` |
| 3 | 玻璃复用离墙玻璃材质（`TRANSPARENT`、opacity 0.12、`depthWrite=false`、双面） | `FrameMaterialPalette.detachedGlassMaterial` |
| 4 | 每帧在飞行推进里调一次判侧（只换侧那帧刷材质 / 开关） | `PortholeEditorHost.advanceFlight` |
| 5 | 调试读数 `porthole side` / 试算 `porthole side back\|room` / 强制 `porthole force` | `DebugCommandParser` / `PortholeEditorHost.portholeSideLine` |

**不变式**：

> 对任一真实贴墙舷窗，**任一时刻只有一块窗面、且始终可见**；眼睛在法线正侧 → 该面由 Portal
> 画星空；在反侧 → 同一面按离墙玻璃材质画。两侧都不允许出现"窗面按 `PortalMaterial` 画出的
> 不透明黑底"，也不允许同时存在两块面。

> 判侧带 2 cm 消抖：眼位在窗面附近 ±1 cm 抖动时，判定与窗面呈现**不得**发生切换。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PortholeFaceSideTest`（5 例） | 首次判定按符号 / 消抖带内不换 / 越界必换 / 回程对称 / ±1 cm 抖动序列不换，全通过 | JVM |
| `.\gradlew.bat :app:testDebugUnitTest` | 1216 例全通过 | JVM |
| 模拟器 `porthole side` | `窗=1 距窗面=3.94 m（几何=房间侧）判定=房间侧 显示=Portal 星空` | `模拟器已验证`（判定层） |
| 模拟器 `porthole side back` | `假想眼位=-0.50 m → 切到背面/玻璃`；`back 0.01` → `不变`；`back 0.03` → `切到`；`room 0.5` → `不变` | `模拟器已验证`（判定层，含消抖） |
| 模拟器 `porthole force back` | 日志 `强制视线侧=背面` → `舷窗 id=1 视线侧=背面（窗面=透明玻璃）` → `舷窗 id=1 眼睛在背面，Portal 已关闭，窗面切换为玻璃`；`porthole side` 回读 `判定=背面 显示=透明玻璃` | `模拟器已验证`（ECS 层） |
| 模拟器 `porthole force auto` | `强制视线侧=自动` → 下一帧 `舷窗 id=1 视线侧=房间`，回读恢复 `Portal 星空` | `模拟器已验证`（ECS 层） |

**未验证的部分**：

- **从房间外看进来是否真的像玻璃、能不能看见房间**：模拟器头位恒定 `(0, 1.65, 0)`
  且拖鼠标不改位置（KB C34），走不到墙外；`adb screencap` 又取不到 Spatial 合成层
  （KB C20，同一画面强制前后两次截图逐像素完全相同）。**必须真机走一圈**。
- 玻璃在真实光照下的观感（tint / 反射强度）未调，沿用离墙玻璃的值（opacity 0.12）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.window.render.PortholeFaceSideTest"
```

人工 / 日志判据（模拟器）：

```powershell
.\tools\debug\send-command.ps1 "porthole side"          # 期望：判定=房间侧 显示=Portal 星空
.\tools\debug\send-command.ps1 "porthole side back"      # 期望：切到背面/玻璃
.\tools\debug\send-command.ps1 "porthole side back 0.01" # 期望：不变（消抖带内）
.\tools\debug\send-command.ps1 "porthole force back"     # 期望日志：视线侧=背面（窗面=透明玻璃）→ Portal 已关闭，窗面切换为玻璃
.\tools\debug\send-command.ps1 "porthole force auto"     # 期望：下一帧 视线侧=房间
```

真机判据（人眼，每次改动窗面材质后跑一次）：

- 站在墙外看窗：窗内是**房间**（能看到室内），不是黑片、不是星空。
- 在窗面附近前后 ±2 cm 微动头部：窗内画面不得在"房间 / 星空"之间闪。
- 从房间内看窗：星空正常，`porthole side` 回读 `判定=房间侧`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"看不到内部"是对的，"看到黑底"是错的**：「外墙看不到内部」这条设计只写了
   不成立的那一半，没写成立的那一半（背面该显示什么）。凡是"某方向不渲染"的设计，
   都要同时写"那个方向显示什么"，否则平台会替你选一个（这里它选了 PortalMaterial 的黑）。
2. **别跟平台的不透明面搏斗**：`doubleSide` 打开会从背面看到同一个宇宙，
   与需求相反；调材质透明度又会和黑底深度打架。
   第一版做的是"隐藏窗面 + 懒建一块同形状玻璃片"，同日改成**单面换呈现**
   （`PortalComponent.enable = false` + 材质换成玻璃）：少一份网格、少一个 1 mm 偏移、
   少一条"隐藏 / 显示"路径，`enable` 还是平台明确给"同一扇窗开关 Portal"用的开关。
   **教训**：先把"要显示什么"表达成材质 / 开关的组合，再考虑第二块几何。
3. **消抖必须写进纯函数**：换侧判据每帧跑、又只能在真机用眼睛验，
   不抽成 `viewedFromRoomSide` 就永远没有测试；抽出来之后"边界值归哪一侧"这种
   浮点细节也能被断言住。

**如果只能留一句**：判定方向的那一行代码，必须能脱离场景单独测试 —— 否则它只能等真机。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 真机（用户反馈） | 站在墙外朝舷窗看 | —（首次） | — |

## 9. 未决 / 边界

- **看见房间取决于房间网格**：玻璃片本身全透，但"透过它看到室内"还要房间的墙/地板
  在从外侧看时可见。房间走 `RoomSource.MESH` 的扫描网格，背面是否背面剔除未验证；
  若真机发现"玻璃后面是空的（直接看到屋外星空）"，那不是玻璃的问题，而是墙的单面性，
  需要另立一条（给墙补双面或在外侧补一层）。
- **虚拟舷窗 / 离墙玻璃**不做切侧：它们本来就是半透明片、双向可见。
- 强制侧（`porthole force`）是调试口子，**不是**产品行为；产品只走 `updateFaceSide`。
