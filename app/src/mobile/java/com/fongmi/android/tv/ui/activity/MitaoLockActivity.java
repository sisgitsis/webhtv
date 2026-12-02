package com.fongmi.android.tv.ui.activity;

import android.os.Bundle;
import androidx.core.content.ContextCompat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivityMitaoLockBinding;
import com.fongmi.android.tv.mitao.MitaoAppLock;
import com.fongmi.android.tv.utils.Biometric;
import com.fongmi.android.tv.utils.Notify;

/**
 * MiTao app-lock gate, launched by SplashActivity when the lock is
 * enabled. A 4-digit PIN pad is always available when a PIN is set;
 * fingerprint is offered (and auto-shown once) when usable. Success
 * returns RESULT_OK; backing out returns RESULT_CANCELED and the
 * splash finishes the app. If no method is usable the gate passes
 * immediately, so the owner can never be locked out.
 */
public class MitaoLockActivity extends AppCompatActivity implements Biometric.Callback {

    private ActivityMitaoLockBinding mBinding;
    private final StringBuilder mPin = new StringBuilder();
    private final View[] mDots = new View[4];

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!MitaoAppLock.isEnabled()) {
            pass();
            return;
        }
        mBinding = ActivityMitaoLockBinding.inflate(getLayoutInflater());
        setContentView(mBinding.getRoot());
        int res = getResources().getIdentifier("mitao_badge", "drawable", getPackageName());
        if (res != 0) mBinding.badge.setImageResource(res);
        boolean pin = MitaoAppLock.pinUsable();
        mBinding.lockHint.setVisibility(pin ? View.VISIBLE : View.GONE);
        mBinding.dots.setVisibility(pin ? View.VISIBLE : View.GONE);
        mBinding.pad.setVisibility(pin ? View.VISIBLE : View.GONE);
        if (pin) {
            buildDots();
            buildPad();
        }
        // Design (§11): the fingerprint button belongs to the lock
        // screen's fixed layout, so it stays visible — dimmed with an
        // explanatory toast when fingerprint unlock is not enabled.
        mBinding.fingerBtn.setVisibility(View.VISIBLE);
        if (MitaoAppLock.fingerUsable()) {
            mBinding.fingerBtn.setOnClickListener(view -> Biometric.show(this));
            Biometric.show(this);
        } else {
            mBinding.fingerBtn.setAlpha(0.35f);
            mBinding.fingerBtn.setOnClickListener(view -> Notify.show(R.string.mitao_lock_finger_off));
        }
        // Design (§11): the lock screen carries an explicit 取消 — same
        // outcome as system back (SplashActivity then closes the app).
        mBinding.cancelBtn.setOnClickListener(view -> onBackPressed());
    }

    private void buildDots() {
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < mDots.length; i++) {
            View dot = new View(this);
            int size = (int) (14 * density);
            LinearLayoutCompat.LayoutParams params = new LinearLayoutCompat.LayoutParams(size, size);
            if (i > 0) params.setMarginStart((int) (14 * density));
            dot.setLayoutParams(params);
            dot.setBackgroundResource(R.drawable.shape_mitao_dot_empty);
            mDots[i] = dot;
            mBinding.dots.addView(dot);
        }
    }

    private void buildPad() {
        float density = getResources().getDisplayMetrics().density;
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫"};
        for (int row = 0; row < 4; row++) {
            LinearLayoutCompat line = new LinearLayoutCompat(this);
            line.setOrientation(LinearLayoutCompat.HORIZONTAL);
            if (row > 0) {
                LinearLayoutCompat.LayoutParams lineParams = new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lineParams.topMargin = (int) (10 * density);
                line.setLayoutParams(lineParams);
            }
            for (int col = 0; col < 3; col++) {
                String key = keys[row * 3 + col];
                TextView button = new TextView(this);
                int size = (int) (64 * density);
                LinearLayoutCompat.LayoutParams params = new LinearLayoutCompat.LayoutParams(size, size);
                if (col > 0) params.setMarginStart((int) (14 * density));
                button.setLayoutParams(params);
                button.setGravity(Gravity.CENTER);
                button.setText(key);
                button.setTextSize(22);
                button.setTextColor(ContextCompat.getColor(this, R.color.mitao_text));
                if (!key.isEmpty()) {
                    button.setBackgroundResource(R.drawable.shape_mitao_chip_off);
                    button.setOnClickListener(view -> onKey(key));
                }
                line.addView(button);
            }
            mBinding.pad.addView(line);
        }
    }

    private void onKey(String key) {
        if ("⌫".equals(key)) {
            if (mPin.length() > 0) mPin.deleteCharAt(mPin.length() - 1);
        } else if (mPin.length() < 4) {
            mPin.append(key);
        }
        paintDots();
        if (mPin.length() == 4) {
            if (MitaoAppLock.checkPin(mPin.toString())) {
                pass();
            } else {
                Notify.show(R.string.mitao_lock_wrong);
                mPin.setLength(0);
                paintDots();
            }
        }
    }

    private void paintDots() {
        for (int i = 0; i < mDots.length; i++) {
            mDots[i].setBackgroundResource(i < mPin.length() ? R.drawable.shape_mitao_dot_filled : R.drawable.shape_mitao_dot_empty);
        }
    }

    private void pass() {
        setResult(RESULT_OK);
        finish();
    }

    @Override
    public void onBiometricSuccess() {
        pass();
    }

    @Override
    public void onBackPressed() {
        setResult(RESULT_CANCELED);
        super.onBackPressed();
    }
}
