# 2026-12-23 动态天空跟随

目标为飞船停下后天空能收敛到当前观察点，保留原有分辨率、积分质量和单层不透明绘制，允许有上限的缓存。不得以减少采样或降低显示帧率换取速度。

| 任务 | 验收 |
|---|---|
| T1 复现 | 迟到、折返、方位、旋涡亮度有对照。 |
| T2 跟随 | 迟到后停船也更新，折返不误绑，环绕有采样，丢单可重试。 |
| T3 接线 | 航段、可定位落点、存读档、边界和母星系跟随一致，姿态复合正确。 |
| T4 预算 | 纹理有界复用，冷暖烘焙对照，像素与亮度差有证据。 |
| T5 集成 | 跑 JVM、构建与可用设备，单列真机帧时间和观感的验收状态。 |

依据 [PICO 纹理](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_纹理.md) 和 [材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md)。[执行记录](../handover/iterations/2026-12-23-1521-cpu-gpu/)。

T5 复测补充。原 AVD 离线后停机只读检查，只在独立目录复测，原始盘不修复、不清空。见[隔离依据](../handover/iterations/2026-12-23-1521-cpu-gpu/research-1-topic.md)。
