#!/usr/bin/env python3
"""Lists identifiers used after a dot that the project never declares anywhere (so they must come from Kotlin, Android or Compose).
A typo such as `s.avgWatt` shows up here; the list is short enough to read. Skips the files copied from the design zip."""
import re, glob, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
files = sorted(glob.glob(ROOT + '/app/src/main/java/com/pebble/battery/*.kt'))
def strip(src):
    src = re.sub(r'/\*.*?\*/', lambda m: re.sub(r'[^\n]', ' ', m.group(0)), src, flags=re.S)
    src = re.sub(r'//[^\n]*', '', src)
    src = re.sub(r'"(?:\\.|[^"\\\n])*"', '""', src)
    return src
txt = {f: re.sub(r'^\s*(import|package)\s.*$', '', strip(open(f, encoding='utf-8').read()), flags=re.M) for f in files}
allsrc = '\n'.join(txt.values())
declared = set(re.findall(r'\b(?:val|var|fun|class|object|interface|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.<>?,*]+\.)?(\w+)', allsrc))
declared |= set(re.findall(r'\b(\w+)\s*:', allsrc))           # parameters and named arguments
declared |= set(re.findall(r'\b(\w+)\s*=(?!=)', allsrc))       # named arguments and assignments
for m in re.finditer(r'\benum\s+class\s+\w+[^{]*\{([^;}]*)', allsrc):
    declared |= set(re.findall(r'\b([A-Z]\w*)', m.group(1)))
for m in re.finditer(r'\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*->|\{\s*\(([\w\s,]+)\)\s*->|for\s*\(\(?([\w\s,]+)\)?\s+in', allsrc):
    for g in m.groups():
        if g: declared |= set(re.findall(r'\w+', g))
skip = {'Core', 'Theme', 'Common', 'Motion', 'Panel', 'Splash', 'PmIcons'}
used = {}
for f in files:
    b = os.path.basename(f)[:-3]
    if b in skip: continue
    for m in re.finditer(r'(?<![\d])\.\s*([a-zA-Z_]\w*)', txt[f]):
        n = m.group(1)
        if n not in declared: used.setdefault(n, set()).add(b)
print(len(used), 'undeclared member names')
import difflib
proj = sorted(n for n in declared if len(n) > 3)
print('\nlikely typos (undeclared, but one edit away from a project name):')
for n in sorted(used):
    if n[0].isupper() or len(n) < 4: continue
    near = [d for d in difflib.get_close_matches(n, proj, n=3, cutoff=0.8) if d != n and abs(len(d) - len(n)) <= 2]
    if near: print(f'  {n:24s} {",".join(sorted(used[n]))}   ~ {", ".join(near)}')
