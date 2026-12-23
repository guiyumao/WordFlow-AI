<script setup lang="ts">
import {onMounted,ref} from 'vue';
import {api,why} from './api';
const props=defineProps<{role?:string}>();
const data=ref<any>(null),busy=ref(false),err=ref('');
async function load(){busy.value=true;err.value='';try{data.value=await api<any>('/p14/admin/analytics')}catch(e){err.value=why(e)}finally{busy.value=false}}
onMounted(load);
</script>
<template>
<main class="box p14admin" data-testid="p14-admin">
  <div class="row between"><div><p class="eyebrow">P14 PRIVACY-SAFE AGGREGATES</p><h2>管理端学习分析（仅后端鉴权的聚合）</h2><p class="muted">仅 admin / reviewer 可读取；不返回用户 ID、邮箱或单条记录；独立用户数 &lt;5 的内容分组被抑制。</p></div><button :disabled="busy" @click="load">刷新</button></div>
  <p class="muted">当前角色：{{props.role}} · 后端校验权限，前端隐藏不构成保护。</p>
  <p v-if="err" class="alert" role="alert" data-testid="p14admin-error">{{err}}</p>
  <template v-if="data">
    <div class="cards"><div class="card"><small>活跃用户 1 天</small><b>{{data.active_users['1d']}}</b></div><div class="card"><small>活跃用户 7 天</small><b>{{data.active_users['7d']}}</b></div><div class="card"><small>活跃用户 30 天</small><b>{{data.active_users['30d']}}</b></div><div class="card"><small>事件总量</small><b>{{data.event_volume.total}}</b></div><div class="card"><small>同步失败</small><b>{{data.sync_failures}}</b></div><div class="card"><small>AI 调用 / 预算用量</small><b>{{data.ai_usage.calls}} 次 / ${{data.ai_usage.budget_used_usd}}</b><span>上限 ${{data.ai_usage.budget_limit_usd}} · 模式 {{data.ai_usage.mode}}</span></div></div>
    <p class="muted">生成时间：{{data.generated_at}} · 活跃口径：{{data.windows.active}} · 留存口径：{{data.windows.retention}}</p>
    <section><h3>事件类型分布</h3><p><span v-for="(v,k) in data.event_volume.by_type" :key="k" class="chip">{{k}}: {{v}}</span></p></section>
    <section><h3>周队列留存</h3><p v-if="!data.retention.length" class="empty">暂无足够队列数据。</p><ul v-else><li v-for="r in data.retention" :key="r.week">{{r.week}}：队列 {{r.cohort}} · 次周返回 {{r.returned}} · 留存率 {{r.rate===null?'已抑制':r.rate}} <span v-if="r.suppressed" class="chip">小样本</span></li></ul></section>
    <section><h3>内容使用次数（k≥{{data.k_min}}）</h3><p v-if="!data.content_usage.length" class="empty">所有内容分组因独立用户数不足 {{data.k_min}} 已抑制（被抑制分组 {{data.content_usage_suppressed_groups}} 个）。</p><ul v-else><li v-for="(c,i) in data.content_usage" :key="i">{{c.event_type}} · 词书 {{c.book_id||'—'}} · 系统 {{c.system_id||'—'}} · 场景 {{c.scenario||'—'}}：{{c.count}} 次，{{c.distinct_users}} 名用户</li></ul></section>
    <section><h3>题目错误率</h3><p data-testid="p14admin-error-rate">{{data.question_error_rate.suppressed?'样本不足（<5），已抑制':(data.question_error_rate.value===null?'无数据':data.question_error_rate.value+'（'+data.question_error_rate.wrong+'/'+data.question_error_rate.total+'）')}}</p></section>
    <p class="muted">{{data.privacy_note}}</p>
  </template>
  <p v-else-if="busy" role="status">正在读取聚合分析…</p>
</main></template>
<style scoped>
.p14admin{border-top:3px solid #5b3fa0;margin-top:18px}.eyebrow{font-size:11px;letter-spacing:.12em;color:#557089;margin:0 0 4px}.muted{color:#5a6b7b;font-size:13px}.row{display:flex;gap:10px;align-items:center;flex-wrap:wrap}.between{justify-content:space-between}.alert{background:#fdecec;color:#8d1d1d;padding:8px;border-radius:6px}.empty{color:#68798a;font-style:italic}.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:8px;margin:10px 0}.card{background:#f7fafc;border:1px solid #d7e2ec;border-radius:8px;padding:10px;display:flex;flex-direction:column}.card b{font-size:20px;color:#3b2a6b}.card small,.card span{font-size:12px;color:#5a6b7b}.chip{display:inline-block;font-size:11px;padding:1px 7px;border-radius:10px;background:#e3edf7;color:#264c72;margin:2px}button{cursor:pointer;padding:7px 11px;border:1px solid #b9c9d8;border-radius:7px;background:#fff;min-height:36px}ul{padding-left:18px}
</style>