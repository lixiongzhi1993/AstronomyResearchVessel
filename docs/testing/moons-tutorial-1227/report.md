# 天文科考船 · 卫星与发现式教程验收

2026-12-27，开发机本地时间。先完成卫星的开发与模拟器验证，再进行教程开发与模拟器验证。分段记录见[计划](../../plans/2026-12-27-moons-and-tutorial.md)和[迭代账本](../../handover/iterations/2026-12-27-0008-iteration/state.json)。

[打开本地画面与试听页](../../../artifacts/moons-tutorial/review.html) · [原始指令](../../../artifacts/moons-tutorial/receipts.txt) · [证据自动核对](../../../artifacts/moons-tutorial/check-evidence.log)

## 环境和边界

- PICO 模拟器 MoonTutorial，使用两份独立数据目录，串行复用端口 5626。Debug 包与常用包隔离，应用 ID 为 `com.spacetraveler.moonqa`。开发构建使用独立的输出目录和 [Gradle 配置](../../../artifacts/moons-tutorial/dev.gradle)。正式包、真机和历史验收数据均未动。
- PICO 界面查询与操作用于点击真实控件。其他模拟器输入包括调试命令、控制器射线与识别结果文本。四屏指代用模拟器提供的眼追数据，通过移动面板改变目标。测试没有接通麦克风。音频通过资源校验、播放回执与离线抽听验证。
- 截图用项目工具连拍，选择完整帧。画面取自模拟器合成输出。不能据此推断真人眼追精度、手势舒适度、头显双眼观感、帧率、GPU 负荷或发热。本轮没有启动旧性能验收或补充回归。

## 第一阶段 · 卫星

[需求和实现说明](../../changes/2026-12-27-moons.md) · [天文资料和入口审计](../../handover/iterations/2026-12-27-0008-iteration/research-1-topic.md)

| 项目 | 判据和观察结果 | 证据 |
| --- | --- | --- |
| 目录与缺项 | 太阳系主天体 1、行星及矮行星 13、主要卫星 33。已知值、空表与缺项分开处理。 | [数据单测](../../../artifacts/moons-tutorial/discovery5-tests/TEST-com.spacetraveler.universe.MoonModelTest.xml) |
| 程序生成 | 2,048 组固定样本中 1,008 个行星系无卫星，428 个母行星拥有多颗卫星，覆盖 9 种地貌。同一输入重建一致，交换母行星顺序不影响卫星集合。 | [生成测试](../../../app/src/test/java/com/spacetraveler/universe/MoonModelTest.kt) |
| 太空实景 | 木星近旁使用测试机位，再用俯仰、加速、全停与对准取得斜视角。卫星轨道闭合，穿过对应天体，普通与锁定配色均沿用主轨道，角宽减半。后几项用数值断言。 | [木星](../../../artifacts/moons-tutorial/jupiter-orbits.png) · [木卫一](../../../artifacts/moons-tutorial/io.png) · [断言](../../../app/src/test/java/com/spacetraveler/universe/MoonViewsTest.kt) |
| 沉浸式星图 | 预览和展开均按母子局部坐标。星图列出 47 个点，木星 0.0120 m、木卫一 0.0060 m。可选中木卫一。淡红轨道半宽。 | [星图](../../../artifacts/moons-tutorial/chart-raised.png) · [指令第 396 至 449 行](../../../artifacts/moons-tutorial/receipts.txt) |
| 抵达、HUD、驾驶台、商城 | 抵达示意与巡航目标保留同一名称。HUD 平面和立体共用布局。中央屏 UV (0.222, 0.616) 点中并锁定土卫六。商城使用一张收藏卡采集同一天体。 | [HUD](../../../artifacts/moons-tutorial/hud-system.png) · [指令第 487 至 505 行](../../../artifacts/moons-tutorial/receipts.txt) |
| 点击边界 | JVM 检查太阳系各点在三套界面的坐标、最近命中及商城画布范围。模拟器商城使用收藏命令，未逐个点击所有小球。 | [视图单测](../../../artifacts/moons-tutorial/discovery5-tests/TEST-com.spacetraveler.universe.MoonViewsTest.xml) |

卫星阶段 [开发构建与单测](../../../artifacts/moons-tutorial/moon-all2.log) 共 7,451 项，7,450 通过、1 既有跳过，0 失败。该阶段的[开发包指纹](../../../artifacts/moons-tutorial/moon-hash.txt)与最后阶段不同。

## 第二阶段 · 发现式教程

[需求和实现说明](../../changes/2026-12-27-discovery-tutorial.md) · [课程表](../../plans/2026-12-27-moons-and-tutorial.md#第二阶段课程表及验证点)

| 检查场景 | 观察结果 | 证据 |
| --- | --- | --- |
| 勾选并完整进入 | 五个场景的 16 个开场语音事件按顺序启动，均为 audio=true。可以看到握拳、掐捏、蓝网格、绿网格与星窗、即时握把、台沿搬动、转锚点和手眼示范。 | [最后一版的全程日志](../../../artifacts/moons-tutorial/checkedV5-test.log) · [握把](../../../artifacts/moons-tutorial/checkedV5-INSTANT.png) · [台沿](../../../artifacts/moons-tutorial/checkedV5-MOVECONSOLE.png) |
| 开场按钮 | 启动界面实际点击快进下一项，转至舷窗。点击跳过教程后进入座舱。 | [快进](../../../artifacts/moons-tutorial/checkedShort3b-intro-next-act.json) · [跳过](../../../artifacts/moons-tutorial/checkedShort3b-intro-skip-act.json) |
| 未勾选的新档 | 直接进舱。关闭 HUD 触发两句剑指课。取出唱片机依次讲制作、入轨、选歌和收回。同次再取无重复。只记录两个主题。 | [新档开关](../../../artifacts/moons-tutorial/fresh-enter-ui.json) · [日志](../../../artifacts/moons-tutorial/fresh-first-end.log) · [独立存档键](../../../artifacts/moons-tutorial/fresh-first-state.txt) |
| 未勾选的冷启动 | 保留未勾选。再隐藏 HUD、取出唱片机后计数仍为零。此后首次取平板才新增一项。 | [启动状态](../../../artifacts/moons-tutorial/fresh2-enter-ui.json) · [日志](../../../artifacts/moons-tutorial/fresh2-after.log) |
| 既有测试档与覆盖安装 | 已见 10 项，新增舷窗、星图布置、驾驶组件布置。重启后 13 项均保留，无自动播放。覆盖安装后能读回独立新档的首用标记。 | [增量](../../../artifacts/moons-tutorial/unchecked1.log) · [13 项](../../../artifacts/moons-tutorial/unchecked1-progress.txt) · [再次进入](../../../artifacts/moons-tutorial/unchecked2.log) · [升级后](../../../artifacts/moons-tutorial/hud4-eyes.log) |
| 恢复勾选 | 同一份记录也能重新触发剑指和唱片机。装配后、黑幕退场前隐藏 HUD，卡片就绪才开始播。重复操作不重播。 | [早关事件次序](../../../artifacts/moons-tutorial/checkedV5-steps.log) · [同次又取](../../../artifacts/moons-tutorial/checked4-record.log) · [逐条回执](../../../artifacts/moons-tutorial/receipts.txt) |
| 四屏的指代问答 | 眼追读数来自模拟器，屏幕依次放至该方向。见到位置航线、天体、飞行与物品栏四种自动课。提问分别命中 seeposition、seeorbits、seestatus、seeitems。 | [完整日志](../../../artifacts/moons-tutorial/hud4-eyes.log) · [天体屏卡片](../../../artifacts/moons-tutorial/eye-hud2-v4.png) |
| 物体与直接提问 | 在相同眼追方向分别取出星图和平板，指代回答随物品切换。提问可中断当前自动课，结束后接续，星图能快进到航点。不混淆唱片归还与整机收起。 | [最终日志](../../../artifacts/moons-tutorial/checked5-complete.log) · [归还唱片](../../../artifacts/moons-tutorial/ask-disc-return.png) · [问答匹配](../../../app/src/test/java/com/spacetraveler/companion/CompanionGuideTest.kt) |
| 在舱内控制讲解 | 点击卡片重播当前句、快进或跳过本段。唱片机讲完后卡片自动消失，另用主动问答验证跳过。 | [重听](../../../artifacts/moons-tutorial/fresh-player-repeat-act.json) · [快进](../../../artifacts/moons-tutorial/fresh-player-next-act.json) · [跳过](../../../artifacts/moons-tutorial/fresh-ask-skip-act.json) |
| 声音和字幕 | 1066 份问答，2989 种问法。另有 44 段课程录音和 25 张天文卡。验证蜂鸟近身、全局声源及安静时的字幕回退。抽听了手眼、剑指、收回唱片、沉浸式星图和左下屏样本。 | [问答检查](../../../artifacts/moons-tutorial/voice-check-hud.log) · [教程检查](../../../artifacts/moons-tutorial/tutorial-check-hud.log) · [近身播放](../../../artifacts/moons-tutorial/discovery-pass1.log) |

## 最终核对

- 收尾时再次运行[单测](../../../artifacts/moons-tutorial/qa-final-unit.log)、[问答清单检查](../../../artifacts/moons-tutorial/qa-final-guide.log)、[课程录音检查](../../../artifacts/moons-tutorial/qa-final-script.log)及[证据检查](../../../artifacts/moons-tutorial/final-evidence.log)，全部通过。[页面检查](../../../artifacts/moons-tutorial/check-review.log)覆盖 1460 像素宽的桌面和 560 像素容器内的 390 像素窄屏，17 个画面均能切换。

- [最终开发包构建](../../../artifacts/moons-tutorial/discovery5.log)成功，[安装](../../../artifacts/moons-tutorial/discovery5-install.txt)成功。[开发包 SHA-256](../../../artifacts/moons-tutorial/discovery5-hash.txt)为 `a6793e462565025ee9528dca9d2089a48f58618e7fd79e4e8b27a1caf02db28a`。
- JVM 共 7,465 项，7,464 通过、0 失败、1 既有跳过。跳过项为 SurfaceViewPreviewTest 的「单帧光栅化成本在可接受量级」。[原始 XML](../../../artifacts/moons-tutorial/discovery5-tests/)与[核对脚本](../../../artifacts/moons-tutorial/check-evidence.py)可在本地重查。
- 样本来自连续开发包。第 2 版暴露了黑幕退场之前关闭 HUD 漏提示的问题。第 3 版在装配时收事件，就绪后才显示并记忆。第 4 版校对四屏语料，第 5 版修正手模与握把、台沿的接触位置。未勾选跨进程在第 3 版验证，四屏眼追在第 4 版验证。最终版复核了勾选开场、早关 HUD、取唱片机、星图、平板与物体提问。
- 保留初次失败、过早访问、黑帧及半帧记录。截图依据完整帧选取，不能从单张图断言手势跟踪或动态流畅度。两台独立模拟器先后关闭。实体头显的手眼交互、麦克风识别、双眼画面和实际空间音量未验证。
- 图片、音频、测试脚本和开发包的原始文件位于本地项目与忽略目录，页面依靠相对路径打开。未发布或推送。
