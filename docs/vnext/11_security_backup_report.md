# 安全与备份报告（WF-VNEXT 本轮）

- 日期：2026-12-09
- 结论：**静态配置检查 PASS；JSON 备份的凭证隔离有真实断言 PASS；系统备份运行时验证 BLOCKED；跨设备合并 NOT_IMPLEMENTED；原始 v8 schema BLOCKED。**

---

## 1. 系统备份：静态配置（PASS）

`AndroidManifest.xml`：

```xml
android:allowBackup="true"
android:dataExtractionRules="@xml/data_extraction_rules"   <!-- API 31+ -->
android:fullBackupContent="@xml/backup_rules"              <!-- API ≤ 30 -->
```

`res/xml/backup_rules.xml` 与 `res/xml/data_extraction_rules.xml` **均**排除三个文件：

```xml
<exclude domain="database" path="wordflow_ai.db" />
<exclude domain="database" path="wordflow_ai.db-wal" />
<exclude domain="database" path="wordflow_ai.db-shm" />
```

规则里的文件名是硬编码字符串，**一旦数据库改名，排除就会失效且不会报错**。因此我实际核对了设备上的真实文件名：

```
$ adb shell run-as com.myapp.myapplication ls databases/
wordflow_ai.db
wordflow_ai.db-shm
wordflow_ai.db-wal
```

代码侧 `AppDatabase` 也是 `builder(context, "wordflow_ai.db")`。**三者一致，排除规则有效。**

### 代价（必须说清）

排除整个数据库意味着**学习数据也不进入系统备份/设备迁移**。这是有意取舍：库内 `user_settings` 表同时存放 `client_token` 与学习设置，无法只排除凭证列。用户换机的数据迁移只能走 App 内 JSON 导出/导入。

---

## 2. JSON 备份：凭证隔离（PASS，有断言）

`LearningBackupRepository` 对 `user_settings` 表做**白名单**而非黑名单：

```java
private static final String SAFE_SETTINGS = "setting_key = 'theme_mode'";

if ("user_settings".equals(table) && !"theme_mode".equals(row.get("setting_key").getAsString())) {
    continue;   // 其余设置项一律不导出
}
```

`ExamAndBackupTest.backupRoundTripIncludesReviewedWordsAndPreservesConnectionSettings` 的真实断言：

```java
assertFalse(backup.contains("source-test-token"));      // 凭证不出现
assertFalse(backup.contains("backup.example"));         // 服务器地址不出现
...
assertEquals("target-test-token", target...getByKeySync("client_token").value);   // 恢复不覆盖目标凭证
assertEquals("https://current.example/", target...getByKeySync("server_url").value);
```

这覆盖了 P8.3 的核心要求：**备份文件不含凭证，恢复不污染目标设备的连接配置。** 同时验证了学习记录往返（`reviewLogDao().countTotalSinceSync(0)`）与主题偏好（`ThemePreferences.exportBackup()`）。

---

## 3. 运行时备份验证：BLOCKED

未执行，原因是环境不具备：

- `bmgr backupnow` 需要在可用的 Google 备份传输服务下运行，模拟器镜像无可用 transport；
- `adb backup` 在 API 31+ 已废弃且默认拒绝；
- 设备迁移（D2D）无法在单台模拟器上构造。

**没有做的事**：没有把「静态 XML 看着对」当成「运行时验证通过」。因此此项记为 BLOCKED，而非 PASS。

恢复网络与可用 transport 后的最小验证步骤：

1. `bmgr enabled && bmgr transport <transport>`；
2. `bmgr backupnow com.myapp.myapplication` 后 `bmgr list transports` / 日志确认包被处理；
3. `adb shell dumpsys backup` 检查 `wordflow_ai.db*` 是否在排除集；
4. 反证实验：临时把 `allowBackup` 改为 `false` 或去掉排除，确认差异，避免「本来就没备份任何东西」造成的假阳性。

---

## 4. 凭证与学习数据混合存储：风险成立（PARTIAL）

设备实测确认：`client_token`、`server_url` 与 `theme_mode`、学习统计共处同一 `user_settings` 表、同一 SQLite 文件。

| 风险 | 现状 |
|---|---|
| 凭证进入系统备份 | 已规避（整库排除） |
| 凭证进入 JSON 备份 | 已规避（白名单） |
| 凭证随学习数据一起被 root/导出泄漏 | **仍存在**（同库同表，无加密） |
| 凭证误入日志 | 未见打印凭证的日志语句 |

**建议（未实施，因涉及迁移风险）**：迁移到 `EncryptedSharedPreferences` 或独立库后，即可放开数据库系统备份，同时解决「换机必须手动导出」的体验缺陷。迁移必须做到：读取旧值 → 写入安全存储 → 校验成功后才删除旧行，失败则保留旧行不破坏学习数据。

**明确没有做**：没有把「整库加密」当作没有迁移方案的补丁。

---

## 5. 跨设备合并：NOT_IMPLEMENTED

代码中不存在任何冲突检测或合并逻辑。当前 JSON 恢复语义是**按表写入**，行为如下：

| 数据类型 | 当前行为 | 是否符合 P8.4 |
|---|---|---|
| 学习记录（review_log） | 直接插入，可能产生重复 | ✗ 无去重键 |
| 词条进度 | 覆盖同 progressId | ✗ 无「更晚时间戳优先」判断 |
| 考试记录 | 按 attemptId 写 | ✗ 无版本/冲突标记 |
| 学习目标 | 单行表，后写覆盖 | ✗ 无历史保留 |
| 凭证/服务器地址 | **不合并**（白名单外） | ✓ |
| 主题 | 覆盖 | 可接受 |

P8.4 要求的「同一词条在两设备学习」「FSRS 状态按可信事件合并」全部缺失。**禁止**的做法（简单相加/平均 stability）在代码中尚不存在，因为没有合并代码——这是「未做」，不是「做错」。

---

## 6. Room 原始 v8：BLOCKED

| 途径 | 结果 |
|---|---|
| Git 历史提交 | **不可用**：该目录不是 Git 工作树（无 `.git`） |
| 旧 schema 文件 | `app/schemas/` 现有版本可查，无 v8 原件 |
| 历史构建产物 / 旧 APK | 未找到 |
| 合法保存的旧数据库 | 未找到 |

因此 v8 只能是**重建版本**。`RoomUpgradeMatrixTest` 的 `v1..v12 → v13` 12 条路径证明的是「迁移代码在给定 fixture 下不丢数据」，**不等于**「真实发布版 v8 的升级已验证」。报告中已按此区分，不把重建当原件。

---

## 7. 后端数据库迁移

`tests/test_database_takeover.py` 覆盖 Alembic 在 SQLite 上的启动接管（新库初始化、已有库接管）。项目声明范围仅为 SQLite，**未声称 PostgreSQL 通过**——也没有 SQLite 结果冒充 PostgreSQL 的情况。

---

## 8. P8 验收结论

| 条目 | 状态 |
|---|---|
| 8.1 系统备份静态/运行时 | **PARTIAL**（静态 PASS、运行时 BLOCKED） |
| 8.2 凭证与学习数据分离 | **PARTIAL**（风险已定位，未迁移） |
| 8.3 手动备份完善 | **PASS**（含真实负向断言） |
| 8.4 跨设备合并 | **NOT_IMPLEMENTED** |
| 8.5 原始 v8 | **BLOCKED** |
| 8.6 后端迁移 | **PASS**（SQLite 范围） |
| 8.7 新增结构均有迁移测试 | **PASS**（v13 有 12 条路径） |
