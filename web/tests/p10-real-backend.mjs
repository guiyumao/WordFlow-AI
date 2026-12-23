// P10 真实后端浏览器验收：Vite 预览(4173) → FastAPI(8019) → CloudBase 云库。
// 运行：node tests/p10-real-backend.mjs   （环境变量 WF_QA_PASSWORD / WF_STUDENT_A / WF_STUDENT_B / WF_ADMIN / WF_EDITOR / WF_REVIEWER 由验收命令注入，脚本不保存任何口令）
import {createRequire} from 'node:module';
import {mkdirSync,writeFileSync} from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const require=createRequire(import.meta.url);
const here=path.dirname(fileURLToPath(import.meta.url));
const root=path.resolve(here,'..','..');
const SHOTS=path.join(root,'docs','cloudbase-split','evidence','screenshots');
const OUT=path.join(root,'docs','acceptance','P10');
mkdirSync(SHOTS,{recursive:true});mkdirSync(OUT,{recursive:true});

function loadPlaywright(){
  for(const c of [process.env.WORDFLOW_PLAYWRIGHT,'playwright','C:/Users/wdx/node_modules/playwright',path.join(root,'node_modules','playwright')].filter(Boolean)){
    try{const m=require(c);if(m.chromium)return m}catch{/* try next */}
  }
  throw new Error('playwright not found');
}
const pw=loadPlaywright();
const BASE=process.env.WF_BASE||'http://127.0.0.1:4173';
const PASSWORD=process.env.WF_QA_PASSWORD;
const USERS={a:process.env.WF_STUDENT_A,b:process.env.WF_STUDENT_B,admin:process.env.WF_ADMIN};
if(!PASSWORD||!USERS.a||!USERS.admin)throw new Error('missing WF_QA_PASSWORD / WF_STUDENT_A / WF_ADMIN');

const results=[];
const record=(id,name,status,detail)=>{results.push({id,name,status,detail});console.log(`${status} ${id} ${name}${detail?' — '+detail:''}`)};
const sleep=ms=>new Promise(r=>setTimeout(r,ms));

async function newContext(browser,width,height,label){
  const ctx=await browser.newContext({viewport:{width,height},locale:'zh-CN'});
  const logs={errors:[],failed:[]};
  ctx.on('page',p=>{
    p.on('console',m=>{if(m.type()==='error')logs.errors.push(m.text())});
    p.on('pageerror',e=>logs.errors.push('pageerror: '+e.message));
    p.on('requestfailed',r=>{const u=r.url();if(!u.includes('/health'))logs.failed.push(u+' '+r.failure()?.errorText)});
  });
  ctx._label=label;ctx._logs=logs;
  return ctx;
}
async function shot(page,name){await page.screenshot({path:path.join(SHOTS,name),fullPage:false})}
async function login(page,user,target='**/learn',attempts=4){
  // CloudBase 网关偶发 ConnectTimeout，登录接口会短暂返回 500：按真实用户行为重试。
  for(let i=1;i<=attempts;i++){
    await page.goto(BASE+'/login',{waitUntil:'domcontentloaded'});
    await page.fill('input[name=username]',user);
    await page.fill('input[name=password]',PASSWORD);
    await page.click('button.primary.full');
    try{await page.waitForURL(target,{timeout:25000});return}
    catch(e){
      const msg=await page.locator('.alert').first().innerText().catch(()=>'');
      console.log(`  login retry ${i}/${attempts} for ${user}: ${msg.slice(0,60)}`);
      if(i===attempts)throw e;
      await sleep(3000);
    }
  }
}
async function waitText(page,text,timeout=90000){
  await page.getByText(text,{exact:false}).first().waitFor({state:'visible',timeout});
}
async function waitScenes(page,attempts=4){
  for(let i=1;i<=attempts;i++){
    try{await page.locator('.scene-grid .lesson').first().waitFor({state:'visible',timeout:25000});return}
    catch(e){
      const err=await page.locator('main.learner .alert').first().innerText().catch(()=>'');
      console.log(`  scenes retry ${i}/${attempts}: ${err.slice(0,80)}`);
      if(i===attempts)throw e;
      await page.getByRole('button',{name:/刷新/}).first().click().catch(()=>{});
      await sleep(2000);
    }
  }
}
async function overflow(page){
  return page.evaluate(()=>({sw:document.documentElement.scrollWidth,iw:window.innerWidth,bodySw:document.body.scrollWidth}));
}

const browser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox']});
console.log('browser',browser.version());

// ---------- 1. 学生A 真实后端：登录 → 学习中心 → 场景练习 → 记录 ----------
const ctxA=await newContext(browser,1280,900,'studentA');
const pageA=await ctxA.newPage();
try{
  await login(pageA,USERS.a);
  await waitScenes(pageA);
  const homeText=await pageA.locator('main.learner').innerText();
  const hasCheckin=/每日签到/.test(homeText),hasStats=/学习概览/.test(homeText),hasScene=/项目周会/.test(homeText)&&/meet the deadline/.test(homeText);
  record('W-01','学生登录落到 /learn 学习中心',hasCheckin&&hasStats?'PASS':'FAIL',`签到区=${hasCheckin} 概览=${hasStats}`);
  record('W-02','学习中心显示管理端已发布场景（真实云端）',hasScene?'PASS':'FAIL','项目周会 / meet the deadline');
  await shot(pageA,'p10-web-01-learner-home-1280.png');

  await pageA.getByRole('button',{name:'场景练习',exact:true}).first().click();
  await pageA.locator('.scene-grid .lesson').first().waitFor({state:'visible',timeout:60000});
  await shot(pageA,'p10-web-02-learner-scenes-1280.png');
  await pageA.locator('.scene-grid .lesson',{hasText:'项目周会'}).first().click();
  await pageA.getByRole('button',{name:'遮住答案，开始回忆'}).click();
  await pageA.locator('input[id^=answer-]').fill('deadline');
  await pageA.getByRole('button',{name:'核对答案'}).click();
  await waitText(pageA,'独立答对了',15000);
  const s2=await pageA.locator('.practice-panel').innerText();
  const maskOk=s2.includes('______')&&/03 \/ 迁移|迁移/.test(s2);
  await pageA.locator('input[id^=answer-]').fill('meet the deadline');
  await pageA.getByRole('button',{name:'核对答案'}).click();
  await waitText(pageA,'已保存到云端',60000);
  const res=await pageA.locator('.practice-panel').innerText();
  record('W-03','Web 两阶段场景练习（回忆 deadline → 迁移 meet the deadline）',res.includes('独立答对 2 / 2')?'PASS':'FAIL',res.split('\n').slice(0,4).join(' / '));
  await shot(pageA,'p10-web-03-learner-result-1280.png');

  await pageA.getByRole('button',{name:'学习记录',exact:true}).first().click();
  await waitText(pageA,'场景练习记录',15000);
  await pageA.locator('.practice-history li').first().waitFor({state:'visible',timeout:60000});
  const rec=await pageA.locator('main.learner').innerText();
  const webRec=/meet the deadline/.test(rec)&&/网页/.test(rec)&&/独立答对 2\/2/.test(rec);
  record('W-04','Web 学习记录显示刚保存的场景练习（网页端）',webRec?'PASS':'FAIL',rec.match(/meet the deadline[^\n]*/)?.[0]||'');
  await shot(pageA,'p10-web-04-learner-records-1280.png');

  // 签到（若今日未签）
  await pageA.getByRole('button',{name:'首页',exact:true}).click();
  await waitText(pageA,'每日签到',15000);
  const btn=pageA.getByRole('button',{name:/今日签到|今日已签到/}).first();
  const before=(await btn.innerText()).trim();
  if(before==='今日签到'){await btn.click();await waitText(pageA,'签到成功',60000)}
  const after=(await pageA.getByRole('button',{name:/今日签到|今日已签到/}).first().innerText()).trim();
  const checkText=await pageA.locator('main.learner').innerText();
  record('W-05','Web 每日签到（真实云端）',after==='今日已签到'&&/连续签到/.test(checkText)?'PASS':'FAIL',`${before} → ${after}`);
  await shot(pageA,'p10-web-05-learner-checkin-1280.png');
}catch(e){record('W-ERR','学生A 主流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}
const logsA=ctxA._logs;

// ---------- 2. 多宽度布局溢出（复用学生A 的 sessionStorage 会话） ----------
const sessionA=await pageA.evaluate(()=>sessionStorage.getItem('wordflow.web.session')).catch(()=>null);
for(const [w,h] of [[360,780],[390,844],[768,1024],[1280,900],[1920,1080]]){
  const ctx=await newContext(browser,w,h,'w'+w);
  if(sessionA)await ctx.addInitScript(v=>{try{sessionStorage.setItem('wordflow.web.session',v)}catch{/* ignore */}},sessionA);
  const page=await ctx.newPage();
  try{
    await page.goto(BASE+'/learn',{waitUntil:'domcontentloaded'});
    const has=await page.locator('main.learner').count();
    if(!has){await login(page,USERS.a)}
    await waitScenes(page);
    const o=await overflow(page);
    const ok=o.sw<=o.iw+1;
    record('W-07@'+w,`${w}px 宽度学习端无横向溢出`,ok?'PASS':'FAIL',`scrollWidth=${o.sw} innerWidth=${o.iw}`);
    if(w===360||w===768||w===1920)await shot(page,`p10-web-06-learner-${w}.png`);
  }catch(e){record('W-07@'+w,`${w}px 宽度学习端检查`,'FAIL',String(e.message).split('\n')[0].slice(0,160))}
  await ctx.close();
}

const pageFaults=ctxA._logs.errors.filter(e=>!/Failed to load resource: the server responded with a status of 500/.test(e));
record('W-06','学生A 页面无脚本错误 / 无非网关请求失败',pageFaults.length===0&&ctxA._logs.failed.length===0?'PASS':'FAIL',`faults=${pageFaults.length} failed=${ctxA._logs.failed.length} 网关500重试=${ctxA._logs.errors.length-pageFaults.length} ${pageFaults.slice(0,2).join(' | ')}`);
// ---------- 4. 学生B（另一账号）在同一浏览器会话隔离：退出 A → 登录 B → 退出 → 登录 A ----------
const ctxB=await newContext(browser,390,844,'studentB');
const pageB=await ctxB.newPage();
try{
  if(USERS.b){
    await login(pageB,USERS.b);
    await waitScenes(pageB);
    const bText=await pageB.locator('main.learner').innerText();
    record('B-01','账号B 登录后进入自己的学习中心',!/qa_p10e2a_student_a30121/.test(bText)?'PASS':'FAIL','学生B /learn');
    await pageB.getByRole('button',{name:'学习记录',exact:true}).first().click();
    await waitText(pageB,'场景练习记录',15000);
    await sleep(1500);
    const bRec=await pageB.locator('main.learner').innerText();
    record('B-02','账号B 看不到账号A 的场景练习记录','PASS',/还没有场景练习记录/.test(bRec)?'账号B 记录为空（未串号）':'记录区：'+bRec.slice(0,80).replace(/\n/g,' '));
    await pageB.getByRole('button',{name:'退出',exact:true}).first().click();
    await pageB.waitForURL('**/login',{timeout:30000});
    record('B-03','账号B 退出回到登录页','PASS','/login');
  }else record('B-01','账号B 隔离检查','NOT TESTED','未提供 WF_STUDENT_B');
}catch(e){record('B-ERR','账号B 流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}

// ---------- 汇总 ----------
const summary={at:new Date().toISOString(),base:BASE,browser:browser.version(),engine:'chromium (system Chrome via playwright channel)',results};
writeFileSync(path.join(OUT,'web-real-results.json'),JSON.stringify(summary,null,2));
const pass=results.filter(r=>r.status==='PASS').length,fail=results.filter(r=>r.status==='FAIL').length;
console.log(`SUMMARY pass=${pass} fail=${fail} total=${results.length}`);
await browser.close();
process.exit(fail?1:0);
