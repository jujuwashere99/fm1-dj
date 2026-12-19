/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class BeatGridAnalyzer {
    private double tempoHintBpm;
    private static final int FFT_SIZE = 2048;
    private static final int HOP_SIZE = 512;
    private static final int HALF_FFT_SIZE = FFT_SIZE / 2;
    private static final int MIN_AUDIO_SECONDS = 8;
    private static final int MIN_BEAT_FRAMES = 8;
    private static final int MIN_BPM = 70;
    private static final int MAX_BPM = 180;
    private static final int DYNAMIC_WINDOW_BEATS = 8;
    private static final double WARP_DRIFT_THRESHOLD = 0.02;
    private static final double WARP_CONSISTENCY_THRESHOLD = 0.75;
    private static final double WARP_ONSET_CONFIDENCE_THRESHOLD = 0.35;
    private static final double DOWNBEAT_CONFIDENCE_THRESHOLD = 0.08;
    private static final long MAX_GRID_BEATS = 1_000_000;

    private final int sampleRate;
    private final float[] sampleRing = new float[FFT_SIZE];
    private final double[] window = new double[FFT_SIZE];
    private final int[] bitReversal = new int[FFT_SIZE];
    private final double[] twiddleReal = new double[HALF_FFT_SIZE];
    private final double[] twiddleImaginary = new double[HALF_FFT_SIZE];
    private final double[] real = new double[FFT_SIZE];
    private final double[] imaginary = new double[FFT_SIZE];
    private final double[] previousLogMagnitude = new double[HALF_FFT_SIZE + 1];
    private final double[] chromaScratch = new double[12];
    private final FloatSeries lowFlux = new FloatSeries();
    private final FloatSeries highFlux = new FloatSeries();
    private final FloatSeries lowEnergy = new FloatSeries();
    private final float[][] chroma = new float[12][];
    private int chromaCapacity;
    private int frameCount;
    private int writeIndex;
    private long sampleCount;

    BeatGridAnalyzer(int sampleRate) {
        if (sampleRate <= 0)
            throw new IllegalArgumentException("Sample rate must be positive.");
        this.sampleRate = sampleRate;
        for (int i = 0; i < FFT_SIZE; i++) {
            window[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (FFT_SIZE - 1));
            bitReversal[i] = reverseBits(i, Integer.numberOfTrailingZeros(FFT_SIZE));
        }
        for (int i = 0; i < HALF_FFT_SIZE; i++) {
            double angle = 2 * Math.PI * i / FFT_SIZE;
            twiddleReal[i] = Math.cos(angle);
            twiddleImaginary[i] = -Math.sin(angle);
        }
        ensureChromaCapacity(1024);
    }

    void setTempoHint(double bpm) {
        while (bpm > 0 && bpm < MIN_BPM)
            bpm *= 2;
        while (bpm > MAX_BPM)
            bpm /= 2;
        tempoHintBpm = bpm >= MIN_BPM && bpm <= MAX_BPM ? bpm : 0;
    }

    void addSample(float sample) {
        if (Float.isNaN(sample) || Float.isInfinite(sample))
            sample = 0;
        sampleRing[writeIndex] = Math.max(-1f, Math.min(1f, sample));
        writeIndex = (writeIndex + 1) & (FFT_SIZE - 1);
        sampleCount++;
        if (sampleCount >= FFT_SIZE && (sampleCount - FFT_SIZE) % HOP_SIZE == 0)
            processFrame();
    }

    long sampleCount() {
        return sampleCount;
    }

    BeatGrid analyze(long durationFrames, BeatGrid.Mode mode) {
        if (mode == null)
            throw new IllegalArgumentException("A beat-grid mode is required.");
        if (sampleCount < (long) sampleRate * MIN_AUDIO_SECONDS || frameCount < MIN_BEAT_FRAMES)
            return null;

        double[] odf = combinedOnsetFunction();
        TempoEstimate tempo = estimateTempo(odf);
        if (tempo == null)
            return null;

        double samplesPerBeat = sampleRate * 60.0 / tempo.bpm;
        double analysisDurationFrames = Math.min(sampleCount,
                durationFrames > 0 ? durationFrames : sampleCount);
        double rawPhaseFrame = positiveModulo(
                FFT_SIZE / 2.0 + tempo.phaseFrames * HOP_SIZE, samplesPerBeat);
        long[] phaseBeatFrames = makeFixedBeatFrames(
                rawPhaseFrame, samplesPerBeat, (long) analysisDurationFrames);
        if (phaseBeatFrames.length < MIN_BEAT_FRAMES)
            return null;

        DynamicPath dynamicPath = mode == BeatGrid.Mode.DYNAMIC
                ? trackDynamicBeats(odf, rawPhaseFrame, samplesPerBeat,
                        (long) analysisDurationFrames)
                : null;
        long[] analysisBeatFrames = dynamicPath == null
                ? phaseBeatFrames : dynamicPath.sampleFrames;
        Downbeat downbeat = estimateDownbeat(analysisBeatFrames, odf);
        int anchorIndex = downbeat.confidence >= DOWNBEAT_CONFIDENCE_THRESHOLD
                ? downbeat.beatIndex : 0;
        long phaseFrame = analysisBeatFrames[anchorIndex];
        long downbeatFrame = downbeat.confidence >= DOWNBEAT_CONFIDENCE_THRESHOLD
                ? phaseFrame : -1;
        long totalDurationFrames = durationFrames > 0 ? durationFrames : sampleCount;

        long[] beatFrames;
        BeatGrid.WarpMarker[] warpMarkers;
        if (mode == BeatGrid.Mode.FIXED || dynamicPath == null) {
            beatFrames = makeFixedBeatFrames(phaseFrame, samplesPerBeat, totalDurationFrames);
            warpMarkers = new BeatGrid.WarpMarker[0];
        } else {
            long[] observedFrames = Arrays.copyOfRange(
                    dynamicPath.sampleFrames, anchorIndex, dynamicPath.sampleFrames.length);
            beatFrames = extendDynamicFrames(observedFrames, samplesPerBeat, totalDurationFrames);
            warpMarkers = makeWarpMarkers(observedFrames, dynamicPath.onsetStrengths,
                    anchorIndex, beatFrames, samplesPerBeat, tempo.confidence);
        }
        if (beatFrames.length == 0)
            return null;
        return new BeatGrid(mode, sampleRate, tempo.bpm, samplesPerBeat,
                beatFrames[0], downbeatFrame, totalDurationFrames,
                tempo.confidence, downbeat.confidence, beatFrames, warpMarkers);
    }

    private void processFrame() {
        int firstSample = (writeIndex - FFT_SIZE) & (FFT_SIZE - 1);
        for (int i = 0; i < FFT_SIZE; i++) {
            int sampleIndex = (firstSample + i) & (FFT_SIZE - 1);
            int fftIndex = bitReversal[i];
            real[fftIndex] = sampleRing[sampleIndex] * window[i];
            imaginary[fftIndex] = 0;
        }
        fft();

        Arrays.fill(chromaScratch, 0);
        double lowFluxValue = 0;
        double highFluxValue = 0;
        double bassEnergy = 0;
        int lowMinBin = Math.max(1, (int) Math.ceil(20.0 * FFT_SIZE / sampleRate));
        int lowMaxBin = Math.min(HALF_FFT_SIZE,
                (int) Math.floor(150.0 * FFT_SIZE / sampleRate));
        int highMinBin = Math.max(1, (int) Math.ceil(4000.0 * FFT_SIZE / sampleRate));
        for (int bin = 1; bin <= HALF_FFT_SIZE; bin++) {
            double magnitude = Math.hypot(real[bin], imaginary[bin]);
            double logMagnitude = Math.log1p(magnitude);
            double positiveFlux = Math.max(0, logMagnitude - previousLogMagnitude[bin]);
            double frequency = bin * (double) sampleRate / FFT_SIZE;
            if (bin >= lowMinBin && bin <= lowMaxBin) {
                lowFluxValue += positiveFlux;
                bassEnergy += magnitude;
            }
            if (bin >= highMinBin && frequency > 4000)
                highFluxValue += positiveFlux;
            if (frequency >= 55 && frequency <= 5000) {
                int midiNote = (int) Math.round(69 + 12 * Math.log(frequency / 440.0) / Math.log(2));
                chromaScratch[Math.floorMod(midiNote, 12)] += logMagnitude;
            }
            previousLogMagnitude[bin] = logMagnitude;
        }
        ensureChromaCapacity(frameCount + 1);
        lowFlux.add((float) lowFluxValue);
        highFlux.add((float) highFluxValue);
        lowEnergy.add((float) bassEnergy);
        for (int pitchClass = 0; pitchClass < chroma.length; pitchClass++)
            chroma[pitchClass][frameCount] = (float) chromaScratch[pitchClass];
        frameCount++;
    }

    private void fft() {
        for (int length = 2; length <= FFT_SIZE; length <<= 1) {
            int halfLength = length >> 1;
            int twiddleStep = FFT_SIZE / length;
            for (int start = 0; start < FFT_SIZE; start += length) {
                for (int offset = 0; offset < halfLength; offset++) {
                    int even = start + offset;
                    int odd = even + halfLength;
                    int twiddleIndex = offset * twiddleStep;
                    double oddReal = real[odd] * twiddleReal[twiddleIndex]
                            - imaginary[odd] * twiddleImaginary[twiddleIndex];
                    double oddImaginary = real[odd] * twiddleImaginary[twiddleIndex]
                            + imaginary[odd] * twiddleReal[twiddleIndex];
                    real[odd] = real[even] - oddReal;
                    imaginary[odd] = imaginary[even] - oddImaginary;
                    real[even] += oddReal;
                    imaginary[even] += oddImaginary;
                }
            }
        }
    }

    private double[] combinedOnsetFunction() {
        double[] low = normalizeFlux(lowFlux);
        double[] high = normalizeFlux(highFlux);
        boolean hasLow = hasVariance(low);
        boolean hasHigh = hasVariance(high);
        double[] combined = new double[frameCount];
        for (int i = 0; i < frameCount; i++) {
            if (hasLow && hasHigh)
                combined[i] = low[i] * 0.65 + high[i] * 0.35;
            else if (hasLow)
                combined[i] = low[i];
            else
                combined[i] = high[i];
        }
        return combined;
    }

    private static double[] normalizeFlux(FloatSeries source) {
        double mean = 0;
        for (int i = 0; i < source.size(); i++)
            mean += source.get(i);
        mean /= Math.max(1, source.size());
        double variance = 0;
        for (int i = 0; i < source.size(); i++) {
            double difference = source.get(i) - mean;
            variance += difference * difference;
        }
        double deviation = Math.sqrt(variance / Math.max(1, source.size()));
        double[] normalized = new double[source.size()];
        if (deviation <= 1e-12)
            return normalized;
        for (int i = 0; i < normalized.length; i++)
            normalized[i] = Math.min(8, Math.max(0, (source.get(i) - mean) / deviation));
        return normalized;
    }

    private static boolean hasVariance(double[] values) {
        for (double value : values)
            if (value > 1e-9)
                return true;
        return false;
    }

    private TempoEstimate estimateTempo(double[] odf) {
        int minimumLag = Math.max(2,
                (int) Math.floor(sampleRate * 60.0 / (MAX_BPM * HOP_SIZE)));
        int maximumLag = (int) Math.ceil(sampleRate * 60.0 / (MIN_BPM * HOP_SIZE));
        if (odf.length < maximumLag * 4)
            return null;
        double[] scores = new double[maximumLag - minimumLag + 1];
        int bestIndex = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        double bestCorrelation = 0;
        for (int lag = minimumLag; lag <= maximumLag; lag++) {
            double correlation = autocorrelation(odf, lag);
            double secondHarmonic = autocorrelation(odf, lag * 2);
            double score = correlation + secondHarmonic * 0.35;
            scores[lag - minimumLag] = score;
            if (score > bestScore) {
                bestScore = score;
                bestCorrelation = correlation;
                bestIndex = lag - minimumLag;
            }
        }
        if (tempoHintBpm > 0) {
            double hintLag = sampleRate * 60.0 / (tempoHintBpm * HOP_SIZE);
            bestCorrelation = Math.max(0.08, autocorrelation(odf, (int) Math.round(hintLag)));
            bestIndex = (int) Math.max(0, Math.min(scores.length - 1,
                    Math.round(hintLag) - minimumLag));
            bestScore = Math.max(bestScore, scores[bestIndex]);
            double hinted = refinePeriod(odf, hintLag);
            double hintedPhase = estimatePhase(odf, hinted);
            double hintedConfidence = Math.max(0.3, Math.min(1, bestCorrelation * 0.75 + 0.25));
            return new TempoEstimate(sampleRate * 60.0 / (hinted * HOP_SIZE), hinted,
                    hintedPhase, hintedConfidence);
        }
        if (bestIndex < 0 || bestCorrelation < 0.08)
            return null;
        double offset = bestIndex > 0 && bestIndex < scores.length - 1
                ? parabolicOffset(scores[bestIndex - 1], scores[bestIndex], scores[bestIndex + 1])
                : 0;
        double periodFrames = refinePeriod(odf, minimumLag + bestIndex + offset);
        double bpm = sampleRate * 60.0 / (periodFrames * HOP_SIZE);
        if (bpm < MIN_BPM || bpm > MAX_BPM)
            return null;
        double phaseFrames = estimatePhase(odf, periodFrames);
        double runnerUp = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < scores.length; i++)
            if (Math.abs(i - bestIndex) > 2)
                runnerUp = Math.max(runnerUp, scores[i]);
        double separation = bestScore <= 0 ? 0
                : Math.max(0, (bestScore - Math.max(0, runnerUp)) / bestScore);
        double confidence = Math.max(0, Math.min(1,
                bestCorrelation * 0.75 + separation * 0.25));
        return new TempoEstimate(bpm, periodFrames, phaseFrames, confidence);
    }

    // Hop-granular autocorrelation is only accurate to ~2%, which drifts over a whole track;
    // a comb over the full onset curve pins the period down to a fraction of a percent.
    private static double refinePeriod(double[] odf, double coarse) {
        double best = coarse;
        double bestScore = Double.NEGATIVE_INFINITY;
        double step = coarse * 0.0002;
        int phaseSteps = Math.max(8, (int) Math.round(coarse * 2));
        for (double period = coarse * 0.97; period <= coarse * 1.03; period += step) {
            double scoreForPeriod = Double.NEGATIVE_INFINITY;
            for (int phase = 0; phase < phaseSteps; phase++) {
                double sum = 0;
                for (double position = phase * period / phaseSteps; position < odf.length - 1;
                        position += period) {
                    int index = (int) position;
                    double fraction = position - index;
                    sum += odf[index] * (1 - fraction) + odf[index + 1] * fraction;
                }
                scoreForPeriod = Math.max(scoreForPeriod, sum);
            }
            double normalized = scoreForPeriod * period;
            if (normalized > bestScore) {
                bestScore = normalized;
                best = period;
            }
        }
        return best;
    }

    private static double autocorrelation(double[] values, int lag) {
        if (lag <= 0 || lag >= values.length - 1)
            return 0;
        double mean = 0;
        for (double value : values)
            mean += value;
        mean /= values.length;
        double product = 0;
        double leftEnergy = 0;
        double rightEnergy = 0;
        for (int i = lag; i < values.length; i++) {
            double left = values[i] - mean;
            double right = values[i - lag] - mean;
            product += left * right;
            leftEnergy += left * left;
            rightEnergy += right * right;
        }
        double scale = Math.sqrt(leftEnergy * rightEnergy);
        return scale <= 1e-12 ? 0 : product / scale;
    }

    private static double estimatePhase(double[] odf, double periodFrames) {
        int phaseCount = Math.max(1, (int) Math.ceil(periodFrames));
        double[] scores = new double[phaseCount];
        for (int phase = 0; phase < phaseCount; phase++) {
            double score = 0;
            int count = 0;
            for (double position = phase; position < odf.length; position += periodFrames) {
                score += localMaximum(odf, position);
                count++;
            }
            scores[phase] = count == 0 ? 0 : score / count;
        }
        int best = 0;
        for (int i = 1; i < scores.length; i++)
            if (scores[i] > scores[best])
                best = i;
        int before = Math.floorMod(best - 1, scores.length);
        int after = (best + 1) % scores.length;
        double phase = best + parabolicOffset(scores[before], scores[best], scores[after]);
        return positiveModulo(phase, periodFrames);
    }

    private Downbeat estimateDownbeat(long[] beatFrames, double[] odf) {
        if (beatFrames.length < MIN_BEAT_FRAMES)
            return Downbeat.UNKNOWN;
        double maximumOnset = 0;
        double maximumBass = 0;
        double[] onsetValues = new double[beatFrames.length];
        double[] bassValues = new double[beatFrames.length];
        double[] changeValues = new double[beatFrames.length];
        for (int i = 0; i < beatFrames.length; i++) {
            int frame = onsetFrameForSample(beatFrames[i]);
            if (frame < 0 || frame >= frameCount)
                continue;
            onsetValues[i] = localMaximum(odf, frame);
            bassValues[i] = Math.log1p(lowEnergy.get(frame));
            maximumOnset = Math.max(maximumOnset, onsetValues[i]);
            maximumBass = Math.max(maximumBass, bassValues[i]);
            if (i > 0) {
                int previousFrame = onsetFrameForSample(beatFrames[i - 1]);
                if (previousFrame >= 0 && previousFrame < frameCount)
                    changeValues[i] = chromaChange(previousFrame, frame);
            }
        }
        double[] slotScores = new double[4];
        int[] slotCounts = new int[4];
        for (int i = 0; i < beatFrames.length; i++) {
            int frame = onsetFrameForSample(beatFrames[i]);
            if (frame < 0 || frame >= frameCount)
                continue;
            int slot = i & 3;
            double onset = maximumOnset <= 0 ? 0 : onsetValues[i] / maximumOnset;
            double bass = maximumBass <= 0 ? 0 : bassValues[i] / maximumBass;
            slotScores[slot] += onset * 0.45 + bass * 0.30 + changeValues[i] * 0.25;
            slotCounts[slot]++;
        }
        int bestSlot = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        double secondScore = Double.NEGATIVE_INFINITY;
        for (int slot = 0; slot < slotScores.length; slot++) {
            if (slotCounts[slot] < 2)
                continue;
            double score = slotScores[slot] / slotCounts[slot];
            if (score > bestScore) {
                secondScore = bestScore;
                bestScore = score;
                bestSlot = slot;
            } else {
                secondScore = Math.max(secondScore, score);
            }
        }
        if (bestSlot < 0 || bestScore <= 1e-9)
            return Downbeat.UNKNOWN;
        double confidence = Math.max(0, (bestScore - Math.max(0, secondScore)) / bestScore);
        if (confidence < DOWNBEAT_CONFIDENCE_THRESHOLD)
            return Downbeat.UNKNOWN;
        int beatIndex = bestSlot;
        return new Downbeat(beatIndex, confidence);
    }

    private double chromaChange(int previousFrame, int frame) {
        double dot = 0;
        double previousEnergy = 0;
        double energy = 0;
        for (int pitchClass = 0; pitchClass < chroma.length; pitchClass++) {
            double before = chroma[pitchClass][previousFrame];
            double current = chroma[pitchClass][frame];
            dot += before * current;
            previousEnergy += before * before;
            energy += current * current;
        }
        double scale = Math.sqrt(previousEnergy * energy);
        return scale <= 1e-12 ? 0 : Math.max(0, Math.min(1, 1 - dot / scale));
    }

    private DynamicPath trackDynamicBeats(double[] odf, double rawPhaseFrame,
            double samplesPerBeat, long analysisDurationFrames) {
        int startFrame = onsetFrameForSample(Math.round(rawPhaseFrame));
        if (startFrame < 0 || startFrame >= odf.length)
            return null;
        long availableFrames = Math.max(0, analysisDurationFrames - Math.round(rawPhaseFrame));
        int beatCount = (int) Math.min(MAX_GRID_BEATS,
                Math.floor(availableFrames / samplesPerBeat * 1.5) + 1);
        if (beatCount < MIN_BEAT_FRAMES)
            return null;

        double periodOdfFrames = samplesPerBeat / HOP_SIZE;
        int minimumInterval = Math.max(2, (int) Math.floor(periodOdfFrames * 0.72));
        int maximumInterval = Math.max(minimumInterval + 1,
                (int) Math.ceil(periodOdfFrames * 1.28));
        double[] scores = new double[odf.length];
        int[] previous = new int[odf.length];
        Arrays.fill(scores, Double.NEGATIVE_INFINITY);
        Arrays.fill(previous, -1);
        scores[startFrame] = 0;
        for (int frame = startFrame + minimumInterval; frame < odf.length; frame++) {
            int firstPrevious = Math.max(startFrame, frame - maximumInterval);
            int lastPrevious = frame - minimumInterval;
            double bestScore = Double.NEGATIVE_INFINITY;
            int bestPrevious = -1;
            for (int candidate = firstPrevious; candidate <= lastPrevious; candidate++) {
                if (!Double.isFinite(scores[candidate]))
                    continue;
                int interval = frame - candidate;
                double ratio = interval / periodOdfFrames;
                double penalty = 14 * square(Math.log(ratio));
                double candidateScore = scores[candidate]
                        + Math.log1p(localMaximum(odf, frame)) - penalty;
                if (candidateScore > bestScore) {
                    bestScore = candidateScore;
                    bestPrevious = candidate;
                }
            }
            if (bestPrevious >= 0) {
                scores[frame] = bestScore;
                previous[frame] = bestPrevious;
            }
        }
        int finalFrame = -1;
        double finalScore = Double.NEGATIVE_INFINITY;
        for (int frame = Math.max(startFrame + 1, odf.length - maximumInterval * 2);
                frame < odf.length; frame++) {
            if (scores[frame] > finalScore) {
                finalScore = scores[frame];
                finalFrame = frame;
            }
        }
        if (finalFrame < 0)
            return null;
        int[] reversedPath = new int[beatCount];
        int pathLength = 0;
        int cursor = finalFrame;
        while (cursor >= 0 && pathLength < reversedPath.length) {
            reversedPath[pathLength++] = cursor;
            if (cursor == startFrame)
                break;
            cursor = previous[cursor];
        }
        if (pathLength < MIN_BEAT_FRAMES || reversedPath[pathLength - 1] != startFrame)
            return null;

        long[] sampleFrames = new long[pathLength];
        double[] onsetStrengths = new double[pathLength];
        for (int i = 0; i < pathLength; i++) {
            int frame = reversedPath[pathLength - 1 - i];
            double offset = frame == startFrame ? 0
                    : parabolicOffset(odf[Math.max(0, frame - 1)], odf[frame],
                            odf[Math.min(odf.length - 1, frame + 1)]);
            sampleFrames[i] = Math.round(FFT_SIZE / 2.0 + (frame + offset) * HOP_SIZE);
            onsetStrengths[i] = localMaximum(odf, frame);
        }
        return new DynamicPath(sampleFrames, onsetStrengths);
    }

    private BeatGrid.WarpMarker[] makeWarpMarkers(long[] observedFrames,
            double[] onsetStrengths, int sourceBeatOffset, long[] fullBeatFrames,
            double samplesPerBeat, double tempoConfidence) {
        Map<Long, Long> markers = new TreeMap<>();
        markers.put(0L, fullBeatFrames[0]);
        if (observedFrames.length >= DYNAMIC_WINDOW_BEATS + 1
                && tempoConfidence >= 0.25) {
            boolean[] sustained = new boolean[observedFrames.length - DYNAMIC_WINDOW_BEATS];
            int[] driftSigns = new int[sustained.length];
            for (int start = 0; start < sustained.length; start++) {
                long frameSpan = observedFrames[start + DYNAMIC_WINDOW_BEATS]
                        - observedFrames[start];
                double averageRatio = frameSpan
                        / (DYNAMIC_WINDOW_BEATS * samplesPerBeat);
                int sign = averageRatio > 1 ? 1 : -1;
                int consistent = 0;
                double onset = 0;
                for (int beat = start; beat < start + DYNAMIC_WINDOW_BEATS; beat++) {
                    double intervalRatio = (observedFrames[beat + 1] - observedFrames[beat])
                            / samplesPerBeat;
                    if (Math.abs(intervalRatio - 1) >= WARP_DRIFT_THRESHOLD / 2
                            && (intervalRatio > 1 ? 1 : -1) == sign)
                        consistent++;
                    onset += onsetStrengths[Math.min(onsetStrengths.length - 1,
                            beat + sourceBeatOffset)];
                }
                double consistency = consistent / (double) DYNAMIC_WINDOW_BEATS;
                double meanOnset = onset / DYNAMIC_WINDOW_BEATS;
                sustained[start] = Math.abs(averageRatio - 1) >= WARP_DRIFT_THRESHOLD
                        && consistency >= WARP_CONSISTENCY_THRESHOLD
                        && meanOnset >= WARP_ONSET_CONFIDENCE_THRESHOLD;
                driftSigns[start] = sign;
            }
            int start = 0;
            while (start < sustained.length) {
                if (!sustained[start]) {
                    start++;
                    continue;
                }
                int sign = driftSigns[start];
                int end = start + 1;
                while (end < sustained.length && sustained[end] && driftSigns[end] == sign)
                    end++;
                long firstBeat = start;
                long lastBeat = Math.min(fullBeatFrames.length - 1L,
                        end - 1L + DYNAMIC_WINDOW_BEATS);
                markers.put(firstBeat, fullBeatFrames[(int) firstBeat]);
                markers.put(lastBeat, fullBeatFrames[(int) lastBeat]);
                start = end;
            }
        }
        long finalBeatIndex = fullBeatFrames.length - 1L;
        markers.put(finalBeatIndex, fullBeatFrames[(int) finalBeatIndex]);
        List<BeatGrid.WarpMarker> result = new ArrayList<>();
        for (Map.Entry<Long, Long> marker : markers.entrySet())
            result.add(new BeatGrid.WarpMarker(marker.getKey(), marker.getValue()));
        return result.toArray(new BeatGrid.WarpMarker[0]);
    }

    private long[] extendDynamicFrames(long[] observedFrames, double samplesPerBeat,
            long durationFrames) {
        if (observedFrames.length == 0)
            return observedFrames;
        int count = Math.max(gridBeatCount(observedFrames[0], samplesPerBeat, durationFrames),
                observedFrames.length);
        if (count > MAX_GRID_BEATS)
            throw new IllegalArgumentException("The analyzed track produces too many beat anchors.");
        long[] result = new long[count];
        int copied = Math.min(count, observedFrames.length);
        System.arraycopy(observedFrames, 0, result, 0, copied);
        for (int i = copied; i < count; i++)
            result[i] = Math.round(observedFrames[observedFrames.length - 1]
                    + (i - observedFrames.length + 1) * samplesPerBeat);
        return result;
    }

    private long[] makeFixedBeatFrames(double phaseFrame, double samplesPerBeat,
            long durationFrames) {
        long firstFrame = Math.max(0, Math.round(phaseFrame));
        int count = gridBeatCount(firstFrame, samplesPerBeat, durationFrames);
        long[] frames = new long[count];
        for (int beat = 0; beat < count; beat++)
            frames[beat] = Math.round(phaseFrame + beat * samplesPerBeat);
        return frames;
    }

    private static int gridBeatCount(long phaseFrame, double samplesPerBeat, long durationFrames) {
        if (samplesPerBeat <= 0 || durationFrames < phaseFrame)
            return 0;
        double count = Math.floor((durationFrames - phaseFrame) / samplesPerBeat) + 1;
        if (count > MAX_GRID_BEATS)
            throw new IllegalArgumentException("The analyzed track produces too many beat anchors.");
        return Math.max(1, (int) count);
    }

    private int onsetFrameForSample(long sampleFrame) {
        return (int) Math.round((sampleFrame - FFT_SIZE / 2.0) / HOP_SIZE);
    }

    private static double localMaximum(double[] values, double position) {
        int center = (int) Math.round(position);
        double maximum = 0;
        for (int offset = -1; offset <= 1; offset++) {
            int index = center + offset;
            if (index >= 0 && index < values.length)
                maximum = Math.max(maximum, values[index]);
        }
        return maximum;
    }

    private static double parabolicOffset(double before, double center, double after) {
        double denominator = before - 2 * center + after;
        if (Math.abs(denominator) < 1e-12)
            return 0;
        return Math.max(-0.5, Math.min(0.5, 0.5 * (before - after) / denominator));
    }

    private static double positiveModulo(double value, double divisor) {
        double result = value % divisor;
        return result < 0 ? result + divisor : result;
    }

    private static double square(double value) {
        return value * value;
    }

    private static int reverseBits(int value, int bitCount) {
        int reversed = 0;
        for (int i = 0; i < bitCount; i++) {
            reversed = (reversed << 1) | (value & 1);
            value >>>= 1;
        }
        return reversed;
    }

    private void ensureChromaCapacity(int required) {
        if (required <= chromaCapacity)
            return;
        int capacity = Math.max(required, chromaCapacity * 2);
        for (int pitchClass = 0; pitchClass < chroma.length; pitchClass++)
            chroma[pitchClass] = chroma[pitchClass] == null
                    ? new float[capacity] : Arrays.copyOf(chroma[pitchClass], capacity);
        chromaCapacity = capacity;
    }

    private static final class FloatSeries {
        private float[] values = new float[1024];
        private int size;

        void add(float value) {
            if (size == values.length)
                values = Arrays.copyOf(values, values.length * 2);
            values[size++] = value;
        }

        int size() {
            return size;
        }

        float get(int index) {
            return values[index];
        }
    }

    private static final class TempoEstimate {
        final double bpm;
        final double periodFrames;
        final double phaseFrames;
        final double confidence;

        TempoEstimate(double bpm, double periodFrames, double phaseFrames, double confidence) {
            this.bpm = bpm;
            this.periodFrames = periodFrames;
            this.phaseFrames = phaseFrames;
            this.confidence = confidence;
        }
    }

    private static final class Downbeat {
        static final Downbeat UNKNOWN = new Downbeat(0, 0);
        final int beatIndex;
        final double confidence;

        Downbeat(int beatIndex, double confidence) {
            this.beatIndex = beatIndex;
            this.confidence = confidence;
        }
    }

    private static final class DynamicPath {
        final long[] sampleFrames;
        final double[] onsetStrengths;

        DynamicPath(long[] sampleFrames, double[] onsetStrengths) {
            this.sampleFrames = sampleFrames;
            this.onsetStrengths = onsetStrengths;
        }
    }
}
