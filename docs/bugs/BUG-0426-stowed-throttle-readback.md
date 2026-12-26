# BUG-0426 · 收起驾驶组件后手动接管看起来回中

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-25 |
| 最后更新 | 2026-12-26 |
| 状态 | 已定位诊断读数错误，模拟器已验证收起和展开的读数，实物抓握待验 |
| 复现次数 | 3 轮，12 月 25 日、26 日原验收及本轮新模拟器 |
| 影响模块 | `cockpit/adapter`、`tablet`、模拟器验收 |
| 回归锁 | `CockpitControlDeckTest.hiddenCockpitNeverReportsAStaleSlideAsThePilotInput` |
| 相关文档 | [飞行控制](../design/flight-controls.md)、[首个异常](../testing/release-102-1225/report.md) |

## 1. 现象

R19 抓杆接管后，自动驾驶退出。调试命令先报告 0.610，1 秒后 `cockpit status` 报 0.500。与 [BUG-0069](BUG-0069-throttle-reset-on-tab-switch.md) 的页签切换主动写零分开记录。

## 2. 复现条件

收起驾驶组件，顺序执行 R3 摇杆、R4 平板、R5 抓杆、R6 全停，随后重新执行火星航线并以杆位 0.61 接管。记录 0.12 秒、1 秒和再展开后的飞控值及滑架实际位置，最后才按全停。另做展开、收起各 6 次的独立对照。

## 3. 根因

收起期间 `advanceCockpit` 直接返回。旧状态文本取上次绘制的杆位和滑架 z 坐标，二者都可能停在上次全停的 0.500。飞控 `FlightSession.throttleLever()` 仍是 0.610。若上次收起前恰为 0.610，同一错误读取也会显示成功。

## 4. 修复

诊断文本单独报告飞控杆位和驾驶组件可见性。收起时模型值、z 和关节回读均标为不可用。展开后继续通过滑架 z 独立反算杆位，保留识别渲染不同步的能力。飞行动力学、全停和自动驾驶接管逻辑不变。

## 5. 验证

旧同源辅助包在新建模拟器上 12 次独立接管飞控均为 0.61。原失败顺序重复三轮，9 次飞控采样均为 0.61。首轮隐藏读数 0.500，再展开后 0.610。三轮展开后均为 0.610。保留[原始失败](../../artifacts/rc102-stability-1226/before/perf/clean/responses.jsonl)、[分组对照](../../artifacts/rc102-stability-1226/before/perf/base-salvo/responses.jsonl)和[顺序复验](../../artifacts/rc102-stability-1226/before/perf/base-proof/responses.jsonl)。

## 6. 复测清单

1. 运行上述单测，同时覆盖展开后模型真的落后于飞控的反例。
2. 执行 R3 至 R6 和 R19，核对运行状态、`status` 的飞控值、`cockpit status` 的可见性及重新展开后的滑架回读。
3. 单独按全停，检查飞控与可见模型都回到 0.500。

## 7. 复盘

模拟器命令写入的接管意图能验证控制逻辑。真手抓取和触觉仍须在头显上复核。

## 交付源码复验

[同源回放](../testing/release-102-stability-1226/cases.csv) 中，Perf R19 在组件收起时接管，飞控 0.610，隐藏滑架读数为空。Probe S03 展开后接管，飞控和可见滑架读数均为 0.610，位移 −0.0154 m。两次航线均停止。重复三次的 CK08 未执行，正式包手势抓住摇杆只验证抓放事件。
