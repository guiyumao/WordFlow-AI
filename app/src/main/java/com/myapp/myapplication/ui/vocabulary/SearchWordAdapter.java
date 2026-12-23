package com.myapp.myapplication.ui.vocabulary;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.myapp.myapplication.R;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.local.pojo.WordListItem;
import com.myapp.myapplication.databinding.ItemSearchWordBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * 下拉搜索词条列表：单词 + 词性释义 + 收藏星标。
 */
public class SearchWordAdapter extends RecyclerView.Adapter<SearchWordAdapter.ViewHolder> {

    public interface Listener {
        void onWordClick(WordListItem item);

        void onFavoriteClick(WordListItem item);
    }

    private final List<WordListItem> items = new ArrayList<>();
    private final Listener listener;

    public SearchWordAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<WordListItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public void notifyFavoriteChanged(WordListItem item) {
        int index = items.indexOf(item);
        if (index >= 0) notifyItemChanged(index);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSearchWordBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemSearchWordBinding binding;

        ViewHolder(ItemSearchWordBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(WordListItem item) {
            binding.tvSearchWord.setText(item.word);
            String pos = TextUtils.isEmpty(item.primaryPos) ? "" : item.primaryPos + " ";
            String meaning = TextUtils.isEmpty(item.primaryMeaningZh) ? "" : item.primaryMeaningZh;
            binding.tvSearchMeaning.setText(pos + meaning);
            binding.btnSearchFavorite.setText(item.isFavorite ? "★" : "☆");
            binding.btnSearchFavorite.setTextColor(ThemeManager.color(
                    binding.getRoot().getContext(),
                    item.isFavorite ? R.attr.wfAccent : R.attr.wfTextHint));
            binding.btnSearchFavorite.setContentDescription(item.isFavorite ? "取消收藏" : "收藏");
            binding.getRoot().setOnClickListener(v -> listener.onWordClick(item));
            binding.btnSearchFavorite.setOnClickListener(v -> listener.onFavoriteClick(item));
        }
    }
}
