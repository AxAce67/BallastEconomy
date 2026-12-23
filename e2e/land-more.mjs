// The rest of land protection, each beside a control outside the land: armor stands, lingering potions, falling
// blocks, carts (getting in, and riding in while banned) and endermen taking blocks. Bob also buys land for the
// tax test that follows.
//   node e2e/land-more.mjs <server console file>
import { Vec3 } from 'vec3';
import { join, wait, consoleCommand, confirmDialog, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
const o = alice.entity.position.floored();
const X = dx => o.x + dx, Y = dy => o.y + dy, Z = dz => o.z + dz;
const tp = (who, dx, dy, dz) => run(`tp ${who} ${X(dx) + 0.5} ${Y(dy)} ${Z(dz) + 0.5}`);
const name = (dx, dy, dz) => alice.blockAt(o.offset(dx, dy, dz))?.name;
for (const n of ['Alice', 'Bob']) { run(`clear ${n}`); run(`gamemode survival ${n}`); run(`ballast set ${n} 100000`); }
run('gamerule mobGriefing true'); run('time set day'); run('kill @e[type=!player]');
await wait(800);

// Alice's land: x+3..x+30, z-10..z+10.
tp('Alice', 3, 0, -10); await wait(500); alice.chat('/land pos1'); await wait(300);
tp('Alice', 30, 0, 10); await wait(500); alice.chat('/land pos2'); await wait(300);
alice.chat('/land claim'); await wait(800); await confirmDialog(alice); await wait(1200);
tp('Alice', 3, 0, 0); await wait(300);

// Endermen boxes, inside (x+20..24) and outside (x-14..-10), left to work while the rest runs.
// Endermen take blocks within a block of where they stand, level with their feet or above: a ring of dirt
// around the middle of each box, where they are put.
const box = (x1) => {
  run(`fill ${X(x1)} ${Y(-1)} ${Z(1)} ${X(x1 + 6)} ${Y(3)} ${Z(7)} glass hollow`);
  run(`fill ${X(x1 + 2)} ${Y(0)} ${Z(3)} ${X(x1 + 4)} ${Y(0)} ${Z(5)} dirt hollow`);
  for (let i = 0; i < 3; i++) run(`summon enderman ${X(x1 + 3) + 0.5} ${Y(0)} ${Z(4) + 0.5} {PersistenceRequired:1b}`);
};
box(22); box(-16);
const started = Date.now();

// Armor stands.
const head = item => alice.registry.isOlderThan('1.21.5') ? `ArmorItems:[{},{},{},{id:"${item}",count:1}]` : `equipment:{head:{id:"${item}",count:1}}`;
run(`summon armor_stand ${X(8) + 0.5} ${Y(0)} ${Z(-6) + 0.5} {${head("diamond_helmet")},Rotation:[180f,0f]}`);
run(`summon armor_stand ${X(-4) + 0.5} ${Y(0)} ${Z(-6) + 0.5} {${head("golden_helmet")},Rotation:[180f,0f]}`);
await wait(800);
const takeHelmet = async (dx) => {
  tp('Bob', dx, 0, -4); await wait(800);
  const stand = bob.nearestEntity(e => e.name === 'armor_stand');
  await bob.lookAt(stand.position.offset(0, 1.7, 0), true);
  try { await bob.activateEntityAt(stand, stand.position.offset(0, 1.7, 0)); } catch (e) { }
  await wait(800);
};
await takeHelmet(-4);
check('control: a helmet can be taken outside', count(bob, 'golden_helmet') === 1);
await takeHelmet(8);
check('a helmet cannot be taken on the land', count(bob, 'diamond_helmet') === 0);

// Lingering potions.
run(`summon cow ${X(12) + 0.5} ${Y(0)} ${Z(-7) + 0.5} {NoAI:1b}`);
run(`summon cow ${X(-8) + 0.5} ${Y(0)} ${Z(-7) + 0.5} {NoAI:1b}`);
await wait(800);
const health = e => e?.metadata?.[9];
const poison = async (dx) => {
  tp('Bob', dx, 0, -1); await wait(800);
  const cow = bob.nearestEntity(e => e.name === 'cow');
  const before = health(cow);
  // Put in the hand by the server: on 1.21.1 the bot library cannot read potions.
  run('item replace entity Bob weapon.mainhand with lingering_potion[potion_contents={potion:"minecraft:harming"}]'); await wait(500);
  await bob.lookAt(cow.position, true); bob.activateItem();
  await wait(4000);
  return [before, health(cow), cow];
};
let [b0, a0] = await poison(-8);
check('control: a lingering potion hurts a cow outside', a0 === undefined || a0 < b0);
let [b1, a1] = await poison(12);
check('a lingering potion does not hurt a cow on the land', a1 === b1);

// Falling sand thrown sideways: in from outside it is stopped; outside it lands.
run(`summon falling_block ${X(1) + 0.5} ${Y(3)} ${Z(8) + 0.5} {BlockState:{Name:"minecraft:sand"},Time:1,Motion:[0.45d,0.0d,0.0d]}`);
run(`summon falling_block ${X(-3) + 0.5} ${Y(3)} ${Z(8) + 0.5} {BlockState:{Name:"minecraft:sand"},Time:1,Motion:[-0.45d,0.0d,0.0d]}`);
await wait(3000);
const sandAt = (x1, x2) => { let n = 0; for (let x = x1; x <= x2; x++) if (name(x, 0, 0 + 8) === 'sand') n++; return n; };
check('control: sand thrown outside lands', sandAt(-12, -3) === 1);
check('sand thrown in from outside does not land on the land', sandAt(3, 12) === 0);

// Carts: Bob, a visitor, may not get into one on the land.
run(`summon minecart ${X(14) + 0.5} ${Y(0)} ${Z(-3) + 0.5}`);
run(`summon minecart ${X(-6) + 0.5} ${Y(0)} ${Z(-3) + 0.5}`);
await wait(800);
const getIn = async (dx) => {
  tp('Bob', dx, 0, -1); await wait(800);
  const cart = bob.nearestEntity(e => e.name === 'minecart');
  try { bob.mount(cart); } catch (e) { }
  await wait(1000);
  // The bot can keep its last vehicle after getting off, so compare with this cart.
  const inside = bob.vehicle?.id === cart.id;
  if (inside) { bob.dismount(); await wait(500); }
  return inside;
};
check('control: Bob gets into a cart outside', await getIn(-6));
check('Bob cannot get into a cart on the land', !(await getIn(14)));

// Riding in while banned: a powered track from x-8 into the land at z-9.
run(`fill ${X(-8)} ${Y(-1)} ${Z(-9)} ${X(10)} ${Y(-1)} ${Z(-9)} redstone_block`);
run(`fill ${X(-8)} ${Y(0)} ${Z(-9)} ${X(10)} ${Y(0)} ${Z(-9)} powered_rail`);
tp('Alice', 5, 0, 5); await wait(500);
alice.chat('/land ban Bob'); await wait(800);
run(`summon minecart ${X(-8) + 0.5} ${Y(0)} ${Z(-9) + 0.5}`);
tp('Bob', -8, 0, -8); await wait(800);
const cart = bob.nearestEntity(e => e.name === 'minecart' && e.position.x < X(-7));
try { bob.mount(cart); } catch (e) { }
await wait(800);
console.log('[cart] Bob in a cart:', !!bob.vehicle);
run(`execute positioned ${X(-8)} ${Y(0)} ${Z(-9)} run data merge entity @e[type=minecart,sort=nearest,limit=1] {Motion:[1.0d,0.0d,0.0d]}`);
await wait(5000);
const bx = bob.entity.position.x;
console.log('[cart] Bob at x', (bx - o.x).toFixed(1), 'in a cart:', !!bob.vehicle);
check('banned Bob cannot ride into the land', bx < X(3) || bx > X(30));
run(`land unban Bob`);

// Bob's own land, for the tax test.
tp('Bob', 40, 0, -5); await wait(500); bob.chat('/land pos1'); await wait(300);
tp('Bob', 50, 0, 5); await wait(500); bob.chat('/land pos2'); await wait(300);
bob.chat('/land claim'); await wait(800); await confirmDialog(bob); await wait(1200);

// Endermen: give them two minutes in all.
await wait(Math.max(0, 120_000 - (Date.now() - started)));
const holes = x1 => { let n = 0; for (let x = x1 + 2; x <= x1 + 4; x++) for (let z = 3; z <= 5; z++) if ((x !== x1 + 3 || z !== 4) && name(x, 0, z) !== 'dirt') n++; return n; };
const outsideHoles = holes(-16), insideHoles = holes(22);
console.log('[endermen] blocks taken outside:', outsideHoles, 'on the land:', insideHoles);
check('control: endermen take blocks outside', outsideHoles > 0);
check('endermen take nothing on the land', insideHoles === 0);

console.log(`[result] ${results.filter(r => r[1]).length}/${results.length}`);
alice.quit(); bob.quit(); await wait(300); process.exit(0);
