/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.*;
import org.junit.Test;

public class BluetoothHandoffProtocolTest {
    @Test
    public void replyParserAcceptsFragmentedReplyAndRejectsWrongToken() {
        BluetoothHandoffProtocol.ReplyParser parser = new BluetoothHandoffProtocol.ReplyParser(0x1234);
        byte[] frame = {(byte) 0xF0, 0x7D, 0x46, 0x4C, 0x77, 1, 2,
                0x34, 0x24, 2, 0x34, 0x24, (byte) 0xF7};
        assertNull(parser.accept(frame, 0, 5));
        BluetoothHandoffProtocol.Reply reply = parser.accept(frame, 5, frame.length - 5);
        assertNotNull(reply);
        assertEquals(0x9234, reply.id);
        assertEquals(2, reply.state);
        assertNull(new BluetoothHandoffProtocol.ReplyParser(9).accept(frame, 0, frame.length));
    }

    @Test
    public void proofMustArriveOnBothControllersWithTheSameToken() {
        BluetoothHandoffProtocol.ProofParser parser = new BluetoothHandoffProtocol.ProofParser(0x1234);
        byte[] low = {(byte) 0xB0, 27, 0x34};
        byte[] wrong = {(byte) 0xB0, 28, 1};
        byte[] high = {(byte) 0xB0, 28, 0x24};
        assertFalse(parser.accept(low, 0, 2));
        assertFalse(parser.accept(low, 2, 1));
        assertFalse(parser.accept(wrong, 0, wrong.length));
        assertFalse(parser.accept(high, 0, high.length));
        assertFalse(parser.accept(low, 0, low.length));
        assertTrue(parser.accept(high, 0, high.length));
    }
}
