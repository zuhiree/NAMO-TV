#!/bin/bash
# Builds NAMO TV without Gradle or Android Studio, using the Debian/Ubuntu Android SDK packages:
#   sudo apt-get install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23 openjdk-17-jdk
# Output: ../NAMO-TV.apk, signed with YOUR OWN key (keystore/namo-release.jks is created on the first build).
# Note: an APK you build is signed differently from the released one, so uninstall the released app first.
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
KEYSTORE=keystore/namo-release.jks
KS_PASS=${NAMO_KS_PASS:-choose-your-own-password}
OUT=build
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes"

echo "› resources"
aapt package -f -m -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -J "$OUT/gen" -F "$OUT/app.unsigned.apk"

echo "› java (source/target 8, compiled against API 23; newer APIs are reached by reflection)"
javac -nowarn -source 8 -target 8 -encoding UTF-8 -Xlint:-options \
  -bootclasspath "$ANDROID_JAR" -d "$OUT/classes" \
  $(find src "$OUT/gen" -name '*.java')

echo "› dex"
dalvik-exchange --dex --min-sdk-version=23 --output="$OUT/classes.dex" "$OUT/classes"
(cd "$OUT" && aapt add app.unsigned.apk classes.dex >/dev/null)

echo "› align + sign"
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p keystore
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" -alias namo \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=NAMO TV local build" >/dev/null
fi
zipalign -f -p 4 "$OUT/app.unsigned.apk" "$OUT/app.aligned.apk"
apksigner sign --v4-signing-enabled false --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --ks-key-alias namo \
  --out ../NAMO-TV.apk "$OUT/app.aligned.apk"
apksigner verify ../NAMO-TV.apk
echo "✓ built $(cd .. && pwd)/NAMO-TV.apk"
