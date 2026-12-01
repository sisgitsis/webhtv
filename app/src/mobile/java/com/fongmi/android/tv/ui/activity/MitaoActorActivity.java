package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityMitaoActorBinding;
import com.fongmi.android.tv.databinding.ItemMitaoPosterBinding;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ImgUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * MiTao 演员 (design §3): initial avatar, name, the fixed meta line and
 * bio template, then a 参演作品 grid filled by searching the detail
 * page's own site for the actor's name (the mock's cards are decorative;
 * here they open the real player).
 */
public class MitaoActorActivity extends BaseActivity {

    private static final int[] AVATAR_COLORS = {0xFF5B4B8A, 0xFF2F5D50, 0xFF7A3B2E, 0xFF33526B, 0xFF6B3352, 0xFF4A6741};

    private ActivityMitaoActorBinding mBinding;
    private SiteViewModel mViewModel;

    public static void start(Activity activity, String name, String siteKey) {
        Intent intent = new Intent(activity, MitaoActorActivity.class);
        intent.putExtra("name", name);
        intent.putExtra("key", siteKey);
        activity.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityMitaoActorBinding.inflate(getLayoutInflater());
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        String name = getIntent().getStringExtra("name");
        if (name == null) name = "";
        mBinding.header.pageTitle.setText(R.string.mitao_actor_title);
        mBinding.header.backBtn.setOnClickListener(view -> finish());
        mBinding.actorName.setText(name);
        mBinding.avatarInitial.setText(name.isEmpty() ? "" : name.substring(0, 1));
        mBinding.avatarBg.setBackgroundTintList(ColorStateList.valueOf(AVATAR_COLORS[Math.abs(name.hashCode()) % AVATAR_COLORS.length]));
        mBinding.actorBio.setText(getString(R.string.mitao_actor_bio, name));
        mBinding.worksGrid.setLayoutManager(new GridLayoutManager(this, 3));
        loadWorks(name);
    }

    private void loadWorks(String name) {
        String key = getIntent().getStringExtra("key");
        Site site = key == null ? new Site() : VodConfig.get().getSite(key);
        if (TextUtils.isEmpty(name) || site.isEmpty()) {
            mBinding.worksLabel.setVisibility(android.view.View.GONE);
            mBinding.worksGrid.setVisibility(android.view.View.GONE);
            return;
        }
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(this, result -> {
            if (result == null || result.getList() == null) return;
            List<Vod> works = new ArrayList<>(result.getList());
            if (works.size() > 6) works = works.subList(0, 6);
            if (works.isEmpty()) {
                mBinding.worksLabel.setVisibility(android.view.View.GONE);
                mBinding.worksGrid.setVisibility(android.view.View.GONE);
                return;
            }
            mBinding.worksGrid.setAdapter(new WorksAdapter(site.getKey(), works));
        });
        mViewModel.searchContent(site, name, false, "1");
    }

    private class WorksAdapter extends RecyclerView.Adapter<WorksAdapter.Holder> {

        private final String siteKey;
        private final List<Vod> items;

        WorksAdapter(String siteKey, List<Vod> items) {
            this.siteKey = siteKey;
            this.items = items;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemMitaoPosterBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Vod item = items.get(position);
            holder.binding.posterName.setText(item.getName());
            ImgUtil.load(item.getName(), item.getPic(), holder.binding.posterImage);
            holder.binding.getRoot().setOnClickListener(view ->
                    VideoActivity.start(MitaoActorActivity.this, siteKey, item.getId(), item.getName(), item.getPic()));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final ItemMitaoPosterBinding binding;

            Holder(ItemMitaoPosterBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
