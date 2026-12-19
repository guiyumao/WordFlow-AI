/* Frontend-only error/privacy/layout checks using synthetic HTTP responses. Never bundled. */
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {setTimeout as sleep} from 'node:timers/promises';
const {chromium}=await import(process.env.WORDFLOW_PLAYWRIGHT||'playwright');
const root='http://127.0.0.1:5418',server=spawn(process.execPath,['node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','5418','--strictPort'],{stdio:'ignore'});
let browser;try{
 for(let i=0;i<80;i++){try{if((await fetch(root)).ok)break}catch{}await sleep(100)}
 browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||undefined,args:['--no-sandbox']});
 for(const width of [390,1280]){const ctx=await browser.newContext({viewport:{width,height:850}}),page=await ctx.newPage();const errors=[];page.on('pageerror',e=>errors.push(String(e)));
 const user={id:'stub-user',username:'qa-student',role:'student'};
 await page.route('**/api/v1/**',r=>{const p=new URL(r.request().url()).pathname;let code=0,data={},message='ok',status=200;
 if(p.endsWith('/auth/login'))data={user,access_token:'stubA',refresh_token:'stubR'};
 if(p.endsWith('/auth/me'))data={user};
 if(p.endsWith('/scenes')){status=503;code=503;message='模拟离线'}
 if(p.endsWith('/statistics/dashboard'))data={vocab:{tracked:3,mastered:1,total_reviews:7}};
 if(p.endsWith('/sync/status'))data={counts:{progress:3,review_logs:7,checkins:1},cursor:9};
 return r.fulfill({status,json:{code,data,message}})});
 await page.goto(root+'/admin');await page.getByLabel('用户名').fill('qa-student');await page.getByLabel('密码',{exact:true}).fill('fixture');await page.getByRole('button',{name:'登录 WordFlow'}).click();
 await page.getByText('403 / 没有权限').waitFor();await page.getByRole('button',{name:'回到学习工作台'}).click();
 await page.getByText('发布库未加载：模拟离线',{exact:false}).waitFor();await page.getByText('已跟踪 3 词',{exact:false}).waitFor();
 await page.getByLabel('搜索场景').fill('strong wind');await page.getByRole('button',{name:/内置课程.*strong wind/i}).first().click();
 assert.equal(await page.locator('.scene-photo').count(),0);await page.getByLabel('填写空缺的英文').fill('wind');await page.getByRole('button',{name:'检查答案'}).click();await page.locator('.scene-photo').waitFor();
 assert.equal(await page.locator('.scene-photo').evaluate(n=>n.complete&&n.naturalWidth>0),true);assert.ok((await page.locator('.scene-photo').getAttribute('src')).endsWith('wind_windsock.jpg'));await page.getByRole('button',{name:'进入第二个场景'}).click();
 await page.getByRole('button',{name:'查看答案'}).click();await page.getByRole('button',{name:'结束本次练习'}).click();await page.getByText('两轮练习已完成').waitFor();
 const overflow=await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth);assert.equal(overflow,false);
 await page.getByRole('button',{name:'退出'}).click();await page.getByRole('button',{name:'登录 WordFlow'}).waitFor();assert.equal(await page.getByText('两轮练习已完成').count(),0);assert.deepEqual(errors,[]);console.log('PASS frontend contract, width '+width+', student 403, server error, correct wind image hidden prior to answer, both rounds, isolated logout, no overflow or JS crash');await ctx.close();
 }
}finally{await browser?.close();server.kill()}
