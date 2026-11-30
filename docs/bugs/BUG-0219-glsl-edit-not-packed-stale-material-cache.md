# BUG-0219：改了 `.glsl` 打包日志全绿，机上画面一点没变（材质编译缓存不失效）

- 状态：**已修复 · 模拟器已验证**
- 复现次数：**1**（2026-11-28 自查发现）
- 影响面：`editor-asset/src/main/res3d/**/*.glsl` 的**全部**运行期改动通道；`tools/asset/pack-shaders.ps1`（新增）

## 1. 现象

**关键词**：改了着色器没反应 / 打包全绿但画面不变 / `cloud debug 7` 与 `cloud debug 0` 逐像素相同 /
包里搜不到新常量 / 哨兵常量不出现 / `spatialbundle` / `--force-build` / `--rerun-tasks` /
`.CacheData/MaterialCache` / MaterialCache 不失效 / 材质缓存

可观察行为：

1. 在 `cloudDome.glsl` 的 `surfaceSky` 里新加 `debugMode 7 / 8` 两个分支和一个哨兵常量
   `vec3(0.4321, 0.8765, 0.1357)`；
2. `gradlew :editor-asset:spatial_pack_task --rerun-tasks` 输出 `Pack successful`，
   `Force build flag: true`、`Use bundle incremental flag: false`；
3. 装包后机上 `cloud debug 7`、`cloud debug 8`、`cloud debug 0` 三张截图**逐像素相同**
   （天空均值都是 `(136.5, 169.3, 203.3)`、纵剖三点逐位一致），哨兵颜色从未出现；
4. 直接扫 bundle 里的 float32 常量：新代码应有的 `7.5` 出现 **0 次**。

**不成立的行为**（用来排除误解，逐条查过）：

- 不是"调试端口没写进去"：同一时刻 `cloud debug 1` 出纯品红 `(255, 0, 255)`、
  `cloud debug 5` 出方向图 ⇒ 端口通道正常，`debugMode` 真的到了着色器；
- 不是"这份 GLSL 没进包"：`cloud debug 1` 的品红分支与 `5` 的方向图分支都在包里（旧版本就有）；
- 不是"驱动没重编"：`spatialbundle.exe` 的退出码 0、耗时 27 s，日志没有缓存命中提示。

## 2. 复现条件

- 环境：模拟器 `emulator-5554`，Windows，Gradle 插件 `com.pico.spatial.tools 6.2.2`，
  `spatialbundle` 工具链 6.2 / bundle 工具 0.15.0
- 前置：`editor-asset/src/main/res3d/probe/.CacheData/MaterialCache/` 里已有该场景编译好的 `.material`
- 步骤：改 `.glsl` → `:editor-asset:spatial_pack_task --rerun-tasks` → `:app:assembleDebug` → 装包 → 运行期切调试档
- 必现（只要材质缓存文件在），删掉缓存后同一步骤立刻生效

## 3. 根因

`spatialbundle pack` 的产物分两层：

| 层 | 在哪 | 什么时候失效 |
| --- | --- | --- |
| 场景 / bundle 清单 | `.CacheData/BundleCache/cache.json`（按源文件 `fileSize` + `modTime`） | 源文件 mtime 变了就失效 ✅ |
| **材质（含着色器编译结果）** | `.CacheData/MaterialCache/<Scene>_<Material>_<hash>.material` | **只按材质图 / 端口结构算 hash，不看 `*.glsl` 内容** ❌ |

`--force-build` / Gradle `--rerun-tasks` 只保证"再去跑一遍 pack"，**不保证重新编译材质**：
实测 bundle 从 `1 513 431` 只涨到 `1 513 433` 字节（+2，来自别处），而删掉材质缓存后
同一份源码打出 `1 527 616` 字节、出现哨兵常量与新分支。
换句话说：**改了共享 GLSL 的函数体，打包是成功的，编进去的是上一次编译的 .material。**

## 4. 修复

新增 `tools/asset/pack-shaders.ps1`：先清 `MaterialCache`（默认清全部场景；`-Scene <名>` 只清匹配的）
与 `BundleCache`，再跑 `:editor-asset:spatial_pack_task --rerun-tasks`，最后校验
bundle 时间戳**确实前进**（没前进就抛错，避免"跑了但其实 UP-TO-DATE"）。

**不变式（可断言）**：任何一次 `.glsl` 改动之后，`MaterialCache` 里新生成的 `.material`
必须能找到该改动引入的**唯一常量**（哨兵法）；找不到就是缓存没清。

> **2026-11-28 更正**：哨兵要扫 `.material`（未压缩），**不要扫 bundle**——bundle 是压缩容器，
> 浮点常量的字节序列不一定原样出现。当天实测新档常量 `10.5` / `11.5` 在 `.material` 里各 2 次、
> 在 bundle 里 0 次；若只看 bundle 会误判"没进包"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 哨兵常量扫描（float32） | 清缓存前 `0.4321/0.8765/0.1357` 全 0，清后分别为 1/0/1（`0.8765` 被编译器常量折叠掉） | 模拟器已验证 |
| 运行期档位对比 | 清缓存前 `m7 == m8 == m0` 逐像素相同；清后 `m7` 灰度 `(196,196,196)`、`m8` 密度 `0`、`m6` 纯天空蓝 `(136,182,241)` | 模拟器已验证 |
| bundle 体积 | `1 513 431` → `1 527 616` 字节 | 模拟器已验证 |

## 6. 复测清单（改 GLSL 之后每次都要跑）

1. `powershell -File tools/asset/pack-shaders.ps1`（**不要**直接 `gradlew spatial_pack_task`）
2. 扫哨兵：`python tools/asset/_scan_sentinel.py <const>`（或临时用本记录 §5 的脚本片段）
3. 机上判据：新加的调试档与 `cloud debug 0` **必须不同**；相同即缓存未清

## 7. 踩坑教训

- "打包成功" ≠ "新代码进包"。这个工具链把**着色器编译结果**缓存在源码树里
  （`.CacheData/MaterialCache`，会被 git 跟踪的缓存目录），而 `--force-build` 管不到它。
- 判据必须是**包里有没有这段代码的痕迹**（常量 / 哨兵颜色），不能是"日志说成功"。
- 如果只能留一句：**改 GLSL 后必须清 `.CacheData/MaterialCache` 再打包，并用哨兵常量验明进包。**
