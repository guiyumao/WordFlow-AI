<script setup lang="ts">
import {ref,computed,watch,onMounted,onUnmounted,nextTick} from 'vue';
import PracticeHistory from './PracticeHistory.vue';
import SceneVignette from './SceneVignette.vue';
import './scene-first.css';
import './learning-layout.css';
import {fetchCheckins,saveCheckin} from './checkins';
import type {CheckinSummary} from './checkins';
import {homePicks} from './home-picks.mjs';
import './study-home.css';
import {api,why,identity} from './api';
import {studyBuddy,STUDY_BUDDY_LABEL,STUDY_BUDDY_PROMPTS} from './study-buddy.mjs';
import {practiceKey,listPending,putPending,clearPending} from './practice-sync';
import type {PracticeDraft,PracticeEvent,PracticePage} from './practice-sync';
import {matching,creditPhoto,checkAnswer,hiddenLine,answerFor,linkURL} from './scene-utils.mjs';
import type {Baseline,Content,Scene,Photo,Stage} from './types';
const q=ref(''),base=ref<Baseline|null>(null),photos=ref<Photo[]>([]),remote=ref<Scene[]>([]),total=ref(0),page=ref(0),source=ref('all');
const fetching=ref(false),baselineLoading=ref(false),baseError=ref(''),remoteError=ref(''),statError=ref(''),syncError=ref('');
type Sync={cursor:number;counts:{progress:number;review_logs:number;checkins:number};last_change_at:number};
const stats=ref<{tracked:number;mastered:number;total_reviews:number}|null>(null),sync=ref<Sync|null>(null);
const selected=ref<Scene|null>(null),stage=ref<Stage>('first'),answer=ref(''),revealed=ref(false),verdict=ref(''),completed=ref(false);
const buddyOpen=ref(false),buddyQuestion=ref(''),buddyAnswer=ref('');
const firstIndependent=ref(false),secondIndependent=ref(false),usedHint=ref(false);
const recent=ref<PracticePage|null>(null),pending=ref(0),historyError=ref(''),sending=ref(false);
const receipt=ref<'saved'|'queued'|'volatile'|null>(null);
const volatile=new Map<string,PracticeDraft>();
let currentId='',clock=0,alive=true,timer:ReturnType<typeof setTimeout>,poll:ReturnType<typeof setInterval>;
type View = 'home'|'academy'|'library'|'records'|'dashboard'|'practice';
const view=ref<View>('home'),heading=ref<HTMLElement|null>(null),homeQuery=ref(''),buddyInput=ref<HTMLInputElement|null>(null);
const tabs = [{id:'home',title:'首页',index:'01'},{id:'academy',title:'学堂',index:'02'},{id:'records',title:'我的内容',index:'03'},{id:'dashboard',title:'仪表盘',index:'04'}] as const;
const checkins=ref<CheckinSummary|null>(null),checkinBusy=ref(false),checkinError=ref('');
const replayBusy=ref(false),replayError=ref('');
async function refreshCheckins(mark=false){
 if(checkinBusy.value)return;
 checkinBusy.value=true;checkinError.value='';
 try { const r=await (mark?saveCheckin():fetchCheckins());if(alive)checkins.value=r; }
 catch(e){if(alive)checkinError.value=why(e)}
 finally{checkinBusy.value=false}
}
async function replay(entry:PracticeEvent){
 if(replayBusy.value)return;
 replayBusy.value=true;replayError.value='';
 const key=practiceKey(entry.target,entry.phrase);
 const exact=(s:Scene)=>practiceKey(s.content.target,s.content.phrase)===key;
 try{
  const local=base.value?.items.find(exact);
  const next=local??(await api<{items:Scene[]}>('/scenes?'+new URLSearchParams({q:entry.phrase,limit:'50'}))).items.find(exact);
  if(!alive||view.value!=='records')return;
  if(next)start(next);else replayError.value='这个场景目前未上架，可以去学堂挑选其他场景。';
 }catch(e){if(alive&&view.value==='records')replayError.value=why(e)}
 finally{replayBusy.value=false}
}
const vocabPercent=computed(()=>stats.value&&stats.value.tracked>0
 ? Math.min(100,Math.round(100*stats.value.mastered/stats.value.tracked)) : null);
const recommended=computed<Scene[]>(()=>homePicks(base.value?.items??[]));
const homeFeed=ref<'featured'|'published'>('featured'),published=ref<Scene[]>([]),feedLoading=ref(false),feedError=ref('');
const homeCards=computed(()=>homeFeed.value==='featured'?recommended.value:published.value);
const replacementScene=ref<Scene|null>(null);
function vignette(s:Scene):'park'|'desk'|'city'|'notebook'{
 const k=s.content.phrase.toLowerCase();
 return k==='walk the dog'?'park':k==='wind the usb cable'?'desk':k==='take the bus'?'city':'notebook';
}
async function loadPublished(){
 if(feedLoading.value)return;
 feedLoading.value=true;feedError.value='';
 try{const r=await api<{items:Scene[]}>('/scenes?limit=3&offset=0');
  if(alive)published.value=r.items;
 }catch(e){if(alive)feedError.value=why(e)}finally{if(alive)feedLoading.value=false}
}
function selectFeed(feed:'featured'|'published'){
 homeFeed.value=feed;
 if(feed==='published')void loadPublished();
}
function browseFeed(){
 q.value='';source.value=homeFeed.value==='published'?'remote':'all';page.value=0;go('library');
}
const resumable=computed(()=>!!selected.value&&!completed.value);
const buddyScene=computed(()=>view.value==='practice'?selected.value:null);
function go(next:View){
 if(view.value===next)return;
 view.value=next;replacementScene.value=null;replayError.value='';buddyOpen.value=false;buddyQuestion.value='';buddyAnswer.value='';
 if(next==='home'||next==='dashboard')void refreshCheckins();
 nextTick(()=>{heading.value?.focus({preventScroll:true});window.scrollTo(0,0)});
}
function homeSearch(){
 if(!homeQuery.value.trim()){go('library');return}
 q.value=homeQuery.value.trim();source.value='all';page.value=0;go('library');
}
function begin(){
 if(resumable.value){go('practice');return}
 go('library');
}
function toggleBuddy(){
 buddyOpen.value=!buddyOpen.value;
 if(buddyOpen.value)nextTick(()=>buddyInput.value?.focus());
}
function askBuddy(question=buddyQuestion.value){
 if(!question.trim())return;
 const response=studyBuddy({question,scene:buddyScene.value?.content,stage:stage.value,attempted:revealed.value,stats:stats.value});
 buddyAnswer.value=response.text;
 if(buddyScene.value&&!revealed.value&&(response.intent==='hint'||response.intent==='explain'))usedHint.value=true;
}
watch([selected,stage],()=>{buddyAnswer.value='';buddyQuestion.value=''});
async function syncHistory(){
 const user=identity.value?.id;
 if(!alive||!user||sending.value)return;
 sending.value=true;historyError.value='';
 try {
  let queued:PracticeDraft[]=[];
  try {queued=listPending(user)} catch { /* This browser may block localStorage. */ }
  const drafts=new Map([...queued,...volatile.values()].map(d=>[d.id,d]));
  pending.value=drafts.size;
  for(const draft of drafts.values()){
   if(!alive||identity.value?.id!==user)return;
   await api<PracticeEvent>('/scene-practice','POST',draft);
   if(!alive||identity.value?.id!==user)return;
   volatile.delete(draft.id);
   try {clearPending(user,draft.id)} catch { /* Identical retries stay idempotent. */ }
   pending.value--;
   if(draft.id===currentId)receipt.value='saved';
  }
 }catch(e){if(alive)historyError.value=why(e)}
 finally{
  if(alive&&identity.value?.id===user){
   try{recent.value=await api<PracticePage>('/scene-practice?limit=12')}
   catch(e){if(alive&&!historyError.value)historyError.value=why(e)}
  }
  sending.value=false;
 }
}
function resume(){if(document.visibilityState==='visible'){void syncHistory()}}
async function finish(){
 const s=selected.value,u=identity.value?.id;
 if(!s||!u||completed.value)return;
 const c=s.content;
 const draft={id:crypto.randomUUID(),scene_key:practiceKey(c.target,c.phrase),target:c.target,phrase:c.phrase,
  first_independent:firstIndependent.value,second_independent:secondIndependent.value,completed_at:Date.now()};
 currentId=draft.id;
 try{putPending(u,draft);receipt.value='queued'}catch{volatile.set(draft.id,draft);receipt.value='volatile'}
 completed.value=true;
 // An existing background read may be in flight; its completion must not drop a new write.
 if(sending.value){
  const stop=watch(sending,active=>{if(!active){stop();void syncHistory()}});
 }else await syncHistory();
}
const found=computed<Scene[]>(()=>matching(base.value?.items||[],q.value));
const all=computed(()=>[...(source.value==='remote'?[]:found.value),...(source.value==='base'?[]:remote.value)]);
const pages=computed(()=>Math.max(1,Math.ceil(all.value.length/12)));
const results=computed(()=>all.value.slice(page.value*12,(page.value+1)*12));
const photo=computed<Photo|undefined>(()=>!selected.value||!String(selected.value.id).startsWith('base:')?undefined:creditPhoto(photos.value,selected.value.content,stage.value));
async function loadBase(){
 baselineLoading.value=true;baseError.value='';
 try{const response=await Promise.all(['/baseline/scenes.json','/baseline/photos.json'].map(p=>fetch(p,{cache:'no-cache'})));
 if(response.some(x=>!x.ok))throw Error('没有找到内置课程文件，请先执行基线导出。');
 const [b,p]=await Promise.all(response.map(x=>x.json()));
 if(!Array.isArray(b.items)||!Array.isArray(p)||typeof b.headwords!=='number')throw Error('内置资源格式不符。');
 if(alive){base.value=b;photos.value=p}
 }catch(e){if(alive)baseError.value=why(e)}finally{if(alive)baselineLoading.value=false}
}
async function searchServer(append=false){
 const seq=++clock;fetching.value=true;remoteError.value='';
 if(!append){remote.value=[];total.value=0}
 try{const r=await api<{items:Scene[];total:number}>('/scenes?'+new URLSearchParams({q:q.value.trim(),limit:'50',offset:String(append?remote.value.length:0)}));
 if(alive&&seq===clock){remote.value=append?[...remote.value,...r.items]:r.items;total.value=r.total;}
 }catch(e){if(alive&&seq===clock)remoteError.value=why(e)}finally{if(alive&&seq===clock)fetching.value=false}
}
async function dashboard(){
 stats.value=null;sync.value=null;statError.value='';syncError.value='';
 await Promise.all([
 api<{vocab:{tracked:number;mastered:number;total_reviews:number}}>('/statistics/dashboard').then(v=>{if(alive)stats.value=v.vocab}).catch(e=>{if(alive)statError.value=why(e)}),
 api<Sync>('/sync/status').then(v=>{if(alive)sync.value=v}).catch(e=>{if(alive)syncError.value=why(e)})
 ]);
}
watch(q,()=>{page.value=0;clock++;remote.value=[];total.value=0;clearTimeout(timer);timer=setTimeout(()=>searchServer(),250)});
watch(source,()=>{page.value=0});
onMounted(()=>{
 loadBase();searchServer();dashboard();syncHistory();refreshCheckins();
 window.addEventListener('online',resume);document.addEventListener('visibilitychange',resume);
 poll=setInterval(resume,30000);
});
onUnmounted(()=>{
 alive=false;clock++;clearTimeout(timer);clearInterval(poll);
 window.removeEventListener('online',resume);document.removeEventListener('visibilitychange',resume);
});
function start(s:Scene){
 if(resumable.value){
  if(selected.value?.id===s.id&&selected.value?.version===s.version){go('practice');return}
  replacementScene.value=s;
  nextTick(()=>{const a=document.getElementById('study-replace-choice');a?.focus();a?.scrollIntoView({block:'nearest'})});
  return;
 }
 openScene(s);
}
function openScene(s:Scene){replacementScene.value=null;selected.value=s;stage.value='first';firstIndependent.value=false;secondIndependent.value=false;currentId='';receipt.value=null;reset();go('practice');}
function reset(){answer.value='';verdict.value='';revealed.value=false;usedHint.value=false;completed.value=false;}
function grade(){if(!selected.value||!answer.value.trim())return;
 const pass=checkAnswer(answer.value,selected.value.content,stage.value);
 verdict.value=pass?'答对了。':'还差一点，试试完整拼写。';
 if(pass){(stage.value==='first'?firstIndependent:secondIndependent).value=!usedHint.value;revealed.value=true;}
 else usedHint.value=true;}

function progress(){if(stage.value==='first'){stage.value='second';reset()}else{void finish();}}
function creditRows(c:Content,s:Stage){return (c.textCredits||[]).filter(r=>r.side===s)}
function altRows(c:Content,s:Stage){return (c.altCredits||[]).filter(r=>r.side===s)}
</script>
<template>
<main class="workspace study-layout scene-first learning-layout" :class="{'scene-first-home':view==='home'}">
 <nav class="study-nav" aria-label="学习导航">
  <div class="study-nav-caption"><p class="eyebrow">WORDFLOW</p><b>学习手账</b></div>
  <button v-for="entry in tabs" :key="entry.id" type="button"
    :aria-current="view===entry.id||((view==='practice'||view==='library')&&entry.id==='academy')?'page':undefined"
    @click="go(entry.id)"><span class="study-nav-index" aria-hidden="true">{{entry.index}}</span>{{entry.title}}</button>
 </nav>
 <div class="study-content">
 <header v-if="view!=='home'&&view!=='academy'" class="study-view-heading">
  <p class="eyebrow">学习手账</p>
  <h1 ref="heading" tabindex="-1">{{view==='library'?'场景练习':view==='records'?'我的内容':view==='dashboard'?'仪表盘':'专心练一会儿'}}</h1>
 </header>
 <section v-if="view==='home'" class="discovery-head">
  <div class="discovery-intro">
   <div><p class="eyebrow">WORDFLOW / 场景英语</p><h1 ref="heading" tabindex="-1">今天的学习</h1>
    <p>签到、学新场景，或把学过的再说一遍。</p></div>
   <button type="button" :aria-expanded="buddyOpen" aria-controls="study-buddy-panel" @click="toggleBuddy">{{buddyOpen?'收起助手':'打开助手'}}</button>
  </div>
  <form class="discovery-search" role="search" @submit.prevent="homeSearch">
   <label class="discovery-visually-hidden" for="study-home-q">搜索场景</label>
   <input id="study-home-q" v-model="homeQuery" type="search" placeholder="搜索单词、搭配或中文释义">
   <button type="submit">搜索</button>
  </form>
 </section>
 <section v-if="view==='home'" class="learning-daily" aria-labelledby="learning-daily-title">
  <div class="learning-daily-center">
   <p class="eyebrow" id="learning-daily-title">每天积累一点</p>
   <button type="button" class="learning-checkin" :aria-label="checkins?.checked_today?'今日已签到':checkins?'签到':'读取签到'" :disabled="checkinBusy||!!checkins?.checked_today" @click="refreshCheckins(!!checkins)">
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true"><rect x="3.5" y="5.5" width="17" height="15" rx="3"/><path d="M8 3v5m8-5v5m-12 3h16m-12 4h2m3 0h2"/></svg>
    <b>{{checkinBusy?'正在确认…':checkins?.checked_today?'今日已签到':checkins?'签到':'读取签到'}}</b>
    <span v-if="checkins">{{checkins.today.slice(5).replace('-',' / ')}}</span>
   </button>
   <p v-if="checkinError" class="alert" role="alert">签到暂不可用：{{checkinError}}</p>
  </div>
  <div class="learning-pair">
   <button type="button" @click="go('academy')"><b>Learn · 学新场景</b><span>去学堂挑一个想练的场景</span></button>
   <button type="button" @click="go('records')"><b>Review · 回顾场景</b><span>{{recent?'已完成 '+recent.total+' 次场景练习':'查看并重练已完成的场景'}}</span></button>
  </div>
 </section>
 <section v-if="view==='home'&&resumable" class="discovery-resume">
  <div><strong>接着练上次的场景</strong><p>{{selected?.content.scene}} · 第 {{stage==='first'?'1':'2'}} 轮</p></div>
  <button type="button" @click="begin">继续练习</button>
 </section>
 <section v-if="replacementScene" class="box discovery-confirm" aria-labelledby="study-replace-title">
  <h2 id="study-replace-title">要换一个场景吗？</h2>
  <p>你还没做完「{{selected?.content.scene}}」。开始「{{replacementScene.content.scene}}」会结束未完成的这次练习，不影响已经同步的记录。</p>
  <div class="row"><button id="study-replace-choice" type="button" @click="go('practice')">继续当前练习</button><button type="button" class="primary" @click="openScene(replacementScene!)">开始新场景</button><button type="button" @click="replacementScene=null">取消</button></div>
 </section>
 <div v-if="view==='practice'&&!completed" class="study-practice-help"><button class="study-buddy-toggle" type="button" :aria-expanded="buddyOpen" aria-controls="study-buddy-panel" @click="toggleBuddy">{{buddyOpen?'收起助手':'打开助手'}}</button></div>
<aside v-if="buddyOpen" class="box study-buddy" aria-label="学习助手" id="study-buddy-panel">
 <div class="row between"><div><p class="eyebrow">随时来聊两句</p><h2>{{STUDY_BUDDY_LABEL}}</h2></div></div>
 <div>
  <p class="muted">根据当前练习和学习记录给你提示。离线规则运行，不调用外部模型。</p>
  <div class="row study-buddy-actions"><button v-for="preset in STUDY_BUDDY_PROMPTS" :key="preset.label" type="button" @click="askBuddy(preset.question)">{{preset.label}}</button></div>
  <form class="answer-box" @submit.prevent="askBuddy()"><label>问问助手<input ref="buddyInput" v-model="buddyQuestion" maxlength="160" placeholder="例如：给我一个提示"></label><button class="primary" :disabled="!buddyQuestion.trim()">发送</button></form>
  <p v-if="buddyAnswer" class="study-buddy-answer" role="status">{{buddyAnswer}}</p>
 </div>
</aside>
<section v-if="view==='practice'&&selected" class="box study-practice" aria-live="polite">
  <div class="row between"><p class="eyebrow">SCENE PRACTICE / {{stage==='first'?'01':'02'}}</p><button type="button" @click="go('library')">返回场景列表</button></div>
  <h2>{{selected.content.scene}}</h2>
  <template v-if="!completed">
   <span class="chip">{{stage==='first'?'第一轮 · 回忆词头':'第二轮 · 回忆搭配'}}</span>
   <p class="english">{{revealed?selected.content[stage]:hiddenLine(selected.content,stage)}}</p>
   <p>{{selected.content[stage==='first'?'firstZh':'secondZh']}}</p>
   <form v-if="!revealed" class="answer-box" @submit.prevent="grade"><label>填写空缺的英文<input v-model="answer" autocomplete="off" spellcheck="false"></label><div class="row"><button class="primary" :disabled="!answer.trim()">检查答案</button><button type="button" @click="revealed=true;verdict='已查看答案，不计为独立掌握。'">查看答案</button></div></form>
   <p role="status">{{verdict}}</p>
   <template v-if="revealed">
    <p><b>{{answerFor(selected.content,stage)}}</b>　{{selected.content.meaning}}</p><p>{{selected.content.tip}}</p>
    <figure v-if="photo"><img class="scene-photo" :src="'/baseline/photos/'+encodeURIComponent(photo.file)" :alt="photo.caption"><figcaption>{{photo.caption}} · {{photo.author}} · <a :href="linkURL(photo.licenseUrl)" target="_blank" rel="noopener noreferrer">{{photo.license}}</a> · <a :href="linkURL(photo.source)" target="_blank" rel="noopener noreferrer">原图</a><br>{{photo.changes}}</figcaption></figure>
    <div v-if="creditRows(selected.content,stage).length" class="citation">Tatoeba · <a href="https://creativecommons.org/licenses/by/2.0/fr/" target="_blank" rel="noopener">CC BY 2.0 FR</a><span v-for="r in creditRows(selected.content,stage)" :key="r.sentenceId">　<a :href="'https://tatoeba.org/en/sentences/show/'+r.sentenceId" target="_blank" rel="noopener">{{r.author}}（{{r.edited?'有修订':'未改动'}}）</a></span></div>
    <div v-for="r in altRows(selected.content,stage)" :key="r.corpusId" class="citation">English Wikinews 贡献者 · <a :href="linkURL(r.article)" target="_blank" rel="noopener">原文</a> · <a href="https://creativecommons.org/licenses/by/2.5/">CC BY 2.5</a>（{{r.englishEdited?'有修订':'未改动'}}）；NICT · <a href="https://att-astrec.nict.go.jp/member/mutiyama/ALT/index.html">Asian Language Treebank</a> · <a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>（{{r.mandarinEdited?'有修订':'未改动'}}） · {{r.corpusId}}</div>
    <button class="primary" @click="progress">{{stage==='first'?'进入第二个场景':'结束本次练习'}}</button>
   </template>
  </template>
  <template v-else><h3>两轮练习已完成</h3><p class="chip">独立完成 {{Number(firstIndependent)+Number(secondIndependent)}}/2</p>
  <p class="practice-save" role="status">{{receipt==='saved'?'练习已同步。可在安卓的云端场景记录查看。':receipt==='volatile'?'浏览器未能保存离线队列，请保持页面打开并重试同步。':'练习已保存在此浏览器，联网登录后可重试同步。'}}</p>
  <p class="muted">场景练习不改变单词复习排程。答错后重试、查看答案或借助提示，不计为独立完成。</p>
  <div class="row"><button class="primary" @click="go('home')">返回首页</button><button @click="go('records')">查看记录</button><button @click="go('library')">继续找场景</button><button v-if="receipt!=='saved'" :disabled="sending" @click="syncHistory">重试同步</button></div></template>
</section>
<section v-if="view==='library'" class="box">
  <div class="row between"><div><p class="eyebrow">EXPLORE</p><h2>语境练习库</h2></div><span class="chip">{{all.length}} 条已载入</span></div>
  <div class="searchline"><label>搜索场景<input v-model="q" placeholder="输入单词、搭配或中文释义，例如 wind"></label><label>内容来源<select v-model="source"><option value="all">全部来源</option><option value="base">内置课程</option><option value="remote">后台已发布</option></select></label></div>
  <div v-if="baseError" class="alert" role="alert">内置课程未加载：{{baseError}} <button @click="loadBase">重试</button></div>
  <div v-if="remoteError" class="alert" role="alert">发布库未加载：{{remoteError}} <button @click="searchServer()">重试</button></div>
  <p v-if="baselineLoading||fetching" role="status" class="muted">正在读取课程…</p>
  <p v-if="!results.length&&!fetching&&!baselineLoading" class="empty">没有匹配的场景。试试词头或中文释义。</p>
  <div class="scene-grid"><button v-for="s in results" :key="s.id" class="lesson" @click="start(s)"><small>{{String(s.id).startsWith('base:')?'内置课程':'已发布 v'+s.version}}　/　{{s.content.target}}</small><strong>{{s.content.phrase}}</strong><span>{{s.content.meaning}}</span><i>{{s.content.scene}} →</i></button></div>
  <div class="pagebar"><button :disabled="page===0" @click="page--">上一页</button><span>{{page+1}} / {{pages}}</span><button :disabled="page+1>=pages" @click="page++">下一页</button><button v-if="remote.length<total" :disabled="fetching" @click="searchServer(true)">更多已发布</button></div>
</section>
 <template v-if="view==='academy'">
  <section class="academy-cover">
   <div><p class="eyebrow">WORDFLOW / 学习中心</p><h1 ref="heading" tabindex="-1">WordFlow 学堂</h1><p>从实用的生活场景进入，不用先选难度或词书。</p></div>
   <SceneVignette kind="park"/>
  </section>
  <div class="learning-pair academy-quick">
   <button type="button" @click="go('library')"><b>场景速练</b><span>搜索词头或搭配，进入双语两轮练习</span></button>
   <button type="button" @click="go('records')"><b>回顾已学</b><span>查看同账号的网页与安卓记录</span></button>
  </div>
  <section class="discovery-feed" aria-labelledby="discovery-feed-title">
   <div class="discovery-feed-heading"><div><p class="eyebrow">选你感兴趣的</p><h2 id="discovery-feed-title">精选场景</h2></div>
    <button class="study-text-control" type="button" @click="browseFeed">浏览全部 <span aria-hidden="true">→</span></button></div>
   <div class="discovery-sources" aria-label="场景来源">
    <button type="button" :aria-pressed="homeFeed==='featured'" @click="selectFeed('featured')">场景精选</button>
    <button type="button" :aria-pressed="homeFeed==='published'" @click="selectFeed('published')">后台发布</button>
   </div>
   <p v-if="homeFeed==='published'&&feedError" class="alert" role="alert">发布库暂时无法读取。<button type="button" @click="loadPublished">重试发布库</button></p>
   <p v-if="homeFeed==='published'&&feedLoading" class="muted" role="status">正在读取后台发布…</p>
   <p v-if="homeFeed==='published'&&!feedLoading&&!feedError&&!homeCards.length" class="empty">还没有已发布的场景，可以先看看场景精选。</p>
   <p v-if="homeFeed==='featured'&&baseError" class="alert" role="alert">内置场景暂不可用。<button type="button" @click="loadBase">重新加载</button></p>
   <p v-if="homeFeed==='featured'&&!baseError&&!homeCards.length" class="muted" role="status">正在准备场景精选…</p>
   <div v-if="homeCards.length" class="discovery-grid" :class="{'single-scene':homeCards.length===1}">
    <button class="discovery-card" v-for="(s,i) in homeCards" :key="s.id" type="button" @click="start(s)">
      <SceneVignette :kind="vignette(s)" />
      <div class="discovery-card-copy">
       <small>{{homeFeed==='published'?'后台已发布 · v'+s.version:'精选 '+String(i+1).padStart(2,'0')}}</small>
       <strong>{{s.content.scene}}</strong><span class="discovery-phrase">{{s.content.phrase}}</span><span class="discovery-meaning">{{s.content.meaning}}</span>
       <span class="discovery-card-action">进入场景 <span aria-hidden="true">→</span></span>
      </div>
    </button>
   </div>
  </section>
 </template>
 <div v-if="view==='records'" class="learning-pair content-quick">
  <button type="button" @click="go('academy')"><b>预习场景</b><span>挑一节还没练过的内容</span></button>
  <button type="button" @click="go('dashboard')"><b>学习概况</b><span>查看词汇、复习和签到记录</span></button>
 </div>
 <p v-if="view==='records'&&replayError" class="alert" role="alert">{{replayError}}</p>
 <PracticeHistory v-if="view==='home'||view==='records'" :compact="view==='home'"
  :recent="recent" :pending="pending" :history-error="historyError" :sending="sending"
  @start="begin" @refresh="syncHistory" @show-all="go('records')" @replay="replay" />
 <section v-if="view==='academy'" class="study-resources" aria-label="资源概况">
  <h2>资源概况</h2>
  <p v-if="base">内置场景覆盖 {{base.headwords}} 个词头，包含 {{base.exercises}} 条双语练习和 {{base.photos}} 张授权配图。</p>
  <p v-else class="muted">内置资源尚未加载。</p>
 </section>
 <template v-if="view==='dashboard'">
  <section class="box dashboard-learning">
   <p class="eyebrow">继续或挑选下一课</p><h2>正在学习</h2>
   <div class="dashboard-learning-row"><SceneVignette :kind="resumable&&selected?vignette(selected):'notebook'"/>
    <div><h3>{{resumable?selected?.content.scene:'语境练习库'}}</h3>
    <p>{{resumable?'第 '+(stage==='first'?'1':'2')+' 轮，留在当前浏览页面可继续。':'词头、搭配和双语例句都能搜索。'}}</p>
    <button v-if="resumable" type="button" @click="begin">继续练习</button>
    <button v-else type="button" @click="go('academy')">去学堂</button></div></div>
  </section>
  <section class="box dashboard-overview">
   <div class="row between"><h2>我的数据</h2><button type="button" @click="dashboard();syncHistory()">刷新概况</button></div>
   <p v-if="statError" class="alert" role="alert">{{statError}}</p>
   <div class="dashboard-counts">
    <div><small>已跟踪词汇</small><strong>{{stats?.tracked??'—'}}</strong></div>
    <div><small>已掌握词汇</small><strong>{{stats?.mastered??'—'}}</strong></div>
    <div><small>累计复习</small><strong>{{stats?.total_reviews??'—'}}</strong></div>
    <div><small>场景练习次数</small><strong>{{recent?.total??'—'}}</strong></div>
   </div>
   <div v-if="vocabPercent!==null" class="dashboard-bar">
    <label for="dashboard-mastery">已跟踪词汇中的掌握比例 {{vocabPercent}}%</label>
    <progress id="dashboard-mastery" :value="vocabPercent" max="100"/>
   </div>
   <p v-if="syncError" class="muted">同步状态暂不可用：{{syncError}}</p>
   <p v-else-if="sync" class="muted">已同步 {{sync.counts.progress}} 条词汇进度、{{sync.counts.review_logs}} 条复习记录。</p>
  </section>
  <section class="box dashboard-calendar" aria-labelledby="dashboard-calendar-title">
   <div class="row between"><h2 id="dashboard-calendar-title">近 7 天签到</h2><button type="button" :disabled="checkinBusy" @click="refreshCheckins()">刷新日历</button></div>
   <p v-if="checkinError" class="alert" role="alert">日历暂不可用：{{checkinError}}</p>
   <p v-if="!checkins&&!checkinError" class="muted">正在读取签到记录…</p>
   <ol v-else-if="checkins" class="dashboard-days">
    <li v-for="day in checkins.days" :key="day.date" :class="{checked:day.checked}" :aria-label="day.date+' '+(day.checked?'已签到':'未签到')">
     <time :datetime="day.date">{{day.date.slice(5).replace('-','/')}}</time><span aria-hidden="true">{{day.checked?'✓':'·'}}</span>
    </li>
   </ol>
  </section>
 </template>
 </div>
</main>
</template>
