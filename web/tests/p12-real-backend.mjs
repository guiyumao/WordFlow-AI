// P12 真实后端浏览器验收：Vite preview(4173) → FastAPI(8019) → 云库登录 + 本地 P12 文件库。
// 运行：node tests/p12-real-backend.mjs（WF_QA_PASSWORD 由验收命令注入，脚本不保存口令）
// 仅使用隔离 QA 账号（qa_p12a_*）与自有/明确许可测试素材；默认不发起付费模型调用。
import {createRequire} from 'node:module';
import {mkdirSync,writeFileSync,readFileSync,existsSync} from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const require=createRequire(import.meta.url);
const here=path.dirname(fileURLToPath(import.meta.url));
const root=path.resolve(here,'..','..');
const OUT=path.join(root,'docs','acceptance','P12');
const SHOTS=path.join(OUT,'screenshots');
const MEDIA=path.join(OUT,'test-media');
mkdirSync(SHOTS,{recursive:true});mkdirSync(OUT,{recursive:true});

function loadPlaywright(){
  for(const c of [process.env.WORDFLOW_PLAYWRIGHT,'playwright','C:/Users/wdx/node_modules/playwright',path.join(root,'node_modules','playwright')].filter(Boolean)){
    try{const m=require(c);if(m.chromium)return m}catch{/* next */}
  }
  throw new Error('playwright not found');
}
const pw=loadPlaywright();
const BASE=process.env.WF_BASE||'http://127.0.0.1:4173';
const API=process.env.WF_API||'http://127.0.0.1:8019/api/v1';
const PASSWORD=process.env.WF_QA_PASSWORD;
const RUN=process.env.WF_RUN||'p12a';
if(!PASSWORD)throw new Error('missing WF_QA_PASSWORD');
const state=JSON.parse(readFileSync(path.join(root,'wordflow-backend','_p10_qa_state.json'),'utf8'));
const accounts=state.runs[RUN]?.accounts;
if(!accounts)throw new Error('missing QA accounts for '+RUN);

const results=[];
const record=(id,name,status,detail)=>{results.push({id,name,status,detail:detail||''});console.log(`${status} ${id} ${name}${detail?' — '+detail:''}`)};
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const logLines=[];const note=(...a)=>{const s=a.join(' ');console.log('  '+s);logLines.push(s)};

async function api(method,urlPath,token,body,attempts=3){
  let lastErr;
  for(let i=1;i<=attempts;i++){
    try{
      const r=await fetch(API+urlPath,{method,headers:{Accept:'application/json',...(body!==undefined?{'Content-Type':'application/json'}:{}),...(token?{Authorization:'Bearer '+token}:{})},body:body!==undefined?JSON.stringify(body):undefined});
      const text=await r.text();let e;try{e=JSON.parse(text)}catch{throw new Error('non-json '+r.status+' '+text.slice(0,120))}
      if(!r.ok||e.code!==0){const er=new Error(e.message||`HTTP ${r.status}`);er.status=r.status;throw er}
      return e.data;
    }catch(e){lastErr=e;if(e.status&&e.status<500)throw e;await sleep(800*i)}
  }
  throw lastErr;
}
async function apiMultipart(urlPath,token,form){
  const r=await fetch(API+urlPath,{method:'POST',headers:{Accept:'application/json',Authorization:'Bearer '+token},body:form});
  const text=await r.text();let e;try{e=JSON.parse(text)}catch{throw new Error('non-json '+r.status+' '+text.slice(0,120))}
  if(!r.ok||e.code!==0){const er=new Error(e.message||`HTTP ${r.status}`);er.status=r.status;throw er}
  return e.data;
}
async function apiLogin(role){
  const a=accounts[role];
  const d=await api('POST','/auth/login',null,{username:a.username,password:PASSWORD,device:{device_id:`qa-p12-browser-${role}`,device_name:'P12 QA browser',platform:'web',app_version:'1.3.0'}});
  return {role,token:d.access_token,user:d.user,username:a.username};
}
const login={};
async function bootApi(){for(const r of ['admin','editor','reviewer','student'])login[r]=await apiLogin(r)}

const photosManifest=JSON.parse(readFileSync(path.join(root,'app','src','main','assets','scene_photos','manifest.json'),'utf8'));
const clipsDoc=JSON.parse(readFileSync(path.join(root,'app','src','main','assets','clips','clips.json'),'utf8'));
const testSources=JSON.parse(readFileSync(path.join(MEDIA,'test-media-sources.json'),'utf8'));
const photoMeta=file=>photosManifest.find(x=>x.file===file);
const testMeta=file=>testSources.find(x=>x.file===file);

async function uploadAsset(spec){
  const fd=new FormData();
  fd.append('file',new Blob([readFileSync(spec.filePath)],{type:spec.mime}),spec.fileName);
  for(const [k,v] of Object.entries(spec.fields)){if(v!==undefined&&v!==null&&v!=='')fd.append(k,typeof v==='string'?v:JSON.stringify(v))}
  return apiMultipart('/p12/admin/assets',login.editor.token,fd);
}
async function approveAsset(assetId,version,noteText='P12 QA approve'){
  return api('POST',`/p12/admin/assets/${assetId}/versions/${version}/review`,login.reviewer.token,{decision:'approve',note:noteText});
}
async function addAndApprove(spec){
  const a=await uploadAsset(spec);
  if(a.current.version!==1)throw new Error('unexpected version');
  await approveAsset(a.asset_id,1);
  return a;
}
function assetFieldsFromPhoto(entry,extra={}){
  return {title:entry.title,origin:'existing_licensed',alt_text:entry.caption,language:'en',source:entry.source,author:entry.author,
    license:entry.license,license_basis:`app/src/main/assets/scene_photos/manifest.json：${entry.licenseUrl}；${entry.changes}；例句「${entry.sentence}」`,
    attribution:`${entry.author} · ${entry.license} · ${entry.title}`,...extra};
}
function sapiFields(title,extra={}){
  return {title,origin:'self_authored_test',alt_text:'',language:'en',source:'local://wordflow/p12/windows-sapi-test',
    author:'Microsoft Zira Desktop (Windows SAPI) / WordFlow P12 test fixture',license:'PROJECT_TEST_ASSET',
    license_basis:'Windows 本机 SAPI 合成语音，仅用于 P12 验收；项目自有测试音频，不上传公网。',
    attribution:'WordFlow P12 test fixture · Windows SAPI',...extra};
}
function selfImageFields(file,extra={}){
  const m=testMeta(file);
  return {title:m.title,origin:'self_authored_test',alt_text:m.caption,language:'zh',source:m.source,author:m.author,license:m.license,
    license_basis:m.basis,attribution:`${m.author} · ${m.license} · TEST ASSET`,...extra};
}

/* ---------------- seed through real HTTP API ---------------- */
const assetIds={};
const scenes={};
function stage(sentence,translation,answer,prompt,hint,mask,accepted=[]){
  return {sentence,translation,answer,accepted_answers:accepted,prompt,hint,mask};
}
function fourStages(phrase,{sentence,sentenceB,translation,translationB,meaning,meaningAccepted=[],hintMeaning,hintWord}){
  return {
    understand:stage(sentence,translation,meaning,`理解：句中「${phrase}」在语境中的意思是什么？`,hintMeaning,phrase,meaningAccepted),
    recall:stage(sentenceB||sentence,translationB||translation,phrase,'回忆：根据被打码的句子与释义，写出目标短语。',hintWord,phrase),
    transfer:stage(sentenceB||sentence,translationB||translation,phrase,'迁移：补全被打码的句子，写出目标短语。',hintWord,phrase),
    review:stage(sentenceB||sentence,translationB||translation,phrase,'复盘：写出本场景目标短语（或输入“没记住”）。','回看本场景例句。',phrase,[phrase,'没记住']),
  };
}
async function publishScene(sceneId,meta,stages,bindings){
  let s=await api('POST','/p12/admin/scenes',login.editor.token,{scene_id:sceneId,title:meta.title,word:meta.word,sense_id:meta.sense_id,meaning_zh:meta.meaning_zh,stages});
  for(const b of bindings){
    s=await api('POST',`/p12/admin/scenes/${sceneId}/bindings`,login.editor.token,{revision:s.revision,...b});
  }
  s=await api('POST',`/p12/admin/scenes/${sceneId}/submit`,login.editor.token,{revision:s.revision});
  s=await api('POST',`/p12/admin/scenes/${sceneId}/approve`,login.reviewer.token,{revision:s.revision,reason:'P12 QA 内容审核通过'});
  s=await api('POST',`/p12/admin/scenes/${sceneId}/publish`,login.reviewer.token,{revision:s.revision,reason:'P12 QA 发布'});
  return s;
}

async function seed(){
  const wind=photoMeta('wind_windsock.jpg'),coil=photoMeta('wind_coil_usb.jpg');
  const clip=clipsDoc.clips.find(c=>c.id==='tos_abort'),film=clipsDoc.film;
  const specs=[
    {assetId:'a-wind-windsock',filePath:path.join(MEDIA,'existing-licensed-wind_windsock.jpg'),fileName:'wind_windsock.jpg',mime:'image/jpeg',fields:assetFieldsFromPhoto(wind)},
    {assetId:'a-wind-coil',filePath:path.join(MEDIA,'existing-licensed-wind_coil_usb.jpg'),fileName:'wind_coil_usb.jpg',mime:'image/jpeg',fields:assetFieldsFromPhoto(coil)},
    {assetId:'a-audio-strong-wind',filePath:path.join(MEDIA,'test-sentence-strong-wind.wav'),fileName:'test-sentence-strong-wind.wav',mime:'audio/wav',fields:sapiFields('测试发音 · A strong wind lifted the windsock at the airfield.')},
    {assetId:'a-audio-wind-usb',filePath:path.join(MEDIA,'test-sentence-wind-usb.wav'),fileName:'test-sentence-wind-usb.wav',mime:'audio/wav',fields:sapiFields('测试发音 · Please wind the USB cable into a loop before you tie it.')},
    {assetId:'a-audio-abort',filePath:path.join(MEDIA,'test-sentence-abort.wav'),fileName:'test-sentence-abort.wav',mime:'audio/wav',fields:sapiFields('测试发音 · Captain! We have to abort!')},
    {assetId:'a-video-abort',filePath:path.join(MEDIA,'existing-licensed-tos_abort.mp4'),fileName:'tos_abort.mp4',mime:'video/mp4',fields:{title:'Tears of Steel · Captain! We have to abort!（授权测试片段）',origin:'existing_licensed',alt_text:'',language:'en',
      source:film.source,author:film.author,license:film.license,license_basis:`app/src/main/assets/clips/clips.json：${film.note}；Tears of Steel (${film.year})；仅语言学习片段`,
      attribution:'Tears of Steel © Blender Foundation, CC BY 3.0',duration_ms:String(clip.durationMs),subtitles:clip.lines.map(l=>({start_ms:l.startMs,end_ms:l.endMs,text:l.en}))}},
    {assetId:'a-test-loop',filePath:path.join(MEDIA,'self-test-loop.png'),fileName:'self-test-loop.png',mime:'image/png',fields:selfImageFields('self-test-loop.png')},
    {assetId:'a-test-spool',filePath:path.join(MEDIA,'self-test-spool.png'),fileName:'self-test-spool.png',mime:'image/png',fields:selfImageFields('self-test-spool.png')},
    {assetId:'a-fault-audio',filePath:path.join(MEDIA,'test-sentence-strong-wind.wav'),fileName:'fault-audio.wav',mime:'audio/wav',fields:sapiFields('故障回退测试音频（发布后故意损坏，仅验收）')},
    {assetId:'a-fault-video',filePath:path.join(MEDIA,'existing-licensed-tos_abort.mp4'),fileName:'fault-video.mp4',mime:'video/mp4',fields:{title:'故障回退测试视频（发布后故意损坏，仅验收）',origin:'existing_licensed',alt_text:'',language:'en',
      source:film.source,author:film.author,license:film.license,license_basis:`app/src/main/assets/clips/clips.json：${film.note}；仅 P12 故障回退验收`,
      attribution:'Tears of Steel © Blender Foundation, CC BY 3.0',duration_ms:String(clip.durationMs),subtitles:clip.lines.map(l=>({start_ms:l.startMs,end_ms:l.endMs,text:l.en}))}},
  ];
  for(const spec of specs){
    const a=await addAndApprove({...spec,fields:{...spec.fields,asset_id:spec.assetId}});
    assetIds[spec.assetId]=a.asset_id;
  }

  scenes['p12-strong-wind']=await publishScene('p12-strong-wind',
    {title:'强风 · 机场风向袋',word:'strong wind',sense_id:'wind_air_strong',meaning_zh:'强风'},
    fourStages('strong wind',{sentence:wind.sentence,translation:'强风把机场的风向袋吹了起来。',meaning:'强风',meaningAccepted:['大风'],
      hintMeaning:'和风力的大小有关，指风很强。',hintWord:'两个单词：strong + wind。'}),
    [{stage:'understand',role:'image',asset_id:assetIds['a-wind-windsock'],asset_version:1},
     {stage:'understand',role:'audio',asset_id:assetIds['a-audio-strong-wind'],asset_version:1},
     {stage:'recall',role:'image',asset_id:assetIds['a-wind-windsock'],asset_version:1},
     {stage:'transfer',role:'image',asset_id:assetIds['a-wind-windsock'],asset_version:1},
     {stage:'review',role:'image',asset_id:assetIds['a-wind-windsock'],asset_version:1}]);

  scenes['p12-wind-usb']=await publishScene('p12-wind-usb',
    {title:'绕线 · USB 线',word:'wind the USB cable',sense_id:'wind_twist_cable',meaning_zh:'把 USB 线绕成圈'},
    fourStages('wind the USB cable',{sentence:coil.sentence,translation:'请先把 USB 线绕成圈再捆好。',meaning:'缠绕',meaningAccepted:['绕线','绕成圈'],
      hintMeaning:'这里 wind 不是“风”，而是动作：把线绕起来。',hintWord:'三个词：wind + the + USB cable。'}),
    [{stage:'understand',role:'image',asset_id:assetIds['a-wind-coil'],asset_version:1},
     {stage:'understand',role:'audio',asset_id:assetIds['a-audio-wind-usb'],asset_version:1},
     {stage:'recall',role:'image',asset_id:assetIds['a-wind-coil'],asset_version:1},
     {stage:'transfer',role:'image',asset_id:assetIds['a-wind-coil'],asset_version:1},
     {stage:'review',role:'image',asset_id:assetIds['a-wind-coil'],asset_version:1}]);

  const loopSentence='Please wind the USB cable into a loop before you tie it.';
  const spoolSentence='She likes to wind the USB cable around the spool before a trip.';
  const sameStages={
    understand:stage(loopSentence,'请先把 USB 线绕成圈再捆好。','wind the USB cable','理解：补全句子并写出目标短语。','先绕成圈再捆好。','wind the USB cable'),
    recall:stage(spoolSentence,'旅行前她喜欢把 USB 线绕到线轴上。','wind the USB cable','回忆：根据被打码的句子与释义，写出目标短语。','注意两个句子的场景不同。','wind the USB cable'),
    transfer:stage(spoolSentence,'旅行前她喜欢把 USB 线绕到线轴上。','wind the USB cable','迁移：补全句子，写出目标短语。','和线轴 spool 搭配。','wind the USB cable'),
    review:stage(loopSentence,'请先把 USB 线绕成圈再捆好。','wind the USB cable','复盘：写出本场景目标短语。','回看例句。','wind the USB cable',['wind the USB cable','没记住']),
  };
  scenes['p12-same-phrase']=await publishScene('p12-same-phrase',
    {title:'同一短语 · 两种例句与资源',word:'wind the USB cable',sense_id:'wind_twist_travel',meaning_zh:'把线绕成圈/绕到线轴上'},
    sameStages,
    [{stage:'understand',role:'image',asset_id:assetIds['a-test-loop'],asset_version:1},
     {stage:'recall',role:'image',asset_id:assetIds['a-test-spool'],asset_version:1},
     {stage:'transfer',role:'image',asset_id:assetIds['a-test-spool'],asset_version:1},
     {stage:'review',role:'image',asset_id:assetIds['a-test-loop'],asset_version:1}]);

  scenes['p12-abort-video']=await publishScene('p12-abort-video',
    {title:'舰长，我们必须中止（Tears of Steel 授权测试片段）',word:'abort',sense_id:'abort_stop',meaning_zh:'中止；停止'},
    fourStages('abort',{sentence:'Captain! We have to abort!',translation:'舰长！我们必须中止！',meaning:'中止',meaningAccepted:['终止','放弃'],
      hintMeaning:'紧急情况下停止任务。',hintWord:'短动词，以 a 开头。'}),
    [{stage:'understand',role:'video',asset_id:assetIds['a-video-abort'],asset_version:1,start_ms:2000,end_ms:4000},
     {stage:'understand',role:'audio',asset_id:assetIds['a-audio-abort'],asset_version:1},
     {stage:'recall',role:'audio',asset_id:assetIds['a-audio-abort'],asset_version:1},
     {stage:'transfer',role:'audio',asset_id:assetIds['a-audio-abort'],asset_version:1}]);

  scenes['p12-faults']=await publishScene('p12-faults',
    {title:'故障回退测试（故意损坏音频/视频，仅验收）',word:'abort',sense_id:'abort_fault_test',meaning_zh:'中止（故障测试场景）'},
    fourStages('abort',{sentence:'Captain! We have to abort!',translation:'舰长！我们必须中止！',meaning:'中止',meaningAccepted:['终止'],
      hintMeaning:'故障测试提示。',hintWord:'a 开头。'}),
    [{stage:'understand',role:'audio',asset_id:assetIds['a-fault-audio'],asset_version:1},
     {stage:'understand',role:'video',asset_id:assetIds['a-fault-video'],asset_version:1,start_ms:2000,end_ms:4000}]);
}

/* ---------------- browser helpers ---------------- */
function watchMedia(ctx){
  return ctx.addInitScript(()=>{
    window.__p12={audioPlay:0,audioPause:0,videoPlay:0,videoPause:0,maxConcurrent:0,objectUrls:0,revoked:0,audios:[]};
    const OrigAudio=window.Audio;
    function PatchedAudio(...args){const a=new OrigAudio(...args);window.__p12.audios.push(a);return a}
    PatchedAudio.prototype=OrigAudio.prototype;
    window.Audio=PatchedAudio;
    const origPlay=HTMLMediaElement.prototype.play;
    const origPause=HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.play=function(){
      const st=window.__p12;
      if(this instanceof HTMLAudioElement)st.audioPlay++;else st.videoPlay++;
      queueMicrotask(()=>{const active=[...st.audios,...document.querySelectorAll('video')].filter(x=>!x.paused).length;st.maxConcurrent=Math.max(st.maxConcurrent,active)});
      return origPlay.apply(this,arguments);
    };
    HTMLMediaElement.prototype.pause=function(){
      const st=window.__p12;if(!this.paused){if(this instanceof HTMLAudioElement)st.audioPause++;else st.videoPause++}
      return origPause.apply(this,arguments);
    };
    const origCreate=URL.createObjectURL.bind(URL),origRevoke=URL.revokeObjectURL.bind(URL);
    URL.createObjectURL=function(o){window.__p12.objectUrls++;return origCreate(o)};
    URL.revokeObjectURL=function(u){window.__p12.revoked++;return origRevoke(u)};
  });
}
async function newCtx(browser,width,height){
  const ctx=await browser.newContext({viewport:{width,height},locale:'zh-CN'});
  ctx._errors=[];
  ctx.on('page',p=>{
    p.on('pageerror',e=>ctx._errors.push('pageerror: '+e.message));
  });
  await watchMedia(ctx);
  return ctx;
}
async function shot(page,name){await page.screenshot({path:path.join(SHOTS,name),fullPage:false})}
async function uiLogin(page,role,target='**/learn'){
  await page.goto(BASE+'/login',{waitUntil:'domcontentloaded'});
  await page.fill('input[name=username]',accounts[role].username);
  await page.fill('input[name=password]',PASSWORD);
  await page.click('button.primary.full');
  await page.waitForURL(target,{timeout:30000});
  await page.locator('main.learner, main.admin').first().waitFor({state:'visible',timeout:20000});
}
async function openP12(page){
  await page.locator('main.wf-shell').waitFor({state:'visible',timeout:20000});
  if(!(await page.locator('section.p12').count())){
    await page.locator('[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible').first().click();
    await page.locator('[data-testid="tool-p12"]').waitFor({state:'visible',timeout:15000});
    await page.locator('[data-testid="tool-p12"]').click();
  }
  await page.locator('.p12').waitFor({state:'visible',timeout:15000});
  await page.locator('.p12 [data-testid="p12-refresh"]').click();
  await sleep(600);
  await page.waitForFunction(()=>document.querySelectorAll('.p12-scene-card').length>0,{timeout:20000});
}
async function openScene(page,sceneId){
  await page.locator(`[data-testid="p12-scene-${sceneId}"]`).click();
  await page.locator(`.p12-scene[data-scene="${sceneId}"] [data-testid="p12-masked"]`).waitFor({state:'visible',timeout:15000});
}
async function selectStage(page,stage){
  await page.locator(`[data-testid="p12-stage-${stage}"]`).click();
  await page.waitForFunction(()=>document.querySelector('[data-testid="p12-masked"]')?.textContent?.length>0,{timeout:5000});
}
async function answerStage(page,stage,answer,{hint=false}={}){
  await selectStage(page,stage);
  await sleep(120);
  if(await page.locator('[data-testid="p12-reveal"]').isVisible().catch(()=>false))return;
  if(hint){await page.locator('[data-testid="p12-hint"]').click();await page.locator('[data-testid="p12-hint-text"]').waitFor({state:'visible',timeout:8000})}
  await page.locator('[data-testid="p12-answer-input"]').fill(answer);
  await page.locator('[data-testid="p12-submit"]').click();
  await page.locator('[data-testid="p12-reveal"]').waitFor({state:'visible',timeout:12000});
}
async function waitMsg(page,substr,timeout=15000){
  await page.waitForFunction(s=>document.querySelector('[data-testid="p12a-msg"]')?.textContent?.includes(s),substr,{timeout});
  await sleep(550);
}
async function waitImageLoaded(page,assetId){
  await page.waitForFunction(id=>{const img=document.querySelector(`.p12-media-card[data-asset="${id}"] [data-testid="p12-image"]`);return img&&img.complete&&img.naturalWidth>0},assetId,{timeout:12000});
}
async function cardsOf(page){return page.locator('.p12-media-card').evaluateAll(els=>els.map(e=>({role:e.getAttribute('data-role'),asset:e.getAttribute('data-asset'),version:e.getAttribute('data-version'),text:e.textContent||''})))}

/* ---------------- main ---------------- */
const browser=await pw.chromium.launch({channel:'chrome',headless:true,args:['--no-sandbox','--autoplay-policy=no-user-gesture-required']});
try{
  await bootApi();
  await seed();
  record('SETUP','seed assets/scenes via real API','PASS',`assets=${Object.keys(assetIds).length}, scenes=${Object.keys(scenes).length}`);

  /* ================= P12-02 API per-stage asset IDs ================= */
  const sameFpRes={};
  for(const st of ['understand','recall','transfer','review']){
    const r=await api('POST','/p12/learn/scenes/p12-same-phrase/answer',login.student.token,{stage:st,answer:'wind the USB cable',hint_used:false});
    sameFpRes[st]=r.media.map(m=>`${m.asset_id}@${m.asset_version}`);
  }
  const stageDiff=sameFpRes.understand[0]!==sameFpRes.recall[0]&&sameFpRes.recall[0]===sameFpRes.transfer[0]&&sameFpRes.review[0]===sameFpRes.understand[0];
  record('P12-02','同短语不同例句按阶段绑定不同资源 ID',stageDiff? 'PASS':'FAIL',JSON.stringify(sameFpRes));

  /* ================= learner desktop ================= */
  const ctx=await newCtx(browser,1280,900);
  const page=await ctx.newPage();
  await uiLogin(page,'student');
  await openP12(page);
  await openScene(page,'p12-strong-wind');

  /* P12-01 + P12-04 locked/reveal */
  const lockedDom=await page.locator('.p12-scene').evaluate(el=>({imgs:el.querySelectorAll('img').length,audios:el.querySelectorAll('audio,video').length,text:el.textContent}));
  const lockedOk=lockedDom.imgs===0&&lockedDom.audios===0&&lockedDom.text.includes('答题前')&&lockedDom.text.includes('____');
  await shot(page,'p12-web-01-locked-strong-wind.png');
  await answerStage(page,'understand','强风');
  await waitImageLoaded(page,'a-wind-windsock');
  const cardsA=await cardsOf(page);
  const revealText=await page.locator('[data-testid="p12-reveal"]').innerText();
  const revealOk=cardsA.some(c=>c.role==='image'&&c.asset==='a-wind-windsock')&&cardsA.some(c=>c.role==='audio'&&c.asset==='a-audio-strong-wind')
    &&revealText.includes('A strong wind lifted the windsock at the airfield.')&&revealText.includes('Kreuzschnabel')&&revealText.includes('CC BY-SA 3.0');
  await page.locator('[data-testid="p12-audio-play"]').click();
  await sleep(500);
  await shot(page,'p12-web-02-reveal-strong-wind.png');
  note('strong-wind cards',JSON.stringify(cardsA));

  await openScene(page,'p12-wind-usb');
  await answerStage(page,'understand','强风');
  await waitImageLoaded(page,'a-wind-coil');
  const cardsB=await cardsOf(page);
  const verdictB=await page.locator('[data-testid="p12-verdict"]').innerText();
  const distinctionOk=cardsB.some(c=>c.asset==='a-wind-coil')&&!cardsB.some(c=>c.asset==='a-wind-windsock')&&verdictB.includes('回答不正确');
  await shot(page,'p12-web-03-reveal-wind-usb.png');
  record('P12-01','strong wind 与 wind the USB cable 同词异义资源区分',lockedOk&&revealOk&&distinctionOk?'PASS':'FAIL',
    `locked=${lockedOk}, reveal=${revealOk}, distinct=${distinctionOk}`);
  record('P12-04','答题前隐藏、答题后展示相符媒体/来源（缺图/损坏/TTS/权限另行验证）',lockedOk&&revealOk?'PASS':'FAIL',`hiddenFields=${lockedOk}, revealedWithSource=${revealOk}`);

  /* four stages + hint honesty + recording permission denied */
  await openScene(page,'p12-strong-wind');
  await answerStage(page,'recall','strong wind',{hint:true});
  const hintFlag=await page.locator('[data-testid="p12-graded-hint"]').isVisible();
  await selectStage(page,'transfer');
  await page.locator('[data-testid="p12-answer-input"]').fill('strong wind');
  await page.locator('[data-testid="p12-submit"]').click();
  await page.locator('[data-testid="p12-reveal"]').waitFor({state:'visible',timeout:10000});
  await selectStage(page,'review');
  await page.locator('[data-testid="p12-answer-input"]').fill('strong wind');
  await page.locator('[data-testid="p12-submit"]').click();
  await page.locator('[data-testid="p12-reveal"]').waitFor({state:'visible',timeout:10000});
  await page.evaluate(()=>{Object.defineProperty(navigator.mediaDevices,'getUserMedia',{value:async()=>{throw Object.assign(new Error('denied'),{name:'NotAllowedError'})},configurable:true})});
  await page.locator('[data-testid="p12-rec-start"]').click();
  await page.waitForFunction(()=>document.querySelector('[data-testid="p12-rec-notice"]')?.textContent?.includes('麦克风权限'),{timeout:8000}).catch(()=>{});
  const recText=await page.locator('[data-testid="p12-rec-notice"]').innerText().catch(()=>'');
  const recStateText=await page.locator('[data-testid="p12-rec-state"]').innerText();
  const acousticText=await page.locator('[data-testid="p12-reveal"]').innerText();
  const fourOk=hintFlag&&recText.includes('麦克风权限')&&recStateText.includes('denied')&&acousticText.includes('不显示声学评分')&&acousticText.includes('录音只保存在本机');
  await shot(page,'p12-web-04-four-stages-recording-denied.png');
  record('P12-04b','提示标记、四阶段、录音权限拒绝仍可完成文本训练且无声学评分',fourOk?'PASS':'FAIL',`hintFlag=${hintFlag}, rec=${recStateText}, notice=${recText.slice(0,40)}`);

  /* TTS failure fallback */
  const origSsu=await page.evaluateHandle(()=>window.SpeechSynthesisUtterance);
  await answerStage(page,'understand','强风');
  await page.locator('[data-testid="p12-reveal"]').waitFor({state:'visible',timeout:8000});
  await page.evaluate(()=>{Object.defineProperty(window,'SpeechSynthesisUtterance',{value:undefined,configurable:true})});
  await page.locator('[data-testid="p12-tts"]').first().click();
  await page.waitForFunction(()=>document.querySelector('[data-testid="p12-tts-notice"]')?.textContent?.length>0,{timeout:5000}).catch(()=>{});
  const ttsNotice=await page.locator('[data-testid="p12-tts-notice"]').innerText().catch(()=>'');
  await page.evaluate(v=>{Object.defineProperty(window,'SpeechSynthesisUtterance',{value:v,configurable:true})},origSsu);
  record('P12-04c','TTS 不可用时回退完整文字且不显示发音评分',ttsNotice.includes('TTS')&&ttsNotice.includes('不显示发音评分')?'PASS':'FAIL',ttsNotice.slice(0,100));

  /* video scene + missing image fallback */
  await page.route('**/api/v1/p12/assets/**',async route=>{await sleep(800);await route.continue().catch(()=>{})});
  await openScene(page,'p12-abort-video');
  await answerStage(page,'understand','中止');
  await page.locator('[data-testid="p12-poster"]').waitFor({state:'visible',timeout:4000}).catch(()=>{});
  const posterShown=await page.locator('[data-testid="p12-poster"]').count();
  if(posterShown)await shot(page,'p12-web-05-video-poster.png');
  await page.unroute('**/api/v1/p12/assets/**');
  await page.locator('[data-testid="p12-video"]').waitFor({state:'visible',timeout:12000});
  await page.waitForFunction(()=>{const v=document.querySelector('[data-testid="p12-video"]');return v&&v.readyState>=1},{timeout:12000}).catch(()=>{});
  await page.locator('[data-testid="p12-video-toggle"]').click();
  await page.waitForFunction(()=>{const v=document.querySelector('[data-testid="p12-video"]');return v&&v.readyState>=2&&!v.paused&&v.currentTime>1.8},{timeout:8000}).catch(()=>{});
  await sleep(250);
  const videoInfo=await page.evaluate(()=>{const v=document.querySelector('[data-testid="p12-video"]');return {exists:!!v,paused:v?.paused,currentTime:v?.currentTime,duration:v?.duration,playbackRate:v?.playbackRate,src:v?.currentSrc?.slice(0,20)}});
  const toggleLabel=await page.locator('[data-testid="p12-video-toggle"]').innerText().catch(()=>'');
  await page.locator('select[aria-label="视频倍速"]').selectOption('1.5');
  const rateAfter=await page.evaluate(()=>document.querySelector('[data-testid="p12-video"]')?.playbackRate);
  await page.locator('[data-testid="p12-video-toggle"]').click();
  const videoCards=await cardsOf(page);
  const videoReveal=await page.locator('[data-testid="p12-reveal"]').innerText();
  const videoOk=videoCards.some(c=>c.role==='video'&&c.asset==='a-video-abort')&&!videoCards.some(c=>c.role==='image')
    &&videoReveal.includes('CC BY 3.0')&&videoReveal.includes('Blender Foundation')&&videoReveal.includes('已有授权素材')
    &&posterShown>0&&videoInfo.paused===false&&Number(videoInfo.currentTime)>1.8&&toggleLabel.includes('暂停')&&Number(rateAfter)===1.5;
  await shot(page,'p12-web-05-video-subtitles.png');
  record('P12-04d','视频海报/播放/倍速/字幕/授权来源，且缺图场景使用音频与文字',videoOk?'PASS':'FAIL',`poster=${posterShown}, video=${JSON.stringify(videoInfo)}, toggle=${toggleLabel}, rateAfter=${rateAfter}, cards=${videoCards.map(c=>c.role).join(',')}`);

  /* corrupt audio + corrupt video on published fault scene */
  const rootData=path.join(root,'wordflow-backend','p12_data','files');
  const origAudio=readFileSync(path.join(rootData,'a-fault-audio','v1.wav'));
  const origVideo=readFileSync(path.join(rootData,'a-fault-video','v1.mp4'));
  writeFileSync(path.join(rootData,'a-fault-audio','v1.wav'),Buffer.from('corrupted-audio-bytes'));
  writeFileSync(path.join(rootData,'a-fault-video','v1.mp4'),Buffer.from('corrupted-video-bytes'));
  try{
    await openScene(page,'p12-faults');
    await answerStage(page,'understand','中止');
    await page.locator('[data-testid="p12-unavailable"]').waitFor({state:'visible',timeout:8000});
    const unavail=await page.locator('[data-testid="p12-unavailable"]').innerText();
    const noMedia=await page.locator('[data-testid="p12-no-media"]').count();
    const audioFallback=await page.locator('[data-testid="p12-audio-fallback"]').innerText().catch(()=>'');
    const cardCount=await page.locator('.p12-media-card').count();
    const ttsFallbackVisible=await page.locator('[data-testid="p12-tts-fallback"]').isVisible().catch(()=>false);
    if(ttsFallbackVisible)await page.locator('[data-testid="p12-tts-fallback"]').click();
    await shot(page,'p12-web-06-corrupt-audio-video-fallback.png');
    const corruptOk=cardCount===0&&noMedia===1&&unavail.includes('audio')&&unavail.includes('video')&&unavail.includes('checksum_mismatch')&&ttsFallbackVisible;
    record('P12-04e','损坏音频与损坏视频被服务端校验拦截并回退文字/发音',corruptOk?'PASS':'FAIL',`cards=${cardCount}, noMedia=${noMedia}, ttsFallbackBtn=${ttsFallbackVisible}, fallback=${audioFallback.slice(0,60)}, unavailable=${unavail.replace(/\s+/g,' ').slice(0,160)}`);
  }finally{
    writeFileSync(path.join(rootData,'a-fault-audio','v1.wav'),origAudio);
    writeFileSync(path.join(rootData,'a-fault-video','v1.mp4'),origVideo);
  }

  /* P12-05 rapid switching 30 times + audio focus/background pause + resource release */
  await openScene(page,'p12-strong-wind');
  const audioResp=page.waitForResponse(r=>r.url().includes('/p12/assets/a-audio-strong-wind/versions/1/file')&&r.status()===200,{timeout:12000}).catch(()=>null);
  await answerStage(page,'understand','强风');
  await audioResp;
  await waitImageLoaded(page,'a-wind-windsock');
  await sleep(350);
  await page.locator('[data-testid="p12-audio-play"]').click();
  await page.waitForFunction(()=>window.__p12.audios.some(a=>!a.paused),{timeout:4000}).catch(async()=>{
    await page.locator('[data-testid="p12-audio-play"]').click().catch(()=>{});
    await sleep(300);
  });
  await sleep(100);
  const playingBefore=await page.evaluate(()=>window.__p12.audios.filter(a=>!a.paused).length);
  await page.evaluate(()=>{Object.defineProperty(document,'visibilityState',{value:'hidden',configurable:true});document.dispatchEvent(new Event('visibilitychange'))});
  await sleep(200);
  const playingAfterHide=await page.evaluate(()=>window.__p12.audios.filter(a=>!a.paused).length);
  const noticeAfterHide=await page.locator('[data-testid="p12-audio-notice"]').innerText().catch(()=>'');
  await page.evaluate(()=>{Object.defineProperty(document,'visibilityState',{value:'visible',configurable:true});document.dispatchEvent(new Event('visibilitychange'))});
  const memBefore=await page.evaluate(()=>performance.memory?performance.memory.usedJSHeapSize:null);
  const scenesList=['p12-strong-wind','p12-wind-usb','p12-abort-video'];
  for(let i=0;i<30;i++){
    if(i%2===0){
      await page.locator(`[data-testid="p12-scene-${scenesList[(i/2)%3] === 'p12-wind-usb'?'p12-strong-wind':'p12-wind-usb'}"]`).click();
      await sleep(30);
    }else{
      const stages=['understand','recall','transfer','review'];
      await page.locator(`[data-testid="p12-stage-${stages[(i>>1)%4]}"]`).click();
      await sleep(20);
    }
  }
  await sleep(1200);
  await openScene(page,'p12-strong-wind');
  await answerStage(page,'understand','强风');
  await waitImageLoaded(page,'a-wind-windsock');
  const finalCards=await cardsOf(page);
  await page.locator('[data-testid="p12-audio-play"]').click();
  await sleep(250);
  const stats=await page.evaluate(()=>({...(window.__p12),audios:undefined,liveObjectUrls:window.__p12.objectUrls-window.__p12.revoked,playing:window.__p12.audios.filter(a=>!a.paused).length}));
  const memAfter=await page.evaluate(()=>performance.memory?performance.memory.usedJSHeapSize:null);
  await selectStage(page,'recall');
  await sleep(200);
  const afterStageSwitch=await page.evaluate(()=>({playingAudios:window.__p12.audios.filter(a=>!a.paused).length,videoPlaying:[...document.querySelectorAll('video')].filter(v=>!v.paused).length,liveObjectUrls:window.__p12.objectUrls-window.__p12.revoked}));
  const rapidOk=finalCards.some(c=>c.role==='image'&&c.asset==='a-wind-windsock')&&!finalCards.some(c=>c.asset==='a-wind-coil')&&stats.maxConcurrent<=1&&playingBefore===1&&playingAfterHide===0&&afterStageSwitch.playingAudios===0&&afterStageSwitch.videoPlaying===0&&afterStageSwitch.liveObjectUrls===0;
  await shot(page,'p12-web-07-rapid-switch-final.png');
  record('P12-05','快速切换 30 次、后台暂停、无音频叠播、错图与资源释放',rapidOk?'PASS':'FAIL',
    `maxConcurrent=${stats.maxConcurrent}, playingBefore=${playingBefore}, afterHide=${playingAfterHide}, afterSwitch=${JSON.stringify(afterStageSwitch)}, finalCards=${finalCards.map(c=>c.asset).join(',')}, memDeltaKB=${memBefore&&memAfter?Math.round((memAfter-memBefore)/1024):'n/a'}, hint=${noticeAfterHide.slice(0,30)}`);

  /* ================= P12-06 offline ================= */
  await openScene(page,'p12-strong-wind');
  await page.locator('[data-testid="p12-offline-toggle"]').click();
  await page.locator('[data-testid="p12-offline-panel"]').waitFor({state:'visible'});
  await page.locator('[data-testid="p12-clear"]').click();
  await sleep(300);
  await page.locator('[data-testid="p12-limit"]').fill('20');
  await page.locator('[data-testid="p12-limit"]').dispatchEvent('input');
  await page.locator('[data-testid="p12-prefetch"]').click();
  await page.waitForFunction(()=>document.querySelector('[data-testid="p12-offline-msg"]')?.textContent?.includes('完成：成功 2'),{timeout:30000});
  const offlineMsg1=await page.locator('[data-testid="p12-offline-msg"]').innerText();
  const offlineEntries=await page.locator('.p12-offline-item').allInnerTexts();
  await shot(page,'p12-web-08-offline-prefetched.png');

  // Simulate media network blocked: cached blobs must serve answer media after a full page reload.
  await page.route('**/api/v1/p12/assets/**',route=>route.abort());
  await page.reload({waitUntil:'domcontentloaded'});
  await openP12(page);await openScene(page,'p12-strong-wind');
  await answerStage(page,'understand','强风');
  await waitImageLoaded(page,'a-wind-windsock');
  const offlineChips=await page.locator('.p12-media-card .p12-chip').allInnerTexts();
  await page.locator('[data-testid="p12-audio-play"]').click();
  await sleep(300);
  const offlinePlay=await page.evaluate(()=>window.__p12.audios.filter(a=>!a.paused).length);
  await shot(page,'p12-web-09-offline-playback.png');
  await page.unroute('**/api/v1/p12/assets/**');
  const offlineOk=offlineMsg1.includes('成功 2')&&offlineEntries.some(x=>x.includes('a-wind-windsock@1'))&&offlineChips.filter(x=>x==='离线缓存').length>=2&&offlinePlay===1;
  note('offline chips',offlineChips.join('|'));

  // Low space
  await page.locator('[data-testid="p12-offline-toggle"]').click().catch(()=>{});
  if(!(await page.locator('[data-testid="p12-offline-panel"]').isVisible()))await page.locator('[data-testid="p12-offline-toggle"]').click();
  await page.locator('[data-testid="p12-clear"]').click();await sleep(250);
  await page.locator('[data-testid="p12-limit"]').fill('0.001');await page.locator('[data-testid="p12-limit"]').dispatchEvent('input');
  await page.locator('[data-testid="p12-prefetch"]').click();
  await page.waitForFunction(()=>{const t=document.querySelector('[data-testid="p12-offline-msg"]')?.textContent||'';return t.includes('完成：成功 0')||t.includes('容量不足')},{timeout:15000});
  await sleep(200);
  const lowSpaceMsg=await page.locator('[data-testid="p12-offline-panel"]').innerText();
  const lowSpaceOk=lowSpaceMsg.includes('容量不足');
  await shot(page,'p12-web-10-offline-low-space.png');

  // Checksum failure + retry
  await page.locator('[data-testid="p12-limit"]').fill('20');await page.locator('[data-testid="p12-limit"]').dispatchEvent('input');
  await page.locator('[data-testid="p12-clear"]').click();await sleep(200);
  await page.route('**/api/v1/p12/assets/**',route=>route.fulfill({status:200,contentType:'image/jpeg',body:Buffer.from('broken-bytes-not-image')}));
  await page.locator('[data-testid="p12-prefetch"]').click();
  await page.waitForFunction(()=>{const t=document.querySelector('[data-testid="p12-offline-panel"]')?.innerText||'';return t.includes('校验失败')||t.includes('完成：成功 0')},{timeout:15000});
  await sleep(200);
  const checkFailText=await page.locator('[data-testid="p12-offline-panel"]').innerText();
  await page.unroute('**/api/v1/p12/assets/**');
  await page.locator('[data-testid="p12-clear"]').click();await sleep(200);
  await page.locator('[data-testid="p12-prefetch"]').click();
  await page.waitForFunction(()=>document.querySelector('[data-testid="p12-offline-msg"]')?.textContent?.includes('完成：成功 2'),{timeout:30000});
  const retryOkText=await page.locator('[data-testid="p12-offline-msg"]').innerText();
  const checksumOk=(checkFailText.includes('校验失败')||checkFailText.includes('完成：成功 0'))&&retryOkText.includes('成功 2');

  // Cancel + retry
  await page.locator('[data-testid="p12-clear"]').click();await sleep(200);
  await page.route('**/api/v1/p12/assets/**',async route=>{await sleep(1200);await route.continue().catch(()=>{})});
  await page.locator('[data-testid="p12-prefetch"]').click();
  await sleep(150);
  await page.locator('[data-testid="p12-cancel"]').click();
  await sleep(400);
  const cancelText=await page.locator('[data-testid="p12-offline-panel"]').innerText();
  await sleep(1500);
  await page.unroute('**/api/v1/p12/assets/**');
  const afterCancelEntries=await page.locator('.p12-offline-item').allInnerTexts();
  await page.locator('[data-testid="p12-prefetch"]').click();
  await page.waitForFunction(()=>document.querySelector('[data-testid="p12-offline-msg"]')?.textContent?.includes('完成：成功 2'),{timeout:30000});
  const cancelOk=cancelText.includes('已取消')&&!afterCancelEntries.some(x=>x.includes('@1')&&x.includes('KB'));

  // Wi-Fi only (Chromium Network Information stubbed to cellular)
  await page.evaluate(()=>{Object.defineProperty(navigator,'connection',{value:{type:'cellular'},configurable:true})});
  const wifiBox=page.locator('[data-testid="p12-wifi-only"]');
  await wifiBox.check();await wifiBox.uncheck();await wifiBox.check();
  const wifiBlocked=await page.locator('[data-testid="p12-wifi-blocked"]').isVisible().catch(()=>false);
  const prefetchDisabled=await page.locator('[data-testid="p12-prefetch"]').isDisabled();
  await page.evaluate(()=>{Object.defineProperty(navigator,'connection',{value:{type:'wifi'},configurable:true})});
  await wifiBox.uncheck();await wifiBox.check();
  const wifiAllowed=!(await page.locator('[data-testid="p12-wifi-blocked"]').isVisible().catch(()=>false))&&!(await page.locator('[data-testid="p12-prefetch"]').isDisabled());
  await wifiBox.uncheck();
  await shot(page,'p12-web-11-offline-wifi-lowspace.png');
  record('P12-06','离线下载/断网回放/清理/低空间/校验失败重试/取消/Wi-Fi 限制',offlineOk&&lowSpaceOk&&checksumOk&&cancelOk&&wifiBlocked&&prefetchDisabled&&wifiAllowed?'PASS':'FAIL',
    `offline=${offlineOk}, lowSpace=${lowSpaceOk}, checksumRetry=${checksumOk}, cancel=${cancelOk}, wifiBlocked=${wifiBlocked}/${prefetchDisabled}, wifiAllowed=${wifiAllowed}`);

  /* account-switch / unmount stops delayed downloads */
  await page.locator('[data-testid="p12-clear"]').click();await sleep(200);
  await page.route('**/api/v1/p12/assets/**',async route=>{await sleep(1500);await route.continue().catch(()=>{})});
  await page.locator('[data-testid="p12-prefetch"]').click();
  await sleep(150);
  await page.locator('[data-testid="rail-signout"]').click();
  await sleep(2500);
  await page.unroute('**/api/v1/p12/assets/**');
  await uiLogin(page,'student');await openP12(page);
  const idxAfterLogout=await page.evaluate(()=>Object.keys(JSON.parse(localStorage.getItem('wordflow.p12.offline.index')||'{}')));
  record('P12-06b','账号退出/组件卸载中止迟到下载且不写入缓存',idxAfterLogout.length===0?'PASS':'FAIL',`index=${JSON.stringify(idxAfterLogout)}`);

  /* ================= P12-03 admin UI lifecycle ================= */
  const adminCtx=await newCtx(browser,1360,960);const adminPage=await adminCtx.newPage();
  await uiLogin(adminPage,'editor','**/admin');
  await adminPage.locator('[data-testid="p12-admin"]').waitFor({state:'visible',timeout:20000});
  await adminPage.locator('[data-testid="p12a-tab-assets"]').click();
  await adminPage.locator('[data-testid="p12a-upload-file"]').setInputFiles(path.join(MEDIA,'self-test-admin-v1.png'));
  await adminPage.locator('[data-testid="p12a-upload-title"]').fill('P12 管理端生命周期测试图');
  await adminPage.locator('[data-testid="p12a-upload-origin"]').selectOption('self_authored_test');
  await adminPage.locator('[data-testid="p12a-upload-alt"]').fill('管理端生命周期测试图 v1（蓝底方块，TEST ASSET）');
  await adminPage.locator('[data-testid="p12a-upload-source"]').fill('local://wordflow/p12/self-authored-test');
  await adminPage.locator('[data-testid="p12a-upload-author"]').fill('WordFlow P12 QA Fixture');
  await adminPage.locator('[data-testid="p12a-upload-license"]').fill('CC0-1.0');
  await adminPage.locator('[data-testid="p12a-upload-basis"]').fill('PIL 本机绘制，仅用于 P12 管理端生命周期验收；画面标注 TEST ASSET');
  await adminPage.locator('[data-testid="p12a-upload-submit"]').click();
  await waitMsg(adminPage,'已上传资源');
  const upMsg=await adminPage.locator('[data-testid="p12a-msg"]').innerText();
  const adminAssetId=(upMsg.match(/a-[a-z0-9]+/)||[])[0];
  note('admin uploaded asset',adminAssetId);
  await shot(adminPage,'p12-web-admin-01-upload.png');

  const revCtx=await newCtx(browser,1360,960);const revPage=await revCtx.newPage();
  await uiLogin(revPage,'reviewer','**/admin');
  await revPage.locator('[data-testid="p12-admin"]').waitFor({state:'visible',timeout:20000});
  await revPage.locator('[data-testid="p12a-tab-assets"]').click();
  await revPage.locator('.p12a-panel:has(h3:has-text("资源列表")) h3 button').click();
  await revPage.waitForFunction(id=>!!document.querySelector(`[data-testid="p12a-asset-list"] [data-asset="${id}"]`),adminAssetId,{timeout:10000});
  await revPage.locator(`[data-testid="p12a-asset-list"] [data-asset="${adminAssetId}"]`).click();
  await revPage.locator('[data-testid="p12a-asset-detail"]').waitFor({state:'visible',timeout:10000});
  await revPage.locator('[data-testid="p12a-review-note"]').fill('UI 验收：真实 PNG，许可与替代文本完整');
  await revPage.locator('[data-testid="p12a-approve"]').click();
  await waitMsg(revPage,'通过审核');

  // editor creates scene via UI
  await adminPage.locator('[data-testid="p12a-tab-scenes"]').click();
  await adminPage.locator('[data-testid="p12a-new-id"]').fill('p12-admin-ui');
  await adminPage.locator('[data-testid="p12a-new-title"]').fill('P12 管理端发布场景');
  await adminPage.locator('[data-testid="p12a-new-word"]').fill('wind the USB cable');
  await adminPage.locator('[data-testid="p12a-new-sense"]').fill('admin_ui_lifecycle');
  await adminPage.locator('[data-testid="p12a-new-meaning"]').fill('管理端生命周期验收');
  for(const st of ['understand','recall','transfer','review']){
    await adminPage.locator(`[data-testid="p12a-new-${st}-sentence"]`).fill('Please wind the USB cable into a loop before you tie it.');
    await adminPage.locator(`[data-testid="p12a-new-${st}-translation"]`).fill('请先把 USB 线绕成圈再捆好。');
    await adminPage.locator(`[data-testid="p12a-new-${st}-answer"]`).fill('wind the USB cable');
    await adminPage.locator(`[data-testid="p12a-new-${st}-prompt"]`).fill(`管理端验收 · ${st}`);
  }
  await adminPage.locator('[data-testid="p12a-new-submit"]').click();
  await waitMsg(adminPage,'已创建');
  await adminPage.locator('[data-testid="p12a-scene-detail"]').waitFor({state:'visible',timeout:12000});
  await adminPage.locator('[data-testid="p12a-bind-role"]').selectOption('image');
  await adminPage.locator('[data-testid="p12a-bind-asset"]').selectOption(adminAssetId);
  await adminPage.waitForFunction(()=>document.querySelectorAll('[data-testid="p12a-bind-version"] option').length>0,{timeout:5000});
  await adminPage.locator('[data-testid="p12a-bind-submit"]').click();
  await adminPage.waitForFunction(()=>document.querySelectorAll('[data-testid="p12a-bindings"] .p12a-binding').length===1,{timeout:10000});
  await adminPage.locator('[data-testid="p12a-submit"]').click();
  await waitMsg(adminPage,'in_review');
  await shot(adminPage,'p12-web-admin-02-scene-bindings.png');

  // reviewer approves & publishes via UI
  await revPage.locator('[data-testid="p12a-tab-scenes"]').click();
  await revPage.locator('.p12a-panel:has(h3:has-text("场景列表")) h3 button').click();
  await revPage.waitForFunction(()=>!!document.querySelector('[data-testid="p12a-scene-list"] [data-scene="p12-admin-ui"]'),{timeout:10000});
  await revPage.locator('[data-testid="p12a-scene-list"] [data-scene="p12-admin-ui"]').click();
  await revPage.locator('[data-testid="p12a-scene-detail"]').waitFor({state:'visible',timeout:10000});
  await revPage.locator('[data-testid="p12a-scene-approve"]').click();
  await waitMsg(revPage,'approved');
  await revPage.locator('[data-testid="p12a-publish"]').click();
  await waitMsg(revPage,'published');
  await shot(revPage,'p12-web-admin-03-published.png');

  // learner sees UI-published scene
  await openP12(page);await openScene(page,'p12-admin-ui');
  await answerStage(page,'understand','wind the USB cable');
  await waitImageLoaded(page,adminAssetId);
  const uiCards1=await cardsOf(page);
  await shot(page,'p12-web-admin-04-learner-v1.png');

  // 改版：replace image v2 via admin UI, approve, edit scene title + rebind v2, submit/approve/publish
  await adminPage.locator('[data-testid="p12a-tab-assets"]').click();
  await adminPage.locator(`[data-testid="p12a-asset-list"] [data-asset="${adminAssetId}"]`).click();
  await adminPage.locator('[data-testid="p12a-replace-file"]').setInputFiles(path.join(MEDIA,'self-test-admin-v2.png'));
  await adminPage.locator('[data-testid="p12a-replace-submit"]').click();
  await waitMsg(adminPage,'新版本 v2');
  await revPage.locator('[data-testid="p12a-tab-assets"]').click();
  await revPage.locator('.p12a-panel:has(h3:has-text("资源列表")) h3 button').click();
  await sleep(500);
  await revPage.locator(`[data-testid="p12a-asset-list"] [data-asset="${adminAssetId}"]`).click();
  await revPage.waitForFunction(()=>document.querySelectorAll('[data-testid="p12a-asset-detail"] .p12a-row select option').length>=2,{timeout:8000});
  await revPage.locator('[data-testid="p12a-asset-detail"] .p12a-row select').first().selectOption('2');
  await revPage.locator('[data-testid="p12a-approve"]').click();
  await waitMsg(revPage,'v2 已通过审核');
  await adminPage.locator('[data-testid="p12a-tab-scenes"]').click();
  await adminPage.locator('[data-testid="p12a-scene-list"] [data-scene="p12-admin-ui"]').click();
  await adminPage.locator('[data-testid="p12a-scene-detail"]').waitFor({state:'visible',timeout:10000});
  await adminPage.locator('[data-testid="p12a-scene-detail"] .p12a-form2 input').first().fill('P12 管理端发布场景 v2');
  await adminPage.locator('[data-testid="p12a-save-scene"]').click();
  await waitMsg(adminPage,'草稿已保存');
  // remove old binding and bind latest approved v2
  await adminPage.locator('[data-testid="p12a-bindings"] .p12a-binding button', {hasText:'移除'}).first().click();
  await adminPage.waitForFunction(()=>document.querySelectorAll('[data-testid="p12a-bindings"] .p12a-binding').length===0,{timeout:10000});
  await adminPage.locator('[data-testid="p12a-bind-asset"]').selectOption(adminAssetId);
  await adminPage.locator('[data-testid="p12a-bind-version"]').selectOption('2');
  await adminPage.locator('[data-testid="p12a-bind-submit"]').click();
  await adminPage.waitForFunction(()=>document.querySelectorAll('[data-testid="p12a-bindings"] .p12a-binding').length===1,{timeout:10000});
  await adminPage.locator('[data-testid="p12a-submit"]').click();
  await waitMsg(adminPage,'in_review');
  await revPage.locator('[data-testid="p12a-tab-scenes"]').click();
  await revPage.locator('[data-testid="p12a-scene-list"] [data-scene="p12-admin-ui"]').click();
  await revPage.locator('[data-testid="p12a-scene-detail"]').waitFor({state:'visible',timeout:10000});
  await revPage.locator('[data-testid="p12a-scene-approve"]').click();
  await waitMsg(revPage,'approved');
  await revPage.locator('[data-testid="p12a-publish"]').click();
  await waitMsg(revPage,'published');

  await openP12(page);await openScene(page,'p12-admin-ui');
  await answerStage(page,'understand','wind the USB cable');
  await waitImageLoaded(page,adminAssetId);
  const uiCards2=await cardsOf(page);
  const title2=await page.locator('.p12-scene h2').innerText();
  // diff UI v1 -> v2
  await revPage.locator('[data-testid="p12a-diff"]').click();
  await revPage.locator('[data-testid="p12a-diff-result"]').waitFor({state:'visible',timeout:10000});
  const diffText=await revPage.locator('[data-testid="p12a-diff-result"]').innerText();
  // rollback to v1 via UI
  await revPage.locator('[data-testid="p12a-rollback-1"]').click();
  await waitMsg(revPage,'回滚到 v1');
  await openP12(page);await openScene(page,'p12-admin-ui');
  await answerStage(page,'understand','wind the USB cable');
  await waitImageLoaded(page,adminAssetId);
  const uiCards3=await cardsOf(page);
  const title3=await page.locator('.p12-scene h2').innerText();
  await shot(page,'p12-web-admin-05-rollback-v1.png');
  // unpublish via UI
  await revPage.locator('[data-testid="p12a-action-reason"]').fill('P12 管理端下架验收');
  await revPage.locator('[data-testid="p12a-unpublish"]').click();
  await waitMsg(revPage,'unpublished');
  await openP12(page);
  const presentAfterUnpublish=await page.locator('[data-testid="p12-scene-p12-admin-ui"]').count();
  const lifecycleOk=uiCards1.some(c=>c.asset===adminAssetId&&c.version==='1')&&uiCards2.some(c=>c.asset===adminAssetId&&c.version==='2')&&title2.includes('v2')
    &&diffText.includes('title')&&diffText.includes('bindings')&&uiCards3.some(c=>c.asset===adminAssetId&&c.version==='1')&&title3==='P12 管理端发布场景'&&presentAfterUnpublish===0;
  record('P12-03','管理端上传/审核/绑定/发布/改版/差异/回滚/下架与学习端展示',lifecycleOk?'PASS':'FAIL',
    `v1=${JSON.stringify(uiCards1.map(c=>c.version))}, v2Title=${title2}, diffHasTitleBindings=${diffText.includes('title')&&diffText.includes('bindings')}, rollbackTitle=${title3}, afterUnpublish=${presentAfterUnpublish}`);

  /* P12-09 dependency: P11 recommendation button wiring (no weak item in clean QA) */
  const p11ButtonWired=await page.evaluate(async()=>{const r=await fetch(location.origin+'/assets/'+[...document.querySelectorAll('script[src]')].map(s=>s.src.split('/').pop())[0]);return r.ok}).catch(()=>false);
  record('P12-09','P11 推荐项进入确切场景并跨端检查结果','BLOCKED','P11 薄弱项为空（新 QA 学生）；P12 已接入 @open-p12 按钮与按词头打开场景，Android 端 P11/P12 原生界面未完成，无法完成双端实测。详见报告依赖缺口。');

  /* ================= Web small screen ================= */
  const mctx=await newCtx(browser,390,844);const mpage=await mctx.newPage();
  await uiLogin(mpage,'student');await openP12(mpage);await openScene(mpage,'p12-strong-wind');
  await answerStage(mpage,'understand','强风');await waitImageLoaded(mpage,'a-wind-windsock');
  await shot(mpage,'p12-web-12-mobile-strong-wind.png');
  const overflow=await mpage.evaluate(()=>({sw:document.documentElement.scrollWidth,iw:window.innerWidth}));
  await mpage.locator('[data-testid="p12-offline-toggle"]').click();
  await shot(mpage,'p12-web-13-mobile-offline.png');
  record('WEB-MOBILE','Web 390×844 小屏布局无水平溢出',overflow.sw<=overflow.iw+1?'PASS':'FAIL',JSON.stringify(overflow));

  await page.locator('[data-testid="p12-offline-toggle"]').click().catch(()=>{});
  await openP12(page);await openScene(page,'p12-same-phrase');
  await answerStage(page,'understand','wind the USB cable');await waitImageLoaded(page,'a-test-loop');
  await shot(page,'p12-web-14-same-phrase-loop.png');
  await selectStage(page,'recall');
  await page.locator('[data-testid="p12-answer-input"]').fill('wind the USB cable');await page.locator('[data-testid="p12-submit"]').click();
  await page.locator('[data-testid="p12-reveal"]').waitFor({state:'visible',timeout:10000});await waitImageLoaded(page,'a-test-spool');
  const cardsRecall=await cardsOf(page);
  await shot(page,'p12-web-15-same-phrase-spool.png');
  record('P12-02b','Web 同短语不同例句展示不同资源（self-test-loop vs self-test-spool）',cardsRecall.some(c=>c.asset==='a-test-spool')?'PASS':'FAIL',JSON.stringify(cardsRecall.map(c=>c.asset)));

  const errors=[...ctx._errors,...adminCtx._errors,...revCtx._errors,...mctx._errors];
  record('CONSOLE','浏览器页面无未捕获异常',errors.length===0?'PASS':'FAIL',errors.slice(0,4).join(' | '));
  writeFileSync(path.join(OUT,'p12-live-results.json'),JSON.stringify({run:RUN,at:new Date().toISOString(),base:BASE,api:API,assetIds,scenes:Object.fromEntries(Object.entries(scenes).map(([k,v])=>[k,{active_version:v.active_version}])),results,notes:logLines},null,2));
  console.log('\nSUMMARY',JSON.stringify(results.reduce((a,r)=>{a[r.status]=(a[r.status]||0)+1;return a},{})));
}catch(e){
  console.error('FATAL',e.stack||e);
  record('FATAL','script aborted','FAIL',String(e.message||e));
  writeFileSync(path.join(OUT,'p12-live-results.json'),JSON.stringify({run:RUN,at:new Date().toISOString(),results,notes:logLines,error:String(e.stack||e)},null,2));
  process.exitCode=1;
}finally{
  await browser.close().catch(()=>{});
}