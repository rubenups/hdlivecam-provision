# HDlivecam Wi-Fi — Android setup app

Unofficial Android app with a single job: **put a factory-reset HDlivecam / Care camera
(Hemeng / Huiyun platform) on your home Wi-Fi, 100 % locally** — without the manufacturer's app and
without any cloud account.

[Versión en español](README.es.md)

> Not affiliated with the camera maker or with the official HDlivecam app.

It is the companion of the Home Assistant integration
[hdlivecam-ha](https://github.com/rubenups/hdlivecam-ha): this app gets the camera onto your network,
and the integration gives you its video and controls in Home Assistant.

## How it works
After a factory reset the camera creates its own open Wi-Fi, `Care-AP…`, at `192.168.66.1`. The app
joins it, speaks the camera's local protocol and sends it the name and password of your home Wi-Fi.
The camera leaves access-point mode and joins your network.

## What it sends — and what it never sends
Only **three messages**: discovery, login and "set Wi-Fi". It **never** formats the SD card, reboots
the camera, changes the on-screen text or sends any other command. It only talks to the camera's own
Wi-Fi (`192.168.66.1`) and **nothing goes to the Internet**. No owner code is needed.

## Install
Download the APK from [Releases](https://github.com/rubenups/hdlivecam-provision/releases) and open it
on your phone (allow installs from that source when Android asks). Android 7.0 or newer.

## Use
1. **Your Wi-Fi**: type the name and password of your home Wi-Fi. It must be **2.4 GHz** — the camera
   can't see 5 GHz networks (if your router uses the same name on both bands, the camera may fail to
   join: give it a 2.4 GHz-only network).
2. **Connect to the camera**: reset the camera (hold reset until it signals) and tap the button. Android
   asks whether to connect to `Care-AP…`: accept.
3. **Progress**: discover → log in → send Wi-Fi → acknowledgement. If the camera accepts, `Care-AP…`
   disappears within ~30 s and the camera joins your network. You can uninstall the app.

If the name or the password was wrong, `Care-AP…` comes back after about a minute: try again.

> **If your router blocks the camera's Internet access**, unblock it while you set it up: a freshly
> reset camera needs to reach the Internet once to settle on your Wi-Fi (without it, it gives up and
> goes back to `Care-AP…`). Once it is on your network you can block it again — it keeps working
> locally.

The app's screens are in Spanish for now.

## Build
**Android Studio**: open this folder, let it sync, then Run ▶ on your phone, or Build → Build APK(s).

**Command line** (needs JDK 17):
```
./gradlew assembleRelease      # Windows: .\gradlew.bat assembleRelease
```
The APK ends up in `app/build/outputs/apk/release/app-release.apk`, signed with your debug key. The
first build downloads Gradle 8.2 and the AndroidX dependencies.

## Technical details
- Kotlin + Jetpack Compose (Material 3), no third-party network libraries (only `java.net`).
  minSdk 24, targetSdk 34.
- Android 10+ (API 29+): `ConnectivityManager` + `WifiNetworkSpecifier` (`Care-AP` prefix, open network,
  no `NET_CAPABILITY_INTERNET`) and `bindProcessToNetwork`, so the sockets go through the camera's Wi-Fi
  even with mobile data on. Older versions: `WifiManager` fallback.
- Runtime permissions: `NEARBY_WIFI_DEVICES` (API 33+) or `ACCESS_FINE_LOCATION` (API < 33).
- On API 24–25 phones the icon may look generic (cosmetic only).

## Code map (`app/src/main/java/com/hdlivecam/provision/`)
- `CameraProtocol.kt` — builds the three messages byte by byte and parses the camera's announce.
- `FrameParser.kt` — frames what arrives over TCP (resyncs on `23 00`).
- `WifiConnector.kt` — joins the camera's Wi-Fi and binds the process to it.
- `CameraProvisioner.kt` — orchestration: beacon + discovery + login + set Wi-Fi + acknowledgement.
- `ProvisionViewModel.kt`, `ui/Screens.kt`, `MainActivity.kt` — the three screens.

## License
[MIT](LICENSE)
