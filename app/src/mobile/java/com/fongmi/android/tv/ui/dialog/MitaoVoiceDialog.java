package com.fongmi.android.tv.ui.dialog;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.LayoutInflater;
import android.view.Window;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;

import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogMitaoVoiceBinding;
import com.fongmi.android.tv.utils.Notify;

import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * MiTao voice search overlay (design §8): full-screen dark sheet with the
 * mic circle, 「正在聆听，说出片名…」 and the wave bars; tap anywhere closes.
 * With RECORD_AUDIO granted it listens in-process via SpeechRecognizer;
 * without the permission it falls back to the system speech UI through
 * startActivityForResult (the host fragment forwards the result to
 * {@link #extractResult}). Recognition results go straight into a search.
 */
public final class MitaoVoiceDialog {

    public static final int REQ_VOICE = 0x7A11;

    private MitaoVoiceDialog() {
    }

    public static void show(Fragment fragment, Consumer<String> callback) {
        Activity activity = fragment.requireActivity();
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            Notify.show(R.string.mitao_voice_unavailable);
            return;
        }
        boolean granted = ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            intent.putExtra(RecognizerIntent.EXTRA_PROMPT, activity.getString(R.string.mitao_voice_listening));
            try {
                fragment.startActivityForResult(intent, REQ_VOICE);
            } catch (ActivityNotFoundException e) {
                Notify.show(R.string.mitao_voice_unavailable);
            }
            return;
        }
        new Session(activity, callback).start();
    }

    public static String extractResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_VOICE || resultCode != Activity.RESULT_OK || data == null) return null;
        ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private static class Session implements RecognitionListener {

        private final Activity activity;
        private final Consumer<String> callback;
        private Dialog dialog;
        private SpeechRecognizer recognizer;
        private boolean delivered;

        Session(Activity activity, Consumer<String> callback) {
            this.activity = activity;
            this.callback = callback;
        }

        void start() {
            DialogMitaoVoiceBinding binding = DialogMitaoVoiceBinding.inflate(LayoutInflater.from(activity));
            dialog = new Dialog(activity);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setContentView(binding.getRoot());
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            }
            dialog.setCanceledOnTouchOutside(true);
            binding.voiceRoot.setOnClickListener(view -> close());
            dialog.setOnDismissListener(ignored -> destroyRecognizer());
            ScaleAnimation pulse = new ScaleAnimation(1f, 1.08f, 1f, 1.08f,
                    Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
            pulse.setDuration(700);
            pulse.setRepeatCount(Animation.INFINITE);
            pulse.setRepeatMode(Animation.REVERSE);
            binding.voiceMicCircle.startAnimation(pulse);
            dialog.show();

            recognizer = SpeechRecognizer.createSpeechRecognizer(activity);
            recognizer.setRecognitionListener(this);
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, activity.getPackageName());
            recognizer.startListening(intent);
        }

        private void destroyRecognizer() {
            if (recognizer != null) {
                recognizer.destroy();
                recognizer = null;
            }
        }

        private void close() {
            if (recognizer != null) recognizer.cancel();
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        }

        private void deliver(String text) {
            if (delivered || text == null || text.trim().isEmpty()) return;
            delivered = true;
            close();
            callback.accept(text.trim());
        }

        @Override
        public void onResults(Bundle results) {
            ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty()) deliver(list.get(0));
            else close();
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty() && dialog != null && dialog.isShowing()) {
                // The hint view is the second child of the root's column;
                // keep the reference simple: find by id each time.
                android.widget.TextView hint = dialog.findViewById(R.id.voiceHint);
                if (hint != null) hint.setText(list.get(0));
            }
        }

        @Override
        public void onError(int error) {
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || error == SpeechRecognizer.ERROR_CLIENT) {
                Notify.show(R.string.mitao_voice_unavailable);
            }
            close();
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    }
}
