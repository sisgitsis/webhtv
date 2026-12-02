package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;

import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogMitaoMoreBinding;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * MiTao player "···" menu, shared by the VOD and live players.
 *
 * Rows: 投屏 / 分享 / 悬窗 / 后台播放 (state shown, toggles in place) /
 * 静音 (label flips to 取消静音, toggles in place). The action rows dismiss
 * the sheet; the sheet also closes on outside tap like every MiTao panel.
 * 后台播放 is a plain PlayerSetting flip (select_background: Off=0, On=1),
 * so it is handled here; the player-specific actions go to the Listener.
 */
public class MitaoMoreDialog {

    public interface Listener {
        void onCast();

        void onShare();

        void onPiP();

        void onMuteToggle(boolean muted);
    }

    public static void show(FragmentActivity activity, Listener listener, boolean muted) {
        if (activity == null || activity.isFinishing() || listener == null) return;
        DialogMitaoMoreBinding binding = DialogMitaoMoreBinding.inflate(LayoutInflater.from(activity));
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        dialog.setContentView(binding.getRoot());

        boolean[] muteState = {muted};
        binding.mute.setText(muted ? R.string.mitao_more_unmute : R.string.mitao_more_mute);
        binding.backgroundState.setText(PlayerSetting.isBackgroundOn() ? R.string.mitao_more_on : R.string.mitao_more_off);

        binding.cast.setOnClickListener(view -> {
            dialog.dismiss();
            listener.onCast();
        });
        binding.share.setOnClickListener(view -> {
            dialog.dismiss();
            listener.onShare();
        });
        binding.pip.setOnClickListener(view -> {
            dialog.dismiss();
            listener.onPiP();
        });
        binding.background.setOnClickListener(view -> {
            boolean on = !PlayerSetting.isBackgroundOn();
            PlayerSetting.putBackground(on ? 1 : 0);
            binding.backgroundState.setText(on ? R.string.mitao_more_on : R.string.mitao_more_off);
        });
        binding.mute.setOnClickListener(view -> {
            muteState[0] = !muteState[0];
            binding.mute.setText(muteState[0] ? R.string.mitao_more_unmute : R.string.mitao_more_mute);
            listener.onMuteToggle(muteState[0]);
        });
        binding.cancel.setOnClickListener(view -> dialog.dismiss());
        MitaoDialogs.show(dialog, activity);
    }
}
