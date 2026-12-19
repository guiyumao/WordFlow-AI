package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.backup.BackupMergePlanner;
import com.myapp.myapplication.core.backup.BackupMergePlanner.Decision;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Restore used to delete everything and re-insert the file. These tests pin the replacement
 * behaviour: a merge never deletes, and when it cannot tell which side is right it keeps the local
 * row and says so instead of guessing.
 */
public class BackupMergePlannerTest {

    private static BackupMergePlanner.Row row(String key, String payload, long ts) {
        return new BackupMergePlanner.Row(key, payload, ts);
    }

    @Test
    public void missingLocallyIsAdded() {
        assertEquals(Decision.ADD, BackupMergePlanner.decide(null, row("p1", "{}", 100)));
    }

    @Test
    public void identicalPayloadIsLeftAlone() {
        assertEquals(Decision.SAME,
                BackupMergePlanner.decide(row("p1", "{\"a\":1}", 100), row("p1", "{\"a\":1}", 999)));
    }

    @Test
    public void newerBackupOverwrites() {
        assertEquals(Decision.UPDATE,
                BackupMergePlanner.decide(row("p1", "{\"a\":1}", 100), row("p1", "{\"a\":2}", 200)));
    }

    @Test
    public void newerLocalWins() {
        assertEquals(Decision.KEEP_LOCAL,
                BackupMergePlanner.decide(row("p1", "{\"a\":1}", 500), row("p1", "{\"a\":2}", 200)));
    }

    @Test
    public void tieWithDifferentContentIsAConflict() {
        assertEquals(Decision.CONFLICT,
                BackupMergePlanner.decide(row("p1", "{\"a\":1}", 100), row("p1", "{\"a\":2}", 100)));
    }

    @Test
    public void missingTimestampIsAConflictEvenWhenBackupClaimsToBeNewer() {
        // Without a timestamp there is no evidence; overwriting here is how progress disappears.
        assertEquals(Decision.CONFLICT, BackupMergePlanner.decide(
                row("p1", "{\"a\":1}", BackupMergePlanner.NO_TIMESTAMP),
                row("p1", "{\"a\":2}", 9_999_999L)));
        assertEquals(Decision.CONFLICT, BackupMergePlanner.decide(
                row("p1", "{\"a\":1}", 100),
                row("p1", "{\"a\":2}", BackupMergePlanner.NO_TIMESTAMP)));
    }

    @Test
    public void tablePlanSeparatesEveryOutcome() {
        BackupMergePlanner.TablePlan plan = BackupMergePlanner.planTable("user_word_progress",
                Arrays.asList(
                        row("same", "{}", 100),
                        row("localNewer", "{}", 500),
                        row("conflict", "{\"x\":1}", 100),
                        row("onlyLocal", "{}", 100)),
                Arrays.asList(
                        row("same", "{}", 100),
                        row("localNewer", "{\"x\":9}", 200),
                        row("conflict", "{\"x\":2}", 100),
                        row("newcomer", "{}", 50)));

        assertEquals(1, plan.toInsert.size());
        assertEquals("newcomer", plan.toInsert.get(0).key);
        assertEquals(1, plan.unchanged);
        assertEquals(1, plan.conflicts.size());
        assertEquals("conflict", plan.conflicts.get(0));
        assertEquals(1, plan.keptNewer); // localNewer kept
        assertEquals(1, plan.keptLocalOnly); // onlyLocal untouched
        assertEquals(1, plan.pending());
    }

    @Test
    public void localOnlyRowsAreNeverDeleted() {
        BackupMergePlanner.TablePlan plan = BackupMergePlanner.planTable("review_log",
                Arrays.asList(row("r1", "{}", 1), row("r2", "{}", 2), row("r3", "{}", 3)),
                Collections.<BackupMergePlanner.Row>emptyList());
        assertEquals(0, plan.pending());
        assertEquals(3, plan.keptLocalOnly);
    }

    @Test
    public void emptyBackupTableKeepsEverythingLocal() {
        BackupMergePlanner.TablePlan plan = BackupMergePlanner.planTable("word",
                Arrays.asList(row("w1", "{}", 1)), null);
        assertEquals(0, plan.toInsert.size());
        assertEquals(1, plan.keptLocalOnly);
    }

    @Test
    public void planAggregatesAcrossTables() {
        Map<String, java.util.List<BackupMergePlanner.Row>> local = new LinkedHashMap<>();
        local.put("user_word_progress", Arrays.asList(row("p1", "{\"a\":1}", 100)));
        local.put("study_task", Arrays.asList(row("t1", "{}", 100)));

        Map<String, java.util.List<BackupMergePlanner.Row>> backup = new LinkedHashMap<>();
        backup.put("user_word_progress", Arrays.asList(row("p1", "{\"a\":2}", 300)));
        backup.put("study_task", Arrays.asList(row("t2", "{}", 300)));

        BackupMergePlanner.Plan plan = BackupMergePlanner.plan(local, backup);
        assertEquals(1, plan.updated());
        assertEquals(1, plan.added());
        assertEquals(1, plan.keptLocalOnly());
        assertTrue(plan.hasChanges());
        assertFalse(plan.hasConflicts());
        assertEquals("新增 1 条 · 更新 1 条 · 本机较新 0 条 · 冲突 0 条（保留本机）· 本机独有 1 条",
                plan.summary());
    }

    @Test
    public void planWithNoChangesIsReportedAsSuch() {
        Map<String, java.util.List<BackupMergePlanner.Row>> same = new LinkedHashMap<>();
        same.put("word", Arrays.asList(row("w1", "{}", 1)));
        BackupMergePlanner.Plan plan = BackupMergePlanner.plan(same, same);
        assertFalse(plan.hasChanges());
        assertEquals(1, plan.table("word").unchanged);
    }
}
