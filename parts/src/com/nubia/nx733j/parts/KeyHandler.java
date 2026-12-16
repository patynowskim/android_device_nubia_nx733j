package com.nubia.nx733j.parts;

import android.app.ActivityTaskManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.database.ContentObserver;
import android.hardware.biometrics.BiometricStateListener;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.hardware.fingerprint.FingerprintManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UEventObserver;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;

import com.android.internal.os.DeviceKeyHandler;

import java.io.FileOutputStream;
import java.util.HashSet;
import java.util.Set;

/**
 * Runs inside system_server (loaded by PhoneWindowManager through
 * config_deviceKeyHandlerLibs). Handles:
 *  - camera button: KEYCODE_FOCUS (half press) and KEYCODE_CAMERA (full press);
 *  - the side slider (SW_KEYPAD_SLIDE), published by InputManagerService as
 *    Settings.Global "nubia_slide_state".
 */
public class KeyHandler implements DeviceKeyHandler {
    private static final String TAG = "NubiaParts";
    // A half press only counts if it is held; a full press passes through
    // KEYCODE_FOCUS first and must not trigger the half-press action.
    private static final long DEFAULT_HALF_PRESS_DELAY_MS = 350;
    private static final long DOUBLE_PRESS_DELAY_MS = 280;

    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mHalfPress;
    private final Runnable mSingleFullPress;
    private boolean mFullPressSeen;
    private boolean mPendingFullPress;
    private final Set<String> mBusyCameras = new HashSet<>();

    // --- Under-display fingerprint illumination -------------------------------------
    // The Goodix optical sensor needs the panel in HBM with a white spot over it while a
    // finger is on the sensor. Stock does this in a ZTE SystemUI/service pair we do not
    // have, so: the touch panel reports "areameet_down/up" through uevents on
    // /devices/platform/zte_touch; while a fingerprint operation (enroll/auth) is active
    // we switch HBM on/off here and publish Settings.Global nubia_fp_touch for the
    // overlay in PartsApp (a separate process that is allowed to add windows).
    // Stock's QCOM SDM display composer automatically enables panel HBM in the atomic DRM
    // commit when it sees PartsApp's "Fingerprint_MaskView" +
    // "SingleMode_Fingerprint_SensorHightView" layers. On release, SDM waits until
    // Fingerprint_MaskView also disappears before turning HBM off, leaving 1-2 unmasked
    // HBM frames; so PartsApp keeps the mask up for 55 ms after hiding the spot while we
    // write 0 to lcd_hbm at 22 ms (once icon=0 has committed so SDM won't re-enable it).
    private static final String HBM_PATH = "/proc/driver/lcd_hbm";
    private static final long HBM_DISABLE_DELAY_MS = 22;
    private static final boolean PUBLISH_OWN_SPOT = true;
    private volatile int mBiometricState = BiometricStateListener.STATE_IDLE;
    private volatile boolean mFpTouching;
    private int mFpRegisterAttempts;
    private final Runnable mDisableHbm = () -> {
        synchronized (this) {
            if (!mFpTouching) writeHbmOff();
        }
    };

    private final UEventObserver mTouchObserver = new UEventObserver() {
        @Override
        public void onUEvent(UEvent event) {
            if ("true".equals(event.get("aod_areameet_down"))) {
                onSensorTouch(true, true, event.get("TP_POWER_STATUS"));
            } else if ("true".equals(event.get("areameet_down"))) {
                onSensorTouch(true, false, event.get("TP_POWER_STATUS"));
            } else if ("true".equals(event.get("areameet_up"))
                    || "true".equals(event.get("fp_gesture_up"))) {
                onSensorTouch(false, false, null);
            }
        }
    };

    // The Goodix HAL only captures an image after the ZTE command sequence that stock's
    // UdfpsDecoupleController (in system_server) sends through the HAL's extension
    // interface IZtecmdDaemon (set with AIBinder_setExtension on IFingerprint/default):
    //   finger on area  -> zteCmd(10,1)      finger left -> zteCmd(10,0)
    //   panel HBM ON    -> zteCmd(21,1)      HBM OFF     -> zteCmd(21,0)
    //   panel FG_PRESS  -> zteCmd(22,1)      FG_RELEASE  -> zteCmd(22,0)   ("UI is ready")
    private static final String FP_HAL = "android.hardware.biometrics.fingerprint.IFingerprint/default";
    private static final String ZTE_DESC = "vendor.zte.fingerprint.ztecmdaidl.IZtecmdDaemon";
    private static final int TX_ZTE_CMD = IBinder.FIRST_CALL_TRANSACTION + 1; // zteCmd()
    private IBinder mZteExt;
    private volatile boolean mPressSent;

    private final UEventObserver mHbmObserver = new UEventObserver() {
        @Override
        public void onUEvent(UEvent event) {
            String st = event.get("HBM_STATUS");
            if (st == null || !mFpTouching) {
                if (st != null && !mFpTouching && (st.equals("OFF") || st.equals("FG_RELEASE"))) {
                    mPressSent = false;
                }
                return;
            }
            switch (st) {
                case "ON":
                    zteCmd(21, 1, 0);
                    // Stock's panel reports FG_PRESS ~15 ms later; if it does not, send it ourselves.
                    mHandler.postDelayed(() -> {
                        if (mFpTouching && !mPressSent) {
                            mPressSent = true;
                            zteCmd(22, 1, 0);
                        }
                    }, 40);
                    break;
                case "FG_PRESS":
                    if (!mPressSent) {
                        mPressSent = true;
                        zteCmd(22, 1, 0);
                    }
                    break;
                default:
                    break;
            }
        }
    };

    // --- ZTE sensor UI app (com.fingerprint.sensorservice) ---------------------------
    // Draws the sensor icon, highlight spot and unlock animations. Stock's system_server
    // tells it what is going on through IUdfpsMessageService.sendMessageInfo(); without that
    // its state machine stays IDLE.
    private static final String SENSOR_PKG = "com.fingerprint.sensorservice";
    private static final String SENSOR_DESC = "com.fingerprint.sensorservice.IUdfpsMessageService";
    private static final int TX_SENSOR_MESSAGE = 1; // sendMessageInfo(int msg, int info, int color)
    private static final int MSG_SHOW_ENROLL = 11;
    private static final int MSG_SHOW_KEYGUARD = 6;
    private static final int MSG_REMOVE = 8;
    private static final int KEYGUARD_COLOR_WHITE = -1;
    private volatile IBinder mSensorUi;
    private boolean mSensorBinding;

    private final ServiceConnection mSensorConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            mSensorUi = service;
            mSensorBinding = false;
            Log.i(TAG, "sensor UI service connected");
            sensorUiForState(mBiometricState);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mSensorUi = null;
            mSensorBinding = false;
            mHandler.postDelayed(KeyHandler.this::bindSensorUi, 3000);
        }
    };

    private void bindSensorUi() {
        if (!USE_ZTE_SENSOR_UI || mSensorUi != null || mSensorBinding) return;
        mSensorBinding = true;
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(SENSOR_PKG, SENSOR_PKG + ".UdfpsMessageService"));
            if (!mContext.bindServiceAsUser(i, mSensorConn, Context.BIND_AUTO_CREATE,
                    UserHandle.SYSTEM)) {
                mSensorBinding = false;
                mHandler.postDelayed(this::bindSensorUi, 5000);
            }
        } catch (Exception e) {
            Log.w(TAG, "bind sensor UI failed", e);
            mSensorBinding = false;
            mHandler.postDelayed(this::bindSensorUi, 5000);
        }
    }

    // Off by default: the native SystemUI UDFPS overlay draws the icon and the illumination dot.
    // Turning it on lets the ZTE app draw its own icon/spot/animations on top.
    private static final boolean USE_ZTE_SENSOR_UI = false;

    private void sensorUiMessage(int msg, int info, int color) {
        if (!USE_ZTE_SENSOR_UI) return;
        IBinder b = mSensorUi;
        if (b == null) {
            bindSensorUi();
            return;
        }
        Parcel data = Parcel.obtain();
        try {
            data.writeInterfaceToken(SENSOR_DESC);
            data.writeInt(msg);
            data.writeInt(info);
            data.writeInt(color);
            b.transact(TX_SENSOR_MESSAGE, data, null, IBinder.FLAG_ONEWAY);
            Log.i(TAG, "sensorUi(" + msg + "," + info + "," + color + ")");
        } catch (Exception e) {
            Log.w(TAG, "sensor UI message failed", e);
        } finally {
            data.recycle();
        }
    }

    private void sensorUiForState(int state) {
        switch (state) {
            case BiometricStateListener.STATE_ENROLLING:
            case BiometricStateListener.STATE_BP_AUTH:
            case BiometricStateListener.STATE_AUTH_OTHER:
                sensorUiMessage(MSG_SHOW_ENROLL, 1, KEYGUARD_COLOR_WHITE);
                break;
            case BiometricStateListener.STATE_KEYGUARD_AUTH:
                sensorUiMessage(MSG_SHOW_KEYGUARD, 1, KEYGUARD_COLOR_WHITE);
                break;
            default:
                sensorUiMessage(MSG_REMOVE, 0, 0);
        }
    }

    private synchronized IBinder zteExt() {
        try {
            if (mZteExt != null && mZteExt.isBinderAlive()) return mZteExt;
            IBinder hal = ServiceManager.waitForDeclaredService(FP_HAL);
            mZteExt = hal == null ? null : hal.getExtension();
        } catch (Exception e) {
            Log.w(TAG, "cannot get ZTE fingerprint extension", e);
            mZteExt = null;
        }
        return mZteExt;
    }

    private void zteCmd(int cmd, int p1, int p2) {
        for (int attempt = 0; attempt < 2; attempt++) {
            IBinder ext = zteExt();
            if (ext == null) return;
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(ZTE_DESC);
                data.writeInt(cmd);
                data.writeInt(p1);
                data.writeInt(p2);
                data.writeString("");
                ext.transact(TX_ZTE_CMD, data, reply, 0);
                Log.i(TAG, "zteCmd(" + cmd + "," + p1 + "," + p2 + ")");
                return;
            } catch (android.os.DeadObjectException e) {
                Log.w(TAG, "zteCmd dead binder on attempt " + attempt + ", reconnecting");
                synchronized (this) {
                    mZteExt = null;
                }
            } catch (Exception e) {
                Log.w(TAG, "zteCmd failed", e);
                return;
            } finally {
                data.recycle();
                reply.recycle();
            }
        }
    }

    private static void writeHbmOff() {
        try (FileOutputStream fos = new FileOutputStream(HBM_PATH)) {
            fos.write('0');
        } catch (Exception e) {
            Log.w(TAG, "lcd_hbm off failed", e);
        }
    }

    private void publishFpBrightness(boolean interactive) {
        try {
            float b = -1f;
            if (interactive) {
                DisplayManager dm = mContext.getSystemService(DisplayManager.class);
                if (dm != null) {
                    b = dm.getBrightness(Display.DEFAULT_DISPLAY);
                }
            }
            Settings.Global.putFloat(mContext.getContentResolver(),
                    Actions.GLOBAL_FP_BRIGHTNESS, (b >= 0f && b <= 1f) ? b : -1f);
        } catch (Exception e) {
            Log.w(TAG, "publish fp brightness failed", e);
        }
    }

    private void publishFpTouch(boolean on) {
        if (!PUBLISH_OWN_SPOT) return;
        try {
            Settings.Global.putInt(mContext.getContentResolver(), Actions.GLOBAL_FP_TOUCH,
                    on ? 1 : 0);
        } catch (Exception e) {
            Log.w(TAG, "publish fp touch failed", e);
        }
    }

    private void onSensorTouch(boolean down) {
        onSensorTouch(down, false, null);
    }

    private synchronized void onSensorTouch(boolean down, boolean fromAod, String tpPower) {
        if (down && mBiometricState == BiometricStateListener.STATE_IDLE) return;
        if (down == mFpTouching) return;
        mFpTouching = down;
        if (down) {
            mHandler.removeCallbacks(mDisableHbm);
            mPressSent = false;
            PowerManager pm = mContext.getSystemService(PowerManager.class);
            boolean interactive = pm == null || pm.isInteractive();
            if (!interactive) {
                pm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_BIOMETRIC,
                        "nubia:aod_fp");
            }
            publishFpBrightness(interactive);
            int downCmd = (fromAod || !interactive) ? ("3".equals(tpPower) ? 2 : 3) : 1;
            zteCmd(10, downCmd, 0);
            publishFpTouch(true);
        } else {
            zteCmd(21, 0, 0);
            zteCmd(22, 0, 0);
            zteCmd(10, 0, 0);
            publishFpTouch(false);
            mHandler.removeCallbacks(mDisableHbm);
            mHandler.postDelayed(mDisableHbm, HBM_DISABLE_DELAY_MS);
        }
    }

    private void registerBiometricState() {
        try {
            FingerprintManager fm = mContext.getSystemService(FingerprintManager.class);
            if (fm == null) throw new IllegalStateException("FingerprintManager not ready");
            fm.registerBiometricStateListener(new BiometricStateListener() {
                @Override
                public void onStateChanged(int newState) {
                    mBiometricState = newState;
                    if (newState == STATE_IDLE && mFpTouching) onSensorTouch(false);
                    sensorUiForState(newState);
                }
            });
            Log.i(TAG, "biometric state listener registered");
            bindSensorUi();
        } catch (Exception e) {
            if (++mFpRegisterAttempts < 90) {
                mHandler.postDelayed(this::registerBiometricState, 2000);
            } else {
                Log.e(TAG, "giving up on biometric state listener", e);
            }
        }
    }

    public KeyHandler(Context context) {
        mContext = context;
        Actions.init(mContext);
        mHalfPress = () -> Actions.run(mContext, Actions.get(mContext, Actions.KEY_CAM_HALF,
                Actions.NONE));
        mSingleFullPress = () -> {
            mPendingFullPress = false;
            Actions.run(mContext, Actions.get(mContext, Actions.KEY_CAM_FULL, Actions.NONE));
        };

        try {
            CameraManager cm = mContext.getSystemService(CameraManager.class);
            if (cm != null) {
                cm.registerAvailabilityCallback(new CameraManager.AvailabilityCallback() {
                    @Override
                    public void onCameraAvailable(String cameraId) {
                        synchronized (mBusyCameras) {
                            mBusyCameras.remove(cameraId);
                        }
                    }

                    @Override
                    public void onCameraUnavailable(String cameraId) {
                        synchronized (mBusyCameras) {
                            mBusyCameras.add(cameraId);
                        }
                    }
                }, mHandler);
            }
        } catch (Exception e) {
            Log.w(TAG, "Camera availability callback failed", e);
        }

        final Uri slide = Settings.Global.getUriFor(Actions.GLOBAL_SLIDE_STATE);
        mContext.getContentResolver().registerContentObserver(slide, false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        onSlideChanged();
                    }
                });
        mTouchObserver.startObserving("DEVPATH=/devices/platform/zte_touch");
        mHbmObserver.startObserving("HBM_STATUS=");
        mHandler.postDelayed(this::registerBiometricState, 5000);
        Log.i(TAG, "KeyHandler ready");
    }

    private void onSlideChanged() {
        int on = Settings.Global.getInt(mContext.getContentResolver(),
                Actions.GLOBAL_SLIDE_STATE, 0);
        String key = on == 1 ? Actions.KEY_SLIDE_ON : Actions.KEY_SLIDE_OFF;
        String action = Actions.get(mContext, key, Actions.NONE);
        Log.i(TAG, "slide=" + on + " action=" + action);
        Actions.run(mContext, action);
    }

    private boolean isCameraInUse() {
        synchronized (mBusyCameras) {
            if (!mBusyCameras.isEmpty()) return true;
        }
        try {
            ActivityTaskManager.RootTaskInfo info =
                    ActivityTaskManager.getService().getFocusedRootTaskInfo();
            if (info != null && info.topActivity != null) {
                String pkg = info.topActivity.getPackageName();
                return pkg.contains("camera") || pkg.contains("Camera");
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean isInteractive() {
        PowerManager pm = mContext.getSystemService(PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    @Override
    public KeyEvent handleKeyEvent(KeyEvent event) {
        final int code = event.getKeyCode();
        if (code != KeyEvent.KEYCODE_CAMERA && code != KeyEvent.KEYCODE_FOCUS) {
            return event;
        }

        if (Actions.getBool(mContext, Actions.KEY_CAM_PASSTHROUGH, true) && isCameraInUse()) {
            return event;
        }
        if (!Actions.getBool(mContext, Actions.KEY_CAM_SCREEN_OFF, true) && !isInteractive()) {
            return event;
        }

        final String half = Actions.get(mContext, Actions.KEY_CAM_HALF, Actions.NONE);
        final String full = Actions.get(mContext, Actions.KEY_CAM_FULL, Actions.NONE);
        final String dbl = Actions.get(mContext, Actions.KEY_CAM_DOUBLE, Actions.NONE);
        final boolean hasHalf = !half.equals(Actions.NONE);
        final boolean hasFull = !full.equals(Actions.NONE);
        final boolean hasDbl = !dbl.equals(Actions.NONE);

        final boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        final boolean first = down && event.getRepeatCount() == 0;

        if (code == KeyEvent.KEYCODE_FOCUS) {
            if (!hasHalf) {
                // Consume half-press if full/double actions are mapped so native focus isn't leaked,
                // otherwise pass through for Lineage camera wake/sleep settings.
                return (hasFull || hasDbl) ? null : event;
            }
            if (first) {
                mFullPressSeen = false;
                mHandler.removeCallbacks(mHalfPress);
                long delay = Math.max(100, Math.min(1000,
                        Actions.getInt(mContext, Actions.KEY_CAM_HALF_DELAY,
                                (int) DEFAULT_HALF_PRESS_DELAY_MS)));
                mHandler.postDelayed(mHalfPress, delay);
            } else if (!down) {
                mHandler.removeCallbacks(mHalfPress);
            }
            return null; // consume
        }

        // KEYCODE_CAMERA (full press)
        if (!hasFull && !hasDbl) return event;
        if (first) {
            mFullPressSeen = true;
            mHandler.removeCallbacks(mHalfPress);
            if (!hasDbl) {
                Actions.run(mContext, full);
            } else if (mPendingFullPress) {
                mPendingFullPress = false;
                mHandler.removeCallbacks(mSingleFullPress);
                Actions.run(mContext, dbl);
            } else {
                mPendingFullPress = true;
                mHandler.removeCallbacks(mSingleFullPress);
                mHandler.postDelayed(mSingleFullPress, DOUBLE_PRESS_DELAY_MS);
            }
        }
        return null; // consume
    }
}
