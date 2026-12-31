#!/usr/bin/env bash
# Install a native Forgejo Actions runner on umbrelOS for TPMSDroid.
# Run this as your normal umbrelOS user (not root). It uses sudo when needed.
set -euo pipefail

if [ "$(id -u)" -eq 0 ]; then
  echo "Run this script as your normal user, not root. It uses sudo when needed."
  exit 1
fi

FORGEJO_URL="${FORGEJO_URL:-http://umbrel.local:8101/}"
RUNNER_VERSION="${RUNNER_VERSION:-12.13.3}"
RUNNER_LABEL="${RUNNER_LABEL:-ubuntu-latest:docker://node:24-bookworm}"
DIR="$HOME/forgejo-runner"
SERVICE_USER="$(id -un)"

read -rp "Forgejo URL [$FORGEJO_URL]: " answer
FORGEJO_URL="${answer:-$FORGEJO_URL}"

read -rp "Runner UUID (from Forgejo: repo Settings > Actions > Runners > Create new runner): " UUID
if [ -z "$UUID" ]; then
  echo "UUID is required."
  exit 1
fi

read -rsp "Runner token (from the same Forgejo page): " TOKEN
echo
if [ -z "$TOKEN" ]; then
  echo "Token is required."
  exit 1
fi

mkdir -p "$DIR"
chmod 700 "$DIR"

ARCH="$(uname -m)"
case "$ARCH" in
  x86_64) ARCH=amd64 ;;
  aarch64) ARCH=arm64 ;;
esac

BIN="$DIR/forgejo-runner"
if [ ! -x "$BIN" ]; then
  URL="https://code.forgejo.org/forgejo/runner/releases/download/v${RUNNER_VERSION}/forgejo-runner-${RUNNER_VERSION}-linux-${ARCH}"
  echo "Downloading $URL"
  if command -v curl >/dev/null 2>&1; then
    curl -fsSL -o "$BIN" "$URL"
  else
    wget -q -O "$BIN" "$URL"
  fi
  chmod +x "$BIN"
fi

umask 077
cat > "$DIR/config.yml" <<EOF
server:
  connections:
    forgejo:
      url: ${FORGEJO_URL}
      uuid: ${UUID}
      token: ${TOKEN}
runner:
  capacity: 1
  labels:
    - ${RUNNER_LABEL}
EOF
chmod 600 "$DIR/config.yml"
unset TOKEN

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not usable by $SERVICE_USER."
  echo "Run: sudo usermod -aG docker $SERVICE_USER"
  echo "Then log out, log in again, and run this script again."
  exit 1
fi

sudo tee /etc/systemd/system/forgejo-runner.service >/dev/null <<EOF
[Unit]
Description=Forgejo Runner for TPMSDroid
After=network.target

[Service]
User=${SERVICE_USER}
WorkingDirectory=${DIR}
ExecStart=${BIN} daemon -c ${DIR}/config.yml
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable forgejo-runner
sudo systemctl restart forgejo-runner
sleep 2
sudo systemctl --no-pager --full status forgejo-runner || true
echo
echo "Recent runner log:"
sudo journalctl -u forgejo-runner -n 30 --no-pager || true
