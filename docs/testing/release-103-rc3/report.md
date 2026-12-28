# v1.0.3 第三次候选的试验记录

这批记录仅对应签名包 `3b16f491afda55fb4c8abd24f4374462cf13ecf4214018338cecd428afa82a95`。收到卫星轨道布局反馈后冻结该批次，后续在[新一轮记录](../release-103-rc4/plan.csv)独立重跑。此处没有发布或改写历史结论。

- 7,484 项单测中通过 7,483 项，既有跳过 1 项。[逐例记录](cases.csv)写入 52 项通过和两项依赖头显的未测。其余项目在冻结前没有完成判定。
- 从木卫一到 PGC 1014 用时 230.820 秒，反向验证用时 237.255 秒，各两次引擎启动且跳过零站。抵达后中心距离 53.2 千米，净高 44.3 千米。跨团航程恢复到百万光年量级。返回太阳系后仪表中的本局位移约 6.4 千光年，记录的是按飞行速度积分的位移，不能当作持久星表的绝对坐标或累计里程。
- [坐标取证](../../../artifacts/release-103-rc3/coord/)中固定窗直线样本有 55 对双向对应，漂移中位数 0 像素，均小于 1 像素。两帧星点长轴相对星尘方向的中位偏差为 5.23° 和 4.71°。交接闪光处导航光点曾有 116.34° 的旧方位残留。后继版本核对异步网格和当前帧方向。
- [PICO 6.3 原始星图](../../../artifacts/release-103-rc3/hands/release/navStar-06.png)能看到卫星圈跨越主轨。[靠近教学卡的窗口](../../../artifacts/release-103-rc3/hands/release/eyeSetLocation.png)可能挡住操作键。两套签名包模拟器都已正常退出并做磁盘检查。

## 后续开发验证

保留 [源代码快照](../../../artifacts/release-103-rc3/baseline/source-before-orbits.zip)。下列结果来自单独的开发构建，未计入本候选的签名测试。

[计算对照](../../../artifacts/release-103-rc3/coord/bands.csv)和[模拟器截图](../../../artifacts/release-103-rc3/lessons/perf/orbitDisplay/SAT02.png)显示新布局缩小了红圈并拉开了密集区域。使用旧固定坐标点选土卫六时读回土卫七，保留在 [SAT04 原始回执](../../../artifacts/release-103-rc3/lessons/perf/orbitDisplay/responses.jsonl)。测试坐标已按模型实际中心重新计算。PGC 1014 依次展开 [24 个行星系](../../../artifacts/release-103-rc3/lessons/perf/orbits-proc.csv)，12 个有卫星。[8,192 个种子的几何检查](../../../artifacts/release-103-rc3/coord/orbit03.xml)在加入相邻轨道上限后通过。
