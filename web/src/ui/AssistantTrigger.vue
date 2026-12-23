<script setup lang="ts">
/** One consistent assistant entry button used on every main page header. */
import {useLearnerStore} from '../store';
import AppIcon from './AppIcon.vue';

const store = useLearnerStore();
</script>

<template>
  <button
    type="button"
    class="wf-btn wf-btn-soft wf-assistant-trigger"
    data-testid="assistant-open"
    aria-label="打开 AI 学习助手"
    v-ripple
    @click="store.openAssistant()"
  >
    <AppIcon name="sparkle" />
    <span>AI 助手</span>
  </button>
</template>
