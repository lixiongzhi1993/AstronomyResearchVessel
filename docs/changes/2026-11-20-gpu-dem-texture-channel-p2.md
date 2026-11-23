# 修改报告：DEM 贴图通道进材质（ADR-0024 · P2）与验收口径分档

- 日期：2026-11-20
- 触发：实施 ADR-0024 方案 C 的 P2（DEM 贴图通道），过程中撞到两个平台坑并改了验收判据
- 影响面：设计（验收口径）· 代码（`surface/adapter`、`surface/probe`、`content`、`debug/command`）· 资源（`editor-asset` 节点图）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（验收口径） | 「`surface gpu debug N` 出图 = DEM 通道验收通过」 | 分两档：`debug 20` 只证明**物理 uv** 这条链取到了图；`debug 22` 证明**整张图与朝向**都对。低空真实地形的形状**不算验收**，要等 P3 | 96 m 足迹对应一个纹素 19.5 km，`debug 20` 必然一片均匀灰（实测 80–85） |
| 2 | 新增调试档 | `surface gpu debug` 上限 19 | 上限 22：`20` = 物理 uv 灰度、`21` = `r*0.5`（传递函数标定）、`22` = object 空间 uv 全图预览 | 见 2.1 |
| 3 | 新增资产通道 | 材质里只有 `ProbeImage` 一张探针图 | 两份材质各多两个 `ND_image_color3`：`DemElevationImage`（物理 uv）、`DemMapPreview`（object 空间 uv）；`CustomFunction` 输出端口顺延到 `outputs:Default_37` | ADR-0024 §12 |
| 4 | 新增运行时绑定 | 材质参数只有「未接线输入」 | `applyParameters` 额外绑 `DemElevationImage_file` / `DemMapPreview_file`，贴图由 `EarthDemTexture` 单例解码缓存 | KB 06 §4.0.10 / §4.0.14 |
| 5 | 平台约束（新事实） | 贴图地址模式照 USD 习惯写 `"wrap"` | 必须写 `periodic`（词表只有 `constant/clamp/periodic/mirror`）；写 `wrap` 会静默丢整份材质 | KB 06 §4.0.14、BUG-0155 |
| 6 | 适配层约束（新事实） | 适配层持有 `content` 引用即可 | `SpatialView` 重组会换新 `content` 实例，必须在 `attach` 时 `rebindContent` | KB 06 §4.0.15 |

## 2. 每条变更的展开

### 2.1 验收口径分两档（`debug 20` / `debug 22`）

- **原来的设计**：ADR-0024 §11 只用一档 `debug 19` 验 UV 链（窗内整窗纯绿），把「取样值」与「取样位置」放在同一帧判。P2 计划沿用这个思路，用一档 `debug 20` 输出采样灰度即可判定 DEM 通道。
- **新的设计**：
  - `debug 20`：在**物理射线 uv** 处采样 DEM，输出 `r` 灰度。用途 = 证明"材质里这张图确实被这张 uv 取到了"。
  - `debug 21`：输出 `r * 0.5`。用途 = 反解材质出口的线性→sRGB 传递（KB 06 §4.0.11），为 P3 的「归一化高度 → 米」标定系数。
  - `debug 22`：用 object 空间位置现造 uv（`u = x + 0.5`、`v = 0.5 − y`），把整张等距柱状图铺满窗面。用途 = 判"图本身、连续性、南北朝向"。
- **为什么改**：2048×1024 的图在赤道一个纹素约 **19.5 km**，而 `preset near` 的窗面足迹只有 **96 m** ⇒ 整扇窗落在同一两个纹素里，`debug 20` 只能是一片均匀灰（实测 80–85）。用这一档去判"大陆形状"必然得出"贴图没接上"的错误结论；反过来，只用 `debug 22` 又不能证明物理 uv 那条链通。两档各判一件事，缺一不可。
- **影响**：`PlanetSurfaceGpuProbe` 的档位文档、`DebugCommandParser` 的帮助与错误文案、`PlanetSurfaceShaderParityTest` 的分支断言。既有 `debug 0..19` 行为不变。
- **没覆盖的**：`debug 22` 只画 uv 映射结果，**不验证**「这个 uv 与真实经纬度一致」——那仍由 `debug 19`（节点图 uv vs GLSL uv 逐像素对拍）承担，且 P2 本轮没有重跑 `debug 19`（节点图 uv 段未改）。

### 2.2 `wrap` 与 `content` 重绑：两条新平台事实

- **原来的设计**：KB 06 只记了「`constant` 节点会让整份材质静默降级」一条（§4.0.12）；适配层也没写过 content 会换实例。
- **新的设计**：两条都进 KB（§4.0.14 / §4.0.15），并各自加锁 —— 前者是 `PlanetSurfaceShaderParityTest` 断言 `.usda` 不含 `"wrap"`，后者是 `PlanetSurfaceShaderSurface.rebindContent` 这一条固定路径。
- **为什么改**：本轮两次都表现为"日志全正常、画面不对"，其中一次（`wrap`）连日志都没有 —— 平台静默失败必须写进共享知识库，否则下一轮还会重猜。
- **影响**：BUG-0155 从"1 次"改成"2 次（两个触发器、同一失败形态）"，并补了第 2 条复现历史与"上次为何没拦住"。
- **没覆盖的**：真机上 `wrap` 是否同样静默、`content` 是否同样换实例，均**未验证**。

### 2.3 P3 前置标定：传递函数已定，但法线补不进去

- **原来的判断**：ADR-0024 §12.5 把 P3 描述成"三件事"（反解成米 / 放开 `supportsGpuPath` / 注入贴图），
  隐含假设"DEM 一旦可用，整条高度场就能换成 DEM"。
- **新的结论**：
  1. 反解公式**已实测确定**：`g01 = sRGB_encode(probeDemColor.r)`，`demM = −11 500 + 21 000 · g01`
     （斜坡标定：屏幕 0/64/128/191/248 ↔ u 0/0.25/0.5/0.75/1.0；`r × 0.5` 实测 92.0，线性空间预测 92.4）。
  2. **法线拿不到邻域值**：`psNormalAt` 要在东/西/南/北偏移方向各求一次高程，而 DEM 只在当前片元的 uv 上采过一次。
     P3 因此分成三案（N1 加 4 次邻域采样 / N2 DEM 只管高程、法线仍程序化 / N3 DEM + 细节、法线只由细节求），
     见 [ADR-0024 §13](../architecture/ADR-0024-gpu-dem-texture-channel.md)。
- **为什么重要**：N2 会画出"轮廓是真实海岸线、明暗是另一套地形"的画面；N3 在 96 m 足迹下能蒙混（DEM 纹素 19.5 km），
  但 10 km 以上足迹会明显发平。这不是实现细节，是要拍板的取舍。
- **影响**：P3 从"三件小事"变成"一次节点图扩容（+4 贴图节点 / +4 端口）或一次观感妥协"。
- **没覆盖的**：N1 的 4 次额外采样在 87 m 以下的 T3 段会不会与顶点几何打架，未验。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`architecture/ADR-0024-gpu-dem-texture-channel.md`](../architecture/ADR-0024-gpu-dem-texture-channel.md) | 新增 §12（P2 结果、读数、两个坑、对 P3 的三件事） |
| [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | 新增 §4.0.14（地址模式词表 / 贴图参数在 `samplerParameters` / 一片元两张图）、§4.0.15（`SpatialViewContent` 换实例）；把误重号的「逐像素求值」条目改为 §4.0.13 |
| [`knowledge-base/CHANGELOG.md`](../knowledge-base/CHANGELOG.md) | 追加 §4.0.14 / §4.0.15 两行与去重说明 |
| [`bugs/BUG-0155`](../bugs/BUG-0155-material-graph-constant-node-drops-params.md) | 复现次数 1 → 2；新增 §3.2（`wrap` 触发器）、§3.3（sampler 参数不在 uniform 段）；补修复项、验证、教训、复现历史 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 / 索引表两行的关键词、次数、锁、最近验证 |
| [`requirements/index.md`](../requirements/index.md) | ADR-0024 那条的状态从「P1–P3 未做」改为「P2 已完成、P3 未做」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `list_params.py`（重打包后） | 两份材质各 **86** 个 uniform 键；`samplerParameters` 含 `DemElevationImage_file` / `DemMapPreview_file` | `模拟器已验证` |
| logcat（`relief earth-dem` + `land` 系列） | `DEM 贴图已建件 2048×1024`、两张贴图各一条「已绑」，无 `NO_ENTRY` | `模拟器已验证` |
| `debug 22` 截图 + 32 档亮度直方图 | 32 档全部占用、跨度 0–192；南北亮度轮廓与 `height_2048.png` 正相关 ⇒ 朝向正确 | `模拟器已验证` |
| `debug 20` 截图 | 窗区一片均匀灰（80–85），与"整窗落在一两个纹素"的推算一致 | `模拟器已验证` |
| `:app:testDebugUnitTest` | 全绿（含 `wrap` 禁用断言、三档分支断言、端口/节点断言） | `模拟器已验证`（JVM） |
| `DEBUG_DEM_RAMP` 斜坡标定（`debug 22` + `debug 21`） | 屏幕 7.0 / 79.4 / 128.0 / 188.0 / 248.0 ↔ u 0/0.25/0.5/0.75/1.0；减半档实测 **92.0** ⇒ 线性空间（预测 92.4） | `模拟器已验证` |
| 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **P3 未做**（本报告不改产品行为）：`supportsGpuPath` 仍排除 `usesRealElevation`，BUG-0154 仍未修好。
2. ~~「归一化高度 → 米」的系数未标定~~ → **已标定**（`r = sRGB_to_linear(g/255)`，见 §2.3 与 [ADR-0024 §13](../architecture/ADR-0024-gpu-dem-texture-channel.md)）。
   新的未决是**法线走哪一案**（N1 / N2 / N3），需要拍板。
3. **反照率贴图通道没做**：本轮只打通 DEM；反照率要另起 bundle 回合。
4. **`debug 22` 的 `v = 0.5 − y` 只按"南北亮度轮廓正相关"验过朝向**，没有逐纹素对拍源图。
5. `DEBUG_DEM_RAMP` 这枚标定开关保留在 `DebugSwitches.kt`（默认 `false`），以后换贴图格式时可直接复测传递函数。
