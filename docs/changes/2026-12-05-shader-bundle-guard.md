# 修改报告：着色器打包加构建期守卫（BUG-0124 第 4 次复现后的结构性修复）

- 日期：2026-12-05
- 触发：自查发现（备料时发现 `editor-asset.bundle` 里缺两个材质，即 BUG-0124 正在复发）
- 影响面：构建流程 · `editor-asset`（打包）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 构建流程 | "打包成功"= `spatialbundle pack` 退出码 0 | "打包成功"= 还要过 `:editor-asset:verifyBundle`（`mergeDebugAssets` 依赖它，失败即不出包） | [BUG-0124](../bugs/BUG-0124-silent-material-drop-on-shader-compile-failure.md) 四次静默丢材质 |
| 2 | 构建流程 | 判据靠人记：看 bundle 体积、装机后看 `NO_ENTRY` | 判据落成脚本 `tools/asset/verify_bundle.py`，四组判据 + 三条解析器自检 | 同上 |
| 3 | 代码 | `psGasEnu` / `psGasCellHash` 在提交 `9a1386b` 被删、调用还在 | 恢复定义，并放在所有调用者之前 | `matc: no matching overloaded function found` |

## 2. 每条变更的展开

### 2.1 为什么要一个构建期守卫，而不是继续补 JVM 词表

前三次复现的修复都是"往词表里加东西"：BOM 检查、GLSL 保留字表。第 4 次的源码**每个标识符都合法**，
只是**少了一个函数定义** —— 词表类守卫回答的是"这个词能不能用"，回答不了"这个东西存在吗"。
所以这次换成**基于引用**的检查，并且落到产物上：

| 判据 | 拦什么 |
| --- | --- |
| A 源码字节 | `.glsl` 带 BOM、空文件（#1 / #3） |
| B 引用完整性 | 调用了 `ps*` 但没有定义 / 定义在首次调用之后 / 实参个数对不上（#4） |
| C 产物 vs `.usda` | `.usda` 里 `def Material "X"` 的每个 X，产物 `AssetInfo` 里必须有对应 `materialinstance`（任何编译失败） |
| D 产物 vs 代码 | app 源码里每个 `XxxScene/Root/...` 字面量，产物里必须有（防止代码引用了没打进包的材质） |

### 2.2 为什么挂在 `mergeDebugAssets` 上

`verifyBundle` 依赖 `spatial_pack_task`（产物先出来），`mergeDebugAssets` 依赖 `verifyBundle`
（app 取走 bundle 的唯一入口）。这样"守卫不过"与"不出包"是同一件事，而不是一条可以忽略的警告。
选 `mergeDebugAssets` 而不是 `app:assembleDebug`，是因为它属于**产出 bundle 的模块**，
对 `:editor-asset` 自身的构建也成立。

### 2.3 为什么守卫必须自带"自检下限"

BUG-0124 的教训之一是**守卫看起来在、实际没拦**（#3 时 `GlslReservedWordTest` 的 glob 只覆盖两份文件）。
所以 `verify_bundle.py` 里每条扫描都断言"至少要解析出 N 个"：材质 ≥ 10、代码路径 ≥ 10、`.glsl` ≥ 5。
低于下限直接判"扫描器失效" —— 守卫失效比缺材质更危险，因为它会给假绿灯。

### 2.4 代价

- 构建多一次 `python` 调用（实测 `< 2 s`，可忽略）。
- 依赖开发机装 `python`（与 `tools/index/build_index.py` 同一前提）。没有 python 时构建会**失败**，
  这是有意的：静默跳过比失败更贵（这次就贵了四轮）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0124`](../bugs/BUG-0124-silent-material-drop-on-shader-compile-failure.md) | 复现 #4、四组判据、负例验证、复测清单 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表补关键词；索引表改状态 / 次数 / 锁 / 验证 |
| [`editor-asset/build.gradle`](../../editor-asset/build.gradle) | 新增 `verifyBundle` 任务与 `mergeDebugAssets` 依赖（带理由注释） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修前产物 | `materialinstance` 13 条，缺 `PlanetSurfaceMaterial` / `PlanetSurfaceLiteMaterial` | `模拟器已验证` |
| 修后产物 | 15 条，源码引用的 15 条路径 `miss=0` | `模拟器已验证` |
| 守卫正路径 | `:editor-asset:mergeDebugAssets` → `> Task :editor-asset:verifyBundle` → `bundle 守卫：通过` → BUILD SUCCESSFUL | `模拟器已验证` |
| 负例 1（旧产物） | 失败 4 条：两条"材质没进 bundle" + 两条"代码引用 bundle 里没有" | `模拟器已验证` |
| 负例 2（临时改名函数） | 失败 1 条并带文件与行号；还原后 SHA256 与改前一致、守卫恢复通过 | `模拟器已验证` |
| 装机画面 | 未做（按用户 2026-12-05 口径，天体画面归专门分支） | `未验证` |

## 5. 未决问题

1. **`matc` 的原文报错还没进构建**：守卫只说"哪个材质没进包"，具体 GLSL 行号仍需手工
   `--log-level debug --log-file`。下一步可以解析日志抓 `MATC]ERROR` 行直接贴进构建失败信息。
2. **守卫只覆盖材质**：`spatial` 的 texture / mesh 条目若也被静默丢弃，现在还看不见（四次复现都在材质上，故未扩）。
3. **跨分支**：专门分支改 `res3d/` 时同样要过这道守卫；是否需要约定"谁能改 `res3d/`"未定。
