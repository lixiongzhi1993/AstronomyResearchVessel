# 官方文档入口与抓取方法

- 核实时间：2026-10-31（本机实抓过）
- 用途：查原文、核对版本、确认某个 API 到底叫什么

---

## 1. 最快的入口：llms.txt（优先用这个）

PICO 文档站提供了给 LLM 用的 Markdown 索引，**每条都是一个可直接抓取的 `.md` 链接**，
带一句话摘要与 tag。比翻 HTML 快一个数量级，而且能全文搜。

| 技术栈 | 索引地址 |
| --- | --- |
| **Spatial SDK（Kotlin）** | <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt> |
| Unity | <https://developer-cn.picoxr.com/llmstxt/document/unity/zh/llms.txt> |
| 其他语言 | 把 `zh` 换成对应语言；找不到就直接搜站点 |

### 1.1 用法

```text
1. 抓 llms.txt 全文（几万字，存成本地文本）
2. 在里面搜关键词（"手柄追踪" / "空间网格" / "Emulator" / "启动"）
3. 拿到 `.../xxx.md` 链接，再单独抓那一页
```

抓下来之后本地 `Ctrl+F` 比在线搜准，因为在线搜索不索引代码块。

### 1.2 已验证可用的文档页（相对路径）

改成完整 URL 就是在 `https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/` 下：

| 主题 | 文件名 |
| --- | --- |
| 整体介绍 | `spatial-sdk_了解-pico-spatial-sdk-和空间应用.md` |
| 容器与空间状态 | `spatial-sdk_空间容器_了解空间容器-&-空间状态.md` |
| 管理空间状态 | `spatial-sdk_空间容器_管理应用的空间状态.md` |
| 声明 / 开关 Stage | `spatial-sdk_空间容器_管理-stage_声明-stage.md`、`..._打开或关闭-stage.md` |
| 项目结构与依赖 | `spatial-sdk_项目结构与依赖配置.md` |
| 手柄追踪 | `spatial-sdk_追踪_手柄追踪.md` |
| 空间手势 | `spatial-sdk_交互_空间手势.md` |
| 3D 物体基础交互 | `spatial-sdk_交互_3d-物体的基础交互.md` |
| 手柄振动反馈 | `spatial-sdk_交互_手柄振动反馈.md` |
| 空间网格 | `spatial-sdk_环境感知（混合现实）_空间网格.md` |
| 空间锚点 | `spatial-sdk_环境感知（混合现实）_空间锚点.md` |
| 模拟器是什么 | `spatial-toolkit_pico-emulator_什么是-pico-emulator.md` |
| 模拟器与真机差异 | `spatial-toolkit_pico-emulator_了解-pico-emulator-与真机的差异.md` |
| 模拟器 UI 调试 | `spatial-toolkit_pico-emulator_ui-调试.md` |
| 模拟器手部追踪 | `spatial-toolkit_pico-emulator_手部追踪.md` |
| Spatial 插件 | `spatial-toolkit_pico-spatial-plugin_什么是-pico-spatial-plugin.md` |
| 管理 Spatial 项目 | `spatial-toolkit_pico-spatial-plugin_管理-spatial-项目.md` |

> 文件名里有中文括号 `（混合现实）`，URL 编码时注意。

---

## 2. 仓库与工具

| 资源 | 地址 | 用途 |
| --- | --- | --- |
| Spatial SDK Samples | <https://github.com/Pico-Developer/PICO-Spatial-SDK-Samples> | 官方示例；注意部分标「需要真机」 |
| 官方模板（Spatial） | 由 Spatial Plugin 生成 | 新工程从模板起，别从零搭 |
| PICO 开发者站点 | <https://developer-cn.picoxr.com/> | 文档总入口 |
| OS 6 开发资源 | <https://developer-cn.picoxr.com/pico-os-6/> | OS 6 专属资料 |
| Unity SDK 仓库 | <https://github.com/Pico-Developer/PICO-Unity-SDK> | Unity 路线参考 |
| `pico-cli`（npm） | `@picoxr/pico-cli` | 安装/启动/抓日志/截图/性能 |

### 2.1 `pico-cli` 常用命令

```powershell
pico-cli emulator doctor --format json     # 环境体检
pico-cli device list --format json
pico-cli app install <path>.apk
pico-cli app launch <package>
pico-cli app logcat --lines 300 --level E
pico-cli capture screenshot --out ./artifacts/x.png
pico-cli perf monitor run --app <package>  # 真机性能
```

⚠️ `pico-cli setup --scope local` 会往**工程目录**写 Skills/MCP 配置。
只在子工程目录里跑，产物纳入版本管理，不要在盘根全局跑。

### 2.2 `pico-cli` 实测事实（2026-11-02 核实）

本机装的是 **Node v26.3.0**（CLI 要求 ≥ 20）。包本身在 npm 上存在且是官方的
（**2026-11-14 起本机全局装 `0.7.0`**，2026-11-11 发布；上一版 `0.6.1` 是 2026-10-20）。
它的定位**不是"模拟器遥控器"**：`setup` / `plugin` / `workflow` / `knowledge` / `spatialml`
占了命令列表的一大半，模拟器与 adb 只是其中一块。

| # | 事实 | 证据 | 档位 | 影响 |
| --- | --- | --- | --- | --- |
| 1 | **2026-11-14 起已全局安装 `0.7.0`**（此前每条命令都要 `npx`） | `pico-cli --version` → `pico-cli/0.7.0 (public) win32-x64 node-v26.3.0`；安装 5 min / 247 包 | 已核实（本机） | 可直接 `pico-cli …`；要固定版本仍可用 `npx @picoxr/pico-cli@<ver>`。**它不认仓库内的便携模拟器**：`emulator doctor` 的 `picoBundles` 为空，只扫 `~/.pico` |
| 2 | `--help` 与 `emulator` / `device` / `app` / `capture` / `log` / `perf` 子命令在本机正常返回 | 逐个实跑 | 已核实（本机实跑） | win32 + Node 24 无兼容问题 |
| 3 | **`emulator list` 只扫 `C:\Users\MSI1\.pico\avd`**，不认 `ANDROID_AVD_HOME` | 已设 `ANDROID_AVD_HOME=E:\AndroidDev\avd`，输出仍是 `No emulator found in C:\Users\MSI1\.pico\avd.`；`emulator list --help` 没有任何路径参数 | 已核实（本机实跑） | 认不到 Android Studio + Spatial Plugin 装的那台 AVD。要么 `emulator start --avd Pico --emulator-path <...\emulator.exe>` 硬指，要么让它 `emulator install` 另下一份 bundle（**几 GB 重复**） |
| 4 | 未 setup 时 `doctor` **直接 FAILED** | `doctor --format json` → `tool_status: FAILED`、`"pico-cli platform is not configured"`、**退出码 3**；三条 error：`PICO_HOME` 未配置 / `~/.pico/.pico-env.json` 不存在 / Android SDK 报缺 Platform 35 | 已核实（本机实跑） | `app` / `perf` / `plugin` 要 `pico-cli setup`；而 `capture` / `log` / `device` 只要 adb 就够。**`knowledge pull` 不需要 setup**（2026-11-02 修正：原记「knowledge 也要先 setup」是错的，直接跑就成功） |
| 5 | `setup` 必须挑 agent host；`--scope local` 写**工程目录** | `setup --help`（`--agent-tool` 必填、`--scope global\|local`）+ npm README 原文 | 官方文档写明（**未实测**写入范围） | 已有 `.cursor/skills` 的项目只能用 `--scope global`，且先看 plan、别加 `-y` |
| 6 | **`capture screenshot --spatial` 底层只是 `adb shell screencap --spatial --size WxH [--layer-id N] -p <tmp>`** | 读 `dist/index.js` 里 `Qf()` 的实现 | 已核实（读实现） | **不装 pico-cli 也能用这条命令**。它走「设备端 screencap 的 spatial 通道」，与默认合成层抓帧不是同一条路，**理论上能绕开 C20 / C21** —— **2026-11-04 实测：PICO Emulator 6.1.0 的 `screencap` 不认 `--spatial`（`unrecognized option`），详见 KB C38。这条命令在模拟器上不可用；真机未验** |
| 7 | `--size` 必须是 `WIDTHxHEIGHT`，各维 1–8192 | 同处 `DH()` 校验 | 已核实 | 不给 size 直接抛错；`--layer-id` 只接受非负整数 |
| 8 | `perf trace record` + `trace load` / `query`（Perfetto + SQL）、`perf live` 存在 | `perf --help` / `perf trace --help` | 命令存在已核实；**可用性未验证** | 只在真机性能阶段有价值；模拟器帧率本就不能当真机数字（C31） |
| 9 | 匿名遥测**默认开启** | npm README + `--help` 页脚 | 官方文档写明 | 用 `PICO_CLI_NO_TELEMETRY=1`，或 `pico-cli telemetry disable` |
| 10 | **`knowledge pull` 不需要 `setup`，直接成功**（约 24 s） | `knowledge pull --format json` → `SUCCESS`、`version: 6.1`、`platform: spatial`、`agentVaultWorkspace: 6.1/agent-vault/spatial` | 已核实（本机实跑，2026-11-02） | 这是本轮**唯一真正取到东西**的子命令；无需碰 agent host / MCP 配置 |
| 11 | 语料**落盘位置不受 `--projectRoot` 控制** | 传 `--projectRoot E:\PicoKnowledge\...`，结果 `.pico-env.json` 落在那里，但正文落在 `%LOCALAPPDATA%\PICO\sdk\6.1\...` | 已核实（本机实跑） | `--projectRoot` 只管"环境记录写哪"；要换正文位置只能搬目录 + 目录联接（做法见 [`../pico-spatial-runtime/05-toolchain.md`](../pico-spatial-runtime/05-toolchain.md)） |
| 12 | 语料规模：**1289 文件 / 187.3 MB**，544 篇文档 + 32 条官方经验 + 58 个包级 API 索引 + 31 个样例 | `Get-ChildItem -Recurse` 统计 | 已核实（本机） | 值得装；`graph.json` 51 MB 别整份读 |
| 13 | **`emulator install` 没有 dry-run**，且进度只走 stderr | `emulator install`（不带 `-y`）→ `CONFIRMATION_REQUIRED`；带 `--yes` 后只打印 `stage=resolving, percent=0`，随后长时间无输出 | 已核实（本机，2026-11-14） | 想知道"将装哪个版本"必须先开始下载。**它内部转手 `primer-cli`**（`primer-cli-all.jar tools install --artifact=emulator --source=cn`），所以卡住时可以直接调 primer 拿到真实进度：`java -jar <cli>\vendor\primer-cli\primer-cli-all.jar tools install --artifact=emulator --source=cn --location=<path> --latest --accept-license --download-details`。另有 `--single-thread`、`--max-speed` 两个开关。**注意**：外层 `pico-cli` 被杀掉后，primer 子进程可能仍在继续下载，别误判"0 落盘" |
| 14 | **本机能下完整包**：`emulator install` 实际把 **6.2.1 (build 2611101711) / 7.29 GB / 276 文件** 落到了 `--location` 指定处 | `E:\pico\.pico\6.2\emulator` 含 `emulator.exe` + `system-images\system-images\system.img`（6659 MB）；`emulator.exe -version` → `Android emulator version 6.2.1.0` | 已核实（本机实跑，2026-11-14） | **先前"下行 45 KB/s ⇒ 要 20 小时"的判断是错的**（那是单次 `curl` 采样，不能代表多线程分块下载的实际吞吐）。需要更新模拟器时直接跑，不要被单次测速劝退 |

#### 未核实（不要当结论用）

| # | 未核实项 | 为什么重要 |
| --- | --- | --- |
| 1 | ~~`screencap --spatial` 在 PICO 模拟器 / 真机上**能否真出图**~~ | **模拟器侧已查清（2026-11-04）**：本机 `screencap` **不认 `--spatial`**（KB C38），这条路在模拟器上走不通；替代方案是 `adb shell screencap -p` 与模拟器自带 `adb emu screenrecord screenshot`（KB C39）。**真机侧仍未验** |
| 2 | `emulator start --avd Pico --emulator-path ...` 能否直接接管现有 AVD | 决定要不要为了省事再下一份 bundle |

> 原本还挂着一条「doctor 报缺 Platform 35 与本库记录矛盾」，**2026-11-02 已查清**：
> 那是跑 CLI 时把 `ANDROID_HOME` 指到了**模拟器那份瘦 SDK**（`E:\AndroidDev\pico-sdk`，
> `platforms` 只有 `android-34`），而构建用的是另一份 `E:\AndroidDev\sdk`（有 `android-35`
> 与 `sources/android-35`）。**报错是环境变量造成的假阳性，本机 SDK 齐全。**
> 两个 SDK 目录的分工见 [`../pico-emulator/02-environment.md`](../pico-emulator/02-environment.md) §1.3。

#### 对 Spatial SDK 项目的结论

**agent host / MCP 那层不必接入**：多一层 `setup` 会与项目自带的 `.cursor/skills` 和规则漂移。
但 **`knowledge pull` 值得装**——它不动任何配置，只把官方语料落成 Markdown，
已经整理进 [`../pico-spatial-runtime/`](../pico-spatial-runtime/00-index.md)（本库第六个知识域）。
除此之外，另有第 6 条那条 adb 命令值得试：
把它当成 **C20 的候选解法**，第一次有模拟器在跑时顺手验一次。
需要 Perfetto 级别的真机剖析时，再回头做 `setup --scope global`。

---

## 3. 版本事实（会变，用前核对）

| 项 | 值 | 核对方式 |
| --- | --- | --- |
| Spatial SDK BOM | 6.1.9（与插件 6.1.1 配套） | 看 `gradle/libs.versions.toml` |
| Spatial Plugin | 6.1.1 | Android Studio Plugins 列表 |
| Emulator | **6.2.1 (build 2611101711)**（2026-11-14 从 6.1.0 升级）；平台侧 `ro.build.display.id=6.2.0` / Android 16 / API 36 | `docs/emulator/pico-sdk/emulator/source.properties` |
| Android Studio 支持范围 | 2025.1.1 – 2025.1.4 | 官方《环境要求》 |
| SDK 依赖仓库 | `https://artifact.bytedance.com/repository/Volcengine` | `settings.gradle.kts` |

**6.2.6 需要插件 6.2.2，而 6.2.2 不在插件市场**——升 BOM 前先确认插件能拿到。

---

## 4. 抓文档的纪律

| 做 | 不做 |
| --- | --- |
| 记下抓取日期 | 把「今天文档这么写」当成永久事实 |
| 官方没写的进「未核实」 | 用推断填空白，之后当结论引用 |
| 实测与文档冲突时两边都记 | 悄悄改成实测，丢掉官方原文 |

---

## 5. 相关

- 模拟器能力边界：[`../pico-emulator/01-capability.md`](../pico-emulator/01-capability.md)
- 平台版本事实与赛事：[`../competition/pico-space-program-2026.md`](../competition/pico-space-program-2026.md) §5
