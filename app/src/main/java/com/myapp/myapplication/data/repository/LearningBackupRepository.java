package com.myapp.myapplication.data.repository;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.sqlite.db.SupportSQLiteDatabase;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.myapp.myapplication.core.backup.BackupMergePlanner;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.data.local.db.AppDatabase;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Local backup / restore.
 *
 * <p>Two restore modes exist on purpose:</p>
 * <ul>
 *   <li>{@link #restore} — full replace. Deletes and re-inserts. Correct when the user explicitly
 *       wants this phone to become exactly that file.</li>
 *   <li>{@link #merge} — additive merge driven by {@link BackupMergePlanner}. Never deletes, and
 *       reports rows it refused to overwrite. This is the safe default for "I also used another
 *       device" or "this file is a week old".</li>
 * </ul>
 *
 * <p>Format v2 adds the v14 planning tables; v1 files are still accepted and simply do not carry
 * them.</p>
 */
public final class LearningBackupRepository {
    private static final int MAX_BYTES = 64 * 1024 * 1024;
    private static final int FORMAT_VERSION = 2;
    private static final String APPEARANCE = "appearance";
    private static final String SAFE_SETTINGS = "setting_key = 'theme_mode'";
    private static final String LOCAL_PRACTICE_ONLY =
            "module <> '" + com.myapp.myapplication.worker.ScenePracticeSync.OUTBOX + "'";

    /** Tables added in v14. A format-1 backup legitimately lacks them. */
    private static final List<String> PLANNING_TABLES = Arrays.asList(
            "learning_goal_revision", "daily_study_plan", "study_task", "study_event");

    private static final List<String> TABLES = Arrays.asList(
            "user_settings", "vocabulary_pack", "word", "word_sense", "word_example", "pack_word",
            "user_word_progress", "word_collection", "word_collection_item", "review_log",
            "learning_plan", "study_session", "ai_story", "exam_paper", "exam_attempt",
            "wrong_question", "ai_practice_record",
            "achievement", "user_achievement", "check_in_record",
            "learning_goal_revision", "daily_study_plan", "study_task", "study_event");

    /** Tables added after format v1; older backups may legitimately miss them. */
    private static final Set<String> V1_OPTIONAL = new HashSet<>(Arrays.asList(
            "achievement", "user_achievement", "check_in_record"));

    /** Candidate timestamp columns, tried in order. */
    private static final List<String> TIMESTAMP_COLUMNS = Arrays.asList(
            "updated_at", "reviewed_at", "checked_at", "occurred_at", "generated_at",
            "created_at", "started_at", "unlocked_at");

    private final AppDatabase appDatabase;
    private final ThemePreferences preferences;

    public LearningBackupRepository(AppDatabase appDatabase, ThemePreferences preferences) {
        this.appDatabase = appDatabase;
        this.preferences = preferences;
    }

    public void write(OutputStream output) throws IOException {
        JsonObject backup = appDatabase.runInTransaction(() -> {
            SupportSQLiteDatabase db = appDatabase.getOpenHelper().getReadableDatabase();
            JsonObject tables = new JsonObject();
            for (String table : TABLES) {
                String where = backupWhere(table);
                String filter = where == null ? "" : " WHERE " + where;
                tables.add(table, readRows(db, table, filter));
            }
            JsonObject result = new JsonObject();
            result.addProperty("format_version", FORMAT_VERSION);
            result.addProperty("exported_at", System.currentTimeMillis());
            result.add("tables", tables);
            result.add(APPEARANCE, preferences.exportBackup());
            return result;
        });
        byte[] bytes = new GsonBuilder().serializeNulls().create().toJson(backup).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("备份超过 64 MB");
        output.write(bytes);
    }

    /** @return whether this file also restored appearance and reminder preferences */
    public boolean restore(InputStream input) throws IOException {
        String json = readBackup(input);
        JsonObject backup = JsonParser.parseString(json).getAsJsonObject();
        int version = readFormatVersion(backup);
        JsonObject tables = requireTables(backup, version, "文件与此版本的 WordFlow 备份格式不兼容");

        BooleanSupplier restorePreferences = null;
        if (backup.has(APPEARANCE)) {
            if (!backup.get(APPEARANCE).isJsonObject()) {
                throw new IllegalArgumentException("备份内的偏好设置格式无效");
            }
            restorePreferences = preferences.prepareRestore(backup.getAsJsonObject(APPEARANCE));
        }
        appDatabase.runInTransaction(() -> {
            SupportSQLiteDatabase db = appDatabase.getOpenHelper().getWritableDatabase();
            db.delete("user_settings", "setting_key LIKE 'learn.loop.%' OR setting_key IN ('learn.seed.1','lexicon.ecdict.1')", null);
            for (int i = TABLES.size() - 1; i >= 0; i--) {
                String table = TABLES.get(i);
                if (!tables.has(table)) continue;
                db.delete(table, backupWhere(table), null);
            }
            for (String table : TABLES) {
                if (!tables.has(table) || !tables.get(table).isJsonArray()) continue;
                restoreRows(db, table, tables.getAsJsonArray(table));
            }
            markRestoredForUpload(db);
        });
        if (restorePreferences == null) return false;
        if (!restorePreferences.getAsBoolean()) {
            throw new IOException("学习数据已恢复，但偏好设置写入失败");
        }
        return true;
    }

    /** What a merge would do, without doing it. */
    public static final class MergePreview {
        public final BackupMergePlanner.Plan plan;
        public final int formatVersion;
        /** Rows folded into an existing local row because they describe the same word. */
        public final int reconciled;

        MergePreview(BackupMergePlanner.Plan plan, int formatVersion, int reconciled) {
            this.plan = plan;
            this.formatVersion = formatVersion;
            this.reconciled = reconciled;
        }

        public String summary() {
            String base = plan.summary();
            return reconciled == 0 ? base : base + " · 并入本机同词记录 " + reconciled + " 条";
        }
    }

    /**
     * Computes the merge plan without writing anything. The UI shows this so the user can see, before
     * confirming, that the file is older than their phone and will not erase anything.
     */
    public MergePreview previewMerge(InputStream input) throws IOException {
        String json = readBackup(input);
        JsonObject backup = JsonParser.parseString(json).getAsJsonObject();
        int version = readFormatVersion(backup);
        JsonObject tables = requireTables(backup, version, "文件与此版本的 WordFlow 备份格式不兼容");
        return appDatabase.runInTransaction(() -> {
            SupportSQLiteDatabase db = appDatabase.getOpenHelper().getReadableDatabase();
            reconcileCheckinIds(db,tables);
            int reconciled = reconcileProgressIds(db, tables);
            return new MergePreview(buildPlan(db, tables, version), version, reconciled);
        });
    }

    /** Merges the file into the local database. Nothing is ever deleted. */
    public MergePreview merge(InputStream input) throws IOException {
        String json = readBackup(input);
        JsonObject backup = JsonParser.parseString(json).getAsJsonObject();
        int version = readFormatVersion(backup);
        JsonObject tables = requireTables(backup, version, "文件与此版本的 WordFlow 备份格式不兼容");
        return appDatabase.runInTransaction(() -> {
            SupportSQLiteDatabase db = appDatabase.getOpenHelper().getWritableDatabase();
            reconcileCheckinIds(db,tables);
            int reconciled = reconcileProgressIds(db, tables);
            BackupMergePlanner.Plan plan = buildPlan(db, tables, version);
            for (Map.Entry<String, BackupMergePlanner.TablePlan> entry : plan.tables.entrySet()) {
                String table = entry.getKey();
                BackupMergePlanner.TablePlan tablePlan = entry.getValue();
                if (tablePlan.pending() == 0) continue;
                TableShape shape = shapeOf(db, table);
                JsonArray rows = tables.getAsJsonArray(table);
                Map<String, JsonObject> byKey = indexByKey(rows, shape);
                for (BackupMergePlanner.Row row : tablePlan.toUpdate) {
                    if (!writeUpdate(db, table, shape, byKey.get(row.key))) {
                        if (!writeInsert(db, table, shape, byKey.get(row.key))) {
                            tablePlan.conflicts.add(row.key);
                        }
                    }
                }
                List<BackupMergePlanner.Row> refused = new ArrayList<>();
                for (BackupMergePlanner.Row row : tablePlan.toInsert) {
                    if (!writeInsert(db, table, shape, byKey.get(row.key))) {
                        refused.add(row);
                    }
                }
                for (BackupMergePlanner.Row row : refused) {
                    tablePlan.toInsert.remove(row);
                    // INSERT OR REPLACE would have deleted the offending local row; refusing and
                    // reporting keeps the user's data instead of trading it for the file's.
                    tablePlan.conflicts.add(row.key);
                }
            }
            markRestoredForUpload(db);
            return new MergePreview(plan, version, reconciled);
        });
    }

    /**
     * Folds the file's word-progress rows into the local ones.
     *
     * <p>{@code user_word_progress} is unique per (word_id, pack_id) but two devices generate
     * different primary keys for the same word. Without this step every review in the file points at
     * a progress id that is not here, the foreign key rejects it, and a cross-device merge silently
     * imports nothing. So: drop the duplicate progress rows, and repoint their reviews at the local
     * row that describes the same word.</p>
     *
     * @return how many progress rows were folded into local ones
     */
    private int reconcileProgressIds(SupportSQLiteDatabase db, JsonObject tables) {
        JsonArray progressRows = tables.has("user_word_progress")
                && tables.get("user_word_progress").isJsonArray()
                ? tables.getAsJsonArray("user_word_progress") : null;
        if (progressRows == null || progressRows.size() == 0) return 0;

        Map<String, String> localIdByWord = new LinkedHashMap<>();
        Set<String> localIds = new HashSet<>();
        try (Cursor cursor = db.query(
                "SELECT id, word_id, pack_id FROM user_word_progress")) {
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                localIds.add(id);
                localIdByWord.put(cursor.getLong(1) + "|" + cursor.getString(2), id);
            }
        }

        Map<String, String> remap = new LinkedHashMap<>();
        List<JsonElement> drop = new ArrayList<>();
        for (JsonElement element : progressRows) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            JsonElement idNode = row.get("id");
            if (idNode == null || idNode.isJsonNull()) continue;
            String incomingId = idNode.getAsString();
            if (localIds.contains(incomingId)) continue;
            JsonElement wordId = row.get("word_id");
            JsonElement packId = row.get("pack_id");
            if (wordId == null || packId == null) continue;
            String natural = wordId.getAsLong() + "|" + packId.getAsString();
            String localId = localIdByWord.get(natural);
            if (localId != null) {
                remap.put(incomingId, localId);
                drop.add(element);
            }
        }
        if (remap.isEmpty()) return 0;
        for (JsonElement element : drop) {
            progressRows.remove(element);
        }

        JsonElement reviewNode = tables.get("review_log");
        if (reviewNode != null && reviewNode.isJsonArray()) {
            for (JsonElement element : reviewNode.getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                JsonElement progressId = row.get("progress_id");
                if (progressId == null || progressId.isJsonNull()) continue;
                String mapped = remap.get(progressId.getAsString());
                if (mapped != null) {
                    row.addProperty("progress_id", mapped);
                }
            }
        }
        return remap.size();
    }

    private static void markRestoredForUpload(SupportSQLiteDatabase db) {
        // The restored copy can be backed up to the currently configured server.
        db.execSQL("UPDATE user_word_progress SET sync_status = 1");
        db.execSQL("UPDATE review_log SET sync_status = 1");
        db.execSQL("UPDATE exam_attempt SET sync_status = 1 WHERE status = 'SUBMITTED'");
        db.execSQL("UPDATE wrong_question SET sync_status = 1");
    }

    private static int readFormatVersion(JsonObject backup) {
        if (!backup.has("format_version") || !backup.get("format_version").isJsonPrimitive()) {
            throw new IllegalArgumentException("文件与此版本的 WordFlow 备份格式不兼容");
        }
        int version = backup.get("format_version").getAsInt();
        if (version != 1 && version != FORMAT_VERSION) {
            throw new IllegalArgumentException("文件与此版本的 WordFlow 备份格式不兼容");
        }
        return version;
    }

    // Autoincrement IDs are device-local. Calendar dates are the identity of a check-in.
    private static void reconcileCheckinIds(SupportSQLiteDatabase db, JsonObject tables) {
        if (!tables.has("check_in_record")) return;
        Map<String,Long> ids = new LinkedHashMap<>();
        long max = 0;
        try (Cursor c = db.query("SELECT id,check_in_date FROM check_in_record")) {
            while (c.moveToNext()) {
                ids.put(c.getString(1),c.getLong(0));
                max = Math.max(max,c.getLong(0));
            }
        }
        for (var entry : tables.getAsJsonArray("check_in_record")) {
            var row = entry.getAsJsonObject();
            String date = java.time.LocalDate.parse(row.get("check_in_date").getAsString()).toString();
            if (!ids.containsKey(date)) ids.put(date,Math.incrementExact(max));
            max = Math.max(max,ids.get(date));
            row.addProperty("id",ids.get(date));
        }
    }

    private static String backupWhere(String table) {
        if ("user_settings".equals(table)) return SAFE_SETTINGS;
        if ("ai_practice_record".equals(table)) return LOCAL_PRACTICE_ONLY;
        return null;
    }

    private static JsonObject requireTables(JsonObject backup, int version, String message) {
        if (!backup.has("tables") || !backup.get("tables").isJsonObject()) {
            throw new IllegalArgumentException(message);
        }
        JsonObject tables = backup.getAsJsonObject("tables");
        for (String table : TABLES) {
            boolean mayBeMissing = V1_OPTIONAL.contains(table)
                    || (version < 2 && PLANNING_TABLES.contains(table));
            if (!tables.has(table) && mayBeMissing) continue;
            if (!tables.has(table) || !tables.get(table).isJsonArray()) {
                throw new IllegalArgumentException("备份数据表缺失或格式无效 " + table);
            }
        }
        for (var entry : tables.getAsJsonArray("user_settings")) {
            if (!entry.isJsonObject() || !entry.getAsJsonObject().has("setting_key")
                    || !"theme_mode".equals(entry.getAsJsonObject().get("setting_key").getAsString()))
                throw new IllegalArgumentException("备份内含不支持的设置项");
        }
        // An outbox belongs to the current login and device database. It is not portable,
        // even if an older or hand-edited backup happened to contain those rows.
        if (tables.has("ai_practice_record") && tables.get("ai_practice_record").isJsonArray()) {
            var practice = new JsonArray();
            for (var row : tables.getAsJsonArray("ai_practice_record")) {
                if (row.isJsonObject()) {
                    var module = row.getAsJsonObject().get("module");
                    if (module != null && module.isJsonPrimitive()
                            && com.myapp.myapplication.worker.ScenePracticeSync.OUTBOX.equals(module.getAsString())) {
                        continue;
                    }
                }
                practice.add(row);
            }
            tables.add("ai_practice_record", practice);
        }
        return tables;
    }

    // ------------------------------------------------------------------ merge planning

    /** Diagnostic helper used while hardening the merge path; reports how a table is keyed. */
    public static String debugKeys(AppDatabase database, String table) {
        SupportSQLiteDatabase db = database.getOpenHelper().getReadableDatabase();
        TableShape shape = shapeOf(db, table);
        StringBuilder builder = new StringBuilder("pk=").append(shape.primaryKey)
                .append(" ts=").append(shape.timestampColumn)
                .append(" cols=").append(shape.columns.size())
                .append(" keys=");
        for (BackupMergePlanner.Row row : new LearningBackupRepository(database, null)
                .readMergeRows(db, table, shape)) {
            builder.append('[').append(row.key).append(']');
        }
        return builder.toString();
    }

    /** Primary key, timestamp column and column types for one table. */
    private static final class TableShape {
        final List<String> primaryKey = new ArrayList<>();
        final List<String> columns = new ArrayList<>();
        final Map<String, String> types = new LinkedHashMap<>();
        String timestampColumn;
    }

    private static TableShape shapeOf(SupportSQLiteDatabase db, String table) {
        TableShape shape = new TableShape();
        Map<Integer, String> pkByIndex = new LinkedHashMap<>();
        try (Cursor cursor = db.query("PRAGMA table_info(" + table + ")")) {
            int nameIndex = cursor.getColumnIndexOrThrow("name");
            int typeIndex = cursor.getColumnIndexOrThrow("type");
            int pkIndex = cursor.getColumnIndexOrThrow("pk");
            while (cursor.moveToNext()) {
                String name = cursor.getString(nameIndex);
                shape.columns.add(name);
                shape.types.put(name, cursor.getString(typeIndex) == null ? "TEXT" : cursor.getString(typeIndex));
                int pk = cursor.getInt(pkIndex);
                if (pk > 0) pkByIndex.put(pk, name);
            }
        }
        shape.primaryKey.addAll(pkByIndex.values());
        if (shape.primaryKey.isEmpty()) {
            // No declared key: fall back to rowid so every row keeps a stable identity.
            shape.primaryKey.add("rowid");
        }
        for (String candidate : TIMESTAMP_COLUMNS) {
            if (shape.types.containsKey(candidate)) {
                shape.timestampColumn = candidate;
                break;
            }
        }
        return shape;
    }

    private BackupMergePlanner.Plan buildPlan(SupportSQLiteDatabase db, JsonObject tables, int version) {
        Map<String, List<BackupMergePlanner.Row>> local = new LinkedHashMap<>();
        Map<String, List<BackupMergePlanner.Row>> incoming = new LinkedHashMap<>();
        for (String table : TABLES) {
            if (!tables.has(table) || !tables.get(table).isJsonArray()) continue;
            TableShape shape = shapeOf(db, table);
            List<BackupMergePlanner.Row> localRows = readMergeRows(db, table, shape);
            List<BackupMergePlanner.Row> incomingRows =
                    backupMergeRows(tables.getAsJsonArray(table), shape);
            local.put(table, localRows);
            incoming.put(table, incomingRows);
        }
        return BackupMergePlanner.plan(local, incoming);
    }

    private List<BackupMergePlanner.Row> readMergeRows(SupportSQLiteDatabase db, String table,
                                                       TableShape shape) {
        List<BackupMergePlanner.Row> rows = new ArrayList<>();
        try (Cursor cursor = db.query("SELECT * FROM " + table)) {
            while (cursor.moveToNext()) {
                rows.add(new BackupMergePlanner.Row(
                        keyOf(cursor, shape), payloadOf(cursor, shape), timestampOf(cursor, shape)));
            }
        }
        return rows;
    }

    private List<BackupMergePlanner.Row> backupMergeRows(JsonArray array, TableShape shape) {
        List<BackupMergePlanner.Row> rows = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            rows.add(new BackupMergePlanner.Row(keyOf(row, shape), payloadOf(row, shape),
                    timestampOf(row, shape)));
        }
        return rows;
    }

    private static String keyOf(Cursor cursor, TableShape shape) {
        StringBuilder builder = new StringBuilder();
        for (String column : shape.primaryKey) {
            if (builder.length() > 0) builder.append('|');
            int index = cursor.getColumnIndex(column);
            builder.append(index < 0 ? "?" : normalize(cursor, index, shape.types.get(column)));
        }
        return builder.toString();
    }

    private static String keyOf(JsonObject row, TableShape shape) {
        StringBuilder builder = new StringBuilder();
        for (String column : shape.primaryKey) {
            if (builder.length() > 0) builder.append('|');
            builder.append(normalize(row.get(column), shape.types.get(column)));
        }
        return builder.toString();
    }

    private static String payloadOf(Cursor cursor, TableShape shape) {
        StringBuilder builder = new StringBuilder();
        for (String column : shape.columns) {
            if (column.equals("rowid")) continue;
            int index = cursor.getColumnIndex(column);
            builder.append(column).append('=');
            if (index >= 0) builder.append(normalize(cursor, index, shape.types.get(column)));
            builder.append('\u0001');
        }
        return builder.toString();
    }

    private static String payloadOf(JsonObject row, TableShape shape) {
        StringBuilder builder = new StringBuilder();
        for (String column : shape.columns) {
            if (column.equals("rowid")) continue;
            builder.append(column).append('=');
            builder.append(normalize(row.get(column), shape.types.get(column)));
            builder.append('\u0001');
        }
        return builder.toString();
    }

    private static long timestampOf(Cursor cursor, TableShape shape) {
        if (shape.timestampColumn == null) return BackupMergePlanner.NO_TIMESTAMP;
        int index = cursor.getColumnIndex(shape.timestampColumn);
        if (index < 0 || cursor.isNull(index)) return BackupMergePlanner.NO_TIMESTAMP;
        return cursor.getLong(index);
    }

    private static long timestampOf(JsonObject row, TableShape shape) {
        if (shape.timestampColumn == null) return BackupMergePlanner.NO_TIMESTAMP;
        JsonElement element = row.get(shape.timestampColumn);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return BackupMergePlanner.NO_TIMESTAMP;
        }
        try {
            return element.getAsLong();
        } catch (RuntimeException error) {
            return BackupMergePlanner.NO_TIMESTAMP;
        }
    }

    /** Type-directed string form, so a SQLite INTEGER 5 and a JSON number 5 compare equal. */
    private static String normalize(Cursor cursor, int index, String type) {
        if (cursor.isNull(index)) return "\u0000null";
        String resolved = type == null ? "TEXT" : type.toUpperCase(java.util.Locale.ROOT);
        if (resolved.contains("INT")) return Long.toString(cursor.getLong(index));
        if (resolved.contains("REAL") || resolved.contains("FLOA") || resolved.contains("DOUB")) {
            return Double.toString(cursor.getDouble(index));
        }
        String text = cursor.getString(index);
        return text == null ? "\u0000null" : text;
    }

    private static String normalize(JsonElement element, String type) {
        if (element == null || element.isJsonNull()) return "\u0000null";
        String resolved = type == null ? "TEXT" : type.toUpperCase(java.util.Locale.ROOT);
        if (!element.isJsonPrimitive()) return element.toString();
        if (resolved.contains("INT")) {
            try {
                return Long.toString(element.getAsLong());
            } catch (RuntimeException error) {
                return element.getAsString();
            }
        }
        if (resolved.contains("REAL") || resolved.contains("FLOA") || resolved.contains("DOUB")) {
            try {
                return Double.toString(element.getAsDouble());
            } catch (RuntimeException error) {
                return element.getAsString();
            }
        }
        return element.getAsString();
    }

    private static Map<String, JsonObject> indexByKey(JsonArray rows, TableShape shape) {
        Map<String, JsonObject> byKey = new LinkedHashMap<>();
        for (JsonElement element : rows) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            byKey.put(keyOf(row, shape), row);
        }
        return byKey;
    }

    /**
     * Inserts one row and reports whether it landed.
     *
     * <p>{@code CONFLICT_REPLACE} is deliberately not used. SQLite's REPLACE deletes any existing
     * row that violates <em>any</em> unique index, not just the primary key — and
     * {@code user_word_progress} is unique per word. So "insert the other device's row for the same
     * word" would first delete this device's progress, which is precisely the data loss a merge is
     * supposed to prevent. On a constraint we refuse and let the caller report it.</p>
     */
    private boolean writeInsert(SupportSQLiteDatabase db, String table, TableShape shape,
                                JsonObject row) {
        if (row == null) return false;
        ContentValues values = valuesOf(shape, row);
        try {
            return db.insert(table, SQLiteDatabase.CONFLICT_ABORT, values) != -1;
        } catch (RuntimeException error) {
            return false;
        }
    }

    /** Updates by primary key. Returns false when the row is not there (anymore). */
    private boolean writeUpdate(SupportSQLiteDatabase db, String table, TableShape shape,
                                JsonObject row) {
        if (row == null) return false;
        ContentValues values = valuesOf(shape, row);
        StringBuilder where = new StringBuilder();
        List<Object> args = new ArrayList<>();
        for (String column : shape.primaryKey) {
            if (where.length() > 0) where.append(" AND ");
            where.append(column).append(" = ?");
            JsonElement element = row.get(column);
            String type = shape.types.get(column);
            if (element == null || element.isJsonNull()) {
                args.add(null);
            } else if (type != null && type.toUpperCase(java.util.Locale.ROOT).contains("INT")) {
                args.add(element.getAsLong());
            } else {
                args.add(element.getAsString());
            }
        }
        try {
            return db.update(table, SQLiteDatabase.CONFLICT_ABORT, values, where.toString(),
                    args.toArray()) > 0;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private static ContentValues valuesOf(TableShape shape, JsonObject row) {
        ContentValues values = new ContentValues();
        for (Map.Entry<String, String> column : shape.types.entrySet()) {
            String key = column.getKey();
            JsonElement value = row.get(key);
            if (value == null) continue;
            if (value.isJsonNull()) {
                values.putNull(key);
                continue;
            }
            String type = column.getValue() == null ? "TEXT"
                    : column.getValue().toUpperCase(java.util.Locale.ROOT);
            if (type.contains("INT")) {
                values.put(key, value.getAsLong());
            } else if (type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB")) {
                double number = value.getAsDouble();
                if (!Double.isFinite(number)) throw new IllegalArgumentException("无效数值");
                values.put(key, number);
            } else {
                values.put(key, value.getAsString());
            }
        }
        return values;
    }

    // ------------------------------------------------------------------ full restore

    private JsonArray readRows(SupportSQLiteDatabase db, String table, String filter) {
        JsonArray rows = new JsonArray();
        try (Cursor cursor = db.query("SELECT * FROM " + table + filter)) {
            String[] names = cursor.getColumnNames();
            while (cursor.moveToNext()) {
                JsonObject row = new JsonObject();
                for (int col = 0; col < names.length; col++) {
                    switch (cursor.getType(col)) {
                        case Cursor.FIELD_TYPE_NULL -> row.add(names[col], JsonNull.INSTANCE);
                        case Cursor.FIELD_TYPE_INTEGER -> row.addProperty(names[col], cursor.getLong(col));
                        case Cursor.FIELD_TYPE_FLOAT -> row.addProperty(names[col], cursor.getDouble(col));
                        case Cursor.FIELD_TYPE_STRING -> row.addProperty(names[col], cursor.getString(col));
                        default -> throw new IllegalStateException("Unsupported backup column type");
                    }
                }
                rows.add(row);
            }
        }
        return rows;
    }

    private void restoreRows(SupportSQLiteDatabase db, String table, JsonArray rows) {
        TableShape shape = shapeOf(db, table);
        for (JsonElement entry : rows) {
            JsonObject row = entry.getAsJsonObject();
            ContentValues values = new ContentValues();
            if (!shape.columns.containsAll(row.keySet())) {
                throw new IllegalArgumentException("备份表结构不符 " + table);
            }
            if ("user_settings".equals(table) && !"theme_mode".equals(row.get("setting_key").getAsString())) {
                throw new IllegalArgumentException("备份内含不支持的设置项");
            }
            for (Map.Entry<String, String> column : shape.types.entrySet()) {
                String key = column.getKey();
                JsonElement value = row.get(key);
                if (value == null) {
                    JsonElement fallback = fallbackFor(table, key);
                    if (fallback == null) {
                        throw new IllegalArgumentException("备份表缺少字段 " + table + "." + key);
                    }
                    value = fallback;
                }
                if (value.isJsonNull()) {
                    values.putNull(key);
                } else {
                    String type = column.getValue() == null ? "TEXT"
                            : column.getValue().toUpperCase(java.util.Locale.ROOT);
                    if (type.contains("INT")) {
                        values.put(key, value.getAsLong());
                    } else if (type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB")) {
                        double number = value.getAsDouble();
                        if (!Double.isFinite(number)) throw new IllegalArgumentException("无效数值");
                        values.put(key, number);
                    } else {
                        values.put(key, value.getAsString());
                    }
                }
            }
            db.insert(table, SQLiteDatabase.CONFLICT_ABORT, values);
        }
    }

    /**
     * Default for a column that a older backup legitimately lacks.
     *
     * <p>Returning {@code null} means "no default, refuse the file". The distinction matters: a
     * missing column that we invented later gets a conservative default (a v1 backup's words become
     * {@code LEGACY_UNVERIFIED}), while a missing column that should always have been there still
     * aborts the restore instead of loading a half-empty row.</p>
     */
    private static JsonElement fallbackFor(String table, String column) {
        switch (table) {
            case "word":
                switch (column) {
                    case "verification_status":
                        return new com.google.gson.JsonPrimitive("LEGACY_UNVERIFIED");
                    case "imported_at":
                        return new com.google.gson.JsonPrimitive(0L);
                    case "source":
                    case "source_url":
                    case "license":
                    case "data_version":
                    case "external_id":
                        return JsonNull.INSTANCE;
                    default:
                        return null;
                }
            case "vocabulary_pack":
                switch (column) {
                    case "pack_origin":
                        return new com.google.gson.JsonPrimitive("BUILTIN");
                    case "verification_status":
                        return new com.google.gson.JsonPrimitive("LEGACY_UNVERIFIED");
                    case "imported_at":
                        return new com.google.gson.JsonPrimitive(0L);
                    case "source":
                    case "source_url":
                    case "license":
                    case "data_version":
                        return JsonNull.INSTANCE;
                    default:
                        return null;
                }
            case "review_log":
                switch (column) {
                    case "algorithm_version":
                        return new com.google.gson.JsonPrimitive("legacy.wordflow.v0");
                    case "voided_at":
                        return new com.google.gson.JsonPrimitive(0L);
                    default:
                        return null;
                }
            case "exam_attempt":
                return "section_times_json".equals(column) ? JsonNull.INSTANCE : null;
            case "wrong_question":
                return "sync_status".equals(column) ? new com.google.gson.JsonPrimitive(0L) : null;
            default:
                return null;
        }
    }

    private String readBackup(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int count;
        while ((count = input.read(chunk)) != -1) {
            if (buffer.size() + count > MAX_BYTES) throw new IOException("备份超过 64 MB");
            buffer.write(chunk, 0, count);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }
}
