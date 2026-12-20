#!/system/bin/sh
# modemdbg.sh — diagnostyka/obejście sporadycznego RF init failure (NX733J).
# Kryterium: DMS opmode (qmidms 2 2D 0, TLV 0x01: 00=ONLINE, 03=OFFLINE) + band capability != 0.
# Termiczne sdr0/* NIE są wskaźnikiem (-273 także przy działającym radiu).
#
# Tryby:
#   modemdbg.sh boot          — (service.d) po starcie: czeka na modem, loguje stan, SSR aż ONLINE, potem watchdog
#   modemdbg.sh status        — jednorazowy stan
#   modemdbg.sh test N        — N celowych SSR (zrywa zasięg!), statystyka sukcesów; na końcu odzyskuje ONLINE
#   modemdbg.sh recover       — SSR aż ONLINE (max $MAXTRY)
#
# Logi: /data/local/tmp/modemdbg/events.csv (jedna linia na próbę), boot-*.log (szczegóły), dmesg/radio wycinki.

D=/data/local/tmp/modemdbg
MODDIR=${0%/*}
Q=$MODDIR/qmidms; [ -x $Q ] || Q=/data/local/tmp/qmidms
# numeracja remoteproc zmienia się między bootami — szukaj modemu po nazwie
R=""; for r in /sys/class/remoteproc/remoteproc*; do case "$(cat $r/name 2>/dev/null)" in *remoteproc-mss) R=$r;; esac; done
MAXTRY=${MAXTRY:-12}
WAIT=${WAIT:-60}          # s na decyzję po starcie modemu
WD_PERIOD=${WD_PERIOD:-60}
mkdir -p $D
LOCK=/dev/modemdbg.lock
BOOTID=$(cat /proc/sys/kernel/random/boot_id | cut -c1-8)
LOG=$D/boot-$BOOTID.log
CSV=$D/events.csv
[ -f $CSV ] || echo "wall,boot_id,uptime_s,mode,try,result,secs_to_online,opmode,bands_ok,batt_mV,batt_mA,batt_C,xo_mC,pa1_mC,pa2_mC,mdm_mC,pmr735d_mC,soc_mC,chg" > $CSV

log() { echo "$(date '+%F %T') [$BOOTID up=$(cut -d. -f1 /proc/uptime)] $*" >> $LOG; }

tz() { for z in /sys/class/thermal/thermal_zone*; do [ "$(cat $z/type)" = "$1" ] && { cat $z/temp; return; }; done; echo NA; }
export QMI_FAST=1
up() { cut -d. -f1 /proc/uptime; }
opmode() { $Q 2 2D 0 2>/dev/null | awk '/TLV 0x01/{print $NF; exit}'; }
bands_ok() { $Q 2 45 0 2>/dev/null | awk '/TLV 0x01 len 8/{z=1; for(i=5;i<=NF;i++) if($i!="00") z=0; print (z?0:1); exit}'; }
env_csv() {
  B=/sys/class/power_supply/battery
  echo "$(( $(cat $B/voltage_now) / 1000 )),$(( $(cat $B/current_now) / 1000 )),$(( $(cat $B/temp) / 10 )),$(tz xo-therm),$(tz pa-therm1),$(tz pa-therm2),$(tz mdmss-0),$(tz pmr735d_tz),$(tz cpuss-0-0),$(cat $B/status)"
}
row() { # mode try result secs opmode bands
  echo "$(date '+%F %T'),$BOOTID,$(cut -d. -f1 /proc/uptime),$1,$2,$3,$4,$5,$6,$(env_csv)" >> $CSV
}

# czeka do $WAIT s aż ONLINE; echo sekundy albo -1
wait_online() {
  t0=$(up)
  while [ $(( $(up) - t0 )) -lt $WAIT ]; do
    [ "$(opmode)" = "00" ] && { echo $(( $(up) - t0 )); return; }
    sleep 2
  done
  echo -1
}

fullsnap() { # pełne logi bootu (porównanie OK vs FAIL)
  tag=$1; P=$D/full-$BOOTID-$tag
  dmesg > $P-dmesg.txt 2>&1; gzip -f $P-dmesg.txt
  logcat -d -b radio,main,system,crash > $P-logcat.txt 2>&1; gzip -f $P-logcat.txt
  dd if=/dev/block/by-name/xbl_sc_logs of=$P-xbl.bin bs=128k count=1 2>/dev/null
  strings $P-xbl.bin | grep -E 'PON|Reset Type|VBAT|PBS|CRC|fault|FAULT|OCP' | tail -20 > $P-xbl-pm.txt
  gzip -f $P-xbl.bin
}

snap() { # wycinki logów do pliku
  tag=$1
  dmesg | grep -iE 'remoteproc[0-9]|q6v5|mss|modem|qmi_tmd|subsys' | tail -60 > $D/dmesg-$BOOTID-$tag.txt
  logcat -d -b radio -t 400 2>/dev/null | grep -iE 'oprt|operating|RF_HARD|radio_power|RADIO_POWER|offline|lpm|online|err' | tail -80 > $D/radio-$BOOTID-$tag.txt
}

ssr() {
  [ -n "$R" ] || { log "ERROR: modem remoteproc not found"; return 1; }
  echo stop > $R/state; sleep 2; echo start > $R/state
  # czekaj aż remoteproc running
  k=0; while [ "$(cat $R/state)" != running ] && [ $k -lt 20 ]; do sleep 1; k=$((k+1)); done
}

recover() { # $1 = mode label
  n=0
  while [ $n -lt $MAXTRY ]; do
    n=$((n+1))
    log "$1: SSR try $n"
    ssr
    s=$(wait_online); om=$(opmode); b=$(bands_ok)
    if [ "$s" != "-1" ]; then
      row $1 $n OK $s $om $b; log "$1: try $n ONLINE after ${s}s bands=$b"
      snap "$1-ok$n"; return 0
    fi
    row $1 $n FAIL -1 $om $b; log "$1: try $n still opmode=$om bands=$b"
    [ $n = 1 ] && snap "$1-fail1"
  done
  log "$1: GAVE UP after $MAXTRY"; snap "$1-gaveup"; return 1
}

locked() { [ -f $LOCK ] && kill -0 $(cat $LOCK) 2>/dev/null; }
lock() { locked && { echo "busy (pid $(cat $LOCK))"; return 1; }; echo $$ > $LOCK; }
unlock() { [ "$(cat $LOCK 2>/dev/null)" = "$$" ] && rm -f $LOCK; return 0; }

case "$1" in
boot)
  log "modem remoteproc = $R"
  log "=== boot: $(getprop ro.build.fingerprint) kernel=$(uname -r) slot=$(getprop ro.boot.slot_suffix)"
  row early 0 START -1 "" ""
  # czekaj na modem/DMS (do 180 s)
  t0=$(up); while [ -z "$(opmode)" ] && [ $(( $(up) - t0 )) -lt 180 ]; do sleep 2; done
  log "DMS available at uptime $(up)s"
  om=$(opmode); row bootenv 0 DMS -1 $om $(bands_ok)
  # gęste próbkowanie przez pierwsze 20 s: kiedy i czy opmode się zmienia
  t1=$(up); ser=""; while [ $(( $(up) - t1 )) -lt 20 ]; do ser="$ser $(( $(up) - t1 )):$(opmode)"; sleep 1; done
  log "opmode series after DMS:$ser"
  # daj qcril czas na ustawienie ONLINE
  s=$(wait_online); om=$(opmode); b=$(bands_ok)
  if [ "$s" != "-1" ]; then row boot 0 OK $s $om $b; log "boot: ONLINE natively after ${s}s"; snap boot-ok; fullsnap ok
  else row boot 0 FAIL -1 $om $b; log "boot: OFFLINE (opmode=$om bands=$b) -> recover"; snap boot-fail; fullsnap fail; lock && { recover boot; unlock; }; fi
  # watchdog
  while true; do
    sleep $WD_PERIOD
    om=$(opmode)
    locked && continue   # trwa test/recover — celowe zrywanie
    if [ -n "$om" ] && [ "$om" != "00" ]; then
      # airplane mode = LPM (05?) — nie ruszaj gdy użytkownik włączył samolot
      [ "$(settings get global airplane_mode_on 2>/dev/null)" = 1 ] && continue
      sleep 20; om=$(opmode); [ "$om" = "00" ] && continue
      row watchdog 0 DROP -1 $om $(bands_ok); log "watchdog: modem left ONLINE (opmode=$om)"; snap wd-drop
      lock && { recover watchdog; unlock; }
    fi
  done
  ;;
status)
  echo "opmode=$(opmode) bands_ok=$(bands_ok) rproc=$(cat $R/state) net=$(getprop gsm.network.type) op=$(getprop gsm.operator.alpha)"
  echo "env(batt_mV,mA,C,xo,pa1,pa2,mdm,pmr735d,soc,chg)=$(env_csv)"
  ;;
test)
  lock || exit 1
  N=${2:-5}; ok=0; i=0
  log "=== test $N"
  while [ $i -lt $N ]; do
    i=$((i+1)); ssr
    s=$(wait_online); om=$(opmode); b=$(bands_ok)
    if [ "$s" != "-1" ]; then ok=$((ok+1)); row test $i OK $s $om $b; r=OK; else row test $i FAIL -1 $om $b; r=FAIL; snap test-fail$i; fi
    echo "$(date +%T) test $i/$N $r secs=$s opmode=$om bands=$b"
  done
  echo "RESULT: $ok/$N OK"; log "test result $ok/$N"
  [ "$(opmode)" = "00" ] || recover test-recover
  ;;
recover) lock || exit 1; recover manual ;;
*) echo "usage: $0 boot|status|test N|recover" ;;
esac
unlock
