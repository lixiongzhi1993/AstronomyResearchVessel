# ADR-0002：飞行时天分成"无限远弥散天 + 世界星点"两层

- 日期：2026-11-08
- 状态：已采纳（仅在本预研子项目内；父项目集成方式未定）

## 背景

静态天球贴图能解决"停着看一片天"，但相机一移动就暴露两个问题：

1. **平移视差为零**：贴图上的星钉在球面上，飞过去时一颗都不动，像"天是一堵墙"；
2. **换天是硬切**：两张不透明大图之间没有连续态，必须用闪光壳盖住（父项目 `SkyBackdropTransition`）。

要回答"飞出本天空球范围时怎么切"，先得决定天空本身是不是"一张图"。

## 选项

| 选项 | 平移视差 | 换天方式 | 代价 |
| --- | --- | --- | --- |
| A. 全贴图（现状） | 无 | 闪光遮挡 / 硬切 | 低；但永远需要"藏" |
| B. 全部三维星点 + 程序化弥散光 | 有 | 不需要切 | 每帧生成 / 采样成本高；远处结构仍要低频近似 |
| C. 无限远弥散天 + 有限三维星点（本决定） | 有（星点层） | 星点自然变稀；弥散天按距离渐变 | 需要一层烘焙底图 + 一套流式星场 |

## 决定

选 **C**：

- **弥散天**（银河带、尘埃、星云、团内弥漫光）烘焙成 cubemap，按方向采样；
  相机平移不改变它，因为它代表"分辨不出的远处光"。
- **星点**用 30 ly 网格流式生成，带真实光年坐标；近星横移快、远星慢。
- 烘焙弥散天时 `starBrightness = 0`，避免与星点层双重计数。
- 切换策略默认 `PHYSICAL`：不换星表，弥散天在边界 ±8,000 ly 内 smoothstep；
  同时保留父项目的 `COVER_FLASH` 作为"必须换不透明资产"时的对照，以及 `HARD_CUT` 负面对照。

## 影响

- 新增 `flight/` 包：`FlightCamera`、`StarParticleField`、`SkyEnvironment`、
  `SkyRangeTransition`、`LeaveGalaxyScenario`、`FlightRenderer`、`FlightDemoApp`。
- 世界星点不存全银河星表：离开的格子直接丢弃，回访时由哈希重建同一批星。
- 星点亮度是"观感亮度"，不是物理光度；距离衰减、星数上限、薄盘标长都有意夸张
  （见 `docs/findings/2026-11-08-sky-particles-and-range-transition.md` §5）。
- 弥散天仍是一张烘焙图，所以**远处星系 / 星云的结构无法随位置变化**；
  本阶段只验证"从银河内部飞到虚空"这一种最常发生的变化。

## 复核条件

1. 需要"飞到另一个星系，天从银河带变成另一条带"——单张弥散天不够，
   要改成"按位置选 / 混合多张天图"，或把弥散天也做成程序化。
2. 头显里星点拖影过强 / 过弱——拖影长度依赖帧率（10 fps 演示 vs 72 Hz 运行时），
   需要决定是否加"按速度的艺术系数"。
3. 多扇舷窗同时换天——切换机必须全局唯一，不能每窗一份；
   本 demo 的 `SkyRangeTransition` 是纯逻辑，可被组合根共享。

## 相关

- 静态天球：[`ADR-0001-sky-offline-renderer.md`](ADR-0001-sky-offline-renderer.md)
- 本轮结果：[`../findings/2026-11-08-sky-particles-and-range-transition.md`](../findings/2026-11-08-sky-particles-and-range-transition.md)
- 父项目切换机：`app/src/main/java/com/spacetraveler/universe/SkyBackdropTransition.kt`
