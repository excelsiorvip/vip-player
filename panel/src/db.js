// SQLite database. One file (DATA_DIR/panel.db); times are Unix milliseconds.

import Database from 'better-sqlite3';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

const MIGRATIONS = [
  `
  CREATE TABLE devices (
    mac          TEXT PRIMARY KEY,            -- shown in the app, e.g. 4A:7F:21:9C:0B:E3
    secret_hash  TEXT,                        -- bound on the device's first check-in
    name         TEXT NOT NULL DEFAULT '',    -- customer
    notes        TEXT NOT NULL DEFAULT '',
    status       TEXT NOT NULL DEFAULT 'active',  -- trial | active | inactive | blocked
    expires_at   INTEGER,                     -- NULL = never
    model        TEXT NOT NULL DEFAULT '',
    app_version  TEXT NOT NULL DEFAULT '',
    ip           TEXT NOT NULL DEFAULT '',
    created_at   INTEGER NOT NULL,
    last_seen    INTEGER
  );
  CREATE INDEX devices_last_seen ON devices(last_seen);

  CREATE TABLE playlists (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    mac         TEXT NOT NULL REFERENCES devices(mac) ON DELETE CASCADE ON UPDATE CASCADE,
    name        TEXT NOT NULL,
    type        TEXT NOT NULL,                -- XTREAM | M3U
    url         TEXT NOT NULL DEFAULT '',
    server      TEXT NOT NULL DEFAULT '',
    username    TEXT NOT NULL DEFAULT '',
    password    TEXT NOT NULL DEFAULT '',
    updated_at  INTEGER NOT NULL
  );
  CREATE INDEX playlists_mac ON playlists(mac);

  CREATE TABLE offers (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    title       TEXT NOT NULL,
    body        TEXT NOT NULL DEFAULT '',
    image       TEXT NOT NULL DEFAULT '',
    link        TEXT NOT NULL DEFAULT '',
    active      INTEGER NOT NULL DEFAULT 1,
    created_at  INTEGER NOT NULL
  );

  CREATE TABLE messages (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    mac         TEXT REFERENCES devices(mac) ON DELETE CASCADE ON UPDATE CASCADE,  -- NULL = every device
    title       TEXT NOT NULL,
    body        TEXT NOT NULL DEFAULT '',
    created_at  INTEGER NOT NULL,
    expires_at  INTEGER
  );
  CREATE INDEX messages_mac ON messages(mac);

  CREATE TABLE settings (
    key    TEXT PRIMARY KEY,
    value  TEXT NOT NULL
  );
  `,
  // 2: activation codes, a playlist library and which library entry a device playlist came from.
  `
  ALTER TABLE devices ADD COLUMN code TEXT;
  CREATE UNIQUE INDEX devices_code ON devices(code);
  ALTER TABLE playlists ADD COLUMN template_id INTEGER;

  CREATE TABLE templates (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT NOT NULL,
    type        TEXT NOT NULL,
    url         TEXT NOT NULL DEFAULT '',
    server      TEXT NOT NULL DEFAULT '',
    username    TEXT NOT NULL DEFAULT '',
    password    TEXT NOT NULL DEFAULT '',
    created_at  INTEGER NOT NULL
  );
  `,
  // 3: customer phone number (for WhatsApp reminders).
  `
  ALTER TABLE devices ADD COLUMN phone TEXT NOT NULL DEFAULT '';
  `,
];

export function openDb(dataDir) {
  fs.mkdirSync(dataDir, { recursive: true });
  const db = new Database(path.join(dataDir, 'panel.db'));
  db.pragma('journal_mode = WAL');
  db.pragma('foreign_keys = ON');
  db.pragma('busy_timeout = 5000');
  const version = db.pragma('user_version', { simple: true });
  for (let i = version; i < MIGRATIONS.length; i++) {
    db.transaction(() => {
      db.exec(MIGRATIONS[i]);
      db.pragma(`user_version = ${i + 1}`);
    })();
  }
  // Every device has a 6-digit activation code.
  const missing = db.prepare('SELECT mac FROM devices WHERE code IS NULL').all();
  for (const r of missing) db.prepare('UPDATE devices SET code = ? WHERE mac = ?').run(newCode(db), r.mac);
  return db;
}

/** A random 6-digit code not used by another device. */
export function newCode(db) {
  const taken = db.prepare('SELECT 1 FROM devices WHERE code = ?');
  for (;;) {
    const c = String(100000 + crypto.randomInt(900000));
    if (!taken.get(c)) return c;
  }
}

export const DEFAULT_SETTINGS = {
  newDevices: 'locked', // locked (activation code) | trial | free
  trialDays: 7, // automatic trial length when newDevices = trial
  support: '',
  whatsapp: '', // reseller's WhatsApp number, digits with country code
  defaultTrialDays: 3, // pre-selected "Start trial" length in the panel
  defaultMonths: 12, // pre-selected "Activate" length
  defaultTemplate: null, // library playlist pre-selected when activating
  update: null, // { versionCode, versionName, apk, notes, force }
};

export function getSettings(db) {
  const out = { ...DEFAULT_SETTINGS };
  for (const r of db.prepare('SELECT key, value FROM settings').all()) {
    try { out[r.key] = JSON.parse(r.value); } catch { /* ignore a broken value */ }
  }
  return out;
}

export function setSettings(db, values) {
  const put = db.prepare('INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value');
  db.transaction(() => {
    for (const [k, v] of Object.entries(values)) put.run(k, JSON.stringify(v));
  })();
}
