# FM-1 DJ Controller firmware

This is a separate, DJ-only FM-1 firmware application built on fm1-base. It does not include LOOM-8's synthesizers,
sequencer, or groovebox pages. It starts directly on the DJ screen.

The Android companion handles track browsing, playback, cue points, tempo, and deck volume. In the app's audio
routing settings, **USE FM-1 MASTER · AUTO SPEAKER / STEREO JACK** sends master audio to the FM-1; the FM-1
headphone-jack switch reports whether a cable is inserted, and the hardware audio output follows that state. Keep
headphone cue on a different Android output for split master/cue operation. Connect over USB OTG, choose the outputs
in the app's audio routing controls, then connect the external stereo cable or headphones to the FM-1 as needed.
Other Android, Bluetooth, and USB audio outputs may be selected when available.

The Android app sends interpolated playhead positions every 100 ms, refreshed waveform windows every 250 ms, and
per-deck output levels at 10 Hz. The firmware interpolates between position updates and limits screen redraws to
roughly 30 Hz, keeping incoming controls and MIDI processing responsive between frames.

The cue buttons are FX / SEL / ENV / LFO / EDIT for Deck A and HOME / SAVE / ARP / SEQ / PLAY-STOP for Deck B.
Tap a stored cue to jump to it; hold REC while pressing a pad to write its position into an MP3's Serato metadata.
With GLOBAL held, the first eight pads become momentary performance triggers; double-tap GLOBAL to latch that layer,
then tap GLOBAL once to exit. The Android app keeps two independent playlists: Playlist 1 feeds Deck A, Playlist 2
feeds Deck B. Turning SELECT opens and scrolls whichever playlist was viewed most recently. OCT− opens Playlist 1 and
OCT+ opens Playlist 2; press the same button again while its menu is open to load the selected track to that deck.
The first/last white keys toggle Deck A/B play/pause; the three inner white keys on each end toggle that deck's
low/mid/high EQ kills. Black keys 1/3 gently nudge Deck A playback speed backward/forward, 8/17 toggle Deck A/B
headphone cue, and 22/25 gently nudge Deck B speed backward/forward. Nudges do not stop, scratch, or seek the track;
while playing, holding a key bends speed by ±4%, returning smoothly to the set tempo on release. Key lock is bypassed during the bend and restored afterward. While paused, nudges move the playhead
without starting playback. K1/K2 adjust Deck A/B tempo; the bottom
row shows analyzed BPM for both tracks, while K3/K4 control Deck A/B faders at three times the previous per-turn sensitivity. The FM-1 displays both scrolling
waveforms (red Deck A, blue Deck B), stationary center playheads, cue markers when the playlist is closed, and green/orange/red level meters along the outside edges for Deck A and Deck B. A playing transport key is dimly lit and turns off when paused; headphone-cue keys are bright while enabled. EQ keys are bright when their band is active and turn off when killed; nudge controls remain dim, and stored cue pads light.
The GLOBAL screen shows BPM, FX state, LFO/scatter/brake telemetry, and the four shifted knob values. Shifted knobs
control the synced Auto-Filter rate, resonance, Scatter density, and brake duration. The pads send beat-repeat,
Scatter, vinyl-brake, and backspin notes; Scatter also emits volume/filter gates, and brake/backspin emit tempo curves.
Internal MIDI clock follows the analyzed BPM; incoming MIDI Clock takes over while it is present. MIDI output is
available over USB and the FM-1's BLE-MIDI links.

With other controls released, press **GLOBAL + REC** together to open the Bluetooth MIDI menu. Release both, then
press **REC** to enable or disable Bluetooth and **GLOBAL** to return. In the Android app choose **MIDI CONNECTION**
and **Bluetooth MIDI**, grant the requested permissions, and select the FM-1. Bluetooth carries MIDI controls and
display data only; audio still uses the selected wired output. The app also offers a manually enabled phone-jack
DJ-splitter mode (mono master left, cue right); its normal separate-output routing remains available.

With the updated Android companion and FM-1 connected by USB MIDI, choose **MIDI CONNECTION → Switch connected
FM-1 from USB to Bluetooth**. Keep USB connected until the app reports a bidirectional handshake, and test the
controls after unplugging; a successful handshake does not guarantee a persistent link. The Moto G54 handoff remains
unverified. Ensure the FM-1 battery is sufficiently charged; its USB audio output disconnects with the cable.
Bluetooth carries MIDI only. The updated firmware source shows USB, BLE, U+B, or OFF on its main screen; this
indicator is not present in the existing distributed firmware build.

Build from the repository root with the open toolchain and pinned AC79 SDK:

```sh
AC79_SDK=/path/to/ac79-sdk FM1B_OPEN_TC=/path/to/pi32v2-llvm/bin python3 base/tools/build.py dj-controller
```

The installable package is `dj-controller/build/fm1-dj-controller.fwsc`.

The companion protocol uses MIDI manufacturer bytes `7D 46 4C`: command `71` updates a deck's playhead,
transport, headphone-cue state, 14-bit normalized playhead position, and three-bit EQ-kill mask; command `72`
carries the 14-bit source-window start and width, 120 waveform bins, and 14-bit viewport width; `73` carries five hot-cue positions, `74` carries the visible
playlist window and identifies its browse playlist with menu-flag bit 1 (bit 0 indicates whether the menu is open), `75` carries adjusted BPM in tenths, and `76` carries a deck's normalized output level (0–127). Hot-cue buttons send MIDI notes 36–43; OCT-/OCT+ send notes
44/45. With the menu closed, they select Playlist 1/2 as the browse source; with it open, OCT- loads the selected track to Deck A and OCT+ loads it to Deck B. Keyboard keys 0/26 send notes 46/47 for play/pause; keys 1/3/22/25 send held
notes 52/53/56/57 for jogging; keys
8/17 send 54/55 for headphone cue; and keys 2/4/6/21/23/24 send 59–64 for EQ kills. K1–K4 send CC 20–23 for tempo A,
tempo B, fader A, and fader B; tempo encoders additionally send CC 104/105 relative steps for 0.1 BPM adjustments in
the Android companion; SELECT sends CC 24 to scroll the playlist.

Cue five uses notes 48 (Deck A, EDIT) and 49 (Deck B, PLAY-STOP). REC sends CC 25 while held. In GLOBAL mode, the
first eight pads send note pairs 80–87; shifted knobs use CC 71 (resonance), CC 74 (filter), and CC 76 (brake speed),
while Scatter gates use CC 7. CC 26 reports the headphone jack state: 127 plugged in, 0 unplugged, 64 unavailable.
Internal MIDI Clock is emitted while the performance layer or Auto-Filter is active.

Embedded Serato cue edits currently support seekable MP3 files with ID3v2.3/v2.4 tags and update the legacy
`Serato Markers_` GEOB record (the first five cue slots). The Android app keeps a temporary safety copy during a
write and restores it if an in-place update fails. Non-MP3 files, non-seekable document providers, and ID3 tags with
unsupported transformation flags are refused rather than rewritten.
