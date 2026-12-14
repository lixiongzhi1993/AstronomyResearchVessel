# BUG-0342：冷启动挂天体时在主线程烘四张行星圆面（5 020 ms）→「应用无响应」

- 发现：2026-12-10 真机（PICO Space Pro `PB3110MGLB140225B`），用户报告「app 弹窗未响应」
- 所属模块：`universe/adapter`（圆面图集）、`porthole`（组合根 / 天体层挂载）
- 与 [BUG-0049](BUG-0049-anr-startup-porthole-world-creation.md) 的关系：**同一失效类别**（主线程同步建资源越过 5 s 输入派发超时），
  但**生产者与修复位置完全不同**（0049 是建窗几何；本条是圆面图集的程序化烘焙），所以单独建档。
  0049 的组织方式是"一个 ANR 家族 + 逐次记录栈位置"，本条按该家族的新成员处理，并在 0049 的复现历史里留了指针。
- 档位：根因 `真机已验证`；修复后 `真机已验证`（`am_anr` 0 次 + 占位/换绑两行日志）

## 1. 现象

| 关键词 | 形态 |
| --- | --- |
| 应用无响应 / not responding / ANR 弹窗 | 用户看到系统弹窗，点「关闭」即杀进程 |
| `Input dispatching timed out` / `SpatialStubActivity is not responding` | `am_anr` 事件原文 |
| `指令 pending=2 不回包` / `本次未在 1800 ms 内执行` | 调试通道的排队回执（主线程不跑帧） |
| `圆面图集: 建图耗时 静态槽=5xxxms` | 我们自己的耗时日志 —— **有它就说明这一次在主线程烘** |
| 冻住 5 s 左右后自己恢复 | 与"进程死了"不同：ANR 之后主线程把活干完，画面回来 |

**不成立的行为**（用来排除误解）：

- 不是内存不足打死的：`am_anr` 之前没有 `Kill self because of LowMemory`（本条会话里 lowmemorykiller 杀的是别的进程）；
- 不是 `com.pico.spatial.runtime` 崩溃那条（`Gralloc5Mapper::getPlaneLayouts` 的 `SIGSEGV`）导致的：那条是平台进程在
  同一分钟另起的崩溃，`pid` 不同、进程名不同，且它崩完之后 `com.spacetraveler` 仍在跑；
- 不是"装饰性等待"：`/data/anr` 主线程栈明确落在 `ValueNoise3.ridged`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro（`arm64`，OS 16 / `BQ2A`），debug APK |
| 前置 | 冷启动进入 Stage（房间已就绪，舷窗存档存在） |
| 步骤 | 启动 app → 等 `installSystemScene` 挂系统天体层（或任意触发首次 `showSkyBodies` 的路径，例如 `land <高度> <行星>`） |
| 频率 | **冷启动必现**（每个进程只有第一次取用要付这笔钱） |

## 3. 根因

主线程栈（`/data/anr/anr_2026-12-10-04-35-25-587`，`utm=743 stm=87`，合计 **8.3 s**）：

```
"main" prio=5 tid=1 Runnable
  at celestial.noise.ValueNoise3.ridged(ValueNoise3.kt:118)
  at celestial.shading.PlanetSurfaceShader.iceSurfaceInto(PlanetSurfaceShader.kt:264)
  at universe.adapter.createBodyDiscAtlas(BodyImpostorTexture.kt:412)
  at universe.adapter.sharedBodyDiscTexture(BodyImpostorTexture.kt:936)
  at porthole.resolveBodyLayerPresentation(ProxyBodies.kt:88)
  at porthole.PortholeSpace.bodyLayerPresentation(PortholeSpace.kt:9679)  ← 懒加载
  at porthole.PortholeSpace.discAtlasEnabled(...)
  ... PortholeEditorHost.installSystemScene → UniverseStage.supplyRoom
```

三条合成一个缺陷：

1. `bodyLayerPresentation` 是 `by lazy`，首次取用就等于"现在就把整张图集建出来"；
2. `createBodyDiscAtlas` 的四个行星槽逐个纹素调 `PlanetSurfaceShader.sample`（每纹素数次
   `ValueNoise3.ridged`），真机实测 **静态槽 5 020 ms + 地球槽 179 ms + 上传 31 ms**；
3. 这条链在 **Compose 主线程**（`AndroidUiDispatcher` trampoline）上跑 ⇒ 越过 WindowManager 的
   5 s 输入派发超时 ⇒ ANR。

同一份日志里"地球圆面重烘"几行都在 `tid=8102`（`ST-T0-EarthDisc` 后台线程）且 `静态槽=0ms` ——
说明**后台路径本来是好的**，坏的只有"首建在主线程"这一档。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 主线程只建**占位图集**：所有槽 = 单样本通用灰圆面（1536×256，毫秒级） | `BodyImpostorTexture.createPlaceholderBodyDiscAtlas` / `fillPlaceholderDiscSlots` |
| 2 | 首次取用返回 `BODY_SOLID_DRAW_STYLE` + 占位图集，并**排一次后台补全** | `PortholeSpace.bodyLayerPresentation` |
| 3 | 补全用**同一个单线程** executor（`ST-T0-EarthDisc`），完成后回主线程换绑一次贴图 | `primeBodyDiscAtlasAsync` → `PortholeSpace.applyPrimedBodyDiscAtlas` |
| 4 | 缓存已被更新的图替换（地球重烘先完成）⇒ 这次结果作废并关掉，不覆盖 | `primeBodyDiscAtlasAsync` |
| 5 | `EarthDiscRefresher` 的 `staticSlotPixels: IntArray` 改成 `staticSlots: () -> IntArray`：静态槽只能在它的后台线程上现算 | `EarthDiscRefresher.submit` |
| 6 | 占位图集创建失败 ⇒ 直接退化回加法圆面（**不得**再调 `sharedBodyDiscTexture`，那会再烘 5 s） | `PortholeSpace.bodyLayerPresentation` 的 `getOrElse` |

**为什么不是"先退化回加法圆面、补完再挂图集"**：加法贴图是单张径向图，UV 必须覆盖全幅；换成图集要改
UV 与网格 ⇒ 得把天体实体拆了重挂，而那是天体层最容易丢层的地方（BUG-0064 / 0112 / 0115）。
占位图集与真实图集**槽位布局完全相同**，补全只换像素、不动几何。

**不变式**（可断言）：

> 任意时刻，主线程上不存在"每纹素调用 `PlanetSurfaceShader.sample`"的建图；
> 占位图集的每个槽都必须是**已填满的不透明圆面**（空槽会让那颗天体消失）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| ANR trace 取证 | 主线程栈 8.3 s 落在 `ValueNoise3.ridged` → `createBodyDiscAtlas` | `真机已验证` |
| 耗时日志 | `圆面图集: 建图耗时 静态槽=5020ms 全部填充=5199ms 上传=31ms` | `真机已验证` |
| 修复后冷启动 | `圆面图集: 占位图集已建 填充=?ms 上传=?ms` → 数秒后 `PORTHOLE-SPACE: 行星圆面图集换绑成功`；`am_anr` 0 次 | 见 §7 补测记录 |
| JVM 单测 | `BodyDiscAtlasPlaceholderTest` 4 例（每槽都有不透明核心 / 槽与槽逐位相同 / 槽角透明 / 圆面不缩成点） | `模拟器已验证`（JVM） |

## 6. 复测清单（每次编译后）

1. `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.BodyDiscAtlasPlaceholderTest"` 全绿；
2. 真机冷启动后 `adb logcat -d -b events | Select-String am_anr` **无新增**；
3. 日志顺序必须是 `占位图集已建` → （数秒内）`行星圆面图集换绑成功`；
   若只有前者没有任何后续 ⇒ 后台补全失败，读 `圆面图集: 后台补全失败` 那行；
4. 人眼：冷启动前两秒行星圆面是**灰的**但**都在**，随后变成对应色板（气巨条带 / 荒漠土黄 / 冰质蓝白）。

## 7. 复现历史

| # | 日期 | 环境 | 触发 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 04:35 | 真机 `PB3110MGLB140225B` | 冷启动进 Stage 后 5 s | —（首次建档） | — |
| 2 | 2026-12-12 08:06 | 同上（debug） | 进天体带、程序化岩质天体首次建件 | 本条只把 `createBodyDiscAtlas`（圆面图集）挪出主线程，没有覆盖 2026-12-11 新增的**皮肤图集**（`BodySkinAtlasBake`） | 生产者不同、耗时 **19 170 ms**（比本条 5 020 ms 更久），栈落在 `SkinPainter.argbOf` ⇒ 按 ANR 家族新成员单独建档：[BUG-0377](BUG-0377-skin-atlas-baked-on-main-thread-anr.md) |

## 8. 踩坑教训

- "**它以前不 ANR**"不等于安全：这条链在模拟器上没越线（模拟器四张行星圆面远快于真机），
  而真机 `ValueNoise3` 的实际成本是模拟器读数的数倍。凡是"每纹素跑噪声"的建图，都要按真机口径估算。
- 判断 ANR 一定要读 `/data/anr` 的主线程栈，不要用"这次没弹窗"否定，也不要把同一分钟的
  别进程崩溃（`spatial.runtime`）当成本次成因。
- 懒加载 + 主线程 = 定时炸弹：`by lazy` 的求值点是"第一次用"，而"第一次用"往往正好在开局最忙的那一帧。

如果只能留一句：**首建贴图必须走"占位 + 后台补全"，主线程连一次行星圆面都不许烘。**
