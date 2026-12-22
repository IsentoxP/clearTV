package tv.cleartv.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Options › Weather: the weather at the place set in home.conf ({@link #LAT}, {@link #LON}) from
 * Open-Meteo (free, no key, no account), under the clock. Without a place nothing is fetched and
 * the line stays hidden; the place is rounded to about a kilometre before it leaves the TV. Fetched at most every {@link #EVERY_MS} and only while the home screen is in front;
 * the last answer is kept, so a TV without a network shows that one, or nothing once it is
 * older than {@link #STALE_MS}. Nothing here may block the UI thread. The same request brings
 * the days for the forecast window ({@link Forecast}).
 */
final class Weather {
    /** home.conf keys of the place, in decimal degrees (e.g. {@code weather.lat=52.52}). */
    static final String LAT = "weather.lat", LON = "weather.lon", PLACE = "weather.place";
    static final String HOST = "https://api.open-meteo.com/v1/forecast";
    static final String GEO_HOST = "https://geocoding-api.open-meteo.com/v1/search";
    /** Today and the next three days. */
    static final int DAYS = 4;

    /** Rounds a coordinate to ~1 km (two decimals), matching what leaves the TV. */
    static String coord(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    /** One place returned by Open-Meteo's Geocoding API (Options › Weather location). */
    static final class Place {
        final String name, region, country, countryCode;
        final double lat, lon;

        Place(String name, String region, String country, String countryCode, double lat, double lon) {
            this.name = name;
            this.region = region;
            this.country = country;
            this.countryCode = countryCode;
            this.lat = lat;
            this.lon = lon;
        }

        /** Full line for the picker sheet, e.g. "Munich, Bavaria, Germany". */
        String label() {
            StringBuilder b = new StringBuilder(name);
            if (!region.isEmpty() && !region.equalsIgnoreCase(name)) b.append(", ").append(region);
            if (!country.isEmpty() && !country.equalsIgnoreCase(name) && !country.equalsIgnoreCase(region)) {
                b.append(", ").append(country);
            }
            return b.toString();
        }

        /** Short label saved in home.conf (weather.place), e.g. "Munich, DE". */
        String shortName() {
            if (!countryCode.isEmpty()) return name + ", " + countryCode;
            if (!country.isEmpty() && !country.equalsIgnoreCase(name)) return name + ", " + country;
            return name;
        }
    }

    /**
     * The request for a place, or null when there is no valid place (then nothing is fetched).
     * Two decimals: about a kilometre, enough for the weather and no closer to a front door.
     */
    static String url(String lat, String lon) {
        Double la = degrees(lat, 90), lo = degrees(lon, 180);
        if (la == null || lo == null) return null;
        return HOST + String.format(java.util.Locale.ROOT, "?latitude=%.2f&longitude=%.2f", la, lo)
                + "&current=temperature_2m,weather_code,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=" + DAYS;
    }

    /** The request for the place and the unit in {@code cfg}; the unit is part of the address, so
     * an answer kept in the other unit is never shown. */
    static String url(Config cfg) {
        String url = url(cfg.get(LAT, null), cfg.get(LON, null));
        return url != null && fahrenheit(cfg.get(Config.WEATHER_UNIT)) ? url + "&temperature_unit=fahrenheit" : url;
    }

    /** Regions that give the weather in Fahrenheit. */
    private static final List<String> FAHRENHEIT = java.util.Arrays.asList(
            "US", "PR", "GU", "VI", "AS", "MP", "UM", "BS", "BZ", "KY", "LR", "PW", "FM", "MH");

    private static boolean fahrenheit(String unit) {
        return "f".equals(unit) || "auto".equals(unit) && FAHRENHEIT.contains(Locale.getDefault().getCountry());
    }

    private static Double degrees(String s, double max) {
        if (s == null) return null;
        try {
            double v = Double.parseDouble(s.trim().replace(',', '.'));
            return Double.isNaN(v) || Math.abs(v) > max ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }
    static final long EVERY_MS = 30 * 60_000L;
    /** After a failed fetch: try again sooner than the regular half hour, but not every minute. */
    static final long RETRY_MS = 5 * 60_000L;
    /** Older than this, the last answer is no longer shown. */
    static final long STALE_MS = 6 * 3600_000L;
    static final int TIMEOUT_MS = 8000;
    private static final int MAX_BYTES = 32 * 1024;

    static final int CLEAR = 0, PARTLY = 1, CLOUDY = 2, FOG = 3, RAIN = 4, SNOW = 5, STORM = 6;

    /** One day of the forecast: date as yyyymmdd, WMO code, high and low, rain chance (-1: none). */
    static final class Day {
        final int date, code, max, min, rain;

        Day(int date, int code, int max, int min, int rain) {
            this.date = date;
            this.code = code;
            this.max = max;
            this.min = min;
            this.rain = rain;
        }

        String encode() {
            return date + ":" + code + ":" + max + ":" + min + ":" + rain;
        }

        static Day decode(String s) {
            String[] p = s.split(":");
            if (p.length != 5) return null;
            try {
                return new Day(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                        Integer.parseInt(p[3]), Integer.parseInt(p[4]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** One answer: whole degrees in the unit asked for, the WMO weather code, when it was fetched, the days. */
    static final class Now {
        final int temp, code, max, min;
        final boolean day;
        final long at;
        /** Today first; empty for an answer saved by version 2.0. */
        final Day[] days;

        Now(int temp, int code, boolean day, int max, int min, long at, Day[] days) {
            this.temp = temp;
            this.code = code;
            this.day = day;
            this.max = max;
            this.min = min;
            this.at = at;
            this.days = days;
        }

        String encode() {
            StringBuilder b = new StringBuilder();
            b.append(temp).append(',').append(code).append(',').append(day ? 1 : 0).append(',')
                    .append(max).append(',').append(min).append(',').append(at);
            for (Day d : days) b.append(';').append(d.encode());
            return b.toString();
        }

        static Now decode(String s) {
            if (s == null) return null;
            String[] parts = s.split(";");
            String[] p = parts[0].split(",");
            if (p.length != 6) return null;
            List<Day> days = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                Day d = Day.decode(parts[i]);
                if (d != null) days.add(d);
            }
            try {
                return new Now(Integer.parseInt(p[0]), Integer.parseInt(p[1]), "1".equals(p[2]),
                        Integer.parseInt(p[3]), Integer.parseInt(p[4]), Long.parseLong(p[5]),
                        days.toArray(new Day[0]));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        boolean fresh(long now) {
            return now - at < STALE_MS && at - now < STALE_MS;
        }

        /** The days from {@code today} (yyyymmdd) on, at most {@link #DAYS}. */
        List<Day> from(int today) {
            List<Day> out = new ArrayList<>();
            for (Day d : days) if (d.date >= today && out.size() < DAYS) out.add(d);
            return out;
        }
    }

    private Weather() {}

    /** The answer of {@link #url}, or null when anything the screen needs is missing. */
    static Now parse(String json, long at) {
        if (json == null) return null;
        String current = section(json, "current");
        String daily = section(json, "daily");
        Double temp = number(current, "temperature_2m");
        Double code = number(current, "weather_code");
        if (temp == null || code == null) return null;
        Double day = number(current, "is_day");
        Double max = number(daily, "temperature_2m_max");
        Double min = number(daily, "temperature_2m_min");
        int t = round(temp);
        return new Now(t, (int) Math.round(code), day == null || day != 0,
                max == null ? t : round(max), min == null ? t : round(min), at, days(daily));
    }

    /** The daily arrays as days; a day without date, code, high or low is left out. */
    static Day[] days(String daily) {
        String[] dates = array(daily, "time"), codes = array(daily, "weather_code");
        String[] maxs = array(daily, "temperature_2m_max"), mins = array(daily, "temperature_2m_min");
        String[] rains = array(daily, "precipitation_probability_max");
        List<Day> out = new ArrayList<>();
        if (dates == null || codes == null || maxs == null || mins == null) return new Day[0];
        for (int i = 0; i < dates.length && i < DAYS; i++) {
            int date = date(dates[i]);
            Double c = i < codes.length ? value(codes[i]) : null;
            Double hi = i < maxs.length ? value(maxs[i]) : null;
            Double lo = i < mins.length ? value(mins[i]) : null;
            Double r = rains != null && i < rains.length ? value(rains[i]) : null;
            if (date == 0 || c == null || hi == null || lo == null) continue;
            out.add(new Day(date, (int) Math.round(c), round(hi), round(lo),
                    r == null ? -1 : Math.max(0, Math.min(100, round(r)))));
        }
        return out.toArray(new Day[0]);
    }

    /** "2026-12-16" -> 20261216, or 0. */
    static int date(String s) {
        if (s == null || s.length() != 10 || s.charAt(4) != '-' || s.charAt(7) != '-') return 0;
        try {
            return Integer.parseInt(s.substring(0, 4) + s.substring(5, 7) + s.substring(8, 10));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A calendar day as yyyymmdd, in the TV's time zone. */
    static int date(java.util.Calendar c) {
        return c.get(java.util.Calendar.YEAR) * 10000 + (c.get(java.util.Calendar.MONTH) + 1) * 100
                + c.get(java.util.Calendar.DAY_OF_MONTH);
    }

    private static Double value(String s) {
        try {
            double v = Double.parseDouble(s);
            return Double.isNaN(v) || Double.isInfinite(v) ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The items of the array after {@code "key":}, quotes taken off; null if there is none. */
    static String[] array(String obj, String key) {
        if (obj == null) return null;
        int i = obj.indexOf("\"" + key + "\":");
        if (i < 0) return null;
        int open = obj.indexOf('[', i), close = open < 0 ? -1 : obj.indexOf(']', open);
        if (open < 0 || close < 0 || obj.substring(i, open).indexOf(',') >= 0) return null;
        String[] items = obj.substring(open + 1, close).split(",");
        for (int k = 0; k < items.length; k++) items[k] = items[k].trim().replace("\"", "");
        return items;
    }

    private static int round(double v) {
        return (int) Math.round(v);
    }

    /** The object after {@code "name":}, braces included; null if there is none. */
    static String section(String json, String name) {
        int i = json.indexOf("\"" + name + "\":{");
        if (i < 0) i = json.indexOf("\"" + name + "\": {");
        if (i < 0) return null;
        int start = json.indexOf('{', i);
        int depth = 0;
        for (int j = start; j < json.length(); j++) {
            char c = json.charAt(j);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return json.substring(start, j + 1);
        }
        return null;
    }

    /** The number after {@code "key":} in {@code obj}, or the first one of an array there. */
    static Double number(String obj, String key) {
        if (obj == null) return null;
        int i = obj.indexOf("\"" + key + "\":");
        if (i < 0) return null;
        int j = i + key.length() + 3;
        while (j < obj.length() && (obj.charAt(j) == ' ' || obj.charAt(j) == '[')) j++;
        int end = j;
        while (end < obj.length() && "+-.0123456789eE".indexOf(obj.charAt(end)) >= 0) end++;
        if (end == j) return null;
        try {
            double v = Double.parseDouble(obj.substring(j, end));
            return Double.isNaN(v) || Double.isInfinite(v) ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** WMO weather code -> one of the pictures. */
    static int kind(int code) {
        if (code <= 1) return CLEAR;
        if (code == 2) return PARTLY;
        if (code == 3) return CLOUDY;
        if (code == 45 || code == 48) return FOG;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return SNOW;
        if (code >= 95) return STORM;
        if (code >= 51 && code <= 67 || code >= 80 && code <= 82) return RAIN;
        return CLOUDY;
    }

    /** "−3°": a real minus sign, never "-0°". */
    static String degrees(int t) {
        return (t < 0 ? "−" + -t : String.valueOf(t)) + "°";
    }

    /**
     * When the next fetch is due (wall clock), for the last answer {@code last} (may be null) and
     * the last failure. An answer from the future (the clock was wrong) counts as none.
     */
    static long due(Now last, long failedAt, long now) {
        long ok = last == null || last.at > now ? 0 : last.at + EVERY_MS;
        long retry = failedAt == 0 || failedAt > now ? 0 : failedAt + RETRY_MS;
        return Math.max(ok, retry);
    }

    // ---- device side ----

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("weather", Context.MODE_PRIVATE);
    }

    /** The saved answer for {@code url}, or null if missing, stale-format, or for another place. */
    static Now load(Context c, String url) {
        if (url == null) return null;
        SharedPreferences p = prefs(c);
        if (!url.equals(p.getString("url", null))) return null;
        Now n = Now.decode(p.getString("now", null));
        return n == null || n.days.length == 0 ? null : n;
    }

    static void save(Context c, String url, Now now) {
        prefs(c).edit().putString("url", url).putString("now", now.encode()).apply();
    }

    /** Blocks for up to twice {@link #TIMEOUT_MS}: call it off the UI thread. */
    static Now fetch(String url) throws IOException {
        String body = httpGet(url, MAX_BYTES);
        Now now = parse(body, System.currentTimeMillis());
        if (now == null) throw new IOException("answer without the current weather");
        return now;
    }

    /** Searches places by city name via Open-Meteo Geocoding API (no key, no account). Off UI thread. */
    static List<Place> search(String query, String language) throws IOException {
        List<Place> out = new ArrayList<>();
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return out;
        StringBuilder u = new StringBuilder(GEO_HOST)
                .append("?name=").append(URLEncoder.encode(q, "UTF-8"))
                .append("&count=8&format=json");
        if (language != null && !language.isEmpty()) {
            u.append("&language=").append(URLEncoder.encode(language, "UTF-8"));
        }
        String body = httpGet(u.toString(), 64 * 1024);
        try {
            JSONObject root = new JSONObject(body);
            JSONArray results = root.optJSONArray("results");
            if (results == null) return out;
            for (int i = 0; i < results.length(); i++) {
                JSONObject o = results.optJSONObject(i);
                if (o == null) continue;
                String name = optText(o, "name");
                double lat = o.optDouble("latitude", Double.NaN);
                double lon = o.optDouble("longitude", Double.NaN);
                if (name.isEmpty() || Double.isNaN(lat) || Double.isNaN(lon)
                        || Math.abs(lat) > 90 || Math.abs(lon) > 180) continue;
                out.add(new Place(name, optText(o, "admin1"),
                        optText(o, "country"), optText(o, "country_code"), lat, lon));
            }
        } catch (JSONException e) {
            throw new IOException("bad geocoding answer", e);
        }
        return out;
    }

    /** Android's JSONObject.optString turns explicit JSON null into the literal string "null". */
    private static String optText(JSONObject o, String key) {
        return o.isNull(key) ? "" : o.optString(key, "").trim();
    }

    static String httpGet(String url, int maxBytes) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        http.setConnectTimeout(TIMEOUT_MS);
        http.setReadTimeout(TIMEOUT_MS);
        http.setUseCaches(false);
        http.setRequestProperty("Accept", "application/json");
        // Android's own names the TV model and its build; that is nobody's business.
        http.setRequestProperty("User-Agent", "clearTV");
        try {
            if (http.getResponseCode() != 200) throw new IOException("HTTP " + http.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try (InputStream in = http.getInputStream()) {
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > maxBytes) throw new IOException("answer too long");
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            http.disconnect();
        }
    }
}
