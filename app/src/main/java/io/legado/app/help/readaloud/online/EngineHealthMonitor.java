package io.legado.app.help.readaloud.online;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 引擎健康度监控与轻量熔断器：
 * 连续失败 2 次自动进入 20 秒熔断冷却（半开探测），避免单次波动或切章取消导致整引擎长时失效。
 */
public final class EngineHealthMonitor {

    private static final int FAIL_THRESHOLD = 3;
    private static final int RATE_LIMIT_THRESHOLD = 2;
    private static final long COOLDOWN_MS = 15_000L;
    private static final long RATE_LIMIT_COOLDOWN_MS = 60_000L;
    private static final long SOFT_COOLDOWN_MS = 20_000L;

    public static boolean isTimeoutError(String errorMsg) {
        if (errorMsg == null) return false;
        String m = errorMsg.toLowerCase(java.util.Locale.US);
        return m.contains("timeout") || m.contains("timed out") || m.contains("超时");
    }

    public static boolean isRateLimitOrServerError(String errorMsg) {
        if (errorMsg == null) return false;
        String m = errorMsg.toLowerCase(java.util.Locale.US);
        return m.contains("429") || m.contains("rate limit") || m.contains("too many")
                || m.contains("quota") || m.contains("500") || m.contains("502")
                || m.contains("503") || m.contains("504") || m.contains("http 5");
    }

    public static final class Status {
        public long lastLatencyMs = -1L;
        public long ewmaLatencyMs = -1L;
        public long lastSuccessAtMs = 0L;
        public long lastFailAtMs = 0L;
        public long circuitOpenUntilMs = 0L;
        public long softCooldownUntilMs = 0L;
        public int consecutiveFails = 0;
        public boolean halfOpenProbeInFlight = false;
        Object halfOpenProbeOwner;
        public int successCount = 0;
        public int failCount = 0;
        public String lastError = "";
    }

    private static final ConcurrentHashMap<String, Status> STATS = new ConcurrentHashMap<>();

    private EngineHealthMonitor() {}

    private static String normKey(String key) {
        return (key == null || key.isEmpty()) ? "default" : key.trim();
    }

    /** Cancel / interrupt / epoch-preempt errors must not trip the circuit breaker. */
    public static boolean isBenignFailure(String errorMsg) {
        if (errorMsg == null) return false;
        String m = errorMsg.toLowerCase(java.util.Locale.US);
        return m.contains("cancel") || m.contains("interrupted") || m.contains("中断")
                || m.contains("已取消") || m.contains("preempt") || m.contains("epoch");
    }

    private static Status getOrCreate(String key) {
        String k = normKey(key);
        Status s = STATS.get(k);
        if (s == null) {
            Status created = new Status();
            Status existing = STATS.putIfAbsent(k, created);
            s = existing != null ? existing : created;
        }
        return s;
    }

    /**
     * Passive status check only. It never claims the half-open probe slot.
     * Use tryAcquireRequest() immediately before starting real synthesis.
     */
    public static boolean isCircuitOpen(String key) {
        Status s = STATS.get(normKey(key));
        if (s == null) return false;
        synchronized (s) {
            return s.circuitOpenUntilMs > System.currentTimeMillis()
                    || s.halfOpenProbeInFlight;
        }
    }

    /**
     * Acquires permission to start a request. After cooldown, exactly one
     * caller is allowed through as the half-open probe; concurrent callers
     * are rejected until that probe succeeds or fails.
     */
    public static boolean tryAcquireRequest(String key) {
        return tryAcquireRequest(key, null);
    }

    /** Request-owner overload prevents a stale request from releasing another request's probe. */
    public static boolean tryAcquireRequest(String key, Object requestOwner) {
        Status s = STATS.get(normKey(key));
        if (s == null) return true;
        synchronized (s) {
            long now = System.currentTimeMillis();
            if (s.circuitOpenUntilMs > now) return false;
            if (s.circuitOpenUntilMs > 0L) {
                if (s.halfOpenProbeInFlight) return false;
                s.consecutiveFails = Math.max(s.consecutiveFails, FAIL_THRESHOLD - 1);
                s.halfOpenProbeInFlight = true;
                s.halfOpenProbeOwner = requestOwner;
                return true;
            }
            return !s.halfOpenProbeInFlight;
        }
    }

    public static long getRemainingCooldownSeconds(String key) {
        Status s = STATS.get(normKey(key));
        if (s == null) return 0L;
        synchronized (s) {
            long diff = s.circuitOpenUntilMs - System.currentTimeMillis();
            return diff > 0 ? ((diff + 999L) / 1000L) : 0L;
        }
    }

    /** Releases a claimed half-open probe when a request is cancelled before a result. */
    public static void releaseProbe(String key) {
        releaseProbe(key, null);
    }

    public static void releaseProbe(String key, Object requestOwner) {
        Status s = STATS.get(normKey(key));
        if (s == null) return;
        synchronized (s) {
            if (s.halfOpenProbeInFlight && s.halfOpenProbeOwner == requestOwner) {
                s.halfOpenProbeInFlight = false;
                s.halfOpenProbeOwner = null;
            }
        }
    }

    public static void recordSuccess(String key, long latencyMs) {
        recordSuccess(key, latencyMs, null);
    }

    public static void recordSuccess(String key, long latencyMs, Object requestOwner) {
        recordSuccess(key, latencyMs, requestOwner, false);
    }

    public static void recordSuccess(String key, long latencyMs, Object requestOwner, boolean isPreview) {
        Status s = getOrCreate(key);
        synchronized (s) {
            if (isPreview) {
                if (s.halfOpenProbeInFlight && s.halfOpenProbeOwner == requestOwner) {
                    s.halfOpenProbeInFlight = false;
                    s.halfOpenProbeOwner = null;
                }
                return;
            }
            if (s.halfOpenProbeInFlight && s.halfOpenProbeOwner != requestOwner) return;
            long lat = Math.max(1L, latencyMs);
            s.lastLatencyMs = lat;
            s.ewmaLatencyMs = (s.ewmaLatencyMs <= 0L)
                    ? lat
                    : Math.round(s.ewmaLatencyMs * 0.7 + lat * 0.3);
            s.lastSuccessAtMs = System.currentTimeMillis();
            s.consecutiveFails = 0;
            s.circuitOpenUntilMs = 0L;
            s.softCooldownUntilMs = 0L;
            s.halfOpenProbeInFlight = false;
            s.halfOpenProbeOwner = null;
            s.successCount++;
            s.lastError = "";
        }
    }

    public static void recordFailure(String key, String errorMsg) {
        recordFailure(key, errorMsg, null, false);
    }

    public static void recordFailure(String key, String errorMsg, Object requestOwner) {
        recordFailure(key, errorMsg, requestOwner, false);
    }

    public static void recordFailure(String key, String errorMsg, Object requestOwner, boolean isPreview) {
        Status s = getOrCreate(key);
        synchronized (s) {
            if (isPreview) {
                if (s.halfOpenProbeInFlight && s.halfOpenProbeOwner == requestOwner) {
                    s.halfOpenProbeInFlight = false;
                    s.halfOpenProbeOwner = null;
                }
                return;
            }
            if (s.halfOpenProbeInFlight && s.halfOpenProbeOwner != requestOwner) return;
            if (isBenignFailure(errorMsg)) {
                s.halfOpenProbeInFlight = false;
                s.halfOpenProbeOwner = null;
                return;
            }
            long now = System.currentTimeMillis();
            s.lastFailAtMs = now;
            s.failCount++;
            s.consecutiveFails++;
            s.lastError = errorMsg != null ? errorMsg : "error";
            s.halfOpenProbeInFlight = false;
            s.halfOpenProbeOwner = null;
            boolean severe = isRateLimitOrServerError(errorMsg);
            int threshold = severe ? RATE_LIMIT_THRESHOLD : FAIL_THRESHOLD;
            long cooldown = severe ? RATE_LIMIT_COOLDOWN_MS : COOLDOWN_MS;
            if (isTimeoutError(errorMsg)) {
                s.softCooldownUntilMs = now + SOFT_COOLDOWN_MS;
            }
            if (s.consecutiveFails >= threshold) {
                s.circuitOpenUntilMs = now + cooldown;
            }
        }
    }

    /** 单次超时后的短时软冷却（20s），避免紧接着的下一句重复撞向刚超时的引擎。 */
    public static boolean isInSoftCooldown(String key) {
        Status s = STATS.get(normKey(key));
        if (s == null) return false;
        synchronized (s) {
            return s.softCooldownUntilMs > System.currentTimeMillis();
        }
    }

    /**
     * 基于该引擎近期 EWMA 耗时的建议软超时阈值（至少 3 次成功样本才收紧，避免冷启动误杀）。
     */
    public static long getRecommendedSoftTimeoutMs(String key, long configuredTimeoutMs) {
        long fallback = Math.max(6_000L, configuredTimeoutMs);
        Status s = STATS.get(normKey(key));
        if (s == null) return fallback;
        synchronized (s) {
            if (s.successCount < 3 || s.ewmaLatencyMs <= 0L) return fallback;
            long adaptive = Math.max(10_000L, s.ewmaLatencyMs * 3L);
            return Math.min(fallback, adaptive);
        }
    }

    public static long getRemainingSoftCooldownSeconds(String key) {
        Status s = STATS.get(normKey(key));
        if (s == null) return 0L;
        synchronized (s) {
            long diff = s.softCooldownUntilMs - System.currentTimeMillis();
            return diff > 0 ? ((diff + 999L) / 1000L) : 0L;
        }
    }

    public static void resetAll() {
        STATS.clear();
    }

    public static Status getStatus(String key) {
        return STATS.get(normKey(key));
    }

    public static String formatBadge(String key) {
        Status s = STATS.get(normKey(key));
        if (s == null || (s.successCount == 0 && s.failCount == 0)) {
            return "未测试";
        }
        long cool = getRemainingCooldownSeconds(key);
        if (cool > 0) {
            return "熔断冷却 (" + cool + "s)";
        }
        if (s.consecutiveFails > 0) {
            return "异常重试 (" + s.consecutiveFails + ")";
        }
        if (s.lastLatencyMs > 0) {
            return "正常 · " + s.lastLatencyMs + "ms";
        }
        return "正常";
    }

    /**
     * 当任意引擎处于熔断冷却或软冷却时，返回面向用户的可读降级提示；健康时返回空串。
     */
    public static String buildActiveFallbackBanner() {
        String bestKey = null;
        long bestRemain = 0L;
        for (Map.Entry<String, Status> e : STATS.entrySet()) {
            String k = e.getKey();
            long cool = getRemainingCooldownSeconds(k);
            if (cool <= 0L) cool = getRemainingSoftCooldownSeconds(k);
            if (cool > bestRemain) {
                bestRemain = cool;
                bestKey = k;
            }
        }
        if (bestKey == null || bestRemain <= 0L) return "";
        return "引擎冷却中，朗读时将自动用离线兜底 · " + bestKey + "（约 " + bestRemain + " 秒后自动探测恢复）";
    }

    public static String buildSummaryReport() {
        if (STATS.isEmpty()) {
            return "暂无引擎运行记录（开始朗读或试听后自动统计耗时与健康状态）。";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Status> e : STATS.entrySet()) {
            Status s = e.getValue();
            sb.append("• ").append(e.getKey()).append("：")
                    .append(formatBadge(e.getKey()))
                    .append("（成功 ").append(s.successCount)
                    .append(" / 失败 ").append(s.failCount);
            if (s.ewmaLatencyMs > 0L) {
                sb.append(" · 均值 ").append(s.ewmaLatencyMs).append("ms");
            }
            sb.append("）");
            if (!(s.lastError == null || s.lastError.isEmpty()) && s.consecutiveFails > 0) {
                sb.append("\n  最近错误：").append(s.lastError);
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }
}
