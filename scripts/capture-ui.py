#!/usr/bin/env python3
"""用 Chrome DevTools Protocol 采集真实预览页四视口与状态截图（无第三方依赖）。

用法：python scripts/capture-ui.py
输出：docs/screenshots/ 下的 viewport-*.png / state-*.png / variant-*.png
"""
import base64
import json
import os
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "docs" / "screenshots"
INDEX = ROOT / "ui" / "card-preview" / "index.html"
CHROME = os.environ.get(
    "CHROME_EXE",
    r"C:\Program Files\Google\Chrome\Application\chrome.exe",
)

SHOTS = [
    ("viewport-1440.png", 1440, 1000, "default", None),
    ("viewport-1024.png", 1024, 1000, "default", None),
    ("viewport-768.png", 768, 1000, "default", None),
    ("viewport-390.png", 390, 900, "default", None),
    ("state-empty.png", 1440, 1000, "empty", None),
    ("state-error.png", 1440, 1000, "error", None),
    ("state-loading.png", 1440, 1000, "loading", None),
    ("variant-alert.png", 1440, 1000, "default", "alert"),
    ("variant-instruction.png", 1440, 1000, "default", "instruction"),
    ("variant-daily.png", 1440, 1000, "default", "daily"),
]


class Cdp:
    def __init__(self, ws_url: str):
        host_port, path = ws_url.split("://", 1)[1].split("/", 1)
        host, port = host_port.split(":")
        self.sock = socket.create_connection((host, int(port)), timeout=20)
        key = base64.b64encode(os.urandom(16)).decode()
        req = (
            f"GET /{path} HTTP/1.1\r\nHost: {host_port}\r\n"
            "Upgrade: websocket\r\nConnection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n"
        )
        self.sock.sendall(req.encode())
        buf = b""
        while b"\r\n\r\n" not in buf:
            buf += self.sock.recv(4096)
        if b"101" not in buf.split(b"\r\n", 1)[0]:
            raise RuntimeError("WebSocket 握手失败")
        self.buf = buf.split(b"\r\n\r\n", 1)[1]
        self.seq = 0

    def _recv_exact(self, n: int) -> bytes:
        while len(self.buf) < n:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise RuntimeError("WebSocket 连接关闭")
            self.buf += chunk
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def _send(self, text: str):
        payload = text.encode()
        header = bytearray([0x81])
        n = len(payload)
        if n < 126:
            header.append(0x80 | n)
        elif n < 65536:
            header.append(0x80 | 126)
            header.extend(struct.pack("!H", n))
        else:
            header.append(0x80 | 127)
            header.extend(struct.pack("!Q", n))
        mask = os.urandom(4)
        header.extend(mask)
        masked = bytes(b ^ mask[i % 4] for i, b in enumerate(payload))
        self.sock.sendall(bytes(header) + masked)

    def _read(self) -> str:
        while True:
            b1, b2 = self._recv_exact(2)
            opcode = b1 & 0x0F
            n = b2 & 0x7F
            if n == 126:
                n = struct.unpack("!H", self._recv_exact(2))[0]
            elif n == 127:
                n = struct.unpack("!Q", self._recv_exact(8))[0]
            if b2 & 0x80:
                mask = self._recv_exact(4)
                data = bytes(b ^ mask[i % 4] for i, b in enumerate(self._recv_exact(n)))
            else:
                data = self._recv_exact(n)
            if opcode == 1:
                return data.decode()
            if opcode == 8:
                raise RuntimeError("WebSocket 被对端关闭")

    def call(self, method: str, params: dict = None):
        params = params or {}
        self.seq += 1
        mid = self.seq
        self._send(json.dumps({"id": mid, "method": method, "params": params}))
        while True:
            msg = json.loads(self._read())
            if msg.get("id") == mid:
                if "error" in msg:
                    raise RuntimeError(f"{method}: {msg['error']}")
                return msg.get("result", {})

    def close(self):
        self.sock.close()


def capture_one(cdp, url: str, width: int, height: int, out_name: str):
    cdp.call("Page.navigate", {"url": url})
    time.sleep(0.35)
    cdp.call("Emulation.setDeviceMetricsOverride", {
        "width": width, "height": height, "deviceScaleFactor": 1, "mobile": False,
    })
    time.sleep(0.25)
    metrics = cdp.call("Runtime.evaluate", {
        "expression": "JSON.stringify({inner:innerWidth,scroll:document.documentElement.scrollWidth})",
        "returnByValue": True,
    })["result"]["value"]
    shot = cdp.call("Page.captureScreenshot", {"format": "png", "captureBeyondViewport": False})
    (OUT / out_name).write_bytes(base64.b64decode(shot["data"]))
    print(f"{out_name}: {metrics}")


def main():
    if not Path(CHROME).exists():
        print("未找到 Chrome：" + CHROME, file=sys.stderr)
        return 1
    OUT.mkdir(parents=True, exist_ok=True)
    # 可选：--shot <html路径或URL> <png文件名> <宽> <高>，可重复，用于采集真实终端/表格证据
    extra = []
    argv = sys.argv[1:]
    if argv and argv[0] == "--shot":
        i = 0
        while i < len(argv) and argv[i] == "--shot":
            src, name, w, h = argv[i + 1], argv[i + 2], int(argv[i + 3]), int(argv[i + 4])
            extra.append((src, name, w, h))
            i += 5
    profile = tempfile.mkdtemp(prefix="ui-cdp-")
    url = INDEX.as_uri()
    proc = subprocess.Popen(
        [CHROME, "--headless=new", "--no-sandbox", "--disable-gpu",
         "--hide-scrollbars", "--remote-debugging-port=0",
         f"--user-data-dir={profile}", url],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    try:
        port_file = Path(profile) / "DevToolsActivePort"
        for _ in range(60):
            if port_file.exists():
                break
            time.sleep(0.2)
        port = port_file.read_text().splitlines()[0]
        pages = json.load(urllib.request.urlopen(f"http://127.0.0.1:{port}/json"))
        page = next(p for p in pages if p.get("type") == "page")
        cdp = Cdp(page["webSocketDebuggerUrl"])
        cdp.call("Page.enable")
        cdp.call("Runtime.enable")
        if extra:
            for src, name, w, h in extra:
                target = src if src.startswith(("http://", "https://", "file://")) else Path(src).resolve().as_uri()
                capture_one(cdp, target, w, h, name)
        else:
            for name, width, height, state, variant in SHOTS:
                q = f"?state={state}" + (f"&variant={variant}" if variant else "")
                capture_one(cdp, url + q, width, height, name)
        cdp.close()
        return 0
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
        shutil.rmtree(profile, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
