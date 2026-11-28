#!/usr/bin/env python3
"""Minimal fake of the GitHub REST endpoints ArchLens uses, serving one local directory."""
import json, os, sys, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = os.path.abspath(sys.argv[1]); PORT = int(sys.argv[2])
OWNER, REPO = "acme", "shop"
SHA = sys.argv[3] if len(sys.argv) > 3 else "0123456789abcdef0123456789abcdef01234567"
FILES = sorted(os.path.relpath(os.path.join(d, f), ROOT).replace(os.sep, "/")
               for d, _, fs in os.walk(ROOT) for f in fs)

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body, ctype="application/json"):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); base = f"/repos/{OWNER}/{REPO}"
        if u.path == base: return self.send(200, {"default_branch": "main"})
        if u.path == base + "/commits/main": return self.send(200, {"sha": SHA})
        if u.path.startswith(base + "/git/trees/"):
            return self.send(200, {"sha": SHA, "truncated": False, "tree": [
                {"path": p, "type": "blob", "size": os.path.getsize(os.path.join(ROOT, p))} for p in FILES]})
        if u.path.startswith(base + "/contents/"):
            rel = urllib.parse.unquote(u.path[len(base + "/contents/"):])
            full = os.path.abspath(os.path.join(ROOT, rel))
            if full.startswith(ROOT + os.sep) and os.path.isfile(full):
                return self.send(200, open(full, "rb").read(), "application/octet-stream")
        self.send(404, {"message": "Not Found"})

ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
