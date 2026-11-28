package com.fongmi.android.tv.ui.fragment;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.FragmentDramaBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.github.catvod.utils.Prefers;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.List;

/**
 * MiTao short-drama tab.
 *
 * Hosts a child {@link VodFragment} for content. While this tab is shown,
 * the global VodConfig home site is switched to the selected drama site
 * (see {@link SiteClassifier#getDramaHome}); VodConfig.setHome posts
 * RefreshEvent.home(), which is exactly how VodFragment reloads after a
 * site switch, so the child refreshes through the existing path. When the
 * tab is hidden again, the previously remembered VOD home site is restored.
 */
public class DramaFragment extends BaseFragment {

    private static final String KEY_VOD_HOME = "mitao_vod_home";
    private static final String TAG_CHILD = "mitao_drama_vod";

    private FragmentDramaBinding mBinding;
    private boolean dramaActive;

    public static DramaFragment newInstance() {
        return new DramaFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentDramaBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        if (!EventBus.getDefault().isRegistered(this)) EventBus.getDefault().register(this);
        // Added by FragmentStateManager already shown on first selection.
        if (!isHidden()) enterDrama();
    }

    /**
     * The config loads asynchronously after HomeActivity starts; when it
     * lands (HomeActivity turns ConfigEvent VOD into RefreshEvent.home()),
     * re-evaluate so an initially empty tab picks up its drama sites.
     * enterDrama() only calls setHome when the home site actually differs,
     * so the RefreshEvent posted by our own setHome cannot loop.
     */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() == RefreshEvent.Type.HOME && !isHidden()) enterDrama();
    }

    @Override
    protected void initEvent() {
        mBinding.switchSite.setOnClickListener(view -> showSitePicker());
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) leaveDrama();
        else enterDrama();
    }

    private void enterDrama() {
        if (mBinding == null) return;
        Site drama = SiteClassifier.getDramaHome(VodConfig.get().getSites());
        if (drama == null) {
            mBinding.empty.setVisibility(View.VISIBLE);
            mBinding.container.setVisibility(View.GONE);
            mBinding.switchSite.setVisibility(View.GONE);
            mBinding.siteName.setText(R.string.nav_drama);
            return;
        }
        mBinding.empty.setVisibility(View.GONE);
        mBinding.container.setVisibility(View.VISIBLE);
        mBinding.switchSite.setVisibility(View.VISIBLE);
        mBinding.siteName.setText(drama.getDisplayName());
        Site home = VodConfig.get().getHome();
        // Remember the film-tab home site so it can be restored on exit;
        // only overwrite the memory while a VOD site is actually the home,
        // so re-entering the tab never records the drama site itself.
        if (SiteClassifier.classify(home) == SiteClassifier.Kind.VOD && !TextUtils.isEmpty(home.getKey())) {
            Prefers.put(KEY_VOD_HOME, home.getKey());
        }
        ensureChild();
        dramaActive = true;
        if (!drama.getKey().equals(home.getKey())) VodConfig.get().setHome(drama);
    }

    private void leaveDrama() {
        if (!dramaActive) return;
        dramaActive = false;
        String key = Prefers.getString(KEY_VOD_HOME);
        if (TextUtils.isEmpty(key)) return;
        if (key.equals(VodConfig.get().getHome().getKey())) return;
        Site target = VodConfig.get().getSite(key);
        if (!TextUtils.isEmpty(target.getKey())) VodConfig.get().setHome(target);
    }

    private void ensureChild() {
        if (getChildFragmentManager().findFragmentByTag(TAG_CHILD) != null) return;
        getChildFragmentManager().beginTransaction()
                .add(R.id.container, VodFragment.newInstance(), TAG_CHILD)
                .commitNow();
    }

    private void showSitePicker() {
        List<Site> dramas = SiteClassifier.filter(VodConfig.get().getSites(), SiteClassifier.Kind.DRAMA);
        if (dramas.isEmpty()) return;
        Site current = SiteClassifier.getDramaHome(VodConfig.get().getSites());
        String[] names = new String[dramas.size()];
        int checked = 0;
        for (int i = 0; i < dramas.size(); i++) {
            names[i] = dramas.get(i).getName();
            if (current != null && dramas.get(i).getKey().equals(current.getKey())) checked = i;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.drama_switch_title)
                .setSingleChoiceItems(names, checked, (dialog, which) -> {
                    Site picked = dramas.get(which);
                    SiteClassifier.setDramaHome(picked);
                    if (mBinding != null) mBinding.siteName.setText(picked.getDisplayName());
                    VodConfig.get().setHome(picked);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void onDestroyView() {
        leaveDrama();
        EventBus.getDefault().unregister(this);
        super.onDestroyView();
        mBinding = null;
    }
}
