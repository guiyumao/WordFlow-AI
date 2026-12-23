<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {api,why} from './api';

const props=defineProps<{tz:string;initialSub?:'study'|'personal'}>();
/** Host notification: a successful mutation happened, so shared learner state is stale. */
const emit=defineEmits<{(event:'changed',payload:{reason:'review'|'content'}):void}>();
type Sub='study'|'personal';
/** Optional initialSub lets the phase-1 shell open 句库与笔记 directly; default stays 'study'. */
const sub=ref<Sub>(props.initialSub==='personal'?'personal':'study');

interface Pack{id:string;name:string;subtitle:string;word_count:number;learned:number;due:number}
interface Progress{id:string;reps:number;mastery_level:number;due_at:number;stability:number;difficulty:number;is_due:boolean}
interface Word{id:number;word:string;phonetic:string;phonetic_us:string;phonetic_uk:string;meanings:{pos:string;meaning:string}[];examples:{en:string;zh:string}[];cue:string;pack_id:string;state?:string;progress?:Progress|null}
interface QueueResp{pack_id:string;mode:string;due_count:number;new_count:number;items:Word[]}
interface ReviewResp{progress:Progress & {word_text:string};review:{rating:number;rating_name:string;interval_days:number;due_at:number}}
interface Sentence{id:string;word_id:number;pack_id:string;word_text:string;sentence_en:string;sentence_zh:string;created_at:number;updated_at:number;deleted_at:number}
interface Note{id:string;word_id:number;pack_id:string;word_text:string;content:string;updated_at:number;deleted_at:number}

const RATING_LABEL:Record<number,string>={1:'不认识',2:'模糊',3:'认识',4:'熟练'};

/* ---------- study ---------- */
const packs=ref<Pack[]>([]),packsLoading=ref(false),packsError=ref('');
const packId=ref('CET4');
const queue=ref<Word[]>([]),queueMeta=ref({due:0,new:0});
const queueLoading=ref(false),queueError=ref('');
const index=ref(0),revealed=ref(false),submitting=ref(false),actionError=ref('');
const session=ref({again:0,hard:0,good:0,easy:0}),lastFeedback=ref(''),done=ref(false);
let shownAt=Date.now();
const current=computed(()=>queue.value[index.value]||null);
const rated=computed(()=>session.value.again+session.value.hard+session.value.good+session.value.easy);
const progressLabel=computed(()=>queue.value.length?`第 ${Math.min(index.value+1,queue.value.length)} / ${queue.value.length} 张`:'');
const packName=computed(()=>packs.value.find(p=>p.id===packId.value)?.name||packId.value);

async function loadPacks(){
  packsLoading.value=true;
  try{
    const r=await api<{items:Pack[]}>('/vocab/packs');
    packs.value=r.items;packsError.value='';
    if(!r.items.some(p=>p.id===packId.value)&&r.items.length)packId.value=r.items[0].id;
  }catch(e){packsError.value=why(e)}
  finally{packsLoading.value=false}
}
async function loadQueue(pid=packId.value){
  queueLoading.value=true;queueError.value='';actionError.value='';lastFeedback.value='';
  session.value={again:0,hard:0,good:0,easy:0};done.value=false;revealed.value=false;index.value=0;
  try{
    const r=await api<QueueResp>(`/vocab/queue?pack_id=${encodeURIComponent(pid)}&mode=mixed&limit=10`);
    queue.value=r.items;queueMeta.value={due:r.due_count,new:r.new_count};
    done.value=r.items.length===0;shownAt=Date.now();
  }catch(e){queueError.value=why(e);queue.value=[]}
  finally{queueLoading.value=false}
}
function selectPack(id:string){
  if(submitting.value)return;
  packId.value=id;void loadQueue(id);
}
function speak(){
  const w=current.value?.word;if(!w)return;
  try{
    const synth=window.speechSynthesis;
    if(synth&&typeof SpeechSynthesisUtterance!=='undefined'){
      const u=new SpeechSynthesisUtterance(w);u.lang='en-US';synth.cancel();synth.speak(u);
    }
  }catch{/* speech is a progressive enhancement; review never depends on it */}
}
function formatInterval(days:number){
  if(!Number.isFinite(days)||days<=0)return '—';
  if(days<1/24)return `${Math.max(1,Math.round(days*24*60))} 分钟`;
  if(days<1)return `${Math.round(days*24)} 小时`;
  return `${days<10?Number(days.toFixed(1)):Math.round(days)} 天`;
}
async function rate(rating:1|2|3|4){
  const w=current.value;
  if(!w||submitting.value)return;
  submitting.value=true;actionError.value='';
  const duration=Math.max(200,Math.min(Date.now()-shownAt,600000));
  try{
    const r=await api<ReviewResp>('/vocab/review','POST',{word_id:w.id,pack_id:w.pack_id||packId.value,rating,duration_ms:duration});
    if(rating===1)session.value.again++;else if(rating===2)session.value.hard++;else if(rating===3)session.value.good++;else session.value.easy++;
    lastFeedback.value=`「${w.word}」已记为${RATING_LABEL[rating]}，下次复习约 ${formatInterval(r.review.interval_days)} 后（${fmt(r.review.due_at)}）。`;
    index.value++;revealed.value=false;shownAt=Date.now();
    if(index.value>=queue.value.length)done.value=true;
    void loadPacks();
    emit('changed',{reason:'review'});
  }catch(e){actionError.value=why(e)}
  finally{submitting.value=false}
}

/* ---------- personal content ---------- */
const sentences=ref<Sentence[]>([]),notes=ref<Note[]>([]);
const personalLoading=ref(false),personalLoaded=ref(false),personalError=ref(''),personalNotice=ref('');
const pendingDelete=ref('');
async function loadPersonal(){
  personalLoading.value=true;personalError.value='';
  try{
    const [s,n]=await Promise.all([api<{items:Sentence[]}>('/sentences'),api<{items:Note[]}>('/notes')]);
    sentences.value=s.items;notes.value=n.items;personalLoaded.value=true;
  }catch(e){personalError.value=why(e)}
  finally{personalLoading.value=false}
}
async function removeSentence(id:string){
  personalError.value='';personalNotice.value='';
  try{
    await api(`/sentences/${encodeURIComponent(id)}`,'DELETE');
    pendingDelete.value='';personalNotice.value='已删除该例句。';
    await loadPersonal();
    emit('changed',{reason:'content'});
  }catch(e){personalError.value=why(e)}
}
async function removeNote(id:string){
  personalError.value='';personalNotice.value='';
  try{
    await api(`/notes/${encodeURIComponent(id)}`,'DELETE');
    pendingDelete.value='';personalNotice.value='已删除该笔记。';
    await loadPersonal();
    emit('changed',{reason:'content'});
  }catch(e){personalError.value=why(e)}
}
function openPersonal(){
  sub.value='personal';personalNotice.value='';pendingDelete.value='';
  if(!personalLoaded.value)void loadPersonal();
}

/* ---------- personal content editor: add / edit sentence & note (P1-4) ---------- */
const PACK_IDS=['CET4','CET6','KAOYAN_1','KAOYAN_2','DAILY','ACADEMIC'];
const formError=ref('');
const sentenceOpen=ref(false),sentenceSaving=ref(false),sentenceEdit=ref(false),sentenceId=ref(''),sentenceCreatedAt=ref(0);
const sWord=ref(''),sEn=ref(''),sZh=ref(''),sPack=ref('CET4'),sWordId=ref('0');
const noteOpen=ref(false),noteSaving=ref(false),noteEdit=ref(false),noteId=ref('');
const nWord=ref(''),nContent=ref(''),nPack=ref('CET4'),nWordId=ref('0');

/** Server ids are String(64); keep the generated client id short and unique so PUT stays idempotent. */
function webId(prefix:string){
  const rand=typeof crypto!=='undefined'&&typeof crypto.randomUUID==='function'
    ?crypto.randomUUID()
    :`${Date.now().toString(36)}-${Math.random().toString(36).slice(2,10)}`;
  return `${prefix}-${rand}`.slice(0,64);
}
/** `v-model` on `<input type="number">` yields a number, so parse both shapes and reject junk. */
function parseWordId(value:unknown):number|null{
  const raw=String(value??'').trim();
  if(!raw)return 0;
  const n=Number(raw);
  return Number.isInteger(n)&&n>=0?n:null;
}
function openSentenceNew(){
  if(sentenceOpen.value&&!sentenceEdit.value)return;
  noteOpen.value=false;noteEdit.value=false;formError.value='';
  sentenceEdit.value=false;sentenceId.value=webId('web-sentence');sentenceCreatedAt.value=0;
  sWord.value='';sEn.value='';sZh.value='';sPack.value=packId.value||'CET4';sWordId.value='0';
  sentenceOpen.value=true;
}
function openSentenceEdit(s:Sentence){
  noteOpen.value=false;noteEdit.value=false;formError.value='';
  sentenceEdit.value=true;sentenceId.value=s.id;sentenceCreatedAt.value=s.created_at||0;
  sWord.value=s.word_text;sEn.value=s.sentence_en;sZh.value=s.sentence_zh||'';
  sPack.value=s.pack_id||'CET4';sWordId.value=String(s.word_id??0);
  sentenceOpen.value=true;
}
function cancelSentence(){sentenceOpen.value=false;sentenceEdit.value=false;formError.value=''}
async function saveSentence(){
  if(sentenceSaving.value)return;
  const word_text=sWord.value.trim(),sentence_en=sEn.value.trim(),sentence_zh=sZh.value.trim();
  if(!word_text){formError.value='请填写单词或短语（word_text），不能只有空格。';return}
  if(!sentence_en){formError.value='请填写英文例句（sentence_en），不能只有空格。';return}
  const word_id=parseWordId(sWordId.value);
  if(word_id===null){formError.value='词 ID 需为不小于 0 的整数。';return}
  if(!PACK_IDS.includes(sPack.value)){formError.value='请选择有效的词书。';return}
  formError.value='';personalNotice.value='';sentenceSaving.value=true;
  try{
    const editing=sentenceEdit.value;
    await api('/sentences','PUT',{
      id:sentenceId.value,word_id,pack_id:sPack.value,word_text,sentence_en,
      ...(sentence_zh?{sentence_zh}:{}),
      ...(editing&&sentenceCreatedAt.value?{created_at:sentenceCreatedAt.value}:{}),
    });
    sentenceOpen.value=false;sentenceEdit.value=false;
    await loadPersonal();
    personalNotice.value=editing?'例句已更新。':'例句已保存到云端句库。';
    emit('changed',{reason:'content'});
  }catch(e){formError.value=why(e)}
  finally{sentenceSaving.value=false}
}
function openNoteNew(){
  if(noteOpen.value&&!noteEdit.value)return;
  sentenceOpen.value=false;sentenceEdit.value=false;formError.value='';
  noteEdit.value=false;noteId.value=webId('web-note');
  nWord.value='';nContent.value='';nPack.value=packId.value||'CET4';nWordId.value='0';
  noteOpen.value=true;
}
function openNoteEdit(n:Note){
  sentenceOpen.value=false;sentenceEdit.value=false;formError.value='';
  noteEdit.value=true;noteId.value=n.id;
  nWord.value=n.word_text;nContent.value=n.content;
  nPack.value=n.pack_id||'CET4';nWordId.value=String(n.word_id??0);
  noteOpen.value=true;
}
function cancelNote(){noteOpen.value=false;noteEdit.value=false;formError.value=''}
async function saveNote(){
  if(noteSaving.value)return;
  const word_text=nWord.value.trim(),content=nContent.value.trim();
  if(!word_text){formError.value='请填写单词或短语（word_text），不能只有空格。';return}
  if(!content){formError.value='请填写笔记内容（content），不能只有空格。';return}
  const word_id=parseWordId(nWordId.value);
  if(word_id===null){formError.value='词 ID 需为不小于 0 的整数。';return}
  if(!PACK_IDS.includes(nPack.value)){formError.value='请选择有效的词书。';return}
  formError.value='';personalNotice.value='';noteSaving.value=true;
  try{
    const editing=noteEdit.value,submittedId=noteId.value;
    const r=await api<{item:Note}>('/notes','PUT',{id:submittedId,word_id,pack_id:nPack.value,word_text,content});
    noteOpen.value=false;noteEdit.value=false;
    await loadPersonal();
    personalNotice.value=editing?'笔记已更新。'
      :r.item.id===submittedId?'笔记已保存到云端。'
      :'同词同词书只保留一条笔记，已覆盖更新原笔记。';
    emit('changed',{reason:'content'});
  }catch(e){formError.value=why(e)}
  finally{noteSaving.value=false}
}
function fmt(ms:number){
  if(!ms)return '—';
  try{return new Intl.DateTimeFormat('zh-CN',{month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',timeZone:props.tz,hour12:false}).format(new Date(ms))}
  catch{return new Date(ms).toLocaleString()}
}

onMounted(()=>{void loadPacks();void loadQueue();if(props.initialSub==='personal')openPersonal()});
</script>

<template>
<section class="p16">
  <div class="row between p16-head">
    <div><p class="eyebrow">VOCABULARY & PERSONAL CLOUD</p><h2>背单词与个人内容</h2></div>
    <div class="actions p16-sub" role="tablist" aria-label="背单词与个人内容">
      <button role="tab" :aria-selected="sub==='study'" :aria-current="sub==='study'?'page':undefined" data-testid="p16-sub-study" @click="sub='study'">背单词</button>
      <button role="tab" :aria-selected="sub==='personal'" :aria-current="sub==='personal'?'page':undefined" data-testid="p16-sub-personal" @click="openPersonal">句库笔记</button>
    </div>
  </div>

  <template v-if="sub==='study'">
    <section class="box">
      <div class="row between">
        <div><p class="eyebrow">WORD PACKS</p><h3>选择词书</h3></div>
        <button :disabled="packsLoading" @click="loadPacks">刷新词书</button>
      </div>
      <p v-if="packsError" class="alert" role="alert">{{packsError}} <button @click="loadPacks">重试</button></p>
      <p v-else-if="!packs.length&&packsLoading" class="muted">正在读取词书…</p>
      <div v-else class="p16-packs">
        <button v-for="p in packs" :key="p.id" class="p16-pack" :class="{active:p.id===packId}" :aria-pressed="p.id===packId" @click="selectPack(p.id)">
          <strong>{{p.name}}</strong>
          <span class="muted">{{p.subtitle}}</span>
          <span class="p16-pack-meta">已学 {{p.learned}} / {{p.word_count}} 词<span v-if="p.due" class="p16-due">待复习 {{p.due}}</span></span>
        </button>
      </div>
    </section>

    <section class="box">
      <div class="row between">
        <div><p class="eyebrow">WORD CARDS</p><h3>{{packName}} · 学习卡片</h3></div>
        <span v-if="queue.length&&!done" class="muted p16-progress">{{progressLabel}} · 新词 {{queueMeta.new}} · 到期 {{queueMeta.due}}</span>
      </div>
      <p v-if="queueError" class="alert" role="alert">{{queueError}} <button @click="loadQueue()">重试</button></p>
      <p v-else-if="queueLoading" class="muted">正在准备词卡…</p>
      <div v-else-if="done" class="p16-done">
        <h3>{{rated?'本轮完成':'暂无需要学习的词'}}</h3>
        <p v-if="rated" class="muted">本轮 {{rated}} 张：不认识 {{session.again}} · 模糊 {{session.hard}} · 认识 {{session.good}} · 熟练 {{session.easy}}</p>
        <p v-else class="muted">这本词书的新词都已学过，且当前没有到期的复习。换一本词书，或稍后再来。</p>
        <div class="actions"><button class="primary" @click="loadQueue()">再来一轮</button></div>
      </div>
      <template v-else-if="current">
        <article class="p16-card" data-testid="p16-card">
          <p class="p16-state">{{current.state==='due'?'到期复习':'新词'}} · {{current.pack_id}}</p>
          <h2 class="p16-word" data-testid="p16-word">{{current.word}}</h2>
          <p class="p16-phon"><span>{{current.phonetic}}</span><button type="button" class="p16-speak" @click="speak">▶ 发音</button></p>
          <template v-if="!revealed">
            <p class="muted">先回想它的意思，再揭晓答案。</p>
            <div class="actions"><button class="primary" data-testid="p16-reveal" @click="revealed=true">显示释义</button></div>
          </template>
          <template v-else>
            <ul class="p16-meanings">
              <li v-for="(m,i) in current.meanings" :key="i"><b>{{m.pos}}</b> {{m.meaning}}</li>
            </ul>
            <div v-if="current.examples&&current.examples.length" class="p16-example">
              <p class="english">{{current.examples[0].en}}</p>
              <p class="muted">{{current.examples[0].zh}}</p>
            </div>
            <p v-if="current.cue" class="muted">提示：{{current.cue}}</p>
            <p class="muted">选择掌握程度，会立即写入云端并按复习算法安排下次复习：</p>
            <div class="p16-ratings">
              <button class="p16-rate again" :disabled="submitting" data-testid="p16-rate-1" @click="rate(1)">不认识<small>重来</small></button>
              <button class="p16-rate hard" :disabled="submitting" data-testid="p16-rate-2" @click="rate(2)">模糊<small>稍后再记</small></button>
              <button class="p16-rate good" :disabled="submitting" data-testid="p16-rate-3" @click="rate(3)">认识<small>正常间隔</small></button>
              <button class="p16-rate easy" :disabled="submitting" data-testid="p16-rate-4" @click="rate(4)">熟练<small>长间隔</small></button>
            </div>
          </template>
        </article>
        <p v-if="actionError" class="alert" role="alert">{{actionError}}</p>
        <p v-if="lastFeedback" class="success" role="status" data-testid="p16-feedback">{{lastFeedback}}</p>
      </template>
    </section>
    <section class="box">
      <p class="muted">评分使用与 Android 相同的 word_id / pack_id 与 p14-fsrs-variant-1 调度（非官方 FSRS 权重），会写入学习进度与复习日志；首页「学习概览」与学习分析会同步计数。</p>
    </section>
  </template>

  <template v-else>
    <section class="box">
      <div class="row between">
        <div><p class="eyebrow">CLOUD SENTENCES & NOTES</p><h3>我的句库与笔记</h3></div>
        <button :disabled="personalLoading" @click="loadPersonal">刷新</button>
      </div>
      <p v-if="personalError" class="alert" role="alert">{{personalError}} <button @click="loadPersonal">重试</button></p>
      <p v-if="personalNotice" class="success" role="status">{{personalNotice}}</p>
      <p v-if="personalLoading&&!personalLoaded" class="muted">正在读取云端句库与笔记…</p>

      <div class="row between p16-sec-head">
        <h3>句库 <span class="muted p16-count">共 {{sentences.length}} 句</span></h3>
        <button type="button" data-testid="p16-sentence-new" :aria-expanded="sentenceOpen" @click="openSentenceNew">新增例句</button>
      </div>
      <form v-if="sentenceOpen" class="p16-form" data-testid="p16-sentence-form" aria-label="新增或编辑例句" @submit.prevent="saveSentence">
        <p class="eyebrow">{{sentenceEdit?'EDIT SENTENCE':'NEW SENTENCE'}}</p>
        <div class="p16-form-grid">
          <label>词（word_text）
            <input v-model="sWord" data-testid="p16-sentence-word" name="word_text" type="text" maxlength="128" autocomplete="off" placeholder="例如 address">
          </label>
          <label>词书（pack_id）
            <select v-model="sPack" data-testid="p16-sentence-pack" name="pack_id">
              <option v-for="p in PACK_IDS" :key="p" :value="p">{{p}}</option>
            </select>
          </label>
          <label class="p16-form-wide">英文例句（sentence_en）
            <textarea v-model="sEn" data-testid="p16-sentence-en" name="sentence_en" rows="2" maxlength="4000" placeholder="We must address the issue."></textarea>
          </label>
          <label class="p16-form-wide">中文翻译（可选）
            <input v-model="sZh" data-testid="p16-sentence-zh" name="sentence_zh" type="text" maxlength="4000" placeholder="我们必须处理这个问题。">
          </label>
          <label>词 ID（可选，默认 0）
            <input v-model="sWordId" data-testid="p16-sentence-word-id" name="word_id" type="number" min="0" step="1" inputmode="numeric">
          </label>
        </div>
        <p v-if="formError" class="alert" role="alert" data-testid="p16-form-error">{{formError}}</p>
        <div class="actions p16-form-actions">
          <button type="submit" class="primary" :disabled="sentenceSaving" data-testid="p16-sentence-save">{{sentenceSaving?'正在保存…':'保存例句'}}</button>
          <button type="button" :disabled="sentenceSaving" data-testid="p16-sentence-cancel" @click="cancelSentence">取消</button>
        </div>
      </form>
      <p v-if="!personalLoading&&!sentences.length" class="empty">云端还没有收藏例句。Android 端收藏并同步后会出现在这里。</p>
      <ul v-else class="p16-list">
        <li v-for="s in sentences" :key="s.id" class="p16-item">
          <div>
            <b class="p16-tag">{{s.word_text}}</b>
            <p class="english">{{s.sentence_en}}</p>
            <p v-if="s.sentence_zh" class="muted">{{s.sentence_zh}}</p>
            <small class="muted">{{s.pack_id}} · 更新 {{fmt(s.updated_at)}}</small>
          </div>
          <div class="p16-item-actions">
            <button type="button" :data-testid="'p16-sentence-edit-'+s.id" @click="openSentenceEdit(s)">编辑</button>
            <template v-if="pendingDelete===s.id">
              <button type="button" class="p16-danger" @click="removeSentence(s.id)">确认删除</button>
              <button type="button" @click="pendingDelete=''">取消</button>
            </template>
            <button v-else type="button" @click="pendingDelete=s.id">删除</button>
          </div>
        </li>
      </ul>

      <div class="row between p16-sec-head">
        <h3>笔记 <span class="muted p16-count">共 {{notes.length}} 条</span></h3>
        <button type="button" data-testid="p16-note-new" :aria-expanded="noteOpen" @click="openNoteNew">新增笔记</button>
      </div>
      <form v-if="noteOpen" class="p16-form" data-testid="p16-note-form" aria-label="新增或编辑笔记" @submit.prevent="saveNote">
        <p class="eyebrow">{{noteEdit?'EDIT NOTE':'NEW NOTE'}}</p>
        <div class="p16-form-grid">
          <label>词（word_text）
            <input v-model="nWord" data-testid="p16-note-word" name="word_text" type="text" maxlength="128" autocomplete="off" placeholder="例如 compromise">
          </label>
          <label>词书（pack_id）
            <select v-model="nPack" data-testid="p16-note-pack" name="pack_id">
              <option v-for="p in PACK_IDS" :key="p" :value="p">{{p}}</option>
            </select>
          </label>
          <label class="p16-form-wide">笔记内容（content）
            <textarea v-model="nContent" data-testid="p16-note-content" name="content" rows="2" maxlength="4000" placeholder="易混：compromise 作动词是“危及；损害”。"></textarea>
          </label>
          <label>词 ID（可选，默认 0）
            <input v-model="nWordId" data-testid="p16-note-word-id" name="word_id" type="number" min="0" step="1" inputmode="numeric">
          </label>
        </div>
        <p v-if="formError" class="alert" role="alert" data-testid="p16-form-error">{{formError}}</p>
        <div class="actions p16-form-actions">
          <button type="submit" class="primary" :disabled="noteSaving" data-testid="p16-note-save">{{noteSaving?'正在保存…':'保存笔记'}}</button>
          <button type="button" :disabled="noteSaving" data-testid="p16-note-cancel" @click="cancelNote">取消</button>
        </div>
      </form>
      <p v-if="!personalLoading&&!notes.length" class="empty">云端还没有学习笔记。在 Android 端写下的笔记同步后会出现在这里。</p>
      <ul v-else class="p16-list">
        <li v-for="n in notes" :key="n.id" class="p16-item">
          <div>
            <b class="p16-tag">{{n.word_text}}</b>
            <p>{{n.content}}</p>
            <small class="muted">{{n.pack_id}} · 更新 {{fmt(n.updated_at)}}</small>
          </div>
          <div class="p16-item-actions">
            <button type="button" :data-testid="'p16-note-edit-'+n.id" @click="openNoteEdit(n)">编辑</button>
            <template v-if="pendingDelete===n.id">
              <button type="button" class="p16-danger" @click="removeNote(n.id)">确认删除</button>
              <button type="button" @click="pendingDelete=''">取消</button>
            </template>
            <button v-else type="button" @click="pendingDelete=n.id">删除</button>
          </div>
        </li>
      </ul>
    </section>
  </template>
</section>
</template>

<style scoped>
.p16-head{margin-bottom:.4rem}
.p16-sub{margin:0}
.p16-sub[role="tablist"]{display:flex;flex-wrap:wrap;gap:4px;padding:5px;border:1px solid var(--wf-line);border-radius:var(--wf-r-pill);background:#eef3ec;width:fit-content;max-width:100%}
.p16-sub button{border-color:transparent;background:transparent;border-radius:var(--wf-r-pill);min-height:40px;padding:8px 16px;font-weight:600;color:var(--wf-ink-soft)}
.p16-sub button:hover:not(:disabled):not([aria-current="page"]){background:#fff;border-color:transparent;color:var(--wf-primary-strong)}
.p16-sub button[aria-current="page"]{background:var(--wf-primary);border-color:var(--wf-primary);color:#fff}
.p16-sub button[aria-current="page"]:hover:not(:disabled){background:var(--wf-primary-strong);border-color:var(--wf-primary-strong);color:#fff}
.p16-packs{display:grid;grid-template-columns:repeat(auto-fill,minmax(230px,1fr));gap:.7rem;margin-top:.6rem}
.p16-pack{display:flex;flex-direction:column;align-items:flex-start;gap:.25rem;text-align:left;padding:.85rem .95rem;min-height:44px}
.p16-pack.active{border-color:var(--wf-primary);background:var(--wf-primary-tint);box-shadow:inset 0 0 0 1px var(--wf-primary)}
.p16-pack-meta{font-size:.82rem;color:var(--wf-ink-soft)}
.p16-due{display:inline-block;margin-left:.45rem;padding:.05rem .45rem;border-radius:var(--wf-r-pill);background:var(--wf-warn-soft);color:var(--wf-warn);font-size:.76rem;font-weight:600}
.p16-progress{font-size:.86rem;color:var(--wf-muted)}
.p16-card{padding:1.1rem 0 .2rem;border-top:1px solid var(--wf-line);margin-top:.6rem;max-width:640px}
.p16-state{margin:0;font-size:.8rem;font-weight:650;color:var(--wf-primary-strong)}
.p16-word{margin:.35rem 0 0;font-size:2.5rem;letter-spacing:-.01em;color:var(--wf-ink);overflow-wrap:anywhere}
.p16-phon{display:flex;align-items:center;gap:.75rem;margin:.25rem 0 .6rem;color:var(--wf-muted);flex-wrap:wrap}
.p16-speak{min-height:44px;padding:.2rem .8rem;font-size:.85rem}
.p16-meanings{margin:.5rem 0;padding-left:1.1rem}
.p16-meanings li{margin:.25rem 0}
.p16-example{margin:.6rem 0;padding:.7rem .9rem;border-radius:var(--wf-r-md);background:var(--wf-primary-tint);border:1px solid var(--wf-line)}
.p16-example p{margin:.15rem 0}
.p16-ratings{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:.55rem;margin:.7rem 0 .4rem}
.p16-rate{display:flex;flex-direction:column;align-items:center;gap:.1rem;padding:.6rem .4rem;font-weight:650;min-height:52px}
.p16-rate small{font-weight:400;font-size:.74rem;color:var(--wf-muted)}
.p16-rate.again{border-color:#e9c4b6;background:var(--wf-danger-soft);color:#8c3a26}
.p16-rate.again:hover:not(:disabled){background:#f7e0d8;border-color:var(--wf-danger)}
.p16-rate.hard{border-color:#ecd9b8;background:var(--wf-warn-soft);color:var(--wf-warn)}
.p16-rate.hard:hover:not(:disabled){background:#f7e9d2;border-color:#d9b57a}
.p16-rate.good{border-color:var(--wf-primary);background:var(--wf-primary-tint)}
.p16-rate.easy{border-color:#cfe3d1;background:var(--wf-primary-soft);color:var(--wf-primary-strong)}
.p16-done{margin-top:.6rem}
.p16-list{list-style:none;padding:0;margin:.5rem 0 1.2rem;border-top:1px solid var(--wf-line)}
.p16-item{display:flex;justify-content:space-between;align-items:flex-start;gap:.9rem;padding:.9rem .1rem;border-bottom:1px solid var(--wf-line)}
.p16-item p{margin:.2rem 0;overflow-wrap:anywhere}
.p16-tag{display:inline-block;color:var(--wf-primary-strong);font-weight:600;margin-bottom:.15rem}
.p16-item-actions{display:flex;gap:.4rem;flex-shrink:0;flex-wrap:wrap}
.p16-danger{background:var(--wf-danger-soft);border-color:#e9c4b6;color:#8c3a26}
.p16-danger:hover:not(:disabled){background:#f7e0d8;border-color:var(--wf-danger)}
.p16-count{font-weight:400;font-size:.92rem;color:var(--wf-muted)}
.p16-sec-head{align-items:center;gap:.6rem;margin:1rem 0 .35rem;display:flex;flex-wrap:wrap}
.p16-sec-head h3{margin:0}
.p16-form{margin:.55rem 0 .9rem;padding:1rem 1.1rem;border:1px solid var(--wf-line);border-radius:var(--wf-r-md);background:var(--wf-card-soft)}
.p16-form .eyebrow{margin-bottom:.45rem}
.p16-form-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:.55rem .9rem}
.p16-form-wide{grid-column:1 / -1}
.p16-form label{font-size:.86rem;min-width:0}
.p16-form-actions{margin:.7rem 0 0;display:flex;flex-wrap:wrap;gap:.5rem}
@media (max-width:640px){.p16-form-grid{grid-template-columns:1fr}.p16-ratings{grid-template-columns:repeat(2,minmax(0,1fr))}.p16-item{flex-direction:column}.p16-sub[role="tablist"]{width:100%}.p16-sub button{flex:1 1 auto;min-height:44px}}
@media (prefers-reduced-motion:reduce){.p16-pack,.p16-rate,.p16-sub button{transition-duration:.01ms;animation-duration:.01ms}}
</style>
