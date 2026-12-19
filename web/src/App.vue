<script setup lang="ts">
import {computed,ref,onMounted,onUnmounted} from 'vue';
import {identity,expired,authenticate,signout,why,checkMe} from './api';
import {roles} from './types';
import Learner from './Learner.vue';
import Admin from './Admin.vue';
const route=ref(location.pathname),mode=ref<'login'|'register'>('login'),username=ref(''),password=ref(''),busy=ref(false),error=ref('');
const zone=computed(()=>identity.value?.role==='student'?'/learn':'/admin');
const denied=computed(()=>!!identity.value&&(route.value==='/admin'&&identity.value.role==='student'));
function nav(p:string,replace=false){history[replace?'replaceState':'pushState']({},'',p);route.value=p}
function pop(){route.value=location.pathname;if(identity.value)guard()}
async function guard(){try{await checkMe()}catch(e){error.value=why(e)}}
function focus(){if(document.visibilityState==='visible'&&identity.value)guard()}
onMounted(()=>{window.addEventListener('popstate',pop);document.addEventListener('visibilitychange',focus)});
onUnmounted(()=>{window.removeEventListener('popstate',pop);document.removeEventListener('visibilitychange',focus)});
async function submit(){busy.value=true;error.value='';try{
 await authenticate(mode.value,username.value.trim(),password.value);
 const keep=route.value==='/admin'&&identity.value?.role==='student';nav(keep?'/admin':zone.value,true);password.value='';
}catch(e){error.value=why(e)}finally{busy.value=false}}
async function out(){error.value='';username.value='';password.value='';mode.value='login';nav('/login',true);try{await signout()}catch{if(!identity.value)error.value='本页已退出，但服务器未确认会话撤销。'}}
</script>
<template>
<main v-if="!identity" class="entrance">
  <section class="brand-panel"><div class="mark">W<span>/</span>F</div><p class="eyebrow">WORDFLOW &nbsp; / &nbsp; 学习手账</p><h1>让单词<br>回到语境。</h1><p class="lead">从一次相遇，到真正记住。<br>词汇、例句和复习记录，都从这里开始。</p><div class="indexline">01 / 语境记忆　02 / 学习档案</div></section>
  <form class="login-card" @submit.prevent="submit">
    <p class="eyebrow">开始一小课</p><h2>{{mode==='login'?'欢迎回来':'创建学习账号'}}</h2><p class="muted">学习者和管理员使用各自的账号登录。</p>
    <label>用户名<input v-model="username" name="username" required autocomplete="username" maxlength="64"></label>
    <label>密码<input v-model="password" :autocomplete="mode==='login'?'current-password':'new-password'" type="password" required maxlength="128"></label>
    <p v-if="error||expired" class="alert" role="alert">{{error||'会话已到期，请重新登录。'}}</p>
    <button class="primary full" :disabled="busy">{{busy?'正在连接…':mode==='login'?'登录 WordFlow':'注册学习账号'}}</button>
    <button type="button" class="link" @click="mode=mode==='login'?'register':'login';password='';error=''">{{mode==='login'?'没有学习账号？注册':'已有账号？返回登录'}}</button>
  </form>
</main>
<template v-else>
<header class="top"><div class="wordmark"><span>WF</span> WordFlow <b>AI</b></div><div class="account"><span>{{identity.nickname||identity.username}} · {{roles[identity.role]}}</span><button @click="out">退出</button></div></header>
<section v-if="denied" class="box isolated"><p class="eyebrow">403 / 没有权限</p><h1>此处仅面向内容管理员</h1><p>你的学习记录与内容管理区分开保存。</p><button class="primary" @click="nav('/learn')">回到学习工作台</button></section>
<Learner v-else-if="route==='/learn'" :key="identity.id"/>
<Admin v-else-if="route==='/admin'" :key="identity.id" />
<section v-else class="box isolated"><h2>没有这个页面</h2><button @click="nav(zone,true)">返回工作台</button></section>
</template>
</template>
