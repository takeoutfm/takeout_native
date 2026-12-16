#!/usr/bin/env python3
"""Development listener for a TAKEOUT_REPORT build (src/report.ts): the app posts lines to /r,
appended to OUT; it polls GET /cmd for JavaScript to run, the oldest .js file in CMD.

    scripts/listen.py <address> <out file> <command dir>     e.g. 192.168.1.10:8765 report.txt cmd
"""
import http.server, sys, os, datetime, time
(HOST, PORT), OUT, CMD = sys.argv[1].rsplit(':', 1), sys.argv[2], sys.argv[3]
os.makedirs(CMD, exist_ok=True)
class H(http.server.BaseHTTPRequestHandler):
    def _h(self, code, body=b''):
        self.send_response(code)
        self.send_header('Access-Control-Allow-Origin', '*')
        self.send_header('Access-Control-Allow-Headers', '*')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers(); self.wfile.write(body)
    def do_OPTIONS(self): self._h(204)
    def do_GET(self):
        if not self.path.startswith('/cmd'): return self._h(404)
        for _ in range(50):  # long poll, 25 s
            files = sorted(f for f in os.listdir(CMD) if f.endswith('.js'))
            if files:
                p = os.path.join(CMD, files[0]); body = open(p, 'rb').read(); os.rename(p, p + '.done')
                return self._h(200, body)
            time.sleep(0.5)
        self._h(204)
    def do_POST(self):
        n = int(self.headers.get('Content-Length', 0))
        body = self.rfile.read(n).decode('utf-8', 'replace')
        with open(OUT, 'a') as f: f.write(datetime.datetime.now().strftime('%H:%M:%S') + ' ' + body + '\n')
        self._h(204)
    def log_message(self, *a): pass
class S(http.server.ThreadingHTTPServer): daemon_threads = True
S((HOST, int(PORT)), H).serve_forever()
