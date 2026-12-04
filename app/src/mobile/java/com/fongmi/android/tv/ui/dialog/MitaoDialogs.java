package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.view.WindowCompat;

import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Shared window setup for MiTao bottom sheets shown from the players.
 */
final class MitaoDialogs {

    private MitaoDialogs() {
    }

    /**
     * A dialog gets its own window, which does NOT inherit the player
     * activity's fullscreen state: without compensation a sheet shown in
     * landscape fullscreen is laid out against the system-bars-visible
     * geometry and its bottom rows slide off the visible screen (ka's
     * real phone, 2026-12-04: the fullscreen menu and the share sheet
     * both opened half off-screen). The batch-13 attempt applied
     * hideSystemUI only AFTER show(), when the sheet had already been
     * laid out in the wrong geometry, and nothing re-anchored it.
     * Mirror upstream BaseBottomSheetDialog instead: set the window
     * flags BEFORE show() so the first layout already uses the true
     * fullscreen geometry, then hide the bars on the dialog window too.
     */
    static void show(BottomSheetDialog dialog, Activity activity) {
        Window window = dialog.getWindow();
        boolean fullscreen = activity != null && (Util.isFullscreen(activity) || ResUtil.isLand(activity));
        if (window != null && fullscreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            WindowCompat.setDecorFitsSystemWindows(window, false);
        }
        dialog.show();
        if (window != null && fullscreen) Util.hideSystemUI(window);
    }
}
