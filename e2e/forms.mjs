// Every form with something to fill in: dialogs, or before Paper 1.21.7 the chest menus in their place.
//   node e2e/forms.mjs <server console file>
import { join, wait, consoleCommand, confirmDialog, formSlot, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
const heard = { Alice: [], Bob: [] };
for (const b of [alice, bob]) b.on('message', m => heard[b.username].push(m.toString()));
const say = async (b, text) => { b.chat(text); await wait(900); };
const told = (b, pattern) => heard[b.username].some(t => pattern.test(t));
const fresh = () => { heard.Alice = []; heard.Bob = []; };
await wait(1000);
for (const n of ['Alice', 'Bob']) { run(`clear ${n}`); run(`gamemode survival ${n}`); run(`ballast set ${n} 100000`); }
await wait(800);
const give = async (n, what) => { run(`give ${n} ${what}`); await wait(700); };
const hold = async (b, what) => { await b.equip(b.inventory.items().find(i => i.name === what), 'hand'); await wait(300); };
const menus = alice.registry.isOlderThan('1.21.7');
console.log('forms are', menus ? 'chest menus' : 'dialogs');

// The market: selling a part of the stack, and the search.
await give('Alice', 'diamond 10'); await hold(alice, 'diamond');
await say(alice, '/ah sell');
if (menus) {
  const w = alice.lastDialog.window, tag = formSlot(w, 'amount');
  const click = async at => { await alice.clickWindow(at, 0, 0); await wait(150); };
  check('no + buttons at the most', !w.slots[tag + 1] && !w.slots[tag + 3]);
  await click(tag - 3);  // the least
  await click(tag + 1); await click(tag + 1);
  check('the buttons count: 3', JSON.stringify(w.slots[tag]).includes('"3"'));
  await click(tag + 2);  // +10, but there are only 10
  check('never past the most: 10', JSON.stringify(w.slots[tag]).includes('"10"'));
  await click(4);
  check('the shown item can not be taken', count(alice, 'diamond') === 10);
  fresh();
}
await confirmDialog(alice, { price: menus ? '１,２３４' : '1234', amount: 4 });
await wait(1200);
check('listed 4 of 10', count(alice, 'diamond') === 6);
if (menus) check('what was typed went to nobody', !told(bob, /１|1,234|^<Alice>/));
await say(bob, '/ah');
await bob.clickWindow(48, 0, 0); await wait(900);
await confirmDialog(bob, { q: 'diamond' }); await wait(1200);
check('search found it', bob.currentWindow?.slots[0]?.name === 'diamond');
await bob.clickWindow(0, 0, 0); await wait(900);
await confirmDialog(bob); await wait(1500);
check('Bob bought 4 for 1,234', count(bob, 'diamond') === 4);

// A bad price is refused, and a cancelled form does nothing.
await say(alice, '/ah sell'); fresh();
await confirmDialog(alice, { price: 'abc' }); await wait(900);
check('a price that is no number sells nothing', count(alice, 'diamond') === 6 && heard.Alice.length > 0);
if (menus) {
  await say(alice, '/ah sell');
  const w = alice.lastDialog.window;
  await alice.clickWindow(formSlot(w, 'price'), 0, 0); await wait(500);
  await say(alice, 'cancel');
  check('"cancel" brings the form back', !!alice.currentWindow);
  await alice.clickWindow(alice.currentWindow.inventoryStart - 3, 0, 0); await wait(500);
  check('the red button closes it', !alice.currentWindow && count(alice, 'diamond') === 6);
  fresh(); await say(alice, 'hello all');
  check('chat is chat again', told(bob, /hello all/));
  await say(alice, '/ah sell');
  await alice.clickWindow(formSlot(alice.lastDialog.window, 'price'), 0, 0); await wait(400);
  await say(alice, '/bal'); fresh(); await say(alice, 'after a command');
  check('a command ends the typing', told(bob, /after a command/));
  alice.lastDialog = null;
}

// Auctions: starting one and bidding.
await say(alice, '/auction start');
if (!alice.lastDialog) { await say(alice, '/auction'); await alice.clickWindow(49, 0, 0).catch(() => {}); await wait(900); }
await confirmDialog(alice, { price: '100', hours: 3, amount: 2 }); await wait(1200);
check('auctioned 2', count(alice, 'diamond') === 4);
await say(bob, '/auction');
await bob.clickWindow(0, 0, 0); await wait(900);
fresh(); await confirmDialog(bob, { bid: '150' }); await wait(1200);
check('the bid stands', told(bob, /150/));

// Buy orders: placing one and filling a part of it.
await give('Bob', 'cobblestone 1'); await hold(bob, 'cobblestone');
await say(bob, '/order place');
if (!bob.lastDialog) { await say(bob, '/order'); await bob.clickWindow(49, 0, 0).catch(() => {}); await wait(900); }
await confirmDialog(bob, { unit: '5', quantity: '100' }); await wait(1200);
await give('Alice', 'cobblestone 30');
await say(alice, '/order');
await alice.clickWindow(0, 0, 0); await wait(900);
await confirmDialog(alice, { count: 20 }); await wait(1500);
check('Alice sold 20 of 30 into the order', count(alice, 'cobblestone') === 10);

// A shop: the choice, the number, the price and, with a web map, the tick.
const at = alice.entity.position.floored().offset(2, 0, 0);
run(`setblock ${at.x} ${at.y} ${at.z} chest`); await wait(700);
await hold(alice, 'cobblestone'); await alice.lookAt(at.offset(0.5, 0.5, 0.5), true); await wait(300);
await say(alice, '/shop');
await confirmDialog(alice, { mode: 'buy', amount: 2, price: '7' }); await wait(1200);
run(`tp Bob Alice`); await wait(700);
await give('Bob', 'cobblestone 9');
const before = count(bob, 'cobblestone');
bob.lastDialog = null; await bob.activateBlock(bob.blockAt(at)); await wait(900);
await confirmDialog(bob, { times: 3 }); await wait(1500);
check('Bob sold 3 times 2 to the shop', count(bob, 'cobblestone') === before - 6);

// Land: adding someone, their role, the name and the tax.
const o = alice.entity.position.floored();
const go = async (dx, dz) => { run(`tp Alice ${o.x + dx + 0.5} ${o.y} ${o.z + dz + 0.5}`); await wait(700); };
await go(200, 200); await say(alice, '/land pos1'); await go(210, 210); await say(alice, '/land pos2');
await say(alice, '/land claim'); await confirmDialog(alice); await wait(1200);
const menu = async slot => { await say(alice, '/land'); await alice.clickWindow(slot, 0, 0); await wait(900); };
await menu(39); await confirmDialog(alice, { name: 'Alice Farm' }); await wait(900);
await say(alice, '/land');
check('renamed', JSON.stringify(alice.currentWindow.slots[4]).includes('Alice Farm'));
await menu(37); await alice.clickWindow(49, 0, 0); await wait(900);
fresh(); await confirmDialog(alice, { name: 'Bob', role: 'manager' }); await wait(1200);
check('Bob is a manager', told(bob, /Manager|manager/));
await menu(37); await alice.clickWindow(0, 0, 0); await wait(900);
await confirmDialog(alice, { role: 'visitor' }); await wait(1000);
await menu(37);
check('and removed again', !alice.currentWindow.slots[0]);
await menu(41);
fresh(); await confirmDialog(alice, { days: 5 }); await wait(1200);
check('tax paid ahead', heard.Alice.length > 0);

const failed = results.filter(r => !r[1]);
console.log(failed.length ? `FAILED: ${failed.map(r => r[0]).join('; ')}` : `all ${results.length} checks passed`);
alice.quit(); bob.quit(); await wait(500); process.exit(failed.length ? 1 : 0);
