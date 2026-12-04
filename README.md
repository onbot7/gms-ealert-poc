> [!NOTE]
> This code was generated with the assistance of AI and may contain errors. 
# Google Earthquake Alert POC

This app opens Google's real earthquake alert screen on a rooted Android phone.
It uses the Google Play Services code that is already on the device.
It does not draw a copy of the screen.

![Real earthquake alert screen](docs/screenshot.png)

## Download

[Download the APK](https://github.com/onbot7/gms-ealert-poc/releases/latest) and install it on a rooted phone.

## Why

Google Play Services has a demo generator for earthquake alerts.
It marks the alert as a test, so the screen shows a demo label.
This project builds the same object with the real flags.
The result is the production screen with your data.

## Status

Tested on a Redmi Note 13 Pro 5G (garnet) with Android 17 and Google Play Services 26.46.65.

Level 4 (Be Aware) works. It opens the real info screen and posts the real notification.
Level 6 (Take Action) is experimental.
The sound checkbox is experimental. On the tested build it changes the level 6 siren and
vibration, but the level 4 notification stays on the alert channel.

## Requirements

- A rooted phone with KernelSU or Magisk.
- Android 15 or newer.
- Google Play Services installed.
- Android SDK build tools 35.0.0 to build the app.
- USB debugging for the first install.

## Build

```bash
./build.sh
adb install -r ealert.apk
```

The script creates a debug keystore on the first run.
The app is signed with that key. Use your own key for a real release.

## Use

1. Open "EAlert Trigger".
2. Set the magnitude, place, and epicenter.
3. Turn sound on or off (experimental).
4. Tap "Be Aware (level 4)" for the full screen, or "Post alert notification (level 4)" for the notification.

The app asks for root. It extracts the Play Services dex files on the first run.
The first run takes a few seconds.

## How it works

The app does not use a demo mode or a fake notification.

1. The app finds the installed Google Play Services APK.
2. It extracts the dex files to its private storage.
3. It starts a helper with `app_process` as root.
4. The helper builds a real `EAlertUxArgs` object with reflection.
5. The helper starts one of two Play Services components:
   - `EAlertInfoActivity` for the full-screen alert.
   - `UiIntentOperationService` with the `EALERT_DISPLAY` action for the notification.

The helper builds the same object type that the real GCM path builds.
It does not use the demo generator.

## Limitations

- Root is required. The Play Services components are not exported.
- The internal class names and fields change between Play Services versions.
- Level 6 and the sound checkbox need more testing.
- On the tested build, the level 4 notification used the alert channel even when sound was off.
- This is not a bug bounty report. Root access is outside Google's threat model.

## Disclaimer

This project is for security research and education.
It is not affiliated with Google.
Do not use it to cause panic or to impersonate an emergency alert.
