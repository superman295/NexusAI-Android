#!/usr/bin/env python3
"""End-to-end tests for NEXUS AI Termux MCP & Bridge Server."""

from __future__ import annotations

import hashlib
import json
import os
import tempfile
import threading
import unittest
import urllib.error
import urllib.parse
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

    def test_binary_file_write_is_streamed_hashed_and_workspace_confined(self) -> None:
        payload = b"\x00\x01fake-apk-binary" * 4096
        quoted = urllib.parse.quote("nexus-re-cases/case-a/input/target.apk", safe="")
        req = urllib.request.Request(
            f"{self.base}/files/write-binary?path={quoted}",
            data=payload,
            headers={
                "Authorization": f"Bearer {self.token}",
                "Content-Type": "application/octet-stream",
            },
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=10) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        self.assertEqual(resp.status, 200)
        target = Path(self.tmp.name) / "nexus-re-cases" / "case-a" / "input" / "target.apk"
        self.assertEqual(target.read_bytes(), payload)
        self.assertEqual(data["path"], str(target.resolve()))
        self.assertEqual(data["bytes"], len(payload))
        self.assertEqual(data["sha256"], hashlib.sha256(payload).hexdigest())
        self.assertFalse((target.parent / "target.apk.tmp-anything").exists())

        escaped = urllib.parse.quote("../outside.bin", safe="")
        req = urllib.request.Request(
            f"{self.base}/files/write-binary?path={escaped}",
            data=b"x",
            headers={"Authorization": f"Bearer {self.token}"},
            method="POST",
        )
        with self.assertRaises(urllib.error.HTTPError) as raised:
            urllib.request.urlopen(req, timeout=10)
        self.assertEqual(raised.exception.code, 400)
        self.assertFalse((Path(self.tmp.name).parent / "outside.bin").exists())

    def test_binary_file_read_is_streamed_hashed_and_workspace_confined(self) -> None:
        payload = b"\x00artifact-binary" * 8192
        target = Path(self.tmp.name) / "nexus-re-cases" / "case-a" / "exports" / "report.bin"
        target.parent.mkdir(parents=True)
        target.write_bytes(payload)
        quoted = urllib.parse.quote(str(target), safe="")
        req = urllib.request.Request(
            f"{self.base}/files/read-binary?path={quoted}",
            headers={"Authorization": f"Bearer {self.token}"},
            method="GET",
        )
        with urllib.request.urlopen(req, timeout=10) as resp:
            body = resp.read()
            self.assertEqual(resp.status, 200)
            self.assertEqual(body, payload)
            self.assertEqual(resp.headers.get("X-SHA256"), hashlib.sha256(payload).hexdigest())
            self.assertEqual(resp.headers.get("X-Workspace-Path"), str(target.resolve()))

        escaped = urllib.parse.quote("../outside.bin", safe="")
        req = urllib.request.Request(
            f"{self.base}/files/read-binary?path={escaped}",
            headers={"Authorization": f"Bearer {self.token}"},
            method="GET",
        )
        with self.assertRaises(urllib.error.HTTPError) as raised:
            urllib.request.urlopen(req, timeout=10)
        self.assertEqual(raised.exception.code, 400)

    def test_craft_mcp_proxy_dispatches_jsonrpc_and_notifications(self) -> None:
        fake = Path(self.tmp.name) / "fake-craft-mcp.py"
        fake.write_text(
            "#!/usr/bin/env python3\n"
            "import json,sys\n"
            "for line in sys.stdin:\n"
            "    msg=json.loads(line)\n"
            "    if msg.get('method')=='initialize':\n"
            "        print(json.dumps({'jsonrpc':'2.0','id':msg.get('id'),'result':{'serverInfo':{'name':'fake-craft'}}}), flush=True)\n"
            "    elif msg.get('method')=='tools/list':\n"
            "        print(json.dumps({'jsonrpc':'2.0','method':'notifications/tools/list_changed'}), flush=True)\n"
            "        print(json.dumps({'jsonrpc':'2.0','id':msg.get('id'),'result':{'tools':[{'name':'android_package_show'}]}}), flush=True)\n",
            encoding="utf-8",
        )
        fake.chmod(0o700)
        old = os.environ.get("CRAFT_ANYTHING_CLI")
        os.environ["CRAFT_ANYTHING_CLI"] = str(fake)
        try:
            code, init, _ = self._req(
                "/craft-mcp?case_id=case-a",
                method="POST",
                body={"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}},
            )
            self.assertEqual(code, 200)
            self.assertEqual(init["result"]["serverInfo"]["name"], "fake-craft")

            code, listed, _ = self._req(
                "/craft-mcp?case_id=case-a",
                method="POST",
                body={"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}},
            )
            self.assertEqual(code, 200)
            self.assertEqual(listed["result"]["tools"][0]["name"], "android_package_show")

            code, notes, _ = self._req("/craft-mcp/notifications?case_id=case-a")
            self.assertEqual(code, 200)
            self.assertEqual(notes["notifications"][0]["method"], "notifications/tools/list_changed")
            self.assertTrue(notes["diagnostics"]["running"])

            code, err, _ = self._req(
                "/craft-mcp?case_id=../escape",
                method="POST",
                body={"jsonrpc": "2.0", "id": 3, "method": "initialize", "params": {}},
            )
            self.assertEqual(code, 502)
            self.assertIn("invalid case_id", err["error"])
        finally:
            if old is None:
                os.environ.pop("CRAFT_ANYTHING_CLI", None)
            else:
                os.environ["CRAFT_ANYTHING_CLI"] = old


if __name__ == "__main__":
    unittest.main()
