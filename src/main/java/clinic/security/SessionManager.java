package clinic.security;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 内存会话存储：随机会话 ID、独立 CSRF 令牌、到期时间。重启后会话清空。 */
public final class SessionManager {
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
    private final long ttlMillis;
    private final int ttlSeconds;

    public SessionManager(int ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
        this.ttlMillis = ttlSeconds * 1000L;
    }

    public int ttlSeconds() {
        return ttlSeconds;
    }

    public Session createAnonymous() {
        cleanup();
        return store(null);
    }

    public Session createAuthenticated(int accountId) {
        cleanup();
        return store(accountId);
    }

    private Session store(Integer accountId) {
        String id = randomToken(32);
        String csrf = randomToken(32);
        Session session = new Session(id, accountId, csrf, System.currentTimeMillis() + ttlMillis);
        sessions.put(id, session);
        return session;
    }

    public Optional<Session> getValid(String id) {
        if (id == null || id.isEmpty()) {
            return Optional.empty();
        }
        Session session = sessions.get(id);
        if (session == null) {
            return Optional.empty();
        }
        if (session.isExpired(System.currentTimeMillis())) {
            sessions.remove(id, session);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    public void invalidate(String id) {
        if (id != null) {
            sessions.remove(id);
        }
    }

    public void invalidateAccount(int accountId) {
        Iterator<Map.Entry<String, Session>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Session> entry = it.next();
            Integer owner = entry.getValue().accountId();
            if (owner != null && owner == accountId) {
                it.remove();
            }
        }
    }

    private void cleanup() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Session>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().isExpired(now)) {
                it.remove();
            }
        }
    }

    private String randomToken(int bytes) {
        byte[] data = new byte[bytes];
        random.nextBytes(data);
        return encoder.encodeToString(data);
    }
}
