package com.mo.glasstv;

import android.content.Context;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;

/**
 * Quran radio: Cairo's Holy Quran station and 24/7 reciter channels (mp3quran.net), streamed only while playing.
 * It holds audio focus like any player, so starting a video stops it; the adhan suspends it and it comes back on
 * by itself when the adhan ends (live, so it rejoins the broadcast instead of resuming a stale buffer).
 * A media session lets Control Center, the remote's play/pause and the phone page see and control it.
 */
final class QuranRadio {
    static final String[][] STATIONS = {
            {"Holy Quran Radio, Cairo", "https://stream.radiojar.com/8s5u5tpdtwzuv"},
            {"Abdul Basit Abdul Samad (Mujawwad)", "https://backup.qurango.net/radio/abdulbasit_abdulsamad_mojawwad"},
            {"Mahmoud Khalil Al-Husary", "https://backup.qurango.net/radio/mahmoud_khalil_alhussary"},
            {"Muhammad Siddiq Al-Minshawi (Mujawwad)", "https://backup.qurango.net/radio/mohammed_siddiq_alminshawi_mojawwad"},
            {"Mustafa Ismail", "https://backup.qurango.net/radio/mustafa_ismail"},
            {"Mishary Alafasy", "https://backup.qurango.net/radio/mishary_alafasi"},
            {"Maher Al-Muaiqly", "https://backup.qurango.net/radio/maher_al_meaqli"},
            {"Quran Tafsir", "https://backup.qurango.net/radio/tafseer"},
    };

    private static MediaPlayer player;
    private static MediaSession session;
    private static AudioFocusRequest focus;
    private static Context app;
    private static boolean suspended, preparing;
    private static int retries;

    static int station(Context c) {
        int i = Prefs.get(c).sp.getInt("radioStation", 0);
        return i >= 0 && i < STATIONS.length ? i : 0;
    }

    static String name(Context c) { return STATIONS[station(c)][0]; }

    /** On (playing or connecting), or held for the adhan. */
    static boolean on() { return player != null || suspended; }

    static boolean connecting() { return preparing; }

    /** Held for the adhan (silent until resume()). */
    static boolean held() { return suspended; }

    static void toggle(Context c) { if (on()) stop(); else play(c, station(c)); }

    static void play(Context c, int idx) {
        app = c.getApplicationContext();
        Prefs.get(app).sp.edit().putInt("radioStation", idx).apply();
        release();
        suspended = false;
        retries = 0;
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(Adhan.MEDIA)
                .setOnAudioFocusChangeListener(QuranRadio::onFocus, Ui.main).build();
        if (am.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { focus = null; return; }
        start();
        session(true);
    }

    private static void start() {
        int idx = station(app);
        try {
            MediaPlayer mp = new MediaPlayer();
            player = mp;
            preparing = true;
            mp.setAudioAttributes(Adhan.MEDIA);
            mp.setDataSource(STATIONS[idx][1]);
            mp.setOnPreparedListener(p -> { if (p == player) { preparing = false; retries = 0; p.start(); session(true); } });
            mp.setOnErrorListener((p, w, e) -> { if (p == player) retry(); return true; });
            mp.setOnCompletionListener(p -> { if (p == player) retry(); }); // a live stream "ends" when the connection drops
            mp.prepareAsync();
        } catch (Exception e) { retry(); }
        session(true);
    }

    /** Network blips: reconnect a few times, then give up quietly. */
    private static void retry() {
        release();
        if (suspended || focus == null) return;
        if (retries++ >= 4) { stop(); ControlCenter.say(app, "Quran radio can't reach the stream right now"); return; }
        Ui.main.postDelayed(() -> { if (player == null && !suspended && focus != null) start(); }, 2500L * retries);
    }

    private static void onFocus(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) stop();                 // another player started
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) suspend(); // the adhan
        else if (change == AudioManager.AUDIOFOCUS_GAIN) resume();
    }

    /** Held for the adhan: silent, but comes back with resume(). */
    static void suspend() {
        if (player == null) return;
        suspended = true;
        release();
        session(true);
    }

    static void resume() {
        if (!suspended || app == null) return;
        suspended = false;
        retries = 0;
        start();
    }

    static void stop() {
        suspended = false;
        release();
        if (app != null && focus != null) {
            try { ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).abandonAudioFocusRequest(focus); } catch (Exception ignored) { }
        }
        focus = null;
        session(false);
    }

    private static void release() {
        preparing = false;
        MediaPlayer p = player;
        player = null;
        if (p != null) { try { p.stop(); } catch (Exception ignored) { } try { p.release(); } catch (Exception ignored) { } }
    }

    private static void session(boolean active) {
        if (app == null) return;
        if (session == null) {
            session = new MediaSession(app, "QuranRadio");
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { if (!on()) play(app, station(app)); }
                @Override public void onPause() { if (!suspended) stop(); } // a Pause key while held for the adhan is not "off"
                @Override public void onStop() { stop(); }
            });
        }
        int state = !active ? PlaybackState.STATE_STOPPED : preparing ? PlaybackState.STATE_BUFFERING
                : player != null ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        session.setPlaybackState(new PlaybackState.Builder().setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP).build());
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, name(app))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Quran Radio").build());
        session.setActive(active);
    }
}
