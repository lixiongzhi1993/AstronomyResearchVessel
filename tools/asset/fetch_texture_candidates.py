"""地形贴图候选的预览图抓取（选型用，不进产品）。

做三件事：
1. 从 ambientCG / Poly Haven（CC0）按资产 ID 拉 512 px 预览；
2. 从 Material Maker 材质库（CC0 / CC-BY）拉程序化材质预览；
3. 从 StableMaterials 论文页拉 AI 生成 PBR 的样例渲染。

产物落在 ``.tmp-shots/survey/``。**预览只用于评估**；最终采用的资产必须按原许可
重新下载原图，并在资产目录写 ``SOURCE.md``（URL / 作者 / 许可 / 物理边长 / 处理脚本）。

用法::

    python tools/asset/fetch_texture_candidates.py
"""

import io
import json
import os
import urllib.request

from PIL import Image

OUT_DIR = os.path.join(".tmp-shots", "survey")
USER_AGENT = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"}

# ambientCG：全部 CC0。creationMethod 字段会告诉我们它是扫描还是合成。
AMBIENTCG_IDS = [
    "Gravel022",  # 现用：1.5 m，合成（PBRProcedural）
    "Gravel023",  # 1.5 m，扫描砾石重制（亮）
    "Gravel024",  # 1.5 m，扫描砾石重制（暗）
    "Ground103",  # ~3 m，真扫描：棕土
    "Ground068",  # ~3 m，真扫描：土 + 苔 + 石
    "Ground082L",  # ~3 m，真扫描：林地表土
    "Rocks011",  # ~3 m，合成岩坡
]

# Poly Haven：全部 CC0，8K 实拍扫描。物理边长取自清单页的实测尺寸。
POLYHAVEN_IDS = [
    "gravel_floor",  # 2.25 m
    "clean_pebbles",  # 2.0 m
    "bicolour_gravel",  # 1.9 m
    "sandy_gravel",  # 2.1 m
    "coast_sand_03",  # 3.0 m
    "brown_mud",  # 1.3 m
    "dirt_floor",  # 2.07 m
    "cliff_side",  # 1.83 m
    "aerial_rocks_01",  # 80 m（远景）
    "aerial_grass_rock",  # 15 m（远景）
]

# Material Maker 社区材质：许可逐条写在 https://www.materialmaker.org/material?id=N
MATERIAL_MAKER_IDS = [
    82,  # Dirt 01, CC0
    228,  # Rocky ground, CC0
    153,  # Desert Sand, CC0
    74,  # Forest Ground, CC0
    73,  # Interesting Rock, CC0
    107,  # Simple Red Rock, CC0
    127,  # Hydraulic Erosion 节点本身, CC0
]

# StableMaterials（CVPR 2026）：权重 openrail，样例图只作能力演示。
STABLE_MATERIALS = [
    ("figures/teaser.png", "teaser"),
    ("figures/generation_img/batch_045/render.jpg", "b045"),
    ("figures/generation_img/batch_093/render.jpg", "b093"),
    ("figures/generation_img/batch_046/render.jpg", "b046"),
]

# 用法层对照（macro variation / 视差）——第三方图，仅评估。
USAGE_IMAGES = [
    (
        "ue-macro.png",
        "https://www.worldofleveldesign.com/categories/ue4/images/"
        "034-ue4-landscape-macro-variation-05b.jpg",
    ),
    (
        "parallax_mapping.png",
        "https://learnopengl.com/img/advanced-lighting/parallax_mapping.png",
    ),
    (
        "parallax_mapping_steep_parallax_mapping.png",
        "https://learnopengl.com/img/advanced-lighting/"
        "parallax_mapping_steep_parallax_mapping.png",
    ),
]


def fetch_bytes(url: str, timeout: int = 45) -> bytes:
    """带浏览器 UA 取原始字节；失败直接抛，由调用方决定是否继续。"""
    request = urllib.request.Request(url, headers=USER_AGENT)
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return response.read()


def save_square(name: str, data: bytes, side: int = 512) -> str:
    """统一缩到 side×side 存 PNG，保证对照页每格尺寸一致（贴图本来就是方的）。"""
    image = Image.open(io.BytesIO(data)).convert("RGB").resize((side, side), Image.LANCZOS)
    path = os.path.join(OUT_DIR, name)
    image.save(path)
    return path


def save_contained(name: str, data: bytes, side: int = 512) -> str:
    """等比缩放后放进 side×side 黑底画布；用于宽高比不定的截图（论文配图）。"""
    image = Image.open(io.BytesIO(data)).convert("RGB")
    scale = min(side / image.size[0], side / image.size[1])
    scaled = image.resize(
        (max(1, int(image.size[0] * scale)), max(1, int(image.size[1] * scale))), Image.LANCZOS
    )
    canvas = Image.new("RGB", (side, side), (0, 0, 0))
    canvas.paste(scaled, ((side - scaled.size[0]) // 2, (side - scaled.size[1]) // 2))
    path = os.path.join(OUT_DIR, name)
    canvas.save(path)
    return path


def fetch_ambientcg(asset_id: str) -> dict | None:
    """取 ambientCG 资产的预览图与元数据（边长、生成方式）。"""
    api = (
        f"https://ambientcg.com/api/v2/full_json?id={asset_id}"
        "&include=imageData"
    )
    payload = json.loads(fetch_bytes(api))
    asset = payload["foundAssets"][0]
    path = save_square(f"acg-{asset_id}.png", fetch_bytes(asset["previewImage"]["512-PNG"]))
    return {
        "id": asset_id,
        "name": asset.get("displayName", asset_id),
        # PBRPhotogrammetry = 实拍扫描；PBRProcedural = 合成/重制
        "method": asset.get("creationMethod", "?"),
        "physical_size_m": asset.get("dimensionX", 0),
        "path": path,
    }


def fetch_polyhaven(asset_id: str, manifest: dict) -> dict | None:
    """取 Poly Haven 缩略图；清单缓存见 ``ph_textures.json``。"""
    asset = manifest.get(asset_id)
    if asset is None:
        return None
    base = asset["thumbnail_url"].split("?")[0]
    data = fetch_bytes(f"{base}?width=512&height=512&format=jpg")
    return {
        "id": asset_id,
        "name": asset["name"],
        "method": "photoscanned",
        "physical_size_m": (asset.get("dimensions") or [0])[0],
        "path": save_square(f"ph-{asset_id}.png", data),
    }


def fetch_material_maker(material_id: int) -> dict | None:
    """取 Material Maker 材质预览；大图不存在时退小图。"""
    for suffix in ("_large", ""):
        url = f"https://www.materialmaker.org/data/materials/material_{material_id}{suffix}.webp"
        try:
            data = fetch_bytes(url, timeout=30)
        except Exception:
            continue
        return {"id": material_id, "path": save_square(f"mm-{material_id}.png", data)}
    return None


def main() -> None:
    os.makedirs(OUT_DIR, exist_ok=True)
    catalog: dict = {}

    print("== ambientCG（CC0）==")
    for asset_id in AMBIENTCG_IDS:
        try:
            catalog[asset_id] = fetch_ambientcg(asset_id)
            item = catalog[asset_id]
            print(f"  ok {asset_id:12s} {item['physical_size_m']:>7} m  {item['method']}")
        except Exception as error:  # 单个资产失败不阻塞整批
            print(f"  fail {asset_id}: {error}")

    print("== Poly Haven（CC0）==")
    try:
        manifest = json.loads(fetch_bytes("https://api.polyhaven.com/assets?t=textures"))
    except Exception as error:
        manifest = {}
        print(f"  fail manifest: {error}")
    for asset_id in POLYHAVEN_IDS:
        try:
            item = fetch_polyhaven(asset_id, manifest)
            if item is None:
                print(f"  miss {asset_id}")
                continue
            catalog[asset_id] = item
            print(f"  ok {asset_id:20s} {item['physical_size_m']:>7.1f} m")
        except Exception as error:
            print(f"  fail {asset_id}: {error}")

    print("== Material Maker（材质 CC0/CC-BY）==")
    for material_id in MATERIAL_MAKER_IDS:
        item = fetch_material_maker(material_id)
        print(("  ok " if item else "  fail ") + str(material_id))

    print("== StableMaterials（AI 生成，权重 openrail）==")
    for relative, name in STABLE_MATERIALS:
        try:
            url = f"https://arxiv.org/html/2406.09293v3/{relative}"
            save_contained(f"sm-{name}.png", fetch_bytes(url))
            print(f"  ok {name}")
        except Exception as error:
            print(f"  fail {name}: {error}")

    print("== 用法层对照图（第三方，仅评估）==")
    for name, url in USAGE_IMAGES:
        try:
            with open(os.path.join(OUT_DIR, name), "wb") as handle:
                handle.write(fetch_bytes(url))
            print(f"  ok {name}")
        except Exception as error:
            print(f"  fail {name}: {error}")

    with open(os.path.join(OUT_DIR, "meta.json"), "w", encoding="utf-8") as handle:
        json.dump(catalog, handle, ensure_ascii=False, indent=1)
    print("完成：预览在", OUT_DIR)


if __name__ == "__main__":
    main()
