# 飞船平板的本地 Win32 运行环境

飞船在 PICO 的平面系统窗口中承载 Android WebView。每个已安装程序都有独立的本地 HTTPS 来源。WebView 的请求由应用拦截，只有启动页、解释器和该程序私有副本的字节可读。程序通过 [RetroTick](https://github.com/lqs/retrotick/tree/41d35ce0a30252c7608f996358b6c81e513c9349) 的 x86 解释器、Win32 API 和 GDI 实现运行。运行时不需要电脑、串流服务或 Windows 系统镜像。

目前仅面向部分单文件 x86 PE32 原生程序。文件上限为 32 MiB，映像上限为 128 MiB。通过 PE 检查仅表示文件结构和架构符合入口要求。实际能否打开受指令、导入函数、窗口和文件系统实现限制。x64、ARM、.NET、依赖额外 DLL 的软件、安装服务、联网客户端和 Steam 均不在已支持范围。只导入可信来源的程序。

## 代码分工

- [runner.tsx](runner.tsx) 解析私有 EXE，用独立的 EmulatorView 启动程序。只向宿主报送就绪、最小化、关闭、失败及不兼容状态。
- [compat.ts](compat.ts) 补充 ANSI 字形度量、字符分类与虚拟键盘调用。按键只进入来宾消息队列。
- [spatial-window.ts](spatial-window.ts) 让可最大化且可变尺寸的主窗口跟随系统窗口调整客户区，保留用户手动还原。固定尺寸程序原样居中。
- [build.py](build.py) 下载或读取指定版本的源码压缩包，核验 SHA-256，只提取许可证和源码到临时目录。适配最小化、退出、文本光标及虚拟文件对话框，移除映射本机、导入文件、浏览器下载和全局调试入口。仅将实际引用的模块打入 [运行资源](../../app/src/main/assets/windows/)。
- [Android 宿主](../../app/src/main/java/com/spacetraveler/windows/) 负责存储、安装、权限、网络下载、程序验证、窗口和飞船暂停。运行时没有 Android JavaScript 对象桥。网络下载由商城执行，与来宾运行时分开。

## 复建和校验

日常 Gradle 构建直接使用随仓库保存的资源。只有更新或复核解释器时才需要 Python 3.10 以上、Node.js 和 npm。在仓库根目录执行以下命令。省略 `--check` 会更新 `runner.js` 和 `NOTICE.txt`。

```powershell
python tools/windows-runtime/build.py --check
```

离线复建需要已缓存的 npm 依赖和对应的 [源码 ZIP](https://codeload.github.com/lqs/retrotick/zip/41d35ce0a30252c7608f996358b6c81e513c9349)。依赖版本由 `package-lock.json` 固定。校验失败时先检查压缩包来源与版本。

```powershell
python tools/windows-runtime/build.py --archive ./artifacts/development-104/retrotick.zip --offline --check
```

## 运行交互测试

[smoke.cjs](smoke.cjs) 在一次性浏览器上下文中直接使用 APK 的输入资源，内存读取两个已校验的原版 ZIP。所有页面请求都被测试拦截。测试使用本机 Chromium 或 Chrome，以下示例将测试依赖放在构建目录以外。

```powershell
npm install --prefix ./artifacts/win32-test --ignore-scripts --no-audit --no-fund playwright-core@1.56.1
$env:NODE_PATH = (Resolve-Path ./artifacts/win32-test/node_modules).Path
$env:CHROMIUM = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
$env:WIN32_EVIDENCE = './artifacts/win32-test/shots'
node tools/windows-runtime/smoke.cjs
```

测试在 Excalibur 中点击 `2 ENTER 3 +` 并读取显示区的 5，再从程序菜单退出。在 Metapad 输入文字、改变窗口大小、通过 File 菜单另存为、重开窗口并读回正文，最后验证另一个安装实例看不到相同文件。这一层不覆盖 PSP 的窗口管理、手柄或眼手输入。对应环境和设备记录见[本轮报告](../../docs/testing/development-104/report.md)。

重新分发时保留 [NOTICE.txt](../../app/src/main/assets/windows/NOTICE.txt) 和两份原始压缩包内的许可说明。具体来源见 [SOURCE.md](../../app/src/main/assets/windows/SOURCE.md)。
