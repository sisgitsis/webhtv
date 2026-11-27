package com.fongmi.android.tv.live.platforms.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;

import androidx.media3.common.MediaMetadata;
import androidx.media3.ui.PlayerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.databinding.LpActivityPlayerBinding;
import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpPlayResolution;
import com.fongmi.android.tv.live.platforms.LpQuality;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.LpSite;
import com.fongmi.android.tv.live.platforms.LpSites;
import com.fongmi.android.tv.live.platforms.LpStatus;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.danmaku.LiveDanmakuBuffer;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.ui.custom.CustomSeekView;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Room page for a platform room: loads the detail, offers quality / line
 * (CDN) selection and plays through webhtv's existing PlaybackActivity /
 * PlayerManager path. Platform danmaku is fed into the same
 * DanmakuController the player uses for its own live danmaku.
 */
public class LpPlayerActivity extends PlaybackActivity {

    private LpActivityPlayerBinding mBinding;
    private final PlaybackService.NavigationCallback mNavigationCallback = new PlaybackService.NavigationCallback() {
    };

    private LpSite mSite;
    private String mSiteId;
    private String mRoomId;
    private String mTitle;
    private String mNick;
    private String mCover;

    private LpRoom mRoom;
    private List<LpQuality> mQualities = new ArrayList<>();
    private LpQuality mCurrentQuality;
    private LpPlayResolution mResolution;
    private int mLineIndex;

    private Result mPendingResult;
    private MediaMetadata mPendingMetadata;

    private LpDanmaku mDanmaku;
    private final List<LpDanmakuMessage> mPendingDanmaku = new ArrayList<>();
    private boolean mDanmakuFlushActive;

    private final Runnable mFlushRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mDanmakuFlushActive) return;
            flushDanmaku();
            App.post(this, 300);
        }
    };

    public static void start(Activity activity, String siteId, LpRoom room) {
        Intent intent = new Intent(activity, LpPlayerActivity.class);
        intent.putExtra("siteId", siteId);
        intent.putExtra("roomId", room.roomId);
        intent.putExtra("title", room.title == null ? "" : room.title);
        intent.putExtra("nick", room.nick == null ? "" : room.nick);
        intent.putExtra("cover", room.cover == null ? "" : room.cover);
        activity.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = LpActivityPlayerBinding.inflate(getLayoutInflater());
    }

    @Override
    protected PlaybackService.NavigationCallback getNavigationCallback() {
        return mNavigationCallback;
    }

    @Override
    protected CustomSeekView getSeekView() {
        return mBinding.seek;
    }

    @Override
    protected PlayerView getExoView() {
        return mBinding.exo;
    }

    @Override
    protected String getPlaybackKey() {
        // Read from the intent: PlaybackActivity may call this before initView
        // has assigned the fields.
        return "lp:" + getIntent().getStringExtra("siteId") + ":" + getIntent().getStringExtra("roomId");
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        super.initView(savedInstanceState);
        mSiteId = getIntent().getStringExtra("siteId");
        mRoomId = getIntent().getStringExtra("roomId");
        mTitle = getIntent().getStringExtra("title");
        mNick = getIntent().getStringExtra("nick");
        mCover = getIntent().getStringExtra("cover");
        mSite = LpSites.get(mSiteId);
        mBinding.title.setText(mTitle == null ? "" : mTitle);
        if (mSite == null || mRoomId == null || mRoomId.isEmpty()) {
            mBinding.progress.setVisibility(View.GONE);
            Notify.show(R.string.lp_load_failed);
            finish();
            return;
        }
        loadRoom();
    }

    @Override
    protected void initEvent() {
        mBinding.back.setOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());
        mBinding.playPause.setOnClickListener(guarded(() -> {
            if (player().isPlaying()) {
                player().pause();
                mBinding.playPause.setImageResource(R.drawable.lp_ic_play);
            } else {
                player().play();
                mBinding.playPause.setImageResource(R.drawable.lp_ic_pause);
            }
        }));
        mBinding.quality.setOnClickListener(view -> showQualityDialog());
        mBinding.line.setOnClickListener(view -> showLineDialog());
    }

    @Override
    protected void onServiceConnected() {
        player().setDanmakuController(mBinding.exo.getDanmakuController());
        if (mPendingResult != null) {
            Result result = mPendingResult;
            MediaMetadata metadata = mPendingMetadata;
            mPendingResult = null;
            mPendingMetadata = null;
            startPlayer(getPlaybackKey(), result, false, playTimeout(), metadata);
        }
    }

    @Override
    protected void onPlayingChanged(boolean isPlaying) {
        mBinding.playPause.setImageResource(isPlaying ? R.drawable.lp_ic_pause : R.drawable.lp_ic_play);
    }

    @Override
    protected void onError(String msg) {
        mBinding.progress.setVisibility(View.GONE);
        Notify.show(msg == null || msg.isEmpty() ? ResUtil.getString(R.string.lp_play_failed) : msg);
    }

    private long playTimeout() {
        try {
            long timeout = LiveConfig.get().getHome().getTimeout();
            return timeout > 0 ? timeout : 15000;
        } catch (Exception e) {
            return 15000;
        }
    }

    private void loadRoom() {
        LpRoom stub = new LpRoom();
        stub.roomId = mRoomId;
        stub.platform = mSiteId;
        stub.title = mTitle;
        stub.nick = mNick;
        stub.cover = mCover;
        Task.executor().execute(() -> {
            try {
                LpRoom detail = mSite.getRoomDetail(stub);
                App.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    mRoom = detail;
                    if (detail.title != null && !detail.title.isEmpty()) {
                        mTitle = detail.title;
                        mBinding.title.setText(detail.title);
                    }
                    if (detail.nick != null && !detail.nick.isEmpty()) mNick = detail.nick;
                    if (detail.cover != null && !detail.cover.isEmpty()) mCover = detail.cover;
                    startDanmaku(detail);
                });
                if (detail.liveStatus != LpStatus.LIVE && !detail.isRecord) {
                    App.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        mBinding.progress.setVisibility(View.GONE);
                        Notify.show(R.string.lp_offline);
                    });
                    return;
                }
                List<LpQuality> qualities = mSite.getPlayQualities(detail);
                if (qualities == null || qualities.isEmpty()) {
                    App.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        mBinding.progress.setVisibility(View.GONE);
                        Notify.show(R.string.lp_no_qualities);
                    });
                    return;
                }
                LpQuality quality = qualities.get(0);
                LpPlayResolution resolution = mSite.getPlayUrls(detail, quality);
                App.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    mQualities = qualities;
                    mCurrentQuality = quality;
                    mResolution = resolution;
                    mLineIndex = 0;
                    mBinding.quality.setText(quality.quality);
                    if (resolution == null || resolution.urls == null || resolution.urls.isEmpty()) {
                        mBinding.progress.setVisibility(View.GONE);
                        Notify.show(R.string.lp_no_lines);
                        return;
                    }
                    startPlayback(resolution.urls.get(0));
                });
            } catch (Exception e) {
                App.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    mBinding.progress.setVisibility(View.GONE);
                    String message = e.getMessage();
                    Notify.show(message == null || message.isEmpty() ? ResUtil.getString(R.string.lp_load_failed) : message);
                });
            }
        });
    }

    private void startPlayback(String url) {
        Result result = new Result();
        result.setUrl(url);
        if (mRoom != null && mRoom.httpHeaders != null && !mRoom.httpHeaders.isEmpty()) {
            result.setHeader(new HashMap<>(mRoom.httpHeaders));
        }
        MediaMetadata metadata = PlayerManager.buildMetadata(
                mTitle == null ? "" : mTitle,
                mNick == null ? "" : mNick,
                mCover == null ? "" : mCover);
        mBinding.progress.setVisibility(View.GONE);
        mBinding.playPause.setImageResource(R.drawable.lp_ic_pause);
        if (isServiceReady()) {
            startPlayer(getPlaybackKey(), result, false, playTimeout(), metadata);
        } else {
            mPendingResult = result;
            mPendingMetadata = metadata;
        }
    }

    private void showQualityDialog() {
        if (mQualities == null || mQualities.isEmpty()) {
            Notify.show(R.string.lp_no_qualities);
            return;
        }
        String[] labels = new String[mQualities.size()];
        int checked = 0;
        for (int i = 0; i < mQualities.size(); i++) {
            labels[i] = mQualities.get(i).quality;
            if (mQualities.get(i) == mCurrentQuality) checked = i;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.lp_quality)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    switchQuality(mQualities.get(which));
                })
                .show();
    }

    private void switchQuality(LpQuality quality) {
        if (quality == null || quality == mCurrentQuality || mRoom == null) return;
        mCurrentQuality = quality;
        mBinding.quality.setText(quality.quality);
        mBinding.progress.setVisibility(View.VISIBLE);
        Task.executor().execute(() -> {
            try {
                LpPlayResolution resolution = mSite.getPlayUrls(mRoom, quality);
                App.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    mResolution = resolution;
                    mLineIndex = 0;
                    if (resolution == null || resolution.urls == null || resolution.urls.isEmpty()) {
                        mBinding.progress.setVisibility(View.GONE);
                        Notify.show(R.string.lp_no_lines);
                        return;
                    }
                    startPlayback(resolution.urls.get(0));
                });
            } catch (Exception e) {
                App.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    mBinding.progress.setVisibility(View.GONE);
                    String message = e.getMessage();
                    Notify.show(message == null || message.isEmpty() ? ResUtil.getString(R.string.lp_load_failed) : message);
                });
            }
        });
    }

    private void showLineDialog() {
        if (mResolution == null || mResolution.urls == null || mResolution.urls.isEmpty()) {
            Notify.show(R.string.lp_no_lines);
            return;
        }
        String[] labels = new String[mResolution.urls.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = ResUtil.getString(R.string.lp_line) + " " + (i + 1);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.lp_line)
                .setSingleChoiceItems(labels, Math.min(mLineIndex, labels.length - 1), (dialog, which) -> {
                    dialog.dismiss();
                    if (which != mLineIndex) {
                        mLineIndex = which;
                        startPlayback(mResolution.urls.get(which));
                    }
                })
                .show();
    }

    // ---- danmaku bridge -------------------------------------------------

    private void startDanmaku(LpRoom detail) {
        if (detail.danmakuData == null) return;
        try {
            mDanmaku = mSite.createDanmaku();
        } catch (Exception e) {
            mDanmaku = null;
        }
        if (mDanmaku == null) return;
        mDanmakuFlushActive = true;
        App.post(mFlushRunnable, 300);
        try {
            mDanmaku.start(detail.danmakuData, new LpDanmaku.Callback() {
                @Override
                public void onMessage(LpDanmakuMessage message) {
                    if (message == null) return;
                    if (message.type == LpDanmakuMessage.Type.ONLINE) {
                        App.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            mBinding.audience.setText(ResUtil.getString(R.string.lp_audience, formatAudience(message.onlineValue)));
                        });
                        return;
                    }
                    synchronized (mPendingDanmaku) {
                        if (mPendingDanmaku.size() < 512) mPendingDanmaku.add(message);
                    }
                }
            });
        } catch (Exception e) {
            mDanmakuFlushActive = false;
            mDanmaku = null;
        }
    }

    private void flushDanmaku() {
        if (isFinishing() || isDestroyed()) return;
        List<LpDanmakuMessage> drained;
        synchronized (mPendingDanmaku) {
            if (mPendingDanmaku.isEmpty()) return;
            drained = new ArrayList<>(mPendingDanmaku);
            mPendingDanmaku.clear();
        }
        if (!DanmakuSetting.isShow()) return;
        androidx.media3.ui.danmaku.DanmakuController controller = mBinding.exo.getDanmakuController();
        if (controller == null) return;
        long now = SystemClock.elapsedRealtime();
        List<androidx.media3.ui.danmaku.Danmaku> batch = new ArrayList<>(drained.size());
        for (LpDanmakuMessage message : drained) {
            boolean priority = message.type == LpDanmakuMessage.Type.SUPER_CHAT;
            int pool = priority
                    ? androidx.media3.ui.danmaku.Danmaku.POOL_SPECIAL
                    : androidx.media3.ui.danmaku.Danmaku.POOL_NORMAL;
            long ttl = priority
                    ? LiveDanmakuBuffer.DEFAULT_PRIORITY_TTL_MS
                    : LiveDanmakuBuffer.DEFAULT_NORMAL_TTL_MS;
            batch.add(new androidx.media3.ui.danmaku.Danmaku(message.text, 0L,
                    androidx.media3.ui.danmaku.Danmaku.TYPE_SCROLL, message.colorArgb, 0f, pool, "", 0L)
                    .setLiveExpiryElapsedRealtimeMs(now + ttl));
        }
        if (!batch.isEmpty()) controller.offerLiveBatch(batch);
    }

    private static String formatAudience(long value) {
        if (value >= 10000) {
            long whole = value / 10000;
            long frac = (value % 10000) / 1000;
            return frac == 0 ? whole + "万" : whole + "." + frac + "万";
        }
        return String.valueOf(value);
    }

    @Override
    protected void onDestroy() {
        mDanmakuFlushActive = false;
        if (mDanmaku != null) {
            try {
                mDanmaku.stop();
            } catch (Exception ignored) {
            }
            mDanmaku = null;
        }
        super.onDestroy();
    }
}
