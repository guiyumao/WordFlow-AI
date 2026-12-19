package com.myapp.myapplication.core.learn;

import java.util.*;

/** Each line contains one exact answer, a translation and three alternatives for that context. */
public final class StoryBook {
    public static final class Line {
        public final String en, zh, answer, gap;
        public final List<String> options;
        Line(String raw){
            String[] data=raw.split("[|]");
            String[] parts=data[0].split("[*]",-1);
            answer=parts[1];
            en=data[0].replace("*","");
            gap=parts[0]+"______"+parts[2];
            zh=data[1];
            options=Arrays.asList(answer,data[2],data[3],data[4]);
        }
    }
    public final int frame;
    public final String title,topic;
    public final List<Line> lines=new ArrayList<>();
    StoryBook(int frame,String topic,String title,String... rows){
        this.frame=frame;
        this.title=title;
        this.topic=topic;
        for(String row:rows)lines.add(new Line(row));
    }
    public static final StoryBook[] ALL={
        new StoryBook(0,"校园生活","午夜的吉他声",
            "At midnight, the *noise* from the next room woke me up.|半夜，隔壁的噪声把我吵醒了。|silence|light|smell",
            "We decided to *address* the issue at our floor meeting.|我们决定在楼层会议上处理这个问题。|avoid|hide|repeat",
            "The guitarist explained that he needed a place to *practice*.|吉他手解释说，他需要一个练习的地方。|sleep|cook|vote",
            "We made a new *rule*: after ten, all music goes through headphones.|我们定了新规矩，十点后听音乐必须戴耳机。|mistake|sound|friend"),
        new StoryBook(2,"人际沟通","空着的钢琴凳",
            "Jo missed every morning *rehearsal* because of her job.|乔因为上班，错过了每一次早上的排练。|ticket|instrument|audience",
            "I showed her my class *schedule* so we could find a free hour.|我把课表给她看，好找出一小时空闲时间。|record|project|budget",
            "We reached a *compromise* and agreed to meet at noon.|我们各退一步，约好中午见面。|station|distance|limit",
            "Now we *share* the piano bench and play together every day.|现在我们每天坐在同一张琴凳上合奏。|repair|sell|avoid"),
        new StoryBook(4,"环境保护","珊瑚礁的门票",
            "People on the island need a steady *income* from tourism.|岛上的居民需要稳定的旅游收入。|supply|distance|risk",
            "But how can we *exploit* natural resources without harming the reef?|但怎样才能在不破坏珊瑚礁的情况下开发自然资源呢？|import|hide|invent",
            "A local *guide* suggested taking only six visitors at a time.|一位当地导游建议一次只带六名游客。|ticket|route|bridge",
            "Part of each fee now pays divers to *protect* the coral.|如今，每笔费用都有一部分用来雇潜水员保护珊瑚。|damage|sell|remove"),
        new StoryBook(6,"观察推理","慢了一分钟的照片",
            "Our teacher asked us to *compare* two photos of the same street.|老师让我们比较同一条街道的两张照片。|repair|deliver|forget",
            "At first, the difference was too *subtle* to see.|刚开始，差别太细微，看不出来。|obvious|loud|bright",
            "Then I noticed a longer *shadow* under the clock tower.|接着我发现钟楼下的影子更长了。|signal|sound|number",
            "One tiny *detail* gave me the answer: the minute hand had moved.|一个小细节告诉了我答案，分针动过了。|project|noise|journey"),
        new StoryBook(12,"学术表达","断网后的答辩",
            "During our final test, the internet *signal* disappeared.|最后一次测试时，网络信号消失了。|paper|price|keyboard",
            "To *mitigate* the risk, we saved the slides offline.|为了降低风险，我们把幻灯片离线保存了。|increase|ignore|measure",
            "I also kept a paper *copy* of the most important chart.|我还留了一份最重要图表的纸质副本。|screen|signal|sound",
            "When the network failed again, we could *continue* without a pause.|网络再次中断时，我们仍能毫不停顿地继续。|stop|leave|wait"),
        new StoryBook(16,"旅行出行","雨天备选路线",
            "The *weather* report warned of heavy rain all weekend.|天气预报说整个周末都有大雨。|traffic|finance|travel",
            "We kept our plans *flexible* so we could change them quickly.|我们把计划安排得很灵活，方便随时调整。|fixed|secret|strict",
            "Instead of hiking, we spent the morning in a science *museum*.|我们没有去徒步，而是在科学博物馆度过了上午。|ticket|bridge|route",
            "A single *ticket* gave us entry to all three exhibitions.|凭一张票就能参观全部三个展览。|map|plan|path"),
        new StoryBook(18,"科技创新","两天，零预算",
            "Our team had two days and a *budget* of zero dollars.|团队只有两天，预算为零美元。|schedule|distance|speed",
            "Buying new equipment was too expensive to be *feasible*.|购买新设备的费用太高，不可行。|urgent|popular|heavy",
            "We found a cheaper *solution*: use the old computer upstairs.|我们找到了更便宜的解决方案，用楼上那台旧电脑。|problem|cost|mistake",
            "By Friday we were ready to *test* the program for errors.|到了星期五，我们已准备好测试程序、排查错误。|sell|close|forget"),
        new StoryBook(30,"户外生活","最后两瓶水",
            "With only two bottles left, we might run out of *water* before lunch.|只剩两瓶了，午饭前我们的水可能就用完了。|money|food|time",
            "I unfolded our *map* to find the nearest village.|我展开地图，寻找最近的村庄。|tent|coat|chair",
            "A narrow *path* led us through the woods to a small shop.|一条狭窄的小路引着我们穿过树林，来到一家小店。|room|shelf|bottle",
            "We bought enough to *supply* the entire group for the rest of the day.|我们买了足够的水，供全组当天余下的时间饮用。|divide|follow|count")
    };
    public static int daily(long date){return Math.floorMod((int)date,ALL.length);}
}
