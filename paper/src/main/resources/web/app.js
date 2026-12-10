'use strict';
// Ballast web pages. Everything shown comes from /api; text from players is only ever set as text, never as HTML.

const ja = (navigator.language || '').toLowerCase().startsWith('ja');
document.documentElement.lang = ja ? 'ja' : 'en';
const T = ja ? {
  home: 'ホーム', history: 'お金の履歴', market: '取引所', land: '土地', admin: '管理', signout: 'ログアウト',
  balance: '所持金', player: 'プレイヤー', jobs: '仕事', level: 'Lv', noJobs: '仕事に就いていません。ゲーム内で /jobs から選べます。',
  quests: '今日の依頼', weekly: '今週の依頼', noQuests: '依頼はありません。', events: '報酬イベント',
  allJobs: 'すべての仕事', until: 'まで', top: '所持金ランキング',
  when: '日時', what: '内容', amount: '金額', with: '相手', none: 'まだ何もありません。',
  search: '品物の名前で探す', newest: '新着順', cheapest: '1 個あたりが安い順', item: '品物', count: '個数',
  price: '値段', unit: '1 個', seller: '出品者', more: 'もっと見る', prices: '相場（直近 30 日）',
  soldNone: 'この期間は売れていません。', sold: '個売れた', avg: '平均',
  owned: '持っている土地', rented: '借りている区画', forSale: '売りに出ている土地', size: '広さ', place: '場所',
  taxUntil: '税の期限', overdue: '未払い', server: 'サーバー', rent: '家賃 / 日', owner: '持ち主', plots: '区画',
  noLand: '土地を持っていません。ゲーム内で /land から買えます。', landOff: 'このサーバーでは土地がオフです。',
  signinAs: n => `${n} としてログインしますか？`, signinSwitch: n => `今は ${n} でログインしています。切り替わります。`,
  signinGo: 'ログインする', signinWrong: '自分の名前でなければ、このページを閉じてください。',
  signinTitle: 'ログインしてください', signinBody: 'ゲーム内で <code>/web</code> と入力すると、ログイン用のリンクが届きます。',
  expired: 'リンクの期限が切れたか、もう使われています。もう一度 /web を使ってください。',
  tuneTitle: '経済と目標', tuneOff: 'このサーバーでは自動調整がオフです。', measured: '実測 / 時', target: '目標 / 時',
  value: '係数', mode: '状態', shouldMove: 'あるべき変化', notEnough: 'データ不足', minutes: '分',
  FIXED: '固定', AUTO: '自動', MANUAL: '手動', approve: '自動調整を始める', fix: '固定して保存',
  approveAsk: '自動でない値すべてを、1 日最大 5% ずつ動かすようにします。よろしいですか？',
  fixAsk: '今の値で固定し、版として保存します。よろしいですか？', rollback: 'この版に戻す',
  rollbackAsk: 'この版の値に戻して固定します。よろしいですか？',
  log: '調整の記録', versions: '保存した版', flows: '直近 7 日のお金', supply: 'お金の総量', players: '人',
  made: '生まれたお金', destroyed: '消えたお金', net: '増減', failed: 'うまくいきませんでした。',
  reasons: { STARTING: '初期の所持金', PAY: '送金', JOB: '仕事', MARKET: '取引所', TRADE: '直接取引', AUCTION: 'オークション',
    ORDER: '買い注文', LAND: '土地', FEE: '手数料', ADMIN: '管理者', PLUGIN: '他のプラグイン', DEATH: '死亡' },
  buy: '買う', buyAsk: (n, p) => `${n} を ${p} で買います。品物は受け取りボックスに届きます。よろしいですか？`,
  mine: 'あなたの出品', takeDown: '取り下げる', takeDownAsk: 'この出品を取り下げます。品物は受け取りボックスに戻ります。',
  mailbox: '受け取りボックス', mailHint: 'ゲーム内で /mail を使うと受け取れます。ここから出品もできます（出品料がかかります）。',
  sell: '出品', sellPrice: '値段', expires: '期限',
  results: { ok: '完了しました。', money: 'お金が足りません。', own: '自分の出品は買えません。', gone: 'もうありません。',
    limit: '出品できる数の上限です。', price: '値段が正しくありません。' },
  index: '物価の指数（100 = 始めの週）', indexNone: 'まだ指数がありません。売買が増えると毎日出ます。', perWeek: '/ 週',
  sales: '件',
} : {
  home: 'Home', history: 'Money', market: 'Market', land: 'Land', admin: 'Admin', signout: 'Sign out',
  balance: 'Balance', player: 'Player', jobs: 'Jobs', level: 'Lv', noJobs: 'No jobs yet. Pick one in game with /jobs.',
  quests: "Today's quests", weekly: "This week's quest", noQuests: 'No quests.', events: 'Pay events',
  allJobs: 'Every job', until: 'until', top: 'Richest players',
  when: 'When', what: 'What', amount: 'Amount', with: 'With', none: 'Nothing yet.',
  search: 'Search items', newest: 'Newest', cheapest: 'Cheapest each', item: 'Item', count: 'Count',
  price: 'Price', unit: 'Each', seller: 'Seller', more: 'More', prices: 'Prices (last 30 days)',
  soldNone: 'None sold in this time.', sold: 'sold', avg: 'Average',
  owned: 'Your land', rented: 'Plots you rent', forSale: 'Land for sale', size: 'Size', place: 'Where',
  taxUntil: 'Tax paid until', overdue: 'Unpaid', server: 'Server', rent: 'Rent / day', owner: 'Owner', plots: 'Plots',
  noLand: "You don't own land. Buy some in game with /land.", landOff: 'Land is turned off on this server.',
  signinAs: n => `Sign in as ${n}?`, signinSwitch: n => `You are signed in as ${n} now; this switches.`,
  signinGo: 'Sign in', signinWrong: "If that isn't you, close this page.",
  signinTitle: 'Please sign in', signinBody: 'Type <code>/web</code> in game for a sign-in link.',
  expired: 'That link has run out or was used already. Use /web again.',
  tuneTitle: 'Economy against its targets', tuneOff: 'Tuning is turned off on this server.', measured: 'Measured / h',
  target: 'Target / h', value: 'Value', mode: 'State', shouldMove: 'Should move', notEnough: 'Not enough play',
  minutes: 'min', FIXED: 'Fixed', AUTO: 'Automatic', MANUAL: 'By hand', approve: 'Start automatic tuning',
  fix: 'Fix and save', approveAsk: 'Let the rules move every value not set by hand, at most 5% a day?',
  fixAsk: 'Fix the values as they are and save them as a version?', rollback: 'Go back to this',
  rollbackAsk: 'Go back to the values of this version and fix them?',
  log: 'Tuning record', versions: 'Saved versions', flows: 'Money over the last 7 days', supply: 'All money',
  players: 'players', made: 'Money made', destroyed: 'Money destroyed', net: 'Change', failed: 'That did not work.',
  reasons: { STARTING: 'Starting money', PAY: 'Payment', JOB: 'Jobs', MARKET: 'Market', TRADE: 'Trade', AUCTION: 'Auction',
    ORDER: 'Buy order', LAND: 'Land', FEE: 'Fees', ADMIN: 'Admin', PLUGIN: 'Other plugins', DEATH: 'Death' },
  buy: 'Buy', buyAsk: (n, p) => `Buy ${n} for ${p}? It goes to your mailbox.`,
  mine: 'Your listings', takeDown: 'Take down', takeDownAsk: 'Take this listing down? The item goes back to your mailbox.',
  mailbox: 'Mailbox', mailHint: 'Use /mail in game to take things out. You can list them from here too (a listing fee applies).',
  sell: 'List', sellPrice: 'Price', expires: 'Ends',
  results: { ok: 'Done.', money: "You don't have enough.", own: "You can't buy your own listing.", gone: "It's gone.",
    limit: 'You have as many listings as you can.', price: "That price won't do." },
  index: 'Price index (100 = the first week)', indexNone: 'No index yet. It comes daily once things sell.', perWeek: '/ week',
  sales: 'sales',
};

// --- Small helpers ------------------------------------------------------------------------------------------

function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (v !== false && v !== null && v !== undefined) el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c === null || c === undefined || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}
const svg = (tag, attrs) => {
  const el = document.createElementNS('http://www.w3.org/2000/svg', tag);
  for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v);
  return el;
};
const date = ms => new Date(ms).toLocaleString(ja ? 'ja-JP' : 'en-GB', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' });
const day = ms => new Date(ms).toLocaleDateString(ja ? 'ja-JP' : 'en-GB', { year: 'numeric', month: 'numeric', day: 'numeric' });
const pct = x => (x >= 0 ? '+' : '') + (x * 100).toFixed(1) + '%';
const table = (heads, rows) => rows.length === 0 ? h('p', { class: 'empty' }, T.none)
  : h('table', {}, h('thead', {}, h('tr', {}, heads.map(x => h('th', { class: x.num ? 'num' : '' }, x.text ?? x)))),
    h('tbody', {}, rows));

async function api(path, post) {
  const sep = path.includes('?') ? '&' : '?';
  const res = await fetch('/api/' + path + sep + 'lang=' + (ja ? 'ja' : 'en'),
    post ? { method: 'POST', headers: { 'X-Ballast': '1' } } : {});
  if (res.status === 401) { signin(); throw new Error('signin'); }
  if (!res.ok) throw new Error(String(res.status));
  return res.json();
}

const main = document.getElementById('main');
const show = (...nodes) => main.replaceChildren(...nodes.filter(n => n !== null && n !== undefined && n !== false));

function signin() {
  document.getElementById('tabs').replaceChildren();
  document.getElementById('who').replaceChildren();
  const body = h('p', {});
  body.innerHTML = T.signinBody; // Our own fixed text.
  const expired = new URLSearchParams(location.search).get('signin') === 'expired';
  show(h('div', { class: 'signin' }, h('h1', {}, T.signinTitle), expired ? h('p', { class: 'notice' }, T.expired) : null, body));
}

// --- Sections -----------------------------------------------------------------------------------------------

let me = null;
const sections = { home, history, market, land, admin };

async function home() {
  const [m, top] = await Promise.all([api('me'), api('top')]);
  me = m;
  const daily = m.quests.filter(q => !q.weekly), weekly = m.quests.filter(q => q.weekly);
  const quest = q => h('div', { class: 'card' },
    h('div', { class: q.done ? 'value done' : 'value' }, q.text),
    h('div', { class: 'label' }, q.job, ' · +', q.reward.text, ' · ', q.progress, ' / ', q.needed),
    h('div', { class: 'bar' }, barFill(q.progress / q.needed)));
  show(
    h('p', { class: 'sub' }, T.balance),
    h('div', { class: 'big' }, m.balance.text),
    m.events.length ? h('div', {}, h('h2', {}, T.events), m.events.map(e => h('p', { class: 'notice' },
      (e.job || T.allJobs), ' ×', e.multiplier, ' — ', date(e.ends), ' ', T.until))) : null,
    h('h2', {}, T.jobs),
    m.jobs.length ? h('div', { class: 'grid' }, m.jobs.map(j => h('div', { class: 'card' },
      h('div', { class: 'label' }, j.active ? '' : '—'),
      h('div', { class: 'value' }, j.name, ' ', h('span', { class: 'tag' }, T.level, ' ', j.level)),
      h('div', { class: 'bar' }, barFill(j.progress))))) : h('p', { class: 'empty' }, T.noJobs),
    h('h2', {}, T.quests),
    daily.length ? h('div', { class: 'grid' }, daily.map(quest)) : h('p', { class: 'empty' }, T.noQuests),
    weekly.length ? h('h2', {}, T.weekly) : null,
    weekly.length ? h('div', { class: 'grid' }, weekly.map(quest)) : null,
    h('h2', {}, T.top),
    table(['#', T.player, { text: T.balance, num: true }], top.map((t, i) =>
      h('tr', {}, h('td', {}, i + 1), h('td', {}, t.name), h('td', { class: 'num' }, t.balance.text)))));
}

function barFill(share) {
  const i = h('i', {});
  i.style.width = Math.max(0, Math.min(100, share * 100)) + '%';
  return i;
}

async function history() {
  const rows = await api('history');
  show(h('h1', {}, T.history), table([T.when, T.what, T.with, { text: T.amount, num: true }], rows.map(r =>
    h('tr', {}, h('td', {}, date(r.at)), h('td', {}, T.reasons[r.reason] || r.reason),
      h('td', {}, r.other), h('td', { class: 'num ' + (r.in ? 'in' : 'out') }, (r.in ? '+' : '−') + r.amount.text)))));
}

async function market(state = { q: '', sort: 'newest', page: 0 }, note) {
  const trade = me.market;
  const [data, mine, mail] = await Promise.all([
    api(`market?q=${encodeURIComponent(state.q)}&sort=${state.sort}&page=${state.page}`),
    trade ? api('market/mine') : [], trade ? api('mail') : []]);
  const again = (n) => market(state, n);
  const act = async (path, ask) => {
    if (ask && !confirm(ask)) return;
    let r;
    try { r = await api(path, true); } catch (e) { if (e.message === 'signin') return; r = { result: 'failed' }; }
    again(T.results[r.result] || T.failed);
  };
  const search = h('input', { type: 'search', placeholder: T.search, value: state.q });
  const sort = h('select', {}, h('option', { value: 'newest' }, T.newest), h('option', { value: 'cheapest' }, T.cheapest));
  sort.value = state.sort;
  const fresh = () => market({ q: search.value, sort: sort.value, page: 0 });
  search.addEventListener('change', fresh);
  sort.addEventListener('change', fresh);
  const chart = h('div', {});
  const stop = f => e => { e.stopPropagation(); f(); };
  show(h('h1', {}, T.market),
    note ? h('p', { class: 'notice' }, note) : null,
    h('div', { class: 'row' }, search, sort),
    table([T.item, { text: T.count, num: true }, { text: T.price, num: true }, { text: T.unit, num: true }, T.seller, ''],
      data.listings.map(l => h('tr', { class: 'clickable', onclick: () => prices(chart, l) },
        h('td', {}, l.name), h('td', { class: 'num' }, l.amount), h('td', { class: 'num' }, l.price.text),
        h('td', { class: 'num' }, l.unit.text), h('td', {}, l.seller),
        h('td', { class: 'num' }, !trade || l.seller === me.name ? null : h('button', { class: 'btn ghost',
          onclick: stop(() => act('market/buy?id=' + l.id, T.buyAsk(l.name + ' ×' + l.amount, l.price.text))) }, T.buy))))),
    h('div', { class: 'row' },
      state.page > 0 ? h('button', { class: 'btn ghost', onclick: () => market({ ...state, page: state.page - 1 }) }, '←') : null,
      data.more ? h('button', { class: 'btn ghost', onclick: () => market({ ...state, page: state.page + 1 }) }, T.more) : null),
    chart,
    trade ? h('h2', {}, T.mine) : null,
    !trade ? null : table([T.item, { text: T.count, num: true }, { text: T.price, num: true }, T.expires, ''], mine.map(l => h('tr', {},
      h('td', {}, l.name), h('td', { class: 'num' }, l.amount), h('td', { class: 'num' }, l.price.text), h('td', {}, date(l.expires)),
      h('td', { class: 'num' }, h('button', { class: 'btn ghost', onclick: () => act('market/cancel?id=' + l.id, T.takeDownAsk) }, T.takeDown))))),
    trade ? h('h2', {}, T.mailbox) : null,
    trade ? h('p', { class: 'sub' }, T.mailHint) : null,
    !trade ? null : table([T.item, T.when, ''], mail.map(x => {
      const price = h('input', { type: 'number', min: '1', step: '1', placeholder: T.sellPrice, class: 'price' });
      return h('tr', {}, h('td', {}, x.note), h('td', {}, date(x.created)),
        h('td', { class: 'num' }, h('div', { class: 'row tight' }, price, h('button', { class: 'btn',
          onclick: () => { const p = Math.floor(Number(price.value)); act(`market/sell?mail=${x.id}&price=${p > 0 ? p : 0}`); } }, T.sell))));
    })));
}

async function prices(where, listing) {
  const data = await api('prices?key=' + encodeURIComponent(listing.key));
  const days = data.days;
  const max = Math.max(1, ...days.map(d => d.unit));
  const W = 600, H = 160, bw = W / days.length;
  const chart = svg('svg', { class: 'chart', viewBox: `0 0 ${W} ${H + 16}`, role: 'img' });
  days.forEach((d, i) => {
    const bh = d.sold ? Math.max(2, d.unit / max * H) : 2;
    const r = svg('rect', { x: i * bw + 2, y: H - bh, width: bw - 4, height: bh, class: d.sold ? '' : 'none' });
    const t = svg('title', {});
    t.textContent = `${d.from}: ${d.sold ? d.unit + ' × ' + d.sold : '—'}`;
    r.append(t);
    chart.append(r);
    if (i % 5 === 0) {
      const label = svg('text', { x: i * bw + 2, y: H + 12 });
      label.textContent = d.from.slice(5);
      chart.append(label);
    }
  });
  const sold = days.reduce((n, d) => n + d.sold, 0), money = days.reduce((n, d) => n + d.money, 0);
  where.replaceChildren(h('h2', {}, T.prices, ': ', listing.name),
    sold ? h('p', { class: 'sub' }, T.avg, ' ', Math.round(money / sold), ' · ', sold, ' ', T.sold) : h('p', { class: 'empty' }, T.soldNone),
    chart);
  where.scrollIntoView({ behavior: 'smooth' });
}

async function land() {
  const d = await api('land');
  if (d.off) { show(h('h1', {}, T.land), h('p', { class: 'empty' }, T.landOff)); return; }
  const place = c => `${c.world} ${c.x}, ${c.z}` + (c.server ? ` (${c.server})` : '');
  show(h('h1', {}, T.land),
    h('h2', {}, T.owned),
    d.owned.length ? table([T.what, T.size, T.place, T.taxUntil], d.owned.map(c => h('tr', {},
      h('td', {}, c.name || '—'), h('td', {}, `${c.width} × ${c.length}`), h('td', {}, place(c)),
      h('td', {}, c.overdue ? h('span', { class: 'tag warn' }, T.overdue) : day(c.paidUntil))))) : h('p', { class: 'empty' }, T.noLand),
    h('h2', {}, T.rented),
    table([T.what, T.place, T.rent, T.until], d.rented.map(p => h('tr', {},
      h('td', {}, p.name), h('td', {}, `${p.world} ${p.x}, ${p.y}, ${p.z}`), h('td', {}, p.rent.text), h('td', {}, date(p.until))))),
    h('h2', {}, T.forSale),
    table([T.owner, T.size, T.place, { text: T.price, num: true }], d.forSale.map(c => h('tr', {},
      h('td', {}, c.owner || '—'), h('td', {}, `${c.width} × ${c.length}`), h('td', {}, place(c)), h('td', { class: 'num' }, c.price.text)))));
}

function line(points) {
  const W = 600, H = 140, vals = points.map(p => p.value);
  const lo = Math.min(95, ...vals), hi = Math.max(105, ...vals);
  const x = i => i / (points.length - 1) * (W - 40) + 30, y = v => H - (v - lo) / (hi - lo) * (H - 10) - 5;
  const chart = svg('svg', { class: 'chart', viewBox: `0 0 ${W} ${H + 16}`, role: 'img' });
  const base = svg('line', { x1: 30, x2: W - 10, y1: y(100), y2: y(100), class: 'base' });
  chart.append(base);
  const path = svg('polyline', { points: points.map((p, i) => `${x(i)},${y(p.value)}`).join(' '), class: 'trend' });
  chart.append(path);
  for (const [v, ty] of [[hi, y(hi) + 10], [lo, y(lo)]]) {
    const t = svg('text', { x: 0, y: ty }); t.textContent = v.toFixed(0); chart.append(t);
  }
  const first = svg('text', { x: 30, y: H + 12 }); first.textContent = points[0].day.slice(5); chart.append(first);
  const last = svg('text', { x: W - 50, y: H + 12 }); last.textContent = points[points.length - 1].day.slice(5); chart.append(last);
  points.forEach((p, i) => {
    const c = svg('circle', { cx: x(i), cy: y(p.value), r: 3 });
    const t = svg('title', {}); t.textContent = `${p.day}: ${p.value.toFixed(1)} (${p.sales} ${T.sales})`;
    c.append(t); chart.append(c);
  });
  return chart;
}

async function admin() {
  const d = await api('admin');
  if (!d.tuning) { show(h('h1', {}, T.admin), h('p', { class: 'empty' }, T.tuneOff)); return; }
  const act = (path, ask) => async () => {
    if (!confirm(ask)) return;
    try { await api(path, true); } catch (e) { if (e.message !== 'signin') alert(T.failed); }
    admin();
  };
  const fmt = (r, x) => r.prices ? (x >= 0 ? '+' : '') + x.toFixed(1) + '% ' + T.perWeek
    : r.money ? Math.round(x).toLocaleString() : Math.round(x).toLocaleString() + ' pt';
  const flows = d.flows;
  const flowRows = (o, cls) => Object.entries(o).map(([k, v]) => h('tr', {}, h('td', {}, T.reasons[k] || k),
    h('td', { class: 'num ' + cls }, v.toLocaleString())));
  show(h('h1', {}, T.tuneTitle), h('p', { class: 'sub' }, `${d.windowDays} days`),
    table([T.what, { text: T.value, num: true }, T.mode, { text: T.measured, num: true }, { text: T.target, num: true }, { text: T.shouldMove, num: true }],
      d.readings.map(r => h('tr', {}, h('td', {}, r.label), h('td', { class: 'num' }, '×' + r.value.toFixed(3)),
        h('td', {}, h('span', { class: 'tag' + (r.mode === 'AUTO' ? ' on' : '') }, T[r.mode])),
        h('td', { class: 'num' }, r.enough ? fmt(r, r.measured) : r.prices ? `${T.notEnough} (${r.minutes} ${T.sales})` : `${T.notEnough} (${r.minutes}/${d.minMinutes} ${T.minutes})`),
        h('td', { class: 'num' }, fmt(r, r.target)),
        h('td', { class: 'num' }, r.enough ? h('span', { class: Math.abs(r.drift) > 0.15 ? 'tag warn' : 'tag' }, pct(r.drift)) : '—')))),
    h('div', { class: 'row' }, h('button', { class: 'btn', onclick: act('admin/auto', T.approveAsk) }, T.approve),
      h('button', { class: 'btn ghost', onclick: act('admin/fix', T.fixAsk) }, T.fix)),
    h('h2', {}, T.flows),
    h('p', {}, T.supply, ': ', h('b', {}, flows.supply.text), ` · ${flows.accounts} ${T.players} · ${T.net} ${flows.net >= 0 ? '+' : ''}${flows.net.toLocaleString()}`),
    h('div', { class: 'grid' },
      h('div', {}, h('p', { class: 'sub' }, T.made), table([T.what, { text: T.amount, num: true }], flowRows(flows.in, 'in'))),
      h('div', {}, h('p', { class: 'sub' }, T.destroyed), table([T.what, { text: T.amount, num: true }], flowRows(flows.out, 'out')))),
    h('h2', {}, T.index),
    d.index.length > 1 && d.index.some(p => p.items > 0) ? line(d.index) : h('p', { class: 'empty' }, T.indexNone),
    h('h2', {}, T.versions),
    table(['#', T.when, T.what, ''], d.versions.map(v => h('tr', {}, h('td', {}, v.id), h('td', {}, date(v.at)),
      h('td', {}, v.note, h('br', {}), h('span', { class: 'sub' }, Object.entries(v.values).map(([k, x]) => `${k} ×${x.toFixed(3)}`).join('  '))),
      h('td', {}, h('button', { class: 'btn ghost', onclick: act('admin/rollback?id=' + v.id, T.rollbackAsk) }, T.rollback))))),
    h('h2', {}, T.log),
    table([T.when, T.what, '', T.value, ''], d.log.map(e => h('tr', {}, h('td', {}, date(e.at)), h('td', {}, e.label),
      h('td', {}, h('span', { class: 'tag' }, e.kind)), h('td', {}, `×${e.before.toFixed(3)} → ×${e.after.toFixed(3)}`),
      h('td', { class: 'sub' }, e.reason)))));
}

// --- Start --------------------------------------------------------------------------------------------------

async function open(name) {
  for (const b of document.querySelectorAll('#tabs button')) b.toggleAttribute('aria-current', b.dataset.name === name);
  document.querySelectorAll('#tabs button[aria-current]').forEach(b => b.setAttribute('aria-current', 'page'));
  location.hash = name;
  try { await sections[name](); } catch (e) { if (e.message !== 'signin') show(h('p', { class: 'notice' }, T.failed)); }
}

/** A sign-in link: say whose it is and let them confirm, so nobody can sign them in as someone else. */
async function confirmSignin() {
  const t = new URLSearchParams(location.search).get('t') || '';
  history.replaceState(null, '', '/');
  const res = await fetch('/login/who?t=' + encodeURIComponent(t));
  if (!res.ok) { history.replaceState(null, '', '/?signin=expired'); signin(); return; }
  const who = await res.json();
  const go = h('button', { class: 'btn', onclick: async () => {
    go.disabled = true;
    const r = await fetch('/login?t=' + encodeURIComponent(t), { method: 'POST', headers: { 'X-Ballast': '1' } });
    if (r.ok) location.replace('/');
    else { history.replaceState(null, '', '/?signin=expired'); signin(); }
  } }, T.signinGo);
  show(h('div', { class: 'signin' }, h('h1', {}, T.signinAs(who.name)),
    who.current && who.current !== who.name ? h('p', { class: 'notice' }, T.signinSwitch(who.current)) : null,
    h('p', { class: 'sub' }, T.signinWrong), go));
}

async function start() {
  if (location.pathname === '/login') { confirmSignin(); return; }
  try { me = await api('me'); } catch (e) { return; }
  const names = ['home', 'history', 'market', 'land'].concat(me.admin ? ['admin'] : []);
  document.getElementById('tabs').replaceChildren(...names.map(n => {
    const b = h('button', { onclick: () => open(n) }, T[n]);
    b.dataset.name = n;
    return b;
  }));
  document.getElementById('who').replaceChildren(h('span', { class: 'name' }, me.name),
    h('button', { class: 'link', onclick: async () => { await api('logout', true).catch(() => {}); signin(); } }, T.signout));
  const first = location.hash.slice(1);
  open(names.includes(first) ? first : 'home');
  window.addEventListener('hashchange', () => {
    const n = location.hash.slice(1);
    const now = document.querySelector('#tabs button[aria-current]');
    if (names.includes(n) && (!now || now.dataset.name !== n)) open(n);
  });
}
start();
