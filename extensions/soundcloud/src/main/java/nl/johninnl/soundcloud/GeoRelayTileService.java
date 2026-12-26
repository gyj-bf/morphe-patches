package nl.johninnl.soundcloud;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class GeoRelayTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!GeoRelayPolicy.isValidRelayBase(GeoRelay.getRelayUrl(this))) {
            openSettings();
            return;
        }
        boolean enabled = !GeoRelay.isEnabled(this);
        GeoRelay.setEnabled(this, enabled);
        updateTile();
    }

    private void openSettings() {
        Intent intent = new Intent(this, GeoRelaySettingsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pending = PendingIntent.getActivity(
                        this,
                        0,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pending);
            } else {
                startActivityAndCollapse(intent);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        try {
            tile.setLabel(GeoRelayIds.titleText(this));
            tile.setState(GeoRelay.isEnabled(this) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            int iconId = GeoRelayIds.iconId();
            if (iconId != 0) {
                tile.setIcon(Icon.createWithResource(this, iconId));
            }
            tile.updateTile();
        } catch (RuntimeException ignored) {
        }
    }
}
