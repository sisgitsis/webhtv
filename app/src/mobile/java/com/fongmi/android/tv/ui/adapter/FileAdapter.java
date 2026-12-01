package com.fongmi.android.tv.ui.adapter;

import android.media.MediaMetadataRetriever;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterFileBinding;
import com.fongmi.android.tv.utils.Task;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class FileAdapter extends RecyclerView.Adapter<FileAdapter.ViewHolder> {

    private static final int WINDOW_SIZE = 128;
    private static final int WINDOW_STEP = 32;
    private static final int WINDOW_EDGE = 12;
    private static final int WINDOW_MAX = WINDOW_SIZE + WINDOW_STEP;

    private final OnClickListener listener;
    private final List<File> mItems;
    private boolean selectDir;
    private File dir;
    private int visibleStart;
    private int visibleEnd;
    private boolean windowUpdatePending;

    // MiTao design (§7): media rows show "size · duration"; durations are
    // probed off the UI thread once per path and cached for the session.
    private static final ConcurrentHashMap<String, String> DURATION_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> DURATION_PENDING = ConcurrentHashMap.newKeySet();

    public static boolean isMedia(File file) {
        String n = file.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".avi") || n.endsWith(".mov")
                || n.endsWith(".flv") || n.endsWith(".ts") || n.endsWith(".m3u8") || n.endsWith(".webm")
                || n.endsWith(".rmvb") || n.endsWith(".mp3") || n.endsWith(".flac") || n.endsWith(".wav")
                || n.endsWith(".aac") || n.endsWith(".ogg");
    }

    private void bindSub(ViewHolder holder, File file) {
        if (file.isDirectory()) {
            holder.binding.size.setVisibility(View.GONE);
            return;
        }
        StringBuilder sub = new StringBuilder(Formatter.formatFileSize(holder.itemView.getContext(), file.length()));
        if (isMedia(file)) {
            String duration = DURATION_CACHE.get(file.getAbsolutePath());
            if (duration != null) {
                if (!duration.isEmpty()) sub.append(" · ").append(duration);
            } else {
                probeDuration(file);
            }
        }
        holder.binding.size.setText(sub);
        holder.binding.size.setVisibility(View.VISIBLE);
    }

    private void probeDuration(File file) {
        String path = file.getAbsolutePath();
        if (!DURATION_PENDING.add(path)) return;
        Task.execute(() -> {
            String duration = "";
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(path);
                String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (value != null) duration = formatDuration(Long.parseLong(value));
            } catch (Exception ignored) {
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {
                }
                DURATION_PENDING.remove(path);
            }
            DURATION_CACHE.put(path, duration);
            if (!duration.isEmpty()) App.post(() -> refreshFile(file));
        });
    }

    private void refreshFile(File file) {
        int index = mItems.indexOf(file);
        if (index < 0) return;
        int adapterPosition = (selectDir ? index + 1 : index) - visibleStart;
        if (adapterPosition >= 0 && adapterPosition < getItemCount()) notifyItemChanged(adapterPosition);
    }

    private static String formatDuration(long millis) {
        long seconds = millis / 1000;
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long rest = seconds % 60;
        return hours > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
                : String.format(Locale.ROOT, "%02d:%02d", minutes, rest);
    }

    public FileAdapter(OnClickListener listener) {
        this.mItems = new ArrayList<>();
        this.listener = listener;
    }

    public interface OnClickListener {

        void onItemClick(File file);

        void onCurrentDirClick(File dir);
    }

    public void addAll(File dir, List<File> items, boolean selectDir) {
        this.dir = dir;
        this.selectDir = selectDir;
        mItems.clear();
        mItems.addAll(items);
        setWindowAround(0);
        notifyDataSetChanged();
    }

    public void addAll(List<File> items) {
        addAll(null, items, false);
    }

    @Override
    public int getItemCount() {
        return visibleEnd - visibleStart;
    }

    public void scheduleWindowUpdate(RecyclerView recyclerView) {
        if (windowUpdatePending) return;
        windowUpdatePending = true;
        recyclerView.post(() -> {
            windowUpdatePending = false;
            expandWindow(recyclerView);
        });
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterFileBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        int itemPosition = visibleStart + position;
        if (selectDir && itemPosition == 0) {
            holder.binding.name.setText(R.string.lut_select_current_dir);
            holder.binding.size.setVisibility(View.GONE);
            holder.binding.getRoot().setOnClickListener(v -> listener.onCurrentDirClick(dir));
            holder.binding.image.setImageResource(R.drawable.ic_folder);
            return;
        }
        File file = mItems.get(selectDir ? itemPosition - 1 : itemPosition);
        holder.binding.name.setText(file.getName());
        holder.binding.getRoot().setOnClickListener(v -> listener.onItemClick(file));
        holder.binding.image.setImageResource(file.isDirectory() ? R.drawable.ic_folder : isMedia(file) ? R.drawable.ic_mitao_play_tri : R.drawable.ic_file);
        bindSub(holder, file);
    }

    private void expandWindow(RecyclerView recyclerView) {
        if (recyclerView.isComputingLayout()) {
            scheduleWindowUpdate(recyclerView);
            return;
        }
        if (!(recyclerView.getLayoutManager() instanceof LinearLayoutManager manager)) return;
        int first = manager.findFirstVisibleItemPosition();
        int last = manager.findLastVisibleItemPosition();
        if (first == RecyclerView.NO_POSITION || last == RecyclerView.NO_POSITION) return;
        int oldStart = visibleStart;
        int oldEnd = visibleEnd;
        int top = getTop(manager, first);
        int newStart = visibleStart;
        int newEnd = visibleEnd;
        boolean prepend = first <= WINDOW_EDGE;
        boolean append = last >= getItemCount() - WINDOW_EDGE - 1;
        if (prepend) newStart = Math.max(0, visibleStart - WINDOW_STEP);
        if (append) newEnd = Math.min(getTotalCount(), visibleEnd + WINDOW_STEP);
        if (newEnd - newStart > WINDOW_MAX) {
            if (prepend) newEnd = Math.min(newEnd, newStart + WINDOW_MAX);
            else if (append) newStart = Math.max(0, newEnd - WINDOW_MAX);
        }
        applyWindowChange(recyclerView, manager, first, top, oldStart, oldEnd, newStart, newEnd);
    }

    private int getTotalCount() {
        return mItems.size() + (selectDir ? 1 : 0);
    }

    private int getTop(LinearLayoutManager manager, int position) {
        View view = manager.findViewByPosition(position);
        return view == null ? 0 : view.getTop();
    }

    private void applyWindowChange(RecyclerView recyclerView, LinearLayoutManager manager, int first, int top, int oldStart, int oldEnd, int newStart, int newEnd) {
        if (oldStart == newStart && oldEnd == newEnd) return;
        if (newStart < oldStart) {
            int inserted = oldStart - newStart;
            visibleStart = newStart;
            notifyItemRangeInserted(0, inserted);
            recyclerView.post(() -> manager.scrollToPositionWithOffset(first + inserted, top));
        }
        if (newEnd > oldEnd) {
            int inserted = newEnd - oldEnd;
            int position = oldEnd - visibleStart;
            visibleEnd = newEnd;
            notifyItemRangeInserted(position, inserted);
        }
        if (newStart > oldStart) {
            int removed = newStart - oldStart;
            visibleStart = newStart;
            notifyItemRangeRemoved(0, removed);
            recyclerView.post(() -> manager.scrollToPositionWithOffset(Math.max(0, first - removed), top));
        }
        if (newEnd < oldEnd) {
            int removed = oldEnd - newEnd;
            visibleEnd = newEnd;
            notifyItemRangeRemoved(newEnd - visibleStart, removed);
        }
    }

    private void setWindowAround(int position) {
        int total = getTotalCount();
        if (total == 0) {
            visibleStart = visibleEnd = 0;
            return;
        }
        int half = WINDOW_SIZE / 2;
        visibleStart = Math.max(0, position - half);
        visibleEnd = Math.min(total, visibleStart + WINDOW_SIZE);
        visibleStart = Math.max(0, visibleEnd - WINDOW_SIZE);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterFileBinding binding;

        ViewHolder(@NonNull AdapterFileBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
