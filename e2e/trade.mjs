// Alice trades a diamond for ¥1,010 from Bob, then a trade is cancelled and items come back.
//   node e2e/trade.mjs <server console file>
import { join, wait, consoleCommand, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
run('clear Alice'); run('clear Bob');
run('give Alice diamond 3'); run('give Bob dirt 5');
run('ballast set Alice 1000'); run('ballast set Bob 2000');
await wait(1200);

const click = async (bot, slot, button = 0) => {
  try { await bot.clickWindow(slot, button, 0); } catch (e) { }
  await wait(300);
};
const own = (bot, name) => {
  const w = bot.currentWindow;
  return w.slots.findIndex((s, i) => i >= w.inventoryStart && s && s.name === name);
};

alice.chat('/trade Bob');
await wait(600);
bob.chat('/trade accept');
await wait(1000);
console.log('[check] both see the trade:', !!alice.currentWindow && !!bob.currentWindow);
await click(alice, own(alice, 'diamond'));
await click(bob, 39);           // +1000
await click(bob, 37);           // +10
console.log('[check] Bob sees the diamond:', bob.currentWindow.slots[5]?.name === 'diamond');
await click(alice, 47);
await click(bob, 47);
await wait(1500);
console.log('[check] Alice kept 0 of the offered stack, Bob has 3 diamonds:', count(alice, 'diamond') === 0,
  count(bob, 'diamond') === 3);
alice.chat('/bal'); bob.chat('/bal');
await wait(800);

// A second trade: Bob offers dirt, Alice walks away. Bob's dirt comes back.
bob.chat('/trade Alice');
await wait(500);
alice.chat('/trade Bob');       // asking back accepts
await wait(1000);
await click(bob, own(bob, 'dirt'));
console.log('[check] dirt offered:', count(bob, 'dirt') === 0);
alice.closeWindow(alice.currentWindow);
await wait(1000);
console.log('[check] dirt returned:', count(bob, 'dirt') === 5, 'window closed:', !bob.currentWindow);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
