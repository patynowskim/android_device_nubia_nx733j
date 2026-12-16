# LineageOS 23.2 for Nubia Z70S Ultra (`NX733J`)

Device configuration for **Nubia Z70S Ultra (`NX733J` / Qualcomm Snapdragon 8 Elite `SM8750` `sun`)**, running **LineageOS 23.2 (Android 16)** as a daily-driver build with Pixel UI/features, ported OEM hardware apps, and hardware-calibrated audio/haptics.

## Hardware Specifications

| Component | Details |
|---|---|
| **SoC** | Qualcomm Snapdragon 8 Elite (`SM8750` / `sun`) |
| **Display** | 6.85" AMOLED, `1216 x 2688`, 60 / 90 / 120 / 144 Hz, HDR10 / HLG, Color modes (`Natural`, `Boosted`, `Saturated`, `Adaptive`), `LiveDisplay` HSIC adjustment |
| **Memory & Storage** | 16 GB LPDDR5X RAM (`12 GB` zram), UFS 4.0 |
| **Biometrics** | Optical Under-Display Fingerprint (custom HBM + luminance-matched mask compensation in `KeyHandler` + `PartsApp`) |
| **Cameras** | 5-camera array via ported stock `NubiaCamera` (`ro.vendor.qti.va_aosp.support=1`) |
| **Audio** | Stereo speakers + Awinic `aw882xx` amps, 11-band microphone-calibrated `DynamicsProcessing` DSP (`SpeakerAudioEnhancer`, `DTS:X Ultra` & `AudioFX` removed) |
| **Haptics** | Awinic `aw8692x` LRA (`f0 = 165.5 Hz`), `0xD4` default gain + RAM-index-tuned AOSP patterns |
| **Connectivity** | `WCN7861` Wi-Fi 7 (STA+STA concurrency, 6 GHz WPA3/SAE SoftAP), Bluetooth 5.4 / LE Audio, Dual nano-SIM, `ST54L` NFC, Consumer IR emitter |
| **Battery & Charging** | 6600 mAh, bypass charge separation, charge limit, turbo charge (`NubiaDeviceService` + QS tiles) |
| **USB / Video** | USB-C DisplayPort (`config_isDesktopModeSupported=true`) |
| **Kernel** | Stock Google GKI `android15-6.6` (`6.6.92-ab13944661`) + preserved stock `vendor`, `odm`, `vendor_dlkm`, `system_dlkm` |

## What Works & Features

- **Boot & SELinux:** Enforcing SELinux on slot A (`super` non-virtual A/B with `lpmake`, leaving stock MyOS on slot B as fallback).
- **Nubia Hardware Controls (`NubiaParts` & native Settings):**
  - Side slider & two-stage Camera key (31 custom actions, double full-press, half-press hold delay, native camera passthrough, screen-off actions, `NubiaParts` Material 3 UI under *System -> Buttons -> Additional buttons*).
  - Battery controls integrated into Settings (Charge Separation, auto-enable at level, auto-off, charge limit, Turbo Charge) + 5 Quick Settings tiles.
  - Gestures, Game Space, KeyMapCenter, Gamepad, Material You IR Remote, OpenEUICC (under *Network & internet*).
- **Pixelified Experience:**
  - `NexusLauncherRelease`, `WallpaperPickerGoogleRelease`, Pixel clocks (`SystemUIClocks-*`), `MagicPortraitWallpapers` (patched non-SVE TFLite lib for Oryon), `SoundPickerPrebuilt` + Pixel sounds, `RecorderPrebuilt`, `FilesGoogle` (with `DocumentsUI` launcher icon hidden while keeping SAF intact), `AndroidSystemIntelligence`, Circle to Search, Google Dialer / Messages / Photos / Chrome / Gboard / SafetyHub.
- **Display & Tuning:**
  - Linearized brightness slider curve (`sys.brightness.disable_gamma_conversion=true`), transparent default navigation bar (`config_navBarDefaultTransparent=true`), `LiveDisplay` `PictureAdjustment`, 60–144 Hz refresh rate selector, pure black dark theme & system font/icon shape selectors.

## Repositories & Architecture

- **Device tree:** [`patynowskim/android_device_nubia_nx733j`](https://github.com/patynowskim/android_device_nubia_nx733j)
- **Vendor stub:** [`patynowskim/proprietary_vendor_nubia_nx733j`](https://github.com/patynowskim/proprietary_vendor_nubia_nx733j) — intentionally minimal (Soong namespace stub only), because `vendor`, `odm`, `vendor_dlkm`, `system_dlkm`, kernel `Image`, `dtb`, and `dtbo` are consumed as preserved stock images via `NX733J_PROVIDER_DIR` / `NX733J_PRESERVED_MK` (`BoardConfigBringup.mk`), while ported system/product APKs live in `prebuilt/` (excluded from Git via `.gitignore` when exceeding GitHub's file size limit).
- **Platform patches:** [`patynowskim/nx733j_lineage_patches`](https://github.com/patynowskim/nx733j_lineage_patches) (`frameworks/base`, `lineage-sdk`, `Settings`, `LineageParts`, `build/soong`, `Permission`, `overlays/Lineage`, plus `apply-patches.sh` and `nx733j.xml`).

## Building

1. Sync LineageOS (`lineage-23.2`) with `nx733j.xml` from `nx733j_lineage_patches` in `.repo/local_manifests/`.
2. Populate large binary prebuilt APKs (`*.apk`, `matcher_tah.leveldb`) under `prebuilt/`, plus provide private inputs required by `BoardConfigBringup.mk` (`NX733J_PROVIDER_DIR`, `NX733J_AVB_KEYS_DIR`, `NX733J_PRESERVED_MK`).
3. Apply platform patches via `apply-patches.sh`.
4. Build:
   ```bash
   source build/envsetup.sh
   breakfast nx733j
   m bacon
   ```
5. Pack `super.img` (preserving stock slot B) and flash via EDL (`9008`).

## Acknowledgements / Base

- Initial offline device bring-up structure, partition/boot/ELF/CRC audits (`docs/`, `tools/`), and `BoardConfigBringup.mk` adapter were based on [`DrakiSama/android_device_nubia_nx733j`](https://github.com/DrakiSama/android_device_nubia_nx733j).
