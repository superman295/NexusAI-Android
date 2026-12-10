#!/usr/bin/env python3
"""
NEXUS AI — Authenticated Localhost Termux MCP & Command Bridge Server.

Binds strictly to 127.0.0.1 (never exposed publicly) and requires Bearer token authentication.
Provides:
  - MCP Streamable HTTP (protocol 2025-06-18) at POST /mcp
  - Legacy MCP SSE discovery at GET /sse + POST /messages
  - Direct Termux Command Bridge endpoints at /health, /exec, /processes, /processes/<id>/logs, /processes/<id>/cancel
Zero third-party dependencies (Python 3 stdlib only) for instant installation on Termux ARM64.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import os
import re
import secrets
import shlex
import shutil
import signal
import subprocess
import sys
import threading
import time
import uuid
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

PROTOCOL_VERSION = "2025-06-18"
SERVER_VERSION = "1.2.0"
MAX_BODY_BYTES = 4 * 1024 * 1024
MAX_BINARY_BYTES = 1024 * 1024 * 1024
MAX_OUTPUT_CHARS = 256_000


def resolve_workspace_path(workspace_root: str, raw: str | None) -> Path:
    """Resolve a file-transfer path inside the server workspace and nowhere else."""
    if not raw or not str(raw).strip():
        raise ValueError("path is required")
    root = Path(workspace_root).resolve()
    candidate = Path(str(raw)).expanduser()
    if not candidate.is_absolute():
        candidate = root / candidate
    resolved = candidate.resolve()
    if resolved != root and root not in resolved.parents:
        raise ValueError(f"path escapes workspace: {raw}")
    return resolved


class ProcessRecord:
    def __init__(self, proc_id: str, command: str, working_dir: str, proc: subprocess.Popen[str]) -> None:
        self.id = proc_id
        self.command = command
        self.working_dir = working_dir
        self.proc = proc
        self.started_at_ms = int(time.time() * 1000)
        self.stdout_lines: list[str] = []
        self.stderr_lines: list[str] = []
        self.lock = threading.Lock()
        self.cancelled = False

    def is_running(self) -> bool:
        return self.proc.poll() is None

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "command": self.command,
            "working_dir": self.working_dir,
            "pid": self.proc.pid,
            "running": self.is_running(),
            "started_at_ms": self.started_at_ms,
            "exit_code": self.proc.poll(),
        }


class ProcessManager:
    def __init__(self, default_cwd: str) -> None:
        self.default_cwd = default_cwd
        self._records: dict[str, ProcessRecord] = {}
        self._lock = threading.Lock()

    def _pump(self, stream: Any, buf: list[str], lock: threading.Lock) -> None:
        if stream is None:
            return
        try:
            for line in iter(stream.readline, ""):
                with lock:
                    buf.append(line)
                    if len(buf) > 4000:
                        del buf[: len(buf) - 4000]
        finally:
            try:
                stream.close()
            except Exception:
                pass

    def run_command(
        self,
        command: str,
        working_dir: str | None = None,
        timeout_ms: int = 60_000,
        background: bool = False,
        env_overrides: dict[str, str] | None = None,
        req_id: str | None = None,
    ) -> dict[str, Any]:
        cwd = working_dir or self.default_cwd
        if not os.path.isdir(cwd):
            cwd = self.default_cwd
        env = os.environ.copy()
        if env_overrides:
            for k, v in env_overrides.items():
                env[str(k)] = str(v)

        proc_id = req_id or uuid.uuid4().hex[:8]
        started = time.time()
        shell_bin = shutil.which("bash") or "/bin/sh"
        proc = subprocess.Popen(
            [shell_bin, "-lc", command],
            cwd=cwd,
            env=env,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            errors="replace",
            start_new_session=True,
        )
        rec = ProcessRecord(proc_id, command, cwd, proc)
        with self._lock:
            self._records[proc_id] = rec
            if len(self._records) > 100:
                oldest = sorted(self._records.values(), key=lambda r: r.started_at_ms)
                for old in oldest[:-100]:
                    if not old.is_running():
                        self._records.pop(old.id, None)

        t_out = threading.Thread(target=self._pump, args=(proc.stdout, rec.stdout_lines, rec.lock), daemon=True)
        t_err = threading.Thread(target=self._pump, args=(proc.stderr, rec.stderr_lines, rec.lock), daemon=True)
        t_out.start()
        t_err.start()

        if background:
            return {
                "id": proc_id,
                "working_dir": cwd,
                "exit_code": 0,
                "stdout": f"Started background process {proc_id} (pid {proc.pid})",
                "stderr": "",
                "timed_out": False,
                "cancelled": False,
                "duration_ms": int((time.time() - started) * 1000),
                "pid": proc.pid,
            }

        timed_out = False
        try:
            proc.wait(timeout=max(1.0, timeout_ms / 1000.0))
        except subprocess.TimeoutExpired:
            timed_out = True
            self._terminate(proc)
        t_out.join(timeout=2.0)
        t_err.join(timeout=2.0)

        with rec.lock:
            stdout_str = "".join(rec.stdout_lines)[-MAX_OUTPUT_CHARS:]
            stderr_str = "".join(rec.stderr_lines)[-MAX_OUTPUT_CHARS:]

        return {
            "id": proc_id,
            "working_dir": cwd,
            "exit_code": 124 if timed_out else (proc.returncode if proc.returncode is not None else -1),
            "stdout": stdout_str,
            "stderr": stderr_str,
            "timed_out": timed_out,
            "cancelled": rec.cancelled,
            "duration_ms": int((time.time() - started) * 1000),
            "pid": proc.pid,
        }

    def list_processes(self) -> list[dict[str, Any]]:
        with self._lock:
            return [r.to_dict() for r in sorted(self._records.values(), key=lambda x: -x.started_at_ms)]

    def get_logs(self, proc_id: str, tail: int = 200) -> dict[str, Any] | None:
        with self._lock:
            rec = self._records.get(proc_id)
        if not rec:
            return None
        with rec.lock:
            out = "".join(rec.stdout_lines[-tail:])
            err = "".join(rec.stderr_lines[-tail:])
        return {
            "id": rec.id,
            "running": rec.is_running(),
            "exit_code": rec.proc.poll(),
            "stdout": out,
            "stderr": err,
        }

    def cancel(self, proc_id: str) -> bool:
        with self._lock:
            rec = self._records.get(proc_id)
        if not rec:
            return False
        rec.cancelled = True
        if rec.is_running():
            self._terminate(rec.proc)
        return True

    @staticmethod
    def _terminate(proc: subprocess.Popen[str]) -> None:
        try:
            os.killpg(os.getpgid(proc.pid), signal.SIGTERM)
            proc.wait(timeout=2.0)
        except Exception:
            try:
                os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass


class McpToolRouter:
    """Implements all Termux MCP tools (shell, files, search, git, tests)."""

    def __init__(self, pm: ProcessManager, workspace_root: str) -> None:
        self.pm = pm
        self.workspace_root = Path(workspace_root).resolve()

    def tool_specs(self) -> list[dict[str, Any]]:
        return [
            {
                "name": "shell_exec",
                "description": "Execute a shell command in Termux bash with stdout, stderr, exit code, and optional background mode.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "command": {"type": "string", "description": "Shell command to run."},
                        "working_dir": {"type": "string", "description": "Optional working directory."},
                        "timeout_sec": {"type": "integer", "description": "Timeout in seconds (default 60)."},
                        "background": {"type": "boolean", "description": "Run in background and return process id."},
                    },
                    "required": ["command"],
                },
                "annotations": {"readOnlyHint": False, "destructiveHint": False},
            },
            {
                "name": "shell_processes",
                "description": "List running and recent background Termux processes.",
                "inputSchema": {"type": "object", "properties": {}},
                "annotations": {"readOnlyHint": True},
            },
            {
                "name": "shell_logs",
                "description": "Read trailing stdout/stderr logs of a background process.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "process_id": {"type": "string"},
                        "tail_lines": {"type": "integer"},
                    },
                    "required": ["process_id"],
                },
                "annotations": {"readOnlyHint": True},
            },
            {
                "name": "shell_cancel",
                "description": "Terminate a running background Termux process.",
                "inputSchema": {
                    "type": "object",
                    "properties": {"process_id": {"type": "string"}},
                    "required": ["process_id"],
                },
                "annotations": {"readOnlyHint": False, "destructiveHint": True},
            },
            {
                "name": "fs_read",
                "description": "Read a text file with line numbers.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "path": {"type": "string"},
                        "start_line": {"type": "integer"},
                        "max_lines": {"type": "integer"},
                    },
                    "required": ["path"],
                },
                "annotations": {"readOnlyHint": True},
            },
            {
                "name": "fs_write",
                "description": "Write or overwrite a text file.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "path": {"type": "string"},
                        "content": {"type": "string"},
                    },
                    "required": ["path", "content"],
                },
                "annotations": {"readOnlyHint": False, "destructiveHint": False},
            },
            {
                "name": "fs_edit",
                "description": "Replace exact text inside a file.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "path": {"type": "string"},
                        "old_text": {"type": "string"},
                        "new_text": {"type": "string"},
                    },
                    "required": ["path", "old_text", "new_text"],
                },
                "annotations": {"readOnlyHint": False, "destructiveHint": False},
            },
            {
                "name": "fs_search",
                "description": "Search file contents recursively using regex.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "pattern": {"type": "string"},
                        "path": {"type": "string"},
                    },
                    "required": ["pattern"],
                },
                "annotations": {"readOnlyHint": True},
            },
            {
                "name": "git_status",
                "description": "Show git status and current branch for a repository.",
                "inputSchema": {
                    "type": "object",
                    "properties": {"repo_dir": {"type": "string"}},
                },
                "annotations": {"readOnlyHint": True},
            },
            {
                "name": "git_diff",
                "description": "Show git diff (staged or unstaged) for a repository.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "repo_dir": {"type": "string"},
                        "staged": {"type": "boolean"},
                    },
                },
                "annotations": {"readOnlyHint": True},
            },
            {
                "name": "git_commit",
                "description": "Stage files and create a git commit.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "repo_dir": {"type": "string"},
                        "message": {"type": "string"},
                        "add_all": {"type": "boolean"},
                    },
                    "required": ["message"],
                },
                "annotations": {"readOnlyHint": False, "destructiveHint": False},
            },
            {
                "name": "run_tests",
                "description": "Auto-detect and run tests (pytest, npm test, gradle test, cargo test) in a project directory.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "project_dir": {"type": "string"},
                        "command": {"type": "string", "description": "Optional explicit test command override."},
                    },
                },
                "annotations": {"readOnlyHint": False, "destructiveHint": False},
            },
        ]

    def _resolve_path(self, raw: str | None) -> Path:
        if not raw:
            return self.workspace_root
        p = Path(raw).expanduser()
        if not p.is_absolute():
            p = self.workspace_root / p
        return p.resolve()

    def call(self, name: str, args: dict[str, Any]) -> tuple[str, bool]:
        try:
            if name == "shell_exec":
                res = self.pm.run_command(
                    command=str(args["command"]),
                    working_dir=args.get("working_dir"),
                    timeout_ms=int(args.get("timeout_sec", 60)) * 1000,
                    background=bool(args.get("background", False)),
                )
                return json.dumps(res, ensure_ascii=False), res["exit_code"] != 0
            if name == "shell_processes":
                return json.dumps(self.pm.list_processes(), ensure_ascii=False), False
            if name == "shell_logs":
                logs = self.pm.get_logs(str(args["process_id"]), int(args.get("tail_lines", 200)))
                if logs is None:
                    return f"Process not found: {args['process_id']}", True
                return json.dumps(logs, ensure_ascii=False), False
            if name == "shell_cancel":
                ok = self.pm.cancel(str(args["process_id"]))
                return ("Cancelled" if ok else "Process not found"), not ok
            if name == "fs_read":
                p = self._resolve_path(str(args["path"]))
                start = max(1, int(args.get("start_line", 1)))
                limit = max(1, int(args.get("max_lines", 250)))
                lines = p.read_text(encoding="utf-8", errors="replace").splitlines()
                chunk = [f"{i}\t{line}" for i, line in enumerate(lines[start - 1 : start - 1 + limit], start=start)]
                return "\n".join(chunk) or "(empty)", False
            if name == "fs_write":
                p = self._resolve_path(str(args["path"]))
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(str(args["content"]), encoding="utf-8")
                return f"Wrote {p}", False
            if name == "fs_edit":
                p = self._resolve_path(str(args["path"]))
                txt = p.read_text(encoding="utf-8")
                old = str(args["old_text"])
                if old not in txt:
                    return f"old_text not found in {p}", True
                p.write_text(txt.replace(old, str(args["new_text"]), 1), encoding="utf-8")
                return f"Edited {p}", False
            if name == "fs_search":
                root = self._resolve_path(args.get("path"))
                rx = re.compile(str(args["pattern"]), re.IGNORECASE)
                hits: list[str] = []
                for dirpath, dirnames, filenames in os.walk(root):
                    dirnames[:] = [d for d in dirnames if d not in {".git", "node_modules", "build", "__pycache__", ".venv"}]
                    for fn in filenames:
                        fp = Path(dirpath) / fn
                        if fp.stat().st_size > 1024 * 1024:
                            continue
                        try:
                            for idx, line in enumerate(fp.read_text(encoding="utf-8", errors="ignore").splitlines(), 1):
                                if rx.search(line):
                                    hits.append(f"{fp}:{idx}: {line.strip()[:160]}")
                                    if len(hits) >= 100:
                                        return "\n".join(hits), False
                        except Exception:
                            pass
                return "\n".join(hits) or "no matches", False
            if name == "git_status":
                cwd = str(self._resolve_path(args.get("repo_dir")))
                res = self.pm.run_command("git status --short --branch", working_dir=cwd, timeout_ms=15_000)
                return (res["stdout"] or res["stderr"] or "(clean)"), res["exit_code"] != 0
            if name == "git_diff":
                cwd = str(self._resolve_path(args.get("repo_dir")))
                cmd = "git diff --cached" if args.get("staged") else "git diff"
                res = self.pm.run_command(cmd, working_dir=cwd, timeout_ms=15_000)
                return (res["stdout"] or "(no diff)"), res["exit_code"] != 0
            if name == "git_commit":
                cwd = str(self._resolve_path(args.get("repo_dir")))
                msg = str(args["message"]).replace("'", "'\\''")
                prefix = "git add -A && " if args.get("add_all", True) else ""
                res = self.pm.run_command(f"{prefix}git commit -m '{msg}'", working_dir=cwd, timeout_ms=30_000)
                return (res["stdout"] + "\n" + res["stderr"]).strip(), res["exit_code"] != 0
            if name == "run_tests":
                cwd = self._resolve_path(args.get("project_dir"))
                cmd = args.get("command")
                if not cmd:
                    if (cwd / "gradlew").is_file():
                        cmd = "./gradlew testDebugUnitTest --console=plain"
                    elif (cwd / "pytest.ini").is_file() or (cwd / "pyproject.toml").is_file():
                        cmd = "pytest"
                    elif (cwd / "package.json").is_file():
                        cmd = "npm test"
                    elif (cwd / "Cargo.toml").is_file():
                        cmd = "cargo test"
                    else:
                        return "Could not auto-detect test runner; pass explicit `command`.", True
                res = self.pm.run_command(str(cmd), working_dir=str(cwd), timeout_ms=300_000)
                return json.dumps(res, ensure_ascii=False), res["exit_code"] != 0
            return f"Unknown tool: {name}", True
        except Exception as exc:
            return f"Error: {exc}", True


class CraftMcpProcess:
    """Persistent newline-delimited JSON-RPC Craft MCP child with response dispatch and buffered notifications."""

    def __init__(self, command: str, cwd: str) -> None:
        self.command = command
        self.cwd = cwd
        self.proc: subprocess.Popen[str] | None = None
        self.cond = threading.Condition()
        self.responses: dict[Any, dict[str, Any]] = {}
        self.notifications: list[dict[str, Any]] = []
        self.stderr_lines: list[str] = []
        self.started_at_ms = 0
        self.start_error = ""
        self.client_initialized = False
        self.io_lock = threading.Lock()

    def ensure_started(self) -> None:
        if self.proc is not None and self.proc.poll() is None:
            return
        shell_bin = shutil.which("bash") or "/bin/sh"
        try:
            self.proc = subprocess.Popen(
                [shell_bin, "-lc", self.command],
                cwd=self.cwd,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                encoding="utf-8",
                errors="replace",
                bufsize=1,
                start_new_session=True,
            )
        except Exception as exc:
            self.start_error = str(exc)
            self.proc = None
            raise
        self.started_at_ms = int(time.time() * 1000)
        self.start_error = ""
        self.client_initialized = False
        threading.Thread(target=self._read_stdout, daemon=True).start()
        threading.Thread(target=self._read_stderr, daemon=True).start()

    def _read_stdout(self) -> None:
        assert self.proc is not None and self.proc.stdout is not None
        try:
            for line in self.proc.stdout:
                line = line.strip()
                if not line:
                    continue
                try:
                    msg = json.loads(line)
                except Exception:
                    msg = {"method": "craft/stdout", "params": {"text": line[:4000]}}
                with self.cond:
                    if "id" in msg:
                        self.responses[msg.get("id")] = msg
                    else:
                        self.notifications.append(msg)
                        if len(self.notifications) > 200:
                            del self.notifications[: len(self.notifications) - 200]
                    self.cond.notify_all()
        finally:
            with self.cond:
                self.cond.notify_all()

    def _read_stderr(self) -> None:
        assert self.proc is not None and self.proc.stderr is not None
        try:
            for line in self.proc.stderr:
                with self.cond:
                    self.stderr_lines.append(line.rstrip("\n"))
                    if len(self.stderr_lines) > 200:
                        del self.stderr_lines[: len(self.stderr_lines) - 200]
        except Exception:
            pass

    def _write(self, msg: dict[str, Any]) -> None:
        assert self.proc is not None
        if self.proc.poll() is not None:
            raise RuntimeError(f"Craft MCP process exited with code {self.proc.returncode}")
        if self.proc.stdin is None:
            raise RuntimeError("Craft MCP stdin is unavailable")
        wire = json.dumps(msg, ensure_ascii=False, separators=(",", ":"))
        self.proc.stdin.write(wire + "\n")
        self.proc.stdin.flush()

    def _roundtrip(self, msg: dict[str, Any], timeout_ms: int) -> dict[str, Any]:
        self._write(msg)
        deadline = time.time() + max(1.0, timeout_ms / 1000.0)
        req_id = msg.get("id")
        with self.cond:
            while time.time() < deadline:
                if req_id in self.responses:
                    return self.responses.pop(req_id)
                if self.proc is not None and self.proc.poll() is not None:
                    raise RuntimeError(f"Craft MCP process exited with code {self.proc.returncode}")
                self.cond.wait(timeout=min(0.5, max(0.05, deadline - time.time())))
        raise TimeoutError(f"Craft MCP response timed out after {timeout_ms} ms")

    def _ensure_protocol_initialized(self) -> None:
        if self.client_initialized:
            return
        init = {
            "jsonrpc": "2.0",
            "id": "termux-proxy-init",
            "method": "initialize",
            "params": {
                "protocolVersion": "2025-06-18",
                "capabilities": {},
                "clientInfo": {"name": "nexus-termux-mcp-proxy", "version": SERVER_VERSION},
            },
        }
        self._roundtrip(init, 10_000)
        self._write({"jsonrpc": "2.0", "method": "notifications/initialized", "params": {}})
        self.client_initialized = True

    def call(self, msg: dict[str, Any], timeout_ms: int) -> dict[str, Any] | None:
        # Serialize each child process conversation. Besides avoiding interleaved stdio writes, this lets the proxy
        # transparently re-run initialize when Android/Termux or Craft restarts the child but the app still has a
        # client-side initialized cache entry.
        with self.io_lock:
            self.ensure_started()
            method = msg.get("method")
            if method != "initialize":
                self._ensure_protocol_initialized()
            if method == "initialize":
                self.client_initialized = False
            if "id" not in msg:
                self._write(msg)
                return None
            response = self._roundtrip(msg, timeout_ms)
            if method == "initialize" and "result" in response:
                self.client_initialized = True
            return response

    def drain_notifications(self) -> list[dict[str, Any]]:
        with self.cond:
            out = list(self.notifications)
            self.notifications.clear()
            return out

    def diagnostics(self) -> dict[str, Any]:
        proc = self.proc
        with self.cond:
            err = list(self.stderr_lines[-20:])
        return {
            "running": proc is not None and proc.poll() is None,
            "pid": proc.pid if proc is not None else None,
            "exit_code": proc.poll() if proc is not None else None,
            "started_at_ms": self.started_at_ms,
            "start_error": self.start_error,
            "stderr_tail": err,
        }

    def stop(self) -> None:
        proc = self.proc
        if proc and proc.poll() is None:
            try:
                os.killpg(os.getpgid(proc.pid), signal.SIGTERM)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass


class CraftMcpManager:
    def __init__(self, workspace_root: str) -> None:
        self.workspace_root = Path(workspace_root).resolve()
        self.processes: dict[str, CraftMcpProcess] = {}
        self.lock = threading.Lock()

    @staticmethod
    def valid_case(case_id: str) -> bool:
        return bool(re.fullmatch(r"[a-z0-9][a-z0-9_.-]{0,80}", case_id or ""))

    def _command(self, case_id: str, deep: bool) -> tuple[str, str]:
        home = Path.home()
        binary = Path(os.environ.get("CRAFT_ANYTHING_CLI", str(home / "craft-anything-cli")))
        if not binary.is_file():
            raise RuntimeError(f"Craft Anything CLI not found at {binary}")
        case_dir = self.workspace_root / "nexus-re-cases" / case_id
        project = case_dir / "craft.cany"
        case_dir.mkdir(parents=True, exist_ok=True)
        project.mkdir(parents=True, exist_ok=True)
        mode = "--deep" if deep else "--clean-room"
        cmd = "exec " + shlex.quote(str(binary)) + " mcp --restricted " + mode + " --project " + shlex.quote(str(project))
        return cmd, str(case_dir)

    def get(self, case_id: str, deep: bool) -> CraftMcpProcess:
        if not self.valid_case(case_id):
            raise ValueError("invalid case_id")
        key = case_id + (":deep" if deep else ":clean")
        with self.lock:
            proc = self.processes.get(key)
            if proc is None or (proc.proc is not None and proc.proc.poll() is not None):
                cmd, cwd = self._command(case_id, deep)
                proc = CraftMcpProcess(cmd, cwd)
                self.processes[key] = proc
            return proc

    def stop_all(self) -> None:
        with self.lock:
            procs = list(self.processes.values())
            self.processes.clear()
        for proc in procs:
            proc.stop()


def create_server(host: str, port: int, token: str, workspace_root: str) -> ThreadingHTTPServer:
    if host not in {"127.0.0.1", "localhost", "::1"}:
        raise ValueError(f"Refusing to bind Termux MCP server to non-loopback host: {host}")

    pm = ProcessManager(workspace_root)
    router = McpToolRouter(pm, workspace_root)
    craft_mcp = CraftMcpManager(workspace_root)
    sessions: set[str] = set()

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, format: str, *args: Any) -> None:
            sys.stderr.write(f"[termux-mcp] {self.address_string()} - {format % args}\n")

        def _authorized(self) -> bool:
            auth = self.headers.get("Authorization", "")
            if not auth.startswith("Bearer "):
                return False
            supplied = auth[7:].strip()
            return hmac.compare_digest(supplied, token)

        def _send_json(self, code: int, payload: Any, headers: dict[str, str] | None = None) -> None:
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            if headers:
                for k, v in headers.items():
                    self.send_header(k, v)
            self.end_headers()
            self.wfile.write(raw)

        def _read_json(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0"))
            if length > MAX_BODY_BYTES:
                raise ValueError("Request body too large")
            body = self.rfile.read(length) if length > 0 else b"{}"
            return json.loads(body.decode("utf-8"))

        def do_GET(self) -> None:
            if not self._authorized():
                self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Unauthorized"})
                return
            parsed = urlparse(self.path)
            if parsed.path == "/health":
                self._send_json(HTTPStatus.OK, {"status": "ok", "version": SERVER_VERSION, "workspace": workspace_root})
                return
            if parsed.path == "/processes":
                self._send_json(HTTPStatus.OK, {"processes": pm.list_processes()})
                return
            if parsed.path == "/files/read-binary":
                try:
                    self._stream_binary_file(parsed)
                except ValueError as exc:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})
                except FileNotFoundError:
                    self._send_json(HTTPStatus.NOT_FOUND, {"error": "file not found inside controlled workspace"})
                except Exception as exc:
                    self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": str(exc)})
                return
            m = re.match(r"^/processes/([^/]+)/logs$", parsed.path)
            if m:
                qs = parse_qs(parsed.query)
                tail = int(qs.get("tail", ["200"])[0])
                logs = pm.get_logs(m.group(1), tail=tail)
                if logs is None:
                    self._send_json(HTTPStatus.NOT_FOUND, {"error": "process not found"})
                else:
                    self._send_json(HTTPStatus.OK, logs)
                return
            if parsed.path == "/craft-mcp/notifications":
                qs = parse_qs(parsed.query)
                case_id = (qs.get("case_id") or ["default"])[0]
                deep = (qs.get("deep") or ["0"])[0] in {"1", "true", "yes"}
                try:
                    proc = craft_mcp.get(case_id, deep)
                    self._send_json(HTTPStatus.OK, {"notifications": proc.drain_notifications(), "diagnostics": proc.diagnostics()})
                except Exception as exc:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})
                return
            if parsed.path == "/craft-mcp/diagnostics":
                qs = parse_qs(parsed.query)
                case_id = (qs.get("case_id") or ["default"])[0]
                deep = (qs.get("deep") or ["0"])[0] in {"1", "true", "yes"}
                try:
                    proc = craft_mcp.get(case_id, deep)
                    self._send_json(HTTPStatus.OK, proc.diagnostics())
                except Exception as exc:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})
                return
            if parsed.path == "/sse":
                # Legacy MCP SSE discovery endpoint
                payload = f"event: endpoint\ndata: /messages\n\n".encode("utf-8")
                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "text/event-stream")
                self.send_header("Cache-Control", "no-cache")
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)
                return
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "not found"})

        def do_DELETE(self) -> None:
            if not self._authorized():
                self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Unauthorized"})
                return
            sid = self.headers.get("Mcp-Session-Id")
            if sid:
                sessions.discard(sid)
            self.send_response(HTTPStatus.NO_CONTENT)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def do_POST(self) -> None:
            if not self._authorized():
                self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Unauthorized"})
                return
            parsed = urlparse(self.path)

            if parsed.path == "/files/write-binary":
                try:
                    result = self._write_binary_file(parsed)
                except ValueError as exc:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})
                except Exception as exc:
                    self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": str(exc)})
                else:
                    self._send_json(HTTPStatus.OK, result)
                return

            try:
                data = self._read_json()
            except Exception as exc:
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})
                return

            if parsed.path == "/craft-mcp":
                qs = parse_qs(parsed.query)
                case_id = (qs.get("case_id") or ["default"])[0]
                deep = (qs.get("deep") or ["0"])[0] in {"1", "true", "yes"}
                timeout_ms = int((qs.get("timeout_ms") or ["120000"])[0])
                try:
                    proc = craft_mcp.get(case_id, deep)
                    reply = proc.call(data, timeout_ms=timeout_ms)
                except Exception as exc:
                    self._send_json(HTTPStatus.BAD_GATEWAY, {"error": str(exc)})
                else:
                    if reply is None:
                        self.send_response(HTTPStatus.ACCEPTED)
                        self.send_header("Content-Length", "0")
                        self.end_headers()
                    else:
                        self._send_json(HTTPStatus.OK, reply)
                return

            if parsed.path == "/exec":
                res = pm.run_command(
                    command=str(data.get("command", "")),
                    working_dir=data.get("working_dir"),
                    timeout_ms=int(data.get("timeout_ms", 60_000)),
                    background=bool(data.get("background", False)),
                    env_overrides=data.get("env"),
                    req_id=data.get("id"),
                )
                self._send_json(HTTPStatus.OK, res)
                return

            m = re.match(r"^/processes/([^/]+)/cancel$", parsed.path)
            if m:
                ok = pm.cancel(m.group(1))
                self._send_json(HTTPStatus.OK if ok else HTTPStatus.NOT_FOUND, {"cancelled": ok, "id": m.group(1)})
                return

            if parsed.path in {"/mcp", "/messages"}:
                self._handle_mcp(data)
                return

            self._send_json(HTTPStatus.NOT_FOUND, {"error": "not found"})

        def _stream_binary_file(self, parsed: Any) -> None:
            qs = parse_qs(parsed.query)
            raw_path = (qs.get("path") or [""])[0]
            target = resolve_workspace_path(workspace_root, raw_path)
            transfer_root = (Path(workspace_root).resolve() / "nexus-re-cases").resolve()
            if target != transfer_root and transfer_root not in target.parents:
                raise ValueError("binary reads must stay inside nexus-re-cases controlled workspaces")
            if not target.is_file():
                raise FileNotFoundError(str(target))
            size = target.stat().st_size
            if size < 0 or size > MAX_BINARY_BYTES:
                raise ValueError(f"binary file size must be 0..{MAX_BINARY_BYTES} bytes")
            digest = hashlib.sha256()
            with target.open("rb") as src:
                while True:
                    chunk = src.read(256 * 1024)
                    if not chunk:
                        break
                    digest.update(chunk)
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(size))
            self.send_header("X-SHA256", digest.hexdigest())
            self.send_header("X-Workspace-Path", str(target))
            self.end_headers()
            with target.open("rb") as src:
                while True:
                    chunk = src.read(256 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)

        def _write_binary_file(self, parsed: Any) -> dict[str, Any]:
            qs = parse_qs(parsed.query)
            raw_path = (qs.get("path") or [""])[0]
            target = resolve_workspace_path(workspace_root, raw_path)
            transfer_root = (Path(workspace_root).resolve() / "nexus-re-cases").resolve()
            if target != transfer_root and transfer_root not in target.parents:
                raise ValueError("binary transfers must stay inside nexus-re-cases controlled workspaces")
            length_raw = self.headers.get("Content-Length")
            if length_raw is None:
                raise ValueError("Content-Length is required")
            try:
                remaining = int(length_raw)
            except ValueError as exc:
                raise ValueError("invalid Content-Length") from exc
            if remaining < 0 or remaining > MAX_BINARY_BYTES:
                raise ValueError(f"binary body size must be 0..{MAX_BINARY_BYTES} bytes")
            target.parent.mkdir(parents=True, exist_ok=True)
            tmp = target.with_name(target.name + ".tmp-" + uuid.uuid4().hex)
            digest = hashlib.sha256()
            try:
                with tmp.open("wb") as out:
                    while remaining:
                        chunk = self.rfile.read(min(256 * 1024, remaining))
                        if not chunk:
                            raise ValueError("request body ended before Content-Length")
                        out.write(chunk)
                        digest.update(chunk)
                        remaining -= len(chunk)
                os.replace(tmp, target)
            finally:
                try:
                    tmp.unlink(missing_ok=True)
                except Exception:
                    pass
            return {
                "path": str(target),
                "bytes": int(length_raw),
                "sha256": digest.hexdigest(),
                "workspace_root": str(Path(workspace_root).resolve()),
            }

        def _handle_mcp(self, msg: dict[str, Any]) -> None:
            method = msg.get("method")
            req_id = msg.get("id")
            params = msg.get("params") or {}

            if method == "initialize":
                sid = uuid.uuid4().hex
                sessions.add(sid)
                self._send_json(
                    HTTPStatus.OK,
                    {
                        "jsonrpc": "2.0",
                        "id": req_id,
                        "result": {
                            "protocolVersion": PROTOCOL_VERSION,
                            "capabilities": {"tools": {}},
                            "serverInfo": {"name": "opennexusai-termux-mcp", "version": SERVER_VERSION},
                        },
                    },
                    headers={"Mcp-Session-Id": sid},
                )
                return

            if method == "notifications/initialized":
                self.send_response(HTTPStatus.ACCEPTED)
                self.send_header("Content-Length", "0")
                self.end_headers()
                return

            if method == "tools/list":
                self._send_json(
                    HTTPStatus.OK,
                    {"jsonrpc": "2.0", "id": req_id, "result": {"tools": router.tool_specs()}},
                )
                return

            if method == "tools/call":
                tool_name = str(params.get("name", ""))
                arguments = params.get("arguments") or {}
                text, is_error = router.call(tool_name, arguments)
                self._send_json(
                    HTTPStatus.OK,
                    {
                        "jsonrpc": "2.0",
                        "id": req_id,
                        "result": {
                            "content": [{"type": "text", "text": text}],
                            "isError": is_error,
                        },
                    },
                )
                return

            self._send_json(
                HTTPStatus.OK,
                {
                    "jsonrpc": "2.0",
                    "id": req_id,
                    "error": {"code": -32601, "message": f"Method not found: {method}"},
                },
            )

    return ThreadingHTTPServer((host, port), Handler)


def load_or_create_token(token_file: Path) -> str:
    token_file.parent.mkdir(parents=True, exist_ok=True)
    if token_file.is_file():
        existing = token_file.read_text(encoding="utf-8").strip()
        if existing:
            return existing
    tok = secrets.token_urlsafe(32)
    token_file.write_text(tok + "\n", encoding="utf-8")
    os.chmod(token_file, 0o600)
    return tok


def main() -> None:
    parser = argparse.ArgumentParser(description="NEXUS AI Termux MCP & Bridge Server")
    parser.add_argument("--host", default="127.0.0.1", help="Loopback bind host (default 127.0.0.1)")
    parser.add_argument("--port", type=int, default=18765, help="Port (default 18765)")
    parser.add_argument("--workspace", default=os.path.expanduser("~"), help="Default working directory")
    parser.add_argument("--token-file", default=os.path.expanduser("~/.opennexusai-mcp/token"), help="Bearer token file")
    args = parser.parse_args()

    token = os.environ.get("OPENPHONEUSE_MCP_TOKEN") or load_or_create_token(Path(args.token_file))
    srv = create_server(args.host, args.port, token, args.workspace)
    print(f"NEXUS AI Termux MCP Server listening on http://{args.host}:{args.port}")
    print(f"MCP Endpoint: http://{args.host}:{args.port}/mcp")
    print(f"Token file:   {args.token_file}")
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        srv.server_close()


if __name__ == "__main__":
    main()
