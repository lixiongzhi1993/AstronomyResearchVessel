## 1. 当前计划与状态
T2 完成，T3 和 T4 收尾，T5 回归中。
## 2. 已完成的工作（含证据）
原图 iteration/O1.png，多轮对照 final/、coast/，最终 verify/。coast-hd 两套新图来自同一 Kotlin 方法。原机 8 项已恢复，临时包已清理，见 restore.txt。
## 3. 关键决策与依据
对光学海岸滤除 360 km 以下脊线，低频海盆叠加扭曲与小岛，限频图集抗锯齿。贴地水线和碰撞不改。
## 4. 不可丢的事实
artifacts/planet-integration/emulator/README.md 是旧版基线。iteration/ 目录下 probe.py 通过 ADB 8766 还原同址，batch.py 用 shot.py 八帧。仅 emulator-5554，不推送 GitHub。资料看 research-01-atmosphere.md。
## 5. 卡点与绕过
模拟器 Pico 文件系统报错且包校验异常，已停止原机，改用独立 CoastTest 5556 复测。
## 6. 下一步
核验最新包冷启动、实时、4K 全球/球冠，补回归用例，检查索引、清理隔离机。
