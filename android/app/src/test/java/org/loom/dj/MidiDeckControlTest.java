package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MidiDeckControlTest {
    @Test
    public void faderControllersRouteToGainControlsForTheirOwnDecks() {
        int faderA = MidiDeckControl.controlForCc(MidiDeckControl.FADER_A_CC);
        int faderB = MidiDeckControl.controlForCc(MidiDeckControl.FADER_B_CC);

        assertEquals(2, faderA);
        assertEquals(3, faderB);
        assertEquals(0, MidiDeckControl.deckForControl(faderA));
        assertEquals(1, MidiDeckControl.deckForControl(faderB));
        assertFalse(MidiDeckControl.isTempoControl(faderA));
        assertFalse(MidiDeckControl.isTempoControl(faderB));
    }

    @Test
    public void playNotesRouteToOnlyTheirAssignedDeck() {
        assertEquals(0, MidiDeckControl.deckForPlayNote(MidiDeckControl.PLAY_A_NOTE));
        assertEquals(1, MidiDeckControl.deckForPlayNote(MidiDeckControl.PLAY_B_NOTE));
        assertEquals(-1, MidiDeckControl.deckForPlayNote(48));
    }

    @Test
    public void tempoControllersRemainSeparateFromFaders() {
        int tempoA = MidiDeckControl.controlForCc(MidiDeckControl.TEMPO_A_CC);
        int tempoB = MidiDeckControl.controlForCc(MidiDeckControl.TEMPO_B_CC);

        assertEquals(0, tempoA);
        assertEquals(1, tempoB);
        assertTrue(MidiDeckControl.isTempoControl(tempoA));
        assertTrue(MidiDeckControl.isTempoControl(tempoB));
    }

    @Test
    public void fineTempoControllersRouteToTheirAssignedDecks() {
        assertEquals(0, MidiDeckControl.deckForTempoStepCc(MidiDeckControl.TEMPO_A_STEP_CC));
        assertEquals(1, MidiDeckControl.deckForTempoStepCc(MidiDeckControl.TEMPO_B_STEP_CC));
        assertEquals(-1, MidiDeckControl.deckForTempoStepCc(MidiDeckControl.FADER_A_CC));
    }
}
