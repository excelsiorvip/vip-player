// VIP Player panel server: the admin panel (public/) and the API the app calls.
//
//   POST /api/v1/hello         the app checks in: returns status, playlists, offers, messages, update
//   /admin/api/*               the admin panel (session cookie)
//
// Configuration (environment): PORT (3000), DATA_DIR (./data), ADMIN_PASSWORD (first start only),
// SESSION_SECRET (random string), TRUST_PROXY (1 behind Caddy).

import express from 'express';
import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { openDb, getSettings, setSettings, newCode } from './db.js';

const DAY = 86400000;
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
    offers: db.prepare('SELECT id, title, body, image, link FROM offers WHERE active = 1 ORDER BY id DESC'),
    messages: db.prepare(`SELECT id, title, body, created_at AS created FROM messages
      WHERE (mac IS NULL OR mac = ?) AND (expires_at IS NULL OR expires_at > ?) ORDER BY id`),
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
    const state = deviceState(d, now);
    const locked = state === 'blocked' || state === 'inactive' || state === 'expired';
    const clientCode = +b.versionCode || 0;
    const update = s.update && s.update.versionCode > clientCode ? s.update : null;
    res.set('Cache-Control', 'no-store').json({
      mac,
      code: d.code,
      name: d.name,
      state,
      locked,
      expires: d.expires_at,
      support: s.support,
      whatsapp: s.whatsapp,
      // A locked device gets no playlists.
      playlists: locked ? [] : q.playlists.all(mac),
      offers: q.offers.all(),
      messages: q.messages.all(mac, now),
      update,
      serverTime: now,
    });
  });

  // ---------------- admin auth ----------------
  const sign = (payload) => crypto.createHmac('sha256', secret + adminHash()).update(payload).digest('base64url');
  const makeToken = () => {
    const payload = Buffer.from(JSON.stringify({ exp: Date.now() + 30 * DAY })).toString('base64url');
    return `${payload}.${sign(payload)}`;
  };
  const validToken = (t) => {
    const [payload, sig] = String(t || '').split('.');
    if (!payload || !sig || !safeEq(sig, sign(payload))) return false;
    try { return JSON.parse(Buffer.from(payload, 'base64url').toString()).exp > Date.now(); } catch { return false; }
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
    if (!checkPassword(str(req.body?.password, 200), adminHash())) {
      failures.get(ip).push(Date.now());
      return res.status(401).json({ error: 'Wrong password.' });
    }
    failures.delete(ip);
    setCookie(req, res, makeToken(), 30 * 86400);
    res.json({ ok: true });
  });
  admin.post('/logout', (req, res) => {
    setCookie(req, res, '', 0);
    res.json({ ok: true });
  });
  admin.use((req, res, next) => (validToken(cookie(req)) ? next() : res.status(401).json({ error: 'Sign in again.' })));

  admin.get('/me', (req, res) => res.json({ ok: true }));
  admin.post('/password', (req, res) => {
    const pw = str(req.body?.password, 200);
    if (pw.length < 8) return res.status(400).json({ error: 'Use at least 8 characters.' });
    setSettings(db, { _adminHash: hashPassword(pw) });
    setCookie(req, res, makeToken(), 30 * 86400);
    res.json({ ok: true });
  });

  // ---- stats and devices ----
  const deviceOut = (d, now = Date.now()) => ({
    mac: d.mac,
    code: d.code,
    name: d.name,
    phone: d.phone || '',
    notes: d.notes,
    status: d.status,
    state: deviceState(d, now),
    expires: d.expires_at,
    model: d.model,
    version: d.app_version,
    ip: d.ip,
    created: d.created_at,
    lastSeen: d.last_seen,
    playlists: d.playlist_count ?? undefined,
  });

  admin.get('/stats', (req, res) => {
    const now = Date.now();
    const rows = db.prepare('SELECT status, expires_at, last_seen, created_at FROM devices').all();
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
    res.json(out);
  });

  admin.get('/devices', (req, res) => {
    let term = str(req.query.q, 100);
    if (/^\d{3}\s?\d{3}$/.test(term)) term = term.replace(/\s/g, '');
    const filter = str(req.query.state, 20);
    const now = Date.now();
    let rows = db.prepare(`SELECT d.*, (SELECT COUNT(*) FROM playlists p WHERE p.mac = d.mac) AS playlist_count
      FROM devices d WHERE (? = '' OR d.code = ? OR d.mac LIKE ? OR REPLACE(d.mac, ':', '') LIKE ? OR d.name LIKE ? OR d.notes LIKE ? OR (? <> '' AND d.phone LIKE ?))
      ORDER BY COALESCE(d.last_seen, d.created_at) DESC LIMIT 2000`)
      .all(term, term, `%${term}%`, `%${term.replace(/[:\-\s]/g, '')}%`, `%${term}%`, `%${term}%`, term.replace(/\D/g, ''), `%${term.replace(/\D/g, '')}%`)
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
    res.json(deviceOut(q.device.get(mac)));
  });

  const findDevice = (req, res) => {
    const d = q.device.get(normMac(req.params.mac) || '');
    if (!d) res.status(404).json({ error: 'No such device.' });
    return d;
  };

  admin.get('/devices/:mac', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    res.json({
      ...deviceOut(d),
      playlists: q.playlists.all(d.mac),
      messages: db.prepare('SELECT id, title, body, created_at AS created, expires_at AS expires FROM messages WHERE mac = ? ORDER BY id DESC').all(d.mac),
    });
  });

  admin.patch('/devices/:mac', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    const b = req.body || {};
    const status = ['trial', 'active', 'inactive', 'blocked'].includes(b.status) ? b.status : d.status;
    const expires = b.expires === undefined ? d.expires_at : b.expires === null ? null : +b.expires || null;
    const phone = b.phone !== undefined ? str(b.phone, 30).replace(/\D/g, '') : d.phone;
    db.prepare('UPDATE devices SET name = ?, notes = ?, phone = ?, status = ?, expires_at = ? WHERE mac = ?')
      .run(b.name !== undefined ? str(b.name, 100) : d.name, b.notes !== undefined ? str(b.notes, 2000) : d.notes, phone, status, expires, d.mac);
    res.json(deviceOut(q.device.get(d.mac)));
  });

  admin.delete('/devices/:mac', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    db.prepare('DELETE FROM devices WHERE mac = ?').run(d.mac);
    res.json({ ok: true });
  });

  // ---- one-click activation ----
  // { kind: 'trial', days } or { kind: 'active', months }, plus an optional library playlist.
  admin.post('/devices/:mac/activate', (req, res) => {
    const d = findDevice(req, res);
    if (!d) return;
    const b = req.body || {};
    const now = Date.now();
    let status;
    let expires;
    if (b.kind === 'trial') {
      const days = Math.max(1, Math.min(90, Math.floor(+b.days) || 3));
      status = 'trial';
      expires = now + days * DAY;
    } else if (b.kind === 'active') {
      const months = Math.max(1, Math.min(60, Math.floor(+b.months) || 12));
      // Renewing an active device adds to its current end date.
      const base = d.status === 'active' && d.expires_at && d.expires_at > now ? d.expires_at : now;
      const e = new Date(base);
      e.setMonth(e.getMonth() + months);
      status = 'active';
      expires = e.getTime();
    } else {
      return res.status(400).json({ error: 'Choose a trial or an activation.' });
    }
    let template = null;
    if (b.templateId) {
      template = db.prepare('SELECT * FROM templates WHERE id = ?').get(+b.templateId);
      if (!template) return res.status(404).json({ error: 'That playlist is no longer in the library.' });
    }
    db.transaction(() => {
      db.prepare('UPDATE devices SET status = ?, expires_at = ? WHERE mac = ?').run(status, expires, d.mac);
      if (template && !db.prepare('SELECT 1 FROM playlists WHERE mac = ? AND template_id = ?').get(d.mac, template.id)) {
        db.prepare(`INSERT INTO playlists (mac, name, type, url, server, username, password, updated_at, template_id)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`)
          .run(d.mac, template.name, template.type, template.url, template.server, template.username, template.password, now, template.id);
      }
    })();
    res.json(deviceOut(q.device.get(d.mac)));
  });

  // ---- playlist library (reusable playlists for one-click activation) ----
  const templateCols = 'id, name, type, url, server, username, password, created_at AS created';
  admin.get('/templates', (req, res) => res.json(db.prepare(`SELECT ${templateCols} FROM templates ORDER BY name`).all()));
  admin.post('/templates', (req, res) => {
    try {
      const v = playlistFrom(req.body || {});
      const r = db.prepare('INSERT INTO templates (name, type, url, server, username, password, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)')
        .run(v.name, v.type, v.url, v.server, v.username, v.password, Date.now());
      res.json({ id: Number(r.lastInsertRowid) });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.put('/templates/:id', (req, res) => {
    try {
      const v = playlistFrom(req.body || {});
      db.prepare('UPDATE templates SET name = ?, type = ?, url = ?, server = ?, username = ?, password = ? WHERE id = ?')
        .run(v.name, v.type, v.url, v.server, v.username, v.password, +req.params.id);
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.delete('/templates/:id', (req, res) => {
    db.prepare('DELETE FROM templates WHERE id = ?').run(+req.params.id);
    if (getSettings(db).defaultTemplate === +req.params.id) setSettings(db, { defaultTemplate: null });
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
      if (!httpUrl(v.server) || !v.username || !v.password) throw new Error('Fill in the server, username and password.');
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
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });

  admin.put('/playlists/:id', (req, res) => {
    try {
      const v = playlistFrom(req.body || {});
      const r = db.prepare('UPDATE playlists SET name = ?, type = ?, url = ?, server = ?, username = ?, password = ?, updated_at = ? WHERE id = ?')
        .run(v.name, v.type, v.url, v.server, v.username, v.password, Date.now(), +req.params.id);
      if (!r.changes) return res.status(404).json({ error: 'No such playlist.' });
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });

  admin.delete('/playlists/:id', (req, res) => {
    db.prepare('DELETE FROM playlists WHERE id = ?').run(+req.params.id);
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
    let mac = null;
    if (b.mac) {
      mac = normMac(b.mac);
      if (!mac || !q.device.get(mac)) return res.status(404).json({ error: 'No such device.' });
    }
    db.prepare('INSERT INTO messages (mac, title, body, created_at, expires_at) VALUES (?, ?, ?, ?, ?)')
      .run(mac, title, str(b.body, 1000), Date.now(), +b.expires || null);
    res.json({ ok: true });
  });
  admin.delete('/messages/:id', (req, res) => {
    db.prepare('DELETE FROM messages WHERE id = ?').run(+req.params.id);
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
      res.json({ ok: true });
    } catch (e) {
      res.status(400).json({ error: e.message });
    }
  });
  admin.delete('/offers/:id', (req, res) => {
    db.prepare('DELETE FROM offers WHERE id = ?').run(+req.params.id);
    res.json({ ok: true });
  });

  // ---- settings and update ----
  admin.get('/settings', (req, res) => res.json(publicSettings()));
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
  const { app } = createApp({
    dataDir: process.env.DATA_DIR || path.join(here, '..', 'data'),
    adminPassword: process.env.ADMIN_PASSWORD,
    sessionSecret: process.env.SESSION_SECRET,
    trustProxy: process.env.TRUST_PROXY === '1',
  });
  const port = +process.env.PORT || 3000;
  app.listen(port, () => console.log(`VIP panel listening on :${port}`));
}
