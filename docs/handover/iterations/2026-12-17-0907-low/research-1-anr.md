# 调研 R1：无真机时的帧率与ANR证据边界

- 日期：2026-12-17
- 对应任务：T4
- 卡点现象：ADB 与 mDNS 均无已连接真机。

## 1. 问题定义

识别输入分发超时，区分主线程执行、可运行等待和挂起。保留真机验收缺口。

## 2. 检索记录

检索词为 Android input dispatch timeout、Perfetto sched_switch sched_waking、google perfetto Apache。

| 来源 | URL | 版本 / 日期 | 许可 | 可借鉴的具体机制 | 是否采纳 |
|---|---|---|---|---|---|
| Android 官方 | https://developer.android.com/topic/performance/anrs/diagnose-and-fix-anrs | 2026-12-17 访问 | 仅引用说明，无代码复用 | 5 秒输入超时、主线程和系统竞争 | 是 |
| 调度教程 | https://perfetto.dev/docs/data-sources/cpu-scheduling | 2026-12-17 访问 | 仅参考 | sched_switch 与 sched_waking 联合识别运行和等待 | 是 |
| Perfetto | https://github.com/google/perfetto | 2026-12-17 访问 | Apache-2.0 | 系统跟踪及 trace processor | 参考方法，使用设备内置 atrace，未引入依赖 |

## 3. 候选方案

A 直接根据旧头显日志计数，代价低，但节流日志无帧分母，只能佐证热点。B 在测试包逐帧记录，在未插桩包用系统跟踪对照，代价是额外构建与采集扰动，能复核调度与帧体。选择 B，按设备单列，不向真机外推。

## 4. 第一性原理裁决

保留飞行模拟、触发条件和渲染路径，监控只在独立镜像采集。真实屏显结论需同版头显数据。

## 5. 结论与验收判据

模拟器取得系统 ANR、调度与逐帧样本。见 docs/testing/emulator-1217/report.md。真机未连接，保留测试入口，未声称真机通过。

## 6. 未采纳与风险

不以节流告警计算 Low。调度跟踪不会直接给出 GPU 耗时。仅使用完整 first.atrace，未使用截断跟踪。
