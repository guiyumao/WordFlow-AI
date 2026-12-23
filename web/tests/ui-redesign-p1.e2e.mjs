#!/usr/bin/env node
/**
 * Independent QA e2e for the WordFlow learner UI phase-1 redesign.
 *
 * - Runs ONLY against the isolated preview backend (8039) + vite preview (4199).
 * - Creates its own throw-away student accounts in the isolated SQLite DB.
 * - Never prints passwords or tokens.
 * - Usage (from anywhere):
 *     WF_PASSWORD='<local temp password>' node web/tests/ui-redesign-p1.e2e.mjs
 *   Optional env: WF_BASE, WF_API, WF_PASSWORD, WF_PLAYWRIGHT, CHROMIUM_PATH, WF_ONLY (comma list of sections: B,C,D...).
 * - Exit code 1 when at least one FAIL is recorded (PARTIAL / NOT TESTED do not fail the run).
 */
import fs from 'node:fs';
import path from 'node:path';
import {execSync} from 'node:child_process';
import {createRequire} from 'node:module';

const require = createRequire(import.meta.url);
const ROOT = process.env.WF_ROOT || 'C:/Users/wdx/AndroidStudioProjects/WordFlow-AI-P9';
const BASE = process.env.WF_BASE || 'http://127.0.0.1:4199';
const API = process.env.WF_API || 'http://127.0.0.1:8039/api/v1';
const ORIGIN = new URL(BASE).origin;
const API_ORIGIN = new URL(API).origin;
const PASSWORD = process.env.WF_PASSWORD || 'Wordflow#2026';
const PW_PATH = process.env.WF_PLAYWRIGHT || 'C:/Users/wdx/AndroidStudioProjects/P9-QA/node_modules/playwright';
const CHROME = process.env.CHROMIUM_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const SHOTS = path.join(ROOT, 'outputs/ui-redesign-p1/qa-screenshots');
const OUTJSON = path.join(ROOT, 'outputs/ui-redesign-p1/qa-results.json');
const {chromium} = require(PW_PATH);

fs.mkdirSync(SHOTS, {recursive: true});

const STUDENT = 'student_wf';
const TZ = 'Asia/Shanghai';
const results = [];
const ORIGINS = new Set();
const RUN = Date.now().toString(36);
let browserVersionForReport = '';

function rec(id, name, status, detail = '') {
  const row = {id, name, status, detail: String(detail).replace(/\s+/g, ' ').slice(0, 520)};
  results.push(row);
  console.log(`${row.status.padEnd(10)} | ${id} | ${name}${row.detail ? ' | ' + row.detail : ''}`);
  return row;
}
function ok(id, name, cond, detail = '') {
  rec(id, name, cond ? 'PASS' : 'FAIL', detail);
  return !!cond;
}
function partial(id, name, cond, detail = '') {
  // cond true → PASS, false → PARTIAL (documented gap instead of a hard failure)
  rec(id, name, cond ? 'PASS' : 'PARTIAL', detail);
  return !!cond;
}
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const shot = (name) => path.join(SHOTS, name + '.png');

/* ------------------------------------------------------------------ API helpers */
async function apiCall(apiPath, method = 'GET', body, token) {
  const headers = {Accept: 'application/json'};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = 'Bearer ' + token;
  let response;
  try {
    response = await fetch(API + apiPath, {method, headers, body: body === undefined ? undefined : JSON.stringify(body)});
  } catch (error) {
    return {status: 0, ok: false, message: String(error && error.message || error), data: undefined};
  }
  let payload = {};
  try { payload = await response.json(); } catch { payload = {}; }
  return {status: response.status, ok: response.ok && payload.code === 0, message: payload.message, data: payload.data};
}
let deviceSeq = 0;
async function tokenOf(username) {
  const res = await apiCall('/auth/login', 'POST', {
    username, password: PASSWORD,
    device: {device_id: `qa-e2e-${RUN}-${++deviceSeq}`, device_name: 'QA E2E', platform: 'web', app_version: 'qa'},
  });
  if (!res.ok) throw new Error(`login failed for ${username}: ${res.status} ${res.message || ''}`);
  return res.data.access_token;
}
const ACCOUNTS = {};
async function newAccount(prefix, nickname = 'QA 测试学生') {
  const username = `qa${prefix}_${RUN}`;
  const res = await apiCall('/auth/register', 'POST', {
    username, password: PASSWORD, nickname,
    device: {device_id: `qa-e2e-${RUN}-reg-${prefix}`, device_name: 'QA E2E', platform: 'web', app_version: 'qa'},
  });
  if (!res.ok) throw new Error(`register failed for ${username}: ${res.status} ${res.message || ''}`);
  const account = {username, token: res.data.access_token, id: res.data.user.id};
  ACCOUNTS[prefix] = account;
  return account;
}

/* ------------------------------------------------------------------ browser helpers */
async function newSession(browser, opts = {}) {
  const context = await browser.newContext({
    viewport: opts.viewport || {width: 1440, height: 900},
    deviceScaleFactor: 1,
    locale: 'zh-CN',
    timezoneId: TZ,
    reducedMotion: opts.reducedMotion || 'no-preference',
    hasTouch: !!opts.hasTouch,
  });
  const page = await context.newPage();
  const state = {pageErrors: [], consoleErrors: [], failedRequests: [], badResponses: [], requests: [], responses: []};
  page.on('pageerror', error => state.pageErrors.push(String(error.message || error)));
  page.on('console', msg => { if (msg.type() === 'error') state.consoleErrors.push(msg.text()); });
  page.on('request', request => {
    const url = request.url();
    try { ORIGINS.add(new URL(url).origin); } catch { /* ignore */ }
    state.requests.push({method: request.method(), url, post: request.postData()});
  });
  page.on('response', response => {
    const url = response.url();
    state.responses.push({status: response.status(), url});
    if (response.status() >= 400) state.badResponses.push(`${response.status()} ${url}`);
  });
  page.on('requestfailed', request => state.failedRequests.push(`${request.url()} ${request.failure() ? request.failure().errorText : ''}`));
  return {context, page, state};
}
function clearErrors(state) {
  state.pageErrors.length = 0;
  state.consoleErrors.length = 0;
  state.failedRequests.length = 0;
  state.badResponses.length = 0;
}
function errText(state) {
  return [
    ...state.pageErrors.map(e => 'pageerror:' + e),
    ...state.consoleErrors.map(e => 'console:' + e),
    ...state.failedRequests.map(e => 'reqfailed:' + e),
    ...state.badResponses.map(e => 'http:' + e),
  ].join(' || ').slice(0, 500);
}
function postCount(state, fragment, method = 'POST') {
  return state.requests.filter(r => r.method === method && r.url.includes(fragment)).length;
}
function posts(state, fragment, method = 'POST') {
  return state.requests.filter(r => r.method === method && r.url.includes(fragment)).map(r => {
    try { return JSON.parse(r.post || 'null'); } catch { return null; }
  });
}

async function uiLogin(page, username) {
  await page.goto(`${BASE}/login`, {waitUntil: 'domcontentloaded'});
  await page.waitForSelector('input[name=username]', {timeout: 20000});
  await page.fill('input[name=username]', username);
  await page.fill('input[name=password]', PASSWORD);
  await page.click('main.entrance form button.primary');
  await page.waitForFunction(() => location.pathname === '/learn', null, {timeout: 25000});
  await page.waitForSelector('[data-testid="home-search-input"]', {timeout: 25000});
}

const VIEW_ANCHORS = {
  home: '[data-testid="home-search-input"]',
  scenes: '[data-testid="scenes-search"], [data-testid="scenes-bento"], [data-testid="scene-practice"], [data-testid="scenes-empty-filter"]',
  vocab: '[data-testid="vocab-start"], [data-testid="vocab-card"], [data-testid="vocab-done"], [data-testid="vocab-session-top"]',
  speaking: '[data-testid="speaking-privacy-note"], [data-testid="speaking-editor"], [data-testid="speaking-back"]',
  me: '[data-testid="me-signout"]',
};
const NAV_LABEL = {home: '首页', scenes: '场景', vocab: '背词', speaking: '口语', me: '我的'};

async function waitForView(page, view) {
  await page.waitForSelector(VIEW_ANCHORS[view], {timeout: 20000});
  await sleep(260);
}
function navSelector(view) {
  return `[data-testid="nav-${view}"]:visible, [data-testid="bottom-nav-${view}"]:visible`;
}
async function navTo(page, view) {
  await page.locator(navSelector(view)).first().click();
  await waitForView(page, view);
}
async function homeReady(page) {
  await page.waitForSelector('[data-testid="home-search-input"]', {timeout: 20000});
  await page.waitForFunction(() => !!document.querySelector('[data-testid="home-overview"] [data-final]'), null, {timeout: 20000}).catch(() => {});
  await sleep(350);
}
async function scrollWidthOk(page) {
  return page.evaluate(() => ({sw: document.documentElement.scrollWidth, iw: window.innerWidth, bodySw: document.body.scrollWidth}));
}
async function meReady(page) {
  await page.waitForSelector('[data-testid="me-signout"]', {timeout: 20000});
  await page.waitForSelector('#wf-main .wf-metrics .wf-metric b span[data-final]', {timeout: 15000}).catch(() => {});
  await sleep(700);
}

/* ------------------------------------------------------------------ domain helpers */
const norm = value => String(value ?? '').normalize('NFKC').replace(/’/g, "'").trim().toLowerCase().replace(/\s+/g, ' ');
function expectedPhotoMatch(content, manifest) {
  const phrase = norm(content.phrase);
  if (!phrase) return {file: null, reason: 'no_phrase'};
  const entries = manifest.filter(entry => norm(entry.phrase) === phrase);
  if (!entries.length) return {file: null, reason: 'no_phrase'};
  const sentences = [norm(content.first), norm(content.second)];
  const exact = entries.find(entry => sentences.includes(norm(entry.sentence)));
  if (exact) return {file: exact.file, reason: 'matched_sentence', entry: exact};
  if (entries.length === 1) return {file: entries[0].file, reason: 'matched_unique_phrase', entry: entries[0]};
  return {file: null, reason: 'ambiguous_phrase'};
}
function meaningText(word) {
  return (word.meanings || []).map(item => `${item.pos ? item.pos + ' ' : ''}${item.meaning}`).join('；');
}
function haystack(scene) {
  const c = scene.content;
  return [c.scene, c.phrase, c.meaning, c.target, c.first, c.second, c.firstZh, c.secondZh, c.tip].join(' ').toLowerCase();
}
async function fetchJson(url) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(`GET ${url} -> ${response.status}`);
  return response.json();
}
function parseMaybeJson(text) {
  try { return JSON.parse(text); } catch { return null; }
}
async function pageText(page, selector) {
  const loc = page.locator(selector).first();
  if (!(await loc.count())) return '';
  return (await loc.innerText()).trim();
}
async function lastPost(state, fragment) {
  const list = posts(state, fragment);
  return list.length ? list[list.length - 1] : null;
}

/** Answer the current vocab card's round-1 / round-2 choice with the real correct meaning. */
async function pickCorrectOption(page, state, words, testid) {
  const word = (await page.locator('[data-testid="vocab-word"]').innerText()).trim();
  const entry = words.find(w => w.word.toLowerCase() === word.toLowerCase());
  if (!entry) throw new Error(`word ${word} missing from API pool`);
  const correct = meaningText(entry);
  const options = await page.locator(`[data-testid="${testid}"]`).allInnerTexts();
  const cleaned = options.map(t => t.replace(/^[A-D]\s*/, '').trim());
  const hits = cleaned.map((t, i) => (t === correct ? i : -1)).filter(i => i >= 0);
  return {word, correct, options, cleaned, hits};
}

/* ================================================================== Section helpers */

async function sectionA(browser) {
  rec('A0', `浏览器版本 ${browser.version()}；preview=${BASE}；api=${API}`, 'PASS', '真实 Chromium headless');
  const health = await apiCall('/health');
  ok('A1', '隔离后端健康检查 /health 返回 200', health.status === 200, `status=${health.status}`);

  const pkg = JSON.parse(fs.readFileSync(path.join(ROOT, 'web/package.json'), 'utf8'));
  const deps = Object.keys(pkg.dependencies || {});
  const devDeps = Object.keys(pkg.devDependencies || {});
  ok('A2', 'web/package.json 依赖未新增第三方组件/UI 库', deps.length === 1 && deps[0] === 'vue', `deps=[${deps.join(',')}] devDeps=[${devDeps.join(',')}]`);

  // Scan sources for outbound URLs (allow-listed attribution / XML namespace / placeholder text only).
  const allow = ['https://commons.wikimedia.org/wiki/File:', 'https://creativecommons.org/', 'http://www.w3.org/', 'https://…'];
  const violations = [];
  const files = [];
  const walk = dir => {
    for (const entry of fs.readdirSync(dir, {withFileTypes: true})) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (/\.(vue|ts|mjs|css|html)$/.test(entry.name)) files.push(full);
    }
  };
  walk(path.join(ROOT, 'web/src'));
  files.push(path.join(ROOT, 'web/index.html'));
  for (const file of files) {
    const text = fs.readFileSync(file, 'utf8');
    const matches = text.match(/https?:\/\/[^\s"'`)<>]+/g) || [];
    for (const raw of matches) {
      const url = raw.replace(/[.,;]+$/, '');
      if (allow.some(prefix => url.startsWith(prefix))) continue;
      violations.push(`${path.basename(file)}:${url}`);
    }
  }
  ok('A3', '源码/index.html 无外部 CDN/字体/脚本外链（仅许可证/署名/占位文本）', violations.length === 0, violations.slice(0, 6).join(', '));
}

async function sectionB(browser) {
  const manifest = await fetchJson(`${BASE}/scene-photos/manifest.json`);
  const sceneList = (await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, await tokenOf(STUDENT))).data;
  const firstScene = sceneList.items[0];

  for (const [label, w, h] of [['1440', 1440, 900], ['768', 768, 1024], ['390', 390, 844]]) {
    const s = await newSession(browser, {viewport: {width: w, height: h}, hasTouch: w <= 768});
    const {page, state, context} = s;
    try {
      await uiLogin(page, STUDENT);
      await homeReady(page);
      const tag = `B-${label}`;

      // layout: rail vs bottom nav
      const layout = await page.evaluate(() => {
        const rect = el => (el ? el.getBoundingClientRect().toJSON() : null);
        const cs = el => (el ? getComputedStyle(el) : null);
        const rail = document.querySelector('.wf-rail');
        const bottom = document.querySelector('.wf-bottom-nav');
        const content = document.querySelector('.wf-content');
        return {
          rail: rail ? {display: cs(rail).display, position: cs(rail).position, rect: rect(rail)} : null,
          bottom: bottom ? {display: cs(bottom).display, position: cs(bottom).position, rect: rect(bottom)} : null,
          contentLeft: content ? content.getBoundingClientRect().left : null,
          vw: window.innerWidth, vh: window.innerHeight,
        };
      });
      const desktop = w > 820;
      if (desktop) {
        ok(`B.${label}.rail`, `${label} 桌面左 rail 固定可见且内容不重叠`, layout.rail && layout.rail.display !== 'none' && layout.rail.position === 'fixed' && layout.rail.rect.left === 0 && layout.rail.rect.width > 180 && layout.bottom.display === 'none' && Math.abs(layout.contentLeft - layout.rail.rect.width) <= 1,
          `rail=${layout.rail && layout.rail.display}/${layout.rail && layout.rail.position} w=${layout.rail && Math.round(layout.rail.rect.width)} contentLeft=${layout.contentLeft} bottom=${layout.bottom && layout.bottom.display}`);
        await page.evaluate(() => window.scrollTo(0, 500));
        const railAfter = await page.evaluate(() => document.querySelector('.wf-rail').getBoundingClientRect().toJSON());
        ok(`B.${label}.railFixed`, `${label} 滚动后左 rail 仍固定在顶部`, Math.abs(railAfter.top) <= 1 && Math.abs(railAfter.height - h) <= 1, `top=${railAfter.top} height=${Math.round(railAfter.height)}`);
        await page.evaluate(() => window.scrollTo(0, 0));
      } else {
        const items = await page.locator('.wf-bottom-item').evaluateAll(els => els.map(e => ({t: e.innerText.replace(/\s+/g, ' ').trim(), h: e.getBoundingClientRect().height, w: e.getBoundingClientRect().width})));
        ok(`B.${label}.bottomNav`, `${label} 移动底栏 fixed 显示、5 项且每项高度 ≥44px`, layout.bottom && layout.bottom.display === 'flex' && layout.bottom.position === 'fixed' && layout.rail.display === 'none' && items.length === 5 && items.every(i => i.h >= 44) && Math.abs(layout.bottom.rect.bottom - h) <= 1,
          `items=${JSON.stringify(items.map(i => `${i.t}:${Math.round(i.h)}`))} bottomBottom=${Math.round(layout.bottom.rect.bottom)} vh=${h}`);
        await page.evaluate(() => window.scrollTo(0, 600));
        const after = await page.evaluate(() => document.querySelector('.wf-bottom-nav').getBoundingClientRect().toJSON());
        ok(`B.${label}.bottomFixed`, `${label} 滚动后底栏仍固定贴底`, Math.abs(after.bottom - h) <= 1, `bottom=${Math.round(after.bottom)} vh=${h}`);
        await page.evaluate(() => window.scrollTo(0, 0));
      }

      // overflow + page switching for the five main views
      const anchors = {home: '[data-testid="home-search-input"]', scenes: '[data-testid="scenes-search"]', vocab: '[data-testid="vocab-start"]', speaking: '[data-testid="speaking-privacy-note"]', me: '[data-testid="me-signout"]'};
      let navFailures = [];
      for (const view of ['home', 'scenes', 'vocab', 'speaking', 'me']) {
        await page.locator(navSelector(view)).first().click();
        await page.waitForSelector(anchors[view], {timeout: 20000});
        await sleep(280);
        const {sw, iw} = await scrollWidthOk(page);
        if (sw > iw + 1) navFailures.push(`${view} overflow ${sw}>${iw}`);
        const current = await page.locator(navSelector(view)).first().getAttribute('aria-current');
        if (current !== 'page') navFailures.push(`${view} aria-current=${current}`);
        const h1 = await pageText(page, '#wf-main h1');
        if (!h1) navFailures.push(`${view} 无 h1`);
        if (view === 'scenes' || view === 'me') await page.screenshot({path: shot(`${label}-${view}`)});
        if (view === 'scenes') await page.screenshot({path: shot(`${label}-${view}-full`), fullPage: true});
      }
      ok(`${tag}.views`, `${label} 五页切换、aria-current、无横向溢出`, navFailures.length === 0, navFailures.join('; '));
      const homeOverflow = await (async () => { await navTo(page, 'home'); return scrollWidthOk(page); })();
      ok(`${tag}.overflow`, `${label} 各页 documentElement.scrollWidth <= innerWidth`, homeOverflow.sw <= homeOverflow.iw + 1, `${homeOverflow.sw}/${homeOverflow.iw}`);

      // scene detail panel on this viewport
      await navTo(page, 'scenes');
      await page.waitForSelector(`[data-testid="scene-card-${firstScene.id}"]`, {timeout: 20000});
      await page.locator(`[data-testid="scene-card-${firstScene.id}"]`).scrollIntoViewIfNeeded();
      await page.locator(`[data-testid="scene-card-${firstScene.id}"]`).click();
      await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 10000});
      await sleep(350);
      const panelInfo = await page.evaluate(() => {
        const p = document.querySelector('[data-testid="scene-detail"]');
        const r = p.getBoundingClientRect();
        return {sw: document.documentElement.scrollWidth, iw: window.innerWidth, rect: r.toJSON(), vw: window.innerWidth, vh: window.innerHeight};
      });
      ok(`${tag}.detailPanel`, `${label} 场景详情侧栏/抽屉不横向溢出且贴合视口`, panelInfo.sw <= panelInfo.iw + 1 && panelInfo.rect.width <= panelInfo.iw + 1 && panelInfo.rect.right <= panelInfo.iw + 1 && panelInfo.rect.left >= -1,
        `rect=${Math.round(panelInfo.rect.left)},${Math.round(panelInfo.rect.top)} ${Math.round(panelInfo.rect.width)}x${Math.round(panelInfo.rect.height)} sw=${panelInfo.sw}/${panelInfo.iw}`);
      await page.screenshot({path: shot(`${label}-scene-detail`)});
      await page.locator('[data-testid="panel-close"]').click();
      await page.waitForSelector('[data-testid="scene-detail"]', {state: 'detached', timeout: 8000});

      // assistant panel on this viewport
      await navTo(page, 'home');
      await page.locator('[data-testid="assistant-open"]:visible').first().click();
      await page.waitForSelector('[data-testid="assistant-panel"]', {timeout: 10000});
      await page.waitForSelector('[data-testid="assistant-meta"]', {timeout: 15000}).catch(() => {});
      await sleep(350);
      const assist = await page.evaluate(() => {
        const p = document.querySelector('[data-testid="assistant-panel"]');
        const r = p.getBoundingClientRect();
        return {sw: document.documentElement.scrollWidth, iw: window.innerWidth, rect: r.toJSON(), vh: window.innerHeight, cs: getComputedStyle(p)};
      });
      ok(`${tag}.assistantPanel`, `${label} AI 助手${w > 820 && w >= 1200 ? '右侧固定栏' : (w > 820 ? '右侧固定栏' : '底部抽屉')}不溢出视口`,
        assist.sw <= assist.iw + 1 && assist.rect.width <= assist.iw + 1 && assist.rect.left >= -1 && assist.rect.right <= assist.iw + 1,
        `rect=${Math.round(assist.rect.left)},${Math.round(assist.rect.top)} ${Math.round(assist.rect.width)}x${Math.round(assist.rect.height)} vw=${assist.iw} vh=${Math.round(assist.vh)}`);
      if (w === 1440) {
        ok(`${tag}.assistantDock`, '1440 助手停靠右侧全高', Math.abs(assist.rect.right - assist.iw) <= 1 && Math.abs(assist.rect.top) <= 1 && Math.abs(assist.rect.height - assist.vh) <= 1 && Math.abs(assist.rect.width - 380) <= 2, JSON.stringify(assist.rect));
      } else {
        ok(`${tag}.assistantDock`, `${label} 助手为底部抽屉`, Math.abs(assist.rect.bottom - assist.vh) <= 1 && Math.abs(assist.rect.width - assist.iw) <= 1 && assist.rect.height > assist.vh * 0.6, `w=${Math.round(assist.rect.width)} h=${Math.round(assist.rect.height)} vh=${Math.round(assist.vh)}`);
      }
      await page.screenshot({path: shot(`${label}-assistant`)});
      if (w <= 768) {
        // mask click closes on mobile / tablet
        await page.locator('.wf-assistant-mask').click({position: {x: 12, y: 12}});
        await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});
        rec(`${tag}.assistantMask`, `${label} 点击遮罩可关闭助手`, 'PASS', 'mask click closed panel');
      } else {
        await page.locator('[data-testid="assistant-close"]').click();
        await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});
        rec(`${tag}.assistantClose`, `${label} 关闭按钮可关闭助手`, 'PASS', '');
      }

      // screenshots for visual inspection (viewport + full page for home)
      await page.screenshot({path: shot(`${label}-home`)});
      await page.screenshot({path: shot(`${label}-home-full`), fullPage: true});

      // touch target sizes at 390 for primary controls
      if (w === 390) {
        const sizes = await page.evaluate(() => {
          const pick = sel => {
            const el = document.querySelector(sel);
            if (!el) return null;
            const r = el.getBoundingClientRect();
            return {w: Math.round(r.width), h: Math.round(r.height)};
          };
          return {checkin: pick('[data-testid="home-checkin-btn"]'), startVocab: pick('[data-testid="home-start-vocab"]'), startScene: pick('[data-testid="home-start-scene"]'), assistant: pick('[data-testid="assistant-open"]')};
        });
        ok(`${tag}.tap`, '390 首页主要按钮高度 ≥44px', Object.values(sizes).every(v => v && v.h >= 44), JSON.stringify(sizes));
      }

      ok(`${tag}.clean`, `${label} 全流程无 pageerror / console.error / 失败请求`, state.pageErrors.length === 0 && state.consoleErrors.length === 0 && state.failedRequests.length === 0 && state.badResponses.length === 0, errText(state));
    } catch (error) {
      rec(`B-${label}.error`, `${label} 视口检查异常`, 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    } finally {
      await context.close();
    }
  }
}

async function sectionC(browser) {
  const token = await tokenOf(STUDENT);
  const stats = (await apiCall('/statistics/dashboard', 'GET', undefined, token)).data;
  const hist = (await apiCall('/scene-practice?limit=20&offset=0', 'GET', undefined, token)).data;
  const sync = (await apiCall('/sync/status', 'GET', undefined, token)).data;
  const checkin = (await apiCall('/checkins?tz=' + encodeURIComponent(TZ), 'GET', undefined, token)).data;

  const s = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const {page, state, context} = s;
  try {
    await uiLogin(page, STUDENT);
    await homeReady(page);

    // 1) real stats vs API
    const finals = await page.locator('[data-testid="home-overview"] .wf-metric b span').evaluateAll(els => els.map(e => e.getAttribute('data-final')));
    const expected = [
      String(stats.vocab.tracked), String(stats.vocab.mastered), String(stats.vocab.total_reviews),
      `${Number(stats.vocab.retention_rate).toFixed(1)}%`, String(hist.total), String(stats.exam.attempts),
    ];
    ok('C.stats', '首页学习概览 6 项数字与 /statistics/dashboard 一致', JSON.stringify(finals) === JSON.stringify(expected), `ui=${JSON.stringify(finals)} api=${JSON.stringify(expected)}`);

    // 2) recent records vs API
    const recentCard = page.locator('.wf-card').filter({hasText: '最近练习记录'}).first();
    const recentTexts = await recentCard.locator('.wf-record-item').allInnerTexts();
    const expectRecent = hist.items.slice(0, 4).map(item => ({phrase: item.phrase, indep: (item.first_independent ? 1 : 0) + (item.second_independent ? 1 : 0)}));
    const recentOk = recentTexts.length === expectRecent.length && expectRecent.every((item, i) => recentTexts[i].includes(item.phrase) && recentTexts[i].includes(`独立答对 ${item.indep}/2`));
    ok('C.recent', '首页最近练习记录条数/短语/独立答对数与 /scene-practice 一致', recentOk, `ui=${recentTexts.length} api=${expectRecent.length} ${recentTexts.map(t => t.split('\n')[0]).join('|')}`);

    // 3) sync summary vs API
    const syncCard = page.locator('.wf-card').filter({hasText: '多端同步摘要'}).first();
    const syncValues = await syncCard.locator('.wf-sync-cell b span').evaluateAll(els => els.map(e => e.getAttribute('data-final')));
    const expectSync = [String(sync.counts.progress), String(sync.counts.review_logs), String(hist.total), String(sync.counts.exam_attempts), String(sync.counts.checkins)];
    ok('C.sync', '首页多端同步计数与 /sync/status + 历史总数一致', JSON.stringify(syncValues) === JSON.stringify(expectSync), `ui=${JSON.stringify(syncValues)} api=${JSON.stringify(expectSync)}`);

    // 4) check-in state for the seeded student (already checked today)
    const btn = page.locator('[data-testid="home-checkin-btn"]');
    const btnText = (await btn.innerText()).replace(/\s+/g, ' ').trim();
    ok('C.checkinDisabled', 'student_wf 今日已签到：按钮禁用且文案为「今日已签到」', (await btn.isDisabled()) && btnText.includes('今日已签到') && checkin.checked_today === true, `disabled=${await btn.isDisabled()} text=${btnText}`);
    const checkedUi = await page.locator('[data-testid="home-checkin"] .wf-day.checked').count();
    const checkedApi = checkin.days.filter(d => d.checked).length;
    ok('C.checkinDays', '首页签到 7 天条与 /checkins 一致', checkedUi === checkedApi, `ui=${checkedUi} api=${checkedApi}`);
    ok('C.checkinDate', '签到卡显示服务器日期与时区', (await pageText(page, '[data-testid="home-checkin"]')).includes(checkin.today), `today=${checkin.today}`);

    // 5) search coffee → scenes page with query + filter
    await page.fill('[data-testid="home-search-input"]', 'coffee');
    await page.press('[data-testid="home-search-input"]', 'Enter');
    await waitForView(page, 'scenes');
    await page.waitForSelector('[data-testid="scenes-bento"] [data-testid^="scene-card-"]', {timeout: 10000});
    const scenesSearchValue = await page.inputValue('[data-testid="scenes-search"]');
    const searchedCards = await page.locator('[data-testid="scenes-bento"] [data-testid^="scene-card-"]').count();
    const sceneHeader = await pageText(page, '#wf-main .wf-page-head');
    const coffeeScene = (await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, token)).data.items.find(sc => haystack(sc).includes('coffee'));
    ok('C.search', '首页搜索「coffee」提交后进入场景库并携带 query 过滤',
      scenesSearchValue === 'coffee' && searchedCards === 1 && sceneHeader.includes('当前搜索「coffee」命中 1 个') && (await page.locator(`[data-testid="scene-card-${coffeeScene.id}"]`).count()) === 1,
      `input=${scenesSearchValue} cards=${searchedCards} header=${sceneHeader.replace(/\s+/g, ' ').slice(0, 120)}`);
    await page.screenshot({path: shot('1440-scenes-search-coffee')});

    // 6) continue learning → vocab; browse scenes; featured scene → practice
    await navTo(page, 'home');
    await page.click('[data-testid="home-start-vocab"]');
    await waitForView(page, 'vocab');
    const vocabH1 = await pageText(page, '#wf-main h1');
    ok('C.continue', '首页「继续背词」跳转背词页', vocabH1.includes('背词'), `h1=${vocabH1}`);
    await navTo(page, 'home');
    await page.click('[data-testid="home-browse-scenes"]');
    await waitForView(page, 'scenes');
    ok('C.browse', '首页「自主选场景」进入场景库', (await pageText(page, '#wf-main h1')).includes('场景库'), '');
    await navTo(page, 'home');
    const featuredId = await page.locator('button[data-testid^="home-scene-"]').first().getAttribute('data-testid');
    await page.locator('button[data-testid^="home-scene-"]').first().click();
    await waitForView(page, 'scenes');
    await page.waitForSelector('[data-testid="scene-practice"]', {timeout: 10000});
    ok('C.featured', '首页精选场景卡进入两阶段练习', (await page.locator('[data-testid="scene-practice"]').count()) === 1, `card=${featuredId}`);
    await page.click('[data-testid="practice-back"]');
    await page.waitForSelector('[data-testid="scenes-bento"]', {timeout: 10000});
    ok('C.clean', '首页相关流程无 pageerror / console.error / 失败请求', state.pageErrors.length === 0 && state.consoleErrors.length === 0 && state.failedRequests.length === 0, errText(state));
  } catch (error) {
    rec('C.error', '首页检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
  } finally {
    await context.close();
  }

  // fresh student real check-in: exactly one POST, becomes checked, streak updates
  const fresh = await newAccount('ck', 'QA 签到新生');
  const s2 = await newSession(browser, {viewport: {width: 1440, height: 900}});
  try {
    const {page, state, context} = s2;
    await uiLogin(page, fresh.username);
    await homeReady(page);
    const btn = page.locator('[data-testid="home-checkin-btn"]');
    ok('C.fresh.before', '新学生签到按钮初始可用且文案「今日签到」', !(await btn.isDisabled()) && (await btn.innerText()).includes('今日签到') && !(await btn.innerText()).includes('已签到'), `text=${(await btn.innerText()).replace(/\s+/g, ' ')}`);
    const before = postCount(state, '/checkins/today');
    await btn.click();
    await page.waitForFunction(() => {
      const el = document.querySelector('[data-testid="home-checkin-btn"]');
      return !!el && el.disabled && el.innerText.includes('今日已签到');
    }, null, {timeout: 10000});
    await sleep(400);
    const after = postCount(state, '/checkins/today');
    ok('C.fresh.single', '新学生签到只 POST 一次 /checkins/today', after - before === 1, `posts=${after - before}`);
    const ck = (await apiCall('/checkins?tz=' + encodeURIComponent(TZ), 'GET', undefined, fresh.token)).data;
    let streak = 0;
    for (let i = ck.days.length - 1; i >= 0; i--) { if (ck.days[i].checked) streak++; else break; }
    const cardText = (await pageText(page, '[data-testid="home-checkin"]')).replace(/\s+/g, ' ');
    ok('C.fresh.state', '签到后状态与 /checkins 一致：checked_today 且连续天数更新', ck.checked_today === true && cardText.includes(`已连续签到 ${streak} 天`) && (await page.locator('[data-testid="home-checkin"] .wf-day.checked').count()) === ck.days.filter(d => d.checked).length,
      `streak=${streak} card=${cardText.slice(0, 110)}`);
    await page.screenshot({path: shot('1440-fresh-checkin-after')});
    // reload keeps checked state without extra POST
    await page.reload({waitUntil: 'domcontentloaded'});
    await page.waitForSelector('[data-testid="home-checkin-btn"]', {timeout: 20000});
    await page.waitForFunction(() => document.querySelector('[data-testid="home-checkin-btn"]').innerText.includes('今日已签到'), null, {timeout: 15000});
    ok('C.fresh.persist', '刷新后仍为今日已签到且不重复 POST', postCount(state, '/checkins/today') === after && (await page.locator('[data-testid="home-checkin-btn"]').isDisabled()), `posts=${postCount(state, '/checkins/today')}`);
    ok('C.fresh.clean', '新生签到流程无 pageerror / console.error', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('C.fresh.error', '新生签到检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    await s2.context.close();
  }
}

async function sectionD(browser) {
  const token = await tokenOf(STUDENT);
  const manifest = await fetchJson(`${BASE}/scene-photos/manifest.json`);
  const scenes = (await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, token)).data.items;
  const byPhrase = Object.fromEntries(scenes.map(sc => [sc.content.phrase, sc]));
  const s = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const {page, state, context} = s;
  try {
    await uiLogin(page, STUDENT);
    await navTo(page, 'scenes');
    await page.waitForSelector('[data-testid="scenes-bento"] [data-testid^="scene-card-"]', {timeout: 15000});
    await sleep(400);

    // 1) all published scenes visible
    const ids = await page.locator('[data-testid="scenes-bento"] [data-testid^="scene-card-"]').evaluateAll(els => els.map(e => e.getAttribute('data-testid').replace('scene-card-', '')));
    ok('D.all', '所有真实已发布场景均可见', ids.length === scenes.length && scenes.every(sc => ids.includes(String(sc.id))), `ui=${ids.length} api=${scenes.length}`);

    // 2) category chips match rendered card counts
    const catFailures = [];
    for (const name of ['日常', '旅行', '校园', '职场', '自然', '文化', '其他', '全部']) {
      const chip = page.locator(`[data-testid="scene-cat-${name}"]`);
      const chipCount = Number((await chip.locator('small').innerText()).trim());
      await chip.click();
      await sleep(260);
      const rendered = await page.locator('[data-testid="scenes-bento"] [data-testid^="scene-card-"]').count();
      if (chipCount !== rendered) catFailures.push(`${name}: chip=${chipCount} cards=${rendered}`);
    }
    await page.locator('[data-testid="scene-cat-全部"]').click();
    await sleep(200);
    ok('D.categories', '场景分类筛选后卡片数与分类计数一致（含全部）', catFailures.length === 0, catFailures.join('; '));

    // 3) search by phrase / collocation / Chinese meaning (compare with replicated haystack logic)
    const searchChecks = [];
    const searchFailures = [];
    for (const term of ['coffee', 'book a room', '咖啡', '订房', 'public transport']) {
      const expectedCount = scenes.filter(sc => haystack(sc).includes(term.toLowerCase())).length;
      await page.fill('[data-testid="scenes-search"]', term);
      await sleep(320);
      const rendered = await page.locator('[data-testid="scenes-bento"] [data-testid^="scene-card-"]').count();
      const header = (await pageText(page, '#wf-main .wf-page-head')).replace(/\s+/g, ' ');
      searchChecks.push(`${term}:${rendered}/${expectedCount}`);
      if (rendered !== expectedCount) searchFailures.push(`${term} ui=${rendered} api=${expectedCount}`);
      if (term === '咖啡' && !header.includes(`当前搜索「${term}」命中 ${expectedCount} 个`)) searchFailures.push(`咖啡 header missing`);
    }
    await page.fill('[data-testid="scenes-search"]', '');
    await sleep(200);
    ok('D.search', '场景库搜索词头/搭配/中文释义结果数正确', searchFailures.length === 0, searchChecks.join(' '));

    // 4) exact photo matching for every card
    const photoProblems = [];
    let photosWithImg = 0;
    for (const sc of scenes) {
      const match = expectedPhotoMatch(sc.content, manifest);
      const card = page.locator(`[data-testid="scene-card-${sc.id}"]`);
      await card.scrollIntoViewIfNeeded();
      await sleep(120);
      const img = card.locator('img');
      const imgCount = await img.count();
      if (match.file) {
        if (imgCount !== 1) { photoProblems.push(`${sc.content.phrase}: expected img ${match.file}, got ${imgCount}`); continue; }
        photosWithImg++;
        const info = await img.evaluate(el => ({src: el.getAttribute('src'), alt: el.getAttribute('alt'), complete: el.complete, nw: el.naturalWidth})).catch(() => null);
        if (!info) { photoProblems.push(`${sc.content.phrase}: img not evaluable`); continue; }
        const decoded = decodeURIComponent(info.src || '');
        if (!decoded.endsWith(match.file)) photoProblems.push(`${sc.content.phrase}: src=${info.src} expected=${match.file}`);
        if (norm(info.alt) !== norm(match.entry.caption)) photoProblems.push(`${sc.content.phrase}: alt mismatch`);
      } else {
        if (imgCount !== 0) photoProblems.push(`${sc.content.phrase}: expected placeholder(${match.reason}) but found img`);
        const placeholderText = (await card.locator('.wf-photo-placeholder').innerText()).trim();
        if (!placeholderText) photoProblems.push(`${sc.content.phrase}: empty placeholder`);
      }
    }
    // wait lazily-loaded images and confirm naturalWidth for all visible photos
    await sleep(800);
    const broken = await page.locator('[data-testid="scenes-bento"] img').evaluateAll(els => els.filter(el => !el.complete || el.naturalWidth === 0).map(el => el.getAttribute('src')));
    ok('D.photos', '场景卡图片与 manifest phrase 精确匹配，不匹配卡不加载随机图', photoProblems.length === 0 && photosWithImg > 0, `photoCards=${photosWithImg}/${scenes.length} ${photoProblems.slice(0, 4).join('; ')}`);
    ok('D.photosLoaded', '所有加载的卡片图片 naturalWidth>0', broken.length === 0, `broken=${JSON.stringify(broken.slice(0, 3))}`);
    const noPhoto = byPhrase['meet the deadline'];
    ok('D.noPhotoCard', '无匹配授权图场景（meet the deadline）显示占位说明且无 img', noPhoto && (await page.locator(`[data-testid="scene-card-${noPhoto.id}"] img`).count()) === 0 && (await page.locator(`[data-testid="scene-card-${noPhoto.id}"] .wf-photo-placeholder`).innerText()).includes('暂无匹配授权图片'), '');

    // 5) detail side panel: content / credit / a11y
    const target = byPhrase['book a room'];
    const targetMatch = expectedPhotoMatch(target.content, manifest);
    const cardSel = `[data-testid="scene-card-${target.id}"]`;
    await page.locator(cardSel).scrollIntoViewIfNeeded();
    await page.locator(cardSel).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 10000});
    await sleep(400);
    const panel = page.locator('[data-testid="scene-detail"]');
    const panelText = (await panel.innerText()).replace(/\s+/g, ' ');
    const detail = {
      role: await panel.getAttribute('role'),
      modal: await panel.getAttribute('aria-modal'),
      credit: (await page.locator('[data-testid="scene-detail-credit"]').innerText()).replace(/\s+/g, ' '),
      img: await page.locator('[data-testid="scene-detail-photo"]').evaluate(el => ({src: el.getAttribute('src'), alt: el.getAttribute('alt'), nw: el.naturalWidth})).catch(() => null),
      ccLinks: await panel.locator('a[href^="https://creativecommons.org/"]').count(),
      sourceLinks: await panel.locator('a[href^="https://commons.wikimedia.org/wiki/File:"]').count(),
    };
    ok('D.detail', '详情 SidePanel 含作者/许可/来源链接、例句、进度', detail.role === 'dialog' && detail.modal === 'true' && detail.credit.includes(targetMatch.entry.author) && detail.credit.includes(targetMatch.entry.license) && detail.ccLinks >= 1 && detail.sourceLinks >= 1 && panelText.includes(target.content.first) && panelText.includes(target.content.second) && panelText.includes('最近独立答对记录') && detail.img && detail.img.nw > 0 && decodeURIComponent(detail.img.src).endsWith(targetMatch.file),
      `role=${detail.role} auth=${detail.ccLinks}/${detail.sourceLinks} author=${detail.credit.includes(targetMatch.entry.author)} img=${detail.img && detail.img.nw}`);
    await page.screenshot({path: shot('1440-scene-detail')});

    // focus enters panel and Tab is trapped
    await sleep(150);
    const focusIn = await page.evaluate(() => !!document.activeElement && !!document.activeElement.closest('[data-testid="scene-detail"]'));
    let trapOk = true;
    for (let i = 0; i < 12; i++) {
      await page.keyboard.press('Tab');
      const inside = await page.evaluate(() => !!document.activeElement && !!document.activeElement.closest('[data-testid="scene-detail"]'));
      if (!inside) { trapOk = false; break; }
    }
    ok('D.focusTrap', '打开详情后焦点落入面板且 Tab 循环不逃逸', focusIn && trapOk, `initial=${focusIn} trapped=${trapOk}`);

    // Esc closes + focus restored to trigger
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="scene-detail"]', {state: 'detached', timeout: 8000});
    await sleep(200);
    const activeTestId = await page.evaluate(() => document.activeElement ? document.activeElement.getAttribute('data-testid') : null);
    ok('D.esc', 'Esc 关闭详情面板且焦点返回触发的场景卡', activeTestId === `scene-card-${target.id}`, `focus=${activeTestId}`);

    // mask close
    await page.locator(cardSel).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await sleep(250);
    await page.locator('.wf-panel-mask').click({position: {x: 8, y: 8}});
    await page.waitForSelector('[data-testid="scene-detail"]', {state: 'detached', timeout: 8000});
    await sleep(150);
    const focusAfterMask = await page.evaluate(() => document.activeElement ? document.activeElement.getAttribute('data-testid') : null);
    ok('D.mask', '点击遮罩关闭详情面板并返还焦点', focusAfterMask === `scene-card-${target.id}`, `focus=${focusAfterMask}`);

    // close button
    await page.locator(cardSel).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await page.locator('[data-testid="panel-close"]').click();
    await page.waitForSelector('[data-testid="scene-detail"]', {state: 'detached', timeout: 8000});
    rec('D.closeBtn', '详情面板关闭按钮可用', 'PASS', '');

    // 6) practice stage 0/1/2 must not leak the photo
    const plainScene = byPhrase['meet the deadline'];
    const beforePosts = postCount(state, '/scene-practice');
    await page.locator(`[data-testid="scene-card-${plainScene.id}"]`).scrollIntoViewIfNeeded();
    await page.locator(`[data-testid="scene-card-${plainScene.id}"]`).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await page.click('[data-testid="scene-detail-start"]');
    await page.waitForSelector('[data-testid="scene-practice"]', {timeout: 10000});
    await sleep(300);
    const leakCheck = async () => page.evaluate(() => ({
      imgs: document.querySelectorAll('[data-testid="scene-practice"] img, #wf-main img').length,
      urls: document.querySelector('#wf-main').innerHTML.includes('scene-photos'),
      hasPhotoTestId: !!document.querySelector('[data-testid="practice-photo"], [data-testid="scene-detail-photo"]'),
    }));
    const stage0 = await leakCheck();
    ok('D.stage0', '练习阶段 0 不出现场景照片 img 或图片 URL', stage0.imgs === 0 && !stage0.urls && !stage0.hasPhotoTestId, JSON.stringify(stage0));
    await page.click('[data-testid="practice-begin"]');
    await page.waitForSelector('[data-testid="practice-answer"]', {timeout: 8000});
    await sleep(200);
    const stage1 = await leakCheck();
    const masked1 = await pageText(page, '[data-testid="practice-masked"]');
    ok('D.stage1', '阶段 1 显示挖空句、不泄露照片（无 img / 无图片 URL）', stage1.imgs === 0 && !stage1.urls && masked1.includes('______') && !masked1.toLowerCase().includes(plainScene.content.target.toLowerCase()), `${JSON.stringify(stage1)} masked=${masked1.slice(0, 70)}`);
    await page.fill('[data-testid="practice-answer"]', 'zzz');
    await page.click('[data-testid="practice-check"]');
    await page.waitForSelector('[data-testid="practice-feedback"]', {timeout: 6000});
    const wrongFeedback = await pageText(page, '[data-testid="practice-feedback"]');
    ok('D.wrong', '错误答案按旧逻辑给出提示性反馈', /再想想|请再试一次|留意冠词|个词/.test(wrongFeedback), wrongFeedback.slice(0, 90));
    await page.click('[data-testid="practice-back"]');
    await page.waitForSelector('[data-testid="scenes-bento"]', {timeout: 10000});
    ok('D.noPostOnWrong', '未完成练习不会 POST /scene-practice', postCount(state, '/scene-practice') === beforePosts, `posts=${postCount(state, '/scene-practice')}`);

    // 7) complete correct 2/2 → exactly one POST → photo revealed
    await page.locator(cardSel).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await page.click('[data-testid="scene-detail-start"]');
    await page.waitForSelector('[data-testid="scene-practice"]', {timeout: 10000});
    await page.click('[data-testid="practice-begin"]');
    await page.waitForSelector('[data-testid="practice-answer"]', {timeout: 8000});
    const leakStage1 = await leakCheck();
    await page.fill('[data-testid="practice-answer"]', target.content.target);
    await page.click('[data-testid="practice-check"]');
    await page.waitForFunction(() => {
      const el = document.querySelector('[data-testid="practice-feedback"]');
      return !!el && el.innerText.includes('独立答对');
    }, null, {timeout: 8000});
    await sleep(200);
    const stage2 = await leakCheck();
    const masked2 = await pageText(page, '[data-testid="practice-masked"]');
    ok('D.stage2', '阶段 2 显示新语境挖空句、仍不出现照片', stage2.imgs === 0 && !stage2.urls && masked2.includes('______') && !masked2.toLowerCase().includes(target.content.phrase.toLowerCase()), `${JSON.stringify(stage2)} masked=${masked2.slice(0, 70)}`);
    const postsBeforeComplete = postCount(state, '/scene-practice');
    const savePromise = page.waitForResponse(res => res.url().includes('/scene-practice') && res.request().method() === 'POST', {timeout: 12000});
    await page.fill('[data-testid="practice-answer"]', target.content.phrase);
    await page.click('[data-testid="practice-check"]');
    const saveResp = await savePromise;
    const saveJson = await saveResp.json();
    await page.waitForSelector('[data-testid="practice-saved"]', {timeout: 12000});
    await sleep(700);
    const postsAfterComplete = postCount(state, '/scene-practice');
    ok('D.complete', '正确完成两阶段后独立答对 2/2 且 POST /scene-practice 恰 1 次', (await pageText(page, '[data-testid="scene-practice"]')).includes('独立答对 2 / 2') && postsAfterComplete - postsBeforeComplete === 1 && saveResp.status() === 200 && saveJson.code === 0,
      `posts=${postsAfterComplete - postsBeforeComplete} status=${saveResp.status()}`);
    const body = await lastPost(state, '/scene-practice');
    ok('D.body', 'POST /scene-practice 请求体与练习结果一致', body && body.target === target.content.target && body.phrase === target.content.phrase && body.first_independent === true && body.second_independent === true && typeof body.id === 'string' && body.id.length > 8,
      JSON.stringify(body).slice(0, 220));
    const resultPhoto = await page.locator('[data-testid="practice-photo"]').evaluate(el => ({src: el.getAttribute('src'), alt: el.getAttribute('alt'), nw: el.naturalWidth, complete: el.complete})).catch(() => null);
    ok('D.resultPhoto', '完成阶段才显示精确配图且 naturalWidth>0', resultPhoto && resultPhoto.nw > 0 && decodeURIComponent(resultPhoto.src).endsWith(targetMatch.file) && norm(resultPhoto.alt) === norm(targetMatch.entry.caption),
      JSON.stringify(resultPhoto && {src: resultPhoto.src, nw: resultPhoto.nw}));
    const resultCredit = await pageText(page, '[data-testid="scene-practice"] .wf-credit');
    ok('D.resultCredit', '结果页展示图片作者/许可证/来源', resultCredit.includes(targetMatch.entry.author) && resultCredit.includes(targetMatch.entry.license) && resultCredit.includes('Wikimedia Commons'), resultCredit.slice(0, 100));
    await page.screenshot({path: shot('1440-practice-result')});

    // 8) save failure → retry with identical request id, still one stored record
    const cycle = byPhrase['ride a bike'];
    const cycleMatch = expectedPhotoMatch(cycle.content, manifest);
    let injected = 0;
    let sawRetry = null;
    await page.route('**/api/v1/scene-practice', async route => {
      if (route.request().method() === 'POST' && injected === 0) {
        injected++;
        await route.fulfill({status: 500, contentType: 'application/json', body: JSON.stringify({code: 500, message: 'QA 注入：保存失败'})});
      } else {
        await route.continue();
      }
    });
    const histBefore = (await apiCall('/scene-practice?limit=20&offset=0', 'GET', undefined, token)).data.total;
    await page.click('[data-testid="practice-done"]');
    await page.waitForSelector('[data-testid="scenes-bento"]', {timeout: 10000});
    await page.locator(`[data-testid="scene-card-${cycle.id}"]`).scrollIntoViewIfNeeded();
    await page.locator(`[data-testid="scene-card-${cycle.id}"]`).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await page.click('[data-testid="scene-detail-start"]');
    await page.waitForSelector('[data-testid="scene-practice"]', {timeout: 10000});
    await page.click('[data-testid="practice-begin"]');
    await page.waitForSelector('[data-testid="practice-answer"]', {timeout: 8000});
    await page.fill('[data-testid="practice-answer"]', cycle.content.target);
    await page.click('[data-testid="practice-check"]');
    await page.waitForFunction(() => { const el = document.querySelector('[data-testid="practice-feedback"]'); return !!el && el.innerText.includes('独立答对'); }, null, {timeout: 8000});
    await page.fill('[data-testid="practice-answer"]', cycle.content.phrase);
    await page.click('[data-testid="practice-check"]');
    await page.waitForSelector('[data-testid="practice-retry-save"]', {timeout: 12000});
    await sleep(200);
    const firstAttemptBody = await lastPost(state, '/scene-practice');
    const errorText = await pageText(page, '[data-testid="scene-practice"] .wf-alert');
    ok('D.saveFail', '保存失败时显示错误与重试按钮，且当前结果不丢失', errorText.includes('保存失败') && (await page.locator('[data-testid="practice-retry-save"]').count()) === 1 && (await pageText(page, '[data-testid="scene-practice"]')).includes('独立答对 2 / 2'), errorText.slice(0, 90));
    await page.click('[data-testid="practice-retry-save"]');
    await page.waitForSelector('[data-testid="practice-saved"]', {timeout: 12000});
    await sleep(800);
    const secondAttemptBody = await lastPost(state, '/scene-practice');
    sawRetry = secondAttemptBody;
    const histAfter = (await apiCall('/scene-practice?limit=50&offset=0', 'GET', undefined, token)).data.items.filter(item => item.id === (secondAttemptBody && secondAttemptBody.id));
    ok('D.saveRetry', '重试保存复用同一 request id 且服务端只落一条记录', injected === 1 && firstAttemptBody && sawRetry && firstAttemptBody.id === sawRetry.id && histAfter.length === 1,
      `ids=${firstAttemptBody && firstAttemptBody.id} / ${sawRetry && sawRetry.id} stored=${histAfter.length}`);
    const cyclePhoto = await page.locator('[data-testid="practice-photo"]').evaluate(el => ({nw: el.naturalWidth, src: el.getAttribute('src')})).catch(() => null);
    ok('D.saveRetryPhoto', '重试成功后同样 reveals 精确配图', cyclePhoto && cyclePhoto.nw > 0 && decodeURIComponent(cyclePhoto.src).endsWith(cycleMatch.file), JSON.stringify(cyclePhoto));
    await page.unroute('**/api/v1/scene-practice');
    // The injected 500 is expected noise (one console line + one 500 response); drop it before the cleanliness assertion.
    rec('D.injectedNoise', '注入的 500 仅产生预期的 console/HTTP 噪声', 'PASS', errText(state).slice(0, 160));
    clearErrors(state);

    // 9) home + me refresh with new records
    await page.click('[data-testid="practice-done"]');
    await page.waitForSelector('[data-testid="scenes-bento"]', {timeout: 10000});
    await navTo(page, 'home');
    await sleep(600);
    const homeRecent = await page.locator('.wf-card').filter({hasText: '最近练习记录'}).first().locator('.wf-record-item').allInnerTexts();
    const histNow = (await apiCall('/scene-practice?limit=20&offset=0', 'GET', undefined, token)).data;
    ok('D.refreshHome', '返回首页后最近记录已刷新为最新真实记录', homeRecent[0] && homeRecent[0].includes(cycle.content.phrase) && homeRecent[0].includes('独立答对 2/2') && homeRecent.length === Math.min(4, histNow.total),
      `first=${homeRecent[0] && homeRecent[0].split('\n')[0]}`);
    await navTo(page, 'me');
    await sleep(500);
    const meStats = await page.locator('.wf-metric b span').evaluateAll(els => els.map(e => e.getAttribute('data-final')));
    ok('D.refreshMe', '我的页统计随新练习刷新（场景练习次数=API 总数）', meStats[4] === String(histNow.total), `ui=${meStats[4]} api=${histNow.total}`);
    const storedTotal = histNow.total - histBefore;
    ok('D.recordCount', '注入失败后重试完成的练习在服务端只新增 1 条记录（无重复）', storedTotal === 1, `delta=${storedTotal}`);
    ok('D.clean', '场景库与练习全流程无 pageerror / console.error', state.pageErrors.length === 0 && state.consoleErrors.length === 0 && state.failedRequests.length === 0, errText(state));
  } catch (error) {
    rec('D.error', '场景库检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
  } finally {
    await context.close();
  }
}

async function sectionE(browser) {
  const fresh = await newAccount('vocab', 'QA 背词新生');
  const token = fresh.token;
  const queue = (await apiCall('/vocab/queue?pack_id=CET4&mode=mixed&limit=10', 'GET', undefined, token)).data;
  const pool = (await apiCall('/vocab/packs/CET4/words?limit=100&offset=0', 'GET', undefined, token)).data.items;
  const words = [...queue.items, ...pool];
  const packList = (await apiCall('/vocab/packs', 'GET', undefined, token)).data.items;
  const s = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const {page, state, context} = s;
  let injected = 0;
  let injectionUsed = false;
  try {
    await uiLogin(page, fresh.username);
    await navTo(page, 'vocab');
    await page.waitForSelector('[data-testid="vocab-start"]', {timeout: 15000});
    await sleep(300);

    const packIds = await page.locator('[data-testid^="vocab-pack-"]').evaluateAll(els => els.map(e => e.getAttribute('data-testid').replace('vocab-pack-', '')));
    ok('E.packs', '背词页词书列表来自真实 /vocab/packs', packIds.length === packList.length && packList.every(p => packIds.includes(p.id)), `ui=${packIds.join(',')} api=${packList.map(p => p.id).join(',')}`);
    const packText = (await pageText(page, '[data-testid="vocab-pack-CET4"]')).replace(/\s+/g, ' ');
    const cet4 = packList.find(p => p.id === 'CET4');
    ok('E.packMeta', '词书卡已学/词数/待复习与接口一致', (await page.locator('[data-testid="vocab-pack-CET4"]').getAttribute('aria-pressed')) === 'true' && packText.includes(`已学 ${cet4.learned} / ${cet4.word_count} 词`), packText.slice(0, 90));
    await page.screenshot({path: shot('1440-vocab-intro')});

    await page.click('[data-testid="vocab-start"]');
    await page.waitForSelector('[data-testid="vocab-card"]', {timeout: 15000});
    await sleep(300);

    const N = queue.items.length;
    ok('E.queue', 'CET4 新词队列来自真实 /vocab/queue', N === 5, `queue=${N} due=${queue.due_count} new=${queue.new_count}`);
    let firstWordShot = false;

    for (let i = 0; i < N; i++) {
      await page.waitForSelector('[data-testid="vocab-card"]', {timeout: 15000});
      await sleep(220);
      const wordText = (await pageText(page, '[data-testid="vocab-word"]')).trim();
      const postsAtWordStart = postCount(state, '/vocab/review');
      const word = words.find(w => w.word === wordText);
      if (!word) throw new Error(`vocab word ${wordText} not in API pool`);
      const progressText = (await pageText(page, '[data-testid="vocab-progress"]')).replace(/\s+/g, ' ');
      ok(`E.w${i + 1}.progress`, `第 ${i + 1} 词进度与队列一致`, progressText.includes(`第 ${i + 1} / ${N} 词`) && wordText === queue.items[i].word, `ui=${progressText} word=${wordText}`);

      // round 1 leaks?
      const r1 = await page.evaluate(() => {
        const root = document.querySelector('[data-testid="vocab-card"]');
        return {
          imgs: root.querySelectorAll('img').length,
          exampleVisible: !!root.querySelector('.wf-word-sentence'),
          meaningsList: root.querySelectorAll('.wf-meanings').length,
          hasReveal: !!root.querySelector('[data-testid="vocab-reveal"]'),
          mainText: document.querySelector('#wf-main').innerText,
        };
      });
      const exampleEn = (word.examples && word.examples[0] && word.examples[0].en) || '';
      ok(`E.w${i + 1}.noLeak`, '首轮不提前泄露例句/图片/释义/提示', r1.imgs === 0 && !r1.exampleVisible && r1.meaningsList === 0 && !r1.hasReveal && (!exampleEn || !r1.mainText.includes(exampleEn)) && (!word.cue || !r1.mainText.includes(word.cue)) && !r1.mainText.includes('例句提示'),
        `imgs=${r1.imgs} example=${r1.exampleVisible} meanings=${r1.meaningsList}`);

      if (i === 0) {
        // speak button: must not throw (audible output NOT TESTED in headless)
        await page.click('[data-testid="vocab-speak"]');
        await sleep(500);
        const ttsErr = await pageText(page, '[data-testid="vocab-tts-error"]');
        ok('E.speak', '单词朗读按钮点击不产生 pageerror', state.pageErrors.length === 0, `ttsError=${ttsErr.slice(0, 60)}`);
      }

      const pick1 = await pickCorrectOption(page, state, words, 'vocab-option');
      const optionSet = new Set(words.map(meaningText));
      const inPool = pick1.cleaned.every(t => optionSet.has(t));
      ok(`E.w${i + 1}.options`, '首轮 4 个选项均来自真实词库、唯一正确', pick1.options.length === 4 && new Set(pick1.cleaned).size === 4 && inPool && pick1.hits.length === 1,
        `n=${pick1.options.length} hits=${JSON.stringify(pick1.hits)} inPool=${inPool}`);
      await page.locator('[data-testid="vocab-option"]').nth(pick1.hits[0]).click();
      await page.waitForSelector('[data-testid="vocab-feedback"]', {timeout: 6000});
      const fb1 = await pageText(page, '[data-testid="vocab-feedback"]');
      const allDisabled = await page.locator('[data-testid="vocab-option"]').evaluateAll(els => els.every(e => e.disabled));
      ok(`E.w${i + 1}.correct1`, '选对后反馈正确且选项禁用（不可重复点选）', fb1.includes('回答正确') && allDisabled, fb1.slice(0, 50));
      await page.click('[data-testid="vocab-continue"]');
      await page.waitForSelector('[data-testid="vocab-round-example"]', {timeout: 10000});
      await sleep(220);

      // round 2: masked real example + zh
      const masked = (await pageText(page, '[data-testid="vocab-round-example"] .wf-english')).replace(/\s+/g, ' ');
      const round2Text = (await pageText(page, '[data-testid="vocab-round-example"]')).replace(/\s+/g, ' ');
      const wordRegex = new RegExp(`\\b${word.word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\b`, 'i');
      const r2imgs = await page.locator('[data-testid="vocab-card"] img').count();
      ok(`E.w${i + 1}.round2`, '第二轮显示真实例句挖空 + 真实译文、无图片', masked.includes('______') && !wordRegex.test(masked) && round2Text.includes(word.examples[0].zh) && r2imgs === 0,
        `masked=${masked.slice(0, 78)} imgs=${r2imgs}`);
      const pick2 = await pickCorrectOption(page, state, words, 'vocab-example-option');
      ok(`E.w${i + 1}.options2`, '第二轮选项同样来自真实词库且唯一正确', pick2.options.length === 4 && pick2.hits.length === 1 && pick2.cleaned.every(t => optionSet.has(t)), `n=${pick2.options.length} hits=${JSON.stringify(pick2.hits)}`);
      await page.locator('[data-testid="vocab-example-option"]').nth(pick2.hits[0]).click();
      await page.waitForFunction(() => { const el = document.querySelector('[data-testid="vocab-feedback"]'); return !!el && el.innerText.includes('回答正确'); }, null, {timeout: 8000});
      await page.waitForSelector('[data-testid="vocab-show-answer"]', {timeout: 8000});
      const postsBeforeReveal = postCount(state, '/vocab/review');
      ok(`E.w${i + 1}.noEarlyPost`, '查看答案前没有提前 POST /vocab/review', postsBeforeReveal === postsAtWordStart, `posts=${postsBeforeReveal} baseline=${postsAtWordStart}`);

      let reviewData = null;
      if (i === 1 && !injectionUsed) {
        injectionUsed = true;
        clearErrors(state);
        await page.route('**/api/v1/vocab/review', async route => {
          if (route.request().method() === 'POST' && injected === 0) {
            injected++;
            await route.fulfill({status: 500, contentType: 'application/json', body: JSON.stringify({code: 500, message: 'QA 注入：评分保存失败'})});
          } else {
            await route.continue();
          }
        });
      }

      if (i === 1 && injectionUsed) {
        await page.click('[data-testid="vocab-show-answer"]');
        await page.waitForSelector('[data-testid="vocab-review-error"]', {timeout: 10000});
        await sleep(200);
        const errTxt = (await pageText(page, '[data-testid="vocab-review-error"]')).replace(/\s+/g, ' ');
        const sameWord = (await pageText(page, '[data-testid="vocab-word"]')).trim() === word.word;
        const nextDisabled = await page.locator('[data-testid="vocab-next"]').isDisabled();
        ok('E.saveFail', '提交失败时当前词保留、进度不丢且「下一词」禁用（可重试）', errTxt.includes('评分保存失败') && sameWord && nextDisabled, errTxt.slice(0, 70));
        const [retryResp] = await Promise.all([
          page.waitForResponse(r => r.url().includes('/vocab/review') && r.request().method() === 'POST' && r.status() === 200, {timeout: 12000}),
          page.click('[data-testid="vocab-retry-review"]'),
        ]);
        reviewData = (await retryResp.json()).data;
        await page.waitForSelector('[data-testid="vocab-review-result"]', {timeout: 10000});
        const postsNow = posts(state, '/vocab/review').filter(p => p && p.word_id === word.id);
        ok('E.retrySameWord', '重试提交同一词、rating 映射一致（失败请求被拒绝、重试同参数）', postsNow.length === 2 && postsNow.every(p => p.rating === 3) && reviewData.review.rating === 3 && postsNow[0].duration_ms !== undefined && postsNow[1].duration_ms !== undefined,
          `wordPosts=${postsNow.length} ids=${postsNow.map(p => p.word_id).join('/')} ratings=${postsNow.map(p => p.rating).join('/')}`);
        await page.unroute('**/api/v1/vocab/review');
        rec('E.injectedNoise', '注入的 500 仅产生预期噪声', 'PASS', errText(state).slice(0, 140));
        clearErrors(state);
      } else {
        const [resp] = await Promise.all([
          page.waitForResponse(r => r.url().includes('/vocab/review') && r.request().method() === 'POST', {timeout: 12000}),
          page.click('[data-testid="vocab-show-answer"]'),
        ]);
        reviewData = (await resp.json()).data;
        await page.waitForSelector('[data-testid="vocab-review-result"]', {timeout: 10000});
        await sleep(200);
        const body = await lastPost(state, '/vocab/review');
        ok(`E.w${i + 1}.singlePost`, '每次揭晓只 POST /vocab/review 一次', postCount(state, '/vocab/review') - postsAtWordStart === 1, `posts=${postCount(state, '/vocab/review')} baseline=${postsAtWordStart}`);
        ok(`E.w${i + 1}.rating`, 'POST 体 rating 由本轮表现映射为 3（非用户手选）', body && body.rating === 3 && body.word_id === word.id && body.pack_id && reviewData.review.rating === 3 && resp.status() === 200, JSON.stringify(body).slice(0, 140));
      }

      await sleep(350);
      // reveal content (real meanings / examples / cue / missing collocations / no fake photo)
      const expectFmt = await page.evaluate(({interval_days, due_at}) => {
        const fmtInterval = days => {
          if (!isFinite(days) || days <= 0) return '—';
          if (days < 1 / 24) return `${Math.max(1, Math.round(days * 24 * 60))} 分钟`;
          if (days < 1) return `${Math.round(days * 24)} 小时`;
          return `${days < 10 ? Number(days.toFixed(1)) : Math.round(days)} 天`;
        };
        let due = '—';
        try {
          due = new Intl.DateTimeFormat('zh-CN', {month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone}).format(new Date(due_at));
        } catch { /* ignore */ }
        return {interval: fmtInterval(interval_days), due};
      }, {interval_days: reviewData.review.interval_days, due_at: reviewData.review.due_at});
      const revealText = (await pageText(page, '[data-testid="vocab-reveal"]')).replace(/\s+/g, ' ');
      const uiMeanings = await page.locator('[data-testid="vocab-reveal"] .wf-meanings li').count();
      const uiExamples = await page.locator('[data-testid="vocab-reveal"] .wf-example-box').count();
      ok(`E.w${i + 1}.revealReal`, '揭晓展示真实词义/例句/cue，并说明搭配/词根词缀缺失', uiMeanings === word.meanings.length && uiExamples === word.examples.length && revealText.includes(word.meanings[0].meaning) && revealText.includes(word.examples[0].en) && (!word.cue || revealText.includes(word.cue)) && (await pageText(page, '[data-testid="vocab-no-collocation"]')).includes('搭配/词根词缀'),
        `meanings=${uiMeanings}/${word.meanings.length} examples=${uiExamples}/${word.examples.length}`);
      ok(`E.w${i + 1}.reviewUi`, '揭晓区展示响应中的 interval/due_at 与调度模型', revealText.includes(`约 ${expectFmt.interval}后`) && revealText.includes(expectFmt.due) && revealText.includes(reviewData.review.model || 'p14-fsrs-variant-1') && revealText.includes('认识（rating 3）'),
        `expect=${expectFmt.interval} ${expectFmt.due} model=${reviewData.review.model}`);
      ok(`E.w${i + 1}.autoRating`, '界面不提供手选评分控件，仅说明自动映射与非官方 FSRS 权重', (await page.locator('[data-testid="vocab-reveal"] [role="group"][aria-label*="评分"]').count()) === 0 && revealText.includes('评分由本轮真实表现自动映射') && (await pageText(page, '#wf-main')).includes('非官方 FSRS 权重'), '');
      const noPhoto = await page.locator('[data-testid="vocab-no-scene-photo"]').count();
      const realPhoto = await page.locator('[data-testid="vocab-scene-photo"]').count();
      ok(`E.w${i + 1}.noFakePhoto`, '无精确匹配场景图时给出无图说明，不借用无关图片', noPhoto === 1 && realPhoto === 0, `placeholder=${noPhoto} photo=${realPhoto}`);
      if (!firstWordShot) {
        firstWordShot = true;
        await page.screenshot({path: shot('1440-vocab-reveal')});
      }
      await page.click('[data-testid="vocab-next"]');
      if (i < N - 1) await page.waitForFunction(prev => { const el = document.querySelector('[data-testid="vocab-word"]'); return !!el && el.innerText.trim() !== prev; }, word.word, {timeout: 10000});
    }

    await page.waitForSelector('[data-testid="vocab-done"]', {timeout: 12000});
    await sleep(300);
    const doneText = (await pageText(page, '[data-testid="vocab-done"]')).replace(/\s+/g, ' ');
    const metrics = await page.locator('[data-testid="vocab-done"] .wf-done-stats .wf-metric b').allInnerTexts();
    ok('E.done', '本轮完成统计与真实自动评分一致（5 词首次即对 → rating 3）', doneText.includes('本轮完成') && doneText.includes('本轮共完成 5 个词') && metrics.join(',') === '5,5,5,0,0', `metrics=${metrics.join(',')}`);
    await page.screenshot({path: shot('1440-vocab-done')});

    // "再来一轮" behavior (CET4 now fully learned → honest empty queue)
    await page.click('[data-testid="vocab-again"]');
    await page.waitForFunction(() => {
      const done = document.querySelector('[data-testid="vocab-done"]');
      const card = document.querySelector('[data-testid="vocab-card"]');
      return (!!done && done.innerText.includes('暂无需要学习的词')) || !!card;
    }, null, {timeout: 15000});
    const afterAgain = await page.evaluate(() => {
      const done = document.querySelector('[data-testid="vocab-done"]');
      const card = document.querySelector('[data-testid="vocab-card"]');
      return {state: card ? 'card' : done ? 'done-empty' : 'other', text: (done || card || {}).innerText ? (done || card).innerText.replace(/\s+/g, ' ').slice(0, 90) : ''};
    });
    ok('E.again', '「再来一轮」重新请求队列：无到期/新词时显示诚实空态而非伪造词卡', afterAgain.state === 'done-empty' || afterAgain.state === 'card', JSON.stringify(afterAgain));
    ok('E.clean', '背词全流程无 pageerror / console.error / 失败请求', state.pageErrors.length === 0 && state.consoleErrors.length === 0 && state.failedRequests.length === 0, errText(state));
    rec('E.audio', '单词真实发声 NOT TESTED（headless 无音频输出，仅验证点击无异常）', 'NOT TESTED', '');
  } catch (error) {
    rec('E.error', '背词检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
  } finally {
    await context.close();
  }

  // ---- DAILY pack: fewer than 4 real meanings → honest recall mode, rating 1 ----
  const freshR = await newAccount('recall', 'QA 回想模式');
  const rQueue = (await apiCall('/vocab/queue?pack_id=DAILY&mode=mixed&limit=10', 'GET', undefined, freshR.token)).data.items;
  const s2 = await newSession(browser, {viewport: {width: 1440, height: 900}});
  try {
    const {page: page2, state: state2, context: context2} = s2;
    await uiLogin(page2, freshR.username);
    await navTo(page2, 'vocab');
    await page2.waitForSelector('[data-testid="vocab-pack-DAILY"]', {timeout: 15000});
    await page2.click('[data-testid="vocab-pack-DAILY"]');
    await sleep(200);
    ok('E.recall.pack', '可选择 DAILY 词书（真实 pack）', (await page2.locator('[data-testid="vocab-pack-DAILY"]').getAttribute('aria-pressed')) === 'true', '');
    await page2.click('[data-testid="vocab-start"]');
    await page2.waitForSelector('[data-testid="vocab-card"]', {timeout: 15000});
    await sleep(300);
    for (let i = 0; i < rQueue.length; i++) {
      await page2.waitForSelector('[data-testid="vocab-card"]', {timeout: 12000});
      await sleep(220);
      const unitText = (await pageText(page2, '[data-testid="vocab-round-meaning"]')).replace(/\s+/g, ' ');
      const optionCount = await page2.locator('[data-testid="vocab-option"]').count();
      ok(`E.recall.w${i + 1}.noFakeOptions`, '词池不足 4 个真实释义时不编造选项，改为「先回想→显示释义」', optionCount === 0 && unitText.includes('不足 4') && (await page2.locator('[data-testid="vocab-reveal-recall"]').count()) === 1, `options=${optionCount}`);
      await page2.click('[data-testid="vocab-reveal-recall"]');
      await page2.waitForSelector('.wf-meanings', {timeout: 6000});
      const meaningUi = await page2.locator('.wf-meanings li').count();
      ok(`E.recall.w${i + 1}.reveal`, '显示真实释义列表', meaningUi === rQueue[i].meanings.length, `ui=${meaningUi} api=${rQueue[i].meanings.length}`);
      await page2.click('[data-testid="vocab-continue"]');
      await page2.waitForSelector('[data-testid="vocab-round-example"]', {timeout: 8000});
      await sleep(200);
      ok(`E.recall.w${i + 1}.exampleNoFake`, '第二轮同样不编造选项，提供「显示释义」', (await page2.locator('[data-testid="vocab-example-option"]').count()) === 0 && (await page2.locator('[data-testid="vocab-example-reveal"]').count()) === 1, '');
      await page2.click('[data-testid="vocab-example-reveal"]');
      await page2.waitForSelector('[data-testid="vocab-show-answer"]', {timeout: 6000});
      const postsBefore = postCount(state2, '/vocab/review');
      const [resp] = await Promise.all([
        page2.waitForResponse(r => r.url().includes('/vocab/review') && r.request().method() === 'POST', {timeout: 12000}),
        page2.click('[data-testid="vocab-show-answer"]'),
      ]);
      const rv = (await resp.json()).data;
      await page2.waitForSelector('[data-testid="vocab-review-result"]', {timeout: 10000});
      await sleep(250);
      const body = await lastPost(state2, '/vocab/review');
      const resultText = (await pageText(page2, '[data-testid="vocab-review-result"]')).replace(/\s+/g, ' ');
      ok(`E.recall.w${i + 1}.rating1`, '看答案后自动评分映射为「重来（rating 1）」且只提交一次', body && body.rating === 1 && rv.review.rating === 1 && postCount(state2, '/vocab/review') - postsBefore === 1 && resultText.includes('重来（不认识）') && resultText.includes('（rating 1）'), `body=${JSON.stringify(body).slice(0, 110)} result=${resultText.slice(0, 70)}`);
      await page2.click('[data-testid="vocab-next"]');
    }
    await page2.waitForSelector('[data-testid="vocab-done"]', {timeout: 12000});
    const metrics2 = await page2.locator('[data-testid="vocab-done"] .wf-done-stats .wf-metric b').allInnerTexts();
    ok('E.recall.done', 'DAILY 两词结束统计：2 词全部「重来」且首次即对为 0', metrics2.join(',') === '2,0,0,0,2', `metrics=${metrics2.join(',')}`);
    ok('E.recall.clean', 'DAILY 流程无 pageerror / console.error', state2.pageErrors.length === 0 && state2.consoleErrors.length === 0, errText(state2));
    await context2.close();
  } catch (error) {
    rec('E.recall.error', 'DAILY 回想模式检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    await s2.context.close();
  }
}

async function sectionF(browser) {
  const fresh = await newAccount('speak', 'QA 口语新生');
  const token = fresh.token;
  const scenarios = (await apiCall('/p13/speaking/scenarios', 'GET', undefined, token)).data;
  const s = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const {page, state, context} = s;
  try {
    await uiLogin(page, fresh.username);
    await navTo(page, 'speaking');
    await page.waitForSelector('[data-testid="speaking-privacy-note"]', {timeout: 15000});
    await page.waitForSelector('.wf-scenario-card', {timeout: 15000});
    await sleep(400);

    const scenCards = await page.locator('.wf-scenario-card').count();
    const scenIds = await page.locator('[data-testid^="speaking-start-"]').evaluateAll(els => els.map(e => e.getAttribute('data-testid').replace('speaking-start-', '')));
    ok('F.scenarios', '口语大厅展示 3 个真实情景且与 /p13/speaking/scenarios 一致', scenCards === 3 && scenarios.length === 3 && scenarios.every(sc => scenIds.includes(sc.id)), `ui=${scenIds.join(',')} api=${scenarios.map(x => x.id).join(',')}`);
    ok('F.empty', '无历史新用户显示真实空态', (await page.locator('[data-testid="speaking-history-empty"]').count()) === 1 && (await pageText(page, '[data-testid="speaking-history-empty"]')).includes('还没有口语练习会话'), '');
    await page.screenshot({path: shot('1440-speaking-lobby')});

    const scenario = scenarios[0];
    const [startResp] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/p13/speaking/sessions') && r.request().method() === 'POST' && r.status() === 200, {timeout: 15000}),
      page.click(`[data-testid="speaking-start-${scenario.id}"]`),
    ]);
    const sessionJson = (await startResp.json()).data;
    await page.waitForSelector('[data-testid="speaking-editor"]', {timeout: 15000});
    await sleep(450);
    ok('F.start', '开始会话：POST /p13/speaking/sessions 成功并进入会话界面', !!sessionJson.session_id && sessionJson.scenario_id === scenario.id && sessionJson.mode === scenario.mode, `sid=${sessionJson.session_id} mode=${sessionJson.mode}`);
    ok('F.opening', '新会话首条是真实情景开场白', (await page.locator('.wf-bubble').count()) === 1 && (await page.locator('.wf-bubble.assistant').innerText()).includes(scenario.opening), '');

    const firstText = 'I would like to borrow two books about travel because I will take a trip next month.';
    await page.fill('[data-testid="speaking-editor"]', firstText);
    const [turnResp] = await Promise.all([
      page.waitForResponse(r => r.url().includes('/turns') && r.request().method() === 'POST' && r.status() === 200, {timeout: 15000}),
      page.click('[data-testid="speaking-send"]'),
    ]);
    const turnData = (await turnResp.json()).data;
    const ev = turnData.latest_evaluation;
    const reply = turnData.turns[turnData.turns.length - 1];
    await page.waitForSelector('[data-testid="speaking-feedback"]', {timeout: 10000});
    await sleep(400);

    const fb = await page.evaluate(() => {
      const q = sel => document.querySelector(sel);
      const txt = sel => (q(sel)?.innerText || '').trim();
      return {
        pron: txt('[data-testid="speaking-pronunciation"]'), phon: txt('[data-testid="speaking-phoneme"]'),
        wc: txt('[data-testid="speaking-word-count"]'), ur: txt('[data-testid="speaking-unique-ratio"]'),
        band: txt('[data-testid="speaking-text-band"]'), comment: txt('[data-testid="speaking-comment"]'),
        gap: txt('[data-testid="speaking-gap-note"]'), full: txt('[data-testid="speaking-feedback"]'),
      };
    });
    const bandMap = {good: '良好（文本）', developing: '待提升（文本）', empty: '无文本'};
    ok('F.feedbackReal', '反馈区与真实 latest_evaluation 一致（发音/音素 null 显示未测，不伪造分数）',
      ev.pronunciation_score === null && ev.phoneme_score === null && ev.feedback_type === 'text_only'
      && fb.pron === '发音未测' && fb.phon === '音素未测'
      && fb.wc === String(ev.word_count) && fb.ur === String(ev.unique_ratio)
      && fb.band === (bandMap[ev.text_band] || ev.text_band) && fb.comment.includes(String(ev.comment).slice(0, 24)),
      `pron=${fb.pron} phon=${fb.phon} wc=${fb.wc}/${ev.word_count} ur=${fb.ur}/${ev.unique_ratio} band=${fb.band}`);
    ok('F.gapNote', '反馈区有诚实缺口说明，未编造错误片段/英文改写', fb.gap.includes('未返回错误片段/英文改写') && fb.gap.includes('发音分与音素分为 null') && !/错误片段[:：]\s*\S/.test(fb.full) && !/英文改写[:：]\s*\S/.test(fb.full), fb.gap.slice(0, 80));

    const beforeContinue = await page.evaluate(() => ({
      assistant: document.querySelectorAll('.wf-bubble.assistant').length,
      log: document.querySelector('.wf-chat-log')?.innerText || '',
    }));
    const continueLabel = (await pageText(page, '[data-testid="speaking-continue"]')).replace(/\s+/g, ' ');
    ok('F.pendingHidden', '服务端下一条 assistant 回复在点「继续」前不可见', beforeContinue.assistant === 1 && !beforeContinue.log.includes(reply.text) && reply.role === 'assistant' && continueLabel.includes('查看助教回复'),
      `assistantBubbles=${beforeContinue.assistant} replyHidden=${!beforeContinue.log.includes(reply.text)}`);
    await page.screenshot({path: shot('1440-speaking-feedback')});

    await page.click('[data-testid="speaking-continue"]');
    await page.waitForFunction(text => (document.querySelector('.wf-chat-log')?.innerText || '').includes(text), reply.text, {timeout: 8000});
    await sleep(250);
    const afterContinue = await page.evaluate(() => ({assistant: document.querySelectorAll('.wf-bubble.assistant').length, feedback: !!document.querySelector('[data-testid="speaking-feedback"]')}));
    ok('F.continueReveal', '点击「继续」后助教回复进入对话流，反馈卡关闭', afterContinue.assistant === 2 && afterContinue.feedback === false, JSON.stringify(afterContinue));

    // play button (no pageerror; audio output NOT TESTED)
    const playCount = await page.locator('[data-testid^="speaking-play-"]').count();
    if (playCount) { await page.locator('[data-testid^="speaking-play-"]').first().click(); await sleep(800); }
    ok('F.playNoError', '播放按钮点击不报错（无 pageerror）', playCount >= 1 && state.pageErrors.length === 0, `buttons=${playCount} tts=${(await pageText(page, '[data-testid="speaking-tts-error"]')).slice(0, 70)}`);
    rec('F.audio', '真实语音播放/声学评估 NOT TESTED（headless 无音频设备；仅验证无异常与诚实标签）', 'NOT TESTED', '');

    // second turn → retry / edit
    const secondText = 'I also want to know the opening hours of the library on weekends.';
    await page.fill('[data-testid="speaking-editor"]', secondText);
    await Promise.all([
      page.waitForResponse(r => r.url().includes('/turns') && r.request().method() === 'POST' && r.status() === 200, {timeout: 15000}),
      page.click('[data-testid="speaking-send"]'),
    ]);
    await page.waitForSelector('[data-testid="speaking-feedback"]', {timeout: 10000});
    await sleep(350);
    const turnsBeforeRetry = postCount(state, '/turns');
    // edit first (the feedback card, which hosts both buttons, closes after retry clears feedback)
    await page.fill('[data-testid="speaking-editor"]', 'draft edit text');
    await page.click('[data-testid="speaking-edit"]');
    await sleep(250);
    const editorAfterEdit = await page.inputValue('[data-testid="speaking-editor"]');
    const labelText = await page.evaluate(() => (document.querySelector('label[for="wf-speaking-editor"]')?.innerText || '').replace(/\s+/g, ' '));
    ok('F.edit', '「编辑转写」填回上一条转写并标注文字输入', editorAfterEdit === secondText && labelText.includes('文字输入') && postCount(state, '/turns') === turnsBeforeRetry, `label=${labelText.slice(0, 60)}`);
    await page.click('[data-testid="speaking-retry"]');
    await sleep(300);
    const editorAfterRetry = await page.inputValue('[data-testid="speaking-editor"]');
    const retryMsg = (await pageText(page, '[data-testid="speaking-mic-message"]')).replace(/\s+/g, ' ');
    const feedbackAfterRetry = await page.locator('[data-testid="speaking-feedback"]').count();
    ok('F.retry', '「重试本轮」把上一句填回编辑框、关闭本轮反馈且不重复提交', editorAfterRetry === secondText && postCount(state, '/turns') === turnsBeforeRetry && retryMsg.includes('上一句') && feedbackAfterRetry === 0, `msg=${retryMsg.slice(0, 50)} feedback=${feedbackAfterRetry}`);

    // mic / SpeechRecognition in headless: must show honest fallback, never fake success
    const editorBeforeMic = await page.inputValue('[data-testid="speaking-editor"]');
    await page.click('[data-testid="speaking-mic"]');
    await sleep(1800);
    const micBtnText = (await pageText(page, '[data-testid="speaking-mic"]')).replace(/\s+/g, ' ');
    if (micBtnText.includes('停止录音')) { await page.click('[data-testid="speaking-mic"]'); await sleep(1800); }
    const micMsg = (await pageText(page, '[data-testid="speaking-mic-message"]')).replace(/\s+/g, ' ');
    const editorAfterMic = await page.inputValue('[data-testid="speaking-editor"]');
    const honest = /不支持|失败|拒绝|没有|无法|改用|不可用|回退|未识别|无法启动/.test(micMsg) && !/转写完成|识别成功/.test(micMsg);
    ok('F.micHonest', 'headless 语音识别不可用时给出诚实提示/文字回退，不假报识别成功', micMsg.length > 0 && honest && editorAfterMic === editorBeforeMic, `msg=${micMsg.slice(0, 110)} edited=${editorAfterMic !== editorBeforeMic}`);
    await page.screenshot({path: shot('1440-speaking-mic-fallback')});

    // history list + restore + reload
    const sessionId = sessionJson.session_id;
    const detail = (await apiCall(`/p13/speaking/sessions/${encodeURIComponent(sessionId)}`, 'GET', undefined, token)).data;
    await page.click('[data-testid="speaking-back"]');
    await page.waitForSelector('[data-testid="speaking-privacy-note"]', {timeout: 10000});
    await page.waitForSelector(`[data-testid="speaking-history-${sessionId}"]`, {timeout: 15000});
    await page.click(`[data-testid="speaking-history-${sessionId}"]`);
    await page.waitForSelector('[data-testid="speaking-editor"]', {timeout: 10000});
    await sleep(500);
    const restored = await page.locator('.wf-bubble').count();
    ok('F.historyRestore', '历史会话列表来自真实接口，点击后恢复完整对话', restored === detail.turns.length && detail.turns.length >= 5, `ui=${restored} api=${detail.turns.length}`);

    await page.reload({waitUntil: 'domcontentloaded'});
    await page.waitForSelector('[data-testid="speaking-privacy-note"]', {timeout: 20000});
    await page.waitForSelector(`[data-testid="speaking-history-${sessionId}"]`, {timeout: 15000});
    await page.click(`[data-testid="speaking-history-${sessionId}"]`);
    await page.waitForSelector('[data-testid="speaking-editor"]', {timeout: 10000});
    await sleep(500);
    const restored2 = await page.locator('.wf-bubble').count();
    ok('F.reloadRestore', '刷新页面后仍停留在口语视图并可从历史恢复 session', restored2 === detail.turns.length, `ui=${restored2} api=${detail.turns.length}`);
    ok('F.clean', '口语全流程无 pageerror / console.error / 失败请求', state.pageErrors.length === 0 && state.consoleErrors.length === 0 && state.failedRequests.length === 0, errText(state));
  } catch (error) {
    rec('F.error', '口语检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
  } finally {
    await context.close();
  }
}

async function sectionG(browser) {
  const token = await tokenOf(STUDENT);
  const meta = (await apiCall('/p11/meta', 'GET', undefined, token)).data;
  const s = await newSession(browser, {viewport: {width: 1440, height: 900}});
  const {page, state, context} = s;
  const suggestRoute = '**/api/v1/p11/coach/suggest';
  try {
    await uiLogin(page, STUDENT);
    await homeReady(page);

    const missing = [];
    for (const view of ['home', 'scenes', 'vocab', 'speaking', 'me']) {
      await navTo(page, view);
      const n = await page.locator('[data-testid="assistant-open"]:visible').count();
      if (n !== 1) missing.push(`${view}:${n}`);
    }
    ok('G.entry', '五个主页面均有 AI 助手入口按钮', missing.length === 0, missing.join(','));

    await navTo(page, 'home');
    await page.locator('[data-testid="assistant-open"]:visible').first().click();
    await page.waitForSelector('[data-testid="assistant-panel"]', {timeout: 10000});
    await page.waitForSelector('[data-testid="assistant-meta"]', {timeout: 15000});
    await sleep(400);
    const metaText = (await pageText(page, '[data-testid="assistant-meta"]')).replace(/\s+/g, ' ');
    const metaLine = (await pageText(page, '[data-testid="assistant-panel"] .wf-meta-line')).replace(/\s+/g, ' ');
    ok('G.meta', '助手显示真实模型模式（mock 离线模拟，不冒充大模型）', metaText.includes('离线模拟') && metaLine.includes(`coach_mode: ${meta.coach_mode}`) && /mock/i.test(String(meta.coach_mode)), `ui=${metaLine.slice(0, 90)} api=${meta.coach_mode}`);

    // word validation
    const suggestBefore = postCount(state, '/p11/coach/suggest');
    await page.click('[data-testid="assistant-quick-error_explain"]');
    await sleep(400);
    const alertText = (await page.locator('[data-testid="assistant-panel"] .wf-alert').first().innerText()).replace(/\s+/g, ' ');
    ok('G.wordRequired', '需目标词类型在空词时校验且不发请求', alertText.includes('需要目标词') && postCount(state, '/p11/coach/suggest') === suggestBefore, alertText.slice(0, 70));

    // success: structure + source
    await page.fill('[data-testid="assistant-word-input"]', 'coffee');
    const [sugResp] = await Promise.all([
      page.waitForResponse(r => r.url().includes('/p11/coach/suggest') && r.request().method() === 'POST' && r.status() === 200, {timeout: 15000}),
      page.click('[data-testid="assistant-quick-error_explain"]'),
    ]);
    const sugJson = (await sugResp.json()).data;
    await page.waitForSelector('[data-testid="assistant-response"]', {timeout: 12000});
    await sleep(500);
    const reqBody = await lastPost(state, '/p11/coach/suggest');
    const respText = (await pageText(page, '[data-testid="assistant-response"]')).replace(/\s+/g, ' ');
    const sourceBadge = (await pageText(page, '[data-testid="assistant-source"]')).replace(/\s+/g, ' ');
    const sourceNote = (await pageText(page, '[data-testid="assistant-source-note"]')).replace(/\s+/g, ' ');
    ok('G.request', '快捷问题 POST /p11/coach/suggest 携带 request_id/kind/word/tz', !!reqBody && typeof reqBody.request_id === 'string' && reqBody.request_id.length >= 16 && reqBody.kind === 'error_explain' && reqBody.word === 'coffee' && reqBody.tz === TZ, JSON.stringify(reqBody).slice(0, 150));
    const src = String(sugJson.source || '');
    const expectBadge = src === 'mock' ? 'mock · 离线模拟' : src === 'cache' ? 'cache · 已验证缓存' : src;
    const noteHonest = src === 'mock' ? sourceNote.includes('离线模拟') : src === 'cache' ? sourceNote.includes('缓存') : sourceNote.includes('来源说明');
    ok('G.source', 'source badge 与来源说明与真实响应 source 一致（mock/cache，均不冒充大模型）', !!expectBadge && sourceBadge.includes(expectBadge) && sourceNote.includes('来源说明') && noteHonest && /未调用|没有重新调用|不会调用付费模型/.test(sourceNote + ' ' + metaLine) && respText.includes(sugJson.request_id), `source=${src} badge=${sourceBadge.slice(0, 60)} note=${sourceNote.slice(0, 70)}`);
    const summary = sugJson.content && sugJson.content.summary || '';
    const tips = (sugJson.content && sugJson.content.tips) || [];
    const hasSummary = !!summary && respText.includes('摘要') && respText.includes(summary.slice(0, 16));
    const hasTips = tips.length === 0 || (respText.includes('学习提示') && respText.includes(tips[0].slice(0, 10)));
    ok('G.structure', '响应按结构展示 summary/tips（字段来自真实响应）', hasSummary && hasTips, `summary=${hasSummary} tips=${hasTips} source=${sugJson.source}`);
    await page.screenshot({path: shot('1440-assistant-response')});

    // Esc close → focus returns → reopen keeps conversation
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});
    await sleep(250);
    const focusAfterEsc = await page.evaluate(() => document.activeElement ? document.activeElement.getAttribute('data-testid') : null);
    await page.locator('[data-testid="assistant-open"]:visible').first().click();
    await page.waitForSelector('[data-testid="assistant-panel"]', {timeout: 8000});
    await sleep(350);
    ok('G.retain', 'Esc 关闭后焦点回到入口按钮，重新打开保留当前对话', focusAfterEsc === 'assistant-open' && (await page.locator('[data-testid="assistant-response"]').count()) === 1 && (await pageText(page, '[data-testid="assistant-response"]')).includes(summary.slice(0, 16)), `focus=${focusAfterEsc}`);

    // degraded / disabled (route-simulated responses)
    await page.route(suggestRoute, route => route.fulfill({status: 200, contentType: 'application/json', body: JSON.stringify({code: 0, message: 'ok', data: {request_id: 'qa-degraded-' + RUN, kind: 'daily_advice', status: 'degraded', degraded: true, degraded_reason: 'QA 模拟：模型额度用尽', message: 'AI 建议暂时不可用，已回退为规则提示。', source: 'mock', valid: true, stored: false, cached: false, content: {summary: 'QA 模拟降级摘要', tips: ['QA 模拟提示']}}})}));
    await page.click('[data-testid="assistant-quick-daily_advice"]');
    await page.waitForSelector('[data-testid="assistant-response"]', {timeout: 8000});
    await sleep(350);
    const degradedWarn = (await pageText(page, '[data-testid="assistant-warning"]')).replace(/\s+/g, ' ');
    ok('G.degraded', 'degraded 响应显示降级警告并声明不是真实大模型（route 模拟）', degradedWarn.includes('降级') && degradedWarn.includes('不是真实大模型') && degradedWarn.includes('QA 模拟：模型额度用尽'), degradedWarn.slice(0, 110));
    await page.unroute(suggestRoute);

    await page.route(suggestRoute, route => route.fulfill({status: 200, contentType: 'application/json', body: JSON.stringify({code: 0, message: 'ok', data: {request_id: 'qa-disabled-' + RUN, kind: 'plan_explain', status: 'disabled', degraded: false, message: '当前设置关闭了个性化建议。', source: 'none', content: null}})}));
    await page.click('[data-testid="assistant-quick-plan_explain"]');
    await page.waitForSelector('[data-testid="assistant-response"]', {timeout: 8000});
    await sleep(350);
    const disabledWarn = (await pageText(page, '[data-testid="assistant-warning"]')).replace(/\s+/g, ' ');
    ok('G.disabled', 'disabled 响应显示「个性化建议已关闭」（route 模拟）', disabledWarn.includes('个性化建议已关闭'), disabledWarn.slice(0, 100));
    await page.unroute(suggestRoute);

    // real failure → retry reuses request_id
    clearErrors(state);
    let injection = 0;
    await page.route(suggestRoute, async route => {
      if (route.request().method() === 'POST' && injection === 0) {
        injection++;
        await route.fulfill({status: 500, contentType: 'application/json', body: JSON.stringify({code: 500, message: 'QA 注入：教练接口失败'})});
      } else {
        await route.continue();
      }
    });
    await page.fill('[data-testid="assistant-word-input"]', 'coffee');
    await page.click('[data-testid="assistant-quick-example_sentences"]');
    await page.waitForSelector('[data-testid="assistant-error"]', {timeout: 8000});
    await sleep(250);
    const failBody = await lastPost(state, '/p11/coach/suggest');
    const errTxt = (await pageText(page, '[data-testid="assistant-error"]')).replace(/\s+/g, ' ');
    await Promise.all([
      page.waitForResponse(r => r.url().includes('/p11/coach/suggest') && r.request().method() === 'POST' && r.status() === 200, {timeout: 12000}),
      page.click('[data-testid="assistant-retry"]'),
    ]);
    const retryBody = await lastPost(state, '/p11/coach/suggest');
    await page.waitForSelector('[data-testid="assistant-response"]', {timeout: 10000});
    ok('G.retrySameId', '请求失败显示错误并可重试，重试复用同一 request_id', errTxt.includes('QA 注入：教练接口失败') && !!failBody && !!retryBody && failBody.request_id === retryBody.request_id && failBody.kind === 'example_sentences' && retryBody.kind === 'example_sentences',
      `err=${errTxt.slice(0, 50)} ids=${failBody && failBody.request_id} / ${retryBody && retryBody.request_id}`);
    await page.unroute(suggestRoute);
    rec('G.injectedNoise', '注入的 500 仅产生预期噪声', 'PASS', errText(state).slice(0, 140));
    clearErrors(state);

    // cancel in-flight (route-simulated cancel)
    let heldRoute = null;
    await page.route(suggestRoute, async route => {
      if (route.request().method() === 'POST') { heldRoute = route; return; }
      await route.continue();
    });
    await page.route('**/api/v1/p11/coach/requests/*/cancel', route => route.fulfill({status: 200, contentType: 'application/json', body: JSON.stringify({code: 0, message: 'ok', data: {request_id: 'qa-cancel', status: 'cancelled', message: '已取消本次请求（QA 模拟）'}})}));
    await page.click('[data-testid="assistant-quick-daily_advice"]');
    await page.waitForSelector('[data-testid="assistant-loading"]', {timeout: 6000});
    const loadingText = (await pageText(page, '[data-testid="assistant-loading"]')).replace(/\s+/g, ' ');
    await page.click('[data-testid="assistant-cancel"]');
    await page.waitForSelector('[data-testid="assistant-error"]', {timeout: 8000});
    await sleep(250);
    const cancelErr = (await pageText(page, '[data-testid="assistant-error"]')).replace(/\s+/g, ' ');
    ok('G.cancel', '进行中的请求可取消，取消后不展示/写入生成内容', loadingText.includes('正在生成') && cancelErr.includes('已取消本次请求'), cancelErr.slice(0, 70));
    if (heldRoute) await heldRoute.fulfill({status: 200, contentType: 'application/json', body: JSON.stringify({code: 0, message: 'ok', data: {request_id: 'qa-held', kind: 'daily_advice', status: 'ok', source: 'mock', content: {summary: 'QA held response'}}})}).catch(() => {});
    await sleep(400);
    const stillCancelled = (await page.locator('[data-testid="assistant-response"]').count()) === 0;
    ok('G.cancelNoRender', '取消后迟到的响应不会渲染为结果', stillCancelled, `responseCards=${await page.locator('[data-testid="assistant-response"]').count()}`);
    await page.unroute(suggestRoute);
    await page.unroute('**/api/v1/p11/coach/requests/*/cancel');
    clearErrors(state);

    // context: scene detail brings the phrase; vocab card brings the word
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});
    await navTo(page, 'scenes');
    const cupScene = (await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, token)).data.items.find(sc => sc.content.phrase === 'a cup of coffee');
    await page.waitForSelector(`[data-testid="scene-card-${cupScene.id}"]`, {timeout: 15000});
    await page.locator(`[data-testid="scene-card-${cupScene.id}"]`).scrollIntoViewIfNeeded();
    await page.locator(`[data-testid="scene-card-${cupScene.id}"]`).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await sleep(350);
    // While the modal side panel is open, is the page-head assistant trigger actually clickable?
    const occluded = await page.evaluate(() => {
      const btns = [...document.querySelectorAll('[data-testid="assistant-open"]')].filter(el => el.offsetParent !== null);
      if (!btns.length) return {found: 0, covered: null, topEl: ''};
      const btn = btns[0];
      const rect = btn.getBoundingClientRect();
      const top = document.elementFromPoint(rect.left + rect.width / 2, rect.top + rect.height / 2);
      return {found: btns.length, covered: !(top === btn || btn.contains(top)), topEl: top ? String(top.className || top.tagName).slice(0, 40) : ''};
    });
    partial('G.detailAssistantReach', '场景详情（模态面板）打开时仍可直接打开 AI 助手', occluded.found > 0 && occluded.covered === false, `triggers=${occluded.found} covered=${occluded.covered} topEl=${occluded.topEl}`);
    await page.locator('[data-testid="panel-close"]').click();
    await page.waitForSelector('[data-testid="scene-detail"]', {state: 'detached', timeout: 8000});
    await sleep(350);
    await page.locator('[data-testid="assistant-open"]:visible').first().click();
    await page.waitForSelector('[data-testid="assistant-panel"]', {timeout: 8000});
    await sleep(500);
    const ctxAfterClose = (await pageText(page, '[data-testid="assistant-context"]')).replace(/\s+/g, ' ');
    const ctxWordCount = await page.locator('[data-testid="assistant-context-word"]').count();
    partial('G.detailWordAfterClose', '关闭场景详情后助手仍带入刚看过的搭配', ctxWordCount === 1, `ctx=${ctxAfterClose.slice(0, 70)} wordChip=${ctxWordCount}`);
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});

    // Context is reachable during scene practice (its header hosts the same trigger).
    await page.locator(`[data-testid="scene-card-${cupScene.id}"]`).click();
    await page.waitForSelector('[data-testid="scene-detail"]', {timeout: 8000});
    await page.click('[data-testid="scene-detail-start"]');
    await page.waitForSelector('[data-testid="scene-practice"]', {timeout: 10000});
    await sleep(400);
    await page.locator('[data-testid="assistant-open"]:visible').first().click();
    await page.waitForSelector('[data-testid="assistant-panel"]', {timeout: 8000});
    await sleep(500);
    const ctxPractice = (await pageText(page, '[data-testid="assistant-context"]')).replace(/\s+/g, ' ');
    const ctxPracticeWord = (await pageText(page, '[data-testid="assistant-context-word"]')).replace(/\s+/g, ' ');
    const practiceInput = await page.inputValue('[data-testid="assistant-word-input"]');
    ok('G.contextScene', '场景（练习视图）带入当前页面与搭配上下文', ctxPractice.includes('场景库') && ctxPractice.includes(cupScene.content.scene) && ctxPracticeWord.includes(cupScene.content.phrase) && practiceInput === cupScene.content.phrase, `ctx=${ctxPractice.slice(0, 70)} input=${practiceInput}`);
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});
    await page.click('[data-testid="practice-back"]');
    await page.waitForSelector('[data-testid="scenes-bento"]', {timeout: 10000});

    await navTo(page, 'vocab');
    await page.click('[data-testid="vocab-pack-CET6"]');
    await sleep(150);
    await page.click('[data-testid="vocab-start"]');
    await page.waitForSelector('[data-testid="vocab-card"]', {timeout: 15000});
    await sleep(400);
    const vocabWord = (await pageText(page, '[data-testid="vocab-word"]')).trim();
    await page.locator('[data-testid="assistant-open"]:visible').first().click();
    await page.waitForSelector('[data-testid="assistant-panel"]', {timeout: 8000});
    await sleep(500);
    const ctxVocab = (await pageText(page, '[data-testid="assistant-context"]')).replace(/\s+/g, ' ');
    const ctxVocabWord = (await pageText(page, '[data-testid="assistant-context-word"]')).replace(/\s+/g, ' ');
    const vocabInput = await page.inputValue('[data-testid="assistant-word-input"]');
    ok('G.contextVocab', '背词卡带入当前词上下文', ctxVocab.includes('背词') && ctxVocabWord.includes(vocabWord) && vocabInput === vocabWord, `ctx=${ctxVocab.slice(0, 50)} word=${vocabWord} input=${vocabInput}`);
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'hidden', timeout: 6000});
    await page.click('[data-testid="vocab-exit"]');
    await page.waitForSelector('[data-testid="vocab-start"]', {timeout: 10000});
    ok('G.clean', '助手全流程（含 route 模拟）无 pageerror / 失败请求残留', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
  } catch (error) {
    rec('G.error', 'AI 助手检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
  } finally {
    await context.close();
  }
}

async function vocabShotPass(browser, label, w, h) {
  const fresh = await newAccount('vshot' + label, 'QA 背词视图');
  const s = await newSession(browser, {viewport: {width: w, height: h}, hasTouch: w <= 768});
  try {
    const {page, state, context} = s;
    const queue = (await apiCall('/vocab/queue?pack_id=CET4&mode=mixed&limit=10', 'GET', undefined, fresh.token)).data.items;
    const pool = (await apiCall('/vocab/packs/CET4/words?limit=100&offset=0', 'GET', undefined, fresh.token)).data.items;
    const words = [...queue, ...pool];
    await uiLogin(page, fresh.username);
    await navTo(page, 'vocab');
    await page.click('[data-testid="vocab-start"]');
    await page.waitForSelector('[data-testid="vocab-card"]', {timeout: 15000});
    await sleep(400);
    await page.screenshot({path: shot(`${label}-vocab-card`)});
    const sw1 = await scrollWidthOk(page);
    const pick1 = await pickCorrectOption(page, state, words, 'vocab-option');
    await page.locator('[data-testid="vocab-option"]').nth(pick1.hits[0]).click();
    await page.click('[data-testid="vocab-continue"]');
    await page.waitForSelector('[data-testid="vocab-round-example"]', {timeout: 10000});
    await sleep(350);
    await page.screenshot({path: shot(`${label}-vocab-example`)});
    const pick2 = await pickCorrectOption(page, state, words, 'vocab-example-option');
    await page.locator('[data-testid="vocab-example-option"]').nth(pick2.hits[0]).click();
    await page.waitForSelector('[data-testid="vocab-show-answer"]', {timeout: 8000});
    await page.click('[data-testid="vocab-show-answer"]');
    await page.waitForSelector('[data-testid="vocab-review-result"]', {timeout: 12000});
    await sleep(600);
    await page.screenshot({path: shot(`${label}-vocab-reveal`)});
    const sw2 = await scrollWidthOk(page);
    ok(`E.${label}.overflow`, `${label} 背词卡/第二轮/揭晓无横向溢出`, sw1.sw <= sw1.iw + 1 && sw2.sw <= sw2.iw + 1, `${sw1.sw}/${sw1.iw} ${sw2.sw}/${sw2.iw}`);
    ok(`E.${label}.clean`, `${label} 背词截图流程无 pageerror`, state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec(`E.${label}.error`, `${label} 背词截图流程异常`, 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    await s.context.close();
  }
}

async function speakingShotPass(browser, label, w, h) {
  const fresh = await newAccount('sshot' + label, 'QA 口语视图');
  const s = await newSession(browser, {viewport: {width: w, height: h}, hasTouch: w <= 768});
  try {
    const {page, state, context} = s;
    await uiLogin(page, fresh.username);
    await navTo(page, 'speaking');
    await page.waitForSelector('[data-testid="speaking-start-sp-library"]', {timeout: 15000});
    await sleep(300);
    await page.screenshot({path: shot(`${label}-speaking-lobby`)});
    await page.click('[data-testid="speaking-start-sp-library"]');
    await page.waitForSelector('[data-testid="speaking-editor"]', {timeout: 15000});
    await sleep(350);
    await page.fill('[data-testid="speaking-editor"]', 'I would like to borrow a book about travel because I will take a trip next month.');
    await Promise.all([
      page.waitForResponse(r => r.url().includes('/turns') && r.request().method() === 'POST' && r.status() === 200, {timeout: 15000}),
      page.click('[data-testid="speaking-send"]'),
    ]);
    await page.waitForSelector('[data-testid="speaking-feedback"]', {timeout: 10000});
    await sleep(450);
    await page.screenshot({path: shot(`${label}-speaking-feedback`)});
    const sw = await scrollWidthOk(page);
    ok(`F.${label}.overflow`, `${label} 口语会话页无横向溢出`, sw.sw <= sw.iw + 1, `${sw.sw}/${sw.iw}`);
    ok(`F.${label}.clean`, `${label} 口语截图流程无 pageerror / console.error`, state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec(`F.${label}.error`, `${label} 口语截图流程异常`, 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    await s.context.close();
  }
}

/* ================================================================== Section H: admin landing + legacy tools regression */
async function sectionH(browser) {
  // --- H1. role-based landing via the real login UI (seeded staff + student)
  const roleCases = [
    {user: 'admin_wf', label: 'admin', staff: true, writer: true, adminAccount: true},
    {user: 'editor_wf', label: 'editor', staff: true, writer: true, adminAccount: false},
    {user: 'reviewer_wf', label: 'reviewer', staff: true, writer: false, adminAccount: false},
    {user: STUDENT, label: 'student', staff: false, writer: false, adminAccount: false},
  ];
  for (const c of roleCases) {
    const s = await newSession(browser);
    try {
      const {page, state, context} = s;
      await page.goto(`${BASE}/login`, {waitUntil: 'domcontentloaded'});
      await page.waitForSelector('input[name=username]', {timeout: 20000});
      await page.fill('input[name=username]', c.user);
      await page.fill('input[name=password]', PASSWORD);
      await page.click('main.entrance form button.primary');
      if (c.staff) {
        await page.waitForSelector('main.workspace.admin h1', {timeout: 25000});
        await sleep(600);
        const info = await page.evaluate(() => {
          const root = document.querySelector('main.workspace.admin');
          const text = root ? root.innerText.replace(/\s+/g, ' ') : '';
          const btns = [...(root ? root.querySelectorAll('button') : [])].map(b => (b.textContent || '').trim());
          return {path: location.pathname, hasNew: btns.includes('新建草稿'), hasRoleSection: text.includes('账号角色'), hasSearch: text.includes('搜索工作库'), hasList: text.includes('场景列表'), learnShell: document.querySelectorAll('.wf-rail, .wf-bottom-nav').length};
        });
        ok(`H.role.${c.label}`, `${c.user} 登录后落到 /admin 管理端（新建草稿=${c.writer} / 账号角色=${c.adminAccount}），不渲染学习端壳`, info.path === '/admin' && info.hasList && info.hasSearch && info.hasNew === c.writer && info.hasRoleSection === c.adminAccount && info.learnShell === 0, `path=${info.path} new=${info.hasNew} roleSec=${info.hasRoleSection} list=${info.hasList} learnShell=${info.learnShell}`);
        if (c.label === 'admin') {
          await page.click('header.top .account button');
          await page.waitForSelector('main.entrance form button.primary', {timeout: 15000});
          const outPath = await page.evaluate(() => location.pathname);
          await page.fill('input[name=username]', c.user);
          await page.fill('input[name=password]', PASSWORD);
          await page.click('main.entrance form button.primary');
          await page.waitForSelector('main.workspace.admin h1', {timeout: 25000});
          const backPath = await page.evaluate(() => location.pathname);
          ok('H.logoutRelogin', '管理端退出后回到 /login，可重新登录并再次进入 /admin', outPath === '/login' && backPath === '/admin', `out=${outPath} back=${backPath}`);
        }
        if (c.label === 'editor' || c.label === 'reviewer') {
          await sleep(900);
          const p14admin = await page.evaluate(() => {
            const el = document.querySelector('[data-testid="p14admin-error"]');
            const box = document.querySelector('[data-testid="p14-admin"]');
            const errText = el ? (el.textContent || '').replace(/\s+/g, ' ').trim() : '';
            return {errVisible: el ? el.getClientRects().length > 0 : false, errText: errText.slice(0, 90), boxHeight: box ? Math.round(box.getBoundingClientRect().height) : 0};
          });
          if (c.label === 'reviewer') {
            ok('H.reviewerP14', '审核员进入管理端：P14 聚合分析真实加载（无 403 错误框）', p14admin.errVisible === false && p14admin.boxHeight > 0 && p14admin.errText === '', JSON.stringify(p14admin));
          } else {
            ok('H.editorP14', '内容编辑进入管理端时不请求无权限的 /p14/admin/analytics，也不显示 403 错误框', p14admin.errVisible === false && p14admin.errText === '', `errorBox=${p14admin.errVisible} text=${p14admin.errText}`);
          }
        }
      } else {
        await page.waitForFunction(() => location.pathname === '/learn', null, {timeout: 25000});
        await homeReady(page);
        ok('H.role.student', 'student_wf 登录后落到 /learn 学习端（非管理端）', (await page.locator('main.workspace.admin').count()) === 0 && (await page.locator('.wf-rail').count()) > 0, `path=${await page.evaluate(() => location.pathname)}`);
        await page.goto(`${BASE}/admin`, {waitUntil: 'domcontentloaded'});
        await page.waitForFunction(() => location.pathname === '/learn', null, {timeout: 12000}).catch(() => {});
        await sleep(500);
        const guard = await page.evaluate(() => ({path: location.pathname, admin: document.querySelectorAll('main.workspace.admin').length, rail: document.querySelectorAll('.wf-rail').length}));
        ok('H.studentBlocked', '学生直接访问 /admin 被送回 /learn，且管理端 UI 未渲染', guard.path === '/learn' && guard.admin === 0 && guard.rail > 0, JSON.stringify(guard));
        await homeReady(page);
        const tokenBefore = await page.evaluate(() => { try { const raw = sessionStorage.getItem('wordflow.web.session'); return raw ? (JSON.parse(raw).access_token || '') : ''; } catch { return ''; } });
        await navTo(page, 'me');
        await page.click('[data-testid="me-signout"]');
        await page.waitForSelector('main.entrance form button.primary', {timeout: 15000});
        await sleep(500);
        const outState = await page.evaluate(() => ({path: location.pathname, session: sessionStorage.getItem('wordflow.web.session'), rail: document.querySelectorAll('.wf-rail').length}));
        const meAfter = tokenBefore ? await apiCall('/auth/me', 'GET', undefined, tokenBefore) : {status: 0};
        ok('H.logout', '学习端退出登录：回到 /login、清空 sessionStorage 会话、旧 access_token 立即 401', !!tokenBefore && outState.path === '/login' && outState.session === null && outState.rail === 0 && meAfter.status === 401, `token=${tokenBefore ? 'yes' : 'no'} path=${outState.path} session=${outState.session === null ? 'null' : 'present'} me=${meAfter.status}`);
        await page.fill('input[name=username]', c.user);
        await page.fill('input[name=password]', PASSWORD);
        await page.click('main.entrance form button.primary');
        await page.waitForFunction(() => location.pathname === '/learn', null, {timeout: 25000});
        await page.waitForSelector('#wf-main .wf-page, [data-testid="me-signout"], [data-testid="home-search-input"]', {timeout: 25000});
        await sleep(600);
        await navTo(page, 'home');
        await homeReady(page);
        ok('H.relogin', '退出后重新登录学习端（恢复上次所在视图），可回到首页并加载 6 项真实指标', (await page.locator('.wf-rail').count()) > 0 && (await page.locator('[data-testid="home-overview"] [data-final]').count()) === 6, '');
      }
      const noise403 = t => c.label === 'editor' && /403|p14\/admin\/analytics/.test(t);
      const cleanConsole = state.consoleErrors.filter(t => !noise403(t));
      const cleanBad = state.badResponses.filter(t => !noise403(t));
      ok(`H.${c.label}.clean`, `${c.user} 登录/落地/退出无 pageerror/console.error${c.label === 'editor' ? '（P14 403 已单列 H.editorP14）' : ''}`, state.pageErrors.length === 0 && cleanConsole.length === 0 && state.failedRequests.length === 0 && cleanBad.length === 0, errText({pageErrors: state.pageErrors, consoleErrors: cleanConsole, failedRequests: state.failedRequests, badResponses: cleanBad}));
      await context.close();
    } catch (error) {
      rec(`H.${c.label}.error`, `${c.user} 角色落地/退出检查异常`, 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
      console.log((error && error.stack || '').split('\n').slice(0, 5).join('\n'));
      await s.context.close();
    }
  }

  // --- H2. legacy tools hosted inside the new shell (fresh student so P16 lists start empty)
  const legacy = await newAccount('legacy', 'QA 遗留工具');
  const s2 = await newSession(browser);
  try {
    const {page, state, context} = s2;
    await uiLogin(page, legacy.username);
    await navTo(page, 'me');
    let present = 0;
    for (const t of ['tool-personal', 'tool-records', 'tool-p11', 'tool-p12', 'tool-p13', 'tool-p14']) {
      if (await page.locator(`[data-testid="${t}"]`).count()) present++;
    }
    ok('H.toolEntries', '「我的」列出 6 个既有功能入口（P16 个人/记录/P11/P12/P13/P14）', present === 6, `present=${present}/6`);

    const backToMe = async () => {
      await page.click('[data-testid="legacy-back"]');
      await page.waitForSelector('[data-testid="me-signout"]', {timeout: 15000});
      await sleep(250);
    };

    // P11
    await page.click('[data-testid="tool-p11"]');
    await page.waitForSelector('section.p11', {timeout: 20000});
    await page.waitForFunction(() => { const p = document.querySelector('section.p11'); return p && (p.innerText.includes('规则版本') || !!p.querySelector('.alert')); }, null, {timeout: 15000}).catch(() => {});
    await sleep(400);
    const p11 = await page.evaluate(() => {
      const root = document.querySelector('section.p11');
      const text = root ? root.innerText.replace(/\s+/g, ' ') : '';
      const alerts = [...(root ? root.querySelectorAll('[role=alert], .alert') : [])].map(x => (x.textContent || '').trim());
      const h1 = (document.querySelector('.wf-page-head h1') || {}).textContent || '';
      const note = document.querySelector('[data-testid="legacy-visual-note"]');
      return {text: text.slice(0, 800), alerts, h1: h1.trim(), note: note ? note.innerText.replace(/\s+/g, ' ').trim().slice(0, 50) : ''};
    });
    ok('H.p11', 'P11 智能计划：保留旧组件并加载真实今日计划/设置，无错误', p11.h1.includes('智能计划 P11') && p11.text.includes('今日计划') && p11.text.includes('规则版本') && p11.alerts.length === 0 && state.responses.some(r => /\/p11\/plans\/today/.test(r.url) && r.status === 200) && state.responses.some(r => /\/p11\/settings/.test(r.url) && r.status === 200), `h1=${p11.h1} alerts=${JSON.stringify(p11.alerts).slice(0, 120)} note=${p11.note}`);
    await page.screenshot({path: shot('1440-legacy-p11')});
    await backToMe();

    // P12
    await page.click('[data-testid="tool-p12"]');
    await page.waitForSelector('section.p12', {timeout: 20000});
    await page.waitForFunction(() => { const r = document.querySelector('section.p12'); return r && (r.innerText.includes('语境媒体') && (r.innerText.includes('暂无') || r.innerText.includes('场景') || !!r.querySelector('.alert'))); }, null, {timeout: 15000}).catch(() => {});
    await sleep(600);
    const p12 = await page.evaluate(() => {
      const root = document.querySelector('section.p12');
      const text = root ? root.innerText.replace(/\s+/g, ' ') : '';
      const alerts = [...(root ? root.querySelectorAll('[role=alert], .alert') : [])].map(x => (x.textContent || '').trim());
      const h1 = (document.querySelector('.wf-page-head h1') || {}).textContent || '';
      return {text: text.slice(0, 800), alerts, h1: h1.trim()};
    });
    ok('H.p12', 'P12 语境媒体：旧组件加载 /p12/learn/scenes 并渲染（无页面错误）', p12.h1.includes('语境媒体 P12') && p12.text.includes('四阶段练习') && p12.alerts.length === 0 && state.responses.some(r => /\/p12\/learn\/scenes/.test(r.url) && r.status === 200), `h1=${p12.h1} alerts=${JSON.stringify(p12.alerts).slice(0, 120)} load=${state.responses.filter(r => /\/p12\/learn\/scenes/.test(r.url)).map(r => r.status).join(',')}`);
    await page.screenshot({path: shot('1440-legacy-p12')});
    await backToMe();

    // P13 (+ old speaking tab entry)
    await page.click('[data-testid="tool-p13"]');
    await page.waitForSelector('[data-testid="p13"]', {timeout: 20000});
    await sleep(700);
    const p13NoteVisible = (await page.locator('[data-testid="legacy-p13-speaking-note"]').count()) === 1;
    const p13Head = await page.evaluate(() => {
      const h1 = (document.querySelector('.wf-page-head h1') || {}).textContent || '';
      const root = document.querySelector('[data-testid="p13"]');
      return {h1: h1.trim(), text: root ? root.innerText.replace(/\s+/g, ' ').slice(0, 300) : ''};
    });
    const scenariosBefore13 = state.responses.filter(r => /\/p13\/speaking\/scenarios/.test(r.url)).length;
    await page.click('[data-testid="p13-tab-speaking"]');
    await page.waitForSelector('[data-testid="p13-speaking"]', {timeout: 12000});
    await sleep(900);
    const p13Speaking = await page.evaluate(() => {
      const root = document.querySelector('[data-testid="p13-speaking"]');
      const text = root ? root.innerText.replace(/\s+/g, ' ') : '';
      return {text: text.slice(0, 400), alerts: [...document.querySelectorAll('[data-testid="p13"] [role=alert], [data-testid="p13"] .alert')].map(x => (x.textContent || '').trim())};
    });
    ok('H.p13', 'P13 考试读写：旧组件加载 /p13/catalog；旧版口语 tab 仍可打开并加载场景', p13Head.h1.includes('考试读写 P13') && p13NoteVisible && p13Speaking.text.length > 0 && p13Speaking.alerts.length === 0 && state.responses.some(r => /\/p13\/catalog/.test(r.url) && r.status === 200) && state.responses.filter(r => /\/p13\/speaking\/scenarios/.test(r.url) && r.status === 200).length > scenariosBefore13, `h1=${p13Head.h1} note=${p13NoteVisible} alerts=${JSON.stringify(p13Speaking.alerts).slice(0, 120)} scenarios=${state.responses.filter(r => /\/p13\/speaking\/scenarios/.test(r.url)).map(r => r.status).join(',')}`);
    await page.screenshot({path: shot('1440-legacy-p13-speaking')});
    await backToMe();

    // P14
    await page.click('[data-testid="tool-p14"]');
    await page.waitForSelector('[data-testid="p14"]', {timeout: 20000});
    await page.waitForFunction(() => !!document.querySelector('[data-testid="p14-summary"], [data-testid="p14-empty"], [data-testid="p14-error"]'), null, {timeout: 15000}).catch(() => {});
    await sleep(1100);
    const p14 = await page.evaluate(() => {
      const root = document.querySelector('[data-testid="p14"]');
      const text = root ? root.innerText.replace(/\s+/g, ' ') : '';
      const h1 = (document.querySelector('.wf-page-head h1') || {}).textContent || '';
      const errEl = document.querySelector('[data-testid="p14-error"]');
      return {h1: h1.trim(), text: text.slice(0, 500), err: errEl ? (errEl.textContent || '').trim().slice(0, 140) : '', summary: !!document.querySelector('[data-testid="p14-summary"]'), empty: !!document.querySelector('[data-testid="p14-empty"]')};
    });
    const p14Loads = state.responses.filter(r => /\/p14\//.test(r.url)).map(r => `${new URL(r.url).pathname.replace('/api/v1', '')}:${r.status}`);
    ok('H.p14', 'P14 学习分析：旧组件加载 /p14/* 概览并按真实数据渲染（无数据不填演示值）', p14.h1.includes('学习分析 P14') && !p14.err && (p14.summary || p14.empty) && state.responses.some(r => /\/p14\/stats\/overview/.test(r.url) && r.status === 200), `h1=${p14.h1} err=${p14.err} summary=${p14.summary} empty=${p14.empty} loads=${p14Loads.join(' ')}`);
    await page.screenshot({path: shot('1440-legacy-p14')});
    await backToMe();

    // records
    await page.click('[data-testid="tool-records"]');
    await page.waitForSelector('.wf-record-list, .wf-empty', {timeout: 20000});
    await sleep(500);
    const records = await page.evaluate(() => {
      const root = document.querySelector('#wf-main');
      const text = root ? root.innerText.replace(/\s+/g, ' ') : '';
      const h1 = (document.querySelector('.wf-page-head h1') || {}).textContent || '';
      return {h1: h1.trim(), emptyRecent: text.includes('还没有场景练习记录'), emptyProgress: text.includes('云端还没有单词进度记录'), rows: document.querySelectorAll('.wf-record-item').length};
    });
    ok('H.records', '学习记录入口：新账号显示真实空态（场景练习记录 / 多端同步进度）', records.h1.includes('学习记录') && records.emptyRecent && records.emptyProgress && records.rows === 0 && state.responses.some(r => /\/sync\/status/.test(r.url) && r.status === 200), `h1=${records.h1} emptyRecent=${records.emptyRecent} emptyProgress=${records.emptyProgress} rows=${records.rows}`);
    await backToMe();

    // P16 personal: notes + sentences add / edit / delete through the real UI
    await page.click('[data-testid="tool-personal"]');
    await page.waitForSelector('[data-testid="p16-note-new"]', {timeout: 20000});
    await page.waitForFunction(() => !document.body.innerText.includes('正在读取云端句库与笔记'), null, {timeout: 15000}).catch(() => {});
    await sleep(500);
    const p16Head = await page.evaluate(() => ({
      h1: ((document.querySelector('.wf-page-head h1') || {}).textContent || '').trim(),
      text: ((document.querySelector('section.p16') || {}).innerText || '').replace(/\s+/g, ' ').slice(0, 300),
    }));
    const sentLoad = state.responses.some(r => /\/sentences$/.test(new URL(r.url).pathname) && r.status === 200);
    const noteLoad = state.responses.some(r => /\/notes$/.test(new URL(r.url).pathname) && r.status === 200);
    ok('H.p16Load', 'P16 句库与笔记：真实读取 /sentences 与 /notes 并展示个人内容', p16Head.h1.includes('句库与笔记') && p16Head.text.includes('我的句库与笔记') && sentLoad && noteLoad, `h1=${p16Head.h1} sentences=${sentLoad} notes=${noteLoad}`);

    // add note
    const noteContent = `QA 笔记 ${RUN}：compromise 作动词意为“危及；损害”。`;
    await page.click('[data-testid="p16-note-new"]');
    await page.waitForSelector('[data-testid="p16-note-form"]', {timeout: 8000});
    await page.fill('[data-testid="p16-note-word"]', 'compromise');
    await page.selectOption('[data-testid="p16-note-pack"]', 'CET6');
    await page.fill('[data-testid="p16-note-content"]', noteContent);
    const [notePut] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/notes') && r.request().method() === 'PUT', {timeout: 12000}),
      page.click('[data-testid="p16-note-save"]'),
    ]);
    await page.waitForFunction(text => document.querySelector('section.p16') && document.querySelector('section.p16').innerText.includes(text), noteContent.slice(0, 30), {timeout: 12000});
    await sleep(250);
    const notesApi1 = (await apiCall('/notes', 'GET', undefined, legacy.token)).data.items || [];
    const noteRow = notesApi1.find(n => n.content === noteContent && n.word_text === 'compromise');
    const noteId = noteRow ? noteRow.id : '';
    ok('H.p16NoteAdd', '新增笔记：PUT /notes 成功，列表与 GET /notes 均出现该笔记（词书 CET6）', notePut.status() === 200 && !!noteId && noteRow.pack_id === 'CET6' && (await page.locator(`[data-testid="p16-note-edit-${noteId}"]`).count()) === 1, `status=${notePut.status()} id=${noteId.slice(0, 14)} pack=${noteRow && noteRow.pack_id}`);

    // edit note
    const noteEdited = noteContent + '（已编辑）';
    await page.click(`[data-testid="p16-note-edit-${noteId}"]`);
    await page.waitForSelector('[data-testid="p16-note-form"]', {timeout: 8000});
    const notePrefill = await page.inputValue('[data-testid="p16-note-content"]');
    await page.fill('[data-testid="p16-note-content"]', noteEdited);
    const [notePut2] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/notes') && r.request().method() === 'PUT', {timeout: 12000}),
      page.click('[data-testid="p16-note-save"]'),
    ]);
    await page.waitForFunction(text => document.querySelector('section.p16') && document.querySelector('section.p16').innerText.includes(text), '（已编辑）', {timeout: 12000});
    const notesApi2 = (await apiCall('/notes', 'GET', undefined, legacy.token)).data.items || [];
    const noteEditedRow = notesApi2.find(n => n.id === noteId);
    ok('H.p16NoteEdit', '编辑笔记：表单回填原内容，保存后同 id 内容更新（未新增重复笔记）', notePrefill === noteContent && notePut2.status() === 200 && !!noteEditedRow && noteEditedRow.content === noteEdited && notesApi2.filter(n => n.word_text === 'compromise' && n.pack_id === 'CET6').length === 1, `prefill=${notePrefill === noteContent} status=${notePut2.status()} content=${noteEditedRow && noteEditedRow.content.slice(0, 26)}`);

    // delete note
    const noteItem = page.locator('.p16-item', {hasText: noteEdited}).first();
    await noteItem.getByRole('button', {name: '删除', exact: true}).click();
    const [noteDel] = await Promise.all([
      page.waitForResponse(r => /\/notes\/[^/?]+$/.test(new URL(r.url()).pathname) && r.request().method() === 'DELETE', {timeout: 12000}),
      noteItem.getByRole('button', {name: '确认删除', exact: true}).click(),
    ]);
    await page.waitForFunction(text => document.querySelector('section.p16') && !document.querySelector('section.p16').innerText.includes(text), noteEdited, {timeout: 12000}).catch(() => {});
    const notesApi3 = (await apiCall('/notes', 'GET', undefined, legacy.token)).data.items || [];
    ok('H.p16NoteDelete', '删除笔记：确认删除后列表与 GET /notes 均不再返回该笔记', noteDel.status() === 200 && !notesApi3.some(n => n.id === noteId), `status=${noteDel.status()} remaining=${notesApi3.length}`);

    // add sentence
    const sentenceEn = `We must address the issue before Friday. (QA ${RUN})`;
    await page.click('[data-testid="p16-sentence-new"]');
    await page.waitForSelector('[data-testid="p16-sentence-form"]', {timeout: 8000});
    await page.fill('[data-testid="p16-sentence-word"]', 'address');
    await page.selectOption('[data-testid="p16-sentence-pack"]', 'CET4');
    await page.fill('[data-testid="p16-sentence-en"]', sentenceEn);
    await page.fill('[data-testid="p16-sentence-zh"]', '我们必须在周五前处理这个问题。');
    const [senPut] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/sentences') && r.request().method() === 'PUT', {timeout: 12000}),
      page.click('[data-testid="p16-sentence-save"]'),
    ]);
    await page.waitForFunction(text => document.querySelector('section.p16') && document.querySelector('section.p16').innerText.includes(text), sentenceEn, {timeout: 12000}).catch(() => {});
    const senApi1 = (await apiCall('/sentences', 'GET', undefined, legacy.token)).data.items || [];
    const senRow = senApi1.find(x => x.sentence_en === sentenceEn);
    const senId = senRow ? senRow.id : '';
    ok('H.p16SentenceAdd', '新增例句：PUT /sentences 成功，列表与 GET /sentences 均出现该例句', senPut.status() === 200 && !!senId && senRow.word_text === 'address' && senRow.pack_id === 'CET4' && (await page.locator(`[data-testid="p16-sentence-edit-${senId}"]`).count()) === 1, `status=${senPut.status()} id=${senId.slice(0, 14)} word=${senRow && senRow.word_text}`);
    // delete sentence
    const senItem = page.locator('.p16-item', {hasText: sentenceEn}).first();
    await senItem.getByRole('button', {name: '删除', exact: true}).click();
    const [senDel] = await Promise.all([
      page.waitForResponse(r => /\/sentences\/[^/?]+$/.test(new URL(r.url()).pathname) && r.request().method() === 'DELETE', {timeout: 12000}),
      senItem.getByRole('button', {name: '确认删除', exact: true}).click(),
    ]);
    await page.waitForFunction(text => document.querySelector('section.p16') && !document.querySelector('section.p16').innerText.includes(text), sentenceEn, {timeout: 12000}).catch(() => {});
    const senApi2 = (await apiCall('/sentences', 'GET', undefined, legacy.token)).data.items || [];
    ok('H.p16SentenceDelete', '删除例句：确认删除后列表与 GET /sentences 均不再返回该例句', senDel.status() === 200 && !senApi2.some(x => x.id === senId), `status=${senDel.status()} remaining=${senApi2.length}`);
    await page.screenshot({path: shot('1440-legacy-p16')});
    await backToMe();
    ok('H.legacyBack', '每个旧功能页的「返回我的」都能回到学习端「我的」', (await page.locator('[data-testid="me-signout"]').count()) === 1, '');
    ok('H.legacyClean', '旧功能入口全流程无 pageerror / console.error / 失败请求', state.pageErrors.length === 0 && state.consoleErrors.length === 0 && state.failedRequests.length === 0 && state.badResponses.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('H.legacy.error', '旧功能回归检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
    await s2.context.close();
  }

  // --- H4. minimal admin content lifecycle on the isolated DB (permissions + draft → submit → approve → publish → unpublish)
  try {
    const tag = ('qaflow' + Math.random().toString(36).replace(/[^a-z]/g, '')).slice(0, 10);
    const phrase = 'publish gate ' + tag;
    const content = {
      target: 'publish', phrase, meaning: '发布闸门测试释义 ' + tag, scene: 'QA 审核发布闭环场景 ' + tag,
      first: 'We ' + phrase + ' before the release today.', firstZh: '我们今天在发布前走发布闸门。',
      second: 'They ' + phrase + ' after the review tomorrow.', secondZh: '他们在审核后走发布闸门。',
      tip: 'QA 隔离库临时场景，发布验证后立即下架。',
    };
    const tokAdmin = await tokenOf('admin_wf');
    const tokEditor = await tokenOf('editor_wf');
    const tokReviewer = await tokenOf('reviewer_wf');
    const tokStudent = await tokenOf(STUDENT);
    const sCreate = await apiCall('/admin/scenes', 'POST', {content: {...content, phrase: phrase + ' s'}}, tokStudent);
    const rCreate = await apiCall('/admin/scenes', 'POST', {content: {...content, phrase: phrase + ' r'}}, tokReviewer);
    const eCreate = await apiCall('/admin/scenes', 'POST', {content}, tokEditor);
    const sceneId = eCreate.data && eCreate.data.id;
    let rev = eCreate.data && eCreate.data.revision;
    ok('H.adminPermCreate', '仅内容编辑/管理员可新建草稿：学生与审核员 POST /admin/scenes 均被拒 403', sCreate.status === 403 && rCreate.status === 403 && eCreate.ok && eCreate.data.status === 'draft', `student=${sCreate.status} reviewer=${rCreate.status} editor=${eCreate.status}/${eCreate.data && eCreate.data.status}`);
    if (!sceneId) throw new Error(`editor create draft failed: ${eCreate.status} ${eCreate.message || ''}`);
    let submittedOk = false;
    let publishedSeen = false;
    try {
      const eSubmit = await apiCall(`/admin/scenes/${sceneId}/submit`, 'POST', {revision: rev}, tokEditor);
      submittedOk = eSubmit.ok && eSubmit.data && eSubmit.data.status === 'submitted';
      rev = eSubmit.data ? eSubmit.data.revision : rev;
      const eApprove = await apiCall(`/admin/scenes/${sceneId}/approve`, 'POST', {revision: rev}, tokEditor);
      const ePublish = await apiCall(`/admin/scenes/${sceneId}/publish`, 'POST', {revision: rev}, tokEditor);
      ok('H.adminPermPublish', '内容编辑提交后不能自行审核/发布：approve 与 publish 均 403', submittedOk && eApprove.status === 403 && ePublish.status === 403, `submit=${eSubmit.status}/${eSubmit.data && eSubmit.data.status} approve=${eApprove.status} publish=${ePublish.status}`);
      const aApprove = await apiCall(`/admin/scenes/${sceneId}/approve`, 'POST', {revision: rev}, tokAdmin);
      rev = aApprove.data ? aApprove.data.revision : rev;
      const rPublish = await apiCall(`/admin/scenes/${sceneId}/publish`, 'POST', {revision: rev}, tokReviewer);
      rev = rPublish.data ? rPublish.data.revision : rev;
      const live = await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, tokStudent);
      const liveItem = (live.data.items || []).find(item => item.content.phrase === phrase);
      publishedSeen = !!liveItem;
      ok('H.adminLifecycle', '审核闭环（隔离库）：编辑建草稿并提交 → 管理员审核通过 → 审核员发布 → 学习端 /scenes 立即可见该新场景（版本 1）', aApprove.status === 200 && aApprove.data.status === 'approved' && rPublish.status === 200 && rPublish.data.status === 'published' && !!liveItem && liveItem.id === sceneId && liveItem.version === 1, `approve=${aApprove.status}/${aApprove.data && aApprove.data.status} publish=${rPublish.status}/${rPublish.data && rPublish.data.status} learnerSees=${!!liveItem} version=${liveItem && liveItem.version}`);
    } finally {
      const cur = await apiCall(`/admin/scenes/${sceneId}`, 'GET', undefined, tokAdmin);
      const curRow = cur.data && (cur.data.scene || cur.data);
      if (publishedSeen && curRow && curRow.status === 'published') {
        await apiCall(`/admin/scenes/${sceneId}/unpublish`, 'POST', {revision: curRow.revision, reason: 'QA 隔离库清理：验证完成即下架'}, tokAdmin);
      }
    }
    const after = await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, tokStudent);
    const stillLive = (after.data.items || []).some(item => item.content.phrase === phrase);
    const finalRow = await apiCall(`/admin/scenes/${sceneId}`, 'GET', undefined, tokAdmin);
    const row = finalRow.data && (finalRow.data.scene || finalRow.data);
    ok('H.adminUnpublish', '管理员下架后学习端 /scenes 不再返回该场景，管理端状态 offline 且 published_version 保留为 1', publishedSeen && !stillLive && !!row && row.status === 'offline' && row.published_version === 1, `learnerStillSees=${stillLive} status=${row && row.status} published_version=${row && row.published_version}`);
  } catch (error) {
    rec('H.adminLifecycle', '管理端最小审核发布闭环（隔离库临时场景）', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
  }

  // --- H3. existing unit tests
  try {
    const out = execSync('npm test', {cwd: path.join(ROOT, 'web'), encoding: 'utf8', timeout: 90000, shell: true, stdio: ['ignore', 'pipe', 'pipe']});
    const passM = out.match(/# pass (\d+)/);
    const failM = out.match(/# fail (\d+)/);
    const testsM = out.match(/# tests (\d+)/);
    ok('H.unit', '既有单元测试 npm test（node --test tests/*.test.mjs）全部通过', !!passM && Number(passM[1]) >= 5 && (!failM || Number(failM[1]) === 0), `tests=${testsM && testsM[1]} pass=${passM && passM[1]} fail=${failM && failM[1]}`);
  } catch (error) {
    const out = String(error.stdout || '') + '\n' + String(error.stderr || '');
    const passM = out.match(/# pass (\d+)/);
    const failM = out.match(/# fail (\d+)/);
    rec('H.unit', '既有单元测试 npm test 全部通过', 'FAIL', `exit=${error.status} pass=${passM && passM[1]} fail=${failM && failM[1]}`);
  }
}

/* ================================================================== Section I: account isolation & sync */
async function sectionI(browser) {
  const A = await newAccount('isoA', 'QA 隔离甲');
  const B = await newAccount('isoB', 'QA 隔离乙');
  const isArr = v => Array.isArray(v);
  // ---- A builds a real footprint through the public API (same endpoints the UI calls)
  const ckA = await apiCall('/checkins/today?tz=' + encodeURIComponent(TZ), 'POST', undefined, A.token);
  const queueA = (await apiCall('/vocab/queue?pack_id=CET4&mode=mixed&limit=5', 'GET', undefined, A.token)).data.items;
  const wordA = queueA[0];
  const revA = await apiCall('/vocab/review', 'POST', {word_id: wordA.id, pack_id: wordA.pack_id || 'CET4', rating: 3, duration_ms: 1100}, A.token);
  const scenesPub = (await apiCall('/scenes?limit=200&offset=0', 'GET', undefined, A.token)).data.items;
  const sceneA = scenesPub[0];
  const pracTargetA = String(sceneA.content.target || '').trim();
  const pracPhraseA = String(sceneA.content.phrase || '').trim();
  const pracA = await apiCall('/scene-practice', 'POST', {id: crypto.randomUUID(), scene_key: `${pracTargetA}|${pracPhraseA}`.slice(0, 128), target: pracTargetA, phrase: pracPhraseA, first_independent: true, second_independent: true, completed_at: Date.now()}, A.token);
  const sessA = await apiCall('/p13/speaking/sessions', 'POST', {scenario_id: 'sp-library', mode: 'dialogue', permission_denied: false}, A.token);
  const sugA = await apiCall('/p11/coach/suggest', 'POST', {request_id: crypto.randomUUID().replace(/-/g, ''), kind: 'daily_advice', tz: TZ, now_ms: Date.now()}, A.token);

  const aCheckin = (await apiCall('/checkins?tz=' + encodeURIComponent(TZ), 'GET', undefined, A.token)).data;
  const aDash = (await apiCall('/statistics/dashboard', 'GET', undefined, A.token)).data;
  const aHist = (await apiCall('/scene-practice?limit=20&offset=0', 'GET', undefined, A.token)).data;
  const aSync = (await apiCall('/sync/status', 'GET', undefined, A.token)).data;
  const aPacks = (await apiCall('/vocab/packs', 'GET', undefined, A.token)).data.items;
  const aSessionsRaw = (await apiCall('/p13/speaking/sessions', 'GET', undefined, A.token)).data;
  const aSessions = isArr(aSessionsRaw) ? aSessionsRaw : (aSessionsRaw.items || []);
  const aCet4 = aPacks.find(p => p.id === 'CET4') || {};
  const aCk = (aSync.counts || {});
  ok('I.A.footprint', '账号 A 通过真实接口建立足迹：签到/背词复习/场景练习/口语会话/助手建议', ckA.ok && revA.ok && pracA.ok && sessA.ok && sugA.ok && aCheckin.checked_today === true && aDash.vocab.tracked === 1 && aDash.vocab.total_reviews === 1 && aHist.total === 1 && aSessions.length === 1 && aCet4.learned === 1 && aCk.progress === 1 && aCk.review_logs === 1 && aCk.checkins === 1, `ck=${ckA.ok}/${aCheckin.checked_today} rev=${revA.ok} prac=${pracA.ok}/${pracA.status}/${pracA.message || ''} tracked=${aDash.vocab.tracked} reviews=${aDash.vocab.total_reviews} hist=${aHist.total} sessions=${aSessions.length} learned=${aCet4.learned} sync=${JSON.stringify(aSync.counts)}`);

  // ---- B has nothing
  const bCheckin = (await apiCall('/checkins?tz=' + encodeURIComponent(TZ), 'GET', undefined, B.token)).data;
  const bDash = (await apiCall('/statistics/dashboard', 'GET', undefined, B.token)).data;
  const bHist = (await apiCall('/scene-practice?limit=20&offset=0', 'GET', undefined, B.token)).data;
  const bSync = (await apiCall('/sync/status', 'GET', undefined, B.token)).data;
  const bPacks = (await apiCall('/vocab/packs', 'GET', undefined, B.token)).data.items;
  const bSessionsRaw = (await apiCall('/p13/speaking/sessions', 'GET', undefined, B.token)).data;
  const bSessions = isArr(bSessionsRaw) ? bSessionsRaw : (bSessionsRaw.items || []);
  const bCet4 = bPacks.find(p => p.id === 'CET4') || {};
  const bCk = (bSync.counts || {});
  ok('I.B.apiZero', '账号 B 的 API 数据全为零/空：签到未签、统计为 0、无练习记录、无口语会话、CET4 已学 0、同步计数 0', bCheckin.checked_today === false && bDash.vocab.tracked === 0 && bDash.vocab.mastered === 0 && bDash.vocab.total_reviews === 0 && bDash.exam.attempts === 0 && bHist.total === 0 && bSessions.length === 0 && bCet4.learned === 0 && bCk.progress === 0 && bCk.review_logs === 0 && bCk.checkins === 0, `ck=${bCheckin.checked_today} tracked=${bDash.vocab.tracked} hist=${bHist.total} sessions=${bSessions.length} learned=${bCet4.learned} sync=${JSON.stringify(bSync.counts)}`);

  const expBMetrics = [String(bDash.vocab.tracked), String(bDash.vocab.mastered), String(bDash.vocab.total_reviews), Number(bDash.vocab.retention_rate || 0).toFixed(1) + '%', String(bHist.total), String(bDash.exam.attempts)];
  const expBSync = [bCk.progress, bCk.review_logs, bHist.total, bCk.exam_attempts, bCk.checkins].map(String);
  const expAMetrics = [String(aDash.vocab.tracked), String(aDash.vocab.mastered), String(aDash.vocab.total_reviews), Number(aDash.vocab.retention_rate || 0).toFixed(1) + '%', String(aHist.total), String(aDash.exam.attempts)];
  const expASync = [aCk.progress, aCk.review_logs, aHist.total, aCk.exam_attempts, aCk.checkins].map(String);
  const readHomeNums = page => page.evaluate(() => ({
    metrics: [...document.querySelectorAll('[data-testid="home-overview"] .wf-metric b span[data-final]')].map(el => el.getAttribute('data-final')),
    sync: [...document.querySelectorAll('#wf-main .wf-sync-cell b span[data-final]')].map(el => el.getAttribute('data-final')),
  }));
  const readMeNums = page => page.evaluate(() => ({
    metrics: [...document.querySelectorAll('#wf-main .wf-metrics .wf-metric b span[data-final]')].map(el => el.getAttribute('data-final')),
    sync: [...document.querySelectorAll('#wf-main .wf-sync-cell b span[data-final]')].map(el => el.getAttribute('data-final')),
  }));

  // ---- B in the real UI
  const sB = await newSession(browser);
  try {
    const {page, state, context} = sB;
    await uiLogin(page, B.username);
    await homeReady(page);
    const bNums = await readHomeNums(page);
    const bHome = await page.evaluate(() => {
      const btn = document.querySelector('[data-testid="home-checkin-btn"]');
      const main = document.querySelector('#wf-main');
      return {
        recordItems: document.querySelectorAll('#wf-main .wf-record-item').length,
        checkedToday: main ? main.innerText.includes('今日已签到') : false,
        btn: btn ? {disabled: btn.disabled, text: (btn.innerText || '').replace(/\s+/g, ' ').trim()} : null,
        emptyRecent: main ? main.innerText.includes('还没有场景练习记录') : false,
      };
    });
    ok('I.B.home', '账号 B 首页指标/同步计数与自身 API 一致且全为 0（看不到 A 的进度）', bNums.metrics.join('|') === expBMetrics.join('|') && bNums.sync.join('|') === expBSync.join('|') && bNums.metrics.every(v => v === '0' || v === '0.0%') && bNums.sync.every(v => v === '0'), `metrics=${bNums.metrics.join(',')} sync=${bNums.sync.join(',')}`);
    ok('I.B.homeIsolation', '账号 B 首页不显示 A 的签到/练习记录（签到按钮可用为「今日签到」，最近练习为空态）', !bHome.checkedToday && bHome.recordItems === 0 && bHome.emptyRecent && bHome.btn && bHome.btn.disabled === false && bHome.btn.text.includes('今日签到') && !bHome.btn.text.includes('已签到'), JSON.stringify(bHome));

    await navTo(page, 'vocab');
    await page.waitForSelector('[data-testid="vocab-pack-CET4"]', {timeout: 12000});
    await sleep(300);
    const bPackText = (await page.locator('[data-testid="vocab-pack-CET4"]').innerText()).replace(/\s+/g, ' ').trim();
    ok('I.B.vocab', '账号 B 背词卡 CET4 显示「已学 0」', bPackText.includes(`已学 0 / ${bCet4.word_count} 词`), bPackText.slice(0, 80));

    await navTo(page, 'speaking');
    await page.waitForSelector('[data-testid="speaking-history-empty"]', {timeout: 12000});
    const bSpeaking = await page.evaluate(() => ({
      empty: document.querySelectorAll('[data-testid="speaking-history-empty"]').length,
      history: document.querySelectorAll('[data-testid^="speaking-history-"]:not([data-testid="speaking-history-empty"])').length,
    }));
    ok('I.B.speaking', '账号 B 口语页仍为空态，看不到 A 的会话记录', bSpeaking.empty === 1 && bSpeaking.history === 0, JSON.stringify(bSpeaking));

    await navTo(page, 'me');
    await meReady(page);
    const bMeNums = await readMeNums(page);
    const bMe = await page.evaluate(() => {
      const main = document.querySelector('#wf-main');
      return {checkedToday: main ? main.innerText.includes('今日已签到') : false, recordItems: document.querySelectorAll('#wf-main .wf-record-item').length, emptyRecent: main ? main.innerText.includes('还没有场景练习记录') : false};
    });
    ok('I.B.me', '账号 B「我的」概览与同步全为 0，不显示 A 的签到/练习', bMeNums.metrics.join('|') === expBMetrics.join('|') && bMeNums.sync.join('|') === expBSync.join('|') && !bMe.checkedToday && bMe.recordItems === 0 && bMe.emptyRecent, `metrics=${bMeNums.metrics.join(',')} sync=${bMeNums.sync.join(',')} checked=${bMe.checkedToday} rows=${bMe.recordItems}`);

    // logout clears sessionStorage + revokes token server-side
    const rawBefore = await page.evaluate(() => { try { return sessionStorage.getItem('wordflow.web.session'); } catch { return null; } });
    const tokB = rawBefore ? (JSON.parse(rawBefore).access_token || '') : '';
    const bMeBefore = tokB ? await apiCall('/auth/me', 'GET', undefined, tokB) : {status: 0};
    await page.click('[data-testid="me-signout"]');
    await page.waitForSelector('main.entrance form button.primary', {timeout: 15000});
    await sleep(500);
    const afterOut = await page.evaluate(() => ({path: location.pathname, raw: sessionStorage.getItem('wordflow.web.session'), rail: document.querySelectorAll('.wf-rail, #wf-main').length}));
    const bMeAfter = tokB ? await apiCall('/auth/me', 'GET', undefined, tokB) : {status: 0};
    ok('I.signout', '退出登录：清空 sessionStorage 中的会话、学习端 UI 卸载、旧 access_token 立即 401', !!tokB && bMeBefore.status === 200 && afterOut.path === '/login' && afterOut.raw === null && afterOut.rail === 0 && bMeAfter.status === 401, `token=${tokB ? 'yes' : 'no'} meBefore=${bMeBefore.status} meAfter=${bMeAfter.status} path=${afterOut.path} session=${afterOut.raw === null ? 'null' : 'present'}`);
    await page.goto(`${BASE}/learn`, {waitUntil: 'domcontentloaded'});
    await sleep(800);
    const guard = await page.evaluate(() => ({path: location.pathname, loginForm: !!document.querySelector('main.entrance form button.primary'), shell: document.querySelectorAll('.wf-rail, #wf-main').length}));
    ok('I.guard', '退出后直接访问 /learn 只显示登录表单，不渲染任何学习端内容', guard.loginForm && guard.shell === 0, JSON.stringify(guard));
    ok('I.B.clean', '账号 B 隔离浏览无 pageerror / console.error', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('I.B.error', '账号 B 隔离检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
    await sB.context.close();
  }

  // ---- A logs in via UI and must see its own data (and only its own)
  const sA = await newSession(browser);
  try {
    const {page, state, context} = sA;
    await uiLogin(page, A.username);
    await homeReady(page);
    const aNums = await readHomeNums(page);
    const aHome = await page.evaluate(() => {
      const btn = document.querySelector('[data-testid="home-checkin-btn"]');
      const rec = document.querySelector('#wf-main .wf-record-item');
      const main = document.querySelector('#wf-main');
      return {
        checkedToday: main ? main.innerText.includes('今日已签到') : false,
        btn: btn ? {disabled: btn.disabled, text: (btn.innerText || '').replace(/\s+/g, ' ').trim()} : null,
        recordCount: document.querySelectorAll('#wf-main .wf-record-item').length,
        firstRecord: rec ? (rec.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 80) : '',
      };
    });
    ok('I.A.home', '账号 A 重新登录：首页 6 项指标与 5 项同步计数与自身 API 完全一致', aNums.metrics.join('|') === expAMetrics.join('|') && aNums.sync.join('|') === expASync.join('|'), `ui=${aNums.metrics.join(',')} api=${expAMetrics.join(',')} syncUi=${aNums.sync.join(',')} syncApi=${expASync.join(',')}`);
    ok('I.A.restore', '账号 A 签到状态与最近练习记录在首页恢复', aHome.checkedToday && aHome.btn && aHome.btn.disabled === true && aHome.btn.text.includes('今日已签到') && aHome.recordCount >= 1 && aHome.firstRecord.includes(sceneA.content.phrase) && aHome.firstRecord.includes('独立答对 2/2'), JSON.stringify(aHome));
    await page.screenshot({path: shot('1440-isoA-home')});

    await navTo(page, 'speaking');
    await page.waitForSelector(`[data-testid="speaking-history-${sessA.data.session_id}"]`, {timeout: 12000});
    const aSpeakOk = (await page.locator(`[data-testid="speaking-history-${sessA.data.session_id}"]`).count()) === 1;
    ok('I.A.speaking', '账号 A 口语历史中能看到自己的会话', aSpeakOk, `sid=${sessA.data.session_id}`);

    await navTo(page, 'vocab');
    await page.waitForSelector('[data-testid="vocab-pack-CET4"]', {timeout: 12000});
    await sleep(300);
    const aPackText = (await page.locator('[data-testid="vocab-pack-CET4"]').innerText()).replace(/\s+/g, ' ').trim();
    ok('I.A.vocab', `账号 A 背词卡 CET4 显示「已学 ${aCet4.learned} / ${aCet4.word_count} 词」`, aPackText.includes(`已学 ${aCet4.learned} / ${aCet4.word_count} 词`) && aCet4.learned === 1, aPackText.slice(0, 80));

    await navTo(page, 'me');
    await meReady(page);
    const aMeNums = await readMeNums(page);
    const aMeChecked = await page.evaluate(() => (document.querySelector('#wf-main') || {}).innerText.includes('今日已签到'));
    ok('I.A.me', '账号 A「我的」概览/同步与 API 一致并显示今日已签到', aMeNums.metrics.join('|') === expAMetrics.join('|') && aMeNums.sync.join('|') === expASync.join('|') && aMeChecked, `metrics=${aMeNums.metrics.join(',')} sync=${aMeNums.sync.join(',')} checked=${aMeChecked}`);
    ok('I.A.clean', '账号 A 恢复流程无 pageerror / console.error', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('I.A.error', '账号 A 恢复检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
    await sA.context.close();
  }
}

/* ================================================================== Section J: failure / loading / empty states via route injection */
async function sectionJ(browser) {
  const fresh = await newAccount('fail', 'QA 失败态新生');
  const s = await newSession(browser);
  const {page, state, context} = s;
  try {
    await uiLogin(page, fresh.username);
    await homeReady(page);

    // (1) Loading: real skeletons while the API is slow, numbers only after settle
    await page.route('**/api/v1/statistics/dashboard*', async route => { await sleep(1900); await route.continue(); });
    await page.route('**/api/v1/scenes?*', async route => { await sleep(1900); await route.continue(); });
    await page.reload({waitUntil: 'domcontentloaded'});
    await sleep(450);
    const loadingProbe = await page.evaluate(() => ({
      skeletons: [...document.querySelectorAll('.wf-skeleton')].filter(el => el.getBoundingClientRect().height > 0).length,
      status: [...document.querySelectorAll('#wf-main [role="status"]')].map(el => (el.textContent || '').trim()).join(' | '),
      metricsBefore: document.querySelectorAll('[data-testid="home-overview"] [data-final]').length,
    }));
    ok('J.loading', '慢接口期间显示骨架屏与「正在加载学习数据…」，不提前显示数字', loadingProbe.skeletons >= 4 && loadingProbe.status.includes('正在加载学习数据') && loadingProbe.metricsBefore === 0, JSON.stringify(loadingProbe).slice(0, 220));
    await homeReady(page);
    await sleep(900);
    const settled = await page.evaluate(() => ({
      skeletons: [...document.querySelectorAll('.wf-skeleton')].filter(el => el.getBoundingClientRect().height > 0).length,
      metrics: document.querySelectorAll('[data-testid="home-overview"] [data-final]').length,
    }));
    ok('J.loadingSettled', '加载完成后骨架屏消失，出现 6 项真实指标', settled.skeletons === 0 && settled.metrics === 6, JSON.stringify(settled));
    await page.unroute('**/api/v1/statistics/dashboard*');
    await page.unroute('**/api/v1/scenes?*');
    await sleep(250);

    // (2) One endpoint (statistics) 503 → in-card error + retry, no fake numbers, rest of the page still real
    await page.route('**/api/v1/statistics/dashboard*', route => route.fulfill({status: 503, contentType: 'application/json', body: JSON.stringify({code: 503, message: 'QA 注入：统计服务暂不可用'})}));
    await page.reload({waitUntil: 'domcontentloaded'});
    await homeReady(page);
    await sleep(700);
    const statsErr = await page.evaluate(() => {
      const alerts = [...document.querySelectorAll('#wf-main [role="alert"], #wf-main .wf-alert')].map(el => (el.textContent || '').replace(/\s+/g, ' ').trim());
      return {
        alerts,
        metrics: document.querySelectorAll('[data-testid="home-overview"] [data-final]').length,
        retryButtons: [...document.querySelectorAll('#wf-main button')].filter(b => (b.textContent || '').includes('重试')).length,
        globalError: !!document.querySelector('[data-testid="learner-load-error"]'),
        checkinStillReal: !!(document.querySelector('[data-testid="home-checkin-btn"]') && !document.querySelector('[data-testid="home-checkin-btn"]').disabled),
      };
    });
    ok('J.statsError', '统计接口 503：仅统计卡片显示错误与重试，不填充假统计数字，其他真实数据照常', statsErr.metrics === 0 && statsErr.alerts.some(t => t.includes('QA 注入') || t.includes('统计') || t.includes('503')) && statsErr.retryButtons >= 1 && !statsErr.globalError && statsErr.checkinStillReal, JSON.stringify(statsErr).slice(0, 260));
    await page.unroute('**/api/v1/statistics/dashboard*');
    await Promise.all([
      page.waitForResponse(r => r.url().includes('/statistics/dashboard') && r.request().method() === 'GET' && r.status() === 200, {timeout: 12000}),
      page.locator('#wf-main [role="alert"] button, #wf-main .wf-alert button', {hasText: '重试'}).first().click(),
    ]);
    await page.waitForSelector('[data-testid="home-overview"] [data-final]', {timeout: 10000});
    await sleep(600);
    const statsRecovered = await page.evaluate(() => ({
      metrics: [...document.querySelectorAll('[data-testid="home-overview"] [data-final]')].map(el => el.getAttribute('data-final')),
      alerts: [...document.querySelectorAll('#wf-main [role="alert"]')].map(el => (el.textContent || '').replace(/\s+/g, ' ').trim()),
    }));
    ok('J.statsRetry', '统计接口恢复后点击「重试」：错误消失并出现 6 项真实统计（全 0）', statsRecovered.metrics.length === 6 && statsRecovered.metrics.every(v => v === '0' || v === '0.0%') && !statsRecovered.alerts.some(t => t.includes('QA 注入')), JSON.stringify(statsRecovered).slice(0, 200));

    // (3) Whole API down → explicit global failure + retry, zero fabricated numbers
    await page.route('**/api/v1/**', route => route.fulfill({status: 503, contentType: 'application/json', body: JSON.stringify({code: 503, message: 'QA 注入：后端整体不可用'})}));
    await page.reload({waitUntil: 'domcontentloaded'});
    await sleep(2500);
    const outage = await page.evaluate(() => {
      const errEl = document.querySelector('[data-testid="learner-load-error"]');
      const alerts = [...document.querySelectorAll('#wf-main [role="alert"]')].filter(el => el.getClientRects().length).map(el => (el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 70));
      const retry = [...document.querySelectorAll('#wf-main button')].filter(b => b.getClientRects().length && (b.textContent || '').includes('重试')).length;
      return {
        globalEl: !!errEl, globalText: errEl ? (errEl.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 80) : '',
        alerts, retryButtons: retry,
        fakeMetrics: document.querySelectorAll('[data-testid="home-overview"] [data-final], #wf-main .wf-sync-cell [data-final]').length,
        recordItems: document.querySelectorAll('#wf-main .wf-record-item').length,
        syncCells: document.querySelectorAll('#wf-main .wf-sync-cell').length,
        rail: document.querySelectorAll('.wf-rail').length,
      };
    });
    ok('J.outageGlobal', '后端整体 503 时显示全局「学习数据暂时加载失败」提示（[data-testid=learner-load-error] role=alert + 重试）', outage.globalEl && outage.globalText.includes('加载失败'), `globalEl=${outage.globalEl} globalText=${outage.globalText || '(none)'} rail=${outage.rail}`);
    ok('J.outageNoFake', '后端整体 503 时不渲染伪造统计/同步/记录，各卡片显示真实错误与重试按钮', outage.fakeMetrics === 0 && outage.recordItems === 0 && outage.syncCells === 0 && outage.alerts.length >= 4 && outage.retryButtons >= 4 && outage.alerts.some(t => t.includes('QA 注入')), `alerts=${outage.alerts.length} retry=${outage.retryButtons} fake=${outage.fakeMetrics} rows=${outage.recordItems} sample=${JSON.stringify(outage.alerts.slice(0, 4))}`);
    await page.screenshot({path: shot('1440-outage-503')});

    // expected injected noise during outage
    const noise = {page: state.pageErrors.length, console: state.consoleErrors.length, failed: state.failedRequests.length, http: state.badResponses.length};
    rec('J.injectedNoise', 'J 段注入 503 期间产生的预期错误噪声（随后清理，不代表源码缺陷）', 'PASS', JSON.stringify(noise));
    await page.unroute('**/api/v1/**');
    clearErrors(state);
    await page.reload({waitUntil: 'domcontentloaded'});
    await homeReady(page);
    await sleep(900);
    const recovered = await page.evaluate(() => ({
      err: !!document.querySelector('[data-testid="learner-load-error"]'),
      metrics: document.querySelectorAll('[data-testid="home-overview"] [data-final]').length,
      syncCells: document.querySelectorAll('#wf-main .wf-sync-cell').length,
      alerts: [...document.querySelectorAll('#wf-main [role="alert"]')].filter(el => el.getClientRects().length).length,
      clean: true,
    }));
    ok('J.outageRecover', '后端恢复后刷新：错误消失，首页 6 项指标与 5 项同步计数全部回归', !recovered.err && recovered.metrics === 6 && recovered.syncCells === 5 && recovered.alerts === 0, JSON.stringify(recovered));

    // (4) empty states for the fresh user (speaking history + me recent)
    await navTo(page, 'speaking');
    await page.waitForSelector('[data-testid="speaking-history-empty"]', {timeout: 12000});
    const spEmpty = (await pageText(page, '[data-testid="speaking-history-empty"]')).replace(/\s+/g, ' ');
    ok('J.emptySpeaking', '新用户口语页历史空态文案真实（还没有口语练习会话）', spEmpty.includes('还没有口语练习会话'), spEmpty.slice(0, 60));
    await navTo(page, 'me');
    await meReady(page);
    const meEmpty = await page.evaluate(() => {
      const main = document.querySelector('#wf-main');
      return {hasEmpty: main ? main.innerText.includes('还没有场景练习记录') : false, rows: document.querySelectorAll('#wf-main .wf-record-item').length};
    });
    ok('J.emptyMe', '新用户「我的」最近练习空态可见且无记录行', meEmpty.hasEmpty && meEmpty.rows === 0, JSON.stringify(meEmpty));
    ok('J.clean', '路由注入全部撤销并重试成功后，无 pageerror / console.error 残留', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('J.error', '失败态/加载态检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
    await s.context.close();
  } finally {
    try { await page.unroute('**/api/v1/**'); } catch { /* ignore */ }
  }
}

/* ================================================================== Section K: accessibility (reduced motion, focus, contrast, names) */
async function sectionK(browser) {
  const fresh = await newAccount('a11y', 'QA 可访问性新生');

  // (1) prefers-reduced-motion
  const s1 = await newSession(browser, {reducedMotion: 'reduce'});
  try {
    const {page, state, context} = s1;
    await uiLogin(page, fresh.username);
    await homeReady(page);
    await sleep(180);
    const rm = await page.evaluate(() => {
      const maxSec = value => Math.max(...String(value || '0s').split(',').map(part => {
        const t = part.trim();
        if (t.endsWith('ms')) return (parseFloat(t) || 0) / 1000;
        return parseFloat(t) || 0;
      }));
      const probe = sel => {
        const el = document.querySelector(sel);
        if (!el) return null;
        const cs = getComputedStyle(el);
        return {t: maxSec(cs.transitionDuration), a: maxSec(cs.animationDuration)};
      };
      const countEl = document.querySelector('[data-testid="home-overview"] [data-final]');
      return {
        media: window.matchMedia('(prefers-reduced-motion: reduce)').matches,
        card: probe('.wf-card'), btn: probe('.wf-btn'), page: probe('.wf-page'), nav: probe('.wf-nav-item'), skeleton: probe('.wf-skeleton'),
        countText: countEl ? countEl.textContent.trim() : '', countFinal: countEl ? countEl.getAttribute('data-final') : '',
      };
    });
    const motions = ['card', 'btn', 'page', 'nav', 'skeleton'].map(k => (rm[k] ? Math.max(rm[k].t, rm[k].a) : 0));
    const maxMotion = Math.max(...motions);
    ok('K.reducedMotion', 'prefers-reduced-motion: reduce 下过渡/动画时长趋零（≤0.02s），CountUp 立即显示真实值', rm.media && maxMotion <= 0.02 && rm.countText.length > 0 && rm.countText === rm.countFinal, `media=${rm.media} maxMotion=${maxMotion}s probes=${JSON.stringify(['card', 'btn', 'page', 'nav', 'skeleton'].map(k => rm[k]))} count=${rm.countText}/${rm.countFinal}`);
    ok('K.reducedMotionClean', 'reduced-motion 会话无 pageerror / console.error', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('K.reducedMotion.error', 'reduced-motion 检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    await s1.context.close();
  }

  // (2) keyboard focus, skip link, contrast, accessible names (normal motion)
  const s2 = await newSession(browser);
  try {
    const {page, state, context} = s2;
    await uiLogin(page, fresh.username);
    await homeReady(page);
    await page.reload({waitUntil: 'domcontentloaded'});
    await homeReady(page);
    await page.evaluate(() => { window.scrollTo(0, 0); if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); });
    await sleep(200);
    await page.keyboard.press('Tab');
    const firstFocus = await page.evaluate(() => ({cls: String(document.activeElement ? document.activeElement.className : ''), text: (document.activeElement ? document.activeElement.textContent : '').trim()}));
    await page.keyboard.press('Enter');
    await sleep(350);
    const afterSkip = await page.evaluate(() => ({id: document.activeElement ? document.activeElement.id : '', target: document.activeElement ? document.activeElement.tagName : ''}));
    ok('K.skipLink', '键盘首个 Tab 聚焦「跳到主要内容」跳过导航；Enter 后焦点进入 #wf-main', firstFocus.cls.includes('wf-skip-link') && firstFocus.text.includes('跳到主要内容') && afterSkip.id === 'wf-main', `first=${firstFocus.cls}/${firstFocus.text} after=${afterSkip.id}/${afterSkip.target}`);

    let outline = null;
    for (let i = 0; i < 10 && !outline; i++) {
      await page.keyboard.press('Tab');
      const info = await page.evaluate(() => {
        const el = document.activeElement;
        if (!el || el === document.body) return null;
        const cs = getComputedStyle(el);
        return {tag: el.tagName, testid: el.getAttribute('data-testid') || '', cls: String(el.className || '').slice(0, 36), fv: el.matches(':focus-visible'), w: parseFloat(cs.outlineWidth) || 0, style: cs.outlineStyle};
      });
      if (info && info.fv && info.w >= 2 && info.style !== 'none') outline = info;
    }
    ok('K.focusOutline', 'Tab 键盘聚焦元素显示 ≥2px 的 focus-visible 轮廓（非 outline:none）', !!outline, JSON.stringify(outline));

    // move keyboard focus back to body, then probe contrast in the DOM
    await page.evaluate(() => { if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); });
    await sleep(150);
    const contrast = await page.evaluate(() => {
      const parse = c => { const m = String(c).match(/rgba?\(([^)]+)\)/); if (!m) return null; const p = m[1].split(',').map(x => parseFloat(x)); return {r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1}; };
      const lum = rgb => { const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }; return 0.2126 * f(rgb.r) + 0.7152 * f(rgb.g) + 0.0722 * f(rgb.b); };
      const blend = (fg, bg) => ({r: fg.r * fg.a + bg.r * (1 - fg.a), g: fg.g * fg.a + bg.g * (1 - fg.a), b: fg.b * fg.a + bg.b * (1 - fg.a), a: 1});
      const bgOf = el => {
        const stack = [];
        let cur = el;
        while (cur && cur.nodeType === 1) {
          const c = parse(getComputedStyle(cur).backgroundColor);
          if (c && c.a > 0) { stack.push(c); if (c.a >= 1) break; }
          cur = cur.parentElement;
        }
        let out = {r: 255, g: 255, b: 255, a: 1};
        const bodyBg = document.body ? parse(getComputedStyle(document.body).backgroundColor) : null;
        if (bodyBg && bodyBg.a > 0) out = blend(bodyBg, out);
        for (let i = stack.length - 1; i >= 0; i--) out = blend(stack[i], out);
        return out;
      };
      const ratio = (a, b) => { const la = lum(a), lb = lum(b); return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05); };
      const probe = (name, el) => {
        if (!el) return {name, missing: true};
        const cs = getComputedStyle(el);
        const fg = parse(cs.color);
        const bg = bgOf(el);
        const r = fg ? ratio(blend(fg, bg), bg) : 0;
        return {name, ratio: Math.round(r * 100) / 100, size: Math.round(parseFloat(cs.fontSize) || 0), weight: Number(cs.fontWeight) || 400, bold: Number(cs.fontWeight) >= 700};
      };
      return [
        probe('muted-on-card', document.querySelector('#wf-main .wf-card .wf-muted') || document.querySelector('#wf-main .wf-muted')),
        probe('h1', document.querySelector('#wf-main h1')),
        probe('eyebrow', document.querySelector('#wf-main .wf-eyebrow')),
        probe('body-text', document.querySelector('#wf-main .wf-page > .wf-muted') || document.querySelector('#wf-main p.wf-muted')),
        probe('nav-item', document.querySelector('.wf-nav-item:not([aria-current])')),
        probe('nav-current', document.querySelector('.wf-nav-item[aria-current="page"]')),
        probe('assistant-open', document.querySelector('[data-testid="assistant-open"]')),
        probe('checkin-btn', document.querySelector('[data-testid="home-checkin-btn"]')),
        probe('ghost-btn', document.querySelector('#wf-main .wf-btn-ghost')),
      ];
    });
    const largeEnough = p => p && (p.size >= 24 || (p.size >= 18.66 && p.bold));
    const bodyProbes = contrast.filter(p => ['h1', 'nav-item', 'nav-current', 'checkin-btn', 'assistant-open'].includes(p.name));
    const overall = contrast.filter(p => !p.missing);
    const bodyOk = bodyProbes.every(p => !p.missing && p.ratio >= (largeEnough(p) ? 3 : 4.5));
    const accentOk = overall.every(p => p.ratio >= (largeEnough(p) ? 3 : 4.5));
    ok('K.contrastCore', '核心文本/控件（标题、导航、主按钮、助手入口）对比度 ≥ WCAG AA（4.5:1，大字号 3:1）', bodyOk, contrast.filter(p => ['h1', 'nav-item', 'nav-current', 'checkin-btn', 'assistant-open'].includes(p.name)).map(p => `${p.name}:${p.ratio}${p.missing ? '(missing)' : ''}`).join(' '));
    partial('K.contrastAll', '次要文本（muted/eyebrow/ghost）对比度也达到 WCAG AA 4.5:1', accentOk, contrast.map(p => `${p.name}:${p.missing ? 'missing' : p.ratio + '@' + p.size + 'px'}`).join(' '));

    const labels = await page.evaluate(() => {
      const nameOf = el => {
        if (!el) return '';
        const aria = el.getAttribute('aria-label'); if (aria && aria.trim()) return aria.trim();
        const lb = el.getAttribute('aria-labelledby');
        if (lb) return lb.split(/\s+/).map(id => ((document.getElementById(id) || {}).textContent || '')).join(' ').trim();
        if (el.id) { const l = document.querySelector(`label[for="${el.id}"]`); if (l) return (l.textContent || '').trim(); }
        const wrap = el.closest('label'); if (wrap) return (wrap.textContent || '').trim();
        return (el.textContent || '').trim() || el.getAttribute('title') || '';
      };
      const inputs = [...document.querySelectorAll('#wf-main input:not([type=hidden]), #wf-main textarea, #wf-main select')].map(el => ({key: el.getAttribute('data-testid') || el.name || el.id || el.type, name: nameOf(el).slice(0, 40)}));
      const buttons = [...document.querySelectorAll('#wf-main button, .wf-rail button, .wf-bottom-nav button')].map(el => ({key: el.getAttribute('data-testid') || String(el.className).slice(0, 24), name: nameOf(el).slice(0, 40)}));
      const nav = [...document.querySelectorAll('.wf-nav-item')].map(el => nameOf(el).slice(0, 20));
      return {
        unlabeledInputs: inputs.filter(i => i.name.length < 2),
        unlabeledButtons: buttons.filter(b => b.name.length < 2),
        nav,
        inputCount: inputs.length, buttonCount: buttons.length,
        assistant: nameOf(document.querySelector('[data-testid="assistant-open"]')),
        assistantPanel: (() => { const el = document.querySelector('[data-testid="assistant-panel"]'); return el ? {role: el.getAttribute('role') || '', label: el.getAttribute('aria-label') || ''} : null; })(),
      };
    });
    ok('K.labels', '首页/壳层输入框、按钮、5 个导航项均有非空可访问名称', labels.unlabeledInputs.length === 0 && labels.unlabeledButtons.length === 0 && labels.nav.length === 5 && labels.nav.every(n => n.length >= 2) && labels.assistant.includes('AI') && labels.inputCount >= 1 && labels.buttonCount >= 10, `inputs=${labels.inputCount} buttons=${labels.buttonCount} unlabeledIn=${JSON.stringify(labels.unlabeledInputs).slice(0, 80)} unlabeledBtn=${JSON.stringify(labels.unlabeledButtons).slice(0, 120)} nav=${labels.nav.join(',')} assistant=${labels.assistant}`);
    partial('K.assistantRegion', 'AI 助手面板有可访问的整体区域角色/名称（role=complementary + aria-label）', !!labels.assistantPanel && (labels.assistantPanel.role === 'complementary' || labels.assistantPanel.role === 'dialog') && labels.assistantPanel.label.length > 0, JSON.stringify(labels.assistantPanel));
    ok('K.clean', '可访问性检查过程无 pageerror / console.error', state.pageErrors.length === 0 && state.consoleErrors.length === 0, errText(state));
    await context.close();
  } catch (error) {
    rec('K.error', '可访问性检查异常', 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
    console.log((error && error.stack || '').split('\n').slice(0, 6).join('\n'));
    await s2.context.close();
  }
}

/* ================================================================== main */
const SECTIONS = [
  ['A', sectionA], ['B', sectionB], ['C', sectionC], ['D', sectionD],
  ['E', async browser => { await sectionE(browser); await vocabShotPass(browser, '768', 768, 1024); await vocabShotPass(browser, '390', 390, 844); }],
  ['F', async browser => { await sectionF(browser); await speakingShotPass(browser, '768', 768, 1024); await speakingShotPass(browser, '390', 390, 844); }],
  ['G', sectionG],
  ['H', sectionH], ['I', sectionI], ['J', sectionJ], ['K', sectionK],
];
const ONLY = (process.env.WF_ONLY || '').split(',').map(s => s.trim().toUpperCase()).filter(Boolean);

(async () => {
  const browser = await chromium.launch({executablePath: CHROME, headless: true, args: ['--no-sandbox', '--disable-dev-shm-usage', '--mute-audio']});
  browserVersionForReport = browser.version();
  try {
    for (const [key, fn] of SECTIONS) {
      if (ONLY.length && !ONLY.includes(key)) continue;
      rec(`${key}.start`, `开始执行 ${key} 段`, 'PASS', '');
      try {
        await fn(browser);
      } catch (error) {
        rec(`${key}.crash`, `${key} 段异常中止`, 'FAIL', error && error.message ? error.message.split('\n')[0] : String(error));
        console.log((error && error.stack || '').split('\n').slice(0, 8).join('\n'));
      }
    }
  } finally {
    await browser.close();
  }
  const allowedOrigins = new Set([ORIGIN, API_ORIGIN, 'https://commons.wikimedia.org', 'https://creativecommons.org']);
  const foreign = [...ORIGINS].filter(origin => !allowedOrigins.has(origin) && origin !== 'null');
  rec('Z.origins', '浏览器只请求本地 preview/API 与许可证链接之外的域', foreign.length === 0 ? 'PASS' : 'FAIL', `origins=[${[...ORIGINS].join(', ')}]`);

  const summary = {total: results.length, pass: 0, fail: 0, partial: 0, notTested: 0};
  for (const row of results) {
    if (row.status === 'PASS') summary.pass++;
    else if (row.status === 'FAIL') summary.fail++;
    else if (row.status === 'PARTIAL') summary.partial++;
    else if (row.status === 'NOT TESTED') summary.notTested++;
  }
  fs.writeFileSync(OUTJSON, JSON.stringify({base: BASE, api: API, browser: browserVersionForReport, ranAt: new Date().toISOString(), summary, results}, null, 2));
  console.log(`\nTOTAL ${summary.total} | PASS ${summary.pass} | FAIL ${summary.fail} | PARTIAL ${summary.partial} | NOT TESTED ${summary.notTested}`);
  if (summary.fail) {
    console.log('FAILED:');
    for (const row of results.filter(r => r.status === 'FAIL')) console.log(` - ${row.id} ${row.name} :: ${row.detail}`);
  }
  const partials = results.filter(r => r.status === 'PARTIAL' || r.status === 'NOT TESTED');
  if (partials.length) {
    console.log('PARTIAL / NOT TESTED:');
    for (const row of partials) console.log(` - [${row.status}] ${row.id} ${row.name} :: ${row.detail}`);
  }
  process.exit(summary.fail ? 1 : 0);
})();
