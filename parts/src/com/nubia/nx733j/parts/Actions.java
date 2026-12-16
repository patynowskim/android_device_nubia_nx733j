package com.nubia.nx733j.parts;

import android.app.NotificationManager;
import android.app.StatusBarManager;
import android.app.UiModeManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;

import com.android.internal.util.ScreenshotHelper;
import com.android.internal.view.RotationPolicy;

/** Actions that can be bound to the side slider positions and the camera button. */
final class Actions {
    private static final String TAG = "NubiaParts";

    // Settings.System keys (written by PartsActivity / ButtonSettings, read by KeyHandler).
    static final String KEY_CAM_HALF = "nubia_cam_half";
    static final String KEY_CAM_FULL = "nubia_cam_full";
    static final String KEY_CAM_DOUBLE = "nubia_cam_double";
    static final String KEY_SLIDE_ON = "nubia_slide_on";
    static final String KEY_SLIDE_OFF = "nubia_slide_off";
    static final String KEY_CAM_HALF_DELAY = "nubia_cam_half_delay";
    static final String KEY_CAM_PASSTHROUGH = "nubia_cam_passthrough";
    static final String KEY_CAM_SCREEN_OFF = "nubia_cam_screen_off";
    static final String KEY_BTN_HAPTIC = "nubia_btn_haptic";

    // Settings.Global keys published/observed by InputManagerService, KeyHandler, and NubiaDeviceService.
    static final String GLOBAL_SLIDE_STATE = "nubia_slide_state";
    static final String GLOBAL_FP_TOUCH = "nubia_fp_touch";
    static final String GLOBAL_FP_BRIGHTNESS = "nubia_fp_brightness";
    private static final String GLOBAL_HBM = "nubia_outdoor_hbm";
    private static final String GLOBAL_GAMUT = "nubia_color_gamut";
    private static final String GLOBAL_CHARGE_SEP = "nubia_charge_separation";
    private static final String GLOBAL_TURBO = "nubia_turbo_charge";

    static final String NONE = "none";
    static final String RING_NORMAL = "ring_normal";
    static final String RING_VIBRATE = "ring_vibrate";
    static final String RING_SILENT = "ring_silent";
    static final String RING_CYCLE = "ring_cycle";
    static final String DND_ON = "dnd_on";
    static final String DND_OFF = "dnd_off";
    static final String DND_TOGGLE = "dnd_toggle";
    static final String TORCH = "torch";
    static final String SCREENSHOT = "screenshot";
    static final String MEDIA_PLAY_PAUSE = "media_play_pause";
    static final String MEDIA_NEXT = "media_next";
    static final String MEDIA_PREV = "media_prev";
    static final String ROTATION_TOGGLE = "rotation_toggle";
    static final String AOD_TOGGLE = "aod_toggle";
    static final String DARK_TOGGLE = "dark_toggle";
    static final String HBM_ON = "hbm_on";
    static final String HBM_OFF = "hbm_off";
    static final String HBM_TOGGLE = "hbm_toggle";
    static final String GAMUT_TOGGLE = "gamut_toggle";
    static final String CHARGE_SEP_ON = "charge_sep_on";
    static final String CHARGE_SEP_OFF = "charge_sep_off";
    static final String CHARGE_SEP_TOGGLE = "charge_sep_toggle";
    static final String TURBO_TOGGLE = "turbo_toggle";
    static final String REFRESH_CYCLE = "refresh_cycle";
    static final String LAUNCH_CAMERA = "camera";
    static final String LAUNCH_GAME_SPACE = "game_space";
    static final String POWER_MENU = "power_menu";
    static final String EXPAND_QS = "expand_qs";
    static final String SCREEN_TOGGLE = "screen_toggle";
    static final String APP_PREFIX = "app:";

    static final int[] REFRESH_RATES = {60, 90, 120, 144};

    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static volatile boolean sTorchOn;
    private static boolean sTorchCallbackRegistered;

    private Actions() {}

    static synchronized void init(Context c) {
        if (sTorchCallbackRegistered) return;
        try {
            CameraManager cm = c.getSystemService(CameraManager.class);
            if (cm != null) {
                cm.registerTorchCallback(new CameraManager.TorchCallback() {
                    @Override
                    public void onTorchModeChanged(String cameraId, boolean enabled) {
                        sTorchOn = enabled;
                    }
                }, sHandler);
                sTorchCallbackRegistered = true;
            }
        } catch (Exception e) {
            Log.w(TAG, "Torch callback registration failed", e);
        }
    }

    static String get(Context c, String key, String def) {
        String v = Settings.System.getString(c.getContentResolver(), key);
        return v == null ? def : v;
    }

    static boolean getBool(Context c, String key, boolean def) {
        return Settings.System.getInt(c.getContentResolver(), key, def ? 1 : 0) == 1;
    }

    static int getInt(Context c, String key, int def) {
        return Settings.System.getInt(c.getContentResolver(), key, def);
    }

    static void run(Context c, String action) {
        if (action == null || action.equals(NONE)) return;
        vibrateIfEnabled(c);
        try {
            if (action.startsWith(APP_PREFIX)) {
                wakeIfNeeded(c);
                launch(c, action.substring(APP_PREFIX.length()));
                return;
            }
            switch (action) {
                case TORCH:
                    toggleTorch(c);
                    break;
                case RING_NORMAL:
                    setRinger(c, AudioManager.RINGER_MODE_NORMAL);
                    break;
                case RING_VIBRATE:
                    setRinger(c, AudioManager.RINGER_MODE_VIBRATE);
                    break;
                case RING_SILENT:
                    setRinger(c, AudioManager.RINGER_MODE_SILENT);
                    break;
                case RING_CYCLE:
                    cycleRinger(c);
                    break;
                case DND_ON:
                    setDnd(c, NotificationManager.INTERRUPTION_FILTER_NONE);
                    break;
                case DND_OFF:
                    setDnd(c, NotificationManager.INTERRUPTION_FILTER_ALL);
                    break;
                case DND_TOGGLE:
                    toggleDnd(c);
                    break;
                case SCREENSHOT:
                    wakeIfNeeded(c);
                    new ScreenshotHelper(c).takeScreenshot(
                            WindowManager.TAKE_SCREENSHOT_FULLSCREEN,
                            WindowManager.ScreenshotSource.SCREENSHOT_KEY_OTHER,
                            sHandler, null);
                    break;
                case MEDIA_PLAY_PAUSE:
                    sendMediaKey(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                    break;
                case MEDIA_NEXT:
                    sendMediaKey(c, KeyEvent.KEYCODE_MEDIA_NEXT);
                    break;
                case MEDIA_PREV:
                    sendMediaKey(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                    break;
                case ROTATION_TOGGLE:
                    RotationPolicy.setRotationLock(c, !RotationPolicy.isRotationLocked(c), TAG);
                    break;
                case AOD_TOGGLE: {
                    int cur = Settings.Secure.getIntForUser(c.getContentResolver(),
                            Settings.Secure.DOZE_ALWAYS_ON, 0, UserHandle.USER_CURRENT);
                    Settings.Secure.putIntForUser(c.getContentResolver(),
                            Settings.Secure.DOZE_ALWAYS_ON, cur == 0 ? 1 : 0,
                            UserHandle.USER_CURRENT);
                    break;
                }
                case DARK_TOGGLE: {
                    UiModeManager ui = c.getSystemService(UiModeManager.class);
                    boolean isDark = ui.getNightMode() == UiModeManager.MODE_NIGHT_YES;
                    ui.setNightMode(isDark
                            ? UiModeManager.MODE_NIGHT_NO : UiModeManager.MODE_NIGHT_YES);
                    break;
                }
                case HBM_ON:
                    setGlobalInt(c, GLOBAL_HBM, 1);
                    break;
                case HBM_OFF:
                    setGlobalInt(c, GLOBAL_HBM, 0);
                    break;
                case HBM_TOGGLE:
                    toggleGlobalInt(c, GLOBAL_HBM);
                    break;
                case GAMUT_TOGGLE:
                    toggleGlobalInt(c, GLOBAL_GAMUT);
                    break;
                case CHARGE_SEP_ON:
                    setGlobalInt(c, GLOBAL_CHARGE_SEP, 1);
                    break;
                case CHARGE_SEP_OFF:
                    setGlobalInt(c, GLOBAL_CHARGE_SEP, 0);
                    break;
                case CHARGE_SEP_TOGGLE:
                    toggleGlobalInt(c, GLOBAL_CHARGE_SEP);
                    break;
                case TURBO_TOGGLE:
                    toggleGlobalInt(c, GLOBAL_TURBO);
                    break;
                case REFRESH_CYCLE:
                    cycleRefreshRate(c);
                    break;
                case LAUNCH_CAMERA:
                    wakeIfNeeded(c);
                    launchCamera(c);
                    break;
                case LAUNCH_GAME_SPACE:
                    wakeIfNeeded(c);
                    launch(c, "cn.nubia.gamelauncher/cn.nubia.gamelauncher.activity.GameSpaceActivity");
                    break;
                case POWER_MENU:
                    wakeIfNeeded(c);
                    WindowManagerGlobal.getWindowManagerService().showGlobalActions();
                    break;
                case EXPAND_QS:
                    wakeIfNeeded(c);
                    c.getSystemService(StatusBarManager.class).expandSettingsPanel();
                    break;
                case SCREEN_TOGGLE:
                    toggleScreen(c);
                    break;
                default:
                    Log.w(TAG, "Unknown action " + action);
            }
        } catch (Exception e) {
            Log.e(TAG, "Action failed: " + action, e);
        }
    }

    static int cycleRefreshRate(Context c) {
        int cur = Math.round(Settings.System.getFloat(
                c.getContentResolver(), Settings.System.PEAK_REFRESH_RATE, 120f));
        int idx = 0;
        for (int i = 0; i < REFRESH_RATES.length; i++) {
            if (Math.abs(cur - REFRESH_RATES[i]) <= 5) {
                idx = (i + 1) % REFRESH_RATES.length;
                break;
            }
        }
        int target = REFRESH_RATES[idx];
        Settings.System.putFloat(c.getContentResolver(),
                Settings.System.PEAK_REFRESH_RATE, (float) target);
        return target;
    }

    private static void vibrateIfEnabled(Context c) {
        if (!getBool(c, KEY_BTN_HAPTIC, true)) return;
        try {
            Vibrator v = c.getSystemService(Vibrator.class);
            if (v != null && v.hasVibrator()) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
            }
        } catch (Exception ignored) {
        }
    }

    private static void wakeIfNeeded(Context c) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm != null && !pm.isInteractive()) {
            pm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_WAKE_KEY, "nubia_btn");
        }
    }

    private static void toggleScreen(Context c) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm == null) return;
        if (pm.isInteractive()) {
            pm.goToSleep(SystemClock.uptimeMillis());
        } else {
            pm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_WAKE_KEY, "nubia_btn");
        }
    }

    private static void launchCamera(Context c) {
        Intent i = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        c.startActivityAsUser(i, UserHandle.CURRENT);
    }

    private static void launch(Context c, String component) {
        ComponentName cn = ComponentName.unflattenFromString(component);
        if (cn == null) return;
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(cn);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        c.startActivityAsUser(i, UserHandle.CURRENT);
    }

    private static void setRinger(Context c, int mode) {
        AudioManager am = c.getSystemService(AudioManager.class);
        am.setRingerModeInternal(mode);
    }

    private static void cycleRinger(Context c) {
        AudioManager am = c.getSystemService(AudioManager.class);
        int cur = am.getRingerModeInternal();
        int next = cur == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE
                : cur == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT
                : AudioManager.RINGER_MODE_NORMAL;
        am.setRingerModeInternal(next);
    }

    private static void setDnd(Context c, int filter) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.setInterruptionFilter(filter);
    }

    private static void toggleDnd(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        boolean active = nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
        nm.setInterruptionFilter(active
                ? NotificationManager.INTERRUPTION_FILTER_ALL
                : NotificationManager.INTERRUPTION_FILTER_NONE);
    }

    private static void sendMediaKey(Context c, int keyCode) {
        AudioManager am = c.getSystemService(AudioManager.class);
        long now = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    private static void setGlobalInt(Context c, String key, int value) {
        Settings.Global.putInt(c.getContentResolver(), key, value);
    }

    private static void toggleGlobalInt(Context c, String key) {
        int cur = Settings.Global.getInt(c.getContentResolver(), key, 0);
        Settings.Global.putInt(c.getContentResolver(), key, cur == 0 ? 1 : 0);
    }

    private static void toggleTorch(Context c) throws Exception {
        CameraManager cm = c.getSystemService(CameraManager.class);
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Boolean flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            if (Boolean.TRUE.equals(flash) && facing != null
                    && facing == CameraCharacteristics.LENS_FACING_BACK) {
                sTorchOn = !sTorchOn;
                cm.setTorchMode(id, sTorchOn);
                return;
            }
        }
    }
}
