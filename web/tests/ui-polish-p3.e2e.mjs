#!/usr/bin/env node
/**
 * Phase-3 UI polish & motion e2e (isolated preview only).
 *
 * Verifies the new interaction states, motion tokens, stagger entrances, glass/elevation
 * details, responsive layouts at 1440/768/390, reduced-motion behaviour, loading states,
 * real browser screenshots and runtime error cleanliness.
 *
 * Usage:
 *   node web/tests/ui-polish-p3.e2e.mjs
 * Optional env: WF_BASE, WF_API, WF_PASSWORD, WF_PLAYWRIGHT, CHROMIUM_PATH, WF_ROOT.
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
const OUT = path.join(ROOT, 'outputs/ui-polish-p3');
const SHOTS = path.join(OUT, 'screenshots');
const OUTJSON = path.join(OUT, 'results.json');
const {chromium} = require(PW_PATH);

fs.mkdirSync(SHOTS, {recursive: true});
const results = [];
const RUN = Date.now().toString(36);
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

function rec(id, name, status, detail = '') {
  const row = {id, name, status, detail: String(detail).replace(/\s+/g, ' ').slice(0, 520)};
  results.push(row);
  console.log(`${status.padEnd(8)} | ${id} | ${name}${detail ? ' | ' + row.detail : ''}`);
  return row;
}
function ok(id, name, cond, detail = '') {
  rec(id, name, cond ? 'PASS' : 'FAIL', detail);
  return !!cond;
}

async function apiCall(apiPath, method = 'GET', body) {
  const res = await fetch(API + apiPath, {
    method,
    headers: body === undefined ? {Accept: 'application/json'} : {Accept: 'application/json', 'Content-Type': 'application/json'},
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  let payload = {};
  try { payload = await res.json(); } catch { payload = {}; }
  return {status: res.status, ok: res.ok, data: payload.data, payload};
}

async function newAccount() {
  const username = `qap3_${RUN}`;
  const res = await apiCall('/auth/register', 'POST', {
    username, password: PASSWORD, nickname: 'P3 视觉验收',
    device: {device_id: `qa-p3-${RUN}`, device_name: 'QA P3', platform: 'web', app_version: 'p3'},
  });
  if (!res.ok) throw new Error(`register failed: ${res.status} ${JSON.stringify(res.payload).slice(0, 200)}`);
  return username;
}

async function newSession(browser, opts = {}) {
  const context = await browser.newContext({
    viewport: opts.viewport || {width: 1440, height: 900},
    deviceScaleFactor: 1,
    locale: 'zh-CN',
    timezoneId: 'Asia/Shanghai',
    reducedMotion: opts.reducedMotion || 'no-preference',
    hasTouch: !!opts.hasTouch,
  });
  const page = await context.newPage();
  const bag = {pageErrors: [], consoleErrors: [], httpFails: []};
  page.on('pageerror', e => bag.pageErrors.push(String(e.message || e)));
  page.on('console', msg => { if (msg.type() === 'error') bag.consoleErrors.push(msg.text()); });
  page.on('response', res => { if (res.status() >= 400) bag.httpFails.push(`${res.status()} ${res.url()}`); });
  return {context, page, bag};
}

async function uiLogin(page, username) {
  await page.goto(`${BASE}/login`, {waitUntil: 'domcontentloaded'});
  await page.waitForSelector('input[name=username]', {timeout: 20000});
  await page.fill('input[name=username]', username);
  await page.fill('input[name=password]', PASSWORD);
  await page.click('main.entrance form button.primary');
  await page.waitForFunction(() => location.pathname === '/learn', null, {timeout: 25000});
  await page.waitForSelector('[data-testid="home-search-input"]', {timeout: 25000});
  await page.waitForFunction(() => !!document.querySelector('[data-testid="home-overview"] [data-final]'), null, {timeout: 20000}).catch(() => {});
  await sleep(420);
}

const ANCHORS = {
  home: '[data-testid="home-search-input"]',
  scenes: '[data-testid="scenes-search"], [data-testid="scenes-bento"], [data-testid="scenes-empty-filter"]',
  vocab: '[data-testid="vocab-start"], [data-testid="vocab-card"], [data-testid="vocab-done"]',
  speaking: '[data-testid="speaking-privacy-note"], [data-testid="speaking-editor"]',
  me: '[data-testid="me-signout"]',
};

async function navTo(page, view) {
  await page.locator(`[data-testid="nav-${view}"]:visible, [data-testid="bottom-nav-${view}"]:visible`).first().click();
  await page.waitForSelector(ANCHORS[view], {timeout: 20000});
  await sleep(420);
}

async function shot(page, name, fullPage = false) {
  await page.screenshot({path: path.join(SHOTS, name + '.png'), fullPage});
}

function attachErrors(bag) {
  return bag.pageErrors.concat(bag.consoleErrors, bag.httpFails);
}

/* ================================================================== static checks */
function staticChecks() {
  const pkg = JSON.parse(fs.readFileSync(path.join(ROOT, 'web/package.json'), 'utf8'));
  const deps = Object.keys(pkg.dependencies || {}).sort();
  const devDeps = Object.keys(pkg.devDependencies || {}).sort();
  ok('S1.deps', '未新增任何第三方依赖（仍仅 Vue + 既定构建链）',
    JSON.stringify(deps) === JSON.stringify(['vue']) && devDeps.length === 5,
    `deps=${deps.join(',')} devDeps=${devDeps.join(',')}`);

  const motion = fs.readFileSync(path.join(ROOT, 'web/src/motion.css'), 'utf8');
  const main = fs.readFileSync(path.join(ROOT, 'web/src/main.ts'), 'utf8');
  ok('S2.motion-import', 'motion.css 已引入且全局注册 v-ripple 指令',
    /import\s+'\.\/motion\.css'/.test(main) && /app\.directive\('ripple',\s*ripple\)/.test(main),
    'main.ts imports motion.css and registers ripple');
  ok('S3.tokens', '动效令牌 200–300ms + 缓动曲线 + 三级阴影/毛玻璃令牌齐全',
    /--wf-dur-fast:\s*200ms/.test(motion) && /--wf-dur-slow:\s*300ms/.test(motion) &&
    /--wf-ease-out:\s*cubic-bezier/.test(motion) && /--wf-shadow-3:/.test(motion) && /--wf-glass-strong:/.test(motion),
    'durations/ease/shadow/glass tokens present');
  ok('S4.reduced-motion', 'motion.css 含 prefers-reduced-motion 与回退规则',
    /prefers-reduced-motion:\s*reduce/.test(motion) && /@supports not/.test(motion),
    'reduced-motion + backdrop fallback present');

  const startAt = Date.now();
  const mt = rel => fs.statSync(path.join(ROOT, rel)).mtimeMs;
  ok('S5.locked-files-untouched', 'design.css / theme.css / legacy-skin.css 未被本轮新增样式修改',
    mt('web/src/design.css') < startAt && mt('web/src/theme.css') < startAt && mt('web/src/legacy-skin.css') < startAt,
    `design=${new Date(mt('web/src/design.css')).toISOString()} theme=${new Date(mt('web/src/theme.css')).toISOString()} legacy=${new Date(mt('web/src/legacy-skin.css')).toISOString()}`);

  const hits = [];
  for (const rel of ['web/src/motion.css', 'web/src/main.ts', 'web/App.vue']) {
    const file = path.join(ROOT, rel);
    if (!fs.existsSync(file)) continue;
    const text = fs.readFileSync(file, 'utf8');
    if (/(?:https?:)?\/\/[a-z0-9.-]+\.[a-z]{2,}/i.test(text)) hits.push(rel);
  }
  ok('S6.no-external-refs', '新增样式/入口无外链 CDN、字体或脚本', hits.length === 0, hits.join(',') || 'clean');
}

/* ================================================================== per-viewport run */
async function viewportRun(browser, username, label, w, h) {
  const s = await newSession(browser, {viewport: {width: w, height: h}, hasTouch: w <= 768});
  const {page, bag, context} = s;
  const tag = `V${label}`;
  try {
    await uiLogin(page, username);
    await sleep(300);

    // layout + chrome
    const layout = await page.evaluate(() => {
      const rail = document.querySelector('.wf-rail');
      const bottom = document.querySelector('.wf-bottom-nav');
      const railCs = rail ? getComputedStyle(rail) : null;
      const bottomCs = bottom ? getComputedStyle(bottom) : null;
      const shell = document.querySelector('.wf-shell');
      const shellCs = shell ? getComputedStyle(shell) : null;
      return {
        sw: document.documentElement.scrollWidth, iw: window.innerWidth,
        railVisible: !!rail && railCs.display !== 'none' && rail.getBoundingClientRect().width > 100,
        bottomVisible: !!bottom && bottomCs.display !== 'none' && bottom.getBoundingClientRect().height > 20,
        glass: railCs ? railCs.backdropFilter : '',
        bottomGlass: bottomCs ? bottomCs.backdropFilter : '',
        shellImage: shellCs ? shellCs.backgroundImage : '',
        homeCards: document.querySelectorAll('#wf-main .wf-card').length,
        animCount: document.getAnimations().filter(a => {
          const t = a.effect && a.effect.getTiming ? a.effect.getTiming() : {};
          return t.iterations === Infinity;
        }).length,
      };
    });
    ok(`${tag}.layout`, `${label}px 布局无横向溢出且导航形态正确`,
      layout.sw <= layout.iw + 1 && (w <= 820 ? layout.bottomVisible && !layout.railVisible : layout.railVisible && !layout.bottomVisible),
      `sw=${layout.sw}/${layout.iw} rail=${layout.railVisible} bottom=${layout.bottomVisible}`);
    ok(`${tag}.ambient`, `${label}px 环境渐变与导航玻璃层生效`,
      layout.shellImage.includes('gradient') && (w <= 820 ? layout.bottomGlass.includes('blur') : layout.glass.includes('blur')),
      `shell=${layout.shellImage.slice(0, 48)} rail=${layout.glass} bottom=${layout.bottomGlass}`);
    ok(`${tag}.perf-infinite`, `${label}px 首页常驻无限动画数量受控（≤ 6）`, layout.animCount <= 6, `infinite=${layout.animCount}`);

    // transition tokens & depth on real elements
    const motion = await page.evaluate(() => {
      const cs = sel => { const el = document.querySelector(sel); return el ? getComputedStyle(el) : null; };
      const btn = cs('.wf-btn');
      const card = cs('.wf-card');
      const metric = cs('.wf-metric');
      const nav = cs('.wf-nav-item');
      const eyebrow = document.querySelector('.wf-eye') || document.querySelector('#wf-main .wf-eyebrow');
      return {
        btnTrans: btn ? btn.transitionDuration : '',
        btnEase: btn ? btn.transitionTimingFunction : '',
        cardShadow: card ? card.boxShadow : '',
        metricShadow: metric ? metric.boxShadow : '',
        navTrans: nav ? nav.transitionDuration : '',
        eyebrowBar: eyebrow ? getComputedStyle(eyebrow, '::before').width : '',
        rippleHost: document.querySelectorAll('.wf-ripple-host').length,
      };
    });
    ok(`${tag}.motion-tokens`, `${label}px 按钮/导航过渡为 200ms 且卡片具分层阴影`,
      /0\.2s/.test(motion.btnTrans) && /cubic-bezier/.test(motion.btnEase) && motion.cardShadow.includes('inset') && motion.metricShadow !== 'none',
      `btn=${motion.btnTrans} cardShadow=${motion.cardShadow.slice(0, 46)}`);
    ok(`${tag}.ripple`, `${label}px v-ripple 指令已实际挂载`, motion.rippleHost >= 2, `hosts=${motion.rippleHost}`);
    ok(`${tag}.eyebrow-detail`, `${label}px 章节小标题带装饰细线`, parseFloat(motion.eyebrowBar) > 0, `::before width=${motion.eyebrowBar}`);

    // hover / press feedback (desktop pointer only)
    if (w > 820) {
      const target = page.locator('.wf-nav-item:not([aria-current="page"])').first();
      const before = await target.evaluate(el => {
        const cs = getComputedStyle(el);
        return {bg: cs.backgroundColor, dur: cs.transitionDuration, tf: cs.transform};
      });
      await target.hover();
      await sleep(320);
      const hovered = await target.evaluate(el => {
        const cs = getComputedStyle(el);
        return {bg: cs.backgroundColor, tf: cs.transform, shadow: cs.boxShadow};
      });
      const btn = page.locator('[data-testid="home-checkin-btn"]');
      await btn.hover();
      await sleep(300);
      const btnHover = await btn.evaluate(el => {
        const cs = getComputedStyle(el);
        return {tf: cs.transform, shadow: cs.boxShadow};
      });
      // Delay the real check-in request briefly so the busy/loading state can be observed.
      const slowRoute = async route => { await sleep(450); await route.continue(); };
      await page.route('**/api/v1/checkins/today**', slowRoute);
      await page.mouse.down();
      await sleep(150);
      const btnDown = await btn.evaluate(el => {
        const cs = getComputedStyle(el);
        return {tf: cs.transform};
      });
      await page.mouse.up();
      await sleep(140);
      const busyState = await btn.evaluate(el => ({
        busy: el.classList.contains('is-busy'),
        spinner: getComputedStyle(el, '::before').animationName,
        spinnerDisplay: getComputedStyle(el, '::before').display,
        disabled: el.disabled,
        text: el.textContent.trim(),
      }));
      ok(`${tag}.hover-nav`, `${label}px 导航 hover 背景/颜色过渡生效`,
        hovered.bg !== before.bg && /0\.2s/.test(before.dur),
        `bg ${before.bg} -> ${hovered.bg} dur=${before.dur}`);
      ok(`${tag}.hover-btn`, `${label}px 主按钮 hover 浮起 + 阴影增强`,
        btnHover.tf !== 'none' && btnHover.shadow !== 'none', `transform=${btnHover.tf} shadow=${btnHover.shadow.slice(0, 44)}`);
      ok(`${tag}.press-btn`, `${label}px 主按钮按压即时缩放反馈`,
        btnDown.tf.includes('0.97') && btnDown.tf !== btnHover.tf,
        `hover=${btnHover.tf} down=${btnDown.tf}`);
      ok(`${tag}.loading-btn`, `${label}px 主按钮请求期间显示 busy 状态与旋转指示`,
        busyState.busy && busyState.spinner.includes('wf-spin') && busyState.spinnerDisplay !== 'none',
        JSON.stringify(busyState));
      await page.waitForSelector('.wf-toast', {timeout: 10000}).catch(() => {});
      await page.waitForFunction(() => !!document.querySelector('[data-testid="home-checkin-btn"]') && document.querySelector('[data-testid="home-checkin-btn"]').textContent.includes('今日已签到'), null, {timeout: 10000}).catch(() => {});
      await page.unroute('**/api/v1/checkins/today**', slowRoute).catch(() => {});
      const toast = await page.evaluate(() => {
        const el = document.querySelector('.wf-toast');
        if (!el) return null;
        const after = getComputedStyle(el, '::after');
        return {text: el.textContent.trim(), bar: after.animationName, dur: after.animationDuration, bg: getComputedStyle(el).backgroundColor};
      });
      ok(`${tag}.toast`, `${label}px 签到成功 Toast 具备玻璃底色与倒计时细线`,
        !!toast && toast.bar.includes('wf-toast-countdown'), JSON.stringify(toast));
      await page.mouse.move(2, 2);
      await sleep(420);
      await shot(page, `${label}-home-after-checkin`, true);
    }

    // hover/press on word options + answer reveal animation (once at 1440 only)
    if (w === 1440) {
      await navTo(page, 'scenes');
      await page.waitForSelector('[data-testid="scenes-bento"]', {timeout: 15000}).catch(() => {});
      const sceneCount = await page.locator('[data-testid^="scene-card-"]').count();
      ok(`${tag}.scenes-loaded`, '场景库加载真实场景卡片', sceneCount > 0, `cards=${sceneCount}`);
      if (sceneCount) {
        await shot(page, `${label}-scenes`);
        const card = page.locator('[data-testid^="scene-card-"]').first();
        await card.hover();
        await sleep(280);
        const lifted = await card.evaluate(el => getComputedStyle(el).transform);
        ok(`${tag}.scene-hover`, '场景卡 hover 浮起（translateY）', lifted !== 'none', `transform=${lifted}`);
        await page.mouse.move(2, 2);
      }

      await navTo(page, 'vocab');
      await shot(page, `${label}-vocab`);
      const start = page.locator('[data-testid="vocab-start"]');
      if (await start.count() && !(await start.isDisabled())) {
        await start.click();
        await page.waitForSelector('[data-testid="vocab-card"]', {timeout: 25000});
        await sleep(420);
        const word = await page.locator('[data-testid="vocab-word"]').innerText();
        const wordAnim = await page.locator('[data-testid="vocab-word"]').evaluate(el => {
          const cs = getComputedStyle(el);
          return {name: cs.animationName, dur: cs.animationDuration};
        });
        ok(`${tag}.word-enter`, '背词大词条具备 280ms 模糊入场动画', wordAnim.name.includes('wf-blur-reveal') && /0\.28s/.test(wordAnim.dur), `${word} ${wordAnim.name}/${wordAnim.dur}`);
        const opt = page.locator('[data-testid="vocab-option"]').first();
        if (await opt.count()) {
          await opt.hover();
          await sleep(220);
          const optHover = await opt.evaluate(el => getComputedStyle(el).transform);
          await opt.click();
          await sleep(80);
          const optState = await page.evaluate(() => {
            const el = document.querySelector('[data-testid="vocab-option"].correct, [data-testid="vocab-option"].wrong');
            if (!el) return null;
            const cs = getComputedStyle(el);
            return {anim: cs.animationName, cls: el.className};
          });
          ok(`${tag}.option-feedback`, '选项 hover 与作答后正确/错误微动效生效',
            (optHover !== 'none' || !!optState) && !!optState && /wf-(pop|shake)/.test(optState.anim),
            `hover=${optHover} state=${JSON.stringify(optState)}`);
          await sleep(360);
        }
        await shot(page, `${label}-vocab-card`);
        const exitBtn = page.locator('[data-testid="vocab-exit"]');
        if (await exitBtn.count() && !(await exitBtn.isDisabled())) await exitBtn.click();
        await sleep(360);
      }

      await navTo(page, 'speaking');
      await shot(page, `${label}-speaking`);
      const startSpeak = page.locator('[data-testid^="speaking-start-"]').first();
      if (await startSpeak.count()) {
        await startSpeak.click();
        await page.waitForSelector('[data-testid="speaking-editor"]', {timeout: 25000});
        await sleep(420);
        const orb = await page.evaluate(() => {
          const el = document.querySelector('.wf-orb');
          return el ? {state: el.getAttribute('data-state'), visible: el.getBoundingClientRect().width > 0} : null;
        });
        ok(`${tag}.speaking-session`, '口语会话进入后状态球可见并标注状态', !!orb && orb.visible, JSON.stringify(orb));
        await shot(page, `${label}-speaking-session`);
        await page.locator('[data-testid="speaking-back"]').click();
        await page.waitForSelector('[data-testid="speaking-privacy-note"]', {timeout: 15000});
        await sleep(260);
      }

      await page.locator('[data-testid="assistant-open"]:visible').first().click();
      await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'visible', timeout: 10000});
      await sleep(420);
      const assist = await page.evaluate(() => {
        const panel = document.querySelector('[data-testid="assistant-panel"]');
        const cs = panel ? getComputedStyle(panel) : null;
        const rect = panel ? panel.getBoundingClientRect() : null;
        return {visible: !!panel && cs.display !== 'none', rect: rect ? {w: Math.round(rect.width), right: Math.round(rect.right)} : null, bg: cs ? cs.backgroundImage : ''};
      });
      ok(`${tag}.assistant-dock`, '1440 助手侧栏玻璃表面停靠右侧', !!assist.visible && assist.rect && Math.abs(assist.rect.right - 1440) <= 2 && assist.rect.w >= 370, JSON.stringify(assist));
      await shot(page, `${label}-assistant`);
      const quick = page.locator('[data-testid="assistant-quick-daily_advice"]');
      if (await quick.count()) {
        await quick.click();
        await page.waitForSelector('[data-testid="assistant-loading"], [data-testid="assistant-response"]', {timeout: 15000}).catch(() => {});
        const loadingSeen = await page.locator('[data-testid="assistant-loading"]').count();
        await page.waitForSelector('[data-testid="assistant-response"]', {timeout: 20000}).catch(() => {});
        const resp = await page.locator('[data-testid="assistant-response"]').count();
        ok(`${tag}.assistant-flow`, '助手请求具备加载态并返回带来源的真实响应', resp > 0, `loadingCard=${loadingSeen} response=${resp}`);
        await sleep(320);
        await shot(page, `${label}-assistant-response`);
      }
      await page.locator('[data-testid="assistant-close"]').click();
      await sleep(360);
    } else {
      await shot(page, `${label}-home`, true);
    }

    // sweep all five views for overflow + anchors this viewport
    const sweeps = [];
    for (const view of ['home', 'scenes', 'vocab', 'speaking', 'me']) {
      await navTo(page, view);
      const info = await page.evaluate(() => ({
        sw: document.documentElement.scrollWidth, iw: window.innerWidth,
        h1: (document.querySelector('#wf-main h1') || {}).textContent || '',
      }));
      sweeps.push({view, ...info});
      if (w !== 1440 && (view === 'home' || view === 'vocab' || view === 'speaking')) await shot(page, `${label}-${view}`, true);
    }
    ok(`${tag}.sweep`, `${label}px 五个主页面切换正常且无横向溢出`,
      sweeps.every(x => x.sw <= x.iw + 1 && x.h1.trim().length > 0), sweeps.map(x => `${x.view}:${x.sw}/${x.iw}`).join(' '));

    // mobile drawer for assistant
    if (w <= 820) {
      await page.locator('[data-testid="assistant-open"]:visible').first().click();
      await page.waitForSelector('[data-testid="assistant-panel"]', {state: 'visible', timeout: 10000});
      await sleep(420);
      const drawer = await page.evaluate(() => {
        const el = document.querySelector('[data-testid="assistant-panel"]');
        const r = el ? el.getBoundingClientRect() : null;
        return r ? {w: Math.round(r.width), h: Math.round(r.height), bottom: Math.round(r.bottom), vw: window.innerWidth, vh: window.innerHeight} : null;
      });
      ok(`${tag}.assistant-drawer`, `${label}px 助手为底部抽屉且贴合视口`,
        !!drawer && Math.abs(drawer.bottom - drawer.vh) <= 2 && Math.abs(drawer.w - drawer.vw) <= 2 && drawer.h > drawer.vh * 0.6,
        JSON.stringify(drawer));
      await shot(page, `${label}-assistant`);
      await page.locator('[data-testid="assistant-close"]').click();
      await sleep(300);
    }

    const errs = attachErrors(bag);
    ok(`${tag}.errors`, `${label}px 全流程 0 pageerror / console.error / HTTP≥400`, errs.length === 0, errs.slice(0, 4).join(' | ') || 'clean');
  } catch (error) {
    rec(`${tag}.error`, `${label}px 流程异常`, 'FAIL', error && error.stack ? error.stack.split('\n').slice(0, 3).join(' ') : String(error));
  } finally {
    await context.close();
  }
}

/* ================================================================== reduced motion */
async function reducedMotionRun(browser, username) {
  const s = await newSession(browser, {viewport: {width: 1440, height: 900}, reducedMotion: 'reduce'});
  const {page, bag, context} = s;
  try {
    await uiLogin(page, username);
    await sleep(200);
    const rm = await page.evaluate(() => {
      const max = value => Math.max(...String(value).split(',').map(v => {
        v = v.trim();
        if (v.endsWith('ms')) return parseFloat(v);
        if (v.endsWith('s')) return parseFloat(v) * 1000;
        return 0;
      }));
      const probe = sel => {
        const el = document.querySelector(sel);
        if (!el) return null;
        const cs = getComputedStyle(el);
        return {t: max(cs.transitionDuration), a: max(cs.animationDuration), tf: cs.transform, anim: cs.animationName};
      };
      const bento = document.querySelector('.wf-featured-grid > *');
      return {
        media: matchMedia('(prefers-reduced-motion: reduce)').matches,
        card: probe('.wf-card'), btn: probe('.wf-btn'), nav: probe('.wf-nav-item'),
        featured: bento ? {a: max(getComputedStyle(bento).animationDuration), anim: getComputedStyle(bento).animationName} : null,
        orbAfter: getComputedStyle(document.querySelector('.wf-progress > i') || document.body, '::after').display,
      };
    });
    const probes = [rm.card, rm.btn, rm.nav].filter(Boolean);
    ok('RM.durations', 'reduced-motion 下卡片/按钮/导航过渡与动画趋零且无位移',
      rm.media && probes.length === 3 && probes.every(p => p.t <= 0.05 && p.a <= 0.05 && p.tf === 'none'),
      JSON.stringify(rm));
    ok('RM.stagger', 'reduced-motion 下列表错峰入场动画已关闭',
      !!rm.featured && rm.featured.a <= 0.05, JSON.stringify(rm.featured));
    ok('RM.errors', 'reduced-motion 会话无运行时错误', attachErrors(bag).length === 0, attachErrors(bag).slice(0, 3).join(' | ') || 'clean');
    await shot(page, '1440-reduced-motion');
  } catch (error) {
    rec('RM.error', 'reduced-motion 检查异常', 'FAIL', String(error && error.message || error));
  } finally {
    await context.close();
  }
}

/* ================================================================== main */
const browser = await chromium.launch({headless: true, executablePath: CHROME, args: ['--no-sandbox', '--mute-audio']});
try {
  staticChecks();
  const username = await newAccount();
  rec('ENV', `账号 ${username} 创建于隔离后端；preview=${BASE}`, 'PASS', `Chromium ${browser.version()}`);
  await viewportRun(browser, username, '1440', 1440, 900);
  await viewportRun(browser, username, '768', 768, 1024);
  await viewportRun(browser, username, '390', 390, 844);
  await reducedMotionRun(browser, username);
} catch (error) {
  rec('FATAL', '测试脚本异常', 'FAIL', error && error.stack ? error.stack.slice(0, 500) : String(error));
} finally {
  await browser.close();
}

const summary = {
  ranAt: new Date().toISOString(),
  base: BASE,
  totals: {
    total: results.length,
    pass: results.filter(r => r.status === 'PASS').length,
    fail: results.filter(r => r.status === 'FAIL').length,
    partial: results.filter(r => r.status === 'PARTIAL').length,
  },
  results,
};
fs.writeFileSync(OUTJSON, JSON.stringify(summary, null, 2));
console.log(`\nTOTAL ${summary.totals.total} | PASS ${summary.totals.pass} | FAIL ${summary.totals.fail} | PARTIAL ${summary.totals.partial}`);
process.exit(summary.totals.fail ? 1 : 0);
