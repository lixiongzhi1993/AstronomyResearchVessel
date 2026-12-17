# 上下文检查点 C2：纹理候选和装载代码

- 时间：2026-12-17 11:11:54
- 触发原因：threshold
- 运行目标：BUG-0399 优先，保画质的分阶段加载和飞行优化

## 1. 当前计划与状态

T1、T2 已完成首轮，T3 P1 代码写入并验证中，T4 P1 双入口和长航线，T5 P2 真机。

## 2. 已完成的工作（含证据）

DDD7CBD1 首轮 4K 包 .tmp-opt399/entry/cold.csv 正在写入。连拍 D01、I01 地球可见。新包进度 .tmp-opt399/flight.log。

## 3. 关键决策与依据

I02 装配帧 4240 ms，新包在 UniverseStage 用 hadFlight 将首次推进错帧。飞行吸积环走 ArrivalRingPreload，按种子提前创建，水幕每片保留一份几何缓存。

## 4. 不可丢的事实

只读 Pico emulator-5554，adb 用 E:/AndroidDev/sdk/platform-tools，18766。此前 PGC 1014 脚本 docs/testing/emulator-1217/retest.txt S11–14。

## 5. 卡点与绕过

无真机。模拟器保持只读直到全部验证结束。

## 6. 下一步

检查 flight.log 和测试，构建探针包。新包复测双入口与航线。更新文档、索引。
