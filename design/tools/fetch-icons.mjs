// Fetches Material Symbols Rounded (Apache-2.0) from google/material-design-icons and writes
// them as one inline SVG sprite of <symbol>s into ../sketches/index.html and ../sketches/next.html, between
// <!-- icons:start --> and <!-- icons:end -->. Inline, because <use href="file.svg#id"> is
// blocked for file:// pages in Chromium, and the sketches must work offline from disk.
//   node fetch-icons.mjs
// Downloads are cached in .cache/icons/ (git-ignored data; this script only parses them).
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const cacheDir = join(here, '.cache/icons');
const pages = ['index.html', 'next.html'].map((p) => join(here, '../sketches', p));
const BASE = 'https://raw.githubusercontent.com/google/material-design-icons/master/symbols/web';

// name -> also fetch the FILL=1 variant (symbol id i-<name>-fill)
const ICONS = {
  // chrome & actions
  add: 0, close: 0, check: 0, check_circle: 1, more_vert: 0, more_horiz: 0, search: 0, settings: 1,
  tune: 0, edit: 0, delete: 0, undo: 0, redo: 0, content_copy: 0, share: 0, send: 1, keyboard: 0,
  mic: 1, stop: 1, arrow_back: 0, arrow_forward: 0, chevron_left: 0, chevron_right: 0, expand_more: 0,
  expand_less: 0, drag_indicator: 0, drag_handle: 0, open_in_new: 0, arrow_outward: 0, filter_list: 0,
  grid_view: 0, view_agenda: 0, push_pin: 1, label: 0, info: 0, help: 0, lock: 0, verified: 1,
  shield: 0, report: 0, upload_file: 0, file_open: 0, download: 0, sync: 0, update: 0, history: 0,
  schedule: 0, today: 0, calendar_month: 0, event: 0, event_upcoming: 0, event_repeat: 0, repeat: 0,
  snooze: 0, notifications: 1, notification_add: 0, alarm: 1, alarm_add: 0, timer: 1, bedtime: 1,
  light_mode: 0, dark_mode: 0, contrast: 0, palette: 1, text_fields: 0, interests: 0,
  density_medium: 0, density_small: 0, animation: 0, wallpaper: 0, colorize: 0, format_size: 0,
  // content
  sticky_note_2: 1, checklist: 0, format_list_bulleted: 0, playlist_add: 0, shopping_cart: 1,
  local_laundry_service: 0, home: 1, work: 0, directions_car: 1, navigation: 1, near_me: 0,
  location_on: 1, pin_drop: 0, map: 0, call: 1, sms: 0, chat: 1, forum: 0, person: 1, contacts: 0,
  group: 0, cake: 0, candle: 1, wb_twilight: 0, nights_stay: 0, bolt: 1, auto_awesome: 1,
  extension: 1, widgets: 0, apps: 0, package_2: 0, inventory_2: 0, category: 0, calculate: 0,
  battery_5_bar: 1, battery_full: 1, hard_drive: 0, smartphone: 0, do_not_disturb_on: 1, wifi: 1,
  signal_cellular_4_bar: 1, bluetooth: 0, volume_up: 0, flashlight_on: 0, headphones: 0,
  battery_charging_full: 0, music_note: 0, play_arrow: 1, pause: 1, receipt_long: 0, restaurant: 0,
  cooking: 0, egg: 0, lightbulb: 1, key: 0, door_front: 0, medication: 0, directions_walk: 0,
  pets: 0, storefront: 0, mail: 0, public: 0, language: 0, reply: 0, attach_file: 0, mood: 0,
  photo_camera: 0, videocam: 0, graphic_eq: 0, record_voice_over: 0, contact_phone: 0, touch_app: 0,
  swipe_up: 0, gesture: 0, cloud_off: 0, privacy_tip: 0, verified_user: 0, waving_hand: 0,
  radio_button_unchecked: 0, radio_button_checked: 0, check_box: 1, check_box_outline_blank: 0,
  edit_note: 0, savings: 0, electric_bolt: 0, school: 0, local_parking: 0, screenshot_region: 0,
  document_scanner: 0, content_paste: 0, text_snippet: 0, star: 1, flag: 1, rule: 0,
  account_tree: 0, auto_mode: 0, memory: 0, psychology: 0, folder_open: 0, description: 0,
  water_drop: 0, local_pharmacy: 0, shopping_basket: 0, notes: 0, sort: 0, remove: 0,
  add_circle: 0, keyboard_voice: 0, power_settings_new: 0, flight: 0, brightness_medium: 0,
  wifi_off: 0, translate: 0, calendar_add_on: 0, alarm_on: 0, sunny: 0, routine: 0, magic_button: 0,
  hourglass_top: 0, task_alt: 0, done_all: 0, person_add: 0, phone_iphone: 0, stylus_note: 0,
  format_quote: 0, emoji_objects: 0, family_home: 0, grocery: 0, nutrition: 0, bakery_dining: 0,
  dentistry: 0, child_care: 0, timer_10: 0, play_circle: 0, select_window: 0, ink_selection: 0,
  arrow_selector_tool: 0, near_me_disabled: 0, keyboard_arrow_left: 0, keyboard_arrow_right: 0,
  // next.html: calendar, transit, skills, settings
  backup: 0, celebration: 0, dashboard_customize: 0, directions_bus: 0, event_available: 0,
  library_music: 0, person_search: 0, route: 0, tram: 0, vibration: 0,
};

// Directional icons that flip in RTL (docs/design/README.md §1; Material bidirectionality).
// Clocks, media, search, check marks, numbers and the Hebrew question mark do NOT flip.
const AUTO_MIRROR = [
  'arrow_back', 'arrow_forward', 'chevron_left', 'chevron_right', 'keyboard_arrow_left',
  'keyboard_arrow_right', 'send', 'undo', 'redo', 'reply', 'arrow_outward', 'open_in_new',
  'checklist', 'format_list_bulleted', 'playlist_add', 'label', 'notes', 'sort', 'rule',
  'edit_note', 'directions_walk', 'near_me', 'navigation',
];

const PATH_OK = /^[MmLlHhVvCcSsQqTtAaZz0-9.,\-\s]+$/;

async function getSvg(name, fill) {
  const file = `${name}${fill ? '_fill1' : ''}_24px.svg`;
  const cached = join(cacheDir, file);
  if (existsSync(cached)) return readFile(cached, 'utf8');
  const res = await fetch(`${BASE}/${name}/materialsymbolsrounded/${file}`);
  if (!res.ok) return null;
  const text = await res.text();
  await writeFile(cached, text);
  return text;
}

function parseSvg(svg) {
  // Current files use viewBox "0 -960 960 960"; a few older ones are plain 24x24.
  let viewBox;
  if (/viewBox="0 -960 960 960"/.test(svg)) viewBox = '0 -960 960 960';
  else if (!/viewBox=/.test(svg) && /height="24"/.test(svg) && /width="24"/.test(svg)) viewBox = '0 0 24 24';
  else throw new Error('unexpected viewBox');
  const ds = [...svg.matchAll(/<path[^>]*\sd="([^"]+)"/g)].map((m) => m[1]);
  if (!ds.length) throw new Error('no path');
  for (const d of ds) if (!PATH_OK.test(d)) throw new Error('unexpected path data');
  return { viewBox, ds };
}

await mkdir(cacheDir, { recursive: true });
const symbols = [];
const missing = [];
for (const [name, withFill] of Object.entries(ICONS)) {
  for (const fill of withFill ? [false, true] : [false]) {
    const svg = await getSvg(name, fill);
    if (!svg) {
      missing.push(name + (fill ? ' (fill)' : ''));
      continue;
    }
    const id = `i-${name}${fill ? '-fill' : ''}`;
    const { viewBox, ds } = parseSvg(svg);
    const paths = ds.map((d) => `<path d="${d}"/>`).join('');
    symbols.push(`<symbol id="${id}" viewBox="${viewBox}">${paths}</symbol>`);
  }
}

const sprite =
  `<svg id="icon-sprite" xmlns="http://www.w3.org/2000/svg" aria-hidden="true" ` +
  `style="position:absolute;width:0;height:0;overflow:hidden" data-automirror="${AUTO_MIRROR.join(' ')}">\n` +
  `<!-- Material Symbols Rounded, Copyright Google LLC, Apache License 2.0. Generated by design/tools/fetch-icons.mjs -->\n` +
  symbols.join('\n') +
  '\n</svg>';

const start = '<!-- icons:start -->';
const end = '<!-- icons:end -->';
for (const path of pages) {
  const html = await readFile(path, 'utf8');
  const a = html.indexOf(start);
  const b = html.indexOf(end);
  if (a < 0 || b < a) throw new Error(`icon markers not found in ${path}`);
  await writeFile(path, html.slice(0, a + start.length) + '\n' + sprite + '\n' + html.slice(b));
}
console.log(`${symbols.length} symbols written (${(sprite.length / 1024).toFixed(1)} KB)`);
if (missing.length) console.log('missing (skipped):', missing.join(', '));
