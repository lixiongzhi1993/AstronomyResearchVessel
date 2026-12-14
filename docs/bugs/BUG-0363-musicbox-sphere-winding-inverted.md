# BUG-0363：天体唱片看起来像"看见了内壁"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-11 |
| 最后更新 | 2026-12-11 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `musicbox`（`geometry` / `adapter/MusicBoxAssets` / `adapter/MusicBoxTurntableRig`） |
| 回归锁 | `UnitSphereGeometryTest`（每个三角形的几何法线与顶点质心同向） |
| 相关文档 | 设计 [`design/celestial-music-box.md`](../design/celestial-music-box.md) §9.1 · 修改报告 [`changes/2026-12-11-musicbox-bell-and-record-spin.md`](../changes/2026-12-11-musicbox-bell-and-record-spin.md) |

> 记录口径说明：本现象是 2026-12-11 用户在同一批天体唱片反馈里提出的
> （原始措辞未存档），ID 由 `UnitSphereGeometryTest` 的注释先行占用；
> 根因与判据来自代码路径核对，不是"看起来像"的推断。

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| `看见内壁` / `里外反了` / `模型内部的面` | 用户对缩略 / 放大天体的描述 |
| `绕序` / `winding` / `BACK` / `MaterialCullingMode` | 根因所在的实现细节 |
| `UnitSphereGeometryFactory` / `unitSphereMesh` | 单位球网格的唯一生成处 |

**可观察的行为**：

- 天体唱片（缩略 1–6 cm 与放大 20 cm 共用同一张网格）看起来"透明 / 里外反了"：
  看到的是**远半球的内表面**，近侧被剔掉；贴图花纹的左右关系也随之反了。

**不成立的行为**：

- 不是贴图错：`BodyBake` 烘的 albedo 与其它界面（平板图标 / 全息预览）是同一份；
- 不是材质双面问题：材质用 `MaterialCullingMode.BACK`（只画正面），这是全项目一致的口径。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 任意（纯几何问题，与平台无关；JVM 可测） |
| 前置 | `music summon` / 全息预览里任何一颗天体 |
| 步骤 | 1. 生成单位球网格 2. 用 `(v1 − v0) × (v2 − v0)` 求每个三角形的几何法线 3. 与顶点质心比较方向 |
| 触发概率 | 必现（旧索引每一对三角形都朝内） |

## 3. 根因

**一句话**：`UnitSphereGeometryFactory` 的三角形索引写成 `(a, b, a+1)` / `(a+1, b, b+1)`，
同一算法得到的几何法线指向 **−X（球内）**；材质按平台默认「逆时针为正面」剔除背面，
于是外侧被剔、看到远半球内壁。

- 根因（路径：`musicbox/adapter/MusicBoxAssets.unitSphereMesh` → 旧的索引生成）：
  旧绕序 `(a, b, a+1)`；正确绕序是 `(a, a+1, b)` / `(a+1, b+1, b)`（法线指向 +X / 球外）。
- 反证：`PortholeSpace` 的球用 `CULLING FRONT` 是为了看内壁 —— 说明平台默认正面是"外侧逆时针"。

**为什么以前没发现**：绕序错误在截图里表现为"花纹好像反了 / 有点透"，
本机截图管道会冻结（KB C93），肉眼互证不可靠；也没有任何 JVM 判据。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 索引生成搬进**纯函数** `UnitSphereGeometryFactory.create(segments, rings)`，绕序改为 `(a, a+1, b)` / `(a+1, b+1, b)`，KDoc 写明推导与 `PortholeSpace` 的反证 | `musicbox/geometry/UnitSphereGeometry.kt` |
| 2 | 适配层改为调这个纯函数（缩略 24×12 / 放大 64×32 共用同一实现） | `MusicBoxAssets.unitSphereMesh` |

**不变式**：

> 对每个三角形，`(v1 − v0) × (v2 − v0)` 与 `(v0 + v1 + v2) / 3` 同向（点积 > 0）——
> 即所有正面朝外。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `UnitSphereGeometryTest`：逐三角形判"法线与质心同向"、索引越界、UV 极点约定 | `模拟器已验证`（JVM） |
| 人眼 | 修后放大天体的花纹左右关系是否恢复正常 | `未验证` |

**未验证的部分**：

- 模拟器 / 真机人眼确认（截图管道冻结时无法逐帧互证，只能人眼）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.musicbox.geometry.*"
```

## 7. 踩坑教训

1. **绕序不能靠截图猜**：把索引生成做成纯函数，用"法线与质心同向"一条不变式锁住。
2. **"看起来透明"先怀疑剔除 / 绕序**，再怀疑材质与贴图。

**如果只能留一句**：球体网格的绕序必须有一条 JVM 不变式，截图不能当判据。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-11 | 模拟器 | 看任意天体唱片 | —（首次） | — |

## 9. 未决 / 边界

- 人眼确认待补（模拟器截图管道冻结，KB C93）。
