// "Find me a game" (common/findgame.js) with a made-up relay and a made-up clock: every way a search can go, one player or two in the same second.
export default async ({ eq, page }) => {
  const { createSearch, fits, pickTable, TIMES } = await page('common/findgame.js');
  const T = (id, more) => ({ id, name: 'Host ' + id, format: 'commander', power: 0, people: 4, free: 2, v: 1, ...more }), want = { format: 'commander', power: 0, v: 1 };
  eq('fits: format, a free seat, strength, the same rules', [T('a'), T('a', { free: 0 }), T('a', { format: 'constructed' }), T('a', { v: 2 }), T('a', { v: undefined }), T('a', { power: 2 })].map(t => fits(t, want)), [true, false, false, false, true, true]);
  eq('strength: only when both say one', [[0, 2], [2, 0], [2, 2], [1, 2]].map(([a, b]) => fits(T('a', { power: a }), { ...want, power: b })), [true, true, true, false]);
  eq('a friend first, then the table nearest to full; not who said no, also at a new table', [pickTable([T('a'), T('b', { free: 1 }), T('c', { friend: true, free: 3 })], want, []).id, pickTable([T('a'), T('b', { free: 1 })], want, []).id, pickTable([T('a'), T('b')], want, [{ id: 'x', name: 'Host a' }, { id: 'b', name: '' }])], ['c', 'b', null]);

  let clock = 0;
  /** What all apps see: the relay. */
  const world = () => ({ tables: new Map(), knocks: new Map() });
  function player(W, me, { seek = false, store } = {}) {
    const p = { me, log: [], room: null, went: '', F: null, here: true, status: 'ready', looking: false }; let n = 0;
    const view = () => ({ status: p.status, looked: p.looking, tables: p.looking ? [...W.tables.values()].filter(t => t.host !== me && t.free > 0).map(({ host, ...t }) => t) : [], knocks: [...W.knocks].filter(([, k]) => k.host === me && k.state === 'waiting').map(([who]) => ({ id: who })),
      ...(W.knocks.has(me) ? { knock: W.knocks.get(me) } : {}), ...(p.room ? { tableId: p.room.id } : {}), ...(seek ? { seek: { where: 'x', on: p.log.includes('seek') } } : {}) });
    p.look = () => { p.F = view(); };   // (the page asks every 1.5 s)
    p.s = createSearch({ view: () => p.F, now: () => clock, here: () => p.here, store, paint: () => {},
      call: async (what, b = {}) => {
        p.log.push(what === 'knock' ? 'knock ' + b.table : what === 'look' ? 'look ' + b.on : what);
        if (what === 'look') p.looking = b.on;
        if (what === 'knock') { if (p.refuse) return false; const t = [...W.tables.values()].find(x => x.id === b.table); W.knocks.set(me, { table: b.table, host: t?.host, name: t?.name, state: t ? 'waiting' : 'gone' }); }
        if (what === 'unknock') W.knocks.delete(me);
        p.look(); return true;
      },
      room: async () => p.room ? { hosting: true, seats: [{ kind: 'host' }, ...(p.guests || []).map(() => ({ kind: 'friend' })), { kind: 'open' }], door: [], free: 3, started: false } : { hosting: false },
      open: async w => { p.log.push('open'); if (p.fail) throw new Error(p.fail); if (p.slow) await p.slow; p.room = { id: `${p.rank ?? me}${++n}` }; W.tables.set(me, T(p.room.id, { host: me, name: me, auto: true, format: w.format, free: 3 })); return p.s.room = { hosting: true, seats: [], free: 3 }; },
      close: async () => { p.log.push('close'); p.room = null; W.tables.delete(me); for (const k of W.knocks.values()) if (k.host === me && k.state === 'waiting') k.state = 'gone'; },
      seated: () => { p.went = 'room'; } });
    return p;
  }
  const settle = () => new Promise(r => setTimeout(r, 0));
  async function run(ms, ...ps) { for (const end = clock + ms; clock < end;) { clock += 1500; for (const p of ps) p.look(); await Promise.all(ps.map(p => p.s.step())); await settle(); } }
  const go = async (p, post) => { p.look(); p.s.start(want, post); await settle(); await settle(); };
  const say = (W, me, state) => { W.knocks.get(me).state = state; };

  { const W = world(), p = player(W, 'Ann'); W.tables.set('Bo', T('b1', { host: 'Bo', name: 'Bo' })); await go(p); await run(3000, p);
    eq('a table is there: asks at it', [p.s.now.step, p.s.now.table.name, p.log], ['ask', 'Bo', ['look true', 'knock b1']]); say(W, 'Ann', 'in'); await run(1500, p); eq('yes: the search is over, no table of my own', [p.s.now, p.room, p.log.includes('open')], [null, null, false]); }
  { const W = world(), p = player(W, 'Ann', { seek: true }); await go(p, true); await run(1500, p); eq('none: my own opens', [p.s.now.step, W.tables.has('Ann'), p.log.includes('seek')], ['own', true, false]);
    await run(12000, p); eq('on Discord a moment later, once; the list is not asked any more', [p.log.filter(x => x === 'seek').length, p.log.at(-2)], [1, 'look false']);
    p.guests = ['Bo']; await run(1500, p); eq('somebody sits down: on to the room', [p.s.now, p.went, !!p.room], [null, 'room', true]); }
  { const W = world(), p = player(W, 'Ann', { seek: true }); await go(p, false); await run(20000, p); eq('kept off Discord', [p.s.now.step, p.log.includes('seek')], ['own', false]); await p.s.stop(); eq('Cancel closes it', [p.room, W.tables.size, p.s.now], [null, 0, null]); }
  { const W = world(), p = player(W, 'Ann'); await go(p, true); await run(20000, p); eq('a relay without Discord: nothing is asked', p.log.includes('seek'), false); }
  for (const [what, state] of [['says no', 'no'], ['is full in between', 'full'], ['closes', 'gone']]) {
    const W = world(), p = player(W, 'Ann'); W.tables.set('Bo', T('b1', { host: 'Bo', name: 'Bo', free: 1 })); W.tables.set('Cy', T('c1', { host: 'Cy', name: 'Cy' })); await go(p); await run(1500, p); say(W, 'Ann', state); await run(1500, p);
    eq(`the host ${what}: the next table`, p.log.filter(x => /^knock/.test(x)), ['knock b1', 'knock c1']); W.tables.set('Bo', T('b2', { host: 'Bo', name: 'Bo', free: 1 })); say(W, 'Ann', state); await run(1500, p);
    eq(`the host ${what}: nobody twice, then my own`, [p.log.filter(x => /^knock/.test(x)).length, p.s.now.step, p.s.now.gone.length], [2, 'own', 2]); await run(20000, p); eq('and it stays', [p.s.now.step, p.log.filter(x => /^knock|close/.test(x)).length], ['own', 2]); }
  { const W = world(), p = player(W, 'Ann'); W.tables.set('Bo', T('b1', { host: 'Bo', name: 'Bo' })); await go(p); await run(TIMES.answer - 1500, p); eq('silent: waits', p.s.now.step, 'ask'); await run(6000, p); eq('silent: asks no more there, opens mine', [p.s.now.step, W.knocks.has('Ann'), p.log.includes('unknock')], ['own', false, true]); }
  { const W = world(), p = player(W, 'Ann'); for (let i = 0; i < 9; i++) W.tables.set('H' + i, T('t' + i, { host: 'H' + i, name: 'H' + i })); await go(p); await run(TIMES.all + 60000, p); eq('many who are silent: not for ever', [p.s.now.step, p.log.filter(x => /^knock/.test(x)).length <= TIMES.tables], ['own', true]); }
  { const W = world(), p = player(W, 'Ann'); for (let i = 0; i < 3; i++) W.tables.set('H' + i, T('t' + i, { host: 'H' + i, name: 'H' + i })); await go(p); await run(1500, p); say(W, 'Ann', 'slow'); await run(1500, p); eq('asked too often: mine', p.s.now.step, 'own'); }
  { const W = world(), p = player(W, 'Ann'); W.tables.set('Bo', T('b1', { host: 'Bo', name: 'Bo' })); await go(p); await run(1500, p); await p.s.stop(); await run(9000, p); eq('Cancel while asking: the question is taken back, nothing opens', [W.knocks.has('Ann'), p.s.now, p.log.includes('open')], [false, null, false]); }
  { const W = world(), p = player(W, 'Ann'); let open; p.slow = new Promise(r => { open = r; }); await go(p); clock += 1500; p.look(); const step = p.s.step(); await settle(); eq('opening', p.s.now?.step, 'open'); await p.s.stop(); open(); await step; await settle(); await settle(); eq('Cancel while it opens: closed again', [p.s.now, p.room], [null, null]); }
  { const W = world(), p = player(W, 'Ann'); p.fail = 'The card database is still loading.'; await go(p); await run(1500, p); eq('it can not be opened: said', [p.s.now.step, p.s.now.why], ['fail', 'The card database is still loading.']); p.fail = ''; await p.s.stop(); await go(p); await run(1500, p); eq('and again', p.s.now.step, 'own'); }
  for (const st of ['old', 'elsewhere', 'error']) { const W = world(), p = player(W, 'Ann'); p.status = st; await go(p); await run(12000, p); eq('no line: ' + st, [p.s.now.step, p.s.now.status, p.log.includes('open')], ['fail', st, false]); }
  // both press the button in the same second
  for (const [ra, rb] of [['1', '2'], ['2', '1']]) {
    const W = world(), a = player(W, 'Ann', { seek: true }), b = player(W, 'Bo', { seek: true }); a.rank = ra; b.rank = rb; await Promise.all([go(a, true), go(b, true)]); eq('the same second: at first two tables', W.tables.size, 2);
    await run(6000, a, b); const [host, guest] = ra < rb ? [a, b] : [b, a]; eq('then one, and the other one asks there', [W.tables.size, host.s.now.step, guest.s.now.step, W.knocks.get(guest.me)?.host, host.log.concat(guest.log).includes('seek')], [1, 'own', 'ask', host.me, false]);
    await run(12000, a, b); say(W, guest.me, 'in'); await run(1500, a, b); eq('let in', [guest.s.now, host.log.filter(x => x === 'seek').length, guest.log.includes('seek')], [null, 1, false]); }
  { const W = world(), a = player(W, 'Ann'), b = player(W, 'Bo'); a.rank = '9'; await go(a); await run(1500, a); b.rank = '1'; await go(b); await b.s.step(); await settle(); const beat = a.s.step(); a.look(); a.s.step(); say(W, 'Bo', 'no'); a.look(); await beat; await run(20000, a, b); eq('I said no to somebody, and they open their own: I stay, and am not sent to them', [a.s.now.step, b.s.now.step, W.tables.size, W.knocks.has('Ann')], ['own', 'own', 2, false]); }
  { const W = world(), ps = ['Ann', 'Bo', 'Cy'].map((m, i) => { const p = player(W, m); p.rank = String(i + 1); return p; }); await Promise.all(ps.map(p => go(p))); await run(7500, ...ps); eq('three at once: one table', [[...W.tables.keys()], ps.map(p => p.s.now.step)], [['Ann'], ['own', 'ask', 'ask']]); }
  { const W = world(), p = player(W, 'Ann'); p.rank = 'z'; await go(p); await run(1500, p); p.here = false; W.tables.set('Bo', T('a1', { host: 'Bo', name: 'Bo', auto: true })); await run(20000, p); eq('I look at my table\'s own page: it is not closed under me', [p.s.now.step, !!p.room], ['own', true]); }
  // the page is loaded again
  const store = () => { const m = new Map(); return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, v), removeItem: k => m.delete(k) }; };
  { const W = world(), st = store(), p = player(W, 'Ann', { store: st }); W.tables.set('Bo', T('b1', { host: 'Bo', name: 'Bo' })); await go(p); await run(1500, p); const q = player(W, 'Ann', { store: st }); q.look(); q.s.resume(false); await run(1500, q); eq('loaded again: it goes on, nobody is asked twice', [q.s.now.step, q.log.filter(x => /^knock/.test(x))], ['ask', []]);
    clock += 60000; const r = player(W, 'Ann', { store: st }); r.s.resume(false); eq('a minute later: over', r.s.now, null); }
  { const W = world(), st = store(), p = player(W, 'Ann', { store: st }); await go(p); await run(20000, p); clock += 600000; const q = player(W, 'Ann', { store: st }); q.room = p.room; q.s.resume(true); await run(3000, q); eq('back at my waiting table, ten minutes later too', [q.s.now.step, q.log.includes('open')], ['own', false]); const r = player(W, 'Ann', { store: st }); r.s.resume(false); eq('it is closed by now: over', r.s.now, null); }
};
