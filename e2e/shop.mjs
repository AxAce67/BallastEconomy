// A selling shop and a buying shop: open them, trade with them, and check they are protected.
//   node e2e/shop.mjs <server console file>
import { Vec3 } from 'vec3';
import { join, wait, consoleCommand, confirmDialog, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
const p = alice.entity.position.floored();
const sell = p.offset(2, 0, 0);
const buy = p.offset(-2, 0, 0);
run(`setblock ${sell.x} ${sell.y} ${sell.z} chest`);
run(`setblock ${buy.x} ${buy.y} ${buy.z} chest`);
run('clear Alice'); run('clear Bob');
run('give Alice diamond 1'); run('give Alice cobblestone 1'); run('give Bob cobblestone 64');
run('tp Bob Alice');
run('ballast set Alice 1000'); run('ballast set Bob 1000');
await wait(1200);

await alice.equip(alice.inventory.items().find(i => i.name === 'diamond'), 'hand');
await alice.lookAt(sell.offset(0.5, 0.5, 0.5));
alice.chat('/shop create 100 4 sell');
await wait(800);
await alice.equip(alice.inventory.items().find(i => i.name === 'cobblestone'), 'hand');
await alice.lookAt(buy.offset(0.5, 0.5, 0.5));
alice.chat('/shop create 30 32 buy');
await wait(800);
run(`item replace block ${sell.x} ${sell.y} ${sell.z} container.0 with diamond 16`);
await wait(500);

// Bob buys twice (8 diamonds) and sells 64 cobblestone (twice 32).
await bob.activateBlock(bob.blockAt(sell));
await confirmDialog(bob, { times: 2 });
await wait(1500);
console.log('[check] Bob got 8 diamonds:', count(bob, 'diamond') === 8);
await bob.activateBlock(bob.blockAt(buy));
await confirmDialog(bob, { times: 2 });
await wait(1500);
console.log('[check] Bob sold all cobblestone:', count(bob, 'cobblestone') === 0);
bob.chat('/bal');
alice.chat('/bal');
await wait(800);

// Bob can't break it, and a hopper under it takes nothing.
run(`setblock ${sell.x} ${sell.y - 1} ${sell.z} hopper`);
run('gamemode survival Bob');
try { await bob.dig(bob.blockAt(sell), true); } catch (e) { }
await wait(2500);
run(`data get block ${sell.x} ${sell.y} ${sell.z} Items`);
run(`data get block ${sell.x} ${sell.y - 1} ${sell.z} Items`);
run('execute as @e[type=text_display] run data get entity @s text');
await wait(1000);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
