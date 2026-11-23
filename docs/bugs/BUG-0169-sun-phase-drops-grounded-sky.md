# BUG-0169：改了 `sun phase` 之后，贴地覆盖会掉回「飞行姿态」几秒，逃逸圈跟着翻到飞行域

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-22 |
| 最后更新 | 2026-11-22 |
| 状态 | **已修复**（2026-11-22，方案 B 的落地形态：太阳走 uniform，不重建、不 reset） |
| 复现次数 | 1（2026-11-22 用户报告 + 模拟器复现） |
| 影响模块 | `tablet`（组合根 `sun phase` / T3 接管）· `surface/adapter`（`TerrainSurfaceRig` / `TerrainMeshPool`）· `universe`（`SkyRingAxis` 的回退分支） |
| 回归锁 | `SunDirectionChangeTest`（判据边界：同一方向必须判"没变"、改 1° 必须判"变了"）+ §6 的日志判据 |
| 相关文档 | [BUG-0145](BUG-0145-ring-axes-frame-mismatch.md)（圈轴）· [BUG-0150](BUG-0150-sun-phase-zenith-hardcoded.md)（`sun phase` 的天顶） |

## 1. 现象（关键词优先，写用户原话）

> **用户反馈**：「`sun phase` 改完，贴地覆盖退回飞行姿态了。」

| 关键词 | 说明 |
| --- | --- |
| `sun phase` / 太阳相位 / `landingSunPhaseDeg` | 触发指令 |
| `天球旋转=飞行姿态` / `贴地覆盖` | `ring status` 的第一列，直接反应 T3 是否接管 |
| `T3-GATE` / `在画=0` / `terrainTakeoverLatch` / `rig.attach` | 日志里的降级路径 |
| 逃逸圈翻走 / 轴 `(0,0,-1)` | 圈的轴在降级期间改用飞行域公式 |

**可观察的行为**：

- 在 T3（`landing start` 悬停 5 m、`天球旋转=贴地覆盖`）下执行 `sun phase 30`；
  约 **5 s 内** `ring status` 变成 `天球旋转=飞行姿态`，逃逸圈的轴从 `上Stage` 变成
  `(-0.000,0.000,-1.000)`（飞行域公式 `skyRotation·skyAxis`），地平线 / 穹顶也一起换基；
- 约 5 s 后自动恢复 `贴地覆盖`，轴回到 `上Stage`（本次实测 02:13:11 发送、02:13:16 恢复）。

**不成立的行为**：

- 不是"永久掉出去"：恢复后 `T3-DIAG`、`天球旋转=贴地覆盖` 都回来。
- 不是 `sun phase` 本身算错：`太阳·地法线` 从 −0.85 变成 `sin 30° = +0.50`，光照是对的。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`，debug 包 |
| 前置 | T3 已接管（`land 5 2 23 10` → `landing start`，悬停 5 m，`天球旋转=贴地覆盖`） |
| 步骤 | 1. `ring status`（记下 `上Stage`）；2. `sun phase 30`；3. 立刻 `ring status`；4. 等 6–10 s 再 `ring status` |
| 触发概率 | 必现（每次太阳方向变化都会重建一次块） |

## 3. 根因

**一句话**：`sun phase` 改了主星方向 → 每一块的着色器参数与顶点雾烘色都要按新太阳重算 →
`TerrainSurfaceRig.attach` 把 36 个槽位**全部重建** → 那一瞬间 `在画=0` →
`terrainTakeoverLatch.reset()` → T3 判据不过，退回 T2 / 飞行天空；等新块传完才重新接管。

- 根因 A（`tablet/PortholeEditorHost.kt:10568`）：`terrainSurfaceRigSunDirection != sunDirectionBody`
  就走整块 `rig.attach(...)`。这是**有意**的 —— 注释写明"不重建的话，已经上传的 24 块仍按旧太阳着色"。
- 根因 B（同文件 10581）：`terrainTakeoverLatch.reset()` 与重建绑在一起，所有权从"进"重新判。
- 根因 C（`universe/SkyRingAxis.kt`）：`groundSkyActive = false` 时圈**立刻**改用飞行域公式，
  没有"上一帧还在贴地域"的记忆，所以 `sun phase` 的那 5 s 里圈会翻到 `(0,0,-1)`。

**为什么以前没发现**：`sun phase` 是**取证指令**，只在调试时用；产品里太阳方向对同一颗天体恒定，
这条路径在正常游玩中根本不触发。用户本轮正好在 T3 里调相位，才第一次看见。

## 4. 修复

**选的是方案 B 的落地形态（2026-11-22，第一性原理裁定）**：太阳方向是**外部光照场**，
不是地形块的固有属性。几何（顶点位置 / 法线 / 反照率）属于天体自身，只有"这一帧谁在照它"
属于外部输入 ⇒ 改太阳只能改 uniform，不该重建 36 块，更不该丢掉贴地接管。

原方案 B 的代价（"动顶点色烘焙、要重新量上传成本"）在**片元路径已经不存在**：
`terrainChunk.glsl` 从 F1 起就不吃顶点光照（[`VertexColorRole.PURE_ALBEDO`](../../app/src/main/java/com/spacetraveler/surface/TerrainChunkMesh.kt)），
`sunDirectionBody` 本来就是一个端口，只是"只有上传时写一次"。所以最小、也最符合物理的修法是
**让这个端口可以就地重写**，而不是"先做 A 再等 B"。

| 改动 | 位置 | 做什么 |
| --- | --- | --- |
| 1 | `surface/adapter/TerrainMeshPool.setSunDirection` | 只把 `PARAMETER_SUN_DIR` 写到全部片元槽位（同 `setHorizonUv` 的"只写变的那几个量"先例） |
| 2 | `surface/adapter/TerrainSurfaceRig.applySunDirection` | 换太阳的**唯一入口**：按角度阈值去重后记下方向，片元路径就地重写 uniform；不碰 `body` / `field` / 渐进装配 / 槽位池 |
| 3 | `TerrainSurfaceRig.bakesLightIntoVertexColor` | 显式暴露"本路径把光照烘进顶点色"（= `UnlitMaterial` 降级路径），组合根据此决定要不要重烘 |
| 4 | `tablet/PortholeEditorHost.kt` 组合根 | 把"换天体"与"换太阳"拆成两个分支：换天体才 `attach` + `terrainTakeoverLatch.reset()`；只换太阳走 `applySunDirection`，**不 reset 所有权、不撤穹顶、不 hide 天空** |
| 5 | `surface/SunDirectionChange` | 把"方向变没变"抽成纯函数（点积阈值 `0.9999999` ≈ 0.026°），JVM 可测 |

**不变式**（现在成立，且是可断言的）：

> 片元路径下换太阳方向，`replaceWithMeshModel` 调用次数为 **0**，`在画` 不得为 0，
> `天球旋转` 必须**始终**是 `贴地覆盖`，逃逸圈的轴**始终**等于 `上Stage`。

**为什么不用方案 A**：A 只是把"整个窗换基"压成"少几块"，仍然是"重建即丢所有权"这条错误耦合的
补丁；而且它要求 `SkyRingAxis` 记住上一帧的贴地轴 —— 用状态掩盖时序错。B 把时序错从根上删掉，
后续自转 / 公转时间轴推进时也不用再付一次重建。

**降级路径怎么处理**：`UnlitMaterial` 路径（bundle 加载失败才走）确实把 `Lambert × 雾` 烘死进顶点色，
没有 uniform 可写 —— 那条路径仍然 `attach` 重烘（允许整层重建一次），但组合根只在
`bakesLightIntoVertexColor == true` 时才走它。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器（2026-11-22 修复前，T3 5 m） | 复现：`sun phase 30` 后 `天球旋转=飞行姿态`、圈轴 `(0,0,-1)`；5 s 后恢复 `贴地覆盖` | `模拟器已验证` |
| 模拟器（2026-11-22 02:33 修复后，撒哈拉 23°N 10°E，5 m） | `sun phase 30` 后 **5 次连续采样**（间隔 0.7 s）全部 `天球旋转=贴地覆盖`、`与上=+1.000`、`与地法线=+1.000`；`T3-DIAG` 的 `在画` 保持 31→36，无 `T3-GATE` 退档、无 `地形接管` 重入、`上传=46次` 在两次换相位之后**不增**（= 0 次 `replaceWithMeshModel`） | `模拟器已验证` |
| 同上，反方向 `sun phase -30` | `太阳·地法线` −0.85 → +0.50 → −0.50；`天空` 线性色 (0.140,0.160,0.200) ↔ (0.520,0.620,0.780) 跟随；圈轴仍 = `上Stage` | `模拟器已验证` |
| JVM `SunDirectionChangeTest` | 6 条全绿（同一方向 / 末位抖动 / 非单位长度判"没变"；1° / 反向 / 退化判"变了"） | JVM |
| 截图 | `.tmp-shots/p8-sun30-ground.png`（连拍 8 帧同值、均值 93.57、方差 52.57） | `模拟器已验证`（只证"画面还在"，不证观感） |

**未验证的部分**：真机未验证；地形**逐像素**是否真的按新太阳变亮未单独做 A/B
（`太阳·地法线` 与 `天空` 两项已证明方向值更新，端口与上传路径同一个）；
地平线自阴影图在换相位后会重烘一次（`T3-RIG: 地平线图已绑 … 取样基重写=36 槽`），
这次重烘期间画面未丢块，但**重烘耗时未量**。

## 6. 复测清单（每次编译后）

```powershell
.\tools\debug\send-command.ps1 "land 5 2 23 10"
.\tools\debug\send-command.ps1 "landing start"
# 等 T3 接管（日志出现 T3-DIAG、ring status 报 天球旋转=贴地覆盖）后：
$before = .\tools\debug\send-command.ps1 "ring status"
.\tools\debug\send-command.ps1 "sun phase 30"
.\tools\debug\send-command.ps1 "ring status"      # 判据：必须仍是 贴地覆盖、与地法线=+1.000
# 判据二（反证"没有重建"）：两次换相位前后 T3-DIAG 的「上传=」计数不得增加，且无 T3-GATE 行
.\tools\debug\send-command.ps1 "sun phase auto"
```

## 7. 踩坑教训

1. **"取证指令"也会暴露产品路径的耦合**：`sun phase` 只是改一个方向，却因为"太阳被烘进顶点色"
   触发了整块重建。凡是"改一个参数就重建全部资源"的地方，都要顺手问一句"接管状态会不会跟着丢"。
2. **`ring status` 只有 `飞行姿态 / 贴地覆盖` 两态，没有"正在重建"这一态** ——
   取证时容易把过渡态当成产品缺陷（或者反过来把真缺陷当成过渡态）。判据要带时间戳。
3. **判据要问"这是固有属性还是外部场"**：半径 / 高度场是块**自己的**，太阳是**照它的**。
   混在一起就会写出"换个光照方向 = 重建整片地形"这种代码，而代价（丢接管、翻圈、5 s 空窗）
   离改动点很远，很难在 review 时看出来。以后再遇到"改参数就重建全部资源"，先把参数按这条分类。

**如果只能留一句**：**把外部场（光、雾、时间）从固有属性里拆出来，改它就不该重建资源，
更不该丢接管状态。**

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-22 | 模拟器（T3 5 m，地球 23°N 10°E） | T3 里执行 `sun phase 30` | —（首次） | — |

## 9. 后续与边界

- **方案 A 不再需要**：所有权锁存只在"真的离开地表 / 真的一块都没有"时 reset；
  太阳变化不再与它耦合（见 §4 的 4 条改动）。
- **`SkyRingAxis` 的"上一帧贴地轴"回退仍未加**：现在它只会被"真的掉出 T3"触发（跃迁 / 换天体 /
  视距不够），那些场合本来就该立刻换基。若将来出现"块短暂不足但仍在贴地域"的新路径，再补。
- **顶点色降级路径仍会整层重建**：那条路径把光照烘进顶点色，改太阳必须重烘。
  它在产品里只在 bundle 加载失败时启用，所以接受"重建一次"；若要彻底消除，
  得让 `UnlitMaterial` 也能吃 uniform（平台不支持）或删掉这条降级路径。
- **自转 / 公转时间轴**：现在每帧调 `applySunDirection` 是零成本（方向没变返回 false），
  将来太阳持续转动时只会有"一帧 36 次 `setParameter` + 一次地平线重烘"，不再有重建。
  那时要单独量的是**地平线重烘的预算**（本记录 §5 已列为未量项）。
