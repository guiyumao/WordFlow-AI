/** Shared response shapes for the learner views (mirrors the backend JSON 1:1). */

export interface VocabPack {
  id: string;
  name: string;
  subtitle?: string;
  word_count: number;
  learned: number;
  due: number;
}

export interface VocabMeaning {
  pos: string;
  meaning: string;
}

export interface VocabExample {
  en: string;
  zh: string;
}

export interface VocabProgress {
  id?: string;
  word_id?: number;
  pack_id?: string;
  word_text?: string;
  reps?: number;
  mastery_level?: number;
  fsrs_state?: number;
  difficulty?: number;
  stability?: number;
  due_at?: number;
  is_due?: boolean;
  updated_at?: number;
}

export interface VocabWord {
  id: number;
  word: string;
  phonetic?: string;
  phonetic_us?: string;
  phonetic_uk?: string;
  meanings: VocabMeaning[];
  examples?: VocabExample[];
  example?: VocabExample | null;
  cue?: string;
  pack_id?: string;
  state?: string;
  progress?: VocabProgress | null;
}

export interface VocabQueueResponse {
  pack_id: string;
  mode: string;
  due_count: number;
  new_count: number;
  items: VocabWord[];
}

export interface VocabPackWordsResponse {
  pack_id: string;
  total: number;
  items: VocabWord[];
}

export interface VocabReviewResponse {
  progress: VocabProgress & {word_text: string};
  review: {
    id: string;
    rating: number;
    rating_name: string;
    phase?: string;
    interval_days: number;
    due_at: number;
    reviewed_at: number;
    model?: string;
  };
}

/* ---------- P13 speaking ---------- */

export interface SpeakingScenario {
  id: string;
  title: string;
  level: string;
  mode: 'read' | 'dialogue' | 'text' | string;
  opening: string;
  prompt: string;
  source_type?: string;
  license_status?: string;
}

export interface SpeakingEvaluation {
  feedback_type: string;
  pronunciation_score: number | null;
  phoneme_score: number | null;
  acoustic_evaluated: boolean;
  acoustic_model: string | null;
  disclaimer: string;
  text_band?: string;
  comment: string;
  word_count?: number;
  unique_ratio?: number;
}

export interface SpeakingTurn {
  turn_id?: string;
  role: 'user' | 'assistant' | string;
  text: string;
  source?: string;
  recording_ref?: string;
  evaluation?: SpeakingEvaluation;
  created_at?: string;
}

export interface SpeakingSession {
  session_id: string;
  scenario_id: string;
  scenario_title: string;
  mode: string;
  permission_denied: boolean;
  turns: SpeakingTurn[];
  created_at: string;
  updated_at: string;
  note?: string;
  privacy_note?: string;
  scenario?: SpeakingScenario;
  latest_evaluation?: SpeakingEvaluation;
}

export interface SpeakingRecording {
  recording_id: string;
  mime?: string;
  size?: number;
  duration_ms?: number;
  local_only?: boolean;
  server_audio_bytes?: number;
}

/* ---------- P11 coach ---------- */

export interface CoachExercise {
  question?: string;
  answer?: string;
  target_word?: string;
}

export interface CoachContent {
  summary?: string;
  tips?: string[];
  example?: string;
  exercise?: CoachExercise;
}

export interface CoachResponse {
  request_id: string;
  kind: string;
  status: 'ok' | 'degraded' | 'disabled' | string;
  source: string;
  valid?: boolean;
  stored?: boolean;
  reused?: boolean;
  cached?: boolean;
  content: CoachContent | null;
  degraded?: boolean;
  degraded_reason?: string | null;
  message?: string;
}

export interface CoachMeta {
  rules_version?: string;
  coach_mode?: string;
  coach_kinds?: Record<string, string>;
  lex_version?: string;
  lexicon_available?: boolean;
  [key: string]: unknown;
}

export interface CoachHistoryItem {
  request_id: string;
  kind: string;
  kind_label?: string;
  word?: string | null;
  source?: string;
  created_at?: number;
  completed_at?: number;
  content?: CoachContent | null;
  validation_passed?: boolean;
}
