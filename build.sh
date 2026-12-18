#!/usr/bin/env bash
# Builds the AKSHAYA APK in the cloud. Runs inside GitHub Actions.
set -euo pipefail

flutter --version
rm -rf generated out
flutter create --org com.akshaya --project-name akshaya --platforms=android generated
cd generated

cp ../app/pubspec.yaml pubspec.yaml
rm -rf lib test
cp -r ../app/lib lib

A=android/app/src/main
cp ../app/android/AndroidManifest.xml $A/AndroidManifest.xml
mkdir -p $A/res/xml $A/res/values $A/kotlin/com/akshaya/akshaya
cp ../app/android/accessibility_service_config.xml $A/res/xml/
cp ../app/android/akshaya_strings.xml $A/res/values/
rm -f $A/kotlin/com/akshaya/akshaya/MainActivity.kt
cp ../app/android/*.kt $A/kotlin/com/akshaya/akshaya/

# Raise the minimum Android version and add the offline-AI library.
G=android/app
if [ -f $G/build.gradle.kts ]; then
  sed -i -E 's/minSdk *= *flutter\.minSdkVersion/minSdk = 26/' $G/build.gradle.kts
  printf '\ndependencies {\n    implementation("com.google.mediapipe:tasks-genai:0.10.27")\n}\n' >> $G/build.gradle.kts
  grep -n "minSdk" $G/build.gradle.kts || true
  cat >> $G/build.gradle.kts << 'KTS'

android {
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
}
KTS
else
  sed -i -E 's/minSdkVersion +flutter\.minSdkVersion/minSdkVersion 26/' $G/build.gradle
  printf "\ndependencies {\n    implementation 'com.google.mediapipe:tasks-genai:0.10.27'\n}\n" >> $G/build.gradle
  grep -n "minSdk" $G/build.gradle || true
  cat >> $G/build.gradle << 'GRD'

android {
    buildTypes {
        release {
            minifyEnabled false
            shrinkResources false
        }
    }
}
GRD
fi

flutter pub get
flutter build apk --release --no-shrink --target-platform android-arm64

mkdir -p ../out
cp build/app/outputs/flutter-apk/app-release.apk ../out/akshaya.apk

# ---- Check the APK so install problems show up in the build log ----
BT=$(ls -d "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)
if [ -n "$BT" ]; then
  echo "== signature check =="; "$BT/apksigner" verify --verbose --print-certs ../out/akshaya.apk || echo "SIGNATURE PROBLEM"
  echo "== alignment check =="; "$BT/zipalign" -c -P 16 4 ../out/akshaya.apk && echo "aligned OK" || echo "ALIGNMENT PROBLEM"
  echo "== package info =="; "$BT/aapt" dump badging ../out/akshaya.apk | grep -E "^package|sdkVersion|targetSdk|native-code" || true
fi
unzip -l ../out/akshaya.apk | grep -E "\.so$" | awk '{print $4}' | head -20
echo "DONE: out/akshaya.apk"
