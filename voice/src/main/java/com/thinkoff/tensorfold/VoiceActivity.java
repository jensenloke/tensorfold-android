package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.speech.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** OMP Voice, a foreground-only LocalFrontier build for Termux-hosted models. */
public final class VoiceActivity extends Activity implements SpeechLoop.Host {
    private static final int BG=0xff0e141b, PANEL=0xff1c2834, TEXT=0xfff3f6f9,
            SOFT=0xffafc0d1, GREEN=0xff72e4c4, RED=0xffffb09c;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<String> history = new ArrayList<>();
    private SpeechLoop voice;
    private PhoneChat running;
    private String model;
    private boolean paired, resumed, closed;
    private TextView status, metric, tips, output;
    private Button small, large, speak, send, reset, pack;
    private String language = Locale.getDefault().toLanguageTag();
    private SpeechRecognizer installer;
    private EditText input;
    private ScrollView scroll;
    private LinearLayout thread;
    private long started, first;
    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }
    private GradientDrawable tile(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private LinearLayout stack(boolean vertical) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    private TextView label(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setLineSpacing(dp(2),1);
        return t;
    }
    private Button button(String name, Runnable action) {
        Button b = new Button(this);
        b.setAllCaps(false); b.setText(name); b.setTextSize(15); b.setTextColor(TEXT);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(dp(48));
        b.setPadding(dp(10),dp(5),dp(10),dp(5));
        b.setBackground(tile(PANEL,15)); b.setOnClickListener(v -> action.run());
        return b;
    }
    private void row(LinearLayout parent, View child, boolean fill, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(fill ? 0 : -2,-2,fill ? 1 : 0);
        lp.leftMargin=dp(gap);
        parent.addView(child,lp);
    }
    private void block(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(top);
        parent.addView(child,lp);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        voice = new SpeechLoop(this,this);
        model = getPreferences(0).getBoolean("large",false) ? PhoneChat.LARGE : PhoneChat.SMALL;
        LinearLayout root = stack(true);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, w) -> {
            android.graphics.Insets bars=w.getInsets(WindowInsets.Type.systemBars() |
                    WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            int margin=Math.max(dp(16),(v.getWidth()-dp(680))/2);
            v.setPadding(bars.left+margin,bars.top+dp(8),bars.right+margin,bars.bottom+dp(12));
            return w;
        });
        LinearLayout title = stack(false);
        TextView name = label("OMP Voice",23,TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        row(title,name,true,0);
        reset=button("New",this::clear);
        row(title,reset,false,8);
        block(root,title,0);

        LinearLayout models=stack(false);
        small=button("Qwen3.5  4B",()->choose(PhoneChat.SMALL));
        large=button("Qwen4  35B",()->choose(PhoneChat.LARGE));
        row(models,small,true,0); row(models,large,true,8);
        block(root,models,12);
        metric=label("",13,SOFT);
        block(root,metric,8);
        scroll=new ScrollView(this);
        thread=stack(true);
        thread.setGravity(Gravity.TOP);
        scroll.addView(thread,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        tips=label("Tap Start voice once, then take turns.\n\nAfter each reply, wait for Listening and ask a follow-up. Stop or leave the app to end voice mode.\n\nOn this phone  ·  Last 6 turns in memory\nBased on LocalFrontier by ThinkOff",16,SOFT);
        block(thread,tips,24);
        status=label("Looking for Termux…",15,GREEN);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        block(root,status,8);
        pack=button("Get offline speech pack",this::installSpeech);
        pack.setVisibility(View.GONE);
        block(root,pack,6);
        speak=button("Start voice",this::toggle);
        speak.setTextSize(18);
        speak.setMinHeight(dp(58));
        block(root,speak,10);
        LinearLayout composer=stack(false);
        input=new EditText(this);
        input.setSingleLine(true); input.setTextSize(16); input.setTextColor(TEXT);
        input.setHint("Or type a question"); input.setHintTextColor(SOFT);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1200)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setOnEditorActionListener((v,a,e)-> {
            if (a == EditorInfo.IME_ACTION_SEND || a == EditorInfo.IME_NULL) { typed(); return true; }
            return false;
        });
        send=button("Send",this::typed);
        row(composer,input,true,0); row(composer,send,false,8);
        block(root,composer,8);
        setContentView(root);
        refresh();
        describe();
    }

    private void checkSetup() {
        try {
            TermuxLink.load(this);
            if (!paired) status.setText("Ready  ·  On device");
            paired=true;
        } catch (IOException e) {
            paired=false;
            status.setText("Waiting for USB setup. Reopen once linked.");
        }
        refresh();
    }

    private void choose(String value) {
        if (running!=null || voice.active() || value.equals(model)) return;
        model=value;
        getPreferences(0).edit().putBoolean("large",PhoneChat.LARGE.equals(value)).apply();
        describe(); refresh();
    }
    private void describe() {
        metric.setText((model.equals(PhoneChat.SMALL) ? "Hexagon" : "TensorFold Fast") + "  ·  32K  ·  Local chat");
    }
    private void refresh() {
        boolean active=voice.active(), busy=running!=null;
        for (Button b : new Button[]{small,large}) {
            boolean chosen=(b==small)==PhoneChat.SMALL.equals(model);
            b.setBackground(tile(chosen ? 0xff1b403e : PANEL,15));
            b.setTextColor(chosen ? GREEN : SOFT);
            b.setSelected(chosen);
            b.setEnabled(!busy && !active);
        }
        speak.setEnabled(paired);
        speak.setText(active || busy ? "Stop" : "Start voice");
        speak.setBackground(tile(active || busy ? RED : GREEN,20));
        speak.setTextColor(BG);
        speak.setAlpha(paired ? 1f : .45f);
        send.setEnabled(paired && !busy && !active);
        send.setAlpha(send.isEnabled() ? 1f : .4f);
        input.setEnabled(send.isEnabled());
    }
    private void clear() {
        stop();
        history.clear();
        thread.removeAllViews(); tips.setVisibility(View.VISIBLE); block(thread,tips,24);
        input.setText(""); describe();
        if (paired) status.setText("Ready  ·  New conversation");
    }
    private void toggle() {
        if (running!=null || voice.active()) { stop(); return; }
        if (!resumed || !paired) return;
        pack.setVisibility(View.GONE);
        status.setText("Starting voice…");
        voice.toggle();
    }
    private void stop() {
        if (running!=null) {
            running.cancel();
            running=null;
            output.append("  [stopped]");
        }
        voice.stop();
        voice.generationFinished("",false);
        if (paired) status.setText("Stopped  ·  Microphone off");
        refresh();
    }
    private void typed() {
        if (!send.isEnabled()) return;
        String q=input.getText().toString().trim();
        if (q.isEmpty()) return;
        input.setText("");
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        transcript(q);
    }
    private TextView bubble(String text, boolean user) {
        TextView t=label(text,18,TEXT);
        t.setTextIsSelectable(true);
        t.setBackground(tile(user ? PANEL : 0xff12342f,16));
        t.setPadding(dp(15),dp(12),dp(15),dp(12));
        block(thread,t,10);
        bottom();
        return t;
    }
    private void bottom() { scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN)); }
    @Override public void transcript(String q) {
        if (!resumed || running!=null || !paired) return;
        voice.generationStarted();
        tips.setVisibility(View.GONE);
        bubble(q,true);
        output=bubble("…",false);
        status.setText("Thinking on device…");
        started=SystemClock.elapsedRealtime(); first=0;
        PhoneChat job = new PhoneChat();
        running=job;
        refresh();
        List<String> memory = new ArrayList<>(history);
        String selected=model;
        worker.execute(()->{
            try {
                String answer=job.run(TermuxLink.load(this),PhoneChat.request(selected,memory,q),
                        part->runOnUiThread(()->{
                            if (running!=job || closed) return;
                            if (first==0) first=SystemClock.elapsedRealtime()-started;
                            output.setText(part);
                            voice.generationText(part);
                            bottom();
                        }));
                runOnUiThread(()->{
                    if (running!=job || closed) return;
                    running=null;
                    history.add(q); history.add(answer);
                    while (history.size()>12) { history.remove(0); history.remove(0); }
                    if (!voice.active()) status.setText("Ready  ·  On device");
                    describe();
                    metric.append(String.format(Locale.US,"  ·  First text %.2f s",first/1000.0));
                    voice.generationFinished(answer,true);
                    refresh();
                });
            } catch (Exception e) {
                runOnUiThread(()->{
                    if (running!=job || closed) return;
                    running=null;
                    voice.generationFinished("",false);
                    String message=e.getClass()==IOException.class ? e.getMessage() : "Check Termux and try again.";
                    if (message != null && message.startsWith("Link Termux")) paired=false;
                    status.setText("Couldn’t finish  ·  Microphone off");
                    output.setText(message);
                    refresh();
                });
            }
        });
    }
    @Override public void voiceActive(boolean active) {
        if (active) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
    }
    @Override public String recognitionLanguage() { return language; }
    @Override public boolean missingLanguage() {
        if (language.startsWith("en") && !language.equalsIgnoreCase("en-US")) {
            language="en-US";
            status.setText("Trying offline US English…");
            return true;
        }
        voice.stop();
        status.setText("Offline speech data missing for "+language+". Download once while online, then retry.");
        if (Build.VERSION.SDK_INT>=33) pack.setVisibility(View.VISIBLE);
        return true;
    }
    private void installSpeech() {
        if (Build.VERSION.SDK_INT<33 || voice.active()) return;
        try {
            if (installer!=null) installer.destroy();
            installer=SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            Intent request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
            status.setText("Requested "+language+" from Android. Retry when installed.");
            if (Build.VERSION.SDK_INT>=34) {
                installer.triggerModelDownload(request,getMainExecutor(),new ModelDownloadListener() {
                    private void show(String message) {
                        if (!closed && !voice.active() && running==null) status.setText(message);
                    }
                    public void onProgress(int percent) { show("Downloading offline speech · "+percent+"%"); }
                    public void onSuccess() { show("Offline speech ready. Tap Start voice."); pack.setVisibility(View.GONE); }
                    public void onScheduled() { show("Android queued the speech pack. Retry after download."); }
                    public void onError(int error) { show("Speech download failed ("+error+"). Check Android speech settings."); }
                });
            } else installer.triggerModelDownload(request);
        } catch (RuntimeException e) { status.setText("Install offline speech in Android settings, then retry."); }
    }
    @Override public void voiceStatus(String text) {
        if (text.contains("recognition error 6)") || text.contains("recognition error 7)")) {
            status.setText("Paused after silence. Tap Start voice to resume.");
            return;
        }
        status.setText(text.replace("tap Voice off to pause","tap Stop to pause").replace("Tap Voice", "Tap Start voice"));
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results) {
        super.onRequestPermissionsResult(code,names,results);
        if (code==SpeechLoop.MICROPHONE_REQUEST)
            voice.permissionResult(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED);
    }
    @Override protected void onResume() {
        super.onResume();
        resumed=true; checkSetup(); voice.foreground();
    }
    @Override protected void onPause() {
        resumed=false;
        boolean wasActive=voice.active();
        voice.background();
        if (running!=null || (wasActive && !voice.active())) stop();
        super.onPause();
    }
    @Override protected void onDestroy() {
        closed=true; voice.destroy();
        if (installer!=null) installer.destroy();
        worker.shutdownNow();
        super.onDestroy();
    }
}
