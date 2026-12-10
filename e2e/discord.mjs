// Discord posts, against a stand-in webhook that writes each post as a line of JSON (and answers the first with
// 429, as Discord does when asked too fast). Needs discord.webhook pointing at it and min-amount 1000.
//   node e2e/discord.mjs <server console file> <posts.jsonl>
import fs from 'node:fs';
import { join, wait, consoleCommand } from './lib.mjs';
const [cmds, posts] = process.argv.slice(2);
const run = c => consoleCommand(cmds, c);
const link = bot => new Promise(ok => {
  const on = m => { const x = JSON.stringify(m.json ?? m).match(/https?:\/\/[^"]*\/login\?t=[A-Za-z0-9_-]+/); if (x) { bot.off('message', on); ok(x[0]); } };
  bot.on('message', on);
});
const alice = await join('Alice');
const bob = await join('Bob');
await wait(1000);
run('ballast set Alice 50000'); run('ballast set Bob 300');
await wait(500);
alice.chat('/pay Bob 5000');      // posted
alice.chat('/pay Bob 100');       // too small
// A name that tries to ping everyone and bold itself.
run(`give Bob diamond[custom_name='"@everyone **free**"'] 3`); await wait(800);
bob.chat('/ah sell 2000'); await wait(1500);
run('ballast boost 2 30'); await wait(500);
// Alice buys Bob's listing from the web pages.
const l = link(alice); alice.chat('/web'); const url = await l;
const base = url.slice(0, url.indexOf('/login'));
const sign = await fetch(url, { method: 'POST', headers: { 'X-Ballast': '1' } });
const cookie = sign.headers.get('set-cookie').split(';')[0];
const market = await (await fetch(base + '/api/market?sort=newest', { headers: { cookie } })).json();
await fetch(base + '/api/market/buy?id=' + market.listings[0].id, { method: 'POST', headers: { cookie, 'X-Ballast': '1' } });
await wait(3000);
const got = fs.readFileSync(posts, 'utf8').trim().split('\n').filter(Boolean).map(x => JSON.parse(x));
const text = p => p.body.embeds[0].title + ': ' + p.body.embeds[0].description;
got.forEach(p => console.log(`  ${p.path.split('/').pop()} | ${text(p)}`));
const has = re => got.some(p => re.test(text(p)));
console.log(`[check] the big payment was posted: ${has(/送金: \*\*Alice\*\* が \*\*Bob\*\* に \*\*¥5,000\*\*/)}`);
console.log(`[check] the small one wasn't: ${!has(/¥100\b/)}`);
console.log(`[check] the pay event was posted: ${has(/報酬イベント: .*×2/)}`);
console.log(`[check] the market sale was posted: ${has(/取引所: \*\*Alice\*\* が \*\*Bob\*\* の .* を \*\*¥2,000\*\*/)}`);
console.log(`[check] item names can't bold or ping: ${has(/\\\*\\\*free\\\*\\\*/) && got.every(p => Array.isArray(p.body.allowed_mentions.parse) && p.body.allowed_mentions.parse.length === 0)}`);
console.log(`[check] a 429 was waited out: ${got.length >= 3}`);
alice.quit(); bob.quit(); await wait(300); process.exit(0);
