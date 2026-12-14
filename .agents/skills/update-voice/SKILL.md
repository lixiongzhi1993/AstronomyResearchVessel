---
name: update-voice
description: 用户说“更新语音资料”或要求同步 SpaceTraveler 物体教程、蜂鸟问答语料和预录音频时使用。按实际操作整理知识库，划分播报素材，用 SpaceVoice 的 cute_girl 预设增量生成并验证。仅调试 STT 或麦克风时无需使用。
---

# 更新语音资料

从 SpaceTraveler 仓库根目录操作。先定位本轮改动的物体，再更新材料。不能只重跑合成。

## 1. 核实使用说明

读用户指定范围、相关 Kotlin 实现与界面文案、近期 docs/changes、docs/design 及 docs/voice/objects/*.json。未指定范围时对照 git 工作区和上次语料更新以来的功能变化。按实际可用操作补齐新增物体，修订改名、前置条件、按钮和故障说明。区分已实现与计划功能。不得编造设备读数，静态回答只提示可检查的条件。保留用户未提交的其他改动。

## 2. 整理知识和播报

每个物体一个 UTF-8 JSON 文件，以现有条目为模板。object 是名称，sources 列仓库内依据，instructions 写使用流程和限制。clips 按单一用途拆分，每段独立回答一个问题。长流程拆成有不同问法的步骤，避免依赖自动连续播放。保留未变语义的稳定小写英文字母 id，全库唯一。

每条写 answer 和多个 questions。问法不带唤醒词，含口语、名称和常见困惑，对照 CompanionGuide 的句式过滤。禁止用纯动作命令当问法。answer 最多 27 字，朗读与显示不同时另写 speech（最多 45 字，音频短于 10 秒）。“啾啾”仅作蜂鸟名字，不作语气助词或拟声。问法不含名字前缀，回答和朗读只在介绍名字时用“我叫啾啾”等明确称名句式。避免含糊代词。不改召唤门控、静音或音源路由。不得把真实用户语音、内部说明或凭据写进台词。

日常对话维护 `docs/voice/objects/chat.json`，id 使用 chat 前缀，按完整短句匹配，不参与教程 TF-IDF 排名。保留 chatpresent、chatunknown、chatlost 等路由标识。问法不写名字前缀，所有请求由公共入口先判定句首。避免为动作、否定句和未唤醒的闲聊添加兜底语音。

## 3. 预览与合成

读 E:\pico\labs\voice\README.md 和 voice_presets.py，核对 cute_girl 为 zh-CN-XiaoxiaoNeural、+20Hz、-2%、+0%。预设漂移时先报告差异，禁止自动换声。仅经 SpaceVoice 使用在线 edge-tts 合成公开台词。Python 环境依赖见该子项目 requirements.txt。

1. 执行 `python -X utf8 tools/companion_voice/build.py --prepare`，复核 docs/voice/materials.json 的分段、读音和差异。
2. 执行 `python -X utf8 tools/companion_voice/build.py`。脚本调用子项目 tts_core.synthesize，预录存入 app/src/main/assets/guide，记录 docs/voice/recordings.json。只改问法可复用音频。失败时查报错并复跑，缓存位于 artifacts/voice-cache。仅明确要求重新录制才用 --force。删除条目时检查对应旧文件是否被本地改过。
3. 禁止直接编辑派生清单、answers.txt 或 WAV 来消除校验错误。

## 4. 验证和交付

执行 `python -X utf8 tools/companion_voice/build.py --check` 及 `.\gradlew.bat :app:testDebugUnitTest --tests "*CompanionGuideTest"`。Windows 按 README 配置 JAVA_HOME。补测新增物体的改写问法、错配与收起动作拦截。若改 Kotlin，按 maintain-index 更新索引。未获本轮真机授权不启动真机。

报告物体与问法变化、生成和复用数量、缺失或失败、测试结果和可试听样本。音频格式校验与人耳试听分开标记。

## 天文知识

长文编辑 docs/voice/astronomy.json，维护名称别名、类型、中文简介、NASA 主题页、国内官方备选页和匹配关键词。核对实际页面，避免同名误配。卡片共用 astronomy 的简短提示，不逐篇朗读。运行 build.py 同步打包，再用 --check 校验，并补跑 AstronomyArchiveTest。知识量统计分开报告教程数、录音数、卡片数。

## 飞行播报

自动状态播报单独维护 docs/voice/flight.json，不加入问答检索。执行 python -X utf8 tools/companion_voice/flight.py 生成并裁剪，再加 --check 验证。新增键同步 FlightVoice 资源映射和 FlightAnnouncementsTest。数字小于一秒，预告句时长修改须核对倒计时，详见 docs/changes/2026-12-14-flight-voice.md。
