"""Download selected Wikimedia Commons files to a local reference folder.

Usage:
    python tools/cockpit/download_commons.py <out_dir> <url> [<url> ...]

The proxy is required on this machine (direct access to upload.wikimedia.org
times out). Files are saved with a name derived from the URL.
"""

from __future__ import annotations

import os
import pathlib
import sys
import urllib.parse

import requests

USER_AGENT = (
    "SpaceTravelerAssetResearch/1.0 "
    "(offline art reference collection; contact: dev@spacetraveler.local)"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def main() -> int:
    """Download every URL argument into the first argument directory."""
    out_dir = pathlib.Path(sys.argv[1])
    out_dir.mkdir(parents=True, exist_ok=True)
    failures = 0
    for url in sys.argv[2:]:
        name = urllib.parse.unquote(pathlib.Path(urllib.parse.urlparse(url).path).name)
        target = out_dir / name
        try:
            response = requests.get(
                url,
                headers={"User-Agent": USER_AGENT},
                proxies={"http": PROXY, "https": PROXY},
                timeout=60,
            )
            response.raise_for_status()
            target.write_bytes(response.content)
            print(f"+ {target} ({len(response.content)} B)")
        except requests.RequestException as error:
            failures += 1
            print(f"! {url}: {error}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
