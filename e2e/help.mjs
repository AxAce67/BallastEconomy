// The help shows everyone only the commands they may use, and the rest of /ballast stays with admins.
//   node e2e/help.mjs <server console file>
import { join, wait, consoleCommand } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);

const alice = await join('Alice', { locale: 'ja_jp' });
const bob = await join('Bob');
run('deop Bob');              // from an earlier run on this server
await wait(1000);
/** What a player is told after a command. */
const said = async (bot, command) => {
  const lines = [];
  const add = m => lines.push(m.toString());
  bot.on('message', add);
  bot.chat(command);
  await wait(900);
  bot.off('message', add);
  return lines.join('\n');
};

for (const command of ['/ballast', '/ballast help']) {
  const t = await said(bob, command);
  console.log(`[check] ${command} lists the topics:`, ['[Money]', '[Jobs]', '[Market]', '[Land]', '/trade <player>'].every(x => t.includes(x)));
  console.log('[check] but not what is for admins or switched off:', !t.includes('[Admin]') && !t.includes('/web'));
}
console.log('[check] in Japanese too:', (await said(alice, '/ballast help')).includes('[お金]'));
const land = await said(bob, '/ballast help land');
console.log('[check] a topic lists its commands:', ['/land claim', '/land trust <player>', '[Back]'].every(x => land.includes(x)));
console.log('[check] shops are not offered for a map that is not there:', !(await said(bob, '/ballast help shop')).includes('/shop map'));

// Bob is no admin.
run('ballast set Bob 100'); await wait(500);
for (const c of ['set Bob 999999', 'give Bob 5', 'reload', 'history Alice', 'tune', 'boost 2 30', 'import', 'discord test', 'help admin']) {
  await said(bob, '/ballast ' + c);
}
const balance = await said(bob, '/balance');
console.log('[check] players cannot use the admin commands:', /100(?!\d)/.test(balance) && !/999/.test(balance));
console.log('[check] and are not shown them:', !(await said(bob, '/ballast help admin')).includes('/ballast tune'));

run('op Bob'); await wait(800);
console.log('[check] admins see their topic:', (await said(bob, '/ballast help')).includes('[Admin]'));
const admin = await said(bob, '/ballast help admin');
console.log('[check] with its commands:', ['/ballast tune', '/ballast import', '/land bypass'].every(x => admin.includes(x)));
await said(bob, '/ballast set Bob 777');
console.log('[check] and can use them:', (await said(bob, '/balance')).includes('777'));
run('ballast help'); run('ballast help admin'); await wait(500);
alice.quit(); bob.quit(); await wait(500); process.exit(0);
