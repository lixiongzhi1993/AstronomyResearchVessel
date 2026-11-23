# BUG-0075：全息星图看不见模型 / 模型不在桌上 / 模型比桌面大

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-13 |
| 最后更新 | 2026-11-13（第二次复现：白色区域 / 看不到微波背景壳） |
| 状态 | 已修复 · 待真机 |
| 复现次数 | **2** |
| 影响模块 | `starmap`（`StarMapRig` / `StarMapSandbox` / `StarMapScale` / `StarMapMaterialLatch`） |
| 回归锁 | `StarMapSandboxTest.模型边界球半径与桌子半径相等`、`StarMapScaleTest`（壳不透明度档位）、**`StarMapMaterialLatchTest`（4 例：两种到达顺序 / 绑定失败可重试 / 不重复绑）** |
| 相关文档 | [修改报告](../changes/2026-11-13-starmap-placement-and-anr.md) · [导航设计 §2.4](../design/navigation.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「看不见星图模型，星图模型需要缩小到直径与圆柱桌面直径相同。」

| 关键词 | 说明 |
| --- | --- |
| 看不见星图模型 / 模型不在桌上 / 只剩一个亮球 | 视觉现象（第一次） |
| **一片白色区域 / 白球 / 看不到微波背景辐射球壳 / 看不到点云** | 视觉现象（**第二次**：壳没有贴图时的一块纯白球） |
| `StarMapRig` / `dotsEntity` / `shellEntity` / `rigRoot` / `anchorStageM` | 代码符号 |
| `SHELL_HOME_OPACITY` / `MaterialCullingMode` / `MODEL_RADIUS_M` | 参数名 |
| `setBaseColorTexture` / `shellMaterial` / `cmbTexture` / `cmbLatch` | 代码符号（第二次） |
| `STARMAP 沙盘 · 锚点=…` / `壳贴图=…` | `starmap status` 读数行 |

**可观察的行为**：

- 进 Stage 后，正前方只有一根圆柱桌（能看到桌沿），**桌面上什么都没有**；
  玩家脚下 / 地板附近偶尔有一团东西，低头才能瞥见一点。
- 把壳的可见性强制打开时，桌上只出现一个**完全不透明**的亮球，球里什么都看不到。
- 模型边界（0.60 m 直径）比桌面（0.68 m 直径）小一圈，与"直径与桌面相同"的需求不符。

**不成立的行为**：

- 不是"星表没读到"：`starmap status` 里 `队列剩=0 件`、点云与壳都是 `可见=true`。
- 不是"缩放到 0"：读数里点云 `缩放=1.000`、壳 `缩放=0.309`，都是非零。
- 不是"微波背景图本身是白的"（第二次复现时排除）：`cmb-planck2013.jpg` 实测平均 RGB
  `(148, 48, 5)`，全图没有一个亮度 ≥ 240 的像素 ⇒ 白球不可能来自这张贴图。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（Stage 沉浸模式，debug 包） |
| 前置 | 星表就绪、沙盘 5 个构件全部建完 |
| 步骤 | 1. 启动进 Stage；2. 平视正前方（沙盘锚点 `(0, 0.94, -1.05)`）；3. 看桌面 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：构件用了两套坐标系（桌子带锚点偏移、点云和壳没带），叠加"壳不透明 + 双面"与"边界半径比桌面小"。

### 根因 A：点云与壳建在了 Stage 原点（`StarMapRig.start` / `enqueue*`）

桌子 `tableEntity` 的位置写的是 `(anchor.x, anchor.y - CENTER_HEIGHT_M, anchor.z)`，
瞄准圈写的是 `anchor`；而 `dotsEntity` / `shellEntity` 的局部坐标是**相对沙盘中心**的
（`StarMapSandbox.localPointM` 的输出），却直接 `content.addEntity(...)` 挂在场景根下
⇒ 它们被画在 `(0, 0, 0)`，也就是**玩家脚下**。模拟器那张假房间的地面在 `y = 0.39 m`（见 BUG-0076），
所以这团东西整块埋在地板以下 —— 平视时根本看不见。

### 根因 B：壳不透明且双面（`StarMapScale.SHELL_HOME_OPACITY` / `createShellMaterial`）

`SHELL_HOME_OPACITY = 1.0`、`cullingMode = NONE`：观察者在壳外（壳半径 0.309 m，眼距 > 0.5 m），
双面的不透明球把内部的银河点云整个挡住。A 修好之后（模型回到桌上）这条会单独表现为"只有一个亮球"。

### 根因 C：模型边界半径小于桌面半径（`StarMapSandbox.MODEL_RADIUS_M`）

`MODEL_RADIUS_M = 0.30f` 是硬写的，而 `TABLE_RADIUS_M = 0.34f`。需求是"模型直径 = 桌面直径"，
写死两个数就一定会漂。

**三条各自都能单独造成"看着不对"**：A 造成看不见，B 造成"看见也看不出是星图"，C 造成尺寸不符。

**为什么以前没发现**：沙盘是纯几何，截图只能看出"这一块画面不对"，看不出是哪一条；
而 `starmap status` 是这一轮才加的读数入口，之前没有"构件位置 / 缩放 / 可见性"的判据。

### 根因 D（第二次复现）：材质与贴图的到达顺序反了，绑定被 `?.` 静默吞掉

`StarMapRig.start()` 的顺序是「先排 5 件建件任务，再启动 CMB 贴图解码」。两条路的时间完全不同：

| 路径 | 实测耗时 | 何时完成 |
| --- | --- | --- |
| CMB 贴图（`startCmbLoad`，独立协程） | 解码 2:1 等距圆柱图 + `TextureResource.create` | 启动后 **9 s**（日志 `微波背景贴图已就绪 … 绑定=等材质`） |
| 壳材质（建件队列第 4 件，每件间隔 2.5 s） | 建球网格 + 造材质 | 启动后 **17–20 s** |

绑定只有 `shellMaterial?.setBaseColorTexture(texture)` 这一个方向：贴图到的时候
`shellMaterial` 还是 `null`，`?.` 把这次调用**静默跳过**，之后再也没有第二次机会。
于是壳永远是一块 `baseColor = WHITE`、没有 `baseColorTexture` 的 `UnlitMaterial` —— 
半透明 + 白底 ⇒ 把里面整颗银河点云糊成**一片中性白**（实测那块区域 RGB `(151,151,150)`、
色度 1.8，几乎是一块纯灰白面）。用户看到的就是"一片白色区域，看不到微波背景壳"。

旧判据 `cmbTexture != null` 拦不住它：贴图对象**存在**，只是没绑上材质。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 引入唯一根实体 `rigRoot`（位置 = 沙盘中心），5 个构件全部挂它下面，局部坐标一律相对沙盘中心 | `starmap/adapter/StarMapRig.kt` |
| 2 | 壳改成"半透明玻璃球"：家位 0.30、移开后 0.15，且只画外表面（`BACK` 剔除） | `StarMapScale.kt` / `StarMapRig.createShellMaterial` |
| 3 | `MODEL_RADIUS_M` 直接绑定 `TABLE_RADIUS_M`，不再各写一个数 | `starmap/StarMapSandbox.kt` |
| 4 | `starmap layer <table\|ring\|dots\|shell\|ship> on\|off` 单层显隐 + `starmap status` 读数（取证入口） | `StarMapRig.debugStatusLine` / `debugSetLayerVisible` / `DebugCommand*` |
| 5 | **第二次**：材质与贴图改走一次性配对器 `StarMapMaterialLatch`，两个到达顺序都能绑上；壳的可见性判据从"贴图对象在不在"改成"**绑没绑上**"（`cmbLatch.isBound`）；`starmap status` 增读 `壳贴图=已绑定/等材质/等贴图` | `starmap/StarMapMaterialLatch.kt` · `StarMapRig.enqueueShell` / `startCmbLoad` / `applyShellPose` |

**不变式**：

> 沙盘的所有构件都在 `rigRoot` 之下，`rigRoot.position == 沙盘中心`；
> 且 `StarMapSandbox.MODEL_RADIUS_M == StarMapSandbox.TABLE_RADIUS_M`。
>
> （第二次追加）**壳只要显示出来，就一定已经拿到 CMB 贴图**：
> `applyShellPose` 的可见性判据里有 `cmbLatch.isBound`，与"贴图对象是否创建"无关。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `StarMapSandboxTest` | `模型边界球半径与桌子半径相等` 通过（0.340 == 0.340） | JVM 已验证 |
| 单测 `StarMapScaleTest` | 壳不透明度档位（家位 0.30 / 移开 0.15）通过 | JVM 已验证 |
| `starmap status`（模拟器） | `锚点=(0.00,1.33,-1.05) 桌半径=0.340 模型边界半径=0.340 壳半径=0.309 壳不透明度=0.30`；`点云=(0.00,0.00,0.00) 缩放=1.000 可见=true`（局部坐标，父节点在桌上） | `模拟器已验证` |
| A/B 截图（`starmap layer shell off`） | 关壳后球内变成"暗底 + 稀疏光点"，开壳后是半透明球 + 光点 ⇒ 壳不再挡住点云 | `模拟器已验证` |
| A/B 截图（`starmap layer table off`） | 画面 47% 像素变化 ⇒ 桌子确实在画、且与模型同址 | `模拟器已验证` |
| 实体父子关系 | 5 个构件都 `rigRoot.addChild(...)` | 代码审阅 |
| 单测 `StarMapMaterialLatchTest`（第二次） | 4 例全绿：贴图先到 / 材质先到都能绑上、绑定失败不算已绑且可重试、同一对只绑一次 | JVM 已验证 |
| 日志判据（第二次） | `微波背景贴图已就绪（starmap/cmb-planck2013.jpg）· 绑定=等材质` → 之后 `微波背景贴图在建件时补绑成功`；`starmap status` 读数 `壳贴图=已绑定` | `模拟器已验证` |
| **相机取证（第二次）** | 把准星对准沙盘中心（`nav aim 0 1.33 -1.05`）后取中心 900×800 区域：修复前 `mean RGB (151.4,151.2,150.0) chroma 1.8`（纯灰白面）；修复后 `mean RGB (59.8,32.5,22.5) chroma 37.4`（暖色 = CMB 贴图真的画出来了）；同位置 `starmap layer shell off` 为 `(29.6,27.5,24.2) chroma 6.1` | `模拟器已验证` |

**未验证的部分**：

- **真机**上的观感与帧开销（点云 1500 点 / 12000 顶点在模拟器上建一次 1.1 s，真机数字未量）。
- 银河点云在"深空背景上是否够亮"这件事没有量化判据，只有人眼截图。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.*"
```

（第二次复现追加）壳贴图这条必须单跑一次，它是"白球"的唯一锁：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.StarMapMaterialLatchTest"
```

人工 / 日志判据：

- `starmap status` 里 `桌半径` 与 `模型边界半径` 必须相等。
- `starmap status` 里必须出现 `壳贴图=已绑定`；出现 `等材质` / `等贴图` 说明壳正在白球状态。
- 日志里 `微波背景贴图在建件时补绑成功` 与 `微波背景贴图已就绪 … 绑定=本次完成` 二者必居其一。
- `starmap layer shell off` / `table off` 各拍一张，两张都要与基线有差异（差异 0 = 那一层没在画）。
- 进 Stage 后平视正前方，桌面上必须能看到球；球底不能被桌面切掉一半。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **一个组合体只有一个根**。只要有两个构件各自算绝对位置，早晚会漂；`rigRoot` 让"沙盘在哪"
   在代码里只有一个答案。加新构件时只允许写局部坐标。
2. **不透明球会挡住一切内部内容**。星图这类"球壳 + 内部点云"的结构，壳必须半透明 + 只画外表面，
   否则调点云调到天亮也看不见。
3. **需求里写死的相等关系，代码里就要写成引用**（`MODEL_RADIUS_M = TABLE_RADIUS_M`），
   写两个常量等于给未来埋一个必复现的 bug。
4. 这类"纯几何"缺陷必须**先有读数再看截图**：先加 `starmap status`，再谈怎么改。
5. **（第二次）异步资源的两个来源，到达顺序不确定时不要写单向绑定。** `a?.bind(b)` 这种写法
   只在"a 一定先到"时成立；真正的判据是"绑上了没有"，而不是"对象建出来了没有"。
   一个一次性配对器（先到的留着等后到的）+ 一个 `isBound` 门，比在两边各写一句 `if` 可靠。
6. **（第二次）`?.` 会静默吞掉跨模块的绑定**。星图里"材质没建好"和"贴图解码失败"看起来都是
   `null`，但用户看到的是同一块白球 —— 日志里必须写清"卡在哪一步"（这次专门加了
   `绑定=等材质` / `绑定=等贴图` / `已绑定` 三种读数）。

**如果只能留一句**：组合体的每个构件都挂同一个根，壳必须半透明，相等关系写成引用；
异步资源要问"绑上了没有"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-13 | 模拟器 | 进 Stage 平视正前方 | —（首次） | — |
| 2 | 2026-11-13 | 模拟器 | 进 Stage 平视正前方（沙盘建完） | 上次只锁了"位置 / 不透明度 / 剔除面"，**没有一条判据问过"壳到底有没有贴上 CMB 图"**；`cmbTexture != null` 只证明对象建出来了，证明不了绑上了。而且当时那条绑定路径本身就没有第二种到达顺序来暴露它 | 现象从"桌上什么都没有"变成"**桌上有一片中性白**"（RGB 151/151/150、色度 1.8）。根因不同：这次是材质 `UnlitMaterial` 的 `baseColorTexture` 从未被写入；修复从"改透明度"换成"改绑定时序 + 可见性判据" |

## 9. 未决 / 边界

- 壳可见直径（0.618 m）比桌面（0.68 m）小 9%：这是"模型边界 = 观测宇宙边界 × 1.10"的设计结果，
  **边界**与桌面同径，可见的 CMB 壳在同径之内。若要求"看得见的球与桌面同径"，
  要改的是 `StarMapScale.SHELL_RADIUS_MPC` 或边界倍数，不是桌子尺寸。
- 点云光点半径 0.55–1.55 mm（按连线条数加权），在 2 m 外约 1–2 px：够看但不亮，
  是否需要加亮 / 加光晕未定。
