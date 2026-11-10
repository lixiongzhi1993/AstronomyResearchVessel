# 字体来源与许可

本目录的 `.ttf` 只用于**离线生成贴图 PNG**（`tools/tripo3d/make_stencil_decals.py`），
生成出的文字图会被烘进飞船贴图。字体文件本身不进 APK。

| 文件 | 字体 | 作者 / 项目 | 许可 | 来源 |
| --- | --- | --- | --- | --- |
| `Cinzel.ttf` | Cinzel（可变字重 400–900） | Natanael Gama | SIL Open Font License 1.1 | https://github.com/google/fonts/tree/main/ofl/cinzel |
| `Orbitron.ttf` | Orbitron（可变字重 400–900） | Matt McInerney | SIL Open Font License 1.1 | https://github.com/google/fonts/tree/main/ofl/orbitron |
| `OFL-cinzel.txt` / `OFL-orbitron.txt` | 许可证原文 | — | — | 同上 |

获取日期：2026-11-06。

## 许可要点（OFL 1.1）

- ✅ 可用于商业产品（本项目在 PICO 平台发布）
- ✅ 可修改、可再分发
- ⚠️ 分发**字体文件本身**时必须附带 OFL 原文，且不得单独售卖字体
- ⚠️ 不得用 `Cinzel` / `Orbitron` 作为衍生字体的保留名
- ℹ️ 本项目只分发**用它渲染出的位图**，不随包分发 `.ttf`，因此不触发字体再分发条款

## 换字体

任何 OFL / Apache-2.0 / CC0 字体都可以直接放进本目录（保持上面这张表同步更新），
然后：

```powershell
python tools/tripo3d/make_stencil_decals.py --font tools/tripo3d/fonts/新字体.ttf
```

`--font` 只给一个时输出名不带字体后缀；给多个（或不给）时按字体名分别输出，
互不覆盖。可变字体用 `--font-weight` 指定字重（默认 800，偏粗，远看更清楚）。
