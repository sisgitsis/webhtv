package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import androidx.core.content.ContextCompat;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.databinding.ActivityMitaoHistoryBinding;
import com.fongmi.android.tv.databinding.ItemMitaoHistoryBinding;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ImgUtil;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MiTao 观看历史 (design §5): chips 全部/影视/短剧 over 影视 / 短剧 sections
 * of resume rows (poster, 看到第N集， progress, relative time). The design
 * defines no delete/clear affordance, so none is offered here; rows resume
 * through the same HistoryResumeCoordinator the upstream page uses.
 */
public class MitaoHistoryActivity extends BaseActivity {

    private static final Pattern EPISODE = Pattern.compile("第\\s*(\\d+)\\s*集");

    private ActivityMitaoHistoryBinding mBinding;
    private int mFilter; // 0 all, 1 vod, 2 drama
    private List<History> mVodItems = new ArrayList<>();
    private List<History> mDramaItems = new ArrayList<>();

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, MitaoHistoryActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityMitaoHistoryBinding.inflate(getLayoutInflater());
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.header.pageTitle.setText(R.string.mitao_history_title);
        mBinding.header.backBtn.setOnClickListener(view -> finish());
        mBinding.chipAll.setOnClickListener(view -> setFilter(0));
        mBinding.chipVod.setOnClickListener(view -> setFilter(1));
        mBinding.chipDrama.setOnClickListener(view -> setFilter(2));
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
        TextView[] chips = {mBinding.chipAll, mBinding.chipVod, mBinding.chipDrama};
        for (int i = 0; i < chips.length; i++) {
            boolean selected = i == mFilter;
            chips[i].setBackgroundResource(selected ? R.drawable.shape_mitao_follow_pill : R.drawable.shape_mitao_chip_off);
            chips[i].setTextColor(selected ? 0xFFFFFFFF : ContextCompat.getColor(this, R.color.mitao_text));
        }
    }

    private void load() {
        mVodItems = new ArrayList<>();
        mDramaItems = new ArrayList<>();
        for (History item : History.getForDisplay()) {
            SiteClassifier.Kind kind = SiteClassifier.classify(VodConfig.get().getSite(item.getSiteKey()));
            (kind == SiteClassifier.Kind.DRAMA ? mDramaItems : mVodItems).add(item);
        }
        styleChips();
        buildSections();
    }

    private void buildSections() {
        mBinding.sections.removeAllViews();
        if ((mFilter == 0 || mFilter == 1) && !mVodItems.isEmpty()) addSection(R.string.mitao_lib_vod, mVodItems);
        if ((mFilter == 0 || mFilter == 2) && !mDramaItems.isEmpty()) addSection(R.string.mitao_lib_drama, mDramaItems);
    }

    private void addSection(int titleRes, List<History> items) {
        MaterialTextView label = new MaterialTextView(this);
        label.setText(titleRes);
        label.setTextColor(ContextCompat.getColor(this, R.color.mitao_text2));
        label.setTextSize(12);
        label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayoutCompat.LayoutParams labelParams = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(18);
        labelParams.bottomMargin = dp(8);
        label.setLayoutParams(labelParams);
        mBinding.sections.addView(label);

        LinearLayoutCompat card = new LinearLayoutCompat(this);
        card.setOrientation(LinearLayoutCompat.VERTICAL);
        card.setBackgroundResource(R.drawable.shape_mitao_card);
        card.setPadding(dp(14), dp(4), dp(14), dp(4));
        mBinding.sections.addView(card);

        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                View divider = new View(this);
                divider.setBackgroundColor(0x1AFFFFFF);
                LinearLayoutCompat.LayoutParams dividerParams = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dividerParams.setMarginStart(dp(56));
                divider.setLayoutParams(dividerParams);
                card.addView(divider);
            }
            card.addView(buildRow(items.get(i)));
        }
    }

    private View buildRow(History item) {
        ItemMitaoHistoryBinding row = ItemMitaoHistoryBinding.inflate(LayoutInflater.from(this), mBinding.sections, false);
        ImgUtil.load(item.getVodName(), item.getVodPic(), row.rowPoster);
        row.rowTitle.setText(item.getVodName());
        String remarks = item.getVodRemarks();
        Matcher matcher = remarks == null ? null : EPISODE.matcher(remarks);
        if (matcher != null && matcher.find()) {
            row.rowSub.setText(getString(R.string.mitao_history_seen_ep, Integer.parseInt(matcher.group(1))));
        } else if (!TextUtils.isEmpty(remarks)) {
            row.rowSub.setText(remarks);
        } else {
            row.rowSub.setVisibility(View.GONE);
        }
        if (item.getDuration() > 0) {
            row.rowProgress.setProgress((int) (item.getPosition() * 1000 / item.getDuration()));
        } else {
            row.rowProgress.setVisibility(View.GONE);
        }
        row.rowTime.setText(relativeTime(item.getCreateTime()));
        row.getRoot().setOnClickListener(view -> HistoryResumeCoordinator.open(this, item));
        return row.getRoot();
    }

    private String relativeTime(long time) {
        long diff = System.currentTimeMillis() - time;
        if (diff < 60_000) return getString(R.string.mitao_time_just_now);
        if (diff < 3_600_000) return getString(R.string.mitao_time_minutes_ago, (int) (diff / 60_000));
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(time);
        Calendar now = Calendar.getInstance();
        String hm = String.format(Locale.getDefault(), "%02d:%02d", then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE));
        if (then.get(Calendar.YEAR) == now.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) {
            return getString(R.string.mitao_time_hours_ago, (int) (diff / 3_600_000));
        }
        Calendar yesterday = (Calendar) now.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (then.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR)) {
            return getString(R.string.mitao_time_yesterday, hm);
        }
        int days = (int) (diff / 86_400_000);
        if (days < 7) return getString(R.string.mitao_time_days_ago, days);
        if (days < 14) return getString(R.string.mitao_time_last_week);
        return String.format(Locale.getDefault(), "%02d-%02d", then.get(Calendar.MONTH) + 1, then.get(Calendar.DAY_OF_MONTH));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
