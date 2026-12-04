package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.DialogMitaoEpisodesBinding;
import com.fongmi.android.tv.databinding.ItemMitaoEpCellBinding;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.List;

/**
 * MiTao short-drama episode panel (design-built): a bottom sheet with
 * the drama's poster + title + episode count, 简介 / 选集 tabs (the
 * list tab is the default, red underline on the active tab), 30-episode
 * text segments and a 6-column grid whose current cell is red-tinted
 * with a tiny play triangle. Picking an episode reports it through the
 * callback and closes the panel at once; the × and outside taps close
 * it without changing anything.
 */
public class MitaoEpisodeDialog {

    public interface Callback {
        void onEpisode(Episode episode);
    }

    private static final int SEGMENT = 30;
    private static final int SPAN = 6;

    private final FragmentActivity mActivity;
    private final DialogMitaoEpisodesBinding mBinding;
    private final Dialog mDialog;
    private final List<Episode> mEpisodes;
    private final int mCurrent;
    private final Callback mCallback;
    private final CellAdapter mAdapter;
    private int mSegStart;

    public static void show(FragmentActivity activity, String title, String pic, String typeName, List<Episode> episodes, int current, Callback callback) {
        if (activity == null || activity.isFinishing() || episodes == null || episodes.isEmpty()) return;
        MitaoEpisodeDialog panel = new MitaoEpisodeDialog(activity, title, pic, typeName, episodes, current, callback);
        MitaoDialogs.show(panel.mDialog, activity);
        panel.mBinding.getRoot().post(panel::capHeight);
    }

    /**
     * Design cap: the panel is at most 74% of the screen height. The
     * plain-Dialog recipe has no BottomSheetBehavior to enforce it, so
     * once laid out, shrink the episode grid (it scrolls internally)
     * by whatever the sheet overflows.
     */
    private void capHeight() {
        View root = mBinding.getRoot();
        int cap = (int) (ResUtil.getScreenHeight() * 0.74f);
        int excess = root.getHeight() - cap;
        if (excess <= 0) return;
        ViewGroup.LayoutParams params = mBinding.epGrid.getLayoutParams();
        params.height = Math.max(ResUtil.dp2px(120), mBinding.epGrid.getHeight() - excess);
        mBinding.epGrid.setLayoutParams(params);
    }

    private MitaoEpisodeDialog(FragmentActivity activity, String title, String pic, String typeName, List<Episode> episodes, int current, Callback callback) {
        mActivity = activity;
        mEpisodes = episodes;
        mCurrent = current;
        mCallback = callback;
        mBinding = DialogMitaoEpisodesBinding.inflate(LayoutInflater.from(activity));
        mDialog = new Dialog(activity);
        mDialog.setContentView(mBinding.getRoot());
        mAdapter = new CellAdapter();
        init(title, pic, typeName);
    }

    private void init(String title, String pic, String typeName) {
        ImgUtil.load(title, pic, mBinding.epPoster);
        mBinding.epTitle.setText(title);
        int total = mEpisodes.size();
        mBinding.epTotal.setText(mActivity.getString(R.string.mitao_ep_total, total));
        String intro = "《" + title + "》" + (typeName == null || typeName.isEmpty() ? "" : " · " + typeName)
                + mActivity.getString(R.string.mitao_ep_intro_suffix, total);
        mBinding.epIntro.setText(intro);
        mBinding.epClose.setOnClickListener(view -> mDialog.dismiss());
        mBinding.tabIntro.setOnClickListener(view -> selectTab(true));
        mBinding.tabList.setOnClickListener(view -> selectTab(false));
        mBinding.epGrid.setLayoutManager(new GridLayoutManager(mActivity, SPAN));
        mBinding.epGrid.setAdapter(mAdapter);
        buildSegments();
        mSegStart = mCurrent < 0 ? 0 : (mCurrent / SEGMENT) * SEGMENT;
        paintSegments();
        mAdapter.submit(mSegStart);
    }

    private void selectTab(boolean intro) {
        mBinding.epIntro.setVisibility(intro ? View.VISIBLE : View.GONE);
        mBinding.epContent.setVisibility(intro ? View.GONE : View.VISIBLE);
        mBinding.tabIntroText.setTextColor(ContextCompat.getColor(mBinding.getRoot().getContext(), intro ? R.color.mitao_text : R.color.mitao_text2));
        mBinding.tabIntroText.setTypeface(null, intro ? Typeface.BOLD : Typeface.NORMAL);
        mBinding.tabIntroLine.setVisibility(intro ? View.VISIBLE : View.INVISIBLE);
        mBinding.tabListText.setTextColor(ContextCompat.getColor(mBinding.getRoot().getContext(), intro ? R.color.mitao_text2 : R.color.mitao_text));
        mBinding.tabListText.setTypeface(null, intro ? Typeface.NORMAL : Typeface.BOLD);
        mBinding.tabListLine.setVisibility(intro ? View.INVISIBLE : View.VISIBLE);
    }

    private void buildSegments() {
        int total = mEpisodes.size();
        for (int start = 0; start < total; start += SEGMENT) {
            int end = Math.min(start + SEGMENT, total);
            TextView seg = new TextView(mActivity);
            seg.setText((start + 1) + "-" + end);
            seg.setTextSize(13.5f);
            seg.setTag(start);
            seg.setPadding(0, 4, (int) (20 * mActivity.getResources().getDisplayMetrics().density), 4);
            seg.setOnClickListener(view -> {
                mSegStart = (int) view.getTag();
                paintSegments();
                mAdapter.submit(mSegStart);
            });
            mBinding.epSegs.addView(seg);
        }
    }

    private void paintSegments() {
        for (int i = 0; i < mBinding.epSegs.getChildCount(); i++) {
            TextView seg = (TextView) mBinding.epSegs.getChildAt(i);
            boolean active = (int) seg.getTag() == mSegStart;
            seg.setTextColor(ContextCompat.getColor(mBinding.getRoot().getContext(), active ? R.color.mitao_text : R.color.mitao_text2));
            seg.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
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
            holder.binding.cellText.setTextColor(current ? 0xFFFF707A : ContextCompat.getColor(holder.binding.getRoot().getContext(), R.color.mitao_text));
            holder.binding.cellBox.setBackgroundResource(current ? R.drawable.shape_mitao_cell_current : R.drawable.shape_mitao_cell);
            holder.binding.cellPlay.setVisibility(current ? View.VISIBLE : View.GONE);
            holder.itemView.setOnClickListener(view -> {
                mDialog.dismiss();
                if (mCallback != null) mCallback.onEpisode(episode);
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
