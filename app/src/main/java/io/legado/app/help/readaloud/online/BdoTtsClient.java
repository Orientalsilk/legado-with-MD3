package io.legado.app.help.readaloud.online;

import android.content.Context;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.json.JSONObject;

/**
 * 百度在线 TTS (bdotts, 原版 Z1.c / wss://tts.baidu.com/ws/sdktts) 纯 Java 并发直连通道。
 * 绕过宿主 riObj 全局互斥锁，支持与离线引擎并行预合成。
 * 绝不拦截本地离线 .so 音色 (speaker.type == 0 / bdetts)。
 */
public final class BdoTtsClient {

    public static final String HEALTH_KEY = "bdotts";

    private static final String HOST = "tts.baidu.com";
    private static final int PORT = 443;
    private static final String PATH = "/ws/sdktts";
    private static final String DEFAULT_PDT = "1337";
    private static final String DEFAULT_PER = "4100";
    private static final String DEFAULT_KEY = "6082724";
    private static final String SDK_VER = "6.1.4.1add0da";
    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int READ_TIMEOUT_MS = 8_000;
    private static final int MAX_AUDIO_BYTES = 16 * 1024 * 1024;
    private static final SecureRandom RNG = new SecureRandom();
    private static boolean isEmptyStr(String s) { return s == null || s.isEmpty(); }


    private static final java.util.concurrent.ExecutorService CHUNK_POOL = createChunkPool();

    private static java.util.concurrent.ExecutorService createChunkPool() {
        java.util.concurrent.ThreadPoolExecutor pool =
                new java.util.concurrent.ThreadPoolExecutor(
                        4, 4, 30L, java.util.concurrent.TimeUnit.SECONDS,
                        new java.util.concurrent.LinkedBlockingQueue<>(32),
                        r -> {
                            Thread t = new Thread(r, "bdotts-chunk");
                            t.setDaemon(true);
                            return t;
                        },
                        new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final java.util.Set<Socket> activeSockets =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    public static boolean isBuiltInBdoTtsEngine(OnlineEngine engine, OnlineSpeaker speaker) {
        // 绝不拦截本地离线 .so 音色 (type == 0) 或离线 bdetts
        if (speaker == null || speaker.type == 0) {
            return false;
        }
        if (false) {
            return false;
        }
        String code = (engine != null && engine.code != null) ? engine.code.trim().toLowerCase(Locale.US) : "";
        String name = (engine != null && engine.name != null) ? engine.name.trim().toLowerCase(Locale.US) : "";
        String grp = speaker.group != null ? speaker.group.trim().toLowerCase(Locale.US) : "";
        String id = speaker.id != null ? speaker.id.trim().toLowerCase(Locale.US) : "";
        if (name.contains("离线") || name.contains("offline") || code.contains("bdetts") || id.startsWith("bdetts_")) {
            return false;
        }
        return code.contains("bdotts") || name.contains("bdotts") || grp.contains("bdotts") || id.startsWith("bdotts_");
    }

    static int resolvePer(OnlineSpeaker speaker) {
        if (speaker != null && !isEmptyStr(speaker.param)) {
            String[] parts = speaker.param.split(",");
            if (parts.length >= 1) {
                String p0 = parts[0].trim();
                if (!p0.isEmpty()) {
                    try {
                        return Integer.parseInt(p0);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return Integer.parseInt(DEFAULT_PER);
    }

    static int mapBaiduVolume(float volume) {
        if (volume <= 0f) return 0;
        // 默认 50 -> 4（比百度标准 5 略低 1 档留出余量，减少源头 32767 硬削波）
        float mapped = (volume <= 50.0f)
                ? (volume * 0.08f)
                : (4.0f + (volume - 50.0f) * 0.18f);
        return Math.max(0, Math.min(13, Math.round(mapped)));
    }

    static float mapBaiduPitch(float pitch) {
        if (pitch <= 0f) return 0f;
        float mapped = (pitch <= 50.0f)
                ? (pitch * 0.10f)
                : (5.0f + (pitch - 50.0f) * 0.20f);
        return Math.max(0f, Math.min(15f, mapped));
    }

    static int resolvePdt(OnlineSpeaker speaker) {
        if (speaker != null && !isEmptyStr(speaker.param)) {
            String[] parts = speaker.param.split(",");
            if (parts.length >= 2) {
                String p1 = parts[1].trim();
                if (!p1.isEmpty()) {
                    try {
                        return Integer.parseInt(p1);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return Integer.parseInt(DEFAULT_PDT);
    }

    static byte[] buildLvtvFrame(int msgType, byte[] payload, int seq) {
        byte[] body = payload != null ? payload : new byte[0];
        int lenPlus4 = body.length + 4;
        byte[] frame = new byte[body.length + 8];
        frame[0] = (byte) (lenPlus4 & 0xFF);
        frame[1] = (byte) ((lenPlus4 >> 8) & 0xFF);
        frame[2] = (byte) ((lenPlus4 >> 16) & 0xFF);
        frame[3] = (byte) ((lenPlus4 >> 24) & 0xFF);
        frame[4] = 1;
        frame[5] = (byte) (seq & 0xFF);
        frame[6] = 0;
        frame[7] = (byte) (msgType & 0xFF);
        System.arraycopy(body, 0, frame, 8, body.length);
        return frame;
    }

    static final class LvtvFrame {
        final byte seq;
        final byte msgType;
        final byte[] body;

        LvtvFrame(byte seq, byte msgType, byte[] body) {
            this.seq = seq;
            this.msgType = msgType;
            this.body = body;
        }
    }

    static LvtvFrame parseLvtvFrame(byte[] raw) throws IOException {
        if (raw == null || raw.length < 8) {
            throw new IOException("BdoTTS LVTV 帧长度不足");
        }
        int totalMinus4 = (raw[0] & 0xFF)
                | ((raw[1] & 0xFF) << 8)
                | ((raw[2] & 0xFF) << 16)
                | ((raw[3] & 0xFF) << 24);
        int bodyLen = totalMinus4 - 4;
        if (bodyLen < 0 || raw.length < 8 + bodyLen) {
            throw new IOException("BdoTTS LVTV 帧长度越界: " + bodyLen + "/" + raw.length);
        }
        byte seq = raw[5];
        byte msgType = raw[7];
        byte[] body = new byte[bodyLen];
        if (bodyLen > 0) {
            System.arraycopy(raw, 8, body, 0, bodyLen);
        }
        return new LvtvFrame(seq, msgType, body);
    }

    static String buildRequestJson(String sn, String cuid, int pdt, int per, float spd, float pit, int vol, String text) throws Exception {
        JSONObject req = new JSONObject();
        req.put("pdt", pdt);
        req.put("key", DEFAULT_KEY);
        req.put("sn", sn);
        req.put("ctp", 10);
        req.put("multiplex", 1);
        req.put("tex", text);
        req.put("cuid", cuid);
        req.put("lip", 0);
        req.put("spd", (double) spd);
        req.put("pit", (double) pit);
        req.put("vol", vol);
        req.put("per", per);
        req.put("aue", 3); // 3 = MP3, 由 CloudAudioDecoder 统一解码
        req.put("ver", SDK_VER);
        req.put("rate", 64);
        req.put("lan", "zh");
        req.put("xml", 0);
        req.put("mode", 0);
        req.put("platform", "Android");
        req.put("audio_ctrl", "{\"pack_size_type\":1}");
        return req.toString();
    }

    public void cancel() {
        cancelled.set(true);
        EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
        for (Socket sock : activeSockets) {
            if (sock != null) {
                try { sock.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void notifyErrorOnce(TtsStreamSink sink, String message, AtomicBoolean notified) {
        if (sink == null || notified == null || !notified.compareAndSet(false, true)) return;
        try {
            sink.onError(message);
        } catch (Throwable ignored) {}
    }

    public void synthesizeToSink(Context ctx, OnlineSpeaker speaker, float speed, float pitch, float volume,
                                 String text, TtsStreamSink sink) {
        if (sink == null) return;
        if (isEmptyStr(text)) {
            sink.onDone();
            return;
        }
        if (!EngineHealthMonitor.tryAcquireRequest(HEALTH_KEY, this)) {
            sink.onError("百度在线熔断冷却中 (" + EngineHealthMonitor.getRemainingCooldownSeconds(HEALTH_KEY) + "s)");
            return;
        }
        if (cancelled.get()) {
            EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
            sink.onError("Cancelled");
            return;
        }

        long startMs = System.currentTimeMillis();
        final AtomicBoolean providerAudioReady = new AtomicBoolean(false);
        final AtomicBoolean errorCallbackSent = new AtomicBoolean(false);
        final int per = resolvePer(speaker);
        final int pdt = resolvePdt(speaker);
        final float bdSpeed = Math.max(0f, Math.min(15f, speed * 0.14f));
        final float bdPitch = mapBaiduPitch(pitch);
        final int bdVol = mapBaiduVolume(volume);
        final String cuid = UUID.randomUUID().toString().replace("-", "");

        try {
            List<String> chunks = XfPeiyinTtsClient.splitSentences(text);
            if (chunks.isEmpty()) {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                sink.onDone();
                return;
            }

            int streamRate = -1;
            ByteArrayOutputStream fullPcm = new ByteArrayOutputStream(32768);
            int nChunks = chunks.size();
            byte[][] mp3List = new byte[nChunks][];
            if (nChunks == 1) {
                if (cancelled.get()) {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                    return;
                }
                mp3List[0] = synthesizeChunkOnce(pdt, per, bdSpeed, bdPitch, bdVol, cuid, chunks.get(0), 1);
            } else {
                // 多分片并发合成（保持整句落盘后统一 onStart，兼顾低延迟与失败可降级）
                final java.util.concurrent.Semaphore sem = new java.util.concurrent.Semaphore(Math.min(3, nChunks));
                @SuppressWarnings("unchecked")
                java.util.concurrent.Future<byte[]>[] futures = new java.util.concurrent.Future[nChunks];
                for (int ci = 0; ci < nChunks; ci++) {
                    final int idx = ci;
                    final String chunkText = chunks.get(ci);
                    futures[ci] = CHUNK_POOL.submit(() -> {
                        sem.acquire();
                        try {
                            if (cancelled.get()) throw new IOException("Cancelled");
                            return synthesizeChunkOnce(pdt, per, bdSpeed, bdPitch, bdVol, cuid, chunkText, idx + 1);
                        } finally {
                            sem.release();
                        }
                    });
                }
                try {
                    for (int ci = 0; ci < nChunks; ci++) {
                        if (cancelled.get()) {
                            for (java.util.concurrent.Future<byte[]> f : futures) {
                                if (f != null) f.cancel(true);
                            }
                            EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                            notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                            return;
                        }
                        try {
                            mp3List[ci] = futures[ci].get(45L, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (java.util.concurrent.ExecutionException ee) {
                            Throwable cause = ee.getCause();
                            if (cause instanceof Exception) throw (Exception) cause;
                            throw new IOException(cause != null ? cause.getMessage() : "BdoTTS 分片失败");
                        }
                    }
                } finally {
                    for (java.util.concurrent.Future<byte[]> f : futures) {
                        if (f != null && !f.isDone()) f.cancel(true);
                    }
                }
            }

            for (int ci = 0; ci < nChunks; ci++) {
                if (cancelled.get()) {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                    return;
                }
                byte[] mp3 = mp3List[ci];
                if (mp3 == null || mp3.length == 0) {
                    throw new IOException("百度在线返回空音频");
                }

                int[] outRate = new int[] { 24000 };
                byte[] pcm = CloudAudioDecoder.decodeCompressedAudioToPcm(ctx, mp3, outRate, cancelled);
                if (cancelled.get()) {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    return;
                }
                if (pcm == null || pcm.length == 0 || (pcm.length & ~1) <= 0 || Pcm16Framer.isAllZeroPcm16(pcm)) {
                    throw new IOException("百度在线音频解码为空或静音");
                }

                int detectedRate = outRate[0] > 0 ? outRate[0] : 24000;
                if (streamRate <= 0) {
                    int targetRate = sink.getTargetSampleRate(detectedRate);
                    streamRate = targetRate > 0 ? targetRate : detectedRate;
                }
                if (detectedRate != streamRate) {
                    pcm = CloudAudioDecoder.resamplePcm16Mono(pcm, detectedRate, streamRate);
                }
                int evenLen = pcm.length & ~1;
                if (evenLen <= 0) {
                    throw new IOException("百度在线重采样后音频为空");
                }
                fullPcm.write(pcm, 0, evenLen);
            }

            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                return;
            }
            byte[] allPcm = fullPcm.toByteArray();
            if (allPcm.length <= 0 || streamRate <= 0) {
                EngineHealthMonitor.recordFailure(HEALTH_KEY, "百度在线未产出有效音频", this);
                notifyErrorOnce(sink, "百度在线未产出有效音频", errorCallbackSent);
                return;
            }
            allPcm = Pcm16Framer.trimAndCompressSilencePcm16Mono(allPcm, streamRate);
            Pcm16Framer.applyEdgeFadePcm16Mono(allPcm, streamRate, true, true);
            providerAudioReady.set(true);
            EngineHealthMonitor.recordSuccess(HEALTH_KEY, System.currentTimeMillis() - startMs, this);
            sink.onStart(streamRate);
            if (cancelled.get()) {
                return;
            }
            sink.onPcmAvailable(allPcm, 0, allPcm.length);
            sink.onDone();
        } catch (Throwable t) {
            if (!cancelled.get()) {
                if (!providerAudioReady.get() && !EngineHealthMonitor.isBenignFailure(t.getMessage())) {
                    EngineHealthMonitor.recordFailure(HEALTH_KEY, t.getMessage(), this);
                } else {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    if (!providerAudioReady.get()) OnlineDiagnostics.incCancelIgnoredFail();
                }
                String detail = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                notifyErrorOnce(sink, "百度在线直连失败: " + detail, errorCallbackSent);
            } else {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                OnlineDiagnostics.incCancelIgnoredFail();
            }
        }
    }

    private byte[] synthesizeChunkOnce(int pdt, int per, float spd, float pit, int vol,
                                       String cuid, String chunk, int seq) throws Exception {
        String sn = UUID.randomUUID().toString();
        SSLSocket ssl = null;
        try {
            Socket raw = new Socket();
            raw.setTcpNoDelay(true);
            raw.connect(new InetSocketAddress(HOST, PORT), CONNECT_TIMEOUT_MS);
            raw.setSoTimeout(READ_TIMEOUT_MS);
            ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, HOST, PORT, true);
            ssl.setSoTimeout(READ_TIMEOUT_MS);
            activeSockets.add(ssl);
            if (cancelled.get()) throw new IOException("Cancelled");
            ssl.startHandshake();

            OutputStream out = ssl.getOutputStream();
            InputStream in = new java.io.BufferedInputStream(ssl.getInputStream(), 16384);

            byte[] keyBytes = new byte[16];
            RNG.nextBytes(keyBytes);
            String wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
            String req = "GET " + PATH + "?sn=" + sn + " HTTP/1.1\r\n"
                    + "Host: " + HOST + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "User-Agent: Dalvik/2.1.0 (Linux; U; Android 14)\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            String respHeaders = readHttpHeaders(in);
            String statusLine = firstLine(respHeaders);
            if (!(statusLine.startsWith("HTTP/1.1 101") || statusLine.startsWith("HTTP/1.0 101") || statusLine.contains(" 101 "))) {
                throw new IOException("WebSocket 握手失败: " + firstLine(respHeaders));
            }

            String jsonBody = buildRequestJson(sn, cuid, pdt, per, spd, pit, vol, chunk);
            byte[] lvtv = buildLvtvFrame(1, jsonBody.getBytes(StandardCharsets.UTF_8), seq);
            writeWsFrame(out, 0x2, lvtv);

            ByteArrayOutputStream audioOut = new ByteArrayOutputStream(16384);
            ByteArrayOutputStream fragBuf = new ByteArrayOutputStream();
            int fragOpcode = -1;

            while (!cancelled.get()) {
                WsFrame ws = readWsFrame(in);
                if (ws == null) break;
                int op = ws.opcode;
                if (op == 0x8) {
                    break;
                }
                if (op == 0x9) {
                    writeWsFrame(out, 0xA, ws.payload);
                    continue;
                }
                if (op == 0xA) {
                    continue;
                }
                byte[] msgPayload;
                if (!ws.fin) {
                    if (op != 0x0) {
                        fragOpcode = op;
                        fragBuf.reset();
                    }
                    fragBuf.write(ws.payload);
                    continue;
                } else if (op == 0x0 && fragOpcode != -1) {
                    fragBuf.write(ws.payload);
                    msgPayload = fragBuf.toByteArray();
                    fragBuf.reset();
                    op = fragOpcode;
                    fragOpcode = -1;
                } else {
                    msgPayload = ws.payload;
                }

                if (op != 0x2) continue;

                LvtvFrame frame = parseLvtvFrame(msgPayload);
                if (frame.msgType == 95) {
                    break;
                }
                if (frame.msgType != 80 || frame.body.length < 4) {
                    continue;
                }
                int jsonLen = (frame.body[0] & 0xFF)
                        | ((frame.body[1] & 0xFF) << 8)
                        | ((frame.body[2] & 0xFF) << 16)
                        | ((frame.body[3] & 0xFF) << 24);
                if (jsonLen < 0 || frame.body.length < 4 + jsonLen) {
                    throw new IOException("BdoTTS JSON 长度越界");
                }
                String jsonStr = new String(frame.body, 4, jsonLen, StandardCharsets.UTF_8);
                JSONObject respJson = new JSONObject(jsonStr);
                if (sn != null && !sn.equals(respJson.optString("sn", ""))) {
                    continue;
                }
                int errNo = respJson.optInt("err_no", 0);
                if (errNo != 0) {
                    String errMsg = respJson.optString("err_msg", "");
                    throw new IOException("BdoTTS err_no=" + errNo + " " + errMsg);
                }
                int audioLen = respJson.optInt("audio_len", 0);
                if (audioLen > 0) {
                    if (4 + jsonLen + audioLen > frame.body.length) {
                        throw new IOException("BdoTTS audio_len 越界");
                    }
                    if (audioOut.size() + audioLen > MAX_AUDIO_BYTES) {
                        throw new IOException("百度在线响应超过 16 MiB 上限");
                    }
                    audioOut.write(frame.body, 4 + jsonLen, audioLen);
                }
                int idx = respJson.optInt("idx", 0);
                if (idx < 0) {
                    break;
                }
            }
            return audioOut.toByteArray();
        } finally {
            if (ssl != null) activeSockets.remove(ssl);
            if (ssl != null) {
                try { ssl.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int idx = s.indexOf('\r');
        if (idx < 0) idx = s.indexOf('\n');
        return idx > 0 ? s.substring(0, idx) : s;
    }

    private static String readHttpHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(512);
        int state = 0;
        while (bos.size() < 8192) {
            int b = in.read();
            if (b < 0) throw new EOFException("WebSocket 握手意外断开");
            bos.write(b);
            if ((state == 0 && b == '\r') || (state == 2 && b == '\r')) state++;
            else if ((state == 1 && b == '\n') || (state == 3 && b == '\n')) state++;
            else state = (b == '\r') ? 1 : 0;
            if (state == 4) break;
        }
        return new String(bos.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static void writeWsFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        byte[] data = payload != null ? payload : new byte[0];
        int len = data.length;
        ByteArrayOutputStream header = new ByteArrayOutputStream(14);
        header.write(0x80 | (opcode & 0x0F));
        if (len <= 125) {
            header.write(0x80 | len);
        } else if (len <= 65535) {
            header.write(0x80 | 126);
            header.write((len >> 8) & 0xFF);
            header.write(len & 0xFF);
        } else {
            header.write(0x80 | 127);
            for (int shift = 56; shift >= 0; shift -= 8) {
                header.write((int) (((long) len >> shift) & 0xFF));
            }
        }
        byte[] mask = new byte[4];
        RNG.nextBytes(mask);
        header.write(mask);
        out.write(header.toByteArray());
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) {
            masked[i] = (byte) (data[i] ^ mask[i & 3]);
        }
        out.write(masked);
        out.flush();
    }

    private static final class WsFrame {
        final boolean fin;
        final int opcode;
        final byte[] payload;

        WsFrame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private static WsFrame readWsFrame(InputStream in) throws IOException {
        int b0 = in.read();
        if (b0 < 0) return null;
        int b1 = in.read();
        if (b1 < 0) throw new EOFException("WS 帧头截断");
        boolean fin = (b0 & 0x80) != 0;
        int opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) {
            len = ((readByte(in) & 0xFF) << 8) | (readByte(in) & 0xFF);
        } else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) {
                len = (len << 8) | (readByte(in) & 0xFF);
            }
        }
        if (len < 0 || len > MAX_AUDIO_BYTES) {
            throw new IOException("WS 帧长度异常: " + len);
        }
        byte[] mask = null;
        if (masked) {
            mask = new byte[4];
            readFully(in, mask, 4);
        }
        byte[] payload = new byte[(int) len];
        if (len > 0) {
            readFully(in, payload, (int) len);
            if (masked) {
                for (int i = 0; i < payload.length; i++) {
                    payload[i] = (byte) (payload[i] ^ mask[i & 3]);
                }
            }
        }
        return new WsFrame(fin, opcode, payload);
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("WS 数据意外结束");
        return b;
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new EOFException("WS 帧体截断");
            off += n;
        }
    }
}
