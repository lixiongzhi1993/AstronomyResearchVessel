# 交接 2026-11-30（第二轮：把上一轮 5 条未完成全部收口）

> 上一轮（[`handoff-2026-11-30.md`](handoff-2026-11-30.md)）只做了**下降侧**（视距上限 + 预装配）。
> 本轮把那份交接里列的 5 条未完成逐条关闭：起飞侧退层交接、乙（交叉淡入）定性、单块生成耗时口径、
> LOD 弹入、BUG-0231。**没有新增功能面**，只补了边界与账目。

## 1. 变更内容

| 文件 | 改了什么 | 为什么 |
| --- | --- | --- |
| `surface/SurfaceDrawDistance.kt` | 新增 `TERRAIN_BAND_EXIT_MULTIPLE = 1.03` + `canKeepTerrainBand`；注释写明"倍数作用在**视距**上 ⇒ 高度 +6.1%" | 进/退带用同一个判据时，上升穿过 545 m 当帧收层 ⇒ 窗外闪一下（BUG-0160 复现 #7） |
| `porthole/PortholeSpace.kt` | 新增 `surfaceViewCoverage()`：CPU 读斜坡 alpha，GPU 在画时 snapTo(1)，未激活 0 | 交接门需要一个**可读的覆盖度**；GPU 路径拿不到逐像素 alpha（KB C92） |
| `tablet/PortholeEditorHost.kt` | `terrainExitHandoverSinceNanos` / `terrainExitHandoverActive`：退带时先等窗面覆盖 ≥0.98（上限 3 s）再收地形；交接期间不 `setTerrainOwnedBody(null)`、不收天空穹顶 | 「新层画满 → 旧层退」，替代做不出来的交叉淡入 |
| `universe/SystemBodyTable.kt`（新） | 天体几何表：主星 + 行星 + 卫星，按显示名查 | BUG-0231：`waypointBodyGeometryOf` 只遍历行星/卫星，恒星航点永远不可达 |
| `tablet/PortholeEditorHost.kt` | `waypointBodyGeometryOf` / `obstructionBodiesOf` 改查同一张表 | 导航瞄的 / 判遮挡的 / 画出来的同源 |
| `test/.../SystemBodyTableTest.kt`（新，4 例） | 按天体类型穷举 | 回归锁 |
| `test/.../ChunkBuildBudgetTest.kt`（新） | 721 顶点单块建块 80 ms 闸门 | 禁止"靠模拟器数字降网格分辨率" |
| `test/.../SurfaceDrawDistanceTest.kt` | 滞回断言收紧成 **577 留 / 579 退** | 原文只断言 550 留，锁不住上沿；566 m 这个数字也是错的（见 §4） |
| `autopilot/DescentProfileProbe.kt`（新） | 垂直段剖面的纯函数判定：律速 / 实测速 / 判定（吻合·偏慢·偏快·不动·无法判定）+ 日志行 | BUG-0207 的唯一一次观察**没有逐秒采样**，而当时能用的 `LANDING-ALIGN` 只在"有落点"时打（那次没有落点）⇒ 补一条不依赖落点的 1 Hz 探针 |
| `tablet/PortholeEditorHost.kt` | `logDescentProfile`（1 Hz `LANDING-PROFILE`）+ 采样记忆 + "长帧 ⇒ 无法判定" 门；`resetDescentProfileProbe` 在锁定航点 / 取消导航 / 调试摆位 / 离开垂直段时清记忆 | 拿旧时间戳算秒速会误报"不动"；长帧会让秒速虚高两个量级 |
| `test/.../DescentProfileProbeTest.kt`（新，7 例） | 律同源 / 实测由两次采样给出 / 0.34 m/s 必须判偏慢 / 末段不误报 / 不动与偏快 / **长帧改判无法判定** / 日志字段 | 判据锁 |

文档：`docs/changes/2026-11-30-takeoff-exit-handover.md`（新）、`docs/changes/README.md`、
`docs/bugs/BUG-0160-...md`（状态 → 已修复·待真机，§5.1 / §8 #7 / §9）、`docs/bugs/README.md`（两行）、
`docs/bugs/BUG-0231-...md`、`docs/design/landing-world-transition-research.md`（§5 乙 → 平台边界、§7 问题 1 已答）、
`docs/knowledge-base/pico-emulator/05-observed-limits.md`（**C92**）、`docs/knowledge-base/CHANGELOG.md`。

## 2. 开发总结（已验证的结果）

同一天复跑的两条边沿（模拟器，地球 23°N/10°E，`landing hover` 连续升降）：

```
下降 05:42:55.771 T3-RIG: 上屏翻牌（预装配转可见）显示 63 块
     05:42:55.775 SURFACE-VIEW: T3 地形接管 天体=地球      ← 4 ms 后
起飞 05:43:12.647 T3-EXIT: 开始交接 天体=地球 离地=578.4m
     05:43:12.698 T3-EXIT: 交接完成 窗面覆盖=1.00 等待=0.05s 离地=580.0m
     05:43:12.699 T3-RIG: 上屏收起（预装配转隐藏）收起 62 块
     05:43:12.733 SURFACE-VIEW: T3 地形接管 天体=解除（退回 T1/T2）
```

- 多次独立爬升的交接等待：**0.05 / 0.09 / 0.11 s**；另有一次窗面在 3 s 内没到 0.98 走超时分支
  （3.77 s 硬切），**仍无黑帧** —— 超时分支的作用是"宁可硬切，也不留两块同时不完整"。
- 画面判据（本轮新拍）：700 m（T2 窗面）vs 521 m（T3 地形），窗区纯黑比都 **0.002**、
  逐行均值相关 **0.980**、窗区差分 mean 13.2 / p95 54。两张都不是空帧，明暗带位置一致。
- 上一轮的同机位 560 m A/B（地形 vs T2）：窗区平均差 14.4 / p95 85 / 无全黑帧。两次结论同向。
- 乙（交叉淡入）**判定为平台边界**，三条证据见 KB **C92**：GPU 窗面必须 OPAQUE、
  地形材质接 opacity 会让整份材质从 bundle 静默消失、窗面着色器没有 alpha 输出。
- 单块生成 1.7–3.3 s 是 **QEMU/Houdini 翻译税**：同一块在宿主 JVM **8.1 ms**（KB C91）。
  结论写进 `ChunkBuildBudgetTest` 的 80 ms 闸门，**不允许**据此降网格分辨率。
- 「接管后 54 块陆续上屏」已随预装配消失（62–63 块与接管同毫秒），不再需要淡化代码。
- **BUG-0207 取证设施上线并验证**（模拟器，`land 2000` → `landing start`，06:07）：
  1 Hz `LANDING-PROFILE` 共 **31 行 = 28 `吻合` + 3 `无法判定`，0 误报**，段末停靠 5 m。
  其中一次 `实测=906 m/s / 律速=161 m/s` 被正确判成 `无法判定` —— 那是 `landing start`
  第一帧卡了 **3.98 s**、"位置落位"把 ~1000 m 位移压进一个采样窗口造成的**伪影**；
  第一版探针把它报成"偏快"，已用"窗口内最长帧 > 0.5 s ⇒ 无法判定"修掉（§10.3）。
- `:app:testDebugUnitTest` **4 525 例 / 0 失败 / 1 跳过**；`python tools/index/build_index.py --check` 退出码 0。

**未实测**：545–578 m 的**帧级**断崖（模拟器 `screencap` 单帧 ~2.5 s 且会冻结，覆盖不了 0.1 s 的窗口）、
真机接管高度 / 交接耗时 / 首帧光栅耗时（决定 3 s 超时够不够）。

## 3. 未完成工作

1. **真机复测**（唯一大项）：接管高度、交接等待、`surfaceViewCoverage()` 在真机 GPU 路径上的首帧耗时。
   若真机首帧 > 3 s，要把 `TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS` 抬到实测值 ×2，而不是猜。
2. `BUG-0207`（地表接近下降极慢 0.34 m/s）仍 `观察中 · 未复现`；**取证设施已上线**（1 Hz
   `LANDING-PROFILE`，不依赖落点），下次再出现按记录 §10 直接读三行。真机若出现短于 1 s 的卡顿，
   需把采样间隔从 1000 ms 调到 500 ms（按真机日志定，不预调）。
3. `BUG-0208`（真实跃迁的装配窗口）仍待选接管方（A/B/C 三案），属跃迁侧、不在本轮 5 条内。

## 4. 注意事项（本轮新踩的）

- **滞回倍数作用在视距上，不是高度上**：`h ≈ D²/(2R)` ⇒ ×1.03 的视距在高度上是 **+6.1%**
  （地球 545 → **578.2 m**）。本轮之前的文档与注释一律写成 566 m，是把 3% 直加到高度上的算法；
  已按实测 `T3-EXIT 开始交接 578.4m` 全部改正。下次改这个常数，先算高度再写文档。
- **滞回是单向的**：下降时不读 `canKeepTerrainBand`，否则"什么时候开始有地"会随上一帧状态漂移。
- **交接门只在 `preloadOnly && terrainPublishedLastFrame` 时启动**；门关着的时候每帧都要
  `terrainExitHandoverSinceNanos = 0L`，否则下一次进带会带着旧的计时走超时分支。
- **超时分支不是失败**：窗面 3 s 没盖满说明 T2 起不来，此时硬切比"两块都不完整"更好。
  日志里 `等待 > 3` 的那一行要能读到，别当异常。
- 取证前先 `porthole side` 确认 `Portal=开 显示=星空`；`显示=玻璃` 说明窗挂在悬浮墙上，
  拍到的是舱壁（`porthole attach 1 front` + `porthole save`）。
- **位置型落位的"速度"必须标注观测窗口**：`LANDING-PROFILE` 的 `实测` 是"两次采样之差 ÷ 时间差"，
  一帧 3.98 s 会把 1000 m 位移压进一个 1 Hz 窗口 ⇒ 读出 900 m/s 的假速度。
  判定已用"窗口内最长帧 > 0.5 s ⇒ 无法判定"，但**读日志的人也要先看 `帧=`**。

## 5. 不要做

- ❌ 用"模拟器 1.7–3.3 s"降网格分辨率或改块尺寸 —— 那是翻译税，宿主 JVM 8.1 ms（KB C91）。
- ❌ 为了"更保险"把 `PRELOAD_REACH_MULTIPLE` / `TERRAIN_BAND_EXIT_MULTIPLE` 再往上抬：
  前者让高空段多跑重帧，后者吃掉 `1.2 × D` 的地平线余量。
- ❌ 重新去给 T2/T3 加 alpha 通道"再试一次"：这是平台边界，不是没试过（KB C92 三条证据）。
- ❌ 把 `canKeepTerrainBand` 用到下降侧当进带判据（会把单向滞回变成双向回差，边界高度漂移）。
- ❌ 在交接期间调 `setTerrainOwnedBody(null)` / 收天空穹顶（T2 淡入时背板只剩星空）。
- ❌ 把 `LANDING-PROFILE` 的 `实测` 当"船的真实速度"：它是**1 Hz 观测窗口的平均**，
  `帧` 大于 0.5 s 时判定已经是"无法判定"，别拿它去改剖面常数。
