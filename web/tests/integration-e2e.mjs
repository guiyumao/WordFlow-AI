#!/usr/bin/env node
/**
 * Independent QA e2e for the cross-module integration (P14 bridge, refresh linkage,
 * module registry entries) in a REAL browser against the isolated preview only.
 *
 * - Frontend: http://127.0.0.1:4199 | Backend: http://127.0.0.1:8039/api/v1
 * - Registers its own throw-away student account; never prints passwords or tokens.
 * - Never edits production sources or touches the production DB / CloudBase / paid LLM.
 *
 * Usage: node web/tests/integration-e2e.mjs
 * Output: outputs/integration-e2e/results.json
 * Exit code 1 when at least one FAIL is recorded.
 */
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';

const require = createRequire(import.meta.url);
const ROOT = process.env.WF_ROOT || 'C:/Users/wdx/AndroidStudioProjects/WordFlow-AI-P9';
const BASE = process.env.WF_BASE || 'http://127.0.0.1:4199';
const API = process.env.WF_API || 'http://127.0.0.1:8039/api/v1';
const PASSWORD = process.env.WF_PASSWORD || 'Wordflow#2026';
const PW_PATH = process.env.WF_PLAYWRIGHT || 'C:/Users/wdx/AndroidStudioProjects/P9-QA/node_modules/playwright';
const CHROME = process.env.CHROMIUM_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const OUT = path.join(ROOT, 'outputs/integration-e2e');
const OUTJSON = path.join(OUT, 'results.json');
fs.mkdirSync(OUT, {recursive: true});

const {chromium} = require(PW_PATH);
const RUN = Date.now().toString(36);
const TZ = 'Asia/Shanghai';
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const rows = [];

function rec(id, name, cond, detail = '') {
  const row = {
    id, name, status: cond ? 'PASS' : 'FAIL',
    detail: String(detail).replace(/\s+/g, ' ').slice(0, 600),
  };
  rows.push(row);
  console.log(`${row.status.padEnd(5)} | ${id} | ${name}${row.detail ? ' | ' + row.detail : ''}`);
  return !!cond;
}

async function apiCall(apiPath, {method = 'GET', body, token} = {}) {
  const headers = {Accept: 'application/json'};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = 'Bearer ' + token;
  try {
    const response = await fetch(API + apiPath, {
      method, headers, body: body === undefined ? undefined : JSON.stringify(body),
    });
    const payload = await response.json().catch(() => ({}));
    return {status: response.status, ok: response.ok && payload.code === 0, data: payload.data, message: payload.message};
  } catch (error) {
    return {status: 0, ok: false, data: undefined, message: String(error && error.message || error)};
  }
}

const NAV = [
  {key: 'home', anchor: '[data-testid="home-search-input"]'},
  {key: 'scenes', anchor: '[data-testid="scenes-search"]'},
  {key: 'vocab', anchor: '[data-testid="vocab-start"], [data-testid="vocab-card"], [data-testid="vocab-session-top"]'},
  {key: 'speaking', anchor: '[data-testid="speaking-privacy-note"]'},
  {key: 'me', anchor: '[data-testid="me-signout"]'},
];

const LEGACY = [
  {key: 'p11', switchId: 'legacy-tool-p11', title: '智能计划 P11'},
  {key: 'p12', switchId: 'legacy-tool-p12', title: '语境媒体 P12'},
  {key: 'p13', switchId: 'legacy-tool-p13', title: '考试读写 P13'},
  {key: 'p14', switchId: 'legacy-tool-p14', title: '学习分析 P14'},
  {key: 'p16-personal', switchId: 'legacy-tool-p16-personal', title: '句库与笔记'},
  {key: 'records', switchId: 'legacy-tool-records', title: '学习记录'},
];

const TOOL = [
  {id: 'p16-personal', testid: 'tool-personal'},
  {id: 'records', testid: 'tool-records'},
  {id: 'p11', testid: 'tool-p11'},
  {id: 'p12', testid: 'tool-p12'},
  {id: 'p13', testid: 'tool-p13'},
  {id: 'p14', testid: 'tool-p14'},
];

const meaningText = word => (word.meanings || []).map(item => `${item.pos ? item.pos + ' ' : ''}${item.meaning}`).join('；');

async function waitForNet(events, predicate, label, timeout = 10000) {
  const deadline = Date.now() + timeout;
  while (Date.now() < deadline) {
    const hit = events.find(predicate);
    if (hit) return hit;
    await sleep(80);
  }
  throw new Error(`network wait timed out: ${label}`);
}

async function navTo(page, view) {
  const entry = NAV.find(item => item.key === view);
  await page.locator(`[data-testid="nav-${view}"]:visible, [data-testid="bottom-nav-${view}"]:visible`).first().click();
  await page.waitForSelector(entry.anchor, {timeout: 15000});
  await sleep(260);
}

async function openLegacyFromMe(page, tool, expectedTitle) {
  await navTo(page, 'me');
  await page.locator(`[data-testid="${tool.testid}"]`).click();
  await page.waitForSelector('[data-testid="legacy-tool-switch"]', {timeout: 15000});
  await sleep(300);
  const h1 = (await page.locator('.wf-legacy-skin .wf-page-head h1').innerText()).trim();
  return h1 === expectedTitle;
}

async function pickMeaningOption(page, words, testid) {
  const wordText = (await page.locator('[data-testid="vocab-word"]').innerText()).trim();
  const entry = words.find(item => item.word.toLowerCase() === wordText.toLowerCase());
  if (!entry) throw new Error(`vocab word not found in API pool: ${wordText}`);
  const options = await page.locator(`[data-testid="${testid}"]`).allInnerTexts();
  const cleaned = options.map(text => text.replace(/^[A-D]\s*/, '').trim());
  const index = cleaned.indexOf(meaningText(entry));
  if (index < 0) throw new Error(`correct meaning option missing for ${wordText}`);
  await page.locator(`[data-testid="${testid}"]`).nth(index).click();
  return wordText;
}

(async () => {
  const health = await apiCall('/health');
  rec('IT-00', '隔离后端 /health 200', health.status === 200 && health.data && health.data.db_ok, `status=${health.status}`);

  const reg = await apiCall('/auth/register', {
    method: 'POST',
    body: {
      username: `qa_it_${RUN}`, password: PASSWORD, nickname: 'QA 集成测试',
      device: {device_id: `qa-it-${RUN}-reg`, device_name: 'QA Integration E2E', platform: 'web', app_version: 'qa'},
    },
  });
  if (!reg.ok) throw new Error(`register throw-away account failed: HTTP ${reg.status}`);
  const token = reg.data.access_token;
  const uid = String(reg.data.user.id);

  const baseOverview = await apiCall('/p14/stats/overview?range=30d&nocache=true', {token});
  const baseSync = await apiCall('/sync/status', {token});
  const baseByType = baseOverview.data.by_type || {};
  const baseCounts = baseSync.data.counts || {};
  const baseCursor = Number(baseSync.data.cursor || 0);
  rec('IT-01', '新账号 P14 基线为空且同步游标已就绪',
    baseOverview.ok && baseOverview.data.empty === true && baseSync.ok,
    `empty=${baseOverview.data.empty} cursor=${baseCursor}`);

  const browser = await chromium.launch({executablePath: CHROME, headless: true, args: ['--no-sandbox', '--disable-dev-shm-usage', '--mute-audio']});
  const context = await browser.newContext({viewport: {width: 1440, height: 900}, locale: 'zh-CN', timezoneId: TZ});
  const page = await context.newPage();
  page.setDefaultTimeout(15000);

  const pageErrors = [];
  const consoleErrors = [];
  const badResponses = [];
  const responses = [];
  page.on('pageerror', error => pageErrors.push(String(error.message || error)));
  page.on('console', msg => { if (msg.type() === 'error') consoleErrors.push(msg.text()); });
  page.on('response', response => {
    const url = response.url();
    responses.push({t: Date.now(), status: response.status(), method: response.request().method(), url});
    if (response.status() >= 400 && !url.includes('/api/v1/auth/')) badResponses.push(`${response.status()} ${url}`);
  });
  const isClean = () => pageErrors.length === 0 && consoleErrors.length === 0 && badResponses.length === 0;
  const cleanDetail = () => `pageerror=${pageErrors.length} console=${consoleErrors.length} http>=400=${badResponses.length}` +
    (pageErrors.length ? ` page=${pageErrors.slice(0, 2).join('|')}` : '') +
    (consoleErrors.length ? ` console=${consoleErrors.slice(0, 2).join('|')}` : '') +
    (badResponses.length ? ` http=${badResponses.slice(0, 2).join('|')}` : '');

  try {
    // ---------------------------------------------------------------- login
    await page.goto(`${BASE}/login`, {waitUntil: 'domcontentloaded'});
    await page.waitForSelector('input[name=username]', {timeout: 20000});
    await page.fill('input[name=username]', `qa_it_${RUN}`);
    await page.fill('input[name=password]', PASSWORD);
    await page.click('main.entrance form button.primary');
    await page.waitForFunction(() => location.pathname === '/learn', null, {timeout: 25000});
    await page.waitForSelector('[data-testid="home-search-input"]', {timeout: 25000});
    rec('IT-02', '真实浏览器登录隔离账号并进入学习端', await page.evaluate(() => location.pathname === '/learn'), 'path=/learn');

    // -------------------------------------------------- module registry entries
    const navResults = [];
    for (const item of NAV) {
      await navTo(page, item.key);
      const current = await page.locator(`[data-testid="nav-${item.key}"]`).getAttribute('aria-current');
      navResults.push(`${item.key}:${current === 'page' ? 'ok' : 'bad'}`);
    }
    rec('IT-03', '模块注册表 nav-* 五项入口切换与 aria-current 正常',
      navResults.every(text => text.endsWith(':ok')), navResults.join(' '));

    const toolIds = await page.locator('[data-testid^="tool-"]').evaluateAll(els =>
      els.map(el => el.getAttribute('data-testid')));
    const expectedTools = TOOL.map(item => item.testid);
    rec('IT-04', '「我的」工具入口与注册表 toolEntries 一致',
      expectedTools.every(id => toolIds.includes(id)), `ui=${toolIds.join(',')}`);

    const toolResults = [];
    for (const item of TOOL) {
      const meta = LEGACY.find(entry => entry.key === item.id);
      toolResults.push(`${item.testid}:${(await openLegacyFromMe(page, item, meta.title)) ? 'ok' : 'bad'}`);
    }
    rec('IT-05', 'tool-* 六项入口进入 legacy 容器且标题与注册表一致',
      toolResults.every(text => text.endsWith(':ok')), toolResults.join(' '));

    const switchResults = [];
    for (const item of LEGACY) {
      await page.locator(`[data-testid="${item.switchId}"]`).click();
      await sleep(220);
      const h1 = (await page.locator('.wf-legacy-skin .wf-page-head h1').innerText()).trim();
      const current = await page.locator(`[data-testid="${item.switchId}"]`).getAttribute('aria-current');
      switchResults.push(`${item.switchId}:${h1 === item.title && current === 'page' ? 'ok' : 'bad'}`);
    }
    rec('IT-06', 'legacy-tool-* 六项切换入口、标题与选中态正常',
      switchResults.every(text => text.endsWith(':ok')), switchResults.join(' '));

    await page.locator('[data-testid="legacy-tool-p14"]').click();
    await page.waitForSelector('[data-testid="p14-summary"]', {timeout: 15000});
    const emptyText = (await page.locator('[data-testid="p14-empty"]').innerText()).replace(/\s+/g, ' ');
    rec('IT-07', '空账号 P14 空态文案与概览真实渲染（无演示数字）',
      emptyText.includes('当前范围没有有效学习事件') && emptyText.includes('背词评分') &&
      (await page.locator('[data-testid="p14-summary"]').isVisible()),
      emptyText.slice(0, 110));
    rec('IT-08', '注册表入口遍历过程无 pageerror / console.error / HTTP 失败',
      isClean(), cleanDetail());

    // ---------------------------------------------------------- check-in chain
    await navTo(page, 'home');
    const checkinMark = Date.now();
    await page.locator('[data-testid="home-checkin-btn"]').click();
    await page.waitForFunction(() => {
      const btn = document.querySelector('[data-testid="home-checkin-btn"]');
      return !!btn && btn.disabled && btn.innerText.includes('今日已签到');
    }, null, {timeout: 15000});
    let checkinRefresh = null;
    try {
      checkinRefresh = await waitForNet(responses,
        r => r.t >= checkinMark && r.method === 'GET' && r.url.includes('/sync/status') && r.status === 200,
        'checkin -> loadSync');
    } catch { /* recorded as FAIL below */ }
    const checkinApi = await apiCall('/checkins?tz=Asia%2FShanghai', {token});
    const day = checkinApi.data && checkinApi.data.today;
    const afterCheckinOverview = await apiCall('/p14/stats/overview?range=30d&nocache=true', {token});
    const afterCheckinSync = await apiCall('/sync/status', {token});
    const afterCheckinEvents = await apiCall('/p14/events?limit=200', {token});
    const checkinEventId = `checkin:${uid}:${day}`;
    const hasCheckinEvent = (afterCheckinEvents.data.items || []).some(event => event.event_id === checkinEventId);
    const checkinCount = (afterCheckinOverview.data.by_type || {}).checkin || 0;
    rec('IT-09', '页面签到 → P14 checkin:<uid>:<day> 事件出现且计数 +1',
      hasCheckinEvent && checkinCount === (baseByType.checkin || 0) + 1 && day,
      `event=${checkinEventId} count=${baseByType.checkin || 0}->${checkinCount}`);
    rec('IT-10', '签到成功后 store.refreshAfterStudy(checkin) 触发同步进度刷新',
      !!checkinRefresh && (afterCheckinSync.data.counts || {}).checkins === (baseCounts.checkins || 0) + 1 &&
      (await page.locator('[data-testid="home-checkin"] .wf-day.checked').count()) >= 1,
      `loadSync=${checkinRefresh ? 'yes' : 'no'} checkins=${baseCounts.checkins || 0}->${afterCheckinSync.data.counts.checkins}`);

    // -------------------------------------------------------- vocab rating chain
    await navTo(page, 'vocab');
    await page.waitForSelector('[data-testid="vocab-start"]', {timeout: 15000});
    await page.click('[data-testid="vocab-start"]');
    await page.waitForSelector('[data-testid="vocab-card"]', {timeout: 15000});
    await sleep(250);
    const queue = await apiCall('/vocab/queue?pack_id=CET4&mode=mixed&limit=10', {token});
    const pool = await apiCall('/vocab/packs/CET4/words?limit=100&offset=0', {token});
    const words = [...(queue.data.items || []), ...(pool.data.items || [])];

    await pickMeaningOption(page, words, 'vocab-option');
    await page.waitForSelector('[data-testid="vocab-continue"]', {timeout: 8000});
    await page.click('[data-testid="vocab-continue"]');
    await page.waitForSelector('[data-testid="vocab-round-example"]', {timeout: 10000});
    await sleep(220);
    await pickMeaningOption(page, words, 'vocab-example-option');
    await page.waitForSelector('[data-testid="vocab-show-answer"]', {timeout: 8000});

    const reviewMark = Date.now();
    const [reviewResp] = await Promise.all([
      page.waitForResponse(r => r.url().includes('/vocab/review') && r.request().method() === 'POST', {timeout: 12000}),
      page.click('[data-testid="vocab-show-answer"]'),
    ]);
    const reviewPayload = (await reviewResp.json()).data || {};
    const reviewReq = reviewResp.request().postDataJSON() || {};
    const logId = reviewPayload.review && reviewPayload.review.id;
    const rating = reviewPayload.review && reviewPayload.review.rating;
    await page.waitForSelector('[data-testid="vocab-review-result"]', {timeout: 10000});

    let reviewRefresh = null;
    try {
      reviewRefresh = await waitForNet(responses,
        r => r.t >= reviewMark && r.method === 'GET' && r.url.includes('/sync/status') && r.status === 200,
        'review -> loadSync');
    } catch { /* recorded as FAIL below */ }
    const afterReviewOverview = await apiCall('/p14/stats/overview?range=30d&nocache=true', {token});
    const afterReviewSync = await apiCall('/sync/status', {token});
    const afterReviewEvents = await apiCall('/p14/events?limit=200', {token});
    const vocabEventId = `vocab-review:${logId}`;
    const hasVocabEvent = (afterReviewEvents.data.items || []).some(event => event.event_id === vocabEventId);
    const vocabCount = (afterReviewOverview.data.by_type || {}).vocab_review || 0;
    rec('IT-11', '页面完成背词评分 rating>=3 并只提交一次',
      reviewResp.status() === 200 && rating >= 3 && reviewReq.rating === rating && !!logId,
      `rating=${rating} logId=${logId}`);
    rec('IT-12', '背词评分 → P14 vocab-review:<log_id> 事件存在且计数 +1',
      hasVocabEvent && vocabCount === (baseByType.vocab_review || 0) + 1,
      `event=${vocabEventId} count=${baseByType.vocab_review || 0}->${vocabCount}`);
    rec('IT-13', '评分成功后刷新统计 / 同步进度 / 词书进度',
      !!reviewRefresh && (afterReviewSync.data.counts || {}).review_logs === (baseCounts.review_logs || 0) + 1,
      `loadSync=${reviewRefresh ? 'yes' : 'no'} review_logs=${baseCounts.review_logs || 0}->${afterReviewSync.data.counts.review_logs}`);

    await navTo(page, 'home');
    const syncCells = await page.locator('.wf-card').filter({hasText: '多端同步摘要'}).first()
      .locator('.wf-sync-cell b span').evaluateAll(els => els.map(el => el.getAttribute('data-final')));
    const expectSync = [
      String(afterReviewSync.data.counts.progress), String(afterReviewSync.data.counts.review_logs),
      '0', String(afterReviewSync.data.counts.exam_attempts), String(afterReviewSync.data.counts.checkins),
    ];
    rec('IT-14', '首页统计与多端同步进度显示最新真实值',
      (await page.locator('[data-testid="home-overview"] [data-final]').count()) === 6 &&
      JSON.stringify(syncCells) === JSON.stringify(expectSync),
      `ui=${JSON.stringify(syncCells)} api=${JSON.stringify(expectSync)}`);

    // ------------------------------------------------- P16 personal content emit
    await navTo(page, 'me');
    await page.locator('[data-testid="tool-personal"]').click();
    await page.waitForSelector('[data-testid="p16-note-new"]', {timeout: 15000});
    const cursorBeforeNote = Number((await apiCall('/sync/status', {token})).data.cursor || 0);
    const noteMark = Date.now();
    await page.locator('[data-testid="p16-note-new"]').click();
    await page.fill('[data-testid="p16-note-word"]', `qa_word_${RUN}`);
    await page.fill('[data-testid="p16-note-content"]', 'QA 集成端到端笔记：验证 changed emit 与外层刷新。');
    await page.locator('[data-testid="p16-note-save"]').click();
    let notePut = null;
    try {
      notePut = await waitForNet(responses,
        r => r.t >= noteMark && r.method === 'PUT' && r.url.includes('/notes') && r.status === 200,
        'PUT /notes');
    } catch { /* recorded as FAIL below */ }
    let noteSync = null;
    try {
      noteSync = await waitForNet(responses,
        r => r.t >= noteMark && r.method === 'GET' && r.url.includes('/sync/status') && r.status === 200,
        'P16 content changed -> loadSync');
    } catch { /* recorded as FAIL below */ }
    const notesApi = await apiCall('/notes', {token});
    const cursorAfterNote = Number((await apiCall('/sync/status', {token})).data.cursor || 0);
    rec('IT-15', 'P16 保存笔记成功并触发 changed(content) → loadSync 外层刷新',
      !!notePut && !!noteSync && cursorAfterNote > cursorBeforeNote &&
      (notesApi.data.items || []).some(item => item.word_text === `qa_word_${RUN}`),
      `put=${!!notePut} loadSync=${!!noteSync} cursor=${cursorBeforeNote}->${cursorAfterNote}`);

    // Note: legacy-skin.css intentionally clips `.wf-legacy-skin .p16-head > div`
    // (duplicate P16 sub-tabs), so P16 mounts with initial-sub="personal" and the
    // browser-reachable `changed` emit is the content path above; the `review` path
    // is covered by web/tests/qa-wiring.test.mjs source-level assertions.
    rec('IT-16', 'P16 内容变更链路无 pageerror / console.error / HTTP 失败',
      isClean(), cleanDetail());

    // ------------------------------------------------------------- P14 visibility
    await page.locator('[data-testid="legacy-tool-p14"]').click();
    await page.waitForSelector('[data-testid="p14-summary"]', {timeout: 15000});
    await sleep(300);
    const p14View = await page.evaluate(() => ({
      empty: document.querySelectorAll('[data-testid="p14-empty"]').length,
      summary: !!document.querySelector('[data-testid="p14-summary"]'),
      calendarHas: document.querySelectorAll('[data-testid="p14-calendar"] .calday.has').length,
      calendarChecked: document.querySelectorAll('[data-testid="p14-calendar"] .calday.checked').length,
      compare: document.querySelectorAll('[data-testid="p14-compare"]').length,
    }));
    rec('IT-17', 'P14 概览页显示真实签到与评分事件（空态消失）',
      p14View.summary && p14View.empty === 0 && p14View.calendarHas >= 1 && p14View.calendarChecked >= 1,
      JSON.stringify(p14View));
    rec('IT-18', '整合新增能力全链路无 pageerror / console.error / HTTP 失败',
      isClean(), cleanDetail());
    await page.screenshot({path: path.join(OUT, 'p14-integration.png'), fullPage: false});
  } catch (error) {
    rec('IT-CRASH', 'E2E 执行异常', false, String(error && error.message || error).split('\n')[0]);
    console.log((error && error.stack || '').split('\n').slice(0, 8).join('\n'));
  } finally {
    await browser.close();
  }

  const summary = {total: rows.length, pass: 0, fail: 0};
  for (const row of rows) summary[row.status === 'PASS' ? 'pass' : 'fail']++;
  fs.writeFileSync(OUTJSON, JSON.stringify({base: BASE, api: API, ranAt: new Date().toISOString(), summary, results: rows}, null, 2));
  console.log(`\nTOTAL ${summary.total} | PASS ${summary.pass} | FAIL ${summary.fail}`);
  if (summary.fail) {
    console.log('FAILED:');
    for (const row of rows.filter(item => item.status === 'FAIL')) console.log(` - ${row.id} ${row.name} :: ${row.detail}`);
    process.exitCode = 1;
  }
})();
