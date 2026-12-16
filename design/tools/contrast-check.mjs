#!/usr/bin/env node
/*
 * Token-level contrast check: every style preset × light/dark × 12 seed swatches + a hue sweep,
 * through the same theme engine the sketches use. Text pairs must reach 4.5:1, UI boundaries 3:1.
 *
 *   node contrast-check.mjs            # summary + failures
 *   node contrast-check.mjs --verbose  # also the weakest pair per preset/mode
 *
 * The rendered pages are audited separately (node screenshots.cjs --audit), which also covers
 * the wallpaper-derived seeds that need a canvas.
 */
import { existsSync } from 'node:fs';
import { fileURLToPath, pathToFileURL } from 'node:url';
import path from 'node:path';

const here = path.dirname(fileURLToPath(import.meta.url));
const engine = path.join(here, '.cache', 'theme-engine.node.mjs');
if (!existsSync(engine)) {
  console.error('Missing .cache/theme-engine.node.mjs. Run `npm run build` first.');
  process.exit(2);
}
const T = await import(pathToFileURL(engine).href);
const verbose = process.argv.includes('--verbose');

const TEXT = [
  ['primary', 'onPrimary'], ['primaryContainer', 'onPrimaryContainer'],
  ['secondary', 'onSecondary'], ['secondaryContainer', 'onSecondaryContainer'],
  ['tertiary', 'onTertiary'], ['tertiaryContainer', 'onTertiaryContainer'],
  ['error', 'onError'], ['errorContainer', 'onErrorContainer'],
  ['inverseSurface', 'inverseOnSurface'], ['inverseSurface', 'inversePrimary'],
  ['primaryFixed', 'onPrimaryFixed'], ['primaryFixed', 'onPrimaryFixedVariant'], ['primaryFixedDim', 'onPrimaryFixed'],
  ['secondaryFixed', 'onSecondaryFixed'], ['secondaryFixed', 'onSecondaryFixedVariant'], ['secondaryFixedDim', 'onSecondaryFixed'],
  ['tertiaryFixed', 'onTertiaryFixed'], ['tertiaryFixed', 'onTertiaryFixedVariant'], ['tertiaryFixedDim', 'onTertiaryFixed'],
  ['surfaceVariant', 'onSurfaceVariant'],
];
const SURFACES = ['surfaceDim', 'surface', 'surfaceBright', 'surfaceContainerLowest', 'surfaceContainerLow',
  'surfaceContainer', 'surfaceContainerHigh', 'surfaceContainerHighest'];
for (const s of SURFACES) {
  TEXT.push([s, 'onSurface'], [s, 'onSurfaceVariant']);
}
// primary-colored text on the surfaces it is used on (times, links, "now" items)
for (const s of ['surface', 'surfaceContainerLow', 'surfaceContainer', 'surfaceContainerHigh']) TEXT.push([s, 'primary']);
// error text (overdue) on list rows
TEXT.push(['surfaceContainer', 'error'], ['surface', 'error']);
const UI = [['surface', 'outline'], ['surfaceContainer', 'outline'], ['surfaceContainerHigh', 'outline']];

const seeds = T.SEEDS.map((s) => [s.label, s.hex]);
for (let h = 0; h < 360; h += 30) {
  for (const c of [16, 48, 90]) {
    // a sweep of synthetic seeds (hue × chroma) to stand in for arbitrary wallpapers
    seeds.push([`h${h}c${c}`, null, h, c]);
  }
}
let fails = 0, checks = 0;
const worstByCase = [];
for (const [pid, p] of Object.entries(T.PRESETS)) {
  for (const mode of ['light', 'dark']) {
    if (p.mode && p.mode !== mode) continue;
    let worst = { r: 99 };
    for (const [label, hex, h, c] of seeds) {
      const seed = hex || T.hexFromHct(h, c, 50);
      const th = T.computeTheme({ seed, variant: p.variant, dark: mode === 'dark', contrast: p.contrast, spec: '2025', oled: !!p.oled });
      const R = th.roles;
      const pairs = TEXT.map(([b, f]) => [b, f, R[b], R[f], 4.5])
        .concat(UI.map(([b, f]) => [b, f, R[b], R[f], 3]))
        .concat([
          ['widgetBackground', 'onWidgetBackground', th.extra.widgetBackground, th.extra.onWidgetBackground, 4.5],
          ['widgetBackground', 'onWidgetBackgroundVariant', th.extra.widgetBackground, th.extra.onWidgetBackgroundVariant, 4.5],
          ['widgetAccent', 'onWidgetAccent', th.extra.widgetAccent, th.extra.onWidgetAccent, 4.5],
        ])
        .concat(th.notes.map((n) => [`note-${n.id}`, 'fg', n.bg, n.fg, 4.5]));
      for (const [b, f, bg, fg, need] of pairs) {
        checks++;
        const r = T.contrastRatio(bg, fg);
        if (r < worst.r && need === 4.5) worst = { r, b, f, label };
        if (r < need - 0.005) {
          fails++;
          if (fails <= 40) console.log(`FAIL ${pid}/${mode} seed ${label}: ${b} ${bg} / ${f} ${fg} = ${r.toFixed(2)} < ${need}`);
        }
      }
    }
    worstByCase.push(`${(pid + '/' + mode).padEnd(20)} weakest text pair ${worst.r.toFixed(2)}:1 (${worst.b} / ${worst.f}, seed ${worst.label})`);
  }
}
if (verbose || !fails) console.log(worstByCase.join('\n'));
console.log(`${checks} pairs checked across ${Object.keys(T.PRESETS).length} presets × modes × ${seeds.length} seeds: ${fails ? fails + ' failures' : 'all pass'}`);
process.exit(fails ? 1 : 0);
