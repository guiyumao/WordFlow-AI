package com.myapp.myapplication.data.local.db;

import com.myapp.myapplication.data.local.entity.*;
import java.util.*;

/** Original teaching examples. No frequency or official exam claims. */
public final class LearnSeed {
    private LearnSeed() {}
    // Stable row index = illustration frame for the first sixteen entries.
    public static final String[][] ROWS={
        {"dog","n.","狗","The dog waits by the gate.","狗在门边等着。","DAILY"},
        {"apple","n.","苹果","I packed an apple for lunch.","我带了一个苹果当午餐。","DAILY"},
        {"jump","v.","跳跃","Watch her jump over the hurdle.","看她跳过跨栏。","DAILY"},
        {"transport","v.","运输","Trucks transport goods across the bridge.","卡车把货物运过桥。","DAILY CET4 KAOYAN_1","trans- 跨越 + port 携带、运送"},
        {"river","n.","河流","A river winds through the valley.","一条河蜿蜒穿过山谷。","DAILY"},
        {"bank","n.","银行","She works at a bank.","她在银行工作。","DAILY CET4"},
        {"perseverance","n.","毅力","It took years of perseverance to reach the summit.","凭着多年的毅力，他终于登顶。","CET6 KAOYAN_1"},
        {"take","v.","拿取","Please take a book from the shelf.","请从架子上拿一本书。","DAILY CET4"},
        {"library","n.","图书馆","We met in the library after class.","下课后我们在图书馆见面。","DAILY CET4"},
        {"lecture","n.","讲座","The lecture begins at noon.","讲座中午开始。","DAILY ACADEMIC"},
        {"backpack","n.","背包","My notebook is in the yellow backpack.","我的笔记本在黄色背包里。","DAILY"},
        {"bicycle","n.","自行车","I ride my bicycle to class.","我骑自行车去上课。","DAILY"},
        {"assignment","n.","作业","I finished my assignment before dinner.","晚饭前我完成了作业。","DAILY ACADEMIC KAOYAN_1","assign 布置 + -ment 名词后缀"},
        {"campus","n.","校园","We walked across campus together.","我们一起走过校园。","DAILY CET4"},
        {"run","v.","跑步","I run in the park every morning.","每天早上我都在公园跑步。","DAILY"},
        {"environment","n.","环境","We can protect the environment by reducing waste.","减少浪费有助于保护环境。","CET4 KAOYAN_1 ACADEMIC"},
        {"import","v.","进口","We import coffee from Brazil.","我们从巴西进口咖啡。","CET4 KAOYAN_1","im- 向内 + port 携带、运送"},
        {"export","v.","出口","Local farms export fresh fruit.","当地农场出口新鲜水果。","CET4 KAOYAN_2","ex- 向外 + port 携带、运送"},
        {"portable","adj.","便携的","This portable lamp fits in my bag.","这盏便携灯能放进我的包里。","CET4 KAOYAN_1","port 携带 + -able 可以…的"},
        {"chase","v.","追赶","The dog began to chase a ball.","小狗开始追球。","DAILY"},
        {"obstacle","n.","障碍","The dog jumped over an obstacle.","小狗跳过了一道障碍。","DAILY CET6"},
        {"escape","v.","逃脱","The dog could not escape from the pit.","小狗无法逃出深坑。","DAILY"},
        {"rescue","v.","营救","A farmer came to rescue the dog.","一位农民赶来营救小狗。","DAILY"},
        {"database","n.","数据库","The database stores our orders.","数据库保存我们的订单。","SOFTWARE","data 数据 + base 基础"},
        {"network","n.","网络","The network connects all the computers.","网络连接所有计算机。","SOFTWARE"},
        {"algorithm","n.","算法","The algorithm sorts the list.","这个算法给列表排序。","SOFTWARE ACADEMIC"},
        {"debug","v.","调试","We debug the program together.","我们一起调试程序。","SOFTWARE"},
        {"model","n.","模型","We trained a model to recognize speech.","我们训练了一个识别语音的模型。","SOFTWARE ACADEMIC"}
    };
    public static int frame(String word) {
        for(int i=0;i<16;i++) if(ROWS[i][0].equals(word)) return i;
        return -1;
    }

    public static void install(AppDatabase db) {
        var packs=db.vocabularyPackDao();
        if(!packs.hasPack("DAILY") || db.userSettingDao().getByKeySync("learn.seed.1")!=null) return;
        db.runInTransaction(()->{
            if(!packs.hasPack("SOFTWARE"))
                packs.insertPacks(Collections.singletonList(new VocabularyPackEntity("SOFTWARE","SOFTWARE","软件工程英语","原创入门示例",0,1)));
            var dao=db.wordDao();
            List<PackWordEntity> links=new ArrayList<>();
            Set<String> changed=new HashSet<>();
            for(String[] row:ROWS) {
                WordEntity word=new WordEntity(row[0],null,null,row.length>6?row[6]:null,null,0);
                word.source="WordFlow 原创练习";
                word.verificationStatus="UNVERIFIED";
                long id=dao.insertWord(word);
                if(id<0) continue; // Do not alter existing personal entries.
                String phrases=row[0].equals("take")?"[\"take into account\",\"take advantage of\",\"take responsibility for\"]":"[]";
                long sense=dao.insertSense(new WordSenseEntity(id,row[1],row[2],"","[]","[]",phrases,1));
                dao.insertExamples(Collections.singletonList(new WordExampleEntity(id,sense,row[3],row[4],"原创练习")));
                if(row[0].equals("bank")){
                    long shore=dao.insertSense(new WordSenseEntity(id,"n.","河岸","","[]","[]","[]",2));
                    dao.insertExamples(Collections.singletonList(new WordExampleEntity(id,shore,"They sat on the bank of the river.","他们坐在河岸上。","原创练习")));
                }
                for(String pack:row[5].split(" ")) if(packs.hasPack(pack)){
                    links.add(new PackWordEntity(pack,id,3,"原创练习",1));
                    changed.add(pack);
                }
            }
            packs.insertPackWords(links);
            for(String pack:changed) packs.refreshPackSize(pack);
            db.userSettingDao().upsert(new UserSettingEntity("learn.seed.1","1",System.currentTimeMillis()));
        });
    }
}
