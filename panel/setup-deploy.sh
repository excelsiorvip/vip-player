#!/usr/bin/env bash
# One-time setup for automatic panel updates. Run on the VPS as root:
#   cd /opt/vip-player && git pull && bash panel/setup-deploy.sh
#
# Makes an SSH key that can do one thing only, run panel/deploy.sh, and prints
# the private key to paste into GitHub as the secret VPS_SSH_KEY.
set -euo pipefail
[ "$(id -u)" -eq 0 ] || { echo "Run as root (sudo)."; exit 1; }

KEY=/root/.ssh/vip_deploy
mkdir -p /root/.ssh && chmod 700 /root/.ssh
touch /root/.ssh/authorized_keys && chmod 600 /root/.ssh/authorized_keys

if [ ! -f "$KEY" ]; then
  ssh-keygen -q -t ed25519 -N "" -C "vip-player-deploy" -f "$KEY"
fi
# Only this command may run with the key: no shell, no tunnels.
LINE="command=\"bash /opt/vip-player/panel/deploy.sh\",no-port-forwarding,no-agent-forwarding,no-X11-forwarding,no-pty $(cat "$KEY.pub")"
grep -qF "$(cut -d' ' -f2 "$KEY.pub")" /root/.ssh/authorized_keys || echo "$LINE" >> /root/.ssh/authorized_keys

# Bring the panel up to date now.
bash /opt/vip-player/panel/deploy.sh

echo
echo "================ copy everything between the lines ================"
cat "$KEY"
echo "==================================================================="
echo
echo "In GitHub: Settings > Secrets and variables > Actions > New repository secret"
echo "Name: VPS_SSH_KEY    Value: the key above (including the BEGIN and END lines)."
echo "From then on the panel updates by itself whenever panel/ changes on main."
