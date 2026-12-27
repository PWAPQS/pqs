package clinic.security;

import java.util.ArrayList;
import java.util.List;

/** 服务端保存的会话。accountId 为 null 时表示仅用于登录表单 CSRF 的匿名会话。 */
public final class Session {
    public static final class Flash {
        public final String type;
        public final String message;

        public Flash(String type, String message) {
            this.type = type;
            this.message = message;
        }
    }

    private final String id;
    private final Integer accountId;
    private final String csrfToken;
    private final long expiresAtMillis;
    private final List<Flash> flashes = new ArrayList<>();

    Session(String id, Integer accountId, String csrfToken, long expiresAtMillis) {
        this.id = id;
        this.accountId = accountId;
        this.csrfToken = csrfToken;
        this.expiresAtMillis = expiresAtMillis;
    }

    public String id() {
        return id;
    }

    public Integer accountId() {
        return accountId;
    }

    public boolean isAuthenticated() {
        return accountId != null;
    }

    public String csrfToken() {
        return csrfToken;
    }

    public long expiresAtMillis() {
        return expiresAtMillis;
    }

    public boolean isExpired(long nowMillis) {
        return nowMillis >= expiresAtMillis;
    }

    public synchronized void addFlash(String type, String message) {
        flashes.add(new Flash(type, message));
    }

    public synchronized List<Flash> drainFlashes() {
        List<Flash> copy = new ArrayList<>(flashes);
        flashes.clear();
        return copy;
    }
}
