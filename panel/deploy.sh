#!/usr/bin/env bash
# Updates the panel on this server to the newest code on main.
# Run by GitHub Actions over SSH after every change to panel/, or by hand.
set -euo pipefail
cd /opt/vip-player
# Some networks drop connections to GitHub now and then ("Connection reset by peer"):
# use HTTP/1.1 and retry a few times before giving up.
git config http.version HTTP/1.1
for i in 1 2 3 4 5 6; do
  if git pull --ff-only; then break; fi
  [ "$i" -eq 6 ] && { echo "git pull failed 6 times." >&2; exit 1; }
  echo "git pull failed, retrying in $((i * 5)) s…" >&2
  sleep $((i * 5))
done
cd panel
docker compose up -d --build
docker image prune -f >/dev/null
echo "Panel updated to $(git rev-parse --short HEAD)."
