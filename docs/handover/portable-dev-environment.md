# 整包搬到另一台电脑：复制清单 / 环境重建 / 逐子工程构建

- 编写日期：**2026-11-10**
- 适用场景：当前开发机内存不够（16 GB，模拟器 + IDE + 浏览器时提交内存顶到 35 GB），
  要把**整个项目 + 模拟器 + 知识库 + 官方 CLI 语料**搬到一台配置更高的电脑继续开发调试
- 配套文档：[`environment-setup.md`](environment-setup.md)（版本配套与环境事实的正文）、
  [`../emulator/README.md`](../emulator/README.md)（模拟器副本）、
  [`../knowledge-base/VENDORED.md`](../knowledge-base/VENDORED.md)（知识库副本）、
  [`../pico-cli-corpus/README.md`](../pico-cli-corpus/README.md)（官方语料副本）

---

## 1. 一句话做法

**把整个仓库目录拷过去（或 `git clone` 后再单独拷两个大目录），跑两条脚本，然后构建。**
模拟器、AVD、知识库、官方语料都已经在仓库里，**不需要登录 PICO、不需要重下 3.4 GB 安装包、
不需要在 Device Manager 里手工建虚拟设备**。

唯一需要在**新机器上重新装**的是：Android Studio、Android SDK（Platform 35）、Gradle。

---

## 2. 搬什么 / 不搬什么

| 内容 | 本机路径 | 体积 | 怎么搬 | 入库 |
| --- | --- | --- | --- | --- |
| 项目源码 | `E:\SpaceTraveler\`（除下面几项） | 小 | git / 直接拷 | ✅ |
| 手写知识库 | `docs/knowledge-base/` | 0.21 MB | git 自带 | ✅ |
| 官方 CLI 语料 | `docs/pico-cli-corpus/` | 187.28 MB | **单独拷**（gitignore） | ❌ |
| 模拟器运行时 | `docs/emulator/pico-sdk/` | 7.30 GB | **单独拷**（gitignore） | ❌ |
| AVD（含已装 app） | `docs/emulator/avd/` | 12.53 GB | **单独拷**（gitignore） | ❌ |
| Android Studio | `E:\AndroidDev\android-studio` | 3.0 GB | **不搬**，新机器装 | — |
| Android SDK（Platform 35） | `E:\AndroidDev\sdk` | 1.9 GB | **不搬**，新机器装 | — |
| Gradle 8.10.2 + 依赖缓存 | `E:\AndroidDev\gradle-8.10.2`、`E:\AndroidDev\gradle-home` | 0.1 GB + 若干 | **不搬**；新机器有网就自动下载，**没网才需要拷缓存** | — |
| 离线安装包 | `E:\AndroidDev\downloads\pico_emulator_6.1.0_win.zip` | 3.47 GB | 可选（只在模拟器副本坏了时用来重装） | — |
| SpaceEngine 安装副本 | `docs/example/` | 4.1 GB | **不要搬、不要入库**（EULA 禁止再分发，见 `.gitignore`） | ❌ |

**总搬运量：约 19.9 GB**（其余忽略）。判据：`git check-ignore -v docs/emulator/avd` 必须命中。

---

## 3. 两种搬法

### 3.1 整盘 / 移动硬盘直接拷（最省事，推荐）

```powershell
# 源机器
robocopy "E:\SpaceTraveler" "<目标>\SpaceTraveler" /E /XD .gradle .kotlin build .tmp-sdk .tmp-sdk-core .tmp-shots REASource docs\example /R:1 /W:1 /MT:8
```

拷完在新机器上跑 §4 第 5 步起。**注意**：`docs/example` 与 `REASource` 千万别带（前者是商业软件安装副本，
后者是提取资源，见 `asset-sourcing.mdc` / `algorithm-provenance.mdc`）。

### 3.2 git + 单独拷大目录

```powershell
# 新机器
git clone <仓库地址> SpaceTraveler
# 再从旧机器拷两个目录（或移动硬盘）：
#   docs\emulator\        （pico-sdk + avd）
#   docs\pico-cli-corpus\ （官方语料）
```

`docs/knowledge-base/` 已在仓库里，clone 就带上了。

---

## 4. 新机器上的完整步骤

| # | 做什么 | 命令 / 判据 |
| --- | --- | --- |
| 1 | 装 **Android Studio 2025.1.4.8**（`2025.1.1 ~ .4` 之一，**不要 2026.x**） | 插件 `idea-version=251.*`，装新版插件加载不了 |
| 2 | IDE 里装 **PICO Spatial Plugin 6.1.1**（`Install Plugin from Disk` 选 zip，**不要解压**） | `Settings → Plugins` |
| 3 | 装 **Android SDK**：`platforms;android-35`、`sources;android-35`、`build-tools;36.0.0`、`platform-tools` | `sdkmanager --sdk_root=<新SDK>` |
| 4 | 把仓库放到目标位置（路径**可以有中文/空格**，但建议短路径） | 例如 `D:\SpaceTraveler` |
| 5 | **重定位 AVD 里写死的绝对路径** | `powershell -File tools/emulator/relocate-avd-paths.ps1` |
| 6 | **冷启动模拟器** | `powershell -File tools/emulator/restart-clean.ps1`，看到 `[4/4]` 后 `adb devices` 有 `emulator-5554 device` |
| 7 | 写 `local.properties`（**已 gitignore，clone 后不存在**） | `sdk.dir=<新SDK路径>`（Windows 写法：`sdk.dir=D\:\\AndroidDev\\sdk`） |
| 8 | 构建并装包 | 见 §6.1 |
| 9 | （可选）重指 pico-cli 语料的 Junction | 见 §6.4 |
| 10 | 跑验收清单 | 见 §7 |

> **第 5 步不能跳**：`Pico.ini` 的 `path=` 与 `hardware-qemu.ini` 的 `kernel.path` 是绝对路径，
> 不重写会报 `Unknown AVD name [Pico]` 或"找不到 kernel"。

### 4.1 第二台机器实测记录（2026-11-10，构建链路）

| 项 | 实测值 |
| --- | --- |
| 宿主 | Intel Core Ultra 9 185H / 22 逻辑核 / **39.4 GB** 内存 / Windows 11 26200 |
| 仓库根 | **`E:\pico\SpaceTraveler`**（交接里写的 `E:\SpaceTraveler` 是**源机器**路径，本机不存在） |
| 装到 | `E:\AndroidDev\{android-studio, sdk, gradle-home, downloads}`（E: 剩 34 GB，够用） |
| Android Studio | **251.27812.49.0-AI**（2025.1.4.8 便携 zip，解压即用，没走走安装器） |
| AS 自带 JBR | **21.0.8**（构建用它，不要用系统 JDK） |
| Android SDK | `platforms;android-35`（rev 2）、`sources;android-35`、`build-tools;36.0.0`、`platform-tools` |
| PICO 插件 | **6.1.1**（`SpatialPlugin-6.1.1.jar`，`idea-version 251.*`）→ `<AS>\plugins\PICOSpatial\lib\` |
| Gradle | **8.10.2**，用腾讯镜像的 zip 手工灌进 `GRADLE_USER_HOME\wrapper\dists` |

构建与测试（**构建链路已验证**；这一轮跑的就是第二台机器本身，不再是"同机换路径"）：

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat :app:assembleDebug` | **BUILD SUCCESSFUL in 5m22s**；`app-debug.apk` **49.93 MB**，`versionName=6.1.9`、`compileSdk=35`、清单含 18 条 `pico.spatial` |
| `.\gradlew.bat :app:testDebugUnitTest` | **BUILD SUCCESSFUL in 19s**；**150 套 / 1461 例 / 0 失败**（与源机器基线一致） |
| `python tools/index/build_index.py --check` | 退出码 **0** |

四条落地要点：

1. **`local.properties` 要手写**：`sdk.dir=E\:\\AndroidDev\\sdk`（反斜杠必须转义；本文件已 gitignore）。
2. **插件是 zip 且带一层目录**：市场下到的包结构是 `SpatialPlugin/lib/*.jar`，解压时要
   `tar.exe -x -f <zip> -C <AS>\plugins\PICOSpatial --strip-components=1`，
   否则会多出一层 `SpatialPlugin\`。判据：`<AS>\plugins\PICOSpatial\lib\SpatialPlugin-6.1.1.jar` 存在。
3. **`sdkmanager` 用系统 JDK 21 也能跑**（`cmdline-tools` 12.0，先 `--licenses` 再装包）；
   **构建**仍要 `JAVA_HOME=<AS>\jbr`。
4. **Gradle wrapper 的坑（本机实测）**：`curl` 能连 `services.gradle.org`（0.5 MB/s），
   但 **JVM 直接 connect timeout**，`gradlew` 报 `Downloading ... failed: timeout`。绕法：
   从 `https://mirrors.cloud.tencent.com/gradle/gradle-8.10.2-bin.zip` 下（**136,715,430 字节**），
   解压到 `GRADLE_USER_HOME\wrapper\dists\gradle-8.10.2-bin\a04bxjujx95o3nb99gddekhwo\`
   （该目录名 = `distributionUrl` 的 MD5-base36，**换 URL 就会变**，不要照抄到别的版本），
   同目录再放一份 `gradle-8.10.2-bin.zip` 与空文件 `gradle-8.10.2-bin.zip.ok`，
   之后 `gradlew` 不再联网。判据：`.\gradlew.bat --version` 打印 `Gradle 8.10.2` 且无 Downloading 行。

> **本机没有 `.git`**（传输包排除了它），所以交接里"工作区未提交 / 分支 `feature/tiered-rendering`"
> 在这台机器上不适用。要恢复版本历史，得从源机器补 `.git` 目录或走远端仓库 —— 这是流程取舍，需先定。
>
> **2026-11-10 已重建**：本地 `git init` 出了新仓库（首提交 `9aa881a`，1230 文件 / 165.4 MB），
> 裸库备份与远端见 §4.4。**新历史与源机器历史无关**，两者要靠 merge / 远端对账，不能"接上"。

模拟器（**本机已验证**）：

| 项 | 结果 |
| --- | --- |
| 重定位 | `relocate-avd-paths.ps1` 改 **6 个文件 / 14 行**（`emu-launch-params.txt` 2 行、`hardware-qemu.ini` 9 行、`Pico.ini` 1 行、2 个 qcow2 头各 1）；**连跑第二次输出 `0 个文件 / 0 行`** |
| 冷启动 | `restart-clean.ps1` 打印完成行；`adb devices` → `emulator-5554 device`；`sys.boot_completed=1` |
| AVD 里的 app | `pm path` 有输出、`versionName=6.1.9`、`lastUpdateTime=2026-11-09 10:59:50`；启动后进程存活、无 `FATAL` / `Kill self` |
| 画面 | `python tools/emulator/shot.py ... --burst 6 --hide-panels` → **2064×2208**，`mean=85.0` / `var=7411.9`；隐藏面板前界面文本为「驾驶台 / 航行中 / 已抵达：太阳系 · 海王星轨道外侧（日距 99.0 AU）」 |

> 第一次冷启动**会失败**，报 `Could not open backing file: ... 系统找不到指定的路径`：
> `system/vendor.img.qcow2` 的**镜像头里**写死了源机器的 `E:\AndroidDev\pico-sdk\...`。
> 已修进重定位脚本，根因与判据见 [`../bugs/BUG-0061`](../bugs/BUG-0061-avd-qcow2-backing-old-sdk-path.md)。

### 4.2 第二台机器实测记录（2026-11-10，IDE 链路）

AS 配置目录是 **`%APPDATA%\Google\AndroidStudio2025.1.4`**（`2025.1.4` 是完整版本号，**不是** `2025.1`，
查配置/log 别用错的目录名）。日志在 `%LOCALAPPDATA%\Google\AndroidStudio2025.1.4\log\idea.log`。

| 项 | 结果 |
| --- | --- |
| SDK 自动识别 | 建了联接 `%LOCALAPPDATA%\Android\Sdk` → `E:\AndroidDev\sdk`，AS 按默认位置找到 SDK；日志 `Adding SDK: Android API 35` |
| 首启向导 | 首启是 `Android Studio Setup Wizard`；在 `<AS>\bin\idea.properties` 追加 **`disable.android.first.run=true`** 后重启 → 窗口变 `Welcome to Android Studio` |
| 插件加载 | `idea.log` 的 `Loaded bundled plugins:` 列表里出现 **`PICO Spatial (CN) (6.1.1)`**，两轮启动都有，无 `incompatible` / `PluginException` |
| Gradle 同步 | 打开 `E:\pico\SpaceTraveler` → `Gradle sync finished in 4 m 27 s`、`onSuccess(RESOLVE_PROJECT:0)`，窗口标题变 `SpaceTraveler – README.md` |
| 用的 JDK / 缓存 | `JDK jbr-21 E:/AndroidDev/android-studio/jbr`；同步后 `C:\Users\<user>\.gradle` **不存在**，缓存全在 `E:\AndroidDev\gradle-home`（2.5 GB） |

三个必须写进环境变量 / 属性的点：

1. **`GRADLE_USER_HOME=E:\AndroidDev\gradle-home` 要设成用户级环境变量**。只在当前 shell 里设，
   AS 从桌面图标启动时读不到，会去 `~\.gradle` 重新下载 136 MB（[§4.1 第 4 点](#41-第二台机器实测记录2026-11-10构建链路)的 JVM 超时就会复现）。
   判据：同步后 `Test-Path ~\.gradle` 为 `False`。
2. **`disable.android.first.run=true`** 是官方支持的首启开关，用在「SDK 已由 `sdkmanager` 装好、不想人工点向导」的情况。
   该文件是 ISO-8859-1 properties，**只写 ASCII**，中文注释会变乱码。
3. **`%LOCALAPPDATA%\Android\Sdk` 联接**比在向导里手点路径可靠：`mklink /J` 一次，之后所有工具都按默认位置找。

**本轮没做的**：真机任一效果；PICO Spatial Tools 菜单里的**模拟器启停 / 设备面板**（那要人工点菜单，
只能验证到"插件被加载"这一层）。

### 4.3 第二台机器实测记录（2026-11-10，五个预研工程）

全部用根 wrapper + `-p`，`JAVA_HOME=E:\AndroidDev\android-studio\jbr`，**不依赖 Android SDK**：

> **2026-11-12 变更**：五个工程已移到 `E:\pico\labs\<工程名>`，各自带 wrapper 与独立 git 仓库，
> 下表里的 `-p` 是**当时**的写法（历史记录不改）。现行命令见 §6.2。

| 命令 | 退出码 | 耗时 | 输出要点 |
| --- | --- | --- | --- |
| `-p pre_dev_tech_probe run --args="doctor"` | 0 | 44 s | 索引 `symbols.json` 可读、**4307** 条目；adb 自动取 `E:\AndroidDev\sdk\platform-tools\adb.exe`；设备 `emulator-5554`；应用 pid 3599；前台 `com.spacetraveler/.platform.LaunchActivity` |
| `-p pre_dev_tech_probe test` | 0 | 3 s | 无失败 |
| `-p pre_dev_celestial_lab test` | 0 | 28 s | 无失败 |
| `-p pre_dev_celestial_lab run --args="render planet --size 256 --seed 7 --preset earthlike"` | 0 | 2 s | `out\planet-earthlike-seed7-256.png`；亮度 0.168 / 对比度 0.120 / 像素 65536 |
| `-p pre_dev_navigator_voice run --args="sample"` | 0 | 6 s | 写 `sample\universe-context.json`（生成物，但**不在 `.gitignore` 里**；要长期当夹具就保留并入库，否则记得它是可重生成的） |
| `-p pre_dev_audio_synthesis run --args="list"` | 0 | 6 s | 列出 6 个基础音效与黑洞档案 |
| `-p pre_dev_sky_lab run --args="render galaxy --width 256 --seed 7"` | 0 | 32 s | `out\sky-galaxy-seed7-256x128.png`；亮度 0.016 / 对比度 0.049 / 星系 27 / 星点 5916 |

两点：

1. **首次构建要联网**拉 kotlin 2.0.0 / junit 依赖（本机可达，无需额外配置仓库）。
2. **产物都在各工程 `out/`**（各自 `.gitignore` 已覆盖）；`E:\pico\labs\pre_dev_navigator_voice\sample\universe-context.json` 由 `sample` 命令生成、**没有被 ignore**，各自 git 化之后会以未跟踪文件出现——不是垃圾，也不是必须提交的契约。

---

### 4.4 第二台机器实测记录（2026-11-10，git 仓库重建）

搬机包按用户选择排除了 `.git`，所以这台机器上是**从零开始的新历史**（与源机器历史无共同祖先）。

| 项 | 值 |
| --- | --- |
| 工作仓库 | `E:\pico\SpaceTraveler\.git`（本地 NTFS，143.7 MB） |
| 分支 | `feature/tiered-rendering`（沿用源机器工作分支名；本机**没有** `main`） |
| 首提交 | `9aa881a`，**1230 文件 / 165.4 MB**，工作区干净 |
| 裸库备份 | `F:\gitsave\.git_SpaceTraveler`（143.5 MB），远端名 **`save`**，`HEAD` 已指到 `refs/heads/feature/tiered-rendering` |
| 还原验证 | `git clone F:\gitsave\.git_SpaceTraveler` → 同一 commit、1230 文件、**2 s**、`fsck` 无输出 |

命令（在仓库根）：

```powershell
git commit -am "..."                             # 本地提交（断网也能做）
git push save feature/tiered-rendering           # 推到 F: 上的裸库
git -C F:\gitsave\.git_SpaceTraveler fsck        # 校验裸库
```

四个必须知道的点：

1. **`F:` 是网络盘**（`Get-SmbMapping` → `F: \\LXZ-CWORK\d`），不是本地盘。
   好处是备份天然在不同介质上（原来放 `C:\gitsave` 的理由就是"别和 E 盘一起坏"）；
   代价是 **SMB 断开时 `push` / `fetch` 不可用**，本地 `commit` / `log` / `status` 照常。
2. **共享目录属于另一个用户 SID**，git 会报 `dubious ownership`。必须放行两条：
   `git config --global --add safe.directory E:/pico/SpaceTraveler` 与 `... F:/gitsave/.git_SpaceTraveler`。
3. **裸库 `HEAD` 默认是 `master`**，不指过去 `clone` 会警告 "remote HEAD refers to nonexistent ref"。
   用 `git -C <bare> symbolic-ref HEAD refs/heads/feature/tiered-rendering` 修。
4. **提交信息别用 `Out-File -Encoding utf8`**（PowerShell 5.1 会加 BOM，`git log` 主题里多一个 `﻿`）。
   用 `[IO.File]::WriteAllText(<path>, $msg, (New-Object Text.UTF8Encoding($false)))`。

> **一个遗留的口径问题**：`.gitattributes` 钉的是 `* text=auto eol=lf`，因此仓库里存 LF、
> 从裸库 clone 出来也是 LF；但当前工作区仍有 **140 个文件是 CRLF**（2026-12-06 实测：62 `.md`、
> 55 `.kt`、9 `.py`、4 `.json`、3 `.glsl`、2 `.yaml`、2 `.usda`、2 `.txt`、1 `.mdc`）。`git status` 仍干净
> （比较时做了归一化），但**用"还原出来的字节 vs 磁盘字节"做损坏比对时会多出百余处假差异**——
> 正是 `.gitattributes` 注释里想避免的那种噪声。来源有两处，都已定位：
> ① 索引生成器 `tools/index/build_index.py` 在 Windows 上 `write_text` 默认写 `\r\n`
> （**2026-12-06 已修**，见 [BUG-0285](../bugs/BUG-0285-index-generator-writes-crlf.md)）；
> ② 编辑工具整份重写 `.kt` / `.md` 时带 CRLF（无自动修复，靠 `git ls-files --eol` 自查，见该记录 §7）。
> 剩下的存量只能靠一次统一的 `git checkout -- .` 刷成 LF。

**这台机器没做的**：接回源机器历史（需源机器 `.git` 或远端），配置真正的线上远端。

### 4.5 目录布局与 Cursor 会话归属（2026-11-13 实测）

**结论：归属的权威记录在全局库 `state.vscdb`，不在 `~/.cursor/projects/` 的目录名里。**

| 层 | 位置 | 作用 |
| --- | --- | --- |
| 会话正文 | `~/.cursor/projects/<路径编码>/agent-transcripts/<会话 id>/` | 按文件夹路径分目录，路径一改就是"另一个项目"，旧会话留在旧目录 |
| **归属索引** | `state.vscdb`：`composerHeaders.workspaceId` | 侧边栏把会话归到哪个项目 |
| **每条会话的路径** | `composerDiskKV["composerData:<id>"].workspaceIdentifier.uri.fsPath` | 创建时的文件夹（旧路径就留在这里） |
| **每条会话的仓库** | 同上 `.trackedGitRepos[].repoPath` | 侧栏按仓库分组时的键——**这一项才是被"合并"的原因** |

实测证据（`E:\pico` 相关 23 条会话，2026-11-13 00:33 只读查库）：

```
e:\pico\SpaceTraveler                       6 条（2 正式 + 4 子任务）  repos=e:\pico\SpaceTraveler
e:\pico\SpaceTraveler\pre_dev_sky_lab       5 条                      repos=[]  其中 1 条 = e:\pico\SpaceTraveler
e:\pico\SpaceTraveler\pre_dev_celestial_lab 12 条                     repos=[]
```

**根因**：子项目当时还是父仓库工作树的一部分（自己没有 `.git`，`git status` 里是父仓库的已跟踪文件），
所以会话记录下来的 `trackedGitRepos` 就是**父仓库**。侧栏按仓库分组时，子项目会话自然并进父项目那一行。
这与"备份仓库 / remote URL"无关——当时五个子项目的 `.git/config` 里只有 `[core]`，没有任何 remote。

**推论**：把子项目移出父目录后，**新**会话会正确归属；但**旧**会话记录里的旧路径不会自动更新，
必须改库（`E:\pico\_cursor_session_split.py`，用法见该文件头注释：默认预演，`--apply` 写入，
`--full-backup` 整库备份，`--verify` 复查）。改库前必须完全退出 Cursor（WAL 会覆盖未落盘的改动）。

**因此固定布局**（改回嵌套会让新会话重新算到父仓库）：

```
E:\pico\SpaceTraveler\        ← 父项目（顶层不得出现 pre_dev_*）
E:\pico\labs\pre_dev_*\       ← 五个预研子项目，各自独立 .git + 独立 remote
F:\gitsave\.git_SpaceTraveler + F:\gitsave\.git_pre_dev_*   ← 一一对应的裸库
```

配套改动：父仓库 `.gitignore` 加了 `/pre_dev_*/`（兜底防误移回后入库），
六个裸库都登记了 `safe.directory`（`F:` 是共享盘，属主 SID 不同）。

**其它手段**（未在本机验证，来自 Cursor 官方论坛员工回复而非产品文档）：
侧边栏顶部「Customize Sidebar（过滤器图标）→ Grouping」可在 `Repository` / `Workspace` 之间切换；
单个会话右键 `Move to` 可改归属；顶部 `Search Agents` 能跨路径搜到旧会话。
官方产品文档**没有**关于分组键的说明，本节结论全部来自本机查库。

---

## 5. 模拟器怎么更新

| 场景 | 做法 | 代价 |
| --- | --- | --- |
| **只想更新官方 CLI 语料**（不是模拟器本体） | `npx -y @picoxr/pico-cli@latest knowledge pull`，参数见 [`../pico-cli-corpus/README.md`](../pico-cli-corpus/README.md) | 几百 MB 下载 |
| **PICO 插件提示有新模拟器** | IDE `Settings → Languages & Frameworks → PICO Spatial Tools` → 勾选 PICO Emulator → Apply。装完后把新树**整体覆盖**到 `docs/emulator/pico-sdk/`（保留 `emulator/` + `system-images/` 两层），再跑重定位 + 冷启动 | 3.4 GB 下载 |
| **手上有离线 zip** | 解压 `pico_emulator_<版本>_win.zip` 覆盖 `docs/emulator/pico-sdk/`，再跑重定位 + 冷启动 | 无下载 |
| **AVD 坏了 / 想换干净数据** | 备份后删 `docs/emulator/avd/Pico.avd/userdata-qemu.img.qcow2`，热启动会自动重建空数据盘 → **app 需重装** | 12.8 GB → 只剩系统盘 |

更新后必做（三条，缺一条就可能白排查半天）：

1. `powershell -File tools/emulator/relocate-avd-paths.ps1`
2. `powershell -File tools/emulator/restart-clean.ps1`（**冷启动**，不加载旧快照）
3. 核对版本：`docs/emulator/pico-sdk/emulator/source.properties` 的
   `Pkg.Revision=6.2.1` / `Pkg.BuildId=2611101711`；
   跨 6.1 → 6.2 时**官方要求插件与 BOM 一起升**（KB §1.1：BOM 6.2.6 要插件 6.2.2，还没上市场）

> **2026-11-14 实测（已完成一次升级）**：模拟器已从 6.1.0 升到 **6.2.1 (build 2611101711)**，
> 旧树整棵保留在 `docs/emulator/pico-sdk-6.1.0/`（回滚只需两个改名 + 恢复三个 qcow2 覆盖层）。
> 已知结果，照抄即可避免踩坑：
>
> - **下载包结构与旧版不同**：包根部直接是 `emulator.exe`，`platform-tools` / `platforms` 藏在
>   `system-images/` 下。必须重排成 `pico-sdk/emulator/`、`pico-sdk/platform-tools/`、
>   `pico-sdk/platforms/`、`pico-sdk/system-images/system-images/`，否则脚本与 AVD 路径全对不上。
> - **旧 userdata 会被重置**：升级后 `pm path com.spacetraveler` 为空，app 与空间布局都要重来
>   （`adb install -r app/build/outputs/apk/debug/app-debug.apk`）。
> - **升级前先备份** `Pico.avd` 的 `system.img.qcow2` / `vendor.img.qcow2` / `cache.img.qcow2`
>   （本次改名为 `*.bak-6.1.0`）。它们是覆盖层，backing 指向旧 `system.img`。
> - **插件 6.1.1 / BOM 6.1.9 没动，旧包在 6.2 模拟器上向后兼容能跑**（点图标 40 s 稳定、
>   截图有画面）。但这只说明"没坏"，**不代表能用 6.2 的新 API**。
> - 引导速度：`6.2.1` 冷启约 25 s 到 `boot_completed=1`；控制台日志里仍会打印
>   `SNAPSHOT_LOAD_SUCCESS`，**不代表真加载了快照**（`-no-snapshot-load` 生效，
>   只不过新版把它记成"无快照可载"）——判据只看 `getprop sys.boot_completed`。
>
> **下载通道**：`pico-cli emulator install --yes` 会把下载转手给内置的 `primer-cli`，
> 外层只打印 `stage=resolving, percent=0`，看起来像卡死；直接调 primer 才看得到真实进度：
>
> ```powershell
> java -jar "<cli>\vendor\primer-cli\primer-cli-all.jar" tools install `
>   --artifact=emulator --source=cn --location=<目录> --latest --accept-license --download-details
> ```
>
> 实际下到的是 **6.2.1 / 7.29 GB**（`emulator.exe -version` 已验证）。
> **不要用单次 `curl` 测速去判断可行性**（本机单连 45 KB/s，多线程分块仍能下完）。
> 另外 `pico-cli` **不认仓库内的便携副本**（`emulator doctor` 的 `picoBundles` 为空），
> 它只会往 `--location` 装第二份；升级后要把新树覆盖回 `docs/emulator/pico-sdk/`，再跑重定位 + 冷启动。
> **跨 6.1 → 6.2 前先确认插件与 BOM 是否配套**（见本节 KB §1.1）。
>
> **AVD 内存**：`docs/emulator/avd/Pico.avd/config.ini` 的 `hw.ramSize` 已于 2026-11-14 从 4096
> 改为 **16384**（原值备份 `config.ini.bak-ram4096`）。4 GB 会因 RAM + zram swap 双满导致
> 「点 app 图标打不开」（KB C52、[BUG-0005](../bugs/BUG-0005-lowmemory-crash.md)）。
> 写这个 ini 必须**无 BOM**。

---

## 6. 逐子工程构建说明

仓库里是一个主工程 + 5 个**独立**的 JVM 预研工程。它们各自有 `settings.gradle.kts`，
共用根目录的 Gradle wrapper（用 `-p <目录>` 指定）。

### 6.0 通用前置（所有 Gradle 工程都要）

```powershell
$repo = (Get-Location).Path                       # 在仓库根执行
$env:JAVA_HOME = "<Android Studio>\jbr"           # JBR 21，不是 17
$env:ANDROID_HOME = "<Android SDK 路径>"           # 只有 :app 和 tools 需要
```

> 不要设 `ANDROID_HOME=docs/emulator/pico-sdk`（那里只有 android-34，会误报缺 Platform 35）。

### 6.1 主工程 `:app`（Android / PICO Spatial）

| 项 | 值 |
| --- | --- |
| SDK BOM | **6.1.9**（`gradle/libs.versions.toml`） |
| compileSdk / minSdk / targetSdk | 35 / 35 / 35 |
| 依赖仓库 | 需要 `https://artifact.bytedance.com/repository/Volcengine` |
| 构建用的 SDK | `<Android SDK>`（Platform 35），写在 `local.properties` |
| 模拟器 | **不参与构建**，只在装包/运行时用 |

```powershell
.\gradlew.bat :app:assembleDebug            # 产物 app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat :app:testDebugUnitTest        # 单元测试（当前基线：150 套 / 1461 例 / 0 失败）
.\gradlew.bat :app:installDebug             # 装到已启动的模拟器（需 adb 可达）

# 手动装包（adb 用仓库内那份）
& "$repo\docs\emulator\pico-sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

### 6.2 五个预研工程（纯 JVM，**不需要** Android SDK / 模拟器）

> **2026-11-12 起**：五个工程**不在本仓库内**，已移到 `E:\pico\labs\<工程名>`，各自是独立的
> git 仓库、各自带 `gradlew`（wrapper 8.10.2）。这样做的原因是 Cursor 按工作区路径前缀归并
> 会话：工程在父目录下会被并入父项目侧栏。父项目对它们是"只读参考"，反之亦然——
> 两边**没有** module 依赖，删掉任一工程不影响另一边构建。

| 目录（`E:\pico\labs\` 下） | 做什么 | 入口 |
| --- | --- | --- |
| `pre_dev_tech_probe` | 只读分析父项目源码 / 索引 / 运行日志，产出文本报告 | `com.spacetraveler.predev.techprobe.MainKt` |
| `pre_dev_celestial_lab` | 天体外观与地表世界，离屏 CPU 渲染（确定性静帧） | `...predev.celestial.MainKt` |
| `pre_dev_navigator_voice` | 导航员语音：语音 → 本地小模型 + 宇宙上下文 → 反馈 | `...predev.navigator.MainKt` |
| `pre_dev_audio_synthesis` | 程序化 / 离线 / 确定性音效合成（产出 WAV） | `...predev.audio.MainKt` |
| `pre_dev_sky_lab` | 星系 / 星系团天球背景离屏渲染 | `...predev.sky.MainKt` |

统一命令（**在该工程自己的目录里执行**，全部不需要 Android SDK；`JAVA_HOME=<AS>\jbr` 或任意 JDK 21）：

```powershell
cd E:\pico\labs\pre_dev_tech_probe
.\gradlew.bat test                         # 单测
.\gradlew.bat run --args="doctor"          # 环境自检：索引 / adb / 设备 / 前台 Activity
cd E:\pico\labs\pre_dev_celestial_lab
.\gradlew.bat test
.\gradlew.bat run --args="render planet --size 256 --seed 7 --preset earthlike"
cd E:\pico\labs\pre_dev_navigator_voice
.\gradlew.bat run --args="sample"          # 写 sample\universe-context.json，可手改后再 --file
cd E:\pico\labs\pre_dev_audio_synthesis
.\gradlew.bat run --args="list"            # 列出全部音效 / 黑洞档案
cd E:\pico\labs\pre_dev_sky_lab
.\gradlew.bat run --args="render galaxy --width 256 --seed 7"
```

> 上一版这里写的是 `--args="..."`（占位符），照抄会跑不起来。上面的参数取自各工程 `README.md`，
> 也在第二台机器上实跑过（见 §4.3）。

各工程 `README.md` 里有该工程自己的参数说明与交付物路径（多数落到 `out/`）。
共同点：Kotlin 2.0.0 + JVM 工具链 **21**，首次构建要联网拉 kotlin/junit 依赖。

### 6.3 `tools/`（Python 3 + PowerShell）

| 工具 | 依赖 | 用途 |
| --- | --- | --- |
| `tools/index/build_index.py` | Python 3 标准库 | 生成 / 校验代码索引（`--check` 是收尾门槛） |
| `tools/emulator/restart-clean.ps1` | 仓库内模拟器 | 冷启动清渲染池 |
| `tools/emulator/relocate-avd-paths.ps1` | 仓库内模拟器 | 换机后重写 AVD 绝对路径 |
| `tools/emulator/shot.py`、`capture-burst.ps1` | Python 3 / adb | 截图取证 |
| `tools/debug/send-command.ps1` | adb forward | 走调试通道发指令（`res`、`planet 80`…） |
| `tools/tripo3d/` | Python + **Tripo API key（额度为 0）** | 生成静态 GLB，**默认不用**（见 `asset-sourcing.mdc`） |

```powershell
python tools/index/build_index.py --check     # 退出码 0 才算索引一致
python tools/emulator/shot.py --help
.\tools\debug\send-command.ps1 "res"
```

### 6.4 `docs/`（知识库 + 官方语料，无构建）

- 知识库：`docs/knowledge-base/`（Markdown，读就完了；改它就是"回写知识库"）
- 官方语料：`docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/`

`pico-cli` 只认 `%LOCALAPPDATA%\PICO\sdk`，所以要在**新机器**上做一次目录联接：

```powershell
cmd /c rmdir "$env:LOCALAPPDATA\PICO\sdk"          # 存在才需要，删的是联接不是内容
cmd /c mklink /J "$env:LOCALAPPDATA\PICO\sdk" "<仓库根>\docs\pico-cli-corpus\pico-sdk"
Test-Path "$env:LOCALAPPDATA\PICO\sdk\6.1\agent-vault\spatial\experience\index.md"   # True
```

---

## 7. 验收清单（搬完必须逐条过）

| # | 检查 | 判据 |
| --- | --- | --- |
| 1 | 大目录没进 git | `git check-ignore -v docs/emulator/avd docs/emulator/pico-sdk docs/pico-cli-corpus/pico-sdk` 三行都有输出 |
| 2 | 模拟器文件完整 | `docs/emulator/pico-sdk` 274 文件 / 7.30 GB；`docs/emulator/avd` ≈ 12.53 GB（**从传输包解出来是 10.84 GB / 29 文件**：包里排除了 `snapshots/` 与锁文件，属正常，不是缺文件） |
| 3 | 模拟器能起 | `restart-clean.ps1` 打印 `完成：空间渲染资源池已随冷启动清零。` |
| 4 | 设备在线 | `<adb> devices` → `emulator-5554	device`；`getprop sys.boot_completed` → `1` |
| 5 | app 还在 AVD 里（走副本的话） | `<adb> shell pm path com.spacetraveler` 有输出 |
| 6 | app 能跑 | `am start` 后 logcat 出现 `OPENING: 太阳系 · 轨道外侧 船位=...`，进程不退出 |
| 7 | 构建通过 | `.\gradlew.bat :app:assembleDebug` 成功 |
| 8 | 单测通过 | `.\gradlew.bat :app:testDebugUnitTest` 0 失败（基线见最近一份交接文档） |
| 9 | 索引一致 | `python tools/index/build_index.py --check` 退出码 0 |
| 10 | 知识库可读 | `docs/knowledge-base/pico-emulator/05-observed-limits.md` 打得开，`C30` 等编号在 |
| 11 | 官方语料可搜 | `rg -l "WindowContainer" docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/documentation` 有结果 |

---

## 8. 故障排查

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `Unknown AVD name [Pico]` | 没设 `ANDROID_AVD_HOME`，或 `Pico.ini` 的 `path=` 还是旧机器路径 | 跑 `relocate-avd-paths.ps1`；用 `restart-clean.ps1`（自己设三个环境变量） |
| 启动报找不到 kernel / system.img | `hardware-qemu.ini` 里 `kernel.path` 是旧路径 | 同上；或删 `hardware-qemu.ini` 让它按 `config.ini` 重新生成 |
| app 起来 12–24 s 就被杀，日志 `Kill self because of LowMemory.` | 旧快照里的内存状态坏了，或**宿主内存不足** | 冷启动（不加载快照）；宿主 16 GB 时先关 IDE / 浏览器（见 KB §4） |
| **点 app 图标打不开 / 点了没反应**，`pidof` 几秒后就没了，crash 日志为空 | 模拟器内 RAM + swap 双满（4 GB AVD），LMK 在杀 `com.picoxr.launcher`，空间启动链断在容器创建 | 把 AVD `hw.ramSize` 提到 16384（KB **C52**）；`am start -n <pkg>/.platform.LaunchActivity` 能绕过启动链但不代表环境健康 |
| `adb devices` 空 | 新机器 PATH 没有 adb，或 adb server 是旧版本 | 用仓库内 `docs/emulator/pico-sdk/platform-tools/adb.exe` |
| 脚本报 `Unexpected token` 且中文乱码 | `.ps1` 存成了 **UTF-8 无 BOM**，PowerShell 5.1 按 ANSI 读 | 存回 UTF-8 **带 BOM**（本仓库脚本都是带 BOM 的） |
| `restart-clean.ps1` 跑完不退出 | 旧版本没重定向 qemu 的 stdout（2026-11-10 已修） | 用当前版本；或手动 `Stop-Process` 掉 qs 外壳 |
| `gradlew` 报 `local.properties` 缺 sdk.dir | clone 后该文件不存在（gitignore） | 按 §4 第 7 步写 |
| 构建报找不到 `com.pico.spatial` | 少了 Volcengine 仓库，或 BOM 版本写错 | 检查 `settings.gradle.kts` 与 `libs.versions.toml`（不要猜版本号） |
| `gradlew` 报 `Downloading https://services.gradle.org/... failed: timeout` | JVM 连不上 services.gradle.org（**同一台机器 `curl` 却能通**） | 按 §4.1 第 4 条手工灌 wrapper 缓存；或用镜像 zip 解出的 `gradle-8.10.2\bin\gradle.bat` |
| AS 便携版 `plugins\` 里看不到 PICO Spatial | 只解了 AS，插件没装（插件不会随 AS 带） | 解压插件 zip 到 `<AS>\plugins\PICOSpatial`，**加 `--strip-components=1`**（见 §4.1 第 2 条） |
| 冷启动报 `Could not open backing file: ... 系统找不到指定的路径` | `system.img.qcow2` / `vendor.img.qcow2` 的**头里**写着源机器的 `...\pico-sdk\...`（旧版重定位只改 ini/txt） | 跑当前版 `relocate-avd-paths.ps1`（已含 qcow2 rebase）；判据见 [BUG-0061](../bugs/BUG-0061-avd-qcow2-backing-old-sdk-path.md) |
| AS 首启停在上一步、点不完向导（或想无人值守） | Setup Wizard 在没有 SDK 配置时必现 | `<AS>\bin\idea.properties` 追加 `disable.android.first.run=true`（ASCII）；重启后是 `Welcome to Android Studio`（§4.2） |
| `installDebug` 报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE ... signatures do not match` | 模拟器里那份是**旧机器 debug keystore** 签的；`~/.android/debug.keystore` 随机器走，换机后签名必然不同 | `adb uninstall com.spacetraveler` 再装（会丢应用数据：舷窗布局 / 设置）。想避免：把 `debug.keystore` 一起搬（本仓库未包含） |
| AS 里同步时又去下 Gradle / 报 `Downloading ... timeout` | `GRADLE_USER_HOME` 只在某个 shell 里设过，从图标启动读不到 | 设**用户级**环境变量 `GRADLE_USER_HOME`；判据 `Test-Path ~\.gradle` 为 False（§4.2） |
| 找不到 AS 的配置 / 日志目录 | 目录名带**完整**版本号 | `%APPDATA%\Google\AndroidStudio2025.1.4`、`%LOCALAPPDATA%\Google\AndroidStudio2025.1.4\log` |
| `git` 报 `detected dubious ownership` | 共享 / 别的机器账户建的目录，SID 不同 | `git config --global --add safe.directory <repo 或 bare 的路径>` |
| `git clone` 裸库时提示 `remote HEAD refers to nonexistent ref` | 裸库 `HEAD` 还是默认 `master`，实际分支是别的名字 | `git -C <bare> symbolic-ref HEAD refs/heads/<真实分支>`（§4.4） |
| `git log` 提交主题开头多一个怪字符 | 用 `Out-File -Encoding utf8` 写的提交信息带 BOM | 改用 `[IO.File]::WriteAllText(..., UTF8Encoding($false))`（§4.4） |
| 模拟器已起、脚本也打印完成行，但**命令不返回**（只在接管道 / 重定向时） | adb `fork-server` 守护进程继承了调用方的写句柄而长命不退（[BUG-0062](../bugs/BUG-0062-restart-clean-hangs-when-output-piped.md)，2026-12-05 已修复） | 已不再需要"别接管道"：`restart-clean.ps1` 经独立启动器拉起 adb server 与模拟器，接管道可正常返回。新写脚本仍遵守同一规则——**会活过脚本的进程一律用 `Start-DetachedProcess`（`tools/emulator/DetachedLaunch.ps1`）起** |
| 首次构建卡在下载 | 新机器无网 | 把旧机器 `E:\AndroidDev\gradle-home` 拷到新机器，设 `GRADLE_USER_HOME` |

---

## 9. 打包成 zip 走网络传（本机已做过一次）

适用于**没有移动硬盘、只能靠网盘 / 内网传输**的情况。2026-11-10 实际打过一版，
下面是可以照抄的做法与踩到的坑。

### 9.1 产物

| 项 | 值 |
| --- | --- |
| 文件 | `E:\st-transfer\SpaceTraveler-2026-11-10.zip` |
| 包体积 | **12.58 GB**（解压后 18.59 GB / 3 318 条目） |
| 校验 | 同目录 `SpaceTraveler-2026-11-10.zip.sha256.txt`（SHA256 见文件内） |
| 压缩率 | **整体降到 67.7%**（18.59 → 12.58 GB），但各文件极不均：`system.img` 压到 **48.3%**（省 3.36 GB）、`userdata-qemu.img.qcow2` 只到 **88.3%**（省 1.15 GB，里面大部分是 zstd 压缩簇）、`system.img.qcow2` 到 7.4%（0.84 GB，基本全是压缩簇）、`cache.img` 到 0.4%。所以别指望 19 GB 变成 8 GB |

> 为什么包比 §2 的 19.9 GB 小：包里**排除了 AVD 快照**（`Pico.avd/snapshots/`，1.7 GB）。
> 我们一律冷启动，快照既用不到、又可能带坏状态（见 §8 第 3 行）。

### 9.2 打包命令（PowerShell，Windows 自带 `tar.exe`，不需要装 7-Zip）

```powershell
# 先停模拟器！否则 userdata-qemu.img.qcow2 正在被 guest 写，打出来是"撕裂"镜像
& "docs\emulator\pico-sdk\platform-tools\adb.exe" emu kill
Get-Process qemu-system-x86_64 -ErrorAction SilentlyContinue | Stop-Process -Force

$out = "E:\st-transfer\SpaceTraveler-2026-11-10.zip"
$excl = @(
  "SpaceTraveler/.git","SpaceTraveler/.tmp","SpaceTraveler/.tmp-sdk","SpaceTraveler/.tmp-sdk-core",
  "SpaceTraveler/.tmp-shots","SpaceTraveler/.gradle","SpaceTraveler/.kotlin","SpaceTraveler/build",
  "SpaceTraveler/build-log.txt","SpaceTraveler/.logs-ptr*","SpaceTraveler/.tmp-deps.txt","SpaceTraveler/.tmp-applog.txt",
  "*/.gradle","*/.kotlin","*/build","*/out","*/__pycache__",
  "SpaceTraveler/docs/example","SpaceTraveler/REASource","SpaceTraveler/local.properties",
  "SpaceTraveler/tools/tripo3d/.env",
  "SpaceTraveler/docs/emulator/avd/Pico.avd/snapshots",
  "SpaceTraveler/docs/emulator/avd/Pico.avd/multiinstance.lock",
  "SpaceTraveler/docs/emulator/avd/Pico.avd/hardware-qemu.ini.lock"
)
$args = @("-a","-c","-f",$out,"--options=zip:compression-level=1") +
        ($excl | ForEach-Object { "--exclude=$_" }) + @("-C","E:\\","SpaceTraveler")
Start-Process tar.exe -ArgumentList $args -NoNewWindow -Wait
```

`--options=zip:compression-level=1` 不是为了省时间好看：默认级别在 18 GB 已压缩数据上
只有 ~8 MB/s（白烧 40 分钟），level 1 约 40 MB/s，体积只差 2–3%。

### 9.3 必须排除的四类（漏一类就出事）

| 类别 | 具体 | 为什么 |
| --- | --- | --- |
| EULA 禁止再分发 | `docs/example/`（SpaceEngine 副本）、`REASource/` | 见 `algorithm-provenance.mdc` |
| 密钥 | `tools/tripo3d/.env` | 真实 API key；`.env.example` 是模板，可以带 |
| 机器特定 | `local.properties` | 写的是本机 SDK 路径，到新机器一定是错的（按 §4 第 7 步重写） |
| 产物与垃圾 | `build/`、`out/`、`.gradle/`、`.kotlin/`、`.tmp*/`、`.logs-ptr*.txt`、`__pycache__/` | 可再生；其中 `.logs-ptr3.txt` 一个就 1.3 GB 的 logcat 转储 |

**注意** `--exclude=*/build` 这类模式里 `*` 会跨 `/` 匹配，所以 `*/build` 能盖住
`pre_dev_sky_lab/build`、`app/build` 等所有层级；但**子工程各自的 `.gradle/`、`.kotlin/`
必须单独排**（`*/.gradle`），只排根目录那个不够。

### 9.4 收包必须机器校验，不能看大小

```powershell
python tools\env\verify-transfer-zip.py E:\st-transfer\SpaceTraveler-2026-11-10.zip
```

脚本判三件事，任何一条不过就退出码 1：禁止项是否混入、19 个必备条目是否齐全、
四个大文件的 **CRC32** 是否与源文件一致（zip 中央目录里存着 CRC，直接比）。

然后**再解一份到别的路径当新机器跑**（这一步才证明包能用，而不是"能解开"）：

```powershell
mkdir E:\st-verify
tar.exe -x -f E:\st-transfer\SpaceTraveler-2026-11-10.zip -C E:\st-verify   # 约 1 分钟
cd E:\st-verify\SpaceTraveler
powershell -File tools\emulator\relocate-avd-paths.ps1
powershell -File tools\emulator\restart-clean.ps1
```

2026-11-10 实测结果：重定位改 **6 个文件 / 14 行**（含 2 个 qcow2 头，见 §4.1 与 BUG-0061）；
冷启动后 `sys.boot_completed=1`、`pm path com.spacetraveler` 有输出、app 起来后星图正常渲染（截图存 `E:\st-transfer\verify-shot.png`）。

### 9.5 到新机器上解包

```powershell
# 1) 校验完整性（必须在解压前做，坏包解到一半最难查）
certutil -hashfile SpaceTraveler-2026-11-10.zip SHA256     # 与 .sha256.txt 比

# 2) 解压（解到顶层，包内已经带 SpaceTraveler\ 这一层）
tar.exe -x -f SpaceTraveler-2026-11-10.zip -C D:\

# 3) 之后完全按 §4 第 4 步往下走
```

### 9.6 不要做

- ❌ **模拟器运行中打包**：qcow2 正在被写，包里是撕裂镜像（本次第一遍就踩了，CRC 一比对就露馅）
- ❌ 用 PowerShell 的 `Compress-Archive`：单文件 >2 GB 会失败，也不支持 zip64
- ❌ 只拿 `Get-FileHash` 比 zip 的哈希就认为包没问题 —— 哈希只证明"传输没坏"，不证明"内容对"
- ❌ 把 `docs/emulator` 拆出去另发一个包却忘了告诉对方"要合回同一层"（包内路径是 `SpaceTraveler/...`）

---

## 10. 不要做

- ❌ 把 `REASource/`、`docs/example/`、`.tmp-shots/`、`build/` 拷到新机器（无关 + 商业软件 EULA 风险）
- ❌ 在模拟器**运行中**拷贝 `docs/emulator/avd`（qcow2 正在写，拷出来是坏镜像）
- ❌ 拷完直接热启动（快照里是旧路径，且渲染池可能是满的）
- ❌ 把 `ANDROID_HOME` 指向 `docs/emulator/pico-sdk` 去构建
- ❌ 为了"省事"把 20 GB 二进制 `git add` 进去（push/clone 会不可用）
- ❌ 新机器上把旧机器的绝对路径（`E:\AndroidDev\...`）写回脚本 —— 脚本已按 `$PSScriptRoot` 解析

---

## 11. 并行开发包（2026-12-02 新增，**不含**模拟器）

本节服务的是**另一件事**：两台机器**并行改代码**，不是"整包搬机"。

| | §9 整包搬机包 | §11 并行开发包 |
| --- | --- | --- |
| 体积 | 12.58 GB（含模拟器 + AVD） | **598 MB** |
| 新机器要装什么 | 只装 AS / SDK / Gradle | **AS / SDK / Gradle / 插件 / 模拟器 / Editor 全都要装** |
| 拷过去能做什么 | 直接冷启动开机 | 立刻能构建、能跑单测、能查平台事实；**模拟器要自己装** |
| 生成方式 | `tar.exe`（§9.2） | `python tools/env/build_devpack.py` |
| 说明文档 | 手写 | **包内 `DEVPACK-README.md`（含"新电脑环境构建提示词"，可直接粘给 AI）** |

### 11.1 怎么打、怎么验

```powershell
python tools/env/build_devpack.py                        # 输出到 <仓库父目录>\_devpack\
python tools/env/build_devpack.py --no-git               # 不带 .git（约 340 MB）
python tools/env/build_devpack.py --dry-run              # 只看清单与体积

python tools/env/verify_devpack.py <zip> --repo .        # 四类断言 + 与源抽样比对
```

`verify_devpack.py` 判四件事，任一不过退出码 1：禁止项没混入、必备条目齐全、
CRC 正常（`testzip()` 逐条目校验）、`.agents/skills` 与 `.cursor/skills` 逐字节一致。

### 11.2 清单口径（为什么不是 `git ls-files`）

仓库里有大量**未跟踪但在用**的新文件（望远镜 / 传送门就是这么长出来的），`git ls-files` 会漏；
全目录扫描又会把 `.tmp-shots`（17.4 GB）之类的取证垃圾带进去。所以是
**顶层白名单 + 前缀排除**，规则写在 `tools/env/build_devpack.py` 的常量里，逐条带理由：

- 带：`app/`、`editor-asset/`、`gradle/`、`tools/`、`docs/`（去掉模拟器树）、`.cursor/`、`.agents/`、`.codex/`、根构建文件、`.git`
- 不带：`docs/emulator/pico-sdk*`、`docs/emulator/avd`、`docs/example`、`REASource`、
  `docs/pico-cli-corpus/pico-sdk/6.2`（**目录联接**，实测 9.87 GB）、`local.properties`、
  `tools/tripo3d/.env`、所有 `build/ out/ .tmp* tmp* artifacts saved`
- `.agents/skills` 在源仓库里是 `.cursor/skills` 的**旧副本**（2026-12-02 核对：
  `emulator-screenshot` 6548 B vs 17893 B、`model-generation` 54314 B vs 61459 B）。
  打包时**在 zip 内**用 `.cursor/` 覆盖同步，不改工作区 —— 只认 `.agents` 的客户端才不会读到过期步骤。

### 11.3 MAX_PATH 坑（2026-12-02 踩到）

官方语料里有 200+ 字符的文件名。第一版包内前缀写成
`SpaceTraveler-devpack-YYYY-MM-DD/SpaceTraveler/`（43 字符），解压后**最长绝对路径 279**，
超过 Windows 默认 `MAX_PATH = 260`：`tar` 能解，但 PowerShell 的 `Remove-Item` / 资源管理器
删不掉、解不全。改成包内只有 `SpaceTraveler/`（13 字符）后**最长 242**，`tar` 解压 0 缺失、
PowerShell 也能正常删除。

因此：**包内不再有日期目录**，`DEVPACK-README.md` / `DEVPACK-MANIFEST.txt` 放在
`SpaceTraveler/` 根下与 `README.md` 并列。解压仍建议解到一级短目录（`D:\`）。

### 11.4 2026-12-02 实测记录

| 项 | 值 |
| --- | --- |
| 产物 | `E:\pico\_devpack\SpaceTraveler-devpack-2026-12-02.zip` + `.sha256.txt` |
| 体积 | **598.4 MB**（未压缩 796.4 MB / 7,089 文件，压缩率 75.1%） |
| 组成 | `.git` 258 MB · 项目文档 257 MB（其中 `docs/resources` 139 MB） · 官方语料 187 MB · 源码与资产 84 MB · 工具 9 MB · 知识库 0.5 MB · skill/rule 0.2 MB |
| 校验 | `verify_devpack.py --repo .` → **退出码 0** |
| 解压 | `tar.exe -x -f ... -C E:\pico\_devpack\v2` → 退出码 0、**缺失 0**、最长绝对路径 **242** |
| 独立构建 | 解压副本 + 只补 `local.properties`：`:app:assembleDebug` + `:app:testDebugUnitTest` **BUILD SUCCESSFUL in 2m 16s**、61 任务、APK **94,870,908 B（约 90.5 MB）**（两次独立构建差 68 B，属签名/时间戳噪声） |
| 独立单测 | 同上副本：**4879 例 / 0 失败 / 1 跳过 / 520 套**（与源仓库基线一致） || **没验证的** | 模拟器"从零安装"链路（包内步骤 5–7）。本机只有"两份 `emulator.exe` 都在、便携副本能冷启"这一层证据 |

### 11.5 并行开发对账

包里带 `.git`，但它的 `save` 远端指向旧机器网络盘 `F:/gitsave/.git_SpaceTraveler`，新机器上必然不可用：

```powershell
git remote remove save                      # 或改成一个两边都能访问的裸库
git add -A; git commit -m "基线：开发包到货"  # 两台机器各打一次，才有共同祖先
```

之后二选一对账：共享裸库互加 remote，或 `git format-patch` / `git bundle` 交换。
按**包 / 功能面**切分工（一台改 `telescope/`、另一台改 `portal/`）比按文件切省冲突。

### 11.6 不要做

- ❌ 把 §11 的包当成 §9 的整包搬机包（它**没有**模拟器，装不了机）
- ❌ 在包里放 `local.properties` / `.env`（前者到新机器必然错，后者是密钥）
- ❌ 用 `Compress-Archive` 打（不支持 zip64，且长路径不保证）
- ❌ 只手改包内 `DEVPACK-MANIFEST.txt` 而不重打（下次生成就没了）
- ❌ 在 `docs/pico-cli-corpus/pico-sdk/6.2` 存在联接时"顺手全拷"（会变成 10 GB 的假副本）
