package io.legado.app.help.readaloud.online;

import android.content.Context;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

/**
 * 讯飞配音 (xfpeiyin, 原版 F6.x) 纯 Java 并发直连通道。
 * 绕过宿主 Cronet + riObj 全局互斥锁，支持与本地离线引擎并行预合成与流式解码。
 */
public final class XfPeiyinTtsClient {

    public static final String HEALTH_KEY = "xfpeiyin";

    private static final String SIGN_URL = "https://peiyin.xunfei.cn/web-server/1.0/works_synth_sign";
    private static final String SYNTH_URL = "https://peiyin.xunfei.cn/synth";
    private static final String AES_KEY = "G%.g7\"Y&Nf^40Ee<";
    private static final String AES_TRANSFORMATION = "AES/ECB/PKCS5Padding";
    private static final String CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36";
    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int READ_TIMEOUT_MS = 8_000;
    private static final int MAX_AUDIO_BYTES = 16 * 1024 * 1024;
    private static final int MAX_CHUNK_CHARS = 200;
    private static final SecureRandom RNG = new SecureRandom();

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private static boolean isEmptyStr(String s) { return s == null || s.isEmpty(); }

    private volatile HttpURLConnection activeConn;

    public static boolean isBuiltInXfPeiyinEngine(OnlineEngine engine, OnlineSpeaker speaker) {
        if (speaker == null || speaker.type == 0) {
            return false;
        }
        if (false) {
            return false;
        }
        String id = speaker.id != null ? speaker.id.trim().toLowerCase(Locale.US) : "";
        if (id.startsWith("xfpeiyin_")) {
            return true;
        }
        String grp = speaker.group != null ? speaker.group.trim().toLowerCase(Locale.US) : "";
        if ("xfpeiyin".equals(grp)) {
            return true;
        }
        String code = (engine != null && engine.code != null) ? engine.code.trim().toLowerCase(Locale.US) : "";
        return "xfpeiyin".equals(code);
    }

    static String resolveVid(OnlineSpeaker speaker) {
        if (speaker == null) return "";
        String param = speaker.param != null ? speaker.param.trim() : "";
        if (!param.isEmpty()) {
            String first = param.split(",")[0].trim();
            if (first.startsWith("@") && speaker.extendUI != null && !speaker.extendUI.isEmpty()) {
                String resolved = lookupExtendParam(speaker.extendUI, first);
                if (!resolved.isEmpty()) return resolved;
            }
            if (!first.isEmpty() && !first.startsWith("@")) {
                return first;
            }
        }
        return speaker.code != null ? speaker.code.trim() : "";
    }

    private static String lookupExtendParam(String extendUI, String key) {
        if (extendUI == null || extendUI.isEmpty() || key == null || key.isEmpty()) return "";
        String bare = key.startsWith("@") ? key.substring(1) : key;
        String trimmed = extendUI.trim();
        if (trimmed.startsWith("[")) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(trimmed);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    String code = item.optString("code", "").trim();
                    if (bare.equals(code) || key.equals(code)) {
                        String val = item.optString("value", "").trim();
                        if (!val.isEmpty()) return val;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            JSONObject obj = new JSONObject(trimmed);
            if (obj.has(key)) return obj.optString(key, "").trim();
            if (obj.has(bare)) return obj.optString(bare, "").trim();
        } catch (Throwable ignored) {
        }
        return "";
    }

    static int mapSpeed(float speed) {
        int val = (int) ((4.0f * speed) - 200.0f);
        return Math.max(-200, Math.min(200, val));
    }

    static int mapVolume(float volume) {
        // 预留 -4 源头动态余量，降低讯飞服务端满幅削波；最终响度由 AudioPostProcessCallback 统一拉齐
        int val = (int) Math.round((volume * 0.4d) - 24.0d);
        return Math.max(-20, Math.min(16, val));
    }

    private static boolean isSentenceBoundary(char c) {
        return c == '。' || c == '！' || c == '？' || c == '；'
                || c == '\n' || c == '!' || c == '?' || c == ';';
    }

    private static boolean isTrailingClosingPunct(char c) {
        return c == '”' || c == '’' || c == '"' || c == '\''
                || c == '）' || c == ')' || c == '】' || c == ']'
                || c == '》' || c == '」' || c == '』'
                || c == '。' || c == '！' || c == '？' || c == '!';
    }

    static boolean hasSpeakableChar(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) return true;
        }
        return false;
    }

    static List<String> splitSentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return out;

        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            cur.append(c);
            if ((isSentenceBoundary(c) && cur.length() >= 8) || cur.length() >= MAX_CHUNK_CHARS) {
                while (i + 1 < trimmed.length() && isTrailingClosingPunct(trimmed.charAt(i + 1))) {
                    i++;
                    cur.append(trimmed.charAt(i));
                }
                String seg = cur.toString().trim();
                if (hasSpeakableChar(seg)) {
                    out.add(seg);
                } else if (!seg.isEmpty() && !out.isEmpty()) {
                    int lastIdx = out.size() - 1;
                    out.set(lastIdx, out.get(lastIdx) + seg);
                }
                cur.setLength(0);
            }
        }
        String tail = cur.toString().trim();
        if (hasSpeakableChar(tail)) {
            out.add(tail);
        } else if (!tail.isEmpty() && !out.isEmpty()) {
            int lastIdx = out.size() - 1;
            out.set(lastIdx, out.get(lastIdx) + tail);
        }
        return out;
    }

    static String md5Hex(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    static byte[] aesEncrypt(byte[] plain) throws Exception {
        SecretKeySpec keySpec = new SecretKeySpec(AES_KEY.getBytes(StandardCharsets.UTF_8), "AES");
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, keySpec);
        return cipher.doFinal(plain);
    }

    static byte[] aesDecrypt(byte[] cipherBytes) throws Exception {
        SecretKeySpec keySpec = new SecretKeySpec(AES_KEY.getBytes(StandardCharsets.UTF_8), "AES");
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, keySpec);
        return cipher.doFinal(cipherBytes);
    }

    static String buildSynthUrl(String ts, String signText, String vid, int volume, int speed, String content) throws Exception {
        return SYNTH_URL
                + "?ts=" + URLEncoder.encode(ts, "UTF-8")
                + "&sign=" + URLEncoder.encode(signText, "UTF-8")
                + "&sid="
                + "&vid=" + URLEncoder.encode(vid != null ? vid : "", "UTF-8")
                + "&volume=" + volume
                + "&speed=" + speed
                + "&content=" + URLEncoder.encode(content, "UTF-8")
                + "&listen=0";
    }

    private static String randomPublicIp() {
        int a = 11 + RNG.nextInt(100);
        if (a == 10 || a == 127) a = 58;
        int b = 1 + RNG.nextInt(250);
        int c = 1 + RNG.nextInt(250);
        int d = 1 + RNG.nextInt(250);
        return a + "." + b + "." + c + "." + d;
    }

    public void cancel() {
        cancelled.set(true);
        EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
        HttpURLConnection conn = activeConn;
        if (conn != null) {
            try { conn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private boolean registerConn(HttpURLConnection conn) {
        activeConn = conn;
        if (!cancelled.get()) return true;
        if (activeConn == conn) activeConn = null;
        try { conn.disconnect(); } catch (Throwable ignored) {}
        return false;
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
            sink.onError("讯飞配音熔断冷却中 (" + EngineHealthMonitor.getRemainingCooldownSeconds(HEALTH_KEY) + "s)");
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
        final String vid = resolveVid(speaker);
        final int spdInt = 0; // 固定传 speed=0 获取自然基准音频，交由本地 Sonic 做保音调变速
        final int volInt = mapVolume(volume);
        final String fakeIp = randomPublicIp();

        try {
            List<String> chunks = splitSentences(text);
            if (chunks.isEmpty()) {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                sink.onDone();
                return;
            }

            int streamRate = -1;
            ByteArrayOutputStream fullPcm = new ByteArrayOutputStream(32768);

            for (int ci = 0; ci < chunks.size(); ci++) {
                if (cancelled.get()) {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                    return;
                }
                String chunk = chunks.get(ci);
                byte[] mp3 = synthesizeChunkWithRetry(chunk, vid, volInt, spdInt, fakeIp);
                if (cancelled.get()) {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    notifyErrorOnce(sink, "Cancelled", errorCallbackSent);
                    return;
                }
                if (mp3 == null || mp3.length == 0) {
                    throw new IOException("讯飞配音返回空音频");
                }

                int[] outRate = new int[] { 24000 };
                byte[] pcm = CloudAudioDecoder.decodeCompressedAudioToPcm(ctx, mp3, outRate, cancelled);
                if (cancelled.get()) {
                    EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                    return;
                }
                if (pcm == null || pcm.length == 0 || (pcm.length & ~1) <= 0 || Pcm16Framer.isAllZeroPcm16(pcm)) {
                    throw new IOException("讯飞配音音频解码为空或静音");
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
                    throw new IOException("讯飞配音重采样后音频为空");
                }
                fullPcm.write(pcm, 0, evenLen);
            }

            if (cancelled.get()) {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                return;
            }
            byte[] allPcm = fullPcm.toByteArray();
            if (allPcm.length <= 0 || streamRate <= 0) {
                EngineHealthMonitor.recordFailure(HEALTH_KEY, "讯飞配音未产出有效音频", this);
                notifyErrorOnce(sink, "讯飞配音未产出有效音频", errorCallbackSent);
                return;
            }
            allPcm = Pcm16Framer.trimAndCompressSilencePcm16Mono(allPcm, streamRate);
            float speedMul = Math.max(0.5f, Math.min(3.0f, speed / 50.0f));
            float pitchMul = Math.max(0.5f, Math.min(2.0f, pitch / 50.0f));
            if (!SonicPcmProcessor.isIdentity(speedMul, pitchMul)) {
                SonicPcmProcessor sonic = new SonicPcmProcessor(streamRate, speedMul, pitchMul);
                byte[] processed = sonic.processBytes(allPcm, 0, allPcm.length, true);
                if (processed != null && (processed.length & ~1) > 0) {
                    allPcm = processed;
                }
            }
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
                notifyErrorOnce(sink, "讯飞配音直连失败: " + detail, errorCallbackSent);
            } else {
                EngineHealthMonitor.releaseProbe(HEALTH_KEY, this);
                OnlineDiagnostics.incCancelIgnoredFail();
            }
        }
    }

    private byte[] synthesizeChunkWithRetry(String chunk, String vid, int volInt, int spdInt, String fakeIp) throws Exception {
        Exception lastErr = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            if (cancelled.get()) throw new IOException("Cancelled");
            try {
                return synthesizeChunkOnce(chunk, vid, volInt, spdInt, fakeIp);
            } catch (Exception e) {
                lastErr = e;
                if (cancelled.get()) throw e;
            }
        }
        throw lastErr != null ? lastErr : new IOException("讯飞配音请求失败");
    }

    private byte[] synthesizeChunkOnce(String chunk, String vid, int volInt, int spdInt, String fakeIp) throws Exception {
        String hash = md5Hex(chunk);
        String innerJson = "{\"synth_text_hash_code\":\"" + hash + "\"}";
        String encryptedB64 = Base64.encodeToString(aesEncrypt(innerJson.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        String reqBody = "{\"req\":\"" + encryptedB64 + "\"}";

        byte[] signRespBytes = httpPostJson(SIGN_URL, reqBody, fakeIp);
        if (cancelled.get()) throw new IOException("Cancelled");
        String signRespStr = new String(signRespBytes, StandardCharsets.UTF_8).trim();
        if (signRespStr.isEmpty()) {
            throw new IOException("works_synth_sign 返回空响应");
        }
        JSONObject outer = new JSONObject(signRespStr);
        String bodyEnc = outer.optString("body", "");
        if (bodyEnc.isEmpty()) {
            throw new IOException("works_synth_sign 缺少 body: " + signRespStr);
        }
        String decryptedStr = new String(aesDecrypt(Base64.decode(bodyEnc, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        JSONObject signJson = new JSONObject(decryptedStr);
        String ts = signJson.optString("time_stamp", "");
        String signText = signJson.optString("sign_text", "");
        if (ts.isEmpty() || signText.isEmpty()) {
            throw new IOException("works_synth_sign 解密缺少 ts/sign_text");
        }

        String synthUrl = buildSynthUrl(ts, signText, vid, volInt, spdInt, chunk);
        byte[] audio = httpGetBytes(synthUrl, fakeIp);
        if (audio.length > 0 && audio[0] == '{') {
            String maybeErr = new String(audio, 0, Math.min(audio.length, 256), StandardCharsets.UTF_8);
            throw new IOException("synth 接口返回异常 JSON: " + maybeErr);
        }
        return audio;
    }

    private byte[] httpPostJson(String urlStr, String jsonBody, String fakeIp) throws IOException {
        HttpURLConnection conn = null;
        try {
            CloudHttpHelper.ensureHttpPoolTuned();
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("User-Agent", CHROME_UA);
            conn.setRequestProperty("X-Forwarded-For", fakeIp);
            conn.setRequestProperty("Referer", "https://peiyin.xunfei.cn/");
            conn.setRequestProperty("Content-Type", "application/json");
            if (!registerConn(conn)) throw new IOException("Cancelled");
            byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " on sign");
            }
            return readBounded(conn.getInputStream());
        } finally {
            if (activeConn == conn) activeConn = null;
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    private byte[] httpGetBytes(String urlStr, String fakeIp) throws IOException {
        HttpURLConnection conn = null;
        try {
            CloudHttpHelper.ensureHttpPoolTuned();
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", CHROME_UA);
            conn.setRequestProperty("X-Forwarded-For", fakeIp);
            conn.setRequestProperty("Referer", "https://peiyin.xunfei.cn/");
            if (!registerConn(conn)) throw new IOException("Cancelled");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " on synth");
            }
            return readBounded(conn.getInputStream());
        } finally {
            if (activeConn == conn) activeConn = null;
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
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
                if (total > MAX_AUDIO_BYTES) {
                    throw new IOException("讯飞配音响应超过 16 MiB 上限");
                }
                bos.write(buf, 0, n);
            }
        }
        return bos.toByteArray();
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

}
