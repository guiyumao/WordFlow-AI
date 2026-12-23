/* Frontend-only management-console checks using synthetic HTTP responses. Never bundled. */
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {existsSync} from 'node:fs';
import {setTimeout as sleep} from 'node:timers/promises';
const {chromium}=await import(process.env.WORDFLOW_PLAYWRIGHT||'playwright');
const root='http://127.0.0.1:5418',server=spawn(process.execPath,['node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','5418','--strictPort'],{stdio:'ignore'});
const USERS={
  'qa-student':{id:'u-student',username:'qa-student',role:'student'},
  'qa-editor':{id:'u-editor',username:'qa-editor',role:'content_editor'},
  'qa-reviewer':{id:'u-reviewer',username:'qa-reviewer',role:'reviewer'},
  'qa-admin':{id:'u-admin',username:'qa-admin',role:'admin'},
  'qa-unknown':{id:'u-unknown',username:'qa-unknown',role:'wizard'},
};
const STAFF=new Set(['content_editor','reviewer','admin']);
let browser;
try{
  let ready=false;
  for(let i=0;i<80;i++){try{if((await fetch(root)).ok){ready=true;break}}catch{}await sleep(100)}
  assert.equal(ready,true,'vite preview did not start; run npm run build first');
  // Playwright's own browser download, a pinned binary, or a local Chrome/Edge.
  const candidates=[process.env.CHROMIUM_PATH,chromium.executablePath(),
    'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    '/usr/bin/chromium','/usr/bin/google-chrome'].filter(p=>p&&existsSync(p));
  for(const executablePath of candidates){
    try{browser=await chromium.launch({executablePath,args:['--no-sandbox']});break}catch{}
  }
  assert.ok(browser,'No Chromium-compatible browser found; set CHROMIUM_PATH or install Playwright browsers');
  for(const width of [390,1280]){
    const ctx=await browser.newContext({viewport:{width,height:850}}),page=await ctx.newPage();
    page.setDefaultTimeout(8000);
    const errors=[],requests=[];let current=null;
    page.on('pageerror',e=>errors.push(String(e)));
    page.on('request',r=>requests.push(new URL(r.url()).pathname));
    const envelope=(data,message='ok',status=200,code=0)=>({status,json:{code,message,data}});
    const reply=(r,data,message='ok',status=200,code=0)=>r.fulfill(envelope(data,message,status,code));
    await page.route('**/api/v1/**',r=>{
      const p=new URL(r.request().url()).pathname;
      if(p==='/api/v1/auth/login'){
        const body=r.request().postDataJSON()||{};
        current=USERS[body.username]||null;
        return current?reply(r,{user:current,access_token:'stubA',refresh_token:'stubR'}):reply(r,null,'账号或密码错误',401,401);
      }
      if(p==='/api/v1/auth/me')return current?reply(r,{user:current}):reply(r,null,'请先登录',401,401);
      if(p==='/api/v1/auth/refresh')return current?reply(r,{user:current,access_token:'stubA',refresh_token:'stubR'}):reply(r,null,'会话已到期',401,401);
      if(p==='/api/v1/auth/logout'){current=null;return reply(r,null)}
      if(p.startsWith('/api/v1/admin/')){
        if(!current||!STAFF.has(current.role))return reply(r,null,'没有权限',403,403);
        if(p.startsWith('/api/v1/admin/scenes?')||p==='/api/v1/admin/scenes')return reply(r,{items:[],total:0});
        if(p.endsWith('/versions')||p.endsWith('/audit'))return reply(r,{items:[]});
        if(p==='/api/v1/admin/users')return reply(r,[]);
        return reply(r,{});
      }
      return reply(r,null,'接口不存在',404,404);
    });
    await page.route('**/baseline/**',r=>r.fulfill({status:404,body:'not found'}));

    const at=async path=>page.waitForFunction(p=>location.pathname===p,path);
    const login=async name=>{
      await page.getByLabel('用户名').fill(name);
      await page.getByLabel('密码',{exact:true}).fill('fixture');
      await page.getByRole('button',{name:'登录 WordFlow'}).click();
    };
    const logout=async()=>{
      const deniedButton=page.getByRole('button',{name:'退出登录'});
      if(await deniedButton.count())await deniedButton.click();
      else await page.getByRole('button',{name:'退出',exact:true}).click();
      await page.getByRole('button',{name:'登录 WordFlow'}).waitFor();
    };
    const noOverflow=async()=>assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);

    // 1. Root while signed out is the management login page, with no registration copy.
    await page.goto(root+'/');
    await page.getByRole('button',{name:'登录 WordFlow'}).waitFor();
    assert.match(await page.title(),/内容管理/);
    assert.equal((await page.locator('body').innerText()).includes('注册'),false);
    await noOverflow();

    // 2. Student is refused with no learning entry and no management/learner requests.
    requests.length=0;
    await login('qa-student');
    await page.getByText('403 / 仅限内容管理').waitFor();
    await page.getByText('Web 管理端仅面向内容管理员，学习请使用 Android 应用',{exact:false}).waitFor();
    assert.equal(requests.some(p=>p.startsWith('/baseline/')),false);
    assert.equal(requests.some(p=>p==='/learn'||p.startsWith('/learn/')),false);
    assert.equal(requests.some(p=>p.startsWith('/api/v1/admin/')),false);
    assert.equal(await page.getByRole('button',{name:'退出登录'}).count(),1);
    await noOverflow();
    await logout();
    await at('/login');

    // 3. Staff land on /admin and only then load management data.
    await login('qa-admin');
    await at('/admin');
    await page.getByRole('heading',{name:'场景内容工作台'}).waitFor();
    assert.equal(requests.some(p=>p.startsWith('/api/v1/admin/scenes')),true);

    // 4. Legacy entry paths redirect via replaceState for a signed-in staff member.
    await page.evaluate("history.pushState({}, '', '/learn');window.dispatchEvent(new PopStateEvent('popstate'))");
    await at('/admin');
    await page.getByRole('heading',{name:'场景内容工作台'}).waitFor();
    await page.evaluate("history.pushState({}, '', '/login');window.dispatchEvent(new PopStateEvent('popstate'))");
    await at('/admin');
    await page.evaluate("history.pushState({}, '', '/');window.dispatchEvent(new PopStateEvent('popstate'))");
    await at('/admin');
    await logout();

    // 5. A fresh /learn load also lands in the console after a staff login.
    await page.goto(root+'/learn');
    await login('qa-admin');
    await at('/admin');
    await logout();

    // 6. The other two editorial roles use the same console.
    for(const name of ['qa-editor','qa-reviewer']){
      await page.goto(root+'/');
      await login(name);
      await at('/admin');
      await page.getByRole('heading',{name:'场景内容工作台'}).waitFor();
      await logout();
    }

    // 7. An illegal role from session refresh gets a readable refusal, not the console.
    await page.goto(root+'/login');
    await login('qa-admin');
    await at('/admin');
    current={...USERS['qa-unknown']};
    await page.evaluate("window.dispatchEvent(new PopStateEvent('popstate'))");
    await page.getByText('账号角色不可识别').waitFor();
    assert.equal(await page.getByRole('heading',{name:'场景内容工作台'}).count(),0);
    const before=requests.length;
    await sleep(200);
    assert.equal(requests.slice(before).some(p=>p.startsWith('/api/v1/admin/')),false);
    await logout();

    // 8. An illegal role at login is refused by the client whitelist with a readable message.
    await page.goto(root+'/login');
    await login('qa-unknown');
    await page.getByText('账号角色不可识别').waitFor();
    assert.equal(await page.getByRole('button',{name:'登录 WordFlow'}).isVisible(),true);

    // 9. Unknown paths show the 404 page and return to the management entry.
    // Vite preview has no SPA catch-all, so drive the same path via popstate.
    await page.goto(root+'/login');
    await page.evaluate("history.pushState({}, '', '/no-such-page');window.dispatchEvent(new PopStateEvent('popstate'))");
    await at('/no-such-page');
    await page.getByText('没有这个页面').waitFor();
    await page.getByRole('button',{name:'返回管理端入口'}).click();
    await page.getByRole('button',{name:'登录 WordFlow'}).waitFor();
    await noOverflow();
    assert.deepEqual(errors,[]);
    console.log(`PASS browser-smoke ${width}px: login/refusal/console/legacy redirect/logout/404, no learner requests or page errors`);
    await ctx.close();
  }
}finally{await browser?.close();server.kill()}
