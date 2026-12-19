#include <jni.h>
#include <cstdio>
#include <vector>

#include "BPMDetect.h"
#include "SoundTouch.h"

// Reads raw 16-bit little-endian PCM and returns SoundTouch's BPM estimate, or 0 when none.
extern "C" JNIEXPORT jdouble JNICALL
Java_org_loom_dj_NativeDsp_detectBpm(JNIEnv *env, jclass, jstring path, jint sampleRate,
                                     jint channels, jlong startFrame, jlong maxFrames) {
    const char *utf = env->GetStringUTFChars(path, nullptr);
    FILE *file = fopen(utf, "rb");
    env->ReleaseStringUTFChars(path, utf);
    if (file == nullptr || sampleRate <= 0 || channels < 1 || channels > 2)
        return 0;

    soundtouch::BPMDetect detector(channels, sampleRate);
    const size_t chunkFrames = 8192;
    std::vector<short> raw(chunkFrames * channels);
    std::vector<float> samples(chunkFrames * channels);

    fseek(file, static_cast<long>(startFrame) * channels * 2, SEEK_SET);
    jlong remaining = maxFrames;
    while (remaining > 0) {
        size_t want = remaining < static_cast<jlong>(chunkFrames)
                              ? static_cast<size_t>(remaining) : chunkFrames;
        size_t got = fread(raw.data(), sizeof(short) * channels, want, file);
        if (got == 0)
            break;
        for (size_t i = 0; i < got * channels; i++)
            samples[i] = raw[i] / 32768.0f;
        detector.inputSamples(samples.data(), static_cast<int>(got));
        remaining -= static_cast<jlong>(got);
    }
    fclose(file);
    return detector.getBpm();
}

// Streaming time-stretch (tempo change without pitch change) used for key-locked playback.
extern "C" JNIEXPORT jlong JNICALL
Java_org_loom_dj_NativeDsp_nativeStretchCreate(JNIEnv *, jclass, jint sampleRate, jint channels) {
    auto *st = new soundtouch::SoundTouch();
    st->setSampleRate(static_cast<uint>(sampleRate));
    st->setChannels(static_cast<uint>(channels));
    st->setSetting(SETTING_USE_QUICKSEEK, 1);
    st->setSetting(SETTING_USE_AA_FILTER, 0);
    return reinterpret_cast<jlong>(st);
}

extern "C" JNIEXPORT void JNICALL
Java_org_loom_dj_NativeDsp_nativeStretchDestroy(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<soundtouch::SoundTouch *>(handle);
}

extern "C" JNIEXPORT void JNICALL
Java_org_loom_dj_NativeDsp_nativeStretchTempo(JNIEnv *, jclass, jlong handle, jdouble tempo) {
    reinterpret_cast<soundtouch::SoundTouch *>(handle)->setTempo(tempo);
}

extern "C" JNIEXPORT void JNICALL
Java_org_loom_dj_NativeDsp_nativeStretchClear(JNIEnv *, jclass, jlong handle) {
    reinterpret_cast<soundtouch::SoundTouch *>(handle)->clear();
}

extern "C" JNIEXPORT void JNICALL
Java_org_loom_dj_NativeDsp_nativeStretchPut(JNIEnv *env, jclass, jlong handle, jfloatArray data,
                                      jint frames) {
    jfloat *samples = env->GetFloatArrayElements(data, nullptr);
    reinterpret_cast<soundtouch::SoundTouch *>(handle)->putSamples(samples, static_cast<uint>(frames));
    env->ReleaseFloatArrayElements(data, samples, JNI_ABORT);
}

extern "C" JNIEXPORT jint JNICALL
Java_org_loom_dj_NativeDsp_nativeStretchReceive(JNIEnv *env, jclass, jlong handle, jfloatArray out,
                                          jint maxFrames) {
    jfloat *samples = env->GetFloatArrayElements(out, nullptr);
    uint got = reinterpret_cast<soundtouch::SoundTouch *>(handle)->receiveSamples(
            samples, static_cast<uint>(maxFrames));
    env->ReleaseFloatArrayElements(out, samples, 0);
    return static_cast<jint>(got);
}