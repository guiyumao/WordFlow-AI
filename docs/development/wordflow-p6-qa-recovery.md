# P6: QA reproducibility and speaking-turn recovery

Base: `wordflow-p5-speaking-coach` at `077f1ee1890e8ccf26cd11cfd775aacc06e4a113`.

## What changed

- Scene-pipeline reports create their output directory even when review/reconcile/refetch/tighten runs first. Scene tests use a fresh report directory under pytest's temporary root rather than writing to the checkout.
- Memory lesson replay uses a versioned synthetic fixture. It checks the exact returned schema and same-account cache reuse without access to archived model output or a model secret.
- Android saves only the confirmed text, conversation/request ID and input flags for one pending speaking turn. The draft is encrypted in the existing private, backup-excluded account store; recordings are never retained here. Sign-out or a new login clears it. The app does not issue the round if the draft or recovery marker could not be saved.
- Restoring a conversation first checks server history. If the matching scored turn was committed, the app restores the feedback and withholds the reply until **继续对话**. If history contains no result for the draft, it restores the sentence and offers retry with the original request ID, not an automatic resend. If history cannot be fetched, it can show the local sentence but waits to reconcile before retrying. A draft can be explicitly discarded; this does not undo a request the server already committed.
- No new Web functionality, Room migration, model credential or production deployment is included. The original single-turn evaluator is unchanged.

## Checks

- SQLite full suite: `167 passed, 6 skipped`, plus 4 passing subtests. The skips are 5 PostgreSQL-only tests and 1 Windows-only test.
- With a provider substitute, a failed turn leaves no score in history; a later successful retry exposes its request ID and feedback, and replaying that ID does not append another pair of messages.
- Five Java unit tests check feedback-first restoration, retry data, completed skip, conversation separation and invalid local drafts.
- These checks do not verify real model output, Android microphone permission, ASR/TTS, process death on a phone, or production PostgreSQL.

## Physical device acceptance still needed

1. Enter a scene, submit three confirmed sentences, and verify the role reply is absent and silent until **继续对话** for each scored turn.
2. Disconnect while scoring, force-stop the app, reopen under the same account, and verify the original sentence is available. After reconnecting, retry and look for exactly one user/reply pair.
3. After a score is displayed, force-stop before tapping Continue. Recover the conversation and verify it still shows the score and corrections first. Check the skip-without-score path separately.
4. Test microphone permission denial and grant, cancellation, returning from background, and playback/recording exclusion. Then sign into a different account and verify the first account's draft is absent.
