/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.util.Log;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int REQUEST_AUDIO_A = 1;
    private static final int REQUEST_PLAYLIST_FOLDER_A = 2;
    private static final int REQUEST_AUDIO_B = 3;
    private static final int REQUEST_PLAYLIST_FOLDER_B = 4;
    private static final int REQUEST_LEVEL_METER_PERMISSION = 5;
    private static final int REQUEST_BLUETOOTH_PERMISSIONS = 6;
    private static final ParcelUuid BLE_MIDI_SERVICE =
            new ParcelUuid(UUID.fromString("03b80e5a-ede8-4b33-a751-6ce34ec4c700"));
    private static final int WAVE_BINS = 120;
    private static final int ANALYSIS_BINS = 32768;
    private static final int PCM_CACHE_TRACKS = 16;
    private static final int UI_WAVE_BINS = 256;
    private static final int HOT_CUE_FIRST_NOTE = 36;
    private static final int HOT_CUE_FIFTH_A_NOTE = 48;
    private static final int HOT_CUE_FIFTH_B_NOTE = 49;
    private static final int MIDI_CC_REC = 25;
    private static final int MIDI_CC_PLAYLIST = 24;
    private static final int MIDI_CC_FM1_HEADPHONE_STATE = 26;
    private static final int MIDI_CC_FX_GATE = 7;
    private static final int MIDI_CC_FX_RESONANCE = 71;
    private static final int MIDI_CC_FX_BRAKE = 76;
    private static final int MIDI_CC_FX_FILTER = 74;
    private static final int MIDI_NOTE_FX_FIRST = 80;
    private static final int MIDI_NOTE_OCT_MINUS = 44;
    private static final int MIDI_NOTE_OCT_PLUS = 45;
    private static final int MIDI_NOTE_JOG_A_BACK = 52;
    private static final int MIDI_NOTE_JOG_A_FORWARD = 53;
    private static final int MIDI_NOTE_CUE_A = 54;
    private static final int MIDI_NOTE_CUE_B = 55;
    private static final int MIDI_NOTE_JOG_B_BACK = 56;
    private static final int MIDI_NOTE_JOG_B_FORWARD = 57;
    private static final int MIDI_NOTE_EQ_A_LOW = 59;
    private static final int MIDI_NOTE_EQ_A_MID = 60;
    private static final int MIDI_NOTE_EQ_A_HIGH = 61;
    private static final int MIDI_NOTE_EQ_B_LOW = 62;
    private static final int MIDI_NOTE_EQ_B_MID = 63;
    private static final int MIDI_NOTE_EQ_B_HIGH = 64;
    private static final int PLAYLIST_ROWS = 7;
    private static final int PLAYLIST_NAME_BYTES = 25;
    private static final int WAVEFORM_BEATS_VISIBLE = 4;
    private static final int WAVEFORM_PACKET_BEATS = 8;
    private static final long FM1_WAVEFORM_SEND_INTERVAL_MS = 250;
    private static final long FM1_STATE_SEND_INTERVAL_MS = 100;
    private static final long LEVEL_METER_UI_INTERVAL_MS = 33;
    private static final long MIDI_CONTROL_COALESCE_MS = 16;
    private static final long PLAYLIST_SCROLL_COALESCE_MS = 16;
    private static final long PLAYLIST_MENU_IDLE_TIMEOUT_MS = 5000;
    private static final long EQ_FADE_DURATION_MS = 500;
    private static final long EQ_FADE_INTERVAL_MS = 20;
    private static final long BPM_SCAN_MAX_US = 120_000_000L;
    private static final long BPM_BATCH_INTERVAL_MS = 400;
    private static final float MASTER_HEADROOM = 0.45f;
    private static final float CUE_HEADROOM = 1.0f;
    private static final long WARP_RATE_UPDATE_INTERVAL_MS = 50;
    private static final String PREFS = "loom_dj";
    private static final String FOLDER_LIBRARY_KEY = "folder-library-v1";
    private boolean keyLock = false;
    private static final String BPM_CACHE_PREFIX = "bpm-v2:";
    private static final String BPM_CORRECTION_PREFIX = "bpm-correction:";
    private static final String[] MIXER_EQ_NAMES = {"low", "mid", "high"};
    private static final long AUDIO_SYNC_INTERVAL_MS = 250;
    private static final long ROUTE_RETRY_INTERVAL_MS = 1000;
    private static final long JOG_INTERVAL_MS = 30;
    private static final long NUDGE_INTERVAL_MS = 60;
    private static final int PAUSED_NUDGE_STEP_MS = 30;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newSingleThreadExecutor();
    private final ExecutorService deckAnalysisWorkers = Executors.newSingleThreadExecutor();
    private final ExecutorService playlistWorkers = Executors.newSingleThreadExecutor();
    private final ExecutorService cueWorkers = Executors.newSingleThreadExecutor();
    private final ExecutorService audioTestWorkers = Executors.newSingleThreadExecutor();
    private final ExecutorService midiOutputWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService audioGainWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService transferWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService[] transportWorkers = {
            Executors.newSingleThreadExecutor(), Executors.newSingleThreadExecutor()
    };
    private final MidiOutbox midiOutbox = new MidiOutbox();
    private final Object midiOutputLock = new Object();
    private final Object midiControlLock = new Object();
    private final Map<Integer, Integer> pendingMidiControlChanges = new LinkedHashMap<>();
    private final int[] pendingTempoSteps = new int[2];
    private final boolean[] relativeTempoSeen = new boolean[2];
    private long pendingPlaylistScrollSteps;
    private boolean pendingPlaylistScrollInput;
    private final LibraryPane[] libraryPanes = {new LibraryPane(0), new LibraryPane(1)};
    private final List<LibraryTrack> library = new ArrayList<>();
    private final Set<String> analysisInProgress = new HashSet<>();
    private final Set<String> analysisQueuedKeys = new HashSet<>();
    private final Set<String> analysisFailedKeys = new HashSet<>();
    private final Set<String> cancelledAnalysisKeys = ConcurrentHashMap.newKeySet();
    private final ArrayDeque<BpmAnalysisJob> bpmAnalysisQueue = new ArrayDeque<>();
    private final List<AudioDeviceInfo> availableOutputs = new ArrayList<>();
    private final List<AudioDeviceInfo> cueOutputs = new ArrayList<>();
    private final Deck[] decks = {new Deck(0), new Deck(1)};
    private final long[] noteDownAt = new long[10];
    private final boolean[] cueRecordMode = new boolean[10];
    private final boolean[] controllerNotesDown = new boolean[128];

    private AudioManager audioManager;
    // Playback is pitch-coupled, so following warp markers would bend the pitch; keep a steady rate.
    private static final boolean WARP_PLAYBACK_RATE = false;
    private final EngineOutput masterOutput = new EngineOutput("master", this::onOutputFailure);
    private final EngineOutput cueOutput = new EngineOutput("cue", this::onOutputFailure);
    private AudioDeviceInfo masterDevice;
    private AudioDeviceInfo cueDevice;
    private boolean splitRoutingEnabled = true;
    private boolean phoneSplitterMode;
    private boolean audioModeFault;
    private boolean updatingPhoneSplitterToggle;
    private AudioDeviceInfo separateMasterDevice;
    private AudioDeviceInfo separateCueDevice;
    private MidiManager midiManager;
    private MidiDevice midiDevice;
    private volatile MidiInputPort midiInput;
    private MidiOutputPort midiOutput;
    private MidiReceiver midiReceiver;
    private String midiChoice = "auto";
    private BluetoothDevice selectedBluetoothDevice;
    private BluetoothLeScanner bluetoothScanner;
    private ScanCallback bluetoothScanCallback;
    private AlertDialog bluetoothScanDialog;
    private Runnable bluetoothScanTimeout;
    private volatile BluetoothHandoffProtocol.ReplyParser handoffReplyParser;
    private boolean handoffAwaitingPermission;
    private boolean handoffActive;
    private int handoffGeneration;
    private int handoffToken;
    private BluetoothDevice handoffBluetoothDevice;
    private MidiDevice handoffDevice;
    private MidiInputPort handoffInput;
    private MidiOutputPort handoffOutput;
    private MidiReceiver handoffReceiver;
    private Runnable handoffTimeout;
    private Runnable handoffRetry;
    private int midiOpenGeneration;
    private boolean midiOutputDrainScheduled;
    private volatile boolean midiOutputStopped;
    private boolean midiControlDrainScheduled;
    private boolean playlistScrollDrainScheduled;
    private TextView midiStatus;
    private TextView transferStatus;
    private PhoneTransferServer transferServer;
    private AlertDialog transferDialog;
    private int transferGeneration;
    private View mainScreen;
    private View settingsScreen;
    private TextView masterOutputLabel;
    private TextView fm1OutputStatus;
    private TextView routeStatus;
    private Spinner masterOutputSpinner;
    private Spinner cueOutputSpinner;
    private CheckBox splitRoutingToggle;
    private CheckBox phoneSplitterToggle;
    private Button fm1MasterButton;
    private Button outputTestButton;
    private TextView outputTestStatus;
    private volatile OutputTestTone currentOutputTest;
    private boolean outputTestInProgress;
    private boolean bpmAnalysisDelayPending;
    private String activeBatchAnalysisKey;
    private int activeBatchAnalysisPane = -1;
    private int fm1HeadphoneState = -1;
    private boolean refreshingRoutingUi;
    private int activePlaylistPane;
    private boolean playlistMenuOpen;
    private final Runnable drainMidiControlChangesTask = this::drainMidiControlChanges;
    private final Runnable drainPlaylistScrollTask = this::drainPlaylistScroll;
    private final Runnable hideIdlePlaylistMenu = () -> {
        if (playlistMenuOpen) {
            playlistMenuOpen = false;
            sendPlaylistState();
        }
    };
    private int headphoneVolume = 100;
    private final int[][] mixerEqValues = {{50, 50, 50}, {50, 50, 50}};
    private final LevelMeterView[] deckMeters = new LevelMeterView[2];
    private RotaryControlView headphoneVolumeControl;
    private boolean recHeld;
    private String midiTransport = "MIDI";
    private int fxGate = 127;
    private int fxFilter = 64;
    private int fxResonance;
    private int fxBrake = 127;

    private final Runnable syncAudio = new Runnable() {
        @Override
        public void run() {
            updateTempoSyncLocks();
            for (Deck deck : decks)
                syncDeck(deck);
            mainHandler.postDelayed(this, AUDIO_SYNC_INTERVAL_MS);
        }
    };

    private final Runnable syncWarpRate = new Runnable() {
        @Override
        public void run() {
            for (Deck deck : decks) {
                if (!deck.playing || deck.jogging || deck.scratchPlayer != null
                        || deck.warpRateUnsupported || deck.beatGrid == null
                        || !deck.beatGrid.hasDynamicWarpMarkers())
                    continue;
                applyWarpPlaybackRate(deck);
            }
            mainHandler.postDelayed(this, WARP_RATE_UPDATE_INTERVAL_MS);
        }
    };

    private final Runnable syncController = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            for (Deck deck : decks) {
                if (deck.uri != null && (deck.playing || deck.jogging))
                    sendState(deck);
                if (!deck.playing && !deck.jogging && deck.audioLevel > 0) {
                    deck.audioLevel = Math.max(0, deck.audioLevel - 10);
                    LevelMeterView meter = deckMeters[deck.index];
                    if (meter != null)
                        meter.setLevel(deck.audioLevel);
                }
                if (deck.uri != null && now - deck.lastLevelSentAt >= 100) {
                    sendLevelState(deck);
                    deck.lastLevelSentAt = now;
                }
            }
            mainHandler.postDelayed(this, FM1_STATE_SEND_INTERVAL_MS);
        }
    };

    private final AudioDeviceCallback audioCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
            refreshAudioOutputs(true);
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
            refreshAudioOutputs(true);
        }
    };

    private final MidiManager.DeviceCallback midiDeviceCallback = new MidiManager.DeviceCallback() {
        @Override
        public void onDeviceRemoved(MidiDeviceInfo info) {
            if (midiDevice != null && midiDevice.getInfo().getId() == info.getId()) {
                cancelBluetoothHandoff(null);
                closeMidi();
                midiStatus.setText("FM-1 MIDI disconnected. Reconnect MIDI to continue.");
            }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Arrays.fill(noteDownAt, -1);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        midiManager = (MidiManager) getSystemService(Context.MIDI_SERVICE);
        loadMixerSettings();
        keyLock = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("key-lock-v3", false);
        loadLibrary();
        buildUi();
        refreshAudioOutputs(true);
        connectMidi();
        if (midiManager != null)
            midiManager.registerDeviceCallback(midiDeviceCallback, mainHandler);
        audioManager.registerAudioDeviceCallback(audioCallback, mainHandler);
        mainHandler.post(syncAudio);
        mainHandler.post(syncWarpRate);
        mainHandler.post(syncController);
    }

    @Override
    protected void onStop() {
        stopWifiTransfer();
        if (handoffActive)
            cancelBluetoothHandoff("Bluetooth handoff stopped; USB MIDI remains selected.");
        stopBluetoothScan();
        if (bluetoothScanDialog != null) {
            bluetoothScanDialog.dismiss();
            bluetoothScanDialog = null;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        cancelBluetoothHandoff(null);
        stopBluetoothScan();
        masterOutput.close();
        cueOutput.close();
        mainHandler.removeCallbacks(syncAudio);
        mainHandler.removeCallbacks(syncWarpRate);
        mainHandler.removeCallbacks(syncController);
        mainHandler.removeCallbacks(drainMidiControlChangesTask);
        mainHandler.removeCallbacks(drainPlaylistScrollTask);
        mainHandler.removeCallbacks(hideIdlePlaylistMenu);
        synchronized (midiOutputLock) {
            midiOutputStopped = true;
            midiOutbox.clear();
        }
        synchronized (midiControlLock) {
            pendingMidiControlChanges.clear();
            pendingPlaylistScrollSteps = 0;
            pendingPlaylistScrollInput = false;
        }
        for (LibraryPane pane : libraryPanes)
            pane.analyzeAllRunning = false;
        bpmAnalysisDelayPending = false;
        bpmAnalysisQueue.clear();
        analysisQueuedKeys.clear();
        analysisInProgress.clear();
        for (LibraryPane pane : libraryPanes)
            pane.analysisButtons.clear();
        Arrays.fill(controllerNotesDown, false);
        audioManager.unregisterAudioDeviceCallback(audioCallback);
        if (midiManager != null)
            midiManager.unregisterDeviceCallback(midiDeviceCallback);
        closeMidi();
        for (Deck deck : decks)
            releaseDeck(deck);
        workers.shutdownNow();
        deckAnalysisWorkers.shutdownNow();
        playlistWorkers.shutdownNow();
        cueWorkers.shutdownNow();
        audioTestWorkers.shutdownNow();
        midiOutputWorker.shutdownNow();
        audioGainWorker.shutdownNow();
        transferWorker.shutdownNow();
        for (ExecutorService worker : transportWorkers)
            worker.shutdownNow();
        OutputTestTone activeOutputTest = currentOutputTest;
        if (activeOutputTest != null)
            activeOutputTest.close();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BLUETOOTH_PERMISSIONS) {
            for (int result : grantResults)
                if (result != PackageManager.PERMISSION_GRANTED) {
                    handoffAwaitingPermission = false;
                    midiStatus.setText("Bluetooth permission denied; USB MIDI remains available.");
                    return;
                }
            if (grantResults.length > 0) {
                if (handoffAwaitingPermission) {
                    handoffAwaitingPermission = false;
                    beginBluetoothHandoff();
                } else {
                    startBluetoothScan();
                }
            }
            return;
        }
        if (requestCode != REQUEST_LEVEL_METER_PERMISSION)
            return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            for (Deck deck : decks) {
                if (deckMeters[deck.index] != null)
                    deckMeters[deck.index].setMeterEnabled(true);
                if (deck.masterReady && deck.masterPlayer != null)
                    attachLevelVisualizer(deck, deck.masterPlayer);
            }
            setLibraryStatus("Live deck level meters are enabled.");
        } else {
            for (LevelMeterView meter : deckMeters)
                if (meter != null)
                    meter.setMeterEnabled(false);
            setLibraryStatus("Live level meters need Android audio permission; playback is unchanged.");
        }
    }

    private void requestLevelMeterPermission() {
        for (Deck deck : decks) {
            if (deckMeters[deck.index] != null)
                deckMeters[deck.index].setMeterEnabled(true);
            if (deck.masterReady && deck.masterPlayer != null)
                attachLevelVisualizer(deck, deck.masterPlayer);
        }
    }

    private void attachLevelVisualizer(Deck deck, EnginePlayer player) {
        if (deck.levelMeterTicker != null)
            return;
        Runnable ticker = new Runnable() {
            @Override
            public void run() {
                if (deck.levelMeterTicker != this)
                    return;
                EnginePlayer master = deck.masterPlayer;
                if (master != null) {
                    double amplitude = Math.min(1.0, master.consumePeak());
                    double db = 20 * Math.log10(Math.max(0.0001, amplitude));
                    int level = (int) Math.round(Math.max(0, Math.min(127, (db + 48) * 127 / 48)));
                    deck.audioLevel = level;
                    LevelMeterView meter = deckMeters[deck.index];
                    if (meter != null)
                        meter.setLevel(level);
                }
                mainHandler.postDelayed(this, LEVEL_METER_UI_INTERVAL_MS);
            }
        };
        deck.levelMeterTicker = ticker;
        mainHandler.postDelayed(ticker, LEVEL_METER_UI_INTERVAL_MS);
    }

    private void releaseLevelVisualizer(Deck deck) {
        if (deck.levelMeterTicker != null)
            mainHandler.removeCallbacks(deck.levelMeterTicker);
        deck.levelMeterTicker = null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null)
            return;
        LibraryPane pane = requestPane(requestCode);
        if (pane != null && isFolderRequest(requestCode) && data.getData() != null) {
            importPlaylistFolder(pane, data.getData(), data.getFlags());
            return;
        }
        if (pane == null || isFolderRequest(requestCode)
                || (data.getData() == null && data.getClipData() == null))
            return;

        int added = 0;
        boolean persistentAccessUnavailable = false;
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri uri = data.getClipData().getItemAt(i).getUri();
                if (addLibraryTrack(pane, uri))
                    added++;
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (SecurityException exception) {
                    persistentAccessUnavailable = true;
                }
            }
        } else {
            Uri uri = data.getData();
            if (addLibraryTrack(pane, uri))
                added++;
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException exception) {
                persistentAccessUnavailable = true;
            }
        }
        activePlaylistPane = pane.deckIndex;
        rebuildCombinedLibrary();
        saveLibrary();
        renderLibrary(pane);
        sendPlaylistState();
        if (persistentAccessUnavailable)
            setPaneStatus(pane, "Some files need their provider to remain available for future sessions.");
        else
            setPaneStatus(pane, added == 0 ? "Those tracks are already in this playlist." :
                    "Added " + added + (added == 1 ? " track." : " tracks."));
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setMotionEventSplittingEnabled(true);
        int basePadding = dp(8);
        root.setPadding(basePadding, basePadding, basePadding, dp(16));
        root.setBackgroundColor(0xFF111820);
        setSystemBarPadding(root, basePadding);
        scroll.addView(root);

        LinearLayout appHeader = new LinearLayout(this);
        appHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("KLEPTO", 12, 0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.setMargins(0, 0, dp(5), 0);
        appHeader.addView(title, titleParams);
        midiStatus = text("Looking for FM-1 MIDI…", 12, 0xFFB7C7D6);
        midiStatus.setTextSize(10);
        midiStatus.setSingleLine(true);
        midiStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        appHeader.addView(midiStatus, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button openSettings = button("SETTINGS");
        openSettings.setTextSize(9);
        openSettings.setOnClickListener(view -> showSettings(true));
        appHeader.addView(openSettings, new LinearLayout.LayoutParams(dp(72), dp(40)));
        root.addView(appHeader);

        ScrollView settingsScroll = new ScrollView(this);
        LinearLayout settingsRoot = new LinearLayout(this);
        settingsRoot.setOrientation(LinearLayout.VERTICAL);
        settingsRoot.setPadding(dp(16), dp(16), dp(16), dp(16));
        settingsRoot.setBackgroundColor(0xFF111820);
        setSystemBarPadding(settingsRoot, dp(16));
        settingsScroll.addView(settingsRoot);
        Button closeSettings = button("BACK TO DECKS");
        closeSettings.setOnClickListener(view -> showSettings(false));
        settingsRoot.addView(closeSettings);
        settingsRoot.addView(text("MIDI CONNECTION SETTINGS", 18, 0xFFFFFFFF),
                margin(0, 10, 0, 4));
        TextView settingsMidiStatus = text(midiStatus.getText().toString(), 12, 0xFFB7C7D6);
        settingsRoot.addView(settingsMidiStatus);
        midiStatus.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                settingsMidiStatus.setText(value);
            }

            @Override
            public void afterTextChanged(Editable value) {}
        });
        Button reconnectMidi = button("RECONNECT MIDI");
        reconnectMidi.setOnClickListener(view -> {
            cancelBluetoothHandoff(null);
            closeMidi();
            connectMidi();
        });
        settingsRoot.addView(reconnectMidi, margin(0, 2, 0, 4));
        Button midiSettings = button("MIDI CONNECTION: AUTO / USB / BLUETOOTH");
        midiSettings.setOnClickListener(view -> showMidiConnectionMenu());
        settingsRoot.addView(midiSettings, margin(0, 2, 0, 4));
        settingsRoot.addView(text("WINDOWS TRACK TRANSFER", 18, 0xFFFFFFFF),
                margin(0, 10, 0, 4));
        transferStatus = text("Wi-Fi receiving is off.", 12, 0xFFB7C7D6);
        settingsRoot.addView(transferStatus);
        Button receiveTracks = button("RECEIVE PREPARED TRACKS");
        receiveTracks.setOnClickListener(view -> startWifiTransfer());
        settingsRoot.addView(receiveTracks, margin(0, 2, 0, 4));

        LinearLayout deckRow = new LinearLayout(this);
        deckRow.setOrientation(LinearLayout.HORIZONTAL);
        deckRow.setMotionEventSplittingEnabled(true);
        for (int i = 0; i < decks.length; i++) {
            LinearLayout.LayoutParams deckParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            deckParams.setMargins(dp(2), dp(2), dp(2), dp(2));
            deckRow.addView(createDeckPanel(decks[i]), deckParams);
            if (i == 0) {
                LinearLayout.LayoutParams mixerParams = new LinearLayout.LayoutParams(
                        0, dp(275), 0.9f);
                mixerParams.setMargins(dp(1), dp(2), dp(1), dp(2));
                deckRow.addView(createWaveformPanel(), mixerParams);
            }
        }
        root.addView(deckRow);
        Button showMixer = button("MIXER / HEADPHONE VOLUME");
        showMixer.setTextSize(10);
        View mixer = createMixerPanel();
        mixer.setVisibility(View.GONE);
        showMixer.setOnClickListener(view ->
                mixer.setVisibility(mixer.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

        settingsRoot.addView(text("AUDIO ROUTING SETTINGS", 18, 0xFFFFFFFF),
                margin(0, 10, 0, 4));
        LinearLayout audioSettings = new LinearLayout(this);
        audioSettings.setOrientation(LinearLayout.VERTICAL);
        audioSettings.setPadding(dp(8), dp(4), dp(8), dp(8));
        audioSettings.setBackgroundColor(0xFF1B2732);
        phoneSplitterToggle = new CheckBox(this);
        phoneSplitterToggle.setText("PHONE DJ SPLITTER: LEFT MASTER / RIGHT CUE (MONO)");
        phoneSplitterToggle.setTextColor(0xFFFFFFFF);
        phoneSplitterToggle.setOnCheckedChangeListener((button, checked) -> {
            if (!updatingPhoneSplitterToggle)
                changePhoneSplitterMode(checked);
        });
        audioSettings.addView(phoneSplitterToggle, margin(0, 4, 0, 2));
        audioSettings.addView(text("Requires a stereo-to-dual-mono DJ splitter in the phone jack; "
                + "a normal Y splitter will not separate the channels.", 12, 0xFFB7C7D6));
        audioSettings.addView(text("MASTER OUTPUT", 16, 0xFFFFFFFF), margin(0, 4, 0, 4));
        masterOutputSpinner = new Spinner(this);
        audioSettings.addView(masterOutputSpinner);
        masterOutputLabel = text("Choose any Android, Bluetooth, or USB audio output.", 12, 0xFFB7C7D6);
        audioSettings.addView(masterOutputLabel, margin(0, 2, 0, 2));
        fm1OutputStatus = text("FM-1 jack state: waiting for controller.", 12, 0xFF92A4B5);
        audioSettings.addView(fm1OutputStatus, margin(0, 2, 0, 2));
        fm1MasterButton = button("USE FM-1 MASTER · AUTO SPEAKER / STEREO JACK");
        fm1MasterButton.setOnClickListener(view -> selectFm1MasterOutput());
        audioSettings.addView(fm1MasterButton, margin(0, 2, 0, 2));
        audioSettings.addView(text("HEADPHONE CUE OUTPUT", 16, 0xFFFFFFFF), margin(0, 10, 0, 4));
        cueOutputSpinner = new Spinner(this);
        audioSettings.addView(cueOutputSpinner);
        splitRoutingToggle = new CheckBox(this);
        splitRoutingToggle.setText("ENABLE SPLIT MASTER / HEADPHONE MIX");
        splitRoutingToggle.setTextColor(0xFFFFFFFF);
        splitRoutingToggle.setChecked(true);
        splitRoutingToggle.setOnCheckedChangeListener((button, checked) -> {
            splitRoutingEnabled = checked;
            for (Deck deck : decks) {
                if (!checked) {
                    deck.cueMonitor = false;
                    releaseCuePlayer(deck);
                    if (deck.scratchPlayer != null)
                        deck.scratchPlayer.setCueEnabled(false, cueDevice);
                    sendState(deck);
                    renderDeck(deck);
                }
                applyCueRoute(deck);
            }
            updateRouteStatus();
        });
        audioSettings.addView(splitRoutingToggle, margin(0, 4, 0, 2));
        routeStatus = text("Choose a separate Android master and FM-1 headphone-cue output.", 13, 0xFFB7C7D6);
        audioSettings.addView(routeStatus);
        Button retryAudioButton = button("RETRY AUDIO OUTPUTS");
        retryAudioButton.setOnClickListener(view -> retryAudioOutputs());
        audioSettings.addView(retryAudioButton, margin(0, 6, 0, 0));
        outputTestButton = button("TEST SELECTED OUTPUTS");
        outputTestButton.setOnClickListener(view -> testSelectedAudioOutputs());
        audioSettings.addView(outputTestButton, margin(0, 6, 0, 0));
        outputTestStatus = text("Master: five short beeps · Headphone cue: one sustained 3-second tone.",
                12, 0xFF92A4B5);
        audioSettings.addView(outputTestStatus, margin(0, 2, 0, 0));
        settingsRoot.addView(audioSettings, margin(0, 0, 0, 0));
        settingsRoot.addView(showMixer, margin(0, 6, 0, 0));
        settingsRoot.addView(mixer);

        root.addView(text("LIBRARY BROWSER", 11, 0xFFFFFFFF), margin(0, 2, 0, 0));
        LinearLayout panes = new LinearLayout(this);
        panes.setOrientation(LinearLayout.HORIZONTAL);
        for (LibraryPane pane : libraryPanes) {
            LinearLayout.LayoutParams paneParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            paneParams.setMargins(dp(2), 0, dp(2), 0);
            panes.addView(createLibraryPane(pane), paneParams);
        }
        root.addView(panes, margin(0, 4, 0, 0));
        mainScreen = scroll;
        settingsScreen = settingsScroll;
        settingsScreen.setVisibility(View.GONE);
        FrameLayout screens = new FrameLayout(this);
        screens.addView(mainScreen);
        screens.addView(settingsScreen);
        setContentView(screens);
        for (LibraryPane pane : libraryPanes) {
            updateBrowserFilters(pane);
            renderLibrary(pane);
        }
    }

    private void showSettings(boolean show) {
        mainScreen.setVisibility(show ? View.GONE : View.VISIBLE);
        settingsScreen.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void startWifiTransfer() {
        stopWifiTransfer();
        android.net.ConnectivityManager manager =
                (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.Network network = manager == null ? null : manager.getActiveNetwork();
        android.net.NetworkCapabilities capabilities =
                network == null ? null : manager.getNetworkCapabilities(network);
        android.net.LinkProperties links = network == null ? null : manager.getLinkProperties(network);
        java.net.InetAddress address = null;
        if (capabilities != null && capabilities.hasTransport(
                android.net.NetworkCapabilities.TRANSPORT_WIFI) && links != null) {
            for (android.net.LinkAddress link : links.getLinkAddresses()) {
                if (link.getAddress() instanceof java.net.Inet4Address
                        && !link.getAddress().isLoopbackAddress()) {
                    address = link.getAddress();
                    break;
                }
            }
        }
        if (address == null) {
            transferStatus.setText("Connect the phone to Wi-Fi before receiving tracks.");
            return;
        }
        int generation = ++transferGeneration;
        java.net.InetAddress wifiAddress = address;
        transferStatus.setText("Starting secure Wi-Fi receiving…");
        transferWorker.execute(() -> {
            try {
                PhoneTransferServer server = new PhoneTransferServer(this, wifiAddress,
                        new PhoneTransferServer.Listener() {
                            @Override public void onTrack(String message) {
                                mainHandler.post(() -> {
                                    if (generation == transferGeneration)
                                        transferStatus.setText(message);
                                });
                            }
                            @Override public void onError(String message) {
                                mainHandler.post(() -> {
                                    if (generation == transferGeneration)
                                        transferStatus.setText(message);
                                });
                            }
                        });
                mainHandler.post(() -> {
                    if (generation != transferGeneration || isDestroyed()) {
                        try {
                            server.close();
                        } catch (IOException exception) {
                            Log.w("LoomTransfer", "Could not close unused transfer server", exception);
                        }
                        return;
                    }
                    transferServer = server;
                    server.start();
                    TextView pairing = text(server.pairingCode(wifiAddress), 12, 0xFFFFFFFF);
                    pairing.setTextIsSelectable(true);
                    pairing.setPadding(dp(16), dp(12), dp(16), dp(12));
                    transferStatus.setText("Receiving is active. Keep this screen open.");
                    transferDialog = new AlertDialog.Builder(this)
                            .setTitle("Secure Windows transfer")
                            .setMessage("Enter this private pairing code in the Windows app. "
                                    + "Keep this screen open while transferring; only share it with your PC.")
                            .setView(pairing)
                            .setNegativeButton("Stop receiving", (dialog, which) -> stopWifiTransfer())
                            .setOnCancelListener(dialog -> stopWifiTransfer())
                            .show();
                });
            } catch (Exception exception) {
                mainHandler.post(() -> {
                    if (generation == transferGeneration)
                        transferStatus.setText("Could not start Wi-Fi receiving: " + exception.getMessage());
                });
            }
        });
    }

    private void stopWifiTransfer() {
        transferGeneration++;
        boolean failed = false;
        if (transferDialog != null) {
            transferDialog.dismiss();
            transferDialog = null;
        }
        if (transferServer != null) {
            try {
                transferServer.close();
            } catch (IOException exception) {
                failed = true;
                Log.w("LoomTransfer", "Could not stop Wi-Fi receiving", exception);
                if (transferStatus != null)
                    transferStatus.setText("Could not stop Wi-Fi receiving: " + exception.getMessage());
            }
            transferServer = null;
        }
        if (!failed && transferStatus != null)
            transferStatus.setText("Wi-Fi receiving is off.");
    }

    private View createWaveformPanel() {
        LinearLayout waves = new LinearLayout(this);
        waves.setOrientation(LinearLayout.HORIZONTAL);
        int[] colors = {0xFFFF0000, 0xFF0000FF};
        for (Deck deck : decks) {
            LinearLayout lane = new LinearLayout(this);
            lane.setOrientation(LinearLayout.HORIZONTAL);
            deck.overviewView = new VerticalWaveformView(this, true, colors[deck.index]);
            deck.overviewView.setSeekListener(position ->
                    seekToTime(deck, waveformSeekPosition(deck, position)));
            deck.waveformView = new VerticalWaveformView(this, false, colors[deck.index]);
            if (deck.index == 0)
                lane.addView(deck.overviewView, new LinearLayout.LayoutParams(dp(16),
                        ViewGroup.LayoutParams.MATCH_PARENT));
            lane.addView(deck.waveformView, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1));
            if (deck.index == 1)
                lane.addView(deck.overviewView, new LinearLayout.LayoutParams(dp(16),
                        ViewGroup.LayoutParams.MATCH_PARENT));
            waves.addView(lane, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1));
            updateWaveformView(deck);
        }
        return waves;
    }

    private void setSystemBarPadding(View view, int basePadding) {
        view.setOnApplyWindowInsetsListener((target, insets) -> {
            int left = insets.getSystemWindowInsetLeft();
            int top = insets.getSystemWindowInsetTop();
            int right = insets.getSystemWindowInsetRight();
            int bottom = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets systemBars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars());
                left = systemBars.left;
                top = systemBars.top;
                right = systemBars.right;
                bottom = systemBars.bottom;
            }
            target.setPadding(basePadding + left, basePadding + top,
                    basePadding + right, dp(16) + bottom);
            return insets;
        });
    }

    @Override
    public void onBackPressed() {
        if (settingsScreen != null && settingsScreen.getVisibility() == View.VISIBLE) {
            showSettings(false);
            return;
        }
        super.onBackPressed();
    }

    private View createLibraryPane(LibraryPane pane) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(6), dp(6), dp(6), dp(8));
        panel.setBackgroundColor(0xFF1B2732);
        panel.addView(text(pane.deckIndex == 0 ? "PLAYLIST 1" : "PLAYLIST 2",
                13, 0xFFFFFFFF));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        LinearLayout firstActions = new LinearLayout(this);
        LinearLayout secondActions = new LinearLayout(this);
        Button add = button("ADD TRACKS");
        add.setOnClickListener(view -> openAudioPicker(pane));
        Button chooseFolder = button("LOAD FOLDER");
        chooseFolder.setTextSize(8);
        chooseFolder.setOnClickListener(view -> showFolderLibrary(pane));
        firstActions.addView(chooseFolder, new LinearLayout.LayoutParams(0, dp(42), 1));
        pane.analyzeAllButton = button("ANALYZE ALL");
        pane.analyzeAllButton.setTextSize(8);
        pane.analyzeAllButton.setOnClickListener(view -> {
            if (pane.analyzeAllRunning)
                stopAnalyzeAll(pane);
            else
                analyzeAllBpm(pane);
        });
        firstActions.addView(pane.analyzeAllButton, new LinearLayout.LayoutParams(0, dp(42), 1));

        Button clear = button("CLEAR FOLDER");
        clear.setTextSize(8);
        clear.setOnClickListener(view -> confirmClearLibrary(pane));
        secondActions.addView(clear, new LinearLayout.LayoutParams(0, dp(42), 1));
        Button analyzeTrack = button("ANALYZE TRACK");
        analyzeTrack.setTextSize(8);
        analyzeTrack.setOnClickListener(view -> {
            if (pane.tracks.isEmpty() || pane.selection < 0 || pane.selection >= pane.tracks.size()) {
                setPaneStatus(pane, "Select a track to analyze.");
                return;
            }
            preAnalyze(pane.tracks.get(pane.selection), pane);
        });
        secondActions.addView(analyzeTrack, new LinearLayout.LayoutParams(0, dp(42), 1));
        actions.addView(firstActions);
        actions.addView(secondActions);
        pane.savedPlaylistLabel = text(savedPlaylistDescription(pane), 12, 0xFF92A4B5);
        pane.savedPlaylistLabel.setMaxLines(1);

        LinearLayout advanced = new LinearLayout(this);
        advanced.setOrientation(LinearLayout.VERTICAL);
        advanced.setVisibility(View.GONE);
        advanced.addView(add);
        advanced.addView(pane.savedPlaylistLabel);

        pane.search = new EditText(this);
        pane.search.setSingleLine(true);
        pane.search.setTextColor(0xFFFFFFFF);
        pane.search.setHintTextColor(0xFF92A4B5);
        pane.search.setHint("Search playlist " + (pane.deckIndex + 1));
        pane.search.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus)
                activatePlaylistPane(pane);
        });
        pane.search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                renderLibrary(pane);
            }

            @Override
            public void afterTextChanged(Editable value) { }
        });
        advanced.addView(pane.search, margin(0, 6, 0, 0));

        LinearLayout filters = new LinearLayout(this);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        String[] filterNames = {"ALL TRACKS", "DECK A", "DECK B"};
        for (int i = 0; i < pane.browserFilters.length; i++) {
            final int filter = i;
            Button filterButton = button(filterNames[i]);
            filterButton.setOnClickListener(view -> {
                pane.browserFilter = filter;
                activatePlaylistPane(pane);
                updateBrowserFilters(pane);
                renderLibrary(pane);
            });
            pane.browserFilters[i] = filterButton;
            filters.addView(filterButton, new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        advanced.addView(filters, margin(0, 4, 0, 0));
        pane.status = text("", 9, 0xFFB7C7D6);
        pane.status.setMaxLines(2);
        pane.summary = text("", 9, 0xFF92A4B5);
        panel.addView(pane.summary);
        pane.rows = new LinearLayout(this);
        pane.rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView trackScroll = new ScrollView(this);
        trackScroll.setFillViewport(true);
        trackScroll.addView(pane.rows);
        panel.addView(trackScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(100)));
        panel.addView(actions, margin(0, 4, 0, 0));
        Button options = button("SEARCH / ADD");
        options.setTextSize(9);
        options.setOnClickListener(view ->
                advanced.setVisibility(advanced.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        panel.addView(options, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));
        panel.addView(advanced);
        panel.addView(pane.status);
        return panel;
    }

    private View createDeckPanel(Deck deck) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(2), dp(2), dp(2), dp(2));
        panel.setBackgroundColor(0xFF1B2732);

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(2), dp(2), dp(2), dp(2));
        android.graphics.drawable.GradientDrawable screenBackground =
                new android.graphics.drawable.GradientDrawable();
        screenBackground.setColor(0xFF05080C);
        screenBackground.setCornerRadius(dp(6));
        screenBackground.setStroke(dp(2), 0xFF3A4652);
        screen.setBackground(screenBackground);

        deck.heading = text(deck.name + " — no track loaded", 13, 0xFFFFFFFF);
        deck.heading.setSingleLine(true);
        deck.heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        screen.addView(deck.heading);

        deck.controls = text("BPM —", 12, 0xFFFF9A1F);
        deck.controls.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        deck.controls.setGravity(Gravity.CENTER);
        screen.addView(deck.controls, margin(0, 1, 0, 2));
        LinearLayout eqControls = new LinearLayout(this);
        deck.eqButtons = new Button[3];
        String[] eqNames = {"LOW", "MID", "HIGH"};
        for (int i = 0; i < deck.eqButtons.length; i++) {
            final int band = deck.eqButtonBands[i];
            Button eq = button(eqNames[i]);
            eq.setTextSize(8);
            eq.setOnClickListener(view -> toggleEq(deck, band));
            deck.eqButtons[i] = eq;
            eqControls.addView(eq, new LinearLayout.LayoutParams(0, dp(30), 1));
        }
        screen.addView(eqControls, margin(0, 0, 0, 3));
        LinearLayout cuePads = new LinearLayout(this);
        deck.cueButtons = new Button[3];
        for (int i = 0; i < deck.cueButtons.length; i++) {
            final int cueIndex = i;
            Button cuePad = button("C" + (i + 1));
            cuePad.setTextSize(10);
            cuePad.setTextColor(0xFF101820);
            cuePad.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    VerticalWaveformView.CUE_COLORS[i]));
            cuePad.setOnClickListener(view -> activateHotCue(deck, cueIndex));
            cuePad.setOnLongClickListener(view -> {
                storeLocalHotCue(deck, cueIndex);
                return true;
            });
            deck.cueButtons[i] = cuePad;
            cuePads.addView(cuePad, new LinearLayout.LayoutParams(0, dp(34), 1));
        }
        screen.addView(cuePads);
        panel.addView(screen);
        deck.cueButton = button("HEADPHONES");
        deck.cueButton.setTextSize(9);
        deck.cueButton.setOnClickListener(view -> toggleCue(deck));
        panel.addView(deck.cueButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(32)));
        LinearLayout nudgeControls = new LinearLayout(this);
        for (int direction : new int[] {-1, 1}) {
            Button nudge = button(direction < 0 ? "NUDGE −" : "NUDGE +");
            nudge.setTextSize(9);
            nudge.setContentDescription(deck.name + (direction < 0 ? " nudge backward" : " nudge forward"));
            nudge.setOnTouchListener((view, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        setNudgeHeld(deck, direction, true, true);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        setNudgeHeld(deck, direction, false, true);
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        if (event.getActionMasked() == MotionEvent.ACTION_UP)
                            view.performClick();
                        return true;
                    default:
                        return true;
                }
            });
            nudgeControls.addView(nudge, new LinearLayout.LayoutParams(0, dp(40), 1));
        }
        panel.addView(nudgeControls);

        LinearLayout eqKnobs = new LinearLayout(this);
        String[] labels = {"LOW", "MID", "HIGH"};
        for (int band = 0; band < MIXER_EQ_NAMES.length; band++) {
            final int eqBand = band;
            RotaryControlView control = new RotaryControlView(this);
            control.setLabel(labels[band]);
            control.setRange(0, 100);
            control.setValue(mixerEqValues[deck.index][band]);
            control.setValueFormatter(value -> String.format(Locale.ROOT, "%+.0f",
                    (value - 50) * 0.24f));
            control.setOnValueChangeListener(value -> setMixerEq(deck.index, eqBand, value));
            eqKnobs.addView(control, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        panel.addView(eqKnobs);

        LinearLayout controls = new LinearLayout(this);
        deck.playButton = button("PLAY");
        deck.playButton.setOnClickListener(view -> togglePlayback(deck));
        deck.playButton.setTextSize(10);
        controls.addView(deck.playButton, new LinearLayout.LayoutParams(0, dp(36), 1));
        deck.syncButton = button("SYNC");
        deck.syncButton.setOnClickListener(view -> syncTempo(deck));
        deck.syncButton.setTextSize(10);
        controls.addView(deck.syncButton, new LinearLayout.LayoutParams(0, dp(36), 1));
        deck.keyLockButton = button(keyLock ? "KEY LOCK ON" : "KEY LOCK OFF");
        deck.keyLockButton.setTextSize(10);
        deck.keyLockButton.setOnClickListener(view -> toggleKeyLock());
        panel.addView(controls, margin(0, 3, 0, 0));
        Button moreButton = button("MORE");
        moreButton.setTextSize(9);
        panel.addView(moreButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));
        LinearLayout more = new LinearLayout(this);
        more.setOrientation(LinearLayout.VERTICAL);
        more.setVisibility(View.GONE);
        moreButton.setOnClickListener(view ->
                more.setVisibility(more.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        more.addView(deck.keyLockButton);
        LinearLayout extraCues = new LinearLayout(this);
        for (int i = 3; i < deck.hotCues.length; i++) {
            final int cueIndex = i;
            Button cue = button("C" + (i + 1));
            cue.setTextSize(9);
            cue.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    VerticalWaveformView.CUE_COLORS[i]));
            cue.setOnClickListener(view -> activateHotCue(deck, cueIndex));
            cue.setOnLongClickListener(view -> {
                storeLocalHotCue(deck, cueIndex);
                return true;
            });
            extraCues.addView(cue, new LinearLayout.LayoutParams(0, dp(38), 1));
        }
        more.addView(extraCues);

        deck.tempoLabel = text("TEMPO", 10, 0xFFB7C7D6);
        more.addView(deck.tempoLabel, margin(0, 3, 0, 0));
        deck.tempoSlider = new SeekBar(this);
        deck.tempoSlider.setMax(127);
        deck.tempoSlider.setProgress(deck.tempo);
        deck.tempoSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser)
                    updateDeckControl(deck.index, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        more.addView(deck.tempoSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        deck.gainLabel = text("TRACK GAIN", 10, 0xFFB7C7D6);
        more.addView(deck.gainLabel, margin(0, 1, 0, 0));
        deck.gainSlider = new SeekBar(this);
        deck.gainSlider.setMax(200);
        deck.gainSlider.setProgress(deck.gain);
        deck.gainSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser)
                    updateTrackGain(deck, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        more.addView(deck.gainSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        LinearLayout bpmCorrections = new LinearLayout(this);
        deck.halfBpmButton = button("HALF BPM");
        deck.halfBpmButton.setOnClickListener(view -> setBpmCorrection(deck, 0.5));
        deck.doubleBpmButton = button("DOUBLE BPM");
        deck.doubleBpmButton.setOnClickListener(view -> setBpmCorrection(deck, 2.0));
        bpmCorrections.addView(deck.halfBpmButton, new LinearLayout.LayoutParams(0, dp(38), 1));
        bpmCorrections.addView(deck.doubleBpmButton, new LinearLayout.LayoutParams(0, dp(38), 1));
        more.addView(bpmCorrections, margin(0, 2, 0, 0));

        deck.info = text("Cues: —  —  —  —", 10, 0xFFB7C7D6);
        more.addView(deck.info, margin(0, 3, 0, 0));
        deck.route = text("Master: Android output · FM-1 headphone cue: off", 12, 0xFF92A4B5);
        deck.route.setTextSize(9);
        more.addView(deck.route, margin(0, 2, 0, 0));
        panel.addView(more);
        renderDeck(deck);
        return panel;
    }

    private View createMixerPanel() {
        LinearLayout mixer = new LinearLayout(this);
        mixer.setOrientation(LinearLayout.VERTICAL);
        mixer.setGravity(Gravity.CENTER_HORIZONTAL);
        mixer.setPadding(dp(2), dp(2), dp(2), dp(2));
        mixer.setBackgroundColor(0xFF15171A);
        mixer.setMotionEventSplittingEnabled(true);

        headphoneVolumeControl = new RotaryControlView(this);
        headphoneVolumeControl.setLabel("HP VOL");
        headphoneVolumeControl.setRange(0, 100);
        headphoneVolumeControl.setValue(headphoneVolume);
        headphoneVolumeControl.setValueFormatter(value -> value + "%");
        headphoneVolumeControl.setOnValueChangeListener(this::setHeadphoneVolume);
        mixer.addView(headphoneVolumeControl, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        LinearLayout eqBanks = new LinearLayout(this);
        eqBanks.setMotionEventSplittingEnabled(true);
        for (int track = 0; track < decks.length; track++) {
            final int trackIndex = track;
            LinearLayout bank = new LinearLayout(this);
            bank.setOrientation(LinearLayout.VERTICAL);
            bank.setGravity(Gravity.CENTER_HORIZONTAL);
            bank.setMotionEventSplittingEnabled(true);
            LevelMeterView levelMeter = new LevelMeterView(this, track == 0 ? "Deck A" : "Deck B");
            deckMeters[track] = levelMeter;
            levelMeter.setLevel(decks[track].audioLevel);
            levelMeter.setMeterEnabled(Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                    || checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                            == PackageManager.PERMISSION_GRANTED);
            levelMeter.setOnClickListener(view -> requestLevelMeterPermission());
            bank.addView(levelMeter, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
            decks[track].faderLabel = text("CH " + (track == 0 ? "A" : "B"), 9, 0xFFB7C7D6);
            decks[track].faderLabel.setGravity(Gravity.CENTER);
            bank.addView(decks[track].faderLabel);
            VerticalFaderView channelFader = new VerticalFaderView(this);
            channelFader.setValue(decks[track].fader);
            channelFader.setListener(value -> updateDeckControl(trackIndex + 2, value));
            decks[track].faderSlider = channelFader;
            bank.addView(channelFader, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(170)));
            eqBanks.addView(bank, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        mixer.addView(eqBanks);
        return mixer;
    }

    private void openAudioPicker(LibraryPane pane) {
        preparePlaylistForEditing(pane);
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, pane.deckIndex == 0 ? REQUEST_AUDIO_A : REQUEST_AUDIO_B);
    }

    private void openPlaylistFolderPicker(LibraryPane pane) {
        preparePlaylistForEditing(pane);
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, pane.deckIndex == 0
                ? REQUEST_PLAYLIST_FOLDER_A : REQUEST_PLAYLIST_FOLDER_B);
    }

    private Set<String> savedFolderLibrary() {
        Set<String> stored = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getStringSet(FOLDER_LIBRARY_KEY, java.util.Collections.emptySet());
        return new HashSet<>(stored);
    }

    private boolean rememberFolder(Uri treeUri) {
        Set<String> folders = savedFolderLibrary();
        if (!folders.add(treeUri.toString()))
            return true;
        return getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putStringSet(FOLDER_LIBRARY_KEY, folders).commit();
    }

    private void showFolderLibrary(LibraryPane pane) {
        preparePlaylistForEditing(pane);
        ArrayList<Uri> folders = new ArrayList<>();
        for (String value : savedFolderLibrary())
            folders.add(Uri.parse(value));
        File root = new File(getFilesDir(), "track-library");
        if (root.isDirectory()) {
            try {
                File canonicalRoot = root.getCanonicalFile();
                ArrayDeque<File> pending = new ArrayDeque<>();
                Set<String> visited = new HashSet<>();
                pending.add(canonicalRoot);
                visited.add(canonicalRoot.getPath());
                while (!pending.isEmpty()) {
                    File[] children = pending.remove().listFiles(File::isDirectory);
                    if (children == null)
                        throw new IOException("Could not read an app library folder.");
                    for (File child : children) {
                        if (child.getName().startsWith("."))
                            continue;
                        File canonical = child.getCanonicalFile();
                        if (!canonical.getPath().startsWith(canonicalRoot.getPath() + File.separator)
                                || !visited.add(canonical.getPath()))
                            continue;
                        folders.add(Uri.fromFile(canonical));
                        pending.add(canonical);
                    }
                }
            } catch (IOException exception) {
                Log.w("LoomTransfer", "Could not read app library folders", exception);
                setPaneStatus(pane, "Some app folders could not be listed: " + exception.getMessage());
            }
        }
        folders.sort(Comparator.comparing(uri -> queryTreeName(uri).toLowerCase(Locale.ROOT)));
        String[] names = new String[folders.size() + 1];
        names[0] = "Choose a new folder…";
        for (int i = 0; i < folders.size(); i++)
            names[i + 1] = queryTreeName(folders.get(i));
        new AlertDialog.Builder(this)
                .setTitle("Load folder into playlist " + (pane.deckIndex + 1))
                .setItems(names, (dialog, selected) -> {
                    if (selected == 0) {
                        openPlaylistFolderPicker(pane);
                    } else {
                        Uri uri = folders.get(selected - 1);
                        if ("file".equals(uri.getScheme())) {
                            loadPlaylistFolder(pane, uri, 0);
                            return;
                        }
                        int flags = 0;
                        for (UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
                            if (uri.equals(permission.getUri())) {
                                if (permission.isReadPermission())
                                    flags |= Intent.FLAG_GRANT_READ_URI_PERMISSION;
                                if (permission.isWritePermission())
                                    flags |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                            }
                        }
                        if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0)
                            setPaneStatus(pane, "Folder access expired. Choose the folder again.");
                        else
                            loadPlaylistFolder(pane, uri, flags);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean belongsToSavedFolder(Uri trackUri) {
        if ("file".equals(trackUri.getScheme())) {
            try {
                File root = new File(getFilesDir(), "track-library").getCanonicalFile();
                File file = new File(trackUri.getPath()).getCanonicalFile();
                return file.getPath().startsWith(root.getPath() + File.separator);
            } catch (IOException | NullPointerException exception) {
                return false;
            }
        }
        if (!"content".equals(trackUri.getScheme()))
            return false;
        try {
            String treeId = DocumentsContract.getTreeDocumentId(trackUri);
            for (String folder : savedFolderLibrary()) {
                Uri tree = Uri.parse(folder);
                if (java.util.Objects.equals(tree.getAuthority(), trackUri.getAuthority())
                        && treeId.equals(DocumentsContract.getTreeDocumentId(tree)))
                    return true;
            }
        } catch (IllegalArgumentException | UnsupportedOperationException exception) {
            return false;
        }
        return false;
    }

    private LibraryPane requestPane(int requestCode) {
        return requestCode == REQUEST_AUDIO_A || requestCode == REQUEST_PLAYLIST_FOLDER_A
                ? libraryPanes[0]
                : requestCode == REQUEST_AUDIO_B || requestCode == REQUEST_PLAYLIST_FOLDER_B
                        ? libraryPanes[1] : null;
    }

    private boolean isFolderRequest(int requestCode) {
        return requestCode == REQUEST_PLAYLIST_FOLDER_A || requestCode == REQUEST_PLAYLIST_FOLDER_B;
    }

    private void preparePlaylistForEditing(LibraryPane pane) {
        boolean menuWasOpen = playlistMenuOpen;
        boolean paneChanged = activePlaylistPane != pane.deckIndex;
        closePlaylistMenu();
        activatePlaylistPane(pane);
        if (menuWasOpen && !paneChanged)
            sendPlaylistState();
    }

    private void importPlaylistFolder(LibraryPane pane, Uri treeUri, int resultFlags) {
        int accessFlags = resultFlags
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if ((accessFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
            setPaneStatus(pane, "The selected folder did not grant read access.");
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(treeUri, accessFlags);
        } catch (SecurityException exception) {
            if ((accessFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) {
                setPaneStatus(pane, "Folder access could not be saved: " + exception.getMessage());
                return;
            }
            try {
                getContentResolver().takePersistableUriPermission(treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException readException) {
                setPaneStatus(pane, "Folder access could not be saved: " + readException.getMessage());
                return;
            }
            accessFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        }

        if (!rememberFolder(treeUri)) {
            setPaneStatus(pane, "Could not save this folder in the folder library.");
            return;
        }
        loadPlaylistFolder(pane, treeUri, accessFlags);
    }

    private void loadPlaylistFolder(LibraryPane pane, Uri treeUri, int accessFlags) {
        pane.savedFolderUri = treeUri;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(folderTreeKey(pane), treeUri.toString())
                .putInt(folderAccessKey(pane), accessFlags)
                .putInt("active-playlist-pane", pane.deckIndex)
                .apply();
        activePlaylistPane = pane.deckIndex;
        pane.savedPlaylistLabel.setText(savedPlaylistDescription(pane));
        int generation = ++pane.importGeneration;
        setPaneStatus(pane, "Importing audio files from " + queryTreeName(treeUri) + "…");
        playlistWorkers.execute(() -> {
            try {
                List<LibraryTrack> imported = "file".equals(treeUri.getScheme())
                        ? readManagedFolder(treeUri) : readPlaylistFolder(treeUri);
                mainHandler.post(() -> {
                    if (generation != pane.importGeneration)
                        return;
                    pane.tracks.clear();
                    pane.tracks.addAll(imported);
                    pane.tracks.sort(Comparator.comparing(track -> track.name.toLowerCase(Locale.ROOT)));
                    pane.selection = 0;
                    closePlaylistMenu();
                    pane.browserFilter = 0;
                    if (pane.search != null)
                        pane.search.setText("");
                    rebuildCombinedLibrary();
                    saveLibrary();
                    renderLibrary(pane);
                    sendPlaylistState();
                    setPaneStatus(pane, imported.isEmpty()
                            ? "No audio files were found in that folder."
                            : "Loaded " + imported.size() + (imported.size() == 1
                                    ? " track from the saved playlist folder."
                                    : " tracks from the saved playlist folder."));
                });
            } catch (IOException | SecurityException | IllegalArgumentException exception) {
                mainHandler.post(() -> {
                    if (generation == pane.importGeneration)
                        setPaneStatus(pane, "Could not import that folder: " + exception.getMessage());
                });
            }
        });
    }

    private List<LibraryTrack> readManagedFolder(Uri folderUri) throws IOException {
        File root = new File(getFilesDir(), "track-library").getCanonicalFile();
        File folder = new File(folderUri.getPath()).getCanonicalFile();
        if (!folder.getPath().startsWith(root.getPath() + File.separator) || !folder.isDirectory())
            throw new IOException("The app folder is unavailable.");
        File[] files = folder.listFiles();
        if (files == null)
            throw new IOException("The app folder could not be read.");
        ArrayList<LibraryTrack> tracks = new ArrayList<>();
        for (File file : files)
            if (file.isFile() && !file.getName().startsWith(".")
                    && isAudioFile(file.getName(), null))
                tracks.add(new LibraryTrack(Uri.fromFile(file), file.getName()));
        return tracks;
    }

    private List<LibraryTrack> readPlaylistFolder(Uri treeUri) throws IOException {
        ArrayList<LibraryTrack> tracks = new ArrayList<>();
        ArrayList<String> pendingFolders = new ArrayList<>();
        Set<String> visitedFolders = new HashSet<>();
        pendingFolders.add(DocumentsContract.getTreeDocumentId(treeUri));
        for (int next = 0; next < pendingFolders.size(); next++) {
            String folderId = pendingFolders.get(next);
            if (!visitedFolders.add(folderId))
                continue;
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId);
            String[] columns = {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            try (android.database.Cursor cursor = getContentResolver().query(
                    childrenUri, columns, null, null, null)) {
                if (cursor == null)
                    throw new IOException("The folder provider returned no file listing.");
                int idColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int nameColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int mimeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                if (idColumn < 0 || nameColumn < 0 || mimeColumn < 0)
                    throw new IOException("The folder provider returned an unsupported file listing.");
                while (cursor.moveToNext()) {
                    String documentId = cursor.getString(idColumn);
                    String name = cursor.getString(nameColumn);
                    String mimeType = cursor.getString(mimeColumn);
                    if (documentId == null || name == null)
                        continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType)) {
                        pendingFolders.add(documentId);
                    } else if (isAudioFile(name, mimeType)) {
                        Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId);
                        tracks.add(new LibraryTrack(documentUri, name));
                    }
                }
            }
        }
        return tracks;
    }

    private boolean isAudioFile(String name, String mimeType) {
        if (mimeType != null && mimeType.toLowerCase(Locale.ROOT).startsWith("audio/"))
            return true;
        String lowerName = name.toLowerCase(Locale.ROOT);
        return lowerName.endsWith(".mp3") || lowerName.endsWith(".wav")
                || lowerName.endsWith(".m4a") || lowerName.endsWith(".aac")
                || lowerName.endsWith(".ogg") || lowerName.endsWith(".opus")
                || lowerName.endsWith(".flac") || lowerName.endsWith(".wma")
                || lowerName.endsWith(".aiff") || lowerName.endsWith(".aif");
    }

    private String savedPlaylistDescription(LibraryPane pane) {
        if (pane.savedFolderUri == null)
            return "Choose a folder for playlist " + (pane.deckIndex + 1) + ".";
        return "Folder: " + queryTreeName(pane.savedFolderUri);
    }

    private String folderTreeKey(LibraryPane pane) {
        return pane.deckIndex == 0 ? "saved-playlist-tree-a" : "saved-playlist-tree-b";
    }

    private String folderAccessKey(LibraryPane pane) {
        return pane.deckIndex == 0 ? "saved-playlist-access-a" : "saved-playlist-access-b";
    }

    private String queryTreeName(Uri treeUri) {
        if ("file".equals(treeUri.getScheme())) {
            try {
                String root = new File(getFilesDir(), "track-library").getCanonicalPath() + File.separator;
                String path = new File(treeUri.getPath()).getCanonicalPath();
                return path.startsWith(root) ? path.substring(root.length()) : new File(path).getName();
            } catch (IOException exception) {
                Log.w("LoomTransfer", "Could not resolve app folder name", exception);
                return "unavailable app folder";
            }
        }
        try {
            Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri));
            try (android.database.Cursor cursor = getContentResolver().query(documentUri,
                    new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String name = cursor.getString(0);
                    if (name != null && !name.isEmpty())
                        return name;
                }
            }
        } catch (IllegalArgumentException | SecurityException exception) {
            return "selected folder";
        }
        return "selected folder";
    }

    private void renderLibrary(LibraryPane pane) {
        updateAnalyzeAllButton(pane);
        if (pane.rows == null)
            return;
        pane.rows.removeAllViews();
        pane.analysisButtons.clear();
        List<LibraryTrack> visibleTracks = new ArrayList<>();
        String query = pane.search == null ? ""
                : pane.search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (LibraryTrack track : pane.tracks) {
            boolean loadedOnA = track.uri.equals(decks[0].uri);
            boolean loadedOnB = track.uri.equals(decks[1].uri);
            if (pane.browserFilter == 1 && !loadedOnA)
                continue;
            if (pane.browserFilter == 2 && !loadedOnB)
                continue;
            if (!track.name.toLowerCase(Locale.ROOT).contains(query))
                continue;
            visibleTracks.add(track);
        }
        if (pane.summary != null)
            pane.summary.setText(visibleTracks.size() + " OF " + pane.tracks.size() + " TRACKS");
        if (pane.tracks.isEmpty()) {
            pane.rows.addView(text("Load a folder or add tracks.", 10, 0xFFB7C7D6));
            return;
        }
        if (visibleTracks.isEmpty()) {
            pane.rows.addView(text("No tracks match this search or deck filter.", 14, 0xFFB7C7D6),
                    margin(0, 8, 0, 8));
            return;
        }
        for (LibraryTrack track : visibleTracks) {
            int trackIndex = pane.tracks.indexOf(track);
            boolean selected = trackIndex == pane.selection;
            LinearLayout row = new LinearLayout(this);
            row.setTag(track);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(2), dp(2), dp(2), dp(2));
            row.setBackgroundColor(selected ? 0xFF29443F : 0xFF1B2732);
            row.setOnClickListener(view -> selectLibraryTrack(pane, track));
            row.setOnLongClickListener(view -> {
                confirmRemoveTrack(pane, track);
                return true;
            });
            LinearLayout heading = new LinearLayout(this);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(track.name, 10, 0xFFFFFFFF);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            heading.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            String loaded = track.uri.equals(decks[0].uri) ? "ON DECK A" :
                    track.uri.equals(decks[1].uri) ? "ON DECK B" : "READY";
            heading.addView(text(selected ? "●" : "", 9, 0xFF73D3C4));
            row.addView(heading);

            Button load = button(pane.deckIndex == 0 ? "LOAD A" : "LOAD B");
            load.setTextSize(9);
            load.setOnClickListener(view -> loadDeck(decks[pane.deckIndex], track, pane));
            row.addView(load, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));
            pane.rows.addView(row, margin(0, 2, 0, 2));
        }
    }

    private void selectLibraryTrack(LibraryPane pane, LibraryTrack track) {
        int index = pane.tracks.indexOf(track);
        activatePlaylistPane(pane);
        if (index < 0 || index == pane.selection)
            return;
        pane.selection = index;
        savePaneSelection(pane);
        renderLibrary(pane);
        sendPlaylistState();
    }

    private void savePaneSelection(LibraryPane pane) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(selectionKey(pane), pane.selection).apply();
    }

    private void updateLibrarySelectionRow(LibraryPane pane, int trackIndex) {
        if (pane.rows == null || trackIndex < 0 || trackIndex >= pane.tracks.size())
            return;
        LibraryTrack selectedTrack = pane.tracks.get(trackIndex);
        for (int i = 0; i < pane.rows.getChildCount(); i++) {
            View child = pane.rows.getChildAt(i);
            if (!(child instanceof LinearLayout) || child.getTag() != selectedTrack)
                continue;
            LinearLayout row = (LinearLayout) child;
            boolean selected = trackIndex == pane.selection;
            row.setBackgroundColor(selected ? 0xFF29443F : 0xFF1B2732);
            View headingView = row.getChildAt(0);
            if (headingView instanceof LinearLayout) {
                LinearLayout heading = (LinearLayout) headingView;
                if (heading.getChildCount() > 1 && heading.getChildAt(1) instanceof TextView) {
                    ((TextView) heading.getChildAt(1)).setText(selected ? "●" : "");
                }
            }
            return;
        }
    }

    private void confirmRemoveTrack(LibraryPane pane, LibraryTrack track) {
        new AlertDialog.Builder(this)
                .setTitle("Remove track from playlist?")
                .setMessage(track.name
                        + " will be removed from playlist " + (pane.deckIndex + 1)
                        + ". The original audio file will not be deleted.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("REMOVE", (dialog, which) -> removeLibraryTrack(pane, track))
                .show();
    }

    private void removeLibraryTrack(LibraryPane pane, LibraryTrack track) {
        int index = pane.tracks.indexOf(track);
        if (index < 0)
            return;
        pane.tracks.remove(index);
        if (index < pane.selection)
            pane.selection--;
        pane.selection = pane.tracks.isEmpty() ? 0
                : Math.max(0, Math.min(pane.selection, pane.tracks.size() - 1));
        rebuildCombinedLibrary();
        String cacheWarning = "";
        String permissionWarning = "";
        if (!containsTrack(track.uri)) {
            cancelTrackAnalysis(track);
            for (Deck deck : decks)
                if (track.uri.equals(deck.uri))
                    unloadDeck(deck);
            if (!isTrackLoaded(track.uri)) {
                if (!belongsToSavedFolder(track.uri))
                    cacheWarning = clearTrackMetadata(track.uri);
                permissionWarning = releaseTrackPermission(track.uri);
            }
        } else if (pane.deckIndex < decks.length && track.uri.equals(decks[pane.deckIndex].uri)) {
            unloadDeck(decks[pane.deckIndex]);
        }
        saveLibrary();
        renderLibrary(pane);
        sendPlaylistState();
        setPaneStatus(pane, track.name + " removed from playlist " + (pane.deckIndex + 1)
                + "; the audio file was left unchanged." + permissionWarning + cacheWarning);
    }

    private void cancelTrackAnalysis(LibraryTrack track) {
        String key = track.uri.toString();
        if (analysisInProgress.contains(key))
            cancelledAnalysisKeys.add(key);
        int[] removedBatchJobs = new int[libraryPanes.length];
        java.util.Iterator<BpmAnalysisJob> jobs = bpmAnalysisQueue.iterator();
        while (jobs.hasNext()) {
            BpmAnalysisJob job = jobs.next();
            if (!job.track.uri.equals(track.uri))
                continue;
            jobs.remove();
            analysisQueuedKeys.remove(key);
            if (job.batch)
                removedBatchJobs[job.paneIndex]++;
        }
        analysisQueuedKeys.remove(key);
        analysisFailedKeys.remove(key);
        for (LibraryPane pane : libraryPanes) {
            int removed = removedBatchJobs[pane.deckIndex];
            if (removed > 0 && pane.analyzeAllRunning) {
                pane.analyzeAllCompleted += removed;
                if (pane.analyzeAllCompleted >= pane.analyzeAllTotal)
                    finishAnalyzeAll(pane);
            }
        }
        for (LibraryPane pane : libraryPanes)
            updateAnalyzeAllButton(pane);
    }

    private void confirmClearLibrary(LibraryPane pane) {
        if (pane.tracks.isEmpty()) {
            setPaneStatus(pane, "This playlist is already empty.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Clear playlist " + (pane.deckIndex + 1) + "?")
                .setMessage("Remove all track entries from this playlist? Original audio files will not be deleted.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("CLEAR", (dialog, which) -> clearLibrary(pane))
                .show();
    }

    private void clearLibrary(LibraryPane pane) {
        int removedCount = pane.tracks.size();
        pane.importGeneration++;
        if (pane.analyzeAllRunning)
            stopAnalyzeAll(pane);
        List<LibraryTrack> removedTracks = new ArrayList<>(pane.tracks);
        pane.tracks.clear();
        pane.selection = 0;
        pane.browserFilter = 0;
        Set<Uri> trackUris = new HashSet<>();
        StringBuilder cacheWarnings = new StringBuilder();
        for (LibraryTrack track : removedTracks) {
            if (!containsTrack(track.uri)) {
                cancelTrackAnalysis(track);
                for (Deck deck : decks)
                    if (track.uri.equals(deck.uri))
                        unloadDeck(deck);
                if (!isTrackLoaded(track.uri)) {
                    if (!belongsToSavedFolder(track.uri))
                        cacheWarnings.append(clearTrackMetadata(track.uri));
                    trackUris.add(track.uri);
                }
            }
        }
        Uri savedTreeUri = pane.savedFolderUri;
        pane.savedFolderUri = null;
        for (LibraryPane other : libraryPanes)
            if (other != pane && savedTreeUri != null && savedTreeUri.equals(other.savedFolderUri))
                savedTreeUri = null;
        if (savedTreeUri != null && savedFolderLibrary().contains(savedTreeUri.toString()))
            savedTreeUri = null;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .remove(folderTreeKey(pane))
                .remove(folderAccessKey(pane))
                .putInt("active-playlist-pane", activePlaylistPane)
                .apply();
        String permissionWarning = releaseLibraryPermissions(trackUris, savedTreeUri);
        rebuildCombinedLibrary();
        closePlaylistMenu();
        if (pane.search != null)
            pane.search.setText("");
        if (pane.savedPlaylistLabel != null)
            pane.savedPlaylistLabel.setText(savedPlaylistDescription(pane));
        saveLibrary();
        renderLibrary(pane);
        sendPlaylistState();
        updateAnalyzeAllButton(pane);
        setPaneStatus(pane, "Cleared " + removedCount
                + (removedCount == 1 ? " track from" : " tracks from")
                + " playlist " + (pane.deckIndex + 1)
                + ". Original audio files were not deleted." + permissionWarning + cacheWarnings);
    }

    private boolean containsTrack(Uri uri) {
        for (LibraryPane pane : libraryPanes)
            for (LibraryTrack track : pane.tracks)
                if (uri.equals(track.uri))
                    return true;
        return false;
    }

    private boolean isTrackLoaded(Uri uri) {
        for (Deck deck : decks)
            if (uri.equals(deck.uri))
                return true;
        return false;
    }

    private void rebuildCombinedLibrary() {
        library.clear();
        Set<String> seen = new HashSet<>();
        for (LibraryPane pane : libraryPanes)
            for (LibraryTrack track : pane.tracks)
                if (seen.add(track.uri.toString()))
                    library.add(track);
    }

    private String releaseLibraryPermissions(Set<Uri> trackUris, Uri savedTreeUri) {
        StringBuilder failures = new StringBuilder();
        for (UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
            Uri grantedUri = permission.getUri();
            if (!trackUris.contains(grantedUri)
                    && (savedTreeUri == null || !savedTreeUri.equals(grantedUri)))
                continue;
            int flags = (permission.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                    | (permission.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
            if (flags == 0)
                continue;
            try {
                getContentResolver().releasePersistableUriPermission(grantedUri, flags);
            } catch (SecurityException exception) {
                failures.append(" Could not release access to ")
                        .append(grantedUri).append(": ").append(exception.getMessage());
            }
        }
        return failures.toString();
    }

    private String releaseTrackPermission(Uri trackUri) {
        for (UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
            if (!trackUri.equals(permission.getUri()))
                continue;
            int flags = (permission.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                    | (permission.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
            if (flags == 0)
                return "";
            try {
                getContentResolver().releasePersistableUriPermission(trackUri, flags);
                return "";
            } catch (SecurityException exception) {
                return " Android could not release file access: " + exception.getMessage();
            }
        }
        return "";
    }

    private String clearTrackMetadata(Uri uri) {
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        android.content.SharedPreferences.Editor editor = prefs.edit()
                .remove(BPM_CACHE_PREFIX + uri)
                .remove(BPM_CORRECTION_PREFIX + uri)
                .remove("track-gain:" + uri);
        editor.apply();
        String warning = "";
        try {
            WaveformCache.delete(waveformCacheDirectory(), uri.toString());
            WaveformCache.delete(getCacheDir(), uri.toString());
        } catch (IOException exception) {
            warning += " Cached waveform could not be removed: " + exception.getMessage();
        }
        try {
            BeatGridCache.delete(beatGridCacheDirectory(), uri.toString());
        } catch (IOException exception) {
            warning += " Cached beat grid could not be removed: " + exception.getMessage();
        }
        return warning;
    }

    private void unloadDeck(Deck deck) {
        deck.waveformGeneration++;
        deck.cueMetadataGeneration++;
        releaseDeck(deck);
        deck.uri = null;
        deck.trackName = null;
        deck.waveform = new int[UI_WAVE_BINS];
        deck.position = 0;
        deck.duration = 0;
        deck.detectedBpm = 0;
        deck.trackBpm = 0;
        deck.beatGrid = null;
        deck.bpmCorrection = 1;
        deck.playing = false;
        deck.playRequested = false;
        deck.cueMonitor = false;
        Arrays.fill(deck.hotCues, -1);
        sendState(deck);
        sendLevelState(deck);
        sendWaveform(deck);
        sendHotCueState(deck);
        sendBpmState(deck);
        renderDeck(deck);
    }

    private void moveLibrarySelection(long direction) {
        openPlaylistMenu();
        LibraryPane pane = libraryPanes[activePlaylistPane];
        if (!pane.tracks.isEmpty()) {
            int previousSelection = pane.selection;
            long delta = direction % pane.tracks.size();
            pane.selection = (int) ((pane.selection + delta + pane.tracks.size()) % pane.tracks.size());
            savePaneSelection(pane);
            updateLibrarySelectionRow(pane, previousSelection);
            updateLibrarySelectionRow(pane, pane.selection);
        }
        sendPlaylistState();
    }

    private void handleOctButton(int buttonDeckIndex) {
        PlaylistControl.Action action = PlaylistControl.onOctButton(
                playlistMenuOpen, activePlaylistPane, buttonDeckIndex);
        if (action.loadsTrack()) {
            loadSelectedTrack(action.deckIndex, libraryPanes[action.playlistIndex]);
            return;
        }
        activatePlaylistPane(libraryPanes[action.playlistIndex]);
    }

    private void activatePlaylistPane(LibraryPane pane) {
        if (activePlaylistPane == pane.deckIndex)
            return;
        activePlaylistPane = pane.deckIndex;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("active-playlist-pane", activePlaylistPane).apply();
        sendPlaylistState();
    }

    private void openPlaylistMenu() {
        playlistMenuOpen = true;
        mainHandler.removeCallbacks(hideIdlePlaylistMenu);
        mainHandler.postDelayed(hideIdlePlaylistMenu, PLAYLIST_MENU_IDLE_TIMEOUT_MS);
    }

    private void closePlaylistMenu() {
        playlistMenuOpen = false;
        mainHandler.removeCallbacks(hideIdlePlaylistMenu);
    }

    private void loadSelectedTrack(int deckIndex, LibraryPane pane) {
        if (pane.tracks.isEmpty()) {
            setPaneStatus(pane, "Add tracks to playlist " + (pane.deckIndex + 1)
                    + " before loading a deck.");
            openPlaylistMenu();
            sendPlaylistState();
            return;
        }
        pane.selection = Math.max(0, Math.min(pane.selection, pane.tracks.size() - 1));
        loadDeck(decks[deckIndex], pane.tracks.get(pane.selection), pane);
    }

    private void sendPlaylistState() {
        LibraryPane pane = libraryPanes[activePlaylistPane];
        int total = pane.tracks.size();
        int selected = total == 0 ? 0 : Math.max(0, Math.min(pane.selection, total - 1));
        int start = Math.max(0, Math.min(selected - PLAYLIST_ROWS / 2, total - PLAYLIST_ROWS));
        int count = Math.min(PLAYLIST_ROWS, total - start);
        byte[] message = new byte[13 + PLAYLIST_ROWS * (PLAYLIST_NAME_BYTES + 1) + 1];
        int offset = 0;
        message[offset++] = (byte) 0xF0;
        message[offset++] = 0x7D;
        message[offset++] = 0x46;
        message[offset++] = 0x4C;
        message[offset++] = 0x74;
        message[offset++] = (byte) ((playlistMenuOpen ? 1 : 0) | (activePlaylistPane << 1));
        write14(message, offset, selected);
        offset += 2;
        write14(message, offset, total);
        offset += 2;
        write14(message, offset, start);
        offset += 2;
        message[offset++] = (byte) count;
        for (int i = 0; i < count; i++) {
            byte[] name = pane.tracks.get(start + i).name.getBytes(StandardCharsets.US_ASCII);
            int length = Math.min(name.length, PLAYLIST_NAME_BYTES - 1);
            message[offset++] = (byte) length;
            System.arraycopy(name, 0, message, offset, length);
            offset += length;
        }
        message[offset++] = (byte) 0xF7;
        sendSysEx(Arrays.copyOf(message, offset));
    }

    private void write14(byte[] message, int offset, int value) {
        int bounded = Math.max(0, Math.min(0x3FFF, value));
        message[offset] = (byte) (bounded & 0x7F);
        message[offset + 1] = (byte) ((bounded >> 7) & 0x7F);
    }

    private boolean addLibraryTrack(LibraryPane pane, Uri uri) {
        for (LibraryTrack track : pane.tracks) {
            if (track.uri.equals(uri))
                return false;
        }
        pane.tracks.add(new LibraryTrack(uri, queryName(uri)));
        return true;
    }

    private void preAnalyze(LibraryTrack track, LibraryPane pane) {
        String key = track.uri.toString();
        if (analysisQueuedKeys.contains(key)) {
            setPaneStatus(pane, track.name + " is queued for waveform and BPM analysis.");
            return;
        }
        if (analysisInProgress.contains(key))
            return;
        analysisFailedKeys.remove(key);
        analysisQueuedKeys.add(key);
        bpmAnalysisQueue.addLast(new BpmAnalysisJob(track, false, pane.deckIndex));
        updateAnalysisButton(track.uri);
        setPaneStatus(pane, "Queued waveform and BPM analysis for " + track.name + ".");
        runNextBpmAnalysis();
    }

    private void analyzeAllBpm(LibraryPane pane) {
        if (anyAnalyzeAllRunning()) {
            setPaneStatus(pane, "Wait for the other playlist's analysis batch to finish or stop it first.");
            return;
        }

        int queued = 0;
        boolean alreadyQueued = false;
        for (LibraryTrack track : pane.tracks) {
            String key = track.uri.toString();
            if (cachedBpm(track.uri) > 0 && hasWaveformCache(track.uri)
                    && hasBeatGridCache(track.uri))
                continue;
            if (analysisInProgress.contains(key) || analysisQueuedKeys.contains(key)) {
                alreadyQueued = true;
                continue;
            }
            analysisQueuedKeys.add(key);
            bpmAnalysisQueue.addLast(new BpmAnalysisJob(track, true, pane.deckIndex));
            queued++;
        }
        if (queued == 0) {
            setPaneStatus(pane, pane.tracks.isEmpty()
                    ? "Add or import tracks into this playlist before analyzing."
                    : alreadyQueued
                            ? "Tracks without complete waveform/BPM analysis are already queued."
                            : "All available tracks have cached waveform and BPM analysis.");
            return;
        }

        pane.analyzeAllRunning = true;
        pane.analyzeAllTotal = queued;
        pane.analyzeAllCompleted = 0;
        pane.analyzeAllAnalyzed = 0;
        pane.analyzeAllFailed = 0;
        updateAllAnalysisButtons();
        setPaneStatus(pane, "Queued " + pane.analyzeAllTotal
                + " tracks for waveform and BPM analysis. Scans run one at a time.");
        runNextBpmAnalysis();
    }

    private void stopAnalyzeAll(LibraryPane pane) {
        if (!pane.analyzeAllRunning)
            return;
        pane.analyzeAllRunning = false;
        int removed = 0;
        java.util.Iterator<BpmAnalysisJob> jobs = bpmAnalysisQueue.iterator();
        while (jobs.hasNext()) {
            BpmAnalysisJob job = jobs.next();
            if (!job.batch || job.paneIndex != pane.deckIndex)
                continue;
            jobs.remove();
            String key = job.track.uri.toString();
            analysisQueuedKeys.remove(key);
            updateAnalysisButton(job.track.uri);
            removed++;
        }
        String activeKey = activeBatchAnalysisKey;
        if (activeKey != null && activeBatchAnalysisPane == pane.deckIndex)
            cancelledAnalysisKeys.add(activeKey);
        for (LibraryPane other : libraryPanes)
            updateAnalyzeAllButton(other);
        setPaneStatus(pane, "Stopped playlist analysis. " + removed
                + " queued scans were canceled; the active scan is stopping.");
        scheduleNextBpmAnalysis();
    }

    private boolean anyAnalyzeAllRunning() {
        for (LibraryPane pane : libraryPanes)
            if (pane.analyzeAllRunning)
                return true;
        return false;
    }

    private void runNextBpmAnalysis() {
        if (bpmAnalysisDelayPending || !analysisInProgress.isEmpty() || bpmAnalysisQueue.isEmpty())
            return;

        BpmAnalysisJob job = bpmAnalysisQueue.removeFirst();
        LibraryTrack track = job.track;
        String key = track.uri.toString();
        analysisQueuedKeys.remove(key);
        analysisFailedKeys.remove(key);
        if (!analysisInProgress.add(key)) {
            updateAnalysisButton(track.uri);
            if (job.batch) {
                LibraryPane pane = libraryPanes[job.paneIndex];
                pane.analyzeAllFailed++;
                pane.analyzeAllCompleted++;
                if (pane.analyzeAllCompleted >= pane.analyzeAllTotal)
                    finishAnalyzeAll(pane);
            }
            scheduleNextBpmAnalysis();
            return;
        }
        if (job.batch) {
            activeBatchAnalysisKey = key;
            activeBatchAnalysisPane = job.paneIndex;
        }
        updateAnalysisButton(track.uri);
        updateAnalyzeAllButton(libraryPanes[job.paneIndex]);
        workers.execute(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            BpmScanResult result = scanBpm(track);
            mainHandler.post(() -> {
                if (isDestroyed())
                    return;
                analysisInProgress.remove(key);
                if (job.batch && key.equals(activeBatchAnalysisKey)) {
                    activeBatchAnalysisKey = null;
                    activeBatchAnalysisPane = -1;
                }
                if (!containsTrack(track.uri)) {
                    cancelledAnalysisKeys.remove(key);
                    LibraryPane pane = libraryPanes[job.paneIndex];
                    if (job.batch && pane.analyzeAllRunning) {
                        pane.analyzeAllCompleted++;
                        if (pane.analyzeAllCompleted >= pane.analyzeAllTotal)
                            finishAnalyzeAll(pane);
                    }
                    updateAnalyzeAllButton(pane);
                    scheduleNextBpmAnalysis();
                    return;
                }
                cancelledAnalysisKeys.remove(key);
                LibraryPane pane = libraryPanes[job.paneIndex];
                boolean wasCanceledBatch = job.batch && !pane.analyzeAllRunning
                        && result.message.startsWith("Analysis was canceled");
                if (wasCanceledBatch) {
                    updateAnalysisButton(track.uri);
                    updateAnalyzeAllButton(pane);
                    scheduleNextBpmAnalysis();
                    return;
                }
                if (result.bpm > 0) {
                    analysisFailedKeys.remove(key);
                    updateDeckBpm(track.uri, result.bpm);
                    updateDeckBeatGrid(track.uri, result.beatGrid, result.dynamicBeatGrid);
                } else if (result.waveformSaved) {
                    analysisFailedKeys.remove(key);
                } else {
                    analysisFailedKeys.add(key);
                }
                if (job.batch) {
                    pane.analyzeAllCompleted++;
                    if (result.bpm > 0 || result.waveformSaved)
                        pane.analyzeAllAnalyzed++;
                    else
                        pane.analyzeAllFailed++;
                }
                updateAnalysisButton(track.uri);
                updateAnalyzeAllButton(pane);
                setPaneStatus(pane, job.batch
                        ? "Track analysis " + pane.analyzeAllCompleted + "/" + pane.analyzeAllTotal
                                + ": " + result.message
                        : result.message);
                if (job.batch && pane.analyzeAllCompleted >= pane.analyzeAllTotal)
                    finishAnalyzeAll(pane);
                scheduleNextBpmAnalysis();
            });
        });
    }

    private void scheduleNextBpmAnalysis() {
        if (bpmAnalysisDelayPending)
            return;
        bpmAnalysisDelayPending = true;
        mainHandler.postDelayed(() -> {
            bpmAnalysisDelayPending = false;
            runNextBpmAnalysis();
        }, BPM_BATCH_INTERVAL_MS);
    }

    private void finishAnalyzeAll(LibraryPane pane) {
        pane.analyzeAllRunning = false;
        for (LibraryPane other : libraryPanes)
            updateAnalyzeAllButton(other);
        setPaneStatus(pane, "Track analysis finished: " + pane.analyzeAllAnalyzed
                + " tracks analyzed, " + pane.analyzeAllFailed + " could not be analyzed or cached.");
    }

    private BpmScanResult scanBpm(LibraryTrack track) {
        String key = track.uri.toString();
        try {
            WaveformDecoder.Result result = WaveformDecoder.decode(this, track.uri,
                    ANALYSIS_BINS, false, true, 0, BPM_SCAN_MAX_US,
                    () -> Thread.currentThread().isInterrupted()
                            || cancelledAnalysisKeys.contains(key));
            if (result == null)
                return new BpmScanResult(0, null,
                        "Analysis was canceled for " + track.name + ".", false);
            if (cancelledAnalysisKeys.contains(key))
                return new BpmScanResult(0, null,
                        "Analysis was canceled for " + track.name + ".", false);
            if (result.waveform.length != ANALYSIS_BINS)
                return new BpmScanResult(0, null,
                        "Waveform analysis returned incomplete data for " + track.name + ".", false);
            writeWaveformCache(track.uri, result.waveform);
            if (cancelledAnalysisKeys.contains(key))
                return new BpmScanResult(0, null,
                        "Analysis was canceled after saving the waveform for "
                                + track.name + ".", true);
            if (result.bpm <= 0)
                return new BpmScanResult(0, null,
                        "Saved the waveform, but could not confidently detect a beat grid for "
                                + track.name + ".", true);
            try {
                writeBeatGridCache(track.uri, result.fixedBeatGrid);
                writeBeatGridCache(track.uri, result.dynamicBeatGrid);
            } catch (IOException exception) {
                return new BpmScanResult(0, null,
                        "Saved the waveform, but could not cache the beat grid for "
                                + track.name + ": " + exception.getMessage(), true);
            }
            boolean saved = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putFloat(BPM_CACHE_PREFIX + track.uri, (float) result.bpm)
                    .commit();
            if (!saved)
                return new BpmScanResult(0, null,
                        "Saved the waveform and beat grid, but BPM could not be cached for "
                                + track.name + ".", true);
            if (cancelledAnalysisKeys.contains(key)) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .remove(BPM_CACHE_PREFIX + track.uri)
                        .apply();
                try {
                    BeatGridCache.delete(beatGridCacheDirectory(), track.uri.toString());
                } catch (IOException exception) {
                    return new BpmScanResult(0, null,
                            "Analysis was canceled, but the cached beat grid could not be removed: "
                                    + exception.getMessage(), true);
                }
                return new BpmScanResult(0, null,
                        "Analysis was canceled after saving the waveform for "
                                + track.name + ".", true);
            }
            return new BpmScanResult(result.bpm, result.fixedBeatGrid, result.dynamicBeatGrid,
                    String.format(Locale.ROOT,
                            "Saved waveform, fixed and dynamic beat grids and %.1f BPM for %s.",
                            result.bpm, track.name), true);
        } catch (IOException | RuntimeException exception) {
            return new BpmScanResult(0, null, "Could not analyze or cache " + track.name + ": "
                    + exception.getMessage(), false);
        }
    }

    private boolean hasWaveformCache(Uri uri) {
        return WaveformCache.contains(waveformCacheDirectory(), uri.toString(), ANALYSIS_BINS)
                || WaveformCache.contains(getCacheDir(), uri.toString(), ANALYSIS_BINS);
    }

    private int[] readWaveformCache(Uri uri) {
        try {
            int[] cached = WaveformCache.read(
                    waveformCacheDirectory(), uri.toString(), ANALYSIS_BINS);
            if (cached != null)
                return cached;
        } catch (IOException exception) {
            setLibraryStatus("Cached waveform could not be read; it will be rebuilt: "
                    + exception.getMessage());
        }
        try {
            int[] legacy = WaveformCache.read(getCacheDir(), uri.toString(), ANALYSIS_BINS);
            if (legacy == null)
                return null;
            try {
                WaveformCache.write(waveformCacheDirectory(), uri.toString(), legacy);
            } catch (IOException exception) {
                setLibraryStatus("Legacy waveform loaded but could not be moved to durable storage: "
                        + exception.getMessage());
            }
            return legacy;
        } catch (IOException exception) {
            setLibraryStatus("Cached waveform could not be read; it will be rebuilt: "
                    + exception.getMessage());
            return null;
        }
    }

    private void writeWaveformCache(Uri uri, int[] waveform) throws IOException {
        WaveformCache.write(waveformCacheDirectory(), uri.toString(), waveform);
    }

    private boolean hasBeatGridCache(Uri uri) {
        return BeatGridCache.contains(beatGridCacheDirectory(), uri.toString(), BeatGrid.Mode.FIXED)
                && BeatGridCache.contains(beatGridCacheDirectory(), uri.toString(),
                        BeatGrid.Mode.DYNAMIC);
    }

    private BeatGrid readBeatGridCache(Uri uri, BeatGrid.Mode mode) {
        try {
            return BeatGridCache.read(beatGridCacheDirectory(), uri.toString(), mode);
        } catch (IOException exception) {
            setLibraryStatus("Cached " + mode.name().toLowerCase(Locale.ROOT)
                    + " beat grid could not be read; it will be rebuilt: "
                    + exception.getMessage());
            return null;
        }
    }

    private void writeBeatGridCache(Uri uri, BeatGrid beatGrid) throws IOException {
        BeatGridCache.write(beatGridCacheDirectory(), uri.toString(), beatGrid);
    }

    private File beatGridCacheDirectory() {
        return new File(getFilesDir(), "beatgrids");
    }

    private File waveformCacheDirectory() {
        return new File(getFilesDir(), "waveforms");
    }

    private void updateAnalyzeAllButton(LibraryPane pane) {
        if (pane.analyzeAllButton == null)
            return;
        pane.analyzeAllButton.setText(pane.analyzeAllRunning
                ? "STOP " + pane.analyzeAllCompleted + "/" + pane.analyzeAllTotal
                : "ANALYZE ALL");
        pane.analyzeAllButton.setEnabled(pane.analyzeAllRunning
                || (!anyAnalyzeAllRunning() && !pane.tracks.isEmpty()));
    }

    private String analysisButtonText(Uri uri) {
        String key = uri.toString();
        if (analysisInProgress.contains(key))
            return "ANALYZING TRACK…";
        if (analysisQueuedKeys.contains(key))
            return "QUEUED FOR ANALYSIS…";
        double bpm = cachedBpm(uri);
        boolean hasWaveform = hasWaveformCache(uri);
        boolean hasBeatGrid = hasBeatGridCache(uri);
        if (bpm > 0 && hasWaveform && hasBeatGrid)
            return String.format(Locale.ROOT, "BPM %.1f · REANALYZE", bpm);
        if (bpm > 0 && hasWaveform)
            return String.format(Locale.ROOT, "BPM %.1f · BUILD GRID", bpm);
        if (bpm > 0)
            return String.format(Locale.ROOT, "BPM %.1f · CACHE WAVEFORM + GRID", bpm);
        if (hasWaveform)
            return "WAVEFORM READY · ANALYZE GRID";
        return analysisFailedKeys.contains(key) ? "RETRY ANALYSIS" : "ANALYZE BPM + WAVEFORM";
    }

    private void updateAnalysisButton(Uri uri) {
        String key = uri.toString();
        for (LibraryPane pane : libraryPanes) {
            Button button = pane.analysisButtons.get(key);
            if (button != null) {
                button.setText(analysisButtonText(uri));
                button.setEnabled(!analysisInProgress.contains(key) && !analysisQueuedKeys.contains(key));
            }
        }
    }

    private void updateAllAnalysisButtons() {
        for (LibraryTrack track : library)
            updateAnalysisButton(track.uri);
        for (LibraryPane pane : libraryPanes)
            updateAnalyzeAllButton(pane);
    }

    private void updateDeckBpm(Uri uri, double bpm) {
        for (Deck deck : decks) {
            if (uri.equals(deck.uri)) {
                deck.detectedBpm = bpm;
                deck.trackBpm = deck.detectedBpm * deck.bpmCorrection;
                deck.syncFineRate = 1;
                deck.tempoFineOffsetBpm = 0;
                applyTempo(deck);
                sendBpmState(deck);
                renderDeck(deck);
            }
        }
    }

    private void updateDeckBeatGrid(Uri uri, BeatGrid fixedBeatGrid, BeatGrid dynamicBeatGrid) {
        for (Deck deck : decks) {
            if (!uri.equals(deck.uri))
                continue;
            deck.beatGrid = selectPlaybackBeatGrid(fixedBeatGrid, dynamicBeatGrid);
            deck.warpRateUnsupported = false;
            applyTempo(deck);
        }
    }

    private BeatGrid selectPlaybackBeatGrid(BeatGrid fixedBeatGrid, BeatGrid dynamicBeatGrid) {
        if (dynamicBeatGrid != null && dynamicBeatGrid.hasDynamicWarpMarkers())
            return dynamicBeatGrid;
        return fixedBeatGrid == null ? dynamicBeatGrid : fixedBeatGrid;
    }

    private double cachedBpm(Uri uri) {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getFloat(BPM_CACHE_PREFIX + uri, 0f);
    }

    private double bpmCorrection(Uri uri) {
        float correction = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getFloat(BPM_CORRECTION_PREFIX + uri, 1f);
        return correction == 0.5f || correction == 2f ? correction : 1;
    }

    private void setBpmCorrection(Deck deck, double correction) {
        if (deck.detectedBpm <= 0) {
            setLibraryStatus("Analyze or load a track before correcting its BPM.");
            return;
        }
        deck.bpmCorrection = deck.bpmCorrection == correction ? 1 : correction;
        deck.trackBpm = deck.detectedBpm * deck.bpmCorrection;
        deck.syncFineRate = 1;
        deck.tempoFineOffsetBpm = 0;
        applyTempo(deck);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putFloat(BPM_CORRECTION_PREFIX + deck.uri, (float) deck.bpmCorrection)
                .apply();
        sendBpmState(deck);
        sendWaveform(deck);
        renderDeck(deck);
    }

    private void updateTrackGain(Deck deck, int value) {
        deck.gain = Math.max(0, Math.min(200, value));
        if (deck.uri != null)
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putInt("track-gain:" + deck.uri, deck.gain).apply();
        applyDeckVolume(deck);
        if (deck.cuePlayer != null && deck.cueReady) {
            float gain = cueVolume(deck);
            deck.cuePlayer.setVolume(gain, gain);
        }
        if (deck.scratchPlayer != null) {
            deck.scratchPlayer.setMasterGain(masterGain(deck));
            deck.scratchPlayer.setCueGain(cueGain(deck));
        }
        renderDeck(deck);
    }

    private int[] downsampleWaveform(int[] source, int targetBins) {
        int[] result = new int[targetBins];
        if (source.length == 0)
            return result;
        for (int i = 0; i < targetBins; i++) {
            int start = i * source.length / targetBins;
            int end = Math.max(start + 1, (i + 1) * source.length / targetBins);
            for (int j = start; j < Math.min(source.length, end); j++)
                result[i] = Math.max(result[i], source[j]);
        }
        return result;
    }

    private double waveformWindowLengthMs(Deck deck) {
        double bpm = deck.trackBpm > 0 ? effectiveBpm(deck) : 120.0;
        return WAVEFORM_BEATS_VISIBLE * 60_000.0 / Math.max(1.0, bpm);
    }

    private double waveformWindowStartMs(Deck deck) {
        return deck.position - waveformWindowLengthMs(deck) / 2.0;
    }

    private void adjustTempoByEncoderSteps(Deck deck, int steps) {
        deck.tempoSyncLocked = false;
        if (deck.trackBpm > 0) {
            double targetBpm = TempoSync.adjustBpmByEncoderSteps(
                    effectiveBpm(deck), deck.trackBpm, steps);
            double baseRate = TempoSync.rateForTempo(deck.tempo) * deck.syncFineRate;
            deck.tempoFineOffsetBpm = targetBpm - deck.trackBpm * baseRate;
        } else {
            deck.tempoFineOffsetBpm += steps * 0.1;
        }
        applyTempo(deck);
        sendBpmState(deck);
        renderDeck(deck);
    }

    private int waveformSeekPosition(Deck deck, int normalizedPosition) {
        double position = deck.duration * Math.max(0, Math.min(1000, normalizedPosition)) / 1000.0;
        return (int) Math.max(0, Math.min(deck.duration, Math.round(position)));
    }

    private void updateWaveformView(Deck deck) {
        if (deck.waveformView == null)
            return;
        deck.waveformView.setWaveform(deck.detailWaveform, deck.duration);
        deck.waveformView.setCuePositions(deck.hotCues);
        if (deck.overviewView != null) {
            deck.overviewView.setWaveform(deck.waveform, deck.duration);
            deck.overviewView.setCuePositions(deck.hotCues);
        }
        updateWaveformPlayback(deck);
    }

    private void updateWaveformPlayback(Deck deck) {
        if (deck.waveformView == null)
            return;
        deck.waveformView.setPlayback(deck.position, deck.playing && !deck.jogging,
                playbackRate(deck), waveformWindowLengthMs(deck));
        if (deck.overviewView != null)
            deck.overviewView.setPlayback(deck.position, deck.playing && !deck.jogging,
                    playbackRate(deck), waveformWindowLengthMs(deck));
    }

    private void updateBrowserFilters(LibraryPane pane) {
        for (int i = 0; i < pane.browserFilters.length; i++) {
            Button filter = pane.browserFilters[i];
            if (filter == null)
                continue;
            filter.setTextColor(i == pane.browserFilter ? 0xFF111820 : 0xFFFFFFFF);
            filter.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    i == pane.browserFilter ? 0xFF73D3C4 : 0xFF273541));
        }
    }

    private void loadDeck(Deck deck, LibraryTrack track, LibraryPane pane) {
        int selected = pane.tracks.indexOf(track);
        if (selected >= 0) {
            pane.selection = selected;
            savePaneSelection(pane);
        }
        activePlaylistPane = pane.deckIndex;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("active-playlist-pane", activePlaylistPane).apply();
        closePlaylistMenu();
        int waveformGeneration = ++deck.waveformGeneration;
        releaseDeck(deck);
        int[] cachedWaveform = readWaveformCache(track.uri);
        BeatGrid cachedFixedBeatGrid = readBeatGridCache(track.uri, BeatGrid.Mode.FIXED);
        BeatGrid cachedDynamicBeatGrid = readBeatGridCache(track.uri, BeatGrid.Mode.DYNAMIC);
        BeatGrid cachedBeatGrid = selectPlaybackBeatGrid(
                cachedFixedBeatGrid, cachedDynamicBeatGrid);
        deck.uri = track.uri;
        deck.trackName = track.name;
        deck.gain = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt("track-gain:" + track.uri, 100);
        deck.detailWaveform = cachedWaveform == null ? new int[ANALYSIS_BINS] : cachedWaveform;
        deck.waveform = cachedWaveform == null
                ? new int[UI_WAVE_BINS] : downsampleWaveform(cachedWaveform, UI_WAVE_BINS);
        deck.position = 0;
        deck.duration = 0;
        deck.beatGrid = cachedBeatGrid;
        deck.warpRateUnsupported = false;
        deck.detectedBpm = cachedFixedBeatGrid != null ? cachedFixedBeatGrid.bpm
                : cachedDynamicBeatGrid != null ? cachedDynamicBeatGrid.bpm : cachedBpm(track.uri);
        deck.bpmCorrection = bpmCorrection(track.uri);
        deck.syncFineRate = 1;
        deck.trackBpm = deck.detectedBpm * deck.bpmCorrection;
        deck.playing = false;
        deck.cueMonitor = false;
        Arrays.fill(deck.hotCues, -1);
        loadHotCues(deck);
        int cueGeneration = ++deck.cueMetadataGeneration;
        if (isMp3(track.name)) {
            cueWorkers.execute(() -> {
                try {
                    long[] embedded = SeratoCueTags.read(getContentResolver(), track.uri, track.name);
                    boolean hasEmbeddedCue = false;
                    for (long cue : embedded)
                        hasEmbeddedCue |= cue >= 0;
                    if (hasEmbeddedCue)
                        mainHandler.post(() -> {
                            if (cueGeneration != deck.cueMetadataGeneration
                                    || !track.uri.equals(deck.uri))
                                return;
                            android.content.SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                            android.content.SharedPreferences.Editor editor = prefs.edit();
                            String prefix = "cue:" + track.uri + ":";
                            for (int i = 0; i < deck.hotCues.length; i++) {
                                if (prefs.contains(prefix + i)) {
                                    deck.hotCues[i] = prefs.getLong(prefix + i, -1);
                                } else if (embedded[i] >= 0) {
                                    deck.hotCues[i] = embedded[i];
                                    editor.putLong(prefix + i, embedded[i]);
                                }
                            }
                            editor.apply();
                            sendHotCueState(deck);
                            renderDeck(deck);
                        });
                } catch (IOException exception) {
                    mainHandler.post(() -> {
                        if (cueGeneration == deck.cueMetadataGeneration
                                && track.uri.equals(deck.uri))
                            setLibraryStatus("Serato cues could not be read: " + exception.getMessage());
                    });
                }
            });
        }
        deck.playRequested = false;
        sendState(deck);
        sendWaveform(deck);
        sendHotCueState(deck);
        sendBpmState(deck);
        loadCachedPcm(deck);
        createPlayer(deck, false);
        renderDeck(deck);
        for (LibraryPane libraryPane : libraryPanes)
            renderLibrary(libraryPane);
        sendPlaylistState();
        // Own background-priority thread so analysis never delays the PCM decode a deck needs
        // to start playing, and never competes with the audio render threads.
        deckAnalysisWorkers.execute(() -> {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                boolean estimateBpm = cachedFixedBeatGrid == null || cachedDynamicBeatGrid == null;
                int waveformBinCount = cachedWaveform == null ? ANALYSIS_BINS : 0;
                if (waveformBinCount == 0 && !estimateBpm)
                    return;
                long maxDecodeDurationUs = waveformBinCount == 0 ? BPM_SCAN_MAX_US : 0;
                WaveformDecoder.CancellationCheck cancelled = () ->
                        waveformGeneration != deck.waveformGeneration
                                || Thread.currentThread().isInterrupted();
                int[] pcmFormat = awaitPcm(track.uri, waveformGeneration, deck);
                double nativeBpm = estimateBpm && pcmFormat != null
                        ? nativeBpmFor(track.uri, pcmFormat) : 0;
                WaveformDecoder.Result analysis = pcmFormat != null
                        ? WaveformDecoder.analyzePcm(pcmCacheFile(track.uri, ".pcm"), pcmFormat[0],
                                pcmFormat[1], waveformBinCount, estimateBpm,
                                estimateBpm ? BPM_SCAN_MAX_US : 0, nativeBpm, cancelled)
                        : WaveformDecoder.decode(this, track.uri,
                                waveformBinCount, false, estimateBpm, maxDecodeDurationUs,
                                estimateBpm ? BPM_SCAN_MAX_US : 0, BeatGrid.Mode.FIXED, 0,
                                cancelled);
                String waveformCacheWarning = null;
                String fixedBeatGridCacheWarning = null;
                String dynamicBeatGridCacheWarning = null;
                if (analysis != null && waveformBinCount > 0
                        && analysis.waveform.length == ANALYSIS_BINS) {
                    try {
                        writeWaveformCache(track.uri, analysis.waveform);
                    } catch (IOException exception) {
                        waveformCacheWarning = exception.getMessage();
                    }
                }
                if (analysis != null && analysis.fixedBeatGrid != null) {
                    try {
                        writeBeatGridCache(track.uri, analysis.fixedBeatGrid);
                    } catch (IOException exception) {
                        fixedBeatGridCacheWarning = exception.getMessage();
                    }
                }
                if (analysis != null && analysis.dynamicBeatGrid != null) {
                    try {
                        writeBeatGridCache(track.uri, analysis.dynamicBeatGrid);
                    } catch (IOException exception) {
                        dynamicBeatGridCacheWarning = exception.getMessage();
                    }
                }
                String cacheWarning = waveformCacheWarning;
                if (fixedBeatGridCacheWarning != null)
                    cacheWarning = (cacheWarning == null ? "" : cacheWarning + " ")
                            + "Fixed beat-grid cache: " + fixedBeatGridCacheWarning;
                if (dynamicBeatGridCacheWarning != null)
                    cacheWarning = (cacheWarning == null ? "" : cacheWarning + " ")
                            + "Dynamic beat-grid cache: " + dynamicBeatGridCacheWarning;
                final String analysisCacheWarning = cacheWarning;
                mainHandler.post(() -> {
                    if (analysis != null && waveformGeneration == deck.waveformGeneration
                            && track.uri.equals(deck.uri)) {
                        if (analysis.waveform.length == ANALYSIS_BINS) {
                            deck.detailWaveform = analysis.waveform;
                            deck.waveform = downsampleWaveform(analysis.waveform, UI_WAVE_BINS);
                        }
                        if (analysis.fixedBeatGrid != null || analysis.dynamicBeatGrid != null) {
                            deck.beatGrid = selectPlaybackBeatGrid(
                                    analysis.fixedBeatGrid, analysis.dynamicBeatGrid);
                            deck.warpRateUnsupported = false;
                            applyTempo(deck);
                        }
                        if (analysis.bpm > 0) {
                            deck.detectedBpm = analysis.bpm;
                            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                    .putFloat(BPM_CACHE_PREFIX + track.uri, (float) analysis.bpm)
                                    .apply();
                        }
                        deck.trackBpm = deck.detectedBpm * deck.bpmCorrection;
                        sendWaveform(deck);
                        sendBpmState(deck);
                        renderDeck(deck);
                        String status = deck.trackBpm > 0
                                ? String.format(Locale.ROOT, "%s tempo detected: %.1f BPM.",
                                        deck.name, effectiveBpm(deck))
                                : "Could not confidently detect BPM for " + deck.trackName + ".";
                        if (analysisCacheWarning != null)
                            status += " Analysis cache warning: " + analysisCacheWarning;
                        setLibraryStatus(status);
                    }
                });
            } catch (IOException | RuntimeException exception) {
                mainHandler.post(() -> {
                    if (waveformGeneration == deck.waveformGeneration) {
                        setLibraryStatus("Waveform unavailable: " + exception.getMessage());
                    }
                });
            }
        });
    }

    private void createPlayer(Deck deck, boolean cue) {
        if (cue && !deck.cueMonitor)
            return;
        if (deck.uri == null) {
            if (cue)
                setLibraryStatus("Load a track on " + deck.name + " before enabling headphone cue.");
            return;
        }
        if (deck.pcmFile == null) {
            if (!cue)
                setLibraryStatus("Decoding " + deck.trackName + " for the deck engine...");
            prepareScratchPcm(deck, () -> {
                if (cue ? deck.cuePlayer == null : deck.masterPlayer == null)
                    createPlayer(deck, cue);
            });
            return;
        }
        EnginePlayer player;
        try {
            player = EnginePlayer.open(cue ? cueOutput : masterOutput, deck.pcmFile,
                    deck.pcmSampleRate, deck.pcmChannels, mainHandler::post);
        } catch (IOException | RuntimeException exception) {
            setLibraryStatus("Could not open " + deck.trackName + ": " + exception.getMessage());
            if (cue)
                deck.cueMonitor = false;
            return;
        }
        player.setVolume(0f, 0f);
        player.setKeyLock(keyLock);
        if (cue) {
            deck.cuePlayer = player;
            deck.cueAppliedRate = 1f;
        } else {
            deck.masterPlayer = player;
            deck.masterAppliedRate = 1f;
        }
        player.setOnCompletionListener(() -> {
            if (!cue && deck.masterPlayer == player) {
                deck.position = deck.duration;
                deck.playing = false;
                deck.playRequested = false;
                if (deck.cueReady && deck.cuePlayer != null && deck.cuePlayer.isPlaying())
                    deck.cuePlayer.pause();
                sendState(deck);
                renderDeck(deck);
            }
        });
        if (cue) {
            deck.cueReady = true;
            applyCueRoute(deck);
            if (deck.playRequested && deck.cueMonitor) {
                deck.position = currentPlaybackPosition(deck);
                requestPlayerTransport(deck, true, true, deck.position, true);
            }
        } else {
            deck.masterReady = true;
            deck.duration = player.getDuration();
            verifyMasterRoute(deck);
            applyDeckVolume(deck);
            attachLevelVisualizer(deck, player);
            sendState(deck);
            sendHotCueState(deck);
            if (deck.playRequested)
                requestPlayerTransport(deck, false, true, deck.position, false);
            decodeWaveformPosition(deck);
        }
        updateEngineEq(deck);
        renderDeck(deck);
    }

    private void decodeWaveformPosition(Deck deck) {
        updateWaveformView(deck);
        sendWaveform(deck);
    }

    private void togglePlayback(Deck deck) {
        if (audioModeFault || (phoneSplitterMode && masterDevice == null)) {
            setLibraryStatus(audioModeFault
                    ? "Audio output failed. Use SETTINGS → RETRY AUDIO OUTPUTS before playing."
                    : "Reconnect the phone DJ splitter before playing.");
            return;
        }
        if (outputTestInProgress) {
            setLibraryStatus("Wait for the audio output test to finish before playing.");
            return;
        }
        if (deck.uri == null)
            return;
        if (deck.beatRepeatTask != null)
            stopBeatRepeat(deck);
        if (deck.jogging)
            finishJog(deck);
        if (deck.nudgeSeeking)
            finishNudge(deck);
        else
            cancelNudge(deck);
        boolean shouldPause = deck.playRequested || deck.playing;
        if (shouldPause) {
            if (deck.waveformView != null)
                deck.position = deck.waveformView.currentPositionMs();
            deck.playRequested = false;
            deck.playing = false;
            requestPlayerTransport(deck, false, false, deck.position, false);
            if (deck.cueMonitor)
                requestPlayerTransport(deck, true, false, deck.position, false);
        } else {
            boolean seekToStart = false;
            if (deck.duration > 0 && deck.position >= deck.duration) {
                deck.position = 0;
                seekToStart = true;
            }
            deck.playRequested = true;
            deck.playing = true;
            requestPlayerTransport(deck, false, true, deck.position, seekToStart);
            if (deck.cueMonitor)
                requestPlayerTransport(deck, true, true, deck.position, true);
        }
        sendState(deck);
        renderTransportState(deck);
    }

    private void requestPlayerTransport(Deck deck, boolean cue, boolean shouldPlay,
            int position, boolean seek) {
        int generation = deck.playerGeneration;
        int revision;
        EnginePlayer player;
        if (cue) {
            revision = ++deck.cueTransportRevision;
            player = deck.cuePlayer;
            if (!deck.cueReady || player == null)
                return;
        } else {
            revision = ++deck.masterTransportRevision;
            player = deck.masterPlayer;
            if (!deck.masterReady || player == null)
                return;
        }
        float speed = playbackRate(deck, position);
        transportWorkers[deck.index].execute(() -> {
            try {
                synchronized (deck.playerLock) {
                    if (!isTransportRequestCurrent(deck, cue, generation, revision))
                        return;
                    if (shouldPlay) {
                        if (cue || seek)
                            player.seekTo(position);
                        player.start();
                        applyPlaybackRate(deck, player, speed);
                        if (cue) {
                            float volume = cueVolume(deck);
                            player.setVolume(volume, volume);
                        }
                    } else if (cue) {
                        player.setVolume(0f, 0f);
                    } else {
                        player.pause();
                    }
                }
                if (shouldPlay) {
                    mainHandler.post(() -> {
                        if (!isTransportRequestCurrent(deck, cue, generation, revision)
                                || !deck.playing)
                            return;
                        if (cue && !deck.cueRouteReady)
                            verifyCueRoute(deck);
                        else if (!cue && !deck.masterRouteReady)
                            verifyMasterRoute(deck);
                    });
                }
            } catch (IllegalStateException | IllegalArgumentException exception) {
                mainHandler.post(() -> {
                    if (!isTransportRequestCurrent(deck, cue, generation, revision))
                        return;
                    if (cue) {
                        deck.cueMonitor = false;
                        if (deck.scratchPlayer != null)
                            deck.scratchPlayer.setCueEnabled(false, cueDevice);
                        setLibraryStatus("Could not update " + deck.name + " headphone cue: "
                                + exception.getMessage());
                    } else {
                        stopAfterPlaybackError(deck, "Could not update " + deck.name + " playback: "
                                + exception.getMessage());
                    }
                });
            }
        });
    }

    private boolean isTransportRequestCurrent(Deck deck, boolean cue, int generation, int revision) {
        return generation == deck.playerGeneration
                && revision == (cue ? deck.cueTransportRevision : deck.masterTransportRevision);
    }

    private void startNudge(Deck deck) {
        if (deck.uri == null || deck.duration <= 0)
            return;
        deck.nudgeSeeking = !deck.playing && !deck.playRequested && !deck.jogging;
        if (deck.nudgeSeeking) {
            scheduleNudge(deck);
        } else if (deck.playing && !deck.jogging) {
            if (deck.masterPlayer != null)
                deck.masterPlayer.startNudge(deck.nudgeDirection);
            if (deck.cueMonitor && deck.cuePlayer != null)
                deck.cuePlayer.startNudge(deck.nudgeDirection);
        }
    }

    private void scheduleNudge(Deck deck) {
        if (deck.nudgeTask != null)
            return;
        deck.nudgeTask = new Runnable() {
            @Override
            public void run() {
                boolean held = deck.jogBackwardHeld || deck.jogForwardHeld;
                if (!deck.nudgeSeeking || !held) {
                    deck.nudgeTask = null;
                    return;
                }
                if (deck.nudgeDirection != 0) {
                    deck.position = Math.max(0, Math.min(deck.duration,
                            deck.position + deck.nudgeDirection * PAUSED_NUDGE_STEP_MS));
                    updateWaveformPlayback(deck);
                    sendState(deck);
                }
                mainHandler.postDelayed(this, NUDGE_INTERVAL_MS);
            }
        };
        deck.nudgeTask.run();
    }

    private void finishNudge(Deck deck) {
        if (deck.nudgeSeeking) {
            cancelNudge(deck);
            seekToTime(deck, deck.position);
            return;
        }
        if (deck.masterPlayer != null)
            deck.masterPlayer.cancelNudge();
        if (deck.cuePlayer != null)
            deck.cuePlayer.cancelNudge();
        deck.nudgeDirection = 0;
    }

    private void cancelNudge(Deck deck) {
        if (deck.nudgeTask != null)
            mainHandler.removeCallbacks(deck.nudgeTask);
        deck.nudgeTask = null;
        if (deck.masterPlayer != null)
            deck.masterPlayer.cancelNudge();
        if (deck.cuePlayer != null)
            deck.cuePlayer.cancelNudge();
        deck.nudgeDirection = 0;
        deck.nudgeSeeking = false;
        deck.jogBackwardHeld = false;
        deck.jogForwardHeld = false;
        deck.touchBackwardHeld = false;
        deck.touchForwardHeld = false;
        deck.midiBackwardHeld = false;
        deck.midiForwardHeld = false;
    }

    private void finishJog(Deck deck) {
        if (!deck.jogging)
            return;
        deck.jogging = false;
        if (deck.jogTask != null)
            mainHandler.removeCallbacks(deck.jogTask);
        deck.jogTask = null;
        deck.jogDirection = 0;
        if (deck.vinylView != null)
            deck.vinylView.setJog(0, 1);
        if (deck.scratchPlayer != null) {
            deck.position = deck.scratchPlayer.getPositionMs();
            deck.scratchPlayer.close();
            deck.scratchPlayer = null;
        }
        seekToTime(deck, deck.position);
        deck.playing = deck.jogWasPlaying && deck.position < deck.duration;
        deck.playRequested = deck.playing;
        if (deck.playing) {
            try {
                if (deck.masterReady) {
                    deck.masterPlayer.start();
                    applyTempo(deck, deck.masterPlayer);
                    verifyMasterRoute(deck);
                }
                if (deck.cueReady && deck.cueMonitor) {
                    deck.cuePlayer.seekTo(deck.position);
                    deck.cuePlayer.start();
                    applyTempo(deck, deck.cuePlayer);
                    verifyCueRoute(deck);
                }
            } catch (IllegalStateException | IllegalArgumentException exception) {
                stopAfterPlaybackError(deck, "Could not resume " + deck.name + ": "
                        + exception.getMessage());
            }
        }
        sendState(deck);
        renderDeck(deck);
    }

    private boolean beginScratch(Deck deck) {
        if (audioModeFault) {
            setLibraryStatus("Audio output failed. Use SETTINGS → RETRY AUDIO OUTPUTS first.");
            return false;
        }
        if (phoneSplitterMode) {
            setLibraryStatus("Scratch and backspin are unavailable in phone splitter mode.");
            return false;
        }
        if (outputTestInProgress) {
            setLibraryStatus("Wait for the audio output test to finish before scratching.");
            return false;
        }
        if (deck.uri == null) {
            setLibraryStatus("Load a track on " + deck.name + " before scratching.");
            return false;
        }
        if (masterDevice == null) {
            setLibraryStatus("The Android phone speaker is unavailable; DVS master audio is muted.");
            return false;
        }
        if (deck.pcmFile == null || deck.pcmSampleRate <= 0 || deck.pcmFrameCount < 2) {
            prepareScratchPcm(deck);
            setLibraryStatus("Preparing track audio for smooth DVS control. Touch the platter again when ready.");
            return false;
        }
        deck.jogging = true;
        deck.jogWasPlaying = deck.playing;
        deck.playing = false;
        deck.playRequested = false;
        try {
            if (deck.masterReady && deck.masterPlayer.isPlaying())
                deck.masterPlayer.pause();
            if (deck.cueReady && deck.cuePlayer.isPlaying())
                deck.cuePlayer.pause();
            deck.scratchPlayer = new PcmScratchPlayer(deck.pcmFile, deck.pcmSampleRate,
                    deck.pcmChannels, deck.position * (long) deck.pcmSampleRate / 1000L,
                    0.025 * playbackRate(deck), masterDevice, cueDevice, deck.cueMonitor,
                        masterGain(deck),
                        new PcmScratchPlayer.Listener() {
                        @Override
                        public void onPosition(int positionMs) {
                            mainHandler.post(() -> {
                                if (deck.jogging && deck.scratchPlayer != null) {
                                    deck.position = Math.max(0, Math.min(deck.duration, positionMs));
                                    sendState(deck);
                                    renderDeck(deck);
                                }
                            });
                        }

                        @Override
                        public void onError(String message) {
                            mainHandler.post(() -> setLibraryStatus(message));
                        }
                    });
            deck.scratchPlayer.setCueGain(cueGain(deck));
        } catch (IOException | IllegalArgumentException | IllegalStateException exception) {
            deck.jogging = false;
            deck.playing = deck.jogWasPlaying;
            if (deck.playing) {
                try {
                    if (deck.masterReady) {
                        deck.masterPlayer.start();
                        applyTempo(deck, deck.masterPlayer);
                        verifyMasterRoute(deck);
                    }
                    if (deck.cueReady && deck.cueMonitor) {
                        deck.cuePlayer.start();
                        applyTempo(deck, deck.cuePlayer);
                        verifyCueRoute(deck);
                    }
                } catch (IllegalStateException | IllegalArgumentException resumeException) {
                    stopAfterPlaybackError(deck, "Could not resume " + deck.name + ": "
                            + resumeException.getMessage());
                }
            }
            setLibraryStatus("Could not start DVS audio: " + exception.getMessage());
            renderDeck(deck);
            return false;
        }
        sendState(deck);
        renderDeck(deck);
        return true;
    }

    private void prepareScratchPcm(Deck deck) {
        prepareScratchPcm(deck, null);
    }

    private void prepareScratchPcm(Deck deck, Runnable onReady) {
        if (onReady != null)
            deck.pcmWaiters.add(onReady);
        if (deck.uri == null || deck.pcmPreparationInProgress)
            return;
        Uri trackUri = deck.uri;
        int generation = deck.waveformGeneration;
        deck.pcmPreparationInProgress = true;
        workers.execute(() -> {
            WaveformDecoder.Result analysis = null;
            String failure = null;
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT);
                analysis = WaveformDecoder.decode(this, trackUri, 0, true, false, 0, 0,
                        () -> generation != deck.waveformGeneration
                                || Thread.currentThread().isInterrupted());
            } catch (IOException | RuntimeException exception) {
                failure = exception.getMessage();
            }
            WaveformDecoder.Result result = analysis;
            String error = failure;
            mainHandler.post(() -> {
                if (isDestroyed() || generation != deck.waveformGeneration
                        || !trackUri.equals(deck.uri)) {
                    if (result != null && result.pcmFile != null)
                        adoptPcm(trackUri, result);
                    return;
                }
                deliverPcm(deck, result, false);
                if (result == null || result.pcmFile == null) {
                    String detail = error == null ? "" : ": " + error;
                    setLibraryStatus("Could not prepare scratch audio for "
                            + deck.trackName + detail + ".");
                }
            });
        });
    }

    // Waits for the deck's decoded PCM, then lets SoundTouch pick the tempo (and its octave).
    private double nativeBpmFor(Uri uri, int[] format) {
        File pcm = pcmCacheFile(uri, ".pcm");
        long frames = pcm.length() / (format[1] * 2L);
        long start = Math.min(frames / 4, format[0] * 15L);
        return NativeDsp.bpm(pcm.getPath(), format[0], format[1], start, format[0] * 180L);
    }

    // Returns {sampleRate, channels} once the deck's PCM is cached, or null if it never appears.
    private int[] awaitPcm(Uri uri, int generation, Deck deck) {
        File meta = pcmCacheFile(uri, ".meta");
        for (int waited = 0; waited < 600 && !meta.isFile(); waited++) {
            if (generation != deck.waveformGeneration)
                return null;
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        try {
            String[] parts = new String(java.nio.file.Files.readAllBytes(meta.toPath()),
                    StandardCharsets.UTF_8).trim().split(" ");
            return new int[] { Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) };
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private File pcmCacheFile(Uri uri, String suffix) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(uri.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder("pcm-");
            for (int i = 0; i < 10; i++)
                name.append(String.format(Locale.ROOT, "%02x", hash[i]));
            File dir = new File(getCacheDir(), "pcm");
            dir.mkdirs();
            return new File(dir, name + suffix);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private boolean loadCachedPcm(Deck deck) {
        File pcm = pcmCacheFile(deck.uri, ".pcm");
        File meta = pcmCacheFile(deck.uri, ".meta");
        if (!pcm.isFile() || !meta.isFile() || pcm.length() > Integer.MAX_VALUE)
            return false;
        try {
            String[] parts = new String(java.nio.file.Files.readAllBytes(meta.toPath()),
                    StandardCharsets.UTF_8).trim().split(" ");
            int rate = Integer.parseInt(parts[0]);
            int channels = Integer.parseInt(parts[1]);
            if (rate <= 0 || channels < 1 || channels > 2 || pcm.length() < channels * 2L * rate)
                return false;
            deck.pcmFile = pcm;
            deck.pcmSampleRate = rate;
            deck.pcmChannels = channels;
            deck.pcmFrameCount = pcm.length() / (channels * 2L);
            pcm.setLastModified(System.currentTimeMillis());
            return true;
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    private File adoptPcm(Uri uri, WaveformDecoder.Result result) {
        File target = pcmCacheFile(uri, ".pcm");
        File meta = pcmCacheFile(uri, ".meta");
        meta.delete();
        target.delete();
        if (!result.pcmFile.renameTo(target)) {
            result.pcmFile.delete();
            return null;
        }
        try {
            java.nio.file.Files.write(meta.toPath(),
                    (result.sampleRate + " " + result.channels).getBytes(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            return target;
        }
        File[] cached = target.getParentFile().listFiles((dir, name) -> name.endsWith(".pcm"));
        if (cached != null && cached.length > PCM_CACHE_TRACKS) {
            Arrays.sort(cached, Comparator.comparingLong(File::lastModified));
            for (int i = 0; i < cached.length - PCM_CACHE_TRACKS; i++) {
                if (cached[i].equals(target) || isPcmInUse(cached[i]))
                    continue;
                cached[i].delete();
                new File(cached[i].getPath().replace(".pcm", ".meta")).delete();
            }
        }
        return target;
    }

    private boolean isPcmInUse(File file) {
        for (Deck deck : decks)
            if (file.equals(deck.pcmFile))
                return true;
        return false;
    }

    private void deliverPcm(Deck deck, WaveformDecoder.Result result, boolean quiet) {
        deck.pcmPreparationInProgress = false;
        File file = result != null && result.pcmFile != null
                && result.pcmFile.length() <= Integer.MAX_VALUE ? adoptPcm(deck.uri, result) : null;
        if (file == null) {
            if (result != null && result.pcmFile != null)
                result.pcmFile.delete();
            deck.pcmWaiters.clear();
            return;
        }
        deck.pcmFile = file;
        deck.pcmSampleRate = result.sampleRate;
        deck.pcmChannels = result.channels;
        deck.pcmFrameCount = result.frameCount;
        List<Runnable> waiters = new ArrayList<>(deck.pcmWaiters);
        deck.pcmWaiters.clear();
        if (waiters.isEmpty() && !quiet)
            setLibraryStatus("Scratch audio is ready for " + deck.trackName
                    + ". Touch the platter again to scratch.");
        for (Runnable waiter : waiters)
            waiter.run();
    }

    private void updateScratchRate(Deck deck) {
        if (deck.scratchPlayer == null)
            return;
        double direction = deck.jogDirection == 0 ? 1 : deck.jogDirection;
        double speed = deck.jogDirection == 0 ? 0.025 : deck.jogSpeed;
        deck.scratchPlayer.setRate(direction * speed * playbackRate(deck));
        if (deck.vinylView != null)
            deck.vinylView.setJog(direction < 0 ? -1 : 1, speed);
    }

    private void handleVinylTouch(Deck deck, double speed, boolean touching) {
        if (!touching) {
            finishJog(deck);
            return;
        }
        if (deck.uri == null || deck.duration <= 0)
            return;
        if (!deck.jogging && !beginScratch(deck))
            return;
        deck.jogTouchControlled = true;
        if (deck.jogTask != null)
            mainHandler.removeCallbacks(deck.jogTask);
        deck.jogTask = null;
        deck.jogDirection = speed < 0 ? -1 : 1;
        deck.jogSpeed = Math.max(0.025, Math.abs(speed));
        updateScratchRate(deck);
    }

    private void toggleCue(Deck deck) {
        if (audioModeFault) {
            setLibraryStatus("Audio output failed. Use SETTINGS → RETRY AUDIO OUTPUTS first.");
            return;
        }
        if (outputTestInProgress) {
            setLibraryStatus("Wait for the audio output test to finish before enabling cue.");
            return;
        }
        if (deck.uri == null) {
            setLibraryStatus("Load a track on " + deck.name + " before enabling headphone cue.");
            return;
        }
        if (masterDevice == null || (!phoneSplitterMode
                && (!splitRoutingEnabled || cueDevice == null
                        || cueDevice.getId() == masterDevice.getId()))) {
            routeStatus.setText("Enable split routing and choose separate master and headphone outputs.");
            return;
        }
        deck.cueMonitor = !deck.cueMonitor;
        if (deck.cueMonitor) {
            if (deck.cueReady && deck.cuePlayer != null) {
                try {
                    deck.position = currentPlaybackPosition(deck);
                    applyCueRoute(deck);
                    deck.cuePlayer.seekTo(deck.position);
                    if (deck.playing) {
                        deck.cuePlayer.start();
                        applyTempo(deck, deck.cuePlayer);
                        verifyCueRoute(deck);
                    }
                } catch (IllegalStateException | IllegalArgumentException exception) {
                    deck.cueMonitor = false;
                    deck.cuePlayer.setVolume(0f, 0f);
                    if (deck.scratchPlayer != null)
                        deck.scratchPlayer.setCueEnabled(false, cueDevice);
                    setLibraryStatus("Could not start " + deck.name + " headphone cue: "
                            + exception.getMessage());
                }
            } else if (deck.cuePlayer == null) {
                createPlayer(deck, true);
            }
        } else {
            if (deck.cueReady && deck.cuePlayer != null) {
                try {
                    deck.cuePlayer.setVolume(0f, 0f);
                    if (deck.cuePlayer.isPlaying())
                        deck.cuePlayer.pause();
                } catch (IllegalStateException exception) {
                    setLibraryStatus("Could not mute " + deck.name + " headphone cue: "
                            + exception.getMessage());
                }
            }
        }
        if (deck.scratchPlayer != null)
            deck.scratchPlayer.setCueEnabled(deck.cueMonitor && splitRoutingEnabled, cueDevice);
        sendState(deck);
        renderDeck(deck);
    }

    private int currentPlaybackPosition(Deck deck) {
        if (deck.masterReady && deck.masterPlayer != null) {
            try {
                if (deck.masterPlayer.isPlaying())
                    return deck.masterPlayer.getCurrentPosition();
            } catch (IllegalStateException exception) {
                setLibraryStatus("Could not read " + deck.name + " playback position: "
                        + exception.getMessage());
            }
        }
        return deck.position;
    }

    private void seekDeck(Deck deck, int position) {
        if (deck.duration <= 0)
            return;
        seekToTime(deck, (int) (deck.duration * position / 127L));
    }

    private void seekToTime(Deck deck, int position) {
        if (deck.duration <= 0)
            return;
        deck.position = Math.max(0, Math.min(deck.duration, position));
        if (deck.masterReady)
            deck.masterPlayer.seekTo(deck.position);
        if (deck.cueReady)
            deck.cuePlayer.seekTo(deck.position);
        sendState(deck);
        renderDeck(deck);
    }

    private void syncDeck(Deck deck) {
        if (!deck.masterReady || deck.masterPlayer == null)
            return;
        try {
            if (deck.playing) {
                if (deck.masterPlayer.isPlaying()) {
                    deck.position = deck.masterPlayer.getCurrentPosition();
                    if (SystemClock.elapsedRealtime() - deck.lastMasterRouteAttempt
                            >= ROUTE_RETRY_INTERVAL_MS)
                        verifyMasterRoute(deck);
                    if (deck.cueMonitor && deck.cueReady && deck.cuePlayer != null) {
                        if (SystemClock.elapsedRealtime() - deck.lastCueRouteAttempt
                                        >= ROUTE_RETRY_INTERVAL_MS)
                            verifyCueRoute(deck);
                    }
                }
                updateWaveformPlayback(deck);
            }
        } catch (IllegalStateException | IllegalArgumentException exception) {
            stopAfterPlaybackError(deck, "Audio sync failed for " + deck.name + ": "
                    + exception.getMessage());
        }
    }

    private void applyTempo(Deck deck, EnginePlayer player) {
        try {
            synchronized (deck.playerLock) {
                if (!player.isPlaying() && !deck.playRequested)
                    return;
                applyPlaybackRate(deck, player,
                        playbackRate(deck, player.getCurrentPosition()));
            }
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException exception) {
            setLibraryStatus("Could not apply tempo to " + deck.name + ": "
                    + exception.getMessage());
        }
    }

    private void applyWarpPlaybackRate(Deck deck) {
        EnginePlayer master = deck.masterPlayer;
        if (!deck.masterReady || master == null)
            return;
        try {
            synchronized (deck.playerLock) {
                if (!master.isPlaying())
                    return;
                float speed = playbackRate(deck, master.getCurrentPosition());
                applyPlaybackRate(deck, master, speed);
                EnginePlayer cue = deck.cuePlayer;
                if (!deck.warpRateUnsupported && deck.cueMonitor && deck.cueReady
                        && cue != null && cue.isPlaying())
                    applyPlaybackRate(deck, cue, speed);
            }
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException exception) {
            setLibraryStatus("Could not follow " + deck.name + " beat grid: "
                    + exception.getMessage());
        }
    }

    private void applyPlaybackRate(Deck deck, EnginePlayer player, float speed) {
        float appliedRate = player == deck.masterPlayer
                ? deck.masterAppliedRate : deck.cueAppliedRate;
        if (Math.abs(speed - appliedRate) < 0.0001f)
            return;
        try {
            player.setSpeed(speed);
            if (player == deck.masterPlayer)
                deck.masterAppliedRate = speed;
            else
                deck.cueAppliedRate = speed;
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException exception) {
            if (deck.beatGrid != null && deck.beatGrid.hasDynamicWarpMarkers())
                deck.warpRateUnsupported = true;
            mainHandler.post(() -> setLibraryStatus("Could not apply tempo to " + deck.name + ": "
                    + exception.getMessage()));
        }
    }

    private void toggleKeyLock() {
        keyLock = !keyLock;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("key-lock-v3", keyLock).apply();
        for (Deck deck : decks) {
            if (deck.masterPlayer != null)
                deck.masterPlayer.setKeyLock(keyLock);
            if (deck.cuePlayer != null)
                deck.cuePlayer.setKeyLock(keyLock);
            if (deck.keyLockButton != null)
                deck.keyLockButton.setText(keyLock ? "KEY LOCK ON" : "KEY LOCK OFF");
        }
    }

    private void applyTempo(Deck deck) {
        if (deck.masterReady)
            applyTempo(deck, deck.masterPlayer);
        if (deck.cueReady)
            applyTempo(deck, deck.cuePlayer);
    }

    private void toggleEq(Deck deck, int band) {
        deck.eqKills[band] = !deck.eqKills[band];
        animateEqKill(deck, band, deck.eqKills[band] ? 1f : 0f);
        updateEngineEq(deck);
        sendState(deck);
        renderDeck(deck);
    }

    private void setMixerEq(int track, int band, int value) {
        int bounded = Math.max(0, Math.min(100, value));
        if (mixerEqValues[track][band] == bounded)
            return;
        mixerEqValues[track][band] = bounded;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(mixerEqPreferenceKey(track, band), bounded)
                .apply();
        Deck deck = decks[track];
        updateEngineEq(deck);
    }

    private void setHeadphoneVolume(int value) {
        headphoneVolume = Math.max(0, Math.min(100, value));
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("headphone-volume", headphoneVolume)
                .apply();
        for (Deck deck : decks) {
            if (deck.cuePlayer != null && deck.cueReady) {
                float gain = cueVolume(deck);
                deck.cuePlayer.setVolume(gain, gain);
            }
            if (deck.scratchPlayer != null)
                deck.scratchPlayer.setCueGain(cueGain(deck));
        }
    }

    private void animateEqKill(Deck deck, int band, float target) {
        Runnable previous = deck.eqFadeTasks[band];
        if (previous != null)
            mainHandler.removeCallbacks(previous);
        float start = deck.eqKillAmounts[band];
        long startedAt = SystemClock.elapsedRealtime();
        Runnable fade = new Runnable() {
            @Override
            public void run() {
                float fraction = Math.min(1f, (SystemClock.elapsedRealtime() - startedAt)
                        / (float) EQ_FADE_DURATION_MS);
                float eased = fraction * fraction * (3f - 2f * fraction);
                deck.eqKillAmounts[band] = start + (target - start) * eased;
                updateEngineEq(deck);
                if (fraction < 1f) {
                    mainHandler.postDelayed(this, EQ_FADE_INTERVAL_MS);
                    return;
                }
                deck.eqKillAmounts[band] = target;
                deck.eqFadeTasks[band] = null;
                renderDeck(deck);
            }
        };
        deck.eqFadeTasks[band] = fade;
        fade.run();
    }

    private boolean hasEqKills(Deck deck) {
        for (int i = 0; i < deck.eqKills.length; i++)
            if (deck.eqKills[i] || deck.eqKillAmounts[i] > 0.0001f)
                return true;
        return false;
    }

    private boolean hasEqualizerWork(Deck deck) {
        return hasEqKills(deck) || hasMixerEq(deck) || fxFilter != 64 || fxResonance > 0;
    }

    private boolean hasMixerEq(Deck deck) {
        for (int value : mixerEqValues[deck.index])
            if (value != 50)
                return true;
        return false;
    }

    private void updateEngineEq(Deck deck) {
        double cutoffHz = fxFilter <= 64
                ? 20_000.0 * Math.pow(20.0 / 20_000.0, (64 - fxFilter) / 64.0)
                : 20.0 * Math.pow(20_000.0 / 20.0, (fxFilter - 64) / 63.0);
        double[] db = new double[3];
        for (int band = 0; band < 3; band++) {
            double mixerDb = (mixerEqValues[deck.index][band] - 50) * 0.24;
            float kill = deck.eqKillAmounts[band];
            db[band] = kill * -60.0 + (1f - kill) * mixerDb;
        }
        double filterHz = fxFilter == 64 ? 0 : cutoffHz;
        double q = 0.707 + fxResonance / 127.0 * 6.0;
        if (deck.masterPlayer != null)
            deck.masterPlayer.setEq(db[0], db[1], db[2], filterHz, fxFilter > 64, q);
        if (deck.cuePlayer != null)
            deck.cuePlayer.setEq(db[0], db[1], db[2], filterHz, fxFilter > 64, q);
    }

    private double tempoRate(Deck deck) {
        double rate = TempoSync.rateForTempo(deck.tempo) * deck.syncFineRate;
        if (deck.trackBpm > 0)
            rate += deck.tempoFineOffsetBpm / deck.trackBpm;
        return rate;
    }

    private float playbackRate(Deck deck) {
        return playbackRate(deck, deck.position);
    }

    private float playbackRate(Deck deck, int positionMs) {
        float brakeRate = fxBrake >= 127 ? 1f : Math.max(0.08f, fxBrake / 127f);
        double rate = tempoRate(deck);
        BeatGrid grid = deck.beatGrid;
        if (grid != null && grid.hasDynamicWarpMarkers()) {
            long sampleFrame = Math.round(Math.max(0, positionMs)
                    * (double) grid.sampleRate / 1000.0);
            rate *= grid.rateMultiplierAtFrame(sampleFrame);
        }
        return (float) rate * brakeRate;
    }

    private void applyDeckVolume(Deck deck) {
        if (deck.masterPlayer == null || !deck.masterReady)
            return;
        EnginePlayer player = deck.masterPlayer;
        float volume = deck.masterRouteReady ? masterGain(deck) : 0f;
        int generation = deck.playerGeneration;
        boolean scheduleDrain = false;
        synchronized (deck.gainLock) {
            deck.pendingMasterVolumePlayer = player;
            deck.pendingMasterVolume = volume;
            deck.pendingMasterVolumeGeneration = generation;
            deck.hasPendingMasterVolume = true;
            if (!deck.masterVolumeDrainScheduled) {
                deck.masterVolumeDrainScheduled = true;
                scheduleDrain = true;
            }
        }
        if (scheduleDrain)
            audioGainWorker.execute(() -> drainDeckVolume(deck));
    }

    private void drainDeckVolume(Deck deck) {
        while (true) {
            EnginePlayer player;
            float volume;
            int generation;
            synchronized (deck.gainLock) {
                if (!deck.hasPendingMasterVolume) {
                    deck.masterVolumeDrainScheduled = false;
                    return;
                }
                player = deck.pendingMasterVolumePlayer;
                volume = deck.pendingMasterVolume;
                generation = deck.pendingMasterVolumeGeneration;
                deck.hasPendingMasterVolume = false;
            }
            try {
                synchronized (deck.playerLock) {
                    if (generation == deck.playerGeneration && player == deck.masterPlayer)
                        player.setVolume(volume, volume);
                }
            } catch (IllegalArgumentException | IllegalStateException exception) {
                mainHandler.post(() -> {
                    if (generation == deck.playerGeneration)
                        setLibraryStatus("Could not update " + deck.name + " master volume: "
                                + exception.getMessage());
                });
            }
        }
    }

    private float masterGain(Deck deck) {
        return deck.fader / 127f * MASTER_HEADROOM * deck.gain / 100f * fxGate / 127f;
    }

    // A paused deck keeps its cue player running but silent so pausing never stops the cue output stream.
    private float cueVolume(Deck deck) {
        return deck.cueMonitor && deck.cueRouteReady && deck.playing ? cueGain(deck) : 0f;
    }

    private float cueGain(Deck deck) {
        return CUE_HEADROOM * deck.gain / 100f * fxGate / 127f * headphoneVolume / 100f;
    }

    private void stopAfterPlaybackError(Deck deck, String message) {
        deck.playRequested = false;
        deck.playing = false;
        if (deck.masterReady && deck.masterPlayer != null) {
            try {
                if (deck.masterPlayer.isPlaying())
                    deck.masterPlayer.pause();
            } catch (IllegalStateException ignored) {
                deck.masterReady = false;
                deck.masterRouteReady = false;
            }
        }
        sendState(deck);
        renderDeck(deck);
        setLibraryStatus(message);
    }

    private void onOutputFailure(EngineOutput output, String message) {
        mainHandler.post(() -> {
            if (isDestroyed() || !output.hasFailed())
                return;
            audioModeFault = true;
            for (Deck deck : decks) {
                if (deck.jogging) {
                    deck.jogWasPlaying = false;
                    finishJog(deck);
                }
                deck.masterTransportRevision++;
                deck.cueTransportRevision++;
                deck.playRequested = false;
                deck.playing = false;
                deck.cueMonitor = false;
                cancelNudge(deck);
                synchronized (deck.playerLock) {
                    if (deck.masterPlayer != null) {
                        deck.position = deck.masterPlayer.getCurrentPosition();
                        deck.masterPlayer.pause();
                        deck.masterPlayer.setVolume(0f, 0f);
                    }
                    if (deck.cuePlayer != null) {
                        deck.cuePlayer.pause();
                        deck.cuePlayer.setVolume(0f, 0f);
                    }
                }
                deck.masterRouteReady = false;
                deck.cueRouteReady = false;
                sendState(deck);
                renderDeck(deck);
            }
            String status = "Audio stopped: " + message + ". Use SETTINGS → RETRY AUDIO OUTPUTS.";
            setAudioModeMessage(status);
        });
    }

    private void retryAudioOutputs() {
        if (outputTestInProgress) {
            setAudioModeMessage("Wait for the output test to finish.");
            return;
        }
        for (Deck deck : decks) {
            if (deck.playing || deck.playRequested || deck.jogging || deck.scratchPlayer != null) {
                setAudioModeMessage("Pause both decks and stop scratching before retrying audio.");
                return;
            }
        }
        boolean masterStopped = masterOutput.closeForModeChange();
        boolean cueStopped = cueOutput.closeForModeChange();
        if (!masterStopped || !cueStopped) {
            audioModeFault = true;
            setAudioModeMessage("Audio mixer could not stop safely. Restart the app before playing.");
            return;
        }
        if (masterDevice == null) {
            audioModeFault = true;
            setAudioModeMessage("Connect and select a master output before retrying audio.");
            return;
        }
        audioModeFault = false;
        boolean masterStarted = masterOutput.setDevice(masterDevice);
        boolean cueStarted = phoneSplitterMode || cueOutput.setDevice(splitRoutingEnabled ? cueDevice : null);
        if (!masterStarted || !cueStarted) {
            audioModeFault = true;
            setAudioModeMessage("Could not reopen the selected audio outputs. Check connections and retry.");
            return;
        }
        for (Deck deck : decks) {
            verifyMasterRoute(deck);
            verifyCueRoute(deck);
        }
        updateRouteStatus();
        setLibraryStatus("Audio outputs reopened. Check the routes, then press play.");
    }

    private String deviceName(AudioDeviceInfo device) {
        if (device == null || device.getProductName() == null)
            return "Android output";
        return device.getProductName().toString();
    }

    private AudioDeviceInfo phoneJackOutput() {
        for (AudioDeviceInfo output : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if (output.getType() == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                    || output.getType() == AudioDeviceInfo.TYPE_WIRED_HEADSET)
                return output;
        return null;
    }

    private void updatePhoneSplitterToggle() {
        updatingPhoneSplitterToggle = true;
        phoneSplitterToggle.setChecked(phoneSplitterMode);
        updatingPhoneSplitterToggle = false;
    }

    private void setAudioModeMessage(String message) {
        routeStatus.setText(message);
        setLibraryStatus(message);
    }

    private void changePhoneSplitterMode(boolean enabled) {
        if (enabled == phoneSplitterMode)
            return;
        if (audioModeFault) {
            updatePhoneSplitterToggle();
            setAudioModeMessage("Restart the app before changing audio mode.");
            return;
        }
        for (Deck deck : decks) {
            if (deck.playing || deck.playRequested || deck.cueMonitor || deck.jogging
                    || deck.scratchPlayer != null) {
                updatePhoneSplitterToggle();
                setAudioModeMessage("Pause both decks and turn cue off before changing audio mode.");
                return;
            }
        }
        if (outputTestInProgress) {
            updatePhoneSplitterToggle();
            setAudioModeMessage("Wait for the output test to finish before changing audio mode.");
            return;
        }
        AudioDeviceInfo phone = enabled ? phoneJackOutput() : null;
        if (enabled && phone == null) {
            updatePhoneSplitterToggle();
            setAudioModeMessage("Connect a DJ splitter to the phone headphone jack first.");
            return;
        }
        boolean masterStopped = masterOutput.closeForModeChange();
        boolean cueStopped = cueOutput.closeForModeChange();
        if (!masterStopped || !cueStopped) {
            audioModeFault = true;
            updatePhoneSplitterToggle();
            setAudioModeMessage("Could not stop the audio mixer safely. Restart the app before playing.");
            return;
        }
        for (Deck deck : decks) {
            deck.cueTransportRevision++;
            releaseCuePlayer(deck);
            deck.masterRouteReady = false;
        }
        if (enabled) {
            separateMasterDevice = masterDevice;
            separateCueDevice = cueDevice;
            masterOutput.setSplitter(cueOutput);
            phoneSplitterMode = true;
            masterDevice = phone;
        } else {
            masterOutput.setSplitter(null);
            phoneSplitterMode = false;
            masterDevice = separateMasterDevice;
            cueDevice = separateCueDevice;
        }
        masterOutputSpinner.setEnabled(!enabled);
        cueOutputSpinner.setEnabled(!enabled);
        fm1MasterButton.setEnabled(!enabled);
        splitRoutingToggle.setEnabled(!enabled);
        outputTestButton.setEnabled(!enabled);
        refreshAudioOutputs(false);
        setLibraryStatus(enabled
                ? "DJ splitter: left is mono master, right is mono cue. Set volume safely."
                : "Separate-output routing restored.");
    }

    private void stopForSplitterDisconnect() {
        if (!masterOutput.closeForModeChange())
            audioModeFault = true;
        masterDevice = null;
        for (Deck deck : decks) {
            deck.masterTransportRevision++;
            deck.cueTransportRevision++;
            deck.playing = false;
            deck.playRequested = false;
            deck.cueMonitor = false;
            synchronized (deck.playerLock) {
                if (deck.masterPlayer != null)
                    deck.masterPlayer.pause();
                releaseCuePlayer(deck);
            }
            deck.masterRouteReady = false;
            sendState(deck);
            renderDeck(deck);
        }
        setLibraryStatus(audioModeFault
                ? "Audio mixer did not stop safely; restart the app."
                : "Phone headphone output disconnected. Decks paused; reconnect the splitter.");
    }

    private void refreshAudioOutputs(boolean preferFm1) {
        if (masterOutputSpinner == null || cueOutputSpinner == null)
            return;
        int oldMasterId = masterDevice == null ? -1 : masterDevice.getId();
        int oldCueId = cueDevice == null ? -1 : cueDevice.getId();
        AudioDeviceInfo[] outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        availableOutputs.clear();
        for (AudioDeviceInfo output : outputs)
            if (isUserSelectableOutput(output))
                availableOutputs.add(output);
        if (phoneSplitterMode) {
            if (audioModeFault) {
                routeStatus.setText("Audio routing stopped unexpectedly; restart the app.");
                return;
            }
            AudioDeviceInfo phone = phoneJackOutput();
            if (phone == null) {
                if (masterDevice != null)
                    stopForSplitterDisconnect();
            } else if (masterDevice == null || masterDevice.getId() != phone.getId()
                    || masterOutput.deviceId() < 0) {
                masterDevice = phone;
                masterOutput.setDevice(phone);
            }
            for (Deck deck : decks) {
                verifyMasterRoute(deck);
                verifyCueRoute(deck);
            }
            updateRouteStatus();
            return;
        }
        List<String> masterNames = new ArrayList<>();
        for (AudioDeviceInfo output : availableOutputs)
            masterNames.add(outputLabel(output));
        if (masterNames.isEmpty())
            masterNames.add("No Android audio outputs found");
        int masterSelection = findOutputIndex(availableOutputs, oldMasterId);
        if (masterSelection < 0)
            masterSelection = findOutputKeyIndex(availableOutputs,
                    getSharedPreferences(PREFS, MODE_PRIVATE).getString("master-output", ""));
        if (masterSelection < 0 && preferFm1)
            masterSelection = findOutputTypeIndex(availableOutputs, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
        if (masterSelection < 0 && !availableOutputs.isEmpty())
            masterSelection = 0;
        masterDevice = masterSelection < 0 ? null : availableOutputs.get(masterSelection);

        ArrayAdapter<String> masterAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, masterNames);
        masterAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        refreshingRoutingUi = true;
        masterOutputSpinner.setAdapter(masterAdapter);
        if (masterSelection >= 0)
            masterOutputSpinner.setSelection(masterSelection);

        cueOutputs.clear();
        List<String> cueNames = new ArrayList<>();
        cueNames.add("Headphone cue off");
        for (AudioDeviceInfo output : availableOutputs) {
            if (masterDevice == null || output.getId() != masterDevice.getId()) {
                cueOutputs.add(output);
                cueNames.add(outputLabel(output));
            }
        }
        int cueSelection = findOutputIndex(cueOutputs, oldCueId) + 1;
        if (cueSelection == 0) {
            int storedCue = findOutputKeyIndex(cueOutputs,
                    getSharedPreferences(PREFS, MODE_PRIVATE).getString("cue-output", ""));
            if (storedCue >= 0)
                cueSelection = storedCue + 1;
        }
        if (cueSelection == 0 && preferFm1 && oldCueId < 0) {
            int usbIndex = findFirstUsbOutput(cueOutputs);
            if (usbIndex >= 0)
                cueSelection = usbIndex + 1;
        }
        cueDevice = cueSelection == 0 ? null : cueOutputs.get(cueSelection - 1);
        ArrayAdapter<String> cueAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, cueNames);
        cueAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        cueOutputSpinner.setAdapter(cueAdapter);
        cueOutputSpinner.setSelection(cueSelection);

        masterOutputSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (!phoneSplitterMode && !refreshingRoutingUi && position < availableOutputs.size()
                        && (masterDevice == null
                                || availableOutputs.get(position).getId() != masterDevice.getId())) {
                    masterDevice = availableOutputs.get(position);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("master-output", outputKey(masterDevice)).apply();
                    refreshAudioOutputs(false);
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
                masterDevice = null;
            }
        });
        cueOutputSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (phoneSplitterMode || refreshingRoutingUi || position > cueOutputs.size())
                    return;
                AudioDeviceInfo selected = position == 0 ? null : cueOutputs.get(position - 1);
                if ((cueDevice == null && selected != null)
                        || (cueDevice != null && (selected == null || cueDevice.getId() != selected.getId()))) {
                    cueDevice = selected;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("cue-output", cueDevice == null ? "" : outputKey(cueDevice)).apply();
                    refreshAudioOutputs(false);
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
                cueDevice = null;
            }
        });
        refreshingRoutingUi = false;
        if (masterOutputLabel != null)
            masterOutputLabel.setText(masterDevice == null ? "No master output selected."
                    : "Selected master: " + outputLabel(masterDevice));
        for (Deck deck : decks) {
            if (deck.scratchPlayer != null)
                finishJog(deck);
            verifyMasterRoute(deck);
            applyCueRoute(deck);
        }
        if (!outputTestInProgress && !audioModeFault) {
            masterOutput.setDevice(masterDevice);
            cueOutput.setDevice(splitRoutingEnabled ? cueDevice : null);
        }
        updateRouteStatus();
    }

    private void testSelectedAudioOutputs() {
        if (outputTestInProgress)
            return;
        if (audioModeFault) {
            setOutputTestStatus("Retry audio outputs before testing routes.");
            return;
        }
        if (!splitRoutingEnabled || masterDevice == null || cueDevice == null) {
            setOutputTestStatus("Select separate master and headphone-cue outputs and enable split routing.");
            return;
        }
        for (Deck deck : decks) {
            if (deck.playing || deck.cueMonitor || deck.jogging) {
                setOutputTestStatus("Pause both decks and turn off headphone cue before testing routes.");
                return;
            }
        }

        AudioDeviceInfo master = masterDevice;
        AudioDeviceInfo cue = cueDevice;
        String masterName = deviceName(master);
        String cueName = deviceName(cue);
        outputTestInProgress = true;
        outputTestButton.setEnabled(false);
        masterOutput.close();
        cueOutput.close();
        setOutputTestStatus("Testing master output " + masterName + " with five beeps…");
        audioTestWorkers.execute(() -> {
            String result;
            try {
                playOutputTest(master, OutputTestTone.masterBeepSamples());
                mainHandler.post(() -> {
                    if (!isDestroyed())
                        setOutputTestStatus("Master test complete. Testing headphone cue " + cueName
                                + " with a sustained tone…");
                });
                playOutputTest(cue, OutputTestTone.headphoneToneSamples());
                result = "Output tests complete: sent five beeps to " + masterName
                        + " and a 3-second tone to " + cueName + ".";
            } catch (IOException exception) {
                result = "Output test failed: " + exception.getMessage();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                result = "Output test canceled.";
            } catch (IllegalArgumentException | IllegalStateException | SecurityException exception) {
                result = "Output test failed: " + exception.getMessage();
            }
            String finalResult = result;
            mainHandler.post(() -> {
                if (isDestroyed())
                    return;
                outputTestInProgress = false;
                masterOutput.setDevice(masterDevice);
                cueOutput.setDevice(splitRoutingEnabled ? cueDevice : null);
                for (Deck deck : decks) {
                    verifyMasterRoute(deck);
                    verifyCueRoute(deck);
                }
                outputTestButton.setEnabled(true);
                setOutputTestStatus(finalResult);
                setLibraryStatus(finalResult);
            });
        });
    }

    private void playOutputTest(AudioDeviceInfo device, short[] samples)
            throws IOException, InterruptedException {
        OutputTestTone tone = OutputTestTone.open(device);
        currentOutputTest = tone;
        try {
            tone.play(samples);
        } finally {
            currentOutputTest = null;
            tone.close();
        }
    }

    private void setOutputTestStatus(String message) {
        if (outputTestStatus != null)
            outputTestStatus.setText(message);
    }

    private String outputLabel(AudioDeviceInfo device) {
        return deviceName(device) + " · " + outputTypeName(device.getType());
    }

    private String outputKey(AudioDeviceInfo device) {
        return device.getType() + "|" + deviceName(device);
    }

    private String outputTypeName(int type) {
        if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            return "phone speaker";
        if (type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_HEADSET)
            return "USB audio";
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        && (type == AudioDeviceInfo.TYPE_BLE_HEADSET
                                || type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            return "Bluetooth";
        if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            return "wired headphones";
        return "audio output";
    }

    private boolean isUserSelectableOutput(AudioDeviceInfo output) {
        return output.getType() != AudioDeviceInfo.TYPE_UNKNOWN
                && output.getType() != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
    }

    private int findOutputIndex(List<AudioDeviceInfo> outputs, int id) {
        for (int i = 0; i < outputs.size(); i++)
            if (outputs.get(i).getId() == id)
                return i;
        return -1;
    }

    private int findOutputTypeIndex(List<AudioDeviceInfo> outputs, int type) {
        for (int i = 0; i < outputs.size(); i++)
            if (outputs.get(i).getType() == type)
                return i;
        return -1;
    }

    private int findOutputKeyIndex(List<AudioDeviceInfo> outputs, String key) {
        if (key.isEmpty())
            return -1;
        for (int i = 0; i < outputs.size(); i++)
            if (outputKey(outputs.get(i)).equals(key))
                return i;
        return -1;
    }

    private int findFirstUsbOutput(List<AudioDeviceInfo> outputs) {
        for (int i = 0; i < outputs.size(); i++)
            if (isUsbAudioOutput(outputs.get(i)))
                return i;
        return -1;
    }

    private void selectFm1MasterOutput() {
        AudioDeviceInfo fm1Output = null;
        for (AudioDeviceInfo output : availableOutputs) {
            if (isFm1UsbOutput(output)) {
                fm1Output = output;
                break;
            }
        }
        if (fm1Output == null) {
            setLibraryStatus("FM-1 USB audio output is not connected. Connect the FM-1 by USB and try again.");
            return;
        }
        masterDevice = fm1Output;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("master-output", outputKey(fm1Output)).apply();
        refreshAudioOutputs(false);
    }

    private boolean isFm1UsbOutput(AudioDeviceInfo output) {
        if (!isUsbAudioOutput(output))
            return false;
        String name = deviceName(output).toLowerCase(Locale.ROOT);
        return name.contains("fm-1") || name.contains("fm1");
    }

    private void updateFm1HeadphoneState(int value) {
        fm1HeadphoneState = value >= 96 ? 1 : value <= 32 ? 0 : -1;
        if (fm1OutputStatus == null)
            return;
        if (fm1HeadphoneState > 0)
            fm1OutputStatus.setText("FM-1 stereo jack connected · master audio follows the jack.");
        else if (fm1HeadphoneState == 0)
            fm1OutputStatus.setText("FM-1 jack unplugged · master audio follows the speaker.");
        else
            fm1OutputStatus.setText("FM-1 jack state is unavailable.");
    }

    private void applyCueRoute(Deck deck) {
        if (!deck.cueReady || deck.cuePlayer == null) {
            deck.cueRouteReady = false;
            return;
        }
        verifyCueRoute(deck);
    }

    private void verifyMasterRoute(Deck deck) {
        if (!deck.masterReady || deck.masterPlayer == null)
            return;
        deck.lastMasterRouteAttempt = SystemClock.elapsedRealtime();
        boolean wasReady = deck.masterRouteReady;
        deck.masterRouteReady = isPlayerRoutedTo(deck.masterPlayer, masterDevice);
        applyDeckVolume(deck);
        if (wasReady != deck.masterRouteReady)
            updateRouteStatus();
    }

    private void verifyCueRoute(Deck deck) {
        if (!deck.cueReady || deck.cuePlayer == null)
            return;
        deck.lastCueRouteAttempt = SystemClock.elapsedRealtime();
        boolean wasReady = deck.cueRouteReady;
        deck.cueRouteReady = masterDevice != null && (phoneSplitterMode
                ? isPlayerRoutedTo(deck.cuePlayer, masterDevice)
                : splitRoutingEnabled && cueDevice != null
                        && cueDevice.getId() != masterDevice.getId()
                        && isPlayerRoutedTo(deck.cuePlayer, cueDevice));
        float volume = cueVolume(deck);
        deck.cuePlayer.setVolume(volume, volume);
        if (wasReady != deck.cueRouteReady)
            updateRouteStatus();
    }

    private boolean isPlayerRoutedTo(EnginePlayer player, AudioDeviceInfo device) {
        if (device == null)
            return false;
        AudioDeviceInfo routed = player.getRoutedDevice();
        return routed != null && routed.getId() == device.getId();
    }

    private void updateRouteStatus() {
        if (routeStatus == null)
            return;
        if (audioModeFault) {
            routeStatus.setText("Audio output failed; retry audio outputs before playing.");
            return;
        }
        if (phoneSplitterMode) {
            AudioDeviceInfo routed = masterOutput.getRoutedDevice();
            routeStatus.setText(masterDevice == null ? "DJ splitter disconnected; output muted."
                    : routed == null || routed.getId() != masterDevice.getId()
                            ? "Phone jack route unconfirmed; splitter output muted."
                            : "Phone DJ splitter: left master, right headphone cue (mono).");
            return;
        }
        boolean masterReady = masterDevice != null;
        boolean cueReady = true;
        for (Deck deck : decks)
            masterReady &= !deck.masterReady || deck.masterRouteReady;
        for (Deck deck : decks)
            cueReady &= !deck.cueMonitor || deck.cueRouteReady;
        if (!splitRoutingEnabled)
            routeStatus.setText("Split routing is off; headphone cue is muted.");
        else if (!masterReady)
            routeStatus.setText("Selected master route is not confirmed; master audio is muted.");
        else if (cueDevice == null)
            routeStatus.setText("Master: " + deviceName(masterDevice) + " · choose a separate cue output.");
        else if (masterDevice.getId() == cueDevice.getId())
            routeStatus.setText("Choose different outputs for master and headphone cue.");
        else if (!cueReady)
            routeStatus.setText("Master: " + deviceName(masterDevice) + " · cue route not confirmed; cue is muted.");
        else
            routeStatus.setText("Master: " + deviceName(masterDevice) + " · cue: "
                    + deviceName(cueDevice) + ". Android may restrict simultaneous outputs.");
    }

    private boolean isUsbAudioOutput(AudioDeviceInfo output) {
        if (output.getType() != AudioDeviceInfo.TYPE_USB_DEVICE
                && output.getType() != AudioDeviceInfo.TYPE_USB_HEADSET)
            return false;
        return true;
    }

    private void showMidiConnectionMenu() {
        new AlertDialog.Builder(this)
                .setTitle("FM-1 control connection")
                .setItems(new String[]{"Automatic (USB preferred)", "USB MIDI", "Bluetooth MIDI",
                                "Switch connected FM-1 from USB to Bluetooth"},
                        (dialog, choice) -> {
                            if (choice == 3) {
                                requestBluetoothHandoff();
                                return;
                            }
                            cancelBluetoothHandoff(null);
                            closeMidi();
                            midiChoice = choice == 1 ? "usb" : choice == 2 ? "bluetooth" : "auto";
                            if (choice == 2) {
                                selectedBluetoothDevice = null;
                                requestBluetoothScan();
                            } else {
                                connectMidi();
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void requestBluetoothHandoff() {
        if (midiDevice == null || midiInput == null
                || midiDevice.getInfo().getType() != MidiDeviceInfo.TYPE_USB) {
            midiStatus.setText("Connect the FM-1 over USB MIDI before switching to Bluetooth.");
            return;
        }
        String[] permissions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        for (String permission : permissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                handoffAwaitingPermission = true;
                requestPermissions(permissions, REQUEST_BLUETOOTH_PERMISSIONS);
                return;
            }
        }
        beginBluetoothHandoff();
    }

    private void beginBluetoothHandoff() {
        if (midiDevice == null || midiInput == null
                || midiDevice.getInfo().getType() != MidiDeviceInfo.TYPE_USB) {
            midiStatus.setText("USB MIDI disconnected before Bluetooth handoff began.");
            return;
        }
        cancelBluetoothHandoff(null);
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        try {
            if (adapter == null || !adapter.isEnabled() || adapter.getBluetoothLeScanner() == null) {
                midiStatus.setText("Enable Android Bluetooth and try the handoff again. USB remains connected.");
                return;
            }
        } catch (SecurityException exception) {
            midiStatus.setText("Bluetooth permission unavailable: " + exception.getMessage());
            return;
        }
        handoffActive = true;
        handoffToken = new java.security.SecureRandom().nextInt(16384);
        handoffReplyParser = new BluetoothHandoffProtocol.ReplyParser(handoffToken);
        midiStatus.setText("Starting FM-1 Bluetooth over USB. Keep the cable connected.");
        int generation = ++handoffGeneration;
        handoffTimeout = () -> {
            if (handoffActive && generation == handoffGeneration)
                cancelBluetoothHandoff("FM-1 did not answer. Install the updated DJ firmware and retry; USB remains connected.");
        };
        mainHandler.postDelayed(handoffTimeout, 5000);
        sendSysEx(BluetoothHandoffProtocol.request(handoffToken));
    }

    private void handleHandoffReply(BluetoothHandoffProtocol.ReplyParser parser,
            BluetoothHandoffProtocol.Reply reply) {
        if (!handoffActive || handoffReplyParser != parser)
            return;
        handoffReplyParser = null;
        if (reply.id < 0 || reply.state == 3) {
            cancelBluetoothHandoff(reply.id < 0
                    ? "This FM-1 could not provide its Bluetooth identity; USB remains connected."
                    : "FM-1 Bluetooth failed to start. Restart the FM-1; USB remains connected.");
            return;
        }
        if (handoffTimeout != null)
            mainHandler.removeCallbacks(handoffTimeout);
        int generation = handoffGeneration;
        handoffTimeout = () -> {
            if (handoffActive && generation == handoffGeneration)
                cancelBluetoothHandoff("Bluetooth handoff timed out; USB remains connected.");
        };
        mainHandler.postDelayed(handoffTimeout, 19000);
        String target = String.format(Locale.ROOT, "FM-1 %04X", reply.id);
        midiStatus.setText("Looking for " + target + ". Keep USB connected.");
        try {
            BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            bluetoothScanner = adapter == null ? null : adapter.getBluetoothLeScanner();
            if (bluetoothScanner == null) {
                cancelBluetoothHandoff("Bluetooth scanner unavailable; USB remains connected.");
                return;
            }
            bluetoothScanDialog = new AlertDialog.Builder(this)
                    .setTitle("Connecting " + target)
                    .setMessage("Keep USB connected until Bluetooth MIDI is confirmed.")
                    .setNegativeButton("Cancel", (dialog, which) ->
                            cancelBluetoothHandoff("Bluetooth handoff cancelled; USB remains connected."))
                    .setOnCancelListener(dialog ->
                            cancelBluetoothHandoff("Bluetooth handoff cancelled; USB remains connected."))
                    .show();
            bluetoothScanCallback = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    mainHandler.post(() -> {
                        if (!handoffActive || generation != handoffGeneration
                                || bluetoothScanCallback != this)
                            return;
                        try {
                            String name = result.getScanRecord() == null ? null
                                    : result.getScanRecord().getDeviceName();
                            if (name == null)
                                name = result.getDevice().getName();
                            if (!target.equalsIgnoreCase(name))
                                return;
                            handoffBluetoothDevice = result.getDevice();
                            stopBluetoothScan();
                            if (bluetoothScanDialog != null) {
                                bluetoothScanDialog.dismiss();
                                bluetoothScanDialog = null;
                            }
                            midiStatus.setText("Opening Bluetooth MIDI; keep USB connected.");
                            midiManager.openBluetoothDevice(handoffBluetoothDevice,
                                    device -> openHandoffPorts(device, generation), mainHandler);
                        } catch (SecurityException | IllegalArgumentException exception) {
                            cancelBluetoothHandoff("Bluetooth connection failed: " + exception.getMessage()
                                    + ". USB remains connected.");
                        }
                    });
                }

                @Override
                public void onScanFailed(int code) {
                    mainHandler.post(() -> {
                        if (handoffActive && generation == handoffGeneration)
                            cancelBluetoothHandoff("Bluetooth scan failed (" + code
                                    + "); USB remains connected.");
                    });
                }
            };
            ScanFilter filter = new ScanFilter.Builder().setServiceUuid(BLE_MIDI_SERVICE).build();
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            bluetoothScanner.startScan(java.util.Collections.singletonList(filter),
                    settings, bluetoothScanCallback);
        } catch (SecurityException | IllegalStateException exception) {
            cancelBluetoothHandoff("Bluetooth scan unavailable: " + exception.getMessage()
                    + ". USB remains connected.");
        }
    }

    private void openHandoffPorts(MidiDevice device, int generation) {
        if (!handoffActive || generation != handoffGeneration) {
            closeHandoffDevice(device);
            return;
        }
        if (device == null) {
            cancelBluetoothHandoff("Android could not open Bluetooth MIDI; USB remains connected.");
            return;
        }
        handoffDevice = device;
        try {
            handoffInput = device.openInputPort(0);
            handoffOutput = device.openOutputPort(0);
            if (handoffInput == null || handoffOutput == null) {
                cancelBluetoothHandoff("Bluetooth MIDI ports are incomplete; USB remains connected.");
                return;
            }
            BluetoothHandoffProtocol.ProofParser proof = new BluetoothHandoffProtocol.ProofParser(handoffToken);
            handoffReceiver = new MidiReceiver() {
                @Override
                public void onSend(byte[] bytes, int offset, int count, long timestamp) {
                    if (proof.accept(bytes, offset, count))
                        mainHandler.post(() -> completeBluetoothHandoff(generation));
                }
            };
            handoffOutput.connect(handoffReceiver);
            midiStatus.setText("Verifying both Bluetooth MIDI directions; keep USB connected.");
            sendHandoffChallenge(generation);
        } catch (SecurityException | IllegalArgumentException exception) {
            cancelBluetoothHandoff("Bluetooth MIDI ports failed: " + exception.getMessage()
                    + ". USB remains connected.");
        }
    }

    private void sendHandoffChallenge(int generation) {
        if (!handoffActive || generation != handoffGeneration || handoffInput == null)
            return;
        MidiInputPort port = handoffInput;
        byte[] challenge = BluetoothHandoffProtocol.challenge(handoffToken);
        midiOutputWorker.execute(() -> {
            try {
                port.send(challenge, 0, challenge.length);
                mainHandler.post(() -> {
                    if (handoffActive && generation == handoffGeneration) {
                        handoffRetry = () -> sendHandoffChallenge(generation);
                        mainHandler.postDelayed(handoffRetry, 500);
                    }
                });
            } catch (IOException exception) {
                mainHandler.post(() -> {
                    if (handoffActive && generation == handoffGeneration)
                        cancelBluetoothHandoff("Bluetooth MIDI verification failed: "
                                + exception.getMessage() + ". USB remains connected.");
                });
            }
        });
    }

    private void completeBluetoothHandoff(int generation) {
        if (!handoffActive || generation != handoffGeneration || handoffDevice == null
                || handoffInput == null || handoffOutput == null)
            return;
        MidiDevice device = handoffDevice;
        MidiInputPort input = handoffInput;
        MidiOutputPort output = handoffOutput;
        output.disconnect(handoffReceiver);
        handoffDevice = null;
        handoffInput = null;
        handoffOutput = null;
        handoffReceiver = null;
        BluetoothDevice bluetooth = handoffBluetoothDevice;
        cancelBluetoothHandoff(null);
        closeMidi();
        midiDevice = device;
        synchronized (midiOutputLock) {
            midiInput = input;
        }
        midiOutput = output;
        midiTransport = "Bluetooth";
        midiChoice = "bluetooth";
        selectedBluetoothDevice = bluetooth;
        activateMidiPorts();
        midiStatus.setText("Bluetooth MIDI verified. FM-1 needs independent power; unplugging USB also disconnects FM-1 USB audio.");
    }

    private void cancelBluetoothHandoff(String status) {
        handoffAwaitingPermission = false;
        handoffActive = false;
        handoffGeneration++;
        handoffReplyParser = null;
        if (handoffTimeout != null)
            mainHandler.removeCallbacks(handoffTimeout);
        if (handoffRetry != null)
            mainHandler.removeCallbacks(handoffRetry);
        handoffTimeout = null;
        handoffRetry = null;
        stopBluetoothScan();
        if (bluetoothScanDialog != null) {
            bluetoothScanDialog.dismiss();
            bluetoothScanDialog = null;
        }
        if (handoffOutput != null) {
            try {
                handoffOutput.close();
            } catch (IOException exception) {
                Log.w("LoomMidi", "Could not close handoff output", exception);
            }
        }
        if (handoffInput != null) {
            try {
                handoffInput.close();
            } catch (IOException exception) {
                Log.w("LoomMidi", "Could not close handoff input", exception);
            }
        }
        closeHandoffDevice(handoffDevice);
        handoffDevice = null;
        handoffInput = null;
        handoffOutput = null;
        handoffReceiver = null;
        handoffBluetoothDevice = null;
        if (status != null && midiStatus != null)
            midiStatus.setText(status);
    }

    private void closeHandoffDevice(MidiDevice device) {
        if (device != null) {
            try {
                device.close();
            } catch (IOException exception) {
                Log.w("LoomMidi", "Could not close handoff device", exception);
            }
        }
    }

    private void requestBluetoothScan() {
        String[] permissions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        for (String permission : permissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(permissions, REQUEST_BLUETOOTH_PERMISSIONS);
                return;
            }
        }
        startBluetoothScan();
    }

    private void startBluetoothScan() {
        stopBluetoothScan();
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        try {
            if (adapter == null || !adapter.isEnabled()) {
                midiStatus.setText("Turn on Bluetooth in Android settings, then scan again.");
                return;
            }
            bluetoothScanner = adapter.getBluetoothLeScanner();
            if (bluetoothScanner == null) {
                midiStatus.setText("Bluetooth LE scanning is unavailable on this phone.");
                return;
            }
            List<BluetoothDevice> devices = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            ArrayAdapter<String> names = new ArrayAdapter<>(this,
                    android.R.layout.simple_list_item_1, new ArrayList<>());
            bluetoothScanDialog = new AlertDialog.Builder(this)
                    .setTitle("Scanning for FM-1 Bluetooth MIDI")
                    .setAdapter(names, (dialog, which) -> {
                        selectedBluetoothDevice = devices.get(which);
                        stopBluetoothScan();
                        connectMidi();
                    })
                    .setNegativeButton("Cancel", null)
                    .setOnDismissListener(dialog -> {
                        stopBluetoothScan();
                        bluetoothScanDialog = null;
                    })
                    .show();
            bluetoothScanCallback = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    mainHandler.post(() -> {
                        if (bluetoothScanCallback != this || result.getScanRecord() == null)
                            return;
                        String name = result.getScanRecord().getDeviceName();
                        if (name == null || !name.toLowerCase(Locale.ROOT).contains("fm-1"))
                            return;
                        BluetoothDevice device = result.getDevice();
                        if (seen.add(device.getAddress())) {
                            devices.add(device);
                            names.add(name + " · " + device.getAddress());
                        }
                    });
                }

                @Override
                public void onScanFailed(int errorCode) {
                    mainHandler.post(() -> {
                        if (bluetoothScanCallback != this)
                            return;
                        stopBluetoothScan();
                        midiStatus.setText("Bluetooth scan failed (" + errorCode + ").");
                        if (bluetoothScanDialog != null)
                            bluetoothScanDialog.setTitle("Bluetooth scan failed: " + errorCode);
                    });
                }
            };
            ScanFilter filter = new ScanFilter.Builder().setServiceUuid(BLE_MIDI_SERVICE).build();
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            bluetoothScanner.startScan(java.util.Collections.singletonList(filter),
                    settings, bluetoothScanCallback);
            bluetoothScanTimeout = () -> {
                stopBluetoothScan();
                if (bluetoothScanDialog != null)
                    bluetoothScanDialog.setTitle(devices.isEmpty()
                            ? "No FM-1 found. Check Bluetooth and scan again."
                            : "Select your FM-1");
            };
            mainHandler.postDelayed(bluetoothScanTimeout, 12000);
        } catch (SecurityException | IllegalStateException exception) {
            stopBluetoothScan();
            if (bluetoothScanDialog != null)
                bluetoothScanDialog.dismiss();
            midiStatus.setText("Bluetooth scan unavailable: " + exception.getMessage());
        }
    }

    private void stopBluetoothScan() {
        if (bluetoothScanTimeout != null)
            mainHandler.removeCallbacks(bluetoothScanTimeout);
        bluetoothScanTimeout = null;
        ScanCallback callback = bluetoothScanCallback;
        bluetoothScanCallback = null;
        if (bluetoothScanner != null && callback != null) {
            try {
                bluetoothScanner.stopScan(callback);
            } catch (SecurityException | IllegalStateException exception) {
                Log.w("LoomMidi", "Could not stop Bluetooth scan", exception);
            }
        }
        bluetoothScanner = null;
    }

    private void connectMidi() {
        if (midiManager == null) {
            midiStatus.setText("Android MIDI service unavailable.");
            return;
        }
        if ("bluetooth".equals(midiChoice)) {
            if (selectedBluetoothDevice == null) {
                requestBluetoothScan();
                return;
            }
            int generation = midiOpenGeneration;
            midiStatus.setText("Connecting FM-1 over Bluetooth MIDI...");
            try {
                midiManager.openBluetoothDevice(selectedBluetoothDevice,
                        device -> finishMidiOpen(device, generation, "Bluetooth"), mainHandler);
            } catch (SecurityException | IllegalArgumentException exception) {
                midiStatus.setText("Bluetooth MIDI connection failed: " + exception.getMessage());
            }
            return;
        }
        MidiDeviceInfo usbDevice = null;
        MidiDeviceInfo bluetoothDevice = null;
        for (MidiDeviceInfo info : midiManager.getDevices()) {
            if (info.getType() != MidiDeviceInfo.TYPE_USB
                    && info.getType() != MidiDeviceInfo.TYPE_BLUETOOTH)
                continue;
            String name = info.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME, "");
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.contains("loom") && !lower.contains("fm-1"))
                continue;
            if (info.getType() == MidiDeviceInfo.TYPE_USB)
                usbDevice = info;
            else
                bluetoothDevice = info;
        }
        MidiDeviceInfo selected = usbDevice != null ? usbDevice
                : "usb".equals(midiChoice) ? null : bluetoothDevice;
        if (selected == null) {
            midiStatus.setText("FM-1 MIDI not found. Connect by USB OTG or pair its Bluetooth MIDI device.");
            return;
        }
        String transport = selected.getType() == MidiDeviceInfo.TYPE_USB ? "USB" : "Bluetooth";
        int generation = midiOpenGeneration;
        midiManager.openDevice(selected, device -> finishMidiOpen(device, generation, transport), mainHandler);
    }

    private void finishMidiOpen(MidiDevice device, int generation, String transport) {
        if (generation != midiOpenGeneration || isDestroyed()) {
            if (device != null) {
                try {
                    device.close();
                } catch (IOException exception) {
                    Log.w("LoomMidi", "Could not close stale MIDI device", exception);
                }
            }
            return;
        }
        midiTransport = transport;
        onMidiDeviceOpened(device);
    }

    private void onMidiDeviceOpened(MidiDevice device) {
        if (device == null) {
            midiStatus.setText("Android could not open the FM-1 MIDI device.");
            return;
        }
        midiDevice = device;
        synchronized (midiControlLock) {
            Arrays.fill(pendingTempoSteps, 0);
            Arrays.fill(relativeTempoSeen, false);
        }
        synchronized (midiOutputLock) {
            midiInput = device.openInputPort(0);
        }
        midiOutput = device.openOutputPort(0);
        if (midiInput == null || midiOutput == null) {
            closeMidi();
            midiStatus.setText("FM-1 MIDI ports are incomplete; connection closed.");
            return;
        }
        activateMidiPorts();
    }

    private void activateMidiPorts() {
        if (midiOutput != null) {
            midiReceiver = new MidiReceiver() {
                @Override
                public void onSend(byte[] data, int offset, int count, long timestamp) {
                    parseMidi(data, offset, count);
                }
            };
            midiOutput.connect(midiReceiver);
        }
        midiStatus.setText("FM-1 DJ controller connected over " + midiTransport
                + " · playlist, transport and cues ready.");
        for (Deck deck : decks) {
            sendState(deck);
            sendWaveform(deck);
            sendHotCueState(deck);
            sendBpmState(deck);
        }
        sendPlaylistState();
    }

    private void parseMidi(byte[] data, int offset, int count) {
        BluetoothHandoffProtocol.ReplyParser parser = handoffReplyParser;
        if (parser != null) {
            BluetoothHandoffProtocol.Reply reply = parser.accept(data, offset, count);
            if (reply != null)
                mainHandler.post(() -> handleHandoffReply(parser, reply));
        }
        int end = offset + count;
        for (int i = offset; i < end;) {
            int status = data[i] & 0xFF;
            // The controller emits MIDI Stop when its brake effect ends, not as a deck command.
            if (status >= 0xF8) {
                i++;
                continue;
            }
            if ((status & 0xF0) == 0x80 || (status & 0xF0) == 0x90 || (status & 0xF0) == 0xB0) {
                if (i + 2 >= end)
                    return;
                int first = data[i + 1] & 0x7F;
                int second = data[i + 2] & 0x7F;
                int type = status & 0xF0;
                int tempoDeck = MidiDeckControl.deckForTempoStepCc(first);
                if (type == 0xB0 && tempoDeck >= 0) {
                    if (second == 1)
                        queueMidiTempoStep(tempoDeck, 1);
                    else if (second == 127)
                        queueMidiTempoStep(tempoDeck, -1);
                } else if (type == 0xB0 && first == MIDI_CC_FM1_HEADPHONE_STATE) {
                    int state = second;
                    mainHandler.post(() -> updateFm1HeadphoneState(state));
                } else if (type == 0xB0 && first == MIDI_CC_FX_GATE) {
                    queueMidiControlChange(first, second);
                } else if (type == 0xB0 && first == MIDI_CC_FX_FILTER) {
                    queueMidiControlChange(first, second);
                } else if (type == 0xB0 && first == MIDI_CC_FX_RESONANCE) {
                    queueMidiControlChange(first, second);
                } else if (type == 0xB0 && first == MIDI_CC_FX_BRAKE) {
                    queueMidiControlChange(first, second);
                } else if (type == 0xB0 && first == MIDI_CC_REC) {
                    recHeld = second >= 64;
                } else if (type == 0xB0 && MidiDeckControl.controlForCc(first) >= 0) {
                    queueMidiControlChange(first, second);
                } else if (type == 0xB0 && first == MIDI_CC_PLAYLIST) {
                    int direction = second >= 64 ? 1 : -1;
                    queuePlaylistScroll(direction);
                } else if (type == 0x90 || type == 0x80) {
                    boolean on = type == 0x90 && second > 0;
                    if (first == MIDI_NOTE_JOG_A_BACK || first == MIDI_NOTE_JOG_A_FORWARD
                            || first == MIDI_NOTE_JOG_B_BACK || first == MIDI_NOTE_JOG_B_FORWARD)
                        handleJogNote(first, on);
                    else
                        handleControllerNote(first, on);
                }
                i += 3;
            } else {
                i++;
            }
        }
    }

    private void queueMidiControlChange(int controller, int value) {
        synchronized (midiControlLock) {
            if (midiOutputStopped)
                return;
            pendingMidiControlChanges.put(controller, value);
            scheduleMidiControlDrainLocked();
        }
    }

    private void queueMidiTempoStep(int deckIndex, int steps) {
        synchronized (midiControlLock) {
            if (midiOutputStopped)
                return;
            relativeTempoSeen[deckIndex] = true;
            pendingTempoSteps[deckIndex] += steps;
            scheduleMidiControlDrainLocked();
        }
    }

    private void scheduleMidiControlDrainLocked() {
        if (midiControlDrainScheduled)
            return;
        midiControlDrainScheduled = true;
        mainHandler.postDelayed(drainMidiControlChangesTask, MIDI_CONTROL_COALESCE_MS);
    }

    private void queuePlaylistScroll(int direction) {
        synchronized (midiControlLock) {
            if (midiOutputStopped)
                return;
            pendingPlaylistScrollSteps += direction;
            pendingPlaylistScrollInput = true;
            if (playlistScrollDrainScheduled)
                return;
            playlistScrollDrainScheduled = true;
            mainHandler.postDelayed(drainPlaylistScrollTask, PLAYLIST_SCROLL_COALESCE_MS);
        }
    }

    private void drainPlaylistScroll() {
        long steps;
        boolean receivedInput;
        synchronized (midiControlLock) {
            steps = pendingPlaylistScrollSteps;
            pendingPlaylistScrollSteps = 0;
            receivedInput = pendingPlaylistScrollInput;
            pendingPlaylistScrollInput = false;
            playlistScrollDrainScheduled = false;
        }
        if (receivedInput && !midiOutputStopped)
            moveLibrarySelection(steps);
    }

    private void drainMidiControlChanges() {
        Map<Integer, Integer> changes;
        int[] tempoSteps;
        boolean[] relativeTempoActive;
        synchronized (midiControlLock) {
            changes = new LinkedHashMap<>(pendingMidiControlChanges);
            pendingMidiControlChanges.clear();
            tempoSteps = Arrays.copyOf(pendingTempoSteps, pendingTempoSteps.length);
            Arrays.fill(pendingTempoSteps, 0);
            relativeTempoActive = Arrays.copyOf(relativeTempoSeen, relativeTempoSeen.length);
            midiControlDrainScheduled = false;
        }
        if (midiOutputStopped)
            return;

        int filter = fxFilter;
        int resonance = fxResonance;
        int brake = fxBrake;
        boolean performanceFxChanged = false;
        boolean[] deckTempoChanged = new boolean[decks.length];
        boolean[] deckFaderChanged = new boolean[decks.length];
        for (Map.Entry<Integer, Integer> change : changes.entrySet()) {
            int controller = change.getKey();
            int value = change.getValue();
            int control = MidiDeckControl.controlForCc(controller);
            if (control >= 0) {
                int deckIndex = MidiDeckControl.deckForControl(control);
                if (MidiDeckControl.isTempoControl(control) && relativeTempoActive[deckIndex])
                    continue;
                if (updateDeckControl(control, value, false)) {
                    if (MidiDeckControl.isTempoControl(control))
                        deckTempoChanged[deckIndex] = true;
                    else
                        deckFaderChanged[deckIndex] = true;
                }
            } else if (controller == MIDI_CC_FX_GATE) {
                updateFxGate(value);
            } else if (controller == MIDI_CC_FX_FILTER) {
                filter = value;
                performanceFxChanged = true;
            } else if (controller == MIDI_CC_FX_RESONANCE) {
                resonance = value;
                performanceFxChanged = true;
            } else if (controller == MIDI_CC_FX_BRAKE) {
                brake = value;
                performanceFxChanged = true;
            }
        }
        if (performanceFxChanged)
            updatePerformanceFx(filter, resonance, brake);
        for (int i = 0; i < tempoSteps.length; i++) {
            if (tempoSteps[i] != 0)
                adjustTempoByEncoderSteps(decks[i], tempoSteps[i]);
        }
        for (int i = 0; i < deckTempoChanged.length; i++) {
            if (deckTempoChanged[i])
                renderDeck(decks[i]);
            else if (deckFaderChanged[i])
                updateFaderLabel(decks[i]);
        }
    }

    private void handleControllerNote(int note, boolean on) {
        if (note < 0 || note >= controllerNotesDown.length)
            return;
        if (on) {
            if (controllerNotesDown[note])
                return;
            controllerNotesDown[note] = true;
        } else {
            controllerNotesDown[note] = false;
        }
        if (cueNoteIndex(note) >= 0) {
            handleCueNote(note, on);
            return;
        }
        if (note >= MIDI_NOTE_FX_FIRST && note < MIDI_NOTE_FX_FIRST + 8) {
            handlePerformancePad(note, on);
            return;
        }
        if (!on)
            return;
        int playDeck = MidiDeckControl.deckForPlayNote(note);
        mainHandler.post(() -> {
            if (note == MIDI_NOTE_OCT_MINUS)
                handleOctButton(0);
            else if (note == MIDI_NOTE_OCT_PLUS)
                handleOctButton(1);
            else if (playDeck >= 0)
                togglePlayback(decks[playDeck]);
            else if (note == MIDI_NOTE_CUE_A)
                toggleCue(decks[0]);
            else if (note == MIDI_NOTE_CUE_B)
                toggleCue(decks[1]);
            else if (note >= MIDI_NOTE_EQ_A_LOW && note <= MIDI_NOTE_EQ_B_HIGH) {
                int deckIndex = note >= MIDI_NOTE_EQ_B_LOW ? 1 : 0;
                int band = note - (deckIndex == 0 ? MIDI_NOTE_EQ_A_LOW : MIDI_NOTE_EQ_B_LOW);
                toggleEq(decks[deckIndex], band);
            }
        });
    }

    private void handleJogNote(int note, boolean on) {
        int deckIndex = note >= MIDI_NOTE_JOG_B_BACK ? 1 : 0;
        int direction = (note == MIDI_NOTE_JOG_A_BACK || note == MIDI_NOTE_JOG_B_BACK) ? -1 : 1;
        mainHandler.post(() -> setNudgeHeld(decks[deckIndex], direction, on, false));
    }

    private void setNudgeHeld(Deck deck, int direction, boolean on, boolean touch) {
            boolean wasDown = direction < 0 ? deck.jogBackwardHeld : deck.jogForwardHeld;
            if (touch) {
                if (direction < 0) deck.touchBackwardHeld = on;
                else deck.touchForwardHeld = on;
            } else {
                if (direction < 0) deck.midiBackwardHeld = on;
                else deck.midiForwardHeld = on;
            }
            deck.jogBackwardHeld = deck.touchBackwardHeld || deck.midiBackwardHeld;
            deck.jogForwardHeld = deck.touchForwardHeld || deck.midiForwardHeld;
            boolean isDown = direction < 0 ? deck.jogBackwardHeld : deck.jogForwardHeld;
            if (isDown == wasDown)
                return;
            boolean held = deck.jogBackwardHeld || deck.jogForwardHeld;
            int nextDirection = deck.jogBackwardHeld == deck.jogForwardHeld
                    ? 0 : deck.jogBackwardHeld ? -1 : 1;
            if (deck.nudgeSeeking) {
                if (held)
                    deck.nudgeDirection = nextDirection;
                else
                    finishNudge(deck);
            } else if (nextDirection != deck.nudgeDirection) {
                if (nextDirection == 0) {
                    finishNudge(deck);
                    return;
                }
                deck.nudgeDirection = nextDirection;
                startNudge(deck);
            }
    }

    private void handleCueNote(int note, boolean on) {
        int index = cueNoteIndex(note);
        if (index < 0)
            return;
        if (on) {
            noteDownAt[index] = SystemClock.elapsedRealtime();
            cueRecordMode[index] = recHeld;
            return;
        }
        if (noteDownAt[index] < 0)
            return;
        noteDownAt[index] = -1;
        int deckIndex = index < 4 ? 0 : index < 8 ? 1 : index == 8 ? 0 : 1;
        int cueIndex = index < 4 ? index : index < 8 ? index - 4 : 4;
        boolean recordCue = cueRecordMode[index];
        cueRecordMode[index] = false;
        mainHandler.post(() -> {
            Deck deck = decks[deckIndex];
            if (deck.uri == null)
                return;
            if (recordCue) {
                storeHotCue(deck, cueIndex);
            } else if (deck.hotCues[cueIndex] >= 0) {
                seekToTime(deck, (int) deck.hotCues[cueIndex]);
            } else {
                setLibraryStatus("Hold REC while pressing a cue pad to write a Serato cue.");
            }
        });
    }

    private int cueNoteIndex(int note) {
        if (note >= HOT_CUE_FIRST_NOTE && note < HOT_CUE_FIRST_NOTE + 4)
            return note - HOT_CUE_FIRST_NOTE;
        if (note >= HOT_CUE_FIRST_NOTE + 4 && note < HOT_CUE_FIRST_NOTE + 8)
            return note - HOT_CUE_FIRST_NOTE;
        if (note == HOT_CUE_FIFTH_A_NOTE)
            return 8;
        if (note == HOT_CUE_FIFTH_B_NOTE)
            return 9;
        return -1;
    }

    private void storeHotCue(Deck deck, int cueIndex) {
        if (deck.uri == null || deck.duration <= 0) {
            setLibraryStatus("Load and prepare a track before writing a cue.");
            return;
        }
        storeLocalHotCue(deck, cueIndex);
        if (!isMp3(deck.trackName)) {
            return;
        }
        Uri trackUri = deck.uri;
        String trackName = deck.trackName;
        int generation = deck.cueMetadataGeneration;
        long[] cues = deck.hotCues.clone();
        setLibraryStatus("Writing C" + (cueIndex + 1) + " to " + trackName + "…");
        cueWorkers.execute(() -> {
            try {
                SeratoCueTags.write(this, trackUri, trackName, cues);
                mainHandler.post(() -> {
                    if (generation != deck.cueMetadataGeneration || !trackUri.equals(deck.uri))
                        return;
                    setLibraryStatus("C" + (cueIndex + 1) + " saved locally and in the MP3's Serato metadata.");
                });
            } catch (IOException | SecurityException exception) {
                mainHandler.post(() -> setLibraryStatus(
                        "Cue saved locally, but Serato metadata could not be written: " + exception.getMessage()));
            }
        });
    }

    private void handlePerformancePad(int note, boolean on) {
        mainHandler.post(() -> {
            if (note < MIDI_NOTE_FX_FIRST + 4) {
                if (on)
                    startBeatRepeat(note);
                else {
                    for (Deck deck : decks)
                        if (deck.beatRepeatNote == note)
                            stopBeatRepeat(deck);
                }
            } else if (note == MIDI_NOTE_FX_FIRST + 6) {
                if (!on)
                    updatePerformanceFx(fxFilter, fxResonance, 127);
            } else if (note == MIDI_NOTE_FX_FIRST + 7) {
                for (Deck deck : decks) {
                    if (on && deck.playing) {
                        if (beginScratch(deck)) {
                            deck.performanceBackspin = true;
                            deck.scratchPlayer.setRate(-playbackRate(deck));
                        }
                    } else if (!on && deck.performanceBackspin) {
                        deck.performanceBackspin = false;
                        finishJog(deck);
                    }
                }
                if (!on)
                    updatePerformanceFx(fxFilter, fxResonance, 127);
            }
        });
    }

    private void startBeatRepeat(int note) {
        int division = note - MIDI_NOTE_FX_FIRST;
        for (Deck deck : decks) {
            stopBeatRepeat(deck);
            if (!deck.playing || !deck.masterReady || deck.masterPlayer == null || deck.trackBpm <= 0)
                continue;
            try {
                int anchor = deck.masterPlayer.getCurrentPosition();
                double beatMs = 60_000.0 / effectiveBpm(deck);
                deck.beatRepeatNote = note;
                deck.beatRepeatLengthMs = Math.max(40,
                        (int) Math.round(beatMs / (2 << division)));
                deck.beatRepeatAnchorMs = anchor;
                deck.beatRepeatStartedAt = SystemClock.elapsedRealtime();
                deck.beatRepeatTask = new Runnable() {
                    @Override
                    public void run() {
                        if (deck.beatRepeatNote != note || !deck.playing || !deck.masterReady)
                            return;
                        try {
                            deck.masterPlayer.seekTo(deck.beatRepeatAnchorMs);
                            if (deck.cueReady && deck.cueMonitor)
                                deck.cuePlayer.seekTo(deck.beatRepeatAnchorMs);
                            mainHandler.postDelayed(this, deck.beatRepeatLengthMs);
                        } catch (IllegalStateException exception) {
                            setLibraryStatus("Beat repeat failed on " + deck.name + ": "
                                    + exception.getMessage());
                            stopBeatRepeat(deck);
                        }
                    }
                };
                mainHandler.postDelayed(deck.beatRepeatTask, deck.beatRepeatLengthMs);
            } catch (IllegalStateException exception) {
                setLibraryStatus("Beat repeat could not start on " + deck.name + ": "
                        + exception.getMessage());
            }
        }
    }

    private void stopBeatRepeat(Deck deck) {
        deck.beatRepeatNote = -1;
        if (deck.beatRepeatTask == null)
            return;
        long now = SystemClock.elapsedRealtime();
        mainHandler.removeCallbacks(deck.beatRepeatTask);
        deck.beatRepeatTask = null;
        if (deck.duration <= 0)
            return;
        long live = deck.beatRepeatAnchorMs + Math.max(0, now - deck.beatRepeatStartedAt);
        int position = (int) (live % deck.duration);
        seekToTime(deck, position);
    }

    private void updateFxGate(int value) {
        fxGate = Math.max(0, Math.min(127, value));
        for (Deck deck : decks) {
            applyDeckVolume(deck);
            if (deck.cuePlayer != null && deck.cueReady)
                deck.cuePlayer.setVolume(cueVolume(deck), cueVolume(deck));
            if (deck.scratchPlayer != null) {
                deck.scratchPlayer.setMasterGain(masterGain(deck));
                deck.scratchPlayer.setCueGain(cueGain(deck));
            }
        }
    }

    private void updatePerformanceFx(int filter, int resonance, int brake) {
        int previousBrake = fxBrake;
        fxFilter = Math.max(0, Math.min(127, filter));
        fxResonance = Math.max(0, Math.min(127, resonance));
        fxBrake = Math.max(0, Math.min(127, brake));
        for (Deck deck : decks) {
            if (previousBrake != fxBrake)
                applyTempo(deck);
            updateEngineEq(deck);
        }
    }

    private boolean updateDeckControl(int control, int value) {
        return updateDeckControl(control, value, true);
    }

    private boolean updateDeckControl(int control, int value, boolean render) {
        int deckIndex = MidiDeckControl.deckForControl(control);
        if (deckIndex < 0)
            return false;
        Deck deck = decks[deckIndex];
        return MidiDeckControl.isTempoControl(control)
                ? updateDeckTempo(deck, value, render)
                : updateDeckFader(deck, value, render);
    }

    private boolean updateDeckTempo(Deck deck, int value, boolean render) {
        if (deck.tempo == value)
            return false;
        deck.tempoSyncLocked = false;
        deck.tempo = value;
        deck.tempoFineOffsetBpm = 0;
        applyTempo(deck);
        sendBpmState(deck);
        if (deck.jogging)
            updateScratchRate(deck);
        if (deck.tempoSlider != null)
            deck.tempoSlider.setProgress(deck.tempo);
        if (render)
            renderDeck(deck);
        return true;
    }

    private boolean updateDeckFader(Deck deck, int value, boolean render) {
        if (deck.fader == value)
            return false;
        deck.fader = value;
        applyDeckVolume(deck);
        if (deck.scratchPlayer != null)
            deck.scratchPlayer.setMasterGain(deck.fader / 127f * MASTER_HEADROOM
                    * deck.gain / 100f * fxGate / 127f);
        if (deck.faderSlider != null)
            deck.faderSlider.setValue(deck.fader);
        if (render)
            updateFaderLabel(deck);
        return true;
    }

    private void updateFaderLabel(Deck deck) {
        if (deck.faderLabel != null)
            deck.faderLabel.setText("FADER " + deck.fader * 100 / 127 + "%");
    }

    private void syncTempo(Deck deck) {
        Deck other = decks[1 - deck.index];
        if (deck.trackBpm <= 0 || other.trackBpm <= 0) {
            setLibraryStatus("Load and analyze both tracks before tempo sync.");
            return;
        }
        other.tempoSyncLocked = false;
        deck.tempoFineOffsetBpm = 0;
        TempoSync.Match match = TempoSync.match(effectiveBpm(other), deck.trackBpm);
        boolean tempoChanged = deck.tempo != match.tempo;
        if (tempoChanged) {
            updateDeckControl(deck.index, match.tempo);
        }
        deck.syncFineRate = match.fineRate;
        deck.tempoFineOffsetBpm = 0;
        deck.tempoSyncLocked = match.withinRange;
        applyTempo(deck);
        sendBpmState(deck);
        renderDeck(deck);
        if (!match.withinRange)
            setLibraryStatus("Tempo sync reached the ±16% range limit; adjust the track manually.");
        else
            setLibraryStatus(deck.name + " tempo-locked to " + other.name + " at "
                    + String.format(Locale.ROOT, "%.1f BPM.", effectiveBpm(other)));
    }

    private void updateTempoSyncLocks() {
        for (Deck deck : decks) {
            if (!deck.tempoSyncLocked)
                continue;
            Deck other = decks[1 - deck.index];
            if (deck.trackBpm <= 0 || other.trackBpm <= 0)
                continue;
            TempoSync.Match match = TempoSync.match(effectiveBpm(other), deck.trackBpm);
            if (deck.tempo == match.tempo
                    && Math.abs(deck.syncFineRate - match.fineRate) < 0.000001
                    && Math.abs(deck.tempoFineOffsetBpm) < 0.000001)
                continue;
            deck.tempo = match.tempo;
            deck.syncFineRate = match.fineRate;
            deck.tempoFineOffsetBpm = 0;
            applyTempo(deck);
            sendBpmState(deck);
            if (deck.tempoSlider != null)
                deck.tempoSlider.setProgress(deck.tempo);
            if (deck.jogging)
                updateScratchRate(deck);
            renderDeck(deck);
        }
    }

    private double effectiveBpm(Deck deck) {
        return deck.trackBpm * tempoRate(deck);
    }

    private void activateHotCue(Deck deck, int cueIndex) {
        if (deck.uri == null) {
            setLibraryStatus("Load a track before using hot cues.");
            return;
        }
        if (deck.hotCues[cueIndex] < 0) {
            storeLocalHotCue(deck, cueIndex);
        } else {
            seekToTime(deck, (int) deck.hotCues[cueIndex]);
        }
    }

    private void storeLocalHotCue(Deck deck, int cueIndex) {
        if (deck.uri == null || deck.duration <= 0) {
            setLibraryStatus("Load and prepare a track before setting a cue.");
            return;
        }
        deck.hotCues[cueIndex] = controllerPosition(deck);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong("cue:" + deck.uri + ":" + cueIndex, deck.hotCues[cueIndex]).apply();
        sendHotCueState(deck);
        renderDeck(deck);
        for (Deck other : decks) {
            if (other != deck && deck.uri.equals(other.uri)) {
                other.hotCues[cueIndex] = deck.hotCues[cueIndex];
                sendHotCueState(other);
                renderDeck(other);
            }
        }
        setLibraryStatus("C" + (cueIndex + 1) + " saved for " + deck.trackName + ".");
    }

    private void sendState(Deck deck) {
        int playbackPosition = controllerPosition(deck);
        int position = deck.duration > 0
                ? (int) Math.max(0, Math.min(127, playbackPosition * 127L / deck.duration)) : 0;
        int position14 = deck.duration > 0
                ? (int) Math.max(0, Math.min(0x3FFFL,
                        playbackPosition * 0x3FFFL / deck.duration))
                : 0;
        int eqMask = 0;
        for (int i = 0; i < deck.eqKills.length; i++)
            if (deck.eqKills[i])
                eqMask |= 1 << i;
        sendSysEx(new byte[] {(byte) 0xF0, 0x7D, 0x46, 0x4C, 0x71,
                (byte) deck.index, (byte) position, (byte) (deck.playing ? 1 : 0),
                (byte) (deck.cueMonitor ? 1 : 0),
                (byte) (position14 & 0x7F), (byte) ((position14 >> 7) & 0x7F),
                (byte) eqMask, (byte) 0xF7});
        if (SystemClock.elapsedRealtime() - deck.lastWaveformSentAt
                >= FM1_WAVEFORM_SEND_INTERVAL_MS)
            sendWaveform(deck);
    }

    private int controllerPosition(Deck deck) {
        return deck.waveformView == null ? deck.position : deck.waveformView.currentPositionMs();
    }

    private void sendBpmState(Deck deck) {
        int tenths = deck.trackBpm > 0
                ? (int) Math.round(effectiveBpm(deck) * 10) : 0;
        tenths = Math.max(0, Math.min(0x3FFF, tenths));
        sendSysEx(new byte[] {(byte) 0xF0, 0x7D, 0x46, 0x4C, 0x75,
                (byte) deck.index, (byte) (tenths & 0x7F),
                (byte) ((tenths >> 7) & 0x7F), (byte) 0xF7});
    }

    private void sendLevelState(Deck deck) {
        sendSysEx(new byte[] {(byte) 0xF0, 0x7D, 0x46, 0x4C, 0x76,
                (byte) deck.index, (byte) Math.max(0, Math.min(127, deck.audioLevel)),
                (byte) 0xF7});
    }

    private void sendWaveform(Deck deck) {
        byte[] message = new byte[WAVE_BINS + 13];
        double durationMs = Math.max(1, deck.duration);
        double viewFraction = deck.duration > 0
                ? Math.min(1, waveformWindowLengthMs(deck) / durationMs) : 1;
        double windowFraction = Math.min(1, viewFraction
                * WAVEFORM_PACKET_BEATS / (double) WAVEFORM_BEATS_VISIBLE);
        double center = deck.duration > 0 ? controllerPosition(deck) / durationMs : 0;
        double start = Math.max(0, Math.min(1 - windowFraction, center - windowFraction / 2));
        int start14 = (int) Math.round(start * 0x3FFF);
        int width14 = Math.max(1, (int) Math.round(windowFraction * 0x3FFF));
        int viewWidth14 = Math.max(1, (int) Math.round(viewFraction * 0x3FFF));
        message[0] = (byte) 0xF0;
        message[1] = 0x7D;
        message[2] = 0x46;
        message[3] = 0x4C;
        message[4] = 0x72;
        message[5] = (byte) deck.index;
        message[6] = (byte) (start14 & 0x7F);
        message[7] = (byte) ((start14 >> 7) & 0x7F);
        message[8] = (byte) (width14 & 0x7F);
        message[9] = (byte) ((width14 >> 7) & 0x7F);
        int[] detail = deck.detailWaveform;
        int firstDetail = (int) Math.min(detail.length - 1L,
                (long) start14 * detail.length / 0x3FFF);
        int visibleDetails = Math.max(1, (int) ((long) width14 * detail.length / 0x3FFF));
        for (int i = 0; i < WAVE_BINS; i++) {
            int first = Math.min(detail.length - 1,
                    firstDetail + (int) ((long) i * visibleDetails / WAVE_BINS));
            int last = Math.min(detail.length,
                    firstDetail + (int) ((long) (i + 1) * visibleDetails / WAVE_BINS));
            if (last <= first)
                last = Math.min(detail.length, first + 1);
            int peak = 0;
            for (int j = first; j < last; j++)
                peak = Math.max(peak, detail[j]);
            message[10 + i] = (byte) Math.max(0, Math.min(127, peak));
        }
        message[10 + WAVE_BINS] = (byte) (viewWidth14 & 0x7F);
        message[11 + WAVE_BINS] = (byte) ((viewWidth14 >> 7) & 0x7F);
        message[message.length - 1] = (byte) 0xF7;
        sendSysEx(message);
        deck.lastWaveformSentAt = SystemClock.elapsedRealtime();
    }

    private void sendHotCueState(Deck deck) {
        byte[] message = new byte[12];
        message[0] = (byte) 0xF0;
        message[1] = 0x7D;
        message[2] = 0x46;
        message[3] = 0x4C;
        message[4] = 0x73;
        message[5] = (byte) deck.index;
        for (int i = 0; i < deck.hotCues.length; i++) {
            long cue = deck.hotCues[i];
            int position = cue >= 0 && deck.duration > 0
                    ? (int) Math.max(0, Math.min(126, cue * 126L / deck.duration)) : 127;
            message[6 + i] = (byte) position;
        }
        message[11] = (byte) 0xF7;
        sendSysEx(message);
    }

    private void sendSysEx(byte[] message) {
        synchronized (midiOutputLock) {
            if (midiInput == null || midiOutputStopped)
                return;
            midiOutbox.offer(message);
            if (midiOutputDrainScheduled)
                return;
            midiOutputDrainScheduled = true;
            midiOutputWorker.execute(this::drainMidiOutput);
        }
    }

    private void drainMidiOutput() {
        while (true) {
            byte[] message;
            synchronized (midiOutputLock) {
                message = midiOutbox.poll();
                if (message == null) {
                    midiOutputDrainScheduled = false;
                    return;
                }
            }
            MidiInputPort output = midiInput;
            if (output == null)
                continue;
            try {
                output.send(message, 0, message.length);
            } catch (IOException exception) {
                synchronized (midiOutputLock) {
                    if (midiInput != output)
                        continue;
                    midiOutbox.clear();
                    midiOutputDrainScheduled = false;
                }
                mainHandler.post(() -> {
                    if (midiStatus != null && midiInput == output)
                        midiStatus.setText("FM-1 MIDI write failed: " + exception.getMessage());
                });
                return;
            }
        }
    }

    private void renderDeck(Deck deck) {
        if (deck.heading == null)
            return;
        deck.heading.setText(deck.name + " — " + (deck.trackName == null ? "no track loaded" : deck.trackName));
        updateWaveformView(deck);
        deck.controls.setText(deck.trackBpm > 0
                ? String.format(Locale.ROOT, "%.1f BPM", effectiveBpm(deck))
                : (deck.trackName == null ? "BPM —" : "PREPARING TRACK…"));
        deck.info.setText(String.format(Locale.ROOT, "Cues %s · %s · %s · %s · %s",
                cueText(deck, 0), cueText(deck, 1), cueText(deck, 2),
                cueText(deck, 3), cueText(deck, 4)));
        if (deck.vinylView != null)
            deck.vinylView.setSpinning(deck.playing);
        if (deck.playButton != null)
            deck.playButton.setText(deck.playing ? "PAUSE" : "PLAY");
        if (deck.cueButton != null)
            deck.cueButton.setText(deck.cueMonitor ? "CUE ON" : "CUE OFF");
        if (deck.cueButton != null)
            deck.cueButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    deck.cueMonitor ? 0xFF42D99A : 0xFF536574));
        if (deck.halfBpmButton != null)
            deck.halfBpmButton.setText(deck.bpmCorrection == 0.5 ? "HALF BPM ✓" : "HALF BPM");
        if (deck.doubleBpmButton != null)
            deck.doubleBpmButton.setText(deck.bpmCorrection == 2 ? "DOUBLE BPM ✓" : "DOUBLE BPM");
        if (deck.tempoSlider != null)
            deck.tempoSlider.setProgress(deck.tempo);
        if (deck.faderSlider != null)
            deck.faderSlider.setValue(deck.fader);
        if (deck.tempoLabel != null)
            deck.tempoLabel.setText(String.format(Locale.ROOT, "TEMPO %+.1f%%",
                    (tempoRate(deck) - 1) * 100));
        if (deck.faderLabel != null)
            deck.faderLabel.setText("FADER " + deck.fader * 100 / 127 + "%");
        if (deck.gainLabel != null) {
            String gain = deck.gain == 0 ? "-INF dB"
                    : String.format(Locale.ROOT, "%+.1f dB", 20 * Math.log10(deck.gain / 100.0));
            deck.gainLabel.setText("TRACK GAIN " + gain + " · " + deck.gain + "%");
        }
        for (int i = 0; i < deck.cueButtons.length; i++) {
            deck.cueButtons[i].setText("C" + (i + 1)
                    + (deck.hotCues[i] < 0 ? "" : " •"));
        }
        String[] eqNames = {"LOW", "MID", "HIGH"};
        for (int i = 0; i < deck.eqButtons.length; i++) {
            deck.eqButtons[i].setText(eqNames[i]);
            deck.eqButtons[i].setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    deck.eqKills[deck.eqButtonBands[i]] ? 0xFFE4484F : 0xFF536574));
        }
        String master = deck.masterRouteReady && masterDevice != null
                ? deviceName(masterDevice) : "Android route unconfirmed/muted";
        String cue = deck.cueMonitor
                ? (deck.cueRouteReady ? "FM-1 headphones" : "FM-1 cue waiting") : "cue off";
        deck.route.setText("Master: " + master + " · " + cue);
    }

    private void renderTransportState(Deck deck) {
        if (deck.playButton != null)
            deck.playButton.setText(deck.playing ? "PAUSE" : "PLAY");
        if (deck.vinylView != null)
            deck.vinylView.setSpinning(deck.playing);
        updateWaveformPlayback(deck);
    }

    private String cueText(Deck deck, int index) {
        return deck.hotCues[index] < 0 ? "—" : String.format(Locale.ROOT, "%.1fs", deck.hotCues[index] / 1000f);
    }

    private void loadHotCues(Deck deck) {
        String prefix = "cue:" + deck.uri + ":";
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        for (int i = 0; i < deck.hotCues.length; i++)
            deck.hotCues[i] = prefs.getLong(prefix + i, -1);
    }

    private boolean isMp3(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".mp3");
    }

    private String queryName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst())
                return cursor.getString(0);
        }
        return uri.getLastPathSegment() == null ? "Audio track" : uri.getLastPathSegment();
    }

    private void loadMixerSettings() {
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        headphoneVolume = Math.max(0, Math.min(100, prefs.getInt("headphone-volume", 100)));
        for (int track = 0; track < decks.length; track++)
            for (int band = 0; band < MIXER_EQ_NAMES.length; band++) {
                int legacyValue = prefs.getInt("mixer-eq-" + MIXER_EQ_NAMES[band], 50);
                mixerEqValues[track][band] = Math.max(0, Math.min(100,
                        prefs.getInt(mixerEqPreferenceKey(track, band), legacyValue)));
            }
    }

    private String mixerEqPreferenceKey(int track, int band) {
        return "mixer-eq-" + (track == 0 ? "a" : "b") + "-" + MIXER_EQ_NAMES[band];
    }

    private void loadLibrary() {
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        for (LibraryPane pane : libraryPanes) {
            String key = libraryKey(pane);
            String encoded = prefs.getString(key, null);
            if (encoded == null && pane.deckIndex == 0)
                encoded = prefs.getString("library", "[]");
            try {
                JSONArray tracks = new JSONArray(encoded == null ? "[]" : encoded);
                for (int i = 0; i < tracks.length(); i++) {
                    JSONObject item = tracks.getJSONObject(i);
                    pane.tracks.add(new LibraryTrack(
                            Uri.parse(item.getString("uri")), item.getString("name")));
                }
            } catch (JSONException exception) {
                setLibraryStatus("Saved playlist " + (pane.deckIndex + 1)
                        + " could not be read: " + exception.getMessage());
            }
            String folder = prefs.getString(folderTreeKey(pane), "");
            if (folder.isEmpty() && pane.deckIndex == 0) {
                folder = prefs.getString("saved-playlist-tree", "");
                if (!folder.isEmpty())
                    prefs.edit().putString(folderTreeKey(pane), folder)
                            .putInt(folderAccessKey(pane),
                                    prefs.getInt("saved-playlist-access", Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            .apply();
            }
            if (!folder.isEmpty())
                pane.savedFolderUri = Uri.parse(folder);
            pane.selection = Math.max(0, prefs.getInt(selectionKey(pane), 0));
        }
        activePlaylistPane = Math.max(0, Math.min(1, prefs.getInt("active-playlist-pane", 0)));
        for (LibraryPane pane : libraryPanes)
            if (pane.savedFolderUri != null && "content".equals(pane.savedFolderUri.getScheme())
                    && !rememberFolder(pane.savedFolderUri))
                setLibraryStatus("Could not save an existing folder in the folder library.");
        for (LibraryPane pane : libraryPanes)
            pane.selection = pane.tracks.isEmpty() ? 0
                    : Math.min(pane.selection, pane.tracks.size() - 1);
        rebuildCombinedLibrary();
    }

    private void saveLibrary() {
        android.content.SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        try {
            for (LibraryPane pane : libraryPanes) {
                JSONArray tracks = new JSONArray();
                for (LibraryTrack track : pane.tracks) {
                    JSONObject item = new JSONObject();
                    item.put("uri", track.uri.toString());
                    item.put("name", track.name);
                    tracks.put(item);
                }
                editor.putString(libraryKey(pane), tracks.toString());
                editor.putInt(selectionKey(pane), pane.selection);
            }
        } catch (JSONException exception) {
            setLibraryStatus("Playlists could not be saved: " + exception.getMessage());
            return;
        }
        editor.putInt("active-playlist-pane", activePlaylistPane)
                .remove("library")
                .remove("saved-playlist-tree")
                .remove("saved-playlist-access")
                .apply();
    }

    private String libraryKey(LibraryPane pane) {
        return pane.deckIndex == 0 ? "library-a" : "library-b";
    }

    private String selectionKey(LibraryPane pane) {
        return pane.deckIndex == 0 ? "playlist-selection-a" : "playlist-selection-b";
    }

    private void releaseDeck(Deck deck) {
        deck.playerGeneration++;
        deck.masterTransportRevision++;
        deck.cueTransportRevision++;
        deck.tempoSyncLocked = false;
        decks[1 - deck.index].tempoSyncLocked = false;
        synchronized (deck.gainLock) {
            deck.hasPendingMasterVolume = false;
        }
        releaseLevelVisualizer(deck);
        deck.audioLevel = 0;
        if (deckMeters[deck.index] != null)
            deckMeters[deck.index].setLevel(0);
        for (int i = 0; i < deck.eqFadeTasks.length; i++) {
            if (deck.eqFadeTasks[i] != null)
                mainHandler.removeCallbacks(deck.eqFadeTasks[i]);
            deck.eqFadeTasks[i] = null;
            deck.eqKillAmounts[i] = deck.eqKills[i] ? 1f : 0f;
        }
        if (deck.beatRepeatTask != null) {
            mainHandler.removeCallbacks(deck.beatRepeatTask);
            deck.beatRepeatTask = null;
        }
        deck.beatRepeatNote = -1;
        if (deck.jogTask != null)
            mainHandler.removeCallbacks(deck.jogTask);
        deck.jogTask = null;
        if (deck.nudgeTask != null)
            mainHandler.removeCallbacks(deck.nudgeTask);
        deck.nudgeTask = null;
        deck.nudgeDirection = 0;
        deck.nudgeSeeking = false;
        deck.syncFineRate = 1;
        deck.tempoFineOffsetBpm = 0;
        deck.masterAppliedRate = 1;
        deck.cueAppliedRate = 1;
        if (deck.scratchPlayer != null)
            deck.scratchPlayer.close();
        deck.scratchPlayer = null;
        deck.jogging = false;
        deck.jogDirection = 0;
        deck.jogBackwardHeld = false;
        deck.jogForwardHeld = false;
        if (deck.vinylView != null)
            deck.vinylView.setJog(0, 1);
        synchronized (deck.playerLock) {
            releasePlayer(deck.masterPlayer);
            deck.masterPlayer = null;
            deck.masterReady = false;
            deck.masterRouteReady = false;
            releaseCuePlayer(deck);
        }
        deck.pcmFile = null;
        deck.pcmSampleRate = 0;
        deck.pcmChannels = 0;
        deck.pcmFrameCount = 0;
        deck.pcmPreparationInProgress = false;
        deck.pcmWaiters.clear();
        deck.detailWaveform = new int[ANALYSIS_BINS];
    }

    private void releaseCuePlayer(Deck deck) {
        synchronized (deck.playerLock) {
            releasePlayer(deck.cuePlayer);
            deck.cuePlayer = null;
            deck.cueReady = false;
            deck.cueRouteReady = false;
        }
    }

    private void releasePlayer(EnginePlayer player) {
        if (player != null)
            player.release();
    }

    private void closeMidi() {
        midiOpenGeneration++;
        Arrays.fill(controllerNotesDown, false);
        recHeld = false;
        for (Deck deck : decks)
            cancelNudge(deck);
        MidiInputPort input;
        synchronized (midiOutputLock) {
            input = midiInput;
            midiInput = null;
            midiOutbox.clear();
        }
        if (midiOutput != null) {
            try {
                midiOutput.close();
            } catch (IOException exception) {
                if (midiStatus != null)
                    midiStatus.setText("Could not close the FM-1 MIDI output: " + exception.getMessage());
            }
        }
        if (input != null) {
            try {
                input.close();
            } catch (IOException exception) {
                if (midiStatus != null)
                    midiStatus.setText("Could not close the FM-1 MIDI input: " + exception.getMessage());
            }
        }
        if (midiDevice != null) {
            try {
                midiDevice.close();
            } catch (IOException exception) {
                if (midiStatus != null)
                    midiStatus.setText("Could not close the FM-1 MIDI device: " + exception.getMessage());
            }
        }
        midiOutput = null;
        midiDevice = null;
    }

    private void setLibraryStatus(String message) {
        for (LibraryPane pane : libraryPanes)
            setPaneStatus(pane, message);
    }

    private void setPaneStatus(LibraryPane pane, String message) {
        if (pane.status != null)
            pane.status.setText(message);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String value) {
        Button view = new Button(this);
        view.setText(value);
        view.setTextSize(12);
        view.setMinWidth(0);
        view.setPadding(dp(2), dp(2), dp(2), dp(2));
        return view;
    }

    private LinearLayout.LayoutParams margin(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class LibraryPane {
        final int deckIndex;
        final List<LibraryTrack> tracks = new ArrayList<>();
        final Map<String, Button> analysisButtons = new HashMap<>();
        final Button[] browserFilters = new Button[3];
        int selection;
        int browserFilter;
        int importGeneration;
        boolean analyzeAllRunning;
        int analyzeAllTotal;
        int analyzeAllCompleted;
        int analyzeAllAnalyzed;
        int analyzeAllFailed;
        Uri savedFolderUri;
        LinearLayout rows;
        EditText search;
        TextView status;
        TextView summary;
        TextView savedPlaylistLabel;
        Button analyzeAllButton;

        LibraryPane(int deckIndex) {
            this.deckIndex = deckIndex;
        }
    }

    private final class Deck {
        final int index;
        final String name;
        final Object playerLock = new Object();
        final Object gainLock = new Object();
        final Object meterLock = new Object();
        final long[] hotCues = {-1, -1, -1, -1, -1};
        Uri uri;
        String trackName;
        int[] waveform = new int[UI_WAVE_BINS];
        int[] detailWaveform = new int[ANALYSIS_BINS];
        int position;
        int duration;
        int tempo = 64;
        int fader = 127;
        int gain = 100;
        double trackBpm;
        double detectedBpm;
        BeatGrid beatGrid;
        double bpmCorrection = 1;
        double syncFineRate = 1;
        double tempoFineOffsetBpm;
        boolean tempoSyncLocked;
        float masterAppliedRate = 1;
        float cueAppliedRate = 1;
        final boolean[] eqKills = new boolean[3];
        final float[] eqKillAmounts = new float[3];
        final Runnable[] eqFadeTasks = new Runnable[3];
        final int[] eqButtonBands = {0, 1, 2};
        int jogDirection;
        boolean playing;
        boolean playRequested;
        boolean cueMonitor;
        boolean performanceBackspin;
        boolean jogging;
        boolean jogWasPlaying;
        boolean jogBackwardHeld;
        boolean jogForwardHeld;
        boolean touchBackwardHeld;
        boolean touchForwardHeld;
        boolean midiBackwardHeld;
        boolean midiForwardHeld;
        boolean jogTouchControlled;
        long jogStartedAt;
        double jogSpeed;
        int nudgeDirection;
        boolean nudgeSeeking;
        Runnable nudgeTask;
        File pcmFile;
        int pcmSampleRate;
        int pcmChannels;
        long pcmFrameCount;
        boolean pcmPreparationInProgress;
        final List<Runnable> pcmWaiters = new ArrayList<>();
        PcmScratchPlayer scratchPlayer;
        long lastWaveformSentAt;
        long lastLevelSentAt;
        int audioLevel;
        int pendingMeterLevel;
        boolean meterUpdateScheduled;
        Runnable meterUpdateTask;
        boolean masterReady;
        boolean cueReady;
        boolean warpRateUnsupported;
        boolean masterRouteReady;
        boolean cueRouteReady;
        long lastMasterRouteAttempt;
        long lastCueRouteAttempt;
        volatile int waveformGeneration;
        int cueMetadataGeneration;
        volatile EnginePlayer masterPlayer;
        volatile EnginePlayer cuePlayer;
        volatile int playerGeneration;
        volatile int masterTransportRevision;
        volatile int cueTransportRevision;
        EnginePlayer pendingMasterVolumePlayer;
        float pendingMasterVolume;
        int pendingMasterVolumeGeneration;
        boolean hasPendingMasterVolume;
        boolean masterVolumeDrainScheduled;
        Runnable levelMeterTicker;
        Runnable jogTask;
        Runnable beatRepeatTask;
        int beatRepeatNote = -1;
        int beatRepeatAnchorMs;
        int beatRepeatLengthMs;
        long beatRepeatStartedAt;
        TextView heading;
        TextView info;
        TextView controls;
        TextView route;
        TextView tempoLabel;
        TextView faderLabel;
        TextView gainLabel;
        Button playButton;
        Button cueButton;
        Button halfBpmButton;
        Button doubleBpmButton;
        Button syncButton;
        Button keyLockButton;
        Button[] cueButtons;
        Button[] eqButtons;
        SeekBar tempoSlider;
        VerticalFaderView faderSlider;
        SeekBar gainSlider;
        VerticalWaveformView waveformView;
        VerticalWaveformView overviewView;
        VinylView vinylView;

        Deck(int index) {
            this.index = index;
            this.name = index == 0 ? "DECK A" : "DECK B";
        }
    }

    private static final class BpmScanResult {
        final double bpm;
        final BeatGrid beatGrid;
        final BeatGrid dynamicBeatGrid;
        final String message;
        final boolean waveformSaved;

        BpmScanResult(double bpm, BeatGrid beatGrid, String message, boolean waveformSaved) {
            this(bpm, beatGrid, null, message, waveformSaved);
        }

        BpmScanResult(double bpm, BeatGrid beatGrid, BeatGrid dynamicBeatGrid,
                String message, boolean waveformSaved) {
            this.bpm = bpm;
            this.beatGrid = beatGrid;
            this.dynamicBeatGrid = dynamicBeatGrid;
            this.message = message;
            this.waveformSaved = waveformSaved;
        }
    }

    private static final class BpmAnalysisJob {
        final LibraryTrack track;
        final boolean batch;
        final int paneIndex;

        BpmAnalysisJob(LibraryTrack track, boolean batch, int paneIndex) {
            this.track = track;
            this.batch = batch;
            this.paneIndex = paneIndex;
        }
    }

    private static final class LibraryTrack {
        final Uri uri;
        final String name;

        LibraryTrack(Uri uri, String name) {
            this.uri = uri;
            this.name = name;
        }
    }
}
