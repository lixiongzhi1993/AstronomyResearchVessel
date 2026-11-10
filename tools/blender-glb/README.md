# BlenderGLB —— 把 GLB 送进 Blender 的小窗口

一个只做五件事的桌面工具：**启动 Blender、导入 GLB、保存 `.blend`、导出 GLB、仅换贴图**。
打包后是单个 exe（自带 Python 运行时），可以连同 Blender 一起压缩分发到别的 Windows 电脑。

```
tools/blender-glb/
├── app.py               GUI（tkinter）+ 四个自检入口
├── blender_session.py   启动 / 连接 Blender（不含界面代码，GUI 与自检共用）
├── bridge_client.py     协议客户端：一次调用 = 建连 → 发一行 JSON → 读一行 JSON
├── blender_bridge.py    跑在 Blender 内部：开 localhost 端口，执行 import/save/export/export_images
├── associate_glb.ps1    把 .glb 的默认打开方式指到 exe（register / -Undo）
├── selftest.py          源码级自检：真启动 Blender，跑完桥接命令并校验错误路径
├── gui_selftest.py      窗口级自检：下拉框 / 布局 / 分派 / 工作线程取贴图
├── pack.ps1             打包成 exe；-InstallTo 部署到 Blender 目录，-WithBlender 出便携包
├── 使用说明.txt          随包发给使用者的说明
└── out/                 产物（gitignore）：BlenderGLB.exe / BlenderGLB-portable/
```

贴图替换的实现在 [`../tripo3d/glb_texture.py`](../tripo3d/glb_texture.py)：
命令行脚本与这个 GUI 共用同一份，打包时作为 `--add-data` 一起带进 exe。

## 为什么需要这么一层

| 事实 | 后果 |
| --- | --- |
| `blender.exe <file.glb>` 会把参数当 `.blend` 解析 | GLB 只能启动后走 `File > Import > glTF 2.0` |
| 导出只能在**正在编辑的那个会话**里做 | 必须有个「进入 Blender 内部」的通道，后台进程看不到你的场景 |
| `File > Export > glTF` 会重排顶点、重算法线 | 完整导出前必须提示代价；只换贴图用下拉框里的「仅贴图」 |

通道用的是本机 loopback：Blender 内部用 `bpy.app.timers` 每 0.1 s 轮询一个
只绑 `127.0.0.1` 的 socket，请求必须带启动时生成的 token。
**不用线程**：`bpy.ops` 只在主线程安全。

## 两种导出模式（「导出 GLB…」右侧的下拉框）

| 下拉项 | 内部代号 | 行为 | 几何 |
| --- | --- | --- | --- |
| 模型+贴图（完整导出） | `model` | `bpy.ops.export_scene.gltf(export_format="GLB", export_apply=True)` | 重排顶点、重算法线，形体可能变 |
| 仅贴图（几何不动） | `texture` | 读**原始 GLB** → 让 Blender 把画好的贴图存成 PNG → 只替换 `images[i]` 的 bufferView 字节 → 写出新 GLB | **逐字节保留**（写出后逐 accessor 校验） |

### 「仅贴图」到底产出什么

**一个完整的 `.glb`**（默认 `<原文件名>_tex.glb`），不是松散的 png：
原封不动的网格 + 换掉的那张图，引擎直接加载即可。

贴图是怎么进去的：

1. Blender 里画的时候，笔触只在 `bpy.data.images` 的内存像素上，磁盘没有文件；
   `export_images` 让 Blender 自己 `Image.save(filepath=…, format="PNG")` 存出来。
   → 实测底色图 2048² 存成 PNG 与原始 JPEG 解码**逐像素相同**（`max diff = (0,0,0)`）。
2. 按**材质槽位角色**配对：GLB 侧 `baseColorTexture → textures[i].source → images[j]`，
   Blender 侧沿 Principled BSDF 的 `Base Color` 连线反查（会穿过 Separate Color / Normal Map）。
   不按文件名 —— Tripo 的图名是随机 UUID，无名图还会被 Blender 叫成 `Image_1`。
3. 只改那张图的 `mimeType` 与对应 `bufferView` 的字节，然后重排 BIN 偏移。
   顶点 / UV / 索引 / 材质因子内容一个字节不动。
4. 写出后 `verify_geometry_unchanged()` 逐 accessor 比对原文件，不一致直接报错。

代价：JPEG → PNG 会变大（`hull_v1.glb` 1.54 MB → 3.26 MB）。这是**故意的** ——
JPEG 重编码会把画好的细节重新压糊。日志里会写「1224 KB → 2983 KB」。

⚠ 只替换**底色图**。改了 MR / 法线图不会被带出去（`read_slots` 能列出，界面还没给勾选）。

## 从源码跑

```powershell
python tools\blender-glb\app.py                      # 打开窗口
python tools\blender-glb\app.py D:\a.glb             # 等价于双击 .glb：带模型启动
```

## 打包与部署

```powershell
# 只出 exe（10.8 MB，自带 Python）
powershell -ExecutionPolicy Bypass -File tools\blender-glb\pack.ps1

# exe + 直接放进 Blender 根目录（与 blender.exe 并排，启动时自动认得 Blender）
powershell -ExecutionPolicy Bypass -File tools\blender-glb\pack.ps1 `
    -InstallTo "E:\blender-5.4.0-release"

# exe + 整份 Blender 做成「解压即用」文件夹（约 970 MB，压缩后 428 MB）
powershell -ExecutionPolicy Bypass -File tools\blender-glb\pack.ps1 `
    -WithBlender -BlenderDir "E:\blender-5.4.0-release"
```

`-WithBlender` 会在 `Blender\portable\` 放 `.portable-marker.txt` 作为**便携标记**：
实测有此标记时 Blender 把 `config` / `scripts` / `datafiles` 全部重定向到该目录
（`bpy.utils.user_resource('CONFIG')` 返回 `…\Blender\portable\config`），
所以对方机器不会被动 `%APPDATA%`。整包直接压缩即可分发。

## 设为 .glb 的默认打开方式

```powershell
powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1          # 注册
powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1 -Undo    # 撤销
```

注册三处（缺一个都不会出现在「打开方式」里）：

| 键 | 作用 |
| --- | --- |
| `HKCU\Software\Classes\SpaceTraveler.GLBBlender\shell\open\command` | 真正被调用的命令：`"…\BlenderGLB.exe" "%1"` |
| `HKCU\Software\Classes\Applications\BlenderGLB.exe` + `SupportedTypes\.glb` | 让它在选择框里有名字（`FriendlyAppName`），而不是一个未知程序 |
| `HKCU\Software\Classes\.glb` 的 `OpenWithProgids` / `OpenWithList` | 出现在右键「打开方式」列表里 |

⚠ **「设为默认」的最后一下必须由用户点**：`FileExts\.glb\UserChoice` 带哈希校验
与 ACL 保护，`reg delete` 返回 `Access is denied`（实测 Build 26200）。
脚本的处理是**自动打开 `ms-settings:defaultapps?fileExtension=.glb`**，让用户选一次。

另一个已经实测的细节：如果 UserChoice 指向一个**已卸载**的 AppX，
双击 .glb 会弹出系统的「选取应用」框（窗口类
`Open With Dummy Window Class For Interim Dialog`）。这个框是 XAML 表面，
**GDI 截图拿到的是全白**，所以不要试图靠截图确认里面列了什么 ——
用注册表判断（`reg query HKCU\Software\Classes\Applications\BlenderGLB.exe /s`）。

## 自检（打包后仍然可用）

```powershell
# 进程 + 桥接 + 四条命令 + 错误 token 被拒 + 贴图角色/画布（源码级）
python tools\blender-glb\selftest.py

# 窗口级：下拉框接线 + 工作线程真取一张贴图（BUG-0045 只能这样验）
python tools\blender-glb\gui_selftest.py
python tools\blender-glb\gui_selftest.py --glb <带两张贴图的模型.glb>   # 必须用两张图的模型

# 冻结后的 exe：启动 → ping → 存 .blend → 导出 → 校验魔数 → 导出贴图 PNG
out\BlenderGLB.exe --selftest --blender <blender.exe> --glb <模型.glb>

# 窗口 + 按钮回调：真建出窗口，程序点一次「启动」，等桥接连上
out\BlenderGLB.exe --guismoke --blender <blender.exe>

# 文件关联路径：窗口带 pending_open 起来，等 Blender 里真的出现网格才通过
out\BlenderGLB.exe --opensmoke <模型.glb> --blender <blender.exe>

# 仅贴图导出：读槽位 → 拿贴图 → 替换 → 校验几何未变
out\BlenderGLB.exe --texsmoke --glb <模型.glb> --out <输出.glb> --png <贴图.png>   # 不启 Blender
out\BlenderGLB.exe --texsmoke --glb <模型.glb> --out <输出.glb>                     # 真启动 Blender 取贴图
```

注意 `--opensmoke` / `--texsmoke` 的**值紧跟在自己后面**：写
`--opensmoke --blender X <glb>` 会把 `--blender` 当成模型路径（实测报「找不到模型：--blender」）。

`--noconsole` 的 exe 出问题时没有任何屏幕提示，所以这些自检都把结论写进
`%APPDATA%\SpaceTraveler\blender-glb-tool.log`，退出码 0 = 通过。

## 写新脚本时会踩的坑（已验证）

| 坑 | 现象 | 处理 |
| --- | --- | --- |
| 默认启动场景带着 Cube | 导出 GLB 多一个 `Cube` primitive | 只在「未保存 + 恰好 Cube/Camera/Light 三个物体」时清空，避免误删用户同名物体 |
| `--background` 不跑 timer | 后台模式下桥接永远收不到请求 | 自检一律用 GUI 模式起进程 |
| 端口从「探测空闲」到「Blender 绑定」之间有竞态 | 极少数情况连不上 | ping 失败时 GUI 会换端口重启，提示「关掉 Blender 重试」 |
| 工作线程读 `tkinter.Variable` | `mainloop` 在跑时静默可用；自检 / 单测里直接抛 `RuntimeError: main thread is not in main loop`，`--noconsole` 下表现为「进程退出、日志一行没有」 | 界面状态抄成普通字段（`_blender_path_value` 等）由 `trace_add` 同步，工作线程只读它们（[BUG-0045](../../docs/bugs/BUG-0045-gui-tool-cross-thread-tk-variable.md)） |
| 按「第一个 `TEX_IMAGE` 节点」当画布 | 多贴图模型会把画笔指到金属度图上，涂了等于没涂还毁数据 | 按 Principled 槽位判角色，优先 `base_color`（[BUG-0046](../../docs/bugs/BUG-0046-paint-canvas-picks-wrong-texture.md)） |
| 用 `image.save_render()` 导贴图 | 会过一遍场景色彩管理（AgX），写回 GLB 后整船偏色 | 用 `image.save(filepath=…, format="PNG")`，实测与原始 JPEG 逐像素相同 |
| 打包时排除 numpy 但 `glb_io` 顶层 `import numpy` | 冻结 exe 一启动就退出 1，且没有任何日志 | `glb_io.accessor_view` 内改成惰性导入；`--exclude-module numpy,PIL` 才安全 |
| 用模拟鼠标点按钮做验证 | 窗口位置 / DPI / 前后台顺序一变就点歪，分不清「按钮坏」还是「点偏」 | 用 `--guismoke` / `--opensmoke` 直接调同一个回调与构造参数 |
| GDI / `PrintWindow` 截 tkinter 窗口 | 截出来近乎全白，看不出控件文字（像素统计里明明有内容） | 用「读控件值 + `winfo_x` 比较布局 + 调回调看分派」做程序化判定，不靠截图 |
| `rundll32 shell32.dll,OpenAs_RunDLL` | Windows 11 上**不弹窗、静默返回**（实测 Build 26200） | 改用 `ms-settings:defaultapps?fileExtension=.glb` 深链 |
| XAML 界面无法 GDI 截图 | 「选取应用」框、设置页面截出来全白 | 用注册表判断注册是否成功，不要靠截图 |
| 弹出的 shell 对话框停在 `(-21333,-21333)` | 看起来「什么都没发生」 | `SetWindowPos` 拉到可见坐标后才有内容；但这框是 XAML，仍截不到 |
