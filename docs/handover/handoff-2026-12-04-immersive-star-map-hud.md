# 交接：沉浸式立方体星图 + 星图 HUD 透明 / 倾角 / 指向（2026-12-04）

> 接续本会话：2026-12-03 21:43 → 2026-12-04 05:0x。
> 权威位置：需求 11 条与逐条展开 →
> [`changes/2026-12-03-immersive-star-map.md`](../changes/2026-12-03-immersive-star-map.md)；
> 现行设计 →
> [`design/immersive-star-map.md`](../design/immersive-star-map.md)；
> HUD 三条 →
> [`changes/2026-12-04-immersive-hud-transparent-and-pointer.md`](../changes/2026-12-04-immersive-hud-transparent-and-pointer.md)。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

### 1.1 新模块：沉浸式立方体星图

- 纯领域 `app/src/main/java/com/spacetraveler/starmap/immersive/`：
  `ImmersiveChartParams`（三参数与派生半径）、`ImmersiveGeometry`（立方体 / 六面 /
  边界圈 / HUD 位姿）、`ImmersiveChartSession`（SHELL / SELECTED / EXPANDED 状态机 +
  姿态栈）、`ImmersiveGesture`（单手平移 / 双手倍率 / 挤压进程 / 死区 / 每帧上限）、
  `ImmersiveFog`、`ImmersiveWaypoint`、`ImmersiveRoute`、`ImmersiveChartScene`（一帧画什么）、
  `ImmersiveMeshGeometry`（立方体棱 / 边界圈 / 公告板片 / 虚线 / 光点球）、
  `ImmersiveChartCommand`（调试指令解析）、`ImmersiveHudLayout`、`ImmersiveHudPointer`。
- 适配层 `starmap/immersive/adapter/`：`ImmersiveChartMesh`（纯网格 → `MeshModel`）、
  `ImmersiveStarMapRig`（壳 / 光点 / 雾 / 圈 / 菜单 / HUD / 光标 / 悬停 / 航线图元）、
  `ImmersiveStarMapHost`（状态与命令入口）、`ImmersiveChartTextures`（HUD 贴图光栅化）、
  `ImmersiveStructureSource` / `ImmersiveAnchor`。
- 组合根 `tablet/PortholeEditorHost.kt`：`DEBUG_IMMERSIVE_STAR_MAP` 选新旧星图；
  旧桌面沙盘保留兜底。沉浸星图不登记旧星图面板（会多一块悬空屏）。
- 平板设置：`settings/ImmersiveChartSettings.kt` + `SettingsAppScreen`（模式 + 立方体边长 /
  边界半径 / 挤压进程，三者约束在 `ImmersiveChartParams.sanitize`）。
- 调试通道（`DEBUG_COMMAND_PORT = 8766`）：`chart status|list|select|expand|collapse|cancel|
  align|reset|pan|scale|squeeze|release|hud|ray|click|wp|route|params|place|probe`。

### 1.2 星图 HUD（对应负责人 2026-12-04 00:27 三条）

- **背景透明**：贴图只画边框 / 标签页 / 按钮 / 文字；材质 `BlendingMode.MASKED` +
  `setOpacityThreshold(0.35f)`（替代会在 PICO 运行时把 alpha=0 画成黑板的 `TRANSPARENT`）；
  按钮 / 置灰 / 文字阴影全部改成不透明色（半透明会被 alpha test 丢掉）。
- **水平放置 + 朝立方体外侧倾 30°**：倾角方向按玩家眼高相对面中线取 `tiltSign`；
  中心沿面法线推出 `5 cm + 半高 × sin30°`，最近边仍离面 5 cm。
- **手柄指向**：射线与面板平面求交 → `ImmersiveHudHit`（落点 / UV / 标签页或按钮）；
  独立光标片（1.2 cm 琥珀）与悬停高光片（1.08 倍外扩），每帧只写变换。

### 1.3 缺陷

- [BUG-0259](../bugs/BUG-0259-immersive-chart-expand-texture-closed-crash.md) 展开闪退
  （关闭过的 `TextureResource` 又被绑定）：统一 `TextureBinding` + 退役旧图 + 精灵自愈。
- [BUG-0260](../bugs/BUG-0260-immersive-squeeze-command-rejected.md) 挤压调试指令缺失 → 补齐。
- [BUG-0261](../bugs/BUG-0261-immersive-hud-edge-on.md) HUD 被看成 78 px 的缝 → 倾角跟随眼位。
- [BUG-0262](../bugs/BUG-0262-immersive-hud-opaque-background.md) 背景不透明 →
  `MASKED`；**交接前复核：实现层成立，画面层未证实，状态退回观察中（复现 #2）**。
- [BUG-0263](../bugs/BUG-0263-hud-align-reset-reply-mislabels-noop.md) 诊断回执把
  "无需改动"写成"被拒绝（相位 SHELL）"→ 已记录，回执用词未改。

### 1.4 同一会话后半段（负责人 2026-12-04 05:30 第二批反馈）

- **HUD-2 混合显示**：新增 `hud/adapter/HudCelestialModelRig`，在面板前方画不透明实体模型
  （星系螺旋盘 / 黄道轨道行星系 / 天体球 / 星团 = 同光谱小团雾 + 光点）；最坏 16 352 三角形。
- **HUD-4**：驻留 1 s → **0.6 s**；行缝点击回落到 0.5 s 内最近悬停项；平板收纳 / 放出
  加沿挂载面法线的 0.22 s 滑动。
- **放置虚影**：`SummonGhostRig` 从绿方块改成**按物品几何的线框网格**，
  星图虚影 528 三角形；确认后 `beginSettle / advanceSettle` 0.24 s 淡出转实体。
- **星图显示**：新文件 `ImmersiveFogVolume.kt`（雾形态 / 夹进球内 / 黄道薄雾）、
  `ImmersivePreview.kt`（圈内加载什么）、`ImmersiveSearch.kt`（搜索页模糊匹配）；
  实体层加 `contentRoot`（平移只动内容）、`selectionFog`、`layerSprites`。
- **HUD**：缩到 2/3（0.28 m × 0.1867 m）；倾角改成**固定"顶边靠外平面、底边靠玩家"**；
  第三页「搜索」+ 十字平移面板 + 自动回正缩放条；只在四个竖直面出现。
- **立方体**：`PlacementForm.EITHER`（地面或贴墙）；12 条棱改 8 个角标（各 3 段 5 cm）。
- 逐条展开与验证见
  [`changes/2026-12-04-hud-3d-models-and-immersive-starmap.md`](../changes/2026-12-04-hud-3d-models-and-immersive-starmap.md)。

## 2. 开发总结（已验证的结果）

| 项 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 | `:app:testDebugUnitTest` **5 249 例 / 0 失败 / 1 skipped**（2026-12-04 07:0x，含本轮新增 10 例） | JVM 已验证 |
| 沉浸星图子集 | `--tests "com.spacetraveler.starmap.immersive.*"` **0 失败**（含 `ImmersiveShellVisibilityTest` 7 例） | JVM 已验证 |
| 索引 | `python tools/index/build_index.py --check` **退出码 0**（2026-12-04 复跑；1 条历史 warn：`flight/TierTargetKind.kt` 无声明可抽，与本轮无关） | 工具已验证 |
| 微波背景球壳放大淡出 | `chart select id cmb` → `球壳透明=1.00`；`chart scale 1.05` → `0.50`；`chart scale 1.5` → `0.00` + `选中球实体=隐藏`；`chart expand` 轮询 `1.00→0.89→0.54→0.33` 后相位 `EXPANDED`；`chart cancel` 回 `SHELL` 后 `球壳实体=可见` | 模拟器已验证（指令回执） |
| 立方体 / 壳 / 展开 / 挤压 / 对齐 / 重置 | 全部走 `chart …` 指令并在模拟器上逐条拿到回执（`chart status` 给出实体与光点计数）；挤压到 10 cm 进程坍缩、6× 软上限回弹 | 模拟器已验证 |
| HUD 位姿与倾角 | `chart probe`：眼本地 `(0,-0.191,1.450)`、面板中心 `(0,0,1.120)`、法线 `(0,-0.5,0.87)`、入射角 ≈ 3° | 模拟器已验证（几何读数） |
| HUD 指向 / 悬停 / 点击 | `chart ray -15 13` → 命中"星图对齐"（u=0.25 v=0.09）；`chart ray 15 13` → "重置星图"；`chart probe` 光标 / 悬停可见；`chart click` 路由到同一按钮 | 模拟器已验证（指令回执） |
| HUD 贴图 alpha | `chart hud dump` → `hud.png`：alpha=0 占 **81.92%**，中央 20%×20% 全 0，alpha≥0.35 占 16.38% | 模拟器已验证（位图读数） |
| HUD-2 实体模型 | `hud show` / `hud expand` → 日志 `HUD-2 3D 模型重建：SYSTEM 实心=16352 三角形 宽=32.3cm 耗时=636ms` | 模拟器已验证（日志读数） |
| HUD-4 收纳 / 投放 / 落定 | `hud item star_map` → 收起；`hud place star_map` → 线框虚影 528 三角形；`hud place ray -20 -35` → 落点 `(-0.54,0.39,-0.71)m`；`hud place confirm` → `落定淡出（0.24 s）` → 落定结束、星图在新锚点重生 | 模拟器已验证 |
| 星图分层显示 | `chart select cmb` → `chart expand`（可见宇宙，160 星系团、`d=0.90`）→ `chart select 0` → `chart expand`（星系团，36 星系、`d=0.75`、36 片贴片 38 ms）；选中雾 / 光圈 / 内容平移都有回执 | 模拟器已验证 |
| `chart pan 0.12 0 -0.06` | `平移=(0.12, 0.00, -0.06)`；立方体棱与 HUD 不动（内容根分离） | 模拟器已验证 |
| 截图 `artifacts/chart-cmb-selected.png` / `chart-pan.png` / `hud-1.png` | 光圈 / 雾 / HUD 位姿可构图读数；**不作透明判据** | 模拟器已验证（构图） |
| HUD 背景"画面上是否真的透出" | **未证实**：`hud on/off` 同机位 A/B 出现整条全宽横带（77% 像素改变），且 `adb screencap` 连拍交替两个机位（p1==p4 / p2==p3，相邻帧 mean 70） | `未验证` |
| 真实手柄握持 / 双手 / 扳机 | 未接线（只有调试指令；`ImmersiveGesture` 与 `clickHud()` 已就位） | `未验证` |
| 真机（任何画面 / 手感） | 无设备 | `未验证` |

## 3. 未完成工作

1. **真实手柄接线（最高优先）**
   - 握持位姿 → `ImmersiveGesture`（单手平移 / 双手倍率 / 挤压进程）；路由到
     `ImmersiveChartSession.beginGrip / dragBy / pinchBy / squeezeBy / endGrip`。
   - 扳机 → `ImmersiveStarMapHost.clickHud()`（与 `chart click` 同一条路径，不要另写一份）。
   - 前置：组合根已有 `ControllerRaySource` 与 `StarMapHand` 翻译层，可直接复用。
2. **HUD 透明画面判据**（BUG-0262 §5.1）：新增"只切面板、不动光标 / 悬停"的调试口；
   面板后面放纯色底；真机同头姿连拍。**在没有这组判据前，不要对外写"透明已验证"**。
3. **真机验证**：HUD 字形锯齿（`MASKED` 无半透明过渡）、眼高与倾角、握持手感、
   六面裁剪在真实房间里的观感。
4. **星表适配深度**：`ImmersiveStructureSource` 只覆盖星系群 / 行星系 / 天体三层；
   星系 / 星系团由程序化配方回退。
5. **六面裁剪 GPU 化**：当前逐图元 `clipToCube`（纯函数），未做片元级裁剪。
6. **BUG-0263 回执用词**：区分"无需改动"与"被拒绝"，避免下一次又按错误相位排查。

## 4. 注意事项

- **截图不能当 HUD 透明判据**：`adb screencap` 连拍会交替两个机位（KB C93），
  且截图相机 ≠ 应用眼位（KB C51/C20）。几何判据用 `chart probe`，贴图判据用
  `chart hud dump`，两者都不依赖截图透视。
- **`MASKED` 不支持半透明**：HUD 贴图里任何 `argb(<255, …)` 都会在 alpha test 下消失；
  改贴图要先 `rg "argb\\("`。若将来要软边 / 渐隐，只能走 `ShaderGraphMaterial`
  （Editor + `spatialbundle` 回合）。
- **倾角方向固定为"顶边靠外平面、底边靠玩家"**（2026-12-04 后半段按负责人要求改回）：
  法线 = 面外 × cos30° + 面向上 × sin30°。BUG-0261 的"看成一条缝"靠中心高度跟眼位解决，
  不再把倾角符号跟眼位绑定。`ImmersiveGeometryTest` 的断言已同步。
- **HUD 中心偏移用 `sin` 不是 `cos`**：`H/2 × sinθ` 是倾斜后沿法线的投影；
  用 `cos` 会让内侧半张插进立方体。
- **点击只有一条路径**：`chart click` 与未来真实扳机都必须走 `clickHud()`；
  不要在组合根再实现一份命中逻辑。
- **星图不旋转**：没有任何"星图朝向"状态；转视觉 = 转玩家。航点 / 天体经纬度贴表面
  同理，别引入星图自身姿态。
- **调试摆位不是实现**：`chart place` 只用于取证；不要让航线 / 自动驾驶复用它。

## 5. 本机环境事实

本会话没有改变构建 / 模拟器 / 端口事实；`DEBUG_COMMAND_PORT = 8766`、
`adb forward tcp:8766 tcp:8766`、`tools/debug/send-command.ps1` 均沿用旧结论，
`README.md` 第 6 节无需更新。
