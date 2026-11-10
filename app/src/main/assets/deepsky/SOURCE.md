# 深空天体星表（asset 来源与许可）

本目录的 `deep_sky_catalog.bin` **不是原创数据**，由两份公开天文数据编译而来，
必须履行各自的署名义务。**两份数据都没有被修改实质内容**，只做了筛选与定点编码。

| 数据 | 来源 | 维护者 | 许可证 | 获取日期 |
| --- | --- | --- | --- | --- |
| NGC / IC 深空天体 | OpenNGC <https://github.com/mattiaverga/OpenNGC> | Mattia Verga | **CC BY-SA 4.0** | 2026-11-01 |
| Abell 星系团 | HEASARC <https://heasarc.gsfc.nasa.gov/W3Browse/galaxy-catalog/abell.html> | NASA/GSFC HEASARC（Abell, Corwin & Olowin 1989） | NASA 数据，公共领域 | 2026-11-01 |

运行时文件共 **2068** 个天体。二进制格式见 `docs/astronomy/deep-sky-catalog.md`。

## 加工说明（属于二次创作）

1. OpenNGC：按类型白名单排除重复条目 / 不存在的条目 / 单星；按视星等 ≤ 12、
   长轴 ≥ 24′、或带梅西耶编号 / 常用名保留；坐标压成 16 位定点、星等压成 0.1 等、
   轴长压成 0.01 角分、名字截到 63 字节。
2. Abell：只保留红移 0–0.12 且成员数（richness）≥ 1 的团，按成员数排序取前 300；
   距离由红移按 **哈勃定律 `d = z·c/H₀`（H₀ = 70 km/s/Mpc）** 估算，是本项目自己算的，
   不是原始数据字段；角尺寸用固定符号大小（48′），Abell 表本身没有视直径字段。
3. 少数著名团用人工对照的常用名显示（Perseus / Coma / Leo / Hercules / Centaurus / Norma / Hydra），
   只改显示名，不改坐标与距离。

## 复现

```powershell
python tools/deep-sky/build_deep_sky_catalog.py
```

## 许可边界

- 本数据文件（以及由它派生的数据）按 **CC BY-SA 4.0** 释出；
- **项目源代码不受影响**（CC BY-SA 只覆盖数据本身及其派生数据）；
- Abell 部分来自 NASA，属公共领域，不引入额外限制。

## 不做什么

- ❌ 不读、不解析 `docs/example/`（SpaceEngine 安装目录）里的任何数据或参数
  （`algorithm-provenance.mdc` 明令禁止逆向商业软件）。
- ❌ 不把距离字段当成精确测量值：它是红移估算，只用于 HUD 读数。
