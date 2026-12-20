/* Frontend-only error/privacy/layout checks using synthetic HTTP responses. Never bundled. */
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {setTimeout as sleep} from 'node:timers/promises';
const {chromium}=await import(process.env.WORDFLOW_PLAYWRIGHT||'playwright');
const root='http://127.0.0.1:5418',server=spawn(process.execPath,['node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','5418','--strictPort'],{stdio:'ignore'});
let browser;try{
 for(let i=0;i<80;i++){try{if((await fetch(root)).ok)break}catch{}await sleep(100)}
 browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||undefined,args:['--no-sandbox']});
 for(const width of [390,1280]){const ctx=await browser.newContext({viewport:{width,height:850}}),page=await ctx.newPage();page.setDefaultTimeout(8000);const errors=[];page.on('pageerror',e=>errors.push(String(e)));
 const user={id:'stub-user',username:'qa-student',role:'student'};
 await page.route('**/api/v1/**',r=>{const p=new URL(r.request().url()).pathname;let code=0,data={},message='ok',status=200;
 if(p.endsWith('/auth/login'))data={user,access_token:'stubA',refresh_token:'stubR'};
 if(p.endsWith('/auth/me'))data={user};
 if(p.endsWith('/scenes')){status=503;code=503;message='模拟离线'}
 if(p.endsWith('/statistics/dashboard'))data={vocab:{tracked:3,mastered:1,total_reviews:7}};
 if(p.endsWith('/sync/status'))data={counts:{progress:3,review_logs:7,checkins:1},cursor:9};
 if(p.endsWith('/checkins'))data={today:'2026-12-20',checked_today:false,days:[]};
 if(p.endsWith('/scene-practice'))data={items:[],total:0};
 return r.fulfill({status,json:{code,data,message}})});
 await page.goto(root+'/admin');await page.getByLabel('用户名').fill('qa-student');await page.getByLabel('密码',{exact:true}).fill('fixture');await page.getByRole('button',{name:'登录 WordFlow'}).click();
 await page.getByText('403 / 没有权限').waitFor();await page.getByRole('button',{name:'回到学习工作台'}).click();
 await page.locator('.study-nav').getByRole('button',{name:/仪表盘/}).click();
 await page.getByText('已跟踪词汇',{exact:true}).locator('..').getByText('3',{exact:true}).waitFor();
 await page.locator('.study-nav').getByRole('button',{name:/学堂/}).click();
 await page.getByRole('button',{name:/场景速练/}).click();
 await page.getByText('发布库未加载：模拟离线',{exact:false}).waitFor();
 await page.getByLabel('搜索场景').fill('strong wind');await page.getByRole('button',{name:/内置课程.*strong wind/i}).first().click();
 assert.equal(await page.locator('.scene-photo').count(),0);await page.getByLabel('填写空缺的英文').fill('wind');await page.getByRole('button',{name:'检查答案'}).click();await page.locator('.scene-photo').waitFor();
 assert.equal(await page.locator('.scene-photo').evaluate(n=>n.complete&&n.naturalWidth>0),true);assert.ok((await page.locator('.scene-photo').getAttribute('src')).endsWith('wind_windsock.jpg'));await page.getByRole('button',{name:'进入第二个场景'}).click();
 await page.getByRole('button',{name:'查看答案'}).click();await page.getByRole('button',{name:'结束本次练习'}).click();await page.getByText('两轮练习已完成').waitFor();
 // Exercise P8 from the built site, not just the JSON catalog.
 const startBuiltIn=async phrase=>{
   await page.getByRole("button",{name:"继续找场景"}).click();
   await page.getByLabel('搜索场景').fill(phrase);
   await page.getByRole('button',{name:new RegExp('内置课程.*'+phrase,'i')}).first().click();
 };
 const image=page.locator('.scene-photo');
 const reveal=()=>page.getByRole('button',{name:'查看答案'}).click();
 const next=()=>page.getByRole('button',{name:'进入第二个场景'}).click();
 const finish=()=>page.getByRole('button',{name:'结束本次练习'}).click();
 const loaded=async file=>{
   await page.waitForFunction(({expected})=>{
     const img=document.querySelector('.scene-photo');
     return img?.complete && img.naturalWidth>0 && img.src.endsWith('/'+expected);
   },{expected:file});
   const credit=page.locator('figure').filter({has:image}).locator('figcaption');
   assert.match(await credit.getByRole('link',{name:'原图'}).getAttribute('href'),/^https:\/\/commons\.wikimedia\.org\/wiki\/File:/);
   assert.match(await credit.getByRole('link',{name:/CC (BY|0)|CC0/}).getAttribute('href'),/^https:\/\/creativecommons\.org\//);
 };
 await startBuiltIn('generate electricity');
 assert.equal(await image.count(),0);
 await reveal();await loaded('p8_solar_close.jpg');
 await next();assert.equal(await image.count(),0);
 await reveal();await loaded('p8_hydro_turbines.jpg');await finish();
 await startBuiltIn('link the two');
 assert.equal(await image.count(),0);
 await reveal();await loaded('p8_bridge_exterior.jpg');
 await next();assert.equal(await image.count(),0);
 await reveal();assert.equal(await image.count(),0);await finish();
 console.log('PASS P8 at '+width+'px: two exact photos after reveal, credits, no photo for the database sentence');
 await startBuiltIn('depart from');
 assert.equal(await image.count(),0);
 await reveal();await loaded('p10_train_platform_six.jpg');
 await next();assert.equal(await image.count(),0);
 await reveal();await loaded('p10_terminal_two.jpg');await finish();
 await startBuiltIn('purchase a ticket');
 assert.equal(await image.count(),0);
 await reveal();await loaded('p10_train_ticket_machine.jpg');
 await next();assert.equal(await image.count(),0);
 await reveal();assert.equal(await image.count(),0);await finish();
 console.log('PASS P10 at '+width+'px: train platform then airport and ticket machine only in station scenario');
 const overflow=await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth);assert.equal(overflow,false);
 await page.getByRole('button',{name:'退出'}).click();await page.getByRole('button',{name:'登录 WordFlow'}).waitFor();assert.equal(await page.getByText('两轮练习已完成').count(),0);assert.deepEqual(errors,[]);console.log('PASS frontend contract, width '+width+', student 403, server error, correct wind image hidden prior to answer, both rounds, isolated logout, no overflow or JS crash');await ctx.close();
 }
}finally{await browser?.close();server.kill()}
