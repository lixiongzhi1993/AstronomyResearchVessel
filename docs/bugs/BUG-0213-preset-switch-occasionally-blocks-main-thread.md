# BUG-0213：画质预设切换把主线程卡住 1.2–6.6 s

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-27 |
| 最后更新 | 2026-11-27 |
| 状态 | **已修复 · 模拟器已验证** |
| 复现次数 | **3**（① 测试会话内两次超时；② 冷启后首次 2K→4K 1220 ms；③ Loop 3 定向复现 6.6 s，根因确认） |
| 影响模块 | `content`（`UniverseStage` 换天贴图）/ `skin`（贴图注册） |
| 回归锁 | 无 JVM 锁（线程归属靠日志判据）；复测判据见 §6 |
| 相关文档 | [`docs/review/loop1-audit-2026-11-27.md`](../review/loop1-audit-2026-11-27.md) A6、[`loop3`](../review/loop3-audit-2026-11-27.md) A1、KB C50 |

## 1. 现象

| 关键词 | 说明 |
| --- | --- |
| `preset fine` / `preset standard` 卡一下 | 调试命令 |
| `>1800 ms` / `pending=1/2` | 命令排队、主线程不取指令 |
| `SKY-QUALITY: 开始切换` 后长时间没有 `已切换` | 卡在贴图准备 |
| `TextureResource.create` / GPU 注册 / 主线程 | 真根因 |

**可观察的行为**：

- 从 2K 预设切到 4K 预设（或反向）时，主线程被占 **1.2–6.6 s**；期间调试命令全部排队。
- `SKY-QUALITY: 开始切换` 之后，`贴图已注册` 要等数秒才出现，期间界面不动。

**不成立的行为**：

- 不是"每次切预设都卡"：只改注视分区（两档贴图相同）时 605–659 ms。
- 不是"贴图解码在主线程"：解码一直在 `Dispatchers.IO`（§3 更正）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.1 |
| 前置 | 进 Stage；当前预设与目标预设的**贴图档不同**（2K ⇄ 4K） |
| 步骤 | `preset flow`（2K）→ 等 2 s → `preset standard`（4K） |
| 触发概率 | 必现（只要贴图档变化）；耗时抖动大（1.2–6.6 s） |

## 3. 根因

`UniverseStage.loadSkyTextureWithFallback` 的**热切换**路径：

```kotlin
loadSkyTextureWithFallback(quality) { attempted ->
    withContext(Dispatchers.IO) { loadHomeGalaxyPanorama(context, attempted.assetPath) }
}
```

只把**解码**包进 IO，`createSkyTexture(bitmap) → TextureResource.create(bitmap)` 仍在
调用线程（主线程）执行。4K 单次注册实测 **6392 ms**（2K 2046 ms），期间主线程无法处理任何消息。

**证据（Loop 3，2026-11-27）**：

```
SKY-QUALITY: 开始切换 -> 4K 星空（stars/home_galaxy_equirect_4096.jpg）
… 6.4 s 内 preset status / status 全部排队 …
MILKYWAY: 贴图已注册 stars/home_galaxy_equirect_4096.jpg 4096x2048
SKY-QUALITY: 贴图注册偏慢 6392ms 档=… 线程=DefaultDispatcher-worker-5   ← 修复后
```

据此更正两条旧判断：

1. 「主线程解码」是错的 —— 解码在 IO；
2. 「`TextureResource.create` 必须在调用线程」是**未核实推断**。
   KB C50 实测过它在后台线程可用（HUD / 地表贴图早已这么做），与 [BUG-0087](../bugs/BUG-0087-cmb-texture-registered-on-main-thread.md) 同一结论。

## 4. 修复

热切换路径把**解码 + GPU 注册**一起放进 `Dispatchers.IO`，主线程只 `replaceSkyTexture` /
`updateStarTexture` / `close(旧图)`：

```kotlin
val loaded =
    loadSkyTextureWithFallback(quality) { attempted ->
        withContext(Dispatchers.IO) {
            loadHomeGalaxyPanorama(context, attempted.assetPath)
                ?.let { bitmap -> createSkyTexture(bitmap, attempted.assetPath) }
        }
    }
```

配套改动：

- `loadSkyTextureWithFallback` 的 lambda 由"解码成 Bitmap"改为"做出已注册的贴图"，
  冷启动路径保持同步（首个 `content` lambda 之前就要有图）。
- `createSkyTexture` 增加记账：注册 ≥ `SLOW_SKY_TEXTURE_CREATE_MS = 500 ms` 时打
  `贴图注册偏慢 … 线程=<name>`，让"慢的那次在哪个线程"可以直接从日志判。

**不变式**：热切换时 `TextureResource.create` 的线程名**不得**是 `main`；
主线程命令回执 ≤ 800 ms（不再出现 `pending`）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 复测（Loop 1） | 605 / 659 ms，只改注视分区 | 模拟器已验证 |
| 模拟器 · 定向复现（Loop 2） | 2K→4K 首次 1220 ms | 模拟器已验证（已复现） |
| 模拟器 · 修复前（Loop 3） | 4K 注册 **6562 ms** 在主线程；后续命令排队 2436 ms | 模拟器已验证（根因确认） |
| 模拟器 · 修复后 | `线程=DefaultDispatcher-worker-5` 6392 ms / `-worker-4` 2046 ms；切换期间 `preset status` / `status` 均 **600–700 ms** 返回，无 `pending`；绑定 / 释放旧图日志齐全 | 模拟器已验证 |
| 模拟器 · 画面 | 切换完成后连拍 6 帧（均值 82.8 / 方差 47.4，非黑）；舷窗内可见星点与银河带 | 模拟器已验证（画面未丢） |
| 错误日志 | `closed TextureResource` / `INVALID_CONTENT` / `CalledFromWrongThread` 均为 0 行 | 模拟器已验证 |
| 全量单测 | 432 类 / 4152 例 / 0 失败 | JVM 已验证 |

**已知边界**：总墙钟成本没有变小（4K 仍约 6.4 s，KB C54：后台注册与主线程抢 CPU），
但现在**不再卡主线程**；换天仍藏在 `SkyBackdropTransition` 的闪光后面。
真机单次注册耗时**未验证**。

## 6. 复测清单

1. 冷启进 Stage，记一次 `preset status`。
2. `preset flow`（2K）→ 等 2 s → `preset standard`（4K）。
3. 切换期间连发 3 条 `status`：每条都应 ≤ 800 ms 返回、不出现"已排队 … pending"。
4. logcat 判据：
   - `SKY-QUALITY: 开始切换` 之后必须出现 `贴图已注册 …`；
   - `贴图注册偏慢 … 线程=` **不得**是 `main`；
   - 不得出现 `closed TextureResource` / `INVALID_CONTENT`。
5. 连拍确认窗外非黑（均值 > 2、方差 > 10）。

## 7. 踩坑教训

- 「某 API 必须在某线程」的注释如果没实测过，就是**未核实推断**；本项目已经为同一个错
  写过两份记录（BUG-0087、本条）。
- 只把**解码**搬后台、把**注册**留在主线程，等于没搬：4K 注册比解码还慢。
- 后台注册不减少总成本，只把"主线程卡死"换成"后台慢"（KB C50 / C54）；
  所以要同时确认"主线程可交互"和"贴图最终绑上"两件事。

**如果只能留一句**：解码与 `TextureResource.create` 要一起搬出主线程，判据看注册日志的线程名。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-27 | 模拟器 | 测试会话内连续切预设，两次超时 | —（首次） | — |
| 2 | 2026-11-27 | 模拟器 | 冷启后从 2K 首次切到 4K | 上次只记录"偶发超时"，复测时两档贴图同为 4K ⇒ 没覆盖贴图切换 | 定向构造 2K→4K：**1220 ms** |
| 3 | 2026-11-27 | 模拟器 | Loop 3 再次 `preset flow → standard` | 前两次都没给注册计时，误以为是"解码在主线程" | 修复前测到 **6562 ms 在主线程**；修复后注册线程 = `DefaultDispatcher-worker-*`，主线程回执 600–700 ms |

## 9. 未决 / 边界

- 真机单次注册耗时（应更短，但未量）。
- 2K→4K 的后台总时长 6.4 s 偏长（KB C54）：是否换成"预解码 + 预热"或降低 4K 资产尺寸，留给性能轮（ADR-0030）。
