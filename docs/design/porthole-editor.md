# 舷窗编辑器（自定义形状 · 两级保存 · 融合）

- 状态：**方案已定**（2026-10-31 负责人拍板），代码未写
- 决策与理由：[`../architecture/ADR-0006-porthole-custom-shape.md`](../architecture/ADR-0006-porthole-custom-shape.md)
- 取代：`cockpit-systems.md` §2.5 的固定矩形窗
- 保留：`cockpit-systems.md` §2.6 的玻璃分层与 `PortalMaterial` 反射构造

---

## 1. 坐标与长度约定

所有形状都在**舷窗所在平面的局部二维坐标系**里表达，单位**米**：

```
PlaneFrame（来自 WallPlane）
  origin : 墙面上的一个点（Stage 坐标，米）
  axisU  : 墙面内的水平单位向量
  axisV  : 墙面内的竖直单位向量
  normal : 墙面朝房间内侧的单位法线
```

平面坐标 `(u, v)` → Stage 坐标：`origin + axisU·u + axisV·v + normal·depth`。
`depth` 只用于「埋进墙里 2 cm」和边框的前后偏移，不参与二维几何。

**不要在二维几何里出现 Stage 坐标。** 平面帧是二维几何与 SDK 之间唯一的桥。

---

## 2. 数据模型

```kotlin
/** 一个图元。三种实现，全部是凸的（见 ADR-0006 D1/D3）。 */
sealed interface Shape2D {
    /** 图元自身的面积重心（平面坐标，米）。等比缩放的支点。 */
    val centroid: Point2
    /** 按固定段数离散成逆时针多边形（米）。用于并集。 */
    fun toPolygon(): List<Point2>
    /** 等比缩放，支点是自身重心。 */
    fun scaled(factor: Float): Shape2D
    /** 平移。 */
    fun translated(delta: Vec2): Shape2D
}

/** 正 3–8 边形。 */
data class RegularPolygon(
    val sides: Int,            // 3..8
    val center: Point2,
    val circumradius: Float,   // 米（外接圆半径）
    val rotationRad: Float,    // 绕中心旋转，第一条边朝下或朝上的约定见 §4.1
) : Shape2D

/**
 * 圆 / 椭圆。
 *
 * 用**两个焦点 + 半长轴**定义（ADR-0006 D2）：圆心被拖开后，原位置成为固定焦点。
 * 两焦点重合时退化为圆。
 */
data class Ellipse(
    val focus1: Point2,        // 初始圆心（固定）
    val focus2: Point2,        // 被拖走的圆心
    val semiMajor: Float,      // 半长轴 a（米）；等于圆半径时是圆
) : Shape2D

/** 标点凸包。points 已按凸包顺序排列（逆时针）。 */
data class ConvexHullShape(val points: List<Point2>) : Shape2D

/**
 * 一扇舷窗。
 *
 * 虚拟状态用 [shapes]（可以多个、可叠放）；真实状态用 [outline]（只剩外轮廓）。
 */
data class PortholeRecord(
    val id: Long,
    val state: PortholeState,
    /** 虚拟：参与者列表，按加入顺序。真实：空。 */
    val shapes: List<Shape2D>,
    /** 真实：外轮廓（逆时针，平面坐标）。虚拟：空。 */
    val outline: List<Point2>,
    val style: PortholeStyle,
    /** 当前吸附的平面。null = 悬浮或已脱离墙面（不能再融合）。 */
    val planeId: PlaneId?,
    /** 平面内的位置：轮廓重心在平面坐标里的位置。 */
    val anchor: Point2,
    /** 沿法线的偏移（埋墙用，米）。 */
    val depth: Float,
)

enum class PortholeState {
    /** 编辑中，半透明，可改形状，可取消保存（消失）。 */
    EDITING,
    /** 图形已确定，仍虚拟；可取消确定回到编辑。 */
    CONFIRMED,
    /** 真实舷窗，只剩外轮廓，渲染星空。 */
    REAL,
}

/** 边框样式 = 粗细档 × 颜色，两个独立维度（不是 12 个组合）。 */
data class PortholeStyle(
    val thickness: FrameThickness,
    val color: FrameColor,
)

enum class FrameThickness(val bandWidthM: Float) {
    THIN(0.04f),
    MEDIUM(0.07f),
    THICK(0.11f),
}

enum class FrameColor { RED, BLACK, BLUE, WHITE }
```

---

## 3. 纯几何核心（`window/shape`，零 SDK 依赖）

### 3.1 并集与外轮廓

输入：一组同平面、逆时针、简单多边形（每个图元 `toPolygon()` 的结果）。
输出：一条逆时针外轮廓（若存在孔洞，只取面积最大的外环）。

算法（O(n²)，n 是边数，本项目量级为几百）：

1. 两两求边交点，把边打断成子段；
2. 丢掉**中点严格落在某个环内部**的子段（贴边、共顶点一律不算内部）；
3. 反向重复的两条子段一起丢（并集内部的共边副本），方向相同的重复副本只保留一份；
4. 在每个端点取**最大右转**拼接成闭合环。

> 为什么不用「采样求并」：采样会把边缘变成锯齿，而边框最细只有 4 cm，锯齿会直接毁掉外观。
>
> 为什么用"严格内部"而不是"向右偏移固定距离采样"：早期实现是后者，在**近相切**构型下会误判 ——
> 两条边的间隙小于偏移量（0.2 mm）时，真正的并集边界也被当成内部丢掉，拼接断链、并集返回空，
> 表现是**舷窗整个消失**。实测触发点：正六边形（r = 0.22 m）与正八边形（r = 0.16 m）圆心距
> 0.196 m，拖动控制点时会有一小段位置闪过空白。现在不依赖任何偏移量。
>
> 共边怎么处理：两个图形共用一段边时，两边的子段**方向相反**（各自环都是逆时针），
> 所以"反向重复"就等价于"这段边属于并集内部"，两条一起丢；"同向重复"是同一段边被留了两份
> （例如两个完全相同的图形叠在一起），只留一份。

### 3.1.1 连通性必须由上层保证

`unionPolygons` **允许并集不连通**（返回多个外轮廓），但舷窗只接受**连通**的并集：

- 窗面是一块 mesh、边框是一条环带，不连通会变成"两块窗面 + 两条边框"；
- 融合（把整组图形并成一个）时若不连通，结果会变成多个互不相连的窗面。

所以「图形确定」这一步要求 `UnionResult.isSingleConnectedRegion()`；
不连通时拒绝确定，并提示"图形必须互相重叠成一片"。这不影响编辑态——
玩家可以先把两块分开的图形摆好，再把它们拖到相交位置。

### 3.1.2 孔洞

三个互相重叠的图元排成一圈时，并集中心会出现孔洞。`unionPolygons` 会把它作为**负面积环**
返回，上层的处理是**填实**（只取正面积的外轮廓，丢弃孔洞）。

### 3.2 边框带（有厚度的实体，2026-10-31 起）

```
band.Pieces = 每条边一个「矩形棱柱」 + 每个凸角一个「扇形棱柱」
    棱柱 = 前环面(z=depth) + 后环面(z=0) + 外沿侧壁 + 窗洞侧壁
```

- 外沿 = 轮廓向外等距 `style.thickness.bandWidthM`：逐条边出偏移线，
  **凸角补半径 = 带宽的圆弧**、**凹角补两条偏移线的斜接点**（超过 4× 带宽时退化为切角）。
  圆弧与斜接点同时进"环面扇形"和"外壁"，两处共用同一份点串，所以外沿上不会有缝。
- **必须是有厚度的实体**：只做一圈平面三角形是薄片，侧看边框会"消失"（负责人 2026-10-31 反馈）。
  40 mm 厚度让框在侧视角下可见，玻璃凹在框里 12 mm。
- **绕向逐面判一次**：算法给出期望外法线，顶点顺序按它自动翻转。绕向不统一时双面材质会把
  一部分三角形当背面翻法线，光照在交界处突变 —— 这是"边框在弧形转弯处出现断裂痕迹"的成因之一。
- **每档粗细各自生成**，不做 3 个 mesh 的插值。

### 3.2.1 已知限制：并集轮廓的凹角

融合两个图元后，轮廓在相交处会出现**凹角**。凹角处的两条边带矩形会互相盖住一小块
（共面、同材质、同法线、同 `z`），光栅化后像素完全一致，**观感上没有痕迹**。
彻底消除重叠要做「偏移后多边形布尔运算」，代价远大于收益，因此保留重叠。

单测 `PortholeSolidTest.frame mesh is watertight ...` 对**凸轮廓**（正多边形 / 圆 / 椭圆）
要求严格闭合；对并集轮廓只要求"没有缺口"（`union outline has no gap at reflex corners`）。

### 3.3 面积重心

多边形面积重心（标准公式），对 `band` 不用、对并集区域用：

```
A  = 1/2 Σ (x_i·y_{i+1} − x_{i+1}·y_i)
Cx = 1/(6A) Σ (x_i + x_{i+1})(x_i·y_{i+1} − x_{i+1}·y_i)
Cy = 1/(6A) Σ (y_i + y_{i+1})(x_i·y_{i+1} − x_{i+1}·y_i)
```

**这是吸附点，也是「是否超出墙面」的判定点**（ADR-0006 D11/D10）。

### 3.4 三角化

- 窗面：并集区域（简单多边形，可能凹）→ 耳切；
- 边框：环带（外环 + 内环）→ 带孔耳切。

两者点数在几百量级，一次性构建，编辑期按脏标记重建。

---

## 4. 图元细节

### 4.1 正多边形

- 边数 3–8；外接圆半径 `circumradius`。
- 初始旋转：**一条边水平且朝下**（与「窗放在墙上」的视觉一致）；
  允许绕中心旋转（旋转不改面积、不改边框粗细）。
- 等比缩放改 `circumradius`；形状始终是正多边形（ADR-0006 D4）。

### 4.2 圆 / 椭圆

- 初始是圆：`focus1 == focus2`，`semiMajor = 半径 r`。
- 拖动 `focus2` 后两焦点分开，焦点间距的一半 `c = |focus2 − focus1| / 2`。
- **必须满足 `c < a`**：拖动时把 `c` 夹到 `0.98·a`，避免退化成一字线。
- 有两个可拖对象：两个焦点、半径 `a`（半径用单独的手柄或在平板里输数值）。
- 两个焦点都可拖；拖 `focus1` 时 `focus2` 不动（语义是「另一个焦点」）。
- 离散成多边形：按参数方程采样 **96 段**（≤1.5 m 时视觉无锯齿；更大的窗按周长等比增段）。

### 4.3 标点凸包

- 交互：在平面上逐点点击，≥3 点后实时算凸包并预览。
- **凸包内部的点自动消失**（ADR-0006 D3）：内部点不参与渲染，也不保留在控制点列表里。
- 允许后续再点一个新点（若落在凸包外则凸包扩张；若落在内部则被忽略并提示）。
- 凸包顶点顺序按角度排序，不按点击顺序。

---

## 5. 状态机与融合

```
                    ┌──────────── 取消确定 ────────────┐
                    ↓                                  │
  新建 ──→ EDITING（虚拟，半透明）── 图形确定 ──→ CONFIRMED（虚拟）
             │                                      │
             │ 取消保存                              │ 融合保存（需已吸附）
             ↓                                      ↓
          （消失）                            REAL（只剩外轮廓）
                                                  │
                                        复制 ─────┘→ EDITING（轮廓导入为凸包图元）
```

### 5.1 融合条件（缺一不可）

1. 触发者是 `CONFIRMED` 的虚拟舷窗，且它与目标组**都已吸附在墙面**（`planeId != null`）；
2. 整组成员 `planeId` **完全相同**（同一面墙的同一份扫描记录）；
3. 组内至少有 1 个 `REAL` 舷窗；
4. 组内任意两个成员在**二维平面上重叠**（交集面积 > 0）。

组的定义：从触发者出发，沿「二维重叠」关系做连通扩张，把相交的虚拟与真实舷窗全部纳入
（重叠是**传递**的：A 与 B 重叠、B 与 C 重叠，三扇一起融合）。

**只纳入 `CONFIRMED` 的虚拟舷窗，不纳入 `EDITING` 的**：`EDITING` 是玩家还没确定的草稿，
顺手吃掉它等于销毁正在编辑的工作。要让它参与，先「图形确定」。

### 5.1.1 并集必须连通

`unionPolygons` 允许并集不连通，但舷窗只接受**一片连通区域**：窗面是一块 mesh、
边框是一条环带。两个不重叠的图元放在同一扇窗里，会变成"两块窗面 + 两条边框"。

所以「图形确定」校验 `UnionResult.isSingleConnectedRegion()`，不连通时返回
`ConfirmResult.NOT_CONNECTED`，平板提示"图形必须连成一片"。编辑态不拦——
玩家可以先摆两块再拖到一起。

### 5.2 融合动作

1. 取组内所有成员的**区域**做并集 → 新外轮廓；
2. 样式取组内**真实舷窗中面积最大者**（并列取 id 最小）——ADR-0006 D12「真实为准」的落地细则；
3. 新建一个 `REAL` 舷窗（`outline` = 新轮廓，`anchor` = 新轮廓重心）；
4. 销毁组内全部旧舷窗（含它们的 Portal 与 mesh 资源）；
5. **重心越界检查**：新重心是否落在当前 `WallPlane` 的矩形范围（`|u| ≤ halfWidth`、`|v| ≤ halfHeight`）内；
   不在 → 把新舷窗的 `planeId` 置空（脱离墙面），日志提示「需重新吸附后才能再次融合」。

### 5.3 复制

- 选中一个 `REAL` 舷窗 → 复制出一份 `EDITING` 虚拟舷窗：
  - 形状 = 一个 `ConvexHullShape`（取它的外轮廓；凸包保证了外轮廓能被图元表达——
    **若原外轮廓非凸，复制时取它的凸包**，并在平板里提示「已简化为凸形」）；
  - 样式 = 源舷窗样式；位置 = 源舷窗位置沿平面偏移一点，避免完全重合。

> 这条是 D3「标点几何一律凸包」的直接后果，必须显式告知玩家，否则会以为复制坏了。

---

## 6. 吸附

### 6.1 判定

| 情况 | 行为 |
| --- | --- |
| 重心到某墙片段最近距离 ≤ `SNAP_MAX_DISTANCE_M`（0.6 m） | 吸到该墙 |
| 所有墙都超过阈值 | **悬浮**：保持当前位姿，`planeId = null` |
| 未吸附（悬浮） | 可编辑、可叠放，**不可融合** |

吸附后的位姿：`origin` 取「重心在墙面上的投影」，`normal` = 墙法线，`depth` = 埋墙 2 cm。
**不再夹高度、不再要求整窗在墙内**（与旧 `snapToNearestSurface` 的差异：旧逻辑把窗心夹进墙面矩形）。

### 6.2 真实舷窗互斥（硬阻止）

- 同平面：两个轮廓的二维相交检测（边相交 / 一个顶点在另一个内部）。
- 跨平面：用各自平面内的外接矩形构造的盒体做相交近似。
- 规则：拖动中一旦相交 → **不允许继续移动**（停在上一个合法位置），预览轮廓变红并提示。
- 虚拟舷窗**不参与**互斥，可与任何东西重叠。

### 6.3 墙体截断

本轮**不做**（ADR-0006 D13）。超出墙面的部分会悬空或嵌进相邻墙，属已知缺陷。

---

## 7. 交互与输入适配

### 7.1 手势语义（领域层只认这三种）

```kotlin
sealed interface EditGesture {
    /** 拖某个形状的控制点（扳机键）。 */
    data class DragPoint(val shapeIndex: Int, val pointIndex: Int, val toPlane: Point2) : EditGesture
    /** 拖半径手柄（椭圆/圆）。 */
    data class DragRadius(val shapeIndex: Int, val toPlane: Point2) : EditGesture
    /** 整体移动（握持键）：既是编辑期的搬动，也是真实舷窗的重吸附。 */
    data class MoveWhole(val toPlane: Point2) : EditGesture
    /** 等比缩放（控制点外侧的缩放手柄）。 */
    data class ScaleShape(val shapeIndex: Int, val factor: Float) : EditGesture
}
```

**按键区分在适配层**：`detectSpatialDragGesture` 不区分扳机与握持，需要
`ControllerTrackingProvider.addControllerActionListener` 读按键状态，
再把「射线 + 按键 + 命中实体」组合成上面的手势。

> 真机才验得了；模拟器给不了手柄位姿（KB C15）。
> 但**命中判定本身可以单测**：`Scene.rayCast` 存在，可构造任意射线直接断言命中实体。

### 7.2 编辑期的视觉

| 元素 | 表现 |
| --- | --- |
| 区域填充 | 半透明（`UnlitMaterial`，alpha ≈ 0.35），颜色随状态：编辑中=青、待融合=黄、非法=红 |
| 轮廓线 | 等宽细线（沿轮廓的窄带 mesh），宽度 8 mm，不受缩放影响 |
| 控制点 | 小球（半径 12 mm），可拖对象才有 |
| 边框预览 | 用当前选中的粗细/颜色实时重建（ADR-0006 D5：缩放不改它） |

---

## 8. 设置平板

- 实体：**程序化 GLB 壳体**（`assets/tablet/tablet_shell.glb`，**62.4 × 43.2 × 1.2 cm**，
  银色阳极氧化机身 + 0.6 mm 边棱倒角 + 背面被咬一口的红葡萄徽记，258 三角面 / 2 材质）
  + `AttachmentPanel` 挂 Compose 内容；屏幕是 760 × 520 dp = 60.8 × 41.6 cm
  （平台换算 1 dp = 0.8 mm），每边 8 mm 边框。2026-11-08 之前是 `MeshResource.createBox`
  的盒体，模型来源与许可见 `app/src/main/assets/tablet/SOURCE.md`。
- 正面**没有独立的黑屏面片**：面板 100% 覆盖正面且所有页面底色不透明，黑屏在游戏里一次都不会
  被看见，所以正面就是机身的一块连续金属面。
- ⚠️ `Entity.load` 加载的 GLB 在世界里是 glTF 尺寸的 **约 2 倍**，壳体实体必须乘
  `SHELL_GLB_RENDER_SCALE = 0.5`，面板作为子节点反向乘 2 保持真实尺寸。
  见 [BUG-0060](../bugs/BUG-0060-glb-entity-load-renders-at-double-size.md)。
- 位置：**玩家当前视角正前方** —— 头前 0.75 m、略低于视线 8 cm、正面朝玩家；
  不做墙面吸附、不做持久化。第一次出现和每次「打开平板终端」都走同一条规则
  （2026-11-01 由"右前方 0.90 m、离地 1.25 m"的固定位改过来：玩家反馈平板应该出现在眼前）。
- **「打开平板终端」（2026-11-01）**：初始面板（默认窗口 `content/HomePage.kt`）有一个按钮，
  点击后进 Stage 并把平板**搬到玩家当前视角附近**：
  - 摆放规则（纯几何、有单测）`tablet/TabletPlacement.kt`：头前 **0.75 m**、低于头部 **8 cm**、
    正面朝玩家，横向**不偏移**（居中）。0.75 m 是按模拟器 ±32.5° 水平视场算的 —— 60.8 cm 宽的
    屏幕在 0.75 m 处整块落在视野内（可见半宽 ≈ 0.48 m > 面板半宽 0.31 m）。
  - 只取头姿前向的**水平分量**：仰头 / 低头不会把平板甩到天花板或脚下。
  - 头姿 `tablet/HmdPoseSource.kt`（`HMDTrackingProvider`，实测模拟器给
    `pos=(0, 1.65, 0)`、`forward≈(0,−0.12,−0.99)`）：**`start()` 后的第一次读取是零值占位**
    （KB C34），所以那一次按兜底眼高 1.6 m 摆、并挂起一次重摆，真实眼高到了再摆正
    （日志 `来源=头姿（延迟到达）`）。
  - 跨容器请求 `tablet/TabletTerminalLink.kt`：按钮在默认窗口、平板在 Stage，两个 Compose 树
    没有共同父节点，用「单事件 + 单处理器 + 挂起补发」的显式通道；
  - 落地 `PortholeEditorHost.showTabletTerminal()`：重复点击 = 重新定位，不会新建第二块。
  - 实测日志（模拟器 6.1.0）：`平板已摆到玩家附近 pos=(0.00, 1.57, -0.75) 朝向=(0, 0, 1)
    来源=头姿（延迟到达）`，与头位 `(0, 1.65, 0)`、前向 −Z 对齐。
  - **为什么重复点击"看起来没反应"（2026-11-01）**：平板本来就摆在眼前，再摆一次是同一个位姿，
    所以画面**不会有任何变化** —— 这是正确行为，不是缺陷。为了让人看得出"点了有效"，按钮
    文案改成状态化：点过一次之后显示「平板已召唤 · 再召唤一次」。
  - 同理「进入宇宙场景」：Stage 已经开着时，平台仍返回 `Allowed` 并把 Stage 重新聚焦
    （实测日志 `STAGE-OPEN[调试入口]: 已打开（style=Mixed）`，容器 id 不变、只有 `UNFOCUSE → FOCUSE`），
    玩家已经站在场景里，画面自然没变化。按钮文案改成「已在宇宙场景中」。
  - **`openStage` 的返回值从此不许丢**：`content/HomePage.kt` 的 `openUniverseStage()`
    把 `Allowed` / `NotAllowed` / `Error` 三种结果都写进日志（`STAGE-OPEN[来源]: …`）。
    旧实现把返回值直接丢掉，于是"点了没反应"时日志里什么都没有，无从排查。
- **界面层级（2026-10-31 起按 iPadOS 的方式重做）**：

```
主屏（壁纸 + 状态条 + 应用图标网格）
 └─ 点「舷窗」→ 舷窗应用（概览 → 形状 / 边框 / 保存与融合 / 列表 / 复制）
```

- 每项能力都以**一个应用图标**呈现；图标先用程序化占位图案（`AppGlyph`），
  美术素材到位后只替换图形，不改导航与交互。
- 桌面按 iPadOS 的网格排（`tablet/ui/TabletHomeScreen.kt` 的 `HomeGrid`）：
  **5 列**、图标 **56 dp** 居中、名字在图标下方，一行排满自动换行。
  刻意**没有**大标题、没有「应用」分组标题、没有页脚说明 —— 这三样会把桌面读成应用列表。
- 桌面上**不放小组件卡片**（2026-10-31 删掉了原先左上角的 2×2 舷窗卡片）：
  一块比图标大的常驻面板会被读成"应用的第二个入口"，与图标重复，而且盖住壁纸。
  桌面上唯一的入口就是图标。
- 顶部状态条左侧是位置身份，右侧是**真实的 WiFi 信号与电量**：
  - 数据源是 Android 平台 API（Spatial SDK 没有这两项能力，见 KB C25）：
    `platform/DeviceStatusMonitor` 订阅 `ACTION_BATTERY_CHANGED` +
    `ConnectivityManager.registerNetworkCallback(TRANSPORT_WIFI)`；
  - 只需要 `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` 两条普通权限（不读 SSID，无需定位权限）；
  - WiFi 画 4 条弧，点亮 = RSSI 档位（阈值见 `platform/DeviceStatus.kt`，有单测）；
    电池画填充宽度 + 百分比文字，≤20% 变橙、充电变绿并叠小闪电；
  - 面板只接收 `DeviceStatus` 数据类，不碰任何平台 API —— 预览/测试可喂假数据。
  - **不显示时钟**：面板只在状态变化时重组，时钟会停在面板打开的那一刻；
    电量与信号是事件驱动的，会自己更新，不会过期。
- 主屏壁纸是**程序化画的深空照片**（六层：底色渐变 / 银河带 / 四团星云 /
  行星受光面 + 大气边缘 / 120 颗星点 / 暗角），见 `tablet/ui/TabletHomeScreen.kt`。
  不引入贴图：一帧约 40 次 draw 调用，只在重组时画一次。
- 机体模型**可整体替换**：屏幕内容只认 `SETTINGS_TABLET_KEY` 这个面板，
  换机身时只改 `SettingsTablet.kt` 里的壳体资产路径与尺寸常量（新模型的包围盒必须正好等于
  `BACKPLATE_SIZE_M`，代码不缩放模型），`tablet/ui/` 一行都不用动。

| 区块 | 控件 |
| --- | --- |
| 新建 | 类型：正多边形（3–8）/ 圆·椭圆 / 标点；尺寸输入 |
| 当前形状 | 图元列表（可选中/删除）、边数与半径、旋转角、焦点间距 |
| 边框 | 粗细三档单选（4 / 7 / 11 cm）× 颜色四选（红/黑/蓝/白） |
| 动作 | 图形确定 / 取消确定 / 取消保存 / 融合保存 / 复制 |
| 状态 | 当前舷窗状态、是否吸附中、是否可融合（含不可融合的原因） |

- **选中对象**：看向真实舷窗按扳机 → 它成为平板的「当前对象」。

---

## 9. 模块与文件

```
app/src/main/java/com/spacetraveler/
  window/
    shape/      Point2 Point3 MeshTriangle3 Shape2D PolygonUnion PortholeSolid
                PlaneGeometry Triangulation ConvexHull                            ← 零 SDK
    model/      PortholeRecord PortholeStyle PortholeState HostPlane PlaneId
    session/    PortholeRegistry PortholeEditSession MergePlanner                          ← 零 SDK
    render/     PlaneFrame FrameMaterialPalette PortholeSurface PortholeVisual             ← 唯一碰 SDK
    ui/         PortholeEditorState PortholeTabletPanel                            ← Compose，不碰 SDK 渲染
    probe/      MeshRebuildProbe（R3） PortholeRenderProbe（R4）
  tablet/       SettingsTablet（背板 + 面板挂载） PortholeEditorHost（组合根）
```

- `PlaneFrame` 放在 `render/` 而不是 `model/`：它持有 `Vector3` / `Quat`，属于平面适配层。
  `model/` 继续保持零 SDK，`HostPlane` 只带 `planeId` 与半宽/半高。
- `universe/PortholeSpec.kt` 只剩**名义尺寸常量**（宽 / 高 / 窗台高 / 星空球半径）；
  旧的矩形舷窗实现 `universe/Porthole.kt` 已于 2026-10-31 **删除**，
  场景里只有组合几何舷窗这一条路径。
- `PortholeRegistry` 是舷窗列表的**唯一写者**（单一所有者，见解耦规则）；
  UI 与渲染只读。
- `PortholeVisual.create(...)` 需要 `portalWorld` 与 `realFaceMaterial` 由 `universe` 注入 ——
  渲染层不认识星空，只认识"一扇真实窗的窗面要用这个材质 + 这个世界"。

---

## 10. 参数表（可调，均需注释说明依据）

| 参数 | 值 | 依据 |
| --- | --- | --- |
| 边框粗细档 | 4 / 7 / 11 cm | 4 cm 接近现有 6 cm 的下限；11 cm 足够区分 |
| 默认外接尺寸 | 1.0 m | 原舷窗 1.2 × 0.8，正方形取中间值 |
| 尺寸范围 | 0.2 – 3.0 m | 小于 0.2 看不清星空；大于 3.0 一般超出墙面 |
| 悬浮阈值 | 0.6 m | 约一臂；再远玩家够不到 |
| 椭圆采样 | 96 段 | ≤1.5 m 时弦高 < 1 mm |
| 焦点夹取 | `c ≤ 0.98·a` | 避免退化 |
| 埋墙深度 | 2 cm | 沿用旧值，避免 z-fighting |
| 窗框厚度 | 40 mm | 侧看能明显看出框有厚度，又不像 50 mm 那样笨重 |
| 玻璃内凹 | 12 mm | 留出一圈内壁，侧看有"玻璃嵌在框里"的层次；再深会像隧道 |
| 窗框实体相对 root 的 `z` | 0 – 40 mm（后环面贴 root 平面，前环面 +40 mm） | 有厚度的实体，后环面朝墙 |
| 窗面（玻璃）相对 root 的 `z` | 28 mm（= 40 − 12） | 凹在框里 |
| 轮廓细线相对 root 的 `z` | 41 mm | 贴在窗框**正面**，否则会被实体框埋住 |
| 控制点相对 root 的 `z` | 48 mm | 保证小球不被实体框挡住 |
| 整个 root 沿法线抬起 | 2 mm | 避开墙面网格的深度冲突（模拟器实测会闪） |
| 控制点小球半径 | 12 mm | 够点击，又不会挡住轮廓线 |
| 轮廓细线宽度 | 8 mm | 设计值（§7.2）；比最细边框 40 mm 小一个量级，不会误认为边框 |
| 填充透明度 | 0.35 | 能看清状态色，又不至于挡住背后几何 |
| 重建节流 | 16 ms（约一帧） | R3 实测 `replaceWithMeshModel` 均值 2.74 ms、最坏 12.25 ms，一帧预算内；原「≥100 ms」的猜测值作废 |

---

## 11. 验证

| 类型 | 项 |
| --- | --- |
| JVM 单测（不需要模拟器） | 并集正确性（两圆相交/包含/相离）、外轮廓点数、重心公式、等宽偏移宽度恒定、椭圆段数、凸包剔除内部点 |
| 模拟器 | 三类图元出画面、叠放预览、融合后只剩外轮廓、平板可用、复制可用 |
| 真机 | 扳机拖点 / 握持搬动的按键手感、吸附手感、真实舷窗互斥的手感 |
| 模拟器（已验证） | R1 非凸 Portal、R2 Compose 附件面板、R3 网格重建开销（见 11.1–11.4） |
| 模拟器（部分验证） | R4 渲染层：网格/实体生命周期与凹轮廓窗面可证，四层同帧可见未拿到（见 11.6） |
| 未验证（真机） | R3 的绝对耗时（模拟器数字不能当性能预算） |

### 11.1 R1 已验证：Portal 支持非凸自定义 mesh（2026-10-31，模拟器 6.1.9）

探针 `app/src/main/java/com/spacetraveler/universe/PortalShapeProbe.kt`（开关 `DEBUG_PORTAL_SHAPE_PROBE`）：
在场景里并排两块 `PortalComponent` 窗面，一块正六边形（对照）、一块 L 形（凹），
窗内用 `SOLID_COLOR` 洋红背景填满，截图后按颜色提掩膜判定形状。

| 面板 | 面积/外接矩形 | 凸包占比 | 四角占用（TL/TR/BL/BR） |
| --- | --- | --- | --- |
| 正六边形（对照） | 0.75 | 1.000 | 0.44 / 0.10 / 0.10 / 0.43 |
| L 形（待验） | 0.73 | **0.917** | 0.93 / **0.00** / 0.51 / 0.96 |

结论：Portal 的窗面是**按 mesh 的三角形**画的，不按包围盒补齐 —— 凹轮廓缺的那一角确实是空的。
所以「一扇融合后的舷窗 = 一个 Portal + 一个凹 mesh」可行，不需要拆凸块。

过程中的两个坑（已回写知识库）：

1. 默认 2D 窗口容器悬在玩家正前方约 1.5 m，会把放在正前方的探针整块挡住
   （洋红像素数 = 0），看起来像 「Portal 没渲染」；
2. 一个 `PortalComponent` 实例只能挂一个实体，多块窗面必须各自新建。

### 11.2 R2 已验证：Compose 面板能画进 3D 场景（2026-10-31，模拟器 6.1.9）

探针 `app/src/main/java/com/spacetraveler/tablet/TabletAttachmentProbe.kt`（开关
`DEBUG_TABLET_ATTACHMENT_PROBE`）：一块 720×480 dp 的 `AttachmentPanel`，内容是一整块青绿
`#12E0C8`。截图按颜色提掩膜：命中 **3020 个采样点**，包围盒 `(0,892)-(344,1116)`；
同帧 R1 的洋红面板也在，排除"整体没渲染"。

三条会约束实现的实测事实：

| # | 事实 | 表现 |
| --- | --- | --- |
| 1 | 面板实体必须挂在**能渲染的模型实体**下（`model.addChild(panel)` + `content.addEntity(model)`） | 直接 `content.addEntity(panel)`：面板窗口建了、容器 `visible=true`，画面却一片空白 |
| 2 | `attachments` 作用域每次重组都会重跑，平台按 id 覆盖旧面板 | 自己加"只登记一次"的保护 → 窗口 1 s 后被 `destroy` 且不再重建，还是空白 |
| 3 | 面板实体上没有 `AttachmentPanelComponent`（始终只有 `TransformComponent`） | 别拿"组件在不在"当判据，只能看画面 |

> 本机日志有 `Spatial App attachment V2 enabled: false`，但关着也能画出来，不是排查方向。

对平板设计的影响：**平板必须自带机身模型**（背板 + 边框），Compose 面板作为它的子实体。
这与 §8 的"平板带边框"一致，方案不用改；但不能做"没有模型的裸 UI 面片"。

### 11.4 R3 已验证：网格必须**原地替换**，不能每次新建（2026-10-31，模拟器 6.1.9）

探针 `app/src/main/java/com/spacetraveler/window/probe/MeshRebuildProbe.kt`（开关
`DEBUG_MESH_REBUILD_PROBE`）。几何取"真实舷窗规模"（两图元并集 + 7 cm 边框带，63–75 个三角形），
三种做法各跑 40 次：

| 模式 | 几何计算 均值/最大 | 资源操作 均值/最大 | native 堆增量 |
| --- | --- | --- | --- |
| A：`createWithMeshModel` 新建，不关旧的 | 1.83 / 3.20 ms | **510.79 / 1004.28 ms** | +135 KB |
| B：新建 + 旧 `close()` | 1.19 / 1.99 ms | **471.66 / 979.00 ms** | −522 KB |
| C：`replaceWithMeshModel` 原地换顶点 | 0.81 / 1.85 ms | **2.74 / 12.25 ms** | +3 KB |

三条会决定渲染层写法的结论：

1. **新建一个 `MeshResource` 约 0.5 s**（最坏 1 s）。原来设想的"每帧重建 + 节流"完全不成立，
   按那个写法每次拖动都会卡住半秒。
2. `close()` 确实释放内存（B 的堆增量为负），但**耗时与 A 同级**，不是解法。
3. `replaceWithMeshModel(model, boundingBox)` 均值 2.74 ms、最坏 12.25 ms，且**顶点数变了也能换**
   （实测同一实例在 63 ↔ 75 三角形之间反复替换，40 次全部返回 true）。

落地规则：**建窗时 `createWithMeshModel` 一次，之后所有形状变化一律 `replaceWithMeshModel`**；
每扇窗的"窗面"和"边框带"各持有一个可复用实例，各自更新。编辑期按 16 ms 节流（一帧）。

未验证：真机绝对耗时。模拟器数字不能当性能预算，只能作为"两者差两个数量级"的判断依据。

### 11.6 R4 部分验证：渲染层（2026-10-31，模拟器 6.1.9）

探针 `window/probe/PortholeRenderProbe.kt`（开关 `DEBUG_PORTHOLE_RENDER_PROBE`）：两块合成墙面
各放一扇窗 —— 左：六边形 + 八边形并集的虚拟窗（白粗边框、青填充、橙控制点）；右：L 形凹轮廓的
"真实"窗（白边框、洋红占位窗面）。随后连续 300 次改图元位置模拟拖动。

| 验到的 | 证据 | 档位 |
| --- | --- | --- |
| 网格原地替换，不重建实体 | 拖动全程三角形数稳定（`面=11 带=64 线=64`），并集形状变化时从 `面=9 带=54` 跳到 `面=11 带=64`；无 `替换网格失败` 日志 | 模拟器已验证 |
| 单次 `update` 耗时 | 5.9–11.6 ms（几何 + 三个面的替换 + 材质判断） | 模拟器已验证 |
| 凹轮廓窗面 + 边框带出画 | 连拍 10 张命中 1 张，洋红掩膜 2541 个采样点，包围盒与窗尺寸量级一致 | 模拟器已验证（间歇） |
| 四层（填充 / 边框 / 线 / 控制点）同帧可见 | 未拿到可信单帧 | 未验证 |

**卡点**：模拟器的空间层不是每次都进 `screencap`。静态场景连拍 10 张通常只有 1–2 张含 3D 内容，
连续更新时命中率也不稳定（已回写知识库 **C20**）。所以视觉验收必须"连拍 + 颜色掩膜筛帧"，
不能用单张截图断言没画出来。

复测方法：打开探针开关 → `adb shell screencap` 连拍 10 张 → 脚本按颜色掩膜筛出含内容的帧再判读。

### 11.7 平板 UI 与场景接线的验证状态（2026-10-31）

**模拟器已验证（日志级）**：

| 项 | 证据 |
| --- | --- |
| 平板实体挂载成功 | `TABLET: 设置平板已挂上 at Vector3(x=0.3, y=1.25, z=-0.9)` |
| 面板内容真的被组合 | `TABLET: 面板内容已组合 state=扫描中` → 房间扫描完成后 `state=就绪`（**同一会话内两次**） |
| 三个异步输入的合流 | `EDITOR-HOST: 就绪 墙=... 6.55x3.21 m 平面=14182670 落点=(0.0, -0.58)` |
| 注册表 → 实体树 | `PORTHOLE-SCENE: 新建舷窗 id=1 state=EDITING host=14182670`，无失败日志（网格替换、材质创建全成功） |
| 自动演示链路 | `自动演示开始 → 新建舷窗 → 自动演示结束 records=1`，全程无异常 |

**未验证 / 已验证（2026-10-31 18:00–18:30 追补）**：

- ✅ **像素级可见性**：早先 12 张连拍全 0 是采样通道问题（知识库 **C21**），后续同机型可稳定截到空间层
  （C20/C22）：标定帧里能同时量到背板与面板两块颜色区域；
- ❌ **面板点击**：模拟器的指针事件进不了空间窗口（C13）。但**真实点击已被用户确认可用**
  （用户手动点进了舷窗应用），所以这条降级为"模拟器不能自动化点击"，不是"接不上"；
- ✅ **平板朝向**：`quatFromTo(FORWARD, facing)` 把背板**局部 +Z** 转向玩家；
  面板正面也是 **+Z**，因此面板必须放在局部 **+Z**（玩家这一侧）。
  两次错法的现象都已复现并记录：放板心 → 被盒体挡住，只看到金属板；
  放 −Z → 正面看不见，绕到后面是**镜像**界面；
- ✅ **dp → 米换算**：`LocalPhysicalLengthConverter` 报 **60.8 × 41.6 cm**（1 dp = 0.8 mm）；
- ✅ **屏占比根因（盒体时代）**：`MeshResource.createBox` 的第一参数是**半尺寸**，按全尺寸传会让背板
  变成 2 倍大，屏占比只剩 ~20%。见知识库 `06-api-surface.md` §7.1.1。
  2026-11-08 换成 GLB 壳体后又踩了同类坑（加载路径本身 2 倍），见
  [BUG-0060](../bugs/BUG-0060-glb-entity-load-renders-at-double-size.md)。

**已知的临时措施**（都有注释标明）：

| 措施 | 为什么 | 什么时候撤 |
| --- | --- | --- |
| 叠加的图元沿 `x` 错开 0.18 m | 控制点拖动没做，完全重合等于"点了没反应" | 拖动落地后改回同点 |
| 新窗落在墙面中央（`x=0`） | 还没有"在墙上点选落点"的交互 | 点选交互落地后 |

### 11.5 已实现（当前进度）

**已完成**：
- 几何核心 `window/shape/`（并集 / 边框带 / 三角化 / 凸包 / 控制点定义）；
- 模型与状态机 `window/model/` + `window/session/`（含"仅吸附可融合""重心出墙则下次融合失败"）；
- **渲染层 `window/render/`**（2026-10-31 新增）：

| 文件 | 内容 |
| --- | --- |
| `PlaneFrame.kt` | 平面坐标 ↔ Stage 世界坐标；由 `WallPlane` 构造；`planeIdOf` 把法线 + 偏移量化成稳定 id；由基向量构造无扭转四元数 |
| `FrameMaterialPalette.kt` | 边框 PBR（4 色，带自发光兜底）+ 填充/轮廓/控制点材质（青 / 琥珀 / 红 / 橙） |
| `PortholeSurface.kt` | 「建一次、之后只 `replaceWithMeshModel`」的平面网格槽（R3 的结论固化在这里）；`buildMeshModel` / `boundingBoxOf` |
| `PortholeVisual.kt` | 一扇窗的四层实体：窗面（虚拟=半透明填充，真实=Portal）/ 边框带 / 轮廓线 / 控制点小球；`update(record)` 只改网格顶点与材质 |
| `PortholeScene.kt` | 注册表快照 → 实体树（增删、换墙时重建、真实窗按窗心建/移动宇宙世界） |
| `RealPortholeUniverse.kt` | 渲染层需要的"窗外宇宙"接口（只两样：窗面材质、按位置建世界），由组合根注入 |

- **平板 UI `window/ui/` + `tablet/`**（2026-10-31 新增）：

| 文件 | 内容 |
| --- | --- |
| `ui/PortholeEditorState.kt` | 面板状态与动作：形状选择、尺寸/旋转、新建/叠加/删图元、图形确定/取消确定/取消保存/融合保存、复制真实窗、边框粗细与颜色；`describeConfirm` / `describeMergeFailure` 把拒绝原因翻成一句人话 |
| `ui/PortholeTabletPanel.kt` | Compose 面板：6 个分区（状态 / 形状 / 边框 / 动作 / 复制 / 反馈） |
| `tablet/SettingsTablet.kt` | 背板实体 + `AttachmentPanel` 登记与挂载（守 R2 的三条约束：挂模型实体下、每次重组都登记、内容 lambda 内读状态） |
| `tablet/PortholeEditorHost.kt` | 组合根：三路异步输入（场景容器 / 房间扫描 / 星空贴图）合流；建注册表、会话、场景绑定；`DEBUG_PORTHOLE_EDIT_DEMO` 自动演示 |
| `universe/PortholeSpace.kt` | 「窗外宇宙」工厂：**全场景唯一**的 `SharedUniverseWorld`（锚 Stage 原点，被 N 扇窗的 Portal 面共同引用）+ 星空球 + 几何星点；天球球心跟眼睛走（不跟窗心） |

**未开始**：
- 控制点拖动 / 搬动 / 吸附的输入适配（领域层手势类型已在 §7.1 定义）；
- 旧矩形舷窗改成注册表里的一条 `REAL` 记录（现在两套并存，融合因"没有真实窗成员"而必然被拒）；
- 「标点凸包」图元的 3D 点选入口（面板只给了正多边形与圆）。


**几何核心** `app/src/main/java/com/spacetraveler/window/shape/`（纯几何，零 SDK 依赖）：

| 文件 | 内容 |
| --- | --- |
| `PlaneGeometry.kt` | `Point2`、叉积/点积、有向面积与面积、周长、面积重心、逆时针化、去重复/去共线、点在多边形内（边界算内）、点到线段距离 |
| `ConvexHull.kt` | Andrew 单调链严格凸包（内部点与共线点自动丢弃） |
| `Shape2D.kt` | `RegularPolygonShape`（3–8 边，底边水平）、`EllipseShape`（两焦点 + 半长轴，焦点夹取）、`HullShape` |
| `PolygonUnion.kt` | `unionPolygons`（边分类 + 共边去重 + 最右转拼接，返回正/负面积环）、`regionsOverlap`、`buildFrameBandTriangles`（边矩形 + 凸顶点圆弧扇形） |
| `Triangulation.kt` | 耳切三角化（用于窗面 mesh） |

**模型与状态机** `window/model/` + `window/session/`（纯逻辑，零 SDK 依赖）：

| 文件 | 内容 |
| --- | --- |
| `model/PortholeModel.kt` | `PlaneId`、`HostPlane`（平面坐标以墙心为原点，`contains` 判"重心出墙"）、`FrameThickness`（4/7/11 cm）、`FrameColor`（红/黑/蓝/白）、`PortholeStyle`、`PortholeState`（EDITING/CONFIRMED/REAL）、`PortholeRecord` |
| `session/PortholeRegion.kt` | 从记录取区域多边形、并集、面积重心、面积 |
| `session/PortholeRegistry.kt` | 唯一写者；快照 + 变更回调 + 融合落地 |
| `session/MergePlanner.kt` | 融合计划：连通组扩张、真实窗优先、重心出墙降级、样式取面积最大的真实窗 |
| `session/PortholeEditSession.kt` | 状态机：新建/加图元/改图元/平移/换样式/吸附/确定/取消确定/取消保存/**融合保存**/**复制为虚拟** |

对应单测 `app/src/test/.../window/` 共 **103 个用例**：

- `PolygonUnionTest`（10）：相交/包含/共边/部分共边/分离、U 形封口产生孔洞、两圆并集与解析值 1.3471 m² 对齐；
- `Shape2DTest`（13）：正 n 边形面积与朝向、椭圆采样面积、焦点夹取、凸包剔除、重心、边界判定；
- `FrameBandTest`（8）：边框带面积 `P·w + πw²`、外扩恰好一个宽度、缩放不改宽度、L 形与并集轮廓三角化面积守恒；
- `PortholeSolidTest`（11）：实体窗框体积 = 带面积 × 厚度、`z` 覆盖 `[0, depth]`、玻璃内凹与夹取、逐面法线朝向、无零面积三角形、并集轮廓无 NaN、**凸轮廓网格严格闭合 / 并集轮廓无缺口**、平面环面全部逆时针；
- `MergePlannerTest`（10）：只能吸附时融合、整组被吃、样式取真实窗、重心出墙降级、跨墙不融合、编辑中的窗不被误吃；
- `PortholeEditSessionTest`（12）：两级保存、不连通拒绝确定、取消确定/取消保存、融合后只剩一扇真实窗、复制（凸包无损 / 非凸被简化）；
- `PolygonUnionRobustnessTest`（2）：控制点连续拖动穿过近相切构型时并集不得为空、外轮廓不得凭空分裂；
- `PolygonUnionTangencyTest`（3）：圆心距 0.18→0.50 m 全程扫描无空轮廓、曾经的必现点 0.196 m 必须连通、完全分离时必须两条外轮廓；
- `PortholeRenderGeometryTest`（7）：渲染层"画什么"的契约 —— 虚拟窗取并集轮廓（逆时针、面积介于最大图元与两者之和）、真实窗轮廓原样使用且保留凹角、空白窗返回空轮廓、三类图元各自的控制点数量与位置；
- `PortholeEditorStateTest`（10）：平板动作 → 会话 → 注册表（新建/叠加错开/圆与多边形/图形确定后不能再叠/另建一扇不删上一扇/取消保存）+ 反馈文案（`describeConfirm` 四种结果、`describeMergeFailure` 缺什么就说什么）。

运行：`gradlew testDebugUnitTest --tests "com.spacetraveler.window.*"`
