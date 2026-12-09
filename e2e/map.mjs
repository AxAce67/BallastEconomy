// Land for BlueMap to draw: Alice's (for sale, with a plot free), Bob's, and server land. Then read BlueMap's markers.
//   node e2e/map.mjs <server console file> [bluemap url]
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const url = process.argv[3] ?? 'http://127.0.0.1:8100';
const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
await wait(1000);
const o = alice.entity.position.floored();
const tp = (who, dx, dy, dz) => run(`tp ${who} ${o.x + dx + 0.5} ${o.y + dy} ${o.z + dz + 0.5}`);
const claim = async (bot, name, x1, z1, x2, z2, cmd = '/land claim') => {
  tp(name, x1, 0, z1); await wait(500); bot.chat('/land pos1'); await wait(300);
  tp(name, x2, 0, z2); await wait(500); bot.chat('/land pos2'); await wait(300);
  bot.chat(cmd); await wait(800); await confirmDialog(bot); await wait(1200);
};
for (const n of ['Alice', 'Bob']) { run(`gamemode survival ${n}`); run(`ballast set ${n} 100000`); }
run('op Bob');
await wait(500);
await claim(alice, 'Alice', 0, 0, 19, 19);
tp('Alice', 2, 0, 2); await wait(400); alice.chat('/land pos1'); await wait(300);
tp('Alice', 6, 3, 6); await wait(400); alice.chat('/land pos2'); await wait(300);
alice.chat('/land plot create 50 <b>Room</b> & "1"'); await wait(800);
tp('Alice', 10, 0, 10); await wait(400); alice.chat('/land sell 8000'); await wait(800);
await claim(bob, 'Bob', 30, 0, 45, 15);
await claim(bob, 'Bob', 0, 30, 25, 45, '/land admin');
console.log('waiting for the map to be drawn again...');
await wait(65_000);
const res = await fetch(`${url}/maps/world/live/markers.json`);
const sets = await res.json();
const land = sets['ballast-land'];
console.log('[set]', land?.label, Object.keys(land?.markers ?? {}).length, 'markers');
for (const [id, m] of Object.entries(land?.markers ?? {})) {
  console.log('[marker]', id, m.label, m.lineColor && JSON.stringify(m.lineColor), '|', m.detail);
}
alice.quit(); bob.quit(); await wait(300); process.exit(0);
