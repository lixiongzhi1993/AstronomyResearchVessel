# 修改报告：天体表面 HUD 内容装配 + 出舱交接单补上下文

- 日期：2026-12-03
- 触发：用户需求第 7 条最后一段「玩家在天体世界时（飞船外面），此hud的物体清单切换为平板电脑/传送门/行星飞行器」；
  自查发现地表 Stage **根本没有 HUD 承载**，内容侧也无处可接，于是先把内容契约与真值通道建起来
- 影响面：设计 · 代码（`hud`、`egress`、`surface/adapter`、`content`、`debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新能力 | 地表 Stage 没有 HUD，hud-1..4 的读数无处可求 | 新增纯函数 `hudSurfacePagesOf(HudSurfaceContext)`：四屏内容按地表口径装配（已登陆天体页 / 步行速度 / 天体表面清单） | 用户需求第 4–7 条在地表侧的对应 |
| 2 | 契约扩展 | `SurfaceHandover` 只有天体名与尺度，地表分不出行星 / 卫星 | 新增 `hierarchyChainText`（出舱那一刻 hud-1 的四级链）、`bodyKind`、`planetKind` | 地表没有飞行会话，链与类型只能随交接单过去 |
| 3 | 新调试口 | 无 | `hud surface`：地表 Stage 打一行"四屏会显示什么"（只读，不建实体） | 模拟器截图看不到 HUD（KB C58） |
| 4 | 读数 | `surface vehicle` 只能读文本 | `SurfaceWorldRig.isVehicleDeployed()`；`cockpit status` 之外多一条布尔真值 | 文本判断会漂（"没召出"与"召出又收起"文案不同） |
| 5 | 范围 | — | 面板实体 / 开合 / 注视展开 / 手柄指向**未做**；平板与传送门在地表仍只记状态 | 见 §5 |

## 2. 每条变更的展开

### 2.1 地表四屏内容（`hud/HudSurfacePages.kt`）

- **原来的设计**：`hudDeckPagesOf` 在舱内宿主里现场读 `FlightSession` / `WarpTargeting` / 航线草稿；
  地表 Stage 一个都没有，于是四屏在地表**不存在**。
- **新的设计**：输入是一份 `HudSurfaceContext`（天体名 / 类型 / 层级链 / 经纬度 / 载具 / 速度 / 已放出物品），
  输出与舱内同一批页面类型：
  - hud-1：位置链条 + 经纬度；目标四级 `-`、无航线、无航点信息（地表还没有锁定目标这条链路）；
  - hud-2：**已登陆天体页**（`HudCelestialMode.BODY`）+ 名称 + 类型标签 + 球面示意；
  - hud-3：载具名（没有载具写"步行"）+ 速度（**m/s**，一位小数）+ 距目标 `-`；
  - hud-4：`HudSceneContext.BODY_SURFACE` 清单（平板电脑 / 传送门 / 行星飞行器）。
- **为什么改**：用户要求地表清单切换；没有内容层，接面板实体时就会把"页面怎么写"塞进适配层。
- **没覆盖的**：目标 / 航线在地表不存在；速度只有步速（飞行器还不能驾驶）。

### 2.2 层级链第 4 级以脚下天体为准

- **坑**：交接单带的链是**出舱前船位**的链。船停在行星系层级时那一串是 `-/Milky Way/Sol/Sol`，
  照抄会显示"站在 Sol 上"。
- **做法**：`hudSurfaceChainText` 第 4 级恒用 `bodyName`；前三级取交接单，缺级写 `-`，不拿上一级顶替。
- **依据**：站在哪颗天体上是确定的；上级链要重建"从哪个星系跳过来"只能靠交接单。

### 2.3 交接单新增三个字段

| 字段 | 为什么必须随交接单过去 |
| --- | --- |
| `hierarchyChainText` | 出舱后链不再变化；地表没有星表定位能力（也没有 `warpTargeting`） |
| `bodyKind` | `BodyScale` 只有半径 / 重力 / 种子，行星与卫星长得一样；不记这一级，地表只能把卫星写成"岩石行星" |
| `planetKind` | 气巨 / 冰巨要画条带；星表里两者都登记成 `PLANET`，只看 kind 分不出 |

两处生产点（岩质 T3、气巨海面）都补上了；`describe()` 追加 `层级=` / `类型=`，出舱回执里能直接读到。

### 2.4 `hud surface` 只读回执

- **做法**：`DebugCommand.HudSurfacePreview`（`hud surface`）→ 地表 Stage 的 `hudSurfacePreviewLine()`：
  取交接单 + 落点方向经 `SurfaceGeo` 换算的经纬度 + `lastLocomotion.avatarSpeedMps` + 飞行器状态，
  调 `hudSurfacePagesOf` 后把四页 `readout()` 拼成一行。
- **为什么**:四块面板实体没接之前，这是"地表页面写对了没有"的唯一判据；且它不写任何状态，
  可以随便连发。
- **没覆盖的**：舱内 Stage 收到 `hud surface` 仍回"不属于飞行类"（它没有地表上下文）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/navigation-hud.md` | 新增 §5.7 地表 Stage 口径表 + 四条规则；§9 追加两条未决（面板实体、经纬度取的是出舱落点） |
| `docs/requirements/notes-2026-12-03.md` | 追加第十二轮 |
| `docs/changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（全量） | BUILD SUCCESSFUL，0 失败（新增 `HudSurfacePagesTest` 16 例；`SurfaceHandoverTest` 仍通过） | JVM 已验证 |
| `land 5 2` → `landing start` → `egress`（模拟器） | `LANDING 阶段=DOCKED 离地=5.000m 天体=地球` → `egress：已受理`，地表 Stage 起来 | 模拟器已验证 |
| `hud surface`（地表 Stage） | `hud-1 … 位置=-/Milky Way/Sol/地球 @ 纬度 +23.0° 经度 10.0° 目标[无目标]=-/-/-/- @ - 航线=—`；`hud-2 档位=天体 名称=地球 岩石行星`；`hud-3 载具=步行 速度=0.0 m/s 距目标=-`；`hud-4 语境=天体表面 平板电脑=已收起 传送门=已收起 行星飞行器=已收起` | 模拟器已验证 |
| `avatar stick 0.8 0` 后立刻 `hud surface` | `载具=步行 速度=1.4 m/s`（步速进读数） | 模拟器已验证 |
| `surface vehicle on` 后 `hud surface` | `行星飞行器=已放出` | 模拟器已验证 |
| 气巨 / 卫星 / 极区经度 | 只由 JVM 用例覆盖（`气巨按细分类型画条带` / `卫星不按行星类型写`），模拟器未另摆位 | 未验证 |

## 5. 未决问题

- **面板实体**：四块面板 / 开合动画 / 注视展开 / 手柄指向在地表都没有；本报告只交付内容层与读数。
  接的时候需要在地表宿主另起一份眼位（`HmdPoseSource` 已有）与指针。
- **经纬度是出舱落点**：`SurfaceGeo(anchorDirection)` 不随走动变化。0.1° 精度下要走 10 km 以上才可见；
  真要做必须接 `totalWorldShiftM`，符号约定要另做一次实测（**不许猜**）。
- **平板与传送门**：地表清单里两件仍是"已收起"且点不动（没有地表平板实体；传送门已有地表门，但没接 hud-4 的开关）。
- **载具**：行星飞行器只能召唤 / 收起，`hud-3` 的载具名恒"步行"。
