# 修改报告：全息沙盘的摆位、可见性与建件节流

- 日期：2026-11-13
- 触发：用户反馈（模拟器实测）
- 影响面：需求 · 设计 · 代码（`starmap` / `window/demo` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（摆位） | 沙盘中心 `y = CENTER_HEIGHT_M = 0.94`（隐含"Stage 原点就在地面"） | 沙盘中心 `y = 地板高度 + CENTER_HEIGHT_M`；地板高度由组合根扫到后告知 | 用户 2026-11-13「圆柱星图桌面落在地面舷窗上有重叠遮挡」；实测模拟器假房间地板 `y=0.39` |
| 2 | 设计（房间布置） | 地面观察舷窗落点 = 玩家正前方 1 m | 地面观察舷窗落点 = 左前方 1 m（`FLOOR_LEFT_OFFSET_M = -1.0 m`） | 同上：桌面投影 `x∈[-0.34,0.34] z∈[-1.39,-0.71]` 完全盖住窗心 `(0,·,-1.0)`、椭圆 0.6×0.4 m |
| 3 | 设计（可见性） | CMB 壳 `opacity = 1.0`、双面 | 家位 `0.30`、移开后 `0.15`，只画外表面（`BACK` 剔除） | 用户 2026-11-13「看不见星图模型」；观察者在壳外，不透明双面球必然挡住内部点云 |
| 4 | 设计（尺寸） | `MODEL_RADIUS_M = 0.30`（桌面半径 0.34） | `MODEL_RADIUS_M = TABLE_RADIUS_M` | 用户 2026-11-13「星图模型需要缩小到直径与圆柱桌面直径相同」 |
| 5 | 实现（坐标系） | 点云 / 壳直接挂场景根，局部坐标当绝对坐标用 | 5 个构件统一挂 `rigRoot`（位置 = 沙盘中心），只写局部坐标 | 见 [BUG-0075](../bugs/BUG-0075-starmap-model-off-table-and-invisible.md) |
| 6 | 实现（主线程预算） | 星图 5 个构件"每帧建一件"，没有帧间时间预算 | 新增 `StarMapBuildPacer`：两次创建至少隔 **2.5 s** | 见 [BUG-0049](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) 第 17 次复现 |
| 7 | 调试入口 | 无 | `starmap status` / `starmap layer <层> <on\|off>` / `starmap place <x> <y> <z>` | 纯几何缺陷"截图看不出是哪条"，需要读数 |

## 2. 每条变更的展开

### 2.1 沙盘中心跟地板高度走

- **原来的设计**：`starmap/adapter/StarMapRig.kt` 的 `defaultStarMapAnchorM()` 返回
  `Vector3(0f, StarMapSandbox.CENTER_HEIGHT_M, -1.05f)`，即 `(0, 0.94, -1.05)`；
  `CENTER_HEIGHT_M` 的语义是"桌面离地 0.94 m"。等价于**假定地板在 `y = 0`**。
- **新的设计**：`defaultStarMapAnchorM(floorHeightM)` = `(0, floorHeightM + 0.94, -1.05)`。
  组合根在房间扫描出承载面后调 `starMapHost.setFloorHeightM(地板面的 y)`；
  沙盘若已建好，`StarMapRig.moveTo()` 把它和面板背板一起挪过去（幂等，值不变则不动）。
- **为什么改**：`porthole side` 逐点探测给出"`窗=6` 的面距随探测点 y 一比一变化" ⇒ 地板是水平面、
  位于 `y ≈ 0.39 m`。桌子底座 `0.94 − 0.88 = 0.06` 因此埋在地板下 0.33 m，
  桌面只有 0.55 m 高 —— 用户看到的是"桌面塌到地板上"。
- **影响**：`StarMapSandboxHost` 的 `anchor` 从 `val` 变成随 `floorHeightM` 变化的取值器；
  `StarMapRig.debugMoveTo` 更名为 `moveTo`（调试与地板适配共用一处写变换）。
- **没覆盖的**：地板**倾斜**（非水平面）时不适用；此时仍按 `originM.y` 当平面高度。

### 2.2 地面观察舷窗让开星图桌

- **原来的设计**：`window/demo/MultiPortholeLayout.kt` 的地板 / 天花板落点是
  "玩家眼睛前方 `FLOOR_CEILING_FORWARD_M = 1.0 m` 那个点投到面上"，地面窗心 ⇒ `(0, 0.39, -1.00)`。
- **新的设计**：槽位新增 `lateralM`（沿 Stage −X 的额外偏移），地面槽位取 `FLOOR_LEFT_OFFSET_M = -1.0 m`
  ⇒ 窗心 `(-1.00, 0.39, -1.00)`。硬下限 `FLOOR_CLEARANCE_MIN_M = 0.30 + 0.34 = 0.64 m`
  写成常量并由 `MultiPortholeLayoutTest` 卡住（避免以后有人把偏移调小）。
- **为什么改**：`0.30`（窗椭圆半长轴）+ `0.34`（桌半径）= 0.64 m 是"桌面投影不擦到窗沿"的几何下限；
  取 1.0 m 留 0.36 m 余量，同时仍在玩家一低头就能看到的左前方（约 45°）。
- **影响**：地板窗位置变化；天花板窗、四壁窗不动。安装日志补了**窗心世界坐标**（原来只有面距，
  平面坐标读不出左右，无法核对）。
- **没覆盖的**：小户型（地板半宽 < ~1.5 m）时落点会被夹进面内，让位量可能不足 —— 以"整扇窗压在面上"优先。

### 2.3 CMB 壳改半透明 + 只画外表面

- **原来的设计**：`StarMapScale.SHELL_HOME_OPACITY = 1.0`、`SHELL_MOVED_OPACITY = 0.5`，
  壳材质 `cullingMode = NONE`（双面）。
- **新的设计**：家位 `0.30`、移开后 `0.15`，`cullingMode = BACK`。壳的职责变成
  "标出可观测宇宙边界"的玻璃球，内部点云透过它可见。
- **为什么改**：观察者始终在壳外（壳半径 0.309 m，眼到中心 ≥ 1.8 m），不透明双面球 = 一面墙。
- **没覆盖的**：壳的亮度/纹理对比没有量化判据，仍是人眼；点云光点（0.55–1.55 mm）在 2 m 外
  只占 1–2 px，是否加亮未定。

### 2.4 模型边界半径绑定桌面半径

- **原来的设计**：`MODEL_RADIUS_M = 0.30f` 与 `TABLE_RADIUS_M = 0.34f` 各写一个数。
- **新的设计**：`MODEL_RADIUS_M = TABLE_RADIUS_M`，语义是"模型（含点云最外缘）直径 = 桌面直径"。
- **影响**：点云筛点用的边界从 0.30 变 0.34（点更多一点）；壳半径改为
  `0.309 = 0.34 × (13930/15323)`，即"可见的 CMB 壳"比桌面小 9%，这是"模型边界 = 观测宇宙 × 1.10"
  的既有设计结果，没有改动。

### 2.5 星图建件加时间闸门

- **原来的设计**：`StarMapRig.start()` 把 5 个构建闭包排进队列，`update()` 每帧取一件。
- **新的设计**：`StarMapBuildPacer.canStart(lastStartNanos, nowNanos, interval)`，间隔 2.5 s；
  单测 `StarMapBuildPacerTest` 钉住判定语义（首次立刻允许 / 未到间隔拒绝 / 时钟倒退拒绝）。
- **为什么改**：模拟器只有 12–15 fps，"每帧一件" = 0.4 s 内连做 5 次原生网格创建，
  实测单帧 `帧体=2505 ms（2272ms@ST/starMap）`，越过 5 s 输入派发窗口 ⇒ ANR 弹窗。
- **没覆盖的**：主线程原生资源创建仍是"每个生产者一套闸门"（舷窗 `PortholeBuildQueue`、
  星图 `StarMapBuildPacer`），没有全局预算入口 —— 见 BUG-0049 §9。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0075`](../bugs/BUG-0075-starmap-model-off-table-and-invisible.md) | 新建：模型不在桌上 / 看不见 / 比桌面小 |
| [`docs/bugs/BUG-0076`](../bugs/BUG-0076-starmap-table-on-floor-porthole.md) | 新建：桌子落在地面舷窗上 + 埋进地板 |
| [`docs/bugs/BUG-0049`](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) | 第 17 次复现（生产者换成星图建件）；教训补"分帧 ≠ 时间预算"；§9 补"全局预算入口未做" |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加 BUG-0075 / BUG-0076 两行；BUG-0049 次数 16 → 17 |
| [`docs/design/navigation.md`](../design/navigation.md) §2.4 | 沙盘摆位改成"桌面离**地板** 0.94 m，地板高度由宿主告知"（原文写"正前方 1.05 m"，未提地面） |
| [`docs/index/`](../index/README.md) | `files.md` / `modules.md` 探针 + `symbols` 重生成（本轮新增 `StarMapBuildPacer`、`MultiPortholeLayoutTest` 等） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `starmap.*` + `window.demo.*` 全绿（含新增 `StarMapBuildPacerTest`、`MultiPortholeLayoutTest`） | JVM 已验证 |
| `starmap status` | `锚点=(0.00,1.33,-1.05)`、`桌半径=0.340 模型边界半径=0.340 壳半径=0.309 壳不透明度=0.30`、5 构件 `可见=true`、`队列剩=0 件` | `模拟器已验证` |
| 日志 | `地板高度 0.39 m → 沙盘中心 y=1.33 m`；`地面 / 椭圆 id=6 … 窗心=(-1.00,0.39,-1.00)` | `模拟器已验证` |
| A/B 截图 | `starmap layer shell off` 6.6% 像素变化（露出内部暗底 + 稀疏光点）、`table off` 47% | `模拟器已验证` |
| 帧统计（`res`） | 240 样本：间隔均 42.2 ms、p95 41.7、最大 83.3；**帧体均 16.3 ms / 最大 39.1 ms**；无 >500 ms 帧 | `模拟器已验证` |
| ANR | 冷启动 + 建件全程 `am_anr` 0；`dumpsys activity lastanr` 仍是 07:24:20（修复前那次） | `模拟器已验证` |

**未验证的部分**：

- **真机**：地板高度、壳透明度观感、点云亮度、建件成本都只有模拟器数字。
- 点云在真机分辨率下是否"够亮"没有量化判据。

## 5. 未决问题

1. **主线程资源创建的全局预算入口**未做（两个生产者各一套闸门），见 BUG-0049 §9。
2. 五向观察舷窗是**验收布置**（`DEBUG_OBSERVATION_PORTHOLES = true`，其修改报告写着"验收后置回 false"）。
   置回 `false` 后地面窗不存在，2.2 的让位自然失效；现在保留是因为赛事要"多窗口"的可见证据。
   何时关闭需要产品决定。
3. 「可见的 CMB 壳直径（0.618 m）比桌面（0.68 m）小 9%」是否要改成同径 —— 取决于
   "模型边界 ×1.10" 这个设计要不要为观感让步，未决。
