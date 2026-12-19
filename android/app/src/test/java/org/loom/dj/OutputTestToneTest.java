/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;

public final class OutputTestToneTest {
    @Test
    public void masterPatternContainsFiveBeepPulses() {
        short[] samples = OutputTestTone.masterBeepSamples();
        int channelCount = 2;
        int framesPerBeep = OutputTestTone.SAMPLE_RATE / 4;
        int framesPerGap = OutputTestTone.SAMPLE_RATE / 4;

        assertEquals(2_250 * OutputTestTone.SAMPLE_RATE / 1000 * channelCount, samples.length);
        for (int beep = 0; beep < 5; beep++) {
            int startFrame = beep * (framesPerBeep + framesPerGap);
            assertNotEquals(0, samples[(startFrame + 100) * channelCount]);
            if (beep < 4)
                assertEquals(0, samples[(startFrame + framesPerBeep) * channelCount]);
        }
    }

    @Test
    public void headphonePatternIsOneContinuousThreeSecondTone() {
        short[] samples = OutputTestTone.headphoneToneSamples();

        assertEquals(3_000 * OutputTestTone.SAMPLE_RATE / 1000 * 2, samples.length);
        assertNotEquals(0, samples[100 * 2]);
        assertNotEquals(0, samples[(samples.length / 2) + 100 * 2]);
    }

    @Test
    public void waitsWithSilenceUntilSelectedOutputIsConfirmed() throws Exception {
        FakeOutput output = new FakeOutput(-1, 9, 7);
        OutputTestTone tone = new OutputTestTone(output, 7, new FakeClock());

        tone.play(new short[] { 1, 1, 2, 2 });

        assertEquals(2, output.silentWrites);
        assertEquals(1, output.audibleWrites);
        assertEquals(4096 + 4, output.samplesWritten);
    }

    @Test
    public void neverPlaysToneWhenSelectedRouteCannotBeConfirmed() throws Exception {
        FakeOutput output = new FakeOutput(9);
        OutputTestTone tone = new OutputTestTone(output, 7, new FakeClock());

        try {
            tone.play(new short[] { 1, 1 });
            fail("Expected an unconfirmed-route error");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("did not confirm"));
        }
        assertEquals(0, output.audibleWrites);
        assertTrue(output.silentWrites > 0);
    }

    @Test
    public void stopsSendingToneWhenRouteChanges() throws Exception {
        FakeOutput output = new FakeOutput(7, 7, 9);
        OutputTestTone tone = new OutputTestTone(output, 7, new FakeClock());
        short[] samples = new short[4096];
        Arrays.fill(samples, (short) 1);

        try {
            tone.play(samples);
            fail("Expected a route-change error");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("changed the audio route"));
        }
        assertEquals(1, output.audibleWrites);
        assertEquals(2048, output.samplesWritten);
    }

    private static final class FakeClock implements OutputTestTone.Clock {
        private long now;
        public long nowMillis() { return now += 1000; }
        public void sleep(long millis) { now += millis; }
    }

    private static final class FakeOutput implements OutputTestTone.Output {
        private final int[] routes;
        private int routeIndex;
        int silentWrites;
        int audibleWrites;
        int samplesWritten;

        FakeOutput(int... routes) { this.routes = routes; }
        public void play() {}
        public int routedDeviceId() {
            return routes[Math.min(routeIndex++, routes.length - 1)];
        }
        public int write(short[] samples, int offset, int count) {
            boolean silent = true;
            for (int i = offset; i < offset + count; i++)
                silent &= samples[i] == 0;
            if (silent)
                silentWrites++;
            else
                audibleWrites++;
            samplesWritten += count;
            return count;
        }
        public int playbackHeadPosition() { return samplesWritten / 2; }
        public void release() {}
    }
}
