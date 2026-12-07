# 交接：微波背景球壳随放大淡出 + 球壳 / 光点实体收口（2026-12-04 · 第二轮）

> 接续本会话：2026-12-04 07:2x → 07:5x。上一份同日交接
> [`handoff-2026-12-04-immersive-star-map-hud.md`](handoff-2026-12-04-immersive-star-map-hud.md)
> 描述的是 12-03 21:43 → 12-04 05:0x 那一段，本轮是它之后的收尾。
>
> 权威位置：显示口径 → [`design/immersive-star-map.md`](../design/immersive-star-map.md) §7.1；
> 设计改动 → [`changes/2026-12-04-cmb-shell-hides-on-zoom.md`](../changes/2026-12-04-cmb-shell-hides-on-zoom.md)
> §2.1–§2.3；缺陷 → [BUG-0264](../bugs/BUG-0264-cmb-ball-and-dots-coexist.md)。
> 本文件只写过程与现状。

## 1. 变更内容

### 1.1 微波背景球壳随放大淡出（负责人原话「星图放大后，微波背景辐射球壳应该消失隐藏」）

- 新文件 `starmap/immersive/ImmersiveShellVisibility.kt`（纯函数）：
  - `opacityForZoom(homeRadiusM, radiusM)`：半径 ≤ 家位 → 1.0；涨到 `家位 × 1.10` → 0.0；
    1.10 = 选中缩放的硬上限（`boundary × 1.05`）。
  - `opacityForExpand(innerProgress)`：0.55 之前恒 1（加载阶段必须看得见球），之后线性到 0。
  - `visible(opacity)`：`> 0.06` 才画整块（不依赖低 alpha 混合，见 BUG-0262）。
- 场景侧只写两个字段：`ImmersiveSceneShell.opacity`、`ImmersiveSceneSelection.ballOpacity`；
  渲染层只读，`setOpacity` + `showOrHide(visible(...))`。口径只有一处。
- `chart status` 增 `球壳透明=`。

### 1.2 球壳 / 微波背景球 / 天体球拆成三个实体（来自负责人截图 BUG-0264）

- 新增 `ImmersiveCmbBall`（单位球 + Planck 贴图材质 `cmbBallMaterial`），
  `ImmersiveSelectionBall` 改成**纯色、不带贴图**。三个实体三份材质，按状态互斥：
  `SHELL` → `ImmersiveShell`；选中微波背景 → `ImmersiveCmbBall`；选中天体 → `ImmersiveSelectionBall`。
- 两个选中球建件后立即 `showOrHide(false)`，可见性只由 `updateSelection` 决定。
- 贴图加载完成的回调里，同一张贴图同时绑到 `shellMaterial` 与 `cmbBallMaterial`
  （平台贴图对象可被多个材质引用，各自独立）。

### 1.3 清层路径统一（BUG-0264 根因）

- 五个"这一层不再需要"的分支（光点 / 外围雾 / 选中雾 / 星系贴片 / 航线）统一成
  「先 `showOrHide(false)` → 从**自己的父节点** `contentRoot` 摘 → 再置字段 `null`」。
- 修前光点是从 `rigRoot` 摘的（它挂在 `contentRoot`），摘除静默失败 ⇒ 字段置 `null` 后
  再没人隐藏它 ⇒ 坍缩回壳态时上一层 160 个光点继续画，而 `chart status` 写 `光点=0`。
- `chart status` 增 `光点实体=` / `贴片实体=` / `微波背景球实体=`（实体层回读）。
- 改的文件只有一个：`starmap/immersive/adapter/ImmersiveStarMapRig.kt`（无新增 `.kt` 文件、无新增包）。

## 2. 开发总结（已验证的结果）

| 项 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 | `.\gradlew.bat :app:testDebugUnitTest --offline` **BUILD SUCCESSFUL**（2026-12-04 07:5x，含本轮前已并入的 `ImmersiveShellVisibilityTest` 7 例） | JVM 已验证 |
| 索引 | `python tools/index/build_index.py --check` **退出码 0**（重生成后复跑；唯一 warn 是历史项 `flight/TierTargetKind.kt` 无声明可抽，与本轮无关） | 工具已验证 |
| 球壳扫描淡出 | `chart select id cmb` → `球壳透明=1.00`；`chart scale 1.05` → `0.50`；`chart scale 1.2` → `0.00` + `微波背景球实体=隐藏` | 模拟器已验证（指令回执） |
| 展开 → 坍缩的光点 | `chart expand` → `光点=160 光点实体=可见`；`chart squeeze 0.10` → `光点=0 光点实体=未建`（实体被真正摘掉，`scene objects` 不再出现两份 `ImmersiveDots`） | 模拟器已验证（指令回执 + 实体清点） |
| 球实体互斥 | `chart select id cmb` → `微波背景球实体=可见` / `选中球实体=隐藏` / `球壳实体=隐藏`；`chart cancel` 回 `SHELL` → `球壳实体=可见` | 模拟器已验证（实体读数） |
| 截图判据（紫色光点像素） | 展开帧 5 555 px（1.10%）、坍缩帧 3 px（0.001%）；房间本身无紫色，差值即光点层 | 模拟器已验证（像素统计，非同一次连拍，见下） |
| 微波背景球的画面观感（橙色花纹画在球上） | **未取到证据**：本轮截图管道中途冻结，同状态连拍 6 帧均值恒 29.55、改状态仍是同一帧（KB C93），只能给实体读数 | `未验证` |
| 真机（任何画面 / 手感 / 摘除时序） | 无设备 | `未验证` |

## 3. 未完成工作

1. **画面取证**（前置：先让截图管道解冻）
   - 判据要的是"橙色 CMB 球 + 只有一颗球"与"坍缩后紫色光点消失"。
   - 解冻手段：重建 Stage（`egress` → `board`）或换机位后再 `shot.py --burst`；
     拿不到就写 `未验证`，不要用单张冻结帧当结论。
2. **BUG-0262 的 HUD 透明画面判据**（上一轮遗留，仍未做）：需要"只切面板、不动光标 / 悬停"的
   调试口 + 纯色底 A/B；没有这组判据前不要对外写"透明已验证"。
3. **真实手柄接线**（上一轮遗留，最高优先）：握持 → `ImmersiveGesture`、扳机 → `clickHud()`。
4. **BUG-0263 回执用词**：区分"无需改动"与"被拒绝（相位不允许）"。
5. **天体球外观**：目前只有纯色，没有条带贴图；若要求"选中天体也看得出条带"，
   需要新的一层素材（既有口径，不在本轮范围）。

## 4. 注意事项

- **摘实体必须"先隐藏、再从自己的父节点摘"**。`removeChild` 传错父节点既不报错也不生效；
  紧接着把字段置 `null` 就把唯一句柄丢了，实体变成永远可见的孤儿。
  新增"某一层不再需要"的分支时，照抄这五处的写法，不要只写 `removeChild`。
- **`setBaseColorTexture` 只能绑不能解绑**。形态差别大的主体（微波背景 vs 天体）必须
  各用一份实体 + 一份材质；在同一材质上"换用途"一定会留下上一层的贴图。
- **不要用 `chart status` 的领域读数代替实体读数判断"画面清没清"**：`光点=0` 只说明
  "这一帧不该画光点"，不说明旧实体已被摘掉。回读 `光点实体=` 才是判据。
- **球壳淡出只有一处口径**：改淡出曲线只动 `ImmersiveShellVisibility`（或它的常量），
  不要在场景 / 渲染层再写一份 `if (radius > …)`。
- **加载阶段的球壳必须保持显示**（`opacityForExpand` 的 0.55 之前恒 1）：否则等待世界生成
  的那一秒画面是空的，看起来像卡死。
- 本轮只改了 `ImmersiveStarMapRig.kt` 与文档；没有新增文件 / 包，索引无新增探针需求。

## 5. 本机环境事实

本轮没有改变构建 / 模拟器 / 端口事实（`DEBUG_COMMAND_PORT = 8766`、
`adb forward tcp:8766 tcp:8766`、`tools/debug/send-command.ps1` 均沿用），`README.md`
第 6 节无需更新。唯一新的实测事实是**截图管道会中途冻结**（KB C93 的又一次实例，
本轮连拍 6 帧均值恒定），已记进 BUG-0264 §5。
