/* SPDX-License-Identifier: MPL-2.0 */
#include <assert.h>
#include <stdint.h>
#include "../ble_sysex.h"

static unsigned calls;
static uint8_t received[256];
static uint32_t received_length;

static void frame(const uint8_t *bytes, uint32_t length)
{
    calls++;
    received_length = length;
    for (uint32_t i = 0; i < length; i++)
        received[i] = bytes[i];
}

static uint32_t packet(unsigned cin, unsigned a, unsigned b, unsigned c)
{
    return cin | a << 8 | b << 16 | c << 24;
}

int main(void)
{
    struct dj_ble_sysex s = {0};
    dj_ble_sysex_packet(&s, packet(4, 0xF0, 0x7D, 0x46), frame);
    dj_ble_sysex_packet(&s, packet(15, 0xF8, 0, 0), frame);
    dj_ble_sysex_packet(&s, packet(4, 0x4C, 0x78, 0x34), frame);
    dj_ble_sysex_packet(&s, packet(6, 0x24, 0xF7, 0), frame);
    assert(calls == 1 && received_length == 6);
    assert(received[0] == 0x7D && received[3] == 0x78 && received[5] == 0x24);

    dj_ble_sysex_packet(&s, packet(4, 0xF0, 1, 2), frame);
    dj_ble_sysex_packet(&s, packet(11, 0xB0, 4, 5), frame);
    dj_ble_sysex_packet(&s, packet(5, 0xF7, 0, 0), frame);
    assert(calls == 1);

    dj_ble_sysex_packet(&s, packet(4, 0xF0, 1, 2), frame);
    for (int i = 0; i < 90; i++)
        dj_ble_sysex_packet(&s, packet(4, 1, 2, 3), frame);
    dj_ble_sysex_packet(&s, packet(5, 0xF7, 0, 0), frame);
    assert(calls == 1);
    return 0;
}
