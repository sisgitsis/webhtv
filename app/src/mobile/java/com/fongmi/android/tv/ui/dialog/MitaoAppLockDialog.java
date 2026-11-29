package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.text.InputType;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogMitaoApplockBinding;
import com.fongmi.android.tv.mitao.MitaoAppLock;
import com.fongmi.android.tv.utils.Biometric;
import com.fongmi.android.tv.utils.Notify;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * MiTao app-lock settings sheet (the design's 应用锁 page, as a sheet):
 * fingerprint toggle (only when the device can authenticate), PIN
 * toggle, and set-PIN. Turning the PIN toggle on with no PIN set opens
 * the PIN input first, so the lock can never end up enabled with no
 * usable method behind it.
 */
public class MitaoAppLockDialog {

    private final Activity mActivity;
    private final BottomSheetDialog mDialog;
    private final DialogMitaoApplockBinding mBinding;

    public static void show(Activity activity) {
        new MitaoAppLockDialog(activity).mDialog.show();
    }

    private MitaoAppLockDialog(Activity activity) {
        mActivity = activity;
        mBinding = DialogMitaoApplockBinding.inflate(activity.getLayoutInflater());
        mDialog = new BottomSheetDialog(activity);
        mDialog.setContentView(mBinding.getRoot());
        init();
    }

    private void init() {
        mBinding.closeBtn.setOnClickListener(view -> mDialog.dismiss());
        boolean fingerReady = Biometric.enable();
        mBinding.lockFingerSwitch.setChecked(MitaoAppLock.isFingerOn() && fingerReady);
        mBinding.lockFingerSwitch.setEnabled(fingerReady);
        mBinding.lockFingerSwitch.setOnCheckedChangeListener((button, checked) -> MitaoAppLock.setFingerOn(checked));
        mBinding.fingerRow.setOnClickListener(view -> {
            if (!fingerReady) Notify.show(R.string.mitao_lock_no_finger);
            else mBinding.lockFingerSwitch.toggle();
        });
        mBinding.lockPinSwitch.setChecked(MitaoAppLock.isPinOn() && MitaoAppLock.hasPin());
        mBinding.lockPinSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked && !MitaoAppLock.hasPin()) {
                button.setChecked(false);
                promptSetPin(() -> {
                    MitaoAppLock.setPinOn(true);
                    button.setChecked(true);
                });
            } else {
                MitaoAppLock.setPinOn(checked);
            }
        });
        mBinding.pinRow.setOnClickListener(view -> mBinding.lockPinSwitch.toggle());
        mBinding.setPinRow.setOnClickListener(view -> promptSetPin(this::paintPinState));
        paintPinState();
    }

    private void paintPinState() {
        mBinding.lockPinState.setText(MitaoAppLock.hasPin() ? R.string.mitao_lock_pin_set : R.string.mitao_lock_pin_unset);
    }

    private void promptSetPin(Runnable onDone) {
        EditText input = new EditText(mActivity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(R.string.mitao_lock_pin_hint);
        input.setSingleLine(true);
        int padding = (int) (20 * mActivity.getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(mActivity)
                .setTitle(R.string.mitao_lock_set_pin)
                .setView(input)
                .setPositiveButton(R.string.mitao_add_confirm, (dialog, which) -> {
                    String pin = input.getText().toString().trim();
                    if (pin.length() != 4) {
                        Notify.show(R.string.mitao_lock_pin_invalid);
                        return;
                    }
                    MitaoAppLock.setPin(pin);
                    paintPinState();
                    if (onDone != null) onDone.run();
                })
                .setNegativeButton(R.string.mitao_add_cancel, null)
                .show();
    }
}
