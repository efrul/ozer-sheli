// Theme engine for the Ozer Sheli HTML sketches.
// Bundled with @material/material-color-utilities (Apache-2.0) by ../build.mjs into
// ../../sketches/assets/theme-engine.js (global `OzerTheme`), and into
// ../.cache/theme-engine.node.mjs for the Node scripts (contrast check, screenshots).
//
// Everything here is pure data + math so the same code drives the browser gallery and the
// automated contrast audit. Mirrors the planned Kotlin `StylePreset` objects (docs/design/README.md §7).

import {
  Hct,
  argbFromHex,
  hexFromArgb,
  argbFromRgb,
  SchemeTonalSpot,
  SchemeVibrant,
  SchemeExpressive,
  SchemeNeutral,
  SchemeFidelity,
  SchemeMonochrome,
  TonalPalette,
  Blend,
  sourceColorFromImageBytes,
} from '@material/material-color-utilities';

/** Scheme variants by name (material-color-utilities Variant). */
const VARIANT_CLASSES = {
  TONAL_SPOT: SchemeTonalSpot,
  VIBRANT: SchemeVibrant,
  EXPRESSIVE: SchemeExpressive,
  NEUTRAL: SchemeNeutral,
  FIDELITY: SchemeFidelity,
  MONOCHROME: SchemeMonochrome,
};

export const VARIANTS = [
  { id: 'TONAL_SPOT', label: 'Tonal spot' },
  { id: 'VIBRANT', label: 'Vibrant' },
  { id: 'EXPRESSIVE', label: 'Expressive' },
  { id: 'NEUTRAL', label: 'Neutral' },
  { id: 'FIDELITY', label: 'Fidelity' },
  { id: 'MONOCHROME', label: 'Monochrome' },
];

/** All 49 M3 color roles we expose as CSS custom properties (--md-<kebab-role>). */
export const ROLES = [
  'primary', 'onPrimary', 'primaryContainer', 'onPrimaryContainer', 'inversePrimary',
  'primaryFixed', 'primaryFixedDim', 'onPrimaryFixed', 'onPrimaryFixedVariant',
  'secondary', 'onSecondary', 'secondaryContainer', 'onSecondaryContainer',
  'secondaryFixed', 'secondaryFixedDim', 'onSecondaryFixed', 'onSecondaryFixedVariant',
  'tertiary', 'onTertiary', 'tertiaryContainer', 'onTertiaryContainer',
  'tertiaryFixed', 'tertiaryFixedDim', 'onTertiaryFixed', 'onTertiaryFixedVariant',
  'error', 'onError', 'errorContainer', 'onErrorContainer',
  'background', 'onBackground',
  'surface', 'onSurface', 'surfaceVariant', 'onSurfaceVariant', 'surfaceTint',
  'surfaceDim', 'surfaceBright',
  'surfaceContainerLowest', 'surfaceContainerLow', 'surfaceContainer',
  'surfaceContainerHigh', 'surfaceContainerHighest',
  'inverseSurface', 'inverseOnSurface',
  'outline', 'outlineVariant', 'shadow', 'scrim',
];

/** 12 ready-made seed colors (docs/design/README.md §7: "12 מוכנים או בוחר"). */
export const SEEDS = [
  { id: 'blue', label: 'כחול', hex: '#2F6FDE' },
  { id: 'sky', label: 'תכלת', hex: '#1694B8' },
  { id: 'teal', label: 'טורקיז', hex: '#138D80' },
  { id: 'green', label: 'ירוק', hex: '#3C8C3F' },
  { id: 'olive', label: 'זית', hex: '#7C8B2E' },
  { id: 'mustard', label: 'חרדל', hex: '#C49A1A' },
  { id: 'orange', label: 'כתום', hex: '#E0782A' },
  { id: 'red', label: 'אדום', hex: '#D9443A' },
  { id: 'pink', label: 'ורוד', hex: '#D6457E' },
  { id: 'purple', label: 'סגול', hex: '#8E4FC9' },
  { id: 'indigo', label: 'אינדיגו', hex: '#4F5BD5' },
  { id: 'stone', label: 'אבן', hex: '#8D7B68' },
];

/**
 * Style presets as data (docs/design/README.md §7). `source: 'wallpaper'` means the seed is
 * extracted from the current wallpaper with the real quantizer + scorer (dynamic color).
 */
export const PRESETS = {
  dynamic: {
    label: 'דינמי', source: 'wallpaper', variant: 'TONAL_SPOT', contrast: 0,
    font: 'heebo', shape: 'rounded', density: 0, motion: 'expressive', oled: false,
  },
  expressive: {
    label: 'אקספרסיבי', source: 'wallpaper', variant: 'EXPRESSIVE', contrast: 0,
    font: 'rubik', shape: 'expressive', density: 0, motion: 'expressive', oled: false,
  },
  calm: {
    label: 'רגוע', source: 'seed', seed: '#7D8F84', variant: 'NEUTRAL', contrast: 0,
    font: 'assistant', shape: 'soft', density: 1, motion: 'standard', oled: false,
  },
  classic: {
    label: 'קלאסי', source: 'seed', seed: '#1E5BC6', variant: 'FIDELITY', contrast: 0,
    font: 'heebo', shape: 'sharp', density: -1, motion: 'standard', oled: false,
  },
  highContrast: {
    label: 'ניגודיות גבוהה', source: 'wallpaper', variant: 'TONAL_SPOT', contrast: 1,
    font: 'heebo', minWeight: 500, shape: 'rounded', density: 1, motion: 'reduced', oled: false,
  },
  oled: {
    label: 'לילה (OLED)', source: 'wallpaper', variant: 'NEUTRAL', contrast: 0,
    font: 'heebo', shape: 'rounded', density: 0, motion: 'standard', oled: true, mode: 'dark',
  },
};

/** Note tints: 3 role containers + 8 fixed hues harmonized to the seed + 1 neutral = 12. */
const NOTE_FIXED_HUES = [
  { id: 'red', label: 'אדום', hex: '#E46962' },
  { id: 'orange', label: 'כתום', hex: '#F29A4A' },
  { id: 'yellow', label: 'צהוב', hex: '#E9C24A' },
  { id: 'green', label: 'ירוק', hex: '#62AE6E' },
  { id: 'teal', label: 'טורקיז', hex: '#3CB0A2' },
  { id: 'blue', label: 'כחול', hex: '#4D8FE0' },
  { id: 'purple', label: 'סגול', hex: '#9A6FD6' },
  { id: 'pink', label: 'ורוד', hex: '#E06BA6' },
];

/** Max chroma of note tints per variant, so notes follow the style's colorfulness. */
const NOTE_CHROMA = {
  TONAL_SPOT: 36, VIBRANT: 48, EXPRESSIVE: 40, NEUTRAL: 14, FIDELITY: 40, MONOCHROME: 0,
};

const toHex = (argb) => hexFromArgb(argb >>> 0).toUpperCase();

/** Relative luminance (WCAG) of an ARGB int or #hex. */
export function luminance(c) {
  const argb = typeof c === 'string' ? argbFromHex(c) : c;
  const ch = [(argb >> 16) & 255, (argb >> 8) & 255, argb & 255].map((v) => {
    const s = v / 255;
    return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
}

/** WCAG contrast ratio of two colors (#hex or ARGB). */
export function contrastRatio(a, b) {
  const la = luminance(a);
  const lb = luminance(b);
  const [hi, lo] = la > lb ? [la, lb] : [lb, la];
  return (hi + 0.05) / (lo + 0.05);
}

/** mulberry32: a small seeded PRNG. */
function seededRandom(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Seed color from RGBA pixels (canvas ImageData.data) via QuantizerCelebi + Score. The TypeScript QuantizerWsmeans draws its initial cluster assignment from
 * Math.random, so the same wallpaper can give a different seed on every page load (and, near a hue boundary of
 * the 2025 rules, a visibly different scheme). The Java version used on Android seeds its Random with 0x42688;
 * do the same here so a wallpaper always gives one seed.
 */
export function seedFromPixels(rgba) {
  const random = Math.random;
  Math.random = seededRandom(0x42688);
  try {
    return toHex(sourceColorFromImageBytes(rgba));
  } finally {
    Math.random = random;
  }
}

function buildScheme({ seed, variant, dark, contrast, spec }) {
  const Cls = VARIANT_CLASSES[variant] || SchemeTonalSpot;
  return new Cls(Hct.fromInt(argbFromHex(seed)), !!dark, Number(contrast) || 0, spec || '2025');
}

/**
 * Compute a complete theme.
 * @param {{seed:string, variant:string, dark:boolean, contrast:number, spec?:'2021'|'2025', oled?:boolean}} p
 * @returns {{roles:Object<string,string>, extra:Object<string,string>, notes:Array, meta:Object}}
 */
export function computeTheme(p) {
  const s = buildScheme(p);
  const roles = {};
  for (const r of ROLES) roles[r] = toHex(s[r]);

  // OLED night: true-black surfaces with slightly lifted containers (docs/design/README.md §7).
  if (p.oled && p.dark) {
    const n = s.neutralPalette;
    roles.background = '#000000';
    roles.surface = '#000000';
    roles.surfaceDim = '#000000';
    roles.surfaceContainerLowest = '#000000';
    roles.surfaceContainerLow = toHex(n.tone(4));
    roles.surfaceContainer = toHex(n.tone(7));
    roles.surfaceContainerHigh = toHex(n.tone(11));
    roles.surfaceContainerHighest = toHex(n.tone(15));
    roles.surfaceBright = toHex(n.tone(19));
  }

  // Glance `widgetBackground`: secondaryContainer, tone +5 when light, -10 when dark
  // (androidx glance-material3 Material3Themes.kt, adjustColorToneForWidgetBackground).
  const sc = Hct.fromInt(argbFromHex(roles.secondaryContainer));
  const wbTone = Math.min(100, Math.max(0, sc.tone + (sc.tone > 50 ? 5 : -10)));
  const widgetBackground = toHex(Hct.from(sc.hue, sc.chroma, wbTone).toInt());
  // Foregrounds for that background. At standard contrast Glance's onSurface reads fine; at
  // medium/high contrast the containers invert (dark container in light mode), so fall back to
  // onSecondaryContainer, the role the background was derived from.
  const pickOn = (...cands) => cands.find((c) => contrastRatio(c, widgetBackground) >= 4.5) ||
    cands.reduce((a, c) => (contrastRatio(c, widgetBackground) > contrastRatio(a, widgetBackground) ? c : a));
  const onWidgetBackground = pickOn(roles.onSurface, roles.onSecondaryContainer);
  const onWidgetBackgroundVariant = pickOn(roles.onSurfaceVariant, onWidgetBackground);
  const accentOk = contrastRatio(roles.primary, widgetBackground) >= 3;
  const widgetAccent = accentOk ? roles.primary : onWidgetBackground;
  const onWidgetAccent = accentOk ? roles.onPrimary : widgetBackground;

  // Listening edge glow (an effect color, not an M3 role): primary & tertiary hues at a
  // luminous mid tone with a chroma floor, so it reads as light in both modes.
  const mono = p.variant === 'MONOCHROME';
  const pH = Hct.fromInt(argbFromHex(roles.primary));
  const tH = Hct.fromInt(argbFromHex(roles.tertiary));
  const glowA = toHex(Hct.from(pH.hue, mono ? 0 : Math.max(pH.chroma, 48), p.dark ? 72 : 62).toInt());
  const glowB = toHex(Hct.from(tH.hue, mono ? 0 : Math.max(tH.chroma, 48), p.dark ? 76 : 68).toInt());

  // Note tints (12). Text tone is pushed until it clears 4.5:1 (7:1 at high contrast).
  const hiC = (Number(p.contrast) || 0) >= 0.5;
  const minRatio = hiC ? 7 : 4.5;
  // Theme-tied notes come from the scheme's own palettes at the same tones as the fixed hues,
  // so the grid stays even in dark mode (the 2025 spec lifts some dark containers to tone ~85).
  const bgTone = p.dark ? (p.oled ? 22 : 28) : 90;
  const tint = (palette) => {
    const bg = palette.tone(bgTone);
    let fgTone = p.dark ? 90 : 20;
    while (contrastRatio(palette.tone(fgTone), bg) < minRatio && fgTone > 0 && fgTone < 100) {
      fgTone += p.dark ? 2 : -2;
    }
    return { bg: toHex(bg), fg: toHex(palette.tone(fgTone)) };
  };
  const notes = [
    { id: 'primary', label: 'ראשי', ...tint(s.primaryPalette) },
    { id: 'secondary', label: 'משני', ...tint(s.secondaryPalette) },
    { id: 'tertiary', label: 'שלישוני', ...tint(s.tertiaryPalette) },
  ];
  const maxChroma = NOTE_CHROMA[p.variant] ?? 36;
  const sourceArgb = argbFromHex(p.seed);
  for (const h of NOTE_FIXED_HUES) {
    const harmonized = Blend.harmonize(argbFromHex(h.hex), sourceArgb);
    const hct = Hct.fromInt(harmonized);
    const pal = TonalPalette.fromHueAndChroma(hct.hue, Math.min(hct.chroma, maxChroma));
    const bg = pal.tone(bgTone);
    let fgTone = p.dark ? 90 : 20;
    while (contrastRatio(pal.tone(fgTone), bg) < minRatio && fgTone > 0 && fgTone < 100) {
      fgTone += p.dark ? 2 : -2;
    }
    notes.push({ id: h.id, label: h.label, bg: toHex(bg), fg: toHex(pal.tone(fgTone)) });
  }
  notes.push({ id: 'neutral', label: 'אפור', bg: roles.surfaceContainerHighest, fg: roles.onSurface });

  return {
    roles,
    extra: { widgetBackground, onWidgetBackground, onWidgetBackgroundVariant, widgetAccent, onWidgetAccent, glowA, glowB },
    notes,
    meta: {
      seed: p.seed.toUpperCase(),
      variant: p.variant,
      dark: !!p.dark,
      contrast: Number(p.contrast) || 0,
      spec: s.specVersion,
      sourceHue: Math.round(Hct.fromInt(sourceArgb).hue),
    },
  };
}

/** camelCase role -> CSS custom property name. */
export function cssVarName(role) {
  return '--md-' + role.replace(/[A-Z]/g, (m) => '-' + m.toLowerCase());
}

/** Theme -> flat map of CSS custom properties. */
/** Hex color from HCT coordinates (used by the contrast sweep). */
export function hexFromHct(hue, chroma, tone) {
  return toHex(Hct.from(hue, chroma, tone).toInt());
}

export function themeToCssVars(theme) {
  const out = {};
  for (const [k, v] of Object.entries(theme.roles)) out[cssVarName(k)] = v;
  out['--md-widget-background'] = theme.extra.widgetBackground;
  out['--md-on-widget-background'] = theme.extra.onWidgetBackground;
  out['--md-on-widget-background-variant'] = theme.extra.onWidgetBackgroundVariant;
  out['--md-widget-accent'] = theme.extra.widgetAccent;
  out['--md-on-widget-accent'] = theme.extra.onWidgetAccent;
  out['--glow-a'] = theme.extra.glowA;
  out['--glow-b'] = theme.extra.glowB;
  theme.notes.forEach((n, i) => {
    out[`--note-${i}-bg`] = n.bg;
    out[`--note-${i}-fg`] = n.fg;
    out[`--note-${n.id}-bg`] = n.bg;
    out[`--note-${n.id}-fg`] = n.fg;
  });
  return out;
}

/**
 * Damped spring (M3 motion tokens: dampingRatio + stiffness, mass 1) sampled into a CSS
 * `linear()` easing. Returns { easing, duration } with duration in ms.
 */
export function springEasing(dampingRatio, stiffness, samples = 48) {
  const w0 = Math.sqrt(stiffness);
  const z = dampingRatio;
  const x = (t) => {
    if (z < 1) {
      const wd = w0 * Math.sqrt(1 - z * z);
      return 1 - Math.exp(-z * w0 * t) * (Math.cos(wd * t) + ((z * w0) / wd) * Math.sin(wd * t));
    }
    return 1 - Math.exp(-w0 * t) * (1 + w0 * t); // critically damped
  };
  // Settle when the envelope is under 0.1% of the distance.
  const settle = Math.min(2, Math.max(0.12, Math.log(1000) / (z * w0)));
  const pts = [];
  for (let i = 0; i <= samples; i++) {
    const t = (settle * i) / samples;
    pts.push(i === samples ? 1 : Math.round(x(t) * 10000) / 10000);
  }
  return { easing: `linear(${pts.join(', ')})`, duration: Math.round(settle * 1000) };
}

/** M3 motion schemes (docs/research/design-m3.md §1, "Motion physics"). */
export const MOTION = {
  expressive: {
    fastSpatial: [0.6, 800], defaultSpatial: [0.8, 380], slowSpatial: [0.8, 200],
    fastEffects: [1, 3800], defaultEffects: [1, 1600], slowEffects: [1, 800],
  },
  standard: {
    fastSpatial: [0.9, 1400], defaultSpatial: [0.9, 700], slowSpatial: [0.9, 300],
    fastEffects: [1, 3800], defaultEffects: [1, 1600], slowEffects: [1, 800],
  },
};

export { argbFromRgb, toHex as hexFromArgbInt };
