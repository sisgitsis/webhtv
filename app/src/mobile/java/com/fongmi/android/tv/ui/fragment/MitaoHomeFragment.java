package com.fongmi.android.tv.ui.fragment;

import android.graphics.Color;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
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
import com.github.catvod.utils.Prefers;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.HashMap;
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
 * the remembered VOD home (Prefers "mitao_vod_home", maintained by
 * DramaFragment) wins, then the first VOD site. While this tab is hidden,
 * RefreshEvent.home is only recorded as stale — DramaFragment owns the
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
    private boolean mConfigSeen;
    private boolean mStale;
    private ViewPager mHeroPager;

    private List<Site> mPickerSites = new ArrayList<>();
    private boolean mEditMode;
    private AlertDialog mPickerDialog;

    public static MitaoHomeFragment newInstance() {
        return new MitaoHomeFragment();
    }

    private static class Row {
        final Class type;
        List<Vod> items = new ArrayList<>();

        Row(Class type) {
            this.type = type;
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
        mAdapter.notifyDataSetChanged();
        showProgress();
        mHomeModel.homeContent();
    }

    private void onHomeResult(Result result) {
        if (mBinding == null || result == null || mSite == null) return;
        // Hero: prefer items that actually have a poster.
        List<Vod> hero = new ArrayList<>();
        for (Vod item : result.getList()) {
            if (hero.size() >= MAX_HERO) break;
            if (!TextUtils.isEmpty(item.getPic())) hero.add(item);
        }
        if (hero.isEmpty()) hero.addAll(result.getList().subList(0, Math.min(MAX_HERO, result.getList().size())));
        mHero = hero;
        // Rows: one per category; the "home" pseudo-category only duplicates
        // the hero, so it is skipped unless it is the only type there is.
        List<Class> types = new ArrayList<>();
        for (Class type : result.getTypes()) if (!type.isHome()) types.add(type);
        if (types.isEmpty()) types.addAll(result.getTypes());
        mRows.clear();
        for (Class type : types) {
            if (mRows.size() >= MAX_ROWS) break;
            Row row = new Row(type);
            mRows.add(row);
            requestRow(row);
        }
        mAdapter.notifyDataSetChanged();
        hideProgress();
        startHero();
    }

    private void requestRow(Row row) {
        String siteKey = mSite.getKey();
        int gen = mRowGen;
        SiteViewModel model = new ViewModelProvider(this).get("home2_" + siteKey + "_" + row.type.getTypeId(), SiteViewModel.class);
        model.getResult().observe(getViewLifecycleOwner(), result -> {
            if (mBinding == null || result == null) return;
            if (gen != mRowGen || !siteKey.equals(mLoadedKey)) return;
            List<Vod> items = result.getList();
            row.items = items.size() > MAX_ROW_ITEMS ? new ArrayList<>(items.subList(0, MAX_ROW_ITEMS)) : new ArrayList<>(items);
            int index = mRows.indexOf(row);
            if (index >= 0) mAdapter.notifyItemChanged(index + heroOffset());
            hideProgress();
        });
        model.categoryContent(siteKey, row.type.getTypeId(), "1", true, extendOf(row.type));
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
        FolderActivity.start(requireActivity(), mSite.getKey(), result);
    }

    // ------------------------------------------------------------ site picker

    private void showSitePicker() {
        mPickerSites = new ArrayList<>(SiteClassifier.filter(VodConfig.get().getSites(), SiteClassifier.Kind.VOD));
        if (mPickerSites.isEmpty()) return;
        mEditMode = false;
        ArrayAdapter<Site> adapter = new ArrayAdapter<Site>(requireContext(), android.R.layout.simple_list_item_1, mPickerSites) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                Site site = getItem(position);
                String text = site.getDisplayName() + " · " + kindLabel(SiteClassifier.classify(site));
                if (mSite != null && site.getKey().equals(mSite.getKey())) text += " ✓";
                view.setText(text);
                return view;
            }
        };
        ListView listView = new ListView(requireContext());
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            Site picked = mPickerSites.get(position);
            if (mEditMode) showKindChooser(picked, adapter);
            else {
                pickSite(picked);
                if (mPickerDialog != null) mPickerDialog.dismiss();
            }
        });
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            showKindChooser(mPickerSites.get(position), adapter);
            return true;
        });
        mPickerDialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.home2_switch_title)
                .setView(listView)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.home2_edit, null)
                .create();
        mPickerDialog.setOnShowListener(dialog -> {
            Button edit = mPickerDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            edit.setOnClickListener(view -> {
                mEditMode = !mEditMode;
                edit.setText(mEditMode ? R.string.home2_done : R.string.home2_edit);
            });
        });
        mPickerDialog.show();
    }

    private void showKindChooser(Site site, ArrayAdapter<Site> adapter) {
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
                    mPickerSites.addAll(SiteClassifier.filter(VodConfig.get().getSites(), SiteClassifier.Kind.VOD));
                    adapter.notifyDataSetChanged();
                    if (kind != SiteClassifier.Kind.VOD && mSite != null && site.getKey().equals(mSite.getKey()) && !mPickerSites.isEmpty()) {
                        pickSite(mPickerSites.get(0));
                    }
                })
                .show();
    }

    private void pickSite(Site site) {
        // Keep DramaFragment's restore memory in sync with the user's pick.
        Prefers.put(KEY_VOD_HOME, site.getKey());
        VodConfig.get().setHome(site);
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

    // -------------------------------------------------------------- visibility

    private void showProgress() {
        mBinding.progress.setVisibility(View.VISIBLE);
        mBinding.empty.setVisibility(View.GONE);
        mBinding.rows.setVisibility(View.VISIBLE);
    }

    private void hideProgress() {
        if (mBinding != null) mBinding.progress.setVisibility(View.GONE);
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
            if (viewType == TYPE_HERO) return new HeroHolder(Home2HeroBinding.inflate(inflater, parent, false));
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
            binding.pager.setAdapter(new HeroPagerAdapter());
            binding.pager.setCurrentItem(0, false);
            buildIndicator(binding, 0);
            mHeroPager = binding.pager;
        }

        private void bindRow(RowHolder holder, Row row) {
            holder.binding.name.setText(row.type.getTypeName());
            holder.binding.more.setText(getString(R.string.menu_more) + " ›");
            holder.binding.more.setOnClickListener(view -> openCategory(row.type));
            holder.adapter.setItems(row.items);
        }

        private void buildIndicator(Home2HeroBinding binding, int selected) {
            LinearLayout indicator = binding.indicator;
            indicator.removeAllViews();
            for (int i = 0; i < mHero.size(); i++) {
                View segment = new View(indicator.getContext());
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, (int) ResUtil.dp2px(2), 1f);
                if (i > 0) params.setMarginStart((int) ResUtil.dp2px(3));
                segment.setLayoutParams(params);
                segment.setBackgroundColor(i == selected ? Color.WHITE : 0x59FFFFFF);
                indicator.addView(segment);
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
            ImgUtil.load(item.getName(), item.getPic(), binding.image);
            binding.title.setText(item.getName());
            binding.remark.setText(item.getRemarks());
            binding.remark.setVisibility(TextUtils.isEmpty(item.getRemarks()) ? View.GONE : View.VISIBLE);
            binding.getRoot().setOnClickListener(view -> onVodClick(item));
            container.addView(binding.getRoot());
            return binding.getRoot();
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
            container.removeView((View) object);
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
        mHeroPager = null;
    }
}
