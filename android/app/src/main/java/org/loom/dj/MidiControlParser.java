/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

final class MidiControlParser {
    interface Listener {
        void onMessage(int status, int first, int second);
    }

    private int status = -1;
    private int first = -1;

    synchronized void accept(byte[] bytes, int offset, int count, Listener listener) {
        for (int i = offset; i < offset + count; i++) {
            int value = bytes[i] & 0xFF;
            if (value >= 0xF8)
                continue;
            if ((value & 0x80) != 0) {
                status = value < 0xF0 ? value : -1;
                first = -1;
                continue;
            }
            if (status < 0)
                continue;
            int type = status & 0xF0;
            if (type == 0xC0 || type == 0xD0)
                continue;
            if (first < 0) {
                first = value;
            } else {
                if (type == 0x80 || type == 0x90 || type == 0xB0)
                    listener.onMessage(status, first, value);
                first = -1;
            }
        }
    }
}
