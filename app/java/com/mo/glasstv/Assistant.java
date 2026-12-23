package com.mo.glasstv;

import android.Manifest;
import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Voice/text assistant (Gemini-on-Google-TV style) backed by the Claude API.
 * Speech -> text -> Claude returns JSON actions -> the launcher runs them.
 */
final class Assistant {
    private final MainActivity a;
    private FrameLayout view;
    private TextView status, answer;
    private SpeechRecognizer sr;
    private final Runnable autoClose = this::close;

    Assistant(MainActivity a) { this.a = a; }

    void open() {
        if (a.P.isKids()) { a.toast("Assistant is disabled in Kids profiles"); return; }
        if (view == null || view.getParent() == null) {
            view = new FrameLayout(a);
            view.setClickable(true);
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(Ui.dp(26), Ui.dp(20), Ui.dp(26), Ui.dp(22));
            card.setBackground(new Glass.Pane(card, false, 28));
            status = Ui.text(a, 12, 0xCCFFFFFF, Ui.bold);
            status.setLetterSpacing(0.1f);
            answer = Ui.text(a, 20, 0xFFFFFFFF, Ui.font);
            answer.setPadding(0, Ui.dp(8), 0, 0);
            card.addView(status);
            card.addView(answer);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(620), -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin = Ui.dp(40);
            view.addView(card, lp);
            a.openOverlay(view);
        }
        Ui.main.removeCallbacks(autoClose);
        if (a.P.secret("claude").isEmpty()) {
            status.setText("ASSISTANT");
            answer.setText("Add a Claude API key from the phone page: press the phone icon above and follow the link and code.");
            Ui.main.postDelayed(autoClose, 15000);
            return;
        }
        listen();
    }

    void close() {
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } sr = null; }
        if (view != null && view.getParent() != null) a.closeOverlay(view);
    }

    void listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            status.setText("ASSISTANT");
            answer.setText("Voice recognition isn't available on this device. Type your request from the phone page.");
            Ui.main.postDelayed(autoClose, 10000);
            return;
        }
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            return;
        }
        if (sr != null) sr.destroy();
        sr = SpeechRecognizer.createSpeechRecognizer(a);
        sr.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) { status.setText("LISTENING…"); answer.setText("Speak… e.g. Open Netflix, turn the volume up, suggest an action movie"); }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float v) { answer.setAlpha(0.7f + Math.min(0.3f, Math.max(0, v) / 30f)); }
            @Override public void onBufferReceived(byte[] b) { }
            @Override public void onEndOfSpeech() { status.setText("THINKING…"); }
            @Override public void onError(int e) { status.setText("ASSISTANT"); answer.setText("Didn't catch that, try again (" + e + ")"); Ui.main.postDelayed(autoClose, 6000); }
            @Override public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) ask(r.get(0)); else onError(-1);
            }
            @Override public void onPartialResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) answer.setText(r.get(0));
            }
            @Override public void onEvent(int t, Bundle b) { }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, a.P.str("voiceLang", "ar-EG"))
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        sr.startListening(i);
    }

    /** Entry point for typed requests (phone page) as well as speech. */
    void ask(String input) {
        String text = input == null ? "" : input.length() > 500 ? input.substring(0, 500) : input;
        if (a.P.isKids()) { a.toast("Assistant is disabled in Kids profiles"); return; }
        if (text.trim().isEmpty()) return;
        // a bare link (or "open this link: …") needs no model: straight to the last browser used
        String link = Browsers.find(text);
        if (link != null && (text.trim().equals(link) || text.matches("(?is).*(افتح|open|شغل|شغّل).*"))) {
            String in = Browsers.open(a, a.P, link);
            a.toast(in == null ? "No browser installed" : "Opening the link in " + in);
            return;
        }
        if (view == null || view.getParent() == null) {
            String key = a.P.secret("claude");
            if (key.isEmpty()) { a.toast("Add a Claude key from the phone page"); return; }
            open();
            if (sr != null) { sr.destroy(); sr = null; }
        }
        if (!a.P.takeAssistantQuota()) {
            status.setText("ASSISTANT");
            answer.setText("You've reached the assistant's daily limit. It resets tomorrow.");
            Ui.main.postDelayed(autoClose, 8000);
            return;
        }
        status.setText("THINKING…");
        answer.setText("«" + text + "»");
        Ui.main.removeCallbacks(autoClose);
        Ui.io.execute(() -> {
            String say;
            JSONArray actions = new JSONArray();
            try {
                JSONObject res = call(text);
                say = res.optString("say", "Done");
                actions = res.optJSONArray("actions") != null ? res.optJSONArray("actions") : actions;
            } catch (Exception e) {
                say = "Something went wrong: " + e.getMessage();
            }
            String fs = say;
            JSONArray fa = actions;
            Ui.post(() -> {
                status.setText("ASSISTANT");
                answer.setAlpha(1);
                answer.setText(fs);
                Ui.main.postDelayed(autoClose, fa.length() > 0 ? 3500 : 12000);
                Ui.main.postDelayed(() -> run(fa), fa.length() > 0 ? 900 : 0);
            });
        });
    }

    private JSONObject call(String text) throws Exception {
        StringBuilder apps = new StringBuilder();
        for (Apps.App ap : Apps.all) apps.append(ap.label).append(" = ").append(ap.pkg).append('\n');
        String system = "You are the assistant inside an Android TV launcher in Egypt. Reply in the user's language (Egyptian Arabic if they speak Arabic), one or two short sentences.\n"
                + "Installed apps (label = package):\n" + apps
                + "Tabs: " + a.P.tabs() + "\n"
                + "Respond with ONLY a JSON object, no markdown: {\"say\": string, \"actions\": [ ... ]}. Allowed actions:\n"
                + "{\"type\":\"open_app\",\"package\":\"<installed package>\"}\n"
                + "{\"type\":\"search\",\"package\":\"<installed package>\",\"query\":\"<text>\"}\n"
                + "{\"type\":\"volume\",\"dir\":\"up|down|mute\",\"steps\":1-10}\n"
                + "{\"type\":\"sleep\",\"minutes\":0-240}\n"
                + "{\"type\":\"tab\",\"name\":\"<tab>\"}\n"
                + "{\"type\":\"screensaver\"}\n"
                + "{\"type\":\"settings\",\"page\":\"wifi|bluetooth|display|sound|all\"}\n"
                + "{\"type\":\"free_memory\"}\n"
                + "{\"type\":\"open_url\",\"url\":\"<http(s) link>\"} - any link the user sends or asks to open; it opens in the browser they used last\n"
                + "To play a YouTube video or song, use a search action with the YouTube package and the title as query.\n"
                + "For recommendations, suggest concrete titles in 'say' and, if useful, a search action in a matching installed app. Use an empty actions list when nothing should happen.";
        JSONObject body = new JSONObject()
                .put("model", a.P.str("model", "claude-haiku-5-5"))
                .put("max_tokens", 500)
                .put("system", system)
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", text)));
        Map<String, String> h = new HashMap<>();
        h.put("x-api-key", a.P.secret("claude"));
        h.put("anthropic-version", "2023-06-01");
        h.put("content-type", "application/json");
        JSONObject r = new JSONObject(Net.post("https://api.anthropic.com/v1/messages", body.toString(), h));
        String out = r.getJSONArray("content").getJSONObject(0).getString("text").trim();
        int s = out.indexOf('{'), e = out.lastIndexOf('}');
        if (s < 0 || e < s) return new JSONObject().put("say", out);
        return new JSONObject(out.substring(s, e + 1));
    }

    /** YouTube apps (official TV app, SmartTube) take a youtube.com results URL; others get ACTION_SEARCH. */
    private boolean search(String pkg, String q) {
        android.content.pm.PackageManager pm = a.getPackageManager();
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        if (p.contains("youtube") || p.contains("smarttube") || p.isEmpty()) {
            String target = Apps.byPkg.containsKey(pkg) ? pkg : youtubePkg();
            Intent v = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/results?search_query=" + android.net.Uri.encode(q)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (target != null) v.setPackage(target);
            if (v.resolveActivity(pm) != null) { a.startActivity(v); return true; }
        }
        Intent s = new Intent(Intent.ACTION_SEARCH).setPackage(pkg).putExtra(SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (s.resolveActivity(pm) != null) { a.startActivity(s); return true; }
        a.launchPkg(pkg);
        return false;
    }

    private static String youtubePkg() {
        for (String k : new String[]{"com.google.android.youtube.tv", "org.smarttube.stable", "com.liskovsoft.smarttubetv.beta", "com.google.android.youtube"})
            if (Apps.byPkg.containsKey(k)) return k;
        return null;
    }

    private void run(JSONArray actions) {
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        for (int i = 0; i < actions.length(); i++) {
            JSONObject o = actions.optJSONObject(i);
            if (o == null) continue;
            try {
                switch (o.optString("type")) {
                    case "open_app":
                        if (!a.launchPkg(o.optString("package"))) a.toast("App isn't installed");
                        break;
                    case "search": {
                        String pkg = o.optString("package"), q = o.optString("query");
                        if (!search(pkg, q)) a.toast("Couldn't search inside that app, so I just opened it");
                        break;
                    }
                    case "volume": {
                        String d = o.optString("dir");
                        int steps = Math.max(1, Math.min(10, o.optInt("steps", 2)));
                        VolumeHud.adjust(a, "mute".equals(d) ? "mute" : "up".equals(d) ? "up" : "down", steps);
                        break;
                    }
                    case "sleep": ControlCenter.setSleep(a, o.optInt("minutes")); break;
                    case "tab": a.setTab(o.optString("name").toUpperCase(), false); a.focusFirst(); break;
                    case "screensaver": ControlCenter.startDream(a); break;
                    case "open_url": {
                        String in = Browsers.open(a, a.P, o.optString("url"));
                        if (in == null) a.toast("No browser installed");
                        break;
                    }
                    case "free_memory": a.toast("Freed " + Math.max(0, ControlCenter.freeMemory(a)) + " MB"); break;
                    case "settings": {
                        String p = o.optString("page");
                        String act = "wifi".equals(p) ? Settings.ACTION_WIFI_SETTINGS : "bluetooth".equals(p) ? Settings.ACTION_BLUETOOTH_SETTINGS
                                : "display".equals(p) ? Settings.ACTION_DISPLAY_SETTINGS : "sound".equals(p) ? Settings.ACTION_SOUND_SETTINGS : Settings.ACTION_SETTINGS;
                        a.startActivity(new Intent(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        break;
                    }
                }
            } catch (Exception ignored) { }
        }
    }
}
