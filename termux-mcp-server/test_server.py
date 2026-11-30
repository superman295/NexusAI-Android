#!/usr/bin/env python3
"""End-to-end tests for OpenPhoneUse Advanced Termux MCP & Bridge Server."""

from __future__ import annotations

import json
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

from server import create_server


class TermuxMcpServerTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.token = "test-secret-token-xyz"
        self.srv = create_server("127.0.0.1", 0, self.token, self.tmp.name)
        self.port = self.srv.server_address[1]
        self.base = f"http://127.0.0.1:{self.port}"
        self.thread = threading.Thread(target=self.srv.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.srv.shutdown()
        self.srv.server_close()
        self.tmp.cleanup()

    def _req(self, path: str, method: str = "GET", body: dict | None = None, auth: bool = True) -> tuple[int, dict, dict]:
        headers = {"Content-Type": "application/json"}
        if auth:
            headers["Authorization"] = f"Bearer {self.token}"
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=10) as resp:
                raw = resp.read().decode("utf-8")
                return resp.status, (json.loads(raw) if raw else {}), dict(resp.headers)
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8")
            return e.code, (json.loads(raw) if raw else {}), dict(e.headers)

    def test_rejects_unauthenticated_and_non_loopback_bind(self) -> None:
        code, _, _ = self._req("/health", auth=False)
        self.assertEqual(code, 401)
        with self.assertRaises(ValueError):
            create_server("0.0.0.0", 0, self.token, self.tmp.name)

    def test_bridge_health_and_exec(self) -> None:
        code, data, _ = self._req("/health")
        self.assertEqual(code, 200)
        self.assertEqual(data["status"], "ok")

        code, res, _ = self._req("/exec", method="POST", body={"command": "echo termux_ok", "working_dir": self.tmp.name})
        self.assertEqual(code, 200)
        self.assertEqual(res["exit_code"], 0)
        self.assertIn("termux_ok", res["stdout"])

    def test_mcp_streamable_http_lifecycle(self) -> None:
        code, init, hdrs = self._req(
            "/mcp",
            method="POST",
            body={"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": "2025-06-18"}},
        )
        self.assertEqual(code, 200)
        self.assertIn("Mcp-Session-Id", hdrs)

        code, listed, _ = self._req("/mcp", method="POST", body={"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}})
        self.assertEqual(code, 200)
        names = [t["name"] for t in listed["result"]["tools"]]
        self.assertIn("shell_exec", names)
        self.assertIn("fs_write", names)
        self.assertIn("git_status", names)

        code, wrote, _ = self._req(
            "/mcp",
            method="POST",
            body={
                "jsonrpc": "2.0",
                "id": 3,
                "method": "tools/call",
                "params": {"name": "fs_write", "arguments": {"path": "hello.txt", "content": "oi derik\n"}},
            },
        )
        self.assertEqual(code, 200)
        self.assertFalse(wrote["result"]["isError"])
        self.assertEqual((Path(self.tmp.name) / "hello.txt").read_text(encoding="utf-8"), "oi derik\n")


if __name__ == "__main__":
    unittest.main()
