package com.fongmi.android.tv.ui.dialog;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogMitaoShareBinding;
import com.fongmi.android.tv.utils.Notify;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * MiTao share sheet (Douyin-style), shared by all players.
 *
 * A row of app targets that share directly into that app, plus a
 * 「复制文案」 entry that copies the fixed share text with the currently
 * playing title filled in. Closes on outside tap like every MiTao panel.
 */
public class MitaoShareDialog {

    private static final String DOWNLOAD_URL = "https://mitao.999772.xyz";

    private record Target(String label, String glyph, String color, String pkg, String activity) {
    }

    private static final Target[] TARGETS = {
            new Target("微信", "微", "#07C160", "com.tencent.mm", null),
            new Target("朋友圈", "朋", "#07C160", "com.tencent.mm", null),
            new Target("QQ", "Q", "#12B7F5", "com.tencent.mobileqq", null),
            new Target("抖音", "抖", "#161823", "com.ss.android.ugc.aweme", null),
            new Target("快手", "快", "#FF4906", "com.smile.gifmaker", null),
            new Target("微博", "博", "#E6162D", "com.sina.weibo", null),
            new Target("Telegram", "T", "#229ED9", "org.telegram.messenger", null),
    };

    public static String shareText(String title) {
        return "我正在“秘桃”观看《" + title + "》 非常好看·你也快来这里看看吧 ❛‿˂̵✧ 下载地址：" + DOWNLOAD_URL;
    }

    public static void show(FragmentActivity activity, String title) {
        if (activity == null || activity.isFinishing()) return;
        String text = shareText(title == null ? "" : title);
        DialogMitaoShareBinding binding = DialogMitaoShareBinding.inflate(LayoutInflater.from(activity));
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        dialog.setContentView(binding.getRoot());

        for (Target target : TARGETS) binding.targets.addView(targetView(activity, target, text, dialog));

        binding.copyText.setText(text);
        binding.copy.setOnClickListener(view -> {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("mitao", text));
            Notify.show(activity.getString(R.string.mitao_share_copied));
            dialog.dismiss();
        });
        binding.cancel.setOnClickListener(view -> dialog.dismiss());
        MitaoDialogs.show(dialog, activity);
    }

    private static View targetView(Context context, Target target, String text, BottomSheetDialog dialog) {
        LinearLayout item = new LinearLayout(context);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        item.setLayoutParams(params);

        TextView circle = new TextView(context);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor(target.color()));
        circle.setBackground(bg);
        circle.setText(target.glyph());
        circle.setTextColor(Color.WHITE);
        circle.setTextSize(17);
        circle.setGravity(Gravity.CENTER);
        int size = (int) (52 * context.getResources().getDisplayMetrics().density);
        circle.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        item.addView(circle);

        TextView label = new TextView(context);
        label.setText(target.label());
        label.setTextSize(11);
        label.setTextColor(Color.WHITE);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = (int) (6 * context.getResources().getDisplayMetrics().density);
        label.setLayoutParams(labelParams);
        item.addView(label);

        item.setOnClickListener(view -> {
            dialog.dismiss();
            shareTo(context, target, text);
        });
        return item;
    }

    private static void shareTo(Context context, Target target, String text) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        PackageManager pm = context.getPackageManager();
        boolean installed;
        try {
            installed = pm.getPackageInfo(target.pkg(), 0) != null;
        } catch (PackageManager.NameNotFoundException e) {
            installed = false;
        }
        if (!installed) {
            Notify.show(context.getString(R.string.mitao_share_not_installed, target.label()));
            return;
        }
        intent.setPackage(target.pkg());
        if (target.activity() != null) intent.setComponent(new ComponentName(target.pkg(), target.activity()));
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Notify.show(context.getString(R.string.mitao_share_not_installed, target.label()));
        }
    }
}
