// Load test across two servers sharing a database: N bots on each pay random others (on either server) about
// once a second. Measures how long a payment takes to reach the receiver, the servers' tick times, database
// connections, and that no money appears or disappears.
//   node e2e/load.mjs <server a dir> <server b dir> <bots per server> <seconds> [ms between payments]
//   (PG_CONTAINER and TABLE_PREFIX may be set; the defaults are this repo's test setup.)
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import mineflayer from 'mineflayer';
import { wait } from './lib.mjs';

const [dirA, dirB, perArg, secArg, everyArg = '1000'] = process.argv.slice(2);
const pg = process.env.PG_CONTAINER || 'cmcp-preview-pg', prefix = process.env.TABLE_PREFIX || 'load_';
const every = Number(everyArg);
const per = Number(perArg), seconds = Number(secArg), START = 100000;
const servers = [{ name: 'a', dir: dirA, port: 25661 }, { name: 'b', dir: dirB, port: 25662 }];
const run = (srv, c) => fs.appendFileSync(srv.dir + '/cmds', c + '\n');
const sql = q => execFileSync('docker', ['exec', pg, 'psql', '-U', 'postgres', '-d', 'ballast_test', '-tAc', q]).toString().trim();

const bots = [];
const lat = { same: [], cross: [] };
const pending = new Map();
let sent = 0, got = 0, failed = 0, done = 0, kicked = 0;
const other = new Map();
const join = (name, srv) => new Promise((ok, fail) => {
  const b = mineflayer.createBot({ host: '127.0.0.1', port: srv.port, username: name, version: '1.21.8', auth: 'offline' });
  b.once('spawn', () => ok(b));
  b.once('kicked', r => fail(new Error(name + ' kicked ' + JSON.stringify(r))));
  b.on('error', () => {});
  b.on('kicked', r => { kicked++; console.log(`${name} kicked: ${JSON.stringify(r).slice(0, 80)}`); });
  b.on('messagestr', t => {
    const m = t.match(/^✔ Received (.+?) from (\w+)$/);
    if (m) {
      const q = pending.get(m[2] + '>' + name);
      const at = q && q.shift();
      if (at) {
        got++;
        const from = bots.find(x => x.name === m[2]);
        lat[from && from.srv === srv ? 'same' : 'cross'].push(Date.now() - at);
      }
    } else if (/^✔ Sent /.test(t)) done++;
    else if (/don't have enough|went wrong|error/i.test(t)) failed++;
    else { if (/joined the game|left the game/.test(t)) return; const k = t.replace(/\d[\d,]*/g, '#').slice(0, 80); other.set(k, (other.get(k) || 0) + 1); }
  });
});

for (const srv of servers) for (let i = 1; i <= per; i++) {
  const name = `L${srv.name}${String(i).padStart(2, '0')}`;
  bots.push({ name, srv, bot: await join(name, srv) });
  await wait(150);
}
console.log(`joined ${bots.length} bots`);
for (const srv of servers) run(srv, 'difficulty peaceful');
// Ops, so the game's chat spam limit doesn't kick bots whose commands bunch up in this one busy process.
for (const x of bots) { run(x.srv, `op ${x.name}`); run(servers[0], `ballast set ${x.name} ${START}`); }
await wait(4000);
const before = sql(`SELECT SUM(balance) FROM ${prefix}accounts WHERE name LIKE 'L%'`);
const ledgerBefore = Number(sql(`SELECT COUNT(*) FROM ${prefix}ledger WHERE reason = 'PAY'`));

const stats = [];
const sample = setInterval(() => {
  for (const srv of servers) run(srv, 'mspt');
  stats.push({ conns: Number(sql(`SELECT COUNT(*) FROM pg_stat_activity WHERE datname = 'ballast_test'`)) });
}, 5000);
const timers = bots.map(x => setInterval(() => {
  const to = bots[Math.floor(Math.random() * bots.length)];
  if (to === x) return;
  const key = x.name + '>' + to.name;
  if (!pending.has(key)) pending.set(key, []);
  pending.get(key).push(Date.now());
  sent++;
  x.bot.chat(`/pay ${to.name} ${1 + Math.floor(Math.random() * 20)}`);
}, Math.round(every * (0.8 + Math.random() * 0.4))));
await wait(seconds * 1000);
timers.forEach(clearInterval);
await wait(8000);
clearInterval(sample);

const after = sql(`SELECT SUM(balance) FROM ${prefix}accounts WHERE name LIKE 'L%'`);
const ledger = Number(sql(`SELECT COUNT(*) FROM ${prefix}ledger WHERE reason = 'PAY'`)) - ledgerBefore;
const pct = (a, p) => a.length ? a.slice().sort((x, y) => x - y)[Math.min(a.length - 1, Math.floor(a.length * p))] : NaN;
const show = a => `n=${a.length} p50=${pct(a, 0.5)}ms p95=${pct(a, 0.95)}ms max=${Math.max(...a)}ms`;
console.log(`payments sent ${sent}, confirmed ${done}, received ${got}, refused ${failed}, PAY rows in ledger ${ledger}`);
for (const [k, n] of [...other].sort((x, y) => y[1] - x[1]).slice(0, 5)) console.log(`  other message ×${n}: ${k}`);
console.log(`same server:  ${show(lat.same)}`);
console.log(`other server: ${show(lat.cross)}`);
console.log(`bots kicked: ${kicked}`);
console.log(`db connections: max ${Math.max(...stats.map(s => s.conns))}`);
console.log(`[check] money is kept (${before} before, ${after} after): ${before === after}`);
console.log(`[check] every payment was made: ${done === sent && Number(ledger) === sent}`);
console.log(`[check] every payment was told: ${got === sent}`);
bots.forEach(x => x.bot.quit());
await wait(500);
process.exit(0);
