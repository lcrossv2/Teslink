# Teslink

Teslink is an Android project that combines local Tesla browser projection, Android Auto Phone Mode and optional Bluetooth-triggered hotspot automation. This repository contains the controller, browser frontend, receiver integration, build scripts, test fixtures and license notices for Teslink 1.4.2 (version code 27).

## Features

- **Mobile Hotspot** — manual internet sharing, with optional automatic startup and shutdown on selected-car Bluetooth events.
- **Android Auto — Phone** — landscape Android Auto on the phone using the integrated Open Headunit receiver.
- **Android Auto — Tesla** — a separate headless receiver forwards Android Auto H.264 frames to a local browser, with browser control and optional browser audio.
- **Connection & preferences** — select your own paired Tesla and configure independent automation settings, disconnect delay, appearance and receiver preferences.

Automatic hotspot assistance recognizes an OPPO / ColorOS Settings layout; this fork additionally includes experimental support for the Portuguese Xiaomi HyperOS 3 hotspot page (physical validation pending). Other Android manufacturers and OS versions may need an adaptation. Manual controls remain available. See [Adapting Teslink to your phone](DEVICE_COMPATIBILITY.md), including a prompt for an AI coding assistant.

## Set up

1. Build and install both matching APKs using the instructions below.
2. Select your own Tesla's classic phone/audio Bluetooth pairing in **Connection & preferences**. Grant Nearby Devices and notifications when prompted. Automatic actions are opt-in.
3. Configure Android Auto according to [Open Headunit's wireless/self-mode guidance](https://headunit.andrerinas.com/guides/wireless/). Recent Android Auto versions use their developer headunit server on `localhost:5277`.
4. For Tesla Mode, turn on your phone's internet-sharing hotspot, start projection and approve the local VPN route through **Set up Tesla browser address** if required.
5. While parked, connect the Tesla's Wi-Fi to the hotspot and open `http://169.254.77.1:8765/` in its browser. The address is a link-local endpoint defined by the project.

The first browser on the active hotspot to select **Android Auto** receives session access. **Switch browser** releases it. Bluetooth is the default audio route. Browser audio can be enabled in preferences before starting projection.

The optional Accessibility service has separate consent for hotspot and Android Auto headunit settings. It performs bounded Settings tasks, with manual fallback for unsupported layouts. Optional [force-stop recovery](DEVICE_COMPATIBILITY.md#optional-force-stop-recovery) is separately controlled and disabled by default. Configuration and the selected Bluetooth device are stored locally on the phone and set up by each user.

## Build from source

Requirements: Git, JDK 17, Android SDK (platform 36 and build-tools 35.0.0), NDK 29.0.14206865 and CMake 3.22.1 for the receiver. Install the Android components using Android Studio's SDK Manager or the Android command-line tools. Set `JAVA_HOME` and `ANDROID_SDK_ROOT` (or `ANDROID_HOME`) to your own installation directories. The first build needs internet access to obtain dependencies.

On Windows (PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
.\tools\Build-App.ps1
.\tools\Build-Receiver.ps1
```

The root Android module is a controller library and builds an AAR. The build scripts fetch the pinned Open Headunit source, apply the included patch and produce matching arm64-v8a debug APKs at `.tooling/Teslink-1.4.2.1-debug.apk` and `.tooling/Teslink-Receiver-1.4.2.1-debug.apk`. The fourth component in the exported filenames is our personal build revision, configurable in `tools/ArtifactVersion.txt`; it does not change the Android package version. Both packages must be signed with the same locally generated debug key to communicate over their signature-protected channel. From an environment with the Android platform tools on PATH, install them with `adb install -r -t <apk-path>`. Use `-Offline` only after the required dependencies are cached. See [receiver build details](third_party/open-headunit/README.md).

Run the controller checks and the [device validation checklist](TESTING.md) when modifying the code. Physical behavior depends on your phone, Android version, Android Auto version and Tesla browser. Carry out browser video and interactive projection tests while parked and respect the vehicle's restrictions.

## Documentation

- [Phone compatibility and AI adaptation guide](DEVICE_COMPATIBILITY.md)
- [Architecture](ARCHITECTURE.md)
- [Testing and validation](TESTING.md)
- [Troubleshooting](TROUBLESHOOTING.md)
- [Tesla browser diagnostics](TESLA_BROWSER_REPORT.md)
- [Roadmap](ROADMAP.md)
- [License and external-code inventory](LICENSE_NOTICES.md)

## License

The linked Teslink work follows [AGPL-3.0-or-later](LICENSE), including the modified Open Headunit integration. Preserve upstream attribution and bundled notices when adapting or redistributing it. This is a source distribution. The native corresponding-source and transitive-notice inventory for redistributing receiver APKs remains incomplete; see the [receiver inventory](third_party/open-headunit/README.md).
