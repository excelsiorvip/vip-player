// Turns off two-factor sign-in when the phone and the recovery codes are both lost.
// On the server: cd /opt/vip-player/panel && docker compose exec panel node src/reset-2fa.js

import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { openDb } from './db.js';

const here = path.dirname(fileURLToPath(import.meta.url));
const db = openDb(process.env.DATA_DIR || path.join(here, '..', 'data'));
const r = db.prepare("DELETE FROM settings WHERE key IN ('_totp', '_totpPending')").run();
db.prepare('INSERT INTO activity (at, actor, action, mac, detail) VALUES (?, ?, ?, ?, ?)')
  .run(Date.now(), 'server', 'Turned off two-factor sign-in', null, 'reset-2fa.js');
console.log(r.changes ? 'Two-factor sign-in is off. Sign in with the password, then turn it on again in Settings.' : 'Two-factor sign-in was already off.');
