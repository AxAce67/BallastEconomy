// The price chart: sales on three days at 100, 50 and 200 each show as bars of 3, 1 (at least) and 5 rows.
//   node e2e/prices.mjs <server console file> <economy.db>
import { execFileSync } from 'node:child_process';
import { join, wait, consoleCommand } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', [process.argv[3], q]).toString().trim();

const day = 86_400_000;
const noon = d => { const t = new Date(); t.setHours(12, 0, 0, 0); return t.getTime() - d * day; };
const sale = (d, price, amount) => `('00000000-0000-0000-0000-000000000001', 'x', 'diamond', 'Diamond', ${amount},
  ${price}, ${noon(d)}, ${noon(d)}, 'SOLD', '00000000-0000-0000-0000-000000000002', ${noon(d)}, 's')`;
sql(`INSERT INTO ballast_listings (seller, item, item_key, item_name, amount, price, created, expires, status,
  buyer, closed, server) VALUES ${sale(0, 200, 2)}, ${sale(0, 600, 2)}, ${sale(3, 50, 1)}, ${sale(6, 1000, 5)}`);

const alice = await join('Alice', { locale: 'ja_jp' });
await wait(800);
run('clear Alice'); run('give Alice diamond 1');
await wait(800);
alice.chat('/ah price');
await wait(1500);
const w = alice.currentWindow;
const height = col => [0, 1, 2, 3, 4].filter(r => (w.slots[r * 9 + col]?.name ?? '').includes('green')
  || (w.slots[r * 9 + col]?.name ?? '').includes('lime')).length;
const heights = [...Array(9).keys()].map(height);
console.log('[bars]', heights.join(' '));
// Columns are oldest first: today is column 8 (200 each), 3 days ago column 5 (50), 6 days ago column 2 (200).
console.log('[check] today and six days ago are the tallest:', heights[8] === 5 && heights[2] === 5);
console.log('[check] three days ago is short:', heights[5] === 1);
console.log('[check] days without sales are empty:', heights[0] === 0 && heights[7] === 0);
const tip = w.slots[4 * 9 + 8];
console.log('[tooltip]', JSON.stringify(tip?.customName ?? tip?.displayName));
try { await alice.clickWindow(47, 0, 0); } catch (e) { }
await wait(1500);
const weekly = [...Array(9).keys()].map(c => [0, 1, 2, 3, 4].filter(r =>
  (alice.currentWindow.slots[r * 9 + c]?.name ?? '').match(/green|lime/)).length);
console.log('[weeks]', weekly.join(' '));
console.log('[check] by week, everything is in the last one or two weeks:', weekly.slice(0, 7).every(h => h === 0));
alice.quit(); await wait(300); process.exit(0);
