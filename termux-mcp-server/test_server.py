#!/usr/bin/env python3
"""End-to-end tests for NEXUS AI Termux MCP & Bridge Server."""

from __future__ import annotations

import hashlib
import json
import os
import tempfile
import threading
import time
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

    def _restart_server(self) -> None:
        self.srv.shutdown()
        self.srv.server_close()
        self.thread.join(timeout=2)
        self.srv = create_server("127.0.0.1", 0, self.token, self.tmp.name)
        self.port = self.srv.server_address[1]
        self.base = f"http://127.0.0.1:{self.port}"
        self.thread = threading.Thread(target=self.srv.serve_forever, daemon=True)
        self.thread.start()

    def test_background_process_state_logs_and_cancel_survive_server_restart(self) -> None:
        case_root = Path(self.tmp.name) / "nexus-re-cases" / "recovery-case" / "craft.cany"
        command = f"mkdir -p {case_root}; sleep 1; echo recovered-ok"
        code, started, _ = self._req(
            "/exec",
            method="POST",
            body={"command": command, "background": True, "timeout_ms": 10_000, "id": "recovery1"},
        )
        self.assertEqual(code, 200)
        self.assertEqual(started["id"], "recovery1")

        self._restart_server()
        code, data, _ = self._req("/processes")
        self.assertEqual(code, 200)
        rec = next(p for p in data["processes"] if p["id"] == "recovery1")
        self.assertTrue(rec["running"])
        self.assertIn("nexus-re-cases/recovery-case/craft.cany", rec["command"])

        deadline = time.time() + 5
        while time.time() < deadline:
            code, data, _ = self._req("/processes")
            rec = next(p for p in data["processes"] if p["id"] == "recovery1")
            if not rec["running"]:
                break
            time.sleep(0.1)
        self.assertFalse(rec["running"])
        self.assertEqual(rec["exit_code"], 0)
        code, logs, _ = self._req("/processes/recovery1/logs")
        self.assertEqual(code, 200)
        self.assertIn("recovered-ok", logs["stdout"])

        cancel_case = Path(self.tmp.name) / "nexus-re-cases" / "recovery-cancel" / "craft.cany"
        cancel_command = f"mkdir -p {cancel_case}; sleep 30; echo should-not-complete"
        code, started, _ = self._req(
            "/exec",
            method="POST",
            body={"command": cancel_command, "background": True, "timeout_ms": 60_000, "id": "cancelrec"},
        )
        self.assertEqual(code, 200)
        self._restart_server()
        code, data, _ = self._req("/processes")
        rec = next(p for p in data["processes"] if p["id"] == "cancelrec")
        self.assertTrue(rec["running"])
        code, cancelled, _ = self._req("/processes/cancelrec/cancel", method="POST", body={})
        self.assertEqual(code, 200)
        self.assertTrue(cancelled["cancelled"])
        deadline = time.time() + 4
        while time.time() < deadline:
            code, data, _ = self._req("/processes")
            rec = next(p for p in data["processes"] if p["id"] == "cancelrec")
            if not rec["running"]:
                break
            time.sleep(0.1)
        self.assertFalse(rec["running"])
        self.assertEqual(rec["exit_code"], -15)

    def test_background_timeout_is_enforced_and_sensitive_command_not_persisted_plaintext(self) -> None:
        code, started, _ = self._req(
            "/exec",
            method="POST",
            body={"command": "sleep 10; echo timeout-should-win", "background": True, "timeout_ms": 900, "id": "timeout1"},
        )
        self.assertEqual(code, 200)
        deadline = time.time() + 4
        rec = None
        while time.time() < deadline:
            code, data, _ = self._req("/processes")
            rec = next(p for p in data["processes"] if p["id"] == "timeout1")
            if not rec["running"]:
                break
            time.sleep(0.1)
        self.assertIsNotNone(rec)
        self.assertFalse(rec["running"])
        self.assertEqual(rec["exit_code"], 124)

        controlled = Path(self.tmp.name) / "nexus-re-cases" / "redaction-case" / "craft.cany"
        sensitive = f"mkdir -p {controlled}; echo token-material; sleep 2"
        code, started, _ = self._req(
            "/exec",
            method="POST",
            body={"command": sensitive, "background": True, "timeout_ms": 5_000, "id": "redact1"},
        )
        self.assertEqual(code, 200)
        meta = json.loads((Path(self.tmp.name) / ".nexus-termux-processes" / "redact1.json").read_text(encoding="utf-8"))
        self.assertEqual(meta["command"], "")
        self.assertEqual(meta["command_sha256"], hashlib.sha256(sensitive.encode("utf-8")).hexdigest())
        self.assertNotIn("token-material", json.dumps(meta))

    def test_controlled_background_queue_survives_restart_and_starts_after_capacity_frees(self) -> None:
        case_root = Path(self.tmp.name) / "nexus-re-cases" / "queue-case" / "craft.cany"
        for idx in range(3):
            command = f"mkdir -p {case_root}; sleep 2; echo occupant-{idx}"
            code, started, _ = self._req(
                "/exec",
                method="POST",
                body={"command": command, "background": True, "timeout_ms": 10_000, "id": f"occ{idx}"},
            )
            self.assertEqual(code, 200)
            self.assertNotIn("Queued", started["stdout"])

        queued_command = f"mkdir -p {case_root}; sleep 1; echo queued-ran"
        code, queued, _ = self._req(
            "/exec",
            method="POST",
            body={"command": queued_command, "background": True, "timeout_ms": 10_000, "id": "queued1"},
        )
        self.assertEqual(code, 200)
        self.assertTrue(queued["queued"])
        self.assertIn("Queued background process queued1", queued["stdout"])

        code, refused, _ = self._req(
            "/exec",
            method="POST",
            body={"command": "sleep 1", "background": True, "timeout_ms": 10_000, "id": "notcontrolled"},
        )
        self.assertEqual(code, 200)
        self.assertEqual(refused["exit_code"], 125)
        self.assertIn("concurrency limit", refused["stderr"])

        self._restart_server()
        code, data, _ = self._req("/processes")
        rec = next(p for p in data["processes"] if p["id"] == "queued1")
        self.assertTrue(rec["queued"])
        self.assertIsNone(rec["pid"])
        self.assertIn("nexus-re-cases/queue-case/craft.cany", rec["command"])

        saw_running = False
        deadline = time.time() + 8
        while time.time() < deadline:
            code, data, _ = self._req("/processes")
            rec = next(p for p in data["processes"] if p["id"] == "queued1")
            saw_running = saw_running or rec["running"]
            if not rec["queued"] and not rec["running"] and rec["exit_code"] == 0:
                break
            time.sleep(0.15)
        self.assertTrue(saw_running)
        self.assertFalse(rec["queued"])
        self.assertFalse(rec["running"])
        self.assertEqual(rec["exit_code"], 0)
        code, logs, _ = self._req("/processes/queued1/logs")
        self.assertIn("queued-ran", logs["stdout"])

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
