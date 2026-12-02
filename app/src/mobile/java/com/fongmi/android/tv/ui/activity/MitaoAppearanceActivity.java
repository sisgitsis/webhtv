package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivityMitaoAppearanceBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.ThemeController;
import com.fongmi.android.tv.theme.ThemeProfile;
import com.fongmi.android.tv.theme.ThemeProfileStore;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.ChoiceDialog;
import com.fongmi.android.tv.ui.dialog.ThemeDialog;
import com.fongmi.android.tv.utils.ResUtil;

/**
 * MiTao 外观与语言 as a page (design §11) instead of the upstream dialog:
 * theme chips 浅色/深色/跟随系统 plus 语言 / 界面缩放 / 主题颜色 / 图片尺寸
 * rows. Every control calls the exact Setting/Theme APIs (and fires the
 * same RefreshEvents) as AppearanceDialog did.
 */
public class MitaoAppearanceActivity extends BaseActivity {

    /** Headless host so fragment-based dialogs (ThemeDialog) can show. */
    public static class DialogHostFragment extends Fragment {
    }

    private ActivityMitaoAppearanceBinding mBinding;
    private DialogHostFragment mHost;
    private String[] mUiScales;
    private String[] mLanguages;
    private String[] mImageSizes;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, MitaoAppearanceActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityMitaoAppearanceBinding.inflate(getLayoutInflater());
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.header.pageTitle.setText(R.string.setting_appearance);
        mBinding.header.backBtn.setOnClickListener(view -> finish());
        mUiScales = ResUtil.getStringArray(R.array.select_ui_scale);
        mLanguages = ResUtil.getStringArray(R.array.select_language);
        mImageSizes = ResUtil.getStringArray(R.array.select_size);
        mHost = (DialogHostFragment) getSupportFragmentManager().findFragmentByTag("dialogHost");
        if (mHost == null) {
            mHost = new DialogHostFragment();
            getSupportFragmentManager().beginTransaction().add(mHost, "dialogHost").commitNow();
        }
        mBinding.chipLight.setOnClickListener(view -> setThemeMode(0));
        mBinding.chipDark.setOnClickListener(view -> setThemeMode(1));
        mBinding.chipSystem.setOnClickListener(view -> setThemeMode(-1));
        mBinding.rowLanguage.setOnClickListener(view -> chooseLanguage());
        mBinding.rowScale.setOnClickListener(view -> chooseUiScale());
        mBinding.rowSize.setOnClickListener(view -> chooseImageSize());
        mBinding.rowThemeColor.setOnClickListener(view -> {
            ThemeDialog.show(mHost);
            mBinding.getRoot().postDelayed(this::refreshValues, 1200);
        });
        refreshValues();
        styleThemeChips();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshValues();
        styleThemeChips();
    }

    private void setThemeMode(int mode) {
        if (mode == Setting.getThemeMode()) return;
        Setting.putThemeMode(mode);
        ThemeController.applyNightModeToApp();
        RefreshEvent.theme();
        styleThemeChips();
    }

    private void styleThemeChips() {
        int mode = Setting.getThemeMode();
        styleChip(mBinding.chipLight, mode == 0);
        styleChip(mBinding.chipDark, mode == 1);
        styleChip(mBinding.chipSystem, mode == -1);
    }

    private void styleChip(TextView chip, boolean selected) {
        chip.setBackgroundResource(selected ? R.drawable.shape_mitao_follow_pill : R.drawable.shape_mitao_chip_off);
        chip.setTextColor(selected ? 0xFFFFFFFF : ContextCompat.getColor(this, R.color.mitao_text));
    }

    private void chooseLanguage() {
        ChoiceDialog.showSingle(this, R.string.setting_language, mLanguages, Setting.getLanguageIndex(), which -> {
            if (which == Setting.getLanguageIndex()) return;
            Setting.putLanguageIndex(which);
            RefreshEvent.language();
            refreshValues();
        });
    }

    private void chooseUiScale() {
        ChoiceDialog.showSingle(this, R.string.setting_ui_scale, mUiScales, Setting.getUiScaleIndex(), which -> {
            if (which == Setting.getUiScaleIndex()) return;
            Setting.putUiScaleIndex(which);
            recreate();
        });
    }

    private void chooseImageSize() {
        ChoiceDialog.showSingle(this, R.string.setting_size, mImageSizes, PlayerSetting.getSize(), which -> {
            PlayerSetting.putSize(which);
            RefreshEvent.size();
            refreshValues();
        });
    }

    private void refreshValues() {
        if (mBinding == null) return;
        mBinding.languageValue.setText(mLanguages[Setting.getLanguageIndex()]);
        mBinding.scaleValue.setText(mUiScales[Setting.getUiScaleIndex()]);
        mBinding.sizeValue.setText(mImageSizes[PlayerSetting.getSize()]);
        mBinding.themeColorValue.setText(getThemeText());
    }

    private String getThemeText() {
        ThemeProfile profile = ThemeProfileStore.load();
        String name = profile.displayName();
        return "Default".equals(name) ? themeColorFallback() : name;
    }

    private String themeColorFallback() {
        int color = Setting.getThemeColor();
        if (color == -1) return getString(R.string.setting_theme_mode_system);
        return "#" + Integer.toHexString(color).toUpperCase();
    }
}
