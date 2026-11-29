package com.fongmi.android.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.LiveApi;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.DialogMitaoSitePickerBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.databinding.FragmentMitaoLiveBinding;
import com.fongmi.android.tv.databinding.ItemMitaoChannelBinding;
import com.fongmi.android.tv.databinding.ItemMitaoSiteBinding;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.ui.activity.LiveActivity;
import com.fongmi.android.tv.ui.activity.SearchActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Task;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MiTao live page, built fresh from the approved design: the home top
 * bar, a 16:9 now-playing card, then channel groups — favorites first
 * (synced with the player star through the Keep store), then the
 * selected live source's real groups in order. Channels come from the
 * LiveConfig home that matches the live-classified site picked in the
 * switch popup; tapping a channel records it as the player's keep
 * position and opens LiveActivity there. EPG programme names load
 * lazily per channel and fill the tiles in as they arrive.
 */
public class MitaoLiveFragment extends BaseFragment {

    private FragmentMitaoLiveBinding mBinding;
    private Channel mNowChannel;
    private ZoneId mZoneId = ZoneId.systemDefault();
    private int mGeneration;
    private boolean mLiveLoading;
    private List<Group> mGroups = new ArrayList<>();

    // Switch-popup state, mirroring the home/drama pickers.
    private List<Site> mPickerSites = new ArrayList<>();
    private boolean mEditMode;
    private BottomSheetDialog mPickerSheet;

    public static MitaoLiveFragment newInstance() {
        return new MitaoLiveFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentMitaoLiveBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setupBadge(mBinding.badge);
        mBinding.nowCard.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                int width = mBinding.nowCard.getWidth();
                if (width <= 0) return;
                mBinding.nowCard.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                ViewGroup.LayoutParams params = mBinding.nowCard.getLayoutParams();
                params.height = width * 9 / 16;
                mBinding.nowCard.setLayoutParams(params);
            }
        });
        refresh();
    }

    @Override
    protected void initEvent() {
        mBinding.search.setOnClickListener(view -> SearchActivity.start(requireActivity()));
        mBinding.switchSite.setOnClickListener(view -> showSitePicker());
        mBinding.nowCard.setOnClickListener(view -> {
            if (mNowChannel != null) openChannel(mNowChannel);
        });
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && mBinding != null) refresh();
    }

    private void setupBadge(ImageView view) {
        int res = getResources().getIdentifier("mitao_badge", "drawable", requireContext().getPackageName());
        if (res != 0) view.setImageResource(res);
    }

    // ------------------------------------------------------------ content

    private void refresh() {
        int generation = ++mGeneration;
        syncLiveHome();
        Live home = LiveConfig.get().getHome();
        List<Group> groups = new ArrayList<>();
        if (home != null) {
            mZoneId = home.getTimeZone().isEmpty() ? ZoneId.systemDefault() : ZoneId.of(home.getTimeZone());
            for (Group group : home.getGroups()) {
                if (!group.isHidden() && !group.isKeep() && !group.getChannel().isEmpty()) groups.add(group);
            }
        }
        mGroups = groups;
        mBinding.groups.removeAllViews();
        if (groups.isEmpty()) {
            mNowChannel = null;
            mBinding.nowCard.setVisibility(View.GONE);
            // The channels come from the home live's playlist, which is
            // fetched lazily: LiveConfig may already know the lives but
            // not have parsed the playlist yet (ensureLoaded is what
            // upstream's LiveBrowse calls before showing channels). When
            // live sites exist but no groups do, parse in the background
            // and re-render when it lands instead of declaring "no
            // source". Only when there really is no live source do we
            // show the empty state.
            if (!mLiveLoading && hasLiveSites()) {
                mLiveLoading = true;
                mBinding.empty.setVisibility(View.GONE);
                Task.execute(() -> {
                    try {
                        LiveConfig.get().ensureLoaded();
                    } catch (Throwable ignored) {
                    }
                    if (getActivity() == null) return;
                    requireActivity().runOnUiThread(() -> {
                        mLiveLoading = false;
                        if (mBinding != null && !isHidden() && generation == mGeneration) refresh();
                    });
                });
                return;
            }
            mBinding.empty.setVisibility(View.VISIBLE);
            return;
        }
        mBinding.empty.setVisibility(View.GONE);
        mBinding.nowCard.setVisibility(View.VISIBLE);
        mNowChannel = pickNowChannel(home, groups);
        paintNowCard();
        Map<Channel, ItemMitaoChannelBinding> tiles = new LinkedHashMap<>();
        addFavorites(groups, tiles);
        for (Group group : groups) addGroup(group, tiles);
        loadEpg(generation, tiles);
    }

    private boolean hasLiveSites() {
        return !SiteClassifier.filter(VodConfig.get().getSites(), SiteClassifier.Kind.LIVE).isEmpty();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (!event.isLive()) return;
        if (!isHidden() && mBinding != null) refresh();
    }

    /**
     * The switch popup picks a live-classified site; the channels come
     * from the LiveConfig live with the same name. When nothing matches
     * (or nothing was picked yet), the current LiveConfig home stands.
     */
    private void syncLiveHome() {
        Site site = SiteClassifier.getLiveHome(VodConfig.get().getSites());
        if (site == null) return;
        for (Live live : LiveConfig.get().getLives()) {
            if (live.getName().equals(site.getName())) {
                if (!live.equals(LiveConfig.get().getHome())) LiveConfig.get().setHome(live);
                return;
            }
        }
    }

    private Channel pickNowChannel(Live home, List<Group> groups) {
        try {
            int[] position = LiveConfig.get().findKeepPosition(groups);
            if (position[0] >= 0 && position[0] < groups.size()) {
                List<Channel> channels = groups.get(position[0]).getChannel();
                if (position[1] >= 0 && position[1] < channels.size()) return channels.get(position[1]);
            }
        } catch (Exception ignored) {
        }
        return groups.get(0).getChannel().get(0);
    }

    private void paintNowCard() {
        mBinding.nowChannel.setText(mNowChannel.getName());
        if (mNowChannel.getLogo().isEmpty()) mBinding.nowLogo.setVisibility(View.GONE);
        else {
            mBinding.nowLogo.setVisibility(View.VISIBLE);
            mNowChannel.loadLogo(mBinding.nowLogo);
        }
        mBinding.nowProgram.setText("");
        mBinding.nowTime.setText("");
        mBinding.nowProgress.setVisibility(View.GONE);
    }

    private void addFavorites(List<Group> groups, Map<Channel, ItemMitaoChannelBinding> tiles) {
        Set<String> keys = new HashSet<>();
        for (Keep keep : Keep.getLive()) keys.add(keep.getKey());
        List<Channel> favorites = new ArrayList<>();
        if (!keys.isEmpty()) {
            for (Group group : groups) {
                for (Channel channel : group.getChannel()) {
                    if (keys.contains(channel.getName())) favorites.add(channel);
                }
            }
        }
        mBinding.groups.addView(groupTitle(getString(R.string.mitao_my_keep)));
        if (favorites.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(R.string.mitao_live_fav_empty);
            empty.setTextColor(0x80FFFFFF);
            empty.setTextSize(12);
            LinearLayoutCompat.LayoutParams params = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.topMargin = (int) ResUtil.dp2px(8);
            empty.setLayoutParams(params);
            mBinding.groups.addView(empty);
            return;
        }
        addTiles(favorites, tiles);
    }

    private void addGroup(Group group, Map<Channel, ItemMitaoChannelBinding> tiles) {
        mBinding.groups.addView(groupTitle(group.getDisplayName()));
        addTiles(group.getChannel(), tiles);
    }

    private TextView groupTitle(String text) {
        TextView title = new TextView(requireContext());
        title.setText(text);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(16);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayoutCompat.LayoutParams params = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = (int) ResUtil.dp2px(18);
        title.setLayoutParams(params);
        return title;
    }

    private void addTiles(List<Channel> channels, Map<Channel, ItemMitaoChannelBinding> tiles) {
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < channels.size(); i += 2) {
            LinearLayoutCompat row = new LinearLayoutCompat(requireContext());
            row.setOrientation(LinearLayoutCompat.HORIZONTAL);
            LinearLayoutCompat.LayoutParams rowParams = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = (int) (10 * density);
            row.setLayoutParams(rowParams);
            row.addView(tile(channels.get(i), tiles, false));
            if (i + 1 < channels.size()) row.addView(tile(channels.get(i + 1), tiles, true));
            else {
                View spacer = new View(requireContext());
                spacer.setLayoutParams(new LinearLayoutCompat.LayoutParams(0, 1, 1f));
                row.addView(spacer);
            }
            mBinding.groups.addView(row);
        }
    }

    private View tile(Channel channel, Map<Channel, ItemMitaoChannelBinding> tiles, boolean second) {
        ItemMitaoChannelBinding binding = ItemMitaoChannelBinding.inflate(LayoutInflater.from(requireContext()));
        LinearLayoutCompat.LayoutParams params = new LinearLayoutCompat.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (second) params.setMarginStart((int) ResUtil.dp2px(10));
        binding.getRoot().setLayoutParams(params);
        binding.tileName.setText(channel.getName());
        if (!channel.getLogo().isEmpty()) {
            binding.tileLogo.setVisibility(View.VISIBLE);
            channel.loadLogo(binding.tileLogo);
        }
        binding.getRoot().setOnClickListener(view -> openChannel(channel));
        tiles.put(channel, binding);
        return binding.getRoot();
    }

    private void openChannel(Channel channel) {
        // Parsed channels carry no back-reference to their group until
        // upstream's Group accessor attaches it, and setKeep() calls
        // channel.getGroup().isHidden() — tapping a channel with a null
        // group crashed the app (NPE in LiveConfig.setKeep). Attach the
        // group this channel was rendered from first; if it somehow has
        // none, open the player anyway instead of crashing.
        if (channel.getGroup() == null) {
            for (Group group : mGroups) {
                if (group.getChannel().contains(channel)) {
                    channel.group(group);
                    break;
                }
            }
        }
        if (channel.getGroup() != null) LiveConfig.get().setKeep(channel);
        LiveActivity.start(requireContext());
    }

    // ---------------------------------------------------------------- EPG

    private void loadEpg(int generation, Map<Channel, ItemMitaoChannelBinding> tiles) {
        List<Channel> targets = new ArrayList<>();
        if (mNowChannel != null) targets.add(mNowChannel);
        for (Channel channel : tiles.keySet()) {
            if (!targets.contains(channel)) targets.add(channel);
            if (targets.size() >= 48) break;
        }
        if (targets.isEmpty()) return;
        ZoneId zone = mZoneId;
        Task.execute(() -> {
            for (Channel channel : targets) {
                if (generation != mGeneration) return;
                EpgData now;
                try {
                    Epg epg = LiveApi.getEpg(channel, zone);
                    now = epg == null ? null : epg.getEpgData();
                } catch (Exception e) {
                    now = null;
                }
                if (now == null || now.getTitle().isEmpty()) continue;
                EpgData data = now;
                if (getActivity() == null) return;
                requireActivity().runOnUiThread(() -> {
                    if (generation != mGeneration || mBinding == null) return;
                    if (channel == mNowChannel) paintNowEpg(data);
                    ItemMitaoChannelBinding tile = tiles.get(channel);
                    if (tile != null) {
                        tile.tileProgram.setText(data.getTitle());
                        tile.tileProgramRow.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void paintNowEpg(EpgData data) {
        mBinding.nowProgram.setText(data.getTitle());
        mBinding.nowTime.setText(data.getStart() + "–" + data.getEnd());
        long start = data.getStartTime();
        long end = data.getEndTime();
        long now = System.currentTimeMillis();
        if (end > start && now >= start && now <= end) {
            mBinding.nowProgress.setProgress((int) ((now - start) * 100 / (end - start)));
            mBinding.nowProgress.setVisibility(View.VISIBLE);
        }
    }

    // -------------------------------------------------------------- picker

    private void showSitePicker() {
        mPickerSites = new ArrayList<>(SiteClassifier.filter(VodConfig.get().getSites(), SiteClassifier.Kind.LIVE));
        if (mPickerSites.isEmpty()) return;
        mEditMode = false;
        DialogMitaoSitePickerBinding binding = DialogMitaoSitePickerBinding.inflate(LayoutInflater.from(requireContext()));
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        dialog.setContentView(binding.getRoot());
        mPickerSheet = dialog;
        SitePickerAdapter adapter = new SitePickerAdapter();
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        ViewGroup.LayoutParams listParams = binding.list.getLayoutParams();
        listParams.height = Math.min(mPickerSites.size() * (int) ResUtil.dp2px(52), (int) ResUtil.dp2px(420));
        binding.list.setLayoutParams(listParams);
        binding.close.setOnClickListener(view -> dialog.dismiss());
        binding.editToggle.setText(R.string.home2_edit);
        binding.editToggle.setOnClickListener(view -> {
            mEditMode = !mEditMode;
            binding.editToggle.setText(mEditMode ? R.string.home2_done : R.string.home2_edit);
        });
        dialog.setOnDismissListener(dismissed -> {
            if (mPickerSheet == dialog) mPickerSheet = null;
        });
        dialog.show();
    }

    private class SitePickerAdapter extends RecyclerView.Adapter<SitePickerAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemMitaoSiteBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Site site = mPickerSites.get(position);
            Site current = SiteClassifier.getLiveHome(VodConfig.get().getSites());
            boolean isCurrent = current != null && site.getKey().equals(current.getKey());
            holder.binding.name.setText(site.getDisplayName());
            holder.binding.name.setTypeface(null, isCurrent ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            holder.binding.dot.setVisibility(isCurrent ? View.VISIBLE : View.INVISIBLE);
            holder.binding.chip.setText(kindLabel(SiteClassifier.classify(site)));
            holder.binding.getRoot().setOnClickListener(view -> {
                if (mEditMode) showKindChooser(site, this);
                else {
                    SiteClassifier.setLiveHome(site);
                    refresh();
                    if (mPickerSheet != null) mPickerSheet.dismiss();
                }
            });
        }

        @Override
        public int getItemCount() {
            return mPickerSites.size();
        }

        private class Holder extends RecyclerView.ViewHolder {

            final ItemMitaoSiteBinding binding;

            Holder(ItemMitaoSiteBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    private void showKindChooser(Site site, SitePickerAdapter adapter) {
        CharSequence[] labels = {
                getString(R.string.home2_kind_vod),
                getString(R.string.home2_kind_drama),
                getString(R.string.home2_kind_live)};
        new AlertDialog.Builder(requireContext())
                .setTitle(site.getDisplayName())
                .setItems(labels, (dialog, which) -> {
                    SiteClassifier.Kind kind = SiteClassifier.Kind.values()[which];
                    SiteClassifier.setKind(site, kind);
                    mPickerSites.clear();
                    mPickerSites.addAll(SiteClassifier.filter(VodConfig.get().getSites(), SiteClassifier.Kind.LIVE));
                    adapter.notifyDataSetChanged();
                    if (kind != SiteClassifier.Kind.LIVE) refresh();
                })
                .show();
    }

    private String kindLabel(SiteClassifier.Kind kind) {
        switch (kind) {
            case DRAMA:
                return getString(R.string.home2_kind_drama);
            case LIVE:
                return getString(R.string.home2_kind_live);
            default:
                return getString(R.string.home2_kind_vod);
        }
    }
}
