// Proliferate: "Find me a game" (Play with friends). Asks at an open table that fits; nobody has one, or nobody answers: my own table opens.
// Only what happens and when; views/friends.js draws it. The host of each table still says yes (docs/MULTIPLAYER.md). Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.

/** ms: for the list to come; for a host's answer; for all asking together; how long a new table of mine gives way to somebody else's. tables = how many are asked. */
export const TIMES = { list: 8000, answer: 40000, all: 120000, settle: 8000, tables: 5 };

/** want = {format, power (0 = any), v}. (Both sides see it the same way: two who search in the same moment agree on whose table stays.) */
export const fits = (t, want) => t.free > 0 && t.format === want.format && (!t.power || !want.power || t.power === want.power) && (!t.v || !want.v || t.v === want.v);
/** The table to ask at: a friend's, else the one that is nearest to full. gone = who said no or nothing in this search. */
export function pickTable(list, want, gone) {
  const l = (list || []).filter(t => fits(t, want) && !gone.some(g => g.id === t.id || g.name === t.name));
  return l.sort((a, b) => !!b.friend - !!a.friend || a.free - b.free)[0] || null;
}

/**
 * o: {view() the friends list's answer, call(what, body) -> bool (says nothing itself), room() -> the open room or {hosting: false}, open(want) -> room, close(),
 *     here() is my table not looked at in its own page, seated(room) somebody came, paint(), store?: Storage, now?()}
 */
export function createSearch(o) {
  const KEY = 'online.search', now = o.now || Date.now;
  let S = null, busy = false;
  const keep = () => { try { if (S && S.step !== 'fail') o.store?.setItem(KEY, JSON.stringify({ ...S, room: null, seen: now() })); else o.store?.removeItem(KEY); } catch { /* private mode */ } };
  const to = (step, more) => { Object.assign(S, { step, at: now(), ...more }); keep(); o.paint(); };
  const over = () => { S = null; keep(); o.paint(); };
  /** This search was stopped, or another one began, while we waited for the server. */
  const mine = s => S === s;

  async function ask(t) {
    const s = S;
    to('ask', { table: { id: t.id, name: t.name, format: t.format, people: t.people, free: t.free, power: t.power } });
    const ok = await o.call('knock', { table: t.id });
    if (mine(s) && !ok) await next(s);   // (the server doesn't let us ask right now)
  }
  /** Not this table: the next one, or my own. */
  async function next(s, enough) {
    s.gone.push({ id: s.table.id, name: s.table.name });
    if (o.view()?.knock) await o.call('unknock');
    if (mine(s)) await look(s, enough);
  }
  async function look(s, enough) {
    s.enough ||= !!enough || s.gone.length >= TIMES.tables || now() - s.began >= TIMES.all;
    const t = !s.enough && pickTable(o.view()?.tables, s.want, s.gone);
    return t ? ask(t) : own(s);
  }
  async function own(s) {
    to('open', { table: null });
    let room = null, why = '';
    try { room = await o.open(s.want); } catch (e) { why = e.message; }
    if (!mine(s)) { if (room) await o.close(); return; }
    if (room) to('own', { room, settled: false }); else to('fail', { why });
  }

  async function turn(s) {
    const F = o.view(), t = now() - s.at;
    if (s.step === 'look') {
      if (!s.heard && t < 3000) return;                                      // (what is known is still from the last time)
      if (F?.status === 'ready' && (F.looked || t > 2500)) return look(s);   // (an older app server doesn't say "looked")
      if (['old', 'elsewhere'].includes(F?.status) || t > TIMES.list) to('fail', { why: '', status: F?.status || 'error' });
    } else if (s.step === 'ask') {
      const k = F?.knock;
      if (k?.state === 'in') return over();                                  // (views/online.js goes in)
      if (k?.state === 'waiting' ? t > TIMES.answer : k || t > 3000) return next(s, k?.state === 'slow');
    } else if (s.step === 'own') {
      const room = await o.room();
      if (!mine(s) || !room) return;
      if (!room.hosting) return over();
      if (room.started || room.seats.some(x => x.kind === 'friend')) { over(); return o.seated(room); }
      const was = JSON.stringify(s.room); s.room = room;
      if (!s.settled) {
        // somebody else pressed the button in the same moment: one of the two tables stays, the one with the smaller number
        if (room.door?.length) s.enough = true;
        const other = !s.enough && o.here() && F?.tableId && pickTable(F.tables, s.want, s.gone);
        if (other && (!other.auto || other.id < F.tableId)) { await o.close(); if (mine(s)) await ask(other); return; }
        if (now() - s.at > TIMES.settle) { s.settled = true; o.call('look', { on: false }); if (s.post && F?.seek && !F.seek.on) o.call('seek', { on: true, minutes: 10, talk: false }); }
      }
      if (JSON.stringify(room) !== was) o.paint();
    }
    keep();
  }

  return {
    get now() { return S; },
    /** post = my table may be written on Discord, and I was told so. */
    start(want, post) {
      if (S && S.step !== 'fail') return;
      S = { want, post, gone: [], began: now(), step: '' };
      const s = S;
      to('look');
      o.call('look', { on: true }).then(() => { s.heard = true; this.step(); });
    },
    /** Looks what is new; asked often. */
    async step() {
      if (S?.step === 'own' && o.view()?.knocks?.length) S.enough = true;   // (somebody found mine: it stays, also when I say no at once and they open their own)
      if (!S || busy || S.step === 'fail') return;
      busy = true;
      try { await turn(S); } finally { busy = false; }
    },
    /** Cancel. Nobody is asked any more, my table is closed. */
    async stop() {
      const s = S;
      if (!s) return;
      over();
      o.call('look', { on: false });
      if (s.step === 'ask') await o.call('unknock');
      else if (s.step === 'own') await o.close();
    },
    /** On with the full page of my table. */
    leave() { if (S) over(); },
    /** The page was loaded again a moment ago, or somebody comes back to the table this search opened. */
    resume(hosting) {
      let s = null;
      try { s = JSON.parse(o.store?.getItem(KEY) || 'null'); } catch { /* nothing */ }
      if (!s || S) return;
      const fresh = now() - s.seen < 15000;
      s.heard = true;
      if (s.step === 'open') s.step = 'own';
      if (s.step === 'own' ? hosting : fresh && !hosting && ['look', 'ask'].includes(s.step)) { S = s; if (s.step !== 'own' || !s.settled) o.call('look', { on: true }); o.paint(); } else keep();
    },
  };
}
