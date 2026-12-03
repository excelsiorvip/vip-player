#!/usr/bin/env bash
# VIP Player panel installer for a fresh Ubuntu/Debian VPS. Run as root:
#   curl -fsSL https://raw.githubusercontent.com/excelsiorvip/vip-player/main/panel/install.sh | sudo bash
set -euo pipefail

REPO_URL="https://github.com/excelsiorvip/vip-player.git"
DIR=/opt/vip-player

[ "$(id -u)" -eq 0 ] || { echo "Run as root (sudo)."; exit 1; }

if ! command -v docker >/dev/null 2>&1; then
  echo "Installing Docker…"
  curl -fsSL https://get.docker.com | sh
fi
command -v git >/dev/null 2>&1 || { apt-get update -y && apt-get install -y git; }

if [ -d "$DIR/.git" ]; then
  git -C "$DIR" pull --ff-only
else
  git clone --depth 1 "$REPO_URL" "$DIR"
fi
cd "$DIR/panel"

if [ ! -f .env ]; then
  read -rp "Domain for the panel (pointed at this server), e.g. panel.example.com: " DOMAIN </dev/tty
  while true; do
    read -rsp "Admin password (8+ characters): " PW </dev/tty; echo
    [ ${#PW} -ge 8 ] && break
    echo "Too short."
  done
  SECRET=$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')
  printf 'DOMAIN=%s\nADMIN_PASSWORD=%s\nSESSION_SECRET=%s\n' "$DOMAIN" "$PW" "$SECRET" > .env
  chmod 600 .env
fi
mkdir -p data && chown 1000:1000 data

# Open the web ports if the ufw firewall is on.
if command -v ufw >/dev/null 2>&1 && ufw status | grep -q active; then
  ufw allow 80/tcp && ufw allow 443/tcp && ufw allow 443/udp
fi

docker compose up -d --build
. ./.env
echo
echo "Done. Open https://$DOMAIN in a few seconds and sign in with your admin password."
echo "Update later with: cd $DIR/panel && git pull && docker compose up -d --build"
