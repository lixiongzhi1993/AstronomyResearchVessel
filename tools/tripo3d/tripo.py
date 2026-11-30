#!/usr/bin/env python3
"""SpaceTraveler 模型资产生成工具（Tripo3D v3）。

只依赖 Python 3.9+ 标准库，不需要 pip install，不需要 Android Studio / Gradle 就能跑。

常用：
    python tools/tripo3d/tripo.py balance
    python tools/tripo3d/tripo.py presets
    python tools/tripo3d/tripo.py batch --preset ship --dry-run
    python tools/tripo3d/tripo.py batch --preset ship --only console,hatch
    python tools/tripo3d/tripo.py generate --preset ship --item console --variants 3
    python tools/tripo3d/tripo.py validate out/ship/*/*.glb
    python tools/tripo3d/tripo.py manifest
"""

from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import os
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

sys.path.insert(0, str(Path(__file__).resolve().parent))

from tripo_client import (  # noqa: E402
    DEFAULT_BASES,
    AuthError,
    InsufficientCreditError,
    TripoClient,
    TripoError,
    resolve_proxy,
    sha256_file,
)
import validate_glb  # noqa: E402

TOOL_DIR = Path(__file__).resolve().parent
PRESET_DIR = TOOL_DIR / "presets"
# 预置里的参考图按仓库根目录写相对路径（例：docs/resources/starship/02.png），
# 这样从任意 cwd 跑都能找到，不必把路径写死成绝对路径。
REPO_ROOT = TOOL_DIR.parents[1]

# 本项目的默认预算。改这里之前先想清楚：2000 个单位会同时在场。
PROJECT_DEFAULTS = {
    "max_triangles": 3000,
    "max_materials": 1,
    "max_texture": 1024,
}

TERMINAL_FAILED = {"failed", "cancelled", "banned", "expired"}

# image-to-model 允许的参数（P 系列官方文档，2026-11-05 核实）。
# 与 text-to-model 不同：这个接口**没有** prompt / negative_prompt，
# 多传一个未列出的字段就是一次 400。所以图生模式要按白名单过滤参数。
IMAGE_TASK_KEYS = (
    "model",
    "face_limit",
    "texture",
    "pbr",
    "texture_quality",
    "texture_version",
    "quad",
    "model_seed",
    "texture_seed",
)

# multiview-to-model（H 系列，2026-11 官方文档）允许的字段。
# 同样没有 prompt / negative_prompt：多视图的形体由四张图决定，多传字段只会 400。
MULTIVIEW_TASK_KEYS = (
    "model",
    "face_limit",
    "texture",
    "pbr",
    "texture_quality",
    "texture_version",
    "geometry_quality",
    "texture_alignment",
    "delight",
    "auto_size",
    "quad",
    "smart_low_poly",
    "compress",
    "export_uv",
    "model_seed",
    "texture_seed",
)

# 多视图的合法视角键。front 必填、至少两张，这是官方硬约束，不是我们的偏好。
MULTIVIEW_VIEW_KEYS = ("front", "left", "back", "right")

# /models/texture（重新贴图）允许的字段。`model` 在这里是**贴图模型**版本，
# 与几何模型版本解耦——两者混用是 1004 报错的常见来源。
TEXTURE_TASK_KEYS = (
    "model",
    "texture_prompt",
    "texture_quality",
    "texture_alignment",
    "texture_seed",
    "pbr",
    "bake",
    "delight",
    "compress",
    "part_names",
    "texture",
)

# --------------------------------------------------------------------- 配置


def load_dotenv(path: Path) -> None:
    """极简 .env 读取，不覆盖已存在的环境变量。"""
    if not path.is_file():
        return
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        key = key.strip()
        value = value.strip().strip('"').strip("'")
        if key and key not in os.environ:
            os.environ[key] = value


def resolve_paths(args: argparse.Namespace) -> Dict[str, Path]:
    out_dir = Path(args.out or os.environ.get("TRIPO_OUT_DIR") or (TOOL_DIR / "out")).resolve()
    manifest = Path(args.manifest or (TOOL_DIR / "manifest.json")).resolve()
    return {"out": out_dir, "manifest": manifest}


def load_manifest(path: Path) -> Dict[str, Any]:
    if path.is_file():
        data = json.loads(path.read_text(encoding="utf-8"))
        data.setdefault("assets", {})
        return data
    return {"version": 1, "assets": {}}


def save_manifest(path: Path, manifest: Dict[str, Any]) -> None:
    """原子写 manifest：先写同目录临时文件，再整体替换。

    为什么不直接 `path.write_text(...)`：在带云同步属性（PINNED / UNPINNED）的文件上，
    Windows 偶发让「截断写」返回 `OSError: [Errno 22] Invalid argument`，
    而生成任务此时已经花了额度、产物已下载好，manifest 却写不进去 —— 记录直接丢。
    2026-11-29 实测两次复现（`vehicle/hover_car/v1` 的两次收尾都挂在同一行）。
    临时文件 + os.replace 绕开截断写，顺带保证中途崩溃不会留下被截断的 manifest。
    """
    payload = json.dumps(manifest, ensure_ascii=False, indent=2) + "\n"
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    # newline="\n" 写死：Windows 默认会把 \n 转成 \r\n，整份 manifest 在 git 里就变成"全改"
    tmp.write_text(payload, encoding="utf-8", newline="\n")
    try:
        os.replace(tmp, path)
    except OSError:
        # 替换失败（文件被别的进程占用）时退回直接写，至少别把记录丢掉
        path.write_text(payload, encoding="utf-8", newline="\n")
        tmp.unlink(missing_ok=True)


def make_client(dry_run: bool) -> Optional[TripoClient]:
    if dry_run:
        return None
    load_dotenv(TOOL_DIR / ".env")
    key = os.environ.get("TRIPO_API_KEY", "").strip()
    if not key:
        raise SystemExit(
            "缺少 API Key。\n"
            "  1) 复制 tools/tripo3d/.env.example 为 tools/tripo3d/.env，填入 TRIPO_API_KEY\n"
            "  2) 或设置环境变量 TRIPO_API_KEY"
        )
    if key.startswith("tcli_"):
        raise SystemExit(
            "当前配置的是 client_id（tcli_ 开头），API 只接受 secret key（tsk_ 开头）。\n"
            "  请到 Tripo 控制台的「API 密钥」页面创建或复制 secret key，写入 tools/tripo3d/.env 的 TRIPO_API_KEY。"
        )
    return TripoClient(key, os.environ.get("TRIPO_BASE_URL") or None)


# --------------------------------------------------------------------- 预置


def load_preset(name_or_path: str) -> Dict[str, Any]:
    candidate = PRESET_DIR / f"{name_or_path}.json"
    if not candidate.is_file():
        candidate = Path(name_or_path)
    if not candidate.is_file():
        raise SystemExit(f"找不到预置文件：{name_or_path}（已查找 {PRESET_DIR} 与当前目录）")
    data = json.loads(candidate.read_text(encoding="utf-8"))
    data["_source"] = str(candidate)
    return data


def build_prompt(preset: Dict[str, Any], subject: str) -> str:
    style = (preset.get("style_suffix") or "").strip()
    return f"{subject.strip()}, {style}" if style else subject.strip()


def stable_seed(text: str) -> int:
    """确定性 seed：同一 prompt 重跑得到同一模型，避免重复烧额度。"""
    return int(hashlib.sha256(text.encode("utf-8")).hexdigest()[:8], 16) % 2_147_483_647 + 1


# 各几何模型的 face_limit 合法区间（来自官方文档，2026-11）。
# 超出区间 API 直接 400，但那样要等一次网络往返才知道，且错误信息是 code=1004 不指明参数。
FACE_LIMIT_RANGES = {
    "P1-20260311": (50, 20_000),
    "P2-20260801": (48, 50_000),  # quad=true 时上限降到 25,000，见 _validate_task_params
    "v2.5-20250123": (48, 50_000),
    "v3.0-20250812": (48, 1_000_000),
    "v3.1-20260211": (48, 1_500_000),
}

# 需要显式指定 model 的接口系列：H 系列与 P 系列都必填（不传就是 400）
GEOMETRY_MODEL_REQUIRED = True

# texture_quality=fast 只在新贴图模型上可用，其它版本会返回 1004
FAST_TEXTURE_VERSION = "v3.5-20260815"


def _validate_task_params(params: Dict[str, Any]) -> None:
    """在花钱之前拦掉必然 400 的参数组合。错一次就是一次任务额度的浪费。"""
    model = params.get("model")
    if GEOMETRY_MODEL_REQUIRED and not model:
        raise SystemExit(
            "缺少 model 参数：Tripo v3 的 text-to-model 必须显式指定几何模型。\n"
            "  预置默认是 P2-20260801；命令行用 --model 覆盖。"
        )
    face_limit = params.get("face_limit")
    bounds = FACE_LIMIT_RANGES.get(str(model))
    if face_limit is not None and bounds is not None:
        low, high = bounds
        if params.get("quad"):
            high = min(high, 25_000)
        if not (low <= int(face_limit) <= high):
            raise SystemExit(
                f"face_limit={face_limit} 超出 {model} 的合法区间 [{low}, {high}]"
                + ("（quad=true 时上限 25000）" if params.get("quad") else "")
            )
    if params.get("texture_quality") == "fast":
        version = params.get("texture_version")
        if version and version != FAST_TEXTURE_VERSION:
            raise SystemExit(
                f"texture_quality=fast 只支持 texture_version={FAST_TEXTURE_VERSION}，当前是 {version}"
            )
        params.setdefault("texture_version", FAST_TEXTURE_VERSION)


def task_params(args: argparse.Namespace, preset: Dict[str, Any], item: Dict[str, Any], seed: int) -> Dict[str, Any]:
    defaults = dict(preset.get("defaults") or {})
    merged = {**defaults}
    if item.get("face_limit") is not None:
        merged["face_limit"] = item["face_limit"]
    if args.model:
        merged["model"] = args.model
    if args.face_limit:
        merged["face_limit"] = args.face_limit
    if args.texture is not None:
        merged["texture"] = args.texture
    if args.pbr is not None:
        merged["pbr"] = args.pbr
    if args.texture_quality:
        merged["texture_quality"] = args.texture_quality
    if args.texture_version:
        merged["texture_version"] = args.texture_version
    if args.quad:
        merged["quad"] = True
    if args.texture_size:
        merged["_texture_size_hint"] = args.texture_size

    merged["model_seed"] = args.seed if args.seed is not None else seed
    merged["texture_seed"] = merged["model_seed"] + 7
    merged.pop("_texture_size_hint", None)
    _validate_task_params(merged)
    return merged


# --------------------------------------------------------------------- 生成


def plan_entry(
    args: argparse.Namespace,
    preset: Dict[str, Any],
    item: Dict[str, Any],
    variant: int,
) -> Dict[str, Any]:
    subject = item.get("subject") or item["name"]
    prompt = build_prompt(preset, subject)
    seed_source = f"{preset.get('name', '')}|{prompt}|{variant}"
    seed = stable_seed(seed_source)
    params = task_params(args, preset, item, seed)
    params["prompt"] = prompt
    negative = item.get("negative_prompt") or preset.get("negative_prompt")
    if negative:
        params["negative_prompt"] = negative

    # 参考图模式（image-to-model）：prompt / negative_prompt 不在该接口的参数表里，
    # 留着只会换来一次 400；图生模型只认白名单字段 + input（file_token，生成时才上传）。
    reference_image = getattr(args, "image", None) or item.get("reference_image") or preset.get("reference_image")
    source_image = None
    if reference_image:
        image_path = Path(reference_image)
        if not image_path.is_absolute() and not image_path.is_file():
            image_path = REPO_ROOT / image_path
        if not image_path.is_file():
            raise SystemExit(f"参考图不存在：{reference_image}")
        params = {key: value for key, value in params.items() if key in IMAGE_TASK_KEYS}
        source_image = {"path": str(image_path), "sha256": sha256_file(image_path)}

    return {
        "category": preset.get("name") or preset.get("category") or "misc",
        "name": item["name"],
        "variant": variant,
        "prompt": prompt,
        "negative_prompt": negative,
        "params": params,
        "source_image": source_image,
        "target_size_m": item.get("size_m") or item.get("height_m") or preset.get("size_m") or preset.get("height_m"),
        # 目标尺寸量的是哪一个包围盒轴：竖直部件用 y（高度），飞船整机用 z（长度）。
        # 不写死 y 是因为横放的飞船 y 只有半米，按 y 算会把 12 m 的船放大成 24 m。
        "target_axis": item.get("target_axis") or preset.get("target_axis") or "y",
        # 同一份几何可能有多个用途（例如整机 12 m、舱内标定替身 19 cm），
        # 这里记全，导入侧按用途各自取 scale，不必重新生成。
        "size_targets_m": item.get("size_targets_m") or {},
        "budget": {
            "max_triangles": item.get("max_triangles")
            or preset.get("max_triangles")
            or PROJECT_DEFAULTS["max_triangles"],
            "max_materials": PROJECT_DEFAULTS["max_materials"],
            "max_texture": PROJECT_DEFAULTS["max_texture"],
        },
        "tags": item.get("tags", []),
    }


def dedupe_key(entry: Dict[str, Any]) -> str:
    payload = {
        "prompt": entry["prompt"],
        "negative_prompt": entry.get("negative_prompt"),
        "params": {k: v for k, v in entry["params"].items() if k not in ("prompt", "negative_prompt")},
    }
    # 换参考图必须算另一份资产；否则去重会把「同一段 prompt 的另一个造型」当成已生成
    if entry.get("source_image"):
        payload["source_image_sha256"] = entry["source_image"]["sha256"]
    # 多视图重建同理：视角图换了就是另一份几何，不能被当成「参数一致」跳过
    if entry.get("views"):
        payload["views_sha256"] = {view: item["sha256"] for view, item in entry["views"].items()}
    if entry.get("texture_prompt"):
        payload["texture_prompt"] = entry["texture_prompt"]
    return hashlib.sha256(json.dumps(payload, sort_keys=True, ensure_ascii=False).encode()).hexdigest()[:16]


def asset_id(entry: Dict[str, Any]) -> str:
    return f"{entry['category']}/{entry['name']}/v{entry['variant']}"


def generate_one(
    client: Optional[TripoClient],
    entry: Dict[str, Any],
    paths: Dict[str, Path],
    manifest: Dict[str, Any],
    *,
    dry_run: bool,
    skip_existing: bool,
    max_credits: Optional[float],
    timeout: float,
) -> Dict[str, Any]:
    aid = asset_id(entry)
    key = dedupe_key(entry)
    existing = manifest["assets"].get(aid)

    if skip_existing and existing and existing.get("dedupe_key") == key:
        glb = existing.get("files", {}).get("glb")
        if glb and (Path(glb) if Path(glb).is_absolute() else TOOL_DIR / glb).is_file():
            print(f"[skip] {aid}（已存在且参数一致，不重复消耗额度）")
            return {"id": aid, "status": "skipped"}

    if dry_run:
        print(f"[dry-run] {aid}")
        print(f"          prompt: {entry['prompt']}")
        if entry.get("source_image"):
            print(f"          image: {entry['source_image']['path']} (sha256 {entry['source_image']['sha256'][:12]}…)")
        print(f"          params: {json.dumps(entry['params'], ensure_ascii=False)}")
        if entry.get("target_size_m"):
            print(f"          target size: {entry['target_size_m']} m along {entry.get('target_axis', 'y')}")
        for role, size_m in (entry.get("size_targets_m") or {}).items():
            print(f"          target size [{role}]: {size_m} m along {entry.get('target_axis', 'y')}")
        return {"id": aid, "status": "planned"}

    assert client is not None

    if max_credits is not None:
        bal = client.balance()
        available = float(bal.get("balance", 0)) - float(bal.get("frozen", 0))
        if available < max_credits:
            raise SystemExit(f"可用额度 {available} 低于阈值 {max_credits}，已中止")

    print(f"[gen ] {aid}")
    if entry.get("source_image"):
        # 图生模型先传图换 file_token；上传本身不计生成额度，但失败要立刻停下
        file_token = client.upload(Path(entry["source_image"]["path"]))
        entry["params"]["input"] = file_token
        print(f"       input: {entry['source_image']['path']} -> {file_token}")
        task_id = client.image_to_model(entry["params"])
    else:
        task_id = client.text_to_model(entry["params"])
    print(f"       task: {task_id}")

    last = {"progress": -1}

    def on_progress(status: str, progress: Optional[int], _task: Dict[str, Any]) -> None:
        if progress is not None and progress != last["progress"]:
            last["progress"] = progress
            print(f"       {status} {progress}%", flush=True)

    task = client.wait(task_id, timeout=timeout, on_progress=on_progress)
    output = task.get("output") or {}
    model_url = output.get("model_url")
    if not model_url:
        raise TripoError(f"任务 {task_id} 成功但没有 model_url", payload=task)

    category_dir = paths["out"] / entry["category"] / entry["name"]
    glb_path = category_dir / f"v{entry['variant']}.glb"
    return finalize_output(
        entry=entry,
        client=client,
        task=task,
        task_id=task_id,
        paths=paths,
        manifest=manifest,
        glb_path=glb_path,
    )


def finalize_output(
    *,
    entry: Dict[str, Any],
    client: TripoClient,
    task: Dict[str, Any],
    task_id: str,
    paths: Dict[str, Path],
    manifest: Dict[str, Any],
    glb_path: Path,
) -> Dict[str, Any]:
    """把任务产物落到磁盘、跑预算校验、写 manifest —— 所有生成路径共用这一段。

    单独抽出来是因为「多视图重建 / 重新贴图」与「文生 / 图生」的差别只在
    「怎么拿到 task_id」，拿到之后的下载、校验、记账必须完全一致：
    任何一条路径漏了校验，就会有资产绕过预算门进 manifest。
    """
    output = task.get("output") or {}
    model_url = output.get("model_url")
    if not model_url:
        raise TripoError(f"任务 {task_id} 成功但没有 model_url", payload=task)

    aid = asset_id(entry)
    key = dedupe_key(entry)
    category_dir = glb_path.parent
    digest = client.download(model_url, glb_path, verify_glb=True)

    preview_rel = None
    preview_url = output.get("rendered_image_url")
    if preview_url:
        preview_path = category_dir / f"v{entry['variant']}_preview.png"
        try:
            client.download(preview_url, preview_path)
            preview_rel = rel(preview_path)
        except Exception as exc:  # 预览只是辅助，不阻断主流程
            print(f"[warn] 预览下载失败：{exc}")

    info = validate_glb.inspect(glb_path)
    problems = validate_glb.check(
        info,
        max_triangles=entry["budget"]["max_triangles"],
        # 不传 expect_height_m：Tripo 产出的原始尺寸与目标高度本来就不一致，
        # 尺度由 manifest 的 spatial.scale 在导入侧补偿。拿原始高度比目标高度
        # 会让每个资产都报一条无意义 WARN，真正该看的告警就被淹掉了。
        expect_height_m=None,
        max_materials=entry["budget"]["max_materials"],
        max_texture=entry["budget"]["max_texture"],
        allow_skin=False,
    )
    if not info.get("size_m"):
        # 没有包围盒就算不出 spatial.scale，导入侧无法落位——这条是真问题
        problems.append("模型没有 POSITION 包围盒，无法计算 spatial.scale")
    else:
        # 横放的飞船每次生成的朝向可能不同：如果 target_axis 指的那条边不是最长边，
        # 说明 scale 会按宽度（而不是长度）放大，12 m 的船会变成 14 m。
        axis_index = {"x": 0, "y": 1, "z": 2}.get(entry.get("target_axis") or "y", 1)
        size = info["size_m"]
        longest = max(range(3), key=lambda i: size[i])
        if longest != axis_index:
            problems.append(
                f"最长轴是 {'xyz'[longest]}（{size[longest]:.3f} m），"
                f"与 target_axis={entry.get('target_axis')} 不一致：scale 会按另一条边放大"
            )
    for problem in problems:
        print(f"[warn] {aid}: {problem}")

    normalized = scale_block(info, entry.get("target_size_m"), entry.get("target_axis") or "y")
    spatial_variants = {
        role: scale_block(info, size_m, entry.get("target_axis") or "y")
        for role, size_m in (entry.get("size_targets_m") or {}).items()
    }

    record = {
        "id": aid,
        "category": entry["category"],
        "name": entry["name"],
        "variant": entry["variant"],
        "tags": entry.get("tags", []),
        "dedupe_key": key,
        "prompt": entry["prompt"],
        "negative_prompt": entry.get("negative_prompt"),
        "source_image": entry.get("source_image"),
        "params": entry["params"],
        "task_id": task_id,
        "task_type": task.get("type"),
        "credits": task.get("credits_consumed"),
        "files": {"glb": rel(glb_path), "preview": preview_rel},
        "sha256": digest,
        "metrics": {
            "triangles": info["triangles"],
            "materials": info["materials"],
            "textures": info["textures"],
            "texture_sizes": info["texture_sizes"],
            "size_m": info["size_m"],
            "skins": info["skins"],
            "animations": info["animations"],
        },
        "spatial": normalized,
        "spatial_variants": spatial_variants,
        "warnings": problems,
        "created_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }
    # 派生任务（多视图重建 / 重新贴图）要能追溯「是从哪份资产、哪组输入图来的」，
    # 否则下一次没人知道 v2 为什么和 v1 不一样
    for extra_key in ("views", "pipeline", "derived_from", "parent_asset", "texture_params"):
        if entry.get(extra_key):
            record[extra_key] = entry[extra_key]
    manifest["assets"][aid] = record
    save_manifest(paths["manifest"], manifest)
    print(
        f"[ok  ] {aid} -> {record['files']['glb']} "
        f"({info['triangles']} tris, {fmt_size(info['size_m'])}, credits={task.get('credits_consumed')})"
    )
    for role, block in spatial_variants.items():
        print(
            f"       spatial[{role}]: scale={block['scale']} "
            f"pivot_bottom_offset_m={block['pivot_bottom_offset_m']} "
            f"(target {block['target_size_m']} m along {block['target_axis']})"
        )
    return {"id": aid, "status": "generated", "record": record}


def scale_block(
    info: Dict[str, Any],
    target_size_m: Optional[float],
    target_axis: str = "y",
) -> Dict[str, Any]:
    """把「目标尺寸」换算成引擎侧要用的缩放与底部偏移，避免为了对齐再花一次 convert 额度。

    本项目没有 Unity：GLB 与 USD 都以米为单位，这里算出的 scale 直接用于 Spatial Editor
    导入时缩放，pivot_bottom_offset_m 用于把原点挪到物体底部（便于按真实地面/桌面落位）。

    target_axis 决定拿包围盒哪一轴去比目标尺寸：y = 高度（竖直部件），
    z = 长度（横放飞船）。飞船按 y 算会得到两倍大的缩放（实测 0.97×0.50×1.00 m 的整机，
    y 只有长度的一半）。
    """
    size = info.get("size_m")
    if not size:
        return {"scale": 1.0, "pivot_bottom_offset_m": 0.0, "target_size_m": target_size_m, "target_axis": target_axis}
    axis_index = {"x": 0, "y": 1, "z": 2}.get(target_axis, 1)
    extent = size[axis_index] or 1.0
    scale = 1.0
    if target_size_m:
        scale = round(target_size_m / extent, 4)
    bbox_min_y = (info.get("bbox_min") or [0, 0, 0])[1]
    return {
        "scale": scale,
        "pivot_bottom_offset_m": round(-bbox_min_y * scale, 4),
        "target_size_m": target_size_m,
        "target_axis": target_axis,
        "note": "导入 Spatial Editor 时按 scale 缩放；Y 位移 += pivot_bottom_offset_m 使原点落在底部",
    }


def rel(path: Path) -> str:
    try:
        return str(Path(path).resolve().relative_to(TOOL_DIR))
    except ValueError:
        return str(Path(path).resolve())


def absolute_asset_path(record: Dict[str, Any]) -> Optional[Path]:
    """把 manifest 里记录的 `files.glb`（可能是相对 TOOL_DIR 的相对路径）还原成绝对路径。"""
    glb = (record.get("files") or {}).get("glb")
    if not glb:
        return None
    path = Path(glb)
    if not path.is_absolute():
        path = TOOL_DIR / path
    return path.resolve() if path.is_file() else None


def resolve_view_target(args: argparse.Namespace) -> Optional[Path]:
    """决定「看哪一个模型」：显式 --path > 显式 --asset > manifest 里最新生成的一个。

    优先级这样排是因为：生成刚结束时人想看的就是刚产出的那份，而历史资产要点名。
    """
    explicit = getattr(args, "path", None)
    if explicit:
        path = Path(explicit)
        if not path.is_absolute() and not path.is_file():
            path = REPO_ROOT / explicit
        if not path.is_file():
            raise SystemExit(f"模型文件不存在：{explicit}")
        return path.resolve()

    paths = resolve_paths(args)
    manifest = load_manifest(paths["manifest"])
    assets = manifest.get("assets") or {}
    if not assets:
        return None

    wanted = getattr(args, "asset", None)
    if wanted:
        record = assets.get(wanted)
        if record is None:
            # 允许省略版本号：`starship/hull` → `starship/hull/v1`
            matches = [key for key in assets if key == wanted or key.rsplit("/", 1)[0] == wanted]
            if len(matches) == 1:
                record = assets[matches[0]]
            elif len(matches) > 1:
                raise SystemExit(f"{wanted} 匹配到多个版本：{', '.join(sorted(matches))}")
        if record is None:
            raise SystemExit(f"manifest 里没有资产 {wanted}。可用：{', '.join(sorted(assets))}")
        path = absolute_asset_path(record)
        if path is None:
            raise SystemExit(f"资产 {wanted} 记录的文件已不在磁盘上")
        return path

    newest = max(
        assets.values(),
        key=lambda record: record.get("created_at") or "",
    )
    return absolute_asset_path(newest)


def open_model_viewer(model_path: Optional[Path], *, port: int, open_browser: bool = True) -> Optional[str]:
    """调起模型查看器（见 tools/model-viewer/serve.py）；失败只提示，不影响生成结果。

    这里按文件路径加载 serve.py，而不是 `import serve`：`serve` 这个名字太通用，
    放进 sys.path 可能撞上别处的同名模块。
    """
    serve_path = REPO_ROOT / "tools" / "model-viewer" / "serve.py"
    if not serve_path.is_file():
        print("[view  ] 找不到 tools/model-viewer/serve.py，跳过打开查看器")
        return None

    module_name = "spacetraveler_model_viewer_serve"
    if module_name not in sys.modules:
        spec = importlib.util.spec_from_file_location(module_name, serve_path)
        if spec is None or spec.loader is None:
            print("[view  ] 无法载入查看器服务，跳过")
            return None
        module = importlib.util.module_from_spec(spec)
        sys.modules[module_name] = module
        spec.loader.exec_module(module)
    module = sys.modules[module_name]

    return module.launch(
        str(model_path) if model_path else None,
        start_port=port,
        open_browser=open_browser,
    )


def viewer_after_generation(statuses: List[Dict[str, Any]], args: argparse.Namespace) -> None:
    """生成成功后自动打开查看器，让人先看模型再决定接不接进项目。

    只在真的产出了新文件时打开：`--dry-run`、全部跳过、有失败都不打扰。
    """
    if getattr(args, "dry_run", False) or not getattr(args, "view", True):
        return
    generated = [s for s in statuses if s.get("status") == "generated"]
    if not generated:
        return
    target = absolute_asset_path(generated[-1]["record"])
    open_model_viewer(target, port=getattr(args, "view_port", 8777))


def fmt_size(size: Optional[List[float]]) -> str:
    if not size:
        return "未知尺寸"
    return f"{size[0]:.3f}x{size[1]:.3f}x{size[2]:.3f} m"


# --------------------------------------------------------------------- 命令


def cmd_doctor(args: argparse.Namespace) -> int:
    """不消耗额度地体检：Python、配置、密钥格式、代理、两个区域的鉴权与余额。

    关键点：连通性用**真实鉴权请求**判定，不用 socket 探端口。
    国际站被 DNS 污染时 TCP 连不上会误报成「网络不通」，
    而真正的判据是「这个区域的 API 是否认这条 Key」。
    """
    import platform

    load_dotenv(TOOL_DIR / ".env")
    problems = 0
    warnings = 0

    print(f"Python      : {platform.python_version()} ({platform.system()})")
    if sys.version_info < (3, 9):
        print("  [FAIL] 需要 Python 3.9+")
        problems += 1

    key = os.environ.get("TRIPO_API_KEY", "").strip()
    if not key:
        print("API Key     : [FAIL] 未配置 TRIPO_API_KEY")
        problems += 1
    elif key.startswith("tcli_"):
        print("API Key     : [FAIL] 这是 client_id（tcli_），不是 secret key（tsk_）")
        problems += 1
    elif not key.startswith("tsk_"):
        print(f"API Key     : [WARN] 前缀不是 tsk_（实际 {key[:5]}...）")
        warnings += 1
    else:
        print(f"API Key     : ok ({key[:8]}...{key[-4:]})")

    client_id = os.environ.get("TRIPO_CLIENT_ID", "").strip()
    if client_id:
        # client_id 只用于对账，不参与鉴权：这里只做格式提示，不当作问题
        mark = "ok" if client_id.startswith("tcli_") else "WARN 前缀不是 tcli_"
        print(f"Client ID   : {mark} ({client_id[:9]}...{client_id[-4:]})")

    proxy = resolve_proxy()
    print(f"代理        : {proxy or '直连（未使用代理）'}")

    configured = (os.environ.get("TRIPO_BASE_URL") or "").strip()
    bases = [configured] if configured else list(DEFAULT_BASES)
    authed_base: Optional[str] = None
    auth_failures: List[str] = []
    for base in bases:
        client = TripoClient(key, base, proxy=proxy) if key.startswith("tsk_") else None
        if client is None:
            break
        try:
            data = client.balance()
        except AuthError as exc:
            print(f"鉴权        : {base} 拒绝（Key 属于另一个站点）")
            auth_failures.append(f"{base}: {exc}")
            continue
        except InsufficientCreditError as exc:
            # 额度为 0 时是 403+2010，仍然算「鉴权通过」
            print(f"鉴权        : {base} 通过（额度不足：{exc}）")
            authed_base = base
            warnings += 1
            break
        except TripoError as exc:
            print(f"鉴权        : {base} 不可达（{exc}）")
            auth_failures.append(f"{base}: {exc}")
            continue
        authed_base = base
        bal = float(data.get("balance", 0))
        frozen = data.get("frozen")
        print(f"鉴权        : {base} 通过")
        print(f"额度        : 可用 {bal:.2f} / 冻结 {frozen}")
        if bal <= 0:
            print("              [WARN] 额度为 0：鉴权是通的，但无法创建生成任务，需先充值")
            warnings += 1
        break

    if authed_base is None:
        print("  [FAIL] 两个站点都没有通过鉴权；见上面的逐站输出")
        for line in auth_failures:
            print(f"         {line}")
        if proxy is None and any(".ai" in base for base in bases):
            print("         国内网络访问国际站需要代理：设置 TRIPO_PROXY=http://127.0.0.1:7897")
        problems += 1

    presets = sorted(PRESET_DIR.glob("*.json"))
    total_items = 0
    for path in presets:
        total_items += len(json.loads(path.read_text(encoding="utf-8")).get("items", []))
    print(f"预置        : {len(presets)} 组 / {total_items} 条目")
    print(f"输出目录    : {resolve_paths(args)['out']}")
    print(f"manifest    : {resolve_paths(args)['manifest']}")

    summary = "体检通过" if problems == 0 and warnings == 0 else (
        f"发现 {problems} 个问题" + (f"，{warnings} 个告警" if warnings else "")
        if problems else f"可用，但有 {warnings} 个告警"
    )
    print(f"\n{summary}")
    return 1 if problems else 0


def cmd_balance(args: argparse.Namespace) -> int:
    client = make_client(False)
    data = client.balance()
    balance = float(data.get("balance", 0))
    frozen = float(data.get("frozen", 0))
    print(f"可用额度: {balance:.2f}  ({client.base_url})")
    print(f"冻结额度: {frozen:.2f}")
    if args.json:
        print(json.dumps(data, ensure_ascii=False))
    if balance <= 0:
        # 余额为 0 时鉴权是通过的，必须说清楚，否则会被误认为 Key 有问题
        print(
            "\n注意：Key 有效（鉴权通过），但账户额度为 0，无法创建生成任务。\n"
            "      到 Tripo 控制台充值后再生成；dry-run 与 validate 不消耗额度，可照常使用。",
            file=sys.stderr,
        )
        return 3
    return 0


def cmd_presets(args: argparse.Namespace) -> int:
    files = sorted(PRESET_DIR.glob("*.json"))
    if not files:
        print("没有找到预置文件")
        return 0
    for path in files:
        data = json.loads(path.read_text(encoding="utf-8"))
        items = data.get("items", [])
        print(f"{path.stem:14s} {len(items):2d} 项   {(data.get('description') or '').strip()}")
        for item in items:
            detail = []
            if item.get("height_m"):
                detail.append(f"h={item['height_m']}m")
            if item.get("face_limit"):
                detail.append(f"faces={item['face_limit']}")
            suffix = f"  ({', '.join(detail)})" if detail else ""
            print(f"    - {item['name']}{suffix}")
    return 0


def cmd_generate(args: argparse.Namespace) -> int:
    preset = load_preset(args.preset)
    items = [i for i in preset.get("items", []) if i["name"] == args.item]
    if not items:
        names = ", ".join(i["name"] for i in preset.get("items", []))
        raise SystemExit(f"预置 {args.preset} 里没有 '{args.item}'。可用：{names}")
    item = items[0]

    client = make_client(args.dry_run)
    paths = resolve_paths(args)
    manifest = load_manifest(paths["manifest"])

    statuses = []
    for variant in range(1, args.variants + 1):
        entry = plan_entry(args, preset, item, variant)
        statuses.append(
            generate_one(
                client,
                entry,
                paths,
                manifest,
                dry_run=args.dry_run,
                skip_existing=not args.force,
                max_credits=args.min_credits,
                timeout=args.timeout,
            )
        )
    return summarize(statuses, args)


def cmd_batch(args: argparse.Namespace) -> int:
    preset = load_preset(args.preset)
    items = list(preset.get("items", []))
    if args.only:
        wanted = {name.strip() for name in args.only.split(",") if name.strip()}
        items = [i for i in items if i["name"] in wanted]
        missing = wanted - {i["name"] for i in items}
        if missing:
            raise SystemExit(f"预置中不存在：{', '.join(sorted(missing))}")
    if not items:
        raise SystemExit("没有可生成的条目")

    client = make_client(args.dry_run)
    paths = resolve_paths(args)
    manifest = load_manifest(paths["manifest"])

    if not args.dry_run:
        bal = client.balance()
        available = float(bal.get("balance", 0)) - float(bal.get("frozen", 0))
        print(f"当前可用额度 {available:.2f}")
        if args.min_credits is not None and available < args.min_credits:
            raise SystemExit(f"可用额度低于阈值 {args.min_credits}，已中止")

    statuses = []
    for item in items:
        for variant in range(1, args.variants + 1):
            entry = plan_entry(args, preset, item, variant)
            statuses.append(
                generate_one(
                    client,
                    entry,
                    paths,
                    manifest,
                    dry_run=args.dry_run,
                    skip_existing=not args.force,
                    max_credits=None,
                    timeout=args.timeout,
                )
            )
    return summarize(statuses, args)


def cmd_reconstruct(args: argparse.Namespace) -> int:
    """按四视图重建几何；给了贴图提示词时，紧接着给新几何重新贴图。

    为什么单独一条命令而不是塞进 `generate`：这条路径的输入是**图片集**而不是 prompt，
    而且能两级串联（几何 → 贴图）。混进 generate 会让「prompt 决定几何」这条已有认知失效，
    manifest 里也分不清造型到底由什么决定。
    """
    preset = load_preset(args.preset)
    items = [i for i in preset.get("items", []) if i["name"] == args.item]
    if not items:
        names = ", ".join(i["name"] for i in preset.get("items", []))
        raise SystemExit(f"预置 {args.preset} 里没有 '{args.item}'。可用：{names}")
    item = items[0]

    # 视角：front 必填且至少两张，这是 API 硬约束；在这里拦掉比等一次 400 便宜
    views: Dict[str, Dict[str, str]] = {}
    for view in MULTIVIEW_VIEW_KEYS:
        raw = getattr(args, view, None)
        if not raw:
            continue
        path = Path(raw)
        if not path.is_absolute() and not path.is_file():
            path = REPO_ROOT / raw
        if not path.is_file():
            raise SystemExit(f"视角图不存在：{raw}")
        views[view] = {"path": str(path), "sha256": sha256_file(path)}
    if "front" not in views:
        raise SystemExit("缺少 --front：多视图重建的正面图不可省略")
    if len(views) < 2:
        raise SystemExit("至少需要两张视角图（front + 任意一张）")

    geometry_params: Dict[str, Any] = {
        "model": args.model,
        "texture": bool(args.texture),
    }
    if args.face_limit:
        geometry_params["face_limit"] = args.face_limit
    if args.geometry_quality:
        geometry_params["geometry_quality"] = args.geometry_quality
    if args.pbr is not None:
        geometry_params["pbr"] = args.pbr
        if args.pbr:
            # 官方约束：pbr=true 会强制 texture=true，显式写上避免歧义
            geometry_params["texture"] = True
    if args.texture_quality:
        geometry_params["texture_quality"] = args.texture_quality
    if args.texture_version:
        geometry_params["texture_version"] = args.texture_version
    if args.delight is not None:
        geometry_params["delight"] = args.delight
    geometry_params["model_seed"] = args.seed if args.seed is not None else stable_seed(
        "|".join(sorted(item["sha256"] for item in views.values()))
    )
    geometry_params = {key: value for key, value in geometry_params.items() if key in MULTIVIEW_TASK_KEYS}
    _validate_task_params(geometry_params)

    # 贴图阶段：geometry_quality / face_limit 不是这个接口的字段，必须重新组一份参数
    texture_params: Dict[str, Any] = {}
    if args.texture_prompt:
        texture_params = {
            "model": args.texture_model or "v3.5-20260815",
            "texture_prompt": {"text": args.texture_prompt},
            "texture_quality": args.texture_quality or "standard",
            "texture_alignment": args.texture_alignment,
            "pbr": bool(args.pbr),
            "delight": True if args.delight is None else args.delight,
            "texture_seed": (geometry_params.get("model_seed") or 0) + 7,
        }
        texture_params = {k: v for k, v in texture_params.items() if k in TEXTURE_TASK_KEYS}

    entry: Dict[str, Any] = {
        "category": args.category or preset.get("name") or "misc",
        "name": args.name or item["name"],
        "variant": args.variant,
        "prompt": args.texture_prompt or f"multiview reconstruction from {len(views)} views",
        "texture_prompt": args.texture_prompt,
        "negative_prompt": None,
        "params": geometry_params,
        "texture_params": texture_params,
        "source_image": None,
        "views": views,
        "target_size_m": item.get("size_m") or preset.get("size_m") or preset.get("height_m"),
        "target_axis": item.get("target_axis") or preset.get("target_axis") or "y",
        "size_targets_m": item.get("size_targets_m") or {},
        "budget": {
            "max_triangles": item.get("max_triangles")
            or preset.get("max_triangles")
            or PROJECT_DEFAULTS["max_triangles"],
            "max_materials": PROJECT_DEFAULTS["max_materials"],
            "max_texture": PROJECT_DEFAULTS["max_texture"],
        },
        "tags": item.get("tags", []),
    }

    aid = asset_id(entry)
    if args.dry_run:
        print(f"[dry-run] {aid}")
        print("          views: " + ", ".join(f"{k}={v['path']}" for k, v in views.items()))
        print(f"          geometry params: {json.dumps(geometry_params, ensure_ascii=False)}")
        if texture_params:
            print(f"          texture params : {json.dumps(texture_params, ensure_ascii=False)}")
        print(f"          target size: {entry['target_size_m']} m along {entry['target_axis']}")
        for role, size_m in entry["size_targets_m"].items():
            print(f"          target size [{role}]: {size_m} m along {entry['target_axis']}")
        print("          [注意] 多视图没有 prompt 字段：形体只由这四张图决定")
        return 0

    client = make_client(False)
    assert client is not None
    paths = resolve_paths(args)
    manifest = load_manifest(paths["manifest"])

    statuses = []
    bal = client.balance()
    available = float(bal.get("balance", 0)) - float(bal.get("frozen", 0))
    if args.min_credits is not None and available < args.min_credits:
        raise SystemExit(f"可用额度 {available} 低于阈值 {args.min_credits}，已中止")

    if args.resume:
        # 断点续跑：几何任务已经建过（甚至已经成功），就别再花一次几何额度。
        # 任务类型决定从哪一步接：贴图任务直接落账，几何任务则继续跑贴图。
        probe = client.get_task(args.resume)
        resumed_type = str(probe.get("type") or "")
        print(f"[resume] {args.resume} type={resumed_type} status={probe.get('status')}")
        if probe.get("status") != "success":
            probe = client.wait(args.resume, timeout=args.timeout, on_progress=_progress_printer())
        task_id = args.resume
        if "texture" in resumed_type:
            final_task = probe
            credits_total = probe.get("credits_consumed") or 0
            entry["pipeline"] = [task_id]
        else:
            task = probe
            credits_total = task.get("credits_consumed") or 0
            final_task = task
            if texture_params:
                print(f"[gen ] {aid}（贴图：models/texture, {texture_params['model']}）")
                texture_task_id = client.texture({**texture_params, "input": task_id})
                print(f"       task: {texture_task_id}")
                texture_task = client.wait(
                    texture_task_id, timeout=args.timeout, on_progress=_progress_printer()
                )
                credits_total = (credits_total or 0) + (texture_task.get("credits_consumed") or 0)
                final_task = {
                    **texture_task,
                    "type": f"{task.get('type')}>{texture_task.get('type')}",
                    "credits_consumed": credits_total,
                }
                entry["pipeline"] = [task_id, texture_task_id]
    else:
        print(f"[gen ] {aid}（几何：multiview-to-model, {args.model}）")
        inputs = []
        for view, item_info in views.items():
            token = client.upload(Path(item_info["path"]))
            inputs.append({view: token})
            print(f"       {view}: {Path(item_info['path']).name} -> {token}")
        task_id = client.multiview_to_model({**geometry_params, "inputs": inputs})
        print(f"       task: {task_id}")

        task = client.wait(task_id, timeout=args.timeout, on_progress=_progress_printer())
        credits_total = task.get("credits_consumed") or 0
        final_task = task

        if texture_params:
            print(f"[gen ] {aid}（贴图：models/texture, {texture_params['model']}）")
            texture_task_id = client.texture({**texture_params, "input": task_id})
            print(f"       task: {texture_task_id}")
            texture_task = client.wait(
                texture_task_id, timeout=args.timeout, on_progress=_progress_printer()
            )
            credits_total = (credits_total or 0) + (texture_task.get("credits_consumed") or 0)
            # 用贴图任务当最终产物：它的 model_url 已经带上了新贴图
            final_task = {
                **texture_task,
                "type": f"{task.get('type')}>{texture_task.get('type')}",
                "credits_consumed": credits_total,
            }
            entry["pipeline"] = [task_id, texture_task_id]

    category_dir = paths["out"] / entry["category"] / entry["name"]
    glb_path = category_dir / f"v{entry['variant']}.glb"
    statuses.append(
        finalize_output(
            entry=entry,
            client=client,
            task=final_task,
            task_id=task_id,
            paths=paths,
            manifest=manifest,
            glb_path=glb_path,
        )
    )
    return summarize(statuses, args)


def cmd_retexture(args: argparse.Namespace) -> int:
    """给**已有** GLB 重新生成贴图：几何与 UV 沿用输入模型，只重画涂装。

    为什么单开一条命令而不是复用 `reconstruct`：后者的输入是图片集、必须重建几何
    （实测会抹平凹槽与棱线，见 BUG-0044）。这条完全不碰几何，产出可与原版同角度并排比，
    是「形体认可、只想换涂装」时唯一不冒险的 Tripo 路径。

    代价与风险（写进日志，别让调用方猜）：
      * 会扣额度（一次贴图任务），且**提示词决定全部结果**，不给提示词等于随机重画；
      * Tripo 会重新导出模型，UV 大概率重新烘焙 —— 所以产出**不能**再用
        `glb_texture.patch_textures` 就地替换回原文件，只能整份替换资产。
    """
    source = Path(args.glb)
    if not source.is_absolute() and not source.is_file():
        # 允许写仓库内相对路径（与预置里 reference_image 的写法一致）
        source = REPO_ROOT / args.glb
    if not source.is_file():
        raise SystemExit(f"找不到模型：{args.glb}")

    preset: Dict[str, Any] = load_preset(args.preset) if args.preset else {}
    items = [i for i in preset.get("items", []) if i.get("name") == args.item]
    item: Dict[str, Any] = items[0] if items else {}
    if args.preset and preset.get("items") and not item:
        names = ", ".join(str(i.get("name")) for i in preset.get("items", []))
        raise SystemExit(f"预置 {args.preset} 里没有 '{args.item}'。可用：{names}")

    prompt = (args.prompt or "").strip()
    if not prompt:
        raise SystemExit("--prompt 不能为空：重新贴图完全由提示词决定，没有提示词就是随机重画")

    texture_params: Dict[str, Any] = {
        "model": args.texture_model,
        "texture_prompt": {"text": prompt},
        "texture_quality": args.texture_quality,
        "texture_alignment": args.texture_alignment,
        "pbr": bool(args.pbr),
    }
    # delight / texture_seed 只在显式给了才传：不传才是服务端默认（随机 seed）
    if args.delight is not None:
        texture_params["delight"] = args.delight
    if args.texture_seed is not None:
        texture_params["texture_seed"] = args.texture_seed
    # 白名单过滤：多传一个未列出的字段就是一次 400，而 400 之前可能已经扣了额度
    texture_params = {k: v for k, v in texture_params.items() if k in TEXTURE_TASK_KEYS}
    _validate_task_params(texture_params)

    entry: Dict[str, Any] = {
        "category": args.category or preset.get("name") or "misc",
        "name": args.name or (item.get("name") or source.stem),
        "variant": args.variant,
        "prompt": prompt,
        "texture_prompt": prompt,
        "negative_prompt": None,
        # params 在这里不是「几何生成参数」，而是「底稿是哪份文件」，供追溯与复现
        "params": {"source_glb": rel(source), "source_sha256": sha256_file(source)},
        "target_size_m": args.target_size
        or item.get("size_m")
        or preset.get("size_m")
        or preset.get("height_m"),
        "target_axis": args.target_axis or item.get("target_axis") or preset.get("target_axis") or "y",
        "size_targets_m": item.get("size_targets_m") or {},
        "budget": {
            "max_triangles": args.max_triangles
            or item.get("max_triangles")
            or preset.get("max_triangles")
            or PROJECT_DEFAULTS["max_triangles"],
            "max_materials": PROJECT_DEFAULTS["max_materials"],
            "max_texture": args.max_texture,
        },
        "tags": list(item.get("tags", [])) + ["retexture"],
        # 追溯：这一份涂装是从哪份模型重画的
        "derived_from": rel(source),
    }
    aid = asset_id(entry)

    if args.dry_run:
        print(f"[dry-run] {aid}")
        print(f"          底稿: {rel(source)}（sha256={sha256_file(source)[:16]}…）")
        print(f"          texture params: {json.dumps(texture_params, ensure_ascii=False)}")
        print(f"          target size: {entry['target_size_m']} m along {entry['target_axis']}")
        print("          [注意] 只重画贴图，不重建几何；后端会重新导出 → UV 可能被重烘焙")
        return 0

    client = make_client(False)
    assert client is not None
    paths = resolve_paths(args)
    manifest = load_manifest(paths["manifest"])

    bal = client.balance()
    available = float(bal.get("balance", 0)) - float(bal.get("frozen", 0))
    if args.min_credits is not None and available < args.min_credits:
        raise SystemExit(f"可用额度 {available} 低于阈值 {args.min_credits}，已中止")
    print(f"[gen ] {aid}（贴图：models/texture, {texture_params['model']}）")

    if args.resume:
        # 断点续跑：任务已建过就别再建一次（重发会扣第二次额度）
        print(f"[resume] {args.resume}")
        probe = client.get_task(args.resume)
        print(f"         type={probe.get('type')} status={probe.get('status')}")
        task_id = args.resume
        task = (
            probe
            if probe.get("status") == "success"
            else client.wait(task_id, timeout=args.timeout, on_progress=_progress_printer())
        )
    else:
        print(f"       上传 {source.name}（{source.stat().st_size / 1024 / 1024:.2f} MB）…")
        token = client.upload(source)
        task_id = client.texture({**texture_params, "input": token})
        print(f"       task: {task_id}")
        task = client.wait(task_id, timeout=args.timeout, on_progress=_progress_printer())

    entry["pipeline"] = [task_id]
    glb_path = paths["out"] / entry["category"] / entry["name"] / f"v{entry['variant']}.glb"
    status = finalize_output(
        entry=entry,
        client=client,
        task=task,
        task_id=task_id,
        paths=paths,
        manifest=manifest,
        glb_path=glb_path,
    )

    # 几何对照：Tripo 的贴图任务会重新导出模型，顶点顺序 / UV 可能变。
    # 这一行决定了产出能不能用「仅贴图（几何不动）」就地换回原文件 —— 所以要报出来。
    src_info = validate_glb.inspect(source)
    out_info = validate_glb.inspect(glb_path)
    print(
        f"[geom] 三角面 {src_info['triangles']} → {out_info['triangles']}；"
        f"包围盒 {fmt_size(src_info['size_m'])} → {fmt_size(out_info['size_m'])}"
    )
    if src_info["triangles"] != out_info["triangles"]:
        print("[warn] 面数变了：几何被重新导出，UV 大概率也重烘焙了 —— 不能再用「仅贴图」覆盖回原文件")
    else:
        print("[geom] 面数与包围盒一致（顶点顺序 / UV 是否逐字节相同仍需 glb_texture.verify 复核）")

    viewer_after_generation([status], args)
    return 0


def _progress_printer() -> Callable[[str, Optional[int], Dict[str, Any]], None]:
    """轮询进度打印器：只在整数百分比变化时打一行，避免刷屏。"""
    last = {"progress": -1}

    def on_progress(status: str, progress: Optional[int], _task: Dict[str, Any]) -> None:
        if progress is not None and progress != last["progress"]:
            last["progress"] = progress
            print(f"       {status} {progress}%", flush=True)

    return on_progress


def summarize(statuses: List[Dict[str, Any]], args: argparse.Namespace) -> int:
    generated = sum(1 for s in statuses if s["status"] == "generated")
    skipped = sum(1 for s in statuses if s["status"] == "skipped")
    planned = sum(1 for s in statuses if s["status"] == "planned")
    failed = [s for s in statuses if s["status"] == "failed"]
    print(f"\n完成：生成 {generated}，跳过 {skipped}，计划 {planned}，失败 {len(failed)}")
    if args.json:
        print(json.dumps(statuses, ensure_ascii=False, indent=2))
    # 生成成功后自动开查看器：这一步是「质量门」的前置——不看模型就无法判定接不接
    viewer_after_generation(statuses, args)
    return 1 if failed else 0


def cmd_task(args: argparse.Namespace) -> int:
    client = make_client(False)
    task = client.get_task(args.task_id)
    if args.wait:
        task = client.wait(args.task_id, timeout=args.timeout)
    print(json.dumps(task, ensure_ascii=False, indent=2))
    return 0


def cmd_convert(args: argparse.Namespace) -> int:
    client = make_client(False)
    payload: Dict[str, Any] = {"input": args.input, "format": args.format}
    if args.face_limit:
        payload["face_limit"] = args.face_limit
    if args.texture_size:
        payload["texture_size"] = args.texture_size
    if args.pivot_bottom:
        payload["pivot_to_center_bottom"] = True
    if args.scale:
        payload["scale_factor"] = args.scale
    if args.quad:
        payload["quad"] = True
    if args.fbx_preset:
        payload["fbx_preset"] = args.fbx_preset

    task_id = client.convert(payload)
    print(f"convert task: {task_id}")
    task = client.wait(task_id, timeout=args.timeout)
    print(json.dumps(task, ensure_ascii=False, indent=2))
    return 0


def cmd_decimate(args: argparse.Namespace) -> int:
    client = make_client(False)
    payload = {"input": args.input, "model": args.model or "v3.0"}
    if args.face_limit:
        payload["face_limit"] = args.face_limit
    if args.smart_uv:
        payload["smart_uv"] = True
    task_id = client.decimate(payload)
    print(f"decimate task: {task_id}")
    task = client.wait(task_id, timeout=args.timeout)
    print(json.dumps(task, ensure_ascii=False, indent=2))
    return 0


def cmd_upload(args: argparse.Namespace) -> int:
    client = make_client(False)
    token = client.upload(Path(args.file))
    print(token)
    return 0


def resolve_model_input(client: TripoClient, value: str) -> str:
    """把 `--input` 的两种写法统一成 API 认的 `file_token`。

    - 本地存在的文件 → 先上传（绑骨 25 credits、重定向 10 credits/段，不该因为路径写错重跑）
    - 其它（`file_token` / `task_id` / URL）→ 原样透传

    为什么允许透传：失败重试时上一步的 `file_token` 还在有效期内，
    重新上传只会多传一次 0.6–5 MB 的文件，不会扣额度，但会让日志里出现两个 token。
    """
    path = Path(value)
    if path.is_file():
        token = client.upload(path)
        print(f"[upload] {path} -> {token}")
        return token
    return value


def print_skin_report(path: Path) -> None:
    """打印骨骼 / 动画 / 蒙皮概况 —— 验收「有没有指骨、片段多长」靠这一行，不靠看模型。

    读的是 GLB 的 JSON 块（`validate_glb.read_glb`），不需要解码器：
    `skins[].joints` 里每个下标都指 `nodes[]`，骨名就是 `nodes[i].name`；
    片段时长取每个 sampler 输入 accessor 的 `max`（导出的关键帧时间轴首点恒 0）。
    """
    doc, _bin = validate_glb.read_glb(path)
    nodes = doc.get("nodes") or []
    accessors = doc.get("accessors") or []
    skins = doc.get("skins") or []
    joint_names: List[str] = []
    for skin in skins:
        for index in skin.get("joints") or []:
            if 0 <= index < len(nodes):
                joint_names.append(str(nodes[index].get("name") or f"node[{index}]"))
    finger_like = [
        n for n in joint_names if any(k in n.lower() for k in ("thumb", "index", "middle", "ring", "little", "pinky"))
    ]
    clips: List[str] = []
    for i, animation in enumerate(doc.get("animations") or []):
        name = str(animation.get("name") or f"animations[{i}]")
        duration = 0.0
        for sampler in animation.get("samplers") or []:
            acc = accessors[sampler["input"]] if 0 <= sampler.get("input", -1) < len(accessors) else {}
            peak = acc.get("max") or [0.0]
            duration = max(duration, float(peak[0]))
        channels = len(animation.get("channels") or [])
        clips.append(f"{name}({duration:.2f}s/{channels}ch)")
    print(f"[skin  ] {path.name}: 蒙皮={len(skins)} 关节={len(joint_names)} 指骨={len(finger_like)} 片段={clips}")
    if joint_names:
        print(f"[bones ] {', '.join(joint_names)}")


def download_task_model(
    client: TripoClient,
    task: Dict[str, Any],
    out_path: Path,
) -> Dict[str, Any]:
    """把任务产物下载到 `out_path` 并跑一遍静态检查（面数 / 骨 / 材质 / 贴图）。"""
    output = task.get("output") or {}
    model_url = output.get("model_url")
    if not model_url:
        raise TripoError(f"任务成功但没有 model_url：{json.dumps(task, ensure_ascii=False)[:400]}", payload=task)
    out_path = Path(out_path)
    digest = client.download(model_url, out_path, verify_glb=True)
    info = validate_glb.inspect(out_path)
    print(
        f"[saved ] {out_path}: {info['triangles']} tris, {fmt_size(info['size_m'])}, "
        f"mats={info['materials']}, tex={info['texture_sizes']}, skins={info['skins']}, "
        f"anims={info['animations']}, sha256={digest}"
    )
    print_skin_report(out_path)
    return info


def cmd_rig_check(args: argparse.Namespace) -> int:
    """`rig-check`（**免费**）：先问「这张网格能不能绑骨、推荐哪种拓扑」。

    先用它是纪律：绑骨 25 credits 起，而这一步 0 credits 就能挡掉
    「机械件 / 非人形 / 拓扑太差」这类必然白花钱的输入。
    """
    client = make_client(False)
    payload: Dict[str, Any] = {"input": resolve_model_input(client, args.input)}
    if args.model:
        payload["model"] = args.model
    task_id = client.rig_check(payload)
    print(f"rig-check task: {task_id}")
    task = client.wait(task_id, timeout=args.timeout)
    print(json.dumps(task, ensure_ascii=False, indent=2))
    return 0


def cmd_rig(args: argparse.Namespace) -> int:
    """`rig`（25 credits）：按生物拓扑自动出骨架；`--spec` 决定骨名规范。

    `--spec vrm` 的意义：VRM 规范的骨架**允许带手指骨**，是本项目 51 骨口径
    唯一有可能一次到位的选择（设计 `avatar-and-locomotion.md` §7 V5）。
    """
    client = make_client(False)
    payload: Dict[str, Any] = {"input": resolve_model_input(client, args.input)}
    if args.rig_type:
        payload["rig_type"] = args.rig_type
    if args.spec:
        payload["spec"] = args.spec
    if args.model:
        payload["model"] = args.model
    task_id = client.rig(payload)
    print(f"rig task: {task_id}")
    task = client.wait(task_id, timeout=args.timeout)
    if args.out:
        download_task_model(client, task, Path(args.out))
    else:
        print(json.dumps(task, ensure_ascii=False, indent=2))
    return 0


def cmd_retarget(args: argparse.Namespace) -> int:
    """`retarget`（10 credits/段）：给已绑骨的模型套**预设**动作片段。

    `input` 只认**绑骨任务的 task_id**（不是 file_token）：服务端要先在云端那份骨架上重定向，
    给它一个本地文件它反而不认（实测报 `input only accepts task_id of a rigged model`）。

    没有自定义关键帧入口（2026-11-07 实测），所以手势这类非标动作只能另想办法
    （预烘焙片段或运行时写关节）；v3.0 骨架的预设只有
    `idle / walk / run / dive / climb / jump / slash / shoot / hurt / fall / turn` 十一支。

    `--in-place` 对应 `animate_in_place=true`：走 / 跑预设默认**带位移**，
    而我们的位移由 `HoloportDriver` 给，两处都动会走两遍。
    """
    client = make_client(False)
    payload: Dict[str, Any] = {"input": args.input}
    if args.animations:
        names = [item.strip() for item in args.animations.split(",") if item.strip()]
        if len(names) > 5:
            raise TripoError(f"一次最多 5 段（收到 {len(names)} 段）：{names}")
        payload["animations"] = names
    elif args.animation:
        payload["animation"] = args.animation
    if args.in_place:
        payload["animate_in_place"] = True
    if args.model:
        payload["model"] = args.model
    task_id = client.retarget(payload)
    print(f"retarget task: {task_id}")
    task = client.wait(task_id, timeout=args.timeout)
    if args.out:
        download_task_model(client, task, Path(args.out))
    else:
        print(json.dumps(task, ensure_ascii=False, indent=2))
    return 0


def cmd_validate(args: argparse.Namespace) -> int:
    failures = 0
    for pattern in args.glbs:
        path = Path(pattern)
        targets = sorted(Path().glob(pattern)) if not path.is_file() and "*" in pattern else [path]
        for target in targets:
            if not target.is_file():
                print(f"[miss] {target}")
                failures += 1
                continue
            info = validate_glb.inspect(target)
            problems = validate_glb.check(
                info,
                max_triangles=args.max_triangles,
                expect_height_m=args.expect_height,
                height_tolerance=args.tolerance,
                max_materials=args.max_materials,
                max_texture=args.max_texture,
                allow_skin=args.allow_skin,
            )
            status = "FAIL" if problems else "PASS"
            print(
                f"[{status}] {target.name}: {info['triangles']} tris, "
                f"{fmt_size(info['size_m'])}, mats={info['materials']}, "
                f"tex={info['texture_sizes']}"
            )
            for problem in problems:
                print(f"        - {problem}")
            failures += 1 if problems else 0
            if args.json:
                print(json.dumps(info, ensure_ascii=False, indent=2))
    return 1 if failures else 0


def cmd_view(args: argparse.Namespace) -> int:
    """打开模型查看器（浏览器页面），默认看 manifest 里最新生成的资产。

    这是「生成 → 看 → 判定质量门」的最后一步，也可以独立用于回看历史资产。
    """
    target = resolve_view_target(args)
    if target is None:
        print("没有可查看的模型：manifest 为空，也没有指定 --path")
        return 1
    print(f"[view  ] 目标模型：{target}")
    url = open_model_viewer(target, port=args.view_port, open_browser=not args.no_open)
    if url is None:
        return 1
    if args.no_open:
        print(f"[view  ] 浏览器未自动打开，请手动访问：{url}")
    return 0


def cmd_manifest(args: argparse.Namespace) -> int:
    paths = resolve_paths(args)
    manifest = load_manifest(paths["manifest"])
    assets = manifest.get("assets", {})
    if not assets:
        print("manifest 为空")
        return 0
    total_credits = 0.0
    print(f"{'id':40s} {'tris':>6s} {'size (m)':>18s} {'credits':>8s} {'warn':>4s}")
    for aid, record in sorted(assets.items()):
        metrics = record.get("metrics", {})
        credits = record.get("credits") or 0
        total_credits += float(credits)
        print(
            f"{aid:40s} {metrics.get('triangles', 0):6d} "
            f"{fmt_size(metrics.get('size_m')):>18s} {float(credits):8.1f} "
            f"{len(record.get('warnings') or []):4d}"
        )
    print(f"\n资产 {len(assets)} 个，累计消耗额度 {total_credits:.1f}")
    return 0


# --------------------------------------------------------------------- 入口


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Tripo3D 模型资产生成工具（SpaceTraveler）")
    parser.add_argument("--out", help="输出目录，默认 tools/tripo3d/out")
    parser.add_argument("--manifest", help="manifest 路径，默认 tools/tripo3d/manifest.json")
    parser.add_argument("--base-url", help="覆盖 API 站点；默认先试国际站 openapi.tripo3d.ai，再试国内站")
    parser.add_argument("--proxy", help="覆盖代理，如 http://127.0.0.1:7897；none 表示强制直连")
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("doctor", help="体检：配置、密钥格式、域名连通性、余额")
    p.set_defaults(func=cmd_doctor)

    p = sub.add_parser("balance", help="查询账户额度")
    p.add_argument("--json", action="store_true")
    p.set_defaults(func=cmd_balance)

    p = sub.add_parser("presets", help="列出可用预置")
    p.set_defaults(func=cmd_presets)

    def add_generation_flags(p: argparse.ArgumentParser) -> None:
        p.add_argument("--preset", required=True, help="预置名（presets/*.json）或路径")
        p.add_argument("--variants", type=int, default=1, help="变体数量，默认 1")
        p.add_argument("--model", help="覆盖模型版本，如 P1-20260311 / P2-20260801")
        p.add_argument("--face-limit", type=int, help="覆盖面数上限")
        p.add_argument("--texture", dest="texture", action="store_true", default=None)
        p.add_argument("--no-texture", dest="texture", action="store_false")
        p.add_argument("--pbr", dest="pbr", action="store_true", default=None)
        p.add_argument("--no-pbr", dest="pbr", action="store_false")
        p.add_argument(
            "--texture-quality",
            choices=["fast", "standard", "detailed", "extreme"],
            help="贴图质量档；fast 需 texture v3.5，会自动补 texture_version",
        )
        p.add_argument(
            "--texture-version",
            choices=["v3.5-20260815", "v3.0-20250812", "v2.5-20250123"],
            help="单独指定贴图模型（与几何 model 解耦）",
        )
        p.add_argument("--quad", action="store_true", help="输出四边面（仅 P2-20260801）")
        p.add_argument("--texture-size", type=int, help="提示用，仅记录到 manifest")
        p.add_argument("--seed", type=int, help="固定 model_seed，默认按 prompt 稳定派生")
        p.add_argument(
            "--image",
            help="参考图路径：走 image-to-model（单张图推几何），prompt 只用于 manifest 记录",
        )
        p.add_argument("--dry-run", action="store_true", help="只打印计划，不调用 API")
        p.add_argument("--force", action="store_true", help="忽略 manifest 去重，强制重新生成")
        p.add_argument("--timeout", type=float, default=900.0, help="单任务超时秒数")
        p.add_argument("--min-credits", type=float, default=None, help="可用额度低于该值时中止")
        # 生成完自动开查看器看模型：这是人眼质量门的前置，默认开启
        p.add_argument(
            "--view",
            dest="view",
            action="store_true",
            default=True,
            help="生成成功后自动打开模型查看器（默认开启）",
        )
        p.add_argument("--no-view", dest="view", action="store_false", help="生成后不打开查看器")
        p.add_argument("--view-port", type=int, default=8777, help="查看器起始端口，默认 8777")
        p.add_argument("--json", action="store_true")

    p = sub.add_parser("generate", help="生成单个条目")
    add_generation_flags(p)
    p.add_argument("--item", required=True, help="预置中的条目名")
    p.set_defaults(func=cmd_generate)

    p = sub.add_parser("batch", help="批量生成一个预置")
    add_generation_flags(p)
    p.add_argument("--only", help="只生成这些条目，逗号分隔")
    p.set_defaults(func=cmd_batch)

    p = sub.add_parser("reconstruct", help="按四视图重建几何，可选接着重新贴图")
    p.add_argument("--preset", default="starship", help="用哪个预置的预算与尺度（只读，不写入）")
    p.add_argument("--item", default="hull", help="预置里的条目名，继承 target_axis / size_targets_m")
    p.add_argument("--category", help="输出类别，默认取预置名")
    p.add_argument("--name", help="输出条目名，默认取预置条目名")
    p.add_argument("--variant", type=int, default=1, help="版本号，v1 是原版，重建结果从 v2 起")
    p.add_argument("--front", required=True, help="正面视图（机头朝向相机）")
    p.add_argument("--left", help="左侧视图")
    p.add_argument("--back", help="背面视图")
    p.add_argument("--right", help="右侧视图")
    p.add_argument(
        "--model",
        default="v3.1-20260211",
        choices=["v3.1-20260211", "v3.0-20250812", "v2.5-20250123", "P1-20260311", "P2-20260801"],
        help="几何模型版本；H 系列细节最好，P 系列拓扑更干净",
    )
    p.add_argument("--face-limit", type=int, help="面数上限，按项目预算填 8000")
    p.add_argument(
        "--geometry-quality",
        choices=["standard", "detailed"],
        default="detailed",
        help="detailed = Ultra 模式，几何细节更多（仅 v3.0+ 有效）",
    )
    p.add_argument("--texture", dest="texture", action="store_true", default=False,
                   help="几何阶段就出贴图（会把输入图的颜色带进新模型）")
    p.add_argument("--no-texture", dest="texture", action="store_false")
    p.add_argument("--pbr", dest="pbr", action="store_true", default=None,
                   help="输出 PBR 贴图组（baseColor + metallicRoughness + normal，贴图数量变多）")
    p.add_argument("--no-pbr", dest="pbr", action="store_false")
    p.add_argument("--texture-prompt", help="给了就紧接一步 /models/texture，用文本重新设计涂装")
    p.add_argument("--texture-model", default="v3.5-20260815",
                   choices=["v3.5-20260815", "v3.0-20250812", "v2.5-20250123"],
                   help="贴图模型版本（与几何 model 解耦）")
    p.add_argument("--texture-quality", choices=["fast", "standard", "detailed", "extreme"])
    p.add_argument("--texture-version", choices=["v3.5-20260815", "v3.0-20250812", "v2.5-20250123"],
                   help="几何阶段自带的贴图版本（仅 --texture 时有效）")
    p.add_argument("--texture-alignment", choices=["original_image", "geometry"], default="geometry",
                   help="贴图对齐优先级；重建过的几何用 geometry，避免照抄输入图")
    p.add_argument("--delight", dest="delight", action="store_true", default=None,
                   help="贴图前去掉参考图里的光照（仅 v3.5 贴图模型）")
    p.add_argument("--no-delight", dest="delight", action="store_false")
    p.add_argument("--seed", type=int, help="固定 model_seed；默认按四张图的哈希派生")
    p.add_argument(
        "--resume",
        help="断点续跑：给一个已存在的 task_id（几何或贴图任务），跳过创建、直接接上后续步骤",
    )
    p.add_argument("--dry-run", action="store_true", help="只打印计划，不调用 API")
    p.add_argument("--timeout", type=float, default=900.0, help="单个任务超时秒数")
    p.add_argument("--min-credits", type=float, default=None, help="可用额度低于该值时中止")
    p.add_argument("--view", dest="view", action="store_true", default=True,
                   help="成功后自动打开模型查看器（默认开启）")
    p.add_argument("--no-view", dest="view", action="store_false")
    p.add_argument("--view-port", type=int, default=8777)
    p.add_argument("--json", action="store_true")
    p.set_defaults(func=cmd_reconstruct)

    p = sub.add_parser("retexture", help="给已有 GLB 重新生成贴图（几何不动，只换涂装）")
    p.add_argument("--glb", required=True, help="输入模型（.glb/.gltf，绝对路径或仓库内相对路径）")
    p.add_argument("--prompt", required=True, help="涂装提示词（决定全部结果；先 --dry-run 看计划）")
    p.add_argument("--preset", default="starship", help="借用哪个预置的预算与尺度（只读）")
    p.add_argument("--item", default="hull", help="预置里的条目名，继承 size_targets_m / target_axis")
    p.add_argument("--category", help="输出类别，默认取预置名")
    p.add_argument("--name", help="输出条目名，默认取预置条目名")
    p.add_argument("--variant", type=int, required=True, help="输出到 v<N>.glb；必须避开已存在的版本")
    p.add_argument("--texture-model", default="v3.5-20260815",
                   choices=["v3.5-20260815", "v3.0-20250812", "v2.5-20250123"],
                   help="贴图模型版本（与几何 model 解耦）")
    p.add_argument("--texture-quality", default="detailed",
                   choices=["fast", "standard", "detailed", "extreme"],
                   help="贴图质量档；糊成一团时优先升到 extreme，再考虑改提示词")
    p.add_argument("--texture-alignment", default="geometry",
                   choices=["original_image", "geometry"],
                   help="geometry=按形体对齐（换配色时必须）；original_image=照抄输入图配色")
    p.add_argument("--pbr", dest="pbr", action="store_true", default=False,
                   help="输出 PBR 贴图组（实测会让金纹被拍平、体积翻倍，默认关）")
    p.add_argument("--no-pbr", dest="pbr", action="store_false")
    p.add_argument("--delight", dest="delight", action="store_true", default=None,
                   help="贴图前去掉输入图里的光照（仅 v3.5 贴图模型）")
    p.add_argument("--no-delight", dest="delight", action="store_false")
    p.add_argument("--texture-seed", type=int, help="固定 texture_seed 以便复现同一套涂装")
    p.add_argument("--target-size", type=float, help="最长轴目标长度（米），默认取预置")
    p.add_argument("--target-axis", choices=["x", "y", "z"], help="最长轴，默认取预置（飞船是 x）")
    p.add_argument("--max-triangles", type=int, help="面数预算，默认取预置")
    p.add_argument("--max-texture", type=int, default=2048,
                   help="贴图边长预算提示；整机默认 2048（1024 会被判 WARN）")
    p.add_argument("--resume", help="续跑：给一个已创建的贴图 task_id，跳过创建（避免重复扣额度）")
    p.add_argument("--dry-run", action="store_true", help="只打印计划，不调用 API")
    p.add_argument("--timeout", type=float, default=900.0, help="任务超时秒数")
    p.add_argument("--min-credits", type=float, default=None, help="可用额度低于该值时中止")
    p.add_argument("--view", dest="view", action="store_true", default=True,
                   help="成功后自动打开模型查看器（默认开启）")
    p.add_argument("--no-view", dest="view", action="store_false")
    p.add_argument("--view-port", type=int, default=8777)
    p.set_defaults(func=cmd_retexture)

    p = sub.add_parser("task", help="查询任务")
    p.add_argument("task_id")
    p.add_argument("--wait", action="store_true")
    p.add_argument("--timeout", type=float, default=900.0)
    p.set_defaults(func=cmd_task)

    p = sub.add_parser("convert", help="格式转换 / 烘焙变换")
    p.add_argument("--input", required=True, help="task_id 或 file_token")
    p.add_argument("--format", default="GLTF", choices=["GLTF", "FBX", "USDZ", "OBJ", "STL", "3MF"])
    p.add_argument("--face-limit", type=int)
    p.add_argument("--texture-size", type=int)
    p.add_argument("--pivot-bottom", action="store_true", help="把轴心移到脚底中心")
    p.add_argument("--scale", type=float)
    p.add_argument("--quad", action="store_true")
    p.add_argument("--fbx-preset", choices=["blender", "3dsmax", "mixamo", "bake_scale"])
    p.add_argument("--timeout", type=float, default=900.0)
    p.set_defaults(func=cmd_convert)

    p = sub.add_parser("decimate", help="重拓扑降低面数")
    p.add_argument("--input", required=True)
    p.add_argument("--model", default="v3.0", choices=["v1.0", "v2.0", "v3.0"])
    p.add_argument("--face-limit", type=int)
    p.add_argument("--smart-uv", action="store_true")
    p.add_argument("--timeout", type=float, default=900.0)
    p.set_defaults(func=cmd_decimate)

    p = sub.add_parser("upload", help="上传参考图/模型，返回 file_token")
    p.add_argument("file")
    p.set_defaults(func=cmd_upload)

    p = sub.add_parser("rig-check", help="**免费**：问这张网格能不能绑骨、推荐哪种拓扑")
    p.add_argument("--input", required=True, help="本地 GLB 路径（自动上传）或已有 file_token")
    p.add_argument("--model", help="绑骨模型版本，默认由服务端选")
    p.add_argument("--timeout", type=float, default=600.0)
    p.set_defaults(func=cmd_rig_check)

    p = sub.add_parser("rig", help="自动绑骨（25 credits）；--spec vrm 才可能带手指骨")
    p.add_argument("--input", required=True, help="本地 GLB 路径（自动上传）或已有 file_token")
    p.add_argument("--rig-type", help="生物拓扑：biped / quadruped / …（缺省由服务端判定）")
    p.add_argument("--spec", help="骨名规范：vrm / actorcore / unity / unreal")
    p.add_argument("--model", help="绑骨模型版本，默认由服务端选")
    p.add_argument("--out", help="产物落盘路径（不给就只打印任务 JSON）")
    p.add_argument("--timeout", type=float, default=1200.0)
    p.set_defaults(func=cmd_rig)

    p = sub.add_parser("retarget", help="套预设动作片段（10 credits/段，一次最多 5 段）")
    p.add_argument("--input", required=True, help="**绑骨任务的 task_id**（不是 file_token）")
    p.add_argument("--animation", help="单个预设片段，如 preset:walk")
    p.add_argument("--animations", help="多个预设片段，逗号分隔，最多 5 个")
    p.add_argument("--in-place", action="store_true", help="原地播放（去掉预设自带的根位移）")
    p.add_argument("--model", help="重定向模型版本，默认由服务端选")
    p.add_argument("--out", help="产物落盘路径（不给就只打印任务 JSON）")
    p.add_argument("--timeout", type=float, default=1200.0)
    p.set_defaults(func=cmd_retarget)

    p = sub.add_parser("validate", help="检查本地 GLB 是否符合项目预算")
    p.add_argument("glbs", nargs="+")
    p.add_argument("--max-triangles", type=int, default=PROJECT_DEFAULTS["max_triangles"])
    p.add_argument("--expect-height", type=float, help="期望高度（米）")
    p.add_argument("--tolerance", type=float, default=0.25)
    p.add_argument("--max-materials", type=int, default=PROJECT_DEFAULTS["max_materials"])
    p.add_argument("--max-texture", type=int, default=PROJECT_DEFAULTS["max_texture"])
    p.add_argument("--allow-skin", action="store_true")
    p.add_argument("--json", action="store_true")
    p.set_defaults(func=cmd_validate)

    p = sub.add_parser("manifest", help="查看已生成资产")
    p.set_defaults(func=cmd_manifest)

    p = sub.add_parser("view", help="打开模型查看器看模型（默认看最新生成的一个）")
    p.add_argument("--asset", help="manifest 里的资产 id，如 starship/hull/v1（可省略版本号）")
    p.add_argument("--path", help="直接指定模型文件（绝对路径或仓库内相对路径）")
    p.add_argument("--view-port", type=int, default=8777, help="查看器起始端口，默认 8777")
    p.add_argument("--no-open", action="store_true", help="只打印地址，不自动打开浏览器")
    p.set_defaults(func=cmd_view)

    return parser


# @probe tool.exit-codes | 退出码语义, 额度不足不重试, 鉴权失败
def main(argv: Optional[List[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if getattr(args, "base_url", None):
        os.environ["TRIPO_BASE_URL"] = args.base_url
    if getattr(args, "proxy", None):
        os.environ["TRIPO_PROXY"] = args.proxy
    try:
        return args.func(args)
    except InsufficientCreditError as exc:
        print(f"[credit] {exc}", file=sys.stderr)
        print(
            "        额度不足：Key 是有效的（鉴权已通过），但账户余额不够创建这个任务。\n"
            "        处理：到 Tripo 控制台充值；或先用 --dry-run 验证计划、"
            "用 validate 检查已有 GLB（都不消耗额度）。",
            file=sys.stderr,
        )
        return 3
    except AuthError as exc:
        print(f"[auth ] {exc}", file=sys.stderr)
        print(
            "        排查：1) Key 是否 tsk_ 开头（tcli_ 是 client_id）\n"
            "              2) Key 与域名是否同区域（国内站 openapi.tripo3d.com / 国际站 openapi.tripo3d.ai）",
            file=sys.stderr,
        )
        return 2
    except TripoError as exc:
        print(f"[error] {exc}", file=sys.stderr)
        return 2
    except KeyboardInterrupt:
        print("\n已中断", file=sys.stderr)
        return 130


if __name__ == "__main__":
    raise SystemExit(main())
