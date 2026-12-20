/* =====================================================================================
   עוזר שלי · gallery runtime (classic script; works from file:// without a server).
   - State: style preset + overrides, from the URL (?preset=calm&mode=dark…) or localStorage.
   - Theme: OzerTheme (theme-engine.js = material-color-utilities) → --md-* custom properties.
   - Wallpapers are drawn on a canvas; "dynamic color" extracts the seed from their pixels.
   - Custom elements: m-icon, m-status, m-gesture, m-shape, m-check, m-switch, m-wavy.
   ===================================================================================== */
(function () {
  'use strict';
  const T = window.OzerTheme;
  const root = document.documentElement;
  const params = new URLSearchParams(location.search);
  const SHOT = params.has('shot');
  if (SHOT) root.setAttribute('data-shot', '');

  /* ---------------------------------------------------------------- state */
  const FONTS = {
    heebo: "'Heebo', 'Noto Sans Hebrew Static', system-ui, sans-serif",
    rubik: "'Rubik', 'Noto Sans Hebrew Static', system-ui, sans-serif",
    assistant: "'Assistant', 'Noto Sans Hebrew Static', system-ui, sans-serif",
    system: "'Noto Sans Hebrew Static', system-ui, sans-serif",
  };
  const WALLPAPERS = [
    { id: 'kinneret', label: 'כנרת' },
    { id: 'desert', label: 'מדבר' },
    { id: 'bloom', label: 'פריחה' },
  ];
  const BASE = {
    preset: 'dynamic', mode: 'light', wallpaper: 'kinneret', seed: '#2F6FDE', spec: '2025',
    phone: root.dataset.phone || 'regular', // a page chooses its own default on <html data-phone>
  };
  const state = Object.assign({}, BASE, presetFields('dynamic'));

  function presetFields(id) {
    const p = T.PRESETS[id];
    const f = {
      preset: id, source: p.source, variant: p.variant, contrast: p.contrast, font: p.font, shape: p.shape,
      density: p.density, motion: p.motion, oled: !!p.oled, minWeight: p.minWeight || 400,
    };
    if (p.seed) f.seed = p.seed;
    if (p.mode) f.mode = p.mode;
    return f;
  }

  function loadState() {
    let saved = null;
    if (!SHOT && ![...params.keys()].length) {
      try { saved = JSON.parse(localStorage.getItem('ozer-design-state') || 'null'); } catch (e) { saved = null; }
    }
    if (saved && T.PRESETS[saved.preset]) Object.assign(state, saved, { phone: BASE.phone });
    const pr = params.get('preset');
    if (pr && T.PRESETS[pr]) Object.assign(state, presetFields(pr));
    const map = {
      mode: (v) => (v === 'dark' ? 'dark' : 'light'),
      wall: (v) => (WALLPAPERS.some((w) => w.id === v) ? v : undefined),
      seed: (v) => (/^#?[0-9a-f]{6}$/i.test(v) ? '#' + v.replace('#', '') : undefined),
      variant: (v) => (T.VARIANTS.some((x) => x.id === v) ? v : undefined),
      contrast: (v) => (['0', '0.5', '1'].includes(v) ? Number(v) : undefined),
      spec: (v) => (['2021', '2025'].includes(v) ? v : undefined),
      font: (v) => (FONTS[v] ? v : undefined),
      shape: (v) => (['rounded', 'expressive', 'soft', 'sharp'].includes(v) ? v : undefined),
      density: (v) => (['-1', '0', '1'].includes(v) ? Number(v) : undefined),
      motion: (v) => (['expressive', 'standard', 'reduced'].includes(v) ? v : undefined),
      phone: (v) => (['regular', 'small'].includes(v) ? v : undefined),
    };
    for (const [k, fn] of Object.entries(map)) {
      if (!params.has(k)) continue;
      const v = fn(params.get(k));
      if (v === undefined) continue;
      if (k === 'wall') { state.wallpaper = v; state.source = 'wallpaper'; } else state[k] = v;
      if (k === 'seed') state.source = 'seed';
    }
  }

  function saveState() {
    if (SHOT) return;
    try { localStorage.setItem('ozer-design-state', JSON.stringify(state)); } catch (e) { /* private mode */ }
  }

  /* ---------------------------------------------------------------- wallpapers */
  const wallCache = {};
  function drawWallpaper(ctx, w, h, id) {
    const lg = (stops, x0 = 0, y0 = 0, x1 = 0, y1 = h) => {
      const g = ctx.createLinearGradient(x0, y0, x1, y1);
      stops.forEach(([o, c]) => g.addColorStop(o, c));
      return g;
    };
    const blob = (x, y, r, c0, c1) => {
      const g = ctx.createRadialGradient(x, y, 0, x, y, r);
      g.addColorStop(0, c0); g.addColorStop(1, c1);
      ctx.fillStyle = g; ctx.fillRect(0, 0, w, h);
    };
    const hill = (y0, amp, phase, color, k = 1) => {
      ctx.beginPath(); ctx.moveTo(0, h); ctx.lineTo(0, y0);
      for (let x = 0; x <= w; x += 4) {
        const t = x / w;
        ctx.lineTo(x, y0 + amp * Math.sin(t * Math.PI * 1.6 * k + phase) + amp * 0.35 * Math.sin(t * Math.PI * 4.2 + phase * 2));
      }
      ctx.lineTo(w, h); ctx.closePath(); ctx.fillStyle = color; ctx.fill();
    };
    if (id === 'desert') {
      ctx.fillStyle = lg([[0, '#F7D9AE'], [0.34, '#EDA66B'], [0.62, '#C9673E'], [1, '#7A3434']]); ctx.fillRect(0, 0, w, h);
      blob(w * 0.72, h * 0.24, w * 0.55, 'rgba(255,240,205,0.85)', 'rgba(255,240,205,0)');
      hill(h * 0.56, 26, 0.6, '#D9834F');
      hill(h * 0.66, 30, 2.1, '#B85C3B', 0.8);
      hill(h * 0.77, 24, 4.0, '#8E4235', 1.2);
      hill(h * 0.88, 20, 1.2, '#5E2C33');
    } else if (id === 'bloom') {
      ctx.fillStyle = lg([[0, '#2A1745'], [0.45, '#7B2F6F'], [0.8, '#D76A9F'], [1, '#F6C3D4']]); ctx.fillRect(0, 0, w, h);
      blob(w * 0.25, h * 0.3, w * 0.7, 'rgba(255,150,200,0.45)', 'rgba(255,150,200,0)');
      blob(w * 0.85, h * 0.62, w * 0.6, 'rgba(160,90,220,0.45)', 'rgba(160,90,220,0)');
      for (let i = 0; i < 7; i++) {
        const cx = w * (0.15 + 0.12 * i), cy = h * (0.72 + 0.04 * Math.sin(i * 1.7)), r = 30 + 10 * Math.cos(i);
        for (let k = 0; k < 5; k++) {
          const a = (k / 5) * Math.PI * 2 + i;
          ctx.beginPath(); ctx.ellipse(cx + Math.cos(a) * r * 0.6, cy + Math.sin(a) * r * 0.6, r * 0.55, r * 0.3, a, 0, Math.PI * 2);
          ctx.fillStyle = `rgba(255,${190 + i * 6},${215 - i * 4},0.33)`; ctx.fill();
        }
      }
      hill(h * 0.86, 18, 0.4, 'rgba(60,20,60,0.55)');
    } else {
      // kinneret: lake at dusk
      ctx.fillStyle = lg([[0, '#0B3245'], [0.38, '#1B6577'], [0.58, '#5FA9A6'], [0.74, '#E8C59A'], [1, '#F3DDBD']]); ctx.fillRect(0, 0, w, h);
      blob(w * 0.7, h * 0.3, w * 0.6, 'rgba(250,226,190,0.55)', 'rgba(250,226,190,0)');
      blob(w * 0.1, h * 0.12, w * 0.5, 'rgba(70,160,190,0.35)', 'rgba(70,160,190,0)');
      hill(h * 0.5, 16, 1.2, '#2E5F63', 0.7);
      hill(h * 0.6, 14, 2.6, '#1E4A52');
      ctx.fillStyle = lg([[0, '#2B7C88'], [1, '#0F4655']], 0, h * 0.64, 0, h); ctx.fillRect(0, h * 0.64, w, h * 0.36);
      ctx.globalAlpha = 0.18;
      for (let y = h * 0.67; y < h; y += 14) { ctx.fillStyle = '#CDEFF0'; ctx.fillRect(w * 0.15 + (y % 40), y, w * 0.5, 2); }
      ctx.globalAlpha = 1;
      hill(h * 0.9, 12, 0.3, '#0B3440', 1.3);
    }
  }

  function wallpaper(id) {
    if (wallCache[id]) return wallCache[id];
    const big = document.createElement('canvas');
    big.width = 360; big.height = 780;
    drawWallpaper(big.getContext('2d'), 360, 780, id);
    const small = document.createElement('canvas');
    small.width = 90; small.height = 195;
    const sctx = small.getContext('2d', { willReadFrequently: true });
    sctx.drawImage(big, 0, 0, 90, 195);
    const px = sctx.getImageData(0, 0, 90, 195).data;
    const seed = T.seedFromPixels(px);
    let lum = 0;
    for (let i = 0; i < px.length; i += 4) lum += T.luminance((px[i] << 16) | (px[i + 1] << 8) | px[i + 2]);
    lum /= px.length / 4;
    wallCache[id] = { url: big.toDataURL('image/jpeg', 0.9), seed, px, lum };
    return wallCache[id];
  }

  /* Lowest surface alpha that keeps onSurface text ≥ 4.5:1 over every wallpaper pixel. */
  function alphaFloor(px, surfaceHex, textHex) {
    const s = hexRgb(surfaceHex);
    for (let a = 0; a <= 1.0001; a += 0.02) {
      let worst = 99;
      for (let i = 0; i < px.length; i += 8) {
        const r = Math.round(a * s[0] + (1 - a) * px[i]);
        const g = Math.round(a * s[1] + (1 - a) * px[i + 1]);
        const b = Math.round(a * s[2] + (1 - a) * px[i + 2]);
        worst = Math.min(worst, T.contrastRatio((r << 16) | (g << 8) | b, textHex));
        if (worst < 4.5) break;
      }
      if (worst >= 4.5) return Math.min(1, Math.round(a * 100) / 100);
    }
    return 1;
  }
  function hexRgb(h) { const n = parseInt(h.slice(1), 16); return [(n >> 16) & 255, (n >> 8) & 255, n & 255]; }

  /* ---------------------------------------------------------------- MaterialShapes (approx.) */
  // Each shape is sampled as N polar points from the top, clockwise, so any two morph with CSS `d`.
  const SHAPES = (() => {
    const N = 144, TAU = Math.PI * 2;
    const ang = (i) => -Math.PI / 2 + (i * TAU) / N;
    const toPath = (rs) => {
      const pts = rs.map((r, i) => [r * Math.cos(ang(i)), r * Math.sin(ang(i))]);
      let x0 = Infinity, x1 = -Infinity, y0 = Infinity, y1 = -Infinity;
      for (const [x, y] of pts) { x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
      const s = 100 / Math.max(x1 - x0, y1 - y0), cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
      return 'M' + pts.map(([x, y]) => ((x - cx) * s + 50).toFixed(2) + ' ' + ((y - cy) * s + 50).toFixed(2)).join('L') + 'Z';
    };
    const polar = (f) => Array.from({ length: N }, (_, i) => f(ang(i)));
    const smooth = (rs, w) => rs.map((_, i) => {
      let s = 0;
      for (let k = -w; k <= w; k++) s += rs[(i + k + N) % N];
      return s / (2 * w + 1);
    });
    const lobes = (n, depth, p, phase = 0) =>
      polar((t) => 1 - depth * Math.pow((1 - Math.cos(n * (t + Math.PI / 2) + phase)) / 2, p));
    const sdfShape = (sdf) => polar((t) => {
      let lo = 0, hi = 1.5;
      const dx = Math.cos(t), dy = Math.sin(t);
      for (let k = 0; k < 36; k++) { const m = (lo + hi) / 2; if (sdf(m * dx, m * dy) < 0) lo = m; else hi = m; }
      return lo;
    });
    const roundBox = (hw, hh, rTop, rBot) => (x, y) => {
      const r = y < 0 ? rTop : rBot;
      const qx = Math.abs(x) - hw + r, qy = Math.abs(y) - hh + r;
      return Math.min(Math.max(qx, qy), 0) + Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) - r;
    };
    const polygon = (n, rot = 0) => polar((t) => {
      const sector = TAU / n;
      const a = (((t - rot + Math.PI / 2) % sector) + sector) % sector - sector / 2;
      return Math.cos(Math.PI / n) / Math.cos(a);
    });
    const ellipse = (a, b, phi) => polar((t) => 1 / Math.sqrt((Math.cos(t - phi) / a) ** 2 + (Math.sin(t - phi) / b) ** 2));
    return {
      circle: toPath(polar(() => 1)),
      cookie4: toPath(lobes(4, 0.2, 1.6, Math.PI)),
      cookie6: toPath(lobes(6, 0.16, 1.5)),
      cookie7: toPath(lobes(7, 0.15, 1.5)),
      cookie9: toPath(lobes(9, 0.12, 1.45)),
      cookie12: toPath(lobes(12, 0.09, 1.4)),
      sunny: toPath(lobes(8, 0.15, 0.85)),
      verysunny: toPath(lobes(8, 0.27, 0.8)),
      clover4: toPath(lobes(4, 0.42, 2.6, Math.PI)),
      clover8: toPath(lobes(8, 0.3, 2.4)),
      softburst: toPath(lobes(10, 0.2, 1.1)),
      flower: toPath(lobes(8, 0.3, 1.7)),
      arch: toPath(sdfShape(roundBox(0.5, 0.5, 0.5, 0.14))),
      pentagon: toPath(smooth(polygon(5), 7)),
      pill: toPath(sdfShape(roundBox(0.5, 0.29, 0.29, 0.29))),
      oval: toPath(ellipse(0.5, 0.34, -Math.PI / 4)),
      rsq: toPath(sdfShape(roundBox(0.5, 0.5, 0.3, 0.3))),
      sq: toPath(sdfShape(roundBox(0.5, 0.5, 0.16, 0.16))),
    };
  })();
  for (const [k, d] of Object.entries(SHAPES)) root.style.setProperty('--sh-' + k, `path("${d}")`);

  /* ---------------------------------------------------------------- theme application */
  let current = null;
  function seedNow() {
    return state.source === 'wallpaper' ? wallpaper(state.wallpaper).seed : state.seed;
  }
  function themeFor(st) {
    const seed = st.source === 'wallpaper' ? wallpaper(st.wallpaper || state.wallpaper).seed : st.seed;
    return T.computeTheme({
      seed, variant: st.variant, dark: st.mode === 'dark', contrast: st.contrast, spec: state.spec, oled: st.oled,
    });
  }
  function applyVars(el, theme) {
    const vars = T.themeToCssVars(theme);
    for (const [k, v] of Object.entries(vars)) el.style.setProperty(k, v);
  }
  function motionVars() {
    const out = {};
    const scheme = T.MOTION[state.motion === 'expressive' ? 'expressive' : 'standard'];
    const names = {
      fastSpatial: 'fast-spatial', defaultSpatial: 'default-spatial', slowSpatial: 'slow-spatial',
      fastEffects: 'fast-effects', defaultEffects: 'default-effects', slowEffects: 'slow-effects',
    };
    for (const [k, css] of Object.entries(names)) {
      if (state.motion === 'reduced') {
        out['--ease-' + css] = 'linear';
        out['--dur-' + css] = k.endsWith('Effects') ? '150ms' : '1ms';
      } else {
        const sp = T.springEasing(scheme[k][0], scheme[k][1]);
        out['--ease-' + css] = sp.easing;
        out['--dur-' + css] = sp.duration + 'ms';
      }
    }
    return out;
  }
  function apply() {
    const theme = themeFor(state);
    current = theme;
    applyVars(root, theme);
    root.dataset.mode = state.mode;
    root.dataset.shape = state.shape;
    root.dataset.font = state.font;
    root.dataset.motion = state.motion;
    root.dataset.preset = state.preset;
    root.dataset.phone = state.phone;
    root.style.setProperty('--font-ui', FONTS[state.font]);
    const hc = state.minWeight >= 500;
    root.style.setProperty('--w-400', hc ? 500 : 400);
    root.style.setProperty('--w-500', hc ? 600 : 500);
    root.style.setProperty('--w-600', hc ? 700 : 600);
    root.style.setProperty('--w-700', hc ? 800 : 700);
    root.style.setProperty('--d', state.density);
    for (const [k, v] of Object.entries(motionVars())) root.style.setProperty(k, v);
    const wall = wallpaper(state.wallpaper);
    root.style.setProperty('--wall-img', `url(${wall.url})`);
    const darkWall = wall.lum < 0.3;
    root.style.setProperty('--wall-fg', darkWall ? '#FFFFFF' : '#1A1C1E');
    root.style.setProperty('--wall-bg', darkWall ? '#000000' : '#FFFFFF');
    root.style.setProperty('--w-alpha-floor', alphaFloor(wall.px, theme.roles.surface, theme.roles.onSurface));
    syncControls();
    if (document.readyState !== 'loading') {
      renderPresetCards();
      renderTokens();
      updateAlpha();
      fitFrames();
    }
    saveState();
  }

  /* ---------------------------------------------------------------- custom elements */
  let MIRROR = new Set();
  const once = new WeakSet();
  function def(name, cls) { if (!customElements.get(name)) customElements.define(name, cls); }

  def('m-icon', class extends HTMLElement {
    connectedCallback() {
      if (this.dataset.r) return;
      const n = this.getAttribute('n');
      const id = 'i-' + n + (this.hasAttribute('f') ? '-fill' : '');
      this.innerHTML = `<svg aria-hidden="true" focusable="false"><use href="#${id}"></use></svg>`;
      if (MIRROR.has(n)) this.setAttribute('data-mirror', '');
      if (!this.hasAttribute('aria-label')) this.setAttribute('aria-hidden', 'true');
      this.dataset.r = '1';
    }
  });
  def('m-status', class extends HTMLElement {
    connectedCallback() {
      if (this.dataset.r) return;
      this.innerHTML = '<span class="sb-time">9:41</span><span class="sb-cam" aria-hidden="true"></span>' +
        '<span class="sb-icons" aria-hidden="true"><m-icon n="wifi" f></m-icon><m-icon n="signal_cellular_4_bar" f></m-icon><m-icon n="battery_5_bar" f></m-icon></span>';
      this.setAttribute('aria-hidden', 'true');
      this.dataset.r = '1';
    }
  });
  def('m-gesture', class extends HTMLElement {
    connectedCallback() { this.setAttribute('aria-hidden', 'true'); }
  });
  def('m-shape', class extends HTMLElement {
    connectedCallback() {
      if (this.dataset.r) return;
      const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      svg.setAttribute('viewBox', '0 0 100 100');
      svg.setAttribute('aria-hidden', 'true');
      svg.appendChild(document.createElementNS('http://www.w3.org/2000/svg', 'path'));
      this.prepend(svg);
      const i = this.getAttribute('i');
      if (i) {
        const ic = document.createElement('m-icon');
        ic.setAttribute('n', i);
        if (this.hasAttribute('if')) ic.setAttribute('f', '');
        this.appendChild(ic);
      }
      this.dataset.r = '1';
    }
  });
  function toggleable(el, onChange) {
    if (once.has(el)) return;
    once.add(el);
    el.tabIndex = 0;
    const flip = () => {
      el.toggleAttribute('on');
      el.setAttribute('aria-checked', el.hasAttribute('on'));
      if (onChange) onChange(el);
    };
    el.addEventListener('click', (e) => { e.stopPropagation(); flip(); });
    el.addEventListener('keydown', (e) => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); flip(); } });
  }
  def('m-check', class extends HTMLElement {
    connectedCallback() {
      if (!this.dataset.r) {
        this.innerHTML = '<span class="cb-box"><m-icon n="check"></m-icon></span>';
        this.setAttribute('role', 'checkbox');
        this.dataset.r = '1';
      }
      this.setAttribute('aria-checked', this.hasAttribute('on'));
      toggleable(this, (el) => {
        const li = el.closest('li');
        if (li) li.toggleAttribute('data-done', el.hasAttribute('on'));
      });
    }
  });
  def('m-switch', class extends HTMLElement {
    connectedCallback() {
      if (!this.dataset.r) {
        this.innerHTML = '<span class="sw-track"><span class="sw-thumb"><m-icon n="check"></m-icon></span></span>';
        this.setAttribute('role', 'switch');
        this.dataset.r = '1';
      }
      this.setAttribute('aria-checked', this.hasAttribute('on'));
      toggleable(this, (el) => {
        if (el.id === 'in-reduced') set({ motion: el.hasAttribute('on') ? 'reduced' : 'expressive' });
      });
    }
  });
  def('m-wavy', class extends HTMLElement {
    connectedCallback() {
      if (once.has(this)) return;
      once.add(this);
      this.setAttribute('role', 'progressbar');
      this.setAttribute('aria-valuemin', '0');
      this.setAttribute('aria-valuemax', '100');
      this.setAttribute('aria-valuenow', Math.round(Number(this.getAttribute('value')) * 100));
      const draw = () => {
        const w = Math.round(this.getBoundingClientRect().width / (parseFloat(getComputedStyle(document.querySelector('.device') || root).zoom) || 1)) || this.offsetWidth;
        if (!w || w === this._w) return;
        this._w = w;
        this.innerHTML = wavySvg(w, Number(this.getAttribute('value')) || 0, getComputedStyle(this).direction === 'rtl');
      };
      draw();
      if (window.ResizeObserver) new ResizeObserver(draw).observe(this);
    }
  });

  function wavySvg(w, v, rtl) {
    const H = 14, mid = 7, A = 2.6, L = 22, gap = 4, stroke = 4;
    const act = Math.max(0, Math.min(w, w * v));
    const id = 'wv' + Math.random().toString(36).slice(2, 8);
    // Active part sits at the start edge (right in RTL) and the wave flows toward the end.
    const x0 = rtl ? w - act : 0;
    let d = '';
    const from = (rtl ? x0 : -L) - 2, to = (rtl ? w + L : act) + 2;
    for (let x = from; x <= to; x += 1) d += (d ? 'L' : 'M') + x.toFixed(1) + ' ' + (mid + A * Math.sin(((x - (rtl ? w : 0)) / L) * Math.PI * 2)).toFixed(2);
    const trackFrom = rtl ? stroke / 2 : act + gap + stroke / 2;
    const trackTo = rtl ? w - act - gap - stroke / 2 : w - stroke / 2;
    const track = trackTo > trackFrom ? `<path class="wv-track" d="M${trackFrom} ${mid}H${trackTo}" stroke-width="${stroke}" stroke-linecap="round" fill="none"/>` : '';
    const stopX = rtl ? stroke / 2 : w - stroke / 2;
    return `<svg viewBox="0 0 ${w} ${H}" aria-hidden="true"><defs><clipPath id="${id}"><rect x="${rtl ? x0 - 2 : -2}" y="0" width="${act + 4}" height="${H}"/></clipPath></defs>` +
      track + `<circle class="wv-stop" cx="${stopX}" cy="${mid}" r="2"/>` +
      `<g clip-path="url(#${id})"><path class="wv-wave" style="--wl:${rtl ? -L : L}px" d="${d}" stroke="currentColor" stroke-width="${stroke}" stroke-linecap="round" fill="none"/></g></svg>`;
  }

  /* ---------------------------------------------------------------- widgets */
  const APPS = {
    clock: ['schedule', 'שעון'], calendar: ['calendar_month', 'יומן'], maps: ['map', 'מפות'], notes: ['sticky_note_2', 'פתקים'],
    settings: ['settings', 'הגדרות'], music: ['music_note', 'מוזיקה'], phone: ['call', 'טלפון'], chat: ['chat', 'הודעות'],
    browser: ['public', 'דפדפן'], camera: ['photo_camera', 'מצלמה'], assistant: [null, 'עוזר שלי'],
  };
  function appIcon(id) {
    const [icon, label] = APPS[id];
    const ic = icon
      ? `<span class="ic"><m-icon n="${icon}"></m-icon></span>`
      : `<m-shape s="cookie9" c="primary-solid" fixed><b>ע</b></m-shape>`;
    return `${ic}<span class="lbl">${label}</span>`;
  }
  const mark = '<m-shape s="cookie9" fixed class="mark" style="--sh-bg:var(--wa);--sh-fg:var(--wa-on)"><b>ע</b></m-shape>';
  const WIDGETS = {
    cmd: () => `${mark}<span class="ph">מה לעשות?</span><button class="wbtn ghost" aria-label="לכידה מהירה"><m-icon n="add"></m-icon></button><button class="wbtn" aria-label="דיבור"><m-icon n="mic" f></m-icon></button>`,
    qc1: (el) => `<m-shape s="${el.dataset.shape || 'cookie9'}" fixed role="img" aria-label="${el.dataset.icon === 'mic' ? 'דיבור' : 'פתק חדש'}"><m-icon n="${el.dataset.icon || 'add'}"></m-icon></m-shape>`,
    qc2: () => `<button class="qb acc"><m-icon n="sticky_note_2"></m-icon>פתק</button><button class="qb"><m-icon n="alarm_add"></m-icon>תזכורת</button>`,
    qc4: () => `<button class="qb acc"><m-icon n="add"></m-icon>פתק</button><button class="qb"><m-icon n="alarm_add"></m-icon>תזכורת</button><button class="qb"><m-icon n="playlist_add"></m-icon>לרשימה</button><button class="qb"><m-icon n="mic"></m-icon>דיבור</button>`,
    list2: () => `<div class="wh"><m-icon class="hic" n="shopping_cart"></m-icon><span class="ttl">קניות</span><button class="wbtn" aria-label="הוספה לקניות"><m-icon n="add"></m-icon></button></div>
      <div class="items"><button class="it"><span class="cbx"></span><span class="tx">חלב 3%</span></button><button class="it"><span class="cbx"></span><span class="tx">לחם אחיד</span></button><button class="it"><span class="cbx"></span><span class="tx">עגבניות</span></button><button class="it"><span class="cbx"></span><span class="tx">קוטג׳</span></button></div>`,
    list4: () => `<div class="wh"><m-icon class="hic" n="shopping_cart"></m-icon><span class="ttl">קניות</span><span class="sub"><span class="ltr">3/12</span> בסל</span><button class="wbtn" aria-label="הוספה לקניות"><m-icon n="add"></m-icon></button></div>
      <div class="wprog" style="--v:.25"></div>
      <div class="items"><button class="it"><span class="cbx"></span><span class="tx">חלב 3%</span></button><button class="it"><span class="cbx"></span><span class="tx">לחם אחיד פרוס</span></button><button class="it"><span class="cbx"></span><span class="tx">עגבניות</span></button><button class="it done"><span class="cbx"><m-icon n="check" class="s16"></m-icon></span><span class="tx">ביצים L</span></button></div>`,
    note2: () => `<div class="nt">קוד לשער<m-icon n="push_pin" f></m-icon></div><p>הבניין של סבתא: <span class="ltr">4512#</span>, קומה 3, דירה 7</p>`,
    note1: () => `<div class="nt">ביטוח רכב<m-icon n="alarm"></m-icon></div><p>לחדש עד <span class="ltr">31.12</span></p>`,
    note1b: () => `<div class="nt">מתנה לאבא</div><p>ספר צילום מהגליל</p>`,
    next4: () => `<div class="wh"><m-icon class="hic" n="event_upcoming"></m-icon><span class="ttl">הבא בתור</span><span class="sub" style="margin-inline-end:6px">רביעי <span class="ltr">16.12</span></span></div>
      <div class="items"><div class="it"><span class="tm">10:00</span><span class="tx">פגישה עם דנה<small>יומן · בעוד 19 דק׳</small></span></div><div class="it"><span class="tm">20:00</span><span class="tx">להוציא את הכביסה<small>תזכורת</small></span><button class="wbtn tint" aria-label="בוצע"><m-icon n="check"></m-icon></button></div><div class="it"><span class="tm">06:30</span><span class="tx">שעון מעורר<small>מחר</small></span><button class="wbtn tint" aria-label="ביטול השעון"><m-icon n="alarm_on"></m-icon></button></div></div>`,
    next1: () => `<div class="tx"><b>20:00</b><span>להוציא את הכביסה</span></div><button class="wbtn" aria-label="בוצע"><m-icon n="check"></m-icon></button>`,
    heb2: () => `<p class="hd">ו׳ בטבת</p><p class="hy">תשפ״ז · ויגש</p><p class="gd">רביעי, <span class="ltr">16.12</span></p>`,
    heb4: () => `<m-shape s="cookie9" fixed><m-icon n="calendar_month"></m-icon></m-shape><div class="mid"><b style="font-size:calc(16px * var(--fs, 1));line-height:calc(22px * var(--fs, 1))">ו׳ בטבת תשפ״ז</b><span style="font-size:calc(12px * var(--fs, 1));line-height:calc(16px * var(--fs, 1))">פרשת ויגש</span></div><div class="end"><span>חצות היום</span><b>11:35</b></div>`,
    smart: () => `<button class="sa"><m-shape s="cookie9" fixed><m-icon n="timer"></m-icon></m-shape>טיימר</button><button class="sa"><m-shape s="sunny" fixed><m-icon n="call"></m-icon></m-shape>לאמא</button><button class="sa"><m-shape s="arch" fixed><m-icon n="navigation"></m-icon></m-shape>לעבודה</button><button class="sa"><m-shape s="clover4" fixed><m-icon n="do_not_disturb_on"></m-icon></m-shape>שקט</button>`,
  };
  const WCLASS = {
    cmd: 'w-cmd', qc1: 'w-qc1', qc2: 'w-qc2', qc4: 'w-qc4', list2: 'w-list', list4: 'w-list', note2: 'w-note', note1: 'w-note', note1b: 'w-note',
    next4: 'w-next', next1: 'w-next1', heb2: 'w-heb', heb4: 'w-heb4', smart: 'w-smart',
  };
  function renderWidget(el) {
    const type = el.dataset.w;
    el.classList.add(WCLASS[type], 'ws-' + (el.dataset.style || 'system'));
    if (el.dataset.note) {
      el.style.setProperty('--nb', `var(--note-${el.dataset.note}-bg)`);
      el.style.setProperty('--nf', `var(--note-${el.dataset.note}-fg)`);
    }
    el.innerHTML = WIDGETS[type](el);
  }
  const STYLE_NAMES = { system: 'מערכת', tonal: 'טונאלי', vibrant: 'חי', trans: 'שקוף', outline: 'מתאר' };
  const STYLE_ROLES = {
    system: 'widgetBackground · onSurface', tonal: 'primaryContainer · onPrimaryContainer', vibrant: 'primary · onPrimary',
    trans: 'surface + שקיפות · onSurface', outline: 'outline · צבע לפי הטפט',
  };
  function renderStyleBoard() {
    const board = document.getElementById('style-board');
    if (!board) return;
    board.innerHTML = Object.keys(STYLE_NAMES).map((st) => `
      <div class="style-col">
        <div class="style-pane"><div class="hs-grid">
          <div class="w" data-w="cmd" data-style="${st}" style="grid-column:1/span 4;grid-row:1"></div>
          <div class="w" data-w="heb2" data-style="${st}" style="grid-column:1/span 2;grid-row:2"></div>
          <div class="w" data-w="qc1" data-style="${st}" data-shape="cookie9" style="grid-column:3;grid-row:2"></div>
          <div class="w" data-w="qc1" data-style="${st}" data-shape="arch" data-icon="mic" style="grid-column:4;grid-row:2"></div>
          <div class="w" data-w="list2" data-style="${st}" style="grid-column:1/span 2;grid-row:3/span 2"></div>
          <div class="w" data-w="note2" data-style="${st}" data-note="tertiary" style="grid-column:3/span 2;grid-row:3/span 2"></div>
        </div></div>
        <div class="style-cap"><b>${STYLE_NAMES[st]}</b><span class="ltr" style="font-size:12px;color:var(--md-on-surface-variant);text-align:end">${STYLE_ROLES[st]}</span>
        ${st === 'trans' ? `<label class="alpha-ctl"><span class="vh">שקיפות</span><input type="range" id="w-alpha" min="0" max="100" step="1" value="72" aria-label="אטימות הרקע"><output id="w-alpha-out"></output></label>` : ''}
        </div>
      </div>`).join('');
    board.querySelectorAll('.w[data-w]').forEach(renderWidget);
    const r = document.getElementById('w-alpha');
    if (r) r.addEventListener('input', updateAlpha);
  }
  function updateAlpha() {
    const r = document.getElementById('w-alpha');
    const floor = Number(getComputedStyle(root).getPropertyValue('--w-alpha-floor')) || 0.6;
    const want = r ? Number(r.value) / 100 : 0.72;
    const a = Math.max(want, floor);
    root.style.setProperty('--w-alpha', a.toFixed(2));
    const out = document.getElementById('w-alpha-out');
    if (out) out.textContent = `${Math.round(a * 100)}% · סף ${Math.round(floor * 100)}%`;
  }

  /* ---------------------------------------------------------------- controls */
  function set(patch) {
    if (patch.preset) Object.assign(state, presetFields(patch.preset));
    Object.assign(state, patch);
    if (patch.mode && state.oled && patch.mode === 'light') state.oled = false;
    if (patch.preset === 'oled') state.mode = 'dark';
    apply();
  }
  function radio(group, value) {
    if (!group) return;
    group.querySelectorAll('[data-v]').forEach((b) => {
      const on = String(b.dataset.v) === String(value);
      b.setAttribute(b.getAttribute('role') === 'radio' || b.closest('[role=radiogroup]') ? 'aria-checked' : 'aria-pressed', on);
      if (b.tagName === 'BUTTON' && b.closest('[role=radiogroup]')) b.tabIndex = on ? 0 : -1;
    });
  }
  function syncControls() {
    const $ = (id) => document.getElementById(id);
    radio($('ctl-preset'), state.preset);
    radio($('ctl-mode'), state.mode);
    radio($('ctl-font'), state.font);
    radio($('ctl-shape'), state.shape);
    radio($('ctl-density'), state.density);
    radio($('ctl-contrast'), state.contrast);
    radio($('ctl-motion'), state.motion);
    radio($('ctl-phone'), state.phone);
    radio($('ctl-seed'), state.source === 'wallpaper' ? 'wall:' + state.wallpaper : 'seed:' + state.seed.toUpperCase());
    radio($('in-presets'), state.preset);
    radio($('in-source'), state.source);
    radio($('in-swatches'), state.source === 'wallpaper' ? 'wall:' + state.wallpaper : 'seed:' + state.seed.toUpperCase());
    radio($('in-mode'), state.mode);
    radio($('in-contrast'), state.contrast);
    radio($('in-fonts'), state.font);
    radio($('in-shapes'), state.shape);
    radio($('in-density'), state.density);
    const red = $('in-reduced');
    if (red) { red.toggleAttribute('on', state.motion === 'reduced'); red.setAttribute('aria-checked', state.motion === 'reduced'); }
    if ($('ctl-variant')) $('ctl-variant').value = state.variant;
    if ($('ctl-spec')) $('ctl-spec').value = state.spec;
    if ($('ctl-color')) $('ctl-color').value = seedNow().toLowerCase();
    if ($('seed-out')) $('seed-out').textContent = seedNow().toUpperCase() + (state.source === 'wallpaper' ? ' (מהטפט)' : '');
  }
  function bindGroup(id, key, parse = (v) => v) {
    const g = document.getElementById(id);
    if (!g) return;
    g.addEventListener('click', (e) => {
      const b = e.target.closest('[data-v]');
      if (!b || !g.contains(b)) return;
      const v = parse(b.dataset.v);
      if (key === 'mode' && v === 'system') return set({ mode: matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light' });
      if (key === 'swatch') {
        const [kind, val] = v.split(':');
        return kind === 'wall' ? set({ source: 'wallpaper', wallpaper: val }) : set({ source: 'seed', seed: val });
      }
      set({ [key]: v });
    });
    g.addEventListener('keydown', (e) => {
      if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(e.key)) return;
      const items = [...g.querySelectorAll('[data-v]')];
      const i = items.indexOf(document.activeElement);
      if (i < 0) return;
      e.preventDefault();
      const fwd = e.key === 'ArrowLeft' || e.key === 'ArrowDown'; // RTL: left = next
      const n = items[(i + (fwd ? 1 : -1) + items.length) % items.length];
      n.focus(); n.click();
    });
  }
  function buildControls() {
    const pg = document.getElementById('ctl-preset');
    pg.innerHTML = Object.entries(T.PRESETS).map(([id, p]) => `<button class="chip sl" role="radio" data-v="${id}">${p.label}</button>`).join('');
    const sw = document.getElementById('ctl-seed');
    const wallBtns = WALLPAPERS.map((w) => `<button class="gp-sw gp-wall" role="radio" data-v="wall:${w.id}" title="טפט: ${w.label}" aria-label="צבע מהטפט ${w.label}" style="background-image:url(${wallpaper(w.id).url})"></button>`).join('');
    const seedBtns = T.SEEDS.map((s) => `<button class="gp-sw" role="radio" data-v="seed:${s.hex.toUpperCase()}" title="${s.label}" aria-label="${s.label}" style="--c:${s.hex}"></button>`).join('');
    sw.innerHTML = wallBtns + '<span class="gp-sep" aria-hidden="true"></span>' + seedBtns;
    const vs = document.getElementById('ctl-variant');
    vs.innerHTML = T.VARIANTS.map((v) => `<option value="${v.id}">${v.label}</option>`).join('');
    vs.addEventListener('change', () => set({ variant: vs.value }));
    const spec = document.getElementById('ctl-spec');
    spec.addEventListener('change', () => set({ spec: spec.value }));
    const col = document.getElementById('ctl-color');
    col.addEventListener('input', () => set({ source: 'seed', seed: col.value.toUpperCase() }));
    const more = document.getElementById('ctl-more');
    more.addEventListener('click', () => {
      const p = document.getElementById('panel');
      p.classList.toggle('open');
      more.setAttribute('aria-expanded', p.classList.contains('open'));
    });
    // in-phone appearance screen
    const ins = document.getElementById('in-swatches');
    if (ins) {
      ins.innerHTML = WALLPAPERS.map((w) => `<button class="swatch wall" role="radio" data-v="wall:${w.id}" aria-label="טפט ${w.label}" style="background-image:url(${wallpaper(w.id).url})"></button>`).join('') +
        T.SEEDS.slice(0, 10).map((s) => `<button class="swatch" role="radio" data-v="seed:${s.hex.toUpperCase()}" aria-label="${s.label}" style="--c:${s.hex}"></button>`).join('') +
        `<label class="swatch custom" aria-label="צבע לבחירה"></label>`;
    }
    bindGroup('ctl-preset', 'preset');
    bindGroup('ctl-mode', 'mode');
    bindGroup('ctl-seed', 'swatch');
    bindGroup('ctl-font', 'font');
    bindGroup('ctl-shape', 'shape');
    bindGroup('ctl-density', 'density', Number);
    bindGroup('ctl-contrast', 'contrast', Number);
    bindGroup('ctl-motion', 'motion');
    bindGroup('ctl-phone', 'phone');
    bindGroup('in-presets', 'preset');
    bindGroup('in-source', 'source');
    bindGroup('in-swatches', 'swatch');
    bindGroup('in-mode', 'mode');
    bindGroup('in-contrast', 'contrast', Number);
    bindGroup('in-fonts', 'font');
    bindGroup('in-shapes', 'shape');
    bindGroup('in-density', 'density', Number);
    const addr = document.getElementById('in-address');
    if (addr) addr.addEventListener('click', (e) => { const b = e.target.closest('[data-v]'); if (b) radio(addr, b.dataset.v); });
  }
  function renderPresetCards() {
    const box = document.getElementById('in-presets');
    if (!box) return;
    if (!box.children.length) {
      box.innerHTML = Object.entries(T.PRESETS).map(([id, p]) => `
        <button class="preset-card sl" role="radio" data-v="${id}" data-shape="${p.shape}">
          <span class="pv" aria-hidden="true">
            <span class="pv-hi">בוקר טוב</span>
            <span class="icons"><i></i><i></i><i></i></span>
            <span class="card"><b>קניות</b><i></i></span>
            <span class="bar"><i></i></span>
          </span>
          <span class="name">${p.label}</span>
        </button>`).join('');
    }
    for (const card of box.children) {
      const p = T.PRESETS[card.dataset.v];
      const st = {
        source: p.source, seed: p.seed || state.seed, wallpaper: state.wallpaper, variant: p.variant, contrast: p.contrast,
        oled: !!p.oled, mode: p.mode || state.mode,
      };
      const pv = card.querySelector('.pv');
      applyVars(pv, themeFor(st));
      pv.style.setProperty('--font-ui', FONTS[p.font]);
      pv.style.setProperty('--w-500', p.minWeight >= 500 ? 600 : 500);
    }
    radio(box, state.preset);
  }

  /* ---------------------------------------------------------------- tokens section */
  const ROLE_PAIRS = [
    ['primary', 'onPrimary'], ['primaryContainer', 'onPrimaryContainer'], ['inversePrimary', 'inverseSurface'],
    ['primaryFixed', 'onPrimaryFixed'], ['primaryFixedDim', 'onPrimaryFixedVariant'],
    ['secondary', 'onSecondary'], ['secondaryContainer', 'onSecondaryContainer'], ['secondaryFixed', 'onSecondaryFixed'], ['secondaryFixedDim', 'onSecondaryFixedVariant'],
    ['tertiary', 'onTertiary'], ['tertiaryContainer', 'onTertiaryContainer'], ['tertiaryFixed', 'onTertiaryFixed'], ['tertiaryFixedDim', 'onTertiaryFixedVariant'],
    ['error', 'onError'], ['errorContainer', 'onErrorContainer'],
  ];
  const SURFACES = ['surfaceDim', 'surface', 'surfaceBright', 'surfaceContainerLowest', 'surfaceContainerLow', 'surfaceContainer', 'surfaceContainerHigh', 'surfaceContainerHighest'];
  function tok(name, bg, fg, ratioMin = 4.5, label) {
    const r = T.contrastRatio(bg, fg);
    return `<div class="tok" style="--bg:${bg};--fg:${fg}"><b>${label || name}</b><span>${bg}<br><span class="ratio">${r.toFixed(2)}:1</span>${r < ratioMin ? ' ⚠' : ''}</span></div>`;
  }
  function renderTokens() {
    const box = document.getElementById('tokens');
    if (!box || !current) return;
    const R = current.roles;
    const accents = ROLE_PAIRS.map(([a, b]) => tok(a, R[a], R[b], 4.5, `${a} / ${b}`)).join('');
    const surf = SURFACES.map((s) => tok(s, R[s], R.onSurface, 4.5, `${s} / onSurface`)).join('') +
      tok('surfaceVariant', R.surfaceVariant, R.onSurfaceVariant, 4.5, 'surfaceVariant / onSurfaceVariant') +
      tok('surfaceContainerHighest', R.surfaceContainerHighest, R.onSurfaceVariant, 4.5, 'containerHighest / onSurfaceVariant') +
      tok('inverseSurface', R.inverseSurface, R.inverseOnSurface, 4.5, 'inverseSurface / inverseOnSurface') +
      tok('outline', R.surface, R.outline, 3, 'outline on surface (3:1)') +
      tok('widgetBackground', current.extra.widgetBackground, R.onSurface, 4.5, 'widgetBackground / onSurface');
    const notes = current.notes.map((n) => tok(n.id, n.bg, n.fg, 4.5, `note · ${n.label}`)).join('');
    const TYPE = [
      ['displayLarge', 't-dl', '57/64 · 400'], ['displayMedium', 't-dm', '45/52 · 400'], ['displaySmall', 't-ds', '36/44 · 400'],
      ['headlineLarge', 't-hl', '32/40 · 400'], ['headlineMedium', 't-hm', '28/36 · 400'], ['headlineSmall', 't-hs', '24/32 · 400'],
      ['titleLarge', 't-tl', '22/28 · 400'], ['titleMedium', 't-tm', '16/24 · 500'], ['titleSmall', 't-ts', '14/20 · 500'],
      ['bodyLarge', 't-bl', '16/24 · 400'], ['bodyMedium', 't-bm', '14/20 · 400'], ['bodySmall', 't-bs', '12/16 · 400'],
      ['labelLarge', 't-ll', '14/20 · 500'], ['labelMedium', 't-lm', '12/16 · 500'], ['labelSmall', 't-ls', '11/16 · 500'],
    ];
    const type = TYPE.map(([n, c, m]) => `<div class="type-row"><code>${n} ${m}</code><span class="${c}" style="font-family:var(--font-ui)">כיוונתי תזכורת ל-<span class="ltr">08:00</span></span><span class="${c} em" style="font-family:var(--font-ui);margin-inline-start:auto">Emphasized</span></div>`).join('');
    const radii = [0, 4, 8, 12, 16, 20, 28, 32, 48].map((r) => `<span class="ss"><i style="border-radius:${r}px"></i><span class="ltr">${r}</span></span>`).join('') + `<span class="ss"><i style="border-radius:50%"></i>מלא</span>`;
    const shapes = ['circle', 'cookie4', 'cookie6', 'cookie7', 'cookie9', 'cookie12', 'sunny', 'verysunny', 'clover4', 'clover8', 'arch', 'softburst', 'flower', 'pentagon', 'pill', 'oval']
      .map((s) => `<span class="ss"><m-shape s="${s}" c="primary" fixed></m-shape><span class="ltr">${s}</span></span>`).join('');
    const sch = T.MOTION[state.motion === 'expressive' ? 'expressive' : 'standard'];
    const motion = Object.entries(sch).map(([k, [z, s]]) => `<tr><td class="ltr" style="text-align:start">${k}</td><td class="n">${z}</td><td class="n">${s}</td><td class="n">${T.springEasing(z, s).duration}ms</td></tr>`).join('');
    box.innerHTML = `
      <div><h3>צבעי הדגשה</h3><div class="tok-grid">${accents}</div></div>
      <div><h3>משטחים, קווים וווידג'טים</h3><div class="tok-grid">${surf}</div></div>
      <div><h3>12 גווני הפתקים</h3><div class="tok-grid">${notes}</div></div>
      <div><h3>סולם הטקסט (<span class="ltr">${{ heebo: 'Heebo', rubik: 'Rubik', assistant: 'Assistant', system: 'Noto Sans Hebrew' }[state.font]}</span>)</h3><div class="type-list">${type}</div></div>
      <div><h3>פינות וצורות</h3><div class="shape-scale">${radii}</div><div class="shape-scale" style="margin-top:16px">${shapes}</div></div>
      <div><h3>קפיצים (${state.motion === 'reduced' ? 'תנועה מופחתת: מעברי שקיפות של <span class="ltr">150ms</span>' : `<span class="ltr">MotionScheme.${state.motion === 'expressive' ? 'expressive' : 'standard'}()</span>`})</h3>
        <table class="motion-table"><thead><tr><th>טוקן</th><th>ריסון</th><th>קשיחות</th><th>זמן התייצבות</th></tr></thead><tbody>${motion}</tbody></table>
        <div class="motion-demo">
          <button class="btn tonal sl" id="motion-go">הדגמה</button>
          <div class="track" style="--ease:var(--ease-fast-spatial);--dur:var(--dur-fast-spatial)"><span class="ball"></span></div>
          <div class="track" style="--ease:var(--ease-default-spatial);--dur:var(--dur-default-spatial)"><span class="ball"></span></div>
          <div class="track" style="--ease:var(--ease-slow-spatial);--dur:var(--dur-slow-spatial)"><span class="ball"></span></div>
        </div></div>`;
    const go = document.getElementById('motion-go');
    go.addEventListener('click', () => box.querySelectorAll('.motion-demo .track').forEach((t) => t.classList.toggle('go')));
  }

  /* ---------------------------------------------------------------- home demo */
  function initHomeDemo(screen) {
    const plus = screen.querySelector('.dock .cb-plus');
    const tr = screen.querySelector('.dock .cb-transcript');
    const fin = tr.querySelector('.final');
    const part = tr.querySelector('.partial');
    const doneShape = screen.querySelector('.sheet.result m-shape');
    let timer = null;
    const setS = (s) => {
      screen.dataset.state = s;
      plus.setAttribute('aria-expanded', s === 'fab');
      plus.setAttribute('aria-label', s === 'fab' ? 'סגירת תפריט היצירה' : 'יצירה: פתק, תזכורת, רשימה, אוטומציה');
    };
    const stop = () => { clearTimeout(timer); timer = null; };
    const reduced = () => state.motion === 'reduced' || matchMedia('(prefers-reduced-motion: reduce)').matches;
    function run(kind) {
      stop();
      setS(kind);
      const words = 'תזכיר לי מחר בשמונה לקנות חלב'.split(' ');
      let i = 0;
      const tick = () => {
        if (reduced()) i = words.length;
        fin.textContent = words.slice(0, Math.max(0, i - 1)).join(' ') + (i > 1 ? ' ' : '');
        part.textContent = i > 0 ? words[i - 1] : '';
        if (i < words.length) { i++; timer = setTimeout(tick, kind === 'listening' ? 330 : 190); return; }
        timer = setTimeout(() => {
          fin.textContent = words.join(' '); part.textContent = '';
          setS('thinking');
          timer = setTimeout(() => {
            setS('result');
            doneShape.classList.remove('done-pop'); void doneShape.offsetWidth; doneShape.classList.add('done-pop');
          }, reduced() ? 0 : 650);
        }, 450);
      };
      tick();
    }
    screen.addEventListener('click', (e) => {
      const a = e.target.closest('[data-act]');
      if (!a || !screen.contains(a)) return;
      const act = a.dataset.act, s = screen.dataset.state;
      if (act === 'plus') { stop(); setS(s === 'fab' ? 'idle' : 'fab'); }
      else if (act === 'close') { stop(); setS('idle'); }
      else if (act === 'mic') { if (s === 'listening') { stop(); setS('idle'); } else run('listening'); }
      else if (act === 'type') run('typing');
    });
    screen.addEventListener('keydown', (e) => { if (e.key === 'Escape') { stop(); setS('idle'); } });
  }

  /* ---------------------------------------------------------------- layout helpers */
  function fitFrames() {
    const vw = document.documentElement.clientWidth, small = state.phone === 'small';
    // on a phone, the small screen fills the width without a frame: on the phone it was measured on, it is life-size
    const bleed = small && vw <= 430 && !SHOT;
    root.toggleAttribute('data-bleed', bleed);
    const z = bleed ? vw / 349 : Math.min(1, (vw - 32) / (small ? 369 : 380));
    root.style.setProperty('--frame-zoom', SHOT ? 1 : z.toFixed(4));
    // Android enlarges the text of web pages by the system's font size, and a sketch must not grow twice
    const probe = document.createElement('span');
    probe.style.cssText = 'position:absolute;visibility:hidden;font:100px/1 monospace';
    probe.textContent = 'x';
    document.body.append(probe);
    root.style.setProperty('--text-zoom', (probe.offsetHeight / 100 || 1).toFixed(3));
    probe.remove();
    // the five style panes stay on one row on wide screens (scaled), and stack on narrow ones
    const board = document.getElementById('style-board');
    if (board) {
      const avail = board.parentElement.clientWidth;
      const row = 5 * 296 + 4 * 16 + 2 * 20;
      const wide = avail >= 960;
      board.style.width = wide ? 'max-content' : '';
      board.style.zoom = SHOT ? 1 : (wide ? Math.min(1, avail / row) : Math.min(1, avail / (296 + 40))).toFixed(4);
    }
  }

  /* ---------------------------------------------------------------- boot */
  loadState();
  apply();

  document.addEventListener('DOMContentLoaded', () => {
    const sprite = document.getElementById('icon-sprite');
    MIRROR = new Set(((sprite && sprite.dataset.automirror) || '').split(/\s+/).filter(Boolean));
    document.querySelectorAll('m-icon[data-r]').forEach((el) => { if (MIRROR.has(el.getAttribute('n'))) el.setAttribute('data-mirror', ''); });
    // templates (underlying apps behind the overlay)
    document.querySelectorAll('[data-tpl]').forEach((el) => {
      const t = document.getElementById(el.dataset.tpl);
      if (t) el.appendChild(t.content.cloneNode(true));
    });
    // static clones of the home screen in a fixed state
    document.querySelectorAll('[data-clone]').forEach((el) => {
      const src = document.querySelector('#' + el.dataset.clone + ' .screen');
      if (!src) return;
      el.innerHTML = src.innerHTML;
      el.querySelectorAll('[id]').forEach((n) => n.removeAttribute('id'));
      el.querySelectorAll('[aria-labelledby]').forEach((n) => n.removeAttribute('aria-labelledby'));
      el.setAttribute('inert', '');
    });
    document.querySelectorAll('.launcher .w[data-w]').forEach(renderWidget);
    document.querySelectorAll('.app-ic[data-app]').forEach((el) => { el.innerHTML = appIcon(el.dataset.app); });
    document.querySelectorAll('[data-dock]').forEach((el) => {
      el.innerHTML = ['phone', 'chat', 'assistant', 'browser', 'camera'].map((a) => `<div class="app-ic">${appIcon(a)}</div>`).join('');
    });
    renderStyleBoard();
    buildControls();
    const home = document.querySelector('[data-demo="home"]');
    if (home) initHomeDemo(home);
    apply();
    fitFrames();
    addEventListener('resize', fitFrames);
    document.body.classList.remove('booting');
    document.fonts.ready.then(() => { window.__ready = true; });
  });

  /* ---------------------------------------------------------------- hooks for screenshots */
  window.__ozer = {
    state,
    set(patch) { set(patch); return document.fonts.ready.then(() => true); },
    setPreset(id, mode) { set({ preset: id }); if (mode) set({ mode }); return document.fonts.ready.then(() => true); },
    theme: () => current,
  };
})();
