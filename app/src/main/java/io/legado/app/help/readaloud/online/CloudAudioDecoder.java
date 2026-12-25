package io.legado.app.help.readaloud.online;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 音频编解码与 PCM/WAV 转换工具类：
 * 从 CloudAiTtsEngine 拆分，负责 WAV 解析、压缩音频（MP3/OGG/AAC 等）MediaCodec 解码、
 * 声道下混及线性重采样。
 */
public final class CloudAudioDecoder {

    private static final Semaphore DECODER_PERMITS = new Semaphore(2, true);

    private CloudAudioDecoder() {
    }

    public static byte[] pcm16MonoToWav(byte[] pcm, int sampleRate) {
        int totalDataLen = pcm.length + 36;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        header.putInt(totalDataLen);
        header.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        header.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        header.putInt(16);
        header.putShort((short) 1);
        header.putShort((short) 1);
        header.putInt(sampleRate);
        header.putInt(sampleRate * 2);
        header.putShort((short) 2);
        header.putShort((short) 16);
        header.put("data".getBytes(StandardCharsets.US_ASCII));
        header.putInt(pcm.length);

        byte[] wav = new byte[44 + pcm.length];
        System.arraycopy(header.array(), 0, wav, 0, 44);
        System.arraycopy(pcm, 0, wav, 44, pcm.length);
        return wav;
    }

    public static final int ENCODING_PCM_24BIT_PACKED = 21;
    public static final int ENCODING_PCM_32BIT = 22;
    private static final String KEY_PCM_ENCODING_COMPAT = "pcm-encoding";

    public static boolean isSupportedPcmEncoding(int audioFormat) {
        return audioFormat == AudioFormat.ENCODING_PCM_16BIT
                || audioFormat == AudioFormat.ENCODING_DEFAULT
                || audioFormat == AudioFormat.ENCODING_PCM_8BIT
                || audioFormat == AudioFormat.ENCODING_PCM_FLOAT
                || audioFormat == ENCODING_PCM_24BIT_PACKED
                || audioFormat == ENCODING_PCM_32BIT;
    }

    public static int bytesPerSampleForEncoding(int audioFormat) {
        switch (audioFormat) {
            case AudioFormat.ENCODING_PCM_8BIT:
                return 1;
            case AudioFormat.ENCODING_PCM_16BIT:
            case AudioFormat.ENCODING_DEFAULT:
                return 2;
            case ENCODING_PCM_24BIT_PACKED:
                return 3;
            case AudioFormat.ENCODING_PCM_FLOAT:
            case ENCODING_PCM_32BIT:
                return 4;
            default:
                return 0;
        }
    }

    public static String describePcmEncoding(int audioFormat) {
        switch (audioFormat) {
            case AudioFormat.ENCODING_DEFAULT:
                return "PCM_DEFAULT";
            case AudioFormat.ENCODING_PCM_16BIT:
                return "PCM_16BIT";
            case AudioFormat.ENCODING_PCM_8BIT:
                return "PCM_8BIT";
            case AudioFormat.ENCODING_PCM_FLOAT:
                return "PCM_FLOAT";
            case ENCODING_PCM_24BIT_PACKED:
                return "PCM_24BIT";
            case ENCODING_PCM_32BIT:
                return "PCM_32BIT";
            default:
                return "UNKNOWN(" + audioFormat + ")";
        }
    }

    private static int readSampleAsPcm16(byte[] src, int pos, int audioFormat) {
        switch (audioFormat) {
            case AudioFormat.ENCODING_PCM_8BIT:
                return ((src[pos] & 0xFF) - 128) << 8;
            case AudioFormat.ENCODING_PCM_16BIT:
            case AudioFormat.ENCODING_DEFAULT:
                return (short) ((src[pos] & 0xFF) | ((src[pos + 1] & 0xFF) << 8));
            case ENCODING_PCM_24BIT_PACKED: {
                int v24 = (src[pos] & 0xFF)
                        | ((src[pos + 1] & 0xFF) << 8)
                        | (src[pos + 2] << 16);
                return v24 >> 8;
            }
            case ENCODING_PCM_32BIT: {
                int v32 = (src[pos] & 0xFF)
                        | ((src[pos + 1] & 0xFF) << 8)
                        | ((src[pos + 2] & 0xFF) << 16)
                        | (src[pos + 3] << 24);
                return v32 >> 16;
            }
            case AudioFormat.ENCODING_PCM_FLOAT: {
                int bits = (src[pos] & 0xFF)
                        | ((src[pos + 1] & 0xFF) << 8)
                        | ((src[pos + 2] & 0xFF) << 16)
                        | ((src[pos + 3] & 0xFF) << 24);
                float f = Float.intBitsToFloat(bits);
                if (Float.isNaN(f)) return 0;
                if (f > 1.0f) f = 1.0f;
                if (f < -1.0f) f = -1.0f;
                return Math.round(f * 32767.0f);
            }
            default:
                return 0;
        }
    }

    public static byte[] convertPcmToPcm16Mono(byte[] src, int offset, int length, int audioFormat, int channelCount) {
        if (src == null || length <= 0 || offset < 0 || offset + length > src.length) {
            return new byte[0];
        }
        if (channelCount != 1 && channelCount != 2) {
            return new byte[0];
        }
        int bytesPerSample = bytesPerSampleForEncoding(audioFormat);
        if (bytesPerSample <= 0) {
            return new byte[0];
        }
        int frameBytes = bytesPerSample * channelCount;
        int frames = length / frameBytes;
        if (frames <= 0) {
            return new byte[0];
        }
        if ((audioFormat == AudioFormat.ENCODING_PCM_16BIT || audioFormat == AudioFormat.ENCODING_DEFAULT)
                && channelCount == 1) {
            int usable = frames * 2;
            return Arrays.copyOfRange(src, offset, offset + usable);
        }
        byte[] out = new byte[frames * 2];
        int inPos = offset;
        int outPos = 0;
        for (int i = 0; i < frames; i++) {
            int s;
            if (channelCount == 2) {
                int l = readSampleAsPcm16(src, inPos, audioFormat);
                int r = readSampleAsPcm16(src, inPos + bytesPerSample, audioFormat);
                s = (l + r) >> 1;
            } else {
                s = readSampleAsPcm16(src, inPos, audioFormat);
            }
            if (s > Short.MAX_VALUE) s = Short.MAX_VALUE;
            if (s < Short.MIN_VALUE) s = Short.MIN_VALUE;
            out[outPos] = (byte) (s & 0xFF);
            out[outPos + 1] = (byte) ((s >>> 8) & 0xFF);
            inPos += frameBytes;
            outPos += 2;
        }
        return out;
    }

    public static OnlineAudioData tryParseWavToPcm16Mono(byte[] wavOrPcm) {
        if (wavOrPcm == null || wavOrPcm.length < 44) return null;
        boolean isWav = wavOrPcm[0] == 'R' && wavOrPcm[1] == 'I'
                && wavOrPcm[2] == 'F' && wavOrPcm[3] == 'F'
                && wavOrPcm[8] == 'W' && wavOrPcm[9] == 'A'
                && wavOrPcm[10] == 'V' && wavOrPcm[11] == 'E';
        if (!isWav) return null;
        ByteBuffer bb = ByteBuffer.wrap(wavOrPcm).order(ByteOrder.LITTLE_ENDIAN);
        int audioFormat = bb.getShort(20) & 0xFFFF;
        int wavChannels = bb.getShort(22) & 0xFFFF;
        int sampleRate = bb.getInt(24);
        if (sampleRate < 8000 || sampleRate > 96000) sampleRate = 24000;
        int bitsPerSample = bb.getShort(34) & 0xFFFF;
        byte[] pcm = null;
        int pos = 12;
        while (pos + 8 <= wavOrPcm.length) {
            int chunkSize = bb.getInt(pos + 4);
            if (wavOrPcm[pos] == 'd' && wavOrPcm[pos + 1] == 'a'
                    && wavOrPcm[pos + 2] == 't' && wavOrPcm[pos + 3] == 'a') {
                int dataStart = pos + 8;
                long dataEndLong = (long) dataStart + (long) chunkSize;
                int dataEnd = (chunkSize > 0 && dataEndLong <= wavOrPcm.length)
                        ? (int) dataEndLong
                        : wavOrPcm.length;
                pcm = Arrays.copyOfRange(wavOrPcm, dataStart, dataEnd);
                break;
            }
            if (chunkSize < 0) break;
            if (wavOrPcm[pos] == 'f' && wavOrPcm[pos + 1] == 'm'
                    && wavOrPcm[pos + 2] == 't' && wavOrPcm[pos + 3] == ' '
                    && pos + 24 <= wavOrPcm.length) {
                audioFormat = bb.getShort(pos + 8) & 0xFFFF;
                wavChannels = bb.getShort(pos + 10) & 0xFFFF;
                int r = bb.getInt(pos + 12);
                if (r >= 8000 && r <= 96000) sampleRate = r;
                bitsPerSample = bb.getShort(pos + 22) & 0xFFFF;
                if (audioFormat == 0xFFFE && pos + 40 <= wavOrPcm.length) {
                    // WAVE_FORMAT_EXTENSIBLE：真实编码在 SubFormat GUID 的前 2 字节
                    audioFormat = bb.getShort(pos + 8 + 24) & 0xFFFF;
                }
            }
            long nextPos = (long) pos + 8L + (long) chunkSize + (chunkSize & 1L);
            if (nextPos < 0L || nextPos > wavOrPcm.length) break;
            pos = (int) nextPos;
        }
        if (pcm == null || (wavChannels != 1 && wavChannels != 2)) {
            return new OnlineAudioData(new byte[0], sampleRate);
        }
        int pcmEncoding;
        if (audioFormat == 1) {
            if (bitsPerSample == 8) {
                pcmEncoding = AudioFormat.ENCODING_PCM_8BIT;
            } else if (bitsPerSample == 16) {
                pcmEncoding = AudioFormat.ENCODING_PCM_16BIT;
            } else if (bitsPerSample == 24) {
                pcmEncoding = ENCODING_PCM_24BIT_PACKED;
            } else if (bitsPerSample == 32) {
                pcmEncoding = ENCODING_PCM_32BIT;
            } else {
                return new OnlineAudioData(new byte[0], sampleRate);
            }
        } else if (audioFormat == 3 && bitsPerSample == 32) {
            pcmEncoding = AudioFormat.ENCODING_PCM_FLOAT;
        } else {
            return new OnlineAudioData(new byte[0], sampleRate);
        }
        byte[] converted = convertPcmToPcm16Mono(pcm, 0, pcm.length, pcmEncoding, wavChannels);
        return new OnlineAudioData(converted, sampleRate);
    }

    public static byte[] stereoToMonoPcm16(byte[] stereo) {
        int frames = stereo.length / 4;
        byte[] mono = new byte[frames * 2];
        ByteBuffer in = ByteBuffer.wrap(stereo).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.wrap(mono).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            int l = in.getShort(i * 4);
            int r = in.getShort(i * 4 + 2);
            out.putShort((short) ((l + r) >> 1));
        }
        return mono;
    }

    public static byte[] resamplePcm16Mono(byte[] src, int srcRate, int dstRate) {
        if (src == null || src.length < 4 || srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) {
            return src;
        }
        int srcSamples = src.length / 2;
        int dstSamples = (int) Math.max(1L, ((long) srcSamples * dstRate) / srcRate);
        byte[] dst = new byte[dstSamples * 2];
        ByteBuffer in = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.wrap(dst).order(ByteOrder.LITTLE_ENDIAN);
        double ratio = dstSamples > 1 ? (double) (srcSamples - 1) / (dstSamples - 1) : 0.0;
        for (int i = 0; i < dstSamples; i++) {
            double pos = i * ratio;
            int idx = (int) pos;
            double frac = pos - idx;
            int s0 = in.getShort(idx * 2);
            int s1 = (idx + 1 < srcSamples) ? in.getShort((idx + 1) * 2) : s0;
            int interp = (int) Math.round(s0 + (s1 - s0) * frac);
            if (interp > Short.MAX_VALUE) interp = Short.MAX_VALUE;
            if (interp < Short.MIN_VALUE) interp = Short.MIN_VALUE;
            out.putShort((short) interp);
        }
        return dst;
    }

    public static byte[] ensureWavForPreview(Context ctx, byte[] wavOrCompressed) {
        if (wavOrCompressed == null || wavOrCompressed.length == 0) {
            return wavOrCompressed;
        }
        boolean isWav = wavOrCompressed.length >= 44
                && wavOrCompressed[0] == 'R' && wavOrCompressed[1] == 'I'
                && wavOrCompressed[2] == 'F' && wavOrCompressed[3] == 'F'
                && wavOrCompressed[8] == 'W' && wavOrCompressed[9] == 'A'
                && wavOrCompressed[10] == 'V' && wavOrCompressed[11] == 'E';
        if (isWav || ctx == null) {
            return wavOrCompressed;
        }
        int[] rate = new int[] { 24000 };
        byte[] pcm = decodeCompressedAudioToPcm(ctx, wavOrCompressed, rate);
        if (pcm != null && pcm.length > 0) {
            return pcm16MonoToWav(pcm, rate[0]);
        }
        return wavOrCompressed;
    }

    public interface CancelCheck {
        boolean isCancelled();
    }

    public static byte[] decodeCompressedAudioToPcm(Context ctx, byte[] encoded, int[] outSampleRate) {
        return decodeCompressedAudioToPcm(ctx, encoded, outSampleRate, (CancelCheck) null);
    }

    public static byte[] decodeCompressedAudioToPcm(Context ctx, byte[] encoded, int[] outSampleRate, final AtomicBoolean cancelled) {
        return decodeCompressedAudioToPcm(ctx, encoded, outSampleRate,
                cancelled != null ? cancelled::get : null);
    }

    public static byte[] decodeCompressedAudioToPcm(Context ctx, byte[] encoded, int[] outSampleRate, CancelCheck cancelCheck) {
        if (ctx == null || encoded == null || encoded.length == 0) return null;
        if (cancelCheck != null && cancelCheck.isCancelled()) return null;
        boolean acquired = false;
        try {
            DECODER_PERMITS.acquire();
            acquired = true;
            if (cancelCheck != null && cancelCheck.isCancelled()) return null;
            return decodeCompressedAudioToPcmLocked(ctx, encoded, outSampleRate, cancelCheck);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (acquired) {
                DECODER_PERMITS.release();
            }
        }
    }

    private static byte[] decodeCompressedAudioToPcmLocked(Context ctx, byte[] encoded, int[] outSampleRate, CancelCheck cancelCheck) {
        File tmp = null;
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            tmp = File.createTempFile("cloud_tts_", ".audio", ctx.getCacheDir());
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(encoded);
            }
            extractor.setDataSource(tmp.getAbsolutePath());
            int trackIndex = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIndex = i;
                    format = f;
                    break;
                }
            }
            if (trackIndex < 0 || format == null) {
                return null;
            }
            extractor.selectTrack(trackIndex);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                outSampleRate[0] = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            }
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    : 1;
            int pcmEncoding = format.containsKey(KEY_PCM_ENCODING_COMPAT)
                    ? format.getInteger(KEY_PCM_ENCODING_COMPAT)
                    : AudioFormat.ENCODING_PCM_16BIT;

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            ByteArrayOutputStream pcmOut = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] frameCarry = new byte[16];
            int frameCarryLen = 0;
            boolean inputDone = false;
            boolean outputDone = false;
            long decodeStartMs = System.currentTimeMillis();
            int idlePolls = 0;
            while (!outputDone) {
                if ((cancelCheck != null && cancelCheck.isCancelled())
                        || System.currentTimeMillis() - decodeStartMs > 12000L || idlePolls > 1200) {
                    if (cancelCheck != null && cancelCheck.isCancelled()) return null;
                    break;
                }
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        int sampleSize = inBuf != null ? extractor.readSampleData(inBuf, 0) : -1;
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if (outBuf != null && info.size > 0) {
                        if (!isSupportedPcmEncoding(pcmEncoding) || (channels != 1 && channels != 2)) {
                            codec.releaseOutputBuffer(outIdx, false);
                            return null;
                        }
                        int bytesPerSample = bytesPerSampleForEncoding(pcmEncoding);
                        int frameBytes = bytesPerSample * channels;
                        byte[] chunk = new byte[frameCarryLen + info.size];
                        if (frameCarryLen > 0) {
                            System.arraycopy(frameCarry, 0, chunk, 0, frameCarryLen);
                        }
                        outBuf.position(info.offset);
                        outBuf.get(chunk, frameCarryLen, info.size);
                        int usable = (chunk.length / frameBytes) * frameBytes;
                        frameCarryLen = chunk.length - usable;
                        if (frameCarryLen > 0) {
                            System.arraycopy(chunk, usable, frameCarry, 0, frameCarryLen);
                        }
                        if (usable > 0) {
                            byte[] mono16 = convertPcmToPcm16Mono(chunk, 0, usable, pcmEncoding, channels);
                            if (mono16.length > 0) {
                                pcmOut.write(mono16);
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                    idlePolls = 0;
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    idlePolls = 0;
                    MediaFormat outFmt = codec.getOutputFormat();
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outSampleRate[0] = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                    if (outFmt.containsKey(KEY_PCM_ENCODING_COMPAT)) {
                        pcmEncoding = outFmt.getInteger(KEY_PCM_ENCODING_COMPAT);
                    }
                } else {
                    idlePolls++;
                }
            }
            if (!outputDone) return null; // 解码超时/未拿到 EOS：绝不能用半截 PCM 冒充完整音频
            return pcmOut.toByteArray();
        } catch (Exception | LinkageError ignored) {
            return null;
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {
                }
                try {
                    codec.release();
                } catch (Exception ignored) {
                }
            }
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
            if (tmp != null) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }
}
