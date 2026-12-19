package com.myapp.myapplication.worker;

import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.CheckInRecordEntity;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.SyncDtos;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import retrofit2.Response;

/** Dedicated feed cursor. No other entity is considered downloaded by this consumer. */
public final class CheckinSync {
    private static final String CURSOR = "sync.checkin.cursor";
    private final AppDatabase db;
    private final WordFlowApiService api;

    public CheckinSync(AppDatabase db, WordFlowApiService api) {
        this.db = db;
        this.api = api;
    }

    private void acknowledge(String date) {
        db.userSettingDao().upsert(new UserSettingEntity("sync.checkin.ack." + date,"1",System.currentTimeMillis()));
    }

    private static <T> T verified(Response<ApiResponse<T>> response) throws IOException {
        var body = response.body();
        if (body == null || body.code != 0 || body.data == null) throw new IOException("Invalid sync response");
        return body.data;
    }

    /** Returns HTTP status or 503 when the bounded run needs another work cycle. */
    public int run() throws IOException {
        for (int i=0; i<12; i++) {
            var pending = db.checkInDao().pendingCheckins();
            if (pending.isEmpty()) break;
            var batch = new SyncDtos.CheckinBatch();
            StringBuilder key = new StringBuilder("checkin:").append(db.getOpenHelper().getDatabaseName());
            for (var row : pending) {
                var item = new SyncDtos.Checkin();
                item.date = row.checkInDate;
                item.timestamp = row.createdAt;
                batch.checkins.add(item);
                key.append(':').append(item.date);
            }
            batch.operationId = UUID.nameUUIDFromBytes(key.toString().getBytes(StandardCharsets.UTF_8)).toString();
            var response = api.pushCheckins(batch).execute();
            if (!response.isSuccessful()) return response.code();
            var dates = verified(response).dates;
            if (dates == null || !pending.stream().allMatch(r -> dates.contains(r.checkInDate))) return 502;
            db.runInTransaction(() -> { for (var row : pending) acknowledge(row.checkInDate); });
        }
        if (!db.checkInDao().pendingCheckins().isEmpty()) return 503;
        for (int i=0; i<20; i++) {
            var saved = db.userSettingDao().getByKeySync(CURSOR);
            long cursor = saved == null ? 0 : Long.parseLong(saved.value);
            var response = (saved == null ? api.bootstrap(100) : api.pull(cursor,100)).execute();
            if (!response.isSuccessful()) return response.code();
            var page = verified(response);
            if (page.cursor == null || page.hasMore == null || page.changes == null) return 502;
            long previous = cursor;
            for (var change : page.changes) {
                if (change.seq <= previous || change.type == null) return 502;
                previous = change.seq;
            }
            if (previous != page.cursor || (page.hasMore && previous == cursor)) return 502;
            db.runInTransaction(() -> {
                var current = db.userSettingDao().getByKeySync(CURSOR);
                if (current != null && Long.parseLong(current.value) > cursor) return;
                for (var change : page.changes) {
                    if (!"checkin".equals(change.type)) continue;
                    String date = LocalDate.parse(change.id).toString();
                    if (!"upsert".equals(change.operation) ||
                            !date.equals(change.payload.get("checkin_date").getAsString()))
                        throw new IllegalArgumentException("Invalid check-in event");
                    long time = change.payload.get("created_at").getAsLong();
                    db.checkInDao().insert(new CheckInRecordEntity(date,time,"unknown",time));
                    acknowledge(date);
                }
                db.userSettingDao().upsert(new UserSettingEntity(CURSOR,page.cursor.toString(),System.currentTimeMillis()));
            });
            if (!page.hasMore) return 200;
        }
        return 503;
    }
}
