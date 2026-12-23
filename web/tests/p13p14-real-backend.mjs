// P13/P14 real browser + isolated local FastAPI acceptance (self-authored fixtures only).
// Usage: node tests/p13p14-real-backend.mjs
// Requires local backend :8020 (isolated SQLite + p13_data/p14_data), preview :4173, seeded QA accounts.
import {createRequire} from 'node:module';
import {mkdirSync,readFileSync,writeFileSync,existsSync} from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const require=createRequire(import.meta.url);
const here=path.dirname(fileURLToPath(import.meta.url));
const root=path.resolve(here,'..','..');
const OUT13=path.join(root,'docs','acceptance','P13');
const OUT14=path.join(root,'docs','acceptance','P14');
mkdirSync(path.join(OUT13,'screenshots'),{recursive:true});
mkdirSync(path.join(OUT14,'screenshots'),{recursive:true});
const SAMPLES=path.join(OUT13,'import-samples');
function loadPlaywright(){for(const c of [process.env.WORDFLOW_PLAYWRIGHT,'playwright','C:/Users/wdx/node_modules/playwright',path.join(root,'node_modules','playwright')].filter(Boolean)){try{const m=require(c);if(m.chromium)return m}catch{}}throw new Error('playwright not found')}
const pw=loadPlaywright();
const BASE=process.env.WF_BASE||'http://127.0.0.1:4173';
const API=process.env.WF_API||'http://127.0.0.1:8020/api/v1';
const seed=JSON.parse(readFileSync(process.env.WF_QA_ACCOUNTS||path.join(root,'wordflow-backend','_p13_qa_accounts.json'),'utf8'));
const PASSWORD=seed.password,accounts=seed.accounts;
const results=[];const record=(id,name,status,detail='')=>{results.push({id,name,status,detail});console.log(`${status} ${id} ${name}${detail?' — '+detail:''}`)};
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const shot=async(page,name)=>{await page.screenshot({path:name.startsWith('p14')?path.join(OUT14,'screenshots',name):path.join(OUT13,'screenshots',name)});};
function expect(cond,msg){if(!cond)throw new Error(msg||'assertion failed')}
async function apiCall(method,urlPath,token,body){
  const r=await fetch(API+urlPath,{method,headers:{Accept:'application/json',...(body!==undefined?{'Content-Type':'application/json'}:{}),...(token?{Authorization:'Bearer '+token}:{})},body:body!==undefined?JSON.stringify(body):undefined});
  const text=await r.text();let e;try{e=JSON.parse(text)}catch{throw new Error('non-json '+r.status+' '+text.slice(0,120))}
  if(!r.ok||e.code!==0){const er=new Error(e.message||`HTTP ${r.status}`);er.status=r.status;er.body=e;throw er}
  return e.data;
}
async function apiLogin(role){
  const a=accounts[role];
  const d=await apiCall('POST','/auth/login',null,{username:a.username,password:PASSWORD,device:{device_id:`qa-p13p14-${role}`,device_name:'P13P14 QA',platform:'web',app_version:'1.3.0'}});
  return {role,token:d.access_token,user:d.user};
}
const tok={};for(const r of Object.keys(accounts))tok[r]=await apiLogin(r);

const browser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream']});
async function makePage(){const ctx=await browser.newContext({viewport:{width:1320,height:980},locale:'zh-CN',acceptDownloads:true});const page=await ctx.newPage();const errs=[];page.on('pageerror',e=>errs.push(e.message));return {ctx,page,errs}}
async function uiLogin(page,role,target='**/learn'){
  await page.goto(BASE+'/login',{waitUntil:'domcontentloaded'});
  await page.fill('input[name=username]',accounts[role].username);await page.fill('input[name=password]',PASSWORD);
  await page.click('button.primary.full');await page.waitForURL(target,{timeout:30000});
  await page.locator('main.learner, main.admin').first().waitFor({state:'visible',timeout:20000});
}
/** Open a hosted legacy tool (P13/P14) through 我的 → tool-* entry; skips if already on that section after reload restore. */
async function openLegacy(page,tool,anchor){
  await page.locator('main.wf-shell').waitFor({state:'visible',timeout:20000});
  if(await page.locator(anchor).count())return;
  await page.locator('[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible').first().click();
  await page.locator(`[data-testid="tool-${tool}"]`).waitFor({state:'visible',timeout:15000});
  await page.locator(`[data-testid="tool-${tool}"]`).click();
  await page.locator(anchor).waitFor({state:'visible',timeout:15000});
}
async function step(id,name,fn){try{const d=await fn();record(id,name,'PASS',typeof d==='string'?d:'')}catch(e){record(id,name,'FAIL',String(e?.message||e).slice(0,400))}}
let editor,reviewer,student,other;

// ---------------- P13-01 admin imports ----------------
await step('P13-01a','管理端 JSON/PDF/DOCX 导入预览、修正、保存',async()=>{
  editor=await makePage();await uiLogin(editor.page,'editor','**/admin');
  const p=editor.page;await p.locator('[data-testid="p13-admin"]').waitFor({timeout:20000});await shot(p,'p13-admin-initial.png');
  const sec=p.locator('[data-testid="p13admin-import"]');
  async function importFile(fname,title,fixTitle,fixStem=true){
    await sec.locator('[data-testid="p13admin-file"]').setInputFiles(path.join(SAMPLES,fname));
    await sec.getByLabel('标题').fill(title);
    await sec.locator('[data-testid="p13admin-preview"]').click();
    await sec.locator('[data-testid="p13admin-preview-panel"]').waitFor({timeout:20000});
    const panel=await sec.locator('[data-testid="p13admin-preview-panel"]').innerText();
    expect(panel.includes('总题 2'),fname+' preview total != 2: '+panel.slice(0,180));
    const ta=sec.locator('[data-testid="p13admin-preview-json"]');const obj=JSON.parse(await ta.inputValue());
    obj.title=fixTitle;if(fixStem)obj.sections[0].questions[0].stem+='（已人工修正）';
    await ta.fill(JSON.stringify(obj,null,2));
    await sec.getByRole('button',{name:'保存预览修正'}).click();
    await p.locator('[data-testid="p13admin-ok"]').filter({hasText:'预览修正已保存'}).waitFor({timeout:15000});
    await sec.locator('[data-testid="p13admin-confirm"]').click();
    await p.locator('[data-testid="p13admin-ok"]').filter({hasText:'已保存为私有试卷'}).waitFor({timeout:15000});
  }
  await importFile('p13-original-json.json','JSON 导入验收','JSON 导入验收（已修正）');
  await importFile('p13-original-pdf.pdf','PDF 导入验收','PDF 导入验收（已修正）');
  await importFile('p13-original-docx.docx','DOCX 导入验收','DOCX 导入验收',false);
  await shot(p,'p13-admin-import-saved.png');
  return '3 formats preview→edit→save as private';
});
await step('P13-01b','重复文档与损坏文件拒绝且不留下半套题',async()=>{
  const p=editor.page;const sec=p.locator('[data-testid="p13admin-import"]');
  await sec.locator('[data-testid="p13admin-file"]').setInputFiles(path.join(SAMPLES,'p13-original-docx.docx'));
  await sec.getByLabel('标题').fill('DOCX 导入验收');
  await sec.locator('[data-testid="p13admin-preview"]').click();
  await p.locator('[data-testid="p13admin-preview-panel"]').filter({hasText:'重复：'}).waitFor({timeout:15000});
  await sec.locator('[data-testid="p13admin-confirm"]').click();
  await p.locator('[data-testid="p13admin-error"]').filter({hasText:'重复'}).waitFor({timeout:15000});
  const errDup=await p.locator('[data-testid="p13admin-error"]').innerText();
  await sec.locator('[data-testid="p13admin-file"]').setInputFiles(path.join(SAMPLES,'p13-broken.pdf'));
  await sec.locator('[data-testid="p13admin-preview"]').click();
  await p.locator('[data-testid="p13admin-error"]').waitFor({timeout:15000});
  const errBad=await p.locator('[data-testid="p13admin-error"]').innerText();
  expect(errBad.length>2,'missing corrupt error');
  await shot(p,'p13-admin-duplicate-corrupt.png');
  return `dup="${errDup.slice(0,50)}" corrupt="${errBad.slice(0,70)}"`;
});
await step('P13-01c','管理端新建公共原创卷、审核发布',async()=>{
  const p=editor.page;
  await p.locator('[data-testid="p13admin-create"]').click();
  await p.locator('[data-testid="p13admin-ok"]').filter({hasText:'已保存公共试卷草稿'}).waitFor({timeout:15000});
  const li=p.locator('[data-testid="p13admin-paper"]').filter({hasText:'P13 原创模拟卷（管理端）'}).first();
  await li.waitFor({timeout:15000});
  await li.getByRole('button',{name:'提交审核'}).click();
  await p.locator('[data-testid="p13admin-ok"]').filter({hasText:'submit'}).waitFor({timeout:15000});
  reviewer=await makePage();await uiLogin(reviewer.page,'reviewer','**/admin');
  const rp=reviewer.page;const rli=rp.locator('[data-testid="p13admin-paper"]').filter({hasText:'P13 原创模拟卷（管理端）'}).first();
  await rli.waitFor({timeout:15000});
  await rli.getByRole('button',{name:'审核通过'}).click();
  await rp.locator('[data-testid="p13admin-ok"]').filter({hasText:'review'}).waitFor({timeout:15000});
  await rli.getByRole('button',{name:'发布',exact:true}).click();
  await rp.locator('[data-testid="p13admin-ok"]').filter({hasText:'publish'}).waitFor({timeout:15000});
  await sleep(500);const txt=await rli.innerText();expect(txt.includes('published'),'paper not published: '+txt);
  await shot(rp,'p13-admin-published.png');
  return 'reviewer approved + published';
});

// ---------------- P13-02 scoring seeds via API ----------------
let studentPaperIds=[];
await step('P13-02','固定可手算数据集逐项对照（全对/全错/漏答/部分/缺答案/舍入）',async()=>{
  const T=tok.student.token;
  const qs=[
    {id:'h1',type:'single_choice',stem:'H1',options:[{key:'A',text:'a'},{key:'B',text:'b'}],correct_answer:'A',score:2,explanation:'H1 explained',answer_status:'verified',explanation_status:'verified'},
    {id:'h2',type:'single_choice',stem:'H2',options:[{key:'A',text:'a'},{key:'B',text:'b'}],correct_answer:'B',score:2,explanation:'H2 explained',answer_status:'verified',explanation_status:'verified'},
    {id:'h3',type:'multi_choice',stem:'H3',options:[{key:'A',text:'a'},{key:'B',text:'b'},{key:'C',text:'c'}],correct_answer:['A','C'],score:3,explanation:'H3 explained',answer_status:'verified',explanation_status:'verified'},
    {id:'h4',type:'fill_blank',stem:'H4 wind ___',correct_answer:['wind','renewable'],score:4,blanks:[{accepted:['wind','breeze'],score:1.5},{accepted:['renewable'],score:2.5}],explanation:'H4 explained',answer_status:'verified',explanation_status:'verified'},
    {id:'h5',type:'short_answer',stem:'H5 mitigate',correct_answer:['mitigate','alleviate'],score:2,explanation:'H5 explained',answer_status:'verified',explanation_status:'verified'},
    {id:'h6',type:'single_choice',stem:'H6 missing answer',options:[{key:'A',text:'a'},{key:'B',text:'b'}],correct_answer:'',score:3,answer_status:'unverified',explanation_status:'pending_review'},
    {id:'h7',type:'single_choice',stem:'H7 rounding',options:[{key:'A',text:'a'},{key:'B',text:'b'}],correct_answer:'A',score:1.005,explanation:'H7 explained',answer_status:'verified',explanation_status:'verified'},
    {id:'h8',type:'subjective',stem:'H8 essay',correct_answer:'',score:5,answer_status:'unverified',explanation_status:'pending_review'},
  ];
  const paper=await apiCall('POST','/p13/papers',T,{visibility:'private',content:{title:'P13 可手算基准卷',system_id:'CET4',duration_min:30,sections:[{type:'READING',title:'Hand',questions:qs}]}});
  studentPaperIds.push(paper.id);
  async function runCase(answers){
    const a=await apiCall('POST','/p13/attempts',T,{paper_id:paper.id,device_id:'qa-p13p14-student'});
    const r=await apiCall('POST',`/p13/attempts/${a.attempt_id}/submit`,T,{device_id:'qa-p13p14-student',answers});
    return r.result||r;
  }
  const allRight=await runCase({h1:'A',h2:'B',h3:['A','C'],h4:'wind | renewable',h5:'mitigate',h6:'A',h7:'A',h8:'essay'});
  const allWrong=await runCase({h1:'B',h2:'A',h3:['B'],h4:'x | y',h5:'no',h6:'A',h7:'B',h8:'essay'});
  const partial=await runCase({h1:'A',h2:'A',h3:['A','C'],h4:'wind | wrong',h5:'mitigate',h6:'A',h7:'A',h8:'essay'});
  const missing=await runCase({h1:'A'});
  const summary={allRight:allRight.score,allWrong:allWrong.score,partial:partial.score,missing:missing.score,allRightPending:allRight.pending_review_count,allRightUngraded:allRight.subjective_ungraded_count,partialPartial:partial.partial_count,partialWrong:partial.wrong_count,missingUnanswered:missing.unanswered_count};
  expect(allRight.score===14.01,`allRight=${allRight.score} expected 14.01 actual ${JSON.stringify(summary)}`);
  expect(allWrong.score===0,'allWrong '+allWrong.score);
  expect(partial.score===9.51,'partial '+partial.score);
  expect(missing.score===2,'missing '+missing.score);
  expect(allRight.pending_review_count===1,'pending '+allRight.pending_review_count);
  expect(allRight.subjective_ungraded_count===1,'subjective '+allRight.subjective_ungraded_count);
  expect(partial.partial_count===1,'partial count '+partial.partial_count);
  expect(missing.unanswered_count===7,'unanswered '+missing.unanswered_count);
  writeFileSync(path.join(OUT13,'scoring-hand-check.json'),JSON.stringify({cases:summary,allRight,allWrong,partial,missing},null,2));
  return JSON.stringify(summary);
});

// ---------------- P13 student browser exam + recovery + wrongbook + reading ----------------
await step('P13-03/04','浏览器答题、刷新恢复、交卷确认、重复交卷仅一份成绩',async()=>{
  student=await makePage();await uiLogin(student.page,'student','**/learn');
  const p=student.page;await openLegacy(p,'p13','[data-testid="p13"]');
  const paperLi=p.locator('[data-testid="p13-paper"]').filter({hasText:'P13 原创模拟卷（管理端）'}).first();await paperLi.waitFor({timeout:20000});
  await paperLi.getByRole('button',{name:'开始整卷'}).click();await p.locator('[data-testid="p13-attempt"]').waitFor({timeout:15000});
  await p.locator('[data-testid="p13-question"] input[type=radio]').nth(0).check();
  await p.getByRole('button',{name:'下一题'}).click();
  await p.locator('[data-testid="p13-question"] input[type=radio]').nth(1).check();
  await p.locator('[data-testid="p13-submit"]').click();await p.locator('[data-testid="p13-confirm-submit"]').waitFor({timeout:10000});
  await p.locator('[data-testid="p13-confirm-submit"]').click();await p.locator('[data-testid="p13-result"]').waitFor({timeout:15000});
  const res=await p.locator('[data-testid="p13-result"]').innerText();expect(res.includes('4 / 4'),'expected 4/4, got '+res.slice(0,100));
  const attemptId=(res.match(/口径/)||[])[0]?null:null;
  await shot(p,'p13-web-exam-result.png');
  const attemptsBefore=await apiCall('GET','/p13/attempts',tok.student.token);const first=attemptsBefore.find(a=>a.paper_title.includes('P13 原创模拟卷')&&a.status==='submitted');
  expect(first,'submitted attempt not in API');
  const dup=await apiCall('POST',`/p13/attempts/${first.attempt_id}/submit`,tok.student.token,{device_id:'qa-dup',answers:{}});
  expect(dup.already_submitted===true&&dup.result.score===first.score,'duplicate submit changed result or not flagged: '+JSON.stringify({already:dup.already_submitted,score:dup.result?.score,first:first.score}));
  const afterDup=await apiCall('GET','/p13/attempts',tok.student.token);const same=afterDup.filter(a=>a.paper_title.includes('P13 原创模拟卷')&&a.status==='submitted'&&a.score===4);
  expect(same.length===1,'duplicate created extra score rows: '+same.length);
  // second attempt: save, reload, resume, answer q2 wrong, submit
  await p.getByRole('button',{name:'返回试卷列表'}).click();
  await paperLi.getByRole('button',{name:'开始整卷'}).click();await p.locator('[data-testid="p13-attempt"]').waitFor({timeout:15000});
  await p.locator('[data-testid="p13-question"] input[type=radio]').nth(0).check();await p.getByRole('button',{name:'保存进度'}).click();
  await p.locator('[data-testid="p13-ok"]').filter({hasText:'草稿已自动保存'}).waitFor({timeout:15000});
  await p.reload({waitUntil:'domcontentloaded'});await openLegacy(p,'p13','[data-testid="p13"]');
  await p.getByRole('button',{name:'继续/接管作答'}).first().click();await p.locator('[data-testid="p13-attempt"]').waitFor({timeout:15000});
  const firstQText=await p.locator('[data-testid="p13-question"]').innerText();expect(firstQText.includes('main idea'),'resume did not keep first question progress / q1 answered? '+firstQText.slice(0,60));
  await p.getByRole('button',{name:'下一题'}).click();await p.locator('[data-testid="p13-question"] input[type=radio]').nth(0).check();
  await p.locator('[data-testid="p13-submit"]').click();await p.locator('[data-testid="p13-confirm-submit"]').click();await p.locator('[data-testid="p13-result"]').waitFor({timeout:15000});
  const res2=await p.locator('[data-testid="p13-result"]').innerText();expect(res2.includes('2 / 4'),'expected 2/4 got '+res2.slice(0,80));
  await shot(p,'p13-web-resume-wrong-result.png');
  await p.getByRole('button',{name:'返回试卷列表'}).click();
  return '4/4 all-right; duplicate submit idempotent; reload resume; 2/4 with q2 wrong';
});

await step('P13-06','阅读点词、收藏、加入复习、批注、错题标签归档恢复重练再次出错',async()=>{
  const p=student.page;
  await p.locator('[data-testid="p13-tab-reading"]').click();await p.locator('[data-testid="p13-reading"]').waitFor({timeout:10000});
  const li=p.locator('[data-testid="p13-reading"] li').filter({hasText:'P13 原创模拟卷（管理端）'}).first();await li.getByRole('button',{name:'打开阅读'}).click();
  await p.locator('.p13 .passage').waitFor({timeout:15000});
  await p.locator('.p13 .passage .word').filter({hasText:/^renewable$/}).click();
  await p.locator('[data-testid="p13-lookup"]').waitFor({timeout:10000});
  const lookupText=await p.locator('[data-testid="p13-lookup"]').innerText();expect(lookupText.includes('renewable'),'lookup missing word');
  await p.locator('[data-testid="p13-lookup"]').getByRole('button',{name:'收藏到生词本'}).click();
  await p.locator('[data-testid="p13-ok"]').filter({hasText:'已收藏单词'}).waitFor({timeout:10000});
  const revBtn=p.locator('.p13 .two li').filter({hasText:'renewable'}).getByRole('button',{name:'加入复习'});await revBtn.click();
  await p.locator('[data-testid="p13-ok"]').waitFor({timeout:10000});
  const favLi=await p.locator('.p13 .two li').filter({hasText:'renewable'}).innerText();expect(favLi.includes('已加入复习标记'),'review marker missing: '+favLi);
  await p.getByLabel('批注引文').fill('Wind power is a renewable source of energy.');
  await p.locator('.p13 .two textarea').fill('E2E evidence sentence');await p.getByRole('button',{name:'保存批注'}).click();
  await p.locator('[data-testid="p13-ok"]').filter({hasText:'批注已保存'}).waitFor({timeout:10000});
  const ann=await p.locator('.p13 .two').innerText();expect(ann.includes('E2E evidence sentence'),'annotation not shown');
  await shot(p,'p13-web-reading.png');
  await p.locator('[data-testid="p13-tab-wrong"]').click();await p.locator('[data-testid="p13-wrong"]').waitFor({timeout:10000});
  const pubWrong=()=>p.locator('[data-testid="p13-wrong-item"]').filter({hasText:'P13 原创模拟卷（管理端）'}).first();
  let item=pubWrong();await item.waitFor({timeout:10000});
  const firstText=await item.innerText();expect(firstText.includes('首次答案'),'wrongbook missing first answer');
  await item.getByPlaceholder('错因标签').fill('概念混淆');await item.getByRole('button',{name:'添加标签'}).click();
  await pubWrong().filter({hasText:'概念混淆'}).waitFor({timeout:10000});
  item=pubWrong();
  await item.locator('button').filter({hasText:/^归档$/}).click();await pubWrong().filter({hasText:'已归档'}).waitFor({timeout:10000});
  await pubWrong().locator('button').filter({hasText:'恢复待复习'}).click();
  await pubWrong().filter({hasText:'待复习'}).waitFor({timeout:10000});
  // retrain correct
  await pubWrong().locator('button').filter({hasText:'错题重练'}).click();await p.locator('[data-testid="p13-attempt"]').waitFor({timeout:15000});
  await p.locator('[data-testid="p13-question"] input[type=radio]').nth(1).check();
  await p.locator('[data-testid="p13-submit"]').click();await p.locator('[data-testid="p13-confirm-submit"]').click();await p.locator('[data-testid="p13-result"]').waitFor({timeout:15000});
  await p.getByRole('button',{name:'返回试卷列表'}).click();
  await p.locator('[data-testid="p13-tab-wrong"]').click();await p.locator('[data-testid="p13-wrong-item"]').filter({hasText:'P13 原创模拟卷（管理端）'}).filter({hasText:'连对 1'}).first().waitFor({timeout:12000});
  const afterOk=await pubWrong().innerText();expect(afterOk.includes('连对 1'),'streak not 1: '+afterOk.slice(0,160));
  // wrong again -> recovery
  await pubWrong().locator('button').filter({hasText:'错题重练'}).click();await p.locator('[data-testid="p13-attempt"]').waitFor({timeout:15000});
  await p.locator('[data-testid="p13-question"] input[type=radio]').nth(0).check();await p.locator('[data-testid="p13-submit"]').click();await p.locator('[data-testid="p13-confirm-submit"]').click();await p.locator('[data-testid="p13-result"]').waitFor({timeout:15000});
  await p.getByRole('button',{name:'返回试卷列表'}).click();await p.locator('[data-testid="p13-tab-wrong"]').click();
  await p.locator('[data-testid="p13-wrong-item"]').filter({hasText:'P13 原创模拟卷（管理端）'}).filter({hasText:'错 2 次'}).first().waitFor({timeout:12000});
  const afterAgain=await p.locator('[data-testid="p13-wrong-item"]').filter({hasText:'P13 原创模拟卷（管理端）'}).filter({hasText:'错 2 次'}).first().innerText();expect(afterAgain.includes('待复习'),'re-error not reflected: '+afterAgain.slice(0,180));
  const wb=await apiCall('GET','/p13/wrongbook',tok.student.token);expect(wb[0].first_answer!==undefined&&wb[0].latest_answer!==undefined,'wrongbook missing answers');
  await shot(p,'p13-web-wrongbook.png');
  return 'lookup/favorite/review marker/annotation + tags/archive/restore/retrain streak=1/re-error count=2';
});

// ---------------- P13-07 writing ----------------
await step('P13-07','写作草稿跨端恢复、历史比较、批注建议采纳撤销与再次提交',async()=>{
  const p=student.page;await p.locator('[data-testid="p13-tab-writing"]').click();await p.locator('[data-testid="p13-writing"]').waitFor({timeout:10000});
  const draft=p.locator('[data-testid="p13-draft"]');await draft.waitFor({timeout:15000});
  const v1='Wind power is clean energy. It helps cities reduce carbon emissions. However, supply changes with weather. Governments should invest in storage.';
  await draft.fill(v1);await p.getByRole('button',{name:'保存草稿'}).click();await p.locator('[data-testid="p13-ok"]').filter({hasText:'草稿已保存'}).waitFor({timeout:10000});
  await p.reload({waitUntil:'domcontentloaded'});await openLegacy(p,'p13','[data-testid="p13"]');await p.locator('[data-testid="p13-tab-writing"]').click();
  await p.locator('[data-testid="p13-draft"]').waitFor({timeout:15000});await sleep(600);
  expect((await p.locator('[data-testid="p13-draft"]').inputValue()).includes('storage'),'draft not restored after reload');
  await p.locator('[data-testid="p13-writing-submit"]').click();await p.locator('[data-testid="p13-feedback"]').waitFor({timeout:20000});
  const fb=await p.locator('[data-testid="p13-feedback"]').innerText();expect(fb.includes('练习反馈')||fb.includes('非官方'),'feedback label missing');
  const accBtn=p.locator('[data-testid="p13-feedback"] button').filter({hasText:'采纳'}).first();await accBtn.click();await p.locator('[data-testid="p13-ok"]').filter({hasText:'建议状态已更新'}).waitFor({timeout:10000});
  expect((await p.locator('[data-testid="p13-feedback"]').innerText()).includes('accepted'),'suggestion not accepted');
  await p.locator('[data-testid="p13-feedback"] button').filter({hasText:'撤销'}).first().click();await p.locator('[data-testid="p13-ok"]').filter({hasText:'建议状态已更新'}).waitFor({timeout:10000});
  expect((await p.locator('[data-testid="p13-feedback"]').innerText()).includes('undone'),'suggestion not undone');
  await shot(p,'p13-web-writing-feedback.png');
  await p.locator('[data-testid="p13-draft"]').fill(v1+' Better batteries can store extra power for calm days.');await p.getByRole('button',{name:'保存草稿'}).click();await p.locator('[data-testid="p13-ok"]').filter({hasText:'草稿已保存'}).waitFor({timeout:10000});
  await p.locator('[data-testid="p13-writing-submit"]').click();await p.locator('[data-testid="p13-feedback"]').waitFor({timeout:20000});await sleep(400);
  await p.getByRole('button',{name:'比较历史版本'}).click();await p.locator('.p13 .lookup').filter({hasText:'历史版本比较'}).waitFor({timeout:10000});
  const cmp=await p.locator('.p13 .lookup').filter({hasText:'历史版本比较'}).innerText();expect(cmp.includes('词数'),'compare missing word count: '+cmp.slice(0,100));
  const drafts=await apiCall('GET','/p13/writing/drafts/'+encodeURIComponent((await apiCall('GET','/p13/writing/prompts',tok.student.token))[0].id),tok.student.token);
  expect(drafts.versions.length>=2,'server draft versions <2');
  return 'reload restore + feedback accept/undo + second submit + history compare + originals retained';
});

// ---------------- P13-08 speaking ----------------
await step('P13-08a','口语文字模式、文本评价与权限拒绝回退',async()=>{
  const denyBrowser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox']});
  try{
  const ctx=await denyBrowser.newContext({viewport:{width:1320,height:980},locale:'zh-CN'});const p=await ctx.newPage();
  await uiLogin(p,'student','**/learn');await openLegacy(p,'p13','[data-testid="p13"]');
  await p.locator('[data-testid="p13-tab-speaking"]').click();await p.locator('[data-testid="p13-speaking"]').waitFor({timeout:10000});
  await p.getByRole('button',{name:/文字模式/}).click();await p.getByPlaceholder('输入英文句子完成文字训练').waitFor({timeout:10000});
  await p.getByPlaceholder('输入英文句子完成文字训练').fill('Could you tell me how to get to the library?');await p.locator('[data-testid="p13-send-turn"]').click();
  await p.locator('[data-testid="p13-speaking-eval"]').waitFor({timeout:15000});
  const ev=await p.locator('[data-testid="p13-speaking-eval"]').innerText();expect(ev.includes('未接入真实声学评估服务')&&ev.includes('发音分=（null 表示未测）'),'evaluation misleading: '+ev);
  const cdp=await ctx.newCDPSession(p);await cdp.send('Browser.setPermission',{permission:{name:'microphone'},setting:'denied',origin:BASE});
  await p.getByRole('button',{name:'开始本地录音'}).click();
  await p.locator('[data-testid="p13-mic-msg"]').filter({hasText:'无法使用麦克风'}).waitFor({timeout:15000});
  await sleep(700);const msg=await p.locator('[data-testid="p13-mic-msg"]').innerText();expect(msg.includes('文字'),'denial fallback hint missing: '+msg);
  await p.locator('.p13 .chip').filter({hasText:'权限拒绝=True'}).waitFor({timeout:10000});
  const sess=await p.locator('[data-testid="p13-speaking"]').innerText();expect(/权限拒绝=true/i.test(sess),'permission_denied flag not set: '+sess.slice(0,160));
  await shot(p,'p13-web-speaking-permission-denied.png');
  return 'text fallback evaluated without acoustic score; mic denial clear + fallback session';
  }finally{await denyBrowser.close().catch(()=>{})}
});
await step('P13-08b','口语真实本地录音、停止登记、删除元数据',async()=>{
  const pg=await makePage();await pg.ctx.grantPermissions(['microphone'],{origin:BASE});await uiLogin(pg.page,'student','**/learn');
  const p=pg.page;await openLegacy(p,'p13','[data-testid="p13"]');await p.locator('[data-testid="p13-tab-speaking"]').click();
  await p.locator('[data-testid="p13-speaking"]').waitFor({timeout:10000});await p.getByRole('button',{name:'开始情景对话'}).click();await p.locator('[data-testid="p13-speaking"] textarea').waitFor({timeout:10000});
  await p.getByRole('button',{name:'开始本地录音'}).click();
  await p.locator('[data-testid="p13-mic-msg"]').filter({hasText:'正在录音'}).waitFor({timeout:10000});await sleep(1400);
  await p.getByRole('button',{name:'录音已停止'}).click();
  await p.locator('[data-testid="p13-mic-msg"]').filter({hasText:'本地录音已停止'}).waitFor({timeout:12000});
  const msg=await p.locator('[data-testid="p13-mic-msg"]').innerText();expect(msg.includes('server_audio_bytes=0'),'server bytes not 0: '+msg);
  await p.getByRole('button',{name:'删除录音'}).click();await p.locator('[data-testid="p13-mic-msg"]').filter({hasText:'删除'}).waitFor({timeout:10000});
  await shot(p,'p13-web-speaking-text.png');await pg.ctx.close();
  return 'MediaRecorder local stop → metadata only server bytes=0 → deleted';
});
await step('P13-09','服务端隔离：其他学生访问私有试卷/草稿/口语会话被拒',async()=>{
  const T=tok.student.token,O=tok.other.token;
  const papers=await apiCall('GET','/p13/papers',T);const priv=await apiCall('POST','/p13/papers',O,{visibility:'private',content:{title:'Other private paper',system_id:'CET4',duration_min:10,sections:[{type:'READING',title:'R',questions:[{id:'o1',type:'single_choice',stem:'o',options:[{key:'A',text:'a'},{key:'B',text:'b'}],correct_answer:'A',score:1}]}]}});
  const p1=await fetch(API+'/p13/papers/'+priv.id,{headers:{Authorization:'Bearer '+T}});expect(p1.status===404,'private paper status '+p1.status);
  const wrongOwn=await apiCall('GET','/p13/wrongbook',T);
  const prompts=await apiCall('GET','/p13/writing/prompts',T);const pid=prompts[0].id;
  const subO=await apiCall('POST','/p13/writing/submissions',O,{prompt_id:pid,content:'Other student private writing draft about wind energy.',device_id:'qa-other'});
  const dO=await apiCall('GET','/p13/writing/drafts/'+encodeURIComponent(pid),O);
  await apiCall('PUT','/p13/writing/drafts/'+encodeURIComponent(pid),O,{content:'PRIVATE-OTHER-DRAFT-MARKER',base_revision:dO.revision,device_id:'qa-other'});
  const d1=await apiCall('GET','/p13/writing/drafts/'+encodeURIComponent(pid),T);expect(!String(d1.content||'').includes('PRIVATE-OTHER-DRAFT-MARKER'),'draft endpoint returned another user content');
  const s1=await fetch(API+'/p13/writing/submissions/'+subO.submission_id,{headers:{Authorization:'Bearer '+T}});expect([403,404].includes(s1.status),'submission leak status '+s1.status);
  const ses=await apiCall('POST','/p13/speaking/sessions',O,{scenario_id:(await apiCall('GET','/p13/speaking/scenarios',O))[0].id,mode:'text'});
  const s2=await fetch(API+'/p13/speaking/sessions/'+ses.session_id,{headers:{Authorization:'Bearer '+T}});expect([403,404].includes(s2.status),'speaking session leak status '+s2.status);
  return `privatePaper=${p1.status} ownDraftIsolation=ok submission=${s1.status} speaking=${s2.status}`;
});
await step('P13-AI','AI 候选题结构校验、不自动发布、不修改公共答案、无付费调用',async()=>{
  const T=tok.student.token;
  const c=await apiCall('POST','/p13/ai/generate-question',T,{target_word:'wind',passage:'Wind power is a renewable source of energy. It can reduce carbon emissions in cities.'});
  expect(c.public_answer_modified===false&&c.paid_call===false&&c.published===false,'AI flags: '+JSON.stringify({p:c.public_answer_modified,published:c.published,paid:c.paid_call}));
  const low=await apiCall('POST','/p13/ai/generate-question',T,{target_word:'quantum',passage:'Wind power is a renewable source of energy.'});
  expect(low.published===false,'low-confidence AI candidate was published');
  return `candidate status=${c.review_status}; low-confidence status=${low.review_status}; paid_call=false; public_answer_modified=false`;
});

// seed P14 events via API for deterministic analytics
const S=tok.student.token;
await step('P14-events','P14 事件去重、撤销、手算口径与空白账号',async()=>{
  const base=Date.now();const iso=offsetMin=>new Date(base-offsetMin*60000).toISOString();
  const seedEvents=[
    {event_id:'e2e-learn-1',type:'vocab_learn',occurred_at:iso(90),tz:'Asia/Shanghai',payload:{book_id:'cet4',word:'wind'}},
    {event_id:'e2e-rev-1',type:'vocab_review',occurred_at:iso(80),tz:'Asia/Shanghai',payload:{book_id:'cet4',word:'wind'}},
    {event_id:'e2e-ans-wrong',type:'answer',occurred_at:iso(70),tz:'Asia/Shanghai',outcome:'wrong',independent:false,hinted:false,duration_sec:30,book_id:'cet4',topic:'vocab',word:'emit',payload:{question_id:'e2e-q-emit'}},
    {event_id:'e2e-ans-right',type:'answer',occurred_at:iso(60),tz:'Asia/Shanghai',outcome:'correct',independent:true,hinted:false,duration_sec:30,book_id:'cet4',topic:'vocab',word:'wind',payload:{question_id:'e2e-q-wind'}},
    {event_id:'e2e-checkin',type:'checkin',occurred_at:iso(50),tz:'Asia/Shanghai'},
    {event_id:'e2e-reading',type:'reading_answer',occurred_at:iso(40),tz:'Asia/Shanghai',outcome:'correct',independent:true,system_id:'CET4',question_type:'single_choice',duration_sec:60,payload:{question_id:'e2e-read-1'}},
  ];
  for(const ev of seedEvents){await apiCall('POST','/p14/events',S,{device_id:'qa-seed',events:[ev]});}
  await apiCall('POST','/p14/events',S,{device_id:'qa-seed',events:[seedEvents[0]]}); // duplicate must not double-count
  const temp={event_id:'e2e-revoke-me',type:'answer',occurred_at:iso(30),tz:'Asia/Shanghai',outcome:'wrong',independent:false,duration_sec:10,book_id:'cet4',topic:'vocab',payload:{question_id:'e2e-q-revoke'}};
  await apiCall('POST','/p14/events',S,{device_id:'qa-seed',events:[temp]});await apiCall('POST',`/p14/events/${temp.event_id}/revoke`,S,{client_event_id:'undo-e2e-revoke',occurred_at:iso(29),device_id:'qa-seed'});
  const ov=await apiCall('GET','/p14/stats/overview?range=7d&tz=Asia/Shanghai&nocache=true',S);
  expect(ov.metrics.valid_answers.value===3,'valid_answers expected 3 got '+ov.metrics.valid_answers.value);
  expect(Math.abs(ov.metrics.first_independent_accuracy.value-0.67)<0.005,'first independent acc got '+ov.metrics.first_independent_accuracy.value);
  expect(ov.metrics.effective_study_minutes.value===2,'minutes got '+ov.metrics.effective_study_minutes.value);
  const empty=await apiCall('GET','/p14/stats/overview?range=7d&tz=Asia/Shanghai&nocache=true',tok.other.token);
  expect(empty.empty===true&&empty.summary.valid_answers===0&&empty.metrics.first_independent_accuracy.value===null,'empty account not empty: '+JSON.stringify({empty:empty.empty,summary:empty.summary}));
  return '3 valid (1 wrong + 1 independent right + 1 reading right); duplicate & revoked excluded; first-independent=2/3; empty=None';
});

await step('P14-UI','P14 学习分析 Web：概览、热力下钻练习、报告、挑战成就、偏好、FSRS、账号筛选隔离',async()=>{
  const p=student.page;await openLegacy(p,'p14','[data-testid="p14"]');
  await p.locator('[data-testid="p14-summary"]').waitFor({timeout:20000});await shot(p,'p14-web-overview.png');
  const sum=await p.locator('[data-testid="p14-summary"]').innerText();expect(sum.includes('有效作答')&&sum.includes('首次独立答对率'),'summary cards missing');
  expect(await p.locator('[data-testid="p14-heatmap-cell"]').count()>0,'heatmap empty');
  const before=await apiCall('GET','/p14/stats/overview?range=7d&tz=Asia/Shanghai&nocache=true',S);
  await p.locator('[data-testid="p14-heatmap-cell"]').first().click();
  await p.locator('[data-testid="p14-drill-ok"]').waitFor({timeout:10000});
  const drillWord=await p.locator('[data-testid="p14-drill-word"]').innerText();
  await p.locator('[data-testid="p14-drill-ok"]').click();await p.locator('[data-testid="p14-ok"]').filter({hasText:'已记录薄弱词练习'}).waitFor({timeout:15000});
  const after=await apiCall('GET','/p14/stats/overview?range=7d&tz=Asia/Shanghai&nocache=true',S);
  expect(after.metrics.valid_answers.value===before.metrics.valid_answers.value+1,'drill did not add exactly 1 answer');
  await p.locator('[data-testid="p14-refresh"]').click();await sleep(1000);
  const afterRefresh=await apiCall('GET','/p14/stats/overview?range=7d&tz=Asia/Shanghai&nocache=true',S);
  expect(afterRefresh.metrics.valid_answers.value===after.metrics.valid_answers.value,'refresh changed counts');
  await p.locator('[data-testid="p14-heatmap"]').scrollIntoViewIfNeeded();await shot(p,'p14-web-heatmap-drill.png');
  // reports
  await p.locator('[data-testid="p14-gen-report"]').click();await p.locator('[data-testid="p14-report-item"]').first().waitFor({timeout:15000});
  await p.locator('[data-testid="p14-report-item"]').first().getByRole('button',{name:'查看'}).click();await p.locator('[data-testid="p14-report-view"]').waitFor({timeout:15000});
  const nar=await p.locator('[data-testid="p14-report-narrative"]').innerText();expect(nar.length>5,'empty narrative');
  const dl1=p.waitForEvent('download',{timeout:15000});await p.locator('[data-testid="p14-export-csv"]').click();const d1=await dl1;expect(d1.suggestedFilename().endsWith('.csv'),'csv filename');
  const dl2=p.waitForEvent('download',{timeout:20000});await p.locator('[data-testid="p14-export-pdf"]').click();const d2=await dl2;expect(d2.suggestedFilename().endsWith('.pdf'),'pdf filename');
  await p.locator('[data-testid="p14-share"]').click();await p.locator('[data-testid="p14-report-view"]').filter({hasText:'分享链接'}).waitFor({timeout:10000});
  await shot(p,'p14-web-report.png');
  // challenges
  const ch=p.locator('[data-testid="p14-challenge"]').first();await ch.waitFor({timeout:10000});
  const btn=ch.getByRole('button');if(await btn.isEnabled()){await btn.click();await p.locator('[data-testid="p14-ok"]').waitFor({timeout:15000});}
  await p.locator('[data-testid="p14-challenge"]').filter({hasText:'已完成'}).first().waitFor({timeout:10000});
  const chDone=await apiCall('GET','/p14/challenges/today?tz=Asia/Shanghai',S);expect(chDone.challenges.every(c=>c.completed||c.id!=='chk-daily'),'checkin challenge not completed');
  // achievements + evaluate
  await p.locator('[data-testid="p14-achievements"]').getByRole('button',{name:'重新核验'}).click();await p.locator('[data-testid="p14-ok"]').filter({hasText:'成就已按当前'}).waitFor({timeout:10000});
  // prefs persist
  await p.locator('[data-testid="p14-prefs"]').scrollIntoViewIfNeeded();
  const goal=p.locator('[data-testid="p14-prefs"] input[type=number]').first();await goal.fill('45');await p.locator('[data-testid="p14-save-prefs"]').click();
  await p.locator('[data-testid="p14-ok"]').filter({hasText:'偏好已保存'}).waitFor({timeout:10000});
  await shot(p,'p14-web-challenges-prefs.png');
  // fsrs
  await p.locator('[data-testid="p14-fsrs"]').scrollIntoViewIfNeeded();await p.getByRole('button',{name:'Again(1) 遗忘'}).click();
  await p.locator('.p14 .lookup').filter({hasText:'p14-fsrs-variant-1'}).waitFor({timeout:10000});
  await p.getByRole('button',{name:'撤销上次'}).click();await p.locator('.p14 .lookup').filter({hasText:'撤销'}).waitFor({timeout:10000});
  // filter persists + account isolation
  await p.locator('[data-testid="p14-filters"]').getByLabel('词书').fill('cet4');await p.locator('[data-testid="p14-filters"]').getByLabel('词书').press('Tab');
  await p.reload({waitUntil:'domcontentloaded'});await openLegacy(p,'p14','[data-testid="p14"]');await p.locator('[data-testid="p14-summary"]').waitFor({timeout:20000});
  expect((await p.locator('[data-testid="p14-filters"]').getByLabel('词书').inputValue())==='cet4','filter not persisted for student');
  other=await makePage();await uiLogin(other.page,'other','**/learn');const op=other.page;await openLegacy(op,'p14','[data-testid="p14"]');
  await op.locator('[data-testid="p14-filters"]').waitFor({timeout:15000});
  expect((await op.locator('[data-testid="p14-filters"]').getByLabel('词书').inputValue())==='','other account saw student filter');
  await shot(op,'p14-web-empty-other-account.png');
  return `drill ${drillWord} +1 only; CSV/PDF downloaded; share; challenge once; prefs saved; FSRS undo; filters isolated`;
});

await step('P14-Admin','P14 管理端 k≥5 聚合与权限（student 403 / reviewer 200）',async()=>{
  const st=await fetch(API+'/p14/admin/analytics',{headers:{Authorization:'Bearer '+S}});expect(st.status===403,'student analytics status '+st.status);
  const rp=reviewer.page;await rp.goto(BASE+'/admin',{waitUntil:'domcontentloaded'});await rp.locator('[data-testid="p14-admin"]').waitFor({timeout:20000});
  await rp.locator('.p14admin .cards').waitFor({timeout:15000});const txt=await rp.locator('[data-testid="p14-admin"]').innerText();
  expect(txt.includes('小样本')||txt.includes('已抑制'),'k<5 suppression note missing');expect(!txt.includes(accounts.student.username),'admin page leaked username');
  await rp.locator('[data-testid="p14-admin"]').scrollIntoViewIfNeeded();await shot(rp,'p14-admin-analytics.png');
  return 'student=403; reviewer aggregate only; k<5 suppressed; no usernames';
});

const summary={run_at:new Date().toISOString(),base:BASE,api:API,results};
const outPath=path.join(OUT13,'e2e-browser-results.json');
writeFileSync(outPath,JSON.stringify(summary,null,2));
console.log('SUMMARY',results.filter(r=>r.status==='PASS').length,'PASS /',results.length,'total →',outPath);
await browser.close();
const fails=results.filter(r=>r.status!=='PASS');if(fails.length)process.exitCode=1;