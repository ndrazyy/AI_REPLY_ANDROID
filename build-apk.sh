#!/usr/bin/env bash
set -euo pipefail

if ! command -v gradle >/dev/null 2>&1; then
  echo "Gradle belum terpasang. Gunakan Android Studio atau jalankan workflow GitHub Actions." >&2
  exit 1
fi
if [[ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]]; then
  echo "Android SDK belum terdeteksi (ANDROID_HOME / ANDROID_SDK_ROOT)." >&2
  echo "Cara termudah: upload project ke GitHub lalu jalankan Actions > Build AI Reply APK." >&2
  exit 1
fi

gradle --no-daemon assembleDebug
echo "APK: app/build/outputs/apk/debug/app-debug.apk"
