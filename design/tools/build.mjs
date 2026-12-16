// Builds the offline color/theme bundle for the HTML sketches.
//   node build.mjs            -> ../sketches/assets/theme-engine.js (IIFE, global `OzerTheme`)
//                                 + .cache/theme-engine.node.mjs (ESM, for the Node scripts)
// Source: src/theme-engine.js + @material/material-color-utilities (Apache-2.0).
import { build } from 'esbuild';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { statSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const entry = join(here, 'src/theme-engine.js');
const browserOut = join(here, '../sketches/assets/theme-engine.js');
const nodeOut = join(here, '.cache/theme-engine.node.mjs');

const banner =
  '/* Ozer Sheli design sketches: theme engine (generated, do not edit).\n' +
  ' * Source: design/tools/src/theme-engine.js; rebuild with `npm run build` in design/tools.\n' +
  ' * Includes @material/material-color-utilities, Copyright 2021 Google LLC, Apache License 2.0. */';

await build({
  entryPoints: [entry],
  bundle: true,
  format: 'iife',
  globalName: 'OzerTheme',
  minify: true,
  target: ['chrome100', 'firefox100', 'safari15'],
  legalComments: 'none',
  banner: { js: banner },
  outfile: browserOut,
  logLevel: 'warning',
});

await build({
  entryPoints: [entry],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: ['node18'],
  outfile: nodeOut,
  logLevel: 'warning',
});

console.log(`built ${browserOut} (${(statSync(browserOut).size / 1024).toFixed(1)} KB)`);
console.log(`built ${nodeOut}`);
