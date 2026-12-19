package com.myapp.myapplication.core.learn;

import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import java.util.*;

/** Chinese alternatives are valid senses of the same word. Only the sentence disambiguates. */
public final class SensePrompt {
    public String meaning, en, zh, alternateEn, alternateZh;
    public int art=-1;
    public MemoryLesson lesson;
    public List<String> choices;
    public boolean alternate;

    private static SensePrompt example(String meaning,String en,String zh,int art){
        SensePrompt p=new SensePrompt();
        p.meaning=meaning;
        p.en=en;
        p.zh=zh;
        p.art=art;
        return p;
    }
    private static void phrase(List<SensePrompt> list,MemoryLesson[] library,String meaning,String phrase){
        MemoryLesson lesson=LearnContent.find(library,phrase);
        if(lesson==null) return;
        SensePrompt p=example(meaning,lesson.first,lesson.firstZh,-1);
        p.lesson=lesson;
        p.alternateEn=lesson.second;
        p.alternateZh=lesson.secondZh;
        list.add(p);
    }
    public String sentence(){return alternate && alternateEn!=null?alternateEn:en;}
    public String translation(){return alternate && alternateZh!=null?alternateZh:zh;}

    public static List<SensePrompt> candidates(WordDetailPojo d,MemoryLesson[] library){
        List<SensePrompt> list=new ArrayList<>();
        switch(MemoryLesson.normalize(d.word.word)){
            case "address":
                phrase(list,library,"处理；应对","address the issue");
                phrase(list,library,"地址","email address");
                phrase(list,library,"向……讲话","address the audience");
                break;
            case "compromise":
                phrase(list,library,"妥协；折中方案","reach a compromise");
                phrase(list,library,"危及；损害","compromise privacy");
                break;
            case "exploit":
                phrase(list,library,"开发；利用","exploit natural resources");
                list.add(example("剥削","Some employers exploit workers by refusing to pay overtime.",
                    "有些雇主拒付加班费，借此剥削工人。",-1));
                phrase(list,library,"英勇事迹；壮举","daring exploits");
                break;
            default:
                if(d.senses.size()<2) return Collections.emptyList();
                Set<String> unique=new HashSet<>();
                for(var s:d.senses){
                    String meaning=s.meaningZh.trim();
                    if(meaning.isEmpty() || meaning.contains("待补充") || !unique.add(meaning)) continue;
                    SensePrompt p=null;
                    for(var e:d.examples){
                        if(!Objects.equals(e.senseId,s.id) || e.sentenceEn.trim().isEmpty() ||
                            e.sentenceZh.trim().isEmpty() || !MemoryLesson.find(e.sentenceEn,d.word.word).find()) continue;
                        if(p==null){
                            int art=d.word.word.equals("bank")?(meaning.equals("银行")?5:meaning.equals("河岸")?4:-1):-1;
                            p=example(meaning,e.sentenceEn,e.sentenceZh,art);
                            list.add(p);
                        }else if(!e.sentenceEn.equals(p.en)){
                            p.alternateEn=e.sentenceEn;
                            p.alternateZh=e.sentenceZh;
                            break;
                        }
                    }
                }
        }
        return list.size()>=2?list:Collections.emptyList();
    }

    public static final class Record {
        public int right, errors, streak;
        public long last;
        public void add(String result,long time){
            if("RIGHT".equals(result)){ right++; streak++; }
            else { errors++; streak=0; }
            last=time;
        }
    }
    /** Prefer an unresolved miss, then untested targets, then less practised and older senses. */
    public static SensePrompt choose(List<SensePrompt> candidates,String focus,Map<String,Record> history){
        if(candidates.size()<2) return null;
        SensePrompt best=null;
        long bestScore=Long.MIN_VALUE;
        for(SensePrompt p:candidates){
            Record r=history.get(p.meaning);
            long score=(r==null?2:r.streak==0?3:1)*1000000L;
            if(r!=null) score-=Math.min(10000,r.streak)*10L;
            if(r==null && p.meaning.equals(focus)) score++;
            if(score>bestScore || score==bestScore && r!=null && r.last<history.get(best.meaning).last){
                best=p;
                bestScore=score;
            }
        }
        best.choices=new ArrayList<>();
        best.choices.add(best.meaning);
        for(var p:candidates) if(p!=best && best.choices.size()<4) best.choices.add(p.meaning);
        Collections.shuffle(best.choices);
        Record previous=history.get(best.meaning);
        best.alternate=previous==null || (previous.errors+previous.right)%2==0;
        return best;
    }
}
