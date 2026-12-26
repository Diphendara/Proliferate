// fb-0400: a deck of yours for an AI with a banned card: Play setup says which card, and "Play it anyway" plays it with house rules (views/play.js)
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const src = fs.readFileSync(path.join(root, 'bridge/web/app/views/play.js'), 'utf8').replace(/\r/g, '');
  const from = src.indexOf('  const rivalOk = new Set();'), to = src.indexOf('  let watchRun = false;', from), cut = src.slice(src.lastIndexOf('  async function rivalBanned', from), to);
  eq('the check is found', from > 0 && to > from && cut.includes('rivalBanned'), true);
  /** What Start does with the AI's deck: the error, what was asked, the switch, the checks sent and what goes to the server. */
  const start = async ({ banned = ['Mana Crypt'], format = 'commander', on = false, answer = true, mode = 'mine', turns = 1 } = {}) => {
    const asked = [], checks = [], legal = [], sw = { checked: on }, result = { ok: true, banned, formatLegal: false };
    const env = { st: { format, opps: [{ mode, file: 'a.txt' }] }, AI_NAMES: ['Ashling'], oppViews: [{ read: async () => ({ text: 'LIST', result }) }], oppEds: [{ text: () => 'LIST', commanders: ['Krenko'], ok: () => true, result }],
      dialog: async d => { asked.push(d.body.replace(/<[^>]+>/g, '')); return { value: answer }; }, api: { check: async (text, f, c, x, how) => { checks.push([text, f, how]); return { ok: true, banned, again: true }; } }, legalOk: async r => { legal.push(!!r.again); }, $: () => sw };
    const box = new Function('env', `const { st, AI_NAMES, oppViews, oppEds, dialog, api, legalOk, $ } = env; let houseRules = ${on}; const esc = s => String(s), deckTitle = f => f, legalInName = () => '', fullLabel = f => f[0].toUpperCase() + f.slice(1), lacksCommander = () => false, summary = () => {}, persist = () => {};
      ${cut}\nreturn { validateOpp, house: () => houseRules };`)(env);
    let deck, error = ''; for (let i = 0; i < turns; i++) try { deck = await box.validateOpp(0); } catch (e) { error = e.message; }
    return { deck, error, asked, checks, legal, house: [box.house(), sw.checked] };
  };
  const yes = await start();
  eq('the card is named, once, with what "Play it anyway" does', yes.asked, ["Ashling's deck “a.txt” has a card on the Commander banned list: Mana Crypt.You can play it anyway: that turns on House rules › Allow banned cards, for this game only. The game then counts apart from your win–loss record."]);
  eq('... and it goes on with house rules', [yes.deck, yes.error, yes.house, yes.checks, yes.legal], [{ file: 'a.txt' }, '', [true, true], [['LIST', 'commander', { houseRules: true }]], [true]]);
  const no = await start({ answer: false });
  eq('Cancel: no game, the switch stays off, the line under Start names it', [no.deck, no.error, no.house], [undefined, "Ashling's deck “a.txt” has a banned card (Mana Crypt). Take it out, or give Ashling another deck.", [false, false]]);
  const on = await start({ on: true });
  eq('house rules are on already: nothing is asked', [on.deck, on.asked, on.error], [{ file: 'a.txt' }, [], '']);
  const paste = await start({ mode: 'paste', banned: ['Mana Crypt', 'Black Lotus'] });
  eq('a pasted list with two', [paste.deck, /has 2 cards on the Commander banned list: Mana Crypt, Black Lotus\./.test(paste.asked[0])], [{ text: 'LIST', commanders: ['Krenko'] }, true]);
  eq('no banned card, and Constructed (no such list): as before', [(await start({ banned: [] })).asked, (await start({ format: 'constructed' })).asked], [[], []]);
  eq('Start again: not asked again', (await start({ turns: 2 })).asked.length, 1);
};
