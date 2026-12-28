# 上下文检查点 C2：跟随回归与位置接线

- 时间：2026-12-23 15:30:39
- 触发原因：threshold
- 运行目标：动态天空跟随真实位置，保留画质，以有界缓存降低 CPU 和 GPU 压力，保护帧率

## 1. 当前计划与状态

T1、T2 完成。正在接线 T3，之后 T4、T5。

## 2. 已完成的工作（含证据）

sky-red.log 4 失败 → sky-t2.log 46 通过。SkyFollow 按订单基线追赶，InteriorSkyRadiance 观察点和视线同转。

## 3. 关键决策与依据

不在帧内烘图。使用单层球、位置阈值和环绕格点，原图就绪前保留。

## 4. 不可丢的事实

GalaxySkyPlacement、FlightSaveCodec、PortholeSpace 已开始修改，接下来改 PortholeEditorHost。用 JBR 执行 Gradle。

## 5. 卡点与绕过

无。设备性能须分开验收。

## 6. 下一步

1. 完成主循环及退出。2. 有界缓存。3. 画质、性能、集成与记录。
