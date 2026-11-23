# 修改报告：P4b —— 天图换源、出图基准、显示曲线（旧 `GalaxySkyModel` 退役）

- 日期：2026-11-15
- 触发：用户 2026-11-15「所有星系贴图都换成子项目的星系贴图或者模型」→ 上一轮选定 P4b（接线 + 退役旧模型）
- 影响面：设计（`docs/design/galaxy-model-and-approach.md` §7 P4 / R4）· 代码（`galaxy/`、`universe/`、`tablet/`、`debug/`）
- 缺陷记录：[BUG-0097](../bugs/BUG-0097-interior-sky-flat-gray.md)（整片天是一块亮灰）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 代码接线 | `GalaxySkyTextureCache` 烘的是旧自研 `GalaxySkyModel` | 改烘 `InteriorSkyRadianceSource.of(galaxyId, forBake())`；`GalaxySkyTexture` 只认 `GalaxySkyRadianceSource` 契约 | 上一轮 P4 第一步把积分器独立出来，这一步只换来源 |
| 2 | 出图基准（性能） | 包络 256×128、192 步 | 包络 128×64、64 步（`InteriorSkyParameters.forBake()`） | 模拟器实测 91.75 s → 9.3 s（热）/ 19.8 s（冷），见 §2.2 |
| 3 | 显示曲线（**画面**） | 总亮度 / 中心亮度直接开方 ⇒ 银极 0.65、带 : 极 = 1.20 : 1 | 先扣各向同性底光再开方，再加回压暗的底光 `AMBIENT_DISPLAY_FLOOR = 0.06` ⇒ 银极 0.20、带 : 极 = 4.9 : 1 | 见 §2.3 与 BUG-0097 |
| 4 | 代码退役 | `GalaxySkyModel` / `GalaxySkyParameters` / `GalaxySkyParametersDerivation` / `LegacySkyRadianceSource` 及其 2 个测试 | 全部删除；`GalaxySkySample`（契约返回值）搬到 `universe/GalaxySkySample.kt` | P4b 既定目标「退役旧路径」；删除后无生产引用 |
| 5 | 调试能力 | `galaxy sky [id]` 只打印耗时与锚点 | 额外把烘好的位图落盘成 PNG 并打路径 | "有没有一条带"只能看图，星等与角距判不出来 |

## 2. 每条变更的展开

### 2.1 接线（换来源，不动出图代码）

`GalaxySkyTexture.createGalaxySkyBitmap(source, …)` 上一轮已经改成收 `GalaxySkyRadianceSource`，
所以这一轮**出图代码一行没改**：缓存里把 `LegacySkyRadianceSource(GalaxySkyModel(...))`
换成 `InteriorSkyRadianceSource.of(galaxyId, InteriorSkyParameters.forBake())` 就接上了。

唯一要盯的是"同一个 id 出同一张图"：`InteriorSkyRadianceSource.of` 走 `GalaxyModelRecipe.of(galaxyId)`，
与贴片、贴脸模型**同一份配方**，所以外面看到的盘和进去后看到的带是同一颗（这条由
`GalaxySkyTextureCache` 的缓存键 = `WarpTarget.id` 保证）。

### 2.2 出图基准：从 91.75 s 降到 9.3 s

模拟器（AVD，ART）实测，1024×512 输出：

| 包络 | 步数 | 冷启动首张 | 同进程第二张 | 包络 / 细节 拆分 |
| --- | --- | --- | --- | --- |
| 256×128 | 192 | **91 752 ms** | — | 未拆 |
| 128×64 | 64 | 19 804 ms | **9 292 ms** | 6 698 / 2 594 ms |
| 128×64 | 64 | 18 244 ms（新进程） | 10 990 ms | 7 904 / 3 086 ms |

两点结论：

1. **冷启动首张比热态慢一倍**：JIT 还没把积分循环编译好，`galaxy sky` 在刚启动时跑就是这个数。
   产品路径是"跃迁开始时预取、窗口开后几秒才用"，那时 JIT 早就热了 ⇒ 按 9–11 s 估预取预算。
2. **细节层不再是零头**：包络降到 128×64 后，1024×512 的放大 + 4 阶分形噪声占了 2.6–3.1 s。
   所以再想压只能动输出分辨率，不能只降包络（这条写进 §5 的未覆盖项）。

日志里补了分段计时（`包络(...)=…ms 细节=…ms 合计=…ms`）：合成一个数字查不出该优化哪一段。

### 2.3 显示曲线：为什么"物理对"却"画面错"

标定层（上一轮）把各向同性底光补到中心亮度的 43%，北银极落在 **23.86 mag/arcsec²**
（文献 23.83）—— 物理验收通过。但**按这个比例上屏是一条死路**：

- 底光各向同性 ⇒ 开方后它占屏幕亮度的 `sqrt(0.43) = 0.65`；
- 盘面自己只贡献中心的 0.3%–100% ⇒ 结构全被这 0.65 的地板压平；
- 实测导出图（`galaxy-sky-bake3.png`）：行平均亮度 **149–178 / 255**，带 : 极 = **1.20 : 1**
  —— 整片天是一块亮灰，银河带看不出来。

真实夜空看起来不是这样，是因为**眼睛会局部适应**（以带为基准抬对比），光度计不会。
所以显示映射拆成两步，物理量一律不动：

```
显示 = 0.06 + 0.94 × sqrt( max(0, 总亮度 − 各向同性底光) / 中心积分亮度 )
```

- 第一步扣掉 `backgroundRadiance`（底光 + 深空底色），只对"星系自己那部分光"开方 ⇒ 结构对比度回到积分器本来的量级；
- 第二步加回 `AMBIENT_DISPLAY_FLOOR = 0.06`：底光在画面上是"不是纯黑的暗底"，而不是"冲淡一切的结构"。

修复后同一张导出图：银极 **27 / 255**、带峰 **179 / 255**，带 : 极 = **6.5 : 1**，
沿银经的剖面从 20 → 179 → 20（核球在中心一侧）。

**没有**改的东西：`magnitudeOf` / `ANCHOR_CENTER_MAG` / `ANCHOR_POLE_MAG` / `AMBIENT_RELATIVE_TO_CENTER`
一律不动 —— 星等锚点仍是那条 23.83 的验收线，改的只是"画出来多亮"。

### 2.4 退役旧模型

删掉 `GalaxySkyModel.kt`、`GalaxySkyParameters.kt`、`GalaxySkyModelTest.kt`、
`GalaxySkyParametersTest.kt`，并去掉 `GalaxySkyRadianceSource.kt` 里的 `LegacySkyRadianceSource`。

删除前确认：全仓 `galaxyId → 天图` 的生产路径只有 `GalaxySkyTextureCache` 一条，
`LegacySkyRadianceSource` 只是 A/B 对照用的包装，**没有任何调用点**。
`GalaxySkySample` 原来定义在 `GalaxySkyModel.kt` 里，它是**契约**的返回值，所以搬到契约旁边独立成文件，
而不是跟着模型一起删。

锚点断言没有丢：`InteriorSkyRadianceTest.底光补上后北银极落在锚点上`（±0.15 mag）已覆盖。

### 2.5 `galaxy sky` 顺带出图

`galaxy sky [星系id]` 现在烘完会把同一张位图写成
`/sdcard/Android/data/com.spacetraveler/files/galaxy-sky/galaxy-sky-<id>.png`（`adb pull` 即可看）。

为什么不能同步等：烘焙在后台单线程（9–11 s），指令本身只回执"已排队"，落地放在帧循环里轮询；
导出用新加的 `GalaxySkyTextureCache.peek`（**不转移所有权**），避免为了看一眼把缓存里的图取走、
导致真实换天还要重烘一次。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/galaxy-model-and-approach.md` §7 P4 行 | 状态改为「P4b 完成，旧 `GalaxySkyModel` 已退役」 |
| 同上 §7.4 | 结论补上"底光已落进 `InteriorSkyRadiance`，`AMBIENT_DISPLAY_FLOOR` 负责显示" |
| 同上 §7.5（新增） | 出图基准表（包络 / 步数 / 冷热耗时）与显示曲线的判据 |
| `docs/bugs/BUG-0097` + `docs/bugs/README.md` | 新建缺陷记录（整片灰），症状表 + 索引表各一行 |
| `docs/changes/README.md` | 新增本文件索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 16 个测试类全过（含新加的"带 : 极 ≥ 3"对比度锁） | JVM 已验证 |
| 模拟器 `galaxy sky bake4` | `GALAXY-SKY: 天图已生成 1024x512 来源=子项目积分 步数=64 极区=23.88mag 包络(128x64)=7904ms 细节=3086ms 合计=10990ms` | 模拟器已验证（日志） |
| 导出图统计（`adb pull` + 逐行亮度） | 银极 27 / 255、带峰 179 / 255、带 : 极 6.5 : 1；修复前同口径 149–178、1.20 : 1 | 模拟器已验证（图像统计） |
| 画面整体观感（天球真的换成这张图之后好不好看） | 未跑真实跃迁抵达，只验了"这张贴图本身" | 未验证 |

## 5. 未覆盖的 / 未决

- **没覆盖**：真实跃迁抵达后"窗外换成这张图"的整条链（本轮只验了贴图本身）。
  预取预算是按 9–11 s 估的，窗口前够不够要等一次真实抵达的日志。
- **没覆盖**：附近非目标星系的贴图（用户提过"光点→光斑阶段后台生成目标模型 + 附近贴图"）——
  现在缓存一次只烘一张、单线程；多张并发会把等待时间叠起来。
- **未决（需要拍板）**：要不要把输出分辨率从 1024×512 降到 512×256 换 2.6–3.1 s 的细节耗时。
  代价是包络放大后的插值痕迹更明显；本轮按"先保画面"保留 1024×512。
- **未覆盖**：子项目 `sky/` 的其余层（星点层、著名星云、尘埃团、HII 区）仍未搬 ——
  现在的带是"干净的弥散光 + 尘埃"，比真实银河**过于平滑**。
