// Alice orders 64 coal at ¥10; Bob sells 40 into it from the menu; Alice cancels and gets ¥240 back.
//   node e2e/orders.mjs <server console file>
import { join, wait, consoleCommand, confirmDialog, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
run('clear Alice'); run('clear Bob');
run('give Alice coal 1'); run('give Bob coal 40'); run('give Bob charcoal 10');
run('ballast set Alice 1000'); run('ballast set Bob 1000');
await wait(1200);

alice.chat('/orders place 10 64');
await wait(1000);
bob.chat('/orders');
await wait(1000);
try { await bob.clickWindow(0, 0, 0); } catch (e) { }
await wait(800);
await confirmDialog(bob, { count: 40 });
await wait(1500);
console.log('[check] Bob sold his coal, kept charcoal:', count(bob, 'coal') === 0, count(bob, 'charcoal') === 10);
console.log('[check] Alice got 40 coal (plus her 1):', count(alice, 'coal') === 41);

alice.chat('/orders mine');
await wait(1000);
try { await alice.clickWindow(0, 0, 0); } catch (e) { }
await wait(800);
await confirmDialog(alice);
await wait(1000);
alice.chat('/bal'); bob.chat('/bal');
await wait(800);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
