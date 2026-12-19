package org.loom.dj;

final class PlaylistControl {
    enum ActionType {
        SELECT_PLAYLIST,
        LOAD_TRACK
    }

    static final class Action {
        final ActionType type;
        final int playlistIndex;
        final int deckIndex;

        private Action(ActionType type, int playlistIndex, int deckIndex) {
            this.type = type;
            this.playlistIndex = playlistIndex;
            this.deckIndex = deckIndex;
        }

        boolean loadsTrack() {
            return type == ActionType.LOAD_TRACK;
        }
    }

    private PlaylistControl() { }

    static Action onOctButton(boolean menuOpen, int activePlaylistIndex, int buttonDeckIndex) {
        requireIndex(activePlaylistIndex);
        requireIndex(buttonDeckIndex);
        return menuOpen
                ? new Action(ActionType.LOAD_TRACK, activePlaylistIndex, buttonDeckIndex)
                : new Action(ActionType.SELECT_PLAYLIST, buttonDeckIndex, -1);
    }

    private static void requireIndex(int index) {
        if (index < 0 || index > 1)
            throw new IllegalArgumentException("Playlist and deck indices must be 0 or 1.");
    }
}
