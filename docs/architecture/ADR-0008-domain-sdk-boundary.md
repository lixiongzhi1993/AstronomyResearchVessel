# ADR-0008：领域层与 SDK 类型的边界（`Vec3` 与适配层）

- 日期：**2026-10-31**
- 状态：**已采纳**（方案 B，见 §4）
- 触发：项目审查发现 `room/` / `universe/` 的模型字段直接是 SDK 的 `Vector3`，
  且 `window/ui ⇄ tablet/ui` 存在循环依赖（见 [`../review/code-review-2026-10-31.md`](../review/code-review-2026-10-31.md)）
- 影响范围：`room`（模型与新增 `adapter` 子包）、`math`、`platform`、`window/render`、`universe/GalacticAim`
- 相关规则：`modular-decoupling.mdc`（依赖方向）、`coding-standards.mdc`（单位与坐标系写进注释）

---

## 1. 问题：领域层持有 SDK 类型，代价是什么

审查时的实际形态：`WallPlane.center: Vector3`、`HorizontalSurface.center: Vector3`、
`PlaneFrame.originM: Vector3`，并且 `room/RoomScan.kt` 一个文件里同时住着
「选墙/夹点/覆盖率算法」和「`PlaneTrackingManager` / `MeshTrackingManager` 的调用」。

代价不是"不够漂亮"，而是三条具体的：

| 代价 | 表现 |
| --- | --- |
| 单测绑定 BOM 版本 | `RoomScanSnapTest` / `GalacticAimTest` 这两个纯 JVM 测试必须 import `com.pico.spatial.core.math.Vector3`；SDK 一升级，领域测试跟着一起坏 |
| 语义不可控 | `Vector3.normalize()` 在零向量上抛 `IllegalArgumentException`，领域代码不得不写 `normalizedOrZero()` 捕 `Throwable` 兜住（P2-4） |
| 适配层不唯一 | `RoomScan.kt` 792 行里 SDK 调用与几何算法交错，"换数据源只改适配层"这句承诺在文件级别不成立 |

## 2. 决策

**领域层的几何数据用本项目的 `Vec3`；SDK 类型只在适配层出现，且换算点唯一。**

```
表现层（Compose / SpatialView）
  ↓
领域（room / universe 模型、window/shape、window/session）   ← 只用 Vec3 / Point2，零 pico import
  ↓
适配（platform/VectorBridge、room/adapter、window/render、universe/*渲染）  ← 唯一碰 Vector3 / Quat 的地方
  ↓
SDK
```

具体落点：

| 位置 | 职责 |
| --- | --- |
| `math/Vec3.kt` | 纯 Kotlin 三维向量（米）。`normalized()` 对零向量返回 `ZERO`，**不抛异常** |
| `platform/VectorBridge.kt` | `Vector3.toVec3()` / `Vec3.toVector3()` —— 全项目唯一的换算处 |
| `platform/QuatMath.kt` | `quatFromTo`：返回 SDK `Quat`，因此不属于 `math/` |
| `room/RoomScan.kt`、`room/HorizontalSurface.kt` | 模型 + 纯几何算法（选墙、夹点、覆盖率、共面碎片合并） |
| `room/adapter/` | `MeshRoomScan`、`PlaneHorizontalSurfaces`、`RoomScanSources`：`sense` 锚点/网格 → `RoomScan` |

## 3. 为什么不选另外两条路

| 方案 | 为什么不选 |
| --- | --- |
| A：只把 SDK 调用搬进 `adapter/`，模型仍用 `Vector3` | 「适配层是唯一碰 SDK 的地方」只在文件粒度成立，模型字段仍是 SDK 类型；单测仍绑定 BOM |
| C：声明「`Vector3` 视作数学值类型，不算平台类型」 | 绕开规则而不是满足规则。`window/model` 里已经写过「不允许出现 `Vector3` / `Quat`」，两处说法会互相矛盾 |

## 4. 代价与已知残留

| 项 | 说明 |
| --- | --- |
| 边界处的转换代码 | 每个"算完要交给 ECS"的地方多一行 `.toVector3()`：`PortholeVisual`、`PortholeScene`、`PortholeSpace` |
| `universe/` 未全量去 SDK 化 | ~~星点 mesh（`StarPointMesh`）、贴图生成（`StarMapTexture`）、实体构造（`Starfield`）**本身就是渲染适配层**，保留 SDK 类型；只把纯天球数学（`galacticToEquatorialDirection`、`playerEyePositionM`）改成 `Vec3`。~~ **2026-12-05（R17）已收口**：这 20 个"本身就是渲染适配层"的文件全部搬进 `universe/adapter/`，`universe` 根目录现在**零 `com.pico.*`**，与 `surface` / `telescope` / `cockpit` 同一口径（`LayeringRules.sdkFreeOutsideAdapter` 覆盖，`LayeringContractTest` 硬锁）。**2026-11-21 更新**：舷窗宇宙的实体 / 材质装配（`PortholeSpace` / `StarDustMesh` / `RedshiftCurtainMesh`）已整块迁到 `porthole/`，`universe/` 不再持有这套装配 |
| `celestialDirection` 返回 SDK 类型 | 它由星点 mesh 调用（逐星填顶点），改成 `Vec3` 会让 mesh 内部多一层转换且没有测试收益；`GalacticAim` 侧 `.toVec3()` 一次即可 |
| 零向量语义变化 | 旧代码 `normalize()` 抛异常→`ZERO`；新代码直接返回 `ZERO`。行为更安全（画错一帧 vs 整条链路崩），已由 `math/Vec3Test` 钉住 |

## 5. 怎么验证这条边界还在

```powershell
# 领域层不得出现 SDK 的 import（注释里提到包名不算）
rg -n "^import com\.pico" app/src/main/java/com/spacetraveler/math `
                          app/src/main/java/com/spacetraveler/room/*.kt `
                          app/src/main/java/com/spacetraveler/window/shape `
                          app/src/main/java/com/spacetraveler/window/model `
                          app/src/main/java/com/spacetraveler/window/session
# 期望：无输出

# R17 之后：universe 根目录（不含 adapter/）同样不得出现 SDK import
rg -n "^import com\.pico" app/src/main/java/com/spacetraveler/universe --glob "!**/adapter/**"
# 期望：无输出
```

## 6. 不做什么

- ❌ 不为"以后可能换引擎"再包一层抽象：`Vec3` 只为"领域不要认识 SDK"服务
- ❌ 不把 `window/render` 也改成纯 `Vec3`：它的职责就是"把领域结果摆进场景"，
  在这里转换天然合理，再往下拆只会让转换点散开
- ❌ 不在 `Vec3` 上加 SDK 便利函数（如 `toQuat`）：那会让 `math/` 反向依赖平台
