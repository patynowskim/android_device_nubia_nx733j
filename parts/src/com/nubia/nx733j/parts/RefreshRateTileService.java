package com.nubia.nx733j.parts;

import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile cycling display peak refresh rate across 60 / 90 / 120 / 144 Hz. */
public class RefreshRateTileService extends TileService {
    private static final int[] RATES = {60, 90, 120, 144};

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        Actions.cycleRefreshRate(this);
        refresh();
    }

    private int currentRate() {
        return Math.round(Settings.System.getFloat(
                getContentResolver(), Settings.System.PEAK_REFRESH_RATE, 120f));
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        int hz = currentRate();
        tile.setState(hz > 60 ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(hz + " Hz");
        tile.updateTile();
    }
}
