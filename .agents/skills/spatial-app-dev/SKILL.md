---
name: spatial-app-dev
description: >-
  PICO Spatial SDK（Kotlin / Compose）的开发与验证流程：模板工程、空间容器与空间状态、
  Stage 沉浸度、sense 空间感知、3D 资源管线、模拟器与真机验证。
  在新增空间能力、改承载模型、或排查「模拟器能跑真机不能跑」时使用。
---

# PICO Spatial 应用开发

适用：任何 `com.pico.spatial.*` 相关开发。**先读官方文档对应页面，再动代码**——
Spatial SDK 迭代快，本文件只记结论与坑，不替代原文。

## 一、工程从模板来，不要手写

1. 装 **Android Studio** + **PICO Spatial Plugin**（当前机器都没装，见 `README.md` 第 6 节）。
2. 用 **Spatial WindowContainer 模板**创建工程。模板会生成：
   - `AndroidApplication`（`onCreate` 里调 `launch(SpatialAppScope::mainApp)`）
   - `LaunchActivity`（继承 `SpatialLaunchActivity`）
   - `mainApp`（**所有空间容器必须在这里声明**）
   - `:app` + `:editor-asset` 两个 module、Version Catalog、`spatial {}` 配置
3. **SDK 版本只写在 `libs.versions.toml`**。模板里是 `sdk_version` 占位符，必须查当前版本后填，
   不能猜、不能在 `build.gradle.kts` 里再写一遍。

## 二、先定承载模型

| 需要什么 | 用哪个 | 代价 |
| --- | --- | --- |
| 2D 界面为主（Compose 范式） | `WindowContainer(Planar)` | 3D 只放小物件；超出边界会被裁切 |
| 2D + 3D 混合，中等体积 | `WindowContainer(Volumetric)` | 3D 超出边界同样被裁切 |
| 大范围 3D、需要空间锚点 / 平面检测 / 手势 | **`Stage`** | 打开时切到 **Full Space**，别的应用被隐藏 |

- `Stage` 每次打开都以**用户当下位置与朝向**做空间对齐：中心点在脚下，Y 向上，Z 指向用户身后。
  所以**不要假设跨会话的坐标不变**——要持久就把物体挂到空间锚点上。
- `Stage(style = Progressive)` 的 `immersion` 0–100 是本项目的核心机制：
  0 ≈ Mixed（看得见真实环境），100 = Full（真实环境完全屏蔽）。
  **它只影响真实环境的可见度与 IBL，不改变坐标系**。
- `Shared Space` 只支持 `Planar` / `Volumetric`；打开 `Stage` 自动进 `Full Space`，
  关闭后自动退回。见官方《了解空间容器 & 空间状态》。

## 三、空间感知走 `sense` 模块

| 能力 | 用途 | 注意 |
| --- | --- | --- |
| 空间锚点 | 记住「装饰摆在哪」 | 持久化；跨会话恢复要靠它，不是靠坐标 |
| 空间网格 | 拿到房间形状，生成贴合舱壁 | 实时生成，扫不到的地方就是没有；需要引导用户看一圈 |
| 平面检测 | 找桌面 / 墙面 | 与场景标定不同，它不持久 |

## 四、3D 资源管线

- 模型 / 场景放进 **Spatial Editor 工程**（`editor-asset/src/main/res3d/...`），
  构建期由 `Spatial Tools` 编成 `.bundle` 打进 APK 的 `/assets`。
- 运行时用 `asset://YourBundleName.bundle` 这类路径加载。
- `.bundle` 在本地 `assets/` 目录里**看不到**，是构建期生成的——找不到文件不是漏配。
- 建议在 `android {}` 里给 `.bundle` / `.glb` / `.ktx` / `.usdz` 加 `noCompress`（用 mmap 加载）。

## 五、发光面片必须正对摄像机（2026-11-02 定为通用经验）

**规则**：任何**发光面片**（日冕、日珥、halo、光晕、告示牌式粒子）的光晕平面，
其中心与摄像机两点连线必须始终与该平面**垂直**——
即 `normal = normalize(eye − center)`，每帧重算。

为什么：面片是二维的，只有正对视线时才画出完整圆形。法线相对**天体**固定时，
玩家绕着看、或天体滑到舷窗边缘，光晕就被压成一条线（现场截图里就是这种穿帮）。

| 项 | 做法 |
| --- | --- |
| 朝向 | `quatFromTo(Vector3(0,0,1), normalize(eye − center))` |
| 面内自转 | `billboardRotation × spinZ(角)` —— **绕法线**转，不改变法线 |
| 位置 | 仍按物理位置（天球方向 × 距离）算，**不要**改成挂在摄像机前面 |
| 适用 | 所有发光面片；真球（光球几何体）不适用，侧看自然收窄是对的 |

坑：

- 平台面片**没有** `Billboard` 组件，只能每帧写旋转；不要指望"标记一下就好"。
- 不要用 `lookAt(eye)`：上方向在极点退化，会让光晕在某个仰角突然翻转。
  显式算 `eye − center` 没有这个退化点。
- 每帧构造四元数要避免分配（用 memo 化的解，见 `platform/QuatMath.kt`）。
- **位置与朝向必须分开算**：位置由天球方向决定（不随船动），朝向只由摄像机决定。
  把两者混在一起，就会退化成"贴纸挂在鼻子前面"（见 `docs/design/universe-visuals.md` §6.11 / §6.12）。

## 六、验证顺序

1. **模拟器**（PICO Emulator）跑通流程与交互。
2. 官方《了解 PICO Emulator 与真机的差异》列出模拟器不支持的特性——**先读它再排期**。
   摘要见 [`docs/architecture/PICO-emulator-capability.md`](../../../docs/architecture/PICO-emulator-capability.md)。
   **要点**：空间网格**模拟**与视频透视**模拟**都支持，所以「舱壁贴合」与「immersion 过渡」
   的流程能在模拟器先跑；但网格是模拟的、透视是模拟的，**精度与观感必须真机**。
3. **真机**（Space Pro，初选后借用）验：帧率、发热、空间感知精度、透视贴合。
4. 结论分类记录：`模拟器已验证` / `真机已验证` / `未验证`。**不要把前者写成后者。**

### 装模拟器时的硬版本

- Android Studio 只能是 **2025.1.1 / .2 / .3 / .4** 四版之一，新版装不上 PICO Emulator
- 需要 **Sources for Android 35**（Platform 35 本机已有）
- 模拟器从 **Android Studio 的 Device Manager** 启动，**不是独立程序**
- 内存要求 ≥ 16 GB，本机踩线，跑之前先关掉别的吃内存程序

## 七、不要做

- ❌ 手写 Gradle 骨架、猜 SDK 版本号
- ❌ 在 `WindowContainer` 里放大模型（会被裁切，应该用 `Stage`）
- ❌ 假设 `Stage` 的坐标跨会话稳定（用空间锚点）
- ❌ 用模拟器的帧率 / 发热数据当参赛材料
- ❌ 用 PICO 4 Ultra 验证 Spatial 应用（它是 OS 5，跑不了 OS 6 的 Spatial SDK）
- ❌ 引用能力不带 SDK 版本（Spatial SDK 与 Unity SDK 是两套东西，版本号也不同）
- ❌ 把天体 / 远景物体放在"摄像机正前方"的固定偏移上（位置只由天球方向 + 船姿态决定）
