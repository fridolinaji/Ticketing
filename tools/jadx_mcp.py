#!/usr/bin/env python3
"""
Klien MCP minimal untuk jadx-headless-mcp (transport HTTP/streamable).

Dipakai untuk decompile APK dan mengambil source class tanpa MCP tool bawaan
Hermes. Jalankan:
    python tools/jadx_mcp.py list
    python tools/jadx_mcp.py <tool> '<json-args>'
"""
from __future__ import annotations

import json
import sys
import urllib.error
import urllib.request

URL = "http://127.0.0.1:8791/mcp"
HEADERS = {
    "Content-Type": "application/json",
    "Accept": "application/json, text/event-stream",
}

_SESSION: str | None = None


def _post(payload: dict, session: str | None = None, tolerant: bool = False) -> dict:
    global _SESSION
    headers = dict(HEADERS)
    if session:
        headers["Mcp-Session-Id"] = session
    req = urllib.request.Request(URL, data=json.dumps(payload).encode(), headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=1800) as resp:
            raw = resp.read().decode("utf-8", "replace")
            sid = resp.headers.get("Mcp-Session-Id")
    except urllib.error.HTTPError as exc:
        if tolerant:
            return {}
        raise RuntimeError(f"HTTP {exc.code}: {exc.read().decode('utf-8', 'replace')[:400]}") from exc

    if sid:
        _SESSION = sid

    # streamable-http bisa balas SSE (event: message\ndata: {...})
    for line in raw.splitlines():
        if line.startswith("data:"):
            return json.loads(line[5:].strip())
    return json.loads(raw) if raw.strip() else {}


def connect() -> str:
    r = _post({
        "jsonrpc": "2.0", "id": 1, "method": "initialize",
        "params": {
            "protocolVersion": "2024-11-05",
            "capabilities": {},
            "clientInfo": {"name": "jadx-client", "version": "1"},
        },
    })
    _post({"jsonrpc": "2.0", "method": "notifications/initialized", "params": {}},
          _SESSION, tolerant=True)
    return _SESSION or ""


def call(tool: str, args: dict) -> dict:
    r = _post({
        "jsonrpc": "2.0", "id": 2, "method": "tools/call",
        "params": {"name": tool, "arguments": args},
    }, _SESSION)
    res = r.get("result", r)
    if isinstance(res, dict):
        content = res.get("content")
        if content:
            text = "\n".join(c.get("text", "") for c in content if c.get("type") == "text")
            if text:
                return {"text": text}
    return res


def main() -> None:
    if len(sys.argv) < 2:
        print(__doc__)
        raise SystemExit(1)

    connect()

    cmd = sys.argv[1]
    if cmd == "list":
        r = _post({"jsonrpc": "2.0", "id": 3, "method": "tools/list", "params": {}}, _SESSION)
        for t in r.get("result", {}).get("tools", []):
            print(f"- {t['name']}: {t.get('description', '')[:130]}")
            props = t.get("inputSchema", {}).get("properties", {})
            if props:
                req = [k for k, v in props.items() if v.get("required")]
                print(f"    required: {', '.join(req) if req else '-'}")
                print(f"    optional: {', '.join(k for k in props if k not in req)}")
        return

    args = json.loads(sys.argv[2]) if len(sys.argv) > 2 else {}
    out = call(cmd, args)
    if isinstance(out, dict) and "text" in out:
        print(out["text"])
    else:
        print(json.dumps(out, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
