// Two servers sharing a database: how soon does a player on b hear of what happened on a?
// Without signals a payment takes up to 2 seconds and a pay event up to 30.
//   node e2e/signals.mjs <a's console file> <b's console file> [proxy port]
import { join, wait, consoleCommand } from './lib.mjs';
const runA = c => consoleCommand(process.argv[2], c);
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };

// With a proxy port, both join through it and Bob moves to b.
const proxy = Number(process.argv[4] ?? 0);
const alice = await join('Alice', { port: proxy || 25661, proxy: !!proxy });
const bob = await join('Bob', { port: proxy || 25662, proxy: !!proxy });
if (proxy) { bob.chat('/server b'); await wait(4000); }
await wait(1500);
runA('ballast set Alice 1000');
await wait(1000);
const heard = (bot, text, timeout = 40_000) => new Promise(ok => {
  const start = Date.now();
  const on = m => { if (m.includes(text)) { bot.off('messagestr', on); ok(Date.now() - start); } };
  bot.on('messagestr', on);
  setTimeout(() => { bot.off('messagestr', on); ok(null); }, timeout);
});

const event = heard(bob, 'Pay event');
runA('ballast boost 2 5');
const eventMs = await event;
console.log('[time] pay event reached b in', eventMs, 'ms');
check('a pay event on a reaches b within a second', eventMs !== null && eventMs < 1000);
runA('ballast boost stop'); await wait(1500);

const times = [];
for (let i = 0; i < 5; i++) {
  await wait(700 + i * 300);
  const p = heard(bob, 'Alice', 5000);
  alice.chat('/pay Bob 10');
  times.push(await p);
}
console.log('[time] payments reached b in', times.join(', '), 'ms');
check('payments reach b within half a second', times.every(t => t !== null && t < 500));
console.log(`[result] ${results.filter(r => r[1]).length}/${results.length}`);
alice.quit(); bob.quit(); await wait(300); process.exit(0);
