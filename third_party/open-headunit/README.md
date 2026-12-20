# Open Headunit receiver builds

Upstream: https://github.com/andreknieriem/open-headunit

Pinned revision **4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa**, upstream3.5.0-beta4.

Teslink 1.4.2 links the controller and the landscape Phone Mode receiver in com.teslahub.app. The matching Teslink Receiver 1.4.2 APK runs the headless Tesla session as com.teslahub.receiver. Both use the same pinned revision and cumulative patch.

## Source/notices

Combined work follows **AGPL-3.0-or-later**. Preserve root/upstream [LICENSE](LICENSE), [Michael Reid notice](COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt), and all dependency notices. [receiver.patch](receiver.patch) is cumulative against the pinned revision and follows the receiver license. Controller source is in root app/.

The build script fetches the pinned upstream source to .tooling/receiver-source. Pinned revision + patch + this repository describe the source integration.

## Changes

- Direct same-process state/start/stop/setup Engine and one launcher.
- Manual phone startup only; receiver boot/USB/Wi-Fi/Bluetooth starts and external command entry points disabled/private.
- Landscape H.264 phone profile, selected resolution/FPS/DPI, usable geometry, normal media audio and manual receiver ownership.
- Scalar bounded diagnostics distinguish decoded video, advertised settings and audio sinks. No frame/account/microphone/location/network credential export.
- Receiver state events notify controller. No idle polling.
- Receiver notifications use the Teslink label. Nearby socket retirement preserves the base socket’s close state so an inherited descriptor is released before payload cleanup.
- Loopback avoids Wi-Fi performance locks and second receiver GPS provider; keep-awake follows preference.
- No root/overlay initialization for phone flow. Optional controller Accessibility assistance is scoped to separately approved OPPO hotspot and Android Auto headunit-server settings tasks.
- The controller pairs the browser and serves fragmented MP4. The headless receiver delivers original H.264 and timestamps over a bounded pipe and handles the resulting browser input through the signed Binder channel.
- Stable Teslink app label in all locales, including Android's app-info/battery permission screens.

## Build

```powershell
.\tools\Build-App.ps1
.\tools\Build-Receiver.ps1
```

Set JAVA_HOME and ANDROID_SDK_ROOT (or ANDROID_HOME) to your own tools. The script validates the pinned revision and patch, builds arm64-v8a with JDK 17, Gradle 8.14.4, AGP 8.13.2, Kotlin 2.2.20, SDK 36, NDK 29.0.14206865 and CMake 3.22.1, and exports `.tooling/Teslink-1.4.2.1-debug.apk`. Build-Receiver.ps1 selects the headless manifest and exports `.tooling/Teslink-Receiver-1.4.2.1-debug.apk`. The fourth component is the personal artifact revision from `tools/ArtifactVersion.txt`; the APK package version remains unchanged. The root build produces the controller AAR and runs its tests. Use -Offline after the first successful dependency download. Kotlin incremental remains disabled.

## Native and transitive dependencies

Upstream uses AndroidX/Material, protobuf, Glide, ZXing, Conscrypt, Google Play Services Nearby, DexMaker, Shizuku API and libsu. Preserve applicable notices. Root/Shizuku is not enabled. AA17.4+ uses localhost headunit server without dummy VPN.

Native bundle includes libusb and FFmpeg 7.1.1 HEVC decoder. Inspected FFmpeg identifies LGPL-2.1-or-later without enable-gpl; upstream supplies FFMPEG_LICENSE.md and COPYING.LGPLv2.1. H.264 hardware decoder is selected. Native corresponding-source/build provenance and the full redistribution notice bundle must be completed before public APK distribution. The app retains the license assets.
