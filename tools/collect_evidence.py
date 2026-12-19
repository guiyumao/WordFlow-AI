"""Collect every number quoted in the delivery document straight from build artefacts.

Any figure in the report that cannot be produced here must be marked as unverified.
Run: python tools/collect_evidence.py
"""
import glob
import io
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out = {}


def read(p):
    with io.open(os.path.join(ROOT, p), encoding='utf-8') as f:
        return f.read()


# ---------- JVM unit tests ----------
unit = {'total': 0, 'fail': 0, 'classes': {}}
for p in glob.glob(os.path.join(ROOT, 'app/build/test-results/testDebugUnitTest/TEST-*.xml')):
    s = io.open(p, encoding='utf-8').read()
    m = re.search(r'tests="(\d+)" skipped="(\d+)" failures="(\d+)" errors="(\d+)"', s)
    if not m:
        continue
    name = os.path.basename(p)[5:-4].split('.')[-1]
    unit['total'] += int(m.group(1))
    unit['fail'] += int(m.group(3)) + int(m.group(4))
    unit['classes'][name] = int(m.group(1))
out['unit_tests'] = unit

# ---------- instrumented ----------
instr = {'total': 0, 'fail': 0, 'skip': 0, 'skipped_names': []}
ip = os.path.join(ROOT, 'evidence/WF-VNEXT/android/instrumented-full-suite.xml')
if os.path.exists(ip):
    s = io.open(ip, encoding='utf-8').read()
    m = re.search(r'tests="(\d+)" failures="(\d+)" errors="(\d+)" skipped="(\d+)"', s)
    if m:
        instr['total'] = int(m.group(1))
        instr['fail'] = int(m.group(2)) + int(m.group(3))
        instr['skip'] = int(m.group(4))
    instr['skipped_names'] = re.findall(
        r'<testcase name="([^"]+)"[^>]*>\s*<skipped', s)
out['instrumented'] = instr

# ---------- lint ----------
lint = {'total': 0, 'error': 0, 'top': []}
lp = os.path.join(ROOT, 'evidence/WF-VNEXT/android/lint-results-debug.sarif')
if os.path.exists(lp):
    d = json.load(io.open(lp, encoding='utf-8'))
    res = d['runs'][0]['results']
    lint['total'] = len(res)
    lint['error'] = sum(1 for r in res if r.get('level') == 'error')
    from collections import Counter
    lint['top'] = Counter(r['ruleId'] for r in res).most_common(10)
out['lint'] = lint

# ---------- backend pytest ----------
pt = os.path.join(ROOT, 'evidence/WF-VNEXT/backend/pytest.txt')
if os.path.exists(pt):
    tail = io.open(pt, encoding='utf-8').read().strip().splitlines()
    out['pytest_tail'] = tail[-3:] if tail else []

# ---------- seed resources (counted from source, not from prose) ----------
seed_v = read('app/src/main/java/com/myapp/myapplication/data/local/db/VocabularySeedData.java')
seed_e = read('app/src/main/java/com/myapp/myapplication/data/local/db/ExamSeedData.java')
out['resources'] = {
    'words': len(re.findall(r'insertWordWithDetails\(wordDao,', seed_v)),
    'senses': seed_v.count('new WordSenseEntity'),
    'examples': seed_v.count('new WordExampleEntity'),
    'pack_links': seed_v.count('packLinks.add'),
    'packs': seed_v.count('new VocabularyPackEntity('),
    'papers': seed_e.count('new ExamPaperEntity('),
    'questions': seed_e.count('new ExamDtos.QuestionPayload()'),
    'verified_official': len(re.findall(r'VERIFIED_OFFICIAL', seed_e)),
}
audio = 0
for f in glob.glob(os.path.join(ROOT, 'app/src/main/res/raw*')):
    audio += len([x for x in os.listdir(f) if x.endswith(('.mp3', '.m4a', '.wav', '.ogg'))])
out['resources']['audio_files'] = audio

# ---------- docs / evidence inventory ----------
out['docs'] = sorted(os.path.basename(p) for p in
                     glob.glob(os.path.join(ROOT, 'docs/vnext/*.md')))
ev = []
for dirpath, _, files in os.walk(os.path.join(ROOT, 'evidence/WF-VNEXT')):
    for f in files:
        ev.append(os.path.relpath(os.path.join(dirpath, f),
                                  os.path.join(ROOT, 'evidence/WF-VNEXT')).replace('\\', '/'))
out['evidence'] = sorted(ev)

# ---------- contract: 24 backend routes ----------
routes = 0
for p in glob.glob(os.path.join(ROOT, 'wordflow-backend/app/api/v1/*.py')):
    routes += len(re.findall(r'@router\.(get|post|put|delete|patch)\(',
                             io.open(p, encoding='utf-8').read()))
out['backend_routes'] = routes

dest = os.path.join(ROOT, 'evidence/WF-VNEXT/summary.json')
io.open(dest, 'w', encoding='utf-8').write(json.dumps(out, ensure_ascii=False, indent=2))
print(json.dumps(out, ensure_ascii=False, indent=2))
