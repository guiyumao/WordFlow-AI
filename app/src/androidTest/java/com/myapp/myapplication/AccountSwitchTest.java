package com.myapp.myapplication;

import android.os.UserManager;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.core.app.ActivityScenario;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.data.remote.api.AuthApi;
import com.myapp.myapplication.data.remote.dto.AuthDtos;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.ui.account.SyncCenterActivity;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.*;

public class AccountSwitchTest {
    private final android.app.Instrumentation device = InstrumentationRegistry.getInstrumentation();
    private final WordFlowApp app = (WordFlowApp)device.getTargetContext().getApplicationContext();
    private final String password = UUID.randomUUID().toString() + "Aa7!";
    private static class Result<T> implements AccountSession.ResultCallback<T> {
        final CompletableFuture<T> value = new CompletableFuture<>();
        public void onSuccess(T data) { value.complete(data); }
        public void onError(String message) { value.completeExceptionally(new Exception(message)); }
        T await() throws Exception { return value.get(25,TimeUnit.SECONDS); }
    }
    private void enter(String name, boolean create) throws Exception {
        Result<AuthDtos.AuthData> result = new Result<>();
        if (create) AccountSession.register(app,name,password,result);
        else AccountSession.login(app,name,password,result);
        assertEquals("wf-batch2-test", result.await().instanceId);
        assertEquals(AccountStore.get(app).scopeName(), app.getDatabase().getOpenHelper().getDatabaseName());
        FutureTask<Void> barrier = new FutureTask<>(() -> null);
        app.getAppExecutors().diskIO().execute(barrier);
        // A fresh account imports all bundled lexicons on this queue, as in LexiconTest.
        barrier.get(90,TimeUnit.SECONDS);
    }
    private void logout() throws Exception {
        Result<Boolean> result = new Result<>();
        AccountSession.logout(app,result);
        assertTrue(result.await());
        assertFalse(AccountStore.get(app).hasSession());
    }
    @Test public void switchAndRecoverLocalPlan() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("isolatedAccounts")));
        assumeFalse(app.getSystemService(UserManager.class).isSystemUser());
        assumeFalse(AccountStore.get(app).hasSession());
        String suffix = UUID.randomUUID().toString().substring(0,8);
        RetrofitClient.updateConnectionCache("http://127.0.0.1:18042/","");
        enter("a"+suffix,true);
        var store = AccountStore.get(app);
        String scope = store.scopeName();
        String epoch = store.epoch();
        var api = RetrofitClient.createService(app.getDatabase().userSettingDao(),AuthApi.class);
        assertEquals(store.deviceId(),api.devices().execute().body().data.get(0).deviceId);
        app.getDatabase().learningPlanDao().upsert(new LearningPlanEntity("CET6",17,63,"",System.currentTimeMillis()));
        var db = app.getDatabase();
        var service = RetrofitClient.createService(db.userSettingDao(),
                com.myapp.myapplication.data.remote.api.WordFlowApiService.class);
        var sync = new com.myapp.myapplication.worker.CheckinSync(db, service);
        long now = System.currentTimeMillis();
        db.checkInDao().insert(new com.myapp.myapplication.data.local.entity.CheckInRecordEntity(
                "2026-12-10",now,"UTC",now));
        assertEquals(200,sync.run());
        assertTrue(db.checkInDao().pendingCheckins().isEmpty());
        assertEquals(1,db.checkInDao().countAllSync());
        var remote = new com.myapp.myapplication.data.remote.dto.SyncDtos.CheckinBatch();
        remote.operationId = UUID.randomUUID().toString();
        var item = new com.myapp.myapplication.data.remote.dto.SyncDtos.Checkin();
        item.date = "2026-12-11";
        item.timestamp = now;
        remote.checkins.add(item);
        assertTrue(service.pushCheckins(remote).execute().isSuccessful());
        assertEquals(200,sync.run());
        assertEquals(200,sync.run());
        assertEquals(2,db.checkInDao().countAllSync());
        assertTrue(db.checkInDao().pendingCheckins().isEmpty());
        try (var screen = ActivityScenario.launch(SyncCenterActivity.class)) {
            screen.onActivity(a -> a.findViewById(R.id.manageDevices).performClick());
            SystemClock.sleep(1600);
            var shot = device.getUiAutomation().takeScreenshot();
            try(var stream = app.openFileOutput("devices.png",0)) {
                assertTrue(shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream));
            }
            shot.recycle();
        }
        logout();
        enter("b"+suffix,true);
        assertNotEquals(scope,store.scopeName());
        assertNull(app.getDatabase().learningPlanDao().getPlanSync());
        assertEquals(0,app.getDatabase().checkInDao().countAllSync());
        assertFalse(store.bound(RetrofitClient.cachedBaseUrl(),epoch));
        try {
            api.devices().execute();
            fail("Stale client must not act for the next account");
        } catch (java.io.IOException expected) { assertNotNull(expected.getMessage()); }
        logout();
        enter("a"+suffix,false);
        assertEquals(scope,store.scopeName());
        assertNotEquals(epoch,store.epoch());
        assertEquals(2,app.getDatabase().checkInDao().countAllSync());
        assertEquals(17,app.getDatabase().learningPlanDao().getPlanSync().dailyNewLimit);
        logout();
    }
}
