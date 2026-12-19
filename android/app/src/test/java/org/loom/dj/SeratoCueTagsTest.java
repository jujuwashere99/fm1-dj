/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

public final class SeratoCueTagsTest {
    @Test
    public void writesAndReadsFiveCuePositionsIncludingZero() throws IOException {
        long[] expected = {0, 1234567, -1, 7654321, 0xFFFFFF};
        byte[] tag = SeratoCueTags.updateTag(new byte[0], expected);

        assertArrayEquals(expected, SeratoCueTags.cuesFromTag(tag));
    }

    @Test
    public void preservesUnrelatedId3FramesWhenUpdatingCues() throws IOException {
        byte[] title = frame("TIT2", new byte[] {0, 'T', 'e', 's', 't'});
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(title);
        body.write(new byte[128]);
        byte[] oldTag = header(body.toByteArray());

        byte[] updated = SeratoCueTags.updateTag(oldTag, new long[] {1, 2, 3, 4, 5});

        assertTrue(indexOf(updated, title) >= 0);
        assertArrayEquals(new long[] {1, 2, 3, 4, 5}, SeratoCueTags.cuesFromTag(updated));
    }

    private static byte[] frame(String id, byte[] payload) {
        byte[] frame = new byte[10 + payload.length];
        byte[] name = id.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(name, 0, frame, 0, name.length);
        writeSynchsafe(frame, 4, payload.length);
        System.arraycopy(payload, 0, frame, 10, payload.length);
        return frame;
    }

    private static byte[] header(byte[] body) {
        byte[] tag = new byte[10 + body.length];
        tag[0] = 'I';
        tag[1] = 'D';
        tag[2] = '3';
        tag[3] = 4;
        writeSynchsafe(tag, 6, body.length);
        System.arraycopy(body, 0, tag, 10, body.length);
        return tag;
    }

    private static void writeSynchsafe(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) ((value >> 21) & 0x7F);
        bytes[offset + 1] = (byte) ((value >> 14) & 0x7F);
        bytes[offset + 2] = (byte) ((value >> 7) & 0x7F);
        bytes[offset + 3] = (byte) (value & 0x7F);
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j])
                    continue outer;
            }
            return i;
        }
        return -1;
    }
}
