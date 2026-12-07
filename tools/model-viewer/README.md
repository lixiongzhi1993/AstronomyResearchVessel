# 模型查看器（model-viewer）

在本机 Windows 上看生成的 `.glb` / `.gltf`：拖动旋转、滚轮缩放、显示面数、切换网格视图、
调光色亮度、换背景色。**不用装任何东西**（Python 标准库 + 已 vendored 的 three.js）。

## 启动

双击 `tools/model-viewer/start.bat`，或在仓库根目录执行：

```powershell
python tools/model-viewer/serve.py
```

浏览器自动打开 <http://127.0.0.1:8777>，并自动加载仓库里最新的一个模型。

| 参数 | 作用 |
| --- | --- |
| `--no-open` | 只起服务，不自动开浏览器 |
| `--port 8777` | 起始端口（被占用时自动往后找 20 个） |
| `--open-model <path>` | 起服务并直接加载这个模型（绝对路径或仓库内相对路径） |

## 加载模型

三种方式，任选一种：

1. **选择文件…** —— 系统文件对话框，任意位置都行（浏览器直接读文件，不经服务器）。
2. **粘贴路径 + 加载** —— 支持两种写法：
   - Windows 绝对路径：`E:\SpaceTraveler\app\src\main\assets\starship\hull_v1.glb`
   - 仓库内相对路径：`tools/tripo3d/out/starship/hull/v1.glb`
   路径框有自动补全，会列出仓库里已有的模型（回车等同于点「加载」）。
3. **把 `.glb` 拖进窗口**。

## 界面

| 位置 | 内容 |
| --- | --- |
| 左上 | **三角面**数（主读数），以及顶点 / 网格 / 材质 / 贴图尺寸 / 包围盒尺寸 |
| 左下 | 光照↔网格 切换、光色、亮度、背景色、复位 |
| 右下 | 鼠标操作提示 |

**鼠标**：左键拖动旋转 · 滚轮缩放 · 右键拖动平移。「重置视角」把模型重新摆回画面正中。

**光照 / 网格**：「光照」看正常贴图与明暗；「网格」把材质换成线框，直接看三角剖分与拓扑。

**光色 / 亮度**：亮度同时缩放主光与环境光（0 = 全黑，3 = 过曝），用来判断贴图本身是不是偏暗；
只看轮廓时调到中低亮度 + 对比色光更容易看出形体问题。

**背景**：纯色，默认深灰 `#14171b`。

## 折射检验室（透射材质专用）

带 `KHR_materials_transmission` 的模型（玻璃 / 水晶 / 水）**在纯色背景上几乎看不出折射**——
屏幕空间折射只弯折屏幕上已有的像素，背景是纯黑或纯灰时没有可弯折的内容，
看上去就跟普通半透明一样。所以查看器做了一间内翻的格子房间：

- 打开带透射的模型时**自动开启**（状态栏会写明「已自动打开‘折射检验室’」）；
- 也可以点左下工具条的「折射检验室」手动开关；
- 房间是 `THREE.BackSide` 的立方体内壁，贴程序化生成的棋盘格 + 细线，
  格子提供了足够的高频参照物，折射、体积吸收、清漆边缘才能被眼睛看见。

## 像素级取证（`__modelViewer.snapshot`）

页面暴露了 `window.__modelViewer.snapshot(width)`，同步执行一次 `renderer.render()` 后
直接 `canvas.toDataURL()` 返回图。做 A/B 对比时用它，**不要用浏览器截图**：
后台标签的 `requestAnimationFrame` 会被节流，浏览器合成层截图会拿到旧帧
（2026-12-06 实测：`readPixels` 已是新颜色，`Page.captureScreenshot` 还是旧画面）。
配套脚本是 `tools/model-viewer/decode_snapshot.py`，把 CDP 落盘的 JSON 解成 PNG。

## 已知边界

- **只完整支持 `.glb`**。`.gltf` 若引用了外部 `.bin` / 贴图，这里加载不了（会提示改用 `.glb`）；
  单文件内嵌 base64 的 `.gltf` 可以看。
- 服务只监听 `127.0.0.1`。`/api/open?path=` 为了「按路径加载」能读本机任意 `.glb`/`.gltf`，
  **不要**改成 `--host 0.0.0.0` 对外开。
- 渲染是 three.js 的 PBR + ACES 色调映射，**与 PICO 真机的空间显示不完全一致**；这里的颜色只用于
  判断贴图与形体，最终观感仍要在模拟器 / 真机上确认。
- 面数统计是把每个网格的索引数 / 3 累加（无索引时用顶点数 / 3），与 Tripo 上报的
  `triangles` 口径一致，可直接和预算 8,000 对比。
- **透射材质必须 `alphaMode = OPAQUE`**：`alphaMode: BLEND` 与 `KHR_materials_transmission`
  叠加等于透明算两遍，薄壳模型会直接消失。透明只由 `transmissionFactor` 决定。
- 查看器没有 `KHR_materials_dispersion`（色散）支持，three.js r160 与 PICO 引擎也都不认；
  想要"棱镜彩虹边"只能靠多材质近似或后处理，不是改一个参数能得到的。

## 目录

```
tools/model-viewer/
├── start.bat             # 双击启动（Windows）
├── serve.py              # 本地服务：静态文件 + /api/open（按路径读模型）+ /api/repo-models
├── viewer/               # 前端（index.html / app.js / style.css）
└── vendor/               # three.js r160（MIT，来源见 vendor/SOURCE.md）
```

## 与生成工具的关系

它是**模型生成工具链的一部分**，不是独立小工具：

| 入口 | 行为 |
| --- | --- |
| `python tools/tripo3d/tripo.py view` | 打开查看器，默认看 manifest 里最新生成的资产 |
| `tripo.py generate …` / `batch …` | 生成成功后**自动**打开，并直接用 `?path=` 定位到刚生成的那个模型 |
| `serve.py --open-model <path>` | 起服务并顺带加载指定模型 |
| `serve.py` / `start.bat` | 只起服务，页面自动加载仓库里最新的模型 |

已有查看器在跑时会被复用（不会起第二个进程），只新开一个带 `?path=` 的页面；
服务是 detached 进程，生成命令退出后页面仍然可用。

