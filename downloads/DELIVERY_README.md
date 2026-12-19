# FM1 DJ experimental delivery

This package contains the Android DJ app, FM-1 DJ firmware and Windows music
preparation companion. It is experimental and is not intended for a live set.

## What is in this package

- `Android/fm1-dj-android-debug.apk`: the debug app build tested on one phone.
- `Firmware/fm1-dj-controller.fwsc`: the existing FM-1 DJ firmware build.
- `Windows/klepto-dj-preparation.jar`: the Windows preparation app.
- `Start-Windows-DJ.cmd`: launches the Windows app after Java is installed.
- `docs/`: offline guides, control map, illustrations and licence notices.

## Before installing

- **Android:** copy the APK to the phone and open it. Android may ask permission
  to install from the app that downloaded or opened it. This is a debug build;
  Android devices and audio formats vary. Keep backups: uninstalling the app
  removes app-private tracks and cues.
- **Firmware:** installation and recovery have not been independently verified
  across FM-1 firmware versions. Read the firmware guide and establish a recovery
  plan before flashing. This package does not flash the device automatically.
- **Windows:** install Java 17 or newer and FFmpeg separately; neither is included.
  Run `Start-Windows-DJ.cmd`, then select FFmpeg in the app if it is not on PATH.
  The companion is a work in progress, not the requested full split-pane file
  manager. PIN pairing, trusted-device management and resumable transfer are
  not implemented.

## Guides

- [Project README](https://github.com/jujuwashere99/fm1-dj#readme)
- [Android setup and audio routing](docs/android/README.md)
- [Illustrated FM-1 controls](docs/dj-controller/CONTROLS.md)
- [Firmware guide](docs/dj-controller/README.md)
- [Windows preparation and transfer guide](docs/windows/README.md)
- [Source repository and latest online guides](https://github.com/jujuwashere99/fm1-dj)

If Android loses an output, pause safely, check the selected routes and try
**Settings > Retry Audio Outputs**. Simultaneous outputs depend on the phone and
adapter and can still fail.
