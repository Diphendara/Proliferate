// Proliferate: deck AI hints, the Deck Lab's "AI hints" tab. Copyright (C) 2027 Proliferate contributors; see NOTICE.md. GPL-3.0-or-later.
// A deck has any number of hints. Each keeps what its owner asked for in their own words (any language) and the rules that
// came from it: what the deck is about (a plan) and what the AI should do with some cards ("sacrifice first", "cast late"...).
// An AI that plays the deck gets all of them together; a later hint wins over an earlier one, and the tab says where.
// Rules come from the menus, or from the owner's words: the editor makes a prompt for any chatbot, the player pastes its
// answer back and sees what it understood before it is used. The server (DeckHints.java) keeps them in the side file <deck>.ai.
import { get, post } from './api.js';
import { esc, icon, dialog, confirmDialog, toast } from './ui.js';

const CSS = `
.dh-tab { display: grid; gap: 18px; }
.dh-tab h3 { margin: 0 0 8px; font-size: 15px; }
.dh-card { border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 14px 16px; background: rgba(255, 255, 255, .025); min-width: 0; }
.dh-head { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; justify-content: space-between; }
.dh-rules { list-style: none; margin: 0; padding: 0; display: grid; gap: 6px; }
.dh-rules li { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.dh-rules li > span:first-child { font-weight: 600; margin-right: 2px; }
.dh-words { margin: 0 0 10px; padding: 8px 12px; border-left: 3px solid var(--accent); background: rgba(244, 184, 96, .06); border-radius: 0 6px 6px 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.dh-words.none { border-left-color: var(--line); background: none; color: var(--ink-dim); font-style: italic; }
.dh-list { display: grid; gap: 12px; }
.dh-num { font-size: 12.5px; color: var(--ink-dim); font-weight: 650; }
.dh-acts { display: flex; gap: 6px; }
.dh-dlg h3 { margin: 18px 0 6px; font-size: 15px; }
.dh-dlg .dh-row { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.dh-dlg .dh-row input[list] { flex: 1 1 220px; min-width: 0; }
.dh-dlg .dh-row select { min-width: 0; max-width: 100%; }
.dh-dlg .dh-cards { list-style: none; margin: 10px 0 0; padding: 0; max-height: 30vh; overflow-y: auto; }
.dh-dlg .dh-cards li { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; padding: 5px 0; border-top: 1px solid var(--line); }
.dh-dlg .dh-cards li:first-child { border-top: 0; }
.dh-dlg .dh-cards li > b { margin-right: 4px; }
.dh-dlg .dh-cards .chip button { all: unset; cursor: pointer; line-height: 1; padding: 0 2px; }
.dh-dlg .dh-cards .chip button:focus-visible { outline: 2px solid var(--accent); border-radius: 4px; }
.dh-dlg textarea { width: 100%; min-height: 70px; box-sizing: border-box; }
.dh-dlg .dh-out:empty { display: none; }
.dh-dlg .dh-out { margin-top: 10px; }
.dh-dlg .dh-out ul { margin: 6px 0 0; padding-left: 18px; }
.dh-dlg details { margin-top: 14px; border-top: 1px solid var(--line); padding-top: 10px; }
.dh-dlg summary { cursor: pointer; font-weight: 650; }`;

const cap = w => String(w || '').charAt(0).toUpperCase() + String(w || '').slice(1);

/** One hint's rules as the text form the server reads ("deck: ..." / "card: ... = ..."). */
export function hintsText(state) {
  const lines = [];
  if (state.plan) lines.push('deck: ' + state.plan);
  for (const [card, list] of state.cards) if (list.length) lines.push(`card: ${card} = ${list.join(', ')}`);
  return lines.join('\n');
}

/** {plan, cards:{name:[words]}} from the server -> an editable state. */
const stateOf = h => ({ plan: (h && h.plan) || '', cards: new Map(Object.entries((h && h.cards) || {})) });

/** The rules of a hint (or of all of them together) as a list, or '' when there are none. */
function rulesHtml(h, cat) {
  const cards = Object.entries((h && h.cards) || {}).filter(([, l]) => l.length);
  const about = h && h.plan ? ((cat && cat.plans || []).find(p => p.id === h.plan) || {}).about : '';
  return (h && h.plan ? `<p class="small" style="margin:0 0 8px"><b>The deck is ${esc(h.plan)}</b>${about ? ` <span class="dim">· ${esc(about)}</span>` : ''}</p>` : '')
    + (cards.length ? `<ul class="dh-rules">${cards.map(([c, l]) => `<li><span data-card="${esc(c)}">${esc(c)}</span>${l.map(w => `<span class="chip accent">${esc(cap(w))}</span>`).join('')}</li>`).join('')}</ul>` : '');
}

/** The hints as the server saves them: [{words, text}]. */
const toSave = groups => groups.map(g => ({ words: g.words || '', text: g.text || '' }));

/** The Deck Lab's "AI hints" tab. opts.file(): the saved deck file, or '' for a list not saved yet. Returns a cleanup. */
export function renderHintsTab(body, opts) {
  let alive = true, data = null;
  const file = () => opts.file() || '';
  const head = `<style>${CSS}</style>`;
  const draw = () => {
    if (!alive) return;
    const f = file();
    if (!f) { body.innerHTML = head + '<div class="dh-tab"><div class="dh-card"><h3>AI hints</h3><p class="small dim" style="margin:0">Save the deck first. Then you can tell the AI how to play it, in your own words: what the deck is about and what to do with some cards.</p></div></div>'; return; }
    if (!data) { body.innerHTML = head + '<div class="dh-tab"><div class="row small dim"><span class="spinner"></span> Loading…</div></div>'; return; }
    if (!data.ok) { body.innerHTML = head + `<div class="dh-tab"><div class="dh-card"><h3>AI hints</h3><p class="small dim" style="margin:0">${esc(data.error || 'Could not read the AI hints of this deck.')}</p></div></div>`; return; }
    const cat = data.catalog, groups = data.groups || [];
    const all = rulesHtml(data.combined, cat);
    body.innerHTML = head + `<div class="dh-tab">
      <p class="small" style="margin:0">When an AI plays this deck (an AI opponent, Watch AI play, the deck tester), it follows these hints, all of them together. Your own games with it stay the same. What the deck is about counts with the Strong AI (Play setup: AI strength).</p>
      <section class="dh-card" aria-label="What the AI is told">
        <h3>What the AI is told</h3>
        ${all || '<p class="small dim" style="margin:0">Nothing yet: the AI works out the plan itself and plays every card the usual way.</p>'}
        ${(data.notes || []).length ? `<div class="problem soft" style="margin-top:10px">${icon('warn', 'sm')}<span>${data.notes.map(esc).join('<br>')}</span></div>` : ''}
      </section>
      <section aria-label="Your hints">
        <div class="dh-head" style="margin-bottom:10px"><h3 style="margin:0">Your hints${groups.length ? ` (${groups.length})` : ''}</h3><button type="button" class="btn sm primary" data-add-hint>${icon('plus', 'sm')} Add a hint</button></div>
        <div class="dh-list">${groups.length ? groups.map((g, i) => `<article class="dh-card" data-i="${i}">
            <div class="dh-head" style="margin-bottom:8px"><span class="dh-num">Hint ${i + 1}</span><span class="dh-acts">
              <button type="button" class="btn sm" data-edit title="Change this hint">Edit</button>
              <button type="button" class="btn sm danger" data-del title="Delete this hint" aria-label="Delete hint ${i + 1}">${icon('trash', 'sm')}</button></span></div>
            ${g.words ? `<blockquote class="dh-words">${esc(g.words)}</blockquote>` : '<p class="dh-words none small">Picked in the menus</p>'}
            ${rulesHtml(g.hints, cat) || '<p class="small dim" style="margin:0">No rules.</p>'}
            ${(g.problems || []).length ? `<p class="tiny dim" style="margin:8px 0 0">${icon('warn', 'sm')} ${esc(g.problems.join(' '))}</p>` : ''}
          </article>`).join('') : '<p class="small dim" style="margin:0">No hints yet. Press Add a hint: write what you want in your own words, or pick rules in the menus.</p>'}</div>
      </section>
    </div>`;
    body.querySelector('[data-add-hint]').onclick = () => editHint(f, data, -1);
    body.querySelectorAll('[data-i]').forEach(el => {
      const i = +el.dataset.i;
      el.querySelector('[data-edit]').onclick = () => editHint(f, data, i);
      el.querySelector('[data-del]').onclick = async () => {
        if (!await confirmDialog('Delete this hint?', `Hint ${i + 1} and its rules go. The other hints stay.`, 'Delete', 'danger')) return;
        await saveAll(f, data.groups.filter((_, j) => j !== i), 'Deleted the hint.');
      };
    });
  };
  const load = async () => {
    const f = file();
    data = null;
    draw();
    if (!f) return;
    let r;
    try { r = await get('/api/deck/hints?file=' + encodeURIComponent(f)); } catch (e) { r = { ok: false, error: e.message }; }
    if (!alive || file() !== f) return;
    data = r || { ok: false };
    draw();
  };
  const onChange = e => { if (!e.detail || e.detail.file === file()) load(); };
  window.addEventListener('deck-hints-changed', onChange);
  window.addEventListener('decks-changed', load);   // the deck was saved with other cards: its hints are checked again
  load();
  return () => { alive = false; window.removeEventListener('deck-hints-changed', onChange); window.removeEventListener('decks-changed', load); };
}

/** Saves all the deck's hints ([{words, text}] or the server's groups) and tells the tab. True when saved. */
async function saveAll(file, groups, said) {
  let res;
  try { res = await post('/api/deck/hints', { file, groups: toSave(groups), save: true }); } catch (e) { res = { error: e.message }; }
  if (!res || !res.ok) { toast((res && res.error) || 'The hints were not saved.', 'bad', 9000); return false; }
  window.dispatchEvent(new CustomEvent('deck-hints-changed', { detail: { file } }));
  if (said) toast(said, 'good');
  return true;
}

/**
 * Adds (index -1) or changes one hint: the owner's own words, and the rules that come from them (the menus, or a
 * chatbot's answer to the prompt made from the words). data: the server's answer for the deck.
 */
export async function editHint(file, data, index) {
  const cat = data.catalog, cards = data.cards || [];
  const was = index >= 0 ? data.groups[index] : null;
  const state = stateOf(was && was.hints);
  let words = was ? was.words || '' : '';
  const group = Object.fromEntries(cat.cardHints.map(x => [x.id, x.group]));
  const about = Object.fromEntries(cat.cardHints.map(x => [x.id, x.about]));
  const saveLabel = index >= 0 ? 'Save hint' : 'Add hint';
  const r = await dialog({
    title: index >= 0 ? `Hint ${index + 1}` : 'New hint',
    wide: true,
    body: `<style>${CSS}</style>
      <label class="field">What you want, in your own words<textarea data-words placeholder="For example: this deck makes lots of tokens and wins with Craterhoof Behemoth; sacrifice the Elders first and never throw away the Craterhoof."></textarea></label>
      <p class="small dim" style="margin:6px 0 0">Kept exactly as you write it, in any language, so you can always see what these rules came from.</p>
      <details data-chat ${index < 0 ? 'open' : ''}>
        <summary>Turn your words into rules with the chatbot you like</summary>
        <p class="small">Copy the prompt, paste it into ChatGPT, Claude, Gemini or any other chatbot, then paste its answer here. You can also write the lines by hand: <code>deck: combo</code>, <code>card: Sakura-Tribe Elder = sacrifice first</code>.</p>
        <div class="dh-row"><button type="button" class="btn sm" data-copy>${icon('external', 'sm')} Copy prompt for your AI</button><span class="small dim" data-copied role="status"></span></div>
        <label class="field" style="margin-top:12px">The chatbot's answer<textarea data-answer placeholder="deck: ...&#10;card: ... = ..."></textarea></label>
        <div class="dh-row" style="margin-top:8px"><button type="button" class="btn sm" data-read>${icon('check', 'sm')} Read the answer</button></div>
        <div class="dh-out" data-out aria-live="polite"></div>
      </details>
      <h3>Rules</h3>
      <div class="dh-row"><select data-plan aria-label="What the deck is about">
        <option value="">The deck: let the AI work it out</option>
        ${cat.plans.map(p => `<option value="${esc(p.id)}" title="${esc(p.about)}">The deck is ${esc(p.id)}: ${esc(p.about)}</option>`).join('')}
      </select></div>
      <div class="dh-row" style="margin-top:10px">
        <input type="text" list="dh-names" data-card placeholder="A card of the deck" aria-label="Card" autocomplete="off" spellcheck="false">
        <datalist id="dh-names">${cards.map(c => `<option value="${esc(c)}">`).join('')}</datalist>
        <select data-hint aria-label="Hint">${cat.cardHints.map(x => `<option value="${esc(x.id)}" title="${esc(x.about)}">${esc(cap(x.id))}</option>`).join('')}</select>
        <button type="button" class="btn sm" data-add>${icon('plus', 'sm')} Add</button>
      </div>
      <p class="small dim" data-about style="margin:6px 0 0"></p>
      <ul class="dh-cards" data-list aria-live="polite"></ul>`,
    buttons: [{ label: 'Cancel', value: null }, { label: saveLabel, value: true, kind: 'primary' }],
    onOpen: d => {
      d.classList.add('dh-dlg');
      const $ = s => d.querySelector(s);
      const wordsBox = $('[data-words]'), plan = $('[data-plan]'), card = $('[data-card]'), hint = $('[data-hint]'), list = $('[data-list]'), aboutLine = $('[data-about]');
      wordsBox.value = words;
      wordsBox.oninput = () => { words = wordsBox.value; };
      plan.value = state.plan;
      plan.onchange = () => { state.plan = plan.value; };
      const showAbout = () => { aboutLine.textContent = about[hint.value] || ''; };
      hint.onchange = showAbout;
      showAbout();
      const draw = () => {
        list.innerHTML = [...state.cards].filter(([, l]) => l.length).map(([c, l]) => `<li data-c="${esc(c)}"><b data-card="${esc(c)}">${esc(c)}</b>${l.map(w => `<span class="chip accent" title="${esc(about[w] || '')}">${esc(cap(w))}<button type="button" data-drop="${esc(w)}" aria-label="Remove ${esc(w)} from ${esc(c)}">${icon('close', 'sm')}</button></span>`).join('')}</li>`).join('')
          || '<li class="small dim">No card rules yet.</li>';
        list.querySelectorAll('[data-drop]').forEach(b => b.onclick = () => {
          const c = b.closest('li').dataset.c;
          state.cards.set(c, state.cards.get(c).filter(w => w !== b.dataset.drop));
          draw();
        });
      };
      draw();
      const add = () => {
        const typed = card.value.trim().toLowerCase();
        const c = cards.find(x => x.toLowerCase() === typed) || cards.find(x => x.toLowerCase().split(/\s*\/\/\s*/).includes(typed));
        if (!c) { toast(typed ? `“${card.value.trim()}” is not in this deck.` : 'Pick a card of the deck first.', 'bad'); card.focus(); return; }
        const w = hint.value, had = state.cards.get(c) || [];
        const clash = had.find(x => x !== w && group[x] === group[w]);
        if (clash) toast(`“${cap(clash)}” and “${cap(w)}” can’t go together: “${cap(w)}” replaces it.`);
        state.cards.set(c, [...had.filter(x => x !== clash && x !== w), w]);
        card.value = '';
        draw();
        card.focus();
      };
      $('[data-add]').onclick = add;
      card.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); e.stopPropagation(); add(); } });

      $('[data-copy]').onclick = async () => {
        const note = $('[data-copied]');
        if (!words.trim()) { note.textContent = 'Write what you want first (above).'; wordsBox.focus(); return; }
        let p;
        try { p = await post('/api/deck/hints/prompt', { file, wish: words, skip: index }); } catch (e) { p = { error: e.message }; }
        if (!p || !p.ok) { toast((p && p.error) || 'Could not make the prompt.', 'bad', 9000); return; }
        if (await copy(p.prompt)) note.textContent = 'Copied. Paste it into your chatbot, then paste its answer below.';
        else { $('[data-answer]').value = p.prompt; note.textContent = 'Your browser did not let us copy: the prompt is in the box below. Copy it from there, then replace it with the answer.'; }
      };
      $('[data-read]').onclick = async () => {
        const out = $('[data-out]'), text = $('[data-answer]').value;
        if (!text.trim()) { out.innerHTML = '<p class="small">Paste the chatbot’s answer first.</p>'; return; }
        let res;
        try { res = await post('/api/deck/hints', { file, groups: [{ words, text }], save: false }); } catch (e) { res = { error: e.message }; }
        const g = res && res.ok && res.groups && res.groups[0];
        if (!g) { out.innerHTML = `<p class="small">${esc((res && res.error) || 'Could not read the answer.')}</p>`; return; }
        const got = stateOf(g.hints), n = [...got.cards.values()].filter(l => l.length).length;
        if (!got.plan && !n) { out.innerHTML = `<div class="problem soft">${icon('warn', 'sm')}<span>Nothing in it could be used.${g.problems.length ? ' ' + esc(g.problems.join(' ')) : ''}</span></div>`; return; }
        out.innerHTML = `<p><b>Understood:</b> ${got.plan ? `the deck is ${esc(got.plan)}` : 'no plan'}${n ? `, rules for ${n} card${n === 1 ? '' : 's'}` : ''}.</p>
          <ul class="small">${[...got.cards].map(([c, l]) => `<li>${esc(c)}: ${esc(l.join(', '))}</li>`).join('')}</ul>
          ${g.problems.length ? `<div class="problem soft" style="margin-top:8px">${icon('warn', 'sm')}<span>Left out: ${esc(g.problems.join(' '))}</span></div>` : ''}
          <div class="dh-row" style="margin-top:8px"><button type="button" class="btn sm primary" data-use>Use these rules</button><span class="small dim">They replace this hint’s rules below; nothing is saved until you press ${saveLabel}.</span></div>`;
        out.querySelector('[data-use]').onclick = () => {
          state.plan = got.plan;
          state.cards = got.cards;
          plan.value = state.plan;
          draw();
          out.innerHTML = '<p class="small">Done: the rules below came from the chatbot’s answer.</p>';
        };
      };
    },
  });
  if (!r || !r.value) return false;
  const text = hintsText(state);
  if (!text) { toast('A hint needs at least one rule: what the deck is about, or a card rule.', 'bad', 9000); return false; }
  const groups = (data.groups || []).map(g => ({ words: g.words, text: g.text }));
  if (index >= 0) groups[index] = { words, text }; else groups.push({ words, text });
  return saveAll(file, groups, index >= 0 ? `Saved hint ${index + 1}.` : 'Added the hint.');
}

async function copy(text) {
  try { await navigator.clipboard.writeText(text); return true; } catch { /* plain http or an older engine: a hidden text box */ }
  try {
    const t = document.createElement('textarea');
    t.value = text; t.style.position = 'fixed'; t.style.opacity = '0';
    document.body.appendChild(t); t.select();
    const ok = document.execCommand('copy');
    t.remove();
    return ok;
  } catch { return false; }
}
