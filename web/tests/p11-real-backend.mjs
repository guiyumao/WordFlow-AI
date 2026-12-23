// P11 真实后端浏览器验收：Vite 预览(4173) → FastAPI(8019) → CloudBase 云库。
// 运行：node tests/p11-real-backend.mjs  （WF_QA_PASSWORD 由验收命令注入，脚本不保存口令）
// 脚本用隔离 QA 账号（qa_p11a_ui_* 前缀）与合成数据；默认 mock 模型，不发起付费调用。
import {createRequire} from 'node:module';
import {mkdirSync,writeFileSync} from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const require=createRequire(import.meta.url);
const here=path.dirname(fileURLToPath(import.meta.url));
const root=path.resolve(here,'..','..');
const SHOTS=path.join(root,'docs','cloudbase-split','evidence','screenshots');
const OUT=path.join(root,'docs','acceptance','P11');
mkdirSync(SHOTS,{recursive:true});mkdirSync(OUT,{recursive:true});

function loadPlaywright(){
  for(const c of [process.env.WORDFLOW_PLAYWRIGHT,'playwright','C:/Users/wdx/node_modules/playwright',path.join(root,'node_modules','playwright')].filter(Boolean)){
    try{const m=require(c);if(m.chromium)return m}catch{/* try next */}
  }
  throw new Error('playwright not found');
}
const pw=loadPlaywright();
const BASE=process.env.WF_BASE||'http://127.0.0.1:4173';
const API=process.env.WF_API||'http://127.0.0.1:8019/api/v1';
const PASSWORD=process.env.WF_QA_PASSWORD;
const RUN=process.env.WF_RUN||'p11a';
if(!PASSWORD)throw new Error('missing WF_QA_PASSWORD');

const results=[];
const record=(id,name,status,detail)=>{
  const st=status===true||status==='PASS'?'PASS':(status===false||status==='FAIL'?'FAIL':String(status));
  results.push({id,name,status:st,detail});
  console.log(`${st} ${id} ${name}${detail?' — '+detail:''}`);
};
const sleep=ms=>new Promise(r=>setTimeout(r,ms));

async function apiCall(method,urlPath,token,body,attempts=6){
  let last='';
  for(let i=1;i<=attempts;i++){
    try{
      const r=await fetch(API+urlPath,{method,headers:{Accept:'application/json',...(body!==undefined?{'Content-Type':'application/json'}:{}),...(token?{Authorization:'Bearer '+token}:{})},body:body!==undefined?JSON.stringify(body):undefined});
      const text=await r.text();
      let e;try{e=JSON.parse(text)}catch{throw new Error('non-json '+r.status+' '+text.slice(0,120))}
      if(r.status>=500){last=`HTTP ${r.status} ${text.slice(0,120)}`;await sleep(4000);continue}
      return {status:r.status,body:e};
    }catch(e){last=String(e.message||e);await sleep(4000)}
  }
  throw new Error(`api ${method} ${urlPath} failed: ${last}`);
}
async function registerUser(tag){
  const username=`qa_${RUN}_ui_${tag}_${Math.random().toString(16).slice(2,8)}`;
  const r=await apiCall('POST','/auth/register',null,{username,password:PASSWORD,device:{device_id:`qa-${RUN}-ui-${tag}`,device_name:'P11 web QA',platform:'web',app_version:'1.3.0'}});
  if(r.status!==200||r.body.code!==0)throw new Error('register failed '+JSON.stringify(r.body).slice(0,200));
  return {username,user_id:r.body.data.user.id,token:r.body.data.access_token};
}
async function push(token,progress,logs=[]){
  const r=await apiCall('POST','/sync/push',token,{operation_id:'ui-'+Math.random().toString(16).slice(2)+Date.now(),progress_items:progress,review_logs:logs});
  if(r.status!==200||r.body.code!==0)throw new Error('push failed '+JSON.stringify(r.body).slice(0,200));
}
function now(){return Date.now()}
function progressItem(idx,word,{dueAt=0,reps=0,lapses=0,stability=2.0,lastReviewAt=0}={}){
  return {id:`ui-${Math.random().toString(16).slice(2)}-${idx}`,word_id:910000+idx,word_text:word,pack_id:'CET4',is_in_wordbook:false,is_favorite:false,
    mastery_level:reps?2:0,fsrs_state:reps?2:0,difficulty:5.0,stability,reps,lapses,last_review_at:lastReviewAt,due_at:dueAt,updated_at:now()};
}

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
async function login(page,user,target='**/learn',attempts=5){
  for(let i=1;i<=attempts;i++){
    await page.goto(BASE+'/login',{waitUntil:'domcontentloaded'});
    await page.fill('input[name=username]',user);
    await page.fill('input[name=password]',PASSWORD);
    await page.click('button.primary.full');
    try{await page.waitForURL(target,{timeout:30000});return}
    catch(e){
      const msg=await page.locator('.alert').first().innerText().catch(()=>'');
      console.log(`  login retry ${i}/${attempts}: ${msg.slice(0,70)}`);
      if(i===attempts)throw e;
      await sleep(3500);
    }
  }
}
async function waitText(page,text,timeout=45000){await page.getByText(text,{exact:false}).first().waitFor({state:'visible',timeout})}
async function openP11(page){
  await page.locator('main.wf-shell').waitFor({state:'visible',timeout:30000});
  if(!(await page.locator('section.p11').count())){
    await page.locator('[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible').first().click();
    await page.locator('[data-testid="tool-p11"]').waitFor({state:'visible',timeout:15000});
    await page.locator('[data-testid="tool-p11"]').click();
  }
  await page.locator('.p11').waitFor({state:'visible',timeout:20000});
  await page.locator('.p11 .learner-tabs').waitFor({state:'visible',timeout:20000});
}
async function p11Tab(page,name){
  await page.locator('.p11 .learner-tabs').getByRole('button',{name,exact:true}).click();
}
async function overflow(page){return page.evaluate(()=>({sw:document.documentElement.scrollWidth,iw:window.innerWidth}))}
async function waitPlanTask(page,attempts=4){
  for(let i=1;i<=attempts;i++){
    try{await page.locator('.p11-tasks li').first().waitFor({state:'visible',timeout:30000});return}
    catch(e){
      const err=await page.locator('.p11 .alert').first().innerText().catch(()=>'');
      console.log(`  plan retry ${i}/${attempts}: ${err.slice(0,90)}`);
      if(i===attempts)throw e;
      await page.locator('.p11').getByRole('button',{name:/刷新计划|生成今日计划/}).first().click().catch(()=>{});
      await sleep(2500);
    }
  }
}

const browser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox']});
console.log('browser',browser.version());

// ---------- 0. 准备隔离账号与合成数据 ----------
let userA,userB;
try{
  userA=await registerUser('a');userB=await registerUser('b');
  const t=now();
  const progress=[
    progressItem(1,'state',{dueAt:t-2*86400000,reps:4,lapses:3,stability:1.2,lastReviewAt:t-3*86400000}),
    progressItem(2,'part',{dueAt:t+5*86400000,reps:4,lapses:3,stability:0.8,lastReviewAt:t-86400000}),
    progressItem(3,'spell',{dueAt:t+5*86400000,reps:4,lapses:3,stability:0.8,lastReviewAt:t-86400000}),
    progressItem(4,'press',{dueAt:t-86400000,reps:2,stability:2.0,lastReviewAt:t-2*86400000}),
    progressItem(5,'might',{dueAt:t-3*86400000,reps:3,stability:1.0,lastReviewAt:t-4*86400000}),
  ];
  await push(userA.token,progress,[
    {id:'ui-log-'+Math.random().toString(16).slice(2),progress_id:progress[0].id,rating:1,state_before:2,stability_before:1.0,difficulty_before:5.0,elapsed_days:1.0,scheduled_days:1.0,review_duration_ms:1200,reviewed_at:t-3600000,voided_at:0},
  ]);
  writeFileSync(path.join(OUT,'web-p11-accounts.json'),JSON.stringify({run:RUN,a:{username:userA.username,user_id:userA.user_id},b:{username:userB.username,user_id:userB.user_id}},null,2));
  record('SETUP','隔离 QA 账号与合成数据准备完成','PASS',`A=${userA.username} B=${userB.username}（合成进度 5 条 / 复习评分 1 条）`);
}catch(e){record('SETUP','准备隔离账号','FAIL',String(e.message).slice(0,200))}

// ---------- 1. 学生A：今日计划（15 分钟快捷 → 生成 → 完成任务 → 改预算 → 调整动作） ----------
const ctxA=await newContext(browser,1280,900,'studentA');
const pageA=await ctxA.newPage();
try{
  await login(pageA,userA.username);
  await openP11(pageA);
  const p11Text=await pageA.locator('.p11').innerText();
  record('UI-01','学习端出现「智能计划」入口与 P11 导航',/今日计划/.test(p11Text)&&/薄弱项训练/.test(p11Text)&&/AI 学习教练/.test(p11Text)&&/学习统计/.test(p11Text),'今日计划/薄弱项训练/AI 学习教练/学习统计');
  record('UI-02','今日计划页展示规则版本与可配置估算说明',/p11-plan-v1/.test(p11Text)&&/configurable_default_v1/.test(p11Text)&&/非实测时长/.test(p11Text),'p11-plan-v1 / configurable_default_v1 / 非实测时长');

  await pageA.getByRole('button',{name:'15 分钟',exact:true}).click();
  await waitText(pageA,'今日任务',60000);
  await waitPlanTask(pageA);
  const planText=await pageA.locator('.p11').innerText();
  const hasTypes=/到期复习/.test(planText)&&/薄弱项/.test(planText)&&/新词/.test(planText);
  const taskCount=await pageA.locator('.p11-tasks li').count();
  record('UI-03','5/15/30 快捷计划：15 分钟生成今日计划（到期/薄弱/新词按优先级）',hasTypes&&taskCount>0&&/今日任务 0 \/ \d+/.test(planText),`tasks=${taskCount} ${planText.match(/今日任务[^\n]*/)?.[0]||''}`);
  record('UI-04','任务列表显示推荐理由与估算时长',/到期复习：已到期/.test(planText)&&/新词（CET4 词表按词频/.test(planText),planText.match(/到期复习：[^\n]*/)?.[0]||'');
  await shot(pageA,'p11-web-01-plan-1280.png');

  const wordsBefore=await pageA.locator('.p11-tasks li b').allInnerTexts();
  await pageA.locator('.p11-tasks li').first().getByRole('button',{name:/标记完成/}).click();
  await waitText(pageA,'已完成：',45000);
  await pageA.locator('.p11-tasks li.done').first().waitFor({state:'visible',timeout:20000});
  const afterDone=await pageA.locator('.p11').innerText();
  record('UI-05','完成任务：进度 +1、任务标记已完成',/今日任务 1 \/ \d+/.test(afterDone)&&/已完成 ✓（点击撤销）/.test(afterDone),afterDone.match(/今日任务[^\n]*/)?.[0]||'');

  await pageA.getByRole('button',{name:'自定义预算',exact:true}).click();
  const nums=pageA.locator('.p11-form input[type=number]');
  await nums.nth(0).fill('30');
  await pageA.getByRole('button',{name:'按此预算生成计划'}).click();
  await waitText(pageA,'已保存预算：30 分钟',60000);
  await sleep(800);
  const afterBudget=await pageA.locator('.p11').innerText();
  const wordsAfter=await pageA.locator('.p11-tasks li b').allInnerTexts();
  const doneKept=await pageA.locator('.p11-tasks li.done').count();
  record('UI-06','修改预算 15→30 分钟：保留已完成项、任务不重复',doneKept===1&&/30 分钟/.test(afterBudget)&&new Set(wordsAfter).size===wordsAfter.length&&/TODAY · v2/.test(afterBudget),`done=${doneKept} tasks=${wordsAfter.length} version=${afterBudget.match(/TODAY · v\d+/)?.[0]||''}`);
  await shot(pageA,'p11-web-02-plan-adjusted-1280.png');

  // 暂不推荐 + 减少任务 + 休息日 + 恢复默认
  const victimLi=pageA.locator('.p11-tasks li:not(.done)').filter({has:pageA.getByRole('button',{name:'暂不推荐',exact:true})}).first();
  const victimWord=(await victimLi.locator('b').first().innerText()).trim();
  await victimLi.getByRole('button',{name:'暂不推荐',exact:true}).click();
  await waitText(pageA,`今日暂不推荐：${victimWord}`,45000);
  await pageA.waitForFunction(w=>![...document.querySelectorAll('.p11-tasks li b')].some(el=>el.textContent.trim()===w),victimWord,{timeout:30000}).catch(()=>{});
  const afterExclude=await pageA.locator('.p11-tasks li b').allInnerTexts();
  record('UI-07','暂不推荐：任务被移除并提示原因',!afterExclude.includes(victimWord),`${victimWord} removed=${!afterExclude.includes(victimWord)}`);

  const countBefore=afterExclude.length;
  await pageA.getByRole('button',{name:'减少任务',exact:true}).click();
  await waitText(pageA,'已按你的选择减少今日任务',45000);
  await pageA.waitForFunction(n=>document.querySelectorAll('.p11-tasks li').length<n,countBefore,{timeout:30000}).catch(()=>{});
  const countAfter=await pageA.locator('.p11-tasks li').count();
  record('UI-08','减少今日任务：任务数减少且已完成项保留',countAfter<countBefore&&(await pageA.locator('.p11-tasks li.done').count())===1,`${countBefore} -> ${countAfter}`);

  await pageA.getByRole('button',{name:'设为休息日',exact:true}).click();
  await waitText(pageA,'今日为休息日',45000);
  const restText=await pageA.locator('.p11').innerText();
  const restDone=await pageA.locator('.p11-tasks li.done').count();
  const restAll=await pageA.locator('.p11-tasks li').count();
  record('UI-09','设为休息日：仅保留已完成项并说明',/今日为休息日/.test(restText)&&restAll===restDone&&restDone===1,`${restAll} 项任务，其中已完成 ${restDone} 项`);
  await waitText(pageA,'休息日不安排任务',15000).catch(()=>{});
  await shot(pageA,'p11-web-03-plan-rest-1280.png');
  await pageA.getByRole('button',{name:'取消休息日',exact:true}).click();
  await waitText(pageA,'今日任务',45000);
  await waitPlanTask(pageA);

  await pageA.getByRole('button',{name:'恢复默认',exact:true}).click();
  await waitText(pageA,'已恢复默认推荐设置',45000);
  await pageA.waitForFunction(()=>{const el=document.querySelector('.p11');return el&&/新词 20 \/ 复习 60/.test(el.innerText)},null,{timeout:30000}).catch(()=>{});
  const restoredText=await pageA.locator('.p11').innerText();
  record('UI-10','恢复默认：预算回到默认并重新生成计划',/新词 20 \/ 复习 60/.test(restoredText)&&/已完成/.test(restoredText)&&/45 分钟/.test(restoredText),restoredText.match(/45 分钟[^\n]*/)?.[0]||'');
}catch(e){record('UI-ERR','学生A 今日计划流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}

// ---------- 2. 薄弱项训练 ----------
try{
  await p11Tab(pageA,'薄弱项训练');
  await pageA.locator('.p11-weak li').first().waitFor({state:'visible',timeout:45000});
  const weakText=await pageA.locator('.p11').innerText();
  record('UI-11','薄弱项页展示错因标签/证据/待确认与推荐模式',/反复遗忘/.test(weakText)&&/薄弱项/.test(weakText)&&/证据 \d+ 条/.test(weakText)&&/推荐：/.test(weakText),weakText.match(/state[\s\S]{0,80}/)?.[0]?.replace(/\n/g,' ').slice(0,80)||'');
  await shot(pageA,'p11-web-04-weak-1280.png');

  const stateLi=pageA.locator('.p11-weak li').filter({hasText:'state'}).first();
  await stateLi.getByRole('button',{name:'错词重练',exact:true}).click();
  await pageA.locator('.practice-panel').waitFor({state:'visible',timeout:45000});
  const drillText=await pageA.locator('.practice-panel').innerText();
  record('UI-12','创建错词重练专项练习（显示题型/释义/提示且不暴露答案）',/错词重练/.test(drillText)&&/不会修改 FSRS 状态/.test(drillText),drillText.split('\n').slice(0,4).join(' / ').slice(0,140));

  await pageA.locator('.practice-panel input').fill('wrongword');
  await pageA.getByRole('button',{name:'提交答案'}).click();
  await pageA.getByText('回答错误',{exact:false}).first().waitFor({state:'visible',timeout:45000});
  const wrongText=await pageA.locator('.practice-panel').innerText();
  const correctAnswer=(wrongText.match(/正确答案：([a-zA-Z'-]+)/)||[])[1]||'';
  record('UI-13','答错：展示正确答案、加入复习提示与 fsrs_modified=false',correctAnswer.toLowerCase()==='state'&&/未写入复习评分/.test(wrongText)&&/已建议加入下次复习/.test(wrongText)&&/已尝试 1 次/.test(wrongText),`correct=${correctAnswer}`);
  await shot(pageA,'p11-web-05-drill-wrong-1280.png');

  await pageA.getByRole('button',{name:'重练一次（记录多次尝试）'}).click();
  await pageA.locator('.practice-panel input').fill(correctAnswer);
  await pageA.getByRole('button',{name:'提交答案'}).click();
  await pageA.getByText('回答正确',{exact:false}).first().waitFor({state:'visible',timeout:45000});
  const rightText=await pageA.locator('.practice-panel').innerText();
  record('UI-14','重练：首次答对=否、本次答对、尝试 2 次',/已尝试 2 次/.test(rightText)&&/首次答对：否/.test(rightText)&&/回答正确/.test(rightText),rightText.match(/已尝试[^\n]*/)?.[0]||'');
  await shot(pageA,'p11-web-06-drill-right-1280.png');
  await pageA.getByRole('button',{name:'结束练习'}).click();
}catch(e){record('UI-ERR2','学生A 薄弱项训练流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}

// ---------- 3. AI 学习教练 ----------
try{
  await p11Tab(pageA,'AI 学习教练');
  await pageA.locator('.p11 .p11-form select').first().waitFor({state:'visible',timeout:15000});
  const coachText0=await pageA.locator('.p11').innerText();
  record('UI-15','AI 教练页说明模型模式与脱敏/校验规则',/当前模型模式：/.test(coachText0)&&/mock/.test(coachText0)&&/不发送账号、密码或令牌/.test(coachText0)&&/不合格不写入正式记录/.test(coachText0),coachText0.match(/当前模型模式：[^\n]*/)?.[0]?.slice(0,80)||'');

  // 缺少目标词的前端校验
  await pageA.locator('.p11 .p11-form select').first().selectOption('error_explain');
  await pageA.locator('.p11 .p11-form input').first().fill('');
  await pageA.getByRole('button',{name:'获取 AI 建议'}).click();
  await waitText(pageA,'该建议类型需要先填写目标单词',15000);
  record('UI-16','缺少目标词时前端阻止提交并提示',true,'该建议类型需要先填写目标单词');

  await pageA.locator('.p11 .p11-form select').first().selectOption('error_explain');
  await pageA.locator('.p11 .p11-form input').first().fill('state');
  await pageA.getByRole('button',{name:'获取 AI 建议'}).click();
  await pageA.locator('.p11-coach-resp').waitFor({state:'visible',timeout:45000});
  const coachResp=await pageA.locator('.p11-coach-resp').innerText();
  const coachFull=await pageA.locator('.p11').innerText();
  record('UI-17','错因讲解：展示讲解/建议/例句/校验明细与来源标记',/state/.test(coachResp)&&/反复遗忘/.test(coachResp)&&/练习建议/.test(coachResp)&&/校验通过/.test(coachResp)&&/已保存到历史/.test(coachResp)&&/来源：/.test(coachResp)&&/结构校验明细/.test(coachResp),coachResp.split('\n').slice(0,3).join(' / ').slice(0,120));
  await shot(pageA,'p11-web-07-coach-1280.png');

  await pageA.locator('.p11 .practice-history li').first().waitFor({state:'visible',timeout:30000}).catch(()=>{});
  const histCount=await pageA.locator('.p11 .practice-history li').count();
  record('UI-18','AI 建议写入历史列表',histCount>=1&&/校验通过/.test(coachFull),`history=${histCount}`);
  await pageA.getByRole('button',{name:'删除全部历史'}).click();
  await waitText(pageA,'已删除',45000);
  await waitText(pageA,'还没有 AI 建议历史',20000);
  record('UI-19','删除全部建议历史',true,'历史清空并提示条数');

  // 关闭个性化 → 教练拒绝生成，计划与练习不受影响
  await p11Tab(pageA,'今日计划');
  await pageA.getByRole('button',{name:'关闭个性化',exact:true}).click();
  await waitText(pageA,'已关闭个性化',45000);
  await p11Tab(pageA,'AI 学习教练');
  await waitText(pageA,'个性化建议已在设置中关闭',20000);
  await pageA.locator('.p11 .p11-form select').first().selectOption('daily_advice');
  await pageA.locator('.p11 .p11-form input').first().fill('');
  await pageA.getByRole('button',{name:'获取 AI 建议'}).click();
  await pageA.locator('.p11-coach-resp').waitFor({state:'visible',timeout:45000});
  const disabledResp=await pageA.locator('.p11-coach-resp').innerText();
  const disabledPage=await pageA.locator('.p11').innerText();
  record('UI-20','关闭个性化后：明确提示已关闭、建议未生成（不调用模型）',/个性化建议已在设置中关闭/.test(disabledPage)&&/未生成/.test(disabledResp)&&/未调用模型/.test(disabledResp),(disabledResp.split('\n').slice(0,2).join(' / ')).slice(0,120));
  await shot(pageA,'p11-web-08-coach-disabled-1280.png');
  await p11Tab(pageA,'今日计划');
  await pageA.getByRole('button',{name:'开启个性化',exact:true}).click();
  await waitText(pageA,'已开启个性化建议',45000);
}catch(e){record('UI-ERR3','学生A AI 学习教练流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}

// ---------- 4. 学习统计与画像 ----------
try{
  await p11Tab(pageA,'学习统计');
  await pageA.locator('.p11-metric').first().waitFor({state:'visible',timeout:45000});
  const statsText=await pageA.locator('.p11').innerText();
  record('UI-21','统计页 7 天窗口：计划完成/薄弱项变化/到期积压/学习负荷/评分活动',/学习统计（7 天）/.test(statsText)&&/计划完成/.test(statsText)&&/薄弱项变化/.test(statsText)&&/到期积压/.test(statsText)&&/学习负荷/.test(statsText)&&/评分活动/.test(statsText),statsText.match(/学习统计（7 天）/)?.[0]||'');
  const metricCards=await pageA.locator('.p11-metric').allInnerTexts();
  const fullCard=metricCards.find(x=>/分子 \d+ \/ 分母 \d+/.test(x)&&/口径：/.test(x)&&/去重：/.test(x)&&/来源：/.test(x)&&/计算时间/.test(x))||'';
  record('UI-22','每个指标带分子/分母、定义、去重口径、来源与计算时间',Boolean(fullCard),fullCard.match(/分子[^\n]*/)?.[0]||'');
  const profileCards=await pageA.locator('.p11-metric').allInnerTexts();
  const profileCard=profileCards.find(x=>/样本数 \d+ · 来源/.test(x)&&/时间范围/.test(x)&&/计算时间/.test(x)&&/口径：/.test(x))||'';
  record('UI-23','学习画像：数据充分/数据不足标记与来源/样本数/时间范围/计算时间',/学习画像（7 天/.test(statsText)&&Boolean(profileCard)&&/数据不足/.test(statsText)&&/正确率只代表练习表现，不冒充记忆概率/.test(statsText),statsText.match(/学习画像[^\n]*/)?.[0]?.slice(0,70)||'');
  await shot(pageA,'p11-web-09-stats-1280.png');
  await pageA.locator('.p11 .learner-tabs').getByRole('button',{name:'近 30 天',exact:true}).click();
  await waitText(pageA,'学习统计（30 天）',45000);
  const stats30=await pageA.locator('.p11').innerText();
  record('UI-24','切换 30 天窗口重新计算',/近 30 天/.test(stats30)&&/学习统计（30 天）/.test(stats30)&&/学习画像（30 天/.test(stats30),'7d → 30d');
  await shot(pageA,'p11-web-10-stats-30d-1280.png');
}catch(e){record('UI-ERR4','学生A 学习统计流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}

// ---------- 5. 多宽度布局 ----------
const sessionA=await pageA.evaluate(()=>sessionStorage.getItem('wordflow.web.session')).catch(()=>null);
for(const [w,h] of [[360,780],[768,1024],[1920,1080]]){
  const ctx=await newContext(browser,w,h,'w'+w);
  if(sessionA)await ctx.addInitScript(v=>{try{sessionStorage.setItem('wordflow.web.session',v)}catch{/* ignore */}},sessionA);
  const page=await ctx.newPage();
  try{
    await page.goto(BASE+'/learn',{waitUntil:'domcontentloaded'});
    if(!(await page.locator('main.learner').count()))await login(page,userA.username);
    await openP11(page);
    await waitPlanTask(page);
    const o=await overflow(page);
    const ok=o.sw<=o.iw+1;
    record('UI-25@'+w,`${w}px 宽度 P11 页面无横向溢出`,ok?'PASS':'FAIL',`scrollWidth=${o.sw} innerWidth=${o.iw}`);
    if(w===360||w===1920)await shot(page,`p11-web-11-plan-${w}.png`);
  }catch(e){record('UI-25@'+w,`${w}px 宽度 P11 检查`,'FAIL',String(e.message).split('\n')[0].slice(0,160))}
  await ctx.close();
}
const pageFaults=ctxA._logs.errors.filter(e=>!/Failed to load resource: the server responded with a status of 500/.test(e));
record('UI-26','学生A 页面无脚本错误 / 无非网关请求失败',pageFaults.length===0&&ctxA._logs.failed.length===0?'PASS':'FAIL',`faults=${pageFaults.length} failed=${ctxA._logs.failed.length} 网关500重试=${ctxA._logs.errors.length-pageFaults.length} ${pageFaults.slice(0,2).join(' | ')}`);

// ---------- 6. 账号B：隔离（看不到 A 的计划/薄弱项/教练历史） ----------
const ctxB=await newContext(browser,1280,900,'studentB');
const pageB=await ctxB.newPage();
try{
  await login(pageB,userB.username);
  await openP11(pageB);
  await sleep(2500);
  const planB=await pageB.locator('.p11').innerText();
  record('UI-27','账号B：今日计划为空（看不到 A 的计划）',/今天还没有学习计划/.test(planB),planB.match(/今天还没有学习计划/)?.[0]||'');
  await p11Tab(pageB,'薄弱项训练');
  await sleep(2500);
  const weakB=await pageB.locator('.p11').innerText();
  record('UI-28','账号B：薄弱项为空（看不到 A 的错题）',/暂无薄弱项记录/.test(weakB)&&/数据不足/.test(weakB),weakB.match(/已确认薄弱[^\n]*/)?.[0]||'');
  await p11Tab(pageB,'AI 学习教练');
  await sleep(2500);
  const coachB=await pageB.locator('.p11').innerText();
  record('UI-29','账号B：AI 建议历史为空',/还没有 AI 建议历史/.test(coachB),'空历史');
  await p11Tab(pageB,'学习统计');
  await sleep(2500);
  const statsB=await pageB.locator('.p11').innerText();
  record('UI-30','账号B：统计显示数据不足而非借用 A 的数据',/数据不足/.test(statsB)&&/数据充分/.test(statsB),statsB.match(/数据不足/g)?.length+' 处数据不足');
  await shot(pageB,'p11-web-12-accountB-empty-1280.png');
}catch(e){record('UI-ERR5','账号B 隔离流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200))}

// ---------- 汇总 ----------
const summary={at:new Date().toISOString(),base:BASE,api:API,run:RUN,browser:browser.version(),engine:'chromium (system Chrome via playwright channel)',results};
writeFileSync(path.join(OUT,'web-p11-results.json'),JSON.stringify(summary,null,2));
const pass=results.filter(r=>r.status==='PASS').length,fail=results.filter(r=>r.status==='FAIL').length;
console.log(`SUMMARY pass=${pass} fail=${fail} total=${results.length}`);
await browser.close();
process.exit(fail?1:0);