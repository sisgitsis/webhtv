package com.fongmi.android.tv.live.platforms.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.databinding.LpItemRoomBinding;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.utils.ImgUtil;

import java.util.ArrayList;
import java.util.List;

public class LpRoomAdapter extends RecyclerView.Adapter<LpRoomAdapter.ViewHolder> {

    public interface OnClickListener {
        void onItemClick(LpRoom room);
    }

    private final List<LpRoom> rooms = new ArrayList<>();
    private final OnClickListener listener;

    public LpRoomAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public void setItems(List<LpRoom> items) {
        rooms.clear();
        if (items != null) rooms.addAll(items);
        notifyDataSetChanged();
    }

    public void addItems(List<LpRoom> items) {
        if (items == null || items.isEmpty()) return;
        int start = rooms.size();
        rooms.addAll(items);
        notifyItemRangeInserted(start, items.size());
    }

    public int size() {
        return rooms.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LpItemRoomBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        LpRoom room = rooms.get(position);
        ImgUtil.load(room.title == null ? "" : room.title, room.cover == null ? "" : room.cover, holder.binding.cover);
        holder.binding.title.setText(room.title == null ? "" : room.title);
        holder.binding.nick.setText(room.nick == null ? "" : room.nick);
        String watching = room.watching == null ? "" : room.watching;
        holder.binding.watching.setText(watching);
        holder.binding.watching.setVisibility(watching.isEmpty() ? View.GONE : View.VISIBLE);
        holder.itemView.setOnClickListener(view -> {
            if (listener != null) listener.onItemClick(room);
        });
    }

    @Override
    public int getItemCount() {
        return rooms.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final LpItemRoomBinding binding;

        ViewHolder(LpItemRoomBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
