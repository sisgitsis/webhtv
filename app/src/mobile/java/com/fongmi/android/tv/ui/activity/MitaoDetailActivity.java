package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import androidx.core.content.ContextCompat;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.core.text.HtmlCompat;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.databinding.ActivityMitaoDetailBinding;
import com.fongmi.android.tv.databinding.ItemMitaoActorBinding;
import com.fongmi.android.tv.following.Following;
import com.fongmi.android.tv.following.FollowingPlaybackBridge;
import com.fongmi.android.tv.following.FollowingScheduler;
import com.fongmi.android.tv.following.FollowingSettings;
import com.fongmi.android.tv.following.FollowingSource;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.google.android.material.imageview.ShapeableImageView;

import java.util.ArrayList;
import java.util.List;

/**
 * MiTao 影片详情 (design §2), opened from the portrait player's
 * 「详情 ›」 capsule for the currently loaded Vod. 播放 returns to the
 * player underneath (the design's behaviour); 收藏 / 追更 write to the
 * same Keep / Following stores the player itself uses, with the history
 * key and season handed over by VideoActivity so the following identity
 * matches the player's exactly.
 */
public class MitaoDetailActivity extends BaseActivity {

    private static final int[] AVATAR_COLORS = {0xFF5B4B8A, 0xFF2F5D50, 0xFF7A3B2E, 0xFF33526B, 0xFF6B3352, 0xFF4A6741};

    private ActivityMitaoDetailBinding mBinding;
    private boolean mFollowPending;

    public static void start(Activity activity, String key, String id, String name, String pic, String wallPic,
                             String year, String area, String typeName, String remarks, String actor,
                             String content, String historyKey, int season) {
        Intent intent = new Intent(activity, MitaoDetailActivity.class);
        intent.putExtra("key", key);
        intent.putExtra("id", id);
        intent.putExtra("name", name);
        intent.putExtra("pic", pic);
        intent.putExtra("wallPic", wallPic);
        intent.putExtra("year", year);
        intent.putExtra("area", area);
        intent.putExtra("typeName", typeName);
        intent.putExtra("remarks", remarks);
        intent.putExtra("actor", actor);
        intent.putExtra("content", content);
        intent.putExtra("historyKey", historyKey);
        intent.putExtra("season", season);
        activity.startActivity(intent);
    }

    private String extra(String name) {
        String value = getIntent().getStringExtra(name);
        return value == null ? "" : value;
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityMitaoDetailBinding.inflate(getLayoutInflater());
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.header.pageTitle.setText(R.string.mitao_detail_title);
        mBinding.header.backBtn.setOnClickListener(view -> finish());
        String name = extra("name");
        String pic = extra("pic");
        String wallPic = extra("wallPic");
        ImgUtil.load(name, TextUtils.isEmpty(wallPic) ? pic : wallPic, mBinding.heroImage);
        mBinding.detailName.setText(name);
        List<String> meta = new ArrayList<>();
        if (!extra("year").isEmpty()) meta.add(extra("year"));
        if (!extra("typeName").isEmpty()) meta.add(extra("typeName"));
        if (!extra("remarks").isEmpty()) meta.add(extra("remarks"));
        if (!extra("area").isEmpty()) meta.add(extra("area"));
        if (meta.isEmpty()) mBinding.detailMeta.setVisibility(View.GONE);
        else mBinding.detailMeta.setText(TextUtils.join(" · ", meta));
        String content = extra("content");
        if (TextUtils.isEmpty(content)) {
            mBinding.detailIntro.setVisibility(View.GONE);
        } else {
            mBinding.detailIntro.setText(content.contains("<")
                    ? HtmlCompat.fromHtml(content, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()
                    : content.trim());
        }
        buildActors();
        buildStills();
        // The design's 播放 closes the detail page back into the player
        // that opened it (VideoActivity stays in the stack underneath).
        mBinding.playBtn.setOnClickListener(view -> finish());
        mBinding.keepBtn.setOnClickListener(view -> onKeepToggle());
        mBinding.followBtn.setOnClickListener(view -> onFollowToggle());
        if (!FollowingSettings.isEnabled()) mBinding.followBtn.setVisibility(View.GONE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshKeepState();
        refreshFollowState();
    }

    private void buildActors() {
        String actor = extra("actor");
        List<String> names = new ArrayList<>();
        if (!TextUtils.isEmpty(actor)) {
            for (String part : actor.split("[,，、/\\s]+")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty() && !names.contains(trimmed)) names.add(trimmed);
                if (names.size() >= 12) break;
            }
        }
        if (names.isEmpty()) {
            mBinding.castLabel.setVisibility(View.GONE);
            mBinding.castRow.setVisibility(View.GONE);
            return;
        }
        for (String name : names) {
            ItemMitaoActorBinding item = ItemMitaoActorBinding.inflate(LayoutInflater.from(this), mBinding.castRow, false);
            item.actorName.setText(name);
            item.actorInitial.setText(name.substring(0, 1));
            item.actorAvatarBg.setBackgroundTintList(ColorStateList.valueOf(AVATAR_COLORS[Math.abs(name.hashCode()) % AVATAR_COLORS.length]));
            item.getRoot().setOnClickListener(view -> MitaoActorActivity.start(this, name, extra("key")));
            mBinding.castRow.addView(item.getRoot());
        }
    }

    private void buildStills() {
        List<String> images = new ArrayList<>();
        String wallPic = extra("wallPic");
        String pic = extra("pic");
        if (!TextUtils.isEmpty(wallPic) && !wallPic.equals(pic)) images.add(wallPic);
        if (!TextUtils.isEmpty(pic)) images.add(pic);
        if (images.isEmpty()) {
            mBinding.stillsLabel.setVisibility(View.GONE);
            mBinding.stillsRow.setVisibility(View.GONE);
            return;
        }
        int width = (int) (148 * getResources().getDisplayMetrics().density);
        int height = (int) (93 * getResources().getDisplayMetrics().density);
        int margin = (int) (8 * getResources().getDisplayMetrics().density);
        for (String image : images) {
            ShapeableImageView view = new ShapeableImageView(this);
            LinearLayoutCompat.LayoutParams params = new LinearLayoutCompat.LayoutParams(width, height);
            params.setMarginEnd(margin);
            view.setLayoutParams(params);
            view.setBackgroundColor(ContextCompat.getColor(this, R.color.mitao_tile));
            view.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            view.setShapeAppearanceModel(view.getShapeAppearanceModel().toBuilder()
                    .setAllCorners(com.google.android.material.shape.CornerFamily.ROUNDED, 8 * getResources().getDisplayMetrics().density)
                    .build());
            ImgUtil.load(extra("name"), image, view);
            mBinding.stillsRow.addView(view);
        }
    }

    private History syntheticHistory() {
        History history = new History();
        history.setKey(extra("historyKey"));
        history.setCid(VodConfig.getCid());
        history.setVodName(extra("name"));
        history.setVodPic(extra("pic"));
        return history;
    }

    private void refreshKeepState() {
        boolean kept = Keep.find(VodConfig.getCid(), extra("historyKey")) != null;
        mBinding.keepBtn.setBackgroundResource(kept ? R.drawable.shape_mitao_btn_on : R.drawable.shape_mitao_btn_chip);
        mBinding.keepIcon.setImageResource(kept ? R.drawable.ic_mitao_star_fill : R.drawable.ic_mitao_star);
        mBinding.keepIcon.setImageTintList(ColorStateList.valueOf(kept ? 0xFFFF707A : ContextCompat.getColor(this, R.color.mitao_text)));
        mBinding.keepText.setTextColor(kept ? 0xFFFF707A : ContextCompat.getColor(this, R.color.mitao_text));
    }

    private void onKeepToggle() {
        Keep existing = Keep.find(VodConfig.getCid(), extra("historyKey"));
        if (existing != null) {
            existing.delete();
            Notify.show(R.string.mitao_detail_unkept);
        } else {
            Keep keep = new Keep();
            keep.setKey(extra("historyKey"));
            keep.setCid(VodConfig.getCid());
            keep.setVodPic(extra("pic"));
            keep.setVodName(extra("name"));
            keep.setSiteName(VodConfig.get().getSite(extra("key")).getDisplayName());
            keep.setCreateTime(System.currentTimeMillis());
            keep.save();
            Notify.show(getString(R.string.mitao_detail_kept, extra("name")));
        }
        refreshKeepState();
    }

    private void refreshFollowState() {
        if (!FollowingSettings.isEnabled()) return;
        History history = syntheticHistory();
        if (!FollowingPlaybackBridge.isEligible(history)) {
            mBinding.followBtn.setVisibility(View.GONE);
            return;
        }
        String identityKey = FollowingPlaybackBridge.identityKey(history, getIntent().getIntExtra("season", 1));
        FollowingPlaybackBridge.findAsync(identityKey, item -> {
            if (isFinishing() || isDestroyed()) return;
            applyFollowState(item != null);
        });
    }

    private void applyFollowState(boolean followed) {
        mBinding.followBtn.setBackgroundResource(followed ? R.drawable.shape_mitao_btn_on : R.drawable.shape_mitao_btn_chip);
        mBinding.followText.setText(followed ? R.string.following_added : R.string.mitao_detail_follow);
        mBinding.followText.setTextColor(followed ? 0xFFFF707A : ContextCompat.getColor(this, R.color.mitao_text));
        mBinding.followIcon.setImageTintList(ColorStateList.valueOf(followed ? 0xFFFF707A : ContextCompat.getColor(this, R.color.mitao_text)));
    }

    private void onFollowToggle() {
        if (mFollowPending) return;
        History history = syntheticHistory();
        if (!FollowingPlaybackBridge.isEligible(history)) return;
        int season = getIntent().getIntExtra("season", 1);
        String identityKey = FollowingPlaybackBridge.identityKey(history, season);
        if (TextUtils.isEmpty(identityKey)) return;
        mFollowPending = true;
        FollowingPlaybackBridge.findAsync(identityKey, existing -> {
            if (isFinishing() || isDestroyed()) return;
            if (existing != null) {
                FollowingScheduler.cancelNext(this, identityKey);
                FollowingPlaybackBridge.deleteAsync(identityKey, error -> {
                    mFollowPending = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (error != null) {
                        Notify.show(error.getMessage());
                        return;
                    }
                    applyFollowState(false);
                    FollowingPlaybackBridge.refreshUnreadCountAsync(null);
                    Notify.show(R.string.following_canceled);
                });
                return;
            }
            Following item = FollowingPlaybackBridge.build(history, season);
            FollowingSource source = FollowingPlaybackBridge.source(item, history);
            FollowingPlaybackBridge.addAsync(item, source, (saved, error) -> {
                mFollowPending = false;
                if (isFinishing() || isDestroyed()) return;
                if (error != null) {
                    Notify.show(error.getMessage());
                    return;
                }
                FollowingScheduler.ensurePeriodic(this);
                FollowingScheduler.enqueueDueNow(this);
                applyFollowState(true);
                Notify.show(R.string.mitao_detail_followed_toast);
            });
        });
    }
}
