package com.fongmi.android.tv.live.platforms.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.LpActivityPlatformsBinding;
import com.fongmi.android.tv.live.platforms.LpSites;
import com.fongmi.android.tv.ui.base.BaseActivity;

/**
 * 直播平台 grid: the entry page of the pure_live platform module (batch 1).
 */
public class LpPlatformsActivity extends BaseActivity {

    private LpActivityPlatformsBinding mBinding;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, LpPlatformsActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = LpActivityPlatformsBinding.inflate(getLayoutInflater());
    }

    @Override
    public void setSupportActionBar(@Nullable Toolbar toolbar) {
        super.setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setSupportActionBar(mBinding.toolbar);
        mBinding.recycler.setLayoutManager(new GridLayoutManager(this, 2));
        mBinding.recycler.setAdapter(new LpPlatformAdapter(LpSites.all(), site -> LpRoomsActivity.start(this, site.id())));
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) onBackInvoked();
        return super.onOptionsItemSelected(item);
    }
}
