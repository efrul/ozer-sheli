/* Sketches for the next versions: fills the calendar, the zmanim and the live clocks, and makes the tiles work.
   Dates, Hebrew dates and zmanim are real (Jerusalem, KosherJava 3.1.0, the same calculation as the app);
   "now" in the sketches is Wednesday 16.12.2026, 9:41. Events, transit and people are made up. */
{
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const ic = (n, f) => `<m-icon n="${n}"${f ? ' f' : ''}></m-icon>`;
  const DAYS = window.CAL.days;
  const TODAY = '2026-12-16';
  const DOW = ['ראשון', 'שני', 'שלישי', 'רביעי', 'חמישי', 'שישי', 'שבת'];
  const DL = ['א׳', 'ב׳', 'ג׳', 'ד׳', 'ה׳', 'ו׳', 'ש׳'];
  const GM = ['ינואר', 'פברואר', 'מרץ', 'אפריל', 'מאי', 'יוני', 'יולי', 'אוגוסט', 'ספטמבר', 'אוקטובר', 'נובמבר', 'דצמבר'];
  const parts = (k) => k.split('-').map(Number);

  /* ---------- month view: Gregorian or Hebrew months, both dates in every cell ---------- */
  const EVENTS = {
    '2026-12-16': [
      { all: 1, n: 'יום ההולדת העברי של סבא', s: 'כל שנה בו׳ בטבת', k: 'heb', i: 'cake' },
      { t: '10:00', e: '11:00', n: 'פגישה עם דנה', s: 'יומן המכשיר · עבודה', k: 'dev', i: 'event' },
      { t: '20:00', n: 'להוציא את הכביסה', s: 'תזכורת', k: 'rem', i: 'check' },
    ],
    '2026-12-18': [{ t: '11:30', n: 'קניות לשבת', s: 'תזכורת', k: 'rem', i: 'check' }],
    '2026-12-20': [
      { all: 1, n: 'צום עשרה בטבת', s: '05:16 עד 17:09', k: 'hol', i: 'info' },
      { t: '18:00', n: 'ארוחה אצל סבתא', s: 'היומן שלי', k: 'own', i: 'event' },
    ],
    '2026-12-22': [{ t: '16:30', e: '17:15', n: 'חוג של נועה', s: 'היומן שלי · כל שלישי', k: 'own', i: 'event' }],
    '2026-12-29': [{ t: '16:30', e: '17:15', n: 'חוג של נועה', s: 'היומן שלי · כל שלישי', k: 'own', i: 'event' }],
    '2027-01-05': [
      { t: '16:30', e: '17:15', n: 'חוג של נועה', s: 'היומן שלי · כל שלישי', k: 'own', i: 'event' },
      { t: '19:00', n: 'חתונה של רוני', s: 'היומן שלי · כ״ו בטבת', k: 'own', i: 'celebration' },
    ],
  };
  const keys = Object.keys(DAYS);
  const MONTHS = {
    greg: [['2026-12-01', '2026-12-31'], ['2027-01-01', '2027-01-31']],
    heb: [['2026-12-11', '2027-01-08'], ['2027-01-09', '2027-02-07']],
  };
  const view = { mode: 'greg', page: 0, sel: '2026-12-20' };
  const span = (a, b) => (a === b ? a : `${a}–${b}`);
  function title(mode, [a, b]) {
    const [A, B] = [DAYS[a], DAYS[b]], [ya, ma] = parts(a), [yb, mb] = parts(b);
    return mode === 'greg'
      ? [`${GM[ma - 1]} <span class="ltr">${ya}</span>`, `${span(A.m, B.m)} ${B.y}`]
      : [`${A.m} ${A.y}`, ya === yb ? `${span(GM[ma - 1], GM[mb - 1])} <span class="ltr">${ya}</span>` : `${GM[ma - 1]} <span class="ltr">${ya}</span> – ${GM[mb - 1]} <span class="ltr">${yb}</span>`];
  }
  function cells(mode, page) {
    const [a, b] = MONTHS[mode][page];
    const from = keys.indexOf(a) - DAYS[a].w, to = keys.indexOf(b) + (6 - DAYS[b].w);
    return keys.slice(from, to + 1).map((k) => ({ k, d: DAYS[k], out: k < a || k > b }));
  }
  function dayLabel(k) {
    const d = DAYS[k], [, m, n] = parts(k);
    return [`יום ${DOW[d.w]}, <span class="ltr">${n}</span> ב${GM[m - 1]}`, `${d.h} ב${d.m} ${d.y}`];
  }
  function drawCal(root) {
    const c = cells(view.mode, view.page), [t1, t2] = title(view.mode, MONTHS[view.mode][view.page]);
    $('.mt', root).innerHTML = `<span class="t-tl em">${t1}</span><span class="t-bs muted">${t2}</span>`;
    $('.cal-grid', root).innerHTML = c.map(({ k, d, out }) => {
      const g = `<span class="ltr">${parts(k)[2]}</span>`, big = view.mode === 'greg' ? g : d.h, small = view.mode === 'greg' ? d.h : g;
      const ev = (EVENTS[k] || []).slice(0, 3).map((e) => `<i class="${e.k}"></i>`).join('');
      const cls = ['day', out && 'out', d.w === 6 && 'sh', d.hol && 'hol', k === TODAY && 'today'].filter(Boolean).join(' ');
      const l = dayLabel(k).join(', ').replace(/<[^>]+>/g, '') + (d.hol ? ', ' + d.hol : '');
      return `<button class="${cls}" data-k="${k}" aria-pressed="${k === view.sel}" aria-label="${l}"><span class="a">${big}</span><span class="b">${small}</span>${ev ? `<span class="dots">${ev}</span>` : ''}</button>`;
    }).join('');
    const d = DAYS[view.sel], [g, h] = dayLabel(view.sel);
    const rows = (EVENTS[view.sel] || []).map((e) => `
      <li class="seg-i ev" data-k="${e.k}">
        <div class="when"><span class="t-tm em">${e.all ? '' : e.t}</span><span class="t-ls muted">${e.all ? 'כל היום' : e.e ? 'עד ' + `<span class="ltr">${e.e}</span>` : ''}</span></div>
        <div class="what"><span class="t-bl">${e.n}</span><span class="t-bs muted">${e.s}</span></div>
        <button class="ibtn${e.k === 'rem' ? ' outlined' : ''}" aria-label="${e.k === 'rem' ? 'סימון כבוצע' : 'פתיחה'}">${ic(e.i)}</button>
      </li>`);
    if (d.c) rows.push(`<li class="seg-i ev" data-k="heb"><div class="when"><span class="t-tm em">${d.c}</span><span class="t-ls muted">ירושלים</span></div><div class="what"><span class="t-bl">הדלקת נרות</span><span class="t-bs muted">מזמני היום</span></div><button class="ibtn" aria-label="זמני היום">${ic('candle')}</button></li>`);
    if (d.hv) rows.push(`<li class="seg-i ev" data-k="heb"><div class="when"><span class="t-tm em">${d.hv}</span><span class="t-ls muted">ירושלים</span></div><div class="what"><span class="t-bl">צאת השבת</span><span class="t-bs muted">${d.par ? 'פרשת ' + d.par : 'מזמני היום'}</span></div><button class="ibtn" aria-label="זמני היום">${ic('nights_stay')}</button></li>`);
    $('.agenda-h', root).innerHTML = `<span class="grow"><span class="t-tm em">${g}</span><span class="t-bs muted">${h}${d.hol && !(EVENTS[view.sel] || []).some((e) => e.k === 'hol') ? ' · ' + d.hol : ''}</span></span>`;
    $('.agenda', root).innerHTML = rows.length ? `<ul class="seg">${rows.join('')}</ul>` : '<p class="empty-day t-bm">אין אירועים ביום הזה</p>';
    $$('[data-cal]', root).forEach((b) => b.setAttribute('aria-checked', b.dataset.cal === view.mode));
  }
  const cal = $('#f-cal-month .screen');
  $('.cal-dow', cal).innerHTML = DL.map((x) => `<span>${x}</span>`).join('');
  cal.addEventListener('click', (e) => {
    const b = e.target.closest('[data-k].day, [data-cal], [data-step], [data-today]');
    if (!b) return;
    if (b.dataset.k) view.sel = b.dataset.k;
    if (b.dataset.cal) { view.mode = b.dataset.cal; view.page = MONTHS[view.mode].findIndex(([a, z]) => view.sel >= a && view.sel <= z); if (view.page < 0) view.page = 0; }
    if (b.dataset.step) view.page = Math.max(0, Math.min(1, view.page + Number(b.dataset.step)));
    if ('today' in b.dataset) { view.sel = TODAY; view.page = 0; }
    drawCal(cal);
  });
  drawCal(cal);

  /* ---------- zmanim of 16.12.2026 in Jerusalem: what the app answers today ---------- */
  const Z = [
    ['עלות השחר', '05:15'], ['משיכיר', '05:38'], ['זריחה', '06:33'],
    ['סוף זמן קריאת שמע', [['מג״א', '08:24'], ['גר״א', '09:03']]], ['סוף זמן תפילה', [['מג״א', '09:27'], ['גר״א', '09:53']]],
    ['חצות היום', '11:35'], ['מנחה גדולה', '12:05'], ['מנחה קטנה', '14:32'], ['פלג המנחה', '15:34'], ['שקיעה', '16:37'], ['צאת הכוכבים', '17:17'],
  ];
  const NOW = '09:41', last = (t) => (Array.isArray(t) ? t[t.length - 1][1] : t);
  const next = Z.findIndex(([, t]) => last(t) > NOW);
  const bell = new Set(['שקיעה']);
  $('.zm').innerHTML = `<li class="past only-short"><span class="n t-bm">${next} זמנים שכבר עברו</span><button class="ibtn sm" aria-label="הצגת הזמנים שעברו">${ic('expand_more')}</button></li>` + Z.map(([n, t], i) => `<li class="${i < next ? 'past only-tall' : i === next ? 'next' : ''}">
    <span class="n"><span class="t-bl">${n}</span>${bell.has(n) ? '<span class="t-bs muted">תזכורת 20 דק׳ לפני</span>' : ''}</span>
    ${Array.isArray(t) ? `<span class="two">${t.map(([o, v]) => `<span class="tm"><small>${o}</small> <span class="ltr">${v}</span></span>`).join('')}</span>` : `<span class="tm ltr">${t}</span>`}
    <button class="ibtn sm" aria-label="תזכורת ל${n}">${ic(bell.has(n) ? 'notifications' : 'notification_add', bell.has(n))}</button></li>`).join('');
  {
    // sunrise on the right, sunset on the left: the day runs right to left, like the text
    const min = (t) => { const [h, m] = t.split(':').map(Number); return h * 60 + m; };
    const f = (min(NOW) - min('06:33')) / (min('16:37') - min('06:33'));
    const P = (q) => { const a = Math.PI * q; return [150 + 140 * Math.cos(a), 88 - 78 * Math.sin(a)]; };
    const arc = (a, b) => { let d = ''; for (let i = 0; i <= 40; i++) { const [x, y] = P(a + ((b - a) * i) / 40); d += (i ? 'L' : 'M') + x.toFixed(1) + ' ' + y.toFixed(1); } return d; };
    const tick = (t) => { const [x, y] = P((min(t) - min('06:33')) / (min('16:37') - min('06:33'))); return `<circle cx="${x}" cy="${y}" r="3.5" fill="var(--md-primary-container)" stroke="currentColor" stroke-width="2"/>`; };
    const [sx, sy] = P(f);
    $('#sun').innerHTML = `<path d="${arc(f, 1)}" fill="none" stroke="currentColor" stroke-opacity=".35" stroke-width="3" stroke-dasharray="1 8" stroke-linecap="round"/>
      <path d="${arc(0, f)}" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round"/><path d="M0 88H300" stroke="currentColor" stroke-opacity=".35" stroke-width="1.5"/>
      ${['09:53', '11:35', '14:32', '15:34'].map(tick).join('')}<circle cx="${sx}" cy="${sy}" r="11" fill="var(--md-tertiary)" stroke="var(--md-primary-container)" stroke-width="3"/>`;
  }

  /* ---------- widgets ---------- */
  $$('.w-month').forEach((w) => {
    const c = cells('greg', 0);
    w.innerHTML = `<div class="wh">${'<m-icon class="hic" n="calendar_month"></m-icon>'}<span class="ttl">דצמבר · טבת תשפ״ז</span><button class="wbtn tint" aria-label="אירוע חדש">${ic('add')}</button></div>
      <div class="wg">${DL.map((x) => `<span class="dw">${x}</span>`).join('')}${c.map(({ k, d, out }) => `<span class="${[out && 'o', k === TODAY && 't', (EVENTS[k] || d.hol) && 'e'].filter(Boolean).join(' ')}">${parts(k)[2]}<small>${d.h}</small></span>`).join('')}</div>`;
  });
  $$('.w-zm').forEach((w) => {
    const L = Z.filter(([n]) => n !== 'משיכיר'), nx = L.findIndex(([, t]) => last(t) > NOW);
    const short = { 'סוף זמן קריאת שמע': 'סוף שמע', 'סוף זמן תפילה': 'סוף תפילה', 'צאת הכוכבים': 'צאת הכוכבים' };
    const half = Math.ceil(L.length / 2), cell = ([n, t], i) => `<div class="${i < nx ? 'ps' : i === nx ? 'nx' : ''}" style="grid-column:${i < half ? 1 : 2};grid-row:${(i % half) + 1}"><span>${short[n] || n}</span><b>${last(t)}</b></div>`;
    w.innerHTML = `<div class="wh"><m-icon class="hic" n="wb_twilight"></m-icon><span class="ttl">זמני היום</span><span class="sub">ירושלים · ו׳ בטבת</span></div><div class="zg">${L.map(cell).join('')}</div>`;
  });

  /* ---------- tiles that switch, open or run ---------- */
  document.addEventListener('click', (e) => {
    const b = e.target.closest('.act[data-on]');
    if (b) {
      const on = b.getAttribute('aria-pressed') !== 'true';
      b.setAttribute('aria-pressed', on);
      $('.st', b).textContent = on ? b.dataset.on : b.dataset.off;
    }
    const r = e.target.closest('[data-radio] > button');
    if (r) $$('button', r.parentElement).forEach((x) => {
      x.setAttribute('aria-checked', x === r);
      const i = $('m-icon[n^="radio"]', x);
      if (i) i.outerHTML = ic(x === r ? 'radio_button_checked' : 'radio_button_unchecked');
    });
    const c = e.target.closest('[data-pick] > .chip');
    if (c) $$('.chip', c.parentElement).forEach((x) => x.classList.toggle('sel', x === c));
  });

  /* ---------- live clocks: one tick a second, the way a notification chronometer counts ---------- */
  const still = document.documentElement.hasAttribute('data-shot');
  const t0 = Date.now(), up = 134, down = 452;
  const mmss = (s) => `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
  const tick = () => {
    const s = still ? 0 : Math.floor((Date.now() - t0) / 1000), left = Math.max(0, down - s);
    $$('[data-up]').forEach((x) => { x.textContent = mmss(up + s); });
    $$('[data-lap]').forEach((x) => { x.textContent = mmss(62 + s); });
    $$('[data-down]').forEach((x) => { x.textContent = mmss(left); });
    $$('[data-left]').forEach((x) => x.style.setProperty('--v', `${((left / 600) * 100).toFixed(1)}%`));
  };
  tick();
  if (!still) setInterval(tick, 1000);
  {
    // the ring of the stopwatch, one turn a minute. Clockwise: Material does not mirror circular progress in RTL
    const R = 124, A = 4, N = 26, pt = (q, r) => [136 + r * Math.sin(q), 136 - r * Math.cos(q)];
    let d = '';
    const end = ((up % 60) / 60) * 2 * Math.PI;
    for (let q = 0; q <= end; q += 0.02) { const [x, y] = pt(q, R + A * Math.sin(q * N)); d += (d ? 'L' : 'M') + x.toFixed(1) + ' ' + y.toFixed(1); }
    const rest = []; for (let q = end + 0.09; q < 2 * Math.PI - 0.06; q += 0.04) { const [x, y] = pt(q, R); rest.push(x.toFixed(1) + ' ' + y.toFixed(1)); }
    $('#ring').innerHTML = `<path d="M${rest.join('L')}" fill="none" stroke="var(--md-secondary-container)" stroke-width="8" stroke-linecap="round"/><path d="${d}" fill="none" stroke="var(--md-primary)" stroke-width="8" stroke-linecap="round"/>`;
  }

  /* ---------- theme: follow the viewer, until a style is picked here ---------- */
  document.addEventListener('DOMContentLoaded', () => {
    if (still || new URLSearchParams(location.search).has('mode')) return;
    const dark = () => (document.documentElement.dataset.theme ? document.documentElement.dataset.theme === 'dark' : matchMedia('(prefers-color-scheme: dark)').matches);
    const follow = () => window.__ozer.set({ mode: dark() ? 'dark' : 'light' });
    follow();
    new MutationObserver(follow).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
  });
}
