# EAlert Trigger

This app opens Google's real earthquake alert screen on a rooted phone. It uses the Google Play Services code that is already installed. It does not draw a copy of the screen.

<p align="center">
  <img src="docs/icon.png" alt="EAlert Trigger icon" width="112" height="112">
</p>

## Note

This code was generated with the assistance of AI and may contain errors.

## Screenshots

![Take Action alert](docs/screenshot-take-action.png)

![Safety info screen](docs/screenshot-safety.png)

![App controls](docs/screenshot-app.png)

## Download

Get the APK from the [releases page](https://github.com/onbot7/gms-ealert-poc/releases/latest). The file is `ealert.apk`, about 13 MB.

## Requirements

- Root. KernelSU or Magisk.
- Android 15 or newer.
- Google Play Services installed.

## Build

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

You need JDK 17 and Android SDK 35. The helper dex builds as part of the app build. Debug builds use the `debug.keystore` in this repo.

## Use

1. Open the app. Read the warning. Wait 3 seconds. Tap Got it.
2. Pick a level: Be Aware (4), Be Ready (5), or Take Action (6).
3. Set magnitude, place, epicenter, and countdown. Countdown 0 fires at once.
4. Turn sound on or off.
5. Tap Fire alert for the full screen. Tap Notification for a heads-up alert only.

Levels 4 and 5 open the safety info page. Level 6 opens the red take action screen.

## How it works

1. The app copies the dex files out of the installed Google Play Services APK.
2. A helper runs as root through `app_process`. It builds a real `EAlertUxArgs` object with reflection.
3. The helper starts GMS components directly. Levels 4 and 5 use `EAlertInfoActivity`. Level 6 uses `EAlertSafetyInfoActivity`. Notifications go through `UiIntentOperationService`.
4. GMS draws its own screen. This app draws none of it.

Tested on a Redmi Note 13 Pro 5G (garnet) with Android 17 and Google Play Services 26.48.31. Also tested on an emulator with Android 16 and Google Play Services 25.26.35. Google Play Services 26.46.65 was tested earlier in development.

## Limitations

- Root is required. The GMS components are not exported.
- GMS internal fields change between builds. A new GMS build can break the helper until it is updated.
- Levels 4 and 5 open the same safety info page. They differ in alert type and update handling inside GMS.
- The siren plays for a few seconds in the tested builds. Length depends on GMS settings.
- Root access is outside Google's threat model. This is not a bug bounty report.

## Disclaimer

For education and research only. Do not use in public. Not affiliated with Google.
