<script setup lang="ts">
/** Speaking state orb: CSS-only breathing/pulse animation, static under reduced motion. */
import {computed} from 'vue';

type OrbState = 'idle' | 'recording' | 'recognizing' | 'scoring' | 'speaking';
const props = defineProps<{state: OrbState; label?: string}>();

const LABELS: Record<OrbState, string> = {
  idle: '待机',
  recording: '录音中',
  recognizing: '识别中',
  scoring: '评分中',
  speaking: '播放中',
};
const text = computed(() => props.label || LABELS[props.state] || LABELS.idle);
</script>

<template>
  <div class="wf-orb-wrap">
    <div class="wf-orb" :data-state="state" role="img" :aria-label="'口语状态：' + text">
      <span class="wf-orb-ring"></span>
      <span class="wf-orb-ring wf-orb-ring-2"></span>
      <span class="wf-orb-core"></span>
    </div>
    <span class="wf-orb-label" role="status" aria-live="polite" data-testid="speaking-orb-state">{{ text }}</span>
  </div>
</template>
