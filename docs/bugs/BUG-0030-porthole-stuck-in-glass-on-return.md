# BUG-0030：从房间外看过舷窗之后，回到房间窗面永久停在玻璃

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1 |
| 影响模块 | `window/render`（`PortholeVisual` / `PortholeSurface`）、`universe`（`PortholeSpace`）、`tablet`（调试读数） |
| 回归锁 | `PortholeFaceMaterialKeyTest`（4 例，纯函数）+ `porthole force back/auto` 像素 A/B |
| 相关文档 | [BUG-0024](BUG-0024-porthole-backside-black.md)（背面黑片的上一环）· [修改报告](../changes/2026-11-04-porthole-backside-glass.md) · [`docs/design/cockpit-systems.md` §2.7](../design/cockpit-systems.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「从房间外面查看舷窗，舷窗由黑色转为透明玻璃，再回到房间发现舷窗
> 从房间内观察外面也是透明的了。」

| 关键词 | 说明 |
| --- | --- |
| `回到房间也是透明的` / `不复原` / `一直透明` | 用户措辞 |
| `透明玻璃` / `黑色转透明` | 背面呈现（BUG-0024 的修复行为）反噬到了房间侧 |
| `closed ... PortalMaterial` | 平台抛出的异常串（logcat 里能看到 `You can't set material for ModelComponent with a closed PortalMaterial`） |
| `换回 ... 失败` | 修复后新增的自检日志串 |

**可观察的行为**：

- 房间内看窗：正常，Portal 星空。
- 走到墙的另一侧（或 `porthole force back`）再回来：窗面**停在透明玻璃**，
  Portal 不再开，星空永远不回来。
- 一旦停住，后续反复换侧都不恢复 —— 只有删窗重建才行。

**不成立的行为**（用来排除误解）：

- 不是"判定侧算错"：`porthole side` 回读 `判定=房间侧`，说明判定对了、呈现没跟上。
- 不是"Portal 世界被销毁"：窗内不报世界缺失，Portal 组件仍在窗面实体上。
- 不是"玻璃材质本身不透明/透明度调错"：同一份玻璃材质在背面表现正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器可复现（`porthole force back` → `porthole force auto`）；真机走一圈墙外同样触发 |
| 前置 | 舷窗 `state=REAL` 且 `isAttachedToWall = true`（窗面形态 `UNIVERSE`） |
| 步骤 | 1. 房间内确认窗内是星空；2. 换到背面（关 Portal、换玻璃材质）；3. 回到房间侧 |
| 触发概率 | 必现（只要真的切换过一次材质） |

## 3. 根因

**一句话**：平台按所有者回收"离开 `ModelComponent` 的材质"，把换下来的 `PortalMaterial`
关掉了；而缓存键在写入失败时也记了账，于是"换回星空"这条路径第一次失败后就再也走不到。

- **根因 A（资源所有权）**：`PortholeSurface.setMaterial` 用
  `ModelComponent.materials.set(0, material)` 替换窗面材质。PICO Spatial 框架认为
  **被换下的材质归框架所有**，随即 `close()` 它。背面换玻璃时换下的是 `PortalMaterial`，
  回到房间侧再写回去就抛
  `You can't set material for ModelComponent with a closed PortalMaterial ... via toGlobal()`。
- **根因 B（缓存先记账后写入）**：`PortholeVisual.applyFacePresentation` 原来先写
  `faceMaterialKey = key`，再 `setMaterial(...)`。写入抛异常被 `runCatching` 吞掉后，
  缓存键已经变成"已经是对的材质"，后续每次换侧都跳过写入 —— 窗面永久停在玻璃上，
  且**只有删窗重建**才能恢复。

两条根因**同时成立**才形成"永久"：只修 A 时，若某次写入仍失败（例如材质尚未就绪），
B 依然会导致不再重试；只修 B 时，`PortalMaterial` 已 `closed`，怎么重试都写不进去。

**为什么以前没发现**：换侧这条路径只在 BUG-0024 修好后才有"换材质"行为，
而 BUG-0024 的验收只走到"背面变成玻璃"这一步，没有走"再回来"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 共享的 `PortalMaterial` 转 global，生命周期跟着场景而非实体 | `PortholeSpace.portalMaterialHolder`（`dispose()` 里 `close()`） |
| 2 | 每扇窗自己新建的材质（玻璃 / 占位 / 填充 / 边框 / 轮廓）统一 `own()` 转 global，并在 `destroy()` 里逐个关闭 | `PortholeVisual.own` / `ownedMaterials` |
| 3 | `setMaterial` 返回 `Boolean`，**写入成功才更新缓存键**；失败时保留旧键，下一帧重试 | `PortholeSurface.setMaterial` / `PortholeVisual.applyFacePresentation` |
| 4 | 材质键映射抽成顶层纯函数，JVM 可钉死 | `faceMaterialKeyFor` + `PortholeFaceMaterialKeyTest` |
| 5 | 调试读数修正：离墙窗报"玻璃"、贴墙背面报"玻璃"（此前"显示"列会用判定侧去猜呈现） | `PortholeVisual.faceModeLabel` / `PortholeEditorHost.portholeSideLine` |

**不变式**：

> 对任一真实贴墙舷窗，**换侧任意多次之后**，房间侧的窗面必须与换侧前逐像素一致
> （Portal 开、窗内星空）；任一材质写入失败都不得污染缓存键，必须能在下一帧重试成功。

> 对任一**不贴墙**的真实舷窗，两侧都是同一份透明玻璃（`Portal=未挂`），
> 切侧不改变它的呈现 —— "离墙 = 只有玻璃"这条产品规则不因本次修复而松动。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PortholeFaceMaterialKeyTest`（4 例） | 房间侧/背面键不同、背面与离墙共用玻璃键、离墙键与侧无关、虚拟键随提示色不撞玻璃键，全通过 | JVM |
| `.\gradlew.bat :app:testDebugUnitTest` | **125 套件 / 1230 例 / 0 失败** | JVM |
| 模拟器像素 A/B（5 扇贴墙窗，HUD 与平板收起，镜头对准 1 号窗） | 房间侧 vs 背面：差异像素 0.49%，窗区均值 49.8（星空偏暗）vs 80.1（玻璃透出房间） | `模拟器已验证` |
| 模拟器回程（`force back` → `force auto`，连续两轮） | 回到房间侧与首帧**逐像素完全一致**（平均差 0.000、最大差 0，两轮均如此） | `模拟器已验证` |
| `porthole side` 回读 | 房间侧：`窗=1..5 显示=星空 Portal=开 侧=房间`；背面：`显示=玻璃 Portal=关 侧=背面` | `模拟器已验证`（ECS 层） |
| 离墙窗（`DEBUG_FLOATING_GLASS_SAMPLE`） | 房间侧与背面都报 `显示=玻璃 Portal=未挂`，材质不随侧切换 | `模拟器已验证`（ECS 层） |
| logcat | 全程无 `closed` / `换回 ... 失败`；每次换侧只有一条 `视线侧=…` + `Portal 已开启/已关闭` | `模拟器已验证` |

**未验证的部分**：

- **真机走一圈墙外**：模拟器头位挪不动，"走到墙外再回来"只能用 `porthole force`
  走同一条代码路径（`setViewedFromRoom`）；真实头部移动带来的连续抖动序列未验。
  真机需人工走一遍，判据见 §6。
- 玻璃在真实光照下的观感沿用 BUG-0024 的值，本次未调。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.window.render.PortholeFaceMaterialKeyTest"
```

设备判据（模拟器，先在 `DebugSwitches.kt` 临时打开 `DEBUG_MULTI_PORTHOLE_LAYOUT`）：

```powershell
.\tools\debug\send-command.ps1 "porthole force back"   # 期望：5 扇全 显示=玻璃 Portal=关
.\tools\debug\send-command.ps1 "porthole force auto"   # 期望：5 扇全 显示=星空 Portal=开
python tools\emulator\shot.py a.png                    # 回到房间侧后截图
# 期望：与换侧前那张逐像素一致（--diff 平均差 0.000）
adb logcat -d | Select-String "closed|换回 .* 失败"    # 期望：无输出
```

真机判据（人眼）：

- 从房间内 → 走到墙外 → 回房间：**窗内星空必须回来**，不得停在玻璃。
- 反复两次以上仍要恢复（缓存键污染是"永久"故障，一次成功不足以证明）。
- 离墙的舷窗：任何时候两侧看都是透明玻璃，不得突然出现星空。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **平台的资源所有权是隐式的**：把材质写进 `ModelComponent.materials` 就等于
   "交给框架管"，换下来那一刻就被回收。凡是**会被反复换回**的材质（星空 / 玻璃、
   换样式/换色）都必须 `toGlobal()` 并自己记账释放，否则下一次写入必然撞 `closed`。
   这条不是本组件的特例，任何"同一实体多种呈现"的写法都适用。
2. **缓存键必须在写入成功之后更新**：`runCatching` 把异常吞掉之后，程序会误以为
   "已经是目标状态"。凡是有"已应用状态"缓存的地方，记账动作都要挂在**成功分支**上，
   失败分支保留旧值以便重试。这一条比根因 A 更隐蔽 —— 它把一次性失败变成了永久失败。
3. **A/B 验收必须走"来回"**：上一轮只验了"去程"（背面变玻璃），把"回程"漏了。
   以后凡是有状态切换的功能，验收清单里必须同时写"切换"和"切回"两条判据。

**如果只能留一句**：把资源交给平台代管时，先问一句"它被换下来之后还会不会再写回去"。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 模拟器（用户反馈，真机可复现） | 背面看窗后再回房间 | —（首次；BUG-0024 只验了去程） | — |

## 9. 未决 / 边界

- **强制侧是调试口子**：`porthole force` 直接调 `setViewedFromRoom`，与产品路径
  （`updateFaceSide` 每帧判侧 + 2 cm 消抖）共用同一个出口，但没有覆盖消抖序列。
- **虚拟舷窗与离墙窗**不做换侧，它们的材质键与观察侧无关（已有单元测试）。
- 材质转 global 之后，**释放责任转移到本项目**：`PortholeVisual.destroy()` 关闭本窗材质、
  `PortholeSpace.dispose()` 关闭共享 `PortalMaterial`。删窗后若漏关会慢性泄漏，
  与 [BUG-0027](BUG-0027-porthole-world-deletion-leak.md) 同一类风险。
