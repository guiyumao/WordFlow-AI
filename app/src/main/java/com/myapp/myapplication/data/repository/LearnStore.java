package com.myapp.myapplication.data.repository;

import com.google.gson.Gson;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.fsrs.FsrsScheduler.Rating;
import com.myapp.myapplication.core.learn.*;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.*;
import java.time.*;
import java.util.*;

/** Called on diskIO. Compare-and-swap the account-local checkpoint together with its effects. */
public final class LearnStore {
    private final WordFlowApp app;
    private final AppDatabase db;
    private final ReviewRepository reviews;
    private final Gson gson=new Gson();
    public LearnStore(WordFlowApp app){
        this(app,app.getDatabase(),app.getReviewRepository());
    }
    LearnStore(WordFlowApp app,AppDatabase db,ReviewRepository reviews){
        this.app=app;
        this.db=db;
        this.reviews=reviews;
    }
    private LearnLoop read(String pack){
        var value=db.userSettingDao().getByKeySync("learn.loop."+pack);
        return value==null?null:gson.fromJson(value.value,LearnLoop.class);
    }
    private void save(LearnLoop loop){
        db.userSettingDao().upsert(new UserSettingEntity("learn.loop."+loop.checkpoint(),gson.toJson(loop),System.currentTimeMillis()));
    }
    public static Map<String,SensePrompt.Record> senseHistory(AppDatabase db,String pack,long wordId){
        String prefix=pack+"|"+wordId+"|SENSE|";
        Map<String,SensePrompt.Record> result=new LinkedHashMap<>();
        for(var event:db.studyEventDao().senseHistory(prefix)){
            String[] parts=event.resourceRef.substring(prefix.length()).split("\\|",2);
            if(parts.length==2) result.computeIfAbsent(parts[1],k->new SensePrompt.Record()).add(parts[0],event.occurredAt);
        }
        return result;
    }
    public LearnLoop open(String requested){return open(requested,false);}
    public LearnLoop open(String requested,boolean hard){
        var lessons=LearnContent.library(app);
        return db.runInTransaction(()->{
            var plan=db.learningPlanDao().getPlanSync();
            String pack=requested==null||requested.isEmpty()?(plan==null?"KAOYAN_1":plan.activePackId):requested;
            LearnLoop prior=read((hard?"drill.":"new.")+pack);
            long start=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            int limit=Math.min(10,(plan==null?20:plan.dailyNewLimit)-db.reviewLogDao().countRatedCardsSince(pack,0,start));
            if(prior!=null && prior.current()!=null && (limit>0 || prior.feedback!=null)) {
                // A different queue (e.g. difficult words) may have completed just one card.
                var head=prior.current();
                if(prior.queue.removeIf(index->{
                    var c=prior.cards.get(index);
                    var p=db.userWordProgressDao().getProgressSync(c.id,pack);
                    return !c.done && (p!=null && p.fsrsState!=0 || db.wordDao().getWordDetailSync(c.id)==null);
                })){
                    if(head!=prior.current()){
                        prior.feedback=null;
                        prior.next=null;
                        prior.input="";
                        prior.hinted=prior.confirming=false;
                    }
                    prior.revision++;
                    save(prior);
                }
                if(prior.current()!=null) return prior;
            }
            LearnLoop group=new LearnLoop();
            group.pack=pack;
            group.hard=hard;
            if(limit<=0) return group;
            List<Long> ids=hard ? db.studyEventDao().parkedWords(pack)
                : db.userWordProgressDao().getNewWordIdsForPackSync(pack,limit+100);
            if(!hard){
                Set<Long> parked=new HashSet<>(db.studyEventDao().parkedWords(pack));
                ids.sort(Comparator.comparing(parked::contains));
            }
            var sample=db.wordDao().choicePool(pack);
            for(long id:ids){
                var detail=db.wordDao().getWordDetailSync(id);
                if(detail==null) continue;
                var card=LearnContent.build(detail,pack,lessons);
                if(card==null) continue;
                if(!detail.senses.isEmpty()) LearnContent.matchChoices(card,detail.senses.get(0).pos,sample);
                if(db.studyEventDao().learnErrors(pack+"|"+id+"|")>0) card.reinforce=true;
                String phrase=card.lesson==null?card.word:card.lesson.phrase;
                String saved=db.aiPracticeRecordDao().savedPhrase(phrase);
                if(saved!=null) try {
                    var custom=gson.fromJson(saved,MemoryLesson.class);
                    if(custom!=null && custom.validFor(custom.target) && custom.phrase.equals(phrase)) card.lesson=custom;
                } catch(RuntimeException malformed){ /* keep offline fallback */ }
                var senses=SensePrompt.candidates(detail,lessons);
                if(!senses.isEmpty()) card.sense=SensePrompt.choose(senses,card.focus(),senseHistory(db,pack,id));
                group.add(card);
                if(group.cards.size()==limit) break;
            }
            if(!group.cards.isEmpty()) save(group);
            return group;
        });
    }
    public enum Action { HINT, CHECK, RIGHT, WRONG, NEXT }
    public LearnLoop apply(LearnLoop expected,Action action,String input,long elapsed){
        return db.runInTransaction(()->{
            LearnLoop loop=read(expected.checkpoint());
            if(loop==null || !loop.id.equals(expected.id) || loop.revision!=expected.revision)
                throw new IllegalStateException("Stale checkpoint");
            var c=loop.current();
            long now=System.currentTimeMillis();
            if(action==Action.NEXT){
                loop.advance();
                if(loop.current()==null){
                    long millis=0;
                    for(var item:loop.cards) millis+=item.millis;
                    db.studySessionDao().insert(new StudySessionEntity(loop.id,"VOCAB",
                        (int)Math.max(1,millis/1000),loop.completed(),loop.started,now));
                }
            } else if(action==Action.HINT || action==Action.CHECK){
                loop.hint(action==Action.CHECK);
            } else {
                boolean complete=loop.answer(action==Action.RIGHT?LearnLoop.Result.RIGHT:LearnLoop.Result.WRONG,input,elapsed);
                boolean extra=c.typing() || c.senseTask();
                String key="loop:"+loop.id+":"+loop.attempts;
                String target=c.stage==LearnLoop.Stage.PHRASE?c.lesson.phrase:c.target();
                var event=new StudyEventEntity(UUID.randomUUID().toString(),extra?"LEARN_DRILL":"LEARN_ATTEMPT",
                    "VOCABULARY",null,loop.pack+"|"+c.id+"|"+c.stage+"|"+loop.feedback+"|"+target,
                    loop.id,(int)Math.min(120,Math.max(0,elapsed/1000)),now,key,0,"LOCAL",0);
                if(db.studyEventDao().insert(event)<0) throw new IllegalStateException("Duplicate attempt");
                if(c.parked){
                    db.studyEventDao().insert(new StudyEventEntity(UUID.randomUUID().toString(),"LEARN_PARKED",
                        "VOCABULARY",null,loop.pack+"|"+c.id+"|"+target,loop.id,0,now,key+":park",0,"LOCAL",0));
                }
                if(complete){
                    var plan=db.learningPlanDao().getPlanSync();
                    long midnight=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
                    if(db.reviewLogDao().countRatedCardsSince(loop.pack,0,midnight)>=(plan==null?20:plan.dailyNewLimit))
                        throw new IllegalStateException("Daily quota reached");
                    var progress=db.userWordProgressDao().getProgressSync(c.id,loop.pack);
                    if(progress==null) progress=new UserWordProgressEntity(UUID.randomUUID().toString(),
                        c.id,loop.pack,false,false,0,0,5,0,0,0,0,now,1,now);
                    if(progress.fsrsState!=0) throw new IllegalStateException("Already learned");
                    reviews.saveReview(progress,c.failures==0?Rating.GOOD:Rating.HARD,c.millis);
                    c.dueAt=db.userWordProgressDao().getProgressSync(c.id,loop.pack).dueAt;
                }
            }
            save(loop);
            return loop;
        });
    }
}
