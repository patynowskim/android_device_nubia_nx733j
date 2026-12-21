# NX733J LineageOS recovery (A17)

`recovery_a` holds the tree-built `recovery.img` (kernel-less header v4; ABL pairs it with
`boot_a`'s kernel and `vendor_boot_a`'s ramdisks + `modules.load.recovery`).

## What was broken and why

| Symptom | Cause | Fix |
|---|---|---|
| Stuck on the Nubia logo, no adb/fastboot | `recovery` SIGSEGV every 5 s in `gr_clear()`: with no `TARGET_RECOVERY_PIXEL_FORMAT` minui's DRM backend allocates RGB565 dumb buffers (bpp 16) but draws 32-bit pixels, so the first clear runs exactly one buffer past the mapping | `TARGET_RECOVERY_PIXEL_FORMAT := RGBX_8888` (BoardConfig.mk) |
| No USB gadget at all | generic recovery `init.rc` only builds the configfs gadget with `sys.usb.configfs=1` and binds `${sys.usb.controller}` | `rc/recovery/init.recovery.qcom.rc` |
| fastbootd on screen but nothing enumerates | dwc3-msm takes its role from pmic_glink/UCSI on the ADSP; Android boots the ADSP from the vendor firmware mount, recovery has neither, so `a600000.ssusb/mode` stays `none` and `/sys/class/udc` is empty | `rc/recovery/nx733j-usb-up.sh`: mount `modem_<slot>` at `/firmware`, kick `/sys/kernel/boot_adsp/ssr`, cycle the dwc3 role |
| fastbootd: `slot-count:0`, no partitions | slot state is in the GPT attributes, read through the QTI boot control HAL; the vendor copy is not reachable from recovery | `android.hardware.boot-service.qti.recovery` (+ `hardware/qcom-caf/bootctrl` namespace), started explicitly in `on init` (it is class `early_hal`, which recovery never starts) and `permissive hal_bootctl_default` in the recovery policy only (GPT LUNs are plain `block_device` there; neverallows forbid both direct access and running it as `recovery`) |
| fastbootd: logical partitions "not found" | `by-name/super`, `misc`, ... get their platform labels only from vendor_file_contexts, absent in the recovery policy | same labels repeated in `sepolicy/private/file_contexts` (identical to vendor, so no effect on Android). `vbmeta*`/`dtbo*` (vendor type on Android) are relabelled to `boot_block_device` by `nx733j-usb-up.sh` inside recovery only |

`nx733j-usb-up.sh` runs in the `recovery` domain: init may not write generic `sysfs`
(`init.te` neverallow) and the recovery policy has no vendor labels for those nodes.
`sepolicy/private/recovery_usb.te` only lets ueventd read the vfat firmware mount.

## Debugging recovery without USB

ramoops/pstore does **not** survive a reboot on this board (XBL clears it), and EDL wipes RAM.
What works:

1. Enter recovery without writing the BCB: a static helper doing
   `reboot(LINUX_REBOOT_CMD_RESTART2, "recovery")` (PON reason only). A long Power press then
   returns to Android instead of looping into recovery.
2. Append a cpio overlay (kernel accepts concatenated lz4 archives) with an extra
   `init.recovery.qcom.rc` service (`seclabel u:r:recovery:s0`) that dumps
   dmesg/ps/props/D-state stacks to the raw `rawdump` partition (find it via
   `/sys/class/block/*/uevent` `PARTNAME=`, `mknod` – by-name links may not exist yet).
3. Backlight writes at `early-init` / `init` / `fs` give a visible progress marker.
4. For native crashes without crash_dump: a static ptrace runner (`override` the `recovery`
   service) that logs regs, fault address and an FP backtrace to `/dev/kmsg`; symbolize with
   the unstripped `librecovery_ui.so` from `out/soong/.intermediates`.
