package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.databinding.ActivityMitaoKeepBinding;
import com.fongmi.android.tv.databinding.ItemMitaoPosterBinding;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MiTao 我的收藏 (design §4): filter chips 全部/影视/短剧/直播 over three
 * sections — 影视收藏 / 短剧收藏 poster grids (Keep type 0, split by
 * SiteClassifier on the keep's site) and 直播频道收藏 tiles (Keep type 1,
 * the same store the live page favourites group reads).
 */
public class MitaoKeepActivity extends BaseActivity {

    private ActivityMitaoKeepBinding mBinding;
    private int mFilter; // 0 all, 1 vod, 2 drama, 3 live
    private List<Keep> mVodKeeps = new ArrayList<>();
    private List<Keep> mDramaKeeps = new ArrayList<>();
    private List<Keep> mLiveKeeps = new ArrayList<>();
    private final Map<String, Channel> mChannels = new HashMap<>();

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, MitaoKeepActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityMitaoKeepBinding.inflate(getLayoutInflater());
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.header.pageTitle.setText(R.string.mitao_my_keep);
        mBinding.header.backBtn.setOnClickListener(view -> finish());
        mBinding.chipAll.setOnClickListener(view -> setFilter(0));
        mBinding.chipVod.setOnClickListener(view -> setFilter(1));
        mBinding.chipDrama.setOnClickListener(view -> setFilter(2));
        mBinding.chipLive.setOnClickListener(view -> setFilter(3));
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void setFilter(int filter) {
        if (mFilter == filter) return;
        mFilter = filter;
        styleChips();
        buildSections();
    }

    private void styleChips() {
        TextView[] chips = {mBinding.chipAll, mBinding.chipVod, mBinding.chipDrama, mBinding.chipLive};
        for (int i = 0; i < chips.length; i++) {
            boolean selected = i == mFilter;
            chips[i].setBackgroundResource(selected ? R.drawable.shape_mitao_follow_pill : R.drawable.shape_mitao_chip_off);
            chips[i].setTextColor(selected ? 0xFFFFFFFF : ContextCompat.getColor(this, R.color.mitao_text));
        }
    }

    private void load() {
        mVodKeeps = new ArrayList<>();
        mDramaKeeps = new ArrayList<>();
        for (Keep keep : Keep.getVod()) {
            SiteClassifier.Kind kind = SiteClassifier.classify(VodConfig.get().getSite(keep.getSiteKey()));
            (kind == SiteClassifier.Kind.DRAMA ? mDramaKeeps : mVodKeeps).add(keep);
        }
        mLiveKeeps = Keep.getLive();
        mChannels.clear();
        for (Live live : LiveConfig.get().getLives()) {
            for (Group group : live.getGroups()) {
                for (Channel channel : group.getChannel()) {
                    mChannels.putIfAbsent(channel.getName(), channel);
                }
            }
        }
        styleChips();
        buildSections();
    }

    private void buildSections() {
        mBinding.sections.removeAllViews();
        if (mFilter == 0 || mFilter == 1) addPosterSection(R.string.mitao_keep_vod_section, mVodKeeps);
        if (mFilter == 0 || mFilter == 2) addPosterSection(R.string.mitao_keep_drama_section, mDramaKeeps);
        if (mFilter == 0 || mFilter == 3) addLiveSection();
    }

    private TextView sectionLabel(int textRes) {
        MaterialTextView label = new MaterialTextView(this);
        label.setText(textRes);
        label.setTextColor(ContextCompat.getColor(this, R.color.mitao_text2));
        label.setTextSize(12);
        label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
        androidx.appcompat.widget.LinearLayoutCompat.LayoutParams params =
                new androidx.appcompat.widget.LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = (int) (18 * getResources().getDisplayMetrics().density);
        params.bottomMargin = (int) (4 * getResources().getDisplayMetrics().density);
        params.setMarginStart((int) (6 * getResources().getDisplayMetrics().density));
        label.setLayoutParams(params);
        return label;
    }

    private void addPosterSection(int titleRes, List<Keep> keeps) {
        mBinding.sections.addView(sectionLabel(titleRes));
        RecyclerView recycler = new RecyclerView(this);
        recycler.setLayoutManager(new GridLayoutManager(this, 3));
        recycler.setNestedScrollingEnabled(false);
        recycler.setOverScrollMode(View.OVER_SCROLL_NEVER);
        recycler.setAdapter(new PosterAdapter(keeps));
        mBinding.sections.addView(recycler);
    }

    private void addLiveSection() {
        mBinding.sections.addView(sectionLabel(R.string.mitao_keep_live_section));
        if (mLiveKeeps.isEmpty()) {
            MaterialTextView empty = new MaterialTextView(this);
            empty.setText(R.string.mitao_keep_live_empty);
            empty.setTextColor(ContextCompat.getColor(this, R.color.mitao_text2));
            empty.setTextSize(12.5f);
            androidx.appcompat.widget.LinearLayoutCompat.LayoutParams params =
                    new androidx.appcompat.widget.LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.topMargin = (int) (6 * getResources().getDisplayMetrics().density);
            params.setMarginStart((int) (6 * getResources().getDisplayMetrics().density));
            empty.setLayoutParams(params);
            mBinding.sections.addView(empty);
            return;
        }
        RecyclerView recycler = new RecyclerView(this);
        recycler.setLayoutManager(new GridLayoutManager(this, 2));
        recycler.setNestedScrollingEnabled(false);
        recycler.setOverScrollMode(View.OVER_SCROLL_NEVER);
        recycler.setAdapter(new LiveTileAdapter(mLiveKeeps));
        mBinding.sections.addView(recycler);
    }

    private void onKeepClick(Keep item) {
        Config config = Config.find(item.getCid());
        if (config == null) SearchActivity.start(this, item.getVodName());
        else if (item.getCid() != VodConfig.getCid()) loadConfig(config, item);
        else VideoActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    private void loadConfig(Config config, Keep item) {
        VodConfig.load(config, new Callback() {
            @Override
            public void success() {
                VideoActivity.start(MitaoKeepActivity.this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
            }
        });
    }

    private void onLiveClick(String name) {
        Channel channel = mChannels.get(name);
        if (channel != null && channel.getGroup() != null) LiveConfig.get().setKeep(channel);
        LiveActivity.start(this);
    }

    private class PosterAdapter extends RecyclerView.Adapter<PosterAdapter.Holder> {

        private final List<Keep> items;

        PosterAdapter(List<Keep> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemMitaoPosterBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Keep item = items.get(position);
            holder.binding.posterName.setText(item.getVodName());
            ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.posterImage);
            holder.binding.getRoot().setOnClickListener(view -> onKeepClick(item));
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

    private class LiveTileAdapter extends RecyclerView.Adapter<LiveTileAdapter.Holder> {

        private final List<Keep> items;

        LiveTileAdapter(List<Keep> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mitao_keep_channel, parent, false);
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            String name = items.get(position).getKey();
            holder.name.setText(name);
            Channel channel = mChannels.get(name);
            if (channel != null && !TextUtils.isEmpty(channel.getLogo())) {
                holder.logo.setVisibility(View.VISIBLE);
                channel.loadLogo(holder.logo);
            } else {
                holder.logo.setVisibility(View.GONE);
            }
            holder.itemView.setOnClickListener(view -> onLiveClick(name));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView name;
            final android.widget.ImageView logo;

            Holder(View view) {
                super(view);
                name = view.findViewById(R.id.tileName);
                logo = view.findViewById(R.id.tileLogo);
            }
        }
    }
}
