package com.myapp.myapplication.data.repository;

import com.google.gson.Gson;
import com.myapp.myapplication.core.learn.PictureQuest;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;

public final class QuestStore {
    public static final String KEY="picture.quest.v1";
    public PictureQuest quest;
    public String pack;
    public int due, misses, fresh;
    public QuestStore(AppDatabase db){
        var record=db.userSettingDao().getByKeySync(KEY);
        quest=record==null?new PictureQuest():new Gson().fromJson(record.value,PictureQuest.class);
        var plan=db.learningPlanDao().getPlanSync();
        pack=plan==null?"KAOYAN_1":plan.activePackId;
        var counts=db.userWordProgressDao().queueNow(pack,plan==null?20:plan.dailyNewLimit,
                plan==null?100:plan.dailyReviewLimit,System.currentTimeMillis(),DayKeys.startOfDay(DayKeys.today()));
        due=counts.remainingDue;
        fresh=counts.remainingNew;
        misses=db.userSettingDao().spellingMisses(pack);
    }
    public String reason(){
        return switch(quest.suggest(due,misses,fresh)){
            case REVIEW -> "有 "+due+" 个到期词，先巩固记忆";
            case RESUME -> "第 "+(quest.level+1)+" 关还剩 "+quest.queue.size()+" 题";
            case SPELL -> "本书有 "+misses+" 个听写错词待重练";
            case REPAIR -> quest.total()==24?"已集齐全部星星，回顾第一关":"第 "+(quest.next()+1)+" 关星数最少，再试一次";
            case LEARN -> "已集齐全部星星，今天还可学 "+fresh+" 词";
            case EXPLORE -> "下一关 · "+PictureQuest.NAMES[quest.next()];
        };
    }
    public UserSettingEntity snapshot(){
        return new UserSettingEntity(KEY,new Gson().toJson(quest),System.currentTimeMillis());
    }
}
