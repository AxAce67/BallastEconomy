// Shared helpers for the end-to-end bots.
import mineflayer from 'mineflayer';
import nbt from 'prismarine-nbt';
import minecraftData from 'minecraft-data';
import fs from 'node:fs';

export const wait = ms => new Promise(r => setTimeout(r, ms));

/** Joins as a bot and prints what it is told. */
// Through a Velocity proxy mineflayer never sees 'spawn', so there being logged in is taken as ready.
export const join = (username, { port = Number(process.env.PORT || 25660), locale = 'en_us', proxy = false } = {}) => new Promise((ok, fail) => {
  const b = mineflayer.createBot({ host: '127.0.0.1', port, username, version: process.env.BOT_VERSION || '1.21.8', auth: 'offline' });
  b.once('login', () => { b.setSettings({ locale }); if (proxy) setTimeout(() => ok(b), 3000); });
  if (!proxy) b.once('spawn', () => ok(b));
  b.once('kicked', r => fail(new Error('kicked ' + JSON.stringify(r))));
  b.on('message', m => { const t = m.toString(); if (t.trim() && !t.includes('joined the game')) console.log(`[${username}] ${t}`); });
  // lastDialog is the form in front of the bot: a dialog, or before 1.21.7 a chest menu or a question in the chat.
  b._client.on('show_dialog', d => { b.lastDialog = d; });
  b.on('windowOpen', w => { if (isForm(w)) b.lastDialog = { window: w }; });
  b.on('message', m => { if (/Type this in the chat|チャットに入力してください/.test(m.toString())) b.lastDialog = { chat: true }; });
});

/** Runs a console command on the test server, which reads its console from this file. */
export const consoleCommand = (file, command) => fs.appendFileSync(file, command + '\n');

const varint = n => { const out = []; do { let b = n & 0x7f; n >>>= 7; if (n) b |= 0x80; out.push(b); } while (n); return Buffer.from(out); };

/** Whether a chest menu is a form: its last row has the green and the red button. */
const isForm = w => w.slots[w.inventoryStart - 7]?.name === 'lime_concrete' && w.slots[w.inventoryStart - 3]?.name === 'red_concrete';

const texts = Object.fromEntries(['en', 'ja'].map(l => [l, Object.fromEntries(fs.readFileSync(new URL(`../paper/src/main/resources/lang/${l}.properties`, import.meta.url), 'utf8')
  .split('\n').filter(x => /^[a-z]/.test(x)).map(x => [x.slice(0, x.indexOf('=')), x.slice(x.indexOf('=') + 1).replace(/<[^>]*>/g, '')]))]));
/** What each input, and each option of a choice, is called in the forms. */
const LABELS = {
  price: ['market.sell.price', 'auction.start.price', 'shop.create.price'], amount: ['market.sell.amount', 'shop.create.amount'],
  hours: ['auction.start.hours'], bid: ['auction.bid.amount'], unit: ['order.place.unit'], quantity: ['order.place.quantity'],
  count: ['order.fill.count'], times: ['shop.offer.times'], days: ['land.menu.days'], name: ['land.menu.add-name', 'land.menu.rename'],
  map: ['shop.create.map'], 'mode:sell': ['shop.mode.sell'], 'mode:buy': ['shop.mode.buy'], 'role:visitor': ['land.menu.remove'],
  ...Object.fromEntries(['member', 'manager', 'banned'].map(r => ['role:' + r, ['land.role.' + r]])),
};
/** The slot of a form's button for an input, past the item it is about in the first row. */
export const formSlot = (w, key) => {
  const names = LABELS[key].flatMap(k => [texts.en[k], texts.ja[k]]);
  const found = w.slots.findIndex((it, i) => i >= 9 && i < w.inventoryStart && it && names.some(n => JSON.stringify(it).includes(`"${n}"`)));
  if (found < 0) throw new Error(`no ${key} in the form`);
  return found;
};

/** Fills in the chest menu that stands in for a dialog on older versions, and presses its confirm button. */
const confirmMenu = async (bot, form, inputs) => {
  let w = form.window;
  for (const [k, v] of Object.entries(inputs)) {
    if (typeof v === 'boolean') {
      if (v) await bot.clickWindow(formSlot(w, k), 0, 0);
    } else if (LABELS[`${k}:${v}`]) {
      await bot.clickWindow(formSlot(w, `${k}:${v}`), 0, 0);
    } else {
      const opened = new Promise((ok, fail) => { bot.once('windowOpen', ok); setTimeout(() => fail(new Error('the form did not come back')), 5000); });
      await bot.clickWindow(formSlot(w, k), 0, 0);
      await wait(400);
      bot.chat(String(v));
      w = await opened;
    }
    await wait(200);
  }
  bot.lastDialog = null;
  await bot.clickWindow(w.inventoryStart - 7, 0, 0).catch(() => {});
};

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
  if (d.window) return confirmMenu(bot, d, inputs);
  if (d.chat) return bot.chat(String(Object.values(inputs)[0]));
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
