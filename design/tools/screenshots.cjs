#!/usr/bin/env node
/*
 * Screenshots of every sketch frame, per theme, plus a rendered-contrast audit.
 *
 *   node screenshots.cjs                      # default theme set → ../screenshots/<theme>/<frame>.png
 *   node screenshots.cjs --themes=calm-light  # some themes only
 *   node screenshots.cjs --only=home,list     # some frames only
 *   node screenshots.cjs --themes=small-phone # both pages on a small phone with large text, at its own pixels
 *   node screenshots.cjs --audit              # rendered-text contrast audit, every preset × mode
 *                                             # (11 combinations: OLED is dark-only), both pages, no images
 *   node screenshots.cjs --keep               # also keep the raw renders in ../screenshots/_tmp (git-ignored)
 *   node screenshots.cjs --raw                # write unquantized PNGs (no palette compression; large)
 *
 * Rendering is deterministic (the theme engine seeds its quantizer), so re-running rewrites only the PNGs of
 * frames that really changed; the others come out byte-identical.
 *
 * Needs Playwright (require('playwright'); installed globally here) and sharp (devDependency) for
 * palette PNGs (libimagequant), which keeps the whole set within the size budget.
 */
'use strict';
const path = require('path');
const fs = require('fs');
const { pathToFileURL } = require('url');
const { chromium } = require('playwright');
const sharp = require('sharp');

const ROOT = path.resolve(__dirname, '..');
const PAGES = Object.fromEntries(['index', 'next'].map((p) => [p, pathToFileURL(path.join(ROOT, 'sketches', `${p}.html`)).href]));
const OUT = path.join(ROOT, 'screenshots');
const TMP = path.join(OUT, '_tmp');

const PHONES = [
  'home', 'home-long', 'home-fab', 'home-result',
  'overlay-idle', 'overlay-listening', 'overlay-result', 'overlay-confirm', 'overlay-disambig',
  'notes', 'list', 'reminders', 'automations', 'automation-editor', 'skills', 'appearance', 'onboarding',
];
const WIDGETS = ['widgets-1', 'widgets-2', 'widgets-3', 'widget-styles'];
const ALL = [...PHONES, ...WIDGETS];
// next.html: the screens planned for 0.5
const NEXT = [
  'cal-month', 'cal-add', 'zmanim', 'home-next', 'action-edit', 'auto-when', 'auto-then', 'auto-end', 'notif', 'stopwatch',
  'transit-line', 'transit-stop', 'transit-trip', 'skills-store', 'skill-detail', 'settings', 'settings-voice',
  'widgets-cal', 'widgets-act',
];
const THEMES = {
  'dynamic-light': { q: 'preset=dynamic&mode=light', frames: ALL },
  'dynamic-dark': { q: 'preset=dynamic&mode=dark', frames: ALL.filter((f) => f !== 'home-long') },
  'expressive-light': { q: 'preset=expressive&mode=light', frames: ALL.filter((f) => f !== 'home-long') },
  'calm-light': { q: 'preset=calm&mode=light', frames: ALL.filter((f) => f !== 'home-long') },
  'high-contrast-dark': { q: 'preset=highContrast&mode=dark', frames: ALL.filter((f) => f !== 'home-long') },
  // 349×621dp with a font scale of 1.31, only the screen, at 480×854 px: the size every sketch has to work at.
  // What continues below the fold of a planned screen is in <frame>-2.png.
  'small-phone': {
    q: 'preset=dynamic&mode=light&phone=small', scale: 1.375, screen: true,
    frames: ALL.filter((f) => f !== 'home-long' && f !== 'widget-styles'), next: NEXT,
  },
};
const AUDIT = [];
for (const p of ['dynamic', 'expressive', 'calm', 'classic', 'highContrast', 'oled']) {
  for (const m of ['light', 'dark']) if (!(p === 'oled' && m === 'light')) AUDIT.push([`${p}-${m}`, `preset=${p}&mode=${m}`]);
}

const args = Object.fromEntries(process.argv.slice(2).map((a) => {
  const [k, v] = a.replace(/^--/, '').split('=');
  return [k, v === undefined ? true : v];
}));

/* Runs in the page: every visible text run in the frames vs. the background painted behind it. */
function auditInPage() {
  const cv = document.createElement('canvas');
  cv.width = cv.height = 1;
  const cx = cv.getContext('2d', { willReadFrequently: true });
  const rgba = (css) => {
    cx.clearRect(0, 0, 1, 1);
    cx.fillStyle = '#000';
    cx.fillStyle = css;
    cx.fillRect(0, 0, 1, 1);
    const d = cx.getImageData(0, 0, 1, 1).data;
    return [d[0], d[1], d[2], d[3] / 255];
  };
  const lin = (c) => { c /= 255; return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); };
  const lum = ([r, g, b]) => 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
  const ratio = (a, b) => { const x = lum(a), y = lum(b); return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05); };
  const over = (top, bot) => [0, 1, 2].map((i) => top[i] * top[3] + bot[i] * (1 - top[3]));
  const fails = [];
  let checked = 0, skippedImage = 0;
  const roots = document.querySelectorAll('.device .screen, .device .launcher, .style-pane');
  const seen = new Set();
  for (const r of roots) {
    const walker = document.createTreeWalker(r, NodeFilter.SHOW_TEXT);
    let n;
    while ((n = walker.nextNode())) {
      const el = n.parentElement;
      if (!n.textContent.trim() || seen.has(el)) continue;
      seen.add(el);
      const rect = el.getBoundingClientRect();
      if (!rect.width || !rect.height) continue;
      const cs = getComputedStyle(el);
      if (cs.visibility === 'hidden') continue;
      // cumulative opacity; skip what is hidden or intentionally de-emphasized (disabled 38%)
      let op = 1, hiddenByClip = false;
      for (let a = el; a && a !== r.parentElement; a = a.parentElement) {
        const s = getComputedStyle(a);
        op *= Number(s.opacity);
        if (s.display === 'none') { op = 0; break; }
        if (a !== el && (s.overflow === 'hidden' || s.overflow === 'clip')) {
          const ar = a.getBoundingClientRect();
          if (rect.bottom <= ar.top || rect.top >= ar.bottom || rect.right <= ar.left || rect.left >= ar.right) hiddenByClip = true;
        }
        if (a.hasAttribute('inert') && a.classList.contains('screen')) break;
      }
      if (op < 0.5 || hiddenByClip) continue;
      // the element must be what is painted at its center (skips content under scrims and sheets)
      const cxp = rect.left + Math.min(rect.width / 2, 12), cyp = rect.top + rect.height / 2;
      const hit = document.elementFromPoint(cxp, cyp);
      if (hit && hit !== el && !el.contains(hit) && !hit.contains(el)) {
        const hs = getComputedStyle(hit);
        if (!hit.closest('.scrim, .ov-scrim') && rgba(hs.backgroundColor)[3] === 0 && hs.backgroundImage === 'none') { /* transparent overlay */ } else continue;
      }
      // background: composite ancestors' background colors; stop at an image
      const layers = [];
      let image = false;
      for (let a = el; a; a = a.parentElement) {
        const s = getComputedStyle(a);
        if (a.tagName === 'M-SHAPE') {
          // MaterialShapes paint their fill with an SVG path, not a CSS background
          const path = a.querySelector(':scope > svg path');
          const c = path ? rgba(getComputedStyle(path).fill) : [0, 0, 0, 0];
          if (c[3] > 0) { layers.push(c); if (c[3] >= 1) break; }
        }
        if (s.backgroundImage !== 'none' && !/^linear-gradient\(rgba?\(0, 0, 0, 0\)/.test(s.backgroundImage)) { image = true; break; }
        const c = rgba(s.backgroundColor);
        if (c[3] > 0) layers.push(c);
        if (c[3] >= 1) break;
      }
      if (image) { skippedImage++; continue; }
      let bg = [255, 255, 255];
      for (let i = layers.length - 1; i >= 0; i--) bg = over(layers[i], bg);
      const fc = rgba(cs.color);
      const fg = over([fc[0], fc[1], fc[2], fc[3] * Math.min(1, op)], bg);
      const size = parseFloat(cs.fontSize), weight = Number(cs.fontWeight);
      const large = size >= 24 || (size >= 18.66 && weight >= 700);
      const need = large ? 3 : 4.5;
      const cr = ratio(fg, bg);
      checked++;
      if (cr < need - 0.005) {
        const frame = el.closest('[data-shot]');
        fails.push({
          frame: frame ? frame.getAttribute('data-shot') : '?',
          text: n.textContent.trim().slice(0, 28),
          ratio: Math.round(cr * 100) / 100, need, size,
          fg: cs.color, bg: 'rgb(' + bg.map(Math.round).join(',') + ')',
          cls: (el.className && el.className.baseVal === undefined ? el.className : el.tagName).toString().slice(0, 40),
        });
      }
    }
  }
  return { checked, skippedImage, fails };
}

async function open(browser, q, which = 'index', scale = 2) {
  const page = await browser.newPage({ viewport: { width: 1760, height: 1100 }, deviceScaleFactor: scale });
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.goto(`${PAGES[which]}?${q}&shot=1`);
  await page.waitForFunction(() => window.__ready === true, null, { timeout: 20000 });
  await page.evaluate(() => document.fonts.ready);
  await page.waitForTimeout(250);
  return { page, errors };
}

/** The frame scrolled to its end, when at least 40px of it are below the fold; false when it all fits. */
async function shootRest(page, frame, file) {
  const fig = page.locator(`figure[data-shot="${frame}"]`);
  const scrolled = await fig.evaluate((f) => {
    const c = f.querySelector('.screen > .scroll, .ans .mid');
    if (!c || f.querySelector('.psheet') || c.scrollHeight < c.clientHeight + 40) return false;
    c.scrollTop = c.scrollHeight;
    return true;
  });
  if (!scrolled) return false;
  await page.waitForTimeout(60);
  await fig.locator('.screen').screenshot({ path: file });
  await fig.evaluate((f) => { f.querySelector('.screen > .scroll, .ans .mid').scrollTop = 0; });
  return true;
}

async function shoot(page, frame, file, screenOnly) {
  if (frame === 'home-long') {
    await page.evaluate(() => document.querySelector('#f-home .device').classList.add('long'));
    await page.waitForTimeout(80);
    await page.locator('#f-home .device').screenshot({ path: file, omitBackground: true });
    await page.evaluate(() => document.querySelector('#f-home .device').classList.remove('long'));
    return;
  }
  const fig = page.locator(`figure[data-shot="${frame}"]`);
  const target = fig.locator(frame === 'widget-styles' ? '.style-board' : screenOnly ? '.screen, .launcher' : '.device');
  await target.scrollIntoViewIfNeeded();
  await target.screenshot({ path: file, omitBackground: frame !== 'widget-styles' });
}

async function compress(src, dst) {
  if (args.raw) { fs.copyFileSync(src, dst); return; }
  await sharp(src).png({ palette: true, quality: 90, effort: 10, colours: 256, dither: 0.4, compressionLevel: 9 }).toFile(dst);
}

(async () => {
  const browser = await chromium.launch();
  if (args.audit) {
    let total = 0;
    for (const [name, q, which] of Object.keys(PAGES).flatMap((p) => AUDIT.map((a) => [...a, p]))) {
      const { page, errors } = await open(browser, q, which);
      const res = await page.evaluate(auditInPage);
      total += res.fails.length;
      console.log(`${`${which} ${name}`.padEnd(26)} checked ${res.checked} text runs, over images ${res.skippedImage}, failures ${res.fails.length}${errors.length ? ' · page errors: ' + errors.join(' | ') : ''}`);
      for (const f of res.fails.slice(0, 12)) console.log(`   ${f.frame.padEnd(18)} ${f.ratio}:1 < ${f.need} · ${f.size}px · "${f.text}" · ${f.fg} on ${f.bg} · ${f.cls}`);
      await page.close();
    }
    await browser.close();
    process.exit(total ? 1 : 0);
  }
  const themes = args.themes ? String(args.themes).split(',') : Object.keys(THEMES);
  const only = args.only ? new Set(String(args.only).split(',')) : null;
  fs.mkdirSync(TMP, { recursive: true });
  let bytes = 0, count = 0;
  for (const t of themes) {
    const conf = THEMES[t];
    if (!conf) throw new Error('unknown theme ' + t);
    const dir = path.join(OUT, t);
    fs.mkdirSync(dir, { recursive: true });
    for (const [which, frames] of [['index', conf.frames], ['next', conf.next || []]]) {
      if (!frames.some((f) => !only || only.has(f))) continue;
      const { page, errors } = await open(browser, conf.q, which, conf.scale);
      for (const f of frames) {
        if (only && !only.has(f)) continue;
        const save = async (name, render) => {
          const raw = path.join(TMP, `${t}--${name}.png`);
          const dst = path.join(dir, `${name}.png`);
          if (await render(raw) === false) return;
          await compress(raw, dst);
          const sz = fs.statSync(dst).size;
          bytes += sz; count++;
          console.log(`${t}/${name}.png  ${(sz / 1024).toFixed(0)} KB`);
        };
        await save(f, (raw) => shoot(page, f, raw, conf.screen));
        if (which === 'next') await save(`${f}-2`, (raw) => shootRest(page, f, raw));
      }
      if (errors.length) console.log('page errors:', errors.join(' | '));
      await page.close();
    }
  }
  await browser.close();
  if (!args.raw && !args.keep) fs.rmSync(TMP, { recursive: true, force: true });
  console.log(`${count} files, ${(bytes / 1024 / 1024).toFixed(2)} MB`);
})().catch((e) => { console.error(e); process.exit(1); });
