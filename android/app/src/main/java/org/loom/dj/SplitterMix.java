/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

final class SplitterMix {
    private SplitterMix() {}

    static void combine(float[] master, float[] cue) {
        if (master.length != cue.length || (master.length & 1) != 0)
            throw new IllegalArgumentException("Splitter buffers must contain matching stereo frames.");
        for (int i = 0; i < master.length; i += 2) {
            float monoMaster = (master[i] + master[i + 1]) * 0.5f;
            float monoCue = (cue[i] + cue[i + 1]) * 0.5f;
            master[i] = monoMaster;
            master[i + 1] = monoCue;
        }
    }
}
