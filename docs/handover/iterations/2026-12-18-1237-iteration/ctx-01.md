# 上下文检查点 C1：接入点与资源

- 时间：2026-12-18 12:46:06
- 触发原因：threshold
- 运行目标：极光号可选互动新手教程

## 1. 当前计划与状态

T1 P1 进行，T2 P2 合成中，T3 P2、T4 P3、T5 P3 待做。

## 2. 已完成的工作（含证据）

docs/voice/tutorial.json、tools/companion_voice/tutorial.py，.tmp-tutorial-voice.log 记录合成。

## 3. 关键决策与依据

在 LaunchTimeline.black 后延迟 mount，共用开场附件，退出后进入原装配。练习独立，避免污染飞行和存档。

## 4. 不可丢的事实

content/LaunchScene、LaunchRig、LaunchPanel、HomePage TEST_INTRO。PortholeEditorHost.sampleCabinHand 需要隔离副作用，保留 BUG-0411 hostContext 和 StageToContentFrame。复用 SnapGuides、NavAnchorHandGrab、CompanionAudio、HummingbirdRig。

## 5. 卡点与绕过

未连设备。模拟器用 docs/emulator/avd。已有未提交的权限与手眼改动需保留。

## 6. 下一步

完成流程和练习，接入模型及配音，验证。
