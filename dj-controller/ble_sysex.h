/* SPDX-License-Identifier: MPL-2.0 */
#ifndef DJ_BLE_SYSEX_H
#define DJ_BLE_SYSEX_H

#include <stdint.h>

struct dj_ble_sysex {
    uint8_t bytes[256];
    uint16_t length;
    uint8_t active;
};

static void dj_ble_sysex_packet(struct dj_ble_sysex *s, uint32_t packet,
        void (*frame)(const uint8_t *, uint32_t))
{
    uint32_t cin = packet & 15u;
    uint32_t count = cin == 4u ? 3u : cin >= 5u && cin <= 7u ? cin - 4u : 0u;
    if (!count) {
        if (((packet >> 8) & 0xFFu) < 0xF8u)
            s->active = 0;
        return;
    }
    for (uint32_t i = 0; i < count; i++) {
        uint8_t b = (uint8_t)(packet >> (8u + 8u * i));
        if (b == 0xF0u) {
            s->active = 1;
            s->length = 0;
        } else if (b == 0xF7u) {
            if (s->active && s->length)
                frame(s->bytes, s->length);
            s->active = 0;
        } else if (b >= 0xF8u) {
            continue;
        } else if (b & 0x80u) {
            s->active = 0;
        } else if (s->active) {
            if (s->length < sizeof s->bytes)
                s->bytes[s->length++] = b;
            else
                s->active = 0;
        }
    }
}
#endif
