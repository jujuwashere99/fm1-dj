package org.loom.dj;

final class MidiDeckControl {
    static final int TEMPO_A_CC = 20;
    static final int TEMPO_B_CC = 21;
    static final int FADER_A_CC = 22;
    static final int FADER_B_CC = 23;
    static final int TEMPO_A_STEP_CC = 104;
    static final int TEMPO_B_STEP_CC = 105;
    static final int PLAY_A_NOTE = 46;
    static final int PLAY_B_NOTE = 47;

    private MidiDeckControl() { }

    static int controlForCc(int controller) {
        switch (controller) {
            case TEMPO_A_CC:
                return 0;
            case TEMPO_B_CC:
                return 1;
            case FADER_A_CC:
                return 2;
            case FADER_B_CC:
                return 3;
            default:
                return -1;
        }
    }

    static int deckForControl(int control) {
        switch (control) {
            case 0:
            case 2:
                return 0;
            case 1:
            case 3:
                return 1;
            default:
                return -1;
        }
    }

    static boolean isTempoControl(int control) {
        return control == 0 || control == 1;
    }

    static int deckForTempoStepCc(int controller) {
        if (controller == TEMPO_A_STEP_CC)
            return 0;
        if (controller == TEMPO_B_STEP_CC)
            return 1;
        return -1;
    }

    static int deckForPlayNote(int note) {
        if (note == PLAY_A_NOTE)
            return 0;
        if (note == PLAY_B_NOTE)
            return 1;
        return -1;
    }
}
