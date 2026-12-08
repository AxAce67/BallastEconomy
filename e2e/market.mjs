// Two players: one sells diamonds (by command and through the dialog), the other buys through the dialog.
//   node e2e/market.mjs <server console file>
import { join, wait, consoleCommand, confirmDialog, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
run('clear Alice'); run('give Alice diamond 8'); run('ballast set Bob 1000'); run('ballast set Alice 1000');
await wait(1000);
alice.chat('/ah sell 400 4');
await wait(800);
alice.chat('/ah sell');
await confirmDialog(alice, { price: '1,000', amount: 2 });
await wait(1500);

bob.chat('/ah');
await new Promise(r => bob.once('windowOpen', r));
await bob.clickWindow(0, 0, 0);          // newest first: 2 diamonds for 1,000
await confirmDialog(bob);
await wait(2500);
console.log('[check] Bob has 2 diamonds:', count(bob, 'diamond') === 2);

alice.chat('/ah sell 100');
await wait(800);
alice.chat('/ah mine');
await new Promise(r => alice.once('windowOpen', r));
await alice.clickWindow(0, 0, 0);
await confirmDialog(alice);
await wait(2500);
console.log('[check] Alice got her 2 back:', count(alice, 'diamond') === 2);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
