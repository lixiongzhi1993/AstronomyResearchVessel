# BUG-0280：平板设置里切星图模式不生效，编译期开关顶替了设置

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-05 全项目审查发现，同日模拟器 A/B/A 验证） |
| 影响模块 | `starmap` / `settings` / `debug` / 组合根 `tablet` |
| 回归锁 | `ImmersiveChartModeTest` 4 例 + 模拟器两侧实体级 A/B |
| 相关文档 | [`docs/design/immersive-star-map.md`](../design/immersive-star-map.md) §12 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `设置里切了没反应`、`星图模式`、`沉浸式/桌面沙盘` | 用户视角 |
| `DEBUG_IMMERSIVE_STAR_MAP`、`immersiveChartActive`、`fallBackToTabletop` | 代码检索词 |
| `ImmersiveChartMode`、`immersive.mode` | 存档键与枚举 |

**可观察的行为**：

- 平板 → 设置 → 星图模式，在 `沉浸式` 与 `桌面沙盘` 之间改，退出重进舱内后**仍是沉浸式立方体**；
  设置页的值能记住（重进设置页显示的是改后的值），但运行时不认。
- 把源码里 `DEBUG_IMMERSIVE_STAR_MAP` 改成 `false` 再编译，才回得到桌面沙盘。

**不成立的行为**（排除误解）：

- 不是存档没写：`shared_prefs/spacetraveler_settings.xml` 里 `<string name="immersive.mode">` 确实被改了。
- 不是设置页没接：`SettingsAppScreen` 写的就是 `immersiveChartSettings`，键也对。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机一致（纯 Kotlin 分支） |
| 前置 | 默认设置（无 `immersive.mode` 键） |
| 步骤 | 1. 设置页把模式改成 `TABLETOP` → 2. 回舱（或冷启）→ 3. 看星图 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：运行时的模式分支读的是编译期常量 `DEBUG_IMMERSIVE_STAR_MAP = true`，
`ImmersiveChartSettings.mode` 只被设置页读写，组合根从头到尾没读过它。

- 根因 A（`debug/DebugSwitches.kt:955`）：`const val DEBUG_IMMERSIVE_STAR_MAP = true`。
- 根因 B（`tablet/PortholeEditorHost.kt`）：10 处分派点全部写成
  `if (DEBUG_IMMERSIVE_STAR_MAP)`，覆盖建宿主、面板绑定、手势、指针命中、帧推进、
  HUD 命中、锚点放置、初始化、释放。
- 根因 C：`ImmersiveChartSettings.fallBackToTabletop()` **零调用者** —— 沉浸宿主装配失败时
  既不回表盘也不报错，星图直接不出现；而 `bindStarMapPanel` 在"沉浸模式"分支里提前 return，
  表盘那套也不会被绑上，**两条路都断**。

**为什么以前没发现**：默认值恰好等于"想要的效果"（沉浸式），开关写死在源码里也能跑通演示；
设置页的三参数（边长 / 边界 / 挤压）确实生效，掩盖了"模式"这一项没生效。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 删掉 `DEBUG_IMMERSIVE_STAR_MAP`，改成装配期求值一次的 `immersiveChartActive` | `PortholeEditorHost.kt` |
| 2 | 4 处 `when` 分派点改读 `immersiveChartActive`；其余提前 return 同源 | 同上 |
| 3 | `HudInventoryItem.STAR_MAP` 打开时：沉浸模式且 `rigReady == false` ⇒ 拒绝部署 + `fallBackToTabletop()` 落盘 + WARN 日志 | 同上 |
| 4 | `DebugCommand.ImmersiveChart` 与释放路径在表盘模式下**不再初始化**惰性宿主 | 同上 |
| 5 | 设置页补一行提示：模式切换在**下一次进舱**生效 | `SettingsAppScreen.kt` / `strings.xml` |
| 6 | `ImmersiveStarMapHost` 暴露 `rigReady`（实体层是否真的建起来了） | `immersive/adapter/ImmersiveStarMapHost.kt` |

**不变式**：

> 活动模式 = `ImmersiveChartSettings.mode`（装配期读一次）；沉浸模式且实体层未建立时，
> 星图必须降级为桌面沙盘并在设置里落盘，不允许两套都不出现。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `ImmersiveChartModeTest` 4 例（默认 IMMERSIVE / 认不出回默认 / 存档名往返 / 兜底 TABLETOP） | `模拟器已验证` |
| 模拟器 A | 存档写 `TABLETOP` → 冷启进舱：日志 `STARMAP: 沙盘构造开始` + `StarMapRigRoot` + `星图桌已就绪`，**无一条 `IMMERSIVE: 建件`**；`chart status` → `本 Stage 的星图模式是桌面沙盘（设置页切回沉浸式后离开舱内再进入）` | `模拟器已验证` |
| 模拟器 B | 存档改回 `IMMERSIVE` → 冷启进舱：`IMMERSIVE: 建件[预览光点/边界圈/菜单片/HUD 片/背板/光标片/悬停片/滑块手柄]` 13 件齐全，`chart status` 返回 13 个实体 | `模拟器已验证` |
| 全量单测 | 570 套 / 5 410 例 / 0 失败 | `模拟器已验证` |

**未验证的部分**：

- 沉浸宿主装配**真的失败**时（资产缺失 / SDK 异常）的降级路径只做了代码级检查与 `rigReady` 判据，
  没有真造成一次装配失败去跑；`fallBackToTabletop()` 落盘与 WARN 日志未在日志里目击。
- 真机同断言（纯分支，预期一致）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.immersive.ImmersiveChartModeTest"
```

日志判据（模拟器）：

- 表盘模式：`rg "STARMAP: 沙盘构造开始"` 命中，`rg "IMMERSIVE: 建件"` 不命中；
- 沉浸模式：`rg "IMMERSIVE: 建件"` 命中 ≥ 10 条；
- 两种模式下 `chart status` 都不能返回空。

## 7. 踩坑教训

1. **"设置页能改"不等于"设置页被读"**：这两件事要分别验证 —— 前者看 UI 回显，后者看运行时日志。
2. 一个 `const val` 被 10 处分派点引用时，任何"临时默认值"都会变成**唯一事实**；
   临时开关必须有"谁在读它、什么时候删"的注释，否则三个月后没人敢删。
3. 降级路径（`fallBackToTabletop`）写好却零调用者，等于没有降级。
   凡是"失败时回退"的方法，必须在装配失败分支里能看到它被调。

**如果只能留一句**：运行时的模式只能来自**持久化设置**，编译期常量不是开关。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 模拟器 | 设置页切 `TABLETOP` 后冷启 | —（首次） | — |

## 9. 未决 / 边界

- 设置页的模式切换仍然要"离开舱内再进入"才生效（装配期求值，符合"禁止在渲染循环里 `if`"的约束）；
  若以后想让它在舱内即时切换，需要走"拆宿主 → 重建"的显式流程，而不是每帧读设置。
- 桌面沙盘模式下 `chart` 指令改为返回明确拒绝文案（而不是静默排队），便于取证时判形态。
