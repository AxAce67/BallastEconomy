// Quests and pay events. Alice's quests are put in the database before she joins: breaking 5 stone pays 300 once,
// and the weekly one still counts. A pay event doubles what mining pays. Bob, new, gets quests made for him.
//   node e2e/quests.mjs <server console file> <economy.db>
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { join, wait, consoleCommand, ignoreEnchantments } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const sql = q => execFileSync('sqlite3', [process.argv[3], q]).toString().trim();
const results = [];
const check = (name, ok) => { results.push([name, ok]); console.log(`[check] ${name}:`, ok); };
const offlineId = n => {
  const h = createHash('md5').update('OfflinePlayer:' + n).digest();
  h[6] = (h[6] & 0x0f) | 0x30; h[8] = (h[8] & 0x3f) | 0x80;
  const x = h.toString('hex');
  return `${x.slice(0, 8)}-${x.slice(8, 12)}-${x.slice(12, 16)}-${x.slice(16, 20)}-${x.slice(20)}`;
};
const day = Math.floor((Date.now() - new Date().getTimezoneOffset() * 60_000) / 86_400_000);
const week = Math.floor((day + 3) / 7);
const alice = offlineId('Alice');
sql(`INSERT INTO ballast_quests VALUES ('${alice}', 'd${day}', 0, 'miner', 'break', 'stone', 5, 0, 300, 0, ${day}),
  ('${alice}', 'w${week}', 100, 'miner', 'break', 'stone', 40, 0, 1000, 0, ${week * 7 - 3})`);

const a = await join('Alice', { locale: 'ja_jp' });
let chat = '';
a.on('messagestr', m => { chat += m + '\n'; });
await wait(1000);
run('clear Alice'); run('gamemode survival Alice'); run('ballast set Alice 0');
run('give Alice netherite_pickaxe[enchantments={efficiency:5}]'); run('effect give Alice haste 300 2 true');
await wait(800);
ignoreEnchantments(a.inventory.items().find(i => i.name === 'netherite_pickaxe'));
await a.equip(a.inventory.items().find(i => i.name === 'netherite_pickaxe'), 'hand');
a.chat('/jobs join miner'); await wait(800);
a.chat('/jobs quests'); await wait(800);
check('the quests are listed', chat.includes('Stone') && chat.includes('今週の依頼'));
const o = a.entity.position.floored();
const dig = async n => {
  for (let i = 0; i < n; i++) {
    const p = o.offset(1, 0, 0);
    run(`setblock ${p.x} ${p.y} ${p.z} stone`); await wait(250);
    try { await a.dig(a.blockAt(p), true); } catch (e) { console.log('[dig]', e.message); }
    await wait(150);
  }
};
const quests = () => sql(`SELECT period || ':' || progress || ':' || done FROM ballast_quests WHERE player = '${alice}' ORDER BY slot`);
const questPay = () => Number(sql(`SELECT COALESCE(SUM(amount), 0) FROM ballast_ledger WHERE note LIKE 'quest:%'`));
const jobPay = () => Number(sql(`SELECT COALESCE(SUM(amount), 0) FROM ballast_ledger WHERE reason = 'JOB' AND note NOT LIKE 'quest:%'`));
await dig(4);
check('not done at 4 of 5', questPay() === 0);
await dig(3);
await wait(1000);
check('done at 5, paid once', questPay() === 300 && chat.includes('依頼達成'));
await wait(11_000);
const before = jobPay();
console.log('[pay] 7 stone:', before);
run('ballast boost 2 10 miner'); await wait(1500);
check('everyone hears of the event', chat.includes('報酬イベント'));
await dig(7);
await wait(11_000);
const boosted = jobPay() - before;
console.log('[pay] 7 stone at ×2:', boosted);
// Pay is whole money with the fraction carried over: 7 stone is 4.67 (paid 4), doubled 9.33 (+0.67 carried).
check('the event doubles pay', Math.abs(before + boosted - 7 * 2 / 3 * 3) < 1.01 && boosted > before * 1.8);
run('ballast boost stop'); await wait(1500);
a.quit(); await wait(1500);
console.log('[db]', quests());
check('weekly progress is saved on leaving', quests().split('\n')[1] === `w${week}:14:0`);

const b = await join('Bob');
await wait(800);
b.chat('/jobs join digger'); await wait(2000);
const bobs = sql(`SELECT period || ' ' || action || ' ' || target || ' ' || needed || ' ' || reward FROM ballast_quests WHERE player = '${offlineId('Bob')}' ORDER BY slot`);
console.log('[bob]', bobs.replace(/\n/g, ' | '));
const rows = bobs.split('\n');
check('Bob gets daily and weekly quests, none twice', rows.length >= 3 && new Set(rows).size === rows.length
  && rows.some(r => r.startsWith('w')));
let bobChat = '';
b.on('messagestr', m => { bobChat += m + '\n'; });
b.chat('/jobs quests'); await wait(800);
console.log(bobChat.trim());
const failed = results.filter(r => !r[1]);
console.log(`[result] ${results.length - failed.length}/${results.length}`);
b.quit(); await wait(300); process.exit(0);
