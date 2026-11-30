#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

echo "=== OpenPhoneUse Advanced — Termux MCP Server Installer ==="

if command -v pkg >/dev/null 2>&1; then
    pkg update -y
    pkg install -y python git
fi

INSTALL_DIR="$HOME/.openphoneuse-mcp"
mkdir -p "$INSTALL_DIR"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cp "$SCRIPT_DIR/server.py" "$INSTALL_DIR/server.py"
chmod 700 "$INSTALL_DIR"
chmod 600 "$INSTALL_DIR/server.py"

# Enable Termux external apps for RUN_COMMAND fallback
mkdir -p "$HOME/.termux"
PROPS="$HOME/.termux/termux.properties"
if [ ! -f "$PROPS" ] || ! grep -q '^allow-external-apps *= *true' "$PROPS"; then
    echo "allow-external-apps = true" >> "$PROPS"
    echo "[ok] Enabled allow-external-apps = true in $PROPS"
fi

# Generate Bearer token if not already present
TOKEN_FILE="$INSTALL_DIR/token"
if [ ! -f "$TOKEN_FILE" ]; then
    python3 -c 'import secrets; print(secrets.token_urlsafe(32))' > "$TOKEN_FILE"
    chmod 600 "$TOKEN_FILE"
fi
TOKEN="$(cat "$TOKEN_FILE")"

BIN_DIR="${PREFIX:-/usr/local}/bin"
mkdir -p "$BIN_DIR"
cat > "$BIN_DIR/termux-mcp" <<'EOF'
#!/usr/bin/env bash
exec python3 "$HOME/.openphoneuse-mcp/server.py" "$@"
EOF
chmod +x "$BIN_DIR/termux-mcp"

echo ""
echo "Installation complete!"
echo "1. Start the server in Termux:   termux-mcp"
echo "2. In OpenPhoneUse Advanced -> Hub -> Termux / MCP Servers:"
echo "   - Termux Bridge URL: http://127.0.0.1:18765"
echo "   - MCP Server URL:    http://127.0.0.1:18765/mcp"
echo "   - Bearer Token:      $TOKEN"
echo ""
echo "Note: The server binds strictly to 127.0.0.1 and requires the Bearer token."
