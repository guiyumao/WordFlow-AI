<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue';
import {api,apiForm,apiSend,why} from './api';
const props=defineProps<{tz?:string}>();const tz=computed(()=>props.tz||'Asia/Shanghai');
const tab=ref<'exam'|'reading'|'wrong'|'writing'|'speaking'|'ai'>('exam');const busy=ref(false),err=ref(''),ok=ref('');
const papers=ref<any[]>([]),attempts=ref<any[]>([]),active=ref<any>(null),activePaper=ref<any>(null);
const deviceId=(()=>{const k='wf.p13.device';let v=localStorage.getItem(k);if(!v){v='web-' + (crypto.randomUUID?crypto.randomUUID():Date.now().toString(36));localStorage.setItem(k,v)}return v})();
function dfid(x:any){return x?.device_id||deviceId}
async function run(fn:()=>Promise<void>){busy.value=true;err.value='';ok.value='';try{await fn()}catch(e){err.value=why(e)}finally{busy.value=false}}
async function load(){await run(async()=>{const c=await api<any>('/p13/catalog');papers.value=c.papers||[];attempts.value=await api<any[]>('/p13/attempts');})}
onMounted(load);
/* ---------- exam ---------- */
const selected=ref<Record<string,any>>({});const marked=ref<string[]>([]);const cur=ref(0);const confirmSubmit=ref(false);const elapsed=ref(0);
function answerOf(qid:string){return selected.value[qid]}
function setAnswer(qid:string,v:any){selected.value={...selected.value,[qid]:v}}
function toggleMulti(qid:string,key:string,on:boolean){const a:any[]=Array.isArray(selected.value[qid])?[...selected.value[qid]]:[];const i=a.indexOf(key);if(on&&i<0)a.push(key);if(!on&&i>=0)a.splice(i,1);setAnswer(qid,a.sort())}
async function startAttempt(p:any,mode='full',extra:any={}){await run(async()=>{
 const a=await api<any>('/p13/attempts','POST',{paper_id:p.id,mode,device_id:deviceId,...extra});active.value=a;activePaper.value=p;selected.value={...a.answers};marked.value=[...a.marked];cur.value=a.current_idx||0;elapsed.value=a.elapsed_sec||0;confirmSubmit.value=false;attempts.value=await api<any[]>('/p13/attempts');});
}
async function resume(a:any){await run(async()=>{let v=await api<any>(`/p13/attempts/${a.attempt_id}?device_id=${encodeURIComponent(deviceId)}`);if(v.takeover_required){v=await api<any>(`/p13/attempts/${a.attempt_id}/takeover`,'POST',{device_id:deviceId})}active.value=v;selected.value={...v.answers};marked.value=[...v.marked];cur.value=v.current_idx||0;elapsed.value=v.elapsed_sec||0;confirmSubmit.value=false;});}
async function save(manual=false){if(!active.value||active.value.status==='submitted')return;await run(async()=>{const r=await api<any>(`/p13/attempts/${active.value.attempt_id}`,'PATCH',{device_id:deviceId,base_revision:active.value.revision,answers:selected.value,marked:marked.value,current_idx:cur.value,elapsed_sec:elapsed.value});active.value={...active.value,revision:r.revision,...(r.attempt||{})};if(manual)ok.value='草稿已自动保存（修订 '+r.revision+'）。'});}
async function submitAttempt(){if(!active.value)return;await run(async()=>{const r=await api<any>(`/p13/attempts/${active.value.attempt_id}/submit`,'POST',{device_id:deviceId,answers:selected.value,elapsed_sec:elapsed.value});active.value={...active.value,...r,status:'submitted',submitted:true};confirmSubmit.value=false;attempts.value=await api<any[]>('/p13/attempts');ok.value='已交卷，评分已保存。';});}
function isMarked(id:string){return marked.value.includes(id)}
function toggleMark(id:string){const i=marked.value.indexOf(id);if(i>=0)marked.value.splice(i,1);else marked.value.push(id)}
const activeQ=computed(()=>active.value?.questions?.[cur.value]);
const resultQs=computed(()=>active.value?.result?.questions||[]);
/* ---------- reading ---------- */
const reading=ref<any>(null),lookup=ref<any>(null),favorites=ref<any[]>([]),annotations=ref<any>(null),note=ref(''),quote=ref(''),annParagraph=ref(0);
async function openReading(p:any){await run(async()=>{reading.value=await api<any>(`/p13/reading/${p.id}`);annotations.value=await api<any>(`/p13/reading/${p.id}/annotations`);favorites.value=await api<any[]>('/p13/vocab/favorites');lookup.value=null;});}
async function wordClick(w:string,pIdx:number){const clean=w.replace(/[^A-Za-z'-]/g,'');if(!clean)return;await run(async()=>{lookup.value=await api<any>(`/p13/vocab/lookup?word=${encodeURIComponent(clean)}`);annParagraph.value=pIdx;});}
async function favorite(){if(!lookup.value)return;await run(async()=>{await api<any>('/p13/vocab/favorite','POST',{word:lookup.value.word,paper_id:reading.value.paper_id,paper_version:reading.value.paper_version,paragraph:annParagraph.value,sentence:reading.value.sections[0]?.passage?.paragraphs?.[annParagraph.value]||''});favorites.value=await api<any[]>('/p13/vocab/favorites');ok.value='已收藏单词。';});}
async function addReview(w:string){await run(async()=>{const r=await api<any>(`/p13/vocab/favorite/${encodeURIComponent(w)}/review`,'POST',{});favorites.value=await api<any[]>('/p13/vocab/favorites');ok.value=r.note||'已加入复习标记。';});}
async function saveAnnotation(){if(!reading.value)return;await run(async()=>{await api<any>(`/p13/reading/${reading.value.paper_id}/annotations`,'POST',{paper_version:reading.value.paper_version,paragraph:annParagraph.value,quote:quote.value,note:note.value});annotations.value=await api<any>(`/p13/reading/${reading.value.paper_id}/annotations`);ok.value='批注已保存到当前材料版本。';note.value='';});}
const paraWords=(p:string)=>p.split(/(\s+)/).filter(x=>x.trim());
/* ---------- wrongbook ---------- */
const wrong=ref<any[]>([]),tags=ref<Record<string,string>>({});
async function loadWrong(){await run(async()=>{wrong.value=await api<any[]>('/p13/wrongbook');});}
async function patchWrong(w:any,body:any){await run(async()=>{await api<any>(`/p13/wrongbook/${w.key}`,'PATCH',body);wrong.value=await api<any[]>('/p13/wrongbook');});}
async function practiceWrong(w:any){await run(async()=>{const a=await api<any>('/p13/attempts','POST',{paper_id:w.paper_id,mode:'wrong',question_ids:[w.question_id],device_id:deviceId,tz:tz.value});tab.value='exam';active.value=a;const p=papers.value.find(x=>x.id===w.paper_id)||{id:w.paper_id,title:w.paper_title};activePaper.value=p;selected.value={};marked.value=[];cur.value=0;elapsed.value=0;confirmSubmit.value=false;});}
/* ---------- writing ---------- */
const prompts=ref<any[]>([]),prompt=ref<any>(null),draft=ref<any>(null),draftText=ref(''),feedback=ref<any>(null),lastSubmission=ref<any>(null),compare=ref<any>(null),writingMsg=ref('');
const wordCount=computed(()=>draftText.value.trim()?draftText.value.trim().split(/\s+/).length:0);
async function loadWriting(){await run(async()=>{prompts.value=await api<any[]>('/p13/writing/prompts');if(!prompt.value&&prompts.value[0])await selectPrompt(prompts.value[0]);});}
async function selectPrompt(p:any){prompt.value=p;await run(async()=>{draft.value=await api<any>(`/p13/writing/drafts/${p.id}`);draftText.value=draft.value.content;feedback.value=draft.value.latest_feedback||null;});}
async function saveDraft(silent=false){if(!prompt.value||!draft.value)return;await run(async()=>{draft.value=await api<any>(`/p13/writing/drafts/${prompt.value.id}`,'PUT',{content:draftText.value,base_revision:draft.value.revision,device_id:deviceId});if(!silent)ok.value='草稿已保存（修订 '+draft.value.revision+'）。';});}
async function submitWriting(){if(!prompt.value)return;await run(async()=>{const s=await api<any>('/p13/writing/submissions','POST',{prompt_id:prompt.value.id,content:draftText.value,device_id:deviceId});lastSubmission.value=s;feedback.value=s.feedbacks?.[s.feedbacks.length-1]||null;writingMsg.value=s.feedback_status==='failed'?('批改失败但原稿已保留：'+(s.feedback_error||'')):'已提交，原稿永久保留。';ok.value=writingMsg.value;});}
async function regenerate(){if(!lastSubmission.value)return;await run(async()=>{const r=await api<any>(`/p13/writing/submissions/${lastSubmission.value.submission_id}/feedback`,'POST',{});lastSubmission.value=r.submission;feedback.value=r.generated_feedback;ok.value='已重新生成练习反馈，旧反馈保留。';});}
async function setSuggestion(s:any,action:string){if(!lastSubmission.value||!feedback.value)return;await run(async()=>{const fb=await api<any>(`/p13/writing/submissions/${lastSubmission.value.submission_id}/feedbacks/${feedback.value.feedback_id}/suggestions/${s.suggestion_id}`,'PATCH',{action});feedback.value=fb.feedbacks?.find((f:any)=>f.feedback_id===feedback.value.feedback_id)||fb;ok.value='建议状态已更新为 '+action+'，原稿保持不变。';});}
async function compareSubmissions(){if(!lastSubmission.value)return;const prev=lastSubmission.value.parent_submission_id||lastSubmission.value.submission_id;await run(async()=>{try{compare.value=await api<any>(`/p13/writing/compare?from=${prev}&to=${lastSubmission.value.submission_id}`)}catch(e){compare.value={note:why(e)}}});}
/* ---------- speaking ---------- */
const scenarios=ref<any[]>([]),scenario=ref<any>(null),session=ref<any>(null),turnText=ref(''),micMsg=ref(''),recording=ref<any>(null),mediaRec=ref<any>(null),chunks=ref<any[]>([]),recordingRef=ref('');
async function loadSpeaking(){await run(async()=>{scenarios.value=await api<any[]>('/p13/speaking/scenarios');if(!scenario.value&&scenarios.value[0])scenario.value=scenarios.value[0];});}
async function startSpeaking(mode:string,permissionDenied=false){if(!scenario.value)return;await run(async()=>{session.value=await api<any>('/p13/speaking/sessions','POST',{scenario_id:scenario.value.id,mode,permission_denied:permissionDenied});ok.value='已开始'+mode+'会话。';});}
async function tryMic(){micMsg.value='';try{if(!navigator.mediaDevices?.getUserMedia||typeof MediaRecorder==='undefined')throw new Error('当前浏览器不支持麦克风录音');const stream=await navigator.mediaDevices.getUserMedia({audio:true});chunks.value=[];const mr=new MediaRecorder(stream);mediaRec.value=mr;mr.ondataavailable=(e:any)=>{if(e.data&&e.data.size)chunks.value.push(e.data)};mr.onstop=async()=>{stream.getTracks().forEach(t=>t.stop());mediaRec.value=null;const blob=new Blob(chunks.value,{type:mr.mimeType||'audio/webm'});const id='rec-'+Date.now().toString(36);const r=await api<any>('/p13/speaking/recordings','POST',{recording_id:id,mime:blob.type,size:blob.size,duration_ms:1500});recording.value=r;recordingRef.value=id;micMsg.value='本地录音已停止；仅登记元数据，音频不上传服务器（server_audio_bytes='+r.server_audio_bytes+'）。';};mr.start();micMsg.value='正在录音（仅本地处理，不上传音频）…再次点击停止。'}catch(e:any){micMsg.value='无法使用麦克风：'+(e?.message||e)+'。可继续文字训练。';if(session.value)await startSpeaking('text',true);}}
function stopMic(){try{mediaRec.value?.stop()}catch{}}
async function deleteRecording(){if(!recordingRef.value)return;await run(async()=>{const r=await api<any>(`/p13/speaking/recordings/${recordingRef.value}`,'DELETE');recording.value=null;recordingRef.value='';micMsg.value='录音元数据已删除：'+r.recording_id;ok.value='已删除录音记录。';});}
async function sendTurn(){if(!session.value||!turnText.value.trim())return;const txt=turnText.value;await run(async()=>{session.value=await api<any>(`/p13/speaking/sessions/${session.value.session_id}/turns`,'POST',{text:txt,transcript_source:'text_fallback',recording_ref:recordingRef.value||undefined});turnText.value='';});}
/* ---------- AI ---------- */
const aiWord=ref('wind'),aiPassage=ref('Wind power is a renewable source of energy. It can reduce carbon emissions in cities.'),aiCand=ref<any>(null);
async function genAi(){await run(async()=>{aiCand.value=await api<any>('/p13/ai/generate-question','POST',{target_word:aiWord.value,passage:aiPassage.value});ok.value='AI 候选题已生成，仅进入候选区，不自动发布。';});}
watch(tab,val=>{err.value='';ok.value='';if(val==='wrong')loadWrong();if(val==='writing'&&!prompts.value.length)loadWriting();if(val==='speaking'&&!scenarios.value.length)loadSpeaking();});
</script>
<template>
<main class="p13" data-testid="p13">
  <header class="p13head"><div><p class="eyebrow">P13 EXAM · READING · WRITING · SPEAKING</p><h1>考试与技能训练</h1><p class="muted">题目来源可查、评分可复算、断线可恢复；AI 建议仅作练习反馈，不冒充官方分数。</p></div><button :disabled="busy" @click="load">刷新</button></header>
  <nav class="tabs" aria-label="P13 功能"><button data-testid="p13-tab-exam" :aria-current="tab==='exam'?'page':undefined" @click="tab='exam'">考试训练</button><button data-testid="p13-tab-reading" :aria-current="tab==='reading'?'page':undefined" @click="tab='reading'">阅读训练</button><button data-testid="p13-tab-wrong" :aria-current="tab==='wrong'?'page':undefined" @click="tab='wrong';loadWrong()">错题本</button><button data-testid="p13-tab-writing" :aria-current="tab==='writing'?'page':undefined" @click="tab='writing'">写作训练</button><button data-testid="p13-tab-speaking" :aria-current="tab==='speaking'?'page':undefined" @click="tab='speaking'">口语训练</button><button data-testid="p13-tab-ai" :aria-current="tab==='ai'?'page':undefined" @click="tab='ai'">AI 候选题</button></nav>
  <p v-if="err" class="alert" role="alert" data-testid="p13-error">{{err}}</p><p v-if="ok" class="success" role="status" data-testid="p13-ok">{{ok}}</p>
  <!-- EXAM -->
  <section v-if="tab==='exam'" data-testid="p13-exam">
    <div v-if="!active" class="grid">
      <article class="box"><h2>题库</h2><p v-if="busy">加载中…</p><p v-else-if="!papers.length" class="empty">暂无可用试卷。你可以在管理端导入原创试题。</p>
        <ul class="paperlist"><li v-for="p in papers" :key="p.id" data-testid="p13-paper"><b>{{p.title}}</b> <span class="chip">{{p.system_id}} · {{p.source_type}} · v{{p.published_version||p.current_version}}</span><p class="muted">{{p.total_questions}} 题 / {{p.total_score}} 分；授权：{{p.license_status}}</p>
          <div class="actions"><button :disabled="busy" @click="startAttempt(p,'full')">开始整卷</button><button :disabled="busy" @click="startAttempt(p,'random')">随机顺序</button><button v-if="p.has_reading" :disabled="busy" @click="tab='reading';openReading(p)">阅读训练</button></div></li></ul></article>
      <article class="box"><h2>未完成与历史作答</h2><p v-if="!attempts.length" class="empty">还没有作答记录。</p><ul class="paperlist"><li v-for="a in attempts" :key="a.attempt_id"><b>{{a.paper_title}}</b> <span class="chip">{{a.status}} · v{{a.paper_version}}</span> <span v-if="a.score!==null">得分 {{a.score}}</span> <span>已答 {{a.answered_count}}/{{a.total_questions}}</span><div class="actions"><button v-if="a.status==='in_progress'" :disabled="busy" @click="resume(a)">继续/接管作答</button></div></li></ul></article>
    </div>
    <div v-else class="box" data-testid="p13-attempt">
      <div class="row between"><div><h2>{{active.paper_title}} <span class="chip">v{{active.paper_version}} · {{active.mode}} · 页面设备 {{deviceId}}</span></h2><p class="muted">已答 {{Object.values(selected).filter((v:any)=>v!==''&&v!==null&&v!==undefined&&(!Array.isArray(v)||v.length)).length}}/{{active.questions.length}} · 服务器修订 {{active.revision}} · 状态 {{active.status}} · 当前设备 {{active.device_owner}}</p></div><button @click="active=null">返回列表</button></div>
      <template v-if="active.status!=='submitted'">
        <nav class="qnav"><button v-for="(q,i) in active.questions" :key="q.id" :class="{current:i===cur,marked:isMarked(q.id),answered:!!selected[q.id]}" @click="cur=i;save()">{{i+1}}</button></nav>
        <div v-if="active.questions[cur]?.section_type==='READING'&&activePaper?.content?.sections" class="passage"><template v-for="s in activePaper.content.sections" :key="s.id"><p v-for="(para,pi) in (s.passage?.paragraphs||[])" :key="pi">{{para}}</p></template></div>
        <div v-if="activeQ" class="question" data-testid="p13-question"><p class="eyebrow">{{activeQ.type}} · {{activeQ.knowledge_point||'综合'}} · {{activeQ.score}} 分</p><h3>{{activeQ.stem}}</h3>
          <template v-if="activeQ.type==='single_choice'"><label v-for="o in activeQ.options" :key="o.key" class="opt"><input type="radio" :name="activeQ.id" :checked="answerOf(activeQ.id)===o.key" @change="setAnswer(activeQ.id,o.key)"> {{o.key}}. {{o.text}}</label></template>
          <template v-else-if="activeQ.type==='multi_choice'"><label v-for="o in activeQ.options" :key="o.key" class="opt"><input type="checkbox" :checked="(answerOf(activeQ.id)||[]).includes(o.key)" @change="toggleMulti(activeQ.id,o.key,($event.target as HTMLInputElement).checked)"> {{o.key}}. {{o.text}}</label></template>
          <template v-else-if="activeQ.type==='fill_blank'"><input class="fill" :value="answerOf(activeQ.id)||''" placeholder="多个空用 | 分隔" @input="setAnswer(activeQ.id,($event.target as HTMLInputElement).value)"></template>
          <template v-else><textarea :value="answerOf(activeQ.id)||''" rows="4" placeholder="输入答案（短答/主观题不自动判分）" @input="setAnswer(activeQ.id,($event.target as HTMLTextAreaElement).value)"/></template>
          <div class="actions"><button @click="toggleMark(activeQ.id)">{{isMarked(activeQ.id)?'取消标记':'标记本题'}}</button><button :disabled="cur===0" @click="save();cur--">上一题</button><button :disabled="cur>=active.questions.length-1" @click="save();cur++">下一题</button><button :disabled="busy" @click="save(true)">保存进度</button><button class="primary" data-testid="p13-submit" :disabled="busy" @click="save().then(()=>confirmSubmit=true)">交卷</button></div>
          <div v-if="confirmSubmit" class="confirm"><p>确认交卷？交卷后重复提交不会生成第二份成绩。</p><button class="primary" data-testid="p13-confirm-submit" :disabled="busy" @click="submitAttempt">确认交卷</button><button @click="confirmSubmit=false">继续检查</button></div>
        </div>
      </template>
      <template v-else><div class="result" data-testid="p13-result"><h2>成绩：{{active.result?.score}} / {{active.result?.auto_max_score}} <span class="chip">口径 {{active.result?.scoring_version}}</span></h2><p class="muted">正确 {{active.result?.correct_count}} · 部分得分 {{active.result?.partial_count}} · 错误 {{active.result?.wrong_count}} · 未答 {{active.result?.unanswered_count}} · 待审核 {{active.result?.pending_review_count}} · 主观不评分 {{active.result?.subjective_ungraded_count}} <span v-if="active.result?.timed_out"> · 已超时提交</span></p>
        <ol class="review"><li v-for="r in resultQs" :key="r.question_id"><b>{{r.stem}}</b> <span class="chip">{{r.status}} +{{r.awarded}}</span><p>你的答案：{{Array.isArray(r.user_answer)?r.user_answer.join(' / '):(r.user_answer||'未答')}}　正确答案：{{Array.isArray(r.correct_answer)?r.correct_answer.join(' / '):(r.correct_answer||'待审核')}}</p><p class="muted">{{r.explanation||'暂无已核实解析'}} <span v-if="r.evidence_status!=='verified'">（证据状态：{{r.evidence_status}}）</span></p></li></ol><button @click="active=null">返回试卷列表</button></div></template>
    </div>
  </section>
  <!-- READING -->
  <section v-if="tab==='reading'" class="box" data-testid="p13-reading">
    <div v-if="!reading"><h2>选择阅读材料</h2><p v-if="!papers.length" class="empty">暂无已发布材料。</p><ul class="paperlist"><li v-for="p in papers" :key="p.id"><b>{{p.title}}</b> <span class="chip">{{p.system_id}}</span><button :disabled="busy" @click="openReading(p)">打开阅读</button></li></ul></div>
    <template v-else><div class="row between"><div><h2>{{reading.title}} <span class="chip">v{{reading.paper_version}}</span></h2><p class="muted">点按单词可查词、收藏并加入复习；答题前原文不包含答案/解析。</p></div><div class="actions"><button :disabled="busy" @click="startAttempt(papers.find(x=>x.id===reading.paper_id)||{id:reading.paper_id,title:reading.title},'reading')">开始阅读练习</button><button @click="reading=null">更换材料</button></div></div>
      <p v-if="!reading.sections[0]?.passage" class="empty">该材料没有原文段落。</p>
      <div v-else class="passage"><p v-for="(para,pi) in reading.sections[0].passage.paragraphs" :key="pi"><template v-for="(w,wi) in paraWords(para)" :key="wi"><span v-if="w.trim()" class="word" role="button" tabindex="0" @click="wordClick(w,pi)" @keyup.enter="wordClick(w,pi)">{{w}}</span><span v-else>{{w}}</span></template></p></div>
      <div v-if="lookup" class="lookup" data-testid="p13-lookup"><b>{{lookup.word}}</b>：{{lookup.translation}} <span class="chip">离线词典 · 无外部调用</span><div class="actions"><button :disabled="busy" @click="favorite">收藏到生词本</button></div></div>
      <div class="two"><div><h3>生词与复习</h3><p v-if="!favorites.length" class="empty">还没有收藏单词。</p><ul><li v-for="f in favorites" :key="f.word"><b>{{f.word}}</b> {{f.translation}} <span class="chip">{{f.review_added?'已加入复习标记':'未加入复习'}}</span><button v-if="!f.review_added" :disabled="busy" @click="addReview(f.word)">加入复习</button></li></ul></div>
        <div><h3>原文批注 <span class="chip">v{{annotations?.version}}</span></h3><p v-if="annotations?.old_versions?.length" class="muted">旧版标注保留在版本 {{annotations.old_versions.join(', ')}}，不会静默迁移：{{annotations.migration_note}}</p><p v-if="!annotations?.annotations?.length" class="empty">当前版本暂无批注。</p><ul><li v-for="(a,i) in annotations?.annotations||[]" :key="i">第{{(a.paragraph||0)+1}}段 “{{a.quote}}”：{{a.note}}</li></ul><label>批注引文<input v-model="quote" placeholder="须为当前版本原文中的句子"></label><label>笔记<textarea v-model="note" rows="2"/></label><button :disabled="busy||!quote.trim()" @click="saveAnnotation">保存批注</button></div></div>
    </template>
  </section>
  <!-- WRONG -->
  <section v-if="tab==='wrong'" class="box" data-testid="p13-wrong"><div class="row between"><h2>错题本</h2><button :disabled="busy" @click="loadWrong">刷新</button></div><p v-if="!wrong.length" class="empty">暂无错题。作答错误或部分得分的题目会自动进入错题本。</p>
    <ul class="paperlist"><li v-for="w in wrong" :key="w.key" data-testid="p13-wrong-item"><b>{{w.paper_title}} · {{w.question_id}}</b> <span class="chip">{{w.archived?'已归档':'待复习'}} · 错 {{w.wrong_count}} 次 · 连对 {{w.correct_streak}}</span><p>首次答案：{{Array.isArray(w.first_answer)?w.first_answer.join('/'):w.first_answer}} ｜ 最近答案：{{Array.isArray(w.latest_answer)?w.latest_answer.join('/'):w.latest_answer}} ｜ 正确答案：{{Array.isArray(w.correct_answer)?w.correct_answer.join('/'):w.correct_answer}}</p><p class="muted">题型 {{w.question_type}} · 版本 v{{w.paper_version}} · 标签：{{(w.error_tags||[]).join('、')||'无'}} · 关联词汇：{{(w.link?.vocab_words||[]).join('、')||'无'}}</p>
      <div class="actions"><input v-model="tags[w.key]" placeholder="错因标签"><button :disabled="busy||!tags[w.key]" @click="patchWrong(w,{add_tag:tags[w.key]});tags[w.key]=''">添加标签</button><button :disabled="busy" @click="patchWrong(w,{archived:!w.archived})">{{w.archived?'恢复待复习':'归档'}}</button><button class="primary" :disabled="busy" @click="practiceWrong(w)">错题重练</button><button :disabled="busy" @click="tab='reading';openReading({id:w.paper_id})">查看关联阅读</button></div></li></ul>
  </section>
  <!-- WRITING -->
  <section v-if="tab==='writing'" class="box" data-testid="p13-writing"><h2>写作训练</h2><label>题目<select v-model="prompt" @change="prompt&&selectPrompt(prompt)"><option v-for="p in prompts" :key="p.id" :value="p">{{p.title}}（{{p.source_type}}）</option></select></label>
    <template v-if="prompt"><p class="muted">{{prompt.task}} ｜ 建议 {{prompt.min_words}} 词 ｜ {{prompt.source_note}}</p><textarea v-model="draftText" rows="7" data-testid="p13-draft" aria-label="写作草稿"/><p>字数：{{wordCount}} · 草稿修订 {{draft?.revision}} · 历史版本 {{draft?.versions?.length||0}} <span class="chip">跨端保存</span></p>
      <div class="actions"><button :disabled="busy" @click="saveDraft()">保存草稿</button><button class="primary" data-testid="p13-writing-submit" :disabled="busy||!draftText.trim()" @click="submitWriting">提交并批改</button><button :disabled="busy||!lastSubmission" @click="regenerate">重新生成建议</button><button :disabled="busy||!lastSubmission" @click="compareSubmissions">比较历史版本</button></div>
      <p class="muted">练习反馈不是官方考试分数；批改失败时原稿和练习记录保持完整。</p>
      <div v-if="feedback" class="feedback" data-testid="p13-feedback"><h3>{{feedback.label}} <span class="chip">{{feedback.source}}</span></h3><ul><li v-for="(v,k) in feedback.dimensions" :key="k">{{k}}：{{v}}/5</li></ul><p>{{feedback.summary}}</p><h4>按句建议</h4><ul><li v-for="s in feedback.suggestions" :key="s.suggestion_id"><b v-if="s.quote">“{{s.quote}}”</b> <span class="chip">{{s.dimension}}</span> {{s.comment||s.issue}} <span v-if="s.suggestion">→ {{s.suggestion}}</span> <span class="chip">{{s.state||'pending'}}</span><button :disabled="busy" @click="setSuggestion(s,'accept')">采纳</button><button :disabled="busy" @click="setSuggestion(s,'undo')">撤销</button></li></ul></div>
      <div v-if="compare" class="lookup"><h3>历史版本比较</h3><p v-if="compare.note">{{compare.note}}</p><template v-else><p>词数：{{compare.from_word_count}} → {{compare.to_word_count}}（变化 {{compare.word_delta}}）</p><p>原始版本永久保留：{{compare.originals?.from?.slice(0,60)}}…</p></template></div>
    </template></section>
  <!-- SPEAKING -->
  <section v-if="tab==='speaking'" class="box" data-testid="p13-speaking"><h2>口语训练</h2><label>情景<select v-model="scenario"><option v-for="s in scenarios" :key="s.id" :value="s">{{s.title}}（{{s.source_type}}）</option></select></label>
    <template v-if="scenario"><p class="muted">{{scenario.description}} ｜ {{scenario.source_note}}</p><div class="actions"><button class="primary" :disabled="busy||!scenario" @click="startSpeaking(scenario.mode||'dialogue')">开始情景对话</button><button :disabled="busy||!scenario" @click="startSpeaking('text',true)">文字模式（无麦克风/权限被拒）</button><button :disabled="busy||!session" @click="mediaRec?stopMic():tryMic()">{{mediaRec?'录音已停止':'开始本地录音'}}</button><button v-if="recordingRef" :disabled="busy" @click="deleteRecording">删除录音</button></div>
      <p class="muted" role="status" data-testid="p13-mic-msg">{{micMsg}}</p><p class="muted">音频用途：仅用于跟读回放；录音只保存在本机，服务器仅保存元数据（server_audio_bytes=0），可随时删除。麦克风不可用时使用文字训练。</p>
      <template v-if="session"><h3>会话 <span class="chip">{{session.mode}} · 权限拒绝={{session.permission_denied}}</span></h3><p class="muted">{{session.note}}</p><ul class="turns"><li v-for="(t,i) in session.turns" :key="i"><b>{{t.role}}：</b>{{t.text}} <span v-if="t.evaluation" class="chip">文本评价（非声学评分）</span></li></ul>
        <p v-if="session.latest_evaluation" class="lookup" data-testid="p13-speaking-eval">{{session.latest_evaluation.disclaimer}} 发音分={{session.latest_evaluation.pronunciation_score}}（null 表示未测）；音素分={{session.latest_evaluation.phoneme_score}}</p>
        <label>你的句子 / 文本回答<textarea v-model="turnText" rows="2" placeholder="输入英文句子完成文字训练"/></label><button class="primary" data-testid="p13-send-turn" :disabled="busy||!turnText.trim()" @click="sendTurn">发送并评价文本</button></template>
    </template></section>
  <!-- AI -->
  <section v-if="tab==='ai'" class="box" data-testid="p13-ai"><h2>AI 候选题（不自动改写公共题库）</h2><label>目标词<input v-model="aiWord"/></label><label>原文证据<textarea v-model="aiPassage" rows="3"/></label><button class="primary" :disabled="busy" @click="genAi">生成并校验候选题</button>
    <div v-if="aiCand" class="lookup"><p><b>{{aiCand.stem}}</b> <span class="chip">{{aiCand.review_status}} · 已发布={{aiCand.published}} · 付费调用={{aiCand.paid_call}}</span></p><p v-for="o in aiCand.options" :key="o.key">{{o.key}}. {{o.text}}</p><p>答案：{{aiCand.correct_answer}} ｜ 难度 {{aiCand.difficulty}} ｜ 证据：{{aiCand.evidence?.quote}}</p><p class="muted">校验：{{aiCand.validation?.valid?'通过':'待审核'}} {{(aiCand.validation?.issues||[]).join('；')}}；公共答案未修改={{aiCand.public_answer_modified}}</p></div></section>
</main>
</template>
<style scoped>
.p13{padding:0;max-width:none;margin:0;color:var(--wf-ink);font-family:var(--wf-font)}
.p13head{display:flex;justify-content:flex-end;gap:12px;align-items:flex-start}
.p13 .eyebrow{font-size:11px;letter-spacing:.12em;color:var(--wf-primary);margin:0 0 4px;font-weight:650;text-transform:uppercase}
.p13 .muted{color:var(--wf-muted);font-size:13px}
.tabs{display:flex;flex-wrap:wrap;gap:4px;margin:12px 0;padding:5px;border:1px solid var(--wf-line);border-radius:var(--wf-r-pill);background:#eef3ec;width:fit-content;max-width:100%}
.tabs button{border-color:transparent;background:transparent;border-radius:var(--wf-r-pill);min-height:40px;padding:8px 16px;font-weight:600;color:var(--wf-ink-soft)}
.tabs button:hover:not(:disabled):not([aria-current]){background:#fff;border-color:transparent;color:var(--wf-primary-strong)}
.tabs button[aria-current]{background:var(--wf-primary);border-color:var(--wf-primary);color:#fff}
.box{background:var(--wf-card);border:1px solid var(--wf-line);border-radius:var(--wf-r-lg);padding:20px;margin:12px 0;box-shadow:var(--wf-shadow-1);min-width:0}
.box h2{margin:0 0 10px;font-size:18px}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:14px}
.grid>*{min-width:0}
.paperlist,.review,.turns{list-style:none;padding:0;margin:0}
.paperlist li,.review li{padding:12px 0;border-bottom:1px solid var(--wf-line)}
.paperlist li:last-child,.review li:last-child{border-bottom:0}
.row{display:flex;gap:10px;align-items:center;flex-wrap:wrap}
.between{justify-content:space-between}
.actions{display:flex;flex-wrap:wrap;gap:8px;margin:10px 0}
button{cursor:pointer;padding:10px 16px;border:1px solid var(--wf-line-strong);border-radius:var(--wf-r-sm);background:#fff;color:var(--wf-ink);min-height:44px;font:inherit;font-weight:500;transition:background var(--wf-dur-fast) var(--wf-ease),border-color var(--wf-dur-fast) var(--wf-ease),transform var(--wf-dur-fast) var(--wf-ease)}
button:hover:not(:disabled){background:var(--wf-primary-tint);border-color:var(--wf-primary)}
button:active:not(:disabled){transform:scale(.98)}
button:focus-visible{outline:3px solid rgba(80,125,97,.35);outline-offset:2px}
button:disabled{opacity:.5;cursor:not-allowed}
.primary{background:var(--wf-primary);color:#fff;border-color:var(--wf-primary)}
.primary:hover:not(:disabled){background:var(--wf-primary-strong);border-color:var(--wf-primary-strong);color:#fff}
.chip{display:inline-block;font-size:12px;font-weight:600;padding:3px 10px;border-radius:var(--wf-r-pill);background:var(--wf-primary-soft);color:var(--wf-primary-strong);margin:0 4px}
.alert{background:var(--wf-danger-soft);color:#8c3a26;border:1px solid #f0d3c8;padding:10px 12px;border-radius:var(--wf-r-sm)}
.success{background:var(--wf-primary-soft);color:var(--wf-primary-strong);border:1px solid #cfe3d1;padding:10px 12px;border-radius:var(--wf-r-sm)}
.empty{color:var(--wf-muted);font-style:normal}
.qnav{display:flex;flex-wrap:wrap;gap:8px;margin:10px 0}
.qnav button{min-width:44px;padding:8px 10px;border-radius:var(--wf-r-sm)}
.qnav button.current{border-color:var(--wf-primary);box-shadow:0 0 0 3px rgba(80,125,97,.18)}
.qnav button.marked{background:var(--wf-warn-soft);border-color:#e6cfa4;color:var(--wf-warn)}
.qnav button.answered{background:var(--wf-primary-soft);border-color:#cfe3d1;color:var(--wf-primary-strong)}
.question{margin-top:12px}
.opt{display:flex;gap:8px;align-items:flex-start;padding:10px 12px;margin:6px 0;border:1px solid var(--wf-line);border-radius:var(--wf-r-sm);background:var(--wf-card-soft)}
.opt input{width:auto;min-height:0;margin-top:3px}
.fill{width:100%;padding:10px 12px;border:1px solid var(--wf-line-strong);border-radius:var(--wf-r-sm);background:#fff;min-height:44px;box-sizing:border-box}
.confirm{background:var(--wf-warn-soft);border:1px solid #ecd9b8;padding:12px;border-radius:var(--wf-r-sm);margin-top:10px}
.passage{background:var(--wf-card);border:1px solid var(--wf-line);border-radius:var(--wf-r-md);padding:16px;line-height:1.8;color:var(--wf-ink)}
.word{cursor:pointer;border-radius:6px;padding:1px 3px;transition:background var(--wf-dur-fast) var(--wf-ease)}
.word:hover{background:var(--wf-primary-soft);color:var(--wf-primary-strong)}
.lookup{background:var(--wf-primary-tint);border:1px solid var(--wf-line);border-left:4px solid var(--wf-primary);padding:12px 14px;border-radius:var(--wf-r-md);margin:12px 0}
.two{display:grid;grid-template-columns:repeat(auto-fit,minmax(280px,1fr));gap:14px;margin-top:14px}
.two>*{min-width:0}
label{display:block;margin:10px 0 6px;font-size:13px;font-weight:600;color:var(--wf-ink-soft)}
input,textarea,select{width:100%;box-sizing:border-box;padding:10px 12px;border:1px solid var(--wf-line-strong);border-radius:14px;font:inherit;font-size:15px;color:var(--wf-ink);background:#fff;min-height:44px}
textarea{resize:vertical}
input:focus,textarea:focus,select:focus{outline:none;border-color:var(--wf-primary);box-shadow:0 0 0 3px rgba(80,125,97,.16)}
input[type=checkbox],input[type=radio]{width:auto;min-height:0;accent-color:var(--wf-primary)}
.feedback{background:var(--wf-card);border:1px solid var(--wf-line);border-radius:var(--wf-r-md);padding:14px;margin-top:12px}
@media(max-width:600px){.p13{padding:0}.p13head{flex-direction:column;align-items:stretch}.grid{grid-template-columns:1fr}.two{grid-template-columns:1fr}.actions button{flex:1 1 auto}.tabs{width:100%}.tabs button{flex:1 1 auto;min-height:44px}}
@media (prefers-reduced-motion:reduce){button,.word{transition-duration:.01ms;animation-duration:.01ms}button:active:not(:disabled){transform:none}}
</style>
