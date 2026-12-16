package com.nubia.nx733j.parts;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Launcher entry for the ported Game Space (the stock app has no launcher icon of its own). */
public class GameSpaceLauncher extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            startActivity(new Intent().setClassName("cn.nubia.gamelauncher",
                    "cn.nubia.gamelauncher.activity.GameSpaceActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(this, "Game Space: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
