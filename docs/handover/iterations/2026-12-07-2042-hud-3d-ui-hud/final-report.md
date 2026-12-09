# 自主迭代报告：2026-12-07-2042-hud-3d-ui-hud

- 目标：让自绘 HUD / 3D UI 接入平台空间输入（眼追+捏合），先落标准交互规范与准入闸，再改沉浸控制条/出舱弹窗/HUD 切换按钮，模拟器初步验证后申请真机验收
- 生成时间：2026-12-07 21:57:50

## 1. 本轮自主迭代完成的工作

- **T1（P1）调研并落标准交互规范文档（平台空间输入链路 + 四件套 + 准入闸）@P3**：证据 docs/design/interaction-standard.md 落成（平台链路 C1-C3 + 四件套 + 准入闸 R1-R5 + 现状清单 + 验收口径）
- **T2（P1）抽出统一空间点击 sink 与平台手势输入源（detectSpatialTapGesture / PointerEvent）@P3**：证据 interaction/{SpatialClick,SurfaceProjection,SpatialClickRouter}.kt + interaction/adapter/SpatialTapSource.kt + platform/InteractableSurface.kt；30 项单测全绿
- **T3（P1）沉浸浮动控制条接平台输入（碰撞体 + 可交互 + 复用 MediaBarState 命中）@P3**：证据 MediaBarEntity 挂 Collision+Interactable 并随显隐同步；MediaImmersiveBarRig 实现 SpatialSurface(consumer=press)+hoverAt+pointAtUv；MediaImmersivePage 挂 spatialHoverInput/spatialTapInput；media tap 调试指令
- **T4（P1）出舱弹窗与 HUD 切换按钮接平台输入@P3**：证据 EgressPromptRig 与 HudToggleChipRig 实现 SpatialSurface（contains/consume/hoverAt，受控 @Volatile 跨线程）+ attachInteractableSurface + 显隐联动 setSurfaceInteractive；舱内/地表两处注册进 SpatialInputHub；InteractiveSurfaceCatalog 两条改 MIGRATED、PENDING_MAX 3→1
- **T5（P1）准入闸：架构测试锁住可点面必须挂 Collision+Interactable@P2**：证据 SpatialInputRulesTest 三例通过：MIGRATED 必须挂组件+注册路由、PENDING 必须可 grep 且有上限、SYSTEM_PANEL 不许自己接
- **T6（P1）模拟器初步验证与索引结账@P2**：证据 639 套/5920 例 0 失败；模拟器：spatial tap 命中 hud.toggle.chip 且四屏真的切换；egress.prompt 站上舱盖后 uv=(0.75,0.75)→CONFIRM 并切到地表 Stage；隐藏面不抢点（未命中任何面）

## 2. 不可抗力卡点与绕过

- 无

## 3. 已解决卡点

- 无

## 4. 未完成与仍阻塞

- 无

## 5. 上下文检查点

- 无

## 6. 验证与证据缺口

- 所有已完成任务均登记了证据。

## 7. 调研与产物

- 无调研记录
- 账本：`E:\pico\SpaceTraveler\docs\handover\iterations\2026-12-07-2042-hud-3d-ui-hud\state.json`

## 8. 追加（真机验收后的修正，2026-12-07 22:30）

真机验收发现：**平台命中了面，应用一次也没认领**（`输入路由=6次 认领=0次`）。

- 根因：[BUG-0300](../bugs/BUG-0300-spatial-tap-view-pixel-unit.md) —— `SpatialTapValue.position`
  是 **`ViewCoordinateSpace.Local`（虚拟像素）**，被当成 Stage 米直接判几何。
- 修复：`SpatialTapSource` 增加 `spaceOf` 换算入口（`SpatialViewContent.convertPosition`），
  `SpatialInputHub.attachContent/spacePointOf`，三个 Stage 各自绑定容器；换算失败不派发。
- 验证：真机眼追捏合 `像素=(1246,-1730,-397) → 场景=(-0.01,0.98,-0.41)m`、`处理=true`，
  四屏 HUD 收起 → 展开；全量单测与索引 `--check` 通过。
- 变更报告：[`changes/2026-12-07-spatial-tap-view-pixel-to-meter.md`](../../changes/2026-12-07-spatial-tap-view-pixel-to-meter.md)
- 仍欠：真眼球注视（需 `EYE_TRACKING` 权限）、出舱弹窗 / 沉浸控制条真机复跑。
