DEVICE_PATH := device/nubia/nx733j
TARGET_ARCH := arm64
TARGET_ARCH_VARIANT := armv8-a
TARGET_CPU_ABI := arm64-v8a
TARGET_CPU_VARIANT := generic
TARGET_CPU_VARIANT_RUNTIME := oryon
TARGET_BOARD_PLATFORM := sun
TARGET_BOOTLOADER_BOARD_NAME := sun
TARGET_NO_BOOTLOADER := true

# Display: 6.85" AMOLED 2688x1216 (manufacturer spec, NX733J). Consumed by the
# LOS bootanimation genrule (lineage_bootanimation height/width via
# vendor/lineage/config/BoardConfigSoong.mk); empty values break
# gen-bootanimation.sh ([ "" -lt "" ]).
TARGET_SCREEN_WIDTH := 1216
TARGET_SCREEN_HEIGHT := 2688
# Provisional: charger-icon density bucket only (~431 ppi -> xxhdpi).
# Verify on-device later (adb shell wm density) and align ro.sf.lcd_density
# when vendor properties are ported.
TARGET_SCREEN_DENSITY := 520
TARGET_BOOTANIMATION := $(DEVICE_PATH)/prebuilt/pixel/bootanimation-dark.zip

# Header sizes/format verified from installed images; see stock/boot-audit.json.
BOARD_BOOT_HEADER_VERSION := 4
# init_boot stock tambien es header v4 (stock/boot-audit.json); el modulo fsgen
# de Soong (Android 16) exige esta variable por separado.
BOARD_INIT_BOOT_HEADER_VERSION := 4
# mkbootimg does not derive its CLI header version from the board variable.
# init_boot has a separate argument list; see docs/BOOT-BUILD-COMPOSITION.md.
BOARD_MKBOOTIMG_ARGS += --header_version $(BOARD_BOOT_HEADER_VERSION)
BOARD_MKBOOTIMG_INIT_ARGS += --header_version $(BOARD_BOOT_HEADER_VERSION)
BOARD_KERNEL_PAGESIZE := 4096
# Stock vendor_boot stores absolute load addresses. Base zero is the chosen
# mkbootimg representation of those values, not a GPT/flash offset.
BOARD_KERNEL_BASE := 0x00000000
BOARD_MKBOOTIMG_ARGS += --kernel_offset 0x00008000
BOARD_MKBOOTIMG_ARGS += --ramdisk_offset 0x01000000
BOARD_MKBOOTIMG_ARGS += --tags_offset 0x00000100
BOARD_MKBOOTIMG_ARGS += --dtb_offset 0x01f00000
BOARD_RAMDISK_USE_LZ4 := true
BOARD_EXCLUDE_KERNEL_FROM_RECOVERY_IMAGE := true
AB_OTA_UPDATER := true
# OTA scope for the Route-B logical-slot-A flash. The dynamic-partition group
# "qti_dynamic_partitions" (system system_ext product vendor odm vendor_dlkm
# system_dlkm) must be COMPLETE in the payload: delta_generator's
# ValidateDynamicPartitionMetadata() rejects a partial group (a 3-partition
# minimal OTA aborts with "Cannot find partition vendor ... in
# qti_dynamic_partitions_partition_list"). So all 7 dynamic partitions are
# included: LOS system/system_ext/product plus the preserved stock
# vendor/odm/dlkm (byte-identical to what slot A already holds, so the rewrite
# is a no-op). recovery (TWRP), vbmeta/vbmeta_system (hashtree-disabled dev-key)
# and the physical boot partitions (boot/init_boot/vendor_boot/dtbo, already
# flashed via EDL) are EXCLUDED so they are not overwritten. The full
# 14-partition scope remains provisional and is kept as *.zip.bak for reference.
AB_OTA_PARTITIONS := system system_ext product vendor odm vendor_dlkm system_dlkm

BOARD_BOOTIMAGE_PARTITION_SIZE := 100663296
BOARD_INIT_BOOT_IMAGE_PARTITION_SIZE := 8388608
BOARD_VENDOR_BOOTIMAGE_PARTITION_SIZE := 100663296
BOARD_RECOVERYIMAGE_PARTITION_SIZE := 104857600
TARGET_RECOVERY_FSTAB := $(DEVICE_PATH)/ramdisk/first_stage_ramdisk/fstab.qcom
# minui: without an explicit format the DRM backend allocates RGB565 dumb buffers while the
# drawing code writes 32-bit pixels -> gr_clear() runs past the buffer and recovery SIGSEGVs
# right after the panel turns on (no UI, no adb).
TARGET_RECOVERY_PIXEL_FORMAT := RGBX_8888
BOARD_DTBOIMG_PARTITION_SIZE := 25165824
BOARD_SUPER_PARTITION_SIZE := 17179869184
BOARD_SUPER_PARTITION_GROUPS := qti_dynamic_partitions
BOARD_QTI_DYNAMIC_PARTITIONS_SIZE := 17175674880
BOARD_QTI_DYNAMIC_PARTITIONS_PARTITION_LIST := system system_ext product vendor odm vendor_dlkm system_dlkm

TARGET_COPY_OUT_VENDOR := vendor
TARGET_COPY_OUT_ODM := odm
TARGET_COPY_OUT_PRODUCT := product
TARGET_COPY_OUT_SYSTEM_EXT := system_ext
TARGET_COPY_OUT_VENDOR_DLKM := vendor_dlkm
TARGET_COPY_OUT_SYSTEM_DLKM := system_dlkm
# Stock super and mounted filesystems agree; see stock/first-stage-mount-observation.json.
# Explicit types also enable separate product/system_ext image construction.
BOARD_SYSTEMIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_SYSTEM_EXTIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_PRODUCTIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_VENDORIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_ODMIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_VENDOR_DLKMIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_SYSTEM_DLKMIMAGE_FILE_SYSTEM_TYPE := erofs
TARGET_USERIMAGES_USE_EXT4 := true
TARGET_USERIMAGES_USE_F2FS := true
BOARD_USES_METADATA_PARTITION := true

SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/private

# Allow device product overrides to replace default lineage ringtone/sound properties cleanly.
BUILD_BROKEN_DUP_SYSPROP := true

# Mandatory, intentionally absent until kernel, AVB chain, SEPolicy and HAL
# choices have been verified. Prevent producing an accidentally flashable ROM.
include $(DEVICE_PATH)/BoardConfigBringup.mk
include vendor/nubia/nx733j/BoardConfigVendor.mk
