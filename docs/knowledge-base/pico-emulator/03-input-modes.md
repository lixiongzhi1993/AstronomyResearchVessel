# 输入模式、键位映射与注入输入

- 核实时间：2026-10-31
- 结论档位：以下凡标 `模拟器已验证` 的，都有日志或像素证据（见 [05](05-observed-limits.md)）
- 相关：[01-capability.md](01-capability.md) §3、[06-api-surface.md](06-api-surface.md)

---

## 1. 两种输入模式

模拟器左侧栏只有两种模式，**互斥**，切换会重建输入链路：

| 模式 | 瞄准靠什么 | 选择/点击靠什么 | 能拿到手柄位姿吗 |
| --- | --- | --- | --- |
| **眼手（Eye-hand）** | 鼠标移动 = 视线/手部光标 | 鼠标左键 = 捏合点击 | — |
| **手柄（Controller）** | 鼠标移动 = 头部朝向 | 键盘映射出的手柄按键 | ❌ 恒为 null |

官方文档对「眼手」的描述：用 PC 摄像头识别手部动作映射进虚拟空间，可模拟眼手操控、
注视点控制、点击、拖拽与手部骨骼数据。

### 1.1 眼手模式的三个实测限制

| 限制 | 说明 | 影响 |
| --- | --- | --- |
| **手部模型不能沿 Z 轴前后移动** | 只有相机（视点）能前后移动 | 「伸手去够」「推远物体」这类深度交互验不了 |
| **手部追踪默认关闭** | 实验室设置里 `[HandTracking] guestEnabled=false`，需手动开启 | 不开启时只有光标，没有手骨骼数据 |
| **只在眼手模式下生效** | 切到手柄模式会关闭手部数据 | 同一时刻只能验一种 |

手部追踪开启后返回 26 个关节 + 深度，官方标注近场为「初步支持」。
**真实手感不可信**（无深度相机，距离靠单目估计），不能作验收依据。

---

## 2. 手柄模式：键盘 → 虚拟手柄按键

模拟器把**宿主键盘按键**映射成虚拟手柄按键，映射表存在 AVD 目录：

```
E:\AndroidDev\avd\Pico.avd\controller_settings.ini
```

### 2.1 本机默认映射（完整，读自 ini）

**左控制器**

| 项 | 键 | 键码 |
| --- | --- | --- |
| `LC_Grip`（握持） | `E` | 69 |
| `LC_Trigger`（扳机） | `Q` | 81 |
| `LC_X` / `LC_Y` | `X` / `Z` | 88 / 90 |
| `LC_Menu` | `M` | 77 |
| `LC_Joystick`（按下） | `R` | 82 |
| `LC_Up` / `Down` / `Left` / `Right` | `W` / `S` / `A` / `D` | 87 / 83 / 65 / 68 |

**右控制器**

| 项 | 键 | 键码 |
| --- | --- | --- |
| `RC_Grip`（握持） | `O` | 79 |
| `RC_Trigger`（扳机） | `U` | 85 |
| `RC_A` / `RC_B` | `空格` / 特殊键 | 32 / 16777223 |
| `RC_Camera` | `C` | 67 |
| `RC_Joystick`（按下） | `Y` | 89 |
| `RC_Up` / `Down` / `Left` / `Right` | `I` / `K` / `J` / `L` | 73 / 75 / 74 / 76 |

`RC_B = 16777223`（十六进制 `0x01000007`）不是 ASCII，是 Qt 的扩展键码，
说明这套映射最终由**宿主窗口**消费，而不是 Android guest 的输入栈（这也是 §3 里
`adb input keyevent` 无效的原因）。

**改法**：直接改 ini 里的键码，**重启模拟器**生效。
左侧栏 `controller_button` 打开的面板能看到当前映射，改完在那里面验证一次。

### 2.2 手柄模式拿到的东西（实测）

对 `ControllerTrackingProvider` 做过完整探针（`supportState` / `latestData` / `dataFlow` / action listener）：

| 项 | 结果 | 档位 |
| --- | --- | --- |
| `supportState` | 进 Full Space 后短暂 `SUPPORTED`，随后回落 `DEVICE_NOT_SUPPORTED` / `PENDING` | 模拟器已验证 |
| `latestData().left` | **始终 `null`** | 模拟器已验证 |
| `latestData().right` | **始终 `null`** | 模拟器已验证 |
| 按键动作（A/B/X/Y/扳机/握持/摇杆） | 能收到，但**只在 `left`/`right` 非空时才有意义**，实测拿不到有效载荷 | 模拟器已验证 |

**结论**：模拟器**不给 6DoF 手柄位姿**。任何「用手柄射线指到某处再抓」的功能，
在模拟器里无法完成端到端验证——这是能力缺失，不是代码 bug。

### 2.3 为什么 `detectSpatialDragGesture` 永远不触发

拖拽手势依赖 `SpatialDragValue.targetEntity`，而 `targetEntity` 需要平台先完成一次
**带 3D 命中的**射线/捏合命中。模拟器给不了手柄位姿 → 没有射线 → 没有命中 →
`targetEntity` 永远是 `null` → 手势回调不触发。

鼠标点击也不行：它只产生 2D 触摸，`getPosition3D` 与 `targetEntity` 都是 `null`。

---

## 3. 往设备里注入输入（三条路都试过）

| 方式 | 命令 / 做法 | 结果 | 能用吗 |
| --- | --- | --- | --- |
| guest 内 keyevent | `adb shell input keyevent <code>` | 只进 Android 输入栈，不产生 `SpatialPointerInfo` | ❌ |
| guest 内 2D 触摸 | `adb shell input tap x y` | 有触摸事件，但 `position3D = null`、`targetEntity = null` | ⚠️ 只能测纯 2D UI |
| 宿主 `SendKeys` 到窗口 | PowerShell `[System.Windows.Forms.SendKeys]` | 不可靠（焦点/窗口不接收），且同样不产生空间事件 | ❌ |
| 宿主 `wscript.shell` `AppActivate` + `SendKeys('u')` | 2026-11-13 实测，目标是 `RC_Trigger`（`U`） | **无效**：对照组（HUD 处于 `抓球=抓住`）按 `u` 后没有 `HUD 松手（扣扳机）` 日志，握持键 `O` 同样无反应 | ❌ |
| Computer Use `computer_key('u')`（真实硬件级注入，先点窗口标题栏聚焦） | 2026-11-13 实测，同上对照组 | **无效**：同一次会话里 `抓球=抓住` 全程没变 | ❌ |
| **语义节点点击**（`pico-cli interact`） | `npx pico-cli interact query --package com.spacetraveler` 列出控件 → `interact act --text "进入宇宙场景" --action click` | **有效**（2026-11-30 实测）：冷启停在 2D 首页时点中「进入宇宙场景」，Stage 正常打开，随后调试通道 `status` 立刻可用；走的是无障碍 `ACTION_CLICK`（`actionId=16`），不碰 3D 射线 | ⚠️ **仅默认窗口已验证**；Stage 打开后的面板按钮未验（那类按钮挂在 3D 实体上，见 §3.1） |

**唯一可靠的路**：在模拟器窗口里**真实移动宿主鼠标并点击**（人工操作，或用
Computer Use / UIA 驱动宿主鼠标）。

> 这条对自动化很重要：想无人值守地跑「点这里、抓那个」的验证，**不要指望 adb 注入**。

> **2026-11-30 补**：**默认窗口里的 Compose 按钮**可以用 `pico-cli interact` 的语义节点点击
> 无人值守地按下去（`interact query` 拿到 `name` 后 `interact act --text … --action click`），
> 实测点「进入宇宙场景」能开 Stage。但它仍是无障碍动作，**不产生 `SpatialPointerInfo`** ——
> Stage 内挂在 3D 实体上的面板（§3.1）不能靠它，两者别混。档位：`模拟器已验证`（默认窗口）。

### 3.0 手柄按键（扳机 / 握持）在本机模拟器上无法自动化注入（2026-11-13 实测）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `wscript.shell` 的 `AppActivate('PICO Emulator')` + `SendKeys('u')`（`RC_Trigger`）/ `SendKeys('o')`（`RC_Grip`）**不产生任何手柄动作** | 对照组：HUD 处于 `抓球=抓住`，按 `u` 前后 `hud status` 都是 `抓球=抓住`，logcat 里没有 `HUD 松手（扣扳机）` | `模拟器已验证`（无效） |
| Computer Use 的 `computer_key('u')`（先点窗口标题栏聚焦，硬件级注入）同样无效 | 同一对照组，`抓球=抓住` 不变，无 `HUD 松手` 日志 | `模拟器已验证`（无效） |
| `controller_settings.ini` 里的键映射由**宿主窗口**消费（`RC_B = 16777223` 是 Qt 扩展键码），不进 Android guest | KB 03 §2.1 原文 | 推断（未单独复核） |

**影响**：凡是"按扳机 / 按握持"才能触发的行为，模拟器上一律**无法端到端验证**，
只能靠纯函数锁 + 代码判据。要验这类行为：①真机；②或给业务加一条不依赖手势的调试注入出口
（本项目 HUD 的做法就是 `hud release`；缺点是该出口只覆盖"松手"一种语义）。

**不要做**：拿"按了键、状态没变"当成"行为正确"的证据 —— 必须先用一个**已知会响**的动作
做对照组（例如抓着球按扳机应立即松手），确认按键真的到达应用。

### 3.1 `adb shell input swipe` 打不到 Compose 面板（2026-11-01 实测）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `adb shell input swipe` **无法驱动 `AttachmentPanel` 里的 Compose 拖拽** | 驾驶台两个轮盘 + 两根滑块的 `FLIGHT-INPUT` 日志在注入 3 次 swipe（纵向、横向、600 ms）后**一直停在零值**，`杆位=0.120 偏航=0.000 …`，与注入前完全一致 | `模拟器已验证` |
| **宿主鼠标按住并拖拽**可以驱动同一面板 | 同一面板的 `verticalScroll` 上滑/下滑由宿主鼠标拖拽实现（负责人实测）；项目此前所有面板交互验证也是这么做的 | `模拟器已验证`（人工操作） |

**为什么**：注入的触摸是 guest 的 2D 事件，`position3D` / `targetEntity` 都是 `null`（见 §3 第 2 行），
而 `AttachmentPanel` 的内容挂在 **3D 场景实体**上，平台需要一次带 3D 命中的选择才能把事件
映射到面板纹理坐标。缺少命中信息 → 事件到不了 Compose 树。

**影响**：所有面板控件（轮盘、滑块、按钮）的**手势链路**在模拟器里只能人工验；
能自动验的是**像素 → 轴值**这段数学（把它抽成纯函数放进 JVM 单测，见
`SpaceTraveler` 的 `tablet/flight/ControlGeometry.kt` 与 `ControlGeometryTest`）。
**不要**把"单测通过 + 面板画出来了"写成"拖拽已验证"。

### 3.2 Stage 打开后，`adb input tap` 打不到默认窗口（2026-11-01 实测）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| 只有默认窗口时，`adb shell input tap` 点窗口里的按钮**有效** | 点「进入宇宙场景」后平台日志 `SpatialPack_SpatialContainer: opening stage UniverseStage with [style:MIXED...]`，容器 `WINDOW_CREATED` | `模拟器已验证` |
| Stage 打开之后，**同一坐标**再点，默认窗口**收不到任何事件** | 点调试滑块（`DebugSwitches.skyDomeOpacity`）无任何 `sky dome` 日志；点按钮也无 `STAGE-OPEN` 日志 | `模拟器已验证` |
| 原因：Stage 打开后 `display 0` 的顶层是 `SpatialStubActivity`（Stage），`input tap` 打的是它 | `dumpsys activity activities` 里 `topResumedActivity=com.pico.spatial.ui.platform.stub.SpatialStubActivity` | `模拟器已验证` |

**用法推论**：想用 adb 验证「默认窗口的按钮」只能**在 Stage 未打开时**做；
Stage 已打开时的窗口点击只能人工用宿主鼠标。
另：`SpatialNavigator.openStage` 对**已经存在**的 Stage 返回 `Allowed`（不是 `NotAllowed`），
效果是把那个 Stage 重新聚焦（实测容器 id 不变，只有 `UNFOCUSE → FOCUSE`），不会新建第二个容器。

---

## 4. 外接手柄（Xbox 等）怎么用

**可以**，但必须当成**开发期测试用具**，不是产品功能：

| 原则 | 说明 |
| --- | --- |
| 完全解耦 | 只在本地把「手柄按键 → 宿主键盘事件」映射一遍，产品代码里不出现任何手柄相关逻辑 |
| 不做进仓库 | 映射脚本/工具单独放，不提交到应用模块 |
| 不改 SD K 侧 | 不接 Android 的 `InputDevice`，不走 `MotionEvent`，避免影响真实输入链路 |

实现思路（三种，按侵入性从低到高）：

1. **映射到宿主键盘**：用 AutoHotkey / `ViGEm` / `xinput` 轮询，按下 LB 就向模拟器窗口发 `E`。
   最简单，但依赖窗口焦点。
2. **映射到鼠标**：左摇杆 → 鼠标相对移动（= 视线），RT → 左键点击。可替代鼠标操作。
3. **直接改 `controller_settings.ini`**：把 `LC_Grip` 等改成手柄能触发的键，**但宿主键盘
   事件与游戏手柄事件是两套东西**，ini 只认键盘，所以仍需第 1 步。

**限制**：即使按键全部到位，**位姿仍然是 null**，抓取链路依然不通。
所以外接手柄的价值是「少动鼠标」，不是「让模拟器支持抓取」。

---

## 5. 输入能力的正确使用姿势

| 想验的东西 | 在模拟器怎么验 | 可靠性 |
| --- | --- | --- |
| 2D UI 点击、页面跳转 | 鼠标点击 / 眼手模式 | ✅ 可靠 |
| 按钮状态机、事件分发逻辑 | 单元测试 + 直接构造事件 | ✅ 可靠 |
| 3D 射线命中某个实体 | 代码里手动调 `Scene.rayCast` 断言 | ✅ 可靠（绕过输入） |
| 抓取 / 拖拽手势 | ❌ 只能等真机 | — |
| 手柄按键映射到功能 | 部分可验（按键到达） | ⚠️ 半可靠 |
| 手势追踪手感 | ❌ | — |

**推荐做法**：把「命中判定」与「输入来源」拆开——输入层只负责产出 `origin + direction`，
命中与拖拽逻辑接受任意 `origin/direction`。这样模拟器里可以用测试代码注入射线，
真机上换成手柄射线，两边跑同一套命中逻辑。**这也是解耦规则在输入链路上的具体应用。**
