# 场景物体探针（`scene objects` / `scene objects log`）

- 日期：2026-11-27
- 落地包：`app/src/main/java/com/spacetraveler/debug/probe/scene/`（纯计算 + 平台适配两层）
- 组合根：`tablet/PortholeEditorHost.kt`（舱内 Stage）、`content/SurfaceStage.kt`（地表 Stage）
- 变更报告：[`changes/2026-11-27-scene-object-probes.md`](../changes/2026-11-27-scene-object-probes.md)

## 0. 这份文档解决什么

排查"画面上少了 / 多了什么"时，原来只能靠各模块自己的读数（`sky follow`、`starmap`、
`hologram`、`render tiers`…）拼凑**我以为存在的那几样**。这条探针反过来：
先把容器里**实际存在**的实体数一遍，再谈状态。

它回答三个问题：

| 问题 | 读哪一行 |
| --- | --- |
| 场景里有哪些类别、各多少个？ | 每类一行 `n=<数量> 可见=<可见数>` |
| 某一类东西到底有没有实例化？ | 末尾 `未出现: …`（或 `n=0` 干脆不出现） |
| 东西在哪个方位、多近、多高？ | `最近=<米> 方位=<占用的扇数>/8 扇 仰角=<最低>…<最高>` |

**它不证明"画出来了"**：`n>0 可见>0` 只说明实体存在且没被关掉，像素判据仍要走截图 / A-B。

---

## 1. 指令

| 指令 | 行为 |
| --- | --- |
| `scene objects` | 打一份多行读数（表头 + 每类一行 + `未出现` 一行） |
| `scene objects log on` | 打开周期日志，沿用当前间隔（首次 = 2 s） |
| `scene objects log on <秒>` | 打开并改间隔，**夹在 1–60 s** |
| `scene objects log off` | 关闭（并清掉上次打印时刻，下次打开立刻打第一行） |
| `scene objects log status` | 只读：`状态=<开/关> 间隔=<秒>s · <N> 类已实例化` |

两个宿主（舱内 Stage / 地表 Stage）都支持这两条；读数只覆盖**当前容器**。

---

## 2. 分类口径：按组件，不按名字

### 2.1 为什么

实体名字（`LandingHologram` / `SkyDome` / `CloudPuffs`…）是给人读的，没有唯一性与命名约定；
组件一定存在 —— 平台要画东西就必须挂组件。所以**组件集合 = 它到底是什么**的唯一事实来源，
名字只在分类后作为细目（`topNames`）展示。

实现上分类吃的是**组件简单类名的字符串集合**，因此 `SceneObjectInventory` 不 import
`com.pico.spatial.*`，规则可在 JVM 上锁死。

### 2.2 优先级（从最特殊到最普通，取第一个命中）

| 序 | 类别 | 命中组件（简单类名） |
| --- | --- | --- |
| 1 | 传送门 | `PortalComponent` / `PortalWorldComponent` / `PortalCrossableComponent` |
| 2 | 粒子 | `ParticleComponent` |
| 3 | 高斯泼溅 | `GaussianSplattingComponent` |
| 4 | 视频 | `VideoComponent` / `VideoPlayerComponent` |
| 5 | 灯光 | `DirectionalLightComponent` / `PointLightComponent` / `SpotLightComponent` |
| 6 | 音频 | `ObjectAudio…` / `ChannelAudio…` / `AmbientAudio…` / `AudioMixerGroups…` / `AudioResourceLibrary…` |
| 7 | 物理 | `RigidBody…` / `Collision…` / `PhysicsWorld…` / `PhysicsVelocity…` / `PhysicsForce…` |
| 8 | 动画 | `SkeletonPose…` / `BlendShapeController…` / `AnimationResourceLibrary…` |
| 9 | 面板挂点 | `AttachmentPanelComponent` |
| 10 | 网格模型 | `ModelComponent` |
| 11 | 空节点 | 只有 `TransformComponent`（或组件表为空） |
| 12 | 其它组件 | 有组件但一个都不命中（探针不认识的新组件） |

**一类一行、不重复计数**：各类 `count` 之和恒等于实体总数。
代价是"既是网格又是物理体的地形"只记进"网格模型" —— 这是**设计取舍，不是漏洞**：
重复计数会让读数看起来比真实场景多，而这条探针首要用途是判断"东西到底有没有"。

---

## 3. 聚合口径

| 列 | 定义 |
| --- | --- |
| `n=` | 该类实体数（含没有位置的） |
| `可见=` | 其中 `ModelComponent.isVisible == true` 的数量；**没有 `ModelComponent` 的实体按可见计**（"没有开关" ≠ "被关掉"） |
| `最近=` | 该类**有位置**的实体里离眼位最近的距离（米，Stage 坐标）；全都没位置时写 `无位置` |
| `方位=` | 方位角 8 个 45° 扇里**被占用**的个数；方位角 0° = Stage **−Z**（正前）、+90° = **+X**（右手） |
| `仰角=` | 相对眼位的仰角区间（度，`+` 向上）；水平分量为 0 时按 ±90° 计 |
| `名字:` | 该类出现次数最多的前 **3** 个名字（次数降序、同次数按字典序 —— 全序，保证两次读数逐字可比） |

眼位取 `PortholeEditorHost` 的当前眼位（Stage 米），不是容器原点。

---

## 4. 周期日志口径

一行、只列**已实例化**的类别：

```
SCENE-LOG · 根=43 合计=79 · 传送门 2/2 | 灯光 2/2 | 物理 2/2 | 网格模型 64/44 | 空节点 9/9
```

- 每项写作 `<类别> <数量>/<可见数>`。
- 空类别**结构上不会出现**：`snapshot().buckets` 只含非空类别，日志遍历 `buckets`。
- 间隔夹在 **1–60 s**，默认 2 s；打开时立刻打第一行（不等一个间隔）。
- 每帧在 `drainDebugCommands()` 里 tick，**与飞行状态无关**（贴地 / 巡航 / 停靠都照打）。

---

## 5. 边界与不做的事

| 项 | 口径 |
| --- | --- |
| 深度 | ≤ 16 层（本项目最深的实体树是星图桌，远小于此） |
| 实体上限 | 4096，超限记一行 `SCENE-PROBE: 实体数达到上限 …读数已截断` |
| 只读 | 不改组件、不建不删实体；任何一步抛异常只跳过该实体并记一行日志 |
| 容器 | 只数**当前容器**。舷窗 Portal 内部的 `universeWorldRoot` 挂在本容器上所以会被数到；地表 Stage 是另一个容器，要用它自己的读数 |
| 不做 | 树形层级打印、按名字过滤、帧预算接入（探针是手动触发的低频读数） |
| 不算"画出来了" | `n>0 可见>0` 只说明实体存在且没被关掉；像素判据仍要走截图 / A-B |

---

## 6. 典型用法

| 想确认的事 | 做法 |
| --- | --- |
| 贴地后云团粒子到底有没有建 | `landing start` 后 `scene objects`：`粒子 n` 从小变大 ⇒ 建了；始终 `未出现: 粒子` ⇒ 没建 |
| 某类东西是不是"有但看不见" | 看 `n` 与 `可见` 的差：`n=64 可见=44` ⇒ 20 个被显式关掉了 |
| 东西在不在身后 / 头顶 | 看 `方位=x/8` 与 `仰角=` |
| 长时间看某类何时消失 | `scene objects log on 2`，按时间轴比对每类的 `n` |
| 场景是否在某个时刻被拆掉 | 日志里 `合计` 大幅下降且类别减少 |

---

## 7. 相关

- 分类与聚合纯函数：`debug/probe/scene/SceneObjectInventory.kt`
- 平台读取（`Entity` 树 → 采样）：`debug/probe/scene/SceneObjectProbe.kt`
- 回归锁：`SceneObjectInventoryTest`、`DebugCommandSceneParseTest`
- 全流程日志探针（另一套：`FLOW` / `GATE` / `RENDER` 通道）：[`log-probe-system.md`](log-probe-system.md)
