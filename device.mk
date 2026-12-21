DEVICE_PATH := device/nubia/nx733j
PRODUCT_SHIPPING_API_LEVEL := 35
PRODUCT_USE_DYNAMIC_PARTITIONS := true
$(call inherit-product, $(SRC_TARGET_DIR)/product/virtual_ab_ota/compression_with_xor.mk)
PRODUCT_SOONG_NAMESPACES += $(DEVICE_PATH) hardware/qcom-caf/bootctrl

PRODUCT_COPY_FILES += \
    $(DEVICE_PATH)/ramdisk/first_stage_ramdisk/fstab.qcom:$(TARGET_COPY_OUT_VENDOR_RAMDISK)/first_stage_ramdisk/fstab.qcom \
    $(DEVICE_PATH)/rc/recovery/init.recovery.qcom.rc:$(TARGET_COPY_OUT_RECOVERY)/root/init.recovery.qcom.rc \
    $(DEVICE_PATH)/rc/recovery/nx733j-usb-up.sh:$(TARGET_COPY_OUT_RECOVERY)/root/system/bin/nx733j-usb-up.sh

# Bluetooth classic profiles. The stock Android 15 vendor does not define the
# bluetooth.profile.* properties that the Android 16 Bluetooth module requires,
# so without them only LE Audio profiles run (no A2DP/HFP/AVRCP/HID/PAN, devices
# report "profiles: []" and pairing audio devices fails). Same list as AOSP
# reference products (device/google/cuttlefish/shared/phone/product.prop).
PRODUCT_PRODUCT_PROPERTIES += \
    bluetooth.device.class_of_device=90,2,12 \
    bluetooth.profile.asha.central.enabled=true \
    bluetooth.profile.a2dp.source.enabled=true \
    bluetooth.profile.avrcp.target.enabled=true \
    bluetooth.profile.gatt.enabled=true \
    bluetooth.profile.hfp.ag.enabled=true \
    bluetooth.profile.hid.device.enabled=true \
    bluetooth.profile.hid.host.enabled=true \
    bluetooth.profile.map.server.enabled=true \
    bluetooth.profile.opp.enabled=true \
    bluetooth.profile.pan.nap.enabled=true \
    bluetooth.profile.pan.panu.enabled=true \
    bluetooth.profile.pbap.server.enabled=true \
    ro.bluetooth.leaudio_switcher.supported=true \
    ro.bluetooth.leaudio.le_audio_connection_by_default=true \
    persist.bluetooth.leaudio.bypass_allow_list=true

# LCD proc node permissions (ZTE's init.rc imports init.vendor.rc, LOS' does not).
# NOTE: this must run as vendor_init, so the rc lives in the *prebuilt odm image*
# (nx733j-inputs/preserved-a16/odm.img: stock odm + /odm/etc/init/nubia-lcd.rc, source in
# device/nubia/nx733j/rc/). A copy under system_ext runs as init and is denied by SELinux.

# Recovery/fastbootd: slot metadata lives in the GPT attributes, read through the QTI boot
# control HAL. The vendor copy is not reachable from recovery, so ship the recovery build.
PRODUCT_PACKAGES += android.hardware.boot-service.qti.recovery

# Audio / telephony system props from the stock ZTE system, system_ext and product
# build.prop that the LOS images do not set. ro.audio.ihaladaptervendorextension_enabled
# makes the framework use the QTI AIDL audio HAL vendor extension (call state and
# voice-path parameters); the deep-buffer and offload props match the stock playback setup.
PRODUCT_SYSTEM_PROPERTIES += \
    ro.audio.ihaladaptervendorextension_enabled=true \
    ro.audio.monitorRotation=true \
    audio.deep_buffer.media=true \
    audio.offload.min.duration.secs=30 \
    audio.offload.video=true \
    audio.sys.mute.latency.factor=2 \
    audio.sys.noisy.broadcast.delay=500 \
    audio.sys.offload.pstimeout.secs=3 \
    audio.sys.routing.latency=0 \
    audio.timecheck.timeout_duration_ms=8000 \
    media.stagefright.audio.deep=false \
    tunnel.audio.encode=true \
    use.voice.path.for.pcm.voip=true \
    ro.telephony.sim_slots.count=2 \
    bluetooth.hfp.codec_aptx_voice.enabled=true \
    bluetooth.leaudio.dual_bidirection_swb.supported=true \
    persist.bluetooth.leaudio.notify.idle.during.call=true \
    ro.bluetooth.leaudio_offload.supported=true

# Side slider + camera button handling (system_server key handler, see parts/).
PRODUCT_PACKAGES += NubiaParts
DEVICE_PACKAGE_OVERLAYS += $(DEVICE_PATH)/overlay-lineage $(DEVICE_PATH)/overlay

# Stock QTI camera HAL (chi.override/libchifeature2) picks the minimal "pakala_gsi.xml" logical camera
# table (2 cameras only) when isRunningWithVendorEnhancedFramework() is false, i.e. when
# ro.vendor.qti.va_aosp.support is not set. Stock sets it in system build.prop; without it the
# extra cameras (ids 2-4) that NubiaCamera needs are never created.
# Also select media_profiles_sun.xml (cameras 0-4, 4K/8K) instead of the default media_profiles_V1_0.xml
# (cameras 0-1 only), which otherwise crashes NubiaCamera Video mode in CamcorderProfile.get(4, 6).
PRODUCT_SYSTEM_PROPERTIES += \
    ro.vendor.qti.va_aosp.support=1 \
    ro.media.xml_variant.profiles=_sun

# Nubia camera app and its transferclient shared library (see Android.bp).
PRODUCT_PACKAGES += \
    NubiaCamera \
    vendor.zte.hardware.camera.transferclient
PRODUCT_COPY_FILES += \
    $(DEVICE_PATH)/prebuilt/NubiaCamera/default-permissions-nubiacamera.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/default-permissions/default-permissions-nubiacamera.xml \
    $(DEVICE_PATH)/prebuilt/NubiaCamera/privapp_allowlist_com.android.camera.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/privapp-permissions-nubiacamera.xml \
    $(DEVICE_PATH)/prebuilt/NubiaCamera/vendor.zte.hardware.camera.transferclient.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/vendor.zte.hardware.camera.transferclient.xml

# Under-display fingerprint illumination is handled natively by NubiaParts (KeyHandler + PartsApp).

# Generate this using extract-files.py after reviewing proprietary-files.txt.
$(call inherit-product, vendor/nubia/nx733j/nx733j-vendor.mk)

# HALs, overlays, init and vendor properties must be ported from the audited
# stock configuration. Do not inherit the TWRP product or another OEM's tree.

# Stock audio apps replaced by NubiaParts SpeakerAudioEnhancer (DynamicsProcessing).
# DtsUltraMagic removed (AudioFX suppressed via NubiaParts overrides).

# Ported stock ZTE/Nubia apps (game suite, charge separation, gestures, key mapping, thermal, power save).
PRODUCT_PACKAGES += \
    GestureZte \
    KeyMapCenter \
    GameSpace \
    GamePi \
    \
    ThermalBridge \
    GameAssist \
    GameFloatWindow \
    GameAIAsst \
    GameCardAssist \
    GameHelperLine \
    GamePluginTrigger \
    ThermalAction

PRODUCT_COPY_FILES += \
    $(DEVICE_PATH)/prebuilt/ZtePorts/privapp-permissions-zteports.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/privapp-permissions-zteports.xml

# ThermalAction is a system_ext priv-app, so its allowlist must also be read from system_ext.
PRODUCT_COPY_FILES += \
    $(DEVICE_PATH)/prebuilt/ZtePorts/privapp-permissions-zteports.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/privapp-permissions-zteports.xml

# Google apps (MindTheGapps, branch baklava = Android 16), see vendor/gapps.
$(call inherit-product, vendor/gapps/arm64/arm64-vendor.mk)

# ZTE framework extension on the boot classpath (see Android.bp: zte-framework-ext)
PRODUCT_BOOT_JARS += platform:zte-framework-ext

# Hidden-API allowlist for the ported ZTE apps
PRODUCT_COPY_FILES += $(LOCAL_PATH)/prebuilt/ZtePorts/hiddenapi-whitelist-zteports.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/sysconfig/hiddenapi-whitelist-zteports.xml

# batch 2 stock ports (debloated: EMode, SplitScreenGroup, NubiaGameLab, NubiaGameNotes omitted)
PRODUCT_PACKAGES += \
    NubiaGamepad \
    NubiaGameHelperModule \
    NubiaProjectionScreen
PRODUCT_PACKAGES += zte-framework-ext
PRODUCT_PACKAGES += libnubia_runtime

# batch 3 stock ports (debloated: ZteLiveWallpaper, NubiaPhotoEditor, FloatAssist omitted)
PRODUCT_PACKAGES += \
    ZteScreenshot \
    VirtualGameHandle

PRODUCT_COPY_FILES += $(LOCAL_PATH)/prebuilt/ZtePorts/privapp-permissions-zteports-sysext.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/privapp-permissions-zteports-sysext.xml

# Pixel-style Google apps from stock
PRODUCT_PACKAGES += \
    GboardGoogle \
    PhotosGoogle \
    DialerGoogle \
    MessagesGoogle \
    ContactsGoogle \
    CalendarGoogle \
    CalculatorGoogle \
    AndroidSystemIntelligence \
    PrivateComputeServices \
    Turbo \
    PersonalSafety \
    Gemini

# Fonts and icon shape styles selectable in Settings -> Display -> Appearance
PRODUCT_PACKAGES += \
    FontLatoOverlay \
    FontRubikOverlay \
    FontGoogleSansOverlay \
    FontNotoSerifSourceOverlay \
    IconShapeCircleOverlay \
    IconShapeSquircleOverlay \
    IconShapeRoundedRectOverlay \
    IconShapePebbleOverlay \
    IconShapeTeardropOverlay \
    IconShapeVesselOverlay \
    IconShapeArchOverlay
PRODUCT_COPY_FILES += $(LOCAL_PATH)/prebuilt/GoogleApps/privapp-permissions-google-comms-suite.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/privapp-permissions-google-comms-suite.xml
PRODUCT_PACKAGES += TrichromeLibrary64 ChromeGoogle

# Removable eSIM (external eUICC chips in a SIM slot): OpenEUICC as LPA. The phone has no embedded eUICC.
PRODUCT_PACKAGES += OpenEUICC
PRODUCT_COPY_FILES += frameworks/native/data/etc/android.hardware.telephony.euicc.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/android.hardware.telephony.euicc.xml
PRODUCT_COPY_FILES += $(LOCAL_PATH)/prebuilt/pixel/pixel-features.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/sysconfig/pixel-features.xml
PRODUCT_PACKAGES += IrRemote

# Official Pixel lockscreen clocks, Pixel Launcher, WallpaperPicker, Wallpapers, Weather, DeskClock, SoundPicker, Hotword DSP
PRODUCT_PACKAGES += \
    SystemUIClocks-BigNum \
    SystemUIClocks-Calligraphy \
    SystemUIClocks-Growth \
    SystemUIClocks-Inflate \
    SystemUIClocks-Metro \
    SystemUIClocks-NumOverlap \
    SystemUIClocks-Weather \
    NexusLauncherRelease \
    NexusLauncherA17CompatOverlay \
    WallpaperPickerGoogleRelease \
    WallpaperPickerA17CompatOverlay \
    MagicPortraitWallpapers \
    PixelThemesStub2025_and_newer \
    PixelWallpapers2025 \
    PixelLiveWallpaperPrebuilt \
    WallpaperEffect \
    WallpaperAIPrebuilt \
    WallpaperEmojiPrebuilt \
    WeatherPixelPrebuilt \
    PrebuiltDeskClockGoogle \
    SoundPickerPrebuilt \
    NowPlayingPrebuilt \
    RecorderPrebuilt \
    FilesGoogle \
    SettingsIntelligenceGooglePrebuilt \
    com.android.hotwordenrollment.common.util \
    HotwordEnrollmentXGoogleHEXAGON_WIDEBAND \
    HotwordEnrollmentYGoogleHEXAGON_WIDEBAND

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/prebuilt/PixelApps/privapp-permissions-pixel-system_ext.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/privapp-permissions-pixel-system_ext.xml \
    $(LOCAL_PATH)/prebuilt/PixelApps/privapp-permissions-pixel-product.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/privapp-permissions-pixel-product.xml \
    $(LOCAL_PATH)/prebuilt/PixelApps/default-permissions-pixel-extra.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/default-permissions/default-permissions-pixel-extra.xml \
    $(LOCAL_PATH)/prebuilt/GoogleApps/hotword/com.android.hotwordenrollment.common.util.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/com.android.hotwordenrollment.common.util.xml \
    $(LOCAL_PATH)/prebuilt/PixelNowPlaying/nowplaying.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/sysconfig/nowplaying.xml \
    $(LOCAL_PATH)/prebuilt/PixelNowPlaying/ambient/matcher_tah.leveldb:$(TARGET_COPY_OUT_PRODUCT)/etc/ambient/matcher_tah.leveldb \
    $(LOCAL_PATH)/prebuilt/PixelNowPlaying/firmware/music_detector.descriptor:$(TARGET_COPY_OUT_PRODUCT)/etc/firmware/music_detector.descriptor \
    $(LOCAL_PATH)/prebuilt/PixelNowPlaying/firmware/music_detector.sound_model:$(TARGET_COPY_OUT_PRODUCT)/etc/firmware/music_detector.sound_model \
    $(LOCAL_PATH)/prebuilt/PixelNowPlaying/firmware/music_detector.sound_model_tflite:$(TARGET_COPY_OUT_PRODUCT)/etc/firmware/music_detector.sound_model_tflite

# Pixel default sounds (must appear after vendor/lineage so later build.prop lines win at init).
PRODUCT_PRODUCT_PROPERTIES += \
    ro.config.ringtone=The_next_adventure.ogg \
    ro.config.notification_sound=Kernel.ogg \
    ro.config.alarm_alert=Fresh_morning.ogg \
    persist.rcs.supported=1 \
    ro.com.google.ime.theme_id=5 \
    ro.com.google.ime.bs_theme=true \
    ro.support_one_handed_mode=true \
    ro.com.google.cdb.spa1=bsxasm1 \
    ro.bbt.support.circle2search=true \
    sys.brightness.disable_gamma_conversion=true

