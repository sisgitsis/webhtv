package com.fongmi.android.tv.ui.fragment;

import android.graphics.Color;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;


import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Filter;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.content.ActionCardHelper;
import com.fongmi.android.tv.databinding.Drama2HeroBinding;
import com.fongmi.android.tv.databinding.FragmentMitaoHomeBinding;
import com.fongmi.android.tv.databinding.Home2ItemVodBinding;
import com.fongmi.android.tv.databinding.Home2RowBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.event.StateEvent;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.FolderActivity;
import com.fongmi.android.tv.ui.activity.SearchActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.bumptech.glide.Glide;
import com.fongmi.android.tv.ui.dialog.MitaoSitePicker;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * MiTao short-drama tab (POSITION_DRAMA of HomeActivity).
 *
 * A fresh page built to the approved design — same structure as the home
 * tab (top bar, hero carousel, one poster row per category) but fed by the
 * selected DRAMA-kind site, with dot hero indicators per the design. It
 * replaces the phase-1 DramaFragment, which hosted the upstream
 * VodFragment UI; that class is deleted.
 *
 * Only DRAMA-kind sites (see SiteClassifier) belong to this tab. The two
 * content tabs share the global VodConfig home: whichever tab is visible
 * points it at its own kind (this tab: the persisted drama home from
 * SiteClassifier.getDramaHome, else the first drama site). While this tab
 * is hidden, RefreshEvent.home is only recorded as stale — the home tab
 * owns the global home then, and this tab must not fight it.
 */
public class MitaoDramaFragment extends BaseFragment {
    private static final int MAX_ROWS = 8;
    private static final int MAX_ROW_ITEMS = 12;
    private static final int MAX_HERO = 5;
    private static final long HERO_INTERVAL = 5000;

    private FragmentMitaoHomeBinding mBinding;
    private SiteViewModel mHomeModel;
    private HomeAdapter mAdapter;
    private final List<Row> mRows = new ArrayList<>();
    private List<Vod> mHero = new ArrayList<>();
    private Site mSite;
    private String mLoadedKey = "";
    private int mRowGen;
    private int mHeroGen;
    private boolean mStale;
    private Drama2HeroBinding mHeroBinding;
    private int mHeroIndex;
    private boolean mHeroFront = true;



    // Progressive row loading: a category row is only inserted into mRows
    // once its items have actually arrived (and are non-empty).
    private List<Vod> mHomeItems = new ArrayList<>();
    private Class mHomeType;
    private int mPendingRows;
    private boolean mHeroSet;
    private boolean mFallbackAdded;

    public static MitaoDramaFragment newInstance() {
        return new MitaoDramaFragment();
    }

    private static class Row {
        final Class type;
        final int order;
        List<Vod> items = new ArrayList<>();
        boolean done;

        Row(Class type, int order) {
            this.type = type;
            this.order = order;
        }
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentMitaoHomeBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        if (!EventBus.getDefault().isRegistered(this)) EventBus.getDefault().register(this);
        setupBadge(mBinding.badge);
        setupBadge(mBinding.emptyBadge);
        mBinding.rows.setLayoutManager(new LinearLayoutManager(requireContext()));
        mBinding.rows.setAdapter(mAdapter = new HomeAdapter());
        mHomeModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mHomeModel.getResult().observe(getViewLifecycleOwner(), this::onHomeResult);
        reload();
    }

    @Override
    protected void initEvent() {
        mBinding.search.setOnClickListener(view -> SearchActivity.start(requireActivity()));
        mBinding.switchSite.setOnClickListener(view -> showSitePicker());
    }

    private void setupBadge(ImageView view) {
        // Use the real badge PNG when it was copied into res at build time.
        int res = getResources().getIdentifier("mitao_badge", "drawable", requireContext().getPackageName());
        if (res != 0) view.setImageResource(res);
    }

    // ------------------------------------------------------------------ data

    private void reload() {
        if (mBinding == null) return;
        List<Site> sites = VodConfig.get().getSites();
        List<Site> vods = SiteClassifier.filter(sites, SiteClassifier.Kind.DRAMA);
        if (vods.isEmpty()) {
            mSite = null;
            mLoadedKey = "";
            mRows.clear();
            mHero = new ArrayList<>();
            mHomeItems = new ArrayList<>();
            mHomeType = null;
            mPendingRows = 0;
            mHeroSet = false;
            mAdapter.notifyDataSetChanged();
            // No drama sites: show the empty state, not the spinner. The
            // spinner is only correct while a config load is actually in
            // flight, and this fragment is only created when its tab is
            // first tapped — seconds after startup, long after the load
            // has settled. The old mConfigSeen gate waited for a NO_CONFIG
            // event that was posted before this fragment existed, so the
            // page spun forever with no subscription.
            showEmpty();
            return;
        }
        Site home = resolveDramaHome(vods);
        if (!home.getKey().equals(VodConfig.get().getHome().getKey())) {
            // setHome posts RefreshEvent.home(); the handler reloads again
            // with the home already pointing at the drama site.
            VodConfig.get().setHome(home);
            return;
        }
        if (home.getKey().equals(mLoadedKey)) {
            showContent();
            return;
        }
        loadContent(home);
    }

    private void forceReload() {
        mLoadedKey = "";
        mStale = false;
        reload();
    }

    private Site resolveDramaHome(List<Site> dramas) {
        Site current = VodConfig.get().getHome();
        if (SiteClassifier.classify(current) == SiteClassifier.Kind.DRAMA) {
            for (Site site : dramas) if (site.getKey().equals(current.getKey())) return current;
        }
        Site saved = SiteClassifier.getDramaHome(VodConfig.get().getSites());
        if (saved != null) {
            for (Site site : dramas) if (site.getKey().equals(saved.getKey())) return site;
        }
        return dramas.get(0);
    }

    private void loadContent(Site home) {
        mSite = home;
        mLoadedKey = home.getKey();
        mRowGen++;
        mRows.clear();
        mHero = new ArrayList<>();
        mHomeItems = new ArrayList<>();
        mHomeType = null;
        mPendingRows = 0;
        mHeroSet = false;
        mFallbackAdded = false;
        mAdapter.notifyDataSetChanged();
        showProgress();
        mHomeModel.homeContent();
    }

    private LinkedHashMap<String, List<Filter>> mHomeFilters;

    private void onHomeResult(Result result) {
        if (mBinding == null || result == null || mSite == null) return;
        mHomeFilters = result.getFilters();
        // Hero: prefer items that actually have a poster.
        List<Vod> hero = new ArrayList<>();
        for (Vod item : result.getList()) {
            if (hero.size() >= MAX_HERO) break;
            if (!TextUtils.isEmpty(item.getPic())) hero.add(item);
        }
        if (hero.isEmpty()) hero.addAll(result.getList().subList(0, Math.min(MAX_HERO, result.getList().size())));
        mHero = hero;
        mHeroSet = true;
        mHomeItems = new ArrayList<>(result.getList());
        mHomeType = null;
        for (Class type : result.getTypes()) if (type.isHome()) mHomeType = type;
        // Rows: one per category; the "home" pseudo-category only duplicates
        // the hero, so it is skipped unless it is the only type there is.
        // Rows are NOT added yet — each one is inserted by requestRow's
        // callback only when its items arrive non-empty, so a category that
        // returns nothing never leaves a bare header on the page.
        List<Class> types = new ArrayList<>();
        for (Class type : result.getTypes()) if (!type.isHome()) types.add(type);
        if (types.isEmpty()) types.addAll(result.getTypes());
        mRows.clear();
        mAdapter.notifyDataSetChanged();
        int count = Math.min(types.size(), MAX_ROWS);
        mPendingRows = count;
        mFallbackAdded = false;
        for (int i = 0; i < count; i++) requestRow(new Row(types.get(i), i));
        if (count == 0) maybeAddFallbackRow();
        updateProgressVisibility();
        startHero();
    }

    private void requestRow(Row row) {
        String siteKey = mSite.getKey();
        int gen = mRowGen;
        SiteViewModel model = new ViewModelProvider(this).get("home2_" + siteKey + "_" + row.type.getTypeId(), SiteViewModel.class);
        model.getResult().observe(getViewLifecycleOwner(), result -> {
            if (mBinding == null || result == null) return;
            if (gen != mRowGen || !siteKey.equals(mLoadedKey)) return;
            if (row.done) return;
            row.done = true;
            mPendingRows--;
            List<Vod> items = result.getList();
            if (items != null && !items.isEmpty()) {
                row.items = items.size() > MAX_ROW_ITEMS ? new ArrayList<>(items.subList(0, MAX_ROW_ITEMS)) : new ArrayList<>(items);
                int index = insertRowSorted(row);
                mAdapter.notifyItemInserted(index + heroOffset());
            }
            if (mPendingRows <= 0) maybeAddFallbackRow();
            updateProgressVisibility();
        });
        model.categoryContent(siteKey, row.type.getTypeId(), "1", true, extendOf(row.type));
    }

    /** Inserts a row keeping mRows sorted by category order; returns its index. */
    private int insertRowSorted(Row row) {
        int index = mRows.size();
        for (int i = 0; i < mRows.size(); i++) {
            if (mRows.get(i).order > row.order) {
                index = i;
                break;
            }
        }
        mRows.add(index, row);
        return index;
    }

    /**
     * When every category came back empty but the home result itself has
     * items, show those as a single row so the page is never a stack of
     * bare headers (or nothing at all) for sites whose category API fails.
     */
    private void maybeAddFallbackRow() {
        if (mFallbackAdded || !mRows.isEmpty() || mHomeItems.isEmpty()) return;
        mFallbackAdded = true;
        Class type = new Class();
        String title = mHomeType != null ? mHomeType.getTypeName() : "";
        if (TextUtils.isEmpty(title)) title = getString(R.string.home2_recommend);
        type.setTypeName(title);
        if (mHomeType != null) type.setTypeId(mHomeType.getTypeId());
        Row row = new Row(type, Integer.MAX_VALUE);
        row.done = true;
        row.items = mHomeItems.size() > MAX_ROW_ITEMS ? new ArrayList<>(mHomeItems.subList(0, MAX_ROW_ITEMS)) : new ArrayList<>(mHomeItems);
        mRows.add(row);
        mAdapter.notifyItemInserted(heroOffset());
    }

    /** Progress shows until the hero is set and at least one row landed (or all rows resolved). */
    private void updateProgressVisibility() {
        if (mBinding == null) return;
        if (mHeroSet && (!mRows.isEmpty() || mPendingRows <= 0)) mBinding.progress.setVisibility(View.GONE);
    }

    private HashMap<String, String> extendOf(Class type) {
        HashMap<String, String> extend = new HashMap<>();
        for (Filter filter : type.getFilters()) if (filter.getInit() != null) extend.put(filter.getKey(), filter.setSelected(filter.getInit()));
        return extend;
    }

    private int heroOffset() {
        return mHero.isEmpty() ? 0 : 1;
    }

    // ---------------------------------------------------------------- events

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() != RefreshEvent.Type.HOME) return;
        if (isHidden()) {
            mStale = true;
            return;
        }
        forceReload();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onStateEvent(StateEvent event) {
        if (event.type() != StateEvent.Type.NO_CONFIG) return;
        if (!isHidden()) reload();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) {
            stopHero();
            return;
        }
        if (mBinding == null) return;
        if (mStale || !VodConfig.get().getHome().getKey().equals(mLoadedKey)) forceReload();
        else startHero();
    }

    // ---------------------------------------------------------------- clicks

    private void onVodClick(Vod item) {
        if (mSite == null) return;
        String key = mSite.getKey();
        if (item.isAction()) {
            ActionCardHelper.handleAction(requireActivity(), key, item.getAction());
        } else if (item.isFolder()) {
            Class type = new Class();
            type.setTypeId(item.getId());
            type.setTypeName(item.getName());
            openCategory(type);
        } else if (mSite.isIndex()) {
            SearchActivity.start(requireActivity(), item.getName());
        } else {
            VideoActivity.start(requireActivity(), key, item.getId(), item.getName(), item.getPic(), null);
        }
    }

    private boolean onVodLongClick(Vod item) {
        if (item.isAction() || item.isFolder()) return false;
        SearchActivity.start(requireActivity(), item.getName());
        return true;
    }

    private void openCategory(Class type) {
        if (mSite == null) return;
        Result result = new Result();
        List<Class> types = new ArrayList<>();
        types.add(type);
        result.setTypes(types);
        // Carry the class's filters into FolderActivity — without
        // them the category page's filter bar can never render. The
        // home result's own map wins; the class's attached list is
        // the fallback (either may be the one the spider filled).
        List<Filter> classFilters = mHomeFilters == null ? null : mHomeFilters.get(type.getTypeId());
        if (classFilters == null || classFilters.isEmpty()) classFilters = type.getFilters();
        if (classFilters != null && !classFilters.isEmpty()) {
            LinkedHashMap<String, List<Filter>> filters = new LinkedHashMap<>();
            filters.put(type.getTypeId(), new ArrayList<>(classFilters));
            result.setFilters(filters);
        }
        FolderActivity.start(requireActivity(), mSite.getKey(), result);
    }

    // ------------------------------------------------------------ site picker

    private void showSitePicker() {
        MitaoSitePicker.show(requireActivity(), SiteClassifier.Kind.DRAMA,
                mSite == null ? "" : mSite.getKey(), new MitaoSitePicker.Listener() {
                    @Override
                    public void onPick(Site site) {
                        pickSite(site);
                    }

                    @Override
                    public void onMovedOut(Site moved, boolean wasCurrent, Site firstRemaining) {
                        if (wasCurrent && firstRemaining != null) pickSite(firstRemaining);
                    }
                });
    }

    private void pickSite(Site site) {
        SiteClassifier.setDramaHome(site);
        VodConfig.get().setHome(site);
    }

    // -------------------------------------------------------------- visibility

    private void showProgress() {
        mBinding.progress.setVisibility(View.VISIBLE);
        mBinding.empty.setVisibility(View.GONE);
        mBinding.rows.setVisibility(View.VISIBLE);
    }

    private void showEmpty() {
        mBinding.progress.setVisibility(View.GONE);
        mBinding.rows.setVisibility(View.GONE);
        mBinding.empty.setVisibility(View.VISIBLE);
    }

    private void showContent() {
        mBinding.progress.setVisibility(View.GONE);
        mBinding.empty.setVisibility(View.GONE);
        mBinding.rows.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------- hero

    private void startHero() {
        stopHero();
        if (mHeroBinding == null || mHero.size() < 2 || isHidden()) return;
        int gen = mHeroGen;
        App.post(() -> heroTick(gen), HERO_INTERVAL);
    }

    private void stopHero() {
        mHeroGen++;
    }

    private void heroTick(int gen) {
        if (gen != mHeroGen || mBinding == null || isHidden()) return;
        if (mHeroBinding == null || mHero.size() < 2) return;
        showHeroItem((mHeroIndex + 1) % mHero.size(), true);
        App.post(() -> heroTick(gen), HERO_INTERVAL);
    }

    /**
     * Design: the drama hero is a single large image that crossfades
     * (no swipe pager), with the info layer and centered dots whose
     * current dot stretches into a small capsule.
     */
    private void showHeroItem(int index, boolean animate) {
        Drama2HeroBinding binding = mHeroBinding;
        if (binding == null || index < 0 || index >= mHero.size()) return;
        mHeroIndex = index;
        Vod item = mHero.get(index);
        // The new image loads into the hidden layer and fades in over
        // the visible one; the layer roles then swap.
        android.widget.ImageView show = mHeroFront ? binding.imgBack : binding.imgFront;
        android.widget.ImageView hide = mHeroFront ? binding.imgFront : binding.imgBack;
        // Plain Glide (no bitmap-level crop): HeroImageView's matrix
        // applies the design's top-weighted crop itself.
        Glide.with(show).load(ImgUtil.getUrl(item.getPic())).into(show);
        if (animate) {
            show.animate().alpha(1f).setDuration(600).start();
            hide.animate().alpha(0f).setDuration(600).start();
        } else {
            show.setAlpha(1f);
            hide.setAlpha(0f);
        }
        mHeroFront = (show == binding.imgFront);
        binding.title.setText(item.getName());
        String type = item.getTypeName();
        binding.eyebrow.setText((TextUtils.isEmpty(type) ? "短剧" : type) + " · 今日推荐");
        String remarks = item.getRemarks();
        binding.meta.setText(TextUtils.isEmpty(remarks) ? (TextUtils.isEmpty(type) ? "" : type) : remarks);
        String intro = item.getContent() == null ? "" : item.getContent().replaceAll("<[^>]+>", "").trim();
        binding.intro.setText(intro);
        binding.intro.setVisibility(intro.isEmpty() ? View.GONE : View.VISIBLE);
        buildDots(binding, index);
    }

    private void buildDots(Drama2HeroBinding binding, int selected) {
        // Design: centered 4dp dots, 4dp apart; the current dot is an
        // 11dp-wide capsule at 92% white, the rest 32% white.
        LinearLayout dots = binding.dots;
        dots.removeAllViews();
        for (int i = 0; i < mHero.size(); i++) {
            View dot = new View(dots.getContext());
            boolean current = i == selected;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams((int) ResUtil.dp2px(current ? 11 : 4), (int) ResUtil.dp2px(4));
            if (i > 0) params.setMarginStart((int) ResUtil.dp2px(4));
            dot.setLayoutParams(params);
            android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
            shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            shape.setCornerRadius(ResUtil.dp2px(2));
            shape.setColor(current ? 0xEBFFFFFF : 0x52FFFFFF);
            dot.setBackground(shape);
            dots.addView(dot);
        }
    }

    // ---------------------------------------------------------------- adapters

    private class HomeAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int TYPE_HERO = 0;
        private static final int TYPE_ROW = 1;

        @Override
        public int getItemViewType(int position) {
            return position == 0 && !mHero.isEmpty() ? TYPE_HERO : TYPE_ROW;
        }

        @Override
        public int getItemCount() {
            return mRows.size() + heroOffset();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HERO) {
                Drama2HeroBinding heroBinding = Drama2HeroBinding.inflate(inflater, parent, false);
                // Design drama hero: 470 tall on a 390-wide frame.
                ViewGroup.LayoutParams lp = heroBinding.getRoot().getLayoutParams();
                if (lp != null && parent.getWidth() > 0) lp.height = (int) (parent.getWidth() * 470f / 390f);
                return new HeroHolder(heroBinding);
            }
            return new RowHolder(Home2RowBinding.inflate(inflater, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder instanceof HeroHolder) bindHero((HeroHolder) holder);
            else bindRow((RowHolder) holder, mRows.get(position - heroOffset()));
        }

        @Override
        public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
            if (holder instanceof HeroHolder && mHeroBinding == ((HeroHolder) holder).binding) mHeroBinding = null;
        }

        private void bindHero(HeroHolder holder) {
            Drama2HeroBinding binding = holder.binding;
            boolean fresh = mHeroBinding != binding;
            mHeroBinding = binding;
            if (fresh) {
                mHeroFront = true;
                binding.imgFront.setAlpha(1f);
                binding.imgBack.setAlpha(0f);
                // Keep the current slide on a rebind; only the very first
                // bind starts at index 0 (mHeroIndex's initial value).
                showHeroItem(mHeroIndex, false);
            }
            binding.getRoot().setOnClickListener(view -> {
                if (!mHero.isEmpty()) onVodClick(mHero.get(mHeroIndex));
            });
            binding.play.setOnClickListener(view -> {
                if (!mHero.isEmpty()) onVodClick(mHero.get(mHeroIndex));
            });
            // Start the auto-advance tick here (see MitaoHomeFragment: the
            // data callback races the holder bind and lost every time).
            startHero();
        }

        private void bindRow(RowHolder holder, Row row) {
            holder.binding.name.setText(row.type.getTypeName());
            holder.binding.more.setText(getString(R.string.menu_more) + " ›");
            holder.binding.more.setOnClickListener(view -> openCategory(row.type));
            holder.adapter.setItems(row.items);
        }

        private class HeroHolder extends RecyclerView.ViewHolder {

            final Drama2HeroBinding binding;

            HeroHolder(Drama2HeroBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }

        private class RowHolder extends RecyclerView.ViewHolder {

            final Home2RowBinding binding;
            final VodRowAdapter adapter;

            RowHolder(Home2RowBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
                binding.list.setLayoutManager(new LinearLayoutManager(binding.getRoot().getContext(), LinearLayoutManager.HORIZONTAL, false));
                binding.list.setAdapter(adapter = new VodRowAdapter());
            }
        }
    }

    private class VodRowAdapter extends RecyclerView.Adapter<VodRowAdapter.Holder> {

        private List<Vod> items = new ArrayList<>();

        void setItems(List<Vod> list) {
            items = list == null ? new ArrayList<>() : list;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(Home2ItemVodBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Vod item = items.get(position);
            ImgUtil.load(item.getName(), item.getPic(), holder.binding.image);
            holder.binding.name.setText(item.getName());
            holder.binding.remark.setText(item.getRemarks());
            holder.binding.remark.setVisibility(TextUtils.isEmpty(item.getRemarks()) ? View.GONE : View.VISIBLE);
            holder.binding.getRoot().setOnClickListener(view -> onVodClick(item));
            holder.binding.getRoot().setOnLongClickListener(view -> onVodLongClick(item));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        private class Holder extends RecyclerView.ViewHolder {

            final Home2ItemVodBinding binding;

            Holder(Home2ItemVodBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    @Override
    public void onDestroyView() {
        stopHero();
        EventBus.getDefault().unregister(this);
        super.onDestroyView();
        mBinding = null;
        mHeroBinding = null;
    }
}
