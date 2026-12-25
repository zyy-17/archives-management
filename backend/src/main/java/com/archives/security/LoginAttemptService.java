package com.archives.security;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版登录防爆破锁定服务（免 Redis）。
 * 规则：同一（用户名 + 来源 IP）连续失败 5 次，锁定 10 分钟。
 */
@Service
public class LoginAttemptService {
    public static final int MAX_FAILURES = 5;
    public static final long LOCK_SECONDS = 600;

    private record Entry(int count, long lockedUntilEpochSec, long lastSeenEpochSec) {}

    private final Map<String, Entry> buckets = new ConcurrentHashMap<>();

    public long remainingLockSeconds(String username, String ip) {
        String key = buildKey(username, ip);
        Entry e = buckets.get(key);
        if (e == null) return 0;
        long now = Instant.now().getEpochSecond();
        if (e.lockedUntilEpochSec() > now) {
            return e.lockedUntilEpochSec() - now;
        }
        if (e.lockedUntilEpochSec() > 0 && e.lockedUntilEpochSec() <= now) {
            buckets.remove(key);
        }
        return 0;
    }

    /** 记录一次失败，若触发锁定则返回锁定剩余秒数，否则返回 0 */
    public long recordFailure(String username, String ip) {
        cleanupIfLarge();
        String key = buildKey(username, ip);
        long now = Instant.now().getEpochSecond();
        Entry updated = buckets.compute(key, (k, old) -> {
            if (old == null || (now - old.lastSeenEpochSec() > LOCK_SECONDS && old.lockedUntilEpochSec() <= now)) {
                return new Entry(1, 0, now);
            }
            int next = old.count() + 1;
            long lockUntil = next >= MAX_FAILURES ? now + LOCK_SECONDS : 0;
            return new Entry(next, lockUntil, now);
        });
        return updated.lockedUntilEpochSec() > now ? updated.lockedUntilEpochSec() - now : 0;
    }

    public int getRemainingAttempts(String username, String ip) {
        Entry e = buckets.get(buildKey(username, ip));
        if (e == null) return MAX_FAILURES;
        return Math.max(0, MAX_FAILURES - e.count());
    }

    public void recordSuccess(String username, String ip) {
        buckets.remove(buildKey(username, ip));
    }

    private void cleanupIfLarge() {
        if (buckets.size() < 2048) return;
        long now = Instant.now().getEpochSecond();
        buckets.entrySet().removeIf(en -> {
            Entry v = en.getValue();
            return v.lockedUntilEpochSec() <= now && now - v.lastSeenEpochSec() > LOCK_SECONDS;
        });
    }

    private static String buildKey(String username, String ip) {
        String u = username == null ? "" : username.trim().toLowerCase();
        String p = ip == null ? "unknown" : ip.trim();
        return u + "|" + p;
    }
}
