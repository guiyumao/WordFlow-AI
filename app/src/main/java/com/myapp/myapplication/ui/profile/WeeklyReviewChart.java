package com.myapp.myapplication.ui.profile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import com.myapp.myapplication.R;
import com.myapp.myapplication.data.local.dao.ReviewLogDao.ReviewDay;

import java.time.LocalDate;
import java.util.List;

public final class WeeklyReviewChart extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] ratings = new int[7];
    private LocalDate firstDay = LocalDate.now().minusDays(6);

    public WeeklyReviewChart(Context context, AttributeSet attrs) {
        super(context, attrs);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void showWeek(LocalDate start, List<ReviewDay> values) {
        firstDay = start;
        java.util.Arrays.fill(ratings, 0);
        for (ReviewDay day : values) {
            if (day.date == null) continue;
            long index = java.time.temporal.ChronoUnit.DAYS.between(firstDay, LocalDate.parse(day.date));
            if (index >= 0 && index < ratings.length) ratings[(int) index] = day.ratings;
        }
        StringBuilder description = new StringBuilder("近七天评分次数");
        for (int i = 0; i < ratings.length; i++) {
            description.append("，").append(firstDay.plusDays(i)).append(" ").append(ratings[i]).append(" 次");
        }
        setContentDescription(description);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float base = getHeight() - 26 * density;
        float height = base - 24 * density;
        float column = getWidth() / (float) ratings.length;
        int maximum = 1;
        for (int count : ratings) maximum = Math.max(maximum, count);
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, getResources().getDisplayMetrics()));
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < ratings.length; i++) {
            float x = (i + 0.5f) * column;
            float top = base - height * ratings[i] / maximum;
            paint.setColor(themeColor(R.attr.wfAccent));
            canvas.drawRoundRect(x - column * .22f, Math.min(top, base - density), x + column * .22f,
                    base, 4 * density, 4 * density, paint);
            paint.setColor(themeColor(R.attr.wfTextSecondary));
            canvas.drawText(String.valueOf(ratings[i]), x, top - 5 * density, paint);
            LocalDate day = firstDay.plusDays(i);
            canvas.drawText(day.getMonthValue() + "/" + day.getDayOfMonth(), x, base + 18 * density, paint);
        }
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(getContext(), attr);
    }
}
