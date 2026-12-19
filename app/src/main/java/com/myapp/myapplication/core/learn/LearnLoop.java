package com.myapp.myapplication.core.learn;

import java.util.*;
import com.myapp.myapplication.core.ai.MemoryLesson;

/** Serializable queue. The head stays on screen during feedback, including after process death. */
public final class LearnLoop {
    public enum Stage { CHOICE, CONTEXT, SENSE, RECALL, SPELL, PHRASE }
    public enum Result { RIGHT, WRONG, HELP }
    public static final class Card {
        public long id, millis, dueAt;
        public String word, phonetic, meaning, other="", root="", example="", translation="";
        public MemoryLesson lesson;
        public SensePrompt sense;
        public int senseErrors;
        public boolean senseTask(){ return stage==Stage.SENSE && sense!=null; }
        public String target(){ return senseTask()?sense.meaning:stage==Stage.CHOICE?meaning:focus(); }
        public int art=-1, failures, attempts, spellingErrors, phraseErrors, contextErrors;
        public boolean reinforce, exam, independent, done, parked, second;
        public Stage stage=Stage.CHOICE;
        public List<String> options=new ArrayList<>();
        public String sentence() { return senseTask()?sense.sentence():lesson==null ? example : second ? lesson.second : lesson.first; }
        public String chinese() { return senseTask()?sense.translation():lesson==null ? translation : second ? lesson.secondZh : lesson.firstZh; }
        public String focus() { return lesson!=null && word.equals("take") ? lesson.meaning : meaning; }
        public String answer() { return stage==Stage.PHRASE ? lesson.phrase : word; }
        public boolean typing() { return stage==Stage.PHRASE || stage==Stage.SPELL; }
        public boolean matches(String text) {
            return MemoryLesson.normalize(text).equals(MemoryLesson.normalize(answer()));
        }
    }
    public String id=UUID.randomUUID().toString(), pack, input="";
    public int revision, attempts, retries;
    public long started=System.currentTimeMillis();
    public List<Card> cards=new ArrayList<>();
    public List<Integer> queue=new ArrayList<>();
    public Result feedback;
    public Stage next;
    public boolean hinted, confirming, hard;
    public String checkpoint(){ return (hard?"drill.":"new.")+pack; }

    public void add(Card card) { queue.add(cards.size()); cards.add(card); }
    public Card current() { return queue.isEmpty()?null:cards.get(queue.get(0)); }
    public int completed() {
        int n=0;
        for(Card c:cards) if(c.done) n++;
        return n;
    }
    public void hint(boolean check) {
        if(feedback!=null || current()==null) throw new IllegalStateException();
        if(check) confirming=true;
        else hinted=true;
        revision++;
    }

    /** Returns true only on the one transition eligible for a first FSRS rating. */
    public boolean answer(Result result,String text,long elapsed) {
        Card c=current();
        if(c==null || feedback!=null) throw new IllegalStateException();
        input=text;
        feedback=hinted && result==Result.RIGHT ? Result.HELP : result;
        revision++;
        attempts++;
        c.attempts++;
        c.millis+=Math.min(120000,Math.max(0,elapsed));
        next=null;
        if(feedback!=Result.RIGHT) {
            retries++;
            c.failures++;
            if(c.senseTask()) c.senseErrors++;
            if(c.stage==Stage.SPELL) c.spellingErrors++;
            if(c.stage==Stage.PHRASE) c.phraseErrors++;
            if(c.stage==Stage.CONTEXT || c.stage==Stage.RECALL) c.contextErrors++;
            if(c.failures>=5) c.parked=true;
            else next=(c.typing() || c.senseTask())?c.stage:Stage.CONTEXT;
        } else switch(c.stage) {
            case CHOICE: next=Stage.CONTEXT; break;
            case CONTEXT: next=c.sense==null?Stage.RECALL:Stage.SENSE; break;
            case SENSE: next=Stage.RECALL; break;
            case RECALL:
                c.independent=true;
                if(c.lesson!=null && (c.exam || c.reinforce || c.failures>0)) next=Stage.PHRASE;
                else if(c.reinforce || c.failures>0 || (c.exam && c.word.length()>=9)) next=Stage.SPELL;
                break;
            case PHRASE:
                if(c.failures>0 || c.word.length()>=9) next=Stage.SPELL;
                break;
            case SPELL: break;
        }
        if(next==Stage.CONTEXT && c.sentence().isEmpty()) next=c.sense==null?Stage.RECALL:Stage.SENSE;
        c.done=next==null && !c.parked && c.independent;
        return c.done;
    }

    public void advance() {
        if(feedback==null) throw new IllegalStateException();
        Card c=current();
        int index=queue.remove(0);
        if(next!=null) {
            if(next==Stage.SENSE && c.senseTask()) c.sense.alternate=!c.sense.alternate;
            if(next==Stage.CONTEXT || next==Stage.PHRASE) c.second=!c.second;
            c.stage=next;
            int gap=feedback==Result.RIGHT ? 2+(int)Math.floorMod(c.id+attempts,3L) : 2;
            queue.add(Math.min(queue.size(),gap),index);
        }
        feedback=null;
        hinted=confirming=false;
        next=null;
        input="";
        revision++;
    }
}
