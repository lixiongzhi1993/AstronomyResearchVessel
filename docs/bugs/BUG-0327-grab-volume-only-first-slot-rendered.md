# BUG-0327：抓握体积层同时点亮两个部位时只画得出第一块

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（自查发现） |
| 影响模块 | `interaction`（`adapter/GrabVolumeRig`） |
| 回归锁 | 无 JVM 锁（平台 ECS 资源生命周期）；复测判据见 §6 |
| 相关文档 | `docs/changes/2026-12-09-grab-volume-overlay.md`；BUG-0112 / BUG-0114 / BUG-0115 同机制 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `抓握体积层：建实例失败` | logcat warning，每帧重复 |
| `closed MeshResource` | `You can't construct ModelComponent with a closed MeshResource` |
| `实例=1` | `grab volume status` 里实例数永远停在 1 |
| `显示=2 个部位 实例=1` | 缓存里有两块壳，但实际只建出一个实例 |
| `grab volume on` 看不到色块 | 第二块起完全不画（第一块仍可见） |

**可观察的行为**：

- 打开 `grab volume on`，同时让两个部位进入判定范围（例：手按在平板上、锚点模型在旁边），
  `grab volume status` 打印 `显示=2 个部位 实例=1`，画面上只有一块半透明体。
- logcat 每帧刷一条 `抓握体积层：建实例失败 -> You can't construct ModelComponent with a closed MeshResource`。

**不成立的行为**：

- 不是判定问题：`显示=2` 说明缓存与命中都对，缺的是渲染实例。
- 不是颜色/透明度问题：单部位时同一套材质能正常出图。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，Pico(AVD) - 16） |
| 前置 | 进 Stage；`grab volume on`；两个部位同时 `insideReach`（平板 + 锚点模型） |
| 步骤 | 1. `tablet show` 2. `nav anchor place 0.85` 3. 调试手放到两者之间握拳 4. `grab volume status` |
| 触发概率 | 必现（第二个实例一定建不出来） |

## 3. 根因

**一句话**：三份单位网格（盒 / 球 / 圆柱）是**多个实体共用**的，却没 `toGlobal()`，
平台在第一个 `ModelEntity` 接管后就把这份 `MeshResource` 关掉，第二块壳建实体直接抛
`closed MeshResource`。

- 根因 A（`interaction/adapter/GrabVolumeRig.kt` → `UnitMeshes.create`）：
  `MeshResource.createBox/createSphere/createCylinder` 返回的是**用户资源**（引用计数归第一个使用者）。
  `GrabVolumeRig` 把同一份 `box` 交给 slot0、把同一份 `sphere` 交给 slot1，
  第二次 `ModelEntity(mesh = …)` 就撞 closed。
- 失败被 `runCatching` 吞成一条 warning（设计上是"没有体积层也能继续抓握"），
  所以不会崩、也不会重试，只是**默默少画**。

**为什么以前没发现**：这个层是当天新写的调试特性，第一次点亮只有一个部位（平板），
单实例场景下共用资源恰好没问题。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 三份单位网格建成后立刻 `toGlobal()` | `interaction/adapter/GrabVolumeRig.kt` → `UnitMeshes.globalize` |
| 2 | `UnitMeshes` 改成进程级单例 `shared()`，关层 / 换场景不再重建、不再 close | 同上 → `UnitMeshes.instance` / `shared()` |
| 3 | `GrabVolumeRig.close()` 不再释放单位网格（只清实例池） | 同上 → `close()` |
| 4 | 材质 `setDepthTest(false)`：壳与模型几乎同面，开深度测试时正面会把整块壳吃掉 | 同上 → `newSlot` |

**不变式**：

> 任意 N 个部位同时点亮时，`grab volume status` 的 `实例` 数必须等于所有图元段数之和，
> 且 logcat 不得出现 `抓握体积层：建实例失败` / `closed MeshResource`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志 | 修复后 `已挂上（复用进程级单位盒/球/圆柱）`，无 `closed MeshResource` | `模拟器已验证` |
| 读数 | 平板 + 锚点同时点亮：`显示=2 个部位 实例=2` | `模拟器已验证` |
| 像素 A/B | `grab volume off` vs `on` 单帧求差：绿块均值 RGB (119,214,118)、黄块 (246,226,111) | `模拟器已验证` |

**未验证的部分**：

- 舷窗外框（复合壳 4 段）一次点亮 4 个 slot 的实拍（未摆位取证）。
- 真机（`未验证`）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.architecture.*"
```

人工 / 日志判据：

- `adb logcat -d -s SpaceTraveler | Select-String "抓握体积层"` → 不得出现 `建实例失败`。
- `grab volume on` + 两个部位同时命中 → `grab volume status` 的 `实例` 等于图元段数之和。

## 7. 踩坑教训

1. **平台共享资源必须 `toGlobal()`**：项目里 BUG-0112 / 0114 / 0115 都是同一条，
   这次是第三次踩在"新写的小功能"上 —— 只要同一份 `MeshResource` / `TextureResource`
   会被第二个实体或第二份材质用到，就必须转全局。
2. **`runCatching` + warning 会把资源生命周期错误伪装成"没这个功能"**：
   画不出来不崩，只能靠 status 的 `实例` 数才看得出。
3. 深度测试关掉是这次调试层的正确取舍：壳就是"包住模型的一层皮"，与模型共面时
   开深度测试等于整块被模型赢掉；先让用户看见区域，位置关系由读数（`明细` 里的中心与半尺寸）对账。

**如果只能留一句**：多实例共用的平台资源，创建后第一件事是 `toGlobal()`。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 模拟器 | `grab volume on` + 两个部位同时命中 | —（首次） | — |

## 9. 未决 / 边界

- 舷窗外框 4 段复合壳的多 slot 实拍未做。
- 真机上 `SHELL_GLB_RENDER_SCALE`（GLB 是否同样被平台放大 2 倍）未核实；
  若真机不放大，平板金属壳会只有面板的一半大 —— 与抓握壳的尺寸口径会不一致，
  需真机 `grab volume on` 看壳与模型的包围关系后决定。
