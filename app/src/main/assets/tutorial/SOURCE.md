# 极光号教学素材

## 骨骼手模

[Godot XR Tools 原始目录](https://github.com/GodotVR/godot-xr-tools/tree/6fc5361db295c12b5e51ee5b9fee09751a4458e7/addons/godot-xr-tools/hands)中的 Hand_low_R.gltf、Grip.res、Pinch Flat.res。手模作者为 DigitalN8m4r3（Miodrag Sejic）。[原始许可](https://github.com/GodotVR/godot-xr-tools/blob/6fc5361db295c12b5e51ee5b9fee09751a4458e7/addons/godot-xr-tools/hands/License.md)为 CC0 1.0，随包附 hand-CC0.txt。

在工程根目录运行 `python tools/tutorial_hand/build.py`，按固定版本与文件校验值复建 hand.glb。保留 26 关节、蒙皮权重和 938 三角形，换金色半透明材质。握拳与捏合各保持三秒，调整拇指和食指的接触点。推杆演示在练习坐标中镜像为左手。原 Sword 片段保留，座舱讲解卡由 LessonIllustration 绘制剑指手形和上下划动。运行时离线播放，模型没有手势输入能力。

## 蜂鸟讲解

台词源为 docs/voice/tutorial.json。运行 `python tools/companion_voice/tutorial.py`，复用项目的蜂鸟语音预设，生成 WAV 和带时长、文本及文件指纹的 script.json。独立问答在 assets/guide。其他物品使用应用原有资源。
