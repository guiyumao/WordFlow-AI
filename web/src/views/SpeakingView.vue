<script setup lang="ts">
/**
 * Speaking studio: real /p13/speaking scenarios, sessions and turns.
 * Evaluation is honestly text-only: pronunciation/phoneme scores are null → shown as 未测.
 * Browser SpeechRecognition (when available) produces an editable transcript; audio never uploads.
 */
import {computed, nextTick, onMounted, onUnmounted, ref, watch} from 'vue';
import {api, why} from '../api';
import {useLearnerStore} from '../store';
import type {SpeakingEvaluation, SpeakingRecording, SpeakingScenario, SpeakingSession, SpeakingTurn} from '../wfTypes';
import {formatDateTime} from '../format';
import AppIcon from '../ui/AppIcon.vue';
import AssistantTrigger from '../ui/AssistantTrigger.vue';
import SpotlightCard from '../ui/SpotlightCard.vue';
import StateOrb from '../ui/StateOrb.vue';
import {speak, stopSpeaking} from '../ui/tts';

type OrbState = 'idle' | 'recording' | 'recognizing' | 'scoring' | 'speaking';

/* Minimal SpeechRecognition typings (not in every lib.dom version). */
interface SRAlternative {transcript: string}
interface SRResult {isFinal: boolean; 0: SRAlternative; length: number}
interface SRResultList {length: number; [index: number]: SRResult}
interface SREvent {resultIndex: number; results: SRResultList}
interface SRErrorEvent {error?: string}
interface SRInstance {
  lang: string;
  interimResults: boolean;
  continuous: boolean;
  maxAlternatives: number;
  onresult: ((event: SREvent) => void) | null;
  onerror: ((event: SRErrorEvent) => void) | null;
  onend: (() => void) | null;
  onstart: (() => void) | null;
  start(): void;
  stop(): void;
  abort(): void;
}
type SRCtor = new () => SRInstance;
interface SRWindow extends Window {
  SpeechRecognition?: SRCtor;
  webkitSpeechRecognition?: SRCtor;
}

const store = useLearnerStore();

/* ---------- lobby data ---------- */
const scenarios = ref<SpeakingScenario[]>([]);
const scenariosLoading = ref(false);
const scenariosError = ref('');
const sessions = ref<SpeakingSession[]>([]);
const sessionsLoading = ref(false);
const sessionsError = ref('');
const startingId = ref('');
const loadingSessionId = ref('');
const sessionError = ref('');

/* ---------- active session ---------- */
const session = ref<SpeakingSession | null>(null);
const feedback = ref<SpeakingEvaluation | null>(null);
const hiddenTurnIds = ref<Set<string>>(new Set());
const pendingReplyId = ref('');
const lastSubmittedText = ref('');
const editor = ref('');
const editorRef = ref<HTMLTextAreaElement | null>(null);
const submitting = ref(false);
const submitError = ref('');
const ttsError = ref('');
const playingTurnId = ref('');

/* ---------- recording / transcription ---------- */
const recording = ref(false);
const orbState = ref<OrbState>('idle');
const transcription = ref('');
const transcriptSource = ref<'text_fallback' | 'browser_speech_recognition'>('text_fallback');
const micMessage = ref('');
const micError = ref(false);
const localOnlyNote = ref('');
const recordingRef = ref('');
const audioLevel = ref(0);
const srAvailable = ref(srCtor() !== null);
let recognition: SRInstance | null = null;
let editingBeforeRecord = '';
let disposed = false;
let micStream: MediaStream | null = null;
let mediaRecorder: MediaRecorder | null = null;
let audioCtx: AudioContext | null = null;
let meterRaf = 0;
let recSize = 0;
let recStartedAt = 0;
let recMime = 'audio/webm';

function srCtor(): SRCtor | null {
  if (typeof window === 'undefined') return null;
  const candidate = window as SRWindow;
  return candidate.SpeechRecognition || candidate.webkitSpeechRecognition || null;
}

const MODE_LABELS: Record<string, string> = {read: '朗读模式', dialogue: '情景对话', text: '文字模式'};
function modeLabel(mode?: string): string {
  return MODE_LABELS[mode || ''] || mode || '口语模式';
}

function sourceLabel(source?: string): string {
  switch (source) {
    case 'text_fallback': return '文字输入';
    case 'browser_speech_recognition': return '浏览器语音转写';
    case 'text': return '文字输入';
    case 'scenario': return '情景开场白';
    case 'mock_dialogue': return '助教回复（本地模拟）';
    case 'speech_recognition': return '浏览器语音转写';
    default: return source || '文本';
  }
}

function roleLabel(role?: string): string {
  return role === 'assistant' ? '助教' : role === 'user' ? '你' : (role || '系统');
}

async function loadScenarios(): Promise<void> {
  scenariosLoading.value = true;
  try {
    scenarios.value = await api<SpeakingScenario[]>('/p13/speaking/scenarios');
    scenariosError.value = '';
  } catch (error) {
    scenariosError.value = why(error);
  } finally {
    scenariosLoading.value = false;
  }
}

async function loadSessions(silent = false): Promise<void> {
  if (!silent) sessionsLoading.value = true;
  try {
    sessions.value = await api<SpeakingSession[]>('/p13/speaking/sessions');
    sessionsError.value = '';
  } catch (error) {
    if (!silent) sessionsError.value = why(error);
  } finally {
    if (!silent) sessionsLoading.value = false;
  }
}

const visibleTurns = computed<SpeakingTurn[]>(() => {
  const turns = session.value?.turns || [];
  return turns.filter(turn => !turn.turn_id || !hiddenTurnIds.value.has(turn.turn_id));
});

const pendingReply = computed<SpeakingTurn | null>(() => {
  const current = session.value;
  if (!current || !pendingReplyId.value) return null;
  return (current.turns || []).find(turn => turn.turn_id === pendingReplyId.value) || null;
});

const scenarioHint = computed<string>(() => {
  const current = session.value;
  if (!current) return '';
  const matched = scenarios.value.find(item => item.id === current.scenario_id);
  return current.scenario?.prompt || matched?.prompt || '';
});

const orbDescription = computed<string>(() => {
  switch (orbState.value) {
    case 'recording': return '正在本地聆听英文，并用浏览器语音识别转写…';
    case 'recognizing': return '正在结束时整理转写文本…';
    case 'scoring': return '正在提交文本评估，等待服务端返回…';
    case 'speaking': return '正在朗读助教回复…';
    default: return '等待你的英文回答';
  }
});

function resetCompose(): void {
  editor.value = '';
  transcription.value = '';
  transcriptSource.value = 'text_fallback';
  micMessage.value = '';
  micError.value = false;
  localOnlyNote.value = '';
  recordingRef.value = '';
  submitError.value = '';
  ttsError.value = '';
}

function openSessionState(next: SpeakingSession): void {
  session.value = next;
  feedback.value = null;
  hiddenTurnIds.value = new Set();
  pendingReplyId.value = '';
  lastSubmittedText.value = '';
  resetCompose();
  stopEverythingLocal();
  orbState.value = 'idle';
  window.scrollTo(0, 0);
}

function stopEverythingLocal(): void {
  recording.value = false;
  recognition = null;
  void stopLocalMeter(false);
}

async function startScenario(scenario: SpeakingScenario): Promise<void> {
  if (startingId.value) return;
  startingId.value = scenario.id;
  sessionError.value = '';
  try {
    const created = await api<SpeakingSession>('/p13/speaking/sessions', 'POST', {
      scenario_id: scenario.id,
      mode: scenario.mode,
      permission_denied: false,
    });
    openSessionState(created);
    void loadSessions(true);
  } catch (error) {
    sessionError.value = why(error);
  } finally {
    startingId.value = '';
  }
}

async function resumeSession(id: string): Promise<void> {
  if (loadingSessionId.value) return;
  loadingSessionId.value = id;
  sessionError.value = '';
  try {
    const detail = await api<SpeakingSession>(`/p13/speaking/sessions/${encodeURIComponent(id)}`);
    openSessionState(detail);
  } catch (error) {
    sessionError.value = why(error);
  } finally {
    loadingSessionId.value = '';
  }
}

function backToLobby(): void {
  if (submitting.value) return;
  stopSpeaking();
  try {
    recognition?.abort();
  } catch {/* ignore */}
  stopEverythingLocal();
  orbState.value = 'idle';
  session.value = null;
  feedback.value = null;
  pendingReplyId.value = '';
  hiddenTurnIds.value = new Set();
  resetCompose();
  void loadSessions();
}

/* ---------- local microphone meter (decoration only, audio stays on device) ---------- */
async function startLocalMeter(): Promise<void> {
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined' || micStream) return;
  try {
    micStream = await navigator.mediaDevices.getUserMedia({audio: true});
    try {
      const Ctx = window.AudioContext || (window as unknown as {webkitAudioContext?: typeof AudioContext}).webkitAudioContext;
      if (Ctx) {
        audioCtx = new Ctx();
        const source = audioCtx.createMediaStreamSource(micStream);
        const analyser = audioCtx.createAnalyser();
        analyser.fftSize = 256;
        source.connect(analyser);
        const data = new Uint8Array(analyser.frequencyBinCount);
        const loop = (): void => {
          if (!audioCtx || disposed) return;
          analyser.getByteFrequencyData(data);
          let sum = 0;
          for (const value of data) sum += value;
          audioLevel.value = Math.min(1, (sum / data.length) / 110);
          meterRaf = requestAnimationFrame(loop);
        };
        loop();
      }
    } catch {/* level meter is optional */}
    try {
      mediaRecorder = new MediaRecorder(micStream);
      recSize = 0;
      recStartedAt = Date.now();
      recMime = mediaRecorder.mimeType || 'audio/webm';
      mediaRecorder.ondataavailable = (event: BlobEvent) => {
        if (event.data && event.data.size) recSize += event.data.size;
      };
      mediaRecorder.start();
    } catch {
      mediaRecorder = null;
    }
  } catch {
    micStream = null;
    localOnlyNote.value = '本地音量显示不可用（麦克风权限未授予或没有设备）；浏览器语音转写不受影响。';
  }
}

async function stopLocalMeter(register: boolean): Promise<void> {
  const recorder = mediaRecorder;
  mediaRecorder = null;
  const size = recSize;
  const mime = recMime;
  const startedAt = recStartedAt;
  recSize = 0;
  if (recorder) {
    try {
      if (recorder.state !== 'inactive') {
        await new Promise<void>(resolve => {
          recorder.onstop = () => resolve();
          try {
            recorder.stop();
          } catch {
            resolve();
          }
        });
      }
    } catch {/* ignore */}
  }
  if (micStream) {
    micStream.getTracks().forEach(track => track.stop());
    micStream = null;
  }
  if (audioCtx) {
    try {
      void audioCtx.close();
    } catch {/* ignore */}
    audioCtx = null;
  }
  if (meterRaf) cancelAnimationFrame(meterRaf);
  meterRaf = 0;
  audioLevel.value = 0;
  if (!register || size <= 0 || disposed) return;
  try {
    const id = 'web-rec-' + Date.now().toString(36) + '-' + Math.random().toString(16).slice(2, 8);
    const rec = await api<SpeakingRecording>('/p13/speaking/recordings', 'POST', {
      recording_id: id,
      mime,
      size,
      duration_ms: Math.max(200, Date.now() - startedAt),
    });
    recordingRef.value = rec.recording_id;
    localOnlyNote.value = `本地录音仅用于音量显示，音频不上传（server_audio_bytes=${rec.server_audio_bytes ?? 0}）；已登记 ${rec.recording_id} 元数据用于删除入口。`;
  } catch (error) {
    localOnlyNote.value = '登记录音元数据失败：' + why(error);
  }
}

/* ---------- browser speech recognition ---------- */
function speechErrorText(code?: string): string {
  switch (code) {
    case 'not-allowed':
    case 'service-not-allowed': return '麦克风/语音识别权限被拒绝，请改用文字输入。';
    case 'no-speech': return '没有识别到英文语音，请重试或直接输入文字。';
    case 'audio-capture': return '没有检测到可用麦克风，请改用文字输入。';
    case 'network': return '浏览器语音识别依赖网络服务，当前不可用；请改用文字输入。';
    case 'language-not-supported': return '当前浏览器不支持 en-US 语音识别，请改用文字输入。';
    case 'aborted': return '语音识别已中止。';
    default: return `浏览器语音识别失败（${code || 'unknown'}），请改用文字输入。`;
  }
}

function toggleRecording(): void {
  if (submitting.value) return;
  if (recording.value) {
    stopRecording();
    return;
  }
  micMessage.value = '';
  micError.value = false;
  localOnlyNote.value = '';
  ttsError.value = '';
  const Ctor = srCtor();
  if (!Ctor) {
    srAvailable.value = false;
    micError.value = true;
    micMessage.value = '当前浏览器不支持浏览器端语音转写（SpeechRecognition），已回退为文字输入；请在上方输入英文后提交。';
    return;
  }
  try {
    editingBeforeRecord = editor.value;
    transcription.value = '';
    const rec = new Ctor();
    recognition = rec;
    rec.lang = 'en-US';
    rec.interimResults = true;
    rec.continuous = false;
    rec.maxAlternatives = 1;
    rec.onresult = (event: SREvent) => {
      let finalText = '';
      let interim = '';
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const result = event.results[i];
        const text = result && result[0] ? result[0].transcript : '';
        if (result && result.isFinal) finalText += text;
        else interim += text;
      }
      if (finalText.trim()) transcription.value = `${transcription.value} ${finalText.trim()}`.replace(/\s+/g, ' ').trim();
      const interimText = `${transcription.value} ${interim}`.replace(/\s+/g, ' ').trim();
      micMessage.value = interimText ? '实时转写：' + interimText : '正在聆听英文…';
    };
    rec.onerror = (event: SRErrorEvent) => {
      if (disposed) return;
      micError.value = true;
      micMessage.value = speechErrorText(event.error);
    };
    rec.onend = () => {
      if (disposed) return;
      recording.value = false;
      recognition = null;
      orbState.value = 'idle';
      const text = transcription.value.trim();
      void stopLocalMeter(true);
      if (text) {
        editor.value = [editingBeforeRecord.trim(), text].filter(Boolean).join(' ').trim();
        transcriptSource.value = 'browser_speech_recognition';
        if (!micError.value) {
          micMessage.value = '浏览器端转写完成，已填入下方文本框；请检查或「编辑转写」后再提交。';
        }
      } else if (!micError.value) {
        micError.value = true;
        micMessage.value = '没有识别到英文语音，请重试或直接输入文字。';
      }
    };
    rec.start();
    recording.value = true;
    orbState.value = 'recording';
    micMessage.value = '正在聆听英文…再次点击可停止并填入转写。';
    void startLocalMeter();
  } catch (error) {
    recording.value = false;
    recognition = null;
    orbState.value = 'idle';
    micError.value = true;
    micMessage.value = '无法启动浏览器语音识别：' + (error instanceof Error ? error.message : String(error)) + '。请改用文字输入。';
    void stopLocalMeter(false);
  }
}

function stopRecording(): void {
  if (!recognition) {
    recording.value = false;
    orbState.value = 'idle';
    return;
  }
  orbState.value = 'recognizing';
  micMessage.value = '正在结束录音并整理转写…';
  try {
    recognition.stop();
  } catch {
    try {
      recognition.abort();
    } catch {/* ignore */}
  }
}

/* ---------- turns ---------- */
async function submitTurn(): Promise<void> {
  const current = session.value;
  const text = editor.value.trim();
  if (!current || submitting.value || !text) return;
  submitting.value = true;
  submitError.value = '';
  orbState.value = 'scoring';
  ttsError.value = '';
  // Release any previously held assistant reply back into the visible flow before this turn.
  hiddenTurnIds.value = new Set();
  pendingReplyId.value = '';
  try {
    const body: Record<string, unknown> = {text, transcript_source: transcriptSource.value};
    if (recordingRef.value) body.recording_ref = recordingRef.value;
    const response = await api<SpeakingSession>(`/p13/speaking/sessions/${encodeURIComponent(current.session_id)}/turns`, 'POST', body);
    session.value = response;
    const turns = response.turns || [];
    const last = turns[turns.length - 1];
    if (response.mode === 'dialogue' && last && last.role === 'assistant' && last.turn_id) {
      const nextHidden = new Set<string>();
      nextHidden.add(last.turn_id);
      hiddenTurnIds.value = nextHidden;
      pendingReplyId.value = last.turn_id;
    }
    feedback.value = response.latest_evaluation || null;
    lastSubmittedText.value = text;
    editor.value = '';
    transcription.value = '';
    transcriptSource.value = 'text_fallback';
    recordingRef.value = '';
    micMessage.value = '';
    micError.value = false;
    void loadSessions(true);
  } catch (error) {
    submitError.value = why(error);
  } finally {
    submitting.value = false;
    orbState.value = 'idle';
  }
}

function continueAfterFeedback(): void {
  if (pendingReplyId.value) {
    const next = new Set(hiddenTurnIds.value);
    next.delete(pendingReplyId.value);
    hiddenTurnIds.value = next;
    pendingReplyId.value = '';
  }
  feedback.value = null;
  submitError.value = '';
}

function editTranscription(): void {
  if (!lastSubmittedText.value) return;
  editor.value = lastSubmittedText.value;
  transcriptSource.value = 'text_fallback';
  micError.value = false;
  micMessage.value = '已把上一条转写填回编辑区，可修改后重新提交。';
  void nextTick(() => editorRef.value?.focus());
}

function retryTurn(): void {
  if (!lastSubmittedText.value) return;
  editor.value = lastSubmittedText.value;
  transcriptSource.value = 'text_fallback';
  feedback.value = null;
  submitError.value = '';
  micError.value = false;
  micMessage.value = '已把上一句填回转写区，可修改后重新提交（本轮原文仍保留在会话记录中）。';
  void nextTick(() => editorRef.value?.focus());
}

function playText(text: string, turnId?: string): void {
  const id = turnId || 'reply';
  ttsError.value = '';
  const ok = speak(text, {
    lang: 'en-US',
    onStart: () => {
      orbState.value = 'speaking';
      playingTurnId.value = id;
    },
    onEnd: () => {
      if (orbState.value === 'speaking') orbState.value = 'idle';
      if (playingTurnId.value === id) playingTurnId.value = '';
    },
    onError: message => {
      ttsError.value = message;
    },
  });
  if (!ok && !ttsError.value) ttsError.value = '当前浏览器无法朗读该回复。';
}

/* ---------- feedback presentation (real fields only) ---------- */
function scoreText(value: number | null | undefined, missing: string): string {
  return value === null || value === undefined ? missing : String(value);
}

function bandLabel(band?: string): string {
  if (band === 'good') return '良好（文本）';
  if (band === 'developing') return '待提升（文本）';
  if (band === 'empty') return '无文本';
  return band || '—';
}

const feedbackSuggestions = computed<string[]>(() => {
  const fb = feedback.value;
  if (!fb) return [];
  const items: string[] = [];
  const wordCount = typeof fb.word_count === 'number' ? fb.word_count : 0;
  const ratio = typeof fb.unique_ratio === 'number' ? fb.unique_ratio : null;
  if (wordCount === 0) {
    items.push('本次没有识别到英文单词，请用完整英文句子回答，例如先说明对象，再补充原因或例子。');
  } else {
    if (wordCount < 8) items.push(`本次仅 ${wordCount} 词：建议补充原因或例子，把回答扩展到至少 8 词。`);
    else if (fb.text_band === 'good') items.push(`本次 ${wordCount} 词，文本长度达到「良好」等级；可以再补一个具体细节让回答更完整。`);
    if (fb.text_band === 'developing') items.push('文本等级为「待提升」：回应任务提示时可以写得更完整（主语 + 谓语 + 宾语/原因）。');
    if (ratio !== null) {
      if (ratio < 0.6) items.push(`词汇多样度 ${ratio} 偏低：尝试换用不同的动词或形容词，避免重复同一个词。`);
      else items.push(`词汇多样度 ${ratio}：用词变化还可以，继续保持。`);
    }
    items.push('以上建议只依据词数、词汇多样度与文本等级等真实文本统计，不包含发音评价。');
  }
  return items;
});

function sessionTurnCount(item: SpeakingSession): number {
  return (item.turns || []).length;
}

function lastTurnPreview(item: SpeakingSession): string {
  const turns = item.turns || [];
  for (let i = turns.length - 1; i >= 0; i--) {
    if (turns[i].role === 'user' && turns[i].text) return turns[i].text;
  }
  return turns.length ? turns[turns.length - 1].text || '' : '';
}

/* ---------- context & lifecycle ---------- */
watch([() => session.value?.scenario_title, () => session.value?.scenario_id, () => feedback.value, () => pendingReplyId.value], () => {
  const title = session.value?.scenario_title || '';
  store.setAssistantContext({page: '口语', word: '', detail: title || '情景口语陪练'});
}, {immediate: true});

onMounted(() => {
  void loadScenarios();
  void loadSessions();
});

onUnmounted(() => {
  disposed = true;
  stopSpeaking();
  try {
    recognition?.abort();
  } catch {/* ignore */}
  void stopLocalMeter(false);
  store.setAssistantContext({page: '口语', word: '', detail: ''});
});
</script>

<template>
  <div class="wf-page">
    <!-- Lobby -->
    <template v-if="!session">
      <div class="wf-page-head">
        <div class="wf-stack-sm">
          <p class="wf-eyebrow">SPEAKING STUDIO</p>
          <h1 class="wf-h1">AI 口语陪练</h1>
          <p class="wf-muted">选一个真实情景开始对话或朗读。当前服务只做文本转写评估，不报告发音分或音素分。</p>
        </div>
        <div class="wf-row">
          <AssistantTrigger />
          <button type="button" class="wf-btn wf-btn-ghost" :class="{'is-busy': scenariosLoading || sessionsLoading}" :disabled="scenariosLoading || sessionsLoading" @click="loadScenarios(); loadSessions()">
            <AppIcon name="refresh" :size="16" :class="{'wf-spin': scenariosLoading || sessionsLoading}" />
            <span>刷新</span>
          </button>
        </div>
      </div>

      <p class="wf-alert wf-alert-info" data-testid="speaking-privacy-note">
        <AppIcon name="info" :size="18" />
        <span>隐私：音频不上传，文本仅用于评估。浏览器语音转写（若可用）在本机生成文本；服务端只保存文本与可选录音元数据。</span>
      </p>
      <p v-if="sessionError" class="wf-alert" role="alert">
        <AppIcon name="alert" :size="18" />
        <span>{{ sessionError }}</span>
      </p>

      <div class="wf-stack-lg">
        <section class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">SCENARIOS</p>
              <h2 class="wf-h2">选择情景</h2>
              <p class="wf-muted">情景与开场白来自 /p13/speaking/scenarios（真实接口）。</p>
            </div>
          </div>
          <p v-if="scenariosError" class="wf-alert" role="alert">
            <AppIcon name="alert" :size="18" />
            <span>{{ scenariosError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="loadScenarios()">重试</button>
          </p>
          <div v-else-if="scenariosLoading && !scenarios.length" class="wf-scenario-grid" aria-hidden="true">
            <div v-for="n in 3" :key="n" class="wf-skeleton" style="height: 236px; border-radius: 20px"></div>
          </div>
          <div v-else-if="!scenarios.length" class="wf-empty">
            <strong>暂无口语情景</strong>
            <span>后端返回空列表时会如实显示在这里，不会用虚构情景填充。</span>
          </div>
          <div v-else class="wf-scenario-grid">
            <SpotlightCard v-for="scenario in scenarios" :key="scenario.id" class="wf-card wf-scenario-card wf-lift">
              <div class="wf-chip-row">
                <span class="wf-chip wf-chip-accent">{{ scenario.level }}</span>
                <span class="wf-chip">{{ modeLabel(scenario.mode) }}</span>
              </div>
              <h3 class="wf-h3">{{ scenario.title }}</h3>
              <p class="wf-muted">{{ scenario.prompt }}</p>
              <p class="wf-scenario-opening">{{ scenario.opening }}</p>
              <div class="wf-actions">
                <button
                  type="button"
                  class="wf-btn wf-btn-primary"
                  :class="{'is-busy': startingId === scenario.id}"
                  :data-testid="'speaking-start-' + scenario.id"
                  v-ripple
                  :disabled="startingId !== ''"
                  @click="startScenario(scenario)"
                >
                  <AppIcon name="mic" />
                  <span>{{ startingId === scenario.id ? '正在创建会话…' : '开始练习' }}</span>
                </button>
              </div>
            </SpotlightCard>
          </div>
        </section>

        <section class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">HISTORY</p>
              <h2 class="wf-h2">历史会话</h2>
              <p class="wf-muted">历史记录来自 GET /p13/speaking/sessions，可点击恢复。</p>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :class="{'is-busy': sessionsLoading}" :disabled="sessionsLoading" @click="loadSessions()">
              <AppIcon name="refresh" :size="16" :class="{'wf-spin': sessionsLoading}" />
              <span>刷新历史</span>
            </button>
          </div>
          <p v-if="sessionsError" class="wf-alert" role="alert">
            <AppIcon name="alert" :size="18" />
            <span>{{ sessionsError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="loadSessions()">重试</button>
          </p>
          <div v-else-if="sessionsLoading && !sessions.length" class="wf-history-grid" aria-hidden="true">
            <div v-for="n in 3" :key="n" class="wf-skeleton" style="height: 112px; border-radius: 16px"></div>
          </div>
          <div v-else-if="!sessions.length" class="wf-empty" data-testid="speaking-history-empty">
            <strong>还没有口语练习会话</strong>
            <span>开始第一个情景后，会话会保存在你的账号里，可随时恢复继续。</span>
          </div>
          <div v-else class="wf-history-grid">
            <button
              v-for="item in sessions"
              :key="item.session_id"
              type="button"
              class="wf-history-card"
              :data-testid="'speaking-history-' + item.session_id"
              :disabled="loadingSessionId !== ''"
              @click="resumeSession(item.session_id)"
            >
              <span class="wf-row wf-between">
                <b>{{ item.scenario_title || item.scenario_id }}</b>
                <span class="wf-chip wf-chip-plain">{{ modeLabel(item.mode) }}</span>
              </span>
              <span class="wf-muted">{{ sessionTurnCount(item) }} 轮 · {{ formatDateTime(item.updated_at) }}</span>
              <span v-if="lastTurnPreview(item)" class="wf-muted">最近：{{ lastTurnPreview(item).slice(0, 56) }}{{ lastTurnPreview(item).length > 56 ? '…' : '' }}</span>
              <span class="wf-scene-progress">{{ loadingSessionId === item.session_id ? '正在恢复…' : '点击恢复会话' }}</span>
            </button>
          </div>
        </section>
      </div>
    </template>

    <!-- Active session -->
    <template v-else>
      <div class="wf-page-head">
        <div class="wf-stack-sm">
          <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" data-testid="speaking-back" style="align-self: flex-start" @click="backToLobby">
            <AppIcon name="arrow-left" :size="16" />
            <span>返回情景</span>
          </button>
          <p class="wf-eyebrow">SPEAKING SESSION</p>
          <h1 class="wf-h1">{{ session.scenario_title || '口语练习' }}</h1>
          <div class="wf-chip-row">
            <span class="wf-chip">{{ modeLabel(session.mode) }}</span>
            <span v-if="session.scenario?.level" class="wf-chip wf-chip-accent">{{ session.scenario.level }}</span>
            <span class="wf-chip wf-chip-plain">会话 {{ session.session_id }}</span>
          </div>
          <p v-if="scenarioHint" class="wf-muted">任务提示：{{ scenarioHint }}</p>
        </div>
        <AssistantTrigger />
      </div>

      <p v-if="submitError" class="wf-alert" role="alert" data-testid="speaking-submit-error">
        <AppIcon name="alert" :size="18" />
        <span>提交失败：{{ submitError }}</span>
        <button type="button" class="wf-btn wf-btn-sm" :disabled="submitting || !editor.trim()" @click="submitTurn">重新提交</button>
      </p>

      <div class="wf-speak-grid">
        <div class="wf-chat">
          <section class="wf-card wf-card-lg">
            <div class="wf-chat-head">
              <div class="wf-stack-sm">
                <p class="wf-eyebrow">DIALOGUE</p>
                <h2 class="wf-h2">对话与转写</h2>
              </div>
              <span class="wf-chip wf-chip-plain">{{ visibleTurns.length }} 条消息</span>
            </div>
            <p v-if="session.note" class="wf-muted" style="margin-bottom: 10px">{{ session.note }}</p>
            <div class="wf-chat-log" aria-live="polite">
              <div v-if="!visibleTurns.length" class="wf-empty">
                <strong>还没有对话内容</strong>
                <span>在下方输入一句英文并提交，或点击「开始录音转写」。</span>
              </div>
              <div
                v-for="(turn, turnIndex) in visibleTurns"
                :key="turn.turn_id || turnIndex"
                class="wf-bubble"
                :class="turn.role === 'user' ? 'user' : 'assistant'"
              >
                <div class="wf-bubble-meta">
                  <span class="wf-bubble-role">{{ roleLabel(turn.role) }}</span>
                  <span>{{ sourceLabel(turn.source) }}</span>
                  <span v-if="turn.evaluation && turn.evaluation.word_count !== undefined">文本评估：{{ turn.evaluation.word_count }} 词</span>
                </div>
                <span>{{ turn.text }}</span>
                <div v-if="turn.role === 'assistant'" class="wf-bubble-actions">
                  <button
                    type="button"
                    class="wf-btn wf-btn-soft wf-btn-sm"
                    :data-testid="'speaking-play-' + (turn.turn_id || turnIndex)"
                    :aria-label="'播放助教回复：' + turn.text.slice(0, 24)"
                    @click="playText(turn.text, turn.turn_id || String(turnIndex))"
                  >
                    <AppIcon name="volume" :size="15" />
                    <span>播放</span>
                  </button>
                </div>
              </div>
            </div>
          </section>

          <!-- real text-only feedback card -->
          <section v-if="feedback" class="wf-feedback" data-testid="speaking-feedback">
            <div class="wf-row wf-between">
              <div class="wf-stack-sm">
                <p class="wf-eyebrow">TEXT FEEDBACK</p>
                <h2 class="wf-h2">本轮文本反馈</h2>
              </div>
              <span class="wf-chip wf-chip-plain">feedback_type: {{ feedback.feedback_type }}</span>
            </div>

            <div class="wf-feedback-metrics">
              <div class="wf-fb-metric" :class="{na: feedback.pronunciation_score === null || feedback.pronunciation_score === undefined}">
                <b data-testid="speaking-pronunciation">{{ scoreText(feedback.pronunciation_score, '发音未测') }}</b>
                <small>发音分（pronunciation_score）</small>
              </div>
              <div class="wf-fb-metric" :class="{na: feedback.phoneme_score === null || feedback.phoneme_score === undefined}">
                <b data-testid="speaking-phoneme">{{ scoreText(feedback.phoneme_score, '音素未测') }}</b>
                <small>音素分（phoneme_score）</small>
              </div>
              <div class="wf-fb-metric">
                <b data-testid="speaking-word-count">{{ feedback.word_count ?? '—' }}</b>
                <small>词数（word_count）</small>
              </div>
              <div class="wf-fb-metric">
                <b data-testid="speaking-unique-ratio">{{ feedback.unique_ratio ?? '—' }}</b>
                <small>词汇多样度（unique_ratio）</small>
              </div>
              <div class="wf-fb-metric">
                <b data-testid="speaking-text-band">{{ bandLabel(feedback.text_band) }}</b>
                <small>文本等级（text_band）</small>
              </div>
            </div>

            <div class="wf-feedback-comment" data-testid="speaking-comment">
              <b>服务端评语：</b>{{ feedback.comment }}
            </div>
            <p class="wf-muted">{{ feedback.disclaimer }}</p>
            <p v-if="feedback.acoustic_evaluated === false" class="wf-muted">acoustic_evaluated = false · acoustic_model = {{ feedback.acoustic_model ?? 'null' }}</p>

            <div>
              <p class="wf-label" style="margin-bottom: 4px">基于真实文本统计的中文建议</p>
              <ul class="wf-suggest">
                <li v-for="(item, i) in feedbackSuggestions" :key="i">{{ item }}</li>
              </ul>
            </div>

            <p class="wf-gap-note" data-testid="speaking-gap-note">
              当前服务仅返回文本统计与评语，未返回错误片段/英文改写；本页不会伪造分数、错误片段或英文改写。发音分与音素分为 null 表示未做声学评估。
            </p>

            <div class="wf-actions">
              <button type="button" class="wf-btn wf-btn-primary" data-testid="speaking-continue" v-ripple @click="continueAfterFeedback">
                <span>{{ pendingReply ? '继续（查看助教回复）' : '继续' }}</span>
                <AppIcon name="arrow-right" />
              </button>
              <button type="button" class="wf-btn wf-btn-ghost" data-testid="speaking-retry" @click="retryTurn">重试本轮</button>
              <button type="button" class="wf-btn wf-btn-ghost" data-testid="speaking-edit" @click="editTranscription">编辑转写</button>
            </div>
            <p v-if="pendingReply" class="wf-muted">助教回复已保存在会话中，但按产品要求先不显示；点击「继续（查看助教回复）」后再进入对话流。</p>
          </section>

          <!-- composer -->
          <section class="wf-chat-compose">
            <label class="wf-field" for="wf-speaking-editor">
              <span>你的英文回答 / 可编辑转写（{{ transcriptSource === 'browser_speech_recognition' ? '浏览器语音转写' : '文字输入' }}）</span>
              <textarea
                id="wf-speaking-editor"
                ref="editorRef"
                v-model="editor"
                class="wf-input"
                rows="3"
                maxlength="3000"
                data-testid="speaking-editor"
                placeholder="输入英文句子，例如 I would like to borrow a book about travel."
                :disabled="submitting"
              ></textarea>
            </label>
            <div v-if="recording || transcription" class="wf-word-sentence" style="padding: 10px 12px">
              <p class="wf-muted" role="status" aria-live="polite">
                {{ recording ? '录音中（仅本地）' : '浏览器转写' }}：{{ transcription || '等待语音…' }}
              </p>
              <div v-if="recording" class="wf-level-meter" aria-hidden="true">
                <i v-for="n in 8" :key="n" :style="{height: Math.max(12, Math.round(audioLevel * (40 + n * 6))) + '%'}"></i>
              </div>
            </div>
            <div class="wf-actions">
              <button
                type="button"
                class="wf-btn"
                :class="[recording ? 'wf-btn-accent' : 'wf-btn-soft', {'is-recording': recording}]"
                data-testid="speaking-mic"
                :disabled="submitting"
                :aria-pressed="recording"
                @click="toggleRecording"
              >
                <AppIcon name="mic" />
                <span>{{ recording ? '停止录音并转写' : '开始录音转写' }}</span>
              </button>
              <button
                type="button"
                class="wf-btn wf-btn-primary"
                :class="{'is-busy': submitting}"
                data-testid="speaking-send"
                v-ripple
                :disabled="submitting || !editor.trim()"
                @click="submitTurn"
              >
                <AppIcon name="send" :size="17" />
                <span>{{ submitting ? '评分中…' : '提交评估' }}</span>
              </button>
            </div>
            <p v-if="micMessage" class="wf-mic-message" :class="{warn: micError}" role="status" data-testid="speaking-mic-message">{{ micMessage }}</p>
            <p v-if="localOnlyNote" class="wf-muted" data-testid="speaking-local-note">{{ localOnlyNote }}</p>
            <p class="wf-muted">
              隐私说明：音频不上传，文本仅用于评估。录音只在本机处理，服务器仅保存文本与录音元数据（server_audio_bytes=0）。
              <template v-if="!srAvailable">当前浏览器不支持浏览器端语音转写（SpeechRecognition），请使用文字输入。</template>
            </p>
          </section>
        </div>

        <!-- right status column -->
        <aside class="wf-card wf-status-card" aria-label="口语状态">
          <StateOrb :state="orbState" />
          <p class="wf-muted" data-testid="speaking-orb-desc">{{ orbDescription }}</p>
          <div class="wf-stack-sm" style="width: 100%">
            <div class="wf-row wf-between">
              <span class="wf-muted">会话模式</span>
              <span class="wf-chip">{{ modeLabel(session.mode) }}</span>
            </div>
            <div class="wf-row wf-between">
              <span class="wf-muted">消息轮次</span>
              <span class="wf-chip wf-chip-plain">{{ sessionTurnCount(session) }}</span>
            </div>
            <div class="wf-row wf-between">
              <span class="wf-muted">评估类型</span>
              <span class="wf-chip wf-chip-plain">text_only</span>
            </div>
          </div>
          <p v-if="ttsError" class="wf-alert wf-alert-warn" role="alert" style="margin: 0" data-testid="speaking-tts-error">{{ ttsError }}</p>
          <p class="wf-privacy-note">
            音频不上传，文本仅用于评估。播放助教回复使用浏览器语音合成（speechSynthesis），不使用外部服务。
          </p>
        </aside>
      </div>
    </template>
  </div>
</template>
