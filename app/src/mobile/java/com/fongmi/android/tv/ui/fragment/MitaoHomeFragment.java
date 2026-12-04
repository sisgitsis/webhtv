package com.fongmi.android.tv.ui.fragment;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Filter;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.content.ActionCardHelper;
import com.fongmi.android.tv.databinding.FragmentMitaoHomeBinding;
import com.fongmi.android.tv.databinding.Home2HeroBinding;
import com.fongmi.android.tv.databinding.Home2HeroPageBinding;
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
import com.github.catvod.utils.Prefers;
import com.fongmi.android.tv.ui.dialog.MitaoSitePicker;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * MiTao Netflix-style home (position 0 of HomeActivity).
 *
 * Top bar (badge + app name + search + site switch), a hero carousel fed by
 * the home result, then one horizontal poster row per category of the
 * current VOD site. Data goes through the same SiteViewModel calls
 * TypeFragment uses: homeContent() for types + hero items, and
 * categoryContent(key, typeId, "1", true, extend) per row, each on its own
 * keyed SiteViewModel so rows arrive progressively.
 *
 * Only VOD-kind sites (see SiteClassifier) belong to this tab. If the global
 * home currently points at another kind (the drama tab moves it around),
 * the remembered VOD home (Prefers "mitao_vod_home", maintained by this
 * tab's pickSite) wins, then the first VOD site. While this tab is hidden,
 * RefreshEvent.home is only recorded as stale — the drama tab owns the
 * global home while it is visible, and this tab must not fight it.
 */
public class MitaoHomeFragment extends BaseFragment {

    private static final String KEY_VOD_HOME = "mitao_vod_home";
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
    private ValueAnimator mHeroFill;
    private boolean mConfigSeen;
    private boolean mStale;
    private ViewPager mHeroPager;



    // Progressive row loading: a category row is only inserted into mRows
    // once its items have actually arrived (and are non-empty).
    private List<Vod> mHomeItems = new ArrayList<>();
    private Class mHomeType;
    private int mPendingRows;
    private boolean mHeroSet;
    private boolean mFallbackAdded;

    public static MitaoHomeFragment newInstance() {
        return new MitaoHomeFragment();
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
        List<Site> vods = SiteClassifier.filter(sites, SiteClassifier.Kind.VOD);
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
            if (sites.isEmpty() && !mConfigSeen) showProgress();
            else showEmpty();
            return;
        }
        mConfigSeen = true;
        Site home = resolveVodHome(vods);
        if (!home.getKey().equals(VodConfig.get().getHome().getKey())) {
            // setHome posts RefreshEvent.home(); the handler reloads again
            // with the home already pointing at the VOD site.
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

    private Site resolveVodHome(List<Site> vods) {
        Site current = VodConfig.get().getHome();
        if (SiteClassifier.classify(current) == SiteClassifier.Kind.VOD) {
            for (Site site : vods) if (site.getKey().equals(current.getKey())) return current;
        }
        String saved = Prefers.getString(KEY_VOD_HOME);
        if (!TextUtils.isEmpty(saved)) {
            for (Site site : vods) if (site.getKey().equals(saved)) return site;
        }
        return vods.get(0);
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
        mConfigSeen = true;
        if (isHidden()) {
            mStale = true;
            return;
        }
        forceReload();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onStateEvent(StateEvent event) {
        if (event.type() != StateEvent.Type.NO_CONFIG) return;
        mConfigSeen = true;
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
        MitaoSitePicker.show(requireActivity(), SiteClassifier.Kind.VOD,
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
        // Remember the pick so the VOD home survives the drama tab
        // pointing the global home at a drama site in between.
        Prefers.put(KEY_VOD_HOME, site.getKey());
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
        if (mHeroPager == null || mHero.size() < 2 || isHidden()) return;
        int gen = mHeroGen;
        App.post(() -> heroTick(gen), HERO_INTERVAL);
    }

    private void stopHero() {
        mHeroGen++;
        if (mHeroFill != null) {
            mHeroFill.cancel();
            mHeroFill = null;
        }
    }

    private void heroTick(int gen) {
        if (gen != mHeroGen || mBinding == null || isHidden()) return;
        if (mHeroPager == null || mHeroPager.getAdapter() == null || mHeroPager.getAdapter().getCount() < 2) return;
        int next = (mHeroPager.getCurrentItem() + 1) % mHeroPager.getAdapter().getCount();
        mHeroPager.setCurrentItem(next, true);
        App.post(() -> heroTick(gen), HERO_INTERVAL);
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
                Home2HeroBinding heroBinding = Home2HeroBinding.inflate(inflater, parent, false);
                // Design hero: 496 tall on a 390-wide frame (~1.27 x width),
                // not the old fixed 240dp strip.
                ViewGroup.LayoutParams lp = heroBinding.getRoot().getLayoutParams();
                if (lp != null && parent.getWidth() > 0) lp.height = (int) (parent.getWidth() * 496f / 390f);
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
            if (holder instanceof HeroHolder && mHeroPager == ((HeroHolder) holder).binding.pager) mHeroPager = null;
        }

        private void bindHero(HeroHolder holder) {
            Home2HeroBinding binding = holder.binding;
            if (binding.pager.getAdapter() == null) {
                binding.pager.setAdapter(new HeroPagerAdapter());
                binding.pager.setCurrentItem(0, false);
                buildIndicator(binding, 0);
            } else {
                // Rebind with the same pager: keep the current slide instead
                // of yanking the carousel back to the first item.
                buildIndicator(binding, binding.pager.getCurrentItem());
            }
            mHeroPager = binding.pager;
            // The auto-advance tick must start here: the data callback fires
            // before the hero holder is bound, so starting there raced a
            // null mHeroPager and the carousel never advanced at all.
            startHero();
        }

        private void bindRow(RowHolder holder, Row row) {
            holder.binding.name.setText(row.type.getTypeName());
            holder.binding.more.setText(getString(R.string.menu_more) + " ›");
            holder.binding.more.setOnClickListener(view -> openCategory(row.type));
            holder.adapter.setItems(row.items);
        }

        private void buildIndicator(Home2HeroBinding binding, int selected) {
            // Design: full-width segmented progress bars — every segment
            // shares the row equally, finished ones are full, the current
            // one fills linearly over the 5s interval, upcoming are dim.
            if (mHeroFill != null) {
                mHeroFill.cancel();
                mHeroFill = null;
            }
            LinearLayout indicator = binding.indicator;
            indicator.removeAllViews();
            View currentFill = null;
            for (int i = 0; i < mHero.size(); i++) {
                FrameLayout segment = new FrameLayout(indicator.getContext());
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, (int) ResUtil.dp2px(14), 1f);
                if (i > 0) params.setMarginStart((int) ResUtil.dp2px(4));
                segment.setLayoutParams(params);
                View track = new View(segment.getContext());
                track.setBackgroundColor(0x3DFFFFFF);
                FrameLayout.LayoutParams trackParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (int) ResUtil.dp2px(2));
                trackParams.gravity = android.view.Gravity.CENTER_VERTICAL;
                track.setLayoutParams(trackParams);
                segment.addView(track);
                View fill = new View(segment.getContext());
                fill.setBackgroundColor(Color.WHITE);
                FrameLayout.LayoutParams fillParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (int) ResUtil.dp2px(2));
                fillParams.gravity = android.view.Gravity.CENTER_VERTICAL;
                fill.setLayoutParams(fillParams);
                fill.setPivotX(0f);
                fill.setScaleX(i < selected ? 1f : 0f);
                segment.addView(fill);
                final int index = i;
                segment.setOnClickListener(view -> {
                    if (mHeroPager != null) mHeroPager.setCurrentItem(index, true);
                });
                indicator.addView(segment);
                if (i == selected) currentFill = fill;
            }
            if (currentFill != null && mHero.size() > 1) {
                final View target = currentFill;
                mHeroFill = ValueAnimator.ofFloat(0f, 1f);
                mHeroFill.setDuration(HERO_INTERVAL);
                mHeroFill.setInterpolator(new LinearInterpolator());
                mHeroFill.addUpdateListener(animation -> target.setScaleX((float) animation.getAnimatedValue()));
                mHeroFill.start();
            }
        }

        private class HeroHolder extends RecyclerView.ViewHolder {

            final Home2HeroBinding binding;

            HeroHolder(Home2HeroBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
                binding.pager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
                    @Override
                    public void onPageSelected(int position) {
                        buildIndicator(binding, position);
                    }
                });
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

    private class HeroPagerAdapter extends PagerAdapter {

        @Override
        public int getCount() {
            return mHero.size();
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
            return view == object;
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            Home2HeroPageBinding binding = Home2HeroPageBinding.inflate(LayoutInflater.from(container.getContext()), container, false);
            Vod item = mHero.get(position);
            // Plain Glide (no bitmap-level center crop): HeroImageView's
            // matrix applies the design's top-weighted crop itself.
            Glide.with(binding.image).load(ImgUtil.getUrl(item.getPic())).into(binding.image);
            binding.title.setText(item.getName());
            String type = item.getTypeName();
            binding.eyebrow.setText(TextUtils.isEmpty(type) ? "今日推荐" : type + " · 今日推荐");
            String remarks = item.getRemarks();
            binding.pill.setText(remarks);
            binding.pill.setVisibility(TextUtils.isEmpty(remarks) ? View.GONE : View.VISIBLE);
            String meta = joinMeta(item.getYear(), item.getArea());
            binding.meta.setText(meta);
            binding.meta.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
            binding.play.setOnClickListener(view -> onVodClick(item));
            binding.getRoot().setOnClickListener(view -> onVodClick(item));
            // Ken Burns: slow zoom for the visible page's lifetime.
            binding.image.setScaleX(1f);
            binding.image.setScaleY(1f);
            binding.image.animate().scaleX(1.09f).scaleY(1.09f).setDuration(6500).start();
            container.addView(binding.getRoot());
            return binding.getRoot();
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
            View root = (View) object;
            View image = root.findViewById(R.id.image);
            if (image != null) image.animate().cancel();
            container.removeView(root);
        }
    }

    private static String joinMeta(String first, String second) {
        boolean a = !TextUtils.isEmpty(first), b = !TextUtils.isEmpty(second);
        if (a && b) return first + " · " + second;
        if (a) return first;
        if (b) return second;
        return "";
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
        mHeroPager = null;
    }
}
