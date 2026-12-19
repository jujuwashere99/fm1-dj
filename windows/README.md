# Klepto DJ Windows preparation

This is a work-in-progress companion. The Windows analysis and transfer client have
been exercised locally, but the complete phone transfer and playback workflow has
not yet been verified on a device.

## Requirements and launch

Install Java 17 or newer and FFmpeg separately. Build the application from the
repository root in PowerShell:

```powershell
.\windows\build.ps1
java -jar .\windows\build\klepto-dj-preparation.jar
```

In the app, enter `ffmpeg` if it is on PATH, or use **Browse** to select
`ffmpeg.exe`. Choose an existing prepared folder, then select audio tracks.
Each successful analysis produces a `.kldj` archive containing the original audio,
waveform, BPM and fixed/dynamic beat grids. Existing archives are skipped.
Tracks without a confident beat grid are reported and not packaged.

## Send to the phone

The phone must have the matching, updated Android app installed and be on the
same Wi-Fi network. In the phone app, open **Settings → Receive Prepared Tracks**.
Keep that screen open, enter its private pairing code and a phone library folder
name in the Windows app, and choose **Send prepared tracks**. Select the `.kldj`
files to send. The connection is encrypted and the pairing code pins the phone's
certificate; do not share the code. A new code is generated when receiving is
restarted. Closing the receiving screen or leaving the app stops receiving.

On the phone, use **LOAD FOLDER** in either playlist and choose the named app
folder. Previously selected phone folders are also listed, subject to Android's
storage permissions. Existing tracks with the same filename are skipped without
being overwritten. Each folder list is a snapshot: select the folder again after
adding tracks.

Transferred tracks and their analysis are stored in the Android app's private
storage, not a general file-manager folder. Uninstalling the app removes them.
Keep the original tracks and prepared archives on the PC as backups. PC and
phone decoders can differ, so check the beat grids and playback before a set.
