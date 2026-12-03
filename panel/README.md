# VIP Player admin panel

A web panel for resellers, plus the API the app talks to. It runs on your own VPS with Docker,
and Caddy gets the HTTPS certificate automatically.

What it does:
- **Code activation.** A new TV shows "Activate Your Device" with a 6-digit code and a QR code that opens WhatsApp
  to you with the code filled in. Type the code in the panel's search, press **Start trial** or **Activate**, and
  the TV unlocks by itself within seconds with the playlist you picked.
- **Devices.** Every app install checks in with its MAC (shown on the app's home screen) and appears here
  by itself, with model, app version, IP and last online time.
- **Playlists.** Assign Xtream logins or M3U links to a device. They appear in the app without the customer typing anything.
- **Subscriptions.** Trial, active, not activated or blocked, with an expiry date. Locked devices show a screen with
  their MAC and your contact, and get no playlists.
- **Offers** on the app's Offers screen, and **messages** to every device or to one device (each pops up once).
- **Playlists library.** Save playlists you give to many customers; the default one is pre-selected when you activate.
- **Reminders.** During the last 3 days the TV reminds the customer once a day, with a QR code to renew on WhatsApp.
- **App updates.** Publish a version (optionally required) that every older app offers to install.

## Install on a VPS

You need an Ubuntu 22.04/24.04 VPS (1 vCPU, 1 GB RAM is plenty) and a domain or subdomain.

1. At your domain's DNS provider, add an **A record**: `panel` (or any name) → your VPS's IP address.
2. Log in to the VPS as root (`ssh root@YOUR_VPS_IP`) and run:
   ```
   curl -fsSL https://raw.githubusercontent.com/excelsiorvip/vip-player/main/panel/install.sh | bash
   ```
   It installs Docker, asks for the domain (e.g. `panel.example.com`) and an admin password, and starts everything.
3. Open `https://panel.example.com` and sign in.
4. Point the app at the panel: in GitHub, **Settings → Secrets and variables → Actions → Variables**, add a
   repository variable `PANEL_URL` = `https://panel.example.com`. Every APK built after that checks in with your panel.
   (On a device you can also set it in the app: **Settings → Panel server**.)

## Automatic updates (one-time setup)

After this, every change to `panel/` merged into `main` updates the panel on the VPS by itself, and every merge
builds and publishes the APK (TVs then offer it through the in-app updater).

1. On the VPS, as root: `cd /opt/vip-player && git pull && bash panel/setup-deploy.sh`
   It updates the panel now and prints a private key.
2. In GitHub: **Settings → Secrets and variables → Actions → New repository secret**, name `VPS_SSH_KEY`,
   value = the printed key (including the `BEGIN` and `END` lines).

The key can only run `panel/deploy.sh` on the server (no shell). The workflow is `.github/workflows/deploy-panel.yml`;
if the VPS IP changes, set a repository variable `VPS_HOST`.

## Day to day

- **Update the panel by hand:** `bash /opt/vip-player/panel/deploy.sh`
- **Backups:** the panel copies its database every day to `/opt/vip-player/panel/data/backups/` and keeps the last 14. Settings → Backups downloads one. To restore: `docker compose stop panel`, copy the backup over `data/panel.db` (delete `panel.db-wal` and `panel.db-shm`), `docker compose start panel`.
- **Lost the two-factor phone and the recovery codes:** `cd /opt/vip-player/panel && docker compose exec panel node src/reset-2fa.js`
- **Logs:** `cd /opt/vip-player/panel && docker compose logs -f panel`
- **Forgot the password:** `cd /opt/vip-player/panel && docker compose exec panel node -e "const D=require('better-sqlite3');new D('/data/panel.db').prepare(\"DELETE FROM settings WHERE key='_adminHash'\").run()" && docker compose restart panel`
  then the `ADMIN_PASSWORD` in `.env` works again.

## Resellers

Resellers → Add reseller creates a separate login (username + password). On the sign-in page they press "Reseller sign-in".
A reseller sees only the devices they add with the 6-digit code on the TV and their own customers. Each month they activate uses one credit;
a free trial (up to 7 days) is possible once per new device. They cannot delete devices, change settings, the playlist library, offers,
app updates, or message every device, and they never see the logins of library playlists. Their devices show the reseller's WhatsApp on the
activation screen. Every action is in the Activity log as `reseller:<username>`.

## How the app uses it

`POST /api/v1/hello` with `{ mac, secret, model, version, versionCode }`. The app sends this at start-up and every
30 minutes. The MAC and secret come from the device's Android ID, so a reinstall keeps the MAC. The first check-in binds
the secret, so nobody else can claim that MAC and read its playlists. The answer holds the device state, expiry,
playlists, offers, messages and any newer update.

If the panel cannot be reached, the app keeps working with the last answer it saved.

## Develop

```
cd panel
npm install
ADMIN_PASSWORD=test1234 npm start   # http://localhost:3000
npm test
```
