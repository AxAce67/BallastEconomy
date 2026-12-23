// Alice buys land; Bob, a stranger, tries every way in. Then Bob is trusted, and Alice gives the land up.
//   node e2e/land.mjs <server console file>
import { Vec3 } from 'vec3';
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
const o = alice.entity.position.floored();
const at = (dx, dy, dz) => o.offset(dx, dy, dz);
const name = (dx, dy, dz) => alice.blockAt(at(dx, dy, dz))?.name;
const tp = (who, dx, dy, dz) => run(`tp ${who} ${o.x + dx + 0.5} ${o.y + dy} ${o.z + dz + 0.5}`);
run('clear Alice'); run('clear Bob'); run('gamemode survival Bob'); run('gamemode creative Alice');
run('ballast set Alice 1000');
run('gamerule doFireTick true');
await wait(800);

// Land from x+3..x+14, z-6..z+6.
tp('Alice', 3, 0, -6); await wait(500); alice.chat('/land pos1'); await wait(400);
tp('Alice', 14, 0, 6); await wait(500); alice.chat('/land pos2'); await wait(400);
alice.chat('/land claim'); await wait(800);
await confirmDialog(alice); await wait(1200);
alice.chat('/bal'); await wait(500);
tp('Alice', 8, 0, 0); tp('Bob', 1, 0, 0);
await wait(1000);

// Hands: break, place, open.
const ground = bob.blockAt(at(3, -1, 0));
try { await bob.dig(ground, true); } catch (e) { }
await wait(500);
check('stranger cannot break', name(3, -1, 0) !== 'air');
run(`give Bob dirt 4`); await wait(400);
await bob.equip(bob.inventory.items().find(i => i.name === 'dirt'), 'hand');
try { await bob.placeBlock(bob.blockAt(at(3, -1, 1)), new Vec3(0, 1, 0)); } catch (e) { }
await wait(500);
check('stranger cannot place', name(3, 0, 1) === 'air');
run(`setblock ${o.x + 4} ${o.y} ${o.z + 2} chest`); await wait(400);
try { await bob.activateBlock(bob.blockAt(at(4, 0, 2))); } catch (e) { }
await wait(600);
check('stranger cannot open a chest', !bob.currentWindow);
if (bob.currentWindow) bob.closeWindow(bob.currentWindow);

// Creatures and players: the same hits on a cow outside the land work, inside they don't.
const health = e => e?.metadata?.[9];
const hurt = async (cowName) => {
  const cow = bob.nearestEntity(e => e.name === 'cow' && e.position.distanceTo(bob.entity.position) < 5
    && (cowName === 'in' ? e.position.x >= o.x + 3 : e.position.x < o.x + 3));
  if (!cow) return null;
  bob.attack(cow); await wait(600);
  // Put in the hand by the server: on 1.21.1 the bot library cannot read potions.
  run('item replace entity Bob weapon.mainhand with splash_potion[potion_contents={potion:"minecraft:harming"}]'); await wait(400);
  await bob.lookAt(cow.position.offset(0, 0.3, 0), true); bob.activateItem();
  await wait(1500);
  return cow;
};
run(`summon cow ${o.x + 4.5} ${o.y} ${o.z - 1.5} {NoAI:1b,Tags:["landtest"]}`);
run(`summon cow ${o.x - 1.5} ${o.y} ${o.z - 1.5} {NoAI:1b,Tags:["control"]}`);
await wait(800);
const outside = await hurt('out');
check('(control) a cow in the wilderness gets hurt', outside && (!outside.isValid || health(outside) < 10));
const inside = await hurt('in');
check('stranger cannot hurt a cow on the land (hit and potion)', inside && health(inside) === 10);
try { await bob.dig(bob.blockAt(at(1, -1, -1)), true); } catch (e) { }
await wait(400);
check('(control) stranger can break in the wilderness', name(1, -1, -1) === 'air');
tp('Alice', 4, 0, 0); run('gamemode survival Alice'); await wait(600);
const aliceEntity = bob.players.Alice?.entity;
if (aliceEntity) { bob.attack(aliceEntity); await wait(300); bob.attack(aliceEntity); }
await wait(600);
check('no PvP on the land', alice.health === 20);
run('gamemode creative Alice');

// The world reaching in: lava, a piston, a dispenser, TNT, fire.
run(`setblock ${o.x + 2} ${o.y} ${o.z + 4} lava`);
run(`setblock ${o.x + 1} ${o.y} ${o.z - 4} piston[facing=east]`);
run(`setblock ${o.x + 2} ${o.y} ${o.z - 4} stone`);
run(`setblock ${o.x} ${o.y} ${o.z - 4} redstone_block`);
run(`setblock ${o.x + 2} ${o.y} ${o.z - 2} dispenser[facing=east]`);
run(`item replace block ${o.x + 2} ${o.y} ${o.z - 2} container.0 with water_bucket`);
run(`setblock ${o.x + 2} ${o.y + 1} ${o.z - 2} redstone_block`);
run(`setblock ${o.x + 3} ${o.y} ${o.z - 6} oak_planks`);
run(`setblock ${o.x + 3} ${o.y + 1} ${o.z - 6} oak_planks`);
run(`setblock ${o.x + 2} ${o.y} ${o.z - 6} fire`);
run(`summon tnt ${o.x + 9.5} ${o.y} ${o.z + 3.5} {fuse:1}`);
run(`summon tnt ${o.x - 6.5} ${o.y} ${o.z + 3.5} {fuse:1}`);
await wait(4000);
check('lava flowed outside', name(1, 0, 4) === 'lava' || name(2, 0, 3) === 'lava');
check('lava stays out', name(3, 0, 4) !== 'lava' && name(3, 0, 3) !== 'lava' && name(3, 0, 5) !== 'lava');
check('piston cannot push in', name(2, 0, -4) === 'stone' && name(3, 0, -4) === 'air');
check('dispenser cannot pour in', name(3, 0, -2) !== 'water');
check('(control) TNT breaks the wilderness', name(-7, -1, 3) === 'air' || name(-6, -1, 3) === 'air');
check('TNT breaks nothing', name(9, -1, 3) !== 'air' && name(10, -1, 3) !== 'air');
await wait(8000);
check('fire does not burn the land', name(3, 0, -6) === 'oak_planks' && name(3, 1, -6) === 'oak_planks');
check('the cow on the land is still unhurt after the TNT', health(inside) === 10);

// Banned: Bob can't walk in. The lava goes first: Bob stands beside where it ran.
run(`fill ${o.x - 8} ${o.y - 1} ${o.z - 5} ${o.x + 2} ${o.y + 1} ${o.z + 12} air replace lava`);
alice.chat('/land ban Bob'); await wait(600);
tp('Bob', 1, 0, 1); await wait(600);
await bob.lookAt(at(10, 1, 1).offset(0.5, 0, 0.5), true);
bob.setControlState('forward', true); await wait(1500); bob.setControlState('forward', false);
await wait(300);
check('banned player stays out', bob.entity.position.x < o.x + 3);

// Trusted: Bob can build.
alice.chat('/land unban Bob'); await wait(300);
alice.chat('/land trust Bob'); await wait(600);
tp('Bob', 1, 0, 0); await wait(600);
try { await bob.dig(bob.blockAt(at(3, -1, 0)), true); } catch (e) { }
await wait(500);
check('member can break', name(3, -1, 0) === 'air');

alice.chat('/land abandon'); await wait(800);
await confirmDialog(alice); await wait(1000);
alice.chat('/bal'); await wait(600);
console.log(`[result] ${results.filter(r => r[1]).length}/${results.length} passed`);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
