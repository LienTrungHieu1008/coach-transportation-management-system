"""Slow fake Gemini endpoint for TC5-P11-03 (no real provider, no key).

Usage: python -I gemini_stub.py <port> <payload_file> <sleep_seconds>
Records only the JSON body of each POST (never headers, so the API key header is not stored), waits, then
answers 500. The backend must time out first (GEMINI_TIMEOUT <= PT10S) and return its fallback.
"""
import http.server
import json
import sys
import time

PORT, OUT, SLEEP = int(sys.argv[1]), sys.argv[2], float(sys.argv[3])


class Handler(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        with open(OUT, "a", encoding="utf-8") as out:
            out.write(json.dumps({"received_at": time.time(), "path": self.path.split("?", 1)[0],
                                  "body": body.decode("utf-8", "replace")}, ensure_ascii=False) + "\n")
        time.sleep(SLEEP)
        try:
            self.send_response(500)
            self.end_headers()
        except OSError:
            pass  # the backend already gave up (timeout) and closed the connection

    def log_message(self, *args):
        pass


http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
