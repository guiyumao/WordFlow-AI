#!/usr/bin/env node
/**
 * Independent QA e2e for the WordFlow learner UI phase-2 redesign
 * (legacy tools P11–P14, P16 personal, records unified into the phase-1 visual system).
 *
 * - Runs ONLY against the isolated preview (frontend 4199, backend 8039).
 * - Uses the existing isolated preview accounts (default student_wf) without changing business data semantics.
 * - Never prints passwords or tokens.
 * - Usage:
 *     node web/tests/ui-redesign-p2.e2e.mjs
 *   Env: WF_BASE (default http://127.0.0.1:4199), WF_API (default http://127.0.0.1:8039),
 *        WF_PASSWORD (default Wordflow#2026), WF_USER (default student_wf),
 *        WF_PLAYWRIGHT, CHROMIUM_PATH, WF_ROOT.
 * - Outputs: outputs/ui-redesign-p2/results.json + outputs/ui-redesign-p2/screenshots/*.png
 * - Exit code 1 when at least one FAIL is recorded.
 */
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';

const require = createRequire(import.meta.url);
const ROOT = process.env.WF_ROOT || 'C:/Users/wdx/AndroidStudioProjects/WordFlow-AI-P9';
const BASE = process.env.WF_BASE || 'http://127.0.0.1:4199';
const PASSWORD = process.env.WF_PASSWORD || 'Wordflow#2026';
const USER = process.env.WF_USER || 'student_wf';
const CHROME = process.env.CHROMIUM_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const PW_CANDIDATES = [
  process.env.WF_PLAYWRIGHT,
  'C:/Users/wdx/node_modules/playwright',
  'C:/Users/wdx/AndroidStudioProjects/P9-QA/node_modules/playwright',
  path.join(ROOT, 'web/node_modules/playwright'),
  'playwright',
].filter(Boolean);
let pw = null;
for (const candidate of PW_CANDIDATES) {
  try {
    const mod = require(candidate);
    if (mod && mod.chromium) { pw = mod; break; }
  } catch { /* try next */ }
}
if (!pw) throw new Error('playwright not found');
const {chromium} = pw;
const OUT = path.join(ROOT, 'outputs/ui-redesign-p2');
const SHOTS = path.join(OUT, 'screenshots');
const OUTJSON = path.join(OUT, 'results.json');
fs.mkdirSync(SHOTS, {recursive: true});

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const rows = [];
function rec(id, status, detail = '') {
  const row = {id, status, detail: String(detail).replace(/\s+/g, ' ').slice(0, 460)};
  rows.push(row);
  console.log(`${row.status.padEnd(5)} | ${id} | ${row.detail}`);
  return row;
}
function chk(id, cond, detail = '') {
  rec(id, cond ? 'PASS' : 'FAIL', detail);
  return !!cond;
}
function shotPath(name) { return path.join(SHOTS, name + '.png'); }

/* ------------------------------------------------------------------ tools model */
const TOOLS = [
  {key: 'p11', tool: 'p11', entry: 'tool-p11', switchId: 'legacy-tool-p11', anchor: 'section.p11', innerHeading: 'section.p11 .study-welcome', h1: '智能计划 P11'},
  {key: 'p12', tool: 'p12', entry: 'tool-p12', switchId: 'legacy-tool-p12', anchor: 'section.p12', innerHeading: 'section.p12 .p12-head > div', h1: '语境媒体 P12'},
  {key: 'p13', tool: 'p13', entry: 'tool-p13', switchId: 'legacy-tool-p13', anchor: '[data-testid="p13"]', innerHeading: '[data-testid="p13"] .p13head > div', h1: '考试读写 P13'},
  {key: 'p14', tool: 'p14', entry: 'tool-p14', switchId: 'legacy-tool-p14', anchor: '[data-testid="p14"]', innerHeading: '[data-testid="p14"] .p14head > div', h1: '学习分析 P14'},
  {key: 'p16-personal', tool: 'p16-personal', entry: 'tool-personal', switchId: 'legacy-tool-p16-personal', anchor: 'section.p16', innerHeading: 'section.p16 .p16-head > div', h1: '句库与笔记'},
  {key: 'records', tool: 'records', entry: 'tool-records', switchId: 'legacy-tool-records', anchor: '.wf-legacy-skin section.wf-card', innerHeading: null, h1: '学习记录'},
];

/* ------------------------------------------------------------------ audit collectors */
const audit = {oldBlue: new Set(), contrast: new Set(), samples: []};
const netFails = [];
const overflowFails = [];
const touchFails = [];

async function auditPage(page, label) {
  const out = await page.evaluate(() => {
    const oldBlue = [];
    const contrast = [];
    const samples = [];
    const blueSet = new Set(['rgb(30, 90, 168)', 'rgb(22, 59, 101)']);
    const root = document.querySelector('.wf-legacy-skin');
    if (!root) return {oldBlue: ['no .wf-legacy-skin root'], contrast, samples};
    const all = [...root.querySelectorAll('*')];
    for (const el of all) {
      const cs = getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden') continue;
      const vals = [cs.color, cs.backgroundColor, cs.borderTopColor, cs.borderRightColor, cs.borderBottomColor, cs.borderLeftColor, cs.outlineColor];
      if (vals.some(v => blueSet.has(v))) oldBlue.push(el.tagName.toLowerCase() + '.' + String(el.className || '').slice(0, 48));
    }
    const parse = c => {
      const m = String(c).match(/rgba?\(([\d.]+),\s*([\d.]+),\s*([\d.]+)(?:,\s*([\d.]+))?\)/);
      return m ? [+m[1], +m[2], +m[3], m[4] === undefined ? 1 : +m[4]] : null;
    };
    const lum = ([r, g, b]) => {
      const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
      return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
    };
    const ratio = (fg, bg) => {
      const l1 = lum(fg), l2 = lum(bg);
      return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    };
    const bgOf = el => {
      let n = el;
      while (n && n !== document.documentElement) {
        const cs = getComputedStyle(n);
        if (cs.backgroundImage && cs.backgroundImage !== 'none') return null;
        const c = parse(cs.backgroundColor);
        if (c && c[3] > 0.5) return c;
        n = n.parentElement;
      }
      return [255, 255, 255, 1];
    };
    const visible = el => {
      const r = el.getBoundingClientRect();
      const cs = getComputedStyle(el);
      return r.width > 0 && r.height > 0 && cs.display !== 'none' && cs.visibility !== 'hidden' && cs.opacity !== '0' && (el.textContent || '').trim().length > 0;
    };
    const selectors = [
      '.wf-page-head h1', '.wf-page-head .wf-muted', '.wf-page-head .wf-eyebrow',
      '.wf-tool-switch-item[aria-current="page"]', '.wf-tool-switch-item:not([aria-current="page"])',
      '.tabs button[aria-current]', '.tabs button:not([aria-current])',
      '.p16-sub button[aria-current="page"]', '.p16-sub button:not([aria-current="page"])',
      '.learner-tabs button[aria-current="page"]', '.learner-tabs button:not([aria-current="page"])',
      '.box h2', '.box .muted', '.box .empty', '.chip', '.p12-chip', '.p12-chip.test', '.p12-chip.warn',
      '.heatcell', '.wf-legacy-note', '.wf-empty', 'button.primary', '.p13 .chip',
    ];
    for (const sel of selectors) {
      const list = [...root.querySelectorAll(sel)].filter(visible).slice(0, 3);
      for (const el of list) {
        const cs = getComputedStyle(el);
        const fg = parse(cs.color);
        const bg = bgOf(el);
        if (!fg || !bg) continue;
        const size = parseFloat(cs.fontSize) || 14;
        const weight = parseInt(cs.fontWeight, 10) || 400;
        const large = size >= 24 || (size >= 18.66 && weight >= 700);
        const need = large ? 3 : 4.5;
        const r = ratio(fg, bg);
        samples.push({sel, ratio: Math.round(r * 100) / 100, need});
        if (r + 0.01 < need) {
          contrast.push(sel + ' ratio=' + r.toFixed(2) + ' need=' + need + ' fg=' + cs.color + ' size=' + size + '/' + weight + ' text=' + (el.textContent || '').trim().slice(0, 18));
        }
      }
    }
    return {oldBlue, contrast, samples};
  });
  for (const item of out.oldBlue) audit.oldBlue.add(label + ': ' + item);
  for (const item of out.contrast) audit.contrast.add(label + ': ' + item);
  audit.samples.push(...out.samples.map(s => ({label, ...s})));
}

/* ------------------------------------------------------------------ browser helpers */
function newSession(browser, opts = {}) {
  return browser.newContext({
    viewport: opts.viewport || {width: 1440, height: 900},
    deviceScaleFactor: 1,
    locale: 'zh-CN',
    timezoneId: 'Asia/Shanghai',
    reducedMotion: opts.reducedMotion || 'no-preference',
    hasTouch: !!opts.hasTouch,
  }).then(async context => {
    const page = await context.newPage();
    const state = {pageErrors: [], consoleErrors: [], badResponses: [], requests: []};
    page.on('pageerror', e => state.pageErrors.push(String(e && e.message || e)));
    page.on('console', m => { if (m.type() === 'error') state.consoleErrors.push(m.text()); });
    page.on('response', r => { if (r.status() >= 400) state.badResponses.push(r.status() + ' ' + r.url()); });
    page.on('request', r => { state.requests.push({method: r.method(), url: r.url()}); });
    return {context, page, state};
  });
}
function clearState(state) {
  state.pageErrors.length = 0;
  state.consoleErrors.length = 0;
  state.badResponses.length = 0;
}
function netSummary(state) {
  return [
    ...state.pageErrors.map(e => 'pageerror:' + e),
    ...state.consoleErrors.map(e => 'console:' + e),
    ...state.badResponses.map(e => 'http:' + e),
  ].join(' || ').slice(0, 420);
}

const ME_NAV = '[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible';

async function login(page) {
  await page.goto(BASE + '/login', {waitUntil: 'domcontentloaded'});
  await page.waitForSelector('input[name=username]', {timeout: 25000});
  await page.fill('input[name=username]', USER);
  await page.fill('input[name=password]', PASSWORD);
  await page.click('button.primary.full');
  await page.waitForURL('**/learn', {timeout: 30000});
  await page.waitForSelector('main.wf-shell', {timeout: 30000});
  await page.locator('.wf-rail:visible, .wf-bottom-nav:visible').first().waitFor({state: 'visible', timeout: 20000});
  await sleep(350);
}

async function goMe(page) {
  // If a legacy tool is open, the shared back button returns to 我的; otherwise use primary nav.
  if (await page.locator('[data-testid="legacy-back"]').count()) {
    await page.locator('[data-testid="legacy-back"]').click();
  } else {
    await page.locator(ME_NAV).first().click();
  }
  await page.locator('[data-testid="me-signout"]').waitFor({state: 'visible', timeout: 20000});
  await page.locator('[data-testid="tool-p11"]').waitFor({state: 'visible', timeout: 15000});
  await sleep(200);
}

async function openTool(page, tool) {
  await goMe(page);
  await page.locator(`[data-testid="${tool.entry}"]`).click();
  await page.locator(tool.anchor).first().waitFor({state: 'visible', timeout: 20000});
  await page.waitForFunction(text => {
    const h = document.querySelector('.wf-page-head h1');
    return !!h && (h.textContent || '').includes(text);
  }, tool.h1, {timeout: 12000});
  await sleep(350);
}

/* ------------------------------------------------------------------ main */
const browser = await chromium.launch({headless: true, executablePath: CHROME, args: ['--no-sandbox']});
let H1_OK = true;
try {
  /* ============ A. desktop 1440: entries, headings, dedup, tool switch, overflow, forbidden colors ============ */
  const s = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const page = s.page;
  await login(page);
  await goMe(page);

  // Me page content
  const meInfo = await page.evaluate(() => {
    const root = document.querySelector('#wf-main') || document.body;
    const text = root.innerText || '';
    const entries = ['tool-personal', 'tool-records', 'tool-p11', 'tool-p12', 'tool-p13', 'tool-p14'];
    const present = entries.filter(id => !!document.querySelector(`[data-testid="${id}"]`));
    const toolCard = [...root.querySelectorAll('section, .wf-card')].map(el => el.innerText || '').find(t => t.includes('学习工具') && t.includes('统一到新版视觉系统')) || '';
    return {text, present, toolCard: toolCard.slice(0, 260), hasOldChip: text.includes('旧版界面'), hasNewSubtitle: text.includes('学习工具、个人内容与学习记录入口；全部已统一到新版视觉系统。')};
  });
  chk('A.me-entries', meInfo.present.length === 6, 'present=' + meInfo.present.length + '/6 ' + meInfo.present.join(','));
  chk('A.me-subtitle', meInfo.hasNewSubtitle, meInfo.toolCard);
  chk('A.me-no-old-chip', !meInfo.hasOldChip, 'contains 旧版界面=' + meInfo.hasOldChip);
  await page.screenshot({path: shotPath('1440-me')});

  const innerHiddenResults = [];
  for (const tool of TOOLS) {
    clearState(s.state);
    await page.locator(`[data-testid="${tool.entry}"]`).click();
    await page.locator(tool.anchor).first().waitFor({state: 'visible', timeout: 20000});
    await page.waitForFunction(text => {
      const h = document.querySelector('.wf-page-head h1');
      return !!h && (h.textContent || '').includes(text);
    }, tool.h1, {timeout: 12000});
    await sleep(500);

    const info = await page.evaluate(t => {
      const head = document.querySelector('.wf-page-head h1');
      const root = document.querySelector('.wf-legacy-skin');
      const sw = document.querySelector('[data-testid="legacy-tool-switch"]');
      const cur = document.querySelector(`[data-testid="${t.switchId}"]`);
      const back = document.querySelector('[data-testid="legacy-back"]');
      let innerHidden = null;
      if (t.innerHeading) {
        const el = document.querySelector(t.innerHeading);
        if (!el) innerHidden = false;
        else {
          const cs = getComputedStyle(el);
          const r = el.getBoundingClientRect();
          innerHidden = cs.display === 'none' || (r.width <= 2 && r.height <= 2) || cs.clip !== 'auto' || (cs.clipPath && cs.clipPath !== 'none');
        }
      }
      const visibleDupH1 = [...document.querySelectorAll('.wf-legacy-skin h1')].filter(el => {
        if (el.closest('.wf-page-head')) return false;
        const r = el.getBoundingClientRect();
        const cs = getComputedStyle(el);
        return r.width > 4 && r.height > 4 && cs.display !== 'none' && cs.visibility !== 'hidden' && cs.clip === 'auto' && (!cs.clipPath || cs.clipPath === 'none');
      }).length;
      return {
        h1: head ? head.innerText.trim() : '',
        hasRoot: !!root,
        swVisible: !!sw && sw.getBoundingClientRect().height > 0,
        swLabel: sw ? sw.getAttribute('aria-label') : '',
        cur: cur ? cur.getAttribute('aria-current') : null,
        curCount: document.querySelectorAll('[data-testid="legacy-tool-switch"] [aria-current="page"]').length,
        backVisible: !!back && back.getBoundingClientRect().height >= 36,
        innerHidden,
        visibleDupH1,
        overflow: {sw: document.documentElement.scrollWidth, iw: window.innerWidth},
      };
    }, tool);

    const tag = tool.key;
    chk(`A.${tag}.h1`, info.h1.includes(tool.h1), 'h1=' + info.h1);
    chk(`A.${tag}.shell`, info.hasRoot && info.swVisible && info.swLabel === '学习工具切换' && info.cur === 'page' && info.curCount === 1 && info.backVisible,
      `root=${info.hasRoot} switch=${info.swVisible}/${info.swLabel} current=${info.cur}/${info.curCount} back=${info.backVisible}`);
    if (tool.innerHeading) {
      innerHiddenResults.push(tag + ':' + info.innerHidden);
      chk(`A.${tag}.dedup-heading`, info.innerHidden === true && info.visibleDupH1 === 0, `innerHidden=${info.innerHidden} visibleDupH1=${info.visibleDupH1}`);
    } else {
      chk(`A.${tag}.dedup-heading`, info.visibleDupH1 === 0, `visibleDupH1=${info.visibleDupH1}`);
    }
    chk(`A.${tag}.overflow-1440`, info.overflow.sw <= info.overflow.iw + 1, `sw=${info.overflow.sw} iw=${info.overflow.iw}`);
    if (info.overflow.sw > info.overflow.iw + 1) overflowFails.push(`1440 ${tag}: ${info.overflow.sw}>${info.overflow.iw}`);

    await auditPage(page, '1440-' + tag);
    if (tag === 'records') {
      await page.screenshot({path: shotPath('1440-' + tag)});
    } else if (tag === 'p16-personal') {
      await page.screenshot({path: shotPath('1440-p16-personal')});
    } else {
      await page.screenshot({path: shotPath('1440-' + tag)});
    }
    const net = netSummary(s.state);
    chk(`A.${tag}.clean`, net === '', net || 'no pageerror/console.error/4xx/5xx');
    if (net) netFails.push(tag + ': ' + net);
    await goMe(page);
  }

  /* ============ B. tool switch clicks + back ============ */
  const B = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const bp = B.page;
  await login(bp);
  await openTool(bp, TOOLS[0]);
  await bp.screenshot({path: shotPath('1440-tool-switch')});
  await bp.locator('[data-testid="legacy-tool-p14"]').click();
  await bp.locator('[data-testid="p14"]').waitFor({state: 'visible', timeout: 15000});
  await sleep(500);
  const sw1 = await bp.evaluate(() => ({
    h1: (document.querySelector('.wf-page-head h1') || {}).innerText || '',
    p14cur: (document.querySelector('[data-testid="legacy-tool-p14"]') || {}).getAttribute ? document.querySelector('[data-testid="legacy-tool-p14"]').getAttribute('aria-current') : null,
    p11cur: document.querySelector('[data-testid="legacy-tool-p11"]').getAttribute('aria-current'),
    curCount: document.querySelectorAll('.wf-tool-switch-item[aria-current="page"]').length,
    p14: !!document.querySelector('[data-testid="p14"]'),
    p11: !!document.querySelector('section.p11'),
  }));
  chk('B.switch-p14', sw1.p14 && !sw1.p11 && sw1.h1.includes('学习分析 P14') && sw1.p14cur === 'page' && sw1.p11cur === null && sw1.curCount === 1, JSON.stringify(sw1));
  await bp.locator('[data-testid="legacy-tool-records"]').click();
  await bp.locator('[data-testid="legacy-tool-records"]').waitFor({state: 'visible'});
  await bp.waitForFunction(() => (document.querySelector('.wf-page-head h1') || {}).textContent.includes('学习记录'), null, {timeout: 10000});
  await sleep(400);
  const sw2 = await bp.evaluate(() => ({
    h1: (document.querySelector('.wf-page-head h1') || {}).innerText || '',
    recCur: document.querySelector('[data-testid="legacy-tool-records"]').getAttribute('aria-current'),
    curCount: document.querySelectorAll('.wf-tool-switch-item[aria-current="page"]').length,
    text: (document.querySelector('.wf-legacy-skin') || {}).innerText || '',
  }));
  chk('B.switch-records', sw2.recCur === 'page' && sw2.curCount === 1 && sw2.text.includes('场景练习记录'), JSON.stringify({h1: sw2.h1, cur: sw2.recCur, n: sw2.curCount}));
  await bp.locator('[data-testid="legacy-back"]').click();
  await bp.locator('[data-testid="me-signout"]').waitFor({state: 'visible', timeout: 15000});
  const backOk = await bp.evaluate(() => !document.querySelector('.wf-legacy-skin') && !!document.querySelector('[data-testid="tool-p11"]'));
  chk('B.back-to-me', backOk, 'legacy unmounted & me entries visible');
  await B.context.close();

  /* ============ C. P11 four sub tabs ============ */
  clearState(s.state);
  await openTool(page, TOOLS[0]);
  await page.locator('.p11 .learner-tabs').waitFor({state: 'visible', timeout: 15000});
  const p11TabNames = ['今日计划', '薄弱项训练', 'AI 学习教练', '学习统计'];
  const p11TabFails = [];
  for (const name of p11TabNames) {
    const btn = page.locator('.p11 .learner-tabs').getByRole('button', {name, exact: true});
    await btn.click();
    await sleep(650);
    const r = await page.evaluate(tabName => {
      const btns = [...document.querySelectorAll('.p11 .learner-tabs button')];
      const active = btns.find(b => (b.textContent || '').trim() === tabName);
      const alerts = [...document.querySelectorAll('.p11 .alert')].map(el => ({text: (el.innerText || '').trim().slice(0, 80), hidden: el.getBoundingClientRect().height === 0}));
      const visibleAlerts = alerts.filter(a => !a.hidden && a.text);
      const p11 = document.querySelector('.p11');
      return {cur: active ? active.getAttribute('aria-current') : null, visibleAlerts, len: p11 ? (p11.innerText || '').length : 0};
    }, name);
    if (r.cur !== 'page' || r.len < 20 || r.visibleAlerts.length) p11TabFails.push(`${name}(cur=${r.cur},alerts=${JSON.stringify(r.visibleAlerts)})`);
  }
  chk('C.p11-four-tabs', p11TabFails.length === 0, p11TabFails.length ? p11TabFails.join(' ; ') : '今日计划/薄弱项训练/AI 学习教练/学习统计 均可切换且无错误提示');
  const p11Net = netSummary(s.state);
  chk('C.p11-clean', p11Net === '', p11Net || 'clean');
  if (p11Net) netFails.push('p11 tabs: ' + p11Net);
  await auditPage(page, '1440-p11-tabs');
  await page.screenshot({path: shotPath('1440-p11-stats')});

  /* ============ G1. computed styles on P11: body bg + switch pills ============ */
  await page.locator('.p11 .learner-tabs').getByRole('button', {name: '今日计划', exact: true}).click();
  await sleep(500);
  await page.mouse.move(4, 4);
  await sleep(260);
  const g1 = await page.evaluate(() => {
    const cs = el => el ? getComputedStyle(el) : null;
    const bodyBg = cs(document.body).backgroundColor;
    const cur = cs(document.querySelector('.wf-tool-switch-item[aria-current="page"]'));
    const idle = cs(document.querySelector('.wf-tool-switch-item:not([aria-current="page"])'));
    const learnerTab = cs(document.querySelector('.p11 .learner-tabs button[aria-current="page"]'));
    const learnerIdle = cs(document.querySelector('.p11 .learner-tabs button:not([aria-current="page"])'));
    const firstBtn = document.querySelector('.p11 .learner-tabs button[aria-current="page"]');
    const r = firstBtn ? firstBtn.getBoundingClientRect() : {height: 0};
    const sw = document.querySelector('.wf-tool-switch-item[aria-current="page"]');
    const swr = sw ? sw.getBoundingClientRect() : {height: 0};
    return {bodyBg, curBg: cur ? cur.backgroundColor : '', curColor: cur ? cur.color : '', idleBg: idle ? idle.backgroundColor : '', idleColor: idle ? idle.color : '',
      learnerBg: learnerTab ? learnerTab.backgroundColor : '', learnerColor: learnerTab ? learnerTab.color : '', learnerIdleBg: learnerIdle ? learnerIdle.backgroundColor : '',
      tabHeight: r.height, switchHeight: swr.height};
  });
  chk('G1.body-bg', g1.bodyBg === 'rgb(247, 248, 242)', 'bodyBg=' + g1.bodyBg);
  chk('G1.switch-pill', g1.curBg === 'rgb(80, 125, 97)' && g1.curColor === 'rgb(255, 255, 255)' && g1.learnerBg === 'rgb(80, 125, 97)' && g1.learnerColor === 'rgb(255, 255, 255)',
    JSON.stringify(g1));
  chk('G1.switch-height', g1.switchHeight >= 44, 'h=' + g1.switchHeight);

  /* ============ D. P12 scene load + offline panel ============ */
  clearState(s.state);
  await openTool(page, TOOLS[1]);
  // Scenes list is data-dependent in the isolated preview DB: wait for either cards or the documented empty state.
  await page.waitForFunction(() => {
    const root = document.querySelector('section.p12');
    if (!root) return false;
    const text = root.innerText || '';
    return !!root.querySelector('.p12-scene-card') || text.includes('暂无已发布场景') || !!root.querySelector('.alert');
  }, null, {timeout: 20000});
  await sleep(400);
  const sceneCount = await page.locator('.p12-scene-card').count();
  let p12SceneDetail;
  if (sceneCount > 0) {
    await page.locator('.p12-scene-card').first().click();
    await page.locator('[data-testid="p12-masked"]').waitFor({state: 'visible', timeout: 12000});
    await sleep(400);
    const p12Scene = await page.evaluate(() => ({
      cards: document.querySelectorAll('.p12-scene-card').length,
      masked: (document.querySelector('[data-testid="p12-masked"]') || {}).innerText || '',
      activeCards: document.querySelectorAll('.p12-scene-card.active').length,
    }));
    chk('D.p12-scene-load', p12Scene.cards > 0 && p12Scene.masked.trim().length > 0 && p12Scene.activeCards === 1, `cards=${p12Scene.cards} masked="${p12Scene.masked.trim().slice(0, 30)}" active=${p12Scene.activeCards}`);
    chk('D.p12-scene-click', p12Scene.masked.trim().length > 0 && p12Scene.activeCards === 1, `masked len=${p12Scene.masked.trim().length} active=${p12Scene.activeCards}`);
  } else {
    const emptyInfo = await page.evaluate(() => {
      const root = document.querySelector('section.p12');
      return {text: root ? root.innerText : '', alerts: [...document.querySelectorAll('.p12 .alert')].map(el => el.innerText.trim().slice(0, 90))};
    });
    chk('D.p12-scene-load', emptyInfo.text.includes('暂无已发布场景') && emptyInfo.alerts.length === 0, 'empty state: 暂无已发布场景 (preview DB has no published scene) alerts=' + JSON.stringify(emptyInfo.alerts));
    rec('D.p12-scene-click', 'PARTIAL', '预览库当前无已发布 P12 场景：已验证空态加载，场景卡片点击未覆盖');
  }
  await page.screenshot({path: shotPath('1440-p12-scene')});
  const offToggle = page.locator('[data-testid="p12-offline-toggle"]');
  await offToggle.click();
  await page.locator('[data-testid="p12-offline-panel"]').waitFor({state: 'visible', timeout: 10000});
  await sleep(300);
  const offInfo = await page.evaluate(() => {
    const panel = document.querySelector('[data-testid="p12-offline-panel"]');
    const errs = [...document.querySelectorAll('[data-testid="p12-offline-errors"]')].filter(el => (el.innerText || '').trim()).map(el => el.innerText.trim().slice(0, 80));
    return {visible: !!panel && panel.getBoundingClientRect().height > 0, text: panel ? panel.innerText.slice(0, 120) : '', prefetch: !!document.querySelector('[data-testid="p12-prefetch"]'), errs};
  });
  chk('D.p12-offline-panel', offInfo.visible && offInfo.prefetch && offInfo.errs.length === 0, JSON.stringify(offInfo));
  await page.screenshot({path: shotPath('1440-p12-offline')});
  await offToggle.click();
  await sleep(300);
  const panelClosed = await page.evaluate(() => !document.querySelector('[data-testid="p12-offline-panel"]') || document.querySelector('[data-testid="p12-offline-panel"]').getBoundingClientRect().height === 0);
  chk('D.p12-offline-toggle-close', panelClosed, 'panel closed=' + panelClosed);
  const p12Net = netSummary(s.state);
  chk('D.p12-clean', p12Net === '', p12Net || 'clean');
  if (p12Net) netFails.push('p12: ' + p12Net);
  await auditPage(page, '1440-p12');

  /* ============ E. P13 six tabs + speaking note + speaking payload ============ */
  clearState(s.state);
  await openTool(page, TOOLS[2]);
  const noteCount = await page.locator('[data-testid="legacy-p13-speaking-note"]').count();
  const noteText = noteCount ? await page.locator('[data-testid="legacy-p13-speaking-note"]').innerText() : '';
  chk('E.p13-speaking-note', noteCount === 1 && noteText.includes('AI 口语陪练') && noteText.includes('旧版口语训练入口'), 'count=' + noteCount);
  const p13Tabs = [['exam', '考试训练'], ['reading', '阅读训练'], ['wrong', '错题本'], ['writing', '写作训练'], ['speaking', '口语训练'], ['ai', 'AI 候选题']];
  const p13Fails = [];
  for (const [key] of p13Tabs) {
    const btn = page.locator(`[data-testid="p13-tab-${key}"]`);
    await btn.click();
    await sleep(key === 'speaking' ? 900 : 550);
    const r = await page.evaluate(k => {
      const b = document.querySelector(`[data-testid="p13-tab-${k}"]`);
      const root = document.querySelector('[data-testid="p13"]');
      const alerts = [...document.querySelectorAll('.p13 .alert')].filter(el => el.getBoundingClientRect().height > 0 && (el.innerText || '').trim()).map(el => el.innerText.trim().slice(0, 90));
      return {cur: b ? b.getAttribute('aria-current') : null, alerts, len: root ? (root.innerText || '').length : 0};
    }, key);
    if (r.cur !== 'page' || r.len < 30 || r.alerts.length) p13Fails.push(`${key}(cur=${r.cur},alerts=${JSON.stringify(r.alerts)})`);
  }
  chk('E.p13-six-tabs', p13Fails.length === 0, p13Fails.length ? p13Fails.join(' ; ') : 'exam/reading/wrong/writing/speaking/ai 均切换成功');
  // speaking tab check separately: click again, verify payload + no alert
  await page.locator('[data-testid="p13-tab-speaking"]').click();
  await sleep(900);
  await page.locator('[data-testid="p13-speaking"]').waitFor({state: 'visible', timeout: 12000});
  const sp = await page.evaluate(() => ({
    text: (document.querySelector('[data-testid="p13-speaking"]') || {}).innerText || '',
    alerts: [...document.querySelectorAll('.p13 .alert')].filter(el => el.getBoundingClientRect().height > 0 && (el.innerText || '').trim()).map(el => el.innerText.trim().slice(0, 80)),
  }));
  const spokeReq = s.state.requests.some(r => r.url.includes('/p13/speaking/scenarios'));
  chk('E.p13-speaking-content', sp.text.trim().length > 10 && sp.alerts.length === 0 && spokeReq, `len=${sp.text.trim().length} req=${spokeReq} alerts=${JSON.stringify(sp.alerts)}`);
  await auditPage(page, '1440-p13');
  // AI tab for primary button style check
  await page.locator('[data-testid="p13-tab-ai"]').click();
  await sleep(500);
  await page.mouse.move(4, 4);
  await sleep(260);
  await auditPage(page, '1440-p13-ai');
  const g2 = await page.evaluate(() => {
    const box = document.querySelector('.p13 .box');
    const tabsActive = document.querySelector('.p13 .tabs button[aria-current]');
    const prim = document.querySelector('.p13 button.primary');
    const cs = el => el ? getComputedStyle(el) : null;
    const b = cs(box), t = cs(tabsActive), p = cs(prim);
    return {
      boxBg: b ? b.backgroundColor : '', boxRadius: b ? parseFloat(b.borderTopLeftRadius) : 0, boxBorder: b ? b.borderTopColor : '',
      tabBg: t ? t.backgroundColor : '', tabColor: t ? t.color : '',
      primBg: p ? p.backgroundColor : '', primColor: p ? p.color : '', primH: prim ? prim.getBoundingClientRect().height : 0,
      alt: cs(document.querySelector('.p13 .box')) ? '' : '',
    };
  });
  chk('G2.p13-card', g2.boxBg === 'rgb(255, 255, 255)' && g2.boxRadius >= 16 && g2.boxBorder === 'rgb(226, 233, 223)', JSON.stringify(g2));
  chk('G2.p13-primary', g2.primBg === 'rgb(80, 125, 97)' && g2.primColor === 'rgb(255, 255, 255)' && g2.primH >= 44, `bg=${g2.primBg} color=${g2.primColor} h=${g2.primH}`);
  chk('G2.p13-tabs', g2.tabBg === 'rgb(80, 125, 97)' && g2.tabColor === 'rgb(255, 255, 255)', `bg=${g2.tabBg} color=${g2.tabColor}`);
  const p13Net = netSummary(s.state);
  chk('E.p13-clean', p13Net === '', p13Net || 'clean');
  if (p13Net) netFails.push('p13: ' + p13Net);

  /* ============ F. P14 overview/empty, no 403 ============ */
  clearState(s.state);
  await openTool(page, TOOLS[3]);
  await page.waitForFunction(() => {
    const root = document.querySelector('[data-testid="p14"]');
    if (!root) return false;
    return !!root.querySelector('[data-testid="p14-summary"], [data-testid="p14-empty"]');
  }, null, {timeout: 25000});
  await sleep(700);
  const p14 = await page.evaluate(() => {
    const root = document.querySelector('[data-testid="p14"]');
    const err = document.querySelector('[data-testid="p14-error"]');
    const alerts = [...root.querySelectorAll('.alert')].filter(el => el.getBoundingClientRect().height > 0 && (el.innerText || '').trim()).map(el => el.innerText.trim().slice(0, 90));
    return {summary: !!root.querySelector('[data-testid="p14-summary"]'), empty: !!root.querySelector('[data-testid="p14-empty"]'), err: err ? err.innerText.slice(0, 90) : '', alerts,
      heatText: [...root.querySelectorAll('.heatcell')].slice(0, 1).map(el => getComputedStyle(el).color)};
  });
  chk('F.p14-overview', (p14.summary || p14.empty) && !p14.err && p14.alerts.length === 0, JSON.stringify(p14));
  const p14Net = netSummary(s.state);
  chk('F.p14-clean', p14Net === '', p14Net || 'clean');
  if (p14Net) netFails.push('p14: ' + p14Net);
  await auditPage(page, '1440-p14');
  await page.screenshot({path: shotPath('1440-p14-loaded')});

  await auditPage(page, '1440-extra');
  await s.context.close();

  /* ============ H. contrast + forbidden old blue aggregate ============ */
  chk('G.no-old-blue', audit.oldBlue.size === 0, audit.oldBlue.size ? [...audit.oldBlue].slice(0, 4).join(' ; ') : 'no rgb(30,90,168)/rgb(22,59,101) computed colors across legacy tools');
  const worst = audit.samples.slice().sort((a, b) => (a.ratio - a.need) - (b.ratio - b.need))[0];
  chk('H.contrast-aa', audit.contrast.size === 0, audit.contrast.size ? [...audit.contrast].slice(0, 4).join(' ; ') : `samples=${audit.samples.length} worst=${worst ? worst.label + ' ' + worst.sel + ' ' + worst.ratio + '/' + worst.need : 'n/a'}`);

  /* ============ I. prefers-reduced-motion ============ */
  const rm = await newSession(browser, {viewport: {width: 1440, height: 900}, reducedMotion: 'reduce'});
  await login(rm.page);
  await openTool(rm.page, TOOLS[0]);
  const rmInfo = await rm.page.evaluate(() => {
    const toSec = v => Math.max(...String(v).split(',').map(x => parseFloat(x) * (String(v).includes('ms') ? 0.001 : 1)));
    const el = document.querySelector('.wf-tool-switch-item');
    const btn = document.querySelector('.p11 .learner-tabs button');
    const cs1 = el ? getComputedStyle(el) : null;
    const cs2 = btn ? getComputedStyle(btn) : null;
    return {match: window.matchMedia('(prefers-reduced-motion: reduce)').matches,
      swTrans: cs1 ? cs1.transitionDuration : '', btnTrans: cs2 ? cs2.transitionDuration : '',
      swAnim: cs1 ? cs1.animationDuration : '', btnAnim: cs2 ? cs2.animationDuration : ''};
  });
  const durations = ['swTrans', 'btnTrans', 'swAnim', 'btnAnim'].flatMap(k =>
    String(rmInfo[k]).split(',').map(x => parseFloat(x) * (String(rmInfo[k]).includes('ms') ? 0.001 : 1)));
  const maxSec = Math.max(0, ...durations.filter(Number.isFinite));
  chk('I.reduced-motion', rmInfo.match && maxSec <= 0.05, JSON.stringify(rmInfo) + ' maxSec=' + maxSec);
  await rm.page.screenshot({path: shotPath('1440-p11-reduced-motion')});
  await rm.context.close();

  /* ============ J. responsive 768 + 390: overflow, bottom nav, touch sizes, screenshots ============ */
  for (const [width, height] of [[768, 1024], [390, 844]]) {
    const rs = await newSession(browser, {viewport: {width, height}, hasTouch: width <= 390});
    try {
      await login(rs.page);
      for (const tool of TOOLS) {
        clearState(rs.state);
        await openTool(rs.page, tool);
        await rs.page.waitForFunction(sel => {
          const el = document.querySelector(sel);
          if (!el) return false;
          const txt = el.innerText || '';
          if (sel === 'section.p11') return txt.includes('今日计划');
          if (sel === 'section.p12') return !!document.querySelector('.p12-scene-card, [data-testid="p12-empty"], .p12-placeholder') || txt.includes('四阶段');
          if (sel === '[data-testid="p13"]') return txt.includes('考试训练');
          if (sel === '[data-testid="p14"]') return !!document.querySelector('[data-testid="p14-summary"], [data-testid="p14-empty"]');
          return true;
        }, tool.anchor, {timeout: 20000}).catch(() => {});
        await sleep(450);
        const o = await rs.page.evaluate(() => ({
          sw: document.documentElement.scrollWidth, bw: document.body.scrollWidth, iw: window.innerWidth,
          rootSw: (() => { const r = document.querySelector('.wf-legacy-skin'); return r ? r.scrollWidth : 0; })(),
          rootCw: (() => { const r = document.querySelector('.wf-legacy-skin'); return r ? r.clientWidth : 0; })(),
        }));
        const noOverflow = o.sw <= o.iw + 1 && o.bw <= o.iw + 1;
        chk(`J.${width}.${tool.key}.overflow`, noOverflow, `sw=${o.sw} bodySw=${o.bw} iw=${o.iw}`);
        if (!noOverflow) overflowFails.push(`${width} ${tool.key}: sw=${o.sw} iw=${o.iw}`);
        await rs.page.screenshot({path: shotPath(`${width}-${tool.key}`)});
        if (width === 390) {
          const t = await rs.page.evaluate(() => {
            const heights = sel => [...document.querySelectorAll(sel)].filter(el => {
              const r = el.getBoundingClientRect();
              const cs = getComputedStyle(el);
              return r.width > 0 && r.height > 0 && cs.display !== 'none' && cs.visibility !== 'hidden';
            }).map(el => Math.round(el.getBoundingClientRect().height * 10) / 10);
            const switchRects = [...document.querySelectorAll('.wf-tool-switch-item')].map(el => el.getBoundingClientRect());
            const bn = document.querySelector('.wf-bottom-nav');
            const bnRect = bn ? bn.getBoundingClientRect() : null;
            return {
              bottomNavVisible: !!bnRect && bnRect.height > 0 && getComputedStyle(bn).display !== 'none',
              bottomNavButtons: heights('.wf-bottom-nav button'),
              switchHeights: heights('.wf-tool-switch-item'),
              switchMaxRight: switchRects.length ? Math.max(...switchRects.map(r => r.right)) : 0,
              iw: window.innerWidth,
              tabs: heights('.p11 .learner-tabs button, .p13 .tabs button, .p16-sub button, .p12-stage-tabs button'),
              smallButtons: [...document.querySelectorAll('.wf-legacy-skin button')].filter(el => {
                const r = el.getBoundingClientRect();
                const cs = getComputedStyle(el);
                if (r.width <= 0 || r.height <= 0 || cs.display === 'none' || cs.visibility === 'hidden') return false;
                if (el.closest('.p12-stage-tabs, .p13 .tabs, .p16-sub, .p11 .learner-tabs')) return false;
                return r.height < 43.5;
              }).slice(0, 5).map(el => (el.getAttribute('data-testid') || el.className || el.tagName) + '@' + Math.round(el.getBoundingClientRect().height)),
            };
          });
          const bad = [];
          if (!t.bottomNavVisible) bad.push('bottom nav hidden');
          if (t.bottomNavButtons.some(h => h < 43.5)) bad.push('bottom nav btn ' + t.bottomNavButtons.join('/'));
          if (t.switchHeights.some(h => h < 43.5)) bad.push('switch btn ' + t.switchHeights.join('/'));
          if (t.switchMaxRight > t.iw + 1) bad.push('switch overflow right=' + t.switchMaxRight);
          if (t.tabs.some(h => h < 43.5)) bad.push('tabs ' + t.tabs.join('/'));
          if (t.smallButtons.length) bad.push('small buttons ' + t.smallButtons.join(','));
          const okTouch = bad.length === 0;
          if (tool.key === 'p11') chk('J.390.bottom-nav', t.bottomNavVisible && t.bottomNavButtons.length >= 5 && t.bottomNavButtons.every(h => h >= 43.5), `visible=${t.bottomNavVisible} heights=${t.bottomNavButtons.join(',')}`);
          chk(`J.390.${tool.key}.touch`, okTouch, okTouch ? `bottomNav=${t.bottomNavButtons.join('/')} switch=${t.switchHeights.join('/')} tabs=${t.tabs.join('/')}` : bad.join(' ; '));
          if (!okTouch) touchFails.push(`${tool.key}: ${bad.join(',')}`);
        }
        const net = netSummary(rs.state);
        if (net) netFails.push(`${width} ${tool.key}: ${net}`);
        chk(`J.${width}.${tool.key}.clean`, net === '', net || 'clean');
      }
    } finally {
      await rs.context.close();
    }
  }
} catch (error) {
  rec('RUN-ERROR', 'FAIL', String(error && error.stack || error).split('\n').slice(0, 3).join(' | '));
} finally {
  await browser.close().catch(() => {});
}

const summary = {
  total: rows.length,
  pass: rows.filter(r => r.status === 'PASS').length,
  fail: rows.filter(r => r.status === 'FAIL').length,
  partial: rows.filter(r => r.status === 'PARTIAL').length,
  notTested: rows.filter(r => r.status === 'NOT TESTED').length,
};
fs.mkdirSync(OUT, {recursive: true});
fs.writeFileSync(OUTJSON, JSON.stringify(rows, null, 2));
console.log('SUMMARY', JSON.stringify(summary));
process.exit(summary.fail > 0 ? 1 : 0);
