<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue';
import {api,apiBlob,identity,why} from './api';
const props=defineProps<{tz?:string}>();
const tz=computed(()=>props.tz||Intl.DateTimeFormat().resolvedOptions().timeZone||'Asia/Shanghai');
const busy=ref(false),err=ref(''),ok=ref('');
const filters=ref({range:'7d',book_id:'',system_id:'',question_type:'',scenario:'',as_of:''});
const ov=ref<any>(null),loading=ref(false);
const metricLabels:Record<string,[string,string]>={valid_answers:['有效作答','次'],first_independent_accuracy:['首次独立答对率',''],hinted_accuracy:['提示后答对率',''],overall_accuracy:['总体答对率',''],wrong_remastery_rate:['错题再次掌握率',''],effective_study_minutes:['有效学习时长','分钟'],new_words_distinct:['新词去重数','个'],review_words_distinct:['复习词去重数','个'],review_completion_rate:['复习完成率',''],checkins_distinct_days:['签到天数','天']};
function filterKey(){return 'wf.p14.filters.'+(identity.value?.id||'anon')}
function saveFilters(){try{localStorage.setItem(filterKey(),JSON.stringify(filters.value))}catch{}}
function restoreFilters(){try{const s=localStorage.getItem(filterKey());if(s){const v=JSON.parse(s);if(v&&typeof v==='object')filters.value={...filters.value,...v}}}catch{}}
watch(filters,()=>{saveFilters()},{deep:true});watch(()=>identity.value?.id,()=>{restoreFilters();loadOverview()});
function params(extra:Record<string,any>={}){const p:any={...filters.value,tz:tz.value,...extra};const q=new URLSearchParams();for(const k in p){if(p[k]!==''&&p[k]!==null&&p[k]!==undefined)q.set(k,p[k])}return q.toString()}
async function run(fn:()=>Promise<void>){busy.value=true;err.value='';ok.value='';try{await fn()}catch(e){err.value=why(e)}finally{busy.value=false}}
async function loadOverview(extra:Record<string,any>={}){loading.value=true;err.value='';try{ov.value=await api<any>('/p14/stats/overview?'+params(extra));}catch(e){err.value=why(e)}finally{loading.value=false}}
async function refreshAll(){await loadOverview({nocache:'true'});await loadChallenges();await loadReports();await loadAchievements();}
function fmtRate(v:any){return v===null||v===undefined?'无数据':(Math.round(Number(v)*1000)/10)+'%'}
function metricVal(key:string){const m=ov.value?.metrics?.[key];if(!m)return '无数据';if(m.value===null||m.value===undefined)return '无数据';return key.endsWith('accuracy')||key.endsWith('rate')?fmtRate(m.value):String(m.value)}
function metricSub(key:string){const m=ov.value?.metrics?.[key];if(!m)return '';if(m.den!==null&&m.den!==undefined)return `${m.num}/${m.den}`+(m.sufficient?'':' · 样本不足');return m.sufficient?'':'暂无样本'}
/* heatmap + weak drill */
const drillWord=ref<any>(null),drillTopic=ref(''),lastDrill=ref<any>(null);
function pickHeat(h:any){drillTopic.value=h.topic;drillWord.value=(ov.value?.weak_words||[]).find((w:any)=>w.word)||null;ok.value='已从热力图“'+h.topic+'”进入薄弱词训练。';}
function pickWeak(w:any){drillWord.value=w;drillTopic.value=w.topic||'vocab';}
async function logDrill(outcome:string,hinted=false){if(!drillWord.value)return;await run(async()=>{const eid='drill-'+drillWord.value.word+'-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2,6);const r=await api<any>('/p14/events','POST',{events:[{event_id:eid,type:'answer',device_id:'web-p14',tz:tz.value,occurred_at:new Date().toISOString(),word:drillWord.value.word,topic:drillTopic.value||'vocab',outcome,hinted,independent:outcome==='correct'&&!hinted,duration_sec:12,payload:{question_id:eid,independent:outcome==='correct'&&!hinted,hint_used:hinted,drill:true}}]});lastDrill.value={word:drillWord.value.word,outcome,hinted,event_id:eid,status:r.results?.[0]?.status};ok.value='已记录薄弱词练习：'+drillWord.value.word+'（'+(hinted?'提示后答对':outcome==='correct'?'独立答对':'答错')+'），刷新不会新增事件。';await loadOverview({nocache:'true'});});}
/* reports */
const reports=ref<any[]>([]),reportPeriod=ref('weekly'),currentReport=ref<any>(null);
async function loadReports(){try{reports.value=await api<any[]>('/p14/reports');if(currentReport.value){const found=reports.value.find(r=>r.report_id===currentReport.value.report_id);if(found)currentReport.value=found;}}catch(e){err.value=why(e)}}
async function generateReport(){await run(async()=>{currentReport.value=await api<any>('/p14/reports/generate','POST',{period:reportPeriod.value,tz:tz.value,as_of:filters.value.as_of||undefined});await loadReports();ok.value='报告已生成（数值来自已验证事件；非官方分数）。';});}
async function selectReport(r:any){await run(async()=>{currentReport.value=await api<any>('/p14/reports/'+r.report_id);});}
async function recomputeReport(){if(!currentReport.value)return;await run(async()=>{currentReport.value=await api<any>(`/p14/reports/${currentReport.value.report_id}/recompute`,'POST',{});await loadReports();ok.value='报告已按当前事件重新计算。';});}
async function deleteReport(){if(!currentReport.value)return;await run(async()=>{await api<any>('/p14/reports/'+currentReport.value.report_id,'DELETE');currentReport.value=null;await loadReports();ok.value='报告已删除。';});}
async function exportReport(format:string){if(!currentReport.value)return;await run(async()=>{const r=await apiBlob(`/p14/reports/${currentReport.value.report_id}/export?format=${format}`);const url=URL.createObjectURL(r.blob);const a=document.createElement('a');a.href=url;a.download='wordflow-p14-report.'+format;document.body.appendChild(a);a.click();a.remove();URL.revokeObjectURL(url);ok.value='已导出 '+format.toUpperCase()+'（账号权限过滤）。';});}
const shareInfo=ref<any>(null);
async function shareReport(){if(!currentReport.value)return;await run(async()=>{shareInfo.value=await api<any>(`/p14/reports/${currentReport.value.report_id}/share`,'POST',{});ok.value='已生成主动分享链接（不含账号信息）。';});}
async function revokeShare(){if(!shareInfo.value)return;await run(async()=>{await api<any>('/p14/shares/'+shareInfo.value.share_token,'DELETE');shareInfo.value=null;ok.value='已撤销分享。';});}
/* challenges achievements settings */
const challenges=ref<any[]>([]),challengeDate=ref(''),achievements=ref<any[]>([]),prefs=ref<any>({});
async function loadChallenges(){try{const c=await api<any>('/p14/challenges/today?'+new URLSearchParams({tz:tz.value,...(filters.value.as_of?{as_of:filters.value.as_of}:{})}));challenges.value=c.challenges||[];challengeDate.value=c.date;}catch(e){err.value=why(e)}}
async function completeChallenge(c:any){await run(async()=>{if(c.id==='chk-daily'&&!c.condition_met){await api<any>('/p14/events','POST',{events:[{event_id:'web-checkin-'+challengeDate.value+'-'+Date.now().toString(36),type:'checkin',device_id:'web-p14',tz:tz.value,occurred_at:new Date().toISOString()}]});}const r=await api<any>(`/p14/challenges/${c.id}/complete`,'POST',{tz:tz.value,device_id:'web-p14',as_of:filters.value.as_of||undefined});ok.value=(r.already_completed?'该挑战今日已解锁一次，未重复计数。':'挑战已解锁一次。')+r.message;await loadChallenges();await loadOverview({nocache:'true'});});}
async function loadAchievements(){try{achievements.value=(await api<any>('/p14/achievements')).achievements||[]}catch(e){err.value=why(e)}}
async function evaluateAchievements(){await run(async()=>{const r=await api<any>('/p14/achievements/evaluate','POST',{});achievements.value=r.achievements;ok.value='成就已按当前未撤销事件重算；新增 '+r.newly_unlocked.length+' 项。';});}
async function loadPrefs(){try{prefs.value=await api<any>('/p14/settings')}catch{}}
async function savePrefs(){await run(async()=>{prefs.value=await api<any>('/p14/settings','PUT',{reminders_enabled:prefs.value.reminders_enabled,dnd_start:prefs.value.dnd_start,dnd_end:prefs.value.dnd_end,daily_goal_minutes:Number(prefs.value.daily_goal_minutes),daily_new_words:Number(prefs.value.daily_new_words),weekly_goal_answers:Number(prefs.value.weekly_goal_answers)});ok.value='提醒与目标偏好已保存，刷新或重新登录后保持。';});}
/* FSRS */
const fsrsCard=ref('wind-demo'),fsrsState=ref<any>(null),fsrsHistory=ref<any[]>([]),fsrsMsg=ref('');
async function loadFsrs(){try{fsrsState.value=await api<any>('/p14/fsrs/state/'+encodeURIComponent(fsrsCard.value));fsrsHistory.value=await api<any[]>('/p14/fsrs/history?card_id='+encodeURIComponent(fsrsCard.value));}catch(e){err.value=why(e)}}
async function fsrsReview(rating:number){await run(async()=>{const r=await api<any>('/p14/fsrs/review','POST',{card_id:fsrsCard.value,rating});fsrsMsg.value=`${r.phase}：稳定性 ${r.state_after.stability}，难度 ${r.state_after.difficulty}，间隔 ${r.interval_days} 天；模型 ${r.model||'p14-fsrs-variant-1'}（非官方 FSRS 权重）。`;await loadFsrs();});}
async function fsrsUndo(){await run(async()=>{await api<any>('/p14/fsrs/undo','POST',{card_id:fsrsCard.value});fsrsMsg.value='已撤销最近一次模拟复习，状态恢复。';await loadFsrs();});}
onMounted(async()=>{restoreFilters();await Promise.all([loadOverview(),loadChallenges(),loadReports(),loadAchievements(),loadPrefs(),loadFsrs()]);});
</script>
<template>
<main class="p14" data-testid="p14">
  <header class="p14head"><div><p class="eyebrow">P14 LEARNING ANALYTICS</p><h1>学习分析、记忆洞察与成就</h1><p class="muted">所有数字来自去重、排除撤销的学习事件；“实际正确率”与“预测可提取性”分开显示，无数据不填演示值。</p></div><button data-testid="p14-refresh" :disabled="busy||loading" @click="refreshAll">刷新数据</button></header>
  <p v-if="err" class="alert" role="alert" data-testid="p14-error">{{err}}</p><p v-if="ok" class="success" role="status" data-testid="p14-ok">{{ok}}</p>
  <section class="box filters" data-testid="p14-filters"><h2>时间与筛选</h2><div class="fgrid"><label>时间范围<select v-model="filters.range" data-testid="p14-range" @change="loadOverview()"><option value="today">今日</option><option value="7d">最近 7 天</option><option value="30d">最近 30 天</option><option value="week">本周</option><option value="month">本月</option></select></label><label>参考日期（可选，用于手算核对）<input type="date" v-model="filters.as_of" data-testid="p14-asof" @change="loadOverview();loadChallenges()"></label><label>词书<input v-model="filters.book_id" placeholder="如 cet4" @change="loadOverview()"></label><label>考试系统<select v-model="filters.system_id" @change="loadOverview()"><option value="">全部</option><option>CET4</option><option>CET6</option><option>KAOYAN_1</option><option>KAOYAN_2</option><option>GENERAL</option></select></label><label>题型<input v-model="filters.question_type" placeholder="如 single_choice" @change="loadOverview()"></label><label>场景<input v-model="filters.scenario" placeholder="如 library" @change="loadOverview()"></label></div><p class="muted">时区：{{tz}} · 筛选条件按账号保存在本机，切换账号自动隔离。</p></section>
  <template v-if="ov">
    <p v-if="ov.empty" class="empty-state" data-testid="p14-empty">当前范围没有有效学习事件。这里不会填充演示统计。你可以先完成一次背词评分、每日签到或场景练习，再回来查看。<button @click="filters.range='7d';loadOverview()">查看最近 7 天</button></p>
    <section class="box" data-testid="p14-summary"><div class="row between"><h2>今日学习摘要 <span class="chip">{{ov.range.from}} ~ {{ov.range.to}} · {{ov.range.timezone}}</span></h2><span class="muted">生成时间 {{ov.generated_at}} · 缓存命中={{ov.cache.hit}}</span></div>
      <div class="cards"><div class="card"><small>有效学习时长（分钟）</small><b>{{metricVal('effective_study_minutes')}}</b><span>{{metricSub('effective_study_minutes')}}</span></div><div class="card"><small>有效作答</small><b>{{metricVal('valid_answers')}}</b><span>{{metricSub('valid_answers')}}</span></div><div class="card"><small>首次独立答对率</small><b>{{metricVal('first_independent_accuracy')}}</b><span>{{metricSub('first_independent_accuracy')}}</span></div><div class="card"><small>提示后答对率</small><b>{{metricVal('hinted_accuracy')}}</b><span>{{metricSub('hinted_accuracy')}}</span></div><div class="card"><small>总体答对率</small><b>{{metricVal('overall_accuracy')}}</b><span>{{metricSub('overall_accuracy')}}</span></div><div class="card"><small>连续签到</small><b>{{ov.streak.current}} 天</b><span>最长 {{ov.streak.longest}} 天 · 今日已签={{ov.streak.today_checked}}</span></div><div class="card"><small>新词 / 复习词（去重）</small><b>{{metricVal('new_words_distinct')}} / {{metricVal('review_words_distinct')}}</b><span>事件：学习 {{ov.metrics.vocab_learn_events.value}} · 复习 {{ov.metrics.vocab_review_events.value}}</span></div><div class="card"><small>错题再次掌握率</small><b>{{metricVal('wrong_remastery_rate')}}</b><span>{{metricSub('wrong_remastery_rate')}}</span></div><div class="card"><small>复习完成率</small><b>{{metricVal('review_completion_rate')}}</b><span>{{metricSub('review_completion_rate')}}</span></div></div>
      <p class="muted">今日目标：学习 {{ov.goals.today_minutes}} / {{ov.goals.daily_goal_minutes}} 分钟，新词 {{ov.goals.today_new_words}} / {{ov.goals.daily_new_words}} 个；本周已作答 {{ov.goals.week_answers}} / {{ov.goals.weekly_goal_answers}} 次。</p>
      <p class="muted" data-testid="p14-compare">对比上一周期（{{ov.comparison.previous_range.from}}~{{ov.comparison.previous_range.to}}）：作答 {{ov.comparison.previous_answers}} → {{ov.comparison.current_answers}}；{{ov.comparison.trend_note}}。</p></section>

    <section class="box" data-testid="p14-calendar"><h2>学习日历与趋势</h2><p class="muted">{{ov.range.from}} 至 {{ov.range.to}}，单位：作答次数 / 独立答对率 / 时长（秒）。</p><div class="cal"><div v-for="d in ov.calendar" :key="d.date" class="calday" :class="{has:d.has_data,checked:d.checkin}" :title="`${d.date} 作答${d.valid_answers} 独立答对${d.independent_correct}`" :aria-label="`${d.date}：有效作答${d.valid_answers}次，独立答对${d.independent_correct}次，学习${d.duration_sec}秒`"><b>{{d.date.slice(5)}}</b><span>{{d.valid_answers}} 答</span><small>{{d.duration_sec}}s</small></div></div><p class="muted">日历格为真实事件汇总；空白格表示当日无事件（不是 0 分）。</p></section>

    <section class="box" data-testid="p14-heatmap"><h2>掌握度热力图</h2><p class="muted">点击热力格可下钻到薄弱词训练；等级基于真实作答次数与正确率（1–4），并非记忆概率。</p><p v-if="!ov.heatmap.length" class="empty">还没有可汇总的知识点/主题作答。</p><div class="heat"><button v-for="h in ov.heatmap" :key="h.topic" class="heatcell lv{{h.level}}" data-testid="p14-heatmap-cell" :aria-label="h.accessible_label" @click="pickHeat(h)"><b>{{h.topic}}</b><span>{{h.attempts}} 次 · {{fmtRate(h.accuracy)}}</span></button></div>
      <div class="drill" data-testid="p14-drill"><h3>薄弱词训练 <span v-if="drillTopic" class="chip">来源：{{drillTopic}}</span></h3><p v-if="!ov.weak_words.length" class="empty">当前范围没有答错的词。完成练习后这里只展示真实错词。</p><ul class="weaklist"><li v-for="w in ov.weak_words" :key="w.word" data-testid="p14-weak-word"><b>{{w.word}}</b> <span class="chip">错 {{w.wrong}} 次 · 正确率 {{fmtRate(w.accuracy)}}</span><button @click="pickWeak(w)">选择重练</button></li></ul>
        <div v-if="drillWord" class="drillbox"><p>当前词：<b data-testid="p14-drill-word">{{drillWord.word}}</b> — 先自己回忆词义，再如实选择：</p><div class="actions"><button class="primary" data-testid="p14-drill-ok" :disabled="busy" @click="logDrill('correct',false)">我独立答对了</button><button :disabled="busy" @click="logDrill('correct',true)">看提示后答对</button><button data-testid="p14-drill-wrong" :disabled="busy" @click="logDrill('wrong',false)">我答错了</button></div><p v-if="lastDrill" class="muted" data-testid="p14-drill-last">最近记录：{{lastDrill.word}} · {{lastDrill.outcome}}{{lastDrill.hinted?'（提示后）':''}} · {{lastDrill.status}}</p></div></div></section>

    <div class="grid2">
      <section class="box" data-testid="p14-scene"><h2>场景两阶段表现</h2><p>阶段 1 独立答对率：{{fmtRate(ov.metrics.scene_phase_accuracy.phase_1.independent_rate)}}（{{ov.metrics.scene_phase_accuracy.phase_1.independent_correct}}/{{ov.metrics.scene_phase_accuracy.phase_1.attempts}}）<br>阶段 2 独立答对率：{{fmtRate(ov.metrics.scene_phase_accuracy.phase_2.independent_rate)}}（{{ov.metrics.scene_phase_accuracy.phase_2.independent_correct}}/{{ov.metrics.scene_phase_accuracy.phase_2.attempts}}）</p><p v-if="!ov.scene_performance.length" class="empty">暂无场景作答事件。</p><ul v-else><li v-for="s in ov.scene_performance" :key="s.scenario">{{s.scenario}}：{{s.attempts}} 次，独立答对率 {{fmtRate(s.independent_rate)}}（P1 {{s.phase_1}} / P2 {{s.phase_2}}）</li></ul></section>
      <section class="box" data-testid="p14-breakdown"><h2>阅读与考试分项</h2><p v-if="!ov.exam_reading_breakdown.length" class="empty">暂无阅读/考试作答事件。</p><ul v-else><li v-for="(b,i) in ov.exam_reading_breakdown" :key="i">{{b.event_type}} · {{b.system_id}} · {{b.question_type}}：{{b.attempts}} 次，正确率 {{fmtRate(b.accuracy)}}</li></ul></section>
      <section class="box" data-testid="p14-due"><h2>复习到期预测</h2><p class="muted">{{ov.due_forecast.note || ov.due_forecast.reason}}</p><p v-if="ov.due_forecast.sufficient">当前积压：{{ov.due_forecast.backlog}} 张；已调度卡片 {{ov.due_forecast.scheduled_cards}} 张。<span v-for="w in ov.due_forecast.windows" :key="w.window" class="chip">{{w.window}} 到期 {{w.due}}</span></p><p class="muted">模型 {{ov.due_forecast.model}}；{{ov.due_forecast.assumptions}}</p><ul v-if="ov.due_forecast.retrievability_examples?.length"><li v-for="e in ov.due_forecast.retrievability_examples" :key="e.card">{{e.card}}：可提取性 {{e.retrievability===null?'无法预测':e.retrievability}}（模型 {{e.model}}）</li></ul></section>
      <section class="box" data-testid="p14-fsrs"><h2>FSRS 边界与模拟</h2><p class="muted">{{ov.fsrs_model.note}}</p><label>模拟卡 ID<input v-model="fsrsCard" @change="loadFsrs"></label><div class="actions"><button :disabled="busy" @click="fsrsReview(1)">Again(1) 遗忘</button><button :disabled="busy" @click="fsrsReview(2)">Hard(2)</button><button :disabled="busy" @click="fsrsReview(3)">Good(3)</button><button :disabled="busy" @click="fsrsReview(4)">Easy(4)</button><button :disabled="busy" @click="fsrsUndo">撤销上次</button></div><p data-testid="p14-fsrs-state">当前状态：{{fsrsState?.state?JSON.stringify(fsrsState.state):'新卡/暂无状态'}}</p><p>可提取性预测：{{fsrsState?.prediction?.retrievability===null||fsrsState?.prediction?.retrievability===undefined?'无法预测（需要有效稳定度）':fsrsState.prediction.retrievability}} <span class="chip">{{fsrsState?.prediction?.model}}</span></p><p v-if="fsrsMsg" class="lookup">{{fsrsMsg}}</p><p class="muted">模拟仅写入 p14_data/fsrs.json，不影响真实复习数据；历史记录 {{fsrsHistory.length}} 条。</p></section>
    </div>

    <section class="box" data-testid="p14-reports"><h2>学习报告（日报 / 周报 / 月报）</h2><div class="actions"><select v-model="reportPeriod"><option value="daily">日报</option><option value="weekly">周报</option><option value="monthly">月报</option></select><button class="primary" data-testid="p14-gen-report" :disabled="busy" @click="generateReport">生成报告</button></div>
      <ul class="replist"><li v-for="r in reports" :key="r.report_id" data-testid="p14-report-item"><b>{{r.title}}</b> <span class="chip">{{r.range.from}}~{{r.range.to}} · {{r.generated_at}}</span><button @click="selectReport(r)">查看</button></li></ul>
      <div v-if="currentReport" class="report" data-testid="p14-report-view"><h3>{{currentReport.title}} <span class="chip">口径 {{currentReport.definitions_version}}</span></h3><p class="muted">{{currentReport.range.from}} 至 {{currentReport.range.to}}（{{currentReport.timezone}}） · 生成于 {{currentReport.generated_at}} · 样本：有效作答 {{currentReport.summary.valid_answers}}</p><p data-testid="p14-report-narrative">{{currentReport.narrative}}</p><p class="muted">{{currentReport.sample_note}} <span v-if="currentReport.ai_warning">{{currentReport.ai_warning}}</span></p>
        <div class="actions"><button :disabled="busy" @click="recomputeReport">重新计算</button><button data-testid="p14-export-csv" :disabled="busy" @click="exportReport('csv')">导出 CSV</button><button data-testid="p14-export-pdf" :disabled="busy" @click="exportReport('pdf')">导出 PDF</button><button data-testid="p14-share" :disabled="busy" @click="shareReport">主动分享</button><button :disabled="busy" @click="deleteReport">删除报告</button></div><p v-if="shareInfo" class="lookup">分享链接：{{shareInfo.url}}（不含账号信息）<button :disabled="busy" @click="revokeShare">撤销分享</button></p></div></section>

    <div class="grid2">
      <section class="box" data-testid="p14-challenges"><h2>每日挑战 <span class="chip">{{challengeDate}} · {{tz}}</span></h2><p class="muted">按自己的节奏完成即可，不要求超量学习；休息日可跳过。</p><div v-for="c in challenges" :key="c.id" class="challenge" data-testid="p14-challenge"><b>{{c.title}}</b> <span class="chip">{{c.progress}}/{{c.target}} {{c.unit}} · {{c.completed?'已完成':'未完成'}}</span><p class="muted">{{c.rule}}</p><button :disabled="busy||c.completed" @click="completeChallenge(c)">{{c.completed?'今日已解锁一次':'完成并解锁'}}</button></div><p class="muted">{{challenges[0]?.message}}</p></section>
      <section class="box" data-testid="p14-achievements"><h2>成就 <button :disabled="busy" @click="evaluateAchievements">重新核验</button></h2><ul><li v-for="a in achievements" :key="a.code"><b>{{a.title}}</b> <span class="chip">{{a.unlocked?'已解锁':'未解锁'}}</span><p class="muted">{{a.rule}} {{a.unlocked?('· '+a.unlocked_at):''}}</p></li></ul></section>
    </div>
    <section class="box" data-testid="p14-prefs"><h2>提醒与目标偏好</h2><div class="fgrid"><label class="inline"><input type="checkbox" v-model="prefs.reminders_enabled" data-testid="p14-reminders"> 开启学习提醒（可随时关闭）</label><label>免打扰开始<input type="time" v-model="prefs.dnd_start"></label><label>免打扰结束<input type="time" v-model="prefs.dnd_end"></label><label>每日学习目标（分钟）<input type="number" min="1" max="600" v-model.number="prefs.daily_goal_minutes"></label><label>每日新词目标<input type="number" min="0" max="500" v-model.number="prefs.daily_new_words"></label><label>每周作答题数目标<input type="number" min="1" max="2000" v-model.number="prefs.weekly_goal_answers"></label></div><button class="primary" data-testid="p14-save-prefs" :disabled="busy" @click="savePrefs">保存偏好</button></section>
  </template>
  <p v-else-if="loading" role="status">正在加载学习分析…</p>
</main>
</template>
<style scoped>
.p14{padding:0;max-width:none;margin:0;color:var(--wf-ink);font-family:var(--wf-font)}
.p14head{display:flex;justify-content:flex-end;gap:12px;align-items:flex-start}
.p14 .eyebrow{font-size:11px;letter-spacing:.12em;color:var(--wf-primary);margin:0 0 4px;font-weight:650;text-transform:uppercase}
.p14 .muted{color:var(--wf-muted);font-size:13px}
.box{background:var(--wf-card);border:1px solid var(--wf-line);border-radius:var(--wf-r-lg);padding:20px;margin:12px 0;box-shadow:var(--wf-shadow-1);min-width:0}
.box h2{margin:0 0 10px;font-size:18px}
.row{display:flex;gap:10px;align-items:center;flex-wrap:wrap}
.between{justify-content:space-between}
.chip{display:inline-block;font-size:12px;font-weight:600;padding:3px 10px;border-radius:var(--wf-r-pill);background:var(--wf-primary-soft);color:var(--wf-primary-strong);margin:0 4px}
.alert{background:var(--wf-danger-soft);color:#8c3a26;border:1px solid #f0d3c8;padding:10px 12px;border-radius:var(--wf-r-sm)}
.success{background:var(--wf-primary-soft);color:var(--wf-primary-strong);border:1px solid #cfe3d1;padding:10px 12px;border-radius:var(--wf-r-sm)}
.empty{color:var(--wf-muted);font-style:normal}
.empty-state{background:var(--wf-primary-tint);border:1px dashed var(--wf-line-strong);padding:16px;border-radius:var(--wf-r-md);color:var(--wf-ink-soft)}
.fgrid{display:grid;grid-template-columns:repeat(auto-fit,minmax(190px,1fr));gap:10px}
.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px}
.card{background:var(--wf-card-soft);border:1px solid var(--wf-line);border-radius:var(--wf-r-md);padding:12px 14px;display:flex;flex-direction:column;gap:4px;min-width:0}
.card b{font-size:22px;color:var(--wf-ink);font-variant-numeric:tabular-nums}
.card small,.card span{font-size:12px;color:var(--wf-muted)}
.cal{display:grid;grid-template-columns:repeat(auto-fill,minmax(64px,1fr));gap:6px}
.calday{background:var(--wf-card-soft);border:1px solid var(--wf-line);border-radius:10px;padding:6px;display:flex;flex-direction:column;font-size:11px;min-height:52px;color:var(--wf-ink-soft)}
.calday.has{background:var(--wf-primary-soft);border-color:#cfe3d1}
.calday.checked{outline:2px solid var(--wf-primary);outline-offset:-2px}
.heat{display:flex;flex-wrap:wrap;gap:8px}
.heatcell{border:0;border-radius:12px;padding:10px 12px;display:flex;flex-direction:column;align-items:flex-start;cursor:pointer;min-width:120px;min-height:44px;color:#20372a;font:inherit;text-align:left}
.heatcell:hover:not(:disabled){filter:brightness(.97)}
.heatcell:focus-visible{outline:3px solid rgba(80,125,97,.35);outline-offset:2px}
.lv0{background:#EEF3EC}
.lv1{background:#F7E3DA}
.lv2{background:#FBEDD9}
.lv3{background:#DCEBDD}
.lv4{background:#BFDCC7}
.drill{margin-top:14px;background:var(--wf-card);border:1px solid var(--wf-line);border-radius:var(--wf-r-md);padding:16px}
.weaklist{display:flex;flex-wrap:wrap;gap:8px;list-style:none;padding:0;margin:8px 0}
.weaklist li{background:var(--wf-primary-soft);color:var(--wf-primary-strong);border-radius:var(--wf-r-pill);padding:6px 12px;font-size:13px}
.drillbox{background:var(--wf-primary-tint);border:1px solid var(--wf-line);border-left:4px solid var(--wf-primary);padding:12px 14px;border-radius:var(--wf-r-md);margin-top:10px}
.grid2{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:14px}
.grid2>*{min-width:0}
.actions{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin:10px 0}
button{cursor:pointer;padding:10px 16px;border:1px solid var(--wf-line-strong);border-radius:var(--wf-r-sm);background:#fff;color:var(--wf-ink);min-height:44px;font:inherit;font-weight:500;transition:background var(--wf-dur-fast) var(--wf-ease),border-color var(--wf-dur-fast) var(--wf-ease),transform var(--wf-dur-fast) var(--wf-ease)}
button:hover:not(:disabled){background:var(--wf-primary-tint);border-color:var(--wf-primary)}
button:active:not(:disabled){transform:scale(.98)}
button:focus-visible{outline:3px solid rgba(80,125,97,.35);outline-offset:2px}
button:disabled{opacity:.5;cursor:not-allowed}
.primary{background:var(--wf-primary);color:#fff;border-color:var(--wf-primary)}
.primary:hover:not(:disabled){background:var(--wf-primary-strong);border-color:var(--wf-primary-strong);color:#fff}
.replist{list-style:none;padding:0;margin:0}
.replist li{padding:10px 0;border-bottom:1px solid var(--wf-line)}
.replist li:last-child{border-bottom:0}
.report,.lookup,.challenge{background:var(--wf-card-soft);border:1px solid var(--wf-line);border-radius:var(--wf-r-md);padding:12px 14px;margin-top:10px;overflow-wrap:anywhere}
.challenge{margin-bottom:10px}
label{display:block;margin:8px 0 6px;font-size:13px;font-weight:600;color:var(--wf-ink-soft)}
input,select,textarea{width:100%;box-sizing:border-box;padding:10px 12px;border:1px solid var(--wf-line-strong);border-radius:14px;font:inherit;font-size:15px;color:var(--wf-ink);background:#fff;min-height:44px}
input:focus,select:focus,textarea:focus{outline:none;border-color:var(--wf-primary);box-shadow:0 0 0 3px rgba(80,125,97,.16)}
.inline{display:inline-flex;align-items:center;gap:8px;margin:6px 10px 6px 0;font-weight:500}
.inline input{width:auto;min-height:0;accent-color:var(--wf-primary)}
@media(max-width:600px){.p14{padding:0}.p14head{flex-direction:column;align-items:stretch}.grid2{grid-template-columns:1fr}.cards{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media (prefers-reduced-motion:reduce){button,.heatcell{transition-duration:.01ms;animation-duration:.01ms}button:active:not(:disabled){transform:none}}
</style>
