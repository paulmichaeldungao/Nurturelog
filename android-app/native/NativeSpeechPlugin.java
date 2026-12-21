package com.paulmichaeldungao.nurturelog;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Raj's phone voice inside the Android app: the app's web view can't speak by itself, so this uses Android's own text-to-speech. */
@CapacitorPlugin(name = "NativeSpeech")
public class NativeSpeechPlugin extends Plugin {
    private TextToSpeech tts;
    private boolean ready = false;
    private final Map<String, PluginCall> pending = new HashMap<>();
    private int counter = 0;
    private AudioFocusRequest duck;

    /** Lower (don't stop) Spotify/YouTube while Raj talks; they come back to full volume after. */
    private void duckOthers() {
        if (Build.VERSION.SDK_INT < 26 || duck != null) return;
        try {
            AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
            duck = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .build();
            am.requestAudioFocus(duck);
        } catch (Exception ignored) { duck = null; }
    }
    private void unduck() {
        if (Build.VERSION.SDK_INT < 26 || duck == null) return;
        try { ((AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE)).abandonAudioFocusRequest(duck); } catch (Exception ignored) { }
        duck = null;
    }

    @Override
    public void load() {
        tts = new TextToSpeech(getContext(), status -> {
            ready = status == TextToSpeech.SUCCESS;
            if (ready) {
                tts.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { finish(id, null); }
                    @Override public void onError(String id) { finish(id, "speech error"); }
                    @Override public void onStop(String id, boolean interrupted) { finish(id, null); }
                });
            }
        });
    }

    private void finish(String id, String err) {
        PluginCall c;
        boolean empty;
        synchronized (pending) { c = pending.remove(id); empty = pending.isEmpty(); }
        if (empty) unduck();
        if (c == null) return;
        if (err == null) c.resolve(); else c.reject(err);
    }

    @PluginMethod
    public void isAvailable(PluginCall call) {
        JSObject r = new JSObject();
        r.put("available", ready);
        call.resolve(r);
    }

    @PluginMethod
    public void speak(PluginCall call) {
        if (!ready) { call.reject("Text-to-speech isn't ready on this phone"); return; }
        String text = call.getString("text", "");
        float rate = call.getFloat("rate", 1.0f);
        float pitch = call.getFloat("pitch", 1.0f);
        String lang = call.getString("lang", "en-US");
        boolean queue = call.getBoolean("queue", false);
        try { tts.setLanguage(Locale.forLanguageTag(lang)); } catch (Exception ignored) { }
        tts.setSpeechRate(Math.max(0.3f, Math.min(2.5f, rate)));
        tts.setPitch(Math.max(0.5f, Math.min(2.0f, pitch)));
        String id = "nl" + (++counter);
        call.setKeepAlive(false);
        synchronized (pending) { pending.put(id, call); }
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
        duckOthers();
        int res = tts.speak(text, queue ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH, params, id);
        if (res != TextToSpeech.SUCCESS) finish(id, "Couldn't speak");
    }

    @PluginMethod
    public void stop(PluginCall call) {
        if (tts != null) tts.stop();
        synchronized (pending) {
            for (PluginCall c : pending.values()) c.resolve();
            pending.clear();
        }
        unduck();
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.handleOnDestroy();
    }
}
