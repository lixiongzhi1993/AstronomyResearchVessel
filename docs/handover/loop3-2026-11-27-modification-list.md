# Loop 3 修改摘要清单（2026-11-27）

> 用途：第 3 轮"定向回归 → 审查 → 修复 → 提交"循环的**回滚索引**。
> 本轮没有新生缺陷；改动全部是**两个旧缺陷的收口**。

## 1. 代码 · 新增

| 文件 | 内容 | 为什么 |
| --- | --- | --- |
| 无 | 无新增源文件 | 两处都是既有路径的局部修改 |

## 2. 代码 · 修改

| 文件 | 改了什么 | 为什么 / 风险 |
| --- | --- | --- |
| `tablet/PortholeEditorHost.kt`（+6 行） | `SYSTEM-DETACH` 分支补 `lastEscapeAxisStageDirection = null` 与 `space?.clearEscapeRing()` | Loop 2 的修复只清了 session 干扰位；逃逸圈的轴与可见性是独立状态，拆场后仍画圈（BUG-0214 第 2 次）。风险点：无 —— 与 `applyProximity` 的 else 分支同一写法 |
| `content/UniverseStage.kt`（+46 / −14 行） | ① 热切换把 `createSkyTexture`（`TextureResource.create`）与解码一起放进 `Dispatchers.IO`；② `loadSkyTextureWithFallback` 的 lambda 改为"做出已注册的贴图"；③ `createSkyTexture` 增加 ≥500 ms 的慢注册日志（含线程名）；④ 冷启动路径保持同步 | 4K 注册在主线程实测 1.2–6.6 s，主线程完全卡死（BUG-0213，KB C50 已证明可后台）。风险点：后台 `create` 会与主线程抢 CPU（KB C54），总时长不变；已用连拍与错误日志确认贴图仍能绑上 |

## 3. 文档

| 文件 | 内容 |
| --- | --- |
| `docs/bugs/BUG-0213-...md` | 重写：根因确认（主线程 `TextureResource.create`）、修复、线程判据、复现历史 #3 |
| `docs/bugs/BUG-0214-...md` | 次数 1 → 2；补第 2 次修复（圈）与完整复测清单 |
| `docs/bugs/README.md` | 症状表 BUG-0213 关键词；索引表两行（次数 / 状态 / 锁 / 验证） |
| `docs/review/loop3-audit-2026-11-27.md` | 新：本轮审查（A1 真根因、A2 修复不完整、A3 测量坑） |
| `docs/handover/handoff-2026-11-27-loop3.md` | 新：本轮汇总与循环收口结论 |
| 本文件 | 新：修改摘要清单 |

## 4. 验证结果

| 手段 | 结果 |
| --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **432 类 / 4 152 例 / 0 失败 / 1 skipped** |
| 模拟器 · 拆场四项 | `干扰=否`、`判定=NO_TERRAIN`、`nav status 逃逸圈=无`、`ring status 轴=无`（3 s / 7 s 两次保持） |
| 模拟器 · 预设切换 | 注册在 `DefaultDispatcher-worker-*`；切换期间命令 600–700 ms、无 `pending` |
| 模拟器 · 画面 | 连拍 6 帧均值 82.8 / 方差 47.4；舷窗内星点与银河带可见；`closed TextureResource` = 0 行 |
| 模拟器 · 跨域抽查 | 降落 start/cancel、档位、舷窗增删撤销、星图层开关均正常 |

未验证：真机注册耗时与拆场读数；4K 后台总时长仍是 6.4 s（KB C54，性能轮处理）。

## 5. 回滚

| 方式 | 位置 |
| --- | --- |
| git 提交 | 本轮结束时的提交（信息 `fix(content,tablet): 贴图注册移出主线程 + 拆场清逃逸圈；Loop 3 收口`） |
| 提交前状态 | 上一个提交 `e1e0ea8`（Loop 2） |
| 文件级快照 | `F:\gitsave\SpaceTraveler-snapshots\loop3\`（bundle + tree zip + `SNAPSHOT.md`） |
| 单点回滚 | ① 回退 `UniverseStage.kt` 即回到"主线程注册"；② 回退 `PortholeEditorHost.kt` 的 6 行即回到"圈不清" |
