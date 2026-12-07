# 修改报告：贝母材质补上真薄膜干涉（KHR_materials_iridescence）

> **⚠️ 已推翻（2026-12-06 同日）**：用户的最终口径是「透明 + 光线折射」，见
> [`2026-12-06-crystal-refraction-instruments.md`](2026-12-06-crystal-refraction-instruments.md)。
> 本文的 nacre 调参（`build_nacre_instruments.py`、`nacre_*_v2.glb`）已随用户改口下线；
> 其中「`KHR_materials_iridescence` 引擎与 three.js 都支持」这条**平台事实仍然有效**，
> 现行水晶材质仍保留一层轻微薄膜干涉（`iridescenceFactor 0.35`）。

- 日期：2026-12-06
- 触发：用户选择「做真干涉（转头颜色流动）：先查 `KHR_materials_iridescence` 支持」
- 影响面：设计（材质）· 代码（`tools/asset/build_nacre_instruments.py`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 晕彩只有"按法线分带"的**静态**烘制近似；当时记录"glTF 标准 PBR 做不到角度相关色相，平台支持未验证" | GLB 里额外补 **`KHR_materials_iridescence`**（可选扩展）：转头时镜面反射带随视角变化的干涉色；烘制晕彩带保留为兜底 | 用户本轮选择做真干涉 |
| 2 | 平台事实 | `docs/knowledge-base` 与 SDK 语料里**都没有**这个扩展的记录 | 模拟器引擎二进制 `libspatial.engine.so`（6.2.8）里能找到 glTF 导入器对这一扩展的登记与全部字段名 | 二进制扫描，见 §2.1 |
| 3 | 代码 | `mesh.export()` 之后直接结束 | 新增 `add_iridescence()`：重写 GLB 的 JSON chunk，补扩展；**只写 `extensionsUsed`，不写 `extensionsRequired`** | glTF 规范：可选扩展可被忽略 |

## 2. 每条变更的展开

### 2.1 平台支持怎么查、查到了什么

- **查法**：模拟器（`emulator-5554`）正在跑，`adb pull /system/lib64/libspatial.engine.so`
  → 60 650 624 字节 → 在二进制里按字节搜扩展名与字段名。
- **结果**（命中即列出，括号内是出现次数）：

  | 串 | 次数 | 说明 |
  | --- | --- | --- |
  | `KHR_materials` | 15 | 扩展名共有 15 处 |
  | `iridescence` | 7 | |
  | `KHR_materials_iridescence` | 2 | 导入器的扩展登记串 |
  | `iridescenceFactor` / `iridescenceIor` / `iridescenceThicknessMaximum` / `iridescenceTexture` / `iridescenceThicknessTexture` | 各有命中 | 这些是 glTF 扩展的**字段名**，只有真去解析才会出现在二进制里 |
  | `KHR_materials_clearcoat` / `_specular` / `_ior` / `_volume` / `_unlit` / `_pbrSpecularGlossiness` / `_variants` | 各有命中 | 同一套 glTF 导入器的扩展表 |
  | `KHR_texture_transform` / `KHR_texture_basisu` / `KHR_draco` | 各有命中 | 同上 |

- **结论**：引擎的 glTF 导入器**认识** `KHR_materials_iridescence`。
- **不能从这个结论推出什么**：没验证"实际出画后的观感"，也没验证 Kotlin 侧 `Entity.load`
  是否走同一个导入器分支（合理推断是，但没实测）。所以设备档仍记 `未验证`。
- **项目知识库没有这条**：`docs/knowledge-base/**` 与 `docs/pico-cli-corpus/**` 全文搜
  `iridescence / clearcoat / KHR_materials` 都是 0 命中 ⇒ 这是一条新平台事实，
  待设备出画后再回写 `docs/knowledge-base/pico-emulator/06-api-surface.md`（本轮不回写，
  因为只有二进制证据、没有画面证据）。

### 2.2 为什么"可选"而不是"必需"

- 写进 `extensionsUsed`、**不写** `extensionsRequired`：不支持该扩展的加载器按规范忽略它，
  资产照常加载。
- 兜底链条：真干涉（支持的加载器）→ 烘进贴图的 12 格晕彩带（所有加载器）→ 象牙白底（两者都没有）。
  任何一环缺失都不会变黑、不会丢材质。
- **为什么不删掉烘制晕彩**：一是兜底；二是真干涉只作用于**镜面**反射，
  漫反射区仍需底色；三是 three.js 与 Filament 对同一组参数的解读不完全一致，
  烘制的底能让两边都不至于面目全非。

### 2.3 参数

| 字段 | 值 | 依据 |
| --- | --- | --- |
| `iridescenceFactor` | 1.0 | 满强度；半强度时色相读不出来 |
| `iridescenceIor` | 1.32 | 蛋白质 / 碳酸钙层叠结构的等效折射率，接近水的 1.33 |
| 膜厚 | 180–520 nm | 覆盖可见光一个完整干涉周期；<150 nm 只出淡紫，>600 nm 进入高阶、高光发脏 |
| 厚度贴图 | **无** | 厚度全场一致 ⇒ 转头时整件一起变色；真实贝壳是分片不同厚度，要更花再加 `iridescenceThicknessTexture`（未做） |

### 2.4 实现的坑

- GLB 是"12 字节头 + 若干 chunk"，改 JSON 必须**重算总长**，且 JSON / BIN 两个 chunk
  都要 4 字节对齐（JSON 用空格补齐，BIN 用 `\0`）。
- 不能只改材质而漏掉 `extensionsUsed`：glTF 校验器与 three.js 都会按 `extensionsUsed`
  决定是否走扩展分支。
- 复跑必须幂等：函数先查 `extensionsUsed` 里有没有，避免重复构建时数组里堆两份。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `tools/asset/build_nacre_instruments.py` 文件头 | 材质说明加第 4 条"真薄膜干涉"、平台支持证据、诚实边界；`retint_to_nacre` 的注释改成"烘制层是底、扩展是面" |
| `docs/changes/2026-12-06-nacre-instruments-material.md` §5 | 未决问题 1（要不要做真干涉）改为已做，并指向本报告 |
| `docs/changes/README.md` | 本报告加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 引擎二进制扫描（`libspatial.engine.so` 6.2.8） | 导入器认识 `KHR_materials_iridescence` 及其字段 | 模拟器已验证（静态证据，非画面） |
| GLB 读回 | `extensionsUsed = ["KHR_materials_iridescence"]`、`extensionsRequired` 缺失、材质带完整参数；总长校验通过 | 离线工具已验证 |
| 模型查看器（three.js r160，支持该扩展） | 材质类型从 `MeshStandardMaterial` 变 `MeshPhysicalMaterial`，`iridescence=1 / ior=1.32 / thicknessRange=[180,520]`；A/B 关闭扩展后琴体平均色 `[199.2, 202.2, 200.7] → [211.8, 215.5, 217.7]`、平均彩度 `8.5 → 7.2`，画面呈淡粉紫光泽 | 桌面查看器已验证 |
| 模拟器 / 真机出画 | 资产未接进工程，未渲染 | 未验证 |

## 5. 未决问题

1. **设备出画**：接进工程后必须在模拟器里看一眼，确认引擎不只"认识"扩展、而是真的渲出来。
   若被忽略，画面应自动退回烘制晕彩（这就是不写 `extensionsRequired` 的原因）。
2. **干涉强度**：PBR 里薄膜干涉只调镜面，介质 `F0=0.04` ⇒ 效果集中在高光。若设备上觉得"不够彩虹"，
   优先加 IBL 环境光；不要为了彩虹去调高金属度（会丢白底）。
3. **厚度贴图**：要做"分片不同厚度"的斑驳感，需要再烘一张 `iridescenceThicknessTexture`，
   本轮没做。
4. **知识库回写**：等设备出画后，把"引擎支持 KHR_materials_iridescence + 实际观感"按
   `shared-knowledge-base` 写进 `docs/knowledge-base/pico-emulator/06-api-surface.md`。
