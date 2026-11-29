package com.fongmi.android.tv.ui.activity;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.mitao.MitaoAppLock;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * MiTao splash (~3s, tap to skip): the badge and the 「秘桃影视」 wordmark
 * assemble side by side at center (badge left, text right, like the top-bar
 * lockup). Both fly in blurred from opposite sides and sharpen as they
 * land; the assembled group bounces once; then the four characters hop one
 * by one before the whole group zooms up and fades into HomeActivity.
 *
 * The launcher activity-aliases target this activity; HomeActivity keeps
 * all of its other intent handling (VIEW/SEND/SEARCH/deep links).
 */
public class SplashActivity extends AppCompatActivity {

    private View root;
    private View group;
    private AnimatorSet animatorSet;
    private boolean navigated;
    private boolean lockLaunched;
    private boolean lockPassed;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        root = findViewById(R.id.splashRoot);
        group = findViewById(R.id.group);
        root.setOnClickListener(view -> skip());
        // Failsafe: never trap the user on the splash.
        root.postDelayed(this::navigate, 4500);
        root.post(this::startAnimation);
    }

    private void startAnimation() {
        if (navigated || isFinishing()) return;
        View badge = findViewById(R.id.badge);
        // Use the real badge PNG when it was copied into res at build time.
        if (badge instanceof ImageView) {
            int badgeRes = getResources().getIdentifier("mitao_badge", "drawable", getPackageName());
            if (badgeRes != 0) ((ImageView) badge).setImageResource(badgeRes);
        }
        View wordmark = findViewById(R.id.wordmark);
        float travel = root.getWidth() * 0.55f;
        float hop = -ResUtil.dp2px(22);

        badge.setTranslationX(-travel);
        badge.setAlpha(0f);
        wordmark.setTranslationX(travel);
        wordmark.setAlpha(0f);

        // Fly in blurred and sharpen on landing (API 31+ RenderEffect;
        // older versions simply fly in without the blur).
        List<Animator> flyAnimators = new ArrayList<>();
        flyAnimators.add(ObjectAnimator.ofFloat(badge, View.TRANSLATION_X, -travel, 0f));
        flyAnimators.add(ObjectAnimator.ofFloat(badge, View.ALPHA, 0f, 1f));
        flyAnimators.add(ObjectAnimator.ofFloat(wordmark, View.TRANSLATION_X, travel, 0f));
        flyAnimators.add(ObjectAnimator.ofFloat(wordmark, View.ALPHA, 0f, 1f));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            badge.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP));
            wordmark.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP));
            ValueAnimator blur = ValueAnimator.ofFloat(18f, 0f);
            blur.addUpdateListener(animation -> {
                float radius = (float) animation.getAnimatedValue();
                if (radius <= 0.5f) {
                    badge.setRenderEffect(null);
                    wordmark.setRenderEffect(null);
                } else {
                    RenderEffect effect = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
                    badge.setRenderEffect(effect);
                    wordmark.setRenderEffect(effect);
                }
            });
            flyAnimators.add(blur);
        }
        AnimatorSet flyIn = new AnimatorSet();
        flyIn.playTogether(flyAnimators);
        flyIn.setDuration(550);
        flyIn.setInterpolator(new DecelerateInterpolator());

        // One real bounce of the assembled group.
        AnimatorSet bounce = new AnimatorSet();
        bounce.playTogether(
                ObjectAnimator.ofFloat(group, View.SCALE_X, 1f, 1.10f, 0.98f, 1f),
                ObjectAnimator.ofFloat(group, View.SCALE_Y, 1f, 1.10f, 0.98f, 1f));
        bounce.setDuration(460);
        bounce.setStartDelay(80);

        // 秘 → 桃 → 影 → 视 hop one by one, left to right.
        AnimatorSet chars = new AnimatorSet();
        int[] ids = {R.id.char1, R.id.char2, R.id.char3, R.id.char4};
        Animator[] hops = new Animator[ids.length];
        for (int i = 0; i < ids.length; i++) {
            ObjectAnimator hopAnimator = ObjectAnimator.ofFloat(findViewById(ids[i]), View.TRANSLATION_Y, 0f, hop, 0f);
            hopAnimator.setDuration(420);
            hopAnimator.setStartDelay(i * 150L);
            hopAnimator.setInterpolator(new DecelerateInterpolator());
            hops[i] = hopAnimator;
        }
        chars.playTogether(hops);

        // Zoom up and enlarge into the home page.
        AnimatorSet zoomOut = new AnimatorSet();
        zoomOut.playTogether(
                ObjectAnimator.ofFloat(group, View.SCALE_X, 1f, 2.1f),
                ObjectAnimator.ofFloat(group, View.SCALE_Y, 1f, 2.1f),
                ObjectAnimator.ofFloat(group, View.TRANSLATION_Y, 0f, -ResUtil.dp2px(60)),
                ObjectAnimator.ofFloat(group, View.ALPHA, 1f, 0f));
        zoomOut.setDuration(520);
        zoomOut.setStartDelay(100);
        zoomOut.setInterpolator(new AccelerateInterpolator());

        animatorSet = new AnimatorSet();
        animatorSet.playSequentially(flyIn, bounce, chars, zoomOut);
        animatorSet.setStartDelay(120);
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
        if (!lockPassed && MitaoAppLock.isEnabled()) {
            if (!lockLaunched) {
                lockLaunched = true;
                startActivityForResult(new Intent(this, MitaoLockActivity.class), 42);
            }
            return;
        }
        navigated = true;
        Intent intent = new Intent(this, HomeActivity.class);
        Intent source = getIntent();
        if (source != null && source.getExtras() != null) intent.putExtras(source.getExtras());
        startActivity(intent);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 42) return;
        if (resultCode == RESULT_OK) {
            lockPassed = true;
            navigate();
        } else {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        if (animatorSet != null) animatorSet.cancel();
        super.onDestroy();
    }
}
