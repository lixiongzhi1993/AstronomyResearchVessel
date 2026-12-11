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

### 2.1 布置存档（`PortholeSnapshot` v1，2026-11-23）

存档单位是**整份布置**，不是"每扇窗一个键"：一份布置里的状态 / 墙面 / 重心 / 几何必须同时成立，
拆键写会出现"墙是新墙、形状是旧形状"而每个键单独看都合法。

```
v=1
next=4
w=1;REAL;MEDIUM;BLACK;-0.23374914;0.16488838
host=15702528;3.275614;1.6039953
out=4;-3.155614;1.4839953;-2.1037426;-1.4839953;...;3.155614;1.4839953
end
```

| 约定 | 内容 |
| --- | --- |
| 版本 | `v=1`；不认识的版本**整份拒绝**（不是"尽力读"） |
| id 单调 | 连 `next` 一起存，恢复后新建窗不会覆盖已恢复的 id |
| 拒绝条件 | 缺少 `v`/`next`、版本不认识、记录块没配对的 `end`、未知键、未知枚举名、浮点非有限、`id ≤ 0`、id 重复、`next` 不大于最大 id、`REAL` 缺外轮廓 / 虚拟窗缺图元 / 两者同时出现、坐标超 `MAX_COORDINATE_M = 50 m`、图元与顶点数超上限 |
| 失败后果 | `decode` 返回 `null` → 组合根装默认窗；日志 `PORTHOLE-SAVE: 布置存档无效（长度=N），回默认布置` |
| IO | `SharedPreferences("porthole_layout")` 单键 + `commit()`；变更后 1 s 内最多写一次，`dispose()` 补一次 |
| 空布置 | **不落盘**（写 0 扇 = 清空存档）⇒ 删光窗后重启回默认整墙观察窗，不会出现"满墙无窗且没有出口" |
| 恢复顺序 | 必须在任何 `install*Viewport` **之前**，否则玩家的布置会被默认窗顶掉 |
| 宿主重建 | `reconcileHosts`：平面 id 不在当前扫描 / 重心离墙边超过 `RESTORE_WALL_SLACK_M = 0.05 m` ⇒ `host = null`（转背面玻璃），**绝不挪到另一面墙**；平面还在时用**当前扫描**的半宽 / 半高替换存档值 |
| 悬浮自愈（2026-12-05） | `reconcileHosts` 之后过两道纯函数。① `attachFloatingToStoredWall`（侧墙 / 后墙）：用存档 `host` 的**半宽 + 半高**在本次扫描里找与它相差 ≤ 5 cm 的墙；**恰好一面**命中、且轮廓仍落在那面墙矩形内 ⇒ 吸回那面墙（`anchor` / `outline` 原样保留）；多面尺寸相同 ⇒ 不吸（`ambiguousIds`，保持悬浮）。② `attachFloatingToFrontWall`（前墙兜底）：只处理**坐标属于前墙**的 `host == null` 窗 —— 存档里本来没有 `host` 行的悬浮窗，或存档那面墙的**宽度**与本次前墙相差 ≤ 5 cm；轮廓整体落在前墙矩形内（含 5 cm 容差）才吸附。侧墙窗**不参与**前墙兜底（否则会把窗从侧墙吸到前墙，2026-12-05 实测）。理由：离墙窗渲染时本来就画在前墙上（`frameOfPorthole` 的默认面），吸附不挪位；而侧墙窗的平面坐标不能换墙解释（[BUG-0279](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md)） |
| 前墙选择（2026-12-05 收敛） | 唯一出口 `RoomScan.chooseFrontWall(...)` = `noseWall() ?: bestWall(...)`，与注册表是否为空无关。`SurfaceKind.FRONT` 同时是望远镜安装面、离墙窗默认落面、风挡 |

> **差额**：真正的**空间锚点**仍未做。存的是 `planeId` + 墙面平面坐标，与 `CabinLayoutStore`
> 同一口径 —— 跨"重启应用"稳定，跨"换设备 / 重扫房间导致平面 id 变化"不稳定（会转悬浮）。
> 见 [`cockpit-systems.md`](cockpit-systems.md) §8 #7。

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
5. **重心越界检查**（ADR-0006 D10，2026-11-24 修订）：新重心是否落在当前 `WallPlane` 的矩形范围
   （`|u| ≤ halfWidth`、`|v| ≤ halfHeight`）内；不在 → **拒绝这次融合**
   （`MergeRefusal.CENTROID_OUT_OF_WALL`），原班窗一个都不动，平板提示
   「融合后重心会出墙：先把这扇窗往墙内挪一点，再融合」。
   旧的"把 `planeId` 置空、变成悬空窗"口径已作废（见
   [修改报告](../changes/2026-11-24-porthole-undo-redo.md)）。

### 5.3 复制

- 选中一个 `REAL` 舷窗 → 复制出一份 `EDITING` 虚拟舷窗：
  - 形状 = 一个 `ConvexHullShape`（取它的外轮廓；凸包保证了外轮廓能被图元表达——
    **若原外轮廓非凸，复制时取它的凸包**，并在平板里提示「已简化为凸形」）；
  - 样式 = 源舷窗样式；位置 = 源舷窗位置沿平面偏移一点，避免完全重合。

> 这条是 D3「标点几何一律凸包」的直接后果，必须显式告知玩家，否则会以为复制坏了。

### 5.4 真实窗的移动 / 换墙 / 删除（2026-11-23）

| 动作 | 领域入口（`PortholeEditSession`） | 规则 |
| --- | --- | --- |
| 平移 | `moveWindow(id, delta)` | 真实窗平移**外轮廓**、虚拟窗平移全部图元。重心离开墙面 ⇒ `DETACHED_OUT_OF_WALL`，宿主按 D10 置空（背面玻璃），平面坐标保留 |
| 换墙 | `attachWindowTo(id, host, targetAnchor)` | 整扇窗按"旧重心 → 新落点"的位移平移，宿主换成目标平面；落点不在目标墙内 ⇒ `OUT_OF_WALL`（由调用方用 `clampIntoWall` 夹进去） |
| 删除 | `deleteWindow(id)` | 真实窗与虚拟窗都删；`PortholeScene.pruneVisuals` 回收实体与**该窗独有**的宇宙世界 |

- **换墙落点**：`nextWallOption` 按「前 → 后 → 左 → 右 → 地板 → 天花板」轮换（顺序来自
  `buildRoomSurfaces`），`clampIntoWall` 把重心夹进目标墙并留 `WALL_ANCHOR_MARGIN_M = 0.05 m`
  边距 —— 贴边的窗会被下一次恢复判成"重心出墙"。
- **步长**：平板四向移动按钮 `PORTHOLE_MOVE_STEP_M = 0.05 m`（一次 5 cm，20 次 = 1 m）。
- **入口为什么在平板**：模拟器给不了手柄位姿、也命中不了任意 3D 实体（KB C15 / V12），
  3D 抓取只能在真机验。平板按钮与 `porthole move|attach|delete` 调试指令驱动的是**同一套**
  `PortholeEditSession`，真机抓到之后接同一个入口即可。
- **换墙会重建实体**：`PortholeVisual` 的坐标系在创建时固定，换一面朝向不同的墙只改位置不够
  （窗会侧着贴在墙上），`PortholeScene.ensureVisual` 在宿主变化时重建（一次实体创建，不是网格创建）。

### 5.5 撤销 / 重做（2026-11-24，缺口 #30）

- **栈在 `window/session/PortholeEditHistory`**：元素是一份不可变快照
  `PortholeEditSnapshot(records, editingId)` —— 注册表本身就是"整体替换列表"的写模型，
  所以快照就是当时那一整份布置。
- **入栈时机**：`PortholeEditSession` 的每个写方法都走 `mutating { … }`：动作前后比对
  `registry.revision`。**没真改动的动作不占一步**（例如平移被真实窗互斥挡住、删除不存在的 id）；
  revision 变了才压栈并清空重做栈。
- **容量 50**（`DEFAULT_UNDO_CAPACITY`）：满栈从栈底丢最旧的。按 5 cm 移动步长算，
  50 步 ≈ 2.5 m 的连续移动，够走完一次布置。
- **`nextId` 不回卷**：撤销恢复旧 id，但注册表的 `nextId` 继续递增 —— 避免"同一个 id 先后
  指两扇不同的窗"污染日志与场景实体；代价是 id 会出现空洞。
- **入口**：平板「保存与融合」页底部的「撤销」「重做」两颗按钮（按 `canUndo` / `canRedo` 置灰）
  + `porthole undo` / `porthole redo` 调试指令（回执带 `可撤销=<n> 可重做=<n>` 与当前清单）。
- **不覆盖落盘**：撤销只改内存里的布置，存档仍按既有 1 s 节流写；要立刻落盘用 `porthole save`。
- **不变式**：撤销 / 重做之后 `editingId` 一定指向存在的窗或 `null`
  （`PortholeEditorState.syncEditingIdFromSession()` 在代码里保证）。

### 5.6 叠加落点与上限（2026-11-24，缺口 #31）

- **尺寸上限在领域层**：`window/model/PortholeShapeLimits.kt` 是区间的唯一来源
  （`MIN_SHAPE_RADIUS_M` / `MAX_SHAPE_RADIUS_M`，外接半径 0.10–0.60 m）。
  `beginVirtual` / `addShape` / `replaceShape` 三处入口都过 `clampedToSizeRange`（等比夹取，
  支点是自身重心）；**凸包不夹** —— 它来自「复制真实窗」，尺寸是那扇窗的尺寸。
  平板滑块只读这两个常量，不再自己定义一份。
- **每窗最多 6 块图元**（`MAX_SHAPES_PER_WINDOW`）：`addShape` 返回 `AddShapeResult`，
  到上限时 `SHAPES_LIMIT_REACHED`，注册表不动、也不占一步撤销。
- **落点夹取**（`window/session/StackPlacement.kt` 的 `stackedShapeCenterM`）：
  第一块用组合根给的墙内落点；之后沿 `x` 每块 0.18 m，并按"整块图元都在墙面内"夹取
  （四边留 5 cm）。夹完与已有图元重心重合（1 mm 内）⇒ 返回 `null`，平板提示
  「墙面已经放不下更多图元了：先删一块，或把窗往墙内挪一点」。
  悬浮窗（`host == null`）不夹取。
- **为什么"整块图元在墙内"而不是"重心在墙内"**：并集是各图元的子集，前者更强，
  顺带保证 D10 的不变式；而只看重心时，一块 0.6 m 半径的图元可以有一半挂在墙外却仍算合法。
- **调试入口**：`porthole stack <n>` 走同一条 `PortholeEditorState.addShapeToCurrent`，
  回执带"请求 n 次 → 图元 x→y（上限 6）· 最后一句话 · 当前记录"。
- **已知限制**：落点基准仍是**墙心**（`spawnCenterM`），不是当前窗的重心 ——
  把窗挪到墙边再叠加，新图元会落在墙心附近、可能与已有图元不连通（与"在墙上点选落点"一起改）。

---

## 6. 吸附

### 6.0 承载面准入（2026-11-24，缺口 #32）

**只有准入通过的面才能装舷窗。** 判定唯一实现在 `room/HostSurfaceRules.kt`（纯几何 + 纯语义、零 SDK），
适配层只负责造数据，渲染与选墙都不得自己再写一份。

| 面 | 准入条件 | 拒绝原因 |
| --- | --- | --- |
| 墙 | 语义 ∈ {`WALL`, `UNKNOWN`, `NONE`} 且 `\|n.y\| ≤ 0.7071`（45°） | `NOT_STRUCTURAL`（门 / 窗 / 家具）· `TOO_OBLIQUE`（坡面） |
| 地板 | `\|n.y\| ≥ 0.7071` 且高出**最低那块地板** ≤ `FLOOR_LEVEL_BAND_M = 0.20 m` | `ABOVE_FLOOR_BAND`（桌面 / 床面） |
| 天花板 | `\|n.y\| ≥ 0.7071` 且离最低地板 ≥ `CEILING_MIN_HEADROOM_M = 1.80 m` | `BELOW_HEADROOM`（桌面 / 柜顶 / 书架隔板） |

- **45° 是唯一分界线**：`cos 45° ≈ 0.7071`；恰好 45° 按坡面处理（稳定、不随浮点摇）。
- **高度一律相对最低地板**，不用绝对高度：模拟器地板实测在 `y ≈ 0.39 m`（KB C51），
  Stage 原点不在玩家脚下。
- **没扫到地板**时天花板以 `y = 0` 兜底（宁可多认一块天花板，也不让头顶的窗整片消失）。
- **已知边界**：这间屋只扫到一块 `FLOOR` 候选时，它就是基准、任何高度都判不出来 ⇒ 一律准入
  （错认一块桌面看得见，整间屋无承载面则等于装不上窗）。
- **语义主导**：一面墙被门洞切开时按三角形面积计票取主导语义；合并碎片时取面片最大者的语义。
- **状态机**：`READY` 要求 `hostWalls()` 非空；有墙但 0 面可承载 ⇒ `NO_WALL` + 理由，
  走「重新扫描 / 演示房间」两个出口。
- **调试**：`room surfaces` 逐项打出准入 / 拒绝原因、地板基准、各方位承载面。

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

### 6.2.1 舱内物体放置类别（2026-12-06）

舱内每一件可搬动物体都有一个**放置类别**（`CabinPlacementRule`），决定它能摆在哪、要不要撞：

| 类别 | 物体 | 允许位置 | 体积碰撞 |
| --- | --- | --- | --- |
| `VOID_ALLOWED` | 飞行控制组件三件套（油门 / 摇杆 / 控制台）、平板电脑、舷窗 | 虚空（不贴面）或贴墙 / 贴地皆可 | 彼此**有**碰撞；虚空里的舷窗画成透明玻璃片 |
| `WALL_ONLY` | 望远镜（含球冠形舷窗） | **必须贴墙** | 与真实舷窗互斥，且**主动避让**已有窗（`TelescopeInstallPlacement.chooseWallAnchorX` 在墙上找空段） |
| `WALL_OR_FLOOR` | 沉浸式星图 | 贴墙或贴地 | **自身内部无体积碰撞**（走进球体内部不挡），但与房间**墙壁有**体积碰撞：中心被夹在准入地板范围减去半个立方体边（`1.0 m`）以内 |

**重叠判据（`CabinCollision`）**：把每件物体在当前姿态下的水平包围盒投影成 **2D OBB**，
用**分离轴定理（SAT）**判相交，再加一个安全间隙；相交即拒绝落位（停在上一个合法位置）。
之所以只用水平 2D 而不是 3D：舱内物体都立在地板上、高度差不是玩家关心的重叠形态，
而 3D SAT 会把"放在同一块地板上、不同高度"的两件误判成重叠。

**驾驶三件套默认重叠已解决**：`CockpitLayout` 的左右控制器横向偏移从 `0.46 m` 调到
**`DEFAULT_CONTROL_X_M = 0.60 m`**，使摇杆 / 油门的外缘与控制台不再相交（早先"三件套摆上去就叠"
就是这里 0.46 不够）。

### 6.3 墙体截断

本轮**不做**（ADR-0006 D13）。超出墙面的部分会悬空或嵌进相邻墙，属已知缺陷。

### 6.4 墙体遮挡与挖孔（2026-12-03；第四版改为柱体口径）

房间逐像素遮挡体（`room/adapter/RoomMeshOccluder`）把**扫描到的墙面**也写进深度缓冲。
舷窗玻璃只要落在墙面的**远侧**，就会被墙按像素整块剔除，表现为"窗里一个像素都不出"。
三种形态都会踩到：

- **凸面球冠窗**（望远镜那扇）：窗心在墙面外，玻璃向墙外鼓约 0.40 m；
- **内凹窗洞里的窗**：窗面比墙面更靠外；
- **普通平面窗的窗框**：窗框画在轮廓外侧、有 4–11 cm 的厚度，斜看时总有一段落在墙的远侧。

**规则（2026-12-03 用户第四版）**：舷窗**吸附在墙上**时，存在一个「防墙壁遮挡区间」——
以**窗的边框轮廓为截面**、沿墙面法线两侧各 0.5 m（合计 **1 m**）拉出来的**柱体**，
窗本身被夹在柱体中间层。柱体范围内的墙面三角形一律从遮挡体里挖掉，不参与深度。

- **只有吸附状态生效**。离墙（`host == null`）的窗**没有**这条区间：它按普通虚拟物体，
  被所有物体与房间网格按空间位置关系正常遮挡。这是用户明确的口径，不是遗漏。
- 截面用**轮廓本身**，不是"重心 + 外接半径"的圆：细长窗的外接圆半径是 1.02 m 量级，
  会在两端多挖掉整块墙；矩形窗的四个角在圆内、轮廓外，也必须保留。
  实现上等于给轮廓做一次 Minkowski 膨胀（三角形与轮廓相交，或平面内离轮廓 ≤ 余量）。
- 两侧对称 `±0.5 m`：旧的"内 +0.55 / 外 −0.45"是分别迁就球冠（外 0.40 m）与床头板
  （内 0.30 m）量出来的两段，两段都在 0.5 m 以内，对称口径把它们一起覆盖。
- 现实里那里本来就是个洞 —— 墙在窗缘以内不存在，所以这不是特例，是墙面几何的正确表示。
  规则本身是纯几何（`room/occlusion/PortholeAperture`），与"这扇窗是什么形状"无关。

**"被画在哪面墙上"只有一个答案**：`window/render/PortholePlaneFrames.frameOfPorthole` ——
渲染侧（`PortholeScene.frameOf`）对每一扇窗都要能回答；挖孔侧
（`aperturesOfPortholes`）只对**吸附着**的窗问同一个问题。
吸附着但这次扫描没扫到那面墙时，渲染侧退回默认面（前墙）照样把窗画出来，
挖孔也跟着挖默认面。两边各算一套就会出现"墙上画着一扇窗、没人挖那面墙"（BUG-0255 #2）。

| 项 | 取值 | 依据 |
| --- | --- | --- |
| 挖孔区来源 | 注册表里每一扇**吸附在墙上的**窗（`window/render/PortholeApertures.aperturesOfPortholes`）+ 望远镜那扇球冠窗（单独一条） | 望远镜由安装流程直接建，不进 `PortholeRegistry`；两路在组合根合并 |
| 截面 | 窗的**边框轮廓逐点**换算到 Stage（`regionOutline` → `PlaneFrame.toWorld`） | 与吸附点 / 融合判据同一份几何；圆形窗缘按 24 边形采样 |
| 中心 | 轮廓的**面积重心**（`polygonCentroid`） | 与吸附点、融合判据同一个点；只用于诊断读数与快速排除 |
| 窗框 | 该窗当前档的 `FrameThickness.bandWidthM`（4 / 7 / 11 cm） | 窗框是每扇窗自己的档位，写死常数在换档后对不上 |
| 安全余量 | `DEFAULT_CLEARANCE_M = 0.05 m` | 吸收扫描三角形尺寸：挖孔边缘通常比理论值大一个三角形，宁可多挖 5 cm 也不留毛刺 |
| 柱体厚度 | `DEFAULT_HALF_THICKNESS_M = 0.5 m`（两侧各 0.5，合计 1 m） | 用户 2026-12-03 口径：窗夹在 1 m 柱体的中间层 |
| 朝向判据 | 三角形面法线与墙法线的 `\|cos\| ≥ 0.70` | 扫描面有起伏与法线噪声，0.90 会漏掉一批朝房间的墙块 |
| 相交判据 | 三角形与**膨胀后的轮廓**真相交或距离 ≤ 余量（顶点在内 / 轮廓点在内 / 边相交） | 长条三角形横跨窗洞时质心可能在洞外，按质心判会留下挡在洞前的墙块 |

**不变式**：
挖孔后，柱体覆盖的墙面三角形不再写深度；柱体之外（离开轮廓 ≥ 一个三角形）的墙面三角形
保持原样；离墙窗一条都不挖。

**重建时机与幂等**：`RoomMeshOccluder.carvePortholes` 每次都从锚点**原始三角形**重筛，
所以窗移动 / 换墙 / 删除 / 存档恢复都可以直接整体重算，不需要增量记账。
触发点四处：遮挡体就绪、房间扫描换代、舷窗布置变更、望远镜安装。
注册表一次编辑会连发多次变更，
所以监听**只置脏位**，帧循环里合并成一次重算。

**成本口径（2026-12-10 按实测重写，旧值"几十毫秒级"已作废）**：单锚点是几十毫秒，
但一次重算要过**全部锚点**，成本随锚点数线性增长 —— 模拟器 48 个锚点、3 扇窗实测
**1.9–2.2 s**（其中约 1.2 s 花在"扫完发现没被切到"的锚点上，建网格合计约 200 ms）。
因此两条硬要求：

1. **必须先预筛**：用锚点内容空间 AABB 与 `PortholeAperture.mayTouchBox`
   （球形外包半径 = `carveRadiusM + halfThicknessM`）排除"确定碰不到柱体"的锚点。
   预筛只许拒绝确定不变的锚点（被拒绝的锚点与原实现 `carved == 0` 结论一致），
   锁在 `PortholeApertureTest.预设只拒绝确定碰不到柱体的包围盒`。
2. **扫描必须在 IO**：顶点变换 + 逐三角形判定 + `MeshModel` 数据在 `Dispatchers.IO` 上算完，
   主线程只做 `MeshResource.createWithMeshModel` 与 `mesh` 赋值（与下面的线程纪律同一条）。
   依据：BUG-0356，修复前 `room carve off→on` 1983 ms、修复后 233 ms。

**空表语义**：`carvePortholes(emptyList())` = 把挖过的洞**补回整块墙面**（按锚点重新加载原始网格）。
玩家删光舷窗后，墙上不能留一个没有窗的洞。

**线程（2026-12-05 起，ANR 后补）**：建遮挡体 / 挖孔 / 恢复这三条路径里的**平台调用**
（`MeshTrackingManager.loadAllAnchors`、`MeshResource.loadFromMeshAnchor`）一律在
`Dispatchers.IO` 上跑；主线程只做 ECS 实体装配与 `mesh` 赋值。每个锚点**独立 4 s 上限**，
超时只丢那一份遮挡、不阻断其余锚点。依据：模拟器实测每份 **180–1787 ms**（48 个锚点），
留在主线程就是按"每份几百毫秒 × N"吃干净 5 s 输入派发窗口（2026-12-05 的 4 份 ANR 同栈，
BUG-0049 第 21 次 / KB C97）。另注意 `loadAllAnchors()` 的续体被平台 `resumeUnconfined`
就地恢复 ⇒ `withContext(IO)` 之后紧接着的代码会回到主线程，重活必须**另起一次** `withContext(IO)`。
`carvePortholes` 因此是 `suspend` 且用 `Mutex` 串行（布置变更一帧内可能连发多次）。

**取证开关**：`room carve on|off` 只关这一条（`carvePortholes(emptyList())` = 墙面补回整块），
其余遮挡机制一概不动。逐像素 A/B 必须用它；`cockpit occluder off` 会让件级判定接管，
差异里混着两套机制，不能当挖孔的 A/B 手段（BUG-0255 踩坑教训）。

**已知边界**：柱体内的贴墙家具，若正面与墙同朝向且落在轮廓范围内，也会被一起挖掉
（朝向与相交两条判据挡不住"正好贴着窗的家具正面"）。大窗（轮廓数米级）的截面外接半径随之放大，
附带挖掉的三角形数量显著上升 —— 真机若看到"窗前家具被挖穿"，先调薄柱体或收小余量，不要加新规则。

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

**手势 → 编辑意图（2026-12-06）**：除了手柄，手部追踪也产出同一组 `EditGesture`：

| 手势 | 适配层映射 |
| --- | --- |
| 握拳（`GRAB`） | `MoveWhole` —— 但**只对角色的抓握部位**（`grabArea`）生效；命中非抓握部位不搬动物体，交给该部位的交互（按钮 / 打开平板等） |
| 捏合（`TAP`） | 点击等价的选中 / 确认（编辑器的按钮与 HUD） |
| 手枪（`AIM`） | 指向射线（与手柄射线同一条） |
| 拇指并拢（`CONFIRM`） | 确认当前落点（地表指向移动用；编辑器里相当于"放下"） |

手势判定与去抖在 `hand/` 的 `HandGestureClassifier` / `HandGestureTracker`；编辑器只收
`EditGesture`，不认原始关节。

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
| 动作 | 图形确定 / 取消确定 / 取消保存 / 融合保存 / 复制 / **撤销 / 重做**（保存与融合页底部一行；按 `canUndo` / `canRedo` 置灰） |
| 状态 | 当前舷窗状态、是否吸附中、是否可融合（含不可融合的原因） |

- **选中对象**：看向真实舷窗按扳机 → 它成为平板的「当前对象」。

### 8.1 设置页与操作说明（2026-11-23，缺口 #26）

设置页（齿轮图标 → `tablet/settings/SettingsAppScreen.kt`）自 2026-11-23 起分八组：

| 组 | 控件 | 落地状态 |
| --- | --- | --- |
| 宇宙数据 | 「开启虚拟天体」开关 | 已有 |
| 导航球 | 半径滑块、标定物显隐、目标可见范围滑块 | 已有 |
| 分级渲染 | 注视分区（Toggle）+ 注视区半角（Stepper） | 已有 |
| 画质预设 | 三行（流畅 / 标准 / 精细）+ 一行当前档说明 | **2026-11-23 新增**。预设**不存自己的状态**：`targetOf` 写「星空贴图 + 注视分区」两项，`presetOf` 由这两项反推；玩家手工改过任一项就显示「自定义」。映射 流畅 = 2K + 注视分区开、标准 = 4K + 注视分区开、精细 = 8K + 注视分区关；**模拟器的精细落 4K**（8K 约 134 MB 撑不住，KB C30） |
| 星空贴图 | 2K / 4K / 8K 三选 | 已有 |
| 显示与文字 | 平板字号三档（小 0.90 / 标准 1.00 / 大 1.15）、天体视界圈显示开关 | **2026-11-23 新增**。字号经 `TabletPanelDensity(fontScale)` 只灌 `Density.fontScale`，**只缩 sp、不动 dp**（行高与卡片内边距不变，`TabletMetrics` 的 137 处引用零改动）；视界圈开关**只决定画不画这条线**，`WorldHorizon.speedCapKmPerSecond` / `forcesSublevelAt` 的调用一行未改 ⇒ 隐藏后仍然限速、仍然强制退跃迁 / 超巡 |
| 语言 | 中文 / English 两行（勾选当前项）+ 一行边界说明 | **2026-11-23 新增**（缺口 #27）。存 `app.language`，`TabletShell` 用 `Context.localizedContext(语言)` 供一份本地化 `LocalContext`，**切换立刻生效、不重启进程**；日志与调试读数**不随它变**。**边界说明写在页脚**：飞行 / 航线 / 星图读数已随语言切换（`P3-C8b`，2026-11-23）；舱内 HUD 四面板也已随语言切换（`P3-C8c`，同日，标题与行标签取 `NAV` / `FLY` / `SKY` / `AUX` 等缩写守住行宽）；**专名走显示层映射**（`P3-C8d`，同日）：`ReadoutTexts.displayName` 把 `水星` 渲染成 `Mercury`、`星系群 PGC 1014` 渲染成 `cluster PGC 1014`，而 `Planet.name` / `StarMapTargets.name` 与 `WarpTarget.id` **不动**（存档、航线草稿、搜索输入、锁定匹配仍用数据名）。未收录的真实专名原样显示。**2026-11-24 补齐尾项**（`P3-C8e`）：桌边星图触摸面板（`StarMapTabletPanel`，挂在驱动台沿、不在 `TabletShell` 树下）的标题 / 锁定状态 / 三个按钮 / 平移盘提示 / 旋转轮提示 / 状态行也随语言切换——它拿不到平板的 `LocalContext`，语言经 `StarMapSandboxHost.panelTexts`（state，由 `PortholeEditorHost.registerPanel` 写）进面板；**重新登记面板不会重跑登记 lambda**，所以 `CompositionLocal` 注入无效。状态行改成结构化 `StarMapMessage`（25 变体），句子只在 `ReadoutTexts.starMapMessage`，日志与调试回执固定中文。星图搜索接受列表标签原样回填（`· 星系` / `· galaxy` / `· 行星系 #4` / `· planetary system #4`），写明层级时只回那一条。**触摸端字母键盘仍不做** |
| 帮助 | 一行「操作说明」入口 | **2026-11-23 新增**。进独立页 `TabletRoute.HelpApp`（`tablet/help/HelpAppScreen.kt`），按载体分六段（平板 / 驾驶台 / 导航 / 舷窗 / 舱内与窗外 / HUD 四面板）；`back()` 回**设置页**而不是主屏 |

**五条长期约束**（改这里之前先读）：

1. **预设不许变成第三种状态**。再想加画质项时，先加到 `targetOf` / `presetOf` 的映射里，不要让预设自己存一份值。
2. **字号只缩 sp**。任何需要"整体放大"的需求都不走这个开关（那是另一件事，会改布局与信息量）。
3. **视界圈开关只影响绘制**。任何"关掉圈顺便放宽限速"的提议都违反 [first-principles.mdc](../../.cursor/rules/first-principles.mdc) §四。
4. **语言只有两档，且不跟随系统**。第三档会造出"选了一个没有完整译文的档"；语言变更只许换 `LocalContext`，不许改成"重启应用才生效"或"顺手改全局 Configuration"（那会让日志也跟着漂）。
5. **明确不摆的控件**：音量（项目零音频）、舒适暗角（平台无主画面后处理入口）。理由见 [修改报告](../changes/2026-11-23-settings-completion.md) §5；设置页自己也不许把"还没实现的项目"先摆上来。

---

## 9. 模块与文件

```
app/src/main/java/com/spacetraveler/
  window/
    shape/      Point2 Point3 MeshTriangle3 Shape2D PolygonUnion PortholeSolid
                PlaneGeometry Triangulation ConvexHull                            ← 零 SDK
    model/      PortholeRecord PortholeStyle PortholeState HostPlane PlaneId
                PortholeShapeLimits（尺寸 / 数量上限的唯一来源）
    session/    PortholeRegistry PortholeEditSession MergePlanner StackPlacement
                PortholeRegistrySubscription（监听成对：换表先摘旧 / detach 幂等）
                PortholeRegistryCodec（存档编解码）PortholeWallOptions（换墙 / 夹取）
                PortholeStore（`SharedPreferences("porthole_layout")` 单键存档 IO，2026-12-05 从 `platform` 迁入，R7）    ← 零 SDK
    render/     PlaneFrame FrameMaterialPalette PortholeSurface PortholeVisual       ← 唯一碰 SDK
    editing/    PortholeEditorState PortholeTexts                                   ← 平板状态机，零 SDK
    pages/      PortholeApp PortholePage OverviewPage ShapePage FramePage
                SavePage ListPage CopyPage PageFormat PageScaffold                  ← Compose，不碰 SDK 渲染
    activity/   EyeTrustGate GazeDirectionSmoother WindowActivityCulling WorldContentTier ← 分档活性判定
    demo/       FlightViewportLayout MarkedWallViewport MultiPortholeLayout WallMarkerOutline ← 默认窗 / 演示布置
    probe/      MeshRebuildProbe（R3） PortholeRenderProbe（R4）
  tablet/       SettingsTablet（背板 + 面板挂载） PortholeEditorHost（组合根）
  room/         HostSurfaceRules（承载面准入的唯一判定源：门 / 窗 / 坡面 / 桌面床面）   ← 零 SDK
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
| **单图元**尺寸范围 | **外接半径 0.10 – 0.60 m**（外接尺寸 0.2 – 1.2 m） | 0.10 m 是"还能看清窗内星空"的下限；0.60 m 等于旧矩形观察窗的宽度。**旧值「0.2 – 3.0 m」是整扇窗的口径**（融合后 / 复制真实窗可以更大），不是单块图元的上限 —— 2026-11-24 修正（ADR-0006 D15） |
| 每窗图元数上限 | **6** | 并集是 O(n²)，桌面 JVM 实测 6 个 96 段圆 9.94 ms、8 个 14.04 ms、12 个 25.70 ms；重建预算 16 ms，取 6 留 1.6 倍余量给真机。见 [修改报告](../changes/2026-11-24-porthole-size-and-stack-limits.md) §2.2 |
| 叠加错开步长 | 0.18 m | 默认半径的 0.7 倍：两块必然重叠、又能一眼看出加了一块 |
| 叠加落点边距 | 5 cm | 与换墙（`WALL_ANCHOR_MARGIN_M`）、存档恢复同一档；夹取要保证"整块图元在墙内"，不是只看重心 |
| 悬浮阈值 | 0.6 m | 约一臂；再远玩家够不到 |
| **承载面倾角分界** | **`HOST_TILT_AXIS_COMPONENT = 0.7071`**（`\|n.y\|`） | `cos 45°`：墙要 ≤ 它、水平面要 ≥ 它。超过 45° 的斜顶 / 斜坡 / 台阶面既不是墙也不是地板天花板。恰好 45° 按坡面处理（稳定、不随浮点摇） |
| **同一层地面的高度带** | **`FLOOR_LEVEL_BAND_M = 0.20 m`** | 相对**最低那块地板**：住宅台阶 0.15–0.20 m 能过，桌面 / 床面（高出地板 0.45 m 以上，**本项目未实测**）被排除。模拟器地板在 `y ≈ 0.39 m`（KB C51），不能拿绝对高度判 |
| **天花板最小净高** | **`CEILING_MIN_HEADROOM_M = 1.80 m`** | 人眼高 1.6 m + 20 cm 余量（与 `MIN_NOSE_WALL_HEIGHT_M` 同口径）；比这矮的"天花板"是桌面 / 柜顶 / 书架隔板。模拟器层高 3.30 m，正常天花板不会被误伤 |
| 椭圆采样 | 96 段 | ≤1.5 m 时弦高 < 1 mm |
| 焦点夹取 | `c ≤ 0.98·a` | 避免退化 |
| 埋墙深度 | 2 cm | 沿用旧值，避免 z-fighting |
| **挖孔余量** | **`DEFAULT_CLEARANCE_M = 0.05 m`** | 吸收扫描三角形尺寸；挖孔边缘通常比理论值大一个三角形，宁可多挖 5 cm 也不留毛刺（§6.4） |
| **防遮挡柱体厚度** | **`DEFAULT_HALF_THICKNESS_M = 0.5 m`**（两侧各 0.5，合计 1 m） | 用户 2026-12-03 口径：窗被夹在 1 m 厚柱体的中间层。两侧对称覆盖球冠（外 0.40 m）与窗洞侧壁 / 床头板（内 0.30 m），旧的两段不对称值（0.55 / 0.45）作废 |
| **墙面朝向判据** | **`WALL_FACE_MIN_ALIGNMENT = 0.70`**（`\|cos\|`） | 扫描面有起伏与法线噪声；0.90 会漏掉一批朝房间的墙块，窗洞边缘留毛刺 |
| **挖孔截面** | **窗的边框轮廓逐点**（圆形窗缘按 24 边形采样），向外膨胀「窗框档带宽 + 余量」 | 写死一个半径会在细长窗两端多挖、在圆窗四角多挖；截面必须是每扇窗自己的轮廓 |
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
| 模拟器（2026-11-24 已验证） | 撤销 / 重做：20 次 `porthole move` ±0.01 m → 20 次 `undo` 回到 `(-0.184,0.165)`、第 21 次回最初 `(-0.234,0.165)` → 21 次 `redo` 逐步复原；空栈回执「没有可撤销的编辑」 |
| JVM（2026-11-24 已验证） | 融合重心出墙拒绝：`MergePlannerTest` 断言 `plan == null` + `refusal == CENTROID_OUT_OF_WALL`；`PortholeEditorStateTest` 断言提示原文且注册表未被改。**模拟器 UI 路径未走**（无 `porthole merge` 指令，越界几何要手工摆） |
| 模拟器（2026-11-24 已验证） | 叠加上限：`porthole stack 8` ⇒ `图元 0→6（上限 6）` + 回执「一扇窗最多 6 块图元」；叠满后 `stack 2` 仍是 6 块、且不吃撤销步；6 次 undo / redo 图元 6→0→6 |
| JVM（2026-11-24 已验证） | 尺寸上限与叠加夹取：`PortholeShapeLimitsTest` 6 例（外接半径 / 夹取 / 凸包豁免）、`StackPlacementTest` 5 例（步长 / 窄墙夹取 / 放不下返回 null / 悬浮不夹）；`PortholeEditSessionTest` 断言 2 m 半径写进记录是 0.6 m、0.01 m 变 0.10 m。**叠加夹取的模拟器路径未验**（演示房间的墙远宽于 6 块总跨度，夹取不可达） |
| 模拟器（2026-12-03 已验证） | 舷窗墙面挖孔：2 扇真实窗 + 望远镜 ⇒ `舷窗挖孔区 触发=遮挡体就绪 窗=2 望远镜=1 合计=3`、`舷窗挖孔 吸附区=3 重建锚点=5 挖掉三角形=250`；逐扇 `porthole side` 均 `Portal=开 显示=星空 面可见=true` |
| 模拟器（2026-12-03 第四次改口径后已验证） | **柱体口径**：默认布置 1 扇吸附窗 + 望远镜 ⇒ `舷窗挖孔区 … 窗=1（吸附=1 离墙=0不挖） 望远镜=1 合计=2`、`舷窗挖孔 吸附区=2 重建锚点=10 挖掉三角形=3690`；`room carve off` 后同机位逐像素 A/B `平均差=6.90`、`差异>8=7.66%`，差异块只落在窗面（8×8 分块其余全 0.0），`room carve on` 再拍与关之前 `平均差=0.000`（完全回到原状） |
| 模拟器（2026-12-03 第四次改口径后已验证） | **离墙窗不挖**：存档里那扇 `墙=悬浮` 的整墙窗冷启 ⇒ `舷窗挖孔区 … 窗=0（吸附=0 离墙=1不挖） 望远镜=1 合计=1`（按用户口径，离墙窗被墙正常遮挡） |
| 模拟器（2026-12-05 已验证） | **悬浮自愈**：存档里那扇 `host == null` 的整墙窗冷启 ⇒ `PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附回前墙 1）`、`PORTHOLE-RENDER … -> UNIVERSE`（修前 `DETACHED_GLASS`）、`porthole side 显示=星空 Portal=开`、`舷窗挖孔区 窗=1（吸附=1）望远镜=1` → `挖掉三角形=3475`；存档回写 `host=<当前平面>`。判据与未覆盖项见 [BUG-0279](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md) |
| 模拟器（部分验证） | R4 渲染层：网格/实体生命周期与凹轮廓窗面可证，四层同帧可见未拿到（见 11.6） |
| 模拟器（2026-11-24 已验证） | 承载面准入读数：`room surfaces` ⇒ `墙 11→准入 11`、`FLOOR@0.39 准入`、`CEILING@3.69 准入`、`地板基准=0.39m`、`承载面=12 方位 + FLOOR + CEILING`；`room status` 仍是 `READY 墙=11`（准入没有把真实房间扫空） |
| JVM（2026-11-24 已验证） | 承载面准入：`HostSurfaceRulesTest` 23 例（门 / 窗 / 家具语义拒绝、44° 准入与 45°/53° 拒绝、未归一化与零长法线、地板基准取最低、桌面 / 床面拒绝、台阶准入、低天花板拒绝、无地板兜底、只有一块地板时的边界、方位 45° 分档与 alignment）。**模拟器上没有门 / 窗语义面与家具候选**，那几支只有 JVM 覆盖 |
| 模拟器（2026-11-24 已验证） | 场景重建的监听不增长：`room retry` ×3 与 `room demo → retry` 后 `porthole list` 恒 `监听=3`（持久化 / 面板 / 场景各 1）；重建日志 `注册表监听=1`（旧场景 / 旧 space / 旧面板状态释放后只剩持久化），每次重建只 `建窗排队 本次入队=1`；`porthole side` 复测 `窗=1 Portal=开 显示=星空` |
| JVM（2026-11-24 已验证） | 监听成对：`PortholeRegistrySubscriptionTest` 6 例（订阅一次 / 同表重复订阅不叠 / 换表先摘旧 / detach 幂等 / 脱开后无回调 / 10 次重建后恒 1）；`PortholeEditorStateTest` 断言 `detach()` 后 `listenerCount` 回 0 且不再镜像注册表 |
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
| 叠加的图元沿 `x` 错开 0.18 m | 控制点拖动没做，完全重合等于"点了没反应" | 拖动落地后改成"由玩家摆位置"；**错开步长 + 落点夹取**本身是长期规则（ADR-0006 D15） |
| 新窗落在墙面中央（`x=0`） | 还没有"在墙上点选落点"的交互 | 点选交互落地后 |

### 11.5 已实现（当前进度）

**已完成**：
- 几何核心 `window/shape/`（并集 / 边框带 / 三角化 / 凸包 / 控制点定义）；
- 模型与状态机 `window/model/` + `window/session/`（含"仅吸附可融合""融合重心出墙即拒绝""撤销快照栈"）；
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
| `porthole/PortholeSpace.kt` | 「窗外宇宙」工厂：**全场景唯一**的 `SharedUniverseWorld`（锚 Stage 原点，被 N 扇窗的 Portal 面共同引用）+ 星空球 + 几何星点；天球球心跟眼睛走（不跟窗心） |

**未开始**：
- 控制点拖动 / 搬动 / 吸附的输入适配（领域层手势类型已在 §7.1 定义；**移动 / 换墙 / 删除已在平板与调试通道落地**，见 §5.4，缺的是 3D 抓取这一层）；
- 旧矩形舷窗改成注册表里的一条 `REAL` 记录（现在两套并存，融合因"没有真实窗成员"而必然被拒）；
- 「标点凸包」图元的 3D 点选入口（面板只给了正多边形与圆）。

**2026-11-23 追加（`P3-C1`）**：
- 布置存档：`PortholeSnapshot` v1（`window/session/PortholeRegistryCodec` + `window/session/PortholeStore`，
  组合根"先恢复再装默认窗" + 变更后 1 s 节流落盘），细节见 §2.1；
- 真实窗编辑：`moveWindow` / `attachWindowTo` / `deleteWindow` + `PortholeWallOptions`
  （换墙轮换、夹进目标墙留 5 cm），平板「全部舷窗」操作卡，细节见 §5.4；
- 模拟器实测：重启后 id / 轮廓 / 重心 / 平面 id 逐项一致；坏存档整份回默认。
  判据与未覆盖项见 [修改报告](../changes/2026-11-23-porthole-persistence-and-editing.md)。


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
| `model/PortholeShapeLimits.kt` | 单图元尺寸区间的**唯一来源**：`MIN_SHAPE_RADIUS_M` / `MAX_SHAPE_RADIUS_M`（外接半径 0.10–0.60 m）、`MAX_SHAPES_PER_WINDOW`（6，附实测表）、`enclosingRadiusMOf`、`clampedToSizeRange`（凸包豁免） |
| `session/PortholeRegion.kt` | 从记录取区域多边形、并集、面积重心、面积 |
| `session/PortholeRegistry.kt` | 唯一写者；快照 + 变更回调 + 融合落地 |
| `session/MergePlanner.kt` | 融合计划：连通组扩张、真实窗优先、**重心出墙即拒绝**（`MergeOutcome` / `MergeRefusal` 唯一判定入口）、样式取面积最大的真实窗 |
| `session/PortholeEditSession.kt` | 状态机：新建/加图元/改图元/平移/换样式/吸附/确定/取消确定/取消保存/**融合保存**/**复制为虚拟**/**撤销 / 重做**（写方法统一走 `mutating{}`；`addShape` 返回 `AddShapeResult`） |
| `session/PortholeEditHistory.kt` | 撤销 / 重做的快照栈：`PortholeEditSnapshot(records, editingId)`、容量 50、`nextId` 不回卷；`onChanged` 驱动平板按钮可用性 |
| `session/StackPlacement.kt` | 叠加落点：`STACKED_SHAPE_STEP_M`（0.18 m）、`STACKED_SHAPE_WALL_MARGIN_M`（5 cm）、`stackedShapeCenterM`（夹到整块图元在墙内；没位置返回 `null`） |

对应单测 `app/src/test/.../window/` 共 **131 个用例**：

- `PolygonUnionTest`（10）：相交/包含/共边/部分共边/分离、U 形封口产生孔洞、两圆并集与解析值 1.3471 m² 对齐；
- `Shape2DTest`（13）：正 n 边形面积与朝向、椭圆采样面积、焦点夹取、凸包剔除、重心、边界判定；
- `FrameBandTest`（8）：边框带面积 `P·w + πw²`、外扩恰好一个宽度、缩放不改宽度、L 形与并集轮廓三角化面积守恒；
- `PortholeSolidTest`（12）：实体窗框体积 = 带面积 × 厚度、`z` 覆盖 `[0, depth]`、玻璃内凹与夹取、逐面法线朝向、无零面积三角形、并集轮廓无 NaN、**凸轮廓网格严格闭合 / 并集轮廓无缺口**、平面环面全部逆时针；
- `MergePlannerTest`（11）：只能吸附时融合、整组被吃、样式取真实窗、**重心出墙拒绝且不产出悬空窗**、跨墙不融合、编辑中的窗不被误吃；
- `PortholeEditHistoryTest`（9）：快照栈入栈 / 清重做 / 容量裁剪、20 次连续**平移**逐步撤销与重做（重心逐位回读；图元数有上限，不能再用叠加刷步数）、融合撤销后原班窗回来、空操作不占一步、`nextId` 不复用；
- `PortholeEditSessionTest`（20）：两级保存、不连通拒绝确定、取消确定/取消保存、融合后只剩一扇真实窗、复制（凸包无损 / 非凸被简化）、**图元数到上限被拒不占撤销步**、**玩家尺寸被夹进 0.10–0.60 m**；
- `PolygonUnionRobustnessTest`（2）：控制点连续拖动穿过近相切构型时并集不得为空、外轮廓不得凭空分裂；
- `PolygonUnionTangencyTest`（3）：圆心距 0.18→0.50 m 全程扫描无空轮廓、曾经的必现点 0.196 m 必须连通、完全分离时必须两条外轮廓；
- `PortholeRenderGeometryTest`（7）：渲染层"画什么"的契约 —— 虚拟窗取并集轮廓（逆时针、面积介于最大图元与两者之和）、真实窗轮廓原样使用且保留凹角、空白窗返回空轮廓、三类图元各自的控制点数量与位置；
- `PortholeEditorStateTest`（25）：平板动作 → 会话 → 注册表（新建/叠加错开/圆与多边形/图形确定后不能再叠/另建一扇不删上一扇/取消保存）+ 反馈文案（`describeConfirm` 四种结果、`describeMergeFailure` 缺什么就说什么）+ **撤销 / 重做可用性联动与融合越界提示** + **叠到上限 / 窄墙夹取 / 放不下三种回执**；
- `PortholeShapeLimitsTest`（6）：外接半径（多边形 / 圆 / 凸包）、超大缩放并保留边数与旋转、过小放大、凸包不夹；
- `StackPlacementTest`（5）：首块用基础落点、按 0.18 m 步进、窄墙夹到整块在图内、没位置返回 `null`、悬浮窗不夹。

运行：`gradlew testDebugUnitTest --tests "com.spacetraveler.window.*"`
