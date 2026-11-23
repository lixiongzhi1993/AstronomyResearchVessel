# 模拟器副本（随仓库携带）

- 建立时间：**2026-11-10**
- 目的：整个项目拷到另一台电脑就能直接开机调试，**不需要登录 PICO、不需要重下 3.4 GB 安装包**
- 来源机：Windows 11 26200 / 16 GB，仓库在 `E:\SpaceTraveler`

---

## 1. 这里有什么

| 目录 | 体积 | 文件数 | 是什么 | 入库 |
| --- | --- | --- | --- | --- |
| `pico-sdk/` | **7.30 GB** | 276 | PICO Emulator **6.2.1（build 2611101711）** + 系统镜像 + platform-tools（**2026-11-14 从 6.1.0 升级**；旧版保留在 `pico-sdk-6.1.0/`） | ❌ gitignore |
| `avd/` | 12.53 GB | 37 | AVD `Pico`（`Pico.ini` + `Pico.avd/`）；**`hw.ramSize=16384`（16 GB，2026-11-14 起）**，原值 4096 备份为 `Pico.avd/config.ini.bak-ram4096` | ❌ gitignore |
| `pico-sdk-6.1.0/` | 7.30 GB | 276 | **旧版模拟器整树备份**（回滚用：删/改名 `pico-sdk` 后把它改回来即可） | ❌ gitignore |
| `installers/` | — | — | （可选）离线安装包 `pico_emulator_6.1.0_win.zip`，本次**没有**带 | ❌ gitignore |

`pico-sdk/` 的布局与官方 SDK 目录一致，可以直接当 `ANDROID_SDK_ROOT` 用：

```
pico-sdk/
├── emulator/            emulator.exe / qemu/ / lib64/ …（0.63 GB）
├── system-images/       系统镜像（6.65 GB，config.ini 里是相对路径）
├── platform-tools/      adb.exe（0.02 GB）
└── platforms/           只有 android-34，**不要**用它当构建用的 Android SDK
```

> **两份 SDK 不要混**：构建用的 Android SDK（Platform 35 / Sources 35）**没有**随仓库携带。
> `ANDROID_HOME` 指向 `pico-sdk` 会让 `pico-cli doctor` 之类工具误报"缺 Platform 35"（KB §1.3）。

`avd/` 里的绝对路径（`Pico.ini` 的 `path=`、`hardware-qemu.ini` 的 `kernel.path`，
以及 **`system/vendor.img.qcow2` 头里的 backing file**）已由
[`tools/emulator/relocate-avd-paths.ps1`](../../tools/emulator/relocate-avd-paths.ps1) 重写为
**本机当前位置**；换机器 / 换盘后再跑一次即可（qcow2 那段是 2026-11-10 补的，见
[BUG-0061](../bugs/BUG-0061-avd-qcow2-backing-old-sdk-path.md)）。

---

## 2. 怎么用（两条命令）

> **内存**：AVD 现在是 **16 GB**（`Pico.avd/config.ini` 的 `hw.ramSize=16384`）。
> 4096 会让模拟器 RAM + zram swap 双满，表现为"点 app 图标打不开"（KB C52）。
> 改这个值**必须无 BOM 写回**（PowerShell 的 `Set-Content -Encoding UTF8` 会写 BOM）。
> `restart-clean.ps1` 不用加 `-memory`，emulator 自己读 `config.ini`。

```powershell
# ① 换过机器 / 换过盘 / 改过文件夹名之后跑一次（幂等）
powershell -File tools/emulator/relocate-avd-paths.ps1

# ② 冷启动（脚本自己设 ANDROID_AVD_HOME / ANDROID_SDK_ROOT / ANDROID_HOME）
powershell -File tools/emulator/restart-clean.ps1
```

手动等价写法（`$repo` = 仓库根）：

```powershell
$repo = (Get-Location).Path
$env:ANDROID_AVD_HOME = "$repo\docs\emulator\avd"
$env:ANDROID_SDK_ROOT = "$repo\docs\emulator\pico-sdk"
$env:ANDROID_HOME     = "$repo\docs\emulator\pico-sdk"
& "$repo\docs\emulator\pico-sdk\emulator\emulator.exe" -avd Pico -gpu angle_indirect -allow-host-audio -writable-system
```

`adb` 用仓库内那份（新机器 PATH 上通常没有）：

```powershell
& "$repo\docs\emulator\pico-sdk\platform-tools\adb.exe" devices
```

---

## 3. 为什么连 AVD 一起带

| 好处 | 代价 |
| --- | --- |
| 新机改完路径就能直接开机调试 | 12.53 GB |
| 系统里已有的设置（分辨率 2064×2208、`hw.ramSize=16384`、按键映射）原样保留 | 快照可能带旧状态 → **一律冷启动**（`-no-snapshot-load`） |
| 不用走官方插件 Device Manager 的建 AVD 流程（那几步要 GUI） | 换机后必须跑一次重定位脚本 |

> **2026-11-14 起 userdata 里不再预装 app**：升级到 6.2.1 时系统镜像换代，旧 userdata 被重置
> （升级后 `pm path com.spacetraveler` 为空）。装包只要一条：
> `adb install -r app/build/outputs/apk/debug/app-debug.apk`。

实测（2026-11-10，本机从新路径冷启动）：`adb devices` → `emulator-5554 device`、
`sys.boot_completed=1`、`pm path com.spacetraveler` 有输出、
应用日志 `OPENING: 太阳系 · 轨道外侧 船位=(0.000000, 70.000000, -70.000000)AU`。

实测（2026-11-14，6.2.1）：`ro.build.version.release=16`、`ro.build.display.id=6.2.0`、
`ro.build.version.sdk=36`、`MemTotal 16,376,352 kB`；装 `versionName=6.1.9` 的包后点图标，
进程 40 s 仍在、前台是 `LaunchActivity`、截图 2064×2208 均值 104.3 / 方差 4280（有画面）。

---

## 4. 怎么更新模拟器

三条路，按"要不要重下"排序：

| 场景 | 做法 | 代价 |
| --- | --- | --- |
| 只想更新**官方 CLI 语料**（不是模拟器） | `pico-cli knowledge pull`（已全局装 0.7.0），见 [`../pico-cli-corpus/README.md`](../pico-cli-corpus/README.md) | 几百 MB 下载 |
| 用 CLI 下模拟器（**本机实测可行**） | `pico-cli emulator install --yes` 只打印 `resolving` 像卡死，真实进度看 primer：`java -jar <cli>\vendor\primer-cli\primer-cli-all.jar tools install --artifact=emulator --source=cn --location=<目录> --latest --accept-license --download-details` | 约 7.3 GB；**包是"根目录即 emulator"结构，必须重排**（见下） |
| PICO 插件提示有新模拟器 | IDE 里 `Settings → Languages & Frameworks → PICO Spatial Tools` 勾选 PICO Emulator → Apply。**装到的地方是 IDE 配置的 SDK 目录**，装完把新树整体覆盖到 `docs/emulator/pico-sdk/`，再跑一次重定位脚本 | 3.4 GB 下载 |
| 手上只有离线 zip | 解压 `pico_emulator_<版本>_win.zip` 覆盖 `docs/emulator/pico-sdk/`（保持 `emulator/` + `system-images/` 两层结构），再跑重定位脚本 | 无下载 |

**新版包的结构与旧版不同，必须先重排**（2026-11-14 实测）：

```
下载来的 <bundle>/            ← 里面直接是 emulator.exe / qemu / lib64 / source.properties
├── system-images/
│   ├── platform-tools  ┐
│   ├── platforms       ├ 要提到根
│   └── system-images   ┘ （这一层留在 system-images 下）

重排成 →
docs/emulator/pico-sdk/
├── emulator/          ← emulator.exe + qemu + lib64 + resources + source.properties …
├── platform-tools/
├── platforms/
└── system-images/system-images/system.img
```

**不重排**的话 `restart-clean.ps1` 找不到 `pico-sdk\emulator\emulator.exe`，
AVD 的 `kernel.path` / qcow2 backing 也全部对不上。

**跨大版本升级（如 6.1 → 6.2）额外的两步**（2026-11-14 实测）：

1. **先把 `Pico.avd` 里的 `system.img.qcow2` / `vendor.img.qcow2` / `cache.img.qcow2` 改名备份**。
   它们是覆盖层，backing file 指向旧的 `system.img`；换了镜像后不备份也可能能起，
   但一旦起不来就分不清是"覆盖层不一致"还是"新版不兼容"。
2. **预期 userdata 会被重置**（本次实测：升级后 `pm path com.spacetraveler` 为空），
   所以要留一份 `app-debug.apk` 在手边。

**更新后必做**：

1. `powershell -File tools/emulator/relocate-avd-paths.ps1`
2. `powershell -File tools/emulator/restart-clean.ps1`（冷启动，避开旧快照）
3. 核对版本：`Get-Content docs/emulator/pico-sdk/emulator/source.properties` 里的
   `Pkg.Revision` / `Pkg.BuildId`，与 `docs/knowledge-base/pico-emulator/02-environment.md` §1 对齐
4. 若版本跨了 6.1 → 6.2：**官方要求插件与 SDK BOM 一起升**（KB §1.1）。本机实测
   **BOM 6.1.9 + 插件 6.1.1 的 app 在 6.2.1 模拟器（Android 16 / PICO 6.2.0）上能装能跑**，
   但这是"向后兼容没坏"，不等于能用 6.2 的新 API。

**回滚**（本机保留了整棵旧树）：删或改名 `pico-sdk`，把 `pico-sdk-6.1.0` 改回 `pico-sdk`，
再把 `Pico.avd` 里三个 `.bak-6.1.0` 覆盖层改回原名，跑一次重定位 + 冷启动。

---

## 5. 不要做

- ❌ 把 `pico-sdk/` 或 `avd/` 提交进 git（19.9 GB；`.gitignore` 已拦，判据 `git check-ignore -v docs/emulator/avd`）
- ❌ 在模拟器**运行中**拷贝 `avd/`（qcow2 正在写，拷出来是坏镜像）
- ❌ 拷完直接热启动（快照里是旧路径 + 可能已满的渲染池）→ 必须先重定位 + 冷启动
- ❌ 把 `ANDROID_HOME` 指向 `pico-sdk` 去构建（那里只有 android-34）
- ❌ 改 `config.ini` 的分辨率（PICO 侧按 2K 设计，改了布局会塌）
- ❌ 把这份副本当"可以对外分发"的东西 —— 是 PICO 官方工具，只在本机开发用
