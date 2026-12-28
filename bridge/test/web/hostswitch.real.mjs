// Host switching with real apps and real pages: two apps (Hana's and Ben's), Cara in a browser on a phone, one AI, a relay on this computer.
//   node bridge/test/web/hostswitch.real.mjs [round|sleep|nobody ...]      needs OUT, RUN (a folder with Forge's res), CP (classes), about 6 GB of free memory
// round = Hana's app is ended hard, Ben's goes on; Hana comes back; Ben closes Proliferate; Hana's goes on.   sleep = Hana's PC has no line: short, then long.
// nobody = everybody else is in a browser.   It writes what the pages say and pictures (OUT/shots); never a card's name, a key or a ticket.
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { createRequire } from 'node:module'; import net from 'node:net'; import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os';
import { spawn } from 'node:child_process'; import { createHash } from 'node:crypto'; import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const { chromium } = createRequire(process.env.PLAYWRIGHT || 'E:/Proliferate/site/package.json')('playwright');
const OUT = process.env.OUT, RUN = process.env.RUN, CP = process.env.CP, JAVA = process.env.JAVA || 'java', WAIT = +(process.env.WAIT || 15000), MIN = +(process.env.MINFREE || 6000);
const HP = 28801, GP = 28811, RELAY = 27880, LINE = 27881, sleep = ms => new Promise(r => setTimeout(r, ms));
const T0 = Date.now(), say = (...a) => console.log(String(Math.round((Date.now() - T0) / 1000)).padStart(4) + 's', ...a.map(x => typeof x === 'string' ? x : JSON.stringify(x)));
let ok = 0, bad = 0; const is = (n, y, got) => { y ? ok++ : bad++; say(y ? 'ok  ' : 'FAIL', n, got === undefined ? '' : got); return y; };
const until = async (f, ms = 30000, step = 250) => { for (const t = Date.now(); Date.now() - t < ms;) { const x = await Promise.resolve().then(f).catch(() => null); if (x) return x; await sleep(step); } return null; };
const get = (p, at) => fetch(`http://127.0.0.1:${p}${at}`).then(r => r.json()), post = (p, at, b = {}) => fetch(`http://127.0.0.1:${p}${at}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(b) }).then(r => r.json());
const free = () => Math.round(os.freemem() / 1048576);
for (const d of ['shots', 'logs', 'tmp']) fs.mkdirSync(path.join(OUT, d), { recursive: true });

// ---------------------------------------------------------------- programs
const mine = new Set();
function run(cmd, args, o, log) { const f = fs.openSync(path.join(OUT, 'logs', log), 'a'), p = spawn(cmd, args, { ...o, stdio: ['ignore', f, f], windowsHide: true }); mine.add(p); p.on('exit', () => mine.delete(p)); return p; }
async function app(who, port, relay) {
  const D = path.join(OUT, who); for (const d of ['tmp', 'docs', 'profile', 'local', 'roaming', 'decks', 'results']) fs.mkdirSync(path.join(D, d), { recursive: true });
  for (const f of fs.readdirSync(process.env.DECKS)) if (/\.txt$/.test(f) && !fs.existsSync(path.join(D, 'decks', f))) fs.copyFileSync(path.join(process.env.DECKS, f), path.join(D, 'decks', f));
  if (await fetch(`http://127.0.0.1:${port}/`).then(() => 1, () => 0)) throw new Error('port ' + port + ' is somebody else\'s');
  const env = { ...process.env, PROLIFERATE_DATA_DIR: D, PROLIFERATE_DOCS_DIR: D + '/docs', PROLIFERATE_PROFILE_DIR: D + '/profile', LOCALAPPDATA: D + '/local', APPDATA: D + '/roaming', PROLIFERATE_NO_AUTO_UPDATE: '1', PROLIFERATE_QUIET: '1', PROLIFERATE_NO_WINDOW: '1', TMP: D + '/tmp', TEMP: D + '/tmp' };
  const p = run(JAVA, ['-Xmx' + (process.env.XMX || '900m'), '-Dproliferate.hostSwitch=on', '-Dproliferate.hostSwitch.gone=' + WAIT, '-Dproliferate.hostSwitch.freeMb=300', '-Dproliferate.hostSwitch.heapMb=700', '-Dproliferate.online=on', '-Dio.netty.tryReflectionSetAccessible=true', '-Djava.awt.headless=true', '-Dfile.encoding=UTF-8', '-Djava.io.tmpdir=' + D + '/tmp', '-Dproliferate.data=' + D, '-Dproliferate.root=' + D, '-cp', CP,
    'mtgar.bridge.TesterServer', '--port', port, '--ws-port', port + 1, '--online-port', port + 2, '--online-bind', '127.0.0.1', '--relay', 'ws://127.0.0.1:' + relay, '--page', path.join(root, 'bridge/web/tester.html'), '--app', 'true', '--my-decks', D + '/decks', '--results', D + '/results', '--prefs', D + '/prefs.json', '--records', D + '/records.json', '--idle-exit-seconds', '1800', '--quiet', 'true'].map(String), { cwd: RUN, env }, who + '.log');
  const t = Date.now(); if (!await until(async () => (await get(port, '/api/game/status')).ready, 150000, 500)) throw new Error(who + "'s app didn't start"); say(who + "'s app is there after", Math.round((Date.now() - t) / 1000), 's, free MB', free()); return p; }
const gone = p => new Promise(r => { if (p.exitCode !== null || p.signalCode) return r(); p.on('exit', r); setTimeout(r, 30000); });
/** Hana's line to the relay: ok | cut (refused, the sockets end) | hole (nothing goes through, nobody is told: a PC asleep) */
const line = { mode: 'ok', all: new Set(), set(m) { line.mode = m; if (m === 'cut') for (const s of line.all) s.destroy(); if (m === 'ok') for (const s of line.all) if (s.dead) s.destroy(); } };
line.srv = net.createServer(c => { if (line.mode === 'cut') { c.destroy(); return; } const u = net.connect(RELAY, '127.0.0.1'); for (const s of [c, u]) { line.all.add(s); s.on('close', () => { line.all.delete(s); (s === c ? u : c).destroy(); }); s.on('error', () => {}); }
  c.on('data', d => { if (line.mode === 'ok') u.write(d); else c.dead = true; }); u.on('data', d => { if (line.mode === 'ok') c.write(d); else c.dead = true; }); });

// ---------------------------------------------------------------- pages
let b; const errs = [];
async function ctx(name, more = {}, keys = {}) {
  const c = await b.newContext({ viewport: { width: 1280, height: 720 }, ...more });
  await c.addInitScript(o => { if (!location.protocol.startsWith('http')) return; delete globalThis.DecompressionStream; const k = { 'stackwise.sessions': '5', 'app.tourSeen': '1', 'app.whatsNewSeen': '99', 'app.walkthrough': '{"off":true,"watched":true,"shown":9}', 'app.audio': '{"muted":true}', ...o }; for (const x in k) if (!localStorage.getItem(x)) localStorage.setItem(x, k[x]); }, keys);
  await c.route(/proliferatemtg\.com/, r => r.abort());
  c.on('page', p => { p.who = name; p.got = []; p.on('pageerror', e => errs.push(name + ': ' + e.message)); p.on('dialog', d => d.accept().catch(() => {}));
    p.on('websocket', w => { w.on('framereceived', f => { try { const m = JSON.parse(f.payload); if (['welcome', 'moved', 'ended', 'heirs', 'closed', 'seatAi', 'start', 'refused'].includes(m.type)) p.got.push({ t: Date.now(), type: m.type, runs: m.talk?.runs, heirs: m.type === 'heirs' ? m.names : m.talk?.heirs, on: m.type === 'seatAi' ? `${m.name}:${m.ai}` : undefined, why: m.type === 'closed' || m.type === 'refused' ? m.text : undefined }); if (m.type === 'decision') p.asked = { t: Date.now(), kind: m.kind, prompt: String(m.prompt || m.text || '').replace(/\s+/g, ' ').slice(0, 60) }; } catch { /* packed */ } }); }); });
  return c; }
const hash = s => createHash('sha256').update(s).digest('hex').slice(0, 8);
/** What the page says (words only: nobody's cards). board = own hand as a fingerprint, lives of everybody. */
const see = p => p.evaluate(() => { const t = q => { const e = document.querySelector(q); return e && !e.hidden && e.offsetParent !== null ? e.innerText.replace(/\s+/g, ' ').slice(0, 400) : ''; };
  const o = { who: t('.tw-turn-who'), turn: t('.tw-turn'), wait: t('.tw-waiting'), ai: t('.tw-aiseat'), away: t('.tw-hostaway'), act: t('.tw-actions').slice(0, 110), over: t('.tw-over') || t('.tw-gone') || t('.tw-replaced'), toast: [...new Set([...document.querySelectorAll('.tw-toasts > *, .toast')].map(e => e.textContent.trim()).filter(Boolean))].slice(-3).join(' | '), page: document.querySelector('.tw-table') ? '' : document.body.innerText.replace(/\s+/g, ' ').slice(0, 260) };
  for (const k in o) if (!o[k]) delete o[k]; return o; }).catch(e => ({ err: e.message.slice(0, 100) }));
const board = async p => { const r = await p.evaluate(() => ({ hand: [...document.querySelectorAll('.tw-hand > .tw-card')].map(e => e.getAttribute('aria-label') || e.querySelector('img')?.alt || '').map(s => s.split(/[,.(]/)[0]).sort().join('|'), n: document.querySelectorAll('.tw-hand > .tw-card').length, gold: document.querySelectorAll('.tw-hand .tw-playable').length, life: [...document.querySelectorAll('.tw-life-n, .tw-otab-life')].map(e => e.textContent.trim()).join('/'), turn: (document.querySelector('.tw-turn')?.textContent.match(/turn\s*(\d+)/i) || [])[1] })); return { cards: r.n, hand: hash(r.hand), life: r.life, turn: +r.turn || 0, gold: r.gold }; };
const calm = async p => { const s = await see(p); return !s.away && !s.over && !!s.turn && !/Reconnecting|Connecting/.test(s.who || ''); };
const shot = async (p, n) => { await p.screenshot({ path: path.join(OUT, 'shots', n + '.png') }).catch(() => {}); };
const shut = async p => { for (let i = 0; i < 3 && await p.locator('dialog[open]').count(); i++) { await p.keyboard.press('Escape'); await sleep(400); } };
/** One step of a simple player. */
const step = p => p.evaluate(() => { const vis = e => e && e.offsetParent !== null && !e.disabled, T = window.__t ||= { tried: {}, n: 0 }; T.n++;
  const m = [...document.querySelectorAll('.tw-modal:not([hidden]) .tw-dlg')].find(vis); if (m) { const pr = [...m.querySelectorAll('button.tw-primary, button.primary, .tw-primary-btn')].find(vis), bs = [...m.querySelectorAll('button')].filter(vis), opt = [...m.querySelectorAll('.tw-choosable, .tw-opt, .tw-option, .tw-card')].filter(vis); if (pr) { pr.click(); return 1; } const keep = bs.find(b => /keep|ok|done|yes|confirm/i.test(b.textContent)); if (keep) { keep.click(); return 1; } if (opt.length) { opt[T.n % opt.length].click(); return 1; } if (bs.length) { bs[T.n % bs.length].click(); return 1; } return 0; }
  const turn = document.querySelector('.tw-turn')?.textContent || '', c = [...document.querySelectorAll('.tw-hand > .tw-card.tw-playable, .tw-hand > .tw-playable')].find(e => !T.tried[turn + e.dataset.cid]); if (c) { T.tried[turn + c.dataset.cid] = 1; const f = c.querySelector('.tw-face') || c; for (const t of ['pointerdown', 'pointerup', 'click']) f.dispatchEvent(new (t === 'click' ? MouseEvent : PointerEvent)(t, { bubbles: true, cancelable: true, button: 0, isPrimary: true, pointerId: 1, pointerType: 'mouse' })); return 1; }
  const ch = [...document.querySelectorAll('.tw-choosable, .tw-targetable')].filter(vis), b = [...document.querySelectorAll('.tw-actions .tw-primary-btn, .tw-primary-btn')].find(vis); if (b) { b.click(); return 1; } if (ch.length) { ch[T.n % ch.length].click(); return 1; } return 0; }).catch(() => 0);
/** They play until it is the turn of one of ps (who goes on after the change: on the turn of whoever is gone the AI plays on at once, and nothing could be compared). */
async function theirTurn(ps, all) { for (let i = 0; i < 200; i++) { for (const p of ps) if (/^Main phase 1 \(your turn\)/.test((await see(p)).act || '') && (await board(p)).turn) return p.who; for (const p of all) await step(p); await sleep(350); } return ''; }
const turnOf = async p => (await board(p).catch(() => ({ turn: 0 }))).turn;
/** They play until turn n (seen by the first page). */
async function play(ps, n, ms = 100000) { const t = Date.now(); let at = 0; while (Date.now() - t < ms) { for (const p of ps) await step(p); await sleep(250); at = await turnOf(ps[0]); if (at >= n || (await see(ps[0])).over) break; } return at; }
/** Everybody stops when each is asked something or waits; then the boards can be compared. */
async function still(ps) { let last = ''; for (let i = 0; i < 40; i++) { const x = JSON.stringify(await Promise.all(ps.map(async p => [await board(p), (await see(p)).act]))); if (x === last && i > 3) return; last = x; await sleep(1200); } }
/** The lines a page shows until everybody is calm again. */
async function follow(ps, ms, tag) { const last = {}, seen = {}, back = {}, t = Date.now(); while (Date.now() - t < ms && ps.some(p => !back[p.who])) { for (const p of ps) { const s = await see(p), x = JSON.stringify([s.away, s.toast, s.who, s.over, s.page].filter(Boolean)); if (x !== last[p.who]) say('    ', p.who, ((Date.now() - t) / 1000).toFixed(1) + 's', last[p.who] = x); if (s.away && !seen[p.who]) { seen[p.who] = 1; await shot(p, `${tag}-away-${p.who}`); } if (!back[p.who] && p.got.some(g => g.t > t && g.type === 'welcome') && await calm(p)) { back[p.who] = p.got.filter(g => g.t > t && g.type === 'welcome').at(-1).t - t; await shot(p, `${tag}-back-${p.who}`); } } await sleep(300); } return back; }

const PHONE = { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, userAgent: 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36' };
async function browserFriend(c, code, name) { const g = await c.newPage(); await g.goto(`http://127.0.0.1:${RELAY}/${code}`); await sleep(800); const w = g.locator('[data-way=browser]').first(); if (await w.isVisible().catch(() => false)) await w.click(); await g.fill('#name', name); await g.click('#go'); await g.waitForSelector('#ready:not([disabled])', { timeout: 30000 }); await g.click('#ready'); return g; }
async function appFriend(c, code) { const g = await c.newPage(); await g.goto(`http://127.0.0.1:${GP}/app/#/online`); await g.waitForSelector('#frLink', { timeout: 20000 }); await sleep(1200); await shut(g); await shot(g, 'app-first-page'); await g.fill('#frLink', `http://127.0.0.1:${RELAY}/${code}`); await g.click('[data-act="useLink"]'); const r = g.locator('#olReady, button:has-text("I\'m ready")').first(); await r.waitFor({ timeout: 30000 }); await sleep(1500); await r.click(); return g; }

/** The table: Hana hosts, Ben in his app (or a browser), Cara on a phone, one AI. */
async function table({ ben = true } = {}) {
  const hc = await ctx('Hana', {}, { 'app.online': JSON.stringify({ name: 'Hana', deck: 'file:Mutant Menace.txt', people: 3 }) }), h = await hc.newPage();
  await h.goto(`http://127.0.0.1:${HP}/app/#/online`); await h.waitForSelector('[data-act="openMine"]', { timeout: 20000 }); await sleep(1500); await shut(h);
  await h.locator('[data-act="openMine"]').first().click(); const L = await until(async () => { const x = await get(HP, '/api/online/lobby'); return x.hosting && x.online?.status === 'ready' && x; }); if (!L) throw new Error('no table');
  const seats = L.seats.filter(s => s.kind !== 'host').length; for (let i = L.seats.length; i < 3; i++) await post(HP, '/api/online/seat', { add: true, kind: 'friend' });
  const code = L.online.code || L.code;
  const bc = await ctx('Ben', {}, { 'app.online': JSON.stringify({ name: 'Ben', deck: 'file:Necron Dynasties.txt', people: 2 }) }), cc = await ctx('Cara', PHONE);
  const g = ben ? await appFriend(bc, code) : await browserFriend(bc, code, 'Ben'), k = await browserFriend(cc, code, 'Cara');
  await post(HP, '/api/online/seat', { add: true, kind: 'ai' });
  await until(async () => (await get(HP, '/api/online/lobby')).seats.filter(s => s.kind === 'friend').every(s => s.ready), 20000); await sleep(4000);
  const v = await get(HP, '/api/online/lobby'); say('room: seats', v.seats.map(s => s.kind + (s.ready ? '+' : '')), 'safe', v.safe === undefined ? 'not said' : v.safe); say('     the host reads', await h.locator('#olSafe').innerText().catch(() => '')); await shot(h, 'room-host');
  await h.locator('#olStart').click(); await sleep(800); const any = h.locator('dialog[open] button:has-text("Start anyway")'); if (await any.count()) await any.click();
  for (const p of [h, g, k]) await p.waitForSelector('.tw-table', { timeout: 60000 }); return { h, g, k, hc, bc, cc, code };
}
const people = async p => { await p.keyboard.press('Escape').catch(() => {}); const t = await p.evaluate(() => { const b = [...document.querySelectorAll('.tw-table button')].find(e => /friends|people|talk/i.test((e.title || '') + (e.getAttribute('aria-label') || '')) && e.offsetParent); b?.click(); return b ? b.title || b.getAttribute('aria-label') : ''; }); await sleep(500); const x = await p.evaluate(() => [...document.querySelectorAll('.tw-sound-note')].filter(e => e.offsetParent).map(e => e.textContent).join(' | ')); return { t, x }; };
const lastHeirs = p => p.got.filter(g => g.heirs !== undefined).at(-1)?.heirs;

const cases = {};
cases.round = async () => {
  let A = await app('hana', HP, LINE), B = await app('ben', GP, RELAY); b = await chromium.launch({ channel: 'chrome', headless: true, args: ['--mute-audio', '--disable-gpu'] });
  let { h, g, k, hc, code } = await table(); await play([h, g, k], 6); say('turn', await turnOf(h), 'Ben\'s copy', await get(GP, '/api/online/heir'), 'heirs', { h: lastHeirs(h), g: lastHeirs(g), k: lastHeirs(k) });
  for (const p of [h, g, k]) { say('     box', p.who, await people(p)); await shot(p, 'r1-box-' + p.who); await people(p); }
  say('asked:', await theirTurn([g, k], [h, g, k])); await still([h, g, k]); const was = [await board(g), await board(k)], q = [await see(g), await see(k)], asked = [g, k].map(p => p.asked); for (const p of [h, g, k]) await shot(p, 'r1-before-' + p.who); say('before', was, q.map(s => s.act));
  A.kill('SIGKILL'); await gone(A); say('Hana\'s app is ended hard; free MB', free());
  const back = await follow([g, k], WAIT + 60000, 'r1'); if (!is('Ben and Cara are back at the table without a click (ms)', back.Ben && back.Cara, back)) { say('copy', await get(GP, '/api/online/heir')); throw new Error('no takeover'); }
  await sleep(3000); const now = [await board(g), await board(k)], q2 = [await see(g), await see(k)]; is('Ben: the same hand, lives and turn', JSON.stringify(now[0]) === JSON.stringify(was[0]), now[0]); is('Cara too', JSON.stringify(now[1]) === JSON.stringify(was[1]), now[1]);
  for (const [i, p] of [g, k].entries()) if (/\S/.test(q[i].act || '')) is(p.who + ': what was asked is asked again', q[i].act === q2[i].act, { was: q[i].act, now: q2[i].act, asked: asked[i]?.kind, again: p.asked?.kind });
  is('runs in Ben\'s', g.got.at(-1) && [g, k].every(p => p.got.filter(x => x.type === 'welcome').at(-1)?.runs === 'Ben')); const t1 = await turnOf(k); for (const p of [g, k]) { say('     box', p.who, await people(p)); await shot(p, 'r1-after-' + p.who); await people(p); }
  const t2 = await play([k, g], t1 + 5); is('the game goes on 5 turns', t2 >= t1 + 5, `${t1} to ${t2}`); if (process.env.TELL) say('FIRST ROUND DONE');
  { const n = await g.context().newPage(); await n.goto(`http://127.0.0.1:${GP}/app/`); await sleep(2500); await shut(n); await n.evaluate(() => { import('./common/game.js').then(m => m.confirmReplaceGame()).then(x => { window.may = x; }); }); await sleep(1200); const q = await n.locator('dialog[open]').innerText().catch(() => ''); is('Ben starts a game of his own: asked first', /for everyone/.test(q), q.replace(/\s+/g, ' ')); await shot(n, 'r1-ben-newgame'); await shut(n);
    await n.evaluate(() => dispatchEvent(new Event('beforeunload', { cancelable: true }))); await sleep(1500); say('Ben closes the window and stays, reads', await n.evaluate(() => [...document.querySelectorAll('.toast')].map(e => e.textContent.trim()).join(' | '))); await n.close(); }
  await hc.pages()[0]?.close(); A = await app('hana', HP, LINE); h = await hc.newPage(); await h.goto(`http://127.0.0.1:${HP}/app/`); await sleep(3500); await shut(h); say('Hana opens Proliferate', await see(h)); await shot(h, 'r2-hana-home');
  await h.goto(`http://127.0.0.1:${HP}/app/#/online`); const go = h.locator('[data-act="goBack"]').first(); const there = await go.waitFor({ timeout: 15000 }).then(() => 1, () => 0); await sleep(800); say('Play with friends says', await h.locator('.fr-goback').innerText().catch(() => 'nothing')); await shot(h, 'r2-hana-friends'); if (!is('Hana sees the way back', there)) throw new Error('no way back');
  await go.click(); is('Hana is back at the table', await until(() => calm(h), 60000)); await sleep(3000); say('Hana', await see(h), await board(h)); await shot(h, 'r2-hana-back'); is('and plays her own seat', await until(async () => { const s = await see(h); return !s.ai; }, 15000), await see(h));
  let at = await turnOf(k); await play([k, g, h], at + 2); say('copy at Hana\'s', await until(async () => { const c = await get(HP, '/api/online/heir'); return c.copy && c.behind < 5 && c; }, 90000)); await until(() => (lastHeirs(k) || []).includes('Hana'), 30000); say('heirs', { h: lastHeirs(h), g: lastHeirs(g), k: lastHeirs(k) });
  say('asked:', await theirTurn([h, k], [h, g, k])); await still([h, k, g]); const w2 = [await board(h), await board(k)], a2 = [await see(h), await see(k)]; for (const p of [h, g, k]) { say('     box', p.who, await people(p)); await shot(p, 'r2-box-' + p.who); await people(p); }
  h.got = []; k.got = []; await g.close(); await post(GP, '/api/app/quit'); const tq = Date.now(); const b2 = follow([h, k], WAIT + 60000, 'r3'); await gone(B); say('Ben closed Proliferate; his app was gone after', Date.now() - tq, 'ms'); const bb = await b2; is('Hana and Cara are back without a click (ms)', bb.Hana && bb.Cara, bb);
  await sleep(3000); is('Hana: the same hand, lives and turn', JSON.stringify(await board(h)) === JSON.stringify(w2[0]), await board(h)); is('Cara too', JSON.stringify(await board(k)) === JSON.stringify(w2[1]), await board(k)); say('asked', a2.map(s => s.act), [(await see(h)).act, (await see(k)).act]);
  is('runs in Hana\'s', [h, k].every(p => p.got.filter(x => x.type === 'welcome').at(-1)?.runs === 'Hana')); at = await turnOf(k); const t4 = await play([k, h], at + 5); is('and goes on 5 turns', t4 >= at + 5, `${at} to ${t4}`); await shot(h, 'r3-hana-end'); await shot(k, 'r3-cara-end');
};
cases.sleep = async () => {
  await app('hana', HP, LINE); await app('ben', GP, RELAY); b = await chromium.launch({ channel: 'chrome', headless: true, args: ['--mute-audio', '--disable-gpu'] });
  const { h, g, k } = await table(); await play([h, g, k], 4); say('heirs', lastHeirs(k)); await still([h, g, k]);
  line.set('hole'); say('Hana\'s PC says nothing for', WAIT * .6, 'ms'); let f = follow([g, k], WAIT * .6 + 25000, 's1'); await sleep(WAIT * .6); line.set('ok'); say('back', await f); is('a short sleep: the game is still at Hana\'s', !(await get(GP, '/api/online/lobby')).runs && await until(() => calm(k), 30000)); say('Hana', await see(h));
  await play([h, g, k], await turnOf(k) + 1); await still([h, g, k]); const was = await board(h); h.got = []; line.set('hole'); f = await follow([g, k], WAIT + 60000, 's2'); is('a long one: it goes on at Ben\'s', f.Ben && f.Cara, f); say('Hana meanwhile', await see(h)); await shot(h, 's2-hana-alone');
  line.set('ok'); const m = await until(() => h.got.find(x => x.type === 'moved'), 60000); is('Hana\'s table hears that it moved', !!m); await sleep(1500); say('Hana reads', await see(h)); await shot(h, 's2-hana-moved');
  { await h.locator('.tw-over-new').click(); is('Hana sits at the table again', await until(() => calm(h), 60000)); await sleep(2500); say('Hana', await see(h), await board(h), 'was', was); await shot(h, 's2-hana-back'); const t = await turnOf(k), u = await play([k, g, h], t + 3); is('all three play on', u >= t + 3, `${t} to ${u}`); }
};
cases.nobody = async () => {
  const A = await app('hana', HP, LINE); b = await chromium.launch({ channel: 'chrome', headless: true, args: ['--mute-audio', '--disable-gpu'] }); const { h, g, k } = await table({ ben: false }); await play([h, g, k], 3); say('heirs', lastHeirs(k)); for (const p of [h, k]) { say('     box', p.who, await people(p)); await shot(p, 'n-box-' + p.who); await people(p); }
  A.kill('SIGKILL'); await gone(A); await follow([g, k], 30000, 'n'); say('Cara reads', await see(k)); is('nobody promises anything', !/goes on in/.test((await see(k)).away || '')); await h.context().pages()[0].close(); await app('hana', HP, LINE); const n = await h.context().newPage(); await n.goto(`http://127.0.0.1:${HP}/app/#/online`); await n.locator('[data-act="goBack"]').first().click({ timeout: 20000 }).catch(() => say('no way back offered')); await sleep(14000); say('Hana goes back while nobody runs it, reads', (await see(n)).page, await n.locator('.ol-status, #olGStatus, [role=status]').allInnerTexts().catch(() => '')); await shot(n, 'n-hana-early');
};
// Hana's app fell over and she starts it again at once: nobody has taken over yet
cases.early = async () => {
  let A = await app('hana', HP, LINE); await app('ben', GP, RELAY); b = await chromium.launch({ channel: 'chrome', headless: true, args: ['--mute-audio', '--disable-gpu'] }); const { h, g, k, hc } = await table(); await play([h, g, k], 4); say('heirs', lastHeirs(k)); say('asked:', await theirTurn([g, k], [h, g, k])); await still([h, g, k]); const was = await board(h);
  A.kill('SIGKILL'); await gone(A); const t = Date.now(); await h.close(); A = await app('hana', HP, LINE); const n = await hc.newPage(); await n.goto(`http://127.0.0.1:${HP}/app/#/online`); await n.locator('[data-act="goBack"]').first().click({ timeout: 20000 }); say('she goes back after', Date.now() - t, 'ms');
  let last = ''; const back = await until(async () => { const s = await see(n), x = (s.page || '').replace(/^.*?About & Help/, '').replace(/in \d+ s/, 'in n s') || JSON.stringify([s.away, s.who]); if (x !== last) { say('     Hana reads', last = x); if (/Nobody runs/.test(x)) await shot(n, 'e-hana-early'); } return calm(n); }, WAIT + 60000, 500);
  is('Hana is at the table by herself as soon as Ben\'s app has it (ms)', back, Date.now() - t); await sleep(3000); const now = await board(n); is('the same hand and lives', now.hand === was.hand && now.life === was.life, { was, now }); for (const p of [g, k]) is(p.who + ' is there too', await until(() => calm(p), 30000)); await shot(n, 'e-hana-back'); const u = await turnOf(k), v = await play([k, g, n], u + 3); is('they play on', v >= u + 3, `${u} to ${v}`);
};

const names = process.argv.slice(2).filter(n => cases[n]);
if (!await until(() => free() >= MIN, +(process.env.PATIENCE || 1200000), 2000)) { say('only', free(), 'MB free'); process.exit(3); }
line.srv.listen(LINE, '127.0.0.1');
const rel = run(process.execPath, ['test/serve.mjs', '--port', RELAY, '--heir-wait', WAIT, '--rooms-per-ip', 20].map(String), { cwd: path.join(root, 'tools/relay-cloudflare') }, 'relay.log'); await until(() => fetch(`http://127.0.0.1:${RELAY}/`).then(() => 1), 30000);
for (const n of names.length ? names : ['round']) { say('==', n); try { await cases[n](); } catch (e) { bad++; say('STOPPED', String(e.stack).slice(0, 500)); for (const c of b?.contexts() || []) for (const p of c.pages()) { say(p.who, await see(p)); await shot(p, n + '-stop-' + p.who); } } await b?.close().catch(() => {}); b = null; for (const p of [...mine]) if (p !== rel) { p.kill('SIGKILL'); await gone(p); } line.set('ok'); }
if (errs.length) say('page errors', [...new Set(errs)].slice(0, 8)); say(`${ok} ok, ${bad} failed; free MB ${free()}`); for (const p of mine) p.kill('SIGKILL'); process.exit(bad ? 1 : 0);
