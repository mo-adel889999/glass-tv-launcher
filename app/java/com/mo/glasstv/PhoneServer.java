package com.mo.glasstv;

import android.content.Context;
import android.net.wifi.WifiManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Tiny LAN web server for the phone companion page: send text to the assistant,
 * launch apps, upload screensaver photos, set API keys. Every API call needs the
 * 4-digit pairing code shown on the TV; keys are never sent back.
 */
final class PhoneServer {
    static final int PORT = 8765;
    private static final int MAX_BODY = 15 * 1024 * 1024;
    private static Thread thread;
    private static Context ctx;

    static synchronized void start(Context c) {
        ctx = c.getApplicationContext();
        if (thread != null && thread.isAlive()) return;
        thread = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(PORT)) {
                while (!Thread.interrupted()) {
                    Socket s = ss.accept();
                    new Thread(() -> handle(s)).start();
                }
            } catch (Exception ignored) { }
        }, "phone-server");
        thread.setDaemon(true);
        thread.start();
    }

    static String ip(Context c) {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress ad : Collections.list(ni.getInetAddresses()))
                    if (!ad.isLoopbackAddress() && ad instanceof Inet4Address) return ad.getHostAddress();
        } catch (Exception ignored) { }
        return "?";
    }

    private static void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(20000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            String reqLine = line(in);
            if (reqLine == null) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0], target = parts[1];
            int len = 0;
            String h, host = "", token = "", upgrade = "", wsKey = "";
            while ((h = line(in)) != null && !h.isEmpty()) {
                int i = h.indexOf(':');
                if (i <= 0) continue;
                String name = h.substring(0, i).trim(), val = h.substring(i + 1).trim();
                if (name.equalsIgnoreCase("content-length")) len = Integer.parseInt(val);
                else if (name.equalsIgnoreCase("host")) host = val;
                else if (name.equalsIgnoreCase("x-token")) token = val;
                else if (name.equalsIgnoreCase("upgrade")) upgrade = val;
                else if (name.equalsIgnoreCase("sec-websocket-key")) wsKey = val;
            }
            // home network only, and only when addressed by IP (blocks DNS-rebinding from web pages)
            if (!isPrivate(sock.getInetAddress()) || !host.matches("\\d{1,3}(\\.\\d{1,3}){3}(:" + PORT + ")?")) {
                send(sock, 403, "text/plain", "forbidden".getBytes());
                return;
            }
            if (len < 0 || len > MAX_BODY) { send(sock, 413, "text/plain", "too large".getBytes()); return; }
            sessionToken.set(token);
            byte[] body = new byte[Math.max(0, len)];
            int off = 0;
            while (off < len) { int n = in.read(body, off, len - off); if (n < 0) break; off += n; }
            String path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            Map<String, String> params = parse(query);
            if (path.equals("/ws") && upgrade.equalsIgnoreCase("websocket")) { socket(sock, in, wsKey, params.get("t"), "cast".equals(params.get("mode"))); return; }
            route(sock, method, path, params, body);
        } catch (Exception ignored) { }
    }

    private static void route(Socket s, String method, String path, Map<String, String> p, byte[] body) throws Exception {
        Prefs P = Prefs.get(ctx);
        if (path.equals("/") || path.equals("/index.html")) { send(s, 200, "text/html; charset=utf-8", asset("web/index.html")); return; }
        if (path.equals("/manifest.webmanifest")) { send(s, 200, "application/manifest+json", asset("web/manifest.webmanifest")); return; }
        if (path.equals("/icon.png") || path.equals("/icon-180.png")) { send(s, 200, "image/png", asset("web/icon-180.png")); return; }
        if (path.equals("/icon-192.png") || path.equals("/icon-512.png")) { send(s, 200, "image/png", asset("web" + path)); return; }
        if (path.equals("/api/pair")) { pair(s, new String(body, StandardCharsets.UTF_8).trim()); return; }
        if (path.equals("/api/version")) {
            // changes with every install, so an open phone page knows to reload itself
            long v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).lastUpdateTime;
            send(s, 200, "application/json", new JSONObject().put("v", String.valueOf(v)).toString().getBytes());
            return;
        }
        if (path.equals("/api/mode")) { send(s, 200, "application/json", new JSONObject().put("mode", mode()).toString().getBytes()); return; }
        if (!validToken(sessionToken.get())) { send(s, 401, "application/json", "{\"error\":\"pair\"}".getBytes()); return; }
        String text = new String(body, StandardCharsets.UTF_8);
        JSONObject ok = new JSONObject().put("ok", true);
        switch (path) {
            case "/api/status":
                send(s, 200, "application/json", new JSONObject()
                        .put("claude", P.hasSecret("claude"))
                        .put("lat", P.lat()).put("lon", P.lon()).put("region", P.str("region", "EG"))
                        .put("model", P.str("model", "claude-haiku-5-5")).put("profile", P.profile())
                        .put("pin", P.hasSecret("pin")).put("quota", "Assistant " + P.sp.getInt("quotaUsed", 0) + "/" + P.sp.getInt("quotaCap", 50) + " today").toString().getBytes(StandardCharsets.UTF_8));
                return;
            case "/api/apps": {
                JSONArray a = new JSONArray();
                for (Apps.App ap : Apps.all) a.put(new JSONObject().put("pkg", ap.pkg).put("label", ap.label));
                send(s, 200, "application/json", a.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/launch":
                Ui.post(() -> { if (MainActivity.live != null) MainActivity.live.launchPkg(p.get("pkg")); });
                break;
            case "/api/say":
                Ui.post(() -> { if (MainActivity.live != null) MainActivity.live.assistant.ask(text); });
                break;
            case "/api/key": {
                String k = String.valueOf(p.get("k"));
                String[] scope = {"launcher"};
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                Ui.post(() -> { scope[0] = key(k); done.countDown(); });
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
                send(s, 200, "application/json", new JSONObject().put("ok", true).put("scope", scope[0]).toString().getBytes());
                return;
            }
            case "/api/volume": {
                android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                String d = String.valueOf(p.get("d"));
                int n = 1;
                try { n = Math.max(1, Math.min(10, Integer.parseInt(p.get("n")))); } catch (Exception ignored) { }
                if ("mute".equals(d) || "up".equals(d) || "down".equals(d)) {
                    java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                    VolumeHud.adjust(ctx, d, n);
                    Ui.post(done::countDown); // state() below reads the new level
                    done.await(1, java.util.concurrent.TimeUnit.SECONDS);
                }
                send(s, 200, "application/json", state().toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/sleep": {
                int m = 0;
                try { m = Math.max(0, Math.min(240, Integer.parseInt(p.get("m")))); } catch (Exception ignored) { }
                int fm = m;
                Ui.post(() -> { if (MainActivity.live != null) ControlCenter.setSleep(MainActivity.live, fm); });
                break;
            }
            case "/api/screensaver":
                Ui.post(() -> ControlCenter.startDream(ctx));
                break;
            case "/api/icon": {
                byte[] png = appIcon(String.valueOf(p.get("pkg")));
                if (png == null) { send(s, 404, "text/plain", "none".getBytes()); return; }
                send(s, 200, "image/png", png);
                return;
            }
            case "/api/cast/frame": {
                if (!P.bool("castEnabled", true)) { send(s, 423, "application/json", "{\"error\":\"disabled\"}".getBytes()); return; }
                // long-poll for the next screen frame; starts capture on first use
                String st = ScreenCast.ensure(ctx);
                long after = 0;
                try { after = Long.parseLong(String.valueOf(p.get("after"))); } catch (Exception ignored) { }
                Object[] f = st.equals("live") ? ScreenCast.next(after, 1500) : new Object[]{null, 0L};
                byte[] jpg = (byte[]) f[0];
                if (jpg == null) {
                    send(s, 202, "application/json", new JSONObject().put("state", st).toString().getBytes());
                    return;
                }
                sendFrame(s, jpg, (Long) f[1]);
                return;
            }
            case "/api/touch": {
                if (HomeKeyService.inst == null) { send(s, 409, "application/json", "{\"error\":\"Home button service is off on the TV\"}".getBytes(StandardCharsets.UTF_8)); return; }
                float x = num(p.get("x")), y = num(p.get("y")), x2 = num(p.get("x2")), y2 = num(p.get("y2"));
                long ms = (long) num(p.get("ms"));
                String type = String.valueOf(p.get("t"));
                boolean[] done1 = {false};
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                Ui.post(() -> { HomeKeyService k = HomeKeyService.inst; done1[0] = k != null && k.gesture(type, x, y, x2, y2, ms); done.countDown(); });
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
                send(s, 200, "application/json", new JSONObject().put("ok", done1[0]).toString().getBytes());
                return;
            }
            case "/api/text": { // the phone keyboard over a focused text field in any app
                HomeKeyService k = HomeKeyService.inst;
                if (k == null) { send(s, 409, "application/json", "{\"error\":\"Home button service is off on the TV\"}".getBytes(StandardCharsets.UTF_8)); return; }
                String a = String.valueOf(p.get("a")), t = p.get("t") == null ? "" : p.get("t");
                if (t.length() > 4000) t = t.substring(0, 4000);
                String ft = t;
                Object[] out = {false, ""};
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                Ui.post(() -> {
                    try {
                        switch (a) {
                            case "get": out[1] = k.fieldText(); out[0] = true; break;
                            case "set": out[0] = k.setFieldText(ft); break;
                            case "paste": out[0] = k.paste(ft); break;
                            case "enter": // through the shell bridge (apps don't take keys from us); bring it up and retry once if it is down
                                if (AdbBridge.send(ctx, "k " + android.view.KeyEvent.KEYCODE_ENTER)) out[0] = true;
                                else { out[0] = true; Ui.main.postDelayed(() -> AdbBridge.send(ctx, "k " + android.view.KeyEvent.KEYCODE_ENTER), 1800); }
                                break;
                            case "editing": out[0] = HomeKeyService.editing; break;
                            default: break;
                        }
                    } catch (Exception ignored) { }
                    done.countDown();
                });
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
                send(s, 200, "application/json", new JSONObject().put("ok", out[0]).put("text", out[1]).put("editing", HomeKeyService.editing).toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/global": {
                int action = "back".equals(p.get("k")) ? 1 : "home".equals(p.get("k")) ? 2 : "recents".equals(p.get("k")) ? 3 : 0;
                boolean[] done1 = {false};
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                Ui.post(() -> {
                    HomeKeyService k = HomeKeyService.inst;
                    done1[0] = action != 0 && k != null && k.performGlobalAction(action);
                    if (!done1[0] && action == 2) {
                        ctx.startActivity(new android.content.Intent(ctx, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                        done1[0] = true;
                    }
                    done.countDown();
                });
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
                send(s, 200, "application/json", new JSONObject().put("ok", done1[0]).toString().getBytes());
                return;
            }
            case "/api/media": {
                String a = String.valueOf(p.get("a"));
                String how = "ok";
                if ("seek".equals(a)) how = Media.seek(ctx, (long) num(p.get("d")));
                else if ("playpause".equals(a)) Media.playPause(ctx);
                send(s, 200, "application/json", Media.now(ctx).put("via", how).toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/tabs": {
                if (Apps.all.isEmpty()) Apps.load(ctx);
                JSONArray tabs = new JSONArray();
                for (String t : P.tabs()) if (!"APPS".equals(t)) tabs.put(t);
                JSONObject out = new JSONObject().put("tabs", tabs).put("profile", P.profile());
                String name = p.get("name");
                if (name != null) {
                    JSONArray in = new JSONArray(), rest = new JSONArray();
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (Apps.App a : Apps.forTab(P, name)) { in.put(new JSONObject().put("pkg", a.pkg).put("label", a.label)); seen.add(a.pkg); }
                    for (Apps.App a : Apps.all) if (!seen.contains(a.pkg)) rest.put(new JSONObject().put("pkg", a.pkg).put("label", a.label));
                    out.put("apps", in).put("others", rest);
                }
                send(s, 200, "application/json", out.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/tab/order": {
                // body: comma-separated packages in the new order; anything left out is removed from the tab
                String name = String.valueOf(p.get("name"));
                if (!P.tabs().contains(name) || "APPS".equals(name)) { send(s, 400, "application/json", "{\"error\":\"tab\"}".getBytes()); return; }
                if (Apps.all.isEmpty()) Apps.load(ctx);
                java.util.List<String> order = new java.util.ArrayList<>();
                for (String pk : text.split(",")) if (Apps.byPkg.containsKey(pk.trim()) && !order.contains(pk.trim())) order.add(pk.trim());
                java.util.List<String> rm = new java.util.ArrayList<>();
                for (Apps.App a : Apps.forTab(P, name)) if (!order.contains(a.pkg)) rm.add(a.pkg);
                for (String old : P.list("rm." + name)) if (!order.contains(old) && !rm.contains(old)) rm.add(old);
                P.setList("order." + name, order);
                P.setList("rm." + name, rm);
                Ui.post(() -> { if (MainActivity.live != null) MainActivity.live.setTab(MainActivity.live.tab, true); });
                break;
            }
            case "/api/cast/quality": {
                Prefs.get(ctx).put("castHq", "hq".equals(p.get("q")));
                ScreenCast.restart(); // next frame request reopens the display at the new size
                break;
            }
            case "/api/state":
                send(s, 200, "application/json", state().toString().getBytes(StandardCharsets.UTF_8));
                return;
            case "/api/devices": {
                JSONArray out = new JSONArray(), d = devices();
                for (int i = 0; i < d.length(); i++) {
                    org.json.JSONObject o = d.optJSONObject(i);
                    out.put(new JSONObject().put("id", o.optString("h").substring(0, 12)).put("name", o.optString("name")).put("at", o.optLong("at")));
                }
                send(s, 200, "application/json", out.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/remote/pin": { // set the fixed PIN and switch the phone page to PIN mode (from a trusted phone)
                String pin = text.trim();
                if (!pin.matches("\\d{4,8}")) { send(s, 400, "application/json", "{\"error\":\"4 to 8 digits\"}".getBytes(StandardCharsets.UTF_8)); return; }
                P.setSecret("remotePin", pin);
                P.put("remoteMode", "pin");
                break;
            }
            case "/api/devices/revoke":
                revokeDevice("self".equals(p.get("id")) ? sha256(sessionToken.get()) : p.get("id"));
                break;
            case "/api/nav": {
                String k = p.get("k");
                Ui.post(() -> {
                    if (HomeKeyService.inst != null && "back".equals(k)) HomeKeyService.inst.performGlobalAction(1);
                    else if ("home".equals(k) || HomeKeyService.inst == null) {
                        ctx.startActivity(new android.content.Intent(ctx, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    }
                });
                break;
            }
            case "/api/settings": {
                Map<String, String> f = parse(text);
                String err = null;
                String claude = f.get("claude"), pin = f.get("pin");
                if (claude != null && !claude.trim().isEmpty()) {
                    claude = claude.trim();
                    if (!claude.matches("sk-ant-[A-Za-z0-9_\\-]{20,200}")) err = "Invalid Claude key";
                    else P.setSecret("claude", claude);
                }
                if (pin != null && !pin.trim().isEmpty()) {
                    if (!pin.trim().matches("\\d{4,8}")) err = "PIN must be 4 to 8 digits";
                    else P.setSecret("pin", pin.trim());
                }
                for (String k : new String[]{"lat", "lon", "region", "model", "voiceLang"}) {
                    String v = f.get(k);
                    if (v != null && !v.trim().isEmpty() && v.trim().matches("[A-Za-z0-9.\\-]{1,40}")) P.put(k, v.trim());
                }
                if ("1".equals(f.get("clearKeys"))) { P.setSecret("claude", ""); }
                if (err != null) { send(s, 400, "application/json", new JSONObject().put("error", err).toString().getBytes(StandardCharsets.UTF_8)); return; }
                break;
            }
            case "/api/photo": {
                if (!"POST".equals(method) || body.length == 0) { send(s, 400, "text/plain", "no data".getBytes()); return; }
                File dir = new File(ctx.getFilesDir(), "photos");
                dir.mkdirs();
                try (FileOutputStream fo = new FileOutputStream(new File(dir, System.currentTimeMillis() + ".jpg"))) { fo.write(body); }
                break;
            }
            case "/api/adhan": { // the owner's adhan recording (mp3 / m4a / ogg / wav), replaces the old one
                if (!"POST".equals(method) || body.length < 1024) { send(s, 400, "application/json", "{\"error\":\"no audio\"}".getBytes()); return; }
                File tmp = new File(ctx.getFilesDir(), "adhan.part");
                try (FileOutputStream fo = new FileOutputStream(tmp)) { fo.write(body); }
                android.media.MediaMetadataRetriever mr = new android.media.MediaMetadataRetriever();
                long ms = 0;
                try { mr.setDataSource(tmp.getPath()); ms = Long.parseLong(mr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)); }
                catch (Exception e) { ms = 0; } finally { mr.release(); }
                if (ms < 3000) { tmp.delete(); send(s, 400, "application/json", "{\"error\":\"That file isn't audio\"}".getBytes(StandardCharsets.UTF_8)); return; }
                tmp.renameTo(new File(ctx.getFilesDir(), "adhan.audio"));
                Adhan.schedule(ctx);
                ok.put("seconds", ms / 1000);
                break;
            }
            case "/api/ram": { // RAM cleaner status; ?clean=1 runs it now and waits for the result
                if ("1".equals(p.get("clean"))) {
                    RamCleaner.check(ctx, true);
                    for (int i = 0; i < 60 && !RamCleaner.idle(); i++) Thread.sleep(250);
                }
                long[] m = RamCleaner.memory();
                JSONObject r = new JSONObject().put("used", RamCleaner.usedPercent()).put("availMb", m[1]).put("totalMb", m[0])
                        .put("auto", RamCleaner.enabled(P)).put("high", RamCleaner.high(P)).put("low", RamCleaner.low(P))
                        .put("log", new JSONArray(P.str("ramLog", "[]")));
                JSONArray order = new JSONArray();
                for (String k : RamCleaner.candidates(ctx)) order.put(k);
                r.put("order", order);
                send(s, 200, "application/json", r.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/radio": { // on | off | station=N (plays it); answers the state
                String b = new String(body, StandardCharsets.UTF_8).trim();
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                Ui.post(() -> {
                    try {
                        if (b.startsWith("station=")) QuranRadio.play(ctx, Integer.parseInt(b.substring(8)));
                        else if ("on".equals(b) && !QuranRadio.on()) QuranRadio.play(ctx, QuranRadio.station(ctx));
                        else if ("off".equals(b)) QuranRadio.stop();
                    } catch (Exception ignored) { }
                    done.countDown();
                });
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
                JSONObject r = new JSONObject().put("on", QuranRadio.on()).put("connecting", QuranRadio.connecting())
                        .put("station", QuranRadio.station(ctx)).put("name", QuranRadio.name(ctx));
                JSONArray st = new JSONArray();
                for (String[] x : QuranRadio.STATIONS) st.put(x[0]);
                r.put("stations", st);
                send(s, 200, "application/json", r.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/buttons": { // remote buttons: id=menu&press=..&hold=.. sets; answers every button's press / hold
                Map<String, String> f = parse(text);
                String id = f.get("id"), acts = "(default|home|control|playpause|radio|standby|settings|assistant|recents|sleep|app:[A-Za-z0-9_.]+)";
                if (id != null) {
                    if (f.get("press") != null && f.get("press").matches(acts)) Keys.setPress(P, id, f.get("press"));
                    if (f.get("hold") != null && f.get("hold").matches(acts)) P.put("hold." + id, f.get("hold"));
                }
                JSONArray l = new JSONArray();
                for (Object[] b : Keys.BUTTONS) {
                    String bid = (String) b[0];
                    l.put(new JSONObject().put("id", bid).put("name", b[1]).put("known", Keys.codes(ctx, bid, (int[]) b[2]).length > 0)
                            .put("press", Keys.press(P, bid)).put("hold", Keys.hold(P, bid)));
                }
                send(s, 200, "application/json", l.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/resume": { // Continue Watching, as the TV shows it
                JSONArray l = new JSONArray();
                for (Resume.Entry e : Resume.list(ctx))
                    l.put(new JSONObject().put("app", Resume.appName(ctx, e.pkg)).put("title", e.title).put("pos", e.pos).put("dur", e.dur)
                            .put("left", Resume.left(e)).put("id", e.mediaId));
                send(s, 200, "application/json", l.toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            case "/api/adhan/test":
                Ui.post(() -> { long[] n = Adhan.nextPrayer(P, 0); String m = Adhan.mode(ctx); Adhan.show(ctx, n == null ? 4 : (int) n[0], "off".equals(m) ? "banner" : m); });
                break;
            case "/api/adhan/clear":
                new File(ctx.getFilesDir(), "adhan.audio").delete();
                if ("full".equals(P.str("adhanMode", ""))) P.put("adhanMode", "banner");
                Adhan.schedule(ctx);
                break;
            case "/api/photos/clear": {
                File[] fs = new File(ctx.getFilesDir(), "photos").listFiles();
                if (fs != null) for (File f : fs) f.delete();
                break;
            }
            default:
                send(s, 404, "text/plain", "not found".getBytes());
                return;
        }
        send(s, 200, "application/json", ok.toString().getBytes());
    }

    // ---------------- pairing & sessions ----------------
    // A 6-digit one-time code is shown on the TV for 10 minutes. Five wrong tries lock pairing for
    // 10 minutes and burn the code. A correct code is exchanged for a random 128-bit session token,
    // sent only in the X-Token header (a custom header also blocks cross-site requests), which
    // expires after 30 idle minutes. At most 3 sessions live at once.
    private static final long CODE_TTL = 10 * 60_000L, LOCK = 10 * 60_000L, IDLE = 30 * 60_000L;
    private static final java.security.SecureRandom RNG = new java.security.SecureRandom();
    private static final ThreadLocal<String> sessionToken = new ThreadLocal<>();
    private static final java.util.LinkedHashMap<String, Long> sessions = new java.util.LinkedHashMap<>();
    private static String code;
    private static long codeUntil, lockedUntil;
    private static int failures;

    /** Called when the user opens the phone-remote screen on the TV. */
    static synchronized String newCode() {
        if (System.currentTimeMillis() < lockedUntil) return null;
        code = String.format("%06d", RNG.nextInt(1_000_000));
        codeUntil = System.currentTimeMillis() + CODE_TTL;
        failures = 0;
        return code;
    }

    static synchronized long lockedFor() { return Math.max(0, lockedUntil - System.currentTimeMillis()); }

    /** Ends every phone session (Control Center "Lock phone page"). */
    static synchronized void revokeAll() { sessions.clear(); code = null; }

    private static synchronized void pair(Socket s, String body) throws Exception {
        Map<String, String> f = body.contains("=") ? parse(body) : new HashMap<>();
        String given = body.contains("=") ? String.valueOf(f.get("code")).trim() : body;
        boolean trust = "1".equals(f.get("trust"));
        String devName = f.containsKey("name") ? f.get("name").replaceAll("[^\\p{L}\\p{N} ._-]", "").trim() : "iPhone";
        if (devName.isEmpty() || devName.length() > 30) devName = "iPhone";
        long now = System.currentTimeMillis();
        if (now < lockedUntil) { send(s, 429, "application/json", "{\"error\":\"locked\"}".getBytes()); return; }
        boolean ok = "pin".equals(mode())
                ? Prefs.get(ctx).hasSecret("remotePin") && constantEq(Prefs.get(ctx).secret("remotePin"), given)
                : code != null && now < codeUntil && constantEq(code, given);
        if ("pin".equals(mode()) && ok) trust = true; // a fixed PIN is entered once per device
        if (!ok) {
            if (++failures >= 5) { lockedUntil = now + LOCK; code = null; failures = 0; }
            send(s, 403, "application/json", "{\"error\":\"bad code\"}".getBytes());
            return;
        }
        if (!"pin".equals(mode())) code = null; // one-time code
        if (trust) {
            // long-lived token for the iPhone home-screen app and Siri Shortcuts; only its hash is stored
            String tok = randomHex(32);
            JSONArray d = devices();
            d.put(new JSONObject().put("h", sha256(tok)).put("name", devName).put("at", now));
            while (d.length() > 5) d.remove(0);
            Prefs.get(ctx).put("devices", d.toString());
            send(s, 200, "application/json", new JSONObject().put("token", tok).put("device", true).toString().getBytes());
            return;
        }
        String t = randomHex(16);
        sessions.put(t, now);
        while (sessions.size() > 3) sessions.remove(sessions.keySet().iterator().next());
        send(s, 200, "application/json", new JSONObject().put("token", t).toString().getBytes());
    }

    /** Remote key: D-pad/OK/Menu drive Glass TV while it is in front; Back/Home also work over other apps. */
    private static String key(String k) {
        MainActivity a = MainActivity.live;
        int code;
        switch (k) {
            case "up": code = android.view.KeyEvent.KEYCODE_DPAD_UP; break;
            case "down": code = android.view.KeyEvent.KEYCODE_DPAD_DOWN; break;
            case "left": code = android.view.KeyEvent.KEYCODE_DPAD_LEFT; break;
            case "right": code = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; break;
            case "ok": code = android.view.KeyEvent.KEYCODE_DPAD_CENTER; break;
            case "ok_long":
                if (a == null || !MainActivity.inFront || AdbBridge.ready) {
                    String sc = bridge("l " + android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                    if (a != null && MainActivity.inFront && "app".equals(sc)) return "launcher";
                    if (a == null || !MainActivity.inFront) return sc;
                }
                a.injectLongPress(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                return "launcher";
            case "menu": code = android.view.KeyEvent.KEYCODE_MENU; break;
            case "back_long": // TV browsers open their address/tool bar on a held Back
                if (a != null && MainActivity.inFront) { a.injectLongPress(android.view.KeyEvent.KEYCODE_BACK); return "launcher"; }
                return bridge("l " + android.view.KeyEvent.KEYCODE_BACK);
            case "back":
                if (a != null && MainActivity.inFront) { a.injectKey(android.view.KeyEvent.KEYCODE_BACK); return "launcher"; }
                if (HomeKeyService.inst != null && HomeKeyService.inst.performGlobalAction(1)) return "global";
                return "unavailable";
            case "home":
                if (HomeKeyService.inst != null && HomeKeyService.inst.performGlobalAction(2)) return "global";
                ctx.startActivity(new android.content.Intent(ctx, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                return "global";
            default: return "unknown";
        }
        if (a == null || !MainActivity.inFront) return bridge("k " + code);
        // in the launcher too: real system keys behave exactly like the physical remote (focus, long press, menus)
        if (AdbBridge.ready && AdbBridge.send(ctx, "k " + code)) return "launcher";
        AdbBridge.start(ctx); // ready for the next key; this one takes the in-app path
        a.injectKey(code);
        return "launcher";
    }

    /** Keys for other apps go through the ADB bridge; "approve" while the TV asks to allow it once. */
    /**
     * Trackpad WebSocket: the phone keeps one connection open and sends "k right", "k ok", "k ok_long"...
     * Keys run in order on the UI thread with no per-key connection; the scope ("launcher", "app",
     * "approve", "connecting") comes back only when it changes.
     */
    /** Open trackpad sockets, so the TV can tell the phone things on its own ("e 1": a text field took focus). */
    private static final java.util.Set<OutputStream> controls = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    static void push(String line) {
        OutputStream[] all;
        synchronized (controls) { all = controls.toArray(new OutputStream[0]); }
        if (all.length == 0) return;
        Ui.io.execute(() -> {
            for (OutputStream o : all) {
                try { synchronized (o) { wsSend(o, 0x81, line.getBytes(StandardCharsets.UTF_8)); } } catch (Exception e) { controls.remove(o); }
            }
        });
    }

    private static void socket(Socket sock, InputStream in, String key, String tok, boolean cast) throws Exception {
        if (key.isEmpty() || !validToken(tok)) { send(sock, 401, "application/json", "{\"error\":\"pair\"}".getBytes()); return; }
        String accept = android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)), android.util.Base64.NO_WRAP);
        OutputStream o = sock.getOutputStream();
        o.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        o.flush();
        sock.setTcpNoDelay(true);
        sock.setSoTimeout(0);
        if (cast) { castLoop(o); return; }
        String[] last = {""};
        controls.add(o);
        try { synchronized (o) { wsSend(o, 0x81, ("e " + (HomeKeyService.editing ? 1 : 0)).getBytes(StandardCharsets.UTF_8));
            wsSend(o, 0x81, ("b " + (!MainActivity.inFront && Browsers.is(ctx, HomeKeyService.frontPkg) ? 1 : 0)).getBytes(StandardCharsets.UTF_8)); } } catch (Exception ignored) { }
        try { control(in, o, last); } finally { controls.remove(o); }
    }

    private static void control(InputStream in, OutputStream o, String[] last) throws Exception {
        while (true) {
            int b0 = in.read(), b1 = in.read();
            if (b0 < 0 || b1 < 0) return;
            int op = b0 & 0x0f;
            long len = b1 & 0x7f;
            if (len == 126) len = (in.read() << 8) | in.read();
            else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
            if (len > 4096) return;
            byte[] mask = new byte[4];
            if ((b1 & 0x80) != 0) for (int i = 0; i < 4; i++) mask[i] = (byte) in.read();
            byte[] data = new byte[(int) len];
            int off = 0;
            while (off < len) { int n = in.read(data, off, (int) len - off); if (n < 0) return; off += n; }
            for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
            if (op == 8) { try { synchronized (o) { wsSend(o, 0x88, new byte[0]); } } catch (Exception ignored) { } return; } // close handshake
            if (op == 9) { synchronized (o) { wsSend(o, 0x8A, data); } continue; } // ping -> pong
            if (op != 1) continue;
            String msg = new String(data, StandardCharsets.UTF_8);
            // mouse pointer (browsers): "m dx dy", "c", "w ticks" go straight to the Injector, no UI thread
            if (msg.startsWith("m ") || msg.equals("c") || msg.startsWith("w ") || msg.startsWith("s ") || msg.startsWith("f ")) {
                String[] a = msg.trim().split(" ");
                Ui.post(() -> {
                    HomeKeyService k = HomeKeyService.inst;
                    if (k == null) return;
                    try {
                        if ("c".equals(a[0])) k.click();
                        else if ("s".equals(a[0]) && a.length > 1) k.scroll(Float.parseFloat(a[1]));
                        else if ("f".equals(a[0])) k.scrollEnd(a.length > 1 ? Float.parseFloat(a[1]) : 0);
                        else if ("w".equals(a[0]) && a.length > 1) k.wheel(Integer.parseInt(a[1]));
                        else if (a.length > 2) k.pointer(Float.parseFloat(a[1]), Float.parseFloat(a[2]));
                    } catch (Exception ignored) { }
                });
                continue;
            }
            if (!msg.startsWith("k ")) continue;
            String k = msg.substring(2).trim();
            Ui.post(() -> {
                // "+browser" while a web browser is in front: the phone trackpad moves in smaller steps there
                String sc = key(k) + (!MainActivity.inFront && Browsers.is(ctx, HomeKeyService.frontPkg) ? "+browser" : "");
                if (!sc.equals(last[0])) {
                    last[0] = sc;
                    Ui.io.execute(() -> { try { synchronized (o) { wsSend(o, 0x81, ("s " + sc).getBytes(StandardCharsets.UTF_8)); } } catch (Exception ignored) { } });
                }
            });
        }
    }

    /**
     * Live screen over one WebSocket: each new frame is pushed the moment it is captured (binary message),
     * instead of one HTTP request per frame. Status lines ("s permission", "s starting", "s disabled") and a
     * keep-alive ("p") are text. Ends when the phone goes away (the write fails).
     */
    private static void castLoop(OutputStream o) throws Exception {
        Prefs P = Prefs.get(ctx);
        long seq = 0;
        while (true) {
            if (!P.bool("castEnabled", true)) { wsFrame(o, 0x81, "s disabled".getBytes(StandardCharsets.UTF_8)); Thread.sleep(3000); continue; }
            String st = ScreenCast.ensure(ctx);
            if (!"live".equals(st)) { wsFrame(o, 0x81, ("s " + st).getBytes(StandardCharsets.UTF_8)); Thread.sleep(700); continue; }
            Object[] f = ScreenCast.next(seq, 1500);
            byte[] jpg = (byte[]) f[0];
            long s2 = (Long) f[1];
            if (jpg == null || s2 == seq) { wsFrame(o, 0x81, "p".getBytes(StandardCharsets.UTF_8)); continue; } // nothing new: keep-alive
            seq = s2;
            wsFrame(o, 0x82, jpg);
        }
    }

    /** One unmasked WebSocket frame with the full length encoding (frames are tens of KB). */
    private static void wsFrame(OutputStream o, int head, byte[] data) throws Exception {
        synchronized (o) {
            o.write(head);
            int n = data.length;
            if (n < 126) o.write(n);
            else if (n < 65536) { o.write(126); o.write(n >>> 8); o.write(n & 0xff); }
            else { o.write(127); for (int i = 7; i >= 0; i--) o.write(i >= 4 ? 0 : (n >>> (8 * i)) & 0xff); }
            o.write(data);
            o.flush();
        }
    }

    private static void wsSend(OutputStream o, int head, byte[] data) throws Exception {
        synchronized (o) {
            o.write(head);
            o.write(data.length); // short control/status messages only (< 126 bytes)
            o.write(data);
            o.flush();
        }
    }

    private static String bridge(String line) {
        if (AdbBridge.send(ctx, line)) return "app";
        return AdbBridge.waitingUser ? "approve" : "connecting";
    }

    private static JSONObject state() throws Exception {
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        Prefs P = Prefs.get(ctx);
        long left = ControlCenter.sleepMinutes == 0 ? 0 : Math.max(0, (ControlCenter.sleepAt - System.currentTimeMillis()) / 60000 + 1);
        String fp = MainActivity.inFront ? ctx.getPackageName() : Media.activePkg(ctx);
        if (fp.isEmpty() && !MainActivity.inFront) fp = HomeKeyService.front();
        Apps.App fa = Apps.byPkg.get(fp);
        String appName = MainActivity.inFront ? "Glass TV" : fa != null ? fa.label : label(fp);
        return new JSONObject().put("front", MainActivity.inFront).put("app", appName)
                .put("vol", VolumeHud.percent(ctx)).put("max", 100) // same 5% steps as the TV
                .put("muted", am.isStreamMute(android.media.AudioManager.STREAM_MUSIC))
                .put("sleep", left).put("profile", P.profile()).put("homeKey", HomeKeyService.inst != null)
                .put("bridge", AdbBridge.ready ? "ready" : AdbBridge.waitingUser ? "approve" : "off")
                .put("adhan", Adhan.recording(ctx) != null).put("adhanMode", Adhan.mode(ctx))
                .put("assistant", P.hasSecret("claude")).put("media", Media.now(ctx)).put("cast", P.bool("castEnabled", true)).put("device", isDevice(String.valueOf(sessionToken.get())))
                .put("ip", ip(ctx)).put("editing", HomeKeyService.editing)
                .put("browser", !MainActivity.inFront && Browsers.is(ctx, fp));
    }

    /** App name straight from the package manager (the launcher's app list may not be loaded yet). */
    private static String label(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) { return ""; }
    }

    private static final Map<String, byte[]> assets = new HashMap<>();

    private static synchronized byte[] asset(String name) {
        byte[] b = assets.get(name);
        if (b == null) {
            try (InputStream in = ctx.getAssets().open(name)) { b = Net.readAll(in); } catch (Exception e) { b = "missing".getBytes(); }
            assets.put(name, b);
        }
        return b;
    }

    private static final Map<String, byte[]> appIcons = new HashMap<>();

    private static synchronized byte[] appIcon(String pkg) {
        if (appIcons.containsKey(pkg)) return appIcons.get(pkg);
        Apps.App a = Apps.byPkg.get(pkg);
        byte[] out = null;
        if (a != null && (a.icon != null || a.banner != null)) {
            android.graphics.Bitmap b = Apps.render(a.icon != null ? a.icon : a.banner, 128, 128);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bo);
            out = bo.toByteArray();
        }
        appIcons.put(pkg, out);
        return out;
    }

    private static byte[] iconPng;

    /** Home-screen icon for the iPhone web app, drawn once. */
    private static synchronized byte[] icon() {
        if (iconPng != null) return iconPng;
        int n = 180;
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, n, n, 0xFF1E3C72, 0xFFF2994A, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, n, n, p);
        p.setShader(null);
        p.setColor(0x59FFFFFF);
        c.drawRoundRect(new android.graphics.RectF(40, 62, 140, 118), 28, 28, p);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(0xD9FFFFFF);
        c.drawRoundRect(new android.graphics.RectF(40, 62, 140, 118), 28, 28, p);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bo);
        return iconPng = bo.toByteArray();
    }

    static JSONArray devices() {
        try { return new JSONArray(Prefs.get(ctx).str("devices", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** Settings / phone page: forget one trusted device, or all of them (id null). */
    static synchronized void revokeDevice(String hashPrefix) {
        JSONArray d = devices(), keep = new JSONArray();
        for (int i = 0; i < d.length(); i++) {
            org.json.JSONObject o = d.optJSONObject(i);
            if (hashPrefix != null && o != null && !o.optString("h").startsWith(hashPrefix)) keep.put(o);
        }
        Prefs.get(ctx).put("devices", keep.toString());
    }

    private static boolean isDevice(String t) {
        String h = sha256(t);
        JSONArray d = devices();
        for (int i = 0; i < d.length(); i++) if (constantEq(d.optJSONObject(i).optString("h"), h)) return true;
        return false;
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        RNG.nextBytes(b);
        StringBuilder t = new StringBuilder();
        for (byte x : b) t.append(String.format("%02x", x));
        return t.toString();
    }

    private static String sha256(String s) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder t = new StringBuilder();
            for (byte x : h) t.append(String.format("%02x", x));
            return t.toString();
        } catch (Exception e) { return ""; }
    }

    /** "open": any device on the home network, no code. "pin": fixed PIN once per device. "code": one-time code on the TV. */
    static String mode() { return Prefs.get(ctx).str("remoteMode", "code"); }

    private static synchronized boolean validToken(String t) {
        if ("open".equals(mode())) return true; // LAN-only and Host checks still apply in handle()
        if (t == null || t.isEmpty()) return false;
        if (t.length() == 64 && isDevice(t)) return true;
        Long last = sessions.get(t);
        long now = System.currentTimeMillis();
        if (last == null || now - last > IDLE) { sessions.remove(t); return false; }
        sessions.put(t, now);
        return true;
    }

    private static boolean constantEq(String a, String b) {
        return java.security.MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isPrivate(InetAddress a) {
        return a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress();
    }

    private static float num(String v) { try { return Float.parseFloat(v); } catch (Exception e) { return 0f; } }

    private static void sendFrame(Socket s, byte[] jpg, long seq) throws Exception {
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: " + jpg.length
                + "\r\nX-Seq: " + seq + "\r\nX-Fps: " + ScreenCast.fps + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        o.write(jpg);
        o.flush();
    }

    private static Map<String, String> parse(String q) {
        Map<String, String> m = new HashMap<>();
        if (q == null || q.isEmpty()) return m;
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            try {
                if (i > 0) m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return m;
    }

    private static String line(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) break;
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private static void send(Socket s, int code, String type, byte[] body) throws Exception {
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 " + code + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer"
                + "\r\nContent-Security-Policy: default-src 'self'; script-src 'unsafe-inline'; connect-src 'self' ws:; style-src 'unsafe-inline'; img-src 'self' data: blob:; manifest-src 'self'; frame-ancestors 'none'"
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(body);
        o.flush();
    }

}
