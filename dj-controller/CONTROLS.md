# FM-1 DJ controls

![Illustrated FM-1 DJ button guide](controls.svg)

![Concept illustration of the FM-1 DJ setup](../fm1-dj-media/concept.png)

![FM1 DJ concept artwork card](../fm1-dj-media/hub-card.jpg)

The two images above are concept illustrations, not screenshots or exact
representations of the app or hardware controls. Use the control map and tables
below for the actual mapping.

## Deck controls

The button IDs in the illustration are firmware key IDs, not MIDI note numbers.

| Deck | Key ID | Action |
|---|---:|---|
| A | 0 | Play / pause |
| A | 1 / 3 | Nudge playback backward / forward while held |
| A | 2 / 4 / 6 | Low / mid / high EQ kill |
| A | 8 | Toggle headphone cue |
| B | 26 | Play / pause |
| B | 25 / 22 | Nudge playback forward / backward while held |
| B | 21 / 23 / 24 | Low / mid / high EQ kill |
| B | 17 | Toggle headphone cue |

EQ LEDs are bright when that band is active and off when killed. A playing deck's transport LED is dim; it is off while paused. Headphone-cue LEDs are bright while cue is enabled.

While a deck is playing, hold a nudge key to bend speed by ±4%; release it to return smoothly to the set tempo. Key lock is bypassed during the bend and restored afterward. While paused, the same keys move the playhead in 30 ms steps without starting playback; release leaves it paused.

## Cue pads

| Deck A | Deck B |
|---|---|
| FX | HOME |
| SEL | SAVE |
| ENV | ARP |
| LFO | SEQ |
| EDIT | PLAY (cue 5) |

Tap a stored pad to jump to its cue. Deck B's **PLAY** pad is cue 5, separate from the key 26 play/pause control. Hold **REC** and press a pad to save the current position locally for any supported track. For seekable MP3s the app also attempts to write Serato metadata; it reports a failure without losing the local cue.

## Knobs and navigation

- **K1 / K2:** Deck A / Deck B tempo. The Android companion fine-tunes by 0.1 BPM per encoder detent.
- **K3 / K4:** Deck A / Deck B volume fader.
- **SYNC:** Match the deck's BPM precisely to the other deck within the ±16% tempo range; it does not reposition the playhead.
- **SELECT:** Open and scroll the selected browse playlist on the FM-1 screen. The playlist closes after five seconds without SELECT input; this only hides the menu and does not change either deck's loaded track.
- **OCT- / OCT+:** While the menu is closed, select Playlist 1 / Playlist 2 as the browse source. While it is open, load the highlighted track to Deck A / Deck B, regardless of which playlist is open.
- **GLOBAL:** Hold for temporary performance mode; double-tap to latch it, then tap once to exit. The first eight pads become effects while this mode is active.
- **GLOBAL + REC:** With other controls released, open Bluetooth MIDI settings. Release both, press REC to toggle Bluetooth, and press GLOBAL to return. Connect from the Android app's MIDI connection menu; audio remains wired.

Connect the FM-1 over USB MIDI and choose **MIDI CONNECTION → Switch connected FM-1 from USB to Bluetooth**. Keep USB connected until the app reports a handshake, then check the controls after unplugging; the Moto G54 handoff remains unverified. Ensure the FM-1 battery is sufficiently charged. Its USB audio output disconnects with the cable; Bluetooth carries controls and display data, not audio.

Use the Android app's **Audio Routing Settings** to choose master and headphone-cue outputs. Split master/cue routing depends on the phone and connected audio devices.
For a stereo-to-dual-mono DJ splitter plugged into the phone, pause both decks and turn cue off before enabling **PHONE DJ SPLITTER**. Left is mono master and right is mono cue; a normal Y splitter will not separate them. Scratch/backspin is unavailable in this mode. Switch it off to restore separate-output routing.

## Android deck and mixer

Each deck has independent LOW/MID/HIGH EQ knobs and kills, a headphone toggle and three colored cue pads. Tap an empty cue pad to set it, tap it again to jump, or long-press to replace it; cues 4–5 are under **MORE**. Red Deck A and blue Deck B waveforms scroll upward at close and overview zooms. The narrow overview rail shows track-wide cue markers and can be tapped to seek. Both playlist browsers stay side-by-side; select a track before **ANALYZE TRACK** or use its **LOAD A/B** button. Additional search and file import are under **SEARCH / ADD**. Headphone volume and channel faders are under **SETTINGS → MIXER / HEADPHONE VOLUME**.
