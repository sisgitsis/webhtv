package com.fongmi.android.tv.live.platforms.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.LpActivityRoomsBinding;
import com.fongmi.android.tv.live.platforms.LpArea;
import com.fongmi.android.tv.live.platforms.LpCategory;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.LpSite;
import com.fongmi.android.tv.live.platforms.LpSites;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Task;

import java.util.ArrayList;
import java.util.List;

/**
 * Room list for one platform: category chips (with a leading 推荐 pseudo
 * category), paged room grid, pull-to-refresh, load-more and in-platform
 * room search.
 */
public class LpRoomsActivity extends BaseActivity {

    private static final int PAGE_SIZE = 20;

    private LpActivityRoomsBinding mBinding;
    private LpSite mSite;
    private LpRoomAdapter mRoomAdapter;
    private LpChipAdapter mChipAdapter;
    private final List<LpArea> mAreas = new ArrayList<>();
    private LpArea mCurrentArea;
    private String mKeyword = "";
    private int mPage = 1;
    private boolean mLoading;
    private boolean mHasMore = true;

    public static void start(Activity activity, String siteId) {
        Intent intent = new Intent(activity, LpRoomsActivity.class);
        intent.putExtra("siteId", siteId);
        activity.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = LpActivityRoomsBinding.inflate(getLayoutInflater());
    }

    @Override
    public void setSupportActionBar(@Nullable Toolbar toolbar) {
        super.setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setSupportActionBar(mBinding.toolbar);
        mSite = LpSites.get(getIntent().getStringExtra("siteId"));
        if (mSite == null) {
            finish();
            return;
        }
        if (getSupportActionBar() != null) getSupportActionBar().setTitle(mSite.name());
        mBinding.searchView.setQueryHint(ResUtil.getString(R.string.lp_search_hint));
        mBinding.searchView.setIconifiedByDefault(false);

        mChipAdapter = new LpChipAdapter((position, area) -> {
            mChipAdapter.setSelected(position);
            mCurrentArea = area;
            mKeyword = "";
            mBinding.searchView.setQuery("", false);
            reload();
        });
        mBinding.chips.setAdapter(mChipAdapter);

        mRoomAdapter = new LpRoomAdapter(room -> LpPlayerActivity.start(this, mSite.id(), room));
        GridLayoutManager layoutManager = new GridLayoutManager(this, 2);
        mBinding.recycler.setLayoutManager(layoutManager);
        mBinding.recycler.setAdapter(mRoomAdapter);
        mBinding.recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0 || mLoading || !mHasMore) return;
                int total = layoutManager.getItemCount();
                int last = layoutManager.findLastVisibleItemPosition();
                if (total > 0 && last >= total - 4) loadPage(mPage + 1, false);
            }
        });
        mBinding.swipeRefresh.setOnRefreshListener(this::reload);
        mBinding.progressLayout.setEmptyContent(R.string.lp_no_rooms, 0, 0, null);

        // The 推荐 pseudo category is always the first chip.
        LpArea recommend = new LpArea();
        recommend.areaId = "";
        recommend.areaName = ResUtil.getString(R.string.lp_recommend);
        recommend.platform = mSite.id();
        mAreas.add(recommend);
        mCurrentArea = recommend;
        mChipAdapter.setItems(mAreas);
        loadCategories();
        reload();
    }

    @Override
    protected void initEvent() {
        mBinding.searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                mKeyword = query == null ? "" : query.trim();
                reload();
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                if (newText == null || newText.isEmpty()) {
                    if (!mKeyword.isEmpty()) {
                        mKeyword = "";
                        reload();
                    }
                }
                return false;
            }
        });
    }

    private void loadCategories() {
        Task.executor().execute(() -> {
            try {
                List<LpCategory> categories = mSite.getCategories();
                List<LpArea> flat = new ArrayList<>();
                if (categories != null) {
                    for (LpCategory category : categories) {
                        if (category.children != null) flat.addAll(category.children);
                    }
                }
                App.post(() -> {
                    if (isFinishing()) return;
                    mAreas.clear();
                    LpArea recommend = new LpArea();
                    recommend.areaId = "";
                    recommend.areaName = ResUtil.getString(R.string.lp_recommend);
                    recommend.platform = mSite.id();
                    mAreas.add(recommend);
                    mAreas.addAll(flat);
                    mChipAdapter.setItems(mAreas);
                });
            } catch (Exception ignored) {
                // Categories are best-effort; 推荐 keeps working without them.
            }
        });
    }

    private void reload() {
        mPage = 1;
        mHasMore = true;
        loadPage(1, true);
    }

    private void loadPage(int page, boolean firstPage) {
        if (mLoading) return;
        mLoading = true;
        if (firstPage && mRoomAdapter.size() == 0) mBinding.progressLayout.showProgress();
        final String keyword = mKeyword;
        final LpArea area = mCurrentArea;
        Task.executor().execute(() -> {
            try {
                List<LpRoom> rooms;
                if (!keyword.isEmpty()) {
                    rooms = mSite.searchRooms(keyword, page, PAGE_SIZE);
                } else if (area == null || area.areaId == null || area.areaId.isEmpty()) {
                    rooms = mSite.getRecommendRooms(page, PAGE_SIZE);
                } else {
                    rooms = mSite.getCategoryRooms(area, page, PAGE_SIZE);
                }
                final List<LpRoom> result = rooms == null ? new ArrayList<>() : rooms;
                App.post(() -> {
                    if (isFinishing()) return;
                    mLoading = false;
                    mBinding.swipeRefresh.setRefreshing(false);
                    mPage = page;
                    mHasMore = result.size() >= PAGE_SIZE;
                    if (firstPage) mRoomAdapter.setItems(result);
                    else mRoomAdapter.addItems(result);
                    if (mRoomAdapter.size() == 0) mBinding.progressLayout.showEmpty();
                    else mBinding.progressLayout.showContent();
                });
            } catch (Exception e) {
                App.post(() -> {
                    if (isFinishing()) return;
                    mLoading = false;
                    mBinding.swipeRefresh.setRefreshing(false);
                    if (mRoomAdapter.size() == 0) {
                        String message = e.getMessage();
                        mBinding.progressLayout.showError(R.string.lp_load_failed,
                                message == null || message.isEmpty() ? ResUtil.getString(R.string.lp_load_failed) : message,
                                R.string.lp_retry, view -> reload());
                    }
                });
            }
        });
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) onBackInvoked();
        return super.onOptionsItemSelected(item);
    }
}
