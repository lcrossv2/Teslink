# Tesla browser diagnostics

The local launcher includes browser capability and playback diagnostics. These distinguish a reachable page, browser API support, independent video playback and a working Android Auto projection session. They use generated local codec samples and public demonstration streams.

## Vodafone TV Portugal and WF052

While parked, open **Vodafone TV**, confirm the vehicle is stationary and run **Run Advanced Diagnostics**. **Test Video Playback** exercises the selected public source independently. **Test DRM Playback** uses Shaka's licensed Widevine demonstration. View the results and use **Export Diagnostic Report** for optional local troubleshooting.

Tests on a local HTTP origin may differ from tests on a trusted HTTPS site because browser security and media APIs depend on the context. A successful public or DRM demonstration does not establish that a specific provider supports the car browser. Provider account, supported browser, DRM and output requirements remain under the control of the provider and platform. Consult [Vodafone's supported screens](https://www.vodafone.pt/pacotes/televisao/em-todos-ecras.html), [Shaka Player](https://github.com/shaka-project/shaka-player), and the [Tesla owner's manual](https://www.tesla.com/ownersmanual/model3/en_us/).

When comparing results, record the browser/OS version, origin security, codec support, MSE/EME availability, error category and whether the independent demonstration actually played. Review and sanitize exported diagnostics before sharing them.
