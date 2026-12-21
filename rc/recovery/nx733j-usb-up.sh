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
