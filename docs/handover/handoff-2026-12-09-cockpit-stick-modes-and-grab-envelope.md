# 交接 2026-12-09（第 9 轮）：摇杆两模式复活 · 望远镜收屏 · 抓握壳退出甲板

- 会话时段：2026-12-09 21:00 – 22:20（模拟器班次，无真机授权）
- 起始状态：上一轮（坐标空间转换）的 35 个文件改动留在工作区未提交；本轮在此基础上继续改
- 索引：本轮无新增 `.kt` 文件；`python tools/index/build_index.py --check` 退出码 **0**

## 1. 变更内容

### 1.1 需求追溯（本轮每条工作对应哪条需求）

| # | 本轮工作 | 需求描述与出处 | 实现路径 | 缺陷记录 |
| --- | --- | --- | --- | --- |
| 1 | 滚转模式：杆只前后动 → 俯仰 + 翻滚两轴 | 用户 2026-12-09 第 3 条「摇杆三模式」（[`changes/2026-12-09-cockpit-throttle-detents-buttons-stick-modes.md`](../changes/2026-12-09-cockpit-throttle-detents-buttons-stick-modes.md) §2.2）；本轮原话「摇杆左推飞船朝左翻滚(当前缺失)……平板上的转向轮盘保留俯仰方向，并把左右转向替换成左右翻滚」 | `cockpit/CockpitStickMode.kt`、`cockpit/adapter/CockpitAssemblyRig.kt`、`tablet/PortholeEditorHost.kt`、`tablet/TabletShell.kt`、`tablet/flight/FlightAppScreen.kt`、`values*/strings.xml` | [BUG-0336](../bugs/BUG-0336-cockpit-stick-roll-strafe-mode-dead.md) |
| 2 | 横移模式：摇杆完全无效 → 对应平移轮盘 | 同上第 3 条 + 本轮原话「实际上是让摇杆对应平板控制上的平移轮盘」 | 同上（`channels` 的 `strafeUp / strafeRight` + 五轴写入） | [BUG-0336](../bugs/BUG-0336-cockpit-stick-roll-strafe-mode-dead.md) |
| 3 | 转向模式回归 | 本轮原话「注意，飞行摇杆的转向模式当前正确，别改错了」 | 未改 `TURN` 分支；新增断言锁住 | [BUG-0336](../bugs/BUG-0336-cockpit-stick-roll-strafe-mode-dead.md) §5 |
| 4 | 望远镜收起后目镜屏 / 支架屏残影 | 本轮原话「望远镜隐藏了，但是望远镜的目镜屏幕和支架显示屏有残留」；放出 / 收起入口与「挖孔回填」见 `tablet/PortholeEditorHost.kt:setTelescopeDeployed` | `tablet/PortholeEditorHost.kt`、`telescope/adapter/TelescopeAssemblyRig.kt`、`TelescopePanelRig.kt`、`TelescopeImageRig.kt`、`TelescopeInstallationRig.kt` | [BUG-0337](../bugs/BUG-0337-telescope-screens-residue-after-stow.md) |
| 5 | 即时抓握壳退出甲板 + 底座整块可抓 | 本轮原话「即时抓握区域设置太低了，延伸到了底座上……底座的自锁定抓握区域没有完整覆盖底座」；优先序口径见 [`design/grab-interaction.md`](../design/grab-interaction.md) §4.3（2026-12-08 用户定：即时抓握优先于自锁定） | `cockpit/CockpitGrabEnvelope.kt` | [BUG-0338](../bugs/BUG-0338-grab-envelope-overflows-onto-deck.md) |

### 1.2 关键改动

| 文件 | 改了什么 |
| --- | --- |
| `cockpit/CockpitStickMode.kt` | 新增 `CockpitStickDeflection`（模型两轴偏折）与 `CockpitStickMapping.visualDeflection(mode, channels)`（按模式**回读通道**）、`rotatePadChannels(mode, pitch, lateral)`（滚转模式轮盘左右接 `ROLL`） |
| `cockpit/adapter/CockpitAssemblyRig.kt` | `update(...)` 新增 `stickDeflection` 参数，枢轴改用 `CockpitStickMotion.rotationForInputs(deflection.pitch, deflection.lateral)`；不再拿 `yawInput` 当横向 |
| `tablet/PortholeEditorHost.kt` | ① 五轴成对写入（含 `STRAFE_HORIZONTAL / STRAFE_VERTICAL`）；② 新增 `cockpitStickMode` 只读 Compose 状态，每帧从 `deckStep.visual.mode` 镜像；③ `cockpit status` 增 `飞行轴=(前后/偏航/滚转/横移H/横移V)`；④ `setTelescopeDeployed` 追加 `telescopeRig.setImageVisible(visible)`；⑤ 望远镜异步装好后按当前开关补一次 `setImageVisible(false)` |
| `tablet/TabletShell.kt` | 把 `host.cockpitStickMode` 传给 `FlightAppScreen` |
| `tablet/flight/FlightAppScreen.kt` | 转向轮盘 `onDeflection` 走 `rotatePadChannels`；标签按模式切 `flight_rotate_axes` / `flight_rotate_axes_roll`；切模式那帧清 `YAW` / `ROLL` |
| `values/strings.xml`、`values-en/strings.xml` | 新增 `flight_rotate_axes_roll` =「滚转 / 俯仰」 |
| `telescope/adapter/TelescopePanelRig.kt` | 收起时四层（stars / markers / reticle / cursor）逐层写 `false` **且把记录值改成 `false`**；`describe()` 增 `整块=` |
| `telescope/adapter/TelescopeAssemblyRig.kt` / `TelescopeImageRig.kt` / `TelescopeInstallationRig.kt` | `describe()` 增 `整机=` / `像面 整块=`；`TelescopeInstallationRig.summoned` 只读属性 |
| `cockpit/CockpitGrabEnvelope.kt` | `JOYSTICK_SHAFT_BOTTOM_Y_M` `0.086 → 0.130`；`THROTTLE_GRIP_CENTER_Y_M = 0.148`、`THROTTLE_GRIP_HALF_M.y = 0.028`（盒范围 `0.120…0.176`）；底座盒尺寸未动 |
| 测试 | `CockpitStickModeTest` +6 例（模型偏折 / 轮盘映射 / 松手回正）；`CockpitGrabEnvelopeTest` +1 例「底座面上只命中底座壳_即时抓握不再向下溢出」 |
| 文档 | `docs/bugs/BUG-0336..0338`、`docs/bugs/README.md` 两表各 3 行、`docs/design/grab-interaction.md` §5.7 表与第 4 条口径、`docs/design/flight-controls.md` §1.5 两行、`docs/changes/...stick-modes.md` §2.2.1、`docs/requirements/notes-2026-12-09.md` 第 9 轮、`docs/requirements/index.md` 一行 |

## 2. 开发总结

### 2.1 已验证（模拟器）

| 判据 | 读数 |
| --- | --- |
| 滚转模式斜推 | `飞行轴=(前后=-0.48 偏航=+0.00 滚转=+0.97 横移H=0 横移V=0)`、`实体杆=(前后=-0.5 左右=1.0)`、`显示角=(pitch=-10.6 yaw=0.0 roll=+21.3)` |
| 横移模式斜推 | `飞行轴=(前后=+0.00 偏航=+0.00 滚转=+0.00 横移H=+0.48 横移V=-0.48)`、`实体杆=(前后=-0.5 左右=0.5) 摇杆角=12.31°` |
| 转向模式回归 | `飞行轴=(前后=0 偏航=+0.48 滚转=0 …)`、`显示角=(pitch=-0.0 yaw=13.5 roll=0.0)` |
| 望远镜放出 | `整机=放出`、`像面 整块=开`、`支架屏 整块=开 层=c1s1m1r1u0` |
| 望远镜收起 | `整机=收起`、`像面 整块=关 不透明度=0.00`、`支架屏 整块=关 层=c0s0m0r0u0` |
| 底座自锁定抓握 | `cockpit grab joystick` ⇒ `抓握=GRABBED 语义=自锁定 目标=joystick`；`cockpit grab joystick.lever` 仍 `即时` |
| 底座面探针 | `CockpitGrabEnvelopeTest`「底座面上只命中底座壳」：9 个甲板点全部"不进即时壳 + 进底座壳" |

### 2.2 已验证（JVM）

- `.\gradlew.bat :app:testDebugUnitTest` 退出码 **0**（全量，含上一轮新增的
  `RoomScanTransformTest` / `CabinLayoutStoreVersionTest` / `StageSpaceRulesTest`）。
- `CockpitStickModeTest` 13 例全绿；`CockpitGrabEnvelopeTest` 11 例全绿。
- `python tools/index/build_index.py --check` 退出码 **0**。

### 2.3 未验证

- 平板转向轮盘在滚转模式下**真实拖动手感**与「滚转 / 俯仰」标签在 3D 贴图上的可读性
  （模拟器不能拖 Compose 轮盘，KB C13；只能人眼）。
- 望远镜收起后的**人眼 / 像素 A/B**（本轮只有显隐读数；没有截图求差）。
- 底座 3 s 蓄力抓握在真手上的手感；以及"手落在底座上时不再先命中杆"的真人验证。
- 真机上四条的全部结论。

## 3. 未完成工作

| 项 | 前置条件 |
| --- | --- |
| 真机复验本轮四条（滚转 / 横移的杆手感与船响应、望远镜残影人眼 A/B、底座 3 s 蓄力） | 开发人员当轮明确「开始真机调试」+ 戴头显配合 |
| 横移模式是否也把平板转向轮盘换成平移盘 | 需求拍板（用户原话只要求实体杆对应平移轮盘） |
| 横移模式杆的前后偏折方向是否符合"升降"直觉 | 手感反馈；现在前推 = 杆前倾 = 垂直向下 |
| 上一轮（坐标空间）遗留：A1/A2/A3 画面判据、B4/B5、C2 的 `眼位换算Δ` | 真机授权；见 [`handoff-2026-12-09-coordinate-space-conversion.md`](handoff-2026-12-09-coordinate-space-conversion.md) |
| 全部改动仍未提交 | 建议分 5 笔：坐标空间 A 类入口 / 房间与座舱换算 / C 组 + 存档迁移 / 静态闸 + 文档 / **本轮四条修复 + BUG-0336..0338** |

## 4. 注意事项

- **通道与偏折是两件事**：`CockpitStickChannels` 决定"左右接给哪个飞行轴"，
  `CockpitStickDeflection` 决定"模型往哪倒"。新增飞行轴时必须同时检查三处：
  组合根写没写、模型读没读、平板有没有入口。只改一处时另外两处表现完全不同。
- **横移模式不改平板轮盘**：用户原话只要求滚转模式替换轮盘的左右轴；
  若以后要改，必须同时改 `rotatePadChannels` 与标签，否则平板与实体杆又对不上。
- **优先级不会自己让路**：`GrabPartPriority` 让 `INSTANT` 无条件压过 `SELF_LOCKING`。
  凡是调即时壳的上下界，先算"到最近甲板 / 壳座面的净距是否 > 6.5 cm"，不要凭观感抬一点。
- **望远镜三处显隐没有副作用可观察**：整机、像面、支架屏各自独立。改任何一处显隐，
  都要在 `describe()` 里给一个可回读的"关 / 开"，否则"看起来关了"与"真的关了"分不出来。
- **记录值不要留 `null` 表示"已关"**：`TelescopePanelRig` 的 `starsVisible` 等四个字段
  用 `null` 表示"从没写过"，与"已经关掉"必须是两个状态，否则读数会退化成 `?`。
- 上一轮的硬约束仍然有效：坐标换算只能做一次；不许用固定 `25.6 cm` 常量。

## 5. 不要做

- ❌ 为了让滚转模式"看起来在滚"去改 `FlightDynamics` 的翻滚速率或 2/3 上限（那是既有标定）
- ❌ 把平板轮盘的横移语义顺手一起改掉（未拍板）
- ❌ 把即时壳下沿改成"贴着杆件底部"（会把甲板重新抢走，BUG-0338 复现）
- ❌ 用"读数关了"当人眼画面对证（望远镜残影必须截图 / 人眼 A/B）
- ❌ 只改 `TelescopePanelRig.setVisible` 而漏掉 `setTelescopeDeployed` 的转发
  （整机隐藏不会自动带走独立子树的屏）
