import json, struct, sys, io
from PIL import Image
p = sys.argv[1]
data = open(p, "rb").read()
clen, ctype = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20+clen])
bin_off = 20 + clen
blen, btype = struct.unpack_from("<II", data, bin_off)
buf = data[bin_off+8:bin_off+8+blen]
for i, img in enumerate(j.get("images", [])):
    bv = j["bufferViews"][img["bufferView"]]
    start = bv.get("byteOffset", 0)
    raw = buf[start:start+bv["byteLength"]]
    try:
        im = Image.open(io.BytesIO(raw)); im.load()
        print(i, img.get("mimeType"), im.size, im.mode, "ok")
    except Exception as e:
        print(i, img.get("mimeType"), "FAIL", e)
