# 修改报告：星图放大后微波背景球壳消失

- 日期：2026-12-04
- 触发：用户反馈「星图放大后，微波背景辐射球壳应该消失隐藏」
- 影响面：设计（沉浸星图显示口径）· 代码（`starmap/immersive` 领域 + adapter）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 显示口径 | 选中微波背景后，无论怎么放大，20 cm 球壳（选中球）始终以 0.92 不透明度画在原处 | 家位不透明 → 放大线性淡出 → 到选中缩放限位（`家位 × 1.10`）**整块不画** | 用户 2026-12-04 反馈 |
| 2 | 显示口径 | 展开过渡里球壳随目标一起长大到 1 m，直到过渡结束才突然消失（一颗大球挡住内部） | 目标放大进度 0.55 起淡出，1.0 时已完全不见；加载阶段（进度 0）仍然显示 | 同上（"放大后应消失"） |
| 3 | 可观测性 | `chart status` 只看得到"壳=不画/半径"，看不到球壳的显隐过程 | 新增 `球壳透明=` 读数；实体行新增 `球壳实体=` / `选中球实体=` 可见性 | 模拟器是唯一验收环境（截图看不到空间层，KB C58） |

## 2. 每条变更的展开

### 2.1 球壳随放大淡出（选中相位）

- **原来的设计**：`ImmersiveChartScene.build` 只在 `container == null && selection == null` 时给出
  `shell`；选中微波背景后球壳由 `ImmersiveSceneSelection` 的"选中球"接手（材质不透明度 0.92），
  与缩放完全解耦 —— 放大多少都不变。
- **新的设计**：
  - 新增纯函数 `ImmersiveShellVisibility.opacityForZoom(homeRadiusM, radiusM)`：
    半径 ≤ 家位 ⇒ 1.0；半径涨到 `家位 × 1.10` ⇒ 0.0，中间线性。
    1.10 是**选中缩放的硬上限**（`boundaryRadiusM × 1.05 = markedStructureRadiusM × 1.1025`），
    所以拉到顶时球壳正好不画。
  - 场景把结果写进 `ImmersiveSceneSelection.ballOpacity`（新增字段），渲染层
    `setOpacity(0.92 × ballOpacity)`；不透明度 ≤ `HIDDEN_EPSILON = 0.06` 时 `showOrHide(false)`。
  - `ImmersiveSceneShell` 也新增 `opacity` 字段（壳态半径固定 = 家位，因此恒为 1；
    保留字段是为了让"放大后隐藏"的口径只有一处）。
- **为什么改**：球壳是**面**，放大到一定程度等于站进它里面；继续画球面只会把内部的雾 /
  光点 / 下一层结构整块挡住。旧桌面沙盘星图本来就是这么做的
  （`StarMapScale.cmbOpacity`：开局 1.0 → 位移或放大 0.5 → 装不进边界 0），
  沉浸星图把同一套档位改成连续淡出。
- **影响**：`ImmersiveChartScene`、`ImmersiveStarMapRig`、`ImmersiveStarMapHost` 的 `chart status`；
  设计文档 `docs/design/immersive-star-map.md` §7.1。
- **没覆盖的**：只有"微波背景"层会淡出；天体 / 星系 / 行星系的选中球是实体模型，放大时保持不透明
  （放大不该让这些模型消失）。

### 2.2 展开过渡里的球壳淡出

- **原来的设计**：展开时 `expandPoseAt()` 让选中半径从 20 cm 长到 1 m，球壳（选中球）跟着长大，
  直到过渡结束整体切到 `EXPANDED` 才消失 —— 最后一段是一颗接近 1 m 的球挡在立方体里。
- **新的设计**：`ImmersiveShellVisibility.opacityForExpand(innerProgress)`：
  目标放大进度 ≤ 0.55 时恒为 1（观众先看到"球被放大"），之后线性淡到 0。
  **加载阶段（`innerProgress = 0`）必须保持显示**，否则等待世界生成的那段时间画面是空的。
- **为什么改**：与 2.1 同一口径；顺带解决"大球挡住下一层世界"的观感问题。
- **影响**：`ImmersiveChartScene.shellBallOpacityOf`。
- **没覆盖的**：淡出结束到过渡完成之间（约 0.1 s）立方体里只有光圈与菜单 ——
  这是"目标世界还没切进来"的固有窗口，没有额外补内容（补内容需要把下层雾 / 光点提前画进来，
  属于加载期可见性设计，本轮不做）。

### 2.3 三个球各用一份实体与材质（2026-12-04 07:xx 补，来自 BUG-0264）

- **原来的设计**：只有两个"球"实体 —— `ImmersiveShell`（壳态）与"选中球"。
  选中球那一份材质在微波背景与天体之间**复用**：选中微波背景时把 Planck 贴图绑上去，
  选中天体时把底色改一下。
- **新的设计**：三个实体、三份材质，按状态互斥显示。

  | 实体 | 何时可见 | 材质 |
  | --- | --- | --- |
  | `ImmersiveShell` | `SHELL` 相位 | Planck 贴图，不透明度 = 1 |
  | `ImmersiveCmbBall` | 选中微波背景且 `ballOpacity` 未到隐藏阈值 | Planck 贴图，底色 0.92 × `ballOpacity` |
  | `ImmersiveSelectionBall` | 选中天体（`CELESTIAL_BODY`） | 纯色（`preview.body.color`），无贴图 |

  两个选中球建件后**立即 `showOrHide(false)`**，可见性只由 `updateSelection` 决定。
- **为什么改**：
  1. `setBaseColorTexture` 只能绑、不能解绑 —— 同一材质先画过微波背景，再画天体时
     Planck 的橙色花纹会**留着**，天体球看起来像一颗小型微波背景球（BUG-0264 §3 根因 B）。
  2. 用户 2026-12-04 截图里"橙色球 + 下层光点同框"，其光点部分另有根因：
     光点实体挂在 `contentRoot`，清空时从 `rigRoot` 摘 ⇒ 摘除静默失败，随后字段置 `null`
     等于丢弃句柄 ⇒ 实体成了永远可见的孤儿（BUG-0264 §3 根因 A）。
- **影响**：`ImmersiveStarMapRig.buildSelectionBall` / `buildCmbBall` / `updateSelection`；
  清层路径统一成「先 `showOrHide(false)` → 从**自己的父节点**摘」（光点 / 外围雾 / 选中雾 /
  星系贴片 / 航线五处）；`chart status` 增 `微波背景球实体=` / `光点实体=` / `贴片实体=`。
- **没覆盖的**：天体球仍只有纯色、没有条带贴图（属既有实现口径）；真机上 `removeChild`
  的时序未验证。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/immersive-star-map.md` | 新增 §7.1「微波背景球壳的显隐」，给出四段档位与唯一实现；同日补「实体口径」表（哪一态画哪个实体、其余必须不可见） |
| `docs/changes/README.md` | 增加本报告一行 |
| `docs/index/files.md` / `modules.md` / `symbols.json` | 新文件 `ImmersiveShellVisibility.kt` + 新对象 3 个函数 |
| `docs/bugs/BUG-0264-cmb-ball-and-dots-coexist.md` | 新建：光点实体摘除失败 + 贴图跨球残留（本报告 §2.3 的来源） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `ImmersiveShellVisibilityTest`（7 例） | 家位 1.0 / 半程 0.5 / 限位 0.0 / 展开 0.55 起淡出 / 退化输入不误隐藏 | 模拟器环境（JVM） |
| JVM `ImmersiveChartSceneTest`（新增 3 例，共 18 例 0 失败） | 壳态 `opacity=1`；选中家位 `ballOpacity=1`、放大后 < 0.5 且 `visible=false`；展开加载阶段 1.0、目标放大过半 < 1.0 | 模拟器环境（JVM） |
| 模拟器 `chart select id cmb` → `chart status` | `球壳透明=1.00`、`选中球实体=可见` | 模拟器已验证 |
| 模拟器 `chart scale 1.05` | `球壳透明=0.50`、`选中球实体=可见`（连续淡出） | 模拟器已验证 |
| 模拟器 `chart scale 1.5`（到限位） | `帧缩放=1.00/1.10`、`球壳透明=0.00`、`选中球实体=隐藏` | 模拟器已验证 |
| 模拟器 `chart expand` 逐 60 ms 轮询 | `1.00 → 0.89 → 0.54 → 0.33`，过渡结束相位 `EXPANDED`、`选中球实体=隐藏` | 模拟器已验证 |
| 模拟器 `chart expand` → `chart squeeze 0.10` | `光点=160 光点实体=可见` → `光点=0 光点实体=未建`（实体被摘掉，旧的"残影"消失） | 模拟器已验证 |
| 模拟器 `chart select id cmb`（§2.3 拆实体后） | `微波背景球实体=可见`、`选中球实体=隐藏`、`球壳实体=隐藏` | 模拟器已验证（实体读数） |
| 画面观感（淡出是否顺滑、是否露出内部） | 截图看不到空间层（KB C58），只能靠读数 + 人工佩戴确认 | 未验证 |
| 微波背景球"橙色花纹画在球上" | 本轮截图管道冻结（KB C93：同状态连拍 6 帧均值恒 29.55），只有实体读数，无画面证据 | 未验证 |

## 5. 未决问题

- 淡出的观感只能靠人工佩戴确认：模拟器截图不合成空间层（KB C58），
  本轮的判据全部是 `chart status` 的数值与实体可见性。
- 选中缩放的限位（1.10 倍）决定了"淡出要多快"。如果负责人觉得放大期间球壳消失得太早，
  可把 `ZOOM_HIDDEN_RATIO` 调大（不需要改场景装配）；反过来调小会让淡出更晚、更突然。
- 真实手柄捏合、真机 GPU 下的半透明混合仍未验证。
- 截图管道冻结（KB C93）让"球的画面观感"与"光点消失的视觉证据"都拿不到；
  下一轮要取证需先重建 Stage（`egress` / `board`）或换机位。
