package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

/**
 * MiTao speed popover (design §14): a 106dp-wide vertical frosted column
 * with exactly 0.5x / 0.75x / 1.0x / 1.25x / 1.5x / 2.0x. Opens downward
 * from a top-bar anchor and upward from a bottom-bar anchor; the current
 * speed is #FF707A on a red 20% surface. Replaces PlaybackSpeedDialog in
 * the players (the settings slider dialog is untouched).
 */
public final class MitaoSpeedDialog {

    public interface Listener {
        void onSelected(float speed);
    }

    private static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};

    private MitaoSpeedDialog() {
    }

    public static void show(Activity activity, View anchor, float current, Listener listener) {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = (int) (106 * density);
        int itemHeight = (int) (40 * density);
        int padding = (int) (6 * density);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundResource(com.fongmi.android.tv.R.drawable.shape_mitao_speed_pop);
        column.setPadding(padding, padding, padding, padding);

        PopupWindow popup = new PopupWindow(column, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setElevation(8 * density);
        popup.setOutsideTouchable(true);

        for (float speed : SPEEDS) {
            TextView item = new TextView(activity);
            item.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, itemHeight));
            item.setGravity(Gravity.CENTER);
            item.setTextSize(14);
            item.setText(Float.toString(speed) + "x");
            boolean selected = Math.abs(speed - current) < 0.01f;
            item.setTextColor(selected ? 0xFFFF707A : 0xFFFFFFFF);
            if (selected) item.setBackgroundResource(com.fongmi.android.tv.R.drawable.shape_mitao_speed_sel);
            item.setOnClickListener(view -> {
                popup.dismiss();
                listener.onSelected(speed);
            });
            column.addView(item);
        }

        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int screenHeight = activity.getResources().getDisplayMetrics().heightPixels;
        int x = location[0] + anchor.getWidth() - width;
        if (location[1] < screenHeight / 2) {
            // Top-bar anchor (portrait players): open downward.
            popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, location[1] + anchor.getHeight() + (int) (4 * density));
        } else {
            // Bottom-bar anchor (landscape players): open upward.
            column.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, location[1] - column.getMeasuredHeight() - (int) (4 * density));
        }
    }
}
