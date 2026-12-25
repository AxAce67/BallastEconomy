// More ways into land, each with a control outside it: arrows from outside, ender pearls into land you are
// banned from, item frames, and a tree grown outside reaching in.
//   node e2e/land-edges.mjs <server console file>
import { Vec3 } from 'vec3';
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };

const alice = await join('Alice');
const bob = await join('Bob');
await wait(1000);
const o = alice.entity.position.floored();
const at = (dx, dy, dz) => o.offset(dx, dy, dz);
const name = (dx, dy, dz) => alice.blockAt(at(dx, dy, dz))?.name;
const tp = (who, dx, dy, dz) => run(`tp ${who} ${o.x + dx + 0.5} ${o.y + dy} ${o.z + dz + 0.5}`);
const health = e => e?.metadata?.[9];
run('clear Alice'); run('clear Bob'); run('gamemode survival Bob'); run('gamemode creative Alice');
run('ballast set Alice 5000');
await wait(800);
tp('Alice', 6, 0, -8); await wait(500); alice.chat('/land pos1'); await wait(400);
tp('Alice', 20, 0, 8); await wait(500); alice.chat('/land pos2'); await wait(400);
alice.chat('/land claim'); await wait(800);
await confirmDialog(alice); await wait(1200);
tp('Alice', 15, 0, 0);
tp('Bob', 0, 0, 0);
await wait(1000);

// Arrows: Bob shoots from outside at a cow outside (control) and a cow inside.
run(`summon cow ${o.x - 5.5} ${o.y} ${o.z + 0.5} {NoAI:1b}`);
run(`summon cow ${o.x + 9.5} ${o.y} ${o.z + 0.5} {NoAI:1b}`);
run('give Bob bow'); run('give Bob arrow 8');
await wait(1000);
const shoot = async (target) => {
  await bob.equip(bob.inventory.items().find(i => i.name === 'bow'), 'hand');
  await bob.lookAt(target.position.offset(0, 0.6, 0), true);
  bob.activateItem(); await wait(1200); bob.deactivateItem(); await wait(1500);
};
const cows = Object.values(bob.entities).filter(e => e.name === 'cow');
const cowOut = cows.find(c => c.position.x < o.x);
const cowIn = cows.find(c => c.position.x > o.x + 6);
await shoot(cowOut);
check('(control) an arrow hurts a cow outside', !cowOut.isValid || health(cowOut) < 10);
await shoot(cowIn);
await shoot(cowIn);
check('an arrow from outside cannot hurt a cow on the land', health(cowIn) === 10);

// Item frames: Bob breaks one outside, not one inside.
run(`setblock ${o.x - 2} ${o.y} ${o.z + 4} stone`);
run(`summon item_frame ${o.x - 2} ${o.y} ${o.z + 3} {Facing:2b,Tags:["frame"]}`);
run(`setblock ${o.x + 7} ${o.y} ${o.z + 4} stone`);
run(`summon item_frame ${o.x + 7} ${o.y} ${o.z + 3} {Facing:2b,Tags:["frame"]}`);
tp('Bob', 2, 0, 2); await wait(1200);
const frames = Object.values(bob.entities).filter(e => e.name === 'item_frame');
const frameOut = frames.find(f => f.position.x < o.x);
const frameIn = frames.find(f => f.position.x > o.x + 6);
check('both frames hang before the test', !!frameOut && !!frameIn && frameOut.isValid && frameIn.isValid);
tp('Bob', -2, 0, 2); await wait(800); bob.attack(frameOut); await wait(800);
tp('Bob', 5, 0, 2); await wait(800); bob.attack(frameIn); await wait(800);
check('(control) an item frame outside breaks', !frameOut.isValid);
check('an item frame on the land does not', frameIn.isValid);

// A tree grown just outside: its leaves stop at the border.
tp('Bob', 2, 0, -4); await wait(600);
run(`setblock ${o.x + 4} ${o.y} ${o.z - 4} oak_sapling`);
run('give Bob bone_meal 32'); await wait(600);
await bob.equip(bob.inventory.items().find(i => i.name === 'bone_meal'), 'hand');
// Bone meal works less than half of the time and a sapling needs it twice: 12 tries failed about 1 run in 100.
for (let i = 0; i < 32 && name(4, 0, -4) === 'oak_sapling'; i++) {
  try { await bob.activateBlock(bob.blockAt(at(4, 0, -4))); } catch (e) { }
  await wait(300);
}
await wait(500);
let leavesOut = 0, leavesIn = 0;
for (let dx = 0; dx <= 9; dx++) for (let dy = 0; dy <= 8; dy++) for (let dz = -8; dz <= 0; dz++) {
  if ((name(dx, dy, dz) ?? '').endsWith('leaves')) { if (dx >= 6) leavesIn++; else leavesOut++; }
}
check('(control) the tree grew outside', name(4, 0, -4) === 'oak_log' && leavesOut > 0);
check('no leaves grew onto the land', leavesIn === 0);

// Ender pearl into land Bob is banned from.
alice.chat('/land ban Bob'); await wait(600);
tp('Bob', 0, 0, 0); await wait(800);
run('give Bob ender_pearl 2'); await wait(400);
await bob.equip(bob.inventory.items().find(i => i.name === 'ender_pearl'), 'hand');
await bob.look(-Math.PI / 2, -0.35, true);
bob.activateItem(); await wait(3000);
check('a banned player cannot pearl onto the land', bob.entity.position.x < o.x + 6);

console.log(`[result] ${results.filter(r => r[1]).length}/${results.length} passed`);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
