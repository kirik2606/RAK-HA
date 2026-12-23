"""Disposable HTTPS proxy and status fixtures, with a real IPv4 TCP alternate listener."""
import asyncio
import json
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import ssl
import sys
import threading
from urllib.parse import urlsplit

class Proxy(BaseHTTPRequestHandler):
    lock = threading.Lock()
    def log_message(self, *_):
        pass
    def do_POST(self):
        if not self.path.startswith("/api/rak_ha/v2/") or "?" in self.path:
            self.send_error(404)
            return
        size = int(self.headers.get("Content-Length", "0"))
        if not 0 < size <= 8192:
            self.send_error(400)
            return
        body = self.rfile.read(size)
        headers = {"Content-Type": "application/json",
                   "X-Forwarded-For": "203.0.113.10", "X-Forwarded-Proto": "https",
                   "Connection": "close"}
        if "X-RAK-Session" in self.headers:
            headers["X-RAK-Session"] = self.headers["X-RAK-Session"]
        upstream = HTTPConnection("127.0.0.1", 8123, timeout=40, source_address=("127.0.0.2", 0))
        try:
            upstream.request("POST", self.path, body, headers)
            response = upstream.getresponse()
            data = response.read(65537)
            uncertain = self.path == '/api/rak_ha/v2/command.execute' and (self.server.folder / 'uncertain-mode').exists()
            if uncertain:
                with self.lock:
                    counter = self.server.folder / 'uncertain-attempts'
                    counter.write_text(str((int(counter.read_text()) if counter.exists() else 0) + 1))
                if response.status == 200 and json.loads(data).get('result', {}).get('status') == 'sent':
                    self.send_response(503)
                    self.send_header('Retry-After', '0')
                    data = b'{}'
                else:
                    self.send_response(response.status)
            else:
                self.send_response(response.status)
            # Keep diagnostics strictly bounded: no bodies, tokens, headers, IDs or URLs.
            operation = self.path.rsplit("/", 1)[-1]
            if not operation.replace(".", "").replace("_", "").isalnum() or len(operation) > 40:
                operation = "other"
            category = "ok" if response.status < 400 else "http_error"
            if response.status >= 400:
                try:
                    error = json.loads(data).get("error")
                    if error in ("invalid_request", "forbidden", "limited", "busy", "unavailable", "not_found", "too_large"):
                        category = error
                except (ValueError, AttributeError):
                    category = "non_api_http_error"
            print("proxy operation", operation, "status", response.status, "category", category, flush=True)
            # The disposable HTTP/1.0 frontend closes after each response. Declare
            # that explicitly so a client cannot reuse a socket already being closed.
            # Keep each POST one-shot; no retry or TLS relaxation is involved.
            self.send_header("Connection", "close")
            self.close_connection = True
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        except (OSError, TimeoutError):
            # Never repeat a POST: an upstream operation could already have executed.
            print('proxy upstream unavailable; no retry', flush=True)
            self.close_connection = True
            raise
        finally:
            upstream.close()

class Status(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass
    def do_GET(self):
        self.do_POST()
    def do_POST(self):
        size = int(self.headers.get("Content-Length", "0"))
        if size:
            self.rfile.read(min(size, 8192))
        self.send_response(self.server.code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", "2")
        if self.server.code == 503:
            self.send_header("Retry-After", "0")
        self.end_headers()
        self.wfile.write(b"{}")

async def copy(reader, writer):
    while data := await reader.read(16384):
        writer.write(data)
        await writer.drain()

async def relay(reader, writer, host, port):
    upstream = None
    tasks = []
    try:
        incoming, upstream = await asyncio.open_connection(host, port)
        tasks = [asyncio.create_task(copy(reader, upstream)), asyncio.create_task(copy(incoming, writer))]
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
    except (OSError, asyncio.CancelledError):
        pass
    finally:
        for task in tasks:
            task.cancel()
        if tasks:
            await asyncio.gather(*tasks, return_exceptions=True)
        for stream in (upstream, writer):
            if stream:
                stream.close()
                try:
                    await stream.wait_closed()
                except OSError:
                    pass

async def main():
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise RuntimeError("CI only")
    folder = Path(sys.argv[1])
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    tls.load_cert_chain(folder / "leaf.pem", folder / "leaf.key")
    servers = []
    for port, handler, code in [(18443, Proxy, None), (18444, Status, 503),
                                (18445, Status, 400), (18446, Status, 403),
                                (18447, Status, 429), (18448, Status, 409),
                                (18449, Status, 413), (18450, Status, 502),
                                (18451, Status, 504), (18452, Status, 401)]:
        server = ThreadingHTTPServer(("127.0.0.1", port), handler)
        server.code = code
        server.folder = folder
        server.socket = tls.wrap_socket(server.socket, server_side=True)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        servers.append(server)
    try:
        while not (folder / "local-origin").is_file():
            await asyncio.sleep(.2)
        origin = urlsplit((folder / "local-origin").read_text())
        # Bind the actual non-loopback interface and an OS-selected port; no proxy TLS termination here.
        async with await asyncio.start_server(lambda r,w: relay(r,w,origin.hostname,origin.port),origin.hostname,0) as alternate:
            (folder / "alternate-port").write_text(str(alternate.sockets[0].getsockname()[1]))
            await alternate.serve_forever()
    finally:
        for server in servers:
            server.server_close()

if __name__ == "__main__":
    asyncio.run(main())
