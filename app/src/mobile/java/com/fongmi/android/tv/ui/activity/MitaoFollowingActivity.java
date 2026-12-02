package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import androidx.core.content.ContextCompat;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.databinding.ActivityMitaoFollowingBinding;
import com.fongmi.android.tv.databinding.ItemMitaoFollowingBinding;
import com.fongmi.android.tv.following.Following;
import com.fongmi.android.tv.following.FollowingPlaybackBridge;
import com.fongmi.android.tv.following.FollowingSource;
import com.fongmi.android.tv.following.FollowingStore;
import com.fongmi.android.tv.following.FollowingUpdatePolicy;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.Task;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.List;

/**
 * MiTao 我的追更 (design §6): chips 全部/影视/短剧, the note line, then
 * 影视 / 短剧 sections of follow rows with 更新至第N集 / 已追平 badges.
 * Data is the same FollowingStore the players write to; tapping a row
 * continues playback exactly like the upstream page's onContinue.
 */
public class MitaoFollowingActivity extends BaseActivity {

    private record Entry(Following item, FollowingSource source) {
    }

    private ActivityMitaoFollowingBinding mBinding;
    private int mFilter; // 0 all, 1 vod, 2 drama
    private List<Entry> mVodItems = new ArrayList<>();
    private List<Entry> mDramaItems = new ArrayList<>();

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, MitaoFollowingActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityMitaoFollowingBinding.inflate(getLayoutInflater());
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.header.pageTitle.setText(R.string.mitao_following_title);
        mBinding.header.backBtn.setOnClickListener(view -> finish());
        mBinding.chipAll.setOnClickListener(view -> setFilter(0));
        mBinding.chipVod.setOnClickListener(view -> setFilter(1));
        mBinding.chipDrama.setOnClickListener(view -> setFilter(2));
        styleChips();
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void setFilter(int filter) {
        if (mFilter == filter) return;
        mFilter = filter;
        styleChips();
        buildSections();
    }

    private void styleChips() {
        TextView[] chips = {mBinding.chipAll, mBinding.chipVod, mBinding.chipDrama};
        for (int i = 0; i < chips.length; i++) {
            boolean selected = i == mFilter;
            chips[i].setBackgroundResource(selected ? R.drawable.shape_mitao_follow_pill : R.drawable.shape_mitao_chip_off);
            chips[i].setTextColor(selected ? 0xFFFFFFFF : ContextCompat.getColor(this, R.color.mitao_text));
        }
    }

    private void load() {
        Task.execute(() -> {
            List<Entry> vod = new ArrayList<>();
            List<Entry> drama = new ArrayList<>();
            for (Following item : FollowingStore.list()) {
                Entry entry = new Entry(item, FollowingStore.preferredSource(item.identityKey));
                SiteClassifier.Kind kind = SiteClassifier.classify(VodConfig.get().getSite(item.siteKey));
                (kind == SiteClassifier.Kind.DRAMA ? drama : vod).add(entry);
            }
            App.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                mVodItems = vod;
                mDramaItems = drama;
                buildSections();
            });
        });
    }

    private void buildSections() {
        mBinding.sections.removeAllViews();
        if ((mFilter == 0 || mFilter == 1) && !mVodItems.isEmpty()) addSection(R.string.mitao_lib_vod, mVodItems);
        if ((mFilter == 0 || mFilter == 2) && !mDramaItems.isEmpty()) addSection(R.string.mitao_lib_drama, mDramaItems);
    }

    private void addSection(int titleRes, List<Entry> items) {
        MaterialTextView label = new MaterialTextView(this);
        label.setText(titleRes);
        label.setTextColor(ContextCompat.getColor(this, R.color.mitao_text2));
        label.setTextSize(12);
        label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayoutCompat.LayoutParams labelParams = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(18);
        labelParams.bottomMargin = dp(8);
        label.setLayoutParams(labelParams);
        mBinding.sections.addView(label);

        LinearLayoutCompat card = new LinearLayoutCompat(this);
        card.setOrientation(LinearLayoutCompat.VERTICAL);
        card.setBackgroundResource(R.drawable.shape_mitao_card);
        card.setPadding(dp(14), dp(4), dp(14), dp(4));
        mBinding.sections.addView(card);

        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                View divider = new View(this);
                divider.setBackgroundColor(0x1AFFFFFF);
                LinearLayoutCompat.LayoutParams dividerParams = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dividerParams.setMarginStart(dp(56));
                divider.setLayoutParams(dividerParams);
                card.addView(divider);
            }
            card.addView(buildRow(items.get(i)));
        }
    }

    private View buildRow(Entry entry) {
        Following item = entry.item();
        ItemMitaoFollowingBinding row = ItemMitaoFollowingBinding.inflate(LayoutInflater.from(this), mBinding.sections, false);
        ImgUtil.load(item.vodName, item.vodPic, row.rowPoster);
        row.rowTitle.setText(item.vodName);
        int total = item.seasonTotalEpisodes > 0 ? item.seasonTotalEpisodes : item.seriesTotalEpisodes;
        StringBuilder sub = new StringBuilder();
        if (item.watchedEpisode > 0) sub.append(getString(R.string.mitao_following_seen, item.watchedEpisode));
        if (total > 0) sub.append(getString(R.string.mitao_following_total, total));
        if (sub.length() == 0) row.rowSub.setVisibility(View.GONE);
        else row.rowSub.setText(sub.toString());
        int released = FollowingUpdatePolicy.releasedEpisode(item);
        boolean hasNew = item.hasUpdate && item.unwatchedCount > 0 && released > 0;
        if (hasNew) {
            row.rowBadge.setText(getString(R.string.mitao_following_badge_new, released));
            row.rowBadge.setBackgroundResource(R.drawable.shape_mitao_badge_new);
            row.rowBadge.setTextColor(0xFFFF707A);
        } else {
            row.rowBadge.setText(R.string.mitao_following_badge_done);
            row.rowBadge.setBackgroundResource(R.drawable.shape_mitao_badge_done);
            row.rowBadge.setTextColor(ContextCompat.getColor(this, R.color.mitao_text2));
        }
        row.getRoot().setOnClickListener(view -> onContinue(entry));
        return row.getRoot();
    }

    private void onContinue(Entry entry) {
        Following item = entry.item();
        FollowingSource source = entry.source();
        FollowingPlaybackBridge.markReadAsync(item.identityKey, null);
        Task.execute(() -> {
            FollowingStore.reconcile(item);
            History history = FollowingStore.historyFor(item, source);
            App.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (history != null) {
                    VideoActivity.startFromFollowingHistory(this, history);
                    return;
                }
                if (source == null || TextUtils.isEmpty(source.siteKey) || TextUtils.isEmpty(source.vodId)) {
                    Notify.show(R.string.following_check_failed);
                    return;
                }
                TmdbItem tmdb = item.tmdbId > 0 ? new TmdbItem(item.tmdbId, item.mediaType, item.vodName,
                        "", "", item.vodPic, "", "", 0.0) : null;
                TmdbDetailActivity.start(this, source.siteKey, source.vodId, item.vodName, item.vodPic, "", tmdb, Setting.getDetailOpenMode());
            });
        });
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
