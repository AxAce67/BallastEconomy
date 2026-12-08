// Tuning end to end: miners earn 1.5× the points planned. Fixed values are only reported; once approved,
// the rules move pay 5% and land with it; fixing saves a version; a hand-set value changes land prices.
//   node e2e/tuning.mjs <server console file> <economy.db>
import { execFileSync } from 'node:child_process';
import { join, wait, consoleCommand } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', [process.argv[3], q]).toString().trim();

const today = Math.floor(Date.now() / 86_400_000 - new Date().getTimezoneOffset() / 1440);
sql(`DELETE FROM ballast_job_stats`);
sql(`INSERT INTO ballast_job_stats (day, job, money, points, minutes) VALUES
  (${today - 1}, 'miner', 15000, 22500, 600), (${today - 2}, 'woodcutter', 1000, 1800, 120)`);

const alice = await join('Alice', { locale: 'ja_jp' });
run('op Alice');
await wait(1000);
const price = async () => {
  run(`tp Alice 100 -60 100`); await wait(500); alice.chat('/land pos1'); await wait(300);
  run(`tp Alice 131 -60 131`); await wait(500); alice.chat('/land pos2'); await wait(800);
};
console.log('--- fixed: report only');
run('ballast tune');
await wait(1000);
run('ballast tune run');
await wait(1500);
console.log('--- approve and run');
run('ballast tune auto');
await wait(800);
run('ballast tune run');
await wait(1500);
await price();
console.log('--- fix, then land by hand');
run('ballast tune fix');
await wait(800);
run('ballast tune set land 2');
await wait(1000);
await price();
run('ballast tune rollback 1');
await wait(800);
run('ballast tune log');
run('ballast tune versions');
run('ballast tune money');
await wait(1500);
console.log('[db]', sql('SELECT k, v, mode FROM ballast_tuning ORDER BY k').replace(/\n/g, ' | '));
alice.quit(); await wait(300); process.exit(0);
