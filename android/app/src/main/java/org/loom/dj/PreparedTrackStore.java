/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

final class PreparedTrackStore {
    private PreparedTrackStore() { }

    static synchronized String install(Context context, File bundle, String folderName) throws IOException {
        PreparedBundle.safeFolderPath(folderName);
        File root = new File(context.getFilesDir(), "track-library");
        if (!root.isDirectory() && !root.mkdirs())
            throw new IOException("Could not create the app's track library.");
        File canonicalRoot = root.getCanonicalFile();
        File directory = new File(canonicalRoot, folderName).getCanonicalFile();
        if (!directory.getPath().startsWith(canonicalRoot.getPath() + File.separator))
            throw new IOException("Invalid destination folder.");
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Could not create the destination folder.");
        PreparedBundle prepared = PreparedBundle.stage(bundle, directory);
        File destination = new File(directory, prepared.name);
        boolean installed = false;
        boolean created = false;
        try {
            if (destination.exists() || !prepared.stagedAudio.renameTo(destination))
                throw new IOException("Could not add the track without replacing an existing file.");
            created = true;
            String identity = Uri.fromFile(destination).toString();
            WaveformCache.write(new File(context.getFilesDir(), "waveforms"),
                    identity, prepared.waveform);
            File grids = new File(context.getFilesDir(), "beatgrids");
            BeatGridCache.write(grids, identity, prepared.fixed);
            BeatGridCache.write(grids, identity, prepared.dynamic);
            android.content.SharedPreferences prefs =
                    context.getSharedPreferences("loom_dj", Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor editor = prefs.edit()
                    .putFloat("bpm-v2:" + identity, (float) prepared.fixed.bpm);
            if (prepared.cues != null) {
                long[] embedded = prepared.name.toLowerCase(Locale.ROOT).endsWith(".mp3")
                        ? SeratoCueTags.read(context.getContentResolver(),
                                Uri.fromFile(destination), prepared.name) : null;
                for (int i = 0; i < prepared.cues.length; i++) {
                    String key = "cue:" + identity + ":" + i;
                    if (!prefs.contains(key))
                        editor.putLong(key, embedded != null && embedded[i] >= 0
                                ? embedded[i] : prepared.cues[i]);
                }
            }
            if (!editor.commit())
                throw new IOException("Could not save the track BPM and cues.");
            installed = true;
            return prepared.name;
        } finally {
            if (prepared.stagedAudio.exists() && !prepared.stagedAudio.delete())
                throw new IOException("Could not remove temporary audio after import.");
            if (!installed && created && destination.exists() && !destination.delete())
                throw new IOException("Could not roll back an incomplete track import.");
        }
    }
}
