# ER 图（V1.3）

```mermaid
erDiagram
  USERS ||--|| USER_PROFILES : has
  USERS ||--|| USER_SETTINGS : configures
  USERS ||--o{ USER_DEVICES : connects
  USERS ||--o{ AUTH_SESSIONS : authenticates
  USERS ||--o{ CHECKIN_RECORDS : checks_in
  USERS ||--o{ USER_WORD_PROGRESS : learns
  USERS ||--o{ REVIEW_LOG : reviews
  USERS ||--o{ EXAM_ATTEMPT : practices
  USERS ||--o{ USER_WRONG_QUESTION : collects
  USERS ||--o{ AI_CONVERSATION : owns
  USERS ||--o{ SYNC_OPERATIONS : pushes
  USERS ||--o{ SYNC_CHANGES : receives
  EXAM_PAPER ||--o{ EXAM_ATTEMPT : contains
  EXAM_ATTEMPT ||--o{ USER_WRONG_QUESTION : produces
  AI_CONVERSATION ||--o{ AI_CONVERSATION_MESSAGE : contains
```
公共词库/真题在服务端只存一份；每个用户只存自己的进度、复习与答题记录，不为每个用户建独立数据库。
