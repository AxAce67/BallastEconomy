// Menus and dialogs left open while the land changes hands, managers and the owner's money, and where a banned
// player is put. Needs a flat world with the ground at y -61.
//   node e2e/land-late.mjs <server console file> <economy.db>
import { execFileSync } from 'node:child_process';
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', ['-readonly', '-cmd', '.timeout 3000', process.argv[3], q]).toString().trim();
let failed = 0;
const check = (name, ok, detail = '') => { if (!ok) failed++; console.log(`[check] ${name}:`, ok, detail); };
const balance = n => Number(sql(`SELECT balance FROM ballast_accounts WHERE name = '${n}'`));
const [alice, bob, carol] = [await join('Alice'), await join('Bob'), await join('Carol')];
await wait(1000);
for (const n of ['Alice', 'Bob', 'Carol']) { run(`gamemode survival ${n}`); run(`ballast set ${n} 100000`); }
run('difficulty peaceful'); await wait(500);
const say = async (b, text, ms = 700) => { b.chat(text); await wait(ms); };
let world = 'overworld';
const tp = async (who, x, y, z, ms = 700) => { run(`execute in minecraft:${world} run tp ${who} ${x + 0.5} ${y} ${z + 0.5}`); await wait(ms); };
/** Alice buys x..x+10, z..z+10 and stays in the middle. */
const claim = async (x, z, y = -60) => {
  await tp('Alice', x, y, z, 1500); await say(alice, '/land pos1'); await tp('Alice', x + 10, y, z + 10); await say(alice, '/land pos2');
  await say(alice, '/land claim'); await confirmDialog(alice); await wait(1000); await tp('Alice', x + 5, y, z + 5);
  return sql('SELECT MAX(id) FROM ballast_claims');
};
const sellToBob = async (id) => { await say(bob, `/land buy ${id}`); await confirmDialog(bob); await wait(1000); };
const owner = id => sql(`SELECT a.name FROM ballast_claims c JOIN ballast_accounts a ON a.id = c.owner WHERE c.id = ${id}`);

// 1. The menu stays open while the land is sold: it can't change the buyer's settings.
let id = await claim(100, 100);
await say(alice, '/land sell 500'); await say(alice, '/land info', 1200);
check('control: the owner has the menu open', !!alice.currentWindow);
await sellToBob(id);
check('control: Bob bought the land', owner(id) === 'Bob');
const flags = sql(`SELECT flags FROM ballast_claims WHERE id = ${id}`);
await alice.clickWindow(19, 0, 0).catch(() => {}); await wait(900); // visitors may build
check('the seller cannot change the settings of sold land', sql(`SELECT flags FROM ballast_claims WHERE id = ${id}`) === flags);
if (alice.currentWindow) alice.closeWindow(alice.currentWindow);

// 2. Nor pay the buyer's tax from the buyer's money.
id = await claim(130, 100);
await say(alice, '/land sell 500'); await say(alice, '/land info', 1200);
alice.lastDialog = null; await alice.clickWindow(41, 0, 0).catch(() => {}); await wait(900);
check('control: the tax form is open', !!alice.lastDialog);
await sellToBob(id);
const bobHad = balance('Bob');
await confirmDialog(alice, { days: 30 }); await wait(1000);
check('the seller cannot spend the buyer\'s money on tax', balance('Bob') === bobHad, `(${balance('Bob') - bobHad})`);

// 3. A plot rented while the owner looks at "give up this land?" keeps the land.
id = await claim(160, 100);
await tp('Alice', 162, -60, 102); await say(alice, '/land pos1'); await tp('Alice', 165, -58, 105, 300); await say(alice, '/land pos2');
await say(alice, '/land plot create 100 Room'); await wait(500);
check('control: the plot is there', sql(`SELECT COUNT(*) FROM ballast_plots WHERE claim_id = ${id}`) === '1');
alice.lastDialog = null; await say(alice, '/land abandon');
await tp('Bob', 163, -60, 103); await say(bob, '/land rent 5'); await confirmDialog(bob); await wait(1000);
check('control: Bob rents it', sql(`SELECT COUNT(*) FROM ballast_plots WHERE claim_id = ${id} AND tenant IS NOT NULL`) === '1');
await confirmDialog(alice); await wait(1000);
check('rented land is not given up', sql(`SELECT COUNT(*) FROM ballast_claims WHERE id = ${id}`) === '1');

// 4. A manager can't spend the owner's money on making the land bigger; the owner can.
id = await claim(190, 100);
await say(alice, '/land manager Carol'); await tp('Alice', 195, -60, 130, 300);
const grow = async (b, n, to) => {
  run(`clear ${n}`); run(`give ${n} golden_shovel`); await tp(n, 201, -60, 111, 900);
  const { Vec3 } = await import('vec3'); const up = new Vec3(0, 1, 0);
  await b.equip(b.inventory.items().find(i => i.name === 'golden_shovel'), 'hand');
  b.lastDialog = null;
  await b.activateBlock(b.blockAt(new Vec3(200, -61, 110)), up); await wait(600);
  await b.activateBlock(b.blockAt(new Vec3(to, -61, to - 90)), up); await wait(700);
  if (b.lastDialog) { await confirmDialog(b); await wait(900); }
};
const had = balance('Alice');
await grow(carol, 'Carol', 202);
check('a manager cannot spend the owner\'s money', balance('Alice') === had, `(${balance('Alice') - had})`);
await grow(alice, 'Alice', 203);
check('control: the owner makes it bigger', sql(`SELECT max_x FROM ballast_claims WHERE id = ${id}`) === '203');

// 5. Banned at the edge of a hole without a bottom: put somewhere safe, not in it.
await claim(220, 100);
run('fill 214 -64 95 219 -61 115 air'); await tp('Bob', 220, -60, 105, 1000);
let died = false; bob.on('death', () => { died = true; });
await say(alice, '/land ban Bob', 6000);
check('a banned player is not dropped into the void', !died && bob.entity.position.y > -62, `(${bob.entity.position})`);
check('and is off the land', !(bob.entity.position.x >= 220 && bob.entity.position.x < 231 && bob.entity.position.z >= 100 && bob.entity.position.z < 111));

// 6. In the Nether: beside the land, not on the roof.
run('execute in minecraft:the_nether run forceload add 0 0 40 40'); await wait(3000);
run('execute in minecraft:the_nether run fill 0 69 0 39 69 39 stone'); run('execute in minecraft:the_nether run fill 0 70 0 39 75 39 air'); await wait(500);
for (const n of ['Alice', 'Bob']) run(`execute in minecraft:the_nether run tp ${n} 15.5 70 15.5`);
await wait(2500);
world = 'the_nether';
await claim(10, 10, 70); await tp('Bob', 11, 70, 15);
await say(alice, '/land ban Bob', 2500);
check('in the Nether, a banned player is put beside the land', Math.abs(bob.entity.position.y - 70) < 1 && bob.entity.position.x < 10, `(${bob.entity.position})`);

console.log(failed ? `${failed} FAILED` : 'ALL PASSED');
for (const b of [alice, bob, carol]) b.quit(); await wait(500); process.exit(failed ? 1 : 0);
