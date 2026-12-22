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
    /** Hours asked for; the window shows {@link Hours#SHOWN} of them, so an older answer still fills it. */
    static final int HOURS = 24;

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
        return HOST + String.format(Locale.ROOT, "?latitude=%.2f&longitude=%.2f", la, lo)
                + "&current=temperature_2m,weather_code,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + ",sunrise,sunset&hourly=temperature_2m,weather_code,precipitation_probability&forecast_hours=" + HOURS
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

    /**
     * One day of the forecast: date as yyyymmdd, WMO code, high and low, rain chance (-1: none),
     * sunrise and sunset in minutes of the day at the place (-1: none, as in a polar night). */
    static final class Day {
        final int date, code, max, min, rain, rise, set;

        Day(int date, int code, int max, int min, int rain, int rise, int set) {
            this.date = date;
            this.code = code;
            this.max = max;
            this.min = min;
            this.rain = rain;
            this.rise = rise;
            this.set = set;
        }

        String encode() {
            return date + ":" + code + ":" + max + ":" + min + ":" + rain + ":" + rise + ":" + set;
        }

        static Day decode(String s) {
            String[] p = s.split(":");
            if (p.length != 7) return null;
            try {
                return new Day(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                        Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5]), Integer.parseInt(p[6]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** One hour: when it begins, WMO code, tenths of a degree, rain chance (-1: none). */
    static final class Hour {
        final long at;
        final int code, temp, rain;

        Hour(long at, int code, int temp, int rain) {
            this.at = at;
            this.code = code;
            this.temp = temp;
            this.rain = rain;
        }

        String encode() {
            return "h:" + at + ":" + code + ":" + temp + ":" + rain;
        }

        static Hour decode(String s) {
            String[] p = s.split(":");
            if (p.length != 5) return null;
            try {
                return new Hour(Long.parseLong(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]));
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
        final Hour[] hours;
        /** The place's clock against UTC, in seconds. */
        final int offset;

        Now(int temp, int code, boolean day, int max, int min, long at, Day[] days, Hour[] hours, int offset) {
            this.temp = temp;
            this.code = code;
            this.day = day;
            this.max = max;
            this.min = min;
            this.at = at;
            this.days = days;
            this.hours = hours;
            this.offset = offset;
        }

        String encode() {
            StringBuilder b = new StringBuilder();
            b.append(temp).append(',').append(code).append(',').append(day ? 1 : 0).append(',')
                    .append(max).append(',').append(min).append(',').append(at)
                    .append(',').append(offset);
            for (Day d : days) b.append(';').append(d.encode());
            for (Hour h : hours) b.append(';').append(h.encode());
            return b.toString();
        }

        static Now decode(String s) {
            if (s == null) return null;
            String[] parts = s.split(";");
            String[] p = parts[0].split(",");
            if (p.length != 7) return null;
            List<Day> days = new ArrayList<>();
            List<Hour> hours = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                if (parts[i].startsWith("h:")) {
                    Hour h = Hour.decode(parts[i]);
                    if (h != null) hours.add(h);
                    continue;
                }
                Day d = Day.decode(parts[i]);
                if (d != null) days.add(d);
            }
            try {
                return new Now(Integer.parseInt(p[0]), Integer.parseInt(p[1]), "1".equals(p[2]),
                        Integer.parseInt(p[3]), Integer.parseInt(p[4]), Long.parseLong(p[5]),
                        days.toArray(new Day[0]), hours.toArray(new Hour[0]), Integer.parseInt(p[6]));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        boolean fresh(long now) {
            return now - at < STALE_MS && at - now < STALE_MS;
        }

        /** The hours from the running one on. */
        List<Hour> hoursFrom(long now) {
            List<Hour> out = new ArrayList<>();
            for (Hour h : hours) if (h.at + 3600_000L > now) out.add(h);
            return out;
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
        JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            return null;
        }
        JSONObject current = root.optJSONObject("current"), daily = root.optJSONObject("daily");
        if (current == null) return null;
        if (daily == null) daily = new JSONObject();
        double temp = current.optDouble("temperature_2m"), code = current.optDouble("weather_code");
        if (Double.isNaN(temp) || Double.isNaN(code)) return null;
        int offset = root.optInt("utc_offset_seconds");
        double max = item(daily.optJSONArray("temperature_2m_max"), 0);
        double min = item(daily.optJSONArray("temperature_2m_min"), 0);
        return new Now(round(temp), round(code), current.optDouble("is_day") != 0,
                round(Double.isNaN(max) ? temp : max), round(Double.isNaN(min) ? temp : min), at, days(daily),
                hours(root.optJSONObject("hourly"), offset), offset);
    }

    /** The daily arrays as days; a day without date, code, high or low is left out. */
    private static Day[] days(JSONObject daily) {
        List<Day> out = new ArrayList<>();
        JSONArray dates = daily.optJSONArray("time");
        for (int i = 0; dates != null && i < dates.length() && i < DAYS; i++) {
            int date = date(dates.optString(i));
            double code = item(daily.optJSONArray("weather_code"), i);
            double max = item(daily.optJSONArray("temperature_2m_max"), i);
            double min = item(daily.optJSONArray("temperature_2m_min"), i);
            double rain = item(daily.optJSONArray("precipitation_probability_max"), i);
            if (date == 0 || Double.isNaN(code) || Double.isNaN(max) || Double.isNaN(min)) continue;
            int rise = minute(text(daily, "sunrise", i)), set = minute(text(daily, "sunset", i));
            boolean sun = rise >= 0 && set > rise;
            out.add(new Day(date, round(code), round(max), round(min),
                    Double.isNaN(rain) ? -1 : Math.max(0, Math.min(100, round(rain))), sun ? rise : -1, sun ? set : -1));
        }
        return out.toArray(new Day[0]);
    }

    /** The hourly arrays as hours, stopping at the first one that is incomplete. */
    private static Hour[] hours(JSONObject hourly, int offset) {
        List<Hour> out = new ArrayList<>();
        JSONArray times = hourly == null ? null : hourly.optJSONArray("time");
        for (int i = 0; times != null && i < times.length() && i < HOURS; i++) {
            String t = times.optString(i);
            int date = t.length() == 16 ? date(t.substring(0, 10)) : 0, minute = minute(t);
            double code = item(hourly.optJSONArray("weather_code"), i);
            double temp = item(hourly.optJSONArray("temperature_2m"), i);
            double rain = item(hourly.optJSONArray("precipitation_probability"), i);
            if (date == 0 || minute < 0 || Double.isNaN(code) || Double.isNaN(temp)) break;
            java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"), Locale.ROOT);
            c.clear();
            c.set(date / 10000, date / 100 % 100 - 1, date % 100, 0, minute);
            out.add(new Hour(c.getTimeInMillis() - offset * 1000L, round(code), round(temp * 10),
                    Double.isNaN(rain) ? -1 : Math.max(0, Math.min(100, round(rain)))));
        }
        return out.toArray(new Hour[0]);
    }

    private static String text(JSONObject o, String key, int i) {
        JSONArray a = o.optJSONArray(key);
        return a == null ? "" : a.optString(i);
    }

    /** "2026-12-16T08:20" -> 500, the minute of the day, or -1. */
    static int minute(String s) {
        if (s == null || s.length() != 16 || s.charAt(13) != ':') return -1;
        try {
            return Integer.parseInt(s.substring(11, 13)) * 60 + Integer.parseInt(s.substring(14, 16));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** NaN for a missing array, item or number. */
    private static double item(JSONArray a, int i) {
        return a == null ? Double.NaN : a.optDouble(i);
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

    private static int round(double v) {
        return (int) Math.round(v);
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
