<script setup lang="ts">
import {computed,ref,onMounted,onUnmounted} from 'vue';
import {identity,expired,signin,signout,why,checkMe,restore} from './api';
import {isStaff,landingFor} from './admin-gate.mjs';
import {roles} from './types';
import Admin from './Admin.vue';
import Learner from './Learner.vue';
import Intro from './Intro.vue';
const route=ref(location.pathname),username=ref(''),password=ref(''),busy=ref(false),error=ref('');
/** The introduction is a first screen, not a gate: skipping it is remembered and never asked again. */
const INTRO_KEY='wf.intro.seen';
const introSeen=ref(localStorage.getItem(INTRO_KEY)==='1');
const showIntro=computed(()=>!identity.value&&(route.value==='/intro'||(route.value==='/'&&!introSeen.value)));
function leaveIntro(p:string){localStorage.setItem(INTRO_KEY,'1');introSeen.value=true;nav(p,true)}
/** Restore before first render so a reload of /admin or /learn stays on the same view. */
const resumed=restore();
const role=computed(()=>identity.value?.role??'');
/** Avoid printing the role twice when the nickname already names it. */
const who=computed(()=>{const id=identity.value;if(!id)return'';const name=id.nickname||id.username;const label=roles[id.role]||'';return label&&!name.includes(label)?`${name} · ${label}`:name});
const decision=computed(()=>landingFor(role.value,route.value));
function nav(p:string,replace=false){history[replace?'replaceState':'pushState']({},'',p);route.value=p}
/** Staff always land on /admin, students on /learn; legacy entry paths are canonicalised. */
function land(){
  if(decision.value==='admin'&&route.value!=='/admin')nav('/admin',true);
  if(decision.value==='learn'&&route.value!=='/learn')nav('/learn',true);
}
function pop(){route.value=location.pathname;land();if(identity.value)void guard()}
async function guard(){try{await checkMe();land()}catch(e){error.value=why(e)}}
function focus(){if(document.visibilityState==='visible'&&identity.value)void guard()}
onMounted(()=>{window.addEventListener('popstate',pop);document.addEventListener('visibilitychange',focus);land();if(resumed)void guard()});
onUnmounted(()=>{window.removeEventListener('popstate',pop);document.removeEventListener('visibilitychange',focus)});
async function submit(){busy.value=true;error.value='';try{
 await signin(username.value.trim(),password.value);land();password.value='';
}catch(e){error.value=why(e)}finally{busy.value=false}}
async function out(){error.value='';username.value='';password.value='';nav('/login',true);try{await signout()}catch{if(!identity.value)error.value='本页已退出，但服务器未确认会话撤销。'}}
</script>
<template>
<Intro v-if="showIntro" @start="leaveIntro('/login')" @skip="leaveIntro('/login')" />
<main v-else-if="!identity&&decision!=='not-found'" class="entrance">
  <section class="brand-panel anim-fade-up"><div class="mark">W<span>/</span>F</div><p class="eyebrow">WORDFLOW &nbsp; / &nbsp; 场景英语</p><h1>一个场景，<br>两句话。</h1><p class="lead">在真实对话里练表达，<br>练完就记住，不用背清单。</p></section>
  <form class="login-card anim-fade-up" style="--d:.08s" @submit.prevent="submit">
    <p class="eyebrow">WORDFLOW ACCOUNT</p><h2>登录</h2><p class="muted">登录后会接着你上次的进度。</p>
    <label>用户名<input v-model="username" name="username" required autocomplete="username" maxlength="64"></label>
    <label>密码<input v-model="password" name="password" type="password" required autocomplete="current-password" maxlength="128"></label>
    <p v-if="error||expired" class="alert" role="alert">{{error||'会话已到期，请重新登录。'}}</p>
    <button class="primary full anim-press btn-sheen" :class="{'is-busy': busy}" :disabled="busy">{{busy?'正在连接…':'登录 WordFlow'}}</button>
    <button type="button" class="link" @click="nav('/intro')">第一次来？看产品介绍</button>
  </form>
</main>
<template v-else>
<header v-if="identity&&decision!=='learn'" class="top"><div class="wordmark"><span>WF</span> WordFlow <b>AI</b></div><div class="account"><span>{{who}}</span><button @click="out">退出</button></div></header>
<section v-if="decision==='not-found'" class="box isolated"><p class="eyebrow">404 / 页面不存在</p><h1>没有这个页面</h1><p>请从首页或管理端入口重新进入。</p><button class="primary" @click="nav('/admin',true)">返回管理端入口</button></section>
<section v-else-if="decision==='denied'" class="box isolated"><p class="eyebrow">403 / 角色不可识别</p>
  <h1>账号角色不可识别</h1><p>当前账号的角色无法识别，不能进入管理端或学习中心。请联系系统管理员检查账号权限。</p>
  <button class="primary" @click="out">退出登录</button>
</section>
<Admin v-else-if="decision==='admin'" :key="identity?.id" />
<Learner v-else-if="decision==='learn'" :key="identity?.id" :who="who" @signout="out" />
</template>
</template>