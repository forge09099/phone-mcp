#!/usr/bin/env python3
"""Thin client for Forge Phone MCP (Note20).

Usage:
  PHONE_MCP_TOKEN=<token> python3 phone_mcp.py [--url http://<phone-ip>:8930] init
  PHONE_MCP_TOKEN=<token> python3 phone_mcp.py list
  PHONE_MCP_TOKEN=<token> python3 phone_mcp.py call device_info
  PHONE_MCP_TOKEN=<token> python3 phone_mcp.py call tap '{"x": 500, "y": 800}'
  PHONE_MCP_TOKEN=<token> python3 phone_mcp.py screenshot out.png

Token can also come from a file: --token-file <path> (first line is the token).
"""
import argparse
import base64
import json
import os
import sys
import urllib.request

_id = 0


def rpc(url, token, method, params=None):
    global _id
    _id += 1
    body = {"jsonrpc": "2.0", "id": _id, "method": method}
    if params is not None:
        body["params"] = params
    req = urllib.request.Request(
        url.rstrip("/") + "/mcp",
        data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json", "Authorization": f"Bearer {token}"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", default=os.environ.get("PHONE_MCP_URL", "http://<phone-ip>:8930"))
    ap.add_argument("--token-file", default=None)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("init")
    sub.add_parser("list")
    c = sub.add_parser("call")
    c.add_argument("tool")
    c.add_argument("args", nargs="?", default="{}")
    s = sub.add_parser("screenshot")
    s.add_argument("out")
    a = ap.parse_args()

    token = os.environ.get("PHONE_MCP_TOKEN", "")
    if a.token_file:
        with open(a.token_file) as f:
            token = f.read().strip()
    if not token:
        print("no token: set PHONE_MCP_TOKEN or --token-file", file=sys.stderr)
        return 2

    if a.cmd == "init":
        print(json.dumps(rpc(a.url, token, "initialize", {
            "protocolVersion": "2024-11-05", "capabilities": {},
            "clientInfo": {"name": "phone-mcp-client", "version": "1.0"}}), indent=1))
    elif a.cmd == "list":
        r = rpc(a.url, token, "tools/list")
        for t in r["result"]["tools"]:
            print(t["name"])
    elif a.cmd == "call":
        r = rpc(a.url, token, "tools/call", {"name": a.tool, "arguments": json.loads(a.args)})
        print(json.dumps(r, indent=1, ensure_ascii=False))
    elif a.cmd == "screenshot":
        r = rpc(a.url, token, "tools/call", {"name": "screenshot", "arguments": {}})
        for item in r["result"]["content"]:
            if item.get("type") == "image":
                with open(a.out, "wb") as f:
                    f.write(base64.b64decode(item["data"]))
                print(f"saved {a.out}")
                return 0
        print("no image in response", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
