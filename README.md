# DuplexPrint for Android

[![Android build](https://github.com/madarlevi/DuplexPrint-Android/actions/workflows/ci.yml/badge.svg)](https://github.com/madarlevi/DuplexPrint-Android/actions/workflows/ci.yml)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF)
![MIT](https://img.shields.io/badge/license-MIT-green)

**Print the fronts. Reload the stack. Tap to print the backs.**

Manual duplex PDF printing from an Android phone or tablet, for printers that print on one side only.
This is the Android version of [DuplexPrint for Windows](https://github.com/madarlevi/DuplexPrint), with the
same printer profiles. The interface is Hungarian.

| Start | Reload the paper | Setup wizard |
| --- | --- | --- |
| ![Start screen](docs/screenshots/start.png) | ![Reload instructions after the first pass](docs/screenshots/reload.png) | ![The question about the test sheet](docs/screenshots/setup.png) |

## Features

- **Two passes with a pause between them.** Odd pages first, then instructions for putting the paper back,
  then the even pages. An odd page count gets a blank last back, so the sheets stay paired.
- **Three ways in:** choose a PDF, share or open one from another app, or print from any app to the
  **DuplexPrint** printer that this app adds to Android's print dialog.
- **Printer setup wizard:** prints a two-sheet test, asks what is on the back of sheet 1, and works out how to
  reload the paper and in which order and direction to send the backs.
- **Community printer profiles** from [duplexprint-profiles](https://github.com/madarlevi/duplexprint-profiles):
  search, filter by status, apply, correct with the Profile Assistant, and submit your own.
- **Personal profiles** with import and export. The files are interchangeable with the Windows app.
- The job in progress is saved, so the second pass is still there if Android closes the app while you are at
  the printer.
- PDF pages are copied, not rasterised, so text stays sharp. The original file is never changed.

## Install

Android 8.0 or newer is needed, and a print service for your printer (Android's built-in one covers most
network printers; others need the manufacturer's plugin from Google Play).

1. Download `DuplexPrint-vX.Y.Z.apk` from the [latest release](https://github.com/madarlevi/DuplexPrint-Android/releases/latest)
   on the device. The `.sha256` file next to it lets you check the download.
2. Open it, and allow installing from this source when Android asks.

Later versions install over the earlier one and keep your profiles. Releases are signed with the certificate
whose SHA-256 fingerprint is
`FB:4E:20:37:24:77:FC:13:4D:CE:64:AB:6A:45:6A:91:86:BA:D1:10:73:69:2C:74:39:9D:0D:7A:E1:63:44:BC`.

## How it differs from the Windows app

| | Windows | Android |
| --- | --- | --- |
| Choosing the printer | In the app; passes print silently | In Android's print dialog, once for each pass. Android does not let an app print without it. |
| Print settings | Fixed by the app | Chosen in the dialog. Pick one copy, all pages and no two-sided printing. The app warns afterwards about several copies, two-sided mode, or a different printer for the backs. |
| PDF output | 600 dpi images | The original pages |
| Watched folder | Yes | Replaced by sharing and the DuplexPrint printer |

A profile that works on Windows may need a new test here: Android uses a different printer driver, which can
send the pages in another order. Run the setup wizard, or **Nem működik jól…** on the profile.

## Privacy

Documents stay on the device until you send them to a printer, and the copies are deleted when the job is
finished. The app connects to the internet only when you update the community profiles. Submitting a profile
opens a form in your browser. There is no analytics.

## Build

JDK 17 or newer and the Android SDK (platform 37) are needed.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug   # APK in app/build/outputs/apk/debug
./gradlew connectedDebugAndroidTest                   # needs a device or an emulator
```

| Folder | Contents |
| --- | --- |
| `core/` | Profiles, catalog, calibration and the wizard's steps. Plain Kotlin, tested on the JVM. |
| `print/` | Splitting the PDF, the print dialog, the DuplexPrint printer and its inbox. |
| `ui/` | Jetpack Compose screens. |

`versionName` follows the Windows app, because profiles state the DuplexPrint version they need. To release,
set the signing secrets described in [release.yml](.github/workflows/release.yml) and push the tag `v<versionName>`.

## Status

The profile rules, the wizard and the PDF splitting have automated tests, and the print flow was tried on an
emulator. **It has not been tested with a physical printer yet.** Run the setup wizard before printing
something important.

## License

[MIT](LICENSE). The app includes [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android), AndroidX and
Kotlin libraries, all under the Apache License 2.0.
