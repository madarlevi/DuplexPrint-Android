# DuplexPrint for Android

[![Android build](https://github.com/madarlevi/DuplexPrint-Android/actions/workflows/ci.yml/badge.svg)](https://github.com/madarlevi/DuplexPrint-Android/actions/workflows/ci.yml)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF)
![MIT](https://img.shields.io/badge/license-MIT-green)

**Print the fronts. Reload the stack. Tap to print the backs.**

Manual duplex printing of PDF, Word, Excel, PowerPoint and other documents from an Android phone or tablet, for printers that print on one side only.
This is the Android version of [DuplexPrint for Windows](https://github.com/madarlevi/DuplexPrint), with the
same printer profiles. The interface is Hungarian.

| Start | Preview | Reload the paper | Setup wizard |
| --- | --- | --- | --- |
| ![Start screen](docs/screenshots/start.png) | ![Preview of a Word document, with the sheet and side of each page](docs/screenshots/preview.png) | ![Reload instructions after the first pass](docs/screenshots/reload.png) | ![The question about the test sheet](docs/screenshots/setup.png) |

## Features

- **Two passes with a pause between them.** Odd pages first, then instructions for putting the paper back,
  then the even pages. An odd page count gets a blank last back, so the sheets stay paired.
- **Opens more than PDF:** Word, Excel, PowerPoint, OpenDocument, RTF, plain text, CSV, and pictures.
  They are converted on the device by the LibreOffice engine; nothing is uploaded.
- **Preview** of every page before printing, showing which sheet and side it goes on. Tap a page to enlarge it.
- **Three ways in:** choose a document, share or open one from another app, or print from any app to the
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

1. Download the APK for your device's processor from the
   [latest release](https://github.com/madarlevi/DuplexPrint-Android/releases/latest), on the device:

   | File | For |
   | --- | --- |
   | `…-arm64-v8a.apk` | Almost every phone and tablet. **Choose this one** unless it does not install. |
   | `…-armeabi-v7a.apk` | Older or low-end 32-bit devices |
   | `…-x86_64.apk` | Chromebooks and emulators |

   The `.sha256` files let you check the download.
2. Open it, and allow installing from this source when Android asks.

The conversion engine makes the download about 90 MB, and the installed app about 250 MB.

Later versions install over the earlier one and keep your profiles. Releases are signed with the certificate
whose SHA-256 fingerprint is
`FB:4E:20:37:24:77:FC:13:4D:CE:64:AB:6A:45:6A:91:86:BA:D1:10:73:69:2C:74:39:9D:0D:7A:E1:63:44:BC`.

## Documents it opens

| Kind | Formats |
| --- | --- |
| Word and text | DOCX, DOC, ODT, RTF, TXT, with templates and macro-enabled files (DOCM, DOTX, …) |
| Excel and tables | XLSX, XLS, XLSB, XLSM, ODS, CSV, TSV |
| PowerPoint | PPTX, PPT, PPSX, PPTM, ODP |
| Pictures and drawings | JPEG, PNG, WebP, HEIC, GIF, BMP, TIFF, SVG, ODG |
| PDF | Copied page by page, without conversion |

- The layout is LibreOffice's, so it can differ slightly from Microsoft Office, mostly when the document uses
  fonts that the device does not have. Check the preview. For an exact copy, save the document as PDF first.
- Excel files print every sheet, with the print areas and page settings saved in the file.
- Macros never run, and pictures that a document links to on the internet are not downloaded.
- Not supported: password-protected documents, web pages, and Apple Pages, Numbers and Keynote. If another app can open
  the document, print it from there to the **DuplexPrint** printer.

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

The first build downloads the LibreOffice engine (three packages, 260 MB together) from F-Droid and checks it against the
SHA-256 values in [build.gradle.kts](app/build.gradle.kts). Add `-Pduplexprint.abis=x86_64` to fetch and
build it for one processor type only.

| Folder | Contents |
| --- | --- |
| `core/` | Profiles, catalog, calibration and the wizard's steps. Plain Kotlin, tested on the JVM. |
| `print/` | Splitting the PDF, the print dialog, the DuplexPrint printer and its inbox. |
| `office/` | Converting documents to PDF. The LibreOffice engine runs in a separate process. |
| `ui/` | Jetpack Compose screens. |

`versionName` is compared with the DuplexPrint version that profiles ask for, so it never goes below the Windows version they need. To release,
set the signing secrets described in [release.yml](.github/workflows/release.yml) and push the tag `v<versionName>`.

## Status

The profile rules, the wizard, the document conversion and the PDF splitting have automated tests, and the print flow was tried on an
emulator. **It has not been tested with a physical printer yet.** Run the setup wizard before printing
something important.

## License

[MIT](LICENSE). The app includes [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android), AndroidX and
Kotlin libraries, all under the Apache License 2.0.

The APK also contains the unmodified engine of [LibreOffice](https://www.libreoffice.org) 26.2.7.3 from The Document
Foundation, under the [Mozilla Public License 2.0](https://www.mozilla.org/MPL/2.0/), with its third-party
components and fonts under their own licenses. Its source code is at
[git.libreoffice.org/core](https://git.libreoffice.org/core), and the exact source of the packages used is on
[F-Droid](https://f-droid.org/packages/org.documentfoundation.libreoffice/). DuplexPrint is not affiliated with or
endorsed by The Document Foundation.
