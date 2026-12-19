package com.myapp.myapplication.ui.vocabulary;

import android.app.Application;
import android.os.SystemClock;
import androidx.lifecycle.*;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.coach.CoachEvidence;
import com.myapp.myapplication.core.learn.LearnLoop;
import com.myapp.myapplication.data.repository.LearnStore;

public final class LearnModel extends AndroidViewModel {
    final MutableLiveData<LearnLoop> state=new MutableLiveData<>();
    final MutableLiveData<Boolean> error=new MutableLiveData<>(false);
    private final LearnStore store;
    private final WordFlowApp app;
    private boolean busy;
    private long shown;

    public LearnModel(Application application){
        super(application);
        app=(WordFlowApp)application;
        store=new LearnStore(app);
    }
    void load(String pack,boolean hard){ run(()->store.open(pack,hard),true); }
    void act(LearnStore.Action action,String text){
        var before=state.getValue();
        long elapsed=SystemClock.elapsedRealtime()-shown;
        run(()->{
            LearnLoop result=store.apply(before,action,text,elapsed);
            reportAttempt(before,action,text);
            return result;
        },action==LearnStore.Action.NEXT);
    }

    /**
     * 首页 Learn 是绝大多数人真正在用的背词入口，它以前完全不写掌握度证据，
     * 所以「学了一整轮还是 Lv.1」并不是 bug 而是数据没上报。这里按问答类型记账：
     * 拼写阶段算单词拼写，其余（选义项、语境、独立回忆、补短语）算词义识别。
     */
    private void reportAttempt(LearnLoop before,LearnStore.Action action,String text){
        if(before==null||action==LearnStore.Action.NEXT) return;
        LearnLoop.Card card=before.current();
        if(card==null||card.id<=0) return;
        if(action==LearnStore.Action.HINT||action==LearnStore.Action.CHECK) return;
        String dimension=card.stage==LearnLoop.Stage.SPELL
                ? CoachEvidence.SPELLING:CoachEvidence.RECOGNITION;
        boolean right=action==LearnStore.Action.RIGHT;
        CoachEvidence.report(app,card.id,card.word,dimension,right,before.hinted,
                text==null?"":text);
    }
    private void run(java.util.function.Supplier<LearnLoop> task,boolean resetClock){
        if(busy) return;
        busy=true;
        error.setValue(false);
        var pool=app.getAppExecutors();
        pool.diskIO().execute(()->{
            try {
                LearnLoop result=task.get();
                pool.mainThread().execute(()->{
                    busy=false;
                    if(resetClock) shown=SystemClock.elapsedRealtime();
                    state.setValue(result);
                });
            } catch(RuntimeException e){
                android.util.Log.e("Learn","Local transaction failed",e);
                pool.mainThread().execute(()->{busy=false;error.setValue(true);});
            }
        });
    }
}
