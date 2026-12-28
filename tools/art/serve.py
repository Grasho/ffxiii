"""Serves this folder and saves what its pages draw: python -I tools/art/serve.py OUTPUT_FOLDER

Then open these in Chrome started with --use-angle=vulkan (Direct3D leaves speckles):
http://127.0.0.1:8713/worlds.html?scene=worlds&n=60&type=image/webp&save=start_scene.webp
http://127.0.0.1:8713/worlds.html?scene=icon_worlds&w=432&h=432&n=200&type=image/webp&save=icon_scene.webp
The page reloads itself until the picture is complete.
"""
import http.server
import re
import sys
from pathlib import Path

OUTPUT = Path(sys.argv[1]).resolve()


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args):
        super().__init__(*args, directory=str(Path(__file__).resolve().parent))

    def do_POST(self):
        name = re.fullmatch(r"/save/([\w-]+\.(?:png|webp))", self.path)
        if not name:
            return self.send_error(404)
        (OUTPUT / name[1]).write_bytes(self.rfile.read(int(self.headers["Content-Length"])))
        self.send_response(204)
        self.end_headers()


http.server.ThreadingHTTPServer(("127.0.0.1", 8713), Handler).serve_forever()
