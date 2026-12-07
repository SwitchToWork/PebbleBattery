#!/usr/bin/env python3
"""
Cross-reference check for the Kotlin sources. There is no Android SDK here, so the compiler cannot run; this script catches the mistakes a compiler
would catch most often:
  1. calls to project functions/classes with a wrong named argument, too many arguments, or a missing required one
  2. references to members of project objects (Hub.x, Updater.x, ...) and enum entries that do not exist
  3. BIcons.x / PmIcons.x / PB.x that do not exist
  4. R.layout/id/drawable/font/string/xml/mipmap names that are not in res/
  5. manifest component classes that are not defined
  6. common Compose/Android names used without an import (Modifier extensions, runtime delegates, dp/sp, ...)
  7. the same public top-level name declared twice in the package
usage: python3 tools/xref.py   (from the project root)
It is a heuristic: it reads text, not types. Anything it prints is worth a look; silence is not proof of a clean build.
"""
import os, re, sys, glob

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'app/src/main/java/com/pebble/battery')
RES = os.path.join(ROOT, 'app/src/main/res')
MANIFEST = os.path.join(ROOT, 'app/src/main/AndroidManifest.xml')

def strip(src):
    """Blank out comments and string contents (keeps length and line breaks so positions stay meaningful)."""
    out = []; i = 0; n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            j = src.find('\n', i); j = n if j < 0 else j
            out.append(' ' * (j - i)); i = j
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2); j = n if j < 0 else j + 2
            out.append(re.sub(r'[^\n]', ' ', src[i:j])); i = j
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3); j = n if j < 0 else j + 3
            out.append('"' + re.sub(r'[^\n]', ' ', src[i + 1:j - 1]) + '"'); i = j
        elif c == '"':
            j = i + 1
            depth = 0
            while j < n:
                if src[j] == '\\': j += 2; continue
                if src.startswith('${', j): depth += 1; j += 2; continue
                if depth and src[j] == '}': depth -= 1; j += 1; continue
                if src[j] == '"' and depth == 0: break
                j += 1
            out.append('"' + ' ' * (j - i - 1) + '"'); i = j + 1
        elif c == "'":
            j = i + 1
            while j < n and src[j] != "'":
                if src[j] == '\\': j += 1
                j += 1
            out.append("'" + ' ' * (j - i - 1) + "'"); i = j + 1
        else:
            out.append(c); i += 1
    return ''.join(out)

def balanced(s, i, open_c='(', close_c=')'):
    """s[i] == open_c; returns index of the matching close or -1."""
    d = 0
    for j in range(i, len(s)):
        if s[j] == open_c: d += 1
        elif s[j] == close_c:
            d -= 1
            if d == 0: return j
    return -1

def split_top(s):
    parts = []; stack = []; cur = []
    for i, c in enumerate(s):
        if c in '([{': stack.append(c)
        elif c in ')]}':
            while stack and stack[-1] == '<': stack.pop()
            if stack: stack.pop()
        elif c == '<':
            # generic bracket only when it directly follows an identifier (Map<K, V>); "a < b" has a space before it
            if i > 0 and (s[i - 1].isalnum() or s[i - 1] in '_?') and i + 1 < len(s) and s[i + 1] not in ' =':
                stack.append('<')
        elif c == '>':
            if stack and stack[-1] == '<' and not (i > 0 and s[i - 1] == '-'): stack.pop()
        if c == ',' and not stack: parts.append(''.join(cur)); cur = []
        else: cur.append(c)
    last = ''.join(cur)
    if last.strip(): parts.append(last)
    return [p.strip() for p in parts if p.strip()]

files = sorted(glob.glob(os.path.join(SRC, '*.kt')))
text = {f: open(f, encoding='utf-8').read() for f in files}
clean = {f: strip(t) for f, t in text.items()}
problems = []
def bad(f, pos, msg):
    line = text[f][:pos].count('\n') + 1
    problems.append(f'{os.path.basename(f)}:{line}: {msg}')

# ---------------------------------------------------------------- 1. function and class signatures
Param = lambda name, default, typ: (name, default, typ)
sigs = {}   # name -> list of (params, file)
fun_re = re.compile(r'\bfun\s+(?:<[^>]*>\s*)?(?:[\w.<>?,*\s]+?\.)?(\w+)\s*\(')
cls_re = re.compile(r'\b(?:data\s+|enum\s+|sealed\s+|open\s+|private\s+|internal\s+|inline\s+|value\s+)*class\s+(\w+)\s*(?:<[^>]*>)?\s*(?:(?:private|internal)\s+)?(?:constructor\s*)?\(')

def parse_params(body):
    ps = []
    for p in split_top(body):
        p = re.sub(r'^(?:@\w+(?:\([^)]*\))?\s*)+', '', p)
        p = re.sub(r'^(?:(?:vararg|noinline|crossinline|val|var|private|internal|public|override)\s+)+', '', p)
        m = re.match(r'(\w+)\s*:\s*(.*)$', p, re.S)
        if not m: continue
        name, rest = m.group(1), m.group(2)
        # a default value is an '=' at top level of the rest (not part of =>, ==, <=, >=)
        depth = 0; has_def = False
        for k, ch in enumerate(rest):
            if ch in '([{<': depth += 1
            elif ch in ')]}>' and not (ch == '>' and k > 0 and rest[k - 1] == '-'): depth -= 1
            elif ch == '=' and depth <= 0 and (k + 1 >= len(rest) or rest[k + 1] != '=') and (k == 0 or rest[k - 1] not in '=!<>'):
                has_def = True; break
        typ = rest.split('=')[0] if has_def else rest
        ps.append(Param(name, has_def, typ))
    return ps

def depth_map(s):
    d = 0; out = []
    for ch in s:
        out.append(d)
        if ch == '{': d += 1
        elif ch == '}': d -= 1
    return out

for f, s in clean.items():
    dm = depth_map(s)
    for rx in (fun_re, cls_re):
        for m in rx.finditer(s):
            if dm[m.start()] != 0: continue          # members and local functions can share names with library calls; only top level is checked
            op = m.end() - 1; cl = balanced(s, op)
            if cl < 0: continue
            ps = parse_params(s[op + 1:cl])
            sigs.setdefault(m.group(1), []).append((ps, f, m.start()))

ENTRY = set()
for f, s0 in clean.items():
    for m in re.finditer(r'\benum\s+class\s+\w+\s*(?:\([^)]*\))?\s*\{', s0):
        op = m.end() - 1; cl = balanced(s0, op, '{', '}')
        body = s0[op + 1:cl]; semi = None; d = 0
        for k, ch in enumerate(body):
            if ch in '({': d += 1
            elif ch in ')}': d -= 1
            elif ch == ';' and d == 0: semi = k; break
        head = body[:semi] if semi is not None else body
        for p in split_top(head):
            mm = re.match(r'\s*(\w+)', p)
            if mm: ENTRY.add(mm.group(1))
unique = {n: v[0][0] for n, v in sigs.items() if len(v) == 1 and n not in ENTRY}
STDLIB = {'remember', 'apply', 'launch', 'split', 'post', 'play', 'init', 'equals', 'lines', 'floor', 'compute', 'f', 'also', 'let', 'run', 'with', 'use', 'map', 'filter', 'copy', 'to', 'format'}
call_re = re.compile(r'(?<![\w.])(?:[\w]+\.)?(\w+)\s*([({])')
for f, s in clean.items():
    for m in re.finditer(r'\b(\w+)\s*([({])', s):
        name = m.group(1)
        if name not in unique or name in STDLIB: continue
        if s[max(0, m.start() - 1):m.start()] == '.': continue   # qualified: a member or extension, not the top-level function
        # skip declarations
        pre = s[max(0, m.start() - 40):m.start()]
        if re.search(r'\b(?:fun|class|object|interface|constructor)\s+(?:<[^>]*>\s*)?(?:[\w.<>?,*]+\.)?$', pre) or re.search(r'\b(?:fun|class)\s+[\w.<>?,*\s]*\.$', pre): continue
        ps = unique[name]
        if m.group(2) == '(':
            op = m.end() - 1; cl = balanced(s, op)
            if cl < 0: continue
            args = split_top(s[op + 1:cl])
            tail = s[cl + 1:cl + 3].lstrip()
            lam = s[cl + 1:].lstrip().startswith('{')
        else:
            args = []; lam = True
        named = []; pos = 0
        for a in args:
            mm = re.match(r'(\w+)\s*=(?!=)', a)
            if mm: named.append(mm.group(1))
            else: pos += 1
        names = [p[0] for p in ps]
        for nm in named:
            if nm not in names: bad(f, m.start(), f'{name}(...) has no parameter named "{nm}" (has: {", ".join(names)})')
        total_pos = pos + (1 if lam else 0)
        if total_pos + len(named) > len(ps) and not any('vararg' in p[2] for p in ps):
            # a trailing lambda may also be named; only complain when clearly too many
            if pos + len(named) > len(ps) or (lam and pos + len(named) >= len(ps) and not (ps and '->' in ps[-1][2])):
                bad(f, m.start(), f'{name}(...) given {pos} positional + {len(named)} named + lambda={lam}, but it takes {len(ps)} ({", ".join(names)})')
                continue
        covered = set(named) | set(names[:pos])
        if lam and ps and '->' in ps[-1][2]: covered.add(names[-1])
        missing = [p[0] for p in ps if not p[1] and p[0] not in covered and 'vararg' not in p[2]]
        if missing and m.group(2) == '(' or (missing and m.group(2) == '{'):
            bad(f, m.start(), f'{name}(...) is missing required argument(s): {", ".join(missing)}')

# ---------------------------------------------------------------- 2. members of project objects and enums
whole = '\n'.join(clean[f] for f in files)
objects = {}   # name -> set of member names
for f, s in clean.items():
    for m in re.finditer(r'\bobject\s+(\w+)\b[^{=]*\{', s):
        op = m.end() - 1; cl = balanced(s, op, '{', '}')
        if cl < 0: continue
        body = s[op + 1:cl]
        mem = set(); depth = 0
        # members at depth 0 of the body
        i = 0; line_start = 0; out = []
        for ch in body:
            if ch == '{': depth += 1
            elif ch == '}': depth -= 1
            out.append(ch if depth == 0 else (' ' if ch != '\n' else '\n'))
        flat = ''.join(out)
        for mm in re.finditer(r'\b(?:fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?,*]+\.)?|val\s+|var\s+|class\s+|object\s+|interface\s+)(\w+)', flat): mem.add(mm.group(1))
        # properties declared with a getter or delegate on the same line are covered; add function params of nested blocks not needed
        objects.setdefault(m.group(1), set()).update(mem)
        # companion objects: "companion object { ... }" members count for the enclosing class, handled via classes below

enums = {}
for f, s in clean.items():
    for m in re.finditer(r'\benum\s+class\s+(\w+)\s*(?:\([^)]*\))?\s*\{', s):
        op = m.end() - 1; cl = balanced(s, op, '{', '}')
        body = s[op + 1:cl]
        semi = None; d = 0
        for k, ch in enumerate(body):
            if ch in '({': d += 1
            elif ch in ')}': d -= 1
            elif ch == ';' and d == 0: semi = k; break
        head = body[:semi] if semi is not None else body
        ents = [re.match(r'\s*(\w+)', p).group(1) for p in split_top(head) if re.match(r'\s*(\w+)', p)]
        enums[m.group(1)] = set(ents)
        # members after the semicolon (companion etc.)
        if semi is not None:
            for mm in re.finditer(r'\b(?:fun|val|var)\s+(\w+)', body[semi:]): enums[m.group(1)].add(mm.group(1))

# classes with companion objects
companions = {}
for f, s in clean.items():
    for m in re.finditer(r'\bcompanion\s+object\s*(?:\w+\s*)?\{', s):
        op = m.end() - 1; cl = balanced(s, op, '{', '}')
        if cl < 0: continue
        body = s[op + 1:cl]
        pre = s[:m.start()]
        owner = re.findall(r'\b(?:class|interface)\s+(\w+)', pre)
        if owner: companions.setdefault(owner[-1], set()).update(mm.group(1) for mm in re.finditer(r'\b(?:fun|val|var|const val)\s+(\w+)', body))

nested = {}   # sealed/class nested names: Page.Temp etc.
for f, s in clean.items():
    for m in re.finditer(r'\b(?:sealed\s+)?(?:interface|class)\s+(\w+)[^{]*\{', s):
        op = m.end() - 1; cl = balanced(s, op, '{', '}')
        if cl < 0: continue
        body = s[op + 1:cl]
        for mm in re.finditer(r'\b(?:data\s+)?(?:object|class|interface)\s+(\w+)', body): nested.setdefault(m.group(1), set()).add(mm.group(1))

for f, s in clean.items():
    for m in re.finditer(r'\b([A-Z]\w*)\.(\w+)\b', s):
        o, mem = m.group(1), m.group(2)
        if o in objects:
            if mem not in objects[o] and mem not in ('invoke',): bad(f, m.start(), f'{o}.{mem} is not a member of object {o}')
        elif o in enums:
            if mem not in enums[o] and mem not in ('entries', 'values', 'valueOf', 'name', 'ordinal', 'label', 'size') and mem not in ('main', 'deep', 'wDp', 'hDp') and not re.match(r'[a-z]', mem):
                bad(f, m.start(), f'{o}.{mem} is not an entry of enum {o}')

# ---------------------------------------------------------------- 3. R references
resnames = {}
for d in os.listdir(RES):
    p = os.path.join(RES, d)
    if not os.path.isdir(p): continue
    kind = re.sub(r'-.*$', '', d)
    for fn in os.listdir(p):
        base = os.path.splitext(fn)[0]
        resnames.setdefault(kind, set()).add(base)
        if fn.endswith('.xml'):
            x = open(os.path.join(p, fn), encoding='utf-8').read()
            for mm in re.finditer(r'@\+id/(\w+)', x): resnames.setdefault('id', set()).add(mm.group(1))
            if kind == 'values':
                for mm in re.finditer(r'<(string|color|style|dimen)\s+name="([\w.]+)"', x): resnames.setdefault(mm.group(1), set()).add(mm.group(2).replace('.', '_'))
for f, s in clean.items():
    for m in re.finditer(r'\bR\.(\w+)\.(\w+)', s):
        k, n = m.group(1), m.group(2)
        if n not in resnames.get(k, set()): bad(f, m.start(), f'R.{k}.{n} not found in res/')

# ---------------------------------------------------------------- 4. manifest
mf = open(MANIFEST, encoding='utf-8').read()
classes = set(re.findall(r'\b(?:class|object)\s+(\w+)', whole))
for m in re.finditer(r'<(?:activity|service|receiver|provider)\b[^>]*android:name="\.?([\w.]+)"', mf):
    n = m.group(1).split('.')[-1]
    if n not in classes: problems.append(f'AndroidManifest.xml: component {n} has no class')
for m in re.finditer(r'@(?:xml|layout|drawable|mipmap|string|style)/([\w.]+)', mf):
    pass
for m in re.finditer(r'@(xml|layout|drawable|mipmap|string|style)/([\w.]+)', mf):
    k, n = m.group(1), m.group(2).replace('.', '_')
    kk = {'style': 'style'}.get(k, k)
    if n not in resnames.get(kk, set()) and n not in resnames.get(kk, set()): problems.append(f'AndroidManifest.xml: @{k}/{m.group(2)} not found in res/')

# ---------------------------------------------------------------- 5. imports for common names
PKG = {
    'androidx.compose.foundation': ['background', 'clickable', 'verticalScroll', 'horizontalScroll', 'rememberScrollState', 'border', 'Canvas', 'Image', 'BorderStroke'],
    'androidx.compose.foundation.layout': ['Box', 'Row', 'Column', 'Spacer', 'padding', 'size', 'fillMaxSize', 'fillMaxWidth', 'fillMaxHeight', 'height', 'width', 'offset', 'systemBarsPadding', 'imePadding', 'aspectRatio', 'Arrangement', 'heightIn', 'widthIn', 'wrapContentSize'],
    'androidx.compose.foundation.shape': ['RoundedCornerShape', 'CircleShape'],
    'androidx.compose.foundation.gestures': ['detectTapGestures'],
    'androidx.compose.material3': ['Text', 'Icon', 'Slider', 'SliderDefaults', 'ModalBottomSheet', 'Switch'],
    'androidx.compose.runtime': ['remember', 'mutableStateOf', 'mutableIntStateOf', 'mutableFloatStateOf', 'mutableDoubleStateOf', 'mutableLongStateOf', 'LaunchedEffect', 'DisposableEffect', 'SideEffect', 'rememberCoroutineScope', 'mutableStateListOf', 'rememberUpdatedState', 'derivedStateOf'],
    'androidx.compose.ui': ['Modifier', 'Alignment'],
    'androidx.compose.ui.draw': ['clip', 'shadow', 'alpha', 'scale', 'rotate', 'drawBehind', 'drawWithContent'],
    'androidx.compose.ui.graphics': ['Color', 'Brush', 'Path', 'StrokeCap', 'StrokeJoin', 'SolidColor', 'ColorFilter', 'asImageBitmap', 'toArgb', 'graphicsLayer'],
    'androidx.compose.ui.unit': ['dp', 'sp', 'Dp'],
    'androidx.compose.ui.text.font': ['FontWeight'],
    'androidx.compose.ui.text': ['TextStyle', 'AnnotatedString', 'rememberTextMeasurer', 'drawText'],
    'androidx.compose.ui.text.style': ['TextAlign', 'TextOverflow'],
    'androidx.compose.ui.input.pointer': ['pointerInput'],
    'androidx.compose.ui.platform': ['LocalContext', 'LocalClipboardManager'],
    'androidx.compose.ui.geometry': ['Offset', 'Size', 'CornerRadius'],
    'androidx.compose.ui.graphics.drawscope': ['Stroke'],
    'androidx.compose.ui.layout': ['ContentScale'],
    'androidx.compose.animation': ['AnimatedVisibility', 'AnimatedContent', 'fadeIn', 'fadeOut', 'slideInHorizontally', 'slideOutHorizontally', 'togetherWith', 'animateColorAsState'],
    'androidx.compose.animation.core': ['tween', 'spring', 'animateFloatAsState', 'animateDpAsState'],
    'kotlinx.coroutines': ['launch', 'delay', 'withContext', 'Dispatchers'],
}
SKIP_FILES = {'Theme.kt', 'Common.kt', 'Motion.kt', 'Panel.kt', 'Splash.kt'}   # copied from the zip, which compiles
for f in files:
    if os.path.basename(f) in SKIP_FILES or os.path.basename(f).startswith('Core') or os.path.basename(f) in ('BIcons.kt', 'PmIcons.kt'): continue
    s = clean[f]
    imps = re.findall(r'^\s*import\s+([\w.]+\*?)', text[f], re.M)
    wild = {i[:-2] for i in imps if i.endswith('.*')}
    exact = set(imps)
    for pkg, names in PKG.items():
        for n in names:
            if (pkg in wild) or (pkg + '.' + n in exact): continue
            # used as a call, an extension (.name), a type or an object
            if re.search(r'(?<![\w])(?:\.)?' + re.escape(n) + r'\b\s*[(.{:<]|\.' + re.escape(n) + r'\b|\b' + re.escape(n) + r'\b\s*(?:\)|,|=)', s):
                # defined in the project? then fine
                if n in sigs or n in objects or n in enums: continue
                # it must actually be a use, not a word in code like a parameter name: require call or Modifier-style use
                if re.search(r'(?<![\w.])' + re.escape(n) + r'\s*\(|\.' + re.escape(n) + r'\b\s*[({]?|\b' + re.escape(n) + r'\.\w', s):
                    if n in ('size', 'height', 'width', 'padding', 'offset', 'scale', 'alpha', 'launch', 'delay') :
                        # these also appear as plain property or variable names; only flag a Modifier-style call
                        if not re.search(r'\.' + n + r'\s*\(', s): continue
                    bad(f, 0, f'uses "{n}" but neither {pkg}.{n} nor {pkg}.* is imported')
    # delegates
    if re.search(r'\bby\s+(?:remember|mutableStateOf|mutableIntStateOf|mutableFloatStateOf|mutableDoubleStateOf|animate\w+AsState|rememberSaveable)|\bby\s+\w+\.\w+\s*$', s, re.M):
        if 'androidx.compose.runtime' not in wild and 'androidx.compose.runtime.getValue' not in exact: bad(f, 0, 'uses "by" delegate but getValue is not imported')
        if re.search(r'\bvar\s+\w+(?::\s*[\w<>?]+)?\s+by\b', s) and 'androidx.compose.runtime' not in wild and 'androidx.compose.runtime.setValue' not in exact: bad(f, 0, 'var "by" delegate but setValue is not imported')

# ---------------------------------------------------------------- 6. duplicate public top-level names
tops = {}
for f, s in clean.items():
    depth = 0; i = 0
    # top-level = brace depth 0
    flat = []
    for ch in s:
        if ch == '{': depth += 1; flat.append(' ' if depth > 1 or True else ch)
        elif ch == '}': flat.append(' '); depth -= 1
        else: flat.append(ch if depth == 0 else (' ' if ch != '\n' else '\n'))
    fl = ''.join(flat)
    for m in re.finditer(r'^(?!\s*private)(?:\s*(?:@\w+(?:\([^)]*\))?\s*)*)(?:internal\s+|public\s+|inline\s+|data\s+|enum\s+|sealed\s+|open\s+|const\s+|abstract\s+)*(fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?,*]+\.)?|class\s+|object\s+|interface\s+|val\s+|var\s+)(\w+)', fl, re.M):
        kind = m.group(1).split()[0]
        key = m.group(2)
        # extension functions on different receivers may share a name
        recv = re.match(r'fun\s+(?:<[^>]*>\s*)?([\w.<>?,*]+)\.', m.group(1))
        tops.setdefault((key, recv.group(1) if recv else ''), []).append((f, m.start(), kind))
for (n, r), lst in tops.items():
    if len(lst) > 1:
        kinds = {k for _, _, k in lst}
        # overloads of functions are legal when parameter lists differ; report only non-functions
        if kinds != {'fun'}: bad(lst[0][0], lst[0][1], f'"{n}" is declared {len(lst)} times at top level ({", ".join(os.path.basename(a) for a, _, _ in lst)})')

for p in problems: print(p)
print(f'\n{len(problems)} finding(s) across {len(files)} files')
sys.exit(1 if problems else 0)
