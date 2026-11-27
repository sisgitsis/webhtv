package com.fongmi.android.tv.live.platforms.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.databinding.LpItemPlatformBinding;
import com.fongmi.android.tv.live.platforms.LpSite;

import java.util.List;

public class LpPlatformAdapter extends RecyclerView.Adapter<LpPlatformAdapter.ViewHolder> {

    public interface OnClickListener {
        void onItemClick(LpSite site);
    }

    private final List<LpSite> sites;
    private final OnClickListener listener;

    public LpPlatformAdapter(List<LpSite> sites, OnClickListener listener) {
        this.sites = sites;
        this.listener = listener;
    }

    static String badgeFor(String siteId) {
        switch (siteId) {
            case "bilibili": return "B";
            case "douyu": return "斗";
            case "huya": return "虎";
            case "douyin": return "抖";
            case "kuaishou": return "快";
            case "yy": return "YY";
            case "cc": return "CC";
            default: return "?";
        }
    }

    static int colorFor(String siteId) {
        switch (siteId) {
            case "bilibili": return Color.parseColor("#FB7299");
            case "douyu": return Color.parseColor("#FF5D23");
            case "huya": return Color.parseColor("#FF9600");
            case "douyin": return Color.parseColor("#FE2C55");
            case "kuaishou": return Color.parseColor("#FF4906");
            case "yy": return Color.parseColor("#FFC400");
            case "cc": return Color.parseColor("#E60012");
            default: return Color.parseColor("#607D8B");
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LpItemPlatformBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        LpSite site = sites.get(position);
        holder.binding.name.setText(site.name());
        holder.binding.badge.setText(badgeFor(site.id()));
        holder.binding.badge.setBackgroundTintList(ColorStateList.valueOf(colorFor(site.id())));
        holder.itemView.setOnClickListener(view -> {
            if (listener != null) listener.onItemClick(site);
        });
    }

    @Override
    public int getItemCount() {
        return sites.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final LpItemPlatformBinding binding;

        ViewHolder(LpItemPlatformBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
