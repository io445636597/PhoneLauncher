#!/usr/bin/env bash
# 构建 release（debug 签名，便于本地安装）+ 安装
set -e
cd "$(dirname "$0")"

export JAVA_HOME="/c/AAAA/PortableApps/jdk-21"
export ANDROID_HOME="/c/Users/he/AppData/Local/Android/Sdk"
ADB="$ANDROID_HOME/platform-tools/adb.exe"
GRADLE="/c/AAAA/PortableApps/gradle-8.9/bin/gradle"
BT="$ANDROID_HOME/build-tools/35.0.0"
KS="$(cygpath -w "$HOME/.android/debug.keystore")"
OUT="app/build/outputs/apk/release"

"$GRADLE" --console=plain assembleRelease
"$BT/zipalign.exe" -p -f 4 "$OUT/app-release-unsigned.apk" "$OUT/app-release-aligned.apk"
"$JAVA_HOME/bin/java" -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --out "$OUT/app-release-signed.apk" \
  "$OUT/app-release-aligned.apk"

"$ADB" install -r "$OUT/app-release-signed.apk"

if [ "$1" = "home" ]; then
  "$ADB" shell cmd package set-home-activity com.he.launcher/.MainActivity
  "$ADB" shell input keyevent KEYCODE_HOME
  echo "OK: release installed, set as HOME and launched"
else
  "$ADB" shell am start -n com.he.launcher/.MainActivity >/dev/null
  echo "OK: release installed and launched (Nova remains default home)"
fi
