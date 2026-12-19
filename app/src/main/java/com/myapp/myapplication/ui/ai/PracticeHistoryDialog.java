package com.myapp.myapplication.ui.ai;

import android.widget.ArrayAdapter;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import com.myapp.myapplication.data.local.entity.AIPracticeRecordEntity;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

final class PracticeHistoryDialog {
    private PracticeHistoryDialog() {}

    static void show(AppCompatActivity activity, LiveData<List<AIPracticeRecordEntity>> data,
                     Consumer<AIPracticeRecordEntity> open) {
        List<AIPracticeRecordEntity> items = new ArrayList<>();
        ArrayAdapter<String> labels = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("最近练习")
                .setAdapter(labels, (window, index) -> {
                    if (index < items.size()) open.accept(items.get(index));
                })
                .setNegativeButton("关闭", null)
                .create();
        Observer<List<AIPracticeRecordEntity>> observer = records -> {
            items.clear();
            labels.clear();
            if (records == null || records.isEmpty()) {
                labels.add("暂无记录");
                return;
            }
            items.addAll(records);
            DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
            for (AIPracticeRecordEntity item : items) {
                labels.add(format.format(new Date(item.createdAt)) + " · " + item.title);
            }
        };
        dialog.setOnDismissListener(window -> data.removeObserver(observer));
        data.observe(activity, observer);
        dialog.show();
    }
}
