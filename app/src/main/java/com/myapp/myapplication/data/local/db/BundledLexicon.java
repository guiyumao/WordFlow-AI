package com.myapp.myapplication.data.local.db;

import android.content.Context;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import org.json.JSONArray;

/** One transactional, restartable import per account. Existing IDs, examples and progress are retained. */
public final class BundledLexicon {
    private BundledLexicon(){}
    public static final String MARKER="lexicon.ecdict.1";
    private static final String VERSION="39cfb967";
    private static final String URL="https://github.com/skywind3000/ECDICT/tree/39cfb9672c0906b63569e0453c2e6abfb9ab182a";
    private static final String[][] PACKS={
        {"CET4","大学英语四级 CET-4","4500"},{"CET6","大学英语六级 CET-6","6000"},
        {"KAOYAN_1","考研英语（一）","6000"},{"KAOYAN_2","考研英语（二）","6000"},
        {"DAILY","日常与旅游英语","3500"},{"IELTS","雅思英语 IELTS","6000"}
    };
    private static BufferedReader open(Context context,String name)throws IOException{
        return new BufferedReader(new InputStreamReader(context.getAssets().open("lexicon/"+name+".jsonl"),StandardCharsets.UTF_8));
    }

    public static void install(Context context,AppDatabase db){
        if(db.userSettingDao().getByKeySync(MARKER)!=null)return;
        db.runInTransaction(()->{
            if(db.userSettingDao().getByKeySync(MARKER)!=null)return;
            var sql=db.getOpenHelper().getWritableDatabase();
            long now=System.currentTimeMillis();
            for(String[] pack:PACKS){
                String description=pack[0].equals("DAILY")?"ECDICT 常用基础词":"ECDICT 标签与常用基础词 · 非官方考纲";
                sql.execSQL("INSERT OR IGNORE INTO vocabulary_pack(id,code,name,total_words,version) VALUES (?,?,?,0,1)",
                        new Object[]{pack[0],pack[0],pack[1]});
                sql.execSQL("UPDATE vocabulary_pack SET description=?,pack_origin='BUILTIN',source='WordFlow + ECDICT',"+
                        "source_url=?,license='MIT (ECDICT)',data_version=?,imported_at=?,verification_status='UNVERIFIED' "+
                        "WHERE id=? AND (pack_origin IS NULL OR pack_origin='BUILTIN')",
                        new Object[]{description,URL,VERSION,now,pack[0]});
            }
            try{
                Map<String,Long> ids=insertWords(context,sql,now);
                insertLinks(context,sql,ids);
            }catch(Exception error){
                throw new IllegalStateException("离线词书导入未完成",error);
            }
            for(String[] pack:PACKS){
                db.vocabularyPackDao().refreshPackSize(pack[0]);
                if(db.vocabularyPackDao().countWordsInPackSync(pack[0])<Integer.parseInt(pack[2]))
                    throw new IllegalStateException("Incomplete pack "+pack[0]);
            }
            db.userSettingDao().upsert(new UserSettingEntity(MARKER,VERSION,now));
        });
    }
    private static Map<String,Long> insertWords(Context context,SupportSQLiteDatabase sql,long now)throws Exception{
        Map<String,Long> ids=new HashMap<>(12000);
        try(var reader=open(context,"words");
            var add=sql.compileStatement("INSERT OR IGNORE INTO word(word,us_phonetic,frequency_rank,source,source_url,license,data_version,imported_at,verification_status) "+
                    "VALUES(?,?,?,'ECDICT',?,'MIT',?,?,'UNVERIFIED')");
            var find=sql.compileStatement("SELECT id FROM word WHERE word=?");
            var defined=sql.compileStatement("SELECT COUNT(*) FROM word_sense WHERE word_id=? AND trim(meaning_zh)!='' AND meaning_zh NOT LIKE '%待补充释义%'");
            var fill=sql.compileStatement("UPDATE word SET us_phonetic=? WHERE id=? AND source='WordFlow 原创练习' AND COALESCE(us_phonetic,'')=''");
            var sense=sql.compileStatement("INSERT INTO word_sense(word_id,pos,meaning_zh,sense_order) VALUES(?,?,?,?)")){
            add.bindString(4,URL);add.bindString(5,VERSION);add.bindLong(6,now);
            String line;
            while((line=reader.readLine())!=null){
                JSONArray row=new JSONArray(line);
                String word=row.getString(0),ipa=row.getString(2);
                JSONArray senses=row.getJSONArray(3);
                if(word.isEmpty() || senses.length()==0) throw new IOException("Empty entry");
                String sound=ipa.isEmpty()?"":"/"+ipa+"/";
                add.bindString(1,word);add.bindString(2,sound);add.bindLong(3,row.getInt(1));
                long id=add.executeInsert();
                boolean create=id!=-1;
                if(!create){
                    find.bindString(1,word);
                    id=find.simpleQueryForLong();
                    defined.bindLong(1,id);
                    create=defined.simpleQueryForLong()==0;
                    if(!sound.isEmpty()){
                        fill.bindString(1,sound);fill.bindLong(2,id);fill.executeUpdateDelete();
                    }
                }
                if(ids.put(word,id)!=null) throw new IOException("Duplicate entry");
                if(create){
                    sense.bindLong(1,id);
                    for(int i=0;i<senses.length();i++){
                        JSONArray item=senses.getJSONArray(i);
                        sense.bindString(2,item.getString(0));sense.bindString(3,item.getString(1));
                        sense.bindLong(4,i+1);sense.executeInsert();
                    }
                }
            }
        }
        if(ids.size()!=8231)throw new IOException("Incomplete vocabulary");
        return ids;
    }
    private static void insertLinks(Context context,SupportSQLiteDatabase sql,Map<String,Long> ids)throws Exception{
        int count=0;
        try(var reader=open(context,"links");
            var link=sql.compileStatement("INSERT OR IGNORE INTO pack_word(pack_id,word_id,importance,exam_notes,unit_no) VALUES(?,?,?,?,?)")){
            String line;
            while((line=reader.readLine())!=null){
                JSONArray row=new JSONArray(line);
                boolean tagged=row.getString(2).equals("tag");
                link.bindString(1,row.getString(0));link.bindLong(2,ids.get(row.getString(1)));
                link.bindLong(3,tagged?2:1);
                link.bindString(4,tagged?"ECDICT 词表标签":"常用基础词");
                link.bindLong(5,row.getInt(3));link.executeInsert();
                count++;
            }
        }
        if(count!=32000)throw new IOException("Incomplete membership list");
    }
}
