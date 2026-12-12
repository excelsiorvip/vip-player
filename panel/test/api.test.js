import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createApp, normMac } from '../src/server.js';
import { codeAt, stepOf, base32Decode, base32Encode } from '../src/totp.js';

async function start() {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'vip-panel-'));
  const { app } = createApp({ dataDir, adminPassword: 'secret-pass', sessionSecret: 'x' });
  const server = app.listen(0);
  await new Promise((r) => server.once('listening', r));
  const base = `http://127.0.0.1:${server.address().port}`;
  let cookie = '';
  const call = async (p, method = 'GET', body) => {
    const r = await fetch(base + p, {
      method,
      headers: { 'Content-Type': 'application/json', cookie },
      body: body === undefined ? (method === 'GET' ? undefined : '{}') : JSON.stringify(body),
    });
    const sc = r.headers.get('set-cookie');
    if (sc) cookie = sc.split(';')[0];
    return { status: r.status, body: await r.json() };
  };
  return { server, call, base, dataDir, cookie: () => cookie, setCookie: (c) => (cookie = c) };
}

const hello = (mac, extra = {}) => ({ mac, secret: 'device-secret-0123456789', model: 'Test TV', version: '0.4.40', versionCode: 140, ...extra });

test('normMac', () => {
  assert.equal(normMac('4a7f219c0be3'), '4A:7F:21:9C:0B:E3');
  assert.equal(normMac('4A-7F-21-9C-0B-E3'), '4A:7F:21:9C:0B:E3');
  assert.equal(normMac('123'), null);
});

test('device check-in, trial, playlists, lock, update', async () => {
  const { server, call } = await start();
  try {
    // Trial mode: a new device registers itself on a trial.
    let r = await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    await call('/admin/api/settings', 'PUT', { newDevices: 'trial' });
    await call('/admin/api/logout', 'POST');
    r = await call('/api/v1/hello', 'POST', hello('4A:7F:21:9C:0B:E3'));
    assert.match(r.body.code, /^\d{6}$/);
    assert.equal(r.status, 200);
    assert.equal(r.body.state, 'trial');
    assert.equal(r.body.locked, false);
    assert.ok(r.body.expires > Date.now() + 6 * 86400000);

    // Another install cannot take over the MAC.
    r = await call('/api/v1/hello', 'POST', hello('4A:7F:21:9C:0B:E3', { secret: 'another-secret-0123456789' }));
    assert.equal(r.status, 409);

    // Admin endpoints need a session.
    r = await call('/admin/api/devices');
    assert.equal(r.status, 401);
    r = await call('/admin/api/login', 'POST', { password: 'wrong' });
    assert.equal(r.status, 401);
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    assert.equal(r.status, 200);

    r = await call('/admin/api/devices');
    assert.equal(r.body.length, 1);
    assert.equal(r.body[0].model, 'Test TV');

    // Activate and assign a playlist.
    r = await call('/admin/api/devices/4A7F219C0BE3', 'PATCH', { status: 'active', expires: Date.now() + 30 * 86400000, name: 'Ali' });
    assert.equal(r.body.state, 'active');
    r = await call('/admin/api/devices/4A7F219C0BE3/playlists', 'POST', { type: 'XTREAM', name: 'VIP', server: 'host.tv:8080', username: 'u', password: 'p' });
    assert.equal(r.status, 200);
    r = await call('/admin/api/devices/4A7F219C0BE3/playlists', 'POST', { type: 'M3U', name: 'Bad', url: 'ftp://x' });
    assert.equal(r.status, 400);

    await call('/admin/api/offers', 'POST', { title: 'Black Friday', body: '12 months for 10', active: true });
    await call('/admin/api/messages', 'POST', { title: 'Hello all', body: 'Welcome' });
    await call('/admin/api/messages', 'POST', { mac: '4A:7F:21:9C:0B:E3', title: 'Just you', body: 'Hi' });
    await call('/admin/api/settings', 'PUT', { update: { versionCode: 150, versionName: '0.4.50', apk: 'https://example.com/a.apk', force: true } });

    r = await call('/api/v1/hello', 'POST', hello('4A:7F:21:9C:0B:E3'));
    assert.equal(r.body.state, 'active');
    assert.equal(r.body.name, 'Ali');
    assert.equal(r.body.playlists.length, 1);
    assert.equal(r.body.playlists[0].server, 'http://host.tv:8080');
    assert.equal(r.body.offers.length, 1);
    assert.equal(r.body.messages.length, 2);
    assert.equal(r.body.update.versionCode, 150);
    assert.equal(r.body.update.force, true);

    // Up-to-date apps get no update; another device does not see the private message.
    r = await call('/api/v1/hello', 'POST', hello('00:11:22:33:44:55', { versionCode: 150 }));
    assert.equal(r.body.update, null);
    assert.equal(r.body.messages.length, 1);

    // Expired and blocked devices are locked and get no playlists.
    await call('/admin/api/devices/4A:7F:21:9C:0B:E3', 'PATCH', { expires: Date.now() - 1000 });
    r = await call('/api/v1/hello', 'POST', hello('4A:7F:21:9C:0B:E3'));
    assert.equal(r.body.state, 'expired');
    assert.equal(r.body.locked, true);
    assert.equal(r.body.playlists.length, 0);
    await call('/admin/api/devices/4A:7F:21:9C:0B:E3', 'PATCH', { status: 'blocked', expires: null });
    r = await call('/api/v1/hello', 'POST', hello('4A:7F:21:9C:0B:E3'));
    assert.equal(r.body.state, 'blocked');

    // "Locked" mode for new devices.
    await call('/admin/api/settings', 'PUT', { newDevices: 'locked' });
    r = await call('/api/v1/hello', 'POST', hello('AA:BB:CC:DD:EE:FF'));
    assert.equal(r.body.state, 'inactive');
    assert.equal(r.body.locked, true);

    r = await call('/admin/api/stats');
    assert.equal(r.body.total, 3);

    // Password change invalidates the old password.
    await call('/admin/api/password', 'POST', { password: 'new-password-1' });
    await call('/admin/api/logout', 'POST');
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    assert.equal(r.status, 401);
    r = await call('/admin/api/login', 'POST', { password: 'new-password-1' });
    assert.equal(r.status, 200);
  } finally {
    server.close();
  }
});

test('activation code flow', async () => {
  const { server, call } = await start();
  try {
    // Default: new devices wait for activation and get a code.
    let r = await call('/api/v1/hello', 'POST', hello('0A:00:00:00:00:01'));
    assert.equal(r.body.state, 'inactive');
    assert.equal(r.body.locked, true);
    const code = r.body.code;
    assert.match(code, /^\d{6}$/);

    await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    await call('/admin/api/settings', 'PUT', { whatsapp: '+44 7700 900123', defaultTrialDays: 7 });
    let s = await call('/admin/api/settings');
    assert.equal(s.body.whatsapp, '447700900123');
    assert.equal(s.body.defaultTrialDays, 7);

    // Search by code, with or without a space.
    r = await call('/admin/api/devices?q=' + encodeURIComponent(code.slice(0, 3) + ' ' + code.slice(3)));
    assert.equal(r.body.length, 1);
    assert.equal(r.body[0].mac, '0A:00:00:00:00:01');

    const t = await call('/admin/api/templates', 'POST', { type: 'M3U', name: 'VIP', url: 'http://x.tv/get.php?u=1' });
    assert.ok(t.body.id);

    // Trial with the library playlist.
    r = await call('/admin/api/devices/0A:00:00:00:00:01/activate', 'POST', { kind: 'trial', days: 3, templateId: t.body.id });
    assert.equal(r.body.state, 'trial');
    r = await call('/api/v1/hello', 'POST', hello('0A:00:00:00:00:01'));
    assert.equal(r.body.locked, false);
    assert.equal(r.body.whatsapp, '447700900123');
    assert.equal(r.body.playlists.length, 1);

    // Activate for 12 months, then renew 1 month: adds to the end date, no duplicate playlist.
    r = await call('/admin/api/devices/0A:00:00:00:00:01/activate', 'POST', { kind: 'active', months: 12, templateId: t.body.id });
    const e1 = r.body.expires;
    assert.ok(e1 > Date.now() + 360 * 86400000);
    r = await call('/admin/api/devices/0A:00:00:00:00:01/activate', 'POST', { kind: 'active', months: 1 });
    assert.ok(r.body.expires > e1 + 27 * 86400000);
    r = await call('/admin/api/devices/0A:00:00:00:00:01');
    assert.equal(r.body.playlists.length, 1);

    // Phone, search by phone, filters and dashboard numbers.
    await call('/admin/api/devices/0A:00:00:00:00:01', 'PATCH', { phone: '+44 7700 900999' });
    r = await call('/admin/api/devices?q=900999');
    assert.equal(r.body.length, 1);
    assert.equal(r.body[0].phone, '447700900999');
    await call('/api/v1/hello', 'POST', hello('0A:00:00:00:00:02'));
    r = await call('/admin/api/devices?state=inactive');
    assert.deepEqual(r.body.map((d) => d.mac), ['0A:00:00:00:00:02']);
    await call('/admin/api/devices/0A:00:00:00:00:01', 'PATCH', { expires: Date.now() + 2 * 86400000 });
    r = await call('/admin/api/devices?state=expiring');
    assert.equal(r.body.length, 1);
    r = await call('/admin/api/stats');
    assert.equal(r.body.pending, 1);
    assert.equal(r.body.expiring, 1);
    assert.equal(r.body.newPerDay.length, 14);
    assert.equal(r.body.newPerDay[13].count, 2);
  } finally {
    server.close();
  }
});

test('customers, bulk actions, moving a device, activity log', async () => {
  const { server, call } = await start();
  try {
    for (const m of ['0B:00:00:00:00:01', '0B:00:00:00:00:02', '0B:00:00:00:00:03']) await call('/api/v1/hello', 'POST', hello(m));
    await call('/admin/api/login', 'POST', { password: 'secret-pass' });

    // One customer with two devices; search finds both by the customer's phone.
    let c = await call('/admin/api/customers', 'POST', { name: 'Ali', phone: '+212 600 123456', mac: '0B:00:00:00:00:01' });
    assert.equal(c.body.devices.length, 1);
    await call('/admin/api/devices/0B:00:00:00:00:02', 'PATCH', { customerId: c.body.id });
    c = await call(`/admin/api/customers/${c.body.id}`);
    assert.equal(c.body.devices.length, 2);
    let r = await call('/admin/api/devices?q=600123');
    assert.equal(r.body.length, 2);
    assert.equal(r.body[0].customerName, 'Ali');
    assert.equal(r.body[0].phone, '212600123456');

    // Bulk: activate two for 3 months, then block one.
    r = await call('/admin/api/devices/bulk', 'POST', { macs: ['0B:00:00:00:00:01', '0B:00:00:00:00:02'], action: 'extend', months: 3 });
    assert.equal(r.body.done, 2);
    r = await call('/admin/api/devices?state=active');
    assert.equal(r.body.length, 2);
    await call('/admin/api/devices/bulk', 'POST', { macs: ['0B:00:00:00:00:02'], action: 'block' });
    r = await call('/admin/api/devices/0B:00:00:00:00:02');
    assert.equal(r.body.state, 'blocked');

    // Move device 1 (active, with a playlist) to device 3 by its code.
    await call('/admin/api/devices/0B:00:00:00:00:01/playlists', 'POST', { type: 'M3U', name: 'VIP', url: 'http://x.tv/a.m3u' });
    const code3 = (await call('/admin/api/devices/0B:00:00:00:00:03')).body.code;
    r = await call('/admin/api/devices/0B:00:00:00:00:01/move', 'POST', { to: code3 });
    assert.equal(r.body.mac, '0B:00:00:00:00:03');
    assert.equal(r.body.state, 'active');
    assert.equal(r.body.customer.name, 'Ali');
    r = await call('/admin/api/devices/0B:00:00:00:00:03');
    assert.equal(r.body.playlists.length, 1);
    r = await call('/admin/api/devices/0B:00:00:00:00:01');
    assert.equal(r.body.state, 'inactive');
    assert.equal(r.body.playlists.length, 0);

    // The activity log has the story, newest first.
    r = await call('/admin/api/activity');
    const actions = r.body.map((a) => a.action);
    assert.ok(actions.includes('Moved to another device'));
    assert.ok(actions.includes('Blocked'));
    assert.ok(actions.includes('Activated 3 months'));
    assert.ok(actions.includes('Signed in'));
    r = await call('/admin/api/activity?mac=0B:00:00:00:00:03');
    assert.equal(r.body[0].action, 'Moved from another device');
  } finally {
    server.close();
  }
});

test('totp codes match RFC 6238', () => {
  // RFC 6238 test secret "12345678901234567890", T = 59 s -> 94287082 (8 digits); last 6 digits.
  const sec = base32Encode(Buffer.from('12345678901234567890'));
  assert.equal(base32Decode(sec).toString(), '12345678901234567890');
  assert.equal(codeAt(sec, 1), '287082');
  assert.equal(codeAt(sec, Math.floor(1111111109 / 30)), '081804');
});

test('two-factor sign-in and backups', async () => {
  const { server, call, base, dataDir, cookie, setCookie } = await start();
  try {
    let r = await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    assert.equal(r.status, 200);
    assert.deepEqual((await call('/admin/api/2fa')).body, { enabled: false, recoveryLeft: 0 });
    r = await call('/admin/api/2fa/setup', 'POST', {});
    assert.match(r.body.url, /^otpauth:\/\/totp\//);
    assert.match(r.body.qr, /<svg/);
    const sec = r.body.secret;
    r = await call('/admin/api/2fa/enable', 'POST', { code: '000000' === codeAt(sec, stepOf()) ? '111111' : '000000' });
    assert.equal(r.status, 400);
    r = await call('/admin/api/2fa/enable', 'POST', { code: codeAt(sec, stepOf()) });
    assert.equal(r.status, 200);
    assert.equal(r.body.recovery.length, 8);
    const recovery = r.body.recovery;
    // The session that turned it on stays signed in; old cookies stop working.
    assert.equal((await call('/admin/api/me')).status, 200);
    assert.equal((await call('/admin/api/settings')).body._totp, undefined);

    setCookie('');
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    assert.equal(r.status, 401);
    assert.equal(r.body.need2fa, true);
    // The code used to turn it on cannot be used again.
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass', code: codeAt(sec, stepOf()) });
    assert.equal(r.status, 401);
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass', code: codeAt(sec, stepOf() + 1) });
    assert.equal(r.status, 200);
    setCookie('');
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass', code: recovery[0] });
    assert.equal(r.status, 200);
    assert.equal((await call('/admin/api/2fa')).body.recoveryLeft, 7);
    setCookie('');
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass', code: recovery[0] });
    assert.equal(r.status, 401);
    r = await call('/admin/api/login', 'POST', { password: 'secret-pass', code: recovery[1] });
    assert.equal(r.status, 200);

    assert.equal((await call('/admin/api/2fa/disable', 'POST', { password: 'nope' })).status, 400);
    assert.equal((await call('/admin/api/2fa/disable', 'POST', { password: 'secret-pass' })).status, 200);
    setCookie('');
    assert.equal((await call('/admin/api/login', 'POST', { password: 'secret-pass' })).status, 200);

    // Backups
    r = await call('/admin/api/backups', 'POST', {});
    assert.equal(r.status, 200);
    const list = (await call('/admin/api/backups')).body;
    assert.equal(list.length, 1);
    assert.ok(fs.existsSync(path.join(dataDir, 'backups', list[0].name)));
    const dl = await fetch(`${base}/admin/api/backups/${list[0].name}`, { headers: { cookie: cookie() } });
    assert.equal(dl.status, 200);
    assert.equal(Buffer.from(await dl.arrayBuffer()).subarray(0, 15).toString(), 'SQLite format 3');
    assert.equal((await call('/admin/api/backups/..%2Fpanel.db')).status, 404);
    const acts = (await call('/admin/api/activity')).body.map((a) => a.action);
    assert.ok(acts.includes('Turned on two-factor sign-in'));
    assert.ok(acts.includes('Made a backup'));
  } finally {
    server.close();
  }
});

test('reseller accounts: own devices only, credits, limited rights', async () => {
  const { server, call, setCookie } = await start();
  try {
    let r = await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    assert.equal(r.status, 200);
    await call('/admin/api/settings', 'PUT', { newDevices: 'locked', whatsapp: '+44 111' });
    const tpl = (await call('/admin/api/templates', 'POST', { type: 'XTREAM', name: 'Gold', server: 'http://line.tv', username: 'u', password: 'secretline' })).body.id;
    r = await call('/admin/api/resellers', 'POST', { username: 'ali', password: 'reseller-pw', name: 'Ali', phone: '+971 50 000', credits: 5 });
    assert.equal(r.status, 200);
    const rid = r.body.id;
    assert.equal((await call('/admin/api/resellers', 'POST', { username: 'ALI', password: 'reseller-pw' })).status, 409);

    // Two TVs open the app; one is the admin's own customer.
    const a = (await call('/api/v1/hello', 'POST', hello('AA:00:00:00:00:01'))).body;
    const b = (await call('/api/v1/hello', 'POST', hello('AA:00:00:00:00:02'))).body;
    await call('/admin/api/devices/AA:00:00:00:00:02/activate', 'POST', { kind: 'active', months: 1 });

    setCookie('');
    assert.equal((await call('/admin/api/login', 'POST', { username: 'ali', password: 'wrong-pw' })).status, 401);
    r = await call('/admin/api/login', 'POST', { username: 'ali', password: 'reseller-pw' });
    assert.equal(r.status, 200);
    assert.deepEqual((await call('/admin/api/me')).body, { ok: true, role: 'reseller', username: 'ali', name: 'Ali', credits: 5 });

    // Sees nothing until they add a device by its code.
    assert.equal((await call('/admin/api/devices')).body.length, 0);
    assert.equal((await call('/admin/api/devices/AA:00:00:00:00:02')).status, 404);
    assert.equal((await call('/admin/api/devices/claim', 'POST', { code: b.code })).status, 403);
    assert.equal((await call('/admin/api/devices/claim', 'POST', { code: a.code })).status, 200);
    assert.equal((await call('/admin/api/devices')).body.length, 1);

    // Admin-only things are refused.
    assert.equal((await call('/admin/api/settings', 'PUT', { newDevices: 'free' })).status, 403);
    assert.equal((await call('/admin/api/resellers')).status, 403);
    assert.equal((await call('/admin/api/backups')).status, 403);
    assert.equal((await call('/admin/api/devices/AA:00:00:00:00:01', 'DELETE')).status, 403);
    assert.equal((await call('/admin/api/messages', 'POST', { title: 'Hi all' })).status, 403);
    assert.equal((await call('/admin/api/devices/bulk', 'POST', { macs: ['AA:00:00:00:00:01'], action: 'delete' })).status, 403);
    // The library is visible by name only.
    assert.deepEqual((await call('/admin/api/templates')).body, [{ id: tpl, name: 'Gold', type: 'XTREAM' }]);
    // No free expiry edits.
    r = await call('/admin/api/devices/AA:00:00:00:00:01', 'PATCH', { expires: Date.now() + 1e12, status: 'active', name: 'Lounge' });
    assert.equal(r.body.state, 'inactive');
    assert.equal(r.body.name, 'Lounge');

    // One free trial, at most 7 days.
    r = await call('/admin/api/devices/AA:00:00:00:00:01/activate', 'POST', { kind: 'trial', days: 30 });
    assert.equal(r.status, 200);
    assert.ok(r.body.expires - Date.now() <= 7 * 86400000 + 1000);
    assert.equal((await call('/admin/api/devices/AA:00:00:00:00:01/activate', 'POST', { kind: 'trial', days: 3 })).status, 400);

    // Activation costs one credit a month.
    assert.equal((await call('/admin/api/devices/AA:00:00:00:00:01/activate', 'POST', { kind: 'active', months: 12 })).status, 402);
    r = await call('/admin/api/devices/AA:00:00:00:00:01/activate', 'POST', { kind: 'active', months: 3, templateId: tpl });
    assert.equal(r.status, 200);
    let cr = (await call('/admin/api/credits')).body;
    assert.equal(cr.credits, 2);
    assert.equal(cr.log[0].amount, -3);
    // The provider's line login stays hidden.
    const det = (await call('/admin/api/devices/AA:00:00:00:00:01')).body;
    assert.equal(det.playlists[0].password, '');
    assert.equal(det.playlists[0].fromLibrary, true);
    assert.equal((await call(`/admin/api/playlists/${det.playlists[0].id}`, 'PUT', { type: 'XTREAM', name: 'x', server: 'http://a.b', username: 'c', password: 'd' })).status, 403);
    // Bulk extend all-or-nothing on credits.
    assert.equal((await call('/admin/api/devices/bulk', 'POST', { macs: ['AA:00:00:00:00:01'], action: 'extend', months: 3 })).status, 402);
    assert.equal((await call('/admin/api/credits')).body.credits, 2);

    // Their customers are their own.
    r = await call('/admin/api/customers', 'POST', { name: 'Omar', phone: '+971 55', mac: 'AA:00:00:00:00:01' });
    assert.equal(r.body.devices.length, 1);

    // The TV shows the reseller's WhatsApp.
    assert.equal((await call('/api/v1/hello', 'POST', hello('AA:00:00:00:00:01'))).body.whatsapp, '97150000');
    assert.equal((await call('/api/v1/hello', 'POST', hello('AA:00:00:00:00:02'))).body.whatsapp, '44111');

    // Admin: sees everything, tops up, turns the account off.
    setCookie('');
    await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    assert.equal((await call('/admin/api/customers')).body.length, 1);
    assert.equal((await call(`/admin/api/devices?reseller=${rid}`)).body.length, 1);
    r = await call(`/admin/api/resellers/${rid}/credits`, 'POST', { amount: 10 });
    assert.equal(r.body.credits, 12);
    assert.equal((await call(`/admin/api/resellers/${rid}/credits`, 'POST', { amount: -50 })).status, 400);
    const acts = (await call('/admin/api/activity')).body;
    assert.ok(acts.some((x) => x.actor === 'reseller:ali' && x.action === 'Activated 3 months'));
    await call(`/admin/api/resellers/${rid}`, 'PATCH', { active: false });
    setCookie('');
    assert.equal((await call('/admin/api/login', 'POST', { username: 'ali', password: 'reseller-pw' })).status, 403);
  } finally {
    server.close();
  }
});

test('one-step activation, saved servers, linked devices, bulk messages', async () => {
  const { server, call } = await start();
  try {
    await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    await call('/admin/api/settings', 'PUT', { newDevices: 'locked' });
    // A saved server is just a name and a host.
    const vip = (await call('/admin/api/templates', 'POST', { type: 'XTREAM', name: 'VIP', server: 'line.vip.tv:8080' })).body.id;
    assert.ok(vip);
    const a = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:01'))).body;
    const b = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:02'))).body;
    assert.equal(a.locked, true);

    // Activate with the customer's login: no end date.
    let r = await call('/admin/api/devices/BB:00:00:00:00:01/activate', 'POST', { kind: 'active', playlist: { templateId: vip, username: 'ahmed', password: 'p1' } });
    assert.equal(r.status, 200);
    assert.equal(r.body.state, 'active');
    assert.equal(r.body.expires, null);
    let h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:01'))).body;
    assert.equal(h.playlists.length, 1);
    const pid = h.playlists[0].id;
    assert.deepEqual([h.playlists[0].server, h.playlists[0].username, h.playlists[0].password], ['http://line.vip.tv:8080', 'ahmed', 'p1']);

    // A new login updates the same playlist (the TV keeps favorites).
    await call('/admin/api/devices/BB:00:00:00:00:01/activate', 'POST', { kind: 'active', playlist: { templateId: vip, username: 'ahmed', password: 'p2' } });
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:01'))).body;
    assert.equal(h.playlists.length, 1);
    assert.equal(h.playlists[0].id, pid);
    assert.equal(h.playlists[0].password, 'p2');
    // Changing the saved host reaches the customer.
    await call(`/admin/api/templates/${vip}`, 'PUT', { type: 'XTREAM', name: 'VIP', server: 'http://new.vip.tv' });
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:01'))).body;
    assert.equal(h.playlists[0].server, 'http://new.vip.tv');
    assert.equal(h.playlists[0].username, 'ahmed');

    // Linked: the second TV uses the first one's subscription.
    r = await call('/admin/api/devices/BB:00:00:00:00:01/links', 'POST', { code: b.code });
    assert.equal(r.status, 200);
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:02'))).body;
    assert.equal(h.locked, false);
    assert.equal(h.playlists[0].username, 'ahmed');
    assert.equal((await call('/admin/api/devices/BB:00:00:00:00:01')).body.links.length, 1);
    assert.equal((await call('/admin/api/devices/BB:00:00:00:00:02/activate', 'POST', { kind: 'active' })).status, 400);

    // Expire: both TVs lock.
    r = await call('/admin/api/devices/BB:00:00:00:00:01/activate', 'POST', { kind: 'expire' });
    assert.equal(r.body.state, 'expired');
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:02'))).body;
    assert.equal(h.state, 'expired');
    assert.equal(h.trial, false);

    // A trial that ended says so.
    const c = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:03'))).body;
    await call('/admin/api/devices/BB:00:00:00:00:03/activate', 'POST', { kind: 'trial', days: 1 });
    await call('/admin/api/devices/BB:00:00:00:00:03/activate', 'POST', { kind: 'expire' });
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:03'))).body;
    assert.equal(h.state, 'expired');
    assert.equal(h.trial, true);
    void c;

    // Bulk message to chosen devices (and their linked TVs).
    r = await call('/admin/api/messages', 'POST', { macs: ['BB:00:00:00:00:01', 'BB:00:00:00:00:03'], title: 'Renew soon' });
    assert.equal(r.body.sent, 2);
    for (const m of ['BB:00:00:00:00:01', 'BB:00:00:00:00:02', 'BB:00:00:00:00:03']) {
      h = (await call('/api/v1/hello', 'POST', hello(m))).body;
      assert.ok(h.messages.some((x) => x.title === 'Renew soon'), m);
    }

    // Unlink: the second TV shows its code again.
    assert.equal((await call('/admin/api/devices/BB:00:00:00:00:01/links/BB:00:00:00:00:02', 'DELETE')).status, 200);
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:02'))).body;
    assert.equal(h.state, 'inactive');

    // Moving the main device to a new TV: its linked TVs follow the new one and keep working.
    await call('/admin/api/devices/BB:00:00:00:00:01/activate', 'POST', { kind: 'active', months: 1 });
    assert.equal((await call('/admin/api/devices/BB:00:00:00:00:01/links', 'POST', { code: b.code })).status, 200);
    const n = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:04'))).body;
    r = await call('/admin/api/devices/BB:00:00:00:00:01/move', 'POST', { to: n.code });
    assert.equal(r.status, 200);
    assert.equal(r.body.state, 'active');
    h = (await call('/api/v1/hello', 'POST', hello('BB:00:00:00:00:02'))).body;
    assert.equal(h.locked, false);
    assert.equal(h.playlists[0].username, 'ahmed');
    assert.equal((await call('/admin/api/devices/BB:00:00:00:00:04')).body.links.length, 1);
    assert.equal((await call('/admin/api/devices/BB:00:00:00:00:01')).body.links.length, 0);
  } finally {
    server.close();
  }
});

test('problem reports: crashes and failing servers', async () => {
  const { server, call } = await start();
  try {
    const mac = '4A:7F:21:9C:0B:E9';
    let r = await call('/api/v1/hello', 'POST', hello(mac));
    assert.equal(r.status, 200);
    // Only the device itself (right secret) can report.
    r = await call('/api/v1/report', 'POST', { mac, secret: 'wrong-secret-0123456789', reports: [] });
    assert.equal(r.status, 403);
    r = await call('/api/v1/report', 'POST', {
      mac,
      secret: 'device-secret-0123456789',
      reports: [
        { kind: 'crash', message: 'NullPointerException at LiveScreen', detail: 'stack', version: '0.4.50' },
        { kind: 'load_failed', host: 'Line.Example.com', message: 'HTTP 403' },
        { kind: 'load_failed', host: 'line.example.com', message: 'timeout' },
        { kind: 'nonsense', message: 'ignored' },
      ],
    });
    assert.equal(r.status, 200);
    assert.equal(r.body.saved, 3);
    // Admin only.
    r = await call('/admin/api/reports');
    assert.equal(r.status, 401);
    await call('/admin/api/login', 'POST', { password: 'secret-pass' });
    r = await call('/admin/api/reports');
    assert.equal(r.status, 200);
    assert.equal(r.body.servers.length, 1);
    assert.equal(r.body.servers[0].host, 'line.example.com');
    assert.equal(r.body.servers[0].day, 2);
    assert.equal(r.body.servers[0].message, 'timeout');
    assert.equal(r.body.crashes.length, 1);
    assert.equal(r.body.crashGroups[0].count, 1);
    r = await call('/admin/api/reports', 'DELETE');
    assert.equal(r.status, 200);
    r = await call('/admin/api/reports');
    assert.equal(r.body.crashes.length, 0);
  } finally {
    server.close();
  }
});
