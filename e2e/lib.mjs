// Shared helpers for the end-to-end bots.
import mineflayer from 'mineflayer';
import nbt from 'prismarine-nbt';
import minecraftData from 'minecraft-data';
import fs from 'node:fs';

export const wait = ms => new Promise(r => setTimeout(r, ms));

/** Joins as a bot and prints what it is told. */
// Through a Velocity proxy mineflayer never sees 'spawn', so there being logged in is taken as ready.
export const join = (username, { port = 25660, locale = 'en_us', proxy = false } = {}) => new Promise((ok, fail) => {
  const b = mineflayer.createBot({ host: '127.0.0.1', port, username, version: process.env.BOT_VERSION || '1.21.8', auth: 'offline' });
  b.once('login', () => { b.setSettings({ locale }); if (proxy) setTimeout(() => ok(b), 3000); });
  if (!proxy) b.once('spawn', () => ok(b));
  b.once('kicked', r => fail(new Error('kicked ' + JSON.stringify(r))));
  b.on('message', m => { const t = m.toString(); if (t.trim() && !t.includes('joined the game')) console.log(`[${username}] ${t}`); });
  b._client.on('show_dialog', d => { b.lastDialog = d; });
});

/** Runs a console command on the test server, which reads its console from this file. */
export const consoleCommand = (file, command) => fs.appendFileSync(file, command + '\n');

const varint = n => { const out = []; do { let b = n & 0x7f; n >>>= 7; if (n) b |= 0x80; out.push(b); } while (n); return Buffer.from(out); };

/**
 * Presses the confirm button of the last dialog, with values for its inputs (strings for text, numbers for
 * sliders, booleans for ticks). mineflayer 4.39 writes custom_click_action in the pre-1.21.6 shape, so the packet is built here:
 * the id, then the payload as length-prefixed network NBT. The packet's number differs between versions.
 */
const clickId = version => {
  const m = minecraftData(version).protocol.play.toServer.types.packet[1][0].type[1].mappings;
  return Number(Object.keys(m).find(k => m[k] === 'custom_click_action'));
};
export const confirmDialog = async (bot, inputs = {}) => {
  for (let i = 0; i < 30 && !bot.lastDialog; i++) await wait(100);
  const d = bot.lastDialog; bot.lastDialog = null;
  if (!d) throw new Error('no dialog');
  const action = d.dialog.data.value.yes.value.action.value;
  const value = { ...action.additions.value };
  for (const [k, v] of Object.entries(inputs)) value[k] = typeof v === 'boolean' ? { type: 'byte', value: v ? 1 : 0 } : typeof v === 'number' ? { type: 'float', value: v } : { type: 'string', value: v };
  const named = nbt.writeUncompressed({ type: 'compound', name: '', value }, 'big');
  const tag = Buffer.concat([named.subarray(0, 1), named.subarray(3)]);
  const id = Buffer.from(action.id.value, 'utf8');
  bot._client.writeRaw(Buffer.concat([varint(clickId(bot.version)), varint(id.length), id, varint(tag.length), tag]));
};

/** mineflayer 4.39 cannot read enchantments on 1.21.8 items, which breaks digging; treat every item as plain. */
export const ignoreEnchantments = item => Object.defineProperty(Object.getPrototypeOf(item), 'enchants', { get() { return [] }, configurable: true });

export const count = (bot, name) => bot.inventory.items().filter(i => i.name === name).reduce((n, i) => n + i.count, 0);
