package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.view.WindowCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

/**
 * Shared window setup for the MiTao player sheets (··· menu, share,
 * episode panel).
 */
final class MitaoDialogs {

    private MitaoDialogs() {
    }

    /**
     * These sheets used to be BottomSheetDialogs, but in landscape
     * fullscreen the bottom-sheet container anchors against the wrong
     * window geometry — on ka's phone (2026-12-04, twice) and on the
     * emulator (verify round 38, shot 44): the sheet opened with only
     * its first rows visible and the rest below the screen, under both
     * the after-show and the before-show flag recipes. The right-side
     * episode/channel panels — plain Dialogs with explicit window
     * geometry — render correctly in the same conditions, so the
     * sheets now use the same recipe, bottom-anchored: transparent
     * window, MATCH_PARENT width, WRAP_CONTENT height, gravity BOTTOM,
     * and the fullscreen compensation applied BEFORE show().
     */
    static void show(Dialog dialog, Activity activity) {
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        boolean fullscreen = activity != null && (Util.isFullscreen(activity) || ResUtil.isLand(activity));
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setWindowAnimations(R.style.MitaoSheetAnimation);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.5f);
            if (fullscreen) {
                window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                WindowCompat.setDecorFitsSystemWindows(window, false);
            }
        }
        dialog.show();
        if (window != null && fullscreen) Util.hideSystemUI(window);
    }
}
