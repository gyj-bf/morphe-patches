package nl.johninnl.soundcloud;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

public final class GeoRelay {

    private static volatile Context appContext;
    private static final GeoRelayInterceptor INTERCEPTOR = new GeoRelayInterceptor();

    private GeoRelay() {
    }

    public static void install(Application app) {
        if (app == null) return;
        Context ctx = app.getApplicationContext();
        appContext = ctx != null ? ctx : app;
    }

    public static Context appContext() {
        return appContext;
    }

    public static SharedPreferences prefs(Context context) {
        Context c = context != null ? context : appContext;
        if (c == null) return null;
        Context app = c.getApplicationContext();
        if (app != null) c = app;
        return c.getSharedPreferences(GeoRelayPolicy.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(GeoRelayPolicy.KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(GeoRelayPolicy.KEY_ENABLED, enabled).apply();
    }

    public static String getRelayUrl(Context context) {
        SharedPreferences p = prefs(context);
        String value = p == null ? "" : p.getString(GeoRelayPolicy.KEY_URL, "");
        return value == null ? "" : value;
    }

    public static String getToken(Context context) {
        SharedPreferences p = prefs(context);
        String value = p == null ? "" : p.getString(GeoRelayPolicy.KEY_TOKEN, "");
        return value == null ? "" : value;
    }

    public static void saveConfig(Context context, String url, String token) {
        SharedPreferences p = prefs(context);
        if (p == null) return;
        String cleanUrl = url == null ? "" : url.trim();
        String cleanToken = token == null ? "" : token.trim();
        p.edit()
                .putString(GeoRelayPolicy.KEY_URL, cleanUrl)
                .putString(GeoRelayPolicy.KEY_TOKEN, cleanToken)
                .apply();
    }

    public static void applyBuilder(Object builder) {
        if (builder == null) return;
        try {
            okhttp3.OkHttpClient.Builder b = (okhttp3.OkHttpClient.Builder) builder;
            if (b.c == null) return;
            for (Object existing : b.c) {
                if (existing instanceof GeoRelayInterceptor) return;
            }
            b.c.add(INTERCEPTOR);
        } catch (Throwable ignored) {
        }
    }
}
