# 用 ArmorPaint 给飞船画涂装（**已被 SubCraft 路线取代**）

> ## ⛔ 先读这段
>
> **本文件只对官方付费的 Haxe 版 ArmorPaint 成立**（那一版带 `import_gltf` 插件，能导入 `.glb`）。
>
> 2026-11-06 从源码自编译的是 `main` 分支 **C 重写版**，它的网格导入只有 `obj` / `blend`
> （`base/sources/iron_path.c` → `path_mesh_formats()`；`paint/sources/io/import_mesh.c`
> 也只有这两条分支），**不能导入 GLB**。自编译产物的位置与重建方式见文末「自编译记录」。
>
> **当前选定路线是 SubCraft**（开源、直接导 GLB、Windows 便携免安装）：
> 见 [`subcraft-workflow.md`](subcraft-workflow.md)。下文保留作为参考与历史。

适用：不想学 Blender、只想「在模型上画线 / 贴船名」。
ArmorPaint 是**免安装便携程序**（解压即用，<10 MB），拖入 `.glb` 就能画，
贴花与笔触都自带 **Symmetry（沿 X/Y/Z 镜像）** —— 这正好对上本项目「严格左右对称」的要求。

> 依据：ArmorPaint 官方手册（<https://armorpaint.org/manual>，2026-11-06 查阅）。
> 本文里的按钮名与选项名都是手册原文；**标注「未验证」的步骤我没在这台机器上跑过**。

---

## 0. 获取

- 官网 <https://armorpaint.org/> → 购买后从 Itch 库下载压缩包
- 解压任意目录 → 直接运行 `ArmorPaint.exe`（Windows 可能弹「未识别的应用」，点
  `更多信息 → 仍要运行`）
- 源码开源（GitHub `armory3d/armorpaint`），也可以自己编译

---

## ⚠️ 先看这个坑：ArmorPaint 不会自动继承 GLB 里的贴图

ArmorPaint 导入 `.glb` 时只拿**几何 + UV**，不会把内嵌的那张 albedo 变成图层。
如果直接在上面画、然后导出，**原来的灰白涂装会全部丢失**（导出的是"只有你新画的笔触"）。

正确顺序是把它当成「底图」先铺一层：

```powershell
# ① 取出当前涂装的底色（用你最满意的那个版本，这里用 v15 调色版）
python tools/tripo3d/extract_texture.py `
  tools/tripo3d/out/starship/hull/v15_regrade.glb `
  docs/resources/starship/armorpaint_base.jpg
```

如果只想在初版上画，换成 `app/src/main/assets/starship/hull_v1.glb` 即可。

---

## 1. 导入模型

把 `.glb` **拖进视口** → `Import Mesh` 对话框里：
- `Split By` 保持默认（本模型只有一个材质，不需要拆）
- 不用按 `Append`（那是往已有工程里追加）

相机操作：`Alt + 左键` 旋转、`Alt + 中键` 平移、`Alt + 右键`/滚轮 缩放。

## 2. 先把原涂装铺上去

1. `Materials tab → Nodes`（或按 `TAB`）打开节点编辑器
2. 把 `armorpaint_base.jpg` **拖进节点编辑器** → 生成一个 `Image Texture` 节点
3. 把它的 `Color` 接到 `Material Output` 的颜色输入
4. **右键材料预览 → 只勾选 `Color` 通道**（关掉 Normal / Height / Metallic /
   Roughness）。本模型只有一张 albedo，不要让它去写别的通道
5. 再右键材料预览 → **`Fill Layer`**（把这个材料变成覆盖全模型的填充层）

做完这一步，视口里应该重新出现完整的灰白 + 金色涂装。**看不到就先别往下画。**

## 3. 画金色 / 银色直线（不用贴纸，直接画）

比贴花更省事的做法 —— ArmorPaint 有「直线尺」：

| 步骤 | 操作 |
| --- | --- |
| ① | 新建一个材料：`Image Texture` 不要，直接给 `Material Output` 一个**纯色**（金 `#C6A468` / 银 `#B0B9C2`）；只留 `Color` 通道 |
| ② | 选 `Brush`(`B`) 工具，`Radius` 调到细线粗细（先试 5–8 px），`Hardness` 拉满 |
| ③ | header 里把 **`Symmetry` 的 `X` 打开** —— 画一侧，另一侧自动镜像 |
| ④ | 按住 **`Shift`** 在船体上拖 → 画出**笔直的线**（不按就是随手线） |
| ⑤ | 视口切正交侧视图再画，线才平直；`UV Scale` 控制贴图纹理密度 |

> 线宽 = 笔刷半径，随时能改 —— 这就是比 Stencil 贴纸方便的地方，
> 我们准备的那几张 `line-*-fine/bold.png` 在用 ArmorPaint 时**基本用不上**。

## 4. 贴船名（用准备好的透明 PNG）

1. 节点编辑器里把 `docs/resources/starship/decals/text-spacetraveler-cinzel.png` 拖进去
2. `Image Texture` 的 `Color` → `Material Output` 颜色；
   **`Alpha` → `Material Output` 的不透明度插槽**（材料面板把 `Opacity mode` 设成 `Alpha`）——
   不接 alpha 的话透明区会连成一块实心方块
3. 右键材料 → 选 `Decal`（或直接在 Layers tab 加一个 `Decal` 层）
4. 选 `Decal`(`D`) 工具，在船体上点一下 → 出现变换控件：
   `Radius` 大小、`Scale X` 横向拉伸、`Angle` 旋转
5. 需要镜像就打开 `Symmetry`；按 **`z`** 让贴花对齐**相机**而不是贴合面法线
   （对平直的舷侧更好控制）

> 我们那张字贴纸是 3965×346（约 11:1），`Scale X` 要往大调。
> 觉得字太细就把 `--text-width` 重新生成小一点、字号自然变粗。

## 5. 导出贴图（只要底色）

1. `File → Export → Textures...`
2. `Resolution`：填 **2048**（本项目预算；ArmorPaint 默认可能是 4096）
3. `Format`：**PNG**
4. `Preset`：**`base_color`**（只导底色，不会生成一堆用不上的 PBR 图）
5. `Destination`：`To Disk`

> **不要**用 `File → Export → Mesh` 导出 GLB —— 那会重建几何。
> 我们要的永远只是那张图。

## 6. 装回原模型（几何零改动）

```powershell
python tools/tripo3d/replace_texture.py `
  app/src/main/assets/starship/hull_v1.glb `
  <ArmorPaint 导出的 base_color.png> `
  tools/tripo3d/out/starship/hull/v16_painted.glb
```

`replace_texture.py` 只替换图片字节，并逐 accessor 校验几何未变。
查看效果：

```powershell
python tools/tripo3d/tripo.py view --path tools/tripo3d/out/starship/hull/v16_painted.glb
```

---

## 验收（和 Blender 路线共用同一套判据）

| 判据 | 怎么量 | 红线 |
| --- | --- | --- |
| 底色是灰白不是白/米黄 | `python tools/tripo3d/regrade_albedo.py` 前先用调色脚本比对，或直接看直方图 | 三通道差 ≤2 |
| 金 / 红占比 | 同脚本打印的 `gold` / `wine_red` | 金 5–15%，红 ≤5% |
| 左右对称 | 正/背视图渲染后左右镜像相关系数 | ≥0.90 |
| 几何未变 | `replace_texture.py` 输出里的「逐字节校验」那行 | 必须出现 |

## 这一步解决不了的事

- **UV 只有 1342 块**（见 `README.md`），所以任何工具都只能在 3D 里画；
  2D 软件（Krita / Photoshop）改这张图是行不通的
- 金属高光是**画进 albedo 的**，不会随光照变；真要做金属反射得加
  metallic-roughness 贴图（本项目暂不做）
- 若导出后发现贴图上出现不属于该处的笔触，是 UV 接缝问题 —— 回到 3D 视图确认
  那一笔确实只落在目标面上（`X-Ray` 关掉）

---

## 自编译记录（2026-11-06，Windows x64）

| 项 | 值 |
| --- | --- |
| 源码 | `E:\ArmorPaint-src`（`armory3d/armorpaint` `main` @ `25224a4`，2026-11-06，zlib/libpng 许可） |
| 可运行产物 | `E:\ArmorPaint-bin\ArmorPaint.exe` + `data\`（Release，3.3 MB，x64） |
| 编译器 | **便携版 clang 20.1.8**（`E:\_tools\llvm`）—— 本机 VS 未装 ClangCL 组件且无管理员权限 |
| 构建脚本 | `E:\ArmorPaint-src\build-windows.ps1` |

关键点（这三条踩过一次就别再踩）：

1. `paint\..\base\make.bat` 只负责生成工程 + 预编译 shader，**仓库自带预编译 `amake.exe`，不需要子模块、不需要 haxe**。
2. 生成的 `.vcxproj` 是 `PlatformToolset=ClangCL`；本机缺该组件时 MSBuild 直接报 `MSB8020`。
   **改回 `v143`（MSVC）编不过** —— 源码用了复合字面量（`vec4_t x = (vec4_t){…}`）和变长数组，
   MSVC 的 C 前端不支持（`C2099` / `C2057`）。
3. 正解是保留 ClangCL 的参数、只把编译器换掉：
   `/p:PlatformToolset=v143 /p:CLToolExe=clang-cl.exe /p:CLToolPath=E:\_tools\llvm\bin`
4. exe 通过 `GetModuleFileNameW` 定位**自身目录**找 `data/`，所以放哪都能双击启动，但要连着 `data\` 一起搬。

> 注意：`E:\ArmorPaint` 那个目录里装的不是 ArmorPaint（是 `jeelizFaceFilter` 人脸跟踪库），
> 官方源码在 `E:\ArmorPaint-src`。
