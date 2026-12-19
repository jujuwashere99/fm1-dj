/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public final class MidiOutboxTest {
    @Test
    public void coalescesRepeatedDeckUpdatesButKeepsOtherDeckAndCommand() {
        MidiOutbox outbox = new MidiOutbox();
        byte[] firstDeckState = message(0x71, 0, 10);
        byte[] secondDeckState = message(0x71, 1, 20);
        byte[] firstDeckWaveform = message(0x72, 0, 30);

        outbox.offer(firstDeckState);
        outbox.offer(secondDeckState);
        outbox.offer(firstDeckWaveform);
        byte[] latestFirstDeckState = message(0x71, 0, 40);
        outbox.offer(latestFirstDeckState);

        assertEquals(3, outbox.size());
        assertArrayEquals(secondDeckState, outbox.poll());
        assertArrayEquals(firstDeckWaveform, outbox.poll());
        assertArrayEquals(latestFirstDeckState, outbox.poll());
        assertNull(outbox.poll());
    }

    @Test
    public void storesAnImmutableCopyOfEachMessage() {
        MidiOutbox outbox = new MidiOutbox();
        byte[] message = message(0x71, 0, 10);

        outbox.offer(message);
        message[6] = 99;

        assertArrayEquals(message(0x71, 0, 10), outbox.poll());
    }

    private static byte[] message(int command, int deck, int value) {
        return new byte[] {(byte) 0xF0, 0x7D, 0x46, 0x4C, (byte) command,
                (byte) deck, (byte) value, (byte) 0xF7};
    }
}
