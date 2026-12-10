// %ballast_...% through PlaceholderAPI (installed on the test server): balances, ranks, the richest, jobs, quests.
//   node e2e/placeholders.mjs <server console file> <server out.log>
import fs from 'node:fs';
import { join, wait, consoleCommand } from './lib.mjs';
const [cmds, log] = process.argv.slice(2);
const run = c => consoleCommand(cmds, c);
const alice = await join('Alice');
const bob = await join('Bob');
await wait(1000);
run('ballast set Alice 12345'); run('ballast set Bob 500');
alice.chat('/jobs join miner');
// Ranks and the richest are read every 30 seconds.
await wait(32000);
const ask = {
  balance: '%ballast_balance%', short: '%ballast_balance_short%', raw: '%ballast_balance_raw%', rank: '%ballast_rank%',
  top1: '%ballast_top_1_name%=%ballast_top_1_balance%', top2: '%ballast_top_2_name%', top9: '%ballast_top_9_name%',
  jobs: '%ballast_jobs%', level: '%ballast_job_miner_level%', none: '%ballast_job_digger_level%',
  quests: '%ballast_quests_done%/%ballast_quests_total%', mail: '%ballast_mail%', boost: '[%ballast_boost%]',
  symbol: '%ballast_symbol%',
};
const start = fs.readFileSync(log, 'utf8').length;
for (const [k, v] of Object.entries(ask)) run(`papi parse Alice PH ${k}=${v}`);
run('papi parse Bob PH bobrank=%ballast_rank%');
await wait(2000);
const out = fs.readFileSync(log, 'utf8').slice(start).replace(/\x1b\[[0-9;]*m/g, '');
const got = Object.fromEntries([...out.matchAll(/PH (\w+)=(.*)$/gm)].map(m => [m[1], m[2].trim()]));
const want = { balance: '¥12,345', short: '¥12.3k', raw: '12345', rank: '1', top1: 'Alice=¥12,345', top2: 'Bob',
  top9: '-', level: '1', none: '0', mail: '0', boost: '[]', symbol: '¥', bobrank: '2' };
for (const [k, v] of Object.entries(want)) console.log(`[check] ${k} is ${v}: ${got[k] === v}${got[k] === v ? '' : ` (got ${got[k]})`}`);
console.log(`[check] jobs lists the miner job: ${/Miner|採掘/.test(got.jobs ?? '')} (${got.jobs})`);
console.log(`[check] quests read as done/total: ${/^0\/\d+$/.test(got.quests ?? '')} (${got.quests})`);
alice.quit(); bob.quit(); await wait(300); process.exit(0);
