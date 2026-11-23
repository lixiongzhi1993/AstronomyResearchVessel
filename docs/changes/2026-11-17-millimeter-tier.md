# 修改报告：定义"毫米档"（30 m 半径 / 1 mm 契约）

- 日期：2026-11-17
- 触发：负责人要求「毫米档由你自定定义尺度（建议 30 m），然后编写完善的实施方案」
- 影响面：需求 · 设计（新增 `docs/design/millimeter-tier.md`）· 代码（`surface` 包，**本轮只定案与写方案，未改产品代码**）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补充 | 只有"毫米级"这个形容词（§6.4.2 一行），没有距离范围、没有判据 | **毫米档 = 眼距 0–30 m，契约 = 前后差 1 mm 靠深度分得开（实测余量 2×）** | 负责人拍板 + V3 实测（KB 06 §4.0.7） |
| 2 | 设计新增 | 薄壳让位没有统一算法，散落 `1 mm` / `2 mm` 常量 | 唯一入口 `MillimeterTier.requiredNormalOffsetM(d, cos)`；档内沿视线恒 1 mm，掠射按 `1/max(cos, 1/12)` 放大、上限 50 mm | 本文档 §2.1 / §2.2 |
| 3 | 设计新增 | "毫米级"被同时用来指"看得见毫米"与"不闪" | 拆成两条：**看得见** 1 mm 起伏只在 1–2 m 内（像素足迹）；**不闪** 到 30 m（深度量子） | 本文档 §2.1 |
| 4 | 设计新增 | 近带块的淘汰只有 LRU | 毫米档内块**常驻**（不许淘汰），槽位不足按距离降级并记账 | 本文档 §2.3 |
| 5 | 设计新增 | 无"哪个尺度还值得画"的判据 | `visibleFeatureM(d, 角宽) = d × 角宽`；毫米档**不新增**细节频带 | 本文档 §2.4 |
| 6 | 术语 | 词汇表无"毫米档 / 深度量子 / 薄壳让位" | 新增 §8.1（档位表）与三条词条 | `glossary.mdc` |
| 7 | 实现方案 | 无 | 五片 M0–M4，含接口签名、7 条不变式、成本表、5 条验收判据 | `docs/design/millimeter-tier.md` §4–§6 |
| 8 | 代码 | 无毫米档算术 | **M0 已落地**：`surface/MillimeterTier.kt`（阶梯 / 正算 / 反解 / 薄壳让位 / 可见性 / 读数）+ `MillimeterTierTest.kt` 18 例，全量单测通过 | 本文档 §2.1–§2.4 |
| 9 | 代码 | 无现场读数入口 | **M1 已落地**：`surface mm [distance <米>] [cos <余弦>] [angle <毫弧度>] [gap]`（`DebugCommand.ShowMillimeterTier` + 解析 + 执行端两段回执），4 例解析单测 | `docs/design/millimeter-tier.md` §4.2 |
| 10 | 代码 | 近带块只按 LRU 淘汰 | **M2 已落地**：`TerrainStreamRequest.pinnedChunks` + 淘汰跳过 + 生成/上传优先 + 超槽位记账（`pinnedChunkCount` / `droppedPinnedCount`）；`TerrainLodPolicy.millimeterPinnedChunks` 做几何连接 | `docs/design/millimeter-tier.md` §3.2 / §4.3 |
| 11 | 代码 | 薄壳让位只有"算"没有"验" | **M3 已落地**：`MillimeterTier.auditShell` + `ShellAudit`（合规 / 让位不足含差额 / 应拒绝）+ `surface mm used <毫米>`；三处 Room 装置间隙常量加"不是薄壳让位"的指向注释 | `docs/design/millimeter-tier.md` §4.4 |
| 12 | 澄清 | 文档暗示"要改各薄壳构造器" | 检索确认**当前没有任何贴地薄壳实现**，M3 无构造器可改；先把入口与审计做实，第一种薄壳出现时直接调用 | 代码检索（`surface` 包无贴地薄壳） |
| 13 | 代码 | 常驻/流送只有 JVM 证据，设备上打不出读数 | **补设备侧驱动链路**：`surface/adapter/TerrainMeshPool.kt`（9 个预建 625 顶点槽位，`replaceWithMeshModel`）+ `surface/probe/TerrainStreamProbe.kt`（合成位姿三段：9 m 悬停 / 305 m 巡航 / 离带）+ `surface pin` 调试指令 | `docs/design/millimeter-tier.md` §5.2；`docs/design/t3-terrain-implementation-plan.md` §5 |

## 2. 每条变更的展开

### 2.1 毫米档的尺度：为什么是 30 m

- **原来的设计**：`t3-terrain-implementation-plan.md` §6.4.2 只有一行"毫米级分辨 ≤ 30 m"，
  没说这个 30 m 从哪来、契约是什么、超了会怎样；§7 又把"毫米级振幅"与"厘米级特征"混在一张表里。
- **新的设计**：

  | 量 | 值 | 判据 |
  | --- | --- | --- |
  | 档半径 | 30 m | `2 × quantumM(30 m) = 1 mm ≤ 契约` |
  | 契约量子 | 1 mm | 负责人要求；实测 30 m 处量子 0.5 mm ⇒ 余量 2× |
  | 阶梯 | 10 / 30 / 50 / 100 m → 0.03 / 0.5 / 1.0 / 4.5 mm；1 km→1 m；4.65 km→25 m；10.7 km→150 m；40 km→2.5 km | KB 06 §4.0.7 / §4.0.6，每档取实测区间上界 |
  | 不设 10 m 档 | — | L19 块边长 19 m、顶点间距 0.8 m，10 m 内没有独立几何 |
  | 不取 50 m | — | 实测 1 mm 时蓝块只剩 4.3%，零余量 |

- **为什么改**：把"毫米级"从形容词变成可判定的契约，才能写进测试与验收；
  而且 30 m 与 ring0（19 m 块 3×3）同量级，不需要为它开新的几何层。
- **影响**：§6.4.2 那一行现在指向 `millimeter-tier.md`；§7 的"毫米级"拆成"看得见 / 不闪"两列。
- **没覆盖的**：真机量子（未测）；50 m 档不作为契约档，但仍保留在读数里（它是"卡边"的取证点）。

### 2.2 薄壳让位：唯一算法，且让位是"沿视线"的

- **原来的设计**：项目里散着 `StarMapConsoleMount` 的 1 mm、`PortholeVisual` 的 2 mm、
  `StarLayerLayout` 的"避免 z-fighting"注释 —— 三处各自拍了个数，没有公式。
- **新的设计**：

  ```
  深度让位  gapM          = max(1 mm, 2·q(d))
  法线让位  normalOffsetM = gapM / clamp(cos, 1/12, 1)   // 上限 50 mm
  允许画薄壳 d ≤ 1 km（超过时 placementFor 返回 null）
  ```

  算例（地球，眼高 9 m）：正下方 1 mm；前方 10 m（cos 0.67）1.5 mm；前方 30 m（cos 0.29）3.5 mm；
  眼高 1.6 m 看 30 m（cos→1/12）12 mm。12 mm 在 30 m = 0.4 px，**看不见** —— 这是"让位免费"的依据。
- **为什么改**：`LEQUAL` + 同深度后画者胜（KB 06 §4.0.6）⇒ 靠"后画"取胜换个视角就跳；
  必须让开一个量子，而"一个量子"随距离涨，不能是固定常数。
- **影响**：`surface` 包内**禁止**再出现裸的薄壳间隙常量；Room 容器的 1–2 mm 装置间隙**不迁移**
  （另一个容器、≤ 2.5 m 处量子 < 1 µm），只加注释说明两者不是同一件事。
- **没覆盖的**：目前项目里还没有"贴地薄壳"这一类实体（水膜 / 航线 / 足迹都随切片 D 出现），
  所以本轮只定接口，没有调用方要改。等第一批薄壳落地时才有真实回归。

### 2.3 近带常驻：解决"薄壳周期性闪"这类非深度问题

- **原来的设计**：`TerrainStreamer` 只有 LRU（`residentSinceFrame`）与槽位上限；
  块被淘汰后重建是正常行为。
- **新的设计**：`TerrainStreamRequest.pinnedChunks: Set<TerrainChunkKey>`；
  淘汰跳过、生成优先、槽位不足按距离解除并写进 `TerrainStreamTick` 的降级计数。
- **为什么改**：块重建会连带重建它上面的薄壳，肉眼看是"脚下标线周期性闪一下"——
  这与深度无关，靠调深度参数永远修不掉。
- **影响**：LRU 有效槽位从 27 降到约 18；若外环装不下，按 §3.2 降级，不改档半径。
- **没覆盖的**：常驻块数在本轮末尾已用设备回执量到 4–5 块（§5.2），但**真实相机驱动仍未验**：
  `TerrainStreamer.update()` 的产品调用方要等切片 D 的 `terrainRoot`（ENU→Stage），
  模拟器也没有着陆路径，所以本轮走"合成位姿探针"。探针里的槽位实体 `visible = false` ——
  **它证明调度与成本，不证明画面**。

### 2.5 常驻集的设备证据：为什么用合成位姿

- **原来的状态**：M2 只有 JVM 证据。想在模拟器上跑真实的 `TerrainStreamer`，前提是相机到得了
  天体表面 9 m；但调试指令只有 `arrival` / `star` / `tier` / `lever`，没有着陆或传送，
  切片 D 的 `terrainRoot` 也还没定型。
- **新的设计**：把"驱动"与"摆放"拆开。
  - `TerrainMeshPool` 负责**槽位生命周期**：预建 9 个 `MeshResource` + `ModelEntity`，
    只做 `replaceWithMeshModel`；实体默认 `visible = false`（没有 `terrainRoot` 时摆在哪都是错的）。
  - `TerrainStreamProbe` 负责**位姿与帧序**：三相位 × 90 帧，按 60 fps 节奏推进
    `TerrainStreamer.update()`，每相位末打一行 `T3-PIN:`。
  - 指令 `surface pin [run] [alt <m>] [cruise <m>] [frames <n>] [slots <n>]`，
    异步执行（HTTP 指令通道有超时，探针跑完约 4.5 s 以上）。
- **为什么这样做**：要拿回执的四个量（常驻是否生效、常驻是否被淘汰、槽位是否守恒、上传成本）
  全部只依赖"位姿 + 帧序 + 网格"，不依赖世界摆放。拆开之后，平台缺的那一环（ENU→Stage）
  不再阻塞验证。
- **影响**：新增 2 个文件、1 个调试指令；`chunkMeshModel(chunk)` 从探针抽到 `TerrainMeshPool.kt`
  （包内 internal），两处共用同一套顶点/法线/索引转换，避免探针与产品路径漂移。
- **没覆盖的**：`visible = false` 下的画面验收；真实相机进 T3 带的连续性；
  `terrainRoot` 接上后是否会改变常驻块数（不会，常驻只看中心距）。

### 2.4 可见性边界：毫米档不新增细节频带

- **原来的设计**：`NearSurfaceDetail` 已有带限（纹素地距 8 m 全幅、400 m 淡出），
  `PlanetSurfaceRecipe` 有 85 m 最细频带。
- **新的设计**：只加一个**纯函数判据** `visibleFeatureM(d, w) = d × w`，用来判断"这个尺度的图案
  在 d 处还有没有 1 px"；**不再加第二个闸门**，也不新增频率层。
- **为什么改**：两个闸门（纹素地距 + 毫米档）会互相覆盖，调其中一个另一个就变成无效代码，
  违反"扩展点唯一"。
- **影响**：无代码改动；§7 的"视觉细节 / 几何位移"两分保留，补上"可见距离 1–2 m"这一条。
- **没覆盖的**：`visibleFeatureM` 用哪个角宽（窗内 CPU 光栅逐窗不同 vs GPU 取窗心一次）待 M1 接线时定。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| **新增** `docs/design/millimeter-tier.md` | 定义、尺度推导、三条规则、接口（M0–M4）、切片与验收、成本、禁止项、未决项 |
| `docs/design/t3-terrain-implementation-plan.md` | §6.4.2 毫米级行改为指向新文档（并纠正"L23 块 1.2 m"这一处笔误）；§7 增"看得见 / 不闪 / 薄壳"三行；§8 加步 3′ / 3″（M0–M3）；§11 加关系；§5 的 `TerrainMeshPool.kt` 从"未写"改为已落地（2026-11-17，`surface pin` 回执） |
| `docs/glossary.md` | 新增 §8.1「深度分辨档（按距离）」+ 毫米档 / 深度量子 / 薄壳让位 三条词条 |
| `docs/changes/README.md` | 追加本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| V-1 `surface depth 30 sep 0.001 behind`（已有数据） | 蓝块 0 px ⇒ 30 m 处 1 mm 确实靠深度分得开 | `模拟器已验证` |
| V-2 `surface depth 30 sep 0.0006 behind`（已有数据） | 蓝块 333 px（0.3%）⇒ 余量下限落在 0.6 mm 附近，"2×"成立 | `模拟器已验证` |
| 阶梯反解（`distanceForDepthResolutionM(0.5 mm)`） | n=0.05 → 20.5 m；n=0.14 → 34.3 m，实测 30 m 落在中间 | `模拟器已验证`（算术）/ 公式本身 `未验证` |
| 单测：`MillimeterTierTest`（18 例） | 阶梯锚点、单调性、两端外推、反解互逆、档内恒 1 mm、掠射 12 倍、拒绝而非夹上限、非法输入、读数格式全部通过 | `模拟器已验证`（JVM） |
| `:app:testDebugUnitTest` 全量 | 通过（含 18 例算术 + 6 例 `surface mm` 解析 + 9 例常驻 + 4 例审计） | `模拟器已验证`（JVM） |
| 常驻集几何（9 m / 305 m / 90 m） | 5 块（`(0.2,0.3,0.9)` 方向）/ 0 块 / 0 块；面心 `(0,1,0)` 时 4 块（常驻数随格内位置变，不能当常数） | `模拟器已验证`（JVM） |
| 薄壳审计四态 | 合规 / 差 2.45 mm / 应拒绝 / 12 倍封顶 全部符合 | `模拟器已验证`（JVM） |
| `surface mm` 现场回执（含 `used`） | 2026-11-17 模拟器回执五条：默认读数 `半径=30.0m 契约=1.0mm 量子@30.0m=0.50mm 余量=2.0x 档内=是`；`cos 0.29 used 1` → 让位不足差 **2.45 mm**；`cos 0.29 used 3.45` → 合规；`gap` 只回让位；`distance 2000` → **应拒绝**（2 km 量子 4.27 m）。**注意进 Stage 必须带 `--ez com.spacetraveler.extra.OPEN_STAGE true`**，否则停在 2D 脚手架首页、8766 连不上 | `模拟器已验证` |
| 常驻集在设备上生效 | `surface pin` 2026-11-17 模拟器回执：`常驻生效=是（悬停 4 块 / 巡航 0 块） 常驻被淘汰=0 槽位守恒=是 上传失败=0 离带清空=是 综合=是`；9 槽建件 9/9，`replaceWithMeshModel`（625 顶点）18 次 均 5.55 ms / 最坏 10.05 ms | `模拟器已验证`（合成位姿，§5.2） |
| 常驻集由真实相机触发 | `TerrainStreamer.update()` 的产品调用方仍缺（要切片 D 的 `terrainRoot`）；模拟器无着陆路径；探针槽位 `visible = false` | `未验证` |
| 薄壳 A/B、真机常驻数 | M4 取证项；**当前没有贴地薄壳实现**，A/B 无从做 | `未验证` |
| 真机 | 未测 | `未验证` |

## 5. 未决问题

1. **真机量子**：若真机为 reversed-Z，阶梯表可整体右移，但 1 mm 契约与接口不变。
2. **常驻块数**：设备回执已给出 4 块（面心）/ 5 块（`(0.2,0.3,0.9)`），理论天花板 9；
   真实相机接上后按实际眼高复核（高度变 → 中心距变），不改判据。
3. **薄壳清单**：水膜 / 航线 / 足迹 / 标线 / 接触阴影 / 草地贴片 —— 第一版包含哪几种由切片 D 决定。
4. **`visibleFeatureM` 的角宽来源**：统一用"当前最大的那扇窗"（与 `largestWindowViewport()` 同源），
   M1 接线时确认。
5. ~~**M0 是否本轮落地**~~ **已落地（2026-11-17）**：`MillimeterTier` + 18 例单测；
   索引已重生成（`files.md` 两条探针 + `symbols.json`），`--check` 通过。
   下一步是 M1（`surface mm` 调试读数），它只差一个 `DebugCommand` 分支与组合根接线。
