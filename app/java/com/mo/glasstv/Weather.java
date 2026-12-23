package com.mo.glasstv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Weather from Open-Meteo (no key): current conditions, the next 6 hours and 5 days, plus the
 * place name (BigDataCloud reverse geocoding, no key). Cached 30 minutes.
 */
final class Weather {
    static final class Data {
        String city = "";
        int temp, code, hi, lo, humidity, wind;
        boolean day = true;
        String[] hLabel = new String[6];
        int[] hTemp = new int[6], hCode = new int[6];
        boolean[] hDay = new boolean[6];
        String[] dName = new String[5];
        int[] dMin = new int[5], dMax = new int[5], dCode = new int[5], dRain = new int[5];
        long at;
    }

    static volatile Data data;
    static volatile String line = "";
    private static long fetched;
    private static volatile boolean busy;

    interface Done { void run(String line); }

    static void refresh(Prefs p, Done done) {
        if (System.currentTimeMillis() - fetched < 30 * 60 * 1000L && data != null) { done.run(line); return; }
        if (busy) return;
        busy = true;
        Ui.io.execute(() -> {
            try {
                Data d = fetch(p);
                data = d;
                line = d.temp + "°  " + describe(d.code);
                fetched = System.currentTimeMillis();
            } catch (Exception ignored) {
            } finally { busy = false; }
            Ui.post(() -> done.run(line));
        });
    }

    private static Data fetch(Prefs p) throws Exception {
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + p.lat() + "&longitude=" + p.lon()
                + "&current=temperature_2m,weather_code,relative_humidity_2m,wind_speed_10m,is_day"
                + "&hourly=temperature_2m,weather_code,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=6";
        JSONObject j = new JSONObject(Net.get(url, null));
        Data d = new Data();
        JSONObject cur = j.getJSONObject("current");
        d.temp = (int) Math.round(cur.getDouble("temperature_2m"));
        d.code = cur.getInt("weather_code");
        d.humidity = cur.optInt("relative_humidity_2m");
        d.wind = (int) Math.round(cur.optDouble("wind_speed_10m"));
        d.day = cur.optInt("is_day", 1) == 1;
        String now = cur.getString("time").substring(0, 13); // "2026-10-26T15"
        JSONObject h = j.getJSONObject("hourly");
        JSONArray ht = h.getJSONArray("time"), hv = h.getJSONArray("temperature_2m"), hc = h.getJSONArray("weather_code"), hd = h.optJSONArray("is_day");
        int start = 0;
        for (int i = 0; i < ht.length(); i++) if (ht.getString(i).startsWith(now)) { start = i; break; }
        for (int i = 0; i < 6 && start + i < ht.length(); i++) {
            int hr = Integer.parseInt(ht.getString(start + i).substring(11, 13));
            d.hLabel[i] = i == 0 ? "Now" : (hr % 12 == 0 ? 12 : hr % 12) + (hr < 12 ? "AM" : "PM");
            d.hTemp[i] = (int) Math.round(hv.getDouble(start + i));
            d.hCode[i] = hc.getInt(start + i);
            d.hDay[i] = hd == null || hd.optInt(start + i, 1) == 1;
        }
        JSONObject dy = j.getJSONObject("daily");
        JSONArray dt = dy.getJSONArray("time");
        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        String[] names = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
        for (int i = 0; i < 5 && i < dt.length(); i++) {
            Calendar c = Calendar.getInstance();
            c.setTime(in.parse(dt.getString(i)));
            d.dName[i] = i == 0 ? "Today" : names[c.get(Calendar.DAY_OF_WEEK) - 1];
            d.dMax[i] = (int) Math.round(dy.getJSONArray("temperature_2m_max").getDouble(i));
            d.dMin[i] = (int) Math.round(dy.getJSONArray("temperature_2m_min").getDouble(i));
            d.dCode[i] = dy.getJSONArray("weather_code").getInt(i);
            d.dRain[i] = dy.optJSONArray("precipitation_probability_max") == null ? 0 : dy.getJSONArray("precipitation_probability_max").optInt(i);
        }
        d.hi = d.dMax[0];
        d.lo = d.dMin[0];
        d.city = city(p);
        d.at = System.currentTimeMillis();
        return d;
    }

    /** Place name for the saved coordinates, cached in prefs. */
    private static String city(Prefs p) {
        String key = String.format(Locale.US, "%.2f,%.2f", p.lat(), p.lon());
        if (key.equals(p.str("cityKey", ""))) return p.str("cityName", "");
        try {
            JSONObject j = new JSONObject(Net.get("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=" + p.lat()
                    + "&longitude=" + p.lon() + "&localityLanguage=ar", null));
            String c = j.optString("city", "");
            if (c.isEmpty()) c = j.optString("locality", "");
            p.put("cityName", c);
            p.put("cityKey", key);
            return c;
        } catch (Exception e) { return ""; }
    }

    static String describe(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code <= 48) return "Fog";
        if (code <= 67) return "Rain";
        if (code <= 77) return "Snow";
        if (code <= 82) return "Showers";
        return "Storm";
    }

    static String updated() {
        Data d = data;
        return d == null ? "" : new SimpleDateFormat("h:mm a", Locale.US).format(new Date(d.at));
    }
}
