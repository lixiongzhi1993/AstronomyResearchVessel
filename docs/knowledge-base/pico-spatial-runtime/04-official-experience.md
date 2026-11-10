# 官方经验库（32 条）提炼 —— 含对本项目的映射

- 来源：官方 agent-vault 6.1 `experience/`（32 条经验条目 + 6 个索引文件）
- 原始条目字段：`severity` / `confidence` / `applies_to` / `related_experience`
- 档位：**官方文档（未实测）**。官方自己标的状态是 `draft`，`confidence` 多为 `medium`
  ——**它们是"官方认可的假设"，不是"实测结论"**。落地前照旧要么实测，要么标注未验证。

> 原文位置：`E:\PicoKnowledge\pico-sdk\6.1\agent-vault\spatial\experience\`
> 检索入口先看 `experience/index.md`（带 ID / tags / last_verified 的总表）。

---

## 1. 分类索引

| 类别 | 条数 | 一句话主题 |
| --- | --- | --- |
| `pitfalls` 坑 | 15 | 一类可复用的失败模式或错误假设 |
| `debugging` 诊断 | 6 | 一类现象 + 如何确认根因 |
| `patterns` 模式 | 3 | 推荐做法 |
| `tradeoffs` 取舍 | 1 | 两种方案按语义选 |
| `checklists` 清单 | 7 | 诊断流程的步骤清单 |

每条下面标了 **对我们意味着什么**（只有做过映射的才写，没写的是当前不涉及）。

---

## 2. 主线程与帧驱动（应用侧，最常踩）

### 2.1 不要每帧提交未变化的 ECS 值
`only-submit-materially-changed-ecs-values` · severity **high** · `SPR_sync_time`

- **错误假设**：用同样的值再 set 一次是免费的，或者引擎会自动去重。
- **为什么不是**：高频 ECS 写入会产生**客户端提交 + Binder + 引擎侧同步**工作，
  即使值是冗余的。传输与合并策略是内部实现，应用只能控制"改不改、改多频"。
- **迹象**：每帧大量 entity sync 消息；Binder 与同步开销随属性更新频率涨。
- **做法**：写之前先比较（浮点给有意的容差）；非关键状态降频；验证提交数、
  Binder 工作、`SPR_sync_time` 与帧表现同窗口下降。
- **对我们**：`StarLayer.applyLayout` / `applyRotations` 每帧写 3 个实体的位置、
  缩放、四元数。**天球方向不变时位置其实不变**（只随 `skyRotation` 与 `eye` 变），
  可以只在 `skyRotation` 或 `eye` 真的变化时重摆。这是本轮最直接可改的一处。

### 2.2 不要在每帧热路径里分配托管对象
`avoid-per-frame-managed-allocation` · **high** · GC

- **迹象**：`GC` / `artAllocObjectWithAllocator` / `FullSuspendCheck` 与坏帧重叠；
  `dalvik_heap_alloc` 与 GC 次数随负载上升。
- **做法**：复用自持有的 buffer / 数组 / builder；去掉每帧的集合管道与临时 lambda；
  池化要有界且状态全重置；比较分配速率、停顿时长、帧节奏的前后值。
- **重要限定**：**托管对象复用 ≠ 原生资源复用**。缓存一个 wrapper 不证明
  ECS / 音频 / GPU 资源被复用。
- **对我们**：`placementOf` 已经是纯标量运算、不建临时集合（交接里明确写了）。
  新增代码要保持这条；`StarPlacement` 是 data class，每帧 new 一次算小量，
  但**不要**在热路径里做 `map`/`filter`/`toList`。

### 2.3 不要压垮驱动帧的回调
`do-not-overload-frame-driving-update-callbacks` · **high**

- **错误假设**：每帧做一次的事都该放进帧驱动回调；或存在一个对所有设备通用的毫秒预算。
- **为什么不是**：动画、物理、分配、同步加载、锁、业务逻辑**共用同一条关键路径**，
  合计的 Running + 阻塞时间一旦超过当前帧间隔，下游那一帧就补不回来。
  盲目挪动线程亲和的 SDK 调用会破坏正确性。
- **做法**：量出实际帧间隔，让真正的 producer 低于预算；只在**保住线程亲和与提交顺序**
  之后才搬批量工作。

### 2.4 先确认帧时间的参数语义，再改更新逻辑
`validate-frame-time-parameter-semantics`（checklist）· **high**

- **铁律**：**绝不从参数名推断时间语义**。先确定来源时钟、单位、单调性、第一帧值。
- **要查**：绝对时间 / 已过时间 / 帧间隔 / 截止时间？单位和实际帧间隔对得上吗？
  暂停-恢复后会怎样？回调所在线程与节奏和真正的 producer 一致吗？
- **失败处理**：拿不到来源证据时，**连续打值 + 帧时间戳**，结论保持"暂定"。
  **不许**只凭参数名就上线物理或运动修复，也不许用任意系数去凑。
- **对我们**：`FlightSession` 的 `dt` 用了 `MAX_STEP_SECONDS = 0.1` 截断。
  官方这条正好支撑我们的做法——**截断本身是防止"一秒一帧"把模拟冲出界**的手段；
  但也意味着**模拟时间会慢于墙钟**（C31 已实测约 10%）。两者是同一件事的两面，
  以后不要再把它当 bug 去"修"。

### 2.5 避免主线程上反复的 Binder IPC
`avoid-main-thread-binder-ipc` · **high**

- 同步 Binder 调用与回复可能让主线程 Running 或阻塞超预算。
- **限定**：调用次数多本身不是因，必须定位到具体操作、线程状态、同窗口帧影响。
  **应用侧改动不保证内部 Binder 合并。**
- **对我们**：每帧写 ECS 正是这条路（见 2.1）。

### 2.6 Compose 重组会和帧驱动抢主线程
`compose-recomposition-can-compete-with-frame-driving-work` · **high**

- **迹象**：`Recomposer:recompose` / `Compose:applyChanges` / `Compose:recompose`
  与长帧重叠；更新逻辑**每帧写状态**即使值没变。
- **做法**：收窄状态读写范围；只在值**实质变化**时提交；测量过的重复计算用
  `remember` / `derivedStateOf`；把非 UI 的批量工作搬出 composable，
  **同时保住 SDK 的调用路径与线程约束**。
- **限定**：不是所有重组都是"重组风暴"，不能从类名推断帧的归属。
- **对我们**：HUD 三行 + 档位梯 + 跃迁面板都在 Compose 里，若每帧写一个
  含速度/航程/倒计时的 `mutableState` 就会每帧整片重组。**只在文本真的变了时写**
  （字符串相等判断），显著降频。

---

## 3. 渲染与 GPU

### 3.1 透明叠加（overdraw）要单独怀疑
`diagnose-spatialruntime-fillrate-and-overdraw-bottlenecks` · **high**

- **不要只凭"GPU 忙"下结论**：要满足"片元压力与坏帧重叠 + 几何量不足以解释 +
  透明内容的 A/B 能改善帧节奏"三条。
- **做法**：视觉允许时用 **Opaque / Masked**；收紧透明贴图边界或源几何；
  减少粒子数量 / 生命期 / 发射率 / 重叠时长。
- **不许**：把"改引擎内部 pass 合并 / render target 复用"当应用侧修复。
- **对我们**：日冕 + 日珥 + 天体都是**半透明加法层**，而且**始终正对眼睛**
  = 始终覆盖较大的屏幕面积。这是本项目 overdraw 的主要来源。
  优化方向：收紧板的实际边长（现在 `coronaHalfSizeM = R / DISC_EDGE_RATIO`，
  若贴图里圆面占比小可以考虑裁剪几何），而不是加特效。

### 3.2 稳态的逐像素着色复杂度
`reduce-steady-per-pixel-shader-complexity` · **high**

- **区分两件事**：**首次编译**（一次性 CPU 成本）与**稳态逐像素成本**（每个覆盖像素都付）。
- **做法**：编译与几何/overdraw 都不是主因时，去掉不必要的 ShaderGraph 工作；
  内容不需要光照就用 `UnlitMaterial`。
- **对我们**：星点、日冕、日珥本质是"自发光"，**应当走 Unlit / 自发光**，
  不要挂 PBR。这条与 `StarAppearance` 的定位一致，需在真机 Trace 上确认。

### 3.3 着色器与管线编译停顿
`diagnose-spatialruntime-shader-and-pipeline-compilation-stalls` · **high**

- **迹象**：材质/场景**第一次出现**时卡一下；引擎侧出现长 `compilePrograms2` /
  `CreateGraphicsPipeline` / `glCompileShader` / `glLinkProgram`。
- **做法**：把资源加载提前；减少重复的材质配置。
- **不许**：承诺直接控制引擎的缓存填充或编译调度。
- **对我们**：抵达时"目标恒星从 0.06 放大到满尺寸"如果引入**新的材质变体**，
  第一次会卡。做法是**预加载期就把材质准备好**，别在放大那一帧首次创建。

### 3.4 DrawCall 提交开销
`reduce-spatialruntime-draw-call-submission-overhead` · **high**

- **错误假设**：共享 mesh / material 引用就自动合批；draw call 高就一定是 GPU 几何瓶颈。
- **做法**：把高 renderable 数与引擎 **CPU 提交**窗口对齐后再优化；
  兼容的相同 mesh 用 `MeshInstancesResource`；只在"不需要独立交互/状态"时合并。
  合并会破坏独立交互、动画、裁剪。
- **对我们**：星点是同一个 mesh 的 N 份 → 应走实例化；舷窗/舱壁若有重复构件同理。

### 3.5 场景复杂度过高
`diagnose-spatialruntime-scene-complexity-gpu-pressure` · **high**

- **不要**把 draw call / 三角面指导值当成**通用失败阈值**——要在**同一个内容密集窗口**里
  把几何峰值、GPU 压力、坏帧三者对齐，再用 A/B 确认是哪个资产/变量。
- **注意**：整段录制的平均值会掩盖只在某个场景/转场里出现的严重瓶颈（见 §6.1）。

### 3.6 Alpha Clip vs 透明混合（取舍）
`choose-alpha-clipping-or-transparent-blending-by-opacity-semantics` · medium · **zh-CN 原文**

- **判据不是"贴图有没有 Alpha"，而是"最终视觉要不要连续半透明"**。
- **Masked Blending / AlphaTest / Alpha Clip**：低于阈值的像素丢弃，其余**写深度**。
  适合树叶、草、栅栏等**二值镂空**。优点：交叉面片与视角变化下遮挡稳定。
- **Transparent Blending + 排序**：适合玻璃、烟雾等**连续半透明**。
  代价：普通透明混合**通常不写深度**，依赖对象级排序，**无法保证像素级遮挡正确**。
- **不要**用反复调 `render order` 去修交叉面片的遮挡——那只对部分视角有效。
- **对我们**：光晕/日珥是加法混合的连续亮度，属于"真半透明"，走 Transparent 是对的；
  但**如果再出现"侧看变线、穿帮"就不要再调 render order**，
  应当回到"法线正对眼睛"这条几何解法（已在 `.cursor/skills/spatial-app-dev` §五）。

---

## 4. 资源与内存

### 4.1 持久资源与瞬时渲染内存分开算
`budget-persistent-mesh-and-texture-memory` · **high** · `TextureCreateOption`

- **错误假设**：GPU 内存高都是贴图问题；共享一个引用就证明只存一份。
- **做法**：按可见角色定尺寸、用文档化压缩格式、远处内容准备 LOD、
  按实测用途配 `TextureCreateOption`。
- **迹象**：`Mesh Memory` 随 `3D Mesh Vertex Count` 上升；`Texture Memory` 在资产加载稳定后仍高。
- **对我们**：KB C30 那一串"空间渲染资源池耗尽"正是这条的另一面：
  **池子在引擎进程里**，我们只能控制"申请多大、申请几次"。
  4K 银河带（33 MB，含 mipmap 43 MB）换成 2K 版本是最直接的降本手段。

### 4.2 冷启动不要同步加载资产
`avoid-synchronous-asset-loading-on-cold-start` · **high** · `Entity.loadSuspend`

- 冷加载 = 磁盘 I/O + 解码 + 解析 + mesh/纹理创建 + 下游资源准备。
  同步压在主线程上，启动卡顿与 ANR 风险随资产规模上升。
- **只加载首屏必需内容**，其余走异步。

### 4.3 大型 AssetBundle 异步加载（模式）
`load-large-or-complex-assetbundles-asynchronously` · **zh-CN 原文**

- **不能靠文件名或总体积判断耗时**——成本来自内部各类资源的解析/创建/初始化数量级叠加。
- 只有"足够小 + 在目标设备实测过 + 阻塞时间有明确上界"才考虑同步加载。
- **绝不在 UI 主线程同步加载复杂场景资源。**

### 4.4 ShaderGraph 的 PSO 预热要进冷加载预算（模式）
`budget-shadergraph-warm-up-in-assetbundle-cold-load-paths` · **zh-CN 原文**

- ShaderGraph 首次使用要**预热并生成 GPU Pipeline State Object**，这段耗时**计入
  AssetBundle 加载**。所以"没报错但第一次加载明显停顿"是正常现象。
- 预热后通常不重复；**但 ROM 升级后系统会自动重编译**，升级后首次使用**又要预热一次**
  —— 升级前的热加载表现**不能代表**升级后的第一次启动。

### 4.5 不要从 API 形状推断性能
`do-not-infer-performance-from-api-shape` · **high**

- 方法名像"可复用/异步/缓存/池化"**不证明**原生行为。公开对象可能隐藏进程边界、
  原生分配、拷贝、编译、事件驱动生命周期。
- **要求**：先定义"哪个引擎计数器或 Slice 必须变化"，再做受控前后对比。
  读代码只建立假设，不是测量到的因果。
- **对我们**：这条最该贴在脑子里——我们有很多"看起来只是一次赋值"的 ECS 调用。

### 4.6 不要臆测引擎 render target 内部
`do-not-prescribe-spatialruntime-render-target-internals` · **high**

- 观测到某个内部 render target 名字或 GPU 内存高，**不给出任何应用侧控制权**
  （池化、复用、格式、大小、生命期、pass 合并都由引擎拥有）。
- **做法**：只挑**文档里真实存在**的光照/阴影/材质/特效控制去做单一变量测试；
  否则**停在测量**，不要发明"引擎级修复"。

---

## 5. 生命周期与场景图

### 5.1 运行时创建的 Entity 必须有明确的所有者
`give-runtime-entities-explicit-lifecycle-ownership` · **high** · `SpatialContainer.removeEntity`

- **错误假设**：丢掉应用引用、隐藏实体、换场景，就会自动释放客户端与引擎资源。
- **为什么不是**：实体可能仍注册在容器里或被应用状态持有 → `entityCount` 与内存
  **跨生成/销毁循环单调上涨**。**无界池只是把泄漏改了名字。**
- **做法**：创建时定义所有权；生命期结束时 `removeEntity`；
  用池就要**有界 + 组件状态全重置**；在**重复生命周期循环**里量计数与内存，
  不要只看稳态。

### 5.2 场景图要有界
`keep-spatialruntime-scene-graphs-bounded` · **high** · `SPR_traverse_time`

- **错误假设**：隐藏的实体不受遍历影响；实体总数能证明瓶颈；层级深就一定贵。
- **实际**：引擎可能对部分节点做可见性/排序/变换等层级工作，**范围取决于实现与场景状态**。
- **做法**：生命期结束就移除；池要有界；避免把不必要的骨骼/动画子节点暴露成实体；
  **只按前后 Trace 证据**去扁平化被指认的层级。

### 5.3 物体不要长期骑在 Volumetric 边界上
`avoid-leaving-objects-partially-outside-volumetric-windowcontainer-bounds` · medium · **zh-CN 原文**

- **三态要分清**：
  | 状态 | 是否有边界相交裁剪 |
  | --- | --- |
  | 完整在 Volume 内 | 无 |
  | **部分跨出 Volume** | **有，额外开销** |
  | 完整在 Volume 外 | 无（但不代表其他阶段零成本） |
- **注意**：自动裁切是**视觉正确性机制**，不等于裁剪路径免费。
- **做法**：稳定布局让物体完整在内；要完整显示就**扩大容器**而不是靠持续裁剪；
  查动画/缩放/父级变换的**最大范围**；必须穿越时缩短相交时间与相交物体数；
  按"完整在内 / 部分相交 / 完整在外"三种状态分别测量。
- **对我们**：整墙舷窗 + 天体 + 舱壁都在 Volumetric 容器里时，
  **天体放大到 14° 半角时最容易骑在边界上**。这与"抵达扑面动画"直接相关，
  真机必须量一次"放大过程中有没有部分跨越"。

---

## 6. 调试方法论（7 条清单的实质）

### 6.1 按**局部时间窗**分析，不要用整段平均值
`analyze-performance-by-local-time-windows`

- 整段录制的平均**会掩盖**只在一个场景/转场/粒子爆发/加载阶段出现的严重瓶颈。
- 做法：把录制切成局部阶段，把压力与坏帧对齐。

### 6.2 先排**全局**瓶颈，再进分类诊断
`triage-global-bottlenecks-before-category-diagnosis`

- **先找"最早变慢的那一段"**，并在**同一个坏帧窗口**里把主要资源域都排一遍。
  **下游在等**、**计数器高**都不自动等于根因。
- 适用于：一段录制里有多个可疑瓶颈；客户端与引擎帧率不一致。

### 6.3 先映射"帧的产出者与交接"，再搬动更新工作
`map-frame-producers-and-rendering-handoffs`

- **不要**从回调或类名推断渲染归属。**画面出来了但可疑回调看起来是空的**这种情况真实存在。
- 要确立：活跃的 producer、consumer、线程、节奏、以及客户端到引擎的交接点。

### 6.4 每次优化后**重排**剩余瓶颈
`reassess-residual-bottlenecks-after-each-change`

- 一次成功的优化会**改变瓶颈地形**。改完要比较等价的窗口并重新排序，
  **不要继续优化刚改善的那一类**。

### 6.5 按"证据增益"挑实验，不要按熟悉度
`select-performance-experiments-by-evidence-and-information-gain`

- 先把坏帧窗口里有证据支持的假设排序，再选**最小的可逆 A/B**、
  最能区分前两名候选的那个。**不要一次动多个变量。**

### 6.6 物理碰撞配置清单
`physics-collision-configuration-and-performance-checklist` · **zh-CN 原文**

- **动态刚体只用**：基本体、复合基本体、凸包 —— **绝不搭配静态网格碰撞体**。
- 精度允许时优先复合基本体；限制网格碰撞体的**面数、数量、同步 cooking**；
  碰撞事件精度降到业务所需最低。
- 注意：非法组合、静默模式降级、首次创建卡顿、逐接触点回调造成的主线程热点。
- **对我们**：当前没上物理，但"舷窗内物体可被碰"这类玩法一旦引入，
  这条先读再动手。

### 6.7 帧时间参数语义（已在 §2.4）

---

## 7. 其它专题

### 7.1 应用产帧晚会导致引擎反压
`app-producer-lateness-causes-spatialruntime-backpressure` · **high**

- **现象**：应用帧驱动线程在 `Choreographer#beginSpatialFrame` 或
  `SpatialSession beginFrameWithInfo` **提交之前**就超预算；
  引擎累积 `waitForCommands`；Binder 流量高；下游 fence / 合成器等待跟着出现。
- **根因**：应用产得晚，引擎在等 / 在下游反应。这**不同于**引擎自身 CPU/GPU 瓶颈，
  但两者可同帧共存。
- **确认条件**：客户端阶段**在交接前**就晚 + `waitForCommands` 与晚提交同窗口对齐 +
  线程状态与锁归属能解释阻塞 + 已单独排过引擎侧独立瓶颈 + 减一处被指认的应用负载
  能让提交变早。
- **禁止**：仅凭 `APP FPS < SPR FPS`、Binder 计数、引擎等待就判定因果方向。

### 7.2 频繁短音效触发原生音频生命周期掉帧
`frequent-short-sound-effects-trigger-native-audio-lifecycle-frame-drops`

- **现象**：频繁短音效与客户端掉帧重合，引擎仍接近满速；
  `IAudioTrack` 的 start/stop、track 创建、解码器配置、音频 sink 打开反复与长帧尾重叠。
- **关键**：**复用应用侧 Entity 或控制器不等于复用原生 `AudioTrack`。**
- **做法**：需要"同窗口的原生生命周期证据 + 只改声音的 Release A/B"；
  语义允许时把频繁的非空间音效改走低延迟混音器（如 `SoundPool`）。

### 7.3 热恢复可能暴露 recenter 前的旧 HMD 高度
`warm-resume-can-expose-stale-pre-recenter-hmd-height` · **zh-CN 原文**

- **场景**：进程未销毁的 warm resume，`ON_RESUME` 后重建 `SpatialView` / `Stage`
  内容并**立刻采样 HMD 高度**；用户在后台改了姿态并在回前台前做了 recenter。
- **表现**：开场内容明显偏高/偏低，像沿用了恢复前的站姿或坐姿高度。
- **做法**：**不要**把最先出现的稳定高度当当前高度。用**有上限、且足以跨过
  参考系切换延迟的采样窗口**，取**窗口末尾连续稳定段**；无有效样本时**回退到安全的固定摆放**。
- **对我们**：`PortholeEditorHost` 用头位摆放平板/窗面，
  平板位置依赖头位的地方都要走"稳定后再摆一次"。

### 7.4 导入的不透明 USD 材质可能关掉了背面剔除
`imported-opaque-usd-materials-may-disable-back-face-culling` · **zh-CN 原文**

- 部分 USD 资产导入后 `CullingMode` 自动变成 `NONE`。封闭不透明物体**画面一样**，
  但背面几何继续进入后续渲染处理，资产数量与复杂度上去后差异被放大。
- **做法**：每次导入/更新 USD 后检查 `CullingMode`；封闭不需双面的用 `CullingMode.BACK`。

### 7.5 共享骨骼的蒙皮网格用 `findSkeletonRootEntity`
`prefer-findskeletonrootentity-for-shared-skeleton-skinned-meshes` · **zh-CN 原文**

- 多个子 mesh 共用一套骨骼动画时，`findSkeletonRootEntity` 是推荐入口；
  `findSkinnedMeshEntity` 只是旧代码/旧 SDK 的兼容路径。

---

## 8. 我个人认为最该先做的一条

把 §2.1 + §2.6 两条合起来看：

> **我们每帧都在写 ECS 变换，同时每帧都可能写 Compose 状态。**
> 这两件事都跨进程 / 都触发重组，而它们各自都有"只在实质变化时才做"的官方建议。

按官方顺序，正确的动作是**先量**（`SPR_sync_time`、`Recomposer:recompose` 是否与坏帧重叠），
**再改**。所以这一条应该落到下一次真机验证时的**取证清单**里，而不是现在就改代码。
