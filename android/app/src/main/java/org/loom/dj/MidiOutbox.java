/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

final class MidiOutbox {
    private final LinkedHashMap<String, byte[]> pending = new LinkedHashMap<>();
    private long uniqueMessageId;

    synchronized void offer(byte[] message) {
        if (message == null || message.length == 0)
            throw new IllegalArgumentException("A MIDI message must not be empty.");
        String key = keyFor(message);
        pending.remove(key);
        pending.put(key, Arrays.copyOf(message, message.length));
    }

    synchronized byte[] poll() {
        Iterator<Map.Entry<String, byte[]>> iterator = pending.entrySet().iterator();
        if (!iterator.hasNext())
            return null;
        byte[] message = iterator.next().getValue();
        iterator.remove();
        return message;
    }

    synchronized void clear() {
        pending.clear();
    }

    synchronized int size() {
        return pending.size();
    }

    private String keyFor(byte[] message) {
        if (message.length >= 7 && (message[0] & 0xFF) == 0xF0
                && (message[1] & 0x7F) == 0x7D
                && (message[2] & 0x7F) == 0x46
                && (message[3] & 0x7F) == 0x4C) {
            int command = message[4] & 0x7F;
            if (command == 0x74)
                return "playlist";
            if (command == 0x71 || command == 0x72 || command == 0x73
                    || command == 0x75 || command == 0x76)
                return command + ":" + (message[5] & 0x7F);
        }
        return "message:" + uniqueMessageId++;
    }
}
