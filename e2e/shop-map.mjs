// Land and shops on FeatherMap (and BlueMap when a second address is given): shown only when the owner wants it,
// taken off again, off for everyone with shops.map: false. Fresh flat world.
//   node e2e/shop-map.mjs <server folder> <console file> <feathermap url> [bluemap url]
import fs from 'node:fs';
import { join, wait, consoleCommand, confirmDialog } from './lib.mjs';
const [dir, file, feather, blue] = process.argv.slice(2);
const run = c => consoleCommand(file, c);
let bad = 0;
const check = (what, ok, seen) => { if (!ok) bad++; console.log(`[check] ${what}: ${!!ok}`, ok ? '' : seen); };
const get = async u => { try { return JSON.stringify(await (await fetch(u)).json()); } catch (e) { return String(e); } };
const maps = async () => ({ feather: await get(`${feather}/api/markers/world`) + await get(`${feather}/api/pins/world`), blue: blue ? await get(`${blue}/maps/world/live/markers.json`) : null });
const config = (from, to) => {
  const f = `${dir}/plugins/BallastEconomy/config.yml`; const t = fs.readFileSync(f, 'utf8');
  if (!t.includes(from)) throw new Error('not in config: ' + from);
  fs.writeFileSync(f, t.replace(from, to)); run('ballast reload');
};
/** Whether both maps show it (or neither). */
const shows = async (what, text, want) => {
  for (let i = 0; ; i++) {
    const m = await maps(); const f = m.feather.includes(text), b = blue ? m.blue.includes(text) : want; const ok = f === want && b === want;
    if (ok || i === 14) return check(what, ok, { feather: f, blue: b });
    await wait(1000);
  }
};

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
const said = []; bob.on('message', m => said.push(m.toString())); alice.on('message', m => said.push(m.toString()));
await wait(1500);
const o = alice.entity.position.floored();
const tp = (who, dx, dz) => run(`tp ${who} ${o.x + dx + 0.5} ${o.y} ${o.z + dz + 0.5}`);
run('difficulty peaceful');
for (const n of ['Alice', 'Bob']) { run(`gamemode survival ${n}`); run(`ballast set ${n} 100000`); }
tp('Alice', 10, 10); await wait(500); alice.chat('/land pos1'); await wait(300);
tp('Alice', 25, 25); await wait(500); alice.chat('/land pos2'); await wait(300);
alice.chat('/land claim'); await wait(800); await confirmDialog(alice); await wait(1000);
tp('Alice', 15, 15); await wait(400);

run('give Alice diamond 1');
const a = o.offset(17, 0, 15), b = o.offset(13, 0, 15);
for (const p of [a, b]) run(`setblock ${p.x} ${p.y} ${p.z} chest`);
await wait(1000);
await alice.equip(alice.inventory.items().find(i => i.name === 'diamond'), 'hand');
// The first shop from the command: hidden. The second from the dialog, with the tick.
await alice.lookAt(a.offset(0.5, 0.5, 0.5), true); await wait(200); alice.chat('/shop create 7111 4 sell'); await wait(1500);
await alice.lookAt(b.offset(0.5, 0.5, 0.5), true); await wait(200); alice.lastDialog = null; alice.chat('/shop'); await wait(800);
await confirmDialog(alice, { mode: 'sell', amount: 1, price: '8222', map: true });
await shows('ticked in the dialog: shown', '8,222', true);
await shows('made with the command: not shown', '7,111', false);
await alice.lookAt(a.offset(0.5, 0.5, 0.5), true); await wait(200); alice.chat('/shop map');
await shows('/shop map puts it on', '7,111', true);
tp('Bob', 15, 14); await wait(600);
await bob.lookAt(a.offset(0.5, 0.5, 0.5), true); await wait(200); said.length = 0; bob.chat('/shop map'); await wait(1500);
await shows("someone else can't take it off", '7,111', true);
check('and is told why', said.some(s => s.includes("isn't yours")), said);
alice.chat('/shop map'); await shows('/shop map takes it off', '7,111', false);
alice.chat('/shop map'); await shows('and on again', '7,111', true);
config('  map: true', '  map: false');
await shows('shops.map false: none shown', '7,111', false);
await shows('shops.map false: the other neither', '8,222', false);
said.length = 0; alice.chat('/shop map'); await wait(1000);
check('and /shop map says so', said.some(s => s.includes('地図に出せません')), said);
config('  map: false', '  map: true');
await shows('on again: the choice was kept', '7,111', true);
await alice.lookAt(a.offset(0.5, 0.5, 0.5), true); await wait(200); alice.chat('/shop remove');
await shows('a closed shop goes', '7,111', false);
console.log('waiting for land to be drawn...');
for (let i = 0; i < 65 && !(await maps()).feather.includes('Alice'); i++) await wait(1000);
await wait(1000);
console.log(JSON.stringify(await maps(), null, 1));
alice.quit(); bob.quit(); await wait(300); process.exit(bad ? 1 : 0);
