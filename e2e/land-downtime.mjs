// Alice buys land and rents a room of it to Bob, for land-downtime.sh.
//   node e2e/land-downtime.mjs <server console file>
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const [alice, bob] = [await join('Alice'), await join('Bob')];
await wait(1000);
const o = alice.entity.position.floored();
const tp = async (who, dx, dy, dz) => { run(`tp ${who} ${o.x + dx + 0.5} ${o.y + dy} ${o.z + dz + 0.5}`); await wait(700); };
const say = async (b, text) => { b.chat(text); await wait(800); };
for (const n of ['Alice', 'Bob']) run(`ballast set ${n} 10000`);
await tp('Alice', 3, 0, -6); await say(alice, '/land pos1'); await tp('Alice', 14, 0, 6); await say(alice, '/land pos2');
await say(alice, '/land claim'); await confirmDialog(alice); await wait(1200);
await tp('Alice', 5, 0, -3); await say(alice, '/land pos1'); await tp('Alice', 8, 0, 0); await say(alice, '/land pos2');
await say(alice, '/land plot create 100 Room');
await tp('Bob', 6, 0, -2); await say(bob, '/land rent 2'); await confirmDialog(bob); await wait(1200);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
