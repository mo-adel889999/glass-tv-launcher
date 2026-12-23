package com.mo.glasstv;

import android.content.ComponentName;
import android.content.Context;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.util.List;

/**
 * Playback control for whatever is playing (YouTube, Shahid, ...). With notification access
 * (granted once over ADB) it reads the active media session and seeks exactly; without it, it
 * falls back to media keys, which every player understands but whose step size the app decides.
 */
final class Media {
    /**
     * The session of the app on screen. A stale session from another app (paused YouTube, Yango...)
     * must never be used: Shahid, for example, publishes no session at all.
     */
    private static MediaController active(Context c) {
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list = m.getActiveSessions(new ComponentName(c, NotifListener.class));
            String front = HomeKeyService.front();
            for (MediaController mc : list) if (mc.getPackageName().equals(front)) return mc;
            if (!front.isEmpty()) return null; // the app in front has no session: don't touch other apps
            for (MediaController mc : list) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return mc;
            }
            return null;
        } catch (SecurityException e) {
            return null; // no notification access yet
        }
    }

    /** Package of the app whose media is active (most reliable "what is playing" signal). */
    static String activePkg(Context c) {
        MediaController mc = active(c);
        return mc == null ? "" : mc.getPackageName();
    }

    private static long position(PlaybackState st) {
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING && st.getLastPositionUpdateTime() > 0)
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        return Math.max(0, pos);
    }

    /** Jump by deltaMs (negative = back). Returns "session" or "keys". */
    static String seek(Context c, long deltaMs) {
        MediaController mc = active(c);
        if (mc != null && mc.getPlaybackState() != null && (mc.getPlaybackState().getActions() & PlaybackState.ACTION_SEEK_TO) != 0) {
            long dur = duration(mc);
            long target = position(mc.getPlaybackState()) + deltaMs;
            if (dur > 0) target = Math.min(target, dur - 1000);
            mc.getTransportControls().seekTo(Math.max(0, target));
            return "session";
        }
        // the app on screen has no media session (Shahid, Hydra). Its TV player ignores touch and
        // accessibility clicks (tested on the box), but a real system media key reaches the window in front
        // (not another app's session), the same as the physical remote's rewind / fast-forward button.
        if ("com.Hydraprimeonline".equals(HomeKeyService.front())) return hydraSeek(c, deltaMs);
        if (!HomeKeyService.front().isEmpty()) {
            int n = (int) Math.max(1, Math.round(Math.abs(deltaMs) / 10000.0));
            int k = deltaMs >= 0 ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : KeyEvent.KEYCODE_MEDIA_REWIND;
            for (int i = 0; i < Math.min(n, 6); i++) { // a minute = 6 steps; the 10 s step is the app's own
                if (!AdbBridge.send(c, "k " + k)) return i == 0 ? "unsupported" : "ui";
            }
            return "ui";
        }
        // front app unknown: fast-forward / rewind keys (each press is the app's own step, often 10 s)
        int presses = (int) Math.max(1, Math.round(Math.abs(deltaMs) / 10000.0));
        int code = deltaMs >= 0 ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : KeyEvent.KEYCODE_MEDIA_REWIND;
        for (int i = 0; i < presses; i++) key(c, code);
        return "keys";
    }

    /**
     * Hydra's player ignores media keys but takes a real touch on its on-screen rewind / forward buttons (10 s each,
     * tested on the box). A key first brings the controls up (the first tap on a hidden bar only shows it).
     */
    private static String hydraSeek(Context c, long deltaMs) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        float x = m.widthPixels * (deltaMs >= 0 ? 0.620f : 0.376f), y = m.heightPixels * 0.787f;
        int n = (int) Math.max(1, Math.min(6, Math.round(Math.abs(deltaMs) / 10000.0)));
        if (!AdbBridge.send(c, "k " + KeyEvent.KEYCODE_DPAD_RIGHT)) return "unsupported";
        for (int i = 0; i < n; i++) {
            final long at = 300 + 220L * i;
            Ui.main.postDelayed(() -> AdbBridge.send(c, "t " + Math.round(x) + " " + Math.round(y)), at);
        }
        return "ui";
    }

    static void playPause(Context c) {
        MediaController mc = active(c);
        if (mc == null && !HomeKeyService.front().isEmpty()) { // no session (Hydra...): the key goes to the window in front
            AdbBridge.send(c, "k " + KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            return;
        }
        if (mc != null && mc.getPlaybackState() != null) {
            if (mc.getPlaybackState().getState() == PlaybackState.STATE_PLAYING) mc.getTransportControls().pause();
            else mc.getTransportControls().play();
            return;
        }
        key(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    }

    private static void key(Context c, int code) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t + 30, KeyEvent.ACTION_UP, code, 0));
    }

    private static long duration(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        return md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }

    /** {title, pos, dur, playing, exact} for the phone page; empty when nothing is known. */
    static JSONObject now(Context c) {
        JSONObject o = new JSONObject();
        try {
            MediaController mc = active(c);
            o.put("exact", mc != null);
            if (mc == null || mc.getPlaybackState() == null) return o;
            MediaMetadata md = mc.getMetadata();
            String title = md == null ? "" : String.valueOf(md.getText(MediaMetadata.METADATA_KEY_TITLE) == null ? "" : md.getText(MediaMetadata.METADATA_KEY_TITLE));
            o.put("title", title).put("pos", position(mc.getPlaybackState())).put("dur", duration(mc))
                    .put("playing", mc.getPlaybackState().getState() == PlaybackState.STATE_PLAYING);
        } catch (Exception ignored) { }
        return o;
    }
}
