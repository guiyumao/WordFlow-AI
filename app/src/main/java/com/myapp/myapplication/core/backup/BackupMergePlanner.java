package com.myapp.myapplication.core.backup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Decides what a restored backup should do to the local database, row by row.
 *
 * <p>The previous restore path deleted every row and re-inserted the file's contents. That is fine
 * for "replace my phone with the backup I just made", and catastrophic for the case people actually
 * hit: importing a backup taken on another device (or an older one) silently erases whatever was
 * learned since. This planner never deletes: it only decides to add, overwrite, or keep.</p>
 *
 * <p>The rules are deliberately dull and explainable:</p>
 * <ul>
 *   <li>Local row absent → add the backup row.</li>
 *   <li>Both present, identical payload → nothing to do.</li>
 *   <li>Both present, both carry a timestamp → the newer one wins. A tie with different content is
 *       a conflict, not a coin flip.</li>
 *   <li>Both present, at least one side has no timestamp → conflict. Guessing here would overwrite
 *       real progress with no evidence, so the local row is kept and the case is reported.</li>
 *   <li>Row only local → kept. A backup is a snapshot of one device, not the whole truth.</li>
 * </ul>
 */
public final class BackupMergePlanner {

    /** Sentinel for "this table/row has no usable timestamp". */
    public static final long NO_TIMESTAMP = Long.MIN_VALUE;

    public enum Decision {
        /** Backup row does not exist locally; insert it. */
        ADD,
        /** Backup row is newer; overwrite the local row. */
        UPDATE,
        /** Local row exists and the backup is identical; nothing to do. */
        SAME,
        /** Local row is newer; keep it. */
        KEEP_LOCAL,
        /** Both changed and we cannot tell which is right; keep local and report. */
        CONFLICT
    }

    /** One row, reduced to what a merge decision needs. */
    public static final class Row {
        public final String key;
        public final String payload;
        public final long timestamp;

        public Row(String key, String payload, long timestamp) {
            this.key = key;
            this.payload = payload == null ? "" : payload;
            this.timestamp = timestamp;
        }

        boolean hasTimestamp() {
            return timestamp != NO_TIMESTAMP;
        }
    }

    public static final class TablePlan {
        public final String table;
        public final List<Row> toInsert = new ArrayList<>();
        public final List<Row> toUpdate = new ArrayList<>();
        public final List<String> conflicts = new ArrayList<>();
        public int unchanged;
        /** Backup had the row, local was newer, local kept. */
        public int keptNewer;
        /** Row exists only on this device and is not mentioned by the backup at all. */
        public int keptLocalOnly;

        TablePlan(String table) {
            this.table = table;
        }

        public int pending() {
            return toInsert.size() + toUpdate.size();
        }
    }

    public static final class Plan {
        public final Map<String, TablePlan> tables = new LinkedHashMap<>();

        public TablePlan table(String name) {
            return tables.get(name);
        }

        public int added() {
            int total = 0;
            for (TablePlan plan : tables.values()) total += plan.toInsert.size();
            return total;
        }

        public int updated() {
            int total = 0;
            for (TablePlan plan : tables.values()) total += plan.toUpdate.size();
            return total;
        }

        public int conflicts() {
            int total = 0;
            for (TablePlan plan : tables.values()) total += plan.conflicts.size();
            return total;
        }

        public int keptLocalOnly() {
            int total = 0;
            for (TablePlan plan : tables.values()) total += plan.keptLocalOnly;
            return total;
        }

        public int keptNewer() {
            int total = 0;
            for (TablePlan plan : tables.values()) total += plan.keptNewer;
            return total;
        }

        public boolean hasChanges() {
            return added() + updated() > 0;
        }

        public boolean hasConflicts() {
            return conflicts() > 0;
        }

        /** One-line summary for the confirmation dialog. Nothing is hidden from the user. */
        public String summary() {
            return "新增 " + added() + " 条 · 更新 " + updated() + " 条 · 本机较新 " + keptNewer()
                    + " 条 · 冲突 " + conflicts() + " 条（保留本机）· 本机独有 " + keptLocalOnly() + " 条";
        }
    }

    private BackupMergePlanner() {
    }

    public static Decision decide(Row local, Row incoming) {
        if (local == null) {
            return Decision.ADD;
        }
        if (local.payload.equals(incoming.payload)) {
            return Decision.SAME;
        }
        if (!local.hasTimestamp() || !incoming.hasTimestamp()) {
            return Decision.CONFLICT;
        }
        if (incoming.timestamp > local.timestamp) {
            return Decision.UPDATE;
        }
        if (incoming.timestamp < local.timestamp) {
            return Decision.KEEP_LOCAL;
        }
        return Decision.CONFLICT;
    }

    public static TablePlan planTable(String table, List<Row> local, List<Row> backup) {
        TablePlan plan = new TablePlan(table);
        Map<String, Row> localByKey = new LinkedHashMap<>();
        if (local != null) {
            for (Row row : local) {
                localByKey.put(row.key, row);
            }
        }
        if (backup != null) {
            for (Row incoming : backup) {
                Row existing = localByKey.remove(incoming.key);
                switch (decide(existing, incoming)) {
                    case ADD:
                        plan.toInsert.add(incoming);
                        break;
                    case UPDATE:
                        plan.toUpdate.add(incoming);
                        break;
                    case SAME:
                        plan.unchanged++;
                        break;
                    case CONFLICT:
                        plan.conflicts.add(incoming.key);
                        break;
                    case KEEP_LOCAL:
                        plan.keptNewer++;
                        break;
                    default:
                        break;
                }
            }
        }
        // Whatever is left in localByKey exists only on this device.
        plan.keptLocalOnly = localByKey.size();
        return plan;
    }

    public static Plan plan(Map<String, List<Row>> localByTable, Map<String, List<Row>> backupByTable) {
        Plan plan = new Plan();
        for (Map.Entry<String, List<Row>> entry : backupByTable.entrySet()) {
            String table = entry.getKey();
            plan.tables.put(table, planTable(table, localByTable.get(table), entry.getValue()));
        }
        return plan;
    }
}
