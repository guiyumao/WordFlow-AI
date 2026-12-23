<script setup lang="ts">
import {computed,ref,onMounted} from 'vue';
import {api,why} from './api';

const props=defineProps<{tz:string}>();
const emit=defineEmits<{'open-p12':[word:string]}>();
type Sub='plan'|'weak'|'coach'|'stats';
const sub=ref<Sub>('plan');
const busy=ref(''),notice=ref(''),error=ref('');

/* ---------- shared types ---------- */
interface Budget {minutes:number;new_cap:number;review_cap:number;target_book:string;target_exam?:string}
interface Task {
  task_id:string;word:string;type:string;est_sec:number;done:boolean;done_at:number;priority:number;
  source_label?:string;reason_code?:string;reason_text?:string;meaning?:string;weak_type?:string;weak_label?:string;
  suggested_modes?:string[];carried_from?:string;overdue_days?:number;rank?:number;pack_id?:string;
}
interface Deferred {word?:string;type?:string;count?:number;reason?:string;code?:string;est_sec?:number}
interface PlanDoc {
  plan_id:string;date:string;tz:string;version:number;rules_version:string;status:string;generated_at:number;updated_at:number;
  budget:Budget;rest_day:boolean;tasks:Task[];progress:{done:number;total:number};
  message?:string;
  summary:{empty_note?:string;done?:number;total?:number;est_total_sec?:number;est_source?:string;budget_sec?:number;due_total?:number;due_scheduled?:number;
    due_backlog?:number;weak_scheduled?:number;new_scheduled?:number;unfinished_scheduled?:number;deferred?:Deferred[];rest_day?:boolean;
    candidate_counts?:Record<string,number>;new_candidates_available?:number};
  adjustments?:{at:number;action:string;detail:string}[];
  postponed?:{word:string;type?:string;reason:string;postponed_at:number}[];
  reproducibility?:Record<string,unknown>;
}
interface TodayDoc {date:string;tz:string;weekday:number;is_rest_day:boolean;settings:{personalization_enabled:boolean;budget:Budget;rest_weekdays:number[];rest_dates:string[]};
  plan:PlanDoc|null;continue_last:{note:string;next_task:Task|null}|null}
interface SettingsDoc {personalization_enabled:boolean;budget:Budget;rest_weekdays:number[];rest_dates:string[];rules_version:string;lexicon_available:boolean;
  defaults:{budget:Budget};notes:string}
interface MetaDoc {rules_version:string;estimate_source:string;estimates_sec:Record<string,number>;task_types:Record<string,string>;weak_labels:Record<string,string>;
  weak_modes:Record<string,string[]>;mode_labels:Record<string,string>;coach_kinds:Record<string,string>;coach_mode:string;lexicon_available:boolean;priority_rule:string}
interface WeakItem {word:string;word_id?:number;meaning?:string;primary_type:string;primary_label:string;types:string[];status:string;confidence:string;
  evidence_count:number;last_practiced_at?:number;evidence:{type:string;label:string;count:number;last_at?:number;sources?:string[];details?:string[]}[];
  suggested_modes:string[];suggested_mode_labels?:string[]}
interface WeakDoc {window:{days:number;tz:string;from_date:string;to_date:string};items:WeakItem[];
  summary:{total:number;weak:number;unconfirmed:number;by_type:Record<string,number>;sufficient:boolean;note:string}}
interface DrillDoc {drill_id:string;word:string;word_key?:string;meaning?:string;ipa?:string;pack_id?:string;mode:string;mode_label?:string;prompt:string;
  options?:string[]|null;weak_type?:string|null;weak_label?:string|null;attempts_count?:number;tts_text?:string;created_at?:number;
  result?:{correct:boolean;correct_answer:string;word?:string;submitted_at?:number;attempt_no?:number;first_attempt_correct?:boolean}|null}
interface SubmitDoc {correct:boolean;correct_answer:string;add_to_review:boolean;fsrs_modified:boolean;evidence?:{type:string;label:string}[];
  retry_result?:{attempts:number;first_attempt_correct:boolean;this_attempt_correct?:boolean};add_to_review_note?:string;message?:string}
interface CoachContent {summary:string;tips:string[];example?:string;exercise?:{question:string;answer:string;target_word?:string}}
interface CoachResp {request_id?:string;kind?:string;kind_label?:string;word?:string|null;status:string;source:string;cached?:boolean;reused?:boolean;valid?:boolean;
  stored?:boolean;degraded?:boolean;degraded_reason?:string;message?:string;content:CoachContent|null;
  validation?:{valid:boolean;errors:string[];checks:{check:string;passed:boolean;detail?:string}[]}}
interface CoachHistoryItem {request_id:string;kind:string;kind_label?:string;word?:string|null;source?:string;created_at?:number;completed_at?:number;
  content:CoachContent|null;validation_passed:boolean}
interface Metric {label?:string;value:unknown;unit?:string;sufficient:boolean;note?:string;definition?:string;source?:string;sources?:string[];
  sample_count?:number;window?:{days:number;from_date:string;to_date:string;tz?:string};windows?:Record<string,unknown>;computed_at?:number;dedup?:string;
  numerator?:number;denominator?:number}
interface StatsDoc {days:number;window:{days:number;tz:string;from_date:string;to_date:string};metrics:Record<string,Metric & Record<string,unknown>>}
interface ProfileDoc {rules_version?:string;computed_at?:number;window?:{days:number;tz?:string;from_date:string;to_date:string};
  privacy?:string;dimensions:Record<string,{label?:string;metrics:Metric[]}>}

/* ---------- plan ---------- */
const meta=ref<MetaDoc|null>(null);
const today=ref<TodayDoc|null>(null),settingsDoc=ref<SettingsDoc|null>(null),planError=ref('');
const budgetForm=ref({minutes:15,new_cap:10,review_cap:40,target_book:'CET4'});
const customBudget=ref(false);
const WEEKDAYS=['周一','周二','周三','周四','周五','周六','周日'];
const BOOKS=['CET4','CET6','KAOYAN_1','KAOYAN_2','DAILY','IELTS'];
function pickBudget(b:Budget){budgetForm.value={minutes:b.minutes,new_cap:b.new_cap,review_cap:b.review_cap,target_book:b.target_book||'CET4'}}
async function loadPlan(){
  try{
    const [t,s]=await Promise.all([
      api<TodayDoc>(`/p11/plans/today?tz=${encodeURIComponent(props.tz)}`),
      api<SettingsDoc>('/p11/settings'),
    ]);
    today.value=t;settingsDoc.value=s;
    pickBudget(s.budget);
    planError.value='';
  }catch(e){planError.value=why(e)}
}
async function saveSettingsPatch(patch:Record<string,unknown>,msg:string){
  await api<SettingsDoc>('/p11/settings','PUT',patch);
  notice.value=msg;
}
async function generatePlan(){
  if(busy.value)return;busy.value='generate';error.value='';
  try{
    const b={...budgetForm.value};
    await saveSettingsPatch({budget:b},`已保存预算：${b.minutes} 分钟 · 新词上限 ${b.new_cap} · 复习上限 ${b.review_cap} · 词书 ${b.target_book}`);
    await api<PlanDoc>('/p11/plans/generate','POST',{tz:props.tz,budget:b});
    notice.value+='；今日计划已生成/更新，已完成的任务会保留。';
    await loadPlan();
  }catch(e){error.value=why(e)}finally{busy.value=''}
}
function quickBudget(minutes:number){customBudget.value=false;const b={...budgetForm.value,minutes};budgetForm.value=b;void generatePlan()}
async function completeTask(t:Task){
  if(!today.value?.plan||busy.value)return;busy.value='task:'+t.task_id;error.value='';
  try{
    await api<PlanDoc>(`/p11/plans/${today.value.plan.date}/tasks/${encodeURIComponent(t.task_id)}/complete`,'POST',{done:!t.done,now_ms:Date.now()});
    notice.value=t.done?`已取消完成：${t.word}`:`已完成：${t.word}`;
    await loadPlan();
  }catch(e){error.value=why(e)}finally{busy.value=''}
}
async function adjust(action:string,extra:Record<string,unknown>={},msg=''){
  if(!today.value?.plan||busy.value)return;busy.value='adjust';error.value='';
  try{
    await api<PlanDoc>(`/p11/plans/${today.value.plan.date}`,'PATCH',{action,...extra,tz:props.tz,now_ms:Date.now()});
    notice.value=msg||'计划已更新。';
    await loadPlan();
  }catch(e){error.value=why(e)}finally{busy.value=''}
}
function adjustBudget(){void adjust('adjust',{budget:{...budgetForm.value}},'已按新预算重排今日任务（保留已完成项）。')}
function toggleRest(){void adjust('rest_day',{rest_day:!today.value?.plan?.rest_day},today.value?.plan?.rest_day?'已取消休息日，重新生成计划。':'已设为休息日：今日不再排新任务，已完成项保留。')}
async function togglePersonalization(){
  if(!settingsDoc.value||busy.value)return;busy.value='pref';error.value='';
  try{await saveSettingsPatch({personalization_enabled:!settingsDoc.value.personalization_enabled},settingsDoc.value.personalization_enabled?'已关闭个性化：AI 教练不再给出建议，计划与练习不受影响。':'已开启个性化建议。');await loadPlan()}
  catch(e){error.value=why(e)}finally{busy.value=''}
}
const deferred=computed(()=>today.value?.plan?.summary?.deferred||[]);
const sortedTasks=computed(()=>{
  const ts=today.value?.plan?.tasks||[];
  return [...ts].sort((a,b)=>(Number(a.priority||0)-Number(b.priority||0))||0);
});

/* ---------- weak items & drills ---------- */
const weak=ref<WeakDoc|null>(null),weakError=ref('');
const drill=ref<DrillDoc|null>(null),drillAnswer=ref(''),drillResult=ref<SubmitDoc|null>(null),drillError=ref(''),drillBusy=ref(false);
const drillStarted=ref(0),drillMode=ref('recall'),clozeSentence=ref('The ___ of matter can change.'),freeWord=ref('');
const drillHistory=ref<DrillDoc[]>([]);
async function loadWeak(){
  try{weak.value=await api<WeakDoc>(`/p11/weak-items?tz=${encodeURIComponent(props.tz)}`);weakError.value=''}
  catch(e){weakError.value=why(e)}
}
async function loadDrillHistory(){
  try{drillHistory.value=(await api<{items:DrillDoc[]}>('/p11/drills/history?limit=10')).items}
  catch{/* history is optional */}
}
async function startDrill(word:string,mode:string){
  if(drillBusy.value)return;drillBusy.value=true;drillError.value='';drillResult.value=null;drillAnswer.value='';
  try{
    const body:Record<string,unknown>={word,mode,tz:props.tz,now_ms:Date.now()};
    if(mode==='cloze')body.sentence=clozeSentence.value;
    drill.value=await api<DrillDoc>('/p11/drills','POST',body);
    drillStarted.value=Date.now();sub.value='weak';
  }catch(e){drillError.value=why(e)}
  finally{drillBusy.value=false}
}
async function submitDrill(){
  if(!drill.value||drillBusy.value)return;
  if(!drillAnswer.value.trim()){drillError.value='请先输入或选择答案。';return}
  drillBusy.value=true;drillError.value='';
  try{
    drillResult.value=await api<SubmitDoc>(`/p11/drills/${drill.value.drill_id}/submit`,'POST',{
      answer:drillAnswer.value,elapsed_ms:Math.max(0,Date.now()-drillStarted.value),now_ms:Date.now(),tz:props.tz});
    void loadDrillHistory();void loadWeak();
  }catch(e){drillError.value=why(e)}
  finally{drillBusy.value=false}
}
function retryDrill(){drillAnswer.value='';drillResult.value=null;drillError.value='';drillStarted.value=Date.now()}
function closeDrill(){drill.value=null;drillResult.value=null;drillAnswer.value='';drillError.value=''}

/* ---------- coach ---------- */
const coachKind=ref('daily_advice'),coachWord=ref(''),coachResp=ref<CoachResp|null>(null),coachError=ref(''),coachBusy=ref(false);
const coachHistory=ref<CoachHistoryItem[]>([]),coachHistoryError=ref('');
let coachRequestId='';
const needsWord=computed(()=>['error_explain','example_sentences','short_text','weak_exercise'].includes(coachKind.value));
const coachSourceLabel=computed(()=>{
  const s=coachResp.value?.source;return s==='mock'?'模拟模型（离线确定性输出）':s==='replay'?'历史回放':s==='cache'?'校验通过的缓存':s==='local_fallback'?'本地规则兜底':s==='none'?'未调用模型':'未知';
});
async function loadCoachHistory(){
  try{coachHistory.value=(await api<{items:CoachHistoryItem[]}>('/p11/coach/history')).items;coachHistoryError.value=''}
  catch(e){coachHistoryError.value=why(e)}
}
async function askCoach(){
  if(coachBusy.value)return;
  if(needsWord.value&&!coachWord.value.trim()){coachError.value='该建议类型需要先填写目标单词。';return}
  coachBusy.value=true;coachError.value='';coachResp.value=null;
  const requestId='web-'+newId();coachRequestId=requestId;
  try{
    const input:Record<string,unknown>={request_id:requestId,kind:coachKind.value,tz:props.tz,now_ms:Date.now()};
    if(coachWord.value.trim())input.word=coachWord.value.trim();
    const r=await api<CoachResp>('/p11/coach/suggest','POST',input);
    if(!coachBusy.value)return; // cancelled while waiting
    coachResp.value=r;
    if(r.status==='degraded')coachError.value='模型输出不合格或不可用，未写入正式记录/缓存；已返回本地规则建议。今日计划与练习不受影响。';
    else if(r.status==='disabled')coachError.value=r.message||'个性化建议已关闭。';
    void loadCoachHistory();
  }catch(e){
    if(!coachBusy.value)return;
    coachError.value='建议生成失败或超时：'+why(e)+'。今日计划与练习不受影响。';
  }finally{coachBusy.value=false}
}
async function cancelCoach(){
  if(!coachBusy.value)return;
  const rid=coachRequestId;
  coachBusy.value=false;
  coachError.value='已取消本次建议请求；今日计划与练习不受影响。';
  try{await api(`/p11/coach/requests/${encodeURIComponent(rid)}/cancel`,'POST',{})}catch{/* best effort */}
}
async function deleteCoachHistory(){
  coachBusy.value=true;coachError.value='';
  try{
    const r=await api<{deleted:number}>('/p11/coach/history','DELETE');
    notice.value=`已删除 ${r.deleted} 条 AI 建议历史（不影响学习计划与练习记录）。`;
    coachResp.value=null;await loadCoachHistory();
  }catch(e){coachError.value=why(e)}finally{coachBusy.value=false}
}

/* ---------- stats & profile ---------- */
const statsDays=ref(7),statsDoc=ref<StatsDoc|null>(null),profileDoc=ref<ProfileDoc|null>(null),statsError=ref('');
async function loadStats(){
  statsError.value='';
  try{
    const [s,p]=await Promise.all([
      api<StatsDoc>(`/p11/stats?days=${statsDays.value}&tz=${encodeURIComponent(props.tz)}`),
      api<ProfileDoc>(`/p11/profile?days=${statsDays.value}&tz=${encodeURIComponent(props.tz)}`),
    ]);
    statsDoc.value=s;profileDoc.value=p;
  }catch(e){statsError.value=why(e)}
}
function setStatsDays(d:number){statsDays.value=d;void loadStats()}

/* ---------- formatting ---------- */
function newId(){try{return crypto.randomUUID()}catch{return String(Date.now())+'-'+Math.random().toString(16).slice(2)}}
function fmtTime(ms?:number){if(!ms)return '—';try{return new Date(ms).toLocaleString('zh-CN',{hour12:false,month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'})}catch{return '—'}}
function fmtSec(s?:number){const n=Number(s||0);if(n<60)return n+' 秒';return Math.round(n/60*10)/10+' 分钟'}
function typeName(t:string){return meta.value?.task_types?.[t]||t}
function modeName(m:string){return meta.value?.mode_labels?.[m]||m}
function metricValue(v:unknown){if(v===null||v===undefined)return '—';if(typeof v==='number')return String(v);if(typeof v==='object')return Object.entries(v as Record<string,unknown>).map(([k,x])=>k+'='+x).join(' · ');return String(v)}
function openSub(s:Sub){sub.value=s;if(s==='plan')void loadPlan();if(s==='weak'){void loadWeak();void loadDrillHistory()}if(s==='coach')void loadCoachHistory();if(s==='stats')void loadStats()}

onMounted(async()=>{
  try{meta.value=await api<MetaDoc>('/p11/meta')}catch{/* labels fall back to raw keys */}
  await Promise.all([loadPlan(),loadWeak(),loadCoachHistory(),loadStats()]);
});
</script>

<template>
<section class="p11" aria-label="P11 个性化学习">
  <div class="page-kicker">学习端 <span>/</span> P11 个性化学习与智能复习</div>
  <section class="study-welcome">
    <p class="eyebrow">P11 · PERSONALIZED STUDY</p>
    <h1>按你的记忆状态，安排今天学什么。</h1>
    <p>今日计划按「到期复习 → 薄弱项 → 未完成任务 → 新词」排序；专项练习不会改动 FSRS，只有正式复习评分才写入复习记录。AI 教练默认使用离线模拟模型，不产生付费调用。</p>
  </section>
  <nav class="actions learner-tabs" aria-label="P11 导航">
    <button :aria-current="sub==='plan'?'page':undefined" @click="openSub('plan')">今日计划</button>
    <button :aria-current="sub==='weak'?'page':undefined" @click="openSub('weak')">薄弱项训练</button>
    <button :aria-current="sub==='coach'?'page':undefined" @click="openSub('coach')">AI 学习教练</button>
    <button :aria-current="sub==='stats'?'page':undefined" @click="openSub('stats')">学习统计</button>
  </nav>
  <p v-if="notice" class="success" role="status">{{notice}}</p>
  <p v-if="error" class="alert" role="alert">{{error}}</p>

  <!-- ============ 今日计划 ============ -->
  <template v-if="sub==='plan'">
    <p v-if="planError" class="alert" role="alert">{{planError}} <button @click="loadPlan">重试</button></p>
    <section class="box">
      <p class="eyebrow">DAILY PLAN</p>
      <h2>今日计划 <small class="muted" v-if="today">{{today.date}} · {{WEEKDAYS[today.weekday]||''}} · {{today.tz}}<template v-if="today.is_rest_day"> · 休息日</template></small></h2>
      <p class="muted" v-if="meta">规则版本 {{meta.rules_version}} · 排序：{{meta.priority_rule}} · 时间估算来源：{{meta.estimate_source}}（可配置估算值，非实测时长）</p>
      <div class="actions p11-quick">
        <button :class="{primary:!customBudget&&budgetForm.minutes===5}" :disabled="!!busy" @click="quickBudget(5)">5 分钟</button>
        <button :class="{primary:!customBudget&&budgetForm.minutes===15}" :disabled="!!busy" @click="quickBudget(15)">15 分钟</button>
        <button :class="{primary:!customBudget&&budgetForm.minutes===30}" :disabled="!!busy" @click="quickBudget(30)">30 分钟</button>
        <button @click="customBudget=!customBudget">{{customBudget?'收起自定义':'自定义预算'}}</button>
      </div>
      <form v-if="customBudget" class="p11-form" @submit.prevent="generatePlan">
        <label>学习时长（分钟 5–180）<input v-model.number="budgetForm.minutes" type="number" min="5" max="180" required></label>
        <label>新词上限（0–100）<input v-model.number="budgetForm.new_cap" type="number" min="0" max="100" required></label>
        <label>复习上限（0–300）<input v-model.number="budgetForm.review_cap" type="number" min="0" max="300" required></label>
        <label>目标词书<select v-model="budgetForm.target_book"><option v-for="b in BOOKS" :key="b" :value="b">{{b}}</option></select></label>
        <div class="actions"><button class="primary" :disabled="!!busy">{{busy==='generate'?'正在生成…':'按此预算生成计划'}}</button></div>
      </form>
      <p v-if="settingsDoc" class="muted">个性化建议：<b>{{settingsDoc.personalization_enabled?'已开启':'已关闭'}}</b>
        <button :disabled="!!busy" @click="togglePersonalization">{{settingsDoc.personalization_enabled?'关闭个性化':'开启个性化'}}</button>
        · 设置只影响计划与建议，可随时恢复默认。</p>
    </section>

    <section v-if="today&&!today.plan" class="box">
      <h3>今天还没有学习计划</h3>
      <p class="muted">点击下方按钮，按当前预算（{{budgetForm.minutes}} 分钟）与你的到期复习、薄弱项生成今日计划。</p>
      <div class="actions"><button class="primary" :disabled="!!busy" @click="generatePlan">{{busy==='generate'?'正在生成…':'生成今日计划'}}</button></div>
    </section>

    <template v-if="today?.plan">
      <section class="box">
        <div class="row between">
          <div>
            <p class="eyebrow">TODAY · v{{today.plan.version}}</p>
            <h3>{{today.plan.rest_day?'今日为休息日':`今日任务 ${today.plan.progress.done} / ${today.plan.progress.total}`}}</h3>
          </div>
          <div class="actions">
            <button :disabled="!!busy" @click="generatePlan">刷新计划</button>
            <button :disabled="!!busy" @click="toggleRest">{{today.plan.rest_day?'取消休息日':'设为休息日'}}</button>
            <button :disabled="!!busy" @click="adjust('restore_defaults',{},'已恢复默认推荐设置。')">恢复默认</button>
          </div>
        </div>
        <div class="metrics">
          <div><strong>{{today.plan.progress.done}}</strong><small>已完成</small></div>
          <div><strong>{{today.plan.progress.total}}</strong><small>计划任务</small></div>
          <div><strong>{{fmtSec(today.plan.summary.est_total_sec)}}</strong><small>估算时长（可配置估算）</small></div>
          <div><strong>{{today.plan.budget.minutes}} 分钟</strong><small>预算 · 新词 {{today.plan.budget.new_cap}} / 复习 {{today.plan.budget.review_cap}}</small></div>
          <div><strong>{{today.plan.summary.due_backlog??0}}</strong><small>到期顺延（共 {{today.plan.summary.due_total??0}} 到期）</small></div>
          <div><strong>{{today.plan.budget.target_book}}</strong><small>目标词书</small></div>
        </div>
        <p v-if="today.continue_last?.next_task" class="muted">继续上次学习：<b>{{today.continue_last.next_task.word}}</b>（{{typeName(today.continue_last.next_task.type)}}）—— {{today.continue_last.note}}</p>
        <div v-if="deferred.length" class="p11-deferred">
          <h3>延后 / 顺延说明</h3>
          <ul class="inline-list">
            <li v-for="(d,i) in deferred" :key="i">{{d.word?`${d.word}：`:''}}{{typeName(d.type||'')}} {{d.count?`${d.count} 项`:''}} — {{d.reason||d.code||'已延后'}}</li>
          </ul>
        </div>
        <div v-if="!today.plan.rest_day&&today.plan.tasks.length" class="actions">
          <button :disabled="!!busy" @click="adjust('reduce',{},'已按你的选择减少今日任务（保留已完成项）。')">减少任务</button>
        </div>
      </section>

      <section class="box" v-if="sortedTasks.length">
        <h3>任务列表</h3>
        <ul class="practice-history p11-tasks">
          <li v-for="t in sortedTasks" :key="t.task_id" :class="{done:t.done}">
            <div class="p11-task-head">
              <b>{{t.word}}</b>
              <span class="p11-tag">{{typeName(t.type)}}</span>
              <span class="muted">{{fmtSec(t.est_sec)}} · 优先级 {{t.priority}}<template v-if="t.meaning"> · {{t.meaning}}</template></span>
            </div>
            <span class="muted">{{t.reason_text}}</span>
            <div class="actions">
              <button class="primary" :disabled="!!busy" @click="completeTask(t)">{{t.done?'已完成 ✓（点击撤销）':'标记完成'}}</button>
              <template v-if="!t.done">
                <button v-if="t.type==='new'" :disabled="!!busy" @click="adjust('replace',{word:t.word},`已更换推荐新词（原：${t.word}）。`)">更换推荐</button>
                <button :disabled="!!busy" @click="adjust('exclude',{word:t.word},`今日暂不推荐：${t.word}（次日恢复）。`)">暂不推荐</button>
                <button :disabled="!!busy" @click="adjust('snooze',{word:t.word},`已延期：${t.word}（记录延期原因：用户主动延期）。`)">延期</button>
              </template>
            </div>
          </li>
        </ul>
        <p class="muted">修改预算、减少/更换任务都会生成新的计划版本，并保留当日已完成项。</p>
      </section>
      <section class="box" v-else>
        <p class="empty">{{today.plan.rest_day?'休息日不安排任务：好好休息，明天继续。':(today.plan.message||today.plan.summary.empty_note||'当前没有排入任务：可调整预算或关闭休息日后再生成。')}}</p>
      </section>
    </template>
  </template>

  <!-- ============ 薄弱项训练 ============ -->
  <template v-if="sub==='weak'">
    <section class="box">
      <p class="eyebrow">WEAK ITEMS</p><h2>薄弱项与待确认</h2>
      <p v-if="weakError" class="alert" role="alert">{{weakError}} <button @click="loadWeak">重试</button></p>
      <template v-else-if="weak">
        <p class="muted">分析窗口：{{weak.window.from_date}} ~ {{weak.window.to_date}}（{{weak.window.days}} 天）· 已确认薄弱 {{weak.summary.weak}} · 待确认 {{weak.summary.unconfirmed}}</p>
        <p v-if="!weak.summary.sufficient" class="empty">数据不足：{{weak.summary.note}}</p>
        <ul class="practice-history p11-weak">
          <li v-for="w in weak.items" :key="w.word">
            <div class="p11-task-head"><b>{{w.word}}</b><span class="p11-tag">{{w.primary_label}}</span>
              <span class="p11-tag ghost">{{w.status==='weak'?'薄弱项':'待确认'}} · 置信度 {{w.confidence}}</span>
              <span class="muted" v-if="w.meaning">{{w.meaning}}</span></div>
            <span class="muted">证据 {{w.evidence_count}} 条：<template v-for="(e,i) in w.evidence" :key="i">{{e.label}}×{{e.count}}<template v-if="i<w.evidence.length-1">；</template></template></span>
            <div class="actions">
              <button class="primary" :disabled="drillBusy" @click="startDrill(w.word,w.suggested_modes[0]||'recall')">推荐：{{modeName(w.suggested_modes[0]||'recall')}}</button>
              <button v-for="m in w.suggested_modes.slice(1,3)" :key="m" :disabled="drillBusy" @click="startDrill(w.word,m)">{{modeName(m)}}</button>
              <button :disabled="drillBusy" @click="startDrill(w.word,'retry')">错词重练</button>
<button :data-testid="'p11-open-p12-'+w.word" @click="emit('open-p12',w.word)">去语境媒体练习</button>
            </div>
          </li>
        </ul>
        <p v-if="!weak.items.length" class="empty">暂无薄弱项记录。完成正式复习评分、场景练习或纠错练习后，这里会出现薄弱项与待确认项。</p>
      </template>
    </section>

    <section class="box">
      <h3>自由专项练习</h3>
      <p class="muted">输入任意单词并选择模式：回忆、听写、场景填空、易混词辨析、错词重练。专项练习<b>不会改动 FSRS 与复习记录</b>；只有正式复习评分才写入复习事件。</p>
      <div class="p11-form">
        <label>单词<input v-model="freeWord" placeholder="例如 state" autocomplete="off" spellcheck="false"></label>
        <label>模式<select v-model="drillMode"><option v-for="(label,key) in (meta?.mode_labels||{recall:'回忆',dictation:'听写',cloze:'场景填空',confusable:'易混词辨析',retry:'错词重练'})" :key="key" :value="key">{{label}}</option></select></label>
        <label v-if="drillMode==='cloze'">填空句子（用 ___ 表示空）<input v-model="clozeSentence"></label>
        <div class="actions"><button class="primary" :disabled="drillBusy||!freeWord.trim()" @click="startDrill(freeWord.trim(),drillMode)">开始练习</button></div>
      </div>
      <p v-if="drillError" class="alert" role="alert">{{drillError}}</p>
    </section>

    <section v-if="drill" class="box practice-panel">
      <div class="row between"><div><p class="eyebrow">DRILL · {{drill.mode_label||modeName(drill.mode)}}</p><h2>{{drill.word}} <small class="muted" v-if="drill.ipa">{{drill.ipa}}</small></h2></div><button @click="closeDrill">结束练习</button></div>
      <p class="muted">题型：{{drill.mode_label||modeName(drill.mode)}}<template v-if="drill.weak_label"> · 错因：{{drill.weak_label}}</template> · 不会修改 FSRS 状态</p>
      <p class="english">{{drill.prompt}}</p>
      <p class="muted" v-if="drill.meaning">释义参考：{{drill.meaning}}</p>
      <form @submit.prevent="submitDrill">
        <template v-if="drill.options&&drill.options.length">
          <div class="actions p11-options">
            <button v-for="(o,i) in drill.options" :key="i" type="button" :class="{primary:drillAnswer===o}" @click="drillAnswer=o">{{String.fromCharCode(65+i)}}. {{o}}</button>
          </div>
        </template>
        <label v-else>你的答案<input v-model="drillAnswer" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="输入英文单词"></label>
        <div class="actions">
          <button class="primary" type="submit" :disabled="drillBusy||!drillAnswer.trim()">{{drillBusy?'正在提交…':'提交答案'}}</button>
          <button v-if="drillResult" type="button" @click="retryDrill">重练一次（记录多次尝试）</button>
        </div>
      </form>
      <div v-if="drillResult" role="status" :class="drillResult.correct?'success':'alert'">
        <b>{{drillResult.correct?'回答正确':'回答错误'}}</b> · 正确答案：{{drillResult.correct_answer}}
        <template v-if="drillResult.retry_result"> · 已尝试 {{drillResult.retry_result.attempts}} 次 · 首次答对：{{drillResult.retry_result.first_attempt_correct?'是':'否'}}</template>
        <p v-if="drillResult.add_to_review_note" class="muted">{{drillResult.add_to_review_note}}</p>
        <p class="muted" v-if="drillResult.fsrs_modified===false">本次专项练习 fsrs_modified = false：未写入复习评分。</p>
      </div>
    </section>

    <section class="box">
      <div class="row between"><div><p class="eyebrow">DRILL HISTORY</p><h3>最近专项练习</h3></div><button @click="loadDrillHistory">刷新</button></div>
      <p v-if="!drillHistory.length" class="empty">还没有专项练习记录。</p>
      <ul v-else class="practice-history">
        <li v-for="d in drillHistory" :key="d.drill_id"><b>{{d.word}}</b>
          <span class="muted">{{d.mode_label||modeName(d.mode)}} · {{d.result?(d.result.correct?'答对':'答错'):'未提交'}}<template v-if="d.result"> · 正确答案 {{d.result.correct_answer}}</template> · {{fmtTime(d.created_at)}}</span>
        </li>
      </ul>
    </section>
  </template>

  <!-- ============ AI 学习教练 ============ -->
  <template v-if="sub==='coach'">
    <section class="box">
      <p class="eyebrow">AI STUDY COACH</p><h2>AI 学习教练</h2>
      <p class="muted">当前模型模式：<b>{{meta?.coach_mode||'mock'}}</b>（默认离线模拟，不发送付费请求）。只向模型发送白名单脱敏事实，不发送账号、密码或令牌；输出需通过结构、目标词、语言、长度与难度校验，不合格不写入正式记录与缓存。</p>
      <p v-if="settingsDoc&&!settingsDoc.personalization_enabled" class="alert" role="alert">个性化建议已在设置中关闭：AI 教练不会生成或记录建议，今日计划与练习不受影响。</p>
      <form class="p11-form" @submit.prevent="askCoach">
        <label>建议类型<select v-model="coachKind"><option v-for="(label,key) in (meta?.coach_kinds||{daily_advice:'今日学习建议',error_explain:'错因讲解',example_sentences:'例句生成',short_text:'短文阅读',plan_explain:'计划解释',weak_exercise:'薄弱专项题'})" :key="key" :value="key">{{label}}</option></select></label>
        <label>目标单词（{{needsWord?'必填':'可选'}}）<input v-model="coachWord" placeholder="例如 state" autocomplete="off" spellcheck="false"></label>
        <div class="actions">
          <button class="primary" type="submit" :disabled="coachBusy">{{coachBusy?'正在生成建议…':'获取 AI 建议'}}</button>
          <button v-if="coachBusy" type="button" @click="cancelCoach">取消请求</button>
        </div>
      </form>
      <p v-if="coachError" class="alert" role="alert">{{coachError}}</p>
      <div v-if="coachResp" class="p11-coach-resp" role="status">
        <p><span class="p11-tag">{{coachResp.status==='ok'?'已生成':coachResp.status==='degraded'?'已降级为本地规则建议':'未生成'}}</span>
          <span class="p11-tag ghost">来源：{{coachSourceLabel}}</span>
          <span class="p11-tag ghost" v-if="coachResp.reused">复用相同请求</span>
          <span class="p11-tag ghost" v-if="coachResp.cached&&!coachResp.reused">命中缓存</span>
          <span class="p11-tag ghost" v-if="coachResp.valid">校验通过</span>
          <span class="p11-tag ghost" v-if="coachResp.stored">已保存到历史</span>
          <span class="p11-tag ghost" v-if="coachResp.degraded">未写入正式记录/缓存（{{coachResp.degraded_reason||'degraded'}}）</span></p>
        <p v-if="coachResp.message" class="muted">{{coachResp.message}}</p>
        <template v-if="coachResp.content">
          <h3>讲解</h3><p>{{coachResp.content.summary}}</p>
          <h3>练习建议</h3>
          <ol><li v-for="(tip,i) in coachResp.content.tips" :key="i">{{tip}}</li></ol>
          <p v-if="coachResp.content.example" class="english">{{coachResp.content.example}}</p>
          <div v-if="coachResp.content.exercise" class="p11-exercise">
            <h3>专项题</h3><p>{{coachResp.content.exercise.question}}</p>
            <details><summary>查看参考答案</summary><p>{{coachResp.content.exercise.answer}}</p></details>
          </div>
        </template>
        <details v-if="coachResp.validation?.checks?.length"><summary>结构校验明细（{{coachResp.validation.checks.filter(c=>c.passed).length}}/{{coachResp.validation.checks.length}} 通过）</summary>
          <ul class="inline-list"><li v-for="c in coachResp.validation.checks" :key="c.check">{{c.passed?'✓':'✗'}} {{c.check}}（{{c.detail}}）</li></ul>
        </details>
      </div>
    </section>

    <section class="box">
      <div class="row between"><div><p class="eyebrow">COACH HISTORY</p><h3>AI 建议历史</h3></div>
        <div class="actions"><button @click="loadCoachHistory">刷新</button><button :disabled="coachBusy||!coachHistory.length" @click="deleteCoachHistory">删除全部历史</button></div></div>
      <p v-if="coachHistoryError" class="alert" role="alert">{{coachHistoryError}}</p>
      <p v-else-if="!coachHistory.length" class="empty">还没有 AI 建议历史。降级或校验失败的结果不会写入历史。</p>
      <ul v-else class="practice-history">
        <li v-for="h in coachHistory" :key="h.request_id"><b>{{h.kind_label||h.kind}}<template v-if="h.word"> · {{h.word}}</template></b>
          <span class="muted">{{h.source}} · 校验{{h.validation_passed?'通过':'未通过'}} · {{fmtTime(h.completed_at||h.created_at)}}</span>
          <span class="muted">{{h.content?.summary}}</span>
        </li>
      </ul>
    </section>
  </template>

  <!-- ============ 学习统计与画像 ============ -->
  <template v-if="sub==='stats'">
    <nav class="actions learner-tabs" aria-label="统计窗口">
      <button :aria-current="statsDays===7?'page':undefined" @click="setStatsDays(7)">近 7 天</button>
      <button :aria-current="statsDays===30?'page':undefined" @click="setStatsDays(30)">近 30 天</button>
      <button @click="loadStats">刷新统计</button>
    </nav>
    <p v-if="statsError" class="alert" role="alert">{{statsError}} <button @click="loadStats">重试</button></p>
    <section v-if="statsDoc" class="box">
      <p class="eyebrow">STATS · {{statsDoc.window.from_date}} ~ {{statsDoc.window.to_date}}</p>
      <h2>学习统计（{{statsDoc.window.days}} 天）</h2>
      <p class="muted">所有比例均带分子/分母、去重口径与来源；数据不足时显示「数据不足」而不是 0 或估计值。</p>
      <div class="p11-metrics">
        <article v-for="(m,key) in statsDoc.metrics" :key="key" class="p11-metric">
          <h3>{{m.label||key}} <span class="p11-tag" :class="{ghost:m.sufficient}">{{m.sufficient?'数据充分':'数据不足'}}</span></h3>
          <p class="p11-big">{{metricValue(m.value)}} <small v-if="m.unit" class="muted">{{m.unit}}</small></p>
          <p class="muted" v-if="m.numerator!==undefined||m.denominator!==undefined">分子 {{m.numerator??'—'}} / 分母 {{m.denominator??'—'}}</p>
          <p class="muted" v-if="m.note">{{m.note}}</p>
          <p class="muted">口径：{{m.definition}}</p>
          <p class="muted">去重：{{m.dedup}}</p>
          <p class="muted">来源：{{(m.sources||[]).join('、')||'—'}} · 计算时间 {{fmtTime((m.windows as any)?.computed_at || (m as any).computed_at)}}</p>
        </article>
      </div>
    </section>

    <section v-if="profileDoc" class="box">
      <p class="eyebrow">LEARNING PROFILE</p>
      <h2>学习画像（{{profileDoc.window?.days}} 天 · {{profileDoc.window?.from_date}} ~ {{profileDoc.window?.to_date}} · 计算于 {{fmtTime(profileDoc.computed_at)}}）</h2>
      <p class="muted">画像只描述记录事实与样本量；无记录时显示「数据不足」。正确率只代表练习表现，不冒充记忆概率。</p>
      <div v-for="(dim,dkey) in profileDoc.dimensions" :key="dkey" class="p11-dim">
        <h3>{{dim.label||dkey}}</h3>
        <div class="p11-metrics">
          <article v-for="m in dim.metrics" :key="m.label||metricValue(m.value)" class="p11-metric">
            <h4>{{m.label}} <span class="p11-tag" :class="{ghost:m.sufficient}">{{m.sufficient?'数据充分':'数据不足'}}</span></h4>
            <p class="p11-big">{{m.value===null||m.value===undefined?'—':metricValue(m.value)}} <small class="muted" v-if="m.unit">{{m.unit}}</small></p>
            <p class="muted">样本数 {{m.sample_count}} · 来源 {{m.source}} · 时间范围 {{m.window?.from_date}} ~ {{m.window?.to_date}} · 计算时间 {{fmtTime(m.computed_at)}}</p>
            <p class="muted">口径：{{m.definition}}</p>
            <p class="muted" v-if="m.note">{{m.note}}</p>
          </article>
        </div>
      </div>
    </section>
  </template>
</section>
</template>