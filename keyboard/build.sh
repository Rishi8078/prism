#!/bin/sh
# Build Prism Keys (the remote keyboard).
# Usage: ./build.sh [install]
set -e
cd "$(dirname "$0")"
BT=~/Android/Sdk/build-tools/36.0.0; AJ=~/Android/Sdk/platforms/android-34/android.jar; KEYS=../keys
OUT=build; rm -rf $OUT; mkdir -p $OUT/cls
$BT/aapt2 compile --dir res -o $OUT/res.zip
$BT/aapt2 link -o $OUT/base.apk -I $AJ --manifest AndroidManifest.xml -A assets $OUT/res.zip
javac -nowarn -Xlint:none --release 8 -cp $AJ -d $OUT/cls $(find src -name '*.java')
$BT/d8 --min-api 28 --lib $AJ --output $OUT $(find $OUT/cls -name '*.class')
(cd $OUT && zip -q base.apk classes.dex)
$BT/zipalign -f 4 $OUT/base.apk $OUT/aligned.apk
$BT/apksigner sign --key $KEYS/platform.pk8 --cert $KEYS/platform.x509.pem --out Keys.apk $OUT/aligned.apk
echo "built Keys.apk"
if [ "$1" = install ]; then
  D="adb -s ${ADB_SERIAL:-192.168.0.43:5555}"
  $D install -r Keys.apk
  sleep 3   # the system lists a new keyboard a moment after install
  $D shell ime enable local.keys/.Keys
  $D shell ime set local.keys/.Keys
fi
