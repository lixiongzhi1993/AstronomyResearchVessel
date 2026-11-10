# PICO OS 6 空间应用架构（容器 / 空间状态 / 统一渲染）

- 来源：官方 agent-vault 6.1
  - `documentation/spatial-sdk_spatial-container_understand-spatial-containers-&-space-state.md`
  - `documentation/spatial-sdk_performance-&-debugging_3d-rendering-process-and-performance-analysis.md`
  - `documentation/spatial-sdk_performance-&-debugging_retrieve-and-analyze-traces.md`（附录 Trace 表）
- 档位：**官方文档（未实测）**。标了「本项目实测」的才是我们自己验过的。

---

## 1. 两个进程、一个合成器（这是所有性能判断的前提）

```
应用进程（你的 APK，Kotlin/Compose）
  │  ① 创建渲染任务：Compose 重组 → EC 数据转换 → 提交
  │  ② 3D：ModelComponent / ParticleComponent … → EC 数据 → 提交
  ▼  （跨进程；实测见过的 Trace 名是 SPR_sync_time / waitForCommands / binder transaction）
PICO 空间引擎进程  com.pico.spatial.runtime
  │  ③ CPU：整理 2D/3D 任务、生成绘制命令、做变换与光照计算、准备纹理/材质/Shader
  │  ④ GPU：收集完当帧全部绘制命令后才执行 → 2D 统一渲染 + 3D 统一渲染 → 同步通知
  ▼
合成器（Compositor）
     ⑤ 与 V-Sync 对齐取帧；取不到就**复用上一帧**；再做图层合成 + VR 畸变校正后上屏
```

四条硬事实：

| # | 事实 | 影响 |
| --- | --- | --- |
| 1 | **应用进程不做 UI 的 GPU 绘制**，只把内容作为 EC 数据提交 | 你在 Compose 里做的"重活"消耗的是**应用进程主线程**，不是 GPU；GPU 负载全在引擎进程 |
| 2 | GPU 要**收集完当前帧所有绘制命令**才开始渲染（Space Pro 的硬件特性） | CPU 侧组织命令慢 = GPU 空转；GPU 慢 = 下一帧 CPU 提交被堵。两者互相牵连 |
| 3 | 引擎没按时交帧 → 合成器复用上一帧 | **掉帧没有异常可抓**，只有"画面不动"。所以只能靠 Trace/Counter 判读 |
| 4 | 应用帧率上限 = 引擎帧率 | `APP FPS < SPR FPS` 说明是应用侧慢；**两者相等且都低**说明是引擎侧慢 |

---

## 2. 帧生命周期的四阶段（诊断时的定位骨架）

| 阶段 | 在哪 | 干什么 | 坏了的表现 |
| --- | --- | --- | --- |
| ① 创建与提交 | 应用进程 | 更新状态、造 2D/3D 任务、转成 EC 数据提交 | 应用 FPS 掉，引擎仍满速 |
| ② CPU 组织命令 | 引擎进程 | 整理任务、算变换与光照、准备资源 | 引擎 CPU 高、GPU 空转（等待命令） |
| ③ GPU 渲染 | 引擎进程 | 2D/3D 统一渲染 | 引擎 GPU 高、下一帧 CPU 被阻塞 |
| ④ 合成上屏 | 合成器 | 取帧、图层合成、畸变校正 | 取不到帧 → 复用上一帧（画面冻结感） |

**判读顺序**（官方要求，别跳步）：先找**「最早变慢的那一段」**，
再在同一时间窗内把 CPU / GPU / 内存 / IPC / 锁几类都排一遍。
「下游在等」「某个计数器很高」都不等于根因
（对应官方经验 `triage-global-bottlenecks-before-category-diagnosis`）。

---

## 3. 空间容器：WindowContainer 与 Stage

### 3.1 WindowContainer

| 项 | 值 |
| --- | --- |
| 定位 | 应用的基本承载容器，**边界明确**；边界内由应用控制，**边界外自动裁切** |
| 默认出现位置 | 用户正前方约 **1.75 m**；中心始终对齐 HMD 当前朝向（"看向哪就在哪"） |
| 两种类型 | **Planar**（厚度有限，主要放 2D 界面，也能放小 3D）、**Volumetric**（长方体、可调尺寸，能放较大 3D） |
| 数量 | 一个应用可以开多个 |

⚠️ **官方 Caution 原文**：3D 内容超出 WindowContainer 边界会被裁切。
要把大模型摆开，用 Stage。

> 这条对我们是硬约束：整墙舷窗如果做成 Volumetric 容器内的大窗面，
> 任何"伸出容器"的部分都会被裁——而且**部分跨越边界**还会额外触发开销较高的裁剪路径
> （见 [04](04-official-experience.md) §2.4），不是"免费裁掉"。

### 3.2 Stage

| 项 | 值 |
| --- | --- |
| 定位 | 无边界限制的空间，可放 UI、2D 布局、3D 模型 |
| 每次打开 | 按 HMD 位置与朝向做空间对齐 |
| **坐标系（重要）** | 原点在**用户脚下**；**右手系**；X 向用户右、Y 向上、**Z 指向用户身后**（与朝向相反） |
| 附加能力 | 可申请更高等级的交互与感知权限：手势交互、空间锚点、平面检测 |
| 风格 | 通过 `openStage(style=...)` 指定，见 §3.3 |

> **注意 Z 轴方向**：Stage 的 +Z 在用户身后，所以"正前方"是 **−Z**。
> 项目里若出现"按 +Z 当正前方"的写法，在 Stage 内一定是反的。

### 3.3 Stage 的四种 style 与 immersion

| style | 真实环境（VST） | 虚拟物体 | IBL 来源 |
| --- | --- | --- | --- |
| `Automatic` | 由系统定，**当前默认 = Mixed** | — | — |
| `Mixed` | 始终可见 | 始终渲染 | **完全来自真实环境的 VST** |
| `Progressive` | 由 `immersion` 0–100 连续调节 | 同左 | 混合：VST 与虚拟场景按占比 |
| `Full` | 完全遮挡 | 始终渲染 | **完全来自虚拟场景**（没设虚拟场景就是纯黑背景） |

`Progressive` 的边界行为（容易踩）：

- `immersion = 0`：像 Mixed，但**虚拟实体不渲染**（不是"淡一点"，是不画）。
- `0 < immersion < 100`：真实环境逐渐变淡、虚拟实体越来越实。
- `immersion = 100`：等价于 `Full`。

> 项目里已经因为这条踩过坑：ADR-0004 取消了"沉浸度"参数化。
> 现行做法是**直接用 Full**，不要再用 Progressive 的中间档去做"半透过渡"。

---

## 4. 空间状态：Shared / Full

| 状态 | 谁能占 | 支持哪些容器 |
| --- | --- | --- |
| **Shared Space** | 多个应用可同时占（多应用协作、内容融合） | **只有** Planar WindowContainer + Volumetric WindowContainer |
| **Full Space** | 单一应用独占；其他应用窗口移到后台 | Stage + Planar WC + Volumetric WC（同一应用） |

切换规则（自动，不需要手动切）：

```
开 Planar/Volumetric WC  → 仍是 Shared Space
开 Stage                 → 切到 Full Space（其他应用进后台）
关 Stage                 → 自动回到 Shared Space
```

系统的性能策略随状态切换（官方说法）：

- **Shared Space**：为多任务场景深度优化渲染层级（任务优先调度、动态资源分配、图层合成优化）。
- **Full Space**：进一步提升渲染性能，重点在全局光照、材质细节、交互延迟控制。

> 推论：同一份内容在 Shared 与 Full 下**性能表现不可直接对比**，也不能跨状态做 A/B。
> 我们测整墙舷窗时若 Stage 没开（在 Shared Space 里），数字不能代表最终形态。

---

## 5. 对本项目的结论

| # | 事实 | 我们的位置 | 该做什么 / 已是什么 |
| --- | --- | --- | --- |
| 1 | Stage 原点在脚下、+Z 朝身后 | `PortholeEditorHost` 里整墙窗面与 `skyRoot` 用的是 Stage 坐标 | 保持"−Z = 正前方"这一条；`StarLayerLayout.FALLBACK_DIRECTION_STAGE` 已经是 `(0,0,−1)`，正确 |
| 2 | Volumetric WC 边界外会被裁切 | 整墙窗面若装在 WindowContainer 内 | 窗面与舷窗内所有渲染物体必须**完整在内**；不许长期骑在边界上（[04](04-official-experience.md) §2.4） |
| 3 | 应用不做 GPU 绘制，只提交 EC 数据 | `StarLayer.applyLayout` 每帧改 3 个实体的变换 | 每帧写 EC 有跨进程成本，**只在数值真的变时才写**（见 04 §2.1） |
| 4 | 应用 FPS ≤ 引擎 FPS | 模拟器里我们只看得到应用侧日志 | 真机测帧率时必须**同时**取引擎的 `frameRate`（`com.pico.spatial.runtime` 进程），否则判不出是谁慢 |
| 5 | 掉帧无异常、合成器复用上一帧 | KB C20 的"连拍命中率低" | 现象上一致：画面**不更新**时截到的就是旧帧或黑帧。C20 的取证纪律（连拍 + 掩膜筛帧）继续有效 |
| 6 | immersion 的 0 档**不渲染**虚拟实体 | ADR-0004 已取消沉浸度 | 不要为"淡入"去调 immersion；要淡入用材质透明度自己控 |
