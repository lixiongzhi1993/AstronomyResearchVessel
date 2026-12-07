# 交接：中央仪表台中间屏 + 导航球双角色 + hud-4 停留误触布置（2026-12-04）

> 接续本会话：2026-12-04 08:0x → 14:1x（第三轮）。
> 权威位置：中间屏 / 导航球 / HUD-3 →
> [`changes/2026-12-04-cockpit-console-screen.md`](../changes/2026-12-04-cockpit-console-screen.md)
> + [`design/cockpit-console-screen.md`](../design/cockpit-console-screen.md)；
> 星图 HUD 背板 →
> [`changes/2026-12-04-starmap-hud-backdrop.md`](../changes/2026-12-04-starmap-hud-backdrop.md)
> + [`design/immersive-star-map.md`](../design/immersive-star-map.md) §10；
> hud-4 停留误触 →
> [BUG-0267](../bugs/BUG-0267-hud-4-hover-enters-placement.md)
> + [`changes/2026-12-04-hud-4-hover-placement.md`](../changes/2026-12-04-hud-4-hover-placement.md)。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

### 1.1 中央仪表台中间屏（三标签页）

- 新模块 `app/src/main/java/com/spacetraveler/cockpit/`：
  `ConsoleScreenPage`（信息 / 定位 / 自动驾驶三页不可变数据）、`ConsoleScreenLayout`
  （梯形几何常量 + 每个 `v` 自己的半宽 + 命中判定）、`ConsoleScreenRasterizer`（512×384 光栅化）。
- 适配层 `cockpit/adapter/CockpitConsoleScreenRig.kt`：屏挂成仪表台根的**子实体**，
  局部坐标直接写；显隐 = 自身开关 × 父级结论（单一写者，BUG-0266）。
- 组合根 `tablet/PortholeEditorHost.kt`：每帧组页（变了才重光栅化）+ 手柄射线点击分发。
- 调试点屏：`cockpit screen visible <on|off>` / `frame <on|off>` / `shift <右> <上> <法线>` /
  `tap <u> <v>`，`cockpit status` 有屏读数。

### 1.2 导航球双角色目标

- `navsphere/NavTargetMarking.kt` 新增 `NavTargetRole`（`PERMANENT` / `TEMPORARY`）：
  常驻锁定 = 绿圈 + 绿填充 + 绿箭头；临时目标 = 旧黄圈 + 橙红填充 + 黄箭头（箭头 ×0.6）。
- 临时目标来自定位页点行星；不写 `FlightSession`，锁定读数与 HUD-3 仍只指向常驻目标；
  飞离本行星系自动取消。刷新签名纳入 `role` 与 `sizeScale`（换角色必须重烘）。

### 1.3 HUD-3 驾驶模式行 + 自动展开

- `HudDeckPage.drivingMode`（`MANUAL` / `AUTOPILOT`）：第七行「手动驾驶中…」（默认黄）/
  「自动驾驶中…」（绿）。模式切换时 `hudRuntime.expand(HUD_3, now)` 一次，
  之后沿用既有 5 s 视线离开收起，**没有新增计时器**。

### 1.4 自动驾驶页 + 手动接管退出

- 自动驾驶页显示公交站式航线 + 开始 / 停止按钮，走既有航线状态机。
- `FlightControl.noteManualInput()` 只由玩家输入路径调用（平板轮盘 / 推力杆 / 滚转 / 全停）；
  `advanceRoute` 比较计数器，变化即 `stopRouteFromDraft()`。自驾自己发的轴 / 杆位不计入。

### 1.5 星图默认收起 + HUD 半透明黑灰背板

- `hudDeployedItems` 初始集合**不含星图**（用户要求：全息立方体挡仪表台与舷窗）；
  与 `ImmersiveStarMapHost.visible` / `StarMapSandboxHost.playerVisible` 的默认值三处一致。
- 星图 HUD 面板贴图仍走 `ADD`（透明）；"压暗背景"改由面板法线后方 **1.5 mm** 的独立
  圆角矩形承担（`ImmersiveHudBackdrop`）：顶点色 RGB `0.09/0.10/0.11`、alpha `0.62`。
  **颜色必须写顶点色** —— 无贴图的 `UnlitMaterial` 忽略 `setBaseColor`。

### 1.6 hud-4 停留误触布置（BUG-0267）

- 新增 `hud/HudInventoryActivation.kt`：`HudRowActivationSource`（`HOVER` / `CLICK`）、
  `HudRowAction`（`SWITCH` / `BEGIN_PLACEMENT` / `IGNORE`）、纯函数 `HudInventoryRowPolicy`、
  按物品 key 的 **0.40 s** 免疫窗 `HudRowRearmGuard`。
- `PortholeEditorHost`：停留与扳机点击收敛成唯一入口 `activateHudInventoryRow(item, source, now)`。
  **停留只能收起已放出的行；未放出的行停留什么都不做；放出 / 布置只能由扳机点击发起。**
- `ControllerRaySource.injectClick()` + 调试指令 `hud click`（别名 `hud trigger`）。

### 1.7 调试规则

- 新增 [`.cursor/rules/debug-isolation.mdc`](../../.cursor/rules/debug-isolation.mdc)：
  调试具体功能前先 `panel hide` / `tablet hide` / `hud hide` 等清场，避免截图混入无关界面。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **558 个套件 / 5 304 例 / 0 失败 / 1 skipped** | `模拟器已验证`（JVM） |
| `.\gradlew.bat :app:assembleDebug` + 安装到 `emulator-5554` | 通过 | `模拟器已验证` |
| 模拟器实机跑 Live 空间场景（`SpatialStubActivity`，pid 32439） | 进入场景、调试通道 `8766` 可用 | `模拟器已验证` |
| BUG-0267 复现 → 修复 | 修复前 `hud ray -20 -12` 停留 0.6 s → `hud place status` = `星图 虚影 可放置`；修复后同机位停留 1.5 s 保持 `未激活`；`hud click` 才进布置，再 `hud click` 落定 | `模拟器已验证` |
| 托盘地形六边形 | 非缺陷：`H ≤ 200 m` 才画；`land 150` 后 `cockpit status` 回 `托盘=地形+飞船壳(4515+969面)` | `模拟器已验证` |
| `python tools/index/build_index.py --check` | 退出码 0 | `模拟器已验证`（脚本） |
| 星图 HUD 背板「半透明黑灰」观感 | 只验了实体存在与 `背板实体=` 回读，未逐像素 A/B | `未验证` |
| 导航球黄点 / 黄箭头取景 | 模拟器没有相机位姿 API，未取景 | `未验证` |
| 真机扳机双击手感、真机混合 | 未测 | `未验证` |

## 3. 未完成工作

- **星图 HUD 背板观感的像素级判据**：需要一条"面板后方亮背景被压暗约四成"的 A/B
  （前置：能拿到含空间层的截图，当前模拟器截图管道拿不到，见 KB C20；真机可直接人眼判）。
- **导航球临时目标取景**：需要换一个观察方位（模拟器没有相机位姿 API），或真机头部转动取证。
- **真机双击节奏**：`hud click` 只能注入**单次**点击，0.40 s 免疫窗的真实手感（双击是否被误吞）只能在真机上确认。
- **定位页可点范围**：目前只画行星；卫星 / 伴生天体是否也要可点，等负责人确认后再说。
- **屏面玻璃高光下的文字对比度**：屏压在玻璃高光上时的可读性没有专门调过。

## 4. 注意事项

- **hud-4 的入口纪律**：不要再给"停留"加任何"放出 / 布置"副作用。复发形态就是
  "收起一个物体，前方立刻悬着它的虚影"（BUG-0267）。判定只走 `HudInventoryRowPolicy`。
- **免疫窗不是全局节流**：`HudRowRearmGuard` 按物品 key 记时间；改成全局会让玩家
  在 0.4 s 内无法操作第二件物品。
- **星图默认收起的三处一致**：`hudDeployedItems` / `ImmersiveStarMapHost.visible` /
  `StarMapSandboxHost.playerVisible`，任一漂移 → hud-4 说"已放出"而画面是空的。
- **背板颜色只能写顶点色**：无贴图的 `UnlitMaterial` 忽略 `setBaseColor`，会画成灰白玻璃。
- **仪表台屏必须挂成子实体**：改成"顶层实体 + 每帧读父四元数写世界位姿"会让屏整体上浮约 0.35 m。
- **模拟器进入空间场景**：`SpatialLaunchActivity` 不接受 `adb input tap` 注入；
  用 `uiautomator dump` 找「调试：进入场景（可调沉浸度）」按钮再点，**不要写死坐标**。
- 根 `README.md` 第 6 节的「本机环境事实」本轮没有变化（模拟器 / adb / 端口都沿用），无需更新。

## 5. 不要做

- ❌ 用"停留"触发物品放出 / 进入布置模式（BUG-0267 的复发形态）
- ❌ 把星图默认放出（用户明确要求收起；全息立方体会挡仪表台与舷窗）
- ❌ 给无贴图的 `UnlitMaterial` 用 `setBaseColor` 上色（不生效）
- ❌ 把仪表台屏改成顶层实体 + 世界位姿二次换算（会悬空）
- ❌ 在 `docs/design/` 里复制修改报告正文（design 记现行方案，changes 记从什么改到什么）
