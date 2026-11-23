# BUG-0135：T2 地球舷窗整片发白、窗外没有结构（包里的着色器是旧版）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1（交接文档把它列为「根因未结案」；本轮完整复现并结案） |
| 影响模块 | `surface/gpu`（T2 产品窗面）· `editor-asset`（着色器打包） |
| 回归锁 | 无 JVM 锁（打包产物 + GPU 光栅）。判据见 §6，核心是「包里的 `.mat` 必须含最新 GLSL 的函数名」 |
| 相关文档 | [BUG-0134](BUG-0134-cloud-decks-invisible-and-inverted-amount.md)（§10 更正）· [KB 06 §4.0.3.1](../../knowledge-base/pico-emulator/06-api-surface.md) · [`handoff-2026-11-18.md` §9.5](../handover/handoff-2026-11-18.md) |

## 1. 现象（关键词优先，写用户原话）

> **交接文档原话**（`handoff-2026-11-18.md` §9.6 第 1 条）：
> 「T2 GPU 地球舷窗**发白 / 窗外无结构**：查清并修」

| 关键词 | 说明 |
| --- | --- |
| **舷窗发白** / 窗外没有结构 / 一片白 | 用户 / 交接文档的描述 |
| `241,250,255` / `near-white` / `min(r,g,b) > 235` | 白区的像素特征值 |
| `psApplyCloudDecks` / `psCloudDensity` / `cloudCoverage` | 白区的来源（云层合成） |
| `MaterialCache` / `.mat` / `stale` / 没生效 | 为什么改好的代码不在包里 |

**可观察的行为**：

- 模拟器 `planet 80 2` + `nav aim window`，产品 GPU 窗面（`surface gpu product` 默认开）。
- 窗区（2064×2208 下的经验框 `(63,256)-(1200,1252)`）：均值 RGB **(203,192,186)**、
  近白（三通道 min > 235）占比 **50.1%** —— 与交接文档表格里 `day-ladder-80.png` 那一行
  **数字完全一致**，说明本次复现的就是那一次现场。
- 窗内看不到海岸线、地形明暗、云的分层，只有一块渐变白。
- 同机位 `surface gpu product off`（CPU 光栅）窗区 **0.0%** 近白 ⇒ 白来自 GPU 窗面这条链。

**不成立的行为**（用来排除误解）：

- 不是「探针板挡住了」：装机包里 `DEBUG_PLANET_SURFACE_PROBE = false`，
  日志 `surface gpu debug N` 回「探针不存在（需要 DEBUG_PLANET_SURFACE_PROBE = true 重装应用）」。
- 不是「debug 模式没接上」：同一份包里 `surface gpu debug 4` 让窗面 50.37% 像素变纯品红
  ⇒ 参数端口与着色器都在跑，**只是网上跑的是旧代码**。
- 不是「取景框圈到了亮墙」：`surface gpu product off` 同机位窗区不白（见上）。
- 不是「云量太高」：旧包的云合成用固定频率 + `1-coverage` 阈值，与云量数值无关地铺满半屏（§3）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator 6.2.1），`editor-asset.bundle` 641 908 B 那一版 |
| 前置 | 装有**未清 `MaterialCache`** 打出来的包；T2 带内（`planet 80 2`） |
| 步骤 | 1. `panel hide` / `tablet hide` / `hud hide` 2. `planet 80 2` 3. `nav aim window` 4. `shot.py --burst 3` |
| 触发概率 | 必现（只要包里的着色器是旧的） |

## 3. 根因

**一句话**：屏幕上跑的是**旧版云合成**（单层、固定频率、阈值铺满），
而修好的双壳云代码只躺在源码里、从未进过包 —— `spatialbundle` 的 `MaterialCache`
按**材质文件名哈希**缓存，缓存键**不含 GLSL 内容**。

- 根因 A（为什么会白，路径：旧 `planetSurfaceLite.glsl` 的 `psApplyCloudDecks`）：
  旧版对两层云各取 `psCloudDensity(dir, scale = 8.5 / 20.0, coverage, seed)`，
  即**方向空间里的固定频率**（8.5 ≈ 6.7° 一格）。从 50–100 km 高看出去，整扇窗
  落在一两个噪声格里 ⇒ `smoothstep(1-coverage, …, envelope)` 判定结果近乎常量，
  `PS_CLOUD_LOW_ALPHA/HIGH_ALPHA` 又直接把密度乘成不透明度 ⇒ **半屏被一片云色盖住**。
  云色是 `mix(vec3(0.94,0.95,0.97), haze×1.5+0.25, 0.35)`，线性光转回显示色 ≈ (241,250,255)。
- 根因 B（为什么改好的代码不在包里，路径：`editor-asset/src/main/res3d/probe/.CacheData/MaterialCache/`）：
  缓存 `.mat` 的 mtime 停在 **17:57**，而 `planetSurfaceLite.glsl` 改到 **22:47**。
  这期间新增的整块双壳云子系统
  （`psCloudPresence` / `psCloudPuff` / `psCloudParticle` / `psCloudShell*` /
  `psCloudCellPixels` / `psCloudFineBandScale`）**一个都不在** `.mat` 里
  （对 17:57 与 22:58 两份 `.mat` 抽函数名做差集：新包多 12 个函数、旧包一个不少）。
  打包任务照常成功、bundle 照常产出、退出码 0 ⇒ 没有任何信号提示"你改的没进去"。
- 根因 A 与 B 是**同一条链**：A 是旧代码的表现，B 是它为什么还在跑。
  只要 B 成立，A 就一定会出现；清掉缓存重打包后 A 立即消失。

**为什么以前没发现**：

- 这个坑本身在 [KB 06 §4.0.3.1](../../knowledge-base/pico-emulator/06-api-surface.md) 与
  [BUG-0123](BUG-0123-surface-dark-and-flat-when-grounded.md) §13 里已经写过两次，
  交接文档 §9.7 注意事项 2 甚至写了「改 GLSL 后 … 并清 MaterialCache」——
  但**上一轮取证时没有照做**，于是把"旧代码的表现"当成了"新代码的缺陷"去查。
- 缺一条**装包前后的自检**：没人比对「`.mat` 里的函数集合」与「`.glsl` 里的函数集合」。
- [BUG-0134](BUG-0134-cloud-decks-invisible-and-inverted-amount.md) 的阳性判据
  「地球窗心 (241,250,255) 是**云**，证明云壳求交真的求到了」**是在旧包上量的**，
  于是把"旧版云铺满半屏"误判成"新云层工作正常"（该条已在 BUG-0134 §10 更正）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 把 17:57 起的 `PlanetSurfaceScene*` 十条缓存中间产物移出 `MaterialCache`（备份在 `.tmp-cache-backup/`） | `editor-asset/src/main/res3d/probe/.CacheData/MaterialCache/` |
| 2 | `:editor-asset:packageDebugAssets` 重新烘焙（`.mat` 42 158 → 51 548 B，含 12 个新函数） | 同上 |
| 3 | `:app:assembleDebug` + `adb install -r`（bundle 641 908 → **652 012 B**） | `app/build/outputs/apk/debug/app-debug.apk` |

**不变式**（修复后必须一直成立）：

> 装机包里那份 `PlanetSurfaceScene … .material` 必须含当前 `planetSurfaceLite.glsl`
> 的全部函数名；`planet 80 2` + `nav aim window` 的窗区近白占比 **< 5%**，
> 且 `surface gpu product on/off` 两张同机位图**都不出现整片白**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 缓存对照（函数名差集） | 旧 `.mat` 缺 12 个双壳云函数，新 `.mat` 齐全 | `模拟器已验证` |
| 窗区像素（`planet 80 2`，GPU 产品窗面） | (203,192,186) / 近白 50.1% → **(114,114,94) / 0.0%** | `模拟器已验证` |
| 窗区像素（`sun phase 80`，即交接文档表格那一档） | 修复前 (203,192,186) / 50.1% → **(98,96,82) / 0.0%** | `模拟器已验证` |
| 日高角阶梯 0 / 20 / 40 / 60 / 80 | 四档全部 **0.00%** 近白 | `模拟器已验证` |
| debug 阳性判据 | `debug 4` 品红覆盖 50.37%（端口通）；`debug 11` 壳 alpha 均值 (12,12,0)/255；`debug 12` 总密度 / 包络 / 850 档像素可读 | `模拟器已验证` |
| CPU 光栅对照 | `surface gpu product off` 窗区 (96,101,111) / 0.0% 近白，与 GPU 版色族一致 | `模拟器已验证` |
| 真机（九段着色器 `planetSurface.glsl`） | 未跑 | `未验证` |

**未验证的部分**：

- 真机 `planetSurface.glsl`：本轮只重建了 bundle（两份材质都重新烘焙），真机未跑。
- 云层"有体积感"的观感判据：修复后云**偏少**（见 §9），这是另一个问题，不是本 bug。

## 6. 复测清单（每次编译后）

```powershell
# 1) 包里的着色器是不是最新：函数名差集必须为空
python -c "import glob;print([open(p,'rb').read().count(b'psCloudPresence') for p in glob.glob(r'editor-asset/src/main/res3d/probe/.CacheData/MaterialCache/PlanetSurfaceScene_Root_PlanetSurfaceLite*.mat')])"

# 2) bundle 体积（旧版 641 908 / 新版 652 012 B；掉到 600 KB 以下先查有无材质被静默丢掉，见 BUG-0124）
Get-ChildItem editor-asset\build\spatial\bundle\editor-asset.bundle | Select-Object Length
```

人工 / 日志判据：

- `planet 80 2` + `nav aim window` → 窗区近白 **< 5%**，窗内能看到陆块与海的色差。
- `surface gpu debug 4` 必须整片品红（端口通）；`debug 10/11/12` 三类画面互不相同
  （证明新代码真的在跑，不是又拿到旧包）。
- 任何一次"改了 GLSL 但画面完全等于上一版"⇒ 先清 `MaterialCache` 再下结论。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`MaterialCache` 的缓存键只有材质文件名哈希，不含 GLSL 内容**。改 `.glsl` 后
   `:editor-asset:packageDebugAssets` 会"成功"，但 `.mat` 还是旧的、bundle 字节数几乎不变。
   这条已经在 KB 06 §4.0.3.1 写过两次，**仍然又踩了** —— 说明写在知识库里不等于会被执行，
   需要一条**每轮必跑的自检**（§6 第 1 条那种一行命令）。
2. **"参数端口通"不等于"代码是新的"**：`debug 4` 出纯品红只证明
   `setParameter` + 着色器在跑，旧包同样能出。只有**新代码独有**的输出
   （如 `debug 10/11/12` 三种互不相同的画面）才能证明包是新的。
3. **别把"白"当成"云"**：BUG-0134 把 (241,250,255) 读成"云层生效的阳性证据"，
   实际是旧版云铺满半屏。判据要能区分"云的形状"与"整片白"——
   用 `debug 11`（壳 alpha）看**有没有分层**，比看最终色可靠。
4. **长会话里"改了很多、验了很多"之前，先确认每一条验证跑在什么包上**。
   本轮的整段云层工作都被这条缓存坑成了"未真正上线"。

**如果只能留一句**：改完 `.glsl` 先证明**新代码在包里**（函数名 / 独有 debug 输出），
再谈画面好坏 —— 否则你调的是上一次的构建。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | 模拟器 | `MaterialCache` 未清就打包（`.mat` 停在 17:57，源码改到 22:47） | KB 06 §4.0.3.1 / BUG-0123 §13 已写、交接 §9.7 已提醒，但取证时未执行 | 首次以"舷窗发白"这一现象建档；用 `.mat` 函数名差集坐实根因 |

## 9. 未决 / 边界

- **云偏少**：同一份新代码在 T2 轨道足迹（约 1 000 m）下，云量 0.5 的云壳实际
  平均 alpha 只有 **0.033**（JVM 镜像 20 000 个方向统计：包络在 48.2% 方向通过，
  但最终密度 > 0.1 的只有 9.4%）。原因是各细节频带的云团遮罩是**相乘**的
  （`density *= 1 + (puff - 1) * weight`），两档同时参与就把覆盖乘没了。
  这是设计/标定问题，不是本 bug，另开（见交接 §9.6 第 2 条）。
- 真机九段着色器未验。
- 没有构建期守卫防止"缓存过期"：建议在 `editor-asset` 里加一条 Gradle 校验
  （`.mat` 必须包含 `.glsl` 的顶层函数名），失败即 `throw`。本轮**未做**。
