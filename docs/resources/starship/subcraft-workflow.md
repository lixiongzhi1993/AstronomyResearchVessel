# 用 SubCraft 给飞船画涂装（当前选定路线）

适用：不想学 Blender、要「在 GLB 上贴金色/银色细线 + 船名」，且**要求能直接导入 `.glb`**。

> 为什么不用 ArmorPaint：官方仓库 `main` 分支（C 重写版）的网格导入只有 `obj` / `blend`
> （`base/sources/iron_path.c` 的 `path_mesh_formats()`，`paint/sources/io/import_mesh.c`
> 也只有这两条分支），glTF 只移植了解析库、没接导入器。老版 Haxe 0.9 有 `import_gltf` 插件，
> 详见 [`armorpaint-workflow.md`](armorpaint-workflow.md)。

> 依据：SubCraft v0.2.1 自带 `README.md`、官方 `docs/getting-started.md`，以及仓库源码
> `crates/ui/src/panels/brush.rs`、`crates/ui/src/panels/properties.rs`、`crates/paint/src/stencil.rs`。
> 按钮名与提示语均为原文。**标注「未实测」的步骤只做过源码/文档核对，没在这台机器上跑完整流程。**

> **2026-11-06 实测状态**：§1 导入、§2 铺底图、§5.1 整模导出**已在本机跑通并逐项校验**；
> §3 画线、§4 字标仍是文档/源码核对，没有完整走一遍。
> 走这条路线前先读 [`BUG-0048`](../../bugs/BUG-0048-subcraft-glb-import-loses-texture.md)：
> 导入后是白模是**设计缺陷**，不是操作错误。

---

## 0. 装在哪、是什么

| 项 | 值 |
| --- | --- |
| 位置 | `E:\SubCraft\SubCraft.exe`（免安装便携版，解压即用） |
| 版本 | v0.2.1（2026-11-04 发布） |
| 来源 | <https://github.com/Aalzard/subcraft/releases/tag/v0.2.1> 的 `SubCraft-0.2.1-windows-x64.zip` |
| 校验 | SHA-256 `7083c5df…a90eee1c`，与 release 的 `SHA256SUMS.txt` **逐位相同**（已核对） |
| 许可 | Apache-2.0 / MIT 双许可（可商用，需保留许可文本，两份已在目录里） |
| 运行要求 | Windows 10/11 x64 + 支持 DirectX 12 的 GPU（也可 `set WGPU_BACKEND=vulkan` 走 Vulkan） |
| 工程文件 | `.subcraft`；库目录 `Documents\SubCraft\Library` |

升级方式：下新的 `-windows-x64.zip` 覆盖 `E:\SubCraft`（除 `SubCraft.exe` 外目录里只有两份许可和 README）。

---

## 1. 导入 GLB

1. 启动后（或菜单）选 **`New project from a model…`**（欢迎页也有同一入口）
2. 选 `app/src/main/assets/starship/hull_v1.glb`
   （`.gltf` 需要旁边的 `.bin` 一起；`.glb` 是自带的，单文件即可）
3. 弹出的 **New Project** 窗口先别急着点 Create，逐项确认：

| 字段 | 这里选什么 | 为什么 |
| --- | --- | --- |
| Model 摘要 | 看 triangles / materials / objects / UV range / 警告 | 本模型 1 个材质；警告里若出现**无 UV / UV 重叠**要先停下来处理 |
| Template | `PBR`（本项目只要 base color，不用 ORM / UDIM） | 模板决定存在哪些通道，选了 Unreal ORM 会多出用不上的图 |
| Resolution | **2048** | 本项目贴图预算 |
| Texture sets | **一个 set**（单材质，不需要按物体拆） | |
| Normal maps | `OpenGL (Y+)` 或 `DirectX (Y-)` | 只影响导出法线的绿色通道；本项目暂不导法线，保持默认即可 |
| High-poly model | 留空 | 没有高低模烘焙需求 |

4. `Create project`（或回车）

> **创建完看到纯白模型是正常的**（SubCraft 不导入 GLB 内嵌贴图，见 §2 与
> [BUG-0048](../../bugs/BUG-0048-subcraft-glb-import-loses-texture.md)）。下一步立刻铺底图。

> **未实测**：本模型带 1,342 块 UV 岛，New Project 的 UV 警告可能报"overlapping UVs"。
> 若只是重叠而非缺失，可以继续（画的时候靠 3D 视图定位，不靠 UV 图）。

相机：`Alt + 左键` 或右键拖动旋转、`中键` 平移、滚轮缩放、`Home` 复位。

---

## 2. 先把原涂装铺成底图（关键，别跳过）

SubCraft 导入时**只拿几何 + UV，不会把 GLB 内嵌的 albedo 变成图层** ——
源码 `crates/mesh/src/import.rs` 的 `load_gltf` 里写的是
`let (doc, buffers, _images) = gltf::import(path)`，`_images` 带下划线 = 图像被丢弃。
所以导入后是**纯白模型、Layers 面板空**，这是预期行为（见
[BUG-0048](../../bugs/BUG-0048-subcraft-glb-import-loses-texture.md)）。

### 2.1 先抽出内嵌贴图（已经抽好的直接用）

```powershell
# 现成的两张（都已核对过尺寸；hull_v1 那张与内嵌字节 SHA-256 完全相同）
docs/resources/starship/hull_v1_albedo.jpg    # 2048×2048，app/src/main/assets/starship/hull_v1.glb 的原贴图
docs/resources/starship/lxz01_albedo.jpg      # 4096×4096，tools/tripo3d/out/starship/hull/lxz01.glb 的原贴图

# 换模型时自己抽：
python tools/tripo3d/extract_texture.py <你的.glb> docs/resources/starship/<名字>_albedo.jpg
```

> **文件名必须带 `albedo` / `basecolor` / `color` 之一**。SubCraft 的贴图分类器
> （`crates/assets/src/texture_maps.rs:56`）只认这些后缀，认不出的图会被跳过。

### 2.2 一键建成填充层

**Layers 面板工具栏 → image 图标**（悬停提示 `Import texture set as a fill layer…`）
→ 选上面那张 `*_albedo.jpg`。

它会直接生成一条 fill layer：`Properties → Color` = 该图，
`Projection → Mode` 默认就是 **`UV`**、`Tiling 1`、`Rotation 0`、`Offset 0`
（`crates/doc/src/fill.rs` 的 `impl Default for Projection`），**不用调**。

做完这一步，视口里应重新出现完整的灰白 + 金色涂装。**看不到就先别往下画。**

> 如果坚持手动建：`Ctrl+Shift+F` 建 fill layer → `Properties → Color` 选图，
> 效果一样，只是多两步。

---

## 3. 画金色 / 银色直线

比贴纸省事的做法 —— 用笔刷 + 对称 + 直线：

| 步骤 | 操作 |
| --- | --- |
| ① | `Layers` 新建 **paint layer**（画图层，`Ctrl+Shift+N`），放在底图之上 |
| ② | **注意**：fill layer 上是**画不上去**的，会提示 `Can't paint here: only paint layers can be painted` —— 笔刷只写画图层 |
| ③ | `B` 切 **Brush**，`[` / `]` 调笔刷大小，`Hardness` 拉高、`Flow` 拉满 |
| ④ | 笔刷颜色设成金 `#C6A468` / 银 `#B0B9C2`（只动 Color 通道，不要碰 Metallic/Roughness） |
| ⑤ | 3D 工具栏里 Brush/Eraser/Fill 旁边的**镜子图标** → `Symmetry & Lazy Mouse` → 勾 **X**（可只开单轴；`Show symmetry guides` 会画红色镜像参考面） |
| ⑥ | **`Shift` + 点击** = 直线（README 控制表：`Straight line → Shift + click`） |
| ⑦ | 视口转到正交侧视图再画，线才平直 |

线宽 = 笔刷直径，随时能改 —— 所以 `decals/line-*-fine/bold.png` 这几张**在 SubCraft 里基本用不上**。

---

## 4. 贴「SpaceTraveler」字标：三条路，按贴纸类型选

| 做法 | 用在哪张图 | 颜色从哪来 | 可调参数 |
| --- | --- | --- | --- |
| **A. 彩色贴花**（推荐给 `text-spacetraveler-cinzel.png`） | fill layer 直接吃 PNG 的 RGBA | **图自带**（酒红字 + 银边都在里面） | Projection = `Planar` + `Axis` 选 `X/Y/Z`、`Tiling`、`Rotation`、`Offset X/Y` |
| **B. 遮罩刷（Stencil）** | 当**镂空模板**用，只要有明暗 | **画笔颜色**（模板只决定"涂不涂"） | `Scale` 0.05–4、`Rotation` ±180°、`Tile`；视图里 `S` + 拖：左键旋转 / 中键移动 / 右键缩放；按住 `N` 绕过模板 |
| **C. 文字工具** | 不落盘，直接打字 | 画笔颜色 | 「**Text tool**」在工具列表里（README 特性列表） |

选 A 的具体步骤：

1. 新建 fill layer → Properties → `Color` 选 `docs/resources/starship/decals/text-spacetraveler-cinzel.png`
2. `Projection` → `Mode` = **`Planar`** → `Axis` 选船侧面对应的轴（本模型船体长轴是 `Z` 时选 `Z`）
3. 用 `Tiling`（X/Y 可 `Link`）+ `Offset X/Y` 把字挪到舷侧、调到合适宽度
4. 需要另一侧镜像：复制这层 → 把 `Offset` 的对应轴取反，或改用 `Rotation` 180°

选 B 的具体步骤：

1. **Brush** 面板 → 折叠区 **`Stencil`** → `Choose image…` 选贴纸
2. 调 `Scale` / `Rotation` / `Tile`
3. 3D 视图里按住 `S` 拖动摆模板，按住 `N` 可以暂时不用模板
4. 面板提示原文：**「White paints, black blocks.」** —— 明暗 × 透明度决定能不能涂上，
   **不带颜色**（`crates/paint/src/stencil.rs` 的 `value_at` = 图像亮度 × alpha）。所以：
   - 金线模板 → 画笔设金色再刷
   - 「红字 + 银边」这种**多色贴纸用 B 做不出来**，必须走 A，或拆成两张单色模板刷两遍

---

## 5. 导出贴图（只要 base color）

1. `Export`（**`Ctrl + Shift + E`**）
2. 模板选 `glTF`（或 `PBR metal/rough`）
3. 分辨率 **2048**、格式 **PNG**
4. 只勾 **Base Color** —— 或 **`Alt` + 点击该图** = 只导这一张
5. 导出到 `docs/resources/starship/`（临时文件，随后会被贴回 GLB）

> 默认走「只导贴图 + `replace_texture.py` 贴回」，因为它是字节级可验证的。
> 如果确实要**一次拿到带当前图层的整模**，见 §5.1（已实测几何不变）。

### 5.1 直接导出整模（GLB 单文件，几何已实测不变）

同一个 `Export` 窗口的**最底部**还有一行场景导出：

| 控件 | 选什么 |
| --- | --- |
| 格式下拉 | `GLB (single file)` |
| 按钮 | `Export model + textures` |

会写出 `<网格名>.glb`（本例 `lxz01.glb`），贴图**内嵌**在同一个文件里，需要改名就导出后再重命名。

实测（2026-11-06，`lxz01.glb` → SubCraft 场景导出）：

| 判据 | 原 `lxz01.glb` | SubCraft 导出 | 结论 |
| --- | --- | --- | --- |
| 三角形 | 7515 | 7515 | 一致 |
| 顶点 | 9294 | 9296 | +2，UV/法线接缝拆分，不是重建 |
| POSITION min/max | `[-0.5,-0.174,-0.407]` / `[0.5,0.174,0.407]` | 完全相同 | 未旋转、未缩放 |
| 内嵌图片 | 1 张 JPEG albedo | BaseColor + ORM + Normal 三张 PNG | 图层栈已烘焙 |

三条必须知道的代价：

1. **分辨率降到 2048**：导出分辨率=贴图集分辨率（工程里是 2048），原 albedo 是 4096。
   要 4096 就先在 `Texture Sets` 面板提高分辨率再导（已有图层的重采样结果需要重新看图确认）。
2. **材质系数变了**：导出写 `metallicFactor=1.0 / roughnessFactor=1.0` + ORM 贴图（glTF 标准做法），
   原文件是 `metallic=0 / roughness=0.9` 且没有 ORM。引擎若不读贴图会显得全金属。
3. **文件更大**：本例 5.34 MiB（PNG 三张）vs 原 1.30 MiB（单张 JPEG）。一体机包里别直接用。

> 坑：`Export` 窗口比屏幕高时，**最底部这一行会被裁掉且不能滚动**。
> 本次 SubCraft 窗口高 977 逻辑点 > 屏幕可用高度，最大化窗口后 `Export model + textures` 才出现。

**本次产物**：`tools/tripo3d/out/starship/hull/lxz02.glb`
（5.34 MiB，7515 三角形，SHA-256 `1F6EC738…B03B7C684F`）。**是改名后的副本** —— 工具按网格名写成
`lxz01.glb`，要 `lxz02` 就导出后自己重命名，不要指望界面里能指定文件名。

**不想手点的话**：SubCraft 是 egui 自绘界面，Windows UIA 读不到控件，但可以用
[`tools/ui-auto`](../../../tools/ui-auto/README.md) 走「OCR 取坐标 + 注入点击/按键」。本次导出就是全自动完成的：

```powershell
# 找按钮（打印 x,y + 文字），再点下去
powershell -File tools\ui-auto\screen.ps1 -XMin 0 -XMax 900 -YMin 1200 -YMax 1400
powershell -File tools\ui-auto\input.ps1 -Action click -X 320 -Y 1322
```

---

## 6. 装回原模型（几何零改动）

```powershell
python tools/tripo3d/replace_texture.py `
  app/src/main/assets/starship/hull_v1.glb `
  <SubCraft 导出的 base_color.png> `
  tools/tripo3d/out/starship/hull/v16_painted.glb
```

`replace_texture.py` 只替换图片字节，并逐 accessor 校验几何未变。查看效果：

```powershell
python tools/tripo3d/tripo.py view --path tools/tripo3d/out/starship/hull/v16_painted.glb
```

---

## 验收（与其它路线共用同一套判据）

| 判据 | 怎么量 | 红线 |
| --- | --- | --- |
| 底色是灰白不是白/米黄 | 直方图或 `regrade_albedo.py` 的统计输出 | 三通道差 ≤2 |
| 金 / 红占比 | 同脚本打印的 `gold` / `wine_red` | 金 5–15%，红 ≤5% |
| 左右对称 | 正/背视图渲染后左右镜像相关系数 | ≥0.90 |
| 几何未变 | `replace_texture.py` 输出里的「逐字节校验」那行 | 必须出现 |

---

## 已知限制与坑

- **v0.2.x 很年轻**（2026-10 建仓，最新 v0.2.1）。稳定性我没实测过；崩溃后它有自动恢复副本，
  但**别把唯一成果留在未保存的工程里**
- **Stencil 不带颜色**（见 §4），彩色贴纸必须走 fill layer + Planar
- **没有贴花（decal）对象**：SubCraft 的贴纸是「图层 + 投影」，不像 Substance 那样有一个可拖的
  decal gizmo。位置靠 `Offset` / `Rotation` / `Axis` 调
- 自带的 10 张 HDRI 是 AI 生成的正弦光照（CC0），不是实测环境光；不要求写实可用默认
- 工程文件 `.subcraft` **会把用到的图片打包进去**，换机器要连 `Library` 一起考虑

## 这一步解决不了的事

- **UV 只有 1342 块**（见 [`decals/README.md`](decals/README.md)），所以任何工具都只能在 3D 里画；
  2D 软件（Krita / Photoshop）直接改这张图行不通
- 金属高光是**画进 albedo 的**，不会随光照变；真要做金属反射得加 metallic-roughness 贴图
  （本项目暂不做）
- 导出后若发现贴图上有不该出现的笔触，是 UV 接缝问题 —— 回 3D 视图确认那一笔确实只落在目标面上
