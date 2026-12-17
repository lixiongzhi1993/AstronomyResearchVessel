# 修改报告：长按 Home 重置视野（锚点、收起物体、重扫房间、舷窗吸附）

- 日期：2026-12-18
- 触发：用户需求（长按 Home 重置视野时一体化重置舱内布置）
- 影响面：设计 · 代码（`tablet` / `window.session` / `room.adapter` / `debug.command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补充 | 系统回正只触发重扫房间；`tickRoomScanSelfHeal` 演示房间 / 监控未运行时直接返回 | 回正执行整机重置：锚点摆到眼前 0.5 m、收起除舷窗外的物体并停唱片机音乐、强制完整重扫房间 mesh 与墙壁、舷窗吸附最近墙面并按 §6.2 挤出重叠 | 用户 2026-12-18 要求 |
| 2 | 实现 | 锚点位置保留上一次标定 / 默认位；物体保持放出；重扫只清状态不清稳定房间缓存 | 新增 `ViewRecenterReset.kt`、`PortholeWallResnap.kt`；`RoomMonitor.invalidateStable()`；`retryRoomScan(force, reason)`；调试指令 `recenter` | 同上 |
| 3 | 设计同步 | `porthole-editor.md` §6.0.1 只写重扫；§6.2 未写回正吸附 | 补写系统回正重置口径与 §6.2 第 4 条 | 同上 |

## 2. 每条变更的展开

### 2.1 系统回正 = 整机重置

- **原来的设计**：`porthole-editor.md` §6.0.1「系统回正」只写了头显参考系跳变触发重扫、恢复前台也重扫；不涉及锚点、物体与舷窗吸附。
- **新的设计**：检测到头显参考系在 1–150 ms 内位置跳变 > 0.20 m 或朝向点积 < 0.94（`RoomMonitor.referenceJump`）即触发 `resetViewOnRecenter()`：
  1. `stageFrame.invalidateOrigin()` 清旧 Stage→内容原点缓存，按**新头姿**把锚点模型摆到视线前方 **0.50 m**（`RECENTER_ANCHOR_FORWARD_M`，沿头显视线方向、零向量退回 Stage -Z），并置 `navSphereSettings.setAnchorVisible(true)`；
  2. 取消布置预览与全部抓握；清空 `hudDeployedItems`；收起平板、驾驶三件套、星图（沉浸 / 桌面）、天体唱片机（`dismiss()` 内部 `stopAll()` 立即停播）、望远镜、蜂鸟与天星花蜜、出舱盖与提示；HUD 面板与舷窗保留；
  3. 立刻按现有承载面把所有舷窗吸附到最近墙面（含虚拟窗的平移），并写入 `sampleCabinLayout(flush = true)`；
  4. `retryRoomScan(force = true, reason = "重置视野")`：清 `stageFrame` 原点缓存与 `RoomMonitor` 稳定缓存、令牌 +1，走 `watchRoom` → `RoomMonitor.watch` 的完整首次扫描（重读 mesh、平面与墙壁），不等同于原来的增量轮询；
  5. 新扫描结果落地（`appliedScanToken == scanToken`）后，再执行一次舷窗吸附与 §6.2 重叠挤出。
- **为什么改**：用户明确要求长按 Home 重置视野时锚点出现在头显前 0.5 m 左右、收起除舷窗之外的所有物体（唱片机停播）、触发房间 mesh 重建扫描（尤其是墙壁），并把舷窗吸附到最近墙壁、重叠按项目设计编号靠后朝玩家挤出。
- **影响**：
  - `app/src/main/java/com/spacetraveler/tablet/ViewRecenterReset.kt`（新增：锚点纯函数 + 待办状态）；
  - `app/src/main/java/com/spacetraveler/window/session/PortholeWallResnap.kt`（新增：最近墙吸附 + 补丁夹取 + 调 `separateRealWindows`）；
  - `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt`（`resetViewOnRecenter` / `resnapPortholesToNearestWalls` lambda、`supplyRoom` 扫描后补吸附、`tickRoomScanSelfHeal`、`retryRoomScan`）；
  - `app/src/main/java/com/spacetraveler/room/adapter/RoomMonitor.kt`（`invalidateStable()`）；
  - `app/src/main/java/com/spacetraveler/debug/command/DebugCommand.kt` / `DebugCommandParser.kt`（`recenter` / `重置视野` / `回正`）。
- **没覆盖的**：HUD 常驻面板（导航 / 状态）不收起；舷窗编号与轮廓不变；未在真机上验证 PICO 长按 Home 是否每次都产生参考系跳变（本轮仅模拟器 / JVM 可验）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/porthole-editor.md` §6.0.1 | 系统回正改为整机重置口径（锚点 0.5 m / 收起物体 / 强制重扫 / 舷窗吸附） |
| `docs/design/porthole-editor.md` §6.2 | 增加第 4 条：回正先吸附最近墙面，再按编号挤出重叠真窗 |
| `docs/changes/README.md` | 新增本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | 定向单测通过（`ViewRecenterResetTest` / `PortholeWallResnapTest` / `DebugCommandParserTest` / `HostBudgetTest`）；主代码与单测代码编译通过；索引 `--check` 通过 | 未验证（仅 JVM） |
| 模拟器 | `recenter` 调试指令与长按 Home 参考系跳变路径待模拟器实测 | 未验证 |
| 真机 | 长按 Home 系统回正行为待真机验证 | 未验证 |

## 5. 未决问题

- PICO 真机上长按 Home 是否只会改参考系而不暂停 Stage（若同时触发 onPause / onResume，需要确认跳变采样仍落入 150 ms 窗口）。
- 真实房间的 `roomSurfaces` 若因权限 / 扫描失败尚未就绪，回正后舷窗保持原位并等待扫描落地后补吸附。
