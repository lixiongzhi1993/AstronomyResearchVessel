"""Generate offline wake-name syllable IDs from Unicode 17.0 Unihan.
Run with python tools/companion_voice/wake_pinyin.py path/to/Unihan.zip
Source: https://www.unicode.org/Public/17.0.0/ucd/Unihan.zip
License: app/src/main/resources/wake/UnicodeLicense.txt
"""
import hashlib
from pathlib import Path
import struct
import sys
import unicodedata
import zipfile

source = Path(sys.argv[1])
if hashlib.sha256(source.read_bytes()).hexdigest() != "f7a48b2b545acfaa77b2d607ae28747404ce02baefee16396c5d2d7a8ef34b5e":
    raise ValueError("Expected Unicode 17.0 Unihan.zip")
with zipfile.ZipFile(source) as archive:
    lines = archive.read("Unihan_Readings.txt").decode().splitlines()

ids = {}
table = [0] * (0xA000 - 0x4E00)
for line in lines:
    if "\tkMandarin\t" not in line:
        continue
    code, _, readings = line.split("\t")
    index = int(code[2:], 16) - 0x4E00
    if 0 <= index < len(table):
        # First reading, remove only tone marks (preserve the diaeresis in ü).
        syllable = unicodedata.normalize("NFD", readings.split()[0])
        syllable = syllable.translate(dict.fromkeys(map(ord, "\u0304\u0301\u030c\u0300")))
        table[index] = ids.setdefault(syllable, len(ids) + 1)

out = Path(__file__).resolve().parents[2] / "app/src/main/resources/wake/mandarin.bin"
out.write_bytes(struct.pack(f">{len(table)}H", *table))
print(len(table) - table.count(0), "characters,", len(ids), "syllables")
