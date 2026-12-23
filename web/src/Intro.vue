<script setup lang="ts">
/** First-run product introduction. Pure presentation: no API calls, no session state. */
const emit = defineEmits<{(e:'start'):void;(e:'skip'):void}>();
const points = ['一个场景两句话', '先回忆再迁移', '每日签到不中断'];
const features = [
  {no:'01',title:'场景记忆',text:'一个场景只记两句话：先遮住答案回忆，再换一个语境写一遍，答对才算过。'},
  {no:'02',title:'智能计划',text:'按薄弱词和遗忘曲线排出今天的任务，做完自动记账，不用自己列清单。'},
  {no:'03',title:'语境与真题',text:'真实场景图片和音频配练，另有真题读写与错题回看，练完能查漏补缺。'},
  {no:'04',title:'多端同步',text:'Android 与 Web 共用一套账号和学习记录，签到、统计、云端记录随时可查。'},
];
</script>
<template>
<main class="intro-page">
  <header class="intro-bar">
    <div class="wordmark"><span>WF</span> WordFlow <b>AI</b></div>
    <button type="button" class="intro-skip" @click="emit('skip')">跳过介绍，直接登录</button>
  </header>

  <section class="intro-hero anim-fade-up">
    <p class="eyebrow">WORDFLOW &nbsp;/&nbsp; 场景英语</p>
    <h1>一个场景，<br>两句话。</h1>
    <p class="intro-lead">在真实对话里练表达，练完就记住，不用背清单。Android 和 Web 共用同一个账号，学习记录跟着你走。</p>
    <div class="intro-actions">
      <button type="button" class="primary anim-press btn-sheen" @click="emit('start')">开始使用</button>
      <a class="intro-ghost" href="#intro-features">看看怎么练</a>
    </div>
    <ul class="intro-points">
      <li v-for="p in points" :key="p">{{p}}</li>
    </ul>
  </section>

  <section class="intro-shot anim-fade-up" style="--d:.1s" aria-hidden="true">
    <p class="eyebrow">SCENE 01 &nbsp;/&nbsp; 咖啡店点单</p>
    <p class="intro-shot-en">Could I get a flat white to go?</p>
    <p class="intro-shot-zh">我能要一杯外带的馥芮白吗？</p>
    <div class="intro-shot-row">
      <span class="chip">遮住答案，先回忆</span>
      <span class="intro-shot-hint">独立答对 2 / 2 才算掌握</span>
    </div>
  </section>

  <section id="intro-features" class="intro-features">
    <div class="intro-section-head">
      <h2>怎么练</h2>
      <p>四件事把「学过」变成「会用」，每一件都能在应用里查到真实记录。</p>
    </div>
    <div class="intro-grid">
      <article v-for="(f,i) in features" :key="f.no" class="intro-card card-lift anim-fade-up" :style="`--d:${.06*i + .05}s`">
        <p class="intro-no">{{f.no}}</p>
        <h3>{{f.title}}</h3>
        <p>{{f.text}}</p>
      </article>
    </div>
  </section>

  <section class="intro-close">
    <div class="intro-close-card anim-fade-up">
      <h2>现在开始第一个场景。</h2>
      <p>登录后接着你上次的进度；第一次来，先练一个咖啡店点单也行。</p>
      <button type="button" class="primary anim-press btn-sheen" @click="emit('start')">进入登录</button>
    </div>
  </section>

  <footer class="intro-foot">WordFlow · 课程实验项目 · 学习端与内容管理端共用同一套后端接口</footer>
</main>
</template>
