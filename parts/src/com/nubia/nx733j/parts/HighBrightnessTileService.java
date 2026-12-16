package com.nubia.nx733j.parts;

import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile for manual outdoor high-brightness mode (HBM). */
public class HighBrightnessTileService extends TileService {
    private static final String KEY = "nubia_outdoor_hbm";

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        int next = isEnabled() ? 0 : 1;
        Settings.Global.putInt(getContentResolver(), KEY, next);
        refresh();
    }

    private boolean isEnabled() {
        return Settings.Global.getInt(getContentResolver(), KEY, 0) == 1;
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = isEnabled();
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(getString(on ? R.string.qs_on : R.string.qs_off));
        tile.updateTile();
    }
}
