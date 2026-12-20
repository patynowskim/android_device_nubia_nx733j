# Adaptador de activación del build NX733J (revisado 2026-09-26).
# Documentación: docs/BUILD-ADAPTER.md. Evidencias: docs/KERNEL-PROVIDER.md,
# docs/AVB-DEV-KEYS.md, docs/PRESERVED-PROFILE-INTEGRATION.md.
#
# Entradas privadas obligatorias (fuera del repositorio; sin ellas el build se
# detiene con un error explícito en vez de producir una imagen accidental):
#   NX733J_PROVIDER_DIR  paquete stock verificado: kernel/Image, dtb/*.dtb,
#                        dtbo/dtbo.img (18 MiB), modules/vendor_boot/lib/modules,
#                        reference/bootconfig y listas de carga.
#   NX733J_AVB_KEYS_DIR  claves AVB de desarrollo (tools/generate_dev_avb_keys.sh).
# Entrada privada opcional:
#   NX733J_PRESERVED_MK  fragmento con BOARD_PREBUILT_*IMAGE (perfil preservado).

ifeq ($(strip $(NX733J_PROVIDER_DIR)),)
$(error NX733J_PROVIDER_DIR no está definido: apunta al paquete privado del proveedor stock)
endif
ifeq ($(strip $(NX733J_AVB_KEYS_DIR)),)
$(error NX733J_AVB_KEYS_DIR no está definido: genera claves con tools/generate_dev_avb_keys.sh)
endif

# --- Kernel provider (6.18 prebuilt boot image override + fallback GKI Image for recovery) ---
TARGET_PREBUILT_KERNEL := $(NX733J_PROVIDER_DIR)/kernel/Image
ifneq ($(strip $(NX733J_PREBUILT_BOOTIMAGE)),)
BOARD_PREBUILT_BOOTIMAGE := $(NX733J_PREBUILT_BOOTIMAGE)
endif
BOARD_KERNEL_IMAGE_NAME := Image
# Los módulos stock se conservan byte por byte (firmas y metadatos).
BOARD_DO_NOT_STRIP_VENDOR_MODULES := true
BOARD_DO_NOT_STRIP_VENDOR_RAMDISK_MODULES := true

# DTB NX733J: entrada .dtb única verificada; se empaqueta en vendor_boot.
BOARD_INCLUDE_DTB_IN_BOOTIMG := true
BOARD_PREBUILT_DTBIMAGE_DIR := $(NX733J_PROVIDER_DIR)/dtb

# DTBO: contenedor interno de 18 MiB con footer reconocible por avbtool; el
# descriptor se recalcula durante el empaquetado.
BOARD_PREBUILT_DTBOIMAGE := $(NX733J_PROVIDER_DIR)/dtbo/dtbo.img

# Bootconfig stock auditado (232 bytes); su alcance está documentado en
# docs/BOOT-AUDIT.md. El módulo fsgen de Soong (Android 16) resuelve
# Boot_config_file relativo al directorio del módulo y no acepta el archivo;
# las líneas idénticas se declaran como lista (sin el \n final del stock:
# diferencia cosmética, no funcional). Detalle en docs/BUILD-ADAPTER.md.
# Bootconfig and vendor_cmdline matching stock enforcing configuration.
BOARD_KERNEL_CMDLINE := video=vfb:640x400,bpp=32,memsize=3072000 nosoftlockup console=ttynull qcom_geni_serial.con_enabled=0
BOARD_BOOTCONFIG := \
    androidboot.hardware=qcom \
    androidboot.memcg=1 \
    androidboot.usbcontroller=a600000.dwc3 \
    androidboot.load_modules_parallel=true \
    androidboot.hypervisor.protected_vm.supported=true \
    androidboot.vendor.qspa=true \
    androidboot.serialconsole=0

# userdebug/eng: capture modem diag from the first second of boot; kept only when RF fails
# (odm/etc/init/nx733j-modemdiag.rc, modemwd/). Not in user builds.
ifneq ($(TARGET_BUILD_VARIANT),user)
BOARD_BOOTCONFIG += androidboot.nx733j_mdiag=11
endif

# --- Vendor ramdisk: módulos stock con listas separadas normal/recovery ---
# 306 módulos; listas de 106/303 entradas (docs/RAMDISK-LOAD-AUDIT.md).
BOARD_VENDOR_RAMDISK_KERNEL_MODULES := \
    $(wildcard $(NX733J_PROVIDER_DIR)/modules/vendor_boot/lib/modules/*.ko)
BOARD_VENDOR_RAMDISK_KERNEL_MODULES_LOAD := \
    $(shell cat $(NX733J_PROVIDER_DIR)/reference/modules.load.boot)
BOARD_VENDOR_RAMDISK_RECOVERY_KERNEL_MODULES_LOAD := \
    $(shell cat $(NX733J_PROVIDER_DIR)/reference/modules.load.recovery)
# Metadatos depmod del ramdisk: generados por Soong (modules.dep/alias/softdep).
# Blocklist stock verbatim (62 líneas); formato `blocklist <mod>` verificado
# contra el procesado de Soong (build/soong/kernel/prebuilt_kernel_modules.go).
BOARD_VENDOR_RAMDISK_KERNEL_MODULES_BLOCKLIST_FILE := \
    $(DEVICE_PATH)/ramdisk/lib/modules/modules.blocklist
# El fstab de primera etapa se instala vía PRODUCT_COPY_FILES en device.mk
# (patrón goldfish).

# --- AVB: cadena completa con claves de desarrollo explícitas ---
# Sin claves OEM ni test keys; política en docs/AVB-DEV-KEYS.md.
BOARD_AVB_ENABLE := true
BOARD_AVB_ALGORITHM := SHA256_RSA4096
BOARD_AVB_KEY_PATH := $(NX733J_AVB_KEYS_DIR)/root.pem
# Índice de rollback de desarrollo, fijo y explícito (no imita índices stock).
BOARD_AVB_ROLLBACK_INDEX := 1

# El ABL de ZTE marca el slot como unbootable con vbmeta Flags 0 firmado con
# clave no OEM (aun desbloqueado). Flags 2 (VERIFICATION_DISABLED) es lo que
# arranca en el NX733J (igual que las imágenes A16/A17 verificadas).
BOARD_AVB_MAKE_VBMETA_IMAGE_ARGS += --flags 2

# Particiones encadenadas hacia vbmeta raíz: vbmeta_system:2 y boot:3.
# recovery, init_boot, vendor_boot, dtbo y las imágenes preservadas
# (vendor, odm, vendor_dlkm, system_dlkm) van embebidas como descriptores
# directos dentro de vbmeta (evitar cadena RSA-4096 en recovery mantiene
# vbmeta.img <= 8192 bytes para el límite del ABL NX733J; los descriptores
# de vendor/odm/*_dlkm los añade automáticamente build/make/core/Makefile).
# Rollback indices >= stock TrustZone floors (boot loc3 >= 1764547200,
# vbmeta_system loc2 >= 1777593600).
BOARD_AVB_BOOT_KEY_PATH := $(NX733J_AVB_KEYS_DIR)/boot.pem
BOARD_AVB_BOOT_ALGORITHM := SHA256_RSA4096
BOARD_AVB_BOOT_ROLLBACK_INDEX := 1780000000
BOARD_AVB_BOOT_ROLLBACK_INDEX_LOCATION := 3
BOARD_AVB_BOOT_ADD_HASH_FOOTER_ARGS += --prop com.android.build.boot.security_patch:$(PLATFORM_SECURITY_PATCH)

# vbmeta_system encadenado: system, system_ext y product reconstruidos con
# hashtrees nuevos; el descriptor lo incluye el build desde cada imagen.
BOARD_AVB_VBMETA_SYSTEM := system system_ext product
BOARD_AVB_VBMETA_SYSTEM_KEY_PATH := $(NX733J_AVB_KEYS_DIR)/vbmeta_system.pem
BOARD_AVB_VBMETA_SYSTEM_ALGORITHM := SHA256_RSA4096
BOARD_AVB_VBMETA_SYSTEM_ROLLBACK_INDEX := 1780000000
BOARD_AVB_VBMETA_SYSTEM_ROLLBACK_INDEX_LOCATION := 2

BOARD_AVB_SYSTEM_ADD_HASHTREE_FOOTER_ARGS += --hash_algorithm sha256
BOARD_AVB_SYSTEM_EXT_ADD_HASHTREE_FOOTER_ARGS += --hash_algorithm sha256
BOARD_AVB_PRODUCT_ADD_HASHTREE_FOOTER_ARGS += --hash_algorithm sha256
BOARD_AVB_SYSTEM_ROLLBACK_INDEX := 1780000000
BOARD_AVB_SYSTEM_EXT_ROLLBACK_INDEX := 1780000000
BOARD_AVB_PRODUCT_ROLLBACK_INDEX := 1780000000

# --- Perfil preservado (opcional): vendor/odm/DLKM como imágenes prebuilt ---
# El fragmento privado define BOARD_PREBUILT_*IMAGE y no se incluye solo.
ifneq ($(strip $(NX733J_PRESERVED_MK)),)
-include $(NX733J_PRESERVED_MK)
endif

# Con imágenes preservadas, build/make/core/Makefile (check-and-set-avb-args)
# ya añade --include_descriptors_from_image para vendor, odm, vendor_dlkm y
# system_dlkm; no duplicarlos aquí para mantener vbmeta.img <= 8192 bytes.
