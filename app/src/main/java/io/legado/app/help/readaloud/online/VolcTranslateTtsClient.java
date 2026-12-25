package io.legado.app.help.readaloud.online;

import android.content.Context;
import android.text.TextUtils;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * 火山翻译 TTS (原版 F6.m) 纯 Java 并发直连通道。
 * 绝不拦截本地离线字节跳动 (type == 0) 音色，绕过宿主 Cronet + riObj 全局互斥锁。
 */
public final class VolcTranslateTtsClient {

    public static final String HEALTH_KEY = "volc_translate";

    static final String CRX_ENDPOINT = "https://translate.volcengine.com/crx/tts/v1/";
    static final String WEB_ENDPOINT = "https://translate.volcengine.com/web/tts/v1/?msToken=&X-Bogus=DFSzswVLQDatNxPvtKdGa5TQh4C9";

    private static final String CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36";
    private static final String CRX_ORIGIN = "chrome-extension://klgfhbiooeogdfodpopgppeadghjjemk";
    private static final String DEFAULT_COOKIE =
            "vtm%253D%257B%2522vtm_aid%2522%253A%2522www.volcengine.com%2522%252C%2522vtm_bid%2522%253A%2522%252Fdocs%252F6561%252F1257544%2522%252C%2522vtm_render_id%2522%253A%2522d47d4dc3-f680-4a0a-8401-fb023a274da4%2522%257D";
    private static final int CONNECT_TIMEOUT_MS = 3_000;
    private static final int READ_TIMEOUT_MS = 5_000;
    private static final int MAX_RESP_BYTES = 16 * 1024 * 1024;

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    /** 分片并行后会有多条连接同时在飞，取消时要全部断掉（原来是单条 activeConn）。 */
    private final java.util.Set<HttpURLConnection> activeConns =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<HttpURLConnection, Boolean>());

    public static boolean isBuiltInVolcTranslateEngine(OnlineEngine engine, OnlineSpeaker speaker) {
        // 绝不拦截本地离线字节跳动 / .so 音色 (type == 0)
        if (speaker == null || speaker.type == 0) {
            return false;
        }
        if (false) {
            return false;
        }
        String engName = (engine != null && engine.name != null) ? engine.name.trim().toLowerCase(Locale.US) : "";
        if (engName.contains("离线") || engName.contains("offline")) {
            return false;
        }
        String id = speaker.id != null ? speaker.id.trim().toLowerCase(Locale.US) : "";
        String grp = speaker.group != null ? speaker.group.trim().toLowerCase(Locale.US) : "";
        String code = (engine != null && engine.code != null) ? engine.code.trim().toLowerCase(Locale.US) : "";
        if (id.startsWith("volcengine_") || id.startsWith("volcano_") || id.startsWith("volc_") || id.startsWith("huoshan_")) {
            return true;
        }
        if ("volcengine".equals(grp) || "volcano".equals(grp) || "volc".equals(grp) || "huoshan".equals(grp)
                || "volc_translate".equals(grp)) {
            return true;
        }
        return "volcengine".equals(code) || "volcano".equals(code) || "volc".equals(code)
                || "huoshan".equals(code) || "volc_translate".equals(code);
    }

    static String resolveEndpoint(OnlineSpeaker speaker) {
        if (speaker != null && speaker.param != null && speaker.param.contains("web")) {
            return WEB_ENDPOINT;
        }
        return CRX_ENDPOINT;
    }

    static String resolveLanguage(OnlineSpeaker speaker) {
        if (speaker == null || speaker.locale == null || speaker.locale.trim().isEmpty()) {
            return "en";
        }
        String first = speaker.locale.split("-")[0].trim();
        return first.isEmpty() ? "en" : first;
    }

    public void cancel() {
        cancelled.set(true);
        EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
        abortInFlightConns();
    }

    private boolean registerConn(HttpURLConnection conn) {
        activeConns.add(conn);
        if (!cancelled.get()) return true;
        activeConns.remove(conn);
        try { conn.disconnect(); } catch (Throwable ignored) {}
        return false;
    }

    private static void scalePcm16Mono(byte[] pcm, float scale) {
        if (pcm == null || pcm.length < 2) return;
        int len = pcm.length & ~1;
        for (int i = 0; i < len; i += 2) {
            short s = (short) ((pcm[i] & 0xFF) | ((pcm[i + 1] & 0xFF) << 8));
            int v = Math.round(s * scale);
            if (v > Short.MAX_VALUE) v = Short.MAX_VALUE;
            else if (v < Short.MIN_VALUE) v = Short.MIN_VALUE;
            pcm[i] = (byte) (v & 0xFF);
            pcm[i + 1] = (byte) ((v >>> 8) & 0xFF);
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
        if (TextUtils.isEmpty(text)) {
            sink.onDone();
            return;
        }
        if (!EngineHealthMonitor.tryAcquireRequest(HEALTH_KEY, this)) {
            sink.onError("火山翻译熔断冷却中 (" + EngineHealthMonitor.getRemainingCooldownSeconds(HEALTH_KEY) + "s)");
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
        final String endpoint = resolveEndpoint(speaker);
        final String spkCode = (speaker != null && speaker.code != null) ? speaker.code.trim() : "";
        final String language = resolveLanguage(speaker);

        try {
            List<String> chunks = XfPeiyinTtsClient.splitSentences(text);
            if (chunks.isEmpty()) {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                sink.onDone();
                return;
            }

            int streamRate = -1;
            ByteArrayOutputStream fullPcm = new ByteArrayOutputStream(32768);

            // 分片并行预取：整段 PCM 本来就要等所有分片合成完才一起交给播放器（下面 fullPcm），
            // 串行等于把每片的跨境 RTT 一条条加起来。并发 2 片是保守值——服务端已经出现过失败，
            // 并发再高容易触发限流，反而被熔断拖更久。
            final int chunkCount = chunks.size();
            final java.util.concurrent.ExecutorService chunkPool =
                    chunkCount > 1 ? java.util.concurrent.Executors.newFixedThreadPool(2) : null;
            final java.util.List<java.util.concurrent.Future<byte[]>> chunkFutures =
                    new java.util.ArrayList<>(chunkCount);
            try {
                for (int ci = 0; ci < chunkCount; ci++) {
                    final String chunkText = chunks.get(ci);
                    chunkFutures.add(chunkPool == null ? null
                            : chunkPool.submit(() -> synthesizeChunkWithRetry(endpoint, spkCode, language, chunkText)));
                }
                for (int ci = 0; ci < chunkCount; ci++) {
                    if (cancelled.get()) {
                        EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                        notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                        return;
                    }
                    byte[] mp3;
                    java.util.concurrent.Future<byte[]> future = chunkFutures.get(ci);
                    if (future == null) {
                        mp3 = synthesizeChunkWithRetry(endpoint, spkCode, language, chunks.get(ci));
                    } else {
                        try {
                            mp3 = future.get();
                        } catch (InterruptedException ie) {
                            cancelled.set(true);
                            EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                            notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                            return;
                        } catch (java.util.concurrent.ExecutionException ee) {
                            throw unwrapChunkError(ee);
                        }
                    }
                    if (cancelled.get()) {
                        EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                        notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                        return;
                    }
                    if (mp3 == null || mp3.length == 0) {
                        throw new IOException("火山翻译返回空音频");
                    }

                    int[] outRate = new int[] { 24000 };
                    byte[] pcm = CloudAudioDecoder.decodeCompressedAudioToPcm(ctx, mp3, outRate, cancelled);
                    if (cancelled.get()) {
                        EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                        return;
                    }
                    if (pcm == null || pcm.length == 0 || (pcm.length & ~1) <= 0 || Pcm16Framer.isAllZeroPcm16(pcm)) {
                        throw new IOException("火山翻译音频解码为空或静音");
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
                        throw new IOException("火山翻译重采样后音频为空");
                    }
                    fullPcm.write(pcm, 0, evenLen);
            }
            } finally {
                if (chunkPool != null) {
                    chunkPool.shutdownNow();
                    // shutdownNow 只给工作线程发 interrupt，而 HttpURLConnection 的阻塞读不保证响应 interrupt：
                    // 一片先抛异常退出时，另一片会一直挂到 5s read timeout 才收尾。
                    // 正常走完时所有连接已在各自 finally 里注销，这里还有残留就是"还有一片在飞"，直接断掉。
                    if (!activeConns.isEmpty()) abortInFlightConns();
                }
            }

            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                return;
            }
            byte[] allPcm = fullPcm.toByteArray();
            if (allPcm.length <= 0 || streamRate <= 0) {
                EngineHealthMonitor.recordFailure(HEALTH_KEY, "火山翻译未产出有效音频", this);
                notifyErrorOnce(sink, "火山翻译未产出有效音频", errorCallbackSent);
                return;
            }
            float speedMul = Math.max(0.5f, Math.min(3.0f, speed / 50.0f));
            float pitchMul = Math.max(0.5f, Math.min(2.0f, pitch / 50.0f));
            if (!SonicPcmProcessor.isIdentity(speedMul, pitchMul)) {
                SonicPcmProcessor sonic = new SonicPcmProcessor(streamRate, speedMul, pitchMul);
                byte[] processed = sonic.processBytes(allPcm, 0, allPcm.length, true);
                if (processed != null && (processed.length & ~1) > 0) {
                    allPcm = processed;
                }
            }
            float volScale = Math.max(0.0f, Math.min(2.0f, volume / 50.0f));
            if (Math.abs(volScale - 1.0f) > 0.02f) {
                scalePcm16Mono(allPcm, volScale);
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
                notifyErrorOnce(sink, "火山翻译直连失败: " + detail, errorCallbackSent);
            } else {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                OnlineDiagnostics.incCancelIgnoredFail();
            }
        }
    }

    /** 收尾时强断仍在飞的连接（分片异常 / 取消 / 线程池已关闭但读还在阻塞）。 */
    private void abortInFlightConns() {
        for (HttpURLConnection conn : activeConns) {
            try { conn.disconnect(); } catch (Throwable ignored) {}
        }
        activeConns.clear();
    }

    private static Exception unwrapChunkError(java.util.concurrent.ExecutionException ee) {
        Throwable cause = ee.getCause();
        if (cause instanceof Exception) return (Exception) cause;
        return new IOException(cause == null ? "火山翻译分片失败" : cause.toString());
    }

    private byte[] synthesizeChunkWithRetry(String endpoint, String spkCode, String language, String chunk) throws Exception {
        Exception lastErr = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            if (cancelled.get()) throw new IOException("Cancelled");
            try {
                return synthesizeChunkOnce(endpoint, spkCode, language, chunk);
            } catch (Exception e) {
                lastErr = e;
                if (cancelled.get()
                        || e instanceof java.net.SocketTimeoutException
                        || e instanceof java.net.UnknownHostException
                        || e instanceof java.net.ConnectException) {
                    throw e;
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException("火山翻译请求失败");
    }

    private byte[] synthesizeChunkOnce(String endpoint, String spkCode, String language, String chunk) throws Exception {
        JSONObject req = new JSONObject();
        req.put("speaker", spkCode);
        req.put("language", language);
        req.put("text", chunk);

        HttpURLConnection conn = null;
        boolean reusable = false;
        try {
            CloudHttpHelper.ensureHttpPoolTuned();
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("Origin", CRX_ORIGIN);
            conn.setRequestProperty("Cookie", DEFAULT_COOKIE);
            conn.setRequestProperty("User-Agent", CHROME_UA);
            if (!registerConn(conn)) throw new IOException("Cancelled");

            byte[] payload = req.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            byte[] respBytes = readBounded(conn.getInputStream());
            if (cancelled.get()) throw new IOException("Cancelled");
            JSONObject respJson = new JSONObject(new String(respBytes, StandardCharsets.UTF_8));
            if (respJson.isNull("audio")) {
                throw new IOException("Invalid audio data: " + respJson);
            }
            String b64 = respJson.getJSONObject("audio").optString("data", "");
            if (b64.isEmpty()) {
                throw new IOException("Empty audio data: " + respJson);
            }
            reusable = true;
            return Base64.decode(b64, Base64.NO_WRAP);
        } finally {
            if (conn != null) {
                activeConns.remove(conn);
                // 成功路径故意不 disconnect：Android 的 HttpURLConnection 底下是 OkHttp，
                // 只有让连接回到池里，下一片才能复用同一条 TLS 会话。
                // 原来每片都 disconnect，等于每片重付一次 TCP+TLS 握手（跨境链路 2~4 个 RTT），
                // 这就是「火山翻译平均 2548ms / 单句 11s」的主要来源之一。
                if (!reusable) {
                    try { conn.disconnect(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    private byte[] readBounded(InputStream is) throws IOException {
        if (is == null) return new byte[0];
        ByteArrayOutputStream bos = new ByteArrayOutputStream(16384);
        byte[] buf = new byte[8192];
        int total = 0;
        try (InputStream in = is) {
            int n;
            while ((n = in.read(buf)) != -1) {
                if (cancelled.get()) throw new IOException("Cancelled");
                total += n;
                if (total > MAX_RESP_BYTES) {
                    throw new IOException("火山翻译响应超过 16 MiB 上限");
                }
                bos.write(buf, 0, n);
            }
        }
        return bos.toByteArray();
    }
}
