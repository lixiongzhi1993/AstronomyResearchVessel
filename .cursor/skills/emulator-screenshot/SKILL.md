---
name: emulator-screenshot
description: >-
  在 PICO Emulator 上做截图取证：用 adb / 模拟器截图 API 拿到含空间画面的一帧，
  连拍筛帧、A/B 逐块求差、ASCII 预览、全黑全白故障判定，并说明模拟器视角（相机）
  没有可用设置 API、需要用「假想眼位 / 移动内容」代替。在需要截图、截屏、视觉回归、
  取证「画面到底画出来没有」、或想换一个观察视角时使用。
---

# 模拟器截图取证

**唯一入口：`python tools/emulator/shot.py`。不要抓模拟器窗口。**

它一次解决四件事：选对采集通道、连拍筛掉黑帧、判定这张图能不能用、A/B 对比。

## 一、为什么不能抓窗口（先看这张表，别再重走一遍）

| 方式 | 实测结果 | 档位 |
| --- | --- | --- |
| **`adb shell screencap -p`**（工具默认） | ✅ 2064×2208，含空间层 | `模拟器已验证` |
| **`adb emu screenrecord screenshot <绝对目录>`**（工具 `--method emu`） | ✅ 与上一条**内容一致**（同帧逐像素差 0.19/255） | `模拟器已验证`（2026-11-04） |
| 宿主 `ImageGrab` / `CopyFromScreen` 抓窗口 | ❌ **白屏**（均值 243/255、方差 27） | `模拟器已验证`（2026-11-04） |
| `adb shell screencap --spatial` | ❌ 本机 `screencap` 不认这个参数（`unrecognized option`） | `模拟器已验证`（2026-11-04） |
| `screencap -d 2`（那个 VirtualDisplay） | ❌ `Display Id '2' is not valid` | `模拟器已验证`（2026-11-04） |
| `PrintWindow` + `PW_RENDERFULLCONTENT` | ✅ 能拿到真画面，但只有窗口尺寸（682×761）；仅兜底 | `模拟器已验证`（2026-11-04） |

结论：**默认走 adb**；只有当 adb 连不上、或需要连模拟器工具栏一起看时才用 `--method window`。

## 二、标准姿势

```powershell
# 1. 单帧
python tools/emulator/shot.py .tmp-shots/shot.png

# 2. 连拍取证（做判断必须用这个）
python tools/emulator/shot.py .tmp-shots/review/best.png --burst 8 --hide-panels

# 3. 看不到图时先看 ASCII（比肉眼猜可靠）
python tools/emulator/shot.py .tmp-shots/shot.png --ascii 72

# 4. A/B：改了参数前后各拍一张，逐块求差
python tools/emulator/shot.py --diff .tmp-shots/before.png .tmp-shots/after.png

# 5. 只要局部（例如只看舷窗）
python tools/emulator/shot.py --crop 700,600,600,600 .tmp-shots/porthole.png
```

`--hide-panels` 会先发 `panel hide` + `tablet hide`，拍完自动恢复——这是本项目取证的默认姿势，
因为 2D 首页面板悬在正前方约 1.5 m，不收起会把窗内观感挡掉一半。

## 三、判读纪律（比工具本身重要）

| 情况 | 怎么判 |
| --- | --- |
| 全黑（均值 < 2） | **截图通道坏了**，不是应用没渲染。先截一次 2D 首页做对照（KB C21） |
| 全白（均值 > 235 且方差 < 12） | 宿主抓屏被 GPU 合成层挡住，改用 `--method adb` |
| 连拍 8 张全一样且都是房间 | 画面确实是静态房间，不是"空间层没进图" |
| 单张截图里没看到某个物体 | **不能**下"没渲染出来"的结论（KB C20），必须连拍或做前后对比 |

档位纪律：模拟器截图能证明「画出来了 / 位置对不对」，**不能**证明帧率、观感、真机效果。

### 3.1 一次只能有一个会话取证（2026-11-22 实测踩坑，KB C80）

`shot.py --burst` 把中间帧写在**共用的** `.tmp-shots/burst/f*.png`，最后把最佳帧拷到你给的目标名。
两个会话同时跑，对方会覆盖 `burst/`，你拷出来的"最佳帧"可能是**别人的帧** —— 而且看不出来。

实测证据：`verify-3Mm-0015.png` 与另一会话早 22 s 写的 `t2-30k-b.png` **MD5 完全相同**；
`ab-halo-on.png` 与 `sea-final.png` 同 MD5。两份"独立的 A/B"其实来自同一帧。

动手前做三件事：

1. `adb devices` 看有没有设备在被人用；再看 `.tmp-shots/` 有没有**别人刚写的名字**；
2. 拍完立刻 `Get-FileHash` 自己的图和最近的图对比，**MD5 重复就去查是谁写的**；
3. `burst/f*.png` 的 mtime 必须落在我这次 burst 的时间窗内。

## 四、想换一个观察视角怎么办（相机）

**模拟器没有可用的相机位姿 API。** 已查证（2026-11-04）：

- `adb emu help` 的 36 条控制台命令里没有任何 XR / 相机 / 位姿命令；`adb emu qemu monitor` 返回
  `QEMU support no longer available`。
- 官方模拟器文档四篇（是什么 / 与真机差异 / UI 调试 / 手部追踪）都没有视角设置。
- 模拟器窗口底部工具栏确实有 `camera_pitch_button` / `camera_rotation_button` /
  `horizontal_pan_button` / `vertical_pan_button` / `camera_reset_button`（UIA 可点到），
  但实测**打开它们并拖动宿主鼠标，画面逐像素不变**、应用侧眼位读数也不变（`porthole side`
  恒为 4.60 m）。**不要指望用它移动视点。**
- 宿主内部确有 `xr_head_rotation` / `xr_head_movement` / `xr_viewport_mode` 这条 QEMU 通道
  （`XrDeviceModel`），但它走的是模拟器前端 ↔ QEMU 的私有 qemud 链路，**没有对外暴露**。

所以换视角要靠**改内容**，不是改相机：

| 想看什么 | 用什么调试指令 |
| --- | --- |
| 站到墙外看舷窗 | `porthole side <x> <y> <z>`（假想眼位试算）+ `porthole force back` |
| 把某颗天体摆到正前方 | `face star` / `face body <下标>` |
| 把船掉头（整片星空跟着转） | `turn <偏航°> <俯仰°> [翻滚°]` |
| 准星对准某扇窗 | `nav aim window` |
| 让某个世界点出现在视野中心 | `nav aim <x> <y> <z>` |

**唯一可能"重放一段人工视角操作"的东西**是 `adb emu automation record <file>` /
`adb emu automation play <file>`（录制 / 回放设备状态宏）；本项目尚未用过，写结论前先实测。

## 五、不要做

- ❌ 用 `ImageGrab` / 截图按钮 / 任何宿主抓屏当取证依据（白屏）
- ❌ 拿单张截图断言"没渲染出来"（KB C20）
- ❌ 全黑就去改渲染代码（KB C21：先做 2D 对照）
- ❌ 为了换视角去折腾模拟器的相机按钮（无效），改用 `porthole side` / `face` / `turn`
- ❌ 把 `--method window` 的结果当分辨率证据（682×761，远低于设备 2064×2208）
- ❌ 引用 `screencap --spatial`（本机不支持，别照抄 pico-cli 的实现）
- ❌ 在另一个会话正在拍的时候抓图（`burst/` 共用，会拿到别人的帧，见 §3.1 / KB C80）

## 六、相关

- 能力与坑：`docs/knowledge-base\pico-emulator\05-observed-limits.md`（C11 / C12 / C20 / C21 / C22）
- 调试指令全集：`python tools/debug/send-command.ps1 "help"`
- 星空专项筛帧：`tools/emulator/analyze_frames.py`（判据是「孤立亮点 + 深空黑」，
  只在验舷窗星空时用；通用取证不需要）
