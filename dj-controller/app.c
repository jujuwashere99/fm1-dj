/* SPDX-License-Identifier: MPL-2.0 */
#include "ble_sysex.h"
#ifdef PLAT_HOST
#include <string.h>
#endif

enum {
    DJ_DECKS = 2, DJ_CUES = 5, DJ_WAVE_BINS = 120, DJ_KNOBS = 4,
    DJ_PLAYLIST_ROWS = 7, DJ_PLAYLIST_NAME = 25
};

#define DJ_WAVE_START_MAX 0x3FFFu
#define DJ_TRANSPORT_DRAW_INTERVAL_MS 16u
#define DJ_RGB565(r, g, b) ((uint16_t)((((r) >> 3) << 11) | (((g) >> 2) << 5) | ((b) >> 3)))
#define DJ_METER_GREEN DJ_RGB565(75, 220, 135)
#define DJ_METER_ORANGE DJ_RGB565(255, 170, 55)
#define DJ_METER_RED DJ_RGB565(255, 65, 75)
#define DJ_DECK_A_WAVE_COLOR 0xF800u
#define DJ_DECK_B_WAVE_COLOR 0x001Fu
#define DJ_GLOBAL_HOLD_MS 350u
#define DJ_GLOBAL_DOUBLE_MS 300u
#define DJ_MIDI_CLOCK_TIMEOUT_T24 12000000u
#define DJ_MIDI_CLOCK_PHASE_MAX 6000000u
#define DJ_CC_HEADPHONE_STATE 26u
#define DJ_CC_TEMPO_STEP_A 104u
#define DJ_CC_TEMPO_STEP_B 105u

static const uint8_t cue_buttons[DJ_DECKS * DJ_CUES] = {
    B_FX, B_SEL, B_ENV, B_LFO, B_EDIT,
    B_HOME, B_SAVE, B_ARP, B_SEQ, B_PLAY
};
static const uint8_t cue_notes[DJ_DECKS * DJ_CUES] = {36, 37, 38, 39, 48, 40, 41, 42, 43, 49};
static const uint8_t keyboard_keys[] = {1, 3, 8, 17, 22, 25, 0, 2, 4, 6, 21, 23, 24, 26};
static const uint8_t keyboard_notes[] = {52, 53, 54, 55, 56, 57, 46, 59, 60, 61, 62, 63, 64, 47};
static const uint8_t eq_keys[DJ_DECKS][3] = {{2, 4, 6}, {21, 23, 24}};
static const uint8_t knob_encoders[DJ_KNOBS] = {EN_K1, EN_K2, EN_K3, EN_K4};
static const uint8_t knob_ccs[DJ_KNOBS] = {20, 21, 22, 23};
static const char *const knob_names[DJ_KNOBS] = {"BPM A", "BPM B", "FADER A", "FADER B"};
static const char *const cue_names[DJ_DECKS][DJ_CUES] = {
    {"FX", "SEL", "ENV", "LFO", "EDIT"},
    {"HOME", "SAVE", "ARP", "SEQ", "PLAY"}
};
static const uint8_t fx_notes[8] = {80, 81, 82, 83, 84, 85, 86, 87};

static uint8_t deck_position[DJ_DECKS];
static uint16_t deck_position14[DJ_DECKS];
static int32_t deck_position_rate_q16[DJ_DECKS];
static uint32_t deck_position_updated_ms[DJ_DECKS];
static uint8_t deck_playing[DJ_DECKS];
static uint8_t deck_headphone_cue[DJ_DECKS];
static uint8_t deck_eq_killed[DJ_DECKS];
static uint8_t deck_level[DJ_DECKS];
static uint8_t deck_wave[DJ_DECKS][DJ_WAVE_BINS];
static uint16_t deck_wave_start[DJ_DECKS];
static uint16_t deck_wave_width[DJ_DECKS] = {DJ_WAVE_START_MAX, DJ_WAVE_START_MAX};
static uint16_t deck_wave_view_width[DJ_DECKS];
static uint8_t deck_cues[DJ_DECKS][DJ_CUES];
static uint16_t deck_bpm_tenths[DJ_DECKS];
static uint8_t knob_value[DJ_KNOBS] = {64, 64, 127, 127};
static volatile uint8_t fx_knob[DJ_KNOBS] = {0, 64, 0, 64};
static uint16_t playlist_selected;
static uint16_t playlist_total;
static uint16_t playlist_start;
static uint8_t playlist_entry_count;
static uint8_t playlist_open;
static uint8_t playlist_deck;
static uint8_t bluetooth_menu;
static uint8_t bluetooth_exit_global;
static int bluetooth_last_state = -1;
static int bluetooth_last_link = -1;
static struct dj_ble_sysex bluetooth_sysex;
static uint16_t bluetooth_handoff_token;
static uint32_t bluetooth_handoff_started;
static uint8_t bluetooth_handoff_active;
static char playlist_names[DJ_PLAYLIST_ROWS][DJ_PLAYLIST_NAME];
static uint32_t buttons;
static uint32_t keys;
static volatile uint32_t fx_pad_held;
static uint32_t fx_pad_mode_mask;
static uint8_t redraw;
static uint8_t screen_drawn;
static uint8_t usb_was_alive;
static volatile uint8_t perf_mode;
static uint8_t perf_latched;
static uint8_t global_down;
static uint8_t global_was_latched;
static uint8_t global_tap_pending;
static uint8_t rec_down;
static int headphone_state = -2;
static uint32_t headphone_report_ms;
static uint32_t global_down_ms;
static uint32_t global_tap_ms;
static uint32_t last_fx_draw_ms;
static uint32_t last_transport_draw_ms;
static uint32_t last_screen_draw_ms;
static uint32_t parameter_until_ms;
static uint8_t parameter_index = 0xFFu;
static volatile uint32_t last_external_clock_t24;
static volatile uint32_t clock_ticks;
static uint32_t internal_clock_phase;
static volatile uint32_t lfo_phase;
static uint16_t scatter_lfsr = 0xACE1u;
static uint32_t brake_start_tick;
static uint32_t brake_duration_ticks;
static volatile uint8_t brake_active;
static volatile uint8_t backspin_active;

static void midi_send(uint8_t cin, uint8_t status, uint8_t data1, uint8_t data2)
{
    uint32_t packet = (uint32_t)cin | ((uint32_t)status << 8) |
                      ((uint32_t)data1 << 16) | ((uint32_t)data2 << 24);
    plat_midi_send(packet, TO_USB | TO_BLE);
}

static void midi_pulse(uint8_t note)
{
    midi_send(0x09u, 0x90u, note, 127u);
    midi_send(0x08u, 0x80u, note, 0u);
}

static uint8_t transport_status(void)
{
    return (uint8_t)((plat_usb_alive() ? 1u : 0u) | (plat_ble_connected() ? 2u : 0u));
}

static void set_filter(uint8_t value)
{
    midi_send(0x0Bu, 0xB0u, 74u, value);
}

static void fx_reset(void)
{
    for (uint32_t i = 0; i < 8u; i++) {
        if (fx_pad_held & (1u << i))
            midi_send(0x08u, 0x80u, fx_notes[i], 0u);
    }
    fx_pad_held = 0;
    midi_send(0x0Bu, 0xB0u, 7u, 127u);
    if (!fx_knob[0])
        set_filter(64u);
    midi_send(0x0Bu, 0xB0u, 71u, 0u);
    midi_send(0x0Bu, 0xB0u, 76u, 0u);
    brake_active = 0;
    backspin_active = 0;
}

static void set_perf_mode(uint8_t enabled)
{
    enabled = enabled != 0;
    if (perf_mode == enabled)
        return;
    perf_mode = enabled;
    if (!enabled)
        fx_reset();
    else {
        lfo_phase = 0;
        if (!fx_knob[0])
            set_filter(64u);
    }
    redraw = 1;
}

static uint16_t current_clock_bpm_tenths(void)
{
    if (deck_bpm_tenths[0])
        return deck_bpm_tenths[0];
    if (deck_bpm_tenths[1])
        return deck_bpm_tenths[1];
    return 1200u;
}

static void scatter_step(void)
{
    uint32_t step = (clock_ticks / 6u) & 15u;
    uint32_t density = fx_knob[2];
    scatter_lfsr = (uint16_t)((scatter_lfsr >> 1) ^
            (-(int16_t)(scatter_lfsr & 1u) & 0xB400u));
    uint32_t threshold = 12u + density * 108u / 127u;
    uint8_t gate = (uint8_t)((scatter_lfsr & 0x7Fu) < threshold);
    midi_send(0x0Bu, 0xB0u, 7u, gate ? 0u : 127u);
    if (gate) {
        uint8_t note = (uint8_t)(88u + step);
        midi_pulse(note);
        set_filter((uint8_t)((step * 8u + density) & 0x7Fu));
    } else {
        set_filter(64u);
    }
}

static void clock_tick(void)
{
    clock_ticks++;
    if (fx_knob[0]) {
        uint32_t cycle_x16 = 384u - (uint32_t)fx_knob[0] * 360u / 127u;
        lfo_phase += 16u;
        if (lfo_phase >= cycle_x16)
            lfo_phase %= cycle_x16;
        uint32_t phase = lfo_phase * 16u / cycle_x16;
        uint32_t triangle = phase < 8u ? phase * 32u : (16u - phase) * 32u;
        set_filter((uint8_t)(triangle > 127u ? 127u : triangle));
    }

    if ((clock_ticks % 6u) == 0u) {
        if (perf_mode && (fx_pad_held & ((1u << 4) | (1u << 5))))
            scatter_step();
        if (perf_mode && backspin_active) {
            uint32_t progress = clock_ticks - brake_start_tick;
            uint32_t amount = progress >= 12u ? 127u : progress * 127u / 12u;
            midi_send(0x0Bu, 0xB0u, 76u, (uint8_t)amount);
            midi_send(0x0Bu, 0xB0u, 7u, (uint8_t)(127u - amount));
            if (progress >= 12u)
                backspin_active = 0;
        }
    }

    if (perf_mode && brake_active) {
        uint32_t elapsed = clock_ticks - brake_start_tick;
        uint32_t duration = brake_duration_ticks ? brake_duration_ticks : 1u;
        uint32_t linear = elapsed >= duration ? 0u :
                (duration - elapsed) * 127u / duration;
        uint32_t remaining = linear * linear / 127u;
        midi_send(0x0Bu, 0xB0u, 76u, (uint8_t)remaining);
        if (elapsed >= duration) {
            brake_active = 0;
            midi_send(0x0Fu, 0xFCu, 0u, 0u);
            midi_send(0x08u, 0x80u, fx_notes[6], 0u);
        }
    }
}

static void fx_pad_event(uint32_t index, uint8_t down)
{
    uint32_t bit = 1u << index;
    if (down) {
        fx_pad_held |= bit;
        midi_send(0x09u, 0x90u, fx_notes[index], 127u);
        if (index == 6u) {
            brake_duration_ticks = 9u + (uint32_t)fx_knob[3] * 375u / 127u;
            brake_start_tick = clock_ticks;
            brake_active = 1;
        } else if (index == 7u) {
            brake_start_tick = clock_ticks;
            backspin_active = 1;
        }
    } else {
        fx_pad_held &= ~bit;
        midi_send(0x08u, 0x80u, fx_notes[index], 0u);
        if (index == 4u || index == 5u) {
            if (!(fx_pad_held & ((1u << 4) | (1u << 5)))) {
                midi_send(0x0Bu, 0xB0u, 7u, 127u);
                set_filter(64u);
            }
        } else if (index == 6u) {
            brake_active = 0;
            midi_send(0x0Bu, 0xB0u, 76u, 0u);
        } else if (index == 7u) {
            backspin_active = 0;
            midi_send(0x0Bu, 0xB0u, 7u, 127u);
            midi_send(0x0Bu, 0xB0u, 76u, 0u);
            set_filter(64u);
        }
    }
}

int app_sysex(const uint8_t *p, uint32_t n);

static void receive_ble_frame(const uint8_t *p, uint32_t n)
{
    if (n >= 4u && p[0] == 0x7Du && p[1] == 0x46u && p[2] == 0x4Cu
            && ((p[3] >= 0x71u && p[3] <= 0x76u) || p[3] == 0x78u))
        (void)app_sysex(p, n);
}

static void receive_midi_clock(void)
{
    uint32_t packet;
    int port;
    while (plat_midi_in(&packet, &port)) {
        if (port == PORT_BLE && plat_midi_in_from() == TO_BLE_HOST) {
            dj_ble_sysex_packet(&bluetooth_sysex, packet, receive_ble_frame);
            if ((packet & 15u) >= 4u && (packet & 15u) <= 7u)
                continue;
        }
        uint8_t status = (uint8_t)(packet >> 8);
        if (status == 0xF8u) {
            last_external_clock_t24 = plat_midi_in_t24();
            clock_tick();
        } else if (status == 0xFAu) {
            clock_ticks = 0;
            last_external_clock_t24 = plat_midi_in_t24();
        } else if (status == 0xFCu) {
            last_external_clock_t24 = plat_midi_in_t24();
            fx_reset();
        }
    }
}

static void global_button(uint8_t down, uint32_t now_ms)
{
    if (down) {
        global_down = 1;
        global_was_latched = perf_latched;
        global_down_ms = now_ms;
        set_perf_mode(1);
        return;
    }
    global_down = 0;
    if ((uint32_t)(now_ms - global_down_ms) >= DJ_GLOBAL_HOLD_MS) {
        perf_latched = global_was_latched;
        set_perf_mode(perf_latched);
    } else if (global_was_latched) {
        perf_latched = 0;
        global_tap_pending = 0;
        set_perf_mode(0);
    } else if (global_tap_pending &&
            (uint32_t)(now_ms - global_tap_ms) <= DJ_GLOBAL_DOUBLE_MS) {
        perf_latched = 1;
        global_tap_pending = 0;
        set_perf_mode(1);
    } else {
        perf_latched = 0;
        global_tap_pending = 1;
        global_tap_ms = now_ms;
        set_perf_mode(0);
    }
}

void app_tick_fast(void)
{
    if (!perf_mode && !fx_knob[0])
        return;
    uint32_t now = plat_ticks24();
    uint32_t last_external = last_external_clock_t24;
    if (last_external && (uint32_t)(now - last_external) <= DJ_MIDI_CLOCK_TIMEOUT_T24)
        return;

    uint32_t tempo = (uint32_t)current_clock_bpm_tenths() * 24u;
    internal_clock_phase += tempo;
    if (internal_clock_phase >= DJ_MIDI_CLOCK_PHASE_MAX) {
        internal_clock_phase -= DJ_MIDI_CLOCK_PHASE_MAX;
        clock_tick();
        uint32_t packet = 0x0Fu | (0xF8u << 8);
        plat_midi_rt(packet);
        plat_midi_send(packet, TO_BLE);
    }
}

static uint16_t deck_position14_now(uint8_t deck)
{
    uint32_t position = deck_position14[deck];
    if (deck_playing[deck] && deck_position_rate_q16[deck] > 0) {
        uint32_t elapsed = plat_ms() - deck_position_updated_ms[deck];
        if (elapsed > 100u)
            elapsed = 100u;
        position += (uint32_t)((deck_position_rate_q16[deck] * (int32_t)elapsed) >> 16);
    }
    return (uint16_t)(position > DJ_WAVE_START_MAX ? DJ_WAVE_START_MAX : position);
}

static void draw_deck(uint8_t deck, int32_t y)
{
    uint16_t wave_color = deck ? DJ_DECK_B_WAVE_COLOR : DJ_DECK_A_WAVE_COLOR;
    char position[8];
    uint32_t position14 = deck_position14_now(deck);
    uint32_t window_start = deck_wave_start[deck];
    uint32_t window_width = deck_wave_width[deck] ? deck_wave_width[deck] : DJ_WAVE_START_MAX;
    uint32_t view_width = deck_wave_view_width[deck]
            ? deck_wave_view_width[deck] : window_width / 2u;
    if (view_width > window_width)
        view_width = window_width;
    if (!view_width)
        view_width = 1u;
    int32_t view_start = (int32_t)position14 - (int32_t)(view_width / 2u);

    cv_begin(240, 76, C_BLACK);
    cv_text(5, 2, &FONT_B, deck ? "DECK B" : "DECK A", wave_color);
    cv_text(160, 4, &FONT_XS, deck_playing[deck] ? "PLAYING" : "STOPPED",
            deck_playing[deck] ? C_HI : C_GRAY);

    for (uint32_t i = 0; i < DJ_WAVE_BINS; i++) {
        int32_t sample_position = view_start
                + (int32_t)(i * view_width / DJ_WAVE_BINS);
        uint8_t amplitude = 0;
        if (sample_position >= (int32_t)window_start
                && sample_position < (int32_t)(window_start + window_width)) {
            uint32_t source_bin = (uint32_t)(sample_position - (int32_t)window_start)
                    * DJ_WAVE_BINS / window_width;
            if (source_bin >= DJ_WAVE_BINS)
                source_bin = DJ_WAVE_BINS - 1u;
            amplitude = deck_wave[deck][source_bin];
        }
        int32_t height = 2 + (int32_t)amplitude * 30 / 127;
        int32_t left = 6 + (int32_t)i * 228 / DJ_WAVE_BINS;
        int32_t right = 6 + (int32_t)(i + 1u) * 228 / DJ_WAVE_BINS;
        cv_rect(left, 52 - height, right - left, height, wave_color);
    }
    cv_rect(5, 53, 230, 2, C_LINE);
    cv_rect(119, 18, 2, 38, C_WHITE);
    {
        int32_t meter_x = deck ? 235 : 1;
        uint32_t lit_segments = ((uint32_t)deck_level[deck] * 12u + 126u) / 127u;
        cv_rect(meter_x, 18, 4, 38, C_LINE);
        for (uint32_t segment = 0; segment < 12u; segment++) {
            uint16_t color = segment >= 10u ? DJ_METER_RED
                    : segment >= 7u ? DJ_METER_ORANGE : DJ_METER_GREEN;
            if (segment >= lit_segments)
                color = C_DIM;
            cv_rect(meter_x + 1, 53 - (int32_t)segment * 3, 2, 2, color);
        }
    }

    for (uint32_t i = 0; i < DJ_CUES; i++) {
        uint8_t cue = deck_cues[deck][i];
        if (cue < 127) {
            uint32_t cue14 = (uint32_t)cue * DJ_WAVE_START_MAX / 126u;
            int32_t view_end = view_start + (int32_t)view_width;
            if ((int32_t)cue14 >= view_start && (int32_t)cue14 <= view_end) {
                int32_t x = 6 + (int32_t)(((int32_t)cue14 - view_start) * 228u
                        / (int32_t)view_width);
                cv_rect(x, 16, 2, 40, C_HI);
            }
        }
        cv_text(6 + (int32_t)i * 58, 62, &FONT_XS, cue_names[deck][i],
                cue < 127 ? C_HI : C_GRAY);
    }

    uint32_t percent = position14 * 100u / DJ_WAVE_START_MAX;
    position[0] = (char)('0' + percent / 100u);
    position[1] = (char)('0' + percent / 10u % 10u);
    position[2] = (char)('0' + percent % 10u);
    position[3] = '%';
    position[4] = 0;
    cv_text(202, 62, &FONT_XS, position, C_WHITE);
    cv_blit(0, y);
}

static void draw_performance(void)
{
    char bpm[12];
    uint16_t tenths = current_clock_bpm_tenths();
    uint16_t whole = tenths / 10u;
    uint8_t at = 0;
    if (whole >= 100u)
        bpm[at++] = (char)('0' + whole / 100u);
    if (whole >= 10u)
        bpm[at++] = (char)('0' + whole / 10u % 10u);
    bpm[at++] = (char)('0' + whole % 10u);
    bpm[at++] = '.';
    bpm[at++] = (char)('0' + tenths % 10u);
    bpm[at++] = ' ';
    bpm[at++] = 'B';
    bpm[at++] = 'P';
    bpm[at++] = 'M';
    bpm[at] = 0;

    cv_begin(240, 240, C_BLACK);
    cv_rect(0, 0, 240, 28, C_WHITE);
    cv_text(6, 6, &FONT_B, perf_latched ? "[FX LOCK]" : "[PERF FX]", C_BLACK);
    cv_text(139, 8, &FONT_XS, bpm, C_BLACK);

    if (brake_active) {
        uint32_t elapsed = clock_ticks - brake_start_tick;
        uint32_t duration = brake_duration_ticks ? brake_duration_ticks : 1u;
        uint32_t left = elapsed >= duration ? 0u : (duration - elapsed) * 200u / duration;
        cv_text(14, 70, &FONT_B, "VINYL BRAKE", C_HI);
        cv_rect(18, 106, 204, 14, C_LINE);
        cv_rect(20, 108, (int32_t)left, 10, C_HI);
        cv_text(157, 132, &FONT_XS, "STOP", C_WHITE);
    } else if (fx_pad_held & ((1u << 4) | (1u << 5))) {
        cv_text(16, 69, &FONT_B, (fx_pad_held & (1u << 4)) ? "SCATTER A" : "SCATTER B", C_HI);
        for (uint32_t i = 0; i < 16u; i++) {
            uint32_t x = 20u + i * 13u;
            uint32_t step = (clock_ticks / 6u + i) & 15u;
            uint16_t color = ((scatter_lfsr >> (i & 15u)) & 1u) ? C_HI : C_LINE;
            if (step == ((clock_ticks / 6u) & 15u))
                color = C_WHITE;
            cv_rect((int32_t)x, 102, 10, 25, color);
        }
    } else if (fx_knob[0]) {
        uint32_t cycle_x16 = 384u - (uint32_t)fx_knob[0] * 360u / 127u;
        uint32_t phase = cycle_x16 ? lfo_phase * 16u / cycle_x16 : 0u;
        int32_t x = 18 + (int32_t)(phase * 204u / 15u);
        cv_text(34, 69, &FONT_B, "AUTO-FILTER", C_HI);
        cv_rect(18, 105, 204, 3, C_LINE);
        cv_rect(118, 97, 3, 19, C_WHITE);
        cv_rect(x, 96, 7, 21, C_HI);
    } else if (backspin_active) {
        cv_text(56, 70, &FONT_B, "BACKSPIN", C_HI);
        cv_text(42, 105, &FONT_B, "<<< BACKSPIN <<<", C_WHITE);
    } else {
        uint32_t beat = (clock_ticks / 24u) & 3u;
        cv_text(57, 69, &FONT_B, "CLOCK PULSE", C_HI);
        for (uint32_t i = 0; i < 4u; i++) {
            uint16_t color = i == beat ? C_HI : C_LINE;
            cv_rect(38 + (int32_t)i * 44, 104, 26, 22, color);
        }
    }

    cv_rect(0, 159, 240, 1, C_LINE);
    const char *const labels[DJ_KNOBS] = {"A-FLT", "RES", "SCAT", "BRAKE"};
    for (uint32_t i = 0; i < DJ_KNOBS; i++) {
        int32_t x = 6 + (int32_t)i * 59;
        cv_text(x, 171, &FONT_XS, labels[i], C_GRAY);
        uint8_t value = fx_knob[i];
        char number[5];
        uint8_t n = 0;
        if (value >= 100u)
            number[n++] = (char)('0' + value / 100u);
        if (value >= 10u)
            number[n++] = (char)('0' + value / 10u % 10u);
        number[n++] = (char)('0' + value % 10u);
        number[n] = 0;
        cv_text(x, 187, &FONT_B, number, C_WHITE);
    }
    if (parameter_index < DJ_KNOBS && (int32_t)(parameter_until_ms - plat_ms()) > 0) {
        cv_rect(0, 211, 240, 29, C_BLACK);
        cv_text(18, 218, &FONT_B, labels[parameter_index], C_HI);
        cv_text(105, 218, &FONT_B, "PARAMETER CHANGED", C_WHITE);
    } else {
        cv_text(7, 222, &FONT_XS, "HOLD GLOBAL · DOUBLE-TAP TO LOCK", C_GRAY);
    }
    cv_blit(0, 0);
}

static void draw(void)
{
    char value[8];
    if (bluetooth_menu) {
        int state = plat_ble_state();
        cv_begin(240, 240, C_BLACK);
        cv_text(8, 10, &FONT_B, "BLUETOOTH MIDI", C_WHITE);
        cv_text(8, 48, &FONT_B, state == BLE_OFF ? "OFF"
                : state == BLE_STARTING ? "STARTING"
                : state == BLE_FAILED ? "FAILED"
                : plat_ble_connected() ? "CONNECTED"
                : plat_ble_linked() ? "LINKED" : "READY", C_HI);
        cv_text(8, 85, &FONT_XS, "MIDI CONTROLS ONLY", C_WHITE);
        cv_text(8, 108, &FONT_XS, "CONNECT FROM ANDROID APP", C_GRAY);
        cv_text(8, 160, &FONT_XS, state == BLE_FAILED ? "RESTART FM-1 TO RETRY"
                : "REC: BLUETOOTH ON / OFF", C_WHITE);
        cv_text(8, 185, &FONT_XS, "GLOBAL: BACK", C_WHITE);
        cv_blit(0, 0);
        return;
    }
    if (perf_mode) {
        draw_performance();
        return;
    }
    cv_begin(240, 24, C_BLACK);
    cv_text(5, 4, &FONT_B, "FM-1 DJ", C_WHITE);
    uint8_t transport = transport_status();
    const char *transport_label = playlist_deck
            ? (transport == 3u ? "P2 U+B" : transport == 2u ? "P2 BLE" : transport == 1u ? "P2 USB" : "P2 OFF")
            : (transport == 3u ? "P1 U+B" : transport == 2u ? "P1 BLE" : transport == 1u ? "P1 USB" : "P1 OFF");
    cv_text(145, 6, &FONT_XS, transport_label, transport ? C_HI : C_GRAY);
    if (fx_knob[0])
        cv_text(119, 5, &FONT_B, "~", C_HI);
    cv_blit(0, 0);

    if (playlist_open) {
        cv_begin(240, 240, C_BLACK);
        cv_text(5, 4, &FONT_B, playlist_deck ? "PLAYLIST 2" : "PLAYLIST 1",
                C_WHITE);
        for (uint32_t i = 0; i < DJ_PLAYLIST_ROWS; i++) {
            int32_t y = 28 + (int32_t)i * 25;
            uint16_t color = playlist_start + i == playlist_selected ? C_HI : C_LINE;
            if (i < playlist_entry_count) {
                if (color == C_HI)
                    cv_rect(2, y, 236, 23, color);
                cv_text(7, y + 4, &FONT_XS, playlist_names[i],
                        color == C_HI ? C_BLACK : C_WHITE);
            }
        }
        if (!playlist_total)
            cv_text(5, 100, &FONT_XS, "NO TRACKS IN PLAYLIST", C_GRAY);
        cv_text(5, 212, &FONT_XS, "OCT- LOAD A · OCT+ LOAD B", C_WHITE);
        cv_blit(0, 0);
        return;
    }

    draw_deck(0, 25);
    draw_deck(1, 102);

    cv_begin(240, 58, C_BLACK);
    for (uint32_t i = 0; i < DJ_KNOBS; i++) {
        int32_t x = 5 + (int32_t)i * 58;
        if (i < 2u) {
            uint16_t bpm = deck_bpm_tenths[i];
            uint16_t whole = bpm / 10u;
            uint8_t at = 0;
            if (!bpm) {
                value[at++] = '-';
                value[at++] = '-';
                value[at++] = '.';
                value[at++] = '-';
            } else {
                if (whole >= 100u)
                    value[at++] = (char)('0' + whole / 100u);
                if (whole >= 10u)
                    value[at++] = (char)('0' + whole / 10u % 10u);
                value[at++] = (char)('0' + whole % 10u);
                value[at++] = '.';
                value[at++] = (char)('0' + bpm % 10u);
            }
            value[at] = 0;
        } else {
            uint16_t percent = (uint16_t)knob_value[i] * 100u / 127u;
            uint8_t at = 0;
            if (percent >= 100u)
                value[at++] = '1';
            if (percent >= 10u)
                value[at++] = (char)('0' + percent / 10u % 10u);
            value[at++] = (char)('0' + percent % 10u);
            value[at++] = '%';
            value[at] = 0;
        }
        cv_text(x, 2, &FONT_XS, knob_names[i], C_GRAY);
        cv_text(x, 15, &FONT_B, value, C_WHITE);
    }
    cv_text(5, 33, &FONT_XS, "K1/K2 BEAT BPM   K3/K4 DECK FADERS", C_HI);
    cv_text(5, 44, &FONT_XS, "A: FX SEL ENV LFO EDIT   B: HOME SAVE ARP SEQ PLAY", C_GRAY);
    cv_blit(0, 179);
}

static void input(void)
{
    uint32_t now = plat_buttons();
    int changed = now != buttons;
    uint32_t keys_now = plat_keys();
    uint32_t now_ms = plat_ms();
    uint32_t global_mask = 1u << B_GLO;
    uint32_t rec_mask = 1u << B_REC;

    receive_midi_clock();
    if (bluetooth_menu) {
        if ((now & rec_mask) && !(buttons & rec_mask)) {
            int state = plat_ble_state();
            if (state == BLE_OFF || state == BLE_READY)
                plat_ble_enable(state == BLE_OFF);
            redraw = 1;
        }
        if ((now & global_mask) && !(buttons & global_mask) && !(now & rec_mask)) {
            bluetooth_menu = 0;
            bluetooth_exit_global = 1;
            redraw = 1;
        }
        buttons = now;
        keys = keys_now;
        (void)plat_enc(EN_SELECT);
        for (uint32_t i = 0; i < DJ_KNOBS; i++)
            (void)plat_enc(knob_encoders[i]);
        return;
    }
    if ((now & (global_mask | rec_mask)) == (global_mask | rec_mask)
            && (buttons & (global_mask | rec_mask)) != (global_mask | rec_mask)
            && !(now & ~(global_mask | rec_mask)) && !keys_now && !keys) {
        if (rec_down)
            midi_send(0x0Bu, 0xB0u, 25u, 0u);
        rec_down = 0;
        global_down = 0;
        global_tap_pending = 0;
        perf_latched = 0;
        set_perf_mode(0);
        bluetooth_menu = 1;
        playlist_open = 0;
        buttons = now;
        redraw = 1;
        return;
    }
    int current_headphone_state = plat_headphones();
    if (current_headphone_state != headphone_state ||
            (uint32_t)(now_ms - headphone_report_ms) >= 1000u) {
        headphone_state = current_headphone_state;
        headphone_report_ms = now_ms;
        uint8_t value = current_headphone_state < 0 ? 64u
                : current_headphone_state ? 127u : 0u;
        midi_send(0x0Bu, 0xB0u, DJ_CC_HEADPHONE_STATE, value);
    }
    if (global_tap_pending &&
            (uint32_t)(now_ms - global_tap_ms) > DJ_GLOBAL_DOUBLE_MS)
        global_tap_pending = 0;
    if ((now & global_mask) && !(buttons & global_mask))
        global_button(1, now_ms);
    else if (!(now & global_mask) && (buttons & global_mask)) {
        if (bluetooth_exit_global)
            bluetooth_exit_global = 0;
        else
            global_button(0, now_ms);
    }

    if ((now & rec_mask) && !(buttons & rec_mask)) {
        rec_down = 1;
        midi_send(0x0Bu, 0xB0u, 25u, 127u);
    } else if (!(now & rec_mask) && (buttons & rec_mask)) {
        rec_down = 0;
        midi_send(0x0Bu, 0xB0u, 25u, 0u);
    }

    for (uint32_t i = 0; i < sizeof keyboard_keys; i++) {
        uint32_t mask = 1u << keyboard_keys[i];
        if ((keys_now & mask) && !(keys & mask))
            midi_send(0x09u, 0x90u, keyboard_notes[i], 127u);
        else if (!(keys_now & mask) && (keys & mask))
            midi_send(0x08u, 0x80u, keyboard_notes[i], 0u);
    }

    for (uint32_t i = 0; i < DJ_DECKS * DJ_CUES; i++) {
        uint32_t mask = 1u << cue_buttons[i];
        if ((now & mask) && !(buttons & mask)) {
            if (perf_mode && i < 8u) {
                fx_pad_mode_mask |= 1u << i;
                fx_pad_event(i, 1u);
            } else {
                midi_send(0x09u, 0x90u, cue_notes[i], 127u);
            }
        } else if (!(now & mask) && (buttons & mask)) {
            if (fx_pad_mode_mask & (1u << i)) {
                if (fx_pad_held & (1u << i))
                    fx_pad_event(i, 0u);
                fx_pad_mode_mask &= ~(1u << i);
            } else {
                midi_send(0x08u, 0x80u, cue_notes[i], 0u);
            }
        }
    }
    if ((now & (1u << B_OCTDN)) && !(buttons & (1u << B_OCTDN))) {
        midi_pulse(44u);
        changed = 1;
    }
    if ((now & (1u << B_OCTUP)) && !(buttons & (1u << B_OCTUP))) {
        midi_pulse(45u);
        changed = 1;
    }
    buttons = now;
    if (keys_now != keys)
        changed = 1;
    keys = keys_now;

    {
        int32_t scroll = plat_enc(EN_SELECT);
        if (scroll) {
            playlist_open = 1;
            redraw = 1;
            uint32_t steps = (uint32_t)(scroll < 0 ? -scroll : scroll);
            for (uint32_t i = 0; i < steps; i++)
                midi_send(0x0Bu, 0xB0u, 24u, scroll > 0 ? 127u : 0u);
        }
    }

    for (uint32_t i = 0; i < DJ_KNOBS; i++) {
        int32_t delta = plat_enc(knob_encoders[i]);
        if (!delta)
            continue;
        if (perf_mode) {
            uint8_t previous = fx_knob[i];
            uint8_t next = (uint8_t)clamp((int32_t)fx_knob[i] + delta, 0, 127);
            if (next != previous) {
                fx_knob[i] = next;
                parameter_index = (uint8_t)i;
                parameter_until_ms = now_ms + 1000u;
                if (i == 0u && !next) {
                    lfo_phase = 0;
                    set_filter(64u);
                } else if (i == 1u) {
                    midi_send(0x0Bu, 0xB0u, 71u, next);
                } else if (i == 0u) {
                    lfo_phase = 0;
                }
                changed = 1;
            }
        } else {
            int32_t sensitivity = i >= 2u ? 3 : 1;
            uint8_t next = (uint8_t)clamp((int32_t)knob_value[i] + delta * sensitivity, 0, 127);
            if (i < 2u) {
                uint32_t steps = (uint32_t)(delta < 0 ? -delta : delta);
                uint8_t step_cc = i == 0u ? DJ_CC_TEMPO_STEP_A : DJ_CC_TEMPO_STEP_B;
                uint8_t step_value = delta > 0 ? 1u : 127u;
                for (uint32_t step = 0; step < steps; step++)
                    midi_send(0x0Bu, 0xB0u, step_cc, step_value);
            }
            if (next != knob_value[i]) {
                knob_value[i] = next;
                midi_send(0x0Bu, 0xB0u, knob_ccs[i], next);
                changed = 1;
            }
        }
    }

    {
        uint32_t lit_buttons = 0, dim_buttons = 0;
        uint32_t lit_keys = 0, dim_keys = 0;
        for (uint32_t d = 0; d < DJ_DECKS; d++)
            for (uint32_t c = 0; c < DJ_CUES; c++) {
                uint32_t bit = 1u << cue_buttons[d * DJ_CUES + c];
                uint32_t flat = d * DJ_CUES + c;
                if (perf_mode && flat < 8u) {
                    if (fx_pad_held & (1u << flat))
                        lit_buttons |= bit;
                    else
                        dim_buttons |= bit;
                } else if (deck_cues[d][c] < 127)
                    lit_buttons |= bit;
                else
                    dim_buttons |= bit;
            }
        if (perf_latched)
            lit_buttons |= global_mask;
        else if (perf_mode || global_down)
            dim_buttons |= global_mask;
        if (rec_down)
            lit_buttons |= rec_mask;
        else
            dim_buttons |= rec_mask;

        dim_keys |= (1u << 1) | (1u << 3) | (1u << 22) | (1u << 25) |
                    (1u << 8) | (1u << 17);
        if (deck_playing[0]) {
            dim_keys |= 1u << 0;
        }
        if (deck_playing[1]) {
            dim_keys |= 1u << 26;
        }
        for (uint32_t d = 0; d < DJ_DECKS; d++)
            for (uint32_t band = 0; band < 3u; band++)
                if (!(deck_eq_killed[d] & (1u << band)))
                    lit_keys |= 1u << eq_keys[d][band];
        if (deck_headphone_cue[0]) {
            lit_keys |= 1u << 8;
            dim_keys &= ~(1u << 8);
        }
        if (deck_headphone_cue[1]) {
            lit_keys |= 1u << 17;
            dim_keys &= ~(1u << 17);
        }
        plat_lights(lit_buttons, lit_keys, dim_buttons, dim_keys, 2);
    }
    if ((deck_playing[0] || deck_playing[1])
            && (uint32_t)(now_ms - last_transport_draw_ms) >= DJ_TRANSPORT_DRAW_INTERVAL_MS) {
        last_transport_draw_ms = now_ms;
        changed = 1;
    }
    if (perf_mode && (uint32_t)(now_ms - last_fx_draw_ms) >= 80u) {
        last_fx_draw_ms = now_ms;
        changed = 1;
    }
    if (changed)
        redraw = 1;
}

void app_init(void)
{
    for (uint32_t d = 0; d < DJ_DECKS; d++)
        for (uint32_t c = 0; c < DJ_CUES; c++)
            deck_cues[d][c] = 127;
    plat_usb_audio_route(1);
}

void app_render(int32_t *lr, uint32_t n, uint32_t master_q12)
{
    const int32_t *in = plat_usb_audio_in();
    const float gain = (float)master_q12 * (1.0f / 4096.0f);
    for (uint32_t i = 0; i < 2u * n; i++)
        lr[i] = in ? (int32_t)((float)in[i] * gain) : 0;
}

void app_panic(void)
{
    plat_usb_audio_route(0);
}

void app_ui_init(void)
{
    lcd_fill(0, 0, 240, 240, C_BLACK);
    screen_drawn = 0;
    redraw = 1;
}

void app_frame(void)
{
    input();
    int state = plat_ble_state();
    int link = plat_ble_connected() ? 2 : plat_ble_linked() ? 1 : 0;
    if (state != bluetooth_last_state || link != bluetooth_last_link) {
        bluetooth_last_state = state;
        bluetooth_last_link = link;
        redraw = 1;
    }
    uint8_t alive = (uint8_t)plat_usb_alive();
    if (alive != usb_was_alive) {
        usb_was_alive = alive;
        redraw = 1;
    }
    uint32_t now_ms = plat_ms();
    if (redraw && (!screen_drawn || (uint32_t)(now_ms - last_screen_draw_ms) >= 33u)) {
        redraw = 0;
        screen_drawn = 1;
        last_screen_draw_ms = now_ms;
        draw();
    }
}

void app_input_only(void)
{
    input();
}

void app_say(const char *a, const char *b)
{
    (void)a;
    (void)b;
}

int app_sysex(const uint8_t *p, uint32_t n)
{
    if (n < 4u || p[0] != 0x7Du || p[1] != 0x46u || p[2] != 0x4Cu)
        return 0;

    switch (p[3]) {
    case 0x77u: {
        if (n != 7u || p[4] != 1u)
            return 1;
        int id = plat_dev_id();
        bluetooth_handoff_token = (uint16_t)((p[6] & 0x7Fu) << 7 | (p[5] & 0x7Fu));
        bluetooth_handoff_started = plat_ms();
        bluetooth_handoff_active = id >= 0;
        if (id >= 0 && plat_ble_state() == BLE_OFF)
            plat_ble_enable(1);
        uint32_t identity = id < 0 ? 0u : (uint32_t)id;
        uint8_t reply[] = {0xF0u, 0x7Du, 0x46u, 0x4Cu, 0x77u,
                (uint8_t)(id >= 0), (uint8_t)plat_ble_state(),
                (uint8_t)(identity & 0x7Fu), (uint8_t)((identity >> 7) & 0x7Fu),
                (uint8_t)((identity >> 14) & 0x03u), p[5], p[6], 0xF7u};
        (void)plat_sysex_send(reply, sizeof reply);
        return 1;
    }
    case 0x78u: {
        if (n != 6u || !bluetooth_handoff_active || !plat_ble_connected()
                || (uint32_t)(plat_ms() - bluetooth_handoff_started) > 25000u)
            return 1;
        uint16_t token = (uint16_t)((p[5] & 0x7Fu) << 7 | (p[4] & 0x7Fu));
        if (token == bluetooth_handoff_token) {
            plat_midi_send(0x0Bu | (0xB0u << 8) | (27u << 16)
                    | ((uint32_t)p[4] << 24), TO_BLE_HOST);
            plat_midi_send(0x0Bu | (0xB0u << 8) | (28u << 16)
                    | ((uint32_t)p[5] << 24), TO_BLE_HOST);
        }
        return 1;
    }
    case 0x71u: {
        if (n < 7u || p[4] >= DJ_DECKS)
            return 1;
        uint8_t deck = p[4];
        uint8_t was_playing = deck_playing[deck];
        deck_position[deck] = p[5] > 127u ? 127u : p[5];
        deck_playing[deck] = p[6] != 0;
        if (n >= 8u)
            deck_headphone_cue[deck] = p[7] != 0;
        if (n >= 11u) {
            uint16_t next_position14 =
                    (uint16_t)((p[9] & 0x7Fu) << 7 | (p[8] & 0x7Fu));
            uint32_t now = plat_ms();
            uint32_t elapsed = now - deck_position_updated_ms[deck];
            int32_t delta = (int32_t)next_position14 - deck_position14[deck];
            if (deck_playing[deck] && was_playing && elapsed >= 10u
                    && elapsed <= 1000u && delta >= 0
                    && (uint32_t)delta <= elapsed * 4u) {
                if (delta > 0) {
                    int32_t measured_rate = (delta << 16) / (int32_t)elapsed;
                    int32_t previous_rate = deck_position_rate_q16[deck];
                    deck_position_rate_q16[deck] = previous_rate > 0
                            ? previous_rate + (measured_rate - previous_rate) / 2
                            : measured_rate;
                }
            } else {
                deck_position_rate_q16[deck] = 0;
            }
            deck_position14[deck] = next_position14;
            deck_position_updated_ms[deck] = now;
            deck_eq_killed[deck] = p[10] & 0x07u;
        } else {
            deck_position14[deck] =
                    (uint16_t)((uint32_t)deck_position[deck] * DJ_WAVE_START_MAX / 127u);
            deck_position_rate_q16[deck] = 0;
            deck_position_updated_ms[deck] = plat_ms();
        }
        redraw = 1;
        return 1;
    }
    case 0x72u: {
        if (n < 9u + DJ_WAVE_BINS || p[4] >= DJ_DECKS)
            return 1;
        uint8_t deck = p[4];
        deck_wave_start[deck] = (uint16_t)((p[6] & 0x7Fu) << 7 | (p[5] & 0x7Fu));
        deck_wave_width[deck] = (uint16_t)((p[8] & 0x7Fu) << 7 | (p[7] & 0x7Fu));
        deck_wave_view_width[deck] = n >= 11u + DJ_WAVE_BINS
                ? (uint16_t)((p[10u + DJ_WAVE_BINS] & 0x7Fu) << 7
                        | (p[9u + DJ_WAVE_BINS] & 0x7Fu))
                : deck_wave_width[deck] / 2u;
        for (uint32_t i = 0; i < DJ_WAVE_BINS; i++)
            deck_wave[deck][i] = p[9u + i] > 127u ? 127u : p[9u + i];
        redraw = 1;
        return 1;
    }
    case 0x73u:
        if (n < 5u + DJ_CUES || p[4] >= DJ_DECKS)
            return 1;
        for (uint32_t i = 0; i < DJ_CUES; i++)
            deck_cues[p[4]][i] = p[5u + i] > 127u ? 127u : p[5u + i];
        redraw = 1;
        return 1;
    case 0x74u: {
        if (n < 12u)
            return 1;
        playlist_open = p[4] & 1u;
        playlist_deck = (p[4] >> 1) & 1u;
        playlist_selected = (uint16_t)((p[6] & 0x7Fu) << 7 | (p[5] & 0x7Fu));
        playlist_total = (uint16_t)((p[8] & 0x7Fu) << 7 | (p[7] & 0x7Fu));
        playlist_start = (uint16_t)((p[10] & 0x7Fu) << 7 | (p[9] & 0x7Fu));
        playlist_entry_count = p[11] > DJ_PLAYLIST_ROWS ? DJ_PLAYLIST_ROWS : p[11];
        uint32_t offset = 12u;
        for (uint32_t i = 0; i < DJ_PLAYLIST_ROWS; i++) {
            playlist_names[i][0] = 0;
            if (i >= playlist_entry_count)
                continue;
            if (offset >= n)
                return 1;
            uint32_t length = p[offset++];
            if (offset + length > n)
                return 1;
            if (length >= DJ_PLAYLIST_NAME)
                length = DJ_PLAYLIST_NAME - 1u;
            for (uint32_t j = 0; j < length; j++) {
                uint8_t c = p[offset + j] & 0x7Fu;
                playlist_names[i][j] = c >= 32u && c < 127u ? (char)c : '?';
            }
            playlist_names[i][length] = 0;
            offset += p[offset - 1u];
        }
        redraw = 1;
        return 1;
    }
    case 0x75u:
        if (n < 7u || p[4] >= DJ_DECKS)
            return 1;
        deck_bpm_tenths[p[4]] = (uint16_t)((p[6] & 0x7Fu) << 7 | (p[5] & 0x7Fu));
        redraw = 1;
        return 1;
    case 0x76u:
        if (n < 6u || p[4] >= DJ_DECKS)
            return 1;
        deck_level[p[4]] = p[5] > 127u ? 127u : p[5];
        redraw = 1;
        return 1;
    default:
        return 0;
    }
}

#ifdef PLAT_HOST
int app_expect(const char *what, int *got)
{
    if (!strcmp(what, "a_position"))
        *got = deck_position[0];
    else if (!strcmp(what, "b_position"))
        *got = deck_position[1];
    else if (!strcmp(what, "a_position14"))
        *got = deck_position14_now(0);
    else if (!strcmp(what, "b_position14"))
        *got = deck_position14_now(1);
    else if (!strcmp(what, "a_eq_killed"))
        *got = deck_eq_killed[0];
    else if (!strcmp(what, "b_eq_killed"))
        *got = deck_eq_killed[1];
    else if (!strcmp(what, "a_playing"))
        *got = deck_playing[0];
    else if (!strcmp(what, "b_playing"))
        *got = deck_playing[1];
    else if (!strcmp(what, "a_level"))
        *got = deck_level[0];
    else if (!strcmp(what, "b_level"))
        *got = deck_level[1];
    else if (!strcmp(what, "a_wave_0"))
        *got = deck_wave[0][0];
    else if (!strcmp(what, "b_wave_0"))
        *got = deck_wave[1][0];
    else if (!strcmp(what, "b_wave_start"))
        *got = deck_wave_start[1];
    else if (!strcmp(what, "b_wave_width"))
        *got = deck_wave_width[1];
    else if (!strcmp(what, "b_wave_view_width"))
        *got = deck_wave_view_width[1];
    else if (!strcmp(what, "a_cue_0"))
        *got = deck_cues[0][0];
    else if (!strcmp(what, "a_cue_4"))
        *got = deck_cues[0][4];
    else if (!strcmp(what, "b_cue_0"))
        *got = deck_cues[1][0];
    else if (!strcmp(what, "b_cue_4"))
        *got = deck_cues[1][4];
    else if (!strcmp(what, "a_bpm_tenths"))
        *got = deck_bpm_tenths[0];
    else if (!strcmp(what, "b_bpm_tenths"))
        *got = deck_bpm_tenths[1];
    else if (!strcmp(what, "playlist_open"))
        *got = playlist_open;
    else if (!strcmp(what, "playlist_deck"))
        *got = playlist_deck;
    else if (!strcmp(what, "playlist_selected"))
        *got = playlist_selected;
    else if (!strcmp(what, "playlist_total"))
        *got = playlist_total;
    else if (!strcmp(what, "playlist_entries"))
        *got = playlist_entry_count;
    else if (!strcmp(what, "playlist_first_char"))
        *got = (uint8_t)playlist_names[0][0];
    else if (!strcmp(what, "bluetooth_menu"))
        *got = bluetooth_menu;
    else if (!strcmp(what, "bluetooth_state"))
        *got = plat_ble_state();
    else if (!strcmp(what, "transport_status"))
        *got = transport_status();
    else if (!strcmp(what, "perf_mode"))
        *got = perf_mode;
    else if (!strcmp(what, "perf_latched"))
        *got = perf_latched;
    else if (!strcmp(what, "rec_down"))
        *got = rec_down;
    else if (!strcmp(what, "fx_knob_0"))
        *got = fx_knob[0];
    else
        return 0;
    return 1;
}
#endif
