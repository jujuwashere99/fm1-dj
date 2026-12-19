# FM1 DJ

![Concept illustration of Windows preparation, Android DJ, and an FM-1 MIDI controller](fm1-dj-media/concept.png)

*Concept illustration, not screenshots or a depiction of the actual controls.*

FM1 DJ is an experimental Android DJ app and firmware project by Nathaniel
Caballero. It turns an M-VAVE FM-1 into a hands-on controller for mixing tracks
from an Android phone, with an optional Windows track-preparation companion. The
phone provides the music library, deck controls and audio processing; the FM-1
provides physical controls and displays the decks' waveforms and playheads.

## What you can do

- **Mix two tracks:** browse two playlists, load decks A and B, play, pause,
  adjust tempo and faders, and view scrolling and overview waveforms.
- **Cue and shape a mix:** save and jump to hot cues, use low/mid/high EQ and
  kills, set gain, and monitor a deck separately where the phone supports it.
- **Beatmatch by hand:** hold the FM-1 or screen nudge controls to bend playback
  speed; release to return to the selected tempo. BPM analysis, beat grids and
  tempo sync are also available, but analysis should be checked by ear.
- **Use the FM-1:** control transport, hot cues, tempo, faders and EQ kills from
  the hardware. USB and Bluetooth MIDI carry controls and display data; Bluetooth
  MIDI does not carry audio.
- **Prepare music on Windows:** the companion can analyse tracks and folders,
  package waveform and beat-grid data, suggest some cue points and send prepared
  tracks to the phone using the existing experimental transfer workflow.

The app is intended for portable practice, experimenting with mixes and preparing
music using a phone and FM-1 rather than a full-size DJ setup. It can select many
audio file types, including MP3, WAV, M4A, AAC, OGG, Opus, FLAC, WMA and AIFF,
but **not every file will play**: decoding depends on the Android device, codec,
file and storage provider. Protected or unsupported files may fail.

**Experimental, not a finished release:** do not rely on this for a live set.
On the tested phone, separate FM-1 master and phone-headphone cue worked after
using **Settings → Retry Audio Outputs**; Android may still drop streams. Other
phones, adapters and audio routes may behave differently. FM-1 firmware
installation and recovery need further real-device verification. Windows
pairing, transfer and browser improvements are unfinished.

**Audio routing notice:** Moto G54 playback and phone-headphone detection are
currently unresolved. The older APK and delivery ZIP can play output-test tones
through an unintended device; keep levels low and do not rely on that test for
cue isolation. The separate candidate below fixes that test's route check, but
has not been verified on the Moto and does not claim to fix playback.

**Bluetooth notice:** A Moto G54 has reported losing control after USB-to-Bluetooth
handoff. A successful handshake before unplugging does not guarantee the link
will persist. Bluetooth carries MIDI only: the FM-1's USB audio stops when the
cable is unplugged. Ensure its battery is sufficiently charged.

An [Android Bluetooth candidate](downloads/fm1-dj-bluetooth-candidate.apk?raw=1)
handles fragmented MIDI messages and includes the audio-test route check. It
has not been verified on the Moto, and may not fix the reported disconnect.
The firmware display changes in source are not in the distributed `.fwsc`.

## Audio-test candidate

[Download the Android audio-test candidate](downloads/fm1-dj-audio-test-candidate.apk?raw=1)

This debug APK waits for Android to confirm the selected route before playing a
test tone. It is not a tested release, and simultaneous audio on the Moto G54
remains unverified. Installing an APK can interrupt the running app; do not
uninstall the existing app, as that removes app-private tracks and cues.

## Download the delivery package

[Download FM1 DJ for Android, FM-1 and Windows](downloads/FM1-DJ-experimental-delivery.zip?raw=1)

The ZIP contains the tested Android debug APK, the existing experimental FM-1
`.fwsc` firmware build, the Windows preparation app and illustrated guides.
Java 17+ and FFmpeg must be installed separately for Windows. Firmware
installation and recovery are not verified; read the included guide and make a
recovery plan before flashing.

## Install the tested Android build separately

[Download the tested Android APK](downloads/fm1-dj-android-debug.apk?raw=1)

This is the experimental **debug** build tested on one Android phone, not a
production release. On another Android device, download the APK, open it and
allow installation from the downloading app if Android prompts you. Hardware
and codec compatibility are not guaranteed. If Android rejects an update
because its signing key differs, back up your music and app data before making
any changes: uninstalling removes app-private tracks and cues.

This APK does not install firmware on the FM-1. Read the firmware guide before
making any device changes and keep a recovery plan.

## Illustrated guide

![FM-1 DJ control map](dj-controller/controls.svg)

The [illustrated control manual](dj-controller/CONTROLS.md) explains the
hardware controls and routing. The artwork below is a concept, not a screenshot.

![FM1 DJ concept artwork card](fm1-dj-media/hub-card.jpg)

## Source and setup

- [Firmware and controls](dj-controller/README.md)
- [Android app](android/README.md)
- [Windows companion](windows/README.md)

Clone with submodules to obtain the pinned `fm1-base` firmware build dependency:

```sh
git clone --recurse-submodules https://github.com/jujuwashere99/fm1-dj.git
```

Each component's guide describes its toolchain and build requirements. The Windows
app currently needs Java 17 and a separately installed FFmpeg. Building the
Android app from source uses Gradle, Android SDK 35 and the NDK.

## Licences and attribution

FM1 DJ builds on [fm1-base](https://github.com/charlesvestal/fm1-base) and
contains code developed in the [fm1-loom](https://github.com/charlesvestal/fm1-loom)
project. Preserve the licence and copyright notices in each source file.
The repository includes MPL-2.0 and GPL-3.0 licence texts; the Android app
includes SoundTouch under LGPL-2.1, with its licence in the SoundTouch directory.
