package org.loom.dj;

import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;
import org.junit.Test;

public class NudgeControlTest {
    @Test
    public void pulseLastsThirtyMillisecondsAndReturnsToNeutral() {
        NudgeControl nudge = new NudgeControl();
        nudge.start(1, 44100);
        for (int i = 0; i < 1323; i++)
            assertEquals(1.005, nudge.nextMultiplier(), 0.0000001);
        assertEquals(1.0, nudge.nextMultiplier(), 0);
    }

    @Test
    public void releaseStopsPulseAndRetriggerDoesNotAccumulate() {
        NudgeControl nudge = new NudgeControl();
        nudge.start(1, 48000);
        assertEquals(1.005, nudge.nextMultiplier(), 0.0000001);
        nudge.cancel();
        assertEquals(1.0, nudge.nextMultiplier(), 0);
        nudge.start(-1, 48000);
        for (int i = 0; i < 1440; i++)
            assertEquals(0.995, nudge.nextMultiplier(), 0.0000001);
        assertEquals(1.0, nudge.nextMultiplier(), 0);
    }

    @Test
    public void retriggerReplacesRatherThanStacksPulse() {
        NudgeControl nudge = new NudgeControl();
        nudge.start(1, 44100);
        nudge.nextMultiplier();
        nudge.start(-1, 44100);
        assertEquals(0.995, nudge.nextMultiplier(), 0.0000001);
    }

    @Test
    public void audioEngineAppliesPulseToBaseRateWithoutSeeking() {
        int sampleRate = 44100;
        EnginePlayer player = new EnginePlayer(null,
                ByteBuffer.allocate(sampleRate * 4 * 5), sampleRate, 2, null);
        player.setSpeed(0.9f);
        player.start();
        float[] mix = new float[1323 * 2];
        for (int i = 0; i < 100; i++) {
            player.startNudge(1);
            player.mixInto(mix, 1323, sampleRate);
        }
        assertEquals(2713, player.getCurrentPosition(), 1);
        player.mixInto(mix, 1323, sampleRate);
        assertEquals(2740, player.getCurrentPosition(), 1);
    }
}
