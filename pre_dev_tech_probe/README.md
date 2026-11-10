# pre_dev_tech_probe —— 技术调研子项目

用来**读懂父项目**：它由哪些包组成、某个能力落在哪个文件、运行时日志在说什么。
不产出游戏功能，只产出**可追溯的调研结论**。

## 1. 它解决什么问题

父项目已有 400+ 文件、4000+ 符号，靠通读源码回答"这个效果是怎么画出来的"成本很高；
而 `docs/index/symbols.json` 与 `/docs` 又分散在几处。本子项目把三件事收成一个命令行：

| 能力 | 输入 | 输出 |
| --- | --- | --- |
| 结构地图 | `app/src/main/java` 源码 | 包 → 文件 → 顶层符号数量、`com.pico.spatial` 依赖分布 |
| 符号检索 | `docs/index/symbols.json` | 按名字 / 语义探针 / 路径排序的命中列表（带 `文件:行号`） |
| 运行日志 | 已运行设备上的 `adb logcat -d` | 按关键字过滤的切片，落到 `out/`，附时间戳 |

## 2. 明确不做的事

- 不修改父项目：不做格式化、不补注释、不改文档、不跑父项目的自动化改码。
- 不启动模拟器：只读一台已经跑起来的设备；本机没有设备时，`log` / `status` 直接返回"无设备"。
- 不复制实现：报告里给 `文件:行号` 指针，而不是把父项目源码整段搬进来。
- 不做性能测量：`out/` 里的数字是"源码规模 / 日志时序"，不是帧率预算。

## 3. 命令

```powershell
.\gradlew.bat -p pre_dev_tech_probe run --args="doctor"
```

`doctor` 会打印：父项目根路径、`docs/index/symbols.json` 可读性、`adb` 解析结果、设备状态。

```powershell
# 1) 源码地图（含测试源码）
.\gradlew.bat -p pre_dev_tech_probe run --args="map --tests"
# → out/parent-map.md

# 2) 符号检索（先查索引，不读全仓库）
.\gradlew.bat -p pre_dev_tech_probe run --args="find 星尘 拖尾"
# → 命中列表 + 文件:行号

# 3) 只读拉日志（需要一台已经运行、已 `adb forward` 过的实例）
.\gradlew.bat -p pre_dev_tech_probe run --args="log --grep PORTHOLE-SPACE --lines 100"
# → out/log-<时间戳>.txt

# 4) 应用状态（只读）
.\gradlew.bat -p pre_dev_tech_probe run --args="status"
```

## 4. 目录

```
pre_dev_tech_probe/
├── src/main/kotlin/com/spacetraveler/predev/techprobe/
│   ├── Main.kt                 命令行入口（map / find / log / status / doctor）
│   ├── ParentRoot.kt           父项目定位 + 写入边界守卫
│   ├── ParentSourceScanner.kt  源码扫描（只读）
│   ├── SymbolIndex.kt          symbols.json 检索
│   └── AdbReader.kt            adb 只读命令白名单
├── src/test/…                  纯 JVM 单测（不碰设备）
├── docs/findings/              调研结论（带证据）
├── docs/decisions/             取舍记录
└── out/                        可重跑产物（不入库）
```

## 5. 与父项目的技术对齐

| 维度 | 父项目 | 本子项目 | 说明 |
| --- | --- | --- | --- |
| 语言 | Kotlin 2.0.0 | Kotlin 2.0.0 | 同版本，语法/工具链一致 |
| 构建 | Gradle 8.10.2 (wrapper) | 同一份 wrapper（`-p`） | 不复制 wrapper 二进制 |
| 运行时 | Android + PICO Spatial SDK 6.1.9 | JVM 21 | 调研不需要 VR SDK；这是"除 VR 专属 SDK 之外"的边界 |
| 测试 | JUnit 4 | JUnit 4 | 一致 |
| JSON | 手写解析（父项目无 JSON 库） | Gson | 只是读索引，不影响父项目 |

## 6. 已知边界

- `symbols.json` 是父项目脚本生成的**索引**，可能落后于源码；以 `文件:行号` 为准，索引只用来加速定位。
- 扫描器用正则识别顶层声明，会漏掉 `val a = object : X {}` 这类内联声明，也会把注释里的
  `fun ` 误判（已在实现里做行首过滤，但仍不保证 100%）。**它给的是导航用的近似地图，不是编译器事实。**
- 日志切片是"某一时刻的快照"，不能证明"一定没发生"；结论里必须写清采样条件。
