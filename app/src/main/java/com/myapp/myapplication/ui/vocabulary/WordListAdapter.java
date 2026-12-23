package com.myapp.myapplication.ui.vocabulary;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.myapp.myapplication.data.local.pojo.WordListItem;
import com.myapp.myapplication.databinding.ItemWordBinding;

import java.util.ArrayList;
import java.util.List;

public class WordListAdapter extends RecyclerView.Adapter<WordListAdapter.ViewHolder> {

    public interface Listener {
        void onWordClick(WordListItem item);
        void onSpeakClick(WordListItem item);
        void onWordbookToggle(WordListItem item);
    }

    private final List<WordListItem> items = new ArrayList<>();
    private final Listener listener;
    private boolean details;

    public void showDetails(boolean visible) {
        if (details == visible) return;
        details = visible;
        notifyItemRangeChanged(0, getItemCount());
    }

    public WordListAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<WordListItem> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemWordBinding binding = ItemWordBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false
        );
        return new ViewHolder(binding);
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
        private final ItemWordBinding binding;

        ViewHolder(ItemWordBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(WordListItem item) {
            int visibility = details ? android.view.View.VISIBLE : android.view.View.GONE;
            binding.tvItemMeaning.setVisibility(visibility);
            binding.btnItemSpeak.setVisibility(visibility);
            binding.btnItemWordbook.setVisibility(visibility);
            binding.tvItemWord.setText(item.word);
            String initial = TextUtils.isEmpty(item.word) ? "?" : item.word.substring(0, 1).toUpperCase();
            binding.tvItemBadge.setText(initial);
            binding.tvItemPhonetic.setText(item.usPhonetic != null ? item.usPhonetic : "");
            binding.tvItemCefr.setText(item.cefrLevel);
            binding.tvItemCefr.setVisibility(!details || TextUtils.isEmpty(item.cefrLevel) ? android.view.View.GONE : android.view.View.VISIBLE);
            binding.tvItemPhonetic.setVisibility(!details || TextUtils.isEmpty(item.usPhonetic) ? android.view.View.GONE : android.view.View.VISIBLE);

            String pos = TextUtils.isEmpty(item.primaryPos) ? "" : item.primaryPos + " ";
            String meaning = TextUtils.isEmpty(item.primaryMeaningZh) ? "" : item.primaryMeaningZh;
            binding.tvItemMeaning.setText(pos + meaning);

            binding.btnItemWordbook.setText(item.isInWordbook ? "✓" : "+");

            binding.getRoot().setOnClickListener(v -> listener.onWordClick(item));
            binding.btnItemSpeak.setOnClickListener(v -> listener.onSpeakClick(item));
            binding.btnItemWordbook.setOnClickListener(v -> listener.onWordbookToggle(item));
        }
    }
}
