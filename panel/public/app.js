// VIP Player admin panel. Talks to the server's /admin/api.

const DAY = 86400000;
const $app = document.getElementById('app');
// Who is signed in: { role: 'admin' } or { role: 'reseller', username, name, credits }.
let ME = null;
const isReseller = () => ME?.role === 'reseller';
const ADMIN_PAGES = ['problems', 'library', 'offers', 'messages', 'update', 'settings', 'resellers', 'reseller'];

// ---------- helpers ----------
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
const fmtDate = (ms) => (ms ? new Date(ms).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' }) : 'Never');
const toInputDate = (ms) => (ms ? new Date(ms - new Date(ms).getTimezoneOffset() * 60000).toISOString().slice(0, 10) : '');
const fromInputDate = (v) => (v ? new Date(v + 'T23:59:59').getTime() : null);
const fmtCode = (c) => (c ? `${c.slice(0, 3)} ${c.slice(3)}` : '');
const shorten = (u) => (u.length > 60 ? u.slice(0, 57) + '…' : u);

function ago(ms) {
  if (!ms) return 'Never';
  const s = (Date.now() - ms) / 1000;
  if (s < 90) return 'Just now';
  if (s < 3600) return `${Math.round(s / 60)} min ago`;
  if (s < 86400) return `${Math.round(s / 3600)} h ago`;
  if (s < 30 * 86400) return `${Math.round(s / 86400)} days ago`;
  return fmtDate(ms);
}

function addMonths(from, n) {
  const d = new Date(from);
  d.setMonth(d.getMonth() + n);
  d.setHours(23, 59, 59, 0);
  return d.getTime();
}

let toastTimer;
function toast(msg, bad = false) {
  const t = document.getElementById('toast');
  t.textContent = msg;
  t.className = 'show' + (bad ? ' bad' : '');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (t.className = ''), bad ? 6000 : 2500);
}

async function api(path, { method = 'GET', body } = {}) {
  const res = await fetch('/admin/api' + path, {
    method,
    headers: body !== undefined || method !== 'GET' ? { 'Content-Type': 'application/json' } : {},
    body: body !== undefined ? JSON.stringify(body) : method !== 'GET' ? '{}' : undefined,
    credentials: 'same-origin',
  });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401 && path !== '/login') {
    renderLogin();
    throw new Error('Sign in again.');
  }
  if (!res.ok) throw Object.assign(new Error(data.error || `Server error (${res.status})`), { data });
  return data;
}

const stateLabel = { active: 'Active', trial: 'Trial', blocked: 'Blocked', inactive: 'Not activated', expired: 'Expired' };
const pill = (st) => `<span class="pill ${st}">${stateLabel[st] || st}</span>`;

// ---------- new-device alert ----------
const ls = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch { /* private mode */ } },
};
const soundOn = () => ls.get('vip_sound') !== '0';
let audio;
function beep() {
  try {
    audio ||= new (window.AudioContext || window.webkitAudioContext)();
    const t = audio.currentTime;
    [880, 1320].forEach((hz, i) => {
      const o = audio.createOscillator();
      const g = audio.createGain();
      o.frequency.value = hz;
      g.gain.setValueAtTime(0.0001, t + i * 0.18);
      g.gain.exponentialRampToValueAtTime(0.25, t + i * 0.18 + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, t + i * 0.18 + 0.16);
      o.connect(g).connect(audio.destination);
      o.start(t + i * 0.18);
      o.stop(t + i * 0.18 + 0.17);
    });
  } catch { /* no audio */ }
}

let knownPending = null;
let watching = false;
/** Every 10 seconds: new devices waiting for activation ring, show a toast and a badge. */
function watchPending() {
  if (watching) return;
  watching = true;
  const tick = async () => {
    try {
      const list = await fetch('/admin/api/devices?state=inactive', { credentials: 'same-origin' }).then((r) => (r.ok ? r.json() : null));
      if (list) {
        const macs = new Set(list.map((d) => d.mac));
        const fresh = knownPending ? list.filter((d) => !knownPending.has(d.mac)) : [];
        knownPending = macs;
        setBadge(list.length);
        if (fresh.length) {
          if (soundOn()) beep();
          toast(`New device waiting: ${fresh.map((d) => fmtCode(d.code)).join(', ')}`);
          // On the Devices page, redraw it so the list, numbers and cards include the new device.
          if (document.getElementById('pending') && !document.querySelector('dialog[open]')) route();
          if (document.hidden) document.title = `(${list.length}) VIP Player Panel`;
        }
      }
    } catch { /* offline: try again next time */ }
    setTimeout(tick, 10000);
  };
  setTimeout(tick, 10000);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) document.title = 'VIP Player Panel'; });
}
function setBadge(n) {
  const el = document.getElementById('waitbadge');
  if (el) {
    el.textContent = n ? String(n) : '';
    el.hidden = !n;
  }
}

// ---------- login ----------
// The password is kept in memory only between the password step and the code step.
function renderLogin(err = '', pending = null, asReseller = sessionStorage.getItem('vip_rs') === '1') {
  ME = null;
  settingsCache = null;
  $app.innerHTML = `
  <div class="login"><form class="card stack" id="login">
    <div class="brand"><div class="logo">VIP</div><div><h1>VIP Player Panel</h1><div class="dim small">${asReseller ? 'Reseller sign-in' : 'Admin sign-in'}</div></div></div>
    ${pending
      ? `<label>6-digit code from your authenticator app<input name="code" class="mono otp" inputmode="numeric" autocomplete="one-time-code" maxlength="20" required autofocus></label>
         <div class="dim small">Lost your phone? Type one of your recovery codes instead.</div>`
      : `${asReseller ? '<label>Username<input name="username" autocomplete="username" required autofocus></label>' : ''}
         <label>Password<input name="password" type="password" autocomplete="current-password" required ${asReseller ? '' : 'autofocus'}></label>`}
    ${err ? `<div class="err">${esc(err)}</div>` : ''}
    <button class="primary" type="submit">${pending ? 'Verify' : 'Sign in'}</button>
    ${pending ? '<button type="button" class="ghost" id="back">Back</button>'
      : ''}
  </form></div>`;
  document.getElementById('back')?.addEventListener('click', () => renderLogin());
  document.getElementById('rstoggle')?.addEventListener('click', (e) => {
    e.preventDefault();
    sessionStorage.setItem('vip_rs', asReseller ? '0' : '1');
    renderLogin('', null, !asReseller);
  });
  document.getElementById('login').onsubmit = async (e) => {
    e.preventDefault();
    const btn = e.target.querySelector('button[type=submit]');
    btn.disabled = true;
    const f = new FormData(e.target);
    const password = pending ?? f.get('password');
    try {
      await api('/login', { method: 'POST', body: { username: asReseller ? f.get('username') : undefined, password, code: pending ? f.get('code') : undefined } });
      ME = null;
      route();
    } catch (ex) {
      if (ex.data?.need2fa) renderLogin(pending ? ex.message : '', password);
      else renderLogin(ex.message);
    }
  };
}

// ---------- shell ----------
function shell(active, body) {
  const link = (h, label) => `<a href="#/${h}" class="${active === h ? 'on' : ''}">${label}</a>`;
  $app.innerHTML = `
  <div class="shell">
    <aside class="side">
      <div class="brand"><div class="logo">VIP</div><b>${isReseller() ? esc(ME.name || ME.username) : 'VIP Panel'}</b></div>
      <nav class="nav">
        ${link('devices', 'Devices <span class="badge" id="waitbadge" hidden></span>')}
        ${link('customers', 'Customers')}
        ${isReseller() ? `
        ${link('activity', 'Activity')}
        ${link('account', `Credits <span class="count">${ME.credits}</span>`)}` : `
        ${link('library', 'Servers')}
        ${link('offers', 'Offers')}
        ${link('messages', 'Messages')}
        ${link('update', 'App update')}
        ${link('problems', 'Problems')}
        ${link('activity', 'Activity')}
        ${link('settings', 'Settings')}`}
      </nav>
      <div class="spacer"></div>
      <nav class="nav"><a href="#" id="signout">Sign out</a></nav>
    </aside>
    <main>${body}</main>
  </div>`;
  watchPending();
  if (knownPending) setBadge(knownPending.size);
  document.getElementById('signout').onclick = async (e) => {
    e.preventDefault();
    await api('/logout', { method: 'POST' }).catch(() => {});
    location.hash = '';
    ME = null;
    renderLogin();
  };
}

async function route() {
  const [page, arg] = location.hash.replace(/^#\/?/, '').split('/');
  try {
    ME = await api('/me');
    if (isReseller() && ADMIN_PAGES.includes(page)) return await pageDevices();
    switch (page) {

      case 'account': return await pageAccount();
      case 'device': return await pageDevice(decodeURIComponent(arg || ''));
      case 'offers': return await pageOffers();
      case 'library': return await pageLibrary();
      case 'customers': return await pageCustomers();
      case 'customer': return await pageCustomer(+arg);
      case 'activity': return await pageActivity();
      case 'problems': return await pageProblems();
      case 'messages': return await pageMessages();
      case 'update': return await pageUpdate();
      case 'settings': return await pageSettings();
      default: return await pageDevices();
    }
  } catch (e) {
    if (e.message !== 'Sign in again.') toast(e.message, true);
  }
}
window.addEventListener('hashchange', route);

function dialog(html, onSubmit, submitLabel = 'Save') {
  const dlg = document.createElement('dialog');
  dlg.innerHTML = `<form class="stack">${html}
    <div class="err" hidden></div>
    <div class="row" style="justify-content:flex-end"><button type="button" class="ghost" data-cancel>Cancel</button><button class="primary" type="submit">${submitLabel}</button></div></form>`;
  document.body.appendChild(dlg);
  const form = dlg.querySelector('form');
  const err = dlg.querySelector('.err');
  dlg.querySelector('[data-cancel]').onclick = () => dlg.close();
  dlg.addEventListener('close', () => dlg.remove());
  form.onsubmit = async (e) => {
    e.preventDefault();
    const btn = form.querySelector('[type=submit]');
    btn.disabled = true;
    try {
      await onSubmit(new FormData(form), form);
      dlg.close();
    } catch (ex) {
      err.hidden = false;
      err.textContent = ex.message;
    } finally {
      btn.disabled = false;
    }
  };
  dlg.showModal();
  return dlg;
}

// ---------- devices ----------
const DEV_FILTERS = [
  ['', 'All'], ['inactive', 'Waiting'], ['trial', 'Trial'], ['active', 'Active'],
  ['expiring', 'Expiring this week'], ['expired', 'Expired'], ['blocked', 'Blocked'],
];
const isExpiring = (d) => (d.state === 'active' || d.state === 'trial') && d.expires && d.expires - Date.now() < 7 * DAY;

// WhatsApp links: to a customer's number, or (no number) WhatsApp's own chat picker.
const waLink = (phone, text) => `https://wa.me/${phone ? String(phone).replace(/\D/g, '') : ''}?text=${encodeURIComponent(text)}`;
const reminderText = (d) => d.state === 'expired'
  ? `Hi${d.name ? ' ' + d.name : ''}, your VIP Player subscription has ended. Reply here to renew. Code: ${fmtCode(d.code)}`
  : `Hi${d.name ? ' ' + d.name : ''}, your VIP Player subscription ends on ${fmtDate(d.expires)}. Reply here to renew. Code: ${fmtCode(d.code)}`;
const activatedText = (d) => `Your VIP Player is ${d.state === 'trial' ? 'on a free trial' : 'activated'} until ${fmtDate(d.expires)}. Enjoy!`;

/** Activates a device with the panel defaults; returns the updated device. */
/** Resellers confirm before credits are used. */
function creditsOk(months, devices = 1) {
  if (!isReseller() || !months) return true;
  const n = months * devices * (settingsCache?.creditsPerMonth || 1);
  return confirm(`Use ${n} ${n === 1 ? 'credit' : 'credits'}? You have ${ME.credits}.`);
}
async function quickActivate(mac, body) {
  const s = await settingsCached();
  if (body.kind === 'active' && !creditsOk(body.months)) throw new Error('Cancelled.');
  return api('/devices/' + encodeURIComponent(mac) + '/activate', { method: 'POST', body: { templateId: s.defaultTemplate || null, ...body } });
}
let settingsCache = null;
async function settingsCached(fresh = false) {
  if (!settingsCache || fresh) settingsCache = await api('/settings');
  return settingsCache;
}

function pendingCards(list, s) {
  if (!list.length) return '';
  return `<div class="card stack pending">
    <div class="row"><h2 style="flex:1">Waiting for activation</h2><span class="dim small">${list.length} ${list.length === 1 ? 'device' : 'devices'}</span></div>
    <div class="pgrid">${list.map((d) => `
      <div class="pcard" data-mac="${esc(d.mac)}">
        <a class="pcode mono" href="#/device/${encodeURIComponent(d.mac)}" title="Open this device">${esc(fmtCode(d.code))}</a>
        <div class="dim small">${esc(d.model) || 'Unknown device'} · ${ago(d.created)}</div>
        <div class="row">
          <button data-ptrial="${s.defaultTrialDays}">Trial ${s.defaultTrialDays} ${s.defaultTrialDays === 1 ? 'day' : 'days'}</button>
          <a class="btn primary" href="#/device/${encodeURIComponent(d.mac)}">Activate</a>
        </div>
        <label class="check small"><input type="checkbox" data-wa checked> Then reply on WhatsApp</label>
      </div>`).join('')}
    </div></div>`;
}

function bindPending(root) {
  root.querySelectorAll('.pcard').forEach((c) => {
    const mac = c.dataset.mac;
    const go = async (body) => {
      // Open the WhatsApp window now (inside the click) so pop-up blockers allow it.
      const wa = c.querySelector('[data-wa]').checked ? window.open('about:blank', '_blank') : null;
      try {
        const d = await quickActivate(mac, body);
        toast(`${fmtCode(d.code)} ${d.state === 'trial' ? 'on trial' : 'active'} until ${fmtDate(d.expires)}. The TV opens within seconds.`);
        if (wa) wa.location.href = waLink(d.phone, activatedText(d));
        route();
      } catch (ex) {
        if (wa) wa.close();
        if (ex.message !== 'Cancelled.') toast(ex.message, true);
      }
    };
    c.querySelector('[data-ptrial]').onclick = (e) => go({ kind: 'trial', days: +e.target.dataset.ptrial });

  });
}

function barChart(series) {
  const max = Math.max(1, ...series.map((x) => x.count));
  return `<div class="bars">${series.map((x, i) => {
    const d = new Date(x.day + 'T12:00:00');
    const label = i % 2 === series.length % 2 ? '' : d.toLocaleDateString(undefined, { day: 'numeric', month: 'short' });
    return `<div class="bar" title="${esc(d.toLocaleDateString())}: ${x.count} new">
      <span class="bn">${x.count || ''}</span><i style="height:${Math.round((x.count / max) * 100)}%"></i><span class="bl">${esc(label)}</span></div>`;
  }).join('')}</div>`;
}

async function pageDevices() {
  const [stats, devices, s] = await Promise.all([api('/stats'), api('/devices'), settingsCached(true)]);
  const q = sessionStorage.getItem('vip_q') || '';
  let f = sessionStorage.getItem('vip_f') || '';
  if (!DEV_FILTERS.some(([k]) => k === f)) f = '';
  const pending = devices.filter((d) => d.state === 'inactive').sort((a, b) => b.created - a.created);
  knownPending = new Set(pending.map((d) => d.mac));
  const tile = (n, label, filter) => `<button class="stat" data-filter="${filter}"><b>${n}</b><span>${label}</span></button>`;
  shell('devices', `
    <div class="head"><h1 class="grow">Devices</h1>
      <button class="ghost" id="sound" title="Sound when a new device is waiting">${soundOn() ? '🔔' : '🔕'}</button>
      ${isReseller() ? `<a class="btn" href="#/account">${ME.credits} ${ME.credits === 1 ? 'credit' : 'credits'}</a>` : ''}
      <button class="primary" id="add">Add device</button></div>
    <div id="pending">${pendingCards(pending, s)}</div>
    <div class="stats six">
      ${tile(stats.total, `Devices · ${stats.online24h} online today`, '')}
      ${tile(stats.active, 'Active', 'active')}
      ${tile(stats.trial, 'On trial', 'trial')}
      ${tile(stats.expiring, 'Expire within 7 days', 'expiring')}
      ${tile(stats.expired, 'Expired', 'expired')}
      ${tile(stats.pending, 'Waiting for activation', 'inactive')}
    </div>
    <div class="card" style="margin-bottom:14px">
      <div class="row"><h3 style="flex:1">New devices, last 14 days</h3><span class="dim small">${stats.newPerDay.reduce((a, x) => a + x.count, 0)} total</span></div>
      ${barChart(stats.newPerDay)}
    </div>
    <div class="card">
      <input id="q" placeholder="Code, MAC, customer name, phone or note" value="${esc(q)}" autocomplete="off" style="margin-bottom:10px">
      <div class="chips" id="chips">${DEV_FILTERS.map(([k, v]) => `<button data-f="${k}" class="${f === k ? 'on' : ''}">${v}</button>`).join('')}</div>
      <div class="bulk" id="bulk" hidden>
        <b id="bulkn"></b>
        <button class="xs" data-bulk="activate">Activate</button>
        <button class="xs" data-bulk="expire">Expire</button>
        <button class="xs" id="bulkmsg">Send message</button>
        <button class="xs" data-bulk="block">Block</button>
        <button class="xs" data-bulk="unblock">Unblock</button>
        ${isReseller() ? '' : '<button class="xs danger" data-bulk="delete">Delete</button>'}
        <button class="xs ghost" id="bulkclear">Clear</button>
      </div>
      <table class="table cards devtable"><thead><tr><th class="sel"><input type="checkbox" id="selall" title="Select all shown"></th><th>Code</th><th>MAC</th><th>Customer</th><th>Device</th><th>Last online</th><th>Expires</th><th>Status</th><th></th></tr></thead>
      <tbody id="rows"></tbody></table>
    </div>`);
  bindPending(document.getElementById('pending'));
  const rows = document.getElementById('rows');
  let lastList = [];
  const selected = new Set();
  const syncBulk = () => {
    const shown = lastList.filter((d) => selected.has(d.mac)).length;
    document.getElementById('bulk').hidden = !selected.size;
    document.getElementById('bulkn').textContent = `${selected.size} selected`;
    const all = document.getElementById('selall');
    all.checked = lastList.length > 0 && shown === lastList.length;
    all.indeterminate = shown > 0 && shown < lastList.length;
  };
  document.getElementById('selall').onchange = (e) => {
    for (const d of lastList) if (e.target.checked) selected.add(d.mac); else selected.delete(d.mac);
    draw();
  };
  document.getElementById('bulkmsg').onclick = () => messageDialog(null, [...selected]);
  document.getElementById('bulkclear').onclick = () => {
    selected.clear();
    draw();
  };
  document.querySelectorAll('[data-bulk]').forEach((b) => (b.onclick = async () => {
    const action = b.dataset.bulk;
    const n = selected.size;
    if (action === 'delete' && !confirm(`Delete ${n} ${n === 1 ? "device" : "devices"}? Their playlists are removed.`)) return;
    if (action === 'expire' && !confirm(`Expire ${n} ${n === 1 ? 'device' : 'devices'} now?`)) return;
    if (action === 'block' && !confirm(`Block ${n} ${n === 1 ? "device" : "devices"}?`)) return;
    try {
      const r = await api('/devices/bulk', { method: 'POST', body: { macs: [...selected], action, months: +b.dataset.m || undefined } });
      toast(`Done for ${r.done} ${r.done === 1 ? 'device' : 'devices'}.`);
      route();
    } catch (ex) {
      toast(ex.message, true);
    }
  }));
  const draw = () => {
    const term = document.getElementById('q').value.trim().toLowerCase();
    const flat = term.replace(/[:\-\s]/g, '');
    const digits = term.replace(/[\s+()-]/g, '');
    const list = devices.filter((d) => (!f || (f === 'expiring' ? isExpiring(d) : d.state === f)) && (!term ||
      (d.code && /^\d+$/.test(digits) && d.code.startsWith(digits)) ||
      (d.phone && /^\d+$/.test(digits) && digits.length >= 3 && d.phone.includes(digits)) ||
      d.mac.replace(/:/g, '').toLowerCase().includes(flat) || d.customerName.toLowerCase().includes(term) || d.name.toLowerCase().includes(term) || d.notes.toLowerCase().includes(term)));
    lastList = list;
    rows.innerHTML = list.length
      ? list.map((d) => {
        const remind = d.state === 'expired' || isExpiring(d);
        return `<tr class="click" data-mac="${esc(d.mac)}">
          <td class="sel" data-l=""><input type="checkbox" data-sel ${selected.has(d.mac) ? 'checked' : ''}></td>
          <td class="mono code" data-l="Code">${esc(fmtCode(d.code))}</td>
          <td class="mono small" data-l="MAC">${esc(d.mac)}</td>
          <td data-l="Customer">${esc(d.customerName) || '<span class="dim">No name</span>'}${d.phone ? `<div class="dim small">+${esc(d.phone)}</div>` : ''}${d.parentMac ? '<div class="small rs">linked</div>' : ''}</td>
          <td class="small" data-l="Device">${esc(d.model) || '<span class="dim">Not seen yet</span>'}${d.version ? `<div class="dim">v${esc(d.version)}</div>` : ''}</td>
          <td class="small" data-l="Last online">${ago(d.lastSeen)}</td>
          <td data-l="Expires">${fmtDate(d.expires)}</td>
          <td data-l="Status">${pill(d.state)}</td>
          <td class="acts" data-l="">
            ${d.state === 'blocked' || d.parentMac ? '' : d.state === 'active' || d.state === 'trial'
              ? '<button class="xs" data-ext="expire" title="End the subscription now">Expire</button>'
              : d.state === 'expired' ? '<button class="xs" data-ext="active" title="Activate again with the same playlist">Activate</button>' : ''}
            ${remind ? `<a class="btn xs wa" target="_blank" rel="noopener" href="${esc(waLink(d.phone, reminderText(d)))}" title="Send a renewal reminder on WhatsApp">WhatsApp</a>` : ''}
          </td></tr>`;
      }).join('')
      : `<tr><td colspan="9" class="empty">${devices.length ? 'No device matches.' : 'No devices yet. They appear here by themselves the first time the app opens.'}</td></tr>`;
    rows.querySelectorAll('[data-sel]').forEach((c) => (c.onchange = () => {
      const mac = c.closest('tr').dataset.mac;
      if (c.checked) selected.add(mac); else selected.delete(mac);
      syncBulk();
    }));
    syncBulk();
    rows.querySelectorAll('tr[data-mac]').forEach((tr) => (tr.onclick = (e) => {
      if (e.target.closest('.acts, .sel')) return;
      location.hash = '#/device/' + encodeURIComponent(tr.dataset.mac);
    }));
    rows.querySelectorAll('[data-ext]').forEach((b) => (b.onclick = async (e) => {
      e.stopPropagation();
      const mac = b.closest('tr').dataset.mac;
      const kind = b.dataset.ext;
      if (kind === 'expire' && !confirm('Expire this subscription now?')) return;
      b.disabled = true;
      try {
        const d = await api('/devices/' + encodeURIComponent(mac) + '/activate', { method: 'POST', body: { kind } });
        toast(`${fmtCode(d.code)} ${kind === 'expire' ? 'expired' : 'active'}.`);
        route();
      } catch (ex) {
        b.disabled = false;
        toast(ex.message, true);
      }
    }));
  };
  draw();
  const setFilter = (k) => {
    f = k;
    sessionStorage.setItem('vip_f', k);
    document.querySelectorAll('#chips [data-f]').forEach((c) => c.classList.toggle('on', c.dataset.f === k));
    draw();
  };
  document.querySelectorAll('#chips [data-f]').forEach((c) => (c.onclick = () => setFilter(c.dataset.f)));
  document.querySelectorAll('.stat[data-filter]').forEach((c) => (c.onclick = () => {
    setFilter(c.dataset.filter);
    document.getElementById('q').scrollIntoView({ behavior: 'smooth', block: 'center' });
  }));
  document.getElementById('q').oninput = (e) => {
    sessionStorage.setItem('vip_q', e.target.value);
    draw();
  };
  // Enter on a code (or any search with one result) opens that device.
  document.getElementById('q').onkeydown = (e) => {
    if (e.key === 'Enter' && lastList.length === 1) {
      sessionStorage.setItem('vip_q', '');
      location.hash = '#/device/' + encodeURIComponent(lastList[0].mac);
    }
  };
  document.getElementById('sound').onclick = (e) => {
    const on = !soundOn();
    ls.set('vip_sound', on ? '1' : '0');
    e.target.textContent = on ? '🔔' : '🔕';
    if (on) beep();
    toast(on ? 'Sound on for new devices.' : 'Sound off.');
  };
  document.getElementById('add').onclick = () => isReseller() ? claimDialog() : dialog(`
    <h2>Add device</h2>
    <div class="dim small">Devices add themselves when the app opens. Use this to set one up before the customer has the app.</div>
    <label>MAC shown in the app<input name="mac" class="mono" required placeholder="4A:7F:21:9C:0B:E3" autocomplete="off"></label>
    <label>Customer name<input name="name" autocomplete="off"></label>
    <label>Active for
      <select name="months"><option value="1">1 month</option><option value="3">3 months</option><option value="6">6 months</option><option value="12" selected>12 months</option><option value="0">No end date</option></select>
    </label>`, async (fd) => {
    const months = +fd.get('months');
    const d = await api('/devices', { method: 'POST', body: { mac: fd.get('mac'), name: fd.get('name'), expires: months ? addMonths(Date.now(), months) : null } });
    location.hash = '#/device/' + encodeURIComponent(d.mac);
  });
}

function claimDialog() {
  dialog(`
    <h2>Add a device</h2>
    <div class="dim small">Ask the customer to open the app. Type the 6-digit code shown on their TV screen.</div>
    <label>Code on the TV<input name="code" class="mono otp" inputmode="numeric" required placeholder="395 587" autocomplete="off"></label>`, async (f) => {
    const d = await api('/devices/claim', { method: 'POST', body: { code: f.get('code') } });
    location.hash = '#/device/' + encodeURIComponent(d.mac);
  }, 'Add');
}

async function pageDevice(mac) {
  const [d, s, servers] = await Promise.all([api('/devices/' + encodeURIComponent(mac)), api('/settings'), api('/templates')]);
  const dev = (m) => '/devices/' + encodeURIComponent(m);
  const live = d.state === 'active' || d.state === 'trial';
  const cur = d.playlists[0];
  // Which saved server (or M3U link) the subscription uses now.
  const curServer = cur?.template_id ?? (cur ? '' : s.defaultTemplate ?? servers[0]?.id ?? '');
  const statusLine = d.state === 'active' ? (d.expires ? `Active until ${fmtDate(d.expires)}` : 'Active')
    : d.state === 'trial' ? `Free trial until ${fmtDate(d.expires)}`
    : d.state === 'expired' ? 'Expired' : d.state === 'blocked' ? 'Blocked' : 'Not activated';

  const linked = d.parent ? `
      <div class="card stack quick">
        <h2>Linked device</h2>
        <div>This TV uses the subscription and playlists of
          <a class="mono" href="#/device/${encodeURIComponent(d.parent.mac)}" style="font-weight:700">${esc(fmtCode(d.parent.code))}</a>
          ${d.parent.name ? esc(d.parent.name) : ''}. Activate, expire or change the playlist there.</div>
        <div class="row"><a class="btn primary" href="#/device/${encodeURIComponent(d.parent.mac)}">Open the main device</a>
          <button class="danger ghost" id="unlinkme">Unlink</button></div>
      </div>` : '';

  const sub = d.parent ? '' : `
      <form class="card stack quick" id="sub">
        <div class="row"><h2 style="flex:1">Subscription</h2><span class="dim small">${statusLine}</span></div>
        <label>Server
          <select name="src">
            ${servers.map((t) => `<option value="${t.id}" data-type="${t.type}" ${String(curServer) === String(t.id) ? 'selected' : ''}>${esc(t.name)}</option>`).join('')}
            <option value="m3u" ${cur && !cur.template_id && cur.type === 'M3U' ? 'selected' : ''}>M3U link</option>
            ${cur && !cur.template_id && cur.type === 'XTREAM' ? '<option value="custom" selected>Other server (typed in)</option>' : ''}
          </select>
        </label>
        ${servers.length ? '' : '<div class="dim small">Save your server once under <a href="#/library">Servers</a> (for example VIP and its host), then you only type the username and password here.</div>'}
        <div class="grid2" data-src="login">
          <label>Username<input name="username" autocomplete="off" value="${esc(cur?.type === 'XTREAM' ? cur.username : '')}"></label>
          <label>Password<input name="password" autocomplete="off" value="${esc(cur?.type === 'XTREAM' ? cur.password : '')}"></label>
        </div>
        <label data-src="m3u">M3U link<input name="url" placeholder="http://…/get.php?username=…&password=…&type=m3u_plus" value="${esc(cur?.type === 'M3U' && !cur.template_id ? cur.url : '')}"></label>
        <div class="row">
          <button class="primary" type="submit">${live ? 'Save' : 'Activate'}</button>
          ${live ? '<button type="button" class="danger" id="expire">Expire</button>' : ''}
          ${d.state === 'inactive' ? `<button type="button" id="trial">Free trial ${s.defaultTrialDays} ${s.defaultTrialDays === 1 ? 'day' : 'days'}</button>` : ''}
        </div>
        <div class="dim small">The TV opens by itself within a few seconds, or when the customer presses Refresh.</div>
      </form>`;

  shell('devices', `
    <div class="head"><a href="#/devices" class="btn ghost">‹ Devices</a>
      <div class="grow"><h1 class="mono">${esc(fmtCode(d.code))}</h1><div class="dim small mono">MAC ${esc(d.mac)}</div></div>${pill(d.state)}</div>
    <div class="stack">
      ${linked}${sub}
      ${d.parent ? '' : `<div class="card stack">
        <div class="row"><h2 style="flex:1">Linked devices</h2></div>
        <div class="dim small">Other TVs of the same customer. They use this subscription and playlist, so you set it up once.</div>
        ${d.links.length ? `<table class="table"><tbody>${d.links.map((l) => `
          <tr><td class="mono code"><a href="#/device/${encodeURIComponent(l.mac)}" style="color:inherit;text-decoration:none">${esc(fmtCode(l.code))}</a></td>
          <td class="small">${esc(l.name || l.model || '')}<div class="dim">${ago(l.lastSeen)}</div></td>
          <td style="text-align:right"><button class="danger ghost xs" data-unlink="${esc(l.mac)}">Unlink</button></td></tr>`).join('')}</tbody></table>` : ''}
        <form class="row" id="link"><input name="code" class="mono" placeholder="Code of the other TV, e.g. 395 587" autocomplete="off" required style="flex:1;min-width:180px"><button type="submit">Link</button></form>
      </div>`}
      <div class="card stack">
        <div class="row"><h2 style="flex:1">Customer</h2>
          <button id="cust">${d.customer ? 'Change' : 'Link to a customer'}</button></div>
        ${d.customer ? `<div class="row">
            <a href="#/customer/${d.customer.id}" style="font-size:17px;font-weight:600">${esc(d.customer.name || 'No name')}</a>
            ${d.customer.phone ? `<span class="dim">+${esc(d.customer.phone)}</span>` : ''}
            ${d.customer.phone ? `<a class="btn xs wa" target="_blank" rel="noopener" href="${esc(waLink(d.customer.phone, ''))}">WhatsApp</a>` : ''}
          </div>` : '<div class="dim">Keep the customer\'s name and WhatsApp number.</div>'}
      </div>

      <div class="card stack">
        <div class="row"><h2 style="flex:1">Messages to this device</h2><button id="addmsg">Send message</button></div>
        ${messageList(d.messages)}
      </div>

      <details class="card more">
        <summary><h2>More</h2><span class="dim small">${esc(d.model) || 'Not seen yet'} · ${ago(d.lastSeen)}</span></summary>
        <div class="stack" style="margin-top:14px">
          <div class="stats" style="margin:0">
            <div><span class="dim small">Device</span><div>${esc(d.model) || '—'}</div></div>
            <div><span class="dim small">App version</span><div>${esc(d.version) || '—'}</div></div>
            <div><span class="dim small">Last online</span><div>${ago(d.lastSeen)}</div></div>
            <div><span class="dim small">IP address</span><div class="mono small">${esc(d.ip) || '—'}</div></div>
          </div>
          <form class="stack" id="info">
            <div class="grid2">
              <label>Device name (optional, e.g. Living room)<input name="name" value="${esc(d.name)}"></label>
              ${d.parent ? '' : `<label>End date (optional, empty = no end)<input type="date" name="expires" value="${toInputDate(d.state === 'active' ? d.expires : null)}"></label>`}
            </div>
            <label>Notes (only you see these)<textarea name="notes">${esc(d.notes)}</textarea></label>
            <div class="row"><button type="submit">Save</button>
              ${live && d.expires ? `<a class="btn wa" target="_blank" rel="noopener" href="${esc(waLink(d.phone, reminderText(d)))}">Renewal reminder on WhatsApp</a>` : ''}
              <span style="flex:1"></span>
              ${d.parent ? '' : '<button type="button" id="move">Move to a new device</button>'}
              <button type="button" class="danger ghost" id="blk">${d.status === 'blocked' ? 'Unblock' : 'Block'}</button>
              <button type="button" class="danger" id="del">Delete device</button></div>
          </form>
          ${d.parent ? '' : `<div class="stack">
            <div class="row"><h3 style="flex:1">All playlists on this device</h3><button id="addpl">Add another playlist</button></div>
            ${d.playlists.length ? `<table class="table"><tbody>${d.playlists.map((p) => `
              <tr><td><b>${esc(p.name)}</b><div class="dim small">${p.type === 'XTREAM' ? `Xtream · ${esc(p.server)} · ${esc(p.username)}` : `M3U · ${esc(shorten(p.url))}`}</div></td>
              <td style="text-align:right;white-space:nowrap"><button data-edit="${p.id}">Edit</button> <button class="danger ghost" data-delpl="${p.id}">Remove</button></td></tr>`).join('')}</tbody></table>`
              : '<div class="dim">No playlists yet.</div>'}
          </div>`}
          <div class="stack"><h3>History</h3>${activityList(d.activity, false)}</div>
        </div>
      </details>
    </div>`);

  const act = async (body, msg) => {
    try {
      const r = await api(dev(d.mac) + '/activate', { method: 'POST', body });
      toast(msg(r));
      route();
    } catch (ex) { toast(ex.message, true); }
  };
  const subForm = document.getElementById('sub');
  if (subForm) {
    const src = subForm.src;
    const sync = () => {
      const opt = src.selectedOptions[0];
      const m3u = src.value === 'm3u';
      const templM3u = opt?.dataset.type === 'M3U';
      subForm.querySelector('[data-src=login]').hidden = m3u || templM3u || src.value === 'custom';
      subForm.querySelector('[data-src=m3u]').hidden = !m3u;
    };
    src.onchange = sync;
    sync();
    const playlist = () => {
      const f = new FormData(subForm);
      if (f.get('src') === 'm3u') return { type: 'M3U', url: f.get('url').trim(), name: 'VIP' };
      if (f.get('src') === 'custom' || !f.get('src')) return null;
      return { templateId: +f.get('src'), username: f.get('username').trim(), password: f.get('password').trim() };
    };
    subForm.onsubmit = (e) => {
      e.preventDefault();
      act({ kind: 'active', until: d.state === 'active' ? d.expires : undefined, playlist: playlist() },
        () => (live ? 'Saved. The TV picks it up within a few seconds.' : 'Activated. The TV opens within a few seconds.'));
    };
    document.getElementById('expire')?.addEventListener('click', () => {
      if (!confirm('Expire this subscription now? The TV shows "expired" with your contact.')) return;
      act({ kind: 'expire' }, () => 'Expired.');
    });
    document.getElementById('trial')?.addEventListener('click', () =>
      act({ kind: 'trial', days: s.defaultTrialDays, playlist: playlist() }, (r) => `Free trial until ${fmtDate(r.expires)}.`));
  }
  document.getElementById('link')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    try {
      const l = await api(dev(d.mac) + '/links', { method: 'POST', body: { code: new FormData(e.target).get('code') } });
      toast(`${fmtCode(l.code)} linked. It opens within a few seconds.`);
      route();
    } catch (ex) { toast(ex.message, true); }
  });
  document.querySelectorAll('[data-unlink]').forEach((b) => (b.onclick = async () => {
    if (!confirm('Unlink this TV? It goes back to the code screen.')) return;
    await api(dev(d.mac) + '/links/' + encodeURIComponent(b.dataset.unlink), { method: 'DELETE' });
    route();
  }));
  document.getElementById('unlinkme')?.addEventListener('click', async () => {
    if (!confirm('Unlink this TV? It goes back to the code screen.')) return;
    await api(dev(d.parent.mac) + '/links/' + encodeURIComponent(d.mac), { method: 'DELETE' });
    route();
  });

  const form = document.getElementById('info');
  form.onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(form);
    const body = { name: f.get('name'), notes: f.get('notes') };
    if (f.has('expires') && d.state === 'active') body.expires = fromInputDate(f.get('expires'));
    try {
      await api(dev(d.mac), { method: 'PATCH', body });
      toast('Saved.');
      route();
    } catch (ex) { toast(ex.message, true); }
  };
  document.getElementById('blk').onclick = async () => {
    const block = d.status !== 'blocked';
    if (block && !confirm('Block this device? The TV shows the blocked screen until you unblock it.')) return;
    // Unblocking gives back what it had: a subscription, or the code screen if it never had one.
    const status = block ? 'blocked' : d.expires || d.playlists.length ? 'active' : 'inactive';
    await api(dev(d.mac), { method: 'PATCH', body: { status } });
    route();
  };
  document.getElementById('del').onclick = async () => {
    if (!confirm(`Delete ${d.mac}? Its playlists are removed. If the app opens again, it comes back as a new device.`)) return;
    await api(dev(d.mac), { method: 'DELETE' });
    location.hash = '#/devices';
  };
  document.getElementById('addpl')?.addEventListener('click', () => playlistDialog(d.mac, null));
  document.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => playlistDialog(d.mac, d.playlists.find((p) => p.id === +b.dataset.edit))));
  document.querySelectorAll('[data-delpl]').forEach((b) => (b.onclick = async () => {
    if (!confirm('Remove this playlist from the device?')) return;
    await api('/playlists/' + b.dataset.delpl, { method: 'DELETE' });
    route();
  }));
  document.getElementById('addmsg').onclick = () => messageDialog(d.mac);
  bindMessageDeletes();
  document.getElementById('cust').onclick = () => customerPicker(d);
  document.getElementById('move')?.addEventListener('click', () => dialog(`
    <h2>Move to a new device</h2>
    <div class="dim small">For a customer who changed TV or box. Their subscription, playlists and messages move to the new device,
      and this one goes back to the code screen. Open the app on the new device first.</div>
    <label>Code or MAC of the new device<input name="to" class="mono" required placeholder="395 587" autocomplete="off"></label>`, async (f) => {
    const n = await api(dev(d.mac) + '/move', { method: 'POST', body: { to: f.get('to') } });
    toast(`Moved to ${fmtCode(n.code)}. The new device opens within seconds.`);
    location.hash = '#/device/' + encodeURIComponent(n.mac);
  }, 'Move'));
}

async function customerPicker(d) {
  const list = await api('/customers');
  const dlg = dialog(`
    <h2>Customer for ${esc(fmtCode(d.code))}</h2>
    <label>Existing customer
      <select name="cid">
        <option value="">— New customer —</option>
        ${list.map((c) => `<option value="${c.id}" ${d.customer?.id === c.id ? 'selected' : ''}>${esc(c.name || 'No name')}${c.phone ? ' · +' + esc(c.phone) : ''} (${c.devices.length})</option>`).join('')}
      </select>
    </label>
    <div class="stack" data-new>
      <label>Name<input name="name" autocomplete="off" value="${esc(d.customer ? '' : d.name)}"></label>
      <label>WhatsApp / phone, with country code<input name="phone" inputmode="tel" placeholder="+44 7700 900123" autocomplete="off"></label>
    </div>
    ${d.customer ? '<label class="check"><input type="checkbox" name="unlink"> Remove this device from its customer</label>' : ''}`, async (f) => {
    if (f.get('unlink')) {
      await api('/devices/' + encodeURIComponent(d.mac), { method: 'PATCH', body: { customerId: null } });
    } else if (f.get('cid')) {
      await api('/devices/' + encodeURIComponent(d.mac), { method: 'PATCH', body: { customerId: +f.get('cid') } });
    } else {
      await api('/customers', { method: 'POST', body: { name: f.get('name'), phone: f.get('phone'), mac: d.mac } });
    }
    route();
  });
  const sel = dlg.querySelector('[name=cid]');
  const sync = () => (dlg.querySelector('[data-new]').hidden = !!sel.value);
  sel.onchange = sync;
  sync();
}

function activityList(list, withDevice) {
  if (!list.length) return '<div class="dim">Nothing yet.</div>';
  return `<table class="table act"><tbody>${list.map((a) => `
    <tr><td class="small dim nowrap">${esc(new Date(a.at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }))}</td>
      <td><b>${esc(a.action)}</b>${a.detail ? ` <span class="dim small">${esc(a.detail)}</span>` : ''}</td>
      ${withDevice ? `<td class="mono small">${a.mac ? `<a href="#/device/${encodeURIComponent(a.mac)}">${esc(a.code ? fmtCode(a.code) : a.mac)}</a>` : ''}</td>` : ''}
      <td class="small dim">${esc(a.actor)}</td></tr>`).join('')}</tbody></table>`;
}

// ---------- customers ----------
async function pageCustomers() {
  const list = await api('/customers');
  const q = sessionStorage.getItem('vip_cq') || '';
  shell('customers', `
    <div class="head"><h1 class="grow">Customers</h1><button class="primary" id="add">Add customer</button></div>
    <div class="card">
      <input id="q" placeholder="Name, phone or note" value="${esc(q)}" autocomplete="off" style="margin-bottom:8px">
      <table class="table cards"><thead><tr><th>Customer</th><th>Phone</th><th>Devices</th><th>Next expiry</th><th></th></tr></thead><tbody id="rows"></tbody></table>
    </div>`);
  const rows = document.getElementById('rows');
  const draw = () => {
    const t = document.getElementById('q').value.trim().toLowerCase();
    const digits = t.replace(/\D/g, '');
    const l = list.filter((c) => !t || c.name.toLowerCase().includes(t) || c.notes.toLowerCase().includes(t) || (digits.length >= 3 && c.phone.includes(digits)));
    rows.innerHTML = l.length ? l.map((c) => `
      <tr class="click" data-id="${c.id}">
        <td data-l="Customer"><b>${esc(c.name || 'No name')}</b></td>
        <td data-l="Phone" class="small">${c.phone ? '+' + esc(c.phone) : '<span class="dim">—</span>'}</td>
        <td data-l="Devices">${c.devices.map((d) => pill(d.state)).join(' ') || '<span class="dim">None</span>'}</td>
        <td data-l="Next expiry">${c.nextExpiry ? fmtDate(c.nextExpiry) : '—'}</td>
        <td class="acts" data-l="">${c.phone ? `<a class="btn xs wa" target="_blank" rel="noopener" href="${esc(waLink(c.phone, ''))}">WhatsApp</a>` : ''}</td>
      </tr>`).join('') : `<tr><td colspan="5" class="empty">${list.length ? 'No customer matches.' : 'No customers yet. Open a device and press "Link to a customer".'}</td></tr>`;
    rows.querySelectorAll('tr[data-id]').forEach((tr) => (tr.onclick = (e) => {
      if (e.target.closest('.acts')) return;
      location.hash = '#/customer/' + tr.dataset.id;
    }));
  };
  draw();
  document.getElementById('q').oninput = (e) => {
    sessionStorage.setItem('vip_cq', e.target.value);
    draw();
  };
  document.getElementById('add').onclick = () => dialog(`
    <h2>Add customer</h2>
    <label>Name<input name="name" autocomplete="off"></label>
    <label>WhatsApp / phone, with country code<input name="phone" inputmode="tel" placeholder="+44 7700 900123" autocomplete="off"></label>
    <label>Code of a device to add now (optional)<input name="code" class="mono" placeholder="395 587" autocomplete="off"></label>`, async (f) => {
    let mac = null;
    const code = String(f.get('code') || '').replace(/\s/g, '');
    if (code) {
      const found = (await api('/devices?q=' + encodeURIComponent(code))).find((d) => d.code === code);
      if (!found) throw new Error('No device with that code.');
      mac = found.mac;
    }
    const c = await api('/customers', { method: 'POST', body: { name: f.get('name'), phone: f.get('phone'), mac } });
    location.hash = '#/customer/' + c.id;
  });
}

async function pageCustomer(id) {
  const [c, s] = await Promise.all([api('/customers/' + id), settingsCached()]);
  shell('customers', `
    <div class="head"><a href="#/customers" class="btn ghost">‹ Customers</a><h1 class="grow">${esc(c.name || 'No name')}</h1>
      ${c.phone ? `<a class="btn wa" target="_blank" rel="noopener" href="${esc(waLink(c.phone, ''))}">WhatsApp</a>` : ''}</div>
    <div class="stack">
      <form class="card stack" id="f">
        <div class="grid2">
          <label>Name<input name="name" value="${esc(c.name)}"></label>
          <label>WhatsApp / phone, with country code<input name="phone" inputmode="tel" value="${esc(c.phone ? '+' + c.phone : '')}"></label>
        </div>
        <label>Notes<textarea name="notes">${esc(c.notes)}</textarea></label>
        <div class="row"><button class="primary" type="submit">Save</button><span style="flex:1"></span><button type="button" class="danger" id="del">Delete customer</button></div>
      </form>
      <div class="card stack">
        <div class="row"><h2 style="flex:1">Devices</h2><button id="link">Add a device by code</button></div>
        ${c.devices.length ? `
          <div class="row"><span class="dim small">All devices:</span>
            <button data-all="activate">Activate</button><button data-all="expire">Expire</button></div>
          <table class="table cards"><thead><tr><th>Code</th><th>Device</th><th>Expires</th><th>Status</th><th></th></tr></thead><tbody>
          ${c.devices.map((d) => `<tr class="click" data-mac="${esc(d.mac)}">
            <td class="mono code" data-l="Code">${esc(fmtCode(d.code))}</td>
            <td data-l="Device">${esc(d.name || d.model || '—')}${d.name && d.model ? `<div class="dim small">${esc(d.model)}</div>` : ''}</td>
            <td data-l="Expires">${fmtDate(d.expires)}</td><td data-l="Status">${pill(d.state)}</td>
            <td class="acts" data-l="">${(d.state === 'expired' || isExpiring(d)) && c.phone ? `<a class="btn xs wa" target="_blank" rel="noopener" href="${esc(waLink(c.phone, reminderText({ ...d, name: c.name })))}">Reminder</a>` : ''}</td>
          </tr>`).join('')}</tbody></table>` : '<div class="dim">No devices yet.</div>'}
      </div>
    </div>`);
  document.getElementById('f').onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    try {
      await api('/customers/' + c.id, { method: 'PATCH', body: { name: f.get('name'), phone: f.get('phone'), notes: f.get('notes') } });
      toast('Saved.');
      route();
    } catch (ex) { toast(ex.message, true); }
  };
  document.getElementById('del').onclick = async () => {
    if (!confirm('Delete this customer? Their devices stay, without a customer.')) return;
    await api('/customers/' + c.id, { method: 'DELETE' });
    location.hash = '#/customers';
  };
  document.querySelectorAll('tr[data-mac]').forEach((tr) => (tr.onclick = (e) => {
    if (e.target.closest('.acts')) return;
    location.hash = '#/device/' + encodeURIComponent(tr.dataset.mac);
  }));
  document.querySelectorAll('[data-all]').forEach((b) => (b.onclick = async () => {
    try {
      const macs = c.devices.filter((d) => d.state !== 'blocked' && !d.parentMac).map((d) => d.mac);
      const r = await api('/devices/bulk', { method: 'POST', body: { macs, action: b.dataset.all } });
      toast(`${r.done} ${r.done === 1 ? 'device' : 'devices'} ${b.dataset.all === 'expire' ? 'expired' : 'activated'}.`);
      route();
    } catch (ex) { toast(ex.message, true); }
  }));
  document.getElementById('link').onclick = () => dialog(`
    <h2>Add a device</h2>
    <label>Activation code shown on the TV<input name="code" class="mono" required placeholder="395 587" autocomplete="off"></label>`, async (f) => {
    const code = String(f.get('code')).replace(/\s/g, '');
    const found = (await api('/devices?q=' + encodeURIComponent(code))).find((d) => d.code === code);
    if (!found) throw new Error('No device with that code.');
    await api('/devices/' + encodeURIComponent(found.mac), { method: 'PATCH', body: { customerId: c.id } });
    route();
  }, 'Add');
  void s;
}

// ---------- problems ----------
// Servers whose lists fail to load on customers' devices, and app crashes.
async function pageProblems() {
  const r = await api('/reports');
  const servers = r.servers.length ? `<table class="table"><thead><tr><th>Server</th><th>Last 24 h</th><th>7 days</th><th>Devices</th><th>Last</th><th>Last error</th></tr></thead><tbody>${r.servers.map((x) => `
    <tr class="${x.day ? 'bad' : ''}"><td class="mono">${esc(x.host || 'Unknown')}</td><td><b>${x.day}</b></td><td>${x.total}</td><td>${x.devices}</td>
      <td class="small dim nowrap">${esc(ago(x.last))}</td><td class="small">${esc(x.message)}</td></tr>`).join('')}</tbody></table>`
    : '<div class="dim">No failed list loads in the last 7 days.</div>';
  const groups = r.crashGroups.length ? `<table class="table"><thead><tr><th>Crash</th><th>Times</th><th>Devices</th><th>Versions</th><th>Last</th></tr></thead><tbody>${r.crashGroups.map((x) => `
    <tr><td class="small mono">${esc(x.message)}</td><td><b>${x.count}</b></td><td>${x.devices}</td><td class="small">${esc(x.versions || '')}</td>
      <td class="small dim nowrap">${esc(ago(x.last))}</td></tr>`).join('')}</tbody></table>`
    : '<div class="dim">No crashes in the last 7 days.</div>';
  const latest = r.crashes.slice(0, 50).map((c) => `
    <details class="crash"><summary><span class="small dim nowrap">${esc(new Date(c.at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }))}</span>
      <b>${esc(c.message)}</b> <span class="small dim">${esc(c.model)} · ${esc(c.version)}</span>
      ${c.code ? ` · <a href="#/device/${encodeURIComponent(c.mac)}">${esc(fmtCode(c.code))}</a>` : ''}</summary>
      <pre class="small">${esc(c.detail)}</pre></details>`).join('');
  shell('problems', `
    <div class="head"><h1 class="grow">Problems</h1><button class="ghost" id="clearreports">Clear all</button></div>
    <div class="card stack"><h3>Servers with failing lists (7 days)</h3>${servers}</div>
    <div class="card stack"><h3>Crashes (7 days)</h3>${groups}</div>
    ${latest ? `<div class="card stack"><h3>Latest crashes</h3>${latest}</div>` : ''}`);
  document.getElementById('clearreports').onclick = async () => {
    if (!confirm('Delete all problem reports?')) return;
    await api('/reports', { method: 'DELETE' });
    toast('Cleared');
    route();
  };
}

// ---------- activity ----------
async function pageActivity() {
  const list = await api('/activity?limit=500');
  shell('activity', `
    <div class="head"><h1 class="grow">Activity</h1></div>
    <div class="card">${activityList(list, true)}</div>`);
}

function playlistDialog(mac, p, library = false) {
  const type = p?.type || 'XTREAM';
  const dlg = dialog(`
    <h2>${p ? 'Edit playlist' : 'Add playlist'}</h2>
    <label>Type<select name="type"><option value="XTREAM" ${type === 'XTREAM' ? 'selected' : ''}>Xtream Codes login</option><option value="M3U" ${type === 'M3U' ? 'selected' : ''}>M3U link</option></select></label>
    <label>Name shown in the app<input name="name" required maxlength="60" value="${esc(p?.name || 'VIP')}"></label>
    <div data-t="XTREAM" class="stack">
      <label>Server URL<input name="server" placeholder="http://host:8080" value="${esc(p?.server)}"></label>
      <div class="grid2"><label>Username<input name="username" autocomplete="off" value="${esc(p?.username)}"></label>
      <label>Password<input name="password" autocomplete="off" value="${esc(p?.password)}"></label></div>
    </div>
    <div data-t="M3U" class="stack"><label>M3U link<input name="url" placeholder="http://…/get.php?…" value="${esc(p?.url)}"></label></div>`,
  async (f) => {
    const body = Object.fromEntries(f.entries());
    if (library) {
      await api(p ? '/templates/' + p.id : '/templates', { method: p ? 'PUT' : 'POST', body });
      route();
      return;
    }
    if (p) await api('/playlists/' + p.id, { method: 'PUT', body });
    else await api('/devices/' + encodeURIComponent(mac) + '/playlists', { method: 'POST', body });
    toast('Saved. It shows up in the app the next time it opens.');
    route();
  });
  const sel = dlg.querySelector('[name=type]');
  const sync = () => dlg.querySelectorAll('[data-t]').forEach((el) => (el.hidden = el.dataset.t !== sel.value));
  sel.onchange = sync;
  sync();
}

// ---------- saved servers ----------
function serverDialog(t) {
  const type = t?.type || 'XTREAM';
  const dlg = dialog(`
    <h2>${t ? 'Edit server' : 'Add server'}</h2>
    <label>Name shown in the app<input name="name" required maxlength="60" value="${esc(t?.name || 'VIP')}"></label>
    <label>Kind<select name="type"><option value="XTREAM" ${type === 'XTREAM' ? 'selected' : ''}>Xtream server (each customer has a username and password)</option>
      <option value="M3U" ${type === 'M3U' ? 'selected' : ''}>One M3U link for everyone</option></select></label>
    <label data-t="XTREAM">Host<input name="server" placeholder="http://line.example.com:8080" value="${esc(t?.server)}"></label>
    <label data-t="M3U">M3U link<input name="url" placeholder="http://…/get.php?…" value="${esc(t?.url)}"></label>
    ${t ? '<div class="dim small">A new host or name is sent to every customer on this server. Their usernames and passwords stay.</div>' : ''}`,
  async (f) => {
    const body = { name: f.get('name'), type: f.get('type'), server: f.get('server'), url: f.get('url') };
    await api(t ? '/templates/' + t.id : '/templates', { method: t ? 'PUT' : 'POST', body });
    route();
  });
  const sel = dlg.querySelector('[name=type]');
  const sync = () => dlg.querySelectorAll('[data-t]').forEach((el) => (el.hidden = el.dataset.t !== sel.value));
  sel.onchange = sync;
  sync();
}

async function pageLibrary() {
  const [list, s] = await Promise.all([api('/templates'), api('/settings')]);
  shell('library', `
    <div class="head"><h1 class="grow">Servers</h1><button class="primary" id="add">Add server</button></div>
    <div class="card stack">
      <div class="dim small">Save each server once (for example VIP and its host). When you activate a customer you pick it and type only their username and password.</div>
      ${list.length ? `<table class="table"><tbody>${list.map((p) => `
        <tr><td><b>${esc(p.name)}</b> ${s.defaultTemplate === p.id ? '<span class="pill trial">Default</span>' : ''}
          <div class="dim small">${p.type === 'XTREAM' ? esc(p.server) : `M3U · ${esc(shorten(p.url))}`}</div></td>
        <td style="text-align:right;white-space:nowrap">
          ${s.defaultTemplate === p.id ? '' : `<button data-def="${p.id}">Make default</button>`}
          <button data-edit="${p.id}">Edit</button> <button class="danger ghost" data-del="${p.id}">Delete</button></td></tr>`).join('')}</tbody></table>`
        : '<div class="empty">No servers yet.</div>'}
    </div>`);
  document.getElementById('add').onclick = () => serverDialog(null);
  document.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => serverDialog(list.find((p) => p.id === +b.dataset.edit))));
  document.querySelectorAll('[data-def]').forEach((b) => (b.onclick = async () => {
    await api('/settings', { method: 'PUT', body: { defaultTemplate: +b.dataset.def } });
    route();
  }));
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    if (!confirm('Delete this server? Customers who have it keep their playlist.')) return;
    await api('/templates/' + b.dataset.del, { method: 'DELETE' });
    route();
  }));
}

// ---------- messages ----------
function messageList(list) {
  const now = Date.now();
  if (!list.length) return '<div class="dim">No messages. A message pops up once on the TV the next time the app opens.</div>';
  return `<table class="table"><tbody>${list.map((m) => `
    <tr><td><b>${esc(m.title)}</b><div class="small" style="white-space:pre-wrap">${esc(m.body)}</div>
      <div class="dim small">Sent ${fmtDate(m.created)}${m.expires ? ` · ${m.expires < now ? 'ended' : 'shows until'} ${fmtDate(m.expires)}` : ''}</div></td>
    <td style="text-align:right"><button class="danger ghost" data-delmsg="${m.id}">Delete</button></td></tr>`).join('')}</tbody></table>`;
}

function bindMessageDeletes() {
  document.querySelectorAll('[data-delmsg]').forEach((b) => (b.onclick = async () => {
    if (!confirm('Delete this message?')) return;
    await api('/messages/' + b.dataset.delmsg, { method: 'DELETE' });
    route();
  }));
}

function messageDialog(mac, macs = null) {
  dialog(`
    <h2>${macs ? `Message to ${macs.length} ${macs.length === 1 ? 'device' : 'devices'}` : mac ? `Message to ${esc(mac)}` : 'Message to every device'}</h2>
    <label>Title<input name="title" required maxlength="80"></label>
    <label>Message<textarea name="body" maxlength="1000"></textarea></label>
    <label>Stop showing after (optional)<input type="date" name="expires"></label>`, async (f) => {
    await api('/messages', { method: 'POST', body: { ...(macs ? { macs } : { mac }), title: f.get('title'), body: f.get('body'), expires: fromInputDate(f.get('expires')) } });
    toast('Sent. It pops up the next time the app opens.');
    route();
  }, 'Send');
}

const MSG_GROUPS = [
  ['1', 'Ends within 1 day', (d, now) => (d.state === 'active' || d.state === 'trial') && d.expires && d.expires - now <= 86400000],
  ['3', 'Ends within 3 days', (d, now) => (d.state === 'active' || d.state === 'trial') && d.expires && d.expires - now <= 3 * 86400000],
  ['trial', 'On trial', (d) => d.state === 'trial'],
  ['expired', 'Expired', (d) => d.state === 'expired'],
  ['active', 'Active', (d) => d.state === 'active'],
];

async function pageMessages() {
  const [list, devices] = await Promise.all([api('/messages'), api('/devices')]);
  const now = Date.now();
  const mains = devices.filter((d) => !d.parentMac);
  const selected = new Set();
  shell('messages', `
    <div class="head"><h1 class="grow">Messages</h1><button id="all">Message every device</button></div>
    <div class="stack">
      <div class="card stack">
        <h2>Send to chosen devices</h2>
        <div class="dim small">Pick a group or tick devices, then send. Linked TVs get it too. It pops up once on the TV.</div>
        <div class="chips" id="groups">${MSG_GROUPS.map(([k, label, f]) => `<button data-g="${k}">${label} · ${mains.filter((d) => f(d, now)).length}</button>`).join('')}<button data-g="none" class="ghost">Clear</button></div>
        <input id="mq" placeholder="Search code, name or phone" autocomplete="off">
        <div class="pick" id="pick"></div>
        <div class="row"><button class="primary" id="send" disabled>Send message</button><span class="dim small" id="cnt"></span></div>
      </div>
      <div class="card stack">
        <h2>Sent to every device</h2>
        ${messageList(list)}
      </div>
    </div>`);
  const pick = document.getElementById('pick');
  const draw = () => {
    const t = document.getElementById('mq').value.trim().toLowerCase();
    const shown = mains.filter((d) => !t || (d.code || '').includes(t.replace(/\s/g, '')) || d.customerName.toLowerCase().includes(t) || (d.phone || '').includes(t.replace(/\D/g, '') || '¤'));
    pick.innerHTML = shown.length ? shown.map((d) => `
      <label class="check pickrow"><input type="checkbox" data-m="${esc(d.mac)}" ${selected.has(d.mac) ? 'checked' : ''}>
        <span class="mono code">${esc(fmtCode(d.code))}</span><span>${esc(d.customerName) || '<span class="dim">No name</span>'}</span>
        <span class="dim small" style="margin-left:auto">${d.expires ? fmtDate(d.expires) : ''}</span>${pill(d.state)}</label>`).join('')
      : '<div class="dim">No devices.</div>';
    pick.querySelectorAll('[data-m]').forEach((c) => (c.onchange = () => {
      if (c.checked) selected.add(c.dataset.m); else selected.delete(c.dataset.m);
      sync();
    }));
    sync();
  };
  const sync = () => {
    document.getElementById('send').disabled = !selected.size;
    document.getElementById('cnt').textContent = selected.size ? `${selected.size} selected` : '';
  };
  document.querySelectorAll('[data-g]').forEach((b) => (b.onclick = () => {
    selected.clear();
    const g = MSG_GROUPS.find(([k]) => k === b.dataset.g);
    if (g) mains.filter((d) => g[2](d, now)).forEach((d) => selected.add(d.mac));
    document.querySelectorAll('[data-g]').forEach((x) => x.classList.toggle('on', x === b && !!g));
    draw();
  }));
  document.getElementById('mq').oninput = draw;
  document.getElementById('send').onclick = () => messageDialog(null, [...selected]);
  document.getElementById('all').onclick = () => messageDialog(null);
  draw();
  bindMessageDeletes();
}

// ---------- offers ----------
async function pageOffers() {
  const list = await api('/offers');
  shell('offers', `
    <div class="head"><h1 class="grow">Offers</h1><button class="primary" id="add">New offer</button></div>
    <div class="stack">
      ${list.length ? list.map((o) => `
        <div class="card offer">
          ${o.image ? `<img src="${esc(o.image)}" alt="" loading="lazy" referrerpolicy="no-referrer">` : '<div class="ph"></div>'}
          <div><h3>${esc(o.title)} ${o.active ? '' : '<span class="pill inactive">Hidden</span>'}</h3><div class="dim small">${esc(o.body)}</div>${o.link ? `<div class="small">${esc(o.link)}</div>` : ''}</div>
          <div class="row"><button data-edit="${o.id}">Edit</button><button class="danger ghost" data-del="${o.id}">Delete</button></div>
        </div>`).join('') : '<div class="card empty">No offers. They show on the Offers screen in the app.</div>'}
    </div>`);
  document.getElementById('add').onclick = () => offerDialog(null);
  document.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => offerDialog(list.find((o) => o.id === +b.dataset.edit))));
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    if (!confirm('Delete this offer?')) return;
    await api('/offers/' + b.dataset.del, { method: 'DELETE' });
    route();
  }));
}

function offerDialog(o) {
  dialog(`
    <h2>${o ? 'Edit offer' : 'New offer'}</h2>
    <label>Title<input name="title" required maxlength="80" value="${esc(o?.title)}"></label>
    <label>Details<textarea name="body" maxlength="1000">${esc(o?.body)}</textarea></label>
    <label>Image link (optional)<input name="image" placeholder="https://…/banner.jpg" value="${esc(o?.image)}"></label>
    <label>Contact shown under it (optional)<input name="link" placeholder="WhatsApp +1 555 0100" value="${esc(o?.link)}"></label>
    <label class="check"><input type="checkbox" name="active" ${!o || o.active ? 'checked' : ''}> Show in the app</label>`, async (f) => {
    const body = { title: f.get('title'), body: f.get('body'), image: f.get('image'), link: f.get('link'), active: !!f.get('active') };
    await api(o ? '/offers/' + o.id : '/offers', { method: o ? 'PUT' : 'POST', body });
    route();
  });
}

// ---------- update ----------
async function pageUpdate() {
  const s = await api('/settings');
  const u = s.update || {};
  shell('update', `
    <div class="head"><h1 class="grow">App update</h1></div>
    <form class="card stack" id="f">
      <div class="dim small">Every device with a lower version code offers this version when the app opens.
        With nothing published here, the app checks the newest GitHub build itself.</div>
      <div class="row"><button type="button" id="gh">Use the newest GitHub build</button><span class="dim small" id="ghinfo"></span></div>
      <div class="grid2">
        <label>Version code<input name="versionCode" type="number" min="1" value="${esc(u.versionCode || '')}"></label>
        <label>Version name<input name="versionName" value="${esc(u.versionName || '')}" placeholder="0.4.40"></label>
      </div>
      <label>APK link<input name="apk" value="${esc(u.apk || '')}" placeholder="https://…/VIP-Player.apk"></label>
      <label>What's new (optional)<textarea name="notes">${esc(u.notes || '')}</textarea></label>
      <label class="check"><input type="checkbox" name="force" ${u.force ? 'checked' : ''}> Required update (customers cannot skip it)</label>
      <div class="row"><button class="primary" type="submit">Publish update</button>${s.update ? '<button type="button" class="danger ghost" id="clear">Stop offering this update</button>' : ''}</div>
    </form>`);
  const form = document.getElementById('f');
  document.getElementById('gh').onclick = async () => {
    const info = document.getElementById('ghinfo');
    info.textContent = 'Checking…';
    try {
      const b = await api('/github-latest');
      form.versionCode.value = b.versionCode;
      form.versionName.value = b.versionName;
      form.apk.value = b.apk;
      info.textContent = `Newest build: ${b.versionName}`;
    } catch (e) {
      info.textContent = e.message;
    }
  };
  form.onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(form);
    try {
      await api('/settings', { method: 'PUT', body: { update: { versionCode: +f.get('versionCode'), versionName: f.get('versionName'), apk: f.get('apk'), notes: f.get('notes'), force: !!f.get('force') } } });
      toast('Published.');
      route();
    } catch (ex) { toast(ex.message, true); }
  };
  const clear = document.getElementById('clear');
  if (clear) clear.onclick = async () => {
    await api('/settings', { method: 'PUT', body: { update: null } });
    route();
  };
}

// ---------- settings ----------
async function pageSettings() {
  const s = await api('/settings');
  shell('settings', `
    <div class="head"><h1 class="grow">Settings</h1></div>
    <div class="stack">
      <form class="card stack" id="f">
        <h2>New devices</h2>
        <label>The first time the app opens on a new device
          <select name="newDevices">
            <option value="locked" ${s.newDevices === 'locked' ? 'selected' : ''}>Show the activation code until you activate it</option>
            <option value="trial" ${s.newDevices === 'trial' ? 'selected' : ''}>Start a free trial by itself</option>
            <option value="free" ${s.newDevices === 'free' ? 'selected' : ''}>Free, never locked</option>
          </select>
        </label>
        <label>Automatic trial length in days<input type="number" name="trialDays" min="1" max="90" value="${esc(s.trialDays)}"></label>
        <label>Your WhatsApp number, with country code (the QR code on the TV opens a chat with you)
          <input name="whatsapp" inputmode="tel" value="${esc(s.whatsapp ? '+' + s.whatsapp : '')}" placeholder="+44 7700 900123"></label>
        <label>Other contact shown on the TV (optional)<input name="support" value="${esc(s.support)}" placeholder="Telegram @yourname"></label>
        <h2 style="margin-top:8px">Free trial button</h2>
        <div class="grid2">
          <label>Pre-selected trial<select name="defaultTrialDays">${[1, 3, 7].map((n) => `<option value="${n}" ${s.defaultTrialDays === n ? 'selected' : ''}>${n} ${n === 1 ? 'day' : 'days'}</option>`).join('')}</select></label>

        </div>
        <div><button class="primary" type="submit">Save settings</button></div>
      </form>
      <form class="card stack" id="pw">
        <h2>Admin password</h2>
        <div class="grid2"><label>New password<input type="password" name="p1" minlength="8" required autocomplete="new-password"></label>
        <label>Repeat it<input type="password" name="p2" minlength="8" required autocomplete="new-password"></label></div>
        <div><button type="submit">Change password</button></div>
      </form>
      <div class="card stack" id="tfa"></div>
      <div class="card stack" id="bk"></div>
    </div>`);
  drawTwoFactor();
  drawBackups();
  document.getElementById('f').onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    try {
      await api('/settings', { method: 'PUT', body: { newDevices: f.get('newDevices'), trialDays: +f.get('trialDays'), support: f.get('support'), whatsapp: f.get('whatsapp'), defaultTrialDays: +f.get('defaultTrialDays') } });
      toast('Saved.');
    } catch (ex) { toast(ex.message, true); }
  };
  document.getElementById('pw').onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    if (f.get('p1') !== f.get('p2')) return toast('The passwords do not match.', true);
    try {
      await api('/password', { method: 'POST', body: { password: f.get('p1') } });
      toast('Password changed.');
      e.target.reset();
    } catch (ex) { toast(ex.message, true); }
  };
}

function recoveryHtml(codes) {
  return `<div class="note">Save these recovery codes somewhere safe (a note on your computer or a photo). Each one signs you in once if you lose your phone.</div>
    <div class="codes mono">${codes.map((c) => `<span>${esc(c)}</span>`).join('')}</div>
    <div class="row"><button type="button" id="copyrec">Copy codes</button></div>`;
}
function bindCopy(root, codes) {
  root.querySelector('#copyrec').onclick = () => navigator.clipboard.writeText(codes.join('\n')).then(() => toast('Copied.'), () => toast('Select the codes and copy them.', true));
}

async function drawTwoFactor() {
  const el = document.getElementById('tfa');
  const t = await api('/2fa');
  el.innerHTML = `
    <div class="row"><h2 style="flex:1">Two-factor sign-in</h2><span class="pill ${t.enabled ? 'active' : 'inactive'}">${t.enabled ? 'On' : 'Off'}</span></div>
    <div class="dim small">${t.enabled
      ? `Signing in needs your password and a 6-digit code from your phone. ${t.recoveryLeft} recovery ${t.recoveryLeft === 1 ? 'code' : 'codes'} left.`
      : 'Ask for a 6-digit code from an app on your phone (Google Authenticator, Microsoft Authenticator, Authy) when signing in, so a stolen password is not enough.'}</div>
    <div class="row">${t.enabled
      ? '<button id="newrec">New recovery codes</button><button class="danger" id="off">Turn off</button>'
      : '<button class="primary" id="on">Turn on</button>'}</div>`;
  el.querySelector('#on')?.addEventListener('click', async () => {
    let setup;
    try { setup = await api('/2fa/setup', { method: 'POST' }); } catch (ex) { return toast(ex.message, true); }
    dialog(`
      <h2>Turn on two-factor sign-in</h2>
      <div class="dim small">1. Open your authenticator app and add an account by scanning this code.</div>
      <div class="qrbox">${setup.qr}</div>
      <div class="dim small">Can't scan? Enter this key: <span class="mono" style="color:var(--text);word-break:break-all">${esc(setup.secret.match(/.{1,4}/g).join(' '))}</span></div>
      <label>2. Type the 6-digit code the app shows<input name="code" class="mono otp" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required></label>`,
    async (fd) => {
      const r = await api('/2fa/enable', { method: 'POST', body: { code: fd.get('code') } });
      const d = dialog(`<h2>Two-factor sign-in is on</h2>${recoveryHtml(r.recovery)}`, async () => {}, 'Done');
      d.querySelector('[data-cancel]').hidden = true;
      bindCopy(d, r.recovery);
      drawTwoFactor();
    }, 'Turn on');
  });
  el.querySelector('#off')?.addEventListener('click', () => dialog(`
    <h2>Turn off two-factor sign-in</h2>
    <label>Your password<input name="password" type="password" autocomplete="current-password" required></label>`,
  async (fd) => {
    await api('/2fa/disable', { method: 'POST', body: { password: fd.get('password') } });
    toast('Two-factor sign-in is off.');
    drawTwoFactor();
  }, 'Turn off'));
  el.querySelector('#newrec')?.addEventListener('click', () => dialog(`
    <h2>New recovery codes</h2>
    <div class="dim small">Your old recovery codes stop working.</div>
    <label>6-digit code from your authenticator app<input name="code" class="mono otp" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required></label>`,
  async (fd) => {
    const r = await api('/2fa/recovery', { method: 'POST', body: { code: fd.get('code') } });
    const d = dialog(`<h2>New recovery codes</h2>${recoveryHtml(r.recovery)}`, async () => {}, 'Done');
    d.querySelector('[data-cancel]').hidden = true;
    bindCopy(d, r.recovery);
    drawTwoFactor();
  }, 'Make new codes'));
}

const fmtSize = (n) => (n > 1048576 ? (n / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(n / 1024)) + ' KB');
async function drawBackups() {
  const el = document.getElementById('bk');
  const list = await api('/backups');
  el.innerHTML = `
    <div class="row"><h2 style="flex:1">Backups</h2><button id="bknow">Back up now</button></div>
    <div class="dim small">The panel copies its database every day and keeps the last 14 copies on the server. Download one now and then to keep a copy off the server too.</div>
    ${list.length ? `<table class="table"><tbody>${list.map((b) => `
      <tr><td>${esc(new Date(b.at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }))}</td>
      <td class="dim small">${fmtSize(b.size)}</td>
      <td style="text-align:right"><a class="btn xs" href="/admin/api/backups/${encodeURIComponent(b.name)}" download>Download</a></td></tr>`).join('')}</tbody></table>`
      : '<div class="dim small">No backup yet. The first one is made a minute after the panel starts.</div>'}`;
  el.querySelector('#bknow').onclick = async (e) => {
    e.target.disabled = true;
    try {
      await api('/backups', { method: 'POST' });
      toast('Backup made.');
      drawBackups();
    } catch (ex) {
      e.target.disabled = false;
      toast(ex.message, true);
    }
  };
}

// ---------- resellers (admin) ----------
function creditLog(list) {
  if (!list.length) return '<div class="dim">No credit moves yet.</div>';
  return `<table class="table act"><tbody>${list.map((c) => `
    <tr><td class="small dim nowrap">${esc(new Date(c.at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }))}</td>
      <td>${esc(c.reason)}${c.mac ? ` <a class="mono small" href="#/device/${encodeURIComponent(c.mac)}">open</a>` : ''}</td>
      <td class="nowrap" style="text-align:right;font-weight:700;color:${c.amount > 0 ? 'var(--ok)' : 'var(--text)'}">${c.amount > 0 ? '+' : ''}${c.amount}</td>
      <td class="small dim nowrap" style="text-align:right">= ${c.balance}</td></tr>`).join('')}</tbody></table>`;
}

async function pageResellers() {
  const list = await api('/resellers');
  shell('resellers', `
    <div class="head"><h1 class="grow">Resellers</h1><button class="primary" id="add">Add reseller</button></div>
    <div class="note" style="margin-bottom:14px">A reseller signs in with their own username at this address (press "Reseller sign-in").
      They see only the devices they add with the code on the TV, and each month they activate uses one credit. They can't change settings, playlists in your library, offers or other devices.</div>
    <div class="card">
      <table class="table cards"><thead><tr><th>Reseller</th><th>Credits</th><th>Devices</th><th>Last sign-in</th><th>Status</th></tr></thead><tbody>
      ${list.length ? list.map((r) => `
        <tr class="click" data-id="${r.id}">
          <td data-l="Reseller"><b>${esc(r.name || r.username)}</b><div class="dim small mono">${esc(r.username)}</div></td>
          <td data-l="Credits"><b style="font-size:18px;color:var(--gold2)">${r.credits}</b></td>
          <td data-l="Devices">${r.activeDevices} active <span class="dim">of ${r.devices}</span></td>
          <td data-l="Last sign-in" class="small">${r.lastLogin ? ago(r.lastLogin) : '<span class="dim">Never</span>'}</td>
          <td data-l="Status"><span class="pill ${r.active ? 'active' : 'blocked'}">${r.active ? 'On' : 'Off'}</span></td>
        </tr>`).join('') : '<tr><td colspan="5" class="empty">No resellers yet.</td></tr>'}
      </tbody></table>
    </div>`);
  document.querySelectorAll('tr[data-id]').forEach((tr) => (tr.onclick = () => (location.hash = '#/reseller/' + tr.dataset.id)));
  document.getElementById('add').onclick = () => dialog(`
    <h2>Add reseller</h2>
    <div class="grid2">
      <label>Username (for signing in)<input name="username" required autocomplete="off" pattern="[A-Za-z0-9._\-]{3,30}" placeholder="ali"></label>
      <label>Password (at least 8 characters)<input name="password" required minlength="8" autocomplete="new-password"></label>
      <label>Name<input name="name" autocomplete="off"></label>
      <label>WhatsApp, with country code<input name="phone" inputmode="tel" placeholder="+971 50 123 4567" autocomplete="off"></label>
    </div>
    <label>Starting credits<input name="credits" type="number" min="0" value="10"></label>
    <div class="dim small">Their customers' TVs show the reseller's WhatsApp on the activation screen. Send them the username and password yourself.</div>`, async (f) => {
    const r = await api('/resellers', { method: 'POST', body: Object.fromEntries(f) });
    location.hash = '#/reseller/' + r.id;
  }, 'Add reseller');
}

async function pageReseller(id) {
  const [r, devices] = await Promise.all([api('/resellers/' + id), api('/devices?reseller=' + id)]);
  shell('resellers', `
    <div class="head"><a href="#/resellers" class="btn ghost">‹ Resellers</a>
      <div class="grow"><h1>${esc(r.name || r.username)}</h1><div class="dim small mono">${esc(r.username)}</div></div>
      <span class="pill ${r.active ? 'active' : 'blocked'}">${r.active ? 'On' : 'Off'}</span></div>
    <div class="stack">
      <div class="card stack quick">
        <div class="row"><h2 style="flex:1">Credits</h2><b style="font-size:28px;color:var(--gold2)">${r.credits}</b></div>
        <div class="row"><span class="dim small qlabel">Add</span>
          ${[5, 10, 20, 50, 100].map((n) => `<button data-cr="${n}">+${n}</button>`).join('')}
          <button data-cr="custom" class="ghost">Other amount…</button></div>
      </div>
      <form class="card stack" id="f">
        <h2>Account</h2>
        <div class="grid2">
          <label>Name<input name="name" value="${esc(r.name)}"></label>
          <label>WhatsApp, with country code<input name="phone" inputmode="tel" value="${esc(r.phone ? '+' + r.phone : '')}"></label>
          <label>New password (leave empty to keep it)<input name="password" minlength="8" autocomplete="new-password"></label>
          <label>Can sign in<select name="active"><option value="1" ${r.active ? 'selected' : ''}>Yes</option><option value="0" ${r.active ? '' : 'selected'}>No, turned off</option></select></label>
        </div>
        <label>Notes (only you see these)<textarea name="notes">${esc(r.notes)}</textarea></label>
        <div class="row"><button class="primary" type="submit">Save</button><span style="flex:1"></span><button type="button" class="danger" id="del">Delete reseller</button></div>
      </form>
      <div class="card stack">
        <h2>Devices <span class="dim small">${r.activeDevices} active of ${r.devices}</span></h2>
        ${devices.length ? `<table class="table cards"><thead><tr><th>Code</th><th>Customer</th><th>Expires</th><th>Status</th></tr></thead><tbody>${devices.map((d) => `
          <tr class="click" data-mac="${esc(d.mac)}"><td class="mono code" data-l="Code">${esc(fmtCode(d.code))}</td>
          <td data-l="Customer">${esc(d.customerName) || '<span class="dim">No name</span>'}</td>
          <td data-l="Expires">${fmtDate(d.expires)}</td><td data-l="Status">${pill(d.state)}</td></tr>`).join('')}</tbody></table>`
          : '<div class="dim">No devices yet.</div>'}
      </div>
      <div class="card stack"><h2>Credit history</h2>${creditLog(r.log)}</div>
    </div>`);
  document.querySelectorAll('tr[data-mac]').forEach((tr) => (tr.onclick = () => (location.hash = '#/device/' + encodeURIComponent(tr.dataset.mac))));
  const addCredits = async (amount, reason) => {
    try {
      await api(`/resellers/${id}/credits`, { method: 'POST', body: { amount, reason } });
      toast(`${amount > 0 ? 'Added' : 'Took back'} ${Math.abs(amount)} credits.`);
      route();
    } catch (ex) { toast(ex.message, true); }
  };
  document.querySelectorAll('[data-cr]').forEach((b) => (b.onclick = () => {
    if (b.dataset.cr !== 'custom') return addCredits(+b.dataset.cr);
    dialog(`
      <h2>Credits for ${esc(r.name || r.username)}</h2>
      <label>Amount (a minus takes credits back, like -5)<input name="amount" type="number" required></label>
      <label>Note (optional, e.g. "Paid 50 USD")<input name="reason" autocomplete="off"></label>`, async (f) => {
      await api(`/resellers/${id}/credits`, { method: 'POST', body: { amount: +f.get('amount'), reason: f.get('reason') } });
      route();
    }, 'Save');
  }));
  document.getElementById('f').onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    const body = { name: f.get('name'), phone: f.get('phone'), notes: f.get('notes'), active: f.get('active') === '1' };
    if (f.get('password')) body.password = f.get('password');
    try {
      await api('/resellers/' + id, { method: 'PATCH', body });
      toast('Saved.');
      route();
    } catch (ex) { toast(ex.message, true); }
  };
  document.getElementById('del').onclick = async () => {
    if (!confirm(`Delete ${r.username}? Their devices and customers stay and become yours. Their unused credits are lost.`)) return;
    await api('/resellers/' + id, { method: 'DELETE' });
    location.hash = '#/resellers';
  };
}

// ---------- reseller's own account ----------
async function pageAccount() {
  const c = await api('/credits');
  shell('account', `
    <div class="head"><h1 class="grow">Credits</h1></div>
    <div class="stack">
      <div class="card stack quick">
        <div class="row"><h2 style="flex:1">Your balance</h2><b style="font-size:32px;color:var(--gold2)">${c.credits}</b></div>
        <div class="dim small">One month of activation uses ${c.creditsPerMonth} ${c.creditsPerMonth === 1 ? 'credit' : 'credits'}. A free trial (up to 7 days) is possible once per new device. Contact your provider for more credits.</div>
      </div>
      <div class="card stack"><h2>History</h2>${creditLog(c.log)}</div>
      <form class="card stack" id="pw">
        <h2>Your password</h2>
        <div class="grid2"><label>New password<input type="password" name="p1" minlength="8" required autocomplete="new-password"></label>
        <label>Repeat it<input type="password" name="p2" minlength="8" required autocomplete="new-password"></label></div>
        <div><button type="submit">Change password</button></div>
      </form>
    </div>`);
  document.getElementById('pw').onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    if (f.get('p1') !== f.get('p2')) return toast('The passwords do not match.', true);
    try {
      await api('/password', { method: 'POST', body: { password: f.get('p1') } });
      toast('Password changed.');
      e.target.reset();
    } catch (ex) { toast(ex.message, true); }
  };
}

// ---------- start ----------
(async () => {
  try {
    await api('/me');
    route();
  } catch {
    if (!$app.innerHTML) renderLogin();
  }
})();
