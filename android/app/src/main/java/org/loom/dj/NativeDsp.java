package org.loom.dj;

/** JNI bridge to SoundTouch (LGPL-2.1, vendored in src/main/cpp/soundtouch). */
final class NativeDsp {
    private static final boolean LOADED = load();

    private NativeDsp() {
    }

    private static boolean load() {
        try {
            System.loadLibrary("loomdsp");
            return true;
        } catch (UnsatisfiedLinkError error) {
            return false;
        }
    }

    /** Returns the BPM of a 16-bit PCM file, or 0 when the native library or a tempo is unavailable. */
    static double bpm(String pcmPath, int sampleRate, int channels, long startFrame, long maxFrames) {
        return LOADED ? detectBpm(pcmPath, sampleRate, channels, startFrame, maxFrames) : 0;
    }

    private static native double detectBpm(String pcmPath, int sampleRate, int channels,
            long startFrame, long maxFrames);

    static boolean available() {
        return LOADED;
    }

    static long stretchCreate(int sampleRate, int channels) {
        return LOADED ? nativeStretchCreate(sampleRate, channels) : 0;
    }

    static void stretchDestroy(long handle) {
        if (LOADED && handle != 0)
            nativeStretchDestroy(handle);
    }

    static void stretchTempo(long handle, double tempo) {
        nativeStretchTempo(handle, tempo);
    }

    static void stretchClear(long handle) {
        nativeStretchClear(handle);
    }

    static void stretchPut(long handle, float[] interleaved, int frames) {
        nativeStretchPut(handle, interleaved, frames);
    }

    static int stretchReceive(long handle, float[] interleaved, int maxFrames) {
        return nativeStretchReceive(handle, interleaved, maxFrames);
    }

    private static native long nativeStretchCreate(int sampleRate, int channels);
    private static native void nativeStretchDestroy(long handle);
    private static native void nativeStretchTempo(long handle, double tempo);
    private static native void nativeStretchClear(long handle);
    private static native void nativeStretchPut(long handle, float[] interleaved, int frames);
    private static native int nativeStretchReceive(long handle, float[] interleaved, int maxFrames);
}
