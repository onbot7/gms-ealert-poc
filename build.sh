#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
    for d in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" /usr/lib/android-sdk; do
        if [ -d "$d" ]; then SDK="$d"; break; fi
    done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
    echo "Android SDK not found. Set ANDROID_HOME." >&2
    exit 1
fi

BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
AJAR="$SDK/platforms/android-35/android.jar"
if [ ! -f "$AJAR" ]; then
    AJAR="$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)"
fi

for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$AJAR"; do
    if [ ! -f "$f" ]; then
        echo "Missing build tool: $f" >&2
        exit 1
    fi
done

echo "SDK:         $SDK"
echo "Build tools: $BT"
echo "android.jar: $AJAR"

rm -rf build
mkdir -p build/helper-classes build/helper-dex \
         build/app-classes build/app-dex build/assets

echo "Compiling helper"
javac -cp "$AJAR" -d build/helper-classes helper/EAlert.java
bash "$BT/d8" --min-api 35 --lib "$AJAR" --output build/helper-dex \
    $(find build/helper-classes -name '*.class')
cp build/helper-dex/classes.dex build/assets/ealert.dex

echo "Compiling app"
javac -cp "$AJAR" -d build/app-classes \
    app/src/dev/onbot/ealert/MainActivity.java
bash "$BT/d8" --min-api 35 --lib "$AJAR" --output build/app-dex \
    $(find build/app-classes -name '*.class')

echo "Linking resources"
"$BT/aapt2" link -o build/base.apk -I "$AJAR" \
    --manifest app/AndroidManifest.xml \
    --min-sdk-version 35 --target-sdk-version 35

echo "Packaging"
python3 - <<'PY'
import shutil
import zipfile

shutil.copyfile("build/base.apk", "build/unsigned.apk")
with zipfile.ZipFile("build/unsigned.apk", "a", zipfile.ZIP_DEFLATED) as z:
    z.write("build/app-dex/classes.dex", "classes.dex")
    z.write("build/assets/ealert.dex", "assets/ealert.dex")
PY

"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

if [ ! -f debug.keystore ]; then
    echo "Creating debug keystore"
    keytool -genkeypair -keystore debug.keystore -storepass android \
        -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 \
        -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi

echo "Signing"
bash "$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
    --key-pass pass:android --out ealert.apk build/aligned.apk

echo
echo "Built $(pwd)/ealert.apk"
