# 飞船贴纸（模板笔刷素材）

给 Blender **模板笔刷（Stencil）** 用的透明贴纸。全部由
[`tools/tripo3d/make_stencil_decals.py`](../../../../tools/tripo3d/make_stencil_decals.py) 程序化生成，
不是外部素材，无第三方许可问题（字体另见 [`tools/tripo3d/fonts/SOURCE.md`](../../../../tools/tripo3d/fonts/SOURCE.md)）。

![预览](PREVIEW.png)

| 文件 | 尺寸 | 内容 |
| --- | --- | --- |
| `line-gold-fine.png` | 4096×60 | 香槟金细直线，线宽 10 px ≈ 船长的 1/410（12 m 船上约 3 cm） |
| `line-gold-bold.png` | 4096×156 | 同色粗线，26 px ≈ 船长的 1/158，画分区线 / 中轴用 |
| `line-silver-fine.png` | 4096×60 | 银灰细直线，与金线同规格 |
| `line-silver-bold.png` | 4096×156 | 银灰粗线 |
| `text-spacetraveler-cinzel.png` | 3945×354 | 船名，暗红字 + 银色金属描边 + 极细暗轮廓（Cinzel，奢华罗马体） |
| `text-spacetraveler-orbitron.png` | 3884×429 | 同款，科幻字（Orbitron） |

共同规格：RGBA、直通 alpha（透明区 alpha=0）、sRGB、两端 28 px alpha 渐隐。
线身的金属感来自横截面的多段渐变（上边缘 1 px 镜面高光 → 中层香槟金 → 下边缘自阴影），
不是平涂色，所以盖章后不会被看成「贴了一条黄色胶带」。

## 为什么不在 2D 软件里画（实测）

GLB 的贴图就是一张平面图，理论上 Krita / Paint.NET / Photoshop 都能改。
但这份模型的 UV 布局**不支持 2D 画**，实测（`tools/tripo3d/export_uv_layout.py`）：

| 指标 | 实测值 | 含义 |
| --- | --- | --- |
| UV 岛数 | **1342** | 整船被切成 1342 块互不相连的图块 |
| 覆盖率 | 64.5% | UV 占掉贴图面积，排得很紧，几乎没有空白可利用 |
| 重叠率 | 0.1% | 没有镜像/叠 UV，改一处不会误伤别处（这条是好消息） |

1342 块意味着**机身上一条连续的舷线在贴图上被切成几十段**，2D 里根本连不起来。
要看自己的 UV：`python tools/tripo3d/export_uv_layout.py <模型.glb> out.png`
（输出「压暗的底色 + 青色 UV 线框」叠加图，另有 `--no-albedo` 只画线框）。

所以能用的只有**在 3D 模型上直接盖章**的工具。

## 不想用 Blender 的话

| 工具 | 装什么 | 贴花能力 | 备注 |
| --- | --- | --- | --- |
| [SubCraft](https://github.com/Aalzard/subcraft) | 免安装便携（Windows x64 解压即用，Apache-2.0/MIT） | **Stencil**（隔着图片刷）+ 笔刷对称（红色镜像参考面）+ fill layer 的 UV/Tri-planar/**Planar** 投影 | **当前选定这条路**：原生支持 `.glb` 导入，逐步操作见 [`subcraft-workflow.md`](../subcraft-workflow.md) |
| [ArmorPaint](https://armorpaint.org/manual) | 免安装便携程序（<10 MB） | `Decal`(D) 工具，**所有笔触/贴花自带 Symmetry 沿 X/Y/Z 镜像** | **仅官方付费的 Haxe 版能导 GLB**；从源码自编译的 C 重写版只支持 `obj`/`blend`，见 [`armorpaint-workflow.md`](../armorpaint-workflow.md) |
| [Mixos Paint](https://www.mixos.io/paint) | 不用装（浏览器） | 贴纸/模板，在模型上带坐标轴摆位 | 绘制免费，**导出贴图要付费** |
| [3D AI Studio Texture Painter](https://www.3daistudio.com/TexturePainter) | 不用装（浏览器） | `Decal`(D)、图片笔刷、图层，导出 GLB | 免费起步；还能用提示词让 AI 先画一版 |
| Substance 3D Painter | 桌面程序（订阅） | 投影 / 模板贴花最强 | 学习曲线比 Blender 还陡，为这点需求不值得 |

**不管用哪个，导出后必须做这一步**：这些工具都会重新导出 GLB，顶点顺序 / 法线
可能被重排（我们在 Blender「完整导出」上栽过）。正确做法是**只取贴图**：

```powershell
# ① 从它导出的 GLB 里取出新的底色图
python tools/tripo3d/extract_texture.py <它导出的.glb> new_albedo.jpg
# ② 装回我们原始模型（逐 accessor 校验几何未变）
python tools/tripo3d/replace_texture.py app/src/main/assets/starship/hull_v1.glb `
  new_albedo.jpg tools/tripo3d/out/starship/hull/v16_painted.glb
```

这样几何永远是原封不动的那一份，只换图。

---

## 在 Blender 里怎么用（5.4 实测 / 官方手册口径）

### 1. 准备

1. 船体已导入、已有一个贴好图的材质（`hull_v1.glb` 自带）。
2. 选中船体 → 模式切到 **Texture Paint**。
3. 确认绘制目标是**底色贴图**：`Properties → Texture Slots` 里 `Base Color` 那张（不是 MR 图）。

#### 「Texture Paint 模式」到底在哪儿

三个入口任选一个（都实测过）：

| 入口 | 位置 | 备注 |
| --- | --- | --- |
| **工作区标签**（最省事） | 界面**第二行**的 `Layout` / `Modeling` / `Sculpting` / `UV Editing` / **`Texture Paint`** / `Shading` … 点 `Texture Paint` | Blender 自带这个工作区，会同时把视口切成绘制模式、下方摆好 Image Editor |
| 视口**模式下拉** | 视口**左上角**、当前写着 `Object Mode` 的那个下拉 → 选 `Texture Paint` | 必须**先选中船体**，否则该项是灰的 |
| 快捷键 | 视口里 `Ctrl + Tab` → 弹出模式饼图 → 选 `Texture Paint` | 最快，但容易按错成 Edit Mode |

![Texture Paint 模式的实际界面](../_ui_texture_paint.png)

**怎么确认已经进去了**：左上角下拉显示 `Texture Paint`；左侧工具栏变成画笔图标（Draw / Soften / Clone）；
视口 header 出现 `Texture Slot` 下拉。

> 用 `tools/blender-glb` 的窗口、或 `打开GLB并编辑.bat`、或
> `blender_paint_setup.py` 打开的，**本来就已经在这个模式里**，不需要再切 ——
> 脚本里做了 `bpy.ops.object.mode_set(mode="TEXTURE_PAINT")`，
> 并且已经把 `image_paint.canvas` 指向了内嵌贴图。

### 2. 把贴纸挂到笔刷上

| 步骤 | 位置 |
| --- | --- |
| ① | **Tool 面板**：右侧 Properties 编辑器最左边的竖排图标列里**第一个扳手图标**；或视口里按 `N` → `Tool` 标签（同一个面板，更近） |
| ② | 展开 **Texture** 子面板（与 `Color`、`Brush Settings`、`Stroke` 并列）→ 点 `New`（或选已有纹理） |
| ③ | 纹理类型设成 **Image**，点开小图 → `Open` → 选 `line-gold-fine.png` |
| ④ | 同一面板的 **Mapping** 改成 **Stencil** |

改完之后视口里会出现一张半透明的「卡片」，就是这张贴纸。

### 3. 摆放贴纸（官方手册的快捷键，注意与直觉不同）

| 操作 | 快捷键 |
| --- | --- |
| 移动 | **按住右键拖**（不是 Ctrl+右键） |
| 缩放 | **Shift + 右键拖**；拖的过程中按 `X` 或 `Y` 锁定单轴，再按一次恢复等比 |
| 旋转 | **Ctrl + 右键拖** |
| 变换「纹理蒙版」而不是纹理本身 | 上述操作时按住 `Alt` |
| 恢复原始宽高比（消除拉伸） | `Brush → Stencil → Fit Image Aspect`（`bpy.ops.brush.stencil_fit_image_aspect()`） |

> 线贴纸是 68:1 的极端长条，**缩放时务必保持等比**（不按 X/Y 就是等比）。
> 一旦拉伸，线宽就失真了 —— 线宽只能通过重新生成（`--line-width`）来改，不能靠缩放。

### 4. 让边缘锐利

| 设置 | 值 | 为什么 |
| --- | --- | --- |
| Brush → **Hardness** | **1.0** | 默认的圆形软衰减会把贴纸边缘刷模糊，金属线就成了「雾状条纹」 |
| Brush → **Spacing** | 10% | 间距太大会断成珠链 |
| Brush → **Color** | 纯白 `#FFFFFF` | 画笔颜色会和贴纸颜色**相乘**，用灰色会把金色压暗 |
| 纹理的 `use_alpha` | 保持开启（默认开） | 关掉的话透明区会被当成实色涂上去，贴纸变成一整块方块 |

### 5. 盖章

1. 视口切**正投影**（小键盘 `5`），从侧面（小键盘 `3`）看船体，让船长在视口里尽量铺满。
2. `Shift+右键` 把贴纸缩到与船体等长，右键拖到对准位置。
3. 用**中等半径**的笔刷沿贴纸长轴拖动一遍（不要点一下就走 —— Stencil 是按光标位置的屏幕空间采样）。

> ⚠️ **画面分辨率决定成品质感**：Stencil 是屏幕空间投影，贴纸画到贴图上的分辨率取决于
> 「视口里这块船体有多少像素」。船在视口里只占 200 px 宽时，一条细线只会得到 2–3 个贴图像素。
> **先把视口放大到船体铺满**，再动手。

### 6. 存回模型

画完**不要**用 `File → Export → glTF`（会重排顶点）。
用 `tools/blender-glb` 窗口里的「仅贴图（几何不动）」导出，或命令行：

```powershell
python tools/tripo3d/replace_texture.py <原模型.glb> <从 Blender 存出的 PNG> <输出.glb>
```

---

## 三个必须知道的限制

1. **左右对称要靠自己画两遍。** Stencil 是屏幕空间投影，不是模型空间镜像；
   Texture Paint 的 `Symmetry → X` 只镜像**笔刷位置**，对 Stencil 采样无效。
   想左右对称：从正上方（小键盘 `7`）看，让中线与视口竖直中线重合，贴着中线盖一次章，
   再用 `Shift+RMB` 镜像缩放（`X` 轴输入负值）盖第二次。
2. **UV 重叠会让一笔画到多个面**（官方手册明确列为限制）。
   Tripo 自动展的 UV 是否重叠没验证过 —— 如果一条线在船上莫名多出别的区域，先查 UV。
3. **贴纸不会跟着光照变。** 金属高光是烘在 albedo 里的，俯仰角大的面上会显得「画上去的」。
   要真正随光变化需要单独的金属度/粗糙度贴图，本项目暂不做（见技能路径 C0+ 的实测）。

---

## 重新生成 / 改规格

```powershell
# 全部重出（金/银各 2 种粗细 + 2 种字体的船名）
python tools/tripo3d/make_stencil_decals.py

# 更细的舷线（4 px ≈ 12 m 船上 1.2 cm）
python tools/tripo3d/make_stencil_decals.py --line-width 4

# 换船名 / 换字重
python tools/tripo3d/make_stencil_decals.py --text "Starfarer" --font-weight 900

# 换字体（任何 OFL 字体，记得同步 fonts/SOURCE.md）
python tools/tripo3d/make_stencil_decals.py --font tools/tripo3d/fonts/Cinzel.ttf
```

| 参数 | 作用 |
| --- | --- |
| `--line-width` | 细线宽（像素） |
| `--bold-width` | 粗线宽（像素） |
| `--text` / `--text-width` | 船名文字与输出宽度（默认 4096，画到贴图上仍有余量） |
| `--font` / `--font-weight` | 字体文件与可变字重（400–900） |
