package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.WindowCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.databinding.DialogMitaoLpEpisodesBinding;
import com.fongmi.android.tv.databinding.ItemMitaoEpCellBinding;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

import java.util.ArrayList;
import java.util.List;

/**
 * MiTao landscape player episode panel (design §12): a 252dp glass
 * panel that slides in from the right edge of the fullscreen player —
 * flag capsules, bare-text segments of 30, and a 6-column episode
 * grid. Tapping an episode switches playback but keeps the panel
 * open; tapping a flag re-feeds the panel through {@link #refresh};
 * tapping outside or the × closes it.
 */
public class MitaoLpEpisodeDialog {

    public interface Listener {
        void onFlag(Flag flag);

        void onEpisode(Episode episode);
    }

    private static final int SEGMENT = 30;
    private static final int SPAN = 6;

    private final FragmentActivity mActivity;
    private final Dialog mDialog;
    private final DialogMitaoLpEpisodesBinding mBinding;
    private final Listener mListener;
    private final CellAdapter mAdapter;
    private List<Flag> mFlags = new ArrayList<>();
    private List<Episode> mEpisodes = new ArrayList<>();
    private Flag mFlag;
    private int mCurrent;
    private int mSegStart;

    public MitaoLpEpisodeDialog(FragmentActivity activity, Listener listener) {
        mActivity = activity;
        mListener = listener;
        mBinding = DialogMitaoLpEpisodesBinding.inflate(LayoutInflater.from(activity));
        mDialog = new Dialog(activity);
        mDialog.setContentView(mBinding.getRoot());
        mDialog.setCanceledOnTouchOutside(true);
        mAdapter = new CellAdapter();
        mBinding.grid.setLayoutManager(new GridLayoutManager(activity, SPAN));
        mBinding.grid.setAdapter(mAdapter);
        mBinding.close.setOnClickListener(view -> mDialog.dismiss());
    }

    public boolean isShowing() {
        return mDialog.isShowing();
    }

    public void dismiss() {
        mDialog.dismiss();
    }

    public void show(List<Flag> flags, Flag current, int currentEpisode) {
        if (current == null) return;
        mFlags = flags == null ? new ArrayList<>() : flags;
        setData(current, currentEpisode);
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
            // The dialog window does not inherit the player's
            // fullscreen state; without this the panel is laid out
            // against the system-bars-visible geometry.
            if (Util.isFullscreen(mActivity)) Util.hideSystemUI(window);
        }
    }

    /** Re-feed after a flag switch performed by the listener. */
    public void refresh(Flag current, int currentEpisode) {
        if (!mDialog.isShowing() || current == null) return;
        setData(current, currentEpisode);
    }

    /** Move only the current-episode highlight (episode switched in-panel). */
    public void refreshCurrent(int currentEpisode) {
        if (!mDialog.isShowing()) return;
        mCurrent = currentEpisode;
        int seg = mCurrent < 0 ? 0 : (mCurrent / SEGMENT) * SEGMENT;
        if (seg != mSegStart) {
            mSegStart = seg;
            buildSegments();
            mAdapter.submit(mSegStart);
        } else {
            mAdapter.notifyDataSetChanged();
        }
    }

    private void setData(Flag flag, int currentEpisode) {
        mFlag = flag;
        mEpisodes = flag.getEpisodes() == null ? new ArrayList<>() : flag.getEpisodes();
        mCurrent = currentEpisode;
        buildFlags();
        mSegStart = mCurrent < 0 ? 0 : (mCurrent / SEGMENT) * SEGMENT;
        buildSegments();
        mAdapter.submit(mSegStart);
    }

    private void buildFlags() {
        mBinding.flags.removeAllViews();
        for (Flag flag : mFlags) {
            boolean selected = mFlag != null && flag.getFlag().equals(mFlag.getFlag());
            TextView chip = new TextView(mActivity);
            chip.setText(flag.getShow());
            chip.setTextSize(12.5f);
            chip.setTextColor(selected ? Color.WHITE : 0xB3FFFFFF);
            chip.setBackgroundResource(selected ? R.drawable.shape_mitao_follow_pill : R.drawable.shape_mitao_chip_off);
            chip.setPadding((int) ResUtil.dp2px(12), (int) ResUtil.dp2px(6), (int) ResUtil.dp2px(12), (int) ResUtil.dp2px(6));
            ViewGroup.MarginLayoutParams params = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd((int) ResUtil.dp2px(8));
            chip.setLayoutParams(params);
            chip.setOnClickListener(view -> {
                if (!selected && mListener != null) mListener.onFlag(flag);
            });
            mBinding.flags.addView(chip);
        }
    }

    private void buildSegments() {
        mBinding.segments.removeAllViews();
        for (int start = 0; start < mEpisodes.size(); start += SEGMENT) {
            final int segStart = start;
            int end = Math.min(start + SEGMENT, mEpisodes.size());
            TextView tab = new TextView(mActivity);
            tab.setText((start + 1) + "-" + end);
            tab.setTextSize(13.5f);
            boolean active = segStart == mSegStart;
            tab.setTextColor(active ? Color.WHITE : 0x80FFFFFF);
            tab.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tab.setPadding((int) ResUtil.dp2px(8), (int) ResUtil.dp2px(4), (int) ResUtil.dp2px(8), (int) ResUtil.dp2px(4));
            ViewGroup.MarginLayoutParams params = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd((int) ResUtil.dp2px(6));
            tab.setLayoutParams(params);
            tab.setOnClickListener(view -> {
                mSegStart = segStart;
                buildSegments();
                mAdapter.submit(mSegStart);
            });
            mBinding.segments.addView(tab);
        }
    }

    private class CellAdapter extends RecyclerView.Adapter<CellAdapter.Holder> {

        private int mStart;
        private int mCount;

        void submit(int start) {
            mStart = start;
            mCount = Math.min(SEGMENT, mEpisodes.size() - start);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemMitaoEpCellBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            int index = mStart + position;
            Episode episode = mEpisodes.get(index);
            boolean current = index == mCurrent;
            holder.binding.cellText.setText(String.valueOf(index + 1));
            // The panel is fixed dark glass over video in both themes,
            // so its cell text/background stay light-on-dark.
            holder.binding.cellText.setTextColor(current ? 0xFFFF707A : Color.WHITE);
            holder.binding.cellBox.setBackgroundResource(current ? R.drawable.shape_mitao_cell_current : R.drawable.shape_mitao_lp_cell);
            holder.binding.cellPlay.setVisibility(current ? View.VISIBLE : View.GONE);
            holder.itemView.setOnClickListener(view -> {
                // Design: the panel stays open on an episode switch.
                mCurrent = index;
                notifyDataSetChanged();
                if (mListener != null) mListener.onEpisode(episode);
            });
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        class Holder extends RecyclerView.ViewHolder {

            final ItemMitaoEpCellBinding binding;

            Holder(ItemMitaoEpCellBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
