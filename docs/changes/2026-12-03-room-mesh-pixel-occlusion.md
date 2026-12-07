# 修改报告：房间网格逐像素遮挡（局部遮挡）

- 日期：2026-12-03
- 触发：用户反馈（2026-12-03 图 2）"中央仪表台/3 维星图的桌子应该被房间场景 mesh 床遮挡一部分；局部遮挡问题，需要再次调研实现方案"
- 影响面：设计（房间遮挡的形态）· 代码（`room/adapter`、`room/occlusion`、`tablet/PortholeEditorHost`、`cockpit/adapter`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 房间只能**整件**挡（`CockpitOcclusionRig` 九采样点判可见性 → 整件隐藏） | 房间网格用"只写深度不写颜色"的材质重画 ⇒ **逐像素**挡 | 用户原话"局部遮挡"；整件二值判定表达不了"被床挡住下半个" |
| 2 | 设计 | 虚拟件永远画在 passthrough 之上（平台不把房间网格放进应用深度缓冲，KB C42） | 应用自己把房间网格挂进场景当遮挡体 | 同上：只有自己挂才进得了深度缓冲 |
| 3 | 代码 | 无该能力 | `RoomMeshOccluder`（每个网格锚点一个 `ModelEntity`，材质 `Occlusion Surface`）+ `RoomOccluderPolicy`（收哪些锚点） | 见 §2.1 |
| 4 | 代码 | 件级判定每帧生效 | 逐像素可用时**件级判定停用**，不可用时自动接管 | 两者同时生效会把"露出一半"变成"整件消失" |
| 5 | 代码 | 三件套按 `y = 0` 当地板 | 抬到扫描地板基准（`floorY`） | BUG-0253 §3.1：地板基准实测 `+0.39 m` |
| 6 | 调试 | 无遮挡开关 | `cockpit occluder <on\|off>` | 唯一能做 A/B 的入口 |

## 2. 展开

### 2.1 逐像素遮挡怎么做的

1. **材质**：Spatial Editor 的 **Occlusion Surface** 节点（MaterialX `ND__occlusion_surfaceshader`，
   无输入、只输出 surfaceshader）⇒ 不写颜色、不受光，只写深度。
   放在 `editor-asset/src/main/res3d/probe/Sources/Scenes/ProbeScene.usda` 的
   `ProbeScene/Root/OcclusionProbe/OcclusionPlane/OcclusionMaterial`。
2. **几何**：`MeshTrackingManager.loadAllAnchors()` 拿到的每个 `MeshAnchor`，用
   `MeshResource.loadFromMeshAnchor(anchorUUID)` 变成自有实体，变换取 `anchor.transform`
   （已是 Stage 系），挂到场景里。
3. **取舍**：默认只收**非承重面**（`RoomOccluderPolicy`）。墙面与舷窗窗面共面，
   墙面写进深度会让窗面出现斑块闪烁；家具（床/桌/柜/沙发/绿植）才是"挡住一半"的来源。
4. **降级**：资产包缺失 / 材质加载失败 / 没有锚点 ⇒ 返回 `null`，件级判定继续兜底，不崩。

### 2.2 为什么件级判定要让位

件级判定是二值的（整件隐藏）。逐像素接管后如果还跑件级判定，会出现"床能逐像素挡了，
但那件东西被人为整件藏了"。所以 `advanceCockpit` 里两选一，并打一行
`COCKPIT-OCC: 逐像素遮挡已接管，件级判定停止`。

### 2.3 摆位修正（BUG-0253）

`CockpitAssemblyRig.attach` 增加 `floorY` 参数；主程序用
`floorReferenceYOf(scan.horizontalSurfaces)` 传入。平台地板就是 `y = 0` 的设备上行为不变。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0253-*.md` | 新增：开遮挡后整块消失 = 摆位在床垫体积里 |
| `docs/bugs/README.md` | 症状表与索引表各加一行 |
| `docs/changes/README.md` | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（`RoomOccluderPolicyTest` / `DebugCommandParserTest`） | 通过 | 模拟器已验证（JVM） |
| 模拟器 `cockpit occluder on` | `深度遮挡=开 锚点=43（剔承重=5 建失败=0）` | 模拟器已验证 |
| A/B 求差（on vs off，同机位） | 16.9% 像素变化，分块占比 40%/42%/42%（不是整件二值隐藏） | 模拟器已验证 |
| 帧耗时 | 开 22.7 ms/帧，关 21.9 ms/帧（约 +0.8 ms，2.5%） | 模拟器已验证 |
| 真机 | 未测 | 未验证 |

## 5. 没覆盖的 / 未决

- **墙面与天花板的逐像素遮挡**：默认剔除（共面闪烁）。`includeStructural = true` 已实现但没有入口。
- **遮挡体是静止快照**：挂上去的那份不随后续扫描更新；房间换代时整批重建。
- **摆位取舍**：见 BUG-0253 §7（仪表台在床垫体积里，抬到床面还是换摆位，待用户定）。
- 件级判定与逐像素判定的阈值没有共用常量，属于两条独立实现（可接受的重复，但改口径时两处都要看）。
