"""仅向本机回放工具提供原片和短关键帧对照片，退出时删除临时片。"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re
import subprocess
import tempfile


def samples():
    original = Path("app/src/main/assets/media/sample_2d.mp4")
    with tempfile.TemporaryDirectory() as directory:
        import imageio_ffmpeg

        sample = Path(directory) / "short.mp4"
        subprocess.run([
            imageio_ffmpeg.get_ffmpeg_exe(), "-nostdin", "-loglevel", "error",
            "-i", str(original), "-c:v", "libx264", "-preset", "veryfast",
            "-crf", "20", "-threads", "3", "-g", "5", "-keyint_min", "5",
            "-sc_threshold", "0", "-c:a", "copy", "-movflags", "+faststart", str(sample),
        ], check=True)
        page = b'<title>QA101</title><video src="/clip.mp4" controls preload="metadata"></video>'
        return {
            "/page.html": page, "/short.html": page.replace(b"clip.mp4", b"short.mp4"),
            "/clip.mp4": original.read_bytes(), "/short.mp4": sample.read_bytes(),
        }


class Handler(BaseHTTPRequestHandler):
    def do_HEAD(self):
        self.do_GET(False)

    def do_GET(self, body=True):
        data = files.get(self.path)
        if data is None:
            return self.send_error(404)
        start, end = 0, len(data) - 1
        header = self.headers.get("Range")
        if header:
            span = re.fullmatch(r"bytes=(\d+)-(\d*)", header)
            if not span:
                return self.send_error(416)
            start, end = int(span[1]), min(int(span[2] or end), end)
            if start > end:
                return self.send_error(416)
        self.send_response(206 if header else 200)
        if header:
            self.send_header("Content-Range", f"bytes {start}-{end}/{len(data)}")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Type", "text/html" if self.path.endswith(".html") else "video/mp4")
        self.send_header("Content-Length", str(end - start + 1))
        self.end_headers()
        if body:
            self.wfile.write(data[start:end + 1])


if __name__ == "__main__":
    files = samples()
    with ThreadingHTTPServer(("127.0.0.1", 18925), Handler) as server:
        server.serve_forever()
