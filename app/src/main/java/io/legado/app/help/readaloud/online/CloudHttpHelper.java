package io.legado.app.help.readaloud.online;


import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HTTP 错误判定、流读取、URL 规整与签名哈希工具类：
 * 从 CloudAiTtsEngine 拆分，减少单类体量并集中网络错误分类逻辑。
 */
public final class CloudHttpHelper {

    private static volatile boolean sHttpPoolTuned = false;

    private CloudHttpHelper() {
    }

    /**
     * 扩容 Android HttpURLConnection 默认连接池（默认仅 5 条空闲连接），
     * 避免在火山/讯飞/Fish/MiMo/Gemini/Ali 多引擎混听时频繁挤掉热 TLS 连接重新握手。
     */
    public static void ensureHttpPoolTuned() {
        if (sHttpPoolTuned) return;
        sHttpPoolTuned = true;
        try {
            System.setProperty("http.keepAlive", "true");
            System.setProperty("http.maxConnections", "16");
        } catch (Throwable ignored) {}
    }

    /**
     * 安全排空并关闭响应流（上限 64KB），让底层 TLS socket 得以回到连接池复用，而非直接 disconnect 销毁。
     */
    public static void drainAndClose(HttpURLConnection conn) {
        if (conn == null) return;
        try {
            InputStream is = null;
            try {
                is = conn.getInputStream();
            } catch (Throwable ignored) {
                is = conn.getErrorStream();
            }
            if (is != null) {
                byte[] buf = new byte[4096];
                int total = 0;
                while (total < 65536) {
                    int n = is.read(buf);
                    if (n <= 0) break;
                    total += n;
                }
                is.close();
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isTimeoutException(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth++ < 6) {
            if (cur instanceof java.net.SocketTimeoutException) return true;
            String msg = cur.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.US);
                if (lower.contains("timed out") || lower.contains("timeout")) return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    public static boolean isTransientGatewayOrNetError(Throwable t) {
        if (t == null) return false;
        if (t instanceof java.net.ConnectException || t instanceof java.net.UnknownHostException) return true;
        String msg = t.getMessage();
        if (msg == null) return false;
        return msg.contains("HTTP 502") || msg.contains("HTTP 503") || msg.contains("HTTP 504")
                || msg.contains("Connection reset") || msg.contains("unexpected end of stream");
    }

    public static boolean hasHttpStatus(Throwable t, int... codes) {
        if (t == null || codes == null || codes.length == 0) return false;
        for (Throwable c = t; c != null; c = c.getCause()) {
            String m = c.getMessage();
            if (m == null || m.isEmpty()) continue;
            String lower = m.toLowerCase(Locale.US);
            for (int code : codes) {
                String s = Integer.toString(code);
                if (lower.contains("http " + s) || lower.contains("status=" + s)
                        || lower.contains("status code " + s) || lower.contains("code=" + s)
                        || lower.contains("\"code\":" + s) || lower.startsWith(s + " ")
                        || lower.contains(" " + s + " ")) {
                    if (lower.contains("http") || lower.contains("status") || lower.contains("code")
                            || lower.contains("error") || lower.contains("unauthorized")
                            || lower.contains("forbidden") || lower.contains("too many")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean isQuotaOrAuthError(Throwable t) {
        if (t == null) return false;
        if (hasHttpStatus(t, 401, 402, 403, 429)) return true;
        for (Throwable c = t; c != null; c = c.getCause()) {
            String msg = c.getMessage();
            if (msg == null || msg.isEmpty()) continue;
            String m = msg.toLowerCase(Locale.US);
            if (m.contains("quota exceeded") || m.contains("quota_exceeded")
                    || m.contains("rate limit exceeded") || m.contains("rate_limit")
                    || m.contains("too many requests")
                    || m.contains("insufficient_quota") || m.contains("insufficient quota")
                    || m.contains("insufficient balance") || m.contains("out of credit")
                    || m.contains("credit exhausted") || m.contains("quota exhausted")
                    || m.contains("invalid_api_key") || m.contains("invalid api key")
                    || m.contains("unauthorized") || m.contains("authentication failed")
                    || m.contains("permission denied")) {
                return true;
            }
            if (m.contains("quota") && (m.contains("exceed") || m.contains("exhaust")
                    || m.contains("insufficient") || m.contains("limit"))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isLocalLoopbackUrl(String url) {
        if ((url == null || url.isEmpty())) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.contains("://127.0.0.1") || lower.contains("://localhost") || lower.contains("://[::1]");
    }

    public static long parseRetryAfterMs(HttpURLConnection conn, int code) {
        if (code != 429 || conn == null) return 0L;
        try {
            String ra = conn.getHeaderField("Retry-After");
            if (!(ra == null || ra.isEmpty())) {
                return Math.min(5000L, Long.parseLong(ra.trim()) * 1000L);
            }
        } catch (NumberFormatException ignored) {
        }
        return 0L;
    }

    public static void sleepQuietly(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", ie);
        }
    }

    public static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    public static byte[] readAllBytesLimited(InputStream is, int maxBytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[Math.min(4096, Math.max(256, maxBytes))];
        int total = 0;
        int n;
        while (total < maxBytes && (n = is.read(buf, 0, Math.min(buf.length, maxBytes - total))) != -1) {
            bos.write(buf, 0, n);
            total += n;
        }
        return bos.toByteArray();
    }

    public static String readError(HttpURLConnection conn) {
        try (InputStream err = conn.getErrorStream()) {
            if (err == null) {
                String msg = conn.getResponseMessage();
                return msg != null ? msg : "";
            }
            return new String(readAllBytesLimited(err, 8192), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public static byte[] hmacSha256(byte[] key, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] data) throws Exception {
        return bytesToHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    public static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    public static String escapeXml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
