# 修改报告：飞船涂装配色规范（灰白磨砂底 + 金 + 暗红/银）

- 日期：2026-11-06
- 触发：用户连续三轮反馈涂装不对（①白色太白像塑料 ②v9 底色是米黄不是白 ③改为「磨砂灰白底、金色次之、暗红或银点缀，不要其它颜色」）
- 影响面：需求 · 设计 · 代码（`tools/tripo3d/`）；资产（`tools/tripo3d/out/starship/hull/v11…v15`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 涂装只有「白底 + 金纹 + 亮」这类形容词 | 落成**可验收的色板**：磨砂灰白底（主）· 香槟金（次）· 暗红或银（点缀）· 禁止其它色相 | 用户 2026-11-06 三次反馈 |
| 2 | 需求新增 | 未约束底色亮度 | 底色明度锁在 **0.62–0.90**；纯白（≈0.95）判为不合格（「像塑料」的直接来源） | 用户「白色太白了，看起来像塑料」 |
| 3 | 需求新增 | 未约束色相偏移 | 底色必须 **R=G=B 中性**，偏米黄、偏蓝都判不合格 | 用户「底色看起来是米黄色」 |
| 4 | 设计新增 | 只用 Tripo 提示词控制配色 | 「生成」与「定色」拆两步：Tripo 负责纹样构图，`regrade_albedo.py` 负责把颜色锁进色板 | 见 §2.2 实测 |
| 5 | 代码新增 | 无「只重画贴图」的命令 | 新增 `tripo.py retexture`（上传本地 GLB → `models/texture` → 落盘，几何不重建）与 `regrade_albedo.py`（色板锁定） | 见 §2.3 |
| 6 | 素材新增 | 金纹只能手绘或用 Tripo 生成（糊、不对称） | 程序化生成透明 PNG + Blender 模板笔刷盖章：金/银直线各 2 种粗细、银边暗红船名 2 种字体 | 见 §2.4 |

## 2. 每条变更的展开

### 2.1 配色规范（可验收）

| 层 | 目标 | 量化判据 |
| --- | --- | --- |
| 底 | 磨砂灰白 | sRGB 三通道相等（±2）；明度 0.62–0.90；有细颗粒噪点（磨砂感） |
| 次 | 香槟金 | 色相 0.06–0.19，饱和 ≥0.22；面积约 5–15% |
| 点 | 酒红 / 银 | 酒红 `#7A2228` 系；银为中性高亮。面积各 ≤5% |
| 禁 | 其它色相 | 蓝、青、绿、紫、粉、橙、棕一律不合格 |

「磨砂」不是 albedo 能表达的东西 —— 它属于 roughness。当前 Tripo 产物固定
`metallicFactor=0 / roughnessFactor=0.9`，本来就偏哑光；**看起来像塑料的真实原因是
底色太白 + 表面无颗粒**，所以这两条落在 albedo 上处理：压明度 + 加细颗粒。

### 2.2 为什么把「生成」和「定色」拆开

2026-11-06 连续 5 次 `models/texture`（v11–v15）实测：**同一套配色要求，只改提示词
无法稳定得到目标色相。**

| 版本 | 提示词里的配色说法 | 实际底色 | 实际金占比 |
| --- | --- | --- | --- |
| v9 | pearl-white + champagne-gold，负面词写 `no yellow tint` | 米黄 `#F4DE99` 一统 | 金色吃满 |
| v11 | `matte grey-white with a faintest cool stone undertone` | 冷蓝灰 `#B3C0D2` | 6.7% |
| v12 | `neutral grey-white, R G B perfectly balanced` + 大面积留白 | 近白 `#EAEEF1`（0.93） | 0.03%（金丢了） |
| v13 | 显式写覆盖比例 88% / 7% / 3% | 强蓝 `#B8C7DA`，红 9.9% | 0.03% |
| v14 | 全用正向色词、不提任何「不要某色」 | 近白偏蓝 `#E3E9F2` | 0.03% |

三条可复用的结论：

1. **不要用「no 某色」的负面说法**：把 `no yellow tint` 写进正向提示词，产出反而更黄；
   写 `no blue cast` 产出反而更蓝。负面词只对「脏 / 糊 / 文字」这类内容有效，对色相无效。
2. **写面积比例会压掉装饰**：一旦说「88% 是纯灰白」，金纹直接消失。描述装饰要用
   「清晰可读（clearly readable at a glance）」这种可见性语言，不要给百分比。
3. **底色亮度与色相都不可控**：Tripo 的贴图模型按提示词自由发挥，没有色板参数。

所以长期做法是：**Tripo 出构图，本地锁色**。已固化成 `regrade_albedo.py`。

### 2.3 新增工具

| 命令 | 作用 |
| --- | --- |
| `python tools/tripo3d/tripo.py retexture --glb <模型> --prompt <涂装提示词> --variant N` | 给**已有** GLB 重新贴图（上传 → `models/texture` → 落盘），几何不重建；写完会打印三角面与包围盒对照 |
| `python tools/tripo3d/regrade_albedo.py <原图> <输出.jpg> [--gold-min-sat X]` | 把 albedo 的色相锁进色板：中性化底色 + 重映射金/酒红 + 加磨砂颗粒 |
| ⤷ 写回模型 | `glb_texture.patch_textures(src, out, {slot: bytes})` —— 逐 accessor 校验几何未变 |

`retexture` 与 `reconstruct` 的分工：后者**重建几何**（会抹平凹槽，见 BUG-0044，
已被否决），前者只换涂装，产出的几何与 v1 完全一致（实测 7775 tris、包围盒逐位相同）。

### 2.4 贴纸素材（模板笔刷用）

金纹 / 船名这类**精确细线**手绘做不到：笔刷是圆形软衰减，线必然一头粗一头细，
4096 贴图上偏 1 px 就是 1 cm。改为**程序化生成透明 PNG + Blender 模板笔刷（Stencil）盖章**。

新增 `tools/tripo3d/make_stencil_decals.py`，产物在
[`docs/resources/starship/decals/`](../../resources/starship/decals/README.md)：

| 素材 | 规格 | 说明 |
| --- | --- | --- |
| 金色 / 银色细直线 | 4096×60（线宽 10 px） | 线宽 = 船长 1/410，12 m 船上约 3 cm |
| 金色 / 银色粗线 | 4096×156（线宽 26 px） | 分区线 / 中轴 |
| 船名（暗红字 + 银边） | 3965×346 / 3884×421 | Cinzel（奢华罗马体）与 Orbitron（科幻）各一 |

约束与依据：

- 线长 = 贴图长边，线宽**只能靠重新生成**改变（Stencil 缩放会等比失真）
- 金属感来自横截面多段渐变（上缘 1 px 镜面高光 → 香槟金 → 下缘自阴影），不是平涂
- 字体只取 OFL 1.1 白名单（Cinzel / Orbitron），许可与来源见
  [`tools/tripo3d/fonts/SOURCE.md`](../../../tools/tripo3d/fonts/SOURCE.md)；
  `.ttf` 不随包分发，只有渲染出的位图进贴图
- **Stencil 是屏幕空间投影，不是模型空间镜像**，所以左右对称要靠"从正上方贴中线盖两次章"，
  不能指望 Texture Paint 的 `Symmetry → X`
- **实测 UV 布局 1342 个岛、覆盖率 64.5%、重叠率 0.1%**（`tools/tripo3d/export_uv_layout.py`）：
  没有镜像 UV 是好事，但 1342 块意味着舱线上贴图被切碎，**2D 软件改图这条路上不通**
- 用户不想用 Blender，先选定 **ArmorPaint**（免安装、笔触自带 Symmetry 镜像）；
  **2026-11-06 当日二次变更：改选 SubCraft**（见下方 §2.5）
- 其中第一个坑是**ArmorPaint 不继承 GLB 内嵌贴图**，必须先把原 albedo 做成 Fill Layer 铺底，
  否则导出会丢掉整套涂装

### 2.5 工具路线二次变更：ArmorPaint → SubCraft

- **原来的设计**：装官方付费 ArmorPaint 二进制（Haxe 版），把 `.glb` 拖进去画，只导出 base color，
  再用 `replace_texture.py` 贴回原 GLB。
- **中间发生了什么**：用户要求「从源码构建 ArmorPaint」，实测发现
  `armory3d/armorpaint` `main` 分支（C 重写版）的网格导入只有 `obj` / `blend`
  （`base/sources/iron_path.c` 的 `path_mesh_formats()`、`paint/sources/io/import_mesh.c`），
  glTF 只移植了解析库 `cgltf.c`、**没接导入器** —— 自编译产物**打不开 `hull_v1.glb`**。
- **新的设计**：改用 **SubCraft v0.2.1**（Apache-2.0 / MIT 双许可，Windows x64 免安装便携版）：
  原生导入 OBJ / glTF / GLB / FBX / USD / PLY / STL；笔刷带对称镜像；
  `Stencil` 隔着图片刷；fill layer 支持 UV / Tri-planar / **Planar（带 Axis）** 投影。
- **为什么改**：① 能直接吃 GLB，不用先转 OBJ（转格式会引入一层与几何无关的风险）；
  ② 免安装、零编译、零费用，不像 ArmorPaint 官方二进制要付费；
  ③ Stencil **只按「亮度 × 透明度」当遮罩、不带颜色**（`crates/paint/src/stencil.rs` `value_at`），
  彩色贴纸必须走 fill layer + Planar —— 这条限制写进操作文档，避免下次又拿单色模板去刷彩色字。
- **影响**：`docs/resources/starship/subcraft-workflow.md`（新增）、
  `armorpaint-workflow.md`（降级为「仅 Haxe 版可用 + 自编译记录」）、
  `decals/README.md` 的工具表；另记 [BUG-0048](../bugs/BUG-0048-subcraft-glb-import-loses-texture.md)
  （SubCraft 导入器丢弃 `images`，导入后是白模，必须先抽 `*_albedo.jpg` 建填充层）。
- **没覆盖的**：SubCraft 的完整绘制 → 导出 → 贴回流程**尚未实跑通**（只验证了程序能启动、
  能加载示例工程）；`hull_v1.glb` 在 New Project 里的 UV 警告级别也未实测。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `tools/tripo3d/README.md` | 新增 `retexture` / `regrade_albedo` 用法与「提示词控制不了色相」的实测结论 |
| `.cursor/skills/model-generation/SKILL.md` | 路径 C0 增加「重画涂装」的正式入口与配色验收标准 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `retexture` 5 次（v11–v15） | 上传→贴图→落盘全通；每次 20 credits（extreme 档 30） | `真机已验证`（本机 Windows + 国际站） |
| 几何不变 | `tripo.py retexture` 后三角面 7775→7775、包围盒 1.000×0.347×0.813 m 逐位相同；`glb_texture.patch_textures` 4 个 accessor 逐字节一致 | `真机已验证` |
| 色板锁定 `regrade_albedo.py` | v15 → 金 20.0%、酒红 0.01%、中性 80.0%；底色 R=G=B 中性、明度落进 0.62–0.90 | `真机已验证` |
| 贴纸 PNG 载入 Blender 5.4 | 6 张全部 4 通道、alpha 0–1 正常；无边缘截断（最外一圈 alpha=0） | `真机已验证`（Blender 5.4 + PIL 13） |
| 贴纸在 Blender 里实际盖章 | 本轮只验证了素材与快捷键口径（官方手册），**未做一次真实绘制** | `未验证` |
| SubCraft v0.2.1 安装与启动 | `SubCraft.exe` 双击启动、加载自带示例工程、窗口响应正常（`SubCraft — SampleCrate (unsaved)`，814 MB 常驻）；zip 的 SHA-256 与 release 的 `SHA256SUMS.txt` 逐位相同 | `真机已验证` |
| SubCraft 导入 `hull_v1.glb` → 绘制 → 导出 → 贴回 | 本轮未跑 | `未验证` |
| 左右对称（正面 / 背面渲染左右镜像相关系数） | v15r 0.943 / 0.943（原版 v1 0.933 / 0.885） | `真机已验证` |
| 亮度不再「死黑暗部」 | v15r 各视角 `p05V` 0.23–0.40（v1 为 0.09–0.16） | `真机已验证` |
| PICO 模拟器 / 真机加载 | 本轮未做 | `未验证` |

## 5. 没覆盖的 / 未决问题

1. **酒红几乎没出现**（0.01%）：5 次提示词都没让 Tripo 画出红纹。要么继续换说法，
   要么在 Blender 里手绘几道红纹（走「仅贴图」导出，几何零风险）。**需要用户选。**
2. **金色面积偏大**（实测 13–19%）：按规范「金为次」，理想是 5–10%。压金色需要按
   空间分布挑而不是按阈值压（阈值法从 0.22 提到 0.34 只从 20.0% 降到 19.4%）。
3. **磨砂质感只在 albedo 上模拟**（颗粒噪点）；真正的 roughness 贴图仍未做
   （见 SKILL 路径 C0+ 的实测：金纹太细，MR 图收益很小）。
4. **4096 贴图超预算**：项目预算是 2048，当前产物 4096（`validate` 报 WARN）。
   要进 assets 必须决定是接受还是 `convert --texture-size 1024`（另扣额度）。
5. 未落地到 `app/src/main/assets/`：等用户选定版本再复制 + 写 `SOURCE.md`。
