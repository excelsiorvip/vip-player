// VIP Player panel server: the admin panel (public/) and the API the app calls.
//
//   POST /api/v1/hello         the app checks in: returns status, playlists, offers, messages, update
//   POST /api/v1/report        the app reports crashes and lists that failed to load
//   /admin/api/*               the admin panel (session cookie)
//
// Configuration (environment): PORT (3000), DATA_DIR (./data), ADMIN_PASSWORD (first start only),
// SESSION_SECRET (random string), TRUST_PROXY (1 behind Caddy).

import express from 'express';
import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import fs from 'node:fs';
import QRCode from 'qrcode';
import { openDb, getSettings, setSettings, newCode } from './db.js';
import { newSecret, matchStep, otpauthUrl } from './totp.js';
import { listBackups, makeBackup, scheduleBackups, isBackupName, backupDir } from './backup.js';

const DAY = 86400000;
const CREDITS_PER_MONTH = 1; // one credit buys one month

// What a reseller login may call (method, path under /admin/api).
const RESELLER_ROUTES = [
  ['GET', /^\/me$/],
  ['POST', /^\/password$/],
  ['GET', /^\/stats$/],
  ['GET', /^\/settings$/],
  ['GET', /^\/templates$/],
  ['GET', /^\/activity$/],
  ['GET', /^\/credits$/],
  ['GET', /^\/devices$/],
  ['POST', /^\/devices\/claim$/],
  ['POST', /^\/devices\/bulk$/],
  ['GET', /^\/devices\/[^/]+$/],
  ['PATCH', /^\/devices\/[^/]+$/],
  ['POST', /^\/devices\/[^/]+\/(activate|move|playlists)$/],
  ['PUT', /^\/playlists\/\d+$/],
  ['DELETE', /^\/playlists\/\d+$/],
  ['POST', /^\/messages$/],
  ['DELETE', /^\/messages\/\d+$/],
  ['GET', /^\/customers(\/\d+)?$/],
  ['POST', /^\/customers$/],
  ['PATCH', /^\/customers\/\d+$/],
  ['DELETE', /^\/customers\/\d+$/],
];
const here = path.dirname(fileURLToPath(import.meta.url));

export function normMac(s) {
  const hex = String(s || '').toUpperCase().replace(/[^0-9A-F]/g, '');
  return hex.length === 12 ? hex.match(/../g).join(':') : null;
}

const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');
const safeEq = (a, b) => {
  const x = Buffer.from(String(a));
  const y = Buffer.from(String(b));
  return x.length === y.length && crypto.timingSafeEqual(x, y);
};

function hashPassword(pw) {
  const salt = crypto.randomBytes(16);
  const key = crypto.scryptSync(pw, salt, 32, { N: 16384, r: 8, p: 1 });
  return `scrypt$${salt.toString('base64')}$${key.toString('base64')}`;
}
function checkPassword(pw, stored) {
  const [kind, salt, key] = String(stored || '').split('$');
  if (kind !== 'scrypt') return false;
  const got = crypto.scryptSync(pw, Buffer.from(salt, 'base64'), 32, { N: 16384, r: 8, p: 1 });
  return crypto.timingSafeEqual(got, Buffer.from(key, 'base64'));
}

/** What the device is allowed to do right now. */
export function deviceState(d, now = Date.now()) {
  if (d.status === 'blocked') return 'blocked';
  if (d.status === 'inactive') return 'inactive';
  if (d.expires_at && d.expires_at < now) return 'expired';
  return d.status === 'trial' ? 'trial' : 'active';
}

const str = (v, max = 500) => String(v ?? '').trim().slice(0, max);
const httpUrl = (v) => /^https?:\/\/\S+$/i.test(v);

export function createApp({ dataDir, adminPassword, sessionSecret, trustProxy = false } = {}) {
  const db = openDb(dataDir);
  const secret = sessionSecret || crypto.randomBytes(32).toString('hex');

  // First start: the admin password comes from the environment.
  const adminRow = db.prepare("SELECT value FROM settings WHERE key = '_adminHash'").get();
  if (!adminRow) {
    if (!adminPassword) throw new Error('Set ADMIN_PASSWORD for the first start.');
    setSettings(db, { _adminHash: hashPassword(adminPassword) });
  }
  const adminHash = () => JSON.parse(db.prepare("SELECT value FROM settings WHERE key = '_adminHash'").get().value);
  const secretSetting = (k) => {
    const r = db.prepare('SELECT value FROM settings WHERE key = ?').get(k);
    return r ? JSON.parse(r.value) : null;
  };
  const delSetting = (k) => db.prepare('DELETE FROM settings WHERE key = ?').run(k);
  const publicSettings = () => Object.fromEntries(Object.entries(getSettings(db)).filter(([k]) => !k.startsWith('_')));

  const app = express();
  app.disable('x-powered-by');
  if (trustProxy) app.set('trust proxy', 1);
  app.use(express.json({ limit: '256kb' }));
  app.use((req, res, next) => {
    res.set({
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'no-referrer',
      'X-Frame-Options': 'DENY',
    });
    next();
  });

  // ---------------- device API ----------------
  const q = {
    device: db.prepare('SELECT * FROM devices WHERE mac = ?'),
    insertDevice: db.prepare(`INSERT INTO devices (mac, code, secret_hash, status, expires_at, model, app_version, ip, created_at, last_seen)
      VALUES (@mac, @code, @secret_hash, @status, @expires_at, @model, @app_version, @ip, @now, @now)`),
    touch: db.prepare('UPDATE devices SET secret_hash = @secret_hash, model = @model, app_version = @app_version, ip = @ip, last_seen = @now WHERE mac = @mac'),
    playlists: db.prepare('SELECT id, name, type, url, server, username, password, updated_at AS updated FROM playlists WHERE mac = ? ORDER BY id'),
    playlistsFull: db.prepare('SELECT id, name, type, url, server, username, password, updated_at AS updated, template_id FROM playlists WHERE mac = ? ORDER BY id'),
    offers: db.prepare('SELECT id, title, body, image, link FROM offers WHERE active = 1 ORDER BY id DESC'),
    messages: db.prepare(`SELECT id, title, body, created_at AS created FROM messages
      WHERE (mac IS NULL OR mac = ?) AND (expires_at IS NULL OR expires_at > ?) ORDER BY id`),
  };

  // A linked device follows its main device: same subscription, same playlists.
  const lead = (d) => (d.parent_mac && q.device.get(d.parent_mac)) || d;
  const eff = (d) => {
    const p = lead(d);
    return p === d ? d : { ...d, status: p.status, expires_at: p.expires_at };
  };

  app.post('/api/v1/hello', (req, res) => {
    const b = req.body || {};
    const mac = normMac(b.mac);
    const devSecret = str(b.secret, 200);
    if (!mac || devSecret.length < 16) return res.status(400).json({ error: 'bad_request' });
    const now = Date.now();
    const s = getSettings(db);
    const info = {
      mac,
      secret_hash: sha256(devSecret),
      model: str(b.model, 100),
      app_version: str(b.version, 40),
      ip: req.ip || '',
      now,
    };
    let d = q.device.get(mac);
    if (!d) {
      const mode = s.newDevices;
      q.insertDevice.run({
        ...info,
        code: newCode(db),
        status: mode === 'locked' ? 'inactive' : mode === 'free' ? 'active' : 'trial',
        expires_at: mode === 'trial' ? now + Math.max(1, +s.trialDays || 7) * DAY : null,
      });
    } else if (d.secret_hash && !safeEq(d.secret_hash, info.secret_hash)) {
      // Another install already owns this MAC: the app picks a new one.
      return res.status(409).json({ error: 'mac_taken' });
    } else {
      q.touch.run(info);
    }
    d = q.device.get(mac);
    const e = eff(d);
    const state = deviceState(e, now);
    const locked = state === 'blocked' || state === 'inactive' || state === 'expired';
    const clientCode = +b.versionCode || 0;
    const update = s.update && s.update.versionCode > clientCode ? s.update : null;
    res.set('Cache-Control', 'no-store').json({
      mac,
      code: d.code,
      name: d.name,
      state,
      locked,
      expires: e.expires_at,
      // The time that ran out (or is running) is a free trial: the TV says "Free trial expired".
      trial: e.status === 'trial',
      support: s.support,
      // A reseller's device shows the reseller's WhatsApp on the activation screen.
      whatsapp: (d.reseller_id && db.prepare('SELECT phone FROM resellers WHERE id = ?').get(d.reseller_id)?.phone) || s.whatsapp,
      // A locked device gets no playlists.
      playlists: locked ? [] : q.playlists.all(lead(d).mac),
      offers: q.offers.all(),
      messages: q.messages.all(mac, now),
      update,
      serverTime: now,
    });
  });

  // Problem reports: the app sends crashes and lists that failed to load (at most 20 at a time).
  const insertReport = db.prepare(`INSERT INTO reports (mac, kind, host, message, detail, version, model, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)`);
  const REPORT_KINDS = ['crash', 'load_failed'];
  app.post('/api/v1/report', (req, res) => {
    const b = req.body || {};
    const mac = normMac(b.mac);
    const devSecret = str(b.secret, 200);
    if (!mac || devSecret.length < 16 || !Array.isArray(b.reports)) return res.status(400).json({ error: 'bad_request' });
    const d = q.device.get(mac);
    if (!d || !d.secret_hash || !safeEq(d.secret_hash, sha256(devSecret))) return res.status(403).json({ error: 'unknown_device' });
    const now = Date.now();
    let saved = 0;
    db.transaction(() => {
      for (const r of b.reports.slice(0, 20)) {
        const kind = str(r?.kind, 20);
        if (!REPORT_KINDS.includes(kind)) continue;
        const at = Math.min(now, Math.max(now - 30 * DAY, +r.at || now));
        insertReport.run(mac, kind, str(r.host, 200).toLowerCase(), str(r.message, 500), str(r.detail, 4000),
          str(r.version, 40) || d.app_version || '', str(r.model, 100) || d.model || '', at);
        saved++;
      }
      // Keep the newest 5000.
      db.prepare('DELETE FROM reports WHERE id <= (SELECT id FROM reports ORDER BY id DESC LIMIT 1 OFFSET 5000)').run();
    })();
    res.json({ ok: true, saved });
  });

  // ---------------- admin auth ----------------
  // Changing the password or turning two-factor on or off signs out every other session.
  // A reseller's sessions are signed with their own password hash, so a new password or a disabled account signs them out.
  const resellerStmt = db.prepare('SELECT * FROM resellers WHERE id = ?');
  const signKey = (rid) => {
    if (!rid) return secret + adminHash() + (secretSetting('_totp')?.secret || '');
    const r = resellerStmt.get(rid);
    return r && r.active ? secret + 'reseller' + r.id + r.password_hash : null;
  };
  const sign = (payload, key) => crypto.createHmac('sha256', key).update(payload).digest('base64url');
  const makeToken = (rid = 0) => {
    const payload = Buffer.from(JSON.stringify({ exp: Date.now() + 30 * DAY, ...(rid ? { r: rid } : {}) })).toString('base64url');
    return `${payload}.${sign(payload, signKey(rid))}`;
  };
  /** { r: resellerId or undefined } for a valid session, otherwise null. */
  const readToken = (t) => {
    const [payload, sig] = String(t || '').split('.');
    if (!payload || !sig) return null;
    let p;
    try { p = JSON.parse(Buffer.from(payload, 'base64url').toString()); } catch { return null; }
    const key = signKey(p.r || 0);
    if (!key || !safeEq(sig, sign(payload, key)) || !(p.exp > Date.now())) return null;
    return p;
  };
  const cookie = (req) => {
    const m = /(?:^|;\s*)vip_session=([^;]+)/.exec(req.headers.cookie || '');
    return m ? m[1] : null;
  };
  const setCookie = (req, res, value, maxAge) =>
    res.set('Set-Cookie', `vip_session=${value}; Path=/admin; HttpOnly; SameSite=Strict; Max-Age=${maxAge}${req.secure ? '; Secure' : ''}`);

  // Login throttle: 10 failures per IP in 15 minutes.
  const failures = new Map();
  const tooMany = (ip) => {
    const now = Date.now();
    const list = (failures.get(ip) || []).filter((t) => now - t < 15 * 60000);
    failures.set(ip, list);
    return list.length >= 10;
  };

  const admin = express.Router();
  admin.use((req, res, next) => {
    res.set('Cache-Control', 'no-store');
    // State-changing calls must be JSON from the panel page (blocks form-based CSRF).
    if (req.method !== 'GET' && !req.is('application/json')) return res.status(415).json({ error: 'JSON only' });
    next();
  });

  admin.post('/login', (req, res) => {
    const ip = req.ip || '';
    if (tooMany(ip)) return res.status(429).json({ error: 'Too many attempts. Wait 15 minutes.' });
    const username = str(req.body?.username, 60);
    if (username && username.toLowerCase() !== 'admin') {
      const r = db.prepare('SELECT * FROM resellers WHERE username = ?').get(username);
      if (!r || !checkPassword(str(req.body?.password, 200), r.password_hash)) {
        failures.get(ip).push(Date.now());
        return res.status(401).json({ error: 'Wrong username or password.' });
      }
      if (!r.active) return res.status(403).json({ error: 'This account is turned off. Contact your provider.' });
      failures.delete(ip);
      db.prepare('UPDATE resellers SET last_login = ? WHERE id = ?').run(Date.now(), r.id);
      setCookie(req, res, makeToken(r.id), 30 * 86400);
      logStmt.run(Date.now(), 'reseller:' + r.username, 'Signed in', null, ip);
      return res.json({ ok: true });
    }
    if (!checkPassword(str(req.body?.password, 200), adminHash())) {
      failures.get(ip).push(Date.now());
      return res.status(401).json({ error: 'Wrong password.' });
    }
    const totp = secretSetting('_totp');
    let how = '';
    if (totp) {
      const code = str(req.body?.code, 40).replace(/[\s-]/g, '').toLowerCase();
      if (!code) return res.status(401).json({ error: 'Enter the 6-digit code from your authenticator app.', need2fa: true });
      const step = matchStep(totp.secret, code, totp.lastStep ?? -1);
      if (step >= 0) {
        setSettings(db, { _totp: { ...totp, lastStep: step } });
      } else {
        const i = (totp.recovery || []).indexOf(sha256(code));
        if (i < 0) {
          failures.get(ip).push(Date.now());
          return res.status(401).json({ error: 'Wrong code. Check the time on your phone is set automatically.', need2fa: true });
        }
        // A recovery code works once.
        setSettings(db, { _totp: { ...totp, recovery: totp.recovery.filter((_, j) => j !== i) } });
        how = `, used a recovery code (${totp.recovery.length - 1} left)`;
      }
    }
    failures.delete(ip);
    setCookie(req, res, makeToken(), 30 * 86400);
    logStmt.run(Date.now(), 'admin', 'Signed in', null, ip + how);
    res.json({ ok: true });
  });
  admin.post('/logout', (req, res) => {
    setCookie(req, res, '', 0);
    res.json({ ok: true });
  });
  admin.use((req, res, next) => {
    const t = readToken(cookie(req));
    if (!t) return res.status(401).json({ error: 'Sign in again.' });
    if (t.r) {
      req.reseller = resellerStmt.get(t.r);
      req.actor = 'reseller:' + req.reseller.username;
      // Resellers reach only these calls; each handler also keeps them to their own devices and customers.
      const ok = RESELLER_ROUTES.some(([m, re]) => m === req.method && re.test(req.path));
      if (!ok) return res.status(403).json({ error: 'Only the admin can do that.' });
    } else {
      req.actor = 'admin';
    }
    next();
  });

  // ---- activity log ----
  const logStmt = db.prepare('INSERT INTO activity (at, actor, action, mac, detail) VALUES (?, ?, ?, ?, ?)');
  const log = (req, action, mac = null, detail = '') => logStmt.run(Date.now(), req.actor || 'admin', action, mac, String(detail).slice(0, 500));
  admin.get('/activity', (req, res) => {
    const mac = req.query.mac ? normMac(req.query.mac) : null;
    const limit = Math.max(1, Math.min(1000, +req.query.limit || 300));
    const rid = req.reseller?.id || 0;
    // A reseller sees what they did and what happened on their devices.
    const rows = db.prepare(`SELECT a.*, d.code FROM activity a LEFT JOIN devices d ON d.mac = a.mac
      WHERE (? IS NULL OR a.mac = ?) AND (? = 0 OR a.actor = ? OR d.reseller_id = ?)
      ORDER BY a.id DESC LIMIT ?`).all(mac, mac, rid, req.actor, rid, limit);
    res.json(rows);
  });

  // Problems: servers whose lists fail to load (grouped) and the latest crashes. Admin only.
  admin.get('/reports', (req, res) => {
    const now = Date.now();
    const servers = db.prepare(`SELECT host,
        COUNT(*) AS total,
        SUM(CASE WHEN created_at > ? THEN 1 ELSE 0 END) AS day,
        COUNT(DISTINCT mac) AS devices,
        MAX(created_at) AS last,
        (SELECT message FROM reports r2 WHERE r2.kind = 'load_failed' AND r2.host = r.host ORDER BY id DESC LIMIT 1) AS message
      FROM reports r WHERE kind = 'load_failed' AND created_at > ?
      GROUP BY host ORDER BY day DESC, last DESC LIMIT 100`).all(now - DAY, now - 7 * DAY);
    const crashes = db.prepare(`SELECT r.id, r.mac, r.message, r.detail, r.version, r.model, r.created_at AS at, d.code
      FROM reports r LEFT JOIN devices d ON d.mac = r.mac
      WHERE r.kind = 'crash' ORDER BY r.id DESC LIMIT 200`).all();
    const crashGroups = db.prepare(`SELECT message, COUNT(*) AS count, COUNT(DISTINCT mac) AS devices, MAX(created_at) AS last,
        GROUP_CONCAT(DISTINCT version) AS versions
      FROM reports WHERE kind = 'crash' AND created_at > ? GROUP BY message ORDER BY count DESC LIMIT 50`).all(now - 7 * DAY);
    res.json({ servers, crashes, crashGroups });
  });

  admin.delete('/reports', (req, res) => {
    db.prepare('DELETE FROM reports').run();
    res.json({ ok: true });
  });

  admin.get('/me', (req, res) => {
    const r = req.reseller;
    res.json(r ? { ok: true, role: 'reseller', username: r.username, name: r.name, credits: r.credits } : { ok: true, role: 'admin' });
  });

  // ---- two-factor sign-in ----
  const newRecovery = () => Array.from({ length: 8 }, () => crypto.randomBytes(5).toString('hex'));
  admin.get('/2fa', (req, res) => {
    const t = secretSetting('_totp');
    res.json({ enabled: !!t, recoveryLeft: t ? (t.recovery || []).length : 0 });
  });
  admin.post('/2fa/setup', async (req, res) => {
    if (secretSetting('_totp')) return res.status(400).json({ error: 'Two-factor sign-in is already on.' });
    const sec = newSecret();
    setSettings(db, { _totpPending: sec });
    const host = String(req.headers.host || 'panel').replace(/:\d+$/, '');
    const url = otpauthUrl(sec, `admin@${host}`);
    res.json({ secret: sec, url, qr: await QRCode.toString(url, { type: 'svg', margin: 1 }) });
  });
  admin.post('/2fa/enable', (req, res) => {
    const sec = secretSetting('_totpPending');
    if (!sec) return res.status(400).json({ error: 'Start again.' });
    const step = matchStep(sec, req.body?.code);
    if (step < 0) return res.status(400).json({ error: 'That code is not right. Check the time on your phone is set automatically.' });
    const recovery = newRecovery();
    setSettings(db, { _totp: { secret: sec, lastStep: step, recovery: recovery.map(sha256) } });
    delSetting('_totpPending');
    setCookie(req, res, makeToken(), 30 * 86400);
    log(req, 'Turned on two-factor sign-in');
    res.json({ ok: true, recovery });
  });
  admin.post('/2fa/disable', (req, res) => {
    if (!checkPassword(str(req.body?.password, 200), adminHash())) return res.status(400).json({ error: 'Wrong password.' });
    delSetting('_totp');
    setCookie(req, res, makeToken(), 30 * 86400);
    log(req, 'Turned off two-factor sign-in');
    res.json({ ok: true });
  });
  admin.post('/2fa/recovery', (req, res) => {
    const t = secretSetting('_totp');
    if (!t) return res.status(400).json({ error: 'Two-factor sign-in is off.' });
    if (matchStep(t.secret, req.body?.code, t.lastStep ?? -1) < 0) return res.status(400).json({ error: 'That code is not right.' });
    const recovery = newRecovery();
    setSettings(db, { _totp: { ...t, recovery: recovery.map(sha256) } });
    log(req, 'Made new recovery codes');
    res.json({ ok: true, recovery });
  });

  // ---- database backups ----
  admin.get('/backups', (req, res) => res.json(listBackups(dataDir)));
  admin.post('/backups', async (req, res) => {
    try {
      const name = await makeBackup(db, dataDir);
      log(req, 'Made a backup', null, name);
      res.json({ ok: true, name });
    } catch (e) {
      res.status(500).json({ error: `Backup failed: ${e.message}` });
    }
  });
  admin.get('/backups/:name', (req, res) => {
    if (!isBackupName(req.params.name)) return res.status(404).json({ error: 'Not found' });
    const file = path.join(backupDir(dataDir), req.params.name);
    if (!fs.existsSync(file)) return res.status(404).json({ error: 'Not found' });
    log(req, 'Downloaded a backup', null, req.params.name);
    res.download(file);
  });
  admin.post('/password', (req, res) => {
    const pw = str(req.body?.password, 200);
    if (pw.length < 8) return res.status(400).json({ error: 'Use at least 8 characters.' });
    if (req.reseller) {
      db.prepare('UPDATE resellers SET password_hash = ? WHERE id = ?').run(hashPassword(pw), req.reseller.id);
      setCookie(req, res, makeToken(req.reseller.id), 30 * 86400);
      log(req, 'Changed their password');
      return res.json({ ok: true });
    }
    setSettings(db, { _adminHash: hashPassword(pw) });
    setCookie(req, res, makeToken(), 30 * 86400);
    log(req, 'Changed the admin password');
    res.json({ ok: true });
  });

  // ---- stats and devices ----
  const customerStmt = db.prepare('SELECT id, name, phone FROM customers WHERE id = ?');
  const deviceOut = (d, now = Date.now()) => {
    const c = d.customer_id ? customerStmt.get(d.customer_id) : null;
    return deviceFields(d, c, now);
  };
  const deviceFields = (d, c, now) => ({
    mac: d.mac,
    code: d.code,
    name: d.name,
    customer: c ? { id: c.id, name: c.name, phone: c.phone } : null,
    // What to call the customer and where to reach them.
    customerName: c?.name || d.name,
    phone: c?.phone || d.phone || '',
    notes: d.notes,
    status: eff(d).status,
    state: deviceState(eff(d), now),
    expires: eff(d).expires_at,
    parentMac: d.parent_mac || null,
    model: d.model,
    version: d.app_version,
    ip: d.ip,
    created: d.created_at,
    lastSeen: d.last_seen,
    playlists: d.playlist_count ?? undefined,
    resellerId: d.reseller_id || null,
    reseller: d.reseller_id ? resellerName(d.reseller_id) : '',
  });
  const resellerNameStmt = db.prepare('SELECT username, name FROM resellers WHERE id = ?');
  const resellerName = (id) => {
    const r = resellerNameStmt.get(id);
    return r ? r.name || r.username : '';
  };
  const mine = (req, d) => !req.reseller || (!!d && d.reseller_id === req.reseller.id);
  // Never activated and nobody's yet: the activation screen is still showing.
  const fresh = (d) => d.status === 'inactive' && !d.expires_at && !d.customer_id;
  // Resellers use library playlists without seeing the provider's login.
  const hideLibraryLogin = (p) => (p.template_id ? { ...p, url: '', server: '', username: '', password: '', fromLibrary: true } : p);

  admin.get('/stats', (req, res) => {
    const now = Date.now();
    const rid = req.reseller?.id || 0;
    const rows = db.prepare('SELECT * FROM devices WHERE (? = 0 OR reseller_id = ?)').all(rid, rid).map(eff);
    const out = { total: rows.length, active: 0, trial: 0, expiring: 0, expired: 0, blocked: 0, pending: 0, off: 0, online24h: 0, newPerDay: [] };
    for (const r of rows) {
      const st = deviceState(r, now);
      if (st === 'active') out.active++;
      else if (st === 'trial') out.trial++;
      else out.off++;
      if (st === 'expired') out.expired++;
      if (st === 'blocked') out.blocked++;
      if (st === 'inactive') out.pending++;
      if ((st === 'active' || st === 'trial') && r.expires_at && r.expires_at - now < 7 * DAY) out.expiring++;
      if (r.last_seen && now - r.last_seen < DAY) out.online24h++;
    }
    // New devices per day for the last 14 days, in the server's time zone (TZ, default UTC).
    const today = new Date(now);
    today.setHours(0, 0, 0, 0);
    for (let i = 13; i >= 0; i--) {
      const start = new Date(today);
      start.setDate(start.getDate() - i);
      const end = new Date(start);
      end.setDate(end.getDate() + 1);
      out.newPerDay.push({
        day: start.toISOString().slice(0, 10),
        count: rows.filter((r) => r.created_at >= start.getTime() && r.created_at < end.getTime()).length,
      });
    }
    if (req.reseller) out.credits = req.reseller.credits;
    res.json(out);
  });

  admin.get('/devices', (req, res) => {
    let term = str(req.query.q, 100);
    if (/^\d{3}\s?\d{3}$/.test(term)) term = term.replace(/\s/g, '');
    const filter = str(req.query.state, 20);
    const now = Date.now();
    const digits = term.replace(/\D/g, '');
    const customerId = +req.query.customer || 0;
    const resellerId = req.reseller ? req.reseller.id : +req.query.reseller || 0;
    let rows = db.prepare(`SELECT d.*, (SELECT COUNT(*) FROM playlists p WHERE p.mac = d.mac) AS playlist_count
      FROM devices d LEFT JOIN customers c ON c.id = d.customer_id
      WHERE (? = '' OR d.code = ? OR d.mac LIKE ? OR REPLACE(d.mac, ':', '') LIKE ? OR d.name LIKE ? OR d.notes LIKE ?
             OR c.name LIKE ? OR (length(?) >= 3 AND (d.phone LIKE ? OR c.phone LIKE ?)))
        AND (? = 0 OR d.customer_id = ?)
        AND (? = 0 OR d.reseller_id = ?)
      ORDER BY COALESCE(d.last_seen, d.created_at) DESC LIMIT 5000`)
      .all(term, term, `%${term}%`, `%${term.replace(/[:\-\s]/g, '')}%`, `%${term}%`, `%${term}%`,
        `%${term}%`, digits, `%${digits}%`, `%${digits}%`, customerId, customerId, resellerId, resellerId)
      .map((d) => deviceOut(d, now));
    if (filter === 'expiring') {
      rows = rows.filter((d) => (d.state === 'active' || d.state === 'trial') && d.expires && d.expires - now < 7 * DAY);
    } else if (filter) {
      rows = rows.filter((d) => d.state === filter);
    }
    res.json(rows);
  });

  admin.post('/devices', (req, res) => {
    const mac = normMac(req.body?.mac);
    if (!mac) return res.status(400).json({ error: 'That is not a MAC. It has 12 letters and digits, like 4A:7F:21:9C:0B:E3.' });
    if (q.device.get(mac)) return res.status(409).json({ error: 'This device is already in the list.' });
    const now = Date.now();
    db.prepare('INSERT INTO devices (mac, code, name, status, expires_at, created_at) VALUES (?, ?, ?, ?, ?, ?)')
      .run(mac, newCode(db), str(req.body.name, 100), 'active', req.body.expires ?? null, now);
    log(req, 'Added device', mac);
    res.json(deviceOut(q.device.get(mac)));
  });

  const findDevice = (req, res) => {
    const d = q.device.get(normMac(req.params.mac) || '');
    if (!d || !mine(req, d)) {
      res.status(404).json({ error: 'No such device.' });
      return null;
    }
    return d;
  };

  admin.get('/devices/:mac', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    res.json({
      ...deviceOut(d),
      parent: d.parent_mac ? db.prepare('SELECT mac, code, name, model FROM devices WHERE mac = ?').get(d.parent_mac) || null : null,
      links: db.prepare('SELECT mac, code, name, model, last_seen AS lastSeen FROM devices WHERE parent_mac = ? ORDER BY created_at').all(d.mac),
      playlists: req.reseller ? q.playlistsFull.all(d.mac).map(hideLibraryLogin) : q.playlistsFull.all(d.mac),
      messages: db.prepare('SELECT id, title, body, created_at AS created, expires_at AS expires FROM messages WHERE mac = ? ORDER BY id DESC').all(d.mac),
      activity: db.prepare('SELECT at, actor, action, detail FROM activity WHERE mac = ? ORDER BY id DESC LIMIT 30').all(d.mac),
    });
  });

  admin.patch('/devices/:mac', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    const b = { ...(req.body || {}) };
    // Resellers change the subscription only through activation (which costs credits); they may block and unblock.
    if (req.reseller) {
      delete b.expires;
      delete b.phone;
      if (b.status === 'blocked') {
        // allowed
      } else if (b.status != null && d.status === 'blocked') {
        // Unblocking goes back to what the device has paid for.
        b.status = d.expires_at && d.expires_at > Date.now() ? 'active' : 'inactive';
      } else {
        delete b.status;
      }
    }
    let resellerId = d.reseller_id;
    if (!req.reseller && b.resellerId !== undefined) {
      resellerId = b.resellerId ? +b.resellerId : null;
      if (resellerId && !resellerStmt.get(resellerId)) return res.status(404).json({ error: 'No such reseller.' });
    }
    const status = ['trial', 'active', 'inactive', 'blocked'].includes(b.status) ? b.status : d.status;
    const expires = b.expires === undefined ? d.expires_at : b.expires === null ? null : +b.expires || null;
    const phone = b.phone !== undefined ? str(b.phone, 30).replace(/\D/g, '') : d.phone;
    let customerId = d.customer_id;
    if (b.customerId !== undefined) {
      customerId = b.customerId ? +b.customerId : null;
      if (customerId && !ownCustomer(req, customerId)) return res.status(404).json({ error: 'No such customer.' });
    }
    db.prepare('UPDATE devices SET name = ?, notes = ?, phone = ?, status = ?, expires_at = ?, customer_id = ?, reseller_id = ? WHERE mac = ?')
      .run(b.name !== undefined ? str(b.name, 100) : d.name, b.notes !== undefined ? str(b.notes, 2000) : d.notes, phone, status, expires, customerId, resellerId, d.mac);
    const changes = [];
    if (status !== d.status) changes.push(`status ${d.status} → ${status}`);
    if (expires !== d.expires_at) changes.push(`expiry → ${expires ? new Date(expires).toISOString().slice(0, 10) : 'never'}`);
    if (resellerId !== d.reseller_id) changes.push(resellerId ? `reseller → ${resellerName(resellerId)}` : 'reseller removed');
    if (customerId !== d.customer_id) changes.push(customerId ? `customer → ${customerStmt.get(customerId).name || '#' + customerId}` : 'customer removed');
    log(req, 'Edited device', d.mac, changes.join(', '));
    res.json(deviceOut(q.device.get(d.mac)));
  });

  admin.delete('/devices/:mac', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    db.prepare('DELETE FROM devices WHERE mac = ?').run(d.mac);
    log(req, 'Deleted device', d.mac, `code ${d.code}`);
    res.json({ ok: true });
  });

  // ---- one-click activation ----
  // { kind: 'trial', days } or { kind: 'active', months }, plus an optional library playlist.
  /** Trial ({ kind: 'trial', days }) or activation/renewal ({ kind: 'active', months }), plus an optional library playlist. */
  /** The playlist a one-step activation gives: a saved server plus the customer's username and password, or an M3U link. */
  function subscriptionFrom(p) {
    if (!p) return null;
    if (p.templateId) {
      const t = db.prepare('SELECT * FROM templates WHERE id = ?').get(+p.templateId);
      if (!t) throw Object.assign(new Error('That server is no longer saved.'), { status: 404 });
      if (t.type === 'M3U') return { name: t.name, type: 'M3U', url: t.url, server: '', username: '', password: '', templateId: t.id };
      const username = str(p.username, 200) || t.username;
      const password = str(p.password, 200) || t.password;
      if (!username || !password) throw Object.assign(new Error('Type the username and password.'), { status: 400 });
      return { name: t.name, type: 'XTREAM', url: '', server: t.server, username, password, templateId: t.id };
    }
    return { ...playlistFrom({ ...p, name: p.name || 'VIP' }), templateId: null };
  }

  /**
   * Trial ({ kind: 'trial', days }), activation ({ kind: 'active' } = no end date, or { months }, or { until }),
   * or ending it now ({ kind: 'expire' }). An optional playlist ({ templateId, username, password } or { type: 'M3U', url })
   * replaces the device's subscription playlist (the same playlist is updated, so the TV keeps favorites).
   */
  function activate(req, d, b) {
    if (d.parent_mac) {
      const p = q.device.get(d.parent_mac);
      throw Object.assign(new Error(`This device is linked to ${p ? p.code.replace(/(\d{3})(\d{3})/, '$1 $2') : 'another device'}. Change it there.`), { status: 400 });
    }
    const now = Date.now();
    let status;
    let expires;
    let what;
    const r = req.reseller ? resellerStmt.get(req.reseller.id) : null;
    let cost = 0;
    if (b.kind === 'trial') {
      // A reseller's trial is free, so only once per device and at most 7 days.
      if (r && (d.status !== 'inactive' || d.expires_at)) throw Object.assign(new Error('A free trial is only for a device that was never activated.'), { status: 400 });
      const days = Math.max(1, Math.min(r ? 7 : 90, Math.floor(+b.days) || 3));
      status = 'trial';
      expires = now + days * DAY;
      what = `Trial ${days} ${days === 1 ? 'day' : 'days'}`;
    } else if (b.kind === 'active' && (b.months || r)) {
      const months = Math.max(1, Math.min(60, Math.floor(+b.months) || 12));
      // Renewing an active device adds to its current end date.
      const renew = d.status === 'active' && d.expires_at && d.expires_at > now;
      const e = new Date(renew ? d.expires_at : now);
      e.setMonth(e.getMonth() + months);
      status = 'active';
      expires = e.getTime();
      what = `${renew ? 'Renewed' : 'Activated'} ${months} ${months === 1 ? 'month' : 'months'}`;
      if (r) {
        cost = months * CREDITS_PER_MONTH;
        if (r.credits < cost) throw Object.assign(new Error(`Not enough credits: this needs ${cost}, you have ${r.credits}. Ask your provider for more.`), { status: 402 });
      }
    } else if (b.kind === 'active') {
      status = 'active';
      expires = +b.until > now ? +b.until : null;
      what = 'Activated';
    } else if (b.kind === 'expire') {
      // The TV shows "Subscription expired" (or "Free trial expired" for a trial).
      status = d.status === 'trial' ? 'trial' : 'active';
      expires = now - 1000;
      what = 'Expired';
    } else {
      throw Object.assign(new Error('Choose a trial or an activation.'), { status: 400 });
    }
    let template = null;
    if (b.templateId) {
      template = db.prepare('SELECT * FROM templates WHERE id = ?').get(+b.templateId);
      if (!template) throw Object.assign(new Error('That playlist is no longer in the library.'), { status: 404 });
    }
    const sub = subscriptionFrom(b.playlist);
    db.transaction(() => {
      db.prepare('UPDATE devices SET status = ?, expires_at = ? WHERE mac = ?').run(status, expires, d.mac);
      if (cost) {
        db.prepare('UPDATE resellers SET credits = credits - ? WHERE id = ?').run(cost, r.id);
        db.prepare('INSERT INTO credit_log (reseller_id, at, amount, balance, reason, mac) VALUES (?, ?, ?, ?, ?, ?)')
          .run(r.id, now, -cost, r.credits - cost, `${what} · ${d.code}`, d.mac);
      }
      if (sub) {
        const cur = db.prepare('SELECT id FROM playlists WHERE mac = ? ORDER BY id LIMIT 1').get(d.mac);
        if (cur) {
          db.prepare('UPDATE playlists SET name = ?, type = ?, url = ?, server = ?, username = ?, password = ?, template_id = ?, updated_at = ? WHERE id = ?')
            .run(sub.name, sub.type, sub.url, sub.server, sub.username, sub.password, sub.templateId, now, cur.id);
        } else {
          db.prepare('INSERT INTO playlists (mac, name, type, url, server, username, password, updated_at, template_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)')
            .run(d.mac, sub.name, sub.type, sub.url, sub.server, sub.username, sub.password, now, sub.templateId);
        }
      }
      if (template && !db.prepare('SELECT 1 FROM playlists WHERE mac = ? AND template_id = ?').get(d.mac, template.id)) {
        db.prepare(`INSERT INTO playlists (mac, name, type, url, server, username, password, updated_at, template_id)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`)
          .run(d.mac, template.name, template.type, template.url, template.server, template.username, template.password, now, template.id);
      }
    })();
    const detail = [
      expires && b.kind !== 'expire' ? `until ${new Date(expires).toISOString().slice(0, 10)}` : b.kind === 'active' ? 'no end date' : '',
      sub ? `playlist ${sub.name}${sub.username ? ' · ' + sub.username : ''}` : '',
      template ? `playlist ${template.name}` : '',
      cost ? `${cost} ${cost === 1 ? 'credit' : 'credits'}` : '',
    ].filter(Boolean).join(', ');
    log(req, what, d.mac, detail);
    return deviceOut(q.device.get(d.mac));
  }

  admin.post('/devices/:mac/activate', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    try {
      res.json(activate(req, d, req.body || {}));
    } catch (e) {
      res.status(e.status || 400).json({ error: e.message });
    }
  });

  // ---- bulk actions: { macs: [...], action: extend|trial|block|unblock|delete, months, days } ----
  admin.post('/devices/bulk', (req, res) => {
    const b = req.body || {};
    const macs = [...new Set((Array.isArray(b.macs) ? b.macs : []).map(normMac).filter(Boolean))].slice(0, 1000);
    if (!macs.length) return res.status(400).json({ error: 'Select at least one device.' });
    const devices = macs.map((m) => q.device.get(m)).filter((d) => d && mine(req, d));
    if (req.reseller && b.action === 'delete') return res.status(403).json({ error: 'Only the admin can delete devices.' });
    let done = 0;
    try {
      db.transaction(() => {
        for (const d of devices) {
          if (b.action === 'extend') activate(req, d, { kind: 'active', months: b.months, templateId: b.templateId });
          else if (b.action === 'activate') activate(req, d, { kind: 'active' });
          else if (b.action === 'expire') activate(req, d, { kind: 'expire' });
          else if (b.action === 'trial') activate(req, d, { kind: 'trial', days: b.days, templateId: b.templateId });
          else if (b.action === 'block') {
            db.prepare("UPDATE devices SET status = 'blocked' WHERE mac = ?").run(d.mac);
            log(req, 'Blocked', d.mac, 'bulk');
          } else if (b.action === 'unblock') {
            // Back to active if it still has time, otherwise it shows the activation screen.
            const st = d.expires_at && d.expires_at > Date.now() ? 'active' : 'inactive';
            db.prepare('UPDATE devices SET status = ? WHERE mac = ?').run(st, d.mac);
            log(req, 'Unblocked', d.mac, 'bulk');
          } else if (b.action === 'delete') {
            db.prepare('DELETE FROM devices WHERE mac = ?').run(d.mac);
            log(req, 'Deleted device', d.mac, `code ${d.code}, bulk`);
          } else {
            throw Object.assign(new Error('Unknown action.'), { status: 400 });
          }
          done++;
        }
      })();
    } catch (e) {
      return res.status(e.status || 400).json({ error: e.message });
    }
    res.json({ ok: true, done });
  });

  // ---- move a customer to a new device: everything goes to the new one, the old one is reset ----
  admin.post('/devices/:mac/move', (req, res) => {
    const from = findDevice(req, res);
    if (!from) return;
    const t = str(req.body?.to, 40);
    const code = t.replace(/\s/g, '');
    const to = /^\d{6}$/.test(code) ? db.prepare('SELECT * FROM devices WHERE code = ?').get(code) : q.device.get(normMac(t) || '');
    if (!to) return res.status(404).json({ error: 'No device with that code or MAC. Open the app on the new device first.' });
    if (to.mac === from.mac) return res.status(400).json({ error: 'That is the same device.' });
    // A reseller can move to their own device or to a new one nobody has activated.
    if (req.reseller && !(to.reseller_id === req.reseller.id || (!to.reseller_id && fresh(to)))) {
      return res.status(403).json({ error: 'That device already belongs to someone else.' });
    }
    // The new device takes the old one's place, also as the main device of its linked TVs.
    const parent = from.parent_mac && from.parent_mac !== to.mac ? from.parent_mac : null;
    db.transaction(() => {
      db.prepare('UPDATE devices SET status = ?, expires_at = ?, name = ?, notes = ?, phone = ?, customer_id = ?, reseller_id = ?, parent_mac = ? WHERE mac = ?')
        .run(from.status, from.expires_at, from.name, from.notes, from.phone, from.customer_id, from.reseller_id, parent, to.mac);
      db.prepare('UPDATE devices SET parent_mac = ? WHERE parent_mac = ? AND mac <> ?').run(to.mac, from.mac, to.mac);
      db.prepare('UPDATE playlists SET mac = ? WHERE mac = ?').run(to.mac, from.mac);
      db.prepare('UPDATE messages SET mac = ? WHERE mac = ?').run(to.mac, from.mac);
      db.prepare("UPDATE devices SET status = 'inactive', expires_at = NULL, name = '', notes = '', phone = '', customer_id = NULL, parent_mac = NULL WHERE mac = ?").run(from.mac);
    })();
    log(req, 'Moved to another device', from.mac, `to ${to.code} (${to.mac})`);
    log(req, 'Moved from another device', to.mac, `from ${from.code} (${from.mac})`);
    res.json(deviceOut(q.device.get(to.mac)));
  });

  // ---- linked devices: other TVs of the same customer use this device's subscription and playlists ----
  const byCodeOrMac = (t) => {
    const code = str(t, 40).replace(/\s/g, '');
    return /^\d{6}$/.test(code) ? db.prepare('SELECT * FROM devices WHERE code = ?').get(code) : q.device.get(normMac(t) || '');
  };
  admin.post('/devices/:mac/links', (req, res) => {
    let main = findDevice(req, res);
    if (!main) return;
    if (main.parent_mac) main = q.device.get(main.parent_mac);
    const other = byCodeOrMac(req.body?.code);
    if (!other || !mine(req, other)) return res.status(404).json({ error: 'No device with that code. Open the app on the other TV and read its code.' });
    if (other.mac === main.mac) return res.status(400).json({ error: 'That is this device.' });
    if (other.parent_mac === main.mac) return res.status(400).json({ error: 'Already linked.' });
    db.transaction(() => {
      // Its own linked devices move along, so there is only ever one main device.
      db.prepare('UPDATE devices SET parent_mac = ? WHERE parent_mac = ?').run(main.mac, other.mac);
      db.prepare('UPDATE devices SET parent_mac = ?, customer_id = COALESCE(customer_id, ?) WHERE mac = ?').run(main.mac, main.customer_id, other.mac);
    })();
    log(req, 'Linked device', main.mac, `${other.code} (${other.model || other.mac})`);
    log(req, 'Linked to device', other.mac, main.code);
    res.json(deviceOut(q.device.get(other.mac)));
  });
  admin.delete('/devices/:mac/links/:other', (req, res) => {
    const main = findDevice(req, res);
    if (!main) return;
    const other = q.device.get(normMac(req.params.other) || '');
    if (!other || other.parent_mac !== main.mac) return res.status(404).json({ error: 'Not linked.' });
    // On its own again: it shows the code screen until it is activated.
    db.prepare("UPDATE devices SET parent_mac = NULL, status = 'inactive', expires_at = NULL WHERE mac = ?").run(other.mac);
    log(req, 'Unlinked device', main.mac, other.code);
    log(req, 'Unlinked from device', other.mac, main.code);
    res.json({ ok: true });
  });

  // ---- resellers: claim a new device by the code on its screen ----
  admin.post('/devices/claim', (req, res) => {
    const key = 'claim:' + (req.reseller?.id || 'admin');
    if (tooMany(key)) return res.status(429).json({ error: 'Too many wrong codes. Wait 15 minutes.' });
    const code = str(req.body?.code, 20).replace(/\D/g, '');
    const d = code.length === 6 ? db.prepare('SELECT * FROM devices WHERE code = ?').get(code) : null;
    if (!d || (req.reseller && d.reseller_id && d.reseller_id !== req.reseller.id)) {
      failures.get(key).push(Date.now());
      return res.status(404).json({ error: 'No device with that code. Open the app on the TV and read the 6-digit code on the screen.' });
    }
    if (req.reseller && d.reseller_id !== req.reseller.id) {
      if (!fresh(d)) {
        failures.get(key).push(Date.now());
        return res.status(403).json({ error: 'That device is already activated by someone else.' });
      }
      db.prepare('UPDATE devices SET reseller_id = ? WHERE mac = ?').run(req.reseller.id, d.mac);
      log(req, 'Added device', d.mac, `code ${d.code}`);
    }
    res.json(deviceOut(q.device.get(d.mac)));
  });

  // ---- credits ----
  const creditRows = (rid, limit = 200) => db.prepare('SELECT at, amount, balance, reason, mac FROM credit_log WHERE reseller_id = ? ORDER BY id DESC LIMIT ?').all(rid, limit);
  admin.get('/credits', (req, res) => {
    if (!req.reseller) return res.status(400).json({ error: 'Open a reseller to see their credits.' });
    const r = resellerStmt.get(req.reseller.id);
    res.json({ credits: r.credits, creditsPerMonth: CREDITS_PER_MONTH, log: creditRows(r.id) });
  });

  // ---- reseller accounts (admin only) ----
  const resellerOut = (r) => {
    const n = db.prepare(`SELECT COUNT(*) AS total,
        SUM(CASE WHEN status = 'active' AND (expires_at IS NULL OR expires_at > ?) THEN 1 ELSE 0 END) AS active
      FROM devices WHERE reseller_id = ?`).get(Date.now(), r.id);
    return { id: r.id, username: r.username, name: r.name, phone: r.phone, notes: r.notes, credits: r.credits, active: !!r.active, created: r.created_at, lastLogin: r.last_login, devices: n.total || 0, activeDevices: n.active || 0 };
  };
  const USERNAME = /^[a-z0-9._-]{3,30}$/i;
  admin.get('/resellers', (req, res) => res.json(db.prepare('SELECT * FROM resellers ORDER BY username').all().map(resellerOut)));
  admin.get('/resellers/:id', (req, res) => {
    const r = resellerStmt.get(+req.params.id);
    if (!r) return res.status(404).json({ error: 'No such reseller.' });
    res.json({ ...resellerOut(r), log: creditRows(r.id) });
  });
  admin.post('/resellers', (req, res) => {
    const b = req.body || {};
    const username = str(b.username, 30);
    const pw = str(b.password, 200);
    if (!USERNAME.test(username) || username.toLowerCase() === 'admin') return res.status(400).json({ error: 'The username needs 3 to 30 letters, digits, dots or dashes (not "admin").' });
    if (pw.length < 8) return res.status(400).json({ error: 'The password needs at least 8 characters.' });
    if (db.prepare('SELECT 1 FROM resellers WHERE username = ?').get(username)) return res.status(409).json({ error: 'That username is taken.' });
    const credits = Math.max(0, Math.min(100000, Math.floor(+b.credits) || 0));
    const now = Date.now();
    const id = Number(db.prepare('INSERT INTO resellers (username, name, phone, notes, password_hash, credits, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)')
      .run(username, str(b.name, 100), str(b.phone, 30).replace(/\D/g, ''), str(b.notes, 2000), hashPassword(pw), credits, now).lastInsertRowid);
    if (credits) db.prepare('INSERT INTO credit_log (reseller_id, at, amount, balance, reason) VALUES (?, ?, ?, ?, ?)').run(id, now, credits, credits, 'Starting credits');
    log(req, 'Added reseller', null, `${username}${credits ? `, ${credits} credits` : ''}`);
    res.json(resellerOut(resellerStmt.get(id)));
  });
  admin.patch('/resellers/:id', (req, res) => {
    const r = resellerStmt.get(+req.params.id);
    if (!r) return res.status(404).json({ error: 'No such reseller.' });
    const b = req.body || {};
    const changes = [];
    if (b.password !== undefined) {
      const pw = str(b.password, 200);
      if (pw.length < 8) return res.status(400).json({ error: 'The password needs at least 8 characters.' });
      db.prepare('UPDATE resellers SET password_hash = ? WHERE id = ?').run(hashPassword(pw), r.id);
      changes.push('new password');
    }
    const active = b.active === undefined ? r.active : b.active ? 1 : 0;
    if (active !== r.active) changes.push(active ? 'turned on' : 'turned off');
    db.prepare('UPDATE resellers SET name = ?, phone = ?, notes = ?, active = ? WHERE id = ?').run(
      b.name !== undefined ? str(b.name, 100) : r.name,
      b.phone !== undefined ? str(b.phone, 30).replace(/\D/g, '') : r.phone,
      b.notes !== undefined ? str(b.notes, 2000) : r.notes,
      active, r.id);
    log(req, 'Edited reseller', null, `${r.username}${changes.length ? ': ' + changes.join(', ') : ''}`);
    res.json(resellerOut(resellerStmt.get(r.id)));
  });
  admin.post('/resellers/:id/credits', (req, res) => {
    const r = resellerStmt.get(+req.params.id);
    if (!r) return res.status(404).json({ error: 'No such reseller.' });
    const amount = Math.trunc(+req.body?.amount);
    if (!amount || Math.abs(amount) > 100000) return res.status(400).json({ error: 'Give a number of credits, like 10 (or -5 to take some back).' });
    if (r.credits + amount < 0) return res.status(400).json({ error: `They only have ${r.credits} credits.` });
    const reason = str(req.body?.reason, 200) || (amount > 0 ? 'Credits added' : 'Credits taken back');
    db.transaction(() => {
      db.prepare('UPDATE resellers SET credits = credits + ? WHERE id = ?').run(amount, r.id);
      db.prepare('INSERT INTO credit_log (reseller_id, at, amount, balance, reason) VALUES (?, ?, ?, ?, ?)').run(r.id, Date.now(), amount, r.credits + amount, reason);
    })();
    log(req, amount > 0 ? 'Added credits' : 'Took back credits', null, `${r.username}: ${amount > 0 ? '+' : ''}${amount} (now ${r.credits + amount})`);
    res.json({ ...resellerOut(resellerStmt.get(r.id)), log: creditRows(r.id) });
  });
  admin.delete('/resellers/:id', (req, res) => {
    const r = resellerStmt.get(+req.params.id);
    if (!r) return res.status(404).json({ error: 'No such reseller.' });
    // Their devices and customers stay, and become the admin's.
    db.prepare('DELETE FROM resellers WHERE id = ?').run(r.id);
    log(req, 'Deleted reseller', null, r.username);
    res.json({ ok: true });
  });

  // ---- customers ----
  const customerOut = (c, now = Date.now()) => {
    const devs = db.prepare('SELECT * FROM devices WHERE customer_id = ? ORDER BY created_at').all(c.id).map((d) => deviceFields(d, c, now));
    const live = devs.filter((d) => d.state === 'active' || d.state === 'trial');
    return {
      id: c.id,
      name: c.name,
      phone: c.phone,
      notes: c.notes,
      created: c.created_at,
      devices: devs,
      nextExpiry: live.map((d) => d.expires).filter(Boolean).sort((a, b) => a - b)[0] || null,
    };
  };
  const ownCustomer = (req, id) => {
    const c = db.prepare('SELECT * FROM customers WHERE id = ?').get(+id);
    return c && (!req.reseller || c.reseller_id === req.reseller.id) ? c : null;
  };
  const customerFrom = (b) => ({ name: str(b.name, 100), phone: str(b.phone, 30).replace(/\D/g, ''), notes: str(b.notes, 2000) });
  admin.get('/customers', (req, res) => {
    const term = str(req.query.q, 100);
    const digits = term.replace(/\D/g, '');
    const now = Date.now();
    const rid = req.reseller?.id || 0;
    const rows = db.prepare(`SELECT * FROM customers WHERE (? = '' OR name LIKE ? OR notes LIKE ? OR (length(?) >= 3 AND phone LIKE ?))
      AND (? = 0 OR reseller_id = ?)
      ORDER BY name COLLATE NOCASE LIMIT 5000`).all(term, `%${term}%`, `%${term}%`, digits, `%${digits}%`, rid, rid);
    res.json(rows.map((c) => customerOut(c, now)));
  });
  admin.get('/customers/:id', (req, res) => {
    const c = ownCustomer(req, req.params.id);
    if (!c) return res.status(404).json({ error: 'No such customer.' });
    res.json(customerOut(c));
  });
  admin.post('/customers', (req, res) => {
    const v = customerFrom(req.body || {});
    if (!v.name && !v.phone) return res.status(400).json({ error: 'Give the customer a name or a phone number.' });
    const id = Number(db.prepare('INSERT INTO customers (name, phone, notes, created_at, reseller_id) VALUES (?, ?, ?, ?, ?)')
      .run(v.name, v.phone, v.notes, Date.now(), req.reseller?.id ?? null).lastInsertRowid);
    const mac = req.body?.mac ? normMac(req.body.mac) : null;
    const dev = mac ? q.device.get(mac) : null;
    if (dev && mine(req, dev)) {
      db.prepare('UPDATE devices SET customer_id = ? WHERE mac = ?').run(id, mac);
      log(req, 'Added customer', mac, v.name || v.phone);
    } else {
      log(req, 'Added customer', null, v.name || v.phone);
    }
    res.json(customerOut(db.prepare('SELECT * FROM customers WHERE id = ?').get(id)));
  });
  admin.patch('/customers/:id', (req, res) => {
    const c = ownCustomer(req, req.params.id);
    if (!c) return res.status(404).json({ error: 'No such customer.' });
    const b = req.body || {};
    const v = customerFrom({ name: b.name ?? c.name, phone: b.phone ?? c.phone, notes: b.notes ?? c.notes });
    db.prepare('UPDATE customers SET name = ?, phone = ?, notes = ? WHERE id = ?').run(v.name, v.phone, v.notes, c.id);
    log(req, 'Edited customer', null, v.name || v.phone);
    res.json(customerOut(db.prepare('SELECT * FROM customers WHERE id = ?').get(c.id)));
  });
  admin.delete('/customers/:id', (req, res) => {
    const c = ownCustomer(req, req.params.id);
    if (!c) return res.status(404).json({ error: 'No such customer.' });
    db.prepare('UPDATE devices SET customer_id = NULL WHERE customer_id = ?').run(c.id);
    db.prepare('DELETE FROM customers WHERE id = ?').run(c.id);
    log(req, 'Deleted customer', null, c.name || c.phone);
    res.json({ ok: true });
  });

  // ---- playlist library (reusable playlists for one-click activation) ----
  const templateCols = 'id, name, type, url, server, username, password, created_at AS created';
  admin.get('/templates', (req, res) => {
    const rows = db.prepare(`SELECT ${templateCols} FROM templates ORDER BY name`).all();
    res.json(req.reseller ? rows.map((t) => ({ id: t.id, name: t.name, type: t.type })) : rows);
  });
  // A saved server: a name and host (username and password are typed per customer), or an M3U link.
  const templateFrom = (b) => playlistFrom({ ...b, partial: true });
  admin.post('/templates', (req, res) => {
    try {
      const v = templateFrom(req.body || {});
      const r = db.prepare('INSERT INTO templates (name, type, url, server, username, password, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)')
        .run(v.name, v.type, v.url, v.server, v.username, v.password, Date.now());
      log(req, 'Saved playlist to library', null, v.name);
      res.json({ id: Number(r.lastInsertRowid) });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.put('/templates/:id', (req, res) => {
    try {
      const v = templateFrom(req.body || {});
      db.transaction(() => {
        db.prepare('UPDATE templates SET name = ?, type = ?, url = ?, server = ?, username = ?, password = ? WHERE id = ?')
          .run(v.name, v.type, v.url, v.server, v.username, v.password, +req.params.id);
        // A new host or name reaches every customer on this server; their own logins stay.
        if (v.type === 'XTREAM') {
          db.prepare("UPDATE playlists SET name = ?, server = ?, updated_at = ? WHERE template_id = ? AND type = 'XTREAM'").run(v.name, v.server, Date.now(), +req.params.id);
        } else {
          db.prepare("UPDATE playlists SET name = ?, url = ?, updated_at = ? WHERE template_id = ? AND type = 'M3U'").run(v.name, v.url, Date.now(), +req.params.id);
        }
      })();
      log(req, 'Edited library playlist', null, v.name);
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.delete('/templates/:id', (req, res) => {
    db.prepare('DELETE FROM templates WHERE id = ?').run(+req.params.id);
    if (getSettings(db).defaultTemplate === +req.params.id) setSettings(db, { defaultTemplate: null });
    log(req, 'Deleted library playlist');
    res.json({ ok: true });
  });

  // ---- playlists ----
  function playlistFrom(b) {
    const v = { name: str(b.name, 60) || 'VIP', type: b.type === 'M3U' ? 'M3U' : 'XTREAM', url: '', server: '', username: '', password: '' };
    if (v.type === 'XTREAM') {
      v.server = str(b.server, 300).replace(/\/+$/, '');
      if (v.server && !/^https?:\/\//i.test(v.server)) v.server = 'http://' + v.server;
      v.username = str(b.username, 200);
      v.password = str(b.password, 200);
      if (!httpUrl(v.server)) throw new Error('Fill in the server address, like http://line.example.com:8080');
      if (!b.partial && (!v.username || !v.password)) throw new Error('Fill in the username and password.');
    } else {
      v.url = str(b.url, 2000);
      if (!httpUrl(v.url)) throw new Error('The M3U link must start with http:// or https://');
    }
    return v;
  }

  admin.post('/devices/:mac/playlists', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    try {
      const v = playlistFrom(req.body || {});
      db.prepare('INSERT INTO playlists (mac, name, type, url, server, username, password, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)')
        .run(d.mac, v.name, v.type, v.url, v.server, v.username, v.password, Date.now());
      log(req, 'Added playlist', d.mac, v.name);
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });

  admin.put('/playlists/:id', (req, res) => {
    try {
      const v = playlistFrom(req.body || {});
      const row = db.prepare('SELECT mac, template_id FROM playlists WHERE id = ?').get(+req.params.id);
      if (!row || !mine(req, q.device.get(row.mac))) return res.status(404).json({ error: 'No such playlist.' });
      if (req.reseller && row.template_id) return res.status(403).json({ error: 'This playlist comes from your provider. Remove it and add your own instead.' });
      db.prepare('UPDATE playlists SET name = ?, type = ?, url = ?, server = ?, username = ?, password = ?, updated_at = ? WHERE id = ?')
        .run(v.name, v.type, v.url, v.server, v.username, v.password, Date.now(), +req.params.id);
      log(req, 'Changed playlist', row.mac, v.name);
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });

  admin.delete('/playlists/:id', (req, res) => {
    const row = db.prepare('SELECT mac, name FROM playlists WHERE id = ?').get(+req.params.id);
    if (row && !mine(req, q.device.get(row.mac))) return res.status(404).json({ error: 'No such playlist.' });
    db.prepare('DELETE FROM playlists WHERE id = ?').run(+req.params.id);
    if (row) log(req, 'Removed playlist', row.mac, row.name);
    res.json({ ok: true });
  });

  // ---- messages ----
  admin.get('/messages', (req, res) => {
    res.json(db.prepare('SELECT id, title, body, created_at AS created, expires_at AS expires FROM messages WHERE mac IS NULL ORDER BY id DESC').all());
  });
  admin.post('/messages', (req, res) => {
    const b = req.body || {};
    const title = str(b.title, 80);
    if (!title) return res.status(400).json({ error: 'Give the message a title.' });
    if (Array.isArray(b.macs)) {
      const macs = [...new Set(b.macs.map(normMac).filter(Boolean))].map((m) => q.device.get(m)).filter((d) => d && mine(req, d));
      if (!macs.length) return res.status(400).json({ error: 'Choose at least one device.' });
      const ins = db.prepare('INSERT INTO messages (mac, title, body, created_at, expires_at) VALUES (?, ?, ?, ?, ?)');
      const now = Date.now();
      db.transaction(() => {
        for (const d of macs) {
          ins.run(d.mac, title, str(b.body, 1000), now, +b.expires || null);
          // Its linked TVs get it too.
          for (const l of db.prepare('SELECT mac FROM devices WHERE parent_mac = ?').all(d.mac)) {
            if (!macs.some((x) => x.mac === l.mac)) ins.run(l.mac, title, str(b.body, 1000), now, +b.expires || null);
          }
        }
      })();
      log(req, `Sent message to ${macs.length} ${macs.length === 1 ? 'device' : 'devices'}`, null, title);
      return res.json({ ok: true, sent: macs.length });
    }
    let mac = null;
    if (b.mac) {
      mac = normMac(b.mac);
      const dev = mac ? q.device.get(mac) : null;
      if (!dev || !mine(req, dev)) return res.status(404).json({ error: 'No such device.' });
    } else if (req.reseller) {
      return res.status(403).json({ error: 'Only the admin can message every device.' });
    }
    db.prepare('INSERT INTO messages (mac, title, body, created_at, expires_at) VALUES (?, ?, ?, ?, ?)')
      .run(mac, title, str(b.body, 1000), Date.now(), +b.expires || null);
    log(req, mac ? 'Sent message' : 'Sent message to every device', mac, title);
    res.json({ ok: true });
  });
  admin.delete('/messages/:id', (req, res) => {
    const m = db.prepare('SELECT mac, title FROM messages WHERE id = ?').get(+req.params.id);
    if (req.reseller && (!m || !m.mac || !mine(req, q.device.get(m.mac)))) return res.status(404).json({ error: 'No such message.' });
    db.prepare('DELETE FROM messages WHERE id = ?').run(+req.params.id);
    if (m) log(req, 'Deleted message', m.mac, m.title);
    res.json({ ok: true });
  });

  // ---- offers ----
  const offerFrom = (b) => {
    const v = { title: str(b.title, 80), body: str(b.body, 1000), image: str(b.image, 1000), link: str(b.link, 200), active: b.active ? 1 : 0 };
    if (!v.title) throw new Error('Give the offer a title.');
    if (v.image && !httpUrl(v.image)) throw new Error('The image link must start with http:// or https://');
    return v;
  };
  admin.get('/offers', (req, res) => {
    res.json(db.prepare('SELECT id, title, body, image, link, active, created_at AS created FROM offers ORDER BY id DESC').all());
  });
  admin.post('/offers', (req, res) => {
    try {
      const v = offerFrom(req.body || {});
      db.prepare('INSERT INTO offers (title, body, image, link, active, created_at) VALUES (?, ?, ?, ?, ?, ?)')
        .run(v.title, v.body, v.image, v.link, v.active, Date.now());
      log(req, 'Added offer', null, v.title);
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.put('/offers/:id', (req, res) => {
    try {
      const v = offerFrom(req.body || {});
      db.prepare('UPDATE offers SET title = ?, body = ?, image = ?, link = ?, active = ? WHERE id = ?')
        .run(v.title, v.body, v.image, v.link, v.active, +req.params.id);
      log(req, 'Edited offer', null, v.title);
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.delete('/offers/:id', (req, res) => {
    db.prepare('DELETE FROM offers WHERE id = ?').run(+req.params.id);
    log(req, 'Deleted offer');
    res.json({ ok: true });
  });

  // ---- settings and update ----
  admin.get('/settings', (req, res) => {
    const s = publicSettings();
    if (!req.reseller) return res.json(s);
    res.json({ defaultTrialDays: Math.min(7, s.defaultTrialDays), defaultMonths: s.defaultMonths, defaultTemplate: s.defaultTemplate, whatsapp: req.reseller.phone, creditsPerMonth: CREDITS_PER_MONTH });
  });
  admin.put('/settings', (req, res) => {
    const b = req.body || {};
    const v = {};
    if (b.newDevices !== undefined) v.newDevices = ['trial', 'locked', 'free'].includes(b.newDevices) ? b.newDevices : 'locked';
    if (b.trialDays !== undefined) v.trialDays = Math.max(1, Math.min(90, +b.trialDays || 7));
    if (b.support !== undefined) v.support = str(b.support, 200);
    if (b.whatsapp !== undefined) v.whatsapp = str(b.whatsapp, 30).replace(/\D/g, '');
    if (b.defaultTrialDays !== undefined) v.defaultTrialDays = [1, 3, 7].includes(+b.defaultTrialDays) ? +b.defaultTrialDays : 3;
    if (b.defaultMonths !== undefined) v.defaultMonths = [1, 3, 6, 12].includes(+b.defaultMonths) ? +b.defaultMonths : 12;
    if (b.defaultTemplate !== undefined) v.defaultTemplate = b.defaultTemplate ? +b.defaultTemplate : null;
    if (b.update !== undefined) {
      if (b.update === null) v.update = null;
      else {
        const u = b.update;
        const code = Math.floor(+u.versionCode);
        const apk = str(u.apk, 1000);
        if (!code || code < 1 || !/^https?:\/\//i.test(apk)) return res.status(400).json({ error: 'Fill in the version code and the APK link.' });
        v.update = { versionCode: code, versionName: str(u.versionName, 40) || String(code), apk, notes: str(u.notes, 2000), force: !!u.force };
      }
    }
    setSettings(db, v);
    log(req, v.update !== undefined ? (v.update ? `Published app update ${v.update.versionName}` : 'Stopped the app update') : 'Changed settings', null, Object.keys(v).filter((k) => k !== 'update').join(', '));
    res.json(publicSettings());
  });

  // Newest GitHub build, to fill in the update form.
  admin.get('/github-latest', async (req, res) => {
    const repo = process.env.GITHUB_REPO || 'excelsiorvip/vip-player';
    try {
      const r = await fetch(`https://github.com/${repo}/releases/download/latest/version.json`, { redirect: 'follow' });
      if (!r.ok) throw new Error(`GitHub answered ${r.status}`);
      const j = await r.json();
      res.json({ versionCode: j.versionCode, versionName: j.versionName, apk: j.apk || `https://github.com/${repo}/releases/download/latest/VIP-Player.apk` });
    } catch (e) {
      res.status(502).json({ error: `Could not read the newest GitHub build: ${e.message}` });
    }
  });

  app.use('/admin/api', admin);
  app.get('/health', (req, res) => res.json({ ok: true }));
  app.use(express.static(path.join(here, '..', 'public'), { index: 'index.html', maxAge: '1h' }));
  app.use('/api', (req, res) => res.status(404).json({ error: 'not_found' }));
  app.use((err, req, res, _next) => {
    console.error(err);
    res.status(err.status || 500).json({ error: err.expose ? err.message : 'Server error' });
  });
  return { app, db };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const dataDir = process.env.DATA_DIR || path.join(here, '..', 'data');
  const { app, db } = createApp({
    dataDir,
    adminPassword: process.env.ADMIN_PASSWORD,
    sessionSecret: process.env.SESSION_SECRET,
    trustProxy: process.env.TRUST_PROXY === '1',
  });
  const port = +process.env.PORT || 3000;
  app.listen(port, () => console.log(`VIP panel listening on :${port}`));
  scheduleBackups(db, dataDir, (e) => console.error('Backup failed:', e));
}
