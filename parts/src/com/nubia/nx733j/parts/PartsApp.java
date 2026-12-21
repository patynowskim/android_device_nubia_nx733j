package com.nubia.nx733j.parts;

import android.app.Application;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONObject;

/**
 * Persistent process: draws the white spot over the under-display fingerprint sensor while
 * KeyHandler (system_server) reports a finger on it (Settings.Global nubia_fp_touch).
 * KeyHandler itself switches the panel HBM on/off.
 */
public class PartsApp extends Application {
    private static final String TAG = "NubiaParts";

    private static final long HIDE_MASK_DELAY_MS = 55;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private WindowManager mWm;
    private View mSpot;
    private View mMask;
    private boolean mAttached;
    private final Runnable mHideMask = () -> {
        if (mAttached && mMask != null) {
            mMask.setVisibility(View.GONE);
        }
    };

    // Mask alpha curve derived from /vendor/etc/displayconfig/display_id_4630947220136060819.xml
    // (1 - (nits / 1424.7)^(1/2.2)) over normalized display brightness (0..1) so that HBM
    // (0x0FE0 -> 1424.7 nits) matches the current panel luminance without brightening on press.
    private static final float[] MASK_BRIGHTNESS = {
        0.000f, 0.069f, 0.139f, 0.209f, 0.279f, 0.350f, 0.420f, 0.490f,
        0.560f, 0.631f, 0.701f, 0.771f, 0.841f, 0.894f, 0.965f, 1.000f,
    };
    private static final float[] MASK_ALPHAS = {
        0.9268f, 0.9022f, 0.8586f, 0.8090f, 0.7572f, 0.7054f, 0.6540f, 0.6035f,
        0.5492f, 0.4959f, 0.4431f, 0.3848f, 0.3135f, 0.2177f, 0.0707f, 0.0000f,
    };

    private static final class Spot extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mRadius;

        Spot(Context c, float radius) {
            super(c);
            mRadius = radius;
            mPaint.setColor(Color.WHITE);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, mRadius, mPaint);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWm = getSystemService(WindowManager.class);
        getContentResolver().registerContentObserver(
                Settings.Global.getUriFor(Actions.GLOBAL_FP_TOUCH), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                });
        initDefaultPixelFont();
        new SpeakerAudioEnhancer(this).start();
        mHandler.postDelayed(() -> {
            try {
                ensureAttached();
            } catch (Exception e) {
                Log.w(TAG, "defer pre-attach fp views", e);
            }
        }, 1500);
        Log.i(TAG, "PartsApp started");
    }

    private void initDefaultPixelFont() {
        try {
            if (Settings.Secure.getInt(getContentResolver(), "nubia_pixel_font_init", 0) == 1) {
                return;
            }
            String raw = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
            JSONObject obj = TextUtils.isEmpty(raw) ? new JSONObject() : new JSONObject(raw);
            if (!obj.has("android.theme.customization.font")) {
                obj.put("android.theme.customization.font",
                        "org.lineageos.overlay.font.googlesansflex");
                obj.put("_applied_timestamp", System.currentTimeMillis());
                Settings.Secure.putString(getContentResolver(),
                        Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES, obj.toString());
            }
            Settings.Secure.putInt(getContentResolver(), "nubia_pixel_font_init", 1);
        } catch (Exception e) {
            Log.w(TAG, "initDefaultPixelFont failed", e);
        }
    }

    private void update() {
        boolean on = Settings.Global.getInt(getContentResolver(), Actions.GLOBAL_FP_TOUCH, 0) == 1;
        try {
            if (on) show(); else hide();
        } catch (Exception e) {
            Log.e(TAG, "fingerprint spot failed", e);
        }
    }

    private float baseMaskAlpha() {
        float b = Settings.Global.getFloat(getContentResolver(), Actions.GLOBAL_FP_BRIGHTNESS, -1f);
        if (b < 0f || b > 1f) {
            b = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128)
                    / 255f;
        }
        b = Math.max(0f, Math.min(1f, b));
        for (int i = 1; i < MASK_BRIGHTNESS.length; i++) {
            if (b <= MASK_BRIGHTNESS[i]) {
                float t = (b - MASK_BRIGHTNESS[i - 1])
                        / (MASK_BRIGHTNESS[i] - MASK_BRIGHTNESS[i - 1]);
                return MASK_ALPHAS[i - 1] + t * (MASK_ALPHAS[i] - MASK_ALPHAS[i - 1]);
            }
        }
        return MASK_ALPHAS[MASK_ALPHAS.length - 1];
    }

    // The table assumes the fingerprint HBM level equals the 1424.7-nit display-config peak.
    // lcd_hbm (0x0FE0) can be brighter; if so the mask lets too much through and the whole
    // screen brightens on press. Rescale for the real HBM luminance, tunable at runtime with
    //   settings put global nubia_fp_hbm_nits <nits>
    private static final float TABLE_HBM_NITS = 1424.7f;
    static final String GLOBAL_FP_HBM_NITS = "nubia_fp_hbm_nits";
    static final float DEFAULT_FP_HBM_NITS = 1424.7f;

    private float maskAlpha() {
        float a = baseMaskAlpha();
        float hbm = Settings.Global.getFloat(getContentResolver(), GLOBAL_FP_HBM_NITS,
                DEFAULT_FP_HBM_NITS);
        if (!(hbm > 100f && hbm < 5000f)) hbm = DEFAULT_FP_HBM_NITS;
        // (1 - a) is the transmitted fraction in gamma space for TABLE_HBM_NITS.
        float t = (1f - a) * (float) Math.pow(TABLE_HBM_NITS / hbm, 1.0 / 2.2);
        return Math.max(0f, Math.min(1f, 1f - t));
    }

    // Window parameters copied from stock's FingerprintSensorUi_ZTE (FloatWindowMaskView /
    // FloatWindowHighLightView). The vendor display composer logs "layer status [dim,icon,...]"
    // for these layers and drives HBM / FG_PRESS from them, so the titles and the type matter.
    private static final int TYPE_KEYGUARD_DIALOG = 2009;
    private static final int PRIVATE_FLAG_STOCK = 1 << 20;

    private WindowManager.LayoutParams stockParams(int w, int h, int flags, String title) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams();
        p.setTitle(title);
        p.type = TYPE_KEYGUARD_DIALOG;
        p.format = PixelFormat.RGBA_8888;
        p.flags = flags;
        p.privateFlags |= PRIVATE_FLAG_STOCK;
        p.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.gravity = Gravity.TOP | Gravity.START;
        p.width = w;
        p.height = h;
        return p;
    }

    private void ensureAttached() {
        if (mAttached) return;
        int cx = SystemProperties.getInt("ro.vendor.feature.fingerprint_sensorui_position_center_x", 608);
        int cy = SystemProperties.getInt("ro.vendor.feature.fingerprint_sensorui_position_center_y", 2024);
        // Stock: 290 px window, 257 px image, disc r = 10/12 of the image => ~107 px radius.
        final int win = 290;
        final float discR = 257f * 10f / 24f;

        // Black mask over the whole screen so only the spot lights the sensor.
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        mWm.getDefaultDisplay().getRealMetrics(dm);
        if (mMask == null) {
            mMask = new View(this);
            mMask.setBackgroundColor(Color.BLACK);
            mMask.setVisibility(View.GONE);
        }
        mWm.addView(mMask, stockParams(dm.widthPixels, dm.heightPixels + 400, 536,
                "Fingerprint_MaskView"));

        if (mSpot == null) {
            mSpot = new Spot(this, discR);
            mSpot.setVisibility(View.GONE);
        }
        WindowManager.LayoutParams p = stockParams(win, win,
                56 | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                "SingleMode_Fingerprint_SensorHightView");
        p.x = cx - win / 2;
        p.y = cy - win / 2;
        mWm.addView(mSpot, p);
        mAttached = true;
    }

    private void show() {
        mHandler.removeCallbacks(mHideMask);
        ensureAttached();
        mMask.setAlpha(maskAlpha());
        mMask.setVisibility(View.VISIBLE);
        mSpot.setVisibility(View.VISIBLE);
    }

    private void hide() {
        if (!mAttached) return;
        mSpot.setVisibility(View.GONE);
        mHandler.removeCallbacks(mHideMask);
        mHandler.postDelayed(mHideMask, HIDE_MASK_DELAY_MS);
    }
}
