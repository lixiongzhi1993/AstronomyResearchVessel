"""把 OpenNGC 深空天体表与 HEASARC Abell 星系团表编译成运行时二进制资产。

## 数据来源

| 表 | 地址 | 许可证 | 获取日期 |
| --- | --- | --- | --- |
| OpenNGC（NGC / IC） | <https://github.com/mattiaverga/OpenNGC> | CC BY-SA 4.0 | 2026-11-01 |
| Abell Clusters（HEASARC） | <https://heasarc.gsfc.nasa.gov/W3Browse/galaxy-catalog/abell.html> | NASA 数据，公共领域 | 2026-11-01 |

**不读、不解析 `docs/example/`（SpaceEngine 安装目录）里的任何数据**（`algorithm-provenance.mdc`）。

## 筛什么、为什么

星表有 14 000 多条天体与 5 250 个星系团，但"飞行时看得见的目标"只需要亮且足够大的那一部分：

| 判据 | 理由 |
| --- | --- |
| 类型在 [TYPE_CODES] 内 | 只保留星系 / 星云 / 星团 / 超新星遗迹；`Dup`（重复条目）、`NonEx`（不存在）、`*` / `**`（恒星）、`Other` 等排除 |
| 星等 ≤ [MAGNITUDE_LIMIT] | 12 等是"在舷窗里能当作光斑看见"的上限 |
| 或长轴 ≥ [MAJOR_AXIS_FLOOR_ARCMIN] | 大而暗的面状天体（如暗星云）面积大，仍然可辨 |
| 或有梅西耶编号 / 常用名 | 保证 M31、M42 这类"必看目标"不会因为缺星等被漏掉 |
| 星系团：z ∈ (0, [MAX_CLUSTER_REDSHIFT]] 且 richness ≥ 1 | 只保留较近、成员较多的团；按 richness 排序取前 [MAX_CLUSTER_COUNT] 个 |

缺星等的行**不按 0 等处理**（那会让它排到最亮）。

星系团的距离由红移按哈勃定律估算：`d = z·c/H₀`，取 `H₀ = 70 km/s/Mpc`。
这是**估算**（忽略了本动速度），只用于 HUD 读数，不参与任何几何。

## 二进制格式（小端序）

| 偏移 | 类型 | 含义 |
| --- | --- | --- |
| 0 | `char[4]` | 魔数 `"DSC3"` |
| 4 | `uint16` | 格式版本，当前 `3` |
| 6 | `uint32` | 天体数量 `N` |
| 10 | `N` × 记录 | 见下 |

每条记录：

| 偏移 | 类型 | 编码 | 解码 |
| --- | --- | --- | --- |
| +0 | `uint16` | `round(raHours / 24 × 65535)` | `raHours = v / 65535 × 24` |
| +2 | `int16` | `round((decDeg + 90) / 180 × 65535) − 32768` | `decDeg = (v + 32768) / 65535 × 180 − 90` |
| +4 | `uint8` | `round((mag + 5) × 10)`；`255` = 无星等 | `mag = v / 10 − 5` |
| +5 | `uint16` | 长轴（0.01 角分） | `arcmin = v / 100` |
| +7 | `uint16` | 短轴（0.01 角分）；`0` = 未记录（按长轴算） | 同上 |
| +9 | `int16` | 位置角（度，0–179，从北向东量）；`−1` = 未记录 | — |
| +11 | `uint32` | 距离（千光年，kly）；`0` = 未知 | `ly = v × 1000` |
| +15 | `uint8` | 类型码，见 [TYPE_CODES]（15 = 星系团） | — |
| +16 | `uint8` | 形态码 = `哈勃类 × 8 + 阶段`；`255` = 未知 | 见 [MORPH_CLASSES] |
| +17 | `uint8` | 表面亮度 `round((SurfBr − [SURFBR_OFFSET]) × 10)`；`255` = 未知 | 同式反算，单位 mag/arcsec² |
| +18 | `int32` | 红移 `round(z × 10⁶)`；负值 = 蓝移（真实存在，如 M31） | `z = v / 1e6` |
| +22 | `uint8` | 名字长度 `L`（1–63，UTF-8 字节数） | — |
| +23 | `L` 字节 | 名字（UTF-8） | — |

> **为什么存红移而不只存距离**：距离对近邻星系**不能**由红移算（本动速度主导，
> M31 甚至为蓝移）。所以两件事分开：红移原样存下来（真实观测值），
> 距离只在 `z ≥ [HUBBLE_FLOW_MIN_REDSHIFT]` 时由哈勃定律派生 —— 低于这个阈值一律记 `0`（未知），
> 让调用方知道"这里没有可靠距离"，而不是拿一个荒谬值当真。

## 用法

```powershell
python tools/deep-sky/build_deep_sky_catalog.py
```
"""

from __future__ import annotations

import csv
import gzip
import io
import re
import struct
import sys
import urllib.request
from collections import Counter
from pathlib import Path
from typing import NamedTuple

OPENNGC_BASE_URL = "https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/"
OPENNGC_FILES = ("NGC.csv", "addendum.csv")
ABELL_URL = "https://heasarc.gsfc.nasa.gov/FTP/heasarc/dbase/tdat_files/heasarc_abell.tdat.gz"

CACHE_DIR = Path(r"E:\SpaceTraveler\.tmp-shots\openngc")
ASSET_DIR = Path(r"E:\SpaceTraveler\app\src\main\assets\deepsky")
ASSET_NAME = "deep_sky_catalog.bin"

MAGIC = b"DSC3"
FORMAT_VERSION = 3

#: 保留的天体类型 → 运行时类型码。码值与 `DeepSkyType` 枚举的序号一一对应。
TYPE_CODES = {
    "G": 0,       # 星系
    "GPair": 1,   # 双重星系
    "GTrpl": 2,   # 三重星系
    "GGroup": 3,  # 星系群
    "PN": 4,      # 行星状星云
    "HII": 5,     # 电离氢区
    "Neb": 6,     # 星云
    "RfN": 7,     # 反射星云
    "EmN": 8,     # 发射星云
    "SNR": 9,     # 超新星遗迹
    "OCl": 10,    # 疏散星团
    "GCl": 11,    # 球状星团
    "Cl+N": 12,   # 星团 + 星云
    "*Ass": 13,   # 星协
    "DrkN": 14,   # 暗星云
    "GCluster": 15,  # 星系团（Abell，只有本脚本合成）
}

#: 星等上限：12 等。
MAGNITUDE_LIMIT = 12.0

#: 长轴下限（角分）：24′。
MAJOR_AXIS_FLOOR_ARCMIN = 24.0

#: 星系团红移上限：0.12（约 16 亿光年）。再远就只是"一个点"，没有观光价值。
MAX_CLUSTER_REDSHIFT = 0.12

#: 星系团数量上限（按成员数 richness 与红移排序后截断）。
MAX_CLUSTER_COUNT = 300

#: 星系团在天空里的**符号尺寸**（角分）。Abell 表没有角尺寸字段，
#: 这里给一个固定符号大小，不冒充真实视直径（星图本来就是符号化的）。
CLUSTER_SYMBOL_ARCMIN = 48.0

#: 哈勃形态的**粗分类**（渲染只需要"臂不臂、棒不棒、平不平"）。
#:
#: 码值 = `类序号 × 8 + 阶段`，所以一个字节就能装下，且阶段永远落在低 3 位。
#: `SAB`（弱棒）并入 `SB`：它确实有棒，渲染差异不值得多开一档。
MORPH_CLASSES = {
    "E": 0,    # 椭圆：平滑椭球辉光，无旋臂
    "S0": 1,   # 透镜：有盘无臂
    "S": 2,    # 旋涡：无棒旋臂
    "SB": 3,   # 棒旋：有棒 + 旋臂
    "I": 4,    # 不规则：斑块
    "?": 5,    # 未知
}

#: 旋涡阶段后缀 → 阶段码（0 = a 早型、紧缠；7 = m 麦哲伦型、松散）。
MORPH_STAGES = {
    "": 0,
    "a": 0,
    "ab": 1,
    "b": 2,
    "bc": 3,
    "c": 4,
    "cd": 5,
    "d": 6,
    "m": 7,
    "dm": 7,
}

#: 名字字段上限（字节）。
MAX_NAME_BYTES = 63

#: 表面亮度的编码零点（mag/arcsec²）。OpenNGC 实测区间 18.4–28.5，
#: 留一点余量取 15，使 `(SurfBr − 15) × 10` 落在 33–134，稳在 uint8 内。
SURFBR_OFFSET = 15.0

#: 红移编码的倍数：`round(z × 1e6)`。
REDSHIFT_SCALE = 1_000_000.0

#: 红移低于这个值时**不派生距离**：本动速度（几百 km/s）会主导哈勃流，
#: 算出来的距离可能是反的（M31 就是蓝移）。z=0.01 对应约 3000 km/s。
HUBBLE_FLOW_MIN_REDSHIFT = 0.01

#: 形态未知时的码值（与 `MORPH_CLASSES["?"]` 对齐，但单独留一个哨兵更好读）。
MORPH_UNKNOWN = 255

#: 表面亮度未知。
SURFBR_UNKNOWN = 255


#: 哈勃常数（km/s/Mpc）。距离估算公式 `d = z·c/H0` 用这个值。
HUBBLE_CONSTANT_KM_PER_S_PER_MPC = 70.0
SPEED_OF_LIGHT_KM_PER_S = 299_792.458
LY_PER_MPC = 3.26156e6

#: 少数著名 Abell 团的常用名（人工对照，来源见 SOURCE.md）。
#: 只做**显示名**，不改坐标或距离。
ABELL_COMMON_NAMES = {
    "ABELL426": "Perseus Cluster",
    "ABELL1060": "Hydra Cluster",
    "ABELL1367": "Leo Cluster",
    "ABELL1656": "Coma Cluster",
    "ABELL2151": "Hercules Cluster",
    "ABELL3526": "Centaurus Cluster",
    "ABELL3627": "Norma Cluster",
    "ABELL3571": "Centaurus Shapley Supercluster",
}


def download_text(url: str, cache_name: str) -> str:
    """下载（并缓存）一个文本源文件。"""
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache = CACHE_DIR / cache_name
    if cache.exists() and cache.stat().st_size > 0:
        return cache.read_text(encoding="utf-8", errors="replace")
    with urllib.request.urlopen(url, timeout=180) as response:
        text = response.read().decode("utf-8", errors="replace")
    cache.write_text(text, encoding="utf-8")
    return text


def download_abell() -> str:
    """下载并解压（缓存）HEASARC 的 Abell 团表。"""
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache = CACHE_DIR / "heasarc_abell.tdat.gz"
    if not cache.exists() or cache.stat().st_size == 0:
        with urllib.request.urlopen(ABELL_URL, timeout=180) as response:
            cache.write_bytes(response.read())
    with gzip.open(cache, "rt", encoding="utf-8", errors="replace") as handle:
        return handle.read()


def parse_hubble(text: str) -> int:
    """把 OpenNGC 的哈勃形态串压成"类 × 8 + 阶段"的一个字节。

    实测取值长这样：`E` / `E-S0` / `S0` / `S0-a` / `Sa` / `SABc` / `SBbc` /
    `Scd` / `Sd` / `Sm` / `SBm` / `I` / `IB` / `IAB` / `S?` / `E?` / 空。

    **大小写是有意义的，不能先转成大写**：`Sb`（无棒）与 `SB`（有棒）只差一个字母的大小写，
    转成大写后两者变成同一个串。这是本函数唯一的坑。

    @param text 原始形态串
    @return 0–255 的形态码；无法识别时返回 [MORPH_UNKNOWN]
    """
    raw = (text or "").strip().replace(" ", "")
    if not raw:
        return MORPH_UNKNOWN

    def encode(morph_class: str, stage: int) -> int:
        return MORPH_CLASSES[morph_class] * 8 + max(0, min(7, stage))

    # 椭圆与矮椭球：`E` / `E?` / `E0`–`E7` / `dSph` / `dE`。
    # E 后面的数字是椭率 0–7，正好可以当阶段码。
    if raw[0] in "Ee" or raw.startswith("dS") or raw.startswith("dE"):
        digits = "".join(ch for ch in raw if ch.isdigit())
        return encode("E", int(digits[0]) if digits else 4)

    # 不规则：`I` / `IB` / `IAB` / `Irr`
    if raw[0] in "Ii":
        return encode("I", hubble_stage(raw[1:]))

    if raw[0] in "Ss":
        if "S0" in raw:
            return encode("S0", 0)
        # 前缀决定"有没有棒"：SAB（弱棒）与 SB（强棒）都算有棒
        if raw.startswith("SAB"):
            return encode("SB", hubble_stage(raw[3:]))
        if raw.startswith("SB"):
            return encode("SB", hubble_stage(raw[2:]))
        if raw.startswith("SA"):
            return encode("S", hubble_stage(raw[2:]))
        return encode("S", hubble_stage(raw[1:]))

    return MORPH_UNKNOWN


def hubble_stage(tail: str) -> int:
    """从形态串的后缀取阶段码：a→0、ab→1、b→2 … m→7（不是数字，是"缠得多紧"）。

    会先去掉括号里的子结构（`(rs)`、`(s)`）再按前缀匹配，
    所以 `SB(rs)bc` 与 `Sbc` 得到同一个阶段。
    """
    stripped = re.sub(r"\([^)]*\)", "", tail)
    letters = "".join(ch for ch in stripped if ch.isalpha()).lower()
    for prefix, stage in (
        ("ab", MORPH_STAGES["ab"]),
        ("bc", MORPH_STAGES["bc"]),
        ("cd", MORPH_STAGES["cd"]),
        ("dm", MORPH_STAGES["dm"]),
        ("a", MORPH_STAGES["a"]),
        ("b", MORPH_STAGES["b"]),
        ("c", MORPH_STAGES["c"]),
        ("d", MORPH_STAGES["d"]),
        ("m", MORPH_STAGES["m"]),
    ):
        if letters.startswith(prefix):
            return stage
    return 0


def decode_hubble(code: int) -> str:
    """把形态码解回可读串（只给日志/调试用，运行时不需要）。"""
    if code == MORPH_UNKNOWN:
        return "?"
    morph_class = code // 8
    stage = code % 8
    if morph_class == MORPH_CLASSES["E"]:
        return f"E{stage}"
    if morph_class == MORPH_CLASSES["S0"]:
        return "S0"
    names = {value: key for key, value in MORPH_CLASSES.items()}
    stages = ("a", "ab", "b", "bc", "c", "cd", "d", "m")
    return f"{names.get(morph_class, '?')}{stages[stage]}"


def distance_kly_from_redshift(redshift: float | None) -> int:
    """由红移按哈勃定律估算距离（千光年）。

    **只对哈勃流主导的远距星系成立**：低于 [HUBBLE_FLOW_MIN_REDSHIFT] 一律返回 0（未知）。
    近邻星系的本动速度可达几百 km/s，硬套会把 M31（蓝移）算出负距离。
    """
    if redshift is None or redshift < HUBBLE_FLOW_MIN_REDSHIFT:
        return 0
    distance_ly = redshift * SPEED_OF_LIGHT_KM_PER_S / HUBBLE_CONSTANT_KM_PER_S_PER_MPC * LY_PER_MPC
    return int(round(distance_ly / 1000.0))


class ObjectRecord(NamedTuple):
    """一条运行时记录。字段顺序与二进制布局一一对应，别单独调换。"""

    #: 赤经（小时，0–24）
    ra_hours: float
    #: 赤纬（度，−90–+90）
    dec_degrees: float
    #: 视星等；None = 星表没记录
    magnitude: float | None
    #: 长轴（角分）
    major_axis_arcmin: float | None
    #: 短轴（角分）；None = 未记录
    minor_axis_arcmin: float | None
    #: 位置角（度，从北向东量）；None = 未记录
    position_angle_degrees: float | None
    #: 类型码（见 [TYPE_CODES]）
    type_code: int
    #: 距离（千光年）；0 = 未知
    distance_kly: int
    #: 名字
    name: str
    #: 形态码（见 [parse_hubble]）；非星系为 [MORPH_UNKNOWN]
    morphology: int
    #: 表面亮度（mag/arcsec²）；None = 未记录
    surface_brightness: float | None
    #: 红移；None = 未记录
    redshift: float | None


def parse_right_ascension(text: str) -> float | None:
    parts = text.strip().split(":")
    if len(parts) != 3:
        return None
    try:
        hours, minutes, seconds = (float(value) for value in parts)
    except ValueError:
        return None
    return hours + minutes / 60.0 + seconds / 3600.0


def parse_declination(text: str) -> float | None:
    raw = text.strip()
    if not raw:
        return None
    sign = -1.0 if raw[0] == "-" else 1.0
    parts = raw.lstrip("+-").split(":")
    if len(parts) != 3:
        return None
    try:
        degrees, minutes, seconds = (float(value) for value in parts)
    except ValueError:
        return None
    return sign * (degrees + minutes / 60.0 + seconds / 3600.0)


def parse_float(row: dict, *fields: str) -> float | None:
    for field in fields:
        raw = (row.get(field) or "").strip()
        if not raw:
            continue
        try:
            return float(raw)
        except ValueError:
            continue
    return None


def pick_name(row: dict) -> str:
    """名字优先级：梅西耶编号 + 常用名 → 常用名 → 编号。

    OpenNGC 的 `M` 字段是零填充的（`031`），这里去掉前导零：
    `M031` 写成 `M31` 才是玩家认得出的写法。
    """
    raw_messier = (row.get("M") or "").strip()
    if raw_messier.isdigit():
        messier = f"M{int(raw_messier)}"
    elif raw_messier:
        messier = f"M{raw_messier}"
    else:
        messier = ""
    common = (row.get("Common names") or "").strip().split(",")[0].strip()
    if messier and common:
        return f"{messier} {common}"
    if common:
        return common
    if messier:
        return messier
    return (row.get("Name") or "").strip()


def encode_name(name: str) -> bytes:
    encoded = name.encode("utf-8")
    if len(encoded) <= MAX_NAME_BYTES:
        return encoded
    truncated = encoded[:MAX_NAME_BYTES]
    while truncated:
        try:
            truncated.decode("utf-8")
            break
        except UnicodeDecodeError:
            truncated = truncated[:-1]
    return truncated


def read_openngc() -> list[ObjectRecord]:
    rows: list[dict] = []
    for name in OPENNGC_FILES:
        text = download_text(OPENNGC_BASE_URL + name, name)
        rows.extend(csv.DictReader(io.StringIO(text), delimiter=";"))

    kept: list[ObjectRecord] = []
    skipped = Counter()
    for row in rows:
        object_type = (row.get("Type") or "").strip()
        type_code = TYPE_CODES.get(object_type)
        if type_code is None:
            skipped["类型不保留"] += 1
            continue

        ra_hours = parse_right_ascension(row.get("RA") or "")
        dec_degrees = parse_declination(row.get("Dec") or "")
        if ra_hours is None or dec_degrees is None:
            skipped["缺坐标"] += 1
            continue

        magnitude = parse_float(row, "V-Mag", "B-Mag")
        major_axis = parse_float(row, "MajAx")
        minor_axis = parse_float(row, "MinAx")
        has_famous_name = bool((row.get("M") or "").strip() or (row.get("Common names") or "").strip())

        bright_enough = magnitude is not None and magnitude <= MAGNITUDE_LIMIT
        large_enough = major_axis is not None and major_axis >= MAJOR_AXIS_FLOOR_ARCMIN
        if not (bright_enough or large_enough or has_famous_name):
            skipped["太暗且太小"] += 1
            continue

        redshift = parse_float(row, "Redshift")
        kept.append(
            ObjectRecord(
                ra_hours=ra_hours,
                dec_degrees=dec_degrees,
                magnitude=magnitude,
                major_axis_arcmin=major_axis,
                minor_axis_arcmin=minor_axis,
                position_angle_degrees=parse_float(row, "PosAng"),
                type_code=type_code,
                distance_kly=distance_kly_from_redshift(redshift),
                name=pick_name(row),
                morphology=parse_hubble(row.get("Hubble") or ""),
                surface_brightness=parse_float(row, "SurfBr"),
                redshift=redshift,
            )
        )
    print(f"OpenNGC: 源 {len(rows)} 行，保留 {len(kept)}，跳过 {dict(skipped)}")
    return kept


def read_abell() -> list[ObjectRecord]:
    """解析 HEASARC tdat：`<DATA>` 之后每行是 `|` 分隔的定长字段。"""
    text = download_abell()
    data_start = text.find("<DATA>")
    if data_start < 0:
        raise SystemExit("Abell 表缺少 <DATA> 段")
    lines = [line for line in text[data_start + len("<DATA>"):].splitlines() if "|" in line]

    clusters: list[tuple[ObjectRecord, int]] = []
    for line in lines:
        fields = line.split("|")
        if len(fields) < 26:
            continue
        try:
            dec_degrees = float(fields[8])
            ra_degrees = float(fields[21])
            redshift = float(fields[23]) if fields[23] else 0.0
            richness = int(float(fields[24])) if fields[24] else 0
        except ValueError:
            continue
        if not (0.0 < redshift <= MAX_CLUSTER_REDSHIFT):
            continue
        if richness < 1:
            continue

        name = fields[18].strip()
        display = ABELL_COMMON_NAMES.get(name)
        if display is None:
            display = name.replace("ABELL", "Abell ")

        # 哈勃定律估算距离（忽略本动速度）。Abell 全部都远超 HUBBLE_FLOW_MIN_REDSHIFT。
        distance_ly = redshift * SPEED_OF_LIGHT_KM_PER_S / HUBBLE_CONSTANT_KM_PER_S_PER_MPC * LY_PER_MPC
        distance_kly = int(round(distance_ly / 1000.0))

        # vmag 是第 10 亮成员星的星等，作为整团亮度的代理
        try:
            magnitude = float(fields[25]) if fields[25] else None
        except ValueError:
            magnitude = None

        record = ObjectRecord(
            ra_hours=(ra_degrees / 15.0) % 24.0,
            dec_degrees=dec_degrees,
            magnitude=magnitude,
            major_axis_arcmin=CLUSTER_SYMBOL_ARCMIN,
            minor_axis_arcmin=CLUSTER_SYMBOL_ARCMIN,
            position_angle_degrees=None,
            type_code=TYPE_CODES["GCluster"],
            distance_kly=distance_kly,
            name=display,
            # 星系团没有一个"自己的"哈勃类型：它的形态是一堆星系的总和
            morphology=MORPH_UNKNOWN,
            surface_brightness=None,
            redshift=redshift,
        )
        clusters.append((record, richness, redshift))

    # 近的、成员多的优先；截断到 MAX_CLUSTER_COUNT
    clusters.sort(key=lambda item: (-item[1], item[2]))
    kept = [item[0] for item in clusters[:MAX_CLUSTER_COUNT]]
    print(f"Abell: 过滤后 {len(clusters)} 个，保留 {len(kept)} 个")
    return kept


def main() -> None:
    rows = read_openngc() + read_abell()
    # 按赤经排序：运行时按顺序建 mesh，顺序稳定便于比对
    rows.sort(key=lambda item: item.ra_hours)

    ASSET_DIR.mkdir(parents=True, exist_ok=True)
    output = ASSET_DIR / ASSET_NAME
    with output.open("wb") as handle:
        handle.write(MAGIC)
        handle.write(struct.pack("<H", FORMAT_VERSION))
        handle.write(struct.pack("<I", len(rows)))
        for record in rows:
            ra_raw = int(round(record.ra_hours / 24.0 * 65535)) & 0xFFFF
            dec_raw = max(
                -32768,
                min(32767, int(round((record.dec_degrees + 90.0) / 180.0 * 65535)) - 32768),
            )

            if record.magnitude is None:
                mag_raw = 255
            else:
                mag_raw = max(0, min(254, int(round((record.magnitude + 5.0) * 10.0))))

            major_raw = max(0, min(65535, int(round((record.major_axis_arcmin or 0.0) * 100.0))))
            minor_raw = max(0, min(65535, int(round((record.minor_axis_arcmin or 0.0) * 100.0))))
            angle_raw = (
                -1
                if record.position_angle_degrees is None
                else int(round(record.position_angle_degrees)) % 180
            )

            if record.surface_brightness is None:
                surfbr_raw = SURFBR_UNKNOWN
            else:
                surfbr_raw = max(
                    0,
                    min(254, int(round((record.surface_brightness - SURFBR_OFFSET) * 10.0))),
                )

            redshift_raw = (
                0
                if record.redshift is None
                else max(-2_147_483_648, min(2_147_483_647, int(round(record.redshift * REDSHIFT_SCALE))))
            )

            name_bytes = encode_name(record.name)

            handle.write(
                struct.pack(
                    # 定长部分 23 字节，与文件头注释里的偏移表逐字节对应：
                    # `H h B H H h I B B B i B` = 2+2+1+2+2+2+4+1+1+1+4+1。
                    # `surfbr` 必须是 `B`（uint8）：实测区间 33–134，用 `i` 会白占 3 字节/条
                    # （2068 条 ≈ 6 KB），且与文档写的 +17 偏移不一致，读端会错位。
                    "<HhBHHhIBBBiB",
                    ra_raw,
                    dec_raw,
                    mag_raw,
                    major_raw,
                    minor_raw,
                    angle_raw,
                    max(0, record.distance_kly),
                    record.type_code,
                    record.morphology & 0xFF,
                    surfbr_raw,
                    redshift_raw,
                    len(name_bytes),
                )
            )
            handle.write(name_bytes)

    size_kb = output.stat().st_size / 1024.0
    type_counts = Counter(record.type_code for record in rows)
    print(f"合计: {len(rows)} 个天体，{size_kb:.1f} KB")
    print("类型码分布:", dict(sorted(type_counts.items())))
    print(
        "形态覆盖: 有形态 %d / 未知 %d"
        % (
            sum(1 for record in rows if record.morphology != MORPH_UNKNOWN),
            sum(1 for record in rows if record.morphology == MORPH_UNKNOWN),
        )
    )
    print(
        "表面亮度覆盖: 有 %d / 无 %d"
        % (
            sum(1 for record in rows if record.surface_brightness is not None),
            sum(1 for record in rows if record.surface_brightness is None),
        )
    )
    print(
        "红移覆盖: 非零 %d / 零或缺失 %d"
        % (
            sum(1 for record in rows if record.redshift),
            sum(1 for record in rows if not record.redshift),
        )
    )
    print(
        "距离覆盖: 有 %d / 未知 %d"
        % (
            sum(1 for record in rows if record.distance_kly > 0),
            sum(1 for record in rows if record.distance_kly <= 0),
        )
    )
    write_source_md(len(rows))


def write_source_md(total: int) -> None:
    text = f"""# 深空天体星表（asset 来源与许可）

本目录的 `{ASSET_NAME}` **不是原创数据**，由两份公开天文数据编译而来，
必须履行各自的署名义务。**两份数据都没有被修改实质内容**，只做了筛选与定点编码。

| 数据 | 来源 | 维护者 | 许可证 | 获取日期 |
| --- | --- | --- | --- | --- |
| NGC / IC 深空天体 | OpenNGC <https://github.com/mattiaverga/OpenNGC> | Mattia Verga | **CC BY-SA 4.0** | 2026-11-01 |
| Abell 星系团 | HEASARC <https://heasarc.gsfc.nasa.gov/W3Browse/galaxy-catalog/abell.html> | NASA/GSFC HEASARC（Abell, Corwin & Olowin 1989） | NASA 数据，公共领域 | 2026-11-01 |

运行时文件共 **{total}** 个天体。二进制格式见 `docs/astronomy/deep-sky-catalog.md`。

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
"""
    (ASSET_DIR / "SOURCE.md").write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    sys.exit(main())
