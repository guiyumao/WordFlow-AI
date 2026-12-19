package com.myapp.myapplication.core.learn;

import java.util.*;
import java.time.LocalDate;

/** One account-wide course. A retry cannot earn first-attempt stars. */
public final class PictureQuest {
    public static final String[] NAMES={"校园初遇","旅行计划","创意与合作","学术表达","一词多义","选择与原则","观察与推理","环球挑战"};
    public static final int[][] LEVELS={
        {0,1,11,17},{8,10,15,16},{12,13,14,9},{4,5,6,7},
        {18,19,20,21},{22,23,24,2},{3,25,26,27},{28,29,30}
    };
    public int[] best=new int[8];
    public int[] stars=new int[8];
    public TreeMap<String,Integer> days=new TreeMap<>();
    public int level=-1, picked=-1, wrong, earned, bonus;
    public long seed;
    public boolean report;
    public ArrayList<Integer> queue=new ArrayList<>();
    public int points, lastReward;
    public TreeMap<String,Integer> dailyWins=new TreeMap<>();
    public String missionDate="";
    public int missionLevel;
    public int mission(LocalDate date){
        String key=date.toString();
        if(!key.equals(missionDate)){
            int unlocked=1;
            while(unlocked<8&&open(unlocked))unlocked++;
            missionLevel=Math.floorMod((int)date.toEpochDay(),unlocked);
            missionDate=key;
        }
        return missionLevel;
    }
    public int next(){
        for(int i=0;i<8;i++)if(stars[i]==0)return i;
        int min=0;
        for(int i=1;i<8;i++)if(stars[i]<stars[min])min=i;
        return min;
    }
    public boolean open(int i){return i>=0&&i<8&&(i==0||stars[i-1]>0);}
    public int total(){return Arrays.stream(stars).sum();}
    public int streak(LocalDate now){
        if(!days.containsKey(now.toString()))now=now.minusDays(1);
        int count=0;
        while(days.containsKey(now.toString())){count++;now=now.minusDays(1);}
        return count;
    }
    public void start(int n,long random){
        if(!open(n)||!queue.isEmpty())throw new IllegalStateException();
        level=n;seed=random;wrong=earned=bonus=0;picked=-1;report=false;
        for(int pass=0;pass<2;pass++)for(int item:LEVELS[n])queue.add(item*2+pass);
    }
    public int size(){return LEVELS[level].length*2;}
    public int current(){return queue.get(0);}
    public int correct(){return current()/2;}
    public List<Integer> options(){
        var ids=new ArrayList<Integer>();
        for(int id:LEVELS[level])ids.add(id);
        Collections.shuffle(ids,new Random(seed+current()*1009L+queue.size()));
        return ids;
    }
    public void choose(int id){
        if(picked!=-1||!options().contains(id))throw new IllegalArgumentException();
        picked=id;
        if(id!=correct())wrong|=1<<Arrays.binarySearch(sortedFrames(),current());
    }
    private int[] sortedFrames(){
        return Arrays.stream(LEVELS[level]).flatMap(i->java.util.stream.IntStream.of(i*2,i*2+1)).sorted().toArray();
    }
    public int score(){return size()-Integer.bitCount(wrong);}
    public void advance(LocalDate date){
        if(picked==-1)throw new IllegalStateException();
        boolean retry=picked!=correct();
        int frame=queue.remove(0);
        if(retry)queue.add(frame);
        picked=-1;
        if(!queue.isEmpty())return;
        int daily=mission(date);
        report=true;
        earned=wrong==0?3:score()*4>=size()*3?2:1;
        bonus=Math.max(0,earned-stars[level]);
        best[level]=Math.max(best[level],score());
        stars[level]=Math.max(stars[level],earned);
        days.merge(date.toString(),1,Integer::sum);
        lastReward=0;
        if(level==daily&&!dailyWins.containsKey(date.toString())){
            lastReward=10+Math.min(7,streak(date))*2;
            dailyWins.put(date.toString(),lastReward);
            points+=lastReward;
        }
    }
    public enum Goal {REVIEW, RESUME, SPELL, REPAIR, EXPLORE, LEARN}
    public Goal suggest(int due,int mistakes,int fresh){
        if(due>0)return Goal.REVIEW;
        if(!queue.isEmpty())return Goal.RESUME;
        if(mistakes>0)return Goal.SPELL;
        if(total()==24 && fresh>0)return Goal.LEARN;
        return stars[next()]>0?Goal.REPAIR:Goal.EXPLORE;
    }
}
