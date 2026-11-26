# Loop 2 修改摘要清单（2026-11-27）

> 用途：第 2 轮"测试 → 审查 → 修复 → 提交"循环的**回滚索引**。每条写清"改了什么 / 为什么 / 怎么验"。
> 回滚方式见 §5；缺陷记录见 [`BUG-0214`](../bugs/BUG-0214-system-detach-leaves-stale-surface-interference.md)。

## 1. 代码 · 新增

| 文件 | 内容 | 为什么 |
| --- | --- | --- |
| 无 | 本轮没有新增源文件 | 本轮唯一缺陷是早退分支漏更新读数，局部补归零即可 |

## 2. 代码 · 修改

| 文件 | 改了什么 | 为什么 / 风险 |
| --- | --- | --- |
| `tablet/PortholeEditorHost.kt`（+14 行） | `SYSTEM-DETACH` 分支 `return` 之前补 `session.setSurfaceInterference(false, false)` 与 `updateLandingAssessment(bodyCenterAu = null, terrain = null, surfaceRadiusM = 0.0, upUnit = null, altitudeM = Double.NaN, label = null)`；注释写明"本帧到此 return，走不到下面的天体聚合" | 拆场后干扰读数与降落评估会停在拆场前最后一帧，座舱还给已销毁天体画逃逸圈（BUG-0214）。风险点：无 —— 只影响拆场那一帧之后的状态，聚合路径本身未改 |

## 3. 文档

| 文件 | 内容 |
| --- | --- |
| `docs/bugs/BUG-0214-system-detach-leaves-stale-surface-interference.md` | 新：拆场后读数冻结（已修复 · 模拟器已验证） |
| `docs/bugs/BUG-0213-preset-switch-occasionally-blocks-main-thread.md` | 次数 1 → 2；补定向复现证据（2K→4K 首次 1220 ms）与复现历史 #2 |
| `docs/bugs/README.md` | 症状表 +1 行（BUG-0214）；索引表 +1 行、BUG-0213 行更新（次数 / 状态 / 验证） |
| `docs/review/loop2-audit-2026-11-27.md` | 新：本轮审查报告（A1–A3） |
| `docs/handover/handoff-2026-11-27-loop2.md` | 新：本轮阶段性汇总（测试覆盖 / 修复 / 下一轮计划） |
| 本文件 | 新：修改摘要清单 |

## 4. 验证结果

| 手段 | 结果 |
| --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **432 类 / 4 152 例 / 0 失败 / 1 skipped** |
| 模拟器 · 拆场读数（修复后同路径） | `status` → `干扰=否 锥=否 天体=15 弧=0 离地=无`；`landing status` → `判定=NO_TERRAIN 离地=NaNm 天体=—` |
| 模拟器 · 拆场前对照（修复前） | `干扰=是 锥=否`、`离地=100.000m 天体=地球`，10 s 不变 |
| 模拟器 · 自动降落 / 起飞 / 出舱 / 回舱 | 月球航线 `DOCKED 5.000m` → `TAKEOFF` → 全虚拟 Stage 出舱 → `board` 回舱，全程无异常日志 |
| 模拟器 · 星图 / 舷窗 / 设置 | 冷启点云初始化、层级开关、舷窗增删改撤销、语言与文字缩放、预设切换均正常 |
| BUG-0213 定向复现 | 2K→4K 首次 1220 ms（超过 800 ms 判据，未超过 1800 ms 超时） |

未验证：真机全部项；预设解码是否在主线程（需 `perf` 采样）。

## 5. 回滚

| 方式 | 位置 |
| --- | --- |
| git 提交 | 本轮结束时的提交（提交信息 `fix(tablet): 拆场归零干扰与降落读数；Loop 2 测试审查`） |
| 提交前状态 | 上一个提交 `022b87f`（Loop 1 修复） |
| 文件级快照 | `F:\gitsave\SpaceTraveler-snapshots\loop2\`（bundle + tree zip + `SNAPSHOT.md`） |
| 单点回滚 | 只回退 `PortholeEditorHost.kt` 的 14 行补丁即可；文档改动无运行时影响 |
