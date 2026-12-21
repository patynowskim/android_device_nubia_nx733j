# Modem RF init failure at boot (RF_HARDWARE_ISSUE) — investigation log

Symptom: after boot the modem stays in DMS operating mode OFFLINE (`0x03`), band capability
is all zero and RIL gets `RADIO_POWER error 70 RF_HARDWARE_ISSUE`. Intermittent.

## Facts (2026-12-20, LineageOS 24 / A17, stock 6.6.92 kernel, stock vendor)
- A modem-only restart (SSR: `echo stop|start > /sys/class/remoteproc/<mss>/state`) brings RF up
  (opmode 0x05 -> 0x00, bands present) every time when done >= ~34 s after boot (dozens of runs),
  and also after the modem was kept off for 3 minutes. RF hardware itself is therefore fine.
- SSRs done 9.7 s and 13.9 s after a failing boot also failed.
- Ruled out by controlled boots: SELinux (tee/qseecomd denial on /dev/0:0:0:0 present in OK boots too),
  WLAN cold-boot calibration window, MBN re-copy by init.qcom.sh, missing ATS time offsets, ztecfg
  `eioeraseflag`, anti-rollback/feature fuses, PMIC faults (no FAULT/OCP in XBL PON logs).
- Failures clustered on the first boots after a fresh flash + /data wipe; ~35 consecutive boots OK afterwards.

## Tools
- `qmidms.c`: minimal QMI-over-QRTR client (DMS 0x2D operating mode, 0x45 band capability, 0x20 caps).
  Build: `aarch64-unknown-linux-musl-gcc -O2 -static -o qmidms qmidms.c`; `QMI_FAST=1` skips the
  indication wait.
- `modemdbg.sh`: boot/SSR test harness (CSV log with temperatures, recover loop).
- `nx733j-modemdiag.rc`: odm init snippet that starts `diag_mdlog` (modem F3/log masks) right when
  `vendor.diag-router` starts, i.e. before the modem boots. Enabled only with bootconfig
  `androidboot.nx733j_mdiag=11`; output in /data/vendor/modemdiag (needs SELinux permissive for qlogd).
  Decode with the QShrink db from `/vendor/firmware_mnt/image/pakala/qdsp6m.qdb`.

## 2026-12-21: failing-boot capture (11 boots, watchdog recovered each)

Decoded with `qmdl_f3.py` against `ok1/`:

| RFFE driver load order | OK boot | failing boots |
|---|---|---|
| | `0x72e -> 0x839 -> 0x83b` | `0x83a -> 0x72e -> (no 0x839)` + `rfc_cmw.cpp:3937 create_cmn_rf_devices RFC ERROR Physical dev_id 173993166 instance 0 not available. Cannot use RFC.` and the same for `dev_id 324988110` after `0x83b` |

`rfm_init: END. status 0` appears in both, so "RF init finished" is not a success marker; the
signature is the missing RFFE front-end device (driver `rffe_pid0x839_40.mbn`) during the
modem's bus scan. The device is present and works after a modem-only restart, i.e. it is a
power/reset-state race at scan time, not a hardware fault. Earlier data: SSR >= 34 s after boot
always recovers, 9.7 s / 13.9 s did not -> something on the platform side becomes ready ~30 s
after boot. Next: identify the supply/reset of that front-end (RPMh votes during modem boot).

Watchdog: rf_state() now treats RESETTING/SHUTTING_DOWN and an empty band list as
indeterminate (keeps polling) instead of "up".
