<script setup lang="ts">
import {ref,computed,watch,onMounted,onUnmounted} from 'vue';
import {api,why} from './api';
import {matching,creditPhoto,checkAnswer,hiddenLine,answerFor,linkURL} from './scene-utils.mjs';
import type {Baseline,Content,Scene,Photo,Stage} from './types';
const q=ref(''),base=ref<Baseline|null>(null),photos=ref<Photo[]>([]),remote=ref<Scene[]>([]),total=ref(0),page=ref(0),source=ref('all');
const fetching=ref(false),baselineLoading=ref(false),baseError=ref(''),remoteError=ref(''),statError=ref(''),syncError=ref('');
type Sync={cursor:number;counts:{progress:number;review_logs:number;checkins:number};last_change_at:number};
const stats=ref<{tracked:number;mastered:number;total_reviews:number}|null>(null),sync=ref<Sync|null>(null);
const selected=ref<Scene|null>(null),stage=ref<Stage>('first'),answer=ref(''),revealed=ref(false),verdict=ref(''),completed=ref(false);
let clock=0,alive=true,timer:ReturnType<typeof setTimeout>;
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
onMounted(()=>{loadBase();searchServer();dashboard()});onUnmounted(()=>{alive=false;clock++;clearTimeout(timer)});
function start(s:Scene){selected.value=s;stage.value='first';reset();}
function reset(){answer.value='';verdict.value='';revealed.value=false;completed.value=false;}
function grade(){if(!selected.value||!answer.value.trim())return;
 const pass=checkAnswer(answer.value,selected.value.content,stage.value);
 verdict.value=pass?'答对了。':'还差一点，试试完整拼写。';if(pass)revealed.value=true;}
function progress(){if(stage.value==='first'){stage.value='second';reset()}else{completed.value=true;}}
function creditRows(c:Content,s:Stage){return (c.textCredits||[]).filter(r=>r.side===s)}
function altRows(c:Content,s:Stage){return (c.altCredits||[]).filter(r=>r.side===s)}
</script>
<template>
<main class="workspace">
<div class="page-kicker">学习端 <span>/</span> 学习工作台</div>
<section class="welcome"><p class="eyebrow">LEARNING STUDIO</p><h1>今天，从一个场景开始。</h1><p>由词到句，练习在不同语境中找回同一个表达。</p></section>
<div class="metrics"><div><small>内置场景词头</small><strong>{{base?.headwords??'—'}}</strong></div><div><small>双语搭配练习</small><strong>{{base?.exercises??'—'}}</strong></div><div><small>授权配图</small><strong>{{base?.photos??'—'}}</strong></div></div>
<section v-if="selected" class="box" aria-live="polite">
  <div class="row between"><p class="eyebrow">SCENE PRACTICE / {{stage==='first'?'01':'02'}}</p><button @click="selected=null">返回场景列表</button></div>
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
  <template v-else><h3>两轮练习已完成</h3><p>这是本次网页会话内的场景练习，不会改写 Android 的 FSRS 评分或复习安排。</p><button @click="selected=null">继续找场景</button></template>
</section>
<section v-else class="box">
  <div class="row between"><div><p class="eyebrow">EXPLORE</p><h2>语境练习库</h2></div><span class="chip">{{all.length}} 条已载入</span></div>
  <div class="searchline"><label>搜索场景<input v-model="q" placeholder="输入单词、搭配或中文释义，例如 wind"></label><label>内容来源<select v-model="source"><option value="all">全部来源</option><option value="base">内置课程</option><option value="remote">后台已发布</option></select></label></div>
  <div v-if="baseError" class="alert" role="alert">内置课程未加载：{{baseError}} <button @click="loadBase">重试</button></div>
  <div v-if="remoteError" class="alert" role="alert">发布库未加载：{{remoteError}} <button @click="searchServer()">重试</button></div>
  <p v-if="baselineLoading||fetching" role="status" class="muted">正在读取课程…</p>
  <p v-if="!results.length&&!fetching&&!baselineLoading" class="empty">没有匹配的场景。试试词头或中文释义。</p>
  <div class="scene-grid"><button v-for="s in results" :key="s.id" class="lesson" @click="start(s)"><small>{{String(s.id).startsWith('base:')?'内置课程':'已发布 v'+s.version}}　/　{{s.content.target}}</small><strong>{{s.content.phrase}}</strong><span>{{s.content.meaning}}</span><i>{{s.content.scene}} →</i></button></div>
  <div class="pagebar"><button :disabled="page===0" @click="page--">上一页</button><span>{{page+1}} / {{pages}}</span><button :disabled="page+1>=pages" @click="page++">下一页</button><button v-if="remote.length<total" :disabled="fetching" @click="searchServer(true)">更多已发布</button></div>
</section>
<section class="box"><div class="row between"><h2>我的云端记录</h2><button @click="dashboard">刷新</button></div>
 <p v-if="statError" role="alert" class="alert">{{statError}}</p><p v-else-if="stats">已跟踪 {{stats.tracked}} 词　已掌握 {{stats.mastered}} 词　累计 {{stats.total_reviews}} 次复习</p><p v-else class="muted">正在读取记录…</p>
 <p class="muted">{{syncError?'同步状态暂不可用：'+syncError:sync?'已同步 '+sync.counts.progress+' 条词汇进度、'+sync.counts.review_logs+' 条复习记录、'+sync.counts.checkins+' 次签到。':'正在读取同步状态…'}} 网页仅查看服务端记录；网页情景练习不会写入手机复习排程。</p>
</section></main>
</template>
