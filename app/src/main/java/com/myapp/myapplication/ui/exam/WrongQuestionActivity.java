package com.myapp.myapplication.ui.exam;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.data.local.entity.WrongQuestionEntity;
import com.myapp.myapplication.data.repository.ExamRepository;
import com.myapp.myapplication.databinding.ActivityWrongQuestionsBinding;

import java.util.ArrayList;
import java.util.List;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Wrong question book supporting AI explanation review, resolution marking, and retry sessions.
 */
public class WrongQuestionActivity extends AppCompatActivity {

    private ActivityWrongQuestionsBinding binding;
    private ExamRepository examRepository;
    private final List<WrongQuestionEntity> items = new ArrayList<>();
    private RecyclerView.Adapter<WrongVH> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityWrongQuestionsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootWrongQuestions, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        examRepository = ((WordFlowApp) getApplication()).getExamRepository();
        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnRetryAllWrong.setOnClickListener(v ->
                startActivity(ExamSessionActivity.newIntent(this, "", "WRONG_RETRY", "", "", false))
        );

        adapter = new RecyclerView.Adapter<>() {
            @NonNull
            @Override
            public WrongVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                LinearLayout card = new LinearLayout(parent.getContext());
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.bg_glass_card);
                int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
                card.setPadding(pad, pad, pad, pad);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
                card.setLayoutParams(lp);
                return new WrongVH(card);
            }

            @Override
            public void onBindViewHolder(@NonNull WrongVH holder, int position) {
                holder.bind(items.get(position));
            }

            @Override
            public int getItemCount() {
                return items.size();
            }
        };

        binding.rvWrongQuestions.setLayoutManager(new LinearLayoutManager(this));
        binding.rvWrongQuestions.setAdapter(adapter);

        examRepository.observeWrongQuestions("", true).observe(this, list -> {
            items.clear();
            if (list != null) items.addAll(list);
            adapter.notifyDataSetChanged();
            boolean empty = items.isEmpty();
            binding.tvEmptyWrong.setVisibility(empty ? View.VISIBLE : View.GONE);
            binding.rvWrongQuestions.setVisibility(empty ? View.GONE : View.VISIBLE);
        });
    }

    class WrongVH extends RecyclerView.ViewHolder {
        TextView tvMeta, tvStem;
        Button btnExplain, btnResolve;

        WrongVH(LinearLayout root) {
            super(root);
            tvMeta = new TextView(root.getContext());
            tvMeta.setTextColor(themeColor(R.attr.wfAccent));
            tvMeta.setTextSize(12f);
            root.addView(tvMeta);

            tvStem = new TextView(root.getContext());
            tvStem.setTextColor(themeColor(R.attr.wfTextPrimary));
            tvStem.setTextSize(14f);
            tvStem.setPadding(0, 8, 0, 8);
            root.addView(tvStem);

            LinearLayout row = new LinearLayout(root.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            btnExplain = new Button(root.getContext());
            btnExplain.setText("AI 解析");
            btnResolve = new Button(root.getContext());
            btnResolve.setText("标记已掌握");
            row.addView(btnExplain);
            row.addView(btnResolve);
            root.addView(row);
        }

        void bind(WrongQuestionEntity w) {
            tvMeta.setText(w.systemId + " · " + w.questionType + " · 错误 " + w.wrongCount + " 次");
            tvStem.setText(w.stem);
            btnExplain.setOnClickListener(v -> startActivity(ExamExplanationActivity.newIntent(
                    WrongQuestionActivity.this, w.questionId, w.stem, w.optionsJson,
                    w.passage, w.correctAnswer, w.answerStatus, w.lastUserAnswer
            )));
            btnResolve.setOnClickListener(v -> examRepository.setWrongResolved(w.questionId, true));
        }
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}
