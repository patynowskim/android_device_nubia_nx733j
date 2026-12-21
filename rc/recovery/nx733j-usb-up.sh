#!/system/bin/sh
# NX733J recovery: bring up ADSP (pmic_glink/UCSI) and the dwc3 peripheral role.
log() { echo "<6>nx733j-usb-up: $*" > /dev/kmsg; }
slot=$(getprop ro.boot.slot_suffix)
if ! grep -q ' /firmware ' /proc/mounts; then
  mount -t vfat -o ro,shortname=lower,uid=1000,gid=1000,dmask=227,fmask=337 \
    /dev/block/bootdevice/by-name/modem$slot /firmware && log "modem$slot mounted" || log "modem mount failed"
fi
i=0; while [ ! -e /sys/kernel/boot_adsp/ssr ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i+1)); done
echo 1 > /sys/kernel/boot_adsp/ssr && log "adsp boot requested"
m=/sys/bus/platform/devices/a600000.ssusb/mode
udc=$(getprop sys.usb.controller); [ -n "$udc" ] || udc=a600000.dwc3
i=0; while [ ! -e /sys/class/udc/$udc ] && [ $i -lt 100 ]; do
  [ $((i % 20)) = 0 ] && { echo idle > $m; sleep 0.2; echo peripheral > $m; }
  sleep 0.1; i=$((i+1))
done
log "mode=$(cat $m) udc=$(ls /sys/class/udc)"

# vbmeta*/dtbo* carry a vendor-only label on Android; in recovery they are plain block_device,
# which fastbootd may not write. Relabel the nodes (recovery tmpfs /dev only) so
# `fastboot flash vbmeta|vbmeta_system|dtbo` works.
for p in vbmeta_a vbmeta_b vbmeta_system_a vbmeta_system_b dtbo_a dtbo_b; do
  n=$(readlink -f /dev/block/by-name/$p) && [ -b "$n" ] && chcon u:object_r:boot_block_device:s0 "$n"
done
