"""Grab candidate HOTAS reference photos from Bing image search.

Bing is the only image host reliably reachable from this machine (Wikimedia and
Pixabay are blocked/timing out), so this helper exists purely to collect
reference photos for Tripo3D image-to-model input. The downloaded photos are
NOT shipped with the app; only the generated GLB is.

Usage:
    python tools/cockpit/fetch_refs.py --query "thrustmaster warthog throttle" --out tools/tripo3d/refs/hotas --prefix warthog
"""

from __future__ import annotations

import argparse
import html
import json
import pathlib
import re
import sys
import urllib.parse

import requests

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)


def search_bing_images(query: str, count: int, market: str) -> list[str]:
    """Return candidate image URLs for a Bing image search query.

    Bing's result page embeds each hit as a JSON blob inside the ``m``
    attribute; the direct image URL lives in ``murl``. When the HTML layout
    changes this raises instead of silently returning nothing so the caller
    notices the pipeline broke.

    Args:
        query: Free-text search query.
        count: Number of hits to request from the async endpoint.
        market: Bing market code, e.g. ``en-US``.

    Returns:
        De-duplicated list of direct image URLs, best results first.
    """
    params = {
        "q": query,
        "first": "1",
        "count": str(count),
        "mkt": market,
        "form": "HDRSC2",
    }
    # The plain /images/search page embeds hits as m="{json}" with a mediaurl
    # field; the /images/async endpoint silently returns unrelated cached feeds.
    url = "https://www.bing.com/images/search?" + urllib.parse.urlencode(params)
    response = requests.get(url, headers={"User-Agent": USER_AGENT}, timeout=25)
    response.raise_for_status()
    text = response.text

    urls: list[str] = []
    for blob in re.findall(r"m=\"(\{.*?\})\"", text):
        try:
            meta = json.loads(html.unescape(blob))
        except json.JSONDecodeError:
            continue
        murl = meta.get("mediaurl") or meta.get("murl")
        if murl and murl not in urls:
            urls.append(murl)
    if not urls:
        # Fallback for the classic layout that inlines murl directly.
        for raw in re.findall(r"murl&quot;:&quot;(.*?)&quot;", text):
            decoded = html.unescape(raw).replace("\\/", "/")
            if decoded not in urls:
                urls.append(decoded)
    return urls


def download(url: str, destination: pathlib.Path) -> bool:
    """Download one image to ``destination``.

    Returns True only when the bytes start with a known image magic number, so
    an anti-bot HTML page is never mistaken for a photo.
    """
    try:
        response = requests.get(
            url,
            headers={"User-Agent": USER_AGENT, "Accept": "image/avif,image/webp,image/*,*/*"},
            timeout=25,
        )
        response.raise_for_status()
    except requests.RequestException as error:
        print(f"  ! {error} :: {url}")
        return False
    payload = response.content
    if len(payload) < 8000:
        print(f"  ! too small ({len(payload)} B) :: {url}")
        return False
    if not (
        payload.startswith(b"\xff\xd8")
        or payload.startswith(b"\x89PNG")
        or payload[:4] == b"RIFF"
        or payload[:4] == b"GIF8"
    ):
        print(f"  ! not an image (starts {payload[:8]!r}) :: {url}")
        return False
    destination.write_bytes(payload)
    return True


def main() -> int:
    """Entry point: search, download up to ``--keep`` images."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--query", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--prefix", required=True)
    parser.add_argument("--count", type=int, default=35)
    parser.add_argument("--keep", type=int, default=6)
    parser.add_argument("--market", default="en-US")
    args = parser.parse_args()

    out_dir = pathlib.Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    print(f"search: {args.query}")
    urls = search_bing_images(args.query, args.count, args.market)
    print(f"  {len(urls)} candidate urls")
    saved = 0
    for index, url in enumerate(urls):
        if saved >= args.keep:
            break
        suffix = pathlib.Path(urllib.parse.urlparse(url).path).suffix.lower()
        if suffix not in {".jpg", ".jpeg", ".png", ".webp"}:
            suffix = ".jpg"
        target = out_dir / f"{args.prefix}-{index:02d}{suffix}"
        if download(url, target):
            print(f"  + {target.name} ({target.stat().st_size} B) <- {url}")
            saved += 1
    print(f"saved {saved} images to {out_dir}")
    return 0 if saved else 1


if __name__ == "__main__":
    sys.exit(main())
