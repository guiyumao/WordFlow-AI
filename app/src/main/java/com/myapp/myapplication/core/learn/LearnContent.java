package com.myapp.myapplication.core.learn;

import com.google.gson.Gson;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.data.local.db.LearnSeed;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class LearnContent {
    public static MemoryLesson[] library(android.content.Context context) {
        try(var reader=new InputStreamReader(context.getResources().openRawResource(R.raw.memory_lessons),StandardCharsets.UTF_8)){
            var base=new Gson().fromJson(reader,MemoryLesson[].class);
            try(var extra=new InputStreamReader(context.getResources().openRawResource(R.raw.learn_phrases),StandardCharsets.UTF_8)){
                var more=new Gson().fromJson(extra,MemoryLesson[].class);
                var all=Arrays.copyOf(base,base.length+more.length);
                System.arraycopy(more,0,all,base.length,more.length);
                return all;
            }
        } catch(java.io.IOException | RuntimeException e){ return new MemoryLesson[0]; }
    }
    public static String query(String raw) {
        String q=MemoryLesson.normalize(raw);
        switch(q){
            case "running": case "ran": case "runs": return "run";
            case "took": case "taken": case "taking": return "take";
            case "enviroment": return "environment";
            case "transported": case "transporting": return "transport";
            case "addressed": case "addressing": return "address";
            default: return q;
        }
    }
    public static MemoryLesson find(MemoryLesson[] lessons,String key){
        for(var m:lessons) if(m.phrase.equals(key)||m.target.equals(key)) return m;
        return null;
    }

    private static boolean overlaps(String option,String meanings){
        for(String part:meanings.split("[^\\u4e00-\\u9fff]+"))
            if(!part.isEmpty() && option.contains(part)) return true;
        return false;
    }

    // Take a random sample once per group. Rank it separately for each answer.
    public static void matchChoices(LearnLoop.Card card,String pos,
            List<com.myapp.myapplication.data.local.dao.WordDao.Choice> sample) {
        if(sample.isEmpty())return;
        var ranked=new ArrayList<>(sample);
        String type=part(pos);
        ranked.sort(Comparator.comparingInt(item ->
                (part(item.pos).equals(type)?0:50)+Math.abs(item.meaning.length()-card.meaning.length())));
        var choices=new ArrayList<String>();
        choices.add(card.meaning);
        String blocked=card.other+card.meaning+("bank".equalsIgnoreCase(card.word)?"银行河岸":"");
        for(var item:ranked){
            if(item.id==card.id || !type.equals(part(item.pos)))continue;
            String m=item.meaning.trim();
            if(m.isEmpty() || blocked.contains(m) || overlaps(m,blocked) || overlaps(blocked,m))continue;
            choices.add(m);
            blocked+="；"+m;
            if(choices.size()==4)break;
        }
        for(String fallback:card.options){
            if(choices.size()==4)break;
            if(!choices.contains(fallback) && !blocked.contains(fallback))choices.add(fallback);
        }
        if(choices.size()==4){
            Collections.shuffle(choices);
            card.options=choices;
        }
    }
    private static String part(String pos){
        String p=pos==null?"":pos.trim().replace(".","");
        if(p.equals("vi")||p.equals("vt"))return "v";
        return p.equals("a")?"adj":p;
    }

    public static LearnLoop.Card build(WordDetailPojo detail,String pack,MemoryLesson[] lessons) {
        var c=new LearnLoop.Card();
        c.word=detail.word.word;
        c.id=detail.word.id;
        c.exam=pack.startsWith("CET") || pack.startsWith("KAOYAN") || pack.equals("IELTS");
        c.phonetic=detail.word.usPhonetic==null?"":detail.word.usPhonetic;
        String key=MemoryLesson.normalize(c.word);
        detail.senses.sort(Comparator.comparingInt(s->s.senseOrder));
        var first=detail.senses.stream().filter(s->!s.meaningZh.trim().isEmpty() && !s.meaningZh.contains("待补充释义")).findFirst().orElse(null);
        c.meaning=first==null?"":first.meaningZh;
        for(var s:detail.senses) c.other+=s.pos+"  "+s.meaningZh+"\n";
        for(var e:detail.examples) {
            if(first!=null && (Objects.equals(e.senseId,first.id) || (e.senseId==null && detail.senses.size()==1))){
                c.example=e.sentenceEn;
                c.translation=e.sentenceZh;
                break;
            }
        }
        if("WordFlow 原创练习".equals(detail.word.source)){
            c.art=LearnSeed.frame(key);
            if(detail.word.rootAffix!=null) c.root=detail.word.rootAffix;
        }
        String target=key;
        if(key.equals("take") && c.exam) c.other+="搭配  take into account  把……考虑在内\n";
        if(key.equals("address")) {
            boolean daily=pack.equals("DAILY");
            target=daily?"email address":"address the issue";
            c.meaning=daily?"地址":"处理；应对";
        } else if(key.equals("compromise")){
            boolean harm=pack.equals("CET6")||pack.startsWith("KAOYAN") || pack.equals("IELTS");
            target=harm?"compromise privacy":"reach a compromise";
            c.meaning=harm?"危及；损害":"妥协；折中方案";
        } else if(key.equals("exploit")) c.meaning="开发；利用";
        else if(key.equals("take") && c.exam){
            target="take into account";
            c.meaning="拿取；接受";
        } else if(key.equals("bank") && c.exam && detail.senses.size()>1){
            c.meaning="河岸";
            c.art=4;
            c.example="They sat on the bank of the river.";
            c.translation="他们坐在河岸上。";
        }
        c.lesson=find(lessons,target);
        if(c.lesson!=null && key.contains(" ")) c.meaning=c.lesson.meaning;
        if(c.meaning.trim().isEmpty() || c.meaning.contains("待补充释义")) return null;
        c.options.add(c.meaning);
        List<String> pool=new ArrayList<>(Arrays.asList("河流","苹果","图书馆","背包","银行","讲座","自行车","校园","行程表","调试","妥协","运输","营救","减轻","环境","含糊的","便携的","毅力","障碍","算法","狗","进口","出口"));
        Collections.shuffle(pool);
        String forbidden=c.other+c.meaning+(key.equals("bank")?"银行河岸":"");
        for(String option:pool){
            if(forbidden.contains(option) || overlaps(option,forbidden)) continue;
            c.options.add(option);
            if(c.options.size()==4) break;
        }
        Collections.shuffle(c.options);
        return c;
    }
}
