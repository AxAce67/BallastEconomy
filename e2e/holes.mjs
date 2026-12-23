// Ways round the rules that were closed: falling sand, a wither at a shop, and shelves and copper golems on someone's land.
//   BOT_VERSION=1.21.11 node e2e/holes.mjs <server console file> <economy.db>   (shelves and golems need 1.21.9 or newer)
import { execFileSync } from 'node:child_process';
import { Vec3 } from 'vec3';
import { join, wait, consoleCommand, confirmDialog, ignoreEnchantments, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', ['-readonly', '-cmd', '.timeout 3000', process.argv[3], q]).toString().trim();
let failed = 0;
const check = (name, ok, detail = '') => { if (!ok) failed++; console.log(`[check] ${name}:`, ok, detail); };

const alice = await join('Alice');
const bob = await join('Bob');
await wait(1500);
run('gamerule doMobSpawning false'); run('gamerule spawn_mobs false'); run('time set day'); run('difficulty easy');
run('clear Alice'); run('clear Bob'); run('gamemode survival Alice'); run('gamemode survival Bob');
run('ballast set Alice 100000');
run('tp Alice 100.5 -60 100.5'); run('tp Bob 97.5 -60 100.5'); await wait(2500);
const at = (x, y, z) => new Vec3(x, y, z);
const hold = (bot, name) => { const i = bot.inventory.items().find(x => x.name === name); return i ? bot.equip(i, 'hand') : bot.unequip('hand'); };
const click = (bot, pos, face) => bot.activateBlock(bot.blockAt(pos), face, face.scaled(0.5).offset(0.5, 0.5, 0.5));

// 1. Sand put down by a player pays nothing when it is dug again, also when it fell first.
const jobXp = () => Number(sql('SELECT COALESCE(SUM(xp + (level - 1) * 1000000), 0) FROM ballast_job_members'));
alice.chat('/jobs join digger'); await wait(800);
run('give Alice sand 32'); run('give Alice diamond_shovel');
await wait(800); ignoreEnchantments(alice.inventory.items()[0]);
run('fill 102 -60 100 102 -58 100 stone'); await wait(800);
const digSand = async (wall, face, lands, times) => {
  for (let i = 0; i < times; i++) {
    await hold(alice, 'sand');
    try { await alice.placeBlock(alice.blockAt(wall), face); } catch (e) { }
    await wait(1200);
    const b = alice.blockAt(lands);
    if (b?.name !== 'sand') { console.log('no sand at', lands, b?.name); continue; }
    await hold(alice, 'diamond_shovel');
    await alice.dig(b, true); await wait(400);
  }
};
const settle = async () => { alice.chat('/jobs leave digger'); await wait(1200); alice.chat('/jobs join digger'); await wait(1200); return jobXp(); };
const xp0 = await settle();
await digSand(at(100, -61, 102), at(0, 1, 0), at(100, -60, 102), 4);
const xp1 = await settle();
await digSand(at(102, -58, 100), at(0, 0, 1), at(102, -60, 101), 4);
const xp2 = await settle();
await hold(alice, 'diamond_shovel');
for (let i = 0; i < 4; i++) {
  run('setblock 100 -60 102 sand'); await wait(500);
  await alice.dig(alice.blockAt(at(100, -60, 102)), true); await wait(400);
}
const xp3 = await settle();
check('sand from the world pays', xp3 > xp2, `(${xp3 - xp2})`);
check('placed sand pays nothing', xp1 === xp0, `(${xp1 - xp0})`);
check('sand that fell pays nothing', xp2 === xp1, `(${xp2 - xp1})`);

// 2. A stranger and the shelf on someone's land. The same clicks off the land work.
run('tp Alice 100.5 -60 120.5'); await wait(600); alice.chat('/land pos1'); await wait(500);
run('tp Alice 110.5 -60 130.5'); await wait(600); alice.chat('/land pos2'); await wait(500);
alice.chat('/land claim'); await wait(800); await confirmDialog(alice); await wait(1200);
const shelf = at(105, -60, 125), free = at(105, -60, 140);
for (const s of [shelf, free]) run(`setblock ${s.x} ${s.y} ${s.z} oak_shelf[facing=north]{Items:[{Slot:0b,id:"minecraft:diamond",count:1},{Slot:1b,id:"minecraft:diamond",count:1},{Slot:2b,id:"minecraft:diamond",count:1}]}`);
const take = async s => {
  run(`tp Bob ${s.x + 0.5} ${s.y} ${s.z - 1.5} 0 20`); run('clear Bob'); await wait(1500);
  await bob.lookAt(s.offset(0.5, 0.5, 0), true);
  try { await click(bob, s, at(0, 0, -1)); } catch (e) { console.log(String(e)); }
  await wait(900); return count(bob, 'diamond');
};
check('anyone takes from a shelf off the land', await take(free) > 0);
check('a stranger takes nothing from a shelf on land', await take(shelf) === 0);

// A copper golem off the land, between a copper chest on it and a chest beside it. Another pair is off the land.
for (const [z, x] of [[125, 110], [150, 110]]) {
  run(`setblock ${x} -60 ${z} copper_chest{Items:[{Slot:0b,id:"minecraft:emerald",count:16}]}`);
  run(`setblock ${x + 5} -60 ${z} chest`); run(`summon copper_golem ${x + 3}.5 -60 ${z}.5`);
}
run('tp Alice 112.5 -60 137.5'); await wait(30000);
const nbt = async (x, z) => { let got = ''; const hear = m => { got += m.toString(); }; alice.on('message', hear); run('op Alice'); await wait(300); alice.chat(`/data get block ${x} -60 ${z} Items`); await wait(700); run('deop Alice'); alice.off('message', hear); return got; };
check('a golem carries off the land', /emerald/.test(await nbt(115, 150)));
check('a golem takes nothing from land', !/emerald/.test(await nbt(115, 125)) && /count: 16/.test(await nbt(110, 125)));
run('kill @e[type=copper_golem]');

// 3. A wither next to a shop.
run('tp Alice 100.5 -60 160.5'); run('clear Alice'); run('give Alice diamond'); await wait(1500);
run('setblock 102 -60 160 chest'); run('setblock 102 -60 163 chest'); await wait(1200);
await hold(alice, 'diamond'); await alice.lookAt(at(102.5, -59.6, 160.5), true); await wait(600); alice.chat('/shop create 100 1 sell'); await wait(1200);
run('gamemode spectator Alice'); run('gamemode spectator Bob');
run('gamerule mobGriefing true'); run('gamerule mob_griefing true');
for (const z of [160, 163]) run(`summon wither 102.5 -60 ${z}.5 {Invul:0}`);
for (let i = 0; i < 6; i++) { run('execute as @e[type=wither] run damage @s 2 minecraft:generic'); await wait(500); }
await wait(800); run('kill @e[type=wither]'); await wait(500);
check('the wither breaks a plain chest', alice.blockAt(at(102, -60, 163)).name !== 'chest', alice.blockAt(at(102, -60, 163)).name);
check('a shop survives a wither', alice.blockAt(at(102, -60, 160)).name === 'chest', alice.blockAt(at(102, -60, 160)).name);
console.log(failed ? `${failed} FAILED` : 'ALL PASSED');
alice.quit(); bob.quit(); await wait(500); process.exit(failed ? 1 : 0);
