"""在本机有时限地提供五组网页对照，沿用原 Range 响应与同源片源。"""
from http.server import ThreadingHTTPServer
from pathlib import Path
from threading import Timer, Thread
import subprocess
import sys
import importlib.util

spec = importlib.util.spec_from_file_location(
    "samples", Path(__file__).parent.parent / "v1.0.1-followup" / "serve_samples.py"
)
source = importlib.util.module_from_spec(spec)
spec.loader.exec_module(source)
source.files = source.samples()
source.files.update({
    "/blank.html": b"<title>Blank</title>",
    "/text.html": b"<title>Text</title><h1>Welcome aboard</h1>" + b"<p>SpaceTraveler</p>" * 50,
    "/poster.html": b'<title>Poster</title><img width="512" src="data:image/svg+xml,%3Csvg%20xmlns=%22http://www.w3.org/2000/svg%22%20width=%22512%22%20height=%22256%22%3E%3Crect%20width=%22512%22%20height=%22256%22%20fill=%22blue%22/%3E%3C/svg%3E">',
    "/lazy.html": source.files["/page.html"].replace(b"metadata", b"none"),
})
with ThreadingHTTPServer(("127.0.0.1", 18925), source.Handler) as server:
    if len(sys.argv) == 1:
        Timer(450, server.shutdown).start()
        server.serve_forever()
    else:
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            subprocess.run([sys.executable, "-X", "utf8", "tools/perf/qa_replay.py", *sys.argv[1:]], check=True)
        finally:
            server.shutdown()
            worker.join()
