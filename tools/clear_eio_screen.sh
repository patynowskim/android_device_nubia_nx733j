#!/bin/sh
# Clear the red ABL "Your device is corrupt" (EIO) screen on NX733J.
# Reboots with restart reason "dm-verity enforcing" (PON 0x05); see docs/ABL-EIO-RED-SCREEN.md.
set -e
ADB=${ADB:-adb}
if [ "$("$ADB" shell id -u | tr -d '\r')" = 0 ]; then
    "$ADB" shell 'setprop sys.powerctl "reboot,dm-verity enforcing"'
else
    "$ADB" shell "su -c 'setprop sys.powerctl \"reboot,dm-verity enforcing\"'"
fi
echo "Rebooting with reason 'dm-verity enforcing'."
