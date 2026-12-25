package io.legado.app.help.readaloud.online;

import android.content.Context;
import android.text.TextUtils;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 接管 MultiTTS 原版内置微软 EdgeTTS (F6/f)，使用 2026-10 新版 Sec-MS-GEC v2 令牌协议
 * (<16 hex>-<64 hex>, Sec-MS-GEC-Version=2-143.0.3650.75 + Cookie muid)，修复 403 Forbidden。
 */
public final class EdgeFreeTtsClient {

    private static final String HOST = "speech.platform.bing.com";
    private static final int PORT = 443;
    private static final String WS_PATH = "/consumer/speech/synthesize/readaloud/edge/v1";
    private static final String TRUSTED_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4";
    private static final String DEFAULT_CHROMIUM_VERSION = "143.0.3650.75";
    private static final String EDGE_UPDATES_API = "https://edgeupdates.microsoft.com/api/products?view=enterprise";
    private static final String PREF_NAME = "edge_v2_protocol";
    private static final String KEY_EDGE_VERSION = "chromium_version";
    private static final String KEY_LAST_SYNC_MS = "last_sync_ms";
    private static volatile String cachedEdgeVersion = null;
    private static final String ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold";
    private static final String OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3";
    private static final long WIN_EPOCH_SEC = 11644473600L;
    private static final AtomicLong CLOCK_SKEW_SEC = new AtomicLong(0L);
    private static final SecureRandom RNG = new SecureRandom();

    private static final int[] SHA_INIT = {
        0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A,
        0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19
    };
    private static final int[] SHA_STATE0 = {
        0xFD9FBEA2, 0x91243CE7, 0xBE499094, 0xCD2E1E0A,
        0x6C006F49, 0x04BD35AB, 0xFEB0A7E4, 0x03EFFBD2
    };
    private static final int[] SHA_SCHED0 = {
        0xEB24BF9E, 0x1558691F, 0xA0C09EE2, 0x0CFA32BA,
        0xA622EE8C, 0xD1DD9491, 0xC0DD25A0, 0xF9E70AB6,
        0xF0C31573, 0x7058CE4E, 0x7188E606, 0x00E5AB33,
        0xD258B060, 0x72766564
    };
    private static final int[] SHA_K = {
        0x428A2F98, 0x71374491, 0xB5C0FBCF, 0xE9B5DBA5, 0x3956C25B, 0x59F111F1, 0x923F82A4, 0xAB1C5ED5,
        0xD807AA98, 0x12835B01, 0x243185BE, 0x550C7DC3, 0x72BE5D74, 0x80DEB1FE, 0x9BDC06A7, 0xC19BF174,
        0xE49B69C1, 0xEFBE4786, 0x0FC19DC6, 0x240CA1CC, 0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
        0x983E5152, 0xA831C66D, 0xB00327C8, 0xBF597FC7, 0xC6E00BF3, 0xD5A79147, 0x06CA6351, 0x14292967,
        0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13, 0x650A7354, 0x766A0ABB, 0x81C2C92E, 0x92722C85,
        0xA2BFE8A1, 0xA81A664B, 0xC24B8B70, 0xC76C51A3, 0xD192E819, 0xD6990624, 0xF40E3585, 0x106AA070,
        0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5, 0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
        0x748F82EE, 0x78A5636F, 0x84C87814, 0x8CC70208, 0x90BEFFFA, 0xA4506CEB, 0xBEF9A3F7, 0xC67178F2
    };
    private static final int[][] CS_COEFF = {
        {0xE82E91B1, 0xB32700D0}, {0x44DE24C6, 0x88DFF51D},
        {0x3BEB65BC, 0x29514038}, {0xC89C5933, 0xB328CBDF},
        {0x8D1EC211, 0xD405B4D5}, {0x314EF5D5, 0x26E55F3C},
        {0xE92491B1, 0x607801C6}, {0xF0A5B9D5, 0x82B2C1FB},
        {0x06064CF3, 0xFA51A3DA}, {0xDA79FA60, 0x207CC464},
        {0xBED20560, 0x3C3C74F3}, {0x89F9C9F8, 0xD2D14B61},
        {0x35FA38C6, 0xBB04A2C1}, {0xCB49E3C6, 0xC5626167}
    };

    private static final long WS_IDLE_TTL_MS = 45_000L;
    private static final int WS_MAX_REUSES = 12;
    private static final Object WS_POOL_LOCK = new Object();
    private static PooledWsSession sPooledWs;

    private static final class PooledWsSession {
        final SSLSocket socket;
        final OutputStream out;
        final BufferedInputStream in;
        final String edgeVersion;
        long lastUsedMs;
        int reuseCount;

        PooledWsSession(SSLSocket socket, OutputStream out, BufferedInputStream in, String edgeVersion) {
            this.socket = socket;
            this.out = out;
            this.in = in;
            this.edgeVersion = edgeVersion;
            this.lastUsedMs = System.currentTimeMillis();
            this.reuseCount = 0;
        }

        boolean isReusable(String ver) {
            if (socket == null || socket.isClosed() || !socket.isConnected()) return false;
            if (reuseCount >= WS_MAX_REUSES) return false;
            if (System.currentTimeMillis() - lastUsedMs > WS_IDLE_TTL_MS) return false;
            return edgeVersion != null && edgeVersion.equals(ver);
        }

        void closeQuietly() {
            if (socket != null) {
                try { socket.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static PooledWsSession borrowPooledSession(String edgeVersion) {
        synchronized (WS_POOL_LOCK) {
            PooledWsSession p = sPooledWs;
            sPooledWs = null;
            if (p == null) return null;
            if (p.isReusable(edgeVersion)) return p;
            p.closeQuietly();
            return null;
        }
    }

    private static void returnPooledSession(PooledWsSession p) {
        if (p == null) return;
        p.reuseCount++;
        p.lastUsedMs = System.currentTimeMillis();
        PooledWsSession toClose = null;
        synchronized (WS_POOL_LOCK) {
            if (sPooledWs == null && p.reuseCount < WS_MAX_REUSES && !p.socket.isClosed()) {
                sPooledWs = p;
            } else {
                toClose = p;
            }
        }
        if (toClose != null) toClose.closeQuietly();
    }

    private volatile Socket activeSocket;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public static boolean isBuiltInEdgeEngine(OnlineEngine engine, OnlineSpeaker speaker) {
        // 绝不拦截本地离线 .so 音色 (type == 0)
        if (speaker == null || speaker.type == 0) {
            return false;
        }
        if (speaker.id != null && speaker.id.startsWith("edgetts_")) {
            return true;
        }
        if (engine != null && !TextUtils.isEmpty(engine.code)) {
            return "edgetts".equalsIgnoreCase(engine.code.trim());
        }
        return false;
    }

    boolean registerActiveSocket(Socket socket) {
        if (socket == null) return false;
        activeSocket = socket;
        if (!cancelled.get()) return true;
        if (activeSocket == socket) activeSocket = null;
        try { socket.close(); } catch (Throwable ignored) {}
        return false;
    }

    public void cancel() {
        cancelled.set(true);
        EngineHealthMonitor.releaseProbe("EdgeTTS", this);
        Socket s = activeSocket;
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
        PooledWsSession p;
        synchronized (WS_POOL_LOCK) {
            p = sPooledWs;
            sPooledWs = null;
        }
        if (p != null) p.closeQuietly();
    }

    static boolean shouldCountAsProviderFailure(boolean providerAudioReady, boolean benignFailure) {
        return !providerAudioReady && !benignFailure;
    }

    private static void notifySinkErrorOnce(TtsStreamSink sink, String message,
                                             AtomicBoolean notified) {
        if (sink == null || notified == null || !notified.compareAndSet(false, true)) return;
        try {
            sink.onError(message);
        } catch (Throwable ignored) {
            // A broken host callback must not be reclassified as a provider failure.
        }
    }

    public void synthesizeToSink(Context ctx, OnlineSpeaker speaker, float speed, float pitch, String text, TtsStreamSink sink) {
        synthesizeToSink(ctx, speaker, speed, pitch, 50.0f, text, sink);
    }

    public void synthesizeToSink(Context ctx, OnlineSpeaker speaker, float speed, float pitch, float volume, String text, TtsStreamSink sink) {
        if (sink == null) return;
        if (TextUtils.isEmpty(text)) {
            sink.onDone();
            return;
        }
        if (!EngineHealthMonitor.tryAcquireRequest("EdgeTTS", this)) {
            sink.onError("EdgeTTS 熔断冷却中 (" + EngineHealthMonitor.getRemainingCooldownSeconds("EdgeTTS") + "s)");
            return;
        }
        // cancel() may run before this queued synthesis starts. It can release
        // only a lease that already exists, so re-check after acquisition.
        if (cancelled.get()) {
            EngineHealthMonitor.releaseProbe("EdgeTTS", this);
            sink.onError("Cancelled");
            return;
        }
        long startMs = System.currentTimeMillis();
        final AtomicBoolean providerAudioReady = new AtomicBoolean(false);
        final AtomicBoolean errorCallbackSent = new AtomicBoolean(false);
        String voiceShort = resolveEdgeVoiceName(speaker);
        String rateStr = formatRate(speed);
        String pitchStr = formatPitch(pitch);
        String volumeStr = formatVolume(volume);
        try {
            byte[] mp3 = synthesizeWithRetry(ctx, voiceShort, rateStr, pitchStr, volumeStr, text);
            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                notifySinkErrorOnce(sink, "Cancelled", errorCallbackSent);
                return;
            }
            if (mp3 == null || mp3.length == 0) {
                EngineHealthMonitor.recordFailure("EdgeTTS", "Edge TTS returned empty audio", this);
                notifySinkErrorOnce(sink, "Edge TTS returned empty audio", errorCallbackSent);
                return;
            }
            int[] outRate = new int[] { 24000 };
            byte[] pcm = CloudAudioDecoder.decodeCompressedAudioToPcm(ctx, mp3, outRate, cancelled);
            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                return;
            }
            if (pcm == null || pcm.length == 0) {
                EngineHealthMonitor.recordFailure("EdgeTTS", "Edge TTS MP3 decode failed", this);
                notifySinkErrorOnce(sink, "Edge TTS MP3 decode failed", errorCallbackSent);
                return;
            }
            if ((pcm.length & ~1) <= 0 || Pcm16Framer.isAllZeroPcm16(pcm)) {
                EngineHealthMonitor.recordFailure("EdgeTTS", "Edge TTS returned silent audio", this);
                notifySinkErrorOnce(sink, "Edge TTS returned silent audio", errorCallbackSent);
                return;
            }
            // Valid, non-silent decoded PCM proves the provider request succeeded.
            // Failures in rate negotiation or host audio callbacks must not trip
            // the Edge TTS provider circuit breaker.
            providerAudioReady.set(true);
            EngineHealthMonitor.recordSuccess("EdgeTTS", System.currentTimeMillis() - startMs, this);
            int detectedRate = outRate[0] > 0 ? outRate[0] : 24000;
            int targetRate = sink.getTargetSampleRate(detectedRate);
            if (targetRate > 0 && detectedRate != targetRate) {
                pcm = CloudAudioDecoder.resamplePcm16Mono(pcm, detectedRate, targetRate);
            }
            int rate = targetRate > 0 ? targetRate : detectedRate;
            int finalEvenLen = pcm.length & ~1;
            if (finalEvenLen <= 0) {
                notifySinkErrorOnce(sink, "Edge TTS resampled audio is empty", errorCallbackSent);
                return;
            }
            if (finalEvenLen != pcm.length) {
                pcm = java.util.Arrays.copyOf(pcm, finalEvenLen);
            }
            pcm = Pcm16Framer.trimAndCompressSilencePcm16Mono(pcm, rate);
            Pcm16Framer.applyEdgeFadePcm16Mono(pcm, rate, true, true);
            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                return;
            }
            sink.onStart(rate);
            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                return;
            }
            sink.onPcmAvailable(pcm, 0, pcm.length);
            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                return;
            }
            sink.onDone();
        } catch (Throwable t) {
            if (!cancelled.get()) {
                if (shouldCountAsProviderFailure(providerAudioReady.get(), EngineHealthMonitor.isBenignFailure(t.getMessage()))) {
                    EngineHealthMonitor.recordFailure("EdgeTTS", t.getMessage(), this);
                } else {
                    EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                    if (!providerAudioReady.get()) OnlineDiagnostics.incCancelIgnoredFail();
                }
                String detail = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                notifySinkErrorOnce(sink, providerAudioReady.get()
                        ? "EdgeTTS audio delivery failed: " + detail
                        : "EdgeTTS v2 失败: " + detail, errorCallbackSent);
            } else {
                EngineHealthMonitor.releaseProbe("EdgeTTS", this);
                OnlineDiagnostics.incCancelIgnoredFail();
            }
        }
    }

    private byte[] synthesizeWithRetry(Context ctx, String voice, String rate, String pitch, String volume, String text) throws Exception {
        boolean refreshedEdgeVer = false;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (cancelled.get()) return null;
            String ver = getActiveEdgeVersion(ctx);
            try {
                return synthesizeOnce(ver, voice, rate, pitch, volume, text);
            } catch (HttpStatusException e) {
                if (e.statusCode == 403 && attempt < 2) {
                    boolean retriedSomething = false;
                    if (e.serverDateHeader != null) {
                        long serverSec = parseHttpDateSeconds(e.serverDateHeader);
                        if (serverSec > 0) {
                            long newSkew = serverSec - (System.currentTimeMillis() / 1000L);
                            if (Math.abs(newSkew - CLOCK_SKEW_SEC.get()) > 60L) {
                                CLOCK_SKEW_SEC.set(newSkew);
                                retriedSomething = true;
                            }
                        }
                    }
                    if (!refreshedEdgeVer) {
                        refreshedEdgeVer = true;
                        String latest = refreshLatestEdgeVersion(ctx);
                        if (latest != null && !latest.equals(ver)) {
                            retriedSomething = true;
                        }
                    }
                    if (retriedSomething) {
                        continue;
                    }
                }
                throw e;
            }
        }
        return null;
    }

    private static String getActiveEdgeVersion(Context ctx) {
        String v = cachedEdgeVersion;
        if (!TextUtils.isEmpty(v)) return v;
        if (ctx != null) {
            try {
                String saved = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                        .getString(KEY_EDGE_VERSION, null);
                if (!TextUtils.isEmpty(saved)) {
                    cachedEdgeVersion = saved;
                    return saved;
                }
            } catch (Throwable ignored) {}
        }
        return DEFAULT_CHROMIUM_VERSION;
    }

    private static synchronized String refreshLatestEdgeVersion(Context ctx) {
        long now = System.currentTimeMillis();
        if (ctx != null) {
            long last = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .getLong(KEY_LAST_SYNC_MS, 0L);
            if (now - last < 30 * 60 * 1000L) {
                return getActiveEdgeVersion(ctx);
            }
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(EDGE_UPDATES_API).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "MultiTTS-EdgeSync");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null && sb.length() < 512 * 1024) {
                    sb.append(line);
                }
            }

            JSONArray products = new JSONArray(sb.toString());
            String bestVer = null;
            for (int i = 0; i < products.length(); i++) {
                JSONObject prod = products.optJSONObject(i);
                if (prod == null || !"Stable".equalsIgnoreCase(prod.optString("Product"))) continue;
                JSONArray releases = prod.optJSONArray("Releases");
                if (releases == null) continue;
                for (int j = 0; j < releases.length(); j++) {
                    JSONObject rel = releases.optJSONObject(j);
                    if (rel == null) continue;
                    if ("Windows".equalsIgnoreCase(rel.optString("Platform"))
                            && "x64".equalsIgnoreCase(rel.optString("Architecture"))) {
                        String pv = rel.optString("ProductVersion", "").trim();
                        if (!pv.isEmpty() && compareVersions(pv, bestVer) > 0) {
                            bestVer = pv;
                        }
                    }
                }
            }
            if (!TextUtils.isEmpty(bestVer)) {
                cachedEdgeVersion = bestVer;
                if (ctx != null) {
                    ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putString(KEY_EDGE_VERSION, bestVer)
                            .putLong(KEY_LAST_SYNC_MS, now)
                            .apply();
                }
                android.util.Log.i("MultiTTS-EdgeV2", "已自动同步微软 Edge 最新版本号: " + bestVer);
                return bestVer;
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored2) {}
            }
        }
        return null;
    }

    private static int compareVersions(String a, String b) {
        if (b == null) return 1;
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Throwable t) { return 0; }
    }

    private static String resolveXmlLang(String voice) {
        if (!TextUtils.isEmpty(voice)) {
            String[] parts = voice.trim().split("-");
            if (parts.length >= 2 && parts[0].length() >= 2 && parts[1].length() >= 2) {
                return parts[0].toLowerCase(Locale.US) + "-" + parts[1].toUpperCase(Locale.US);
            }
        }
        return "zh-CN";
    }

    private byte[] synthesizeOnSession(PooledWsSession sess, String voice, String rate, String pitch, String volume, String text, String connId) throws Exception {
        if (!registerActiveSocket(sess.socket)) return null;
        try {
            sess.socket.setSoTimeout(12000);
            String ts = isoTimestamp();
            String cfgFrame = "X-Timestamp:" + ts + "\r\n"
                    + "Content-Type:application/json; charset=utf-8\r\n"
                    + "Path:speech.config\r\n\r\n"
                    + "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":false,\"wordBoundaryEnabled\":false},\"outputFormat\":\"" + OUTPUT_FORMAT + "\"}}}}";
            writeWsTextFrame(sess.out, cfgFrame);

            String xmlLang = resolveXmlLang(voice);
            String ssmlBody = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='" + escapeXml(xmlLang) + "'>"
                    + "<voice name='" + escapeXml(voice) + "'>"
                    + "<prosody pitch='" + pitch + "' rate='" + rate + "' volume='" + volume + "'>"
                    + escapeXml(text)
                    + "</prosody></voice></speak>";
            String ssmlFrame = "X-RequestId:" + connId + "\r\n"
                    + "Content-Type:application/ssml+xml\r\n"
                    + "X-Timestamp:" + ts + "\r\n"
                    + "Path:ssml\r\n\r\n"
                    + ssmlBody;
            writeWsTextFrame(sess.out, ssmlFrame);

            ByteArrayOutputStream audioOut = new ByteArrayOutputStream(32768);
            long startMs = System.currentTimeMillis();
            long hardDeadlineMs = startMs + 45000L;
            long firstAudioDeadlineMs = startMs + 18000L;
            boolean sawTurnEnd = false;
            while (!cancelled.get()) {
                long nowMs = System.currentTimeMillis();
                if (nowMs > hardDeadlineMs || (audioOut.size() == 0 && nowMs > firstAudioDeadlineMs)) {
                    throw new IOException(audioOut.size() == 0
                            ? "EdgeTTS first-audio timeout (18s)"
                            : "EdgeTTS synthesis timeout (45s)");
                }
                WsFrame frame = readWsMessage(sess.in, sess.out);
                if (frame == null || frame.opcode == 8) break;
                if (frame.opcode == 1) {
                    String txt = new String(frame.payload, StandardCharsets.UTF_8);
                    if (txt.contains("Path:turn.end")) {
                        sawTurnEnd = true;
                        break;
                    }
                } else if (frame.opcode == 2 && frame.payload.length >= 2) {
                    int hdrLen = ((frame.payload[0] & 0xFF) << 8) | (frame.payload[1] & 0xFF);
                    if (2 + hdrLen <= frame.payload.length) {
                        String binHdr = new String(frame.payload, 2, hdrLen, StandardCharsets.UTF_8);
                        if (binHdr.contains("Path:audio")) {
                            audioOut.write(frame.payload, 2 + hdrLen, frame.payload.length - 2 - hdrLen);
                        }
                    }
                }
            }
            byte[] bytes = audioOut.toByteArray();
            if (sawTurnEnd && !cancelled.get() && bytes.length > 0) {
                returnPooledSession(sess);
            } else {
                sess.closeQuietly();
            }
            return bytes;
        } catch (Throwable t) {
            sess.closeQuietly();
            throw t;
        } finally {
            activeSocket = null;
        }
    }

    private byte[] synthesizeOnce(String edgeVersion, String voice, String rate, String pitch, String volume, String text) throws Exception {
        String connId = UUID.randomUUID().toString().replace("-", "");
        PooledWsSession reused = borrowPooledSession(edgeVersion);
        if (reused != null) {
            try {
                byte[] res = synthesizeOnSession(reused, voice, rate, pitch, volume, text, connId);
                if (res != null && res.length > 0) {
                    return res;
                }
            } catch (Throwable ignored) {
                // 复用连接失效时静默回退到全新 TLS WebSocket 握手
            }
            if (cancelled.get()) return null;
        }
        long nowSec = (System.currentTimeMillis() / 1000L) + CLOCK_SKEW_SEC.get();
        String secMsGec = generateSecMsGecV2(nowSec);
        String query = "TrustedClientToken=" + TRUSTED_TOKEN
                + "&ConnectionId=" + connId
                + "&Sec-MS-GEC=" + secMsGec
                + "&Sec-MS-GEC-Version=2-" + edgeVersion;

        byte[] wsKeyBytes = new byte[16];
        RNG.nextBytes(wsKeyBytes);
        String wsKey = android.util.Base64.encodeToString(wsKeyBytes, android.util.Base64.NO_WRAP);
        String muid = randomHex(16);

        Socket rawSocket = new Socket();
        if (!registerActiveSocket(rawSocket)) return null;
        SSLSocket socket = null;
        boolean handedToPool = false;
        try {
            rawSocket.setTcpNoDelay(true);
            rawSocket.connect(new InetSocketAddress(HOST, PORT), 5000);
            if (cancelled.get()) return null;
            socket = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(rawSocket, HOST, PORT, true);
            if (!registerActiveSocket(socket)) return null;
            socket.setSoTimeout(12000);
            socket.startHandshake();
            OutputStream out = socket.getOutputStream();
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream(), 16384);

            String req = "GET " + WS_PATH + "?" + query + " HTTP/1.1\r\n"
                    + "Host: " + HOST + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Pragma: no-cache\r\n"
                    + "Cache-Control: no-cache\r\n"
                    + "Origin: " + ORIGIN + "\r\n"
                    + "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + edgeVersion.split("\\.")[0] + ".0.0.0 Safari/537.36 Edg/" + edgeVersion.split("\\.")[0] + ".0.0.0\r\n"
                    + "Accept-Language: en-US,en;q=0.9\r\n"
                    + "Cookie: muid=" + muid + ";\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            String statusLine = readAsciiLine(in);
            if (statusLine == null) throw new IOException("Empty HTTP response");
            int statusCode = parseStatusCode(statusLine);
            String serverDate = null;
            String hdr;
            while ((hdr = readAsciiLine(in)) != null && !hdr.isEmpty()) {
                int col = hdr.indexOf(':');
                if (col > 0 && hdr.substring(0, col).trim().equalsIgnoreCase("Date")) {
                    serverDate = hdr.substring(col + 1).trim();
                }
            }
            if (statusCode != 101) {
                throw new HttpStatusException(statusCode, serverDate, "HTTP " + statusCode);
            }

            String ts = isoTimestamp();
            String cfgFrame = "X-Timestamp:" + ts + "\r\n"
                    + "Content-Type:application/json; charset=utf-8\r\n"
                    + "Path:speech.config\r\n\r\n"
                    + "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":false,\"wordBoundaryEnabled\":false},\"outputFormat\":\"" + OUTPUT_FORMAT + "\"}}}}";
            writeWsTextFrame(out, cfgFrame);

            String xmlLang = resolveXmlLang(voice);
            String ssmlBody = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='" + escapeXml(xmlLang) + "'>"
                    + "<voice name='" + escapeXml(voice) + "'>"
                    + "<prosody pitch='" + pitch + "' rate='" + rate + "' volume='" + volume + "'>"
                    + escapeXml(text)
                    + "</prosody></voice></speak>";
            String ssmlFrame = "X-RequestId:" + connId + "\r\n"
                    + "Content-Type:application/ssml+xml\r\n"
                    + "X-Timestamp:" + ts + "\r\n"
                    + "Path:ssml\r\n\r\n"
                    + ssmlBody;
            writeWsTextFrame(out, ssmlFrame);

            ByteArrayOutputStream audioOut = new ByteArrayOutputStream(32768);
            long startMs = System.currentTimeMillis();
            long hardDeadlineMs = startMs + 45000L;
            long firstAudioDeadlineMs = startMs + 18000L;
            boolean sawTurnEnd = false;
            while (!cancelled.get()) {
                long nowMs = System.currentTimeMillis();
                if (nowMs > hardDeadlineMs || (audioOut.size() == 0 && nowMs > firstAudioDeadlineMs)) {
                    throw new IOException(audioOut.size() == 0
                            ? "EdgeTTS first-audio timeout (18s)"
                            : "EdgeTTS synthesis timeout (45s)");
                }
                WsFrame frame = readWsMessage(in, out);
                if (frame == null || frame.opcode == 8) break;
                if (frame.opcode == 1) {
                    String txt = new String(frame.payload, StandardCharsets.UTF_8);
                    if (txt.contains("Path:turn.end")) {
                        sawTurnEnd = true;
                        break;
                    }
                } else if (frame.opcode == 2 && frame.payload.length >= 2) {
                    int hdrLen = ((frame.payload[0] & 0xFF) << 8) | (frame.payload[1] & 0xFF);
                    if (2 + hdrLen <= frame.payload.length) {
                        String binHdr = new String(frame.payload, 2, hdrLen, StandardCharsets.UTF_8);
                        if (binHdr.contains("Path:audio")) {
                            audioOut.write(frame.payload, 2 + hdrLen, frame.payload.length - 2 - hdrLen);
                        }
                    }
                }
            }
            byte[] resBytes = audioOut.toByteArray();
            if (sawTurnEnd && !cancelled.get() && resBytes.length > 0 && socket != null) {
                returnPooledSession(new PooledWsSession(socket, out, in, edgeVersion));
                handedToPool = true;
            }
            return resBytes;
        } finally {
            activeSocket = null;
            if (!handedToPool) {
                if (socket != null) {
                    try { socket.close(); } catch (Throwable ignored) {}
                }
                try { rawSocket.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static String resolveEdgeVoiceName(OnlineSpeaker s) {
        if (s != null) {
            if (!TextUtils.isEmpty(s.code) && s.code.contains("-")) return s.code.trim();
            if (!TextUtils.isEmpty(s.id) && s.id.startsWith("edgetts_")) {
                String sub = s.id.substring("edgetts_".length());
                int us = sub.lastIndexOf('_');
                if (us > 0) sub = sub.substring(0, us);
                return sub;
            }
            if (!TextUtils.isEmpty(s.name)) return s.name.trim();
        }
        return "zh-CN-XiaoxiaoNeural";
    }

    private static String formatRate(float speed) {
        float pct = (speed - 50.0f) * 2.0f;
        int rounded = Math.max(-90, Math.min(150, Math.round(pct)));
        return (rounded >= 0 ? "+" : "") + rounded + "%";
    }

    private static String formatPitch(float pitch) {
        // 宿主 pitch 正常基准值为 50.0f（0~100 刻度），原版减 25.0f 会导致默认多出 +50Hz 造成声音尖细
        float hz = (pitch - 50.0f) * 1.0f;
        int rounded = Math.max(-50, Math.min(50, Math.round(hz)));
        return (rounded >= 0 ? "+" : "") + rounded + "Hz";
    }

    private static String formatVolume(float volume) {
        float pct = (volume - 50.0f) * 2.0f;
        int rounded = Math.max(-90, Math.min(100, Math.round(pct)));
        return (rounded >= 0 ? "+" : "") + rounded + "%";
    }

    /**
     * 计算 Sec-MS-GEC v2 令牌：<16位CS64>-<64位自定义SHA256>
     */
    public static String generateSecMsGecV2(long unixSeconds) {
        long secs = unixSeconds + WIN_EPOCH_SEC;
        secs -= (secs % 300L);
        long ticks = secs * 10000000L;
        byte[] data = (Long.toString(ticks) + TRUSTED_TOKEN).getBytes(StandardCharsets.US_ASCII);

        byte[] digest = customSha256(data);
        int ka = ((digest[0] & 0xFF) | ((digest[1] & 0xFF) << 8) | ((digest[2] & 0xFF) << 16) | ((digest[3] & 0xFF) << 24)) | 1;
        int kb = ((digest[4] & 0xFF) | ((digest[5] & 0xFF) << 8) | ((digest[6] & 0xFF) << 16) | ((digest[7] & 0xFF) << 24)) | 1;
        long cs64 = computeCs64(data, ka, kb);

        StringBuilder sb = new StringBuilder(81);
        for (int i = 0; i < 8; i++) {
            int b = (int) ((cs64 >>> (i * 8)) & 0xFFL);
            sb.append(HEX[(b >>> 4) & 0xF]).append(HEX[b & 0xF]);
        }
        sb.append('-');
        for (byte b : digest) {
            sb.append(HEX[(b >>> 4) & 0xF]).append(HEX[b & 0xF]);
        }
        return sb.toString();
    }

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private static int ror(int v, int n) {
        return (v >>> n) | (v << (32 - n));
    }

    private static int rol16(int v) {
        return (v << 16) | (v >>> 16);
    }

    private static void expandSchedule(int[] w, int start) {
        for (int i = start; i < 64; i++) {
            int x = w[i - 2];
            int y = w[i - 15];
            int s1 = ror(x, 17) ^ ror(x, 19) ^ (x >>> 10);
            int s0 = ror(y, 7) ^ ror(y, 18) ^ (y >>> 3);
            w[i] = s1 + w[i - 7] + s0 + w[i - 16];
        }
    }

    private static int[] shaRounds(int[] state, int[] w, int startRound) {
        int a = state[0], b = state[1], c = state[2], d = state[3];
        int e = state[4], f = state[5], g = state[6], h = state[7];
        for (int i = startRound; i < 64; i++) {
            int k = (startRound == 14 && i == 14) ? 0xC9DC06A7 : SHA_K[i];
            int s1 = ror(e, 6) ^ ror(e, 11) ^ ror(e, 25);
            int ch = (e & f) ^ ((~e) & g);
            int t1 = h + s1 + ch + k + w[i];
            int s0 = ror(a, 2) ^ ror(a, 13) ^ ror(a, 22);
            int maj = (a & b) ^ (a & c) ^ (b & c);
            int t2 = s0 + maj;
            h = g; g = f; f = e; e = d + t1;
            d = c; c = b; b = a; a = t1 + t2;
        }
        return new int[] { a, b, c, d, e, f, g, h };
    }

    private static int[] initShaState(byte[] first7) {
        int[] w = new int[64];
        w[14] = ((first7[0] & 0xFF) << 16) | ((first7[1] & 0xFF) << 8) | (first7[2] & 0xFF);
        w[15] = ((first7[3] & 0xFF) << 24) | ((first7[4] & 0xFF) << 16) | ((first7[5] & 0xFF) << 8) | (first7[6] & 0xFF);
        for (int i = 16; i < 30; i++) {
            int val = SHA_SCHED0[i - 16];
            if (i - 2 >= 14) {
                int x = w[i - 2];
                int s1 = ror(x, 17) ^ ror(x, 19) ^ (x >>> 10);
                val += (i == 16) ? (s1 ^ 0x000B92C0) : s1;
            }
            if (i - 7 >= 14) {
                val += w[i - 7];
            }
            if (i - 15 >= 14) {
                int y = w[i - 15];
                int s0 = ror(y, 7) ^ ror(y, 18) ^ (y >>> 3);
                val += (i == 29) ? (s0 ^ 0x059C0B80) : s0;
            }
            w[i] = val;
        }
        int x = w[28], y = w[15];
        int s1 = ror(x, 17) ^ ror(x, 19) ^ (x >>> 10);
        int s0 = ror(y, 7) ^ ror(y, 18) ^ (y >>> 3);
        w[30] = s1 + w[23] + s0 + w[14] + 0xC9DC06A7 - SHA_K[14];
        expandSchedule(w, 31);
        int[] wk = shaRounds(SHA_STATE0, w, 14);
        int[] out = new int[8];
        for (int i = 0; i < 8; i++) out[i] = SHA_INIT[i] + wk[i];
        return out;
    }

    private static byte[] customSha256(byte[] data) {
        int totalLen = 57 + data.length;
        int remLen = data.length - 7;
        int zeros = (55 - (totalLen % 64) + 64) % 64;
        byte[] padded = new byte[remLen + 1 + zeros + 8];
        System.arraycopy(data, 7, padded, 0, remLen);
        padded[remLen] = (byte) 0x80;
        long bitLen = (long) totalLen * 8L;
        for (int i = 0; i < 8; i++) {
            padded[padded.length - 1 - i] = (byte) ((bitLen >>> (i * 8)) & 0xFFL);
        }
        int[] st = initShaState(data);
        int[] w = new int[64];
        for (int off = 0; off < padded.length; off += 64) {
            for (int i = 0; i < 16; i++) {
                int p = off + i * 4;
                w[i] = ((padded[p] & 0xFF) << 24) | ((padded[p + 1] & 0xFF) << 16)
                        | ((padded[p + 2] & 0xFF) << 8) | (padded[p + 3] & 0xFF);
            }
            expandSchedule(w, 16);
            int[] wk = shaRounds(st, w, 0);
            for (int i = 0; i < 8; i++) st[i] += wk[i];
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 8; i++) {
            out[i * 4] = (byte) (st[i] >>> 24);
            out[i * 4 + 1] = (byte) (st[i] >>> 16);
            out[i * 4 + 2] = (byte) (st[i] >>> 8);
            out[i * 4 + 3] = (byte) st[i];
        }
        return out;
    }

    private static long computeCs64(byte[] data, int ka, int kb) {
        int fa = ka * 0x82893933;
        int fb = kb * 0x82893933;
        int rawLen = 1 + data.length;
        int wordCount = (rawLen + 3) / 4;
        if ((wordCount & 1) != 0) wordCount++;
        byte[] raw = new byte[wordCount * 4];
        System.arraycopy(data, 0, raw, 1, data.length);

        int total = CS_COEFF.length + wordCount;
        int[] terms = new int[total];
        int[] offs = new int[total];
        for (int i = 0; i < CS_COEFF.length; i++) {
            terms[i] = CS_COEFF[i][0] * ((i & 1) == 0 ? fa : fb);
            offs[i] = CS_COEFF[i][1];
        }
        for (int i = 0; i < wordCount; i++) {
            int p = i * 4;
            int wd = (raw[p] & 0xFF) | ((raw[p + 1] & 0xFF) << 8)
                    | ((raw[p + 2] & 0xFF) << 16) | ((raw[p + 3] & 0xFF) << 24);
            int tm = wd * ((i & 1) == 0 ? ka : kb);
            int of = rol16(wd) * ((i & 1) == 0 ? 0xEF0569FB : 0xC31713DB);
            if (i == 0) {
                tm += 0xF2F90B1A * fa;
                of += 0x0B1A0000;
            }
            terms[CS_COEFF.length + i] = tm;
            offs[CS_COEFF.length + i] = of;
        }

        int sa = 0, sl = 0, cst = 0, acc = 0;
        for (int i = 0; i < total; i += 2) {
            int x = terms[i];
            int y = terms[i + 1];
            int q = rol16(offs[i] + x) * 0x76F50F34;
            sa += rol16(q) * 0xC3EFEA97 + q;
            q = rol16(offs[i + 1] + y) * 0x1881CE3C;
            sl = rol16(q) * 0x35BD1EC9 + q;
            sa += sl;

            cst = cst * ka + x;
            cst = rol16(cst) * 0xCF98B111;
            cst = rol16(cst) * 0x87085B9F;
            cst = rol16(cst) * 0x12CEB96D;
            cst = rol16(cst) * 0x257E1D83;
            acc += cst;

            int t = cst * kb + y;
            t = rol16(t) * 0xA27416F5;
            t = rol16(t) * 0xD38396FF;
            t = rol16(t) * 0x7C932B89;
            cst = rol16(t) * 0xBFA49F69;
            acc += cst;
        }
        int w0 = sl ^ cst;
        int w1 = sa ^ acc;
        return ((w1 & 0xFFFFFFFFL) << 32) | (w0 & 0xFFFFFFFFL);
    }

    static final class WsFrame {
        final boolean fin;
        final int opcode;
        final byte[] payload;
        WsFrame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private static void writeWsTextFrame(OutputStream out, String text) throws IOException {
        writeWsFrame(out, 0x81, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeWsPongFrame(OutputStream out, byte[] payload) throws IOException {
        writeWsFrame(out, 0x8A, payload);
    }

    private static void writeWsFrame(OutputStream out, int firstByte, byte[] payload) throws IOException {
        byte[] mask = new byte[4];
        RNG.nextBytes(mask);
        int len = payload.length;
        int hdrSize = (len <= 125) ? 6 : (len <= 65535 ? 8 : 14);
        byte[] frame = new byte[hdrSize + len];
        int p = 0;
        frame[p++] = (byte) firstByte;
        if (len <= 125) {
            frame[p++] = (byte) (0x80 | len);
        } else if (len <= 65535) {
            frame[p++] = (byte) (0x80 | 126);
            frame[p++] = (byte) ((len >>> 8) & 0xFF);
            frame[p++] = (byte) (len & 0xFF);
        } else {
            frame[p++] = (byte) (0x80 | 127);
            for (int i = 7; i >= 0; i--) {
                frame[p++] = (byte) (((long) len >>> (i * 8)) & 0xFFL);
            }
        }
        System.arraycopy(mask, 0, frame, p, 4);
        p += 4;
        for (int i = 0; i < len; i++) {
            frame[p + i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        out.write(frame);
        out.flush();
    }

    static WsFrame readWsMessage(InputStream in, OutputStream out) throws IOException {
        int dataOpcode = -1;
        ByteArrayOutputStream fragBuf = null;
        while (true) {
            WsFrame f = readWsFrame(in);
            if (f == null) return null;
            if (f.opcode == 8) return f;
            if (f.opcode == 9) {
                if (out != null) writeWsPongFrame(out, f.payload);
                continue;
            }
            if (f.opcode == 10) {
                continue;
            }
            if (f.opcode == 0) {
                if (fragBuf == null) continue;
                fragBuf.write(f.payload);
                if (f.fin) {
                    return new WsFrame(true, dataOpcode, fragBuf.toByteArray());
                }
            } else {
                if (f.fin) {
                    return f;
                }
                dataOpcode = f.opcode;
                fragBuf = new ByteArrayOutputStream(Math.max(4096, f.payload.length * 2));
                fragBuf.write(f.payload);
            }
        }
    }

    private static WsFrame readWsFrame(InputStream in) throws IOException {
        int b1 = in.read();
        if (b1 < 0) return null;
        int b2 = in.read();
        if (b2 < 0) return null;
        boolean fin = (b1 & 0x80) != 0;
        int opcode = b1 & 0x0F;
        boolean masked = (b2 & 0x80) != 0;
        long len = b2 & 0x7F;
        if (len == 126) {
            len = ((readByte(in) & 0xFF) << 8) | (readByte(in) & 0xFF);
        } else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) {
                len = (len << 8) | (readByte(in) & 0xFF);
            }
        }
        byte[] mask = null;
        if (masked) {
            mask = readExact(in, 4);
        }
        if (len < 0 || len > 32 * 1024 * 1024) throw new IOException("Frame too large: " + len);
        byte[] payload = readExact(in, (int) len);
        if (masked && mask != null) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i & 3];
            }
        }
        return new WsFrame(fin, opcode, payload);
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException();
        return b;
    }

    private static byte[] readExact(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException();
            off += r;
        }
        return b;
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') bos.write(b);
        }
        if (b == -1 && bos.size() == 0) return null;
        return new String(bos.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static int parseStatusCode(String line) {
        String[] p = line.split(" ");
        if (p.length >= 2) {
            try { return Integer.parseInt(p[1].trim()); } catch (Throwable ignored) {}
        }
        return -1;
    }

    private static long parseHttpDateSeconds(String dateStr) {
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("GMT"));
            Date d = sdf.parse(dateStr);
            return d != null ? (d.getTime() / 1000L) : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private static String isoTimestamp() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    private static String randomHex(int numBytes) {
        byte[] b = new byte[numBytes];
        RNG.nextBytes(b);
        StringBuilder sb = new StringBuilder(numBytes * 2);
        for (byte x : b) {
            sb.append(HEX[(x >>> 4) & 0xF]).append(HEX[x & 0xF]);
        }
        return sb.toString();
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("'", "&apos;")
                .replace("\"", "&quot;");
    }

    private static final class HttpStatusException extends IOException {
        final int statusCode;
        final String serverDateHeader;
        HttpStatusException(int code, String dateHdr, String msg) {
            super(msg);
            this.statusCode = code;
            this.serverDateHeader = dateHdr;
        }
    }
}
