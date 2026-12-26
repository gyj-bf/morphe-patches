package nl.johninnl.soundcloud;

import android.app.Activity;
import android.os.Bundle;

public final class GeoRelaySettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GeoRelayDialog.show(this, new Runnable() {
            @Override
            public void run() {
                finish();
            }
        });
    }
}
