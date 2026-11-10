---
name: parent-code-map
description: >-
  只读扫描父项目源码，生成"包 → 文件 → 顶层符号"的结构地图，并在需要时按关键词
  命中到 `文件:行号`。在开始任何父项目调研、找某个效果落在哪里、或要评估改动影响面时使用。
---

# 父项目代码地图

> 前置：[`predev-parent-readonly.mdc`](../../rules/predev-parent-readonly.mdc)
> —— 本技能**只读**父项目，产物一律写本子项目的 `out/`。

## 什么时候用

| 场景 | 用本技能 |
| --- | --- |
| 「这个效果是哪个文件画的」 | ✅ 先 `map` 定包，再 `find` 定符号 |
| 「我要移植 A 算法，先看它依赖了什么」 | ✅ `map` 看包间依赖分布 |
| 「父项目有多少文件 / 符号」 | ✅ `map` |
| 「这行代码具体怎么写的」 | ❌ 直接 `Read` 那个 `文件:行号`，不要靠地图 |

## 步骤

### 1. 先确认边界

```powershell
cd E:\SpaceTraveler\pre_dev_tech_probe
git -C .. status --porcelain | Select-String -NotMatch 'pre_dev_'
```

有输出 ⇒ 父项目已有未完成改动。**只在报告里记录它存在，不要碰、不要提交。**

### 2. 生成结构地图

```powershell
.\gradlew.bat -p . run --args="map --tests"
```

产物：`out/parent-map.md`，包含

- 每个一级包（`com/spacetraveler/<x>/`）的文件数、顶层符号数、`com.pico.spatial` 引用文件数
- 每个文件的 `相对路径 · 包名 · 顶层符号列表`
- 汇总：总文件数 / 总符号数 / 直接依赖 SDK 的包（这些是**不能直接搬到 JVM 子项目**的）

### 3. 按关键词定位

```powershell
.\gradlew.bat -p . run --args="find 星尘 拖尾"
```

排序规则：符号名精确命中 > 名字前缀 > 语义探针 > 摘要/路径包含。
命中行形如：

```
[fun ] StarDustField.nextIntensity  app/src/main/java/com/spacetraveler/navigation/StarDustField.kt:560
        亮度按活动度上色；活动度低于死区时目标为 0
        探针: 星尘, 亮度, 死区
```

### 4. 回源码核对

地图只是**导航**，任何要写进结论的行号都必须回源码看一遍。
索引可能落后：`symbols.json` 由父项目脚本生成，改动后未必即时重跑。

### 5. 落结论

- 一次性内容 → 留在 `out/`，不写报告
- 会影响后续设计 / 移植的内容 → `docs/findings/YYYY-MM-DD-<主题>.md`，
  按《事实 → 证据 → 影响 → 未验证》四段写

## 判据

- 「找到了」= 有一个 `文件:行号`，且该行内容与结论一致
- 「没找到」= 至少试过：符号名、中文探针、`docs/` 全文检索（`rg`）
- 「SDK 依赖」= 文件里出现 `import com.pico.spatial`（这类文件不能直接搬进 JVM 子项目）

## 不要做

- ❌ 把 `symbols.json` 的行号直接当事实写进结论
- ❌ 为了看地图去 `git checkout` 或切分支
- ❌ 在父项目里新建脚本 / 缓存 / 报告
