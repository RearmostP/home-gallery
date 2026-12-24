#!/bin/bash
# בניית APK release חתום על שרת ה-AI, עם כלי הבנייה של אפליקציית ה-AI.
set -e
BASE="$(cd "$(dirname "$0")" && pwd)"
TOOLS=/srv/ai/apps/native/tools
export JAVA_HOME="$TOOLS/jdk17"
export ANDROID_HOME="$TOOLS/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="$TOOLS/gradle-home"
export PATH="$JAVA_HOME/bin:$TOOLS/gradle-8.9/bin:$PATH"
cd "$BASE"
echo "sdk.dir=$ANDROID_HOME" > local.properties
if [ ! -x ./gradlew ]; then
  gradle wrapper --gradle-version 8.9
fi
./gradlew assembleRelease --console=plain
APK=app/build/outputs/apk/release/app-release.apk
ls -lh "$APK"
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose "$APK"
"$ANDROID_HOME/build-tools/34.0.0/aapt2" dump badging "$APK" | head -5
echo BUILD_OK
