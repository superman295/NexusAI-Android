# Termux MCP & Command Bridge Server (`openphoneuse-termux-mcp`)

Authenticated local MCP (Streamable HTTP + Legacy SSE) and direct Termux shell bridge server for **OpenPhoneUse Advanced 1.0**.

## Security Model
- Binds **strictly to `127.0.0.1`** (never exposed to Wi-Fi or mobile networks).
- Requires `Authorization: Bearer <token>` on every request (constant-time `hmac.compare_digest` check).
- Token is auto-generated with `secrets.token_urlsafe(32)` and stored in `~/.openphoneuse-mcp/token` with `chmod 600`.
- Requires **no root**.
- Note on STDIO MCP: Android SELinux isolates app sandboxes from directly spawning arbitrary Termux binaries; this server bridges local Termux execution into authenticated `127.0.0.1` Streamable HTTP.

## Installation on Termux (Galaxy A54 / Android ARM64)
```bash
git clone https://github.com/superman295/OpenPhoneUse-Advanced.git
cd OpenPhoneUse-Advanced/termux-mcp-server
bash install.sh
```

## Starting the Server
```bash
termux-mcp
# Optional flags:
# termux-mcp --port 18765 --workspace ~/projects
```

## Connecting in OpenPhoneUse Advanced
1. Open **OpenPhoneUse Advanced** -> **Advanced Hub** -> **Termux** (or **MCP Servers**).
2. Set Bridge URL: `http://127.0.0.1:18765` (MCP URL: `http://127.0.0.1:18765/mcp`).
3. Paste the Bearer token printed by `install.sh` (or run `cat ~/.openphoneuse-mcp/token`).
4. Tap **Test Connection**.

## Exposed MCP Tools
- `shell_exec`, `shell_processes`, `shell_logs`, `shell_cancel`
- `fs_read`, `fs_write`, `fs_edit`, `fs_search`
- `git_status`, `git_diff`, `git_commit`
- `run_tests`
