// Plots and land sales: Alice rents a room of her land to Bob, who may build only in it; Carol, a member, may
// build on the land but not in Bob's room. Then Alice sells the land to Bob.
//   node e2e/land-deals.mjs <server console file> <economy.db>
import { Vec3 } from 'vec3';
import { execFileSync } from 'node:child_process';
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', [process.argv[3], q]).toString().trim();
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };
const balance = n => Number(sql(`SELECT balance FROM ballast_accounts WHERE name = '${n}'`));

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
const carol = await join('Carol');
await wait(1000);
const o = alice.entity.position.floored();
const at = (dx, dy, dz) => o.offset(dx, dy, dz);
const name = (dx, dy, dz) => alice.blockAt(at(dx, dy, dz))?.name;
const tp = (who, dx, dy, dz) => run(`tp ${who} ${o.x + dx + 0.5} ${o.y + dy} ${o.z + dz + 0.5}`);
for (const n of ['Alice', 'Bob', 'Carol']) { run(`clear ${n}`); run(`gamemode survival ${n}`); run(`ballast set ${n} 10000`); }
await wait(800);

tp('Alice', 3, 0, -6); await wait(500); alice.chat('/land pos1'); await wait(400);
tp('Alice', 14, 0, 6); await wait(500); alice.chat('/land pos2'); await wait(400);
alice.chat('/land claim'); await wait(800);
await confirmDialog(alice); await wait(1200);
alice.chat('/land trust Carol'); await wait(500);
// The room: x+5..x+8, from the feet up 3 blocks, z-3..z+0.
tp('Alice', 5, 0, -3); await wait(500); alice.chat('/land pos1'); await wait(400);
run(`setblock ${o.x + 8} ${o.y + 2} ${o.z} glass`);
tp('Alice', 8, 3, 0); await wait(500); alice.chat('/land pos2'); await wait(400);
run(`setblock ${o.x + 8} ${o.y + 2} ${o.z} air`);
alice.chat('/land plot create 100 Room 1'); await wait(1000);
check('plot made', sql(`SELECT name || ':' || (max_y - min_y) FROM ballast_plots`) === 'Room 1:3');

tp('Bob', 6, 0, -2); await wait(800);
const aliceBefore = balance('Alice');
bob.chat('/land rent 2'); await wait(800);
await confirmDialog(bob); await wait(1200);
check('rent paid to the owner', balance('Bob') === 9800 && balance('Alice') === aliceBefore + 200);
bob.chat('/land plot'); await wait(800);

// Coarse dirt, as grass spreads onto plain dirt and would look like a broken block.
run('give Bob coarse_dirt 8'); await wait(400);
await bob.equip(bob.inventory.items().find(i => i.name === 'coarse_dirt'), 'hand');
try { await bob.placeBlock(bob.blockAt(at(7, -1, -1)), new Vec3(0, 1, 0)); } catch (e) { }
await wait(500);
check('tenant can build in the room', name(7, 0, -1) === 'coarse_dirt');
tp('Bob', 11, 0, 3); await wait(800);
try { await bob.placeBlock(bob.blockAt(at(12, -1, 3)), new Vec3(0, 1, 0)); } catch (e) { }
await wait(500);
check('tenant cannot build elsewhere on the land', name(12, 0, 3) === 'air');
tp('Bob', 6, 0, -2); await wait(800);
try { await bob.dig(bob.blockAt(at(6, -1, -3)), true); } catch (e) { }
await wait(500);
check('below the room is not the room', name(6, -1, -3) !== 'air');

run(`setblock ${o.x + 12} ${o.y} ${o.z + 4} coarse_dirt`);
tp('Carol', 8, 0, -2); await wait(800);
try { await carol.dig(carol.blockAt(at(7, 0, -1)), true); } catch (e) { }
await wait(800);
check('member cannot break in the rented room', name(7, 0, -1) === 'coarse_dirt');
tp('Carol', 11, 0, 4); await wait(800);
try { await carol.dig(carol.blockAt(at(12, 0, 4)), true); } catch (e) { }
await wait(800);
check('member can still build on the rest', name(12, 0, 4) === 'air');

tp('Alice', 10, 0, 0); await wait(500);
alice.chat('/land abandon'); await wait(800);
check('rented land cannot be given up', sql('SELECT COUNT(*) FROM ballast_claims') === '1' && !alice.currentDialog);
const id = sql('SELECT id FROM ballast_claims');
alice.chat('/land sell 500'); await wait(800);
let click = null;
bob.on('message', m => { const j = JSON.stringify(m.json ?? m); const c = j.match(/\/land buy \d+/); if (c) click = c[0]; });
bob.chat('/land market'); await wait(800);
check('the market lists it with a working button', click === `/land buy ${sql('SELECT id FROM ballast_claims')}`);
const a0 = balance('Alice'), b0 = balance('Bob');
bob.chat(click ?? `/land buy ${id}`); await wait(800);
await confirmDialog(bob); await wait(1500);
check('Bob owns the land', sql(`SELECT a.name FROM ballast_claims c JOIN ballast_accounts a ON a.id = c.owner`) === 'Bob');
check('paid less the fee', balance('Alice') === a0 + 475 && balance('Bob') === b0 - 500);
check('Carol is no longer a member', sql('SELECT COUNT(*) FROM ballast_claim_people') === '0');
check('no longer for sale', sql('SELECT COUNT(*) FROM ballast_land_sales') === '0');
tp('Carol', 11, 0, 4); await wait(800);
run(`setblock ${o.x + 12} ${o.y} ${o.z + 4} coarse_dirt`); await wait(400);
try { await carol.dig(carol.blockAt(at(12, 0, 4)), true); } catch (e) { }
await wait(800);
check('and her rights went with it', name(12, 0, 4) === 'coarse_dirt');

const failed = results.filter(r => !r[1]);
console.log(`[result] ${results.length - failed.length}/${results.length}`);
for (const b of [alice, bob, carol]) b.quit();
await wait(300); process.exit(0);
