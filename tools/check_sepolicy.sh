#!/usr/bin/env bash
# Compile the full split SELinux policy on the host the same way init does on the phone
# (plat + mapping + system_ext + product + vendor + odm), to catch odm_sepolicy.cil mistakes
# before flashing. Usage: check_sepolicy.sh <vendor_selinux_dir> <odm_sepolicy.cil> [out_dir]
set -euo pipefail
V=$1; ODM=$2
O=${3:-$(cd "$(dirname "$0")/../../../.." && pwd)/out/target/product/nx733j}
SECILC=${SECILC:-$(dirname "$O")/../../host/linux-x86/bin/secilc}
VER=$(cat "$V/plat_sepolicy_vers.txt")
args=("$O/system/etc/selinux/plat_sepolicy.cil" "$O/system/etc/selinux/mapping/$VER.cil")
[ -f "$O/system/etc/selinux/mapping/$VER.compat.cil" ] && args+=("$O/system/etc/selinux/mapping/$VER.compat.cil")
for p in system_ext product; do
  [ -f "$O/$p/etc/selinux/${p}_sepolicy.cil" ] && args+=("$O/$p/etc/selinux/${p}_sepolicy.cil")
  [ -f "$O/$p/etc/selinux/mapping/$VER.cil" ] && args+=("$O/$p/etc/selinux/mapping/$VER.cil")
done
args+=("$V/plat_pub_versioned.cil" "$V/vendor_sepolicy.cil" "$ODM")
# 1) exactly what init runs on the device (-N: neverallows are not enforced there)
"$SECILC" -m -M true -G -N -c 30 "${args[@]}" -o /dev/null -f /dev/null
# 2) neverallow audit: the stock A15 vendor policy already violates dozens of A17
#    platform neverallows, so only report the ones whose offending allow is in our odm cil.
bad=$("$SECILC" -m -M true -G -c 30 "${args[@]}" -o /dev/null -f /dev/null 2>&1 \
      | grep -B4 -A1 -F "allow at $ODM:" || true)
if [ -n "$bad" ]; then
  echo "neverallow violations introduced by $ODM:"; echo "$bad"; exit 1
fi
echo "sepolicy OK"
