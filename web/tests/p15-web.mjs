// P15 Web 生产构建验收：真实 Chromium、桌面/手机尺寸、离线错误、弱网延迟、注销清理、静态缓存头观察。
// 用法：WF_BASE=http://127.0.0.1:4178 WF_API=http://127.0.0.1:8038 WF_CLIENT_TOKEN=... node tests/p15-web.mjs
import {createRequire} from 'node:module';
import {mkdirSync, writeFileSync} from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const require=createRequire(import.meta.url);
const here=path.dirname(fileURLToPath(import.meta.url));
const root=path.resolve(here,'..','..');
const OUT=path.join(root,'docs','acceptance','P15');
const SHOTS=path.join(OUT,'screenshots');
mkdirSync(SHOTS,{recursive:true});
function loadPlaywright(){for(const c of [process.env.WORDFLOW_PLAYWRIGHT,'playwright','C:/Users/wdx/node_modules/playwright',path.join(root,'node_modules','playwright')].filter(Boolean)){try{const m=require(c);if(m.chromium)return m}catch{}}throw new Error('playwright not found')}
const {chromium}=loadPlaywright();
const BASE=process.env.WF_BASE||'http://127.0.0.1:4178';
const API=process.env.WF_API||'http://127.0.0.1:8038';
const CT=process.env.WF_CLIENT_TOKEN||'';
const PASSWORD='P15!WebSecure#2026';
const results=[];const rec=(id,status,detail='')=>{results.push({id,status,detail});console.log(`${status} ${id} ${detail}`)};
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
async function api(pathname,opts={}){const h={Accept:'application/json',...(opts.body!==undefined?{'Content-Type':'application/json'}:{}),'X-Client-Token':CT};const r=await fetch(API+'/api/v1'+pathname,{method:opts.method||'GET',headers:h,body:opts.body!==undefined?JSON.stringify(opts.body):undefined});const t=await r.text();let j;try{j=JSON.parse(t)}catch{throw new Error('non-json '+r.status+' '+t.slice(0,120))}if(!r.ok||j.code!==0)throw new Error(j.message||r.status);return j.data}
const browser=await chromium.launch({headless:true, executablePath: process.env.WF_CHROME||'C:/Program Files/Google/Chrome/Application/chrome.exe', args:['--no-sandbox']});
const ctx=await browser.newContext({viewport:{width:1366,height:768},locale:'zh-CN'});
const page=await ctx.newPage();
const pageErrors=[];const consoleErrors=[];
page.on('pageerror',e=>pageErrors.push(String(e)));
page.on('console',m=>{if(m.type()==='error')consoleErrors.push(m.text())});
const username='p15web_'+Math.random().toString(36).slice(2,10);
try{
  await api('/auth/register',{method:'POST',body:{username,password:PASSWORD,device:{device_id:'p15-web-device',device_name:'p15-web',platform:'web',app_version:'1.7.2'}}});
  await page.goto(BASE+'/login',{waitUntil:'networkidle'});
  await page.screenshot({path:path.join(SHOTS,'p15-web-login-desktop.png')});
  rec('P15-14-login-desktop','PASS','1366x768 登录页加载并截图');

  // 离线登录应显示错误、保留表单
  await ctx.setOffline(true);
  await page.fill('input[name="username"]',username);
  await page.fill('input[name="password"]',PASSWORD);
  await page.click('button.primary.full');
  await page.waitForSelector('.alert',{timeout:10000});
  const offlineMsg=await page.textContent('.alert');
  await page.screenshot({path:path.join(SHOTS,'p15-web-offline.png')});
  const offlineOk=!!offlineMsg && (await page.inputValue('input[name="username"]'))===username;
  rec('P15-14-offline',offlineOk?'PASS':'FAIL',`离线提示=${(offlineMsg||'').slice(0,60)} 表单保留=${offlineOk}`);
  await ctx.setOffline(false);

  // 弱网：登录请求延迟 1.8s，期间按钮应显示正在连接
  let delayed=false;
  await page.route('**/api/v1/auth/login',async route=>{delayed=true;await sleep(1800);await route.continue()});
  await page.click('button.primary.full');
  await sleep(350);
  const busyText=await page.textContent('button.primary.full');
  await page.waitForSelector('main.wf-shell',{timeout:15000});
  const tokenInStorage=await page.evaluate(()=>sessionStorage.getItem('wordflow.web.session'));
  const weakOk=delayed && /正在连接/.test(busyText||'') && !!tokenInStorage;
  rec('P15-14-weak-network',weakOk?'PASS':'FAIL',`延迟请求=${delayed} 按钮=${busyText} 登录后token存在=${!!tokenInStorage}`);
  await page.unroute('**/api/v1/auth/login');
  await page.waitForTimeout(800);
  await page.screenshot({path:path.join(SHOTS,'p15-web-learner-desktop.png')});
  const bodyText=await page.textContent('body');
  rec('P15-14-learner-desktop',/退出/.test(bodyText||'')?'PASS':'FAIL','登录后进入学习中心并截图');

  // 注销清理 sessionStorage 与令牌
  await page.click('[data-testid="rail-signout"]');
  await page.waitForSelector('form.login-card',{timeout:10000});
  const afterLogout=await page.evaluate(()=>sessionStorage.getItem('wordflow.web.session'));
  const logoutOk=afterLogout===null;
  rec('P15-11-web-logout',logoutOk?'PASS':'FAIL',`sessionStorage 清理=${logoutOk}`);

  // 移动端 390x844
  await page.setViewportSize({width:390,height:844});
  await page.goto(BASE+'/login',{waitUntil:'networkidle'});
  const overflow=await page.evaluate(()=>document.documentElement.scrollWidth>document.documentElement.clientWidth+1);
  await page.screenshot({path:path.join(SHOTS,'p15-web-mobile-390.png'),fullPage:false});
  rec('P15-14-mobile',overflow?'FAIL':'PASS',`390x844 横向溢出=${overflow}`);

  // 首屏资源缓存头观察
  const html=await fetch(BASE+'/');const htmlText=await html.text();
  const m=htmlText.match(/src="(\/assets\/[^"]+\.js)"/);
  const assetPath=m?m[1]:null;
  const assetRes=assetPath?await fetch(BASE+assetPath):null;
  const ac=assetRes?(assetRes.headers.get('cache-control')||'none'):'n/a';
  const cacheOk=!!assetPath && /immutable|max-age=\d{5,}/i.test(ac);
  rec('P15-14-cache-headers',cacheOk?'PASS':'FAIL',`html_cache=${html.headers.get('cache-control')||'none'} asset=${assetPath||'n/a'} asset_cache=${ac}`);
  rec('P15-14-console',pageErrors.length===0?'PASS':'FAIL',`pageerrors=${pageErrors.length} console_errors=${consoleErrors.length} ${consoleErrors.slice(0,2).join(' | ')}`);
}catch(e){
  rec('P15-14-script','FAIL',String(e&&e.stack||e).slice(0,400));
}finally{
  await browser.close();
  writeFileSync(path.join(OUT,'web-browser-results.json'),JSON.stringify({base:BASE,api:API,generated_at:new Date().toISOString(),results,pageErrors,consoleErrors},null,2));
}
const fails=results.filter(r=>r.status==='FAIL');
process.exitCode=fails.length?1:0;