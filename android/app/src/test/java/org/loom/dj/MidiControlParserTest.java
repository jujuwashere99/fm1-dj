/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class MidiControlParserTest {
    @Test
    public void preservesFragmentedMessagesAndRunningStatus() {
        MidiControlParser parser = new MidiControlParser();
        List<String> messages = new ArrayList<>();
        MidiControlParser.Listener listener = (status, first, second) ->
                messages.add(status + ":" + first + ":" + second);
        parser.accept(new byte[] {(byte) 0x90, 46}, 0, 2, listener);
        parser.accept(new byte[] {(byte) 0xF8, 127, 47}, 0, 3, listener);
        parser.accept(new byte[] {0, (byte) 0xB0, 20, 64}, 0, 4, listener);

        assertEquals(Arrays.asList("144:46:127", "144:47:0", "176:20:64"), messages);
    }

    @Test
    public void systemMessagesClearRunningStatusAndNewStatusReplacesPartialMessage() {
        MidiControlParser parser = new MidiControlParser();
        List<String> messages = new ArrayList<>();
        MidiControlParser.Listener listener = (status, first, second) ->
                messages.add(status + ":" + first + ":" + second);
        byte[] bytes = {(byte) 0x90, 46, (byte) 0xF0, 1, 2, (byte) 0xF7,
                3, 4, (byte) 0xC0, 7, 8, (byte) 0x90, 47, (byte) 0xB0, 24, 127};

        parser.accept(bytes, 0, bytes.length, listener);

        assertEquals(Arrays.asList("176:24:127"), messages);
    }

    @Test
    public void freshConnectionDoesNotInheritPartialMessage() {
        MidiControlParser oldConnection = new MidiControlParser();
        MidiControlParser newConnection = new MidiControlParser();
        List<String> messages = new ArrayList<>();
        MidiControlParser.Listener listener = (status, first, second) ->
                messages.add(status + ":" + first + ":" + second);
        oldConnection.accept(new byte[] {(byte) 0x90, 46}, 0, 2, listener);
        newConnection.accept(new byte[] {127, (byte) 0x80, 46, 0}, 0, 4, listener);

        assertEquals(Arrays.asList("128:46:0"), messages);
    }
}
