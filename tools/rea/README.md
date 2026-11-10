# 逆向工具 REA（可选，默认未启用）

[REA](https://github.com/morluto/rea) 是一个 MCP 服务器（许可证 **MIT**），
能把逆向分析工具接给 AI 助手：原生二进制走 Hopper / Ghidra / IDA / Kuna，
另外支持 .NET、JavaScript / Electron、Android APK（JADX）、Godot PCK、IL2CPP metadata 等目标。

**本项目默认不启用它。** 原因见下面的「为什么没装」与「允许的用途」。

## 为什么没装

| 阻碍 | 事实 |
| --- | --- |
| Node 版本不够 | REA 要求 Node 22.x ≥ 22.23.4 / 24.x ≥ **24.22.1** / 26.12.1+；本机是 **v24.20.0** |
| 没有合法的分析目标 | 见下节。本项目的算法走自研（[ADR-0002](../../docs/architecture/ADR-0002-universe-generation.md)） |
| 注册方式会污染全局配置 | `npx rea-agents setup` 会改 agent 的全局配置；本项目只接受工程内注册 |

## 允许的用途

只对**我们自己拥有、或被明确授权检查**的软件使用：

- 我们自己构建的 APK / `.bundle` / Unity 产物（验证打包内容、排查资源丢失）
- 明确开源授权的第三方软件
- 我们自己产物的兼容性 / 体积 / 依赖分析

## 禁止的用途

- ❌ 分析 `REASource/` 下的商业游戏（SpaceEngine 的 EULA 明文禁止反向工程）
- ❌ 把任何逆向得到的实现、常量、参数用于本项目
- ❌ 把商业游戏的文件、资产、提取物提交入库

理由与 EULA 原文见 [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc)。

## 集成方式（Node 升级后再做）

REA 的注册要求**绝对路径的 node + 绝对路径的 `scripts/rea.mjs`**，不要用包管理器的 shim。
工程内注册应当写在 `.cursor/mcp.json`，形如：

```json
{
  "mcpServers": {
    "rea": {
      "command": "<node 可执行文件的绝对路径>",
      "args": ["<rea 安装目录>/scripts/rea.mjs", "mcp"]
    }
  }
}
```

步骤：

1. 把 Node 升到 ≥ 24.22.1（或 22.23.4+）
2. `npm install --global rea-agents`（官方 Also supports `npx rea-agents@latest`）
3. 用 `npx rea-agents doctor --json` 确认 runtime 与 provider 就绪
4. 把上表的路径填进 `.cursor/mcp.json`（**不提交带机器路径的文件**，见下）
5. 原生二进制分析还需要 Hopper / Ghidra / IDA 之一，本项目**没有装**，也没有需要

> `.cursor/mcp.json` 里会带本机绝对路径。若要入库，请提交一份
> `.cursor/mcp.example.json` 并把真实文件加进 `.gitignore`。
> 这与 `README.md` 第 6 节「路径只出现在环境事实里」的约定一致。

## 原生分析引擎

REA 不自带反编译器，需要外部 provider。本项目目前：

| Provider | 状态 |
| --- | --- |
| Hopper | 未安装（仅 macOS） |
| Ghidra | 未安装 |
| IDA Pro / Hex-Rays | 未安装（商业，需自备合法许可） |
| Kuna | 未安装 |

**如果只是要分析我们自己的 APK / 包内容，用 Android 侧自带的 `apkanalyzer` / `aapt2`
或 REA 的静态解析能力就够了，不需要 native provider。**
