#!/usr/bin/env bash
# 构建 + 安装 + 回到桌面
set -e
cd "$(dirname "$0")"

export JAVA_HOME="/c/AAAA/PortableApps/jdk-21"
export ANDROID_HOME="/c/Users/he/AppData/Local/Android/Sdk"
ADB="$ANDROID_HOME/platform-tools/adb.exe"

if [ -x "./gradlew" ]; then
  GRADLE="./gradlew"
else
  GRADLE="/c/AAAA/PortableApps/gradle-8.9/bin/gradle"
fi

"$GRADLE" --console=plain installDebug

if [ "$1" = "home" ]; then
  "$ADB" shell cmd package set-home-activity com.he.launcher/.MainActivity
  "$ADB" shell input keyevent KEYCODE_HOME
  echo "OK: installed, set as HOME and launched"
else
  "$ADB" shell am start -n com.he.launcher/.MainActivity >/dev/null
  echo "OK: installed and launched (Nova remains default home)"
fi
