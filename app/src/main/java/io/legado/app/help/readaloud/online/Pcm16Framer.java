package io.legado.app.help.readaloud.online;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Stateful 16-bit mono PCM chunk framer:
 * 1) Carries odd trailing bytes across arbitrary network chunk boundaries.
 * 2) Resamples with continuous fractional phase across chunks when srcRate != targetRate.
 * 3) Drops leading all-silence chunks only before first audible PCM, using strict AND criteria.
 * 4) Applies 4ms edge fade-in on first chunk and 4ms fade-out on finish().
 */
public final class Pcm16Framer {

    public interface Output {
        void onFirstChunk(int targetRate);
        void onPcm(byte[] pcm, int offset, int length);
    }

    private final int srcRate;
    private final int targetRate;
    private final int fadeTailBytes;

    private final byte[] carry = new byte[2];
    private int carryLen = 0;
    private byte[] tailHold = new byte[0];
    private boolean sentAny = false;

    // Stateful linear resampler state
    private boolean hasPrevSample = false;
    private short prevSample = 0;
    private double phasePos = 0.0;

    public Pcm16Framer(int srcRate, int targetRate) {
        this.srcRate = Math.max(8000, srcRate);
        this.targetRate = Math.max(8000, targetRate);
        this.fadeTailBytes = Math.max(32, ((this.targetRate * 4) / 1000) * 2);
    }

    public boolean hasSentAny() {
        return sentAny;
    }

    public void push(byte[] raw, int offset, int length, Output out) {
        if (raw == null || length <= 0 || out == null) return;
        // The common network path has no pending odd byte and starts at offset zero:
        // reuse the network buffer instead of allocating and copying the whole chunk.
        int combinedLength = carryLen + length;
        byte[] combined;
        if (carryLen > 0) {
            combined = new byte[combinedLength];
            System.arraycopy(carry, 0, combined, 0, carryLen);
            System.arraycopy(raw, offset, combined, carryLen, length);
        } else if (offset == 0) {
            combined = raw;
        } else {
            combined = Arrays.copyOfRange(raw, offset, offset + length);
        }
        int usable = combinedLength & ~1;
        carryLen = combinedLength - usable;
        if (carryLen > 0) {
            carry[0] = combined[usable];
        }
        if (usable <= 0) return;

        byte[] pcm = (usable == combined.length) ? combined : Arrays.copyOf(combined, usable);
        if (srcRate != targetRate) {
            pcm = resampleStateful(pcm);
            if (pcm.length == 0) return;
        }

        byte[] merged = new byte[tailHold.length + pcm.length];
        if (tailHold.length > 0) {
            System.arraycopy(tailHold, 0, merged, 0, tailHold.length);
        }
        System.arraycopy(pcm, 0, merged, tailHold.length, pcm.length);

        if (merged.length > fadeTailBytes) {
            int emitLen = (merged.length - fadeTailBytes) & ~1;
            if (emitLen > 0) {
                tailHold = Arrays.copyOfRange(merged, emitLen, merged.length);
                if (!sentAny) {
                    if (isAllZeroPcm16(merged, 0, emitLen)) return;
                    applyEdgeFadePcm16Mono(merged, 0, emitLen, targetRate, true, false);
                    out.onFirstChunk(targetRate);
                    sentAny = true;
                }
                // Keep the callback buffer tightly sized: downstream TTS callbacks
                // accept byte[] rather than offset/length and otherwise copy this slice again.
                byte[] emit = (emitLen == merged.length)
                        ? merged : Arrays.copyOf(merged, emitLen);
                out.onPcm(emit, 0, emit.length);
            } else {
                tailHold = merged;
            }
        } else {
            tailHold = merged;
        }
    }

    public boolean finish(Output out) {
        return finish(out, true);
    }

    public boolean finish(Output out, boolean fadeOut) {
        if (out == null) return sentAny;
        if (tailHold.length >= 2) {
            int evenTail = tailHold.length & ~1;
            byte[] finalPcm = (evenTail == tailHold.length) ? tailHold : Arrays.copyOf(tailHold, evenTail);
            tailHold = new byte[0];
            if (!sentAny && isAllZeroPcm16(finalPcm)) {
                return false;
            }
            if (!sentAny) {
                out.onFirstChunk(targetRate);
            }
            applyEdgeFadePcm16Mono(finalPcm, targetRate, !sentAny, fadeOut);
            out.onPcm(finalPcm, 0, finalPcm.length);
            sentAny = true;
        }
        return sentAny;
    }

    private byte[] resampleStateful(byte[] inPcm) {
        int inSamples = inPcm.length / 2;
        if (inSamples <= 0) return new byte[0];
        short[] cur = new short[inSamples];
        ByteBuffer.wrap(inPcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(cur);

        double step = (double) srcRate / (double) targetRate;
        int maxOut = (int) Math.ceil((inSamples + 2) / step) + 4;
        short[] outBuf = new short[maxOut];
        int outCount = 0;

        while (phasePos < inSamples - 1) {
            int idx = (int) Math.floor(phasePos);
            double frac = phasePos - idx;
            short s0 = (idx < 0) ? (hasPrevSample ? prevSample : cur[0]) : cur[idx];
            short s1 = (idx + 1 < 0) ? cur[0] : cur[idx + 1];
            double val = s0 + (s1 - s0) * frac;
            int iv = (int) Math.round(val);
            if (iv > 32767) iv = 32767;
            if (iv < -32768) iv = -32768;
            outBuf[outCount++] = (short) iv;
            phasePos += step;
        }

        prevSample = cur[inSamples - 1];
        hasPrevSample = true;
        phasePos -= inSamples;

        byte[] outBytes = new byte[outCount * 2];
        ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(outBuf, 0, outCount);
        return outBytes;
    }

    public static boolean isAllZeroPcm16(byte[] pcm) {
        return isAllZeroPcm16(pcm, 0, pcm != null ? pcm.length : 0);
    }

    private static boolean isAllZeroPcm16(byte[] pcm, int offset, int length) {
        if (pcm == null || length < 2) return true;
        int samples = length / 2;
        double sumSq = 0.0;
        int loudCount = 0;
        int end = offset + length;
        for (int i = offset; i + 1 < end; i += 2) {
            int s = (short) ((pcm[i] & 0xFF) | ((pcm[i + 1] & 0xFF) << 8));
            int abs = s < 0 ? -s : s;
            sumSq += (double) s * (double) s;
            if (abs > 96) {
                loudCount++;
            }
        }
        double rms = Math.sqrt(sumSq / samples);
        // Require BOTH low RMS and sparse loud samples so soft/whisper speech is preserved
        return rms < 48.0 && loudCount * 200 < samples;
    }

    public static void applyEdgeFadePcm16Mono(byte[] pcm, int sampleRate, boolean fadeIn, boolean fadeOut) {
        applyEdgeFadePcm16Mono(pcm, 0, pcm != null ? pcm.length : 0, sampleRate, fadeIn, fadeOut);
    }

    private static void applyEdgeFadePcm16Mono(byte[] pcm, int offset, int length,
                                                int sampleRate, boolean fadeIn, boolean fadeOut) {
        if ((!fadeIn && !fadeOut) || pcm == null || length < 64) return;
        int totalSamples = length / 2;
        int fadeSamples = Math.min(totalSamples / 4, Math.max(16, (sampleRate * 4) / 1000));
        if (fadeSamples <= 1) return;
        ByteBuffer bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < fadeSamples; i++) {
            float gain = (float) i / (float) fadeSamples;
            if (fadeIn) {
                short s = bb.getShort(offset + i * 2);
                bb.putShort(offset + i * 2, (short) Math.round(s * gain));
            }
            if (fadeOut) {
                int idx = offset + (totalSamples - 1 - i) * 2;
                short s = bb.getShort(idx);
                bb.putShort(idx, (short) Math.round(s * gain));
            }
        }
    }

    private static final int SILENCE_THRESHOLD = 512;

    /**
     * 智能静音裁剪与压缩：
     * - 首尾静音最多保留 40ms；
     * - 句内 >= 160ms 的长静音压缩至 max(原长/4, 60ms)；
     * - 严格按 16-bit 帧对齐，全静音或过短音频原样返回。
     */
    public static byte[] trimAndCompressSilencePcm16Mono(byte[] pcm, int sampleRate) {
        if (pcm == null || sampleRate <= 0) return pcm;
        int evenLen = pcm.length & ~1;
        int frameSamples = Math.max(1, sampleRate / 100); // 10ms per frame
        int frameBytes = frameSamples * 2;
        int totalFrames = evenLen / frameBytes;
        if (totalFrames <= 8) return pcm;

        boolean[] silent = new boolean[totalFrames];
        int firstNonSilent = -1;
        int lastNonSilent = -1;
        for (int fi = 0; fi < totalFrames; fi++) {
            int base = fi * frameBytes;
            boolean isSil = true;
            for (int off = 0; off < frameBytes; off += 2) {
                int lo = pcm[base + off] & 0xFF;
                int hi = pcm[base + off + 1];
                int sample = (hi << 8) | lo;
                if (Math.abs(sample) > SILENCE_THRESHOLD) {
                    isSil = false;
                    break;
                }
            }
            silent[fi] = isSil;
            if (!isSil) {
                if (firstNonSilent == -1) firstNonSilent = fi;
                lastNonSilent = fi;
            }
        }
        if (firstNonSilent == -1) return pcm;

        int startFrame = Math.max(0, firstNonSilent - 4);
        int endFrame = Math.min(totalFrames - 1, lastNonSilent + 4);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((endFrame - startFrame + 1) * frameBytes);
        int fi = startFrame;
        while (fi <= endFrame) {
            if (!silent[fi]) {
                out.write(pcm, fi * frameBytes, frameBytes);
                fi++;
            } else {
                int runStart = fi;
                while (fi <= endFrame && silent[fi]) fi++;
                int runLen = fi - runStart;
                int keep = (runLen >= 16) ? Math.max(6, runLen / 4) : runLen;
                out.write(pcm, runStart * frameBytes, keep * frameBytes);
            }
        }
        int tailRem = evenLen - (totalFrames * frameBytes);
        if (endFrame == totalFrames - 1 && tailRem > 0) {
            out.write(pcm, totalFrames * frameBytes, tailRem);
        }
        byte[] result = out.toByteArray();
        return result.length >= 2 ? result : pcm;
    }

}
