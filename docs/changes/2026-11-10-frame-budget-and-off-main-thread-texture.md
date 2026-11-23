# 修改报告：卡顿治理改为「帧预算 + 单价下降 + 贴图创建移出主线程」

- 日期：2026-11-10
- 触发：用户反馈「贴天体表面 / 行星系内高速超巡时画面卡顿」，并选了修法 C
- 影响面：性能策略（节流判据）· `universe` / `surface` / `navigation` 三个包
- 关联缺陷：[BUG-0065](../bugs/BUG-0065-frame-rate-collapse-every-frame-rebuild.md)（已修复）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 性能策略 | T2 曲壳带「逐窗判定，判到就画」：3 扇窗同时到点 ⇒ 一帧付 3 份光栅化 | 判定与配额分离：按 **25 ms 帧预算**每帧最多画预算内的扇数，超预算延后、下一帧按「没图 → 注视窗 → 最久未刷新」补上 | 模拟器实测 567–1008 ms/帧（BUG-0065 §3 根因 A） |
| 2 | 性能策略 | `TextureResource.create` 在主线程 | 主线程只准备 `Bitmap`，创建走 `ST-T2-Upload` 单线程执行器，回主线程换绑；后台失败永久降级回主线程 | 官方 api-reference 无 `@MainThread` 标注 + 模拟器实测可行（KB C50） |
| 3 | 正确性修复 | 法线差分用**不带限**的 `heightM`（4 次 × 9 层噪声），而高度已带限 | 差分改走**带限**高度场（与画出来的高度同源）；权重 ≤ 0 直接返回球面法线 | 高度与法线同源是「带限」的定义；旧写法会让远处法线随纹素闪 |
| 4 | 性能策略 | `detailWeight > 0.0` 就算 36 层噪声（80° 半角时权重 0.058） | 加 `NORMAL_DETAIL_MIN_WEIGHT = 0.15`：低于它直接用球面法线 | 0.058 权重只带来约 1.7° 的光照差，肉眼不可分 |
| 5 | 性能策略 | 轨道线判据只有「相对位移 0.05%」 | 并联**帧数下限 4 帧**；换锁定绕开它 | 低帧率下相对位移判据恒真（BUG-0065 §3 根因 B） |
| 6 | 性能策略 | `SAMPLES_PER_RING = 240`（13 条 ≈ 12.5k 顶点） | `128`（≈ 6.7k 顶点，−46%） | 折线误差 3 mm vs 线宽 21 mm |
| 7 | 性能策略 | 一扇窗**整幅**光栅化（130–270 ms，帧预算只决定画几扇） | 拆成 8 片跨帧推进（`SliceJob` + `surfaceRenderTasks`），单帧 30–54 ms；`finish()` 才羽化 | 帧预算管不了单扇成本（见 §2.6） |

## 2. 每条变更的展开

### 2.1 T2 曲壳带：帧预算取代「判到就画」

- **原来的设计**：`PortholeSpace.showSurfaceView` 在 `skyRigs.forEach` 里边判边画。判据是纯函数
  `surfaceRasterDecision`（四档 A/B/C），它只回答「这一扇该不该画」。
- **新的设计**：分两阶段。
  - 阶段 A：逐窗判定，把 `DRAW` 的窗收进 `pending`（`PendingSurfaceRaster`），**先不画**。
  - 阶段 B：按优先级排序（`hasTexture=false` 最先 → 注视窗 → 最久未刷新），
    用 `System.nanoTime()` 量本帧已花时间，**超过 `SURFACE_VIEW_FRAME_BUDGET_NANOS = 25 ms`
    就停**，剩余数量记进日志的「预算延后 N 扇」。
  - 第一扇**永远画**（不看预算）：一扇都不画时窗面停在旧图，而「该画却总被延后」
    在日志里与「判据没通过」长得一模一样。
- **为什么改**：3 扇窗同时到点时，`surfaceRasterDecision` 会一起放行 —— 判据本身没错，
  错在「一帧能画几扇」这件事没有任何人管。
- **影响**：`SURFACE-VIEW` 日志多出「预算延后 N 扇」与「帧预算 25ms」；
  「本帧画 3 扇」变成「本帧画 1 扇」。
- **没覆盖的**：单扇 `t2Raster` 仍是 130–270 ms（超过 25 ms 预算本身），
  所以「每帧一扇」在模拟器上就是上限。真正进帧预算需要**行分片**，见 §5。

### 2.2 `TextureResource.create` 移出主线程

- **原来的设计**：`SurfaceWindowMaterialSlot.upload` 里 `createSurfaceViewTexture(image)`
  → `TextureResource.create(bitmap)`，全在主线程。
- **新的设计**：
  - `SurfaceViewAdapter.kt` 拆成三个入口：`surfaceViewBitmapOf(image)`（纯 CPU）、
    `createSurfaceViewTextureFromBitmap(bitmap)`（可在后台）、`createSurfaceViewTexture(image)`（同步兜底）。
  - `SurfaceWindowMaterialSlot` 新增 `bind(texture)`（只做主线程的「换绑 → 关旧图」）
    与 `noteFailure(message)`。
  - `PortholeSpace` 持有 `surfaceUploadExecutor`（`ST-T2-Upload` 单线程）、
    `surfaceUploadHandler`（主线程回投）、`backgroundTextureUploadUsable`、`disposed`。
  - 每扇窗有 `uploadInFlight`：在途时不重复提交（否则慢帧下会积压一串贴图，
    全部建完再一张张绑，画面反而跳回几秒前）。
- **为什么改**：这是本轮**最大的一项**。模拟器实测 `t2Upload` **800–919 ms**（128×85 与 128×131
  一样慢 ⇒ 平台对象成本，与像素数无关）。留在主线程时它一帧就吃掉整帧预算，
  其它四项改动加起来都不如它多。
- **依据**：官方 api-reference 的 `TextureResource.create` / `MeshResource.createWithMeshModel`
  **都没有 `@MainThread` 标注**；文档只建议「复杂资源用协程加载」。
  项目内此前有两处注释推断「必须在渲染线程」，属于未核实的约定 —— 已在 KB C50 记下实测结论。
- **影响**：`FRAME:` 明细里不再出现 `ST/t2Upload`；新增 `ST/t2Bind`（主线程换绑，应 < 5 ms）。
  失败路径：后台 `create` 抛异常 → `backgroundTextureUploadUsable = false` → 之后走主线程同步，
  行为回到修复前（慢但不坏）。
- **没覆盖的**：`close(previous)` 仍在主线程（`bind` 里）。实测 `ST/t2Bind` 未出现在慢帧明细里，
  说明它没有独立成本；若真机上出现，需要再把它也挪走。

### 2.3 法线带限（正确性 + 性能）

- **原来的设计**：`TerrainHeightField.normalAtInto` 的四个差分采样点调 `heightM`（全层）。
  调用门槛是 `detailWeight > 0.0`。
- **新的设计**：
  - `normalAtInto(..., detailWeight: Double = 1.0)`：`detailWeight ≤ 0` 时直接写球面法线并返回；
    否则差分走 `continent + detail × weight`（与 `heightForTexelM` 同一个表达式）。
  - `TerrainSurfacePainter` 的调用门槛从 `> 0.0` 提到 `>= NORMAL_DETAIL_MIN_WEIGHT (0.15)`。
- **为什么改**：
  1. **正确性**：高度已按纹素地距带限，法线却用不带限的高度 —— 远处法线随纹素抖，光照闪斑。
  2. **性能**：`normalAtInto` 是 T2 单纹素成本的八成（4 × 9 = 36 层噪声）。
     半角 80° 时权重 0.058，这 36 层换来的只是 5.8% 的法线偏移。
- **影响**：`normalAtInto` 默认参数保持 1.0，`normalAt`（向量版）与既有单测逐位不变
  （`TerrainScalarOverloadTest` 覆盖）。
- **没覆盖的**：`detailWeight ∈ [0.15, 1)` 时仍按全层差分算（`detailHeightM × weight`）。
  可以进一步按权重少采几层 octave，但那会改变高度与法线的一致性，需要单独评估。

### 2.4 轨道线：帧数下限 + 降采样

- **原来的设计**：`OrbitRingRefreshGate.shouldRefresh` 只看「相对位移 > 0.05% × 到主星距离」或换锁定。
- **新的设计**：
  - `shouldRefresh(cruise, locked, ringCount, frameIndex)`：`movedEnough && frameGapSatisfied`；
    `frameGapSatisfied` = 距上次重建 ≥ `ORBIT_RING_MIN_FRAME_GAP (4)` 帧。
  - 换锁定**绕开**帧门控（玩家点了锁定要立刻看到样式变化）。
  - `frameIndex` 默认 `NO_FRAME_INDEX (Long.MIN_VALUE)` = 不做帧门控（单测 / 一次性路径行为不变）。
  - `SAMPLES_PER_RING` 240 → 128。
- **为什么改**：模拟器超巡一帧走 0.0032 AU，3.3 AU 处就是 0.097% > 0.05% ⇒ 判据恒真 ⇒ 每帧重建。
  帧数下限把频率从「与帧率成反比」扭成「与帧率成正比」。
- **影响**：`PortholeEditorHost` 新增 `orbitRingFrameIndex`，在 `refreshOrbitRings` 判定**之前**自增。
  新增单测 `SystemOrbitRingsTest."超巡低帧率下 重建频率由帧数下限约束"`。
- **没覆盖的**：13 条线里绝大多数投影几乎重合（文档已写「最大偏角 0.04°」），
  理论上可以归并成「一条基准环 + 13 段行星亮弧」，把 6.7k 顶点再降到 ~1.5k。
  本轮没做 —— 它要改 `OrbitRingPath` 的语义，且「线必须穿过行星」是硬承诺，需要单独做视觉验证。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0065-…md` | 状态→已修复；§4 修复表；§5 前后对比数据；§6 复测清单新增 5–7 条；§7 新增教训 5；§9 未决重写 |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | 新增 **C50**：`TextureResource.create` 单次 800–919 ms 且**可在后台线程**调用 |
| `docs/knowledge-base/CHANGELOG.md` | 追加 C50 一行 |
| `docs/changes/README.md` | 本报告索引一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 + `res` + `FRAME:` 明细（贴表面 80°，纹素地距 2147 m） | `帧体均` 1118 → **157.9 ms**，最大 6076.9 → **256.7 ms**，CPU 单核 45.3% → **20.2%**；「本帧画 3 扇」→「1 扇」；`t2Upload` 不再出现在明细里 | `模拟器已验证` |
| 同上（**行分片后**，`res reset` 后 25 s） | `帧体均` 157.9 → **50.6 ms**，最大 256.7 → **110.6 ms**；`ST/t2Raster` 130–270（整扇）→ **30–54 ms**（单片）；日志 `推 1 片 / 在途 2 扇`；6.0 fps | `模拟器已验证` |
| 拼缝 | JVM：分片与整幅**逐像素一致**（新增单测锁）；模拟器：4 张连拍未见横向接缝 | `模拟器已验证`（未做像素级接缝检测） |
| 同上（超巡满杆） | `帧体均` 82.3 → **21.1 ms**，最大 962 → **56.7 ms**；`ST/cruiseOrbitRings` 201–852 → **7–24 ms**；CPU 单核 **10.7%** | `模拟器已验证` |
| `res` 热线程（表面场景） | 出现 `ST-T2-Upload`，占单核 **1.7%** ⇒ 贴图创建确实离开了主线程 | `模拟器已验证` |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿（含新增帧门控用例） | JVM 已验证 |
| `python tools/index/build_index.py --check` | 退出码 0（`symbols` 重生成；`files.md` 补 `CelestialSystemSource` / `MoonBodyTest` 行并给 5 个受影响文件补探针；`modules.md` 改「T2 窗面近景」「系内超巡」两行） | 已验证 |
| 真机 | `帧体` 是否同量级、`t2Raster` 单扇耗时、`ST/t2Bind` 是否有独立成本 | `未验证` |

## 5. 未决问题

1. ~~**`t2Raster` 单扇 130–270 ms**~~ → **已解决（同日 §2.6 行分片）**：单帧 `ST/t2Raster`
   降到 30–54 ms，`planet 80` 稳态 `帧体均` 157.9 → **50.6 ms**、最大 256.7 → **110.6 ms**。
   代价是这张图的时刻比当前帧早 8 帧（模拟器 ≈0.8 s），见 §2.6「代价」。
2. **轨道线重合归并**（见 §2.4「没覆盖的」）。这是把 6.7k 顶点降到 ~1.5k 的唯一手段，
   但要改 `OrbitRingPath` 语义并做「线仍穿过行星」的视觉验证。
3. **`ST/t2Bind` 的独立成本**（主线程 `close(previous)`）没有单独隔离测量；
   目前慢帧明细里没看到它，按「无成本」处理，真机上若出现再挪。
4. **真机上的时间判据主导性**。模拟器帧间隔被平台节流成 1000 ms（窗口被遮挡时），
   所以本轮结论全部以 `帧体` 为准；真机 72 Hz 下 `SURFACE_VIEW_MIN_INTERVAL_MS = 200`
   会重新成为主导，届时「每帧一片」会变成「每 200 ms 一片」的量级，需要重新量。
   同理 `SURFACE_VIEW_SLICE_COUNT = 8` 在真机上预期 1–2 帧跑完（一帧能推 3–5 片），`未验证`。
5. **分片的像素级接缝检测没做**。目前只有「JVM 上分片与整幅逐像素一致」这一条硬锁
   + 模拟器截图目视。若将来改羽化或行边界，必须补一条截图级的接缝检测。

## 6. 同日追加：行分片（§2.6）

- **原来的设计**：一扇窗在一次 `showSurfaceView` 里整幅光栅化（130–270 ms），
  帧预算只能决定"这一帧画几扇"。
- **新的设计**：`SurfaceViewRasterizer.SliceJob` 把一幅图拆成
  `SURFACE_VIEW_SLICE_COUNT = 8` 片（每片 = `ceil(高/8)` 行）；
  `PortholeSpace.surfaceRenderTasks` 按窗持有在途任务，每帧推进「≤8 片或 ≤25 ms，至少 1 片」，
  完成的当场 `finish()`（地平线羽化必须等所有行齐了）→ 后台上传 → 摘除。
- **为什么改**：帧预算解决"一帧几扇"，解决不了"单扇 130–270 ms"。不切分的话
  单帧始终 ≥ 一扇，永远进不了 13.9 ms 量级。
- **代价（写清，避免下次当 bug 报）**：
  - 图变旧：8 片 = 8 帧（模拟器 ≈0.8 s，真机 1–2 帧）。T2 本来就是 200 ms 抽帧。
  - 冻结快照：任务一创建就固定 `eyeM / viewport / painter`，船快速掠过时地表会滞后。
  - 羽化被推迟到最后一片那一帧。
- **不变式**：`SliceJob.finish()` 只在 `isComplete` 后可用（否则抛 `IllegalArgumentException`），
  且分片结果与整幅 `render()` **逐像素一致**（单测锁）。
- **没覆盖的**：单体素级的"跨帧复用"仍然没做 —— 现在每片都从头算该行的纹素，
  只是把行分开；真正的复用需要保存每纹素的中间状态，成本远高于收益。
