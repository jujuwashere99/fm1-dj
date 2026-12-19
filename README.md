# FM1 DJ

![Concept illustration of Windows preparation, Android DJ, and an FM-1 MIDI controller](fm1-dj-media/concept.png)

*Concept illustration, not screenshots or a depiction of the actual controls.*

FM1 DJ is an experimental DJ controller firmware and companion software project by
Nathaniel Caballero. It combines an M-VAVE FM-1 controller, an Android DJ app,
and a Windows track-preparation companion.

**Work in progress:** pairing, transfer, browser and analysis are being redesigned.
The current source is not a finished release. Do not rely on it for a live set.
An earlier transfer prototype was exercised on one phone; other Android devices
and FM-1 firmware installation and recovery still require verification.

## Source and setup

- [Firmware and controls](dj-controller/README.md)
- [Android app](android/README.md)
- [Windows companion](windows/README.md)

Clone with submodules to obtain the pinned `fm1-base` firmware build dependency:

```sh
git clone --recurse-submodules https://github.com/jujuwashere99/fm1-dj.git
```

Each component's guide describes its toolchain and build requirements. The Windows
app currently needs Java 17 and a separately installed FFmpeg. The Android app
uses Gradle, Android SDK 35 and the NDK. These are source builds, not a finished
installer or release package.

## Licences and attribution

FM1 DJ builds on [fm1-base](https://github.com/charlesvestal/fm1-base) and
contains code developed in the [fm1-loom](https://github.com/charlesvestal/fm1-loom)
project. Preserve the licence and copyright notices in each source file.
The repository includes MPL-2.0 and GPL-3.0 licence texts; the Android app
includes SoundTouch under LGPL-2.1, with its licence in the SoundTouch directory.
