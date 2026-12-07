# BUG-0258：收起了传送门，但传送透视画面还在，只收起了门框

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-03 |
| 最后更新 | 2026-12-03 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-03 用户截图） |
| 影响模块 | `portal`（`PortalDoorRig` / `CabinPortalRig`）· `telescope`（`TelescopeInstallationRig.setVisible` 同类路径）· `tablet`（hud-4 物品收起） |
| 回归锁 | 无 JVM 锁（`PortalComponent` 只能由 SDK 建）。日志判据见 §6 |
| 相关文档 | [door 弹出/收起](BUG-0234-passthrough-pane-faces-back.md) · `docs/design/egress.md` · `docs/changes/2026-12-03-remove-floating-landing-disk.md`（同一张截图里的另一处问题） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「如图所示，收起了传送门，但是传送透视画面还在，仅收起了传送门边框」

| 关键词 | 说明 |
| --- | --- |
| `透视画面还在` / `只收起了边框` / `传送门收起` / `窗内画面残留` | 用户视角 |
| `CABIN-DOOR: 显隐=false` | 修复前收起时**唯一**能看到的日志 |
| `PAIRED-PORTAL: 窗面呈现 portal=false` | 修复后收起时应出现的一行（`原因=整扇门收起`） |
| `setPortalPresentation` / `setVisible` | 代码路径 |

**可观察的行为**（谁、在什么操作下、看到什么）：

- 玩家在舱内（已停靠）通过 hud-4「传送门」点第二次收起。
- 门框 / 门板消失了，但**门洞里那幅画面仍在原处**：一块竖直矩形里继续画着窗内世界，
  周围是舱内 / 舱外环境。收起后走过去不会出舱（穿行判定确实停了），只是画面没消失。

**不成立的行为**（用来排除误解）：

- **不是**"穿行锁没复位"：收起后穿行被拒是设计行为（`advanceCabinDoor` 在不可见时直接 return）。
- **不是**窗内世界没销毁：舱内门借用舷窗那份 `UniverseWorld@shared`，本来就不该销毁。
- **不是** hud-4 状态没翻：`hud status` 的 `传送门=已收起` 与 `CABIN-DOOR: 显隐=false` 都说明状态翻了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`模拟器已验证`） |
| 前置 | 舱内 Stage、已停靠（`landing status` → `阶段=DOCKED`）、门已摆出（`hud item portal` 一次 = 放出） |
| 步骤 | 1. `land 5 2` → `landing start` → 等 `DOCKED`；2. 正对门（门在正前方 1.2 m）；3. `hud item portal` 收起；4. 截图 A/B（收起前 / 收起后） |
| 触发概率 | 必现（每次收起都残留） |

## 3. 根因

**一句话**：`PortalDoorRig.setVisible(false)` 只做了"隐藏子树"，而**隐藏挡不住 Portal** ——
`PortalComponent` 不看 `ModelComponent.isVisible`，它按自己的世界继续把窗内画面画在那块矩形上。

- 根因（路径：`portal/adapter/PortalDoorRig.kt:setVisible`）：收起只调 `setSubtreeVisible(root, false)`，
  没有 `component.enable = false`，也没有把窗面材质换成全透明。
- 同类已知约束：方案 §6.1 与 `PortholeVisual.setPortalEnabled` 的注释都写过"关 Portal 必须
  `enable = false` **并**换材质"（BUG-0024 的根因 B：只 `enable = false` 会留一块
  `PortalMaterial` 黑底）。`setVisible` 这一条路径漏了这条纪律。
- 分侧呈现（`applyFaceSide`）本来走的是 `setPortalPresentation`，所以**只有"整扇收起"这一条路径**有这个洞。

**为什么以前没发现**：`setVisible(false)` 在改动前只有"未停靠 / 切换中"两个内部调用点，
玩家看不到；本轮 hud-4 把"收起"接到同一个入口后，它变成了**玩家可见**的操作。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 收起**先** `setPortalPresentation(false, reason = "整扇门收起")`（`enable=false` + 窗面换全透明材质），**再**隐藏子树 | `portal/adapter/PortalDoorRig.kt:setVisible` |
| 2 | 摆回来时清 `faceSide` 再 `applyFaceSide(当前侧)`，恢复 Portal 呈现与遮罩（否则同侧会被"没变就跳过"吃掉） | 同上 |
| 3 | `CabinPortalRig.setVisible` 的注释改成"完整收起"，不再暗示"隐藏 ≠ 关 Portal"是可接受的行为 | `portal/adapter/CabinPortalRig.kt` |
| 4 | 同类路径：望远镜整体收起 / 放出时开 / 关球冠玻璃的 `PortalComponent`（只藏网格会在原位留一块透视洞） | `telescope/adapter/TelescopeInstallationRig.kt:setVisible` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 门不可见（`visible = false`）期间，窗面 `PortalComponent.enable` 必须为 `false`，
> 且窗面材质必须是全透明那一份；重新可见的第一帧必须按当前观察侧恢复 `enable` 与材质。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| logcat（模拟器） | 收起时新增 `PAIRED-PORTAL: 窗面呈现 portal=false（整扇门收起）`；放出时 `窗面呈现 portal=true（观察侧=FRONT）` + `呈现已换侧 side=FRONT` | `模拟器已验证` |
| 截图 A/B（同机位，`--hide-panels`） | 收起前门洞区域亮度 7–55（窗内世界：暗地形 / 夜空）；收起后同区域 190 → 47（露出舱内房间），逐像素平均差 **71.2**、差异 > 8 的像素 **76.3%** —— 窗内画面整块消失 | `模拟器已验证` |
| 截图 A/B（2026-12-03 复测，含望远镜改动后的构建） | 收起前窗区均值 **28.7**（窗内世界），收起后 **124.2**（露出舱内墙壁 / 房间），较差阈值 24 的像素占比 **86.7%**；再放出后 6 帧全部回到 **28.7**，说明 `enable` 与材质成对恢复 | `模拟器已验证` |
| `scene objects` | 收起态 `传送门 n=3 可见=1`；放出态 `可见=2`（收起时窗面的 `ModelComponent` 本就被藏，但 Portal 仍在画，所以这条只作辅证） | `模拟器已验证` |

**未验证的部分**：

- 真机（`真机已验证` 未取得）。
- 舱外门（`SurfaceWorldRig.exteriorDoor`）目前**没有**收起入口，这条修复没有它的触发路径；
  将来给舱外门加显隐时同样走 `PortalDoorRig.setVisible`，自然继承本修复。
- 望远镜收起 / 放出的 `PortalComponent.enable` 改动只到编译与日志接线（模拟器里望远镜整机不在默认场景），
  画面 A/B `未验证`。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

- `hud item portal`（收起）后，logcat 必须出现 `窗面呈现 portal=false（整扇门收起）`，紧跟 `CABIN-DOOR: 显隐=false`；
- `hud item portal`（放出）后，必须出现 `窗面呈现 portal=true（观察侧=…）`，`紫幕` / `遮罩` 行按观察侧恢复；
- 同机位截图 A/B：收起后门洞矩形内不能残留窗内世界的画面（亮度应回到"房间"那一档）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"隐藏实体"不是"停止渲染"**。项目里已经踩过两次（BUG-0024、方案 §6.1），但都只写在
   分侧呈现那条路径上；一旦有新的显隐入口（hud-4 收起），同一个坑会再踩一次。
2. 显隐 API 的**语义边界要写在方法名 / 注释里**：`setVisible` 容易被读成"看不见了"，
   实际要做的是"关 Portal + 换材质 + 隐藏子树"三件套。
3. 调试读数（`scene objects` 的 `ModelComponent.isVisible`）**不能**当"画没画出来"的判据 ——
   Portal 正是那种"模型不可见但仍在画"的东西。画面类结论只能靠同机位 A/B。

**如果只能留一句**：`PortalComponent` 不吃 `isVisible`，收起一扇门必须 `enable = false` 并换掉窗面材质。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-03 | 模拟器 | hud-4 收起传送门（舱内、已停靠） | —（首次） | — |

## 9. 未决 / 边界

- 舱外门没有显隐入口，所以"在舱外收起传送门"当前不存在；本轮不为它新做 UI。
- 如果以后要求"收起 / 放出"带动画（先网格化再消失），动画期间的最后一步仍必须落在
  `setPortalPresentation(false)` 上，不能只做透明度渐变。
