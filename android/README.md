# FM-1 DJ for Android

The companion targets Android 6.0 (API 23) through Android 15 (API 35). It uses the system document picker, Android MIDI, USB audio routing, and `MediaPlayer`. Beat-grid analysis uses a deterministic multi-band spectral-flux detector, autocorrelation tempo/phase estimation, and bass/chroma-informed downbeat scoring.

Open `android/` in Android Studio or build with Gradle 8.9 and Android SDK 35:

```sh
gradle -p android :app:assembleDebug
```

Track analysis stores a normalized 32,768-bin waveform envelope and versioned fixed/dynamic sample-frame beat grids in durable
app-private storage. Beat grids retain integer 64-bit sample-frame anchors and a double-precision samples-per-beat
period. The default fixed mode uses one constant tempo and phase for the whole track; the dynamic mode tracks sustained
tempo changes and emits sparse, confidence-gated warp markers. When such markers exist, master and headphone playback
recalculate the local playback-rate multiplier from the current sample-frame segment every 50 ms, keeping user tempo,
nudge and brake controls in the rate calculation. This rate-following also changes pitch, consistent with the existing
tempo control. Deck loading reuses cached waveform peaks and skips
decoding when the waveform and both beat grids are cached; missing waveform or beat-grid data is analyzed on demand. The
per-track analysis action saves waveform data even when beat-grid confidence is low,
and **ANALYZE ALL** queues tracks missing either cache. PCM for platter scratching is decoded lazily on first use
instead of competing with normal track loading and playback. Fader-only changes update gain without changing playback
rate or redrawing the full deck; fader gain writes are coalesced off the UI thread, and master/cue play-pause operations
are serialized off the UI thread to keep controller input responsive. **SYNC** matches and keeps the selected deck's
tempo locked to the other deck within ±16%; changing the locked deck's tempo control releases the lock, and SYNC never
repositions either playhead. Nudge keys bend speed while playing and move a paused playhead in 30 ms steps without
starting the deck. The FM-1 coalesces display invalidations into a roughly 30 Hz redraw cadence.

The phone owns track browsing, playback, and processing; the FM-1 is a two-deck control surface and waveform/timeline display. The two independent playlists remain side-by-side in portrait and landscape. Each browser has **LOAD FOLDER**, **ANALYZE ALL**, **CLEAR FOLDER**, and **ANALYZE TRACK** actions below its track list. Tap a track to select it for analysis, or tap its **LOAD A/B** button to load it; long-press a track to remove it. **SEARCH / ADD** opens the search, filters and individual-file picker. Folder import replaces only that pane's list. Clear/remove never deletes source audio, and locally saved cues remain available if the same URI is reimported. The two playlist selections persist across launches. Scroll the page if needed on smaller screens.

On the FM-1, with the selection menu closed, **OCT−** selects Playlist 1 and **OCT+** selects Playlist 2. Turn **SELECT** to open and scroll the selected playlist. While the menu is open, **OCT−** loads the highlighted track to Deck A and **OCT+** loads it to Deck B. The menu closes after five seconds without SELECT input. Analysis runs are serialized; **STOP** cancels a playlist's queued batch. Connect the FM-1 via USB OTG or Bluetooth MIDI. Audio-routing and output-test controls are in **SETTINGS**.

The experimental Windows preparation companion and secure Wi-Fi receiver are described in [`windows/README.md`](../windows/README.md). The earlier transfer prototype was exercised on one phone; redesigned pairing and other devices remain unverified. Imported tracks are kept in app-private storage and are removed if the app is uninstalled; retain PC backups.

Each deck has its own LOW/MID/HIGH EQ knobs and kill buttons. **SETTINGS → MIXER / HEADPHONE VOLUME** opens the headphone volume, channel faders and level meters. Tap a meter to enable Android's playback-visualization permission; capture is not recorded or stored. Set the Android output device's headphone level safely before monitoring. While playing, Android sends interpolated FM-1 position updates every 100 ms and refreshed waveform windows every 250 ms; outbound MIDI updates are coalesced off the UI thread.

Install `dj-controller/build/fm1-dj-controller.fwsc` to boot directly into the DJ screen. The red-marked black keys nudge Deck A backward/forward (keys 1/3), toggle Deck A/B headphone cue (keys 8/17), and nudge Deck B backward/forward (keys 22/25). While playing, hold a nudge key to bend speed by ±4%; releasing it smoothly restores the set tempo. Key lock is temporarily bypassed during the bend and restored afterward. While paused, nudges seek in 30 ms steps. Dragging a record is a separate scratch gesture. The first/last white keys toggle Deck A/B play/pause; the three inner white keys on each end toggle low/mid/high EQ kills. **FX / SEL / ENV / LFO / EDIT** are Deck A cues 1–5; **HOME / SAVE / ARP / SEQ / PLAY-STOP** are Deck B cues 1–5. K1/K2 control Deck A/B tempo; K3/K4 control Deck A/B faders.

On the phone, tap an empty cue pad to drop a cue at the current position, tap a set pad to jump, or long-press a pad to replace it. The three main pads are visible on each deck; cues 4–5 are under **MORE** and all five can appear on the overview rail. Cues are saved locally by track URI for supported audio formats and are retained when a playlist is cleared. Reimporting the same URI restores them; moving a file or choosing a different URI may not. On the FM-1, hold **REC** while pressing a cue pad to store it locally. For seekable MP3s the app additionally attempts to write Serato `Serato Markers_` metadata; if the provider or file cannot be safely updated, the local cue remains saved and the error is reported. Existing embedded cues are imported only where no local cue exists.

The app estimates BPM and provides **ANALYZE ALL**, **ANALYZE TRACK**, and per-deck **MORE → HALF BPM / DOUBLE BPM** controls. Analysis scans run one at a time; successful BPM values are stored by track URI. Failed or low-confidence scans can be retried. The first platter-scratch gesture may start a separate PCM preparation pass; touch the platter again after the app reports that scratch audio is ready.

Hold **GLOBAL** for momentary performance mode; double-tap it to latch the mode, then tap once to exit. Knobs 1–4 control Auto-Filter rate, resonance, Scatter density and brake duration. The first four pads trigger beat-repeat lengths from 1/2 to 1/16 beat, pads 5–6 run clocked Scatter patterns, pad 7 runs a vinyl brake, and pad 8 backspins. The app maps filter/resonance to Android's Equalizer effect, volume gates to the master and cue gains, beat-repeat to a short repeating seek loop, and backspin to the cached PCM scratch renderer when available. Hardware effects are sent as MIDI for other compatible DJ apps as well; the FM-1 emits an internal MIDI Clock based on analyzed BPM when no incoming clock is present.

The USB-MIDI protocol uses manufacturer ID `7D 46 4C`:

| Message | Payload |
| --- | --- |
| FM-1 to app, hot-cue press/release | Note On/Off, notes 36–39 and 48 for Deck A; 40–43 and 49 for Deck B |
| FM-1 to app, REC held state | CC 25, 127 while held and 0 on release |
| FM-1 to app, headphone jack state | CC 26: 127 plugged in, 0 unplugged, 64 unavailable |
| FM-1 to app, shifted performance pads | Note pairs 80–87 for beat-repeat, Scatter, brake and backspin |
| FM-1 to app, shifted effect controls | CC 7 volume gate; CC 71 resonance; CC 74 filter; CC 76 brake/speed |
| FM-1 to app, open/load playlist | Note On 44 opens Playlist 1; 45 opens Playlist 2; pressing the same note again while its menu is open loads the selected track to Deck A/B |
| FM-1 to app, play/pause | Note On 46 for Deck A; 47 for Deck B |
| FM-1 to app, system Stop | Ignored; deck transport is controlled independently by notes 46 and 47 |
| FM-1 to app, held jog | Note On/Off 52/53 for Deck A backward/forward; 56/57 for Deck B |
| FM-1 to app, headphone cue | Note On 54/55 toggles Deck A/B headphone cue |
| FM-1 to app, EQ kill toggles | Note On 59–61 for Deck A low/mid/high; 62–64 for Deck B |
| FM-1 to app, encoders | CC 20–23: absolute tempo A, tempo B, fader A, fader B; CC 104/105: fine tempo steps for Deck A/B, value 1 increases by 0.1 BPM and 127 decreases by 0.1 BPM. Older firmware without CC 104/105 uses the coarser absolute tempo controls. |
| FM-1 to app, playlist scroll | CC 24, values above 64 scroll forward; below 64 scroll backward |
| App to FM-1, deck state | `F0 7D 46 4C 71 <deck> <position: 0-127> <playing: 0-1> <headphone-cue: 0-1> <position: 14-bit> <EQ-kill mask: 3 bits> F7` |
| App to FM-1, waveform | `F0 7D 46 4C 72 <deck> <source-start: 14-bit> <source-width: 14-bit> <120 amplitudes: 0-127> <viewport-width: 14-bit> F7` |
| App to FM-1, hot-cue positions | `F0 7D 46 4C 73 <deck> <five positions: 0-126; 127 means unset> F7` |
| App to FM-1, adjusted BPM | `F0 7D 46 4C 75 <deck> <BPM tenths: low/high 7-bit> F7` |
| App to FM-1, live deck level | `F0 7D 46 4C 76 <deck> <level: 0-127> F7`, refreshed at 10 Hz while a track is loaded |
| App to FM-1, playlist window | `F0 7D 46 4C 74 <menu flags: bit 0 open, bit 1 playlist 1/2> <selected lo/hi> <total lo/hi> <window-start lo/hi> <entry count> <length/name...> F7` |

Playlist indices/counts and position/window values are 14-bit base-128 pairs (low byte first); names are 7-bit ASCII, length-prefixed, with up to seven visible rows. The FM-1 receives an eight-beat source window, crops a four-beat viewport around the current position, and scrolls that waveform under a stationary center playhead. The Android waveform uses the same four-beat zoom and marks stored cue points. Waveform analysis uses a normalized high-resolution peak envelope and continues on multichannel files even when their channel layout is not supported by the DVS PCM cache. Beat-grid analysis combines positive spectral flux from 20–150 Hz and above 4 kHz, searches 70–180 BPM with autocorrelation plus a periodic comb phase score, and estimates bar one from four-beat bass/chroma changes. Fixed grids remain constant-tempo; dynamic grids use beat-path tracking with sparse warp markers only for sustained, confident drift. Playback consumes dynamic marker slopes to vary the deck rate at the current source position, correcting local tempo drift while retaining the selected overall tempo. This does not automatically phase-align tracks started at different beat positions. Analysis processes at most the first two minutes to reduce CPU time, then extends the detected grid over the media duration. BPM detection may be unavailable or inaccurate for short, quiet, or rhythmically irregular tracks. Fine encoder adjustments trim by 0.1 BPM per detent and stay within the deck's ±16% range. Master and cue output gains include headroom to reduce clipping. USB audio, MIDI, Bluetooth, and simultaneous output routing still vary by Android device and adapter; test both decks and both routes on the target phone before performance.

## Deck audio engine

Both decks are decoded to PCM on load and mixed in-app (`EnginePlayer` / `EngineOutput`) into one persistent stream per output (master and headphone). Play, pause, song changes and cue toggles never stop or start an Android audio stream, so one deck can no longer interrupt the other. EQ, filter and level meters run inside the engine. Tempo changes resample, so pitch follows tempo (no key lock), and a track needs a short decode before it can play. Platter scratch still opens its own short-lived streams.

If Android loses either output stream, both decks pause and cue is turned off. Check the connections and selected routes, then use **SETTINGS → RETRY AUDIO OUTPUTS** and press play again. The app will not start a replacement mixer while the previous mixer is still running, and it writes silence until Android confirms the selected output. Some phones or adapters may still be unable to maintain two simultaneous outputs.

The output test sends silence until Android confirms the selected device and stops if the route changes. A successful individual test does not establish that both outputs work simultaneously. If wired headphones do not appear in the cue selector, first confirm they work with another phone app; the selector depends on Android reporting the connected audio device.

## Bluetooth MIDI and phone DJ splitter

Open **SETTINGS** at the top of the deck screen for MIDI connection and audio routing controls; use **BACK TO DECKS** to return without interrupting playback.

On the FM-1, press **GLOBAL + REC** together with the other controls released to open the Bluetooth MIDI menu. Release both, then press **REC** to turn MIDI Bluetooth on or off; press **GLOBAL** to return. The screen shows whether MIDI is ready, linked or connected. Bluetooth is for controls and display data, not audio. In the app, choose **MIDI CONNECTION: AUTO / USB / BLUETOOTH**, then **Bluetooth MIDI** and select the FM-1 from the scan. Grant Bluetooth permissions when requested; Android 6–11 also requires location permission and may require location services for BLE scanning. USB can remain attached for audio while Bluetooth is selected for controls. Reconnect MIDI if the link drops. Actual latency depends on the phone and radio environment.

For USB-to-Bluetooth handoff, connect the FM-1 over USB MIDI, then choose **MIDI CONNECTION → Switch connected FM-1 from USB to Bluetooth**. Grant the requested permissions and keep USB connected until the app reports that the bidirectional handshake passed. This does not guarantee the link will persist after unplugging: test the controls afterwards. The Moto G54 has reported a connection loss and remains unverified. Ensure the FM-1 battery has enough charge before unplugging. USB audio through the FM-1 stops when unplugged; Bluetooth carries MIDI, not audio. Select a different master output before playing.

The existing separate-output routing remains the default. To use the phone jack instead, connect a **stereo-to-dual-mono DJ splitter**, pause both decks, turn their cues off, and enable **PHONE DJ SPLITTER** in **AUDIO ROUTING SETTINGS**. Left is mono master; right is mono headphone cue. A standard stereo Y splitter does not separate them, and Android cannot detect which kind of cable is attached. Turn off Android's mono-audio accessibility setting and any channel-mixing effects. Start with low volume and verify the channels before connecting a sound system; the phone and adapter must preserve stereo separation. The app uses one output stream for both channels and pauses the decks if the wired output disconnects. Scratch/backspin and the separate-output test are unavailable in this mode. Disable the toggle to restore the previous separate-output selection; the toggle is off when the app restarts.

## Deck screen, mixer and key lock

Each deck has a red (A) or blue (B) four-beat waveform and a parallel zoomed-out waveform; both move upwards during playback. The narrow rail beside each overview shows the whole track and colored cue markers; tap the rail to seek. EQ kills reach full kill in 500 ms. **MORE** exposes extra cues, tempo, gain and BPM correction. The mixer is in **SETTINGS**. KEY LOCK is experimental and off by default. Tempo range is ±16%.

Each deck has on-screen backward and forward **NUDGE** buttons. These replace the
touchable spinning record; the screen no longer provides platter scratching.

## Third-party code

BPM detection and key lock use SoundTouch 2.4.1 (https://www.surina.net/soundtouch/), licensed LGPL-2.1, vendored in `app/src/main/cpp/soundtouch`.
