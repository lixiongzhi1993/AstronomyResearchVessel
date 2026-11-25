# 修改报告：自定义形象上传校验契约落地（`P4-D6g`）

- 日期：2026-11-24
- 触发：按 [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) 的 `P4-D6g` 实施
  （原条目写的是"不做实现"，本轮只做**判定**，不做导入）
- 影响面：**设计**（上传契约补了输入清单 / 警告通道 / 别名表口径）· **代码**（`avatar` 包；`AvatarRig` 的别名表扩容）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补全 | §4.2 只有一张"要求 → 文案"的表，没说校验吃什么、按什么顺序判 | 新增 §4.2.1：`AvatarManifest` **15 项可量测字段** + 固定判定顺序（格式 → 蒙皮 → 骨架 → 姿态 → 尺度 → 预算） | 纯函数要有确定的输入结构才能 JVM 测 |
| 2 | 设计补全 | 只有一个"拒绝"通道 | 新增 §4.2.2：**拒绝 vs 警告**两个通道（警告 6 类，不升级、不静默） | 缺片段 / 未声明朝向 / 2 材质都属于"能导入但有代价"，一律拒绝会把可用模型挡在门外 |
| 3 | 设计修正 | 别名表只有 11 条（缺肩 / 腿 / 脚 / 趾），且只认点号写法 | §4.2.3：**21 根必需骨 × 两套 Mixamo 写法**（点号 `UpperArm.L` / 原生 `LeftArm`），`mixamorig:` 前缀只剥不算，三节脊柱 `Spine/Spine1/Spine2` → `Spine/Chest/UpperChest` | 首版别名表按点号写法写，实测 Mixamo 原生导出是 `LeftArm`/`LeftUpLeg`，直接跑会判"缺 16 根骨" |
| 4 | 设计明确 | §4.2 写"米制 1.45–1.85 m"，但没写自家资产 1.00 m 怎么办 | 新增 §4.2.4：上传通道要求真实米制并统一缩到 1.60 m；**自家交付件不走上传通道**（走 `DISPLAY_SCALE = 1.6`），用单测锁住这个不对称 | 两条路的数值口径不同，不写清以后一定有人把资产塞进上传校验然后"修"身高区间 |
| 5 | 代码新增 | 无 | `avatar/AvatarImport.kt`：`AvatarManifest` / `AvatarImportVerdict` / `AvatarRejection`（15 类）/ `AvatarWarning`（6 类）/ `validate` / `modelYawRadiansOf` | 上述设计 |
| 6 | 代码扩容 | `AvatarRig.Bones.BONE_ALIASES` 11 条 | 43 条（21 根必需骨 × 两套写法 + 脊柱三名 + `Chest`/`UpperChest` 直写）；新增 `BONE_NAME_PREFIXES` | 同 #3 |

## 2. 每条变更的展开

### 2.1 校验的输入：`AvatarManifest`

设计 §4.2 的表是**结论**，不是**输入**。落地时必须有确定的字段，否则适配层"量什么"会漂：

| 字段 | 单位 / 取值 | 量不出来时 |
| --- | --- | --- |
| `format` | `GLB` / `OTHER` | 必填 |
| `skinnedMeshCount` | 个 | 必填 |
| `boneNames` | 关节名（可含 Mixamo 写法） | `emptyList()` |
| `triangleCount` | 面 | 必填 |
| `materialCount` | 槽 | 必填 |
| `textureMaxPixel` | 像素边长 | `0`（→ 拒绝"贴图尺寸未知"） |
| `heightM` | 米 | `NaN`（→ 拒绝"无法测量"，缩放退回 1.0） |
| `facing` | `POSITIVE_X` / `POSITIVE_Z` / `null` | `null`（→ 警告，按 +X） |
| `restPose` | `T_POSE` / `A_POSE` / `OTHER` | 必填 |
| `zeroLengthBoneCount` | 根 | 必填 |
| `hipsAboveLegs` | 布尔 | 必填 |
| `rollConsistent` | 布尔 | 必填 |
| `maxVertexWeights` | 根 | 必填 |
| `animationClipNames` | 片段名（可空） | `emptyList()` |
| `texturesEmbedded` | 布尔 | 必填 |

判定顺序固定，理由只有一个：**回执顺序稳定**，截图对比与玩家逐条修都能对上。

### 2.2 拒绝 15 类 / 警告 6 类

拒绝：`NOT_GLB` · `WRONG_SKINNED_MESH_COUNT` · `MISSING_BONES`（detail 给 VRM 名）·
`WRONG_REST_POSE` · `HEIGHT_OUT_OF_RANGE`（detail 给实测米）· `ZERO_LENGTH_BONE` ·
`HIPS_NOT_ABOVE_LEGS` · `BONE_ROLL_INCONSISTENT` · `TOO_MANY_JOINTS` · `TOO_MANY_TRIANGLES` ·
`TOO_MANY_MATERIALS` · `TOO_MANY_VERTEX_WEIGHTS` · `TEXTURE_TOO_LARGE` ·
`TEXTURE_SIZE_UNKNOWN` · `TEXTURE_NOT_EMBEDDED`。

警告：`FACING_NOT_DECLARED` · `TWO_MATERIALS` · `MISSING_CLIPS` · `UNKNOWN_CLIPS` ·
`BONE_ALIASES_APPLIED` · `TRIANGLES_ABOVE_TARGET`（> 7 500 面，仍在上限内）。

- `detail` 只放**实测值**，不放建议；建议由文案层（将来的 UI）按 `reason` 给。
- 片段的 `idle` / `walk` / `run` 缺失只警告（回落默认动作），`jump` 缺失不警告（本来就是可选动作）。
- 材质上限 **2**（设计稿"1 个（可 2 个以内，超过拒绝）"），但 2 个要警告多一次 draw call。

### 2.3 别名表为什么从 11 条扩到 43 条

首版别名表是按设计稿里的点号写法写的（`UpperArm.L`）。第一次跑 Mixamo 用例就发现：
Mixamo 原生导出的骨名是 `mixamorig:LeftArm` / `LeftUpLeg`，剥掉前缀后是 `LeftArm` / `LeftUpLeg`，
**和点号写法不是同一串**，21 根必需骨里有 16 根判成"缺失"。

处理方式：

1. 两套写法都进表（点号 + Mixamo 原生），玩家不必改名；
2. `mixamorig:` / `mixamorig1:` 只剥不算 —— 前缀不是骨名的一部分，进表会让同一根骨出现两份写法；
3. Mixamo 三节脊柱 `Spine` / `Spine1` / `Spine2` 映射到本项目的 `Spine` / `Chest` / `UpperChest`
   （Mixamo 没有 `Chest` 这个名字，硬要求它会永远缺上胸）；
4. 表外名字原样保留（裙摆 / 头发 / 配件合法），只受 ≤ 72 关节约束。

### 2.4 身高不对称（有意为之）

- **上传通道**：要求真实米制 1.45–1.85 m，运行时 `displayScale = 1.60 / 实测身高`。
  区间的作用是**抓单位错误**（厘米导出会量出 170 m，毫米导出会量出 0.0017 m）。
- **自家交付件**：`crew_member_rigged_v1.glb` 本身 1.00 m，**不经过上传校验**，
  由 `AvatarRig.DISPLAY_SCALE = 1.6` 放大到 1.60 m。
- 单测 `AvatarImportTest."交付件本身 1 米高会被身高区间拒绝"` 把这条不对称锁住：
  以后若有人把自家资产也塞进上传通道，会立刻看到"合法资产被判不合法"，
  从而去读本节，而不是把区间改成 0.9–1.9 把真正的单位错误放进来。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) | 状态行改成 `P4-D6g` 已落地；§3.1 别名表说明改成"两套写法、只在上传校验时换算"；§4.2 后新增 §4.2.1–§4.2.4；§5 模块表标注 `AvatarBinding` 仍未实现；§6 判据加 "JVM ✅"；§8 加两条不要做 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P4-D6g` → ✅ 并写清"已完成 / 未实现"边界 |
| [`changes/README.md`](README.md) | 本报告一行索引 |
| [`handover/handoff-2026-11-24.md`](../handover/handoff-2026-11-24.md) | 本轮进度与下一步 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `AvatarImportTest` 15 例 | 全绿：15 类拒绝全覆盖、多原因同时命中、警告不升级、两套 Mixamo 写法换算、身高不对称、重复骨名去重、NaN 身高 | `JVM 已验证` |
| 全量 `.\gradlew.bat :app:testDebugUnitTest` | **371 类 / 3581 例 / 0 失败 / 1 skipped** | `JVM 已验证` |
| 模拟器 / 真机 | 本轮**不涉及**：没有 UI 入口，也没有 GLB 解析层，`validate` 不在产品路径上 | `未验证`（不需要） |

## 5. 未决问题

1. **GLB 解析层**（`AvatarManifest` 的生产者）未实现：骨名 / 面数 / 材质 / 贴图边长 / 包围盒 /
   零长度骨 / roll 一致性都要从 `GLB` 二进制里量。它需要一个能读 GLB 的依赖或自写解析器，
   属于"真导入"的一部分，不在本轮范围。
2. **贴图尺寸未知与未内嵌都拒绝**：目前是两条独立原因，实际会同时命中（没内嵌 = 量不到尺寸）。
   回执会给两句，玩家可能疑惑；等有 UI 时按"NOT_EMBEDDED 优先、抑制 SIZE_UNKNOWN"合并展示，
   纯函数层先保持信息完整。
3. **roll 一致性怎么量**：Mixamo 导出的 roll 通常一致，但"同一 IK 链"的边界（手臂是否含肩、腿是否含趾）
   没定死。当前按适配层给布尔值处理；等解析层落地时再定具体判据。
4. **警告 `TRIANGLES_ABOVE_TARGET` 的阈值 7 500** 是照 VRChat Good 档取的，
   本项目还没有一体机实测帧开销（`P4-D6f` 的 V4 未验），可能调整。
