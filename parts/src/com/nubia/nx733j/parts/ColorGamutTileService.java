package com.nubia.nx733j.parts;

import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile toggling display color gamut (Standard vs Vivid). */
public class ColorGamutTileService extends TileService {
    private static final String KEY = "nubia_color_gamut";

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        int next = isVivid() ? 0 : 1;
        Settings.Global.putInt(getContentResolver(), KEY, next);
        refresh();
    }

    private boolean isVivid() {
        return Settings.Global.getInt(getContentResolver(), KEY, 0) == 1;
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean vivid = isVivid();
        tile.setState(vivid ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(getString(vivid ? R.string.qs_gamut_vivid : R.string.qs_gamut_standard));
        tile.updateTile();
    }
}
