# 语音链路验证报告（WF-VNEXT 本轮）

- 日期：2026-12-09
- 设备：`emulator-5554`（Medium_Phone AVD，API 17 对应 Android 17 预览镜像）
- 一句话结论：**TTS 播放链路在本机真实可用（绑定成功 + 语音资源已加载）；录音与 ASR 完全没有实现（无一行相关代码），因此「跟读」「发音评估」不成立，G07 无法关闭。**

---

## 1. 能力分层实测

| 层 | 实现 | 实测 | 结论 |
|---|---|---|---|
| 麦克风采集 | **无代码** | — | NOT_IMPLEMENTED |
| 音频处理 | **无代码** | — | NOT_IMPLEMENTED |
| ASR 语音识别 | **无代码** | — | NOT_IMPLEMENTED |
| 文本分析 | 有（后端 preview） | 契约测试通过 | MOCK_ONLY |
| TTS 语音合成 | 有（`TtsHelper`） | **绑定成功，语音包已加载** | PARTIAL |
| 播放 | 交给系统 TTS 引擎 | 无崩溃、无异常 | PARTIAL（不可闻听验证） |

### 代码层证据

```
$ grep -rl "SpeechRecognizer|TextToSpeech|MediaRecorder|AudioRecord" app/src/main/java
app/src/main/java/com/myapp/myapplication/core/utils/TtsHelper.java
```

**只有 TtsHelper 命中。** 全仓库没有 `SpeechRecognizer`、没有 `MediaRecorder`、没有 `AudioRecord`，即：
- 没有任何录音能力（无法采集用户语音）；
- 没有任何语音识别能力（无法把用户语音转成文本）；
- 没有任何发音评估能力（无法给音素级、重音、流利度评分）。

### 设备层证据

```
$ adb shell dumpsys package com.google.android.tts | grep versionName
versionName=googletts.google-speech-apk_20261026.00_p0.1007071969

$ adb logcat | grep TextToSpeech
I TextToSpeech: Sucessfully bound to com.google.android.tts
D TextToSpeechManagerPerUserService: Connected successfully to TTS engine: com.google.android.tts
I native: Done loading all resources from: {/data/user_de/0/com.google.android.tts/files/superpacks/en-us/en-us-x-multi-seanet-r85}
```

完整日志：`evidence/WF-VNEXT/voice/tts-bind-and-voice-data.log`（281 行）。

操作路径：词汇页 → `address` → 单词详情 → 点「美 /əˈdres/」→ 无崩溃、无异常、无 Toast（说明 `speak()` 返回成功，而非静默失败）。截图：`evidence/WF-VNEXT/ui/tts-feedback-toast.png`。

> 需要如实说明的限制：模拟器没有可听输出，我**无法证明「用户真的听到了声音」**，只能证明「引擎绑定成功、en-us 语音资源已加载、utterance 提交未报错」。因此 TTS 记为 PARTIAL 而不是 PASS。

---

## 2. 本轮修复的真实缺陷

### 2.1 发音按钮「静默失败」

**现象（代码可证）**：`TtsHelper` 原实现

```java
tts.setLanguage(locale);          // 返回值被丢弃
tts.speak(...);                   // 返回值被丢弃
```

- 引擎未就绪（异步初始化未完成）时直接 `return`，无任何反馈；
- 设备无默认引擎或缺少对应语言包时，`setLanguage` 返回 `LANG_MISSING_DATA / LANG_NOT_SUPPORTED`，同样静默；
- 用户看到的是「点了没反应」，无法区分「没声音」和「没点中」。

**设备侧风险确认**：`adb shell settings get secure tts_default_synth` → `null`（未显式绑定默认引擎）。此状态下不同 ROM 行为不一致，存在真实的「静默无声」风险面。

**修复**：

- `speak()` / `speakUs()` / `speakUk()` 改为返回 `boolean`；
- 检查 `setLanguage` 的 `LANG_MISSING_DATA / LANG_NOT_SUPPORTED`，检查 `speak()` 是否返回 `SUCCESS`；
- 新增 `isUnavailable()`，区分「引擎缺失」与「引擎正在初始化」；
- `WordDetailActivity` 新增 `speakOrExplain()`：播放失败时给出明确文案
  - 引擎缺失 → `tts_unavailable`：「系统未安装可用的语音引擎…请先在系统设置中启用文字转语音（TTS）」
  - 尚未就绪 → `tts_not_ready`：「语音引擎正在准备中，请稍后再试」

**验证**：本机 TTS 可用，因此未触发提示路径（点击后无 Toast 即为成功路径）；失败路径由返回值语义保证，未在真机复现「无引擎」场景——这一点不夸大。

### 2.2 仍存在的语音缺陷（未修，如实记录）

| 缺陷 | 影响 |
|---|---|
| `RECORD_AUDIO` 已声明但无任何录音代码 | 权限过度申请；上架审核与隐私合规风险 |
| 无播放速率控制 | 无法「慢速跟读」（P5.3 要求） |
| 无音频焦点处理 | 播放中接电话/其他应用播放音乐时行为未定义 |
| `QUEUE_FLUSH` 固定 | 连续点多个单词会打断前一个，无队列策略 |
| 依赖系统 TTS | 音色/口音质量不可控，无法保证英式发音真实为英式（取决于引擎是否有 en-GB 包） |

---

## 3. 与「不得伪造发音评分」约束的对照

这一条**守住了**：

- `speaking/analyze` 请求体只有 `mode / reference_text / transcript`，**没有任何音频数据字段**；
- 响应中的 `pronunciation_note` 来自 preview 或文本分析，不是音素级评分；
- 从未出现「发音准确率 87%」「重音正确」这类无依据指标；
- `AISpeakingActivity` 的输入是 `etTranscript`（文本框），代码里 `is_voice=False` 固定传文本。

因此现有口语模块的定位应描述为：**文本口语陪练 + TTS 示范朗读**，**不是**跟读评分。任何把它宣传成「AI 发音纠正」的说法都不成立。

---

## 4. P5 验收结论

| P5 条目 | 状态 | 依据 |
|---|---|---|
| 5.1 语音能力分层 | **PARTIAL** | TTS + 文本分析有；采集/ASR 缺 |
| 5.2 单词跟读 | **NOT_IMPLEMENTED** | 无录音、无识别、无对比 |
| 5.3 句子跟读 | **NOT_IMPLEMENTED** | 同上，且无变速播放 |
| 5.4 AI 情景口语 | **MOCK_ONLY** | 多轮对话有落库与历史，回复为 preview |
| 5.5 口语反馈 | **PARTIAL** | 只有文本层反馈，无音频层 |
| 5.6 权限与生命周期 | **PARTIAL** | 7 处 `TtsHelper` 均在 `onDestroy` 调用 `shutdown()`；但 `RECORD_AUDIO` 无对应实现 |
| 5.7 真机验收 | **BLOCKED** | 无真机、无麦克风 |

---

## 5. 关闭 G07 的最小路径

1. **先删/后加权限**：若无录音计划，移除 `RECORD_AUDIO`；若有，则按 2 接入实现。
2. **单词跟读（成本最低）**：`SpeechRecognizer`（系统免费，无需联网 Key）+ `AudioRecord` 存临时文件 → 识别文本与目标词做归一化比对（精确/编辑距离），只对外呈现「识别到了什么 / 是否匹配」，不编造音素分。
3. **句子跟读**：同一套，增加 `TextToSpeech.setSpeechRate(0.7f)` 慢速播放与漏词对比。
4. **发音评估**：仅当接入专门服务（如 Azure Pronunciation Assessment）后才提供音素/重音/流利度，并在 UI 标注评分来源与局限。
5. **真机验证清单**：权限拒绝、永久拒绝、来电中断、切后台、耳机断开、识别超时、无语音输入、退出后资源释放。

前 1–3 步不依赖付费服务，只需一台带麦克风的真机；第 4 步需要额外服务与预算，须先取得用户授权。
