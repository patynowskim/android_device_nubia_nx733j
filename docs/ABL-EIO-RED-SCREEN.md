# Red "Your device is corrupt" boot screen (ABL EIO menu)

## Symptom
After the orange "bootloader is unlocked" warning (auto-continues), ABL shows a red
screen "Your device is corrupt. It can't be trusted and may not work properly" and waits
for a Power press on every boot, on stock and custom builds alike.

## Cause
The red screen is `DisplayVerifiedBootMenu(3)` (EIO menu) in ABL (`LinuxLoader.efi`).
It is shown when the in-memory `DevInfo.verity_mode` is 0 (logging/EIO):

- after the orange menu ABL calls `IsEnforcing()` (byte `DevInfo + 0x90`); if it is 0
  and the boot is not a recovery/charger boot, menu 3 is displayed with no timeout.
- ABL reads and writes `DevInfo` through the TrustZone verified-boot protocol, not the
  plain `devinfo` partition. The partition copy still says `verity_mode = 1` and never
  changes, which makes the state invisible from Android.
- `verity_mode` is set to 0 when the device reboots with PON restart reason `0x04`
  ("dm-verity device corrupted"), i.e. once after any dm-verity corruption. Nothing
  sets it back on its own.

## Fix
Reboot with the restart reason "dm-verity enforcing" (PON `0x05`). ABL handles it with
`EnableEnforcingMode(TRUE)` and persists the flag, so the red screen disappears for all
following boots:

```sh
adb shell su -c 'setprop sys.powerctl "reboot,dm-verity enforcing"'
# or: tools/clear_eio_screen.sh
```

Verified on NX733J (stock MyOS 16.0.8, 2026-12-20): after this reboot and a plain reboot
the phone boots in ~25 s with only the orange warning. `ro.boot.veritymode` keeps
reporting `eio` (libavb managed mode); that does not trigger the menu.

If the red screen comes back, a real dm-verity error happened again (typically after
flashing images whose hashtrees do not match their vbmeta). Fix the images, then repeat.

## Reference
Restart reasons written by `qcom-reboot-reason` (ZTE kernel source):

| cmd                          | PON value | ABL action                     |
|------------------------------|-----------|--------------------------------|
| `recovery`                   | 0x01      | boot recovery                  |
| `bootloader`                 | 0x02      | fastboot                       |
| `rtc`                        | 0x03      | alarm boot                     |
| `dm-verity device corrupted` | 0x04      | `EnableEnforcingMode(FALSE)`   |
| `dm-verity enforcing`        | 0x05      | `EnableEnforcingMode(TRUE)`    |
| `keys clear`                 | 0x06      | reset device state             |
| `ftmmode`                    | 0x21      | ZTE factory mode               |
| `LONGPRESS`                  | 0x22      | ZTE                            |

ZTE also checks a `ztecfg` key `eioeraseflag`; when it is 1, ABL calls
`EnableEnforcingMode(TRUE)` and clears the key. The reboot reason is simpler and needs
no write to `ztecfg`.
