package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlaylistControlTest {
    @Test
    public void octButtonsChooseBrowsePlaylistWhileMenuIsClosed() {
        PlaylistControl.Action action = PlaylistControl.onOctButton(false, 0, 1);

        assertEquals(PlaylistControl.ActionType.SELECT_PLAYLIST, action.type);
        assertEquals(1, action.playlistIndex);
        assertEquals(-1, action.deckIndex);
        assertFalse(action.loadsTrack());
    }

    @Test
    public void octMinusLoadsActivePlaylistSelectionToDeckA() {
        PlaylistControl.Action action = PlaylistControl.onOctButton(true, 1, 0);

        assertEquals(PlaylistControl.ActionType.LOAD_TRACK, action.type);
        assertEquals(1, action.playlistIndex);
        assertEquals(0, action.deckIndex);
        assertTrue(action.loadsTrack());
    }

    @Test
    public void octPlusLoadsActivePlaylistSelectionToDeckB() {
        PlaylistControl.Action action = PlaylistControl.onOctButton(true, 0, 1);

        assertEquals(PlaylistControl.ActionType.LOAD_TRACK, action.type);
        assertEquals(0, action.playlistIndex);
        assertEquals(1, action.deckIndex);
    }
}
