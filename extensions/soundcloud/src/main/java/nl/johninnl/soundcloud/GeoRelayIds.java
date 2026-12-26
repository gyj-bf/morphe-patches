package nl.johninnl.soundcloud;

import android.content.Context;

public final class GeoRelayIds {

    private static volatile Context appContext;
    private static volatile int titleId;
    private static volatile int iconId;

    public static void init(Context app) {
        if (app != null) appContext = app;
    }

    public static int titleId() {
        int id = titleId;
        if (id != 0) return id;
        id = resolve("morphe_geo_relay_title", "string");
        if (id == 0) id = resolve("app_name", "string");
        if (id == 0) return android.R.string.ok;
        titleId = id;
        return id;
    }

    public static int iconId() {
        int id = iconId;
        if (id != 0) return id;
        id = resolve("morphe_geo_relay_icon", "drawable");
        if (id == 0) id = resolve("ic_actions_behind_track", "drawable");
        if (id == 0) id = resolve("ic_actions_timer", "drawable");
        if (id == 0) return android.R.drawable.ic_menu_compass;
        iconId = id;
        return id;
    }

    public static CharSequence titleText(Context context) {
        Context c = context != null ? context : context();
        if (c != null) {
            int id = resolve("morphe_geo_relay_title", "string", c);
            if (id != 0) {
                try {
                    CharSequence text = c.getString(id);
                    if (text != null && text.length() > 0) return text;
                } catch (RuntimeException ignored) {
                }
            }
        }
        return "SoundCloud relay";
    }

    private static Context context() {
        Context c = appContext;
        if (c != null) return c;
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                appContext = (Context) app;
                return appContext;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int resolve(String name, String type) {
        return resolve(name, type, context());
    }

    private static int resolve(String name, String type, Context context) {
        if (context == null) return 0;
        return context.getResources().getIdentifier(name, type, context.getPackageName());
    }

    private GeoRelayIds() {
    }
}
