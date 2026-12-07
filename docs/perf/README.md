# docs/perf：性能报告与开关表

口径统一：`模拟器已验证` / `真机已验证` / `未验证` 三档（见 `shared-knowledge-base`）。
**模拟器数字不能当真机性能预算**；GPU 只能取宿主计数器（KB C48），且是"模拟器整机"口径。

| 文件 | 内容 |
| --- | --- |
| [`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md) | 五个场景（舱内 / 浏览器窗口 / 网页视频 / 行星近旁 / 沉浸播放）的帧间隔、帧体、逐组件切片、CPU / GPU / 多核读数；35 段执行顺序与串行依据；逐模块消融与其噪声陷阱；缺口清单 |
| [`module-switches.md`](module-switches.md) | `perf module` 开关表、耦合捆绑理由（地形+水体、飞行链）、不可关的归集行、消融纪律 |

复现手段（都在 app 内，不需要宿主侧 profiler）：

```text
perf on | off | reset
perf report [raw [条数]]     模块汇总 / 逐切片
perf order                   帧内 35 段顺序 + 依据 + 实测耗时
perf modules                 开关状态
perf module <key> <on|off>   消融
perf children                本进程 vs 兄弟进程（Gecko / :media / :gpu）
res                          帧间隔 / 内存 / 热线程 / 宿主不可见的 GPU
```
