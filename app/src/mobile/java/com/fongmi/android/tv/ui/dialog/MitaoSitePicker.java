package com.fongmi.android.tv.ui.dialog;

import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.DialogMitaoSitePickerBinding;
import com.fongmi.android.tv.databinding.ItemMitaoSiteBinding;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MiTao "切换接口" sheet, shared by the home / drama / live tabs.
 *
 * Design: drag handle, title row with the 编辑/完成 toggle and a ×,
 * a subtitle naming the current subscription + this kind's count,
 * a search box, and rows of icon tile + name + kind sub-line + a red
 * check on the current site. In edit mode every row grows in-place
 * 「移到X」 capsule buttons for the other two kinds — tapping one
 * moves the site immediately (no system chooser dialog).
 */
public class MitaoSitePicker {

    public interface Listener {
        /** A row was tapped in normal mode; the sheet dismisses after this. */
        void onPick(Site site);

        /**
         * A site was moved out of this picker's kind. {@code wasCurrent}
         * says the moved site was the current one; {@code firstRemaining}
         * is the first site still in this kind (or null when none left).
         */
        void onMovedOut(Site moved, boolean wasCurrent, Site firstRemaining);
    }

    private final FragmentActivity mActivity;
    private final SiteClassifier.Kind mKind;
    private final Listener mListener;
    private final List<Site> mAll = new ArrayList<>();
    private final List<Site> mShown = new ArrayList<>();
    private String mCurrentKey;
    private boolean mEditMode;
    private DialogMitaoSitePickerBinding mBinding;
    private BottomSheetDialog mDialog;
    private Adapter mAdapter;

    public static void show(FragmentActivity activity, SiteClassifier.Kind kind, String currentKey, Listener listener) {
        if (activity == null || activity.isFinishing() || listener == null) return;
        new MitaoSitePicker(activity, kind, currentKey, listener).open();
    }

    private MitaoSitePicker(FragmentActivity activity, SiteClassifier.Kind kind, String currentKey, Listener listener) {
        mActivity = activity;
        mKind = kind;
        mCurrentKey = currentKey == null ? "" : currentKey;
        mListener = listener;
    }

    private void open() {
        reload();
        if (mAll.isEmpty()) return;
        mBinding = DialogMitaoSitePickerBinding.inflate(LayoutInflater.from(mActivity));
        mDialog = new BottomSheetDialog(mActivity);
        mDialog.setContentView(mBinding.getRoot());
        mAdapter = new Adapter();
        mBinding.list.setLayoutManager(new LinearLayoutManager(mActivity));
        mBinding.list.setAdapter(mAdapter);
        // Cap the sheet height: rows are ~56dp each, never taller than 420dp.
        ViewGroup.LayoutParams listParams = mBinding.list.getLayoutParams();
        listParams.height = Math.min(mAll.size() * (int) ResUtil.dp2px(56), (int) ResUtil.dp2px(420));
        mBinding.list.setLayoutParams(listParams);
        mBinding.close.setOnClickListener(view -> mDialog.dismiss());
        mBinding.editToggle.setOnClickListener(view -> {
            mEditMode = !mEditMode;
            mBinding.editToggle.setText(mEditMode ? R.string.home2_done : R.string.home2_edit);
            updateSubtitle();
            mAdapter.notifyDataSetChanged();
        });
        mBinding.search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        updateSubtitle();
        applyFilter();
        mDialog.show();
    }

    private void reload() {
        mAll.clear();
        mAll.addAll(SiteClassifier.filter(VodConfig.get().getSites(), mKind));
    }

    private void applyFilter() {
        String query = mBinding == null || mBinding.search.getText() == null ? "" : mBinding.search.getText().toString().trim().toLowerCase(Locale.ROOT);
        mShown.clear();
        for (Site site : mAll) {
            if (query.isEmpty() || site.getDisplayName().toLowerCase(Locale.ROOT).contains(query)) mShown.add(site);
        }
        if (mAdapter != null) mAdapter.notifyDataSetChanged();
    }

    private void updateSubtitle() {
        if (mBinding == null) return;
        Config config = VodConfig.get().getConfig();
        String source = config == null ? "" : !TextUtils.isEmpty(config.getName()) ? config.getName() : config.getUrl();
        mBinding.subtitle.setText(mActivity.getString(mEditMode ? R.string.mitao_picker_sub_edit : R.string.mitao_picker_sub,
                source, kindLabel(mKind), mAll.size()));
    }

    private void moveSite(Site site, SiteClassifier.Kind target) {
        boolean wasCurrent = site.getKey().equals(mCurrentKey);
        SiteClassifier.setKind(site, target);
        Notify.show(mActivity.getString(R.string.mitao_moved, kindLabel(target)));
        reload();
        Site first = mAll.isEmpty() ? null : mAll.get(0);
        if (wasCurrent && first != null) mCurrentKey = first.getKey();
        updateSubtitle();
        applyFilter();
        mListener.onMovedOut(site, wasCurrent, first);
    }

    private String kindLabel(SiteClassifier.Kind kind) {
        switch (kind) {
            case DRAMA:
                return mActivity.getString(R.string.home2_kind_drama);
            case LIVE:
                return mActivity.getString(R.string.home2_kind_live);
            default:
                return mActivity.getString(R.string.home2_kind_vod);
        }
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemMitaoSiteBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Site site = mShown.get(position);
            boolean current = site.getKey().equals(mCurrentKey);
            holder.binding.name.setText(site.getDisplayName());
            holder.binding.name.setTypeface(null, current ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            holder.binding.sub.setText(kindLabel(SiteClassifier.classify(site)));
            holder.binding.check.setVisibility(current ? View.VISIBLE : View.GONE);
            holder.binding.moveBox.setVisibility(mEditMode ? View.VISIBLE : View.GONE);
            if (mEditMode) {
                List<SiteClassifier.Kind> targets = new ArrayList<>();
                for (SiteClassifier.Kind kind : SiteClassifier.Kind.values()) if (kind != mKind) targets.add(kind);
                if (targets.size() > 0) bindMove(holder.binding.move1, site, targets.get(0));
                if (targets.size() > 1) bindMove(holder.binding.move2, site, targets.get(1));
            }
            holder.binding.getRoot().setOnClickListener(view -> {
                if (mEditMode) return;
                mListener.onPick(site);
                mDialog.dismiss();
            });
        }

        private void bindMove(android.widget.TextView button, Site site, SiteClassifier.Kind target) {
            button.setText(mActivity.getString(R.string.mitao_move_to, kindLabel(target)));
            button.setOnClickListener(view -> moveSite(site, target));
        }

        @Override
        public int getItemCount() {
            return mShown.size();
        }

        private class Holder extends RecyclerView.ViewHolder {

            final ItemMitaoSiteBinding binding;

            Holder(ItemMitaoSiteBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
