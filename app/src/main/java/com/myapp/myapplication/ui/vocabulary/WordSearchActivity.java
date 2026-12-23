package com.myapp.myapplication.ui.vocabulary;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.myapp.myapplication.R;
import com.myapp.myapplication.core.search.SearchHistoryStore;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.local.pojo.WordListItem;
import com.myapp.myapplication.databinding.ActivityWordSearchBinding;

import java.util.List;

/**
 * 首页下拉后进入的搜索页（参考不背单词）：顶部实时输入框 + 取消，
 * 下方展示最近搜索与词条列表（单词 / 词性释义 / 收藏星标）。
 */
public class WordSearchActivity extends AppCompatActivity implements SearchWordAdapter.Listener {
    private ActivityWordSearchBinding binding;
    private VocabularyViewModel viewModel;
    private SearchWordAdapter adapter;

    public static Intent open(Context context) {
        return new Intent(context, WordSearchActivity.class);
    }

    @Override
    protected void onCreate(Bundle state) {
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityWordSearchBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootWordSearch, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        viewModel = new ViewModelProvider(this).get(VocabularyViewModel.class);
        adapter = new SearchWordAdapter(this);
        binding.rvSearchResults.setLayoutManager(new LinearLayoutManager(this));
        binding.rvSearchResults.setAdapter(adapter);
        viewModel.observeWords().observe(this, list -> {
            adapter.submitList(list);
            boolean empty = list == null || list.isEmpty();
            binding.tvSearchEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
            binding.rvSearchResults.setVisibility(empty ? View.GONE : View.VISIBLE);
        });

        binding.btnSearchCancel.setOnClickListener(v -> closeSearch());
        binding.btnSearchClear.setOnClickListener(v -> {
            binding.etSearchInput.setText("");
            binding.etSearchInput.requestFocus();
        });
        binding.btnSearchHistoryClear.setOnClickListener(v -> {
            SearchHistoryStore.clear(this);
            renderHistory();
        });
        binding.etSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable s) {
                String query = s == null ? "" : s.toString().trim();
                binding.btnSearchClear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                viewModel.setQuery(query);
                renderHistory();
            }
        });
        binding.etSearchInput.setOnEditorActionListener((v, action, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (action != EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            String query = binding.etSearchInput.getText().toString().trim();
            if (!query.isEmpty()) {
                SearchHistoryStore.record(this, query);
                renderHistory();
            }
            hideKeyboard();
            return true;
        });

        renderHistory();
        // 进入搜索页先展示历史与词条，不自动弹键盘；点输入框再输入
        binding.rootWordSearch.setFocusableInTouchMode(true);
        binding.rootWordSearch.requestFocus();
        binding.etSearchInput.clearFocus();
    }

    private void renderHistory() {
        List<String> history = SearchHistoryStore.load(this);
        String query = binding.etSearchInput.getText() == null
                ? "" : binding.etSearchInput.getText().toString().trim();
        binding.searchHistoryPanel.setVisibility(
                !query.isEmpty() || history.isEmpty() ? View.GONE : View.VISIBLE);
        binding.searchHistoryChips.removeAllViews();
        int accent = ThemeManager.color(this, R.attr.wfAccent);
        for (String term : history) {
            TextView chip = new TextView(this);
            chip.setText(term);
            chip.setTextSize(13);
            chip.setTextColor(accent);
            chip.setSingleLine(true);
            chip.setBackgroundResource(R.drawable.bg_chip_wf);
            chip.setPadding(ThemeManager.dp(this, 12), ThemeManager.dp(this, 6),
                    ThemeManager.dp(this, 12), ThemeManager.dp(this, 6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = ThemeManager.dp(this, 8);
            chip.setOnClickListener(v -> {
                binding.etSearchInput.setText(term);
                binding.etSearchInput.setSelection(term.length());
                SearchHistoryStore.record(this, term);
            });
            binding.searchHistoryChips.addView(chip, lp);
        }
    }

    @Override
    public void onWordClick(WordListItem item) {
        String query = binding.etSearchInput.getText().toString().trim();
        if (!query.isEmpty()) SearchHistoryStore.record(this, query);
        startActivity(WordDetailActivity.newIntent(this, item.wordId, item.packId));
    }

    @Override
    public void onFavoriteClick(WordListItem item) {
        item.isFavorite = !item.isFavorite;
        adapter.notifyFavoriteChanged(item);
        viewModel.toggleFavorite(item);
    }

    private void closeSearch() {
        hideKeyboard();
        finish();
    }

    private void hideKeyboard() {
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(binding.etSearchInput.getWindowToken(), 0);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.search_stay, R.anim.search_slide_up_out);
    }
}
