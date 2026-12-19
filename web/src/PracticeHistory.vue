<script setup lang="ts">
import type {PracticeEvent,PracticePage} from './practice-sync';
const props=withDefaults(defineProps<{recent:PracticePage|null;pending:number;historyError:string;sending:boolean;compact?:boolean}>(),{compact:false});
const emit=defineEmits<{refresh:[];start:[];showAll:[];replay:[entry:PracticeEvent]}>();
const stamp=(ms:number)=>new Date(ms).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});
const platform=(kind:string)=>kind==='android'?'安卓':kind==='web'?'网页':'其他设备';
</script>
<template>
 <section class="box study-history" :aria-busy="sending">
  <div class="row between study-section-heading">
   <div><p class="eyebrow">学习足迹</p><h2>最近练习</h2></div>
   <button v-if="compact && recent?.items.length" type="button" class="study-text-control" @click="emit('showAll')">查看全部记录 <span aria-hidden="true">→</span></button>
   <button v-else-if="!compact" type="button" :disabled="sending" @click="emit('refresh')">刷新记录</button>
  </div>
  <p v-if="pending" class="chip study-queued" role="status">{{pending}} 条待同步</p>
  <div v-if="historyError" class="alert study-history-error" role="alert"><p>暂未完成同步：{{historyError}}</p><button type="button" :disabled="sending" @click="emit('refresh')">重试同步</button></div>
  <p v-if="!historyError && !recent" class="muted" role="status">正在读取云端记录…</p>
  <div v-else-if="recent?.total===0 && !pending && !historyError" class="study-history-empty">
   <p>第一条学习足迹，就从一个小场景开始。</p>
   <button v-if="!compact" type="button" @click="emit('start')">去练习</button>
  </div>
  <ul v-if="recent?.items.length" class="practice-history study-history-list">
   <li v-for="entry in recent.items.slice(0,props.compact?3:12)" :key="entry.id">
    <div><b>{{entry.phrase}}</b><span class="muted study-history-meta">{{platform(entry.platform)}} · {{stamp(entry.completed_at)}}</span></div>
    <span class="chip">独立完成 {{Number(entry.first_independent)+Number(entry.second_independent)}}/2</span>
    <button v-if="!compact" type="button" :aria-label="'再练 '+entry.phrase" @click="emit('replay',entry)">再练</button>
   </li>
  </ul>
  <p v-if="!compact && recent?.items.length" class="muted">显示最近 {{recent.items.length}} 条，同账号的网页与安卓练习记录合在这里。</p>
 </section>
</template>
