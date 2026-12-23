<script setup lang="ts">
import {computed,nextTick,onMounted,onUnmounted,ref,watch} from 'vue';
import {api,apiBlob,why} from './api';
import {OfflineError,clearOffline,fetchAndVerify,getSettings,loadIndex,putOffline,readOffline,removeOffline,saveSettings,sha256Hex,totalBytes,wifiState} from './p12-offline';

const props=defineProps<{initialWord?:string;tz?:string}>();
type StageKey='understand'|'recall'|'transfer'|'review';
interface SceneSummary {scene_id:string;title:string;word:string;sense_id:string;meaning_zh:string;version:number;stages:string[];media_count:number;media_roles:string[];origin:string[]}
interface LockedStage {stage:StageKey;label:string;masked_sentence:string;prompt:string;has_hint:boolean;input_kind:string}
interface LockedScene {scene_id:string;version:number;title:string;word:string;sense_id:string;meaning_zh:string;stages:LockedStage[];locked_notice:string;score_policy:{acoustic_score:null;note:string}}
interface MediaItem {binding_id:string;asset_id:string;asset_version:number;role:'image'|'audio'|'video';type:string;mime:string;format?:string;size?:number;sha256:string;width?:number|null;height?:number|null;duration_ms?:number|null;language?:string;alt_text?:string;subtitles:{start_ms:number;end_ms:number;text:string}[];crop_preview:{x?:number;y?:number;zoom?:number;aspect?:string};start_ms?:number|null;end_ms?:number|null;source?:string;author?:string;license?:string;license_basis?:string;attribution?:string;origin?:string;is_test_asset:boolean;offline_ok:boolean;offline_key:string;url:string;title?:string}
interface Unavailable {role?:string;binding_id?:string;asset_id?:string;reason:string;message:string}
interface AnswerRes {scene_id:string;version:number;stage:StageKey;stage_label:string;correct:boolean;expected_answer:string;full_sentence:string;translation:string;hint_used:boolean;graded_with_hint:boolean;media:MediaItem[];unavailable_media:Unavailable[];fallback:{audio:string;image:string;video:string;note:string};score_policy:{acoustic_score:null;model?:string;note:string};practice_recorded:boolean}
interface StageUi {hintUsed:boolean;hint:string;hintOpen:boolean;answer:string;submitting:boolean;result:AnswerRes|null;error:string}
interface OfflineTask {state:'pending'|'downloading'|'done'|'error'|'cancelled';progress:number;error:string}

const STAGE_ORDER:StageKey[]=['understand','recall','transfer','review'];
const STAGE_LABEL:Record<StageKey,string>={understand:'理解',recall:'回忆',transfer:'迁移',review:'复盘'};
const STAGE_HINT:Record<StageKey,string>={understand:'读被打码的句子，写出划线部分在语境中的意思。',recall:'根据被打码的句子与释义，写出目标短语。',transfer:'补全被打码的句子，写出目标短语。',review:'复盘本场景，写出目标短语或输入“没记住”。'};

const scenes=ref<SceneSummary[]>([]),scenesLoading=ref(false),scenesError=ref('');
const wordQuery=ref(props.initialWord||'');
const activeId=ref(''),locked=ref<LockedScene|null>(null),sceneLoading=ref(false),sceneError=ref('');
const currentStage=ref<StageKey>('understand');
const stageUi=ref<Record<StageKey,StageUi>>(blankStages());

function blankStage():StageUi{return {hintUsed:false,hint:'',hintOpen:false,answer:'',submitting:false,result:null,error:''}}
function blankStages():Record<StageKey,StageUi>{return {understand:blankStage(),recall:blankStage(),transfer:blankStage(),review:blankStage()}}

const filteredScenes=computed(()=>{
  const q=wordQuery.value.trim().toLowerCase();
  if(!q)return scenes.value;
  return scenes.value.filter(s=>s.word.toLowerCase().includes(q)||s.title.toLowerCase().includes(q)||s.meaning_zh.includes(q));
});
const activeScene=computed(()=>scenes.value.find(s=>s.scene_id===activeId.value)||null);
const activeLockedStage=computed(()=>locked.value?.stages.find(s=>s.stage===currentStage.value)||null);
const activeUi=computed(()=>stageUi.value[currentStage.value]);
const nextStageKey=computed<StageKey|null>(()=>{const i=STAGE_ORDER.indexOf(currentStage.value);return i>=0&&i<STAGE_ORDER.length-1?STAGE_ORDER[i+1]:null});
const nextStageLabel=computed(()=>nextStageKey.value?STAGE_LABEL[nextStageKey.value]:'');
const stageDone=computed(()=>{
  const out:Record<StageKey,boolean>={understand:false,recall:false,transfer:false,review:false};
  for(const k of STAGE_ORDER)out[k]=!!stageUi.value[k].result;
  return out;
});

/* ---------------- media loading & playback ---------------- */
const mediaUrls=ref<Record<string,string>>({});
const mediaSource=ref<Record<string,string>>({});
const mediaErrors=ref<Record<string,string>>({});
let viewSeq=0, disposed=false;
const activeAudio=ref<HTMLAudioElement|null>(null);
const activeVideo=ref<HTMLVideoElement|HTMLVideoElement[]|null>(null);
function getVideo():HTMLVideoElement|null{const v:any=activeVideo.value;return Array.isArray(v)?(v.find(Boolean)||null):v}
const playingKey=ref('');
const slowPlay=ref(false);
const videoTime=ref(0),videoDuration=ref(0),videoPlaying=ref(false),videoSpeed=ref(1),videoLoop=ref(true),videoSubtitles=ref(true);
const ttsNotice=ref('');
const audioNotice=ref('');

function keyOf(m:{offline_key:string}){return m.offline_key}
function stopPlayback(){
  if(activeAudio.value){try{activeAudio.value.pause();activeAudio.value.src=''}catch{/* ignore */}activeAudio.value=null}
  const av=getVideo();if(av){try{av.pause()}catch{/* ignore */}}
  try{window.speechSynthesis?.cancel()}catch{/* ignore */}
  playingKey.value='';videoPlaying.value=false;
}
function revokeMedia(){
  stopPlayback();
  for(const u of Object.values(mediaUrls.value)){try{URL.revokeObjectURL(u)}catch{/* ignore */}}
  mediaUrls.value={};mediaSource.value={};mediaErrors.value={};
}
async function resolveMedia(m:MediaItem,seq:number){
  const key=keyOf(m);
  try{
    let blob=await readOffline(key,m.sha256);
    let from='offline';
    if(!blob){
      from='network';
      try{const r=await apiBlob(m.url);blob=r.blob}
      catch(e){if(seq!==viewSeq||disposed)return;mediaErrors.value={...mediaErrors.value,[key]:why(e)};mediaSource.value={...mediaSource.value,[key]:'failed'};return}
      if(seq!==viewSeq||disposed)return;
      const got=await sha256Hex(blob).catch(()=> '');
      if(got!==m.sha256){mediaErrors.value={...mediaErrors.value,[key]:'媒体校验失败，已阻止展示并回退文字/发音。'};mediaSource.value={...mediaSource.value,[key]:'failed'};return}
    }
    if(seq!==viewSeq||disposed)return;
    const url=URL.createObjectURL(blob);
    mediaUrls.value={...mediaUrls.value,[key]:url};
    mediaSource.value={...mediaSource.value,[key]:from};
  }catch(e){
    if(seq!==viewSeq||disposed)return;
    mediaErrors.value={...mediaErrors.value,[key]:why(e)};mediaSource.value={...mediaSource.value,[key]:'failed'};
  }
}
async function loadResultMedia(result:AnswerRes){
  revokeMedia();ttsNotice.value='';audioNotice.value='';
  const seq=++viewSeq;
  for(const m of result.media)void resolveMedia(m,seq);
}
function cropStyle(m:MediaItem){
  const c=m.crop_preview||{};
  const zoom=Number(c.zoom||1);
  const pos=`${c.x??50}% ${c.y??50}%`;
  const ratio=c.aspect==='1:1'?'1/1':c.aspect==='16:9'?'16/9':c.aspect==='4:3'?'4/3':c.aspect==='3:4'?'3/4':'auto';
  return {objectPosition:pos,transform:`scale(${zoom})`,aspectRatio:ratio};
}
function speakText(text:string,slow:boolean){
  if(!('speechSynthesis' in window)||typeof SpeechSynthesisUtterance==='undefined'){ttsNotice.value='设备不支持浏览器 TTS；已保留完整文字，可完成文本训练，不显示发音评分。';return false}
  try{
    window.speechSynthesis.cancel();
    const u=new SpeechSynthesisUtterance(text);u.lang='en-US';u.rate=slow?0.7:0.95;
    u.onerror=()=>{ttsNotice.value='TTS 播放失败，已回退到完整文字（不显示发音评分）。'};
    window.speechSynthesis.speak(u);ttsNotice.value='';return true;
  }catch{ttsNotice.value='TTS 不可用，已回退到完整文字（不显示发音评分）。';return false}
}
function playSentenceTts(slow=false){
  const res=activeUi.value.result;if(!res)return;stopPlayback();speakText(res.full_sentence,slow);
}
async function playAudio(m:MediaItem){
  const key=keyOf(m),res=activeUi.value.result;if(!res)return;
  stopPlayback();
  const url=mediaUrls.value[key];
  if(!url){audioNotice.value='音频资源不可用，已回退到设备 TTS；TTS 失败时仅显示文字，不显示声学评分。';speakText(res.full_sentence,slowPlay.value);return}
  audioNotice.value='';
  const a=new Audio(url);a.playbackRate=slowPlay.value?0.75:1;activeAudio.value=a;playingKey.value=key;
  a.onended=()=>{if(playingKey.value===key){playingKey.value=''}};
  a.onerror=()=>{if(playingKey.value===key){playingKey.value='';audioNotice.value='音频解码失败，已回退到设备 TTS/文字。';speakText(res.full_sentence,slowPlay.value)}};
  try{await a.play()}catch{audioNotice.value='浏览器阻止或无法播放音频，请点击重试或使用 TTS/文字。';playingKey.value=''}
}
function toggleSlow(){slowPlay.value=!slowPlay.value;if(activeAudio.value)activeAudio.value.playbackRate=slowPlay.value?0.75:1}
function stopAudio(){stopPlayback()}
async function toggleVideo(m:MediaItem){
  await nextTick();
  const v=getVideo();const key=keyOf(m);
  if(!v)return;
  if(playingKey.value===key&&!v.paused){v.pause();return}
  stopPlayback();playingKey.value=key;
  try{v.currentTime=(Number(m.start_ms||0))/1000;v.playbackRate=videoSpeed.value;await v.play();videoPlaying.value=true}
  catch{videoPlaying.value=false;playingKey.value='';mediaErrors.value={...mediaErrors.value,[key]:'视频无法播放（格式/解码/文件损坏），已回退到文字与可用发音。'}}
}
function onVideoMeta(){const v=getVideo();if(!v)return;videoDuration.value=v.duration||0;videoTime.value=v.currentTime||0}
function onVideoTime(m:MediaItem){
  const v=getVideo();if(!v)return;
  const start=Number(m.start_ms||0)/1000,end=Number(m.end_ms||m.duration_ms||0)/1000;
  videoTime.value=v.currentTime;
  if(end>start){
    if(v.currentTime<start-0.05){v.currentTime=start;return}
    if(v.currentTime>=end){
      if(videoLoop.value){v.currentTime=start;void v.play().catch(()=>{})}
      else{v.pause();videoPlaying.value=false;playingKey.value=''}
    }
  }
}
function seekVideo(e:Event,m:MediaItem){
  const v=getVideo();if(!v)return;
  const input=e.target as HTMLInputElement;const t=Number(input.value);
  const start=Number(m.start_ms||0)/1000;
  v.currentTime=Math.max(start,t);videoTime.value=v.currentTime;
}
function changeVideoSpeed(){const v=getVideo();if(v)v.playbackRate=videoSpeed.value}
function pauseAllOnHidden(){
  if(document.visibilityState==='hidden'||!document.hasFocus()){
    stopPlayback();audioNotice.value='页面进入后台/失去音频焦点，已暂停音频与视频并释放播放。';
  }
}
function currentSubtitle(m:MediaItem){
  const t=videoTime.value*1000;
  return (m.subtitles||[]).find(s=>t>=s.start_ms&&t<s.end_ms)?.text||'';
}
function mediaBtnLabel(m:MediaItem){return playingKey.value===keyOf(m)?'暂停':'播放'}

/* ---------------- stages & answers ---------------- */
async function loadScenes(){
  scenesLoading.value=true;scenesError.value='';
  try{
    const r=await api<{items:SceneSummary[];total:number}>('/p12/learn/scenes');
    scenes.value=r.items;
    if(activeId.value&&!r.items.some(s=>s.scene_id===activeId.value))activeId.value='';
    if(!activeId.value){
      const q=(props.initialWord||wordQuery.value).trim().toLowerCase();
      const match=q?r.items.find(s=>s.word.toLowerCase()===q):null;
      if(match)await openScene(match.scene_id);
    }else if(locked.value){
      const cur=r.items.find(s=>s.scene_id===activeId.value);
      if(cur&&cur.version!==locked.value.version)await openScene(activeId.value);
    }
  }catch(e){scenesError.value=why(e)}finally{scenesLoading.value=false}
}
async function openScene(id:string){
  const known=scenes.value.find(s=>s.scene_id===id);
  if(activeId.value===id&&locked.value&&(!known||known.version===locked.value.version))return;
  viewSeq++;disposed=false;
  revokeMedia();stopRecording(true);
  activeId.value=id;locked.value=null;sceneError.value='';sceneLoading.value=true;
  stageUi.value=blankStages();currentStage.value='understand';
  try{
    const r=await api<LockedScene>(`/p12/learn/scenes/${encodeURIComponent(id)}`);
    if(activeId.value!==id)return;
    locked.value=r;
  }catch(e){sceneError.value=why(e)}finally{sceneLoading.value=false}
}
async function switchStage(stage:StageKey){
  if(currentStage.value===stage)return;
  currentStage.value=stage;viewSeq++;revokeMedia();
  stageUi.value[stage].error='';
}
async function requestHint(){
  if(!locked.value||!activeUi.value)return;
  const ui=activeUi.value;ui.hintUsed=true;
  try{
    const r=await api<{hint:string}>(`/p12/learn/scenes/${locked.value.scene_id}/hint?stage=${currentStage.value}`);
    ui.hint=r.hint;ui.hintOpen=true;
  }catch(e){ui.error=why(e)}
}
async function submitAnswer(){
  if(!locked.value)return;
  const ui=activeUi.value;
  if(ui.submitting)return;
  const answer=ui.answer.trim();
  if(!answer){ui.error='请先输入答案。';return}
  const sceneId=locked.value.scene_id,stage=currentStage.value;
  ui.submitting=true;ui.error='';
  try{
    const res=await api<AnswerRes>(`/p12/learn/scenes/${encodeURIComponent(sceneId)}/answer`,'POST',{stage,answer,hint_used:ui.hintUsed});
    if(locked.value?.scene_id!==sceneId)return;
    ui.result=res;
    await loadResultMedia(res);
  }catch(e){ui.error=why(e)}finally{ui.submitting=false}
}
function nextStage(){
  if(nextStageKey.value)void switchStage(nextStageKey.value);
}
function redoStage(){const ui=activeUi.value;ui.answer='';ui.result=null;revokeMedia();stopRecording(true)}

/* ---------------- follow-read recording (local only) ---------------- */
type RecState='idle'|'requesting'|'recording'|'ready'|'denied'|'unsupported'|'error';
const recState=ref<RecState>('idle'),recNotice=ref('');
let recorder:MediaRecorder|null=null,recChunks:Blob[]=[],recStream:MediaStream|null=null,recUrl='',recTimer:number|undefined;
const recSeconds=ref(0);
async function startRecording(){
  recNotice.value='';
  if(!navigator.mediaDevices?.getUserMedia||typeof MediaRecorder==='undefined'){recState.value='unsupported';recNotice.value='设备不支持网页录音；可继续文本训练，不显示声学评分。';return}
  recState.value='requesting';
  try{
    recStream=await navigator.mediaDevices.getUserMedia({audio:true});
    recChunks=[];recorder=new MediaRecorder(recStream);
    recorder.ondataavailable=e=>{if(e.data.size)recChunks.push(e.data)};
    recorder.onstop=()=>{
      if(recUrl){URL.revokeObjectURL(recUrl);recUrl=''}
      if(recChunks.length){recUrl=URL.createObjectURL(new Blob(recChunks,{type:recChunks[0].type||'audio/webm'}));recState.value='ready'}
      else{recState.value='idle';recNotice.value='没有录到声音，请重试；仍可继续文本训练。'}
      recStream?.getTracks().forEach(t=>t.stop());recStream=null;
      if(recTimer)window.clearInterval(recTimer);recTimer=undefined;
    };
    recorder.start();recState.value='recording';recSeconds.value=0;
    recTimer=window.setInterval(()=>{recSeconds.value++},1000);
  }catch(e:any){
    recStream?.getTracks().forEach(t=>t.stop());recStream=null;
    const name=String(e?.name||'');
    recState.value=name==='NotAllowedError'||name==='PermissionDeniedError'?'denied':'error';
    recNotice.value=recState.value==='denied'?'未获得麦克风权限：可继续完成文本训练，不显示声学评分。':'无法启动录音：'+why(e)+'；可继续文本训练，不显示声学评分。';
  }
}
function stopRecording(silent=false){
  if(recorder&&recorder.state!=='inactive'){try{recorder.stop()}catch{/* ignore */}}
  recorder=null;
  if(!silent){
    recStream?.getTracks().forEach(t=>t.stop());recStream=null;
    if(recTimer){window.clearInterval(recTimer);recTimer=undefined}
  }else{
    recStream?.getTracks().forEach(t=>t.stop());recStream=null;
    if(recTimer){window.clearInterval(recTimer);recTimer=undefined}
    if(recUrl){URL.revokeObjectURL(recUrl);recUrl=''}
    recChunks=[];recState.value='idle';recNotice.value='';recSeconds.value=0;
  }
}
function playRecording(){if(!recUrl)return;stopPlayback();const a=new Audio(recUrl);a.play().catch(()=>{recNotice.value='本地回放失败，请重新录音；不显示声学评分。'})}
function deleteRecording(){recUrl&&URL.revokeObjectURL(recUrl);recUrl='';recChunks=[];recState.value='idle';recNotice.value='本地跟读录音已删除。';recSeconds.value=0}

/* ---------------- offline manager ---------------- */
const offlineOpen=ref(false);
const offlineSettings=ref(getSettings());
const offlineIndex=ref(loadIndex());
const offlineTasks=ref<Record<string,OfflineTask>>({});
const offlineMsg=ref(''),offlineScope=ref<'scene'|'all'|'word'|'today'>('scene');
const offlineBytes=computed(()=>totalBytes());
const offlineWifi=computed(()=>{offlineOpen.value;offlineSettings.value.wifiOnly;offlineSettings.value.limitMb;return wifiState()});
const failedTasks=computed(()=>Object.entries(offlineTasks.value).filter(([k,t])=>t.state==='error'&&!offlineIndex.value[k]).map(([k,t])=>({key:k,...t})));
const offlineEntries=computed(()=>Object.values(offlineIndex.value).sort((a,b)=>b.savedAt-a.savedAt));
const controllers=new Map<string,AbortController>();
let offlineGeneration=0;
function saveOfflineSettings(){saveSettings(offlineSettings.value);offlineMsg.value='离线设置已保存。'}
function taskOf(key:string):OfflineTask{return offlineTasks.value[key]||{state:'pending',progress:0,error:''}}
function setTask(key:string,patch:Partial<OfflineTask>){offlineTasks.value={...offlineTasks.value,[key]:{...taskOf(key),...patch}}}
function cancelAllOffline(silent=false){
  offlineGeneration++;
  for(const c of controllers.values()){try{c.abort()}catch{/* ignore */}}
  controllers.clear();
  for(const k of Object.keys(offlineTasks.value)){if(['pending','downloading'].includes(offlineTasks.value[k].state))setTask(k,{state:'cancelled',error:'下载已取消。'})}
  if(silent){offlineTasks.value={}}
}
async function downloadItem(item:{offline_key:string;asset_id:string;asset_version:number;role:string;mime:string;size?:number;sha256:string;url:string},scene:SceneSummary,gen:number){
  const key=item.offline_key;
  if(gen!==offlineGeneration)return;
  const existing=loadIndex()[key];
  if(existing&&existing.sha256===item.sha256){
    const blob=await readOffline(key,item.sha256);
    if(blob){setTask(key,{state:'done',progress:100,error:'已有离线副本，校验通过（跳过断点）。'});offlineIndex.value=loadIndex();return}
  }
  if(offlineSettings.value.wifiOnly){
    const w=wifiState();
    if(!w.allowed){setTask(key,{state:'error',progress:0,error:'已开启仅 Wi-Fi 下载；'+w.note});return}
  }
  const used=totalBytes()-(existing?existing.size:0);
  if(used+Number(item.size||0)>offlineSettings.value.limitMb*1024*1024){
    setTask(key,{state:'error',progress:0,error:new OfflineError('space_insufficient',`离线容量不足：上限 ${offlineSettings.value.limitMb} MB，已用 ${(used/1048576).toFixed(2)} MB，需要 ${(Number(item.size||0)/1048576).toFixed(2)} MB。请清理或调高上限。`).message});
    return;
  }
  const ctrl=new AbortController();controllers.set(key,ctrl);
  setTask(key,{state:'downloading',progress:5,error:''});
  try{
    const blob=await fetchAndVerify({url:item.url,offline_key:key,sha256:item.sha256},ctrl.signal,apiBlob);
    if(gen!==offlineGeneration||ctrl.signal.aborted){setTask(key,{state:'cancelled',error:'下载已取消（迟到响应未写入）。'});return}
    setTask(key,{state:'downloading',progress:70,error:''});
    await putOffline({offline_key:key,asset_id:item.asset_id,asset_version:item.asset_version,role:item.role,mime:item.mime,size:Number(item.size||blob.size),sha256:item.sha256},
      blob,scene.scene_id,scene.version,scene.word,scene.title);
    if(gen!==offlineGeneration){return}
    offlineIndex.value=loadIndex();
    setTask(key,{state:'done',progress:100,error:''});
  }catch(e:any){
    if(e instanceof OfflineError&&e.code==='cancelled'){if(gen===offlineGeneration)setTask(key,{state:'cancelled',error:'下载已取消。'})}
    else if(e instanceof OfflineError){setTask(key,{state:'error',progress:0,error:e.message})}
    else{setTask(key,{state:'error',progress:0,error:why(e)})}
  }finally{controllers.delete(key)}
}
async function prefetchScenes(list:SceneSummary[],label:string){
  if(!list.length){offlineMsg.value=label+'：没有匹配的已发布场景。';return}
  cancelAllOffline(false);const gen=offlineGeneration;
  offlineMsg.value=`${label}：开始预取 ${list.length} 个场景（Wi-Fi 限制：${offlineSettings.value.wifiOnly?'开':'关'}）。`;
  let ok=0,fail=0,firstErr='';
  for(const scene of list){
    if(gen!==offlineGeneration)return;
    try{
      const manifest=await api<{scene_id:string;version:number;items:{offline_key:string;asset_id:string;asset_version:number;role:string;mime:string;size:number;sha256:string;url:string}[]}>(`/p12/learn/scenes/${encodeURIComponent(scene.scene_id)}/offline-manifest`);
      if(gen!==offlineGeneration)return;
      for(const item of manifest.items){
        if(gen!==offlineGeneration)return;
        await downloadItem(item,scene,gen);
        if(taskOf(item.offline_key).state==='done')ok++;else{fail++;if(!firstErr)firstErr=taskOf(item.offline_key).error}
      }
    }catch(e){fail++;offlineMsg.value=label+'：'+why(e);return}
  }
  if(gen===offlineGeneration)offlineMsg.value=`${label}完成：成功 ${ok} 项，失败/取消 ${fail} 项。${firstErr?' 首个错误：'+firstErr:''}`;
}
async function prefetchByScope(scopeName?:string){
  const s=scopeName||offlineScope.value;
  try{
    if(s==='scene'){const sc=activeScene.value||filteredScenes.value[0];if(!sc){offlineMsg.value='请先选择一个场景。';return}await prefetchScenes([sc],'当前场景')}
    else if(s==='all')await prefetchScenes(scenes.value,'全部已发布场景')
    else if(s==='word'){
      const q=(wordQuery.value||activeScene.value?.word||'').trim().toLowerCase();
      const list=scenes.value.filter(x=>!q||x.word.toLowerCase().includes(q));
      await prefetchScenes(list,`按词头「${q||'全部'}」`)
    }else if(s==='today'){
      const tz=props.tz||'Asia/Shanghai';
      const today=await api<{plan?:{tasks?:{word?:string;done?:boolean}[]}|null}>('/p11/plans/today?tz='+encodeURIComponent(tz));
      const words=(today.plan?.tasks||[]).map(t=>String(t.word||'').toLowerCase()).filter(Boolean);
      if(!words.length){offlineMsg.value='今日计划没有可用的词条（P11 计划为空或仅含非单词任务）；可改用当前场景/全部场景预取。';return}
      const list=scenes.value.filter(x=>words.includes(x.word.toLowerCase()));
      await prefetchScenes(list,`按今日计划（${words.length} 个任务词）`)
    }
  }catch(e){offlineMsg.value='预取失败：'+why(e)}
}
function cancelOffline(){cancelAllOffline(false);offlineMsg.value='已取消进行中的下载；已完成的离线资源保留。'}
async function retryTask(entry:{key?:string;scene_id?:string}){
  offlineMsg.value='重试：请重新选择范围发起预取。';
  if(entry.scene_id){const sc=scenes.value.find(s=>s.scene_id===entry.scene_id);if(sc)await prefetchScenes([sc],'重试场景')}
}
async function removeEntry(key:string){await removeOffline(key);offlineIndex.value=loadIndex();offlineTasks.value={...offlineTasks.value,[key]:{state:'pending',progress:0,error:'已从离线缓存删除。'}};offlineMsg.value='已删除 1 项离线资源。'}
async function clearAllOffline(){cancelAllOffline(true);await clearOffline();offlineIndex.value={};offlineTasks.value={};offlineMsg.value='离线缓存已清空。'}

/* ---------------- lifecycle ---------------- */
function onVisibility(){pauseAllOnHidden()}
function onBlur(){pauseAllOnHidden()}
onMounted(()=>{
  document.addEventListener('visibilitychange',onVisibility);
  window.addEventListener('blur',onBlur);
  void loadScenes();
});
onUnmounted(()=>{
  disposed=true;viewSeq++;cancelAllOffline(true);
  document.removeEventListener('visibilitychange',onVisibility);
  window.removeEventListener('blur',onBlur);
  revokeMedia();stopRecording(true);
});
watch(()=>props.initialWord,(v)=>{
  if(!v)return;wordQuery.value=v;
  const q=v.trim().toLowerCase();
  const match=scenes.value.find(s=>s.word.toLowerCase()===q);
  if(match)void openScene(match.scene_id);
});
</script>

<template>
<section class="p12">
  <div class="row between p12-head">
    <div><p class="eyebrow">P12 CONTEXT MEDIA</p><h1>语境媒体 · 四阶段练习</h1>
      <p class="muted">图片、音频、视频只绑定到已审核的场景版本、词义、阶段和具体句子。答题前隐藏答案线索，提交后展示相匹配的媒体、完整句子与来源。</p></div>
    <button class="p12-offline-toggle" data-testid="p12-offline-toggle" @click="offlineOpen=!offlineOpen">{{offlineOpen?'收起离线资源':'离线资源'}}</button>
  </div>

  <div v-if="offlineOpen" class="box p12-offline" data-testid="p12-offline-panel">
    <div class="row between"><h2>离线资源管理</h2><span class="p12-chip">已用 {{(offlineBytes/1024).toFixed(1)}} KB / 上限 {{offlineSettings.limitMb}} MB</span></div>
    <p class="muted">缓存身份 = 稳定资源 ID + 版本 + SHA-256；旧版本的迟到下载只写入自己的 key，不会覆盖当前页面媒体。取消、失败、低空间都会明确提示并保留旧版本资源。</p>
    <div class="p12-offline-controls">
      <label>容量上限(MB)<input v-model.number="offlineSettings.limitMb" type="number" min="0.001" step="0.5" data-testid="p12-limit"></label>
      <label class="p12-check"><input v-model="offlineSettings.wifiOnly" type="checkbox" data-testid="p12-wifi-only"> 仅 Wi-Fi 下载</label>
      <button @click="saveOfflineSettings">保存设置</button>
      <span class="p12-chip" :data-wifi="offlineWifi.allowed">{{offlineWifi.note}}</span>
    </div>
    <div class="p12-offline-controls">
      <label>预取范围<select v-model="offlineScope" data-testid="p12-scope">
        <option value="scene">当前场景</option><option value="all">全部已发布场景</option><option value="word">按词头筛选</option><option value="today">按今日计划（P11）</option>
      </select></label>
      <button class="primary" data-testid="p12-prefetch" :disabled="offlineSettings.wifiOnly&&!offlineWifi.allowed" @click="prefetchByScope()">开始预取</button>
      <button data-testid="p12-cancel" @click="cancelOffline">取消下载</button>
      <button data-testid="p12-clear" @click="clearAllOffline">清空离线缓存</button>
    </div>
    <p v-if="offlineMsg" class="p12-notice" data-testid="p12-offline-msg">{{offlineMsg}}</p>
    <p v-if="offlineWifi.supported&&offlineSettings.wifiOnly&&!offlineWifi.allowed" class="alert" data-testid="p12-wifi-blocked">已开启仅 Wi-Fi 下载：{{offlineWifi.note}}，当前不允许下载。</p>
    <div v-if="failedTasks.length" class="p12-offline-list" data-testid="p12-offline-errors">
      <div v-for="t in failedTasks" :key="t.key" class="p12-offline-item"><div><b>{{t.key}}</b><div class="p12-warn">{{t.error}}</div></div></div>
    </div>
    <div v-if="offlineEntries.length" class="p12-offline-list">
      <div v-for="e in offlineEntries" :key="e.key" class="p12-offline-item">
        <div><b>{{e.title||e.asset_id}}</b> <span class="p12-chip">{{e.role}}</span> <span class="p12-chip">{{e.key}}</span>
          <div class="muted">{{e.word}} · {{(e.size/1024).toFixed(1)}} KB · sha {{e.sha256.slice(0,10)}}…</div>
          <div v-if="taskOf(e.key).error" class="p12-warn">{{taskOf(e.key).error}}</div></div>
        <div class="p12-row-actions"><button @click="retryTask(e)">重试</button><button @click="removeEntry(e.key)">删除</button></div>
      </div>
    </div>
    <p v-else class="empty">还没有离线资源。预取只下载已审核且有效的媒体文件，不包含答题前会泄漏答案的替代文本、字幕或完整句子。</p>
  </div>

  <div class="box">
    <div class="row between p12-picker-head">
      <div><p class="eyebrow">PUBLISHED SCENES</p><h2>已发布语境场景</h2></div>
      <div class="p12-picker-tools">
        <input v-model="wordQuery" data-testid="p12-word-search" placeholder="按词头筛选，如 strong wind" aria-label="按词头筛选">
        <button data-testid="p12-refresh" @click="loadScenes">刷新</button>
      </div>
    </div>
    <p v-if="scenesError" class="alert" role="alert">{{scenesError}} <button @click="loadScenes">重试</button></p>
    <p v-if="scenesLoading" class="muted">正在加载已发布场景…</p>
    <ul v-if="!scenesLoading&&!filteredScenes.length" class="empty">暂无已发布场景。内容团队需在管理端完成资源审核、场景审核并发布。</ul>
    <div v-else class="p12-scene-grid">
      <button v-for="s in filteredScenes" :key="s.scene_id" class="p12-scene-card" :class="{active:activeId===s.scene_id}" :data-scene="s.scene_id"
        :data-testid="'p12-scene-'+s.scene_id" @click="openScene(s.scene_id)">
        <span class="p12-chip">{{s.word}}</span>
        <b>{{s.title}}</b>
        <span class="muted">{{s.meaning_zh}} · v{{s.version}} · 媒体 {{s.media_count}} 项</span>
        <span v-if="s.origin.includes('self_authored_test')" class="p12-chip test">含测试素材</span>
      </button>
    </div>
  </div>

  <div v-if="activeId" class="box p12-scene" :data-scene="activeId">
    <p v-if="sceneError" class="alert">{{sceneError}} <button @click="openScene(activeId)">重试</button></p>
    <p v-else-if="sceneLoading" class="muted">正在加载场景与锁定题目…</p>
    <template v-else-if="locked">
      <div class="row between">
        <div><p class="eyebrow">SCENE · v{{locked.version}} · {{locked.sense_id}}</p>
          <h2>{{locked.title}}</h2>
          <p class="muted">{{locked.word}} · {{locked.meaning_zh}}</p></div>
        <button data-testid="p12-reload-scene" @click="locked=null;openScene(activeId)">重新加载</button>
      </div>
      <p class="p12-lock-note" data-testid="p12-locked-notice">🔒 {{locked.locked_notice}}</p>
      <nav class="p12-stage-tabs" aria-label="四阶段">
        <button v-for="k in STAGE_ORDER" :key="k" :data-testid="'p12-stage-'+k" :aria-current="currentStage===k?'page':undefined"
          :class="{active:currentStage===k}" @click="switchStage(k)">
          {{STAGE_LABEL[k]}} <span v-if="stageDone[k]" class="p12-dot">✓</span>
        </button>
      </nav>

      <div v-if="activeLockedStage" class="p12-stage">
        <p class="p12-prompt" data-testid="p12-prompt"><b>{{activeLockedStage.label}}</b> · {{activeLockedStage.prompt}}</p>
        <p class="p12-stage-tip muted">{{STAGE_HINT[currentStage]}}</p>
        <p class="p12-masked" data-testid="p12-masked">{{activeLockedStage.masked_sentence}}</p>
        <div v-if="!activeUi.result" class="p12-answer-box">
          <label>你的答案<input v-model="activeUi.answer" data-testid="p12-answer-input" maxlength="300" :disabled="activeUi.submitting"
            :placeholder="currentStage==='understand'?'输入中文意思；也可输入目标短语':'输入英文答案（或“没记住”）'" @keyup.enter="submitAnswer"></label>
          <div class="p12-row-actions">
            <button class="primary" data-testid="p12-submit" :disabled="activeUi.submitting" @click="submitAnswer">{{activeUi.submitting?'提交中…':'提交答案并展示媒体'}}</button>
            <button v-if="activeLockedStage.has_hint" data-testid="p12-hint" @click="requestHint">{{activeUi.hintUsed?'查看提示（已标记）':'使用提示'}}</button>
            <span v-if="activeUi.hintUsed" class="p12-chip warn" data-testid="p12-hint-flag">已使用提示 · 成绩将如实标记</span>
          </div>
          <p v-if="activeUi.hintOpen&&activeUi.hint" class="p12-hint" data-testid="p12-hint-text">提示：{{activeUi.hint}}</p>
          <p v-if="activeUi.error" class="alert" role="alert">{{activeUi.error}}</p>
          <p class="muted">提交前不加载、不显示图片、音频、视频、文件名、字幕、完整句子、来源与无障碍说明。</p>
        </div>

        <div v-else class="p12-reveal" data-testid="p12-reveal">
          <div class="row between">
            <p class="p12-verdict" :class="activeUi.result.correct?'ok':'bad'" data-testid="p12-verdict">
              {{activeUi.result.correct?'✓ 回答正确':'✗ 回答不正确'}} · 标准答案：{{activeUi.result.expected_answer}}
            </p>
            <span v-if="activeUi.result.graded_with_hint" class="p12-chip warn" data-testid="p12-graded-hint">提示后作答 · 已如实记录</span>
          </div>
          <p class="p12-full" data-testid="p12-full-sentence">{{activeUi.result.full_sentence}}</p>
          <p class="muted" data-testid="p12-translation">{{activeUi.result.translation}}</p>
          <p class="muted">答题后展示已审核、与当前句子指纹相符的媒体；来源与授权：</p>

          <div v-if="activeUi.result.unavailable_media.length" class="alert" data-testid="p12-unavailable">
            <b>部分媒体不可用，已自动回退：</b>
            <div v-for="(u,i) in activeUi.result.unavailable_media" :key="i">{{u.role}}：{{u.message}}（{{u.reason}}）</div>
          </div>
          <p v-if="activeUi.result.fallback.audio==='browser_tts_then_text'" class="p12-notice" data-testid="p12-audio-fallback">
            音频回退：{{activeUi.result.fallback.note}}
          </p>
          <div v-if="!activeUi.result.media.length||activeUi.result.unavailable_media.length" class="p12-row-actions">
            <button data-testid="p12-tts-fallback" @click="playSentenceTts(false)">用设备 TTS 朗读完整句子</button>
          </div>
          <p v-if="ttsNotice" class="p12-warn" data-testid="p12-tts-notice">{{ttsNotice}}</p>

          <div v-if="activeUi.result.media.length" class="p12-media-grid">
            <article v-for="m in activeUi.result.media" :key="m.binding_id" class="p12-media-card" :data-role="m.role" :data-asset="m.asset_id" :data-version="m.asset_version">
              <div class="p12-media-head">
                <b>{{m.role==='image'?'语境图片':m.role==='audio'?'例句发音':'语境视频'}}</b>
                <span v-if="m.is_test_asset" class="p12-chip test" data-testid="p12-test-badge">测试素材</span>
                <span class="p12-chip">{{mediaSource[keyOf(m)]==='offline'?'离线缓存':'在线校验'}}</span>
              </div>
              <div v-if="mediaErrors[keyOf(m)]" class="alert" data-testid="p12-media-failed">{{mediaErrors[keyOf(m)]}}
                <button data-testid="p12-tts-fallback" @click="playSentenceTts(false)">用设备 TTS 朗读完整句子</button></div>

              <template v-if="m.role==='image'">
                <div v-if="mediaUrls[keyOf(m)]" class="p12-image-frame" :class="'crop-'+(m.crop_preview?.aspect||'auto').replace(':','-')">
                  <img :src="mediaUrls[keyOf(m)]" :alt="m.alt_text||m.title||'语境图片'" :style="cropStyle(m)" data-testid="p12-image">
                </div>
                <div v-else-if="!mediaErrors[keyOf(m)]" class="p12-placeholder">图片加载中…</div>
                <p v-if="m.alt_text" class="muted">替代文本：{{m.alt_text}}</p>
              </template>

              <template v-else-if="m.role==='audio'">
                <div class="p12-audio-controls">
                  <button data-testid="p12-audio-play" @click="playAudio(m)">{{playingKey===keyOf(m)?'暂停':'播放例句'}}</button>
                  <button data-testid="p12-audio-stop" @click="stopAudio">停止</button>
                  <button data-testid="p12-slow-toggle" @click="toggleSlow">{{slowPlay?'慢速重复：开':'慢速重复：关'}}</button>
                  <button data-testid="p12-tts" @click="playSentenceTts(slowPlay)">设备 TTS 朗读</button>
                </div>
                <p v-if="audioNotice" class="p12-warn" data-testid="p12-audio-notice">{{audioNotice}}</p>
              </template>

              <template v-else>
                <div class="p12-video-wrap">
                  <video v-if="mediaUrls[keyOf(m)]" ref="activeVideo" :src="mediaUrls[keyOf(m)]" playsinline preload="metadata"
                    data-testid="p12-video" @loadedmetadata="onVideoMeta" @timeupdate="onVideoTime(m)" @ended="videoPlaying=false"
                    @pause="videoPlaying=false" @play="videoPlaying=true"
                    @error="mediaErrors={...mediaErrors,[keyOf(m)]:'视频无法播放（网络错误/格式不支持/文件损坏），已回退文字与设备发音。'}"></video>
                  <div v-else-if="!mediaErrors[keyOf(m)]" class="p12-poster" data-testid="p12-poster">
                    <b>海报占位 · {{m.title||'语境视频'}}</b>
                    <span class="muted">测试/授权样片，点击播放后加载；{{m.license}} · {{m.author}}</span>
                  </div>
                  <div v-if="videoSubtitles&&currentSubtitle(m)" class="p12-subtitle" data-testid="p12-subtitle">{{currentSubtitle(m)}}</div>
                </div>
                <div class="p12-audio-controls">
                  <button data-testid="p12-video-toggle" :disabled="!mediaUrls[keyOf(m)]" @click="toggleVideo(m)">{{mediaBtnLabel(m)}}</button>
                  <input type="range" min="0" :max="Math.max(1,(m.end_ms||m.duration_ms||1000)/1000)" step="0.05" :value="videoTime" aria-label="视频进度" @input="seekVideo($event,m)">
                  <span class="muted">{{videoTime.toFixed(1)}}s / {{((m.end_ms||m.duration_ms||0)/1000).toFixed(1)}}s</span>
                  <select v-model.number="videoSpeed" aria-label="视频倍速" @change="changeVideoSpeed"><option :value="0.75">0.75×</option><option :value="1">1×</option><option :value="1.25">1.25×</option><option :value="1.5">1.5×</option></select>
                  <label class="p12-check"><input v-model="videoLoop" type="checkbox"> 片段循环</label>
                  <label class="p12-check"><input v-model="videoSubtitles" type="checkbox"> 字幕</label>
                </div>
                <p v-if="m.subtitles?.length" class="muted">字幕：{{m.subtitles.map(s=>s.text).join(' / ')}}</p>
              </template>

              <div class="p12-meta">
                <span v-if="m.origin==='existing_licensed'" class="p12-chip">已有授权素材</span>
                <span v-else-if="m.origin==='self_authored_test'" class="p12-chip test">项目自有测试素材</span>
                <span v-else class="p12-chip warn">模型/测试回放生成 · 已审核</span>
                <span>来源：{{m.source}}</span> · <span>作者：{{m.author}}</span> · <span>许可：{{m.license}}</span>
                <div class="muted">授权依据：{{m.license_basis}}</div>
                <div class="muted">校验值：{{m.sha256.slice(0,16)}}… · 离线键：{{m.offline_key}}</div>
              </div>
            </article>
          </div>
          <p v-else-if="!activeUi.result.media.length" class="empty" data-testid="p12-no-media">本阶段没有相符的已审核媒体，已回退到完整文字与设备发音（不显示发音评分）。</p>

          <div class="p12-record" data-testid="p12-record-panel">
            <h3>跟读录音与回放（仅本地）</h3>
            <p class="muted">录音只保存在本机浏览器内存，不上传服务器；切换卡片、退出或刷新立即释放。未接入声学模型，<b>不显示声学评分</b>；文字转写仅用于文本评价。</p>
            <div class="p12-row-actions">
              <button data-testid="p12-rec-start" :disabled="recState==='requesting'||recState==='recording'" @click="startRecording">开始跟读</button>
              <button data-testid="p12-rec-stop" :disabled="recState!=='recording'" @click="stopRecording()">停止录音</button>
              <button data-testid="p12-rec-play" :disabled="recState!=='ready'" @click="playRecording">回放本地录音</button>
              <button data-testid="p12-rec-delete" :disabled="recState!=='ready'&&recState!=='denied'" @click="deleteRecording">删除本地录音</button>
              <span class="p12-chip" data-testid="p12-rec-state">状态：{{recState}}{{recState==='recording'?` · ${recSeconds}s`:''}}</span>
              <span class="p12-chip">声学评分：不提供（未接入声学模型）</span>
            </div>
            <p v-if="recNotice" class="p12-warn" data-testid="p12-rec-notice">{{recNotice}}</p>
          </div>

          <p class="muted" data-testid="p12-score-policy">{{activeUi.result.score_policy.note}}</p>
          <div class="p12-row-actions">
            <button data-testid="p12-redo" @click="redoStage">重做本阶段</button>
            <button v-if="nextStageKey" class="primary" data-testid="p12-next-stage" @click="nextStage">下一阶段：{{nextStageLabel}}</button>
          </div>
        </div>
      </div>
    </template>
  </div>
</section>
</template>

<style scoped>
.p12{display:grid;gap:16px;padding:0;max-width:none;margin:0;color:var(--wf-ink);font-family:var(--wf-font)}
.p12-head{align-items:flex-start;flex-wrap:wrap}
.p12-head h1{margin:2px 0 6px}
.p12 h2{margin:0 0 8px;font-size:18px}
.p12 h3{margin:0 0 6px;font-size:15px}
.p12 p{margin:0 0 4px}
.p12 .muted{color:var(--wf-muted)}
.p12-picker-tools,.p12-row-actions,.p12-offline-controls,.p12-audio-controls{display:flex;flex-wrap:wrap;gap:8px;align-items:center}
.p12-picker-tools input{min-width:200px}
.p12-scene-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(230px,1fr));gap:10px;margin-top:10px}
.p12-scene-card{display:grid;gap:4px;text-align:left;padding:14px;border:1px solid var(--wf-line);border-radius:var(--wf-r-md);background:var(--wf-card);color:var(--wf-ink);cursor:pointer;min-height:44px;box-shadow:var(--wf-shadow-1);transition:border-color var(--wf-dur-fast) var(--wf-ease),background var(--wf-dur-fast) var(--wf-ease),box-shadow var(--wf-dur-fast) var(--wf-ease)}
.p12-scene-card:hover{border-color:var(--wf-primary);background:var(--wf-primary-tint)}
.p12-scene-card.active{border-color:var(--wf-primary);background:var(--wf-primary-tint);box-shadow:0 0 0 3px rgba(80,125,97,.16)}
.p12-chip{display:inline-block;padding:3px 10px;border-radius:var(--wf-r-pill);background:var(--wf-primary-soft);color:var(--wf-primary-strong);font-size:12px;font-weight:600;margin-right:4px}
.p12-chip.test{background:var(--wf-warn-soft);color:var(--wf-warn)}
.p12-chip.warn{background:var(--wf-accent-soft);color:#7a4a1c}
.p12-lock-note{padding:10px 12px;border-radius:var(--wf-r-sm);border:1px dashed var(--wf-line-strong);background:var(--wf-card-soft);font-size:13px;color:var(--wf-ink-soft)}
.p12-stage-tabs{display:flex;flex-wrap:wrap;gap:4px;margin:12px 0;padding:5px;border:1px solid var(--wf-line);border-radius:var(--wf-r-pill);background:#eef3ec;width:fit-content;max-width:100%}
.p12-stage-tabs button{border-color:transparent;background:transparent;border-radius:var(--wf-r-pill);min-height:40px;padding:8px 16px;font-weight:600;color:var(--wf-ink-soft)}
.p12-stage-tabs button:hover:not(:disabled):not(.active){background:#fff;border-color:transparent;color:var(--wf-primary-strong)}
.p12-stage-tabs button.active{background:var(--wf-primary);border-color:var(--wf-primary);color:#fff}
.p12-dot{margin-left:4px}
.p12-prompt{font-weight:600}
.p12-masked{font-size:20px;line-height:1.5;letter-spacing:.2px;background:var(--wf-card);padding:14px 16px;border-radius:var(--wf-r-md);border:1px solid var(--wf-line);border-left:4px solid var(--wf-accent)}
.p12-answer-box{display:grid;gap:8px}
.p12-answer-box input{width:100%;max-width:520px}
.p12-hint{background:var(--wf-warn-soft);color:#6b4a12;padding:10px 12px;border-radius:var(--wf-r-sm);border:1px solid #ecd9b8}
.p12-reveal{display:grid;gap:10px;margin-top:8px}
.p12-verdict{font-weight:700;margin:0}
.p12-verdict.ok{color:var(--wf-primary-strong)}
.p12-verdict.bad{color:var(--wf-danger)}
.p12-full{font-size:19px;font-weight:600;margin:0}
.p12-media-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:12px}
.p12-media-card{border:1px solid var(--wf-line);border-radius:var(--wf-r-md);padding:14px;display:grid;gap:8px;background:var(--wf-card);min-width:0;box-shadow:var(--wf-shadow-1)}
.p12-media-head{display:flex;gap:6px;align-items:center;flex-wrap:wrap}
.p12-image-frame{overflow:hidden;border-radius:var(--wf-r-sm);max-height:280px;display:flex;align-items:center;justify-content:center;background:var(--wf-primary-tint)}
.p12-image-frame.crop-1-1{aspect-ratio:1/1}.p12-image-frame.crop-4-3{aspect-ratio:4/3}.p12-image-frame.crop-16-9{aspect-ratio:16/9}.p12-image-frame.crop-3-4{aspect-ratio:3/4}
.p12-image-frame img{max-width:100%;max-height:280px;display:block}
.p12-video-wrap{position:relative;background:#20372a;border-radius:var(--wf-r-sm);overflow:hidden;min-height:150px;display:flex;align-items:center;justify-content:center}
.p12-video-wrap video{width:100%;max-height:300px;display:block}
.p12-poster{color:#fff;padding:22px 14px;text-align:center;display:grid;gap:6px}
.p12-poster .muted{color:rgba(255,255,255,.78)}
.p12-subtitle{position:absolute;bottom:8px;left:8px;right:8px;text-align:center;background:rgba(32,55,42,.8);color:#fff;padding:4px 8px;border-radius:6px;font-size:13px}
.p12-placeholder{padding:28px;text-align:center;background:var(--wf-card-soft);border:1px dashed var(--wf-line-strong);border-radius:var(--wf-r-sm);color:var(--wf-muted)}
.p12-meta{font-size:12px;line-height:1.6;color:var(--wf-muted);border-top:1px dashed var(--wf-line);padding-top:8px;overflow-wrap:anywhere}
.p12-notice{background:var(--wf-primary-tint);border:1px solid var(--wf-line);padding:10px 12px;border-radius:var(--wf-r-sm);font-size:13px;color:var(--wf-ink-soft)}
.p12-warn{background:var(--wf-accent-soft);color:#7a4a1c;padding:10px 12px;border-radius:var(--wf-r-sm);font-size:13px;border:1px solid #f0dcc4}
.p12-record{border:1px dashed var(--wf-line-strong);border-radius:var(--wf-r-sm);padding:12px;background:var(--wf-card-soft)}
.p12-offline{display:grid;gap:10px;padding:16px;border:1px solid var(--wf-line);border-radius:var(--wf-r-lg);background:var(--wf-card);box-shadow:var(--wf-shadow-1)}
.p12-offline-controls label{display:flex;gap:6px;align-items:center;flex-wrap:wrap}
.p12-check{flex-direction:row!important}
.p12-offline-item{display:flex;justify-content:space-between;gap:10px;border-top:1px solid var(--wf-line);padding:10px 0;flex-wrap:wrap}
.p12-offline-list{max-height:300px;overflow:auto}
@media (max-width:640px){
  .p12-head{flex-direction:column;align-items:flex-start;gap:8px}
  .p12-picker-tools input{min-width:0;width:160px}
  .p12-media-grid{grid-template-columns:1fr}
  .p12-masked{font-size:17px}
  .p12-stage-tabs{width:100%}
  .p12-stage-tabs button{min-height:44px}
  .p12-audio-controls input[type=range]{width:100%}
}
@media (prefers-reduced-motion:reduce){
  .p12-scene-card{transition-duration:.01ms}
}
</style>
