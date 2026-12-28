## 1. 当前计划与状态
T2–T4 交叠进行。
## 2. 已完成的工作（含证据）
iteration/retest 下 Mercury、Ceres 开关对照和 Earth 4K 已采集。ocean.bundle 为第三版，含两套材质。
## 3. 关键决策与依据
用户截图对应 O1，需同时修轨道水陆掩码和冷加载的地貌入口。保留真实高度场、种子。
## 4. 不可丢的事实
artifacts/planet-integration/emulator/README.md 是旧版基线。iteration/ 目录下 probe.py 通过 ADB 8766 还原同址，batch.py 用 shot.py 八帧。仅 emulator-5554，不推送 GitHub。资料看 research-01-atmosphere.md。
## 5. 卡点与绕过
R5 出现合成半帧，后续给八帧采集加失败重试。
## 6. 下一步
复制第三版，打包安装，复测 O1 O2，回归及还原。
