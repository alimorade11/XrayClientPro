# Xray Client Pro

Android VPN client (Kotlin + Jetpack Compose, Material 3, MVVM) using the Xray core
(AndroidLibXrayLite `libv2ray.aar` v26.12.2 from https://github.com/2dust/AndroidLibXrayLite).
Package: `com.myname.xrayclient`, version 1.0.0, min SDK 24, target/compile SDK 34, arm64-v8a only.
No server, password, or subscription URL is hardcoded — add your own config in the app.

## Get the APK in 2 minutes (GitHub Actions)

1. Create a GitHub repo and upload these files (including `app/libs/libv2ray.aar`).
2. Go to **Actions** tab > **Build APK** > **Run workflow**.
3. When it finishes, download the **Xray-Client-arm64-v8a.apk** artifact and install it.

Note on signing: CI has no release keystore, so the workflow build falls back to debug
signing (installable, but not update-compatible with a locally signed build). For proper
release signing in CI, add your keystore as a GitHub secret, decode it in the workflow,
and create `keystore.properties` (storeFile/storePassword/keyAlias/keyPassword) before building.
Locally, `keystore.properties` + `release.keystore` sign the release build; keep that
keystore safe — updates must be signed with the same key.

## Build locally

Requirements: JDK 17, Android SDK 34.

```bash
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

## Features

- Connect/disconnect with status, timer, real-time up/down speed (core traffic stats), ping test
- Import VLESS / VMess / Trojan / Shadowsocks / WireGuard (.conf) / OpenVPN (.ovpn) configs via
  file (.json/.txt/.conf/.ovpn), clipboard, QR scanner (CameraX + ML Kit), subscription URL
  with WorkManager auto-update every 6 hours
- Config list: select, edit (rename), delete, duplicate, share, ping all in parallel
- OpenVPN (.ovpn) tunnel via the ics-openvpn engine (OpenVPN 2.x, see License below),
  with username/password prompt for auth-user-pass configs
- VpnService TUN mode + Xray core, DNS settings (default 1.1.1.1 / 8.8.8.8), MTU 1500,
  bypass LAN (private IPs direct), kill switch (blocking mode), split tunneling (per-app bypass),
  auto-reconnect on network change
- Foreground service + persistent notification with Disconnect action
- Real-time log screen with Copy/Clear
- Settings: routing Global/Bypass, DNS, Mux, Fragment, core selection, allow insecure,
  theme Dark/Light/System, language Persian (RTL) / English
- Storage: Room database for configs, DataStore for settings (app-private; DataStore is
  not encrypted by itself)

## Honest status / limitations

- OpenVPN support uses ics-openvpn v0.7.51 (skeleton / OpenVPN 2.x) built from official
  source as `app/libs/openvpn.aar` (arm64-v8a, 16 KB-aligned native libs). External-file
  references in .ovpn configs (separate ca/cert/key files) are not imported; use inline
  `<ca>`/`<cert>`/`<key>` blocks. OpenVPN credentials are stored in the app-private Room
  database (not encrypted).
- Sing-box appears in core selection but is not bundled; Xray core is used (logged in-app).
- This APK was built and verified (signature/ABI) on the build machine but not tested on a
  physical device; first connect will show Android's VPN permission dialog.

## License

This app is distributed under the GNU General Public License v2 (see `LICENSE`),
because it includes the OpenVPN engine from
[ics-openvpn (OpenVPN for Android)](https://github.com/schwabe/ics-openvpn)
by Arne Schwabe, tag `v0.7.51`, skeleton/OpenVPN 2.x variant, built from source
with NDK r27c as `app/libs/openvpn.aar`. Local build modifications: converted the
upstream app module to a library (UI flavor and external API services removed,
arm64-v8a only, minSdk 24) and added `-DHAVE_BASENAME/-DHAVE_DIRNAME/-DHAVE_LIBGEN_H`
compiler flags for NDK r27 headers. OpenVPN itself is by OpenVPN Inc. / the
OpenVPN community (GPLv2). Corresponding source: this repository plus the
upstream tag above.
