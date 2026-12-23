// P10 管理端真实后端浏览器验收（补充）：下架 → 学生端隐藏 → 重新上架 → 学生端恢复。
// 运行：node tests/p10-real-admin.mjs （环境变量同上，脚本不含口令）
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
    try{const m=require(c);if(m.chromium)return m}catch{/* next */}
  }
  throw new Error('playwright not found');
}
const pw=loadPlaywright();
const BASE=process.env.WF_BASE||'http://127.0.0.1:4173';
const PASSWORD=process.env.WF_QA_PASSWORD;
const A=process.env.WF_STUDENT_A,ADMIN=process.env.WF_ADMIN;
if(!PASSWORD||!A||!ADMIN)throw new Error('missing WF_QA_PASSWORD / WF_STUDENT_A / WF_ADMIN');
const results=[];const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const record=(id,name,status,detail)=>{results.push({id,name,status,detail});console.log(`${status} ${id} ${name}${detail?' — '+detail:''}`)};
async function shot(page,name){await page.screenshot({path:path.join(SHOTS,name)})}
async function login(page,user,target='**/learn',attempts=6){
  for(let i=1;i<=attempts;i++){
    await page.goto(BASE+'/login',{waitUntil:'domcontentloaded'});
    await page.fill('input[name=username]',user);
    await page.fill('input[name=password]',PASSWORD);
    await page.click('button.primary.full');
    try{await page.waitForURL(target,{timeout:25000});return}
    catch(e){const msg=await page.locator('.alert').first().innerText().catch(()=>'');console.log(`  login retry ${i}/${attempts}: ${msg.slice(0,50)}`);if(i===attempts)throw e;await sleep(4000)}
  }
}
async function waitScenes(page,attempts=6){
  for(let i=1;i<=attempts;i++){
    try{await page.locator('.scene-grid .lesson').first().waitFor({state:'visible',timeout:25000});return}
    catch(e){if(i===attempts)throw e;console.log('  scenes retry');await page.reload({waitUntil:'domcontentloaded'});await sleep(2500)}
  }
}
async function clickRefresh(page){
  try{await page.getByRole('button',{name:'刷新',exact:true}).first().click({timeout:5000})}
  catch{await page.reload({waitUntil:'domcontentloaded'})}
}

const browser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox']});
const ctxS=await browser.newContext({viewport:{width:1280,height:900},locale:'zh-CN'});
const pageS=await ctxS.newPage();
const errors=[];
pageS.on('pageerror',e=>errors.push('pageerror: '+e.message));
const ctxA=await browser.newContext({viewport:{width:1280,height:900},locale:'zh-CN'});
const pageA=await ctxA.newPage();

try{
  // 学生端：登录 → 场景练习 tab → 已发布卡片
  await login(pageS,A);
  await waitScenes(pageS);
  await pageS.getByRole('button',{name:'场景练习',exact:true}).first().click();
  await pageS.locator('.scene-grid .lesson',{hasText:'项目周会'}).first().waitFor({state:'visible',timeout:30000});
  record('S-01','学生端场景练习 tab 显示已发布场景','PASS','项目周会 / meet the deadline');
  await shot(pageS,'p10-web-02-learner-scenes-1280.png');

  // 管理端：登录 → 选中场景 → 下架
  await login(pageA,ADMIN,'**/admin');
  const row=pageA.locator('.records button',{hasText:'meet the deadline'}).first();
  await row.waitFor({state:'visible',timeout:60000});
  await row.click();
  await pageA.getByRole('button',{name:'下架（学习端隐藏）'}).waitFor({state:'visible',timeout:30000});
  await shot(pageA,'p10-web-07-admin-scene-1280.png');
  await pageA.getByRole('button',{name:'下架（学习端隐藏）'}).click();
  await pageA.locator('form.confirmation').waitFor({state:'visible',timeout:10000});
  const confirmText=await pageA.locator('form.confirmation').innerText();
  await shot(pageA,'p10-web-08a-admin-unpublish-confirm-1280.png');
  await pageA.locator('form.confirmation input').fill('P10 E2E-10 浏览器实测：运营临时下架');
  await pageA.locator('form.confirmation button.primary').click();
  await pageA.getByText('当前状态：已下架').waitFor({state:'visible',timeout:60000});
  record('S-02','管理端下架（确认文案+必填原因）','PASS',confirmText.split('\n')[0].slice(0,40));
  await shot(pageA,'p10-web-08-admin-unpublished-1280.png');

  // 学生端刷新 → 场景消失
  await clickRefresh(pageS);
  await pageS.getByText('管理端暂未发布线上场景').first().waitFor({state:'visible',timeout:60000});
  const emptyText=await pageS.locator('main.learner').innerText();
  record('S-03','下架后 Web 学习端不再展示旧内容','PASS',emptyText.match(/管理端暂未发布线上场景[^\n]*/)?.[0]||'');
  await shot(pageS,'p10-web-09-learner-empty-after-unpublish-1280.png');

  // 管理端：重新上架
  await pageA.getByRole('button',{name:'重新上架'}).click();
  await pageA.locator('form.confirmation').waitFor({state:'visible',timeout:10000});
  await pageA.locator('form.confirmation button.primary').click();
  await pageA.getByText('当前状态：已发布').waitFor({state:'visible',timeout:60000});
  const afterRelist=await pageA.locator('main.admin').innerText();
  record('S-04','管理端重新上架（版本不变）','PASS','线上版本 '+((afterRelist.match(/线上版本\s*(\d+)/)||[])[1]||'?'));
  await shot(pageA,'p10-web-11-admin-relisted-1280.png');

  // 学生端刷新 → 场景恢复
  await clickRefresh(pageS);
  await pageS.locator('.scene-grid .lesson',{hasText:'项目周会'}).first().waitFor({state:'visible',timeout:60000});
  record('S-05','重新上架后 Web 学习端恢复展示','PASS','项目周会 / meet the deadline');
  await shot(pageS,'p10-web-10-learner-restored-1280.png');
  record('S-06','学生端无页面脚本错误',errors.length===0?'PASS':'FAIL',errors.slice(0,2).join(' | '));
}catch(e){
  record('S-ERR','管理端下架/上架流程异常','FAIL',String(e.message).split('\n')[0].slice(0,200));
  await shot(pageA,'p10-web-error-admin.png').catch(()=>{});
  await shot(pageS,'p10-web-error-student.png').catch(()=>{});
}
writeFileSync(path.join(OUT,'web-real-admin-results.json'),JSON.stringify({at:new Date().toISOString(),base:BASE,results},null,2));
const fail=results.filter(r=>r.status==='FAIL').length;
console.log(`SUMMARY pass=${results.filter(r=>r.status==='PASS').length} fail=${fail}`);
await browser.close();
process.exit(fail?1:0);