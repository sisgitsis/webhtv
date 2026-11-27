package com.fongmi.android.tv.live.platforms.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.LpItemChipBinding;
import com.fongmi.android.tv.live.platforms.LpArea;

import java.util.ArrayList;
import java.util.List;

public class LpChipAdapter extends RecyclerView.Adapter<LpChipAdapter.ViewHolder> {

    public interface OnClickListener {
        void onItemClick(int position, LpArea area);
    }

    private final List<LpArea> areas = new ArrayList<>();
    private final OnClickListener listener;
    private int selected = 0;

    public LpChipAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public void setItems(List<LpArea> items) {
        areas.clear();
        if (items != null) areas.addAll(items);
        selected = 0;
        notifyDataSetChanged();
    }

    public void setSelected(int position) {
        if (position == selected) return;
        int old = selected;
        selected = position;
        notifyItemChanged(old);
        notifyItemChanged(selected);
    }

    public int getSelected() {
        return selected;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LpItemChipBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        LpArea area = areas.get(position);
        holder.binding.chipText.setText(area.areaName);
        holder.binding.chipText.setBackgroundResource(position == selected ? R.drawable.lp_chip_selected : R.drawable.lp_chip_normal);
        holder.itemView.setOnClickListener(view -> {
            if (listener != null) listener.onItemClick(position, area);
        });
    }

    @Override
    public int getItemCount() {
        return areas.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final LpItemChipBinding binding;

        ViewHolder(LpItemChipBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
