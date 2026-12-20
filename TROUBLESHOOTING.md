# Troubleshooting

## Hotspot automation does not run

Confirm manual internet sharing works in the phone's Settings. Check **Connection & preferences** for the selected classic Bluetooth pairing, automation switches, and live Drive assistance status. A saved permission preference does not prove Android has connected the service. Use **Restore Drive assistance** when the service is disabled. Other OEM layouts may require the [device adaptation guide](DEVICE_COMPATIBILITY.md).

## Tesla cannot reach the launcher

Confirm the car is connected to the phone's internet-sharing hotspot and that Teslink's server and local VPN route are active. Open `http://169.254.77.1:8765/` on another device on that hotspot and compare the ordinary hotspot address shown by Teslink. The `169.254.77.1` address is the project's link-local endpoint. A successful phone-only health check does not establish reachability from the car. Avoid public bindings and respect the car's network and playback restrictions.

## Android Auto does not start

Check that both APKs use the same signing key and matching version. Follow the [receiver build instructions](third_party/open-headunit/README.md) and [upstream Android Auto guidance](https://headunit.andrerinas.com/guides/wireless/). Verify the developer headunit server while the phone is unlocked. Try **Manual server options** if automatic Settings assistance cannot recognize your version or language. Review the receiver's status and Android foreground-service restrictions for the target OS.

## Service stops in the background

Review Android's manufacturer-specific battery/background activity settings for both apps, and the monitor notification. Force-stopping an app prevents normal background startup until it is reopened. Test automatic cleanup and reconnection after the phone is unlocked.

## Diagnostic information

Use the local diagnostics for app version, lifecycle state, hotspot availability and receiver status. Review diagnostic material before sharing. Omit private networks, device identifiers, passwords, accounts, identifying screenshots and media from personal sessions.
