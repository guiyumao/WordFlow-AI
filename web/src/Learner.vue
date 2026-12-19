<script setup lang="ts">
import {ref,computed,watch,onMounted,onUnmounted,nextTick} from 'vue';
import PracticeHistory from './PracticeHistory.vue';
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
type View = 'home'|'library'|'records'|'practice';
const view=ref<View>('home'),heading=ref<HTMLElement|null>(null),homeQuery=ref(''),buddyInput=ref<HTMLInputElement|null>(null);
const tabs = [{id:'home',title:'首页',index:'01'},{id:'library',title:'场景',index:'02'},{id:'records',title:'记录',index:'03'}] as const;
const recommended=computed<Scene[]>(()=>homePicks(base.value?.items??[]));
const resumable=computed(()=>!!selected.value&&!completed.value);
const buddyScene=computed(()=>view.value==='practice'?selected.value:null);
function go(next:View){
 if(view.value===next)return;
 view.value=next;buddyOpen.value=false;buddyQuestion.value='';buddyAnswer.value='';
 nextTick(()=>{heading.value?.focus({preventScroll:true});window.scrollTo(0,0)});
}
function homeSearch(){
 if(!homeQuery.value.trim()){go('library');return}
 q.value=homeQuery.value.trim();source.value='all';page.value=0;go('library');
}
function begin(){
 if(resumable.value){go('practice');return}
 if(recommended.value[0])start(recommended.value[0]);else go('library');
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
 loadBase();searchServer();dashboard();syncHistory();
 window.addEventListener('online',resume);document.addEventListener('visibilitychange',resume);
 poll=setInterval(resume,30000);
});
onUnmounted(()=>{
 alive=false;clock++;clearTimeout(timer);clearInterval(poll);
 window.removeEventListener('online',resume);document.removeEventListener('visibilitychange',resume);
});
function start(s:Scene){selected.value=s;stage.value='first';firstIndependent.value=false;secondIndependent.value=false;currentId='';receipt.value=null;reset();go('practice');}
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
<main class="workspace study-layout">
 <nav class="study-nav" aria-label="学习导航">
  <div class="study-nav-caption"><p class="eyebrow">WORDFLOW</p><b>学习手账</b></div>
  <button v-for="entry in tabs" :key="entry.id" type="button"
    :aria-current="view===entry.id||(view==='practice'&&entry.id==='library')?'page':undefined"
    @click="go(entry.id)"><span class="study-nav-index" aria-hidden="true">{{entry.index}}</span>{{entry.title}}</button>
 </nav>
 <div class="study-content">
 <header v-if="view!=='home'" class="study-view-heading">
  <p class="eyebrow">学习手账</p>
  <h1 ref="heading" tabindex="-1">{{view==='library'?'场景练习':view==='records'?'我的记录':'专心练一会儿'}}</h1>
 </header>
 <section v-if="view==='home'" class="study-hero">
  <div class="study-hero-copy">
   <p class="eyebrow">WORD FLOW JOURNAL / 学习手账</p>
   <h1 ref="heading" tabindex="-1">今天，学一点就好。</h1>
   <p>从一个生活场景开始，把认识的单词慢慢用起来。</p>
   <p v-if="resumable" class="muted study-resume-note">当前练习：{{selected?.content.scene}}，第 {{stage==='first'?'1':'2'}} 轮</p>
   <button type="button" class="primary study-start" @click="begin">{{resumable?'继续练习':recommended.length?'开始一个场景':'打开场景库'}} <span aria-hidden="true">→</span></button>
  </div>
  <div class="study-journal-art" aria-hidden="true">
   <span class="study-art-tab">01 / 每日一小步</span><span class="study-art-main">word<br>in context<span>.</span></span>
   <span class="study-art-note">读一句，再想一想。</span>
  </div>
 </section>
 <div v-if="view==='home'" class="study-quick">
  <form class="box study-home-search" role="search" @submit.prevent="homeSearch">
   <label for="study-home-q">搜索场景</label>
   <div><input id="study-home-q" v-model="homeQuery" placeholder="输入单词、搭配或中文释义"><button type="submit">搜索</button></div>
  </form>
  <section class="box study-quick-coach"><div><strong>学习助手</strong><p class="muted">卡住了？先找一条线索。</p></div>
   <button type="button" :aria-expanded="buddyOpen" aria-controls="study-buddy-panel" @click="toggleBuddy">{{buddyOpen?'收起助手':'打开助手'}}</button>
  </section>
 </div>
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
 <template v-if="view==='home'">
  <section class="box study-recommend">
   <div class="row between study-section-heading"><div><p class="eyebrow">从哪里开始</p><h2>今日推荐</h2></div><button class="study-text-control" type="button" @click="go('library')">浏览场景库 <span aria-hidden="true">→</span></button></div>
   <p v-if="baseError" class="alert" role="alert">内置场景暂不可用。<button type="button" @click="loadBase">重新加载</button></p>
   <p v-else-if="!recommended.length" class="muted" role="status">正在准备内置场景…</p>
   <div v-else class="study-recommend-grid">
    <button class="lesson study-recommend-card" v-for="(s,i) in recommended" :key="s.id" type="button" @click="start(s)">
      <small>场景 {{String(i+1).padStart(2,'0')}}</small><strong>{{s.content.scene}}</strong><span>{{s.content.phrase}}</span><i>{{s.content.meaning}} <span aria-hidden="true">→</span></i>
    </button>
   </div>
  </section>
 </template>
 <PracticeHistory v-if="view==='home'||view==='records'" :compact="view==='home'"
  :recent="recent" :pending="pending" :history-error="historyError" :sending="sending"
  @start="begin" @refresh="syncHistory" @show-all="go('records')" />
 <section v-if="view==='home'" class="study-resources" aria-label="资源概况">
  <h2>资源概况</h2>
  <p v-if="base">内置场景覆盖 {{base.headwords}} 个词头，包含 {{base.exercises}} 条双语练习和 {{base.photos}} 张授权配图。</p>
  <p v-else class="muted">内置资源尚未加载。</p>
 </section>
 <section v-if="view==='records'" class="box">
  <div class="row between"><h2>复习同步概况</h2><button @click="dashboard">刷新概况</button></div>
  <p v-if="statError" role="alert" class="alert">{{statError}}</p><p v-else-if="stats">已跟踪 {{stats.tracked}} 词，已掌握 {{stats.mastered}} 词，累计 {{stats.total_reviews}} 次复习。</p><p v-else class="muted">正在读取概况…</p>
  <p class="muted">{{syncError?'同步状态暂不可用：'+syncError:sync?'已同步 '+sync.counts.progress+' 条词汇进度、'+sync.counts.review_logs+' 条复习记录、'+sync.counts.checkins+' 次签到。':''}}</p>
 </section>
 </div>
</main>
</template>
