package com.fongmi.android.tv.ui.activity;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.ResUtil;

/**
 * MiTao splash (~3s, tap to skip): the badge flies in from the left while
 * the 「秘桃影视」 wordmark flies in from the right; they settle at center,
 * bounce once, then the four characters bounce one by one before the whole
 * group zooms up and fades into HomeActivity.
 *
 * The launcher activity-aliases target this activity; HomeActivity keeps
 * all of its other intent handling (VIEW/SEND/SEARCH/deep links).
 */
public class SplashActivity extends AppCompatActivity {

    private View root;
    private View group;
    private AnimatorSet animatorSet;
    private boolean navigated;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        root = findViewById(R.id.splashRoot);
        group = findViewById(R.id.group);
        root.setOnClickListener(view -> skip());
        // Failsafe: never trap the user on the splash.
        root.postDelayed(this::navigate, 4000);
        root.post(this::startAnimation);
    }

    private void startAnimation() {
        if (navigated || isFinishing()) return;
        View badge = findViewById(R.id.badge);
        // Use the real badge PNG when it was copied into res at build time.
        if (badge instanceof android.widget.ImageView) {
            int badgeRes = getResources().getIdentifier("mitao_badge", "drawable", getPackageName());
            if (badgeRes != 0) ((android.widget.ImageView) badge).setImageResource(badgeRes);
        }
        View wordmark = findViewById(R.id.wordmark);
        float travel = root.getWidth() * 0.6f;
        float hop = -ResUtil.dp2px(18);

        badge.setTranslationX(-travel);
        badge.setAlpha(0f);
        wordmark.setTranslationX(travel);
        wordmark.setAlpha(0f);

        AnimatorSet flyIn = new AnimatorSet();
        flyIn.playTogether(
                ObjectAnimator.ofFloat(badge, View.TRANSLATION_X, -travel, 0f),
                ObjectAnimator.ofFloat(badge, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(wordmark, View.TRANSLATION_X, travel, 0f),
                ObjectAnimator.ofFloat(wordmark, View.ALPHA, 0f, 1f));
        flyIn.setDuration(500);

        AnimatorSet bounce = new AnimatorSet();
        bounce.playTogether(
                ObjectAnimator.ofFloat(group, View.SCALE_X, 1f, 1.06f, 1f),
                ObjectAnimator.ofFloat(group, View.SCALE_Y, 1f, 1.06f, 1f));
        bounce.setDuration(320);

        AnimatorSet chars = new AnimatorSet();
        int[] ids = {R.id.char1, R.id.char2, R.id.char3, R.id.char4};
        Animator[] hops = new Animator[ids.length];
        for (int i = 0; i < ids.length; i++) {
            ObjectAnimator hopAnimator = ObjectAnimator.ofFloat(findViewById(ids[i]), View.TRANSLATION_Y, 0f, hop, 0f);
            hopAnimator.setDuration(360);
            hopAnimator.setStartDelay(i * 90L);
            hops[i] = hopAnimator;
        }
        chars.playTogether(hops);

        AnimatorSet zoomOut = new AnimatorSet();
        zoomOut.playTogether(
                ObjectAnimator.ofFloat(group, View.SCALE_X, 1f, 1.6f),
                ObjectAnimator.ofFloat(group, View.SCALE_Y, 1f, 1.6f),
                ObjectAnimator.ofFloat(group, View.ALPHA, 1f, 0f));
        zoomOut.setDuration(450);

        animatorSet = new AnimatorSet();
        animatorSet.playSequentially(flyIn, bounce, chars, zoomOut);
        animatorSet.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                navigate();
            }
        });
        animatorSet.start();
    }

    private void skip() {
        if (animatorSet != null) animatorSet.cancel();
        navigate();
    }

    private void navigate() {
        if (navigated || isFinishing()) return;
        navigated = true;
        Intent intent = new Intent(this, HomeActivity.class);
        Intent source = getIntent();
        if (source != null && source.getExtras() != null) intent.putExtras(source.getExtras());
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (animatorSet != null) animatorSet.cancel();
        super.onDestroy();
    }
}
