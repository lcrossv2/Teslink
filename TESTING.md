# Testing Teslink

The included tests and browser fixtures exercise networking, connection lifecycle, consent, ownership, projection and UI layout. A successful build alone does not establish compatibility with a particular physical device.

## Automated checks

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

The native test suite is under `app/src/test/java/`. The browser fixtures are under `app/src/test/browser/`. The receiver's headless tests are in `third_party/open-headunit/headless/test/`.

## Physical-device checklist

Run the following on the phone and, for vehicle tests, with the Tesla parked.

1. Install both matching locally signed APKs. Verify manual hotspot control and manual Phone Mode first.
2. Select the intended paired car and grant the necessary Android permissions. Enable each automatic action independently and test start, stop, disconnect grace and reconnect cancellation. Verify pre-existing manual sessions are preserved.
3. Test locked and unlocked startup, background activity, screen-off behavior and a denied or revoked Accessibility permission. Unsupported or ambiguous Settings screens should require manual control.
4. Connect a second device to the hotspot. Test `http://169.254.77.1:8765/` after VPN approval and verify the launcher and health endpoint. Check the ordinary hotspot address as a diagnostic control.
5. Test Tesla browser projection, touch, reconnect, audio, viewport changes and session switching on the parked car. Stop projection and verify the receiver, server and local route retire.
6. Exercise the supported browser codec and DRM demonstration diagnostics separately from provider account playback. Respect the vehicle's playback restrictions.
7. Test a new installation with default settings and an in-place update with synthetic settings. Check the small-screen and increased-font layouts.

Record only non-identifying outcomes, app/OS versions and relevant sanitized error messages. Review diagnostics before sharing them.
