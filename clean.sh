#!/bin/bash
# Cleans the XGODY Gimbal 5 Pro (Allwinner H713, Android 11) over ADB, no root needed.
# Usage: ./clean.sh [clean|check|undo] [device]     (default: clean, 192.168.0.43:5555)
#   check  only reads: lists what is not clean yet
#   undo   puts the stock apps, permissions and screensaver settings back
# Safe to run again. Afterwards wait a minute before rebooting: Android saves package changes late.
set -u
MODE=${1:-clean}; SERIAL=${2:-${ADB_SERIAL:-192.168.0.43:5555}}
case $MODE in clean|check|undo) ;; *) sed -n '2,6p' "$0"; exit 2;; esac

# Disabled, not removed: the APKs live on a read-only partition.
DISABLE="
com.htc.eventuploadservice      # telemetry (usage, serial, MAC)
com.htc.storeos                 # vendor store: server-controlled silent install
com.htc.htcotaupdate            # vendor OTA over HTTP, test-key signed
android.rockchip.update.service # leftover Rockchip updater
com.softwinner.update           # Allwinner OTA app
com.android.dynsystem           # can boot another system image
com.htc.hyk_test                # factory test app
com.softwinner.awlogsettings    # debug log tool
org.chromium.webview_shell      # WebView test browser (cam/mic/location)
com.google.android.katniss      # Google Assistant and voice search
com.android.toofifi             # tranScreen cast suite, self-updater, open ports
com.htc.samescreen              # screen casting
com.toofifi.lineserver          # USB cast
com.mphotool.usbcastserver      # iOS USB cast
com.mphotool.airplay            # AirPlay receiver
com.mphotool.dlna               # DLNA receiver
com.softwinner.miracastReceiver # Miracast receiver
com.mobisystems.office          # OfficeSuite
com.android.calculator2
com.android.music
com.htc.clearmemory             # memory cleaner
com.hisilicon.explorer          # stock file manager (VLC covers USB)
com.softwinner.TvdVideo         # stock video player (VLC covers it)
com.htc.screensaver
com.softwinner.screenshot       # quick-settings screenshot tile
com.android.bips                # printing
com.android.printspooler        # printing
com.android.printservice.recommendation # printing
com.android.egg
com.android.htmlviewer
com.android.hotspot2.osulogin   # hotspot 2.0 sign-up
com.android.soundpicker
com.android.wallpaperbackup
com.android.cellbroadcastreceiver  # no cellular modem
com.android.cellbroadcastservice   # no cellular modem
"
# Ad SDK that starts at boot: removed for the user, so nothing can simply enable it again.
REMOVE="com.htc.expandsdk"
# App-ops per uid: this firmware re-grants the normal permissions, so pm revoke does not last.
# COARSE_LOCATION also covers fine location: Android 11 checks both through that one switch.
DENY="
com.google.android.katniss CAMERA
com.android.gallery3d CAMERA
org.chromium.webview_shell CAMERA
com.android.webview CAMERA
com.tcl.browser CAMERA
com.tcl.browser RECORD_AUDIO
com.tcl.browser COARSE_LOCATION
"
# The stock screensaver switches fan and lamp off while Android stays awake.
SCREENSAVER="screensaver_enabled screensaver_activate_on_sleep screensaver_activate_on_dock"
# Deliberately left alone: com.htc.luminaos (keystone, picture), com.htc.closedialog (heat warnings),
# com.hysd.vafocus (autofocus), Play Store/services, ADB.

sh_() { adb -s "$SERIAL" shell "$@" </dev/null | tr -d '\r'; }
has() { grep -qxF "package:$2" <<<"$1"; }
strip() { sed 's/#.*//' <<<"$1"; }

case $SERIAL in *:*) adb connect "$SERIAL" >/dev/null;; esac
[ "$(adb -s "$SERIAL" get-state 2>/dev/null)" = device ] || { echo "No ADB connection to $SERIAL"; exit 1; }
case $(sh_ getprop ro.product.system.device) in
  h713-tuna_p3) ;;
  *) echo "$SERIAL is not this projector, nothing changed"; exit 1;;
esac
wake=$(sh_ dumpsys power | sed -n 's/.*mWakefulness=//p' | head -1)
if [ "$MODE" != check ] && [ "$wake" != Awake ]; then
  echo "The projector is off or in soft-off ($wake). Turn it on first, nothing changed"; exit 1
fi

check() {
  local all off p op s v bad=0
  all=$(sh_ pm list packages); off=$(sh_ pm list packages -d)
  [ -n "$all" ] || { echo "Could not read the app list"; return 1; }
  for p in $(strip "$DISABLE"); do
    has "$all" "$p" && ! has "$off" "$p" && { echo "still enabled:   $p"; bad=1; }
  done
  for p in $REMOVE; do has "$all" "$p" && { echo "still installed: $p"; bad=1; }; done
  while read -r p op; do
    [ -n "$p" ] && has "$all" "$p" || continue
    sh_ cmd appops get "$p" "$op" | grep -qE "Uid mode: $op: (ignore|deny)" || { echo "still allowed:   $p $op"; bad=1; }
  done <<<"$DENY"
  for s in $SCREENSAVER; do
    [ "$s" = screensaver_enabled ] && [ "$wake" = Dreaming ] && continue   # Prism's soft-off sets it while off
    v=$(sh_ settings get secure "$s"); [ "$v" = 0 ] || { echo "still on:        $s ($v)"; bad=1; }
  done
  [ $bad = 0 ] && echo "Clean: nothing left to do"
  return $bad
}
[ "$MODE" = check ] && { check; exit; }

if [ "$MODE" = clean ]; then state="disable-user --user 0"; perm=deny; v=0
else state="enable --user 0"; perm=allow; v=1; fi

if [ "$MODE" = undo ]; then for p in $REMOVE; do sh_ cmd package install-existing --user 0 "$p"; done; fi
all=$(sh_ pm list packages)
for p in $(strip "$DISABLE"); do
  has "$all" "$p" || { echo "not on this device: $p"; continue; }
  [ "$MODE" = clean ] && sh_ am force-stop "$p"
  sh_ pm $state "$p"
done
if [ "$MODE" = clean ]; then
  for p in $REMOVE; do has "$all" "$p" && { echo -n "remove $p: "; sh_ pm uninstall --user 0 "$p"; }; done
fi
while read -r p op; do
  [ -n "$p" ] && has "$all" "$p" && sh_ cmd appops set --uid "$p" "$op" "$perm"
done <<<"$DENY"
for s in $SCREENSAVER; do sh_ settings put secure "$s" $v; done

[ "$MODE" = undo ] && { echo "Undone. Wait a minute before rebooting"; exit 0; }
echo "--- check"; check; r=$?
echo "Wait a minute before rebooting"; exit $r
