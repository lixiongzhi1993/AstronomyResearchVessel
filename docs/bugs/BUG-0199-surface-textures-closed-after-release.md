# BUG-0199：地表 DEM / 反照率贴图被平台关闭，整段降落退化成占位图（23 548 行绑定失败）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25（**已修复并复测**：`toGlobal()` + `valid` 校验 + 绑定退避） |
| 状态 | **已修复 · 模拟器已验证** |
| 复现次数 | **1**（2026-11-25 端到端演示：地球 + 火星两段降落各命中一次） |
| 影响模块 | `surface`（`PlanetSurfaceShaderSurface` / `EarthDemTexture` / `EarthAlbedoTexture`） |
| 回归锁 | 无 JVM 锁（平台资源生命周期）；判据 = `rg "closed TextureResource"` 为 0 且 `DEM 贴图已绑` 出现；见 §6 |
| 相关文档 | [BUG-0115](BUG-0115-process-shared-textures-not-globalized.md)（同一机制的另一批资源）· [BUG-0084](BUG-0084-sky-texture-closed-then-resupplied.md) · [BUG-0154](BUG-0154-low-altitude-window-shows-sky-only.md)（DEM 通道本身） |

## 1. 现象

> **关键词**：`closed TextureResource` / `You can't setTextureParameter-DemElevationImage_file` /
> `SURFACE-GPU: DEM 贴图绑定失败` / `反照率贴图绑定失败` / `继续用占位图` / `8 条灰带`

**可观察的行为**（模拟器 `emulator-5554`，2026-11-25 23:17–23:26）：

- 进入地球表面带后，每一帧对**七个**贴图端口各绑一次，全部抛
  `IllegalArgumentException: You can't setTextureParameter-<name> with a closed TextureResource`：
  `DemElevationImage_file`、`DemMapPreview_file`、`DemNorth/South/East/WestImage_file`、`AlbedoImage_file`；
- 本次会话窗口内 **7 × 3 364 = 23 548 行**失败，**零次成功**（没有任何 `DEM 贴图已绑` /
  `反照率贴图已绑` / `四向邻域贴图已绑`）；
- 首行 23:17:15.940（地球 `SURFACE-GPU` 建件前后），末行 23:26:39.604（火星表面带），
  跨地球 + 火星两段；频率约 6 次/s；
- 失败后代码按设计"继续用占位图"，所以**窗面照常出图**，但片元采样的是 `.usda` 里的
  8 条灰带占位图 —— 也就是"地形有形状、底色与高程细节不是地球/火星的"。

**不成立的行为**（排除误解）：

- 不是 DEM 资产缺失：同一进程早前建过贴图（`EARTH-DEM-TEX: DEM 贴图已建件` 不在本窗口，
  说明贴图在 logcat 开始前就已创建），异常是"资源已关闭"，不是"解码失败"；
- 不是参数名写错：异常里打出的就是 `.usda` 里存在的端口名；
- 不是材质没建：同一帧其它标量/向量参数写入正常（没有 `setParameter(...Vector3) 失败`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（宿主 GPU，Vulkan） |
| 前置 | 同一进程内**先**进过一次地表带（贴图被某次建件/换级绑定过并随实体/材质释放），**再**进地球/火星表面带 |
| 步骤 | 1. 启动 app，进一次地表带（任意行星，让 DEM 贴图被创建并被材质持有）；<br>2. 退出该表面带 / 让窗面材质重建；<br>3. `route start LAND\|地球\|0.0\|25.0`，进入 `SURFACE-GPU` 建件 |
| 触发概率 | 本进程内必现（本次是"上一个会话已用过地表带"的进程直接续用） |

## 3. 根因

**一句话**：`EarthDemTexture` / `EarthAlbedoTexture` 把 `TextureResource.create(...)` 的产物
**按进程缓存**，却没有 `toGlobal()`；平台认为它的最后一个持有者（上一件窗面材质 / 实体）已释放，
就把资源关掉，而缓存仍返回这个已关闭的句柄 —— 之后每一次 `setTextureParameter` 都失败。

- 位置 1：`surface/adapter/EarthDemTexture.kt` `texture()`：`TextureResource.create(flipped)`
  后直接 `texture = it`，**全文件没有 `toGlobal()`**；
- 位置 2：`surface/adapter/EarthAlbedoTexture.kt` 同一写法；
- 位置 3：`surface/adapter/PlanetSurfaceShaderSurface.kt` 的绑定段（约 846–916 行）
  只在成功后置 `demElevationBound = true`；失败时**每帧重试并每帧打一行 `Log.w`**，
  于是同一根因被放大成 23 548 行日志。

**为什么以前没发现**：此前每次取证都是"冷启 → 直接进地表带"，贴图第一次被创建、第一次绑定
就成功（那时还没有旧持有者被释放）。本次是**同一个进程跨了两段地表带**（地球 → 火星），
第一段结束时资源被平台回收，第二段开始就全部命中 closed。

**与 BUG-0115 的关系**：同一类机制（进程级缓存 + 未 `toGlobal()`），那条修的是 HUD / 天体贴图 /
深空图集等六份资源，**没有覆盖地表 DEM / 反照率这七张**。

## 4. 修复（2026-11-25 已实施）

两条都做了，对应本节原来的两条口径：

1. **资源生命周期**：`EarthDemTexture` / `EarthAlbedoTexture` 里 `TextureResource.create(...)`
   之后立刻 `runCatching { created.toGlobal() }`；命中缓存时先判 `cached.valid`，
   不 valid 就 `close()` + 清缓存 + 重建（不拿旧句柄硬试）。
2. **失败路径不许每帧刷**：`PlanetSurfaceShaderSurface` 新增
   `needsSurfaceTextureBinding()` / `bindSurfaceTextures(...)`：
   - 绑定前判 `demTexture.valid` / `albedoTexture.valid`，不 valid 直接按"未绑定"处理；
   - 失败按 `TEXTURE_BIND_RETRY_INTERVAL_NANOS = 2 s` 退避重试；
   - `textureBindFailureReported` 去重，首因只打一行；
   - `close()` 里清掉已绑定标记，重建窗面后会重新绑。

**不变式（修好后必须成立）**：

> 同一进程内第二次、第三次进入地表带时，`DEM 贴图已绑` 仍然出现一次，
> 且日志中 `closed TextureResource` 出现次数为 **0**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志（地球 23:17–23:22、火星 23:24–23:26） | 7 个端口 × 3 364 次失败、0 次成功；异常文本明确 `closed TextureResource` | `模拟器已验证` |
| 画面后果 | 按代码路径推断为"占位图（8 条灰带）"，**本轮未抽帧核对**（视频已录，待负责人看） | `未验证` |
| **修复后（2026-11-26 00:12，同一进程先地球后火星）** | 火星降落段 `SURFACE-GPU: DEM 贴图已绑 -> DemElevationImage_file` / `DEM 预览贴图已绑` / `DEM 四向邻域贴图已绑` / `反照率贴图已绑 -> AlbedoImage_file` 全部出现；全量日志 `rg "closed TextureResource\\|setTextureParameter"` = **0 行**；`实体没有变换组件，摆位被跳过` 只剩 1 行（去重生效） | `模拟器已验证` |
| **修复后（2026-11-26 00:33–00:37，第二次进地表带：地球起飞 → 火星降落）** | 同样 4 条 `已绑` 齐全、错误 0 行；航线 `FINISHED 跳过=0 DOCKED` | `模拟器已验证` |
| 真机 | 无设备可接 | `未验证` |

## 6. 复测清单（每次编译后）

日志判据（`adb logcat -s SpaceTraveler`）：

1. 连续两次进入地表带，第二次必须出现 `SURFACE-GPU: DEM 贴图已绑` 与 `反照率贴图已绑`；
2. 全量日志 `rg "closed TextureResource"` 为 **0 行**；
3. `rg "DEM 贴图绑定失败"` 为 0 行（失败一次也不允许出现第二次）；
4. 画面判据（人眼 / `debug 20`、`debug 22`）：整幅 DEM 有海陆分布，不是 8 条等宽灰带。

## 7. 踩坑教训

1. **"进程级缓存"和"进程级资源"是两件事**：只把引用存进 `object` 不会延长平台资源的寿命，
   必须 `toGlobal()`。
2. **冷启取证会掩盖生命周期 bug**：这条只有在"同一进程第二次进同一段"才出现，
   以后端到端演示必须**跨两段**跑（本次正好是地球 + 火星）。
3. **失败日志要退避**：一个每帧重试的绑定失败，会把环形缓冲冲掉，把真正的首因埋掉。

**如果只能留一句**：凡是打算缓存到进程结束的 `TextureResource`，创建后第一件事就是 `toGlobal()`。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | 同进程先过一段地表带，再进地球 / 火星表面带 | BUG-0115 只修了 HUD / 天体 / 深空六份资源，没有审计 `surface` 的 DEM / 反照率七张；历次取证都是冷启首进 | 首次出现"零成功绑定"（不是偶发失败），并在地球、火星两段连续复现 |
| 2 | 2026-11-26 | 模拟器 | 修复后同一形态（地球 → 火星 → 再回地球起航线） | — | **未复现**：两段降落共 8 条 `已绑`、`closed TextureResource` 0 行 |
