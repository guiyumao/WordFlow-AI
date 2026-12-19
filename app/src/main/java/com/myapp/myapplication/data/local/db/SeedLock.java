package com.myapp.myapplication.data.local.db;

/**
 * One lock for every first-run data seed.
 *
 * <p>Vocabulary, exam papers and original papers are seeded from separate diskIO tasks at
 * startup. They used to run in parallel and the first cold start could hit
 * {@code SQLITE_BUSY} in the middle of {@link ExamSeedData}. Seeds are one-time, cheap and
 * order-independent, so serialising them is simpler and safer than tuning retries per
 * statement.</p>
 */
public final class SeedLock {

    public static final Object LOCK = new Object();

    private SeedLock() {
    }
}
