// P12 四阶段学习端截图采集（仅 Web；使用隔离 QA 学生，不修改业务数据）。
import {createRequire} from 'node:module';
import {readFileSync,mkdirSync} from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const require=createRequire(import.meta.url);
const here=path.dirname(fileURLToPath(import.meta.url));
const root=path.resolve(here,'..','..');
const SHOTS=path.join(root,'docs','acceptance','P12','screenshots');mkdirSync(SHOTS,{recursive:true});
let pw;for(const c of [process.env.WORDFLOW_PLAYWRIGHT,'playwright','C:/Users/wdx/node_modules/playwright',path.join(root,'node_modules','playwright')].filter(Boolean)){try{const m=require(c);if(m.chromium){pw=m;break}}catch{}}
if(!pw)throw new Error('playwright not found');
const PASSWORD=process.env.WF_QA_PASSWORD;if(!PASSWORD)throw new Error('missing WF_QA_PASSWORD');
const state=JSON.parse(readFileSync(path.join(root,'wordflow-backend','_p10_qa_state.json'),'utf8'));
const acct=state.runs[process.env.WF_RUN||'p12a'].accounts.student;
const BASE=process.env.WF_BASE||'http://127.0.0.1:4173';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const browser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox']});
try{
  const ctx=await browser.newContext({viewport:{width:1280,height:960},locale:'zh-CN'});
  const page=await ctx.newPage();
  await page.goto(BASE+'/login',{waitUntil:'domcontentloaded'});
  await page.fill('input[name=username]',acct.username);await page.fill('input[name=password]',PASSWORD);
  await page.click('button.primary.full');await page.waitForURL('**/learn',{timeout:30000});
  await page.locator('main.wf-shell').waitFor({state:'visible',timeout:20000});
  await page.locator('[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible').first().click();
  await page.locator('[data-testid="tool-p12"]').waitFor({state:'visible',timeout:15000});
  await page.locator('[data-testid="tool-p12"]').click();
  await page.locator('.p12 [data-testid="p12-refresh"]').click();await sleep(700);
  await page.locator('[data-testid="p12-scene-p12-strong-wind"]').click();
  await page.locator('[data-testid="p12-masked"]').waitFor({state:'visible',timeout:10000});
  const ans={understand:'强风',recall:'strong wind',transfer:'strong wind',review:'strong wind'};
  for(const st of ['understand','recall','transfer','review']){
    await page.locator(`[data-testid="p12-stage-${st}"]`).click();await sleep(150);
    await page.locator('[data-testid="p12-answer-input"]').fill(ans[st]);
    await page.locator('[data-testid="p12-submit"]').click();
    await page.locator('[data-testid="p12-reveal"]').waitFor({state:'visible',timeout:12000});
    await page.waitForFunction(()=>{const img=document.querySelector('[data-testid="p12-image"]');return img&&img.complete&&img.naturalWidth>0},{timeout:12000}).catch(()=>{});
    await sleep(300);
    await page.screenshot({path:path.join(SHOTS,`p12-web-stage-${st}.png`)});
    console.log('captured',st);
  }
}finally{await browser.close().catch(()=>{})}