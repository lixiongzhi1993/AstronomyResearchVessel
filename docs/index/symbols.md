# 符号索引（自动生成）

> **本文件由 `tools/index/build_index.py` 生成，不要手改。**
> 改完代码跑一次 `python tools/index/build_index.py`；
> 校验用 `python tools/index/build_index.py --check`。

一行一条声明：`L行号` + 种类 + 名字 + 关键词探针 + KDoc 第一句。
检索建议：先搜探针（中英文都行），再看行号跳转。

## 统计

- 文件：413
- 声明：4307（类/对象 634 · 函数 2193 · 顶层常量 1480）
- 模块：20

## `app`（1 文件 · 3 声明）

### `Main.kt`

`app/src/main/java/com/spacetraveler/Main.kt`

> 应用所有空间容器的声明入口。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | fun | `mainApp` | main · app | 应用所有空间容器的声明入口。 |
| 47 | val | `UNIVERSE_STAGE_ID` | universe · stage · app |  |
| 62 | val | `EXTRA_OPEN_STAGE` | extra · open · stage · 调试入口 · 启动 · app | 调试入口**：启动 Activity 时带 `--ez com.spacetraveler.extra.OPEN_ST… |

## `content`（2 文件 · 38 声明）

### `HomePage.kt`

`app/src/main/java/com/spacetraveler/content/HomePage.kt`

> 默认窗口（房间里的 2D 界面）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 50 | fun | `HomePage` | home · page · 默认窗口 · 房间里 · 界面 · content | 默认窗口（房间里的 2D 界面）。 |
| 178 | fun | `isDebuggable` | debuggable · 可调试包 · 调试包 · content | 当前进程是否是**可调试包**。 |
| 187 | fun | `activityOf` | activity · 里找出宿主 · content | 从 Compose 的 `Context` 里找出宿主 Activity，用来读启动 Intent。 |
| 197 | val | `TAG_HOME` | tag · home · 日志标签 · 余模块共 · content | 日志标签：与其余模块共用，方便一次筛出整条链路。 |
| 222 | fun | `openUniverseStage` | open · universe · stage · 平台返回的结果 · 打开宇宙 · 说清楚 · content | 打开宇宙 Stage，并把**平台返回的结果**说清楚。 |

### `UniverseStage.kt`

`app/src/main/java/com/spacetraveler/content/UniverseStage.kt`

> Stage 的舱内场景。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 121 | fun | `UniverseStage` | universe · stage · 舱内场景 · content | Stage 的舱内场景。 |
| 248 | fun | `applySkyQuality` | apply · sky · quality · content |  |
| 410 | val | `SLOW_FRAME_THRESHOLD_MS` | slow · frame · threshold · 慢帧判定阈值 · 毫秒 · content | 慢帧判定阈值（毫秒）。 |
| 413 | val | `SLOW_FRAME_LOG_INTERVAL_NANOS` | slow · frame · log · interval · nanos · 纳秒 · content | 慢帧日志的最小间隔（纳秒）。 |
| 416 | val | `SLOW_FRAME_SECTION_COUNT` | slow · frame · section · count · 够看出主干 · content | 慢帧日志里最多列出几段切片耗时（够看出主干，又不至于一行几百字）。 |
| 431 | fun | `logSlowFrameIfNeeded` | log · slow · frame · needed · 慢帧探针 · 帧间隔 · 超过 · 打一 · content | 慢帧探针：只在"帧间隔"或"我们自己这一帧的逻辑耗时"超过 [SLOW_FRAME_THRESHOLD_MS] 时打一… |
| 461 | class | `StageSceneHolder` | stage · scene · holder · content | 场景里需要按需增删 + 改材质的那颗星空穹顶。 |
| 477 | fun | `StageSceneHolder.attach` | attach · StageSceneHolder · content |  |
| 487 | fun | `StageSceneHolder.release` | release · 丢掉贴图引 · StageSceneHolder · content | 舞台拆掉时摘掉穹顶与星点实体，并丢掉贴图引用。 |
| 508 | fun | `StageSceneHolder.updateStarTexture` | update · star · texture · 换星空贴图 · 热切换 · StageSceneHolder · content | 换星空贴图（4K ⇄ 8K 热切换）。 |
| 530 | fun | `StageSceneHolder.followEye` | follow · eye · 眼睛 · 穹顶 · 跟着 · StageSceneHolder · content | 让穹顶（与它的星点层）跟着**眼睛**走。 |
| 543 | fun | `StageSceneHolder.sync` | sync · StageSceneHolder · content |  |
| 572 | fun | `StageSceneHolder.createDome` | create · dome · StageSceneHolder · content |  |
| 621 | val | `FULLY_OPAQUE` | fully · opaque · 肉眼分不出差别 · content | 到这个透明度就不再混合 —— 肉眼分不出差别，但省掉满屏混合开销。 |
| 648 | class | `StageAssets` | stage · assets · 星表 · 深空星表 · 一张银河带贴图 · content | 首帧画面需要的全部资源：星表 + 深空星表 + 一张银河带贴图。 |
| 649 | val | `skyTexture` | sky · texture · content |  |
| 650 | val | `catalog` | catalog · content |  |
| 651 | val | `deepSky` | deep · sky · content |  |
| 653 | val | `quality` | quality · 实际 · content | 实际**生效的档位（降级时与玩家选择的档位不同）。 |
| 667 | class | `SkyTextureLoad` | sky · texture · load · content | 一次贴图加载的结果。 |
| 668 | val | `texture` | texture · content |  |
| 669 | val | `quality` | quality · content |  |
| 670 | val | `degraded` | degraded · content |  |
| 682 | fun | `skyQualityAttempts` | sky · quality · attempts · 请求的档位 → 2K 兜底 · 兜底 · content | 要尝试的档位顺序：**请求的档位 → 2K 兜底**。 |
| 697 | fun | `loadSkyTextureWithFallback` | load · sky · texture · with · fallback · 依次尝试加载 · 第一档成功即停 · content | 按 [skyQualityAttempts] 依次尝试加载，第一档成功即停。 |
| 730 | fun | `prepareStageAssets` | prepare · stage · assets · 准备首帧资源 · content | 准备首帧资源。 |
| 797 | fun | `createFallbackSkyTexture` | create · fallback · sky · texture · 逐档降分辨率 · 直到注册成功 · content | 程序化星空兜底贴图：**逐档降分辨率**，直到注册成功。 |
| 834 | val | `FALLBACK_SKY_TEXTURE_SIZES` | fallback · sky · texture · sizes · content | 兜底贴图的尺寸尝试顺序（宽 × 高）。 |
| 845 | fun | `closeSkyTexture` | close · sky · texture · content | 释放一张不再用的银河带贴图。 |
| 852 | fun | `createSkyTexture` | create · sky · texture · content |  |
| 871 | val | `DOME_STAR_POINT_RATIO` | dome · star · point · ratio · 相差 · 避免 · content | 穹顶星点球半径相对银河带球半径的比例 * （0.995 时相差 3 cm，避免 z-fighting）。 |
| 873 | val | `TAG` | tag · content |  |
| 876 | val | `POINTER_LOG_LIMIT` | pointer · log · limit · 指针事件日志上限 · content | 指针事件日志上限（前 N 条）。 |

## `debug`（9 文件 · 184 声明）

### `DebugCommand.kt`

`app/src/main/java/com/spacetraveler/debug/command/DebugCommand.kt`

> 一条可以在**运行时**下发的调试指令。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | interface | `DebugCommand` | debug · command · 运行时 · 一条 · 运行 | 一条可以在**运行时**下发的调试指令。 |
| 35 | class | `DebugCommand.PlaceNearPlanet` | place · near · planet · 某颗行星近旁 · 飞船摆到 · DebugCommand · debug | 把飞船摆到**某颗行星近旁**，船头对着它。 |
| 45 | class | `DebugCommand.PlaceNearCenterBody` | place · near · center · body · 中心天体正前方 · 飞船摆到 · 心天体正前方 · 到站视角 · DebugCommand · debug | 把飞船摆到**中心天体正前方** [distanceAu] 处（到站视角：星球在窗中央）。 |
| 48 | object | `DebugCommand.PlaceAtCenterBodySurface` | place · center · body · surface · 主星表面刷回高度 · 飞船摆到 · 正前方 · 复现 · 贴着脸看恒星 · 一帧 | 把飞船摆到**主星表面刷回高度**的正前方（复现"贴着脸看恒星"那一帧）。 |
| 58 | class | `DebugCommand.PlaceAtArrival` | place · arrival · 到站位置 · 飞船摆到 · 主星 · 距离按 · 主星半角 · 反解 · DebugCommand · debug | 把飞船摆到**到站位置**：主星在 +Z、距离按"主星半角 = [halfAngleDegrees]"反解。 |
| 66 | class | `DebugCommand.SetTier` | set · tier · 直接换档 · DebugCommand · debug | 直接换档。 |
| 74 | class | `DebugCommand.SetThrottleLever` | set · throttle · lever · 设置推力杆位置 · 本档速度目标 · DebugCommand · debug | 设置推力杆位置（`0..1`，本档速度目标）。 |
| 89 | class | `DebugCommand.Turn` | turn · 天球 · 姿态转一个角度 · 船体局部轴 · DebugCommand · debug | 相对当前**天球**姿态转一个角度（船体局部轴）。 |
| 102 | class | `DebugCommand.Face` | face · 绝对 · 船头 · DebugCommand · debug | 把船头**绝对**对准某个已在窗外的东西。 |
| 108 | object | `DebugCommand.Status` | status · 档位 · 速度 · 船位 · 干扰 · 逃逸锥 · 天体数 · 不改任何东西 · DebugCommand · debug | 打一行当前状态（档位 / 速度 / 船位 / 干扰 / 逃逸锥 / 天体数），不改任何东西。 |
| 116 | class | `DebugCommand.SetHomePanelVisible` | set · home · panel · visible · 默认窗口容器 · 收起 · 恢复 · 首页面板 · DebugCommand · debug | 收起 / 恢复**默认窗口容器**（房间里那张 2D 首页面板）。 |
| 125 | class | `DebugCommand.SetTabletVisible` | set · tablet · visible · Stage 里的模拟平板 · 收起 · 召唤 · DebugCommand · debug | 收起 / 召唤**Stage 里的模拟平板**。 |
| 128 | class | `DebugCommand.OpenTabletApp` | open · tablet · app · 回主屏 · DebugCommand · debug | 模拟点平板主屏上的应用图标（或回主屏）。 |
| 136 | class | `DebugCommand.ShowTabletPage` | show · tablet · page · DebugCommand · debug | 模拟在舷窗应用里切页。 |
| 139 | object | `DebugCommand.TabletBack` | tablet · back · 模拟按平板导航栏 · 返回 · 子页 · 概览 · 主屏 · DebugCommand · debug | 模拟按平板导航栏的「返回」（应用子页 → 概览 → 主屏）。 |
| 142 | object | `DebugCommand.TabletStop` | tablet · stop · 全停 · 点击同一条 · DebugCommand · debug | 模拟按驾驶台上的红色「全停」（与点击同一条 `FlightControl.press(STOP)`）。 |
| 150 | class | `DebugCommand.TabletAxis` | tablet · axis · 翻滚条 · 界面同一条 · DebugCommand · debug | 模拟推平板上的轮盘 / 翻滚条（与界面同一条 `FlightControl.setAxis`）。 |
| 153 | object | `DebugCommand.TabletStatus` | tablet · status · 打一行平板状态 · 层级 · 页面 · DebugCommand · debug | 打一行平板状态（层级 / 页面 / 背板是否可见）。 |
| 163 | class | `DebugCommand.SetHudVisible` | set · hud · visible · 虚拟信息面板 · 整块显示 · 隐藏 · DebugCommand · debug | 整块显示 / 隐藏**虚拟信息面板**（HUD）。 |
| 172 | class | `DebugCommand.SetHudExpanded` | set · hud · expanded · 展开 · 收起 · 图标 · DebugCommand · debug | 展开 / 收起（只剩中间那个 3° 图标）。 |
| 182 | class | `DebugCommand.SetHudAzimuth` | set · hud · azimuth · 直接设面板方位角 · 正前方 · 右手边 · DebugCommand · debug | 直接设面板方位角（度，Stage 绝对方位：0 = 正前方、+90 = 右手边）。 |
| 196 | class | `DebugCommand.SetHudElevation` | set · hud · elevation · 仰角 · 抬高面板 · DebugCommand · debug | 临时改面板**仰角**（度，正 = 抬高面板）。 |
| 199 | object | `DebugCommand.HudToggle` | hud · toggle · 翻转面板可见性 · 展开 · 整块隐藏 · 三态轮换 · DebugCommand · debug | 翻转面板可见性（展开 ⇄ 收起为图标 ⇄ 整块隐藏，三态轮换）。 |
| 210 | class | `DebugCommand.SetHudPointerSource` | set · hud · pointer · source · 自动 · 认注视 · 认手柄 · DebugCommand · debug | 选"谁在指"：自动 / 只认注视 / 只认手柄。 |
| 227 | class | `DebugCommand.SetHudRay` | set · hud · ray · 假的手柄射线 · 注入一条 · 方位 · 仰角 · 调试 · DebugCommand · debug | 注入一条**假的手柄射线**（`hud ray <方位°> <仰角°>` / `hud ray off`，**调试用*… |
| 244 | object | `DebugCommand.ReleaseHudGrab` | release · hud · grab · DebugCommand · debug | 松开正在被拖动的中央球（`hud release`）。 |
| 247 | object | `DebugCommand.HudStatus` | hud · status · 打一行 · 状态 · 展开态 · 方位 · 注视命 · 行星行 · 箭头数 · 近一次内容 | 打一行 HUD 状态（展开态 / 方位 / 注视命中 / 行星行 / 箭头数 / 最近一次内容）。 |
| 257 | class | `DebugCommand.SetNavTargetVisibleRange` | set · nav · target · visible · range · 半角 · 目标可见范围 · DebugCommand · debug | 设"目标可见范围"（`nav target visible <度>`，**半角**）。 |
| 267 | class | `DebugCommand.SetNavTargetPreview` | set · nav · target · preview · 关可见范围预览圆 · DebugCommand · debug | 开 / 关可见范围预览圆（`nav target preview on\|off`）。 |
| 277 | class | `DebugCommand.SetNavSphereRadius` | set · nav · sphere · radius · 设导航球半径 · DebugCommand · debug | 设导航球半径（`nav radius <米>`）。 |
| 290 | class | `DebugCommand.SetNavPortalMirror` | set · nav · portal · mirror · 窗外侧镜像 · 关导航球 · DebugCommand · debug | 开 / 关导航球的**窗外侧镜像**（`nav portal <on\|off>`）。 |
| 300 | class | `DebugCommand.SetNavAnchorVisible` | set · nav · anchor · visible · 显示 · 隐藏飞船标定物 · DebugCommand · debug | 显示 / 隐藏飞船标定物（`nav anchor show\|hide`）。 |
| 310 | class | `DebugCommand.PlaceNavAnchor` | place · nav · anchor · 向米 · DebugCommand · debug | 把标定物摆到玩家正前方（`nav anchor place [前向米]`）。 |
| 321 | class | `DebugCommand.SetNavAnchorPosition` | set · nav · anchor · position · 直接设标定物 · 坐标 · DebugCommand · debug | 直接设标定物的 Stage 坐标（`nav anchor pos <x> <y> <z>`）。 |
| 333 | class | `DebugCommand.SetNavAnchorRotation` | set · nav · anchor · rotation · 模型（标定物）在房间里 · 模型 · 标定物 · 房间里 · 姿态 · 方位 | 设**模型（标定物）在房间里**的姿态（`nav anchor rot <方位°> <俯仰°> <滚转°>`）。 |
| 346 | object | `DebugCommand.GrabNavAnchor` | grab · nav · anchor · 调试用 · 调试 · DebugCommand · debug | 强制开始拖动标定物（`nav anchor grab`，**调试用**）。 |
| 349 | object | `DebugCommand.ReleaseNavAnchor` | release · nav · anchor · DebugCommand · debug | 结束拖动并写回姿态（`nav anchor release`）；同时清掉调试握持覆盖。 |
| 367 | class | `DebugCommand.AimNavReticleAtPoint` | aim · nav · reticle · point · 世界点 · DebugCommand · debug | 把准星对准一个 Stage 世界点（`nav aim <x> <y> <z>`）。 |
| 376 | object | `DebugCommand.AimNavReticleAtWindow` | aim · nav · reticle · window · 面积最大 · DebugCommand · debug | 把准星对准**面积最大**舷窗的窗心（`nav aim window`）。 |
| 385 | object | `DebugCommand.FaceNavAnchorAtLargestWindow` | face · nav · anchor · largest · window · 面积最大 · DebugCommand · debug | 把锚点模型船头对齐**面积最大**舷窗的窗外法线（`nav face window`）。 |
| 388 | object | `DebugCommand.NavStatus` | nav · status · 打一行导航球状态 · 半径 · 模型可见性 · 标定位置 · 船体三轴 · 逃逸圈 · 抓握 · DebugCommand | 打一行导航球状态（半径 / 模型可见性 / 标定位置 / 船体三轴 / 逃逸圈 / 抓握）。 |
| 396 | object | `DebugCommand.PortholeSideStatus` | porthole · side · status · 打一行 · DebugCommand · debug | 打一行"舷窗从哪一侧看"（`porthole side`）。 |
| 412 | class | `DebugCommand.PortholeSideProbe` | porthole · side · probe · 窗心沿法线偏移 · 假设眼睛 · 某距离处 · DebugCommand · debug | 假设眼睛在**窗心沿法线偏移**某距离处，问每扇窗会判成哪一侧 * （`porthole side back [米]`… |
| 423 | class | `DebugCommand.PortholeSideProbeAt` | porthole · side · probe · DebugCommand · debug | 假设眼睛在某个绝对点，问每扇窗会判成哪一侧（`porthole side <x> <y> <z>`）。 |
| 435 | class | `DebugCommand.ForcePortholeSide` | force · porthole · side · 调试用 · 调试 · DebugCommand · debug | 强制所有舷窗按某一侧渲染（`porthole force <auto\|room\|back>`，**调试用**）。 |
| 444 | object | `DebugCommand.RenderTierStatus` | render · tier · status · 打一行 · 活跃度分级 · 读数 · DebugCommand · debug | 打一行「活跃度分级」读数（`render tier status`）。 |
| 456 | class | `DebugCommand.ForceWindowActivityTier` | force · window · activity · tier · 调试用 · 调试 · DebugCommand · debug | 强制所有窗按某一档渲染（`render tier force <a\|b\|c\|auto>`，**调试用**）。 |
| 470 | object | `DebugCommand.DropEyeTrustSample` | drop · eye · trust · sample · 下一帧 · 调试用 · 一帧 · 眼位按 · 不可信 · 调试 | 让**下一帧**的眼位按"不可信"上报（`render trust drop`，**调试用**），或取消该设置 * （… |
| 473 | object | `DebugCommand.ClearEyeTrustDrop` | clear · eye · trust · drop · 取消 · DebugCommand · debug | 取消 [DropEyeTrustSample] 留下的单帧标记（`render trust ok`）。 |
| 481 | object | `DebugCommand.RenderGazeStatus` | render · gaze · status · DebugCommand · debug | 打一行注视分区读数（`render gaze`）。 |
| 491 | class | `DebugCommand.SetGazePartition` | set · gaze · partition · 调试用 · 打开 · 关闭注视分区 · 调试 · DebugCommand · debug | 打开 / 关闭注视分区（`render gaze on\|off`，**调试用**）。 |
| 501 | class | `DebugCommand.SetGazeHalfAngle` | set · gaze · half · angle · 调试用 · 改注视区半角 · 半角 · 调试 · DebugCommand · debug | 改注视区半角（`render gaze <半角>`，**调试用**）。 |
| 504 | object | `DebugCommand.LightStatus` | light · status · 方向 · 强度 · 颜色 · 跟随恒星 · DebugCommand · debug | 打一行舱内平行光读数（方向 / 强度 / 颜色 / 是否跟随恒星）。 |
| 520 | class | `DebugCommand.SetSystemLightIntensity` | set · system · light · intensity · DebugCommand · debug | 直接设舱内平行光的强度（`light intensity <0..200000>` / `light intensit… |
| 533 | class | `DebugCommand.SetSystemLightDirection` | set · system · light · direction · 方位 · 仰角 · 恢复跟随恒星 · DebugCommand · debug | 把平行光的方向固定到某个天球方向（`light dir <方位°> <仰角°>`），或恢复跟随恒星。 |
| 546 | object | `DebugCommand.ResourceStatus` | resource · status · 本进程资源读数 · 打一份 · DebugCommand · debug | 打一份**本进程资源读数**（`res`）。 |
| 549 | object | `DebugCommand.ResetResourcePeaks` | reset · resource · peaks · DebugCommand · debug | 清空资源监视器的峰值与帧统计（`res reset`），从零开始统计一段新的负载。 |
| 558 | class | `TabletAppTarget` | tablet · app · target · 平板 · debug | 平板上能被"点"到的应用入口。 |
| 585 | class | `FaceTarget` | face · target · debug | [DebugCommand.Face] 可以对准的目标。 |
| 605 | fun | `describe` | describe · debug | 日志用的一行描述。 |

### `DebugCommandInbox.kt`

`app/src/main/java/com/spacetraveler/debug/command/DebugCommandInbox.kt`

> 一条已经投递、等着帧循环执行的指令（连同它要回传的结果）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | class | `DebugCommandRequest` | debug · command · request | 一条已经投递、等着帧循环执行的指令（连同它要回传的结果）。 |
| 27 | val | `command` | command · debug |  |
| 38 | fun | `DebugCommandRequest.complete` | complete · 帧循环执行完后调 · DebugCommandRequest · debug | 帧循环执行完后调用，写入结果并唤醒等待方。 |
| 50 | fun | `DebugCommandRequest.awaitResult` | await · result · 待帧循环执行完 · DebugCommandRequest · debug | 等待帧循环执行完。 |
| 70 | class | `DebugCommandInbox` | debug · command · inbox · 线程交界 · 调试指令 | 调试指令的**线程交界**：网络线程只往这里放，帧循环只从这里取。 |
| 84 | fun | `DebugCommandInbox.submit` | submit · 投递一条指令 · 任意线程可调 · DebugCommandInbox · debug | 投递一条指令（任意线程可调）。 |
| 95 | fun | `DebugCommandInbox.drain` | drain · 帧循环线程调 · DebugCommandInbox · debug | 取走当前排队的全部指令（只在帧循环线程调用）。 |

### `DebugCommandParser.kt`

`app/src/main/java/com/spacetraveler/debug/command/DebugCommandParser.kt`

> 局域网调试指令的**解析结果**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | interface | `DebugCommandParseResult` | debug · command · parse · result · 解析结果 · 局域网调试指令 | 局域网调试指令的**解析结果**。 |
| 21 | class | `DebugCommandParseResult.Accepted` | accepted · 解析成功 · DebugCommandParseResult · debug | 解析成功，指令已可入队。 |
| 28 | class | `DebugCommandParseResult.Rejected` | rejected · 解析失败 · DebugCommandParseResult · debug | 解析失败。 |
| 31 | object | `DebugCommandParseResult.Help` | help · DebugCommandParseResult · debug | 请求的是帮助（空指令也算）。 |
| 48 | object | `DebugCommandParser` | debug · command · parser · 文本指令 · 唯一解析处 | 文本指令 → [DebugCommand] 的唯一解析处。 |
| 119 | fun | `DebugCommandParser.parse` | parse · 解析一条指令文本 · DebugCommandParser · debug | 解析一条指令文本。 |
| 160 | fun | `DebugCommandParser.parseLight` | parse · light · DebugCommandParser · debug | `light` / `light status` / `light intensity <0..8\|auto>` / … |
| 233 | fun | `DebugCommandParser.parseResource` | parse · resource · DebugCommandParser · debug | `res` / `res status` / `res reset`：本进程资源读数的查询与清零。 |
| 262 | fun | `DebugCommandParser.parseRender` | parse · render · DebugCommandParser · debug | `render tier` / `render tier force <a\|b\|c\|auto>` / `render … |
| 305 | fun | `DebugCommandParser.parseRenderGaze` | parse · render · gaze · 半角 · DebugCommandParser · debug | `render gaze` / `render gaze on\|off` / `render gaze <半角>`：注… |
| 339 | fun | `DebugCommandParser.parseRenderTrust` | parse · render · trust · 调试用 · 注入一次 · 眼位不可信 · 调试 · DebugCommandParser · debug | `render trust drop\|ok`：注入一次"眼位不可信"（**调试用**）。 |
| 355 | fun | `DebugCommandParser.parsePlanet` | parse · planet · DebugCommandParser · debug |  |
| 383 | fun | `DebugCommandParser.parseStar` | parse · star · DebugCommandParser · debug |  |
| 394 | fun | `DebugCommandParser.parseArrival` | parse · arrival · DebugCommandParser · debug |  |
| 412 | fun | `DebugCommandParser.parseTier` | parse · tier · DebugCommandParser · debug |  |
| 429 | fun | `DebugCommandParser.parseLever` | parse · lever · DebugCommandParser · debug |  |
| 438 | fun | `DebugCommandParser.parseTurn` | parse · turn · DebugCommandParser · debug |  |
| 456 | fun | `DebugCommandParser.parseFace` | parse · face · DebugCommandParser · debug |  |
| 492 | fun | `DebugCommandParser.parsePanel` | parse · panel · 默认窗口 · 首页 · 收起 · 恢复 · DebugCommandParser · debug | `panel hide\|show`：默认窗口（2D 首页）的收起 / 恢复。 |
| 515 | fun | `DebugCommandParser.parseTablet` | parse · tablet · 平板 · DebugCommandParser · debug | `tablet ...`：平板（Stage 里那块面板）的可见性与控制模拟。 |
| 572 | fun | `DebugCommandParser.parseHud` | parse · hud · 虚拟信 · DebugCommandParser · debug | `hud [show\|hide\|expand\|collapse\|toggle\|azimuth\|status]`：虚拟信… |
| 652 | fun | `DebugCommandParser.parseNav` | parse · nav · 导航球 · 第三层虚拟数据 · DebugCommandParser · debug | `nav [status\|radius\|anchor ...]`：导航球（第三层虚拟数据）。 |
| 711 | fun | `DebugCommandParser.parseNavTarget` | parse · nav · target · 目标标记 · 指向箭头 · 光点 · 见范围预览圆 · 调试入口 · DebugCommandParser · debug | `nav target ...`：目标标记（指向箭头 / 光点 / 可见范围预览圆）的调试入口。 |
| 754 | fun | `DebugCommandParser.parseNavFace` | parse · nav · face · DebugCommandParser · debug | `nav face window`：锚点机头对齐面积最大舷窗的窗外法线。 |
| 777 | fun | `DebugCommandParser.parsePorthole` | parse · porthole · 打一行 · DebugCommandParser · debug | `porthole side`：打一行"每扇窗从哪一侧看、当前显示窗面还是背面玻璃"。 |
| 793 | fun | `DebugCommandParser.parsePortholeForce` | parse · porthole · force · 调试 · DebugCommandParser · debug | `porthole force <auto\|room\|back>`：强制窗面按某一侧渲染（调试用）。 |
| 815 | fun | `DebugCommandParser.parsePortholeSide` | parse · porthole · side · DebugCommandParser · debug | `porthole side` / `porthole side <back\|room> [米]` / `portho… |
| 860 | fun | `DebugCommandParser.parseNavAim` | parse · nav · aim · DebugCommandParser · debug | `nav aim window` / `nav aim <x> <y> <z>`：把准星对准世界点或窗心。 |
| 896 | fun | `DebugCommandParser.parseNavAnchor` | parse · nav · anchor · 飞船标定物 · 球心 · 调试操作 · DebugCommandParser · debug | `nav anchor ...`：飞船标定物（球心）的调试操作。 |
| 980 | fun | `DebugCommandParser.parseHudRay` | parse · hud · ray · 调试用 · 方位 · 仰角 · 调试 · DebugCommandParser · debug | `hud ray <方位°> <仰角°>` / `hud ray off`：注入一条假的手柄射线（**调试用**）。 |
| 1017 | fun | `DebugCommandParser.parseHudAngle` | parse · hud · angle · 解析 · 子指令 · DebugCommandParser · debug | 解析 `hud <子指令> <度>`（方位角与仰角共用）。 |
| 1034 | fun | `DebugCommandParser.parseTabletPage` | parse · tablet · page · DebugCommandParser · debug |  |
| 1055 | fun | `DebugCommandParser.parseTabletAxis` | parse · tablet · axis · DebugCommandParser · debug |  |
| 1086 | fun | `DebugCommandParser.rejectExtraArgs` | reject · extra · args · DebugCommandParser · debug | 不接受参数的动词：多给一个词就是拼错了，直接报错而不是默默忽略。 |

### `DebugCommandServer.kt`

`app/src/main/java/com/spacetraveler/debug/command/DebugCommandServer.kt`

> 局域网调试指令通道（HTTP，仅可调试包）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 44 | class | `DebugCommandServer` | debug · command · server · 仅可调试包 | 局域网调试指令通道（HTTP，仅可调试包）。 |
| 45 | val | `inbox` | inbox · debug |  |
| 46 | val | `port` | port · debug |  |
| 68 | fun | `DebugCommandServer.start` | start · 启动监听 · DebugCommandServer · debug | 启动监听。 |
| 95 | fun | `DebugCommandServer.close` | close · DebugCommandServer · debug | 关闭监听并结束线程。 |
| 102 | fun | `DebugCommandServer.acceptLoop` | accept · loop · DebugCommandServer · debug |  |
| 131 | fun | `DebugCommandServer.serve` | serve · 处理一条连接 · 读请求行 · 请求头 · 回一段纯文本 · DebugCommandServer · debug | 处理一条连接：读请求行 + 请求头，回一段纯文本。 |
| 161 | fun | `DebugCommandServer.handleCommand` | handle · command · DebugCommandServer · debug |  |
| 203 | fun | `DebugCommandServer.writeResponse` | write · response · DebugCommandServer · debug | 写一个最小的 HTTP/1.1 响应。 |
| 226 | fun | `DebugCommandServer.queryParameter` | query · parameter · 里取一个参数 · 解码 · DebugCommandServer · debug | 从 `a=1&c=planet%2080` 里取一个参数（URL 解码）。 |
| 267 | val | `DEBUG_COMMAND_PORT` | debug · command · port | 调试指令通道的监听端口。 |

### `ControllerProbe.kt`

`app/src/main/java/com/spacetraveler/debug/ControllerProbe.kt`

> 手柄追踪能力探针：模拟器到底有没有"手柄"这个东西。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | fun | `probeControllerTracking` | probe · controller · tracking · 模拟器到底有没有 · 手柄 · 个东西 · debug | 手柄追踪能力探针：模拟器到底有没有"手柄"这个东西。 |
| 41 | val | `TAG_CTRL` | tag · ctrl · debug |  |

### `DebugSwitches.kt`

`app/src/main/java/com/spacetraveler/debug/DebugSwitches.kt`

> 全部调试开关的唯一入口**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | object | `DebugSwitches` | debug · switches | 运行时调试开关。 |
| 62 | val | `DEBUG_OBSERVATION_PORTHOLES` | debug · observation · portholes · 天顶 / 地面 / 左墙 / 右墙 / 后墙 · 房间扫描完成 · 天顶 · 地面 · 左墙 · 右墙 | 房间扫描完成后，在**天顶 / 地面 / 左墙 / 右墙 / 后墙**各装一扇尺寸适中的观察舷窗。 |
| 70 | val | `DEBUG_MULTI_PORTHOLE_LAYOUT` | debug · multi · porthole · layout · 扇正多边形 · 圆形 · 椭圆 | 房间扫描完成后自动摆出多舷窗测试布置（6 扇正多边形 / 圆形 / 椭圆，分布在前墙与侧墙）。 |
| 78 | val | `DEBUG_FLOATING_GLASS_SAMPLE` | debug · floating · glass · sample · 多舷窗布置 · 摆一扇 · 悬浮 · 有玻璃 · 看不见星空 · 照窗 | 在多舷窗布置之外，再摆一扇"悬浮 = 只有玻璃、看不见星空"的对照窗。 |
| 90 | val | `DEBUG_AIM_GALAXY_CENTER` | debug · aim · galaxy · center | 建窗时把星空转到"银道面横穿窗内视野"。 |
| 100 | val | `DEBUG_FLIGHT_AUTOPILOT` | debug · flight · autopilot · 驾驶台自动演示 · 抬头 · 右翻 · 左转 · 左移 · 全停 | 驾驶台自动演示：按时间表依次执行右转 / 抬头 / 右翻 / 左转 / 前进 / 左移 / 全停。 |
| 112 | val | `DEBUG_TIER_DRILL` | debug · tier · drill · 推力杆 · 档位钻取 · 验收 · 跑一遍五档升降 | 档位钻取（M2 验收）：按时间表直接摆**推力杆**，跑一遍五档升降。 |
| 124 | val | `DEBUG_WARP_DRILL` | debug · warp · drill · 跃迁钻取 · 验收 | 跃迁钻取（M3 验收）：长押越界档跑完整条跃迁链路，最后一把拉到底。 |
| 132 | val | `DEBUG_PORTHOLE_EDIT_DEMO` | debug · porthole · edit · demo · 图形确定 | 房间扫描完成后自动叠两扇虚拟窗并"图形确定"。 |
| 140 | val | `DEBUG_TABLET_UI_TOUR` | debug · tablet · tour · 主屏 · 五个子页 · 逐级返回 | 房间扫描完成后自动把平板界面走一遍（主屏 → 应用 → 五个子页 → 逐级返回）。 |
| 150 | val | `DEBUG_TABLET_START_IN_FLIGHT` | debug · tablet · start · flight | 房间扫完后直接把平板停在驾驶台页面。 |
| 161 | val | `DEBUG_WARP_AIM_TARGET` | debug · warp · aim · target | 开局把船头直接对准最近的一个星系团目标。 |
| 191 | val | `DEBUG_START_IN_FRONT_OF_STAR` | debug · start · front · star · 一颗主序星的正前方 · 距离 | 开局把飞船直接摆在**一颗主序星的正前方**（船头对准该星，距离 * [DEBUG_STAR_VIEW_DISTANC… |
| 215 | val | `DEBUG_START_IN_FRONT_OF_COMPACT` | debug · start · front · compact · 一个致密中心天体（黑洞 / 中子星）的正前方 · 一个致密中心天体 · 黑洞 · 子星 · 正前方 | 开局把飞船摆在**一个致密中心天体（黑洞 / 中子星）的正前方**，并把该行星系的天体挂到窗外。 |
| 224 | val | `DEBUG_COMPACT_SYSTEM_ID_PREFIX` | debug · compact · system · prefix · 系统 | [DEBUG_START_IN_FRONT_OF_COMPACT] 的系统 id 前缀。 |
| 247 | val | `DEBUG_START_NEAR_PLANET` | debug · start · near · planet · 某个行星的近旁 · 超巡档 · 起步 · 阶段 · 验收入口 | 开局把飞船摆在**某个行星的近旁**，并以**超巡档**起步（阶段 V 的验收入口）。 |
| 264 | val | `DEBUG_PLANET_VIEW_HALF_ANGLE_DEG` | debug · planet · view · half · angle · deg · 起始半角 | [DEBUG_START_NEAR_PLANET] 的起始半角（度）。 |
| 272 | val | `DEBUG_PLANET_SYSTEM_ID_PREFIX` | debug · planet · system · prefix · 系统 | [DEBUG_START_NEAR_PLANET] 的系统 id 前缀。 |
| 293 | val | `DEBUG_START_NEAR_STAR` | debug · start · near · star · 主星表面刷回高度的正前方 · 超巡档起步 | 开局把飞船摆在**主星表面刷回高度的正前方**，以超巡档起步。 |
| 309 | val | `DEBUG_STAR_VIEW_DISTANCE_AU` | debug · star · view · distance · 观测距离 | [DEBUG_START_IN_FRONT_OF_STAR] 的观测距离（AU）。 |
| 317 | val | `DEBUG_STAR_SYSTEM_ID_PREFIX` | debug · star · system · prefix · 系统 | [DEBUG_START_IN_FRONT_OF_STAR] 的系统 id 前缀。 |
| 325 | val | `DEBUG_SENSE_PROBES` | debug · sense · probes · 平面 · 网格 · 手柄 · 材质四项 | 空间感知能力探针总开关（平面 / 网格 / 手柄 / Portal 材质四项）。 |
| 328 | val | `DEBUG_TABLET_ATTACHMENT_PROBE` | debug · tablet · attachment · probe · 验证 · 挂到自定义 · 实体 | 平板挂载能力探针（R2）：验证 `AttachmentPanel` 能否挂到自定义 mesh 的 Stage 实体上。 |
| 338 | val | `DEBUG_STAR_DUST_LOG` | debug · star · dust · log · 星尘层状态日志 · 打一行 · 活动度 · 拖尾长度 · 亮度 · 回收数 | 星尘层状态日志：每 2 s 打一行"活动度 / 拖尾长度 / 亮度 / 回收数 / 换网格次数"。 |
| 350 | val | `DEBUG_STAR_DUST_RED_PROBE` | debug · star · dust · red · probe · 临时排查用，产品构建必须为 false · 星尘材质红色探针 · 产品构建必须 | 星尘材质红色探针（**临时排查用，产品构建必须为 false**）。 |
| 359 | val | `DEBUG_FLIGHT_INPUT_LOG` | debug · flight · input · log · 控件输入日志 · 打一行 · 翻滚 · 推力杆位置 | 控件输入日志：每 0.5 s 打一行"两个轮盘的轴值 / 翻滚 / 推力杆位置 / 由它算出的前后输入"。 |
| 368 | val | `DEBUG_RESOURCE_POOL_PROBE` | debug · resource · pool · probe | 空间渲染资源池探针（R5）：测 `TextureResource.close()` / `MeshResource.c… |
| 371 | val | `DEBUG_PORTAL_SHAPE_PROBE` | debug · portal · shape · probe · 验证 | Portal 非凸多面能力探针（R1）：验证 Portal 能否挂在自定义轮廓的 mesh 上。 |
| 379 | val | `DEBUG_PORTAL_SHARE_WORLD_PROBE` | debug · portal · share · world · probe · 两块 Portal 共用同一个世界 · 探针 · 两块 · 决定后续 · 个世界合成 | ADR-0017 探针 A：**两块 Portal 共用同一个世界**（决定后续能否把 6 个世界合成 1 个）。 |
| 387 | val | `DEBUG_PORTAL_DISJOINT_MASK_PROBE` | debug · portal · disjoint · mask · probe · 多岛窗面 · 探针 | ADR-0017 探针 B：**多岛窗面**（一块窗面网格里两个互不相连的方块）。 |
| 404 | val | `DEBUG_SKY_BACKDROP_DEMO` | debug · sky · backdrop · demo · 背景切换 · 闪光遮挡 · 演示 · 开局 · 自动发起一次切换 | 背景切换（闪光遮挡）演示：开局 [SKY_SWAP_DEMO_DELAY_SECONDS] 秒后**自动发起一次切换*… |
| 423 | val | `DEBUG_VOID_SKY_DEMO` | debug · void · sky · demo · 最近的那个星系团 · 虚空档演示 · 开局 · 强制切到虚空档 · 纯黑底 · 团成员星系 | 虚空档演示：开局把**最近的那个星系团**当作"所在团"，强制切到虚空档（纯黑底 + * 团成员星系 + 深空层增亮）。 |
| 442 | val | `DEBUG_PROCEDURAL_SKY_DEMO` | debug · procedural · sky · demo · 第一个不是银河系的星系 · 程序化档演示 · 开局挑 · 强制切到程序化档 · 现场烘一张天图 | 程序化档演示：开局挑**第一个不是银河系的星系**，强制切到程序化档（现场烘一张天图）。 |
| 462 | val | `DEBUG_APPROACH_DEMO` | debug · approach · demo · 退到起点 · 抵达逼近 · 阶段 · 演示 · 走一遍 | 抵达逼近（阶段 E）演示：开局先让窗外那颗调试恒星**退到起点**，0.5 s 后再走一遍 * 真实的抵近动画，并每 … |
| 465 | val | `DEBUG_MESH_REBUILD_PROBE` | debug · mesh · rebuild · probe · 编辑期反复重建 | 编辑期反复重建 `MeshResource` 的开销与释放探针（R3）。 |
| 479 | val | `DEBUG_TERRAIN_BUDGET_PROBE` | debug · terrain · budget · probe · 资源预算 · 探针 · 地形网格 | S0 探针 A/B：地形网格的**资源预算**（`surface/probe/TerrainMeshBudgetPro… |
| 503 | val | `DEBUG_SKY_RADIUS_M` | debug · sky · radius · 背景壳半径 · 探针 · 窗外天球 · 产品 · 不放大 | S0 探针 C/D：把窗外天球的**背景壳半径**从产品的 10 m 放大到这个值（米），0 = 不放大。 |
| 522 | val | `DEBUG_PORTAL_BACKGROUND_PROBE` | debug · portal · background · probe · 判定通道 · 探针 · 清屏色改成纯洋红 | S0 探针 C 的**判定通道**：把窗内 Portal 的清屏色改成纯洋红（`SOLID_COLOR`）。 |
| 525 | val | `DEBUG_PORTHOLE_RENDER_PROBE` | debug · porthole · render · probe · 渲染层探针 · 边框带 · 窗面 · 轮廓线 · 控制点 · 原地换形状 | 渲染层探针（R4）：边框带 / 窗面 / 轮廓线 / 控制点，以及原地换形状。 |
| 535 | val | `DEBUG_HMD_TRACKING_LOG` | debug · hmd · tracking · log · 头姿调试日志 · 打一行 | 头姿调试日志：每 1 s 打一行 `HMD-TRACK: pos=... forward=...`。 |
| 557 | val | `DEBUG_TABLET_POINTER_LOG` | debug · tablet · pointer · log · 平板指针事件诊断 · 排查 · 触摸拖拽经常没反 | 平板指针事件诊断（排查"触摸拖拽经常没反应"）。 |

### `FrameBudgetMeter.kt`

`app/src/main/java/com/spacetraveler/debug/perf/FrameBudgetMeter.kt`

> 最近若干帧的**帧间隔 / 帧体耗时**统计（只记数，不画、不写 ECS）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 33 | object | `FrameBudgetMeter` | frame · budget · meter · 帧间隔 / 帧体耗时 · 帧间隔 · 帧体耗 · 统计 · 记数 · 不画 · 不写 | 最近若干帧的**帧间隔 / 帧体耗时**统计（只记数，不画、不写 ECS）。 |
| 57 | fun | `FrameBudgetMeter.record` | record · 记一帧 · FrameBudgetMeter · debug | 记一帧。 |
| 70 | fun | `FrameBudgetMeter.snapshot` | snapshot · 取一份汇总 · FrameBudgetMeter · debug | 取一份汇总。 |
| 97 | fun | `FrameBudgetMeter.reset` | reset · 清空样本 · 重新开始统计 · FrameBudgetMeter · debug | 清空样本（`res reset` 用：重新开始统计，不让上一段的大值污染结论）。 |
| 103 | fun | `FrameBudgetMeter.percentileOf` | percentile · 近秩法 · 足够回答 · 有没有超过阈值 · FrameBudgetMeter · debug | 升序数组的百分位（最近秩法，足够回答"有没有超过阈值"）。 |
| 123 | class | `FrameBudgetMeter.FrameStats` | frame · stats · 帧统计读数 · FrameBudgetMeter · debug | 帧统计读数。 |
| 133 | fun | `FrameStats.describe` | describe · 一行可读读数 · 日志 · 指令共 · 避免两处格式漂移 · FrameStats · debug | 一行可读读数（日志与 `res` 指令共用，避免两处格式漂移）。 |

### `ProcessResourceMonitor.kt`

`app/src/main/java/com/spacetraveler/debug/perf/ProcessResourceMonitor.kt`

> 本进程**的 CPU / 内存 / GPU 读数采样器（只在可调试包里由调试通道启动）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | object | `ProcessResourceMonitor` | process · resource · monitor · 本进程 · 读数采样器 · debug | 本进程**的 CPU / 内存 / GPU 读数采样器（只在可调试包里由调试通道启动）。 |
| 112 | fun | `ProcessResourceMonitor.start` | start · 幂等 · 启动采样 · ProcessResourceMonitor · debug | 启动采样（**幂等**）。 |
| 125 | fun | `ProcessResourceMonitor.stop` | stop · 幂等 · 停止采样 · ProcessResourceMonitor · debug | 停止采样（**幂等**；Stage 拆掉时由组合根调用）。 |
| 136 | fun | `ProcessResourceMonitor.describe` | describe · ProcessResourceMonitor · debug | 一行一份的读数（`res` 指令的响应正文）。 |
| 142 | fun | `ProcessResourceMonitor.resetPeaks` | reset · peaks · 重新开一段统计 · ProcessResourceMonitor · debug | 清空峰值与帧统计（`res reset`）：重新开一段统计，不让上一段的启动峰值污染结论。 |
| 150 | fun | `ProcessResourceMonitor.sampleLoop` | sample · loop · 采样主循环 · 读一次 · 一个窗口 · 读一次算增量 · ProcessResourceMonitor · debug | 采样主循环：读一次 → 等一个窗口 → 再读一次算增量。 |
| 239 | fun | `ProcessResourceMonitor.readProcessTicks` | read · process · ticks · 进程累计 · 节拍 · ProcessResourceMonitor · debug | 进程累计 CPU 节拍（`/proc/self/stat` 的 `utime + stime`）。 |
| 242 | fun | `ProcessResourceMonitor.readThreadTicks` | read · thread · ticks · 节拍 · 线程名取 · ProcessResourceMonitor · debug | 每个线程的累计 CPU 节拍；线程名取 `/proc/self/task/<tid>/comm`（内核会截到 15 字… |
| 260 | fun | `ProcessResourceMonitor.readTicks` | read · ticks · 一份 · 里取 · 单位 · 钟节拍 · ProcessResourceMonitor · debug | 从一份 `/proc/.../stat` 里取 `utime + stime`（单位：时钟节拍）。 |
| 269 | fun | `ProcessResourceMonitor.clockTicksPerSecond` | clock · ticks · per · second · 通常 · ProcessResourceMonitor · debug | 每秒时钟节拍数（`sysconf(_SC_CLK_TCK)`，Android 上通常 100）。 |
| 275 | fun | `ProcessResourceMonitor.topThreadCpu` | top · thread · cpu · 含采样线程自己 · 不特意排除 · ProcessResourceMonitor · debug | 按窗口内的节拍增量排出最热的几条线程（含采样线程自己，不特意排除）。 |
| 298 | fun | `ProcessResourceMonitor.readMemory` | read · memory · 读内存 · 峰值 · ProcessResourceMonitor · debug | 读内存：PSS 明细来自 `Debug.getMemoryInfo`，RSS / 峰值 RSS / 线程数来自 `/p… |
| 318 | fun | `ProcessResourceMonitor.memoryStatMb` | memory · stat · 一个分类统计 · 换算成 · ProcessResourceMonitor · debug | `Debug.MemoryInfo` 的一个分类统计（kB）换算成 MB；没有该字段时返回 0。 |
| 324 | fun | `ProcessResourceMonitor.statusKilobytes` | status · kilobytes · 取一行 · 单位换算成 · ProcessResourceMonitor · debug | 从 `/proc/self/status` 取一行 kB 值（例如 `VmRSS:`），单位换算成 MB 由调用方做。 |
| 336 | fun | `ProcessResourceMonitor.readGpuUsage` | read · gpu · usage · 读厂商 · ProcessResourceMonitor · debug | 读厂商 GPU 占用节点；都读不到时返回 `null`（由 [ResourceSnapshot.describe] 写… |
| 359 | class | `ProcessResourceMonitor.ThreadTicks` | thread · ticks · 节拍 · ProcessResourceMonitor · debug | 单线程的累计 CPU 节拍。 |
| 365 | class | `ProcessResourceMonitor.ThreadCpuUse` | thread · cpu · use · 窗口内某条线程 · ProcessResourceMonitor · debug | 窗口内某条线程的 CPU 占用。 |
| 372 | class | `ProcessResourceMonitor.MemoryReading` | memory · reading · 单位均 · 线程数无单位 · ProcessResourceMonitor · debug | 一个采样窗口的内存读数（单位均为 MB；线程数无单位）。 |
| 383 | class | `ProcessResourceMonitor.GpuReading` | gpu · reading · ProcessResourceMonitor · debug | 厂商节点给出的 GPU 占用。 |
| 401 | class | `ProcessResourceMonitor.ResourceSnapshot` | resource · snapshot · 一份完整快照 · ProcessResourceMonitor · debug | 一份完整快照。 |
| 418 | fun | `ResourceSnapshot.describe` | describe · 多行可读读数 · 开头 · 脚本按前缀抓 · ResourceSnapshot · debug | 多行可读读数；每行都以 `RES:` 开头，便于 logcat / 脚本按前缀抓。 |

### `DebugCommandParserTest.kt`（测试）

`app/src/test/java/com/spacetraveler/debug/command/DebugCommandParserTest.kt`

> 调试指令解析的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `DebugCommandParserTest` | debug · command · parser · test | 调试指令解析的回归锁。 |

## `design`（2 文件 · 10 声明）

### `DesignTokens.kt`

`app/src/main/java/com/spacetraveler/design/DesignTokens.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | object | `TabletColors` | tablet · colors · design | 平板设计语言的颜色（token）。 |
| 122 | object | `TabletMetrics` | tablet · metrics · design | 平板界面的尺寸与字号。 |

### `DesignWidgets.kt`

`app/src/main/java/com/spacetraveler/design/DesignWidgets.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 58 | fun | `TabletNavBar` | tablet · nav · bar · 顶部导航栏 · 左返回 · 标题 · 右附加文字 · design | 顶部导航栏：左返回、中标题、右附加文字。 |
| 107 | fun | `TabletGroup` | tablet · group · 分组卡片 · design | 分组卡片：把若干设置行装进一个圆角块（iOS 的 inset grouped list）。 |
| 132 | fun | `TabletSettingsRow` | tablet · settings · row · 一行设置项 · 左标题 · 选箭头 · design | 一行设置项：左标题、右当前值、可选箭头。 |
| 176 | fun | `TabletHairline` | tablet · hairline · 左右留出 · 缩进 · design | 分组卡片里的分隔线：左右留出 14 dp 缩进（与行文字对齐）。 |
| 200 | fun | `TabletButton` | tablet · button · design | 平板上的按钮。 |
| 264 | class | `TabletButtonStyle` | tablet · button · style · 按钮形态 · design | 按钮形态，见 [TabletButton]。 |
| 282 | fun | `TabletStatusBadge` | tablet · status · badge · 小圆点 · 编辑 · design | 小圆点 + 文字的状态徽标（如「● 编辑中」）。 |
| 300 | fun | `TabletFooterNote` | tablet · footer · note · 页脚说明文字 · 永远贴着底部 · design | 页脚说明文字，页面最下方一行（不参与布局弹簧，永远贴着底部）。 |

## `flight`（24 文件 · 256 声明）

### `AccelerationModel.kt`

`app/src/main/java/com/spacetraveler/flight/AccelerationModel.kt`

> 加速度式操控模型：**杆位决定"速度上限 + 加速度大小"，不直接决定速度**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 64 | object | `AccelerationModel` | acceleration · model · 加速度式操控模型 · 杆位决定 · 速度上限 · 加速度大小 · 不直接决定速度 · flight | 加速度式操控模型：**杆位决定"速度上限 + 加速度大小"，不直接决定速度**。 |
| 135 | fun | `AccelerationModel.rampToward` | ramp · toward · 不越过目标 · 加速度上限 · 线性斜坡推向 · AccelerationModel · flight | 把 [current] 以"加速度上限 × 行程等效"的线性斜坡推向 [target]，**不越过目标**。 |

### `ArrivalRecord.kt`

`app/src/main/java/com/spacetraveler/flight/ArrivalRecord.kt`

> 一次抵达的完整记录：**到的是谁** + **落到哪** + **到站那一瞬间的飞行状态**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `ArrivalRecord` | arrival · record · 到的是谁 · 落到哪 · 到站那一瞬间的飞行状态 · flight | 一次抵达的完整记录：**到的是谁** + **落到哪** + **到站那一瞬间的飞行状态**。 |
| 31 | val | `target` | target · flight |  |
| 32 | val | `dockedState` | docked · state · flight |  |
| 33 | val | `landing` | landing · flight |  |
| 61 | class | `VoidExitRecord` | void · exit · record · 空中退出 · 一次 · 记录 · flight | 一次**空中退出**的记录：跃迁没到导航目标就退出了，飞船停在虚空。 |
| 62 | val | `target` | target · flight |  |
| 63 | val | `state` | state · flight |  |
| 64 | val | `location` | location · flight |  |

### `FlightControl.kt`

`app/src/main/java/com/spacetraveler/flight/FlightControl.kt`

> 飞船驾驶的**离散操作**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `FlightOperation` | flight · operation · 离散操作 · 飞船驾驶 | 飞船驾驶的**离散操作**。 |
| 64 | class | `FlightAxis` | flight · axis · 连续轴 | 连续轴。 |
| 118 | class | `FlightInput` | flight · input · 不可变快照 | 一帧的驾驶输入（不可变快照，`-1..1`）。 |
| 119 | val | `yaw` | yaw · flight |  |
| 120 | val | `pitch` | pitch · flight |  |
| 121 | val | `roll` | roll · flight |  |
| 122 | val | `strafeRight` | strafe · right · flight |  |
| 123 | val | `strafeUp` | strafe · flight |  |
| 124 | val | `longitudinal` | longitudinal · flight |  |
| 125 | val | `throttle` | throttle · flight |  |
| 126 | val | `targetForwardSpeedKmPerSecond` | target · forward · speed · per · second · flight |  |
| 127 | val | `forwardAccelerationFraction` | forward · acceleration · fraction · flight |  |
| 128 | val | `forwardSpeedRangeKmPerSecond` | forward · speed · range · per · second · flight |  |
| 129 | val | `brakeFraction` | brake · fraction · flight |  |
| 130 | val | `holdsForwardSpeed` | holds · forward · speed · flight |  |
| 147 | class | `FlightInputState` | flight · input · state · 唯一状态机 · 离散操作 | 把离散操作 / 模拟轴合并成 [FlightInput] 的**唯一状态机**。 |
| 176 | fun | `FlightInputState.press` | press · 按下一个离散操作 · FlightInputState · flight | 按下一个离散操作。 |
| 185 | fun | `FlightInputState.release` | release · 松开一个离散操作 · FlightInputState · flight | 松开一个离散操作。 |
| 203 | fun | `FlightInputState.releaseAll` | release · all · 把推力杆收回行程零点 · 清掉全部输入 · FlightInputState · flight | 清掉全部输入，并**把推力杆收回行程零点**。 |
| 215 | fun | `FlightInputState.stopThrottleLever` | stop · throttle · lever · 本档 · 速度 · 超巡 · FlightInputState · flight | 把推力杆收到行程零点（本档 0 速度 / 超巡 0.001c）。 |
| 224 | fun | `FlightInputState.setAxis` | set · axis · 设置一个模拟轴 · FlightInputState · flight | 设置一个模拟轴。 |
| 233 | fun | `FlightInputState.setThrottle` | set · throttle · 设置油门 · FlightInputState · flight | 设置油门（0..1）。 |
| 247 | fun | `FlightInputState.setThrottleLever` | set · throttle · lever · 设置推力滑块位置 · FlightInputState · flight | 设置推力滑块位置（0..1）。 |
| 252 | fun | `FlightInputState.throttleLever` | throttle · lever · FlightInputState · flight | 当前推力滑块位置（0..1）。 |
| 263 | fun | `FlightInputState.setTier` | set · tier · 换档 · FlightInputState · flight | 换档。 |
| 268 | fun | `FlightInputState.tier` | tier · FlightInputState · flight | 当前用于解释滑块位置的档位。 |
| 279 | fun | `FlightInputState.resetLeverPosition` | reset · lever · position · 推力杆行程零点 · 位置 · FlightInputState · flight | 该档位的"推力杆行程零点"位置。 |
| 282 | fun | `FlightInputState.throttle` | throttle · FlightInputState · flight | 当前油门（0..1）。 |
| 308 | fun | `FlightInputState.snapshot` | snapshot · FlightInputState · flight | 合并出当前帧输入。 |
| 385 | fun | `FlightInputState.signedBy` | signed · 正方向按 · 负方向按 · FlightInputState · flight | 一对相反离散操作的净输入：正方向按下 +1，负方向按下 −1，同时按下 0。 |
| 388 | fun | `FlightInputState.axisValue` | axis · value · FlightInputState · flight |  |
| 397 | interface | `FlightControl` | flight · control · 上层唯一允许碰的入口 · 驾驶操作接口 | 驾驶操作接口：**上层唯一允许碰的入口**。 |
| 400 | fun | `FlightControl.press` | press · 按下操作 · FlightControl · flight | 按下操作（幂等）。 |
| 403 | fun | `FlightControl.release` | release · 松开操作 · FlightControl · flight | 松开操作（幂等）。 |
| 410 | fun | `FlightControl.releaseAll` | release · all · 不含油门倍率 · FlightControl · flight | 清掉所有输入，并把推力杆收回行程零点（不含油门倍率）。 |
| 418 | fun | `FlightControl.setAxis` | set · axis · 设置模拟轴 · FlightControl · flight | 设置模拟轴。 |
| 421 | fun | `FlightControl.setThrottle` | set · throttle · 设置油门 · FlightControl · flight | 设置油门（0..1）。 |
| 431 | fun | `FlightControl.setThrottleLever` | set · throttle · lever · 设置推力滑块位置 · FlightControl · flight | 设置推力滑块位置（0..1）。 |
| 434 | fun | `FlightControl.throttleLever` | throttle · lever · FlightControl · flight | 当前推力滑块位置（0..1）。 |
| 437 | fun | `FlightControl.tier` | tier · FlightControl · flight | 当前档位。 |

### `FlightDynamics.kt`

`app/src/main/java/com/spacetraveler/flight/FlightDynamics.kt`

> 飞行动力学：**唯一的积分实现**，纯函数 `(状态, 输入, dt) → 新状态`。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | object | `FlightDynamics` | flight · dynamics · 唯一的积分实现 · 飞行动力学 · 纯函数 · 状态 · 输入 · 新状态 | 飞行动力学：**唯一的积分实现**，纯函数 `(状态, 输入, dt) → 新状态`。 |
| 83 | fun | `FlightDynamics.step` | step · 推进一帧 · FlightDynamics · flight | 推进一帧。 |
| 201 | fun | `FlightDynamics.rampRate` | ramp · rate · FlightDynamics · flight | 一个姿态轴一帧的推进：目标角速度由输入给出，加速度由输入行程给出。 |
| 217 | fun | `isStationary` | stationary · flight | 判断状态是否已经静止（速度与角速度都可忽略）。 |
| 224 | fun | `positionMagnitudeMeters` | position · magnitude · meters · flight | 世界坐标位移的快捷读取（米）。 |
| 227 | fun | `alignmentWith` | alignment · with · flight | 船头方向与某个世界方向的夹角余弦（`1` = 正对）。 |

### `FlightQuat.kt`

`app/src/main/java/com/spacetraveler/flight/FlightQuat.kt`

> 单位四元数（纯 Kotlin），表示**船体姿态**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `FlightQuat` | flight · quat · 船体姿态 · 单位四元数 · 表示 | 单位四元数（纯 Kotlin），表示**船体姿态**。 |
| 26 | val | `x` | flight |  |
| 27 | val | `y` | flight |  |
| 28 | val | `z` | flight |  |
| 29 | val | `w` | flight |  |
| 33 | fun | `FlightQuat.rotate` | rotate · 旋转一个方向向量 · FlightQuat · flight | 旋转一个方向向量（`this * v * this⁻¹`）。 |
| 50 | fun | `FlightQuat.normalized` | normalized · 单位化 · 扩散 · FlightQuat · flight | 单位化；长度过小时退化为 [IDENTITY]（姿态算坏时宁可回正，也不要让 NaN 扩散）。 |
| 56 | fun | `FlightQuat.length` | length · 模长 · FlightQuat · flight | 模长。 |
| 59 | fun | `FlightQuat.conjugate` | conjugate · 共轭 · FlightQuat · flight | 共轭。 |
| 69 | fun | `FlightQuat.rotationAxis` | rotation · axis · 单位向量 · 右手定 · FlightQuat · flight | 本四元数所表示旋转的轴（单位向量，右手定则）。 |
| 76 | fun | `FlightQuat.times` | times · 四元数乘法 · 表示 · 先转 · 世界 · FlightQuat · flight | 四元数乘法：`this * other` 表示"先转 other，再转 this"（两者都是局部 → 世界时）。 |
| 94 | fun | `fromAxisAngle` | from · axis · angle · 绕任意轴构造旋转 · 右手定 · flight | 绕任意轴构造旋转，右手定则。 |
| 112 | fun | `fromLocalEuler` | from · local · euler · 船体局部 · flight | 由**船体局部**欧拉角构造增量旋转：`R = Ry(yaw) * Rx(pitch) * Rz(roll)`。 |
| 129 | fun | `facing` | facing · 船头方向 · 构造姿态 · 滚转取 · 世界竖直向 · 不歪头 · flight | 由**船头方向**构造姿态，滚转取"世界竖直向上"为准（不歪头）。 |
| 156 | fun | `aligning` | aligning · 方向 A 转到方向 B · 方向 · 转到方向 · 小旋转 · 四元数 · flight | 由**方向 A 转到方向 B** 的最小旋转（四元数）。 |
| 187 | fun | `slerp` | slerp · 平滑转 · 球面线性插值 · 姿态 · flight | 球面线性插值：从 [from] 姿态**平滑转**到 [to] 姿态。 |
| 227 | fun | `quatFromBasis` | quat · from · basis · 由正交基 · 列向量 · 构造四元数 · flight | 由正交基（列向量）构造四元数。 |
| 263 | val | `NORMALIZE_EPSILON` | normalize · epsilon · 判零阈值 · 避免除零 · flight | 判零阈值：远小于任何有意义的旋转分量，只用于避免除零。 |
| 266 | val | `PARALLEL_DOT_EPSILON` | parallel · dot · epsilon · 两方向平行 · 判定阈值 · 点积 · flight | "两方向平行"的判定阈值（点积）。 |
| 274 | val | `SLERP_LINEAR_THRESHOLD` | slerp · linear · threshold · 夹角 · flight | slerp 退化成线性插值的点积阈值（≈ 夹角 1.62°）。 |
| 277 | fun | `describe` | describe · 供调试打印 · flight | 供调试打印用：`w=..` 在前，便于和教科书公式对照。 |
| 280 | fun | `round4` | round4 · 定点格式化 · 强制小数点 · flight | 定点格式化（强制小数点，避免某些区域设置输出逗号导致日志难对齐）。 |
| 283 | fun | `closeTo` | close · flight | 判断两个四元数是否表示同一姿态（没有用上 `abs` 之外的容差逻辑时保持简单）。 |

### `FlightSession.kt`

`app/src/main/java/com/spacetraveler/flight/FlightSession.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 58 | class | `FlightSession` | flight · session · 飞行状态的唯一所有者 | 一次驾驶会话：**飞行状态的唯一所有者**。 |
| 60 | val | `clock` | clock · flight |  |
| 61 | val | `targeting` | targeting · flight |  |
| 63 | val | `arrivalReadiness` | arrival · readiness · flight |  |
| 92 | fun | `FlightSession.forceLocationForDebug` | force · location · for · debug · 仅调试摆位 · 直接改写层级 · FlightSession · flight | 仅调试摆位用**：直接改写层级。 |
| 113 | fun | `FlightSession.setUpshiftLocked` | set · upshift · locked · FlightSession · flight | 由组合根每帧写一次升档锁。 |
| 141 | fun | `FlightSession.setSurfaceInterference` | set · surface · interference · 逃逸锥读数 · FlightSession · flight | 由组合根每帧写一次天体干扰 / 逃逸锥读数。 |
| 319 | fun | `FlightSession.press` | press · FlightSession · flight |  |
| 323 | fun | `FlightSession.release` | release · FlightSession · flight |  |
| 327 | fun | `FlightSession.releaseAll` | release · all · FlightSession · flight |  |
| 331 | fun | `FlightSession.setAxis` | set · axis · FlightSession · flight |  |
| 335 | fun | `FlightSession.setThrottle` | set · throttle · FlightSession · flight |  |
| 339 | fun | `FlightSession.setThrottleLever` | set · throttle · lever · FlightSession · flight |  |
| 343 | fun | `FlightSession.throttleLever` | throttle · lever · FlightSession · flight |  |
| 353 | fun | `FlightSession.setTier` | set · tier · 换档 · 调试 · 落点 · 异常恢复 · FlightSession · flight | 换档（调试 / 落点 / 异常恢复用）。 |
| 363 | fun | `FlightSession.tier` | tier · FlightSession · flight |  |
| 376 | fun | `FlightSession.haltForwardSpeed` | halt · forward · speed · 立刻归零 · 进速度 · 不动档位 · 不动杆位 · FlightSession · flight | 把前进速度**立刻归零**（不动档位、不动杆位）。 |
| 386 | fun | `FlightSession.overdriveHoldFraction` | overdrive · hold · fraction · 越界档 · 按住 · FlightSession · flight | 越界档"按住"升档的进度（`0..1`）。 |
| 389 | fun | `FlightSession.warpTarget` | warp · target · 瞄准锥 · FlightSession · flight | 当前锁定的跃迁目标；`null` = 8° 瞄准锥与 60° 兜底锥里都没有可捕获目标。 |
| 410 | fun | `FlightSession.setSystemBodies` | set · system · bodies · 换掉 · 抵达行星系 · FlightSession · flight | 换掉"本系可锁定的星体"表（抵达行星系 / 抵达别的层级时由组合根调用）。 |
| 435 | fun | `FlightSession.systemBodyList` | system · body · list · 只读快照 · 本系可锁定星体 · 读快照 · 主星 · 行星 · FlightSession · flight | 本系可锁定星体的**只读快照**（主星在前、行星在后）。 |
| 452 | fun | `FlightSession.lockTarget` | lock · target · 直接锁定 · 列表 · 一个目标 · FlightSession · flight | 从列表**直接锁定**一个目标（平板导航页点一行时走这里）。 |
| 476 | fun | `FlightSession.inputSnapshot` | input · snapshot · 只读视图 · 读视图 · FlightSession · flight | 当前输入快照的**只读视图**。 |
| 486 | fun | `FlightSession.tick` | tick · 推进一帧 · FlightSession · flight | 推进一帧，按内部时钟算 dt。 |
| 511 | fun | `FlightSession.advanceBy` | advance · 显式 · 推进一帧 · 单测 · 回放 · 固定步长驱动 · FlightSession · flight | 用显式 dt 推进一帧（单测、回放、固定步长驱动用）。 |
| 596 | fun | `FlightSession.refreshHeadingCandidate` | refresh · heading · candidate · 不写锁定状态 · 重算 · FlightSession · flight | 重算"船头对着的可锁定目标"（[headingCandidate]），**不写锁定状态**。 |
| 631 | fun | `FlightSession.lockHeadingCandidate` | lock · heading · candidate · 锁定 · 平板飞行控制界面 · FlightSession · flight | 把当前候选**锁定**下来（平板飞行控制界面的"锁定"按钮走这里）。 |
| 656 | fun | `FlightSession.cancelWarpIfLeverPulledBack` | cancel · warp · lever · pulled · back · 推力杆拉回降档区 · FlightSession · flight | 推力杆拉回降档区 = 取消进行中的跃迁。 |
| 669 | fun | `FlightSession.advanceWarp` | advance · warp · FlightSession · flight | 推进跃迁时间线并处理一次性事件。 |
| 729 | fun | `FlightSession.applyWarpAlignment` | apply · warp · alignment · 船头 · 平滑转到目标方向 · FlightSession · flight | 自动对准：把船头从 [alignmentStartAttitude] 平滑转到目标方向。 |
| 756 | fun | `FlightSession.predictedLandingFor` | predicted · landing · for · FlightSession · flight | 抵达前的落点预告（还要 [ARRIVAL_PRELOAD_LEAD_SECONDS] 秒以内才给）。 |
| 774 | fun | `FlightSession.targetBodiesReady` | target · bodies · ready · 组合根通过 · 探针回报 · FlightSession · flight | 目标位置的天体是否已经就绪（组合根通过 `arrivalReadiness` 探针回报）。 |
| 791 | fun | `FlightSession.advanceTier` | advance · tier · FlightSession · flight | 判档并应用迁移；对齐 / 充能期间整个跳过。 |
| 875 | fun | `FlightSession.resetForwardSpeedOnDownshift` | reset · forward · speed · downshift · 直接归 0 · 直接归 · 负责人 · FlightSession · flight | 降档时把前进速度**直接归 0**（负责人 2026-11-01 明确的行为）。 |
| 894 | fun | `FlightSession.rescaleSpeedToTier` | rescale · speed · tier · 重标定 · 到新档 · 不归 · FlightSession · flight | 退出跃迁时把前进速度**重标定**到新档（不归 0）。 |
| 908 | fun | `FlightSession.accumulateTravelledDistance` | accumulate · travelled · distance · 累加 · FlightSession · flight | 累加"已经飞过的光年数"，供下一帧算剩余时间。 |
| 924 | fun | `FlightSession.remainingSecondsToTarget` | remaining · seconds · target · FlightSession · flight | 到目标还剩多少秒。 |
| 979 | fun | `FlightSession.arriveAtTarget` | arrive · target · 抵达 · 目标 · 某个行星系捕获 · 退出到超巡 · FlightSession · flight | 抵达**目标：被某个行星系捕获 → 停在它的中心天体旁 → 退出到超巡。 |
| 1023 | fun | `FlightSession.exitWarpToVoid` | exit · warp · void · 空中退出 · 负责人 · 补充 · FlightSession · flight | 空中退出**：没到导航目标就脱离跃迁，飞船停在虚空（负责人 2026-11-01 补充）。 |
| 1048 | fun | `FlightSession.crossingLevelOf` | crossing · level · 跃迁档 · 虚空层级截断 · FlightSession · flight | 跃迁档 → 它正在跨越的层级（虚空层级截断用）。 |
| 1065 | fun | `FlightSession.dockAtTarget` | dock · target · 停靠姿态 · FlightSession · flight | 停靠姿态：船头正对目标、三轴速度与角速度全部归零。 |
| 1099 | fun | `FlightSession.exitWarpToSupercruise` | exit · warp · supercruise · FlightSession · flight | 退出跃迁并落到超巡档。 |
| 1130 | fun | `FlightSession.abortWarp` | abort · warp · 主动退出跃迁 · 按确认键 · FlightSession · flight | 主动退出跃迁（玩家把推力杆拉回 / 按确认键）。 |
| 1158 | fun | `FlightSession.clearWarpTarget` | clear · warp · target · 一次 · 重算 · 船头候选 · FlightSession · flight | 清掉当前锁定目标（下一次 [advanceBy] 会重算"船头候选"）。 |
| 1170 | fun | `FlightSession.lastTierTransition` | last · tier · transition · 近一次档位迁移 · 界面提示 · 日志 · 没迁移过 · FlightSession · flight | 最近一次档位迁移（界面提示 / 日志用）；还没迁移过时是 `null`。 |
| 1173 | fun | `FlightSession.lastWarpEventValue` | last · warp · event · value · 近一次跃迁事件 · 日志 · FlightSession · flight | 最近一次跃迁事件（日志用）。 |
| 1184 | fun | `FlightSession.drainArrivals` | drain · arrivals · 按发生先后排序 · 清空内部队列 · FlightSession · flight | 取走自上次调用以来发生的全部抵达（按发生先后排序），并清空内部队列。 |
| 1200 | fun | `FlightSession.drainVoidExits` | drain · void · exits · 空中退出 · 记录 · 清空内部队列 · FlightSession · flight | 取走自上次调用以来发生的全部**空中退出**记录，并清空内部队列。 |
| 1214 | fun | `FlightSession.resetShipAttitude` | reset · ship · attitude · 天球 · 直接设置 · 姿态 · 推杆复位 · 调试 · FlightSession · flight | 直接设置**天球**姿态（推杆复位 / 调试 / 跃迁对准用）。 |
| 1224 | fun | `FlightSession.setModelAttitude` | set · model · attitude · 舱室标定 · 直接设置 · 图像 · 抓握拖动 · FlightSession · flight | 直接设置**舱室标定**图像 `Δ`（抓握拖动 / `nav anchor rot` 用）。 |
| 1229 | fun | `FlightSession.resetPosition` | reset · position · 回到出发线 · 星空不受影响 · FlightSession · flight | 清空累计位移与速度（"回到出发线"，星空不受影响）。 |
| 1263 | fun | `smoothstep` | smoothstep · 平滑步进曲线 · flight | 平滑步进曲线 `3t² − 2t³`（`t` 已夹紧到 `0..1`）。 |

### `FlightState.kt`

`app/src/main/java/com/spacetraveler/flight/FlightState.kt`

> 飞船速度（**船体局部**分解，单位 km/s）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 36 | class | `FlightVelocity` | flight · velocity · 船体局部 · 飞船速度 · 分解 · 单位 | 飞船速度（**船体局部**分解，单位 km/s）。 |
| 37 | val | `forwardKmPerSecond` | forward · per · second · flight |  |
| 38 | val | `strafeRightKmPerSecond` | strafe · right · per · second · flight |  |
| 39 | val | `strafeUpKmPerSecond` | strafe · per · second · flight |  |
| 52 | fun | `FlightVelocity.magnitude` | magnitude · 合速度 · FlightVelocity · flight | 合速度（km/s）。 |
| 94 | class | `FlightState` | flight · state · 不可变 | 某一时刻的完整飞行状态（不可变）。 |
| 95 | val | `modelAttitude` | model · attitude · flight |  |
| 96 | val | `skyRotation` | sky · rotation · flight |  |
| 97 | val | `velocity` | velocity · flight |  |
| 98 | val | `positionMeters` | position · meters · flight |  |
| 99 | val | `throttle` | throttle · flight |  |
| 100 | val | `yawRateRadPerSecond` | yaw · rate · rad · per · second · flight |  |
| 101 | val | `pitchRateRadPerSecond` | pitch · rate · rad · per · second · flight |  |
| 102 | val | `rollRateRadPerSecond` | roll · rate · rad · per · second · flight |  |
| 115 | fun | `FlightState.headingDirection` | heading · direction · 天球 · 船头 · FlightState · flight | 船头在**天球**里的方向 = `A · (−Z)`。 |
| 123 | fun | `FlightState.headingInRoom` | heading · room · 房间 · 船头 · FlightState · flight | 船头在**房间**里的方向 = `Δ · (−Z)`。 |
| 126 | fun | `FlightState.upDirection` | direction · 船体上方 · 天球坐标 · 单位向量 · FlightState · flight | 船体上方（天球坐标，单位向量）。 |
| 129 | fun | `FlightState.rightDirection` | right · direction · 船体右方 · 天球坐标 · 单位向量 · FlightState · flight | 船体右方（天球坐标，单位向量）。 |
| 140 | fun | `FlightState.worldVelocityKmPerSecond` | world · velocity · per · second · FlightState · flight | 世界坐标系下的速度向量（km/s）。 |
| 154 | fun | `FlightState.velocityInBodyKmPerSecond` | velocity · body · per · second · 船体坐标系 · 速度向量 · FlightState · flight | 船体坐标系**下的速度向量（km/s）。 |
| 167 | fun | `FlightState.angularVelocityInBody` | angular · velocity · body · 船体坐标系 · 角速度向量 · 俯仰 · 偏航 · 滚转 · FlightState · flight | 船体坐标系**下的角速度向量（rad/s）：绕 `+X` 俯仰、`+Y` 偏航、`+Z` 滚转。 |
| 179 | fun | `FlightState.withShipAttitude` | with · ship · attitude · 天球 · 保持 · 不动 · 飞船摆到某个 · 姿态 · FlightState · flight | 保持 `Δ` 不动、把飞船摆到某个**天球**姿态：`R := Δ · A⁻¹`（ADR-0015 §3.1）。 |
| 190 | fun | `FlightState.withModelAttitude` | with · model · attitude · 抓握标定 · 原样保留 · 自动跟着变 · FlightState · flight | 只改 `Δ`（抓握标定）：`R` 原样保留，`A = R⁻¹Δ` 自动跟着变（ADR-0015 §3.1）。 |

### `PadShaping.kt`

`app/src/main/java/com/spacetraveler/flight/PadShaping.kt`

> 轮盘（虚拟摇杆）的一帧位移。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `PadDeflection` | pad · deflection · 轮盘 · 虚拟摇杆 · 一帧位移 · flight | 轮盘（虚拟摇杆）的一帧位移。 |
| 41 | object | `PadShaping` | pad · shaping · 手感整形 · 轮盘 · 死区 · 径向曲线 · 方向保持 · flight | 轮盘的**手感整形**：死区 → 径向曲线 → 方向保持。 |
| 78 | fun | `PadShaping.shape` | shape · PadShaping · flight | 把原始位移整形为可直接当输入用的位移。 |
| 95 | fun | `PadShaping.travelFraction` | travel · fraction · 行程比例 · PadShaping · flight | 行程比例（`0..1`）：整形后位移的模长，用来显示"推了多少"或做进度条。 |
| 99 | fun | `pow` | pow · 本地包装 · flight | `Float.pow` 的本地包装：只为让公式读起来像公式。 |

### `ShakeModel.kt`

`app/src/main/java/com/spacetraveler/flight/ShakeModel.kt`

> 座舱抖动（换挡 / 启停 / 降落）的**分级参数与波形**，纯 Kotlin。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 48 | object | `ShakeModel` | shake · model · 分级参数与波形 · 座舱抖动 · 换挡 · 启停 · 降落 · flight | 座舱抖动（换挡 / 启停 / 降落）的**分级参数与波形**，纯 Kotlin。 |
| 78 | class | `ShakeModel.Step` | step · 抖动分级字母 · ShakeModel · flight | 抖动分级字母。 |
| 96 | class | `ShakeModel.Profile` | profile · 一个抖动配置 · 幅度档 · 频率档 · ShakeModel · flight | 一个抖动配置：幅度档 + 频率档 + 时长与包络。 |
| 122 | object | `ShakeModel.Presets` | presets · ShakeModel · flight | 已确定的三个配方（见类注释的表）。 |
| 198 | class | `ShakeModel.Offset` | offset · ShakeModel · flight | 某一时刻的天球偏摆。 |
| 208 | fun | `Offset.peakDegrees` | peak · degrees · Offset · flight | 最大分量绝对值（度）：日志与单测用。 |
| 221 | fun | `ShakeModel.offsetAt` | offset · 纯函数 · ShakeModel · flight | 求 [profile] 在 [elapsedSeconds] 时刻的偏移（纯函数）。 |
| 244 | fun | `ShakeModel.envelopeAt` | envelope · 包络 · 起振 · 结束 · ShakeModel · flight | 包络（0..1）：起振用 smoothstep 升、结束前用 smoothstep 降。 |
| 256 | fun | `ShakeModel.smoothStep` | smooth · step · 三次平滑 · 两端导数 · ShakeModel · flight | 三次平滑：`x²(3−2x)`，`0→0`、`1→1`，两端导数为 0。 |
| 272 | class | `CockpitShake` | cockpit · shake · 运行期状态机 · 座舱抖动 · 剩多久 · 一帧摆多少度 · flight | 座舱抖动的**运行期状态机**：谁触发了抖动、还剩多久、这一帧摆多少度。 |
| 288 | fun | `CockpitShake.activeProfile` | active · profile · 日志 · 没有抖动 · CockpitShake · flight | 当前配置（日志用）；没有抖动时是 `null`。 |
| 295 | fun | `CockpitShake.trigger` | trigger · 开始一段抖动 · CockpitShake · flight | 开始一段抖动（覆盖正在播放的那一段）。 |
| 307 | fun | `CockpitShake.advance` | advance · CockpitShake · flight | 推进一帧并更新 [offset]。 |
| 323 | fun | `CockpitShake.reset` | reset · 立即停止 · 场景重建 · 暂停 · CockpitShake · flight | 立即停止（场景重建 / 暂停时用）。 |
| 343 | fun | `isStartStopCrossing` | start · stop · crossing · 速度 · 低速 · 判定 · flight | 「0 速度 ↔ 低速」的判定：引擎启停抖动的触发条件。 |
| 360 | val | `START_STOP_SPEED_THRESHOLD_KM_PER_SECOND` | start · stop · speed · threshold · per · second · flight | 启停判定的速度阈值（km/s）。 |

### `SpeedReading.kt`

`app/src/main/java/com/spacetraveler/flight/SpeedReading.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 37 | class | `SpeedReading` | speed · reading · 语义速度 · 速度读数 · 部唯一单位 · flight | 速度读数：把**语义速度**（内部唯一单位 km/s）换成玩家能读的形式。 |
| 38 | val | `value` | value · flight |  |
| 39 | val | `unit` | unit · flight |  |
| 40 | val | `tier` | tier · flight |  |
| 44 | fun | `SpeedReading.text` | text · 两位有效数字 · SpeedReading · flight | `"12 ly/s"` 这样的完整文本（两位有效数字）。 |
| 52 | fun | `SpeedReading.hudLine` | hud · line · 主行 · SpeedReading · flight | HUD 主行：`"JUMP_SYSTEM · 12 ly/s"`。 |
| 62 | fun | `of` | 按档位换算 · flight | 按档位换算。 |
| 90 | class | `SpeedUnit` | speed · unit · 速度显示单位 · flight | 速度显示单位。 |
| 117 | fun | `formatTwoSignificantDigits` | format · two · significant · digits · 小数点后最多四位 · 两位有效数字 · flight | 两位有效数字，**小数点后最多四位**。 |
| 158 | fun | `pow` | pow · 本地包装 · flight | `pow(Int)` 的本地包装：只为让上面的公式读起来像公式。 |
| 166 | val | `MAX_SIGNIFICANT_DECIMALS` | max · significant · decimals · flight | 读数允许的最多小数位数。 |
| 180 | fun | `formatOdometerDistance` | format · odometer · distance · flight | 距离的两位有效数字文本（`12 m` / `1.2 km` / `3.4 千 km` / `5.6 万 km` / `… |
| 209 | fun | `formatLightYearDistance` | format · light · year · distance · 光年距离文本 · 百万 · flight | 光年距离文本：`12 ly` / `1.2 千 ly` / `3.4 百万 ly` / `1.1 亿 ly`。 |
| 227 | fun | `formatDuration` | format · duration · 长文本 · flight | 时长文本（秒 → `"8.4 s"` / `"2 min 10 s"` / `"1 h 20 min"`）。 |

### `ThrottleTier.kt`

`app/src/main/java/com/spacetraveler/flight/ThrottleTier.kt`

> 飞行速度档位。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | class | `ThrottleTier` | throttle · tier · 飞行速度档位 · flight | 飞行速度档位。 |
| 42 | val | `titleZh` | title · flight |  |
| 43 | val | `titleEn` | title · flight |  |
| 131 | fun | `ThrottleTier.speedBandKmPerSecond` | speed · band · per · second · 语义速度 · ThrottleTier · flight | 本档的速度区间（**语义速度**，km/s）。 |
| 193 | class | `SpeedBand` | speed · band · 一个速度区间 · flight | 一个速度区间（km/s）。 |
| 244 | object | `ThrottleLever` | throttle · lever · 推力滑块 · 纵向滑块 · 行程 · flight | 推力滑块（"纵向滑块"）的行程 → 档位内速度的映射。 |
| 269 | fun | `ThrottleLever.travelStartPosition` | travel · start · position · 进行程 · 起点位置 · ThrottleLever · flight | 该档位"前进行程"的起点位置。 |
| 280 | fun | `ThrottleLever.zeroPosition` | zero · position · 推力杆行程零点 · 位置 · ThrottleLever · flight | 该档位"推力杆行程零点"的位置：推到这里是零速（跃迁档是最低速）。 |
| 287 | fun | `ThrottleLever.isOverdrive` | overdrive · 无限加速档 · ThrottleLever · flight | 滑块是否处在越界档（"无限加速档"）区。 |
| 297 | fun | `ThrottleLever.isDownshiftRequested` | downshift · requested · 请求降档 · ThrottleLever · flight | 是否请求降档。 |
| 305 | fun | `ThrottleLever.hasReverseSpeed` | has · reverse · speed · ThrottleLever · flight | 该档位是否有真实的后退速度。 |
| 315 | fun | `ThrottleLever.isInDownshiftZone` | downshift · zone · 降档档位 · ThrottleLever · flight | 杆是否停在**降档档位**（`< DOWNSHIFT_ZONE_END`）。 |
| 342 | fun | `ThrottleLever.brakeFraction` | brake · fraction · 从远端（越界档起点）往回拉了多少 · 减速行程 · 远端 · 越界档起点 · ThrottleLever · flight | 减速行程（`0..1`）：杆**从远端（越界档起点）往回拉了多少**。 |
| 371 | fun | `ThrottleLever.travelFraction` | travel · fraction · 操控行程 · 推力杆 · 杆离本档 · 零速点 · 有多远 · ThrottleLever · flight | 推力杆的**操控行程**（`0..1`）：杆离本档"零速点"有多远。 |
| 396 | fun | `ThrottleLever.forwardSpeedKmPerSecond` | forward · speed · per · second · 前进 · 目标速度 · ThrottleLever · flight | 把滑块位置换算成本档的**前进**目标速度（km/s）。 |
| 429 | fun | `ThrottleLever.longitudinalFraction` | longitudinal · fraction · 比例 · 滑块位置换算成 · 归一化 · ThrottleLever · flight | 把滑块位置换算成 `-1..1` 的前后**比例**（只给显示与"归一化"用）。 |
| 455 | fun | `ThrottleLever.reverseSpeedKmPerSecond` | reverse · speed · per · second · 负值 · 退速度 · 返回 · ThrottleLever · flight | 后退速度（km/s，返回**负值**）。 |

### `TierController.kt`

`app/src/main/java/com/spacetraveler/flight/TierController.kt`

> 档位状态机：**决定"这一帧该在哪个档"**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 38 | class | `TierController` | tier · controller · 决定"这一帧该在哪个档" · 档位状态机 · 决定 · flight | 档位状态机：**决定"这一帧该在哪个档"**。 |
| 66 | fun | `TierController.overdriveHoldFraction` | overdrive · hold · fraction · 越界档按住进度 · TierController · flight | 越界档按住进度 `0..1`（相对 [OVERDRIVE_DWELL_SECONDS]）。 |
| 90 | fun | `TierController.advance` | advance · 推进一帧 · TierController · flight | 推进一帧，返回本帧的档位迁移结果。 |
| 178 | fun | `TierController.force` | force · 调试 · 跃迁落点 · 异常恢复 · TierController · flight | 把档位直接摆到某个档（调试、跃迁落点、异常恢复用）。 |
| 225 | fun | `lower` | lower · 一档 · 降一档 · 不变 · flight | 下一档（降一档）；已是最低档时返回原档（不变）。 |
| 229 | fun | `higher` | higher · 一档 · 升一档 · flight | 上一档（升一档）；已是最高档时返回 `null`。 |
| 235 | class | `TierShiftReason` | tier · shift · reason · 日志 · 提示 · flight | 档位迁移的原因（日志 / HUD 提示用）。 |
| 258 | class | `TierTransition` | tier · transition · flight | 一帧的档位迁移结果。 |
| 259 | val | `from` | from · flight |  |
| 260 | val | `to` | flight |  |
| 261 | val | `reason` | reason · flight |  |
| 262 | val | `requiresCharge` | requires · charge · flight |  |
| 263 | val | `speedAtShiftKmPerSecond` | speed · shift · per · second · flight |  |

### `AccelerationModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/AccelerationModelTest.kt`

> 加速度斜坡的积分精度单测（2026-11-01 新增）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `AccelerationModelTest` | acceleration · model · test · 新增 · flight | 加速度斜坡的积分精度单测（2026-11-01 新增）。 |
| 120 | fun | `brakeStep` | brake · step · flight | 只拉回四分之一行程的减速度应该是满行程的四分之一。 |

### `DualFrameTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/DualFrameTest.kt`

> `Δ` / `R` / `A` 三分量的**跨量关系锁**（ADR-0015 §5.4）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | class | `DualFrameTest` | dual · frame · test · 跨量关系锁 · 三分量 · flight | `Δ` / `R` / `A` 三分量的**跨量关系锁**（ADR-0015 §5.4）。 |
| 40 | fun | `DualFrameTest.run` | run · 推进 · DualFrameTest · flight | 每帧 1/60 s 推进 [seconds] 秒。 |
| 48 | fun | `DualFrameTest.angleOf` | angle · 弧度 · 符号无关 · DualFrameTest · flight | 四元数代表的转角（弧度）：`2·acos(\|w\|)`，与符号无关。 |
| 250 | fun | `DualFrameTest.angleBetween` | angle · between · 弧度 · DualFrameTest · flight | 两个方向之间的夹角（弧度）。 |

### `FlightDynamicsTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/FlightDynamicsTest.kt`

> 飞行动力学的单测：**不需要模拟器**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `FlightDynamicsTest` | flight · dynamics · test · 不需要模拟器 | 飞行动力学的单测：**不需要模拟器**。 |
| 18 | fun | `FlightDynamicsTest.run` | run · 单步推进 · 细分 · 模拟真实帧率 · FlightDynamicsTest · flight | 单步推进 1 秒（以 60 fps 细分，模拟真实帧率）。 |

### `FlightQuatSlerpTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/FlightQuatSlerpTest.kt`

> 姿态插值（slerp）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `FlightQuatSlerpTest` | flight · quat · slerp · test · 姿态插值 · 单测 | 姿态插值（slerp）的单测。 |
| 97 | fun | `FlightQuatSlerpTest.dotFromHeading` | dot · from · heading · 完全一致 · FlightQuatSlerpTest · flight | 姿态下船头方向与给定方向的点积（`1` = 完全一致）。 |

### `FlightSessionBodyLockTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/FlightSessionBodyLockTest.kt`

> "锁定目标按速度层级分类"的单测（负责人 2026-11-01 明确要求）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | class | `FlightSessionBodyLockTest` | flight · session · body · lock · test · 单测 · 负责人 | "锁定目标按速度层级分类"的单测（负责人 2026-11-01 明确要求）。 |
| 40 | fun | `FlightSessionBodyLockTest.offAxis` | off · axis · 旋转正前方 · FlightSessionBodyLockTest · flight | 偏 [degrees] 度的方向（绕 +Y 旋转正前方）。 |
| 44 | fun | `FlightSessionBodyLockTest.star` | star · 本系恒星 · 正前方 · FlightSessionBodyLockTest · flight | 本系恒星（正前方 0°）。 |
| 55 | fun | `FlightSessionBodyLockTest.planet` | planet · 本系行星 · 默认偏 · 瞄准锥 · FlightSessionBodyLockTest · flight | 本系行星（默认偏 6°，在 8° 瞄准锥内）。 |
| 67 | fun | `FlightSessionBodyLockTest.siblingSystem` | sibling · system · 正前方 · 层结构 · 候选 · FlightSessionBodyLockTest · flight | 同一星系里的另一个恒星系（正前方，是"上层结构"的候选）。 |
| 78 | fun | `FlightSessionBodyLockTest.runUntilCharging` | run · until · charging · 同一手法 · FlightSessionBodyLockTest · flight | 把杆推到底并手动锁定候选，再推进到充能相位（与 `FlightSessionWarpTest` 同一手法）。 |
| 93 | fun | `FlightSessionBodyLockTest.lockHeading` | lock · heading · 起锁定全手动 · FlightSessionBodyLockTest · flight | 算一帧候选并手动锁定它（2026-11-08 起锁定全手动）。 |

### `FlightSessionTierTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/FlightSessionTierTest.kt`

> 档位状态机与 [FlightSession] 的接线单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `FlightSessionTierTest` | flight · session · tier · test · 档位状态机 · 接线单测 | 档位状态机与 [FlightSession] 的接线单测。 |

### `FlightSessionWarpTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/FlightSessionWarpTest.kt`

> M3 接线单测：**目标捕获 → 对齐 → 充能 → 入档 → 倒计时 → 抵达**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `FlightSessionWarpTest` | flight · session · warp · test · 接线单测 · 目标捕获 · 入档 · 倒计 · 抵达 | M3 接线单测：**目标捕获 → 对齐 → 充能 → 入档 → 倒计时 → 抵达**。 |
| 48 | fun | `FlightSessionWarpTest.clusterAhead` | cluster · ahead · 造一个正前方 · FlightSessionWarpTest · flight | 造一个正前方、距离任意的星系团目标。 |
| 65 | fun | `FlightSessionWarpTest.lockHeading` | lock · heading · 手动锁定 · 先算一帧 · 船头候选 · 起锁定全手动 · FlightSessionWarpTest · flight | 先算一帧"船头候选"，再**手动锁定**它（2026-11-08 起锁定全手动，测试也必须点这一下）。 |
| 78 | fun | `FlightSessionWarpTest.runUntilCharging` | run · until · charging · 推进到 · 刚好进入跃迁档 · 杆推到底 · 速度爬满亚光速 · 超巡 · 开始充 · FlightSessionWarpTest | 推进到"刚好进入跃迁档"之前：把杆推到底，等速度爬满亚光速 → 超巡 → 开始充能。 |
| 94 | fun | `FlightSessionWarpTest.runUntilTransit` | run · until · transit · 推进到 · FlightSessionWarpTest · flight | 推进到"已经入档、正在跃迁途中"（对齐 + 充能都走完）。 |
| 120 | fun | `FlightSessionWarpTest.dockNext` | dock · next · 模拟一次完整 · 推到底 · 入档 · 松油门 · 捕获 · 到站动作 · FlightSessionWarpTest · flight | 模拟一次完整的"推到底 → 入档 → 松油门 → 被捕获"到站动作。 |
| 147 | class | `FlightSessionWarpTest.LayeredTargets` | layered · targets · 一组 · 星系 · 行星系 · 层级目标 · 验落点 · 捕获到行星系 · 虚空退出 · FlightSessionWarpTest | 一组"团 → 星系 → 行星系"的层级目标：验落点（捕获到行星系）与虚空退出用。 |
| 176 | fun | `FlightSessionWarpTest.layeredTargets` | layered · targets · 造一组层级目标 · FlightSessionWarpTest · flight | 造一组层级目标，`parentId` 已连好。 |
| 746 | class | `FlightSessionWarpTest.MultiLevelTargets` | multi · level · targets · 不自动换锁 · 一套 · 目标 · 越过目标 · FlightSessionWarpTest · flight | 一套"有更大一级结构可锁"的目标：验"越过目标后**不自动换锁**"。 |
| 767 | fun | `FlightSessionWarpTest.multiLevelTargets` | multi · level · targets · FlightSessionWarpTest · flight |  |
| 808 | fun | `FlightSessionWarpTest.runUntilOvershoot` | run · until · overshoot · 推进到 · 越界档不松 · FlightSessionWarpTest · flight | 推进到"已入档且已经越过目标"（越界档不松）。 |

### `PadShapingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/PadShapingTest.kt`

> 轮盘整形（死区 + 径向曲线）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `PadShapingTest` | pad · shaping · test · 轮盘整形 · 死区 · 径向曲线 · 单测 · flight | 轮盘整形（死区 + 径向曲线）的单测。 |

### `ShakeModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/ShakeModelTest.kt`

> 座舱抖动模型（分级 / 包络 / 波形 / 状态机）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `ShakeModelTest` | shake · model · test · 座舱抖动模型 · 分级 · 包络 · 波形 · 状态机 · 单测 · flight | 座舱抖动模型（分级 / 包络 / 波形 / 状态机）的单测。 |
| 24 | fun | `ShakeModelTest.sampleOffsets` | sample · offsets · ShakeModelTest · flight | 在一段配置的整个时长里采样偏移。 |

### `SpeedReadingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/SpeedReadingTest.kt`

> 速度读数与时长文本的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `SpeedReadingTest` | speed · reading · test · flight | 速度读数与时长文本的单测。 |

### `ThrottleTierTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/ThrottleTierTest.kt`

> 档位定标表与推力滑块映射的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `ThrottleTierTest` | throttle · tier · test · flight | 档位定标表与推力滑块映射的单测。 |

### `TierControllerTest.kt`（测试）

`app/src/test/java/com/spacetraveler/flight/TierControllerTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `TierControllerTest` | tier · controller · test · flight | 档位状态机的单测。 |
| 36 | fun | `TierControllerTest.holdUntilUpshift` | hold · until · upshift · TierControllerTest · flight | 在越界档按住到升档发生，返回那次迁移；超时返回 [TierTransition.NONE]。 |
| 62 | fun | `TierControllerTest.holdUntilDownshift` | hold · until · downshift · TierControllerTest · flight | 在降档档位按住到降档发生，返回那次迁移；超时返回 [TierTransition.NONE]。 |

## `hud`（25 文件 · 296 声明）

### `ControllerRaySource.kt`

`app/src/main/java/com/spacetraveler/hud/adapter/ControllerRaySource.kt`

> 手柄射线的**适配层**（唯一 import `com.pico.spatial.tracking.controlle…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 51 | class | `ControllerRaySource` | controller · ray · source · 适配层 · 手柄射线 · 唯一 · hud | 手柄射线的**适配层**（唯一 import `com.pico.spatial.tracking.controlle… |
| 79 | fun | `onControllerAction` | controller · action · hud |  |
| 95 | fun | `ControllerRaySource.start` | start · 启动手柄追踪 · ControllerRaySource · hud | 启动手柄追踪。 |
| 115 | fun | `ControllerRaySource.currentRay` | current · ray · 读一次右手柄射线 · ControllerRaySource · hud | 读一次右手柄射线。 |
| 138 | fun | `ControllerRaySource.consumeTriggerClick` | consume · trigger · click · 取走一次扳机点击 · 读后清 · ControllerRaySource · hud | 取走一次扳机点击（读后清）。 |
| 149 | fun | `ControllerRaySource.gripHeld` | grip · held · ControllerRaySource · hud | 握持键当前是否按住。 |
| 158 | fun | `ControllerRaySource.gripSignalSeen` | grip · signal · seen · 真的 · 个输入源 · ControllerRaySource · hud | 这个输入源是否**真的**有握持能力（收到过任何一次握持事件）。 |
| 161 | fun | `ControllerRaySource.stop` | stop · 停止追踪 · ControllerRaySource · hud | 停止追踪。 |
| 171 | val | `LOCAL_FORWARD` | local · forward · 约定 · 别混 · hud | 手柄局部的射线方向（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。 |
| 173 | val | `TAG_CTRL_RAY` | tag · ctrl · ray · hud |  |

### `HudDeckCropMesh.kt`

`app/src/main/java/com/spacetraveler/hud/adapter/HudDeckCropMesh.kt`

> "露出窗口"网格：两张单位四边形，**只有 UV 窗口会变**（面板滑进 / 滑出竖线时用）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | class | `HudDeckCropMesh` | hud · deck · crop · mesh · 只有 UV 窗口会变 · 露出窗口 · 网格 · 两张单位四边形 · 面板滑进 · 滑出竖线 | "露出窗口"网格：两张单位四边形，**只有 UV 窗口会变**（面板滑进 / 滑出竖线时用）。 |
| 32 | val | `leftMesh` | left · mesh · hud |  |
| 33 | val | `rightMesh` | right · mesh · hud |  |
| 53 | fun | `HudDeckCropMesh.meshOf` | mesh · HudDeckCropMesh · hud | 取某一侧的网格（面板实体要用它建 `ModelEntity`）。 |
| 63 | fun | `HudDeckCropMesh.applyWindow` | apply · window · 写一次贴图窗口 · 同值不重建 · HudDeckCropMesh · hud | 写一次贴图窗口（同值不重建）。 |
| 91 | fun | `HudDeckCropMesh.close` | close · 幂等 · 释放两张网格 · HudDeckCropMesh · hud | 释放两张网格（舞台拆掉时调用；**幂等**）。 |
| 104 | fun | `create` | create · 建两张网格 · hud | 建两张网格（左 / 右）。 |
| 125 | fun | `createMesh` | create · mesh · 只有 UV 会变 · hud | 建一张单位四边形网格（**只有 UV 会变**）。 |
| 141 | fun | `quadModel` | quad · model · 单位四边形 · 顶点 · 正面朝局部 · 一段 · hud | 单位四边形（顶点在 ±0.5，正面朝局部 `+Z`），UV 只取 `[u0, u1]` 这一段。 |
| 166 | val | `TAG_HUD_CROP` | tag · hud · crop · 日志标签 | 日志标签：与项目其它模块同一串。 |
| 169 | val | `MIN_WINDOW_WIDTH` | min · window · width · 没有可见内容 · hud | UV 窗口窄于它就当"没有可见内容"：再窄的四边形在屏幕上不足一个像素，只会闪。 |
| 172 | val | `QUAD_BOUNDING_BOX` | quad · bounding · box · 同一约定 · hud | 单位四边形的包围盒（与 `unitHudQuadMesh` 同一约定：留余量只影响视锥剔除）。 |

### `HudMeshFactory.kt`

`app/src/main/java/com/spacetraveler/hud/adapter/HudMeshFactory.kt`

> HUD 层用到的两个网格与唯一的材质配方。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | val | `TAG_HUD_ADAPTER` | tag · hud · adapter · 日志标签 · 一次筛出 | 日志标签（与项目其它模块同一串，便于 `adb logcat -s SpaceTraveler` 一次筛出）。 |
| 35 | val | `QUAD_BOUNDING_HALF_EXTENT` | quad · bounding · half · extent · 不影响绘制 · hud | 单位四边形的包围盒半尺寸：留 5% 余量只影响视锥剔除，不影响绘制。 |
| 38 | val | `cachedUnitQuadMesh` | cached · unit · quad · mesh · 级操作 · hud | 已建好的单位四边形网格；进程内共用一份（`createWithMeshModel` 是 0.5 s 级操作）。 |
| 48 | fun | `unitHudQuadMesh` | unit · hud · quad · mesh · 单位四边形 · 局部 · 朝观察者 · 网格资源 | 单位四边形（1 × 1，局部 `+Z` 朝观察者）的网格资源。 |
| 96 | fun | `createHudMaterial` | create · hud · material · 无光照 · 加法混合 · 不写深度 · 双面 · 关色调映射 | HUD 唯一的材质配方：无光照 + 加法混合 + 不写深度 + 双面 + 关色调映射。 |

### `HudPanelAdapter.kt`

`app/src/main/java/com/spacetraveler/hud/adapter/HudPanelAdapter.kt`

> 场景里的**一块 HUD 面板**（一块加法混合的四边形 + 一张随时可换的贴图）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | class | `HudPanelEntity` | hud · panel · entity · 一块 HUD 面板 · 场景里 · 一块 · 面板 | 场景里的**一块 HUD 面板**（一块加法混合的四边形 + 一张随时可换的贴图）。 |
| 36 | val | `entity` | entity · 实体本身 · 子节点 · 见性 · hud | 实体本身：子节点 / 可见性 / 变换都由持有方通过它操作。 |
| 37 | val | `material` | material · hud |  |
| 60 | fun | `HudPanelEntity.upload` | upload · HudPanelEntity · hud | 上传一张新贴图并换绑。 |
| 93 | fun | `HudPanelEntity.applyPose` | apply · pose · HudPanelEntity · hud | 写一次位姿与尺寸。 |
| 115 | fun | `HudPanelEntity.setVisible` | set · visible · 显示 · 隐藏面板 · HudPanelEntity · hud | 显示 / 隐藏面板。 |
| 123 | fun | `HudPanelEntity.close` | close · 幂等 · HudPanelEntity · hud | 释放贴图与材质（舞台拆掉时调用；**幂等**）。 |
| 145 | fun | `create` | create · 建一块 · hud | 建一块 HUD 四边形并挂进场景。 |
| 175 | val | `TAG_HUD_PANEL` | tag · hud · panel · 日志标签 | 日志标签：与项目其它模块同一串。 |

### `HudSolidQuadEntity.kt`

`app/src/main/java/com/spacetraveler/hud/adapter/HudSolidQuadEntity.kt`

> HUD 里**只有颜色、没有贴图**的一块四边形（面板外侧的竖线、从竖线里冒出来的方形光效）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `HudSolidQuadEntity` | hud · solid · quad · entity · 只有颜色、没有贴图 · 有颜色 · 没有贴图 · 一块四边形 | HUD 里**只有颜色、没有贴图**的一块四边形（面板外侧的竖线、从竖线里冒出来的方形光效）。 |
| 32 | val | `entity` | entity · 实体本身 · 见性 · hud | 实体本身（可见性 / 变换由持有方通过它操作）。 |
| 33 | val | `material` | material · hud |  |
| 50 | fun | `HudSolidQuadEntity.applyPose` | apply · pose · HudSolidQuadEntity · hud | 写一次位姿与尺寸。 |
| 72 | fun | `HudSolidQuadEntity.setColor` | set · color · 写颜色 · 线性 · HudSolidQuadEntity · hud | 写颜色（线性 RGB，0..1）。 |
| 93 | fun | `HudSolidQuadEntity.setVisible` | set · visible · 显示 · 隐藏 · HudSolidQuadEntity · hud | 显示 / 隐藏。 |
| 101 | fun | `HudSolidQuadEntity.close` | close · 不在这里关 · 释放材质 · HudSolidQuadEntity · hud | 释放材质（网格是共享的，**不在这里关**；幂等）。 |
| 117 | fun | `create` | create · hud | 建一块纯色四边形并挂进场景。 |
| 138 | val | `TAG_HUD_SOLID` | tag · hud · solid · 日志标签 | 日志标签：与项目其它模块同一串。 |

### `HudDeckContent.kt`

`app/src/main/java/com/spacetraveler/hud/HudDeckContent.kt`

> 四面板里**一块**面板的读数行（已格式化，可直接画 / 可直接打印）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `HudPanelLine` | hud · panel · line · 一块 · 四面板里 · 直接画 · 直接打印 | 四面板里**一块**面板的读数行（已格式化，可直接画 / 可直接打印）。 |
| 20 | val | `label` | label · hud |  |
| 21 | val | `value` | value · hud |  |
| 22 | val | `note` | note · hud |  |
| 23 | val | `targetId` | target · hud |  |
| 24 | val | `locked` | locked · hud |  |
| 36 | class | `HudPanelContent` | hud · panel · content · 不可变 · 比较 | 一块四面板槽位的内容快照（不可变、可比较）。 |
| 37 | val | `title` | title · hud |  |
| 38 | val | `lines` | lines · hud |  |
| 39 | val | `isAlert` | alert · hud |  |
| 47 | fun | `HudPanelContent.readout` | readout · 一行式读数 · 判读 · HudPanelContent · hud | 一行式读数（logcat / `hud status` 判读用）。 |
| 82 | fun | `hudDeckContents` | hud · deck · contents · 整组面板快照 · 一份 | 把一份**整组面板快照**拆成四块面板的内容。 |
| 138 | fun | `hudDeckLockTargetAt` | hud · deck · lock · target · 可锁定目标 id · 锁定目标 | 某个槽位在落点 [point] 上命中的**可锁定目标 id**。 |
| 150 | fun | `hudDeckLineLabelAt` | hud · deck · line · label · 行号 · 日志判读 | 某个槽位在落点 [point] 上的行号（日志判读用）。 |

### `HudDeckInput.kt`

`app/src/main/java/com/spacetraveler/hud/HudDeckInput.kt`

> 一条"指向"：从 [originM] 沿 [direction] 射出。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `HudPointer` | hud · pointer · 一条 · 指向 · 射出 | 一条"指向"：从 [originM] 沿 [direction] 射出。 |
| 26 | val | `originM` | origin · hud |  |
| 27 | val | `direction` | direction · hud |  |
| 31 | interface | `HudDeckHit` | hud · deck · hit · 四面板系统 · 一条指向落 · 目标 | 一条指向落在**四面板系统**上的目标。 |
| 39 | class | `HudDeckHit.Panel` | panel · HudDeckHit · hud | 落在某个面板上。 |
| 42 | object | `HudDeckHit.Hub` | hub · HudDeckHit · hud | 落在中央那颗球上（整组旋转的把手）。 |
| 52 | object | `HudDeckHit.Icon` | icon · 收起态的中央图标 · HudDeckHit · hud | 落在**收起态的中央图标**上（面板收起后只剩它）。 |
| 64 | class | `HudDeckHit.CollapsedPanel` | collapsed · panel · 收起态 · HudDeckHit · hud | 落在**收起态**下"某块面板本该在的位置"上。 |
| 86 | fun | `hudDeckPick` | hud · deck · pick | 一条指向落在哪块面板 / 有没有落在球上。 |
| 132 | fun | `hudCollapsedIconHit` | hud · collapsed · icon · hit · 收起态的中央图标 | 一条指向是否落在**收起态的中央图标**上。 |
| 157 | fun | `hudPanelPointM` | hud · panel · point · 世界坐标 · 坐标 | 面板上的归一化落点 → 世界坐标（米，Stage 坐标）。 |
| 169 | fun | `hudPointerAzimuthDegrees` | hud · pointer · azimuth · degrees · 正前方 | 一条指向的水平方位角（度，0 = Stage 正前方，正 = 右）。 |
| 181 | fun | `hudPointerElevationDegrees` | hud · pointer · elevation · degrees | 一条指向的仰角（度，正 = 上）。 |
| 199 | interface | `HudDeckClick` | hud · deck · click · 一次 · 点击 · 扳机 · 触摸 · 纯逻辑 · 单测 | 一次"点击"（扳机 / 触摸）该做什么（纯逻辑，可单测）。 |
| 202 | object | `HudDeckClick.Expand` | expand · 展开整组 · HudDeckClick · hud | 收起态点到中央图标：展开整组。 |
| 209 | class | `HudDeckClick.LockTarget` | lock · target · 目标 · 跳过 · 停留 · HudDeckClick · hud | 立即锁定该 id 的目标（跳过 0.6 s 停留）。 |
| 212 | object | `HudDeckClick.Nothing` | nothing · HudDeckClick · hud | 点在没有动作的地方（窗外 / 不可锁定的读数行 / 球）。 |
| 223 | fun | `hudDeckClickAction` | hud · deck · click · action | 判定一次点击的语义。 |
| 250 | class | `HudPointerSource` | hud · pointer · source · 调试指令 | 指向来源的选择（`hud pointer` 调试指令用）。 |
| 295 | class | `HudDeckHubGrab` | hud · deck · hub · grab · 央球 · 抓住 · 拖动 · 放开 · 状态机 · 纯逻辑 | 中央球"抓住 → 拖动 → 放开"的状态机（纯逻辑，可单测）。 |
| 296 | val | `grabSeconds` | grab · seconds · hud |  |
| 297 | val | `releaseSeconds` | release · seconds · hud |  |
| 349 | fun | `HudDeckHubGrab.update` | update · 推进一次 · HudDeckHubGrab · hud | 推进一次。 |
| 416 | fun | `HudDeckHubGrab.reset` | reset · 复位 · 整组隐藏 · 换场景 · HudDeckHubGrab · hud | 复位（整组隐藏 / 换场景 / 调试指令直接设方位时调）。 |
| 429 | fun | `HudDeckHubGrab.release` | release · 玩家松手 · 扳机 · 松开握持 · 指着面板超 · HudDeckHubGrab · hud | 玩家松手（扳机 / 松开握持 / 指着面板超时 / `hud release`）。 |
| 435 | fun | `HudDeckHubGrab.clearSession` | clear · session · 抓取标记 · 锚点 · 两个计 · HudDeckHubGrab · hud | 清掉会话状态（抓取标记、锚点、两个计时）。 |
| 463 | class | `HudDeckAutoCollapse` | hud · deck · auto · collapse · 视线离开面板 · 秒自动收起 · 拍板 · 带回滞 | "视线离开面板 N 秒自动收起"的计时器（用户 2026-11-03 拍板：带回滞）。 |
| 464 | val | `leaveSeconds` | leave · seconds · hud |  |
| 477 | fun | `HudDeckAutoCollapse.update` | update · 推进一次 · HudDeckAutoCollapse · hud | 推进一次。 |
| 501 | fun | `HudDeckAutoCollapse.begin` | begin · 四个槽位全部 · 开始计 · 标成 · HudDeckAutoCollapse · hud | 开始计时：把**四个槽位全部**标成"刚被看过"。 |
| 513 | fun | `HudDeckAutoCollapse.markSeen` | mark · seen · 某个槽位标记 · 刚看过 · HudDeckAutoCollapse · hud | 把某个槽位标记为"刚看过"（展开的那一刻调一次）。 |
| 518 | fun | `HudDeckAutoCollapse.forget` | forget · 收起 · HudDeckAutoCollapse · hud | 停止给某个槽位计时（收起 / 隐藏时调）。 |
| 523 | fun | `HudDeckAutoCollapse.reset` | reset · 全部清空 · 换场景 · HudDeckAutoCollapse · hud | 全部清空（换场景 / 整组隐藏时调）。 |
| 534 | fun | `HudDeckAutoCollapse.idleSecondsOf` | idle · seconds · HudDeckAutoCollapse · hud | 某个槽位已经多久没被指着（秒）。 |
| 555 | class | `HudLockDwell` | hud · lock · dwell · 目标 id · 目标 · 不按行号 | 「指着同一个可锁定目标满 N 秒才锁定」的计时器（按**目标 id** 记，不按行号）。 |
| 573 | fun | `HudLockDwell.update` | update · 推进一次 · HudLockDwell · hud | 推进一次。 |
| 594 | fun | `HudLockDwell.reset` | reset · 复位 · 收起 · HudLockDwell · hud | 复位（收起 / 换场景时调；不调的话旧计时会跨状态生效）。 |
| 609 | class | `HudHoldDwell` | hud · hold · dwell · 收起图标 · 注视图标 · 展开 | 「一直指着同一个固定目标满 N 秒才触发」的计时器（收起图标的"注视图标 0.4 s 展开"用它）。 |
| 624 | fun | `HudHoldDwell.update` | update · 推进一次 · HudHoldDwell · hud | 推进一次。 |
| 645 | fun | `HudHoldDwell.reset` | reset · 复位 · 展开 · HudHoldDwell · hud | 复位（展开 / 换场景时调）。 |
| 652 | val | `DEFAULT_HOLD_SECONDS` | default · hold · seconds · hud | 指着收起图标多久算"要展开"（秒）。 |
| 655 | val | `DEFAULT_LOCK_SECONDS` | default · lock · seconds · hud | 指着同一行多久算锁定（秒）。 |
| 658 | val | `DEFAULT_GRAB_SECONDS` | default · grab · seconds · 指着球多久算抓住 · hud | 指着球多久算抓住（秒）。 |
| 661 | val | `DEFAULT_RELEASE_SECONDS` | default · release · seconds · hud | 抓住后指着面板多久算放开（秒）。 |
| 664 | val | `DEFAULT_LEAVE_SECONDS` | default · leave · seconds · hud | 视线离开面板多久自动收起（秒）。 |

### `HudDeckLayout.kt`

`app/src/main/java/com/spacetraveler/hud/HudDeckLayout.kt`

> 四面板**单块面板内部**的排版几何（像素 → 归一化）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | object | `HudDeckLayout` | hud · deck · layout · 单块面板内部 · 四面板 · 排版几何 · 像素 · 归一化 | 四面板**单块面板内部**的排版几何（像素 → 归一化）。 |
| 66 | fun | `HudDeckLayout.lineRect` | line · rect · 整行宽 · 归一化 · HudDeckLayout · hud | 第 [index] 行的矩形（归一化，**整行宽**）。 |
| 83 | fun | `HudDeckLayout.lineIndexAt` | line · index · HudDeckLayout · hud | 落点在第几行。 |

### `HudDeckPortal.kt`

`app/src/main/java/com/spacetraveler/hud/HudDeckPortal.kt`

> 四面板的**开合表现**：面板沿外侧竖线滑进去 / 从竖线里滑出来（纯逻辑，不碰 SDK）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | class | `HudDeckPortal` | hud · deck · portal · 开合表现 · 四面板 · 纯逻辑 · 不碰 | 四面板的**开合表现**：面板沿外侧竖线滑进去 / 从竖线里滑出来（纯逻辑，不碰 SDK）。 |
| 36 | val | `collapseSeconds` | collapse · seconds · hud |  |
| 37 | val | `expandSeconds` | expand · seconds · hud |  |
| 38 | val | `lineLeadSeconds` | line · lead · seconds · hud |  |
| 39 | val | `lineAfterglowSeconds` | line · afterglow · seconds · hud |  |
| 71 | fun | `HudDeckPortal.snapShown` | snap · shown · 立刻变成 · 完全展开 · 首帧 · 动画资源不 · HudDeckPortal · hud | 立刻变成"完全展开"（首帧 / `hud show` / 动画资源不可用时用）。 |
| 83 | fun | `HudDeckPortal.snapHidden` | snap · hidden · 立刻变成 · 完全收起 · 整块隐藏 · 动画资源不 · HudDeckPortal · hud | 立刻变成"完全收起"（整块隐藏 / 动画资源不可用时用）。 |
| 100 | fun | `HudDeckPortal.expand` | expand · 开始伸出 · HudDeckPortal · hud | 开始伸出。 |
| 115 | fun | `HudDeckPortal.collapse` | collapse · 开始收起 · HudDeckPortal · hud | 开始收起。 |
| 131 | fun | `HudDeckPortal.advance` | advance · 推进阶段 · HudDeckPortal · hud | 推进阶段：动画走完就切到终态。 |
| 150 | fun | `HudDeckPortal.revealFraction` | reveal · fraction · 面板露出多少 · 完全没入竖线 · 完全展开 · HudDeckPortal · hud | 面板露出多少（0 = 完全没入竖线，1 = 完全展开）。 |
| 179 | fun | `HudDeckPortal.lineBrightness` | line · brightness · 竖线亮度 · 不发光 · 待机档 · HudDeckPortal · hud | 竖线亮度（0..1；[HUD_PORTAL_LINE_IDLE_BRIGHTNESS] 是"灰、不发光"的待机档）。 |
| 223 | fun | `HudDeckPortal.glowSquares` | glow · squares · 伸出 · HudDeckPortal · hud | 本帧要画的方形光效（只有**伸出**时才有；收起时是空的）。 |
| 233 | fun | `HudDeckPortal.isAnimating` | animating · 日志判读 · HudDeckPortal · hud | 当前是否在播动画（日志判读用）。 |
| 238 | class | `HudPortalPhase` | hud · portal · phase | 面板开合的阶段。 |
| 261 | class | `HudPanelCrop` | hud · panel · crop · 一块面板 · 滑进竖线多少 · 几何 · 画多宽 · 心挪多少 · 贴图取哪一段 | 一块面板"滑进竖线多少"对应的几何：画多宽、中心挪多少、贴图取哪一段。 |
| 262 | val | `widthM` | width · hud |  |
| 263 | val | `centerOffsetM` | center · offset · hud |  |
| 264 | val | `u0` | hud |  |
| 265 | val | `u1` | hud |  |
| 286 | fun | `hudPanelCrop` | hud · panel · crop · 露出比例 · 贴图窗口 | 露出比例 → 面板四边形的宽 / 中心 / 贴图窗口。 |
| 309 | fun | `hudDeckEdgeLinePose` | hud · deck · edge · line · pose · 位置 · 面板外边缘 | 一块面板外侧那条竖线的姿态（位置 = 面板外边缘，朝向与面板一致）。 |
| 324 | class | `HudPortalGlowSquare` | hud · portal · glow · square · 亮度 · 产出 | 一块方形光效的四元数据（米 + 亮度），由 [hudPortalGlowSquares] 产出。 |
| 325 | val | `alongLineM` | along · line · hud |  |
| 326 | val | `travelM` | travel · hud |  |
| 327 | val | `sizeM` | size · hud |  |
| 328 | val | `brightness` | brightness · hud |  |
| 349 | fun | `hudPortalGlowSquares` | hud · portal · glow · squares · 露出比例 | 露出比例 → 本帧的方形光效列表（每块面板一组）。 |
| 386 | fun | `hudEdgeLineRgb` | hud · edge · line · rgb · 竖线亮度 · 实际颜色 | 竖线亮度 → 实际颜色。 |
| 401 | fun | `hudPortalGlowRgb` | hud · portal · glow · rgb · 实际颜色 · 主色黄 · 亮度 | 方形光效的亮度 → 实际颜色（主色黄 × 亮度）。 |
| 411 | class | `HudRgb` | hud · rgb · 一个线性 · 颜色 · 不带 | 一个线性 RGB 颜色（0..1，不带 alpha）。 |
| 414 | fun | `smoothStep` | smooth · step · 两端速度 · 滑到位 · 撞住 · hud | 3t²−2t³：两端速度为 0，滑到位 / 滑到底的那一下不会"撞住"。 |
| 426 | fun | `edgeLineWidthMeters` | edge · line · width · meters · hud | 面板外侧竖线的宽度（米）。 |
| 435 | fun | `edgeLineHeightMeters` | edge · line · height · meters · hud | 面板外侧竖线的高度（米）。 |
| 439 | val | `HUD_PORTAL_COLLAPSE_SECONDS` | hud · portal · collapse · seconds · 收起 | 收起用时（秒）。 |
| 442 | val | `HUD_PORTAL_EXPAND_SECONDS` | hud · portal · expand · seconds · 伸出 | 伸出用时（秒）。 |
| 445 | val | `HUD_PORTAL_LINE_LEAD_SECONDS` | hud · portal · line · lead · seconds · 竖线先亮起 | 伸出的前导（秒）：竖线先亮这么久，面板才开始动（"竖线先亮起"）。 |
| 448 | val | `HUD_PORTAL_LINE_AFTERGLOW_SECONDS` | hud · portal · line · afterglow · seconds | 面板滑完之后的竖线余辉（秒）：此时面板已经不可见，竖线再慢慢变灰。 |
| 451 | val | `HUD_PORTAL_LINE_IDLE_BRIGHTNESS` | hud · portal · line · idle · brightness · 竖线待机亮度 · 暗黄 | 竖线待机亮度：颜色在这里由黄变灰（见 [hudEdgeLineRgb]），不是"暗黄"。 |
| 454 | val | `HUD_PORTAL_GLOW_COUNT` | hud · portal · glow · count | 每块面板的方形光效块数。 |
| 457 | val | `HUD_PORTAL_MIN_VISIBLE_REVEAL` | hud · portal · min · visible · reveal · 完全收起 · 留一个可见性死区 | 露出比例低于它就算"完全收起"：浮点不会精确落在 0 上，留一个可见性死区。 |
| 460 | val | `HUD_PORTAL_EDGE_LINE_WIDTH_DEGREES` | hud · portal · edge · line · width · degrees · 竖线角宽度 | 竖线角宽度（度）。 |
| 463 | val | `HUD_PORTAL_EDGE_LINE_HEIGHT_SCALE` | hud · portal · edge · line · height · scale · 门框 | 竖线比面板高出的比例：高出一点才像"门框"，齐平会被看成面板自己的边框。 |
| 466 | val | `EDGE_LINE_IDLE_GRAY` | edge · line · idle · gray · 待机 · 加法混合下约 · 深空里一道暗灰杠 · hud | 待机（灰）竖线的灰度：加法混合下约等于"深空里一道暗灰杠"。 |
| 469 | val | `EDGE_LINE_LIT_RED` | edge · line · lit · red · 亮态竖线 · hud | 亮态竖线的 R（`#FFD84A`）。 |
| 472 | val | `EDGE_LINE_LIT_GREEN` | edge · line · lit · green · 亮态竖线 · hud | 亮态竖线的 G（`#FFD84A`）。 |
| 475 | val | `EDGE_LINE_LIT_BLUE` | edge · line · lit · blue · 亮态竖线 · hud | 亮态竖线的 B（`#FFD84A`）。 |
| 478 | val | `GLOW_STAGGER` | glow · stagger · 块错开半程多一点 · hud | 每块光效错开的露出进度：0.16 × 3 块错开半程多一点。 |
| 481 | val | `GLOW_BIRTH_EPSILON` | glow · birth · epsilon · 判断 · 容差 · hud | 判断"这一块已经出场了没有"时的容差：浮点乘法不会精确落在错开点上。 |
| 484 | val | `GLOW_LIFE_SPAN` | glow · life · span · hud | 单块光效的寿命（露出比例的跨度）：0.55 ⇒ 面板还没完全伸出，光效已经消失。 |
| 487 | val | `GLOW_SIZE_RATIO` | glow · size · ratio · 光效初始边长 · 面板高 · 比读数行高一点点 · hud | 光效初始边长 / 面板高：0.34 × 7.2° ≈ 2.4°，比读数行高一点点。 |
| 490 | val | `GLOW_TRAVEL_RATIO` | glow · travel · ratio · 面板宽 · 不追到面板中心 · hud | 光效最大平移距离 / 面板宽：走完半块面板宽就消失，不追到面板中心。 |
| 493 | val | `GLOW_SPREAD_RATIO` | glow · spread · ratio · 面板高 · hud | 光效沿竖线的分布间隔 / 面板高。 |
| 496 | val | `GLOW_BASE_BRIGHTNESS` | glow · base · brightness · 光效初始亮度 · 半透明观感 · 加法混合 · 黄色像 · 薄薄一层光 · hud | 光效初始亮度：半透明观感（加法混合下 0.55 的黄色像"薄薄一层光"）。 |

### `HudDeckRasterizer.kt`

`app/src/main/java/com/spacetraveler/hud/HudDeckRasterizer.kt`

> 把 [HudPanelContent] 画成一张 **640 × 288** 的位图（CPU 侧，不碰任何 SDK 类…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 43 | class | `HudDeckRasterizer` | hud · deck · rasterizer · 640 × 288 · 画成一张 · 位图 · 不碰任何 | 把 [HudPanelContent] 画成一张 **640 × 288** 的位图（CPU 侧，不碰任何 SDK 类… |
| 61 | fun | `HudDeckRasterizer.render` | render · 画一块面板 · HudDeckRasterizer · hud | 画一块面板。 |
| 137 | fun | `HudDeckRasterizer.renderHubBall` | render · hub · ball · 径向渐变 · 心亮 · 边缘黑 · HudDeckRasterizer · hud | 画中央那颗球的贴图（径向渐变：中心亮、边缘黑）。 |
| 176 | fun | `HudDeckRasterizer.renderPointerDot` | render · pointer · dot · 指向光标 · 贴图 · 心实心点 · 一圈细环 · HudDeckRasterizer · hud | 画**指向光标**的贴图：中心实心点 + 一圈细环。 |
| 212 | fun | `HudDeckRasterizer.fitText` | fit · text · 超宽先缩字号 · HudDeckRasterizer · hud | 把一行字裁到可用宽度内（超宽先缩字号，仍放不下再截断加省略号）。 |
| 241 | fun | `HudDeckRasterizer.colorAt` | color · 亮度 · 基色 · 得到实际颜色 · 亮度写进 · HudDeckRasterizer · hud | 由"亮度"与"基色"得到实际颜色（alpha 恒 255，亮度写进 RGB）。 |
| 290 | fun | `describe` | describe · 日志 · hud | 日志用：把一块面板的内容打成一行。 |

### `HudDeckSpec.kt`

`app/src/main/java/com/spacetraveler/hud/HudDeckSpec.kt`

> 四面板布局（**2026-11-03 用户拍板的新形态**，取代旧的单块 640×576 面板）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 40 | object | `HudDeckSpec` | hud · deck · spec · 2026-11-03 用户拍板的新形态 · 四面板布局 · 面板 | 四面板布局（**2026-11-03 用户拍板的新形态**，取代旧的单块 640×576 面板）。 |
| 92 | fun | `HudDeckSpec.panelWidthMeters` | panel · width · meters · 面板物理宽度 · HudDeckSpec · hud | 面板物理宽度（米）：`2·d·tan(θ/2)`。 |
| 96 | fun | `HudDeckSpec.panelHeightMeters` | panel · height · meters · 面板物理高度 · HudDeckSpec · hud | 面板物理高度（米）。 |
| 145 | fun | `HudDeckSpec.hubDiameterMeters` | hub · diameter · meters · 直径 · 角尺寸反算 · HudDeckSpec · hud | 球的**直径**（米）：角尺寸反算，`2·d·tan(θ/2)`，θ 取 [HUB_ANGULAR_DIAMETER_… |
| 174 | fun | `HudDeckSpec.cursorSizeMeters` | cursor · size · meters · HudDeckSpec · hud | 光标在距离 [distanceM] 处的物理边长（米）：`2·d·tan(θ/2)`。 |
| 179 | class | `HudDeckSide` | hud · deck · side | 槽位在左还是右（决定方位角的符号）。 |
| 190 | class | `HudDeckRow` | hud · deck · row · 槽位 | 槽位在上还是下（决定仰角取哪一个常量）。 |
| 202 | class | `HudPanelSlot` | hud · panel · slot · 四个面板槽位 | 四个面板槽位。 |
| 203 | val | `side` | side · hud |  |
| 204 | val | `row` | row · hud |  |
| 205 | val | `displayName` | display · name · hud |  |
| 239 | fun | `HudPanelSlot.absoluteAzimuthDegrees` | absolute · azimuth · degrees · 绝对方位角 · HudPanelSlot · hud | 这个槽位在整组旋转 [deckAzimuthDegrees] 时的**绝对方位角**（度）。 |
| 259 | fun | `hudDeckSlotPose` | hud · deck · slot · pose · 目标姿态 · 槽位 · 无阻尼 | 槽位在 [deckAzimuthDegrees] 下的**目标姿态**（无阻尼）。 |
| 281 | class | `HudHubPlacement` | hud · hub · placement · 方位 · 仰角 | 中央球这一刻该摆在哪（方位 / 仰角，度）。 |
| 282 | val | `azimuthDegrees` | azimuth · degrees · hud |  |
| 283 | val | `elevationDegrees` | elevation · degrees · hud |  |
| 304 | fun | `hudHubPlacementDegrees` | hud · hub · placement · degrees · 抓取中跟指针、未抓取跟整组 · 抓取中跟指针 · 未抓取跟整组 | 算中央球该摆在哪：**抓取中跟指针、未抓取跟整组**。 |
| 335 | fun | `hudDeckHubPose` | hud · deck · hub · pose | 中央那颗球的姿态。 |
| 360 | fun | `wrapDegrees` | wrap · degrees · hud | 把任意角的度数折回 `(-180, 180]`。 |

### `HudGaze.kt`

`app/src/main/java/com/spacetraveler/hud/HudGaze.kt`

> 视线 → 面板上的一点（归一化）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | fun | `hudPanelGazePoint` | hud · panel · gaze · point · 视线 · 归一化 | 视线 → 面板上的一点（归一化）。 |
| 72 | fun | `hudCollapsedIconGazeHit` | hud · collapsed · icon · gaze · hit · 收起的图标 · 图标 | 视线是否落在**收起的图标**上（面板隐藏时只剩一个 3° 的图标）。 |
| 102 | class | `HudDwellTimer` | hud · dwell · timer · 注视停留 · 状态机 · 触发一次 | 「注视停留」状态机：同一个目标被连续注视 [requiredSeconds] 才触发一次。 |
| 120 | fun | `HudDwellTimer.update` | update · 推进一次 · HudDwellTimer · hud | 推进一次。 |
| 141 | fun | `HudDwellTimer.reset` | reset · 复位 · 面板收起 · 展开 · HudDwellTimer · hud | 复位（面板收起 / 展开、换场景时调；不调的话旧的计时会跨状态生效）。 |
| 168 | class | `HudSliderGrab` | hud · slider · grab · 凝视拖动方位滑块 · 状态机 | 「凝视拖动方位滑块」状态机。 |
| 169 | val | `grabSeconds` | grab · seconds · hud |  |
| 170 | val | `releaseGraceSeconds` | release · grace · seconds · hud |  |
| 190 | fun | `HudSliderGrab.update` | update · 推进一次 · HudSliderGrab · hud | 推进一次。 |
| 209 | fun | `HudSliderGrab.reset` | reset · 复位 · 面板收起 · HudSliderGrab · hud | 复位（面板收起 / 换场景时调）。 |
| 217 | val | `MIN_FACING_COSINE` | min · facing · cosine · 面板正面一侧 · 余弦阈值 · 算侧看 · 背看 · hud | 判"在面板正面一侧"的余弦阈值：夹角必须大于约 78°，否则算侧看 / 背看。 |
| 220 | val | `MIN_DISTANCE_M` | min · distance · 几何没有意义 · hud | 视线交点到眼睛的最小距离（米）：再近就是贴着脸，几何没有意义。 |
| 223 | val | `MAX_DISTANCE_M` | max · distance · 超过 · hud | 视线交点到眼睛的最大距离（米）：面板在一臂距离，超过 4 m 一定是算错了。 |

### `HudPanelLayout.kt`

`app/src/main/java/com/spacetraveler/hud/HudPanelLayout.kt`

> 面板贴图上的一点（归一化）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `HudPanelPoint` | hud · panel · point · 归一化 | 面板贴图上的一点（归一化）。 |
| 26 | class | `HudPanelRect` | hud · panel · rect · 一块矩形区域 · 归一化 · 左上角 · 右下角 | 一块矩形区域（归一化，左上角 + 右下角）。 |
| 33 | fun | `HudPanelRect.contains` | contains · 含边界 · HudPanelRect · hud | 点是否落在矩形内（含边界）。 |
| 44 | interface | `HudHit` | hud · hit · 目标 · 视线落到面板 | 视线落到面板上的**目标**。 |
| 47 | object | `HudHit.CollapsedIcon` | collapsed · icon · 收起态图标 · 注视 · 展开面板 · HudHit · hud | 收起态图标：注视 0.4 s 展开面板。 |
| 50 | class | `HudHit.BaseRow` | base · row · 基础读数行 · 目标 · 导航 · 看哪一行 · 不触发动作 · HudHit · hud | 基础读数行（① 目标 … ⑤ 导航）：只用来显示"在看哪一行"，不触发动作。 |
| 58 | class | `HudHit.PlanetRow` | planet · row · 本系行星行 · 注视 · HudHit · hud | 本系行星行：注视 0.6 s 锁定该行星。 |
| 65 | class | `HudHit.Slider` | slider · 方位滑块 · 注视 · 抓住 · HudHit · hud | 方位滑块：注视 0.3 s 抓住，之后横向位置直接决定方位角。 |
| 83 | object | `HudPanelLayout` | hud · panel · layout · 唯一几何来源 · 面板排版 | 面板排版的**唯一几何来源**：把 [HudPanelSpec] 的像素常量换算成归一化矩形。 |
| 97 | fun | `HudPanelLayout.baseRowRect` | base · row · rect · HudPanelLayout · hud | 第 [index] 个基础读数行的矩形。 |
| 113 | fun | `HudPanelLayout.sliderRect` | slider · rect · HudPanelLayout · hud | 方位滑块的可注视带矩形（从内容左边界到右侧留白，纵向是轨道上下 16 px）。 |
| 127 | fun | `HudPanelLayout.planetRowRect` | planet · row · rect · HudPanelLayout · hud | 第 [index] 个本系行星行的矩形。 |
| 144 | fun | `HudPanelLayout.sliderFractionAt` | slider · fraction · HudPanelLayout · hud | 视线在轨道上的归一化位置（0..1）。 |
| 161 | fun | `HudPanelLayout.hitTest` | hit · test · 命中判定 · 先滑块 · 基础读数行 · 行星行 · HudPanelLayout · hud | 命中判定：先滑块（它压在基础行与行星区之间的独立带上），再基础读数行，最后行星行。 |

### `HudPanelRasterizer.kt`

`app/src/main/java/com/spacetraveler/hud/HudPanelRasterizer.kt`

> 把一份 [HudSnapshot] 画进一张**位图**（CPU 侧，不碰任何 SDK 类型）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 36 | class | `HudPanelRasterizer` | hud · panel · rasterizer · 位图 · 一份 · 画进一张 · 不碰任何 · 类型 | 把一份 [HudSnapshot] 画进一张**位图**（CPU 侧，不碰任何 SDK 类型）。 |
| 54 | fun | `HudPanelRasterizer.render` | render · 画展开态面板 · HudPanelRasterizer · hud | 画展开态面板。 |
| 148 | fun | `HudPanelRasterizer.drawAzimuthSlider` | draw · azimuth · slider · 画方位滑块 · 说明字 · 轨道 · 刻度 · 拇指 · HudPanelRasterizer · hud | 画方位滑块（面板中间那条）：说明字 + 当前角度 + 轨道 + 刻度 + 拇指。 |
| 202 | fun | `HudPanelRasterizer.drawPlanetRows` | draw · planet · rows · 本系行星 · 分区 · HudPanelRasterizer · hud | 画「本系行星」分区（最多 3 行；空时写一句说明而不是留白）。 |
| 255 | fun | `HudPanelRasterizer.renderCollapsedIcon` | render · collapsed · icon · 收起态 · 图标 · 三条横线 · 一个小圆点 · 设计稿 · HudPanelRasterizer · hud | 画**收起态**图标：三条横线 + 一个小圆点（设计稿 §5.1）。 |
| 281 | fun | `HudPanelRasterizer.fitText` | fit · text · HudPanelRasterizer · hud | 把一行字裁到可用宽度内（超宽时先缩字号，仍放不下再截断加省略号）。 |
| 312 | fun | `HudPanelRasterizer.colorAt` | color · 亮度 · 基色 · 得到实际颜色 · HudPanelRasterizer · hud | 由"亮度"与"基色"得到实际颜色。 |
| 330 | fun | `chooseTypeface` | choose · typeface · 选字体 · hud | 选字体：优先等宽（等宽数字不会让读数左右跳），但必须先确认它有中文字形。 |
| 396 | fun | `describeTarget` | describe · target · 日志 · 判定证据 · hud | 日志用：把面板内容与目标尺寸打成一行（"面板到底画了没有"的可判定证据）。 |

### `HudPanelSpec.kt`

`app/src/main/java/com/spacetraveler/hud/HudPanelSpec.kt`

> 虚拟信息面板的**摆位参数与贴图排版常量**（设计稿 `docs/design/navigation-hud.md` …

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | object | `HudPanelSpec` | hud · panel · spec · 摆位参数与贴图排版常量 · 虚拟信息面板 · 设计稿 | 虚拟信息面板的**摆位参数与贴图排版常量**（设计稿 `docs/design/navigation-hud.md` … |
| 195 | fun | `HudPanelSpec.widthMeters` | width · meters · HudPanelSpec · hud | 面板的物理宽度（米）。 |
| 198 | fun | `HudPanelSpec.heightMeters` | height · meters · HudPanelSpec · hud | 面板的物理高度（米）。 |
| 201 | fun | `HudPanelSpec.collapsedIconMeters` | collapsed · icon · meters · 正方形 · 同一个角尺寸反算 · HudPanelSpec · hud | 收起态图标的物理边长（米）：正方形，用同一个角尺寸反算。 |
| 212 | fun | `HudPanelSpec.azimuthFractionOf` | azimuth · fraction · 方位角 · HudPanelSpec · hud | 方位角 → 滑块的归一化位置（0 = 最左 = [AZIMUTH_MIN_DEGREES]，1 = 最右）。 |
| 221 | fun | `HudPanelSpec.azimuthOfFraction` | azimuth · fraction · 方位角 · HudPanelSpec · hud | 滑块的归一化位置 → 方位角（度）。 |
| 236 | class | `HudViewerPose` | hud · viewer · pose · 眼睛位置 · 头朝向 | 观察者的一次位姿采样（眼睛位置 + 头朝向）。 |
| 237 | val | `eyeM` | eye · hud |  |
| 238 | val | `forward` | forward · hud |  |
| 239 | val | `up` | hud |  |
| 261 | class | `HudPanelPose` | hud · panel · pose · 坐标 | 面板在世界里的一次姿态（米，Stage 坐标）。 |
| 262 | val | `centerM` | center · hud |  |
| 263 | val | `toEye` | eye · hud |  |
| 264 | val | `upAxis` | axis · hud |  |
| 268 | fun | `HudPanelPose.rightAxis` | right · axis · 面板右方向 · 单位 · 右手系 · 一致 · HudPanelPose · hud | 面板右方向（单位）：`right = up × toEye`（右手系，与实体的局部 +X 一致）。 |
| 290 | fun | `hudPanelTargetPose` | hud · panel · target · pose · 目标姿态 · 方位角 · 仰角 · 一臂距离 · 算出面板 · 不含阻尼 | 按"方位角 + 仰角 + 一臂距离"算出面板的**目标姿态**（不含阻尼）。 |
| 324 | fun | `followHudPanelPose` | follow · hud · panel · pose | 把目标姿态按指数阻尼逼近上一帧的姿态。 |
| 349 | fun | `orthogonalUp` | orthogonal · 正交平面上取一个 · 方向 · hud | 在 [axis] 的正交平面上取一个"上方向"。 |
| 364 | fun | `blendDirection` | blend · direction · hud | 两个单位方向之间按 [alpha] 混合并归一化；接近反向时直接取 [to]。 |

### `HudPointerCursor.kt`

`app/src/main/java/com/spacetraveler/hud/HudPointerCursor.kt`

> 指向光标的一次摆位（米，Stage 坐标）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `HudCursorPlacement` | hud · cursor · placement · 坐标 | 指向光标的一次摆位（米，Stage 坐标）。 |
| 18 | val | `pose` | pose · hud |  |
| 19 | val | `sizeM` | size · hud |  |
| 20 | val | `onTarget` | target · hud |  |
| 46 | fun | `hudCursorPlacement` | hud · cursor · placement · 一条指向换算成 · 多大 | 把一条指向换算成"光标摆在哪、多大"。 |
| 66 | val | `MIN_CURSOR_DISTANCE_M` | min · cursor · distance · 正面朝向没有意义 · hud | 光标与眼睛的最小距离（米）：再近就贴在脸上，正面朝向没有意义。 |

### `HudSnapshot.kt`

`app/src/main/java/com/spacetraveler/hud/HudSnapshot.kt`

> 虚拟信息面板上的一行：一个两字标签 + 一段主读数 + 一段可选次读数。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `HudRow` | hud · row · 一个两字标签 · 一段主读数 · 一段可选次读数 | 虚拟信息面板上的一行：一个两字标签 + 一段主读数 + 一段可选次读数。 |
| 21 | val | `label` | label · hud |  |
| 22 | val | `value` | value · hud |  |
| 23 | val | `note` | note · hud |  |
| 37 | class | `HudPlanetRow` | hud · planet · row · 本系行星 · 面板第 · 设计稿 | 「本系行星」分区的一行（面板第 6 区，设计稿 §5.2）。 |
| 38 | val | `id` | hud |  |
| 39 | val | `name` | name · hud |  |
| 40 | val | `detailText` | detail · text · hud |  |
| 41 | val | `locked` | locked · hud |  |
| 63 | class | `HudSnapshot` | hud · snapshot · 不可变 · 比较 | 面板内容的一份快照（不可变，可比较）。 |
| 64 | val | `title` | title · hud |  |
| 65 | val | `subtitle` | subtitle · hud |  |
| 66 | val | `rows` | rows · hud |  |
| 67 | val | `planetRows` | planet · rows · hud |  |
| 68 | val | `azimuthDegrees` | azimuth · degrees · hud |  |
| 69 | val | `isAlert` | alert · hud |  |
| 78 | fun | `HudSnapshot.readout` | readout · 一行式读数 · 调试指令 · HudSnapshot · hud | 一行式读数（logcat / 调试指令用）。 |
| 138 | fun | `of` | 由飞行遥测 · hud | 由飞行遥测 + 表面接触读数拼出一份面板快照。 |
| 223 | class | `HudPanelExtras` | hud · panel · extras · 遥测快照里没有 | 面板独有的读数：遥测快照里没有、但面板要显示的那些量。 |
| 224 | val | `contactBodyLabel` | contact · body · label · hud |  |
| 225 | val | `contactHalfAngleDegrees` | contact · half · angle · degrees · hud |  |
| 226 | val | `contactAltitudeText` | contact · altitude · text · hud |  |
| 227 | val | `interference` | interference · hud |  |
| 228 | val | `escapeConeAligned` | escape · cone · aligned · hud |  |
| 229 | val | `planetCount` | planet · count · hud |  |
| 230 | val | `lockedOrbitText` | locked · orbit · text · hud |  |
| 231 | val | `systemLabel` | system · label · hud |  |
| 232 | val | `layerChain` | layer · chain · hud |  |
| 233 | val | `planetRows` | planet · rows · hud |  |
| 234 | val | `azimuthDegrees` | azimuth · degrees · hud |  |
| 244 | fun | `HudPanelExtras.differsFrom` | differs · from · 另一个快照相比 · 值得重画面板 · HudPanelExtras · hud | 与另一个快照相比"值得重画面板"吗。 |
| 257 | fun | `HudPanelExtras.quantizedHalfAngle` | quantized · half · angle · HudPanelExtras · hud |  |
| 262 | val | `HALF_ANGLE_QUANTIZATION_STEPS` | half · angle · quantization · steps · 半角量化步长 · 舷窗上远小 · 肉眼看不出差别 · hud | 半角量化步长：0.1°（2K 舷窗上远小于 1 px，肉眼看不出差别）。 |
| 270 | fun | `hudGateReadout` | hud · gate · readout · 面板 · 干扰 · 逃逸锥 | 面板上"干扰 / 逃逸锥"两态的紧凑表示（日志与单测用）。 |
| 282 | fun | `hudTierLabel` | hud · tier · label · 行星系跃迁 | 档位的短标签（面板宽度只有 22°，`行星系跃迁` 这种长名会把整行挤掉）。 |

### `HudDeckContentTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudDeckContentTest.kt`

> 四面板的内容分配与行排版（纯 JVM，可离线单测）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `HudDeckContentTest` | hud · deck · content · test · 离线单测 | 四面板的内容分配与行排版（纯 JVM，可离线单测）。 |
| 19 | fun | `HudDeckContentTest.snapshotWithPlanets` | snapshot · with · planets · 造一份 · 快照 · 锁定 · 颗行星 · 干扰 · HudDeckContentTest · hud | 造一份"什么都有"的快照：锁定 + 3 颗行星 + 干扰。 |

### `HudDeckInputTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudDeckInputTest.kt`

> 中央球抓取 + 视线离开自动收起的状态机锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `HudDeckInputTest` | hud · deck · input · test · 央球抓取 | 中央球抓取 + 视线离开自动收起的状态机锁。 |
| 148 | fun | `HudDeckInputTest.pointerAt` | pointer · 仰角 · HudDeckInputTest · hud | 从眼睛沿给定方位 / 仰角（度）射出的一条指向。 |

### `HudDeckPortalTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudDeckPortalTest.kt`

> "面板从门框竖线里滑进滑出"这条开合动画的锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `HudDeckPortalTest` | hud · deck · portal · test | "面板从门框竖线里滑进滑出"这条开合动画的锁。 |

### `HudDeckSpecTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudDeckSpecTest.kt`

> 四面板布局的几何锁（用户 2026-11-03 拍板的新形态）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `HudDeckSpecTest` | hud · deck · spec · test | 四面板布局的几何锁（用户 2026-11-03 拍板的新形态）。 |
| 27 | fun | `HudDeckSpecTest.slotDirection` | slot · direction · HudDeckSpecTest · hud |  |

### `HudPanelGazeTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudPanelGazeTest.kt`

> 注视几何与两个停留状态机的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `HudPanelGazeTest` | hud · panel · gaze · test | 注视几何与两个停留状态机的单测。 |
| 31 | fun | `HudPanelGazeTest.lookAt` | look · 米偏移 · HudPanelGazeTest · hud | 把视线对准面板局部的一点（米偏移）。 |

### `HudPanelLayoutTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudPanelLayoutTest.kt`

> 面板排版（行 / 滑块 / 行星区）与命中判定的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `HudPanelLayoutTest` | hud · panel · layout · test · 面板排版 · 滑块 · 行星区 | 面板排版（行 / 滑块 / 行星区）与命中判定的单测。 |

### `HudPanelSpecTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudPanelSpecTest.kt`

> 面板摆位与跟随阻尼的单测（2026-11-03 起：**朝向固定、只跟位置**）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `HudPanelSpecTest` | hud · panel · spec · test · 朝向固定、只跟位置 · 朝向固定 · 跟位置 | 面板摆位与跟随阻尼的单测（2026-11-03 起：**朝向固定、只跟位置**）。 |

### `HudSnapshotTest.kt`（测试）

`app/src/test/java/com/spacetraveler/hud/HudSnapshotTest.kt`

> 面板内容成型的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `HudSnapshotTest` | hud · snapshot · test | 面板内容成型的单测。 |
| 25 | fun | `HudSnapshotTest.telemetry` | telemetry · 余字段走默认值 · HudSnapshotTest · hud | 最小可用的遥测快照（其余字段走默认值）。 |

## `lighting`（3 文件 · 19 声明）

### `SystemLightModel.kt`

`app/src/main/java/com/spacetraveler/lighting/SystemLightModel.kt`

> 中央恒星 → 舱内平行光**的换算（纯函数，可脱机单测）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | object | `SystemLightModel` | system · light · model · 央恒星 · 舱内平行光 · 换算 · 纯函数 · 脱机单测 · lighting | 中央恒星 → 舱内平行光**的换算（纯函数，可脱机单测）。 |
| 84 | fun | `SystemLightModel.intensityOf` | intensity · SystemLightModel · lighting | 由中心天体的光度与船到它的距离算出平行光强度。 |
| 99 | fun | `SystemLightModel.colorOf` | color · 光色 · 峰值归一化到 · SystemLightModel · lighting | 中心天体的色温 → 光色（峰值归一化到 1）。 |

### `SystemLightRig.kt`

`app/src/main/java/com/spacetraveler/lighting/SystemLightRig.kt`

> 把**中央恒星**落成 Stage 世界里的一盏平行光（`DirectionalLightComponent`）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 42 | class | `SystemLightRig` | system · light · rig · 中央恒星 · 央恒星 · 落成 · lighting | 把**中央恒星**落成 Stage 世界里的一盏平行光（`DirectionalLightComponent`）。 |
| 43 | val | `content` | content · lighting |  |
| 44 | val | `entity` | entity · lighting |  |
| 45 | val | `light` | light · lighting |  |
| 63 | fun | `SystemLightRig.update` | update · 恒星方向 · 照进房间 · SystemLightRig · lighting | 让光从**恒星方向**照进房间。 |
| 108 | fun | `SystemLightRig.hide` | hide · 关灯 · 强度归零 · SystemLightRig · lighting | 关灯（强度归零）。 |
| 115 | fun | `SystemLightRig.release` | release · SystemLightRig · lighting | Stage 拆除时摘掉实体（幂等）。 |
| 120 | fun | `SystemLightRig.colorChanged` | color · changed · SystemLightRig · lighting |  |
| 141 | fun | `attach` | attach · 世界里建一盏 · 初始关闭 · 平行光 · lighting | 在 Stage 世界里建一盏（初始关闭的）平行光。 |
| 165 | val | `TAG_SYSTEM_LIGHT` | tag · system · light · lighting |  |
| 177 | val | `LIGHT_TRAVEL_LOCAL_AXIS` | light · travel · local · axis · 局部轴 · 平行光 · 照向哪 · 实体 · lighting | 平行光"照向哪"对应的实体**局部轴**。 |
| 180 | val | `DIRECTION_DOT_EPSILON` | direction · dot · epsilon · 方向变化阈值 · lighting | 方向变化阈值：约 0.05°，远小于一个像素的角分辨率。 |
| 183 | val | `INTENSITY_EPSILON` | intensity · epsilon · 强度变化阈值 · lighting | 强度变化阈值：1% 的相对变化看不出来，不必每帧写一次属性。 |
| 186 | val | `COLOR_EPSILON` | color · epsilon · 颜色变化阈值 · 单通道 · lighting | 颜色变化阈值（单通道 0–1）。 |
| 189 | val | `MIN_VISIBLE_INTENSITY` | min · visible · intensity · 没有光 · 引擎里 · lighting | 强度低于它就当作"没有光"：引擎里 0.001 级的光也会参与一次光照计算，但看不出差别。 |

### `SystemLightModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/lighting/SystemLightModelTest.kt`

> [SystemLightModel] 的判据测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `SystemLightModelTest` | system · light · model · test · 判据测试 · lighting | [SystemLightModel] 的判据测试。 |

## `math`（9 文件 · 84 声明）

### `DoubleVec3.kt`

`app/src/main/java/com/spacetraveler/math/DoubleVec3.kt`

> 三维向量（纯 Kotlin，**双精度**）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `DoubleVec3` | double · vec3 · 双精度 · 三维向量 · math | 三维向量（纯 Kotlin，**双精度**）。 |
| 31 | val | `x` | math |  |
| 32 | val | `y` | math |  |
| 33 | val | `z` | math |  |
| 37 | fun | `DoubleVec3.plus` | plus · 逐分量相加 · DoubleVec3 · math | 逐分量相加。 |
| 41 | fun | `DoubleVec3.minus` | minus · 逐分量相减 · 指向 · DoubleVec3 · math | 逐分量相减（`this - other`，结果从 [other] 指向 `this`）。 |
| 45 | fun | `DoubleVec3.times` | times · 数乘 · DoubleVec3 · math | 数乘。 |
| 48 | fun | `DoubleVec3.div` | div · 数除 · 得到 · DoubleVec3 · math | 数除；[divisor] 为 0 时得到 Inf/NaN，调用方需自行保证非零。 |
| 51 | fun | `DoubleVec3.unaryMinus` | unary · minus · 反向向量 · DoubleVec3 · math | 反向向量。 |
| 54 | fun | `DoubleVec3.length` | length · 模长 · DoubleVec3 · math | 模长。 |
| 57 | fun | `DoubleVec3.lengthSquared` | length · squared · 模长平方 · 少一次开方 · DoubleVec3 · math | 模长平方（少一次开方；只比长短时用它）。 |
| 65 | fun | `DoubleVec3.normalized` | normalized · 单位化 · DoubleVec3 · math | 单位化。 |
| 71 | fun | `DoubleVec3.distanceTo` | distance · 距离 · DoubleVec3 · math | 到 [other] 的距离。 |
| 79 | fun | `DoubleVec3.lerp` | lerp · 线性插值 · DoubleVec3 · math | 线性插值；[fraction] = 0 取 `this`，1 取 [to]。 |
| 89 | fun | `DoubleVec3.describe` | describe · 控制小数位 · 默认 · DoubleVec3 · math | 日志用的一行表示；[digits] 控制小数位（默认 3）。 |
| 104 | fun | `dot` | dot · 点积 · math | 点积。 |
| 107 | fun | `cross` | cross · 叉积 · 右手系 · math | 叉积（右手系）。 |
| 119 | fun | `isOrthonormalRightHanded` | orthonormal · right · handed · 正交右手系 · math | 三个基向量是否构成**正交右手系**（单测与运行期断言用）。 |
| 141 | val | `NORMALIZE_EPSILON` | normalize · epsilon · 判零阈值 · math | 判零阈值。 |

### `Icosphere.kt`

`app/src/main/java/com/spacetraveler/math/Icosphere.kt`

> 正二十面体细分球（icosphere）的几何数据。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | object | `Icosphere` | icosphere · 正二十面体细分球 · 几何数据 · math | 正二十面体细分球（icosphere）的几何数据。 |
| 38 | fun | `Icosphere.vertices` | vertices · Icosphere · math | 细分后的顶点（已单位化，可当法线用）。 |
| 45 | fun | `Icosphere.indices` | indices · 扁平化 · 个一组 · Icosphere · math | 细分后的三角形索引（扁平化，每 3 个一组，逆时针朝外）。 |
| 55 | fun | `Icosphere.edgeAngleRad` | edge · angle · rad · 弧度 · 三角形数 · Icosphere · math | 等边三角形的平均边长（**弧度**）：`√(16π / (√3 · 三角形数))`。 |
| 68 | fun | `Icosphere.build` | build · 缓存 · Icosphere · math | 取（并缓存）某个级别的顶点与索引。 |
| 76 | fun | `Icosphere.baseVertices` | base · vertices · 二十面体 · 个基础顶点 · 未单位化 · 标准构造 · 边长 · 接球半径 · Icosphere · math | 二十面体的 12 个基础顶点（未单位化；标准构造，边长 2、外接球半径 √(1+t²)）。 |
| 124 | fun | `Icosphere.icosphere` | icosphere · 逐级细分 · Icosphere · math | 逐级细分：每个三角形切成 4 个，共边中点复用同一顶点。 |
| 132 | fun | `midpoint` | midpoint · math |  |

### `LinearRgb.kt`

`app/src/main/java/com/spacetraveler/math/LinearRgb.kt`

> 线性 RGB 颜色（0..1，**线性**空间，不做 gamma 编码）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `LinearRgb` | linear · rgb · 线性 · 颜色 · 空间 · 编码 · math | 线性 RGB 颜色（0..1，**线性**空间，不做 gamma 编码）。 |
| 18 | val | `red` | red · math |  |
| 19 | val | `green` | green · math |  |
| 20 | val | `blue` | blue · math |  |
| 24 | fun | `LinearRgb.times` | times · 数乘 · 光照 · LinearRgb · math | 数乘（用于光照）。 |
| 28 | fun | `LinearRgb.lerp` | lerp · 线性插值 · LinearRgb · math | 线性插值；[fraction] = 0 取 `this`，1 取 [to]。 |
| 38 | fun | `LinearRgb.clamped` | clamped · 钳到可显示范围 · LinearRgb · math | 钳到可显示范围。 |
| 51 | fun | `LinearRgb.withBrightness` | with · brightness · 保持色相 · 按亮度缩放 · 整体乘 · LinearRgb · math | 按亮度缩放，但**保持色相**：先把三个分量按峰值归一，再整体乘 [level]。 |

### `MutableLinearRgb.kt`

`app/src/main/java/com/spacetraveler/math/MutableLinearRgb.kt`

> 可变**的线性 RGB 容器：逐纹素热循环的输出载体。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `MutableLinearRgb` | mutable · linear · rgb · 线性 · 容器 · math | 可变**的线性 RGB 容器：逐纹素热循环的输出载体。 |
| 23 | val | `red` | red · 红分量 · 线性空间 · math | 红分量（线性空间，0–1） |
| 25 | val | `green` | green · 绿分量 · 线性空间 · math | 绿分量（线性空间，0–1） |
| 27 | val | `blue` | blue · 蓝分量 · 线性空间 · math | 蓝分量（线性空间，0–1） |
| 31 | fun | `MutableLinearRgb.set` | set · 逐分量赋值 · MutableLinearRgb · math | 逐分量赋值。 |
| 38 | fun | `MutableLinearRgb.set` | set · 不可变颜色拷入 · MutableLinearRgb · math | 从不可变颜色拷入（用于把常量色板写进复用实例）。 |
| 45 | fun | `MutableLinearRgb.scale` | scale · 数乘 · 光照 · 纹理调制 · MutableLinearRgb · math | 数乘（用于光照 / 纹理调制）。 |
| 52 | fun | `MutableLinearRgb.clamp` | clamp · 钳到可显示范围 · 同一语义 · MutableLinearRgb · math | 钳到可显示范围（与 [LinearRgb.clamped] 同一语义）。 |
| 59 | fun | `MutableLinearRgb.toLinearRgb` | linear · rgb · 拷成不可变值 · 离开热循环 · MutableLinearRgb · math | 拷成不可变值（离开热循环后才可用）。 |

### `MutableVec3.kt`

`app/src/main/java/com/spacetraveler/math/MutableVec3.kt`

> 可变**三维向量：热循环里"函数要返回三个 double"时的复用载体。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `MutableVec3` | mutable · vec3 · 三维向量 · 热循环里 · math | 可变**三维向量：热循环里"函数要返回三个 double"时的复用载体。 |
| 14 | val | `x` | 分量 · math | X 分量 |
| 16 | val | `y` | 分量 · math | Y 分量 |
| 18 | val | `z` | 分量 · math | Z 分量 |
| 22 | fun | `MutableVec3.set` | set · 逐分量赋值 · MutableVec3 · math | 逐分量赋值。 |
| 29 | fun | `MutableVec3.dot` | dot · 点积 · MutableVec3 · math | 点积（`this · (otherX, otherY, otherZ)`）。 |

### `SeededNoise.kt`

`app/src/main/java/com/spacetraveler/math/SeededNoise.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | object | `SeededNoise` | seeded · noise · 零依赖、纯函数、可复现 · 零依赖 · 纯函数 · 复现 · math | 确定性随机与三维值噪声（**零依赖、纯函数、可复现**）。 |
| 46 | fun | `SeededNoise.mix` | mix · 混淆函数 · 公有领域算法 · SeededNoise · math | splitmix64 的混淆函数（Steele / Lea / Flood 2014，公有领域算法）。 |
| 61 | fun | `SeededNoise.hashToUnit` | hash · unit · 整数格点映射到 · SeededNoise · math | 把整数格点映射到 [0,1)。 |
| 73 | fun | `SeededNoise.latticeValue` | lattice · value · 范围 · SeededNoise · math | 整数格点上的值噪声基元，范围 [−1,1]。 |
| 83 | fun | `SeededNoise.value3` | value3 · 三维值噪声 · 插值曲线 · 一阶导连续 · SeededNoise · math | 三维值噪声：对 8 个格点做三线性插值，插值曲线用 smoothstep（一阶导连续）。 |
| 113 | fun | `SeededNoise.fbm` | fbm · 分形叠加 · 振幅 · SeededNoise · math | 分形叠加（fBm）：每层频率 ×2、振幅 ×0.5。 |
| 128 | fun | `SeededNoise.fbm` | fbm · 标量版本 · 直接收三个分量 · SeededNoise · math | [fbm] 的**标量版本**：直接收三个分量，热循环里不再建 `DoubleVec3`。 |
| 157 | fun | `SeededNoise.ridged` | ridged · 脊状噪声 · 叠加 · SeededNoise · math | 脊状噪声（ridged）：`(1 − \|v\|)²` 叠加，用来造山脊线而不是圆丘。 |
| 170 | fun | `SeededNoise.ridged` | ridged · 标量版本 · SeededNoise · math | [ridged] 的**标量版本**（与向量版同一个表达式）。 |
| 229 | fun | `SeededNoise.bandLimitedFbm` | band · limited · fbm · 带限 · 连续淡出 · SeededNoise · math | 带限 fBm**：每层等权，但按"这层的特征在本帧跨几个纹素"连续淡出。 |
| 280 | fun | `SeededNoise.bandLimitedFbm` | band · limited · fbm · 标量版本 · 权重按 · 特征宽度 · 纹素地距 · SeededNoise · math | [bandLimitedFbm] 的**标量版本**，权重按"特征宽度 / 纹素地距"闭式给出。 |
| 321 | fun | `SeededNoise.resolutionWeight` | resolution · weight · SeededNoise · math | 一层噪声的可分辨权重（0–1）。 |
| 329 | fun | `SeededNoise.smoothstep` | smoothstep · 端点一阶导 · SeededNoise · math | smoothstep：`3t² − 2t³`，端点一阶导为 0，插值结果不会在格点处折出棱。 |
| 332 | fun | `SeededNoise.lerp` | lerp · 线性插值 · SeededNoise · math | 线性插值。 |

### `Vec3.kt`

`app/src/main/java/com/spacetraveler/math/Vec3.kt`

> 三维向量（纯 Kotlin，米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | class | `Vec3` | vec3 · 三维向量 · math | 三维向量（纯 Kotlin，米）。 |
| 27 | val | `x` | math |  |
| 28 | val | `y` | math |  |
| 29 | val | `z` | math |  |
| 33 | fun | `Vec3.plus` | plus · 逐分量相加 · Vec3 · math | 逐分量相加。 |
| 36 | fun | `Vec3.minus` | minus · 逐分量相减 · 指向 · Vec3 · math | 逐分量相减（`this - other`，结果从 [other] 指向 `this`）。 |
| 39 | fun | `Vec3.times` | times · 数乘 · Vec3 · math | 数乘。 |
| 42 | fun | `Vec3.div` | div · 数除 · 不得 · Vec3 · math | 数除；[divisor] 不得为 0（调用方需自行保证，除零会得到 Inf/NaN）。 |
| 45 | fun | `Vec3.unaryMinus` | unary · minus · 反向向量 · Vec3 · math | 反向向量。 |
| 53 | fun | `Vec3.length` | length · 模长 · Vec3 · math | 模长（米）。 |
| 61 | fun | `Vec3.lengthSquared` | length · squared · 少一次开方 · Vec3 · math | 模长的平方，比 [length] 少一次开方：只比较长短时用它。 |
| 70 | fun | `Vec3.normalized` | normalized · 单位化 · Vec3 · math | 单位化。 |
| 76 | fun | `Vec3.distanceTo` | distance · 距离 · Vec3 · math | 到 [other] 的距离（米）。 |
| 79 | fun | `Vec3.describe` | describe · 两位小数 · Vec3 · math | 调试日志用的一行表示（两位小数，米）。 |
| 101 | fun | `dot` | dot · 点积 · math | 点积。 |
| 104 | fun | `cross` | cross · 叉积 · 右手系 · math | 叉积（右手系）。 |
| 119 | val | `NORMALIZE_EPSILON` | normalize · epsilon · 判零阈值 · math | 判零阈值（米）。 |
| 122 | fun | `round2` | round2 · 日志保留两位小数 · math | 日志保留两位小数。 |

### `SeededNoiseScalarTest.kt`（测试）

`app/src/test/java/com/spacetraveler/math/SeededNoiseScalarTest.kt`

> 标量重载与向量重载**必须逐位相同**的事实锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `SeededNoiseScalarTest` | seeded · noise · scalar · test · 必须逐位相同 · 事实锁 · math | 标量重载与向量重载**必须逐位相同**的事实锁。 |

### `Vec3Test.kt`（测试）

`app/src/test/java/com/spacetraveler/math/Vec3Test.kt`

> [Vec3] 的基础运算测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `Vec3Test` | vec3 · test · 基础运算测试 · math | [Vec3] 的基础运算测试。 |

## `navigation`（33 文件 · 297 声明）

### `FlightTelemetry.kt`

`app/src/main/java/com/spacetraveler/navigation/FlightTelemetry.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 65 | class | `FlightTelemetry` | flight · telemetry · 一份快照 · 驾驶 · navigation | 驾驶 HUD 的**一份快照**（已格式化好，界面只负责画）。 |
| 66 | val | `speedKmPerSecond` | speed · per · second · navigation |  |
| 67 | val | `forwardSpeedKmPerSecond` | forward · speed · per · second · navigation |  |
| 68 | val | `throttle` | throttle · navigation |  |
| 69 | val | `throttleLeverPosition` | throttle · lever · position · navigation |  |
| 70 | val | `tier` | tier · navigation |  |
| 71 | val | `odometerMeters` | odometer · meters · navigation |  |
| 72 | val | `targetDescription` | target · description · navigation |  |
| 73 | val | `isStationary` | stationary · navigation |  |
| 74 | val | `warpPhase` | warp · phase · navigation |  |
| 75 | val | `warpTargetName` | warp · target · name · navigation |  |
| 76 | val | `warpTargetKind` | warp · target · kind · navigation |  |
| 77 | val | `warpDistanceText` | warp · distance · text · navigation |  |
| 78 | val | `warpAngleDegrees` | warp · angle · degrees · navigation |  |
| 79 | val | `warpChargeProgress` | warp · charge · progress · navigation |  |
| 80 | val | `warpCountdownSeconds` | warp · countdown · seconds · navigation |  |
| 81 | val | `warpStatusText` | warp · status · text · navigation |  |
| 82 | val | `locationText` | location · text · navigation |  |
| 83 | val | `locationChain` | location · chain · navigation |  |
| 84 | val | `overdriveHoldFraction` | overdrive · hold · fraction · navigation |  |
| 85 | val | `arrivalHeadline` | arrival · headline · navigation |  |
| 86 | val | `arrivalMemberLines` | arrival · member · lines · navigation |  |
| 87 | val | `headingCandidateName` | heading · candidate · name · navigation |  |
| 88 | val | `headingCandidateKind` | heading · candidate · kind · navigation |  |
| 89 | val | `headingCandidateDistanceText` | heading · candidate · distance · text · navigation |  |
| 90 | val | `canLockHeadingCandidate` | can · lock · heading · candidate · navigation |  |
| 91 | val | `isHeadingCandidateLocked` | heading · candidate · locked · navigation |  |
| 247 | fun | `buildFlightTelemetry` | build · flight · telemetry · 飞行状态生成 · 快照 · navigation | 从飞行状态生成 HUD 快照。 |
| 305 | fun | `warpStatusTextOf` | warp · status · text · navigation | 跃迁状态那一行：直接交给 [WarpTransit.statusText]。 |
| 317 | fun | `bodyLinesOf` | body · lines · 一行一颗 · navigation | 抵达系统里各行星的短描述，一行一颗。 |
| 337 | fun | `formatWarpDistance` | format · warp · distance · 距离文本 · 百万 · navigation | 距离文本：`1.2 千 ly` / `3.4 百万 ly` / `1.1 亿 ly`。 |
| 353 | fun | `targetDistanceTextOf` | target · distance · text · 目标 · 一格 · 距离 · 文本 · navigation | 目标在 HUD 上那一格"距离"文本：结构目标给光年，星体给 AU。 |

### `LocationChain.kt`

`app/src/main/java/com/spacetraveler/navigation/LocationChain.kt`

> 驾驶台顶部那条"我在哪"的**四级链条**：星系团 / 星系 / 行星系 / 星体。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 36 | class | `LocationChain` | location · chain · 四级链条 · 星系团 · 星系 · 行星系 · 星体 · navigation | 驾驶台顶部那条"我在哪"的**四级链条**：星系团 / 星系 / 行星系 / 星体。 |
| 37 | val | `clusterName` | cluster · name · navigation |  |
| 38 | val | `galaxyName` | galaxy · name · navigation |  |
| 39 | val | `planetarySystemName` | planetary · system · name · navigation |  |
| 40 | val | `bodyName` | body · name · navigation |  |
| 96 | fun | `locationChainOf` | location · chain · 名字表 · 拼出四级链条 · navigation | 由"所在层级 + id→名字表 + 已抵达的行星系"拼出四级链条。 |

### `NavigationList.kt`

`app/src/main/java/com/spacetraveler/navigation/NavigationList.kt`

> 平板「导航」应用里的一行天体（已格式化，界面只负责画）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `NavigationBodyRow` | navigation · body · row · 平板 · 导航 | 平板「导航」应用里的一行天体（已格式化，界面只负责画）。 |
| 23 | val | `id` | navigation |  |
| 24 | val | `name` | name · navigation |  |
| 25 | val | `kindLabel` | kind · label · navigation |  |
| 26 | val | `detailText` | detail · text · navigation |  |
| 27 | val | `locked` | locked · navigation |  |
| 43 | fun | `navigationBodyRows` | navigation · body · rows | 把"本系可锁定的星体表"摊成导航页的行。 |
| 63 | fun | `navigationLockReadout` | navigation · lock · readout · 导航页顶部 | 导航页顶部"当前锁定"那一格的一句话读数。 |
| 89 | fun | `hudPlanetRows` | hud · planet · rows · 面板第 · 本系行星 · 挑行星 · 锁定优先 · 余按轨道由近到远 · navigation | 面板第 6 区「本系行星」的行：只挑行星，锁定优先、其余按轨道由近到远。 |
| 113 | val | `HUD_PLANET_ROW_LIMIT` | hud · planet · row · limit · 面板 · 本系行星 · 大行数 · 同一个数 · navigation | 面板「本系行星」的最大行数；与 `HudPanelSpec.MAX_PLANET_ROWS` 同一个数。 |

### `OrbitRingRefresh.kt`

`app/src/main/java/com/spacetraveler/navigation/OrbitRingRefresh.kt`

> 轨道线**要不要重建**的唯一判据：船位动了多少 + 锁定换了没有。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `OrbitRingRefreshGate` | orbit · ring · refresh · gate · 要不要重建 · 轨道线 · 唯一判据 · navigation | 轨道线**要不要重建**的唯一判据：船位动了多少 + 锁定换了没有。 |
| 31 | val | `toleranceFraction` | tolerance · fraction · navigation |  |
| 56 | fun | `OrbitRingRefreshGate.shouldRefresh` | should · refresh · 顺带记账 · OrbitRingRefreshGate · navigation | 判断这一帧要不要重建轨道线；判"要"时顺带记账。 |
| 74 | fun | `OrbitRingRefreshGate.markDrawn` | mark · drawn · 直接记账 · 不判定 · 开局摆位 · 不经过 · OrbitRingRefreshGate · navigation | 直接记账（不判定）：调用方自己刚把一组线烘进网格时用 * （开局摆位、到站预装这类"不经过 [shouldRefres… |
| 87 | fun | `OrbitRingRefreshGate.reset` | reset · 清账 · 一次判定必然重建 · OrbitRingRefreshGate · navigation | 清账：下一次判定必然重建。 |
| 102 | fun | `eyeMovedAu` | eye · moved · navigation | 两次船位之间的直线距离（AU）。 |
| 116 | val | `ORBIT_RING_MOVE_TOLERANCE_FRACTION` | orbit · ring · move · tolerance · fraction · 视角变化约 · 舷窗上约 · navigation | 相对位移容差：0.05%（视角变化约 0.03°，2K 舷窗上约 1 px）。 |
| 123 | val | `MIN_MOVE_AU` | min · move · navigation | 绝对位移下限（AU）：1 万 5 千 km。 |

### `SkyFlightRig.kt`

`app/src/main/java/com/spacetraveler/navigation/SkyFlightRig.kt`

> 把**飞行姿态**接到**窗外天球**上的唯一转换处。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 54 | class | `SkyFlightRig` | sky · flight · rig · 飞行姿态 · 窗外天球 · 接到 · 唯一转换处 · navigation | 把**飞行姿态**接到**窗外天球**上的唯一转换处。 |
| 66 | fun | `SkyFlightRig.apply` | apply · 一次飞行状态 · SkyFlightRig · navigation | 应用一次飞行状态。 |
| 99 | fun | `SkyFlightRig.reapply` | reapply · SkyFlightRig · navigation | 新建的宇宙世界要立刻对上当前姿态。 |
| 122 | fun | `skyRotation` | sky · rotation · navigation | 由飞行状态算出窗外天球在 Stage 里的朝向：`R · S`（ADR-0015 §2.2）。 |
| 137 | fun | `shakeRotation` | shake · rotation · 抖动偏移 · navigation | 抖动偏移（度）→ 船体坐标系里的一个小旋转。 |
| 163 | fun | `initialModelAttitude` | initial · model · attitude · 模型姿态 · 开局 · 单位四元数 · 水平正放 · 船头朝 · navigation | 开局**模型姿态** `Δ₀`：单位四元数 = 水平正放、船头朝 Stage 的 −Z。 |
| 176 | fun | `initialShipAttitude` | initial · ship · attitude · 船在天球里的姿态 · 开局 · 银纬 · navigation | 开局**船在天球里的姿态** `A₀`：船头对准银心（银纬 −3°）。 |
| 184 | fun | `galacticAimAttitude` | galactic · aim · attitude · 姿态 · 银纬 · navigation | "船头对准银心"的姿态（银纬 −3°，让银河带横穿视野而不是糊满）。 |
| 197 | fun | `toSdkQuat` | sdk · quat · 本项目四元数 · 四元数 · navigation | 本项目四元数 → SDK 四元数。 |
| 206 | fun | `closeEnoughTo` | close · enough · navigation | 两个姿态是否几乎相同。 |
| 218 | val | `TAG_SKY_FLIGHT` | tag · sky · flight · navigation |  |
| 221 | val | `GALACTIC_AIM_LATITUDE_DEG` | galactic · aim · latitude · deg · 银道面正 · 负值偏南 · navigation | 对准时的银纬（度）：0 是银道面正中，负值偏南（避免核心糊满整个视野）。 |
| 224 | fun | `logSkyFlight` | log · sky · flight · 日志 · 天球旋转打成一行 · navigation | 日志用：把天球旋转打成一行（只在首帧与姿态大改时打，避免每帧刷屏）。 |

### `SkyProfile.kt`

`app/src/main/java/com/spacetraveler/navigation/SkyProfile.kt`

> 窗外那片天属于**哪一档剖面**，以及这一档该开哪些层。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 33 | class | `SkyProfile` | sky · profile · 哪一档剖面 · navigation | 窗外那片天属于**哪一档剖面**，以及这一档该开哪些层。 |
| 35 | val | `label` | label · 文一档名 · 直接进日志 · 致谢面板 · navigation | 中文一档名，直接进日志与（将来的）致谢面板，不在这里再做翻译。 |
| 41 | val | `usesPhotoBackdrop` | uses · photo · backdrop · 盘面 · 尘埃带 · navigation | 是否显示那张银河全景照片（盘面 + 尘埃带）。 |
| 49 | val | `usesStarCatalog` | uses · star · catalog · 显示 · 星点 · 晕圈两层 · navigation | 是否显示 HYG 星点 / 晕圈两层。 |
| 56 | val | `usesDeepSky` | uses · deep · sky · 显示 · 深空层 · navigation | 是否显示 OpenNGC 深空层。 |
| 64 | val | `deepSkyBrightnessScale` | deep · sky · brightness · scale · navigation | 深空天体层的亮度倍数（1.0 = 星表原来的显示强度）。 |
| 70 | val | `usesProceduralBackdrop` | uses · procedural · backdrop · 现场生成 · 待一张 · 天图 · navigation | 是否等待一张**现场生成**的天图（[PROCEDURAL]）。 |
| 117 | val | `VOID_DEEP_SKY_BRIGHTNESS_SCALE` | void · deep · sky · brightness · scale · navigation | 虚空档的深空亮度倍数。 |
| 132 | fun | `skyProfileOf` | sky · profile · navigation | 由飞船所在层级选剖面。 |

### `SolarSystemOpening.kt`

`app/src/main/java/com/spacetraveler/navigation/SolarSystemOpening.kt`

> 开局位置**：太阳系里、所有行星轨道圆的外侧，并且离开黄道面。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | object | `SolarSystemOpening` | solar · system · opening · 开局位置 · 太阳系里 · 离开黄道面 · navigation | 开局位置**：太阳系里、所有行星轨道圆的外侧，并且离开黄道面。 |
| 85 | fun | `SolarSystemOpening.headline` | headline · 开局落点行 · SolarSystemOpening · navigation | 开局落点行：给「已抵达」面板与日志用的一行摘要。 |
| 90 | fun | `SolarSystemOpening.distanceToEarthAu` | distance · earth · SolarSystemOpening · navigation | 船到地球的距离（AU）。 |
| 93 | fun | `SolarSystemOpening.distanceToStarAu` | distance · star · SolarSystemOpening · navigation | 船到太阳的距离（AU）。 |
| 96 | fun | `SolarSystemOpening.earthLocalAu` | earth · local · 黄道面 · SolarSystemOpening · navigation | 地球在系内局部坐标里的中心（AU，黄道面 y = 0）。 |
| 103 | fun | `SolarSystemOpening.earthAzimuthRadians` | earth · azimuth · radians · 弧度 · 同一套哈希 · SolarSystemOpening · navigation | 地球的方位角（弧度）：与 `SystemSkyFromCruise` 同一套哈希。 |
| 110 | fun | `SolarSystemOpening.computeCruise` | compute · cruise · SolarSystemOpening · navigation |  |
| 117 | fun | `SolarSystemOpening.computeViewDirectionToStar` | compute · view · direction · star · SolarSystemOpening · navigation |  |
| 128 | fun | `SolarSystemOpening.computeEarthDirection` | compute · earth · direction · SolarSystemOpening · navigation |  |
| 141 | fun | `SolarSystemOpening.distanceBetween` | distance · between · 两点直线距离 · 非有限输入返回 · SolarSystemOpening · navigation | 两点直线距离（AU）；非有限输入返回 0（开局摆位的退化保护）。 |

### `StarDustAperture.kt`

`app/src/main/java/com/spacetraveler/navigation/StarDustAperture.kt`

> 一扇舷窗对**当前眼睛**张开的孔径视锥（Stage 坐标，米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 40 | class | `StarDustAperture` | star · dust · aperture · 当前眼睛 · 一扇舷窗 · 坐标 · navigation | 一扇舷窗对**当前眼睛**张开的孔径视锥（Stage 坐标，米）。 |
| 41 | val | `eyeStageM` | eye · stage · navigation |  |
| 42 | val | `window` | window · navigation |  |
| 43 | val | `maxRadiusM` | max · radius · navigation |  |
| 101 | fun | `StarDustAperture.depthBandM` | depth · band · 玻璃外深度区间 · 某条 · 孔径 · 射线上允许 · 近深 · 远深 · StarDustAperture · navigation | 某条"眼→孔径"射线上允许的**玻璃外深度区间** `[近深, 远深]`（米）。 |
| 124 | fun | `StarDustAperture.containsStage` | contains · stage · 可见视锥 · 见视锥 · StarDustAperture · navigation | 一个 Stage 点是否落在这扇窗的**可见视锥**里。 |
| 162 | fun | `StarDustAperture.sampleStagePoint` | sample · stage · point · 供粒子重生 · StarDustAperture · navigation | 在视锥内均匀取一个点（米，Stage），供粒子重生用。 |
| 190 | fun | `StarDustAperture.pointAlong` | point · along · 窗面上某点 · 射线 · 按分位取一个 · StarDustAperture · navigation | 沿"眼→窗面上某点"的射线，按分位取一个 Stage 点。 |
| 210 | fun | `starDustApertureOf` | star · dust · aperture · 便宜 · 一次立体角 · 一次预算 · navigation | 由窗面基底与眼睛位置构造孔径（便宜：一次立体角 + 一次预算）。 |
| 222 | fun | `starDustSolidAngle` | star · dust · solid · angle · 球面度 · 正数 · navigation | 窗面矩形对眼睛张开的立体角（球面度，恒为 0 或正数）。 |
| 260 | fun | `triangleSolidAngle` | triangle · solid · angle · 带符号 · 立体角 · 球面度 · navigation | 一个三角形对一点的**带符号**立体角（球面度）。 |
| 294 | fun | `starDustStreakBudget` | star · dust · streak · budget · 立体角 · 光条预算 · navigation | 立体角 → 光条预算（条）。 |
| 307 | val | `STAR_DUST_STREAK_DENSITY_PER_SR` | star · dust · streak · density · per · navigation | 每立体角的光条数（条/sr）。 |
| 316 | val | `STAR_DUST_MIN_STREAKS_PER_WINDOW` | star · dust · min · streaks · per · window · 单窗光条下限 · navigation | 单窗光条下限（条）。 |
| 324 | val | `STAR_DUST_APERTURE_DEPTH_M` | star · dust · aperture · depth · navigation | 视锥在玻璃之外延伸的深度（米）。 |
| 355 | val | `STAR_DUST_APERTURE_MAX_RADIUS_M` | star · dust · aperture · max · radius · 最远半径 · 星尘离眼睛 · 远半径 · navigation | 星尘离眼睛的**最远半径**（米）。 |
| 363 | val | `STAR_DUST_MIN_BAND_DEPTH_M` | star · dust · min · band · depth · 最小厚度 · 玻璃外深度区间 · 小厚度 · navigation | 玻璃外深度区间的**最小厚度**（米）。 |
| 371 | val | `STAR_DUST_MIN_RAY_COS` | star · dust · min · ray · cos · navigation | 射线与窗外方向点积的下限。 |
| 379 | val | `STAR_DUST_GLASS_GUARD_M` | star · dust · glass · guard · 最小护带 · 玻璃外深度 · 小护带 · navigation | 玻璃外深度的**最小护带**（米）。 |
| 382 | val | `STAR_DUST_DISTANCE_EPSILON_M` | star · dust · distance · epsilon · 距离判零 · navigation | 距离判零用（米）：小于它的点在方向归一化时会放大误差。 |
| 386 | val | `STAR_DUST_SAMPLE_ATTEMPTS` | star · dust · sample · attempts · navigation | 重生取点的最大重试次数：极端斜视时孔径边缘的方向可能没有可用体积。 |
| 394 | val | `STAR_DUST_APERTURE_MARGIN` | star · dust · aperture · margin · 视锥横向外扩系数 · navigation | 视锥横向外扩系数。 |
| 401 | val | `STAR_DUST_APERTURE_MIN_PLANE_DEPTH_M` | star · dust · aperture · min · plane · depth · navigation | 眼到窗面的最小深度（米）：低于它就按它算，避免比例因子爆掉。 |

### `StarDustField.kt`

`app/src/main/java/com/spacetraveler/navigation/StarDustField.kt`

> 船外近处尘埃的**宇宙（Stage）坐标**相对运动模型（P1，2026-11-05）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 49 | class | `StarDustField` | star · dust · field · 宇宙（Stage）坐标 · 船外近处尘埃 · 宇宙 · 坐标 · navigation | 船外近处尘埃的**宇宙（Stage）坐标**相对运动模型（P1，2026-11-05）。 |
| 50 | val | `particleCount` | particle · count · navigation |  |
| 127 | fun | `StarDustField.levelHistogram` | level · histogram · StarDustField · navigation | 最近一次重烘的长度档直方图（1 档 → 下标 0）。 |
| 130 | fun | `StarDustField.velocityStageField` | velocity · stage · field · 本帧视觉流速 · 逐窗残余平移 · StarDustField · navigation | 本帧视觉流速（Stage，米/秒）；逐窗残余平移用。 |
| 133 | fun | `StarDustField.angularStageField` | angular · stage · field · 本帧角速度 · 逐窗残余转动 · StarDustField · navigation | 本帧角速度（Stage，rad/s）；逐窗残余转动用。 |
| 138 | fun | `StarDustField.streaks` | streaks · 光条 · 尚未烘过 · 单位窗 · 烘一份 · StarDustField · navigation | 调试读最近一次 [bakeForWindow] 的光条；尚未烘过时对「单位窗」烘一份。 |
| 175 | fun | `StarDustField.advance` | advance · 推进一帧 · 里积分粒子 · 新亮度 · StarDustField · navigation | 推进一帧：在 Stage 里积分粒子、更新亮度、重算各窗孔径的预算。 |
| 226 | fun | `StarDustField.applyApertures` | apply · apertures · StarDustField · navigation | 换上本帧的孔径视锥，并重算实际参与积分的粒子数。 |
| 248 | fun | `StarDustField.bakeForWindow` | bake · for · window · 一扇窗 · 烘光条 · 孔径视锥裁剪 · 线段 · StarDustField · navigation | 为**一扇窗**烘光条：孔径视锥裁剪 → Stage（相对窗心）线段。 |
| 260 | fun | `StarDustField.bakeForWindow` | bake · for · window · 一扇窗 · 烘光条 · 孔径视锥裁剪 · 线段 · StarDustField · navigation | 为**一扇窗**烘光条：孔径视锥裁剪 → Stage（相对窗心）线段。 |
| 269 | fun | `StarDustField.integrate` | integrate · StarDustField · navigation |  |
| 286 | fun | `StarDustField.motionAt` | motion · StarDustField · navigation |  |
| 301 | fun | `StarDustField.isInsideAperture` | inside · aperture · 至少一扇 · 窗看得见 · StarDustField · navigation | 该 Stage 点是否还被**至少一扇**窗看得见。 |
| 322 | fun | `StarDustField.respawn` | respawn · 按预算权重抽一扇窗，再在该窗视锥内均匀取点 · 重生一颗粒子 · StarDustField · navigation | 重生一颗粒子：**按预算权重抽一扇窗，再在该窗视锥内均匀取点**。 |
| 342 | fun | `StarDustField.pickAperture` | pick · aperture · 选一扇窗重生 · StarDustField · navigation | 按各窗预算做加权抽样，选一扇窗重生。 |
| 353 | fun | `StarDustField.buildWindowStreaks` | build · window · streaks · StarDustField · navigation |  |
| 422 | fun | `StarDustField.lengthBeforeGlass` | length · before · glass · StarDustField · navigation | 沿拖尾反方向最多多长才不穿过玻璃平面（米，Stage 相对窗心）。 |
| 445 | class | `StarDustFrame` | star · dust · frame · Stage 轴向 · 轴向 · navigation | 一段星尘场的当前状态，给渲染层摆实体用（**Stage 轴向**）。 |
| 446 | val | `flowDirectionLocal` | flow · direction · local · navigation |  |
| 447 | val | `residualRotation` | residual · rotation · navigation |  |
| 448 | val | `residualTravelM` | residual · travel · navigation |  |
| 449 | val | `intensity` | intensity · navigation |  |
| 462 | fun | `starDustRelativeVelocity` | star · dust · relative · velocity · navigation | 刚体相对速度场：`v_rel(p) = −(v + ω × p)`。 |
| 473 | fun | `starDustRelativeVelocity` | star · dust · relative · velocity · 兼容旧调 · 窗局部位置 · 先合成 · 求场 · navigation | 兼容旧调用：窗局部位置 + 窗心相对锚点偏移 → 先合成 `p` 再求场。 |
| 492 | val | `WORLD_PARTICLE_COUNT` | world · particle · count · 粒子容量 · navigation | 粒子容量（**不是**每窗条数，也不是实际参与积分的数量）。 |
| 495 | val | `MAX_STREAKS_PER_WINDOW` | max · streaks · per · window · 单窗网格光条上限 · 顶点 · 预算不变 · navigation | 单窗网格光条上限（160 × 4 = 640 顶点，预算不变）。 |
| 504 | val | `STAR_DUST_PARTICLE_OVERPROVISION` | star · dust · particle · overprovision · 粒子数相 · 过采样倍数 · navigation | 粒子数相对「各窗预算之和」的过采样倍数。 |
| 512 | val | `DEBUG_UNIT_WINDOW_ID` | debug · unit · window · 兜底 · 单位窗 · navigation | [StarDustField.streaks] 兜底用的"单位窗" id。 |
| 514 | val | `DEFAULT_SEED` | default · seed · navigation |  |
| 517 | val | `STAR_DUST_NEAR_DEPTH_M` | star · dust · near · depth · 玻璃近深 · navigation | 玻璃近深（米）：窗心沿窗外方向小于它的点视为在玻璃内侧。 |
| 526 | val | `STAR_DUST_SNAPSHOT_INTERVAL_SECONDS` | star · dust · snapshot · interval · seconds · 最早 · 单窗重烘 · 间隔 · navigation | 单窗重烘的**最早**间隔（秒）。 |
| 539 | val | `STAR_DUST_PERIPHERAL_INTERVAL_SECONDS` | star · dust · peripheral · interval · seconds · 周窗 · navigation | 外周窗**（B 档，注视区外的活跃窗）单窗重烘的最早间隔（秒）。 |
| 541 | val | `VISUAL_RATE_MAX` | visual · rate · max · navigation |  |
| 542 | val | `VISUAL_RATE_MIN` | visual · rate · min · navigation |  |
| 543 | val | `ENERGY_REFERENCE_LENGTH_M` | energy · reference · length · navigation |  |
| 544 | val | `ENERGY_MIN_FACTOR` | energy · min · factor · navigation |  |
| 545 | val | `EYE_FADE_NEAR_M` | eye · fade · near · navigation |  |
| 546 | val | `MOVING_SPEED_NORMALIZED` | moving · speed · normalized · navigation |  |
| 547 | val | `SPEED_EPSILON_KM_PER_SECOND` | speed · epsilon · per · second · navigation |  |
| 548 | val | `MOTION_EPSILON_METERS_PER_SECOND` | motion · epsilon · meters · per · second · navigation |  |
| 549 | val | `ANGULAR_EPSILON_RAD_PER_SECOND` | angular · epsilon · rad · per · second · navigation |  |
| 550 | val | `ACTIVITY_DEADBAND` | activity · deadband · navigation |  |
| 551 | val | `INTENSITY_FADE_SECONDS` | intensity · fade · seconds · navigation |  |
| 552 | val | `INTENSITY_BASE` | intensity · base · navigation |  |
| 553 | val | `INTENSITY_PER_ACTIVITY` | intensity · per · activity · navigation |  |
| 555 | fun | `streakEnergy` | streak · energy · navigation |  |
| 561 | fun | `nextIntensity` | next · intensity · navigation |  |

### `StarDustLengthTable.kt`

`app/src/main/java/com/spacetraveler/navigation/StarDustLengthTable.kt`

> 星尘拖尾长度阶梯表：把「速度档 + 档内速度」映射成 **5 档离散长度**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 71 | object | `StarDustLengthTable` | star · dust · length · table · 5 档离散长度 · 速度档 · 档内速度 · 映射成 · 档离散长度 · navigation | 星尘拖尾长度阶梯表：把「速度档 + 档内速度」映射成 **5 档离散长度**。 |
| 116 | fun | `StarDustLengthTable.tierIndex` | tier · index · 档位序号 · 长度阶梯 · StarDustLengthTable · navigation | 档位序号（长度阶梯用）。 |
| 132 | fun | `StarDustLengthTable.lengthMeters` | length · meters · 某一档速度 · StarDustLengthTable · navigation | 某一档速度、某一个长度档对应的拖尾长度（米）。 |
| 139 | fun | `StarDustLengthTable.maxLengthMeters` | max · length · meters · StarDustLengthTable · navigation | 该档位可能出现的最长拖尾（米），即 5 档的长度。 |
| 158 | fun | `StarDustLengthTable.speedFraction` | speed · fraction · 速度比例 · 走到 · StarDustLengthTable · navigation | 档内**速度比例 `0..1`：滑块从本档零速点到顶速时，它从 0 走到 1。 |
| 177 | fun | `StarDustLengthTable.levelWeights` | level · weights · 档内运动量 · StarDustLengthTable · navigation | 五个长度档的出现概率（`motion` = 档内运动量 `0..1`）。 |
| 203 | fun | `StarDustLengthTable.cumulativeWeights` | cumulative · weights · 累计概率 · 长度 · 分位 · 长度档 · StarDustLengthTable · navigation | 累计概率（长度 `LEVEL_COUNT`），给"分位 → 长度档"用。 |
| 222 | fun | `StarDustLengthTable.levelOfQuantile` | level · quantile · 按分位取长度档 · 分层抽样 · StarDustLengthTable · navigation | 按分位取长度档（分层抽样）。 |

### `StarDustRig.kt`

`app/src/main/java/com/spacetraveler/navigation/StarDustRig.kt`

> 一扇窗的尘埃坐标系（Stage 坐标）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `StarDustWindowFrame` | star · dust · window · frame · 坐标 · navigation | 一扇窗的尘埃坐标系（Stage 坐标）。 |
| 30 | val | `windowId` | window · navigation |  |
| 31 | val | `centerStageM` | center · stage · navigation |  |
| 32 | val | `rightAxis` | right · axis · navigation |  |
| 33 | val | `upAxis` | axis · navigation |  |
| 34 | val | `outwardAxis` | outward · axis · navigation |  |
| 35 | val | `rotation` | rotation · navigation |  |
| 36 | val | `apertureHalfWidthM` | aperture · half · width · navigation |  |
| 37 | val | `apertureHalfHeightM` | aperture · half · height · navigation |  |
| 81 | class | `StarDustRig` | star · dust · rig · 一份 · 多窗星尘驱动器 · navigation | 多窗星尘驱动器（P1）：**一份** Stage 场 + 每窗裁剪烘网格。 |
| 155 | fun | `StarDustRig.bakeCountOf` | bake · count · 调试读数 · 标越界返回 · StarDustRig · navigation | 某扇窗累计重烘次数（调试读数用；下标越界返回 0）。 |
| 175 | fun | `StarDustRig.advance` | advance · 推进一帧 · 返回摆位状态 · StarDustRig · navigation | 推进一帧（**不**返回摆位状态）。 |
| 243 | fun | `StarDustRig.framesNow` | frames · now · 该窗上次重烘 · 逐窗摆位状态 · StarDustRig · navigation | 逐窗摆位状态：自**该窗上次重烘**以来的残余刚体运动。 |
| 274 | fun | `StarDustRig.residualTravelRawStage` | residual · travel · raw · stage · 原始残余平移 · StarDustRig · navigation | 原始残余平移（Stage，米）：`(v + ω × offset) × −Δt`。 |
| 295 | fun | `StarDustRig.apertureResidualPressure` | aperture · residual · pressure · 残余平移 · 孔径压力 · 取大者 · StarDustRig · navigation | 残余平移的"孔径压力"：窗面内两个方向的位移各占孔径预算的比例，取大者。 |
| 327 | fun | `StarDustRig.clampResidualTravelToAperture` | clamp · residual · travel · aperture · 兜底层 · 方案 · StarDustRig · navigation | 把残余平移限幅到孔径预算以内（BUG-0055 的 A 方案，**兜底层**）。 |
| 349 | fun | `StarDustRig.bakeDiagnostics` | bake · diagnostics · 调试 · 解释 · StarDustRig · navigation | 调试：解释"这一帧为什么没烘 / 烘了谁"。 |
| 378 | fun | `StarDustRig.takeBake` | take · bake · StarDustRig · navigation | 取一扇该重烘的窗（每帧最多一扇）。 |
| 407 | fun | `StarDustRig.bakeWindowAt` | bake · window · 真正烘一扇窗 · 清脏标记 · 推进轮转游标 · 累计计数 · StarDustRig · navigation | 真正烘一扇窗：清时钟、清脏标记、推进轮转游标、累计计数。 |
| 429 | fun | `StarDustRig.pickApertureOvertravelWindow` | pick · aperture · overtravel · window · 残余位移已经顶到孔径上限 · 挑一扇 · 方案 · StarDustRig · navigation | 挑一扇**残余位移已经顶到孔径上限**的窗（BUG-0055 的 B 方案）。 |
| 454 | fun | `StarDustRig.pickForcedWindow` | pick · forced · window · 挑一扇 · 变化 · StarDustRig · navigation | 挑一扇被 [markAllWindowsDirty] 标脏的窗（含静止时也要烘的 `Δ` 变化）。 |
| 468 | fun | `StarDustRig.streaksOf` | streaks · 窗刚吸附 · 没有网格 · StarDustRig · navigation | 强制为某扇窗烘一份几何（窗刚吸附 / 还没有网格时用）。 |
| 485 | fun | `StarDustRig.peekStreaksOf` | peek · streaks · 试算 · 不动重烘时钟与脏标记 · 调试 · StarDustRig · navigation | 调试：按当前粒子位置**试算**该窗光条，但**不动重烘时钟与脏标记**。 |
| 491 | fun | `StarDustRig.apertureAt` | aperture · 尚未 · StarDustRig · navigation | 该窗本帧的孔径视锥；尚未 [advance] 过时按眼在锚点构造一份兜底。 |
| 503 | fun | `StarDustRig.markAllWindowsDirty` | mark · all · windows · dirty · 排队重烘 · 避免顶点预算爆掉 · StarDustRig · navigation | 把所有窗标脏，排队重烘（每帧仍最多一扇，避免顶点预算爆掉）。 |
| 510 | fun | `StarDustRig.flowDirectionOf` | flow · direction · StarDustRig · navigation |  |
| 520 | fun | `StarDustRig.residualRotationOf` | residual · rotation · StarDustRig · navigation | 某扇窗当前的残余转动（Stage）。 |
| 530 | fun | `StarDustRig.levelHistogramOf` | level · histogram · StarDustRig · navigation |  |
| 537 | fun | `StarDustRig.peakActivity` | peak · activity · StarDustRig · navigation |  |
| 539 | fun | `StarDustRig.peakIntensity` | peak · intensity · StarDustRig · navigation |  |
| 542 | fun | `StarDustRig.hasForcedBakePending` | has · forced · bake · pending · 仍有脏窗未烘完 · 单测 · 日志 · StarDustRig · navigation | 是否仍有脏窗未烘完（单测 / 日志用）。 |
| 563 | fun | `StarDustRig.syncWindowTracking` | sync · window · tracking · 按 id 重排，不按下标 · 逐窗状态 · 重排 · 不按下标 · StarDustRig · navigation | 让逐窗状态与 [windows] 的窗集合对齐（**按 id 重排，不按下标**）。 |
| 604 | fun | `StarDustRig.applyDormantWindowFlags` | apply · dormant · window · flags · 立刻标脏 · 写入逐窗休眠标记 · StarDustRig · navigation | 写入逐窗休眠标记；从休眠醒来时**立刻标脏**。 |
| 628 | fun | `StarDustRig.applyPeripheralWindowFlags` | apply · peripheral · window · flags · 写入逐窗外周标记 · StarDustRig · navigation | 写入逐窗外周标记（B 档）。 |
| 642 | fun | `StarDustRig.windowsPoseChanged` | windows · pose · changed · 窗心 · 窗外法线 · StarDustRig · navigation | 窗心、窗外法线、孔径半尺寸或眼睛位置是否相对上一帧变了。 |
| 675 | fun | `residualRotationStage` | residual · rotation · stage · 残余转动 · 反转 · 角度按 · navigation | 残余转动（Stage）：绕 `ω̂` 反转 `−\|ω\|·Δt`，角度按 [RESIDUAL_MAX_ROTATION_… |
| 695 | fun | `formatTenths` | format · tenths · 调试 · 秒数 · 固定 · navigation | 调试用：把秒数 / 比例格式化成三位小数（固定 3 位，便于日志里对齐比较）。 |
| 716 | val | `APERTURE_RESIDUAL_BUDGET_FACTOR` | aperture · residual · budget · factor · 本系数 · navigation | 残余平移在窗面内的位移预算 = 该方向孔径半尺寸 × 本系数（BUG-0055）。 |
| 724 | val | `APERTURE_REBAKE_PRESSURE` | aperture · rebake · pressure · navigation | 孔径压力超过此值就插队重烘（不等档位间隔）。 |
| 731 | val | `APERTURE_MIN_HALF_EXTENT_M` | aperture · min · half · extent · navigation | 孔径半尺寸低于此值（米）时视为退化，不参与限幅与插队。 |
| 742 | val | `RESIDUAL_HARD_CEILING_M` | residual · hard · ceiling · 任意方向 · navigation | 残余平移的硬上限（米，任意方向）。 |
| 750 | val | `RESIDUAL_MAX_ROTATION_RAD` | residual · max · rotation · rad · 弧度 · navigation | 残余转动的角度上限（弧度）。 |
| 752 | val | `DEFAULT_SEED` | default · seed · navigation |  |
| 755 | val | `ACTIVITY_DEADBAND_FOR_BAKE` | activity · deadband · for · bake · 脏窗例 · navigation | 与场内活动度门限同量级：常规轮转在静止时不重烘；脏窗例外。 |
| 757 | val | `ANGULAR_EPSILON_RAD_PER_SECOND` | angular · epsilon · rad · per · second · navigation |  |
| 765 | val | `SHIP_FRAME_CHANGE_TOLERANCE` | ship · frame · change · tolerance · 变化判定容差 · 四元数分量差 · 范数 · navigation | `Δ` 变化判定容差（四元数分量差的 L1 范数，即四分量绝对差之和）。 |
| 768 | val | `WINDOW_POSE_CENTER_EPSILON_M_SQ` | window · pose · center · epsilon · navigation | 窗心位移超过此平方距离（米²）视为位姿变了。 |
| 776 | val | `WINDOW_POSE_EYE_EPSILON_M_SQ` | window · pose · eye · epsilon · navigation | 眼睛位移超过此平方距离（米²）视为孔径变了。 |
| 784 | val | `WINDOW_POSE_APERTURE_EPSILON_M` | window · pose · aperture · epsilon · navigation | 孔径半尺寸变化超过此值（米）视为窗被缩放了。 |
| 791 | val | `WINDOW_POSE_OUTWARD_DOT_MIN` | window · pose · outward · dot · min · navigation | 窗外法线点积低于此值视为朝向变了（≈ 2.6°）。 |

### `StarDustStreak.kt`

`app/src/main/java/com/spacetraveler/navigation/StarDustStreak.kt`

> 一颗星尘的**一段光条**，坐标是 **Stage 轴向、相对窗心**（米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `StarDustStreak` | star · dust · streak · 一段光条 · Stage 轴向、相对窗心 · 一颗星尘 · 坐标 · 轴向 · navigation | 一颗星尘的**一段光条**，坐标是 **Stage 轴向、相对窗心**（米）。 |
| 26 | val | `tail` | tail · navigation |  |
| 27 | val | `head` | head · navigation |  |
| 28 | val | `intensity` | intensity · navigation |  |

### `SystemCruiseState.kt`

`app/src/main/java/com/spacetraveler/navigation/SystemCruiseState.kt`

> 行星系内**超巡语义船位**（相对主星，单位 AU）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | class | `SystemCruiseState` | system · cruise · state · 超巡语义船位 · 行星系 · 单位 · navigation | 行星系内**超巡语义船位**（相对主星，单位 AU）。 |
| 27 | val | `xAu` | navigation |  |
| 28 | val | `yAu` | navigation |  |
| 29 | val | `zAu` | navigation |  |
| 33 | fun | `SystemCruiseState.distanceToStarAu` | distance · star · SystemCruiseState · navigation | 到主星的距离（AU）。 |
| 40 | fun | `SystemCruiseState.positionAu` | position · SystemCruiseState · navigation | 船在系内局部坐标系下的位置向量（AU）。 |
| 49 | fun | `SystemCruiseState.advance` | advance · SystemCruiseState · navigation | 沿船头方向推进一段超巡位移。 |
| 67 | fun | `dockedAt` | docked · 到站停靠 · 局部 · navigation | 到站停靠：船在主星正前方 [arrivalDistanceAu] 处，局部 −Z。 |
| 85 | fun | `distanceAuOf` | distance · 超巡前进速度 · 换成本帧位移 · navigation | 把超巡前进速度（km/s）换成本帧位移（AU）。 |
| 104 | fun | `gravityWellCappedStepAu` | gravity · well · capped · step · 引力井限速 · 避免超巡标称速度 · 高约 · 半角甩到远 · navigation | 引力井限速：贴近落点时压低本帧语义位移，避免超巡标称速度（最高约 2001c） * 在一帧内把船从 14° 半角甩到远… |

### `SystemOrbitRings.kt`

`app/src/main/java/com/spacetraveler/navigation/SystemOrbitRings.kt`

> 行星系轨道线的天文尺度投影**：把每颗行星的轨道按"船位 + 半长轴"投到天球上。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 67 | object | `SystemOrbitRings` | system · orbit · rings · 船位 · 半长轴 · 投到天球 · navigation | 行星系轨道线的天文尺度投影**：把每颗行星的轨道按"船位 + 半长轴"投到天球上。 |
| 139 | fun | `SystemOrbitRings.pathsOf` | paths · SystemOrbitRings · navigation | 生成整片行星系轨道线。 |
| 186 | fun | `SystemOrbitRings.bandWeightOf` | band · weight · 重合归一系数 · SystemOrbitRings · navigation | 重合归一系数：`1 / 投影覆盖整圈的轨道线条数`。 |
| 203 | fun | `SystemOrbitRings.ringOf` | ring · SystemOrbitRings · navigation | 单条轨道线的投影。 |
| 275 | fun | `SystemOrbitRings.subdivideNearArc` | subdivide · near · arc · 相邻方向跳变过大 · 地方二分加密采样 · 近修改 · SystemOrbitRings · navigation | 在"相邻方向跳变过大"的地方二分加密采样（就近修改 [points]）。 |
| 314 | fun | `SystemOrbitRings.sampleOf` | sample · 天球方向 · 取轨道 · SystemOrbitRings · navigation | 取轨道上 `theta` 处的一个采样点的**天球方向**。 |
| 347 | class | `RingSample` | ring · sample · 一个轨道采样点 · navigation | 一个轨道采样点。 |
| 348 | val | `theta` | theta · navigation |  |
| 349 | val | `direction` | direction · navigation |  |
| 350 | val | `distanceAu` | distance · navigation |  |
| 359 | fun | `angleDegrees` | angle · degrees · 单位 · 两个 · navigation | 两个**单位**方向之间的夹角（度）。 |
| 371 | fun | `smoothStep` | smooth · step · 平滑阶跃 · 返回 · 间三次平滑 · navigation | 平滑阶跃：`value ≤ edge0` 返回 0，`value ≥ edge1` 返回 1，中间三次平滑。 |

### `SystemSkyFromCruise.kt`

`app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt`

> 由 [SystemCruiseState] 把行星系摊成窗外 [SkyBody]（方向与半角随船位变）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | object | `SystemSkyFromCruise` | system · sky · from · cruise · 行星系摊成窗 · navigation | 由 [SystemCruiseState] 把行星系摊成窗外 [SkyBody]（方向与半角随船位变）。 |
| 53 | fun | `SystemSkyFromCruise.bodiesOf` | bodies · SystemSkyFromCruise · navigation | 由船位生成窗外天体列表。 |
| 107 | fun | `SystemSkyFromCruise.bodyAt` | body · SystemSkyFromCruise · navigation |  |
| 158 | fun | `SystemSkyFromCruise.localToStage` | local · stage · SystemSkyFromCruise · navigation |  |
| 177 | fun | `SystemSkyFromCruise.stageDirectionOf` | stage · direction · 系内局部方向 · 换成天球方向 · 公开包装 · 供导航辅助线 · SystemSkyFromCruise · navigation | 把**系内局部方向**换成天球方向（公开包装，供导航辅助线用）。 |
| 207 | fun | `SystemSkyFromCruise.localDirectionOf` | local · direction · 天球方向 → 系内局部方向 · 天球方向 · 系内局部方向 · SystemSkyFromCruise · navigation | [stageDirectionOf] 的逆：**天球方向 → 系内局部方向**。 |
| 225 | fun | `SystemSkyFromCruise.localBasisOf` | local · basis · SystemSkyFromCruise · navigation |  |
| 246 | fun | `SystemSkyFromCruise.planetCentersLocalAu` | planet · centers · local · 黄道面 · SystemSkyFromCruise · navigation | 行星在系内局部坐标的中心位置（AU；黄道面 y=0）。 |
| 266 | fun | `SystemSkyFromCruise.planetCentersLocalAuDouble` | planet · centers · local · double · 双精度 · SystemSkyFromCruise · navigation | 行星在系内局部坐标的中心位置（AU，**双精度**）。 |
| 292 | fun | `SystemSkyFromCruise.planetAzimuthRadians` | planet · azimuth · radians · 方位角 · 弧度 · 局部 · 量向 · SystemSkyFromCruise · navigation | 行星在系内黄道面上的**方位角**（弧度，从局部 +X 量向 +Z）。 |

### `FlightTelemetryTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/FlightTelemetryTest.kt`

> 驾驶 HUD 快照的读数单测（只测"文本与符号"，不测数值精度）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `FlightTelemetryTest` | flight · telemetry · test · 驾驶 · 不测数值精度 · navigation | 驾驶 HUD 快照的读数单测（只测"文本与符号"，不测数值精度）。 |
| 23 | fun | `FlightTelemetryTest.stateWithForward` | state · with · forward · FlightTelemetryTest · navigation | 只有前进分量的状态。 |

### `LocationChainTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/LocationChainTest.kt`

> 驾驶台"所在层级"四级链条（星系团 / 星系 / 行星系 / 星体）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `LocationChainTest` | location · chain · test · 驾驶台 · 四级链条 · 星系团 · 星系 · 行星系 · 星体 · 单测 | 驾驶台"所在层级"四级链条（星系团 / 星系 / 行星系 / 星体）的单测。 |
| 27 | fun | `LocationChainTest.nameOf` | name · LocationChainTest · navigation |  |

### `NavigationListTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/NavigationListTest.kt`

> 平板「导航」应用的行数据单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `NavigationListTest` | navigation · list · test · 平板 · 导航 · 行数据单测 | 平板「导航」应用的行数据单测。 |

### `SkyFlightRigTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/SkyFlightRigTest.kt`

> 天球旋转方向的单测：**这一处写反了，整个飞行体验就是反的**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `SkyFlightRigTest` | sky · flight · rig · test · 这一处写反了，整个飞行体验就是反的 · 一处写反 · navigation | 天球旋转方向的单测：**这一处写反了，整个飞行体验就是反的**。 |

### `SkyProfileTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/SkyProfileTest.kt`

> 「哪一层该用哪一档窗外剖面」的回归锁（BDD / TDD）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 33 | class | `SkyProfileTest` | sky · profile · test · 回归锁 · navigation | 「哪一层该用哪一档窗外剖面」的回归锁（BDD / TDD）。 |

### `StarDustApertureCoherenceTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustApertureCoherenceTest.kt`

> BUG-0055 的锁：**掉帧时残余运动必须留在孔径以内**，且顶到孔径的窗要插队重烘。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | class | `StarDustApertureCoherenceTest` | star · dust · aperture · coherence · test · 掉帧时残余运动必须留在孔径以内 · navigation | BUG-0055 的锁：**掉帧时残余运动必须留在孔径以内**，且顶到孔径的窗要插队重烘。 |
| 51 | fun | `StarDustApertureCoherenceTest.floorWindow` | floor · window · 地板窗 · 窗外朝 · 窗面 · 指向船右 · 指向船头 · StarDustApertureCoherenceTest · navigation | 地板窗：窗外朝下（`outwardAxis` = −Y），窗面内 `+X` 指向船右、`+Y` 指向船头。 |
| 72 | fun | `StarDustApertureCoherenceTest.ceilingWindow` | ceiling · window · 天花板窗 · 地板窗镜像 · StarDustApertureCoherenceTest · navigation | 天花板窗：与地板窗镜像，用来验证"多扇同时顶到孔径时会轮流被烘"。 |
| 95 | fun | `StarDustApertureCoherenceTest.backWindow` | back · window · 窗外朝 · 船尾方向 · StarDustApertureCoherenceTest · navigation | 后窗：窗外朝 +Z（船尾方向）。 |
| 112 | fun | `StarDustApertureCoherenceTest.step` | step · 推进一帧 · 不烘 · StarDustApertureCoherenceTest · navigation | 推进一帧（不烘）。 |

### `StarDustApertureTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustApertureTest.kt`

> 孔径视锥与条数预算的纯函数锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `StarDustApertureTest` | star · dust · aperture · test · navigation | 孔径视锥与条数预算的纯函数锁。 |
| 25 | fun | `StarDustApertureTest.window` | window · StarDustApertureTest · navigation |  |

### `StarDustDirectionSenseTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustDirectionSenseTest.kt`

> BUG-0039 复现 #3 强制方向感锁（D1–D3，见 `docs/glossary.md` §16.3），已按 …

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `StarDustDirectionSenseTest` | star · dust · direction · sense · test · 复现 · 强制方向感锁 · navigation | BUG-0039 复现 #3 强制方向感锁（D1–D3，见 `docs/glossary.md` §16.3），已按 … |
| 33 | fun | `StarDustDirectionSenseTest.wallWindow` | wall · window · StarDustDirectionSenseTest · navigation |  |
| 45 | fun | `StarDustDirectionSenseTest.sixWindows` | six · windows · StarDustDirectionSenseTest · navigation |  |
| 139 | fun | `StarDustDirectionSenseTest.assertResidualAxesMatch` | assert · residual · axes · match · StarDustDirectionSenseTest · navigation |  |
| 171 | fun | `StarDustDirectionSenseTest.assertVecClose` | assert · vec · close · StarDustDirectionSenseTest · navigation |  |

### `StarDustFieldTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustFieldTest.kt`

> 星尘世界场（P1 / Stage）单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `StarDustFieldTest` | star · dust · field · test · 星尘世界场 · 单测 · navigation | 星尘世界场（P1 / Stage）单测。 |
| 24 | fun | `StarDustFieldTest.stepFor` | step · for · StarDustFieldTest · navigation |  |
| 45 | fun | `StarDustFieldTest.forwardWindow` | forward · window · StarDustFieldTest · navigation |  |

### `StarDustForwardVisibilityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustForwardVisibilityTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `StarDustForwardVisibilityTest` | star · dust · forward · visibility · test · navigation | 纯前进时前窗必须仍有足够光条。 |
| 20 | fun | `StarDustForwardVisibilityTest.frontWindow` | front · window · StarDustForwardVisibilityTest · navigation |  |

### `StarDustLengthTableTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustLengthTableTest.kt`

> 星尘长度阶梯表的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | class | `StarDustLengthTableTest` | star · dust · length · table · test · navigation | 星尘长度阶梯表的单测。 |

### `StarDustObliqueApertureTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustObliqueApertureTest.kt`

> 斜视小舷窗的**结构性回归锁**（BUG-0042）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `StarDustObliqueApertureTest` | star · dust · oblique · aperture · test · 结构性回归锁 · 斜视小舷窗 · navigation | 斜视小舷窗的**结构性回归锁**（BUG-0042）。 |
| 38 | class | `StarDustObliqueApertureTest.Baked` | baked · 条数 · 头尾 · 包围盒 · StarDustObliqueApertureTest · navigation | 一扇窗的烘焙结果快照（条数 + 头尾 + 包围盒）。 |
| 53 | fun | `StarDustObliqueApertureTest.bakeOnce` | bake · once · StarDustObliqueApertureTest · navigation | 用真实房间尺度跑一段，再把这扇窗最近一次烘出的几何取出来。 |
| 172 | fun | `StarDustObliqueApertureTest.containsAll` | contains · all · 盒内判定 · 容差 · 吸收 · 浮点往返 · StarDustObliqueApertureTest · navigation | 盒内判定（带 1 mm 容差，吸收 `BoundingBox` 的浮点往返）。 |
| 180 | fun | `StarDustObliqueApertureTest.portholeFrame` | porthole · frame · 真实布置里 · StarDustObliqueApertureTest · navigation | 0.56 m 见方的观察舷窗（真实布置里 0.26–0.30 m 半径那一档）。 |
| 190 | fun | `StarDustObliqueApertureTest.windshieldFrame` | windshield · frame · 整墙风挡 · 离玩家 · StarDustObliqueApertureTest · navigation | 整墙风挡：5.82 × 2.96 m，离玩家 4.58 m。 |
| 195 | fun | `StarDustObliqueApertureTest.round2` | round2 · StarDustObliqueApertureTest · navigation |  |

### `StarDustRealRoomForwardVisibilityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustRealRoomForwardVisibilityTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `StarDustRealRoomForwardVisibilityTest` | star · dust · real · room · forward · visibility · test · 烘出的条数必须就是玩家看到的条数 · 真实房间尺度 · navigation | 真实房间尺度：锚点在舱内、窗在数米外时，**烘出的条数必须就是玩家看到的条数**。 |
| 38 | fun | `StarDustRealRoomForwardVisibilityTest.frontWindow` | front · window · StarDustRealRoomForwardVisibilityTest · navigation |  |
| 57 | fun | `StarDustRealRoomForwardVisibilityTest.bakeAfterFlying` | bake · after · flying · StarDustRealRoomForwardVisibilityTest · navigation |  |

### `StarDustRigTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustRigTest.kt`

> 多窗星尘（P1）跨窗正确性。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `StarDustRigTest` | star · dust · rig · test · 多窗星尘 · 跨窗正确性 · navigation | 多窗星尘（P1）跨窗正确性。 |
| 25 | fun | `StarDustRigTest.wallWindow` | wall · window · StarDustRigTest · navigation |  |
| 39 | fun | `StarDustRigTest.roomWindows` | room · windows · StarDustRigTest · navigation |  |

### `StarDustRigWindowIdentityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/StarDustRigWindowIdentityTest.kt`

> 逐窗星尘状态必须**按窗 id 对齐**，不能按列表下标（BUG-0053）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | class | `StarDustRigWindowIdentityTest` | star · dust · rig · window · identity · test · 按窗 id 对齐 · 逐窗星尘状态必须 · 按窗 · navigation | 逐窗星尘状态必须**按窗 id 对齐**，不能按列表下标（BUG-0053）。 |
| 41 | fun | `StarDustRigWindowIdentityTest.wallWindow` | wall · window · StarDustRigWindowIdentityTest · navigation |  |
| 54 | fun | `StarDustRigWindowIdentityTest.threeWindows` | three · windows · 三扇窗 · StarDustRigWindowIdentityTest · navigation | 三扇窗（id = 1 前、2 后、3 左）。 |
| 61 | fun | `StarDustRigWindowIdentityTest.step` | step · StarDustRigWindowIdentityTest · navigation |  |

### `SystemCruiseStateTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/SystemCruiseStateTest.kt`

> 系内超巡船位积分。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 9 | class | `SystemCruiseStateTest` | system · cruise · state · test · 系内超巡船位积分 · navigation | 系内超巡船位积分。 |

### `SystemOrbitRingsTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/SystemOrbitRingsTest.kt`

> 行星系轨道线的**天文尺度投影**（`docs/changes/2026-11-08-*` 的实现依据）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | class | `SystemOrbitRingsTest` | system · orbit · rings · test · 天文尺度投影 · 行星系轨道线 · 实现依据 · navigation | 行星系轨道线的**天文尺度投影**（`docs/changes/2026-11-08-*` 的实现依据）。 |

### `SystemSkyFromCruiseTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navigation/SystemSkyFromCruiseTest.kt`

> 系内船位 → 窗外半角：朝向主星飞时半角应增大。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `SystemSkyFromCruiseTest` | system · sky · from · cruise · test · 系内船位 · 窗外半角 · navigation | 系内船位 → 窗外半角：朝向主星飞时半角应增大。 |

## `navsphere`（19 文件 · 221 声明）

### `NavSphereMesh.kt`

`app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereMesh.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | val | `UNIT_SPHERE_BOUNDING_HALF_EXTENT` | unit · sphere · bounding · half · extent · 余量 · 影响视锥剔除 · navsphere | 单位球网格的包围盒半尺寸：留 5% 余量，只影响视锥剔除。 |
| 39 | fun | `ribbonMeshModel` | ribbon · mesh · model · 列表三角化成网格 · navsphere | 把 [SphereRibbon] 列表三角化成网格。 |
| 79 | fun | `coloredRibbonMeshModel` | colored · ribbon · mesh · model · 带顶点色 · 目标箭头 · 目标光点 · 见范围预览圆 · navsphere | 把**带顶点色**的球面细带三角化成网格（目标箭头 / 目标光点 / 可见范围预览圆用）。 |
| 108 | fun | `unitSphereBoundingBox` | unit · sphere · bounding · box · 本地坐标 · navsphere | 单位球网格的包围盒（本地坐标；实体缩放会一并放大）。 |
| 115 | fun | `toVector3` | vector3 · 本项目 · 适配层内部 · navsphere | 本项目 `Vec3` → SDK `Vector3`（适配层内部用；与 `platform/VectorBridge`… |

### `NavSpherePortalLayer.kt`

`app/src/main/java/com/spacetraveler/navsphere/adapter/NavSpherePortalLayer.kt`

> 导航球在**每扇舷窗的 Portal 世界**里的那一份（"窗外侧"）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 60 | class | `NavSpherePortalLayer` | nav · sphere · portal · layer · 每扇舷窗的 Portal 世界 · 导航球 · 世界 · 窗外侧 · navsphere | 导航球在**每扇舷窗的 Portal 世界**里的那一份（"窗外侧"）。 |
| 62 | val | `reticleMesh` | reticle · mesh · 准星网格 · 单位球 · navsphere | 准星网格（单位球，房间侧那份）。 |
| 64 | val | `reticleMaterial` | reticle · material · 准星材质 · 加法黄 · navsphere | 准星材质（加法黄，房间侧那份）。 |
| 66 | val | `ringMesh` | ring · mesh · 逃逸圈网格 · 单位球 · 世界轴朝向 · navsphere | 逃逸圈网格（单位球、世界轴朝向，房间侧那份）。 |
| 68 | val | `ringMaterial` | ring · material · 逃逸圈材质 · 颜色随 · navsphere | 逃逸圈材质（颜色随"船头是否在锥内"变，房间侧那份）。 |
| 70 | val | `arrowsMeshes` | arrows · meshes · 双缓冲 · 目标指向箭头网格 · 单位球 · 船体坐标 · navsphere | 目标指向箭头网格（单位球、船体坐标，房间侧那份；**双缓冲**，见 [activeArrowBuffer]）。 |
| 72 | val | `dotsMesh` | dots · mesh · 目标光点网格 · 单位球 · 天球坐标 · navsphere | 目标光点网格（单位球、天球坐标，房间侧那份）。 |
| 74 | val | `previewMesh` | preview · mesh · 见范围预览圆网格 · 单位球 · 船体坐标 · navsphere | 可见范围预览圆网格（单位球、船体坐标，房间侧那份）。 |
| 76 | val | `targetMaterial` | target · material · navsphere | 目标标记共用的白色基色加法材质（亮度全部来自顶点色）。 |
| 84 | val | `activeArrowBuffer` | active · arrow · buffer · 读取 · navsphere | 读取"此刻房间侧显示的是哪一份箭头缓冲"。 |
| 93 | class | `NavSpherePortalLayer.Mirror` | mirror · 准星 · 逃逸圈 · 目标箭头 · 目标光点 · 预览圆 · NavSpherePortalLayer · navsphere | 一个宇宙世界里的实体（准星 / 逃逸圈 / 目标箭头 ×2 / 目标光点 / 预览圆）。 |
| 121 | fun | `NavSpherePortalLayer.worldCount` | world · count · 读数 · NavSpherePortalLayer · navsphere | 已经挂上的世界数（`nav status` 读数用）。 |
| 130 | fun | `NavSpherePortalLayer.debugReadout` | debug · readout · NavSpherePortalLayer · navsphere | 一扇窗的镜像读数（`nav status` 用）。 |
| 136 | fun | `format` | format · navsphere |  |
| 153 | fun | `NavSpherePortalLayer.attach` | attach · NavSpherePortalLayer · navsphere | 往一个宇宙世界里挂上导航球的各层（幂等）。 |
| 221 | fun | `NavSpherePortalLayer.render` | render · NavSpherePortalLayer · navsphere | 写一帧的态（所有已挂的世界一起写）。 |
| 268 | fun | `NavSpherePortalLayer.detach` | detach · NavSpherePortalLayer · navsphere | 世界被摘掉时调用（实体随世界一起消失，这里只丢引用）。 |
| 273 | fun | `NavSpherePortalLayer.close` | close · 丢掉全部引 · 材质 · NavSpherePortalLayer · navsphere | 丢掉全部引用（不释放共用网格 / 材质；它们属于 [NavSphereRig]）。 |
| 288 | fun | `NavSpherePortalLayer.applyVisibility` | apply · visibility · NavSpherePortalLayer · navsphere | 写各层的可见性。 |
| 312 | val | `TAG_NAV_SPHERE_PORTAL` | tag · nav · sphere · portal · 日志标签 · 余模块共 · navsphere | 日志标签：与其余模块共用，方便一次筛出整条链路。 |

### `NavSphereRig.kt`

`app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereRig.kt`

> 导航球面 + 飞船标定物的**实体层**（唯一碰 SDK 的地方）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 79 | class | `NavSphereRig` | nav · sphere · rig · 实体层 · 导航球面 · 飞船标定物 · 唯一碰 · 地方 · navsphere | 导航球面 + 飞船标定物的**实体层**（唯一碰 SDK 的地方）。 |
| 80 | val | `reticle` | reticle · navsphere |  |
| 81 | val | `reticleMaterial` | reticle · material · navsphere |  |
| 82 | val | `reticleMesh` | reticle · mesh · navsphere |  |
| 83 | val | `ring` | ring · navsphere |  |
| 84 | val | `ringMaterial` | ring · material · navsphere |  |
| 85 | val | `ringMesh` | ring · mesh · navsphere |  |
| 94 | val | `arrows` | arrows · 双缓冲 · 目标箭头实体 · 两份轮流显示 · navsphere | 目标箭头实体（**双缓冲**，两份轮流显示，见 [arrowBuffer]）。 |
| 96 | val | `arrowsMeshes` | arrows · meshes · 同一份材质 · 亮度走顶点色 · navsphere | 与 [arrows] 一一对应的网格（同一份材质，亮度走顶点色）。 |
| 97 | val | `dots` | dots · navsphere |  |
| 98 | val | `dotsMesh` | dots · mesh · navsphere |  |
| 99 | val | `preview` | preview · navsphere |  |
| 100 | val | `previewMesh` | preview · mesh · navsphere |  |
| 101 | val | `targetMaterial` | target · material · navsphere |  |
| 199 | fun | `NavSphereRig.render` | render · NavSphereRig · navsphere | 写一帧的态（幂等：值没变就不写 ECS）。 |
| 277 | fun | `NavSphereRig.close` | close · 幂等 · 不共享 · NavSphereRig · navsphere | 释放材质与网格（**幂等**；网格是本类自己建的，不共享）。 |
| 297 | fun | `NavSphereRig.anchorModelReady` | anchor · model · ready · 状态行 · 日志 · NavSphereRig · navsphere | 锚点模型是否已经落位（状态行 / 日志用；`false` = 还在加载或加载失败）。 |
| 307 | fun | `NavSphereRig.startAnchorModelLoad` | start · anchor · model · load · NavSphereRig · navsphere | 起一次锚点模型加载。 |
| 330 | fun | `NavSphereRig.lastRingAxis` | last · ring · axis · 状态行 · 日志 · NavSphereRig · navsphere | 上一次写进网格的轴（状态行 / 日志用）。 |
| 341 | fun | `NavSphereRig.createPortalLayer` | create · portal · layer · 窗外侧 · 一份 · NavSphereRig · navsphere | 建"窗外侧"的那一份（每扇舷窗 Portal 世界里的同一个球）。 |
| 354 | fun | `NavSphereRig.applyRingGeometry` | apply · ring · geometry · NavSphereRig · navsphere |  |
| 405 | fun | `NavSphereRig.applyTargetGeometry` | apply · target · geometry · 按需 · 重建三份目标几何 · 箭头 · 光点 · 预览圆 · NavSphereRig · navsphere | 重建三份目标几何（箭头 / 光点 / 预览圆），**按需**。 |
| 508 | fun | `NavSphereRig.meshReplaceAllowed` | mesh · replace · allowed · 现在 · 尝试 · NavSphereRig · navsphere | 网格替换是否允许**现在**尝试。 |
| 511 | fun | `NavSphereRig.noteMeshReplaceFailure` | note · mesh · replace · failure · 开冷却 · 重试同一份内容 · NavSphereRig · navsphere | 记一次网格替换失败：开冷却（失败只在冷却结束后重试，签名保持旧值以便"重试同一份内容"）。 |
| 521 | fun | `NavSphereRig.logThrottled` | log · throttled · 连续失败段 · 节流 · NavSphereRig · navsphere | 网格替换失败的日志按"连续失败段"节流：只在每段第一次打。 |
| 535 | class | `NavSphereRig.VisibilityGate` | visibility · gate · 写可见性 · NavSphereRig · navsphere | 写可见性。 |
| 540 | fun | `VisibilityGate.apply` | apply · VisibilityGate · navsphere |  |
| 549 | fun | `VisibilityGate.reset` | reset · 忘掉 · 一次 · 一定真写 · VisibilityGate · navsphere | 忘掉"上次写过的值"，让下一次 [apply] 一定真写（实体被换掉时必须调）。 |
| 572 | fun | `attach` | attach · navsphere | 建三个实体并挂进场景。 |
| 659 | fun | `setVisibleInitial` | set · visible · initial · 第一帧 · 按真实状态点亮 · navsphere | 建出来先全隐藏：第一帧 [render] 会按真实状态点亮，避免在原点闪一下。 |
| 673 | fun | `createLineMaterial` | create · line · material · 不测深度 · 球面线条材质 · 无光照 · 加法混合 · 不写深度 · 双面 · 关色调映射 | 球面线条材质：无光照 + 加法混合 + 不写深度 + **不测深度** + 双面 + 关色调映射。 |
| 707 | val | `TAG_NAV_SPHERE` | tag · nav · sphere · 日志标签 · 一次筛出 · navsphere | 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 |
| 710 | fun | `transform` | transform · 指向实体变换组件 · 实体没建成 · navsphere | 指向实体变换组件；`null` = 平台没给（实体没建成）。 |
| 713 | fun | `toSdkQuat` | sdk · quat · 本项目姿态 · 四元数 · 分量顺序一致 · 逐分量搬运 · 约定 · navsphere | 本项目姿态 → SDK 四元数（分量顺序一致，逐分量搬运；见 `FlightQuat` 的约定）。 |

### `ShipAnchorModel.kt`

`app/src/main/java/com/spacetraveler/navsphere/adapter/ShipAnchorModel.kt`

> 锚点模型的 **GLB 资源层**：加载、摆位、显隐、释放。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | val | `TAG_SHIP_ANCHOR` | tag · ship · anchor · GLB 资源层 · 锚点模型 · 资源层 · 加载 · 摆位 · 显隐 · 释放 | 锚点模型的 **GLB 资源层**：加载、摆位、显隐、释放。 |
| 40 | val | `SHIP_ANCHOR_ASSET` | ship · anchor · asset · 锚点模型 · navsphere | 锚点模型在 APK assets 里的路径。 |
| 50 | fun | `loadShipAnchorModel` | load · ship · anchor · model · 加载锚点模型 · navsphere | 加载锚点模型。 |
| 63 | fun | `applyShipAnchorScale` | apply · ship · anchor · scale · 资产 · 全长 · 缩到设计尺寸 · navsphere | 把资产（全长 [ShipAnchorModelSpec.MODEL_LENGTH_M] 米）缩到设计尺寸。 |
| 75 | fun | `applyShipAnchorPose` | apply · ship · anchor · pose · 位置 · 球心 · 锚点位置 · 姿态 · navsphere | 摆一帧的位姿：位置 = 球心（= 锚点位置），姿态 = `Δ * Ry(+90°)`。 |
| 90 | fun | `setSubtreeModelVisible` | set · subtree · model · visible · 整棵子树一起显隐 · navsphere | 整棵子树一起显隐。 |
| 109 | fun | `releaseShipAnchorModel` | release · ship · anchor · model · 贴图 · 网格 · navsphere | 释放加载出来的实体（含平台在加载时建的材质 / 贴图 / 网格）。 |
| 115 | fun | `transform` | transform · 指向实体变换组件 · 实体没建成 · navsphere | 指向实体变换组件；`null` = 平台没给（实体没建成）。 |

### `NavAnchorPose.kt`

`app/src/main/java/com/spacetraveler/navsphere/NavAnchorPose.kt`

> 锚点模型（旧称「飞船标定物」）的位姿：**Stage 坐标下的位置 + 船体姿态**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `ShipAnchorPose` | ship · anchor · pose · Stage 坐标下的位置 + 船体姿态 · 锚点模型 · 旧称 · 飞船标定物 · 位姿 · 船体姿态 · navsphere | 锚点模型（旧称「飞船标定物」）的位姿：**Stage 坐标下的位置 + 船体姿态**。 |
| 28 | val | `positionM` | position · navsphere |  |
| 29 | val | `attitude` | attitude · navsphere |  |
| 41 | class | `AnchorRay` | anchor · ray · 一条 · 朝哪 · 指向射线 · 手柄 · navsphere | 一条"从哪、朝哪"的指向射线（手柄 / 注视都归一成这个）。 |
| 42 | val | `originM` | origin · navsphere |  |
| 43 | val | `direction` | direction · navsphere |  |
| 55 | fun | `AnchorRay.pointsAt` | points · 夹角 · 条射线 · 指着 · 某个点 · 不按模型几何判 · AnchorRay · navsphere | 这条射线是否"指着"某个点（按**夹角**判，不按模型几何判）。 |
| 62 | fun | `AnchorRay.unitDirection` | unit · direction · 单位方向 · 零向量 · 过短 · 返回 · AnchorRay · navsphere | 单位方向；零向量（或过短）时返回 `null`，调用方据此跳过本帧。 |
| 88 | class | `NavAnchorDrag` | nav · anchor · drag · 6 自由度 · 抓握拖动锚点模型 · 自由度 · 跟着手走 · 跟着手转 · navsphere | 抓握拖动锚点模型（**6 自由度**：跟着手走 + 跟着手转）。 |
| 89 | val | `hitToleranceDegrees` | hit · tolerance · degrees · navsphere |  |
| 117 | fun | `NavAnchorDrag.update` | update · 推进一帧 · NavAnchorDrag · navsphere | 推进一帧。 |
| 150 | fun | `NavAnchorDrag.forceBegin` | force · begin · 强制开始一次拖动 · 调试指令 · NavAnchorDrag · navsphere | 强制开始一次拖动（调试指令 `nav anchor grab` 用）。 |
| 157 | fun | `NavAnchorDrag.release` | release · 松手 · 停止拖动 · NavAnchorDrag · navsphere | 松手：停止拖动，并要求指针先离开模型才允许再次抓取（幂等）。 |
| 168 | fun | `NavAnchorDrag.reset` | reset · 完全复位 · 换场景 · 调试复位 · 没抓过 · NavAnchorDrag · navsphere | 完全复位（换场景 / 调试复位）：清掉暂停与武装状态，等效于"从没抓过"。 |
| 176 | fun | `NavAnchorDrag.begin` | begin · NavAnchorDrag · navsphere |  |
| 192 | fun | `NavAnchorDrag.draggedPose` | dragged · pose · 算出本帧位姿 · NavAnchorDrag · navsphere | 由"抓住时位姿 + 当前指向"算出本帧位姿。 |
| 221 | fun | `anchorGripAllowed` | anchor · grip · allowed · 能不能被抓 · 标定物 · 纯函数 · navsphere | 标定物**能不能被抓**（纯函数，便于单测）。 |
| 229 | val | `MIN_GRAB_DISTANCE_M` | min · grab · distance · 贴到脸 · 径向距离 · 没有意义 · navsphere | 抓取的最小距离（米）：贴到脸上时"径向距离"没有意义，钳一下避免模型钻到头里。 |
| 232 | val | `MAX_GRAB_DISTANCE_M` | max · grab · distance · 抓着 · navsphere | 抓取的最大距离（米）：超过一臂半就不是"抓着"，而是"指着远处的点"。 |
| 235 | val | `MIN_TARGET_DISTANCE_M` | min · target · distance · navsphere | 目标点离射线起点太近时不判夹角（角度会剧烈抖动）。 |

### `NavSphereGeometry.kt`

`app/src/main/java/com/spacetraveler/navsphere/NavSphereGeometry.kt`

> 导航球面上所有线条的**纯几何**：船头准星、逃逸圈虚线、船体姿态读数。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | object | `NavSphereGeometry` | nav · sphere · geometry · 纯几何 · 船头准星 · 逃逸圈虚线 · 船体姿态读数 · navsphere | 导航球面上所有线条的**纯几何**：船头准星、逃逸圈虚线、船体姿态读数。 |
| 48 | fun | `NavSphereGeometry.reticleRibbons` | reticle · ribbons · 单位球 · 船体局部坐标 · NavSphereGeometry · navsphere | 生成船头准星的四条臂（单位球、船体局部坐标）。 |
| 78 | fun | `NavSphereGeometry.ringRibbons` | ring · ribbons · 世界坐标 · 生成逃逸圈虚线 · 单位球 · NavSphereGeometry · navsphere | 生成逃逸圈虚线（单位球、**世界坐标**）。 |
| 117 | fun | `NavSphereGeometry.ringRibbonCount` | ring · ribbon · count · 虚线段数 · 返回值一一 · 日志 · 断言 · NavSphereGeometry · navsphere | 虚线段数（与 [ringRibbons] 的返回值一一对应；日志 / 断言用）。 |
| 133 | fun | `NavSphereGeometry.isAimedAtRing` | aimed · ring · NavSphereGeometry · navsphere | 船头方向是否已经落进逃逸圈内（即"船头对准了可升档的方向"）。 |
| 149 | fun | `NavSphereGeometry.axisUnchanged` | axis · unchanged · 两个轴 · 基本没变 · NavSphereGeometry · navsphere | 两个轴是否"基本没变"（判定要不要重建虚线网格）。 |
| 170 | fun | `NavSphereGeometry.shipEulerDegrees` | ship · euler · degrees · 给人看 · 姿态里读出 · 三轴角度 · 方位角 · 俯仰 · 滚转 · NavSphereGeometry | 从姿态里读出**给人看**的三轴角度（度）：方位角 / 俯仰 / 滚转。 |
| 202 | fun | `NavSphereGeometry.attitudeFromEulerDegrees` | attitude · from · euler · degrees · 方位角 · 俯仰 · 滚转 · 构造姿态 · 互逆 · NavSphereGeometry | 由"方位角 / 俯仰 / 滚转"构造姿态（与 [shipEulerDegrees] 互逆）。 |
| 218 | fun | `NavSphereGeometry.angleBetweenDegrees` | angle · between · degrees · 顺着 · 船头方向量到 · 角度 · NavSphereGeometry · navsphere | 顺着 `forward × axis` 的弧，从船头方向量到 [axis] 的角度（度，0..180）。 |
| 228 | fun | `NavSphereGeometry.directionFromForward` | direction · from · forward · 单位球 · 方向 · NavSphereGeometry · navsphere | 单位球上"从局部正前方向某条垂直轴偏转 [angleRad]"的方向。 |
| 232 | fun | `NavSphereGeometry.ringDirection` | ring · direction · 圆周上第 · 个采样方向 · 世界坐标 · NavSphereGeometry · navsphere | 圆周上第 [index] 个采样方向（世界坐标）。 |
| 253 | fun | `NavSphereGeometry.ribbonBetween` | ribbon · between · 四个角点 · NavSphereGeometry · navsphere | 两点之间的一条细带（四个角点，逆时针）。 |
| 264 | fun | `NavSphereGeometry.referenceUpFor` | reference · for · 正前方竖直朝 · 返回 · 几何退化 · NavSphereGeometry · navsphere | 与 [forward] 垂直的参考上方向；正前方竖直朝上 / 下时返回 `null`（几何退化）。 |
| 273 | fun | `NavSphereGeometry.perpendicularOnSphere` | perpendicular · sphere · 轴叉乘 · NavSphereGeometry · navsphere | 与 [axis] 垂直的单位方向（取 Y 轴叉乘，退化时换 X 轴）。 |
| 279 | fun | `NavSphereGeometry.toRadians` | radians · NavSphereGeometry · navsphere |  |
| 281 | fun | `NavSphereGeometry.toDegrees` | degrees · NavSphereGeometry · navsphere |  |
| 292 | class | `SphereRibbon` | sphere · ribbon · 单位球坐标 · navsphere | 球面上的一条细带（单位球坐标）。 |
| 301 | class | `ShipEulerDegrees` | ship · euler · degrees · 人读 · 船体姿态 · 三轴角度 · navsphere | 船体姿态的**人读**三轴角度（度）。 |
| 302 | val | `azimuthDegrees` | azimuth · degrees · navsphere |  |
| 303 | val | `pitchDegrees` | pitch · degrees · navsphere |  |
| 304 | val | `rollDegrees` | roll · degrees · navsphere |  |

### `NavSphereRenderState.kt`

`app/src/main/java/com/spacetraveler/navsphere/NavSphereRenderState.kt`

> 一帧导航球要画成什么样（**只含渲染需要的东西**，不含"谁写它"）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 45 | class | `NavSphereRenderState` | nav · sphere · render · state · 只含渲染需要的东西 · 不含 · navsphere | 一帧导航球要画成什么样（**只含渲染需要的东西**，不含"谁写它"）。 |
| 46 | val | `centerM` | center · navsphere |  |
| 47 | val | `modelAttitude` | model · attitude · navsphere |  |
| 48 | val | `skyRotation` | sky · rotation · navsphere |  |
| 49 | val | `radiusM` | radius · navsphere |  |
| 50 | val | `anchorVisible` | anchor · visible · navsphere |  |
| 51 | val | `linesVisible` | lines · visible · navsphere |  |
| 52 | val | `escapeAxisUniverseDirection` | escape · axis · universe · direction · navsphere |  |
| 53 | val | `escapeHalfAngleDegrees` | escape · half · angle · degrees · navsphere |  |
| 54 | val | `escapeAligned` | escape · aligned · navsphere |  |
| 55 | val | `targetMarkers` | target · markers · navsphere |  |
| 56 | val | `targetBadges` | target · badges · navsphere |  |
| 57 | val | `targetVisibleHalfAngleDegrees` | target · visible · half · angle · degrees · navsphere |  |
| 58 | val | `targetVisiblePreviewActive` | target · visible · preview · active · navsphere |  |
| 71 | class | `NavSphereLayerVisibility` | nav · sphere · layer · visibility · 纯数据 · 里断言 · navsphere | 导航球各层这一帧各自画不画（纯数据，可在 JVM 里断言）。 |
| 72 | val | `reticle` | reticle · navsphere |  |
| 73 | val | `anchorModel` | anchor · model · navsphere |  |
| 74 | val | `escapeRing` | escape · ring · navsphere |  |
| 75 | val | `targetArrows` | target · arrows · navsphere |  |
| 76 | val | `targetDots` | target · dots · navsphere |  |
| 77 | val | `targetVisiblePreview` | target · visible · preview · navsphere |  |
| 94 | fun | `navSphereLayerVisibility` | nav · sphere · layer · visibility · navsphere | 由渲染态算出三层可见性。 |

### `NavSphereSpec.kt`

`app/src/main/java/com/spacetraveler/navsphere/NavSphereSpec.kt`

> 导航球面（第三层虚拟空间数据）的尺寸参数与**角径 → 物理尺寸**换算。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | object | `NavSphereSpec` | nav · sphere · spec · 角径 → 物理尺寸 · 导航球面 · 尺寸参数 · 角径 · 物理尺寸 · 换算 · navsphere | 导航球面（第三层虚拟空间数据）的尺寸参数与**角径 → 物理尺寸**换算。 |
| 266 | fun | `NavSphereSpec.clampRadius` | clamp · radius · 半径钳制到 · 退回默认值 · NavSphereSpec · navsphere | 半径钳制到 [MIN_RADIUS_M]..[MAX_RADIUS_M]；`NaN` 退回默认值。 |
| 276 | fun | `NavSphereSpec.clampTargetVisibleHalfAngle` | clamp · target · visible · half · angle · 目标可见范围 · 半角 · 钳制到 · NavSphereSpec · navsphere | 目标可见范围（半角）钳制到 [TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES]..[TAR… |
| 297 | fun | `NavSphereSpec.snapTargetVisibleHalfAngle` | snap · target · visible · half · angle · 整数倍 · NavSphereSpec · navsphere | 目标可见范围吸附到 [TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES] 的整数倍。 |
| 315 | fun | `NavSphereSpec.unitSphereWidth` | unit · sphere · width · 单位球面 · NavSphereSpec · navsphere | 单位球面**上张出指定角宽的弦长。 |
| 330 | fun | `NavSphereSpec.metersAt` | meters · 物理尺寸 · NavSphereSpec · navsphere | 把角径换算成给定球半径下的**物理尺寸**（米）。 |

### `NavSphereTargetGeometry.kt`

`app/src/main/java/com/spacetraveler/navsphere/NavSphereTargetGeometry.kt`

> 导航球上**目标标记**的几何：指向箭头（环带）、目标光点（球面）、可见范围预览圆。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 43 | class | `RibbonColor` | ribbon · color · 一个顶点色 · 线性 · navsphere | 一个顶点色（线性 RGB，0..1）。 |
| 49 | fun | `RibbonColor.scaled` | scaled · 按系数压暗 · 保持色相 · RibbonColor · navsphere | 按系数压暗（保持色相）。 |
| 60 | class | `ColoredSphereRibbon` | colored · sphere · ribbon · navsphere | 一条带颜色的球面细带。 |
| 68 | val | `NAV_TARGET_DOT_COLOR` | nav · target · dot · color · 主色 · 目标光点 · 橘红 · navsphere | 目标光点的**主色**：橘红 `#FF5A1E`。 |
| 76 | val | `NAV_TARGET_PREVIEW_COLOR` | nav · target · preview · color · 准星同一套黄 · 亮度 · navsphere | 可见范围预览圆的颜色：与准星同一套黄，亮度 0.85。 |
| 100 | fun | `navTargetArrowRibbons` | nav · target · arrow · ribbons · 单位球、船体坐标 · 生成指向箭头 · 单位球 · 船体坐标 · navsphere | 生成指向箭头（**单位球、船体坐标**）。 |
| 135 | fun | `navTargetDotRibbons` | nav · target · dot · ribbons · 单位球、天球坐标 · 生成目标光点 · 单位球 · 天球坐标 · navsphere | 生成目标光点（**单位球、天球坐标**）。 |
| 147 | fun | `pointOnDot` | point · dot · navsphere |  |
| 196 | val | `INNER_DISC_BRIGHTNESS_SCALE` | inner · disc · brightness · scale · navsphere | 内盘相对光圈的最大亮度系数。 |
| 209 | fun | `navTargetVisibleRingRibbons` | nav · target · visible · ring · ribbons · 可见范围预览圆 · 生成 · 见范围预览圆 · 单位球 · 船体坐标 | 生成**可见范围预览圆**（单位球、船体坐标、绕船头 `−Z` 的同心圆）。 |
| 241 | fun | `navTargetPlaceholderRibbons` | nav · target · placeholder · ribbons · 极小占位细带 · 网格初始化 · 加法混合下看不见 · navsphere | 网格初始化用的**极小占位细带**（颜色为黑，加法混合下看不见）。 |
| 261 | fun | `bodyBearing` | body · bearing · 船体坐标里 · 船头偏 · 绕船头轴转到 · 方向 · navsphere | 船体坐标里"从船头偏 [polarDegrees]、再绕船头轴转到 [azimuthDegrees]"的方向。 |
| 275 | fun | `dotBasis` | dot · basis · navsphere | 绕某个球面方向的局部基（右 / 上）。 |
| 284 | fun | `radians` | radians · 弧度 · navsphere | 度 → 弧度（`Float`）。 |
| 287 | val | `TWO_PI` | two · 圆周采样 · navsphere | 2π（`Float`），圆周采样用。 |

### `NavTargetMarking.kt`

`app/src/main/java/com/spacetraveler/navsphere/NavTargetMarking.kt`

> 导航球面上的**目标标记**：指向箭头（环带）与目标光点（球面）的纯逻辑。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 52 | val | `NAV_TARGET_LOCK_WEIGHT` | nav · target · lock · weight · 强锁项权重 · 角度 · 距离 · 两项满分 · 略高 · navsphere | 强锁项权重（需求 4）：比"角度 + 距离"两项满分之和（20）略高，保证强锁目标永远第 1 档。 |
| 55 | val | `NAV_TARGET_ITEM_WEIGHT_MAX` | nav · target · item · weight · max · 角度项 · navsphere | 角度项 / 距离项各自的满分（需求 4：每项满分 10）。 |
| 62 | val | `NAV_TARGET_DISTANCE_SPREAD_MIN_RATIO` | nav · target · distance · spread · min · ratio · 判据 · navsphere | "这一批目标距离差不多"的判据（最远 / 最近）。 |
| 65 | val | `NAV_TARGET_MIN_DISTANCE_LY` | nav · target · min · distance · 光年 · navsphere | 判距离为零的兜底值（光年）。 |
| 76 | class | `NavTargetMarker` | nav · target · marker · 输入 · navsphere | 一个要画在导航球上的目标标记（**输入**）。 |
| 77 | val | `id` | navsphere |  |
| 78 | val | `name` | name · navsphere |  |
| 79 | val | `directionSky` | direction · sky · navsphere |  |
| 80 | val | `distanceLightYears` | distance · light · years · navsphere |  |
| 81 | val | `stronglyLocked` | strongly · locked · navsphere |  |
| 97 | class | `NavTargetBadge` | nav · target · badge · 输出 · navsphere | 一支指向箭头的摆位与样式（**输出**）。 |
| 98 | val | `id` | navsphere |  |
| 99 | val | `name` | name · navsphere |  |
| 100 | val | `offAngleDegrees` | off · angle · degrees · navsphere |  |
| 101 | val | `azimuthDegrees` | azimuth · degrees · navsphere |  |
| 102 | val | `totalWeight` | total · weight · navsphere |  |
| 103 | val | `level` | level · navsphere |  |
| 104 | val | `brightness` | brightness · navsphere |  |
| 105 | val | `sizeScale` | size · scale · navsphere |  |
| 114 | val | `NAV_TARGET_ARROW_BRIGHTNESS` | nav · target · arrow · brightness · 档箭头 · 亮度 · navsphere | 第 [level] 档箭头（1..6）的亮度。 |
| 123 | val | `NAV_TARGET_DOT_BRIGHTNESS` | nav · target · dot · brightness · 六个距离亮度档 · 目标光点内盘 · 有光圈 · navsphere | 目标光点内盘的**六个距离亮度档**（1 = 最近最亮，6 = 只有光圈）。 |
| 142 | val | `NAV_TARGET_DOT_DISTANCE_BANDS_LY` | nav · target · dot · distance · bands · 光年 · 一一 · navsphere | 目标光点内盘的距离分档上界（光年），与 [NAV_TARGET_DOT_BRIGHTNESS] 一一对应。 |
| 151 | fun | `navTargetDotBrightness` | nav · target · dot · brightness · 按距离落到 · 某一档 · navsphere | 目标光点的内盘亮度（0..1）：按距离落到 [NAV_TARGET_DOT_BRIGHTNESS] 的某一档。 |
| 167 | fun | `navTargetDotLevel` | nav · target · dot · level · 距离档序号 · 目标光点内盘 · navsphere | 目标光点内盘的**距离档序号**（1..6）。 |
| 180 | fun | `navTargetAngleWeight` | nav · target · angle · weight · 角度项权重 · navsphere | 角度项权重：`10 · (1 − θ/180)`。 |
| 194 | fun | `navTargetDistanceWeight` | nav · target · distance · weight · 对数 · 距离项权重 · 一批目标里按 · 归一 · navsphere | 距离项权重：在这一批目标里按**对数**归一。 |
| 217 | fun | `navTargetTotalWeight` | nav · target · total · weight · 总权重 · 量化到 · navsphere | 总权重（量化到 0.1）。 |
| 243 | fun | `navTargetAzimuthDegrees` | nav · target · azimuth · degrees · 船体坐标 · 目标方向 · navsphere | 目标方向在**船体坐标**里的方位角（度）。 |
| 260 | fun | `navTargetOffAngleDegrees` | nav · target · off · angle · degrees · 船体坐标 · 方向离船头 · 角距 · navsphere | 一个**船体坐标**方向离船头（`−Z`）的角距（度，0..180）。 |
| 273 | fun | `navTargetBodyDirection` | nav · target · body · direction · 天球方向 · 船体方向 · navsphere | 天球方向 → 船体方向（`A⁻¹ · d`）。 |
| 300 | fun | `navTargetBadges` | nav · target · badges · 指向箭头 · navsphere | 算出这一帧要画的**指向箭头**（已排序、已分档、已截断）。 |
| 335 | fun | `badgeOf` | badge · navsphere |  |
| 368 | class | `Candidate` | candidate · 船体坐标 · 一个目标 · navsphere | 排名用的中间值：一个目标在**船体坐标**里的角度与权重。 |
| 369 | val | `marker` | marker · navsphere |  |
| 370 | val | `offAngleDegrees` | off · angle · degrees · navsphere |  |
| 371 | val | `azimuthDegrees` | azimuth · degrees · navsphere |  |
| 372 | val | `weight` | weight · navsphere |  |

### `RibbonRefreshPolicy.kt`

`app/src/main/java/com/spacetraveler/navsphere/RibbonRefreshPolicy.kt`

> 球面细带网格的**换页判定**（箭头 / 光点 / 可见范围预览圆共用）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | class | `RibbonRefresh` | ribbon · refresh · navsphere | 一份细带网格在这一帧该做什么。 |
| 56 | class | `NavTargetArrowBake` | nav · target · arrow · bake · 已经烘进网格 · 一支箭头 · 签名 · navsphere | 一支箭头**已经烘进网格**时的签名。 |
| 57 | val | `id` | navsphere |  |
| 58 | val | `level` | level · navsphere |  |
| 59 | val | `azimuthDegrees` | azimuth · degrees · navsphere |  |
| 71 | val | `NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES` | nav · target · arrow · azimuth · quantum · degrees · 量化步长 · 目标箭头方位角 · navsphere | 目标箭头方位角的**量化步长**（度）：相对上一次烘进网格的方位，差不到它就不重建。 |
| 79 | fun | `navTargetArrowBake` | nav · target · arrow · bake · navsphere | 把这一帧要画的箭头记成签名（等于"把它们烘进网格之后应该记下的东西"）。 |
| 96 | fun | `navTargetArrowRibbonRefresh` | nav · target · arrow · ribbon · refresh · navsphere | 箭头网格这一帧该做什么。 |
| 128 | fun | `navTargetDotRibbonRefresh` | nav · target · dot · ribbon · refresh · navsphere | 光点网格这一帧该做什么。 |
| 148 | fun | `ribbonSignatureRefresh` | ribbon · signature · refresh · navsphere | 通用的"按字符串签名判换页"。 |
| 165 | fun | `navTargetAzimuthDeltaDegrees` | nav · target · azimuth · delta · degrees · 最短 · 差值 · navsphere | 两个方位角之间的**最短**差值（度，−180..180）。 |

### `ShipAnchorModelSpec.kt`

`app/src/main/java/com/spacetraveler/navsphere/ShipAnchorModelSpec.kt`

> 锚点模型（`assets/starship/shipfly.glb`）的**尺度与朝向**规格。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | object | `ShipAnchorModelSpec` | ship · anchor · model · spec · 尺度与朝向 · 锚点模型 · 规格 · navsphere | 锚点模型（`assets/starship/shipfly.glb`）的**尺度与朝向**规格。 |
| 83 | fun | `ShipAnchorModelSpec.attitudeFor` | attitude · for · 模型 · 经旋转修正 · ShipAnchorModelSpec · navsphere | 模型（经旋转修正后）到房间的完整姿态：`Δ * Ry(+90°)`。 |
| 92 | fun | `ShipAnchorModelSpec.uniformScale` | uniform · scale · 实体缩放系数 · 资产放到 · ShipAnchorModelSpec · navsphere | 实体缩放系数：把 1 m 的资产放到 [TARGET_LENGTH_M]。 |
| 107 | fun | `ShipAnchorModelSpec.yawCorrection` | yaw · correction · 四元数 · ShipAnchorModelSpec · navsphere | 绕 +Y 转 [MODEL_YAW_RADIANS] 的四元数。 |

### `NavAnchorPoseTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/NavAnchorPoseTest.kt`

> 标定物抓握状态机的锁：抓住的条件、松手后的回滞、拖动保持径向距离与旋转增量。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `NavAnchorPoseTest` | nav · anchor · pose · test · navsphere | 标定物抓握状态机的锁：抓住的条件、松手后的回滞、拖动保持径向距离与旋转增量。 |
| 251 | fun | `NavAnchorPoseTest.turn` | turn · 射线方向绕世界 · 模拟玩家水平转手 · NavAnchorPoseTest · navsphere | 把射线方向绕世界 +Y 转 [degrees]（模拟玩家水平转手）。 |

### `NavSphereGeometryTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/NavSphereGeometryTest.kt`

> 导航球面几何的锁：准星形状、角宽守恒、逃逸圈落点、姿态与三轴角度互逆。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `NavSphereGeometryTest` | nav · sphere · geometry · test · 准星形状 · 角宽守恒 · 逃逸圈落点 · navsphere | 导航球面几何的锁：准星形状、角宽守恒、逃逸圈落点、姿态与三轴角度互逆。 |
| 209 | fun | `NavSphereGeometryTest.rotateYaw` | rotate · yaw · 一个方向绕世界 · 转向左手边 · 方位角相反 · NavSphereGeometryTest · navsphere | 把一个方向绕世界 +Y 转 [degrees]（正 = 转向左手边，与方位角相反，够用即可）。 |

### `NavSphereLayerVisibilityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/NavSphereLayerVisibilityTest.kt`

> 导航球三层可见性门控的锁（BUG-0025）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `NavSphereLayerVisibilityTest` | nav · sphere · layer · visibility · test · navsphere | 导航球三层可见性门控的锁（BUG-0025）。 |
| 24 | fun | `NavSphereLayerVisibilityTest.state` | state · NavSphereLayerVisibilityTest · navsphere | 一帧的渲染态；只关心可见性相关的字段，其余给中性值。 |

### `NavSphereTargetGeometryTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/NavSphereTargetGeometryTest.kt`

> 导航球上**目标标记几何**的锁：箭头落在环带里、尺寸档位、光点外径贴合准星中空、 * 预览圆的极角等于可见半角。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `NavSphereTargetGeometryTest` | nav · sphere · target · geometry · test · 目标标记几何 · 导航球 · 尺寸档位 · navsphere | 导航球上**目标标记几何**的锁：箭头落在环带里、尺寸档位、光点外径贴合准星中空、 * 预览圆的极角等于可见半角。 |
| 26 | fun | `NavSphereTargetGeometryTest.polarOf` | polar · 船体坐标 · 顶点 · 正前方 · NavSphereTargetGeometryTest · navsphere | 顶点在**船体坐标**里的极角（度，0 = 正前方）。 |
| 32 | fun | `NavSphereTargetGeometryTest.azimuthOf` | azimuth · 船体坐标 · 顶点 · 正上方 · 右手边 · NavSphereTargetGeometryTest · navsphere | 顶点在**船体坐标**里的方位角（度，0 = 正上方、+90 = 右手边）。 |
| 41 | fun | `NavSphereTargetGeometryTest.angleBetween` | angle · between · NavSphereTargetGeometryTest · navsphere | 两个方向之间的夹角（度）。 |
| 45 | fun | `NavSphereTargetGeometryTest.badge` | badge · 默认第 · 方位 · NavSphereTargetGeometryTest · navsphere | 一支箭头的档位构造器（默认第 1 档、方位 45°）。 |

### `NavTargetMarkingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/NavTargetMarkingTest.kt`

> 导航球**目标标记**纯逻辑的锁：权重、6 档亮度、可见区判定、正后方退化、光点距离档。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `NavTargetMarkingTest` | nav · target · marking · test · 目标标记 · 导航球 · 权重 · 档亮度 · 见区判定 · 正后方退化 | 导航球**目标标记**纯逻辑的锁：权重、6 档亮度、可见区判定、正后方退化、光点距离档。 |
| 33 | fun | `NavTargetMarkingTest.markerAt` | marker · 船体坐标 · 造一个目标 · 里离船头 · 方位 · NavTargetMarkingTest · navsphere | 造一个目标：在**船体坐标**里离船头 [polarDegrees]、方位 [azimuthDegrees]。 |
| 54 | fun | `NavTargetMarkingTest.angleBetweenDegrees` | angle · between · degrees · 角距 · NavTargetMarkingTest · navsphere | 角距（度）—— 直接从两个单位方向算，避免与被测函数共用同一条实现。 |

### `RibbonRefreshPolicyTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/RibbonRefreshPolicyTest.kt`

> 导航球细带网格"换页判定"的锁（BUG-0047）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `RibbonRefreshPolicyTest` | ribbon · refresh · policy · test · 导航球细带网格 · 换页判定 · navsphere | 导航球细带网格"换页判定"的锁（BUG-0047）。 |
| 26 | fun | `RibbonRefreshPolicyTest.badge` | badge · 造一支箭头 · RibbonRefreshPolicyTest · navsphere | 造一支箭头（只填判据用得到的字段；`id` / `level` 按参数给）。 |

### `ShipAnchorModelSpecTest.kt`（测试）

`app/src/test/java/com/spacetraveler/navsphere/ShipAnchorModelSpecTest.kt`

> 锚点模型（GLB）朝向与尺度的锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `ShipAnchorModelSpecTest` | ship · anchor · model · spec · test · 锚点模型 · navsphere | 锚点模型（GLB）朝向与尺度的锁。 |
| 24 | fun | `ShipAnchorModelSpecTest.assertDirection` | assert · direction · 容差 · ShipAnchorModelSpecTest · navsphere | 逐分量比较方向向量，容差 1e-4（覆盖归一化带来的浮点误差）。 |

## `platform`（11 文件 · 47 声明）

### `DefaultContainerName.kt`

`app/src/main/java/com/spacetraveler/platform/DefaultContainerName.kt`

> 读平台的**默认窗口容器名**（SDK 没有公开 getter，只能反射）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | object | `DefaultContainerName` | default · container · name · 默认窗口容器名 · 读平台 · 没有公开 · 反射 · platform | 读平台的**默认窗口容器名**（SDK 没有公开 getter，只能反射）。 |
| 56 | fun | `DefaultContainerName.resolve` | resolve · 取默认窗口容器名 · DefaultContainerName · platform | 取默认窗口容器名。 |
| 71 | fun | `DefaultContainerName.readName` | read · name · DefaultContainerName · platform |  |

### `DeviceStatus.kt`

`app/src/main/java/com/spacetraveler/platform/DeviceStatus.kt`

> 设备状态的**中立快照**：电量 + WiFi 信号。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `DeviceStatus` | device · status · 中立快照 · 设备状态 · 立快照 · 电量 · 信号 · platform | 设备状态的**中立快照**：电量 + WiFi 信号。 |
| 20 | val | `batteryPercent` | battery · percent · platform |  |
| 21 | val | `batteryCharging` | battery · charging · platform |  |
| 22 | val | `wifiSignalLevel` | wifi · signal · level · platform |  |
| 23 | val | `wifiRssiDbm` | wifi · rssi · dbm · platform |  |
| 31 | val | `WIFI_SIGNAL_LEVELS` | wifi · signal · levels · 状态条上画几条弧 · platform | WiFi 图标的格数上限（= 状态条上画几条弧）。 |
| 48 | fun | `wifiSignalLevelFromRssi` | wifi · signal · level · from · rssi · 信号格数 · platform | RSSI（dBm）→ 信号格数（0..4）。 |

### `DeviceStatusMonitor.kt`

`app/src/main/java/com/spacetraveler/platform/DeviceStatusMonitor.kt`

> 设备状态的**平台适配层**：订阅电量与 WiFi 信号，产出 [DeviceStatus] 流。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 51 | class | `DeviceStatusMonitor` | device · status · monitor · 平台适配层 · 设备状态 · 订阅电量 · 信号 · 产出 · platform | 设备状态的**平台适配层**：订阅电量与 WiFi 信号，产出 [DeviceStatus] 流。 |
| 70 | fun | `DeviceStatusMonitor.start` | start · 开始订阅 · DeviceStatusMonitor · platform | 开始订阅。 |
| 78 | fun | `DeviceStatusMonitor.stop` | stop · DeviceStatusMonitor · platform | 停止订阅并释放平台回调。 |
| 98 | fun | `DeviceStatusMonitor.startBattery` | start · battery · DeviceStatusMonitor · platform | -----------------------------------------------------------… |
| 103 | fun | `onReceive` | receive · platform |  |
| 129 | fun | `DeviceStatusMonitor.applyBattery` | apply · battery · 解析一条电池广播 · DeviceStatusMonitor · platform | 解析一条电池广播。 |
| 147 | fun | `DeviceStatusMonitor.startWifi` | start · wifi · DeviceStatusMonitor · platform | -----------------------------------------------------------… |
| 163 | fun | `onCapabilitiesChanged` | capabilities · changed · platform |  |
| 170 | fun | `onLost` | lost · platform |  |
| 192 | fun | `DeviceStatusMonitor.applyWifiCapabilities` | apply · wifi · capabilities · DeviceStatusMonitor · platform | 从网络能力里取 RSSI。 |
| 200 | fun | `DeviceStatusMonitor.readRssi` | read · rssi · DeviceStatusMonitor · platform |  |
| 218 | fun | `DeviceStatusMonitor.applyWifiRssi` | apply · wifi · rssi · 写入一档 · 连接 · DeviceStatusMonitor · platform | 写入一档 RSSI；`null` 表示当前没有 WiFi 连接。 |

### `EmulatorRuntime.kt`

`app/src/main/java/com/spacetraveler/platform/EmulatorRuntime.kt`

> 判断当前运行环境是不是模拟器，用于选**默认**画质档。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | object | `EmulatorRuntime` | emulator · runtime · 默认 · 画质档 · platform | 判断当前运行环境是不是模拟器，用于选**默认**画质档。 |
| 42 | fun | `EmulatorRuntime.classify` | classify · 纯函数 · 判断像不像模拟器 · EmulatorRuntime · platform | 纯函数：给一组系统特征字符串，判断像不像模拟器。 |
| 63 | fun | `EmulatorRuntime.isEmulator` | emulator · EmulatorRuntime · platform | 当前设备是不是模拟器。 |

### `LaunchActivity.kt`

`app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 5 | class | `LaunchActivity` | launch · activity · platform |  |

### `PerfTrace.kt`

`app/src/main/java/com/spacetraveler/platform/PerfTrace.kt`

> 给一帧里的关键子步骤打 Perfetto / Systrace 切片。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 49 | fun | `perfTrace` | perf · trace · 切片 · platform | 给一帧里的关键子步骤打 Perfetto / Systrace 切片。 |
| 70 | object | `FrameSectionRecorder` | frame · section · recorder · platform | 帧切片耗时累计器（只在 [ENABLE_FRAME_SECTIONS] 打开时工作）。 |
| 74 | fun | `FrameSectionRecorder.reset` | reset · FrameSectionRecorder · platform | 清空上一帧的累计；由帧循环在推进飞行之前调用。 |
| 77 | fun | `FrameSectionRecorder.add` | add · 记一段耗 · 纳秒 · FrameSectionRecorder · platform | 记一段耗时（纳秒）；同名切片在同一帧内累加（例如逐窗循环里的同一个切片）。 |
| 87 | fun | `FrameSectionRecorder.drainTopSections` | drain · top · sections · 格式化成 · 毫秒 · 顿号连接 · FrameSectionRecorder · platform | 取走本帧最贵的 [count] 段，格式化成 `名=毫秒` 用顿号连接。 |
| 100 | val | `ENABLE_PERF_TRACE` | enable · perf · trace · platform | 性能切片总开关。 |
| 108 | val | `ENABLE_FRAME_SECTIONS` | enable · frame · sections · platform | 帧切片自计时开关。 |

### `QuatMath.kt`

`app/src/main/java/com/spacetraveler/platform/QuatMath.kt`

> 空间几何小工具。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | fun | `quatFromTo` | quat · from · 转到 · platform | 求把方向 [from] 转到 [to] 所需的最小旋转。 |
| 40 | val | `PARALLEL_DOT_EPSILON` | parallel · dot · epsilon · 判定 · 两个方向平行 · 阈值 · platform | 判定"两个方向平行"的阈值。 |
| 59 | fun | `quatFromBasis` | quat · from · basis · 正交右手基 · 由一组 · 局部轴 · 世界方向 · 构造四元数 · platform | 由一组**正交右手基**（局部轴 → 世界方向）构造四元数。 |
| 106 | fun | `rotateVector` | rotate · vector · platform | 用一个单位四元数旋转一个方向向量（`q · v · q⁻¹`）。 |

### `SpatialApplication.kt`

`app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt`

> 应用进程入口（组合根：只在这里装配进程级的东西）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `SpatialApplication` | spatial · application · 进程入口 · 组合根 · platform | 应用进程入口（组合根：只在这里装配进程级的东西）。 |
| 16 | fun | `SpatialApplication.onCreate` | create · SpatialApplication · platform |  |

### `VectorBridge.kt`

`app/src/main/java/com/spacetraveler/platform/VectorBridge.kt`

> 本项目几何类型 `Vec3` 与 SDK `Vector3` 之间的**唯一**换算处。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | fun | `toVec3` | vec3 · 向量 · 本项目向量 · 单位约定相同 · 坐标 · platform | SDK 向量 → 本项目向量（单位约定相同：米，Stage 坐标）。 |
| 26 | fun | `toVector3` | vector3 · 本项目向量 · 向量 · 单位约定相同 · 坐标 · platform | 本项目向量 → SDK 向量（单位约定相同：米，Stage 坐标）。 |
| 35 | fun | `toDoubleVec3` | double · vec3 · 向量 · 双精度向量 · platform | SDK 向量 → 双精度向量。 |
| 43 | fun | `toDoubleVec3` | double · vec3 · 单精度向量 · 双精度向量 · platform | 单精度向量 → 双精度向量（`Vec3` 是 `Float`）。 |
| 46 | fun | `toVector3` | vector3 · 双精度向量 · 向量 · 降精度 · platform | 双精度向量 → SDK 向量（最后交给 ECS 时才降精度）。 |
| 54 | fun | `toVec3` | vec3 · 双精度向量 · 本项目单精度向量 · platform | 双精度向量 → 本项目单精度向量。 |

### `EmulatorRuntimeTest.kt`（测试）

`app/src/test/java/com/spacetraveler/platform/EmulatorRuntimeTest.kt`

> 模拟器判定的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `EmulatorRuntimeTest` | emulator · runtime · test · platform | 模拟器判定的回归锁。 |

### `WifiSignalLevelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/platform/WifiSignalLevelTest.kt`

> [wifiSignalLevelFromRssi] 的阈值表测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `WifiSignalLevelTest` | wifi · signal · level · test · 阈值表测试 · platform | [wifiSignalLevelFromRssi] 的阈值表测试。 |

## `room`（6 文件 · 126 声明）

### `MeshRoomScan.kt`

`app/src/main/java/com/spacetraveler/room/adapter/MeshRoomScan.kt`

> 从 `sense` 的**空间网格**（[MeshAnchor]）里提取墙面，产出 [RoomScan]。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 50 | fun | `fromMesh` | from · mesh · 空间网格 · 里提取墙面 · 产出 · room | 从 `sense` 的**空间网格**（[MeshAnchor]）里提取墙面，产出 [RoomScan]。 |
| 163 | fun | `pickHorizontal` | pick · horizontal · room | 每个种类挑一块承载面。 |
| 195 | class | `WallCluster` | wall · cluster · room | 一个共面三角形簇的累积器。 |
| 197 | val | `normal` | normal · room | 规范化定向后的单位法线（主轴分量为正）。 |
| 199 | val | `referenceOffset` | reference · offset · 参考平面偏移 · room | 参考平面偏移：`n · p = referenceOffset`。 |
| 221 | fun | `WallCluster.accepts` | accepts · 参考平面 · 同簇判据 · 法线夹角约 · 不超过 · WallCluster · room | 同簇判据：法线夹角约 14° 内 + 离**参考平面**不超过 [PLANE_DISTANCE_TOLERANCE_M… |
| 226 | fun | `WallCluster.absorb` | absorb · 矩形 · WallCluster · room | 把一个三角形的三个顶点并入竖直范围、u/v 矩形、面积与面积加权重心。 |
| 250 | fun | `WallCluster.meanOffset` | mean · offset · WallCluster · room |  |
| 253 | fun | `WallCluster.coveredSpan` | covered · span · WallCluster · room | 最长的一段连续墙面（米，`uMin to uMax`）；合并时允许 [U_INTERVAL_GAP_M] 的缝。 |
| 284 | fun | `WallCluster.patchesRelativeTo` | patches · relative · 三角形 · 矩形 · WallCluster · room | 三角形 u/v 矩形，坐标相对给定中心，供 [WallPlane.patches] 使用。 |
| 295 | fun | `WallCluster.isUsableWall` | usable · wall · 面积 · 宽度 · WallCluster · room | 面积、宽度、高度三项都达标才算"一面能装东西的墙"。 |
| 303 | fun | `WallCluster.centerPoint` | center · point · 坐标 · 竖直范围中点 · WallCluster · room | 簇的中心点（米，Stage 坐标）：连续段的中点 + 竖直范围中点。 |
| 316 | fun | `WallCluster.toWallPlane` | wall · plane · 转成 · WallCluster · room | 转成 [WallPlane]。 |
| 357 | fun | `WallCluster.centerXZ` | center · WallCluster · room | 墙面簇在水平面上的中心点，只用来判断"墙面在不在这一间屋"。 |
| 367 | class | `FloorRect` | floor · rect · room | 一块地板在水平面上的投影矩形。 |
| 368 | val | `minX` | min · room |  |
| 369 | val | `maxX` | max · room |  |
| 370 | val | `minZ` | min · room |  |
| 371 | val | `maxZ` | max · room |  |
| 373 | fun | `FloorRect.contains` | contains · FloorRect · room |  |
| 381 | fun | `FloorRect.describe` | describe · FloorRect · room |  |
| 386 | fun | `of` | room | 由地板锚点的世界顶点求水平包围盒。 |
| 403 | fun | `containingOrigin` | containing · origin · room | 取包含原点的地板（玩家站在原点上）；没有包含的就取离原点最近的一块。 |
| 407 | fun | `distanceToOrigin` | distance · origin · room |  |
| 421 | fun | `dominantSemantic` | dominant · semantic · 主导语义 · 个网格锚点 · room | 这个网格锚点的**主导语义**：出现次数最多的标签。 |
| 428 | fun | `triangleNormal` | triangle · normal · 三角形单位法线 · 退化三角形 · 面积 · 返回 · 避免 · room | 三角形单位法线；退化三角形（面积为 0）返回 null，避免 `normalize()` 出 NaN。 |
| 434 | fun | `triangleArea` | triangle · area · 三角形面积 · room | 三角形面积（叉积模长的一半）。 |
| 443 | fun | `canonicalizeNormal` | canonicalize · normal · 法线定向成 · room | 把法线定向成"主轴分量为正"。 |
| 459 | val | `STRUCTURAL_SEMANTICS` | structural · semantics · room | 允许参与墙面计算的语义：墙、门（门洞两侧仍是墙）、窗。 |
| 462 | val | `SEMANTIC_FLOOR` | semantic · floor · 界定 · 水平承载面 · room | 地板的语义名，用于界定"玩家所在的这一间屋"与水平承载面。 |
| 465 | val | `SEMANTIC_CEILING` | semantic · ceiling · 头顶 · 一面 · room | 天花板的语义名；有它才能把舷窗装到"头顶"那一面。 |
| 468 | val | `SEMANTIC_NONE` | semantic · none · room | 语义缺失时的占位名。 |
| 471 | val | `FOOTPRINT_MARGIN_M` | footprint · margin · 判定 · room | 判定"墙面中心在屋里"时给地板矩形加的外扩量（米）：墙心正好压在边界上。 |
| 474 | val | `MIN_TRIANGLE_AREA_M2` | min · triangle · area · room | 三角形最小面积：小于它多半是网格噪声，参与聚类只会把平面偏移拉歪。 |
| 477 | val | `VERTICAL_NORMAL_MAX_Y` | vertical · normal · max · 竖直面判据 · room | 竖直面判据：`\|n.y\|` 上限。 |
| 480 | val | `NORMAL_DOT_EPSILON` | normal · dot · epsilon · 同簇法线阈值 · room | 同簇法线阈值：0.97 ≈ 14°。 |
| 483 | val | `PLANE_DISTANCE_TOLERANCE_M` | plane · distance · tolerance · 参考平面 · 同簇平面偏移容差 · 误差不累积 · 覆盖网格量化误差 · room | 同簇平面偏移容差（米）：与**参考平面**比，误差不累积；6 cm 覆盖网格量化误差。 |
| 491 | val | `U_INTERVAL_GAP_M` | interval · gap · room | 合并 u 区间时允许的缝（米）。 |
| 494 | val | `MIN_WALL_AREA_M2` | min · wall · area · 平方米 · room | 成墙最小面积（平方米）：一排家具侧面也可能竖直，但没有这么大的连续面。 |
| 497 | val | `MIN_WALL_WIDTH_M` | min · wall · width · 舷窗宽 · room | 成墙最小宽度（米）：舷窗宽 1.2 m，太窄的墙装上会超出墙角。 |
| 500 | val | `MIN_WALL_HEIGHT_M` | min · wall · height · 到顶 · room | 成墙最小高度（米）：舷窗从窗台 0.95 m 到顶 1.75 m，墙面至少要覆盖这段。 |
| 503 | val | `DEGENERATE_LENGTH_EPSILON` | degenerate · length · epsilon · room | 叉积模长小于它就当退化三角形。 |
| 505 | val | `TAG_MESH_SCAN` | tag · mesh · scan · room |  |

### `PlaneHorizontalSurfaces.kt`

`app/src/main/java/com/spacetraveler/room/adapter/PlaneHorizontalSurfaces.kt`

> 从 `sense` 的**平面锚点**里取水平承载面（地板 / 天花板）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 53 | fun | `horizontalSurfacesFromPlanes` | horizontal · surfaces · from · planes · 平面锚点 · 里取水平承载面 · 地板 · 天花板 · room | 从 `sense` 的**平面锚点**里取水平承载面（地板 / 天花板）。 |
| 74 | fun | `horizontalKind` | horizontal · kind · room | 这个平面锚点是不是水平承载面，是的话属于哪一种。 |
| 96 | fun | `toHorizontalSurface` | horizontal · surface · 平面锚点转成 · 四个角转到 · room | 把平面锚点转成 [HorizontalSurface]：四个角转到 Stage 坐标后取轴对齐包围盒。 |
| 127 | fun | `pickPlaneHorizontal` | pick · plane · horizontal · 本房间 · room | 每个种类挑一块：优先包住玩家脚下原点的那块（本房间），否则取面积最大的一块。 |
| 142 | val | `HORIZONTAL_AXIS_MAX_Y` | horizontal · axis · max · 面内轴水平判据 · room | 面内轴水平判据：`\|axis.y\|` 上限。 |

### `RoomScanSources.kt`

`app/src/main/java/com/spacetraveler/room/adapter/RoomScanSources.kt`

> 房间扫描的**数据来源**：把 `sense` 的平面锚点 / 空间网格翻成 [`RoomScan`]。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 56 | fun | `loadRoomScan` | load · room · scan · 环境空间网格 | 取一份房间扫描数据，默认来自 [RoomSource.MESH]（环境空间网格）。 |
| 84 | fun | `supplementHorizontals` | supplement · horizontals · 网格扫描缺的水平承载面 · 平面检测补齐 · room | 用平面检测补齐**网格扫描缺的水平承载面**（实测缺的是天花板）。 |
| 131 | fun | `meshRoomScan` | mesh · room · scan · 降级到平面检测 | 取空间网格的房间数据；网格拿不到或算不出墙时**降级到平面检测**。 |
| 168 | fun | `senseRoomScan` | sense · room · scan · 平面房间数据 | 取 `sense` 的平面房间数据；没有可用墙时返回空扫描（不是假房间）。 |
| 199 | fun | `logMerge` | log · merge · 不写日志 · room | 合并共面碎片并打一行日志（合并本身在模型层，不写日志）。 |
| 228 | fun | `fromSense` | from · sense · room | 从 `sense` 的平面锚点构造房间扫描数据。 |
| 267 | class | `RoomSource` | room · source | 取一份房间扫描数据。 |
| 275 | val | `TAG_ROOM` | tag · room |  |
| 278 | val | `SENSE_POLL_INTERVAL_MS` | sense · poll · interval · 一致 · room | `sense` 拿墙的轮询间隔与总超时（与 PlaneProbe 一致）。 |
| 279 | val | `SENSE_TIMEOUT_MS` | sense · timeout · room |  |
| 289 | val | `HORIZONTAL_PLANE_TIMEOUT_MS` | horizontal · plane · timeout · 毫秒 · room | 补齐水平承载面的等待上限（毫秒）。 |
| 292 | val | `HORIZONTAL_PLANE_POLL_INTERVAL_MS` | horizontal · plane · poll · interval · 毫秒 · 足够跟 · room | 补齐水平承载面的轮询间隔（毫秒）：平面是整批出现的，0.5 s 足够跟上。 |

### `HorizontalSurface.kt`

`app/src/main/java/com/spacetraveler/room/HorizontalSurface.kt`

> 一块**水平承载面**的种类。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 11 | class | `HorizontalKind` | horizontal · kind · 水平承载面 · 一块 · 种类 · room | 一块**水平承载面**的种类。 |
| 48 | class | `HorizontalSurface` | horizontal · surface · 一块水平承载面 · 地板 · 天花板 · 同构 · 法线 · 面内两轴 · 半宽高 · room | 一块水平承载面（地板 / 天花板），与 [WallPlane] 同构：中心 + 法线 + 面内两轴 + 半宽高。 |
| 49 | val | `kind` | kind · room |  |
| 50 | val | `center` | center · room |  |
| 51 | val | `halfWidth` | half · width · room |  |
| 52 | val | `halfHeight` | half · height · room |  |
| 53 | val | `semantics` | semantics · room |  |
| 73 | fun | `HorizontalSurface.contains` | contains · 平面坐标 · HorizontalSurface · room | 面内水平位置是否落在面上（米，平面坐标）。 |
| 82 | fun | `HorizontalSurface.containsWorldXZ` | contains · world · 坐标 · HorizontalSurface · room | 世界坐标里的水平位置是否落在面内（米，Stage 坐标）。 |
| 97 | fun | `of` | 构造承载面 · room | 由一组落在同一水平面上的顶点求包围盒，构造承载面。 |

### `RoomScan.kt`

`app/src/main/java/com/spacetraveler/room/RoomScan.kt`

> 墙面上一块**真实有网格**的矩形补丁（米），坐标相对所在 [WallPlane] 的中心。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 11 | class | `WallPatch` | wall · patch · 真实有网格 · 墙面上一块 · 矩形补丁 · room | 墙面上一块**真实有网格**的矩形补丁（米），坐标相对所在 [WallPlane] 的中心。 |
| 13 | val | `minU` | min · room | 补丁在墙面坐标系里的左边界（米，相对墙心，沿 `right`）。 |
| 15 | val | `maxU` | max · 右边界 · room | 右边界（米）。 |
| 17 | val | `minV` | min · 边界 · room | 下边界（米，相对墙心，沿 `surfaceUp`）。 |
| 19 | val | `maxV` | max · 边界 · room | 上边界（米）。 |
| 22 | fun | `WallPatch.contains` | contains · 扩容差 · WallPatch · room | 点 `(u, v)` 是否落在补丁内（[margin] 为外扩容差，米）。 |
| 40 | class | `WallPlane` | wall · plane · 一面墙 · room | 一面墙。 |
| 42 | val | `center` | center · 墙面中心点 · 世界坐标 · room | 墙面中心点（米，世界坐标）。 |
| 44 | val | `normal` | normal · room | 墙面朝向房间内侧的单位法线。 |
| 46 | val | `halfWidth` | half · width · room | 该墙沿 [right] 方向的半宽（米）。 |
| 48 | val | `halfHeight` | half · height · room | 该墙沿竖直方向的半高（米）。 |
| 50 | val | `semantics` | semantics · 语义标签 · room | 语义标签，对齐 `sense` 的 `SemanticLabelType.WALL`。 |
| 56 | val | `patches` | patches · 坐标相 · room | 真实网格覆盖的补丁（坐标相对 [center]）。 |
| 72 | fun | `WallPlane.canHost` | can · host · 舷窗高 · WallPlane · room | 窗心离地高度内是否放得下（舷窗高 0.8 m，中心 1.35 m）。 |
| 80 | fun | `WallPlane.surfaceU` | surface · WallPlane · room | 点 [point] 在墙面内的水平参数（米，沿 [right]，相对 [center]）。 |
| 83 | fun | `WallPlane.surfaceV` | surface · WallPlane · room | 点 [point] 在墙面内的竖直参数（米，沿 [surfaceUp]，相对 [center]）。 |
| 86 | fun | `WallPlane.clampU` | clamp · 留出 · 缩量 · WallPlane · room | 把水平参数夹进墙面的实际宽度（`±halfWidth`，再留出 [insetU] 内缩量）。 |
| 96 | fun | `WallPlane.pointAtSurface` | point · surface · 水平参数 · 世界高度 · WallPlane · room | 墙面上的一个点：水平参数 [u]（米）+ 世界高度 [height]（米）。 |
| 114 | fun | `WallPlane.clampIntoSurface` | clamp · into · surface · 这面墙的实际矩形范围 · 坐标 · WallPlane · room | 把墙面上的一个点夹进**这面墙的实际矩形范围**内（米，Stage 坐标）。 |
| 127 | fun | `WallPlane.clampedWindowCenterY` | clamped · window · center · 窗心高度 · 坐标 · 优先 · 窗台高 · 窗高 · WallPlane · room | 窗心高度（米，Stage 坐标）：优先用 `窗台高 + 窗高/2`，放不下时在墙面竖直范围内居中。 |
| 143 | fun | `WallPlane.surfaceVAtHeight` | surface · height · 世界高度 · WallPlane · room | 世界高度 [height]（米）处的竖直参数（米，相对 [center]）。 |
| 151 | fun | `WallPlane.distanceToSurface` | distance · surface · 矩形范围内 · 矩形范围 · 近距离 · WallPlane · room | 点 [point] 到这面墙**矩形范围内**的最近距离（米）。 |
| 158 | fun | `WallPlane.containsWindow` | contains · window · 窗框 · 完整落 · WallPlane · room | 窗框（宽 [windowWidth]、高 [windowHeight]、中心 [windowCenter]）是否完整落… |
| 177 | fun | `WallPlane.windowCoverage` | window · coverage · WallPlane · room | 窗框矩形被真实网格覆盖的比例（0..1）。 |
| 200 | fun | `WallPlane.bestWindowU` | best · window · 网格覆盖率最高 · 附近找一个 · 窗心水平位置 · WallPlane · room | 在 [desiredU] 附近找一个**网格覆盖率最高**的窗心水平位置。 |
| 231 | val | `AXIS_EPSILON_M` | axis · epsilon · room | 矩形包含判定的浮点容差（米）：窗心正好压边时不应算失败。 |
| 239 | val | `MIN_SURFACE_UP_Y` | min · surface · 分量下限 · room | [WallPlane.surfaceUp] 的 y 分量下限。 |
| 242 | val | `COVERAGE_SAMPLES_U` | coverage · samples · 覆盖率采样网格 · room | 覆盖率采样网格：5 列 × 3 行。 |
| 243 | val | `COVERAGE_SAMPLES_V` | coverage · samples · room |  |
| 246 | val | `PATCH_CONTAINS_MARGIN_M` | patch · contains · margin · room | 判断采样点是否落在补丁内时的外扩容差（米）：补丁之间本来就留缝。 |
| 249 | val | `COVERAGE_SEARCH_RADIUS_M` | coverage · search · radius · room | 找高覆盖位置的搜索半径与步长（米）。 |
| 250 | val | `COVERAGE_SEARCH_STEP_M` | coverage · search · step · room |  |
| 253 | val | `COVERAGE_IMPROVE_EPSILON` | coverage · improve · epsilon · 覆盖率认定 · 小提升量 · room | 覆盖率认定为"更好"的最小提升量：避免在等值位置之间来回跳。 |
| 265 | class | `RoomScan` | room · scan · 一份 · 房间扫描数据 | 一份「房间扫描数据」。 |
| 267 | val | `source` | source · 日志区分真假扫描 · room | 数据来源标识，用于日志区分真假扫描。 |
| 269 | val | `walls` | walls · 全部墙面 · room | 全部墙面（已做过共面碎片合并，见 [merged]）。 |
| 276 | val | `horizontalSurfaces` | horizontal · surfaces · 水平承载面 · 地板 · 天花板 · room | 水平承载面（地板 / 天花板）。 |
| 279 | fun | `RoomScan.horizontalSurface` | horizontal · surface · 房间没有扫到 · RoomScan · room | 取指定种类的水平承载面；房间没有扫到（或这台设备不给）时为 null。 |
| 283 | fun | `RoomScan.area` | area · 墙面积 · 平方米 · RoomScan · room | 墙面积（平方米），用于在距离相近时优先选大墙（窗框不容易压到墙角）。 |
| 309 | fun | `RoomScan.bestWall` | best · wall · 离玩家最近、且放得下的那面墙 · RoomScan · room | 挑出最适合装舷窗的墙：**离玩家最近、且放得下的那面墙**。 |
| 376 | fun | `RoomScan.noseWall` | nose · wall · 面积最大、且朝向玩家 · 船头墙 · 朝向玩家 · 面墙 · 正前方 · 优先 · RoomScan · room | 船头墙：**面积最大、且朝向玩家**的那面墙（正前方 ±[NOSE_WALL_MAX_FACING_DEG] 内优先）。 |
| 401 | fun | `RoomScan.facingAngleDegrees` | facing · angle · degrees · 正前方 · RoomScan · room | 墙面离玩家视野中心的水平夹角（度，0 = 正前方）。 |
| 446 | fun | `merged` | merged · 共面碎片 · room | 把**共面碎片**合并成整面墙。 |
| 554 | val | `NORMAL_DOT_EPSILON` | normal · dot · epsilon · 判定 · 同一面墙 · 法线阈值 · room | 判定"同一面墙"的法线阈值：`dot > 0.99` ≈ 8° 以内。 |
| 557 | val | `PLANE_DISTANCE_TOLERANCE_M` | plane · distance · tolerance · 判定 · 同一面墙 · 平面距离容差 · room | 判定"同一面墙"的平面距离容差（米）。 |
| 560 | val | `FRONT_HALF_SPACE_MIN_DISTANCE_M` | front · half · space · min · distance · 选墙 · 水平距离阈值 · room | 选墙时"也算在正前方"的水平距离阈值（米）：墙贴到脚下时方向没有意义。 |
| 568 | val | `FACING_BUCKET_DEG` | facing · bucket · deg · room | 朝向比较的量化粒度（度）。 |
| 576 | val | `MIN_NOSE_WALL_HEIGHT_M` | min · nose · wall · height · 船头墙 · 整墙风挡 · room | 船头墙（整墙风挡）要求的最低墙高（米）。 |
| 584 | val | `NOSE_WALL_MAX_FACING_DEG` | nose · wall · max · facing · deg · room | 船头墙允许偏离玩家视野中心的水平夹角（度）。 |
| 592 | val | `MIN_HOST_COVERAGE` | min · host · coverage · 宿主 · 低网格覆盖率 · room | 一面墙要能被选为"宿主"的最低网格覆盖率。 |
| 595 | val | `MERGE_GAP_TOLERANCE_M` | merge · gap · tolerance · 墙角 · 另一面墙 · room | 合并碎片时允许的投影间隙（米）：墙角 / 家具打断留下的缝不能被当成"另一面墙"。 |
| 598 | fun | `describe` | describe · 供调试打印 · 位置 · 法线 · 尺寸 · room | 供调试打印用：一面墙的一行摘要（位置、法线、尺寸）。 |
| 604 | fun | `describe` | describe · 供调试打印 · 面内高 · room | 供调试打印用：一块水平承载面的一行摘要（尺寸是面内宽 × 面内高）。 |
| 610 | fun | `round2` | round2 · 日志保留两位小数 · room | 日志保留两位小数。 |

### `RoomScanSnapTest.kt`（测试）

`app/src/test/java/com/spacetraveler/room/RoomScanSnapTest.kt`

> 舷窗"吸附到墙上"的几何测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `RoomScanSnapTest` | room · scan · snap · test · 舷窗 · 吸附到墙 · 几何测试 | 舷窗"吸附到墙上"的几何测试。 |
| 21 | fun | `RoomScanSnapTest.frontWall` | front · wall · 正前方 · RoomScanSnapTest · room | 正前方 3 m 处、法线朝玩家的一面 6 × 3 m 的墙。 |

## `settings`（4 文件 · 27 声明）

### `FoveationSettings.kt`

`app/src/main/java/com/spacetraveler/settings/FoveationSettings.kt`

> 分级渲染的玩家设置**：注视分区开关与注视区半角（P/2）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | class | `FoveationSettings` | foveation · settings | 分级渲染的玩家设置**：注视分区开关与注视区半角（P/2）。 |
| 88 | fun | `FoveationSettings.setGazePartitionEnabled` | set · gaze · partition · enabled · 打开 · 关闭注视分区 · FoveationSettings · settings | 打开 / 关闭注视分区。 |
| 101 | fun | `FoveationSettings.setGazeHalfAngleDeg` | set · gaze · half · angle · deg · 设置注视区半角 · FoveationSettings · settings | 设置注视区半角。 |
| 116 | fun | `FoveationSettings.nudgeGazeHalfAngleDeg` | nudge · gaze · half · angle · deg · 按步长增减半角 · 平板 · FoveationSettings · settings | 按步长增减半角（平板上的 − / + 按钮走这里）。 |
| 129 | fun | `FoveationSettings.setEyeTrackingAvailable` | set · eye · tracking · available · FoveationSettings · settings | 标记设备是否给眼动数据（组合根探测到之后调用）。 |
| 142 | fun | `FoveationSettings.gazePartitionLabel` | gaze · partition · label · 状态行 · 全角 · FoveationSettings · settings | 状态行用：`开 · 15.0°（全角 30.0°）` / `关`。 |
| 155 | fun | `FoveationSettings.gazeHalfAngleLabel` | gaze · half · angle · label · 半角读数 · 全角 · FoveationSettings · settings | 半角读数：`15.0°（全角 30.0°）`。 |
| 181 | val | `GAZE_HALF_ANGLE_MIN_DEG` | gaze · half · angle · min · deg · 全角 · settings | 注视区半角的下限（度）= 全角 10°。 |
| 189 | val | `GAZE_HALF_ANGLE_MAX_DEG` | gaze · half · angle · max · deg · 全角 · settings | 注视区半角的上限（度）= 全角 60°。 |
| 192 | val | `GAZE_HALF_ANGLE_STEP_DEG` | gaze · half · angle · step · deg · 全角 · settings | 注视区半角的步长（度）：0.5° = 全角 1°，足够细也足够快点到。 |
| 202 | fun | `snapGazeHalfAngleDeg` | snap · gaze · half · angle · deg · settings | 把半角吸附到步长网格并钳制到 [GAZE_HALF_ANGLE_MIN_DEG]..[GAZE_HALF_ANGLE_… |

### `NavSphereSettings.kt`

`app/src/main/java/com/spacetraveler/settings/NavSphereSettings.kt`

> 导航球面的**玩家设置**：球半径、是否显示飞船标定物。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 37 | class | `NavSphereSettings` | nav · sphere · settings · 玩家设置 · 导航球面 · 球半径 · 显示飞船标定物 | 导航球面的**玩家设置**：球半径、是否显示飞船标定物。 |
| 82 | fun | `NavSphereSettings.setRadius` | set · radius · 设置球半径 · NavSphereSettings · settings | 设置球半径。 |
| 99 | fun | `NavSphereSettings.nudgeRadius` | nudge · radius · 按步长增减半径 · 平板 · NavSphereSettings · settings | 按步长增减半径（平板上的 − / + 按钮走这里）。 |
| 111 | fun | `NavSphereSettings.setAnchorVisible` | set · anchor · visible · 显示 · 隐藏飞船标定物 · NavSphereSettings · settings | 显示 / 隐藏飞船标定物。 |
| 119 | fun | `NavSphereSettings.radiusLabel` | radius · label · 状态行 · NavSphereSettings · settings | 状态行用：`5.00 m`（两位小数方便看出步长吸附的结果）。 |
| 127 | fun | `NavSphereSettings.setTargetVisibleHalfAngle` | set · target · visible · half · angle · 设置目标可见范围 · 半角 · NavSphereSettings · settings | 设置目标可见范围（半角）。 |
| 141 | fun | `NavSphereSettings.nudgeTargetVisibleHalfAngle` | nudge · target · visible · half · angle · 平板 · NavSphereSettings · settings | 按步长增减目标可见范围（平板的 − / + 按钮走这里）。 |
| 152 | fun | `NavSphereSettings.setTargetVisiblePreview` | set · target · visible · preview · 拖拽态 · NavSphereSettings · settings | 拖拽态：`true` = 手指按在滑块上（组合根据此画预览圆）。 |
| 159 | fun | `NavSphereSettings.targetVisibleHalfAngleLabel` | target · visible · half · angle · label · 状态行 · 全角 · NavSphereSettings · settings | 状态行用：`15.0°（全角 30.0°）`。 |
| 203 | fun | `initialRadiusM` | initial · radius · 读半径 · settings | 读半径；默认值版本过期时写回新默认值。 |

### `SkyQualitySettings.kt`

`app/src/main/java/com/spacetraveler/settings/SkyQualitySettings.kt`

> 系统设置里的**星空画质档位**：唯一写者 + 持久化。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | class | `SkyQualitySettings` | sky · quality · settings · 星空画质档位 · 系统设置里 · 唯一写者 · 持久化 | 系统设置里的**星空画质档位**：唯一写者 + 持久化。 |
| 88 | fun | `SkyQualitySettings.select` | select · SkyQualitySettings · settings | 选择一档画质并持久化。 |
| 97 | fun | `SkyQualitySettings.markApplied` | mark · applied · 换贴图成功 · SkyQualitySettings · settings | 换贴图成功。 |
| 103 | fun | `SkyQualitySettings.markFailed` | mark · failed · 换贴图失败 · 解码失败 · 拒绝注册 · SkyQualitySettings · settings | 换贴图失败（解码失败 / GPU 拒绝注册）。 |
| 127 | fun | `defaultSkyQualityForRuntime` | default · sky · quality · for · runtime · 模拟器 · 真机 · settings | 本环境的默认档：模拟器 2K、真机 4K。 |

### `FoveationSettingsTest.kt`（测试）

`app/src/test/java/com/spacetraveler/settings/FoveationSettingsTest.kt`

> 注视区半角的吸附与钳制（纯函数，`FoveationSettings` 里唯一能脱离 Android 测的部分）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `FoveationSettingsTest` | foveation · settings · test · 纯函数 | 注视区半角的吸附与钳制（纯函数，`FoveationSettings` 里唯一能脱离 Android 测的部分）。 |

## `star`（19 文件 · 142 声明）

### `AccretionRing.kt`

`app/src/main/java/com/spacetraveler/star/AccretionRing.kt`

> 吸积盘的**程序化强度函数**（贴图由适配层逐纹素生成，本文件不碰 Bitmap）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | object | `AccretionRing` | accretion · ring · 程序化强度函数 · 吸积盘 · 本文件不碰 · star | 吸积盘的**程序化强度函数**（贴图由适配层逐纹素生成，本文件不碰 Bitmap）。 |
| 101 | fun | `AccretionRing.intensityAt` | intensity · 归一化半径 · AccretionRing · star | 归一化半径 [radius] 处的吸积盘强度。 |
| 134 | fun | `AccretionRing.streakFactor` | streak · factor · 角向条纹 · AccretionRing · star | 角向条纹（`1 ± 0.35`）：让盘面看起来在转、不是一张均匀的环。 |

### `StarAdapter.kt`

`app/src/main/java/com/spacetraveler/star/adapter/StarAdapter.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 44 | val | `TAG_STAR_ADAPTER` | tag · star · adapter · SDK 适配层 · 适配层 | `star` 域的 **SDK 适配层**：把纯网格数据与程序化强度函数交给平台。 |
| 51 | fun | `createStarMeshModel` | create · star · mesh · model · 星体网格 | 星体网格 → `MeshModel`。 |
| 87 | fun | `createStarMeshResource` | create · star · mesh · resource | 建星体某一层的网格资源。 |
| 96 | fun | `unitStarBoundingBox` | unit · star · bounding · box | 单位球的包围盒。 |
| 107 | fun | `starBillboardBoundingBox` | star · billboard · bounding · box · 按实际半边长给 | 公告板网格的包围盒（**按实际半边长给**）。 |
| 128 | fun | `createPhotosphereMaterial` | create · photosphere · material · 不透明 + 写深度 · 光球材质 · 不透明 · 写深度 · star | 光球材质：**不透明 + 写深度**。 |
| 146 | fun | `createGlowMaterial` | create · glow · material · 发光层材质 · 日冕 · 日珥 · 加法混合 · 不写深度 · star | 发光层材质（日冕 / 日珥）：加法混合、不写深度。 |
| 166 | fun | `createCoronaTexture` | create · corona · texture · 日冕 · 生成 · 贴图 · 灰度 · 强度写 · star | 生成**日冕**贴图（灰度，强度写在 RGB、alpha 恒为 255）。 |
| 207 | fun | `createAccretionRingTexture` | create · accretion · ring · texture · 吸积盘亮环 · 生成 · 贴图 · 灰度 · 强度写 · star | 生成**吸积盘亮环**贴图（灰度，强度写在 RGB、alpha 恒为 255）。 |
| 242 | fun | `createProminenceTexture` | create · prominence · texture · 日珥弧 · 生成 · 贴图 · 灰度 · 强度 · star | 生成**日珥弧**贴图（灰度，强度在 RGB）。 |
| 278 | fun | `coronaGlowColor` | corona · glow · color · star | 由恒星颜色推出日冕的发光色。 |
| 286 | fun | `prominenceGlowColor` | prominence · glow · color · 耀斑 · 发光色 · star | 由恒星颜色推出日珥（耀斑）的发光色：比日冕更亮更白，因为它是最热的等离子体。 |
| 290 | val | `CORONA_TEXTURE_SIZE_PX` | corona · texture · size · 日冕贴图边长 · 纹素 · star | 日冕贴图边长（纹素）。 |
| 293 | val | `PROMINENCE_TEXTURE_SIZE_PX` | prominence · texture · size · 日珥贴图边长 · 纹素 · star | 日珥贴图边长（纹素）。 |
| 296 | val | `CORONA_WHITENING` | corona · whitening · star | 日冕向白色的插值比例。 |
| 299 | val | `CORONA_BRIGHTNESS` | corona · brightness · 日冕整体亮度 · star | 日冕整体亮度（加法层的峰值增量）。 |
| 302 | val | `PROMINENCE_WHITENING` | prominence · whitening · star | 日珥向白色的插值比例。 |
| 305 | val | `PROMINENCE_BRIGHTNESS` | prominence · brightness · 日珥整体亮度 · star | 日珥整体亮度。 |
| 308 | val | `PROMINENCE_THICKNESS` | prominence · thickness · 归一化 · star | 日珥弧的线宽（归一化）。 |

### `StarLayer.kt`

`app/src/main/java/com/spacetraveler/star/adapter/StarLayer.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 90 | fun | `attachStarLayer` | attach · star · layer | 装配一颗星的三层实体。 |
| 198 | class | `StarLayerEntities` | star · layer · entities · 三层实体与其可变状态 · 一颗星 | 一颗星的**三层实体与其可变状态**。 |
| 199 | val | `parentWorld` | parent · world · star |  |
| 200 | val | `photosphere` | photosphere · star |  |
| 201 | val | `corona` | corona · star |  |
| 202 | val | `prominences` | prominences · star |  |
| 203 | val | `coronaMaterial` | corona · material · star |  |
| 204 | val | `prominenceMaterial` | prominence · material · star |  |
| 205 | val | `coronaColor` | corona · color · star |  |
| 206 | val | `prominenceColor` | prominence · color · star |  |
| 207 | val | `starSkyDirection` | star · sky · direction |  |
| 208 | val | `skyRootWorldM` | sky · root · world · star |  |
| 209 | val | `eyeWorldM` | eye · world · star |  |
| 211 | val | `approach` | approach · star | 抵达逼近的时间线：半径与到站距离的唯一真值（日志也要读它）。 |
| 213 | val | `prominencesVisible` | prominences · visible · star |  |
| 278 | fun | `StarLayerEntities.moveSkyRoot` | move · sky · root · 天球球心移动 · 天球跟眼 · StarLayerEntities · star | 天球球心移动了（天球跟眼：`PortholeSpace.followEye`）。 |
| 295 | fun | `StarLayerEntities.applySkyOrientation` | apply · sky · orientation · StarLayerEntities · star | 套用天球姿态：重算三层的位置与公告板朝向。 |
| 322 | fun | `StarLayerEntities.updateAnimation` | update · animation · 推进动画 · 光球自转 · 日冕 · 亮度脉动 · StarLayerEntities · star | 推进动画：光球自转 + 日冕 / 日珥绕自身法线慢转 + 亮度脉动。 |
| 342 | fun | `StarLayerEntities.setApproachProgress` | set · approach · progress · 只改距离，不改半径 · 改距离 · 不改半径 · StarLayerEntities · star | 设置抵达逼近的进度：**只改距离，不改半径**（见 [StarApproach]）。 |
| 362 | fun | `StarLayerEntities.setRenderPlacement` | set · render · placement · 不重建网格 · 角径保真 · StarLayerEntities · star | 超巡每帧位姿：距离与半径一起写（角径保真），**不重建网格**。 |
| 374 | fun | `StarLayerEntities.currentDistanceM` | current · distance · 超巡覆盖优先 · 由逼近进度换算 · StarLayerEntities · star | 当前眼睛到天体中心的距离（米）：超巡覆盖优先，否则由逼近进度换算。 |
| 378 | fun | `StarLayerEntities.currentRadiusM` | current · radius · 超巡覆盖优先 · StarLayerEntities · star | 当前光球渲染半径（米）：超巡覆盖优先。 |
| 386 | fun | `StarLayerEntities.applyLayout` | apply · layout · 缩放 · 公告板朝向 · StarLayerEntities · star | 重算三层的位置 / 缩放 / 公告板朝向。 |
| 428 | fun | `StarLayerEntities.applyRotations` | apply · rotations · StarLayerEntities · star | 写三个实体的四元数。 |
| 445 | fun | `StarLayerEntities.pulse` | pulse · 亮度脉动 · StarLayerEntities · star | 亮度脉动。 |
| 471 | fun | `StarLayerEntities.setVisible` | set · visible · 设置可见性 · 不释放资源 · StarLayerEntities · star | 设置可见性（离开行星系时隐藏，不释放资源）。 |
| 485 | fun | `StarLayerEntities.detach` | detach · 换星体 · StarLayerEntities · star | 把实体从场景里摘掉（换星体时用；网格与贴图由调用方按共享资源管理）。 |
| 491 | fun | `StarLayerEntities.setRotation` | set · rotation · StarLayerEntities · star |  |
| 504 | fun | `spinZ` | spin · 绕局部 · 轴转 · 四元数 · star | 绕局部 +Z 轴转 [angleDegrees] 的四元数。 |
| 510 | val | `PHOTOSPHERE_SPIN_DEG_PER_SECOND` | photosphere · spin · deg · per · second · 光球自转角速度 · star | 光球自转角速度（度/秒）。 |
| 513 | val | `CORONA_SPIN_DEG_PER_SECOND` | corona · spin · deg · per · second · 日冕自转角速度 · star | 日冕自转角速度（度/秒）。 |
| 516 | val | `PROMINENCE_PULSE_SECONDS` | prominence · pulse · seconds · 日珥脉动周期 · star | 日珥脉动周期（秒）。 |
| 519 | val | `PROMINENCE_PULSE_BASE` | prominence · pulse · base · 日珥脉动基准 · 基色原亮度 · star | 日珥脉动基准（1 = 基色原亮度）。 |
| 522 | val | `PROMINENCE_PULSE_AMPLITUDE` | prominence · pulse · amplitude · 日珥脉动幅度 · star | 日珥脉动幅度（±）。 |
| 525 | val | `CORONA_PULSE_SECONDS` | corona · pulse · seconds · 日冕脉动周期 · star | 日冕脉动周期（秒）。 |
| 528 | val | `CORONA_PULSE_BASE` | corona · pulse · base · 日冕脉动基准 · star | 日冕脉动基准。 |
| 531 | val | `CORONA_PULSE_AMPLITUDE` | corona · pulse · amplitude · 日冕脉动幅度 · star | 日冕脉动幅度（±）。 |
| 534 | val | `TWO_PI` | two · star | 2π。 |
| 537 | val | `GLOW_MATERIAL_INTENSITY` | glow · material · intensity · 材质基色里 · 亮度 · 基色 · star | 材质基色里"亮度"这一路的占位值：实际强度在顶点色/基色的 RGB 里，alpha 恒为 1。 |
| 540 | val | `STAR_PHOTOSPHERE_NAME` | star · photosphere · name · 光球实体名 | 光球实体名（出现在平台日志里，便于排查"哪一层没画出来"）。 |
| 543 | val | `STAR_CORONA_NAME` | star · corona · name · 日冕实体名 | 日冕实体名。 |
| 546 | val | `STAR_PROMINENCE_NAME` | star · prominence · name · 日珥实体名 | 日珥实体名。 |
| 554 | val | `BILLBOARD_LOCAL_NORMAL` | billboard · local · normal · star | 公告板网格在自身局部坐标里的法线。 |

### `PhotosphereSurfacePainter.kt`

`app/src/main/java/com/spacetraveler/star/PhotosphereSurfacePainter.kt`

> T2 曲壳带的**恒星光球**着色器：贴近恒星时，窗外看到的是一整片光球。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 49 | class | `PhotosphereSurfacePainter` | photosphere · surface · painter · 恒星光球 · 曲壳带 · 着色器 · 贴近恒星 · star | T2 曲壳带的**恒星光球**着色器：贴近恒星时，窗外看到的是一整片光球。 |
| 50 | val | `appearance` | appearance · star |  |
| 52 | val | `toBodyX` | body · star |  |
| 53 | val | `toBodyY` | body · star |  |
| 54 | val | `toBodyZ` | body · star |  |
| 69 | fun | `PhotosphereSurfacePainter.colorInto` | color · into · PhotosphereSurfacePainter · star | 该纹素的光球颜色。 |
| 117 | fun | `PhotosphereSurfacePainter.granulationFrequency` | granulation · frequency · 角频率 · 米粒组织 · PhotosphereSurfacePainter · star | 米粒组织的**角频率**（每弧度多少个特征）。 |
| 132 | fun | `PhotosphereSurfacePainter.granulationWeightForTexel` | granulation · weight · for · texel · 剩临边昏暗 · 全部米粒 · PhotosphereSurfacePainter · star | 米粒细节的权重（0 = 只剩临边昏暗，1 = 全部米粒）。 |
| 155 | fun | `PhotosphereSurfacePainter.octavesForTexel` | octaves · for · texel · PhotosphereSurfacePainter · star | 该纹素能表达的 octave 数。 |
| 164 | fun | `PhotosphereSurfacePainter.toBodyDirection` | body · direction · 方向 · 天体坐标方向 · 三行点积 · 转置矩阵乘向量 · PhotosphereSurfacePainter · star | Stage 方向 → 天体坐标方向（三行点积 = 转置矩阵乘向量）。 |

### `StarAnimationCadence.kt`

`app/src/main/java/com/spacetraveler/star/StarAnimationCadence.kt`

> 星体动画（自转 / 脉动）**写 ECS 的频率**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 50 | object | `StarAnimationCadence` | star · animation · cadence · 写 ECS 的频率 · 星体动画 · 自转 · 脉动 · 频率 | 星体动画（自转 / 脉动）**写 ECS 的频率**。 |
| 80 | fun | `StarAnimationCadence.shouldWrite` | should · write · StarAnimationCadence · star | 这一帧该不该写 ECS。 |

### `StarAppearance.kt`

`app/src/main/java/com/spacetraveler/star/StarAppearance.kt`

> 一颗恒星"长什么样"的全部输入。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `StarAppearance` | star · appearance · 一颗恒星 · 长什么样 · 全部输入 | 一颗恒星"长什么样"的全部输入。 |
| 23 | val | `baseColor` | base · color · star |  |
| 24 | val | `seed` | seed · star |  |
| 25 | val | `granulationAmplitude` | granulation · amplitude · star |  |
| 26 | val | `spotCoverage` | spot · coverage · star |  |
| 30 | fun | `StarAppearance.describe` | describe · StarAppearance · star | 表面扰动的种子是否一致（用于日志与单测，不参与渲染）。 |

### `StarApproach.kt`

`app/src/main/java/com/spacetraveler/star/StarApproach.kt`

> 抵达时的**逼近时间线**：光球半径恒定，变的只有"眼睛到天体中心的距离"。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 43 | class | `StarApproach` | star · approach · 逼近时间线 · 抵达 · 光球半径恒定 | 抵达时的**逼近时间线**：光球半径恒定，变的只有"眼睛到天体中心的距离"。 |
| 44 | val | `radiusM` | radius · star |  |
| 45 | val | `arrivalDistanceM` | arrival · distance · star |  |
| 46 | val | `startDistanceM` | start · distance · star |  |
| 79 | fun | `StarApproach.distanceAt` | distance · StarApproach · star | 某个进度下的眼睛距离（米）。 |
| 95 | fun | `StarApproach.halfAngleDegreesAt` | half · angle · degrees · StarApproach · star | 给定眼睛距离时的半角（度）。 |
| 111 | fun | `forArrival` | for · arrival · 到站半角 · 起点缩放 · star | 按"到站半角 + 起点缩放"生成一条时间线。 |
| 151 | fun | `easeOutCubic` | ease · out · cubic · 三次缓出 · star | 三次缓出：`1 − (1 − p)³`。 |

### `StarCorona.kt`

`app/src/main/java/com/spacetraveler/star/StarCorona.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | object | `StarCorona` | star · corona · 程序化强度函数 · 日冕 · 本文件不碰 | 日冕的**程序化强度函数**（贴图由适配层用这里的结果逐纹素生成，本文件不碰 Bitmap）。 |
| 70 | fun | `StarCorona.intensityAt` | intensity · 归一化半径 · StarCorona · star | 归一化半径 [radius] 处的日冕强度。 |
| 98 | fun | `StarCorona.streamerShape` | streamer · shape · 角向条纹形状 · 多个谐波叠加 · StarCorona · star | 角向条纹形状（0–1）：多个谐波叠加，再用幂次拉开对比。 |
| 131 | fun | `StarCorona.prominenceIntensityAt` | prominence · intensity · 耀斑 · 日珥 · StarCorona · star | 耀斑（日珥）弧的强度。 |
| 155 | fun | `StarCorona.smoothstep` | smoothstep · 端点一阶导 · StarCorona · star | smoothstep：`3t² − 2t³`，端点一阶导为 0。 |

### `StarLayerLayout.kt`

`app/src/main/java/com/spacetraveler/star/StarLayerLayout.kt`

> 星体各层的**几何布局**（纯数学，可单测）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 47 | object | `StarLayerLayout` | star · layer · layout · 几何布局 · 纯数学 · 单测 | 星体各层的**几何布局**（纯数学，可单测）。 |
| 68 | fun | `StarLayerLayout.photosphereRadiusM` | photosphere · radius · StarLayerLayout · star | 光球的渲染半径（米）。 |
| 81 | fun | `StarLayerLayout.coronaHalfSizeM` | corona · half · size · StarLayerLayout · star | 日冕公告板的半边长（米）。 |
| 92 | fun | `StarLayerLayout.coronaForwardOffsetM` | corona · forward · offset · 朝观察者一侧 · 偏移 · 挪一点 · StarLayerLayout · star | 日冕板相对光球中心的 Z 偏移（米）：**朝观察者一侧**挪一点。 |
| 101 | fun | `StarLayerLayout.prominenceForwardOffsetM` | prominence · forward · offset · 同样朝眼睛一侧挪 · StarLayerLayout · star | 日珥批次相对光球中心的偏移（米）：同样朝眼睛一侧挪，比日冕再远一点。 |
| 118 | fun | `StarLayerLayout.unitProminenceBoards` | unit · prominence · boards · 单位圆 · 日珥 · 耀斑弧 · 公告板布局 · 版本 · 光球半径 · StarLayerLayout | 日珥（耀斑弧）的公告板布局，**单位圆**版本（光球半径 = 1）。 |
| 169 | class | `StarLayerLayout.StarPlacement` | star · placement · 天球根实体局部坐标 · 一颗星 · StarLayerLayout | 一颗星在**天球根实体局部坐标**里的摆放结果。 |
| 194 | fun | `StarLayerLayout.placementOf` | placement · StarLayerLayout · star | 算出一颗星在某一扇窗里的完整摆位。 |

### `StarPhotosphere.kt`

`app/src/main/java/com/spacetraveler/star/StarPhotosphere.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | object | `StarPhotosphere` | star · photosphere · 程序化着色 · 光球 · 临边昏暗 · 米粒组织 · 黑子 | 光球的**程序化着色**：临边昏暗 + 米粒组织 + 黑子。 |
| 101 | fun | `StarPhotosphere.photosphereColorAt` | photosphere · color · 单个顶点 · 纹素方向 · 光球颜色 · StarPhotosphere · star | 单个顶点（或纹素方向）的光球颜色。 |
| 120 | fun | `StarPhotosphere.limbDarkening` | limb · darkening · 二次临边昏暗律 · StarPhotosphere · star | 二次临边昏暗律：`I(μ)/I(1) = 1 − u₁(1−μ) − u₂(1−μ)²`。 |
| 133 | fun | `StarPhotosphere.granulationAt` | granulation · 未乘幅度 · 米粒组织 · 带限 · 返回 · 亮度偏移 · StarPhotosphere · star | 米粒组织：带限 fBm，返回 [−1,1] 的亮度偏移（**未乘幅度**）。 |
| 151 | fun | `StarPhotosphere.spotFactorAt` | spot · factor · 无黑子 · 越小越暗 · StarPhotosphere · star | 黑子对亮度的乘系数（1 = 无黑子，越小越暗）。 |
| 162 | fun | `StarPhotosphere.spotFactorAt` | spot · factor · 标量版本 · 热循环 · StarPhotosphere · star | [spotFactorAt] 的**标量版本**（热循环用；与向量版同一个表达式）。 |

### `StarSphereMesh.kt`

`app/src/main/java/com/spacetraveler/star/StarSphereMesh.kt`

> 星体某一层的**纯网格数据**（单精度、局部坐标，不含任何 SDK 类型）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `StarMeshData` | star · mesh · data · 纯网格数据 · 星体某一层 · 单精度 · 局部坐标 · 不含任何 · 类型 | 星体某一层的**纯网格数据**（单精度、局部坐标，不含任何 SDK 类型）。 |
| 20 | val | `positions` | positions · star |  |
| 21 | val | `normals` | normals · star |  |
| 22 | val | `colors` | colors · star |  |
| 23 | val | `uvs` | uvs · star |  |
| 24 | val | `indices` | indices · star |  |
| 34 | fun | `StarMeshData.describe` | describe · 一行说明 · StarMeshData · star | 一行说明，用于日志与预算核对。 |
| 54 | object | `StarSphere` | star · sphere · 带顶点色的单位球 · 光球 | 光球：**带顶点色的单位球**。 |
| 73 | fun | `StarSphere.vertexCount` | vertex · count · StarSphere · star | 某个细分级别的顶点数：`10 × 4^level + 2`。 |
| 144 | fun | `starBillboardMesh` | star · billboard · mesh · 正方形公告板 · 朝向观察者 · 平面 | 朝向观察者、位于局部 `z = -distanceM` 平面上的**正方形公告板**。 |
| 191 | object | `StarBillboardBatch` | star · billboard · batch · 单个网格 · 一组公告板拼成 | 一组公告板拼成的**单个网格**（多个三角形段共用一份材质与贴图）。 |
| 199 | fun | `StarBillboardBatch.build` | build · StarBillboardBatch · star | 把若干块板拼进一个网格。 |
| 265 | class | `StarBillboardBatch.Board` | board · 一块公告板 · StarBillboardBatch · star | 一块公告板。 |
| 283 | class | `UvRect` | rect · 公告板 · 矩形 · star | 公告板的 UV 矩形。 |

### `AccretionRingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/AccretionRingTest.kt`

> 「吸积盘贴图该长什么样」的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `AccretionRingTest` | accretion · ring · test · 回归锁 · star | 「吸积盘贴图该长什么样」的回归锁。 |

### `PhotosphereSurfacePainterTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/PhotosphereSurfacePainterTest.kt`

> `PhotosphereSurfacePainter` 的**临边昏暗与带限米粒**事实锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `PhotosphereSurfacePainterTest` | photosphere · surface · painter · test · 临边昏暗与带限米粒 · 事实锁 · star | `PhotosphereSurfacePainter` 的**临边昏暗与带限米粒**事实锁。 |
| 43 | fun | `PhotosphereSurfacePainterTest.plainAppearance` | plain · appearance · 构造一个 · 没有表面扰动 · PhotosphereSurfacePainterTest · star | 构造一个"没有表面扰动"的外观，专门用来量临边昏暗。 |
| 52 | fun | `PhotosphereSurfacePainterTest.painter` | painter · 天体坐标系 · PhotosphereSurfacePainterTest · star | 恒等转换（天体坐标系 = Stage），便于手算方向。 |
| 64 | fun | `PhotosphereSurfacePainterTest.rayAt` | ray · 轴偏 · 球心 · PhotosphereSurfacePainterTest · star | 绕 +Y 轴偏 ψ 角的射线（球心在 −Z）。 |

### `StarAnimationCadenceTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/StarAnimationCadenceTest.kt`

> 星体动画写入节流的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `StarAnimationCadenceTest` | star · animation · cadence · test | 星体动画写入节流的回归锁。 |

### `StarApproachTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/StarApproachTest.kt`

> 抵达逼近时间线的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `StarApproachTest` | star · approach · test | 抵达逼近时间线的回归锁。 |
| 26 | fun | `StarApproachTest.approach` | approach · StarApproachTest · star | 造一条不受远平面约束的时间线。 |

### `StarCoronaTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/StarCoronaTest.kt`

> 日冕 / 日珥强度函数的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `StarCoronaTest` | star · corona · test · 日冕 | 日冕 / 日珥强度函数的回归锁。 |

### `StarLayerLayoutTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/StarLayerLayoutTest.kt`

> 星体层几何布局的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `StarLayerLayoutTest` | star · layer · layout · test | 星体层几何布局的回归锁。 |

### `StarPhotosphereTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/StarPhotosphereTest.kt`

> 光球着色（临边昏暗 / 米粒 / 黑子）的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `StarPhotosphereTest` | star · photosphere · test · 光球着色 · 临边昏暗 · 米粒 · 黑子 · 回归锁 | 光球着色（临边昏暗 / 米粒 / 黑子）的回归锁。 |
| 90 | fun | `StarPhotosphereTest.worstNeighbourJump` | worst · neighbour · jump · 沿一条大圆走 · 个顶点间距 · StarPhotosphereTest · star | 沿一条大圆走 80 个顶点间距，返回相邻采样之间的最大跳变。 |

### `StarVisualPreviewTest.kt`（测试）

`app/src/test/java/com/spacetraveler/star/StarVisualPreviewTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 36 | class | `StarVisualPreviewTest` | star · visual · preview · test · 离线画成 | 临时工具**：在 JVM 上把"舷窗里看到的恒星"离线画成 PNG，用来在没有头显时判观感。 |
| 165 | fun | `StarVisualPreviewTest.rasterizePhotosphere` | rasterize · photosphere · StarVisualPreviewTest · star | 光球的透视光栅化：逐三角形插值顶点色（与 GPU 的顶点着色结果等价）。 |
| 236 | fun | `toPixelX` | pixel · star |  |
| 239 | fun | `toPixelY` | pixel · star |  |
| 283 | fun | `StarVisualPreviewTest.photosphereWhitened` | photosphere · whitened · 同一算 · StarVisualPreviewTest · star | 与 `StarAdapter.coronaGlowColor` / `prominenceGlowColor` 同一算… |
| 287 | fun | `StarVisualPreviewTest.encodeChannel` | encode · channel · 线性值 · 求观感可比 · StarVisualPreviewTest · star | 线性值 → 8 位（预览用的简化曝光 + gamma，只求观感可比）。 |

## `surface`（45 文件 · 338 声明）

### `SphereProxyAdapter.kt`

`app/src/main/java/com/spacetraveler/surface/adapter/SphereProxyAdapter.kt`

> `surface` 域的 **SDK 适配层**：把纯数据的网格交给平台。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 38 | fun | `createSphereProxyMeshModel` | create · sphere · proxy · mesh · model · 单位球代理 · surface | 单位球代理 → `MeshModel`。 |
| 68 | fun | `createSphereProxyResource` | create · sphere · proxy · resource · surface | 建球面代理的网格资源。 |
| 78 | fun | `unitSphereBoundingBox` | unit · sphere · bounding · box · surface | 单位球的包围盒。 |
| 87 | fun | `createSphereProxyMaterial` | create · sphere · proxy · material · surface | 球面代理的材质。 |
| 93 | val | `BOUNDING_HALF_EXTENT` | bounding · half · extent · surface | 包围盒相对单位球的余量。 |

### `SurfaceViewAdapter.kt`

`app/src/main/java/com/spacetraveler/surface/adapter/SurfaceViewAdapter.kt`

> `surface` 域的 **T2 窗面投影适配层**：把一张 [SurfaceViewImage] 变成场景里的一块…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | val | `TAG_SURFACE_ADAPTER` | tag · surface · adapter · 日志标签 · 同一串 | 日志标签（与 `PortholeSpace` 同一串，便于一次筛出整条链路）。 |
| 53 | fun | `createSurfaceViewQuadMeshModel` | create · surface · view · quad · mesh · model · 填满窗面 · 单位尺寸 1×1 · 一块 · 四边形 | 一块**填满窗面**的四边形（局部 `+X` 右、`+Y` 上、`+Z` 朝玩家），**单位尺寸 1×1**。 |
| 87 | fun | `createSurfaceViewQuadResource` | create · surface · view · quad · resource · 单位尺寸 | 建窗面四边形的网格资源（单位尺寸，跨窗共用一份即可）。 |
| 97 | fun | `unitQuadBoundingBox` | unit · quad · bounding · box · surface | 单位四边形的包围盒。 |
| 114 | fun | `createSurfaceViewTexture` | create · surface · view · texture · 贴图 | 把一张窗面图像上传成 GPU 贴图。 |
| 137 | fun | `createSurfaceViewMaterial` | create · surface · view · material · 窗面材质 · 无光照 · 基色白 · 贴图 · 双面 | 窗面材质：无光照 + 基色白 + 贴图 + 双面。 |
| 161 | class | `SurfaceWindowMaterialSlot` | surface · window · material · slot · 贴图槽 · 一块窗面 · 负责 · 换新图 · 关旧图 | 一块窗面的**贴图槽**：持有材质与当前贴图，负责"换新图 → 关旧图"的顺序与失败降级。 |
| 181 | fun | `SurfaceWindowMaterialSlot.upload` | upload · SurfaceWindowMaterialSlot · surface | 上传新一帧并换绑。 |
| 201 | fun | `SurfaceWindowMaterialSlot.close` | close · 场景销毁 · SurfaceWindowMaterialSlot · surface | 释放贴图与材质（场景销毁 / 该窗不再需要曲壳带时）。 |
| 209 | fun | `createSurfaceWindowMaterialSlot` | create · surface · window · material · slot | 把 `SurfaceWindowMaterialSlot` 建出来；创建材质失败时返回 `null`（该窗退回纯几何代… |
| 215 | val | `BOUNDING_HALF_EXTENT` | bounding · half · extent · 影响视锥剔除 · 不影响绘制 · surface | 单位四边形的包围盒半尺寸余量（只影响视锥剔除，不影响绘制）。 |

### `AtmosphericSky.kt`

`app/src/main/java/com/spacetraveler/surface/AtmosphericSky.kt`

> 贴地天空：太阳盘 + Rayleigh/Mie 方向性散射 + 卷云/积云。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | object | `AtmosphericSky` | atmospheric · sky · 贴地天空 · 太阳盘 · 方向性散射 · 卷云 · 积云 · surface | 贴地天空：太阳盘 + Rayleigh/Mie 方向性散射 + 卷云/积云。 |
| 88 | fun | `AtmosphericSky.sampleInto` | sample · into · 线性 · AtmosphericSky · surface | 采样一缕贴地天空色（线性 RGB，可能 >1，调用方再钳位编码）。 |
| 195 | fun | `AtmosphericSky.dayExtinctionChannel` | day · extinction · channel · 单通道 · AtmosphericSky · surface | opengl_sky `day_extinction` 单通道。 |
| 207 | fun | `AtmosphericSky.skyLocalPosition` | sky · local · position · 视线投到 · 天顶 · 局部坐标 · 供云噪声 · 模拟 · AtmosphericSky · surface | 把视线投到"天顶为 +Y"的局部坐标，供云噪声使用（模拟 opengl_sky 的 `pos`）。 |
| 237 | fun | `AtmosphericSky.hash` | hash · 噪声直接移植自 · AtmosphericSky · surface | —— 以下噪声直接移植自 opengl_sky（MIT）—— |
| 242 | fun | `AtmosphericSky.noise` | noise · AtmosphericSky · surface |  |
| 266 | fun | `AtmosphericSky.fbm` | fbm · 固定旋转矩阵 · AtmosphericSky · surface | opengl_sky 的 5 层 fbm（固定旋转矩阵 m）。 |
| 312 | fun | `AtmosphericSky.mix` | mix · AtmosphericSky · surface |  |
| 314 | fun | `AtmosphericSky.mix` | mix · AtmosphericSky · surface |  |
| 316 | fun | `AtmosphericSky.smoothstep` | smoothstep · AtmosphericSky · surface |  |

### `BodyScale.kt`

`app/src/main/java/com/spacetraveler/surface/BodyScale.kt`

> 一颗天体的**真实尺度与表面参数**，是整个"降落 / 地表"功能的唯一真值（`design/landing-and-…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | class | `BodyScale` | body · scale · 真实尺度与表面参数 · 一颗天体 · 整个 · 降落 · 地表 · surface | 一颗天体的**真实尺度与表面参数**，是整个"降落 / 地表"功能的唯一真值（`design/landing-and-… |
| 36 | val | `radiusM` | radius · surface |  |
| 37 | val | `gravityG` | gravity · surface |  |
| 38 | val | `hasAtmosphere` | has · atmosphere · surface |  |
| 39 | val | `seed` | seed · surface |  |
| 61 | fun | `BodyScale.halfAngleRad` | half · angle · rad · 半角 · 高度 · 弧度 · BodyScale · surface | 在高度 [altitudeM] 处看到的天体**半角**（弧度）。 |
| 75 | fun | `BodyScale.altitudeForHalfAngleM` | altitude · for · half · angle · 反算 · BodyScale · surface | 反算：想要得到半角 [halfAngleRad] 需要多高（米）。 |
| 90 | fun | `BodyScale.horizonDistanceM` | horizon · distance · 地平距 · 高度 · BodyScale · surface | 在高度 [altitudeM] 处的**地平距**（米）：到几何地平线的直线距离。 |
| 104 | fun | `BodyScale.chordSagM` | chord · sag · 下垂量 · 球面 · 垂量 · 沿弦走 · BodyScale · surface | 球面**下垂量**（米）：沿弦走 [chordDistanceM] 时，真球面比切平面低多少。 |
| 110 | fun | `BodyScale.describe` | describe · 一行说明 · 半径 · 有大气 · BodyScale · surface | 一行说明，例如 `半径 6371.0 km · 1.00 g · 有大气`。 |
| 136 | fun | `fromRadiusEarth` | from · radius · earth · 由生成侧 · 半径 · 构造 · surface | 由生成侧的 `Planet` / `Star` 半径（地球半径为单位）构造。 |

### `EscapeConeGuide.kt`

`app/src/main/java/com/spacetraveler/surface/EscapeConeGuide.kt`

> 干扰范围**逃逸圈**的纯几何（无 SDK、无渲染）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | object | `EscapeConeGuide` | escape · cone · guide · 逃逸圈 · 干扰范围 · 纯几何 · 无渲染 · surface | 干扰范围**逃逸圈**的纯几何（无 SDK、无渲染）。 |
| 42 | fun | `EscapeConeGuide.dashedRingDirections` | dashed · ring · directions · 部分 · EscapeConeGuide · surface | 生成一条虚线圆的方向采样（只含"实"的部分）。 |
| 79 | fun | `EscapeConeGuide.dashCount` | dash · count · 日志读 · EscapeConeGuide · surface | 虚线圆上的实线段数（给 HUD / 日志读）。 |

### `GasGiantSurfacePainter.kt`

`app/src/main/java/com/spacetraveler/surface/GasGiantSurfacePainter.kt`

> T2 曲壳带的**气巨 / 冰巨**着色器：纬向条带 + 带限涡旋。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 42 | class | `GasGiantSurfacePainter` | gas · giant · surface · painter · 气巨 / 冰巨 · 曲壳带 · 气巨 · 冰巨 · 着色器 · 纬向条带 | T2 曲壳带的**气巨 / 冰巨**着色器：纬向条带 + 带限涡旋。 |
| 43 | val | `body` | body · surface |  |
| 44 | val | `seed` | seed · surface |  |
| 45 | val | `toBodyX` | body · surface |  |
| 46 | val | `toBodyY` | body · surface |  |
| 47 | val | `toBodyZ` | body · surface |  |
| 48 | val | `sunDirectionBody` | sun · direction · body · surface |  |
| 51 | val | `bandCount` | band · count · surface |  |
| 59 | fun | `GasGiantSurfacePainter.colorInto` | color · into · GasGiantSurfacePainter · surface |  |
| 127 | fun | `GasGiantSurfacePainter.cloudBrightness` | cloud · brightness · 云层细节 · 亮度调制 · GasGiantSurfacePainter · surface | 云层细节**的亮度调制（≈ 1 ± [CLOUD_AMPLITUDE]）。 |
| 155 | fun | `GasGiantSurfacePainter.cloudFrequency` | cloud · frequency · 半径 · 云团宽度 · GasGiantSurfacePainter · surface | 云层噪声的角频率（每弧度多少个特征）：`半径 / 云团宽度`。 |
| 167 | fun | `GasGiantSurfacePainter.octavesForTexel` | octaves · for · texel · GasGiantSurfacePainter · surface | 该纹素地距能分辨的 octave 数。 |
| 176 | fun | `GasGiantSurfacePainter.toBodyDirection` | body · direction · GasGiantSurfacePainter · surface |  |
| 202 | fun | `bandBrightness` | band · brightness · surface | 纬向条带的亮度系数**（约 1 ± 18%）。 |
| 211 | fun | `baseColor` | base · color · 基色 · 条带 · 有大气 · 暖米黄 · 无大气 · 冰巨偏蓝 · 两份 · surface | 条带**基色**：有大气（暖米黄 / 褐）与无大气（冰巨偏蓝）两份。 |

### `GazeConeLod.kt`

`app/src/main/java/com/spacetraveler/surface/GazeConeLod.kt`

> 头朝向注视锥**（ADR-0012 粗版）：判断一个天体是否落在"优先细分"的锥内。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | object | `GazeConeLod` | gaze · cone · lod · 头朝向注视锥 · 粗版 · 优先细分 · surface | 头朝向注视锥**（ADR-0012 粗版）：判断一个天体是否落在"优先细分"的锥内。 |
| 63 | fun | `GazeConeLod.angleRadOf` | angle · rad · 弧度 · GazeConeLod · surface | 两个单位方向之间的夹角（弧度）。 |
| 81 | fun | `GazeConeLod.isInsideCone` | inside · cone · GazeConeLod · surface | 不带回滞的判定：天体是否在注视锥内。 |
| 114 | class | `GazeConeMembership` | gaze · cone · membership · 成员资格状态机 · 带回滞 · 短停留 · surface | 一颗天体在注视锥里的**成员资格状态机**（带回滞 + 最短停留）。 |
| 117 | val | `minDwellSeconds` | min · dwell · seconds · surface |  |
| 144 | fun | `GazeConeMembership.update` | update · 推进一帧 · GazeConeMembership · surface | 推进一帧。 |
| 162 | fun | `GazeConeMembership.reset` | reset · 强制回到锥 · 天体离开系统 · 窗口重建 · GazeConeMembership · surface | 强制回到锥外（天体离开系统 / 窗口重建时用，避免旧状态被下一次进锥继承）。 |

### `LandingVisualProfile.kt`

`app/src/main/java/com/spacetraveler/surface/LandingVisualProfile.kt`

> 一个天体在**降落近域**里按哪套规则被对待（阶段 L0）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | class | `LandingVisualProfile` | landing · visual · profile · 降落近域 · 一个天体 · 阶段 · surface | 一个天体在**降落近域**里按哪套规则被对待（阶段 L0）。 |
| 35 | val | `kind` | kind · surface |  |
| 36 | val | `referenceRadiusM` | reference · radius · surface |  |
| 37 | val | `surfaceRadiusM` | surface · radius |  |
| 38 | val | `displacementEnabled` | displacement · enabled · surface |  |
| 49 | fun | `LandingVisualProfile.describe` | describe · 一行说明 · 日志 · 颗天体按哪套画 · LandingVisualProfile · surface | 一行说明，用于日志（模拟器截不到空间层时靠它判断"这颗天体按哪套画"）。 |
| 67 | class | `LandingSurfaceKind` | landing · surface · kind | 降落近域的视觉类别。 |
| 88 | object | `LandingVisualProfiles` | landing · visual · profiles · 唯一入口 · 表面类别 · 半径 · 构造降落视觉档 · surface | 由"表面类别 + 半径"构造降落视觉档的**唯一入口**。 |
| 107 | fun | `LandingVisualProfiles.rocky` | rocky · 岩质 · LandingVisualProfiles · surface | 岩质 / 冰质行星的视觉档。 |
| 124 | fun | `LandingVisualProfiles.cloudDeck` | cloud · deck · 禁止 · 气巨 · 低带 · 位移 · LandingVisualProfiles · surface | 气巨 / 冰巨的视觉档：云顶当"最低带"，**禁止**位移。 |
| 137 | fun | `LandingVisualProfiles.photosphere` | photosphere · 恒星 · 子星 · 无位移 · 半径即光球半径 · LandingVisualProfiles · surface | 恒星 / 中子星：光球当表面的视觉档（无位移，半径即光球半径）。 |
| 153 | fun | `LandingVisualProfiles.accretionShadow` | accretion · shadow · 黑洞 · 无位移 · LandingVisualProfiles · surface | 黑洞：吸积盘阴影的视觉档（无位移）。 |
| 170 | fun | `LandingVisualProfiles.forPlanet` | for · planet · 表面类别 · 构造 · LandingVisualProfiles · surface | 由**表面类别**（`surface` 包自己的分类）构造。 |

### `NearSurfaceDetail.kt`

`app/src/main/java/com/spacetraveler/surface/NearSurfaceDetail.kt`

> 近景地表细节（**颜色调制**，不动高度场）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `NearSurfaceDetail` | near · surface · detail · 颜色调制 · 近景地表细节 · 不动高度场 | 近景地表细节（**颜色调制**，不动高度场）。 |
| 68 | fun | `NearSurfaceDetail.albedoMultiplier` | albedo · multiplier · 近景 · 乘数 · NearSurfaceDetail · surface | 近景 albedo 乘数。 |
| 95 | fun | `NearSurfaceDetail.detailFade` | detail · fade · 细节可见权重 · 纹素地距 · NearSurfaceDetail · surface | 细节可见权重：纹素地距 ≤ [FULL_DETAIL_TEXEL_M] 时为 1； * ≥ [FADE_OUT_TEX… |

### `PlanetSurfaceView.kt`

`app/src/main/java/com/spacetraveler/surface/PlanetSurfaceView.kt`

> 一颗行星在 T2 曲壳带里用哪种**表面着色器**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `PlanetSurfaceKind` | planet · surface · kind · 表面着色器 · 一颗行星 | 一颗行星在 T2 曲壳带里用哪种**表面着色器**。 |
| 36 | object | `PlanetSurfaceView` | planet · surface · view · 哪颗行星 · 往哪看 · 变成 | T2 曲壳带的行星星做着色器工厂：把"哪颗行星、在哪、往哪看"变成 [SurfaceViewPainter]。 |
| 50 | fun | `PlanetSurfaceView.painter` | painter · PlanetSurfaceView · surface | 构造一个行星星做着色器。 |

### `TerrainMeshBudgetProbe.kt`

`app/src/main/java/com/spacetraveler/surface/probe/TerrainMeshBudgetProbe.kt`

> S0 探针 A/B：地形网格的**资源预算**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 67 | val | `SCALE_QUADS` | scale · quads · 顶点数 · surface | 被测的三个规模（`quads`：每个方向的分段数，顶点数 = `(quads+1)²`）。 |
| 70 | val | `CREATE_SAMPLE_COUNT` | create · sample · count · 采几次 · 次足够看出量级 · surface | 每个规模 `createWithMeshModel` 采几次（约 0.5 s/次，3 次足够看出量级）。 |
| 78 | val | `REPLACE_SAMPLE_COUNT` | replace · sample · count · 采几次 · surface | 每个规模 `replaceWithMeshModel` 采几次。 |
| 81 | val | `RING_QUADS` | ring · quads · 一个环 · 顶点规模 · surface | "一个环"的顶点规模（9 个地形块合并成一张网格的量级）。 |
| 84 | val | `RING_COUNT` | ring · count · 一次建几个环网格 · surface | 一次建几个环网格（`design/landing-and-terrain.md` §5.3 的 8 环）。 |
| 87 | val | `CHUNK_EDGE_M` | chunk · edge · surface | 探针块的边长（米）。 |
| 90 | val | `CHUNK_RELIEF_M` | chunk · relief · surface | 探针块的高度起伏幅度（米）：真实地形块是起伏的，别用一张纯平面糊过去。 |
| 93 | val | `HOST_POSITION` | host · position · 坐标 · 右前方地面附近 · surface | 探针方块摆在哪（Stage 坐标，米）：右前方地面附近，避开正前方整墙窗与其余探针。 |
| 95 | val | `TAG` | tag · surface |  |
| 98 | class | `ScaleCost` | scale · cost · 打一行日志 · surface | 一个规模的全部结果（只为打一行日志，不参与逻辑）。 |
| 99 | val | `quads` | quads · surface |  |
| 100 | val | `vertices` | vertices · surface |  |
| 101 | val | `triangles` | triangles · surface |  |
| 102 | val | `createAverageMs` | create · average · surface |  |
| 103 | val | `createMaxMs` | create · max · surface |  |
| 104 | val | `replaceAverageMs` | replace · average · surface |  |
| 105 | val | `replaceMaxMs` | replace · max · surface |  |
| 106 | val | `failures` | failures · surface |  |
| 117 | fun | `runTerrainMeshBudgetProbe` | run · terrain · mesh · budget · probe · 依次跑三个规模 · 跑一次 · 环连建 · surface | 依次跑三个规模的 `create` / `replace`，再跑一次"8 环连建"。 |
| 169 | fun | `measureScale` | measure · scale · 量一个规模 · surface | 量一个规模：先 `create` [CREATE_SAMPLE_COUNT] 次，再用保留的那份 `replace` … |
| 244 | fun | `measureRingBurst` | measure · ring · burst · 一次建 · surface | 一次建 [RING_COUNT] 个 [RING_QUADS] 规模的网格，量总耗时后全部关闭。 |
| 277 | fun | `logScale` | log · scale · surface | 打一个规模的一行汇总。 |
| 300 | fun | `logVerdict` | log · verdict · 结论 · 直接写进日志 · surface | 把测量结果翻成"能不能这么做"的结论，直接写进日志。 |
| 318 | fun | `createChunkResource` | create · chunk · resource · 造一份 · 地形块 · 网格 · 未挂实体 · surface | 造一份"地形块"网格（未挂实体）。 |
| 341 | fun | `buildProbeChunk` | build · probe · chunk · 造一份地形块网格 · 个顶点 · 个三角形 · surface | 造一份地形块网格：`(quads+1)²` 个顶点、`quads² × 2` 个三角形。 |
| 392 | fun | `chunkBoundingBox` | chunk · bounding · box · 中心在块中心 · surface | 探针块的包围盒（**中心在块中心**）。 |
| 399 | fun | `closeQuietly` | close · quietly · 平台回收 · surface | 关资源并吞掉异常：平台回收后再 `close()` 会抛，不能让它打断探针后续步骤（ADR-0009 §4.3）。 |

### `SphereProxy.kt`

`app/src/main/java/com/spacetraveler/surface/SphereProxy.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 43 | class | `SphereProxyMesh` | sphere · proxy · mesh · 球面代理 · 网格 · 单位球 · 单精度顶点 · surface | T1 带的**球面代理**网格（单位球，单精度顶点）。 |
| 44 | val | `positions` | positions · surface |  |
| 45 | val | `normals` | normals · surface |  |
| 46 | val | `colors` | colors · surface |  |
| 47 | val | `indices` | indices · surface |  |
| 56 | fun | `SphereProxyMesh.describe` | describe · 一行说明 · SphereProxyMesh · surface | 一行说明，用于日志与预算核对。 |
| 70 | class | `PhaseBasis` | phase · basis · 相位基 · 表达成三个正交轴 · surface | 相位基：把"天体坐标系的哪个方向正对观察者"表达成三个正交轴。 |
| 71 | val | `outward` | outward · surface |  |
| 72 | val | `east` | east · surface |  |
| 73 | val | `north` | north · surface |  |
| 76 | fun | `PhaseBasis.isValid` | valid · PhaseBasis · surface | 三轴是否构成正交右手系 `(east, north, outward)`。 |
| 94 | object | `SphereProxy` | sphere · proxy · surface | T1 球面代理的生成器（`landing-and-terrain.md` §10 S2）。 |
| 113 | fun | `SphereProxy.build` | build · SphereProxy · surface | 构建单位球代理网格。 |
| 144 | fun | `SphereProxy.buildBandedShell` | build · banded · shell · 气巨 / 冰巨 · 没有大陆 / 山脉 · 构建 · 气巨 · 冰巨 · 单位球代理网格 · 没有大陆 | 构建**气巨 / 冰巨**的单位球代理网格：顶点色是纬向条带，**没有大陆 / 山脉**。 |
| 159 | fun | `SphereProxy.bandedShellColorAt` | banded · shell · color · 气巨 · 纬度条带 · 单测 · SphereProxy · surface | 气巨 / 冰巨单个顶点的颜色（纬度条带 + Lambert），供 [buildBandedShell] 与单测使用。 |
| 184 | fun | `SphereProxy.buildColored` | build · colored · 逐顶点填位置 · 法线 · 颜色 · 公共部分 · SphereProxy · surface | 逐顶点填位置 / 法线 / 颜色（[build] 与 [buildBandedShell] 的公共部分）。 |
| 227 | fun | `SphereProxy.subdivisionForHalfAngle` | subdivision · for · half · angle · 按张角选细分级别 · SphereProxy · surface | 按张角选细分级别。 |
| 240 | fun | `SphereProxy.renderRadiusM` | render · radius · 渲染半径 · SphereProxy · surface | 单位球在给定距离下应有的**渲染半径**（米）。 |
| 253 | fun | `SphereProxy.phaseBasis` | phase · basis · 相位基 · SphereProxy · surface | 相位基：给定"天体坐标系中正对观察者的方向"，给出两个切向轴。 |
| 276 | fun | `SphereProxy.subObserverDirection` | sub · observer · direction · 由飞船位置 · 天体坐标系 · 反算 · SphereProxy · surface | 由飞船位置（天体坐标系，米）反算"正对观察者的方向"。 |
| 279 | fun | `SphereProxy.edgeAngleRad` | edge · angle · rad · 平均边长 · 弧度 · SphereProxy · surface | icosphere 的平均边长（弧度）。 |
| 291 | fun | `SphereProxy.vertexColorAt` | vertex · color · SphereProxy · surface | 单个顶点的颜色（[build] 走这条路径；单测与调试也用它）。 |

### `SurfaceBand.kt`

`app/src/main/java/com/spacetraveler/surface/SurfaceBand.kt`

> 天体的**表现分带**（`design/landing-and-terrain.md` §2）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `SurfaceBand` | surface · band · 表现分带 · 天体 | 天体的**表现分带**（`design/landing-and-terrain.md` §2）。 |
| 19 | val | `title` | title · 日志 · surface | 日志 / 调试面板用的中文名。 |
| 21 | val | `hasRealTerrain` | has · real · terrain · 真实地形几何 · 立方球分块 · surface | 这一带是否有**真实地形几何**（立方球分块）。 |
| 54 | object | `SurfaceBandSpec` | surface · band · spec · 角度边界 · 分带 · 回滞 · 淡入常量 | 分带的**角度边界**（度）与回滞、淡入常量。 |
| 107 | fun | `SurfaceBandSpec.boundaryDeg` | boundary · deg · SurfaceBandSpec · surface | 第 [index] 带与第 [index]+1 带之间的角度边界（度）。 |
| 125 | fun | `SurfaceBandSpec.boundaryRad` | boundary · rad · 弧度 · SurfaceBandSpec · surface | 同上，但直接给**弧度** —— 比较一律在这里做。 |
| 137 | object | `SurfaceBandRules` | surface · band · rules · 纯函数选带 · 无回滞 | 无回滞的**纯函数选带**：只根据当前状态算出"物理上应该在哪一带"。 |
| 147 | fun | `SurfaceBandRules.bandOf` | band · 无回滞 · SurfaceBandRules · surface | 按张角与高度选带（无回滞）。 |
| 174 | class | `SurfaceBandSelector` | surface · band · selector · 回滞 · 分带选择器 · 唯一一处决定 · 地方 | 带**回滞**的分带选择器：唯一一处决定"现在在哪一带"的地方。 |
| 196 | fun | `SurfaceBandSelector.update` | update · 推进一帧 · SurfaceBandSelector · surface | 推进一帧，返回本帧结束时的带。 |
| 228 | fun | `SurfaceBandSelector.advanceAngular` | advance · angular · 返回新带 · SurfaceBandSelector · surface | 在 T0–T3 这条角度梯子上按回滞移动，返回新带。 |
| 258 | fun | `SurfaceBandSelector.reset` | reset · 传送 · 降落伞模式返回 · 调试跳转 · SurfaceBandSelector · surface | 强制把带设为 [band]（传送、从降落伞模式返回、调试跳转之后用）。 |

### `SurfaceColorizer.kt`

`app/src/main/java/com/spacetraveler/surface/SurfaceColorizer.kt`

> 把「高度 + 法线 + 距离」算成**顶点色**（`landing-and-terrain.md` §5.5）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | object | `SurfaceColorizer` | surface · colorizer · 顶点色 · 高度 · 法线 · 距离 · 算成 | 把「高度 + 法线 + 距离」算成**顶点色**（`landing-and-terrain.md` §5.5）。 |
| 69 | fun | `SurfaceColorizer.biomeColor` | biome · color · 生物群系底色 · 未受光 · SurfaceColorizer · surface | 生物群系底色（未受光）。 |
| 84 | fun | `SurfaceColorizer.biomeColorInto` | biome · color · into · 零分配版本 · SurfaceColorizer · surface | [biomeColor] 的**零分配版本**：结果写进复用容器。 |
| 101 | fun | `SurfaceColorizer.copyInto` | copy · into · 同义 · SurfaceColorizer · surface | 把不可变色板拷进复用容器（与 `out.set(from)` 同义，仅为可读性）。 |
| 106 | fun | `SurfaceColorizer.lerpInto` | lerp · into · 零分配版本 · 直接写进 · SurfaceColorizer · surface | [LinearRgb.lerp] 的零分配版本：直接写进 [out]。 |
| 126 | fun | `SurfaceColorizer.shade` | shade · 终顶点色 · 按距离向天空色收 · SurfaceColorizer · surface | 最终顶点色：`biome × (ambient + diffuse·max(0, n·sun))`，再按距离向天空色收… |
| 167 | fun | `SurfaceColorizer.shadeInto` | shade · into · 零分配版本 · SurfaceColorizer · surface | [shade] 的**零分配版本**：底色从复用容器读、结果写进复用容器。 |
| 199 | fun | `SurfaceColorizer.horizonColor` | horizon · color · 背景壳 · 天空 · 深空 · 断言 · 末行 · SurfaceColorizer · surface | 背景壳（天空 / 深空）在雾饱和处的颜色，供"收边必须与天空同色"的断言使用（§5.5 末行）。 |

### `SurfaceContact.kt`

`app/src/main/java/com/spacetraveler/surface/SurfaceContact.kt`

> 解析高度场的**接触判定**（`landing-and-terrain.md` §7.2「不能穿地」）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | object | `SurfaceContact` | surface · contact · 接触判定 · 解析高度场 | 解析高度场的**接触判定**（`landing-and-terrain.md` §7.2「不能穿地」）。 |
| 48 | class | `SurfaceContact.Sample` | sample · SurfaceContact · surface | 一次高度采样的结果。 |
| 64 | fun | `SurfaceContact.sample` | sample · SurfaceContact · surface | 求单点的真实离地高度。 |
| 100 | fun | `SurfaceContact.minimumAlong` | minimum · along · 最小 · 扫掠 · 返回 · SurfaceContact · surface | 沿 `fromAu → toAu` 扫掠，返回**最小**离地高度的采样。 |
| 129 | fun | `SurfaceContact.hasTouchedDown` | has · touched · down · 判定 · SurfaceContact · surface | 判定"是否需要刷回并逼停"：最小离地高度已到 [HOVER_ALTITUDE_M] 或更低。 |
| 142 | fun | `SurfaceContact.holdDistanceM` | hold · distance · 反算刷回距离 · 表面半径 · 悬停高度 · SurfaceContact · surface | 从"最小采样的方向"反算刷回距离：`表面半径 + 该方向的地形高度 + 悬停高度`（米）。 |

### `SurfaceProximity.kt`

`app/src/main/java/com/spacetraveler/surface/SurfaceProximity.kt`

> 天体近域**逼停 / 强制降档 / 穿模刷回**的纯函数（降落准备 P0）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 42 | object | `SurfaceProximity` | surface · proximity · 逼停 / 强制降档 / 穿模刷回 · 天体近域 · 逼停 · 强制降档 · 穿模刷回 · 纯函数 · 降落准备 | 天体近域**逼停 / 强制降档 / 穿模刷回**的纯函数（降落准备 P0）。 |
| 106 | fun | `SurfaceProximity.clearanceAu` | clearance · 语义表面间隙 · SurfaceProximity · surface | 语义表面间隙（AU）：刷回时停在 `R + clearance`，避免贴在数学球面上抖。 |
| 119 | fun | `SurfaceProximity.shouldForceSublight` | should · force · sublight · 强制退出超巡 · SurfaceProximity · surface | 是否应强制退出超巡（天体物理半角已到 [CRUISE_EXIT_HALF_ANGLE_DEG]）。 |
| 141 | fun | `SurfaceProximity.shouldApplyForcedSublight` | should · apply · forced · sublight · SurfaceProximity · surface | 干扰已触发时，是否还要把当前档压到亚光速。 |
| 152 | fun | `SurfaceProximity.shouldSnapToSurface` | should · snap · surface · SurfaceProximity | 是否已穿入或贴在间隙内（需要逼停并刷回）。 |
| 171 | fun | `SurfaceProximity.blocksUpshift` | blocks · upshift · 禁止升档 · 天体干扰范围 · SurfaceProximity · surface | 是否**禁止升档**（天体干扰范围）。 |
| 187 | fun | `SurfaceProximity.isInEscapeCone` | escape · cone · 逃逸锥 · SurfaceProximity · surface | 船头是否落在**逃逸锥**内（背对天体）。 |
| 208 | fun | `SurfaceProximity.escapeConeDot` | escape · cone · dot · 船头 · 背离天体 · SurfaceProximity · surface | `船头 · 背离天体`：给 [isInEscapeCone] 用的内积。 |
| 238 | fun | `SurfaceProximity.escapeConeDotFromSkyHeading` | escape · cone · dot · from · sky · heading · 天球船头 · 直接判 · 船头 · 背离天体 | 用**天球船头**直接判"船头 · 背离天体"：内部先把船头换算成系内局部分量。 |
| 265 | fun | `SurfaceProximity.upshiftLockedThisFrame` | upshift · locked · this · frame · 生效的 · 本帧 · 生效 · 升档锁 · SurfaceProximity · surface | 本帧**生效的**升档锁。 |
| 280 | fun | `SurfaceProximity.shouldForceSublightInCone` | should · force · sublight · cone · 强制退超巡 · SurfaceProximity · surface | 本帧是否仍要**强制退超巡**。 |
| 295 | fun | `SurfaceProximity.nearestSurfaceAltitudeAu` | nearest · surface · altitude · 多个天体 · 近干扰高度 · SurfaceProximity | 多个天体的"最近干扰高度"：取最小值。 |
| 305 | fun | `SurfaceProximity.snapOutsideBody` | snap · outside · body · 船位刷到球心 · SurfaceProximity · surface | 把船位刷到球心外 `R + clearance` 处（沿当前径向；若在球心则退到 −Z）。 |
| 332 | fun | `SurfaceProximity.snapToDistanceAu` | snap · distance · 船位刷到距 · 恰好 · 球心处退到 · SurfaceProximity · surface | 把船位刷到距 [bodyLocalAu] 恰好 `targetDistanceAu` 处（沿当前径向；球心处退到 −Z… |
| 359 | fun | `SurfaceProximity.snapOutsideStar` | snap · outside · star · SurfaceProximity · surface | 主星在原点时的刷回（等价于 [snapOutsideBody] 且 body=0）。 |
| 369 | fun | `SurfaceProximity.snapOutsideBodyDouble` | snap · outside · body · double · 双精度中心点 · 版本 · SurfaceProximity · surface | [snapOutsideBody] 的**双精度中心点**版本：近域碰撞走这条（见 [snapToDistanceAu… |
| 391 | fun | `SurfaceProximity.clampOutsideCruiseShell` | clamp · outside · cruise · shell · 船位收到 · 半角恰好 · 层壳 · SurfaceProximity · surface | 把船位收到"半角恰好等于 [CRUISE_EXIT_HALF_ANGLE_DEG]"的那层壳上。 |
| 413 | fun | `SurfaceProximity.clampOutsideCruiseShellDouble` | clamp · outside · cruise · shell · double · 双精度中心点 · 版本 · SurfaceProximity · surface | [clampOutsideCruiseShell] 的**双精度中心点**版本。 |

### `SurfaceView.kt`

`app/src/main/java/com/spacetraveler/surface/SurfaceView.kt`

> 一扇舷窗在 **Stage 坐标**里的平面位姿（米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | class | `WindowViewport` | window · viewport · Stage 坐标 · 一扇舷窗 · 坐标 · surface | 一扇舷窗在 **Stage 坐标**里的平面位姿（米）。 |
| 35 | val | `centerM` | center · surface |  |
| 36 | val | `rightAxis` | right · axis · surface |  |
| 37 | val | `upAxis` | axis · surface |  |
| 38 | val | `normalAxis` | normal · axis · surface |  |
| 39 | val | `halfWidthM` | half · width · surface |  |
| 40 | val | `halfHeightM` | half · height · surface |  |
| 49 | fun | `WindowViewport.planePointAt` | plane · point · 世界点 · WindowViewport · surface | 窗面上的归一化坐标 `(u, v)` 对应的世界点。 |
| 73 | class | `SurfaceViewImage` | surface · view · image · 窗面图像 · 一次 · 窗内投影 · 一张 | 一次「窗内投影」的结果：一张**窗面图像** + 几个可判定的读数。 |
| 74 | val | `widthPx` | width · surface |  |
| 75 | val | `heightPx` | height · surface |  |
| 76 | val | `argb` | argb · surface |  |
| 77 | val | `hitPixelCount` | hit · pixel · count · surface |  |
| 78 | val | `texelGroundSizeM` | texel · ground · size · surface |  |
| 79 | val | `windowGroundSpanM` | window · ground · span · surface |  |
| 96 | fun | `SurfaceViewImage.describe` | describe · 一行说明 · 日志 · SurfaceViewImage · surface | 一行说明，用于 `SURFACE-VIEW` 日志。 |
| 114 | class | `SurfaceRayHit` | surface · ray · hit · 平均球面 · 射线 · 交点 | 射线与**平均球面**的交点。 |
| 115 | val | `surfaceNormal` | surface · normal |  |
| 116 | val | `distanceM` | distance · surface |  |
| 133 | class | `SurfaceSample` | surface · sample · 命中样本 · 一条射线 | 一条射线的**命中样本**：光栅器逐纹素复用同一个实例，避免每像素建对象。 |
| 160 | fun | `SurfaceSample.setHit` | set · hit · 光栅器内部 · SurfaceSample · surface | 一次性写入命中几何（光栅器内部用）。 |
| 168 | fun | `SurfaceSample.setRay` | set · ray · 光栅器内部 · SurfaceSample · surface | 一次性写入射线与纹素地距（光栅器内部用）。 |
| 183 | interface | `SurfaceViewPainter` | surface · view · painter · 唯一接口 | 「窗外那块地表长什么样」的唯一接口。 |
| 232 | fun | `SurfaceViewPainter.colorInto` | color · into · 写进复用容器 · SurfaceViewPainter · surface | 命中点的表面颜色，**写进复用容器**（热循环的唯一入口）。 |
| 254 | fun | `SurfaceViewPainter.skyColorInto` | sky · color · into · 未命中地表 · 射线 · 地平线 · SurfaceViewPainter · surface | 射线**未命中地表**（地平线以上）时该画什么。 |
| 266 | fun | `SurfaceViewPainter.colorAt` | color · 会分配对象 · 便利版本 · SurfaceViewPainter · surface | 命中点的表面颜色（**会分配对象**的便利版本）。 |
| 295 | object | `SurfaceRaycast` | surface · raycast · 屏幕角 · 换算成 · 地表角 | 射线与球面求交 + 把"屏幕角"换算成"地表角"。 |
| 309 | fun | `SurfaceRaycast.hit` | hit · SurfaceRaycast · surface | 求射线与平均球面的交点。 |
| 348 | fun | `SurfaceRaycast.isSurfaceVisibleInto` | surface · visible · into · 只看可见性，不算交点法线 · 看可见性 · 不算交点法线 · SurfaceRaycast | 射线是否打得到这颗平均球面（**只看可见性，不算交点法线**）。 |
| 386 | fun | `SurfaceRaycast.hitInto` | hit · into · 零分配版本 · 射线 · 球心方向 · 输出全部走标量 · SurfaceRaycast · surface | [hit] 的**零分配版本**：射线、球心方向、输出全部走标量 / 复用容器。 |
| 472 | object | `SurfaceViewRasterizer` | surface · view · rasterizer · 光栅化成一条射线 | 把一扇窗的每个纹素**光栅化成一条射线**，交给 [SurfaceViewPainter] 上色。 |
| 492 | fun | `SurfaceViewRasterizer.render` | render · SurfaceViewRasterizer · surface | 光栅化一张窗面图像。 |
| 677 | fun | `SurfaceViewRasterizer.sampleRayInto` | sample · ray · into · 零分配 · SurfaceViewRasterizer · surface | 追一条射线并把结果写进 [color]（**零分配**，热循环与超采样共用）。 |
| 746 | fun | `SurfaceViewRasterizer.featherHorizonEdges` | feather · horizon · edges · 超采样 · 硬台阶变成渐变 · 消除地平线锯齿 · SurfaceViewRasterizer · surface | 在"地 / 天"分界的纹素上做 2×2 超采样，把硬台阶变成渐变（消除地平线锯齿）。 |
| 898 | fun | `SurfaceViewRasterizer.isHorizonEdge` | horizon · edge · 交界 · 邻域里有不同状态 · SurfaceViewRasterizer · surface | 这个纹素是不是"地 / 天"交界（4 邻域里有不同状态）。 |
| 921 | fun | `SurfaceViewRasterizer.toArgb24` | argb24 · 线性 · 编码 · 传输曲线 · SurfaceViewRasterizer · surface | 线性 RGB → 0xRRGGBB（sRGB 编码，IEC 61966-2-1 传输曲线）。 |
| 930 | fun | `SurfaceViewRasterizer.encodeArgb24` | encode · argb24 · 三个线性分量 · 热循环 · 不收 · 收标量 · SurfaceViewRasterizer · surface | 三个线性分量 → 0xRRGGBB（热循环用：不收 `LinearRgb`，只收标量）。 |
| 938 | fun | `SurfaceViewRasterizer.encodeSrgb` | encode · srgb · 单个线性分量 · SurfaceViewRasterizer · surface | 单个线性分量 → 8 位 sRGB。 |

### `TerrainChunkKey.kt`

`app/src/main/java/com/spacetraveler/surface/TerrainChunkKey.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 33 | class | `TerrainChunkKey` | terrain · chunk · key · 稳定地址 · 一块地形 · 立方球六面 · 四叉树级别 · 面内格子坐标 · surface | 一块地形的**稳定地址**：立方球六面 + 四叉树级别 + 面内格子坐标（`landing-and-terrain.m… |
| 34 | val | `bodySeed` | body · seed · surface |  |
| 35 | val | `face` | face · surface |  |
| 36 | val | `level` | level · surface |  |
| 37 | val | `x` | surface |  |
| 38 | val | `y` | surface |  |
| 52 | fun | `TerrainChunkKey.chunkEdgeM` | chunk · edge · 块边长 · TerrainChunkKey · surface | 块边长（米）。 |
| 61 | fun | `TerrainChunkKey.centerDirection` | center · direction · 中心 · 方向 · 单位向量 · 天体坐标系 · TerrainChunkKey · surface | 块**中心**方向（单位向量，天体坐标系）。 |
| 72 | fun | `TerrainChunkKey.directionAt` | direction · 块内归一化坐标 · 天体方向 · 单位向量 · TerrainChunkKey · surface | 块内归一化坐标 → 天体方向（单位向量）。 |
| 86 | fun | `TerrainChunkKey.chunkSeed` | chunk · seed · TerrainChunkKey · surface | 本块的派生种子。 |
| 94 | fun | `TerrainChunkKey.path` | path · 种子路径 · TerrainChunkKey · surface | 种子路径，例如 `terrain/-4213041532/f2/l15/9001:12033`。 |
| 97 | fun | `TerrainChunkKey.children` | children · 四个子块 · 一级 · 顺序 · TerrainChunkKey · surface | 四个子块（下一级），顺序为 `(0,0) (1,0) (0,1) (1,1)`。 |
| 110 | fun | `TerrainChunkKey.parent` | parent · 父块 · 级别 · 返回 · 整面没有父 · TerrainChunkKey · surface | 父块；级别 0 时返回 `null`（整面没有父）。 |
| 116 | fun | `TerrainChunkKey.addressHash` | address · hash · 保证 · 不同地址不同种子 · 碰撞概率可忽略 · TerrainChunkKey · surface | 整数地址的混淆值；保证"不同地址不同种子"的碰撞概率可忽略。 |
| 146 | fun | `faceDirection` | face · direction · 面内归一化坐标 · 天体方向 · 单位向量 · surface | 面内归一化坐标 `(u, v) ∈ [-1,1]²` → 天体方向（单位向量）。 |

### `TerrainChunkMesh.kt`

`app/src/main/java/com/spacetraveler/surface/TerrainChunkMesh.kt`

> 一块地形的**渲染网格数据**（单精度、块内相对坐标）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `ChunkMesh` | chunk · mesh · 渲染网格数据 · 一块地形 · 单精度 · surface | 一块地形的**渲染网格数据**（单精度、块内相对坐标）。 |
| 28 | val | `positionsM` | positions · surface |  |
| 29 | val | `normals` | normals · surface |  |
| 30 | val | `colors` | colors · surface |  |
| 31 | val | `indices` | indices · surface |  |
| 32 | val | `skirtVertexCount` | skirt · vertex · count · surface |  |
| 51 | fun | `ChunkMesh.positionAt` | position · ChunkMesh · surface | 顶点的位置（米，块内相对坐标）；[vertexIndex] 越界会抛 [IndexOutOfBoundsExcepti… |
| 61 | fun | `ChunkMesh.describe` | describe · 一行说明 · ChunkMesh · surface | 一行说明，用于 `S3` 日志与预算核对。 |
| 89 | object | `TerrainChunkMeshBuilder` | terrain · chunk · mesh · builder · 变成 · surface | 把 [TerrainChunkKey] 变成 [ChunkMesh]（`landing-and-terrain.md`… |
| 120 | fun | `TerrainChunkMeshBuilder.build` | build · 构建一块地形网格 · TerrainChunkMeshBuilder · surface | 构建一块地形网格。 |
| 250 | fun | `TerrainChunkMeshBuilder.colorOf` | color · TerrainChunkMeshBuilder · surface | 计算单个顶点的颜色（含光照与可选的距离雾）。 |
| 280 | fun | `TerrainChunkMeshBuilder.writeVertex` | write · vertex · TerrainChunkMeshBuilder · surface | 把顶点写进三个平铺数组。 |
| 302 | fun | `TerrainChunkMeshBuilder.gridPosition` | grid · position · 主网格第 · TerrainChunkMeshBuilder · surface | 主网格第 ([column], [row]) 个顶点的位置。 |
| 322 | fun | `TerrainChunkMeshBuilder.shouldFlipWinding` | should · flip · winding · TerrainChunkMeshBuilder · surface | 绕向是否需要反转。 |
| 333 | fun | `TerrainChunkMeshBuilder.emitQuad` | emit · quad · TerrainChunkMeshBuilder · surface | 按 `(first → second → third → fourth)` 的顺序追加两个三角形。 |
| 363 | fun | `TerrainChunkMeshBuilder.collectRing` | collect · ring · 沿周长一圈 · 顺序 · 不重复角点 · TerrainChunkMeshBuilder · surface | 收集四个边界上的顶点索引与方向，顺序为**沿周长一圈**（不重复角点）。 |
| 370 | fun | `add` | add · surface |  |
| 390 | fun | `TerrainChunkMeshBuilder.appendSkirt` | append · skirt · 生成裙边 · TerrainChunkMeshBuilder · surface | 生成裙边：把边界顶点沿径向下拉一段，再与原来的边界连成一圈墙。 |
| 467 | fun | `TerrainChunkMeshBuilder.positionAt` | position · TerrainChunkMeshBuilder · surface | 从平铺数组取一个顶点位置。 |
| 477 | fun | `TerrainChunkMeshBuilder.edgeM` | edge · TerrainChunkMeshBuilder · surface | 便于日志：块的边长（米）。 |
| 484 | fun | `TerrainChunkMeshBuilder.vertexSpacingM` | vertex · spacing · 顶点 · TerrainChunkMeshBuilder · surface | 便于日志：块的顶点间距（米 / 顶点）。 |

### `TerrainHeightField.kt`

`app/src/main/java/com/spacetraveler/surface/TerrainHeightField.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 38 | class | `TerrainHeightField` | terrain · height · field · 高度函数 · 地表 · 天体方向 · surface | 地表**高度函数**：`天体方向 → 相对平均球面的高度（米）`（`landing-and-terrain.md` §… |
| 39 | val | `bodySeed` | body · seed · surface |  |
| 40 | val | `amplitudeM` | amplitude · surface |  |
| 41 | val | `baseFrequency` | base · frequency · surface |  |
| 42 | val | `bandLimitRadiusM` | band · limit · radius · surface |  |
| 76 | fun | `TerrainHeightField.heightM` | height · 采样高度 · TerrainHeightField · surface | 采样高度（米，相对平均球面；正 = 高于平均球面）。 |
| 87 | fun | `TerrainHeightField.heightM` | height · 标量版本 · 热循环 · TerrainHeightField · surface | [heightM] 的**标量版本**（热循环用；与向量版同一个表达式）。 |
| 103 | fun | `TerrainHeightField.continentHeightM` | continent · height · 含大陆层 · 高度 · TerrainHeightField · surface | 只含大陆层**的高度（米）：把山脉与山脊层全部去掉。 |
| 114 | fun | `TerrainHeightField.continentHeightM` | continent · height · 标量版本 · 热循环 · TerrainHeightField · surface | [continentHeightM] 的**标量版本**（热循环用）。 |
| 134 | fun | `TerrainHeightField.heightForTexelM` | height · for · texel · 按采样尺度带限 · 高度 · TerrainHeightField · surface | 按采样尺度带限**的高度（米）：T2 曲壳带的逐纹素取色走这条路径。 |
| 148 | fun | `TerrainHeightField.heightForTexelM` | height · for · texel · 标量版本 · 热循环 · TerrainHeightField · surface | [heightForTexelM] 的**标量版本**（热循环用）。 |
| 166 | fun | `TerrainHeightField.detailWeightForTexel` | detail · weight · for · texel · 留大陆层 · 全部层 · TerrainHeightField · surface | 细节层的权重（0 = 只留大陆层，1 = 全部层）。 |
| 188 | fun | `TerrainHeightField.normalAt` | normal · 单位法线 · 天体坐标系 · TerrainHeightField · surface | 该处地表的**单位法线**（天体坐标系）。 |
| 218 | fun | `TerrainHeightField.normalAtInto` | normal · into · 零分配版本 · TerrainHeightField · surface | [normalAt] 的**零分配版本**：输入输出全是标量 / 复用容器。 |
| 292 | fun | `TerrainHeightField.heightAtOffset` | height · offset · 归一化方向 · 沿切向方向走 · 弧度 · 高度 · TerrainHeightField · surface | 沿切向方向走 [angularStep] 弧度后的**归一化方向**上的高度（米）。 |
| 317 | fun | `TerrainHeightField.detailHeightM` | detail · height · 细节层 · 基础 · 山脊 · 高度贡献 · 不含大陆层 · TerrainHeightField · surface | 细节层（基础 fBm + 山脊）的高度贡献（米），不含大陆层。 |
| 331 | fun | `TerrainHeightField.detailHeightM` | detail · height · 标量版本 · 热循环 · TerrainHeightField · surface | [detailHeightM] 的**标量版本**（热循环用）。 |
| 344 | fun | `TerrainHeightField.tangentEast` | tangent · east · 方向 · 单位向量 · 天体坐标系 · TerrainHeightField · surface | 采样点的切向"东"方向（单位向量，天体坐标系）。 |
| 361 | fun | `TerrainHeightField.sampleStepM` | sample · step · 最细 · 差分步长 · 特征尺度 · TerrainHeightField · surface | 差分步长（米）：**最细**特征尺度的 1/64。 |
| 481 | fun | `forBody` | for · body · 强制 · 振幅上界 · surface | 按天体尺度构造高度场，并**强制**振幅上界（§5.2），同时把真实半径交给带限门槛。 |

### `TerrainSurfacePainter.kt`

`app/src/main/java/com/spacetraveler/surface/TerrainSurfacePainter.kt`

> T2 曲壳带的**岩质 / 冰质天体**着色器：把一个命中点变成"那里长什么样"。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 33 | class | `TerrainSurfacePainter` | terrain · surface · painter · 岩质 / 冰质天体 · 曲壳带 · 岩质 · 冰质天体 · 着色器 · 一个命中点变成 · 里长什么样 | T2 曲壳带的**岩质 / 冰质天体**着色器：把一个命中点变成"那里长什么样"。 |
| 34 | val | `body` | body · surface |  |
| 35 | val | `field` | field · surface |  |
| 36 | val | `toBodyX` | body · surface |  |
| 37 | val | `toBodyY` | body · surface |  |
| 38 | val | `toBodyZ` | body · surface |  |
| 39 | val | `sunDirectionBody` | sun · direction · body · surface |  |
| 58 | fun | `TerrainSurfacePainter.colorInto` | color · into · TerrainSurfacePainter · surface |  |
| 119 | fun | `TerrainSurfacePainter.skyColorInto` | sky · color · into · 地平线 · 有大气 · 太阳盘 · 散射 · 无大气 · 透明 · TerrainSurfacePainter | 地平线以上：有大气 → [AtmosphericSky]（太阳盘 + 散射 + 云）；无大气 → 透明。 |

### `AtmosphericSkyTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/AtmosphericSkyTest.kt`

> 贴地天空：太阳盘比旁侧亮、日晕方向性、云层不崩成 NaN。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `AtmosphericSkyTest` | atmospheric · sky · test · 贴地天空 · 太阳盘比旁侧亮 · 日晕方向性 · 云层不崩成 · surface | 贴地天空：太阳盘比旁侧亮、日晕方向性、云层不崩成 NaN。 |

### `BodyScaleTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/BodyScaleTest.kt`

> `BodyScale` 的**几何事实锁**：把 `design/landing-and-terrain.md` §2…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `BodyScaleTest` | body · scale · test · 几何事实锁 · surface | `BodyScale` 的**几何事实锁**：把 `design/landing-and-terrain.md` §2… |
| 27 | fun | `BodyScaleTest.assertClose` | assert · close · 足够严 · BodyScaleTest · surface | 相对误差判据：0.5% 足够严，又不至于因为浮点末位抖动而失败。 |

### `EscapeConeGuideTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/EscapeConeGuideTest.kt`

> 干扰范围虚线圈的几何锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 10 | class | `EscapeConeGuideTest` | escape · cone · guide · test · surface | 干扰范围虚线圈的几何锁。 |

### `GasGiantSurfacePainterTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/GasGiantSurfacePainterTest.kt`

> `GasGiantSurfacePainter` 的**带限与"不是岩质"**事实锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `GasGiantSurfacePainterTest` | gas · giant · surface · painter · test · 带限与"不是岩质" · 带限 · 事实锁 | `GasGiantSurfacePainter` 的**带限与"不是岩质"**事实锁。 |
| 33 | fun | `GasGiantSurfacePainterTest.painter` | painter · 眼距取 · 贴着云顶看 · GasGiantSurfacePainterTest · surface | 眼距取 1.05 R：贴着云顶看，此时纹素最细。 |
| 46 | fun | `GasGiantSurfacePainterTest.hitAt` | hit · 造一个命 · GasGiantSurfacePainterTest · surface | 造一个命中：法线取任意单位方向，距离不参与颜色判定。 |

### `GazeConeFrameTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/GazeConeFrameTest.kt`

> 注视锥的**坐标系锁**（ADR-0012 的接线约定）：锥轴是"窗朝外的法线"，逐窗判定。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `GazeConeFrameTest` | gaze · cone · frame · test · 坐标系锁 · 注视锥 · 接线约定 · 锥轴 · 逐窗判定 · surface | 注视锥的**坐标系锁**（ADR-0012 的接线约定）：锥轴是"窗朝外的法线"，逐窗判定。 |
| 41 | fun | `GazeConeFrameTest.skyToStageYawedBy` | sky · stage · yawed · 天球 · 旋转 · 轴转 · 直接构造 · GazeConeFrameTest · surface | 天球 → Stage 的旋转：绕 Y 轴转 [degrees] 度（这是 `skyRotation` 的直接构造，与 … |
| 45 | fun | `GazeConeFrameTest.stageDirectionAfterYaw` | stage · direction · after · yaw · 行星 · GazeConeFrameTest · surface | 行星在 Stage 里的单位方向。 |
| 48 | fun | `GazeConeFrameTest.angleDegrees` | angle · degrees · GazeConeFrameTest · surface |  |

### `GazeConeLodTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/GazeConeLodTest.kt`

> 注视锥 LOD（ADR-0012）的行为锁：锥判定 + 回滞 + 最短停留。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `GazeConeLodTest` | gaze · cone · lod · test · 注视锥 · 锥判定 · 回滞 · 短停留 · surface | 注视锥 LOD（ADR-0012）的行为锁：锥判定 + 回滞 + 最短停留。 |
| 19 | fun | `GazeConeLodTest.directionRotatedBy` | direction · rotated · 转过 · 向右 · GazeConeLodTest · surface | 绕 Y 轴把 [forward] 转过 [degrees]（正 = 向右），用来构造"天体在视野里偏多少"。 |

### `HorizonAntialiasTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/HorizonAntialiasTest.kt`

> 地平线 / 天体临边的**抗锯齿**（`SurfaceViewRasterizer` 第二阶段 2×2 超采样）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `HorizonAntialiasTest` | horizon · antialias · test · 抗锯齿 · 地平线 · 天体临边 · 第二阶段 · 超采样 · surface | 地平线 / 天体临边的**抗锯齿**（`SurfaceViewRasterizer` 第二阶段 2×2 超采样）。 |
| 40 | fun | `HorizonAntialiasTest.painterOf` | painter · 建一个着色器 · HorizonAntialiasTest · surface | 建一个着色器。 |
| 78 | fun | `HorizonAntialiasTest.alphaOf` | alpha · HorizonAntialiasTest · surface |  |

### `LandingVisualProfileTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/LandingVisualProfileTest.kt`

> 降落视觉档（阶段 L0）的行为锁：云顶语义 + 位移开关 + 半径一致性。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 9 | class | `LandingVisualProfileTest` | landing · visual · profile · test · 降落视觉档 · 阶段 · 云顶语义 · 位移开关 · 半径一致性 · surface | 降落视觉档（阶段 L0）的行为锁：云顶语义 + 位移开关 + 半径一致性。 |

### `NearSurfaceDetailTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/NearSurfaceDetailTest.kt`

> FastNoiseLite 近景 albedo 的事实锁：同种子可复现、远距淡出、近距有对比。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 11 | class | `NearSurfaceDetailTest` | near · surface · detail · test · 近景 · 事实锁 · 同种子可复现 · 远距淡出 | FastNoiseLite 近景 albedo 的事实锁：同种子可复现、远距淡出、近距有对比。 |

### `SphereProxyBandShellTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SphereProxyBandShellTest.kt`

> 气巨 / 冰巨的 **T1 球面代理顶点色**（阶段 L0）：纬向条带，不能长大陆。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `SphereProxyBandShellTest` | sphere · proxy · band · shell · test · T1 球面代理顶点色 · 气巨 · 冰巨 · 球面代理顶点色 · 阶段 | 气巨 / 冰巨的 **T1 球面代理顶点色**（阶段 L0）：纬向条带，不能长大陆。 |

### `SphereProxyTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SphereProxyTest.kt`

> `SphereProxy` 的**视觉事实锁**（`design/landing-and-terrain.md` §1…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `SphereProxyTest` | sphere · proxy · test · 视觉事实锁 · surface | `SphereProxy` 的**视觉事实锁**（`design/landing-and-terrain.md` §1… |
| 215 | fun | `SphereProxyTest.diff` | diff · SphereProxyTest · surface | 两个数的绝对差。 |
| 244 | fun | `SphereProxyTest.vertex` | vertex · 取第 · 单位球 · SphereProxyTest · surface | 取第 [index] 个顶点的位置（单位球）。 |

### `SurfaceBandSelectorTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceBandSelectorTest.kt`

> 分带与回滞的**行为锁**（`design/landing-and-terrain.md` §2 / §2.1）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `SurfaceBandSelectorTest` | surface · band · selector · test · 行为锁 | 分带与回滞的**行为锁**（`design/landing-and-terrain.md` §2 / §2.1）。 |
| 21 | fun | `SurfaceBandSelectorTest.deg` | deg · 角度转成弧度 · SurfaceBandSelectorTest · surface | 便于书写：把角度转成弧度。 |

### `SurfaceContactTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceContactTest.kt`

> 解析高度场接触判定（`landing-and-terrain.md` §7.2）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `SurfaceContactTest` | surface · contact · test | 解析高度场接触判定（`landing-and-terrain.md` §7.2）。 |
| 38 | fun | `SurfaceContactTest.shipAtSurfacePlus` | ship · surface · plus · 离平均球面 · 换成系 · 坐标 · SurfaceContactTest | 把"离平均球面 `altitudeM` 米"换成系内 AU 坐标。 |

### `SurfaceProximityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceProximityTest.kt`

> 近域逼停 / 强制降档 / 刷回的行为锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `SurfaceProximityTest` | surface · proximity · test · 近域逼停 · 强制降档 | 近域逼停 / 强制降档 / 刷回的行为锁。 |

### `SurfaceRaycastTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceRaycastTest.kt`

> `SurfaceRaycast` 的**几何事实锁**：射线与平均球面求交、以及"屏幕角 → 地表角"的换算。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `SurfaceRaycastTest` | surface · raycast · test · 几何事实锁 · 屏幕角 · 地表角 · 换算 | `SurfaceRaycast` 的**几何事实锁**：射线与平均球面求交、以及"屏幕角 → 地表角"的换算。 |
| 38 | fun | `SurfaceRaycastTest.rayAt` | ray · 看向球心 · 轴上偏 · 角构造一条射线 · 即向 · SurfaceRaycastTest · surface | 在"看向球心"的轴上偏 ψ 角构造一条射线（绕 +Y 轴，即向 +X 偏）。 |
| 42 | fun | `SurfaceRaycastTest.sinTheta` | sin · theta · 物理半角 · SurfaceRaycastTest · surface | 物理半角 `sinθ = R / d`。 |

### `SurfaceViewAllocationTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceViewAllocationTest.kt`

> T2 光栅化的**每帧临时分配**上限（字节）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `SurfaceViewAllocationTest` | surface · view · allocation · test · 每帧临时分配 · 光栅化 · 字节 | T2 光栅化的**每帧临时分配**上限（字节）。 |
| 121 | fun | `SurfaceViewAllocationTest.allocateCounterOrNull` | allocate · counter · null · 拿一个 · 读取器 · 拿不到返回 · SurfaceViewAllocationTest · surface | 拿一个"本次线程已分配字节数"的读取器；拿不到返回 `null`。 |
| 135 | fun | `SurfaceViewAllocationTest.enableAllocationCounting` | enable · allocation · counting · 打开 · SurfaceViewAllocationTest · surface | 打开"统计每线程分配字节"；旧 JVM 上可能没有这个开关，打不开就当作已开。 |
| 147 | interface | `SurfaceViewAllocationTest.AllocationCounter` | allocation · counter · SurfaceViewAllocationTest · surface | 线程分配字节数的读取器（`fun interface` 让 lambda 直接当当实现）。 |
| 149 | fun | `AllocationCounter.allocatedBytes` | allocated · bytes · 线程 · AllocationCounter · surface | @param threadId JVM 线程 id |
| 158 | fun | `SurfaceViewAllocationTest.assertAllocation` | assert · allocation · SurfaceViewAllocationTest · surface | 量一次光栅化分配了多少字节。 |

### `SurfaceViewPreviewTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceViewPreviewTest.kt`

> T2 窗面投影的**离线预览**：把 [SurfaceViewRasterizer] 的真实输出写成 PNG，直接看。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | class | `SurfaceViewPreviewTest` | surface · view · preview · test · 离线预览 · 窗面投影 · 真实输出写成 · 直接看 | T2 窗面投影的**离线预览**：把 [SurfaceViewRasterizer] 的真实输出写成 PNG，直接看。 |
| 165 | fun | `SurfaceViewPreviewTest.assertTexelShrinksWithAltitude` | assert · texel · shrinks · with · altitude · 高度越低 · SurfaceViewPreviewTest · surface | 核心断言的可判定形式**：高度越低，窗心纹素覆盖的地表米数越小； * 且最高与最低之间必须差出至少两个数量级（否则"靠… |
| 187 | fun | `SurfaceViewPreviewTest.labelOf` | label · SurfaceViewPreviewTest · surface | 给高度起一个文件名安全的标签。 |
| 206 | fun | `SurfaceViewPreviewTest.writePng` | write · png · 窗面图像写成 · SurfaceViewPreviewTest · surface | 把窗面图像写成 PNG，并把读数打到测试输出里。 |
| 226 | fun | `SurfaceViewPreviewTest.channelStatsOf` | channel · stats · 取值范围 · 逐通道 · 大值 · SurfaceViewPreviewTest · surface | 逐通道的**取值范围**（命中像素上的最小值–最大值）。 |
| 256 | fun | `SurfaceViewPreviewTest.encodePng` | encode · png · 像素编码成 · 字节流 · SurfaceViewPreviewTest · surface | 把 ARGB 像素编码成 8 位 RGBA 的 PNG 字节流。 |
| 304 | fun | `SurfaceViewPreviewTest.writeChunk` | write · chunk · 写一个 · 长度 · 类型 · 数据 · 覆盖 · SurfaceViewPreviewTest · surface | 写一个 PNG 块：长度 + 类型 + 数据 + CRC32（CRC 覆盖"类型 + 数据"）。 |

### `SurfaceViewRasterizerTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/SurfaceViewRasterizerTest.kt`

> `SurfaceViewRasterizer` 的**验收事实锁**：窗面 → 射线 → 贴图像素这条链。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `SurfaceViewRasterizerTest` | surface · view · rasterizer · test · 验收事实锁 · 窗面 · 射线 | `SurfaceViewRasterizer` 的**验收事实锁**：窗面 → 射线 → 贴图像素这条链。 |
| 39 | fun | `SurfaceViewRasterizerTest.viewport` | viewport · 法线朝 · 即朝玩家 · SurfaceViewRasterizerTest · surface | 正对外部世界的窗面（法线朝 +Z，即朝玩家）。 |
| 54 | class | `SurfaceViewRasterizerTest.Probe` | probe · 红通道随 · 射线朝上程度 · 变化 · SurfaceViewRasterizerTest · surface | 测试用着色器：红通道随"射线朝上程度"变化，绿通道随法线朝上程度变化。 |
| 59 | fun | `Probe.colorInto` | color · into · Probe · surface |  |
| 276 | fun | `SurfaceViewRasterizerTest.redAt` | red · SurfaceViewRasterizerTest · surface | 取某像素的红通道（0–255）。 |
| 280 | fun | `SurfaceViewRasterizerTest.greenAt` | green · SurfaceViewRasterizerTest · surface | 取某像素的绿通道（0–255）。 |

### `TerrainBandLimitTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/TerrainBandLimitTest.kt`

> `TerrainHeightField` 的**带限采样**（`heightForTexelM` / `detailW…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `TerrainBandLimitTest` | terrain · band · limit · test · 带限采样 · surface | `TerrainHeightField` 的**带限采样**（`heightForTexelM` / `detailW… |

### `TerrainChunkKeyTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/TerrainChunkKeyTest.kt`

> `TerrainChunkKey` 的**地址事实锁**（`design/landing-and-terrain.md…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `TerrainChunkKeyTest` | terrain · chunk · key · test · 地址事实锁 · surface | `TerrainChunkKey` 的**地址事实锁**（`design/landing-and-terrain.md… |
| 24 | fun | `TerrainChunkKeyTest.assertRelative` | assert · relative · 块边长判据 · 足够抓住 · 少算一级 · TerrainChunkKeyTest · surface | 块边长判据：0.5% 足够抓住"少算一级"（差 4 倍），又不会被取整影响。 |
| 174 | fun | `TerrainChunkKeyTest.sqrt3` | sqrt3 · 角点判据 · TerrainChunkKeyTest · surface | √3，用于角点判据。 |

### `TerrainChunkMeshTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/TerrainChunkMeshTest.kt`

> `TerrainChunkMeshBuilder` 的**几何事实锁**（`design/landing-and-te…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `TerrainChunkMeshTest` | terrain · chunk · mesh · test · 几何事实锁 · surface | `TerrainChunkMeshBuilder` 的**几何事实锁**（`design/landing-and-te… |
| 30 | fun | `TerrainChunkMeshTest.assertRelative` | assert · relative · TerrainChunkMeshTest · surface | 相对误差判据。 |
| 36 | fun | `TerrainChunkMeshTest.chunk` | chunk · 静态一块 · TerrainChunkMeshTest · surface | L15 的块（305 m）：S3 里用来做"静态一块"的观察对象。 |
| 261 | fun | `averageDistanceToSky` | average · distance · sky · surface |  |

### `TerrainHeightFieldTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/TerrainHeightFieldTest.kt`

> `TerrainHeightField` 的**纯函数性质锁**（`design/landing-and-terrai…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `TerrainHeightFieldTest` | terrain · height · field · test · 纯函数性质锁 · surface | `TerrainHeightField` 的**纯函数性质锁**（`design/landing-and-terrai… |

### `TerrainScalarOverloadTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/TerrainScalarOverloadTest.kt`

> `TerrainHeightField` 的**标量重载**与向量重载必须给出同一个数 —— 事实锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `TerrainScalarOverloadTest` | terrain · scalar · overload · test · 标量重载 · 事实锁 · surface | `TerrainHeightField` 的**标量重载**与向量重载必须给出同一个数 —— 事实锁。 |

### `TerrainSkyFillTest.kt`（测试）

`app/src/test/java/com/spacetraveler/surface/TerrainSkyFillTest.kt`

> 地平线以上的**大气渐变**（`SurfaceViewPainter.skyColorInto`）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `TerrainSkyFillTest` | terrain · sky · fill · test · 大气渐变 · 地平线 · surface | 地平线以上的**大气渐变**（`SurfaceViewPainter.skyColorInto`）。 |
| 27 | fun | `TerrainSkyFillTest.painterOf` | painter · TerrainSkyFillTest · surface |  |

## `tablet`（27 文件 · 446 声明）

### `AxisSlider.kt`

`app/src/main/java/com/spacetraveler/tablet/flight/AxisSlider.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 69 | fun | `AxisSlider` | axis · slider · 一维滑块 · 横向翻滚 · 纵向推力 · tablet | 一维滑块（横向翻滚 / 纵向推力）。 |
| 116 | fun | `positionOf` | position · 盘面像素坐标 · 位置 · tablet | 盘面像素坐标 → `0..1` 位置。 |
| 126 | fun | `pixelOf` | pixel · 位置 · 盘面像素坐标 · 画手柄 · tablet | 位置 → 盘面像素坐标（画手柄用）。 |
| 134 | fun | `applyValue` | apply · value · tablet |  |
| 139 | fun | `release` | release · tablet |  |
| 254 | class | `SliderAxis` | slider · axis · 滑块方向 · tablet | 滑块方向。 |
| 263 | fun | `SliderAxis.center` | center · 位置值 · SliderAxis · tablet | 该方向"居中"对应的位置值。 |
| 267 | fun | `centerOf` | center · tablet | 某个方向的居中位置（0.5）。 |
| 275 | val | `EXTERNAL_VALUE_EPSILON` | external · value · epsilon · 部值视 · 同一位置 · 容差 · tablet | [AxisSlider.externalValue] 与内部值视为"同一位置"的容差。 |

### `ControlGeometry.kt`

`app/src/main/java/com/spacetraveler/tablet/flight/ControlGeometry.kt`

> 控件几何：**像素 → 归一化值**的换算。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | object | `ControlGeometry` | control · geometry · 像素 → 归一化值 · 控件几何 · 像素 · 归一化值 · 换算 · tablet | 控件几何：**像素 → 归一化值**的换算。 |
| 28 | fun | `ControlGeometry.padDeflectionFromPixels` | pad · deflection · from · pixels · 轮盘 · ControlGeometry · tablet | 轮盘：把指针像素坐标换算成归一化位移。 |
| 57 | fun | `ControlGeometry.verticalPositionFromPixels` | vertical · position · from · pixels · 0 在底部 · 纵向滑块 · 指针像素 · 底部 · 往上推 · ControlGeometry | 纵向滑块：指针像素 → `0..1`，**0 在底部**（往上推 = 更大的值）。 |
| 68 | fun | `ControlGeometry.horizontalPositionFromPixels` | horizontal · position · from · pixels · 横向滑块 · 指针像素 · ControlGeometry · tablet | 横向滑块：指针像素 → `0..1`，0 在左。 |
| 79 | fun | `ControlGeometry.verticalPixelOf` | vertical · pixel · 位置 · 手柄像素 · 纵向滑块 · ControlGeometry · tablet | 位置 → 手柄像素 y（纵向滑块）。 |
| 87 | fun | `ControlGeometry.horizontalPixelOf` | horizontal · pixel · 位置 · 手柄像素 · 横向滑块 · ControlGeometry · tablet | 位置 → 手柄像素 x（横向滑块）。 |

### `FlightAppScreen.kt`

`app/src/main/java/com/spacetraveler/tablet/flight/FlightAppScreen.kt`

> 驾驶台应用的界面。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 99 | fun | `FlightAppScreen` | flight · app · screen · tablet | 驾驶台应用的界面。 |
| 236 | val | `PAD_SIZE` | pad · size · 轮盘直径 · tablet | 轮盘直径（dp）。 |
| 244 | val | `THROTTLE_COLUMN_WIDTH` | throttle · column · width · tablet | 推力杆那一列的宽度（dp）。 |
| 247 | val | `THROTTLE_TRACK_WIDTH` | throttle · track · width · 推力杆滑块宽度 · tablet | 推力杆滑块宽度（dp）：拇指能按住，又不至于占掉整列。 |
| 250 | val | `THROTTLE_RAIL_WIDTH` | throttle · rail · width · 推力杆色带宽度 · 太细看不清分区 · tablet | 推力杆色带宽度（dp）：太细看不清分区，太粗会喧宾夺主。 |
| 258 | val | `HUD_HEIGHT` | hud · height · tablet | HUD 卡片的固定高度（dp）。 |
| 266 | val | `HUD_SPEED_WIDTH` | hud · speed · width · tablet | 速度读数的固定宽度（dp）。 |
| 269 | val | `ROLL_SLIDER_HEIGHT` | roll · slider · height · tablet | 横向翻滚滑块的高度（dp）。 |
| 272 | val | `ROLL_LABEL_WIDTH` | roll · label · width · tablet | 翻滚条左侧标签列宽度（dp）。 |
| 280 | val | `LOCK_BUTTON_HEIGHT` | lock · button · height · 锁定 · 按钮高度 · tablet | "锁定"按钮高度（dp）。 |
| 283 | val | `TAG_FLIGHT_UI` | tag · flight · 方便 · 过滤 · tablet | 驾驶台布局诊断日志的 tag（与面板的组合日志分开，方便 `logcat -s` 过滤）。 |
| 302 | fun | `TelemetryCard` | telemetry · card · 卡片 · 速度 · 档位 · 航程 · 跃迁状态 · tablet | HUD 卡片：速度 / 档位 / 航程 + 船头正对的天体 + 跃迁状态。 |
| 413 | fun | `LockTargetButton` | lock · target · button · 锁定 · 按钮 · tablet | "锁定"按钮：把船头朝向的候选锁下来。 |
| 463 | fun | `TierLadder` | tier · ladder · 档位阶梯 · 五档竖排 · tablet | 档位阶梯：五档竖排，当前档高亮，右侧是本档的速度上限。 |
| 491 | fun | `OverdriveHoldBar` | overdrive · hold · bar · 升档按住进度条 · tablet | 升档按住进度条：填满的一瞬间会升档。 |
| 524 | fun | `TierLadderRow` | tier · ladder · row · 左色条 · 名称 · 右上限读数 · tablet | 档位阶梯里的一行：左色条 + 名称，右上限读数。 |
| 576 | fun | `WarpPanel` | warp · panel · 跃迁面板 · 目标 · 距离 · tablet | 跃迁面板：目标 / 距离 / 充能或倒计时。 |
| 675 | fun | `ArrivalSection` | arrival · section · 跃迁面板里 · 小节 · 干成员行 · tablet | 跃迁面板里的「已抵达」小节：一行摘要 + 若干成员行。 |
| 707 | val | `MAX_ARRIVED_BODY_LINES` | max · arrived · body · lines · tablet | 抵达小节里最多列几颗行星（再多的折成"另 N 颗"）。 |
| 717 | fun | `warpProgress` | warp · progress · 跃迁进度 · tablet | 跃迁进度 `0..1`；没有进度可画时返回 `null`。 |
| 727 | fun | `phaseColor` | phase · color · 进行 · tablet | 相位对应的颜色：充能用橙（等待）、跃迁中用青（进行）、抵达用绿。 |
| 737 | fun | `warpPhaseLabel` | warp · phase · label · tablet | 相位的中文短标签（HUD 右上角那一格）。 |
| 757 | fun | `WarpProgressBar` | warp · progress · bar · 一条细进度条 · tablet | 一条细进度条（高 4 dp）。 |
| 789 | fun | `ThrottleColumn` | throttle · column · 推力杆 · 纵向 · 不回 · 分区色带 · 分区说明 · tablet | 推力杆（纵向、不回中）+ 分区色带 + 分区说明。 |
| 848 | fun | `RollSliderRow` | roll · slider · row · 横向翻滚滑块行 · 标签 · 滑块 · tablet | 横向翻滚滑块行：标签 + **短**滑块。 |
| 879 | fun | `StopRow` | stop · row · 并把推力杆收回零速点 · 全停按钮 · 含模拟轴 · 推力杆收回零速点 · tablet | 全停按钮：清掉所有输入（含模拟轴），**并把推力杆收回零速点**。 |
| 906 | fun | `throttleZoneLabel` | throttle · zone · label · tablet | 推力杆当前所处区段的一句话说明。 |
| 917 | fun | `zoneColor` | zone · color · tablet | 区段说明的颜色：越界与降档需要显眼，其余保持次要色。 |
| 931 | fun | `throttleTravelPercent` | throttle · travel · percent · 四舍五入到整数 · tablet | 推力杆当前行程占本档的百分比（四舍五入到整数）。 |

### `StickPad.kt`

`app/src/main/java/com/spacetraveler/tablet/flight/StickPad.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 64 | fun | `StickPad` | stick · pad · 离中心的距离决定速度 · 二维轮盘 · 复位摇杆 · 方向决定转向 · 平移方向 · tablet | 二维轮盘（"复位摇杆"）：方向决定转向 / 平移方向，**离中心的距离决定速度**。 |
| 89 | fun | `PadSurface` | pad · surface · 圆形底盘 · 十字准线 · 死区圈 · tablet | 轮盘的盘面本体：圆形底盘 + 十字准线 + 死区圈 + 可动的手柄。 |
| 104 | fun | `deflectionOf` | deflection · tablet | 把盘面像素坐标换算成归一化位移（夹紧在单位圆内）。 |
| 113 | fun | `emit` | emit · 同步手柄图形 · 同步写 · 不留一帧延迟 · tablet | 把归一化位移推给上层，并同步手柄图形（同步写，不留一帧延迟）。 |
| 120 | fun | `release` | release · 松手 · 手柄弹回中心 · tablet | 松手：手柄弹回中心，同时输入归零。 |

### `ThrottleZoneRail.kt`

`app/src/main/java/com/spacetraveler/tablet/flight/ThrottleZoneRail.kt`

> 推力杆旁边的**行程色带**：把"哪一段是后退 / 行程 / 越界"直接画出来。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | fun | `ThrottleZoneRail` | throttle · zone · rail · 行程色带 · 推力杆旁边 · 行程 · 越界 · tablet | 推力杆旁边的**行程色带**：把"哪一段是后退 / 行程 / 越界"直接画出来。 |
| 37 | fun | `band` | band · 行程比例区间 · 画成一条竖带 · 杆位 · tablet | 把"行程比例区间"画成一条竖带；`from`/`to` 都是 0..1 的杆位。 |

### `HmdPoseSource.kt`

`app/src/main/java/com/spacetraveler/tablet/HmdPoseSource.kt`

> 头部一次采样：位置 + 前向。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `HeadPose` | head · pose · 头部一次采样 · 位置 · tablet | 头部一次采样：位置 + 前向。 |
| 44 | class | `HmdPoseSource` | hmd · pose · source · 适配层 · 头部追踪 · 唯一 · 地方 · tablet | 头部追踪的**适配层**（唯一 import `com.pico.spatial.tracking.*` 的地方）。 |
| 70 | fun | `HmdPoseSource.start` | start · 启动追踪 · HmdPoseSource · tablet | 启动追踪。 |
| 89 | fun | `HmdPoseSource.current` | current · HmdPoseSource · tablet | 读一次当前头姿。 |
| 119 | fun | `HmdPoseSource.stop` | stop · 停止追踪 · HmdPoseSource · tablet | 停止追踪。 |
| 140 | val | `LOCAL_FORWARD` | local · forward · 约定 · 别混 · tablet | 头显局部的正前方（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。 |
| 143 | val | `MIN_FORWARD_LENGTH_SQUARED` | min · forward · length · squared · tablet | 前向向量的最小模长平方：低于它就当作没有姿态（退化四元数会给零向量）。 |
| 145 | val | `TAG_HMD` | tag · hmd · tablet |  |

### `NavigationAppScreen.kt`

`app/src/main/java/com/spacetraveler/tablet/navigation/NavigationAppScreen.kt`

> 平板「导航」应用页（设计稿 `docs/design/navigation-hud.md` §8 的 N3）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 65 | fun | `NavigationAppScreen` | navigation · app · screen · 平板 · 导航 · 设计稿 · tablet | 平板「导航」应用页（设计稿 `docs/design/navigation-hud.md` §8 的 N3）。 |
| 157 | fun | `findTargetById` | find · target · 找不到返回 · tablet | 按 id 找到可锁定的目标（找不到返回 `null`）。 |
| 162 | fun | `SectionTitle` | section · title · 分区小标题 · 比正文小一档 · 比说明亮一档 · tablet | 分区小标题（比正文小一档、比说明亮一档）。 |
| 173 | fun | `BodyRow` | body · row · 左名字 · 层级 · 距离 · tablet | 一行的写法：左名字 + 层级 / 距离，右状态或可点提示。 |
| 216 | fun | `EmptyState` | empty · state · tablet | 不在行星系时的说明：必须给出"下一步做什么"。 |

### `PanelDrag.kt`

`app/src/main/java/com/spacetraveler/tablet/PanelDrag.kt`

> 面板内**自己实现的拖拽手势**：不依赖平台的 `touchSlop`。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 55 | fun | `detectPanelDrag` | detect · panel · drag · 自己实现的拖拽手势 · 面板 · 不依赖平台 · tablet | 面板内**自己实现的拖拽手势**：不依赖平台的 `touchSlop`。 |
| 121 | fun | `panelVerticalScroll` | panel · vertical · scroll · 自己实现 · 竖直滚动 · 一样绕开平台 · tablet | 竖直滚动，**自己实现**：与 [detectPanelDrag] 一样绕开平台 `touchSlop`。 |
| 158 | val | `PANEL_DRAG_THRESHOLD_PX` | panel · drag · threshold · 面板像素 · tablet | 面板内控件统一的起拖门槛（面板像素）。 |

### `PointerProbe.kt`

`app/src/main/java/com/spacetraveler/tablet/PointerProbe.kt`

> 平板指针事件的**只读旁路探针**（排查"触摸拖拽经常没反应"用）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 47 | fun | `pointerProbe` | pointer · probe · 只读旁路探针 · 平板指针事件 · 读旁路探针 · 排查 · 触摸拖拽经常没反 · tablet | 平板指针事件的**只读旁路探针**（排查"触摸拖拽经常没反应"用）。 |
| 61 | fun | `logPointerGestures` | log · pointer · gestures · 观察一次完整手势 · 抬起 · 指针消失 · 行日志 · tablet | 观察一次完整手势（按下 → 若干 move → 抬起 / 指针消失）并打 2–3 行日志。 |
| 119 | fun | `describeInPixels` | describe · pixels · 日志坐标 · 原样 · tablet | 日志坐标：`(x, y)`，单位是面板像素（原样，不做任何换算）。 |
| 123 | fun | `oneDecimal` | one · decimal · 保留一位小数 · tablet | 保留一位小数（日志对齐用）。 |
| 133 | val | `PANEL_MILLIMETERS_PER_PIXEL` | panel · millimeters · per · pixel · 面板 · 毫米 · tablet | 面板上 1 像素对应的物理长度（毫米）。 |
| 136 | val | `TAG_POINTER_PROBE` | tag · pointer · probe · 日志 · 一起看 · tablet | 日志 tag：与项目其他日志同一个，`adb logcat -s SpaceTraveler` 就能一起看。 |

### `PortholeEditorHost.kt`

`app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 278 | class | `PortholeEditorHost` | porthole · editor · host · 组合根 · 舷窗编辑系统 · 房间扫描 · 场景容器 · 贴图 · tablet | 舷窗编辑系统的**组合根**：把"房间扫描 / 场景容器 / 贴图"三路异步输入合成一套编辑状态。 |
| 878 | class | `PortholeEditorHost.PendingSkySwap` | pending · sky · swap · PortholeEditorHost · tablet | 一次已受理、尚未执行的背景切换。 |
| 907 | fun | `PortholeEditorHost.registerPanel` | register · panel · PortholeEditorHost · tablet | 在 `attachments` 作用域里登记平板面板。 |
| 917 | fun | `PortholeEditorHost.registerTabletTerminal` | register · tablet · terminal · 打开平板终端 · PortholeEditorHost | 把"打开平板终端"的处理器接到跨容器通道上（`Stage` 组合好之后调用一次）。 |
| 931 | fun | `PortholeEditorHost.attachWindowNavigator` | attach · window · navigator · PortholeEditorHost · tablet | 注入容器的导航句柄（`UniverseStage` 组合好之后调用）。 |
| 947 | fun | `PortholeEditorHost.showTabletTerminal` | show · tablet · terminal · 玩家当前视角附近 · 模拟平板搬到 · PortholeEditorHost | 把模拟平板搬到**玩家当前视角附近**（默认窗口的按钮走 [TabletTerminalLink] 调到这里）。 |
| 961 | fun | `PortholeEditorHost.placeTabletInFrontOfViewer` | place · tablet · front · viewer · 摆一次平板 · PortholeEditorHost | 按"玩家当前视角前方"摆一次平板（首次出现与每次召唤走同一条规则）。 |
| 987 | fun | `PortholeEditorHost.applyTabletPose` | apply · tablet · pose · PortholeEditorHost | 按一份头姿摆放平板背板。 |
| 1021 | fun | `PortholeEditorHost.retryTabletRefresh` | retry · tablet · refresh · 到头姿 · 背板 · 落地 · PortholeEditorHost | 帧循环里的重试：等到头姿 / 背板可用时把[挂起的请求][tabletRefreshPending]落地。 |
| 1040 | fun | `PortholeEditorHost.ensureHeadPose` | ensure · head · pose · PortholeEditorHost · tablet | 取（必要时启动）头姿来源。 |
| 1066 | fun | `PortholeEditorHost.currentEyePositionM` | current · eye · position · 坐标 · PortholeEditorHost · tablet | 当前眼睛位置（米，Stage 坐标）：天球跟眼的输入。 |
| 1093 | fun | `PortholeEditorHost.bindContent` | bind · content · PortholeEditorHost · tablet | 场景容器与面板实体就绪（`SpatialView` 的 `initial`）。 |
| 1109 | fun | `PortholeEditorHost.supplyRoom` | supply · room · 房间扫描到达 · 协程侧 · PortholeEditorHost · tablet | 房间扫描到达（协程侧）。 |
| 1129 | fun | `PortholeEditorHost.startTabletShellLoad` | start · tablet · shell · load · PortholeEditorHost | 起一次平板壳体的后台加载（幂等）。 |
| 1157 | fun | `PortholeEditorHost.supplyAssets` | supply · assets · 里生成后回传 · PortholeEditorHost · tablet | 星空贴图与星表到达（`content` lambda 里生成后回传）。 |
| 1178 | fun | `PortholeEditorHost.buildWarpTargeting` | build · warp · targeting · 程序化成员 · PortholeEditorHost · tablet | 由深空星表建跃迁目标表（团 + 程序化成员）。 |
| 1200 | fun | `PortholeEditorHost.warpAimAttitude` | warp · aim · attitude · 最近的真实星系团 · 调试 · PortholeEditorHost · tablet | 调试：开局姿态对齐到**最近的真实星系团**（[DEBUG_WARP_AIM_TARGET]）。 |
| 1234 | fun | `PortholeEditorHost.installDebugStarAhead` | install · debug · star · ahead · 一颗主序星的正前方 · 调试 · 飞船摆 · PortholeEditorHost · tablet | 调试：把飞船摆在**一颗主序星的正前方**，并把该行星系的天体挂到窗外 * （[DEBUG_START_IN_FRON… |
| 1253 | fun | `PortholeEditorHost.installDebugCompactAhead` | install · debug · compact · ahead · 一个致密中心天体（黑洞 / 中子星）的正前方 · 调试 · 飞船摆 · 一个致密中心天体 · 黑洞 · 子星 | 调试：把飞船摆在**一个致密中心天体（黑洞 / 中子星）的正前方** * （[DEBUG_START_IN_FRONT… |
| 1269 | fun | `PortholeEditorHost.installDebugCenterBodyAhead` | install · debug · center · body · ahead · 两个调试入口共 · PortholeEditorHost · tablet | 把一个系统的中心天体挂到窗外正前方（两个调试入口共用）。 |
| 1335 | fun | `PortholeEditorHost.installDebugPlanetAhead` | install · debug · planet · ahead · 某颗行星的近旁 · 调试 · 飞船摆 · 超巡档起步 · PortholeEditorHost · tablet | 调试：把飞船摆在**某颗行星的近旁**并以超巡档起步（[DEBUG_START_NEAR_PLANET]）。 |
| 1423 | fun | `PortholeEditorHost.installDebugStarNear` | install · debug · star · near · 主星表面刷回高度 · 调试 · 飞船摆 · PortholeEditorHost · tablet | 调试：把飞船摆在**主星表面刷回高度**的正前方并以超巡档起步 * （[DEBUG_START_NEAR_STAR]）。 |
| 1482 | fun | `PortholeEditorHost.startDebugCommandServerIfDebuggable` | start · debug · command · server · debuggable · PortholeEditorHost · tablet | 可调试包才启动局域网指令通道。 |
| 1498 | fun | `PortholeEditorHost.drainDebugCommands` | drain · debug · commands · 帧循环入口 · PortholeEditorHost · tablet | 帧循环入口：把排队中的指令一次执行完。 |
| 1529 | fun | `PortholeEditorHost.executeDebugCommand` | execute · debug · command · 只在帧循环线程 · 执行一条指令 · 帧循环线程 · PortholeEditorHost · tablet | 执行一条指令（**只在帧循环线程**调用）。 |
| 1611 | fun | `PortholeEditorHost.setHomePanelVisible` | set · home · panel · visible · 收起 · 恢复默认窗口容器 · 首页面板 · PortholeEditorHost · tablet | 收起 / 恢复默认窗口容器（房间里那张 2D 首页面板）。 |
| 1658 | fun | `PortholeEditorHost.setTabletVisible` | set · tablet · visible · 召唤 · 收起 · PortholeEditorHost | 召唤 / 收起 Stage 里的模拟平板。 |
| 1687 | fun | `PortholeEditorHost.openTabletApp` | open · tablet · app · 回主屏 · PortholeEditorHost | 模拟点平板主屏上的应用图标 / 回主屏。 |
| 1706 | fun | `PortholeEditorHost.lockFlightTarget` | lock · flight · target · 船头朝向的候选 · 驾驶台 · 锁定 · 按钮 · PortholeEditorHost · tablet | 驾驶台"锁定"按钮：把**船头朝向的候选**锁下来（导航球不再自动锁定）。 |
| 1736 | fun | `PortholeEditorHost.lockNavigationTarget` | lock · navigation · target · 同一份 · 导航页点一行 · 锁定状态 · PortholeEditorHost · tablet | 导航页点一行：锁定该目标（与 HUD 读的是**同一份**锁定状态）。 |
| 1755 | fun | `PortholeEditorHost.clearNavigationTarget` | clear · navigation · target · 导航页解除锁定 · 一次 · PortholeEditorHost · tablet | 导航页解除锁定（下一次 [FlightSession.advanceBy] 会重新在瞄准锥里找目标）。 |
| 1773 | fun | `PortholeEditorHost.showTabletPage` | show · tablet · page · PortholeEditorHost | 模拟在舷窗应用里切页。 |
| 1779 | fun | `PortholeEditorHost.pressTabletBack` | press · tablet · back · 模拟按平板 · 返回 · PortholeEditorHost | 模拟按平板的「返回」；已在主屏时说明"不再退"。 |
| 1790 | fun | `PortholeEditorHost.pressTabletStop` | press · tablet · stop · 模拟按驾驶台 · 全停 · PortholeEditorHost | 模拟按驾驶台的「全停」。 |
| 1811 | fun | `PortholeEditorHost.pushTabletAxis` | push · tablet · axis · 翻滚条 · PortholeEditorHost | 模拟推平板上的轮盘 / 翻滚条。 |
| 1818 | fun | `PortholeEditorHost.tabletStatusLine` | tablet · status · line · 打一行平板状态 · 层级 · 背板可见性 · 近一次导航 · PortholeEditorHost | 打一行平板状态：层级 / 当前页 / 背板可见性 / 最近一次导航。 |
| 1834 | fun | `PortholeEditorHost.executeFlightDebugCommand` | execute · flight · debug · command · 依赖飞行会话 · 执行一条 · 指令 · PortholeEditorHost · tablet | 执行一条**依赖飞行会话**的指令。 |
| 1904 | fun | `PortholeEditorHost.installDebugArrival` | install · debug · arrival · 到站位置 · 飞船摆到 · 进入超巡 · 指令 · PortholeEditorHost · tablet | 把飞船摆到**到站位置**并进入超巡（`arrival` 指令）。 |
| 1967 | fun | `PortholeEditorHost.faceDebugDirection` | face · debug · direction · 天球方向 · 指令 · PortholeEditorHost · tablet | 把船头对准一个**天球方向**（`face` 指令）。 |
| 2013 | fun | `PortholeEditorHost.debugStatusLine` | debug · status · line · PortholeEditorHost · tablet | `status` 指令的一行输出。 |
| 2064 | fun | `PortholeEditorHost.debugPlanetSystem` | debug · planet · system · 带行星 · 挑一个 · 系统 · PortholeEditorHost · tablet | 为 [DEBUG_PLANET_VIEW_HALF_ANGLE_DEG] 挑一个**带行星**的系统。 |
| 2085 | fun | `PortholeEditorHost.distanceAuBetween` | distance · between · PortholeEditorHost · tablet | 两个系内局部坐标之间的语义距离（AU）。 |
| 2101 | fun | `PortholeEditorHost.distanceAuFrom` | distance · from · 双精度 · PortholeEditorHost · tablet | 船位到天体中心的距离（AU，**双精度**）。 |
| 2118 | fun | `PortholeEditorHost.terrainFieldOf` | terrain · field · 气巨 · 冰巨返回 · 云顶没有山脉 · 走平均球面 · PortholeEditorHost · tablet | 岩质行星的解析高度场；气巨 / 冰巨返回 `null`（云顶没有山脉，走平均球面）。 |
| 2139 | fun | `PortholeEditorHost.nearestSurfaceAltitudeAu` | nearest · surface · altitude · PortholeEditorHost · tablet | 离最近天体表面的高度（AU）。 |
| 2168 | fun | `PortholeEditorHost.debugCenterSystem` | debug · center · system · 确定性 · 同一个 · 永远同一个系统 · PortholeEditorHost · tablet | 从固定前缀里找一个中心天体类型符合要求的系统（确定性的：同一个 id 永远同一个系统）。 |
| 2212 | fun | `PortholeEditorHost.replaceSkyTexture` | replace · sky · texture · 换星空贴图 · 热切换 · PortholeEditorHost · tablet | 换星空贴图（4K ⇄ 8K 热切换）。 |
| 2243 | fun | `PortholeEditorHost.requestSkySwap` | request · sky · swap · 带遮挡 · 请求一次 · 天空背景切换 · 抬盖 · 执行 · 揭盖 · PortholeEditorHost | 请求一次**带遮挡**的天空背景切换：抬盖 0.12 s → 执行 [apply] → 揭盖 0.18 s。 |
| 2262 | fun | `PortholeEditorHost.advanceSkyBackdrop` | advance · sky · backdrop · 推进背景切换 · PortholeEditorHost · tablet | 推进背景切换（每帧一次，由 [advanceFlight] 调）。 |
| 2307 | fun | `PortholeEditorHost.runApproachDemo` | run · approach · demo · 驱动 · PortholeEditorHost · tablet | [DEBUG_APPROACH_DEMO] 的驱动：把窗外的调试恒星退到起点，再走一遍真实抵近动画。 |
| 2346 | fun | `PortholeEditorHost.runSkyBackdropDemo` | run · sky · backdrop · demo · 驱动 · 开局 · PortholeEditorHost · tablet | [DEBUG_SKY_BACKDROP_DEMO] 的驱动：开局 [SKY_SWAP_DEMO_DELAY_SECON… |
| 2379 | fun | `PortholeEditorHost.runVoidSkyDemo` | run · void · sky · demo · 驱动 · 强制切到虚空档 · PortholeEditorHost · tablet | [DEBUG_VOID_SKY_DEMO] 的驱动：把最近的那个星系团当作"所在团"，强制切到虚空档。 |
| 2417 | fun | `PortholeEditorHost.runProceduralSkyDemo` | run · procedural · sky · demo · 不是银河系 · 驱动 · 挑一个 · 星系 · 强制切到程序化档 · PortholeEditorHost | [DEBUG_PROCEDURAL_SKY_DEMO] 的驱动：挑一个**不是银河系**的星系，强制切到程序化档。 |
| 2443 | fun | `PortholeEditorHost.dispose` | dispose · 资源 · PortholeEditorHost · tablet | 拆舞台时释放本宿主持有的 GPU 资源。 |
| 2541 | fun | `PortholeEditorHost.sync` | sync · 尝试建成编辑器 · PortholeEditorHost · tablet | 尝试建成编辑器；输入不全时直接返回（幂等）。 |
| 3148 | fun | `PortholeEditorHost.ensureHudEntities` | ensure · hud · entities · 建面板实体 · PortholeEditorHost · tablet | 建面板实体（场景就绪后由 [sync] 调用；幂等）。 |
| 3208 | fun | `PortholeEditorHost.ensureNavSphereRig` | ensure · nav · sphere · rig · 建导航球实体 · PortholeEditorHost · tablet | 建导航球实体（场景就绪后由 [sync] 调用；幂等）。 |
| 3248 | fun | `PortholeEditorHost.ensureSystemLight` | ensure · system · light · 平行光 · PortholeEditorHost · tablet | 建舱内那盏**平行光**（幂等）。 |
| 3268 | fun | `PortholeEditorHost.updateSystemLight` | update · system · light · 落成一盏平行光 · PortholeEditorHost · tablet | 把"窗外那颗主星"落成一盏平行光（每帧调用，内部按阈值跳过重复写入）。 |
| 3306 | fun | `PortholeEditorHost.systemLightStatusLine` | system · light · status · line · 一行读数 · 方向 · 强度 · 颜色 · PortholeEditorHost · tablet | `light status` 的一行读数（方向 / 强度 / 颜色 / 覆盖来源）。 |
| 3314 | fun | `PortholeEditorHost.setSystemLightIntensityLine` | set · system · light · intensity · line · 回到自动 · PortholeEditorHost · tablet | `light intensity <0..8\|auto>`：临时覆盖平行光强度（`null` = 回到自动）。 |
| 3331 | fun | `PortholeEditorHost.setSystemLightDirectionLine` | set · system · light · direction · line · 方位 · 仰角 · 跟随恒星 · PortholeEditorHost · tablet | `light dir <方位°> <仰角°\|auto>`：把光的方向固定到某个天球方向（`null` = 跟随恒星）。 |
| 3358 | fun | `PortholeEditorHost.stageDirectionOfAzimuthElevation` | stage · direction · azimuth · elevation · Stage 天球方向 · 方位角 · 仰角 · 天球方向 · 方位 · 正前方 | 方位角 / 仰角 → **Stage 天球方向**（方位 0 = 正前方 −Z、+90 = 右手边 +X）。 |
| 3385 | fun | `PortholeEditorHost.defaultNavAnchorPosition` | default · nav · anchor · position · 默认 · 标定物 · 摆位 · 玩家正前方 · 眼高下方 · PortholeEditorHost | 标定物的**默认**摆位：玩家正前方 [NAV_ANCHOR_DEFAULT_FORWARD_M] 米、眼高下方 * … |
| 3400 | fun | `PortholeEditorHost.hudSlotEntityName` | hud · slot · entity · name · 日志 · 调试 · PortholeEditorHost · tablet | 某个槽位的实体名（日志 / 调试用）。 |
| 3418 | fun | `PortholeEditorHost.ensureHudPortalDecor` | ensure · hud · portal · decor · 建四条 · 门框 · 随面板一起建 · PortholeEditorHost · tablet | 建四条"门框"竖线与每组方形光效（幂等；随面板一起建）。 |
| 3450 | fun | `PortholeEditorHost.ensureHudIcon` | ensure · hud · icon · 取收起态图标实体 · PortholeEditorHost · tablet | 取收起态图标实体（必要时补建；幂等）。 |
| 3462 | fun | `PortholeEditorHost.currentViewerPose` | current · viewer · pose · 头姿没到 · 眼高 · 正前方 · PortholeEditorHost · tablet | 当前观察者位姿（头姿没到 / 平台给零值占位时退回"眼高 + Stage 正前方"）。 |
| 3494 | fun | `PortholeEditorHost.activityPoseSample` | activity · pose · sample · 判档 · 本帧 · 眼位 · 向采样 · 附带 · PortholeEditorHost · tablet | 本帧**判档**用的眼位 / 前向采样，附带「是否可信」。 |
| 3522 | fun | `PortholeEditorHost.hudExtrasOf` | hud · extras · 表面接触 · 干扰 · 本系信息 · 行星行 · 方位 · PortholeEditorHost · tablet | 面板独有的读数（表面接触 / 干扰 / 本系信息 / 行星行 / 方位）。 |
| 3550 | fun | `PortholeEditorHost.hudPlanetRowsCached` | hud · planet · rows · cached · 本系行星行 · 带缓存 · PortholeEditorHost · tablet | 本系行星行（带缓存）。 |
| 3574 | fun | `PortholeEditorHost.formatContactAltitude` | format · contact · altitude · PortholeEditorHost · tablet | 离面高度的读数文本。 |
| 3618 | fun | `PortholeEditorHost.updateNavSphere` | update · nav · sphere · 第三层虚拟数据 · 抓握 · 实体变换 · PortholeEditorHost · tablet | 每帧推进导航球（第三层虚拟数据）：抓握 → 标定物的位姿 → 实体变换。 |
| 3743 | fun | `PortholeEditorHost.navStatusLine` | nav · status · line · 导航球状态行 · 抓握日志 · 建层日志共 · PortholeEditorHost · tablet | 导航球状态行（`nav status` / 抓握日志 / 建层日志共用）。 |
| 3813 | fun | `PortholeEditorHost.navTargetStatusText` | nav · target · status · text · PortholeEditorHost · tablet | 目标标记的读数（`nav status` 第一行的末尾）。 |
| 3837 | fun | `PortholeEditorHost.skyRotationTurnDegrees` | sky · rotation · turn · degrees · 范围 · PortholeEditorHost · tablet | 四元数代表的旋转角（度）：`2·acos(\|w\|)`，范围 `[0, 180]`。 |
| 3849 | fun | `PortholeEditorHost.invariantResidual` | invariant · residual · 不变式 · 残差 · 逐分量 · PortholeEditorHost · tablet | 不变式 I1 的残差：`max \|R − Δ·A⁻¹\|`（逐分量）。 |
| 3869 | fun | `PortholeEditorHost.navPortalStatusLine` | nav · portal · status · line · 窗外侧镜像 · 读数 · 第二行 · PortholeEditorHost · tablet | 窗外侧镜像的 ECS 读数（`nav status` 的第二行）。 |
| 3907 | fun | `PortholeEditorHost.updateHud` | update · hud · 摆位 · 重画内容 · 指向 · 边缘箭头 · PortholeEditorHost · tablet | 每帧推进 HUD：摆位（每帧）+ 重画内容（4 Hz）+ 指向（每帧）+ 边缘箭头（每帧）。 |
| 3939 | fun | `PortholeEditorHost.applyHudPlacement` | apply · hud · placement · 见性写到实体 · PortholeEditorHost · tablet | 把当前姿态 / 可见性写到实体上。 |
| 4036 | fun | `PortholeEditorHost.logHudGlowSquaresIfStarted` | log · hud · glow · squares · started · 方形光效 · 变成 · 打一条日志 · PortholeEditorHost · tablet | 方形光效从"没有"变成"有"时打一条日志。 |
| 4062 | fun | `PortholeEditorHost.logHudPortalPhaseIfChanged` | log · hud · portal · phase · changed · 模拟器 · 唯一证据 · PortholeEditorHost · tablet | 开合阶段变化时打一条日志（模拟器上"动画播完了没有"的唯一证据）。 |
| 4082 | fun | `PortholeEditorHost.applyHudCropWindow` | apply · hud · crop · window · 露出比例 · 写成两张网格 · 窗口 · 同值不重建 · PortholeEditorHost · tablet | 把"露出比例"写成两张网格的 UV 窗口（左 / 右各一次，同值不重建）。 |
| 4102 | fun | `PortholeEditorHost.applyHudPortalDecor` | apply · hud · portal · decor · PortholeEditorHost · tablet | 摆四条门框竖线与伸出时的方形光效。 |
| 4156 | fun | `PortholeEditorHost.redrawHudIfDue` | redraw · hud · due · PortholeEditorHost · tablet | 按节流间隔重画四块面板内容（内容没变的那块不上传）。 |
| 4189 | fun | `PortholeEditorHost.advanceHudPointer` | advance · hud · pointer · 注视与手柄射线走同一条路 · 推进 · 指向链路 · PortholeEditorHost · tablet | 推进"指向链路"：**注视与手柄射线走同一条路**，谁有数据用谁。 |
| 4324 | fun | `PortholeEditorHost.advanceCollapsedHudPointer` | advance · collapsed · hud · pointer · 认中央图标 · 看不见面板 · PortholeEditorHost · tablet | 收起态的指向：只认中央图标，看不见面板。 |
| 4378 | fun | `PortholeEditorHost.collapsedDeckHit` | collapsed · deck · hit · 本该在 · 收起态 · 央图标 · 某块面板 · 块空处 · PortholeEditorHost · tablet | 收起态"这条指向打到了什么"：中央图标，或某块面板**本该在**的那块空处。 |
| 4404 | fun | `PortholeEditorHost.collapsedHitOf` | collapsed · hit · 先判中央图标 · 容差 · PortholeEditorHost · tablet | 一条指向在收起态下的命中：先判中央图标（3° 容差），再判四块面板的空位。 |
| 4429 | fun | `PortholeEditorHost.controllerRayOf` | controller · ray · 调试开关控制 · PortholeEditorHost · tablet | 本帧的手柄射线（受 `hud pointer` 调试开关控制）。 |
| 4454 | fun | `PortholeEditorHost.applyHudCursor` | apply · hud · cursor · PortholeEditorHost · tablet | 把指向光标摆到本帧的落点上（只有手柄射线才画）。 |
| 4484 | fun | `PortholeEditorHost.hudCursorAnchorM` | hud · cursor · anchor · PortholeEditorHost · tablet | 光标该贴在哪个世界点上。 |
| 4519 | fun | `PortholeEditorHost.ensureHudCursor` | ensure · hud · cursor · 取指向光标实体 · PortholeEditorHost · tablet | 取指向光标实体（必要时补建；幂等）。 |
| 4534 | fun | `PortholeEditorHost.lockHudPlanet` | lock · hud · planet · 同一条 · 指向锁定一颗行星 · 平板导航页走 · 入口 · PortholeEditorHost · tablet | 指向锁定一颗行星（与平板导航页走**同一条**入口，所以相位守卫只有一份）。 |
| 4540 | fun | `PortholeEditorHost.resetHudGaze` | reset · hud · gaze · 隐藏 · 收起 · PortholeEditorHost · tablet | 清空指向链路的状态（隐藏 / 收起 / 换场景时调；不调的话旧计时会跨状态生效）。 |
| 4560 | fun | `PortholeEditorHost.publishNavigationState` | publish · navigation · state · 本系星体表 · 锁定目标 · 发布成 · 状态 · 导航页订阅 · PortholeEditorHost · tablet | 把"本系星体表 / 锁定目标 / 所在系统"发布成 Compose 状态（导航页订阅）。 |
| 4577 | fun | `PortholeEditorHost.setHudPanelVisible` | set · hud · panel · visible · 整块显示 · 隐藏面板 · PortholeEditorHost · tablet | 整块显示 / 隐藏面板（`hud show\|hide`）。 |
| 4610 | fun | `PortholeEditorHost.setHudExpanded` | set · hud · expanded · 展开 · 收起 · 图标 · PortholeEditorHost · tablet | 展开 / 收起（收起后只剩四条门框竖线 + 中央 3° 图标）。 |
| 4631 | fun | `PortholeEditorHost.markDeckSeen` | mark · deck · seen · 展开 · PortholeEditorHost · tablet | 把四个槽位都标成"刚被看过"（展开 / 首次创建时调一次，避免自动收起立刻触发）。 |
| 4637 | fun | `PortholeEditorHost.toggleHudPanel` | toggle · hud · panel · 三态轮换 · 展开 · 整块隐藏 · PortholeEditorHost · tablet | 三态轮换：展开 → 收起为图标 → 整块隐藏 → 展开。 |
| 4649 | fun | `PortholeEditorHost.setHudAzimuth` | set · hud · azimuth · 直接设整组旋转角 · PortholeEditorHost · tablet | 直接设整组旋转角（`hud azimuth <度>`；握球拖动写的是同一个状态）。 |
| 4665 | fun | `PortholeEditorHost.releaseHudGrab` | release · hud · grab · PortholeEditorHost · tablet | 松开正在拖动的中央球（`hud release`）。 |
| 4683 | fun | `PortholeEditorHost.setNavSphereRadius` | set · nav · sphere · radius · 设球半径 · PortholeEditorHost · tablet | 设球半径（`nav radius <米>`）。 |
| 4700 | fun | `PortholeEditorHost.setNavTargetVisibleRange` | set · nav · target · visible · range · 设目标可见范围 · 半角 · PortholeEditorHost · tablet | 设目标可见范围（`nav target visible <度>`，半角）。 |
| 4717 | fun | `PortholeEditorHost.setNavTargetPreview` | set · nav · target · preview · 关可见范围预览圆 · PortholeEditorHost · tablet | 开 / 关可见范围预览圆（`nav target preview on\|off`）。 |
| 4735 | fun | `PortholeEditorHost.setNavPortalMirror` | set · nav · portal · mirror · 窗外侧镜像 · 关导航球 · PortholeEditorHost · tablet | 开 / 关导航球的**窗外侧镜像**（`nav portal on\|off`）。 |
| 4761 | fun | `PortholeEditorHost.setNavAnchorVisible` | set · nav · anchor · visible · 显示 · 隐藏飞船标定物 · PortholeEditorHost · tablet | 显示 / 隐藏飞船标定物（`nav anchor show\|hide`）。 |
| 4780 | fun | `PortholeEditorHost.placeNavAnchorInFront` | place · nav · anchor · front · 向米 · PortholeEditorHost · tablet | 把标定物摆到玩家正前方（`nav anchor place [前向米]`）。 |
| 4801 | fun | `PortholeEditorHost.setNavAnchorPosition` | set · nav · anchor · position · 直接设标定物 · 坐标 · PortholeEditorHost · tablet | 直接设标定物的 Stage 坐标（`nav anchor pos <x> <y> <z>`）。 |
| 4817 | fun | `PortholeEditorHost.setNavAnchorRotation` | set · nav · anchor · rotation · 设标定物 · 模型 · 姿态 · 方位 · 俯仰 · 滚转 | 设标定物（= 模型 = 飞船在房间里）的姿态（`nav anchor rot <方位°> <俯仰°> <滚转°>`）。 |
| 4844 | fun | `PortholeEditorHost.aimNavReticleAtWindow` | aim · nav · reticle · window · 面积最大 · PortholeEditorHost · tablet | 把准星对准**面积最大**舷窗的窗心（`nav aim window`）。 |
| 4863 | fun | `PortholeEditorHost.faceNavAnchorAtLargestWindow` | face · nav · anchor · largest · window · PortholeEditorHost · tablet | 锚点机头对齐面积最大舷窗的窗外法线（`nav face window`）。 |
| 4899 | fun | `PortholeEditorHost.largestPortholeViewport` | largest · porthole · viewport · 半宽 · 半高 · 无窗 · PortholeEditorHost · tablet | 当前面积最大的舷窗（半宽 × 半高）；无窗时 `null`。 |
| 4925 | fun | `PortholeEditorHost.aimNavReticleAt` | aim · nav · reticle · 解出 · 眼睛看到准星落 · 方向 · PortholeEditorHost · tablet | 解出"眼睛看到准星落在 [targetM] 方向上"的船体姿态并写回飞行会话（`nav aim`）。 |
| 4980 | fun | `PortholeEditorHost.portholeSideLine` | porthole · side · line · 读数 · PortholeEditorHost · tablet | `porthole side` 的读数：每扇窗从哪一侧看、现在显示哪块面。 |
| 5042 | fun | `PortholeEditorHost.forcePortholeSideLine` | force · porthole · side · line · 执行 · 切强制侧 · PortholeEditorHost · tablet | `porthole force` 的执行：切强制侧，并把执行后的真实状态回读一遍。 |
| 5075 | fun | `PortholeEditorHost.renderTierStatusLine` | render · tier · status · line · 执行 · 打一行活跃度读数 · PortholeEditorHost · tablet | `render tier` 的执行：打一行活跃度读数。 |
| 5090 | fun | `PortholeEditorHost.forceWindowActivityTierLine` | force · window · activity · tier · line · 执行 · PortholeEditorHost · tablet | `render tier force <a\|b\|c\|auto>` 的执行：写强制档并回读下一帧的判定依据。 |
| 5111 | fun | `PortholeEditorHost.eyeTrustProbeLine` | eye · trust · probe · line · 注入一次 · 眼位不可信 · PortholeEditorHost · tablet | 注入一次"眼位不可信"（`render trust drop`），或清掉尚未消费的注入标记。 |
| 5131 | fun | `PortholeEditorHost.applyGazePartitionIfNeeded` | apply · gaze · partition · needed · 只在值真的变了时 · 分级渲染设置 · 注视分区开关 · 半角 · 灌进场景 · 写一次 | 把分级渲染设置（注视分区开关 + 半角）灌进场景，**只在值真的变了时**写一次。 |
| 5150 | fun | `PortholeEditorHost.renderGazeStatusLine` | render · gaze · status · line · 执行 · PortholeEditorHost · tablet | `render gaze` 的执行：打一行注视分区读数。 |
| 5174 | fun | `PortholeEditorHost.worldContentTierText` | world · content · tier · text · 世界级内容档读数 · 尾巴 · 整层降配 · PortholeEditorHost · tablet | 世界级内容档读数（`render gaze` 的尾巴，用来验证"整层降配"有没有真的生效）。 |
| 5187 | fun | `PortholeEditorHost.starDustBakeCountsText` | star · dust · bake · counts · text · 逐窗重烘次数 · 尾巴 · PortholeEditorHost · tablet | 逐窗重烘次数（`render gaze` 的尾巴，用来验证 B 档真的降了频）。 |
| 5202 | fun | `PortholeEditorHost.setGazePartitionLine` | set · gaze · partition · line · 执行 · 拨注视分区开关 · PortholeEditorHost · tablet | `render gaze on\|off` 的执行：拨注视分区开关。 |
| 5217 | fun | `PortholeEditorHost.setGazeHalfAngleLine` | set · gaze · half · angle · line · 半角 · 执行 · 改注视区半角 · PortholeEditorHost · tablet | `render gaze <半角>` 的执行：改注视区半角（度）。 |
| 5237 | fun | `PortholeEditorHost.grabNavAnchor` | grab · nav · anchor · 调试用 · 强制抓住标定物 · 调试 · PortholeEditorHost · tablet | 强制抓住标定物（`nav anchor grab`，**调试用**）。 |
| 5276 | fun | `PortholeEditorHost.releaseNavAnchor` | release · nav · anchor · 松开标定物 · 清调试握持覆盖 · PortholeEditorHost · tablet | 松开标定物（`nav anchor release`）：清调试握持覆盖 + 结束拖动会话。 |
| 5292 | fun | `PortholeEditorHost.setHudElevation` | set · hud · elevation · 调试用 · 调试 · PortholeEditorHost · tablet | 临时改整组仰角偏移（`hud elevation <度>`，**调试用**）。 |
| 5308 | fun | `PortholeEditorHost.setHudPointerSource` | set · hud · pointer · source · 调试用 · 调试 · PortholeEditorHost · tablet | 选"谁在指"（`hud pointer auto\|gaze\|controller`，**调试用**）。 |
| 5326 | fun | `PortholeEditorHost.setHudRay` | set · hud · ray · 调试用 · 注入 · 调试 · PortholeEditorHost · tablet | 注入 / 关闭一条假的手柄射线（`hud ray`，**调试用**）。 |
| 5348 | fun | `PortholeEditorHost.hudStatusLine` | hud · status · line · 一行 · 状态 · PortholeEditorHost · tablet | 一行 HUD 状态（`hud status`）。 |
| 5438 | fun | `PortholeEditorHost.describeHudPortal` | describe · hud · portal · 开合表现 · 一行判读文本 · 开合 · 收起 · 竖线亮 · PortholeEditorHost · tablet | 开合表现 → 一行判读文本（`开合=0.42 收起中 竖线亮`）。 |
| 5460 | fun | `PortholeEditorHost.describeViewerDirection` | describe · viewer · direction · 仰角 · 正前方 · PortholeEditorHost · tablet | 当前头朝向的方位 / 仰角（度，与本项目的面板方位约定一致：0 = Stage 正前方，正 = 右）。 |
| 5479 | fun | `PortholeEditorHost.describeHudHit` | describe · hud · hit · 指向命 · 一行短描述 · 日志 · PortholeEditorHost · tablet | 指向命中 → 一行短描述（日志用）。 |
| 5494 | fun | `PortholeEditorHost.hudDeckLineLabelAtOrNull` | hud · deck · line · label · null · 标签 · 判读 · PortholeEditorHost · tablet | 命中点落在哪一行（标签），判读用。 |
| 5512 | fun | `PortholeEditorHost.advanceFlight` | advance · flight · 推进一帧飞行 · 帧循环调 · PortholeEditorHost · tablet | 推进一帧飞行（由 `UniverseStage` 的帧循环调用）。 |
| 5766 | fun | `PortholeEditorHost.buildLocationChain` | build · location · chain · 星系团 · 星系 · 行星系 · 星体 · PortholeEditorHost · tablet | 把"所在层级"拼成驾驶台顶部那四级链条（星系团 / 星系 / 行星系 / 星体）。 |
| 5816 | fun | `PortholeEditorHost.preloadArrivalBodies` | preload · arrival · bodies · 后台 · 抵达 · 预加载落点天体 · 主线程 · PortholeEditorHost · tablet | 抵达前**后台**预加载落点天体，主线程只 bind（2026-11-03）。 |
| 5847 | fun | `PortholeEditorHost.bindPreloadedArrival` | bind · preloaded · arrival · 落点天体绑到窗 · 真天体隐藏 · 逼近归零 · 锁定候选 · PortholeEditorHost · tablet | 把后台 Ready 的落点天体绑到窗外：真天体隐藏 + 逼近归零 + 锁定候选。 |
| 5868 | fun | `PortholeEditorHost.updateWarpExitBeacon` | update · warp · exit · beacon · PortholeEditorHost · tablet | 10 s 窗口内推进跃迁信标；窗口未开则清信标。 |
| 5900 | fun | `PortholeEditorHost.advanceSystemCruise` | advance · system · cruise · 每帧 · PortholeEditorHost · tablet | 超巡下推进系内语义船位，并**每帧**用径向压缩更新窗外天体。 |
| 5978 | fun | `applyProximity` | apply · proximity · 处理一个天体 · 判刷回 · 退出超巡 · tablet | 处理一个天体：先把跨过退出壳的那一帧收回到壳上，再判刷回 / 退出超巡。 |
| 6275 | fun | `PortholeEditorHost.refreshOrbitRings` | refresh · orbit · rings · 唯一入口 · PortholeEditorHost · tablet | 按当前船位重建行星轨道线（**唯一入口**）。 |
| 6329 | fun | `PortholeEditorHost.advanceSurfaceShellBand` | advance · surface · shell · band · T2 曲壳带 · 推进 · 曲壳带 · PortholeEditorHost · tablet | 推进 **T2 曲壳带**：把窗外最大那颗天体投影成一张逐纹素光栅化的窗面图像。 |
| 6404 | fun | `PortholeEditorHost.buildSurfaceViewPainter` | build · surface · view · painter · PortholeEditorHost · tablet | 为 T2 曲壳带选一个地表着色器。 |
| 6456 | fun | `PortholeEditorHost.widestSurfaceBandGeometryOf` | widest · surface · band · geometry · 物理半角最大 · 挑出本帧 · 天体 · PortholeEditorHost · tablet | 挑出本帧**物理半角最大**的天体，并给出 T2 判据与着色器需要的几何。 |
| 6477 | fun | `PortholeEditorHost.surfaceBandGeometryOf` | surface · band · geometry · 物理 · 几何 · 半径 · 距离 · 球心方向 · PortholeEditorHost · tablet | 一颗天体在这一帧的**物理**几何（半径 / 距离 / 球心方向）。 |
| 6505 | fun | `PortholeEditorHost.handleWarpExit` | handle · warp · exit · PortholeEditorHost · tablet |  |
| 6555 | fun | `PortholeEditorHost.applySkyProfileOf` | apply · sky · profile · 所在层级 · 切换窗外剖面 · 照片档 · 程序化档 · 虚空档 · PortholeEditorHost · tablet | 按**所在层级**切换窗外剖面（照片档 ⇄ 程序化档 ⇄ 虚空档）。 |
| 6600 | fun | `PortholeEditorHost.applySkyProfileNow` | apply · sky · profile · now · 视觉状态 · 一档剖面 · 一次性写到窗 · PortholeEditorHost · tablet | 把一档剖面的**视觉状态**一次性写到窗外（必须同帧做完，不能分帧）。 |
| 6665 | fun | `PortholeEditorHost.bindProceduralSkyTexture` | bind · procedural · sky · texture · 没烘好 · PortholeEditorHost · tablet | 把某个星系的程序化天图绑到窗外；还没烘好 / 注册失败时返回 `false`。 |
| 6717 | fun | `PortholeEditorHost.closeProceduralSkyTexture` | close · procedural · sky · texture · PortholeEditorHost · tablet | 关掉本类持有的程序化天图（幂等）。 |
| 6739 | fun | `PortholeEditorHost.dumpGalaxySkyBitmap` | dump · galaxy · sky · bitmap · PortholeEditorHost · tablet | 把烘焙好的天图导出成 PNG（只在 [DEBUG_PROCEDURAL_SKY_DEMO] 打开时调用）。 |
| 6758 | fun | `PortholeEditorHost.advanceWarpSkyHandoff` | advance · warp · sky · handoff · 跃迁天空交接 · 预烘 · 途中远方星系 · PortholeEditorHost · tablet | 跃迁天空交接：预烘、窗口期提交程序化天、途中远方星系 impostor。 |
| 6796 | fun | `PortholeEditorHost.approachVoidGalaxyOf` | approach · void · galaxy · 描述摊成一颗 · PortholeEditorHost · tablet | 把途中 impostor 描述摊成一颗 [VoidGalaxy]（复用虚空档网格，不是第二张天球）。 |
| 6813 | fun | `PortholeEditorHost.clearWarpApproachImpostorIfNeeded` | clear · warp · approach · impostor · needed · 不碰虚空档团成员 · PortholeEditorHost · tablet | 清掉跃迁途中挂上的远方星系 impostor（不碰虚空档团成员）。 |
| 6828 | fun | `PortholeEditorHost.commitDestinationProceduralSkyAtWindow` | commit · destination · procedural · sky · window · 退出窗口一开始 · 闪光换底 · PortholeEditorHost · tablet | 10 s 退出窗口一开始：提交目标星系程序化天（闪光换底）。 |
| 6863 | fun | `PortholeEditorHost.prefetchProceduralSky` | prefetch · procedural · sky · 排进后台队列 · PortholeEditorHost · tablet | 每帧把"该烘的天图"排进后台队列。 |
| 6879 | fun | `PortholeEditorHost.destinationGalaxyIdOf` | destination · galaxy · 预烘天图 · PortholeEditorHost · tablet | 跃迁目标所属的星系 id（用于预烘天图）。 |
| 6892 | fun | `PortholeEditorHost.applyPendingProceduralSky` | apply · pending · procedural · sky · 盖满那一帧 · 程序化天图烘好 · PortholeEditorHost · tablet | 程序化天图烘好后，在**盖满那一帧**把它换到窗外（每帧一次，空跑很便宜）。 |
| 6943 | fun | `PortholeEditorHost.voidGalaxiesOf` | void · galaxies · PortholeEditorHost · tablet | 当前所在星系团的成员星系（虚空档的天图内容）。 |
| 6965 | fun | `PortholeEditorHost.showVoidExitOf` | show · void · exit · 空中退出 · 展示一次 · PortholeEditorHost · tablet | 展示一次**空中退出**：飞船没到目标就跳出跃迁，停在虚空。 |
| 7020 | fun | `PortholeEditorHost.installOpeningSolarSystem` | install · opening · solar · system · 开局落点 · 太阳系 · 海王星轨道外侧 · 黄道面上方 · 档位亚光速 · 目标未锁定 | 开局落点**：太阳系 · 海王星轨道外侧（黄道面上方 70 AU），档位亚光速、目标未锁定。 |
| 7086 | fun | `PortholeEditorHost.showArrivalOf` | show · arrival · 落点 · 展示一次抵达 · 小节 · PortholeEditorHost · tablet | 展示一次抵达：按**落点**生成行星系并挂到窗外，同时刷新面板"已抵达"小节。 |
| 7166 | fun | `PortholeEditorHost.landingHeadlineOf` | landing · headline · PortholeEditorHost · tablet | 抵达面板的一行摘要。 |
| 7197 | fun | `PortholeEditorHost.logDock` | log · dock · 停靠证据 · 记一行 · PortholeEditorHost · tablet | 记一行**停靠证据**：到站后船是停住的、船头正对落点中心天体。 |
| 7238 | fun | `PortholeEditorHost.updateShake` | update · shake · 事件 · 推进抖动波形 · PortholeEditorHost · tablet | 判定本帧是否发生了需要抖动的**事件**，并推进抖动波形。 |
| 7267 | fun | `PortholeEditorHost.triggerShake` | trigger · shake · PortholeEditorHost · tablet | 触发一段抖动并打一行日志。 |
| 7286 | fun | `PortholeEditorHost.logHmdTracking` | log · hmd · tracking · 调试 · 秒打一行头姿 · 位置 · PortholeEditorHost · tablet | 调试：每 [HMD_TRACKING_LOG_INTERVAL_S] 秒打一行头姿（位置 + 前向）。 |
| 7317 | fun | `PortholeEditorHost.logFlightInput` | log · flight · input · 调试 · 打一行操作面输入 · PortholeEditorHost · tablet | 调试：每 0.5 s 打一行操作面输入。 |
| 7356 | fun | `PortholeEditorHost.logTierTransition` | log · tier · transition · 迁移那一次 · 调试 · 档位 · 打一行 · PortholeEditorHost · tablet | 调试：档位**迁移那一次**打一行（不是每帧）。 |
| 7391 | fun | `PortholeEditorHost.logWarpState` | log · warp · state · 变化那一次 · 调试 · 打一行 · PortholeEditorHost · tablet | 调试：跃迁目标与相位**变化那一次**打一行，倒计时期间每秒打一行。 |
| 7502 | fun | `PortholeEditorHost.inputAxisMaxDelta` | input · axis · max · delta · 变化量最大 · 个轴 · PortholeEditorHost · tablet | 两组输入之间**变化量最大**的那个轴。 |
| 7515 | fun | `PortholeEditorHost.formatFixed` | format · fixed · 三位小数 · PortholeEditorHost · tablet | 三位小数（日志里对齐用）。 |
| 7525 | fun | `PortholeEditorHost.formatSpeedKmPerSecond` | format · speed · per · second · 速度格式化 · 日志 · PortholeEditorHost · tablet | 速度格式化（日志用）。 |
| 7554 | fun | `PortholeEditorHost.logStarDustState` | log · star · dust · state · 调试 · PortholeEditorHost · tablet | 调试：每 [STAR_DUST_LOG_INTERVAL_SECONDS] 秒打一组星尘状态行。 |
| 7638 | fun | `PortholeEditorHost.runTabletTour` | run · tablet · tour · 调试 · PortholeEditorHost | 调试：没有点击也把平板的三级界面走一遍。 |
| 7672 | fun | `PortholeEditorHost.runAutoDemo` | run · auto · demo · 调试自动演示 · 编辑状态 · 场景实体 · 条链路 · PortholeEditorHost · tablet | 调试自动演示：没有点击也要能验证"编辑状态 → 场景实体"这条链路。 |
| 7695 | fun | `PortholeEditorHost.applyAutopilot` | apply · autopilot · 调试自动飞行 · PortholeEditorHost · tablet | 调试自动飞行：没有点击也把六个自由度走一遍。 |
| 7726 | fun | `PortholeEditorHost.advanceSession` | advance · session · 真实时间 · 话按 · 进一帧 · PortholeEditorHost · tablet | 让会话按**真实时间**前进一帧；档位钻取打开时改成多个固定子步。 |
| 7748 | fun | `PortholeEditorHost.applyTierDrill` | apply · tier · drill · 调试 · PortholeEditorHost · tablet | 调试：按时间表摆推力杆（M2 档位钻取的唯一驱动）。 |
| 7772 | val | `drillEnabled` | drill · enabled · 钻取 · 档位钻取 · 跃迁钻取二选一 · tablet | 是否启用"按时间表摆推力杆"的钻取（M2 档位钻取 / M3 跃迁钻取二选一）。 |
| 7781 | val | `AUTOPILOT_TIMELINE` | autopilot · timeline · 秒起按住 · tablet | 自动演示的时间表：每一项表示"从第 [fromSeconds] 秒起按住 [operation]"。 |
| 7798 | class | `AutopilotSegment` | autopilot · segment · tablet | 自动演示里的一段。 |
| 7815 | val | `TIER_DRILL_TIMELINE` | tier · drill · timeline · tablet | 档位钻取的时间表：`fromSeconds` 起把推力杆摆到 `leverPosition`。 |
| 7835 | val | `WARP_DRILL_TIMELINE` | warp · drill · timeline · 验收 · tablet | 跃迁钻取的时间表（M3 验收）。 |
| 7848 | class | `TierDrillSegment` | tier · drill · segment · tablet | 档位钻取的一段。 |
| 7849 | val | `fromSeconds` | from · seconds · tablet |  |
| 7850 | val | `leverPosition` | lever · position · tablet |  |
| 7851 | val | `intentZh` | intent · tablet |  |
| 7860 | val | `TIER_DRILL_STEPS` | tier · drill · steps · tablet | 档位钻取每帧切多少个子步（每个子步 [TIER_DRILL_STEP_SECONDS]）。 |
| 7863 | val | `TIER_DRILL_STEP_SECONDS` | tier · drill · step · seconds · tablet | 档位钻取的子步长度（秒）。 |
| 7871 | val | `TIER_DRILL_TIME_SCALE` | tier · drill · time · scale · tablet | 档位钻取的时间放大倍数。 |
| 7874 | val | `HUD_REFRESH_INTERVAL_NANOS` | hud · refresh · interval · nanos · 刷新间隔 · 纳秒 · tablet | HUD 刷新间隔（纳秒）：10 Hz。 |
| 7883 | val | `HUD_PANEL_REDRAW_INTERVAL_NANOS` | hud · panel · redraw · interval · nanos · 纳秒 · tablet | HUD 面板内容的重画间隔（纳秒）：4 Hz。 |
| 7891 | val | `HUD_AUTOCOLLAPSE_SECONDS` | hud · autocollapse · seconds · tablet | 视线离开四块面板多久自动收起（秒）。 |
| 7894 | val | `HUD_AZIMUTH_DEAD_ZONE_DEGREES` | hud · azimuth · dead · zone · degrees · 避免姿态微颤 · tablet | 拖动整组方位的死区（度）：小于它的变化不写状态，避免姿态微颤。 |
| 7903 | val | `HUD_HUB_DRAG_ELEVATION_LIMIT_DEGREES` | hud · hub · drag · elevation · limit · degrees · tablet | 抓取期间球能跟到多高的仰角上限（度，正负对称）。 |
| 7906 | val | `NANOS_TO_SECONDS` | nanos · seconds · 纳秒 · tablet | 纳秒 → 秒。 |
| 7909 | val | `HUD_PANEL_ENTITY_PREFIX` | hud · panel · entity · prefix · 面接槽位名 · 日志里唯一标识 · tablet | 四块面板实体的名字前缀，后面接槽位名（日志里唯一标识）。 |
| 7912 | val | `HUD_HUB_ENTITY_NAME` | hud · hub · entity · name · 实体名 · tablet | 中央那颗球（整组旋转把手）的实体名。 |
| 7915 | val | `HUD_ICON_ENTITY_NAME` | hud · icon · entity · name · tablet | 收起态图标的实体名。 |
| 7918 | val | `HUD_CURSOR_ENTITY_NAME` | hud · cursor · entity · name · tablet | 手柄指向光标的实体名。 |
| 7921 | val | `HUD_EDGE_LINE_ENTITY_PREFIX` | hud · edge · line · entity · prefix · 面板外侧 · 门框 · 面接槽位名 · tablet | 面板外侧"门框"竖线实体名的前缀，后面接槽位名。 |
| 7930 | val | `NAV_ANCHOR_DEFAULT_FORWARD_M` | nav · anchor · default · forward · tablet | 标定物的默认前向距离（米）。 |
| 7938 | val | `NAV_ANCHOR_DEFAULT_BELOW_EYE_M` | nav · anchor · default · below · eye · tablet | 标定物默认摆在眼高下方多少米。 |
| 7946 | val | `AIM_MIN_DISTANCE_M` | aim · min · distance · 目标点太近 · 方向没有意义 · 距离下限 · tablet | `nav aim` 认为"目标点太近、方向没有意义"的距离下限（米）。 |
| 7949 | val | `HUD_PORTAL_GLOW_ENTITY_PREFIX` | hud · portal · glow · entity · prefix · tablet | 方形光效实体名的前缀，后面接槽位名与序号。 |
| 7957 | val | `EYE_SAMPLE_INTERVAL_NANOS` | eye · sample · interval · nanos · 眼睛位置采样间隔 · 纳秒 · 历史 · 常量仅留兼容 · tablet | 眼睛位置采样间隔（纳秒）：历史 10 Hz；2026-11-03 起跟死每帧读，常量仅留兼容。 |
| 7960 | val | `EYE_LOG_VERBOSE_LIMIT` | eye · log · verbose · limit · 次一条 · tablet | 眼位日志前几次逐条打（之后每 [EYE_LOG_EVERY] 次一条，避免走动时刷屏）。 |
| 7963 | val | `EYE_LOG_EVERY` | eye · log · every · tablet | 眼位日志的抽样间隔。 |
| 7966 | fun | `round1` | round1 · 日志保留一位小数 · tablet | 日志保留一位小数（秒）。 |
| 7969 | fun | `round2` | round2 · 日志保留两位小数 · 活动度 · 亮度 · tablet | 日志保留两位小数（活动度 / 亮度）。 |
| 7972 | fun | `round3` | round3 · 日志保留三位小数 · tablet | 日志保留三位小数（米，拖尾长度常常只有几厘米）。 |
| 7980 | val | `STAR_DUST_LOG_INTERVAL_SECONDS` | star · dust · log · interval · seconds · 星尘状态日志间隔 · tablet | 星尘状态日志间隔（秒）。 |
| 7988 | val | `RESIDUAL_AXIS_OMEGA_EPSILON` | residual · axis · omega · epsilon · 残转轴取证 · 不打印点积 · tablet | 残转轴取证：船体角速度低于此值（rad/s）视为静止，不打印点积。 |
| 7995 | val | `RESIDUAL_AXIS_LENGTH_SQ_EPSILON` | residual · axis · length · epsilon · 残转轴 · 点积判据不适 · tablet | 残转轴 / 期望轴模长平方低于此值视为零向量（点积判据不适用）。 |
| 8003 | val | `METERS_PER_AU` | meters · per · 天文单位 · 多少米 · tablet | 1 天文单位 = 多少米。 |
| 8013 | val | `TABLET_PARKED_POSITION_M` | tablet · parked · position · 平板 · 收到视野 · 坐标 | 平板被"收到视野外"时背板所在的 Stage 坐标（米）。 |
| 8021 | val | `INPUT_LOG_INTERVAL_SECONDS` | input · log · interval · seconds · tablet | 操作面输入日志的间隔（秒）。 |
| 8029 | val | `HMD_TRACKING_LOG_INTERVAL_S` | hmd · tracking · log · interval · tablet | 头姿调试日志的间隔（秒）。 |
| 8037 | val | `WARP_COUNTDOWN_LOG_INTERVAL_SECONDS` | warp · countdown · log · interval · seconds · tablet | 跃迁倒计时日志的间隔（秒）。 |
| 8044 | val | `INPUT_LOG_CHANGE_THRESHOLD` | input · log · change · threshold · tablet | 边沿触发的阈值：任一轴变化超过这个量就立刻记一行。 |
| 8058 | fun | `navPortalDecorator` | nav · portal · decorator · 窗外侧导航球 · 宇宙世界附加层 · tablet | 窗外侧导航球的"宇宙世界附加层"：建世界时挂一份镜像，拆世界时把引用丢掉。 |
| 8060 | fun | `TierDrillSegment.decorate` | decorate · TierDrillSegment · tablet |  |
| 8064 | fun | `TierDrillSegment.undecorate` | undecorate · TierDrillSegment · tablet |  |
| 8076 | class | `StarPortholeUniverse` | star · porthole · universe · 实现 · tablet | `RealPortholeUniverse` 的实现：把 `universe` 的星空能力接到渲染层。 |
| 8079 | fun | `StarPortholeUniverse.createWorldAt` | create · world · StarPortholeUniverse · tablet |  |
| 8091 | fun | `StarPortholeUniverse.updateWorldViewport` | update · world · viewport · 缩放 · 拖动 · StarPortholeUniverse · tablet | 窗被改形状 / 缩放 / 拖动：把新的窗面位姿交回 `PortholeSpace`。 |
| 8101 | fun | `StarPortholeUniverse.removeWorld` | remove · world · 换墙重建 · StarPortholeUniverse · tablet | 窗被删 / 换墙重建：把 `PortholeSpace` 对这扇窗的全部引用一起摘掉。 |
| 8113 | val | `APPROACH_DEMO_WAIT` | approach · demo · wait · 状态机阶段 · tablet | [DEBUG_APPROACH_DEMO] 的状态机阶段。 |
| 8116 | val | `APPROACH_DEMO_HOLD_FAR` | approach · demo · hold · far · 远点保持阶段 · tablet | 远点保持阶段。 |
| 8119 | val | `APPROACH_DEMO_WATCH` | approach · demo · watch · 抵近进行 · 按间隔打读数 · tablet | 抵近进行中（按间隔打读数）。 |
| 8122 | val | `APPROACH_DEMO_DONE` | approach · demo · done · 演示结束 · tablet | 演示结束。 |
| 8125 | val | `APPROACH_DEMO_DELAY_SECONDS` | approach · demo · delay · seconds · 星空演示错开 · tablet | 开场多少秒后开始演示：与星空演示错开，避免两批日志混在一起。 |
| 8128 | val | `APPROACH_DEMO_FAR_HOLD_SECONDS` | approach · demo · far · hold · seconds · 远点保持多久 · 半角 · tablet | 远点保持多久（秒）：足以让日志里出现一次"距≈286 m、半角≈0.7°"。 |
| 8136 | val | `APPROACH_DEMO_LOG_INTERVAL_SECONDS` | approach · demo · log · interval · seconds · 读数间隔 · tablet | 读数间隔（秒）。 |
| 8138 | val | `TAG_EDITOR_HOST` | tag · editor · host · tablet |  |
| 8161 | class | `SurfaceBandGeometry` | surface · band · geometry · 当前帧 · 一颗天体 · 物理几何 · tablet | 一颗天体在**当前帧**的物理几何：T2 曲壳带判据与着色器构造共用这一份。 |
| 8162 | val | `body` | body · tablet |  |
| 8163 | val | `planet` | planet · tablet |  |
| 8164 | val | `radiusAu` | radius · tablet |  |
| 8165 | val | `distanceAu` | distance · tablet |  |
| 8166 | val | `centerDirection` | center · direction · tablet |  |
| 8189 | class | `ActivityPoseSample` | activity · pose · sample · tablet | 一帧判档用的头姿采样（`PortholeEditorHost.activityPoseSample`）。 |
| 8190 | val | `eyeM` | eye · tablet |  |
| 8191 | val | `forward` | forward · tablet |  |
| 8192 | val | `trusted` | trusted · tablet |  |

### `SettingsAppScreen.kt`

`app/src/main/java/com/spacetraveler/tablet/settings/SettingsAppScreen.kt`

> 系统设置页（齿轮图标）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 68 | fun | `SettingsAppScreen` | settings · app · screen · 系统设置页 · 齿轮图标 · tablet | 系统设置页（齿轮图标）。 |
| 212 | fun | `StepperRow` | stepper · row · 一行 · 标题 · 数值 · 步进行 · tablet | 一行"标题 + − 数值 +"的步进行（半径这类连续量用）。 |
| 246 | fun | `StepperButton` | stepper · button · 步进按钮 · 点方块 · tablet | 步进按钮：24×24 dp 的可点方块。 |
| 269 | fun | `TargetVisibleRangeRow` | target · visible · range · row · 目标可见范围 · 一行 · 标题 · 面一条滑条 · tablet | "目标可见范围"那一行：标题 + 当前值，下面一条滑条。 |
| 329 | fun | `ToggleRow` | toggle · row · 一行开关 · 显示 · tablet | 一行开关（显示 / 隐藏这类二元设置）。 |
| 362 | fun | `SettingsGroup` | settings · group · 分组卡片 · 标题 · 干行 · tablet | 分组卡片：标题 + 若干行，行之间用发丝线分隔。 |
| 389 | fun | `SkyQualityRow` | sky · quality · row · tablet | 一档画质的选择行。 |
| 429 | fun | `StatusLine` | status · line · 状态行 · tablet | 状态行：当前生效哪一档 / 正在切换 / 失败原因。 |

### `SettingSlider.kt`

`app/src/main/java/com/spacetraveler/tablet/settings/SettingSlider.kt`

> 面板上的**滑条**（连续量用，例如"目标可见范围"）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 45 | fun | `SettingSlider` | setting · slider · 滑条 · 面板 · 连续量 · 目标可见范围 · tablet | 面板上的**滑条**（连续量用，例如"目标可见范围"）。 |
| 108 | val | `TRACK_HEIGHT` | track · height · 轨道线宽 · 细线 · tablet | 轨道线宽（28 dp 触摸高度里的一条 3 dp 细线）。 |
| 116 | val | `TRACK_TOUCH_HEIGHT` | track · touch · height · 触摸区高度 · tablet | 触摸区高度。 |
| 119 | val | `THUMB_RADIUS` | thumb · radius · 拖柄半径 · 比轨道粗 · 一眼看出 · tablet | 拖柄半径（5 dp = 4 mm）：比轨道粗，一眼看出"这里可以拖"。 |
| 128 | fun | `fractionOf` | fraction · tablet | 当前值在区间里的比例（0..1），非法值给 0。 |
| 147 | fun | `valueAt` | value · 画布横坐标 · tablet | 画布横坐标 → 吸附后的值。 |

### `SettingsTablet.kt`

`app/src/main/java/com/spacetraveler/tablet/SettingsTablet.kt`

> 设置平板：一块贴在玩家右前方的实体板，上面挂平板的 Compose 界面。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 52 | val | `SETTINGS_TABLET_KEY` | settings · tablet · key · 面板 | 面板 key：`attachments.entity(key)` 用它认领实体。 |
| 64 | val | `SETTINGS_TABLET_WIDTH_DP` | settings · tablet · width · 面板逻辑尺寸 | 面板逻辑尺寸（dp）。 |
| 65 | val | `SETTINGS_TABLET_HEIGHT_DP` | settings · tablet · height |  |
| 77 | fun | `registerSettingsTablet` | register · settings · tablet | 在 `attachments` 作用域里登记设置平板。 |
| 130 | fun | `attachSettingsTablet` | attach · settings · tablet | 把面板实体绑到实体板上并加进场景。 |
| 212 | fun | `loadTabletShellAsync` | load · tablet · shell · async · 异步加载平板壳体 | 异步加载平板壳体 GLB。 |
| 234 | fun | `createBoxBackplate` | create · box · backplate · 盒体背板 · 降级路径 · tablet | 盒体背板（降级路径）。 |
| 254 | fun | `logPanelTransform` | log · panel · transform · 位置 · 缩放 · 朝向 · tablet | 打一条面板变换日志：位置 / 缩放 / 朝向。 |
| 268 | fun | `createBackplateMaterial` | create · backplate · material · 背板材质 · 深灰磨砂金属 · tablet | 背板材质：深灰磨砂金属。 |
| 283 | val | `TAG_SETTINGS_TABLET` | tag · settings · tablet |  |
| 294 | val | `TABLET_SHELL_ASSET` | tablet · shell · asset · 平板壳体模型 | 平板壳体模型在 APK assets 里的路径。 |
| 316 | val | `SHELL_GLB_RENDER_SCALE` | shell · glb · render · scale · 约 2 倍 · 尺寸 · 渲染 · tablet | GLB 壳体的补偿缩放：平台把它按 glTF 尺寸的 **约 2 倍**渲染，乘这个系数才回到真实米数。 |
| 335 | val | `BACKPLATE_SIZE_M` | backplate · size · 背板尺寸 · tablet | 背板尺寸（米，宽 × 高 × 厚）。 |
| 343 | val | `DP_TO_METERS` | meters · tablet | 平台的面板换算系数：1 dp = 0.8 mm。 |
| 346 | val | `SCREEN_WIDTH_M` | screen · width · 屏幕物理宽度 · tablet | 屏幕物理宽度（米）：760 dp × 0.8 mm/dp = 60.8 cm（见 [BACKPLATE_SIZE_M]… |
| 349 | val | `SCREEN_HEIGHT_M` | screen · height · 屏幕物理高度 · 实测 · tablet | 屏幕物理高度（米）：520 dp × 0.8 mm/dp = 41.6 cm（实测，见 [BACKPLATE_SIZE… |
| 352 | val | `BEZEL_WIDTH_M` | bezel · width · 窄边框 · 屏占比 · tablet | 屏幕四周的金属边框宽度（米）：8 mm，窄边框（屏占比 ≈ 96.9%）。 |
| 355 | val | `BACKPLATE_THICKNESS_M` | backplate · thickness · 背板厚度 · tablet | 背板厚度（米）：12 mm。 |
| 358 | val | `BACKPLATE_CORNER_RADIUS_M` | backplate · corner · radius · 背板圆角半径 · 小圆角 · tablet | 背板圆角半径（米）：8 mm，小圆角，看起来像设备边框。 |
| 366 | val | `PANEL_SURFACE_CLEARANCE_M` | panel · surface · clearance · tablet | 面板与背板表面之间的缝隙（米）。 |
| 379 | val | `PANEL_SURFACE_OFFSET_M` | panel · surface · offset · +Z · 局部 · tablet | 面板在背板局部坐标里的前向偏移（米）：局部 **+Z**（也就是玩家这一侧）。 |
| 397 | val | `TABLET_POSITION_M` | tablet · position · 坐标 · 正前方 | 平板刚创建时的位置（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）。 |
| 411 | val | `TABLET_FACING` | tablet · facing · 平板 · 玩家 · 方向 · 单位向量 · 坐标 · 取水平分量 | "平板 → 玩家"的方向（单位向量，Stage 坐标；只取水平分量，避免板子仰起来）。 |

### `TabletAttachmentProbe.kt`

`app/src/main/java/com/spacetraveler/tablet/TabletAttachmentProbe.kt`

> R2 探针：**能不能把 Compose 内容画进 Stage 的 3D 场景**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 56 | val | `TABLET_PROBE_KEY` | tablet · probe · key · 探针面板 | 探针面板的 id：`AttachmentPanelBuilder.AttachmentPanel` 用它认领实体。 |
| 59 | val | `TABLET_PROBE_WIDTH_DP` | tablet · probe · width | 探针面板的尺寸（dp）：720×480 ≈ 1.8×1.2 m。 |
| 60 | val | `TABLET_PROBE_HEIGHT_DP` | tablet · probe · height |  |
| 63 | val | `TABLET_PROBE_COLOR` | tablet · probe · color · 面板底色 · 青绿 | 面板底色：青绿。 |
| 65 | val | `TAG_TABLET_PROBE` | tag · tablet · probe |  |
| 75 | fun | `registerTabletAttachmentProbe` | register · tablet · attachment · probe · 探针面板 | 在 `SpatialView` 的 `attachments` 作用域里登记 R2 探针面板。 |
| 102 | fun | `attachTabletAttachmentProbe` | attach · tablet · attachment · probe · 模型实体加进场景 | 把面板实体挂到一个能渲染的模型实体下，再把模型实体加进场景。 |
| 128 | fun | `describeComponents` | describe · components · 日志判读 · tablet | 把实体的组件类名连成一串，用于日志判读。 |
| 137 | fun | `TabletProbeContent` | tablet · probe · content · 探针面板 · 一整块青绿底 · 一行黑字 | 探针面板的 Compose 内容：一整块青绿底 + 一行黑字。 |

### `TabletDensity.kt`

`app/src/main/java/com/spacetraveler/tablet/TabletDensity.kt`

> 空间面板内的密度覆盖：**1 dp = 1 面板像素 = 0.8 mm**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 47 | fun | `TabletPanelDensity` | tablet · panel · density · 1 dp = 1 面板像素 = 0.8 mm · 面板像素 | 空间面板内的密度覆盖：**1 dp = 1 面板像素 = 0.8 mm**。 |

### `TabletPlacement.kt`

`app/src/main/java/com/spacetraveler/tablet/TabletPlacement.kt`

> 平板背板该摆在哪、朝哪（纯数据，米 / 单位向量，Stage 坐标）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `TabletPose` | tablet · pose · 朝哪 · 纯数据 · 单位向量 · 坐标 | 平板背板该摆在哪、朝哪（纯数据，米 / 单位向量，Stage 坐标）。 |
| 13 | val | `positionM` | position · tablet |  |
| 14 | val | `facing` | facing · tablet |  |
| 46 | fun | `tabletPoseNearViewer` | tablet · pose · near · viewer · 玩家当前视角正前方 · 一个平板摆到 | 把一个平板摆到**玩家当前视角正前方**。 |
| 63 | val | `TABLET_TERMINAL_DISTANCE_M` | tablet · terminal · distance | 平板中心到玩家头部的水平距离（米）。 |
| 71 | val | `TABLET_TERMINAL_DROP_M` | tablet · terminal · drop | 平板中心相对头部的下沉量（米）。 |
| 74 | val | `FLAT_FORWARD_EPSILON` | flat · forward · epsilon · 判定 · 阈值 · 模长平方 · 无单位 · tablet | 判定"前向的水平分量已经退化"的阈值（模长平方，无单位）。 |
| 81 | val | `DEFAULT_EYE_HEIGHT_M` | default · eye · height · 兜底眼高 · 坐标 · tablet | 兜底眼高（米，Stage 坐标的 Y）。 |
| 91 | val | `MIN_TRACKABLE_HEAD_DISTANCE_M` | min · trackable · head · distance · 距离阈值 · tablet | 认为"平台没给有效头部位置"的距离阈值（米，到 Stage 原点的距离）。 |
| 99 | val | `MIN_VALID_EYE_HEIGHT_M` | min · valid · eye · height · 高度不合理 · 眼高下限 · tablet | 认为"高度不合理"的眼高下限（米）。 |
| 117 | fun | `usableHeadPose` | usable · head · pose · 能用来摆实体 · 眼位 · tablet | 把平台给的头姿修正成**能用来摆实体**的眼位。 |

### `TabletShell.kt`

`app/src/main/java/com/spacetraveler/tablet/TabletShell.kt`

> 平板的**界面装配层**：主屏 ⇄ 舷窗应用。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 46 | fun | `TabletShell` | tablet · shell · 界面装配层 · 平板 · 主屏 · 舷窗 | 平板的**界面装配层**：主屏 ⇄ 舷窗应用。 |
| 146 | val | `TAG_TABLET_UI` | tag · tablet |  |

### `TabletShellState.kt`

`app/src/main/java/com/spacetraveler/tablet/TabletShellState.kt`

> 平板当前的层级：主屏，或某个应用内。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 10 | interface | `TabletRoute` | tablet · route · 主屏 · 某个 | 平板当前的层级：主屏，或某个应用内。 |
| 13 | object | `TabletRoute.Home` | home · 主屏 · 图标网格 · TabletRoute · tablet | 主屏（应用图标网格）。 |
| 16 | object | `TabletRoute.PortholeApp` | porthole · app · TabletRoute · tablet | 已打开舷窗应用。 |
| 19 | object | `TabletRoute.SettingsApp` | settings · app · 系统设置 · 齿轮图标 · TabletRoute · tablet | 已打开**系统设置**（齿轮图标）。 |
| 22 | object | `TabletRoute.FlightApp` | flight · app · 驾驶台 · 飞船操控 · TabletRoute · tablet | 已打开**驾驶台**（飞船操控）。 |
| 25 | object | `TabletRoute.NavigationApp` | navigation · app · 导航 · 本系天体列表 · 点一行锁定 · TabletRoute · tablet | 已打开**导航**（本系天体列表，点一行锁定）。 |
| 44 | class | `TabletShellState` | tablet · shell · state · 导航状态 · 平板外壳 | 平板外壳的**导航状态**：谁是唯一写者？ |
| 63 | fun | `TabletShellState.openPorthole` | open · porthole · 打开舷窗 · 主屏图标进入 · TabletShellState · tablet | 打开舷窗应用（从主屏图标进入），并回到它的概览页。 |
| 70 | fun | `TabletShellState.openSettings` | open · settings · 打开系统设置 · 齿轮图标 · TabletShellState · tablet | 打开系统设置（齿轮图标）。 |
| 76 | fun | `TabletShellState.openFlight` | open · flight · 打开驾驶台 · TabletShellState · tablet | 打开驾驶台。 |
| 82 | fun | `TabletShellState.openNavigation` | open · navigation · 打开导航 · 本系天体列表 · TabletShellState · tablet | 打开导航（本系天体列表）。 |
| 88 | fun | `TabletShellState.goHome` | home · 回到主屏 · TabletShellState · tablet | 回到主屏（应用内任意位置直接退到主屏）。 |
| 98 | fun | `TabletShellState.showPortholePage` | show · porthole · page · 有效 · TabletShellState · tablet | 切到舷窗应用的某一页（只在应用内有效，防止主屏上误触发切页）。 |
| 116 | fun | `TabletShellState.back` | back · 返回上一级 · 子页 · 概览 · 主屏 · TabletShellState · tablet | 返回上一级：应用子页 → 概览 → 主屏。 |

### `TabletTerminalLink.kt`

`app/src/main/java/com/spacetraveler/tablet/TabletTerminalLink.kt`

> 「打开平板终端」的**跨容器请求通道**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | object | `TabletTerminalLink` | tablet · terminal · link · 跨容器请求通道 · 打开平板终端 | 「打开平板终端」的**跨容器请求通道**。 |
| 41 | fun | `TabletTerminalLink.register` | register · 注册处理器 · 侧调 · TabletTerminalLink · tablet | 注册处理器（Stage 侧调用）。 |
| 58 | fun | `TabletTerminalLink.unregister` | unregister · 注销处理器 · TabletTerminalLink · tablet | 注销处理器（Stage 拆除时调用）。 |
| 63 | fun | `TabletTerminalLink.requestShow` | request · show · 请求 · 显示 · 刷新平板终端 · TabletTerminalLink · tablet | 请求"显示 / 刷新平板终端"。 |
| 74 | val | `TAG_TABLET_LINK` | tag · tablet · link |  |

### `AppIconTile.kt`

`app/src/main/java/com/spacetraveler/tablet/ui/AppIconTile.kt`

> 应用图标的占位图案。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 50 | interface | `AppGlyph` | app · glyph · tablet | 应用图标的占位图案。 |
| 53 | object | `AppGlyph.Porthole` | porthole · 舷窗 · 金属圆环 · AppGlyph · tablet | 舷窗：金属圆环 + 框里的星点。 |
| 56 | object | `AppGlyph.Helm` | helm · 驾驶台 · 舵轮 · 辐条 · 轮毂 · AppGlyph · tablet | 驾驶台：舵轮（外环 + 辐条 + 轮毂）。 |
| 59 | object | `AppGlyph.Gear` | gear · 设置 · 齿轮 · AppGlyph · tablet | 设置：齿轮。 |
| 62 | object | `AppGlyph.Compass` | compass · 导航 · 罗盘 · 环刻度 · 指针 · AppGlyph · tablet | 导航：罗盘（外环刻度 + 指针）。 |
| 65 | object | `AppGlyph.AddSlot` | add · slot · 虚线方框 · 加号 · AppGlyph · tablet | 尚未实现的应用位：虚线方框 + 加号。 |
| 90 | fun | `AppIconTile` | app · icon · tile · 圆角图标 · 方名字 · tablet | 桌面上的一个应用图标（圆角图标 + 下方名字）。 |
| 179 | fun | `brushFor` | brush · for · 图标底色 · tablet | 图标底色。 |
| 223 | fun | `drawPortholeGlyph` | draw · porthole · glyph · 一圈金属环 · tablet | 舷窗图标的占位图案：一圈金属环，框里是星空。 |
| 280 | fun | `drawHelmGlyph` | draw · helm · glyph · 驾驶台图标 · 舵轮 · 根辐条 · 轮毂 · tablet | 驾驶台图标：舵轮（外环 + 8 根辐条 + 轮毂）。 |
| 311 | fun | `drawGearGlyph` | draw · gear · glyph · 设置图标 · 齿轮 · 个齿 · 两道同心环 · tablet | 设置图标：齿轮（8 个齿 + 两道同心环）。 |
| 346 | fun | `drawCompassGlyph` | draw · compass · glyph · 导航图标 · 罗盘 · 环刻度 · tablet | 导航图标：罗盘（外环刻度 + 一个指向右上的指针）。 |
| 393 | fun | `drawAddSlotGlyph` | draw · add · slot · glyph · 待添加 · 图标 · 虚线圆角方框 · 加号 · tablet | 「待添加」图标：虚线圆角方框 + 加号。 |

### `HomeStatusBar.kt`

`app/src/main/java/com/spacetraveler/tablet/ui/HomeStatusBar.kt`

> 主屏顶部状态条（参照 iPadOS）：左边是位置身份，右边是 **真实的 WiFi 信号与电量**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 45 | fun | `HomeStatusBar` | home · status · bar · 真实的 WiFi 信号与电量 · 主屏顶部状态条 · 参照 · 右边 · 真实 · tablet | 主屏顶部状态条（参照 iPadOS）：左边是位置身份，右边是 **真实的 WiFi 信号与电量**。 |
| 70 | val | `GLYPH_ROW_WIDTH` | glyph · row · width · 一组设备图标 · 电池 · 宽度 · tablet | 一组设备图标（WiFi + 电池）的宽度，见 [drawDeviceGlyphs]。 |
| 73 | val | `GLYPH_ROW_HEIGHT` | glyph · row · height · 相称 · 不额外撑高状态条 · tablet | 状态条图标的高度：与 [TabletMetrics.statusBarHeight] 相称，不额外撑高状态条。 |
| 85 | fun | `DeviceGlyphs` | device · glyphs · 弧线 · 按格数点亮 · 电池 · 按百分比填充 · tablet | 状态条右侧的两个图标：Wi-Fi 弧线（按格数点亮）+ 电池（按百分比填充）。 |
| 100 | fun | `drawWifiGlyph` | draw · wifi · glyph · 图标 · 点亮 · tablet | WiFi 图标：4 条向上张开的同心弧，点亮 `level` 条，其余画得很暗。 |
| 136 | fun | `drawBatteryGlyph` | draw · battery · glyph · 电池图标 · 填充 · 正极凸点 · tablet | 电池图标：外壳 + 内填充 + 正极凸点。 |
| 193 | fun | `drawChargingBolt` | draw · charging · bolt · tablet | 充电中叠在电池上的小闪电。 |

### `TabletApps.kt`

`app/src/main/java/com/spacetraveler/tablet/ui/TabletApps.kt`

> 平板上**已安装的应用**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `TabletAppId` | tablet · app · 已安装的应用 · 平板 | 平板上**已安装的应用**。 |
| 34 | val | `INSTALLED_TABLET_APPS` | installed · tablet · apps · 先开窗看 · 开船 · 设置 | 主屏上的应用顺序（按使用频率排：先开窗看，再开船，再定去哪，最后才是设置）。 |

### `TabletHomeScreen.kt`

`app/src/main/java/com/spacetraveler/tablet/ui/TabletHomeScreen.kt`

> 平板主屏（参照 iPadOS 桌面）：壁纸 + 顶部状态条 + 应用图标网格。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 51 | fun | `TabletHomeScreen` | tablet · home · screen · 平板主屏 · 参照 · 桌面 · 壁纸 · 顶部状态条 · 图标网格 | 平板主屏（参照 iPadOS 桌面）：壁纸 + 顶部状态条 + 应用图标网格。 |
| 104 | class | `HomeTile` | home · tile · tablet | 主屏上的一个图标位。 |
| 105 | val | `title` | title · tablet |  |
| 106 | val | `glyph` | glyph · tablet |  |
| 107 | val | `badge` | badge · tablet |  |
| 108 | val | `enabled` | enabled · tablet |  |
| 109 | val | `onClick` | click · tablet |  |
| 113 | fun | `glyphOf` | glyph · 占位图案 · tablet | 应用 → 占位图案。 |
| 132 | fun | `HomeGrid` | home · grid · 桌面网格 · 超出一行自动换行 · tablet | 桌面网格：按 [TabletMetrics.homeGridColumns] 列从左上角开始排，超出一行自动换行。 |
| 165 | fun | `TileRow` | tile · row · 一行图标 · 宽平分 · tablet | 一行图标：等宽平分，不足一行时右侧补空位（保持列对齐）。 |
| 203 | fun | `drawHomeWallpaper` | draw · home · wallpaper · 程序化画的深空照片 · 主屏壁纸 · 几个点 · tablet | 主屏壁纸：**程序化画的深空照片**（不是纯色 + 几个点，那样看起来像"没加载出来"）。 |
| 337 | fun | `drawBloom` | draw · bloom · 一团星云柔光 · 心色 · tablet | 一团星云柔光：中心色 → 全透明的径向渐变。 |
| 350 | class | `HomeStar` | home · star · tablet | 一颗主屏星点的归一化位置（0..1）与外观。 |
| 351 | val | `x` | tablet |  |
| 352 | val | `y` | tablet |  |
| 353 | val | `radiusDp` | radius · tablet |  |
| 354 | val | `alpha` | alpha · tablet |  |
| 363 | val | `HOME_STARFIELD` | home · starfield · 变脸 · tablet | 固定种子的星点表：同一版本每次进入主屏星图完全一致（换种子会让壁纸"变脸"）。 |

### `TabletSizeProbe.kt`

`app/src/main/java/com/spacetraveler/tablet/ui/TabletSizeProbe.kt`

> 平板界面的**尺寸实测**修饰符：把某个界面的实际像素尺寸与等效 dp 打进日志。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | fun | `logPanelSize` | log · panel · size · 尺寸实测 · 平板界面 · 修饰符 · 打进日志 · tablet | 平板界面的**尺寸实测**修饰符：把某个界面的实际像素尺寸与等效 dp 打进日志。 |
| 50 | fun | `formatDp` | format · 字符串 · 避免除零 · tablet | 把像素换算成一位小数的 dp 字符串；[density] 为 0 时直接给像素值，避免除零。 |
| 53 | val | `TAG_PANEL_SIZE` | tag · panel · size · tablet |  |

### `ControlGeometryTest.kt`（测试）

`app/src/test/java/com/spacetraveler/tablet/flight/ControlGeometryTest.kt`

> 控件几何（像素 → 归一化值）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `ControlGeometryTest` | control · geometry · test · 控件几何 · 像素 · 归一化值 · 单测 · tablet | 控件几何（像素 → 归一化值）的单测。 |

### `TabletPlacementTest.kt`（测试）

`app/src/test/java/com/spacetraveler/tablet/TabletPlacementTest.kt`

> 平板"摆到玩家附近"的几何测试（纯 Kotlin）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `TabletPlacementTest` | tablet · placement · test · 平板 · 摆到玩家附近 · 几何测试 | 平板"摆到玩家附近"的几何测试（纯 Kotlin）。 |

### `TabletShellStateTest.kt`（测试）

`app/src/test/java/com/spacetraveler/tablet/TabletShellStateTest.kt`

> 平板导航状态机的测试（不需要模拟器：状态类里没有 Compose 界面、也没有 `android.util.Log`）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `TabletShellStateTest` | tablet · shell · state · test · 状态类里没有 · 界面 | 平板导航状态机的测试（不需要模拟器：状态类里没有 Compose 界面、也没有 `android.util.Log`）。 |

## `testing`（1 文件 · 4 声明）

### `PngWriter.kt`（测试）

`app/src/test/java/com/spacetraveler/testing/PngWriter.kt`

> 写 8 位 RGB PNG（**不依赖 `java.awt`**：Android 单测的 bootclasspath …

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | fun | `writeRgbPng` | write · rgb · png · 不依赖 `java.awt · 不依赖 · 单测 · testing | 写 8 位 RGB PNG（**不依赖 `java.awt`**：Android 单测的 bootclasspath … |
| 65 | fun | `writeIntBytes` | write · int · bytes · 大端写一个 · 长度 · testing | 大端写一个 int（PNG 的长度与 CRC 字段都是大端）。 |
| 78 | fun | `writeChunk` | write · chunk · 写一个 · 长度 · 类型 · 载荷 · testing | 写一个 PNG 块：长度 + 类型 + 载荷 + CRC（CRC 覆盖类型与载荷）。 |
| 91 | fun | `writeIntBytes` | write · int · bytes · 大端写一个 · 版本 · testing | 大端写一个 int（`FileOutputStream` 版本）。 |

## `universe`（99 文件 · 1063 声明）

### `ArrivalBodyPreload.kt`

`app/src/main/java/com/spacetraveler/universe/ArrivalBodyPreload.kt`

> 跃迁抵达前的**落点天体后台预加载**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `ArrivalBodyPreload` | arrival · body · preload · 落点天体后台预加载 · 跃迁抵达 · universe | 跃迁抵达前的**落点天体后台预加载**。 |
| 31 | val | `executor` | executor · universe |  |
| 45 | fun | `ArrivalBodyPreload.request` | request · ArrivalBodyPreload · universe | 为某个落点发起预加载（幂等）。 |
| 81 | fun | `ArrivalBodyPreload.stateOf` | state · 无活跃请求 · ArrivalBodyPreload · universe | 当前活跃落点的状态；无活跃请求时为 [State.Idle]。 |
| 91 | fun | `ArrivalBodyPreload.isReadyForGate` | ready · for · gate · 探针 · ArrivalBodyPreload · universe | 探针：门 1 是否可开。 |
| 104 | fun | `ArrivalBodyPreload.peekReady` | peek · ready · 取走一份 · 载荷供主线程 · 返回 · ArrivalBodyPreload · universe | 取走一份 Ready 载荷供主线程 bind；非 Ready 返回 `null`。 |
| 107 | fun | `ArrivalBodyPreload.clearActive` | clear · active · 空中退出 · 式复 · ArrivalBodyPreload · universe | 空中退出 / 换目标时清活跃标记（缓存可留着给 LRU 式复用）。 |
| 112 | fun | `ArrivalBodyPreload.reset` | reset · 线程池进程级共享 · ArrivalBodyPreload · universe | 拆舞台时关掉未完成任务的可见性（线程池进程级共享，不 shutdown）。 |
| 118 | class | `ArrivalBodyPreload.State` | state · 预加载状态 · ArrivalBodyPreload · universe | 预加载状态。 |
| 120 | object | `State.Idle` | idle · 没有请求 · State · universe | 还没有请求。 |
| 123 | class | `State.Loading` | loading · State · universe | 后台正在生成。 |
| 134 | class | `State.Ready` | ready · 生成完成 · 主线程 · State · universe | 生成完成，可在主线程 bind。 |
| 148 | class | `State.Failed` | failed · 生成失败 · 仍算处理完 · State · universe | 生成失败（仍算处理完，门应放行）。 |

### `BodyImpostorMesh.kt`

`app/src/main/java/com/spacetraveler/universe/BodyImpostorMesh.kt`

> 把 [SkyBody] 列表画成**一个 mesh、一次 draw call** 的公告板四边形。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 65 | fun | `createBodyImpostorMeshModel` | create · body · impostor · mesh · model · 一个 mesh、一次 draw call · 列表画成 · 一次 · 公告板四边形 · universe | 把 [SkyBody] 列表画成**一个 mesh、一次 draw call** 的公告板四边形。 |
| 145 | fun | `appendPlainQuad` | append · plain · quad · 不带相位 · 追加 · 公告板四边形 · 顶点 · 三角形 · universe | 追加**不带相位**的公告板四边形（4 顶点 / 2 三角形）。 |
| 201 | fun | `appendPhaseDisc` | append · phase · disc · 带昼夜相位 · 追加 · 极坐标圆盘 · 心扇形 · 圆面环 · 光晕环 · universe | 追加**带昼夜相位**的极坐标圆盘（中心扇形 + 圆面环 + 光晕环）。 |
| 312 | fun | `colorAt` | color · 基色 · 亮度 · universe | 一个相位顶点的颜色：基色 × 亮度（alpha 恒为 1，与四边形版本同一约定）。 |
| 339 | fun | `createBodyImpostorMesh` | create · body · impostor · mesh · 建天体 · 资源 · universe | 建天体 impostor 的 mesh 资源。 |
| 351 | fun | `createBodyImpostorMesh` | create · body · impostor · mesh · 建天体 · 资源 · universe | 建天体 impostor 的 mesh 资源（已经建好模型时用这条）。 |
| 364 | fun | `bodyImpostorBoundingBox` | body · impostor · bounding · box · 必须比球半径大 · 天体 · 包围盒 · universe | 天体 mesh 的包围盒（**必须比球半径大**）。 |
| 381 | fun | `tangentBasis` | tangent · basis · universe | 由方向构造切平面的一对正交轴。 |
| 389 | fun | `crossProduct` | cross · product · 叉积 · 右手系 · universe | 叉积（右手系）。 |
| 397 | val | `VERTS_PER_QUAD` | verts · per · quad · 个顶点 · universe | 每个天体 4 个顶点（两个三角形拼一个四边形）。 |
| 405 | val | `PHASE_SECTOR_COUNT` | phase · sector · count · 绕一圈多少格 · universe | 相位圆盘的扇区数（绕一圈多少格）。 |
| 413 | val | `PHASE_DISC_RING_COUNT` | phase · disc · ring · count · 心到圆面边界 · universe | 圆面内部的圈数（从中心到圆面边界）。 |
| 421 | val | `PHASE_HALO_RING_COUNT` | phase · halo · ring · count · 光晕圈数 · universe | 光晕圈数。 |
| 429 | val | `PHASE_MIN_HALF_ANGLE_DEG` | phase · min · half · angle · deg · universe | 画昼夜相位的最小角径（度）。 |
| 432 | val | `TWO_PI` | two · 弧度 · universe | 2π（弧度）。 |
| 441 | val | `BODY_BOUNDING_RADIUS_SCALE` | body · bounding · radius · scale · universe | 包围盒相对球半径的倍数。 |

### `BodyImpostorTexture.kt`

`app/src/main/java/com/spacetraveler/universe/BodyImpostorTexture.kt`

> 抵达行星系后画在窗外的**天体圆面**贴图（恒星 / 行星共用一张）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 46 | fun | `createBodyImpostorTexture` | create · body · impostor · texture · 天体圆面 · 贴图 · 恒星 · universe | 抵达行星系后画在窗外的**天体圆面**贴图（恒星 / 行星共用一张）。 |
| 75 | fun | `sharedBodyImpostorTexture` | shared · body · impostor · texture · universe | 全局共享的天体圆面贴图（64×64，约 16 KB）。 |
| 79 | val | `cachedBodyImpostorTexture` | cached · body · impostor · texture · universe | 已缓存的天体贴图；取用后常驻到进程结束（与星点晕圈贴图同一生命周期）。 |
| 90 | fun | `bodyImpostorIntensityAt` | body · impostor · intensity · 归一化半径 · 边缘平滑落 · universe | 归一化半径 `r∈[0,1]` 处的强度（0–1）：圆面为平台、边缘平滑落下、外侧是发光裙。 |
| 113 | val | `BODY_HALO_SCALE` | body · halo · scale · 物理角半径 · 天体四边形相 · 放大倍数 · 圆面 · 侧发光 · universe | 天体四边形相对**物理角半径**的放大倍数：圆面 1 份 + 外侧发光 1.6 份。 |
| 116 | val | `DISC_EDGE_RATIO` | disc · edge · ratio · universe | 圆面在四边形里的归一化半径（`1 / BODY_HALO_SCALE`）：圆面正好等于物理张角。 |
| 119 | val | `BODY_IMPOSTOR_TEXTURE_SIZE_PX` | body · impostor · texture · size · 天体贴图边长 · 纹素 · universe | 天体贴图边长（纹素）。 |
| 134 | val | `BODY_DISC_TEXTURE_SIZE_PX` | body · disc · texture · size · 贴图边长（纹素）： · 实体圆面 · 贴图边长 · 纹素 · universe | 实体圆面**贴图边长（纹素）：**256**。 |
| 137 | val | `LIMB_DARKENING` | limb · darkening · 边缘亮度降到 · universe | 圆面内部的临边昏暗幅度：边缘亮度降到 `1 − 0.30 = 0.70`。 |
| 140 | val | `RIM_START_SHARE` | rim · start · share · universe | 临边过渡的起点（占圆面半径的比例）：最后 8% 用来把边缘平滑落到发光强度。 |
| 143 | val | `GLOW_EDGE_BRIGHTNESS` | glow · edge · brightness · universe | 圆面边缘处的发光强度（= 外发光裙的起点亮度）。 |
| 168 | fun | `bodyDiscCoverageAt` | body · disc · coverage · 贴图的 alpha 通道：归一化半径处的 · 实体圆面 · 贴图 · 通道 · 归一化半径处 · 覆盖度 · universe | 实体圆面**贴图的 alpha 通道：归一化半径处的**覆盖度**（0–1）。 |
| 198 | fun | `bodyDiscBrightnessAt` | body · disc · brightness · 贴图的 RGB：归一化半径处的 · 实体圆面 · 贴图 · 归一化半径处 · 自身亮度 · 不含 · universe | 实体圆面**贴图的 RGB：归一化半径处的**自身亮度**（0–1，不含 alpha）。 |
| 224 | fun | `createBodyDiscTexture` | create · body · disc · texture · 实体圆面 · 生成 · 贴图 · universe | 生成**实体圆面**贴图（alpha 当覆盖度用，配 `BODY_SOLID_DRAW_STYLE`）。 |
| 265 | fun | `sharedBodyDiscTexture` | shared · body · disc · texture · 实体圆面 · 全局共享 · 贴图 · universe | 全局共享的**实体圆面**贴图（256×256，约 256 KB）。 |
| 269 | val | `cachedBodyDiscTexture` | cached · body · disc · texture · universe | 已缓存的实体圆面贴图；取用后常驻到进程结束。 |
| 278 | val | `DISC_AA_BAND_SHARE` | disc · band · share · 10% · universe | 覆盖度过渡带占圆面半径的比例：**10%**。 |
| 287 | val | `DISC_GLOW_ALPHA` | disc · glow · alpha · 0.42 · universe | 圆面边界外侧的光晕起点覆盖度：**0.42**。 |
| 290 | val | `DISC_SUPERSAMPLE_GRID` | disc · supersample · grid · 次求值 · 理由见 · universe | 每个纹素的超采样网格边长（4×4 = 16 次求值），理由见 [createBodyDiscTexture]。 |

### `CelestialDepthCompression.kt`

`app/src/main/java/com/spacetraveler/universe/CelestialDepthCompression.kt`

> 系内超巡的**角径保真径向压缩**：语义距离（AU）→ 舷窗内渲染距离与半径。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 63 | class | `CelestialRenderPlacement` | celestial · render · placement · 角径保真径向压缩 · 系内超巡 · 语义距离 · universe | 系内超巡的**角径保真径向压缩**：语义距离（AU）→ 舷窗内渲染距离与半径。 |
| 64 | val | `renderDistanceM` | render · distance · universe |  |
| 65 | val | `renderRadiusM` | render · radius · universe |  |
| 66 | val | `halfAngleDegrees` | half · angle · degrees · universe |  |
| 67 | val | `idealRenderDistanceM` | ideal · render · distance · universe |  |
| 68 | val | `physicalHalfAngleDegrees` | physical · half · angle · degrees · universe |  |
| 74 | object | `CelestialDepthCompression` | celestial · depth · compression · universe | 把语义船位压进舷窗可画深度壳，并给出与物理角径一致的渲染半径。 |
| 97 | fun | `CelestialDepthCompression.placementOf` | placement · CelestialDepthCompression · universe | 由语义距离与落点壳参数算出一帧的渲染位姿。 |
| 159 | fun | `CelestialDepthCompression.halfAngleRadOf` | half · angle · rad · 弧度 · CelestialDepthCompression · universe | 天体在视野里的真实半角（弧度）= `asin(R/d)`。 |
| 187 | fun | `CelestialDepthCompression.clampOutsideEye` | clamp · outside · eye · 缩半径 · CelestialDepthCompression · universe | 保证渲染球外表面在眼睛前方至少 [MIN_EYE_CLEARANCE_M]（**缩半径**版）。 |
| 225 | fun | `CelestialDepthCompression.maxFaithfulHalfAngleDeg` | max · faithful · half · angle · deg · 角径保真 · 球面代理 · 限半角 · 角径开始回收 · CelestialDepthCompression | T1 球面代理**角径保真**的上限半角（度）：超过它，球心就被壳深钳住、角径开始回收。 |
| 239 | fun | `CelestialDepthCompression.surfaceAltitudeAu` | surface · altitude · 语义离表面高度 · CelestialDepthCompression · universe | 语义离表面高度（AU）：`d − R`；穿入时为负。 |
| 258 | fun | `CelestialDepthCompression.compressDistanceM` | compress · distance · 近限内恒 · CelestialDepthCompression · universe | 把理想渲染距离压进对数壳（近限内恒等）。 |
| 275 | fun | `CelestialDepthCompression.compressDerivative` | compress · derivative · 压缩映射 · 解析导数 · 单测 · CelestialDepthCompression · universe | 压缩映射对 `idealDistanceM` 的解析导数（用于 C¹ 单测）。 |

### `CelestialDirection.kt`

`app/src/main/java/com/spacetraveler/universe/CelestialDirection.kt`

> 赤道坐标（赤经 / 赤纬）→ 天球单位方向（**纯 Kotlin**，Stage 坐标）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | fun | `celestialUnitDirection` | celestial · unit · direction · 纯 Kotlin · 赤道坐标 · 赤经 · 赤纬 · 天球单位方向 · 坐标 · universe | 赤道坐标（赤经 / 赤纬）→ 天球单位方向（**纯 Kotlin**，Stage 坐标）。 |
| 39 | fun | `angularDistanceDegrees` | angular · distance · degrees · universe | 天球上一个深空天体离某个方向的角距（度）。 |

### `CenterBodySurface.kt`

`app/src/main/java/com/spacetraveler/universe/CenterBodySurface.kt`

> 一个行星系**中心天体**（恒星 / 中子星 / 黑洞）在窗外该长什么样。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | class | `CenterBodySurface` | center · body · surface · 中心天体 · 一个行星系 · 心天体 · 恒星 · 子星 · 黑洞 · universe | 一个行星系**中心天体**（恒星 / 中子星 / 黑洞）在窗外该长什么样。 |
| 36 | val | `style` | style · universe |  |
| 37 | val | `appearance` | appearance · universe |  |
| 38 | val | `glowColor` | glow · color · universe |  |
| 39 | val | `prominencesVisible` | prominences · visible · universe |  |
| 43 | fun | `CenterBodySurface.describe` | describe · 一行说明 · 写进抵达日志 · CenterBodySurface · universe | 一行说明，写进抵达日志：换了一种天体时能立刻看出表面为什么变了。 |
| 53 | class | `CenterBodySurfaceStyle` | center · body · surface · style · universe | 中心天体的表面类型。 |
| 79 | fun | `centerBodySurfaceOf` | center · body · surface · universe | 按天体类型算出一套表面参数。 |
| 137 | fun | `baseColorOf` | base · color · 天体色 · 表面基色 · universe | 天体色 → 表面基色。 |
| 145 | val | `PHOTOSPHERE_BRIGHTNESS` | photosphere · brightness · universe | 光球基色的亮度归一化系数。 |
| 153 | val | `SHADOW_LEVEL` | shadow · level · 线性 · 三通道相同 · universe | 黑洞阴影的亮度（线性 RGB 三通道相同）。 |
| 160 | val | `ACCRETION_GLOW_BRIGHTNESS` | accretion · glow · brightness · universe | 吸积盘光晕相对天体色的亮度。 |

### `DeepSkyAppearance.kt`

`app/src/main/java/com/spacetraveler/universe/DeepSkyAppearance.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 54 | val | `DEEP_SKY_ATLAS_TILE_COUNT` | deep · sky · atlas · tile · count · 图集格数 · 椭圆 · 旋涡 · 棒旋 · universe | 图集格数：椭圆 8 + 旋涡 8 + 棒旋 8 + 其他 8。 |
| 63 | val | `DEEP_SKY_TILE_PX` | deep · sky · tile · 纹素 · universe | 每格边长（纹素）。 |
| 66 | val | `DEEP_SKY_ATLAS_WIDTH_PX` | deep · sky · atlas · width · 图集宽度 · 纹素 · universe | 图集宽度（纹素）：32 × 64 = 2048。 |
| 69 | val | `DEEP_SKY_ATLAS_HEIGHT_PX` | deep · sky · atlas · height · 图集高度 · 纹素 · 一行 · universe | 图集高度（纹素）：一行，等于一格的边长。 |
| 72 | val | `TILE_ELLIPTICAL_BASE` | tile · elliptical · base · 格号 · 个阶段连续排列 · universe | 椭圆星系的第一次格（`E0`）；格号 = 8 个阶段连续排列。 |
| 75 | val | `TILE_SPIRAL_BASE` | tile · spiral · base · universe | 无棒旋涡星系的第一次格（`Sa`）。 |
| 78 | val | `TILE_BARRED_SPIRAL_BASE` | tile · barred · spiral · base · universe | 棒旋星系的第一次格（`SBa`）。 |
| 81 | val | `TILE_LENTICULAR` | tile · lenticular · 透鏡星系 · universe | 透鏡星系（`S0`）。 |
| 84 | val | `TILE_IRREGULAR` | tile · irregular · universe | 不规则星系。 |
| 87 | val | `TILE_SOFT_GLOW` | tile · soft · glow · 弥散辉光 · 普通星云 · 暗星云 · universe | 弥散辉光（形态未知的星系、普通星云、暗星云）。 |
| 90 | val | `TILE_STAR_GRAINS` | tile · star · grains · 星团颗粒 · 球状 · 疏散 · 星协 · 星系群 · universe | 星团颗粒（球状 / 疏散 / 星协 / 星系群）。 |
| 93 | val | `TILE_PLANETARY_RING` | tile · planetary · ring · universe | 行星状星云的壳层。 |
| 96 | val | `TILE_HII_PATCHES` | tile · hii · patches · 电离氢区 · 团块 · universe | 电离氢区（Hα 团块）。 |
| 99 | val | `TILE_SUPERNOVA_SHELL` | tile · supernova · shell · universe | 超新星遗迹的壳层。 |
| 102 | val | `TILE_REFLECTION_HAZE` | tile · reflection · haze · universe | 反射星云的平滑晕。 |
| 113 | fun | `deepSkyTileOf` | deep · sky · tile · universe | 天体应该用图集里的哪一格。 |
| 150 | fun | `tileOfGalaxyMorphology` | tile · galaxy · morphology · 星系形态 · 星表里 · 形态 · universe | 一个**星系形态**（星表里的 `Hubble` 形态，或程序化星系的显示形态）该用图集里的哪一格。 |
| 162 | fun | `stageSlot` | stage · slot · 阶段码夹到 · universe | 阶段码夹到 `0..7`（生成脚本已经夹过，这里是防御）。 |
| 177 | fun | `galaxyTileOf` | galaxy · tile · 程序化星系 · universe | 程序化星系**该用图集里的哪一格。 |
| 190 | fun | `deepSkyTileIntensity` | deep · sky · tile · intensity · universe | 图集某一格在归一化坐标处的强度。 |
| 235 | class | `GalaxyStructure` | galaxy · structure · 恒星族结构分解 · 服务 · 配色 · 不影响形状真值 · universe | 图集一格在某坐标处的**恒星族结构分解**：只服务"配色"，不影响形状真值。 |
| 236 | val | `bulge` | bulge · universe |  |
| 237 | val | `disc` | disc · universe |  |
| 238 | val | `arm` | arm · universe |  |
| 239 | val | `knot` | knot · universe |  |
| 257 | fun | `deepSkyGalaxyStructure` | deep · sky · galaxy · structure · 恒星族结构 · 图集一格 · universe | 图集一格的**恒星族结构**；不是星系格的返回 `null`。 |
| 289 | fun | `galaxyStructureOf` | galaxy · structure · 团块权重 · universe | 把旋涡的分项乘上边缘淡出，并补上 HII 团块权重。 |
| 307 | fun | `armKnotMask` | arm · knot · mask · 旋臂 · universe | 旋臂上 HII 团块的掩膜（0–1）。 |
| 314 | class | `SpiralParts` | spiral · parts · 强度 · universe | 恒星族结构分解的旋涡分项（强度，已含盘标长 / 臂 / 棒）。 |
| 335 | fun | `surfaceBrightnessFactor` | surface · brightness · factor · 表面亮度 · 显示强度修正 · universe | 表面亮度 → 显示强度修正（0–1）。 |
| 349 | fun | `discEdgeFade` | disc · edge · fade · 宽度 · universe | 圆盘边缘的淡出（`r` 从 `1−宽度` 到 `1` 之间把强度压到 0）。 |
| 376 | fun | `ellipticalIntensity` | elliptical · intensity · 椭圆星系 · universe | 椭圆星系：de Vaucouleurs `r^(1/4)` 律。 |
| 401 | fun | `spiralIntensity` | spiral · intensity · 旋涡 · 棒旋星系 · 指数盘 · 数螺旋臂 · 核球 · universe | 旋涡 / 棒旋星系：指数盘 + 对数螺旋臂 + 核球（+ 棒）。 |
| 412 | fun | `spiralParts` | spiral · parts · 分项强度 · 旋涡 · 棒旋 · 盘面臂间 · 旋臂 · universe | 旋涡 / 棒旋的**分项强度**（盘面臂间 / 旋臂 / 核球与棒）。 |
| 450 | fun | `lenticularIntensity` | lenticular · intensity · 透鏡星系 · 有盘 · 有核球 · 旋臂 · universe | 透鏡星系 `S0`：有盘、有核球，但**没有**旋臂（盘是平滑的指数分布）。 |
| 457 | fun | `irregularIntensity` | irregular · intensity · universe | 不规则星系：确定性的团块噪声，没有对称结构。 |
| 470 | fun | `starGrainIntensity` | star · grain · intensity · 星团 · 一个亮核 · universe | 星团：一个亮核 + 一圈确定性的小亮点。 |
| 487 | fun | `shellIntensity` | shell · intensity · 行星状星云 · 心星 · 蝶形 · universe | 行星状星云：中心星 + 一圈明显的壳层（真实形态是环 / 蝶形，环是最常见的一类）。 |
| 494 | fun | `hiiPatchIntensity` | hii · patch · intensity · 电离氢区 · 心亮团 · 真实 · universe | 电离氢区：中心亮团 + 噪声状的丝状边缘（真实 HII 区被尘埃切得很碎）。 |
| 501 | fun | `supernovaShellIntensity` | supernova · shell · intensity · 超新星遗迹 · 真实 · 丝状壳层 · universe | 超新星遗迹：带噪声的薄壳（真实的 SNR 是丝状壳层，不是均匀圆环）。 |
| 508 | fun | `reflectionHazeIntensity` | reflection · haze · intensity · 反射星云 · 尘埃散射星光 · 没有发射线结构 · universe | 反射星云：平滑的宽晕（尘埃散射星光，没有发射线结构）。 |
| 519 | fun | `angularDifference` | angular · difference · 最短夹角 · 短夹角 · 弧度 · universe | 两个方向角之间的**最短夹角**（弧度，`−π..π`）。 |
| 527 | fun | `smoothStep` | smooth · step · universe | `t²(3−2t)`，输入已夹到 `0..1`。 |
| 542 | fun | `fractalNoise` | fractal · noise · 个八度 · universe | 确定性的二维分形噪声（4 个八度）。 |
| 556 | fun | `valueNoise` | value · noise · 格点值由 · universe | 双线性插值的值噪声；格点值由 [hash2] 给出。 |
| 575 | fun | `hash2` | hash2 · 整数格点 · 确定性哈希 · 风格位混合 · universe | 整数格点 → `0..1` 的确定性哈希（基于 splitmix 风格位混合）。 |
| 582 | val | `PI_F` | universe |  |
| 583 | val | `TWO_PI` | two · universe |  |
| 586 | val | `GOLDEN_ANGLE_RAD` | golden · angle · rad · 黄金角 · 弧度 · universe | 黄金角（弧度）：137.507°。 |
| 589 | val | `EDGE_FADE_WIDTH` | edge · fade · width · 圆盘边缘淡出宽度 · 归一化半径 · 半径内压到 · universe | 圆盘边缘淡出宽度（归一化半径）：最后 12% 半径内压到 0。 |
| 592 | val | `ELLIPTICAL_EFFECTIVE_RADIUS_BASE` | elliptical · effective · radius · base · 推导 · universe | 椭圆星系的有效半径基准（E0），见 [ellipticalIntensity] 的推导。 |
| 595 | val | `ELLIPTICAL_EFFECTIVE_RADIUS_STEP` | elliptical · effective · radius · step · 有效半径收缩多少 · universe | 阶段每加 1，有效半径收缩多少（E7 ≈ 0.24）。 |
| 598 | val | `ELLIPTICAL_PEAK` | elliptical · peak · 椭圆星系中心亮度 · 略低 · universe | 椭圆星系中心亮度：略低于 1，避免中心摊成一块平顶白盘。 |
| 601 | val | `DE_VAUCOULEURS_K` | vaucouleurs · 原文 · universe | de Vaucouleurs 律的系数（原文 7.669）。 |
| 604 | val | `SPIRAL_DISC_SCALE_BASE` | spiral · disc · scale · base · 旋涡盘标长 · universe | 旋涡盘标长（Sa）。 |
| 607 | val | `SPIRAL_DISC_SCALE_STEP` | spiral · disc · scale · step · 盘标长增加多少 · universe | 阶段每加 1，盘标长增加多少。 |
| 610 | val | `SPIRAL_ARM_COUNT` | spiral · arm · count · 旋臂条数 · universe | 旋臂条数。 |
| 613 | val | `SPIRAL_PITCH_BASE_DEG` | spiral · pitch · base · deg · 螺距角基准 · universe | 螺距角基准（Sa）：10°。 |
| 616 | val | `SPIRAL_PITCH_STEP_DEG` | spiral · pitch · step · deg · 螺距角增加多少度 · universe | 阶段每加 1，螺距角增加多少度。 |
| 619 | val | `SPIRAL_ARM_HALF_WIDTH_RAD` | spiral · arm · half · width · rad · 弧度 · universe | 旋臂的角向半宽（弧度）：0.42 rad ≈ 24°。 |
| 622 | val | `ARM_INNER_RADIUS` | arm · inner · radius · 旋臂覆盖起始半径 · 核球内不画臂 · universe | 旋臂覆盖起始半径：核球内不画臂。 |
| 625 | val | `ARM_RAMP_WIDTH` | arm · ramp · width · universe | 旋臂从起始半径到全强度所需的半径增量。 |
| 628 | val | `SPIRAL_ARM_DISC_BASE` | spiral · arm · disc · base · 臂间 · universe | 盘在"臂间"区域的相对强度。 |
| 631 | val | `SPIRAL_ARM_GAIN` | spiral · arm · gain · universe | 臂上相对臂间的额外强度。 |
| 634 | val | `SPIRAL_BULGE_SIZE_BASE` | spiral · bulge · size · base · 核球尺寸 · universe | 核球尺寸（Sa）。 |
| 637 | val | `SPIRAL_BULGE_SIZE_STEP` | spiral · bulge · size · step · 核球尺寸变化多少 · universe | 阶段每加 1，核球尺寸变化多少（晚型核球更小）。 |
| 640 | val | `SPIRAL_BULGE_WEIGHT` | spiral · bulge · weight · 核球中心强度 · universe | 核球中心强度。 |
| 643 | val | `BARRED_BAR_LENGTH_BASE` | barred · bar · length · base · 棒长 · universe | 棒长（SBa）。 |
| 646 | val | `BARRED_BAR_LENGTH_STEP` | barred · bar · length · step · 棒长收缩多少 · universe | 阶段每加 1，棒长收缩多少。 |
| 649 | val | `BARRED_BAR_THICKNESS_BASE` | barred · bar · thickness · base · 棒厚 · universe | 棒厚（SBa）。 |
| 652 | val | `BARRED_BAR_THICKNESS_STEP` | barred · bar · thickness · step · 棒厚收缩多少 · universe | 阶段每加 1，棒厚收缩多少。 |
| 655 | val | `BARRED_BAR_WEIGHT` | barred · bar · weight · universe | 棒的强度。 |
| 658 | val | `LENTICULAR_DISC_SCALE` | lenticular · disc · scale · 透鏡星系盘标长 · universe | 透鏡星系盘标长。 |
| 661 | val | `LENTICULAR_DISC_WEIGHT` | lenticular · disc · weight · 透鏡星系盘强度 · universe | 透鏡星系盘强度。 |
| 664 | val | `LENTICULAR_BULGE_SIZE` | lenticular · bulge · size · 透鏡星系核球尺寸 · universe | 透鏡星系核球尺寸。 |
| 667 | val | `LENTICULAR_BULGE_WEIGHT` | lenticular · bulge · weight · 透鏡星系核球强度 · universe | 透鏡星系核球强度。 |
| 670 | val | `IRREGULAR_NOISE_SCALE` | irregular · noise · scale · universe | 不规则星系的噪声频率。 |
| 673 | val | `IRREGULAR_ENVELOPE_SCALE` | irregular · envelope · scale · universe | 不规则星系的外廓标长。 |
| 676 | val | `IRREGULAR_GAIN` | irregular · gain · universe | 不规则星系的整体增益。 |
| 679 | val | `IRREGULAR_BASE_WEIGHT` | irregular · base · weight · 消失 · universe | 不规则星系的基础亮度（叠在噪声上，保证中心不因噪声恰好为 0 而消失）。 |
| 682 | val | `IRREGULAR_NOISE_OFFSET` | irregular · noise · offset · 区错开 · universe | 不规则星系的噪声坐标偏移（与 HII 区错开，避免两格画出同一张噪声）。 |
| 685 | val | `STAR_CLUSTER_CORE_SIZE` | star · cluster · core · size · universe | 星团核的尺寸。 |
| 688 | val | `STAR_CLUSTER_CORE_WEIGHT` | star · cluster · core · weight · universe | 星团核的强度。 |
| 691 | val | `STAR_CLUSTER_GRAIN_COUNT` | star · cluster · grain · count · 星团里 · 成员星 · 个数 · universe | 星团里"成员星"的个数。 |
| 694 | val | `STAR_CLUSTER_GRAIN_RADIUS` | star · cluster · grain · radius · universe | 成员星铺开的半径。 |
| 697 | val | `STAR_CLUSTER_GRAIN_SIZE` | star · cluster · grain · size · universe | 单个成员星的尺寸。 |
| 700 | val | `STAR_CLUSTER_GRAIN_WEIGHT` | star · cluster · grain · weight · universe | 单个成员星的强度。 |
| 703 | val | `PLANETARY_RING_RADIUS` | planetary · ring · radius · universe | 行星状星云壳层半径。 |
| 706 | val | `PLANETARY_RING_WIDTH` | planetary · ring · width · universe | 行星状星云壳层厚度。 |
| 709 | val | `PLANETARY_RING_WEIGHT` | planetary · ring · weight · universe | 行星状星云壳层强度。 |
| 712 | val | `PLANETARY_CORE_SIZE` | planetary · core · size · universe | 行星状星云中心星尺寸。 |
| 715 | val | `PLANETARY_CORE_WEIGHT` | planetary · core · weight · universe | 行星状星云中心星强度。 |
| 718 | val | `HII_NOISE_SCALE` | hii · noise · scale · 区噪声频率 · universe | HII 区噪声频率。 |
| 721 | val | `HII_NOISE_OFFSET` | hii · noise · offset · universe | HII 区噪声的坐标偏移（避免与不规则星系画出同一张噪声）。 |
| 724 | val | `HII_ENVELOPE_SCALE` | hii · envelope · scale · 区外廓标长 · universe | HII 区外廓标长。 |
| 727 | val | `HII_CORE_WEIGHT` | hii · core · weight · universe | HII 区的基础强度。 |
| 730 | val | `HII_NOISE_WEIGHT` | hii · noise · weight · universe | HII 区噪声的贡献。 |
| 733 | val | `SUPERNOVA_SHELL_RADIUS` | supernova · shell · radius · universe | 超新星遗迹壳层半径。 |
| 736 | val | `SUPERNOVA_SHELL_WIDTH` | supernova · shell · width · universe | 超新星遗迹壳层厚度。 |
| 739 | val | `SUPERNOVA_NOISE_SCALE` | supernova · noise · scale · universe | 超新星遗迹噪声频率。 |
| 742 | val | `SUPERNOVA_SHELL_WEIGHT` | supernova · shell · weight · universe | 超新星遗迹壳层强度。 |
| 745 | val | `REFLECTION_NOISE_SCALE` | reflection · noise · scale · 反射星云噪声频率 · universe | 反射星云噪声频率。 |
| 748 | val | `REFLECTION_HAZE_SCALE` | reflection · haze · scale · 反射星云外廓标长 · universe | 反射星云外廓标长。 |
| 751 | val | `REFLECTION_HAZE_WEIGHT` | reflection · haze · weight · 反射星云强度 · universe | 反射星云强度。 |
| 754 | val | `HII_KNOT_NOISE_SCALE` | hii · knot · noise · scale · 旋臂 · universe | 旋臂上 HII 团块的噪声频率：比盘面结构更细，团块才是一小块一小块，而不是整条臂。 |
| 757 | val | `HII_KNOT_NOISE_OFFSET` | hii · knot · noise · offset · 独立 · 区格错开 · universe | HII 团块噪声的坐标偏移（与不规则星系 / 独立 HII 区格错开，避免三处画出同一张噪声）。 |
| 760 | val | `HII_KNOT_THRESHOLD` | hii · knot · threshold · 团块稀疏 · universe | HII 团块的噪声阈值：噪声低于它就不算团块（让团块稀疏）。 |
| 763 | val | `HII_KNOT_RAMP` | hii · knot · ramp · universe | 阈值以上的过渡宽度：0.12 的斜坡让团块边缘不至于是一圈硬边。 |
| 766 | val | `NOISE_OCTAVES` | noise · octaves · 噪声八度数 · universe | 噪声八度数。 |
| 769 | val | `NOISE_NORMALIZATION` | noise · normalization · universe | 四个八度的幅值和（见 [fractalNoise]）。 |
| 772 | val | `SURFACE_BRIGHTNESS_DIMMEST` | surface · brightness · dimmest · 面亮度映射 · 接近肉眼极限 · universe | 面亮度映射的"最暗"端（mag/arcsec²）：接近肉眼极限。 |
| 775 | val | `SURFACE_BRIGHTNESS_BRIGHTEST` | surface · brightness · brightest · 面亮度映射 · 致密亮星系 · universe | 面亮度映射的"最亮"端（mag/arcsec²）：致密亮星系。 |
| 778 | val | `SURFACE_BRIGHTNESS_FLOOR` | surface · brightness · floor · 看不见 · 分不清 · universe | 面亮度修正的下限：再弥散也不压到 0（否则"看不见"与"没有这个天体"分不清）。 |

### `DeepSkyAtlas.kt`

`app/src/main/java/com/spacetraveler/universe/DeepSkyAtlas.kt`

> 把 [deepSkyTileIntensity] 定义的 32 种形态烘成**一张单行图集**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 42 | fun | `createDeepSkyAtlasTexture` | create · deep · sky · atlas · texture · 一张单行图集 · 定义 · 种形态烘成 · universe | 把 [deepSkyTileIntensity] 定义的 32 种形态烘成**一张单行图集**。 |
| 95 | fun | `sharedDeepSkyAtlasTexture` | shared · deep · sky · atlas · texture · universe | 全局共享的形态图集（2048×64，约 0.5 MB）。 |
| 99 | val | `cachedDeepSkyAtlasTexture` | cached · deep · sky · atlas · texture · universe | 已缓存的图集；与星点晕圈贴图同一生命周期。 |
| 109 | class | `DeepSkyTileUvRect` | deep · sky · tile · rect · 图集里一格 · 矩形 · universe | 图集里一格的 UV 矩形。 |
| 110 | val | `u0` | universe |  |
| 111 | val | `v0` | universe |  |
| 112 | val | `u1` | universe |  |
| 113 | val | `v1` | universe |  |
| 127 | fun | `deepSkyTileUvRect` | deep · sky · tile · rect · 图集某一格 · 矩形 · universe | 图集某一格的 UV 矩形，已向内缩半个纹素。 |
| 135 | val | `TAG_DEEP_SKY_ATLAS` | tag · deep · sky · atlas · universe |  |
| 138 | val | `UV_HALF_TEXEL` | half · texel · 半个纹素 · 位图坐标 · universe | 半个纹素（位图坐标），用于 UV 内缩。 |

### `DeepSkyCatalog.kt`

`app/src/main/java/com/spacetraveler/universe/DeepSkyCatalog.kt`

> 深空天体的类型（来自 OpenNGC 的 `Type` 字段与 Abell 星系团表）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `DeepSkyType` | deep · sky · type · 字段 · 星系团表 · universe | 深空天体的类型（来自 OpenNGC 的 `Type` 字段与 Abell 星系团表）。 |
| 52 | class | `GalaxyClass` | galaxy · class · universe | 星系的哈勃形态分类（只保留渲染用得上的两维）。 |
| 75 | class | `GalaxyMorphology` | galaxy · morphology · universe | 星系的形态。 |
| 76 | val | `galaxyClass` | galaxy · class · universe |  |
| 77 | val | `stage` | stage · universe |  |
| 78 | val | `barred` | barred · universe |  |
| 100 | fun | `fromCode` | from · code · 类序号 · 阶段 · universe | 从 1 字节形态码还原：`类序号 × 8 + 阶段`。 |
| 132 | class | `DeepSkyObject` | deep · sky · object · universe | 星表里的一个深空天体。 |
| 133 | val | `name` | name · universe |  |
| 134 | val | `type` | type · universe |  |
| 135 | val | `rightAscensionHours` | right · ascension · hours · universe |  |
| 136 | val | `declinationDegrees` | declination · degrees · universe |  |
| 137 | val | `magnitude` | magnitude · universe |  |
| 138 | val | `majorAxisArcmin` | major · axis · arcmin · universe |  |
| 139 | val | `minorAxisArcmin` | minor · axis · arcmin · universe |  |
| 140 | val | `positionAngleDegrees` | position · angle · degrees · universe |  |
| 141 | val | `distanceLightYears` | distance · light · years · universe |  |
| 142 | val | `morphology` | morphology · universe |  |
| 143 | val | `surfaceBrightness` | surface · brightness · universe |  |
| 144 | val | `redshift` | redshift · universe |  |
| 161 | class | `DeepSkyCatalog` | deep · sky · catalog · universe | 深空天体的运行时容器。 |
| 162 | val | `objects` | objects · universe |  |
| 164 | val | `source` | source · universe | 来源标识，写进日志便于确认加载的是哪份数据。 |
| 201 | fun | `load` | load · 读深空星表 · universe | 从 assets 读深空星表。 |
| 216 | fun | `parse` | parse · 解析星表字节 · 小端序 · universe | 解析星表字节（小端序）。 |
| 315 | fun | `toHexString` | hex · string · universe |  |
| 317 | val | `TAG_DEEP_SKY` | tag · deep · sky · universe |  |

### `DeepSkyMesh.kt`

`app/src/main/java/com/spacetraveler/universe/DeepSkyMesh.kt`

> 把深空星表（星系 / 星云 / 星团 / 星系团）画成**一个 mesh、一次 draw call**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 45 | fun | `createDeepSkyMeshModel` | create · deep · sky · mesh · model · 一个 mesh、一次 draw call · 深空星表 · 星系 · 星云 · 星团 | 把深空星表（星系 / 星云 / 星团 / 星系团）画成**一个 mesh、一次 draw call**。 |
| 144 | fun | `createDeepSkyMesh` | create · deep · sky · mesh · 建深空天体 · 资源 · universe | 建深空天体的 mesh 资源。 |
| 161 | fun | `deepSkyBoundingBox` | deep · sky · bounding · box · universe | 深空层的包围盒。 |
| 184 | fun | `displayBrightness` | display · brightness · 视星 · 显示强度 · universe | 视星等 → 显示强度（0–1）。 |
| 199 | fun | `halfSizeMeters` | half · size · meters · 半边长比例 · 角尺寸 · 四边形 · universe | 角尺寸 → 四边形的**半边长比例**（相对于球半径）。 |
| 210 | fun | `northTangent` | north · tangent · universe | 赤纬增加方向的单位切向量（"北"）。 |
| 217 | fun | `dot` | dot · 点积 · 里自己实现 · universe | 点积（SDK `Vector3` 的静态方法签名不明确，这里自己实现）。 |
| 220 | fun | `crossProduct` | cross · product · 叉积 · 右手系 · universe | 叉积（右手系）。 |
| 228 | val | `BRIGHTNESS_FLOOR` | brightness · floor · 有微光 · 太暗 · 完全消失 · universe | 顶点色的基础强度：12 等也有微光，不会因为"太暗"而完全消失。 |
| 231 | val | `BRIGHTNESS_RANGE` | brightness · range · universe | 顶点色随亮度增长的幅度。 |
| 234 | val | `BRIGHTNESS_GAMMA` | brightness · gamma · 亮度压缩指数 · universe | 亮度压缩指数：小于 1 让中等亮度的天体不至于黑掉。 |
| 237 | val | `MAGNITUDE_LIMIT_FOR_DISPLAY` | magnitude · limit · for · display · universe | 显示映射的星等上限：12 等。 |
| 240 | val | `UNKNOWN_MAGNITUDE_FALLBACK` | unknown · magnitude · fallback · universe | 星表没有星等时的替代值（9 等：暗但可见）。 |
| 248 | val | `MIN_HALF_ANGLE_DEG` | min · half · angle · deg · 半角 · 四边形 · universe | 四边形**半角**下限（度）。 |
| 256 | val | `MAX_HALF_ANGLE_DEG` | max · half · angle · deg · 半角 · 四边形 · universe | 四边形**半角**上限（度）。 |
| 259 | val | `NORTH_TANGENT_EPSILON` | north · tangent · epsilon · 天极附近 · 切向量退化阈值 · universe | 天极附近"北"切向量退化阈值。 |
| 262 | val | `TAG_DEEP_SKY_MESH` | tag · deep · sky · mesh · 全局 · 一致 · 过滤 · universe | 深空网格的日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 过滤）。 |

### `DeepSkySighting.kt`

`app/src/main/java/com/spacetraveler/universe/DeepSkySighting.kt`

> 视线前方最近的一个深空天体。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 11 | class | `DeepSkySighting` | deep · sky · sighting · universe | 视线前方最近的一个深空天体。 |
| 12 | val | `target` | target · universe |  |
| 13 | val | `angularDistanceDegrees` | angular · distance · degrees · universe |  |
| 16 | fun | `DeepSkySighting.describe` | describe · 星系 · DeepSkySighting · universe | 界面上的一行说明，例如 `M31 Andromeda Galaxy（星系） 偏 3.4°`。 |
| 38 | class | `DeepSkyTargetFinder` | deep · sky · target · finder · 深空星表里找 · universe | 在深空星表里找"船头正对着的那个天体"。 |
| 61 | fun | `DeepSkyTargetFinder.sightingToward` | sighting · toward · DeepSkyTargetFinder · universe | 找视线附近最显眼的深空天体。 |

### `DeepSkyTileColor.kt`

`app/src/main/java/com/spacetraveler/universe/DeepSkyTileColor.kt`

> 图集里每一格**该是什么颜色**：把"形状"与"配色"接到同一份规则上。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 51 | fun | `deepSkyTileChroma` | deep · sky · tile · chroma · 色度 · universe | 某格在某坐标处的**色度**。 |
| 76 | fun | `isDeepSkyTileColorBaked` | deep · sky · tile · color · baked · universe | 该格的色度是否已经烘进贴图。 |

### `GalacticAim.kt`

`app/src/main/java/com/spacetraveler/universe/GalacticAim.kt`

> 天球坐标工具：把银道坐标（银经 / 银纬）换算成 Stage 坐标里的方向。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 45 | fun | `galacticToEquatorialDirection` | galactic · equatorial · direction · Stage 坐标 · 银道坐标 · 银经 · 银纬 · 天球单位方向 · 坐标 · universe | 银道坐标（银经 l、银纬 b）→ 天球单位方向（**Stage 坐标**）。 |
| 84 | fun | `playerEyePositionM` | player · eye · position · 坐标 · universe | 玩家眼睛位置的近似值（米，Stage 坐标）。 |
| 87 | val | `HOURS_TO_DEGREES` | hours · degrees · universe | 每 1 小时赤经等于 15°。 |
| 90 | val | `NORTH_GALACTIC_POLE_RIGHT_ASCENSION_DEG` | north · galactic · pole · right · ascension · deg · universe | 北银极的赤经（度，J2000）。 |
| 93 | val | `NORTH_GALACTIC_POLE_DECLINATION_DEG` | north · galactic · pole · declination · deg · universe | 北银极的赤纬（度，J2000）。 |
| 96 | val | `NORTH_CELESTIAL_POLE_GALACTIC_LONGITUDE_DEG` | north · celestial · pole · galactic · longitude · deg · 银道 · universe | 北天极的银经（度）：银道—赤道变换的第三个常数。 |
| 99 | val | `PLAYER_EYE_POSITION_HEIGHT_M` | player · eye · position · height · 玩家眼睛离地高度 · universe | 玩家眼睛离地高度（米）。 |

### `GalacticSkyLayout.kt`

`app/src/main/java/com/spacetraveler/universe/GalacticSkyLayout.kt`

> 把**星系 / 星系团**摊成"窗外看得见的天体"：[SkyBody] 列表。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | object | `GalacticSkyLayout` | galactic · sky · layout · 星系 / 星系团 · 星系 · 星系团 · 摊成 · 列表 · universe | 把**星系 / 星系团**摊成"窗外看得见的天体"：[SkyBody] 列表。 |
| 145 | fun | `GalacticSkyLayout.bodiesOf` | bodies · GalacticSkyLayout · universe | 按目标层级摊开天体。 |
| 166 | fun | `GalacticSkyLayout.clusterBodiesOf` | cluster · bodies · 星系团抵达 · 心一团弥散光 · GalacticSkyLayout · universe | 星系团抵达：中心一团弥散光 + 每颗成员星系一个光斑。 |
| 195 | fun | `GalacticSkyLayout.galaxyBodiesOf` | galaxy · bodies · 星系抵达 · 心核球 · GalacticSkyLayout · universe | 星系抵达：中心核球 + 每颗成员恒星系一个星点。 |
| 229 | fun | `GalacticSkyLayout.morphologyOfGalaxy` | morphology · galaxy · 显示约定 · 程序化星系 · GalacticSkyLayout · universe | 成员星系的形态（程序化星系的**显示约定**，不是观测到的形态）。 |
| 245 | fun | `GalacticSkyLayout.tintOfGalaxy` | tint · galaxy · 未乘亮度 · GalacticSkyLayout · universe | 成员星系的顶点色（未乘亮度）。 |
| 257 | fun | `GalacticSkyLayout.forwardOf` | forward · 目标方向归一化 · 退化 · 零向量 · 退回 · 一致 · GalacticSkyLayout · universe | 目标方向归一化；退化（零向量）时退回 [Vec3.FORWARD]，与 [SystemSkyLayout] 一致。 |
| 268 | fun | `GalacticSkyLayout.coreBody` | core · body · 心天体 · 星系团中心 · 星系核球 · GalacticSkyLayout · universe | 中心天体（星系团中心 / 星系核球）。 |
| 296 | fun | `GalacticSkyLayout.memberGalaxyBody` | member · galaxy · body · GalacticSkyLayout · universe | 一个成员星系的天体。 |
| 335 | fun | `GalacticSkyLayout.memberSystemBody` | member · system · body · 一颗星 · GalacticSkyLayout · universe | 一个成员恒星系的天体（一颗星）。 |

### `GalaxySkyModel.kt`

`app/src/main/java/com/spacetraveler/universe/GalaxySkyModel.kt`

> 程序化天空的**一次视线积分结果**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `GalaxySkySample` | galaxy · sky · sample · 一次视线积分结果 · 程序化天空 · universe | 程序化天空的**一次视线积分结果**。 |
| 26 | val | `radiance` | radiance · universe |  |
| 27 | val | `red` | red · universe |  |
| 28 | val | `green` | green · universe |  |
| 29 | val | `blue` | blue · universe |  |
| 30 | val | `extinctionAv` | extinction · universe |  |
| 69 | class | `GalaxySkyModel` | galaxy · sky · model · 星系内部 · universe | 从**星系内部**看出去的天空：把恒星密度场与尘埃沿视线积起来。 |
| 93 | fun | `GalaxySkyModel.sample` | sample · GalaxySkyModel · universe | 一条视线的积分。 |
| 172 | fun | `GalaxySkyModel.magnitudeOf` | magnitude · 面亮度换成视星 · GalaxySkyModel · universe | 面亮度换成视星等（mag/arcsec²）。 |
| 189 | fun | `GalaxySkyModel.displayBrightness` | display · brightness · 面亮度 · 贴图亮度 · GalaxySkyModel · universe | 面亮度 → 贴图亮度（0–1）。 |
| 204 | fun | `GalaxySkyModel.densitiesAt` | densities · 任意单位 · GalaxySkyModel · universe | 某一点的三类密度（任意单位，观察者处的薄盘 = 1）。 |
| 266 | fun | `GalaxySkyModel.sechSquared` | sech · squared · GalaxySkyModel · universe | 双曲正割的平方：`1 / cosh²(x)`。 |
| 278 | class | `GalaxySkyModel.GalaxyDensities` | galaxy · densities · 发光 · 遮光 · 分开 · GalaxySkyModel · universe | 三类密度的容器：把"发光"与"遮光"分开，便于积分时只算一次。 |
| 286 | fun | `GalaxyDensities.emissivity` | emissivity · 任意单位 · GalaxyDensities · universe | 沿视线的发射率（任意单位）：薄盘最亮，核球最重。 |
| 299 | fun | `GalaxyDensities.color` | color · GalaxyDensities · universe | 发射的混合颜色（0–1），按各分量权重加权。 |

### `GalaxySkyParameters.kt`

`app/src/main/java/com/spacetraveler/universe/GalaxySkyParameters.kt`

> 程序化天空（阶段 D）的**星系形态 + 观察点**参数。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 61 | class | `GalaxySkyParameters` | galaxy · sky · parameters · 星系形态 + 观察点 · 程序化天空 · 阶段 · 星系形态 · 观察点 · 参数 · universe | 程序化天空（阶段 D）的**星系形态 + 观察点**参数。 |
| 62 | val | `galaxyId` | galaxy · universe |  |
| 63 | val | `galaxyClass` | galaxy · class · universe |  |
| 64 | val | `armCount` | arm · count · universe |  |
| 65 | val | `pitchAngleDegrees` | pitch · angle · degrees · universe |  |
| 66 | val | `armStrength` | arm · strength · universe |  |
| 67 | val | `thinScaleLengthKpc` | thin · scale · length · kpc · universe |  |
| 68 | val | `thinScaleHeightKpc` | thin · scale · height · kpc · universe |  |
| 69 | val | `thickScaleLengthKpc` | thick · scale · length · kpc · universe |  |
| 70 | val | `thickScaleHeightKpc` | thick · scale · height · kpc · universe |  |
| 71 | val | `thickFraction` | thick · fraction · universe |  |
| 72 | val | `haloFraction` | halo · fraction · universe |  |
| 73 | val | `haloExponent` | halo · exponent · universe |  |
| 74 | val | `haloFlattening` | halo · flattening · universe |  |
| 75 | val | `bulgeRadiusKpc` | bulge · radius · kpc · universe |  |
| 76 | val | `bulgeFlattening` | bulge · flattening · universe |  |
| 77 | val | `bulgeWeight` | bulge · weight · universe |  |
| 78 | val | `dustScaleLengthKpc` | dust · scale · length · kpc · universe |  |
| 79 | val | `dustHeightKpc` | dust · height · kpc · universe |  |
| 80 | val | `dustFlareKpcPerKpc` | dust · flare · kpc · per · universe |  |
| 81 | val | `dustStrength` | dust · strength · universe |  |
| 82 | val | `dustInnerHoleFraction` | dust · inner · hole · fraction · universe |  |
| 83 | val | `dustInnerHoleKpc` | dust · inner · hole · kpc · universe |  |
| 84 | val | `observerRadiusKpc` | observer · radius · kpc · universe |  |
| 85 | val | `observerHeightKpc` | observer · height · kpc · universe |  |
| 86 | val | `observerAzimuthDegrees` | observer · azimuth · degrees · universe |  |
| 114 | object | `GalaxySkyParametersDerivation` | galaxy · sky · parameters · derivation · 派生一套 · universe | 由 `galaxyId` 派生一套 [GalaxySkyParameters]。 |
| 137 | fun | `GalaxySkyParametersDerivation.of` | 派生一套参数 · GalaxySkyParametersDerivation · universe | 派生一套参数。 |
| 183 | fun | `GalaxySkyParametersDerivation.jitter` | jitter · GalaxySkyParametersDerivation · universe | 以 1 为中心的确定性抖动。 |

### `GalaxySkyTexture.kt`

`app/src/main/java/com/spacetraveler/universe/GalaxySkyTexture.kt`

> 把 [GalaxySkyModel] 的视线积分烘成一张**赤道等距柱面**贴图。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 40 | val | `GALAXY_SKY_ENVELOPE_WIDTH_PX` | galaxy · sky · envelope · width · 包络宽度 · 像素 · universe | 包络宽度（像素）。 |
| 43 | val | `GALAXY_SKY_ENVELOPE_HEIGHT_PX` | galaxy · sky · envelope · height · 包络高度 · 像素 · universe | 包络高度（像素）。 |
| 46 | val | `GALAXY_SKY_TEXTURE_WIDTH_PX` | galaxy · sky · texture · width · 像素 · universe | 程序化天图的默认输出宽度（像素）。 |
| 49 | val | `GALAXY_SKY_TEXTURE_HEIGHT_PX` | galaxy · sky · texture · height · 像素 · universe | 程序化天图的默认输出高度（像素）。 |
| 57 | val | `GALAXY_SKY_DETAIL_FREQUENCY` | galaxy · sky · detail · frequency · universe | 细节层的基础频率（每弧度的格数）。 |
| 60 | val | `GALAXY_SKY_DETAIL_AMPLITUDE` | galaxy · sky · detail · amplitude · universe | 细节层的调制幅度：0.30 表示最亮处 ±30%。 |
| 63 | val | `GALAXY_SKY_DETAIL_OCTAVES` | galaxy · sky · detail · octaves · universe | 细节层的分形阶数。 |
| 71 | val | `GALAXY_SKY_FLOOR` | galaxy · sky · floor · universe | 全黑处的最低亮度。 |
| 86 | fun | `createGalaxySkyBitmap` | create · galaxy · sky · bitmap · universe | 生成一张程序化天图。 |
| 168 | fun | `bilinear` | bilinear · 距柱面 · universe | 双线性采样包络网格（等距柱面）。 |
| 194 | fun | `fractalNoise` | fractal · noise · universe | 球面上的分形值噪声（4 阶）。 |
| 222 | fun | `valueNoise` | value · noise · 三维值噪声 · 格点上取哈希 · 部三线性插值 · universe | 三维值噪声：格点上取哈希、内部三线性插值。 |
| 246 | fun | `smoothStep` | smooth · step · 三阶平滑插值曲线 · 值噪声 · universe | 三阶平滑插值曲线 `3t² − 2t³`：值噪声的 C¹ 连续性靠它。 |
| 249 | fun | `lerp` | lerp · 线性插值 · universe | 线性插值。 |
| 262 | fun | `latticeValue` | lattice · value · 格点哈希 · universe | 格点哈希 → 0–1。 |
| 276 | fun | `skyAngleBetweenDegrees` | sky · angle · between · degrees · universe | 两个方向的角距（度）。 |
| 292 | val | `TAG_GALAXY_SKY` | tag · galaxy · sky · universe | 程序化天图的日志标签。 |

### `GalaxySkyTextureCache.kt`

`app/src/main/java/com/spacetraveler/universe/GalaxySkyTextureCache.kt`

> 程序化天图的**后台生成 + 按星系缓存**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | object | `GalaxySkyTextureCache` | galaxy · sky · texture · cache · 后台生成 + 按星系缓存 · 程序化天图 · 台生成 · 按星系缓存 · universe | 程序化天图的**后台生成 + 按星系缓存**。 |
| 79 | fun | `GalaxySkyTextureCache.request` | request · GalaxySkyTextureCache · universe | 请求烘焙某个星系的天图（幂等）。 |
| 128 | fun | `GalaxySkyTextureCache.isReady` | ready · 取走 · GalaxySkyTextureCache · universe | 该星系的天图是否已烘好、可以取走。 |
| 140 | fun | `GalaxySkyTextureCache.takeReady` | take · ready · 负责回收 · GalaxySkyTextureCache · universe | 取走该星系的天图（取出即从缓存删除，调用方**必须**负责回收）。 |
| 151 | fun | `GalaxySkyTextureCache.clear` | clear · 拆舞台 · 测试 · GalaxySkyTextureCache · universe | 清空缓存并回收位图（拆舞台 / 测试用）。 |

### `GalaxySpectrum.kt`

`app/src/main/java/com/spacetraveler/universe/GalaxySpectrum.kt`

> 星系的**恒星族配色**：核球偏红、旋臂偏蓝、HII 结偏粉。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 37 | object | `GalaxySpectrum` | galaxy · spectrum · 恒星族配色 · 星系 · 核球偏红 · 旋臂偏蓝 · 结偏粉 · universe | 星系的**恒星族配色**：核球偏红、旋臂偏蓝、HII 结偏粉。 |
| 96 | fun | `GalaxySpectrum.unitLuminanceXyz` | unit · luminance · xyz · Y = 1 · 任意尺度 · 归一化到 · GalaxySpectrum · universe | 把任意尺度的 XYZ 归一化到 **Y = 1**。 |
| 108 | fun | `GalaxySpectrum.colorOf` | color · 显示色度 · GalaxySpectrum · universe | 一个星系格在某坐标处的**显示色度**。 |
| 139 | fun | `GalaxySpectrum.referencePalette` | reference · palette · 参考色度 · GalaxySpectrum · universe | 各部分的**参考色度**（日志与单测用）。 |
| 148 | fun | `GalaxySpectrum.describePalette` | describe · palette · 日志 · 四个参考色 · GalaxySpectrum · universe | 一行配色摘要（日志用）：四个参考色。 |
| 164 | fun | `formatChroma` | format · chroma · universe | 把 0–1 的三个分量画成便于横向比较的字符串（日志与断言失败信息用）。 |
| 178 | fun | `encodedLuminance` | encoded · luminance · 显示编码 · 感知亮度 · 权重 · universe | 显示编码 sRGB 的感知亮度（Rec. 709 权重）。 |

### `HomeGalaxy.kt`

`app/src/main/java/com/spacetraveler/universe/HomeGalaxy.kt`

> 开局所在的地方：**银河系内部**（太阳附近）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | object | `HomeGalaxy` | home · galaxy · 银河系内部 · 太阳附近 · universe | 开局所在的地方：**银河系内部**（太阳附近）。 |
| 52 | fun | `HomeGalaxy.nameOf` | name · 名字 · 返回 · HomeGalaxy · universe | id → 名字，只认 [ID]；其它 id 返回 `null`，让调用方继续走星表。 |

### `MeshProbe.kt`

`app/src/main/java/com/spacetraveler/universe/MeshProbe.kt`

> 空间网格探针：确认「模拟器到底给不给环境网格」，并把它归纳成几行可读的结论。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | fun | `probeMeshAnchors` | probe · mesh · anchors · 空间网格探针 · 确认 · universe | 空间网格探针：确认「模拟器到底给不给环境网格」，并把它归纳成几行可读的结论。 |
| 84 | fun | `dominantSemantic` | dominant · semantic · universe | 一个锚点的主导语义：出现次数最多的标签。 |
| 90 | val | `MESH_PROBE_TIMEOUT_MS` | mesh · probe · timeout · 总超 · 生成 · universe | 总超时：覆盖环境系统冷启动 + 生成 69 个 mesh 的时间。 |
| 93 | val | `MESH_PROBE_DETAIL_LIMIT` | mesh · probe · detail · limit · 避免几十个锚点 · 刷满 · universe | 明细只打前这么多条，避免几十个锚点把 logcat 刷满。 |
| 95 | val | `TAG_MESH_PROBE` | tag · mesh · probe · universe |  |

### `MilkyWayPanorama.kt`

`app/src/main/java/com/spacetraveler/universe/MilkyWayPanorama.kt`

> 真实银河全景（ESO / Serge Brunier，CC BY 4.0）的运行时加载器。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | fun | `loadMilkyWayPanorama` | load · milky · way · panorama · 真实银河全景 · universe | 真实银河全景（ESO / Serge Brunier，CC BY 4.0）的运行时加载器。 |
| 63 | val | `TAG_MILKYWAY` | tag · milkyway · universe |  |
| 70 | val | `DEFAULT_MILKYWAY_ASSET_PATH` | default · milkyway · asset · path · 真实银河贴图 · universe | 真实银河贴图在 assets 里的默认路径。 |

### `NebulaSpectrum.kt`

`app/src/main/java/com/spacetraveler/universe/NebulaSpectrum.kt`

> 星云的**显示色**：按发射线的波长与相对强度积分出 CIE 色度，而不是按类型手挑一个 tint。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 48 | object | `NebulaSpectrum` | nebula · spectrum · 显示色 · 星云 · 色度 · universe | 星云的**显示色**：按发射线的波长与相对强度积分出 CIE 色度，而不是按类型手挑一个 tint。 |
| 59 | fun | `NebulaSpectrum.displayColorOf` | display · color · 显示编码 · 亮通道 · NebulaSpectrum · universe | 一个深空类型在画面上的颜色（显示编码的 sRGB，最亮通道 = 1）。 |
| 68 | fun | `NebulaSpectrum.describePalette` | describe · palette · 日志 · NebulaSpectrum · universe | 一行配色摘要（日志用）。 |
| 89 | class | `NebulaSpectrum.EmissionLine` | emission · line · 波长 · NebulaSpectrum · universe | 某个类型的一条发射线（波长 + 相对强度）。 |
| 171 | fun | `NebulaSpectrum.computeColorOf` | compute · color · NebulaSpectrum · universe | 某个类型实际怎么算色。 |
| 191 | fun | `NebulaSpectrum.spectrumColor` | spectrum · color · 谱线表 · 显示色 · NebulaSpectrum · universe | 谱线表 → 显示色。 |
| 204 | fun | `NebulaSpectrum.hiiRegionXyz` | hii · region · xyz · 线性 XYZ · 电离氢区 · 线性 · NebulaSpectrum · universe | 电离氢区的**线性 XYZ**（不是编码后的色）。 |
| 212 | fun | `NebulaSpectrum.spectrumXyz` | spectrum · xyz · 谱线表 · 线性 · NebulaSpectrum · universe | 谱线表 → 线性 XYZ。 |

### `OrbitRingMesh.kt`

`app/src/main/java/com/spacetraveler/universe/OrbitRingMesh.kt`

> 一条**行星轨道线**（渲染层输入）：天球上的一串方向 + 逐点亮度。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 33 | class | `OrbitRingPath` | orbit · ring · path · 行星轨道线 · 一条 · 渲染层输入 · 逐点亮度 · universe | 一条**行星轨道线**（渲染层输入）：天球上的一串方向 + 逐点亮度。 |
| 34 | val | `directions` | directions · universe |  |
| 35 | val | `fades` | fades · universe |  |
| 36 | val | `tint` | tint · universe |  |
| 37 | val | `halfWidthDegrees` | half · width · degrees · universe |  |
| 47 | class | `OrbitRingStyle` | orbit · ring · style · 颜色 · 线宽 · 实际几何分开 · 避免 · 锁定 · 件事 · universe | 一条轨道线的样式（颜色 + 线宽）：与实际几何分开，便于单测，也避免"锁定"这件事 * 散落在渲染层的三元表达式里。 |
| 48 | val | `tint` | tint · universe |  |
| 49 | val | `halfWidthDegrees` | half · width · degrees · universe |  |
| 66 | fun | `orbitRingStyleOf` | orbit · ring · style · 更亮 + 更粗 · 取轨道线样式 · 余同色压暗 · 标准宽度 · universe | 取轨道线样式：锁定目标的轨道**更亮 + 更粗**，其余同色压暗、标准宽度。 |
| 78 | val | `ORBIT_LINE_TINT` | orbit · line · tint · 线性空间 · 导航主色 · universe | 普通轨道线的顶点色（线性空间）：导航主色 `#FFD84A` × 0.45。 |
| 81 | val | `ORBIT_LINE_LOCKED_TINT` | orbit · line · locked · tint · 同一色相 · 亮一档 · 提示 · universe | 锁定目标的轨道线：同一色相 × 0.85（亮一档，作为"正在导航到这里"的提示）。 |
| 110 | fun | `createOrbitRingMeshModel` | create · orbit · ring · mesh · model · 一次 draw call · 一次 · universe | 把若干条轨道线烘成一个 mesh（**一次 draw call**）。 |
| 176 | fun | `orbitRingBoundingBox` | orbit · ring · bounding · box · universe | 轨道线网格的包围盒。 |
| 185 | val | `ORBIT_LINE_HALF_WIDTH_DEG` | orbit · line · half · width · deg · 线宽半角 · 一条轨道线 · 全宽 · universe | 一条轨道线的**线宽半角**（度）：全宽 0.12°。 |
| 193 | val | `ORBIT_LINE_LOCKED_HALF_WIDTH_DEG` | orbit · line · locked · half · width · deg · 全宽 · universe | 锁定目标的线宽半角（度）：全宽 0.18°。 |
| 202 | val | `MAX_RING_SEGMENT_DEGREES` | max · ring · segment · degrees · universe | 相邻采样点允许的最大夹角（度）。 |
| 205 | fun | `emptyRingMesh` | empty · ring · mesh · 空网格 · 一帧不画线 · universe | 空网格（入参非法时的降级结果：这一帧不画线，不影响其它图层）。 |
| 221 | fun | `unitOf` | unit · 单位化 · 零向量 · 非有限值返回 · 一小段不画 · universe | 单位化；零向量 / 非有限值返回 `null`（只让这一小段不画，不要崩渲染循环）。 |
| 234 | fun | `sideOf` | side · 球切平面 · universe | 在球切平面内、垂直于轨道线方向的一侧。 |
| 250 | fun | `addRingVertex` | add · ring · vertex · 写入一个外沿 · 顶点 · universe | 写入一个外沿（`sign = +1`）或内沿（`sign = -1`）顶点。 |

### `PlaneProbe.kt`

`app/src/main/java/com/spacetraveler/universe/PlaneProbe.kt`

> 墙面检测探针：`sense` 的平面追踪在当前设备/模拟器上到底给不给数据。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | fun | `probePlaneAnchors` | probe · plane · anchors · 墙面检测探针 · universe | 墙面检测探针：`sense` 的平面追踪在当前设备/模拟器上到底给不给数据。 |
| 55 | fun | `round2` | round2 · universe |  |
| 58 | val | `PROBE_INTERVAL_MS` | probe · interval · 轮询间隔 · universe | 轮询间隔。 |
| 61 | val | `PROBE_TIMEOUT_MS` | probe · timeout · 总超 · 覆盖 · 场景冷启动 · 生成 · 个平面 · universe | 总超时：15 s 覆盖"场景冷启动 + 生成 97 个平面"的实测最慢情况。 |
| 63 | val | `TAG_PLANE` | tag · plane · universe |  |

### `PlanetarySystem.kt`

`app/src/main/java/com/spacetraveler/universe/PlanetarySystem.kt`

> 恒星的光谱分类，**只作为显示标签**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `StarClass` | star · class · 只作为显示标签 · universe | 恒星的光谱分类，**只作为显示标签**。 |
| 25 | val | `label` | label · universe |  |
| 26 | val | `temperatureK` | temperature · universe |  |
| 27 | val | `massSolar` | mass · solar · universe |  |
| 28 | val | `radiusSolar` | radius · solar · universe |  |
| 58 | class | `PlanetKind` | planet · kind · 行星类型 · 按半径划分 · 边界见 · universe | 行星类型（按半径划分，边界见 [PlanetOccurrence.kindOfRadiusEarth]）。 |
| 89 | class | `Planet` | planet · 一颗行星 · universe | 一颗行星。 |
| 90 | val | `name` | name · universe |  |
| 91 | val | `kind` | kind · universe |  |
| 92 | val | `semiMajorAxisAu` | semi · major · axis · universe |  |
| 93 | val | `radiusEarth` | radius · earth · universe |  |
| 94 | val | `massEarth` | mass · earth · universe |  |
| 95 | val | `surfaceGravityG` | surface · gravity · universe |  |
| 96 | val | `equilibriumTemperatureK` | equilibrium · temperature · universe |  |
| 97 | val | `albedo` | albedo · universe |  |
| 98 | val | `orbitalPeriodYears` | orbital · period · years · universe |  |
| 101 | fun | `Planet.describe` | describe · 一行说明 · 岩石行星 · Planet · universe | 一行说明，例如 `岩石行星 1.1 R⊕ · 0.42 AU · 96 d`。 |
| 145 | fun | `centerDesignationOf` | center · designation · 中心天体 · 行星系 · 心天体 · 显示名 · 系统 · universe | 行星系**中心天体**的显示名：`<系统 id> A`，例如 `A1656-G3-S3 A`。 |
| 171 | class | `PlanetarySystem` | planetary · system · 程序化生成 · 行星系 · universe | 一个**程序化生成**的行星系。 |
| 172 | val | `id` | universe |  |
| 173 | val | `star` | star · universe |  |
| 174 | val | `starMassSolar` | star · mass · solar · universe |  |
| 175 | val | `starRadiusSolar` | star · radius · solar · universe |  |
| 176 | val | `starTemperatureK` | star · temperature · universe |  |
| 177 | val | `planets` | planets · universe |  |
| 178 | val | `centerKind` | center · kind · universe |  |
| 215 | fun | `PlanetarySystem.isInHabitableZone` | habitable · zone · 按半长轴判 · 不看温度 · PlanetarySystem · universe | 该行星是否落在宜居带内（按半长轴判，不看温度）。 |
| 218 | fun | `PlanetarySystem.summary` | summary · 一行 · 型黄星 · 颗行星 · 黑洞 · PlanetarySystem · universe | HUD 一行：`G 型黄星 · 4 颗行星` / `黑洞 · 2 颗行星`。 |
| 263 | object | `PlanetarySystemGenerator` | planetary · system · generator · 给定 id 与种子，永远得到同一个系统 · 行星系生成器 · 种子 · universe | 行星系生成器：**给定 id 与种子，永远得到同一个系统**。 |
| 277 | fun | `PlanetarySystemGenerator.generate` | generate · 生成一个行星系 · PlanetarySystemGenerator · universe | 生成一个行星系。 |
| 363 | fun | `PlanetarySystemGenerator.semiMajorAxisAu` | semi · major · axis · 周期 → 半长轴 · 开普勒第三定律 · 周期 · 半长轴 · PlanetarySystemGenerator · universe | 开普勒第三定律，**周期 → 半长轴**：`a = (P/365.25)^(2/3) · M^(1/3)`。 |
| 378 | fun | `PlanetarySystemGenerator.orbitalPeriodYears` | orbital · period · years · 半长轴 → 周期 · 开普勒第三定律 · 半长轴 · 周期 · PlanetarySystemGenerator · universe | 开普勒第三定律，**半长轴 → 周期**：`P(年) = √(a³ / M)`。 |
| 392 | fun | `PlanetarySystemGenerator.acceptSpacedPeriods` | accept · spaced · periods · 向外筛掉 · 行星 · 相邻周期比必须 · PlanetarySystemGenerator · universe | 从内向外筛掉"挤在一起"的行星：相邻周期比必须 ≥ [PlanetOccurrence.MIN_PERIOD_RATI… |
| 417 | class | `SplitMix64` | split · mix64 · 确定性伪随机源 · universe | 确定性伪随机源（SplitMix64）。 |
| 423 | fun | `SplitMix64.nextLong` | next · long · 一位 · 位无符号随机数 · SplitMix64 · universe | 下一位 64 位无符号随机数。 |
| 432 | fun | `SplitMix64.nextDouble` | next · double · 双精度随机数 · 取高 · 尾数同宽 · SplitMix64 · universe | `[0, 1)` 的双精度随机数（取高 53 位，与 `Double` 的尾数同宽）。 |
| 440 | fun | `SplitMix64.nextInt` | next · int · 整数 · SplitMix64 · universe | `[boundMin, boundMaxExclusive)` 的整数。 |
| 469 | fun | `fnv1a64` | fnv1a64 · 位哈希 · universe | FNV-1a 64 位哈希：把字符串变成稳定的种子。 |
| 479 | val | `FNV_OFFSET_BASIS` | fnv · offset · basis · 位初始值 · 固定常数 · universe | FNV-1a 的 64 位初始值（固定常数）。 |
| 482 | val | `FNV_PRIME` | fnv · prime · 位乘数 · 固定常数 · universe | FNV-1a 的 64 位乘数（固定常数）。 |

### `PlanetLanding.kt`

`app/src/main/java/com/spacetraveler/universe/PlanetLanding.kt`

> 生成侧的行星（[Planet]）→ **本项目的天体尺度与降落视觉档**（唯一定义处）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | object | `PlanetLanding` | planet · landing · 本项目的天体尺度与降落视觉档 · 唯一定义处 · universe | 生成侧的行星（[Planet]）→ **本项目的天体尺度与降落视觉档**（唯一定义处）。 |
| 40 | fun | `PlanetLanding.surfaceKindOf` | surface · kind · 生成侧行星类型 · PlanetLanding · universe | 生成侧行星类型 → `surface` 包的表面类别。 |
| 52 | fun | `PlanetLanding.bodyScaleOf` | body · scale · 生成侧行星 · 天体尺度 · 唯一真值 · PlanetLanding · universe | 生成侧行星 → 天体尺度（`landing-and-terrain.md` §3 的唯一真值）。 |
| 65 | fun | `PlanetLanding.profileOf` | profile · 决定 · 低带半径 · 有没有位移 · 哪套着色器 · PlanetLanding · universe | 行星的降落视觉档：决定"最低带半径 / 有没有位移 / 用哪套着色器"。 |
| 77 | fun | `PlanetLanding.surfaceRadiusAuOf` | surface · radius · 最低带半径（AU） · 行星 · 低带半径 · 逼停 · 刷回 · 升档锁 · 代理 · PlanetLanding | 行星**最低带半径（AU）**：逼停 / 刷回 / 升档锁 / T1 代理 / T2 地平线共用的那一个数。 |

### `PlanetModel.kt`

`app/src/main/java/com/spacetraveler/universe/PlanetModel.kt`

> 行星：「半径 → 质量 → 表面重力」与「轨道 → 温度」的纯函数集合。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | object | `PlanetModel` | planet · model · 行星 · 半径 · 质量 · 表面重力 · 轨道 · 温度 · 纯函数集合 · universe | 行星：「半径 → 质量 → 表面重力」与「轨道 → 温度」的纯函数集合。 |
| 104 | fun | `PlanetModel.massEarthFromRadiusOrNull` | mass · earth · from · radius · null · 半径 · 质量 · 地球质量 · PlanetModel · universe | 半径 → 质量（地球质量）。 |
| 128 | fun | `PlanetModel.surfaceGravityG` | surface · gravity · 表面重力 · 单位 · 地球重力 · PlanetModel · universe | 表面重力，单位是"地球重力"。 |
| 147 | fun | `PlanetModel.equilibriumTemperatureK` | equilibrium · temperature · 行星平衡温度 · PlanetModel · universe | 行星平衡温度（K）。 |
| 167 | fun | `PlanetModel.snowLineAu` | snow · line · 雪线 · PlanetModel · universe | 雪线（AU）：`2.7 AU · √(L/L☉)`。 |
| 177 | fun | `PlanetModel.habitableZoneInnerAu` | habitable · zone · inner · 宜居带内边界 · PlanetModel · universe | 宜居带内边界（AU）：`0.95 · √(L/L☉)`。 |
| 187 | fun | `PlanetModel.habitableZoneOuterAu` | habitable · zone · outer · 宜居带外边界 · PlanetModel · universe | 宜居带外边界（AU）：`1.37 · √(L/L☉)`。 |
| 202 | fun | `PlanetModel.sampleGiantMassEarth` | sample · giant · mass · earth · 地球质量 · PlanetModel · universe | 抽一个气态巨行星的质量（地球质量）。 |
| 216 | class | `PlanetModel.MassRadiusSegment` | mass · radius · segment · 一段 · PlanetModel · universe | Chen & Kipping 的一段：`[0, maxRadiusEarth)` 内 `log R = C + S·l… |

### `PlanetOccurrence.kt`

`app/src/main/java/com/spacetraveler/universe/PlanetOccurrence.kt`

> 行星的**统计形状**：一个行星系里有几颗、各自的周期与半径是多少。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | object | `PlanetOccurrence` | planet · occurrence · 统计形状 · 行星 · universe | 行星的**统计形状**：一个行星系里有几颗、各自的周期与半径是多少。 |
| 88 | fun | `PlanetOccurrence.samplePlanetCount` | sample · planet · count · PlanetOccurrence · universe | 抽一个行星系的行星数量。 |
| 107 | fun | `PlanetOccurrence.samplePeriodDays` | sample · period · days · 抽一个轨道周期 · 数均匀 · PlanetOccurrence · universe | 抽一个轨道周期（日），对数均匀。 |
| 121 | fun | `PlanetOccurrence.sampleRadiusEarth` | sample · radius · earth · 抽一个行星半径 · 地球半径 · PlanetOccurrence · universe | 抽一个行星半径（地球半径）。 |
| 140 | fun | `PlanetOccurrence.kindOfRadiusEarth` | kind · radius · earth · 半径 · 类型 · PlanetOccurrence · universe | 半径 → 类型。 |
| 156 | fun | `PlanetOccurrence.albedoOfRadiusEarth` | albedo · radius · earth · 由半径档给出，不单独抽 · 反照率 · 不单独抽 · PlanetOccurrence · universe | 反照率，**由半径档给出，不单独抽**。 |

### `PlanetPhase.kt`

`app/src/main/java/com/spacetraveler/universe/PlanetPhase.kt`

> 行星圆面的**昼夜相位**（纯函数）：把"恒星从哪边照过来"算成圆面每个顶点的亮度系数。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | object | `PlanetPhase` | planet · phase · 昼夜相位 · 行星圆面 · 纯函数 · universe | 行星圆面的**昼夜相位**（纯函数）：把"恒星从哪边照过来"算成圆面每个顶点的亮度系数。 |
| 47 | fun | `PlanetPhase.brightnessAt` | brightness · 乘到天体基色 · PlanetPhase · universe | 圆面上某一点的亮度系数（0–1，乘到天体基色上）。 |
| 83 | fun | `PlanetPhase.illuminatedFraction` | illuminated · fraction · 满相 · 满月 · 纯背光 · 新月 · PlanetPhase · universe | 被恒星照亮的面积比例（0–1）：1 = 满相（"满月"），0 = 纯背光（"新月"）。 |

### `PortalMaterialProbe.kt`

`app/src/main/java/com/spacetraveler/universe/PortalMaterialProbe.kt`

> `PortalMaterial` 的可达性探针。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | fun | `probePortalMaterial` | probe · portal · material · 达性探针 · universe | `PortalMaterial` 的可达性探针。 |
| 42 | val | `TAG_PORTAL` | tag · portal · universe |  |

### `PortalShapeProbe.kt`

`app/src/main/java/com/spacetraveler/universe/PortalShapeProbe.kt`

> R1 探针：**`PortalComponent` 能不能挂在非凸（凹）的自定义 mesh 上**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 58 | fun | `addPortalShapeProbes` | add · portal · shape · probes · 探针 · 自定义 · universe | R1 探针：**`PortalComponent` 能不能挂在非凸（凹）的自定义 mesh 上**。 |
| 87 | class | `ProbePanelSpec` | probe · panel · spec · universe |  |
| 164 | fun | `createProbePortalComponent` | create · probe · portal · component · universe | 建一个探针窗面组件。 |
| 183 | fun | `scaledLShape` | scaled · shape · 单位 · 形放大到边长 · universe | 把单位 L 形放大到边长 [sideM]（米）并居中。 |
| 210 | fun | `buildPanelMesh` | build · panel · mesh · 二维轮廓三角化成 · 平面朝 · 单位米 · universe | 把二维轮廓三角化成 `MeshResource`（平面朝 +Z，单位米）。 |
| 246 | val | `PROBE_PORTAL_RED` | probe · portal · red · 探针窗面背景色 · 线性 · 洋红 · universe | 探针窗面背景色（线性 RGB，0..1）：洋红，房间里不会有这个颜色，便于像素判定。 |
| 247 | val | `PROBE_PORTAL_GREEN` | probe · portal · green · universe |  |
| 248 | val | `PROBE_PORTAL_BLUE` | probe · portal · blue · universe |  |
| 251 | val | `PROBE_PANEL_RADIUS_M` | probe · panel · radius · universe | 六边形对照组的外接圆半径（米）。 |
| 254 | val | `PROBE_PANEL_SIDE_M` | probe · panel · side · universe | L 形待测组的边长（米）。 |
| 263 | val | `PROBE_PANEL_GAP_M` | probe · panel · gap · universe | 两块面板中心到玩家正前方的横向偏移（米）。 |
| 266 | val | `PROBE_PORTAL_ROW_HEIGHT_M` | probe · portal · row · height · 面板中心高度 · 站立视线高度 · universe | 面板中心高度（米）：站立视线高度。 |
| 269 | val | `PROBE_ROW_SPACING_M` | probe · row · spacing · 已知可见 · 左侧 · 靠高度区分 · universe | 上下两块面板的高度偏移（米）：两块都放在**已知可见**的左侧，只靠高度区分。 |
| 272 | val | `PROBE_DISTANCE_M` | probe · distance · universe | 面板到玩家初始位置的距离（米）。 |
| 274 | val | `TAG_PORTAL_SHAPE_PROBE` | tag · portal · shape · probe · universe |  |

### `PortalWorldShareProbe.kt`

`app/src/main/java/com/spacetraveler/universe/PortalWorldShareProbe.kt`

> ADR-0017 的两个硬门槛探针：**一个世界能否被多个 Portal 引用**、**多岛窗面能否被正确遮罩**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 67 | val | `SHARE_LEFT_RED` | share · left · red · 左窗面颜色 · 线性 · 洋红 · universe | 左窗面颜色（线性 RGB）：洋红。 |
| 68 | val | `SHARE_LEFT_GREEN` | share · left · green · universe |  |
| 69 | val | `SHARE_LEFT_BLUE` | share · left · blue · universe |  |
| 72 | val | `SHARE_RIGHT_RED` | share · right · red · 右窗面颜色 · 线性 · 青绿 · universe | 右窗面颜色（线性 RGB）：青绿。 |
| 73 | val | `SHARE_RIGHT_GREEN` | share · right · green · universe |  |
| 74 | val | `SHARE_RIGHT_BLUE` | share · right · blue · universe |  |
| 77 | val | `SHARE_LEFT_SIDE_M` | share · left · side · 故意不同 · 左窗面边长 · 右窗面 · 两块 · universe | 左窗面边长（米）：与右窗面**故意不同**，用来在截图里区分"两块 Portal 各画各的"。 |
| 80 | val | `SHARE_RIGHT_SIDE_M` | share · right · side · 右窗面边长 · universe | 右窗面边长（米）：明显更小。 |
| 83 | val | `SHARE_PANEL_X_M` | share · panel · universe | 两块窗面的横向位置（米）：±0.30 ≈ ±14°，确保落在模拟器较小的 FOV 内。 |
| 86 | val | `SHARE_LEFT_Y_M` | share · left · 左窗面中心高度 · 站立视线略上方 · universe | 左窗面中心高度（米）：站立视线略上方。 |
| 89 | val | `SHARE_RIGHT_Y_M` | share · right · 右窗面中心高度 · 略下方 · 左窗面错开 · universe | 右窗面中心高度（米）：略下方，与左窗面错开，避免两块在投影上粘连。 |
| 92 | val | `SHARE_PANEL_Z_M` | share · panel · universe | 窗面到玩家初始位置的距离（米）。 |
| 95 | val | `SHARE_MARKER_DEPTH_M` | share · marker · depth · universe | 共享世界内白色标记方块距世界原点的深度（米）：要落在窗面轴线后方才会进窗。 |
| 98 | val | `SHARE_MARKER_SIDE_M` | share · marker · side · 像素判定到 · universe | 共享世界内白色标记边长（米）：小到不会盖满窗面，又能被像素判定到。 |
| 100 | val | `TAG_PORTAL_SHARE_PROBE` | tag · portal · share · probe · universe |  |
| 108 | fun | `addPortalShareWorldProbe` | add · portal · share · world · probe · 引用同一个世界实体 · 建探针 · 两块窗面 · universe | 建探针 A 的两块窗面，让它们**引用同一个世界实体**。 |
| 215 | class | `ShareWorldPanelSpec` | share · world · panel · spec · 探针 · 一块窗面规格 · universe | 探针 A 的一块窗面规格。 |
| 216 | val | `name` | name · universe |  |
| 217 | val | `xM` | universe |  |
| 218 | val | `yM` | universe |  |
| 219 | val | `sideM` | side · universe |  |
| 220 | val | `panelColor` | panel · color · universe |  |
| 226 | val | `DISJOINT_SIDE_M` | disjoint · side · 多岛方块边长 · universe | 多岛方块边长（米）。 |
| 229 | val | `DISJOINT_GAP_M` | disjoint · gap · 空隙 · universe | 两块方块之间的**空隙**（米）：这段在截图里必须是背景色（证明不是按外接矩形铺满）。 |
| 232 | val | `DISJOINT_CENTER_Y_M` | disjoint · center · 多岛窗面中心高度 · 避开探针 · 面板 · universe | 多岛窗面中心高度（米）：略低于视线，避开探针 A 与 2D 面板。 |
| 235 | val | `DISJOINT_Z_M` | disjoint · 面板 · universe | 多岛窗面到玩家距离（米）：比 2D 面板（≈1.5 m）更近，避免被它挡住。 |
| 238 | val | `DISJOINT_RED` | disjoint · red · 多岛窗面颜色 · 线性 · 橙色 · universe | 多岛窗面颜色（线性 RGB）：橙色，与 A 组两种颜色都不撞。 |
| 239 | val | `DISJOINT_GREEN` | disjoint · green · universe |  |
| 240 | val | `DISJOINT_BLUE` | disjoint · blue · universe |  |
| 249 | fun | `addPortalDisjointMaskProbe` | add · portal · disjoint · mask · probe · 一块 · 建探针 · universe | 建探针 B：**一块**窗面网格里放两个互不相连的方块。 |
| 298 | fun | `squareOutline` | square · outline · universe | 以原点为中心的方形轮廓。 |
| 317 | fun | `buildTwoIslandMesh` | build · two · island · mesh · 两个互不相连方块 · 建一个 · 平面网格 · 法线 · 单位米 · universe | 建一个**两个互不相连方块**的平面网格（法线 +Z，单位米）。 |

### `PortholeSpace.kt`

`app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 108 | class | `PortholeSpace` | porthole · space · 工厂 · 世界 · 星空球 · 星点 · 深空天体 · universe | 「窗外那个宇宙」的工厂：按窗的位置建一套 Portal 世界 + 星空球 + 星点 + 深空天体。 |
| 109 | val | `content` | content · universe |  |
| 110 | val | `texture` | texture · universe |  |
| 111 | val | `catalog` | catalog · universe |  |
| 112 | val | `deepSky` | deep · sky · universe |  |
| 113 | val | `skyRadiusM` | sky · radius · universe |  |
| 707 | class | `PortholeSpace.StarResources` | star · resources · PortholeSpace · universe | 中心天体三层需要的共享资源。 |
| 741 | fun | `PortholeSpace.setWorldDecorator` | set · world · decorator · 窗外侧的导航球 · 注册 · PortholeSpace · universe | 注册"宇宙世界的附加层"（组合根用它把**窗外侧的导航球**挂进每扇窗）。 |
| 774 | fun | `PortholeSpace.removeUniverseWorld` | remove · universe · world · PortholeSpace | 摘掉一扇窗的宇宙世界：把本类对它的全部引用一起丢掉。 |
| 820 | fun | `PortholeSpace.updateUniverseViewport` | update · universe · viewport · 窗面位姿 · 缩放 · 拖动 · PortholeSpace | 窗被改形状 / 缩放 / 拖动后，刷新这扇窗的**窗面位姿**。 |
| 842 | fun | `PortholeSpace.sharedSkySphereMesh` | shared · sky · sphere · mesh · 全场景共用 · 全场景共 · 天球球面网格 · PortholeSpace · universe | 取（必要时建立）**全场景共用**的天球球面网格。 |
| 877 | fun | `PortholeSpace.createUniverseWorld` | create · universe · world · PortholeSpace | 建一个宇宙世界并加进场景。 |
| 1002 | fun | `PortholeSpace.buildSharedUniverseWorld` | build · shared · universe · world · 全场景唯一 · 宇宙世界 · PortholeSpace | 建**全场景唯一**的宇宙世界（ADR-0017 §10 / Phase 3）。 |
| 1075 | fun | `PortholeSpace.attachSkyLayers` | attach · sky · layers · 星点 · 晕圈 · PortholeSpace · universe | 把星点 / 晕圈 / 深空三层挂到一个宇宙世界上（已挂的层跳过）。 |
| 1157 | fun | `PortholeSpace.pumpSkyLayers` | pump · sky · layers · 共用天空层网格 · 逐帧补建 · 扇窗剩 · 摊到多帧 · PortholeSpace · universe | 逐帧补建**共用天空层网格**（Phase 1.5：把第 1 扇窗剩下的 1 s 摊到多帧）。 |
| 1193 | fun | `PortholeSpace.buildSharedLayerMesh` | build · shared · layer · mesh · 共用网格 · 建出某一层 · 不建实体 · PortholeSpace · universe | 建出某一层的**共用网格**（不建实体）。 |
| 1221 | fun | `PortholeSpace.sharedLayerMesh` | shared · layer · mesh · 没建 · PortholeSpace · universe | 某一层当前握着的共用网格（`null` = 还没建）。 |
| 1239 | fun | `PortholeSpace.attachSkyCover` | attach · sky · cover · 背景切换闪光壳 · 失败返回 · PortholeSpace · universe | 给一扇窗挂上**背景切换闪光壳**（[SkyBackdropCover]），失败返回 null。 |
| 1290 | fun | `PortholeSpace.maintainSkyLayers` | maintain · sky · layers · 失败自愈 · 节流 · PortholeSpace · universe | 补建缺失的图层（**失败自愈**），按 [SKY_LAYER_REPAIR_INTERVAL_NANOS] 节流。 |
| 1320 | fun | `PortholeSpace.logLayerBuildFailure` | log · layer · build · failure · 日志节流 · PortholeSpace · universe | 记录一次图层建失败（日志节流）。 |
| 1338 | fun | `PortholeSpace.applySkyOrientation` | apply · sky · orientation · 飞行姿态的唯一入口 · PortholeSpace · universe | 设置整个天球的朝向（**飞行姿态的唯一入口**）。 |
| 1372 | fun | `PortholeSpace.followEye` | follow · eye · 眼睛 · 天球跟着 · 天球跟眼 · PortholeSpace · universe | 让天球跟着**眼睛**走（Stage A：天球跟眼）。 |
| 1416 | fun | `PortholeSpace.worldFullyDormant` | world · fully · dormant · 所有 · 个世界 · PortholeSpace · universe | 这个世界的**所有**窗是不是都在休眠档。 |
| 1427 | fun | `PortholeSpace.eyeWorldM` | eye · world · 坐标 · PortholeSpace · universe | 当前眼睛位置（米，Stage 坐标）；星体公告板与包住判据都用它。 |
| 1452 | fun | `PortholeSpace.setDormantWindows` | set · dormant · windows · 休眠档 · 标记哪些窗进入 · 视锥 · PortholeSpace · universe | 标记哪些窗进入**休眠档**（视锥 + R 度之外，见 `ADR-0017`）。 |
| 1476 | fun | `PortholeSpace.dormantWindowFlags` | dormant · window · flags · 顺序 · PortholeSpace · universe | 逐窗的休眠标记，顺序 = [starDustWindowFrames]（= [skyRigs] 的顺序）。 |
| 1487 | fun | `PortholeSpace.setPeripheralWindows` | set · peripheral · windows · 外周档 · 设置哪些窗处 · 周档 · PortholeSpace · universe | 设置哪些窗处于**外周档**（B 档）。 |
| 1509 | fun | `PortholeSpace.peripheralWindowFlags` | peripheral · window · flags · 顺序 · PortholeSpace · universe | 逐窗的外周标记，顺序 = [starDustWindowFrames]（= [skyRigs] 的顺序）。 |
| 1542 | fun | `PortholeSpace.setWorldContentTier` | set · world · content · tier · 世界级内容档 · 设置 · PortholeSpace · universe | 设置**世界级内容档**（[WorldContentTier]，ADR-0017 §6.5）。 |
| 1550 | fun | `PortholeSpace.worldContentTierOf` | world · content · tier · 调试读数 · PortholeSpace · universe | 当前世界级内容档（调试读数用）。 |
| 1559 | fun | `PortholeSpace.surfaceRasterStatsOf` | surface · raster · stats · 尾巴 · PortholeSpace · universe | 曲壳带光栅化的累计读数（`render gaze` 的尾巴）；不在 T2 带里时返回 `null`。 |
| 1576 | fun | `PortholeSpace.prepareLightStarPoints` | prepare · light · star · points · 轻量档星点网格 · 预建 · 注视分区 · PortholeSpace · universe | 预建**轻量档星点网格**（开「注视分区」时调用一次）。 |
| 1605 | fun | `PortholeSpace.applyWorldContentTier` | apply · world · content · tier · 落到星点 · 晕圈 · PortholeSpace · universe | 把 [worldContentTier] 与 [starCatalogSuppressed] 落到星点 / 晕圈 / … |
| 1661 | fun | `PortholeSpace.setSkyCoverOpacity` | set · sky · cover · opacity · PortholeSpace · universe | 设置背景切换闪光壳的不透明度（0–1）。 |
| 1686 | fun | `PortholeSpace.replaceSkyTexture` | replace · sky · texture · 换星空贴图 · 热切换 · PortholeSpace · universe | 换星空贴图（4K ⇄ 8K 热切换）。 |
| 1708 | fun | `PortholeSpace.setStarCatalogVisible` | set · star · catalog · visible · 星点 / 晕圈 · 按剖面开关 · 星点 · 晕圈 · 两层 · PortholeSpace | 按剖面开关**星点 / 晕圈**两层。 |
| 1735 | fun | `PortholeSpace.setDeepSkyVisible` | set · deep · sky · visible · 深空层 · 按剖面开关 · 程序化档关闭 · PortholeSpace · universe | 按剖面开关**深空层**（程序化档关闭）。 |
| 1764 | fun | `PortholeSpace.setDeepSkyBrightness` | set · deep · sky · brightness · PortholeSpace · universe | 设置深空层的亮度倍数（剖面切换时由组合根调）。 |
| 1799 | fun | `PortholeSpace.showVoidGalaxies` | show · void · galaxies · 团成员星系 · 换上虚空档 · 一个网格 · 一次 · PortholeSpace · universe | 换上虚空档的**团成员星系**（一个网格、一次 draw call）。 |
| 1842 | fun | `PortholeSpace.clearVoidGalaxies` | clear · void · galaxies · 隐藏虚空星系层 · PortholeSpace · universe | 隐藏虚空星系层（回到照片档时调）。 |
| 1867 | fun | `PortholeSpace.showSkyBodies` | show · sky · bodies · 天体 · 行星 · 星系 · 成员 · 清空 · PortholeSpace · universe | 换上"抵达的那个目标"的天体（行星系的主星 + 行星，或星系 / 星系团的核心 + 成员），或清空。 |
| 1904 | fun | `PortholeSpace.updateCruiseSkyBodies` | update · cruise · sky · bodies · 角径保真径向压缩 · T1 行星球面代理 · 系内超巡 · 行星球面代理 · PortholeSpace · universe | 系内超巡 / 近域每帧更新窗外天体：**角径保真径向压缩** + **T1 行星球面代理**。 |
| 2020 | fun | `PortholeSpace.updatePlanetSphereProxies` | update · planet · sphere · proxies · 半角 · 集合 · PortholeSpace · universe | 把半角 ≥ T0→T1 边界的行星升格为球面代理；返回已代理的 label 集合。 |
| 2229 | fun | `PortholeSpace.isPlanetInsideWindowGazeCone` | planet · inside · window · gaze · cone · 第 [rigIndex] 扇窗的注视锥 · 带回滞 · 短停留 · PortholeSpace · universe | 这颗行星是否落在**第 [rigIndex] 扇窗的注视锥**内（带回滞 + 最短停留）。 |
| 2242 | fun | `PortholeSpace.gazeKey` | gaze · key · 注视锥成员资格 · 行星 · 窗序号 · PortholeSpace · universe | 注视锥成员资格的 key：`行星 label@窗序号`（两个维度都必须进 key，否则多窗会互相覆盖）。 |
| 2253 | fun | `PortholeSpace.ensurePlanetProxyEntity` | ensure · planet · proxy · entity · 这一扇窗 · 保证 · 一扇窗 · PortholeSpace · universe | 保证**这一扇窗**有该行星的代理实体；细分换档时重建 * （`createWithMeshModel` 贵，只在 4… |
| 2281 | fun | `PortholeSpace.clearPlanetSphereProxies` | clear · planet · sphere · proxies · 不关网格缓存 · 一次进 · PortholeSpace · universe | 摘掉所有行星球面代理实体（不关网格缓存，下一次进 T1 还要用）。 |
| 2328 | fun | `PortholeSpace.showSurfaceView` | show · surface · view · T2 曲壳带 · 显示 · 刷新 · 曲壳带 · PortholeSpace · universe | 显示 / 刷新 **T2 曲壳带**：窗外是一整片地表，而不是一个球。 |
| 2446 | fun | `PortholeSpace.hideSurfaceView` | hide · surface · view · T2 曲壳带 · 退出 · 曲壳带 · 隐藏窗面四边形 · PortholeSpace · universe | 退出 **T2 曲壳带**：隐藏窗面四边形（保留贴图与材质，下一次进带不用重建）。 |
| 2460 | fun | `PortholeSpace.hasSurfaceView` | has · surface · view · 曲壳带 · PortholeSpace · universe | 窗外当前是否在画 T2 曲壳带（日志与调试用）。 |
| 2477 | fun | `PortholeSpace.surfaceShellHandoverDeg` | surface · shell · handover · deg · 角径保真 · 球面代理 · PortholeSpace · universe | T1 球面代理**角径保真**的上限（度），以及 T2 窗面贴图的接管阈值。 |
| 2490 | fun | `PortholeSpace.ensureSurfaceViewQuadMesh` | ensure · surface · view · quad · mesh · 窗面四边形网格 · PortholeSpace · universe | 取（必要时建）T2 窗面四边形网格。 |
| 2510 | fun | `PortholeSpace.ensureSurfaceWindowEntry` | ensure · surface · window · entry · 一扇窗建 · 窗面实体 · PortholeSpace · universe | 为一扇窗建 T2 窗面实体（已建则直接返回）。 |
| 2581 | fun | `PortholeSpace.windowPlaneDistanceM` | window · plane · distance · 窗平面 · 眼睛到 · 距离 · PortholeSpace · universe | 眼睛到**窗平面**的距离（米）。 |
| 2599 | fun | `PortholeSpace.arrivalRenderDistanceM` | arrival · render · distance · 眼睛 · 窗锚 · 天球半径 · 同式 · PortholeSpace · universe | 当前窗的到站渲染距（米）：眼睛 → 窗锚 + 天球半径，与 [showCenterBodySphere] 同式。 |
| 2616 | fun | `PortholeSpace.replaceBodyImpostorsWithoutDetachingStar` | replace · body · impostors · without · detaching · star · 替换天体 · 网格 · PortholeSpace · universe | 只替换天体 impostor 网格，**不** [detachStarLayer]。 |
| 2649 | fun | `PortholeSpace.showBodyImpostors` | show · body · impostors · 天体画成 · 四边形 · 实现 · 服务 · 小角径 · 情形 · PortholeSpace | 把天体画成 impostor 四边形（原 [showSkyBodies] 的实现，只服务"小角径"情形）。 |
| 2698 | fun | `PortholeSpace.describeFirstBody` | describe · first · body · 日志片段 · 首个天体 · 主星 · PortholeSpace · universe | 日志片段：首个天体（主星）的名字与视直径。 |
| 2738 | fun | `PortholeSpace.showCenterBodySphere` | show · center · body · sphere · 中心天体 · 行星系 · 心天体 · 画成真球 · 恒星 · 子星 | 把行星系**中心天体**画成真球（恒星 / 中子星 / 黑洞，大角径专用）。 |
| 2851 | fun | `PortholeSpace.ensureStarResources` | ensure · star · resources · 网格 · 贴图 · PortholeSpace · universe | 准备中心天体的共享资源（网格 + 贴图），已建过则直接复用。 |
| 2942 | fun | `PortholeSpace.detachStarLayer` | detach · star · layer · 换星体 · 退回 · PortholeSpace · universe | 摘掉所有窗上的星体三层（换星体 / 退回 impostor 时用）。 |
| 2961 | fun | `PortholeSpace.updateStarAnimation` | update · star · animation · 推进星体动画 · 位置朝向 · 自转 · 亮度脉动 · 抵达逼近 · PortholeSpace · universe | 推进星体动画（位置朝向 / 自转 / 亮度脉动 / 抵达逼近）。 |
| 2978 | fun | `PortholeSpace.beginStarApproach` | begin · star · approach · 星体摆到 · 起点 · PortholeSpace · universe | 把星体摆到"还很远"的起点：跃迁抵达前的状态。 |
| 2992 | fun | `PortholeSpace.setCenterBodyVisible` | set · center · body · visible · 显示 · 隐藏中心天体真球 · 跃迁窗口期隐藏 · PortholeSpace · universe | 显示/隐藏中心天体真球（跃迁窗口期隐藏，抵达时再亮）。 |
| 3004 | fun | `PortholeSpace.showWarpExitBeacon` | show · warp · exit · beacon · 新跃迁退出信标 · 正前方光斑 · PortholeSpace · universe | 更新跃迁退出信标（正前方光斑）。 |
| 3036 | fun | `PortholeSpace.clearWarpExitBeacon` | clear · warp · exit · beacon · 关掉跃迁信标 · PortholeSpace · universe | 关掉跃迁信标（抵达或空中退出时）。 |
| 3056 | fun | `PortholeSpace.showOrbitRings` | show · orbit · rings · 行星轨道线 · 黄色实线 · 刷新系 · 按天文尺度投影 · PortholeSpace · universe | 刷新系内**行星轨道线**（细**黄色实线**，按天文尺度投影，见 `navigation/SystemOrbitRi… |
| 3105 | fun | `PortholeSpace.clearOrbitRings` | clear · orbit · rings · 清空轨道环 · PortholeSpace · universe | 清空轨道环。 |
| 3124 | fun | `PortholeSpace.showEscapeRing` | show · escape · ring · 逃逸锥虚线圈 · 显示 · 刷新 · PortholeSpace · universe | 显示 / 刷新**逃逸锥虚线圈**（干扰范围内背对天体时允许升档的边界）。 |
| 3190 | fun | `PortholeSpace.clearEscapeRing` | clear · escape · ring · 收起逃逸圈 · PortholeSpace · universe | 收起逃逸圈（离开干扰范围时由组合根调用）。 |
| 3218 | fun | `PortholeSpace.showStarGlare` | show · star · glare · 中央恒星的眩光 · 显示 · 刷新 · PortholeSpace · universe | 显示 / 刷新**中央恒星的眩光**（视觉适应后的圆形平面光源）。 |
| 3281 | fun | `PortholeSpace.clearStarGlare` | clear · star · glare · 收起恒星眩光 · 恒星球 · PortholeSpace · universe | 收起恒星眩光（恒星已经近到能看清表面，交给 3D 恒星球）。 |
| 3295 | fun | `PortholeSpace.starGlareBrightnessOf` | star · glare · brightness · 眩光 · 亮度标量 · 三通道均值 · PortholeSpace · universe | 眩光的"亮度标量"（三通道均值）：只用于判断要不要重建网格。 |
| 3298 | fun | `PortholeSpace.attachStarGlareIfReady` | attach · star · glare · ready · PortholeSpace · universe | 把恒星眩光实体挂到一扇窗的天球根上。 |
| 3310 | fun | `PortholeSpace.attachWarpBeaconIfReady` | attach · warp · beacon · ready · PortholeSpace · universe | 把信标实体挂到一扇窗的天球根上（网格已就绪时）。 |
| 3322 | fun | `PortholeSpace.attachOrbitRingsIfReady` | attach · orbit · rings · ready · PortholeSpace · universe | 把轨道环实体挂到一扇窗的天球根上。 |
| 3344 | fun | `PortholeSpace.createAdditiveLineEntity` | create · additive · line · entity · 无贴图 · 建一份 · 加法线实体 · 轨道弧 · PortholeSpace · universe | 建一份**无贴图**的加法线实体（轨道弧 / 将来的导航辅助线用）。 |
| 3365 | fun | `PortholeSpace.attachEscapeRingIfReady` | attach · escape · ring · ready · PortholeSpace · universe | 把逃逸锥虚线圈挂到一扇窗的天球根上。 |
| 3382 | fun | `PortholeSpace.createAdditiveSkyEntity` | create · additive · sky · entity · PortholeSpace · universe | 创建一份与系统天体 impostor 同材质风格的加法实体。 |
| 3410 | fun | `PortholeSpace.startStarArrivalApproach` | start · star · arrival · approach · 动画 · PortholeSpace · universe | 退出跃迁时启动"目标天体由远及近"的动画。 |
| 3420 | fun | `PortholeSpace.hasStarLayer` | has · star · layer · PortholeSpace · universe | 窗外是否有星体层（抵达逼近演示与日志用；`false` = 没有可动的星体）。 |
| 3423 | fun | `PortholeSpace.starApproachProgress` | star · approach · progress · 远点 · 到站 · PortholeSpace · universe | 当前抵达逼近进度（0 = 远点、1 = 到站）；日志与单测用。 |
| 3431 | fun | `PortholeSpace.starApproachReadout` | star · approach · readout · 进度 · 距离 · 半角 · 光球局部位置 · PortholeSpace · universe | 抵达逼近状态的一行读数：进度 / 距离 / 半角 / 光球局部位置。 |
| 3450 | fun | `PortholeSpace.setStarApproachProgress` | set · star · approach · progress · PortholeSpace · universe | 把进度写到每一扇窗的星体层（新层创建时也会读到同一个值）。 |
| 3466 | fun | `PortholeSpace.advanceStarArrivalApproach` | advance · star · arrival · approach · 推进抵达逼近动画 · PortholeSpace · universe | 推进抵达逼近动画。 |
| 3486 | fun | `PortholeSpace.clearSkyBodies` | clear · sky · bodies · 清空天体层 · PortholeSpace · universe | 清空天体层（离开当前抵达的目标时）。 |
| 3519 | fun | `PortholeSpace.attachBodyImpostorIfReady` | attach · body · impostor · ready · PortholeSpace · universe | 给一扇窗挂上系统天体实体（网格还没建时直接返回）。 |
| 3570 | fun | `PortholeSpace.setEntityVisible` | set · entity · visible · PortholeSpace · universe | 改一个实体的可见性。 |
| 3585 | fun | `PortholeSpace.dispose` | dispose · 释放本类独占 · 资源 · 星点 · 晕圈 · 深空 · PortholeSpace · universe | 释放本类独占的 GPU 资源（星点 / 晕圈 / 深空 / 星尘四份共用网格）。 |
| 3680 | fun | `PortholeSpace.releaseStarResources` | release · star · resources · 缓存清空 · 重建 · PortholeSpace · universe | 关掉星体三层独占的网格与贴图，并把缓存清空（下次 [ensureStarResources] 会重建）。 |
| 3720 | fun | `PortholeSpace.applyDustField` | apply · dust · field · 几何按窗重烘，运动仍是全帧率 · 几何按窗重烘 · PortholeSpace · universe | 设置星尘层这一帧的摆位：**几何按窗重烘，运动仍是全帧率**。 |
| 3734 | fun | `PortholeSpace.applyDustIntensity` | apply · dust · intensity · PortholeSpace · universe | 把本帧亮度写进共享材质（变化小于阈值就不写）。 |
| 3756 | fun | `PortholeSpace.starDustWindowFrames` | star · dust · window · frames · 坐标 · 顺序 · PortholeSpace · universe | 每扇窗的尘埃坐标系（Stage 坐标），顺序 = [skyRigs] 的顺序，供组合根逐窗驱动模型。 |
| 3767 | fun | `PortholeSpace.hasStarDustGeometry` | has · star · dust · geometry · PortholeSpace · universe | 这扇窗的星尘几何是否已经建出来。 |
| 3786 | fun | `PortholeSpace.updateStarDust` | update · star · dust · 一扇窗 · 刷新 · 星尘几何 · 逐粒子重烘 · PortholeSpace · universe | 刷新**一扇窗**的星尘几何（逐粒子重烘，见 `navigation/StarDustField`）。 |
| 3812 | fun | `PortholeSpace.createStarDustLayer` | create · star · dust · layer · 建网格 · 挂一个实体 · PortholeSpace · universe | 第一次刷新时才真正给这扇窗建星尘层：建网格 + 挂一个实体。 |
| 3836 | fun | `PortholeSpace.attachStarDustIfReady` | attach · star · dust · ready · PortholeSpace · universe | 给一个宇宙世界挂上星尘实体（网格还没建时直接返回）。 |
| 3898 | fun | `PortholeSpace.placeStarDust` | place · star · dust · 轴向 · PortholeSpace · universe | 把一扇窗的星尘实体摆到位（P1：几何已是 Stage 轴向、相对窗心）。 |
| 3923 | fun | `PortholeSpace.starDustRenderProbe` | star · dust · render · probe · 渲染侧 · 调试 · 读回某扇窗星尘 · 真实状态 · 复现排查 · PortholeSpace | 调试：读回某扇窗星尘在**渲染侧**的真实状态（BUG-0055 复现排查用）。 |
| 3951 | fun | `PortholeSpace.onDustOrientationChanged` | dust · orientation · changed · 逐扇窗重新摆位 · PortholeSpace · universe | 逐扇窗重新摆位（坐标系或残余刚体运动变了都要走一遍）。 |
| 3969 | fun | `PortholeSpace.dustFrameOf` | dust · frame · PortholeSpace · universe | 一扇窗的尘埃坐标系。 |
| 4003 | fun | `PortholeSpace.applyRotation` | apply · rotation · PortholeSpace · universe | 把四元数写进实体变换（SDK 类型转换集中在这里）。 |
| 4008 | fun | `PortholeSpace.setEntityPosition` | set · entity · position · 位置写进实体变换 · PortholeSpace · universe | 把位置写进实体变换（SDK 类型转换集中在这里）。 |
| 4021 | fun | `PortholeSpace.addStarPoints` | add · star · points · 几何星点 · PortholeSpace · universe | 几何星点。 |
| 4068 | fun | `PortholeSpace.addStarHalos` | add · star · halos · 裙近似 · PortholeSpace · universe | 亮星的晕圈层（PSF 裙近似）。 |
| 4110 | fun | `PortholeSpace.addLightStarPoints` | add · light · star · points · 轻量档 · 星点层 · PortholeSpace · universe | 轻量档**星点层（4.0 等上限，约 500 颗；ADR-0017 §6.5）。 |
| 4148 | fun | `PortholeSpace.addDeepSky` | add · deep · sky · 深空天体层 · 星系 · 星云 · 星团 · 星系团 · PortholeSpace · universe | 深空天体层（星系 / 星云 / 星团 / 星系团）。 |
| 4187 | fun | `PortholeSpace.sharedStarPointMesh` | shared · star · point · mesh · PortholeSpace · universe | 取（必要时建）共用的星点网格。 |
| 4193 | fun | `PortholeSpace.sharedStarHaloMesh` | shared · star · halo · mesh · 同一套理由 · PortholeSpace · universe | 取（必要时建）共用的亮星晕圈网格；与 [sharedStarPointMesh] 同一套理由。 |
| 4204 | fun | `PortholeSpace.sharedStarPointLightMesh` | shared · star · point · light · mesh · 轻量档星点网格 · PortholeSpace · universe | 取（必要时建）**轻量档星点网格**（4.0 等上限，约 500 颗；ADR-0017 §6.5）。 |
| 4216 | fun | `PortholeSpace.sharedDeepSkyMesh` | shared · deep · sky · mesh · 理由同 · PortholeSpace · universe | 取（必要时建）共用的深空天体网格；理由同上，2000 多个天体不该每窗建一遍。 |
| 4230 | fun | `PortholeSpace.attachVoidGalaxiesIfReady` | attach · void · galaxies · ready · 虚空星系 · 实体 · PortholeSpace · universe | 给一扇窗挂上**虚空星系**实体（网格还没建时直接返回）。 |
| 4294 | class | `PortholeSpace.SkyRig` | sky · rig · 坐标 · PortholeSpace · universe | 一扇窗的尘埃坐标系（Stage 坐标），供组合根把飞船速度 / 角速度转到该窗的局部坐标里。 |
| 4511 | class | `PortholeSpace.SharedUniverseWorld` | shared · universe · world · 宇宙世界 · 世界级装配 · 全场景一个世界 · PortholeSpace | 一个**宇宙世界**的世界级装配（ADR-0017 §10 / Phase 3：全场景一个世界）。 |
| 4575 | class | `PlanetProxyMeshCache` | planet · proxy · mesh · cache · 跨窗共 · 资源 · universe | 行星球面代理网格缓存条目（跨窗共用 GPU 资源）。 |
| 4576 | val | `subdivision` | subdivision · universe |  |
| 4577 | val | `mesh` | mesh · universe |  |
| 4586 | class | `SurfaceWindowEntry` | surface · window · entry · 一扇窗 · universe | 一扇窗的 T2 曲壳带实体与它的贴图槽。 |
| 4588 | val | `entity` | entity · 窗面四边形实体 · 不随天球姿态旋转 · universe | 窗面四边形实体（挂在宇宙世界根下，不随天球姿态旋转）。 |
| 4590 | val | `slot` | slot · universe | 材质与当前贴图（每帧 / 每两帧换一次）。 |
| 4593 | val | `TAG_PORTHOLE_SPACE` | tag · porthole · space · universe |  |
| 4596 | val | `ESCAPE_RING_REBUILD_DOT` | escape · ring · rebuild · dot · 重建 · universe | 逃逸圈重建的轴向阈值：与上一帧轴向的内积低于它（约 0.25°）才重建。 |
| 4600 | val | `ESCAPE_RING_DASH_HALF_ANGLE_DEG` | escape · ring · dash · half · angle · deg · universe | 逃逸圈每个虚线段的小圆点半角（度）。 |
| 4603 | val | `STAR_GLARE_REBUILD_DOT` | star · glare · rebuild · dot · 重建 · universe | 恒星光斑重建的方向阈值：与上一帧方向的内积低于它（约 0.25°）才重建。 |
| 4611 | val | `STAR_GLARE_REBUILD_HALF_ANGLE_DEG` | star · glare · rebuild · half · angle · deg · universe | 恒星光斑重建的半角阈值（度）。 |
| 4614 | val | `STAR_GLARE_REBUILD_BRIGHTNESS` | star · glare · rebuild · brightness · universe | 恒星光斑重建的亮度阈值：三通道均值变化小于它就不重建。 |
| 4628 | class | `BodyLayerPresentation` | body · layer · presentation · 天体层 · 哪套混合 · 哪张贴图 · universe | 天体层的"用哪套混合 + 哪张贴图"，由 `PortholeSpace.bodyLayerPresentation` … |
| 4642 | fun | `resolveBodyLayerPresentation` | resolve · body · layer · presentation · universe | 解析天体层要用的策略与贴图，贴图创建失败时退化回加法圆面。 |
| 4653 | fun | `round2` | round2 · universe | 日志里保留两位小数（米）。 |
| 4666 | fun | `toSdkBlending` | sdk · blending · 单测 · 混合策略翻译成 · universe | 把（可单测的）混合策略翻译成 SDK 的 [BlendingMode]。 |
| 4681 | val | `SKY_LAYER_REPAIR_INTERVAL_NANOS` | sky · layer · repair · interval · nanos · 纳秒 · universe | 缺失图层补建的最小间隔（纳秒，0.5 s）。 |
| 4691 | class | `SharedSkyLayer` | shared · sky · layer · 共用天空层网格 · 三份 · 标识 · universe | 三份**共用天空层网格**的标识（2026-11-07 Phase 1.5）。 |
| 4704 | val | `FOLLOW_LOG_VERBOSE_LIMIT` | follow · log · verbose · limit · 抽样 · universe | 天球跟眼的日志前几次逐条打（之后按 [FOLLOW_LOG_EVERY] 抽样）。 |
| 4707 | val | `FOLLOW_LOG_EVERY` | follow · log · every · 次写入打一条 · universe | 天球跟眼日志的抽样间隔（每 N 次写入打一条）。 |
| 4716 | val | `COVER_OPACITY_STEP` | cover · opacity · step · universe | 闪光壳不透明度的最小写入步长。 |
| 4724 | val | `BRIGHTNESS_SCALE_STEP` | brightness · scale · step · 变化阈值 · 深空亮度倍数 · universe | 深空亮度倍数的**变化阈值**。 |
| 4727 | val | `FLOW_EPSILON` | flow · epsilon · 平方阈值 · universe | 判"流向为零"的平方阈值：低于它按静止处理（静止时流向没有意义）。 |
| 4730 | val | `DUST_INTENSITY_STEP` | dust · intensity · step · 成本 · universe | 写星尘材质基色的最小变化量：加法混合下人眼分辨不出更小的差，而每次写都有 IPC 成本。 |
| 4733 | val | `LAYER_FAILURE_VERBOSE_LIMIT` | layer · failure · verbose · limit · 超过后按 · 抽样 · universe | 图层建失败前几次逐条打日志（超过后按 [LAYER_FAILURE_SUMMARY_EVERY] 抽样）。 |
| 4745 | val | `SURFACE_VIEW_BASE_WIDTH_PX` | surface · view · base · width · 纹素 · universe | T2 窗面图像的基础宽度（纹素）。 |
| 4748 | val | `SURFACE_VIEW_MIN_HEIGHT_PX` | surface · view · min · height · 纹素 · universe | 窗面图像的宽度范围（纹素），按窗的宽高比反算高度时夹在这里。 |
| 4749 | val | `SURFACE_VIEW_MAX_HEIGHT_PX` | surface · view · max · height · universe |  |
| 4770 | val | `SURFACE_VIEW_MIN_INTERVAL_MS` | surface · view · min · interval · 最小时间间隔 · 毫秒 · universe | 两次窗面重烘之间的**最小时间间隔**（毫秒）。 |
| 4773 | val | `SURFACE_VIEW_MIN_INTERVAL_NANOS` | surface · view · min · interval · nanos · 纳秒形式 · 直接 · universe | [SURFACE_VIEW_MIN_INTERVAL_MS] 的纳秒形式（`System.nanoTime()` 直接… |
| 4785 | val | `SURFACE_VIEW_PERIPHERAL_INTERVAL_MS` | surface · view · peripheral · interval · 周窗 · 毫秒 · universe | 外周窗（B 档）**曲壳带窗面图像的最短刷新间隔（毫秒）。 |
| 4788 | val | `SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS` | surface · view · peripheral · interval · nanos · 纳秒形式 · universe | [SURFACE_VIEW_PERIPHERAL_INTERVAL_MS] 的纳秒形式。 |
| 4807 | val | `SURFACE_VIEW_PERIPHERAL_FRAME_GAP` | surface · view · peripheral · frame · gap · 隔帧下限 · 周窗曲壳带 · universe | 外周窗曲壳带的**隔帧下限**：两次光栅化之间至少隔 2 帧（= 最多每两帧画一次）。 |
| 4810 | class | `SurfaceRasterDecision` | surface · raster · decision · 三档落点 · universe | 一扇窗在这一轮刷新里的曲壳带决策（ADR-0017 §6.5 的 A / B / C 三档落点）。 |
| 4847 | fun | `surfaceRasterDecision` | surface · raster · decision · universe | 判定一扇窗这一轮要不要重烘曲壳带窗面。 |
| 4867 | val | `LAYER_FAILURE_SUMMARY_EVERY` | layer · failure · summary · every · 次打一条 · universe | 图层建失败日志的抽样间隔（每 N 次打一条）。 |
| 4886 | val | `SPHERE_STAR_MIN_HALF_ANGLE_DEG` | sphere · star · min · half · angle · deg · 主星改画 · 真球 · 日冕 · 半角阈值 | 主星改画"真球 + 日冕"的半角阈值（度）。 |
| 4892 | val | `NANOS_TO_SECONDS` | nanos · seconds · 纳秒 · 注视锥 · 短停留 · 秒表达 · 人眼可分辨量级 · universe | 纳秒 → 秒（`1e-9`）：注视锥的"最短停留"以秒表达（人眼可分辨量级）， * 而帧循环里的单调时钟是 `Syst… |
| 4906 | val | `SKY_BODY_DEPTH_FRACTION` | sky · body · depth · fraction · universe | 天体球心最远能放到天球壳的多少比例。 |
| 4914 | val | `STAR_ARRIVAL_APPROACH_SECONDS` | star · arrival · approach · seconds · universe | 抵达逼近动画的时长（秒）。 |
| 4927 | val | `APPROACH_MAX_START_DISTANCE_M` | approach · max · start · distance · 起点距离上限 · 抵达逼近 · 远平面预算下限 · universe | 抵达逼近的**起点距离上限**（米）：远平面预算下限，不是天文事实。 |
| 4936 | val | `STAR_DEFAULT_SEED` | star · default · seed · universe | 星体表面的默认种子。 |
| 4947 | fun | `starSeedOf` | star · seed · universe | 由天体名派生星体表面种子。 |
| 4959 | fun | `closeQuietly` | close · quietly · 关掉一个 · 网格资源 · universe | 关掉一个 GPU 网格资源，失败只记日志。 |
| 4970 | val | `NANOS_PER_MILLISECOND` | nanos · per · millisecond · 纳秒 · universe | 纳秒 → 毫秒的除数。 |

### `PortholeSpec.kt`

`app/src/main/java/com/spacetraveler/universe/PortholeSpec.kt`

> 舷窗的**名义规格**（米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | val | `WINDOW_WIDTH_M` | window · width · 名义窗宽 · universe | 名义窗宽（米）。 |
| 23 | val | `WINDOW_HEIGHT_M` | window · height · 名义窗高 · universe | 名义窗高（米）。 |
| 31 | val | `WINDOW_SILL_HEIGHT_M` | window · sill · height · 窗台高 · universe | 窗台高（米）：名义窗框下沿离地高度。 |
| 47 | val | `PORTHOLE_SKY_RADIUS_M` | porthole · sky · radius · universe | 舷窗内的星空球半径（米）。 |

### `ProceduralUniverse.kt`

`app/src/main/java/com/spacetraveler/universe/ProceduralUniverse.kt`

> 语义宇宙的**骨架**：用真实星表锚点 + 确定性程序化生成，把三层层级铺出来。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | object | `ProceduralUniverse` | procedural · universe · 骨架 · 语义宇宙 · 真实星表锚点 · 确定性程序化生成 | 语义宇宙的**骨架**：用真实星表锚点 + 确定性程序化生成，把三层层级铺出来。 |
| 68 | fun | `ProceduralUniverse.clusterTargets` | cluster · targets · 带距离的星系团 · 深空星表里挑出 · ProceduralUniverse · universe | 从深空星表里挑出**带距离的星系团**，作为真实锚点。 |
| 94 | fun | `ProceduralUniverse.galaxiesOf` | galaxies · 展开一个星系团 · ProceduralUniverse · universe | 展开一个星系团：生成它的成员星系。 |
| 118 | fun | `ProceduralUniverse.systemsOf` | systems · 展开一个星系 · ProceduralUniverse · universe | 展开一个星系：生成它的恒星系。 |
| 145 | fun | `ProceduralUniverse.expand` | expand · 全量展开成 · 平铺列表 · 星系团 · 星系 · 恒星系 · ProceduralUniverse · universe | 全量展开成"所有可跃迁目标"的平铺列表（星系团 + 星系 + 恒星系）。 |
| 170 | fun | `ProceduralUniverse.planetarySystemOf` | planetary · system · 由系统 · 确定性 · ProceduralUniverse · universe | 由系统 id 取它的行星系（确定性）。 |
| 184 | fun | `ProceduralUniverse.planetarySystemOf` | planetary · system · ProceduralUniverse · universe | 由跃迁目标取它的行星系。 |
| 202 | fun | `ProceduralUniverse.bodiesOf` | bodies · 系统里 · 主星 · 行星按半长轴升序 · ProceduralUniverse · universe | 系统里"看得见的东西"：主星在前，行星按半长轴升序在后。 |
| 241 | fun | `ProceduralUniverse.offsetDirection` | offset · direction · ProceduralUniverse · universe | 在 [center] 周围的一个圆锥内取一个方向。 |
| 263 | fun | `ProceduralUniverse.clusterIdOf` | cluster · ProceduralUniverse · universe | 星系团的稳定 id：`cluster:Abell 1656`。 |
| 291 | class | `BodySummary` | body · summary · 扁平视图 · universe | "一个看得见的天体"的扁平视图：主星或行星，单位统一成地球单位。 |
| 292 | val | `name` | name · universe |  |
| 293 | val | `kindLabel` | kind · label · universe |  |
| 294 | val | `radiusEarth` | radius · earth · universe |  |
| 295 | val | `massEarth` | mass · earth · universe |  |
| 296 | val | `equilibriumTemperatureK` | equilibrium · temperature · universe |  |
| 297 | val | `semiMajorAxisAu` | semi · major · axis · universe |  |

### `ResourcePoolProbe.kt`

`app/src/main/java/com/spacetraveler/universe/ResourcePoolProbe.kt`

> R5 探针：**空间渲染资源池的容量、`close()` 是否归还、以及它会不会自愈**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 61 | fun | `runResourcePoolProbe` | run · resource · pool · probe · 探针 · universe | R5 探针：**空间渲染资源池的容量、`close()` 是否归还、以及它会不会自愈**。 |
| 102 | class | `FillResult` | fill · result · 一次 · 填满 · universe | 一次"填满"的结果。 |
| 104 | val | `held` | held · 尚未关闭 · 成功建出 · 贴图 · universe | 成功建出、且**尚未关闭**的贴图（调用方负责 close）。 |
| 105 | val | `failureMessage` | failure · message · universe |  |
| 116 | fun | `fillUntilFailure` | fill · until · failure · universe | 反复建贴图直到失败或到上限。 |
| 147 | fun | `runMeshPoolProbe` | run · mesh · pool · probe · 同一套 · 关闭 · 量法 · universe | 网格资源是否也受同一个池子约束（同一套"占用 → 关闭"的量法）。 |
| 165 | val | `TAG_POOL_PROBE` | tag · pool · probe · universe |  |
| 173 | val | `PROBE_TEXTURE_MEGABYTES` | probe · texture · megabytes · universe | 单张探针贴图的名义大小（MB）。 |
| 176 | val | `MAX_TEXTURES_PER_PHASE` | max · textures · per · phase · universe | 每阶段尝试上限。 |
| 179 | val | `CLOSE_SETTLE_MILLIS` | close · settle · millis · universe | 关闭之后等多久再填。 |
| 182 | val | `CLOSE_RETURN_RATIO` | close · return · ratio · 判定 · 比例阈值 · 算归 · universe | `close()` 判定"归还了"的比例阈值：B 段能填回 A 段的 80% 就算归还。 |
| 185 | val | `SETTLE_SECONDS` | settle · seconds · universe | 测量前先等多少秒（等上一个进程的资源被异步回收）。 |
| 188 | val | `MESH_BATCH` | mesh · batch · universe | 网格段每轮批量个数。 |
| 191 | val | `PROBE_SPHERE_RADIUS_M` | probe · sphere · radius · 探针球半径 · universe | 探针球半径（米）。 |

### `SkyBackdropCover.kt`

`app/src/main/java/com/spacetraveler/universe/SkyBackdropCover.kt`

> 背景切换用的**闪光壳**：一层盖满整个窗外视野的加法球壳。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 48 | class | `SkyBackdropCover` | sky · backdrop · cover · 闪光壳 · 背景切换 · universe | 背景切换用的**闪光壳**：一层盖满整个窗外视野的加法球壳。 |
| 49 | val | `entity` | entity · universe |  |
| 50 | val | `material` | material · universe |  |
| 65 | fun | `SkyBackdropCover.setOpacity` | set · opacity · 设置不透明度 · SkyBackdropCover · universe | 设置不透明度。 |
| 92 | fun | `createSkyCoverMesh` | create · sky · cover · mesh · 共享球网格 · 建一层闪光壳 · universe | 建一层闪光壳的**共享球网格**（所有窗共用一份）。 |
| 101 | fun | `createSkyCoverEntity` | create · sky · cover · entity · 每扇窗一个 · 建一个闪光壳实体 · universe | 建一个闪光壳实体（**每扇窗一个**，材质不能共用：不透明度是材质上的属性）。 |
| 132 | val | `SKY_COVER_RADIUS_SHARE` | sky · cover · radius · share · universe | 闪光壳半径占星空球半径的比例。 |
| 140 | fun | `skyCoverRadiusM` | sky · cover · radius · 球壳半径 · universe | 球壳半径（米）。 |
| 149 | val | `COVER_VISIBLE_EPSILON` | cover · visible · epsilon · 不可见 · universe | 不透明度小于这个值就当"不可见"。 |
| 151 | val | `TAG_SKY_COVER` | tag · sky · cover · universe |  |

### `SkyBackdropTransition.kt`

`app/src/main/java/com/spacetraveler/universe/SkyBackdropTransition.kt`

> 天空背景「换剖面」的**五态切换机**（纯逻辑，无 SDK 依赖，可单测）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | class | `SkyBackdropTransition` | sky · backdrop · transition · 五态切换机 · 天空背景 · 换剖面 · 纯逻辑 · 依赖 · 单测 · universe | 天空背景「换剖面」的**五态切换机**（纯逻辑，无 SDK 依赖，可单测）。 |
| 71 | fun | `SkyBackdropTransition.request` | request · 请求一次背景切换 · 起步 · SkyBackdropTransition · universe | 请求一次背景切换：从 [SkyBackdropPhase.IDLE] 起步，把壳抬起来。 |
| 89 | fun | `SkyBackdropTransition.cancel` | cancel · 主动中止本次切换 · SkyBackdropTransition · universe | 主动中止本次切换（舞台被拆掉、或调用方发现请求已失效）。 |
| 110 | fun | `SkyBackdropTransition.tick` | tick · 推进一帧 · SkyBackdropTransition · universe | 推进一帧。 |
| 189 | class | `SkyBackdropTick` | sky · backdrop · tick · universe | 切换机一帧的结果。 |
| 190 | val | `phase` | phase · universe |  |
| 191 | val | `coverOpacity` | cover · opacity · universe |  |
| 192 | val | `swapNow` | swap · now · universe |  |
| 193 | val | `abandoned` | abandoned · universe |  |
| 197 | class | `SkyBackdropPhase` | sky · backdrop · phase · universe | 切换机可持续的四个阶段（`Swap` 是瞬时事件，见 [SkyBackdropTick.swapNow]）。 |
| 217 | val | `COVER_RISE_SECONDS` | cover · rise · seconds · 闪光壳上升沿 · universe | 闪光壳上升沿（秒）。 |
| 225 | val | `COVER_FALL_SECONDS` | cover · fall · seconds · 闪光壳下降沿 · universe | 闪光壳下降沿（秒）。 |
| 233 | val | `WAIT_ASSETS_TIMEOUT_SECONDS` | wait · assets · timeout · seconds · universe | 等新资产的最长秒数。 |
| 241 | val | `MAX_TRANSITIONS_PER_TICK` | max · transitions · per · tick · 一次 · universe | 一次 [SkyBackdropTransition.tick] 内最多走几次瞬时转移。 |

### `SkyBody.kt`

`app/src/main/java/com/spacetraveler/universe/SkyBody.kt`

> 天空里一个**几何天体**（恒星 / 致密中心天体 / 行星 / 星系）：方向 + 角半径 + 颜色 + 类型。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | class | `SkyBody` | sky · body · 几何天体 · 天空里一个 · 恒星 · 致密中心天体 · 行星 · 星系 · 方向 · 角半径 | 天空里一个**几何天体**（恒星 / 致密中心天体 / 行星 / 星系）：方向 + 角半径 + 颜色 + 类型。 |
| 42 | val | `direction` | direction · universe |  |
| 43 | val | `halfAngleDegrees` | half · angle · degrees · universe |  |
| 44 | val | `red` | red · universe |  |
| 45 | val | `green` | green · universe |  |
| 46 | val | `blue` | blue · universe |  |
| 47 | val | `kind` | kind · universe |  |
| 48 | val | `label` | label · universe |  |
| 49 | val | `sunDirectionStage` | sun · direction · stage · universe |  |
| 61 | fun | `SkyBody.angularSeparationDegrees` | angular · separation · degrees · 调试 · 单位度 · SkyBody · universe | 两个天体是否几乎在同一条视线上（调试 / 去重判断用，单位度）。 |
| 79 | class | `SkyBodyKind` | sky · body · kind · 类型 · universe | 一个 [SkyBody] 的类型。 |
| 119 | fun | `centerKindToSkyBodyKind` | center · kind · sky · body · universe | 行星系中心天体的类型 → 窗外要画的类型。 |

### `SkyEyeAnchor.kt`

`app/src/main/java/com/spacetraveler/universe/SkyEyeAnchor.kt`

> 天球「跟死眼位」策略：球心每帧钉在眼睛上（只平移、不旋转）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | object | `SkyEyeAnchor` | sky · eye · anchor · 天球 · 跟死眼位 · 策略 · 平移 · 不旋转 · universe | 天球「跟死眼位」策略：球心每帧钉在眼睛上（只平移、不旋转）。 |
| 45 | fun | `SkyEyeAnchor.snap` | snap · 规范化眼位 · 非有限值压成 · 避免 · 写进 · 整颗天球永久消失 · SkyEyeAnchor · universe | 规范化眼位：非有限值压成 0，避免 NaN 写进 Transform 后整颗天球永久消失。 |
| 58 | fun | `SkyEyeAnchor.needsMove` | needs · move · SkyEyeAnchor · universe | 球心是否需要重新写一次。 |
| 73 | fun | `SkyEyeAnchor.encloses` | encloses · SkyEyeAnchor · universe | 眼睛是否被球安全地包住。 |
| 78 | fun | `SkyEyeAnchor.finiteOrZero` | finite · zero · SkyEyeAnchor · universe |  |

### `SkyFrameGeometry.kt`

`app/src/main/java/com/spacetraveler/universe/SkyFrameGeometry.kt`

> 「天球坐标 → Stage 坐标」的**唯一换算处**：天体摆位与 T2 窗面投影都走这里。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 40 | object | `SkyFrameGeometry` | sky · frame · geometry · 唯一换算处 · 天球坐标 · 坐标 · 天体摆位 · universe | 「天球坐标 → Stage 坐标」的**唯一换算处**：天体摆位与 T2 窗面投影都走这里。 |
| 49 | fun | `SkyFrameGeometry.stageDirection` | stage · direction · 天球方向 · 单位方向 · SkyFrameGeometry · universe | 天球方向 → Stage 单位方向。 |
| 62 | fun | `SkyFrameGeometry.localPositionM` | local · position · 天体 · 天球根局部坐标 · SkyFrameGeometry · universe | 天体在「天球根局部坐标」里的位置（米）。 |
| 81 | fun | `SkyFrameGeometry.skyFrameViewport` | sky · frame · viewport · 天球坐标 · 换到 · 窗面投影 · SkyFrameGeometry · universe | 把一扇窗的位姿从 Stage 换到**天球坐标**（T2 窗面投影用）。 |
| 100 | fun | `SkyFrameGeometry.rotate` | rotate · 双精度 · 四元数旋转一个 · 向量 · SkyFrameGeometry · universe | 用四元数旋转一个**双精度**向量（`q · v · q⁻¹`）。 |

### `SkyLayerDrawStyle.kt`

`app/src/main/java/com/spacetraveler/universe/SkyLayerDrawStyle.kt`

> 一个星空图层该用哪种混合方式（**与平台无关**，可在 JVM 单测里断言）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `SkyLayerBlending` | sky · layer · blending · 与平台无关 · 平台无关 · 单测里断言 · universe | 一个星空图层该用哪种混合方式（**与平台无关**，可在 JVM 单测里断言）。 |
| 65 | class | `SkyLayerDrawStyle` | sky · layer · draw · style · universe | 一个星空图层的绘制策略。 |
| 66 | val | `blending` | blending · universe |  |
| 67 | val | `depthWrite` | depth · write · universe |  |
| 68 | val | `reason` | reason · universe |  |
| 78 | val | `SKY_BACKGROUND_DRAW_STYLE` | sky · background · draw · style · 背景银河带球 · 窗外宇宙 · 绘制策略 · universe | 窗外宇宙**背景银河带球**的绘制策略。 |
| 91 | val | `SKY_ADDITIVE_DRAW_STYLE` | sky · additive · draw · style · 星点 · 晕圈 · 深空 · universe | 星点 / 晕圈 / 深空 / 星尘四层的绘制策略。 |
| 124 | val | `BODY_SOLID_DRAW_STYLE` | body · solid · draw · style · 系统天体 · 恒星圆面 · 行星圆面 · 绘制策略 · universe | 系统天体**（恒星圆面 / 行星圆面）的绘制策略。 |

### `SkyLayerRadii.kt`

`app/src/main/java/com/spacetraveler/universe/SkyLayerRadii.kt`

> 一座窗外宇宙里，各图层所在的**球半径**（相对背景银河带球）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | object | `SkyLayerRadii` | sky · layer · radii · 球半径 · 一座窗外宇宙里 · universe | 一座窗外宇宙里，各图层所在的**球半径**（相对背景银河带球）。 |
| 62 | fun | `SkyLayerRadii.starPointRadiusM` | star · point · radius · 星点球半径 · SkyLayerRadii · universe | 星点球半径（米）。 |
| 70 | fun | `SkyLayerRadii.haloRadiusM` | halo · radius · 晕圈球半径 · SkyLayerRadii · universe | 晕圈球半径（米）。 |
| 78 | fun | `SkyLayerRadii.deepSkyRadiusM` | deep · sky · radius · 深空天体球半径 · SkyLayerRadii · universe | 深空天体球半径（米）。 |
| 86 | fun | `SkyLayerRadii.bodyImpostorRadiusM` | body · impostor · radius · 系统天体 · 恒星 · 行星 · 球半径 · SkyLayerRadii · universe | 系统天体（恒星 + 行星）球半径（米）。 |

### `SkyPanoramaQuality.kt`

`app/src/main/java/com/spacetraveler/universe/SkyPanoramaQuality.kt`

> 星空全景贴图的质量档（2K / 4K / 8K）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `SkyPanoramaQuality` | sky · panorama · quality · universe | 星空全景贴图的质量档（2K / 4K / 8K）。 |
| 26 | val | `title` | title · universe |  |
| 27 | val | `assetPath` | asset · path · universe |  |
| 28 | val | `widthPixels` | width · pixels · universe |  |
| 29 | val | `detail` | detail · universe |  |
| 30 | val | `emulatorSafe` | emulator · safe · universe |  |
| 102 | fun | `fromStoredName` | from · stored · name · 读偏好设置 · universe | 按枚举名还原（读偏好设置用）。 |
| 120 | val | `FALLBACK_SKY_QUALITY` | fallback · sky · quality · 档位 · universe | 贴图注册失败时的兜底**档位**。 |

### `SkySpherical.kt`

`app/src/main/java/com/spacetraveler/universe/SkySpherical.kt`

> 天球排布的**球面小工具**：切平面基、偏离中心的方向、按序号等分的角距与方位角。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | class | `SkyTangentBasis` | sky · tangent · basis · universe | 天球方向的一组切向量。 |
| 42 | fun | `tangentBasisOf` | tangent · basis · universe | 由中心方向构造切平面基。 |
| 61 | fun | `offsetDirectionOf` | offset · direction · 心方向出发 · 绕方位角 · 方向 · universe | 从中心方向出发，偏 [offsetDegrees]、绕方位角 [azimuthDegrees] 的方向。 |
| 84 | fun | `evenlySpacedOffsetDegrees` | evenly · spaced · offset · degrees · 等分 · 按序号 · 角距 · universe | 按序号**等分**落在 `[innermostDegrees, outermostDegrees]` 上的角距（度）。 |
| 107 | fun | `evenlySpacedAzimuthDegrees` | evenly · spaced · azimuth · degrees · 均匀分布 · 按序号 · universe | 按序号**均匀分布**再加一个固定抖动的方位角（度，0–360）。 |

### `SolarSystem.kt`

`app/src/main/java/com/spacetraveler/universe/SolarSystem.kt`

> 太阳系预设**：手写的 [`PlanetarySystem`]，作为行星系内导航系统的样本。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 32 | object | `SolarSystem` | solar · system · 太阳系预设 · 手写 · universe | 太阳系预设**：手写的 [`PlanetarySystem`]，作为行星系内导航系统的样本。 |
| 67 | fun | `SolarSystem.planetNamed` | planet · named · 按名字找一颗行星 · 找不到返回 · 类判定 · SolarSystem · universe | 按名字找一颗行星；找不到返回 `null`（用于"锁定的是不是地球"这类判定）。 |
| 69 | fun | `SolarSystem.build` | build · SolarSystem · universe |  |
| 90 | class | `SolarSystem.PlanetSeed` | planet · seed · 输入量 · 一颗行星 · 写观测值 · SolarSystem · universe | 一颗行星的**输入量**（只写观测值，派生量不写在这里）。 |
| 105 | fun | `PlanetSeed.toPlanet` | planet · 摊成 · 派生量全部走 · PlanetSeed · universe | 摊成 [Planet]：派生量全部走 `PlanetModel`，与生成系统同一套公式。 |

### `StarCatalog.kt`

`app/src/main/java/com/spacetraveler/universe/StarCatalog.kt`

> 星表里的一颗恒星。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `CatalogStar` | catalog · star · universe | 星表里的一颗恒星。 |
| 20 | val | `rightAscensionHours` | right · ascension · hours · universe |  |
| 21 | val | `declinationDegrees` | declination · degrees · universe |  |
| 22 | val | `magnitude` | magnitude · universe |  |
| 23 | val | `colorIndex` | color · index · universe |  |
| 24 | val | `distanceParsecs` | distance · parsecs · universe |  |
| 25 | val | `spectralType` | spectral · type · universe |  |
| 34 | class | `SpectralType` | spectral · type · 光谱型 · 画星点 · universe | 光谱型（只有"画星点"用得上的两维）。 |
| 35 | val | `stellarClass` | stellar · class · universe |  |
| 36 | val | `luminosity` | luminosity · universe |  |
| 40 | class | `StellarClass` | stellar · class · 光谱类 · universe | 光谱类（O 最热、M 最冷）。 |
| 56 | fun | `fromCode` | from · code · 光谱类序号 · 光度级序号 · universe | 从编码值还原光谱型：`光谱类序号 × 6 + 光度级序号`。 |
| 68 | class | `LuminosityClass` | luminosity · class · 光度级 · 超巨星 · 主序 · universe | 光度级（Yerkes）：I 超巨星 → V 主序。 |
| 76 | class | `StarCatalog` | star · catalog · universe | 星表的运行时容器。 |
| 77 | val | `stars` | stars · universe |  |
| 79 | val | `source` | source · universe | 来源标识，写进日志便于确认加载的是哪份数据。 |
| 106 | fun | `load` | load · 读星表 · universe | 从 assets 读星表。 |
| 121 | fun | `parse` | parse · 解析星表字节 · universe | 解析星表字节。 |
| 182 | fun | `toHex` | hex · universe |  |
| 184 | val | `TAG_STAR_CATALOG` | tag · star · catalog · universe |  |

### `StarColor.kt`

`app/src/main/java/com/spacetraveler/universe/StarColor.kt`

> 恒星颜色的**物理链路**：普朗克黑体谱 × CIE 1931 配色函数 → sRGB。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 49 | fun | `blackbodySrgb` | blackbody · srgb · 物理链路 · 恒星颜色 · 普朗克黑体谱 · 配色函数 · universe | 恒星颜色的**物理链路**：普朗克黑体谱 × CIE 1931 配色函数 → sRGB。 |
| 70 | fun | `blackbodyXyz` | blackbody · xyz · 三刺激值 · universe | 某色温的线性 CIE XYZ 三刺激值。 |
| 95 | fun | `planckRelativeRadiance` | planck · relative · radiance · 取色度 · universe | 普朗克黑体谱的相对值（只取色度，常数因子不影响结果）。 |
| 103 | fun | `cieXBar` | cie · bar · 多瓣高斯拟合 · universe | CIE 1931 `x̄(λ)`：Wyman/Sloan/Shirley 2013 的多瓣高斯拟合。 |
| 109 | fun | `cieYBar` | cie · bar · universe | CIE 1931 `ȳ(λ)`：同上的拟合。 |
| 114 | fun | `cieZBar` | cie · bar · universe | CIE 1931 `z̄(λ)`：同上的拟合。 |
| 123 | fun | `gaussianLobe` | gaussian · lobe · 心左侧 · 右侧 · universe | 非对称高斯瓣：中心左侧用 `sigmaLow`、右侧用 `sigmaHigh`。 |
| 135 | fun | `computeBlackbodySrgb` | compute · blackbody · srgb · 完成 · 线性 · 归一化 · universe | 完成 XYZ → 线性 sRGB → 归一化 → sRGB 编码的全过程。 |
| 150 | fun | `xyzToEncodedSrgb` | xyz · encoded · srgb · 三刺激值 · 归一化 · 显示编码 · universe | XYZ 三刺激值 → 归一化的 sRGB（显示编码）。 |
| 172 | fun | `srgbEncode` | srgb · encode · 线性分量 · 编码值 · 传输曲线 · universe | 线性分量 → sRGB 编码值（IEC 61966-2-1 传输曲线）。 |
| 182 | val | `srgbCache` | srgb · cache · 色温缓存 · 桶号 · 编码 · universe | 色温缓存：桶号 → 编码后的 RGB。 |
| 185 | val | `CACHE_BUCKET_KELVIN` | cache · bucket · kelvin · 缓存分桶宽度 · 开尔文 · 色差远低 · 肉眼看不出 · universe | 缓存分桶宽度（开尔文）：50 K 内色差远低于 1/255，肉眼看不出。 |
| 188 | val | `MIN_BLACKBODY_KELVIN` | min · blackbody · kelvin · 色温下限 · 避免 · 过小导致数值病态 · universe | 色温下限（K）：低于此值的恒星不存在，避免 λT 过小导致数值病态。 |
| 191 | val | `MAX_BLACKBODY_KELVIN` | max · blackbody · kelvin · 色温上限 · 型星约 · universe | 色温上限（K）：已知最热的 O 型星约 5 万 K，取 4 万已覆盖全部星表值。 |
| 194 | val | `WAVELENGTH_START_NM` | wavelength · start · 积分起点 · 纳米 · 配色函数 · universe | 积分起点（纳米）：CIE 配色函数在 380 nm 以下已有明显值，但恒星贡献可忽略。 |
| 197 | val | `WAVELENGTH_END_NM` | wavelength · end · 积分终点 · 纳米 · 人眼响 · 归零 · universe | 积分终点（纳米）：人眼响应在 780 nm 以上归零。 |
| 200 | val | `WAVELENGTH_STEP_NM` | wavelength · step · 积分步长 · 纳米 · universe | 积分步长（纳米）：5 nm 已能复现配色函数形状（Wyman 拟合本身就是连续函数）。 |
| 203 | val | `SECOND_RADIATION_CONSTANT_NM_K` | second · radiation · constant · 第二辐射常数 · 单位 · universe | 第二辐射常数 `C₂ = hc/k`，单位 nm·K。 |
| 206 | val | `MAX_PLANCK_EXPONENT` | max · planck · exponent · 避免 · 溢出成 · 污染积分 · universe | `exp` 超过该指数直接判 0（避免 Float 溢出成 Infinity 后污染积分）。 |
| 209 | val | `SRGB_LINEAR_THRESHOLD` | srgb · linear · threshold · universe | sRGB 传输曲线的线性段阈值。 |
| 212 | val | `SRGB_LINEAR_SLOPE` | srgb · linear · slope · universe | sRGB 传输曲线线性段斜率（12.92）。 |
| 215 | val | `SRGB_ENCODE_SCALE` | srgb · encode · scale · 传输曲线幂段系数 · universe | sRGB 传输曲线幂段系数（1.055）。 |
| 218 | val | `SRGB_ENCODE_POWER` | srgb · encode · power · universe | sRGB 传输曲线幂段指数倒数（1/2.4）。 |
| 221 | val | `SRGB_ENCODE_OFFSET` | srgb · encode · offset · 传输曲线幂段偏移 · universe | sRGB 传输曲线幂段偏移（0.055）。 |
| 224 | val | `SRGB_FROM_XYZ_R_RED` | srgb · from · xyz · red · 矩阵 · universe | sRGB (D65) ← XYZ 矩阵，IEC 61966-2-1 |
| 225 | val | `SRGB_FROM_XYZ_R_GREEN` | srgb · from · xyz · green · universe |  |
| 226 | val | `SRGB_FROM_XYZ_R_BLUE` | srgb · from · xyz · blue · universe |  |
| 227 | val | `SRGB_FROM_XYZ_G_RED` | srgb · from · xyz · red · universe |  |
| 228 | val | `SRGB_FROM_XYZ_G_GREEN` | srgb · from · xyz · green · universe |  |
| 229 | val | `SRGB_FROM_XYZ_G_BLUE` | srgb · from · xyz · blue · universe |  |
| 230 | val | `SRGB_FROM_XYZ_B_RED` | srgb · from · xyz · red · universe |  |
| 231 | val | `SRGB_FROM_XYZ_B_GREEN` | srgb · from · xyz · green · universe |  |
| 232 | val | `SRGB_FROM_XYZ_B_BLUE` | srgb · from · xyz · blue · universe |  |

### `StarDustMesh.kt`

`app/src/main/java/com/spacetraveler/universe/StarDustMesh.kt`

> 把一批星尘光条烘成一个 mesh（**一次 draw call**）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | fun | `createStarDustMeshModel` | create · star · dust · mesh · model · 一次 draw call · 一次 · universe | 把一批星尘光条烘成一个 mesh（**一次 draw call**）。 |
| 150 | fun | `starDustBoundingBox` | star · dust · bounding · box · 按这一批光条的实际范围现算 · 窗面局部坐标 · universe | 星尘网格的包围盒：**按这一批光条的实际范围现算**（窗面局部坐标，米）。 |
| 161 | fun | `include` | include · universe |  |
| 188 | fun | `createStarDustMesh` | create · star · dust · mesh · 每扇窗只建一次 · 建星尘网格 · 原地换 · universe | 建星尘网格（**每扇窗只建一次**，之后用 [replaceStarDustMesh] 原地换）。 |
| 211 | fun | `replaceStarDustMesh` | replace · star · dust · mesh · 别重新 `create · 原地替换星尘顶点 · 别重新 · universe | 原地替换星尘顶点（30 Hz 重烘时调，**别重新 `create`**）。 |
| 229 | val | `STAR_DUST_BOUNDS_PADDING_M` | star · dust · bounds · padding · 包围盒外扩余量 · universe | 包围盒外扩余量（米）。 |
| 237 | val | `STAR_DUST_BOUNDS_MIN_HALF_M` | star · dust · bounds · min · half · universe | 包围盒各轴的最小半跨（米）。 |
| 240 | val | `STREAK_HALF_ANGLE_RAD` | streak · half · angle · rad · 弧度 · universe | 拖尾的屏幕角半宽（弧度）。 |
| 247 | val | `MIN_HALF_WIDTH_M` | min · half · width · 物理半宽下限 · universe | 物理半宽下限（米）。 |
| 250 | val | `TAIL_BRIGHTNESS_RATIO` | tail · brightness · ratio · 拖尾像 · universe | 尾端亮度相对头端的比例：0.18 让拖尾像"被拉长的光点"，而不是一根均匀的棍子。 |
| 253 | val | `DEGENERATE_SQUARED_M` | degenerate · squared · 退化判定 · 线段长度平方 · universe | 退化判定（米²）：1e-10 ≈ 0.00001 m 的线段长度平方，只有数值噪声会落在这里。 |
| 256 | fun | `crossWith` | cross · with · 静态 · 绑定形式不清楚 · universe | 自带的三维叉乘：SDK `Vector3` 的静态 `cross` 绑定形式不清楚，不用它。 |
| 264 | fun | `minusVector` | minus · vector · 逐分量相减 · universe | 逐分量相减。 |
| 267 | fun | `lengthSquare` | length · square · 长度平方 · 少一次开方 · universe | 长度平方（少一次开方）。 |
| 270 | fun | `lengthOf` | length · 长度 · universe | 长度。 |
| 278 | fun | `normalizeOrZero` | normalize · zero · 零向量返回零向量 · 单位化 · universe | 单位化；**零向量返回零向量**而不是抛异常。 |

### `Starfield.kt`

`app/src/main/java/com/spacetraveler/universe/Starfield.kt`

> 星空球的构造参数。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `StarfieldSpec` | starfield · spec · universe | 星空球的构造参数。 |
| 21 | val | `radiusM` | radius · universe |  |
| 22 | val | `hint` | hint · universe |  |
| 33 | val | `DEFAULT_SKY_RADIUS_M` | default · sky · radius · 默认球半径 · universe | 默认球半径（米）。 |
| 60 | fun | `createStarfieldEntity` | create · starfield · entity · 内壁贴星空 · 建一颗 · 壁贴星空 · universe | 建一颗**内壁贴星空**的球。 |
| 90 | fun | `createStarfieldMaterial` | create · starfield · material · 运行期 · 改混合模式 · 不透明度 · universe | 单独给出材质，给"需要**运行期**改混合模式 / 不透明度"的调用方用 * （`UnlitMaterial.setB… |
| 114 | fun | `createStarMapTexture` | create · star · map · texture · 生成贴图 · 不建实体 · 场合 · universe | 只生成贴图，不建实体 —— 给「同一个星空要喂给多个 PortalWorld」的场合用。 |

### `StarGlare.kt`

`app/src/main/java/com/spacetraveler/universe/StarGlare.kt`

> 一颗**发光中央天体**在眼底形成的眩光（视觉适应结果）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `StarGlare` | star · glare · 发光中央天体 · 一颗 · universe | 一颗**发光中央天体**在眼底形成的眩光（视觉适应结果）。 |
| 18 | val | `halfAngleDegrees` | half · angle · degrees · universe |  |
| 19 | val | `red` | red · universe |  |
| 20 | val | `green` | green · universe |  |
| 21 | val | `blue` | blue · universe |  |
| 58 | object | `StarGlareModel` | star · glare · model · 纯函数 · 模型 · universe | 恒星眩光与视觉适应的**纯函数**模型。 |
| 93 | fun | `StarGlareModel.glareOf` | glare · StarGlareModel · universe | 算一颗中央恒星的眩光。 |
| 119 | fun | `StarGlareModel.smoothStep` | smooth · step · 平滑阶跃 · 份同义 · StarGlareModel · universe | 平滑阶跃（与 `SystemOrbitRings` 内那份同义，仅本文件的淡出使用）。 |

### `StarGlareTexture.kt`

`app/src/main/java/com/spacetraveler/universe/StarGlareTexture.kt`

> 生成星点**晕圈**用的径向衰减贴图。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | fun | `createStarGlareTexture` | create · star · glare · texture · 晕圈 · 生成星点 · 径向衰减贴图 · universe | 生成星点**晕圈**用的径向衰减贴图。 |
| 75 | fun | `sharedStarGlareTexture` | shared · star · glare · texture · universe | 全局共享的晕圈贴图（64×64，约 16 KB）。 |
| 78 | val | `cachedStarGlareTexture` | cached · star · glare · texture · universe |  |
| 104 | fun | `createStarDustStreakTexture` | create · star · dust · streak · texture · 星尘拖尾 · 生成 · 条带贴图 · 沿长度方向均匀 · 横跨宽度方向软边 | 生成**星尘拖尾**用的条带贴图：沿长度方向均匀、横跨宽度方向软边。 |
| 128 | fun | `sharedStarDustStreakTexture` | shared · star · dust · streak · texture · universe | 全局共享的星尘拖尾贴图（64×64，约 16 KB）。 |
| 131 | val | `cachedStarDustStreakTexture` | cached · star · dust · streak · texture · universe |  |
| 141 | fun | `streakIntensityAt` | streak · intensity · 横跨宽度 · 拖尾贴图 · 沿长度方向恒定 · universe | 拖尾贴图在**横跨宽度**方向的强度（沿长度方向恒定）。 |
| 148 | val | `STAR_DUST_TEXTURE_SIZE_PX` | star · dust · texture · size · 星尘拖尾贴图边长 · 纹素 · universe | 星尘拖尾贴图边长（纹素）。 |
| 160 | fun | `glareIntensityAt` | glare · intensity · 归一化半径 · universe | 归一化半径 `r∈[0,1]` 处的光晕强度（0–1，中心为 1）。 |
| 168 | val | `TAG_STAR_GLARE` | tag · star · glare · universe |  |
| 171 | val | `STAR_GLARE_TEXTURE_SIZE_PX` | star · glare · texture · size · 晕圈贴图边长 · 纹素 · universe | 晕圈贴图边长（纹素）。 |
| 174 | val | `GLARE_CORE_WEIGHT` | glare · core · weight · 心总强度里 · 锐核 · 占多少 · universe | 高斯核的权重：中心总强度里"锐核"占多少。 |
| 177 | val | `GLARE_CORE_SIGMA` | glare · core · sigma · 高斯核 · 归一化半径单位 · universe | 高斯核的 σ（归一化半径单位）。 |
| 180 | val | `GLARE_SKIRT_WEIGHT` | glare · skirt · weight · universe | 幂律裙的权重。 |

### `StarMapTexture.kt`

`app/src/main/java/com/spacetraveler/universe/StarMapTexture.kt`

> 由**真实星表**生成等距圆柱（equirectangular）星空贴图。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 53 | fun | `createStarMapFromCatalog` | create · star · map · from · catalog · 真实星表 · 星空贴图 · universe | 由**真实星表**生成等距圆柱（equirectangular）星空贴图。 |
| 114 | fun | `drawCatalogStars` | draw · catalog · stars · 硬心 · 极窄光晕 · universe | 把星表里的每颗星画成"硬心 + 极窄光晕"的点。 |
| 175 | fun | `drawProceduralFallbackStars` | draw · procedural · fallback · stars · 随机撒星 · universe | 星表读不到时的降级星空：随机撒星。 |
| 198 | fun | `fillGalaxyGlow` | fill · galaxy · glow · universe | 生成银河带微光并直接写进 [bitmap]。 |
| 266 | val | `GALACTIC_POLE_RA_RAD` | galactic · pole · rad · 银河北极 · 北银极 · 赤道坐标 · 弧度 · universe | 银河北极（北银极）的赤道坐标，J2000，弧度。 |
| 267 | val | `GALACTIC_POLE_DEC_RAD` | galactic · pole · dec · rad · universe |  |
| 275 | fun | `galacticLatitudeRadians` | galactic · latitude · radians · 银纬 · 某赤道坐标 · 弧度 · universe | 某赤道坐标的**银纬**（弧度，−π/2–+π/2）。 |
| 286 | fun | `galacticLongitudeRadians` | galactic · longitude · radians · 银经 · 某赤道坐标 · 弧度 · universe | 某赤道坐标的**银经**（弧度，−π–π）。 |
| 301 | fun | `colorIndexToKelvin` | color · index · kelvin · 色指数 · 有效色温 · 开尔文 · universe | B−V 色指数 → 有效色温（开尔文）。 |
| 320 | fun | `kelvinToRgb` | kelvin · rgb · 色温 · 分量 · universe | 色温 → sRGB 分量（0–1）。 |
| 322 | fun | `to8Bit` | to8 · bit · universe |  |
| 333 | val | `STAR_MAP_WIDTH_PX` | star · map · width · 星图默认宽度 · 像素 · universe | 星图默认宽度（像素）。 |
| 336 | val | `STAR_MAP_HEIGHT_PX` | star · map · height · 星图默认高度 · 像素 · universe | 星图默认高度（像素）。 |
| 339 | val | `GALAXY_GRID_WIDTH` | galaxy · grid · width · 银河带计算网格 · 低频信号 · 足够 · 放大后视觉无差异 · universe | 银河带计算网格：低频信号，512×256 足够（放大后视觉无差异）。 |
| 340 | val | `GALAXY_GRID_HEIGHT` | galaxy · grid · height · universe |  |
| 343 | val | `DUMP_MAX_WIDTH_PX` | dump · max · width · 像素 · universe | 调试导出星图的最大宽度（像素）。 |
| 346 | val | `GALAXY_LATITUDE_SIGMA_RAD` | galaxy · latitude · sigma · rad · 银河带半宽 · 弧度 · universe | 银河带半宽（弧度）：6.5° ≈ 银盘可见部分的半宽，视觉上与真实银河厚度相符。 |
| 349 | val | `GALAXY_LONGITUDE_SIGMA_RAD` | galaxy · longitude · sigma · rad · 弧度 · universe | 银心方向亮度衰减宽度（弧度）：约 60°，让人马座一侧明显更亮。 |
| 364 | val | `GALAXY_MAX_ALPHA` | galaxy · max · alpha · universe | 银河带中心的最大 alpha。 |
| 373 | val | `GALAXY_ALPHA_THRESHOLD` | galaxy · alpha · threshold · 保持背景严格透明 · universe | 低于该 alpha 判 0，保持背景严格透明。 |
| 376 | val | `GALAXY_R` | galaxy · 银河带颜色 · universe | 银河带颜色：偏冷的蓝白（真实银河在暗空下呈灰白微蓝）。 |
| 377 | val | `GALAXY_G` | galaxy · universe |  |
| 378 | val | `GALAXY_B` | galaxy · universe |  |
| 381 | val | `FALLBACK_STAR_COUNT` | fallback · star · count · universe | 降级星空的星点数量与种子（固定种子保证可复现）。 |
| 382 | val | `FALLBACK_STAR_SEED` | fallback · star · seed · universe |  |

### `StarPointMesh.kt`

`app/src/main/java/com/spacetraveler/universe/StarPointMesh.kt`

> 用**几何四边形**画星点，而不是把星点烘进星空贴图。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 53 | fun | `createStarPointMeshModel` | create · star · point · mesh · model · 几何四边形 · 画星点 · universe | 用**几何四边形**画星点，而不是把星点烘进星空贴图。 |
| 84 | fun | `createStarHaloMeshModel` | create · star · halo · mesh · model · 晕圈 · 亮星 · 网格 · 同一批星 · 同一个球心 | 亮星的**晕圈**网格（与 [createStarPointMeshModel] 同一批星、同一个球心）。 |
| 107 | fun | `buildStarQuadModel` | build · star · quad · model · 星表里 · 肉眼可辨 · universe | 把星表里"肉眼可辨"的星批量做成四边形集合（单 mesh、单 draw call）。 |
| 227 | val | `GEOMETRIC_STAR_MAGNITUDE_LIMIT` | geometric · star · magnitude · limit · universe | 几何星点的星等上限。 |
| 239 | val | `PERIPHERAL_STAR_MAGNITUDE_LIMIT` | peripheral · star · magnitude · limit · 世界级轻量档 · universe | 世界级轻量档**下星点的星等上限（ADR-0017 §6.5）。 |
| 247 | val | `REFERENCE_STAR_MAGNITUDE` | reference · star · magnitude · universe | 归一化亮度的参照星等（星等越小越亮）。 |
| 255 | val | `MAX_RELATIVE_IRRADIANCE` | max · relative · irradiance · 最大辐照度倍数 · 亮度归一化 · 大辐照度倍数 · 天狼星 · universe | 亮度归一化用的**最大辐照度倍数**：天狼星（−1.46 等）相对 4 等星的比例。 |
| 270 | fun | `normalizedBrightness` | normalized · brightness · 视星 · 归一化亮度 · universe | 视星等 → 归一化亮度（0–1）。 |
| 282 | fun | `coreHalfAngleDegrees` | core · half · angle · degrees · 核心 · 星点 · universe | 星点**核心**四边形的半角（度）。 |
| 291 | fun | `coreIntensity` | core · intensity · 核心 · 星点 · 顶点色强度 · universe | 星点**核心**的顶点色强度（0–1）。 |
| 295 | val | `CORE_HALF_ANGLE_BASE_DEG` | core · half · angle · base · deg · universe | 最暗星的核心半角（度）。 |
| 298 | val | `CORE_HALF_ANGLE_PER_BRIGHTNESS_DEG` | core · half · angle · per · brightness · deg · universe | 最亮星额外增加的半角（度）。 |
| 301 | val | `CORE_INTENSITY_BASE` | core · intensity · base · universe | 最暗星的核心强度。 |
| 304 | val | `CORE_INTENSITY_PER_BRIGHTNESS` | core · intensity · per · brightness · universe | 最亮星额外增加的核心强度。 |
| 312 | val | `HALO_HALF_ANGLE_FACTOR_BASE` | halo · half · angle · factor · base · 最小 · 放大倍数 · 暗星 · universe | 晕圈相对核心的**最小**放大倍数（最暗星）。 |
| 320 | val | `HALO_HALF_ANGLE_FACTOR_PER_BRIGHTNESS` | halo · half · angle · factor · per · brightness · universe | 亮度每满 1 时晕圈额外放大的倍数。 |
| 323 | val | `HALO_INTENSITY_BASE` | halo · intensity · base · 晕圈中心强度 · 暗星 · universe | 晕圈中心强度（最暗星）。 |
| 326 | val | `HALO_INTENSITY_PER_BRIGHTNESS` | halo · intensity · per · brightness · universe | 晕圈强度的亮度增量。 |
| 338 | fun | `celestialDirection` | celestial · direction · Stage 坐标 · 赤经 · 赤纬 · 天球单位方向 · 坐标 · 北天极 · universe | 赤经 / 赤纬 → 天球单位方向（**Stage 坐标**：+Y 向上 = 北天极）。 |
| 348 | fun | `createStarPointMesh` | create · star · point · mesh · 建星点 · 资源 · universe | 建星点 mesh 资源。 |
| 371 | fun | `createStarHaloMesh` | create · star · halo · mesh · 晕圈 · 建星点 · 资源 · universe | 建星点**晕圈** mesh 资源（与 [createStarPointMesh] 成对使用）。 |
| 389 | fun | `crossProduct` | cross · product · 三维叉乘 · universe | 三维叉乘。 |

### `StellarModel.kt`

`app/src/main/java/com/spacetraveler/universe/StellarModel.kt`

> 恒星：「质量 → 光度 → 半径 → 有效温度」的**纯函数链**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | object | `StellarModel` | stellar · model · 纯函数链 · 恒星 · 质量 · 光度 · 半径 · 有效温度 · universe | 恒星：「质量 → 光度 → 半径 → 有效温度」的**纯函数链**。 |
| 103 | fun | `StellarModel.sampleMassSolar` | sample · mass · solar · 太阳质量 · StellarModel · universe | 按初始质量函数抽一个恒星质量（太阳质量）。 |
| 127 | fun | `StellarModel.luminositySolar` | luminosity · solar · 质量 · 光度 · 太阳光度 · StellarModel · universe | 质量 → 光度（太阳光度）。 |
| 141 | fun | `StellarModel.radiusSolar` | radius · solar · 质量 · 半径 · 太阳半径 · StellarModel · universe | 质量 → 半径（太阳半径）。 |
| 156 | fun | `StellarModel.effectiveTemperatureK` | effective · temperature · 反解有效温度 · StellarModel · universe | Stefan–Boltzmann 反解有效温度。 |
| 169 | fun | `StellarModel.temperatureKOf` | temperature · 质量 · 有效温度 · StellarModel · universe | 质量 → 有效温度（K）。 |
| 179 | fun | `StellarModel.spectralClassOfTemperatureK` | spectral · class · temperature · 有效温度 · 光谱型标签 · 阈值 · StellarModel · universe | 有效温度 → 光谱型标签（`universe-generation.md` §2.2 的阈值）。 |
| 195 | class | `StellarModel.MassSegment` | mass · segment · 一段 · StellarModel · universe | IMF 的一段：`[minMassSolar, maxMassSolar)` 内 `ξ ∝ m^(−α)`。 |
| 208 | fun | `StellarModel.segmentIntegral` | segment · integral · StellarModel · universe | `∫_a^b m^(−α) dm`。 |
| 222 | fun | `StellarModel.sampleWithinSegment` | sample · within · segment · 反查质量 · StellarModel · universe | 在单段内做逆变换：给定段内的累计量 `roll`，反查质量。 |

### `SystemBodyTargets.kt`

`app/src/main/java/com/spacetraveler/universe/SystemBodyTargets.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | val | `LIGHT_YEARS_PER_AU` | light · years · per · universe | 一个天文单位折合多少光年（`1 ly = 63 241.077 AU`）。 |
| 51 | fun | `systemBodyTargetsOf` | system · body · targets · 已经在窗外画出来的 · 心天体 · 行星 · universe | 把**已经在窗外画出来的**天体列表摊成可锁定的星体目标（中心天体 + 行星）。 |

### `SystemCenter.kt`

`app/src/main/java/com/spacetraveler/universe/SystemCenter.kt`

> 行星系**中心天体**的类型。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `SystemCenterKind` | system · center · kind · 中心天体 · 行星系 · 心天体 · 类型 · universe | 行星系**中心天体**的类型。 |
| 56 | fun | `SystemCenterKind.radiusSolar` | radius · solar · 显示半径 · 心天体 · 太阳半径 · SystemCenterKind · universe | 中心天体的**显示半径**（太阳半径）。 |
| 79 | fun | `SystemCenterKind.temperatureK` | temperature · 有效温度 · 心天体 · SystemCenterKind · universe | 中心天体的**有效温度**（K）。 |
| 102 | fun | `SystemCenterKind.luminositySolar` | luminosity · solar · 光度 · 心天体 · 太阳光度 · SystemCenterKind · universe | 中心天体的**光度**（太阳光度）。 |
| 168 | fun | `sample` | sample · universe | 抽一个中心天体类型。 |
| 181 | fun | `massSolar` | mass · solar · 太阳质量 · universe | 中心天体的质量（太阳质量）。 |

### `SystemSkyLayout.kt`

`app/src/main/java/com/spacetraveler/universe/SystemSkyLayout.kt`

> 把一个 [PlanetarySystem] 摊成"窗外看得见的天体"：[SkyBody] 列表。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | object | `SystemSkyLayout` | system · sky · layout · 摊成 · 列表 · universe | 把一个 [PlanetarySystem] 摊成"窗外看得见的天体"：[SkyBody] 列表。 |
| 180 | fun | `SystemSkyLayout.bodiesOf` | bodies · SystemSkyLayout · universe | 摊开一个行星系的天体。 |
| 269 | fun | `SystemSkyLayout.arrivalDistanceAu` | arrival · distance · 抵达距离 · 恒星半径反算 · SystemSkyLayout · universe | 抵达距离（AU）：按"想要的角径"从恒星半径反算，`d = R / sin(θ)`。 |
| 287 | fun | `SystemSkyLayout.planetInnermostOffsetDegrees` | planet · innermost · offset · degrees · 至少 · SystemSkyLayout · universe | 最内侧行星的显示角距（度）：至少 [INNERMOST_OFFSET_DEG]，且必须留在恒星轮廓之外。 |
| 300 | fun | `SystemSkyLayout.observerDistanceAu` | observer · distance · 默认值 · 侧半长轴 · SystemSkyLayout · universe | 抵达时观测距离的**默认值**：`1.4 × 最外侧半长轴`，并按 [MIN_OBSERVER_DISTANCE_AU… |
| 314 | fun | `SystemSkyLayout.offsetDegreesOf` | offset · degrees · 颗行星 · 按半长轴升序 · SystemSkyLayout · universe | 第 [index] 颗行星（按半长轴升序）到主星的角距（度）。 |
| 329 | fun | `SystemSkyLayout.offsetDegreesOf` | offset · degrees · 避开恒星轮廓 · SystemSkyLayout · universe | 同上，但最内侧角距由调用方给（避开恒星轮廓，见 [planetInnermostOffsetDegrees]）。 |
| 347 | fun | `SystemSkyLayout.azimuthDegreesOf` | azimuth · degrees · SystemSkyLayout · universe | 第 [index] 颗行星的方位角（度，0–360）。 |
| 365 | fun | `SystemSkyLayout.physicalHalfAngleDegrees` | physical · half · angle · degrees · 物理半角 · 超过 · 限截断 · SystemSkyLayout · universe | 物理半角（度）：`asin(R / d)`，超过 90° 按 12° 上限截断。 |
| 377 | fun | `SystemSkyLayout.displayHalfAngleDegrees` | display · half · angle · degrees · 截到 · SystemSkyLayout · universe | 物理张角与显示下限取大，再截到 [MAX_HALF_ANGLE_DEG]。 |
| 387 | fun | `SystemSkyLayout.tintOf` | tint · 未乘亮度 · SystemSkyLayout · universe | 行星的顶点色（未乘亮度）。 |
| 409 | class | `SkyTint` | sky · tint · 顶点色 · 未乘亮度 · universe | 顶点色（0–1，未乘亮度）。 |

### `UniverseWorldDecorator.kt`

`app/src/main/java/com/spacetraveler/universe/UniverseWorldDecorator.kt`

> 「宇宙世界的附加层」：每建好一个舷窗的 Portal 世界，就往里挂一次自己的实体。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | interface | `UniverseWorldDecorator` | universe · world · decorator · 世界 | 「宇宙世界的附加层」：每建好一个舷窗的 Portal 世界，就往里挂一次自己的实体。 |
| 40 | fun | `UniverseWorldDecorator.decorate` | decorate · UniverseWorldDecorator · universe | 往一个已经挂进场景的宇宙世界里加东西。 |
| 55 | fun | `UniverseWorldDecorator.undecorate` | undecorate · 幂等 · UniverseWorldDecorator · universe | 世界要被摘掉了：丢掉对它的引用（**幂等**，重复调用无害）。 |

### `VoidGalaxyMesh.kt`

`app/src/main/java/com/spacetraveler/universe/VoidGalaxyMesh.kt`

> 把虚空档的成员星系画成**一个 mesh、一次 draw call** 的四边形。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 43 | fun | `createVoidGalaxyMeshModel` | create · void · galaxy · mesh · model · 一个 mesh、一次 draw call · 一次 · 四边形 · universe | 把虚空档的成员星系画成**一个 mesh、一次 draw call** 的四边形。 |
| 120 | fun | `createVoidGalaxyMesh` | create · void · galaxy · mesh · 建虚空星系 · 资源 · universe | 建虚空星系的 mesh 资源。 |
| 140 | fun | `voidGalaxyBoundingBox` | void · galaxy · bounding · box · universe | 虚空星系层的包围盒。 |
| 154 | fun | `voidGalaxyRadiusM` | void · galaxy · radius · universe | 虚空星系层的球半径（米）。 |
| 157 | val | `VERTS_PER_VOID_GALAXY` | verts · per · void · galaxy · 个顶点 · universe | 每个星系 4 个顶点（两个三角形拼一个四边形）。 |
| 160 | val | `INDICES_PER_VOID_GALAXY` | indices · per · void · galaxy · 个索引 · 两个三角形 · universe | 每个星系 6 个索引（两个三角形）。 |
| 163 | val | `VOID_GALAXY_BOUNDING_RADIUS_SCALE` | void · galaxy · bounding · radius · scale · universe | 包围盒相对球半径的倍数。 |
| 166 | val | `VOID_GALAXY_RADIUS_RATIO` | void · galaxy · radius · ratio · universe | 虚空星系层相对深空层的球半径比例。 |
| 169 | val | `TAG_VOID_GALAXY_MESH` | tag · void · galaxy · mesh · 日志标签 · 全局 · 一致 · 过滤 · universe | 日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 过滤）。 |
| 180 | fun | `tangentBasis` | tangent · basis · universe | 由方向构造切平面的一对正交轴。 |
| 189 | fun | `crossProduct` | cross · product · 叉积 · 右手系 · universe | 叉积（右手系）。 |

### `VoidSkyBackdrop.kt`

`app/src/main/java/com/spacetraveler/universe/VoidSkyBackdrop.kt`

> 虚空档的**纯黑天空底**：一张 1×1 的黑色贴图。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 37 | fun | `sharedVoidSkyTexture` | shared · void · sky · texture · 纯黑天空底 · 虚空档 · 一张 · 黑色贴图 · universe | 虚空档的**纯黑天空底**：一张 1×1 的黑色贴图。 |
| 42 | val | `cachedVoidSkyTexture` | cached · void · sky · texture · 进程级 · universe | 已缓存的黑色贴图；与形态图集同一生命周期（进程级）。 |
| 53 | fun | `createVoidSkyTexture` | create · void · sky · texture · 黑色贴图 · universe | 建那张 1×1 黑色贴图。 |
| 66 | val | `VOID_SKY_TEXTURE_PX` | void · sky · texture · 纹素 · universe | 黑色贴图的边长（纹素）。 |
| 69 | val | `VOID_SKY_COLOR_ARGB` | void · sky · color · argb · 不透明黑 · universe | 不透明黑（ARGB）。 |
| 72 | val | `TAG_VOID_SKY` | tag · void · sky · 日志标签 · 全局 · 一致 · universe | 日志标签（与全局 TAG 一致）。 |

### `VoidSkyLayout.kt`

`app/src/main/java/com/spacetraveler/universe/VoidSkyLayout.kt`

> 虚空档里窗外的一颗**外部星系**（团成员星系）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | class | `VoidGalaxy` | void · galaxy · 外部星系 · 部星系 · 团成员星系 · universe | 虚空档里窗外的一颗**外部星系**（团成员星系）。 |
| 29 | val | `direction` | direction · universe |  |
| 30 | val | `halfAngleDegrees` | half · angle · degrees · universe |  |
| 31 | val | `tileIndex` | tile · index · universe |  |
| 32 | val | `red` | red · universe |  |
| 33 | val | `green` | green · universe |  |
| 34 | val | `blue` | blue · universe |  |
| 35 | val | `label` | label · universe |  |
| 38 | fun | `VoidGalaxy.angularSeparationDegrees` | angular · separation · degrees · VoidGalaxy · universe | 与另一颗星系的角距（度）：用来断言"它们没有挤在一起"。 |
| 73 | object | `VoidSkyLayout` | void · sky · layout · 团成员星系摊在四周 · universe | 虚空档的天图：**团成员星系摊在四周**。 |
| 117 | fun | `VoidSkyLayout.galaxiesOf` | galaxies · VoidSkyLayout · universe | 把一个星系团的成员摊成虚空天图。 |
| 158 | fun | `VoidSkyLayout.halfAngleOf` | half · angle · 圈大 · 圈小 · 叠一个确定性抖动 · VoidSkyLayout · universe | 一个成员的半角（度）：内圈大、外圈小，再叠一个确定性抖动。 |

### `WarpTarget.kt`

`app/src/main/java/com/spacetraveler/universe/WarpTarget.kt`

> 可跃迁目标的层级（与 `ADR-0003` 的 `BodyAddress` 同构：星系团 ⊃ 星系 ⊃ 行星系）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `WarpTargetKind` | warp · target · kind · 同构 · 星系团 · 星系 · 行星系 · universe | 可跃迁目标的层级（与 `ADR-0003` 的 `BodyAddress` 同构：星系团 ⊃ 星系 ⊃ 行星系）。 |
| 71 | fun | `centerKindToTargetKind` | center · kind · target · universe | 行星系中心天体的类型 → 它作为可锁定星体时的层级标签。 |
| 99 | class | `WarpTarget` | warp · target · 一个跃迁目标 · universe | 一个跃迁目标。 |
| 100 | val | `id` | universe |  |
| 101 | val | `name` | name · universe |  |
| 102 | val | `kind` | kind · universe |  |
| 103 | val | `direction` | direction · universe |  |
| 104 | val | `distanceLightYears` | distance · light · years · universe |  |
| 105 | val | `parentId` | parent · universe |  |
| 106 | val | `orbitalRadiusAu` | orbital · radius · universe |  |

### `ArrivalBodyPreloadTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/ArrivalBodyPreloadTest.kt`

> 后台预加载门控语义。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `ArrivalBodyPreloadTest` | arrival · body · preload · test · 台预加载门控语义 · universe | 后台预加载门控语义。 |
| 27 | fun | `ArrivalBodyPreloadTest.fakeLanding` | fake · landing · ArrivalBodyPreloadTest · universe |  |

### `BodyImpostorShapeTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/BodyImpostorShapeTest.kt`

> 天体圆面贴图与 impostor 四边形的形状自检。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `BodyImpostorShapeTest` | body · impostor · shape · test · 天体圆面贴图 · universe | 天体圆面贴图与 impostor 四边形的形状自检。 |

### `CatalogDecodeTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/CatalogDecodeTest.kt`

> 星表二进制格式（`STC2` / `DSC3`）的**字节级**解码单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | class | `CatalogDecodeTest` | catalog · decode · test · 字节级 · 星表二进制格式 · 解码单测 · universe | 星表二进制格式（`STC2` / `DSC3`）的**字节级**解码单测。 |
| 189 | class | `CatalogDecodeTest.StarRecord` | star · record · 字段 · 一一 · CatalogDecodeTest · universe | 一颗待编码的恒星（字段与 `STC2` 一一对应）。 |
| 201 | class | `CatalogDecodeTest.DeepSkyRecord` | deep · sky · record · 字段 · 一一 · CatalogDecodeTest · universe | 一个待编码的深空天体（字段与 `DSC3` 一一对应）。 |
| 221 | fun | `CatalogDecodeTest.starCatalogBytes` | star · catalog · bytes · 含文件头 · CatalogDecodeTest · universe | 按 `STC2` 规则编码整份星表（含文件头）。 |
| 238 | fun | `CatalogDecodeTest.deepSkyBytes` | deep · sky · bytes · 含文件头 · CatalogDecodeTest · universe | 按 `DSC3` 规则编码整份星表（含文件头）。 |

### `CelestialDepthCompressionTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/CelestialDepthCompressionTest.kt`

> 巡航径向压缩：角径保真、近限 C¹、单调连续。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `CelestialDepthCompressionTest` | celestial · depth · compression · test · 巡航径向压缩 · 角径保真 · 近限 · 单调连续 · universe | 巡航径向压缩：角径保真、近限 C¹、单调连续。 |
| 26 | fun | `CelestialDepthCompressionTest.place` | place · CelestialDepthCompressionTest · universe |  |
| 331 | fun | `halfAngleAt` | half · angle · universe |  |

### `CenterBodySurfaceTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/CenterBodySurfaceTest.kt`

> 「中心天体的表面该长什么样」的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 25 | class | `CenterBodySurfaceTest` | center · body · surface · test · 回归锁 · universe | 「中心天体的表面该长什么样」的回归锁。 |
| 28 | fun | `CenterBodySurfaceTest.bodyOf` | body · 造一个天体 · 决定表面 · CenterBodySurfaceTest · universe | 造一个天体：[kind] 决定表面，颜色随便给一个蓝白（吸积盘亮温的样子）。 |

### `DeepSkyAppearanceTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/DeepSkyAppearanceTest.kt`

> 深空天体外观规则的单元测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `DeepSkyAppearanceTest` | deep · sky · appearance · test · universe | 深空天体外观规则的单元测试。 |
| 20 | fun | `DeepSkyAppearanceTest.galaxy` | galaxy · 形态 · DeepSkyAppearanceTest · universe | 造一个只关心"形态"字段的星系；其余字段取不影响判定的常数。 |
| 39 | fun | `DeepSkyAppearanceTest.spiralTile` | spiral · tile · DeepSkyAppearanceTest · universe |  |

### `DeepSkyAtlasPreviewTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/DeepSkyAtlasPreviewTest.kt`

> 把深空形态图集**用产品同一批纯函数**重演成一张 PNG，供人眼判断配色。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `DeepSkyAtlasPreviewTest` | deep · sky · atlas · preview · test · 用产品同一批纯函数 · 深空形态图集 · 产品同一批纯函数 · 重演成一张 · 供人眼判断配色 | 把深空形态图集**用产品同一批纯函数**重演成一张 PNG，供人眼判断配色。 |
| 80 | fun | `DeepSkyAtlasPreviewTest.toByte` | byte · 分量 · 字节 · DeepSkyAtlasPreviewTest · universe | 0–1 分量 → 0–255 字节。 |

### `GalacticAimTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/GalacticAimTest.kt`

> [galacticToEquatorialDirection] 的自检。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `GalacticAimTest` | galactic · aim · test · 自检 · universe | [galacticToEquatorialDirection] 的自检。 |
| 67 | fun | `GalacticAimTest.assertDirectionClose` | assert · direction · close · GalacticAimTest · universe |  |

### `GalacticSkyLayoutTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/GalacticSkyLayoutTest.kt`

> 「抵达星系 / 星系团后，窗外能不能看见核心与成员」的回归锁（BDD / TDD）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `GalacticSkyLayoutTest` | galactic · sky · layout · test · 抵达星系 · 星系团 · 回归锁 · universe | 「抵达星系 / 星系团后，窗外能不能看见核心与成员」的回归锁（BDD / TDD）。 |
| 35 | fun | `GalacticSkyLayoutTest.sampleCluster` | sample · cluster · 星系团目标样本 · 产物 · GalacticSkyLayoutTest · universe | 星系团目标样本（id 形如 `ProceduralUniverse.clusterIdOf` 的产物）。 |
| 45 | fun | `GalacticSkyLayoutTest.sampleGalaxy` | sample · galaxy · 星系目标样本 · GalacticSkyLayoutTest · universe | 星系目标样本：用生成器的成员星系，方向距离都与真实调用一致。 |
| 247 | fun | `GalacticSkyLayoutTest.visibleFlux` | visible · flux · 近似 · 色值 · 面积比例 · GalacticSkyLayoutTest · universe | 近似"看得见的量"：色值之和 × 半角的平方（面积比例）。 |

### `GalaxySkyModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/GalaxySkyModelTest.kt`

> 程序化天空的**物理内核**回归锁（阶段 D）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `GalaxySkyModelTest` | galaxy · sky · model · test · 物理内核 · 程序化天空 · 回归锁 · 阶段 · universe | 程序化天空的**物理内核**回归锁（阶段 D）。 |

### `GalaxySkyParametersTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/GalaxySkyParametersTest.kt`

> 程序化天空的**输入参数**回归锁（阶段 D）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `GalaxySkyParametersTest` | galaxy · sky · parameters · test · 输入参数 · 程序化天空 · 回归锁 · 阶段 · universe | 程序化天空的**输入参数**回归锁（阶段 D）。 |

### `GalaxySpectrumTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/GalaxySpectrumTest.kt`

> 星系颜色（恒星族 → CIE 色度）的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `GalaxySpectrumTest` | galaxy · spectrum · test · 星系颜色 · 恒星族 · 色度 · 回归锁 · universe | 星系颜色（恒星族 → CIE 色度）的回归锁。 |
| 268 | fun | `GalaxySpectrumTest.averageChroma` | average · chroma · GalaxySpectrumTest · universe | 某一格在固定半径上一圈的平均色度（避开单点落在噪声谷造成的偶然）。 |

### `NebulaSpectrumTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/NebulaSpectrumTest.kt`

> 星云颜色（发射线谱 → CIE 色度）的回归锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `NebulaSpectrumTest` | nebula · spectrum · test · 星云颜色 · 发射线谱 · 色度 · 回归锁 · universe | 星云颜色（发射线谱 → CIE 色度）的回归锁。 |
| 165 | fun | `NebulaSpectrumTest.channelDistance` | channel · distance · 看色度 · 三个通道同权 · NebulaSpectrumTest · universe | 两个颜色的欧氏距离（只看色度，三个通道同权）。 |

### `PlanetarySystemTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/PlanetarySystemTest.kt`

> 行星系生成器的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `PlanetarySystemTest` | planetary · system · test · universe | 行星系生成器的单测。 |
| 288 | fun | `PlanetarySystemTest.warpTarget` | warp · target · 造一个跃迁目标 · 关心 · PlanetarySystemTest · universe | 造一个跃迁目标（只关心 kind，方向与距离不影响行星系生成）。 |

### `PlanetModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/PlanetModelTest.kt`

> 行星物理量的单测（`celestial-generation-params.md` §2 与 §5 的 T9–T13）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `PlanetModelTest` | planet · model · test · universe | 行星物理量的单测（`celestial-generation-params.md` §2 与 §5 的 T9–T13）。 |
| 104 | fun | `temperature` | temperature · universe |  |

### `PlanetOccurrenceTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/PlanetOccurrenceTest.kt`

> 行星"统计形状"的单测（`celestial-generation-params.md` §2 与 §5 的 T14/…

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `PlanetOccurrenceTest` | planet · occurrence · test · 行星 · 统计形状 · 单测 · universe | 行星"统计形状"的单测（`celestial-generation-params.md` §2 与 §5 的 T14/… |

### `PlanetPhaseTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/PlanetPhaseTest.kt`

> 行星昼夜相位（[PlanetPhase]）与"带相位的极坐标圆盘"的自检。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `PlanetPhaseTest` | planet · phase · test · 行星昼夜相位 · 自检 · universe | 行星昼夜相位（[PlanetPhase]）与"带相位的极坐标圆盘"的自检。 |
| 102 | fun | `PlanetPhaseTest.planetBody` | planet · body · 网格 · PlanetPhaseTest · universe | ---- 网格：带相位的行星走极坐标圆盘 ---- |

### `ProceduralUniverseTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/ProceduralUniverseTest.kt`

> 语义宇宙骨架的单测：**真实星系团锚点 + 程序化成员**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `ProceduralUniverseTest` | procedural · universe · test · 真实星系团锚点 + 程序化成员 · 真实星系团锚点 · 程序化成员 | 语义宇宙骨架的单测：**真实星系团锚点 + 程序化成员**。 |
| 17 | fun | `ProceduralUniverseTest.cluster` | cluster · 造一条星系团记录 · ProceduralUniverseTest · universe | 造一条星系团记录（Abell 只带方向与红移距离）。 |
| 35 | fun | `ProceduralUniverseTest.catalogOf` | catalog · ProceduralUniverseTest · universe |  |

### `SkyBackdropTransitionTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SkyBackdropTransitionTest.kt`

> 「换天空背景」五态切换机的回归锁（Stage B）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `SkyBackdropTransitionTest` | sky · backdrop · transition · test · 换天空背景 · universe | 「换天空背景」五态切换机的回归锁（Stage B）。 |
| 46 | fun | `SkyBackdropTransitionTest.run` | run · 按固定帧长推进 · 累计到 · SkyBackdropTransitionTest · universe | 按固定帧长推进，累计到 [seconds] 秒，返回期间所有 tick。 |

### `SkyEyeAnchorTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SkyEyeAnchorTest.kt`

> 天球跟死眼位的数值回归锁（2026-11-03：无 1 cm 网格）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `SkyEyeAnchorTest` | sky · eye · anchor · test · 网格 · universe | 天球跟死眼位的数值回归锁（2026-11-03：无 1 cm 网格）。 |

### `SkyFrameGeometryTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SkyFrameGeometryTest.kt`

> 「天球坐标 ↔ Stage 坐标」的**行为验收**（BDD 场景 + 回归锁）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 42 | class | `SkyFrameGeometryTest` | sky · frame · geometry · test · 行为验收 · 天球坐标 · 坐标 · 场景 · 回归锁 · universe | 「天球坐标 ↔ Stage 坐标」的**行为验收**（BDD 场景 + 回归锁）。 |
| 61 | fun | `SkyFrameGeometryTest.rotationOf` | rotation · 天球 · SkyFrameGeometryTest · universe | 实际渲染用的天球旋转（天球 → Stage）。 |
| 65 | fun | `SkyFrameGeometryTest.viewport` | viewport · 舷窗 · SkyFrameGeometryTest · universe | 眼在原点、正对 −Z 的舷窗（具体属于哪个坐标系由调用方决定）。 |
| 247 | class | `SkyFrameGeometryTest.FixedDirectionPainter` | fixed · direction · painter · 固定方向 · 不看颜色 · SkyFrameGeometryTest · universe | 固定方向、纯色输出的测试用着色器（只看几何是否命中，不看颜色）。 |
| 252 | fun | `FixedDirectionPainter.colorInto` | color · into · FixedDirectionPainter · universe |  |
| 258 | fun | `SkyFrameGeometryTest.lengthOf` | length · 向量长度 · SkyFrameGeometryTest · universe | 向量长度（米）。 |
| 261 | fun | `SkyFrameGeometryTest.angleDegreesOf` | angle · degrees · SkyFrameGeometryTest · universe | 两个方向之间的夹角（度）；任一为零向量时返回 NaN（断言会失败）。 |

### `SkyLayerDrawStyleTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SkyLayerDrawStyleTest.kt`

> 星空图层绘制策略的回归锁（对应负责人反复报告的「星光 / 星尘整层消失」）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `SkyLayerDrawStyleTest` | sky · layer · draw · style · test · 负责人反复报告 · 星光 · 星尘整层消失 · universe | 星空图层绘制策略的回归锁（对应负责人反复报告的「星光 / 星尘整层消失」）。 |

### `SkyLayerVisibilityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SkyLayerVisibilityTest.kt`

> 「窗外的星点要看得见」这件事的回归锁（BDD / TDD）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `SkyLayerVisibilityTest` | sky · layer · visibility · test · universe | 「窗外的星点要看得见」这件事的回归锁（BDD / TDD）。 |
| 178 | fun | `SkyLayerVisibilityTest.buildSampleStars` | build · sample · stars · 按真实星等分布 · 造一份 · SkyLayerVisibilityTest · universe | 造一份**按真实星等分布**铺开的天球样本。 |

### `SolarSystemTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SolarSystemTest.kt`

> 太阳系样本系统：**数值必须能被玩家核对**（"以太阳系为样本"这句话的全部依据）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `SolarSystemTest` | solar · system · test · 数值必须能被玩家核对 · 太阳系样本系统 · universe | 太阳系样本系统：**数值必须能被玩家核对**（"以太阳系为样本"这句话的全部依据）。 |

### `StarColorTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/StarColorTest.kt`

> 恒星颜色（普朗克 × CIE 1931）的单元测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `StarColorTest` | star · color · test · 恒星颜色 · 普朗克 · 单元测试 · universe | 恒星颜色（普朗克 × CIE 1931）的单元测试。 |

### `StarGlareModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/StarGlareModelTest.kt`

> 恒星眩光 / 视觉适应模型（`StarGlareModel`）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `StarGlareModelTest` | star · glare · model · test · 恒星眩光 · universe | 恒星眩光 / 视觉适应模型（`StarGlareModel`）。 |

### `StarGlareShapeTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/StarGlareShapeTest.kt`

> 星点晕圈贴图曲线与亮度映射的自检。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 14 | class | `StarGlareShapeTest` | star · glare · shape · test · universe | 星点晕圈贴图曲线与亮度映射的自检。 |
| 55 | class | `StarDustStreakShapeTest` | star · dust · streak · shape · test · universe | 星尘拖尾贴图形状的自检。 |

### `StarPointMagnitudeLimitTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/StarPointMagnitudeLimitTest.kt`

> 星点限额的锁（ADR-0017 §6.5）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `StarPointMagnitudeLimitTest` | star · point · magnitude · limit · test · universe | 星点限额的锁（ADR-0017 §6.5）。 |
| 19 | fun | `StarPointMagnitudeLimitTest.syntheticCatalog` | synthetic · catalog · 造一条覆盖 · 合成星表 · 一颗 · StarPointMagnitudeLimitTest · universe | 造一条覆盖 -1.5 … 6.0 等的合成星表，每 0.1 等一颗。 |

### `StellarModelTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/StellarModelTest.kt`

> 恒星质量链的单测（`celestial-generation-params.md` §1 与 §5 的 T1–T8）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `StellarModelTest` | stellar · model · test · universe | 恒星质量链的单测（`celestial-generation-params.md` §1 与 §5 的 T1–T8）。 |
| 180 | fun | `StellarModelTest.spectralCounts` | spectral · counts · 颗星 · 按光谱型计数 · StellarModelTest · universe | 抽 [sampleCount] 颗星，按光谱型计数。 |

### `SurfaceRasterThrottleTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SurfaceRasterThrottleTest.kt`

> 曲壳带窗面的逐窗抽帧判据（ADR-0017 §6.5 的 A / B / C 三档）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `SurfaceRasterThrottleTest` | surface · raster · throttle · test · 三档 · universe | 曲壳带窗面的逐窗抽帧判据（ADR-0017 §6.5 的 A / B / C 三档）。 |

### `SystemBodyTargetsTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SystemBodyTargetsTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `SystemBodyTargetsTest` | system · body · targets · test · 星体目标 · 恒星 · 行星 · universe | 星体目标（恒星 / 行星）的构造与锁定单测。 |
| 29 | fun | `SystemBodyTargetsTest.offAxis` | off · axis · SystemBodyTargetsTest · universe |  |
| 40 | fun | `SystemBodyTargetsTest.targetsOf` | targets · 显示约定 · 到站第一眼 · SystemBodyTargetsTest · universe | 用**显示约定**摊开的天体算星体目标（到站第一眼、调试摆位用的那一套）。 |

### `SystemCenterTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SystemCenterTest.kt`

> 行星系**中心天体类型**（恒星 / 中子星 / 黑洞）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `SystemCenterTest` | system · center · test · 中心天体类型 · 行星系 · 心天体类型 · 恒星 · 子星 · 黑洞 · 单测 | 行星系**中心天体类型**（恒星 / 中子星 / 黑洞）的单测。 |
| 25 | fun | `SystemCenterTest.systemOf` | system · SystemCenterTest · universe |  |
| 36 | fun | `SystemCenterTest.generatedWith` | generated · with · 真正生成出来 · 找一个 · SystemCenterTest · universe | 找一个**真正生成出来**的、指定中心类型的系统。 |

### `SystemSkyLayoutTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/SystemSkyLayoutTest.kt`

> 「抵达行星系后，窗外能不能看见主星与行星」的回归锁（BDD / TDD）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `SystemSkyLayoutTest` | system · sky · layout · test · 抵达行星系 · 回归锁 · universe | 「抵达行星系后，窗外能不能看见主星与行星」的回归锁（BDD / TDD）。 |
| 35 | fun | `SystemSkyLayoutTest.sampleSystem` | sample · system · 真实生成器造系统 · SystemSkyLayoutTest · universe | 用真实生成器造系统：手写系统容易与生成器的字段约定漂移。 |

### `VoidGalaxyMeshTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/VoidGalaxyMeshTest.kt`

> 「虚空星系的四边形建得对不对」的回归锁（BDD / TDD）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 31 | class | `VoidGalaxyMeshTest` | void · galaxy · mesh · test · 回归锁 · universe | 「虚空星系的四边形建得对不对」的回归锁（BDD / TDD）。 |
| 34 | fun | `VoidGalaxyMeshTest.sampleGalaxies` | sample · galaxies · 天球方向样本 · 一个朝 · VoidGalaxyMeshTest · universe | 天球方向样本：一个朝前、一个朝上（后者走切平面退化分支）。 |
| 224 | fun | `uvs` | uvs · 取模型里 · 列表 · universe | 取模型里的 UV 列表。 |
| 233 | fun | `colors` | colors · universe | 取模型里的顶点色列表。 |
| 242 | fun | `normals` | normals · universe | 取模型里的法线列表。 |

### `VoidSkyLayoutTest.kt`（测试）

`app/src/test/java/com/spacetraveler/universe/VoidSkyLayoutTest.kt`

> 「虚空档的天图摊得对不对」的回归锁（BDD / TDD）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `VoidSkyLayoutTest` | void · sky · layout · test · 回归锁 · universe | 「虚空档的天图摊得对不对」的回归锁（BDD / TDD）。 |
| 33 | fun | `VoidSkyLayoutTest.sampleCluster` | sample · cluster · 星系团样本 · 方向 · 产物一致 · VoidSkyLayoutTest · universe | 星系团样本（id 与方向都与 `ProceduralUniverse.clusterTargets` 的产物一致）。 |

## `warp`（11 文件 · 75 声明）

### `SystemBodyTargeting.kt`

`app/src/main/java/com/spacetraveler/warp/SystemBodyTargeting.kt`

> 系统内**星体**（恒星 / 行星）的锁定。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | object | `SystemBodyTargeting` | system · body · targeting · 星体 · 系统 · 恒星 · 行星 · 锁定 · warp | 系统内**星体**（恒星 / 行星）的锁定。 |
| 42 | fun | `SystemBodyTargeting.acquire` | acquire · SystemBodyTargeting · warp | 在瞄准锥里挑一个星体。 |

### `WarpExitBeacon.kt`

`app/src/main/java/com/spacetraveler/warp/WarpExitBeacon.kt`

> 跃迁 10 秒退出窗口期内的**目标信标**时间线（纯数据）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `WarpExitBeacon` | warp · exit · beacon · 目标信标 · 跃迁 · 秒退出窗口期 · 间线 · 纯数据 | 跃迁 10 秒退出窗口期内的**目标信标**时间线（纯数据）。 |
| 21 | val | `progress` | progress · warp |  |
| 63 | fun | `fromWindowSecondsLeft` | from · window · seconds · left · warp | 由窗口剩余秒数构造信标。 |
| 84 | fun | `eased` | eased · 缓入 · 半段几乎不动 · 半段拉开 · warp | 缓入：前半段几乎不动，后半段拉开 —— 像「目标在靠近导航圈」。 |

### `WarpLanding.kt`

`app/src/main/java/com/spacetraveler/warp/WarpLanding.kt`

> 退出跃迁时的**落点**：落在哪个行星系、离那颗中心天体多远、属于哪一层。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 55 | class | `LandingSite` | landing · site · 落点 · 退出跃迁 · warp | 退出跃迁时的**落点**：落在哪个行星系、离那颗中心天体多远、属于哪一层。 |
| 56 | val | `system` | system · warp |  |
| 57 | val | `centerDirection` | center · direction · warp |  |
| 58 | val | `distanceFromCenterAu` | distance · from · center · warp |  |
| 59 | val | `location` | location · warp |  |
| 60 | val | `capturedBy` | captured · warp |  |
| 90 | object | `WarpLanding` | warp · landing · 跃迁路径与超大型结构边缘的交汇点附近 · 落点解算 · 个行星系 | 落点解算：**跃迁路径与超大型结构边缘的交汇点附近**的那个行星系。 |
| 116 | fun | `WarpLanding.siteForArrival` | site · for · arrival · 抵达 · 某个结构目标 · 行星系 · 星系 · 星系团 · 落点 · WarpLanding | 抵达**某个结构目标（行星系 / 星系 / 星系团）时的落点：某个行星系的中心天体旁。 |
| 163 | fun | `WarpLanding.voidLocationFor` | void · location · for · （半路降档 / 拉杆取消）时，飞船所在的 · 半路降档 · 拉杆取消 · 虚空层级 · WarpLanding · warp | 没到目标就退出**（半路降档 / 拉杆取消）时，飞船所在的**虚空层级**。 |
| 186 | fun | `WarpLanding.landingDistanceAu` | landing · distance · 由系统 id 决定，0.05–0.3 AU · 由系统 · 决定 · WarpLanding · warp | 落点到中心天体的距离（AU），**由系统 id 决定，0.05–0.3 AU**。 |
| 206 | fun | `WarpLanding.edgeMemberOf` | edge · member · 边缘 · 结构 · WarpLanding · warp | 结构**边缘**里与航向夹角最小的成员。 |
| 224 | fun | `WarpLanding.edgeGalaxyOf` | edge · galaxy · WarpLanding · warp | 星系团边缘的成员星系。 |
| 234 | fun | `WarpLanding.edgeSystemOf` | edge · system · WarpLanding · warp | 星系边缘的成员行星系。 |
| 238 | fun | `WarpLanding.galaxiesOf` | galaxies · 平铺目标表里筛 · WarpLanding · warp | 某个团的成员星系（从平铺目标表里筛）。 |
| 242 | fun | `WarpLanding.systemsOf` | systems · 平铺目标表里筛 · WarpLanding · warp | 某个星系的成员行星系（从平铺目标表里筛）。 |
| 255 | fun | `WarpLanding.siteIn` | site · 组装一个落点 · WarpLanding · warp | 组装一个落点。 |
| 275 | fun | `WarpLanding.unitOrForward` | unit · forward · 方向归一化 · 同一约定 · WarpLanding · warp | 方向归一化；退化时退回 [Vec3.FORWARD]（与 `SystemSkyLayout` 同一约定）。 |

### `WarpSkyHandoff.kt`

`app/src/main/java/com/spacetraveler/warp/WarpSkyHandoff.kt`

> 跃迁途中的**天空交接**决策（纯数据，无 SDK）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | object | `WarpSkyHandoff` | warp · sky · handoff · 天空交接 · 跃迁途 · 决策 · 纯数据 | 跃迁途中的**天空交接**决策（纯数据，无 SDK）。 |
| 35 | class | `WarpSkyHandoff.Decision` | decision · WarpSkyHandoff · warp | 一帧的天空交接动作。 |
| 49 | class | `WarpSkyHandoff.ApproachImpostor` | approach · impostor · 加法 · WarpSkyHandoff · warp | 跃迁途中正前方的目标星系占位（加法 impostor，不是天空球）。 |
| 69 | fun | `WarpSkyHandoff.decide` | decide · 由飞行 · WarpSkyHandoff · warp | 由飞行/跃迁只读快照算出本帧动作。 |
| 130 | fun | `WarpSkyHandoff.approachProgress` | approach · progress · 窗口前接近进度 · 匹配段越短越接近 · WarpSkyHandoff · warp | 窗口前接近进度：匹配段越短越接近 1；尚未匹配则保持低进度。 |
| 145 | fun | `WarpSkyHandoff.approachHalfAngleDegrees` | approach · half · angle · degrees · 半角 · 远点小像素 · 近窗口可读盘面 · WarpSkyHandoff · warp | impostor 半角（度）：远点小像素 → 近窗口可读盘面，仍远小于到站恒星 14°。 |

### `WarpTargeting.kt`

`app/src/main/java/com/spacetraveler/warp/WarpTargeting.kt`

> 飞船**当前所处的宇宙层级**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `WarpLocation` | warp · location · 当前所处的宇宙层级 · 飞船 | 飞船**当前所处的宇宙层级**。 |
| 25 | val | `clusterId` | cluster · warp |  |
| 26 | val | `galaxyId` | galaxy · warp |  |
| 27 | val | `systemId` | system · warp |  |
| 39 | fun | `WarpLocation.describe` | describe · 一行说明 · 恒星系旁 · 星系 · 团内虚空 · 团外深空 · WarpLocation · warp | 一行说明：`恒星系旁` / `星系内` / `团内虚空` / `团外深空`。 |
| 56 | class | `WarpAim` | warp · aim | 一次捕获的结果。 |
| 57 | val | `target` | target · warp |  |
| 58 | val | `angularDistanceDegrees` | angular · distance · degrees · warp |  |
| 59 | val | `viaFallback` | via · fallback · warp |  |
| 89 | class | `WarpTargeting` | warp · targeting · 跃迁目标检索 · 瞄准锥 · 兜底锥 · 确认锥 · 层级优先级 | 跃迁目标检索：**8° 瞄准锥 + 60° 兜底锥 + 60° 确认锥 + 层级优先级**。 |
| 106 | fun | `WarpTargeting.targetById` | target · 查一个目标 · 查不到返回 · WarpTargeting · warp | 按 id 查一个目标；查不到返回 `null`。 |
| 127 | fun | `WarpTargeting.acquire` | acquire · 兜底检索 · WarpTargeting · warp | 在瞄准锥里找最该锁定的目标；锥内没有时退到**兜底检索**。 |
| 159 | fun | `WarpTargeting.acquireKind` | acquire · kind · 越过目标后重锁更大一级 · WarpTargeting · warp | 只在这一类结构里取最近的目标（**越过目标后重锁更大一级**用）。 |
| 183 | fun | `WarpTargeting.select` | select · WarpTargeting · warp | 在一个锥里挑最优目标。 |
| 228 | fun | `WarpTargeting.isWithinConfirmCone` | within · confirm · cone · 目标 · 确认锥 · 求原文 · 度视角空域 · WarpTargeting · warp | 目标是否在 60° 确认锥内（需求原文"前方 120 度视角空域"）。 |
| 232 | fun | `WarpTargeting.angleTo` | angle · 显示 · WarpTargeting · warp | 目标偏离船头的角距（度），HUD 显示"目标在后方 XX°"用。 |
| 250 | fun | `WarpTargeting.locationAfterArrival` | location · after · arrival · 抵达 · WarpTargeting · warp | 抵达 [target] 之后飞船处于哪一层。 |
| 295 | fun | `WarpTargeting.priorityOf` | priority · WarpTargeting · warp | 目标在当前层级下的捕获优先级；`null` = 该目标在这一层不该被自动捕获。 |

### `WarpTransit.kt`

`app/src/main/java/com/spacetraveler/warp/WarpTransit.kt`

> 跃迁时间线所处的阶段。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `WarpPhase` | warp · phase | 跃迁时间线所处的阶段。 |
| 51 | class | `WarpEvent` | warp · event · 发生了什么 · 一帧推进 | 一帧推进后**发生了什么**。 |
| 106 | class | `WarpTransit` | warp · transit · 只负责时间与相位 · 不碰动力学 · 不碰渲染 · 不知道星表 | 跃迁时间线：**只负责时间与相位**，不碰动力学、不碰渲染、不知道星表。 |
| 225 | fun | `WarpTransit.markOvershot` | mark · overshot · 到站 · 改判成 · 越过 · WarpTransit · warp | 把"到站"改判成"越过"：玩家到站时仍在越界档，说明他没减速。 |
| 252 | fun | `WarpTransit.relaunchTo` | relaunch · 升档真的发生的那一帧 · 越过目标 · WarpTransit · warp | 越过目标之后、**升档真的发生的那一帧**把瞄准换成更大一级结构。 |
| 273 | fun | `WarpTransit.setTarget` | set · target · 换一个锁定目标 · WarpTransit · warp | 换一个锁定目标。 |
| 291 | fun | `WarpTransit.begin` | begin · WarpTransit · warp | 开始跃迁时间线（对着已锁定的目标）。 |
| 310 | fun | `WarpTransit.tick` | tick · 推进一帧 · WarpTransit · warp | 推进一帧。 |
| 404 | fun | `WarpTransit.abort` | abort · 主动取消跃迁 · 拉回油门 · 按确认键 · WarpTransit · warp | 主动取消跃迁（拉回油门 / 按确认键）。 |
| 413 | fun | `WarpTransit.reset` | reset · 清空 · 抵达 · WarpTransit · warp | 清空（抵达 / 错过之后调用，让下一个目标可以重新锁定）。 |
| 418 | fun | `WarpTransit.resetToIdle` | reset · idle · 相位拨回 · WarpTransit · warp | 把相位拨回 IDLE 并清掉目标相关的一切。 |
| 434 | fun | `WarpTransit.clearArrivalGates` | clear · arrival · gates · 速度距离补偿 · 秒退出窗口 · WarpTransit · warp | 清掉抵达相关的三把门：加载等待、速度距离补偿、10 秒退出窗口。 |
| 442 | fun | `WarpTransit.missed` | missed · 记一次 · 越过目标 · WarpTransit · warp | 记一次"越过目标"。 |
| 453 | fun | `WarpTransit.statusText` | status · text · 一行状态文本 · WarpTransit · warp | 一行状态文本（HUD 用）。 |
| 510 | fun | `formatSeconds` | format · seconds · 秒数文本 · 一位小数 · warp | 秒数文本：一位小数。 |
| 514 | fun | `formatSeconds` | format · seconds · 秒数文本 · 版本 · 一位小数 · warp | 秒数文本（`Double` 版本）：一位小数。 |

### `WarpExitBeaconTest.kt`（测试）

`app/src/test/java/com/spacetraveler/warp/WarpExitBeaconTest.kt`

> 跃迁退出信标：窗口进度 → 半角 / 亮度。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 8 | class | `WarpExitBeaconTest` | warp · exit · beacon · test · 跃迁退出信标 · 窗口进度 · 半角 · 亮度 | 跃迁退出信标：窗口进度 → 半角 / 亮度。 |

### `WarpLandingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/warp/WarpLandingTest.kt`

> 落点解算（`WarpLanding`）的单测。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 34 | class | `WarpLandingTest` | warp · landing · test · 落点解算 · 单测 | 落点解算（`WarpLanding`）的单测。 |
| 55 | fun | `WarpLandingTest.systemsOf` | systems · WarpLandingTest · warp |  |
| 58 | fun | `WarpLandingTest.offsetOf` | offset · WarpLandingTest · warp | 成员相对结构中心的角距（度）。 |
| 62 | fun | `WarpLandingTest.isOnEdgeRing` | edge · ring · WarpLandingTest · warp | 成员是否落在结构最外那一圈里。 |

### `WarpSkyHandoffTest.kt`（测试）

`app/src/test/java/com/spacetraveler/warp/WarpSkyHandoffTest.kt`

> 跃迁天空交接：窗口提交程序化天、途中 impostor。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 12 | class | `WarpSkyHandoffTest` | warp · sky · handoff · test · 跃迁天空交接 · 窗口提交程序化天 | 跃迁天空交接：窗口提交程序化天、途中 impostor。 |

### `WarpTargetingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/warp/WarpTargetingTest.kt`

> 目标捕获的单测：**8° 瞄准锥 + 60° 兜底锥 + 60° 确认锥 + 层级优先级**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | class | `WarpTargetingTest` | warp · targeting · test · 瞄准锥 · 兜底锥 · 确认锥 · 层级优先级 | 目标捕获的单测：**8° 瞄准锥 + 60° 兜底锥 + 60° 确认锥 + 层级优先级**。 |
| 39 | fun | `WarpTargetingTest.directionAt` | direction · 方向 · WarpTargetingTest · warp | 构造一个与船头夹角为 [degrees] 的方向。 |
| 48 | fun | `WarpTargetingTest.target` | target · WarpTargetingTest · warp |  |

### `WarpTransitTest.kt`（测试）

`app/src/test/java/com/spacetraveler/warp/WarpTransitTest.kt`

> 跃迁时间线的单测：对齐 0.6 s → 充能 3.0 s → 跃迁 → 10 s 倒计时 → 抵达。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `WarpTransitTest` | warp · transit · test · 跃迁 · 倒计 · 抵达 | 跃迁时间线的单测：对齐 0.6 s → 充能 3.0 s → 跃迁 → 10 s 倒计时 → 抵达。 |
| 27 | fun | `WarpTransitTest.target` | target · WarpTransitTest · warp |  |
| 37 | fun | `WarpTransitTest.advance` | advance · 推进 · 一步 · WarpTransitTest · warp | 推进 [seconds] 秒（按 0.1 s 一步）。 |

## `window`（63 文件 · 631 声明）

### `EyeTrustGate.kt`

`app/src/main/java/com/spacetraveler/window/activity/EyeTrustGate.kt`

> 判档闸门的三态。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 10 | class | `EyeTrustPhase` | eye · trust · phase · window | 判档闸门的三态。 |
| 59 | class | `EyeTrustGate` | eye · trust · gate · 眼位可信闸门 · 判档 · window | 判档前的**眼位可信闸门**（带不对称防抖）。 |
| 60 | val | `hysteresisSeconds` | hysteresis · seconds · window |  |
| 82 | fun | `EyeTrustGate.update` | update · EyeTrustGate · window | 推进一帧并给出本帧是否允许判档。 |
| 122 | fun | `EyeTrustGate.reset` | reset · 复位到保守初值 · EyeTrustGate · window | 复位到保守初值。 |
| 135 | val | `DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS` | default · eye · trust · hysteresis · seconds · window | 判档恢复所需的连续可信时长（秒）。 |

### `GazeDirectionSmoother.kt`

`app/src/main/java/com/spacetraveler/window/activity/GazeDirectionSmoother.kt`

> 注视方向的一阶低通平滑（**纯逻辑**，可在 JVM 单测里把时间常数钉死）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 44 | class | `GazeDirectionSmoother` | gaze · direction · smoother · 纯逻辑 · window | 注视方向的一阶低通平滑（**纯逻辑**，可在 JVM 单测里把时间常数钉死）。 |
| 45 | val | `timeConstantSeconds` | time · constant · seconds · window |  |
| 59 | fun | `GazeDirectionSmoother.update` | update · 推进一帧 · GazeDirectionSmoother · window | 推进一帧。 |
| 108 | fun | `GazeDirectionSmoother.current` | current · 调试读数 · 没收到过有效输入 · GazeDirectionSmoother · window | 当前平滑方向（调试读数用）；还没收到过有效输入时为 `null`。 |
| 116 | fun | `GazeDirectionSmoother.reset` | reset · 清空历史 · 一次 · 直接吸附 · GazeDirectionSmoother · window | 清空历史：下一次 [update] 直接吸附。 |
| 126 | fun | `normalizedOrNull` | normalized · null · 归一化 · 向量 · window | 归一化；长度过小或含非有限值时返回 `null`（而不是 NaN 向量）。 |
| 138 | val | `DEFAULT_GAZE_SMOOTHING_SECONDS` | default · gaze · smoothing · seconds · window | 默认时间常数（秒）。 |
| 146 | val | `SNAP_ALPHA` | snap · alpha · window | 直接吸附的阈值（α ≥ 0.99 ⇒ `Δ` ≥ 4.6τ ≈ 0.92 s）。 |
| 153 | val | `ANGLE_EPSILON_RAD` | angle · epsilon · rad · 夹角 · 弧度 · window | 视为"方向已重合"的夹角（弧度）：1e-4 rad ≈ 0.006°，远小于任何有意义的判定精度。 |

### `WindowActivityCulling.kt`

`app/src/main/java/com/spacetraveler/window/activity/WindowActivityCulling.kt`

> 一扇舷窗（以及窗内那一套世界）在**头朝向**坐标系里的活跃度档位。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | class | `WindowActivityTier` | window · activity · tier · 头朝向 · 一扇舷窗 | 一扇舷窗（以及窗内那一套世界）在**头朝向**坐标系里的活跃度档位。 |
| 58 | class | `WindowActivityConfig` | window · activity · config | 活跃度判定的参数表。 |
| 59 | val | `halfHorizontalFovDeg` | half · horizontal · fov · deg · window |  |
| 60 | val | `marginDeg` | margin · deg · window |  |
| 61 | val | `stereoMarginDeg` | stereo · margin · deg · window |  |
| 62 | val | `exitHysteresisDeg` | exit · hysteresis · deg · window |  |
| 63 | val | `gazeHalfAngleDeg` | gaze · half · angle · deg · window |  |
| 96 | fun | `windowAngleFromForwardDeg` | window · angle · from · forward · deg · 计算 · 夹角 | 计算「从眼睛看出去，这扇窗离头朝向最近的那一点」的夹角（度）。 |
| 176 | fun | `shouldEvaluateActivityTiers` | should · evaluate · activity · tiers · window | 判档的前置闸门：本帧的眼位 / 前向是否可信。 |
| 197 | class | `WindowActivityTracker` | window · activity · tracker · 带迟滞 · 纯逻辑 · 单测 | 逐窗的档位判定器（**带迟滞**，纯逻辑、可在 JVM 单测）。 |
| 226 | fun | `WindowActivityTracker.updateConfig` | update · config · 换一套判定参数 · 平板开关 · WindowActivityTracker · window | 换一套判定参数（平板开关 / P 值变化时调用）。 |
| 249 | fun | `WindowActivityTracker.update` | update · WindowActivityTracker · window | 给一扇窗判档。 |
| 283 | fun | `WindowActivityTracker.tierOf` | tier · 没判过 · WindowActivityTracker · window | 最近一次给该窗判出的档位；没判过时为 `null`。 |
| 286 | fun | `WindowActivityTracker.clear` | clear · 清空全部历史 · 强制档切回自动 · WindowActivityTracker · window | 清空全部历史（强制档切回自动时用，避免用旧迟滞挡住新判定）。 |
| 298 | fun | `WindowActivityTracker.forget` | forget · WindowActivityTracker · window | 忘掉一扇窗的历史（窗被删时调用）。 |
| 308 | fun | `WindowActivityTracker.updateGazeMembership` | update · gaze · membership · 推进 · WindowActivityTracker · window | 推进（必要时新建）该窗的注视成员资格，返回本帧是否在锥内。 |
| 324 | fun | `angleBetweenDegrees` | angle · between · degrees · window | 两个方向的夹角（度）。 |
| 333 | val | `CORNER_SIGNS` | corner · signs · window | 四个角的正负号组合（避免在热路径里构造 List）。 |
| 341 | val | `RAY_PARALLEL_EPSILON` | ray · parallel · epsilon · window | 射线与窗面平行的判据。 |
| 349 | val | `DEFAULT_HALF_HORIZONTAL_FOV_DEG` | default · half · horizontal · fov · deg · window | 猜测的水平半 FOV（度）。 |
| 352 | val | `DEFAULT_MARGIN_DEG` | default · margin · deg · 视锥外扩半角 · window | R：视锥外扩半角（度）。 |
| 355 | val | `DEFAULT_STEREO_MARGIN_DEG` | default · stereo · margin · deg · 立体余量 · 处约 · window | 立体余量（度）：IPD 6.3 cm 在 1 m 处约 3.6°，取 4° 覆盖更近距离的窗。 |
| 358 | val | `DEFAULT_EXIT_HYSTERESIS_DEG` | default · exit · hysteresis · deg · 迟滞 · 转头 · 迟一帧 · window | 迟滞（度）：3° ≈ 阈值附近的手指级抖动，足够挡住抖动又不会让"转头"迟一帧。 |
| 366 | val | `DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING` | default · gaze · half · angle · deg · eye · tracking · 无眼动数据 · 注视区半角 · 模拟器 | 注视区半角（度），**无眼动数据**时用（模拟器 / 真机不给眼动）。 |
| 375 | val | `DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING` | default · gaze · half · angle · deg · with · eye · tracking · 有眼动数据 · 注视区半角 | 注视区半角（度），**有眼动数据**时用。 |

### `WorldContentTier.kt`

`app/src/main/java/com/spacetraveler/window/activity/WorldContentTier.kt`

> 世界级内容的档位**（ADR-0017 Phase 4 的「B 档视觉降档」）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `WorldContentTier` | world · content · tier · 档视觉降档 · window | 世界级内容的档位**（ADR-0017 Phase 4 的「B 档视觉降档」）。 |
| 68 | class | `WorldContentTierGate` | world · content · tier · gate · 逐窗 · 世界级 · 档位汇总成 · 档位 · 纯逻辑 · window | 把**逐窗**档位汇总成**世界级**档位（纯逻辑，可在 JVM 单测里把停留时间钉死）。 |
| 69 | val | `holdSeconds` | hold · seconds · window |  |
| 84 | fun | `WorldContentTierGate.update` | update · 推进一帧 · WorldContentTierGate · window | 推进一帧。 |
| 117 | fun | `WorldContentTierGate.reset` | reset · 清空计 · 切设置 · 重建场景后调 · WorldContentTierGate · window | 清空计时：下一次要重新数满 [holdSeconds]（切设置 / 重建场景后调用）。 |
| 129 | class | `SkyLayerVisibility` | sky · layer · visibility · 该不该可见 · 星点 · 晕圈 · window | 星点 / 晕圈 / 轻量星点三层在某一档位下**该不该可见**。 |
| 130 | val | `fullStarPoints` | full · star · points · window |  |
| 131 | val | `starHalos` | star · halos · window |  |
| 132 | val | `lightStarPoints` | light · star · points · window |  |
| 161 | fun | `skyLayerVisibility` | sky · layer · visibility · 唯一 · 纯函数 · 见性判定 · 权威 · window | 由档位算出三层的可见性（纯函数：可见性判定的**唯一**权威）。 |
| 192 | val | `DEFAULT_WORLD_LIGHT_HOLD_SECONDS` | default · world · light · hold · seconds · 降档前必须先持续 · 没有注视窗 · 默认秒数 · window | 降档前必须先持续「没有注视窗」的默认秒数。 |

### `FlightViewportLayout.kt`

`app/src/main/java/com/spacetraveler/window/demo/FlightViewportLayout.kt`

> 「整墙观察窗」：把**前墙几乎整面**开成一扇舷窗，作为飞船的船头。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 39 | fun | `installFlightViewport` | install · flight · viewport · 前墙几乎整面 · 整墙观察窗 · 墙几乎整面 · 开成一扇舷窗 · window | 「整墙观察窗」：把**前墙几乎整面**开成一扇舷窗，作为飞船的船头。 |
| 90 | fun | `chamferedRectangle` | chamfered · rectangle · window | 以原点为中心的切角矩形轮廓（逆时针）。 |
| 104 | val | `TAG_FLIGHT_VIEWPORT` | tag · flight · viewport · window |  |
| 107 | val | `CORNER_CUT_RATIO` | corner · cut · ratio · 倒角 · 圆角 · window | 切角长度占短边的比例：0.18 让角部看起来像"倒角"而不是"圆角"。 |
| 110 | val | `WALL_EDGE_MARGIN_M` | wall · edge · margin · window | 窗边与墙边的最小离距（米）：5 cm，与吸附规则的边距一致。 |
| 118 | val | `MIN_HALF_EXTENT_M` | min · half · extent · window | 墙面能开口的最小半尺寸（米）。 |
| 121 | fun | `round2` | round2 · 日志保留两位小数 · window | 日志保留两位小数（米）。 |

### `MarkedWallViewport.kt`

`app/src/main/java/com/spacetraveler/window/demo/MarkedWallViewport.kt`

> 「整墙标点几何窗」：把一面墙的**实际可用范围**撒成一圈标点，取凸包当作舷窗轮廓。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 37 | fun | `installMarkedWallViewport` | install · marked · wall · viewport · 实际可用范围 · 整墙标点几何窗 · 一面墙 · 撒成一圈标点 · window | 「整墙标点几何窗」：把一面墙的**实际可用范围**撒成一圈标点，取凸包当作舷窗轮廓。 |
| 89 | val | `WALL_EDGE_MARGIN_M` | wall · edge · margin · window | 墙边到窗边的最小留白（米）：5 cm，与吸附规则的边距一致。 |
| 91 | val | `TAG_MARKED_VIEWPORT` | tag · marked · viewport · window |  |
| 94 | fun | `round2` | round2 · 日志保留两位小数 · window | 日志保留两位小数（米）。 |

### `MultiPortholeLayout.kt`

`app/src/main/java/com/spacetraveler/window/demo/MultiPortholeLayout.kt`

> 一扇已摆进注册表的测试舷窗。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | class | `PlacedPorthole` | placed · porthole · window | 一扇已摆进注册表的测试舷窗。 |
| 29 | val | `id` | window |  |
| 30 | val | `label` | label · window |  |
| 31 | val | `attachedToWall` | attached · wall · window |  |
| 39 | class | `MultiPortholeLayoutResult` | multi · porthole · layout · result · window | 多舷窗测试布置的结果。 |
| 51 | fun | `MultiPortholeLayoutResult.describe` | describe · 一次性打进日志 · MultiPortholeLayoutResult · window | 一句话摘要（一次性打进日志，便于对着截图核对）。 |
| 92 | fun | `installObservationPortholes` | install · observation · portholes · 尺寸适中 · 五向观察舷窗 · 天顶 · 地面 · 左墙 · 右墙 · 尺寸适 | 五向观察舷窗**：天顶 / 地面 / 左墙 / 右墙 / 后墙，各一扇**尺寸适中**的窗。 |
| 144 | fun | `installMultiPortholeLayout` | install · multi · porthole · layout · 上下左右前后 · 多舷窗测试布置 · 左右 · 六个面 · window | 多舷窗测试布置：把不同形状的舷窗装到**上下左右前后**六个面上，检验同时开多扇窗的效果。 |
| 171 | fun | `placeSlots` | place · slots · window | 把一组槽位逐个装到对应的承载面上。 |
| 201 | class | `DemoSlot` | demo · slot · 一个测试位置 · 哪种形状 · window | 一个测试位置：要装在哪一类面上、用哪种形状。 |
| 204 | interface | `ShapeSpec` | shape · spec · 形状规格 · 描述 · 多大 · 几条边 · 落点由面决定 · window | 形状规格：只描述"多大、几条边"，落点由面决定。 |
| 206 | class | `ShapeSpec.Polygon` | polygon · 正多边形 · 边数 · 接圆半径 · ShapeSpec · window | 正多边形：边数 + 外接圆半径（米）。 |
| 209 | class | `ShapeSpec.Circle` | circle · 半径 · ShapeSpec · window | 圆：半径（米）。 |
| 212 | class | `ShapeSpec.Ellipse` | ellipse · 椭圆 · 半长轴 · 半短轴 · ShapeSpec · window | 椭圆：半长轴 + 半短轴（米）。 |
| 215 | fun | `ShapeSpec.outerRadiusM` | outer · radius · 个形状 · 距离 · ShapeSpec · window | 这个形状"从中心到最远点"的距离（米），用于留出边框与墙面边距。 |
| 232 | val | `OBSERVATION_SLOTS` | observation · slots · 默认房间布置 · 五向观察窗表 · 不含前墙 · window | 默认房间布置**用的五向观察窗表（不含前墙）。 |
| 255 | val | `DEMO_SLOTS` | demo · slots · 六向各一扇 · 测试布置表 · window | 测试布置表：**六向各一扇**。 |
| 265 | fun | `placeAttached` | place · attached · window | 在一个承载面上装一扇真实舷窗。 |
| 295 | fun | `placeFloatingGlass` | place · floating · glass · 不贴墙 · 造一扇 · 真实舷窗 · window | 造一扇**不贴墙**的真实舷窗：窗面只会是玻璃。 |
| 321 | fun | `centroidOf` | centroid · window | 形状在某面平面坐标里的有效重心。 |
| 325 | fun | `isFinite` | finite · window | `Point2` 分量是否为有限值（退化轮廓会产生 NaN，不能写进记录）。 |
| 333 | fun | `buildShape` | build · shape · 按规格造形状 · 心放 · 平面坐标 · window | 按规格造形状，中心放在 [center]（平面坐标，米）。 |
| 363 | fun | `spawnPointOn` | spawn · point · 平面坐标 · window | 窗心在承载面上的落点（平面坐标，米）。 |
| 382 | val | `PLAYER_EYE_HEIGHT_M` | player · eye · height · 玩家眼睛离地高度 · window | 玩家眼睛离地高度（米）。 |
| 390 | val | `FLOOR_CEILING_FORWARD_M` | floor · ceiling · forward · 地板 · window | 地板 / 天花板舷窗沿玩家前方偏移的距离（米）。 |
| 398 | val | `FRAME_BAND_RESERVE_M` | frame · band · reserve · 边框带宽度预留 · window | 边框带宽度预留（米）。 |
| 401 | val | `SURFACE_EDGE_MARGIN_M` | surface · edge · margin · 一致 · window | 窗边到面边的最小留白（米）：与吸附规则里的 5 cm 一致。 |
| 411 | val | `FREE_STANDING_FRAME` | free · standing · frame · window | 悬浮玻璃对照窗的空中坐标系。 |
| 422 | val | `FLOATING_SAMPLE_X_M` | floating · sample · 坐标 · 玩家右前方 · window | 悬浮对照窗的位置（米，Stage 坐标）：玩家右前方、略低于视线。 |
| 423 | val | `FLOATING_SAMPLE_Y_M` | floating · sample · window |  |
| 424 | val | `FLOATING_SAMPLE_Z_M` | floating · sample · window |  |
| 426 | val | `TAG_MULTI_PORTHOLE` | tag · multi · porthole · window |  |

### `WallMarkerOutline.kt`

`app/src/main/java/com/spacetraveler/window/demo/WallMarkerOutline.kt`

> 「标点几何整墙窗」的**采样规则**（纯 Kotlin，不碰 SDK，可脱离模拟器单测）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 44 | fun | `markedWallSamplePoints` | marked · wall · sample · points · 确有墙皮 · window | 在墙面矩形范围内撒点并挑出"确有墙皮"的那些。 |
| 75 | fun | `markedWallOutline` | marked · wall · outline · window | 由采样点直接得到整墙窗轮廓（逆时针）；点数不足时返回 `null`。 |
| 85 | val | `MARKER_COLUMNS` | marker · columns · window | 沿墙面水平方向的采样列数。 |
| 93 | val | `MARKER_ROWS` | marker · rows · window | 沿墙面竖直方向的采样行数。 |
| 101 | val | `PATCH_COVERAGE_MARGIN_M` | patch · coverage · margin · window | 判断采样点是否压在墙皮上时允许的缝（米）。 |

### `PortholeEditorState.kt`

`app/src/main/java/com/spacetraveler/window/editing/PortholeEditorState.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 47 | class | `PortholeEditorState` | porthole · editor · state · window | 设置平板的状态与动作（Compose 侧）。 |
| 48 | val | `registry` | registry · window |  |
| 49 | val | `session` | session · window |  |
| 50 | val | `spawnHost` | spawn · host · window |  |
| 51 | val | `spawnCenterM` | spawn · center · window |  |
| 153 | fun | `PortholeEditorState.nextShapeOutline` | next · shape · outline · 一次 · 新建 · 叠加 · PortholeEditorState · window | 下一次「新建 / 叠加」会用到的图元轮廓（原点为中心，米）。 |
| 165 | fun | `PortholeEditorState.startNewWindow` | start · new · window · 新建一扇 · PortholeEditorState | 「新建一扇」：先结束上一扇的编辑，再以当前参数建一扇新的虚拟舷窗。 |
| 173 | fun | `PortholeEditorState.addShapeToCurrent` | add · shape · current · 叠加一块 · 集由几何层算 · PortholeEditorState · window | 「叠加一块」：往当前编辑中的窗里再叠一个图元（并集由几何层算）。 |
| 184 | fun | `PortholeEditorState.removeLastShape` | remove · last · shape · PortholeEditorState · window | 删除当前窗最后一个图元。 |
| 204 | fun | `PortholeEditorState.confirm` | confirm · 图形确定 · 取消确定 · PortholeEditorState · window | 「图形确定」：校验并集连通，通过后仍是虚拟窗（可取消确定）。 |
| 209 | fun | `PortholeEditorState.unconfirm` | unconfirm · 取消确定 · 回到编辑态 · PortholeEditorState · window | 「取消确定」：回到编辑态。 |
| 214 | fun | `PortholeEditorState.discard` | discard · 取消保存 · 虚拟窗直接消失 · PortholeEditorState · window | 「取消保存」：虚拟窗直接消失。 |
| 219 | fun | `PortholeEditorState.merge` | merge · 融合保存 · PortholeEditorState · window | 「融合保存」：把同平面上重叠的一组窗并成一扇真实窗。 |
| 245 | fun | `PortholeEditorState.focusRecord` | focus · record · 全部舷窗 · PortholeEditorState · window | 从「全部舷窗」列表里选中一扇继续编辑。 |
| 259 | fun | `PortholeEditorState.selectReal` | select · real · 选中一扇真实舷窗 · 供复制 · PortholeEditorState · window | 选中一扇真实舷窗（供复制）。 |
| 264 | fun | `PortholeEditorState.copySelectedReal` | copy · selected · real · PortholeEditorState · window | 「复制选中的真实窗」：复制成虚拟窗并进入编辑（非凸轮廓会被简化成凸包）。 |
| 286 | fun | `PortholeEditorState.setThickness` | set · thickness · 换边框粗细 · 新窗默认值 · 显示 · PortholeEditorState · window | 换边框粗细（只影响当前窗；没有当前窗时只改"新窗默认值"的显示）。 |
| 291 | fun | `PortholeEditorState.setColor` | set · color · 换边框颜色 · PortholeEditorState · window | 换边框颜色。 |
| 297 | fun | `PortholeEditorState.applyStyle` | apply · style · PortholeEditorState · window | ────────────────────────── 内部 ────────────────────────── |
| 308 | fun | `PortholeEditorState.buildPolygonOrCircle` | build · polygon · circle · 造圆 · PortholeEditorState · window | 按当前参数造一个图元：`polygonSideCount == 0` 时造圆。 |
| 316 | fun | `PortholeEditorState.rotationRadians` | rotation · radians · PortholeEditorState · window | 面板上的旋转角是度，几何层要弧度：换算只在这里做一次，避免两处各写一遍。 |
| 319 | fun | `PortholeEditorState.addShape` | add · shape · PortholeEditorState · window | 把图元加进编辑中的窗；没有编辑中的窗就新建一扇。 |
| 348 | fun | `buildShape` | build · shape · 按参数造图元 · window | 按参数造图元。 |
| 375 | fun | `nextShapeCenter` | next · shape · center · window | 新图元的落点。 |
| 382 | fun | `describeConfirm` | describe · confirm · 图形确定 · window | 「图形确定」的结果翻译成一句给玩家看的话。 |
| 396 | fun | `describeMergeFailure` | describe · merge · failure · window | 融合被拒时告诉玩家缺什么。 |
| 410 | val | `DEFAULT_POLYGON_SIDE_COUNT` | default · polygon · side · count · 六边形 · window | 新建图元的默认边数：六边形（墙面比例最自然的一档）。 |
| 418 | val | `DEFAULT_SHAPE_RADIUS_M` | default · shape · radius · window | 新建图元的默认半径（米）。 |
| 426 | val | `ADDED_SHAPE_STEP_M` | added · shape · step · 错开步长 · window | 叠加图元时沿 `x` 的错开步长（米）。 |

### `PortholeTexts.kt`

`app/src/main/java/com/spacetraveler/window/editing/PortholeTexts.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | fun | `label` | label · window | 边框颜色的中文名。 |
| 30 | fun | `label` | label · 三档一一 · window | 舷窗状态的中文名（与 `PortholeState` 的三档一一对应）。 |
| 38 | fun | `label` | label · 形状类型 · 不含尺寸 · window | 单个图元的中文名（形状类型，不含尺寸）。 |
| 51 | fun | `isNearlyCircle` | nearly · circle · 椭圆 · window | 椭圆是否"就是圆"。 |
| 62 | fun | `shapeSummary` | shape · summary · window | 一扇窗的形状摘要：单图元给形状名，多图元给块数，真实窗给轮廓点数。 |
| 71 | fun | `attachmentLabel` | attachment · label · 区分 · 悬浮 · window | 吸附状态摘要：只区分"在墙上/悬浮"，具体哪面墙不在列表里展开。 |
| 79 | fun | `formatCentimeters` | format · centimeters · 面板上不显示小数 · window | 米 → 厘米的文字（面板上不显示小数）。 |

### `PortholeModel.kt`

`app/src/main/java/com/spacetraveler/window/model/PortholeModel.kt`

> 墙面平面的标识。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `PlaneId` | plane · window | 墙面平面的标识。 |
| 30 | class | `HostPlane` | host · plane · 纯数据 · 不含 · 类型 · window | 舷窗当前吸附的那面墙（纯数据，不含 SDK 类型）。 |
| 31 | val | `planeId` | plane · window |  |
| 32 | val | `halfWidthM` | half · width · window |  |
| 33 | val | `halfHeightM` | half · height · window |  |
| 40 | fun | `HostPlane.contains` | contains · HostPlane · window | 平面上的点是否落在这面墙的矩形范围内。 |
| 52 | class | `FrameThickness` | frame · thickness · 边框粗细档 · window | 边框粗细档（ADR-0006 D5）。 |
| 68 | class | `FrameColor` | frame · color · 边框颜色 · window | 边框颜色（ADR-0006 D5）。 |
| 81 | class | `PortholeStyle` | porthole · style · 边框样式 · 粗细 · 颜色 · window | 边框样式 = 粗细 × 颜色。 |
| 82 | val | `thickness` | thickness · window |  |
| 83 | val | `color` | color · window |  |
| 91 | class | `PortholeState` | porthole · state · 舷窗状态 · window | 舷窗状态（ADR-0006 D6）。 |
| 117 | class | `PortholeRecord` | porthole · record · 不含任何 · 类型 · 脱离模拟器单测 · window | 一扇舷窗的逻辑状态（不含任何 SDK 类型，可脱离模拟器单测）。 |
| 118 | val | `id` | window |  |
| 119 | val | `state` | state · window |  |
| 120 | val | `shapes` | shapes · window |  |
| 121 | val | `outline` | outline · window |  |
| 122 | val | `style` | style · window |  |
| 123 | val | `host` | host · window |  |
| 124 | val | `anchor` | anchor · window |  |

### `CopyPage.kt`

`app/src/main/java/com/spacetraveler/window/pages/CopyPage.kt`

> 复制真实窗页：选一扇真实窗，复制成可编辑的虚拟窗。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 44 | fun | `PortholeCopyPage` | porthole · copy · page · 复制真实窗页 · 选一扇真实窗 · window | 复制真实窗页：选一扇真实窗，复制成可编辑的虚拟窗。 |
| 106 | fun | `RealRecordRow` | real · record · row · 左侧单选圆圈 · window | 一行可复制的真实舷窗：左侧单选圆圈，选中时填强调色。 |

### `FramePage.kt`

`app/src/main/java/com/spacetraveler/window/pages/FramePage.kt`

> 边框样式页：粗细三档 × 颜色四选。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 43 | fun | `PortholeFramePage` | porthole · frame · page · 边框样式页 · 粗细三档 · 颜色四选 · window | 边框样式页：粗细三档 × 颜色四选。 |
| 106 | fun | `ThicknessTile` | thickness · tile · window | 一档粗细的样例：一条粗细等于该档边框的横条。 |
| 155 | fun | `ColorSwatchTile` | color · swatch · tile · 一枚颜色色块 · window | 一枚颜色色块：选中的那枚加一圈白环 + 勾。 |

### `ListPage.kt`

`app/src/main/java/com/spacetraveler/window/pages/ListPage.kt`

> 全部舷窗页：点一行就选中它继续编辑（真实窗只能复制）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 42 | fun | `PortholeListPage` | porthole · list · page · 全部舷窗页 · window | 全部舷窗页：点一行就选中它继续编辑（真实窗只能复制）。 |
| 94 | fun | `RecordRow` | record · row · 一行舷窗记录 · 编号 · 状态 · 吸附情况 · window | 一行舷窗记录：编号、形状摘要、状态、吸附情况。 |

### `OverviewPage.kt`

`app/src/main/java/com/spacetraveler/window/pages/OverviewPage.kt`

> 概览页：当前对象卡片 + 五个功能入口。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 52 | fun | `PortholeOverviewPage` | porthole · overview · page · 概览页 · window | 概览页：当前对象卡片 + 五个功能入口。 |
| 127 | fun | `CurrentObjectCard` | current · object · card · 左轮廓预览 · window | 当前编辑对象卡片：左轮廓预览、右状态摘要。 |

### `PageFormat.kt`

`app/src/main/java/com/spacetraveler/window/pages/PageFormat.kt`

> 页面上**共用的语义映射与参数区间**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | fun | `uiColor` | color · 舷窗状态 · 界面颜色 · window | 舷窗状态 → 界面颜色（与 3D 场景里的状态色语义一致）。 |
| 31 | fun | `uiColor` | color · 边框颜色 · 界面颜色 · window | 边框颜色 → 界面颜色。 |
| 40 | fun | `contrastTextColor` | contrast · text · color · window | 色块上的勾用什么颜色：亮底用深色，暗底用白。 |
| 47 | fun | `pendingShapeLabel` | pending · shape · label · 图元名 · 正多边形 · window | 图元名：3–8 正多边形 / 圆。 |
| 53 | val | `MIN_RADIUS_M` | min · radius · 尺寸滑块下限 · 半径 · window | 尺寸滑块下限（米）：10 cm 半径，再小在墙上认不出形状。 |
| 56 | val | `MAX_RADIUS_M` | max · radius · 尺寸滑块上限 · 半径 · window | 尺寸滑块上限（米）：60 cm 半径。 |
| 59 | val | `MAX_ROTATION_DEG` | max · rotation · deg · 旋转滑块上限 · 一圈 · window | 旋转滑块上限（度）：一圈。 |
| 62 | fun | `toFraction` | fraction · 归一化到 · 平台 · 接受归一化值 · window | 归一化到 0..1（平台 `Slider` 只接受归一化值，区间映射放在这里）。 |
| 66 | fun | `fromFraction` | from · fraction · window | 把 0..1 映射回区间内的实际值。 |

### `PageScaffold.kt`

`app/src/main/java/com/spacetraveler/window/pages/PageScaffold.kt`

> 六个页面共用的排版零件：页面骨架、预览块、带标签滑块、空状态卡片。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 62 | fun | `PortholeScaffold` | porthole · scaffold · 固定 · 可滚动 · 页面骨架 · 顶部导航栏 · 滚动 · 容区 · window | 页面骨架：**固定**的顶部导航栏 + **可滚动**的内容区。 |
| 95 | fun | `PreviewPanel` | preview · panel · 大预览块 · 深色玻璃底 · 轮廓 · window | 大预览块：深色玻璃底 + 轮廓。 |
| 127 | fun | `LabeledSlider` | labeled · slider · 左标题 · 滑块 · 右数值 · window | 带标签的滑块：左标题、中滑块、右数值。 |
| 163 | fun | `EmptyStateCard` | empty · state · card · 空状态卡片 · 标题 · window | 空状态卡片：标题 + 一句去哪儿做。 |

### `PortholeApp.kt`

`app/src/main/java/com/spacetraveler/window/pages/PortholeApp.kt`

> 舷窗应用的页面装配：分发到六个子页，外加"房间还在扫描"的过渡页。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 54 | fun | `PortholeApp` | porthole · app · window | 舷窗应用主入口。 |
| 79 | fun | `PortholeAppLoading` | porthole · app · loading · 告诉玩家 · window | 房间还在扫描时的舷窗应用：告诉玩家"在等什么"，而不是给一块空白。 |

### `PortholePage.kt`

`app/src/main/java/com/spacetraveler/window/pages/PortholePage.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | class | `PortholePage` | porthole · page · window | 舷窗应用内部的页面（平板上的第三级）。 |

### `PortholePreview.kt`

`app/src/main/java/com/spacetraveler/window/pages/PortholePreview.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 38 | fun | `PortholeSilhouettePreview` | porthole · silhouette · preview · 舷窗轮廓预览 · 一块 · 小图 · window | 舷窗轮廓预览：一块「看得懂形状和边框」的小图。 |
| 103 | fun | `drawEmptyPlaceholder` | draw · empty · placeholder · 虚线圆 · 一句提示 · window | 没有可用轮廓时的占位：虚线圆 + 一句提示。 |

### `SavePage.kt`

`app/src/main/java/com/spacetraveler/window/pages/SavePage.kt`

> 保存与融合页：把两级状态迁移画清楚，并按当前状态给出可点的动作。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 36 | fun | `PortholeSavePage` | porthole · save · page · window | 保存与融合页：把两级状态迁移画清楚，并按当前状态给出可点的动作。 |
| 117 | fun | `SaveStepStrip` | save · step · strip · 三步状态条 · 编辑 · 图形确定 · 融合保存 · window | 三步状态条：编辑中 → 图形确定 → 融合保存。 |
| 166 | fun | `SaveExplanation` | save · explanation · 说明 · window | 当前状态的一句话解释（比状态条更细，说明"下一步能做什么"）。 |
| 188 | val | `SAVE_STEP_LABELS` | save · step · labels · window | 保存页三步的文字（顺序就是状态机顺序）。 |

### `ShapePage.kt`

`app/src/main/java/com/spacetraveler/window/pages/ShapePage.kt`

> 形状与尺寸页：图元类型网格 + 尺寸/旋转滑块 + 三个动作（新建 / 叠加 / 删除）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 50 | fun | `PortholeShapePage` | porthole · shape · page · 图元类型网格 · 尺寸 · 旋转滑块 · 三个动作 · 新建 · 叠加 · 删除 | 形状与尺寸页：图元类型网格 + 尺寸/旋转滑块 + 三个动作（新建 / 叠加 / 删除）。 |
| 158 | fun | `ShapeChoiceTile` | shape · choice · tile · 一枚图元选择块 · window | 一枚图元选择块：上面画该形状的轮廓，下面是名字。 |
| 191 | fun | `drawShapeGlyph` | draw · shape · glyph · 画一个正多边形 · 接圆半径 · 朝向约定无关 · 表达 · 几边形 · window | 画一个正多边形/圆的轮廓图标（与外接圆半径、朝向约定无关，只表达"几边形"）。 |

### `MeshRebuildProbe.kt`

`app/src/main/java/com/spacetraveler/window/probe/MeshRebuildProbe.kt`

> R3 探针：**编辑期反复重建 `MeshResource` 到底有多贵、旧资源要不要手动释放**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 55 | val | `ITERATION_COUNT` | iteration · count · window | 每个模式重复多少次。 |
| 58 | val | `PROBE_BAND_WIDTH_M` | probe · band · width · 边框宽度 · 取中间档 · window | 边框宽度（米）：取中间档 7 cm。 |
| 61 | val | `PROBE_POSITION` | probe · position · 探针方板 · 右前方 · 避开正前方 · 窗口 · 探针 · window | 探针方板在 Stage 里的位置（米）：右前方，避开正前方 2D 窗口与 R1/R2 探针。 |
| 63 | val | `TAG_MESH_PROBE` | tag · mesh · probe · window |  |
| 66 | class | `IterationCost` | iteration · cost · window | 一次迭代的耗时分解（纳秒转毫秒后写入日志）。 |
| 67 | val | `geometryMillis` | geometry · millis · window |  |
| 68 | val | `resourceMillis` | resource · millis · window |  |
| 69 | val | `triangles` | triangles · window |  |
| 79 | fun | `runMeshRebuildProbe` | run · mesh · rebuild · probe · 跑完 · 三种重建方式 · window | 跑完 A/B/C 三种重建方式。 |
| 120 | fun | `runModeA` | run · mode · 模式 · 不关闭旧 · window | 模式 A：每次新建资源，不关闭旧的。 |
| 144 | fun | `runModeB` | run · mode · 模式 · 显式 · window | 模式 B：每次新建资源，显式 `close()` 旧的。 |
| 169 | fun | `runModeC` | run · mode · 模式 · 一次建好 · 原地换顶点 · window | 模式 C：一次建好，之后 `replaceWithMeshModel` 原地换顶点。 |
| 209 | fun | `logSummary` | log · summary · 均值 · 大值 · 堆增量 · window | 打一个模式的汇总：均值 / 最大值 / native 堆增量。 |
| 247 | fun | `buildProbeGeometry` | build · probe · geometry · 造一份 · 真实舷窗规模 · window | 造一份"真实舷窗规模"的轮廓并三角化成边框带。 |
| 272 | fun | `toMeshModel` | mesh · model · 三角形列表转成 · 法线 · window | 把三角形列表转成 `MeshModel`（每个三角形独立顶点，法线 +Z）。 |
| 287 | fun | `boundingBoxOf` | bounding · box · 包围盒 · 取实际范围 · 厚度 · 拾取算不出交点 · window | 包围盒：XY 取实际范围，Z 给 1 mm 厚度（零厚度包围盒会让剔除/拾取算不出交点）。 |
| 307 | fun | `buildFrameMesh` | build · frame · mesh · window | 由三角形列表直接建一个 `MeshResource`。 |

### `PortholeRenderProbe.kt`

`app/src/main/java/com/spacetraveler/window/probe/PortholeRenderProbe.kt`

> R4 探针：渲染层（[PortholeVisual]）是否真的把自定义轮廓画出来、能不能原地换形状。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 37 | val | `TAG_PORTHOLE_PROBE` | tag · porthole · probe · 探针 · 渲染层 · window | R4 探针：渲染层（[PortholeVisual]）是否真的把自定义轮廓画出来、能不能原地换形状。 |
| 40 | val | `VIRTUAL_WALL_ORIGIN` | virtual · wall · origin · 玩家左前方 · 法线朝玩家 · 避开正前方 · 默认 · 窗口 · window | 虚拟舷窗所在的合成墙面：玩家左前方 1.05 m，法线朝玩家（避开正前方 1.5 m 的默认 2D 窗口）。 |
| 43 | val | `REAL_WALL_ORIGIN` | real · wall · origin · 玩家右前方 · window | 真实舷窗所在的合成墙面：玩家右前方 1.05 m。 |
| 46 | val | `DRAG_STEPS` | drag · steps · 毫秒 · window | 拖动模拟的总步数与每步间隔（毫秒）。 |
| 47 | val | `DRAG_STEP_INTERVAL_MS` | drag · step · interval · window |  |
| 55 | fun | `runPortholeRenderProbe` | run · porthole · render · probe · 跑完 · 探针 · window | 跑完 R4 探针。 |
| 96 | val | `VIRTUAL_PORTHOLE_ID` | virtual · porthole · 虚拟舷窗 · 探针里固定值 · window | 虚拟舷窗的 id（探针里固定值，便于日志对照）。 |
| 99 | val | `REAL_PORTHOLE_ID` | real · porthole · 真实舷窗 · window | 真实舷窗的 id。 |
| 106 | fun | `syntheticWall` | synthetic · wall · 合成一面墙 · 原点 · 轴世界 · 法线朝玩家 · window | 合成一面墙：原点在 [originM]，`x` 轴世界 +X、`y` 轴世界 +Y、法线朝玩家（+Z）。 |
| 117 | fun | `hexagonPlusOctagon` | hexagon · plus · octagon · 虚拟舷窗 · 正六边形 · 正八边形 · 八边形按 · 左右滑动 · 两块始终重叠 · window | 虚拟舷窗：正六边形 + 正八边形，八边形按 [octagonOffsetXM] 左右滑动，两块始终重叠。 |
| 144 | fun | `lShapedRealPorthole` | shaped · real · porthole · 真实舷窗 · 形轮廓 · window | 真实舷窗：L 形轮廓（凹），用来验证边框带与窗面都沿凹角走。 |
| 180 | fun | `triangleSummary` | triangle · summary · window | 把一扇窗当前各面的三角形数拼成日志串。 |

### `FrameMaterialPalette.kt`

`app/src/main/java/com/spacetraveler/window/render/FrameMaterialPalette.kt`

> 虚拟舷窗窗面的提示色。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `FillTone` | fill · tone · window | 虚拟舷窗窗面的提示色。 |
| 37 | object | `FrameMaterialPalette` | frame · material · palette · window | 舷窗渲染用的材质工厂。 |
| 40 | fun | `FrameMaterialPalette.baseColorOf` | base · color · 边框颜色 · 基色 · 线性空间近似值 · FrameMaterialPalette · window | 边框颜色 → 基色 RGB（线性空间近似值，够用即可，不做色彩管理）。 |
| 70 | fun | `FrameMaterialPalette.frameMaterial` | frame · material · 真实 · 磨砂金属 · FrameMaterialPalette · window | 真实/预览用的边框材质：磨砂金属。 |
| 97 | fun | `FrameMaterialPalette.fillMaterial` | fill · material · FrameMaterialPalette · window | 虚拟舷窗窗面的半透明填充。 |
| 109 | fun | `FrameMaterialPalette.outlineMaterial` | outline · material · 轮廓细线材质 · 不透明亮线 · FrameMaterialPalette · window | 轮廓细线材质：不透明亮线，任何状态下都清晰。 |
| 134 | fun | `FrameMaterialPalette.detachedGlassMaterial` | detached · glass · material · 不贴墙 · 真实舷窗 · 窗面材质 · 透明玻璃 · FrameMaterialPalette · window | 真实舷窗**不贴墙**时的窗面材质：透明玻璃。 |
| 164 | fun | `FrameMaterialPalette.handleMaterial` | handle · material · 控制点小球材质 · FrameMaterialPalette · window | 控制点小球材质：高对比橙色，与窗框任何颜色都不撞。 |
| 176 | fun | `FrameMaterialPalette.toneOf` | tone · 状态 · 提示色 · FrameMaterialPalette · window | 状态 → 提示色。 |
| 184 | fun | `FrameMaterialPalette.colorOf` | color · 提示色 · 具体颜色 · FrameMaterialPalette · window | 提示色 → 具体颜色。 |
| 193 | val | `FRAME_METALLIC` | frame · metallic · 边框金属度 · 接近金属 · 避免全黑 · window | 边框金属度：0.9 接近金属，但保留一点漫反射，避免全黑。 |
| 201 | val | `FRAME_CULLING_MODE` | frame · culling · mode · window | 窗框的剔除模式。 |
| 204 | val | `FRAME_ROUGHNESS` | frame · roughness · 边框粗糙度 · 磨砂金属 · window | 边框粗糙度：0.35 是磨砂金属，再低会像镜子、再高会看不到反光。 |
| 207 | val | `FRAME_EMISSIVE` | frame · emissive · 自发光强度 · window | 自发光强度：0.04 在无光环境刚好保住轮廓，有光时几乎不可见。 |
| 210 | val | `FILL_OPACITY` | fill · opacity · 足够看清背景 · window | 虚拟窗面填充的透明度：0.35 足够看清背景，又不会盖掉几何关系。 |
| 213 | val | `TONE_CYAN_R` | tone · cyan · 编辑中提示色 · window | 编辑中提示色（青）。 |
| 214 | val | `TONE_CYAN_G` | tone · cyan · window |  |
| 215 | val | `TONE_CYAN_B` | tone · cyan · window |  |
| 218 | val | `TONE_AMBER_R` | tone · amber · 琥珀 · window | 已确定提示色（琥珀/黄）。 |
| 219 | val | `TONE_AMBER_G` | tone · amber · window |  |
| 220 | val | `TONE_AMBER_B` | tone · amber · window |  |
| 223 | val | `TONE_RED_R` | tone · red · 非法提示色 · window | 非法提示色（红）。 |
| 224 | val | `TONE_RED_G` | tone · red · window |  |
| 225 | val | `TONE_RED_B` | tone · red · window |  |
| 228 | val | `HANDLE_R` | handle · 控制点颜色 · 亮橙 · window | 控制点颜色（亮橙）。 |
| 229 | val | `HANDLE_G` | handle · window |  |
| 230 | val | `HANDLE_B` | handle · window |  |
| 233 | val | `GLASS_TINT_R` | glass · tint · 线性分量 · window | 离墙玻璃的基色（sRGB 线性分量）：略偏冷的白，贴近真实玻璃的色偏。 |
| 234 | val | `GLASS_TINT_G` | glass · tint · window |  |
| 235 | val | `GLASS_TINT_B` | glass · tint · window |  |
| 243 | val | `DETACHED_GLASS_OPACITY` | detached · glass · opacity · window | 离墙玻璃的不透明度（0..1）。 |
| 251 | val | `DETACHED_GLASS_EMISSIVE` | detached · glass · emissive · window | 离墙玻璃的自发光兜底强度（0..1）。 |
| 258 | val | `GLASS_ROUGHNESS` | glass · roughness · 玻璃粗糙度 · window | 玻璃粗糙度。 |

### `PlaneFrame.kt`

`app/src/main/java/com/spacetraveler/window/render/PlaneFrame.kt`

> 一面墙的「平面坐标 ↔ Stage 世界坐标」换算器。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 35 | class | `PlaneFrame` | plane · frame · 一面墙 · 平面坐标 · 世界坐标 · 换算器 · window | 一面墙的「平面坐标 ↔ Stage 世界坐标」换算器。 |
| 36 | val | `originM` | origin · window |  |
| 37 | val | `rightAxis` | right · axis · window |  |
| 38 | val | `upAxis` | axis · window |  |
| 39 | val | `normalAxis` | normal · axis · window |  |
| 40 | val | `halfWidthM` | half · width · window |  |
| 41 | val | `halfHeightM` | half · height · window |  |
| 45 | fun | `PlaneFrame.toWorld` | world · 平面坐标 · 世界坐标 · 坐标 · PlaneFrame · window | 平面坐标 → 世界坐标（米，Stage 坐标）。 |
| 52 | fun | `PlaneFrame.toPlane` | plane · 世界坐标 · 平面坐标 · 投到墙面 · 丢掉离面距离 · PlaneFrame · window | 世界坐标 → 平面坐标（投到墙面上，丢掉离面距离）。 |
| 71 | fun | `PlaneFrame.toHostPlane` | host · plane · PlaneFrame · window | 转成领域层的墙面描述。 |
| 82 | fun | `fromWall` | from · wall · window | 由房间扫描的墙面数据构造。 |
| 98 | fun | `fromHorizontalSurface` | from · horizontal · surface · 由水平承载面 · 地板 · 天花板 · 构造 · window | 由水平承载面（地板 / 天花板）构造。 |
| 117 | fun | `planeIdOf` | plane · 法线 · 平面上一点 · window | 由「法线 + 平面上一点」算一个稳定的平面标识。 |
| 132 | fun | `quatFromBasis` | quat · from · basis · 列向量 · 基向量 · window | 由三个基向量构造旋转四元数（列向量 = 基向量）。 |
| 165 | val | `PLANE_ID_SCALE` | plane · scale · window | 量化精度对应的每米刻度数。 |
| 168 | fun | `normalQuantized` | normal · quantized · 浮点分量量化成 · 四舍五入 · 避免两端抖动 · window | 把浮点分量量化成 1 cm 刻度的整数（四舍五入，避免两端抖动）。 |
| 171 | val | `PLANE_ID_SEED` | plane · seed · 平面 · 任意固定值 · window | 平面 id 哈希的初始值（任意固定值，只要求跨进程稳定）。 |
| 174 | val | `PLANE_ID_PRIME` | plane · prime · 平面 · 类小质数即 · window | 平面 id 哈希的乘子（取 31 这类小质数即可，不需要加密性质）。 |
| 177 | fun | `toCentimeters` | centimeters · window | 把浮点米数四舍五入成厘米整数（给日志与调试用）。 |

### `PortholeBuildQueue.kt`

`app/src/main/java/com/spacetraveler/window/render/PortholeBuildQueue.kt`

> 待建舷窗的排队器：把"一次建 6 扇窗"摊成"每帧建一扇"（BUG-0049 修法 A）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `PortholeBuildQueue` | porthole · build · queue · 一次建 · 扇窗 · 摊成 · 修法 · window | 待建舷窗的排队器：把"一次建 6 扇窗"摊成"每帧建一扇"（BUG-0049 修法 A）。 |
| 38 | fun | `PortholeBuildQueue.enqueue` | enqueue · 覆盖 · 记录排进队列 · 记录 · 保留原排队位置 · PortholeBuildQueue · window | 把记录排进队列；已排队的同 id 记录被**覆盖**（保留原排队位置）。 |
| 47 | fun | `PortholeBuildQueue.poll` | poll · PortholeBuildQueue · window | 取下一扇要建的窗并从队列里移除。 |
| 58 | fun | `PortholeBuildQueue.forget` | forget · PortholeBuildQueue · window | 丢掉一扇窗的待建任务（窗被删掉了，不该再为它建实体）。 |
| 67 | fun | `PortholeBuildQueue.retainOnly` | retain · only · 注册表删掉一扇窗 · PortholeBuildQueue · window | 只保留仍然存在的窗：注册表删掉一扇窗后，队列里不能留着它会话期的旧记录。 |
| 72 | fun | `PortholeBuildQueue.clear` | clear · 清空 · 场景销毁 · PortholeBuildQueue · window | 清空（场景销毁 / 重建时调用）。 |

### `PortholeScene.kt`

`app/src/main/java/com/spacetraveler/window/render/PortholeScene.kt`

> 把注册表里的舷窗**映射成场景里的实体树**（一扇窗一棵 [PortholeVisual]）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 48 | class | `PortholeScene` | porthole · scene · 映射成场景里的实体树 · 一扇窗一棵 · window | 把注册表里的舷窗**映射成场景里的实体树**（一扇窗一棵 [PortholeVisual]）。 |
| 49 | val | `content` | content · window |  |
| 50 | val | `defaultFrame` | default · frame · window |  |
| 51 | val | `framesByPlane` | frames · plane · window |  |
| 52 | val | `universe` | universe · window |  |
| 60 | val | `detachedFrames` | detached · frames · 记录 · 空中坐标系 · window | 不贴墙的舷窗（记录的 `host == null`）要摆在哪里：按 id 给一个"空中坐标系"。 |
| 136 | fun | `PortholeScene.setGazePartition` | set · gaze · partition · 换注视分区参数 · 平板开关 · 半角 · PortholeScene · window | 换注视分区参数（平板开关 / 半角 / 调试指令改了就调用）。 |
| 219 | fun | `PortholeScene.attach` | attach · PortholeScene · window | 订阅注册表并立即同步一次。 |
| 234 | fun | `PortholeScene.sync` | sync · PortholeScene · window | 把场景对齐到给定的舷窗快照。 |
| 279 | fun | `PortholeScene.pumpPendingBuilds` | pump · pending · builds · 推进分帧建窗 · 毫秒 · PortholeScene · window | 推进分帧建窗：把 [pendingBuilds] 里的窗逐个建成（每帧最多跑 [budgetMs] 毫秒）。 |
| 315 | fun | `PortholeScene.needsRebuild` | needs · rebuild · PortholeScene · window | 这扇窗现有的实体树是否必须重建。 |
| 334 | fun | `PortholeScene.updateVisual` | update · visual · 已经建好实体树 · 刷新一扇 · 窗面 · 边框 · 轮廓 · 宇宙世界位置 · 视口 · PortholeScene | 刷新一扇**已经建好实体树**的窗：窗面 / 边框 / 轮廓、宇宙世界位置、视口。 |
| 373 | fun | `PortholeScene.viewportSnapshot` | viewport · snapshot · 读快照 · PortholeScene · window | 当前所有舷窗的窗面位姿（只读快照）。 |
| 383 | fun | `PortholeScene.updateFaceSide` | update · face · side · 哪一侧看 · 星空 · 玻璃 · PortholeScene · window | 按当前眼位刷新每扇窗"从哪一侧看"，并在换侧时切换窗面呈现（星空 / 玻璃）。 |
| 450 | fun | `PortholeScene.cullInactiveWindows` | cull · inactive · windows · 注视方向 · 休眠档 · 落到渲染 · 窗面换玻璃 · PortholeScene · window | 按**注视方向**给每扇窗判活跃度档，并把「休眠档」落到渲染（关 Portal、窗面换玻璃）。 |
| 564 | fun | `PortholeScene.forceAllWindowsActive` | force · all · windows · active · 全部窗按 · 清掉判档历史 · PortholeScene · window | 分级停用时的呈现：全部窗按 A 档，并清掉判档历史。 |
| 598 | fun | `PortholeScene.reasonText` | reason · text · PortholeScene · window | 读数里怎么描述这次停用（`DISTRUSTED` / `RECOVERING`）。 |
| 614 | fun | `PortholeScene.forceActivityTier` | force · activity · tier · 恢复自动 · PortholeScene · window | 强制所有窗按某一档渲染（`render tier force a\|b\|c`），或恢复自动。 |
| 633 | fun | `PortholeScene.activityStatusText` | activity · status · text · 一行活跃度读数 · PortholeScene · window | 一行活跃度读数（`render tier status` 用）。 |
| 680 | fun | `PortholeScene.facePresentationLines` | face · presentation · lines · 实际呈现 · 回读 · 调试读数 · PortholeScene · window | 每扇窗窗面的**实际呈现**（回读 ECS，调试读数用）。 |
| 691 | fun | `PortholeScene.faceModeSnapshot` | face · mode · snapshot · 实际呈现类型 · 星空 · 玻璃 · 虚拟 · PortholeScene · window | 每扇窗窗面的**实际呈现类型**（`星空` / `玻璃` / `虚拟`）。 |
| 698 | fun | `PortholeScene.faceSideSnapshot` | face · side · snapshot · PortholeScene · window | 每扇窗当前的观察侧快照（只读）。 |
| 708 | fun | `PortholeScene.roomSideSnapshot` | room · side · snapshot · 房间侧标定符号 · 快照 · PortholeScene · window | 每扇窗的"房间侧标定符号"快照（只读）。 |
| 719 | fun | `PortholeScene.forceFaceSide` | force · face · side · 调试 · PortholeScene · window | 强制所有窗按某一侧渲染（调试用），或恢复按眼位自动判定。 |
| 730 | fun | `PortholeScene.forcedFaceSide` | forced · face · side · 自动 · 调试读数 · PortholeScene · window | 当前的强制侧（`null` = 自动）；调试读数用。 |
| 733 | fun | `PortholeScene.destroy` | destroy · PortholeScene · window | 释放全部实体与网格资源（场景销毁时调用）。 |
| 746 | fun | `PortholeScene.pruneVisuals` | prune · visuals · PortholeScene · window | 删掉已经不在快照里的舷窗实体。 |
| 771 | fun | `PortholeScene.ensureVisual` | ensure · visual · PortholeScene · window | 取（必要时新建）某扇窗的实体树。 |
| 833 | fun | `PortholeScene.frameOf` | frame · PortholeScene · window | 舷窗所在面的坐标系。 |
| 845 | fun | `PortholeScene.anchorWorld` | anchor · world · 窗心 · PortholeScene · window | 窗心在 Stage 世界坐标里的位置（米）。 |
| 849 | fun | `PortholeScene.createUniverseWorld` | create · universe · world · 窗面显示占位色 · PortholeScene · window | 为真实舷窗建宇宙世界；失败时返回 null（窗面显示占位色，不会崩）。 |
| 883 | fun | `PortholeScene.viewportOf` | viewport · 窗面位姿 · 由舷窗记录 · 坐标 · PortholeScene · window | 由舷窗记录 + 所在墙面算出**窗面位姿**（Stage 坐标，米）。 |
| 918 | fun | `PortholeScene.syncUniverseWorldPosition` | sync · universe · world · position · 无事可做 · 共享世界 · PortholeScene · window | 窗被搬动后的世界位置同步（共享世界下**无事可做**）。 |
| 933 | fun | `PortholeScene.removeUniverseWorld` | remove · universe · world · PortholeScene · window | 摘掉某扇窗对宇宙世界的引用。 |
| 949 | val | `TAG_PORTHOLE_SCENE` | tag · porthole · scene · 渲染层日志标签 · 同一个 · window | 渲染层日志标签（与 `PortholeVisual` 用同一个，便于一次筛出整条链路）。 |
| 965 | class | `WindowActivitySummary` | window · activity · summary | 一帧的活跃度判定结果（交给组合根分发给其他模块）。 |
| 966 | val | `dormantWindowIds` | dormant · window · ids |  |
| 967 | val | `peripheralWindowIds` | peripheral · window · ids |  |
| 968 | val | `activeCount` | active · count · window |  |
| 969 | val | `dormantCount` | dormant · count · window |  |
| 970 | val | `gradingEnabled` | grading · enabled · window |  |
| 986 | val | `MIN_VIEWPORT_HALF_M` | min · viewport · half · window | 窗面位姿的最小半尺寸（米）。 |
| 989 | val | `FALLBACK_VIEWPORT_FRACTION` | fallback · viewport · fraction · 九成 · 留一圈边框 · window | 轮廓退化时用墙面尺寸的多少倍作为兜底（0.9 = 九成，留一圈边框）。 |
| 996 | val | `NANOS_PER_MILLISECOND` | nanos · per · millisecond · 纳秒 · 打点 · window | 纳秒 → 毫秒的除数（Phase 0 打点）。 |
| 1007 | val | `PORTHOLE_BUILD_BUDGET_MS` | porthole · build · budget · 单帧允许花 · 建窗 · 毫秒数 · 修法 · window | 单帧允许花在"建窗"上的毫秒数（BUG-0049 修法 A）。 |
| 1025 | fun | `roomSideSignOf` | room · side · sign · 第一次判侧 · window | 第一次判侧时，用当时的眼位标定"房间在窗面法线的哪一侧"。 |
| 1046 | fun | `viewedFromRoomSide` | viewed · from · room · side · 判定 · 房间侧 · 带消抖 · window | 判定"眼睛在窗面的哪一侧"（`true` = 房间侧），带消抖。 |
| 1063 | val | `FACE_SIDE_HYSTERESIS_M` | face · side · hysteresis · window | 换侧所需的越线距离（米）。 |

### `PortholeSurface.kt`

`app/src/main/java/com/spacetraveler/window/render/PortholeSurface.kt`

> 一块「可原地换形状」的平面网格，扇窗的每一个可见面（窗面、边框带、轮廓线）都是一个。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 41 | class | `PortholeSurface` | porthole · surface · 一块 · 原地换形状 · 平面网格 · 窗面 · 边框带 · 轮廓线 · window | 一块「可原地换形状」的平面网格，扇窗的每一个可见面（窗面、边框带、轮廓线）都是一个。 |
| 42 | val | `entity` | entity · window |  |
| 43 | val | `mesh` | mesh · window |  |
| 44 | val | `name` | name · window |  |
| 56 | fun | `PortholeSurface.update` | update · 网格换成 · 形状 · PortholeSurface · window | 把网格换成 [triangles] 对应的形状。 |
| 67 | fun | `PortholeSurface.updateSolid` | update · solid · 有厚度 · 网格换成 · 实体形状 · 窗框 · PortholeSurface · window | 把网格换成**有厚度**的实体形状（窗框）。 |
| 79 | fun | `PortholeSurface.replaceGeometry` | replace · geometry · PortholeSurface · window | 统一的原地换网格实现。 |
| 104 | fun | `PortholeSurface.hide` | hide · 整块隐藏 · 不释放资源 · PortholeSurface · window | 整块隐藏（不释放资源）。 |
| 115 | fun | `PortholeSurface.setVisible` | set · visible · 切可见性 · 不动几何 · PortholeSurface · window | 只切可见性，不动几何（返回可见时不会重建网格）。 |
| 131 | fun | `PortholeSurface.setMaterial` | set · material · 换材质 · PortholeSurface · window | 换材质（材质实例由调用方缓存复用，这里只写入）。 |
| 144 | fun | `PortholeSurface.close` | close · PortholeSurface · window | 释放网格与实体。 |
| 160 | fun | `createOrNull` | create · null · window | 建一个网格槽并挂到 [parent] 下。 |
| 193 | fun | `createSolidOrNull` | create · solid · null · 实体网格 · 建一个 · 窗框 · window | 建一个**实体网格**槽并挂到 [parent] 下（窗框用）。 |
| 226 | fun | `buildMeshModel` | build · mesh · model · 三角形列表 · 平面几何 · 法线统一 · window | 三角形列表 → `MeshModel`（平面几何，法线统一 `+Z`）。 |
| 249 | fun | `buildSolidMeshModel` | build · solid · mesh · model · 逐面法线 · 三维三角形列表 · window | 三维三角形列表 → `MeshModel`（**逐面法线**）。 |
| 269 | fun | `boundingBoxOf` | bounding · box · window | 三角形列表的包围盒。 |
| 294 | fun | `boundingBoxOfSolid` | bounding · box · solid · window | 实体三角形的包围盒（米）。 |
| 323 | val | `BOUNDING_BOX_HALF_THICKNESS_M` | bounding · box · half · thickness · 平面网格包围盒 · 避免零厚度包围盒 · window | 平面网格包围盒在 `z` 方向的半厚度（米）：1 mm，只为避免零厚度包围盒。 |
| 326 | val | `TAG_PORTHOLE_RENDER` | tag · porthole · render · 渲染层日志标签 · 方便一起过滤 · window | 渲染层日志标签，与 `window/` 其他文件用同一个，方便一起过滤。 |

### `PortholeVisual.kt`

`app/src/main/java/com/spacetraveler/window/render/PortholeVisual.kt`

> 一扇舷窗在场景里的**整套实体**（窗面 + 实体窗框 + 轮廓线 + 控制点）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 54 | class | `PortholeVisual` | porthole · visual · 整套实体 · 窗面 · 实体窗框 · 轮廓线 · 控制点 · window | 一扇舷窗在场景里的**整套实体**（窗面 + 实体窗框 + 轮廓线 + 控制点）。 |
| 56 | val | `recordId` | record · 扇舷窗 · window | 这扇舷窗的 id（`PortholeRegistry` 分配的稳定标识）。 |
| 58 | val | `root` | root · 位置 · 朝向 · 墙面基向量 · window | 所有子实体的父实体：位置 = 墙面上的锚点，朝向 = 墙面基向量。 |
| 59 | val | `planeFrame` | plane · frame · window |  |
| 61 | val | `portalWorld` | portal · world · 真实舷窗 · 世界 · 虚拟舷窗 · window | 真实舷窗的 Portal 世界；虚拟舷窗为 null。 |
| 63 | val | `realFaceMaterial` | real · face · material · 洋红占位 · 虚拟舷窗 · window | 真实舷窗窗面的材质（PortalMaterial 或洋红占位）；虚拟舷窗为 null。 |
| 104 | fun | `PortholeVisual.own` | own · 里内联 · PortholeVisual · window | 把本类新建的材质登记为 global，返回它自己（便于在 `getOrPut` 里内联）。 |
| 138 | class | `PortholeVisual.FaceMode` | face · mode · 虚拟填充 · 玻璃 · 星空 · 哪一种 · PortholeVisual · window | 窗面当前是"虚拟填充 / 玻璃 / Portal 星空"中的哪一种。 |
| 199 | fun | `PortholeVisual.update` | update · PortholeVisual · window | 按最新记录刷新整扇窗。 |
| 232 | fun | `PortholeVisual.destroy` | destroy · PortholeVisual · window | 释放全部网格与实体。 |
| 258 | fun | `PortholeVisual.placeRoot` | place · root · PortholeVisual · window | 把 root 摆到锚点并转向墙面。 |
| 275 | fun | `PortholeVisual.updateFace` | update · face · 窗面 · PortholeVisual · window | 窗面：虚拟用半透明填充，真实按贴墙状态用玻璃或 Portal。 |
| 313 | fun | `PortholeVisual.faceMaterialFor` | face · material · for · 本观察侧 · PortholeVisual · window | 窗面在本形态 / 本观察侧 / 本活跃度下该用的材质。 |
| 332 | fun | `PortholeVisual.attachPortal` | attach · portal · 切换 · 开关 · PortholeVisual · window | 给窗面挂上 Portal（同一个组件实例一直留着，之后只切换 `enable` 开关）。 |
| 402 | fun | `PortholeVisual.setPortalEnabled` | set · portal · enabled · 关窗面 · PortholeVisual · window | 开 / 关窗面上的 Portal，让它渲染星空或退回成一块普通网格。 |
| 449 | fun | `PortholeVisual.setViewedFromRoom` | set · viewed · from · room · 星空 · 透明玻璃 · PortholeVisual · window | 更新"眼睛在窗面哪一侧"，并让窗面按这一侧换成"星空 / 透明玻璃"。 |
| 483 | fun | `PortholeVisual.setActivityTier` | set · activity · tier · PortholeVisual · window | 设置本扇窗的活跃度档位（`PortholeScene` 每帧判定后调用）。 |
| 539 | fun | `PortholeVisual.applyFacePresentation` | apply · face · presentation · 材质 · PortholeVisual · window | 按 [faceMode] / [viewedFromRoom] / 活跃度把窗面刷成该有的样子：材质 + Portal… |
| 583 | fun | `PortholeVisual.updateBand` | update · band · 实体 · 窗框 · 环面 · PortholeVisual · window | 窗框：外扩一圈再沿墙法线挤出成**实体**（前环面 + 外壁 + 内壁 + 后环面）。 |
| 617 | fun | `PortholeVisual.updateOutlineLine` | update · outline · line · 轮廓细线 · 提示 · PortholeVisual · window | 轮廓细线：虚拟状态画出来，提示"这条边就是窗面边界"。 |
| 648 | fun | `PortholeVisual.updateHandles` | update · handles · 控制点小球 · PortholeVisual · window | 控制点小球：只画"真能拖"的点，编辑态才有。 |
| 676 | fun | `PortholeVisual.ensureHandleEntities` | ensure · handle · entities · PortholeVisual · window | 控制点实体不够时补建。 |
| 690 | fun | `PortholeVisual.hideAll` | hide · all · PortholeVisual · window | 隐藏所有可换形状的面（几何为空时用）。 |
| 710 | fun | `create` | create · window | 建一扇舷窗的实体树并落到场景里。 |
| 745 | fun | `faceMaterialKeyFor` | face · material · key · for · 材质键 · window | 窗面在当前形态 / 观察侧下该用的**材质键**：键不变就不写 ECS（换材质要过一次渲染侧）。 |
| 763 | val | `REAL_FACE_MATERIAL_KEY` | real · face · material · key · 有一种 · 固定字符串即 · window | 真实舷窗窗面材质在缓存里的键（只有一种，用固定字符串即可）。 |
| 766 | val | `DETACHED_GLASS_MATERIAL_KEY` | detached · glass · material · key · window | 离墙后的玻璃窗面在缓存里的键。 |
| 769 | fun | `relativeTo` | relative · 平面坐标 · window | 平面坐标 → 相对锚点的局部坐标（米）。 |
| 783 | fun | `relativeToSolid` | relative · solid · 实体三角形 · window | 实体三角形 → 相对锚点的局部坐标（米）。 |
| 793 | fun | `relativeTo` | relative · 不变 · window | 三维点减去锚点的平面分量（米）；`z` 不变。 |
| 796 | fun | `placeholderMaterial` | placeholder · material · 洋红 · window | 真实舷窗窗面的占位材质：洋红。 |
| 803 | val | `ROOT_LIFT_OFF_NORMAL_M` | root · lift · off · normal · 整个 · window | 整个 root 沿法线往房间里推的距离（米）：2 mm，避开墙面网格的深度冲突。 |
| 811 | val | `FRAME_DEPTH_M` | frame · depth · 窗框厚度 · window | 窗框厚度（米）：沿墙面法线从墙面往房间里挤出。 |
| 819 | val | `GLASS_RECESS_M` | glass · recess · window | 玻璃从窗框正面往里凹的深度（米）。 |
| 822 | val | `FACE_OFFSET_M` | face · offset · 窗面 · 玻璃 · 偏移 · window | 窗面（玻璃）相对 root 的 `z` 偏移（米）：凹在窗框里。 |
| 825 | val | `BAND_OFFSET_M` | band · offset · 窗框实体相 · 偏移 · window | 窗框实体相对 root 的 `z` 偏移（米）：后环面贴在最底层。 |
| 828 | val | `OUTLINE_OFFSET_M` | outline · offset · 正面 · 轮廓细线相 · 偏移 · 实体框埋住 · window | 轮廓细线相对 root 的 `z` 偏移（米）：贴在窗框**正面**上，否则会被实体框埋住。 |
| 831 | val | `HANDLE_OFFSET_M` | handle · offset · 控制点小球相 · 偏移 · window | 控制点小球相对 root 的 `z` 偏移（米）：比窗框正面再高 8 mm，保证球不被框挡住。 |
| 834 | val | `HANDLE_RADIUS_M` | handle · radius · 控制点小球半径 · window | 控制点小球半径（米）。 |
| 837 | val | `OUTLINE_LINE_WIDTH_M` | outline · line · width · 轮廓细线宽度 · 设计值 · window | 轮廓细线宽度（米）：8 mm，设计值（`porthole-editor.md` §7.2）。 |
| 840 | val | `PORTAL_PLACEHOLDER_R` | portal · placeholder · 洋红 · window | PortalMaterial 缺失时的占位色（洋红，便于一眼辨认）。 |
| 841 | val | `PORTAL_PLACEHOLDER_G` | portal · placeholder · window |  |
| 842 | val | `PORTAL_PLACEHOLDER_B` | portal · placeholder · window |  |
| 853 | val | `PROBE_BACKGROUND_RED` | probe · background · red · 清屏色 · 探针 · 纯洋红 · window | S0 探针用的 Portal **清屏色**（纯洋红）。 |
| 854 | val | `PROBE_BACKGROUND_GREEN` | probe · background · green · window |  |
| 855 | val | `PROBE_BACKGROUND_BLUE` | probe · background · blue · window |  |

### `RealPortholeUniverse.kt`

`app/src/main/java/com/spacetraveler/window/render/RealPortholeUniverse.kt`

> 真实舷窗需要的那一小组"场景能力"，由组合根注入。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | interface | `RealPortholeUniverse` | real · porthole · universe · 由组合根注入 · window | 真实舷窗需要的那一小组"场景能力"，由组合根注入。 |
| 47 | fun | `RealPortholeUniverse.createWorldAt` | create · world · 建一个 · 世界根实体 · 星空球 · 星点 · 实体加进场景 · RealPortholeUniverse · window | 建一个"窗外的宇宙"：Portal 世界根实体 + 星空球（+ 星点），并把实体加进场景。 |
| 71 | fun | `RealPortholeUniverse.updateWorldViewport` | update · world · viewport · 改形状 / 缩放 / 拖动 · 窗面 · 改形状 · 缩放 · 拖动 · RealPortholeUniverse · window | 窗面被**改形状 / 缩放 / 拖动**后，把新的窗面位姿交回实现方。 |
| 92 | fun | `RealPortholeUniverse.removeWorld` | remove · world · RealPortholeUniverse · window | 摘掉一扇窗对宇宙世界的引用（窗被删除 / 换墙重建时调用）。 |

### `RoomSurfaceFrames.kt`

`app/src/main/java/com/spacetraveler/window/render/RoomSurfaceFrames.kt`

> 一个**能承载舷窗的面**在房间里的方位。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `SurfaceKind` | surface · kind · 能承载舷窗的面 · window | 一个**能承载舷窗的面**在房间里的方位。 |
| 44 | class | `HostSurface` | host · surface · 方位标签 · 平面坐标系 · window | 一面可承载舷窗的承载面：方位标签 + 平面坐标系 + 领域层的墙面描述。 |
| 45 | val | `kind` | kind · window |  |
| 46 | val | `frame` | frame · window |  |
| 47 | val | `hostPlane` | host · plane · window |  |
| 54 | fun | `HostSurface.describe` | describe · 方位 · 面心 · 尺寸 · HostSurface · window | 日志用的一行摘要（方位 + 面心 + 尺寸）。 |
| 74 | class | `RoomSurfaceSet` | room · surface · set · 全部 · 一次房间扫描里 · window | 一次房间扫描里**全部**可承载舷窗的面（各面一套坐标系）。 |
| 81 | fun | `RoomSurfaceSet.first` | first · RoomSurfaceSet · window | 同一种方位的第一块面（同一方位有多块时取 [buildRoomSurfaces] 排在前面的那块）。 |
| 84 | fun | `RoomSurfaceSet.allOf` | all · 些面 · RoomSurfaceSet · window | 除 [excluded] 这些面之外，指定方位的所有面（按评分从高到低）。 |
| 117 | fun | `buildRoomSurfaces` | build · room · surfaces · window | 把一次房间扫描翻译成"各方位承载面"。 |
| 192 | fun | `classifyWall` | classify · wall · 有多正 · window | 一面墙的方位与"有多正"（0..1）。 |
| 205 | fun | `distanceToViewer` | distance · viewer · window | 面心到玩家眼睛的水平距离（米）。 |
| 212 | fun | `planeIdOfThis` | plane · this · 同一算法 · window | 用坐标系自己的法线与中心算出它稳定的平面 id（与 `PlaneFrame.planeIdOf` 同一算法）。 |
| 215 | class | `ScoredSurface` | scored · surface · 方位吻合度 · 距离 · 候选面 · window | 带"方位吻合度 + 距离"的候选面，只在本文件内部用于排序。 |
| 216 | val | `kind` | kind · window |  |
| 217 | val | `frame` | frame · window |  |
| 218 | val | `planeId` | plane · window |  |
| 220 | val | `alignment` | alignment · 水平面固定 · window | 法线对该方位的主轴分量（0..1）；水平面固定 -1（见调用处注释）。 |
| 222 | val | `distanceM` | distance · window | 面心到玩家的水平距离（米）。 |
| 226 | fun | `round2` | round2 · window | 日志里保留两位小数（米）。 |
| 229 | val | `TAG_ROOM_SURFACES` | tag · room · surfaces · window | 与 `Porthole` 各模块用同一个标签，方便一次筛出整条链路。 |

### `MergePlanner.kt`

`app/src/main/java/com/spacetraveler/window/session/MergePlanner.kt`

> 一次"融合保存"的完整计划。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 23 | class | `MergePlan` | merge · plan · 一次 · 融合保存 · 完整计划 · window | 一次"融合保存"的完整计划。 |
| 24 | val | `consumedIds` | consumed · ids · window |  |
| 25 | val | `mergedRecord` | merged · record · window |  |
| 26 | val | `centroidInsideWall` | centroid · inside · wall · window |  |
| 47 | object | `MergePlanner` | merge · planner · window | 融合保存的规划器（ADR-0006 D7/D9/D10/D12）。 |
| 57 | fun | `MergePlanner.plan` | plan · 计算融合计划 · MergePlanner · window | 计算融合计划。 |
| 103 | fun | `MergePlanner.collectOverlapGroup` | collect · overlap · group · 出发 · 区域重叠 · MergePlanner · window | 从 [trigger] 出发，按"区域重叠"关系做连通扩张。 |
| 138 | fun | `MergePlanner.pickStyleFromRealMembers` | pick · style · from · real · members · 面积相同取 · MergePlanner · window | 取融合后的边框样式：真实舷窗中面积最大的那个；面积相同取 id 小的。 |

### `PortholeEditSession.kt`

`app/src/main/java/com/spacetraveler/window/session/PortholeEditSession.kt`

> "图形确定"的结果。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `ConfirmResult` | confirm · result · 图形确定 · window | "图形确定"的结果。 |
| 38 | class | `VirtualCopyResult` | virtual · copy · result · window | 复制真实舷窗的结果。 |
| 39 | val | `newId` | new · window |  |
| 40 | val | `wasSimplified` | was · simplified · window |  |
| 58 | class | `PortholeEditSession` | porthole · edit · session · window | 一次舷窗编辑会话：把"玩家的编辑动作"翻译成注册表里的状态变更。 |
| 65 | fun | `PortholeEditSession.current` | current · PortholeEditSession · window | 当前正在编辑的舷窗记录。 |
| 75 | fun | `PortholeEditSession.beginVirtual` | begin · virtual · PortholeEditSession · window | 新建一个虚拟舷窗并进入编辑态。 |
| 101 | fun | `PortholeEditSession.addShape` | add · shape · PortholeEditSession · window | 往当前虚拟舷窗里叠一个新图元。 |
| 106 | fun | `PortholeEditSession.replaceShape` | replace · shape · 替换第 · 个图元 · 拖控制点 · PortholeEditSession · window | 替换第 [index] 个图元（拖控制点、缩放都走这里）。 |
| 114 | fun | `PortholeEditSession.removeShape` | remove · shape · 删除第 · 个图元 · PortholeEditSession · window | 删除第 [index] 个图元。 |
| 122 | fun | `PortholeEditSession.translate` | translate · 整体平移某扇舷窗 · 虚拟移动全部图元 · 真实移动轮廓 · PortholeEditSession · window | 整体平移某扇舷窗（虚拟移动全部图元、真实移动轮廓）。 |
| 133 | fun | `PortholeEditSession.setStyle` | set · style · PortholeEditSession · window | 修改某扇舷窗的边框样式（真实舷窗也允许，平板里可以对选中的真实舷窗换边框）。 |
| 141 | fun | `PortholeEditSession.attachToWall` | attach · wall · 吸附到一面墙 · PortholeEditSession · window | 吸附到一面墙。 |
| 148 | fun | `PortholeEditSession.detachFromWall` | detach · from · wall · 脱离墙面 · 悬浮 · PortholeEditSession · window | 脱离墙面（悬浮）。 |
| 161 | fun | `PortholeEditSession.confirm` | confirm · 图形确定 · 仍然虚拟 · PortholeEditSession · window | 图形确定：把编辑中的虚拟舷窗提升为 `CONFIRMED`（仍然虚拟）。 |
| 173 | fun | `PortholeEditSession.unconfirm` | unconfirm · 取消确定 · 回到编辑态 · 形状不变 · PortholeEditSession · window | 取消确定：回到编辑态（形状不变）。 |
| 188 | fun | `PortholeEditSession.endEditing` | end · editing · 不删任何舷窗 · 结束编辑 · 清空 · 指向 · PortholeEditSession · window | 结束编辑：只清空"当前正在编辑"的指向，**不删任何舷窗**。 |
| 203 | fun | `PortholeEditSession.focus` | focus · 虚拟 · 某扇 · 平板 · 全部舷窗 · PortholeEditSession · window | 把某扇**虚拟**舷窗设为当前编辑对象（平板"全部舷窗"列表里点选它）。 |
| 211 | fun | `PortholeEditSession.discard` | discard · 取消保存 · 虚拟舷窗直接消失 · PortholeEditSession · window | 取消保存：虚拟舷窗直接消失。 |
| 224 | fun | `PortholeEditSession.planMerge` | plan · merge · 预览融合 · 融合保存 · 得到什么 · PortholeEditSession · window | 预览融合：现在点"融合保存"会得到什么。 |
| 234 | fun | `PortholeEditSession.merge` | merge · 执行融合保存 · PortholeEditSession · window | 执行融合保存。 |
| 256 | fun | `PortholeEditSession.copyToVirtual` | copy · virtual · PortholeEditSession · window | 复制一扇真实舷窗为虚拟舷窗并进入编辑态。 |
| 274 | fun | `PortholeEditSession.mutateEditing` | mutate · editing · 重算重心 · PortholeEditSession · window | 对当前编辑中的舷窗做一次几何修改，并重算重心。 |
| 283 | fun | `PortholeEditSession.withRecomputedAnchor` | with · recomputed · anchor · 重算面积重心 · 保留原值 · 避免重心跳到原点 · PortholeEditSession · window | 重算面积重心；并集为空（例如图元被删光）时保留原值，避免重心跳到原点。 |
| 294 | val | `VIRTUAL_COPY_OFFSET_M` | virtual · copy · offset · 偏移 · window | 复制真实舷窗时副本沿 `x` 的偏移（米）。 |
| 301 | val | `COPY_SIMPLIFICATION_AREA_TOLERANCE_M2` | copy · simplification · area · tolerance · 判断 · 面积容差 · window | 判断"复制时轮廓被简化成凸包"的面积容差（米²）。 |

### `PortholeRegion.kt`

`app/src/main/java/com/spacetraveler/window/session/PortholeRegion.kt`

> 一扇舷窗占用的**区域**：一组多边形（平面坐标，米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | fun | `regionPolygons` | region · polygons · 区域 · 一扇舷窗占 · 一组多边形 · 平面坐标 · window | 一扇舷窗占用的**区域**：一组多边形（平面坐标，米）。 |
| 29 | fun | `regionUnion` | region · union · window | 一扇舷窗的区域并集。 |
| 37 | fun | `regionCentroid` | region · centroid · 区域面积重心 · 一扇舷窗 · 平面坐标 · window | 一扇舷窗的**区域面积重心**（米，平面坐标）。 |
| 51 | fun | `regionOutline` | region · outline · 画出来用的外轮廓 · 一扇舷窗 · 平面坐标 · window | 一扇舷窗**画出来用的外轮廓**（米，平面坐标，逆时针）。 |
| 59 | fun | `regionArea` | region · area · window | 一扇舷窗的区域面积（米²）。 |

### `PortholeRegistry.kt`

`app/src/main/java/com/spacetraveler/window/session/PortholeRegistry.kt`

> 全部舷窗的**唯一写者**（解耦规则「单一所有者」）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `PortholeRegistry` | porthole · registry · 唯一写者 · 全部舷窗 · 解耦规 · window | 全部舷窗的**唯一写者**（解耦规则「单一所有者」）。 |
| 32 | fun | `PortholeRegistry.addListener` | add · listener · PortholeRegistry · window | 注册变更监听。 |
| 45 | fun | `PortholeRegistry.removeListener` | remove · listener · PortholeRegistry · window | 摘掉先前注册的监听。 |
| 49 | fun | `PortholeRegistry.allocateId` | allocate · 分配一个新 · PortholeRegistry · window | 分配一个新 id。 |
| 52 | fun | `PortholeRegistry.peekNextId` | peek · next · 预览下一个 · 不占 · PortholeRegistry · window | 预览下一个 id（不占用），供只读的融合预览使用。 |
| 55 | fun | `PortholeRegistry.snapshot` | snapshot · PortholeRegistry · window | 当前全部舷窗的不可变快照。 |
| 58 | fun | `PortholeRegistry.find` | find · 查一扇舷窗 · PortholeRegistry · window | 按 id 查一扇舷窗。 |
| 61 | fun | `PortholeRegistry.add` | add · 新增 · 覆盖同 · 舷窗 · PortholeRegistry · window | 新增（或覆盖同 id 的）舷窗。 |
| 67 | fun | `PortholeRegistry.update` | update · 凭空造出一扇窗 · PortholeRegistry · window | 更新已有舷窗；不存在时忽略（避免编辑会话持有过期 id 时凭空造出一扇窗）。 |
| 74 | fun | `PortholeRegistry.remove` | remove · 删除一扇舷窗 · PortholeRegistry · window | 删除一扇舷窗。 |
| 83 | fun | `PortholeRegistry.applyMerge` | apply · merge · 落地一次融合计划 · PortholeRegistry · window | 落地一次融合计划：先删掉被吃掉的全部舷窗，再加入融合结果。 |
| 90 | fun | `PortholeRegistry.notifyChanged` | notify · changed · PortholeRegistry · window | 变更后统一通知：快照只取一次，所有监听者看到同一份数据。 |

### `ConvexHull.kt`

`app/src/main/java/com/spacetraveler/window/shape/ConvexHull.kt`

> 点集的**严格凸包**（逆时针，不含共线点），单位米，平面局部坐标。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | fun | `convexHull` | convex · hull · 严格凸包 · 点集 · 不含共线点 · 单位米 · 平面局部坐标 · window | 点集的**严格凸包**（逆时针，不含共线点），单位米，平面局部坐标。 |
| 65 | val | `COLLINEAR_CROSS_EPSILON` | collinear · cross · epsilon · window | 凸包判据用的叉积阈值（米²）。 |

### `PlaneGeometry.kt`

`app/src/main/java/com/spacetraveler/window/shape/PlaneGeometry.kt`

> 平面上的点（也可当二维向量用），单位**米**。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `Point2` | point2 · 单位 · window | 平面上的点（也可当二维向量用），单位**米**。 |
| 18 | fun | `Point2.plus` | plus · 向量加法 · Point2 · window | 向量加法。 |
| 21 | fun | `Point2.minus` | minus · 向量减法 · Point2 · window | 向量减法（`this - other`）。 |
| 24 | fun | `Point2.times` | times · 按标量缩放 · Point2 · window | 按标量缩放。 |
| 27 | fun | `Point2.distanceTo` | distance · Point2 · window | 到另一点的距离（米）。 |
| 30 | fun | `Point2.length` | length · 向量长度 · Point2 · window | 向量长度（米）。 |
| 38 | fun | `Point2.normalized` | normalized · 单位化 · Point2 · window | 单位化。 |
| 44 | fun | `Point2.rotatedLeft` | rotated · left · 由边方向求法线 · Point2 · window | 逆时针旋转 90°（用于由边方向求法线）。 |
| 53 | val | `GEOMETRY_EPSILON_M` | geometry · epsilon · 几何容差 · window | 几何容差（米）。 |
| 60 | fun | `cross` | cross · 二维叉积 · 分量 · window | 二维叉积的 z 分量：`a × b = a.x·b.y − a.y·b.x`。 |
| 63 | fun | `crossOf` | cross · 起点 · 指向 · window | 以 [origin] 为起点，指向 [to] 与 [other] 的两条向量的叉积。 |
| 67 | fun | `dot` | dot · 二维点积 · window | 二维点积。 |
| 74 | fun | `signedArea` | signed · area · 有向 · 多边形 · 面积 · window | 多边形的**有向**面积（米²）。 |
| 86 | fun | `polygonArea` | polygon · area · window | 多边形的面积（米²，恒为非负）。 |
| 89 | fun | `polygonPerimeter` | polygon · perimeter · 多边形周长 · window | 多边形周长（米）。 |
| 104 | fun | `polygonCentroid` | polygon · centroid · 面积重心 · 多边形 · 平面局部坐标 · window | 多边形的**面积重心**（米，平面局部坐标）。 |
| 126 | fun | `averageOf` | average · 顶点算术平均 · window | 顶点算术平均：退化多边形求重心时的兜底。 |
| 142 | fun | `ensureCounterClockwise` | ensure · counter · clockwise · window | 保证顶点顺序为逆时针。 |
| 153 | fun | `simplifyPolygon` | simplify · polygon · window | 去掉重合点与共线点。 |
| 189 | val | `COLLINEAR_SINE_EPSILON` | collinear · sine · epsilon · window | 共线判定用的正弦阈值：0.5° 以内的顶点视为共线，可以删。 |
| 197 | val | `DEGENERATE_DOUBLED_AREA_M2` | degenerate · doubled · area · 注意比 · 双倍面积 · window | 重心公式的退化判据（米²，注意比的是"双倍面积"）。 |
| 206 | fun | `distancePointToSegment` | distance · point · segment · window | 点到线段的最短距离（米）。 |
| 222 | fun | `pointInPolygonOrOnBoundary` | point · polygon · boundary · 内部或边界上 · window | 点是否落在多边形**内部或边界上**。 |
| 257 | fun | `pointStrictlyInsidePolygon` | point · strictly · inside · polygon · 内部 · 不算 · 边界 · window | 点是否落在多边形**内部**（边界**不算**内部）。 |
| 280 | fun | `clampFloat` | clamp · float · 夹进 · 防御性 · window | 把 [value] 夹进 `[lowerBound, upperBound]`；区间写反时返回下界（防御性）。 |

### `PolygonUnion.kt`

`app/src/main/java/com/spacetraveler/window/shape/PolygonUnion.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `UnionResult` | union · result · window | 一组多边形做完并集后的结果。 |
| 31 | val | `loops` | loops · 全部闭合环 · window | 全部闭合环，顺序与拼接顺序一致。 |
| 42 | fun | `UnionResult.isSingleConnectedRegion` | single · connected · region · 有一个外轮廓 · UnionResult · window | 并集是否连通（只有一个外轮廓）。 |
| 45 | fun | `UnionResult.totalAreaM2` | total · area · 集总面积 · UnionResult · window | 并集总面积（米²）。 |
| 48 | fun | `UnionResult.largestOuterLoop` | largest · outer · loop · UnionResult · window | 面积最大的外轮廓；并集为空时返回 null。 |
| 60 | fun | `regionsOverlap` | regions · overlap · 正面积 · 公共部分 · 重叠 · window | 两个区域是否有**正面积**的公共部分（"重叠"，不含只贴边）。 |
| 100 | fun | `unionPolygons` | union · polygons · 平面局部坐标 · 单位米 · window | 求多个多边形的并集（平面局部坐标，单位米）。 |
| 202 | fun | `buildFrameBandTriangles` | build · frame · band · triangles · 边框带 · 生成 · 平面三角形 · 二维版本 · 不含厚度 · window | 生成**边框带**的平面三角形（二维版本，不含厚度）。 |
| 217 | class | `PlaneTriangle` | plane · triangle · 平面局部坐标 · window | 平面内的三角形（米，平面局部坐标）。 |
| 219 | fun | `PlaneTriangle.areaM2` | area · 三角形面积 · 恒非负 · PlaneTriangle · window | 三角形面积（米²，恒非负）。 |
| 231 | class | `DirectedSegment` | directed · segment · 一条有向边 · window | 一条有向边。 |
| 251 | fun | `weldSegmentEndpoints` | weld · segment · endpoints · 子段端点焊接成 · window | 把子段端点焊接成"同一点只有一份坐标"。 |
| 258 | fun | `DirectedSegment.representativeOf` | representative · DirectedSegment · window |  |
| 289 | val | `AREA_EPSILON_M2` | area · epsilon · 面积判据 · window | 面积判据（米²）。 |
| 292 | val | `PARALLEL_SINE_EPSILON` | parallel · sine · epsilon · 弧度级 · window | 判断两条边是否平行用的正弦阈值：1e-6 弧度级，只排除数值上真正平行的情形。 |
| 295 | val | `PARAMETER_TOLERANCE` | parameter · tolerance · 允许略微超出 · 避免端点处漏判 · window | 交点参数允许的越界量：允许略微超出 [0,1]，再夹回来，避免端点处漏判。 |
| 298 | val | `COLLINEAR_TOLERANCE_M` | collinear · tolerance · window | 共线判定的容差（米）：0.5 mm。 |
| 301 | interface | `SegmentIntersection` | segment · intersection · window | 两段边的交点结果。 |
| 303 | class | `SegmentIntersection.AtPoint` | point · 含端点相交 · SegmentIntersection · window | 交于一点（含端点相交）。 |
| 310 | object | `SegmentIntersection.Collinear` | collinear · SegmentIntersection · window | 共线且重叠，需要按对方的端点切分。 |
| 314 | fun | `intersectSegments` | intersect · segments · window | 求两段边的交点；平行不共线或不相交时返回 null。 |
| 353 | fun | `collinearSplitParameters` | collinear · split · parameters · 共线重叠 · 端点落 · window | 共线重叠时，[other] 的端点落在 [base] 内部的位置参数。 |
| 386 | fun | `isCoveredByRings` | covered · rings · 盖住 · window | 子段是否被某个环**盖住**（即属于并集内部）。 |
| 401 | fun | `stitchLoops` | stitch · loops · window | 把有向子段拼接成闭合环。 |
| 449 | fun | `chooseMostClockwise` | choose · most · clockwise · 最右转 · 右转 · 一条 · window | 在若干候选边里选出相对来向**最右转**的一条；转角相同时取下标最小的，保证结果可复现。 |
| 477 | fun | `outwardNormal` | outward · normal · 向外 · 指向 · 法线 · window | 从 [start] 指向 [end] 的边，其**向外**法线（逆时针环的内侧在左，所以外法线是方向右转 90°）。 |
| 489 | fun | `outwardArc` | outward · arc · 转到 · 半径 · window | 凸顶点处的圆弧采样：从 [fromNormal] 转到 [toNormal]（逆时针），半径 [radiusM]。 |
| 507 | val | `ARC_STEP_RAD` | arc · step · rad · 弧度 · 边框宽度 · 视觉误差匹配 · window | 圆弧每段的圆心角上限（弧度）：15°，与边框宽度 40–110 mm 下的视觉误差匹配。 |
| 510 | val | `TWO_PI` | two · window | 2π。 |

### `PortholeSolid.kt`

`app/src/main/java/com/spacetraveler/window/shape/PortholeSolid.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `Point3` | point3 · 三维点 · window | 承载面局部坐标系里的**三维点**（米）。 |
| 35 | class | `MeshTriangle3` | mesh · triangle3 · 朝向明确 · 三维三角形 · window | 一个**朝向明确**的三维三角形（米）。 |
| 52 | fun | `MeshTriangle3.areaM2` | area · 三角形面积 · 恒非负 · MeshTriangle3 · window | 三角形面积（米²，恒非负）。 |
| 73 | class | `PortholeSolid` | porthole · solid · 实体几何 · 一扇舷窗 · 玻璃安装深度 · window | 一扇舷窗的**实体几何**：有厚度的窗框 + 玻璃安装深度。 |
| 74 | val | `frame` | frame · window |  |
| 75 | val | `glassZ` | glass · window |  |
| 113 | fun | `buildPortholeSolid` | build · porthole · solid · 有厚度的窗框实体 · 由二维轮廓造出 · window | 由二维轮廓造出**有厚度的窗框实体**。 |
| 176 | class | `BandOutline` | band · outline · 平面坐标 · window | 边框带的内外轮廓与环面三角形（平面坐标，米）。 |
| 177 | val | `inner` | inner · window |  |
| 178 | val | `outer` | outer · window |  |
| 179 | val | `capTriangles` | cap · triangles · window |  |
| 196 | fun | `buildBandOutline` | build · band · outline · window | 造边框带的内外轮廓与环面三角形。 |
| 266 | fun | `cornerPointsAt` | corner · points · 一个顶点处 · window | 一个顶点处、相邻两条偏移线之间要补的外沿点（不含两端已有的偏移端点）。 |
| 302 | fun | `miterPoint` | miter · point · 斜接点 · window | 凹顶点处两条偏移线的交点（斜接点）。 |
| 330 | fun | `addWallQuad` | add · wall · quad · 三角形 · 壁共 · window | 把两个环面顶点之间的竖直四边形拆成两个朝向 [outward] 的三角形（外壁 / 内壁共用）。 |
| 353 | fun | `addOrientedTriangle` | add · oriented · triangle · 加入一个三角形 · 同侧 · window | 加入一个三角形，并保证它的绕向与 [outward] 同侧。 |
| 375 | fun | `addPlanarTriangle` | add · planar · triangle · 法线 · window | 加入一个平面三角形，并统一成逆时针（法线 `+z`）。 |
| 382 | val | `MITER_PARALLEL_EPSILON` | miter · parallel · epsilon · 两条偏移线 · window | 两条偏移线（外沿）方向向量的叉积下限：低于它视为平行，不做斜接。 |
| 391 | val | `MITER_LIMIT_RATIO` | miter · limit · ratio · 斜接长度上限 · window | 斜接长度上限（相对边框宽度）。 |
| 394 | val | `STRAIGHT_SINE_EPSILON` | straight · sine · epsilon · 转向正弦 · 几乎共线 · 阈值 · window | 转向正弦的"几乎共线"阈值：0.006° 以内只做数值保护，不参与视觉判断。 |
| 397 | val | `DEGENERATE_TRIANGLE_EPSILON` | degenerate · triangle · epsilon · 三角形退化判据 · 叉积长度平方 · 面积 · 不算面 · window | 三角形退化判据（叉积长度平方，米⁴）：约 1e-12 m⁴ → 面积 1e-6 m² 以下不算面。 |
| 400 | val | `NORMAL_LENGTH_EPSILON` | normal · length · epsilon · 阈值 · window | 求法线时判定"叉积长度为零"的阈值（米²）。 |
| 403 | val | `MIN_GLASS_DEPTH_M` | min · glass · depth · window | 玻璃面允许的最小 `z`（米）：贴着后环面再往内就没有意义了。 |
| 406 | val | `FRONT_NORMAL` | front · normal · 环面法线 · 指向房间内侧 · window | 前环面法线：指向房间内侧。 |
| 409 | val | `BACK_NORMAL` | back · normal · 环面法线 · 指向墙 · window | 后环面法线：指向墙。 |
| 412 | fun | `crossProductOf` | cross · product · 三维叉积 · window | 三维叉积 `(second − first) × (third − first)`。 |

### `Shape2D.kt`

`app/src/main/java/com/spacetraveler/window/shape/Shape2D.kt`

> 参与拼叠的一个**二维图元**（平面局部坐标，单位米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 20 | interface | `Shape2D` | shape2 · 二维图元 · 平面局部坐标 · 单位米 · window | 参与拼叠的一个**二维图元**（平面局部坐标，单位米）。 |
| 25 | fun | `Shape2D.outlinePolygon` | outline · polygon · Shape2D · window | 离散成逆时针多边形（米）。 |
| 34 | fun | `Shape2D.scaled` | scaled · 比缩放 · Shape2D · window | 等比缩放。 |
| 37 | fun | `Shape2D.translated` | translated · 平移 · Shape2D · window | 平移 [delta]（米）。 |
| 60 | class | `RegularPolygonShape` | regular · polygon · shape · 边形 · window | 正 3–8 边形。 |
| 61 | val | `sideCount` | side · count · window |  |
| 62 | val | `center` | center · window |  |
| 63 | val | `circumradiusM` | circumradius · window |  |
| 64 | val | `rotationRad` | rotation · rad · window |  |
| 75 | fun | `RegularPolygonShape.outlinePolygon` | outline · polygon · RegularPolygonShape · window |  |
| 84 | fun | `RegularPolygonShape.scaled` | scaled · RegularPolygonShape · window |  |
| 89 | fun | `RegularPolygonShape.translated` | translated · RegularPolygonShape · window |  |
| 115 | class | `EllipseShape` | ellipse · shape · 两个焦点 + 半长轴 · 椭圆 · 两个焦点 · 半长轴 · 定义 · window | 圆 / 椭圆，用**两个焦点 + 半长轴**定义（ADR-0006 D2）。 |
| 116 | val | `focusA` | focus · window |  |
| 117 | val | `focusB` | focus · window |  |
| 118 | val | `semiMajorM` | semi · major · window |  |
| 119 | val | `segmentCount` | segment · count · window |  |
| 144 | fun | `EllipseShape.outlinePolygon` | outline · polygon · EllipseShape · window |  |
| 161 | fun | `EllipseShape.scaled` | scaled · EllipseShape · window |  |
| 171 | fun | `EllipseShape.translated` | translated · EllipseShape · window |  |
| 195 | fun | `circle` | circle · 两焦点重合 · window | 用圆心与半径建一个圆（两焦点重合）。 |
| 207 | fun | `clampFocus` | clamp · focus · 夹到 · window | 把 [movedFocus] 夹到"半焦距不超过有效半长轴的 98%"。 |
| 223 | class | `HullShape` | hull · shape · 标点凸包图元 · window | 标点凸包图元（ADR-0006 D3）。 |
| 230 | fun | `HullShape.outlinePolygon` | outline · polygon · HullShape · window |  |
| 232 | fun | `HullShape.scaled` | scaled · HullShape · window |  |
| 238 | fun | `HullShape.translated` | translated · HullShape · window |  |
| 249 | fun | `fromPoints` | from · points · window | 由任意点集构造凸包。 |
| 257 | val | `MIN_SIDE_COUNT` | min · side · count · window | 正多边形的边数下限。 |
| 260 | val | `MAX_SIDE_COUNT` | max · side · count · window | 正多边形的边数上限（需求：到正八边形为止）。 |
| 268 | val | `DEFAULT_ELLIPSE_SEGMENT_COUNT` | default · ellipse · segment · count · window | 椭圆离散段数的默认值。 |
| 276 | val | `MAX_FOCUS_TO_SEMI_MAJOR_RATIO` | max · focus · semi · major · ratio · window | 半焦距与半长轴的上限比。 |
| 284 | fun | `requirePositiveScale` | require · positive · scale · 校验缩放系数 · window | 校验缩放系数。 |

### `Triangulation.kt`

`app/src/main/java/com/spacetraveler/window/shape/Triangulation.kt`

> 用**耳切法**把简单多边形拆成三角形（平面局部坐标，米）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 24 | fun | `triangulateSimplePolygon` | triangulate · simple · polygon · 耳切法 · 平面局部坐标 · window | 用**耳切法**把简单多边形拆成三角形（平面局部坐标，米）。 |
| 65 | fun | `containsOtherVertex` | contains · other · vertex · 三角形 · window | 三角形（[first]→[second]→[third]）内部或边上是否还有别的顶点。 |
| 87 | fun | `pointInTriangle` | point · triangle · 含边界 · 保守判定 · window | 点是否落在三角形内部或边上（含边界，保守判定）。 |
| 102 | val | `TRIANGLE_EPSILON` | triangle · epsilon · window | 三角形顶点判定容差（米²）。 |

### `EyeTrustGateTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/activity/EyeTrustGateTest.kt`

> 锁住眼位可信闸门的**不对称防抖**（ADR-0017 §9 #9）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `EyeTrustGateTest` | eye · trust · gate · test · 不对称防抖 · 锁住眼位可信闸门 · window | 锁住眼位可信闸门的**不对称防抖**（ADR-0017 §9 #9）。 |

### `GazeDirectionSmootherTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/activity/GazeDirectionSmootherTest.kt`

> 注视方向平滑器（`GazeDirectionSmoother`）的锁。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `GazeDirectionSmootherTest` | gaze · direction · smoother · test · 注视方向平滑器 · window | 注视方向平滑器（`GazeDirectionSmoother`）的锁。 |
| 162 | fun | `GazeDirectionSmootherTest.angleBetweenDegrees` | angle · between · degrees · 断言 · GazeDirectionSmootherTest · window | 两个方向的夹角（度），只用于断言。 |

### `WindowActivityCullingTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/activity/WindowActivityCullingTest.kt`

> 活跃度判定的契约（纯函数 + 纯状态机，零 SDK）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 21 | class | `WindowActivityCullingTest` | window · activity · culling · test · 纯函数 · 纯状态机 | 活跃度判定的契约（纯函数 + 纯状态机，零 SDK）。 |

### `WindowActivityEyeTrustTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/activity/WindowActivityEyeTrustTest.kt`

> 锁住「眼位不可信就不判档」这条闸门的**纯函数部分**（BUG-0054）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `WindowActivityEyeTrustTest` | window · activity · eye · trust · test · 纯函数部分 · 锁住 · 条闸门 | 锁住「眼位不可信就不判档」这条闸门的**纯函数部分**（BUG-0054）。 |

### `WorldContentTierGateTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/activity/WorldContentTierGateTest.kt`

> [WorldContentTierGate] 的行为锁（ADR-0017 §6.5）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `WorldContentTierGateTest` | world · content · tier · gate · test · window | [WorldContentTierGate] 的行为锁（ADR-0017 §6.5）。 |
| 16 | fun | `WorldContentTierGateTest.peripheralOnly` | peripheral · only · 造一个 · 扇外周窗 · WorldContentTierGateTest · window | 造一个 1 扇外周窗、0 扇注视窗的常见场景：这就是会降档的那一帧。 |
| 18 | fun | `WorldContentTierGateTest.fullOnly` | full · only · WorldContentTierGateTest · window |  |
| 20 | fun | `WorldContentTierGateTest.gazeWithPeripheral` | gaze · with · peripheral · WorldContentTierGateTest · window |  |
| 22 | class | `WorldContentTierGateTest.TierCall` | tier · call · WorldContentTierGateTest · window |  |
| 24 | fun | `WorldContentTierGateTest.at` | WorldContentTierGateTest · window |  |

### `WorldContentTierVisibilityTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/activity/WorldContentTierVisibilityTest.kt`

> [skyLayerVisibility] 的行为锁：星点 / 晕圈 / 轻量星点的可见性（BUG-0051）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 29 | class | `WorldContentTierVisibilityTest` | world · content · tier · visibility · test · 星点 · 晕圈 · window | [skyLayerVisibility] 的行为锁：星点 / 晕圈 / 轻量星点的可见性（BUG-0051）。 |

### `WallMarkerOutlineTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/demo/WallMarkerOutlineTest.kt`

> 整墙标点采样与凸包轮廓的几何测试（纯 Kotlin，不依赖模拟器）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 19 | class | `WallMarkerOutlineTest` | wall · marker · outline · test · 不依赖模拟器 · window | 整墙标点采样与凸包轮廓的几何测试（纯 Kotlin，不依赖模拟器）。 |

### `PortholeEditorStateTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/editing/PortholeEditorStateTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 26 | class | `PortholeEditorStateTest` | porthole · editor · state · test · 按钮 · 话调 · 反馈文案 · window | 平板侧的纯逻辑测试：按钮 → 会话调用 → 反馈文案。 |
| 32 | fun | `PortholeEditorStateTest.newState` | new · state · 造一个空注册表 · PortholeEditorStateTest · window | 造一个空注册表 + 会话 + 状态的组合。 |
| 204 | fun | `PortholeEditorStateTest.record` | record · 六边形 · PortholeEditorStateTest · window | 造一条最小可用的舷窗记录（形状用外接圆半径 0.26 m 的六边形）。 |

### `PortholeTextsTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/editing/PortholeTextsTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `PortholeTextsTest` | porthole · texts · test · window | 界面文案与形状摘要的测试。 |
| 101 | fun | `PortholeTextsTest.record` | record · 造一条记录 · 关心展示字段 · PortholeTextsTest · window | 造一条记录：只关心展示字段，几何细节不重要。 |
| 117 | fun | `PortholeTextsTest.circleShape` | circle · shape · 半径 · PortholeTextsTest · window | 半径 0.3 m 的圆。 |

### `PortholeBuildQueueTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/render/PortholeBuildQueueTest.kt`

> [PortholeBuildQueue] 的回归锁（BUG-0049 修法 A）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `PortholeBuildQueueTest` | porthole · build · queue · test · 回归锁 · 修法 · window | [PortholeBuildQueue] 的回归锁（BUG-0049 修法 A）。 |
| 88 | fun | `PortholeBuildQueueTest.record` | record · PortholeBuildQueueTest · window | 造一扇只填排队所需字段的记录。 |

### `PortholeFaceMaterialKeyTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/render/PortholeFaceMaterialKeyTest.kt`

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 18 | class | `PortholeFaceMaterialKeyTest` | porthole · face · material · key · test · 舷窗窗面 · 材质键 · 契约 · 纯函数 · window | 舷窗窗面「材质键」的契约（纯函数，零 SDK）。 |

### `PortholeFaceSideTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/render/PortholeFaceSideTest.kt`

> 舷窗"从哪一侧看"的判定契约（纯函数，零 SDK）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `PortholeFaceSideTest` | porthole · face · side · test · 舷窗 · 哪一侧看 · 判定契约 · 纯函数 · window | 舷窗"从哪一侧看"的判定契约（纯函数，零 SDK）。 |

### `PortholeRenderGeometryTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/render/PortholeRenderGeometryTest.kt`

> 渲染层依赖的**纯几何契约**（零 SDK，不需要模拟器）。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 30 | class | `PortholeRenderGeometryTest` | porthole · render · geometry · test · 纯几何契约 · 渲染层依赖 · window | 渲染层依赖的**纯几何契约**（零 SDK，不需要模拟器）。 |
| 127 | fun | `PortholeRenderGeometryTest.virtualRecord` | virtual · record · PortholeRenderGeometryTest · window | 造一扇虚拟舷窗记录（只填渲染需要的字段）。 |
| 139 | fun | `PortholeRenderGeometryTest.realRecord` | real · record · PortholeRenderGeometryTest · window | 造一扇真实舷窗记录。 |

### `MergePlannerTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/session/MergePlannerTest.kt`

> 融合规划器的测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 28 | class | `MergePlannerTest` | merge · planner · test · window | 融合规划器的测试。 |
| 36 | fun | `MergePlannerTest.rectangle` | rectangle · MergePlannerTest · window |  |
| 44 | fun | `MergePlannerTest.realRecord` | real · record · 一个真实舷窗 · 有外轮廓 · MergePlannerTest · window | 一个真实舷窗：只有外轮廓。 |
| 66 | fun | `MergePlannerTest.virtualRecord` | virtual · record · 一个矩形图元 · MergePlannerTest · window | 一个已确定的虚拟舷窗：一个矩形图元。 |

### `PortholeEditSessionTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/session/PortholeEditSessionTest.kt`

> 编辑会话（状态机）的测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 27 | class | `PortholeEditSessionTest` | porthole · edit · session · test · 状态机 · 测试 · window | 编辑会话（状态机）的测试。 |
| 32 | fun | `PortholeEditSessionTest.rectangle` | rectangle · PortholeEditSessionTest · window |  |
| 39 | fun | `PortholeEditSessionTest.squareShape` | square · shape · PortholeEditSessionTest · window |  |
| 49 | fun | `PortholeEditSessionTest.realRecord` | real · record · PortholeEditSessionTest · window |  |

### `FrameBandTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/shape/FrameBandTest.kt`

> 边框带与三角化的几何测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `FrameBandTest` | frame · band · test · window | 边框带与三角化的几何测试。 |
| 20 | fun | `FrameBandTest.square` | square · 边长 · 正方形 · FrameBandTest · window | 边长 [sizeM] 的正方形，左下角在原点，逆时针。 |
| 28 | fun | `FrameBandTest.totalArea` | total · area · 三角形面积求 · 面积 · FrameBandTest · window | 三角形面积求和，用来验证"带"的面积。 |

### `PolygonUnionRobustnessTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/shape/PolygonUnionRobustnessTest.kt`

> 并集稳健性回归测试：控制点连续拖动时，轮廓会连续经过**近相切**的退化构型。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 13 | class | `PolygonUnionRobustnessTest` | polygon · union · robustness · test · 近相切 · 集稳健性回归测试 · 控制点连续拖动 · 退化构型 · window | 并集稳健性回归测试：控制点连续拖动时，轮廓会连续经过**近相切**的退化构型。 |

### `PolygonUnionTangencyTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/shape/PolygonUnionTangencyTest.kt`

> 并集在**近似相切**构型下的稳健性回归。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 17 | class | `PolygonUnionTangencyTest` | polygon · union · tangency · test · 近似相切 · window | 并集在**近似相切**构型下的稳健性回归。 |

### `PolygonUnionTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/shape/PolygonUnionTest.kt`

> 并集与外轮廓的几何测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 16 | class | `PolygonUnionTest` | polygon · union · test · window | 并集与外轮廓的几何测试。 |
| 19 | fun | `PolygonUnionTest.square` | square · 正方形 · 左下角 · 边长 · PolygonUnionTest · window | 正方形（[minX], [minY]）为左下角、边长 [sizeM]。 |
| 27 | fun | `PolygonUnionTest.rectangle` | rectangle · 矩形 · PolygonUnionTest · window | 矩形：两点确定对角。 |

### `PortholeSolidTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/shape/PortholeSolidTest.kt`

> 实体窗框（有厚度的边框）的几何测试。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 22 | class | `PortholeSolidTest` | porthole · solid · test · 实体窗框 · 几何测试 · window | 实体窗框（有厚度的边框）的几何测试。 |
| 25 | fun | `PortholeSolidTest.square` | square · 边长 · 正方形 · PortholeSolidTest · window | 边长 [sizeM] 的正方形，左下角在原点，逆时针。 |
| 39 | fun | `PortholeSolidTest.signedVolume` | signed · volume · 散度定理 · PortholeSolidTest · window | 网格的有向体积（米³，散度定理）。 |
| 54 | fun | `PortholeSolidTest.totalArea` | total · area · 平面三角形面积求 · PortholeSolidTest · window | 平面三角形面积求和（用绝对值，只关心面积不关心绕向）。 |
| 221 | fun | `PortholeSolidTest.assertNoBoundaryEdge` | assert · boundary · edge · 检查网格没有 · 有一侧有三角形 · PortholeSolidTest · window | 检查网格没有"只有一侧有三角形"的边。 |

### `Shape2DTest.kt`（测试）

`app/src/test/java/com/spacetraveler/window/shape/Shape2DTest.kt`

> 三类图元的几何测试：正多边形、圆/椭圆、标点凸包。

| 行 | 种类 | 名字 | 探针 | 摘要 |
| --- | --- | --- | --- | --- |
| 15 | class | `Shape2DTest` | shape2 · test · 正多边形 · 椭圆 · 标点凸包 · window | 三类图元的几何测试：正多边形、圆/椭圆、标点凸包。 |

