# 自主迭代报告：2026-12-08-0630-2026-12-08-bug-0307

- 目标：模拟器开发班次：完成 2026-12-08 交接的交互源收敛 / BUG-0307 锁 / 抓握几何 / 双手规则 / 沉浸星图节拍（模拟器档位，基础测试通过）
- 生成时间：2026-12-08 06:59:46

## 1. 本轮自主迭代完成的工作

- **T1（P1）交互源白名单与自算射线降级为只喂悬停（InputSourceSwitch + kind 过滤 + JVM 用例）|P3**：证据 interaction/InputSourceSwitch.kt + SpatialClickRouter 源过滤 + HoverRaySource 改名与眼追优先顺位；:app:testDebugUnitTest --tests com.spacetraveler.interaction.* 全绿（模拟器已验证=JVM）
- **T2（P1）BUG-0307 两条纯函数锁：eyeRayUsable 零值拒用 + tapLandingResolve 落点解析|P3**：证据 tablet/EyeRaySource.kt eyeRayUsable 零值拒用 + 每 N 帧读数；interaction/TapLanding.kt tapLandingResolve/panelUvOf；EyeRayUsableTest + TapLandingTest 全绿
- **T3（P1）hud-4 行拆实体几何（H8 前半：行矩形纯函数 + 命中归属）|P3**：证据 hud/HudRowEntities.kt 行实体命名/解析纯函数；HudInventoryLayout.cellAt + HudPage.hitAt 支持 targetEntityRow 优先；SpatialClick.targetEntityName 由平台 SpatialTapValue.targetEntity 带出，经 SpatialSurface.consume(click) 默认重载进入 HudDeckSurface.PendingTap.targetRow；两处 hud4 点击消费者传入；HudRowAttributionTest 7 例全绿（模拟器已验证=JVM）。剩余：真正建 8 个行实体并挂碰撞体 + 真机 A/B 属真机班次
- **T4（P1）抓握凸体近似与平板去正面距离场（GrabCatalog + grabShellHit + JVM 用例）|P3**：证据 interaction/GrabShell.kt 凸体近似（Sphere/Box，gapM + touches=手半径+物体侧外扩1cm）；FurnitureGrabPort.shell 默认球、CabinFurnitureGrab 改按壳距离判命中；PortalFrameGrab 改 1.70x2.20x0.30 盒（按门偏航），StarMapTableGrab 改 0.68x0.10x0.68 薄盒；平板 TabletGrab.surfaceGapM 已是双侧盒体距离场（BUG-0304 已修，本轮无需再动）；GrabShellTest 7 例全绿
- **T5（P1）双手规则与当前控制手读数（单手一件 / 双手接管 / 星图共同手势）|P3**：证据 CabinFistKeys 每侧去抖+resolveHandController 仲裁（rightFist/leftFist/controllerSide/controllerHandoff/grabKey）；PortholeEditorHost 四处抓握改用 grabHand(controllerSide)+grabKey，换手当帧松手；HandOwnershipTest 8 例全绿
- **T6（P1）沉浸星图帧节拍拆分（指向每帧 / 重投影按节拍）|P2**：证据 starmap/immersive/ImmersiveSceneCache.kt 纯缓存类（节拍到点才重投影/节拍外复用/首帧节拍外不写/清空不复用）；ImmersiveStarMapHost.frame 改用缓存 + 指向层每帧叠加；ImmersiveSceneCacheTest 5 例全绿
- **T7（P1）索引结账 + 最终报告|P2**：证据 索引 --check 通过；JVM 6110 用例全绿；APK 装到 emulator-5554 并启动（Stage 打开、HUD 四屏展开、CABIN-HAND 读数正常）

## 2. 不可抗力卡点与绕过

- 无

## 3. 已解决卡点

- 无

## 4. 未完成与仍阻塞

本轮交付的是**模拟器班次能做完的那一半**，下列项明确留给真机班次（都不阻塞本轮验收）：

| # | 未完成项 | 为什么本轮不做 | 归属 |
| --- | --- | --- | --- |
| 1 | BUG-0307 H8 后半：真正建出 hud-4 的 8 个行实体并挂 `CollisionComponent` / `InteractableComponent`，量命中开销 | 需要平台 `targetEntity` 真机派发验证 + 帧耗时读数；模拟器手部是常量位姿，无法判定"行是否判对" | 真机班次 |
| 2 | 眼追 / 手柄射线 A/B（比较同一按钮的 `uv.v`，判据 ≤ 半格高） | 需真机眼追校准与真实注视 | 真机班次 |
| 3 | BUG-0314 第 2–4 条：星图 HUD 点击改平台眼手协同派发、手势源唯一化、平移轮盘 | 需平台 `detectSpatialTapGesture` 真机行为与星图实体碰撞体实测 | 真机班次 |
| 4 | 双手规则的真机手感（右优先 / 交接帧松手是否可见瞬移） | 模拟器手部数据是常量拳（`CABIN-HAND` 右拳=是 / 左拳=是），只能验仲裁纯函数 | 真机班次 |

已记账的文档：`docs/bugs/BUG-0307`（状态改「部分修复」+ 新增 §4.1）、
`docs/bugs/BUG-0314`（第 1 条已落）、`docs/bugs/README.md` 索引表两行、`docs/index/files.md` 13 行、
`docs/index/modules.md` 家具行改写 + 新增「空间输入口径收敛」一行。

## 5. 上下文检查点

- 无

## 6. 验证与证据缺口

- 所有已完成任务均登记了证据。

## 7. 调研与产物

- 无调研记录
- 账本：`E:\pico\SpaceTraveler\docs\handover\iterations\2026-12-08-0630-2026-12-08-bug-0307\state.json`
