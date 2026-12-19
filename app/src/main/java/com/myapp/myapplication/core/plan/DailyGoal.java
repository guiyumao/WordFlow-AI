package com.myapp.myapplication.core.plan;

/**
 * 今日目标的统一口径。首页环形进度与「今日学习计划」卡片必须用同一个分母，否则会出现
 * 截图 31-goal-custom-7-33.png 的「0 / 40 却只有 5 个新词、0 个待复习」：分母取的是
 * 学习计划上限（新词 5 + 复习 35），而当天根本没有到期复习，目标永远无法达成。
 *
 * <p>口径：每一类目标 = min(计划上限, 今日已完成 + 今日剩余可做)。剩余可做已经由 DAO 按
 * 词库可用量与剩余额度双重夹紧，因此「没有待复习」时分母自动收窄到真实任务量。
 */
public final class DailyGoal {
    public final int newDone;
    public final int newTarget;
    public final int reviewDone;
    public final int reviewTarget;

    private DailyGoal(int newDone, int newTarget, int reviewDone, int reviewTarget) {
        this.newDone = newDone;
        this.newTarget = newTarget;
        this.reviewDone = reviewDone;
        this.reviewTarget = reviewTarget;
    }

    public static DailyGoal of(int newLimit, int reviewLimit, int newDone, int remainingNew,
                               int reviewDone, int remainingDue) {
        int nd = Math.max(0, newDone);
        int rd = Math.max(0, reviewDone);
        int newTarget = Math.min(Math.max(0, newLimit), nd + Math.max(0, remainingNew));
        int reviewTarget = Math.min(Math.max(0, reviewLimit), rd + Math.max(0, remainingDue));
        return new DailyGoal(Math.min(nd, newTarget), newTarget,
                Math.min(rd, reviewTarget), reviewTarget);
    }

    public int done() {
        return newDone + reviewDone;
    }

    public int target() {
        return newTarget + reviewTarget;
    }

    public int percent() {
        int total = target();
        return total <= 0 ? 0 : (int) Math.round(done() * 100.0 / total);
    }

    /** 今日确实没有新词也没有到期复习：文案要说“暂无任务”，而不是“0 / 0 未完成”。 */
    public boolean empty() {
        return target() == 0;
    }
}
