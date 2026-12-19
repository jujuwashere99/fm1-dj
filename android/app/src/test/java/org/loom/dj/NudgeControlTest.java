package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import org.junit.Test;

public class NudgeControlTest {
    @Test
    public void bendPersistsWhileHeldAndProducesUsefulPhaseShift() {
        NudgeControl nudge = new NudgeControl();
        nudge.start(1, 44100);
        double extraFrames = 0;
        for (int i = 0; i < 44100 * 2; i++)
            extraFrames += nudge.nextMultiplier() - 1;
        assertTrue(nudge.active());
        assertEquals(1.04, nudge.nextMultiplier(), 0.0000001);
        assertEquals(80, extraFrames * 1000 / 44100, 1);
    }

    @Test
    public void releaseReturnsSmoothlyToNeutralAndReverseWorks() {
        NudgeControl nudge = new NudgeControl();
        nudge.start(1, 48000);
        for (int i = 0; i < 720; i++)
            nudge.nextMultiplier();
        assertEquals(1.04, nudge.nextMultiplier(), 0.0000001);
        nudge.cancel();
        assertTrue(nudge.active());
        double first = nudge.nextMultiplier();
        assertTrue(first < 1.04 && first > 1.0);
        for (int i = 0; i < 720; i++)
            nudge.nextMultiplier();
        assertFalse(nudge.active());
        assertEquals(1.0, nudge.nextMultiplier(), 0);
        nudge.start(-1, 48000);
        for (int i = 0; i < 720; i++)
            nudge.nextMultiplier();
        assertEquals(0.96, nudge.nextMultiplier(), 0.0000001);
    }

    @Test
    public void reversalRampsWithoutStackingOrJumping() {
        NudgeControl nudge = new NudgeControl();
        nudge.start(1, 44100);
        for (int i = 0; i < 661; i++)
            nudge.nextMultiplier();
        nudge.start(-1, 44100);
        double next = nudge.nextMultiplier();
        assertTrue(next < 1.04 && next > 1.039);
        for (int i = 0; i < 1322; i++)
            nudge.nextMultiplier();
        assertEquals(0.96, nudge.nextMultiplier(), 0.0000001);
    }

    @Test
    public void audioEngineAppliesHeldBendToBaseRateAndRestoresIt() {
        int sampleRate = 44100;
        EnginePlayer player = new EnginePlayer(null,
                ByteBuffer.allocate(sampleRate * 4 * 5), sampleRate, 2, null);
        player.setSpeed(0.9f);
        player.start();
        float[] mix = new float[sampleRate * 2];
        player.startNudge(1);
        player.mixInto(mix, sampleRate, sampleRate);
        player.mixInto(mix, sampleRate, sampleRate);
        assertEquals(1872, player.getCurrentPosition(), 1);
        player.cancelNudge();
        player.mixInto(mix, sampleRate, sampleRate);
        assertEquals(2772, player.getCurrentPosition(), 1);
    }
}
