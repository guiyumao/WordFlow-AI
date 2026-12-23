#!/usr/bin/env node
/**
 * Independent QA e2e for the WordFlow UI phase-2 legacy tools skin
 * (P11-P14, P16 personal, records + tool switch + my-page entries).
 *
 * Runs ONLY against the isolated preview (frontend 4199 / backend 8039).
 * The P12 scene is seeded through the real P12 HTTP API into the isolated
 * `.workbuddy/preview-ui-p1/p12_data` store using docs/acceptance/P12/test-media.
 * Never prints passwords/tokens. Never edits production sources.
 *
 * Usage: node web/tests/ui-redesign-p2-qa.e2e.mjs
 * Output: outputs/ui-redesign-p2/qa-results.json + qa-screenshots/*.png
 */
import fs from 'node:fs';
import path from 'node:path';
import {execFileSync} from 'node:child_process';
import {createRequire} from 'node:module';

const require = createRequire(import.meta.url);
const ROOT = process.env.WF_ROOT || 'C:/Users/wdx/AndroidStudioProjects/WordFlow-AI-P9';
const BASE = process.env.WF_BASE || 'http://127.0.0.1:4199';
const API = process.env.WF_API || 'http://127.0.0.1:8039/api/v1';
const PASSWORD = process.env.WF_PASSWORD || 'Wordflow#2026';
const USER = process.env.WF_USER || 'student_wf';
const CHROME = process.env.CHROMIUM_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const OUT = path.join(ROOT, 'outputs/ui-redesign-p2');
const SHOTS = path.join(OUT, 'qa-screenshots');
const OUTJSON = path.join(OUT, 'qa-results.json');
fs.mkdirSync(SHOTS, {recursive: true});

function loadPlaywright() {
  const candidates = [
    process.env.WF_PLAYWRIGHT,
    'C:/Users/wdx/node_modules/playwright',
    'C:/Users/wdx/AndroidStudioProjects/P9-QA/node_modules/playwright',
    path.join(ROOT, 'web/node_modules/playwright'),
    'playwright',
  ].filter(Boolean);
  for (const c of candidates) {
    try {
      const mod = require(c);
      if (mod && mod.chromium) return mod;
    } catch { /* next */ }
  }
  throw new Error('playwright not found');
}
const {chromium} = loadPlaywright();

const sleep = ms => new Promise(r => setTimeout(r, ms));
const rows = [];
function rec(id, status, detail = '') {
  const row = {id, status, detail: String(detail).replace(/\s+/g, ' ').slice(0, 620)};
  rows.push(row);
  console.log(`${row.status.padEnd(5)} | ${id} | ${row.detail}`);
  return row;
}
function chk(id, cond, detail = '') {
  rec(id, cond ? 'PASS' : 'FAIL', detail);
  return !!cond;
}
const shot = name => path.join(SHOTS, name + '.png');
const px = v => parseFloat(String(v)) || 0;

/* ================================================================== static checks */
function staticChecks() {
  const pkg = JSON.parse(fs.readFileSync(path.join(ROOT, 'web/package.json'), 'utf8'));
  const deps = Object.keys(pkg.dependencies || {}).sort();
  const devDeps = Object.keys(pkg.devDependencies || {}).sort();
  const expectedDeps = ['vue'];
  const expectedDev = ['@types/node', '@vitejs/plugin-vue', 'typescript', 'vite', 'vue-tsc'];
  const depsOk = JSON.stringify(deps) === JSON.stringify(expectedDeps) &&
    JSON.stringify(devDeps) === JSON.stringify(expectedDev) &&
    pkg.dependencies.vue === '3.5.24' && pkg.devDependencies.vite === '7.2.2' && pkg.devDependencies['vue-tsc'] === '3.1.3';
  chk('QA-A1-package-deps', depsOk, `deps=${deps.join(',')} devDeps=${devDeps.join(',')} scripts=${Object.keys(pkg.scripts || {}).join(',')}`);

  // No external CDN / font / animation library references in web shell sources.
  const files = ['web/index.html'];
  const walk = dir => {
    for (const name of fs.readdirSync(path.join(ROOT, dir))) {
      const rel = dir + '/' + name;
      const st = fs.statSync(path.join(ROOT, rel));
      if (st.isDirectory()) walk(rel);
      else if (/\.(vue|ts|css|mjs|html)$/.test(name)) files.push(rel);
    }
  };
  walk('web/src');
  const extHits = [];
  for (const f of files) {
    const text = fs.readFileSync(path.join(ROOT, f), 'utf8');
    const re = /(?:https?:)?\/\/[a-z0-9.-]+\.[a-z]{2,}[^\s"'`)]*/gi;
    let m;
    while ((m = re.exec(text))) {
      const url = m[0];
      if (/www\.w3\.org\/2000\/svg/i.test(url) || /127\.0\.0\.1|localhost/.test(url)) continue;
      if (/commons\.wikimedia\.org|creativecommons\.org/.test(url)) continue; // license attribution strings (if any)
      extHits.push(`${f}: ${url.slice(0, 80)}`);
    }
    if (/@import\s+url\(\s*['"]?https?:/i.test(text)) extHits.push(`${f}: @import url(http...)`);
  }
  chk('QA-A2-no-external-assets', extHits.length === 0, extHits.length ? extHits.slice(0, 8).join(' | ') : `scanned ${files.length} files, no CDN/font/http asset refs`);

  // design.css / theme.css must not have been modified during phase 2 (p2 edits start 2026-12-23 08:2x).
  const p2Start = new Date('2026-12-23T08:00:00+08:00').getTime();
  const mt = rel => fs.statSync(path.join(ROOT, rel)).mtimeMs;
  const designM = mt('web/src/design.css'), themeM = mt('web/src/theme.css');
  const legacyM = mt('web/src/legacy-skin.css');
  chk('QA-A3-design-theme-untouched',
    designM < p2Start && themeM < p2Start && legacyM >= p2Start,
    `design.css=${new Date(designM).toISOString()} theme.css=${new Date(themeM).toISOString()} legacy-skin.css=${new Date(legacyM).toISOString()}`);

  // legacy-skin.css selectors must all be scoped under .wf-legacy-skin (or body:has(.wf-legacy-skin)).
  const legacyCss = fs.readFileSync(path.join(ROOT, 'web/src/legacy-skin.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
  const badScopes = [];
  const ruleRe = /([^{}]+)\{/g;
  let rm;
  while ((rm = ruleRe.exec(legacyCss))) {
    let prelude = rm[1].trim();
    if (!prelude || prelude.startsWith('@')) continue;
    for (const sel of prelude.split(',')) {
      const s = sel.trim();
      if (!s) continue;
      if (!s.includes('.wf-legacy-skin')) badScopes.push(s.slice(0, 60));
    }
  }
  const oldTokens = /#1e5aa8|#163b65|#1d2a3a|#c9a227|#2659a5|rgb\(\s*30\s*,\s*90\s*,\s*168|rgb\(\s*22\s*,\s*59\s*,\s*101/gi;
  const sourceHits = [];
  for (const rel of ['web/src/legacy-skin.css', 'web/src/P11.vue', 'web/src/P12.vue', 'web/src/P13.vue', 'web/src/P14.vue', 'web/src/P16.vue', 'web/src/views/LegacyToolsView.vue']) {
    const t = fs.readFileSync(path.join(ROOT, rel), 'utf8');
    const m = t.match(oldTokens);
    if (m) sourceHits.push(`${rel}:${m.length}`);
  }
  chk('QA-A7-legacy-scope-isolation', badScopes.length === 0,
    badScopes.length ? `unscoped selectors: ${badScopes.slice(0, 6).join(' ; ')}` : 'all legacy-skin selectors scoped to .wf-legacy-skin / body:has');
  chk('QA-A8-old-colors-source-scan', sourceHits.length === 0,
    sourceHits.length ? sourceHits.join(', ') : 'no legacy blue/gold hardcoded tokens in legacy-skin + P11-P16 + LegacyToolsView');

  // Old E2E scripts syntax.
  const oldScripts = ['web/tests/p11-real-backend.mjs', 'web/tests/p12-real-backend.mjs', 'web/tests/p12-capture-stages.mjs', 'web/tests/p13p14-real-backend.mjs', 'web/tests/p15-web.mjs', 'web/tests/ui-redesign-p1.e2e.mjs', 'web/src/admin-gate.mjs'];
  const syntaxBad = [];
  for (const s of oldScripts) {
    try { execFileSync(process.execPath, ['--check', path.join(ROOT, s)], {stdio: 'pipe'}); }
    catch (e) { syntaxBad.push(s); }
  }
  chk('QA-A5-old-e2e-syntax', syntaxBad.length === 0, syntaxBad.length ? syntaxBad.join(',') : `${oldScripts.length} scripts node --check OK`);

  // p1 QA script untouched by phase 2 (mtime before p2 edits / p1 results).
  const p1M = mt('web/tests/ui-redesign-p1.e2e.mjs');
  const p1ResultM = mt('outputs/ui-redesign-p2/qa-p1-original-results.json');
  chk('QA-A6-p1-script-untouched', p1M < p2Start && p1M < p1ResultM,
    `ui-redesign-p1.e2e.mjs=${new Date(p1M).toISOString()} < p2 start; backup orig results=${new Date(p1ResultM).toISOString()}`);

  // Static token contrast table for states not rendered with the current isolated data
  // (P14 heatcells 5 levels, P13 lookup/passage/qnav marks, P12 chips/masked, P11 tags, P16 tags/danger).
  const hexToRgb = hex => {
    const h = hex.replace('#', '');
    const full = h.length === 3 ? h.split('').map(c => c + c).join('') : h;
    return [parseInt(full.slice(0, 2), 16), parseInt(full.slice(2, 4), 16), parseInt(full.slice(4, 6), 16)];
  };
  const lum = ([r, g, b]) => {
    const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
    return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
  };
  const ratio = (fg, bg) => {
    const l1 = lum(hexToRgb(fg)), l2 = lum(hexToRgb(bg));
    return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
  };
  const p14src = fs.readFileSync(path.join(ROOT, 'web/src/P14.vue'), 'utf8');
  const lv = {};
  for (const m of p14src.matchAll(/\.lv(\d)\{background:(#[0-9a-fA-F]{6})\}/g)) lv[m[1]] = m[2];
  const pairs = [
    ['P14-heat-lv0', '#20372a', lv[0]], ['P14-heat-lv1', '#20372a', lv[1]], ['P14-heat-lv2', '#20372a', lv[2]],
    ['P14-heat-lv3', '#20372a', lv[3]], ['P14-heat-lv4', '#20372a', lv[4]],
    ['P13-lookup', '#20372a', '#f1f7f1'], ['P13-passage', '#20372a', '#ffffff'],
    ['P13-qnav-marked', '#8a5a20', '#fbf1e3'], ['P13-qnav-answered', '#3f6650', '#e8f2e8'], ['P13-qnav-normal', '#3d5446', '#ffffff'],
    ['P12-chip', '#3f6650', '#e8f2e8'], ['P12-chip-test', '#8a5a20', '#fbf1e3'], ['P12-chip-warn', '#7a4a1c', '#fbeee0'],
    ['P12-masked', '#20372a', '#ffffff'], ['P12-hint', '#6b4a12', '#fbf1e3'],
    ['P11-tag', '#3f6650', '#f1f7f1'], ['P11-tag-ghost', '#596d61', '#f4f6f1'], ['P11-primary-btn', '#ffffff', '#507d61'],
    ['P16-tag', '#3f6650', '#ffffff'], ['P16-danger', '#8c3a26', '#fbede8'], ['P16-rate-hard', '#8a5a20', '#fbf1e3'], ['P16-rate-easy', '#3f6650', '#e8f2e8'],
    ['muted-on-white', '#596d61', '#ffffff'], ['muted-on-bg', '#596d61', '#f7f8f2'], ['body-ink-on-bg', '#20372a', '#f7f8f2'],
    ['alert-danger', '#8c3a26', '#fbede8'], ['success', '#3f6650', '#e8f2e8'],
  ].filter(([, , bg]) => !!bg);
  const pairResults = pairs.map(([name, fg, bg]) => ({name, fg, bg, ratio: Math.round(ratio(fg, bg) * 100) / 100}));
  const pairFails = pairResults.filter(p => p.ratio < 4.5);
  const worst = pairResults.slice().sort((a, b) => a.ratio - b.ratio).slice(0, 4).map(p => `${p.name}=${p.ratio}`);
  chk('QA-A10-static-contrast-tokens', pairFails.length === 0,
    pairFails.length ? pairFails.map(p => `${p.name}=${p.ratio}`).join(', ') : `AA>=4.5 for ${pairResults.length} token pairs; lowest: ${worst.join(', ')}`);

  // Bundle reproducibility: dist files + served preview html.
  const distDir = path.join(ROOT, 'web/dist/assets');
  const filesInDist = fs.readdirSync(distDir).filter(f => /^index-.*\.(js|css)$/.test(f)).sort();
  const html = fs.readFileSync(path.join(ROOT, 'web/dist/index.html'), 'utf8');
  return {filesInDist, html, pkg};
}

/* ================================================================== browser helpers */
function attach(page, bag) {
  page.on('pageerror', err => bag.pageErrors.push(String(err && err.message || err).slice(0, 240)));
  page.on('console', msg => {
    if (msg.type() === 'error') bag.consoleErrors.push(msg.text().slice(0, 300));
  });
  page.on('response', res => {
    const url = res.url();
    if (!url.includes('/api/v1/')) return;
    const short = url.replace(BASE, '').replace('http://127.0.0.1:8039', '');
    bag.api.push({method: res.request().method(), url: short, status: res.status()});
    if (res.status() >= 400) bag.httpFails.push({method: res.request().method(), url: short.slice(0, 160), status: res.status()});
  });
  page.on('requestfailed', req => {
    if (req.url().includes('/api/v1/')) bag.reqFails.push({url: req.url().replace(BASE, '').slice(0, 140), err: String(req.failure()?.errorText || '').slice(0, 80)});
  });
}
function newBag() { return {pageErrors: [], consoleErrors: [], api: [], httpFails: [], reqFails: []}; }

async function newSession(browser, opts = {}) {
  const context = await browser.newContext({
    viewport: opts.viewport || {width: 1440, height: 900},
    locale: 'zh-CN',
    hasTouch: !!opts.hasTouch,
    reducedMotion: opts.reducedMotion || 'no-preference',
  });
  const page = await context.newPage();
  const bag = newBag();
  attach(page, bag);
  return {context, page, bag};
}

async function loginUI(page) {
  await page.goto(BASE + '/login', {waitUntil: 'domcontentloaded'});
  await page.waitForSelector('input[name="username"]', {timeout: 20000});
  await page.fill('input[name="username"]', USER);
  await page.fill('input[name="password"]', PASSWORD);
  await page.click('button.primary.full');
  await page.waitForSelector('main.wf-shell', {timeout: 30000});
  await page.waitForSelector('[data-testid="nav-me"]', {state: 'attached', timeout: 15000});
  await page.waitForTimeout(700);
}

async function clickMe(page) {
  const loc = page.locator('[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible').first();
  await loc.click();
  await page.waitForFunction(() => {
    const h = document.querySelector('.wf-page-head h1');
    return h && (h.textContent || '').trim() === '我的';
  }, {timeout: 15000});
  await page.waitForSelector('[data-testid="tool-p11"]', {timeout: 15000});
  await page.waitForTimeout(250);
}

const TOOLS = [
  {key: 'p11', entry: 'tool-p11', switchId: 'legacy-tool-p11', anchor: 'section.p11', h1: '智能计划 P11', inner: '.p11 > .study-welcome'},
  {key: 'p12', entry: 'tool-p12', switchId: 'legacy-tool-p12', anchor: 'section.p12', h1: '语境媒体 P12', inner: '.p12-head > div'},
  {key: 'p13', entry: 'tool-p13', switchId: 'legacy-tool-p13', anchor: '[data-testid="p13"]', h1: '考试读写 P13', inner: '.p13head > div'},
  {key: 'p14', entry: 'tool-p14', switchId: 'legacy-tool-p14', anchor: '[data-testid="p14"]', h1: '学习分析 P14', inner: '.p14head > div'},
  {key: 'p16-personal', entry: 'tool-personal', switchId: 'legacy-tool-p16-personal', anchor: 'section.p16', h1: '句库与笔记', inner: '.p16-head > div'},
  {key: 'records', entry: 'tool-records', switchId: 'legacy-tool-records', anchor: 'section.wf-card', h1: '学习记录', inner: null},
];

async function openToolFromMe(page, tool) {
  await page.locator(`[data-testid="${tool.entry}"]:visible`).click();
  await page.waitForSelector(`.wf-legacy-skin ${tool.anchor}`, {state: 'visible', timeout: 20000});
  await page.waitForFunction(expected => {
    const h = document.querySelector('.wf-legacy-skin .wf-page-head h1');
    return h && (h.textContent || '').trim() === expected;
  }, tool.h1, {timeout: 15000});
  await page.waitForTimeout(550);
}

async function backToMe(page) {
  await page.locator('[data-testid="legacy-back"]:visible').click();
  await page.waitForFunction(() => {
    const h = document.querySelector('.wf-page-head h1');
    return h && (h.textContent || '').trim() === '我的';
  }, {timeout: 15000});
  await page.waitForSelector('[data-testid="tool-p11"]', {timeout: 15000});
  await page.waitForTimeout(200);
}

/** Full in-page visual audit on a legacy tool page. */
async function auditLegacy(page, tool, opts = {}) {
  return await page.evaluate(({innerSel, withContrast}) => {
    const root = document.querySelector('.wf-legacy-skin');
    if (!root) return {error: 'no .wf-legacy-skin root'};
    const isClipped = el => {
      let n = el;
      while (n && n !== document.documentElement) {
        const cs = getComputedStyle(n);
        if (cs.clipPath && cs.clipPath !== 'none') return true;
        if ((cs.overflow === 'hidden' || cs.overflow === 'clip') && (n.offsetWidth <= 1 || n.offsetHeight <= 1)) return true;
        n = n.parentElement;
      }
      return false;
    };
    const visible = el => {
      const cs = getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || Number(cs.opacity) === 0) return false;
      const r = el.getBoundingClientRect();
      if (r.width <= 1.5 || r.height <= 1.5) return false;
      return !isClipped(el);
    };
    const parseColor = str => {
      const m = String(str).match(/rgba?\(\s*([\d.]+)[,\s]+([\d.]+)[,\s]+([\d.]+)(?:[,/\s]+([\d.]+))?\s*\)/);
      if (!m) return null;
      return [+m[1], +m[2], +m[3], m[4] === undefined ? 1 : +m[4]];
    };
    const blend = (fg, bg) => {
      const a = fg[3] === undefined ? 1 : fg[3];
      return [fg[0] * a + bg[0] * (1 - a), fg[1] * a + bg[1] * (1 - a), fg[2] * a + bg[2] * (1 - a), 1];
    };
    const bgOf = el => {
      const chain = [];
      let n = el;
      let gradient = false;
      while (n && n !== document.documentElement) {
        const cs = getComputedStyle(n);
        if (cs.backgroundImage && cs.backgroundImage !== 'none') gradient = true;
        const c = parseColor(cs.backgroundColor);
        if (c && c[3] > 0.004) chain.push(c);
        n = n.parentElement;
      }
      let bg = [255, 255, 255, 1];
      for (let i = chain.length - 1; i >= 0; i--) bg = blend(chain[i], bg);
      return {bg, gradient};
    };
    const lum = ([r, g, b]) => {
      const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
      return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
    };
    const contrast = (fg, bg) => {
      const l1 = lum(fg), l2 = lum(bg);
      return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    };
    const label = el => {
      const cls = typeof el.className === 'string' ? el.className.trim().split(/\s+/).slice(0, 2).join('.') : '';
      const tid = el.getAttribute('data-testid');
      return el.tagName.toLowerCase() + (cls ? '.' + cls : '') + (tid ? `[${tid}]` : '');
    };

    const h1s = [...document.querySelectorAll('h1')].filter(visible);
    const h1Info = h1s.map(h => ({text: (h.textContent || '').trim().slice(0, 40), cls: label(h)}));

    let innerInfo = null;
    if (innerSel) {
      const inner = document.querySelector(innerSel);
      if (!inner) innerInfo = {exists: false};
      else {
        const cs = getComputedStyle(inner);
        const r = inner.getBoundingClientRect();
        const hidden = cs.display === 'none' || isClipped(inner) || r.width <= 1.5 || r.height <= 1.5;
        const innerH1 = inner.querySelector('h1,h2,h3');
        innerInfo = {exists: true, hidden, display: cs.display, w: Math.round(r.width * 10) / 10, h: Math.round(r.height * 10) / 10, headingTag: innerH1 ? innerH1.tagName : ''};
      }
    }

    const switchEl = root.querySelector('[data-testid="legacy-tool-switch"]');
    const switchButtons = switchEl ? [...switchEl.querySelectorAll('button')].filter(visible) : [];
    const switchCurrent = switchButtons.filter(b => b.getAttribute('aria-current') === 'page').map(b => (b.textContent || '').trim());
    const allCurrent = [...root.querySelectorAll('[aria-current="page"]')].filter(visible);

    const cardSels = ['.wf-legacy-skin .box', '.wf-legacy-skin .wf-card', '.wf-legacy-skin .p12-scene-card', '.wf-legacy-skin .p16-card', '.wf-legacy-skin .p11-metric'];
    let card = null;
    for (const sel of cardSels) {
      const el = [...document.querySelectorAll(sel)].find(visible);
      if (el) {
        const cs = getComputedStyle(el);
        card = {sel, bg: cs.backgroundColor, border: cs.borderTopColor, radius: Math.round(parseFloat(cs.borderTopLeftRadius) * 10) / 10};
        break;
      }
    }
    const primaryEl = [...root.querySelectorAll('button.primary, .primary')].find(el => visible(el) && !el.disabled);
    const primary = primaryEl ? {
      sel: label(primaryEl),
      bg: getComputedStyle(primaryEl).backgroundColor,
      color: getComputedStyle(primaryEl).color,
    } : null;

    // Old blue / gold hardcoded legacy palette audit over all visible rendered elements.
    const banned = new Set([
      'rgb(30, 90, 168)', 'rgb(22, 59, 101)', 'rgb(29, 42, 58)', 'rgb(201, 162, 39)', 'rgb(38, 89, 165)',
      'rgba(30, 90, 168, 1)', 'rgba(22, 59, 101, 1)', 'rgba(201, 162, 39, 1)',
    ]);
    const oldBlue = [];
    for (const el of root.querySelectorAll('*')) {
      if (!visible(el)) continue;
      const cs = getComputedStyle(el);
      const vals = [cs.color, cs.backgroundColor, cs.borderTopColor, cs.borderRightColor, cs.borderBottomColor, cs.borderLeftColor, cs.outlineColor];
      for (const v of vals) {
        if (banned.has(v) && oldBlue.length < 15) oldBlue.push(`${label(el)}:${v}`);
      }
    }

    // Full contrast scan for every visible element that owns direct text.
    let checked = 0, skippedDisabled = 0, skippedGradient = 0;
    const fails = [];
    const outlined = [];
    if (withContrast) {
      const all = [...root.querySelectorAll('*')];
      for (const el of all) {
        if (el.tagName === 'SCRIPT' || el.tagName === 'STYLE' || el.tagName === 'OPTION') continue;
        if (!visible(el)) continue;
        const hasText = [...el.childNodes].some(n => n.nodeType === 3 && (n.textContent || '').trim().length > 0);
        if (!hasText) continue;
        const cs = getComputedStyle(el);
        const fgRaw = parseColor(cs.color);
        if (!fgRaw) continue;
        if (el.closest('button:disabled, [aria-disabled="true"], fieldset:disabled')) { skippedDisabled++; continue; }
        const {bg, gradient} = bgOf(el);
        if (gradient) { skippedGradient++; continue; }
        // Effective opacity (whole-element opacity blends fg and bg toward the backdrop).
        let opacity = 1, n = el;
        while (n && n !== document.documentElement) { const o = Number(getComputedStyle(n).opacity); if (!Number.isNaN(o)) opacity *= o; n = n.parentElement; }
        let fg = [fgRaw[0], fgRaw[1], fgRaw[2], fgRaw[3] * opacity];
        const size = parseFloat(cs.fontSize);
        const weight = Number(cs.fontWeight) || 400;
        const large = size >= 24 || (size >= 18.66 && weight >= 700);
        const need = large ? 3 : 4.5;
        const r = contrast(fg, bg);
        checked++;
        if (r < need - 0.02) {
          fails.push({
            sel: label(el), text: (el.textContent || '').trim().slice(0, 24),
            color: cs.color, bg: `rgb(${bg.slice(0, 3).map(Math.round).join(', ')})`,
            ratio: Math.round(r * 100) / 100, size: Math.round(size * 10) / 10, weight, need,
          });
        }
      }
      // Focus ring sanity on focusable legacy controls (uses remapped --focus token).
      const sampleBtn = [...root.querySelectorAll('button')].find(visible);
      if (sampleBtn) {
        const cs = getComputedStyle(sampleBtn);
        outlined.push({outline: cs.outlineColor, focusVar: getComputedStyle(root).getPropertyValue('--focus').trim()});
      }
    }
    fails.sort((a, b) => a.ratio - b.ratio);

    const overflow = {
      docSW: document.documentElement.scrollWidth,
      docCW: document.documentElement.clientWidth,
      innerW: window.innerWidth,
      bodySW: document.body.scrollWidth,
      overflowed: document.documentElement.scrollWidth > window.innerWidth + 1,
    };

    const rectOf = el => { const r = el.getBoundingClientRect(); return {h: Math.round(r.height * 10) / 10, w: Math.round(r.width * 10) / 10}; };
    const switchRects = switchButtons.map(b => ({...rectOf(b), text: (b.textContent || '').trim().slice(0, 12)}));
    const tabSel = '.learner-tabs button, .tabs button, .p12-stage-tabs button, .p16-sub button';
    const tabBtns = [...root.querySelectorAll(tabSel)].filter(visible);
    const tabRects = tabBtns.map(b => ({...rectOf(b), text: (b.textContent || '').trim().slice(0, 12), current: b.getAttribute('aria-current') === 'page'}));
    const allButtons = [...root.querySelectorAll('button')].filter(b => visible(b) && !b.closest('[data-testid="legacy-tool-switch"]') && !b.matches(tabSel));
    const secRects = allButtons.map(b => ({...rectOf(b), text: (b.getAttribute('data-testid') || b.textContent || '').trim().slice(0, 16)})).filter(b => b.h >= 0 && b.w > 0);
    const bottomNav = document.querySelector('.wf-bottom-nav');
    const bottomVisible = bottomNav ? getComputedStyle(bottomNav).display !== 'none' && bottomNav.getBoundingClientRect().height > 0 : false;
    const bottomItems = bottomNav ? [...bottomNav.querySelectorAll('button')].filter(visible).map(b => rectOf(b)) : [];
    const minOf = arr => arr.length ? arr.reduce((a, b) => (b.h < a.h ? b : a)) : null;

    return {
      bodyBg: getComputedStyle(document.body).backgroundColor,
      font: getComputedStyle(root).fontFamily,
      h1: h1Info,
      inner: innerInfo,
      toolSwitch: {
        exists: !!switchEl,
        visible: !!switchEl && visible(switchEl),
        count: switchButtons.length,
        current: switchCurrent,
        currentCount: switchCurrent.length,
        rects: switchRects,
      },
      allCurrent: allCurrent.map(el => ({text: (el.textContent || '').trim().slice(0, 16), cls: label(el), bg: getComputedStyle(el).backgroundColor, color: getComputedStyle(el).color, inSwitch: !!(switchEl && switchEl.contains(el))})),
      card, primary,
      oldBlue,
      contrast: withContrast ? {checked, skippedDisabled, skippedGradient, fails: fails.slice(0, 24), failCount: fails.length, worst: fails.slice(0, 3).map(f => `${f.sel}(${f.ratio})`)} : null,
      focusSample: outlined[0] || null,
      overflow,
      targets: {
        switchMin: minOf(switchRects),
        tabsCount: tabBtns.length,
        tabsMin: minOf(tabRects),
        tabs: tabRects.slice(0, 8),
        secondaryMin: minOf(secRects),
        bottomNavVisible: bottomVisible,
        bottomMin: minOf(bottomItems),
        bottomCount: bottomItems.length,
      },
    };
  }, {innerSel: tool.inner, withContrast: !!opts.withContrast});
}

/* ================================================================== main run */
const browser = await chromium.launch({headless: true, executablePath: CHROME, args: ['--no-sandbox']});
const allBags = [];
let runMeta = {};

try {
  /* -------- A. static checks (build/bundle served hash is async so handled below) -------- */
  const st = staticChecks();
  const htmlResp = await fetch(BASE + '/');
  const servedHtml = await htmlResp.text();
  const jsMatch = servedHtml.match(/src="(\/assets\/index-[^"]+\.js)"/);
  const cssMatch = servedHtml.match(/href="(\/assets\/index-[^"]+\.css)"/);
  let bundleOk = false, bundleDetail = '';
  try {
    const distJs = st.filesInDist.find(f => f.endsWith('.js'));
    const distCss = st.filesInDist.find(f => f.endsWith('.css'));
    const jsPath = jsMatch ? jsMatch[1] : '';
    const cssPath = cssMatch ? cssMatch[1] : '';
    const crypto = await import('node:crypto');
    const hashOf = buf => crypto.createHash('sha256').update(buf).digest('hex');
    const diskJs = fs.readFileSync(path.join(ROOT, 'web/dist/assets', distJs));
    const diskCss = fs.readFileSync(path.join(ROOT, 'web/dist/assets', distCss));
    const jsResp = await fetch(BASE + jsPath);
    const cssResp = await fetch(BASE + cssPath);
    const servedJs = Buffer.from(await jsResp.arrayBuffer());
    const servedCss = Buffer.from(await cssResp.arrayBuffer());
    bundleOk = jsPath === '/assets/' + distJs && cssPath === '/assets/' + distCss &&
      jsResp.status === 200 && cssResp.status === 200 &&
      hashOf(diskJs) === hashOf(servedJs) && hashOf(diskCss) === hashOf(servedCss);
    bundleDetail = `served=${jsPath} (${servedJs.length}B) css=${cssPath} (${servedCss.length}B) sha256-js=${hashOf(diskJs).slice(0, 12)} css=${hashOf(diskCss).slice(0, 12)}`;
  } catch (e) {
    bundleDetail = 'bundle verify error: ' + String(e).slice(0, 160);
  }
  chk('QA-A4-bundle-served-hash', bundleOk, bundleDetail);

  /* ================================================================== B/C/D 1440 desktop visual audit */
  const desktop = await newSession(browser, {viewport: {width: 1440, height: 900}});
  allBags.push(desktop.bag);
  const page = desktop.page;
  await loginUI(page);
  const shellOk = await page.locator('main.wf-shell').isVisible() && await page.locator('.wf-rail').isVisible();
  chk('QA-B1-login-shell', shellOk, 'student_wf UI login -> main.wf-shell + wf-rail visible');
  await clickMe(page);
  const meInfo = await page.evaluate(() => {
    const tids = ['tool-personal', 'tool-records', 'tool-p11', 'tool-p12', 'tool-p13', 'tool-p14'];
    const entries = tids.map(id => {
      const el = document.querySelector(`[data-testid="${id}"]`);
      if (!el) return {id, exists: false};
      const r = el.getBoundingClientRect();
      return {id, exists: true, h: Math.round(r.height * 10) / 10, text: (el.textContent || '').trim().replace(/\s+/g, ' ').slice(0, 48)};
    });
    const txt = document.body.innerText;
    const h1 = [...document.querySelectorAll('.wf-page-head h1')].map(h => h.textContent.trim());
    const sw = document.documentElement.scrollWidth, iw = window.innerWidth;
    return {entries, forbidden: ['旧版界面', '留待第二阶段'].filter(s => txt.includes(s)), h1, bg: getComputedStyle(document.body).backgroundColor, sw, iw};
  });
  chk('QA-B2-me-entries',
    meInfo.entries.every(e => e.exists && e.h >= 44) && meInfo.forbidden.length === 0 && meInfo.h1.join() === '我的',
    `entries=${meInfo.entries.filter(e => e.exists).length}/6 minH=${Math.min(...meInfo.entries.map(e => e.h || 0))} forbidden=${meInfo.forbidden.join(',') || 'none'} h1=${meInfo.h1.join(',')}`);
  chk('QA-B3-me-no-old-copy-overflow', meInfo.forbidden.length === 0 && meInfo.sw <= meInfo.iw + 1,
    `forbidden=0 overflow=${meInfo.sw > meInfo.iw + 1} sw=${meInfo.sw} iw=${meInfo.iw} bg=${meInfo.bg}`);
  await page.screenshot({path: shot('1440-me'), fullPage: true});

  const toolAudit1440 = {};
  for (const tool of TOOLS) {
    await openToolFromMe(page, tool);
    const a = await auditLegacy(page, tool, {withContrast: true});
    toolAudit1440[tool.key] = a;
    const prefix = `QA-C-1440-${tool.key}`;
    chk(`${prefix}-head`, a.h1.length === 1 && a.h1[0].text === tool.h1, `visibleH1=${JSON.stringify(a.h1)}`);
    chk(`${prefix}-inner-hidden`, !tool.inner || (a.inner && a.inner.exists && a.inner.hidden),
      tool.inner ? `inner=${JSON.stringify(a.inner)}` : 'records has no inner title');
    chk(`${prefix}-switch`, a.toolSwitch.exists && a.toolSwitch.visible && a.toolSwitch.count === 6 &&
      a.toolSwitch.currentCount === 1 && a.allCurrent.filter(x => x.inSwitch).length === 1 &&
      /仅|智能计划|语境媒体|考试读写|学习分析|句库笔记|学习记录/.test(a.toolSwitch.current[0] || ''),
      `switch count=${a.toolSwitch.count} current=${JSON.stringify(a.toolSwitch.current)} currentCount=${a.toolSwitch.currentCount}`);
    const switchEl = a.allCurrent.find(x => x.inSwitch);
    const innerTab = a.allCurrent.find(x => !x.inSwitch);
    chk(`${prefix}-primary-style`,
      switchEl && switchEl.bg === 'rgb(80, 125, 97)' && switchEl.color === 'rgb(255, 255, 255)' &&
      (!a.primary || (a.primary.bg === 'rgb(80, 125, 97)' && a.primary.color === 'rgb(255, 255, 255)')) &&
      (!innerTab || (innerTab.bg === 'rgb(80, 125, 97)' && innerTab.color === 'rgb(255, 255, 255)')),
      `switchActive=${switchEl ? switchEl.bg + '/' + switchEl.color : 'none'} primary=${a.primary ? a.primary.bg + '/' + a.primary.color : 'n/a'} innerTab=${innerTab ? innerTab.bg + '/' + innerTab.color : 'n/a'}`);
    const cardOk = a.card && a.card.bg === 'rgb(255, 255, 255)' && a.card.border === 'rgb(226, 233, 223)' && a.card.radius >= 16;
    chk(`${prefix}-card`, !!cardOk, `card=${JSON.stringify(a.card)}`);
    const fontOk = /PingFang SC/i.test(a.font) && /Microsoft YaHei/i.test(a.font) && /system-ui/i.test(a.font);
    const bodyOk = a.bodyBg === 'rgb(247, 248, 242)';
    chk(`${prefix}-tokens`, fontOk && bodyOk, `bodyBg=${a.bodyBg} font=${a.font}`);
    chk(`${prefix}-oldblue`, a.oldBlue.length === 0, a.oldBlue.length ? a.oldBlue.slice(0, 6).join(' ; ') : 'no old blue/gold computed colors');
    chk(`${prefix}-contrast`, a.contrast && a.contrast.failCount === 0,
      a.contrast ? `checked=${a.contrast.checked} disabledSkipped=${a.contrast.skippedDisabled} gradientSkipped=${a.contrast.skippedGradient} fails=${a.contrast.failCount} ${a.contrast.worst.join(' ; ')}` : 'no contrast data');
    chk(`${prefix}-overflow`, a.overflow.docSW <= a.overflow.innerW + 1, `sw=${a.overflow.docSW} iw=${a.overflow.innerW}`);
    if (a.contrast && a.contrast.fails.length) runMeta.contrastFails = (runMeta.contrastFails || []).concat(a.contrast.fails.map(f => ({tool: tool.key, ...f})));

    await page.screenshot({path: shot(`1440-${tool.key}`), fullPage: true});
    await backToMe(page);
  }

  /* -------- D. tool switching + P13 note + legacy-back -------- */
  await openToolFromMe(page, TOOLS[0]); // p11
  await page.locator('[data-testid="legacy-tool-p13"]').click();
  await page.waitForSelector('.wf-legacy-skin [data-testid="p13"]', {state: 'visible', timeout: 15000});
  await page.waitForTimeout(500);
  const switched = await page.evaluate(() => ({
    h1: document.querySelector('.wf-legacy-skin .wf-page-head h1')?.textContent.trim(),
    current: [...document.querySelectorAll('.wf-legacy-skin .wf-tool-switch-item[aria-current="page"]')].map(b => b.getAttribute('data-testid')),
    innerCurrent: [...document.querySelectorAll('.wf-legacy-skin .p13 .tabs button[aria-current="page"]')].map(b => (b.textContent || '').trim()),
    note: !!document.querySelector('[data-testid="legacy-p13-speaking-note"]') && document.querySelector('[data-testid="legacy-p13-speaking-note"]').getBoundingClientRect().height > 0,
  }));
  chk('QA-D1-tool-switch-cross',
    switched.h1 === '考试读写 P13' && switched.current.join() === 'legacy-tool-p13' &&
    switched.innerCurrent.length === 1 && switched.innerCurrent[0] === '考试训练' && switched.note,
    `h1=${switched.h1} switchCurrent=${switched.current.join()}(unique=${switched.current.length === 1}) innerTab=${switched.innerCurrent.join()} p13note=${switched.note}`);
  await page.locator('[data-testid="legacy-tool-records"]').click();
  await page.waitForFunction(() => document.querySelector('.wf-legacy-skin .wf-page-head h1')?.textContent.trim() === '学习记录', {timeout: 15000});
  await page.waitForTimeout(400);
  const recSwitch = await page.evaluate(() => ({
    h1: document.querySelector('.wf-legacy-skin .wf-page-head h1')?.textContent.trim(),
    current: [...document.querySelectorAll('.wf-legacy-skin .wf-tool-switch-item[aria-current="page"]')].map(b => b.getAttribute('data-testid')),
    note: !!document.querySelector('[data-testid="legacy-p13-speaking-note"]'),
  }));
  chk('QA-D2-tool-switch-records', recSwitch.h1 === '学习记录' && recSwitch.current.join() === 'legacy-tool-records' && !recSwitch.note,
    `h1=${recSwitch.h1} current=${recSwitch.current.join()} p13note=${recSwitch.note}`);
  await backToMe(page);
  chk('QA-D3-legacy-back', await page.locator('[data-testid="tool-p11"]').isVisible(), 'legacy-back returned to 我的 entries');

  /* ================================================================== G. functional regression (real isolated backend) */
  // --- P11
  await openToolFromMe(page, TOOLS[0]);
  await page.waitForSelector('.p11 .learner-tabs', {state: 'visible', timeout: 15000});
  await page.waitForTimeout(500);
  const p11Initial = await page.evaluate(() => ({
    alerts: [...document.querySelectorAll('.p11 [role="alert"], .p11 .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 80)),
    hasPlan: !!document.querySelector('.p11 .p11-tasks'),
    hasEmptyPlan: !!document.querySelector('.p11 .box h3') && /今天还没有学习计划/.test(document.querySelector('.p11').innerText),
  }));
  const p11ApiBadBefore = desktop.bag.httpFails.filter(f => f.url.includes('/p11/'));
  chk('QA-G-p11-load', p11Initial.alerts.length === 0 && p11ApiBadBefore.length === 0,
    `noAlert=${p11Initial.alerts.length === 0} hasPlan=${p11Initial.hasPlan} noPlanState=${p11Initial.hasEmptyPlan} p11ApiFails=${p11ApiBadBefore.length}`);
  // real write through isolated backend: quick budget 5 min generates today's plan
  const genWait = page.waitForResponse(r => r.url().includes('/p11/plans/generate') && r.request().method() === 'POST', {timeout: 20000}).catch(() => null);
  await page.locator('.p11 .p11-quick button', {hasText: /^5 分钟$/}).click();
  const genResp = await genWait;
  await page.waitForTimeout(1000);
  const p11AfterGen = await page.evaluate(() => ({
    alerts: [...document.querySelectorAll('.p11 [role="alert"], .p11 .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 80)),
    hasTasks: !!document.querySelector('.p11 .p11-tasks li'),
    success: [...document.querySelectorAll('.p11 .success')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 60)),
    planText: (document.querySelector('.p11')?.innerText || '').slice(0, 120),
  }));
  chk('QA-G-p11-quick-budget', !!genResp && genResp.status() === 200 && p11AfterGen.alerts.length === 0 && (p11AfterGen.hasTasks || /今日/.test(p11AfterGen.planText)),
    `generateStatus=${genResp ? genResp.status() : 'timeout'} alerts=${p11AfterGen.alerts.length} hasTasks=${p11AfterGen.hasTasks} notice=${p11AfterGen.success.join('|').slice(0, 80)}`);
  await page.screenshot({path: shot('1440-p11-functional'), fullPage: false});
  // 4 sub tabs
  const p11Tabs = ['今日计划', '薄弱项训练', 'AI 学习教练', '学习统计'];
  const p11TabDetails = [];
  let p11TabsOk = true;
  for (const [idx, label] of p11Tabs.entries()) {
    const btn = page.locator('.p11 .learner-tabs button', {hasText: label}).first();
    await btn.click();
    await page.waitForTimeout(900);
    const info = await page.evaluate(l => {
      const nav = document.querySelector('.p11 .learner-tabs');
      const active = [...nav.querySelectorAll('button')].find(b => b.getAttribute('aria-current') === 'page');
      const alerts = [...document.querySelectorAll('.p11 [role="alert"], .p11 .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 70));
      const boxes = [...document.querySelectorAll('.p11 .box')].filter(e => e.getBoundingClientRect().height > 0).length;
      const bodyLen = document.querySelector('.p11')?.innerText.trim().length || 0;
      return {active: active ? active.textContent.trim() : '', alerts, boxes, bodyLen};
    }, label);
    const ok = info.active === label && info.alerts.length === 0 && info.boxes > 0 && info.bodyLen > 80;
    if (!ok) p11TabsOk = false;
    p11TabDetails.push(`${label}:${ok ? 'ok' : 'BAD'}(active=${info.active},boxes=${info.boxes},alerts=${info.alerts.length})`);
    if (idx === 2) await page.screenshot({path: shot('1440-p11-coach'), fullPage: false});
    if (idx === 3) await page.screenshot({path: shot('1440-p11-stats'), fullPage: false});
  }
  chk('QA-G-p11-tabs', p11TabsOk, p11TabDetails.join(' | '));
  const p11ApiBad = desktop.bag.httpFails.filter(f => f.url.includes('/p11/'));
  chk('QA-G-p11-api', p11ApiBad.length === 0,
    `p11Api=${desktop.bag.api.filter(a => a.url.includes('/p11/')).length} fails=${p11ApiBad.length} ${p11ApiBad.slice(0, 3).map(f => f.method + ' ' + f.url + ' ' + f.status).join(';')}`);
  await backToMe(page);

  // --- P12: empty state + offline panel, then seed via real API and test scene interaction
  await openToolFromMe(page, TOOLS[1]);
  await page.waitForSelector('[data-testid="p12-refresh"]', {state: 'visible', timeout: 15000});
  await page.waitForTimeout(700);
  const p12Empty = await page.evaluate(() => ({
    emptyText: [...document.querySelectorAll('.p12 .empty')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 80)),
    cards: document.querySelectorAll('.p12-scene-card').length,
    alerts: [...document.querySelectorAll('.p12 [role="alert"], .p12 .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 80)),
  }));
  chk('QA-G-p12-empty', p12Empty.cards === 0 && p12Empty.emptyText.some(t => /暂无已发布场景/.test(t)) && p12Empty.alerts.length === 0,
    `cards=${p12Empty.cards} empty=${p12Empty.emptyText.join('|').slice(0, 90)} alerts=${p12Empty.alerts.length}`);
  // offline panel toggle
  await page.locator('[data-testid="p12-offline-toggle"]').click();
  await page.waitForSelector('[data-testid="p12-offline-panel"]', {state: 'visible', timeout: 10000});
  const offOpen = await page.locator('[data-testid="p12-offline-panel"]').isVisible();
  await page.locator('[data-testid="p12-offline-toggle"]').click();
  await page.waitForTimeout(300);
  const offClosed = !(await page.locator('[data-testid="p12-offline-panel"]').count()) || !(await page.locator('[data-testid="p12-offline-panel"]').isVisible());
  chk('QA-G-p12-offline-toggle', offOpen && offClosed, `open=${offOpen} closed=${offClosed}`);
  await page.screenshot({path: shot('1440-p12-empty'), fullPage: true});

  // Seed one published P12 scene into isolated p12_data via real HTTP API (upload -> approve -> bind -> publish).
  let seedInfo = null;
  try {
    seedInfo = await seedP12Scene();
    rec('QA-G-p12-seed', 'PASS', `scene=${seedInfo.sceneId} imageAsset=${seedInfo.imageAsset} audioAsset=${seedInfo.audioAsset} publishStatus=${seedInfo.status}`);
  } catch (e) {
    rec('QA-G-p12-seed', 'FAIL', String(e && e.message || e).slice(0, 400));
  }
  if (seedInfo) {
    const sceneTestId = `p12-scene-${seedInfo.sceneId}`;
    const refreshWait = page.waitForResponse(r => r.url().includes('/p12/learn/scenes') && r.request().method() === 'GET', {timeout: 15000}).catch(() => null);
    await page.locator('[data-testid="p12-refresh"]').click();
    const rr = await refreshWait;
    await page.waitForSelector(`[data-testid="${sceneTestId}"]`, {state: 'visible', timeout: 15000});
    await page.waitForTimeout(300);
    const cardsInfo = await page.evaluate(() => ({
      cards: [...document.querySelectorAll('.p12-scene-card')].map(c => ({id: c.getAttribute('data-scene'), text: c.textContent.trim().replace(/\s+/g, ' ').slice(0, 60)})),
      chips: [...new Set([...document.querySelectorAll('.p12-scene-card .p12-chip')].map(c => getComputedStyle(c).color + '|' + getComputedStyle(c).backgroundColor))],
    }));
    await page.screenshot({path: shot('1440-p12-with-data'), fullPage: true});
    chk('QA-G-p12-loaded', cardsInfo.cards.length >= 1 && cardsInfo.cards.some(c => c.id === seedInfo.sceneId) && rr && rr.status() === 200,
      `cards=${cardsInfo.cards.length} first=${cardsInfo.cards[0] ? cardsInfo.cards[0].text : ''} refreshStatus=${rr ? rr.status() : 'timeout'} chips=${cardsInfo.chips.slice(0, 2).join(' ; ')}`);

    await page.locator(`[data-testid="${sceneTestId}"]`).click();
    await page.waitForSelector('[data-testid="p12-masked"]', {state: 'visible', timeout: 15000});
    await page.waitForTimeout(500);
    const beforeAnswer = await page.evaluate(() => {
      const masked = document.querySelector('[data-testid="p12-masked"]')?.textContent?.trim() || '';
      const stageTabs = [...document.querySelectorAll('.p12-stage-tabs button')].map(b => (b.textContent || '').trim().slice(0, 13));
      const input = !!document.querySelector('[data-testid="p12-answer-input"]');
      const revealVisible = !!document.querySelector('[data-testid="p12-reveal"]') && document.querySelector('[data-testid="p12-reveal"]').getBoundingClientRect().height > 0;
      const groupText = document.querySelector('.p12-scene')?.innerText || '';
      return {masked, stageTabs, input, revealVisible, containsAnswer: /strong\s*wind/i.test(masked), containsMask: /_{2,}/.test(masked), groupLen: groupText.length};
    });
    chk('QA-G-p12-hidden-before-answer',
      beforeAnswer.containsMask && !beforeAnswer.containsAnswer && beforeAnswer.input && !beforeAnswer.revealVisible && beforeAnswer.stageTabs.length === 4,
      `masked="${beforeAnswer.masked.slice(0, 80)}" answerLeaked=${beforeAnswer.containsAnswer} mask=${beforeAnswer.containsMask} revealVisible=${beforeAnswer.revealVisible} stageTabs=${beforeAnswer.stageTabs.length}`);

    const ansWait = page.waitForResponse(r => r.url().includes('/p12/learn/scenes/') && r.url().endsWith('/answer') && r.request().method() === 'POST', {timeout: 15000}).catch(() => null);
    await page.fill('[data-testid="p12-answer-input"]', '强风');
    await page.locator('[data-testid="p12-submit"]').click();
    const ansResp = await ansWait;
    await page.waitForSelector('[data-testid="p12-reveal"]', {state: 'visible', timeout: 15000});
    await page.waitForTimeout(700);
    const afterAnswer = await page.evaluate(() => ({
      reveal: document.querySelector('[data-testid="p12-reveal"]')?.innerText?.replace(/\s+/g, ' ').slice(0, 260) || '',
      verdict: document.querySelector('[data-testid="p12-verdict"]')?.textContent?.trim() || '',
      verdictOk: !!document.querySelector('[data-testid="p12-verdict"]')?.classList.contains('ok'),
      full: document.querySelector('[data-testid="p12-full-sentence"]')?.textContent?.trim() || '',
      mediaCards: document.querySelectorAll('.p12-media-card').length,
      alerts: [...document.querySelectorAll('.p12-scene [role="alert"], .p12-scene .alert')].filter(e => e.getBoundingClientRect().height > 0).length,
      answerStored: sessionStorage.length >= 0,
    }));
    await page.screenshot({path: shot('1440-p12-answered'), fullPage: true});
    chk('QA-G-p12-submit-reveal',
      ansResp && ansResp.status() === 200 && afterAnswer.full.toLowerCase().includes('strong wind') && afterAnswer.verdictOk && afterAnswer.alerts === 0,
      `answerStatus=${ansResp ? ansResp.status() : 'timeout'} verdict="${afterAnswer.verdict}" full="${afterAnswer.full.slice(0, 70)}" mediaCards=${afterAnswer.mediaCards} alerts=${afterAnswer.alerts}`);
    // P12 390 with data screenshot (before responsive loop creates fresh context)
    await page.setViewportSize({width: 390, height: 844});
    await page.waitForTimeout(350);
    const p12mOverflow = await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);
    await page.screenshot({path: shot('390-p12-with-data'), fullPage: false});
    await page.setViewportSize({width: 1440, height: 900});
    await page.waitForTimeout(250);
    chk('QA-G-p12-mobile-data', p12mOverflow, `390 with published scene overflow=${!p12mOverflow}`);
  }
  const p12ApiBad = desktop.bag.httpFails.filter(f => f.url.includes('/p12/'));
  chk('QA-G-p12-api', p12ApiBad.length === 0, `p12Api=${desktop.bag.api.filter(a => a.url.includes('/p12/')).length} fails=${p12ApiBad.length} ${p12ApiBad.slice(0, 3).map(f => f.method + ' ' + f.url + ' ' + f.status).join(';')}`);
  await backToMe(page);

  // --- P13: 6 tabs
  await openToolFromMe(page, TOOLS[2]);
  await page.waitForSelector('[data-testid="p13-tab-exam"]', {state: 'visible', timeout: 15000});
  await page.waitForTimeout(500);
  const p13Tabs = [
    {tid: 'p13-tab-exam', sel: '[data-testid="p13-exam"]', label: '考试训练'},
    {tid: 'p13-tab-reading', sel: '[data-testid="p13-reading"]', label: '阅读训练'},
    {tid: 'p13-tab-wrong', sel: '[data-testid="p13-wrong"]', label: '错题本'},
    {tid: 'p13-tab-writing', sel: '[data-testid="p13-writing"]', label: '写作训练'},
    {tid: 'p13-tab-speaking', sel: '[data-testid="p13-speaking"]', label: '口语训练'},
    {tid: 'p13-tab-ai', sel: '[data-testid="p13-ai"]', label: 'AI 候选题'},
  ];
  const p13Details = [];
  let p13Ok = true;
  for (const t of p13Tabs) {
    await page.locator(`[data-testid="${t.tid}"]`).click();
    await page.waitForSelector(t.sel, {state: 'visible', timeout: 10000});
    await page.waitForTimeout(800);
    const info = await page.evaluate(({tid, sel}) => {
      const btn = document.querySelector(`[data-testid="${tid}"]`);
      const sec = document.querySelector(sel);
      const alerts = [...document.querySelectorAll('.p13 [role="alert"], .p13 .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 60));
      return {
        current: btn?.getAttribute('aria-current') === 'page',
        visible: !!sec && sec.getBoundingClientRect().height > 0,
        textLen: sec ? sec.innerText.trim().length : 0,
        alerts,
        emptyTexts: sec ? [...sec.querySelectorAll('.empty')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 60)) : [],
        selects: sec ? [...sec.querySelectorAll('select')].map(s => s.options.length) : [],
        textareas: sec ? [...sec.querySelectorAll('textarea')].filter(e => getComputedStyle(e).display !== 'none').length : 0,
        inputs: sec ? [...sec.querySelectorAll('input')].filter(e => getComputedStyle(e).display !== 'none').length : 0,
      };
    }, {tid: t.tid, sel: t.sel});
    let extraOk = info.current && info.visible && info.alerts.length === 0 && info.textLen > 10;
    if (t.tid === 'p13-tab-speaking') extraOk = extraOk && info.selects.some(n => n >= 1);
    if (t.tid === 'p13-tab-writing') extraOk = extraOk && info.textareas >= 1;
    if (t.tid === 'p13-tab-ai') extraOk = extraOk && info.inputs >= 1 && info.textareas >= 1;
    if (!extraOk) p13Ok = false;
    p13Details.push(`${t.label}:${extraOk ? 'ok' : 'BAD'}(cur=${info.current},len=${info.textLen},empty=${info.emptyTexts.length},selects=${info.selects.join('/')},ta=${info.textareas},in=${info.inputs},alerts=${info.alerts.length})`);
    if (t.tid === 'p13-tab-writing') await page.screenshot({path: shot('1440-p13-writing'), fullPage: false});
    if (t.tid === 'p13-tab-speaking') await page.screenshot({path: shot('1440-p13-speaking'), fullPage: false});
  }
  chk('QA-G-p13-tabs', p13Ok, p13Details.join(' | '));
  const noteVisible = await page.locator('[data-testid="legacy-p13-speaking-note"]').isVisible();
  chk('QA-G-p13-note', noteVisible, 'legacy-p13-speaking-note visible on P13');
  const p13ApiBad = desktop.bag.httpFails.filter(f => f.url.includes('/p13/'));
  chk('QA-G-p13-api', p13ApiBad.length === 0,
    `p13Api=${desktop.bag.api.filter(a => a.url.includes('/p13/')).length} fails=${p13ApiBad.length} ${p13ApiBad.slice(0, 3).map(f => f.method + ' ' + f.url + ' ' + f.status).join(';')}`);
  await backToMe(page);

  // --- P14
  await openToolFromMe(page, TOOLS[3]);
  await page.waitForSelector('[data-testid="p14-refresh"]', {state: 'visible', timeout: 15000});
  await page.waitForTimeout(900);
  const p14Before = await page.evaluate(() => ({
    errorVisible: (() => { const e = document.querySelector('[data-testid="p14-error"]'); return !!e && e.getBoundingClientRect().height > 0; })(),
    summaryVisible: !!document.querySelector('[data-testid="p14-summary"]') && document.querySelector('[data-testid="p14-summary"]').getBoundingClientRect().height > 0,
    emptyVisible: !!document.querySelector('[data-testid="p14-empty"]') && document.querySelector('[data-testid="p14-empty"]').getBoundingClientRect().height > 0,
    filters: !!document.querySelector('[data-testid="p14-range"]'),
    calendarHas: document.querySelectorAll('[data-testid="p14-calendar"] .calday.has').length,
    alerts: [...document.querySelectorAll('.p14 [role="alert"], .p14 .alert')].filter(e => e.getBoundingClientRect().height > 0).length,
  }));
  // Once the P14 bridge is live, seeded student_wf may already have real events;
  // accept either the honest empty state or real calendar data (never fake metrics).
  chk('QA-G-p14-loaded', !p14Before.errorVisible && p14Before.summaryVisible && p14Before.filters && p14Before.alerts === 0 &&
    (p14Before.emptyVisible || p14Before.calendarHas > 0),
    `error=${p14Before.errorVisible} summary=${p14Before.summaryVisible} empty=${p14Before.emptyVisible} calendarHas=${p14Before.calendarHas} filters=${p14Before.filters} alerts=${p14Before.alerts}`);
  const rangeWait = page.waitForResponse(r => r.url().includes('/p14/stats/overview') && r.url().includes('range=30d'), {timeout: 15000}).catch(() => null);
  await page.selectOption('[data-testid="p14-range"]', '30d');
  const rangeResp = await rangeWait;
  await page.waitForTimeout(500);
  const refreshWait = page.waitForResponse(r => r.url().includes('/p14/stats/overview') && r.request().method() === 'GET', {timeout: 15000}).catch(() => null);
  await page.locator('[data-testid="p14-refresh"]').click();
  const refreshResp = await refreshWait;
  await page.waitForTimeout(900);
  const p14After = await page.evaluate(() => ({
    errorVisible: (() => { const e = document.querySelector('[data-testid="p14-error"]'); return !!e && e.getBoundingClientRect().height > 0; })(),
    okVisible: (() => { const e = document.querySelector('[data-testid="p14-ok"]'); return !!e && e.getBoundingClientRect().height > 0; })(),
    alerts: [...document.querySelectorAll('.p14 [role="alert"], .p14 .alert')].filter(e => e.getBoundingClientRect().height > 0).length,
    rangeValue: document.querySelector('[data-testid="p14-range"]')?.value,
  }));
  await page.screenshot({path: shot('1440-p14-loaded'), fullPage: true});
  chk('QA-G-p14-controls', !!rangeResp && rangeResp.status() === 200 && !!refreshResp && refreshResp.status() === 200 && !p14After.errorVisible && p14After.alerts === 0 && p14After.rangeValue === '30d',
    `rangeResp=${rangeResp ? rangeResp.status() : 'timeout'} refreshResp=${refreshResp ? refreshResp.status() : 'timeout'} error=${p14After.errorVisible} okNotice=${p14After.okVisible} range=${p14After.rangeValue} alerts=${p14After.alerts}`);
  const p14Bad = desktop.bag.httpFails.filter(f => f.url.includes('/p14/'));
  chk('QA-G-p14-api', p14Bad.length === 0, `p14Api=${desktop.bag.api.filter(a => a.url.includes('/p14/')).length} fails=${p14Bad.length} ${p14Bad.slice(0, 3).map(f => f.method + ' ' + f.url + ' ' + f.status).join(';')}`);
  await backToMe(page);

  // --- P16 personal
  await openToolFromMe(page, TOOLS[4]);
  await page.waitForSelector('[data-testid="p16-note-new"]', {state: 'visible', timeout: 15000});
  await page.waitForTimeout(700);
  const p16Before = await page.evaluate(() => {
    const root = document.querySelector('.p16');
    const body = root?.innerText || '';
    const alerts = [...root.querySelectorAll('[role="alert"], .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 70));
    const sub = [...root.querySelectorAll('.p16-sub button')].map(b => ({text: b.textContent.trim(), cur: b.getAttribute('aria-current') === 'page'}));
    return {
      sub, alerts,
      emptyVisible: [...root.querySelectorAll('.empty')].filter(e => e.getBoundingClientRect().height > 0).length,
      lists: [...root.querySelectorAll('.p16-list')].filter(e => e.getBoundingClientRect().height > 0).length,
      noteCount: (body.match(/共\s*\d+\s*条/) || [''])[0],
      addBtn: !!document.querySelector('[data-testid="p16-note-new"]'),
      hasPersonalSub: sub.some(s => s.text === '句库笔记' && s.cur),
    };
  });
  chk('QA-G-p16-personal-load', p16Before.alerts.length === 0 && p16Before.hasPersonalSub && p16Before.addBtn && (p16Before.lists >= 1 || p16Before.emptyVisible >= 1),
    `sub=${JSON.stringify(p16Before.sub)} alerts=${p16Before.alerts.length} lists=${p16Before.lists} empty=${p16Before.emptyVisible} noteCount=${p16Before.noteCount}`);
  await page.locator('[data-testid="p16-note-new"]').click();
  await page.waitForSelector('[data-testid="p16-note-form"]', {state: 'visible', timeout: 8000});
  const p16Form = await page.evaluate(() => ({
    word: !!document.querySelector('[data-testid="p16-note-word"]'),
    pack: document.querySelector('[data-testid="p16-note-pack"]')?.options.length || 0,
    content: !!document.querySelector('[data-testid="p16-note-content"]'),
    save: !!document.querySelector('[data-testid="p16-note-save"]'),
  }));
  await page.locator('[data-testid="p16-note-cancel"]').click();
  await page.waitForTimeout(350);
  const p16Closed = !(await page.locator('[data-testid="p16-note-form"]').count()) || !(await page.locator('[data-testid="p16-note-form"]').isVisible());
  chk('QA-G-p16-note-form', p16Form.word && p16Form.pack >= 1 && p16Form.content && p16Form.save && p16Closed,
    `fields=${JSON.stringify(p16Form)} closed=${p16Closed}`);
  await page.screenshot({path: shot('1440-p16-personal'), fullPage: true});
  const p16ApiBad = desktop.bag.httpFails.filter(f => f.url.includes('/sentences') || f.url.includes('/notes') || f.url.includes('/vocab/packs'));
  chk('QA-G-p16-api', p16ApiBad.length === 0, `sentences=${desktop.bag.api.filter(a => a.url.includes('/sentences')).length} notes=${desktop.bag.api.filter(a => a.url.includes('/notes')).length} fails=${p16ApiBad.length}`);
  await backToMe(page);

  // --- records
  await openToolFromMe(page, TOOLS[5]);
  await page.waitForTimeout(900);
  const recordsInfo = await page.evaluate(() => {
    const root = document.querySelector('.wf-legacy-skin');
    const text = root.innerText;
    const alerts = [...root.querySelectorAll('[role="alert"], .alert')].filter(e => e.getBoundingClientRect().height > 0).map(e => e.textContent.trim().slice(0, 60));
    return {
      alerts,
      cards: root.querySelectorAll('section.wf-card').length,
      historyItems: root.querySelectorAll('.wf-record-list li').length,
      empty: [...root.querySelectorAll('.wf-empty')].filter(e => e.getBoundingClientRect().height > 0).length,
      hasSceneTitle: text.includes('场景练习记录'),
      hasSyncTitle: text.includes('单词学习进度（多端同步）'),
    };
  });
  const histWait = page.waitForResponse(r => r.url().includes('/scene-practice') && r.request().method() === 'GET', {timeout: 15000}).catch(() => null);
  await page.locator('.wf-legacy-skin section.wf-card button', {hasText: '刷新'}).first().click();
  const histResp = await histWait;
  await page.waitForTimeout(500);
  const recordsAfter = await page.evaluate(() => ({
    alerts: [...document.querySelectorAll('.wf-legacy-skin [role="alert"], .wf-legacy-skin .alert')].filter(e => e.getBoundingClientRect().height > 0).length,
    items: document.querySelectorAll('.wf-record-list li').length,
  }));
  await page.screenshot({path: shot('1440-records'), fullPage: true});
  chk('QA-G-records', recordsInfo.alerts.length === 0 && recordsInfo.cards >= 2 && recordsInfo.hasSceneTitle && recordsInfo.hasSyncTitle &&
      (recordsInfo.historyItems > 0 || recordsInfo.empty >= 1) && !!histResp && histResp.status() === 200 && recordsAfter.alerts === 0,
    `cards=${recordsInfo.cards} historyItems=${recordsInfo.historyItems} empty=${recordsInfo.empty} refreshStatus=${histResp ? histResp.status() : 'timeout'} alerts=${recordsAfter.alerts}`);

  // --- assistant entry on legacy tool page (desktop)
  await page.locator('[data-testid="assistant-open"]:visible').click();
  await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'visible', timeout: 10000});
  const asstOpen = await page.locator('[data-testid="assistant-panel"]').isVisible();
  const asstCtx = await page.locator('[data-testid="assistant-context"]').textContent().catch(() => '');
  await page.screenshot({path: shot('1440-records-assistant'), fullPage: false});
  await page.locator('[data-testid="assistant-close"]').click();
  await page.waitForTimeout(450);
  const asstClosed = !(await page.locator('[data-testid="assistant-panel"]').isVisible().catch(() => false));
  chk('QA-G-assistant-desktop', asstOpen && asstClosed, `open=${asstOpen} close=${asstClosed} ctx="${(asstCtx || '').trim().slice(0, 60)}"`);

  /* ================================================================== E. responsive 768 & 390 */
  for (const width of [768, 390]) {
    const height = width === 768 ? 1024 : 844;
    const rs = await newSession(browser, {viewport: {width, height}, hasTouch: width <= 390});
    allBags.push(rs.bag);
    const rp = rs.page;
    await loginUI(rp);
    await clickMe(rp);
    const meR = await rp.evaluate(() => {
      const tids = ['tool-personal', 'tool-records', 'tool-p11', 'tool-p12', 'tool-p13', 'tool-p14'];
      const heights = tids.map(id => { const el = document.querySelector(`[data-testid="${id}"]`); return el ? Math.round(el.getBoundingClientRect().height * 10) / 10 : 0; });
      return {
        heights,
        forbidden: ['旧版界面', '留待第二阶段'].filter(s => document.body.innerText.includes(s)),
        overflow: document.documentElement.scrollWidth > window.innerWidth + 1,
        sw: document.documentElement.scrollWidth, iw: window.innerWidth,
      };
    });
    await rp.screenshot({path: shot(`${width}-me`), fullPage: false});
    chk(`QA-R-${width}-me`, meR.heights.every(h => h >= 44) && meR.forbidden.length === 0 && !meR.overflow,
      `entries=${meR.heights.join('/')} min=${Math.min(...meR.heights)} forbidden=${meR.forbidden.join(',') || 'none'} overflow=${meR.overflow} sw=${meR.sw} iw=${meR.iw}`);

    for (const tool of TOOLS) {
      await openToolFromMe(rp, tool);
      await rp.waitForTimeout(350);
      const a = await auditLegacy(rp, tool, {withContrast: width === 390 && tool.key === 'p11'});
      await rp.screenshot({path: shot(`${width}-${tool.key}`), fullPage: false});
      chk(`QA-R-${width}-${tool.key}-overflow`, a.overflow.docSW <= a.overflow.innerW + 1, `sw=${a.overflow.docSW} iw=${a.overflow.innerW} h1=${a.h1.map(h => h.text).join(',')}`);
      if (width === 390) {
        const t = a.targets;
        const bottomOk = t.bottomNavVisible && t.bottomMin && t.bottomMin.h >= 44 && t.bottomMin.w >= 44;
        const switchOk = t.switchMin && t.switchMin.h >= 44;
        const tabsOk = t.tabsCount === 0 || (t.tabsMin && t.tabsMin.h >= 44);
        const secondaryOk = !t.secondaryMin || t.secondaryMin.h >= 36;
        const secNote = t.secondaryMin ? `${t.secondaryMin.h}px(${t.secondaryMin.text})` : 'n/a';
        const tabsNote = t.tabsMin ? `${t.tabsMin.h}px(${t.tabsMin.text})` : 'none';
        chk(`QA-R-390-${tool.key}-touch`,
          bottomOk && switchOk && tabsOk && secondaryOk,
          `bottomNav=${t.bottomNavVisible ? `${t.bottomMin ? t.bottomMin.h + 'x' + t.bottomMin.w : '?'}` : 'hidden'} switchMin=${t.switchMin ? t.switchMin.h : '?'} tabsMin=${tabsNote} secondaryMin=${secNote}`);
        if (tool.key === 'p11' && a.contrast) {
          chk('QA-R-390-p11-contrast', a.contrast.failCount === 0, `checked=${a.contrast.checked} fails=${a.contrast.failCount} ${a.contrast.worst.join(' ; ')}`);
        }
        if (tool.key === 'p11') {
          // assistant entry reachable on mobile too
          await rp.locator('[data-testid="assistant-open"]:visible').click();
          await rp.waitForSelector('[data-testid="assistant-panel"]', {state: 'visible', timeout: 10000});
          const mAsst = await rp.locator('[data-testid="assistant-panel"]').isVisible();
          await rp.screenshot({path: shot('390-p11-assistant'), fullPage: false});
          await rp.locator('[data-testid="assistant-close"]').click();
          await rp.waitForTimeout(400);
          chk('QA-G-assistant-mobile', mAsst, 'assistant panel opens from legacy page at 390');
        }
      }
      await backToMe(rp);
    }
    const rBagBad = rs.bag.httpFails.slice(0, 4).map(f => `${f.method} ${f.url} ${f.status}`).join('; ');
    chk(`QA-R-${width}-console`, rs.bag.pageErrors.length === 0 && rs.bag.consoleErrors.length === 0 && rs.bag.httpFails.length === 0,
      `pageErrors=${rs.bag.pageErrors.length} consoleErrors=${rs.bag.consoleErrors.length} httpFails=${rs.bag.httpFails.length} ${rBagBad} ${rs.bag.pageErrors.concat(rs.bag.consoleErrors).slice(0, 2).join(' | ')}`);
    await rs.context.close();
  }

  /* ================================================================== F. reduced motion */
  {
    const rm = await newSession(browser, {viewport: {width: 1440, height: 900}, reducedMotion: 'reduce'});
    allBags.push(rm.bag);
    await loginUI(rm.page);
    await clickMe(rm.page);
    await openToolFromMe(rm.page, TOOLS[0]);
    const rmInfo = await rm.page.evaluate(() => {
      const matches = matchMedia('(prefers-reduced-motion: reduce)').matches;
      const parse = str => Math.max(...String(str).split(',').map(s => {
        s = s.trim();
        if (s.endsWith('ms')) return parseFloat(s);
        if (s.endsWith('s')) return parseFloat(s) * 1000;
        return 0;
      }));
      const sels = ['.wf-legacy-skin .wf-tool-switch-item', '.wf-legacy-skin button', '.wf-legacy-skin .box', '.wf-legacy-skin .learner-tabs button'];
      const out = sels.map(sel => {
        const el = document.querySelector(sel);
        if (!el) return {sel, missing: true};
        const cs = getComputedStyle(el);
        return {sel, transMs: parse(cs.transitionDuration), animMs: parse(cs.animationDuration), transform: cs.transform};
      });
      return {matches, out};
    });
    const durations = rmInfo.out.filter(x => !x.missing);
    const allNearZero = rmInfo.matches && durations.length >= 3 && durations.every(x => x.transMs <= 0.05 && x.animMs <= 0.05);
    const noTransform = durations.every(x => x.transform === 'none');
    chk('QA-F-reduced-motion', allNearZero && noTransform,
      `matchMedia=${rmInfo.matches} ${durations.map(d => `${d.sel.split(' ').pop()}:${d.transMs}/${d.animMs}ms`).join(' ; ')} transformNone=${noTransform}`);
    await rm.page.screenshot({path: shot('1440-p11-reduced-motion'), fullPage: false});
    await rm.context.close();
  }

  /* ================================================================== H. old E2E selector sanity (adapted flow) */
  {
    const hs = await newSession(browser, {viewport: {width: 390, height: 844}, hasTouch: true});
    allBags.push(hs.bag);
    const hp = hs.page;
    await loginUI(hp);
    await hp.locator('[data-testid="bottom-nav-me"]:visible').click();
    await hp.waitForSelector('[data-testid="tool-p13"]', {timeout: 15000});
    await hp.locator('[data-testid="tool-p13"]').click();
    await hp.waitForSelector('[data-testid="p13"]', {state: 'visible', timeout: 15000});
    await hp.waitForSelector('[data-testid="p13-tab-reading"]', {state: 'visible', timeout: 10000});
    await hp.locator('[data-testid="p13-tab-reading"]').click();
    await hp.waitForSelector('[data-testid="p13-reading"]', {state: 'visible', timeout: 10000});
    const flowOk = await hp.locator('[data-testid="p13-reading"]').isVisible();
    await hp.setViewportSize({width: 1440, height: 900});
    await hp.waitForTimeout(350);
    // p15-web style exit: rail-signout -> login form + sessionStorage cleared
    await hp.locator('[data-testid="rail-signout"]').click();
    await hp.waitForSelector('form.login-card', {timeout: 15000});
    const afterOut = await hp.evaluate(() => ({
      form: !!document.querySelector('form.login-card'),
      session: sessionStorage.getItem('wordflow.web.session'),
      bg: getComputedStyle(document.body).backgroundColor,
      legacyRoot: !!document.querySelector('.wf-legacy-skin'),
    }));
    chk('QA-H-old-e2e-flow', flowOk && afterOut.form && afterOut.session === null && !afterOut.legacyRoot,
      `mobileBottomNav->me->tool-p13->p13-reading=${flowOk} signoutLoginForm=${afterOut.form} sessionCleared=${afterOut.session === null} legacyRootGone=${!afterOut.legacyRoot} loginBg=${afterOut.bg}`);
    await hs.context.close();
  }

  /* ================================================================== global page/console/network error gate */
  const totals = {pageErrors: 0, consoleErrors: 0, httpFails: 0, reqFails: 0};
  const samples = [];
  for (const b of allBags) {
    totals.pageErrors += b.pageErrors.length;
    totals.consoleErrors += b.consoleErrors.length;
    totals.httpFails += b.httpFails.length;
    totals.reqFails += b.reqFails.length;
    for (const x of [...b.pageErrors, ...b.consoleErrors, ...b.httpFails.map(f => `${f.status} ${f.url}`), ...b.reqFails.map(r => 'REQFAIL ' + r.url)]) {
      if (samples.length < 8) samples.push(x);
    }
  }
  chk('QA-I-runtime-errors',
    totals.pageErrors === 0 && totals.consoleErrors === 0 && totals.httpFails === 0 && totals.reqFails === 0,
    `pageErrors=${totals.pageErrors} consoleErrors=${totals.consoleErrors} httpFails=${totals.httpFails} reqFails=${totals.reqFails} ${samples.join(' | ').slice(0, 360)}`);
} catch (error) {
  rec('QA-RUN-ABORT', 'FAIL', `script error: ${String(error && error.stack || error).slice(0, 500)}`);
} finally {
  await browser.close();
}

/* ================================================================== P12 seed helper (real isolated HTTP API) */
async function seedP12Scene() {
  const jsonApi = async (apiPath, {method = 'GET', token, body, form} = {}) => {
    const headers = {Accept: 'application/json'};
    if (token) headers.Authorization = 'Bearer ' + token;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const res = await fetch(API + apiPath, {method, headers, body: form || (body !== undefined ? JSON.stringify(body) : undefined)});
    const text = await res.text();
    let payload = {};
    try { payload = JSON.parse(text); } catch { /* ignore */ }
    if (!res.ok || payload.code !== 0) throw new Error(`${method} ${apiPath} -> HTTP ${res.status} ${String(payload.message || text).slice(0, 200)}`);
    return payload.data;
  };
  const apiLogin = async username => {
    const d = await jsonApi('/auth/login', {method: 'POST', body: {
      username, password: PASSWORD,
      device: {device_id: 'qa-p2-' + username, device_name: 'QA P2 Web', platform: 'web', app_version: 'p2-qa'},
    }});
    return d;
  };
  const editor = await apiLogin('editor_wf');
  const reviewer = await apiLogin('reviewer_wf');
  const editorToken = editor.access_token, reviewerToken = reviewer.access_token;

  // Reuse an already seeded QA scene on repeated runs (keeps the isolated store tidy).
  const existing = await jsonApi('/p12/admin/scenes', {token: editorToken});
  const reusable = (existing.items || []).find(s => String(s.id || '').startsWith('qa-p2-p12-') && s.status === 'published' && s.active_version);
  if (reusable) return {sceneId: reusable.id, imageAsset: 'reused', audioAsset: 'reused', status: reusable.status};

  const runTag = Date.now().toString(36).slice(-5);
  const mediaDir = path.join(ROOT, 'docs/acceptance/P12/test-media');
  const manifest = JSON.parse(fs.readFileSync(path.join(ROOT, 'app/src/main/assets/scene_photos/manifest.json'), 'utf8'));
  const wind = manifest.find(x => x.file === 'wind_windsock.jpg');
  if (!wind) throw new Error('manifest wind_windsock.jpg missing');

  const upload = async ({assetId, filePath, fileName, mime, fields}) => {
    const fd = new FormData();
    fd.append('file', new Blob([fs.readFileSync(filePath)], {type: mime}), fileName);
    for (const [k, v] of Object.entries({...fields, asset_id: assetId})) {
      if (v !== undefined && v !== null && v !== '') fd.append(k, typeof v === 'string' ? v : JSON.stringify(v));
    }
    const uploaded = await jsonApi('/p12/admin/assets', {method: 'POST', token: editorToken, form: fd});
    await jsonApi(`/p12/admin/assets/${uploaded.asset_id}/versions/${uploaded.current.version}/review`, {
      method: 'POST', token: reviewerToken, body: {decision: 'approve', note: 'QA P2 隔离预览审核通过'},
    });
    return uploaded.asset_id;
  };

  const imageAsset = await upload({
    assetId: `qa-p2-${runTag}-img`,
    filePath: path.join(mediaDir, 'existing-licensed-wind_windsock.jpg'),
    fileName: 'existing-licensed-wind_windsock.jpg',
    mime: 'image/jpeg',
    fields: {
      title: wind.title, origin: 'existing_licensed', alt_text: wind.caption, language: 'en',
      source: wind.source, author: wind.author, license: wind.license,
      license_basis: `app/src/main/assets/scene_photos/manifest.json：${wind.licenseUrl}；${wind.changes}；例句「${wind.sentence}」`,
      attribution: `${wind.author} · ${wind.license} · ${wind.title}`,
    },
  });
  const audioAsset = await upload({
    assetId: `qa-p2-${runTag}-wav`,
    filePath: path.join(mediaDir, 'test-sentence-strong-wind.wav'),
    fileName: 'test-sentence-strong-wind.wav',
    mime: 'audio/wav',
    fields: {
      title: 'QA P2 测试发音 · A strong wind lifted the windsock at the airfield.',
      origin: 'self_authored_test', alt_text: '', language: 'en',
      source: 'local://wordflow/p12/qa-p2-sapi-test',
      author: 'WordFlow P2 QA fixture', license: 'PROJECT_TEST_ASSET',
      license_basis: '项目自有测试音频，仅用于隔离预览 QA，不公网发布。',
      attribution: 'WordFlow P2 QA fixture',
    },
  });

  const stage = (sentence, translation, answer, prompt, hint, mask, accepted = []) => ({sentence, translation, answer, prompt, hint, mask, accepted_answers: accepted});
  const stages = {
    understand: stage(wind.sentence, '强风把机场的风向袋吹了起来。', '强风', '理解：句中「strong wind」在语境中的意思是什么？', '和风力的大小有关，指风很强。', 'strong wind', ['大风']),
    recall: stage(wind.sentence, '强风把机场的风向袋吹了起来。', 'strong wind', '回忆：根据被打码的句子与释义，写出目标短语。', '两个单词：strong + wind。', 'strong wind'),
    transfer: stage(wind.sentence, '强风把机场的风向袋吹了起来。', 'strong wind', '迁移：补全被打码的句子，写出目标短语。', '两个单词：strong + wind。', 'strong wind'),
    review: stage(wind.sentence, '强风把机场的风向袋吹了起来。', 'strong wind', '复盘：写出本场景目标短语（或输入“没记住”）。', '回看本场景例句。', 'strong wind', ['strong wind', '没记住']),
  };
  const sceneId = `qa-p2-p12-${runTag}`;
  let scene = await jsonApi('/p12/admin/scenes', {method: 'POST', token: editorToken, body: {
    scene_id: sceneId, title: 'QA · 强风与机场风向袋', word: 'strong wind', sense_id: 'wind_air_strong', meaning_zh: '强风', stages,
  }});
  const bindings = [
    {stage: 'understand', role: 'image', asset_id: imageAsset, asset_version: 1},
    {stage: 'understand', role: 'audio', asset_id: audioAsset, asset_version: 1},
    {stage: 'recall', role: 'image', asset_id: imageAsset, asset_version: 1},
    {stage: 'transfer', role: 'image', asset_id: imageAsset, asset_version: 1},
    {stage: 'review', role: 'image', asset_id: imageAsset, asset_version: 1},
  ];
  for (const b of bindings) {
    scene = await jsonApi(`/p12/admin/scenes/${sceneId}/bindings`, {method: 'POST', token: editorToken, body: {revision: scene.revision, ...b}});
  }
  scene = await jsonApi(`/p12/admin/scenes/${sceneId}/submit`, {method: 'POST', token: editorToken, body: {revision: scene.revision}});
  scene = await jsonApi(`/p12/admin/scenes/${sceneId}/approve`, {method: 'POST', token: reviewerToken, body: {revision: scene.revision, reason: 'QA P2 审核通过（隔离预览）'}});
  scene = await jsonApi(`/p12/admin/scenes/${sceneId}/publish`, {method: 'POST', token: reviewerToken, body: {revision: scene.revision, reason: 'QA P2 发布（隔离预览）'}});
  return {sceneId, imageAsset, audioAsset, status: scene.status};
}

/* ================================================================== summarize + write results */
const summary = {
  total: rows.length,
  pass: rows.filter(r => r.status === 'PASS').length,
  fail: rows.filter(r => r.status === 'FAIL').length,
  partial: rows.filter(r => r.status === 'PARTIAL').length,
  notTested: rows.filter(r => r.status === 'NOT TESTED').length,
};
const report = {
  generatedAt: new Date().toISOString(),
  base: BASE,
  api: API,
  user: USER,
  summary,
  results: rows,
  contrastFails: runMeta.contrastFails || [],
};
fs.writeFileSync(OUTJSON, JSON.stringify(report, null, 2));
console.log(`\nSUMMARY total=${summary.total} pass=${summary.pass} fail=${summary.fail} partial=${summary.partial} notTested=${summary.notTested}`);
process.exitCode = summary.fail ? 1 : 0;
