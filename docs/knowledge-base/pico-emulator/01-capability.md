# 模拟器能力边界

- 核实时间：2026-10-30 ~ 2026-10-31（本机实测 + 官方文档）
- 适用版本：PICO Emulator **6.1.0 (build 2609020103)**，模拟 **PICO OS 6**
- 相关：[02-environment.md](02-environment.md)（怎么装、怎么起）、[05-observed-limits.md](05-observed-limits.md)（逐条实测证据）
- 官方设计侧（**非实测**）：[`../pico-spatial-runtime/02-emulator.md`](../pico-spatial-runtime/02-emulator.md)（与真机差异全表、UI 调试 9 种模式、手部追踪、低帧率省电模式）

---

## 0. 一句话结论

**模拟器能验「逻辑、形态、交互链路」，不能验「性能、观感、真实空间精度」。**

官方在《环境要求》里直接写明可以用 PICO Emulator 运行场景——它不是备选方案，是当前指定的运行环境。
但它是**跑在 PC 上的 OS 6 镜像**，与 XR2 芯片、iTOF 传感器、真实透视无关。

---

## 1. 官方声明支持 / 不支持

来源：《什么是 PICO Emulator》《了解 PICO Emulator 与真机的差异》（Spatial 文档族）。

### 1.1 支持

| 能力 | 说明 | 本项目实测 |
| --- | --- | --- |
| 安装 APK | `adb install` / Android Studio Run | ✅ |
| 推 `.obb` / `.bundle` | 资源旁路 | 未用到 |
| 模拟「眼手」或「手柄」交互 | 左侧栏切换两种输入模式 | ✅ 两种都在 |
| 键盘 → 手柄按键映射 | `controller_settings.ini`，可用左侧栏 `controller_button` 查看 | ✅ 可改 |
| UI 调试模式 | 性能数据 / 包围盒 / 碰撞体 / 坐标轴 | ✅ |
| MR 模拟：视频透视 | 假透视画面 | ✅ |
| MR 模拟：空间网格 | 假房间导出的 mesh + 平面 | ✅ 实测可用（见 04） |
| 截图 | `adb shell screencap -p` / `adb emu screenrecord screenshot`，2064×2208；**宿主抓窗口会白屏** | ✅ 见 C11 / C12 / C38–C40 |
| 视角 / 相机 | **没有可用 API**：工具栏有相机按钮但实测无效，控制台无 XR 命令 | ❌ 见 C41，只能靠「假想眼位 / 移动内容」代替 |

### 1.2 明确不支持

| 不支持项 | 后果 |
| --- | --- |
| **全身动捕** | 不做化身，无影响 |
| **独立追踪**（standalone tracking） | — |
| **SpatialML** | 端侧 AI 推理无法在模拟器验 |
| **8K / HEVC 视频** | 高码率视频内容要真机 |
| **高清 UI 渲染** | UI 清晰度不能作验收依据 |
| **固定注视点渲染（FFR）** | 性能优化效果与真机不同，帧率不可比 |
| **触觉反馈** | 模拟器没有手柄硬件，振动无法验 |

> **Unity 侧还有一张按模式的支持表**，与 Spatial 侧不同。Unity 项目要额外核对
> 「PICO Spatial 模式在 Unity 下渲染/交互/混合现实列全部为空」这件事。

---

## 2. 不能替代真机的清单（必须单列）

| 项 | 为什么不能 | 什么时候能验 |
| --- | --- | --- |
| **帧率 / 卡顿** | 跑在 PC GPU 上，与设备芯片无关 | 拿到 Space Pro 后 |
| **发热 / 功耗 / 降频** | 同上 | 同上 |
| **真实透视的几何校正** | 模拟器用假透视画面 | 同上 |
| **空间网格的真实精度与覆盖** | 模拟器是「空间网格模拟」，不是 iTOF 实测 | 同上 |
| **空间标定的召回率** | 模拟器用写死的假房间 | 同上 |
| **手柄 6DoF 位姿** | 见 §3，模拟器**从不输出**手柄位姿 | 真机 |
| **手势追踪的真实手感** | 靠 PC RGB 摄像头，无深度、距离失真 | 同上 |

**记录纪律**：任何结论必须标 `模拟器已验证` / `真机已验证` / `未验证`。
不允许把前者写成后者，也不允许用模拟器数字填性能预算。

---

## 3. 最容易踩的三个边界

### 3.1 手柄只有「按键」，没有「位姿」

`ControllerTrackingProvider` 在 Full Space 下 `supportState` 会短暂返回 `SUPPORTED`，
但 `latestData()` / `dataFlow` 的 `left`、`right` **恒为 `null`**。

**后果**：任何依赖手柄位姿的功能——手柄射线、`RayBasedPinch`、按位置抓取——
在模拟器里**永远拿不到 3D 命中点**。这是模拟器能力缺失，不是代码 bug。

**替代**：用「眼手」模式的鼠标点击 + 自己在屏幕坐标上做逻辑；或者干脆把这条留到真机验。

### 3.2 往设备里「注入按键」不会产生空间交互事件

三条路都试过，都不产生 `SpatialPointerInfo`：

| 方式 | 结果 |
| --- | --- |
| `adb shell input keyevent`（guest 内） | ❌ 只进 Android 输入栈，不进空间交互管线 |
| 宿主 `SendKeys` 到模拟器窗口 | ❌ 见过「焦点/窗口不接收」的情况，不可靠 |
| `adb shell input tap/swipe` | ⚠️ 只能给 2D 触摸，`getPosition3D` 与 `targetEntity` 都是 null |

**唯一可靠的路**是在模拟器窗口里**真实移动鼠标并点击**（人工或用 UI 自动化驱动宿主鼠标）。

### 3.3 内存比真机紧得多

- 模拟器给 App 的堆上限约 **4 GB**，但整机可用内存（含 swap）一旦掉到阈值以下，
  会触发 `Kill self because of LowMemory.` 直接杀进程。
- 实测 4096×2048 级别贴图会 OOM（见 `05-observed-limits.md` C13/C14）。
- **快照损坏会连锁**：快照写入时卡死 → 下次启动恢复异常 → 反复 OOM。
  处理办法是冷启动 `-no-snapshot-load`（见 `02-environment.md` §4）。

---

## 4. 未核实

| # | 项 | 影响 |
| --- | --- | --- |
| 1 | 模拟器「场景标定」用的是不是固定假房间 | 若固定，摆放逻辑只能验流程，验不了真房间识别 |
| 2 | 模拟器内存占用实测曲线（长时间运行） | 决定本机 16 GB 能不能撑双工程同时开 |
| 3 | 模拟器与 Android Studio 版本的绑定是否严格（官方只列 2025.1.1–2025.1.4） | 升级 IDE 前要确认 |

---

## 5. 来源

- 《什么是 PICO Emulator》 <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-emulator_什么是-pico-emulator.md>
- 《了解 PICO Emulator 与真机的差异》 <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-emulator_了解-pico-emulator-与真机的差异.md>
- 《UI 调试》 <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-emulator_ui-调试.md>
- 《手部追踪》 <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-emulator_手部追踪.md>
- 本机实测：见 [05-observed-limits.md](05-observed-limits.md)
