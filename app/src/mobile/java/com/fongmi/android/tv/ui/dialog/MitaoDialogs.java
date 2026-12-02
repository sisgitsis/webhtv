package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.view.Window;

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
     * activity's fullscreen state: without this, a sheet shown in
     * landscape fullscreen is laid out against the system-bars-visible
     * geometry and its bottom rows slide off the visible screen
     * (upstream compensates for the same thing in BaseBottomSheetDialog).
     * hideSystemUI adds FLAG_FULLSCREEN and hides the bars on the
     * dialog window, matching the activity's geometry.
     */
    static void show(BottomSheetDialog dialog, Activity activity) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null && activity != null && Util.isFullscreen(activity)) Util.hideSystemUI(window);
    }
}
