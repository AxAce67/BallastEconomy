// Alice auctions 2 diamonds; Bob bids from the menu, Carol outbids him, and Carol wins when it ends.
//   node e2e/auction.mjs <server console file> <economy.db>
import { execFileSync } from 'node:child_process';
import { join, wait, consoleCommand, confirmDialog, count } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', [process.argv[3], q]).toString().trim();

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
const carol = await join('Carol');
await wait(1000);
for (const n of ['Alice', 'Bob', 'Carol']) { run(`clear ${n}`); run(`ballast set ${n} 1000`); }
run('give Alice diamond 2');
await wait(1200);

alice.chat('/auction start 100 2');
await wait(1000);
const id = Number(sql("SELECT MAX(id) FROM ballast_auctions"));
console.log('[check] auction stored:', id > 0, count(alice, 'diamond') === 0);

bob.chat('/auction');
await wait(1000);
try { await bob.clickWindow(0, 0, 0); } catch (e) { }
await wait(800);
await confirmDialog(bob, { bid: '150' });
await wait(1000);
carol.chat(`/auction bid ${id} 151`);   // too low: needs 158
await wait(600);
carol.chat(`/auction bid ${id} 200`);
await wait(1000);
for (const b of [alice, bob, carol]) b.chat('/bal');
await wait(800);

sql(`UPDATE ballast_auctions SET ends = ${Date.now()} WHERE id = ${id}`);
await wait(12000);
for (const b of [alice, bob, carol]) b.chat('/bal');
await wait(1500);
console.log('[check] Carol got the diamonds:', count(carol, 'diamond') === 2);
console.log('[check] status:', sql(`SELECT status FROM ballast_auctions WHERE id = ${id}`));
for (const b of [alice, bob, carol]) b.quit();
await wait(500); process.exit(0);
