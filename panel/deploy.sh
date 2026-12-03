#!/usr/bin/env bash
# Updates the panel on this server to the newest code on main.
# Run by GitHub Actions over SSH after every change to panel/, or by hand.
set -euo pipefail
cd /opt/vip-player
git pull --ff-only
cd panel
docker compose up -d --build
docker image prune -f >/dev/null
echo "Panel updated to $(git rev-parse --short HEAD)."
