#!/usr/bin/env bash
# Build the NX733J odm image: stock odm (erofs, with SELinux xattrs) + files from ../odm/.
# Usage: build_odm.sh <stock_odm.img> <out.img> [partition_size]
# ODM_OUT (default out/target/product/nx733j/odm) supplies Soong-built odm binaries (bin/*).
# Needs erofs-utils (mkfs.erofs, fsck.erofs), attr (setfattr), sudo for xattrs, avbtool (AVBTOOL env).
set -euo pipefail
STOCK=$1; OUT=$2; PSIZE=${3:-897024}
HERE=$(cd "$(dirname "$0")/.." && pwd)
AVBTOOL=${AVBTOOL:-avbtool}
W=$(mktemp -d); trap 'sudo rm -rf "$W"' EXIT
sudo fsck.erofs --extract="$W/root" --xattrs "$STOCK" >/dev/null
if [ -n "${VENDOR_SELINUX:-}" ]; then  # host-side compile check of the whole split policy
  "$HERE/tools/check_sepolicy.sh" "$VENDOR_SELINUX" "$HERE/odm/etc/selinux/odm_sepolicy.cil"
fi
ODM_OUT=${ODM_OUT:-$HERE/../../../out/target/product/nx733j/odm}
label() {  # path -> selinux label for files we add
  case "$1" in
    bin/nx733j_modemwd) echo u:object_r:nx733j_modemwd_exec:s0 ;;
    bin/*)         echo u:object_r:vendor_file:s0 ;;
    etc/selinux/*property_contexts) echo u:object_r:property_contexts_file:s0 ;;
    etc/selinux/*) echo u:object_r:sepolicy_file:s0 ;;
    *)             echo u:object_r:vendor_configs_file:s0 ;;
  esac
}
(cd "$HERE/odm" && find . -type f | sed 's#^\./##') | while read -r f; do
  sudo install -D -m 0644 "$HERE/odm/$f" "$W/root/$f"
  sudo setfattr -n security.selinux -v "$(label "$f")" "$W/root/$f"
done
for f in nx733j_modemwd; do
  [ -f "$ODM_OUT/bin/$f" ] || { echo "missing $ODM_OUT/bin/$f (build it: m $f)"; exit 1; }
  sudo install -D -m 0755 "$ODM_OUT/bin/$f" "$W/root/bin/$f"
  sudo setfattr -n security.selinux -v "$(label "bin/$f")" "$W/root/bin/$f"
done
sudo setfattr -n security.selinux -v u:object_r:vendor_file:s0 "$W/root/bin"
sudo mkfs.erofs -zlz4hc -T 1230768000 --mount-point=/odm "$W/odm.img" "$W/root/" >/dev/null
sudo cat "$W/odm.img" > "$OUT"
$AVBTOOL add_hashtree_footer --image "$OUT" --partition_name odm --partition_size "$PSIZE" \
    --hash_algorithm sha256 --block_size 4096 --do_not_generate_fec
echo "built $OUT ($(stat -c%s "$OUT") bytes)"
