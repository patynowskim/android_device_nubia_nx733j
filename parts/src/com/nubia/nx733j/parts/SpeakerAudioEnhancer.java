package com.nubia.nx733j.parts;

import android.content.Context;
import android.database.ContentObserver;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.DynamicsProcessing;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

/**
 * Applies multi-band EQ, dynamic bass/body compression and brickwall limiting on output mix 0
 * strictly when routing to the built-in stereo speakers (automatically bypassed for headphones,
 * Bluetooth, USB audio or HDMI).
 */
final class SpeakerAudioEnhancer {
    private static final String TAG = "NubiaSpeakerEq";
    static final String KEY_SPEAKER_EQ = "nubia_speaker_eq";
    static final int PROFILE_OFF = 0;
    static final int PROFILE_BALANCED = 1;
    static final int PROFILE_BASS = 2;
    static final int PROFILE_VOCAL = 3;

    // Calibrated from NX733J acoustic sweep (tames +16 dB 2-5 kHz resonance, lifts 125-800 Hz body & >10 kHz air).
    private static final float[] EQ_CUTOFFS = {
        110f, 220f, 420f, 750f, 1150f, 1750f, 3400f, 4400f, 6200f, 10500f, 20000f
    };
    // Band 0 (<110 Hz) is cut hard: the micro-speakers cannot reproduce it and at high volume it
    // only drives the cone to its excursion limit (audible crackle). Body boosts are capped so
    // the chain keeps headroom; the low MBC band below makes the bass lift level-dependent.
    private static final float[][] EQ_GAINS = {
        {0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f},                                     // Off
        {-12.0f, 6.0f, 6.0f, 5.0f, 3.0f, -5.5f, -11.0f, -3.5f, -10.0f, 1.0f, 4.0f},      // Pixel Rich (Balanced)
        {-12.0f, 7.5f, 7.0f, 5.5f, 2.5f, -5.5f, -11.5f, -4.0f, -10.5f, 0.5f, 3.5f},      // Deep Bass
        {-12.0f, 4.0f, 4.5f, 4.5f, 4.0f, -3.0f, -9.0f, -2.5f, -9.5f, 2.0f, 4.0f},        // Vocal / Movies
    };

    private static final float[] MBC_CUTOFFS = {380f, 3200f, 20000f};

    private final Context mContext;
    private final AudioManager mAudioManager;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private DynamicsProcessing mEffect;
    private int mRetryCount;

    SpeakerAudioEnhancer(Context context) {
        mContext = context;
        mAudioManager = context.getSystemService(AudioManager.class);
    }

    void start() {
        if (mAudioManager == null) return;
        mContext.getContentResolver().registerContentObserver(
                Settings.Global.getUriFor(KEY_SPEAKER_EQ), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        mRetryCount = 0;
                        update();
                    }
                });
        mAudioManager.registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                update();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                update();
            }
        }, mHandler);
        mHandler.postDelayed(this::update, 2000);
    }

    private boolean isExternalOutputConnected() {
        for (AudioDeviceInfo dev : mAudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (dev.getType()) {
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_LINE_ANALOG:
                case AudioDeviceInfo.TYPE_LINE_DIGITAL:
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_HDMI:
                case AudioDeviceInfo.TYPE_HDMI_ARC:
                case AudioDeviceInfo.TYPE_HEARING_AID:
                case AudioDeviceInfo.TYPE_BLE_HEADSET:
                case AudioDeviceInfo.TYPE_BLE_SPEAKER:
                case AudioDeviceInfo.TYPE_BLE_BROADCAST:
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    private void releaseEffect() {
        if (mEffect != null) {
            try {
                mEffect.setEnabled(false);
                mEffect.release();
            } catch (Throwable ignored) {
            }
            mEffect = null;
        }
    }

    void update() {
        int profile = Settings.Global.getInt(
                mContext.getContentResolver(), KEY_SPEAKER_EQ, PROFILE_BALANCED);
        if (profile <= PROFILE_OFF || profile >= EQ_GAINS.length || isExternalOutputConnected()) {
            releaseEffect();
            return;
        }
        try {
            releaseEffect();
            DynamicsProcessing.Config cfg = buildConfig(profile);
            mEffect = new DynamicsProcessing(0, 0, cfg);
            mEffect.setEnabled(true);
            mRetryCount = 0;
            Log.i(TAG, "Applied speaker DynamicsProcessing profile=" + profile);
        } catch (Throwable t) {
            releaseEffect();
            Log.w(TAG, "DynamicsProcessing setup deferred: " + t.getMessage());
            if (mRetryCount < 5) {
                mRetryCount++;
                mHandler.postDelayed(this::update, 3000);
            }
        }
    }

    private static DynamicsProcessing.Config buildConfig(int profile) {
        float[] gains = EQ_GAINS[profile];
        DynamicsProcessing.Config.Builder builder = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, EQ_CUTOFFS.length,
                true, MBC_CUTOFFS.length,
                false, 0,
                true);

        DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, EQ_CUTOFFS.length);
        for (int i = 0; i < EQ_CUTOFFS.length; i++) {
            eq.setBand(i, new DynamicsProcessing.EqBand(true, EQ_CUTOFFS[i], gains[i]));
        }
        builder.setPreEqAllChannelsTo(eq);

        DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, true, MBC_CUTOFFS.length);
        float lowPre = (profile == PROFILE_BASS) ? 1.0f : 0.5f;
        float midPre = (profile == PROFILE_VOCAL) ? 1.0f : 0.0f;
        // Low band: compress loud bass (fast attack, 3:1 above -24 dB) instead of adding make-up
        // gain, so the boost only applies at moderate levels.
        mbc.setBand(0, new DynamicsProcessing.MbcBand(
                true, MBC_CUTOFFS[0], 3f, 80f, 3.0f, -24f, 6f, -90f, 1f, lowPre, 0f));
        mbc.setBand(1, new DynamicsProcessing.MbcBand(
                true, MBC_CUTOFFS[1], 4f, 80f, 2.0f, -18f, 6f, -90f, 1f, midPre, 0f));
        mbc.setBand(2, new DynamicsProcessing.MbcBand(
                true, MBC_CUTOFFS[2], 3f, 70f, 1.5f, -15f, 6f, -90f, 1f, 0f, 0f));
        builder.setMbcAllChannelsTo(mbc);

        DynamicsProcessing.Limiter limiter = new DynamicsProcessing.Limiter(
                true, true, 0, 1.0f, 60.0f, 10.0f, -3.0f, 0.0f);
        builder.setLimiterAllChannelsTo(limiter);
        // Headroom before the EQ boosts; the limiter (-3 dBFS) catches what is left.
        builder.setInputGainAllChannelsTo(profile == PROFILE_BASS ? -4.0f : -3.0f);
        return builder.build();
    }
}
