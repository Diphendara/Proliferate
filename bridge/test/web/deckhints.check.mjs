// Deck AI hints (common/deckhints.js): the Deck Lab's last tab "AI hints", several hints per deck, each with the owner's
// own words; the editor writes the text form the server reads (DeckHints.java).  Copyright (C) 2027 Proliferate contributors; see NOTICE.md. GPL-3.0-or-later.
import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os'; import { execFileSync } from 'node:child_process';
export default async ({ eq, page, root }) => {
  globalThis.location ??= { protocol: 'http:', host: 'localhost', hostname: 'localhost', search: '', hash: '', pathname: '/', origin: 'http://localhost', href: 'http://localhost/' };   // common/api.js reads it as it loads
  const { hintsText, chooseType, chatNotes, priorityLevel } = await page('common/deckhints.js');
  eq('the level of a priority hint, 1 to 10', [priorityLevel('priority 10'), priorityLevel('Priority 1'), priorityLevel('priority 11'), priorityLevel('cast early')], [10, 1, 0, 0]);
  eq('the chatbot\'s notes: "# why" with the rule above it, one after a rule on its line, what couldn\'t be done',
    chatNotes('```\ndeck: aggro\n# why: "agresivo"\ncard: K-9, Mark I = cast early  # why: es de uno\n# approximated: duplicar las piedras -> cast early at max speed\n# not possible: no bajar artefactos antes\n#covered: todo\nkeep: a 1-drop creature\n```'),
    [{ kind: 'why', text: '"agresivo"', rule: 'deck: aggro' }, { kind: 'why', text: 'es de uno', rule: 'card: K-9, Mark I = cast early' },
      { kind: 'approximated', text: 'duplicar las piedras -> cast early at max speed', rule: '' }, { kind: 'not possible', text: 'no bajar artefactos antes', rule: '' },
      { kind: 'covered', text: 'todo', rule: '' }]);
  eq('no notes in plain rules', chatNotes('deck: combo\ncard: X = cast early'), []);
  eq('"choose <type>": the type is read from the words, other hints have none', [chooseType('choose Elemental'), chooseType('Choose  Time Lord'), chooseType('cast early'), chooseType('choose')], ['Elemental', 'Time Lord', '', '']);
  eq('a card with "choose" is written like any other hint', hintsText({ plan: '', cards: new Map([['Collective Inferno', ['choose Elemental']]]) }), 'card: Collective Inferno = choose Elemental');
  const cards = new Map([['Sakura-Tribe Elder', ['sacrifice first']], ['Colossal Dreadmaw', ['cast late', 'never discard']], ['Forest', []]]);
  eq('plan and cards, one line each, a card without hints left out', hintsText({ plan: 'ramp', cards }),
    'deck: ramp\ncard: Sakura-Tribe Elder = sacrifice first\ncard: Colossal Dreadmaw = cast late, never discard');
  eq('no plan: no deck line', hintsText({ plan: '', cards: new Map([['Fire // Ice', ['cast early']]]) }), 'card: Fire // Ice = cast early');
  eq('play styles: one style line after the plan', hintsText({ plan: 'aggro', styles: ['aggressive', 'hold tricks'], cards: new Map() }), 'deck: aggro\nstyle: aggressive, hold tricks');
  eq('combos and win cards: a line per combo (a one-card combo left out), one win line', hintsText({ plan: '', combos: [['Sakura-Tribe Elder', 'Colossal Dreadmaw'], ['Forest']], wins: ['Colossal Dreadmaw', 'Grizzly Bears'], cards: new Map() }),
    'combo: Sakura-Tribe Elder + Colossal Dreadmaw\nwin: Colossal Dreadmaw, Grizzly Bears');
  eq('nothing: empty (a hint needs a rule)', hintsText({ plan: '', cards: new Map() }), '');
  const read = f => fs.readFileSync(path.join(root, f), 'utf8');
  const tile = read('bridge/web/app/common/decktile.js'), lab = read('bridge/web/app/views/lab.js'), win = read('bridge/web/app/common/deckhints.js');
  eq('a deck file\'s menu has "AI hints…" and opens the Deck Lab on that tab', [/data-m="hints"[^<]*AI hints…/.test(tile), /m === 'hints'\) openDeck\(d, 'hints'\)/.test(tile)], [true, true]);
  const order = [...lab.matchAll(/data-tab="([a-z]+)"/g)].map(m => m[1]);
  eq('the Deck Lab has an "AI hints" tab, the last one, after Test vs AI', [order.at(-1), order.at(-2), /'test', 'hints'\]/.test(lab), /t === 'hints'\) cleanups\.push\(renderHintsTab\(body/.test(lab)], ['hints', 'test', true, true]);
  eq('the tab reads the saved hints and shows each with the owner\'s words, and all of them together', [/\/api\/deck\/hints\?file=/.test(win), /g\.words \?/.test(win), /data\.combined/.test(win), /data\.notes/.test(win)], [true, true, true, true]);
  eq('the editor saves every hint, the changed one with its words', [/groups: toSave\(groups\)/.test(win), /groups\[index\] = \{ words, text \}/.test(win), /skip: index/.test(win)], [true, true, true]);
  eq('"Copy empty template" asks the server for the prompt without the words (no words needed first)', [/data-template[^>]*>[^<]*<[^>]*>[^<]*Copy empty template/.test(win) || /data-template[\s\S]{0,300}Copy empty template/.test(win), /template \? \{ file, skip: index, template: true \}/.test(win), /\$\('\[data-template\]'\)\.onclick = \(\) => copyPrompt\(true\)/.test(win), /if \(!template && !words\.trim\(\)\)/.test(win)], [true, true, true, true]);
  eq('the editor scrolls inside its frame: only the body scrolls, the buttons stay', [/dialog\.modal\.dh-dlg\[open\] \{ display: flex;[^}]*overflow: hidden/.test(win), /dialog\.modal\.dh-dlg \.m-body \{[^}]*overflow-y: auto/.test(win)], [true, true]);
  eq('phone, upright: the Deck Lab\'s seven tabs fit one row', /\.lab > \.panel:not\(\.left\) > \.tabs \{ display: grid; grid-template-columns: repeat\(7,/.test(read('bridge/web/app/mobile.css')) && order.length === 7, true);
  eq('after a save the tab reads them again', [/dispatchEvent\(new CustomEvent\('deck-hints-changed'/.test(win), /addEventListener\('deck-hints-changed'/.test(win)], [true, true]);
  // both files parse as modules (node --check on a .js file reads it as a plain script, which let a broken quote through)
  const parses = f => { const t = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'dh-')), 'x.mjs'); fs.copyFileSync(path.join(root, f), t); try { execFileSync(process.execPath, ['--check', t], { stdio: 'pipe' }); return 'ok'; } catch (e) { return String(e.stderr).split(/\r?\n/).find(l => /Error/.test(l)) || 'error'; } };
  eq('views/lab.js and common/deckhints.js parse as modules', [parses('bridge/web/app/views/lab.js'), parses('bridge/web/app/common/deckhints.js')], ['ok', 'ok']);
  const server = read('bridge/src/mtgar/bridge/DeckHints.java');
  eq('the hint words the server knows are the words the editor shows (from the server\'s catalog)', /cat\.cardHints\.map/.test(win) && /"sacrifice first"/.test(server), true);
};
