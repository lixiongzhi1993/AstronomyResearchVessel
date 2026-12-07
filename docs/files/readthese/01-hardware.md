# PICO Space Pro 硬件规格与实测读数

- 建立时间：**2026-12-06**
- 设备：**PICO Space Pro**，本机这一台的序列号 `PB3110MGLB140225B`
- 采集方式：`adb -s <serial> shell ...` / `dumpsys` 读设备自身属性，**不是查网页**
- 档位约定：**实测** = 本机这台设备上读出来的；**官方** = 厂商规格页；
  **未验证** = 只有官方说法、本机没量过

> 为什么要这份文件：性能预算、纹理上限、帧率目标都只能用真机数字，
> 模拟器数字不能外推（见 [`../pico-emulator/05-observed-limits.md`](../pico-emulator/05-observed-limits.md)）。
> 本文件只写"这台设备是什么"，不写"应用该跑多快"——后者属于验收记录。

---

## 1. 一句话结论

**这是一台 3 nm 骁龙旗舰 + 双 Micro-OLED 的旗舰 MR 一体机，计算与电池在独立的计算盒里，
头显只有 264 g。** 对本项目最关键的三条：

1. **GPU 是 Adreno 840**，GLES 3.2 / Vulkan 1.4 完整可用，`asset bundle` 之外的自定义着色器路径
   在真机上有意义（模拟器只能跑已打进 bundle 的着色器图）。
2. **16 GB 统一内存**，比模拟器宽裕得多，8K 星空贴图（约 134 MB）这类预算在真机上不是问题。
3. **双目总像素 8320 × 2176 @ 90 Hz**（Android 显示栈口径），
   比模拟器的帧预算高一个档；但**发热与降频未知**，负载数据尚未采集。

---

## 2. 计算平台

| 项 | 值 | 来源 | 档位 |
| --- | --- | --- | --- |
| 产品型号 | `B3110`（代号 `swan`） | `ro.product.model` / `ro.product.device` | 实测 |
| 平台代号 | `canoe` | `ro.board.platform` | 实测 |
| SoC | **SM8850P**（骁龙® 至尊空间计算处理器） | `ro.soc.model` / 官方 | 实测 + 官方 |
| SoC 厂商 | QTI（Qualcomm） | `ro.soc.manufacturer` | 实测 |
| 制程 | 3 nm | 官方 | 官方 |
| CPU 核数 | **8** | `/proc/cpuinfo` | 实测 |
| CPU 频率 | 2 × **4.608 GHz**（超大核）+ 6 × **3.6288 GHz** | `cpuinfo_max_freq` | 实测 |
| 内存 | **16 GB LPDDR5X**（`MemTotal` = 15 770 192 kB ≈ 15.04 GiB，差额是内核/保留区） | `/proc/meminfo` / 官方 | 实测 + 官方 |
| 存储 | **256 GB UFS 3.1**；`/data` 可用 209 GB（出厂约 16 GB 已占用） | `df -h` / 官方 | 实测 + 官方 |
| 感知协处理器 | **PICO Luna**（13 路传感器接入、VST 端到端 < 10 ms） | 官方 | 官方 |
| 头显 ↔ 计算盒 | 定制聚合光纤，100 Gbps（10 × 10 Gbps），链路时延 < 10 µs | 官方 | 官方 |

**推论（对本项目直接有用）**：

- 8 核但**没有小核**（2 超大 + 6 性能）。后台线程抢核时更容易与渲染线程争 CPU，
  所以"主线程不阻塞"这条在真机上比在模拟器上更关键。
- 16 GB 是**统一内存**，CPU 与 GPU 共享。8K 贴图的 134 MB 不会把预算打爆，
  但"同时开 N 扇窗 + 8K 星空"仍要看实际峰值，不能拿线性外推当结论。

---

## 3. 图形

| 项 | 值 | 来源 | 档位 |
| --- | --- | --- | --- |
| GPU | **Adreno 840** | `dumpsys SurfaceFlinger` / `vkjson` | 实测 |
| OpenGL ES | **3.2**（`ro.opengles.version` = 196610） | `getprop` | 实测 |
| GLES 驱动串 | `Adreno (TM) 840, OpenGL ES 3.2 V@0855.0.13`，构建于 2026-10-19 | `dumpsys SurfaceFlinger` | 实测 |
| Vulkan API 版本 | **1.4**（`apiVersion` = 4210688） | `cmd gpu vkjson` | 实测 |
| Vulkan 驱动 | `Qualcomm Technologies Inc. Adreno Vulkan Driver`，构建 2026-10-19，编译器 `E031.50.31.01` | `cmd gpu vkjson` | 实测 |
| 光栅/着色相关扩展 | 含 `GL_EXT_shader_framebuffer_fetch`、`GL_QCOM_texture_foveated`、`GL_EXT_fragment_shading_rate`、`GL_QCOM_frame_extrapolation`、`GL_OVR_multiview2` | `dumpsys SurfaceFlinger` | 实测 |

**这对本项目的意义**：

- `multiview` / `texture_foveated` 原生可用 —— 注视点渲染不必靠"左右眼各画一遍"的笨办法。
- `frame_extrapolation`（帧外推）存在，但**不要用它伪造流畅度**：那是用旧帧插值，
  与本项目"画面必须逐帧成立"的原则冲突（见 `first-principles.mdc` §三）。
- 真机可以跑完整的自定义着色器（体积步进、自定义后处理），
  模拟器只能跑"已打进 asset bundle 且已验证形态"的着色器图（见 `gpu-dual-path.mdc`）。

---

## 4. 显示

### 4.1 官方面板参数

| 项 | 值 |
| --- | --- |
| 面板 | 2 × 1.35 英寸 Micro-OLED |
| 单眼分辨率 | **3840 × 3552**（3875 PPI） |
| 平均 PPD / 中心 PPD | 40 / **45** |
| 视场角 | 水平 **105°** × 垂直 **85°**（双眼合计） |
| 刷新率 | **90 Hz**（默认档） |
| 色域 / 色深 | > 95% DCI-P3 / 10-bit |
| 面板亮度 | 峰值 9000 nit（入眼亮度由光学与调光决定） |
| HDR | Dolby Vision、HDR10、IMAX Enhanced |
| 光学 | 两片式曲面贴合 Pancake |
| IPD | 58–72 mm，电动连续调节 |

来源：官方规格页 <https://www.picoxr.com/cn/products/pico-space-pro/specs>。
档位：**官方**（本机没有量面板物理分辨率与亮度的手段）。

### 4.2 Android 显示栈读数（本机实测）

`dumpsys display` 报的是**系统合成层**的模式表，不等于面板物理分辨率，两者不能混用：

| 读数 | 值 | 说明 |
| --- | --- | --- |
| `wm size` | **4160 × 2176** | 当前 Android 层逻辑尺寸（mode 21） |
| `wm density` | **320** | — |
| 当前模式刷新率 | **90 Hz** | `renderFrameRate 90.0` |
| 支持刷新率 | 72 / 73…90 Hz（连续可变档） | 面板支持 72–90 Hz 动态 |
| 模式表里的"双眼宽" | **8320 × 2176**（= 2 × 4160） | 立体合成层：左右眼各 4160 × 2176 |
| 模式表里的高分辨率项 | 7104 × 3840 @ 72 Hz | 另一组显示模式 |
| HDR | 支持类型 1/2/3，`mMaxLuminance = 500`（HDR 层） | 不是面板峰值 9000 nit |
| 圆角 | 四角 R=20 px | 合成层圆角，不是光学边界 |

> **易错点**：把 `wm size` 的 4160 × 2176 当成"单眼分辨率"是错的（官方单眼是 3840 × 3552）；
> 把 8320 × 2176 当成"面板分辨率"也是错的（那是左右眼合成层的画布）。
> 要引用"应用实际能拿到多大的画布"，用 4160 × 2176 @ 90 Hz 这一行。

---

## 5. 电池、发热、重量

| 项 | 值 | 来源 | 档位 |
| --- | --- | --- | --- |
| 电池容量 | **7000 mAh / 54.32 Wh / 7.76 V** | 官方 | 官方 |
| 充电 | USB-C，最高 100 W（标配 65 W），约 2 h 充满 | 官方 | 官方 |
| 续航 | 2–2.5 h（高负载 1.5–2 h） | 官方 | 官方 |
| 本机电池读数 | 100%，`voltage = 8693` mV，`temperature = 340`（= 34.0 °C），status 5（满电） | `dumpsys battery` | 实测 |
| 头显重量 | **264 g**（不含线） | 官方 | 官方 |
| 计算盒重量 | **390 g** | 官方 | 官方 |

### 5.1 热区读数（**轻载**，不要当负载数据）

采集时刻：设备刚启动、未跑本项目，仅 adb 读数。`thermal_zone` 共 **192 个**，下面是代表性几项：

| 热区 | 读数 | 含义 |
| --- | --- | --- |
| `cpu-0-3-1` | 70.5 °C | CPU 集群最热点（轻载就已 70 °C） |
| `cpu-0-4-1` / `cpu-0-5-1` | 58.9 / 55.8 °C | 其他 CPU 簇 |
| `cpullc-0-0` | 53.2 °C | 低功耗簇 |
| `sys-therm-2` | 49.0 °C | 系统热敏 |
| `HMD_skin_total_max` | 43.8 °C | **头显外壳**温度（影响佩戴舒适度） |
| `box_skin_total_max` | 44.1 °C | **计算盒外壳**温度 |
| `pri-panel-temp` / `sec-panel-temp` | 44.3 / 45.8 °C | 两块面板温度 |
| `battery` | 35.0 °C | 电池 |

> **这三条必须一起说**，否则会被误读：
> 1. 这是**空载/刚启动**读数，不是跑本项目时的读数；
> 2. 头显外壳 44 °C 已经是"能明显感觉到温"的水平，高负载时会更高；
> 3. `sys-therm-6` 读到 `-40960`（无效值），说明**不是所有热区都可解释**，别对单个热区下结论。

**尚未采集（本轮没做）**：跑本项目 10 分钟后的持续频率、降频起始温度、计算盒 vs 头显的温升差。
这三项要用 `pico-cli perf live run` 配合长时间运行才能拿到，属于后续验收，不在本文件里猜。

---

## 6. 感知与交互硬件

| 项 | 值 | 来源 | 档位 |
| --- | --- | --- | --- |
| 摄像头总数 | **13 路**（4 DoF + 2 彩色透视 + 2 面部追踪 + 4 眼动 + 1 dToF） | 官方 | 官方 |
| 本机 h/w 传感器 | **7 个**（`dumpsys sensorservice`：`Total 7 h/w sensors`） | 实测 | 实测 |
| 摄像头朝向 | 后置 + 前置各有（`dumpsys media.camera` 读到 `Facing: Back` / `Facing: Front`） | 实测 | 实测 |
| 追踪 | 6DoF inside-out；眼动、手势、深度、空间建图由 Luna 处理 | 官方 | 官方 |
| 手柄 | 2 × 6DoF 运动手柄，宽频触觉反馈（选配） | 官方 | 官方 |
| 默认交互 | **眼手交互**（另有头手交互、Direct Touch） | 官方 | 官方 |
| 音频 | 立体声扬声器 + 4 麦克风（支持空间音频录制） | 官方 | 官方 |
| 无线 | Wi-Fi 6E / 7，2×2 MIMO，三频（2.4 / 5 / 6 GHz） | 官方 | 官方 |

> 7 个 h/w 传感器 ≠ 13 路摄像头：摄像头由 Luna 直接接入，不一定以 Android sensor 的身份出现。
> 别拿 `sensorservice` 的 7 当"少接了 6 个"。

---

## 7. 系统

| 项 | 值 | 来源 |
| --- | --- | --- |
| PICO OS | **6.3.0**（`ro.build.display.id`） | 实测 |
| Android | **16**（API **36**） | 实测 |
| 构建指纹 | `Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261128140327:user/release-keys` | 实测 |
| 构建时间 | 2026-11-28 14:03:27 | 实测 |
| ABI | `/proc/cpuinfo` 8 核；应用 ABI 见 `ro.product.cpu.abilist`（构建时确认） | 实测 |
| 设备定位 | `nosdcard`（无外部存储卡） | 实测 |

> OS 6 只跑在 Space Pro 与新版模拟器上；4 Ultra 停在 OS 5，不能用来验本项目（见
> `docs/knowledge-base/competition/` 与官方 FAQ）。这一台是 6.3.0，与项目声明的 OS 6 目标一致。

---

## 8. 与本项目直接相关的推论

| 结论 | 依据 | 影响 |
| --- | --- | --- |
| 8K 星空贴图在真机上可行 | 16 GB 统一内存；`preset_fine_detail_device` 已按"仅真机"设计 | 设置页的"仅真机"档在真机上才有意义 |
| 自定义着色器（体积云、后处理）真机能跑 | Adreno 840 + Vulkan 1.4 + 完整 GLES 扩展 | `gpu-dual-path.mdc` 的"真机 GPU 版"有了实际目标硬件 |
| 注视点渲染有原生支持 | `GL_QCOM_texture_foveated` + `multiview` | 分级渲染（A/B/C 档）可以走硬件 FFR，不必全靠 CPU 降级 |
| 90 Hz 是唯一默认档 | 面板默认 90 Hz；系统支持 72–90 可变 | 帧预算按 11.1 ms 算，不是 16.6 ms |
| 温度要单独验 | 空载 CPU 已 70 °C、头显外壳 44 °C | 长时间跑项目的降频行为必须实测，不能假设满频 |

---

## 9. 复采命令（换机器 / 换固件后重跑）

```powershell
$Adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
$D   = "PB3110MGLB140225B"   # 或 "<设备IP>:8091"

& $Adb -s $D shell "getprop ro.product.model; getprop ro.soc.model; getprop ro.board.platform"
& $Adb -s $D shell "getprop ro.build.display.id; getprop ro.build.version.release; getprop ro.build.version.sdk"
& $Adb -s $D shell "cat /proc/meminfo | head -3"
& $Adb -s $D shell "cat /sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq; cat /sys/devices/system/cpu/cpu7/cpufreq/cpuinfo_max_freq"
& $Adb -s $D shell "dumpsys SurfaceFlinger | grep -m2 GLES"
& $Adb -s $D shell "wm size; wm density"
& $Adb -s $D shell "df -h /data"
& $Adb -s $D shell "dumpsys battery | grep -E 'level|voltage|temperature'"
```

> `thermal_zone` 有 192 个，逐个 `cat` 会把 PowerShell 卡到超时（本轮实测），
> 要读热区就一次读一个 zone，或用 `-s` 过滤到具体名字。

---

## 10. 来源

| 事实 | 来源 | 档位 |
| --- | --- | --- |
| 面板 / 光学 / 重量 / 电池 / 感知硬件 | 官方规格页 <https://www.picoxr.com/cn/products/pico-space-pro/specs> | 官方 |
| CPU 核心构成（2 × 4.6 GHz + 6 × 3.62 GHz）、双芯架构、光纤链路 | 官方产品页 <https://www.picoxr.com/cn/products/pico-space-pro/> | 官方 |
| 型号 `B3110`、SoC `SM8850P`、OS 6.3.0、Android 16、内存、存储、GPU、显示模式、温度 | 本机 `adb` 读数（2026-12-06） | 实测 |
| 13 路摄像头构成、90 Hz、HDR 支持 | 官方 + 发布会报道（IT之家 2026-12-02） | 官方 |
