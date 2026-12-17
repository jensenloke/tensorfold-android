package org.ompmobile.voicetest;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.*;
import android.view.*;
import com.thinkoff.tensorfold.VoiceActivity;
public class Probe extends Instrumentation {
    VoiceActivity app;
    public void onCreate(Bundle b) { super.onCreate(b); start(); }
    TextView lookup(View v, String text) {
        if(v instanceof TextView && ((TextView)v).getText().toString().startsWith(text))return (TextView)v;
        if (v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){TextView t=lookup(g.getChildAt(i),text); if(t!=null)return t;}
        }
        return null;
    }
    void waitFor(String s, boolean click) {
        for(int i=0;i<160;i++) {
            boolean[] ok={false};
            runOnMainSync(()->{TextView b=lookup(app.getWindow().getDecorView(),s);if(b!=null){ok[0]=true;if(click)b.performClick();}});
            if(ok[0])return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Expected " + s);
    }
    void segment(String text) {
        runOnMainSync(()->{
            try {
                java.lang.reflect.Field f=VoiceActivity.class.getDeclaredField("voice"); f.setAccessible(true);
                Object v=f.get(app);
                java.lang.reflect.Field epoch=v.getClass().getDeclaredField("recognitionEpoch"); epoch.setAccessible(true);
                // Instrument the app's listener only. No recorded audio or Android hidden APIs.
                java.lang.reflect.Constructor<?> c=Class.forName(v.getClass().getName()+"$2").getDeclaredConstructors()[0];
                c.setAccessible(true);
                android.speech.RecognitionListener r=(android.speech.RecognitionListener)c.newInstance(v,epoch.getInt(v));
                r.onBeginningOfSpeech();
                r.onEndOfSpeech();
                Bundle result=new Bundle();
                result.putStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION,new java.util.ArrayList<>(java.util.Arrays.asList(text)));
                r.onResults(result);
            } catch(Exception e) {throw new RuntimeException(e);}
        });
    }
    public void onStart() {
        Bundle b=new Bundle();
        try{
            app=(VoiceActivity)startActivitySync(new Intent(getTargetContext(),VoiceActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitFor("Ready",false);
            waitFor("Start voice",true);
            waitFor("Listening",false);
            segment("Test the first");
            waitFor("Send now",false);
            SystemClock.sleep(1500);
            segment("question.");
            long begin=SystemClock.elapsedRealtime();
            waitFor("Test the first question.",false);
            long finish=SystemClock.elapsedRealtime()-begin;
            if(finish<3000) throw new AssertionError("early submission "+finish);
            b.putLong("pause_ms",finish);
            waitFor("Hello from the phone.",false);
            waitFor("Speaking",false);
            waitFor("Your turn soon",false);
            begin=SystemClock.elapsedRealtime();
            waitFor("Listening",false);
            long restart=SystemClock.elapsedRealtime()-begin;
            if(restart<1600) throw new AssertionError("early restart "+restart);
            b.putLong("restart_ms",restart);
            segment("Test the follow up.");
            waitFor("Send now",true);
            waitFor("Speaking",false);
            waitFor("Listening",false);
            begin=SystemClock.elapsedRealtime();
            SystemClock.sleep(42000);
            waitFor("Paused after silence",false);
            long idle=SystemClock.elapsedRealtime()-begin;
            if(idle<43000||idle>57500) throw new AssertionError("idle "+idle);
            b.putLong("idle_ms",idle);
            waitFor("Start voice",true);
            waitFor("Listening",false);
            waitFor("Stop",true);
            waitFor("Stopped",false);
            b.putString("test","PASS two simulated transcripts, two Android TTS completions and returns to listening, Stop");
            finish(-1,b);
        }catch(Throwable t){ b.putString("failure",t.toString());finish(0,b); }
    }
}
