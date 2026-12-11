# 修改报告：舷窗挖孔重算离开主线程 + 加锚点预筛

- 日期：2026-12-10
- 触发：自查发现（模拟器首次跃迁 2316.7 ms 长帧，`room carve` A/B 复现 1983 ms）
- 影响面：实现 `room/adapter/RoomMeshOccluder`、`room/occlusion/PortholeAperture`；设计口径 `docs/design/porthole-editor.md` §6.4（只补成本口径，不改规则）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 实现（线程） | 挖孔扫描 + `createWithMeshModel` 全在 `Dispatchers.Main.immediate` | 扫描在 `Dispatchers.IO`；主线程只 `createWithMeshModel` + `mesh` 赋值 | 设计 §6.4 原文已要求，实现偏离（[BUG-0356](../bugs/BUG-0356-room-carve-blocks-main-thread.md)） |
| 2 | 实现（预筛） | 每次重算对 48 个锚点全量扫三角形 | 用锚点内容空间 AABB + `PortholeAperture.mayTouchBox` 先排除 | `carveRadiusM` 注释早已声明"只用于快速排除"，但从未被调用 |
| 3 | 设计（成本口径） | 「重建锚点网格是**几十毫秒级**的操作」 | 补一句"按锚点数线性增长，48 锚点全量重算实测 1.9–2.2 s；必须预筛 + 扫 IO" | 模拟器实测（本轮） |
| 4 | 探针 | 只有 `耗时=`（只包 `createWithMeshModel`） | `扫描=` / `建网格=` / `预筛跳过=` / `总耗时=` | 定位需要分清白扫与建网格 |

## 2. 每条变更的展开

### 2.1 挖孔扫描离开主线程

- **原来的设计**：`docs/design/porthole-editor.md` §6.4「线程（2026-12-05 起，ANR 后补）」——
  「建遮挡体 / 挖孔 / 恢复这三条路径里的**平台调用**……一律在 `Dispatchers.IO` 上跑；
  主线程只做 ECS 实体装配与 `mesh` 赋值」。
- **原来的实现**：`PortholeEditorHost` 用 `Dispatchers.Main.immediate` 启动 `carvePortholes`；
  函数内只有 `restoreCarvedNodes`（恢复）与 `attach`（建立）用了 `withContext(IO)`，
  **扫描与建网格都在主线程**。⇒ 设计已覆盖、实现偏离（判定 A），因此按设计修实现，不改设计语义。
- **新的实现**：拆成两段 —— `planCarve`（顶点变换 + 逐三角形判定 + `MeshModel` 数据，纯 Kotlin）
  跑在 `Dispatchers.IO`；`applyCarve`（`createWithMeshModel` + `mesh` 赋值）回到主线程。
- **为什么改**：`res status` / `FRAME` 实测一次重算 1.9–2.2 s 全在主线程，帧间隔 2316.7 ms。

### 2.2 锚点预筛

- **原来的设计**：`PortholeAperture.carveRadiusM` 的注释写着「只用于"一眼就知道够不着"的快速排除」，
  但全仓库没有任何调用点做这个排除。
- **新的实现**：建遮挡体时把每个锚点的**内容空间 AABB**（带缩放）算一次并缓存；
  每次重算先用 `mayTouchBox`（球形外包，半径 = `carveRadiusM + halfThicknessM`）排除。
- **为什么这样是对的**：柱体内任意一点到窗心的距离 ≤ 该球半径，所以"包围盒到窗心最近距离 > 半径"
  就是**确定不碰**；被排除的锚点与原实现里 `carved == 0` 的结论完全一致 ⇒ **挖孔结果不变**
  （实测修复前后都是 `重建锚点=9 挖掉三角形=3758`）。
- **没覆盖的**：预筛仍放行 27/48（床、灯、植物、窗帘等都在窗附近），换成更紧的"柱体外接盒"
  或按窗口分组只扫同墙锚点可以再降，本轮不做。

### 2.3 设计口径补一句

- 原文「重建锚点网格是**几十毫秒级**的操作」是 1–3 扇窗时代的值。现在 48 个锚点、
  3 扇窗，一次全量重算实测 **1.9–2.2 s**（扫描为主、建网格约 200 ms）。
  在设计 §6.4 补上这个数量级与"必须预筛"的要求，避免下一次又按"几十毫秒"来排预算。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/porthole-editor.md` §6.4 | 补"成本随锚点数线性增长（48 锚点 1.9–2.2 s）"与"必须先预筛、扫描在 IO" |
| `docs/bugs/BUG-0356-room-carve-blocks-main-thread.md` | 新建缺陷记录（现象 / 复现 / 三段根因 / 修复 / A/B 数据 / 教训） |
| `docs/bugs/README.md` | 索引表追加 BUG-0356 一行 |
| `docs/changes/README.md` | 索引追加本报告 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PortholeApertureTest` | 新增预筛用例通过 | `模拟器已验证`（JVM 纯函数） |
| 模拟器 `room carve off→on` | 1983.3 → 233.3 ms | `模拟器已验证` |
| 模拟器首次跃迁 | 2316.7 → 250.0 ms | `模拟器已验证` |
| 语义一致性 | 修复前后 `重建锚点=9 挖掉三角形=3758` | `模拟器已验证` |
| 真机绝对耗时 | — | `未验证` |

## 5. 未决问题

- 主线程残余约 200 ms（9 次 `createWithMeshModel`）：要不要走 `replaceWithMeshModel` 复用槽位
  （KB §7.4 实测快约 180 倍）—— 未拍板。
- 旧的 carved 网格没有 `close()`（修复前后一致），内存口径未测。
