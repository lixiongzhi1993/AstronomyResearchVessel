# 修改报告：矩形传送门门框改用 Tripo 生成（程序化版本作废）

- 日期：2026-11-29
- 触发：用户反馈（截图指出程序化版本侧面边框有缺陷）+ 用户明确要求改用 Tripo
- 影响面：资产 · 生成流程 · 文档（`docs/design/universe-visuals.md`），不改 Kotlin 代码

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产生成方式 | 程序化放样 `tools/asset/build_portal_frame.py`（316 面，零额度） | Tripo `text_to_model` 出形体 + `tools/tripo3d/align_portal.py` 本地归位（7,750 面，550 credits） | 用户 2026-11-29「依旧改为tripo生成，要求有科技感」 |
| 2 | 程序化产物 | `tools/asset/out/portal/portal_frame_v1.glb`（带材质）+ `_v1_plain.glb` | **作废**，只在 `tools/asset/out/portal/` 留一份**仅作对照**（`SOURCE.md` 已写明"已作废、不要接线"） | 用户截图「如图所示，侧面边框有缺陷」 |
| 3 | 交付尺寸 | 包络 1.400 × 2.140 × 0.249 m，开口 1.20 × 2.00 m | 包络 **1.700 × 2.200 × 0.550 m**（标准版）/ **1.700 × 2.200 × 0.300 m**（瘦身版） | Tripo 形体比例 + `--max-depth` 上限 |
| 4 | 材质 | 2 张 1024² PNG（底色 + 自发光，程序化绘制） | 1 张 1024² JPEG 底色 + 1 张 1024² 自发光（从底色抽紫像素） | 贴图预算 + 引擎里可见发光带 |
| 5 | 新增工具 | — | `tools/tripo3d/presets/portal.json`、`tools/tripo3d/align_portal.py` | 本轮实现 |
| 6 | 工程副本 | 无（程序化版本从未进 `assets/`） | `app/src/main/assets/portal/portal_frame_slim_v1.glb` + `SOURCE.md`（标准版不进 assets，只留源资产） | 与 `vehicle/` 同一套放置约定 |
| 7 | **新增瘦身版**（同日追加） | 标准版净开口只有 0.638 m 宽、侧梁 0.531 m，用户判「边框太厚了」 | `portal_frame_slim`：净开口 **1.190 × 1.911 m**、侧梁 **0.255 m**、厚度 0.55 → **0.30 m** | 用户 2026-11-29「当前保留的传送门模型边框太厚了」 |

## 2. 每条变更的展开

### 2.1 为什么推翻「先程序化，不行再 Tripo」

原结论写在 [`design/universe-visuals.md`](../../design/universe-visuals.md) §「资产来源」：
「舱内大件（操纵台、座椅、舱门框）先程序化（box/cylinder 组合），不行再 Tripo | Tripo 额度为 0」。

实际执行是：程序化版本先做出来了（沿 Z 放样 8 层剖面 + 角块 + 立柱竖筋 + 门槛，316 面），
尺寸、对称度、贴图预算全部达标，但用户在模型查看器里看到**侧面边框的接缝 / 台阶**并截图指出。
根因是"多层剖面放样 + 独立角块"这类**盒体叠放**在斜视角度下一定露出共享面（同一面被两个体共用，
法线与描边对不上），靠调参数消不干净 —— 它属于该做法的固有代价，不是参数写错。

用户随即给出新的口径：「依旧改为tripo生成，要求有科技感」。按
[`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc) 第四节，这属于**明确要求使用 Tripo**，
跳过第 0–2 档，但成本纪律仍生效（先 `--dry-run`，再单次试产，看预览过关才继续）。

### 2.2 Tripo 输出的三处「必须先修才能用」

实测 Tripo `portal/portal_frame/v1` 原样产物的三个问题：

| 问题 | 实测 | 修法 |
| --- | --- | --- |
| 不对称 | 顶点镜像最近邻：最大 **81.93 mm**、中位 **12.69 mm**、超 5 mm 的顶点 3,940/4,855 | 沿宽度轴切一半再镜像（`align_portal.py`，与 `symmetrize_mesh.py` 同一做法）⇒ 最大误差 **0.000 mm** |
| 朝向随机 | 宽度轴在 **Z**、厚度轴在 **X** | 偏航 **+90°** 让「宽度 → X、厚度 → Z、正面 → −Z」 |
| 贴图 2048² + 尺寸随意 | 2048² JPEG、`0.428 × 1.000 × 0.923 m` | 等比缩到高 2.20 m、宽度对齐 1.70 m、厚度夹 0.55 m；底色降采样 1024² JPEG(q88)，并从底色抽自发光 |

归位后：**7,750 面 / 1 材质 / 2×1024² / 830 KB**，
尺寸 **1.700 × 2.200 × 0.550 m**、底面 `y = 0`、X/Z 居中、门洞 **0.978 × 1.815 m**、
`validate --max-triangles 8000 --max-texture 1024` **PASS**。

### 2.3 颜色沿用现有传送门

不自立一套：白瓷 + 金色描边 + 紫色发光，与 `EgressPortalRig` 的
`BORDER_COLOR` / `GOLD_COLOR` / `DISC_COLOR` 同一族。Tripo 的底色本来就长成这三色，
所以没有再做调色，只把紫色抽成自发光。

### 2.4 瘦身版（同日追加）

标准版交付后用户指出「当前保留的传送门模型边框太厚了」。先把它量成数字，才发现**问题比截图更严重**：

| 量项（沿厚度轴打射线，视线 0 交点 = 能穿过去） | 标准版 | 瘦身版 |
| --- | --- | --- |
| 净开口（中高处，可通行） | **0.638 × 1.815 m** | **1.190 × 1.911 m** |
| 侧梁宽（每侧） | 0.531 m | **0.255 m**（−52%） |
| 上梁 / 下门槛 | 0.385 / 0.000 m | 0.165 / 0.124 m |
| 厚度（Z） | 0.550 m | **0.300 m** |
| 面数 | 7,750 | 7,968 |

关键点：标准版**正面看到的白梁只有 0.36 m，但内壁往里收**，真正能走过去的宽度不到 0.64 m ——
肉眼看"厚"和"穿不过去"是同一个原因。所以瘦身不能只缩外框，必须让生成体本身是**窄边框 + 浅框**
（提示词写成「only a slim narrow border made of four flat narrow rails、shallow like a picture frame
instead of a deep tunnel」，并把 `thick chunky border / deep tunnel frame / massive pylons` 写进负面词）。

预置新增条目 `portal_frame_slim`（与 `portal_frame` 并存，各自用同一条归位命令）：
`--max-depth 0.30`、`--width 1.70`、`--height 2.20`，归位后仍是 1 材质 / 2×1024² 贴图 / 镜像 0.000 mm / `validate` PASS。

### 2.5 最终交付件换成瘦身版

用户看过 A/B 对照后选定「就这个，替换交付」。因此：

- `assets/portal/` **只放瘦身版**（`portal_frame_slim_v1.glb`），标准版从交付目录移除
  （源文件仍在 `tools/tripo3d/out/portal/portal_frame/`，要看就按路径在模型查看器里打开）。
- 理由：两个候选同时躺在交付目录里，下一个接线的人无法判断该加载哪个；
  交付目录只放"被选中的那一个"是既有约定。
- 标准版从此定位为**备查候选**，不是待接线资产。

| 文档 | 改了什么 |
| --- | --- |
| [`design/universe-visuals.md`](../../design/universe-visuals.md) §「资产来源」 | 「舱门框先程序化，不行再 Tripo」→ 标注 2026-11-29 已被用户推翻，改走 Tripo + 本地归位 |
| [`app/src/main/assets/portal/SOURCE.md`](../../../app/src/main/assets/portal/SOURCE.md) | 新增：来源、许可、尺寸、坐标、贴图、已知限制、复现命令 |
| `tools/tripo3d/presets/portal.json` | 新增预置（2 条目：`portal_frame` / `portal_frame_slim`） |
| `tools/tripo3d/manifest.json` | 新增 `portal/portal_frame/v1_sym_fitted`、`portal/portal_frame_slim/v1_sym_fitted`（都是 `derived`，0 credits） |
| `app/src/main/assets/portal/` | 交付副本只留 `portal_frame_slim_v1.glb` + `SOURCE.md`（`portal_frame_v1.glb` 已移除） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `tripo.py validate --max-triangles 8000 --max-texture 1024` | 标准版 PASS（7,750 tris / 1.700×2.200×0.550 m）；瘦身版 PASS（7,968 tris / 1.700×2.200×0.300 m）；两者 mats=1 / tex 1024²×2 | 模拟器已验证（离线校验器） |
| 顶点镜像最近邻（`align_portal.py` 自检） | 两版都是最大 **0.000 mm**、超 1 mm 顶点 **0** | 模拟器已验证（离线校验器） |
| 门洞通透性（沿厚度轴 81×81 采样，数交点数） | 标准版中心连通通透区 **0.978 × 1.815 m**、占比 47.3%；瘦身版 **1.190 × 1.911 m**、占比 67.8% | 模拟器已验证（离线校验器） |
| 梁宽（中高处单射线扫描，`.tmp-portal` 内探针） | 侧梁 0.531 → **0.255 m**，净开口 0.638 → **1.190 m** | 模拟器已验证（离线校验器） |
| 模型查看器（127.0.0.1:8777，真 glTF 渲染） | 紫色发光带在暗背景下可见；切面 / 开口正常；瘦身版"边框占画面"明显下降 | 模拟器已验证（查看器） |
| 引擎内观感（Hawk / SpatialView） | 未接线，没有加载 | 未验证 |

## 5. 未决问题

0. **程序化版本留了一份作对照**：`tools/asset/out/portal/portal_frame_v1.glb`（316 面）在回归对照时被重新生成，
   `SOURCE.md` 已写明"已作废、不要接线"。四版并排图见
   `tools/tripo3d/out/portal/_compare/portal-candidates-2026-11-29.png`。要彻底清掉：
   `Remove-Item -Recurse -Force tools/asset/out/portal`。
1. **中缝贴图是镜像的**：正面留一条竖直对称缝（几何连续）。要消掉得重排 UV，本轮没做。
2. **厚度压扁 1.7×**：Tripo 原形体按高度放大后厚 0.943 m，压到 0.55 m。若嫌"不够厚实"，
   改 `--max-depth 0.75` 重跑归位即可（0 credits），但倒角会跟着变宽。
3. **是否需要发光更亮**：当前 `emissiveFactor = [1,1,1]`（glTF 上限）。要更亮得写
   `KHR_materials_emissive_strength`，本轮没写。
4. **剩余的 2 个候选**：`portal/portal_frame/v2`（7,562 面，厚 0.63 m）未被采用，留着备选；
   余额 285 credits 够再出 2 次，是否再试由用户决定。
5. **瘦身版的 0.124 m 门槛**：跨进去要抬脚。要压到 0.06 m 得改归位参数重跑（0 credits），本轮没做。
6. **标准版不再进交付目录**：净开口只 0.638 m，用户已选瘦身版；源文件留在 `tools/tripo3d/out/portal/portal_frame/` 备查。
7. **瘦身版边框是否还要更薄**：当前侧梁 0.255 m（占宽 15%），用户已确认接受。再薄就得再出一版 Tripo（110 credits），
   或对已有网格做"内壁外推"的非均匀变形（会拉伸 UV，未验证）。
