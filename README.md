# razer-race-protocol

Protocol notes and an Android app for controlling Razer headset lighting over Bluetooth LE, without the vendor software and without Windows. Reverse engineered from a Razer Kraken V4; the protocol itself is the subject here.

<p align="center"><img src="docs/hero.svg" alt="Headset with the wheel effect" width="480"></p>

## Why

Razer exposes this headset's lighting only through Synapse on Windows. The headset itself speaks the Airoha RACE protocol over BLE GATT, and the lighting commands inside RACE are ordinary Razer command classes. We reverse engineered enough of both to set brightness and effects from a phone. This is an R&D project: the protocol notes below are part of the result.

## What it does

- Reads the current effect and brightness from the headset on connect. The device is the source of truth, with one exception: the headset forgets brightness when it is switched off, so after a restart the app sends the saved level back.
- Sets brightness from 1 to 100; the switch above it turns the light off and back on.
- Disables the level and the effect list while the light is off, so nothing is applied behind a switched-off light.
- Sets effects: static color, breathing (one or two colors), hue, wheel.
- Shows the battery level that Android reports through the system HFP broadcast, and a dash until a value is known.

## Screenshots

| Home | Color | Settings |
|:---:|:---:|:---:|
| ![Home screen](docs/screenshots/home.png) | ![Color picker](docs/screenshots/color.png) | ![Settings](docs/screenshots/settings.png) |

## Protocol

The headset SoC is an Airoha AB1568 (MediaTek). Over Bluetooth the headset exposes no HID interface, so lighting is reachable only through the Airoha RACE protocol on top of BLE GATT.

### GATT

| Role | UUID |
|---|---|
| Service | `5052494d-2dab-0341-6972-6f6861424c45` |
| TX, write | `43484152-2dab-3241-...` |
| RX, notify | `43484152-2dab-3141-...` |

### Frame

| Field | Size | Value |
|---|---|---|
| Head | 1 | `0x05` |
| Type | 1 | `0x5A` expect a response, `0x5C` no response, `0x5B` response |
| Length | 2, u16 LE | payload length, including the 2-byte id |
| Id | 2, u16 LE | `0x1532` for lighting |
| Payload | n | see below |

Lighting is a RACE relay (id `0x1532`) that wraps a Razer command. The payload is a fixed prefix, a device routing byte, then the command:

```
payload := 00 60 00 00 00 05 | 00 | <Razer command>
```

| Class | Command | Arguments |
|---|---|---|
| `0xC1` | set brightness | `01 <value>`, `0x00` off to `0xFF` max (the UI maps 0-100 to 0-255) |
| `0xC0` | set effect | `80 <size> <mode> [args]`, where `size` counts the mode byte and its arguments |

### Effect modes

| Mode | Effect | Arguments after the mode byte |
|---|---|---|
| `0x00` | off (not used: the switch sends brightness 0 instead) | none |
| `0x01` | static | `R G B`, size 4 |
| `0x02` | breathing | `R G B` (size 4) or `R G B R2 G2 B2` (size 7) |
| `0x03` | hue | no arguments |
| `0x04` | wheel | no arguments |

Modes `0x05` to `0x09` are ignored by the firmware, and `0x0A` turns the light off. Hue and wheel take no speed parameter; the direction of the wheel cannot be set.

The effect frame resets brightness to the value stored in the headset, so an absolute brightness follows in a separate `0xC1` frame immediately after it.

Lighting on and off is brightness: the switch sends `0xC1` with `00` and back with the previous level. An effect-off frame (`C0 80 01 00`) is deliberately not used: the headset goes dark but keeps reporting the old mode and level, so a reconnect would show a lit headset as on.

A headset restart resets brightness to a fixed 25 % (`0x41`). The app treats exactly that answer as a restart, keeps the saved level and sends it back once per connection; effect and color are restored by the headset itself.

### Reads

Reads use the set class without its high bit. The response is `... <class> 01 <argCount> <args...>`.

| Set class | Read class | Meaning | Response arguments |
|---|---|---|---|
| `0xC1` | `0x41` | brightness | `0x00` to `0xFF` |
| `0xC0` | `0x40` | effect mode and color | mode, then RGB for static |

On connect the app reads, and the headset decides what the UI shows. Brightness is the exception. The firmware's lighting init sets it to a fixed `0x41` (25 %) on every power-on and never applies the level it keeps in NVDM, while effect and color do survive. A read of exactly `0x41` therefore means the headset was restarted, and the app answers with one `0xC1` frame carrying its saved level. The app never writes `0x41` itself: no percent maps to it. Class `0x54` looks like a read of `0xD4`, but it returns a constant `85` and does not follow the real charge, so it is not used.

### Battery

The headset does not expose the battery over RACE. The app reads the system HFP broadcast `android.bluetooth.device.action.BATTERY_LEVEL_CHANGED`, caches the last value for at most one hour, and shows a dash until a value arrives.

## Tested on

| Device | SoC | Firmware | Android |
|---|---|---|---|
| Razer Kraken V4 over BLE | Airoha AB1568 (MediaTek) | V3.5.1 (build `ab156x_evb`) | 15 (HyperOS) |

## Repository layout

| Path | Contents |
|---|---|
| `android/` | Kotlin and Jetpack Compose app |
| `src/` | `kraken-rgb`, a small USB HID LampArray tool for Linux |
| `udev/` | udev rule that grants access to the headset over USB |
| `docs/` | screenshots and the demo clip |

## Build and install

Requirements: Docker and adb. Pair the headset in Android Bluetooth settings first; the app connects to the bonded device. The app runs on Android 8.0 (API 26) and newer, compiled against SDK 35.

The build runs in the image defined by `android/Dockerfile` (Gradle 8.11, JDK 17, Android SDK 35):

```
cd android
docker build -t kraken-build .
docker run --rm --user "$(id -u):$(id -g)" \
  -e HOME=/gradle-home -e GRADLE_USER_HOME=/gradle-home/.gradle \
  -e ANDROID_USER_HOME=/gradle-home/.android \
  -v "$PWD:/project" -v "$PWD/.gradle-docker:/gradle-home" \
  -w /project kraken-build gradle :app:assembleDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Unit tests run in the same container: add `:app:testDebugUnitTest` to the Gradle command. Keep `ANDROID_USER_HOME` set, otherwise every build is signed with a fresh debug key and `adb install -r` fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.

The CI workflow builds the same APK on every push and attaches it to GitHub Releases when a tag is pushed.

## Limitations

- Microphone mute, volume and EQ profiles are not available over this protocol. Differential runs produced no classes for them; they live in the headset itself or go over AVRCP.
- Battery cannot be read over RACE, so the value depends on the system broadcast and may be up to an hour old, or missing.
- Hue and wave have no speed parameter.
- Only the firmware listed above was tested.

## Disclaimer

This is an independent research and development project. It is not affiliated with, endorsed by or supported by Razer Inc. Razer and Kraken are trademarks of Razer Inc. No firmware, no proprietary binaries and no protocol captures are distributed in this repository. The protocol information is published for interoperability. Use at your own risk: the app writes to the headset, which may void the warranty, and the authors are not liable for damage to the device, data loss or legal consequences. You are responsible for complying with the laws of your jurisdiction.

## License

This project's code is licensed under the Apache License 2.0; see [LICENSE](LICENSE). The license grants no rights to the Razer trademark, to the headset firmware or to the USB and BLE protocol as implemented by Razer; those remain the property of Razer Inc.

Project home: https://github.com/intech/razer-race-protocol
