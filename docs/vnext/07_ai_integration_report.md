# AI 集成报告（WF-VNEXT 本轮）

- 日期：2026-12-09
- 结论：**BLOCKED —— 真实模型调用 0 次。** 后端 Provider 架构、`is_preview` 机制、结构化返回与异常分支**已存在且被测试覆盖（preview 分支）**，但没有凭证，无法产生任何真实调用证据。

---

## 1. 现状核实（基于实际代码，非报告转述）

### 1.1 Provider 架构

`wordflow-backend/app/services/ai/provider.py`：

```python
def get_llm_provider() -> BaseLLMProvider | None:
    if settings.llm_api_key and settings.llm_api_key.strip():
        return OpenAICompatibleProvider(
            base_url=settings.llm_base_url,
            api_key=settings.llm_api_key,
            model=settings.llm_model,
            timeout_sec=settings.llm_timeout_sec,
        )
    return None
```

已具备的能力（读代码确认，非推测）：

| 能力 | 状态 |
|---|---|
| OpenAI-compatible 接口 | 有（`base_url` + `model` 可配，兼容 DeepSeek 等服务） |
| 服务端持有 Key | 有（`llm_api_key` 只在后端 `.env`，Android 侧不落任何模型 Key） |
| 超时 | 有（`llm_timeout_sec`） |
| 重试 + 结构化纠偏 | 有（首次解析失败会追加 "Return one valid JSON object without Markdown." 再试一次） |
| 错误码分层 | 有（`50202` 网络不可达 / `50203` 返回非法数据） |
| Token 用量统计 | 有（`LLMResponse.prompt_tokens / completion_tokens`，取自 `usage`） |
| 预览回退 | 有（`provider is None` → `is_preview = True`） |

### 1.2 路由规模

实际 24 条（`grep @router.(get|post|put|delete|patch)` 计数），与验收基线一致：

- `ai_extended.py`：对话创建 / 发消息 / 读对话 / speaking 分析 / writing 批改 / reading 生成 / OCR 分析（7 条）
- `ai_exam.py`：真题解析（1 条）
- `ai_story.py`：故事生成 / 读取 / 语境分析（3 条）
- `exams.py`：考试系统、试卷、导入、作答、交卷、错题（10 条）
- `stats_sync.py`：复习提交、统计看板（2 条）
- `health.py`：健康检查、设置（2 条，其中含 `llm_configured: bool(settings.llm_api_key.strip())`）

### 1.3 `is_preview` 传播

`is_preview` 在 `ai_exam.py`、`ai_extended.py`（对话/口语/写作/阅读/OCR 五个入口）、`ai_story.py` 全部透传到响应体，Android 侧据此区分「真实结果」与「预览内容」。这一机制**本轮未改动**。

---

## 2. 为什么是 BLOCKED

| 前置条件 | 实际 |
|---|---|
| `wordflow-backend/.env` 存在 | **不存在**，只有 `.env.example` |
| `llm_api_key` 已配置 | **空字符串**（`config.py` 默认 `""`） |
| 外网可达 | **不可达**（本轮实测 pypi / raw.githubusercontent 均返回 `000`） |
| 用户授权付费调用 | 未授权 |

因此：`get_llm_provider()` 恒返回 `None`，所有 AI 路由只会走 preview 分支。

**没有做的事**：没有伪造模型回复，没有把 preview 内容当作真实解析写入学习统计，没有在报告中声称「AI 能力已验证」。

---

## 3. 已覆盖的测试及其真实边界

`wordflow-backend/tests/test_ai_modules.py` 是 1 个用例覆盖 5 个模块（对话 / 口语 / 写作 / 阅读 / OCR），断言的是**响应结构**：

```python
assert "resilient" in d_msg.json()["data"]["used_target_words"]
assert "pronunciation_note" in sp.json()["data"]
assert "style_suggestions" in wr.json()["data"]
```

必须明确标注：**这是 preview 分支的契约测试，属于 MOCK_ONLY，不是 AI 能力验收。**

- 它不能证明模型能返回合法 JSON；
- 不能证明超时/重试/50202/50203 在真实网络下行为正确；
- 不能证明 Token 统计真实；
- 不能证明结构化字段在模型自由生成下依然完整。

后端 pytest 总计 20 项通过，其中 AI 相关为上述 preview 契约，其余为考试、同步、健康、Alembic 接管等。

---

## 4. 与 P4 验收条目的对齐

| P4 条目 | 状态 | 说明 |
|---|---|---|
| 4.1 Provider 架构 | **PARTIAL** | 架构完整；连接测试、并发控制、请求预算、调用日志未见实现 |
| 4.2 状态管理 | **PARTIAL** | 未配置/预览/异常已区分；取消、超时、额度不足在 Android 侧无统一 UI 态 |
| 4.3 AI 单词导师 | **MOCK_ONLY** | 有入口与预览内容，无真实讲解 |
| 4.4 语境分析 | **MOCK_ONLY** | 有结构化返回，无真实模型 |
| 4.5 阅读陪练 | **MOCK_ONLY** | `reading/generate` 存在，预览分支 |
| 4.6 写作批改 | **MOCK_ONLY** | 有 `ai_practice_record` 落库与历史，无真实反馈 |
| 4.7 翻译训练 | **NOT_IMPLEMENTED** | 未见独立翻译训练入口 |
| 4.8 真题解析 | **MOCK_ONLY** | `ai_exam.py` 有解析路由，无真实答案比对 |
| 4.9 学习诊断 | **NOT_IMPLEMENTED** | 无基于真实学习事件的诊断 |
| 4.10 结构化输出校验 | **PARTIAL** | 后端有 JSON 解析与重试；未见 JSON Schema 级校验 |
| 4.11 真实验收 | **BLOCKED** | 0 次真实调用 |

---

## 5. 关闭 G06 的最小路径

按依赖顺序，只需三步：

1. **配置凭证**：在 `wordflow-backend/.env` 写入
   ```
   LLM_BASE_URL=https://api.deepseek.com/v1
   LLM_API_KEY=<服务端密钥>
   LLM_MODEL=deepseek-chat
   LLM_TIMEOUT_SEC=60
   ```
   Key 只放服务端，不写入 Android，不进备份，不进报告。
2. **连通性自检**：`GET /api/v1/health` 应返回 `"llm_configured": true`；这是零成本验证，不消耗 Token。
3. **小预算真实调用**（建议上限 5 次请求，每功能 1 次）：单词讲解 / 语境分析 / 真题解析 / 写作批改 / 学习诊断，记录模型名、耗时、prompt+completion tokens、结构化校验结果、`is_preview=false`。

完成 1–3 后，G06 可从 BLOCKED → PASS；在此之前任何「AI 已就绪」的说法都不成立。

---

## 6. 风险提示（供上线前处理）

1. **预览缓存命中真实请求**：若缓存键未包含 provider/model/prompt 版本，配置真实模型后可能直接返回旧预览内容。当前未见缓存层，因此暂不构成缺陷，但接入缓存时必须带全维度键。
2. **AI 覆盖核实答案**：真题解析必须只读 `verified_answer`，冲突时提示而非改写。该约束当前无测试守卫，建议补一条。
3. **预览数据污染统计**：`is_preview=true` 的记录不得进入学习事件与诊断。目前 Android 侧已区分展示，但缺少「禁止写入」的断言。
