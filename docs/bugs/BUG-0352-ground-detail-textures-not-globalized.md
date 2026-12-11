# BUG-0352：地面细节贴图没钉成全局资源，重建世界后细节层静默消失

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10（验证 BUG-0351 时 `land` 复现） |
| 状态 | 已修复 · 模拟器已验证（`closed TextureResource` 归零） |
| 复现次数 | 1 |
| 影响模块 | `surface`（`GroundDetailTextures` / `TerrainMeshPool.bindDetailToMaterial`） |
| 回归锁 | 无 JVM 锁（平台资源生命周期）；判据见 §5 |
| 相关文档 | [BUG-0115](BUG-0115-process-shared-textures-not-globalized.md)（同一机制，别的主体）· [BUG-0199](BUG-0199-surface-textures-closed-after-release.md) · [BUG-0351](BUG-0351-per-body-slot-pool-rebuild.md)（本次在同一条复跑路径上撞到） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `T3-POOL: 细节贴图 setParameter(DetailAlbedo_file) 抛 -> IllegalArgumentException` | 每个槽位 × 3 张贴图各打一行 |
| `You can't setTextureParameter-DetailMacro_file with a closed TextureResource` | 平台原文 |
| 每次建池 300+ 行警告 | 64 槽 × 3 张 × 重建次数 |
| 地面细节层"没有" | 片元端 `texLum` 恒为 1，只剩程序化底色（不报错、不崩） |

**不成立的行为**：不是加载失败（没有 `TextureResource.load 失败`），也不是材质端口名错（端口名对得上，只是资源已关闭）。

## 2. 复现条件

| 项 | 环境 | 步骤 |
| --- | --- | --- |
| 1 | 模拟器，debug 包 | 冷启动 → 停在 2D 首页（「启动游戏」）→ 点「启动游戏」重建世界 |
| 2 | 同上 | `terrain path` 换载体路径（拆 rig → 关 64 份槽位材质） |

两者都不需要真的离开地表带：**只要有"关槽位材质"的动作就够了**。

## 3. 根因

`GroundDetailTextures.load()` 用 `TextureResource.load(...)` 建两张 512² 贴图并按进程缓存，
但**没有 `toGlobal()`**。平台资源是引用计数的：64 个槽位材质各挂一份引用，最后一份材质
`close()` 时平台把贴图一起关掉，而缓存字段仍返回**已关闭的句柄**。

于是下一次建池时 `bindDetailToMaterial` 的 3 个 `setParameter` 全部抛
`closed TextureResource` —— 每次建池 300+ 行，且细节层永久失效（静默降级）。

与 BUG-0115 / BUG-0199 是同一机制、不同主体（这次是 T4 细节贴图）。

## 4. 修复

`GroundDetailTextures.create` 里建完立刻钉成全局资源：

```kotlin
val created = TextureResource.load(path, LoadType.FROM_ASSETS, option)
runCatching { created.toGlobal() }
    .onFailure { Log.w(TAG, "T4: 贴图转全局资源失败($path) -> ${it.message}") }
created
```

**不变式**：进程内任意时刻 `GroundDetailTextures.load()` 返回的两张图都可用，
与槽位材质被关闭多少次无关。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修复前 logcat（2026-12-10，进入游戏后首次建池） | `closed TextureResource` 12 行（截断）＋ 建池 2053 ms | 模拟器已验证 |
| 修复后复跑（进入游戏 → `land 3000 2` → `land 3000 3`） | `closed TextureResource` = 0；`T3-RIG: 复用槽位 64/64` 正常 | 模拟器已验证 |

**复测清单**：进入游戏硬重建世界后 `land`，`logcat -s SpaceTraveler | Select-String "closed TextureResource"` 必须为空。

## 6. 踩坑教训

- 进程级缓存 + 平台引用计数 = 必须 `toGlobal()`。这条已经在 BUG-0112/0115/0199 写过三次，
  新加缓存的人仍然会漏 —— 判据应该是"这段资源有没有生命周期超过最后一个引用者"。
- 静默降级最难查：不崩、不报错，只是画面少了细节层。
- 如果只能留一句：**缓存跨材质复用的贴图，建完就 `toGlobal()`。**
