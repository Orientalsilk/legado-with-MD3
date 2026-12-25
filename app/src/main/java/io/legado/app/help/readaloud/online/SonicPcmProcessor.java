package io.legado.app.help.readaloud.online;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * 纯 Java 轻量 Sonic WSOLA 变速变调处理器（单声道 16-bit PCM）。
 * 用于为原生协议不支持音高/语速调节的云端引擎（如 OpenAI / Fish / 智谱 / Gemini / MiMo / Polly 等）
 * 提供与宿主 H6.b 一致的全局滑块、单音色微调与角色音调偏移对齐。
 * 当 speed 与 pitch 都在 1.0 的 3% 死区内时零开销直通；只有一个维度需要处理时，另一个维度独立归一。
 */
public final class SonicPcmProcessor {

    private static final int SONIC_MIN_PITCH = 65;
    private static final int SONIC_MAX_PITCH = 400;
    private static final int SONIC_AMDF_FREQ = 4000;

    private final int sampleRate;
    private final float speed;
    private final float pitch;
    private final float rate;
    private final int minPeriod;
    private final int maxPeriod;
    private final int maxRequired;

    private short[] inputBuffer;
    private short[] outputBuffer;
    private short[] pitchBuffer;
    private short[] downSampleBuffer;
    private short[] readBuffer = new short[0];
    private final int[] minDiffScratch = new int[1];
    private final int[] maxDiffScratch = new int[1];

    private int inputBufferSize;
    private int outputBufferSize;
    private int pitchBufferSize;
    private int numInputSamples;
    private int numOutputSamples;
    private int numPitchSamples;
    private int remainingInputToCopy;
    private int prevPeriod;
    private int prevMinDiff;
    private int oldRatePosition;
    private int newRatePosition;
    private boolean hasPendingByte = false;
    private byte pendingByte = 0;

    public SonicPcmProcessor(int sampleRate, float speed, float pitch) {
        this.sampleRate = Math.max(8000, sampleRate);
        float requestedSpeed = isSpeedIdentity(speed) ? 1.0f : speed;
        float requestedPitch = isPitchIdentity(pitch) ? 1.0f : pitch;
        this.speed = Math.max(0.25f, Math.min(4.0f, requestedSpeed));
        this.pitch = Math.max(0.25f, Math.min(4.0f, requestedPitch));
        this.rate = 1.0f;

        this.minPeriod = this.sampleRate / SONIC_MAX_PITCH;
        this.maxPeriod = this.sampleRate / SONIC_MIN_PITCH;
        this.maxRequired = 2 * this.maxPeriod;

        this.inputBufferSize = this.maxRequired;
        this.inputBuffer = new short[this.inputBufferSize];
        this.outputBufferSize = this.maxRequired;
        this.outputBuffer = new short[this.outputBufferSize];
        this.pitchBufferSize = this.maxRequired;
        this.pitchBuffer = new short[this.pitchBufferSize];
        this.downSampleBuffer = new short[this.maxRequired];
    }

    public static boolean isSpeedIdentity(float speed) {
        return Math.abs(speed - 1.0f) < 0.03f;
    }

    public static boolean isPitchIdentity(float pitch) {
        return Math.abs(pitch - 1.0f) < 0.03f;
    }

    public static boolean isIdentity(float speed, float pitch) {
        return isSpeedIdentity(speed) && isPitchIdentity(pitch);
    }

    public byte[] processBytes(byte[] pcm, int offset, int length, boolean flush) {
        if (pcm != null && length > 0 && offset >= 0 && offset <= pcm.length - length) {
            byte[] work = pcm;
            int workOff = offset;
            int workLen = length;
            if (hasPendingByte) {
                work = new byte[length + 1];
                work[0] = pendingByte;
                System.arraycopy(pcm, offset, work, 1, length);
                workOff = 0;
                workLen = work.length;
                hasPendingByte = false;
            }
            int evenLen = workLen & ~1;
            if ((workLen & 1) != 0) {
                pendingByte = work[workOff + evenLen];
                hasPendingByte = true;
            }
            if (evenLen >= 2) {
                writePcmBytesToStream(work, workOff, evenLen);
            }
        }
        if (flush) {
            hasPendingByte = false;
            pendingByte = 0;
            flushStream();
        }
        int avail = samplesAvailable();
        if (avail <= 0) return new byte[0];
        if (readBuffer.length < avail) {
            readBuffer = new short[Math.max(avail, readBuffer.length + (readBuffer.length >> 1) + 64)];
        }
        int read = readShortFromStream(readBuffer, avail);
        if (read <= 0) return new byte[0];
        byte[] outBytes = new byte[read << 1];
        for (int i = 0; i < read; i++) {
            short sample = readBuffer[i];
            outBytes[i << 1] = (byte) (sample & 0xFF);
            outBytes[(i << 1) + 1] = (byte) ((sample >>> 8) & 0xFF);
        }
        return outBytes;
    }

    private void writePcmBytesToStream(byte[] pcm, int offset, int length) {
        if (pcm == null || length <= 0) return;
        if (offset < 0 || length < 0 || offset > pcm.length - length) {
            throw new IndexOutOfBoundsException("Invalid PCM input range");
        }
        int sampleCount = length >> 1;
        allocateStreamBuffers(sampleCount, true);
        int target = numInputSamples;
        for (int i = 0; i < sampleCount; i++) {
            int byteIndex = offset + (i << 1);
            int low = pcm[byteIndex] & 0xFF;
            int high = pcm[byteIndex + 1];
            inputBuffer[target + i] = (short) ((high << 8) | low);
        }
        numInputSamples += sampleCount;
        processStreamInput();
    }

    public int samplesAvailable() {
        return numOutputSamples;
    }

    private void allocateStreamBuffers(int newSamplesNeeded, boolean isInput) {
        if (isInput) {
            int needed = numInputSamples + newSamplesNeeded;
            if (needed > inputBufferSize) {
                inputBufferSize += (inputBufferSize >> 1) + newSamplesNeeded;
                inputBuffer = Arrays.copyOf(inputBuffer, inputBufferSize);
            }
        } else {
            int needed = numOutputSamples + newSamplesNeeded;
            if (needed > outputBufferSize) {
                outputBufferSize += (outputBufferSize >> 1) + newSamplesNeeded;
                outputBuffer = Arrays.copyOf(outputBuffer, outputBufferSize);
            }
        }
    }

    private void enlargePitchBufferIfNeeded(int newSamplesNeeded) {
        int needed = numPitchSamples + newSamplesNeeded;
        if (needed > pitchBufferSize) {
            pitchBufferSize += (pitchBufferSize >> 1) + newSamplesNeeded;
            pitchBuffer = Arrays.copyOf(pitchBuffer, pitchBufferSize);
        }
    }

    public void writeShortToStream(short[] samples, int numSamples) {
        if (numSamples <= 0) return;
        allocateStreamBuffers(numSamples, true);
        System.arraycopy(samples, 0, inputBuffer, numInputSamples, numSamples);
        numInputSamples += numSamples;
        processStreamInput();
    }

    public int readShortFromStream(short[] samples, int maxSamples) {
        int count = Math.min(numOutputSamples, maxSamples);
        if (count <= 0) return 0;
        System.arraycopy(outputBuffer, 0, samples, 0, count);
        int rem = numOutputSamples - count;
        if (rem > 0) {
            System.arraycopy(outputBuffer, count, outputBuffer, 0, rem);
        }
        numOutputSamples = rem;
        return count;
    }

    public void flushStream() {
        int remainingSamples = numInputSamples;
        float s = speed / pitch;
        float r = rate * pitch;
        int expectedOutputSamples = numOutputSamples + (int) ((remainingSamples / s + numPitchSamples) / r + 0.5f);

        allocateStreamBuffers(remainingSamples + 2 * maxRequired, true);
        Arrays.fill(inputBuffer, remainingSamples, remainingSamples + 2 * maxRequired, (short) 0);
        numInputSamples += 2 * maxRequired;
        processStreamInput();
        if (numOutputSamples > expectedOutputSamples) {
            numOutputSamples = expectedOutputSamples;
        }
        numInputSamples = 0;
        remainingInputToCopy = 0;
        numPitchSamples = 0;
    }

    private void removeInputSamples(int position) {
        int rem = numInputSamples - position;
        if (rem > 0) {
            System.arraycopy(inputBuffer, position, inputBuffer, 0, rem);
        }
        numInputSamples = rem;
    }

    private void copyToOutput(short[] samples, int offset, int numSamples) {
        allocateStreamBuffers(numSamples, false);
        System.arraycopy(samples, offset, outputBuffer, numOutputSamples, numSamples);
        numOutputSamples += numSamples;
    }

    private int copyInputToOutput(int position) {
        int numSamples = Math.min(maxRequired, remainingInputToCopy);
        copyToOutput(inputBuffer, position, numSamples);
        remainingInputToCopy -= numSamples;
        return numSamples;
    }

    private void downSampleInput(short[] samples, int offset, int skip) {
        int numSamples = maxRequired / skip;
        for (int i = 0; i < numSamples; i++) {
            int value = 0;
            for (int j = 0; j < skip; j++) {
                value += samples[offset + i * skip + j];
            }
            downSampleBuffer[i] = (short) (value / skip);
        }
    }

    private int findPitchPeriodInRange(short[] samples, int offset, int minP, int maxP, int[] retMinDiff, int[] retMaxDiff) {
        int bestPeriod = 0;
        int worstPeriod = 255;
        long minDiff = 1L;
        long maxDiff = 0L;

        for (int period = minP; period <= maxP; period++) {
            long diff = 0L;
            for (int i = 0; i < period; i++) {
                short sVal = samples[offset + i];
                short pVal = samples[offset + period + i];
                diff += Math.abs(sVal - pVal);
            }
            if (diff * bestPeriod < minDiff * period) {
                minDiff = diff;
                bestPeriod = period;
            }
            if (diff * worstPeriod > maxDiff * period) {
                maxDiff = diff;
                worstPeriod = period;
            }
        }
        retMinDiff[0] = bestPeriod > 0 ? (int) (minDiff / bestPeriod) : 0;
        retMaxDiff[0] = worstPeriod > 0 ? (int) (maxDiff / worstPeriod) : 0;
        return bestPeriod;
    }

    private boolean prevPeriodBetter(int minDiff, int maxDiff, boolean preferNewPeriod) {
        if (minDiff == 0 || prevPeriod == 0) return false;
        if (preferNewPeriod) {
            if (maxDiff > minDiff * 3) return false;
            if (minDiff * 2 <= prevMinDiff * 3) return false;
        } else {
            if (minDiff <= prevMinDiff) return false;
        }
        return true;
    }

    private int findPitchPeriod(short[] samples, int offset, boolean preferNewPeriod) {
        int skip = sampleRate > SONIC_AMDF_FREQ ? (sampleRate / SONIC_AMDF_FREQ) : 1;
        int period;
        if (skip == 1) {
            period = findPitchPeriodInRange(samples, offset, minPeriod, maxPeriod,
                    minDiffScratch, maxDiffScratch);
        } else {
            downSampleInput(samples, offset, skip);
            period = findPitchPeriodInRange(downSampleBuffer, 0, minPeriod / skip, maxPeriod / skip,
                    minDiffScratch, maxDiffScratch);
            if (skip != 1) {
                period *= skip;
                int minP = Math.max(minPeriod, period - (skip << 2));
                int maxP = Math.min(maxPeriod, period + (skip << 2));
                period = findPitchPeriodInRange(samples, offset, minP, maxP,
                        minDiffScratch, maxDiffScratch);
            }
        }
        int retPeriod = prevPeriodBetter(minDiffScratch[0], maxDiffScratch[0], preferNewPeriod) ? prevPeriod : period;
        prevMinDiff = minDiffScratch[0];
        prevPeriod = period;
        return retPeriod;
    }

    private static void overlapAdd(int numSamples, short[] out, int outPos, short[] rampDown, int downPos, short[] rampUp, int upPos) {
        for (int t = 0; t < numSamples; t++) {
            out[outPos + t] = (short) ((rampDown[downPos + t] * (numSamples - t) + rampUp[upPos + t] * t) / numSamples);
        }
    }

    private int skipPitchPeriod(short[] samples, int position, float speedVal, int period) {
        int newSamples;
        if (speedVal >= 2.0f) {
            newSamples = (int) (period / (speedVal - 1.0f));
        } else {
            newSamples = period;
            remainingInputToCopy = (int) (period * (2.0f - speedVal) / (speedVal - 1.0f));
        }
        allocateStreamBuffers(newSamples, false);
        overlapAdd(newSamples, outputBuffer, numOutputSamples, samples, position, samples, position + period);
        numOutputSamples += newSamples;
        return newSamples;
    }

    private int insertPitchPeriod(short[] samples, int position, float speedVal, int period) {
        int newSamples;
        if (speedVal < 0.5f) {
            newSamples = (int) (period * speedVal / (1.0f - speedVal));
        } else {
            newSamples = period;
            remainingInputToCopy = (int) (period * (2.0f * speedVal - 1.0f) / (1.0f - speedVal));
        }
        allocateStreamBuffers(period + newSamples, false);
        System.arraycopy(samples, position, outputBuffer, numOutputSamples, period);
        overlapAdd(newSamples, outputBuffer, numOutputSamples + period, samples, position + period, samples, position);
        numOutputSamples += period + newSamples;
        return newSamples;
    }

    private void changeSpeed(float speedVal) {
        if (numInputSamples < maxRequired) return;
        int position = 0;
        do {
            if (remainingInputToCopy > 0) {
                position += copyInputToOutput(position);
            } else {
                int period = findPitchPeriod(inputBuffer, position, true);
                if (speedVal > 1.0f) {
                    position += period + skipPitchPeriod(inputBuffer, position, speedVal, period);
                } else {
                    position += insertPitchPeriod(inputBuffer, position, speedVal, period);
                }
            }
        } while (position + maxRequired <= numInputSamples);
        removeInputSamples(position);
    }

    private void moveNewSamplesToPitchBuffer(int originalNumOutputSamples) {
        int numSamples = numOutputSamples - originalNumOutputSamples;
        if (numSamples <= 0) return;
        enlargePitchBufferIfNeeded(numSamples);
        System.arraycopy(outputBuffer, originalNumOutputSamples, pitchBuffer, numPitchSamples, numSamples);
        numOutputSamples = originalNumOutputSamples;
        numPitchSamples += numSamples;
    }

    private void removePitchSamples(int numSamples) {
        if (numSamples <= 0) return;
        int rem = numPitchSamples - numSamples;
        if (rem > 0) {
            System.arraycopy(pitchBuffer, numSamples, pitchBuffer, 0, rem);
        }
        numPitchSamples = rem;
    }

    private static short interpolate(short[] in, int pos, int oldRatePos, int oldSampleRate, int newRatePos, int newSampleRate) {
        short left = in[pos];
        short right = in[pos + 1];
        int rightPosition = newRatePos * oldSampleRate - oldRatePos * newSampleRate;
        if (rightPosition < 0) rightPosition = 0;
        if (rightPosition > newSampleRate) rightPosition = newSampleRate;
        int leftPosition = newSampleRate - rightPosition;
        return (short) ((leftPosition * left + rightPosition * right) / newSampleRate);
    }

    private void adjustRate(float rateVal, int originalNumOutputSamples) {
        int newSampleRate = Math.max(1000, (int) (sampleRate / rateVal));
        int oldSampleRate = sampleRate;
        while (newSampleRate > (1 << 14) || oldSampleRate > (1 << 14)) {
            newSampleRate >>= 1;
            oldSampleRate >>= 1;
        }
        if (numOutputSamples == originalNumOutputSamples) return;
        moveNewSamplesToPitchBuffer(originalNumOutputSamples);
        int position = 0;
        for (; position < numPitchSamples - 1; position++) {
            while ((oldRatePosition + 1) * newSampleRate > newRatePosition * oldSampleRate) {
                allocateStreamBuffers(1, false);
                outputBuffer[numOutputSamples++] = interpolate(pitchBuffer, position, oldRatePosition, oldSampleRate, newRatePosition, newSampleRate);
                newRatePosition++;
            }
            oldRatePosition++;
            if (oldRatePosition == oldSampleRate) {
                oldRatePosition = 0;
                newRatePosition = 0;
            }
        }
        removePitchSamples(position);
    }

    private void processStreamInput() {
        int originalNumOutputSamples = numOutputSamples;
        float s = speed / pitch;
        float r = rate * pitch;
        if (s > 1.00001f || s < 0.99999f) {
            changeSpeed(s);
        } else {
            copyToOutput(inputBuffer, 0, numInputSamples);
            numInputSamples = 0;
        }
        if (r != 1.0f) {
            adjustRate(r, originalNumOutputSamples);
        }
    }
}
