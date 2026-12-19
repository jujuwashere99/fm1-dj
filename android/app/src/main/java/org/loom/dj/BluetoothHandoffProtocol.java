/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

final class BluetoothHandoffProtocol {
    private BluetoothHandoffProtocol() {}

    static byte[] request(int token) {
        return new byte[]{(byte) 0xF0, 0x7D, 0x46, 0x4C, 0x77, 1,
                (byte) (token & 127), (byte) ((token >> 7) & 127), (byte) 0xF7};
    }

    static byte[] challenge(int token) {
        return new byte[]{(byte) 0xF0, 0x7D, 0x46, 0x4C, 0x78,
                (byte) (token & 127), (byte) ((token >> 7) & 127), (byte) 0xF7};
    }

    static final class Reply {
        final int id;
        final int state;
        Reply(int id, int state) {
            this.id = id;
            this.state = state;
        }
    }

    static final class ReplyParser {
        private final int token;
        private final byte[] frame = new byte[13];
        private int length;
        private boolean active;

        ReplyParser(int token) {
            this.token = token;
        }

        synchronized Reply accept(byte[] bytes, int offset, int count) {
            Reply reply = null;
            for (int i = offset; i < offset + count; i++) {
                int b = bytes[i] & 255;
                if (b >= 0xF8)
                    continue;
                if (b == 0xF0) {
                    active = true;
                    length = 0;
                } else if (active && b == 0xF7) {
                    if (length == 11 && frame[0] == 0x7D && frame[1] == 0x46
                            && frame[2] == 0x4C && frame[3] == 0x77
                            && (frame[9] & 127) == (token & 127)
                            && (frame[10] & 127) == ((token >> 7) & 127)) {
                        int id = frame[4] == 1
                                ? (frame[6] & 127) | ((frame[7] & 127) << 7)
                                        | ((frame[8] & 3) << 14) : -1;
                        reply = new Reply(id, frame[5] & 127);
                    }
                    active = false;
                } else if (active && b < 0x80 && length < frame.length) {
                    frame[length++] = (byte) b;
                } else if (active) {
                    active = false;
                }
            }
            return reply;
        }
    }

    static final class ProofParser {
        private final int token;
        private int status = -1;
        private int first = -1;
        private boolean lowMatched;

        ProofParser(int token) {
            this.token = token;
        }

        synchronized boolean accept(byte[] bytes, int offset, int count) {
            boolean matched = false;
            for (int i = offset; i < offset + count; i++) {
                int b = bytes[i] & 255;
                if (b >= 0xF8)
                    continue;
                if ((b & 0x80) != 0) {
                    status = b == 0xB0 ? b : -1;
                    first = -1;
                } else if (status == 0xB0) {
                    if (first < 0) {
                        first = b;
                    } else {
                        if (first == 27)
                            lowMatched = b == (token & 127);
                        else if (first == 28) {
                            matched |= lowMatched && b == ((token >> 7) & 127);
                            lowMatched = false;
                        }
                        first = -1;
                    }
                }
            }
            return matched;
        }
    }
}
