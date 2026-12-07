# BUG-0273：中间屏改用平台面板后，`visible off` / 收起驾驶组件都藏不住这块屏

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1 |
| 影响模块 | `cockpit`（中间屏承载实体） / `tablet`（宿主显隐回调） |
| 回归锁 | 无 JVM 锁（判据是"平台面板不认 `isVisible`"这一平台副作用）；审据 = §6 的 A/B 求差 |
| 相关文档 | [KB C95](../knowledge-base/pico-emulator/05-observed-limits.md) · [BUG-0266](BUG-0266-console-screen-visibility-overwritten.md)（同类：显隐被覆盖）· [设计](../design/cockpit-console-screen.md) §1.1 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `中部屏藏不住` / `屏还在` / `收起驾驶组件屏还亮着` | 用户视角 |
| `cockpit screen visible off` 没反应 / A/B 求差 0 像素 | 调试视角 |
| `中间屏=隐藏` 但画面仍在 | 读数与画面分叉 |
| `平台面板` / `AttachmentPanel` / `isVisible` | 根因侧关键词 |

**可观察的行为**：

- `cockpit screen visible off` 回执写 `中间屏=隐藏`，但画面里那块屏**一点都不变**；
- `hud item cockpit_gear` 收起三件套（仪表台、推杆、摇杆全部消失）后，**中间屏仍悬在原位发光**；
- 仪表台被墙挡住（逐像素遮挡判定生效）时同样只藏网格、不藏屏。

**不成立的行为**：

- 不是"面板没画出来"：屏区主色恰是面板声明的 `#0B1119`（16 025 采样点），
  切标签页会让屏区 23 587 像素变化 —— 面板确实在画，也确实在响应重组。
- 不是"`isVisible` 没写进去"：承载盒（1 cm 黑盒）跟着消失了，说明写入生效，只是平台面板不认它。

## 2. 复现条件

| 项 | 环境 |
| --- | --- |
| 环境 | 模拟器（Emulator 6.2.1 / SDK 6.2.8），舱内 Stage |
| 前置 | 仪表台三件套已放出、中间屏已建立（`cockpit status` 有 `面板=930x796px`） |
| 步骤 | ① 截图 → ② `cockpit screen visible off` → ③ 截图 → 逐像素求差 |
| 必现 | 必现（同一状态连拍 A/A 为 0 像素，排除截图冻结，KB C93） |

## 3. 根因

**平台托管面板的四边形不跟随父实体的显隐。** 面板挂在承载实体 `CockpitConsoleScreen`
（`consoleRoot` 的 1 cm 黑盒子实体）下，`ModelComponent.isVisible = false` 只让黑盒不画，
面板这一层由平台在它自己的合成通道里画，不读 ECS 的可见性。

同一条事实平板早就踩过：`TABLET_PARKED_POSITION_M` 的注释写明收起只能"搬走"，
本轮把中间屏迁到平台面板时漏掉了这条（旧贴图版是一块普通四边形，`isVisible` 就够）。

## 4. 修复

- **收起 = 搬走**：承载实体在 `visible × parentVisible` 为假时写到
  `PARKED_LOCAL_POSITION_M = (0, −30, 0)`（仪表台局部，地板下方 30 m）；
- `isVisible` 仍然写（顺手把黑盒也藏掉），但**不再是唯一的显隐手段**；
- 位置与显隐合并进同一个写入口 `applyVisibility()`：`placedOn` 只负责摆位与朝向，
  不再自己写 `setPosition`（否则调试偏移会把已收起的屏搬回来）。

**不变式**：`visible && parentVisible` 为真 ⇔ 承载实体在玻璃面上；为假 ⇔ 在 `y = −30 m`。
两者之间没有第三种状态（不需要"半隐藏"）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `cockpit screen visible off` A/B | 屏区底色像素 **65 695 → 198**；差异框 = 整块屏（x 1055–1433 / y 1830–2063） | `模拟器已验证` |
| `hud item cockpit_gear`（收起三件套） | 同一判据 **→ 198**（屏跟着灰掉） | `模拟器已验证` |
| 恢复（`visible on` / 放出驾驶组件） | 屏回到玻璃面，`cockpit screen tap` 仍能切页 | `模拟器已验证` |
| 真机 | 未做 | `未验证` |

## 6. 复测清单

1. `.\gradlew.bat :app:testDebugUnitTest` 全绿；
2. 舱内 `cockpit screen visible off` → 截图（`tools/emulator/shot.py`）→ 屏区底色 `#0B1119`
   的像素数应 < 1 000（正常显示时约 6.5 万）；
3. `hud item cockpit_gear` 收起 → 同一判据；放出后 `cockpit screen tap 0.813 0.085` 应回
   `命中=标签页=自动驾驶`。

## 7. 踩坑教训

- 平台面板是**平台画的**，ECS 的 `isVisible` 只对"我们自己的网格"有效；
  凡是"挂在平台面板上的东西"，收起一律用位置表达（搬远），不要用可见性表达。
- 迁移渲染通道时，**旧实现里"顺带成立"的行为要重新验一遍**：`isVisible` 在贴图版成立，
  在面板版不成立，而两版共用同一个 `visible` 字段 —— 读数一致、画面不一致。

**如果只能留一句**：平台面板藏不住，只能搬走。
