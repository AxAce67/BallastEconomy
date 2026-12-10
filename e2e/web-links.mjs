// Gets sign-in links from /web for Alice (an admin) and Bob, after giving them something to look at.
// Prints "LINK <name> <url>" lines for the web checks that follow.
//   node e2e/web-links.mjs <server console file>
import { join, wait, consoleCommand } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const link = bot => new Promise(ok => {
  const on = m => { const j = JSON.stringify(m.json ?? m); const x = j.match(/https?:\/\/[^"]*\/login\?t=[A-Za-z0-9_-]+/); if (x) { bot.off('message', on); ok(x[0]); } };
  bot.on('message', on);
});
const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
run('op Alice'); run('deop Bob'); run('ballast set Alice 5000'); run('ballast set Bob 300');
alice.chat('/jobs join miner'); bob.chat('/jobs join digger');
alice.chat('/pay Bob 120'); await wait(800);
run('give Bob diamond 3'); await wait(800);
bob.chat('/ah sell 90'); await wait(1500);
const a = link(alice); alice.chat('/web');
const b = link(bob); bob.chat('/web');
console.log('LINK Alice', await a);
console.log('LINK Bob', await b);
alice.quit(); bob.quit(); await wait(300); process.exit(0);
