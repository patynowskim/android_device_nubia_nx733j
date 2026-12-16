#!/system/bin/sh
# NX733J slot-A boot-failure diagnostic (TEMP — remove before final build).
#
# Snapshots the kernel ring buffer (dmesg: kernel + init + SELinux avc) AND the
# logcat buffers onto the logdump raw block device, once per second, with sync so
# the latest snapshot is persisted on flash. Read back via EDL (`edl.py rs` /
# `r logdump`) after the slot-A boot fails and ABL falls back to slot B.
#
# logdump is flash-backed (UFS), unlike pstore/ramoops which lives in DRAM and is
# bit-rotted on this device. The by-name node is created by ueventd, which may
# not exist yet at early-init, so we wait for it.

DEV=/dev/block/by-name/logdump

# Wait (up to ~60 s) for ueventd to create the by-name node.
n=0
while [ ! -e "$DEV" ]; do
    n=$((n + 1))
    if [ $n -gt 60 ]; then
        exit 0
    fi
    sleep 1
done

# Unique marker into the kernel ring buffer so this capture is unambiguous
# against any stock-slot-B activity in the same partition.
echo "NX733J-BOOTLOG-v1" > /dev/kmsg 2>/dev/null

# Snapshot dmesg + logcat to logdump, overwrite from offset 0 each pass, sync.
while true; do
    {
        echo "===== DMESG snapshot ====="
        dmesg
        echo "===== LOGCAT snapshot ====="
        logcat -d -b all 2>/dev/null
    } > "$DEV"
    sync
    sleep 1
done