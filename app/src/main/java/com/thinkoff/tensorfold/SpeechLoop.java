package com.thinkoff.tensorfold;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Foreground-only, half-duplex loop: listen -> generate -> speak -> listen. */
final class SpeechLoop {
    static final int MICROPHONE_REQUEST = 41;
    interface Host {
        void transcript(String text);
        void voiceStatus(String text);
        void voiceActive(boolean active);
        default boolean missingLanguage() { return false; }
        default String recognitionLanguage() { return Locale.getDefault().toLanguageTag(); }
    }
    private final Activity activity;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable listenTask = this::listen;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean active, foreground, generating, ready, initializing, destroyed;
    private boolean permissionPending;
    private int silenceMillis = 1500;
    private SpeechText.Stream stream = new SpeechText.Stream();
    private int recognitionEpoch, speechEpoch, pending, silenceRetries;

    SpeechLoop(Activity activity, Host host) { this.activity = activity; this.host = host; }
    boolean active() { return active; }
    void silenceMillis(int value) { silenceMillis = Math.max(500, Math.min(5000, value)); }
    void foreground() { foreground = true; if (active && ready && !permissionPending) listenLater(); }
    void toggle() {
        if (active) { stop(); return; }
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            host.voiceStatus("On-device speech recognition is unavailable. Text chat still works.");
            return;
        }
        active = true;
        silenceRetries = 0;
        host.voiceActive(true);
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionPending = true;
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE_REQUEST);
            return;
        }
        prepareSpeech();
    }
    void permissionResult(boolean granted) {
        permissionPending = false;
        if (!active) return;
        if (!granted) { fail("Microphone permission denied. Text chat still works."); return; }
        prepareSpeech();
    }
    private void prepareSpeech() {
        if (ready) { listenLater(); return; }
        if (initializing) return;
        initializing = true;
        host.voiceStatus("Preparing on-device voice…");
        if (tts != null) tts.shutdown();
        tts = new TextToSpeech(activity, status -> main.post(() -> {
            initializing = false;
            if (destroyed) { if (tts != null) tts.shutdown(); return; }
            if (status != TextToSpeech.SUCCESS) { fail("Speech output is unavailable."); return; }
            // Never silently fall back to a voice that requires a network connection.
            String lang = Locale.getDefault().getLanguage();
            Voice chosen = null;
            Voice def = tts.getDefaultVoice();
            if (def != null && !def.isNetworkConnectionRequired()
                    && def.getLocale() != null && lang.equals(def.getLocale().getLanguage())) {
                chosen = def;
            }
            if (chosen == null && tts.getVoices() != null) {
                for (Voice v : tts.getVoices()) {
                    if (v == null || v.isNetworkConnectionRequired()
                            || v.getLocale() == null || !lang.equals(v.getLocale().getLanguage())) {
                        continue;
                    }
                    if (chosen == null
                            || v.getQuality() > chosen.getQuality()
                            || (v.getQuality() == chosen.getQuality() && v.getLatency() < chosen.getLatency())) {
                        chosen = v;
                    }
                }
            }
            if (chosen == null || tts.setVoice(chosen) != TextToSpeech.SUCCESS) {
                fail("Install an offline voice for your device language, then try Voice again.");
                return;
            }
            ready = true;
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                public void onStart(String id) { }
                public void onDone(String id) { main.post(() -> completed(id, false)); }
                public void onError(String id) { main.post(() -> completed(id, true)); }
            });
            listenLater();
        }));
    }
    private void listenLater() {
        main.removeCallbacks(listenTask);
        if (active && foreground && ready && !generating && pending == 0)
            main.postDelayed(listenTask, 650);
    }
    private void listen() {
        if (Build.VERSION.SDK_INT < 31) { fail("On-device voice requires Android 12 or later."); return; }
        if (!active || !foreground || generating || pending != 0 || destroyed) return;
        disposeRecognizer();
        final int epoch = recognitionEpoch;
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean valid() { return epoch == recognitionEpoch && active && foreground && !destroyed; }
                public void onReadyForSpeech(Bundle b) { if (valid()) host.voiceStatus("Listening… tap Voice off to pause"); }
                public void onBeginningOfSpeech() { }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] bytes) { }
                public void onEndOfSpeech() { if (valid()) host.voiceStatus("Recognizing on device…"); }
                public void onPartialResults(Bundle b) { }
                public void onEvent(int type, Bundle b) { }
                public void onError(int error) {
                    if (!valid()) return;
                    disposeRecognizer();
                    if ((error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) && host.missingLanguage()) {
                        listenLater();
                        return;
                    }
                    if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && ++silenceRetries < 3) {
                        listenLater();
                    } else fail("Voice paused (recognition error " + error + "). Tap Voice to retry.");
                }
                public void onResults(Bundle b) {
                    if (!valid()) return;
                    ArrayList<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    disposeRecognizer();
                    if (results == null || results.isEmpty() || results.get(0).trim().isEmpty()) { listenLater(); return; }
                    silenceRetries = 0;
                    host.transcript(results.get(0).trim());
                }
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, host.recognitionLanguage());
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, (long) silenceMillis);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, (long) silenceMillis);
            recognizer.startListening(intent);
        } catch (RuntimeException e) { fail("On-device recognition could not start: " + e.getMessage()); }
    }
    void generationStarted() {
        generating = true;
        main.removeCallbacks(listenTask);
        disposeRecognizer();
        speechEpoch++;
        pending = 0;
        stream = new SpeechText.Stream();
        if (tts != null) tts.stop();
    }
    void generationText(String cumulative) {
        if (!active || !foreground || !ready || destroyed) return;
        try { enqueue(stream.update(cumulative, false)); }
        catch (IllegalArgumentException e) { fail("Voice paused: streamed reply was revised."); }
    }
    void generationFinished(String answer, boolean success) {
        generating = false;
        if (!active || !foreground || destroyed) return;
        if (!success || answer.trim().isEmpty()) { fail("Voice paused: generation stopped or failed."); return; }
        try { enqueue(stream.update(answer, true)); }
        catch (IllegalArgumentException e) { fail("Voice paused: streamed reply was revised."); return; }
        if (pending == 0) listenLater();
        else host.voiceStatus("Speaking… tap Stop to interrupt");
    }
    private int utteranceNumber;
    private void enqueue(List<String> segments) {
        for (String segment : segments) {
            for (String chunk : SpeechText.chunks(segment, TextToSpeech.getMaxSpeechInputLength() - 1)) {
                pending++;
                host.voiceStatus("Speaking… tap Stop to interrupt");
                String id = speechEpoch + ":" + (++utteranceNumber);
                if (tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, id) == TextToSpeech.ERROR) {
                    fail("Speech output failed. Tap Voice to retry.");
                    return;
                }
            }
        }
    }
    private void completed(String id, boolean error) {
        if (id == null || !id.startsWith(speechEpoch + ":") || !active) return;
        if (error) { fail("Speech output failed. Tap Voice to retry."); return; }
        if (pending > 0) pending--;
        if (pending == 0) {
            if (generating) host.voiceStatus("Thinking on device…");
            else listenLater();
        }
    }
    private void disposeRecognizer() {
        recognitionEpoch++;
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }
    private void fail(String message) { stop(); host.voiceStatus(message); }
    void stop() {
        active = false;
        permissionPending = false;
        main.removeCallbacks(listenTask);
        disposeRecognizer();
        speechEpoch++;
        pending = 0;
        if (tts != null) tts.stop();
        host.voiceActive(false);
    }
    void background() {
        foreground = false;
        if (permissionPending) { disposeRecognizer(); return; }
        stop();
    }
    void destroy() {
        destroyed = true;
        stop();
        if (tts != null) { tts.shutdown(); tts = null; }
    }
}
