#!/usr/bin/env python3
"""Check an Ozer Sheli skill pack (ozer-pack/1) without the `ozer` CLI.

    python3 check_pack.py skills/app.youtube            # a pack folder (pack.yaml inside)
    python3 check_pack.py path/to/pack.yaml --strict    # warnings count as errors, as in CI

Three levels:
  ERROR    what `ozer validate` rejects: schema, references between parts, permissions, fewer than 3 examples
  WARNING  what `ozer validate` warns about (fewer than 10 examples or 3 negatives, README); --strict fails on them
  hint     common authoring mistakes the validator doesn't check; they never fail the run

It does NOT run the matcher, so it can't prove that examples match and negatives don't: only `ozer test` can.

Inside the ozer-sheli repo it reads schemas/ozer-pack.schema.json, skills/categories.yaml, the other packs,
nlu-data/he/ and docs/skills-system/builtins.md; elsewhere it uses the copies in this skill's references/ (the release
zip includes the schema and categories.yaml). Needs Python 3.8+, and PyYAML (pip install pyyaml) for pack.yaml. With
jsonschema installed (pip install jsonschema) it also validates against the JSON Schema.
"""
import argparse
import glob
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
REFS = os.path.normpath(os.path.join(HERE, '..', 'references'))

PACK_KEYS = {'format', 'id', 'version', 'engine', 'name', 'description', 'summary', 'category', 'tags', 'author', 'license',
             'homepage', 'permissions', 'overrides', 'lexicon', 'lists', 'tools'}
TOOL_KEYS = {'id', 'kind', 'name', 'description', 'category', 'tags', 'params', 'returns', 'run', 'confirm', 'say',
             'requires', 'fallback', 'sentences', 'examples', 'negatives', 'phrasings', 'followups', 'rows', 'ask'}
FOLLOWUP_KEYS = {'label', 'request', 'prefill', 'if'}
ROWS_KEYS = {'each', 'title', 'detail', 'value', 'badge', 'icon', 'request'}
MAX_FOLLOWUPS = 3
MAX_SUMMARY = 80
MAX_PHRASINGS = 200
PARAM_KEYS = {'type', 'required', 'prefer', 'ask', 'suggest', 'default', 'list', 'known', 'known_only', 'as_said'}
PARAM_TYPES = {'text', 'number', 'integer', 'percent', 'duration', 'time', 'date', 'datetime', 'weekdays', 'boolean',
               'enum', 'contact', 'app', 'place', 'list', 'phone', 'url', 'expression'}
# Types whose slot takes any words: they need literal anchors and URL-encoding.
FREE_TYPES = {'text', 'contact', 'app', 'place', 'list'}
# Fields that carry spoken or display text (the bare placeholder renders the spoken text). Numeric and boolean fields
# such as .lat, .lon, .hour or .saved need no encoding.
TEXT_FIELDS = {'', '.query', '.name', '.label', '.text', '.summary'}
KINDS = {'action', 'query', 'trigger', 'condition'}
CONFIRM = {'never', 'ambiguous', 'always'}
EXTRA_TYPES = {'string', 'int', 'long', 'bool', 'double', 'stringList', 'intList'}
FILTERS = {'url', 'digits', 'intl', 'upper', 'lower', 'hm', 'date', 'relative', 'day', 'human', 'days', 'hebdate', 'default'}
ID_RE = re.compile(r'^[a-z0-9]+(\.[a-z0-9_-]+)+$')
SEMVER_RE = re.compile(r'^\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?$')
NOW_RE = re.compile(r'^\d{4}-\d\d-\d\dT\d\d:\d\d')
FILLER_WORDS = {'בבקשה', 'יאללה', 'אממ', 'תוכל', 'תוכלי', 'תוכלו', 'אפשר'}
# The kinds of names a param can be (`known`), and the types of such a param.
KNOWN_TYPES = {
    'automations': ('text',), 'contacts': ('contact', 'text'), 'stops': ('place', 'text'), 'lists': ('list', 'text'),
    'notes': ('text',), 'artists': ('text',),
    'addresses': ('place',),
}
# Permissions that builtins and well-known intents need (references/builtins.md, android-intents.md).
BUILTIN_PERMISSIONS = {'contacts.find': ('android.permission.READ_CONTACTS',),
                       'calendar.events': ('android.permission.READ_CALENDAR',),
                       'calllog.last': ('android.permission.READ_CALL_LOG',),
                       'sms.send': ('android.permission.SEND_SMS',),
                       'trigger.bluetooth': ('android.permission.BLUETOOTH_CONNECT',),
                       'trigger.wifi': ('android.permission.ACCESS_FINE_LOCATION',
                                        'android.permission.ACCESS_BACKGROUND_LOCATION'),
                       'condition.bluetooth': ('android.permission.BLUETOOTH_CONNECT',),
                       'condition.wifi': ('android.permission.ACCESS_FINE_LOCATION',
                                          'android.permission.ACCESS_BACKGROUND_LOCATION'),
                       'trigger.place': ('android.permission.ACCESS_FINE_LOCATION',
                                         'android.permission.ACCESS_BACKGROUND_LOCATION'),
                       'places.remember': ('android.permission.ACCESS_FINE_LOCATION',)}
INTENT_PERMISSIONS = {'android.intent.action.SET_ALARM': 'com.android.alarm.permission.SET_ALARM',
                      'android.intent.action.SET_TIMER': 'com.android.alarm.permission.SET_ALARM',
                      'android.intent.action.CALL': 'android.permission.CALL_PHONE'}
# Global verbs (references/sentences.md §3), used when nlu-data/he isn't around.
FALLBACK_VERBS = set('''remind set set_alarm wake call dial send write add put remove delete open close turn_on
turn_off navigate drive play stop pause show tell say search find calculate convert count cancel undo repeat check
mark create save note remember read start raise lower'''.split())


class Report:
    def __init__(self):
        self.errors, self.warnings, self.hints, self.notes = [], [], [], []

    def error(self, where, msg):
        self.errors.append(f'{where}: {msg}')

    def warn(self, where, msg):
        self.warnings.append(f'{where}: {msg}')

    def hint(self, where, msg):
        self.hints.append(f'{where}: {msg}')

    def note(self, msg):
        self.notes.append(msg)


def he(v):
    return v.get('he') if isinstance(v, dict) else v


def read_yaml(path):
    import yaml
    with open(path, encoding='utf-8') as f:
        return yaml.safe_load(f)


def load_pack(path):
    if os.path.isdir(path):
        for name in ('pack.yaml', 'pack.yml', 'pack.json'):
            if os.path.exists(os.path.join(path, name)):
                path = os.path.join(path, name)
                break
        else:
            sys.exit(f'no pack.yaml or pack.json in {path}')
    if path.endswith('.json'):
        with open(path, encoding='utf-8') as f:
            return json.load(f), path
    try:
        return read_yaml(path), path
    except ImportError:
        sys.exit('PyYAML is needed for pack.yaml: pip install pyyaml')


def find_up(start, rel):
    d = os.path.abspath(start)
    for _ in range(6):
        p = os.path.join(d, rel)
        if os.path.exists(p):
            return p
        d = os.path.dirname(d)
    return None


def safe_yaml(path):
    try:
        return read_yaml(path) or {}
    except Exception:
        return {}


def known_builtins(pack_dir):
    """Builtin ids from the repo's builtins.md, else this skill's snapshot, and the app version each came in (the
    table's last column, Since or גרסה, as MAJOR.MINOR). Returns (ids, since, source)."""
    for p in (find_up(pack_dir, 'docs/skills-system/builtins.md'), os.path.join(REFS, 'builtins.md')):
        if p and os.path.exists(p):
            ids, since = set(), {}
            with open(p, encoding='utf-8') as f:
                for line in f:
                    if line.startswith('| `'):
                        found = re.findall(r'`([a-z_]+(?:\.[a-z_]+)+)`', line.split('|')[1])
                        ids.update(found)
                        last = line.strip().strip('|').split('|')[-1].strip()
                        if re.fullmatch(r'\d+\.\d+', last):
                            since.update((b, last) for b in found)
            return ids, since, p
    return set(), {}, None


RANGE_PART_RE = re.compile(r'^(>=|<=|>|<|=)?(\d+)\.(\d+)\.(\d+)(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?$')


def lowest_release(engine):
    """The oldest app release an engine range admits, as (major, minor, patch), or None when the range doesn't read or
    admits none. Apps count as their release version, so 0.2.0-beta.1 is app 0.2.0 (as in ozer validate)."""
    text = re.sub(r'(>=|<=|>|<|=)\s+', r'\1', str(engine).strip())
    if not text:
        return None
    comps = []
    for part in ([] if text == '*' else text.split()):
        m = RANGE_PART_RE.match(part)
        if not m:
            return None
        comps.append((m.group(1) or '=', tuple(int(m.group(i)) for i in (2, 3, 4)), bool(m.group(5))))
    low = (0, 0, 0)
    for op, v, pre in comps:
        if op in ('>=', '='):
            low = max(low, v)  # a release at or above 0.2.0-beta.1 is at or above 0.2.0
        elif op == '>':
            low = max(low, v if pre else (v[0], v[1], v[2] + 1))
    for op, v, pre in comps:
        c = (low > v) - (low < v) if low != v else (1 if pre else 0)
        if not {'>=': c >= 0, '>': c > 0, '<=': c <= 0, '<': c < 0, '=': c == 0}[op]:
            return None
    return low


def known_categories(pack_dir):
    p = (find_up(pack_dir, 'skills/categories.yaml') or find_up(pack_dir, 'categories.yaml')
         or os.path.join(REFS, 'categories.yaml'))
    if not os.path.exists(p):
        return None, None
    data = safe_yaml(p)
    return {c['id'] for c in data.get('categories', []) if isinstance(c, dict) and 'id' in c}, p


def schema_errors(pack, pack_dir, r):
    """Validate against ozer-pack.schema.json when both the schema and jsonschema are available."""
    p = find_up(pack_dir, 'schemas/ozer-pack.schema.json') or os.path.join(REFS, 'ozer-pack.schema.json')
    if not os.path.exists(p):
        r.note('ozer-pack.schema.json not found, so the JSON Schema was not checked (the checks below still run)')
        return
    try:
        import jsonschema
    except ImportError:
        r.note('pip install jsonschema to also validate against ozer-pack.schema.json')
        return
    with open(p, encoding='utf-8') as f:
        schema = json.load(f)
    # Round-trip through JSON so YAML dates and the like are compared as the app sees them.
    data = json.loads(json.dumps(pack, default=str))
    validator = jsonschema.validators.validator_for(schema)(schema)
    for e in sorted(validator.iter_errors(data), key=lambda e: list(e.absolute_path)):
        where = '/'.join(str(x) for x in e.absolute_path) or '(root)'
        r.error(f'schema {where}', e.message)


def other_packs(pack_dir, pack_id):
    """Tool ids of the other packs next to this one (inside the repo's skills/). Returns (ids, found)."""
    parent = os.path.dirname(os.path.abspath(pack_dir))
    if os.path.basename(parent) != 'skills':
        return {}, False
    ids = {}
    for p in glob.glob(os.path.join(parent, '*', 'pack.yaml')):
        data = safe_yaml(p)
        if isinstance(data, dict) and data.get('id') != pack_id:
            for t in data.get('tools') or []:
                if isinstance(t, dict) and t.get('id'):
                    ids[t['id']] = data.get('id')
    return ids, True


def global_lexicon(pack_dir):
    """Verbs and rules from nlu-data/he when inside the repo, else the documented verb list."""
    base = find_up(pack_dir, 'nlu-data/he')
    verbs, rules = set(), set()
    if base:
        for p in glob.glob(os.path.join(base, '*.yaml')):
            data = safe_yaml(p)
            if isinstance(data, dict):
                if isinstance(data.get('verbs'), dict):
                    verbs.update(data['verbs'])
                if isinstance(data.get('rules'), dict):
                    rules.update(data['rules'])
    if verbs:
        return verbs, rules, base, True
    return set(FALLBACK_VERBS), rules, 'references/sentences.md', bool(rules)


def check_brackets(where, t, r):
    depth = {'(': 0, '[': 0}
    for ch in t:
        if ch in '([':
            depth[ch] += 1
        elif ch == ')':
            depth['('] -= 1
        elif ch == ']':
            depth['['] -= 1
        if depth['('] < 0 or depth['['] < 0:
            break
    if depth['('] or depth['[']:
        r.error(where, f'unbalanced brackets in "{t}"')


def unmarked(t):
    """The template without the "!" of what must be said ({param!}, <rule!>), which changes no name."""
    return re.sub(r'!([}>])', r'\1', t)


def uncounted(t):
    """The template without how many digits a number has ("{code:4-6}" is "{code}")."""
    return re.sub(r'(\{[a-zA-Z_][a-zA-Z0-9_]*):\d{1,2}(-\d{1,2})?\}', r'\1}', t)


def template_tokens(t):
    """(slot, verb, rule) of each reference; "{title:event_noun}", a text that starts with given words, is a slot and a rule."""
    t = uncounted(unmarked(t))
    found = re.findall(r'\{([a-zA-Z_][a-zA-Z0-9_]*)\}|~([a-zA-Z_][a-zA-Z0-9_]*)|<([a-zA-Z_][a-zA-Z0-9_]*)>', t)
    return found + [(slot, '', rule) for slot, rule in heads(t)]


def heads(t):
    """[(slot, rule)] of the texts that start with given words, "{title:event_noun}"."""
    return re.findall(r'\{([a-zA-Z_][a-zA-Z0-9_]*):([a-zA-Z_][a-zA-Z0-9_]*)\}', unmarked(t))


def only_name_slot(t, params):
    """A template that is one slot of names alone ("{app}", or a param with `known`): it matches only such a name."""
    m = re.fullmatch(r'\s*\{([a-zA-Z_][a-zA-Z0-9_]*)\}\s*', unmarked(t))
    param = (params.get(m.group(1)) or {}) if m else {}
    return param.get('type') == 'app' or bool(param.get('known'))


def lint_template(where, t, params, r):
    t = uncounted(unmarked(t))
    if '[ה]' in t or '[ו]' in t:
        r.hint(where, f'"{t}": drop [ה]/[ו]; the matcher strips those prefixes itself')
    fillers = set(re.findall(r'[\u0590-\u05FF]+', t)) & FILLER_WORDS
    if fillers:
        r.hint(where, f'"{t}": {", ".join(sorted(fillers))} is a filler and gets skipped in the input, so '
                      f'leave it out of templates')
    slots = re.findall(r'\{([a-zA-Z_][a-zA-Z0-9_]*)\}', t)
    free = [s for s in slots if (params.get(s) or {}).get('type') in FREE_TYPES]
    literal = re.sub(r'\{[^}]+\}', '', t).strip(' []()|')
    if free and not literal and not only_name_slot(t, params):
        r.hint(where, f'"{t}": a free slot with no literal words matches almost anything; anchor it')
    for a, b in zip(slots, slots[1:]):
        if a in free and b in free:
            between = t[t.index('{' + a + '}') + len(a) + 2:t.index('{' + b + '}')]
            if not re.sub(r'[\[\]\s]', '', between):
                r.hint(where, f'"{t}": {{{a}}} and {{{b}}} are free slots side by side; separate them with a word')


def placeholders(s):
    """{name}, {name.field}, {name|filter}, {name.field|filter:arg} in run and say templates."""
    return re.findall(r'\{([a-zA-Z_][a-zA-Z0-9_]*)((?:\.[a-zA-Z_][a-zA-Z0-9_]*)*)((?:\|[a-zA-Z]+(?::[^}|]*)?)*)\}', s)


def walk_strings(v):
    if isinstance(v, str):
        yield v
    elif isinstance(v, dict):
        for x in v.values():
            yield from walk_strings(x)
    elif isinstance(v, list):
        for x in v:
            yield from walk_strings(x)


def normalize(pack, r):
    """Report fields with the wrong shape and replace them with empty ones, so that the checks below can't crash."""
    def want(obj, key, typ, where, shape):
        v = obj.get(key)
        if v is not None and not isinstance(v, typ):
            r.error(where, f'{key} must be {shape}, not a {type(v).__name__}')
            obj[key] = typ()

    def text_map(obj, key, where):
        if isinstance(obj.get(key), str):
            r.error(where, f'{key} must be a mapping like {{ he: "…" }}, not plain text')
            obj[key] = {'he': obj[key]}

    want(pack, 'lexicon', dict, 'pack', 'a mapping like { he: { verbs: …, rules: … } }')
    want(pack, 'lists', dict, 'pack', 'a mapping from list names to items')
    want(pack, 'tools', list, 'pack', 'a list of tools')
    want(pack, 'permissions', list, 'pack', 'a list')
    want(pack, 'overrides', list, 'pack', 'a list')
    text_map(pack, 'name', 'pack')
    text_map(pack, 'description', 'pack')
    text_map(pack, 'summary', 'pack')
    lex = pack.get('lexicon') or {}
    want(lex, 'he', dict, 'lexicon', 'a mapping with verbs, rules and fillers')
    he_lex = lex.get('he') or {}
    want(he_lex, 'verbs', dict, 'lexicon.he', 'a mapping from verb names to forms')
    want(he_lex, 'rules', dict, 'lexicon.he', 'a mapping from rule names to patterns')
    want(he_lex, 'fillers', list, 'lexicon.he', 'a list')
    for t in pack.get('tools') or []:
        if not isinstance(t, dict):
            continue
        tw = f'tool {t.get("id", "?")}'
        text_map(t, 'name', tw)
        text_map(t, 'description', tw)
        text_map(t, 'say', tw)
        if isinstance(t.get('sentences'), list):
            # Keep checking the templates as if they had been written under he:.
            r.error(tw, 'sentences must be a mapping like { he: [ … ] }, not a list')
            t['sentences'] = {'he': t['sentences']}
        for key, typ, shape in (('params', dict, 'a mapping from param names to specs'),
                                ('run', dict, 'a mapping with builtin, intent or steps'),
                                ('say', dict, 'a mapping like { he: "…" }'),
                                ('sentences', dict, 'a mapping like { he: [ … ] }'),
                                ('examples', list, 'a list'), ('negatives', list, 'a list'),
                                ('phrasings', list, 'a list of requests'),
                                ('requires', dict, 'a mapping'), ('fallback', list, 'a list of tool ids'),
                                ('followups', list, 'a list of { label, request, prefill, if }')):
            want(t, key, typ, tw, shape)
        kept = []
        for i, f in enumerate(t.get('followups') or []):
            fw = f'{tw} followups[{i}]'
            if not isinstance(f, dict):
                r.error(fw, 'a follow-up must be a mapping like { label: { he: "…" } }')
                continue
            text_map(f, 'label', fw)
            text_map(f, 'request', fw)
            want(f, 'label', dict, fw, 'a mapping like { he: "…" }')
            want(f, 'request', dict, fw, 'a mapping like { he: "…" }')
            kept.append(f)
        if t.get('followups') is not None:
            t['followups'] = kept
        sentences = t.get('sentences') or {}
        want(sentences, 'he', list, f'{tw} sentences', 'a list of templates')
        bad = [x for x in sentences.get('he') or [] if not isinstance(x, str)]
        if bad:
            r.error(f'{tw} sentences', 'every template must be a string')
            sentences['he'] = [x for x in sentences['he'] if isinstance(x, str)]
        run = t.get('run') or {}
        want(run, 'intent', dict, f'{tw} run', 'a mapping with an action')
        want(run, 'steps', list, f'{tw} run', 'a list of steps')
        want(run, 'args', dict, f'{tw} run', 'a mapping')
        if isinstance(run.get('intent'), dict):
            want(run['intent'], 'extras', dict, f'{tw} intent', 'a mapping')
        for e in t.get('examples') or []:
            if isinstance(e, dict):
                want(e, 'params', dict, f'{tw} example', 'a mapping')


def check(pack, path, strict):
    r = Report()
    pack_dir = os.path.dirname(os.path.abspath(path))
    W = 'pack'
    if not isinstance(pack, dict):
        r.error(W, 'the file is not a mapping')
        return r

    schema_errors(pack, pack_dir, r)
    normalize(pack, r)

    # Manifest
    for k in pack:
        if k not in PACK_KEYS and not str(k).startswith('x-'):
            r.error(W, f'unknown field "{k}" (the schema is closed; experiments go in x-* fields)')
    if pack.get('format') != 'ozer-pack/1':
        r.error(W, 'format must be "ozer-pack/1"')
    pid = str(pack.get('id', ''))
    if not ID_RE.match(pid):
        r.error(W, f'id "{pid}" must be lowercase and dotted, e.g. app.youtube')
    folder = os.path.basename(pack_dir)
    if folder != pid:
        in_repo = os.path.basename(os.path.dirname(pack_dir)) == 'skills'
        (r.error if in_repo else r.hint)(W, f'the folder is "{folder}" but the id is "{pid}"; they must be equal '
                                            f'under skills/')
    if pid.startswith('core.') and not find_up(pack_dir, 'docs/skills-system'):
        r.error(W, 'core.* ids are reserved for the project; use app.<name> or <your-name>.<name>')
    if not SEMVER_RE.match(str(pack.get('version', ''))):
        r.error(W, 'version must be SemVer, e.g. 0.1.0')
    if not pack.get('engine'):
        r.error(W, 'engine is required, e.g. ">=0.1.0"')
    if not he(pack.get('name')):
        r.error(W, 'name.he is required')
    cats, cat_src = known_categories(pack_dir)
    if cats is None:
        r.note('categories.yaml not found, so categories were not checked')
    elif pack.get('category') and pack['category'] not in cats:
        r.error(W, f'category "{pack["category"]}" is not in {cat_src}')

    # Lexicon and lists
    lists = pack.get('lists') or {}
    lex = (pack.get('lexicon') or {}).get('he') or {}
    pack_verbs = set((lex.get('verbs') or {}).keys())
    pack_rules = set((lex.get('rules') or {}).keys())
    gverbs, grules, verb_src, lexicon_complete = global_lexicon(pack_dir)
    if not lexicon_complete:
        r.note(f'global rules not available here: <rule> references are checked against the pack only; verbs '
               f'against {verb_src}')
    for name, val in (lex.get('rules') or {}).items():
        check_brackets(f'lexicon rule {name}', str(val), r)
    for name, forms in (lex.get('verbs') or {}).items():
        if not isinstance(forms, dict) or not any(forms.get(k) for k in ('fut', 'imp', 'inf')):
            r.error(f'lexicon verb {name}', 'needs fut, imp and/or inf lists of forms')
    for name in sorted((pack_verbs & gverbs) | (pack_rules & grules)):
        r.hint(W, f'lexicon entry "{name}" has the name of a global one, so it extends it inside this pack. If you '
                  f'meant a new entry, give it a pack-specific name (order_taxi, moovit)')
    for lname, items in lists.items():
        if not isinstance(items, list) or not all(isinstance(i, dict) and (i.get('id') or i.get('known'))
                                                  for i in items):
            r.error(f'list {lname}', 'must be a list of items with an id (or known) and he synonyms')
            continue
        # An item that stands for the names the device knows (format.md §4), from engine 0.5.
        for item in (i for i in items if i.get('known')):
            if item['known'] not in ('places', 'shuls'):
                r.error(f'list {lname}', 'known of an item must be "places" or "shuls"')
            if item.get('id'):
                r.error(f'list {lname}', 'an item with known takes the ids of the names: leave its id out')
            for form in item.get('he') or []:
                if str(form).count('{name}') != 1:
                    r.error(f'list {lname}', f'"{form}" needs {{name}} once, where the name is said')
            first = lowest_release(pack.get('engine') or '')
            if first is not None and first < (0, 5, 0):
                r.error(f'list {lname}', 'known came in engine 0.5.0; start engine at ">=0.5.0"')
            elif first is not None and first < (0, 6, 0) and item['known'] == 'shuls':
                r.error(f'list {lname}', 'known: shuls came in engine 0.6.0; start engine at ">=0.6.0"')

    # Tools
    tools = [t for t in (pack.get('tools') or []) if isinstance(t, dict)]
    if not tools:
        r.error(W, 'at least one tool is required')
    tool_ids = [t.get('id') for t in tools]
    for tid in sorted({t for t in tool_ids if tool_ids.count(t) > 1}):
        r.error(W, f'tool id "{tid}" is defined twice')
    others, have_others = other_packs(pack_dir, pid)
    for tid in tool_ids:
        if tid in others and tid not in (pack.get('overrides') or []):
            r.error(W, f'tool id "{tid}" already exists in pack {others[tid]}; list it in overrides only if this '
                       f'pack deliberately replaces it')
    builtins, builtin_since, builtin_src = known_builtins(pack_dir)
    if not builtin_src:
        r.note('builtins list not found, so builtin ids were not checked')
    callable_ids = set(tool_ids) | builtins | set(others)
    declared = set(pack.get('permissions') or [])
    readme_path = os.path.join(pack_dir, 'README.md')
    readme = open(readme_path, encoding='utf-8').read() if os.path.exists(readme_path) else ''
    if not readme:
        r.warn(W, 'README.md is missing')
    if not os.path.exists(os.path.join(pack_dir, 'CHANGELOG.md')):
        r.hint(W, 'CHANGELOG.md is missing')
    by_id = {t.get('id'): t for t in tools}

    for t in tools:
        tid = t.get('id', '?')
        TW = f'tool {tid}'
        for k in t:
            if k not in TOOL_KEYS and not str(k).startswith('x-'):
                r.error(TW, f'unknown field "{k}"')
        if not ID_RE.match(str(tid)):
            r.error(TW, 'the id must be lowercase and dotted, e.g. youtube.search')
        run = t.get('run') or {}
        if tid in builtins and run.get('builtin') != tid:
            r.error(TW, f'"{tid}" is a builtin id; a tool may only reuse it to wrap that builtin')
        if t.get('kind', 'action') not in KINDS:
            r.error(TW, f'kind must be one of {", ".join(sorted(KINDS))}')
        if not he(t.get('name')):
            r.error(TW, 'name.he is required')
        if t.get('confirm') is not None and t.get('confirm') not in CONFIRM:
            r.error(TW, f'confirm must be one of {", ".join(sorted(CONFIRM))}')
        if t.get('category') and cats is not None and t['category'] not in cats:
            r.error(TW, f'category "{t["category"]}" is not in {cat_src}')
        sentences = (t.get('sentences') or {}).get('he') or []
        spoken = bool(sentences)
        if spoken and not he(t.get('description')):
            r.hint(TW, 'add description.he: the UI and the understanding model use it')

        params = t.get('params') or {}
        for pname, spec in params.items():
            PW = f'{TW} param {pname}'
            if not isinstance(spec, dict):
                r.error(PW, 'must be a mapping with a type')
                continue
            for k in spec:
                if k not in PARAM_KEYS:
                    r.error(PW, f'unknown field "{k}"')
            if spec.get('type') not in PARAM_TYPES:
                r.error(PW, f'type "{spec.get("type")}" is not one of {", ".join(sorted(PARAM_TYPES))}')
            if spec.get('type') == 'enum' and spec.get('list') not in lists:
                r.error(PW, f'an enum needs "list" naming a list of this pack (got "{spec.get("list")}")')

        # run
        kinds = [k for k in ('builtin', 'intent', 'steps') if k in run]
        if len(kinds) != 1:
            r.error(TW, 'run needs exactly one of builtin, intent, steps')
        step_names = set()
        if 'builtin' in run:
            b = run['builtin']
            if builtins and b not in builtins:
                r.error(TW, f'builtin "{b}" is not in {builtin_src}')
            for need in BUILTIN_PERMISSIONS.get(b, ()):
                if need not in declared:
                    r.error(TW, f'builtin {b} needs {need} in the pack\'s permissions')
        if 'intent' in run:
            it = run['intent'] or {}
            if not it.get('action'):
                r.error(TW, 'an intent needs an action')
            need = INTENT_PERMISSIONS.get(it.get('action'))
            if need and need not in declared:
                r.error(TW, f'{it.get("action")} needs {need} in the pack\'s permissions')
            for k, v in (it.get('extras') or {}).items():
                if isinstance(v, dict) and (len(v) != 1 or next(iter(v)) not in EXTRA_TYPES):
                    r.error(TW, f'extra {k}: use one typed key out of {", ".join(sorted(EXTRA_TYPES))}, '
                                f'e.g. {{ int: "{{x}}" }}')
            data = str(it.get('data') or '')
            for name, fields, flt in placeholders(data):
                texty = fields in TEXT_FIELDS and ((params.get(name) or {}).get('type') in FREE_TYPES
                                                   or name not in params)
                if texty and not re.search(r'\|(url|digits|intl)', flt) and ':' in data:
                    r.hint(TW, f'{{{name}{fields}}} puts text into a URI; add |url')
            if it.get('package') and not (t.get('requires') or {}).get('apps') and not t.get('fallback'):
                r.hint(TW, f'the intent targets {it["package"]}: add requires.apps and a fallback for phones '
                           f'without it')
        if 'steps' in run:
            for i, st in enumerate(run.get('steps') or [], 1):
                st = st or {}
                call = st.get('call')
                if not call:
                    r.error(TW, f'step {i} has no call')
                elif call not in callable_ids:
                    (r.error if have_others or not builtin_src else r.warn)(
                        TW, f'step {i} calls "{call}", which is not a tool or a known builtin')
                for need in BUILTIN_PERMISSIONS.get(call, ()):
                    if need not in declared:
                        r.error(TW, f'step {call} needs {need} in the pack\'s permissions')
                cond = st.get('if')
                if cond:
                    root = re.match(r'\s*(?:!|not\s*\()?\s*([a-zA-Z_][a-zA-Z0-9_]*)', str(cond))
                    if root and root.group(1) not in step_names | set(params):
                        r.error(TW, f'step {i}: if "{cond}" refers to "{root.group(1)}", which is not an earlier '
                                    f'step\'s "as" or a param')
                if st.get('as'):
                    step_names.add(st['as'])
        for f in t.get('fallback') or []:
            if f not in callable_ids:
                (r.error if have_others else r.warn)(TW, f'fallback "{f}" is not a known tool')
            elif f in by_id:
                missing = set((by_id[f].get('params') or {})) - set(params)
                if missing:
                    r.hint(TW, f'fallback {f} has params {", ".join(sorted(missing))} that this tool doesn\'t '
                               f'pass; fallbacks receive the same params')

        # Follow-ups (format.md §8): at most three, each with a label; a prefill opens its request in the keyboard.
        followups = t.get('followups') or []
        if len(followups) > MAX_FOLLOWUPS:
            r.error(TW, f'at most {MAX_FOLLOWUPS} follow-ups fit under a card ({len(followups)})')
        for i, f in enumerate(followups):
            fw = f'{TW} followups[{i}]'
            for k in f:
                if k not in FOLLOWUP_KEYS and not str(k).startswith('x-'):
                    r.error(fw, f'unknown field "{k}"')
            if not (f.get('label') or {}).get('he'):
                r.error(fw, 'label.he is required: the text on the chip')
            if 'prefill' in f and not isinstance(f['prefill'], bool):
                r.error(fw, 'prefill must be true or false')
            if f.get('prefill') and not f.get('request'):
                r.warn(fw, 'prefill opens the keyboard with the request; give the follow-up a request')
            if 'if' in f and not (isinstance(f['if'], str) and f['if'].strip()):
                r.error(fw, 'if must be a condition, such as "when.hour < 17"')

        # Placeholders in run, say and follow-ups must resolve.
        followup_texts = [x for f in followups for x in ((f.get('label') or {}).get('he'), (f.get('request') or {}).get('he'))
                          if isinstance(x, str)]
        for s in list(walk_strings(run)) + list(walk_strings(t.get('say') or {})) + followup_texts:
            for name, fields, flt in placeholders(s):
                if name not in params and name not in step_names and name != 'result':
                    r.error(TW, f'{{{name}{fields}}} is not a param, an earlier step\'s "as" or result')
                for f in re.findall(r'\|([a-zA-Z]+)', flt):
                    if f not in FILTERS:
                        r.error(TW, f'unknown filter |{f} (known: {", ".join(sorted(FILTERS))})')
        say = t.get('say') or {}
        if spoken and not say.get('he'):
            r.hint(TW, 'add say.he, in first-person past ("פתחתי…", "כיוונתי…")')
        if spoken and ('intent' in run or 'steps' in run) and 'he.fail' not in say:
            r.hint(TW, 'add say.he.fail: what went wrong and what the user can do')

        # Sentences
        used = set()
        for s in sentences:
            SW = f'{TW} sentence'
            check_brackets(SW, s, r)
            for slot, verb, rule in template_tokens(s):
                if slot:
                    used.add(slot)
                    if slot not in params:
                        r.error(SW, f'{{{slot}}} in "{s}" is not in params')
                if verb and verb not in pack_verbs and verb not in gverbs:
                    r.error(SW, f'~{verb} is not in the pack\'s lexicon or the global verbs ({verb_src})')
                if rule and rule not in pack_rules and rule not in grules:
                    (r.error if lexicon_complete else r.warn)(
                        SW, f'<{rule}> is not in the pack\'s lexicon' + ('' if lexicon_complete else
                                                                          ' (global rules not available here)'))
            lint_template(SW, s, params, r)
        for pname, spec in params.items():
            if isinstance(spec, dict) and spec.get('required') and spoken and pname not in used and not spec.get('ask'):
                r.error(TW, f'required param "{pname}" is in no sentence and has no ask')

        # Examples and negatives
        ex = t.get('examples') or []
        neg = t.get('negatives') or []
        if spoken:
            if len(ex) < 3:
                r.error(TW, f'{len(ex)} examples; at least 3 are required')
            elif len(ex) < 10:
                r.warn(TW, f'{len(ex)} examples; 10 or more are expected')
            if len(neg) < 3:
                r.warn(TW, f'{len(neg)} negatives; 3 or more near misses are expected')
            if readme and tid not in readme:
                r.warn(TW, 'README.md doesn\'t mention this tool')
            if params and sum(1 for e in ex if isinstance(e, dict) and e.get('params')) < 2:
                r.hint(TW, 'give expected params on at least two examples, so slot boundaries are tested')
        elif ex or neg:
            r.note(f'{tid} has no sentences (an internal tool), so its examples are not needed')
        texts = set()
        for e in ex:
            text = e if isinstance(e, str) else (e or {}).get('text')
            if not text:
                r.error(TW, 'an example has no text')
                continue
            if text in texts:
                r.error(TW, f'example "{text}" appears twice')
            texts.add(text)
            if isinstance(e, dict):
                for k, v in (e.get('params') or {}).items():
                    spec = params.get(k)
                    if spec is None:
                        r.error(TW, f'example "{text}" expects param "{k}", which the tool doesn\'t have')
                    elif spec.get('type') == 'enum' and spec.get('list') in lists:
                        items = [i for i in lists[spec['list']] if isinstance(i, dict)]
                        # A list that takes the device's names takes any of them.
                        if not any(i.get('known') for i in items) and v not in {i.get('id') for i in items}:
                            r.error(TW, f'example "{text}": "{v}" is not an id in list {spec["list"]}')
                if e.get('now') and not NOW_RE.match(str(e['now'])):
                    r.error(TW, f'example "{text}": now must look like 2026-12-16T14:00')
        for n in neg:
            text = n if isinstance(n, str) else (n or {}).get('text')
            if text in texts:
                r.error(TW, f'"{text}" is both an example and a negative')

    # engine starts at the app version that has every builtin the pack runs (ozer validate: engine-builtin), so the
    # updater never offers the pack to an app without one. A builtin a tool requires (requires.builtins) is exempt.
    floor = lowest_release(pack.get('engine') or '')
    if floor is not None:
        used = set()
        for t in tools:
            run = t.get('run') or {}
            calls = [run.get('builtin')] + [(st or {}).get('call') for st in (run.get('steps') or [])]
            optional = set((t.get('requires') or {}).get('builtins') or [])
            used.update(c for c in calls if c and c not in optional)
        newer = sorted(b for b in used if b in builtin_since
                       and tuple(map(int, builtin_since[b].split('.'))) + (0,) > floor)
        if newer:
            need = max(tuple(map(int, builtin_since[b].split('.'))) for b in newer)
            r.error(W, f'engine "{pack.get("engine")}" admits app {".".join(map(str, floor))}, which does not have '
                       f'{", ".join(f"{b} ({builtin_since[b]})" for b in newer)}: start it at '
                       f'">={need[0]}.{need[1]}.0", or list the builtin in the tool\'s requires.builtins')

    # summary: one line for the skills screen, like a store's short description (ozer validate: summary), and an
    # engine older than 0.5 refuses the field (ozer validate: engine-feature).
    summary = pack.get('summary')
    if isinstance(summary, dict):
        for lang, text in summary.items():
            if isinstance(text, str) and len(text) > MAX_SUMMARY:
                r.warn(W, f'summary.{lang} is {len(text)} characters; keep it to {MAX_SUMMARY}, one line that says '
                          f'what can be done with the pack')
        if floor is not None and floor < (0, 5, 0):
            r.error(W, 'summary came in engine 0.5.0; start engine at ">=0.5.0"')

    # known: the names the device knows (saved automations, lists, notes), from engine 0.5; only on text params (ozer validate:
    # engine-feature, param).
    for t in tools:
        for name, p in ((t.get('params') or {}).items() if isinstance(t.get('params'), dict) else []):
            if not isinstance(p, dict) or 'known' not in p:
                continue
            types = KNOWN_TYPES.get(p.get('known'))
            if types is None:
                r.error(W, f'tool {t.get("id")}: params.{name}.known must be one of {", ".join(KNOWN_TYPES)}')
            elif p.get('type') not in types:
                r.warn(W, f'tool {t.get("id")}: params.{name}.known: {p["known"]} is of a param of type '
                          f'{" or ".join(types)}')
            if floor is not None and floor < (0, 5, 0):
                r.error(W, f'tool {t.get("id")}: known came in engine 0.5.0; start engine at ">=0.5.0"')
            elif floor is not None and floor < (0, 6, 0) and p.get('known') != 'automations':
                r.error(W, f'tool {t.get("id")}: known: {p["known"]} came in engine 0.6.0; start engine at ">=0.6.0"')

    # known_only: the value is one of the `known` names, so it needs them, but for an app (ozer validate: param).
    for t in tools:
        for name, p in ((t.get('params') or {}).items() if isinstance(t.get('params'), dict) else []):
            if isinstance(p, dict) and p.get('known_only') and not p.get('known') and p.get('type') != 'app':
                r.error(W, f'tool {t.get("id")}: params.{name}.known_only needs known, the names the value is one of')
            if isinstance(p, dict) and p.get('known_only') and floor is not None and floor < (0, 6, 0):
                r.error(W, f'tool {t.get("id")}: known_only came in engine 0.6.0; start engine at ">=0.6.0"')

    # as_said: a day said without a time stays a day, and a text keeps every word, from engine 0.5; only on datetime,
    # text and weekdays params (ozer validate: engine-feature, param).
    for t in tools:
        for name, p in ((t.get('params') or {}).items() if isinstance(t.get('params'), dict) else []):
            if not isinstance(p, dict) or not p.get('as_said'):
                continue
            if p.get('type') not in ('datetime', 'time', 'text', 'weekdays'):
                r.warn(W, f'tool {t.get("id")}: params.{name}.as_said only affects datetime, time, text and weekdays '
                          f'params')
            if floor is not None and floor < (0, 5, 0):
                r.error(W, f'tool {t.get("id")}: as_said came in engine 0.5.0; start engine at ">=0.5.0"')
            elif floor is not None and floor < (0, 6, 0) and p.get('type') in ('time', 'weekdays'):
                r.error(W, f'tool {t.get("id")}: as_said of a {p["type"]} param came in engine 0.6.0; start engine at '
                           f'">=0.6.0"')

    # "{title:event_noun}": a text that starts with given words, from engine 0.5; only a text (ozer validate:
    # engine-feature, sentence-slot).
    for t in tools:
        said = t.get('sentences') if isinstance(t.get('sentences'), dict) else {}
        given = [h for s in (said.get('he') or []) if isinstance(s, str) for h in heads(s)]
        for slot, rule in given:
            if ((t.get('params') or {}).get(slot) or {}).get('type', 'text') not in ('text', 'place'):
                r.error(W, f'tool {t.get("id")}: {{{slot}:{rule}}}: only a text or a place starts with given words')
        if given and floor is not None and floor < (0, 5, 0):
            r.error(W, f'tool {t.get("id")}: {{param:rule}} came in engine 0.5.0; start engine at ">=0.5.0"')
        elif floor is not None and floor < (0, 6, 0) and any(
                ((t.get('params') or {}).get(slot) or {}).get('type') == 'place' for slot, _ in given):
            r.error(W, f'tool {t.get("id")}: {{param:rule}} of a place came in engine 0.6.0; start engine at ">=0.6.0"')

    # A template that is only "{app}" is an installed app's name from engine 0.4; an older engine reads it as free text
    # that takes any short request (ozer validate: engine-feature).
    if floor is not None and floor < (0, 4, 0):
        for t in tools:
            params = t.get('params') or {}
            sentences = ((t.get('sentences') or {}).get('he') or []) if isinstance(t.get('sentences'), dict) else []
            if any(isinstance(x, str) and only_app_slot(x, params) for x in sentences):
                r.error(W, f'tool {t.get("id")}: a template that is only an app slot ("{{app}}") came in engine 0.4.0; '
                           f'start engine at ">=0.4.0"')
                break

    # {param!} and <rule!>, what must be said, came in engine 0.5 (sentences.md §5); an older engine reads the mark as a
    # part of the name (ozer validate: engine-feature).
    if floor is not None and floor < (0, 5, 0):
        lexicon = pack.get('lexicon') if isinstance(pack.get('lexicon'), dict) else {}
        words = lexicon.get('he') if isinstance(lexicon.get('he'), dict) else {}
        patterns = list(words['rules'].values()) if isinstance(words.get('rules'), dict) else []
        for t in tools:
            patterns += ((t.get('sentences') or {}).get('he') or []) if isinstance(t.get('sentences'), dict) else []
        if any(isinstance(x, str) and unmarked(x) != x for x in patterns):
            r.error(W, '{param!} and <rule!> came in engine 0.5.0; start engine at ">=0.5.0"')

    # rows came in engine 0.5 (format.md §8.2); an older engine refuses the unknown field.
    for t in tools:
        rows = t.get('rows')
        if rows is None:
            continue
        tw = f'tool {t.get("id")} rows'
        if not isinstance(rows, dict):
            r.error(tw, 'rows must be a mapping like { each: result.items, title: { he: "{item.name}" } }')
            continue
        for k in rows:
            if k not in ROWS_KEYS and not str(k).startswith('x-'):
                r.error(tw, f'unknown key "{k}" (known: {", ".join(sorted(ROWS_KEYS))})')
        each = rows.get('each')
        if not isinstance(each, str) or not re.match(r'^[A-Za-z_]\w*(\.[A-Za-z_]\w*)+$', each):
            r.error(tw, 'each names a list of the result or of a step, such as result.items')
        if not isinstance(rows.get('title'), dict):
            r.error(tw, 'title is required, a mapping like { he: "{item.name}" }')
        if floor is not None and floor < (0, 5, 0):
            r.error(W, f'tool {t.get("id")}: rows came in engine 0.5.0; start engine at ">=0.5.0"')

    # ask, the question at the end of an answer (format.md §8.3), is about a row or a follow-up.
    for t in tools:
        ask = t.get('ask')
        if ask is None:
            continue
        tw = f'tool {t.get("id")} ask'
        if not isinstance(ask, dict) or not isinstance(ask.get('he'), str):
            r.error(tw, 'ask is a mapping like { he: "להתקשר בחזרה?" }')
        chips = [f for f in t.get('followups') or [] if isinstance(f, dict)]
        if not (isinstance(t.get('rows'), dict) and t['rows'].get('request')) and not chips:
            r.error(tw, 'ask needs something to say yes to: rows with a request, or a follow-up')
        if floor is not None and floor < (0, 6, 0):
            r.error(W, f'tool {t.get("id")}: ask came in engine 0.6.0; start engine at ">=0.6.0"')

    # phrasings: requests for the learned layer only (format.md §10), from engine 0.6 (ozer validate: engine-feature,
    # phrasings).
    for t in tools:
        phrasings = t.get('phrasings') or []
        if not phrasings:
            continue
        tw = f'tool {t.get("id")} phrasings'
        if not (isinstance(t.get('sentences'), dict) and t['sentences'].get('he')):
            r.warn(tw, 'a tool without sentences is never learned')
        if len(phrasings) > MAX_PHRASINGS:
            r.error(tw, f'{len(phrasings)} phrasings; at most {MAX_PHRASINGS} for a tool')
        written = {e if isinstance(e, str) else (e or {}).get('text') for e in t.get('examples') or []}
        never = {n if isinstance(n, str) else (n or {}).get('text') for n in t.get('negatives') or []}
        for text in phrasings:
            if not isinstance(text, str) or not text.strip():
                r.error(tw, 'a phrasing is a request in text')
                continue
            if text in never:
                r.error(tw, f'"{text}" is both a phrasing and a negative')
            if text in written:
                r.warn(tw, f'"{text}" is written twice, or is an example already')
            written.add(text)
        if floor is not None and floor < (0, 6, 0):
            r.error(W, f'tool {t.get("id")}: phrasings came in engine 0.6.0; start engine at ">=0.6.0"')

    if strict:
        r.errors += [f'{w} (--strict)' for w in r.warnings]
        r.warnings = []
    return r


def main():
    ap = argparse.ArgumentParser(description='Check an Ozer Sheli skill pack (ozer-pack/1) without the ozer CLI.')
    ap.add_argument('path', help='a pack folder, pack.yaml or pack.json')
    ap.add_argument('--strict', action='store_true', help='treat warnings as errors, as CI does')
    ap.add_argument('--no-hints', action='store_true', help='print errors and warnings only')
    args = ap.parse_args()
    pack, path = load_pack(args.path)
    r = check(pack, path, args.strict)
    for e in r.errors:
        print(f'ERROR   {e}')
    for w in r.warnings:
        print(f'WARNING {w}')
    if not args.no_hints:
        for h in r.hints:
            print(f'hint    {h}')
        for n in r.notes:
            print(f'note    {n}')
    tools = len((pack or {}).get('tools') or []) if isinstance(pack, dict) else 0
    print(f'\n{path}: {tools} tools, {len(r.errors)} errors, {len(r.warnings)} warnings, {len(r.hints)} hints. '
          f'Matching was not checked: run `ozer test` to prove that examples match and negatives don\'t.')
    sys.exit(1 if r.errors else 0)


if __name__ == '__main__':
    main()
