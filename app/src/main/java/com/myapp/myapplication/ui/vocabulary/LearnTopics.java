package com.myapp.myapplication.ui.vocabulary;

import android.app.Activity;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.learn.*;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.local.db.LearnSeed;
import com.myapp.myapplication.ui.ai.MemoryActivity;
import java.util.*;

final class LearnTopics {
    static void campus(Activity a,String pack){
        GridLayout grid=new GridLayout(a);
        grid.setColumnCount(2);
        int space=ThemeManager.dp(a,6);
        grid.setPadding(space,space,space,space);
        for(int i=8;i<=13;i++){
            String[] row=LearnSeed.ROWS[i];
            LinearLayout tile=new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(space,space,space,space);
            ImageView image=new ImageView(a);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            var card=new LearnLoop.Card();
            card.art=i;
            LearnArt.bind(image,card);
            tile.addView(image,new LinearLayout.LayoutParams(-1,ThemeManager.dp(a,94)));
            TextView word=new TextView(a);
            word.setText(row[0]+"  ·  "+row[2]);
            word.setTextSize(15);
            tile.addView(word);
            tile.setOnClickListener(v->open(a,pack,row[0]));
            GridLayout.LayoutParams lp=new GridLayout.LayoutParams();
            lp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,1f);
            lp.width=0;
            grid.addView(tile,lp);
        }
        ScrollView scroll=new ScrollView(a);
        scroll.addView(grid);
        new AlertDialog.Builder(a).setTitle("Campus Life  ·  校园生活").setView(scroll).setPositiveButton("完成",null).show();
    }
    private static void open(Activity a,String pack,String word){
        ((WordFlowApp)a.getApplication()).getVocabularyRepository().lookupLocal(word,detail->{
            if(!a.isDestroyed()&&!a.isFinishing() && detail!=null)
                a.startActivity(WordDetailActivity.newIntent(a,detail.word.id,pack));
        });
    }
    static void family(Activity a,String pack){
        String[] words={"transport","import","export","portable"};
        new AlertDialog.Builder(a).setTitle("port  ·  携带、运送").setItems(
            new String[]{"trans-  →  transport    运输","im-  →  import    进口","ex-  →  export    出口","-able  →  portable    便携的"},
            (dialog,i)->open(a,pack,words[i])).show();
    }
    static void phrases(Activity a,String pack){
        var lessons=LearnContent.library(a);
        String[] titles=new String[lessons.length];
        for(int i=0;i<titles.length;i++) titles[i]=lessons[i].phrase+"  ·  "+lessons[i].meaning;
        new AlertDialog.Builder(a).setTitle("固定搭配与双语例句").setItems(titles,
            (dialog,i)->a.startActivity(MemoryActivity.open(a,lessons[i].phrase,pack))).show();
    }
    static void hard(Activity a,String pack){
        var app=(WordFlowApp)a.getApplication();
        var db=app.getDatabase();
        app.getAppExecutors().diskIO().execute(()->{
            List<String> words=new ArrayList<>();
            for(long id:db.studyEventDao().parkedWords(pack)){
                var detail=db.wordDao().getWordDetailSync(id);
                if(detail!=null) words.add(detail.word.word);
            }
            a.runOnUiThread(()->{
                if(a.isDestroyed()||a.isFinishing()) return;
                if(words.isEmpty()){Toast.makeText(a,"当前词书没有暂存难词",Toast.LENGTH_SHORT).show();return;}
                new AlertDialog.Builder(a).setTitle("暂存难词  ·  点击复习释义").setItems(words.toArray(new String[0]),
                    (dialog,i)->open(a,pack,words.get(i))).setPositiveButton("集中强化", (dialog,i)->
                    a.startActivity(WordStudyActivity.newIntent(a,pack,false).putExtra("hard",true))).show();
            });
        });
    }
}
