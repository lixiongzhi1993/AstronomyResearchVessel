"""把机腹突出的起落架 / 腹鳍收进机身，产出「起落架收起」变体 GLB。

为什么不用 Tripo 重做：多视图重建只能整机重算，机腹凸起要么留在轮廓里、要么被
裁切面削成一块平板（侧视底面变成一条硬直线）。这里的做法是在原网格上做纵向压缩，
几何、UV、贴图全部沿用原资产，凸起被压回腹部曲面之内，不产生开口或破面。

坐标约定：与 Tripo 原始 GLB 一致，单位米，长度轴为本地 +X，Y 向上，原点在包围盒中心。
"""

from __future__ import annotations

import argparse
import hashlib
import sys
from datetime import datetime, timezone
from pathlib import Path

import numpy as np

TOOL_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOL_DIR))

import glb_io  # noqa: E402  共用 GLB 读写底座，保证与原资产同一套对齐规则
import tripo  # noqa: E402  复用 manifest / 缩放换算，避免两处各写一套
import validate_glb  # noqa: E402


# ---------------------------------------------------------------------------
# 形变
# ---------------------------------------------------------------------------


def smoothstep(edge0: float, edge1: float, x: np.ndarray) -> np.ndarray:
    """标准 smoothstep：在 [edge0, edge1] 上给 0→1 的 C1 过渡，区间外截断。"""
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def retract_weight(
    x: np.ndarray,
    z: np.ndarray,
    x_range: tuple[float, float],
    fade: float,
    abs_z_range: tuple[float, float],
    invert_lateral: bool = False,
) -> np.ndarray:
    """算每个顶点的「回缩权重」，0 = 完全不动，1 = 回缩到位。

    - `x_range`：起落架在长度方向（米）的覆盖区间
    - `fade`：长度方向两端的过渡带宽度（米）。太窄会在腹部留下台阶
    - `abs_z_range`：对 |z| 的过渡带。**两侧腹鳍**取较大的下界（只动外缘，
      把中央机腹排除）；**中置腹鳍**要 `invert_lateral=True`（只动中央，
      把两侧机腹排除）。两端相等表示不做横向限制（整圈机腹一起收）
    """
    along = 1.0 - smoothstep(x_range[1], x_range[1] + fade, x)
    along = along * smoothstep(x_range[0] - fade, x_range[0], x)
    if abs_z_range[0] >= abs_z_range[1]:
        lateral = np.ones_like(along)
    else:
        lateral = smoothstep(abs_z_range[0], abs_z_range[1], np.abs(z))
        if invert_lateral:
            lateral = 1.0 - lateral
    return along * lateral


def recompute_normals(positions: np.ndarray, indices: np.ndarray) -> np.ndarray:
    """按面积加权重算法线。

    原模型在面板缝上按 UV / 硬边拆过顶点，这些点各自只属于一侧的面片，
    所以重算不会把锐利的面板线抹平。
    """
    normals = np.zeros_like(positions)
    tri = positions[indices]
    face = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
    for corner in range(3):
        np.add.at(normals, indices[:, corner], face)
    length = np.linalg.norm(normals, axis=1, keepdims=True)
    return np.divide(normals, length, out=np.zeros_like(normals), where=length > 1e-12)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="把机腹起落架收进机身，生成收起变体")
    parser.add_argument("input", help="输入 GLB")
    parser.add_argument("output", help="输出 GLB")
    parser.add_argument(
        "--pivot-y",
        type=float,
        default=-0.09,
        help="压缩基准高度（米，模型本地坐标）。高于它的顶点完全不动，默认 -0.09",
    )
    parser.add_argument(
        "--squash",
        type=float,
        default=0.15,
        help="回缩到位的纵向比例：凸起相对基准的伸出量压到该比例，默认 0.15",
    )
    parser.add_argument(
        "--rear-fins",
        default="-0.13,0.11,0.06,0,0",
        help="中后段起落架 xmin,xmax,fade,z_lo,z_hi（米），z_lo=z_hi 表示不限横向",
    )
    parser.add_argument(
        "--front-skid",
        default="0.23,0.49,0.06,0,0",
        help="前段起落架 xmin,xmax,fade,z_lo,z_hi（米）",
    )
    parser.add_argument(
        "--asset-id",
        help="写入 manifest 的资产 id（如 starship/anchor/v1）；不给就只写出 GLB",
    )
    parser.add_argument(
        "--manifest",
        default=str(TOOL_DIR / "manifest.json"),
        help="manifest 路径，默认 tools/tripo3d/manifest.json",
    )
    parser.add_argument(
        "--derived-from",
        default="starship/hull/v2",
        help="来源资产 id，用于追溯这份几何是从哪份资产改出来的",
    )
    parser.add_argument(
        "--size-target",
        default="anchor_model:0.19",
        help="目标尺寸，格式 role:米，逗号分隔，默认 anchor_model:0.19",
    )
    parser.add_argument("--tags", default="hologram,anchor_model", help="manifest 标签")
    args = parser.parse_args(argv)

    source = Path(args.input).resolve()
    target = Path(args.output).resolve()
    doc, binary = glb_io.read_glb(source)

    primitives = glb_io.mesh_primitives(doc)
    if len(primitives) != 1:
        raise SystemExit(f"期望单 primitive，实际 {len(primitives)} 个")

    prim = primitives[0]
    position_values, pos_offset, pos_bytes = glb_io.accessor_view(
        doc, binary, prim["attributes"]["POSITION"]
    )
    normal_values, nrm_offset, nrm_bytes = glb_io.accessor_view(
        doc, binary, prim["attributes"]["NORMAL"]
    )
    indices = glb_io.indices_of(doc, binary, prim)

    positions = np.array(position_values, dtype=np.float64)
    normals = np.array(normal_values, dtype=np.float32)

    x, y, z = positions[:, 0], positions[:, 1], positions[:, 2]

    rear = [float(v) for v in args.rear_fins.split(",")]
    front = [float(v) for v in args.front_skid.split(",")]

    weight_rear = retract_weight(x, z, (rear[0], rear[1]), rear[2], (rear[3], rear[4]))
    weight_front = retract_weight(
        x, z, (front[0], front[1]), front[2], (front[3], front[4]), invert_lateral=True
    )
    # 软并集：两处区域重叠时取较大权重，交界处不会出现折线
    weight = 1.0 - (1.0 - weight_rear) * (1.0 - weight_front)

    lower = y < args.pivot_y
    scale = 1.0 - weight * (1.0 - args.squash)
    new_positions = positions.copy()
    new_positions[:, 1] = np.where(lower, args.pivot_y + (y - args.pivot_y) * scale, y)

    moved = np.abs(new_positions - positions).max(axis=1) > 1e-6
    if not moved.any():
        raise SystemExit("没有任何顶点被移动：检查 --pivot-y 与两处区域参数")

    fresh = recompute_normals(new_positions, indices)
    blended = np.where(moved[:, None], fresh, normals)

    # 顶点数量不变 ⇒ 原地覆写 BIN，偏移与长度都不用动
    buffer = bytearray(binary)
    buffer[pos_offset : pos_offset + pos_bytes] = new_positions.astype("<f4").tobytes()
    buffer[nrm_offset : nrm_offset + nrm_bytes] = blended.astype("<f4").tobytes()

    pos_acc = doc["accessors"][prim["attributes"]["POSITION"]]
    pos_acc["min"] = [float(v) for v in new_positions.min(axis=0)]
    pos_acc["max"] = [float(v) for v in new_positions.max(axis=0)]

    glb_io.write_glb(target, doc, bytes(buffer))

    print(f"[ok  ] {source.name} -> {target}")
    print(f"       移动顶点 {int(moved.sum())} / {len(positions)}")
    print(
        f"       最低点 y {positions[:, 1].min():+.4f} -> {new_positions[:, 1].min():+.4f} m"
    )
    for label, spec in (("中后段腹鳍", rear), ("前段腹鳍", front)):
        for x0 in np.arange(spec[0], spec[1], 0.04):
            band = (positions[:, 0] >= x0) & (positions[:, 0] < x0 + 0.04)
            if not band.any():
                continue
            print(
                f"       {label} x={x0:+.2f} ymin "
                f"{positions[band, 1].min():+.4f} -> {new_positions[band, 1].min():+.4f}"
            )

    if args.asset_id:
        register_asset(args, target)
    return 0


def register_asset(args: argparse.Namespace, glb_path: Path) -> None:
    """把派生产物写进 manifest。

    Tripo 生成的资产走 `tripo.finalize_output`，那里带着 task_id 与额度；
    派生产物没有任务，所以这里补齐同样的字段（预算校验、spatial 缩放、sha256），
    只把 `task_id` 留空、记 `task_type=derived`，避免下游把派生资产当成云端产物。
    """
    info = validate_glb.inspect(glb_path)
    problems = validate_glb.check(
        info,
        max_triangles=3000,
        expect_height_m=None,
        max_materials=1,
        max_texture=1024,
        allow_skin=False,
    )
    for problem in problems:
        print(f"[warn] {args.asset_id}: {problem}")

    targets = {}
    for chunk in args.size_target.split(","):
        role, _, meters = chunk.partition(":")
        if role.strip() and meters.strip():
            targets[role.strip()] = float(meters)

    spatial_variants = {
        role: tripo.scale_block(info, meters, "x") for role, meters in targets.items()
    }

    manifest_path = Path(args.manifest).resolve()
    manifest = tripo.load_manifest(manifest_path)
    record = {
        "id": args.asset_id,
        "category": args.asset_id.split("/")[0],
        "name": args.asset_id.split("/")[1],
        "variant": int(args.asset_id.rsplit("v", 1)[-1]),
        "tags": [tag for tag in args.tags.split(",") if tag],
        "prompt": None,
        "params": {
            "pivot_y": args.pivot_y,
            "squash": args.squash,
            "rear_fins": args.rear_fins,
            "front_skid": args.front_skid,
            "tool": "tools/tripo3d/retract_gear.py",
        },
        "task_id": None,
        "task_type": "derived",
        "credits": 0.0,
        "files": {"glb": tripo.rel(glb_path), "preview": None},
        "sha256": hashlib.sha256(glb_path.read_bytes()).hexdigest(),
        "metrics": {
            "triangles": info["triangles"],
            "materials": info["materials"],
            "textures": info["textures"],
            "texture_sizes": info["texture_sizes"],
            "size_m": info["size_m"],
            "skins": info["skins"],
            "animations": info["animations"],
        },
        "spatial": spatial_variants.get("anchor_model")
        or tripo.scale_block(info, None, "x"),
        "spatial_variants": spatial_variants,
        "warnings": problems,
        "derived_from": args.derived_from,
        "created_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }
    manifest["assets"][args.asset_id] = record
    tripo.save_manifest(manifest_path, manifest)
    print(f"[ok  ] manifest += {args.asset_id}（derived_from={args.derived_from}）")
    for role, block in spatial_variants.items():
        print(
            f"       spatial[{role}]: scale={block['scale']} "
            f"pivot_bottom_offset_m={block['pivot_bottom_offset_m']} "
            f"(target {block['target_size_m']} m along {block['target_axis']})"
        )


if __name__ == "__main__":
    sys.exit(main())
