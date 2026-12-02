package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.DialogMitaoAddBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.mitao.SiteClassifier;
import com.fongmi.android.tv.ui.activity.ScanActivity;
import com.fongmi.android.tv.utils.Notify;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.HashSet;
import java.util.Set;

/**
 * MiTao add-subscription sheet from the approved design: address, optional
 * name, category (auto-detect by default; a manual choice wins and is
 * applied to every source of the subscription once it loads), QR scan,
 * and the collapsible recommended list whose rows one-tap-add and then
 * disappear. The sheet always has a way out (x, cancel, outside tap);
 * confirming with an empty address warns and stays open.
 */
public class MitaoAddDialog extends DialogFragment {

    private static final String[][] RECOMMENDED = {
            {"Clun自用", "https://clun.top/box.json"},
            {"张佬", "https://clun.top/aa.json"},
            {"PG接口", "https://clun.top/jsm.json"},
            {"18+接口", "https://clun.top/fun.json"},
            {"王二小", "https://9280.kstore.vip/newwex.json"},
            {"菜妮丝", "https://tv.xn--yhqu5zs87a.top"},
            {"小虎斑", "http://hb.小虎斑.site:25252/仅供测试"},
            {"枫斗", "http://枫斗.top/tv"},
            {"饭太硬接口", "http://www.饭太硬.cc/tv"},
            {"直播源一", "http://gg.7749.org/z/0/%E7%99%BD%E5%AB%96%E5%9B%A5%E5%86%9B%E5%9B%A2.txt"},
            {"直播源二", "https://live.zbds.top/tv/iptv4.txt"},
    };

    private static String pendingUrl;
    private static SiteClassifier.Kind pendingKind;

    private DialogMitaoAddBinding mBinding;
    private SiteClassifier.Kind mKind;
    private boolean mRecOpen = false;

    public static void show(Fragment fragment) {
        new MitaoAddDialog().show(fragment.getChildFragmentManager(), "mitao_add");
    }

    /**
     * Applies the manual category chosen in the sheet to the subscription
     * that just finished loading. Called from the My page's load callback.
     */
    public static void applyPendingKind() {
        if (pendingKind == null || pendingUrl == null) return;
        if (!pendingUrl.equals(VodConfig.getUrl())) return;
        for (Site site : VodConfig.get().getSites()) {
            if (!SiteClassifier.isSeparator(site)) SiteClassifier.setKind(site, pendingKind);
        }
        pendingUrl = null;
        pendingKind = null;
    }

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null && mBinding != null) {
            String address = result.getData().getStringExtra("address");
            if (!TextUtils.isEmpty(address)) mBinding.inputUrl.setText(address.trim());
        }
    });

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        return new BottomSheetDialog(requireContext());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        mBinding = DialogMitaoAddBinding.inflate(inflater, container, false);
        return mBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mBinding.closeBtn.setOnClickListener(v -> dismiss());
        mBinding.cancelBtn.setOnClickListener(v -> dismiss());
        mBinding.confirmBtn.setOnClickListener(v -> onConfirm());
        mBinding.scanBtn.setOnClickListener(v -> launcher.launch(new Intent(requireContext(), ScanActivity.class)));
        mBinding.chipAuto.setOnClickListener(v -> selectKind(null));
        mBinding.chipVod.setOnClickListener(v -> selectKind(SiteClassifier.Kind.VOD));
        mBinding.chipDrama.setOnClickListener(v -> selectKind(SiteClassifier.Kind.DRAMA));
        mBinding.chipLive.setOnClickListener(v -> selectKind(SiteClassifier.Kind.LIVE));
        mBinding.recToggle.setOnClickListener(v -> toggleRecommended());
        mBinding.moreRec.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://jiekou.999772.xyz"))));
        buildRecommended();
    }

    private ConfigListener listener() {
        Fragment parent = getParentFragment();
        return parent instanceof ConfigListener ? (ConfigListener) parent : null;
    }

    private void selectKind(SiteClassifier.Kind kind) {
        mKind = kind;
        paintChip(mBinding.chipAuto, kind == null);
        paintChip(mBinding.chipVod, kind == SiteClassifier.Kind.VOD);
        paintChip(mBinding.chipDrama, kind == SiteClassifier.Kind.DRAMA);
        paintChip(mBinding.chipLive, kind == SiteClassifier.Kind.LIVE);
    }

    private void paintChip(TextView chip, boolean selected) {
        chip.setBackgroundResource(selected ? R.drawable.shape_mitao_follow_pill : R.drawable.shape_mitao_chip_off);
        chip.setTextColor(selected ? 0xFFFFFFFF : ContextCompat.getColor(requireContext(), R.color.mitao_text));
    }

    private void onConfirm() {
        String url = mBinding.inputUrl.getText().toString().trim();
        if (TextUtils.isEmpty(url)) {
            Notify.show(R.string.mitao_add_empty);
            return;
        }
        String name = mBinding.inputName.getText().toString().trim();
        addConfig(url, TextUtils.isEmpty(name) ? url : name, mKind);
        dismiss();
    }

    private void addConfig(String url, String name, SiteClassifier.Kind kind) {
        Config config = Config.create(0).url(url).name(name).insert().update();
        if (kind != null) {
            pendingUrl = url;
            pendingKind = kind;
        }
        Notify.show(getString(R.string.mitao_add_added, name));
        ConfigListener listener = listener();
        if (listener != null) listener.setConfig(config);
    }

    private void toggleRecommended() {
        mRecOpen = !mRecOpen;
        mBinding.recContainer.setVisibility(mRecOpen ? View.VISIBLE : View.GONE);
        mBinding.recArrow.setText(mRecOpen ? "▾" : "▸");
    }

    private void buildRecommended() {
        Set<String> added = new HashSet<>();
        for (Config config : AppDatabase.get().getConfigDao().findByType(0)) added.add(config.getUrl());
        float density = getResources().getDisplayMetrics().density;
        int visible = 0;
        for (String[] item : RECOMMENDED) {
            if (added.contains(item[1])) continue;
            visible++;
            mBinding.recList.addView(recommendedRow(item[0], item[1], density));
        }
        mBinding.recAllAdded.setVisibility(visible == 0 ? View.VISIBLE : View.GONE);
        updateRecCount();
    }

    private void updateRecCount() {
        int remaining = 0;
        for (int i = 0; i < mBinding.recList.getChildCount(); i++) {
            if (mBinding.recList.getChildAt(i).getVisibility() == View.VISIBLE) remaining++;
        }
        mBinding.recCount.setText(getString(R.string.mitao_add_count, remaining));
    }

    private View recommendedRow(String name, String url, float density) {
        LinearLayoutCompat row = new LinearLayoutCompat(requireContext());
        row.setOrientation(LinearLayoutCompat.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (8 * density), 0, (int) (8 * density));

        LinearLayoutCompat texts = new LinearLayoutCompat(requireContext());
        texts.setOrientation(LinearLayoutCompat.VERTICAL);
        texts.setLayoutParams(new LinearLayoutCompat.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView nameView = new TextView(requireContext());
        nameView.setText(name);
        nameView.setTextColor(ContextCompat.getColor(requireContext(), R.color.mitao_text));
        nameView.setTextSize(14);
        texts.addView(nameView);

        TextView urlView = new TextView(requireContext());
        urlView.setText(url);
        urlView.setTextColor(ContextCompat.getColor(requireContext(), R.color.mitao_text2));
        urlView.setTextSize(11);
        urlView.setSingleLine(true);
        urlView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(urlView);
        row.addView(texts);

        TextView plus = new TextView(requireContext());
        plus.setId(R.id.recAdd);
        int size = (int) (30 * density);
        plus.setLayoutParams(new LinearLayoutCompat.LayoutParams(size, size));
        plus.setBackgroundResource(R.drawable.shape_mitao_follow_pill);
        plus.setGravity(Gravity.CENTER);
        plus.setText("+");
        plus.setTextColor(Color.WHITE);
        plus.setTextSize(18);
        plus.setOnClickListener(v -> {
            addConfig(url, name, null);
            row.setVisibility(View.GONE);
            updateRecCount();
            if (allRowsGone()) mBinding.recAllAdded.setVisibility(View.VISIBLE);
        });
        row.addView(plus);
        return row;
    }

    private boolean allRowsGone() {
        for (int i = 0; i < mBinding.recList.getChildCount(); i++) {
            if (mBinding.recList.getChildAt(i).getVisibility() == View.VISIBLE) return false;
        }
        return true;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mBinding = null;
    }
}
