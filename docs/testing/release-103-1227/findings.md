# v1.0.3（15）原包实测差异

以下记录针对 [SHA-256 以 71bb8a53 开头的签名原包](../../../artifacts/release-103-1227/release/hash.txt)。本轮保留同一交付文件，不修改业务逻辑。用例判定、建议修复及仪器限制分别列出。

## R26 · 火星停靠的高度读数

**两次复现，驾驶台显示未通过。** [功能要求](../../features.md)为 5 米停靠锁存、约 100 米解除。[同一进程的关键日志](../../../artifacts/release-103-1227/release/mars-altitude.log)和两条交互路径均保留。

| 入口 | 操作 | 结果 |
| --- | --- | --- |
| 导航航线 | 飞越火星后选火星，首站设为降落，按默认 0° / 0° 出发，在下降时停止，确认取消后重启草稿 | 日志 5.000 m，驾驶台[显示 4 m](../../../artifacts/release-103-1227/release/marsSurface-28-pilot-ui.json)。起飞 19.72 秒后记录 100.000 m |
| 平板驾驶台 | 在 100 m 已满足降落条件时点降落，停稳后间隔读取两次，再从同一按钮起飞 | 日志 5.000 m，[首次](../../../artifacts/release-103-1227/release/settle-04-check-ui.json)和[复查](../../../artifacts/release-103-1227/release/settle-05-check-ui.json)均为 4 m，再起飞记录 100.000 m |

[驾驶台格式化](../../../app/src/main/java/com/spacetraveler/readout/ReadoutTexts.kt#L970)对一千米以下数值使用 `meters.toInt()`。[停靠日志](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L14292)先转浮点，再保留三位小数。例如 4.9999 在两种路径下会显示成 4 和 5.000。这能解释现象。原包没有输出界面取样时未舍入的高度，不能据此认定飞船下降了一米。后续应核对同帧值和取整规则，覆盖接近整数边界、中英文、驾驶台及 HUD，再复测两条路径。

## 设置文字与停用功能

切换语言、文字大小与画质均可重启保存和还原。星图模式选择[仅有沉浸式](../../../artifacts/release-103-1227/release/reenter-09-page-ui.json)。[语言说明](../../../app/src/main/res/values/strings.xml#L179)和[字号说明](../../../app/src/main/res/values/strings.xml#L164)仍提到桌边星图触摸面板和星图桌沿面板，对应[英文资源](../../../app/src/main/res/values-en/strings.xml#L162)也保留了旧称。英文偏好下仍能见到中文返回键和部分组件名称。建议下一版修正文案，继续停用旧入口。

## 监测与操作中的异常记录

- 同档首次恢复双窗有 2,066.667 ms 回调间隔。[同一时间附近的应用日志](../../../artifacts/release-103-1227/release/restore-12785.txt)中前一帧体为 1,453 ms，其中 `ST/updateHud` 计 1,289 ms。此时还在启动揭幕阶段。这个时间关系不足以解释全部间隔，也不能将它归到卫星绘制。
- 片尾的进度操作一次成功。播放中控制条约 3 秒后自动收起。主机逐步查询、CLI 批次和第一次全窗口遍历都错过了播放中的暂停按钮。保留[首次](../../../artifacts/release-103-1227/release/web103.out)、[批次](../../../artifacts/release-103-1227/release/webFastBatch.json)和[操作时序](../../../artifacts/release-103-1227/release/webPressTimed.log)。另装在该隔离实例上的 Android 界面测试程序仅点击原包公开按钮，按同一窗口查找后，[间隔 1.045 秒的连续操作](../../../artifacts/release-103-1227/release/quickPress.txt)令播放器停在 0:43。返回时同一页面重挂，未重复加载。
- 初次读取开场时有一帧只有文本。测试驱动随后等待“开始探索”和教程复选框都发布可操作节点再继续。设置脚本初版未识别“自定义”及动态滚动位置。保留首次脚本错误与成功回读。

## R19A · 从木卫一观测点出发时跨团航线停在亚光速

**首个失败出发点需要保留。** 签名原包，6.2.1 实例 Arv103Rel，同档 PID 7038。先在火星完成起降，锁定木卫一，自动驾驶中进入驾驶台接管并全停，重启保留的木卫一草稿。飞越完成后，使用导航的星图搜索输入 1014，选择星系团层级的星系群 PGC 1014，保存首站并开始，返回主屏。

- 启航时间为模拟器时间 1798321127.002，1798321306.967 清除航线，间隔 179.965 秒。船位约为 (−3.68180, 0.00003, 3.67902) AU。前后仍在 Sol，未见星系团目标停靠。
- [每 30 秒汇总](../../../artifacts/release-103-1227/release/io-pgc-buckets.csv)中的 309 条导航读数均为 SUBLIGHT。记录 887 次启动音请求、887 次启停震动、525 次自动转向接管，未记录跃迁出航绕行。见[关键事件](../../../artifacts/release-103-1227/release/io-pgc-events.log)和[原始日志](../../../artifacts/release-103-1227/release/live.log)。计数指应用事件，模拟器关闭音频输出。
- [跨尺度航线控制](../../../app/src/main/java/com/spacetraveler/tablet/FlightRoute.kt#L178)在同一航段无足够进展超过 180 秒后走不可达路径。该时序与日志一致。航向误差较大时指令会回到零速，对准后可再加速。需要同步检查局部和天球朝向、母星与卫星避让、实际驾驶输入，才能确定重复启停的原因。
- 这是实际连续游戏路径。该次功能验证期间有宿主屏保，保留操作结果和性能记录，不将它作为默认出生点的双窗性能轮次。

- 导航复查时间为 1798321582.273。界面和日志显示“已结束 · 航点=1/1 跳过=1 上次跳过=星系群 PGC 1014:航点不可达”。[导航界面](../../../artifacts/release-103-1227/release/pgcStatus-ui.json)与启动动作都已保存。
- 同进程改飞地球，从 1798321683.695 至 1798321795.058，111.363 秒后完成，跳过 0。[恢复步骤](../../../artifacts/release-103-1227/release/ioEarth.out)说明这份存档还能飞行。

### 返回地球后重试

在地球附近重新选同一个星系团目标，1798321891.010 至 1798322071.011 共 180.001 秒，297 条导航样本只有 SUBLIGHT。记录 853 次启动音、852 次启停震动、510 次自动转向接管。1798322085.326 的导航读数确认跳过 1 站且航点不可达。可见这条路径在不同天体附近都可能触发。宿主屏保在中途退出，两轮均不参与稳态对照，也不能由此断言与屏保完全无关。

[导航回读](../../../artifacts/release-103-1227/release/earthPgc-18-next-ui.json) · [关键事件](../../../artifacts/release-103-1227/release/earth-pgc-events.log) · [分段计数](../../../artifacts/release-103-1227/release/earth-pgc-buckets.csv) · [操作和终点断言失败](../../../artifacts/release-103-1227/release/earthPgc.out)

## R21 · 启动时浏览器内容进程出现原生崩溃

1. 6.2.1 中完成两次跨团异常的复现，关闭监测并返回主屏。正常停止进程，再用应用启动入口打开，复选框保持关闭。
2. [系统事件](../../../artifacts/release-103-1227/release/events.log)中 1798322181.613 启动主进程 26614，2184.783 启动 GeckoChildProcessServices 对应的 `com.spacetraveler:tab13`，PID 26820。2188.095 发生 SIGSEGV，地址 0x8，早于开始探索按钮操作。进程[退出记录](../../../artifacts/release-103-1227/release/exit-beforeclose.txt)为 reason 5，status 11。主进程存活，实际重读两扇窗并操作驾驶台，见 [R47](../../../artifacts/release-103-1227/release/endCheck.out)。
3. [崩溃前的系统日志](../../../artifacts/release-103-1227/release/child-preceding.log)显示子进程装载 PICO 空间客户端。ARM 栈指向 `libspatial.foundation.so`，符号 `MetaClass::FireBuilderChanged`。另一份[模拟器回溯](../../../artifacts/release-103-1227/release/child-crash-backtrace.log)在 x86_64 的 `libhoudini.so`。单次栈不能确定是应用初始化、空间运行时还是指令翻译导致，亦不能推论 ARM 真机一定重现。
4. 可重点复核 [SpatialApplication.onCreate](../../../app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt#L26) 中调用空间入口时的进程范围及 [Gecko 初始化时机](../../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserEngineHost.kt#L37)。本轮不修改受测包。
5. 未重启主进程，从平板再次打开多媒体浏览器。系统在 1798322375.469 用 PID 28831 重建同名内容进程。本机样页应答 200，日志回读标题 QA103、媒体解析成功，[正常界面](../../../artifacts/release-103-1227/release/childRecoverLoaded-ui.json)出现“空间播放”且[回读 PID](../../../artifacts/release-103-1227/release/childRecoverBrowser-permissions.txt)仍为 26614。[首个实例的退出和事件索引](../../../artifacts/release-103-1227/release/failure-index.json)共记录启动 10 个主进程、11 个内容进程，其中 1 个内容进程原生崩溃。重建成功不撤销首次失败。

## 教程切回座舱的帧间隔

[完整播放](../../../artifacts/release-103-1227/release/intro-full-events.log)和[重听、快进、跳过](../../../artifacts/release-103-1227/release/intro-skip-events.log)分别在接收座舱事件时完成 2,985 ms 和 2,589 ms 的帧逻辑。与之相邻的回调间隔为 3,033.333 ms 和 2,683.333 ms。两次均有宿主屏保，属于转场阶段。在 [原始超时表](../../../artifacts/release-103-1227/release-slow.csv)中按场景查阅。这里统计的是转场时刻，不将等待弹窗和自动化控制的时间误作语音时长。

## 同一终点的默认出航对照

签名原包在独立实例 Arv103Gate 从新档建双窗并存盘。F1 和 F2 均在默认位置进入正常导航，搜索 1014、锁定星系团、保存首站、起航并关闭导航。

| 出发场景 | 进入跃迁 | 至停靠或跳过 | 实际终点 |
| --- | --- | ---: | --- |
| [火星起降和手动接管后，飞越木卫一](../../../artifacts/release-103-1227/release/route-check-1.txt) | 无 | 179.965 秒 | 航点不可达，跳过 1 |
| [同进程返回地球观测点](../../../artifacts/release-103-1227/release/route-check-2.txt) | 无 | 180.001 秒 | 航点不可达，跳过 1 |
| [双窗默认出生点 F1](../../../artifacts/release-103-1227/gate/F1/upgrade/live.log) | 约 26.3 秒后 | 216.189 秒 | chart:group/1014/g0/s4，跳过 0 |
| [同档冷启 F2](../../../artifacts/release-103-1227/gate/F2/upgrade/live.log) | 有 | 216.031 秒 | chart:group/1014/g0/s4，跳过 0 |

F1 先切至 SUPERCRUISE，出现地球遮挡、贴盘面规避和离场，再进入对准、充能、跃迁。前两次失败均停留在 SUBLIGHT，未记录绕行。F2 虽有屏保，仍完成停靠，故不能仅由屏保判定前两次失败的成因。上述路径的出发位置、航向、前序动作和进程状态不同，不具备单因素归因条件。相同目标也在原包成功，不能将原包问题概括为 PGC 1014 一律不可达。

## 宿主屏保的同机位对照

F2 双窗静置第 92.8 秒附近，宿主出现 OLED Care Screensaver 进程。保持同一 PID、视向和窗体。截取开始时间两侧等长窗口各 27.28 秒，前段 1,602 个回调间隔，后段 1,197 个。平均回调 58.72 → 43.87 Hz，1% Low 28.33 → 14.12 Hz。只纳入起止都落在片段内的完整间隔。用于说明环境干扰，保留整轮并按预先记录的规则排除受干扰的场景。[分段结果](../../../artifacts/release-103-1227/gate/screensaver.csv) · [宿主记录](../../../artifacts/release-103-1227/gate/F2/upgrade/screens.csv) · [原始回调](../../../artifacts/release-103-1227/gate/F2/upgrade/v103.jsonl)

## 发现课 · 正前方的浮动窗遮挡卡片下部

6.3 的签名包由原始一扇窗开始。在[剑指教学](../../../artifacts/release-103-1227/hands/release/firstHide.png)和[物品栏教学](../../../artifacts/release-103-1227/hands/release/bringTab.png)可见完整动画与三个操作按钮。在同一头姿，取出平板，打开舷窗、形状与尺寸、新建四边形，保存第二扇窗，保持默认的正前方悬浮位置。

- [位置](../../../artifacts/release-103-1227/hands/release/eyeSetLocation.png)、[天体](../../../artifacts/release-103-1227/hands/release/eyeSetBodies.png)、[载具](../../../artifacts/release-103-1227/hands/release/eyeSetFlight.png)的眼追命中和讲解都正确。画面中可见标题和说明，演示区域下部、重听、快进和跳过均被上窗框遮挡。[放置星图](../../../artifacts/release-103-1227/hands/release/starLesson.png)和[星图航点](../../../artifacts/release-103-1227/hands/release/affirmStar.png)也能复现。
- 新窗的编号为 #3，列表中实际有 #1 和 #3 两扇。选择这扇窗，点“换墙”，[同一页面](../../../artifacts/release-103-1227/hands/release/shiftWall-01-ui.json)同时出现“已换到前墙”和“空间舷窗 · 悬浮”。渲染日志依旧记为 DETACHED_GLASS。[换墙后的视野](../../../artifacts/release-103-1227/hands/release/wallView-00.png)确认悬浮窗移出了视野中央，双窗都保留。该屏没有更多可滚内容，返回后“编辑完成”已禁用。两处测试驱动停止记录保留在 [glass.out](../../../artifacts/release-103-1227/hands/release/glass.out) 与 [shiftWall.out](../../../artifacts/release-103-1227/hands/release/shiftWall.out)。
- 触发是否正确与按钮能否看见分开裁定。遮挡是已确认的显示问题，不把空间面板被遮挡时通过测试驱动点击到控件当作玩家可以看见或操作。

## 星图交互与手势边界

6.3 的 PID 7354，未勾选开场教程。对同一星图记录不同操作路径。

- [锁定微波背景](../../../artifacts/release-103-1227/hands/release/shellPick.png)后，注视展开菜单，再用[单手拖动](../../../artifacts/release-103-1227/hands/release/starPan.png)和[双手拉开](../../../artifacts/release-103-1227/hands/release/starZoom.png)。[首次定位](../../../artifacts/release-103-1227/hands/release/navFindMe-02.png)中，行星与卫星课的三个按钮在视野内。平板搜索木卫一能锁定，经重置和解除搜索选择后，手指在居中位置再次直接掐捏，命中 local/Sol/body/木卫一。[应用内选中日志](../../../artifacts/release-103-1227/hands/release/chart.log)与[画面](../../../artifacts/release-103-1227/hands/release/touchIo.png)一致。选中放大球的尺寸与基础视图分开判断。
- 外侧设置面板仅在合适的眼距显示。[将星图放远](../../../artifacts/release-103-1227/hands/release/placeFar.png)后，模拟眼手点击重置未获得平台业务回调。三次尝试见 [关节点选](../../../artifacts/release-103-1227/hands/release/starReset-motion.log)、[眼手指针](../../../artifacts/release-103-1227/hands/release/pointerReset-motion.log)和[调整视向](../../../artifacts/release-103-1227/hands/release/innerReset-motion.log)。保持 275 ms 的一次模拟右手柄扳机使[第一次重置完成](../../../artifacts/release-103-1227/hands/release/stickReset-motion.log)，同次保持的后续回调在过渡中被拒。已恢复眼手模式并[重新选中微波背景](../../../artifacts/release-103-1227/hands/release/starFromOrigin-00.png)。R40 各动作可走通，眼手重置仍需真机核对平台分发。
- [一次模拟右手序列](../../../artifacts/release-103-1227/hands/release/storeStar-motion.log)中，单个连续 630 ms 捏合段先收起星图，557 ms 后再次进入放置预览。[实屏](../../../artifacts/release-103-1227/hands/release/itemList.png)有绿色预览框，下一次捏合确认放置。改为较短的[200 ms 捏合段](../../../artifacts/release-103-1227/hands/release/shortStoreStar-motion.log)，星图只收回一次。此前相同的较长序列也有[一次收起](../../../artifacts/release-103-1227/hands/release/hideStar-motion.log)。此次现象涉及 26 关节模拟和跟手预览，未判定是模拟器采样还是产品消抖，也不能据此推算真机误触率。

## 收藏卡的操作栏

[点击“使用”](../../../artifacts/release-103-1227/hands/release/buyMoonCard1After-ui.json)后已进入选星图，商品操作栏还保留在前景。[平板实屏](../../../artifacts/release-103-1227/hands/release/tabletSlide.png)下方的“关闭”仅收起操作栏。点完后[选星页完整显示](../../../artifacts/release-103-1227/hands/release/afterCardClose-02.png)。玩家容易把这个“关闭”理解为取消选星。

通过注视和捏合选择木星后出现四颗卫星。选中[木卫一](../../../artifacts/release-103-1227/hands/release/chipIo-02.png)并确认，库存[从 1 变为 0](../../../artifacts/release-103-1227/hands/release/cardEnd-01-ui.json)。商品操作栏和选择页面可以同时保留，这一点与 StoreAppScreen.kt 中独立维护 selectedId 和 pickerOpen 的逻辑相符。

## F4 手动观察跃迁

本轮玩家在模拟器移动了“玩家位置”以观察跃迁。静置段开始约 36.7 秒后视向变化，约 63.1 秒处出现 HUD 物品教程。跨团段眼位移动约 0.69 m，浮动窗 #3 一度偏到侧方约 94.2° 并转入 DORMANT。航行仍正常停靠 PGC 1014，最终读数为已结束，航点 1/1，跳过 0。保留此次操作和到站证据，两段都不作为同机位性能样本。不将此次移动归为相机自行漂移。

初版分析只核对启动朝向，现按事先约定的同视向条件增加全程眼位、视线、手势、教程触发与窗口状态检查。所有轮次统一复核，详见 [各段视向证据](../../../artifacts/release-103-1227/gate/input-coverage.csv) 与 [F4 原始记录](../../../artifacts/release-103-1227/gate/F4/upgrade/live.log)。

## F5 至 F7 的视线与窗口位置

F5 的相机没有平移。静置的 564 条眼追读数均偏离正前方，期间有 62 种方向，60.5 秒时触发物品教学，故静置段不入选。直飞时眼位固定，984 条眼追读数都是同一方向，双窗均活跃，没有额外教学或操作。该段按原规则计入，平均回调 34.19 Hz，1% Low 7.86 Hz，28 个间隔超过 100 ms。这里区分模拟眼球方向与实际机位，不把视线操作归因于玩家相机漂移。

眼手模式会把模拟器窗口里的鼠标移动映射为视线。F6 和 F7 在应用启动前把本轮新开的 PICO 测试窗口置于已有窗口之后，以减少接收鼠标移动的机会。两次窗口均保持可见，宿主端尺寸都是 657 × 734。未改变运行模式、画面尺寸、窗口内的玩家位置或屏保设置。宿主窗口前后顺序也可能改变模拟器调度，应保留这项实验条件，不能据此判定应用代码导致性能变化。

## 双窗静置三项低于既定标准

F1、F6、F8 均保持眼追正前方，未检测到屏保干扰，静置三轮的平均回调分别为 57.17、41.35、47.23 Hz。F7 方向虽固定，但 568 条读数均偏向右下方，静置段不入选。F8 只补静置，沿用 F1 的系统默认层叠顺序，在测试实例自己的配置里将窗口初始左边距从 100 调整到 935，避开开机时的指针区域。F8 同样未达到 52 Hz，不能将低值全部归因于层叠顺序。跨团分数在 F6 后已固定，F7 的直飞有到站记录，作为有效备用保留。

平均回调、1% Low 与 0.1% Low 的有效样本中位数为 47.23、14.74、9.23 Hz。P99 50.000 ms 达标。三轮平均 PSS 相近，回调差异明显。本轮没有在完全相同的宿主负载下切换代码版本，不能将这三项差异直接归因于卫星或教程。详见[性能明细](performance.md)。不为改善成绩重选样本。
