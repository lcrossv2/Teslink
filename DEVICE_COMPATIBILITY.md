# Adapting Teslink to your Android phone

Most of Teslink uses standard Android APIs. The optional automatic hotspot action is the main manufacturer-specific integration. Its Settings matcher recognizes an OPPO / ColorOS layout. This fork also includes an experimental Xiaomi HyperOS 3 / Android 15 matcher for the Portuguese “Ponto de Acesso Móvel” page, based on a settings hierarchy capture. The actual start/stop behavior still needs physical validation; unrecognized layouts remain manual. The matcher uses narrow package and resource IDs to avoid interacting with the wrong switch. A different phone may require changes to hotspot navigation, background activity and unlock recovery. Start with manual mode and enable automation after testing it on the target device.

## Information to provide an AI coding assistant

- Phone manufacturer/model, Android version, and manufacturer UI version (One UI, HyperOS, ColorOS, etc.).
- Android Auto version, system language, and which Teslink action fails or needs adapting.
- A description of the hotspot Settings path and sanitized Settings UI resource IDs, when available. Remove personal values from any diagnostic material you share.

Example prompt

> I want to adapt Teslink for my [brand and model], running [Android version and manufacturer UI version] in [language]. Review the compatibility guide, the Settings assistance and its existing lifecycle tests. Determine whether the standard manual path works first, then implement the smallest device-specific hotspot adaptation needed. Preserve explicit opt-in, package and page validation, single-switch confirmation, timeout, unlock checks, manual fallback, and existing behavior on other devices. Run the existing tests and give me a device-specific setup and validation checklist. Use synthetic test data and never add private identifiers, credentials or actual device settings to source control.

## Where to make changes

| Area | Source file under `app/src/main/` |
| --- | --- |
| Open tethering Settings and detect tether interfaces | `java/com/teslahub/app/HotspotAssistance.kt` |
| Validate OEM Settings and operate the main hotspot switch | `java/com/teslahub/app/HotspotAccessibilityService.kt` |
| Restrict Accessibility event packages and describe consent | `res/xml/hotspot_accessibility.xml`, `res/values/hotspot_strings.xml`, `java/com/teslahub/app/HotspotController.kt` |
| Ownership, state confirmation and cancellation | `java/com/teslahub/app/HotspotSwitchTransaction.kt`, `AutomationService.kt`, `DriveActionGate.kt` |
| Bluetooth pairing and background service | `java/com/teslahub/app/TeslaBluetoothMonitor.kt`, `PhoneAutoLaunch.kt`, `ConnectionReceiver.kt` |
| Android Auto Settings menu | `java/com/teslahub/app/HeadunitSettingsTask.kt`, `HeadunitMenuTransaction.kt` |
| Unlock and optional force-stop recovery | `java/com/teslahub/app/PhoneUnlockMonitor.kt`, `ForceStopRecoveryPolicy.kt` |

For a new OEM layout, identify the actual Settings package, the main internet-sharing toggle and a page marker. Require a unique verified target and confirm its checked state after one action. Leave unknown or ambiguous layouts in manual mode. Extend the event filter only for the required Settings package. Test both start and stop, pre-existing hotspot ownership, explicit manual stops, disconnect/reconnect, locked-device behavior and denied permissions. Relevant tests are in `app/src/test/java/com/teslahub/app/`.

## Optional force-stop recovery

Standard recovery after Android force-stops the app is to reopen Teslink and manually restore its Accessibility service. An optional mode for a previously approved service uses the Android development permission `WRITE_SECURE_SETTINGS`. It is off by default. The recovery logic recognizes certain force-stop exit records, consumes each record once, and only merges its own service into the enabled list. Android must still bind the service. Unknown records need manual recovery.

If you explicitly choose to test the optional mode on your device, open **Help & diagnostics → Recover after force-stop → Enable recovery** and follow the in-app instructions. ADB must be set up and authorized on that device. The permission can be revoked using the corresponding command in the app. No recovery runs while the app remains force-stopped.

## Privacy during development

Keep Bluetooth device names/addresses, hotspot SSIDs/passwords, serial numbers, account details, screenshots, recordings, diagnostic exports, Android backups, signing keys and SDK machine paths out of commits. Each user selects and authorizes their own device in Teslink. Use fictional addresses and generated media when writing tests.
