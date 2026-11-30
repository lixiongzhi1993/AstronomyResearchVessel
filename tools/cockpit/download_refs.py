"""Download candidate reference photos from arbitrary URLs through the proxy.

Writes only files whose bytes look like real images (JPEG/PNG/WebP), so an
anti-bot HTML page can never masquerade as a photo.

Usage:
    python tools/cockpit/download_refs.py <out_dir> <url> [<url> ...]
"""

from __future__ import annotations

import os
import pathlib
import sys
import urllib.parse

import requests

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def is_image(payload: bytes) -> bool:
    """Return True when the payload starts with a known raster-image signature."""
    return (
        payload.startswith(b"\xff\xd8")
        or payload.startswith(b"\x89PNG")
        or payload[:4] == b"RIFF"
        or payload[:4] == b"GIF8"
    )


def main() -> int:
    """Download every URL into the directory given as argv[1]."""
    out_dir = pathlib.Path(sys.argv[1])
    out_dir.mkdir(parents=True, exist_ok=True)
    proxies = {"http": PROXY, "https": PROXY} if PROXY else None
    failures = 0
    for url in sys.argv[2:]:
        name = urllib.parse.unquote(pathlib.Path(urllib.parse.urlparse(url).path).name)
        if not name:
            name = "image.jpg"
        target = out_dir / name
        if target.exists():
            stem, suffix = target.stem, target.suffix
            counter = 2
            while target.exists():
                target = out_dir / f"{stem}-{counter}{suffix}"
                counter += 1
        try:
            response = requests.get(
                url,
                headers={"User-Agent": UA, "Accept": "image/*,*/*"},
                proxies=proxies,
                timeout=45,
            )
            response.raise_for_status()
        except requests.RequestException as error:
            failures += 1
            print(f"! {error} :: {url[:110]}")
            continue
        if not is_image(response.content) or len(response.content) < 12000:
            failures += 1
            print(f"! not an image ({len(response.content)} B) :: {url[:110]}")
            continue
        target.write_bytes(response.content)
        print(f"+ {target.name} ({len(response.content)} B)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
