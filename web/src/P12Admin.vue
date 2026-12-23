<script setup lang="ts">
import {computed,onMounted,onUnmounted,ref} from 'vue';
import {api,apiBlob,apiForm,why} from './api';

const props=defineProps<{role:string}>();
const STAGES=[{k:'understand',l:'理解'},{k:'recall',l:'回忆'},{k:'transfer',l:'迁移'},{k:'review',l:'复盘'}] as const;
type StageKey='understand'|'recall'|'transfer'|'review';
const canEdit=computed(()=>['content_editor','admin'].includes(props.role));
const canReview=computed(()=>['reviewer','admin'].includes(props.role));
const tab=ref<'assets'|'scenes'>('assets');
const busy=ref(false),msg=ref(''),err=ref('');
function begin(){busy.value=true;msg.value='';err.value=''}
function done(m:string){msg.value=m}
function fail(e:unknown){err.value=why(e)}
function stageSeed(){
  return {
    understand:{sentence:'',translation:'',answer:'',accepted_answers:'',prompt:'',hint:'',mask:''},
    recall:{sentence:'',translation:'',answer:'',accepted_answers:'',prompt:'',hint:'',mask:''},
    transfer:{sentence:'',translation:'',answer:'',accepted_answers:'',prompt:'',hint:'',mask:''},
    review:{sentence:'',translation:'',answer:'',accepted_answers:'',prompt:'',hint:'',mask:''},
  } as Record<StageKey,{sentence:string;translation:string;answer:string;accepted_answers:string;prompt:string;hint:string;mask:string}>;
}

/* ================= assets ================= */
const assets=ref<any[]>([]),selAsset=ref<any|null>(null),selVersion=ref<number>(1);
const previewUrl=ref(''),previewKind=ref('');
const upload=ref({file:null as File|null,title:'',origin:'existing_licensed',alt_text:'',language:'en',source:'',author:'',license:'',license_basis:'',attribution:'',duration_ms:'',subtitles:''});
const replaceFile=ref<File|null>(null),reviewNote=ref(''),revokeReason=ref('ok');
const meta=ref<any>({title:'',alt_text:'',language:'en',source:'',author:'',license:'',license_basis:'',attribution:'',origin:'existing_licensed',offline_ok:true,subtitlesText:''});
const crop=ref<any>({aspect:'1:1',x:50,y:50,zoom:1});
const selVersionObj=computed(()=>selAsset.value?.versions?.find((v:any)=>v.version===selVersion.value)||null);

function revokePreview(){if(previewUrl.value){URL.revokeObjectURL(previewUrl.value);previewUrl.value=''}}
async function refreshPreview(){
  revokePreview();const a=selAsset.value;if(!a)return;
  const v=a.versions?.find((x:any)=>x.version===selVersion.value)||a.current;
  previewKind.value=v.type;
  try{const r=await apiBlob(v.url);previewUrl.value=URL.createObjectURL(r.blob)}catch(e){err.value='预览失败：'+why(e)}
}
function selectAsset(a:any){selAsset.value=a;selVersion.value=a.current_version;err.value='';fillMeta();void refreshPreview()}
function fillMeta(){
  const a=selAsset.value,v=selVersionObj.value;if(!a||!v)return;
  meta.value={title:a.title,alt_text:v.alt_text||'',language:v.language||'en',source:v.source||'',author:v.author||'',license:v.license||'',
    license_basis:v.license_basis||'',attribution:v.attribution||'',origin:v.origin||'existing_licensed',offline_ok:!!v.offline_ok,
    subtitlesText:v.subtitles?.length?JSON.stringify(v.subtitles):''};
  crop.value={aspect:v.crop_preview?.aspect||'1:1',x:v.crop_preview?.x??50,y:v.crop_preview?.y??50,zoom:v.crop_preview?.zoom??1};
}
function fileOf(e:Event):File|null{return (e.target as HTMLInputElement).files?.[0]||null}
function onUploadFile(e:Event){upload.value.file=fileOf(e)}
function onReplaceFile(e:Event){replaceFile.value=fileOf(e)}
async function loadAssets(){
  try{const r=await api<{items:any[]}>('/p12/admin/assets');assets.value=r.items;
    if(selAsset.value){const fresh=r.items.find(a=>a.asset_id===selAsset.value.asset_id);if(fresh){selAsset.value=fresh;fillMeta();void refreshPreview()}}
  }catch(e){fail(e)}
}
async function submitUpload(){
  if(!upload.value.file){err.value='请选择要上传的图片、音频或视频文件。';return}
  begin();
  try{
    const f=new FormData();f.append('file',upload.value.file);
    const u=upload.value;
    for(const [k,v] of Object.entries({title:u.title,origin:u.origin,alt_text:u.alt_text,language:u.language,source:u.source,author:u.author,license:u.license,license_basis:u.license_basis,attribution:u.attribution,subtitles:u.subtitles})) if(v)f.append(k,String(v));
    if(u.duration_ms)f.append('duration_ms',u.duration_ms);
    const a=await apiForm<any>('/p12/admin/assets','POST',f);
    done(`已上传资源 ${a.asset_id} v${a.current.version}（状态：待审核）。`);
    upload.value={file:null,title:'',origin:'existing_licensed',alt_text:'',language:'en',source:'',author:'',license:'',license_basis:'',attribution:'',duration_ms:'',subtitles:''};
    await loadAssets();selectAsset(a);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function saveMeta(){
  const a=selAsset.value,v=selVersionObj.value;if(!a||!v)return;begin();
  try{
    let subs:any=null;
    if(meta.value.subtitlesText.trim()){try{subs=JSON.parse(meta.value.subtitlesText)}catch{throw Error('字幕必须是 JSON 数组，例如 [{"start_ms":0,"end_ms":1000,"text":"..."}]')}}
    const body:any={title:meta.value.title,alt_text:meta.value.alt_text,language:meta.value.language,source:meta.value.source,author:meta.value.author,
      license:meta.value.license,license_basis:meta.value.license_basis,attribution:meta.value.attribution,origin:meta.value.origin,offline_ok:meta.value.offline_ok};
    if(subs!==null)body.subtitles=subs;
    const r=await api<any>(`/p12/admin/assets/${a.asset_id}/versions/${v.version}`,'PATCH',body);
    done('资源元数据已保存；若已通过审核，将回到待审核状态要求复审。');await loadAssets();selectAsset(r);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function saveCrop(){
  const a=selAsset.value,v=selVersionObj.value;if(!a||!v)return;begin();
  try{
    const r=await api<any>(`/p12/admin/assets/${a.asset_id}/versions/${v.version}`,'PATCH',{crop_preview:crop.value});
    done(`裁切预览已保存（${crop.value.aspect}，缩放 ${crop.value.zoom}×）。`);await loadAssets();selectAsset(r);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function replaceVersion(){
  const a=selAsset.value;if(!a)return;
  if(!replaceFile.value){err.value='请选择替换文件。';return}
  begin();
  try{
    const f=new FormData();f.append('file',replaceFile.value);f.append('alt_text',meta.value.alt_text||'');f.append('license',meta.value.license||'');f.append('license_basis',meta.value.license_basis||'');
    if(meta.value.subtitlesText.trim())f.append('subtitles',meta.value.subtitlesText);
    const r=await apiForm<any>(`/p12/admin/assets/${a.asset_id}/replace`,'POST',f);
    replaceFile.value=null;done(`已替换为新版本 v${r.current_version}（待审核）；旧版本文件保留供回滚。`);await loadAssets();selectAsset(r);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function reviewAsset(decision:'approve'|'reject'){
  const a=selAsset.value;if(!a)return;begin();
  try{
    const r=await api<any>(`/p12/admin/assets/${a.asset_id}/versions/${selVersion.value}/review`,'POST',{decision,note:reviewNote.value});
    reviewNote.value='';done(decision==='approve'?`v${selVersion.value} 已通过审核。`:`v${selVersion.value} 已退回。`);await loadAssets();selectAsset(r);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function assetAction(kind:'revoke-license'|'withdraw'){
  const a=selAsset.value;if(!a)return;begin();
  try{
    const r=await api<any>(`/p12/admin/assets/${a.asset_id}/${kind}`,'POST',{reason:revokeReason.value});
    done(kind==='revoke-license'?'许可已撤销；学习端立即停止展示该媒体，且所有回滚/发布都会拒绝重新发布它。':'资源已下架；发布/回滚检查将阻止继续使用。');
    await loadAssets();selectAsset(r);
  }catch(e){fail(e)}finally{busy.value=false}
}

/* ================= scenes ================= */
const scenes=ref<any[]>([]),selScene=ref<any|null>(null);
const newScene=ref({scene_id:'',title:'',word:'',sense_id:'',meaning_zh:'',stages:stageSeed()});
const editScene=ref<any>({title:'',word:'',sense_id:'',meaning_zh:'',stages:stageSeed()});
const bindForm=ref<any>({stage:'understand',role:'image',asset_id:'',asset_version:1,start_ms:'',end_ms:''});
const actionReason=ref('');const versions=ref<any[]>([]);const diffFrom=ref<number>(1),diffTo=ref<number>(1),diff=ref<any|null>(null);
const bindingAssets=computed(()=>assets.value.filter(a=>a.type===bindForm.value.role&&!a.license_revoked&&!a.withdrawn));
const bindAsset=computed(()=>assets.value.find(a=>a.asset_id===bindForm.value.asset_id)||null);
const bindVersions=computed(()=>bindAsset.value?.versions?.filter((v:any)=>v.review_status==='approved')||[]);

function stagesToForm(stages:any){const out=stageSeed();for(const s of STAGES){const v=stages?.[s.k]||{};out[s.k]={sentence:v.sentence||'',translation:v.translation||'',answer:v.answer||'',accepted_answers:(v.accepted_answers||[]).filter((x:string)=>x!==v.answer).join('；'),prompt:v.prompt||'',hint:v.hint||'',mask:v.mask||''}}return out}
function formToStages(form:any){const out:any={};for(const s of STAGES){const v=form[s.k];if(!v.sentence.trim()||!v.translation.trim()||!v.answer.trim()||!v.prompt.trim())throw Error(`阶段「${s.l}」需要完整填写例句、翻译、答案和题干。`);out[s.k]={sentence:v.sentence,translation:v.translation,answer:v.answer,accepted_answers:v.accepted_answers?String(v.accepted_answers).split(/[；;,\n]/).map(x=>x.trim()).filter(Boolean):[],prompt:v.prompt,hint:v.hint,mask:v.mask}}return out}
async function loadScenes(){
  try{const r=await api<{items:any[]}>('/p12/admin/scenes');scenes.value=r.items;
    if(selScene.value){const fresh=r.items.find(s=>s.id===selScene.value.id);if(fresh){selScene.value=fresh;fillSceneEdit(fresh)}}
  }catch(e){fail(e)}
}
function fillSceneEdit(s:any){editScene.value={title:s.title,word:s.word,sense_id:s.sense_id,meaning_zh:s.meaning_zh,stages:stagesToForm(s.stages)}}
async function selectScene(id:string){
  busy.value=true;err.value='';selScene.value=null;versions.value=[];diff.value=null;
  try{const s=await api<any>(`/p12/admin/scenes/${id}`);selScene.value=s;fillSceneEdit(s);
    const v=await api<{items:any[]}>(`/p12/admin/scenes/${id}/versions`);versions.value=v.items;
    diffFrom.value=v.items.length?v.items[v.items.length-1].version:1;diffTo.value=v.items.length?v.items[0].version:1;diff.value=null;
    await loadAssets();
  }catch(e){fail(e)}finally{busy.value=false}
}
async function createScene(){
  begin();
  try{
    const body:any={title:newScene.value.title,word:newScene.value.word,sense_id:newScene.value.sense_id,meaning_zh:newScene.value.meaning_zh,stages:formToStages(newScene.value.stages)};
    if(newScene.value.scene_id.trim())body.scene_id=newScene.value.scene_id.trim();
    const r=await api<any>('/p12/admin/scenes','POST',body);
    done(`草稿场景 ${r.id} 已创建。`);newScene.value={scene_id:'',title:'',word:'',sense_id:'',meaning_zh:'',stages:stageSeed()};
    await loadScenes();await selectScene(r.id);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function saveScene(){
  const s=selScene.value;if(!s)return;begin();
  try{
    const body:any={revision:s.revision,title:editScene.value.title,word:editScene.value.word,sense_id:editScene.value.sense_id,meaning_zh:editScene.value.meaning_zh,stages:formToStages(editScene.value.stages)};
    const r=await api<any>(`/p12/admin/scenes/${s.id}`,'PATCH',body);
    done('场景草稿已保存；已发布旧版本在学习端保持可见，修改例句后需重新绑定/复审受影响媒体。');
    await loadScenes();await selectScene(r.id);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function sceneAction(action:'submit'|'approve'|'reject'|'publish'|'unpublish'){
  const s=selScene.value;if(!s)return;begin();
  try{
    const body:any={revision:s.revision};if(action!=='submit')body.reason=actionReason.value;
    if(action==='approve'&&!body.reason)body.reason='审核通过';
    const r=await api<any>(`/p12/admin/scenes/${s.id}/${action}`,'POST',body);
    actionReason.value='';done(`场景 ${r.id}：${r.status}（发布版本 ${r.active_version??'无'}）。`);
    await loadScenes();await selectScene(r.id);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function addBinding(){
  const s=selScene.value;if(!s)return;begin();
  try{
    const body:any={revision:s.revision,stage:bindForm.value.stage,role:bindForm.value.role,asset_id:bindForm.value.asset_id,asset_version:Number(bindForm.value.asset_version)};
    if(bindForm.value.role==='video'){body.start_ms=Number(bindForm.value.start_ms);body.end_ms=Number(bindForm.value.end_ms)}
    const r=await api<any>(`/p12/admin/scenes/${s.id}/bindings`,'POST',body);
    done('媒体已绑定到该阶段当前句子的指纹。');bindForm.value={...bindForm.value,asset_id:'',asset_version:1,start_ms:'',end_ms:''};
    await loadScenes();await selectScene(r.id);
  }catch(e){fail(e)}finally{busy.value=false}
}
async function removeBinding(b:any){
  const s=selScene.value;if(!s)return;begin();
  try{const r=await api<any>(`/p12/admin/scenes/${s.id}/bindings/${b.binding_id}?revision=${s.revision}`,'DELETE');done('已移除绑定。');await loadScenes();await selectScene(r.id)}catch(e){fail(e)}finally{busy.value=false}
}
async function moveBinding(b:any,dir:-1|1){
  const s=selScene.value;if(!s)return;
  const siblings=s.bindings.filter((x:any)=>x.stage===b.stage&&x.role===b.role).sort((x:any,y:any)=>x.order-y.order);
  const i=siblings.findIndex((x:any)=>x.binding_id===b.binding_id),j=i+dir;if(j<0||j>=siblings.length)return;
  [siblings[i],siblings[j]]=[siblings[j],siblings[i]];
  begin();
  try{const r=await api<any>(`/p12/admin/scenes/${s.id}/bindings/reorder`,'POST',{revision:s.revision,stage:b.stage,role:b.role,ordered_ids:siblings.map((x:any)=>x.binding_id)});done('绑定排序已更新。');await loadScenes();await selectScene(r.id)}catch(e){fail(e)}finally{busy.value=false}
}
async function loadVersions(){const s=selScene.value;if(!s)return;try{const v=await api<{items:any[]}>(`/p12/admin/scenes/${s.id}/versions`);versions.value=v.items}catch(e){fail(e)}}
async function runDiff(){
  const s=selScene.value;if(!s)return;begin();
  try{diff.value=await api<any>(`/p12/admin/scenes/${s.id}/diff?from=${diffFrom.value}&to=${diffTo.value}`)}catch(e){fail(e)}finally{busy.value=false}
}
async function rollback(version:number){
  const s=selScene.value;if(!s)return;begin();
  try{
    const r=await api<any>(`/p12/admin/scenes/${s.id}/rollback/${version}`,'POST',{revision:s.revision,reason:actionReason.value||`回滚到 v${version}`});
    done(`已回滚到 v${version}，生成新的不可变发布版本 v${r.active_version}。`);actionReason.value='';
    await loadScenes();await selectScene(r.id);
  }catch(e){fail(e)}finally{busy.value=false}
}
onMounted(()=>{void loadAssets();void loadScenes()});
onUnmounted(revokePreview);
</script>

<template>
<section class="box p12-admin" data-testid="p12-admin">
  <div class="row between">
    <div><p class="eyebrow">P12 MEDIA STUDIO</p><h2>语境资源与发布工作流</h2>
      <p class="muted">上传 → 审核 → 绑定到阶段句子 → 场景审核 → 发布；支持替换版本、版本差异、回滚与下架。服务端校验真实文件类型、大小、解码、路径、权限与许可。</p></div>
    <div class="p12a-tabs"><button :class="{active:tab==='assets'}" data-testid="p12a-tab-assets" @click="tab='assets'">媒体资源</button>
      <button :class="{active:tab==='scenes'}" data-testid="p12a-tab-scenes" @click="tab='scenes'">场景与版本</button></div>
  </div>
  <p v-if="msg" class="p12a-ok" data-testid="p12a-msg">{{msg}}</p>
  <p v-if="err" class="alert" role="alert" data-testid="p12a-err">{{err}}</p>

  <!-- ================= ASSETS ================= -->
  <template v-if="tab==='assets'">
    <div class="p12a-grid">
      <div class="p12a-panel">
        <h3>1. 添加资源（草稿）</h3>
        <label>文件（JPG/PNG/WEBP、WAV/MP3/OGG、MP4/WEBM）<input type="file" data-testid="p12a-upload-file" @change="onUploadFile"></label>
        <label>标题<input v-model="upload.title" data-testid="p12a-upload-title" maxlength="160"></label>
        <label>内容来源<select v-model="upload.origin" data-testid="p12a-upload-origin">
          <option value="existing_licensed">已有授权素材</option><option value="self_authored_test">项目自有测试素材</option><option value="model_generated">模型/回放生成（需说明）</option>
        </select></label>
        <label>替代文本（图片必填）<input v-model="upload.alt_text" data-testid="p12a-upload-alt" maxlength="300"></label>
        <label>来源<input v-model="upload.source" data-testid="p12a-upload-source" placeholder="https://… 或 local://…"></label>
        <label>作者<input v-model="upload.author" data-testid="p12a-upload-author"></label>
        <label>许可证<input v-model="upload.license" data-testid="p12a-upload-license" placeholder="CC BY-SA 4.0 / CC0-1.0 …"></label>
        <label>授权依据<input v-model="upload.license_basis" data-testid="p12a-upload-basis"></label>
        <label>署名<input v-model="upload.attribution"></label>
        <label>视频时长(ms)<input v-model="upload.duration_ms" type="number" min="0" placeholder="可选，用于片段范围校验"></label>
        <label>字幕 JSON（可选）<textarea v-model="upload.subtitles" rows="2" placeholder='[{"start_ms":0,"end_ms":1000,"text":"..."}]'></textarea></label>
        <button class="primary" data-testid="p12a-upload-submit" :disabled="busy||!canEdit" @click="submitUpload">上传为待审核草稿</button>
        <p v-if="!canEdit" class="muted">当前角色只能查看，不能上传。</p>
      </div>

      <div class="p12a-panel">
        <h3>资源列表 <button @click="loadAssets">刷新</button></h3>
        <div class="p12a-list" data-testid="p12a-asset-list">
          <button v-for="a in assets" :key="a.asset_id" class="p12a-item" :class="{active:selAsset?.asset_id===a.asset_id}" :data-asset="a.asset_id" @click="selectAsset(a)">
            <b>{{a.title}}</b><span class="p12-chip">{{a.type}}</span>
            <span class="p12-chip">{{a.asset_id}} v{{a.current_version}}</span>
            <span class="p12-chip" :class="{warn:a.current.review_status!=='approved'||a.license_revoked||a.withdrawn}">{{a.license_revoked?'许可已撤销':a.withdrawn?'已下架':a.current.review_status}}</span>
          </button>
          <p v-if="!assets.length" class="empty">还没有资源。</p>
        </div>
      </div>

      <div v-if="selAsset" class="p12a-panel p12a-wide" data-testid="p12a-asset-detail">
        <h3>2. 预览、替换、裁切预览与审核：{{selAsset.title}}</h3>
        <div class="p12a-row">
          <label>版本<select v-model.number="selVersion" @change="fillMeta();refreshPreview()">
            <option v-for="v in selAsset.versions" :key="v.version" :value="v.version">v{{v.version}} · {{v.review_status}} {{v.version===selAsset.current_version?'（当前）':''}}</option>
          </select></label>
          <span v-if="selVersionObj" class="p12-chip">{{selVersionObj.mime}} · {{(selVersionObj.size/1024).toFixed(1)}} KB · {{selVersionObj.sha256.slice(0,12)}}…</span>
          <span v-if="selVersionObj?.review_status" class="p12-chip" :class="{warn:selVersionObj.review_status!=='approved'}">{{selVersionObj.review_status}}</span>
        </div>
        <div class="p12a-preview">
          <img v-if="previewUrl&&previewKind==='image'" :src="previewUrl" :alt="meta.alt_text||selAsset.title" style="max-width:100%;max-height:240px">
          <audio v-else-if="previewUrl&&previewKind==='audio'" :src="previewUrl" controls></audio>
          <video v-else-if="previewUrl&&previewKind==='video'" :src="previewUrl" controls playsinline style="max-width:100%;max-height:260px"></video>
          <p v-else class="muted">选择版本后在此预览。</p>
        </div>
        <div v-if="selAsset.license_revoked" class="alert">许可已撤销：{{selAsset.license_revoked_reason}}（学习端不展示，发布/回滚均被拒绝）</div>
        <div v-if="selAsset.withdrawn" class="alert">资源已下架：{{selAsset.withdrawn_reason}}</div>
        <ul v-if="selVersionObj?.issues?.length" class="p12a-issues"><li v-for="(i,idx) in selVersionObj.issues" :key="idx">{{i.code}}：{{i.message}}</li></ul>
        <div class="p12a-form2">
          <label>标题<input v-model="meta.title"></label>
          <label>替代文本<input v-model="meta.alt_text"></label>
          <label>来源<input v-model="meta.source"></label>
          <label>作者<input v-model="meta.author"></label>
          <label>许可证<input v-model="meta.license"></label>
          <label>授权依据<input v-model="meta.license_basis"></label>
          <label>署名<input v-model="meta.attribution"></label>
          <label>内容来源<select v-model="meta.origin"><option value="existing_licensed">已有授权素材</option><option value="self_authored_test">项目自有测试素材</option><option value="model_generated">模型/回放生成</option></select></label>
          <label class="p12-check"><input v-model="meta.offline_ok" type="checkbox"> 允许离线下载</label>
          <label class="p12a-span">字幕 JSON<textarea v-model="meta.subtitlesText" rows="2" data-testid="p12a-subtitles"></textarea></label>
        </div>
        <div class="p12a-row">
          <button data-testid="p12a-save-meta" :disabled="busy||!canEdit" @click="saveMeta">保存元数据/字幕</button>
          <label>裁切宽高比<select v-model="crop.aspect"><option>1:1</option><option>4:3</option><option>16:9</option><option>3:4</option></select></label>
          <label>X%<input v-model.number="crop.x" type="number" min="0" max="100" style="width:70px"></label>
          <label>Y%<input v-model.number="crop.y" type="number" min="0" max="100" style="width:70px"></label>
          <label>缩放<input v-model.number="crop.zoom" type="number" min="1" max="3" step="0.1" style="width:70px"></label>
          <button data-testid="p12a-save-crop" :disabled="busy||!canEdit" @click="saveCrop">保存裁切预览参数</button>
        </div>
        <div class="p12a-row">
          <input type="file" data-testid="p12a-replace-file" @change="onReplaceFile">
          <button data-testid="p12a-replace-submit" :disabled="busy||!canEdit" @click="replaceVersion">替换为新版本（保留旧版本）</button>
        </div>
        <div v-if="canReview" class="p12a-row">
          <input v-model="reviewNote" data-testid="p12a-review-note" placeholder="审核备注 / 退回原因">
          <button class="primary" data-testid="p12a-approve" :disabled="busy||selVersion!==selAsset.current_version" @click="reviewAsset('approve')">通过审核</button>
          <button data-testid="p12a-reject" :disabled="busy||selVersion!==selAsset.current_version" @click="reviewAsset('reject')">退回</button>
        </div>
        <div v-if="canReview" class="p12a-row">
          <input v-model="revokeReason" data-testid="p12a-revoke-reason" placeholder="撤销许可/下架原因">
          <button data-testid="p12a-revoke" :disabled="busy" @click="assetAction('revoke-license')">撤销许可</button>
          <button data-testid="p12a-withdraw" :disabled="busy" @click="assetAction('withdraw')">下架资源</button>
        </div>
        <p class="muted">支持图片/音频/视频上传、替换、预览、裁切预览与版本审核；草稿、未审核、已撤销许可或已下架资源不能进入学习端。</p>
      </div>
    </div>
  </template>

  <!-- ================= SCENES ================= -->
  <template v-else>
    <div class="p12a-grid">
      <div class="p12a-panel">
        <h3>场景列表 <button @click="loadScenes">刷新</button></h3>
        <div class="p12a-list" data-testid="p12a-scene-list">
          <button v-for="s in scenes" :key="s.id" class="p12a-item" :class="{active:selScene?.id===s.id}" :data-scene="s.id" @click="selectScene(s.id)">
            <b>{{s.title}}</b><span class="p12-chip">{{s.word}}</span><span class="p12-chip">{{s.status}}</span>
            <span class="p12-chip">v{{s.active_version??'—'}}</span>
          </button>
          <p v-if="!scenes.length" class="empty">还没有 P12 场景。</p>
        </div>
      </div>

      <div class="p12a-panel" v-if="canEdit">
        <h3>新建场景草稿（四阶段）</h3>
        <label>场景 ID（可选，小写字母/数字/连字符）<input v-model="newScene.scene_id" data-testid="p12a-new-id" placeholder="例如 s-wind-usb"></label>
        <label>标题<input v-model="newScene.title" data-testid="p12a-new-title"></label>
        <label>词头<input v-model="newScene.word" data-testid="p12a-new-word"></label>
        <label>义项 ID（不同义项必须区分）<input v-model="newScene.sense_id" data-testid="p12a-new-sense" placeholder="例如 wind_air_strong / wind_twist_cable"></label>
        <label>中文释义<input v-model="newScene.meaning_zh" data-testid="p12a-new-meaning"></label>
        <div v-for="s in STAGES" :key="s.k" class="p12a-stage">
          <b>{{s.l}}（{{s.k}}）</b>
          <input v-model="newScene.stages[s.k].sentence" :data-testid="'p12a-new-'+s.k+'-sentence'" placeholder="英文例句（唯一指纹）">
          <input v-model="newScene.stages[s.k].translation" :data-testid="'p12a-new-'+s.k+'-translation'" placeholder="中文翻译">
          <input v-model="newScene.stages[s.k].answer" :data-testid="'p12a-new-'+s.k+'-answer'" placeholder="标准答案">
          <input v-model="newScene.stages[s.k].accepted_answers" placeholder="其他可接受答案（；分隔）">
          <input v-model="newScene.stages[s.k].prompt" :data-testid="'p12a-new-'+s.k+'-prompt'" placeholder="题干">
          <input v-model="newScene.stages[s.k].hint" placeholder="提示（可选）">
          <input v-model="newScene.stages[s.k].mask" placeholder="答题前遮盖的目标文本（可选）">
        </div>
        <button class="primary" data-testid="p12a-new-submit" :disabled="busy" @click="createScene">创建草稿</button>
      </div>

      <div v-if="selScene" class="p12a-panel p12a-wide" data-testid="p12a-scene-detail">
        <div class="row between">
          <h3>场景：{{selScene.id}} · 状态 {{selScene.status}} · 修订 {{selScene.revision}} · 当前发布 v{{selScene.active_version??'—'}}</h3>
          <button @click="selectScene(selScene.id)">刷新详情</button>
        </div>
        <p v-if="selScene.publish_checks?.length" class="alert" data-testid="p12a-checks"><b>发布前检查未通过（{{selScene.publish_checks.length}} 项）：</b>
          <span v-for="(i,idx) in selScene.publish_checks" :key="idx"> [{{i.code}}] {{i.message || i.code}}；</span></p>
        <p v-else class="p12a-ok" data-testid="p12a-checks">发布前检查通过：格式、授权、审核状态、句子指纹与文件完整性均有效。</p>

        <h4>场景内容（编辑会生成草稿，旧发布版本在学习端继续可见）</h4>
        <div class="p12a-form2">
          <label>标题<input v-model="editScene.title" :disabled="!canEdit"></label>
          <label>词头<input v-model="editScene.word" :disabled="!canEdit"></label>
          <label>义项 ID<input v-model="editScene.sense_id" :disabled="!canEdit"></label>
          <label>中文释义<input v-model="editScene.meaning_zh" :disabled="!canEdit"></label>
        </div>
        <div v-for="s in STAGES" :key="s.k" class="p12a-stage">
          <b>{{s.l}}（{{s.k}}） · 句子指纹 {{selScene.stage_fps?.[s.k]}}</b>
          <input v-model="editScene.stages[s.k].sentence" :disabled="!canEdit" placeholder="英文例句">
          <input v-model="editScene.stages[s.k].translation" :disabled="!canEdit" placeholder="中文翻译">
          <input v-model="editScene.stages[s.k].answer" :disabled="!canEdit" placeholder="标准答案">
          <input v-model="editScene.stages[s.k].accepted_answers" :disabled="!canEdit" placeholder="其他可接受答案（；分隔）">
          <input v-model="editScene.stages[s.k].prompt" :disabled="!canEdit" placeholder="题干">
          <input v-model="editScene.stages[s.k].hint" :disabled="!canEdit" placeholder="提示">
          <input v-model="editScene.stages[s.k].mask" :disabled="!canEdit" placeholder="答题前遮盖文本">
        </div>
        <button data-testid="p12a-save-scene" :disabled="busy||!canEdit" @click="saveScene">保存场景草稿</button>

        <h4>阶段媒体绑定（逐阶段、逐句子指纹）</h4>
        <div class="p12a-bindings" data-testid="p12a-bindings">
          <div v-if="!selScene.bindings?.length" class="muted">尚未绑定媒体（允许纯文字回退）。</div>
          <div v-for="b in selScene.bindings" :key="b.binding_id" class="p12a-binding" :data-binding="b.binding_id">
            <span class="p12-chip">{{b.stage}}</span><span class="p12-chip">{{b.role}}</span>
            <b>{{b.asset_id}}@v{{b.asset_version}}</b>
            <span class="muted">order {{b.order}} · fp {{b.sentence_fp}}<template v-if="b.role==='video'"> · {{b.start_ms}}–{{b.end_ms}}ms</template></span>
            <span class="p12-chip" :class="{warn:b._state?.state!=='ok'}" :title="b._state?.message">{{b._state?.state||'unknown'}}</span>
            <span v-if="b._state?.message" class="p12a-warn">{{b._state.message}}</span>
            <span class="p12a-row">
              <button :disabled="busy||!canEdit" @click="moveBinding(b,-1)">上移</button>
              <button :disabled="busy||!canEdit" @click="moveBinding(b,1)">下移</button>
              <button :disabled="busy||!canEdit" @click="removeBinding(b)">移除</button>
            </span>
          </div>
        </div>
        <div v-if="canEdit" class="p12a-row" data-testid="p12a-bind-form">
          <label>阶段<select v-model="bindForm.stage"><option v-for="s in STAGES" :key="s.k" :value="s.k">{{s.l}}</option></select></label>
          <label>角色<select v-model="bindForm.role" data-testid="p12a-bind-role"><option value="image">image</option><option value="audio">audio</option><option value="video">video</option></select></label>
          <label>已审核资源<select v-model="bindForm.asset_id" data-testid="p12a-bind-asset"><option value="">请选择</option><option v-for="a in bindingAssets" :key="a.asset_id" :value="a.asset_id">{{a.title}}（{{a.asset_id}}）</option></select></label>
          <label>已审核版本<select v-model.number="bindForm.asset_version" data-testid="p12a-bind-version"><option v-for="v in bindVersions" :key="v.version" :value="v.version">v{{v.version}}</option></select></label>
          <template v-if="bindForm.role==='video'"><label>start ms<input v-model="bindForm.start_ms" type="number" style="width:90px"></label><label>end ms<input v-model="bindForm.end_ms" type="number" style="width:90px"></label></template>
          <button data-testid="p12a-bind-submit" :disabled="busy||!bindForm.asset_id" @click="addBinding">绑定到当前阶段句子</button>
        </div>

        <h4>审核与发布</h4>
        <div class="p12a-row">
          <input v-model="actionReason" data-testid="p12a-action-reason" placeholder="原因（退回/下架/回滚必填）">
          <button data-testid="p12a-submit" :disabled="busy||!canEdit" @click="sceneAction('submit')">提交审核</button>
          <button class="primary" data-testid="p12a-scene-approve" :disabled="busy||!canReview" @click="sceneAction('approve')">审核通过</button>
          <button data-testid="p12a-scene-reject" :disabled="busy||!canReview" @click="sceneAction('reject')">退回</button>
          <button class="primary" data-testid="p12a-publish" :disabled="busy||!canReview" @click="sceneAction('publish')">发布</button>
          <button data-testid="p12a-unpublish" :disabled="busy||!canReview" @click="sceneAction('unpublish')">下架</button>
        </div>

        <h4>发布版本、差异与回滚</h4>
        <div class="p12a-row">
          <button @click="loadVersions">刷新版本</button>
          <label>从 v<input v-model.number="diffFrom" type="number" min="1" style="width:70px"></label>
          <label>到 v<input v-model.number="diffTo" type="number" min="1" style="width:70px"></label>
          <button data-testid="p12a-diff" :disabled="busy" @click="runDiff">查看版本差异</button>
        </div>
        <div data-testid="p12a-versions">
          <div v-for="v in versions" :key="v.version" class="p12a-binding">
            <b>v{{v.version}}</b><span v-if="v.active" class="p12-chip">当前发布</span>
            <span v-if="v.restored_from" class="p12-chip">恢复自 v{{v.restored_from}}</span>
            <span class="muted">{{v.at}} · 绑定 {{v.bindings}} 项 · {{v.reason}}</span>
            <button :data-testid="'p12a-rollback-'+v.version" :disabled="busy||!canReview" @click="rollback(v.version)">回滚到此版本</button>
          </div>
          <p v-if="!versions.length" class="muted">尚无发布版本。</p>
        </div>
        <div v-if="diff" data-testid="p12a-diff-result">
          <h4>版本差异 v{{diff.from}} → v{{diff.to}}（{{diff.changes.length}} 项）</h4>
          <ul><li v-for="(c,idx) in diff.changes" :key="idx"><b>{{c.field}}</b>：{{JSON.stringify(c.from)}} → {{JSON.stringify(c.to)}}</li>
            <li v-if="!diff.changes.length">两个版本内容与绑定完全一致。</li></ul>
        </div>
        <p class="muted">版本不可变；回滚会生成新版本号，且必须重新通过格式、授权、审核与句子匹配检查。许可已撤销的资源不会被回滚重新发布。</p>
      </div>
    </div>
  </template>
</section>
</template>

<style scoped>
.p12-admin{display:grid;gap:12px;margin-top:16px}
.p12a-tabs{display:flex;gap:8px}
.p12a-tabs button.active{background:#1d2a3a;color:#fff}
.p12a-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(280px,1fr));gap:12px;align-items:start}
.p12a-panel{border:1px solid #ddd8cf;border-radius:12px;padding:12px;display:grid;gap:8px;background:#fff;min-width:0}
.p12a-wide{grid-column:1/-1}
.p12a-panel label{display:grid;gap:4px;font-size:13px}
.p12a-panel input,.p12a-panel select,.p12a-panel textarea{max-width:100%}
.p12a-row{display:flex;flex-wrap:wrap;gap:8px;align-items:center}
.p12a-row label{display:flex;gap:4px;align-items:center}
.p12a-list{display:grid;gap:6px;max-height:360px;overflow:auto}
.p12a-item{display:flex;flex-wrap:wrap;gap:4px;text-align:left;padding:8px;border:1px solid #e2e5e9;border-radius:8px;background:#fafbfc;cursor:pointer;align-items:center}
.p12a-item.active{border-color:#1d2a3a;background:#eef2f7}
.p12a-form2{display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:8px}
.p12a-span{grid-column:1/-1}
.p12a-stage{display:grid;grid-template-columns:repeat(auto-fit,minmax(190px,1fr));gap:6px;border:1px dashed #d9dee3;border-radius:8px;padding:8px}
.p12a-stage b{grid-column:1/-1}
.p12a-preview{padding:8px;background:#f5f6f8;border-radius:10px;display:flex;justify-content:center}
.p12a-binding{display:flex;flex-wrap:wrap;gap:6px;align-items:center;border-top:1px solid #eee;padding:6px 0}
.p12a-ok{background:#e8f6ed;color:#146c2e;padding:8px 10px;border-radius:8px}
.p12a-warn{background:#fff4e5;color:#7a4100;padding:2px 6px;border-radius:6px;font-size:12px}
.p12a-issues{font-size:12px;color:#8a2c00}
.p12-chip{display:inline-block;padding:2px 7px;border-radius:999px;background:#eef1f5;font-size:12px}
.p12-chip.warn{background:#ffe5d9;color:#8a2c00}
@media (max-width:640px){.p12a-grid{grid-template-columns:1fr}.p12a-panel input,.p12a-panel select{width:100%}}
</style>