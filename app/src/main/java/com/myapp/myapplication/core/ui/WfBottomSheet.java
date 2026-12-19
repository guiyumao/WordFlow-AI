package com.myapp.myapplication.core.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.*;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.myapp.myapplication.core.theme.ThemeManager;

public final class WfBottomSheet extends BottomSheetDialog {
    public final LinearLayout body;
    public WfBottomSheet(Context context, String title) {
        super(context);
        int pad = Math.round(context.getResources().getDisplayMetrics().density * 20);
        ScrollView scroll = new ScrollView(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad,pad,pad,pad*2);
        TextView heading = new TextView(context);
        heading.setText(title);
        heading.setTextSize(21);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(ThemeManager.palette(context).textPrimary);
        column.addView(heading);
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        scroll.addView(column);
        scroll.setBackgroundColor(ThemeManager.palette(context).surface);
        setContentView(scroll);
    }
    public TextView row(String text, Runnable action) {
        TextView v = new TextView(getContext());
        int pad = Math.round(v.getResources().getDisplayMetrics().density * 16);
        v.setPadding(0,pad,0,pad);
        v.setTextSize(16);
        v.setText(text);
        v.setTextColor(action == null ? ThemeManager.palette(getContext()).textPrimary :
                ThemeManager.palette(getContext()).accent);
        if (action != null) v.setOnClickListener(view -> action.run());
        body.addView(v);
        return v;
    }
}
