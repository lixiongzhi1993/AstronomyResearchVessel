# 官方知识包：安装位置、更新与检索

- 建立时间：2026-11-02
- 档位：**本机已验证**（安装、路径、文件数、Junction 均实际执行过）

---

## 1. 装在哪

| 项 | 值 |
| --- | --- |
| 实体目录 | **`E:\PicoKnowledge\pico-sdk\`** |
| 语料根 | `E:\PicoKnowledge\pico-sdk\6.1\agent-vault\spatial\` |
| 体积 | **1289 个文件 / 187.3 MB** |
| 兼容联接 | `C:\Users\MSI1\AppData\Local\PICO\sdk` → Junction → `E:\PicoKnowledge\pico-sdk` |
| CLI 环境记录 | `E:\PicoKnowledge\pico-cli-knowledge\.pico-env.json`<br>`{"agentVaultWorkspace":"6.1/agent-vault/spatial","version":"6.1","platform":"spatial"}` |

**2026-11-14 本机补充**（旧表是第一台机器的路径，这里已经不存在 `E:\PicoKnowledge`）：
`pico-cli` 0.7.0 的 `knowledge pull` 把 **agent-vault 6.2.1**（9.64 MB）装到
`%LOCALAPPDATA%\PICO\sdk\6.2\agent-vault`。6.1 语料仍在同级的 `sdk\6.1`。
仓库里的 `docs/pico-cli-corpus/` 还是 6.1 副本，没有把 6.2 正文抄进来。
6.2 相对 6.1 与本项目有关的一条：空间网格 / 平面检测新增运行时权限，见
[`../pico-emulator/05-observed-limits.md`](../pico-emulator/05-observed-limits.md) **C66**。

**为什么要有 Junction**：`pico-cli` 默认把语料写到 `%LOCALAPPDATA%\PICO\sdk`，
不听 `--projectRoot`（那只控制 `.pico-env.json` 的位置）。
把实体搬到 E 盘、再用目录联接把原路径指回去，两边都满足：
**内容在 E 盘**，`pico-cli` 仍然找得到。

> Junction 是 NTFS 目录联接，删 E 盘目录会让联接悬空。
> 真要搬走，先 `rmdir` 联接，别直接删目标。

---

## 2. 怎么更新

```powershell
# 更新到最新（会自动写到实体目录，因为联接指向 E 盘）
npx -y @picoxr/pico-cli@latest knowledge pull

# 指定版本
npx -y @picoxr/pico-cli@0.7.0 knowledge pull 6.1 --platform spatial `
  --projectRoot "E:\PicoKnowledge\pico-cli-knowledge"
```

`pull` 的可选参数：

| 参数 | 作用 |
| --- | --- |
| `[version]` | 语料版本，如 `6.1`；不填取最新 |
| `--source auto\|internal\|cn\|global` | 下载源，默认 `auto` |
| `--platform spatial` | 语料平台（另有 `unity`） |
| `--projectRoot <path>` | 只决定 `.pico-env.json` 写哪，**不决定语料落盘位置** |

更新后必做：

1. 看 `6.1\agent-vault\spatial\experience\index.md` 有没有**新条目**（带 `last_verified`）。
2. 目录变了就同步 [`04-official-experience.md`](04-official-experience.md) 的分类计数。
3. 版本升级到 6.2 时，[`00-index.md`](00-index.md) §3 的版本表要改。

---

## 3. 目录结构与怎么用

```
agent-vault/spatial/
├── documentation/        544 篇文档（Markdown，英文文件名，正文有中文版）
│     文件名规则：<分类>_<子分类>_<页面标题，短横线化>.md
│     例：spatial-toolkit_pico-emulator_ui-debugging.md
├── experience/           32 条官方经验 + 6 个索引（本目录最有价值的来源）
│     index.md            ← 总表：ID / category / tags / last_verified / path
│     debugging/  pitfalls/  patterns/  tradeoffs/  checklists/
├── api-reference/        58 个包级 API 索引（纯签名 + KDOC 摘要）
│     com.pico.spatial.core.ecs.md（213 KB，最大）
│     com.pico.spatial.ui.design.md（90 KB）
│     com.pico.spatial.core.math.md（138 KB）
├── sample-snippets/      31 个主题样例（1.6 MB，可直接抄结构）
│     sample_portal.md / sample_tracking.md / sample_spatial_view.md …
└── graphify-out/         知识图谱（graph.json 51 MB，别整份读）
      GRAPH_REPORT.md     113 KB，可以当"概念之间怎么连"的导读
```

### 3.1 检索（比逐个翻目录快）

```powershell
$V = "E:\PicoKnowledge\pico-sdk\6.1\agent-vault\spatial"

# 按关键词找文档
rg -l "WindowContainer" "$V\documentation"

# 在经验库里找（最有用的用法：按现象找坑）
rg -l "fillrate|overdraw" "$V\experience"

# 找某个 API 到底在哪个包里
rg -n "fun loadSuspend" "$V\api-reference"

# 找可抄的调用写法
rg -n "MeshInstancesResource" "$V\sample-snippets"
```

### 3.2 引用的写法

在项目文档里引用语料，**写"官方文档 + 文件名 + 小节"**，不要只写"官方说"：

> 例：`官方 6.1 · spatial-toolkit_pico-emulator_ui-debugging.md`「容器裁切」

### 3.3 不要做

| ❌ | 原因 |
| --- | --- |
| 把语料正文整段抄进 `E:\KnowledgeBase\` | 两个来源必然漂移；只写提炼 + 指针 |
| 把 `graph.json`（51 MB）读进上下文 | 会吃掉整个上下文预算 |
| 把语料目录放进项目仓库 | 187 MB，且是外部素材 |
| 拿语料当"某能力在 OS 6.1.x 上可用"的证据 | 语料自述不管设备行为与版本兼容 |
| 在项目里 import 语料里的样例代码 | 样例是片段，不是可编译工程 |

---

## 4. 与 `pico-cli` 其它子命令的关系

| 子命令 | 用途 | 我们用不用 |
| --- | --- | --- |
| `knowledge pull` | 拉语料（本节） | ✅ 已用 |
| `knowledge server` | 起一个 MCP server 暴露语料 | 可选；本目录的 Markdown 已够用 |
| `emulator list` | 只列 `%USERPROFILE%\.pico\avd` 下的 AVD | ❌ 我们没用它建的模拟器 |
| `perf live run -app <pkg>` | 拿 App/Sys FPS、CPU、GPU、GPU 频率与温度 | ⏳ 真机阶段再用 |
| `editor install --editor-version 6.2` | 装 Spatial Editor（`spatialbundle.exe` 来源） | ✅ 已用，但**会假失败**，见下 |
| `setup` | 给 AI 宿主装提示词与 MCP | ❌ 会写全局配置，没必要 |

**`editor install` 的假失败（本机已验证，2026-11-14）**：日志先打印
`Successfully installed editor to C:\Users\<用户>\.pico\6.2\editor`，随后仍报
`Error: ... version 6.2 was not discovered under PICO_HOME` 并以**退出码 3** 结束。
实际已装好（`spatialbundle.exe` 61.6 MB，`pack` 可跑）。判断标准是
`spatialbundle pack` 能否跑通，**不看 CLI 退出码**；详见
[`../pico-emulator/06-api-surface.md`](../pico-emulator/06-api-surface.md) §4.0.3。

**环境提醒**：跑 `pico-cli` 前把 `ANDROID_HOME` 指向 **`E:\AndroidDev\sdk`**
（有 platform 35），不要指向 `E:\AndroidDev\pico-sdk`（那是模拟器运行时，只有 android-34）。
见 [`../pico-emulator/02-environment.md`](../pico-emulator/02-environment.md) §1.3。

## 5. `spatialbundle pack`：单材质编译失败是"跳过"，不是"失败"（模拟器已验证，2026-11-17）

**事实**：`spatialbundle.exe pack` 对**单个材质**的着色器编译失败**不报错**。

- 退出码仍是 **0**，构建日志不出现任何 error / warning；
- 该材质的 `shader`（`.shader.data`）与 `materialinstance`（`.materialinstance.data`）**条目不写进 bundle**，
  但场景 / 网格条目照常写入；
- 运行时表现：`ShaderGraphMaterial.loadFromAssetBundle(...)` 抛
  `ResourceLoadingException: {error code: NO_ENTRY, message: No entry for path: <场景>/<节点>/<材质名>}`；
  Kotlin 侧的"槽位建满 N/N"计数**照样是满的**（计数的是槽位、不是材质），
  于是日志看起来一切正常，画面上**这个材质的东西整个不画**（本例：24 块地形消失，只剩天空穹顶）。

**证据（本机，2026-11-17）**：`terrainChunk.glsl` 被 PowerShell `Set-Content -Encoding utf8`
写入 **UTF-8 BOM**（`EF BB BF`）之后重打包：

| 量 | 正常 | 带 BOM |
| --- | --- | --- |
| `editor-asset.bundle` 体积 | **585 051 B** | **423 880 B** |
| bundle 内该材质条目 | 有 | 无 |
| `pack` 退出码 | 0 | **0** |
| 构建日志 | 无错误 | **无错误** |
| 运行时 | `着色=24/24`、地面可见 | `NO_ENTRY`、地面消失 |

去掉 BOM（`[System.IO.File]::WriteAllText(..., New-Object System.Text.UTF8Encoding($false))`）
重建后体积回到 585 051 B、`pm path` 拉出的 APK 内 bundle 与构建产物 sha256 相同、地面回来。

**影响**：
1. **bundle 体积是唯一可靠的构建期判据** —— 每次重打包对比字节数，掉到 4xx KB 级就是缺材质；
2. 在 Windows 上写 GLSL / `.usda` / `.mtlx` **一律用无 BOM 的 UTF8**，
   `Set-Content -Encoding utf8`（PS 5.1）与 `Out-File` 默认都会带 BOM；
3. "改了着色器画面没变"要先分两种：**体积不变** = §3 的缓存问题；
   **体积变小** = 本节（材质被跳过）；**体积变大且画面出现标记色** = 改动生效；
4. 这条与 §3.1 的"端口留空会让材质静默退化成空壳"同型：`pack` 对材质级错误一律静默。

**第二次踩（2026-11-29，复现 #3）**：同一个 BOM 陷阱在 `cloudDome.glsl` 上重演 ——
脚本化改写 GLSL（Python `open(..., 'w').write(...)` 在某些环境、以及 PowerShell 的
`Set-Content -Encoding utf8`）会把 BOM 带回来。表现换了一个材质名：

| 量 | 正常 | 带 BOM |
| --- | --- | --- |
| `editor-asset.bundle` | **1 740 017 B**（91 条 / 14 个 shader） | 约 **1 424 000 B** |
| 缺的条目 | — | `SurfaceSkyMaterial`（天空穹顶） |
| 运行时 | 云 / 天空正常 | `GPU 天空穹顶: 材质加载失败（SurfaceSkyScene/…）-> NO_ENTRY`，回退常量色平天空 |

**构建期自查（比体积更早、更便宜）**：`unzip -l editor-asset.bundle | grep Material`
数条目 —— 掉一条就是这个症状；再对一遍源码字节：`python -c "print(open(p,'rb').read(3))"`
必须是 `b'#ve'` 之类，不能是 `b'\xef\xbb\xbf'`。
项目侧已把这条判据进 JVM 锁（`GlslReservedWordTest` 扫 `res3d` 下**全部** `.glsl` 并查 BOM），
但**构建期 bundle 守卫仍未做**。

追踪记录：`docs/bugs/BUG-0124-silent-material-drop-on-shader-compile-failure.md`。

---

## 6. `spatialbundle pack`：材质编译缓存不随 `.glsl` 改动失效（模拟器已验证，2026-11-28）

**事实**：`spatialbundle pack` 把**着色器编译结果**缓存进**源码树**：

```
editor-asset/src/main/res3d/probe/.CacheData/MaterialCache/<Scene>_<Material>_<hash>.material
```

这个 `<hash>` 只由材质图与端口结构算出，**不看 `*.glsl` 的内容**。于是：

| 你做了什么 | 实际发生 |
| --- | --- |
| 改 `.glsl` 里某个 `void` 函数的函数体（形参不变） | 材质 hash 不变 ⇒ 复用上次编译的 `.material` |
| `gradlew :editor-asset:spatial_pack_task --rerun-tasks` | 插件打印 `Force build flag: true` / `Use bundle incremental flag: false`，但**不重编材质** |
| 打包日志 | `Pack successful`、退出码 0、无任何 warning |
| 装包后 | 画面一点没变；新加的调试分支永不出现 |

**证据（2026-11-28）**：在 `surfaceSky` 里加 `debugMode 7 / 8` 两个分支与哨兵常量
`vec3(0.4321, 0.8765, 0.1357)`，清缓存前后对比：

| 量 | 清缓存前 | 清缓存后 |
| --- | --- | --- |
| `editor-asset.bundle` 体积 | 1 513 431 B | **1 527 616 B** |
| bundle 内 `float 7.5` 出现次数 | 0 | 2 |
| 机上 `cloud debug 7` 与 `0` | **逐像素相同** | 不同（7 = 灰度 196/196/196，0 = 云 + 蓝天空） |
| 机上 `cloud debug 8` | 同 0 | 首层密度灰度（该机位 0） |

**正确做法**：改任何 `.glsl` 之后走 `tools/asset/pack-shaders.ps1`
（先清 `MaterialCache` 与 `BundleCache`，再 `--rerun-tasks` 打包，最后校验 bundle 时间戳前进）。

**判据统计**："打包成功"不能当证据。三条能分辨的判据，按可靠性排序：

1. **哨兵法**：改动里放一个唯一常量（如 `vec3(0.4321, 0.8765, 0.1357)`），打包后
   用 `struct.pack("<f", v)` 在**未压缩的 `.material`**（`editor-asset/src/main/res3d/probe/.CacheData/MaterialCache/*.material`）里搜。
   注意两件事：① 编译器会**常量折叠**掉部分取值（本次 `0.8765` 搜到 0 次、另两个各 1 次），
   所以要放**三个不同**的数、命中 ≥ 1 即算进包；② **不要搜 bundle** —— 它是压缩容器，
   浮点常量的字节序列不一定原样出现（2026-11-28 实测：新档 `10.5` / `11.5` 在 `.material`
   里各 2 次、在 bundle 里 0 次，若只看 bundle 会误判"没进包"）。
2. **bundle 体积**：正常全量重编比上次大 **≥ 1%**；只差几个字节基本就是没重编。
3. **运行期调试档**：新档必须与 `debug 0` 有可见差异。相同即缓存未清。

**影响**：
- 项目里所有"改了着色器但观感没变"的结论都要按本条复核一次（此前几轮天空 / 云标定可能对着旧编译结果调的）；
- `.CacheData/` 属**编译器内部缓存**，不应当作源码资产，也不要指望它自我失效；
- 与 §5 的分工：**体积不变** = 本节（缓存没清）；**体积变小** = §5（材质编译失败被跳过）；
  **体积变大且出现标记色** = 改动真的进包了。

追踪记录：`docs/bugs/BUG-0219-glsl-edit-not-packed-stale-material-cache.md`。