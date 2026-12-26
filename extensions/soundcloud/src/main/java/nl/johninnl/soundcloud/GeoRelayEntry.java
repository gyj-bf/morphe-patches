package nl.johninnl.soundcloud;

import android.app.Application;
import android.content.Context;
import android.content.Intent;

public final class GeoRelayEntry {

    private GeoRelayEntry() {
    }

    public static void attachApplication(Application app) {
        GeoRelay.install(app);
        GeoRelayIds.init(app);
    }

    public static void open() {
        Context ctx = GeoRelay.appContext();
        if (ctx == null) return;
        try {
            Intent intent = new Intent(ctx, GeoRelaySettingsActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(intent);
        } catch (RuntimeException ignored) {
        }
    }
}
