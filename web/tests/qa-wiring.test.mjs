/**
 * QA wiring probes (source-level contracts that `node --test` can check without a DOM/Vue
 * runtime or a new test framework).
 *
 * `refresh-policy.test.mjs` proves the pure plan logic; these tests prove the *wiring*
 * between that plan, the real `store.ts`, the registry and the components — i.e. that a
 * rename in one file cannot silently disconnect the cross-module state sync (P0-5 / P0-6).
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {dirname, join} from 'node:path';
import {REFRESH_PLAN} from '../src/refresh-policy.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = relative => readFileSync(join(root, relative), 'utf8');

const storeTs = read('src/store.ts');
const learnerVue = read('src/Learner.vue');
const meViewVue = read('src/views/MeView.vue');
const legacyToolsVue = read('src/views/LegacyToolsView.vue');
const wordStudyVue = read('src/views/WordStudyView.vue');
const p16Vue = read('src/P16.vue');
const p14Vue = read('src/P14.vue');

test('every loader named in REFRESH_PLAN exists on the real store', () => {
  const names = new Set(Object.values(REFRESH_PLAN).flat());
  assert.ok(names.size >= 3);
  for (const name of names) {
    assert.match(storeTs, new RegExp(`async\\s+${name}\\s*\\(`), `${name} missing on store.ts`);
    assert.match(storeTs, new RegExp(`\\b${name}\\s*\\(\\s*\\)\\s*:\\s*Promise`), `${name} missing on LearnerStore`);
  }
  assert.match(storeTs, /refreshAfterStudy\s*\([^)]*\)\s*:\s*Promise/, 'refreshAfterStudy not declared');
  assert.match(storeTs, /runRefreshPlan\s*\(\s*store\s*,\s*kind\s*\)/, 'store must delegate to runRefreshPlan');
});

test('the four entry surfaces are derived from the registry, not hand-written arrays', () => {
  assert.match(learnerVue, /import\s*\{[^}]*navItems[^}]*\}\s*from\s*'\.\/modules'/, 'Learner.vue');
  assert.match(learnerVue, /const NAV\b[^=]*=\s*navItems\(\)/, 'Learner NAV must come from navItems()');
  assert.doesNotMatch(learnerVue, /label:\s*'首页'/, 'Learner.vue still hard-codes nav items');

  assert.match(meViewVue, /import\s*\{[^}]*toolEntries[^}]*\}\s*from\s*'\.\.\/modules'/, 'MeView.vue');
  assert.match(meViewVue, /const TOOLS\b[^=]*=\s*toolEntries\(\)/, 'MeView TOOLS must come from toolEntries()');
  assert.doesNotMatch(meViewVue, /testid:\s*'tool-p14'/, 'MeView.vue still hard-codes tool entries');

  assert.match(legacyToolsVue, /import\s*\{[^}]*legacyMeta[^}]*toolSwitchItems[^}]*\}\s*from\s*'\.\.\/modules'/);
  assert.match(legacyToolsVue, /const META\s*=\s*legacyMeta\(\)/);
  assert.match(legacyToolsVue, /TOOL_SWITCH[^=]*=\s*toolSwitchItems\(\)/);
  assert.doesNotMatch(legacyToolsVue, /eyebrow:\s*'P14 · LEARNING ANALYTICS'/, 'LegacyToolsView still hard-codes META');

  assert.match(storeTs, /import\s*\{[^}]*navItems[^}]*\}\s*from\s*'\.\/modules'/, 'store.ts registry import');
  assert.match(storeTs, /const VIEWS[^=]*=\s*\[\.\.\.navItems\(\)/, 'VIEWS must derive from navItems()');
  assert.match(storeTs, /const TOOLS[^=]*=\s*legacyToolKeys\(\)/, 'TOOLS must derive from legacyToolKeys()');
  assert.match(storeTs, /return DEFAULT_LEGACY_TOOL;/, 'fallback tool must come from the registry');
  assert.doesNotMatch(storeTs, /const VIEWS[^=]*=\s*\['home'/, 'store.ts still hard-codes VIEWS');
});

test('refreshAfterStudy is only wired behind successful mutations', () => {
  // WordStudyView: rating success -> refresh('review'); no bare loadStats/loadPacks left there.
  assert.match(wordStudyVue, /store\.refreshAfterStudy\('review'\)/);
  assert.equal((wordStudyVue.match(/refreshAfterStudy\(/g) || []).length, 1);

  // store.checkIn: refresh happens inside the try block, after the POST resolves.
  const checkInStart = storeTs.indexOf('async checkIn()');
  const checkInEnd = storeTs.indexOf('stats: null,', checkInStart);
  assert.ok(checkInStart > 0 && checkInEnd > checkInStart, 'checkIn block not found');
  const checkInBlock = storeTs.slice(checkInStart, checkInEnd);
  const postAt = checkInBlock.indexOf("'/checkins/today");
  const refreshAt = checkInBlock.indexOf("refreshAfterStudy('checkin')");
  const catchAt = checkInBlock.indexOf('} catch (error)');
  assert.ok(postAt > 0 && refreshAt > postAt, 'checkIn must refresh after the POST resolves');
  assert.ok(catchAt > refreshAt, 'checkIn refresh must stay inside the success path, before catch');
});

test('P16 reports every successful mutation and the host refreshes the shared store', () => {
  const reviewEmits = p16Vue.match(/emit\('changed',\{reason:'review'\}\)/g) || [];
  const contentEmits = p16Vue.match(/emit\('changed',\{reason:'content'\}\)/g) || [];
  assert.equal(reviewEmits.length, 1, 'rate() must emit exactly one review change');
  assert.equal(contentEmits.length, 4, 'sentence/note create+delete must each emit a content change');
  // Every write call in P16 is one of the five mutations that emit (1 POST + 2 PUT + 2 DELETE).
  const writes = p16Vue.match(/'(POST|PUT|DELETE)'/g) || [];
  assert.equal(writes.length, 5, 'unexpected write call count in P16.vue');
  // Emits must not appear in a catch branch: each emit is preceded by its await api in the try.
  for (const marker of ["emit('changed',{reason:'review'})", "emit('changed',{reason:'content'})"]) {
    const positions = [];
    let idx = p16Vue.indexOf(marker);
    while (idx !== -1) { positions.push(idx); idx = p16Vue.indexOf(marker, idx + 1); }
    for (const pos of positions) {
      const before = p16Vue.slice(Math.max(0, pos - 900), pos);
      assert.ok(before.lastIndexOf('await api') > before.lastIndexOf('catch'), marker + ' emitted outside try');
    }
  }

  assert.match(legacyToolsVue, /@changed="onP16Changed"/, 'P16 changed event must be wired in the host');
  assert.match(legacyToolsVue, /function onP16Changed\(payload:\s*\{reason:\s*'review'\s*\|\s*'content'\}\)/);
  assert.match(legacyToolsVue, /refreshAfterStudy\(payload\.reason === 'review' \? 'p16-review' : 'p16-content'\)/);
});

test('P1-2 empty-state copy mentions the three real study actions and keeps the testid', () => {
  assert.match(p14Vue, /data-testid="p14-empty"/);
  const node = p14Vue.slice(p14Vue.indexOf('data-testid="p14-empty"'));
  const copy = node.slice(0, node.indexOf('</p>'));
  for (const cue of ['背词评分', '签到', '场景练习']) {
    assert.ok(copy.includes(cue), 'P14 empty state should mention ' + cue);
  }
  assert.ok(copy.includes('查看最近 7 天'), 'existing empty-state button must be preserved');
});
