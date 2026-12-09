// Sets the scene for web-market.sh: Bob lists diamonds, Alice dies once (losing 10% with death.lose: 0.1),
// and both get sign-in links. Prints "LINK <name> <url>".
//   node e2e/web-market.mjs <server console file>
import { join, wait, consoleCommand } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const link = bot => new Promise(ok => {
  const on = m => { const x = JSON.stringify(m.json ?? m).match(/https?:\/\/[^"]*\/login\?t=[A-Za-z0-9_-]+/); if (x) { bot.off('message', on); ok(x[0]); } };
  bot.on('message', on);
});
const alice = await join('Alice');
const bob = await join('Bob');
await wait(1000);
run('op Alice'); run('deop Bob'); run('ballast set Alice 5000'); run('ballast set Bob 300');
run('clear Bob'); run('give Bob diamond 3'); await wait(800);
bob.chat('/ah sell 90'); await wait(1500);
run('kill Alice'); await wait(1500);
alice.chat('/mail'); await wait(300);
const a = link(alice); alice.chat('/web');
const b = link(bob); bob.chat('/web');
console.log('LINK Alice', await a);
console.log('LINK Bob', await b);
// Stay a moment so "bought on the web" can reach Alice if web-market.sh runs right away.
alice.quit(); bob.quit(); await wait(300); process.exit(0);
