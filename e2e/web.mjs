// The web pages follow /ballast reload, and /web gives no link while there are none.
//   node e2e/web.mjs <server console file> <economy.db>
import fs from 'node:fs'; import net from 'node:net'; import path from 'node:path';
import { join, wait, consoleCommand } from './lib.mjs';
const run = c => consoleCommand(process.argv[2], c);
const file = path.join(path.dirname(process.argv[3]), 'config.yml');
const original = fs.readFileSync(file, 'utf8');
const check = (what, ok) => console.log(`[check] ${what}:`, !!ok);
/** Writes the web settings into config.yml and reloads. */
const set = async (enabled, port, url = `http://localhost:${port}`) => {
  const text = original.replace(/^web:\n[\s\S]*?(?=^\S)|^web:\n[\s\S]*$/m, `web:\n  enabled: ${enabled}\n  bind: "127.0.0.1"\n  port: ${port}\n  url: "${url}"\n\n`);
  if (text === original) throw new Error('no web section in config.yml');
  fs.writeFileSync(file, text);
  return said('/ballast reload');
};
const up = port => fetch(`http://127.0.0.1:${port}/`).then(r => r.ok, () => false);
const bob = await join('Bob');
run('op Bob'); await wait(1000);
/** What Bob is told after a command, with the links in it. */
const said = async command => {
  const lines = [], add = m => lines.push(m.toString() + JSON.stringify(m.json ?? m));
  bob.on('message', add); bob.chat(command); await wait(1200); bob.off('message', add);
  return lines.join('\n');
};
const link = t => t.match(/https?:\/\/[^"]*\/login\?t=/)?.[0];

let t = await said('/web');
check('no link while the pages are off', !link(t) && t.includes("aren't set up"));
await set(true, 18130);
check('a reload starts them', await up(18130));
check('and /web gives the link', link(await said('/web')) === 'http://localhost:18130/login?t=');
await set(true, 18130);
check('they stay after a reload that changes nothing', await up(18130));
await set(true, 18131);
check('a reload moves them to another port', await up(18131) && !await up(18130));
fs.writeFileSync(file, 'web:\n  enabled: "\n bad');
t = await said('/ballast reload');
check('a broken file is refused and they stay', t.includes('Not reloaded') && await up(18131));
const busy = net.createServer().listen(18132, '127.0.0.1'); await wait(200);
t = await set(true, 18132);
check('a port in use is told, and gives no link', t.includes('could not start') && !link(await said('/web')));
busy.close(); await wait(200);
await said('/ballast reload');
check('the next reload tries again', await up(18132));
await set(false, 18132, 'https://money.example.com');
check('a reload stops them', !await up(18132));
check("another server's pages still get a link", link(await said('/web')) === 'https://money.example.com/login?t=');
fs.writeFileSync(file, original);
bob.quit(); await wait(300); process.exit(0);
