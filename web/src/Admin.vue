<script setup lang="ts">
import {computed,ref,onMounted,watch} from 'vue';
import {api,identity,why} from './api';
import {fields,states,roles} from './types';
import type {AdminScene,Content,State,Role} from './types';
import P12Admin from './P12Admin.vue';
import P13Admin from './P13Admin.vue';
import P14Admin from './P14Admin.vue';
const keys=Object.keys(fields) as (keyof typeof fields)[];
const blank=()=>Object.fromEntries(keys.map(k=>[k,''])) as unknown as Content;
const page=ref(0),total=ref(0),search=ref(''),query=ref(''),filter=ref(''),items=ref<AdminScene[]>([]),active=ref<AdminScene|null>(null),form=ref<Content>(blank()),creating=ref(false);
const busy=ref(false),loading=ref(false),err=ref(''),ok=ref(''),listError=ref(''),detailsError=ref(''),detailsLoading=ref(false),reason=ref(''),version=ref(0),action=ref('');
const versions=ref<{version:number;published_at:string}[]>([]),audits=ref<{id:number;action:string;actor_id:string;created_at:string;reason?:string}[]>([]);
const reader=computed(()=>['reviewer','admin'].includes(identity.value?.role||'')),writer=computed(()=>['content_editor','admin'].includes(identity.value?.role||''));
const own=computed(()=>active.value&&String(active.value.author_id)===String(identity.value?.id)),editable=computed(()=>writer.value&&(creating.value||active.value&&['draft','rejected','published'].includes(active.value.status)&&(own.value||identity.value?.role==='admin'||active.value.status==='published')));
let seq=0,detailSeq=0;
async function list(){const n=++seq;loading.value=true;listError.value='';
 try{const p=new URLSearchParams({limit:'20',offset:String(page.value*20),q:query.value});if(filter.value)p.set('status',filter.value);
 const r=await api<{items:AdminScene[];total:number}>('/admin/scenes?'+p);
 if(n===seq){items.value=r.items;total.value=r.total}
 }catch(e){if(n===seq){items.value=[];listError.value=why(e)}}finally{if(n===seq)loading.value=false}}
function reset(){reason.value='';action.value='';version.value=0;ok.value='';err.value='';detailsError.value='';}
function open(s:AdminScene){active.value=s;form.value={...s.content};creating.value=false;reset();details(s.id)}
function create(){++detailSeq;detailsLoading.value=false;active.value=null;creating.value=true;form.value=blank();versions.value=[];audits.value=[];reset()}
async function details(id:number){const d=++detailSeq;detailsLoading.value=true;versions.value=[];audits.value=[];detailsError.value='';
 try{const [v,a]=await Promise.all([api<{items:typeof versions.value}>('/admin/scenes/'+id+'/versions'),api<{items:typeof audits.value}>('/admin/scenes/'+id+'/audit')]);if(d===detailSeq){versions.value=v.items;audits.value=a.items}}
 catch(e){if(d===detailSeq)detailsError.value=why(e)}finally{if(d===detailSeq)detailsLoading.value=false}}
async function change(op:string){if(busy.value)return;busy.value=true;err.value='';ok.value='';
 try{const s=active.value;let row:AdminScene;
 if(op==='save'){if(keys.some(k=>!form.value[k].trim()))throw Error('请填写全部九个内容字段。');
 row=creating.value?await api('/admin/scenes','POST',{content:form.value}):await api('/admin/scenes/'+s!.id,'PATCH',{revision:s!.revision,content:form.value});}
 else {if(!s)throw Error('请先选择场景。');if(['reject','rollback','unpublish'].includes(op)&&!reason.value.trim())throw Error('请填写原因。');
 row=await api('/admin/scenes/'+s.id+'/'+op,'POST',{revision:s.revision,...(reason.value.trim()?{reason:reason.value.trim()}:{}),...(op==='rollback'?{version:version.value}:{})})}
 open(row);ok.value='服务器已保存。当前状态：'+states[row.status];await list()
 }catch(e){err.value=why(e)}finally{busy.value=false}}
function apply(){query.value=search.value.trim();page.value=0;list()}
function refreshSelected(){const s=items.value.find(x=>x.id===active.value?.id);if(s)open(s)}
const users=ref<{id:string;username:string;role:Role}[]>([]),userOpen=ref(false),userErr=ref(''),userBusy=ref(false),userOK=ref(''),person=ref(''),newRole=ref<Role>('student'),roleReason=ref('');
async function listUsers(){userBusy.value=true;userErr.value='';try{users.value=await api('/admin/users')}catch(e){userErr.value=why(e)}finally{userBusy.value=false}}
async function changeRole(){if(!person.value||!roleReason.value.trim())return;userBusy.value=true;userErr.value='';userOK.value='';try{const r=await api<{changed:boolean}>('/admin/users/'+encodeURIComponent(person.value)+'/role','PATCH',{role:newRole.value,reason:roleReason.value.trim()});userOK.value=r.changed?'服务器已保存账号角色。':'角色未发生变化。';person.value='';roleReason.value='';await listUsers()}catch(e){userErr.value=why(e)}finally{userBusy.value=false}}
watch(person,v=>{const u=users.value.find(x=>x.id===v);if(u)newRole.value=u.role});
onMounted(list);
</script>
<template><main class="workspace admin"><div class="page-kicker">管理端 <span>/</span> 内容工作台</div>
<section class="welcome"><p class="eyebrow">EDITORIAL STUDIO</p><h1>场景内容</h1><p>草稿、审核、发布，每一步都留痕。</p></section>
<section class="box"><div class="row between"><div><p class="eyebrow">CONTENT LIBRARY</p><h2>场景列表</h2></div><button v-if="writer" class="primary" :disabled="busy" @click="create">新建草稿</button></div>
<form class="searchline" @submit.prevent="apply"><label>搜索工作库<input v-model="search" placeholder="词头、搭配或场景"></label><label>状态<select v-model="filter" @change="apply"><option value="">全部状态</option><option v-for="(label,s) in states" :value="s" :key="s">{{label}}</option></select></label><button>搜索</button></form>
<p v-if="listError" class="alert" role="alert">{{listError}} <button @click="list">重新加载</button></p><p v-else-if="loading" role="status">正在加载…</p><p v-else-if="!items.length" class="empty">当前筛选下没有场景。</p>
<div v-else class="records"><button v-for="s in items" :key="s.id" :disabled="busy" :class="{'current':s.id===active?.id}" @click="open(s)"><span><b>{{s.content.phrase}}</b>　{{s.content.meaning}}</span><span class="chip">{{states[s.status]}} · #{{s.id}}</span></button></div>
<div class="pagebar"><button :disabled="page===0||busy" @click="page--;list()">上一页</button><span>{{page+1}} / {{Math.max(1,Math.ceil(total/20))}}</span><button :disabled="(page+1)*20>=total||busy" @click="page++;list()">下一页</button></div></section>
<section v-if="creating||active" class="box"><p class="eyebrow">SCENE EDITOR</p><h2>{{creating?'新建草稿':active?.content.phrase}}</h2><p v-if="active">状态：{{states[active.status]}}　修订 {{active.revision}}　线上版本 {{active.published_version||'暂无'}}</p>
<p v-if="active?.reason">上次说明：{{active.reason}}</p>
<form @submit.prevent="change('save')"><div class="editor"><label v-for="k in keys" :key="k">{{fields[k]}}<textarea v-model="form[k]" :readonly="!editable" required rows="2"/></label></div><button v-if="editable" class="primary" :disabled="busy">保存草稿</button></form>
<div v-if="active" class="actions"><button v-if="writer&&(own||identity?.role==='admin')&&active.status==='draft'" :disabled="busy" @click="change('submit')">提交审核</button>
<template v-if="reader&&active.status==='submitted'"><small v-if="own||active.submitter_id===identity?.id">不能审核自己提交的场景。</small><template v-else><button :disabled="busy" @click="change('approve')">审核通过</button><button :disabled="busy" @click="action='reject'">退回</button></template></template>
<button v-if="reader&&active.status==='approved'" :disabled="busy" @click="action='publish'">发布到学习端</button>
<button v-if="reader&&active.status==='published'&&versions.some(v=>v.version!==active?.published_version)" :disabled="busy" @click="action='rollback'">回滚版本</button>
<button v-if="reader&&active.status==='published'" :disabled="busy" @click="action='unpublish'">下架（学习端隐藏）</button>
<button v-if="reader&&active.status==='offline'" :disabled="busy" @click="action='relist'">重新上架</button></div>
<form v-if="action" class="confirmation" @submit.prevent="change(action)"><strong>{{action==='publish'?'确认让所有已登录学习者看到这个版本？':action==='rollback'?'将历史内容恢复为一个新的线上版本':action==='unpublish'?'下架后 Android 与 Web 学习端立即不再展示该场景，版本历史保留，可重新上架':action==='relist'?'重新上架会恢复展示当前线上版本，学习端下次同步即可看到':'退回草稿并说明原因'}}</strong><label v-if="action==='rollback'">历史版本<select v-model.number="version" required><option disabled :value="0">请选择</option><option v-for="v in versions.filter(x=>x.version!==active?.published_version)" :key="v.version" :value="v.version">v{{v.version}}</option></select></label><label v-if="action==='reject'||action==='rollback'||action==='unpublish'">操作原因<input v-model="reason" required></label><div class="row"><button class="primary" :disabled="busy||(action==='rollback'&&!version)">确认操作</button><button type="button" :disabled="busy" @click="action=''">取消</button></div></form>
<p v-if="ok" role="status" class="success">{{ok}}</p><p v-if="err" role="alert" class="alert">{{err}} <button v-if="active" @click="list().then(refreshSelected)">重新读取工作库</button></p>
<template v-if="active"><h3>版本与审计记录</h3><p v-if="detailsLoading">正在读取…</p><p v-else-if="detailsError" role="alert" class="alert">{{detailsError}} <button @click="details(active.id)">重试</button></p><template v-else><p>发布记录：{{versions.map(v=>'v'+v.version).join('、')||'暂无'}}</p><ol class="audit"><li v-for="a in audits" :key="a.id">{{a.action}} · {{a.created_at}}<span v-if="a.reason"> · {{a.reason}}</span></li></ol></template></template></section>
<section v-if="identity?.role==='admin'" class="box"><div class="row between"><div><p class="eyebrow">ACCESS CONTROL</p><h2>账号角色</h2></div><button @click="userOpen=!userOpen;if(userOpen)listUsers()">{{userOpen?'收起':'管理账号'}}</button></div>
<template v-if="userOpen"><p class="muted">不能在此更改自己的角色。角色更新后，账号须以新权限访问。</p><p v-if="userBusy">正在处理…</p><form class="roleform" @submit.prevent="changeRole"><label>目标账号<select v-model="person" required><option value="" disabled>选择账号</option><option v-for="u in users.filter(x=>x.id!==identity?.id)" :key="u.id" :value="u.id">{{u.username}} · {{roles[u.role]}}</option></select></label><label>新角色<select v-model="newRole"><option v-for="(label,r) in roles" :key="r" :value="r">{{label}}</option></select></label><label>变更原因<input v-model="roleReason" required></label><button :disabled="userBusy||!person||!roleReason.trim()">确认变更角色</button></form><p v-if="userErr" role="alert" class="alert">{{userErr}}</p><p v-if="userOK" class="success" role="status">{{userOK}}</p></template></section>
<P12Admin :role="identity?.role||''" />
<P13Admin v-if="identity && ['admin','content_editor','reviewer'].includes(identity.role)" />
<P14Admin v-if="identity && ['admin','reviewer'].includes(identity.role)" :role="identity?.role||''" />
</main></template>
