# Termux MCP & Command Bridge Server (`opennexusai-termux-mcp`)

Authenticated local MCP (Streamable HTTP + Legacy SSE) and direct Termux shell bridge server for **NEXUS AI 1.0**.

## Security Model
- Binds **strictly to `127.0.0.1`** (never exposed to Wi-Fi or mobile networks).
- Requires `Authorization: Bearer <token>` on every request (constant-time `hmac.compare_digest` check).
- Token is auto-generated with `secrets.token_urlsafe(32)` and stored in `~/.opennexusai-mcp/token` with `chmod 600`.
- Requires **no root**.
- Note on STDIO MCP: Android SELinux isolates app sandboxes from directly spawning arbitrary Termux binaries; this server bridges local Termux execution into authenticated `127.0.0.1` Streamable HTTP.

## Installation on Termux (Galaxy A54 / Android ARM64)
```bash
git clone https://github.com/superman295/NEXUS AI-Advanced.git
cd NEXUS AI-Advanced/termux-mcp-server
bash install.sh
```

## Starting the Server
```bash
termux-mcp
# Optional flags:
# termux-mcp --port 18765 --workspace ~/projects
```

## Connecting in NEXUS AI
1. Open **NEXUS AI** -> **Advanced Hub** -> **Termux** (or **MCP Servers**).
2. Set Bridge URL: `http://127.0.0.1:18765` (MCP URL: `http://127.0.0.1:18765/mcp`).
3. Paste the Bearer token printed by `install.sh` (or run `cat ~/.opennexusai-mcp/token`).
4. Tap **Test Connection**.

## Background process durability (server 1.3.0)
- Background process metadata, bounded stdout/stderr journals and exit-status files are persisted under the workspace `.nexus-termux-processes` directory.
- After a server restart, live processes are reconciled only when their PID command line contains the process-specific marker; otherwise the server reports completion unknown instead of inventing success.
- At most three background processes run concurrently. Controlled `nexus-re-cases` commands can be durably queued; commands with environment overrides, secret-like text or no controlled case path are refused rather than persisted.

## Exposed MCP Tools
- `shell_exec`, `shell_processes`, `shell_logs`, `shell_cancel`
- `fs_read`, `fs_write`, `fs_edit`, `fs_search`
- `git_status`, `git_diff`, `git_commit`
- `run_tests`
