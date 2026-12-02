package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.core.view.WindowCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.LiveApi;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.databinding.DialogMitaoLpLiveBinding;
import com.fongmi.android.tv.databinding.ItemMitaoLpChannelBinding;
import com.fongmi.android.tv.databinding.ItemMitaoLpGroupBinding;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Task;
import com.fongmi.android.tv.utils.Util;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MiTao landscape live panel (design §13): the same right-edge glass
 * panel as the VOD episode panel, filled with the live source's real
 * groups and channels (current programme per row where the source
 * provides EPG), the playing channel highlighted, and an EPG block
 * for the playing channel — current programme with a 直播中 badge
 * plus the next three. Tapping a channel switches playback and keeps
 * the panel open; tapping outside or the × closes it.
 */
public class MitaoLpLiveDialog {

    public interface Listener {
        void onChannel(Channel channel);
    }

    private static final int TYPE_GROUP = 0;
    private static final int TYPE_CHANNEL = 1;
    private static final int EPG_CAP = 48;

    private final FragmentActivity mActivity;
    private final Dialog mDialog;
    private final DialogMitaoLpLiveBinding mBinding;
    private final Listener mListener;
    private final List<Object> mRows = new ArrayList<>();
    private final Map<Channel, String> mPrograms = new HashMap<>();
    private Channel mCurrent;
    private ZoneId mZone;
    private int mGeneration;

    public MitaoLpLiveDialog(FragmentActivity activity, Listener listener) {
        mActivity = activity;
        mListener = listener;
        mBinding = DialogMitaoLpLiveBinding.inflate(LayoutInflater.from(activity));
        mDialog = new Dialog(activity);
        mDialog.setContentView(mBinding.getRoot());
        mDialog.setCanceledOnTouchOutside(true);
        mBinding.list.setLayoutManager(new LinearLayoutManager(activity));
        mBinding.list.setAdapter(new Adapter());
        mBinding.close.setOnClickListener(view -> mDialog.dismiss());
        mDialog.setOnDismissListener(dialog -> mGeneration++);
    }

    public boolean isShowing() {
        return mDialog.isShowing();
    }

    public void dismiss() {
        mDialog.dismiss();
    }

    public void show(List<Group> groups, Channel current, ZoneId zone) {
        mCurrent = current;
        mZone = zone;
        mRows.clear();
        mPrograms.clear();
        if (groups != null) {
            for (Group group : groups) {
                if (group.isHidden()) continue;
                List<Channel> channels = group.getChannel();
                if (channels == null || channels.isEmpty()) continue;
                mRows.add(group);
                mRows.addAll(channels);
            }
        }
        mBinding.list.getAdapter().notifyDataSetChanged();
        scrollToCurrent();
        mDialog.show();
        Window window = mDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.gravity = Gravity.END;
            attrs.width = (int) ResUtil.dp2px(252);
            attrs.height = WindowManager.LayoutParams.MATCH_PARENT;
            attrs.dimAmount = 0f;
            window.setAttributes(attrs);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(R.style.MitaoLpAnimation);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            if (Util.isFullscreen(mActivity)) Util.hideSystemUI(window);
        }
        loadPrograms();
        loadEpgBlock();
    }

    /** After an in-panel channel switch: move the highlight + EPG block. */
    public void refreshCurrent(Channel current) {
        if (!mDialog.isShowing()) return;
        mCurrent = current;
        mBinding.list.getAdapter().notifyDataSetChanged();
        loadEpgBlock();
    }

    private void scrollToCurrent() {
        if (mCurrent == null) return;
        for (int i = 0; i < mRows.size(); i++) {
            if (mRows.get(i) == mCurrent) {
                final int position = i;
                mBinding.list.post(() -> mBinding.list.scrollToPosition(Math.max(0, position - 1)));
                return;
            }
        }
    }

    private void loadPrograms() {
        int gen = ++mGeneration;
        List<Channel> channels = new ArrayList<>();
        for (Object row : mRows) if (row instanceof Channel channel) channels.add(channel);
        Task.execute(() -> {
            int fetched = 0;
            for (Channel channel : channels) {
                if (fetched >= EPG_CAP) break;
                fetched++;
                String title = "";
                try {
                    Epg epg = LiveApi.getEpg(channel, mZone);
                    EpgData data = epg == null ? null : epg.getEpgData();
                    if (data != null) title = data.getTitle();
                } catch (Exception ignored) {
                }
                if (title == null || title.isEmpty()) continue;
                String program = title;
                App.post(() -> {
                    if (gen != mGeneration || !mDialog.isShowing()) return;
                    mPrograms.put(channel, program);
                    mBinding.list.getAdapter().notifyDataSetChanged();
                });
            }
        });
    }

    private void loadEpgBlock() {
        Channel channel = mCurrent;
        if (channel == null) {
            mBinding.epgBox.setVisibility(View.GONE);
            return;
        }
        int gen = mGeneration;
        Task.execute(() -> {
            Epg epg = null;
            try {
                epg = LiveApi.getEpg(channel, mZone);
            } catch (Exception ignored) {
            }
            Epg result = epg;
            App.post(() -> {
                if (gen != mGeneration || !mDialog.isShowing() || channel != mCurrent) return;
                paintEpgBlock(result);
            });
        });
    }

    private void paintEpgBlock(Epg epg) {
        EpgData now = epg == null ? null : epg.getEpgData();
        if (now == null || TextUtils.isEmpty(now.getTitle())) {
            mBinding.epgBox.setVisibility(View.GONE);
            return;
        }
        mBinding.epgBox.setVisibility(View.VISIBLE);
        mBinding.epgNowTitle.setText(now.getTitle());
        mBinding.epgNowTime.setText(now.getStart() + " - " + now.getEnd());
        List<EpgData> list = epg.getList();
        int index = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i) == now) index = i;
        StringBuilder next = new StringBuilder();
        for (int i = index + 1; i < list.size() && i <= index + 3; i++) {
            EpgData item = list.get(i);
            if (next.length() > 0) next.append("\n");
            next.append(item.getStart()).append("  ").append(item.getTitle());
        }
        mBinding.epgNext.setText(next.toString());
        mBinding.epgNext.setVisibility(next.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemViewType(int position) {
            return mRows.get(position) instanceof Group ? TYPE_GROUP : TYPE_CHANNEL;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_GROUP) return new GroupHolder(ItemMitaoLpGroupBinding.inflate(inflater, parent, false));
            return new ChannelHolder(ItemMitaoLpChannelBinding.inflate(inflater, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = mRows.get(position);
            if (holder instanceof GroupHolder groupHolder) {
                groupHolder.binding.groupName.setText(((Group) row).getDisplayName());
                return;
            }
            ChannelHolder channelHolder = (ChannelHolder) holder;
            Channel channel = (Channel) row;
            boolean current = channel == mCurrent;
            channelHolder.binding.name.setText(channel.getName());
            channelHolder.binding.name.setTextColor(current ? 0xFFFF707A : 0xFFFFFFFF);
            channelHolder.binding.getRoot().setBackgroundResource(current ? R.drawable.shape_mitao_cell_current : R.drawable.shape_mitao_lp_cell);
            channelHolder.binding.dot.setVisibility(current ? View.VISIBLE : View.GONE);
            String program = mPrograms.get(channel);
            channelHolder.binding.program.setText(program);
            channelHolder.binding.program.setVisibility(TextUtils.isEmpty(program) ? View.GONE : View.VISIBLE);
            channelHolder.itemView.setOnClickListener(view -> {
                if (mListener != null) mListener.onChannel(channel);
            });
        }

        @Override
        public int getItemCount() {
            return mRows.size();
        }

        private class GroupHolder extends RecyclerView.ViewHolder {

            final ItemMitaoLpGroupBinding binding;

            GroupHolder(ItemMitaoLpGroupBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }

        private class ChannelHolder extends RecyclerView.ViewHolder {

            final ItemMitaoLpChannelBinding binding;

            ChannelHolder(ItemMitaoLpChannelBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
