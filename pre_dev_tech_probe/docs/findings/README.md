# 调研结论（findings）

一次性分析留在 `out/`（可重跑，不入库）。**要被下一个人复用的结论写在这里**。

## 文件命名

`YYYY-MM-DD-<英文短横线主题>.md`，例：`2026-11-07-star-dust-intensity-path.md`。

## 必填结构

```markdown
# <一句话结论>

- 日期：
- 调研问题：（一句话，用问句写）
- 结论档位：已读代码 / 已看日志 / 推测

## 1. 事实

- 一条一行，能独立读懂。

## 2. 证据

| # | 证据 | 位置 / 采样条件 |
| --- | --- | --- |
| 1 | `allowClipping` 被显式设为 false | `app/src/main/java/com/spacetraveler/window/render/PortholeVisual.kt:374` |
| 2 | 日志里出现 `光条数=40` | `out/log-20261107-221012.txt` 第 12 行（serial=emulator-5554, 22:10） |

## 3. 影响（对本子项目 / 父项目）

- 会影响哪条预研路线？是否改变技术选型？

## 4. 未验证 / 推测

- 没有就写「无，因为……」，不要留空。
```

## 不要做

- ❌ 只写结论不写证据
- ❌ 把 `symbols.json` 的行号当事实（回源码核过再写）
- ❌ 在 `docs/findings/` 里记录"我打算怎么做"（那是 `docs/decisions/`）
