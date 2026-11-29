package com.fongmi.android.tv.mitao;

import android.text.TextUtils;

import com.fongmi.android.tv.utils.Biometric;
import com.github.catvod.utils.Prefers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * MiTao app lock state (the design's 应用锁）: fingerprint and/or a
 * 4-digit PIN, stored as preferences plus a SHA-256 PIN hash. The lock
 * counts as enabled only when at least one method is actually usable,
 * so the app can never lock its owner out with no way in.
 */
public final class MitaoAppLock {

    private static final String KEY_FINGER = "mitao_lock_finger";
    private static final String KEY_PIN = "mitao_lock_pin";
    private static final String KEY_PIN_HASH = "mitao_lock_pin_hash";

    private MitaoAppLock() {
    }

    public static boolean isFingerOn() {
        return Prefers.getBoolean(KEY_FINGER, false);
    }

    public static void setFingerOn(boolean on) {
        Prefers.put(KEY_FINGER, on);
    }

    public static boolean isPinOn() {
        return Prefers.getBoolean(KEY_PIN, false);
    }

    public static void setPinOn(boolean on) {
        Prefers.put(KEY_PIN, on);
    }

    public static boolean hasPin() {
        return !TextUtils.isEmpty(Prefers.getString(KEY_PIN_HASH));
    }

    public static void setPin(String pin) {
        Prefers.put(KEY_PIN_HASH, sha256(pin));
    }

    public static boolean checkPin(String pin) {
        return hasPin() && sha256(pin).equals(Prefers.getString(KEY_PIN_HASH));
    }

    public static boolean fingerUsable() {
        return isFingerOn() && Biometric.enable();
    }

    public static boolean pinUsable() {
        return isPinOn() && hasPin();
    }

    public static boolean isEnabled() {
        return fingerUsable() || pinUsable();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte b : digest) builder.append(String.format("%02x", b));
            return builder.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
