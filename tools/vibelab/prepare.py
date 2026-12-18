"""Validate SendVibeLab.md and optionally prepare a fresh, local CLI workspace."""
import argparse
import re
import shutil
from pathlib import Path

import yaml
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "docs/vibelab/SendVibeLab.md"


class UniqueLoader(yaml.SafeLoader):
    def construct_mapping(self, node, deep=False):
        result = super().construct_mapping(node, deep)
        if len(result) != len(node.value):
            raise ValueError(f"Duplicate YAML field near line {node.start_mark.line + 1}")
        return result


def prepare(source, output=None):
    blocks = re.findall(r"^```yaml[ \t]*\n(.*?)^```[ \t]*$", source.read_text("utf-8"), re.M | re.S)
    if len(blocks) != 1:
        raise ValueError("Expected one YAML block in SendVibeLab.md")
    cfg = yaml.load(blocks[0], Loader=UniqueLoader)
    app, version, build = cfg["app"], cfg["version"], cfg["build"]
    if str(app["id"]) != "7720303176066482227":
        raise ValueError("Unexpected Vibe Lab app ID")
    if build["repo_url"] != "https://github.com/lixiongzhi1993/AstronomyResearchVessel":
        raise ValueError("Check the target repository")
    if not re.fullmatch("[0-9a-f]{40}", build["commit_sha"]):
        raise ValueError("Expected a full Git commit SHA")
    if not app["description"].startswith("【PICO Space Program 参赛作品】"):
        raise ValueError("Missing competition prefix")
    if not 1 <= len(app["slogan"]) <= 80 or len(app["description"]) > 1000:
        raise ValueError("Check slogan and description length")
    if not 1 <= len(app["detail_images"]) <= 7 or len(app.get("videos", [])) > 3:
        raise ValueError("Check the number of images or videos")
    files = {}

    def asset(ref, role="image"):
        path = (source.parent / ref).resolve(strict=True)
        if not path.is_relative_to(source.parent.resolve()) or not path.is_file():
            raise ValueError(f"Expected a local file under {source.parent}")
        size = path.stat().st_size
        if role == "video":
            if path.suffix.lower() != ".mp4" or not 0 < size <= 500 * 1024**2:
                raise ValueError(f"Invalid MP4: {path.name}")
        else:
            icon = role == "icon"
            expected = (1024, 1024) if icon else (2560, 1440)
            formats = {".jpg": "JPEG", ".jpeg": "JPEG"}
            if not icon:
                formats[".png"] = "PNG"
            with Image.open(path) as image:
                if (image.size != expected or image.format != formats.get(path.suffix.lower())
                        or size > (4 if icon else 5) * 1024**2):
                    raise ValueError(f"Check image format, size and dimensions: {path.name}")
                image.verify()
        if files.setdefault(path.name.casefold(), path) != path:
            raise ValueError(f"Conflicting asset filenames: {path.name}")
        return "assets/" + path.name

    app["icon"] = asset(app["icon"], "icon")
    app["landscape"] = asset(app["landscape"])
    app["detail_images"] = [asset(x) for x in app["detail_images"]]
    for item in app.get("videos", []):
        item["file"] = asset(item["file"], "video")
        item["cover"] = asset(item["cover"])
    if output:
        output = output.resolve()
        if output.is_relative_to(ROOT):
            raise ValueError("Choose a new directory outside the Git repository")
        output.mkdir(parents=True, exist_ok=False)
        (output / "assets").mkdir()
        for path in files.values():
            shutil.copyfile(path, output / "assets" / path.name)
        (output / "vibelab.yaml").write_text(
            yaml.safe_dump(cfg, allow_unicode=True, sort_keys=False, width=2000), encoding="utf-8")
    print(f"{app['name']} {version['name']} | {len(files)} files | {build['commit_sha']}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, help="New external directory. Omit to validate only.")
    prepare(SOURCE, parser.parse_args().output)
