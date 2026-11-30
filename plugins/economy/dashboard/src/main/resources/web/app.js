'use strict';
// Isles Ledger - read-only GM view of the PintEcon economy. Amounts arrive in cents.

const $ = (id) => document.getElementById(id);
let data = null;
let ledgerOffset = 0;

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const money = (c) => (c / 100).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const signed = (c) => `<span class="${c >= 0 ? 'pos' : 'neg'}">${c >= 0 ? '+' : '−'}${money(Math.abs(c))}</span>`;
const pct = (a, b) => (b > 0 ? Math.round((100 * a) / b) : 0);
const when = (ts) => new Date(ts).toLocaleString('en-US', { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit', hour12: true });
const stamp = (ts) => new Date(ts).toLocaleString('en-US', { month: 'numeric', day: 'numeric', hour: 'numeric', minute: '2-digit', hour12: true });
const pill = (level) => `<span class="pill ${esc(level)}">${esc(level)}</span>`;
const price = (p) => (p < 0 ? '—' : p.toFixed(2));

// ---- tabs ---------------------------------------------------------------------------------
document.querySelectorAll('nav button').forEach((b) => b.addEventListener('click', () => {
  document.querySelectorAll('nav button').forEach((x) => x.setAttribute('aria-selected', x === b));
  document.querySelectorAll('main > section').forEach((s) => { s.hidden = s.id !== b.dataset.tab; });
  if (b.dataset.tab === 'ledger' && !$('ledger-table').innerHTML) loadLedger(true);
}));

// ---- data ---------------------------------------------------------------------------------
async function refresh() {
  try {
    const r = await fetch('/api/snapshot', { credentials: 'same-origin' });
    if (r.status === 401) { location.href = '/'; return; }
    const d = await r.json();
    if (d.loading) { $('updated').textContent = 'Gathering data…'; return; }
    data = d;
    render();
  } catch (e) {
    $('updated').textContent = 'Connection lost - retrying…';
  }
}

function render() {
  $('updated').textContent = `Updated ${when(data.generatedAt)} · amounts in ${data.currency}`;
  renderOverview();
  renderTowns();
  renderMarket();
  renderExchange();
  renderPlayerShops();
  renderPlayers();
  renderAlerts();
}

// ---- charts -------------------------------------------------------------------------------
function chart(points, opts = {}) {
  if (!points || points.length < 2) return '<div class="empty">Not enough history yet (one point every audit).</div>';
  const W = 600, H = 140, P = 6;
  const xs = points.map((p) => p[0]), ys = points.map((p) => p[1]);
  const x0 = Math.min(...xs), x1 = Math.max(...xs);
  let y0 = Math.min(...ys), y1 = Math.max(...ys);
  if (y0 === y1) { y0 -= 1; y1 += 1; }
  const X = (x) => P + ((x - x0) / (x1 - x0 || 1)) * (W - 2 * P);
  const Y = (y) => H - 18 - ((y - y0) / (y1 - y0)) * (H - 30);
  const d = points.map((p, i) => `${i ? 'L' : 'M'}${X(p[0]).toFixed(1)},${Y(p[1]).toFixed(1)}`).join('');
  const area = `${d}L${X(x1).toFixed(1)},${H - 18}L${X(x0).toFixed(1)},${H - 18}Z`;
  const fmt = opts.fmt || ((v) => v.toLocaleString(undefined, { maximumFractionDigits: 2 }));
  return `<svg class="chart" viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" role="img" aria-label="${esc(opts.label || 'chart')}">
    <path class="area" d="${area}"></path><path class="line" d="${d}"></path>
    <text x="${P}" y="${H - 4}">${esc(when(x0))}</text>
    <text x="${W - P}" y="${H - 4}" text-anchor="end">${esc(when(x1))}</text>
    <text x="${W - P}" y="12" text-anchor="end">${esc(fmt(y1))}</text></svg>`;
}

// ---- overview -----------------------------------------------------------------------------
function renderOverview() {
  const s = data.supply;
  const bankrupt = data.towns.filter((t) => t.status === 'BANKRUPT');
  // Shop tills are split into town-owned and player-owned; empty kinds are hidden.
  const view = { ...s, townTills: s.tills - (s.playerTills || 0) };
  const parts = [['players', 'Players', 'var(--chart-2)'], ['towns', 'Towns', 'var(--ok)'],
    ['townTills', 'Town shop tills', 'var(--chart)'], ['playerTills', 'Player shop tills', 'var(--watch)'],
    ['fx', 'Exchange booths', 'var(--leak)'], ['other', 'Other', 'var(--line)'], ['reserve', 'Isles Reserve', 'var(--muted)']]
    .filter(([k]) => (view[k] || 0) > 0 || ['players', 'towns', 'reserve'].includes(k));
  const split = parts.map(([k, , c]) => `<i style="width:${pct(view[k], s.m2)}%;background:${c}"></i>`).join('');
  const legend = parts.map(([k, n, c]) => `<span><b style="background:${c}"></b>${n} ${money(view[k])} (${pct(view[k], s.m2)}%)</span>`).join('');
  $('overview').innerHTML = `
    <div class="grid">
      <div class="card"><h2>Money supply</h2><div class="big">${s.fixed ? money(s.m2) : '—'}</div>
        <div class="small">${s.fixed ? (s.drift === 0 ? '<span class="OK">Fixed ✓ - no Ducket created or destroyed</span>' : `<span class="LEAK">Drift ${money(s.drift)} - leak, see alerts</span>`) : 'Not fixed (money-supply.enabled is off)'}</div></div>
      <div class="card"><h2>Velocity (24h)</h2><div class="big">${s.velocity.toFixed(2)}×</div>
        <div class="small">How many times the supply changed hands</div></div>
      <div class="card"><h2>Towns in trouble</h2><div class="big">${data.towns.filter((t) => ['WARNING', 'CRITICAL', 'BANKRUPT'].includes(t.level)).length} / ${data.towns.length}</div>
        <div class="small">${bankrupt.length ? `<span class="BANKRUPT">Bankrupt: ${bankrupt.map((t) => esc(t.name)).join(', ')}</span>` : 'None bankrupt'}</div></div>
      <div class="card"><h2>Vault guard</h2><div style="margin-top:6px">${esc(s.guard)}</div></div>
      <div class="card wide"><h2>Where the Duckets are</h2><div class="split">${split}</div><div class="legend">${legend}</div></div>
      <div class="card wide"><h2>Held by players (7 days)</h2>${chart(data.series.players, { label: 'players', fmt: (v) => v.toLocaleString() })}</div>
      <div class="card"><h2>Isles Reserve</h2>${chart(data.series.reserve, { label: 'reserve' })}</div>
      <div class="card"><h2>Shop tills</h2>${chart(data.series.tills, { label: 'tills' })}</div>
      <div class="card"><h2>Town treasuries</h2>${chart(data.series.towns, { label: 'towns' })}</div>
      <div class="card"><h2>Velocity</h2>${chart(data.series.velocity, { label: 'velocity', fmt: (v) => v.toFixed(2) + '×' })}</div>
      <div class="card wide"><h2>Latest alerts</h2>${alertList(data.alerts.slice(0, 6))}</div>
    </div>`;
}

// ---- towns --------------------------------------------------------------------------------
function renderTowns() {
  $('towns').innerHTML = `<div class="grid">${data.towns.map((t) => {
    const inc = Object.entries(t.income24h || {}).sort((a, b) => b[1] - a[1]);
    const tills = t.tills.map((x) => `<div><span>${esc(x.title || x.section)} ${x.owner === 'PLAYER' ? '(player)' : ''}</span>
      <span>${money(x.balance)} / ${money(x.target)} ${x.status === 'BANKRUPT' ? pill('BANKRUPT') : ''}</span></div>`).join('');
    return `<div class="card"><h2>${esc(t.name)}</h2>
      <div class="big">${money(t.balance)}</div>
      <div class="bar"><i class="${esc(t.level)}" style="width:${Math.min(100, pct(t.balance, t.healthy))}%"></i></div>
      <div class="small">${pill(t.status === 'BANKRUPT' ? 'BANKRUPT' : t.level)} ${pct(t.balance, t.healthy)}% of healthy ${money(t.healthy)}</div>
      ${t.status === 'BANKRUPT' ? `<div class="small BANKRUPT" style="margin-top:6px">Since ${esc(when(t.statusSince))}: ${esc(t.note)}</div>` : ''}
      ${t.prosperity >= 0 ? `<div class="small" style="margin-top:6px">Prosperity <b>${esc(t.band)}</b> (${t.prosperity.toFixed(2)}) · shops restock at ×${t.restock.toFixed(2)} speed</div>` : ''}
      <div class="small" style="margin-top:8px">Income 24h: ${inc.length ? inc.map(([k, v]) => `${esc(k.toLowerCase())} ${money(v)}`).join(' · ') : 'none'}</div>
      <div class="tills">${tills || '<div class="empty">No shop tills</div>'}</div></div>`;
  }).join('')}</div>`;
}

// ---- market -------------------------------------------------------------------------------
function renderMarket() {
  const mats = Object.keys(data.market);
  if (!mats.length) { $('market').innerHTML = '<div class="card empty">No roster shops yet.</div>'; return; }
  const mods = (data.modifiers || []).map((m) => `<div class="alert">${m.active ? pill('ACTIVE') : pill('SCHEDULED')}
    <b>${esc(m.label)}</b> <span class="when">${esc(m.when)} · ${esc(m.source)}</span><div>${esc(m.reason)}</div></div>`).join('');
  $('market').innerHTML = `<div class="grid">
    <div class="card wide"><h2>Price modifiers (trade relations &amp; events)</h2>${mods || '<div class="empty">No modifiers in force.</div>'}</div>
    <div class="card wide"><div class="filters"><input id="m-q" placeholder="Filter items (e.g. iron)"></div>
    <div class="scroll"><table><thead><tr><th>Item</th><th>Shop</th><th class="num">Buy</th><th class="num">Sell</th>
    <th class="num">Factor</th><th class="num">Drift</th><th class="num">Modifiers</th><th>Local swing</th><th class="num">Net 24h</th></tr></thead><tbody id="m-body"></tbody></table></div>
    <p class="small">Price = roster base × Isles drift × modifiers; ESGUI's local dynamic pricing moves it further inside each shop. Click a row for its price history.</p>
    <div id="m-hist"></div></div></div>`;
  const draw = () => {
    const q = ($('m-q').value || '').toUpperCase();
    $('m-body').innerHTML = mats.filter((m) => m.includes(q)).map((m) => data.market[m].map((r, i) => `<tr data-town="${esc(r.town)}" data-mat="${esc(m)}" style="cursor:pointer">
      <td>${i ? '' : esc(m)}</td><td>${esc(r.section)}</td><td class="num">${price(r.buy)}</td><td class="num">${price(r.sell)}</td>
      <td class="num ${r.factor > 1.0005 ? 'pos' : r.factor < 0.9995 ? 'neg' : ''}">×${r.factor.toFixed(3)}</td>
      <td class="num">×${(r.drift ?? 1).toFixed(3)}</td><td class="num">×${(r.modifiers ?? 1).toFixed(3)}</td>
      <td>${esc(r.volatility)}</td><td class="num">${r.net24h > 0 ? '+' : ''}${r.net24h}</td></tr>`).join('')).join('');
  };
  $('m-q').addEventListener('input', draw);
  $('m-body').addEventListener('click', async (ev) => {
    const tr = ev.target.closest('tr[data-town]');
    if (!tr) return;
    const r = await fetch(`/api/history?town=${encodeURIComponent(tr.dataset.town)}&material=${encodeURIComponent(tr.dataset.mat)}`,
      { credentials: 'same-origin' });
    if (r.status === 401) { location.href = '/'; return; }
    const h = await r.json();
    $('m-hist').innerHTML = `<h2 style="margin-top:12px">${esc(h.material)} in ${esc(h.town)}: effective price factor, 30 days</h2>`
      + chart(h.points, { label: 'price history', fmt: (v) => '×' + v.toFixed(3) });
  });
  draw();
}

// ---- exchange -----------------------------------------------------------------------------
function renderExchange() {
  const fx = data.exchange || { booths: [], rates: [] };
  if (!fx.booths.length && !fx.rates.length) {
    $('exchange').innerHTML = '<div class="card empty">No exchange booths or rates yet.</div>';
    return;
  }
  const booths = fx.booths.map((b) => {
    const stock = Object.entries(b.stock || {}).map(([k, v]) => `${esc(k)} ${v}`).join(' · ') || 'empty';
    const state = b.blackMarket ? (b.open ? `open until ${esc(b.openUntil)}` : 'closed') : 'open';
    return `<div class="card"><h2>${esc(b.name)} ${b.blackMarket ? pill('BLACK MARKET') : ''}</h2>
      <div class="big">${money(b.cash)}</div>
      <div class="small">${esc(b.town)} · ${state} · 24h volume ${money(b.volume24h)}</div>
      <div class="small" style="margin-top:6px">Stock: ${stock}</div>
      <div class="small">Trigger: ${esc(b.trigger)}${b.media.length ? ' · trades ' + b.media.map(esc).join(', ') : ''}</div></div>`;
  }).join('');
  const rows = fx.rates.map((r) => `<tr data-town="${esc(r.town)}" data-medium="${esc(r.medium)}" style="cursor:pointer">
    <td>${esc(r.town)}</td><td>${esc(r.name)}</td><td class="num">${money(r.mid)}</td><td class="num">${money(r.buy)}</td>
    <td class="num">${money(r.sell)}</td><td class="num">${(r.spread * 100).toFixed(1)}%</td>
    <td class="num ${r.modifier > 1.0005 ? 'pos' : r.modifier < 0.9995 ? 'neg' : ''}">×${r.modifier.toFixed(3)}</td>
    <td>${r.staffRate ? 'staff' : 'config'}</td></tr>`).join('');
  $('exchange').innerHTML = `<div class="grid">${booths}
    <div class="card wide"><h2>Exchange rates (Duckets per unit)</h2><div class="scroll"><table><thead><tr><th>Town</th><th>Currency</th>
    <th class="num">Mid</th><th class="num">Player buys</th><th class="num">Player sells</th><th class="num">Spread</th>
    <th class="num">Shock</th><th>Set by</th></tr></thead><tbody id="fx-body">${rows}</tbody></table></div>
    <p class="small">Standard booths pass the spread to their town; black markets keep it. Click a row for its rate history.</p>
    <div id="fx-hist"></div></div></div>`;
  $('fx-body').addEventListener('click', async (ev) => {
    const tr = ev.target.closest('tr[data-town]');
    if (!tr) return;
    const r = await fetch(`/api/history?town=${encodeURIComponent(tr.dataset.town)}&medium=${encodeURIComponent(tr.dataset.medium)}`,
      { credentials: 'same-origin' });
    if (r.status === 401) { location.href = '/'; return; }
    const h = await r.json();
    $('fx-hist').innerHTML = `<h2 style="margin-top:12px">${esc(h.medium)} in ${esc(h.town)}: mid rate, 30 days</h2>`
      + chart(h.points, { label: 'rate history', fmt: (v) => money(v) });
  });
}

// ---- player shops -------------------------------------------------------------------------
function renderPlayerShops() {
  const ps = data.playerShops || { shops: [], lots: [] };
  if (!ps.shops.length && !ps.lots.length) {
    $('pshops').innerHTML = '<div class="card empty">No shop lots yet. Staff create them with /pintecon lot create.</div>';
    return;
  }
  const shops = ps.shops.map((s) => `<tr><td>${esc(s.name)}</td><td>${esc(s.owner)}</td><td>${esc(s.town)} / ${esc(s.lot)}</td>
    <td>${s.trading ? pill('OPEN') : pill(s.status === 'CLOSED' ? 'CLOSED' : 'UNSTAFFED')}</td>
    <td>${s.clerk >= 0 ? (s.clerkPaid ? 'paid' : '<span class="neg">unpaid</span>') : '—'}</td>
    <td class="num">${s.listings}</td><td class="num">${s.containers}</td><td class="num">${money(s.till)}</td>
    <td class="num">${s.sales7d}</td><td class="num">${money(s.revenue7d)}</td><td class="num">${signed(s.net7d)}</td></tr>`).join('');
  const lots = ps.lots.map((l) => `<tr><td>${esc(l.id)}</td><td>${esc(l.town)}</td><td class="num">${money(l.price)}</td>
    <td class="num">${money(l.rent)}</td><td>${l.status === 'OWNED' ? esc(l.owner) : pill('FOR SALE')}</td>
    <td>${esc(l.rentPaidUntil)}</td><td>${esc(l.lien)}</td></tr>`).join('');
  $('pshops').innerHTML = `<div class="grid">
    <div class="card wide"><h2>Player shops</h2><div class="scroll"><table><thead><tr><th>Shop</th><th>Owner</th><th>Town / lot</th>
      <th>Now</th><th>Clerk</th><th class="num">Listings</th><th class="num">Chests</th><th class="num">Till</th>
      <th class="num">Sales 7d</th><th class="num">Revenue 7d</th><th class="num">Net 7d</th></tr></thead>
      <tbody>${shops || '<tr><td colspan="11" class="empty">No shops yet</td></tr>'}</tbody></table></div>
      <p class="small">Net = revenue − tax − clerk wages − rent − licence. A shop trades while its owner is online or a paid clerk is on duty.</p></div>
    <div class="card wide"><h2>Shop lots</h2><div class="scroll"><table><thead><tr><th>Lot</th><th>Town</th><th class="num">Price</th>
      <th class="num">Rent</th><th>Owner</th><th>Rent paid until</th><th>Lien</th></tr></thead><tbody>${lots}</tbody></table></div></div>
  </div>`;
}

// ---- players ------------------------------------------------------------------------------
function renderPlayers() {
  const rows = data.players.map((p, i) => `<tr><td>${i + 1}</td><td>${esc(p.name)}</td><td class="num">${money(p.balance)}</td>
    <td class="num">${pct(p.balance, data.supply.m2 || 1)}%</td></tr>`).join('');
  const traders = data.traders.map((t) => `<tr><td>${esc(t.name)}</td><td class="num">${t.trades}</td><td class="num">${money(t.spent)}</td>
    <td class="num">${money(t.earned)}</td><td class="num">${signed(t.net)}</td></tr>`).join('');
  $('players').innerHTML = `<div class="grid">
    <div class="card"><h2>Wealth</h2><div class="scroll"><table><thead><tr><th>#</th><th>Player</th><th class="num">Balance</th><th class="num">Of supply</th></tr></thead>
      <tbody>${rows || '<tr><td colspan="4" class="empty">No players</td></tr>'}</tbody></table></div></div>
    <div class="card"><h2>Shop traders (7 days)</h2><div class="scroll"><table><thead><tr><th>Player</th><th class="num">Trades</th><th class="num">Spent</th>
      <th class="num">Earned</th><th class="num">Net</th></tr></thead><tbody>${traders || '<tr><td colspan="5" class="empty">No trades yet</td></tr>'}</tbody></table></div>
      <p class="small">A large positive net usually means arbitrage: earned from shops' tills.</p></div></div>`;
}

// ---- alerts -------------------------------------------------------------------------------
function alertList(list) {
  if (!list.length) return '<div class="empty">No alerts. All quiet in the Isles.</div>';
  return list.map((a) => `<div class="alert">${pill(a.level)} <span class="when">${esc(when(a.ts))}</span><div>${esc(a.message)}</div></div>`).join('');
}
function renderAlerts() {
  $('alerts').innerHTML = `<div class="card">${alertList(data.alerts)}</div>`;
}

// ---- ledger -------------------------------------------------------------------------------
async function loadLedger(reset) {
  if (reset) { ledgerOffset = 0; $('ledger-table').innerHTML = ''; }
  const p = new URLSearchParams({ account: $('f-account').value.trim().toLowerCase(), type: $('f-type').value,
    q: $('f-q').value.trim(), offset: ledgerOffset });
  const r = await fetch('/api/ledger?' + p, { credentials: 'same-origin' });
  if (r.status === 401) { location.href = '/'; return; }
  const d = await r.json();
  if (reset) {
    $('ledger-table').innerHTML = '<thead><tr><th>When</th><th>Account</th><th>Type</th><th class="num">Change</th><th class="num">Balance</th><th>Reason</th><th>Who</th></tr></thead><tbody></tbody>';
  }
  const body = $('ledger-table').querySelector('tbody');
  body.insertAdjacentHTML('beforeend', d.rows.map((e) => `<tr><td class="nowrap">${esc(stamp(e.ts))}</td><td>${esc(e.account)}</td>
    <td>${esc(e.type)}</td><td class="num nowrap">${signed(e.delta)}</td><td class="num nowrap">${money(e.after)}</td>
    <td>${esc(e.reason)}</td><td>${esc(e.actor)}</td></tr>`).join(''));
  if (reset && !d.rows.length) body.innerHTML = '<tr><td colspan="7" class="empty">Nothing matches.</td></tr>';
  ledgerOffset += d.rows.length;
  $('ledger-more').hidden = d.rows.length < 100;
}
let ledgerTimer;
['f-account', 'f-type', 'f-q'].forEach((id) => $(id).addEventListener('input', () => {
  clearTimeout(ledgerTimer);
  ledgerTimer = setTimeout(() => loadLedger(true), 300);
}));
$('ledger-more').addEventListener('click', () => loadLedger(false));

refresh();
setInterval(refresh, 30000);
