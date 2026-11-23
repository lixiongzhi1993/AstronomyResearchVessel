# 代码审查：GPU 渲染路径（2026-11-14）

- 范围：渲染资源（贴图 / 网格 / 材质）的生命周期、主线程上传、每帧状态写入、混合与色调映射一致性
- 方法：逐条读代码到行；**未做运行时复现**（本文条目修之前必须先复现，见 [`README.md`](README.md)）
- 基准事实：KB [`06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) §4.0.3 / §7.4、
  [`05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) C30 / C49 / C50

## 0. 结论

| 级别 | 数量 | 一句话 |
| --- | --- | --- |
| P0 | 1 | 换画质后把**已释放**的旧贴图重新交回编辑器（已复现并**已修复**，见 §1.5–§1.6） |
| P1 | 3 | 穹顶 0↔1 重建且不释放（**已修复**，见 §2.5）；调试布置开关仍为 `true`（**已修复**，见 §3.1）；CMB 18 MB 贴图在主线程注册（**已修复**，见 §4.1；欠排序） |
| P2 | 4 | 探针资产进 release 包（**已修复**，见 §5.1；探针代码仍在 main）；`attach()` 不清不透明度缓存（**已修复**，见 §6.1，防御性）；色调映射不一致（**已取证并修复**，见 §7.1–§7.2，实际漏了 9 处不是 2 处）；释放顺序反了 |
| P3 | 2 | `PortholeVisual.destroy()` 同类顺序问题；加法混合下 `setOpacity` 语义未验证 |

---

## 1. P0：换画质后旧贴图被释放，但重组仍把它交回编辑器

### 1.1 代码路径

```text
UniverseStage.kt:193   val stageAssets = remember(editor) { prepareStageAssets(...) }   // skyTexture 是 val
UniverseStage.kt:272   closeSkyTexture(previousTexture)                                // previous == stageAssets.skyTexture（首次切换时）
UniverseStage.kt:338-343
                       // 注释原话：「这个 lambda 每次重组都会重跑」
                       editor.supplyAssets(stageAssets.skyTexture, catalog, deepSky)   // 又把已释放的那张交回去
PortholeEditorHost.kt:1269   texture = starTexture                                     // 无条件覆盖
```

`replaceSkyTexture` 返回旧图（`PortholeEditorHost.kt:2545-2554`），`UniverseStage.kt:272`
把它 `close()` 掉，但 `StageAssets.skyTexture` 是 `val`，指向的仍是那张**已释放**的对象；
而 `content` lambda 的重组频率由 `UniverseStage` 的其它状态（例如沉浸度 `intensity`）驱动，
所以"切画质 → 拖一下平台沉浸度滑块"就会走一次 `supplyAssets(已释放的图)`。

### 1.2 为什么现在没炸

`PortholeEditorHost.sync()` 在 `appliedSource == scan.source` 时直接返回（`PortholeEditorHost.kt:2915`），
所以当场不会重建场景。**问题被推迟到下一次场景重建**：那时 `space = PortholeSpace(content, texture, ...)`
（`PortholeEditorHost.kt:3021`）拿到的就是死贴图。

### 1.3 影响

- 换画质 → 重组 → 换房间 / 改锚点触发场景重建 → 窗外天空黑（或平台报贴图错误）
- 双关风险：`replaceSkyTexture` 的 `previous.takeIf { it !== newTexture }` 可能再次返回这张死图，
  产生第二次 `close()`（KB 里没有记录过 double-close 的后果，属**未验证**）

### 1.4 建议修法

`content` lambda 里**不要再读 `stageAssets.skyTexture`**，改成读编辑器当前持有的那张
（例如给 `PortholeEditorHost` 加 `currentSkyTexture: TextureResource?`，`supplyAssets` 只做
"第一次注入"，后续靠 `replaceSkyTexture`）。或者让 `StageAssets.skyTexture` 变成 `var`，
在切换成功那一刻改成新图。

### 1.5 复现结果（2026-11-14，模拟器 6.2.1）

已在模拟器上验到**贴图所有权链路**这一步，判据是 `System.identityHashCode` 前后比对：

```text
18:05:02.380  TEMP-P0: close texture id=237468791        ← 换 4K→2K，旧图被关闭
18:05:07.090  TEMP-P0: supplyAssets id=237468791         ← 一次重组后，同一对象被交回编辑器
18:05:14.001  TEMP-P0: 触发重组 #2（再次 supply，同 id）
```

同一次取证还确认了链条的另一半：`content` lambda **确实每次重组都重跑**
（两次重组各触发一次 `supplyAssets`，间隔 7 s，期间没有任何画质变化）。

因此本条从"代码推断"升级为：**根因 A + B 已复现**（`模拟器已验证`）。

**仍未取证**：C 步之后的画面后果 —— 本次模拟器的房间数据不可用
（`ROOM-SCAN: sense gave no WALL plane within 10000ms (state=PAUSED)`、`walls=0`），
无法触发舷窗场景重建。缺陷记录见 [BUG-0084](../bugs/BUG-0084-sky-texture-closed-then-resupplied.md)。

取证手法（临时改动，已全部撤销）：在 `closeSkyTexture` 与 `supplyAssets` 各打一行身份哈希；
换画质由 `editor.skyQuality.select(...)` 直接驱动（房间不可用时临时绕过 `flight == null` 守卫）。

**档位**：所有权链路 `模拟器已验证`；画面后果 `未验证`。

### 1.6 修复与复验（2026-11-14 18:18）

已按"最小改动"修复（`StageAssets.skyTexture` → `var`，换档成功后同步替换引用；
`content` lambda 里的 `markApplied` 改为只报一次）。复验同一条判据：

```text
18:18:15.258  TEMP-P0: close texture id=243275180        ← 旧 4K 图被关闭
18:18:15.268  TEMP-P0: supplyAssets id=97214041          ← 强制重组后交回的是**新** 2K 图
```

关闭的哈希没有再出现 ⇒ **本条 P0 已修复**（`模拟器已验证`，判据为日志身份比对）。
细节与不变式见 [BUG-0084](../bugs/BUG-0084-sky-texture-closed-then-resupplied.md) §4。

---

## 2. P1：穹顶 / 星点层每次 0↔1 都重建，且网格与材质永不释放

### 2.1 代码路径

```text
UniverseStage.kt:574-583   if (target <= 0f) { content.removeEntity(dome); dome = null; domeMaterial = null; starPoints = null }
UniverseStage.kt:596-629   createDome(): createStarfieldEntity(..., 不传 mesh) + createStarPointMesh(...)  // 现场新建
UniverseStage.kt:511-522   release(): 同样只 removeEntity，不 close
```

两处都只摘实体。而项目自己的不变式（`PortholeSpace.dispose` 文件头、`PortholeVisual.destroy` 注释、
`StarMapRig.dispose`）写得很清楚：**这些资源不在应用堆里，GC 不会碰它们，必须显式 `close()`**。

### 2.2 影响

| 项 | 单次代价 | 是否会累积 |
| --- | --- | --- |
| `MeshResource.createSphere`（穹顶球） | 冷启动 0.5 s 级（KB §7.4） | 每 0→1 一次 |
| `createStarPointMesh`（每星一个四边形） | `createWithMeshModel` 0.5 s 级 + 池占用 | 每 0→1 一次 |
| `UnlitMaterial` × 2 | 对象 + 材质资源 | 每 0→1 一次 |

沉浸度是**玩家手上的滑块**（平台 UI），拖到 0 再拖回来就是一次完整泄漏。
KB C30 记录过池子被打满后 `TextureResource.create` 直接抛 `NO_MEMORY`，
而这里泄漏的是网格，症状会晚一些才出现（重建时才失败）。

### 2.3 修法（已实施）

把球网格与星点网格提到 `StageSceneHolder` 的字段上**建一次复用**（与 `PortholeSpace.skySphereMesh`
同一模式），0→1 只做 `addEntity`；`release()` 里 close 网格与材质。穹顶材质同样缓存。
星点网格的失效判据是"星表引用变了"（换星表时 close 旧的再重建）。

### 2.4 复现方法

连续 `immersion 0 → 100 → 0` 五次，看 `dumpsys meminfo com.pico.spatial.runtime` 的
PSS / Ashmem 是否单调上升；或看日志里 `MeshResource.create*` 的耗时是否每次都出现。

### 2.5 修复结果（2026-11-14 18:24）

临时在 `createDome` 的入口打"是否复用缓存"，把沉浸度 0↔1 拖三轮：

```text
cycle 1 -> 1: reuseMaterial=false reuseSphere=false   + create starPointsMesh
cycle 2 -> 1: reuseMaterial=true  reuseSphere=true
cycle 3 -> 1: reuseMaterial=true  reuseSphere=true
```

原生资源只在第一轮创建，之后只 `addEntity` ⇒ **本条 P1 已修复**（`模拟器已验证`，判据为日志）。
取证代码已删除；池条目的绝对数值未量（模拟器不可读，KB C48）。
缺陷记录见 [BUG-0085](../bugs/BUG-0085-dome-mesh-leak-on-immersion-toggle.md)。

---

## 3. P1：`DEBUG_OBSERVATION_PORTHOLES` 仍是 `true`

```text
DebugSwitches.kt:62   const val DEBUG_OBSERVATION_PORTHOLES = true   // 注释：「验收完置回 false」
PortholeEditorHost.kt:3001   if (DEBUG_OBSERVATION_PORTHOLES) installObservationPortholes(...)
```

每局在墙上多出 **5 扇**观察舷窗（天顶 / 地面 / 左 / 右 / 后），加上前墙整墙风挡共 6 扇。
每扇窗各有一套天空层（星空球 / 星点 / 晕圈 / 星尘 / 深空 / 天体 impostor / 轨道环），
这是 KB C38 记录过 ANR 的那个场景规模。

对 GPU 渲染的影响不是"多几块玻璃"，而是**每个天空层多一份绘制与一份网格池占用**；
对验收也有影响：截到的画面里始终有 5 扇本不该存在的窗，任何"画面里多了什么"的判断都要先扣掉它。

**建议**：产品构建置 `false`；需要多窗取证时临时改回 `true` 并记一笔。

### 3.1 修复结果（2026-11-14 18:35）

- `DEBUG_OBSERVATION_PORTHOLES` 已置 `false`，注释补了"为什么必须 false / 怎么临时打开"；
- 新增 `DebugScenePlacementSwitchesTest`（`debug` 包）锁住三个**会改变产品场景**的布置开关：
  五向观察舷窗 / 多舷窗取证布置 / 悬浮对照窗；
- 反向验证过锁有效：把开关改回 `true` 后 `五向观察舷窗不得进产品包 FAILED`，构建失败。

**档位**：`JVM 已验证`（开关与锁）；有墙房间里的肉眼确认 `未验证`（本次模拟器 `walls=0`）。
缺陷记录见 [BUG-0086](../bugs/BUG-0086-debug-observation-portholes-shipped.md)。

---

## 4. P1：CMB 微波背景贴图在主线程注册（3000×1500 ≈ 18 MB）

```text
StarMapRig.kt:946-961   scope.launch { 解码在 IO → TextureResource.create(bitmap) 在主线程 }
StarMapRig.kt:946       注释：「`TextureResource.create` 只能在主线程（平台约束）」
assets/starmap/cmb-planck2013.jpg   3000×1500
```

该注释与 KB **C50** 冲突：C50 明确 `TextureResource.create(Bitmap)` **可以在后台线程**调用
（api-reference 没有 `@MainThread`，实测后台可行），主线程只需 `setBaseColorTexture` + `close(旧图)`。
项目里 `PortholeSpace` 的 `surfaceUploadExecutor`、`HudPanelAdapter.uploadAsync` 都按 C50 写的。

按 C49 的实测口径，18 MB 贴图的 `create` 落在 800 ms 级 —— 打开星图的瞬间会掉一帧到一秒。

**建议**：与 C50 对齐（后台 `create`，主线程只 `setBaseColorTexture`），并删掉那句错误注释；
若真机实测证明它必须主线程，再把 C50 的适用边界写清楚（那是平台事实，得回写知识库）。

### 4.1 修复结果（2026-11-14 18:35）

- 解码与 `create` 一起放进 `withContext(Dispatchers.IO)`，位图在 IO 内 `recycle()`；
  主线程只保留 `cmbLatch.provideTexture(...)`（= `setBaseColorTexture`）；
- 错误注释已改写，`tablet/PortholeEditorHost.kt` 里同源的"必须在渲染线程"也一并修正。

取证（临时日志）：`TEMP-CMB create on thread=DefaultDispatcher-worker-2`。

**但代价没变小**：同一次取证里单次 `create` 花了 **4735 ms**（空闲口径 800–919 ms），
因为主线程正在逐帧建沙盘网格 —— 这是 KB 新记的 **C54**。所以本条只解决了
「主线程被占 0.8 s」，**还欠一次排序**（大图注册应排在建件队列清空之后），已列为未决项。

**档位**：注册线程 `模拟器已验证`；主线程停顿的改善幅度 `未验证`。
缺陷记录见 [BUG-0087](../bugs/BUG-0087-cmb-texture-registered-on-main-thread.md)。

---

## 5. P2：探针资产与探针代码随 release 包分发

```text
app/build.gradle.kts:68        implementation(project(":editor-asset"))   // 不是 debugImplementation
app/build.gradle.kts:24        noCompress += listOf(".bundle")            // 对所有构建类型生效
universe/adapter/MaterialProbe.kt:245   const val MATERIAL_PROBE_ATTACHED = false
UniverseStage.kt:501-502       if (MATERIAL_PROBE_ATTACHED) runMaterialProbe(content)
```

`editor-asset` 的产物是**验证用**的开着色器图场景（38 KB），不是产品资产；
它以普通依赖进包，等于产品 APK 里常驻一条 `AssetBundle.load("asset://editor-asset.bundle")`
的可用路径与一份永远不用的资产。`MaterialProbe.kt` / `ParticleProbe.kt` 同理留在 `main` source set。

**建议**：`debugImplementation(project(":editor-asset"))`；探针移到 `src/debug/java`，
`UniverseStage` 里用 `BuildConfig.DEBUG` 包一层（或直接删掉调用点，探针需要时再从 git 历史取）。

### 5.1 修复结果（2026-11-14 18:45）

- 依赖改为 `debugImplementation(project(":editor-asset"))`，注释写清"这是验证资产、release 不该有"；
- `MATERIAL_PROBE_ATTACHED` 的 KDoc 补"只能在 debug 构建里打开"。

产物比对（本机已验证）：

```text
app-debug.apk              → assets/editor-asset.bundle     （在）
app-release-unsigned.apk   → 无 editor-asset 资产            （不在）
```

debug 包装机冷启无 `FATAL`。**探针代码仍在 `main`**（只去掉了资产），
搬进 `src/debug/java` 要连带删掉 `UniverseStage` 的调用点、牺牲"改一个常量就能复验"的便利，列为余项。

**档位**：打包内容 `本机已验证`；release 装机运行 `未验证`。
缺陷记录见 [BUG-0088](../bugs/BUG-0088-editor-asset-shipped-in-release.md)。

---

## 6. P2：`attach()` 不清 `appliedOpacity`，换 `content` 后穹顶可能不出现

```text
UniverseStage.kt:494-503   attach(content) { this.content = content }   // appliedOpacity 保持旧值
UniverseStage.kt:570-572   sync() { ... if (target == appliedOpacity) return }
```

如果平台在一个新的 `SpatialViewContent` 上重新走 lambda（而不是复用同一个 content），
新 stage 里没有任何穹顶实体，但 `appliedOpacity` 仍等于目标值 ⇒ `sync()` 早退 ⇒ 穹顶永远不建，
直到不透明度发生变化。

**建议**：`attach()` 里 `appliedOpacity = -1f`（`release()` 已经是这么做的），代价为零。

**档位**：`未验证`（取决于平台是否复用 content 实例，缓存命中时无现象）。

### 6.1 修复与复验（2026-11-14 18:55）

改为"换实例就整体作废"，并把旧容器上的实体一并摘掉：

```kotlin
if (this.content !== content) {
    this.content?.let { previous -> detachEntities(previous) }  // 旧容器若还活着，别两边各画一份
    appliedOpacity = -1f
}
```

`appliedEyeAnchorM` **不**清：球心是世界坐标（Stage 系），与容器无关，新穹顶建好时
`createDome()` 会照它摆位。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 临时把条件改成"恒为 true"（强制走换容器分支）+ 驱动把不透明度从 0.6 改到 0.7 | 第二次 `attach` 时 `dome=true` → 摘掉旧实体 → `sync()` 重建 → `sky dome opacity=0.7`；无 `FATAL`、无实体叠加（`DomeStarPoints` 每次重建只出现一次） | `模拟器已验证` |
| 恢复条件后装机冷启 | `sky dome OFF`，正常 | `模拟器已验证` |
| 平台是否**真会**给出新的 content 实例 | 仍未观察到：本次重启期间多次重组，`SpatialViewContent` 身份哈希始终不变 | `模拟器已验证`（结论：当前平台复用实例，本修复是**防御性**的） |

**结论**：这是**结构性兜底**，不是已复现的线上缺陷。文档见
[BUG-0089](../bugs/BUG-0089-attach-content-swap-keeps-stale-dome-cache.md)。

---

## 7. P2：色调映射的开关不一致（起初只发现曲面膜 / 球面代理，实际漏了 9 处）

全项目 12 处 `UnlitMaterial` 都写了 `setApplyToneMapping(false)`，理由是"走映射会被压暗 / 偏色"
（`universe/Starfield.kt` 第 5 条、`hud/adapter/HudMeshFactory.kt` 的表格）。
但同一条视觉链上这两处**没有关**：

| 文件 | 材质 | 关色调映射 |
| --- | --- | --- |
| `universe/PortholeSpace.kt`（星空球 / 星点 / 晕圈 / 深空 / 星尘 / 轨道弧） | Unlit | ✅ 全部关 |
| `surface/adapter/SurfaceViewAdapter.kt:169` `createSurfaceViewMaterial` | Unlit TRANSPARENT | ❌ 未关 |
| `surface/adapter/SphereProxyAdapter.kt:88` `createSphereProxyMaterial` | Unlit OPAQUE | ❌ 未关 |

后果的形态是"行星边缘对不上夜空"：地表贴图被映射压一次，背后的银河带没被压，
两者在地平线 / 晨昏线交界处的亮度差会跳一下。

不能断定是缺陷：平台的默认值本文没有核实，两处也可能是**有意**走映射（见 BUG-0078 表格第 4 条的讨论）。
**待核对**，判据是一次 A/B：同一天体、同一视角，只改这一行，比较行星与相邻星空的亮度差。

### 7.1 取证结果（2026-11-14 19:09）

**平台默认值 = `true`**（`isApplyToneMapping()` 读回，OPAQUE 与 TRANSPARENT 都是），
所以"没写"就是"走映射"，不是"等同默认关"。

同帧 A/B（探针 `universe/adapter/MaterialProbe.kt` 的 `runToneMappingProbe`：眼位正前方 0.55 m
并排两块 0.22 m 四边形，同贴图 6 档灰竖条，左 = 开 / 右 = 关）：

| 输入 sRGB | 开映射输出 | 关映射输出 | 比例 |
| --- | --- | --- | --- |
| 255 | 205 | 255 | 0.80 |
| 200 | 176 | 200 | 0.88 |
| 150 | 129 | 150 | 0.86 |
| 100 | 71 | 100 | 0.71 |
| 50 | 22 | 50（按恒等推定） | 0.44 |
| 12 | 2 | 12（按恒等推定） | 0.17 |

**差异不是"偏一点"，是中灰掉 30–70%、近黑掉到 1/6** ⇒ 判为缺陷。

### 7.2 修复结果（2026-11-14 19:12）

按符号全域搜了一遍，**本文原来的数字是错的**：全项目 40 处 `UnlitMaterial` 创建里，
修复前 31 处显式关、**9 处没关**（本文只点出 2 处，漏了窗框降级分支、平板背板降级分支、
星图桌支臂 / 背板、雷达屏兜底、两处探针）。9 处全部补上 `setApplyToneMapping(false)`。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 平台默认值 | `true` / `true` | `模拟器已验证` |
| 同帧 A/B | 见上表 | `模拟器已验证` |
| 修复后静态复查 | 40 处创建全部显式（只剩 1 处是注释里提到符号） | `模拟器已验证` |
| 行星画面人眼 A/B | 房间扫描本次 `PAUSED`（`ROOM-SCAN: loaded none://no-wall`），构造不出行星窗 | `未验证` |

**结论**：机制与量级已证实，修复为"统一口径"的机械改动；**行星窗的人眼效果仍未取证**。
文档见 [BUG-0090](../bugs/BUG-0090-tone-mapping-inconsistent-across-unlit-materials.md)，
平台事实见 KB C56。

---

## 8. P2：`StarMapRig.dispose()` 的释放顺序反了

```text
StarMapRig.kt:289-292   close(dotSpriteTexture) / close(fogSpriteTexture)
StarMapRig.kt:294       close(fogMesh)
StarMapRig.kt:295       content.removeEntity(rigRoot)     ← 实体晚于资源被关
StarMapRig.kt:297-299   close(dotsMesh) / close(shipMesh) / close(cmbTexture)   ← 这几个顺序对了
```

同一函数里两种顺序并存，说明这不是有意为之。项目里正确的写法在 `PortholeScene.removeUniverseWorld`
（"**先通知实现方清引用，再删实体**"，BUG-0027）。虽然同一调用栈里不会插进一帧渲染，
但"材质/网格还在被实体引用时关闭"是项目自己列为不变式的东西，混着写迟早会被抄进真正跨帧的路径。

**建议**：统一成 先 `removeEntity` → 再 close 全部资源。

### 8.1 修复结果（2026-11-14）

`StarMapRig.dispose()` 重排为 **① 取消后台任务 → ② 清 `buildQueue` → ③ `removeEntity(rigRoot)`
→ ④ 逐个 close 六份原生资源（并置 `null`）**，与 `PortholeScene.removeUniverseWorld` 同一口径；
同时补上"关完置 null"，让重复调用只剩判空（原来第二次调用会对已关句柄再 close 一遍，
靠 `runCatching` 吞掉）。全项目按符号复查（`close()` 出现在 `removeEntity` 之前的模式）
**只剩这一处**，没有别的反序站点。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |
| 符号复查（`close()` 先于 `removeEntity`） | 0 处（修复前 1 处） | `模拟器已验证`（静态） |
| 星图开合 ×5 后进程内存 / 日志 | 未跑 | `未验证` |

文档见 [BUG-0091](../bugs/BUG-0091-starmap-dispose-closes-resources-before-detach.md)。

### 8.2 顺带发现：`StarMapRig.dispose()` 根本没有调用者（**已修复**）

修顺序时按符号追了一遍调用链：

```text
StarMapRig.dispose()            ← 只有 StarMapSandboxHost.dispose() 调
StarMapSandboxHost.dispose()    ← 全项目 0 处调用（修复前）
PortholeEditorHost.dispose()    ← 只放 space / tablet / HUD，没放星图桌
                                  （`starMapScope` 也从未 cancel）
```

而 `PortholeEditorHost` 是 `remember(context)` 造、`DisposableEffect` 里 `editor.dispose()` 收
（`UniverseStage.kt:178/216`）⇒ **每次进出 Stage 都是一轮新的宿主**。于是星图桌的
`dotsMesh` / `fogMesh` / `shipMesh` / 点与雾的 sprite 贴图 / 3000×1500 的 CMB 贴图（≈18 MB，
KB C54）**从来没有被显式 close**，`starMapScope` 里跑的星表解析与 CMB 解码也可能比宿主活得久。

`PortholeEditorHost.kt:306` 的注释写着"`dispose()` 里跟着 `starMapHost` 一起取消"——
**这句话描述的行为不存在**，属于"注释写了对的实现没写"这一类。

**修复**（`PortholeEditorHost.dispose()`，插在 `space?.dispose()` 之前）：

```text
starMapScope.cancel()
runCatching { starMapHost.dispose() }
space?.dispose()
```

同时 `StarMapSandboxHost.dispose()` 原来只是把 `panelBackplate` / `consoleArm` 置 `null`，
**实体没销毁、两份网格与材质也没 close**；现在补成「`removeEntity` → `destroy()` → `close()`」，
并把资源本体记在字段里。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `StarMapSandboxHost.dispose()` 调用点 | 修复前 0 处 → 修复后 1 处（`PortholeEditorHost.dispose()`） | `模拟器已验证`（静态） |
| `assembleDebug` / `testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |
| 进出 Stage ×10 的原生内存斜率 | 未跑（平台可能在 `space.dispose()` 时连带回收，**泄漏量未定**） | `未验证` |

文档见 [BUG-0092](../bugs/BUG-0092-starmap-teardown-never-wired.md)。
**遗留取舍**：星表缓存"跟宿主走"还是"跨 Stage 复用"没有拍板；本次按"跟宿主走"收尾，
若以后要复用，应把缓存提到 Application 级，而不是放弃 cancel。

---

## 9. P3：`PortholeVisual.destroy()` 同类顺序

```text
PortholeVisual.kt:233-241   face?.close() / band?.close() / outlineLine?.close() / handleMesh?.close()
PortholeVisual.kt:249-253   ownedMaterials.forEach { close() }
PortholeVisual.kt:254       root.destroy()
```

与第 8 条同一形态。`face` / `band` / `outlineLine` 是 `PortholeSurface`（内部持有 mesh），
它们的实体是 `root` 的子节点。同栈内无帧，风险与第 8 条同级。

**已修复（2026-11-14）**：`destroy()` 重排为「① `root.destroy()` → ② 三份网格 `close()` +
小球实体兜底 `destroy()` + `handleMesh.close()` → ③ `ownedMaterials` 逐个 `close()`」，
结束时字段全置 `null` / `clear()`。这个函数同时服务"删窗"与"**换墙重建**"
（`PortholeScene.ensureVisual`），后者会反复执行，所以它比第 8 条更值得统一。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 符号复查（`close()` 先于 `destroy()` / `removeEntity`） | 修复后全项目真实反序 0 处 | `模拟器已验证`（静态） |
| `assembleDebug` / `testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |
| 删窗 / 换墙 ×3 冒烟 | 未跑（本次模拟器空间内容未完成组合） | `未验证` |

文档见 [BUG-0093](../bugs/BUG-0093-porthole-visual-destroy-closes-before-entity-destroy.md)。

---

## 10. P3：加法混合下 `setOpacity` 的语义未验证

`universe/SkyBackdropCover.kt:66-78` 用 `material.setOpacity(clamped)` 驱动闪光壳淡入，
而这条材质是 `BlendingMode.ADD`，文件头同时写着"加法层即使 opacity=0 也仍会被提交"。

两句话可以同时成立（提交 ≠ 可见），也可以意味着 **ADD 完全不看 opacity** ——
若后者，0.3 s 的闪光是硬弹而不是渐亮。项目里星尘亮度是刻意用**基色**调节的
（`PortholeSpace.applyDustIntensity`，注释写明"亮度放材质基色"），说明这个坑当时被绕开过，
但没有留结论。

**待核对**，判据：一张 ADD 四边形，`setOpacity(0.1)` 与 `(0.9)` 各截一帧，比较像素亮度。
若加法不吃 opacity，就改成写基色（与星尘同一条路子），并把结论回写 KB。

### 10.1 取证尝试（2026-11-14 20:20，**未取到数**）

按上面的判据写了探针 `MaterialProbe.runAdditiveOpacityProbe`（默认关）：黑色不透明底板 +
一排四块同色加法四边形（opacity 0.1 / 0.35 / 0.7 / 1.0）+ **一块不透明纯绿对照组**
（用来区分"加法层画不出来"和"整组实体没进场景"），四个朝向各一组（探针只拿得到位置、拿不到头姿朝向）。

结果与三条教训：

| 观察 | 结论 |
| --- | --- |
| 冷启后 `am start` 只出 `RES:` 一行，应用停在 2D 脚手架首页 | 必须点「调试：进入场景」按钮才开场景（KB **C57**） |
| 探针日志打印「已就位」，但截图里红/绿像素占比都是 **0.000%**，连黑色底板都找不到 | 探针**没有出现在画面里**；不透明对照组同样没有 ⇒ 不是"ADD 不画"这一层的问题 |
| 「只开加法」与「加法+色调」两帧逐像素求差，差异只在 y>1536 的 2D 面板带 | 头部视野区两帧**完全相同** ⇒ 两种解释无法区分：实体没进场景 / 空间层没进 screencap |

探针代码保留（默认 `ADD_OPACITY_PROBE_ATTACHED = false`），下次能直接复验；
本条**仍然是 `未验证`**，审查结论不变：`SkyBackdropCover` 的 0.3 s 闪光**可能**是硬弹。

### 10.2 补证（2026-11-14 20:20–21:00）：空间层通道没问题，**mesh 实体没进画面**

按「用一个已知会渲染的对象做取色对照」的思路重测，结论分三层。

**第一层：截图通道本身是好的**

| 操作 | 结果 | 说明 |
| --- | --- | --- |
| 打开系统设置页 | 整帧 **32.32%** 像素变化 | 截图通道能反映界面变化 |
| 同会话连拍两帧（场景静止） | 逐像素 **0.00%** | 场景静止时画面确实是静态的，不是"拍不到变化" |
| `tablet hide` ⇄ `tablet show` | **51.22%** 像素变化（bbox `y=856..2063`） | **空间里的 2D 面板（`WindowContainer`）确实进了截图** |

**第二层：所有 mesh 实体都没有进画面**

| 参照物 | 摆位 | 结果 |
| --- | --- | --- |
| 捕获参照板（新增，见下） | 2 m 品红 @1.0 m / 1 m 青 @2.0 m / 0.22 m 黄 @0.55 m，`OPAQUE` + 剔除关 + 映射关 | 品红/青/黄 **各 0 像素**（冷启前后、`adb screencap` 与 `adb emu` 两种通道都一样） |
| 锚点模型（GLB） | `nav anchor show` ⇄ `hide`，位置 `(0, 1.32, −0.80)` | **0 像素**差异 |
| HUD 四面板 | `hud expand`（开合 1.00）⇄ 收起 | **0 像素**差异（该状态下日志自己写着「无贴图 无内容」，只能算弱证据） |
| 星图桌（GLB）、穹顶 | 场景默认 | 帧里找不到（穹顶 `skyDomeOpacity=0`，本就不建） |

跨会话再比一次也不成立：`ref-tone.png`（探针开）与 `ref-off.png`（探针关）之间的 6.12% 差异
**不含** 6 档灰（255/205/200/176/150/129/100/71/50/22/12/2 的像素计数两帧几乎相同），
所以那差的是星图/HUD 的会话状态，不是探针。今天 19:02 的 `.tmp-shots/tone-ab3.png` 里
6 档灰各约 11 万像素 —— 同一通道**当天早些时候能截到 mesh**，说明这是**状态相关**的，不是通道能力问题。

**第三层：两条新平台事实（解释"为什么探针摆不到视野里"）**

- **KB C58**：模拟器相机在 **`(0,0,0)`**（`pico-cli camera get`），而应用侧假想眼位是 `(0,1.6,0)`。
  按"眼位"摆的探针在 0.55 m 外仰角约 71°，落在竖直视野外 ⇒ 20:20 的加法探针、20:33 的色调探针
  两次都"日志说已就位、画面里没有"。
- **KB C59**：`adb shell screencap` 可能给**残缺帧**（alpha=0 占 77%，只有应用 2D 面板带是 alpha=255），
  同一时刻 `shot.py --method emu` 给的是全帧合成图。判据：**alpha≠255 的大片区域 = 这一帧没有 3D 层**。

**顺带修掉的取证阻塞**：`DebugCommandServer` 的指令只在 `advanceFlight()` 里 drain，而没有飞行会话时
帧循环直接 return ⇒ `panel hide` / `tablet hide` / `hud hide` 永远排队，`shot.py --hide-panels` 静默失效
（KB **C60**）。已改成组合根每帧无条件 `drainDebugCommands()`（BUG-0094），本次 §10.2 的 A/B 就是靠它做的。

**结论与遗留**

- 第 10 条（ADD × `setOpacity`）**仍然 `未验证`**：不是通道问题，而是**探针所在这一层 mesh 没出现在画面里**；
- **未核实**：为什么 `content.addEntity` 出来的 mesh 一个都不显示，而同场景的 `WindowContainer` 面板正常。
  这是本轮最重要的遗留项 —— 若它是真回归，整个游戏画面（舷窗 / 星空 / 星图桌）在模拟器上都不可见。
  下次排查顺序：①先确认是否与我今天改的 `attach()` / 帧循环 / dispose 有关（回退 `LaunchedEffect(Unit)` 之外的三处）；
  ②用 `nav anchor pos 0 0 -0.8`（相机原点高度）再测一次 GLB；③必要时在 `SpatialView` 的 `content` lambda 里
  加一块**唯一颜色**的小板子并连拍，确认是"没画"还是"画在视野外"。

---

## 11. 建议的修复顺序

1. ~~第 1 条（P0）—— 死贴图，一次重组就可能踩到~~ **已修复（2026-11-14）**；
2. 第 2 条 + 第 3 条（P1）—— 泄漏与"产品包里带 5 扇调试窗"，改动都很小。
   ~~第 2 条（穹顶 0↔1 泄漏）~~、~~第 3 条（调试布置开关）~~ **均已修复**（§2.5 / §3.1）；
3. 第 4 条（P1）—— 后台注册，与 C50 对齐；~~已修复（§4.1）~~，但**还欠排序**（见 KB C54）；
4. 第 5–8 条（P2）—— 打包、早退、色调映射 A/B、释放顺序。~~第 5 条（探针资产）已修复（§5.1）~~、
   ~~第 6 条（`attach()` 缓存）已修复（§6.1，防御性）~~、~~第 7 条（色调映射）已取证并修复（§7.1–§7.2）~~、
   ~~第 8 条（`StarMapRig.dispose()` 顺序）已修复（§8.1）~~、~~顺带查出的"星图桌收尾未接线"也已修复（§8.2）~~；
5. 第 9–10 条（P3）—— 顺序统一与语义核对。~~第 9 条（`PortholeVisual.destroy()`）已修复（§9）~~；
   第 10 条（ADD 与 `setOpacity`）探针已写好但**未取到数**（§10.1 / §10.2：通道正常、`WindowContainer` 面板可见，
   但探针所在的 mesh 层没进画面，仍未定位）。

## 12. 本文的边界

- **P0 已修复并复验**（§1.6，判据为日志身份比对）；其**画面后果**（死图真的绑到窗上那一帧）仍未取证；
- **P1 第 2 条（穹顶 0↔1 泄漏）已修复并复验**（§2.5），但**泄漏的绝对数值未量**；
- **P1 第 3 条（调试布置开关）已修复**（§3.1），JVM 锁能拦住复发；
- **P1 第 4 条（CMB 主线程注册）已修复**（§4.1），但只解决了主线程占用，**总成本仍待排序优化**（KB C54）；
- **P2 第 5 条（探针资产进 release）已修复**（§5.1），探针代码仍在 `main`，release 包未上机；
  **P2 第 6 条（`attach()` 缓存）已修复**（§6.1），但触发条件（平台给新 content 实例）在模拟器上
  **从未观察到**，属防御性修复，用强制分支做过路径冒烟；
  **P2 第 7 条（色调映射）已取证并修复**（§7.1–§7.2），机制与量级是模拟器实测，
  但**行星空窗的人眼效果未取证**（房间扫描 `PAUSED`）；
  **P2 第 8 条（`StarMapRig.dispose()` 顺序）已修复**（§8.1），属静态不变式统一，
  星图反复开合的内存曲线未量；顺带修掉的**星图桌收尾未接线**见 §8.2（BUG-0092），同样未量泄漏斜率；
  第 9 条（`PortholeVisual.destroy()` 同形态）**已修复**（§9），删窗 / 换墙冒烟未跑；
  第 10 条（ADD 与 `setOpacity`）**仍未取到数**（探针已写好，见 §10.1 / §10.2）；
  遗留：**mesh 实体在模拟器画面上不可见**（`content.addEntity` 的四边形 / GLB 锚点模型都 0 像素），
  而 `WindowContainer` 面板正常 —— 见 §10.2 末段，未定位，优先复查。
- 没有审 `navigation/StarDustField`、`surface/TerrainSurfacePainter` 的**算法正确性**（那是数值审查，不是 GPU 审查）；
- 没有审真机行为：本文全部结论只对模拟器成立；
- 没有量化帧预算：模拟器 GPU 利用率不可读（KB C48），任何"占多少 ms"的数字都只能来自 CPU 侧计时。
