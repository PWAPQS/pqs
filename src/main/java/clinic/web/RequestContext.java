package clinic.web;

import clinic.model.AuthUser;
import clinic.security.Session;

import java.util.Map;

final class RequestContext {
    final Session session;
    final AuthUser user;
    final String path;
    final Map<String, String> query;

    RequestContext(Session session, AuthUser user, String path, Map<String, String> query) {
        this.session = session;
        this.user = user;
        this.path = path;
        this.query = query;
    }

    String csrf() {
        return session == null ? "" : session.csrfToken();
    }
}
