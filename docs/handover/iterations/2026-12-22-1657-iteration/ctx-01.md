## 1. 当前计划与状态
T1 完成，T2、T3 在复核。T4 等待首包。
## 2. 已完成的工作（含证据）
compile.log 通过。官方 CLI 已生成两份材质。模拟器尚未核验新版本。
## 3. 关键决策与依据
判定目录和物理量，保留地貌参数。双端 53 传熔岩、金属及雾色强度。
## 4. 不可丢的事实
artifacts/planet-integration/emulator/README.md 是旧版基线。iteration/ 目录下 probe.py 通过 ADB 8766 还原同址，batch.py 用 shot.py 八帧。仅 emulator-5554，不推送 GitHub。资料看 research-01-atmosphere.md。
## 5. 卡点与绕过
旧 Gradle 工程不再包含 editor-asset。按 BUG-0124 用本机 spatialbundle pack 及项目预编译包。
## 6. 下一步
1. 核验 APK 和无包截图。2. 大气及着色器回归。3. 高清连拍及清理。
