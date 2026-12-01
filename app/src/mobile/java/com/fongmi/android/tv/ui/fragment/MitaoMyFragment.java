package com.fongmi.android.tv.ui.fragment;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.cache.CacheCenter;
import com.fongmi.android.tv.cache.CachePolicyStore;
import com.fongmi.android.tv.databinding.FragmentMitaoMyBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.setting.ConfigSyncPolicy;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.MitaoAppearanceActivity;
import com.fongmi.android.tv.ui.activity.MitaoFollowingActivity;
import com.fongmi.android.tv.ui.activity.MitaoHistoryActivity;
import com.fongmi.android.tv.ui.activity.MitaoKeepActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.dialog.AboutDialog;
import com.fongmi.android.tv.ui.dialog.BackupProgressDialog;
import com.fongmi.android.tv.ui.dialog.CacheManagementDialog;
import com.fongmi.android.tv.ui.dialog.ChoiceDialog;
import com.fongmi.android.tv.ui.dialog.HistoryDialog;
import com.fongmi.android.tv.ui.dialog.MitaoAddDialog;
import com.fongmi.android.tv.ui.dialog.RestoreDialog;
import com.fongmi.android.tv.utils.AppVersion;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.github.catvod.bean.Doh;
import com.github.catvod.net.OkHttp;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MiTao My page, built fresh from the approved design: brand header,
 * subscription card with auto-classification stats, favorites / history /
 * following entries, and all original settings except the removed 资源
 * group. Replaces the upstream SettingFragment at HomeActivity position 1;
 * the settings subpages and dialogs are the upstream ones, wired in.
 */
public class MitaoMyFragment extends BaseFragment implements ConfigListener {

    private FragmentMitaoMyBinding mBinding;

    public static MitaoMyFragment newInstance() {
        return new MitaoMyFragment();
    }

    private HomeActivity getRoot() {
        return (HomeActivity) requireActivity();
    }

    private String getThemeModeText() {
        return switch (Setting.getThemeMode()) {
            case 0 -> getString(R.string.setting_theme_mode_light);
            case 1 -> getString(R.string.setting_theme_mode_dark);
            default -> getString(R.string.setting_theme_mode_system);
        };
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentMitaoMyBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        EventBus.getDefault().register(this);
        int res = getResources().getIdentifier("mitao_badge", "drawable", requireContext().getPackageName());
        if (res != 0) mBinding.badge.setImageResource(res);
        mBinding.versionText.setText(getString(R.string.mitao_my_version, AppVersion.fullName()));
        mBinding.incognitoSwitch.setChecked(Setting.isIncognito());
        refreshConfigCard();
        setAppearanceText();
        setCacheText();
    }

    @Override
    protected void initEvent() {
        mBinding.addConfig.setOnClickListener(view -> MitaoAddDialog.show(this));
        mBinding.subRow.setOnClickListener(view -> HistoryDialog.create().vod().manage().show(this));
        mBinding.entryKeep.setOnClickListener(view -> MitaoKeepActivity.start(requireActivity()));
        mBinding.entryHistory.setOnClickListener(view -> MitaoHistoryActivity.start(requireActivity()));
        mBinding.entryFollowing.setOnClickListener(view -> MitaoFollowingActivity.start(requireActivity()));
        mBinding.entryLocal.setOnClickListener(view -> startActivity(new android.content.Intent(requireContext(), com.fongmi.android.tv.ui.activity.FileActivity.class).putExtra("mitao_browse", true)));
        mBinding.rowEnhance.setOnClickListener(view -> getRoot().change(3));
        mBinding.rowPlayer.setOnClickListener(view -> getRoot().change(2));
        mBinding.rowAd.setOnClickListener(view -> getRoot().change(9));
        mBinding.rowDanmaku.setOnClickListener(view -> getRoot().change(4));
        mBinding.rowSubtitle.setOnClickListener(view -> getRoot().change(6));
        mBinding.rowTmdb.setOnClickListener(view -> getRoot().change(7));
        mBinding.rowAi.setOnClickListener(view -> getRoot().change(8));
        mBinding.rowAppearance.setOnClickListener(view -> MitaoAppearanceActivity.start(requireActivity()));
        mBinding.rowPersonal.setOnClickListener(view -> getRoot().change(5));
        mBinding.incognitoSwitch.setOnCheckedChangeListener((button, checked) -> Setting.putIncognito(checked));
        mBinding.rowIncognito.setOnClickListener(view -> mBinding.incognitoSwitch.toggle());
        mBinding.rowDoh.setOnClickListener(this::setDoh);
        mBinding.rowAppLock.setOnClickListener(view -> com.fongmi.android.tv.ui.dialog.MitaoAppLockDialog.show(requireActivity()));
        mBinding.rowUpdate.setOnClickListener(view -> Updater.create().start(requireActivity()));
        mBinding.rowCache.setOnClickListener(this::onCacheClear);
        mBinding.rowCache.setOnLongClickListener(this::onCacheManage);
        mBinding.rowBackup.setOnClickListener(this::onBackup);
        mBinding.rowRestore.setOnClickListener(this::onRestore);
        mBinding.rowAbout.setOnClickListener(view -> AboutDialog.show(requireActivity(), () -> Updater.create().force().start(requireActivity())));
    }

    private void refreshConfigCard() {
        if (mBinding == null) return;
        List<Site> sites = VodConfig.get().getSites();
        boolean empty = sites == null || sites.isEmpty();
        mBinding.subRow.setVisibility(empty ? View.GONE : View.VISIBLE);
        mBinding.emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
        float density = getResources().getDisplayMetrics().density;
        int padH = (int) ((empty ? 18 : 14) * density);
        int padV = (int) ((empty ? 9 : 6) * density);
        mBinding.addConfig.setPadding(padH, padV, padH, padV);
        mBinding.addConfig.setTextSize(empty ? 14 : 13);
        if (empty) return;
        Config config = VodConfig.get().getConfig();
        String name = config == null ? "" : config.getName();
        mBinding.configName.setText(TextUtils.isEmpty(name) ? VodConfig.getDesc() : name);
        mBinding.configUrl.setText(VodConfig.getUrl());
        Map<SiteClassifier.Kind, List<Site>> grouped = SiteClassifier.group(sites);
        mBinding.configStats.setText(getString(R.string.mitao_my_stats,
                sites.size(),
                sizeOf(grouped, SiteClassifier.Kind.VOD),
                sizeOf(grouped, SiteClassifier.Kind.DRAMA),
                sizeOf(grouped, SiteClassifier.Kind.LIVE),
                LiveConfig.get().getLives() == null ? 0 : LiveConfig.get().getLives().size()));
    }

    private int sizeOf(Map<SiteClassifier.Kind, List<Site>> grouped, SiteClassifier.Kind kind) {
        List<Site> list = grouped.get(kind);
        return list == null ? 0 : list.size();
    }

    private void setAppearanceText() {
        mBinding.appearanceValue.setText(getThemeModeText());
    }

    private int getDohIndex() {
        return Math.max(0, VodConfig.get().getDoh().indexOf(Doh.objectFrom(Setting.getDoh())));
    }

    private String[] getDohList() {
        List<String> list = new ArrayList<>();
        for (Doh item : VodConfig.get().getDoh()) list.add(item.getName());
        return list.toArray(new String[0]);
    }

    private void setCacheText() {
        if (!CachePolicyStore.isManagementEnabled()) {
            FileUtil.getCacheSize(new Callback() {
                @Override
                public void success(String result) {
                    if (mBinding != null && isAdded()) mBinding.cacheValue.setText(result);
                }
            });
            return;
        }
        mBinding.cacheValue.setText(R.string.cache_management_scanning);
        CacheCenter.get().requestSnapshot(false, snapshot -> {
            if (mBinding != null && isAdded()) {
                String total = FileUtil.byteCountToDisplaySize(snapshot.totalBytes());
                long quota = snapshot.systemQuotaBytes();
                mBinding.cacheValue.setText(quota > 0
                        ? getString(R.string.cache_management_inline, total, FileUtil.byteCountToDisplaySize(quota))
                        : total);
            }
        });
    }

    @Override
    public void setConfig(Config config) {
        if (config == null) return;
        String url = config.getUrl();
        if (!TextUtils.isEmpty(url) && url.startsWith("file")) {
            requireView().post(() -> PermissionUtil.requestFile(this, allGranted -> load(config)));
        } else {
            load(config);
        }
    }

    private void load(Config config) {
        switch (config.getType()) {
            case 0:
                String previousVodUrl = VodConfig.getUrl();
                VodConfig.load(config, getCallback());
                if (ConfigSyncPolicy.shouldSyncLive(previousVodUrl, LiveConfig.getUrl())) {
                    Config liveConfig = AppDatabase.get().getConfigDao().find(config.getUrl(), 1);
                    if (liveConfig != null) LiveConfig.load(liveConfig, new Callback());
                }
                break;
            case 1:
                LiveConfig.load(config, getCallback());
                break;
            case 2:
                Setting.putWall(0);
                com.fongmi.android.tv.api.config.WallConfig.load(config, getCallback());
                break;
        }
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void start() {
                Notify.progress(requireActivity());
            }

            @Override
            public void success() {
                Notify.dismiss();
                MitaoAddDialog.applyPendingKind();
                refreshConfigCard();
                setCacheText();
            }

            @Override
            public void error(String msg) {
                Notify.dismiss();
                Notify.show(msg);
            }
        };
    }

    private void setDoh(View view) {
        ChoiceDialog.showSingle(this, R.string.setting_doh, getDohList(), getDohIndex(), which -> setDoh(VodConfig.get().getDoh().get(which)));
    }

    private void setDoh(Doh doh) {
        OkHttp.dns().setDoh(doh);
        Setting.putDoh(doh.toString());
    }

    private void onCacheClear(View view) {
        if (!CachePolicyStore.isManagementEnabled()) {
            FileUtil.clearCache(new Callback() {
                @Override
                public void success() {
                    setCacheText();
                }
            });
            return;
        }
        CacheManagementDialog.cleanEverything();
    }

    private boolean onCacheManage(View view) {
        if (!CachePolicyStore.isManagementEnabled()) {
            onCacheClear(view);
            return true;
        }
        CacheManagementDialog.show(this);
        return true;
    }

    private void onBackup(View view) {
        PermissionUtil.requestFile(this, allGranted -> {
            if (!allGranted) {
                Notify.show(R.string.backup_permission_denied);
                return;
            }
            BackupProgressDialog progress = BackupProgressDialog.open(getParentFragmentManager(), "备份应用数据");
            AppDatabase.backup(new Callback() {
                @Override
                public void success() {
                    progress.finish();
                    Notify.show(R.string.backup_success);
                }

                @Override
                public void error() {
                    progress.finish();
                    Notify.show(R.string.backup_fail);
                }
            }, progress::update);
        });
    }

    private void onRestore(View view) {
        PermissionUtil.requestFile(this, allGranted -> {
            if (!allGranted) {
                Notify.show(R.string.backup_permission_denied);
                return;
            }
            RestoreDialog.create().show(requireActivity(), new Callback() {
                @Override
                public void success() {
                    Notify.show(R.string.restore_success);
                    setAppearanceText();
                    refreshConfigCard();
                }

                @Override
                public void error() {
                    Notify.show(R.string.restore_fail);
                }
            });
        });
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (event.type() != ConfigEvent.Type.COMMON) return;
        refreshConfigCard();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() != RefreshEvent.Type.CACHE) return;
        if (mBinding == null || !isAdded()) return;
        setCacheText();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (hidden) return;
        refreshConfigCard();
        setAppearanceText();
        setCacheText();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        EventBus.getDefault().unregister(this);
        mBinding = null;
    }
}
