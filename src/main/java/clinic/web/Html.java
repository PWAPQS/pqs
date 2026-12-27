package clinic.web;

import clinic.model.AuthUser;
import clinic.security.Session;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 所有动态文本统一经过 HTML 转义，页面布局与通用组件。 */
final class Html {
    private Html() {
    }

    static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            switch (ch) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(ch); break;
            }
        }
        return sb.toString();
    }

    static String value(Map<String, String> values, String key) {
        if (values == null) {
            return "";
        }
        return escape(values.get(key));
    }

    static String selected(String current, String option) {
        return option.equals(current) ? " selected" : "";
    }

    static String option(String value, String label, String current) {
        return "<option value=\"" + escape(value) + "\"" + selected(current, value) + ">"
                + escape(label) + "</option>";
    }

    static String csrfField(RequestContext ctx) {
        return "<input type=\"hidden\" name=\"_csrf\" value=\"" + escape(ctx.csrf()) + "\">";
    }

    static String flashes(List<Session.Flash> flashes) {
        if (flashes == null || flashes.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Session.Flash flash : flashes) {
            String css = "success".equals(flash.type) ? "alert-success"
                    : ("error".equals(flash.type) ? "alert-error" : "alert-info");
            String role = "error".equals(flash.type) ? "alert" : "status";
            sb.append("<div class=\"alert ").append(css).append("\" role=\"").append(role).append("\">")
                    .append(escape(flash.message)).append("</div>");
        }
        return sb.toString();
    }

    static String errorSummary(Map<String, String> errors) {
        if (errors == null || errors.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("<div class=\"alert alert-error\" role=\"alert\"><strong>请修正以下问题：</strong><ul>");
        for (String message : errors.values()) {
            sb.append("<li>").append(escape(message)).append("</li>");
        }
        sb.append("</ul></div>");
        return sb.toString();
    }

    static String fieldError(Map<String, String> errors, String key) {
        if (errors == null) {
            return "";
        }
        String message = errors.get(key);
        if (message == null || message.isEmpty()) {
            return "";
        }
        return "<p class=\"field-error\">" + escape(message) + "</p>";
    }

    static String activeClass(String activeModule, String module) {
        return module.equals(activeModule) ? " class=\"active\" aria-current=\"page\"" : "";
    }

    static String statusBadge(boolean active) {
        return active ? "<span class=\"badge badge-ok\">正常</span>"
                : "<span class=\"badge badge-off\">已停用</span>";
    }

    static String doctorStatusBadge(boolean active) {
        return active ? "<span class=\"badge badge-ok\">启用</span>"
                : "<span class=\"badge badge-off\">停用</span>";
    }

    static String today() {
        return LocalDate.now().toString();
    }

    static String page(RequestContext ctx, String title, String activeModule, String content) {
        AuthUser user = ctx.user;
        List<Session.Flash> flashes = ctx.session == null
                ? java.util.Collections.emptyList() : ctx.session.drainFlashes();
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<!doctype html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>").append(escape(title)).append(" - 安心个人诊所管理系统</title>\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/app.css\">\n</head>\n<body>\n")
                .append("<a class=\"skip-link\" href=\"#main\">跳到主要内容</a>\n")
                .append("<header class=\"topbar\"><div class=\"topbar-inner\">")
                .append("<a class=\"brand\" href=\"").append(escape(user.homePath())).append("\">")
                .append("<span class=\"brand-mark\" aria-hidden=\"true\">安</span>")
                .append("<span class=\"brand-text\">安心个人诊所<small>管理系统</small></span></a>")
                .append("<nav class=\"main-nav\" aria-label=\"主导航\">");
        if (user.isAdmin()) {
            sb.append("<a href=\"/admin/doctors\"").append(activeClass(activeModule, "/admin/doctors"))
                    .append(">医生管理</a>");
            sb.append("<a href=\"/admin/medicines\"").append(activeClass(activeModule, "/admin/medicines"))
                    .append(">药品管理</a>");
        } else {
            sb.append("<a href=\"/doctor/patients\"").append(activeClass(activeModule, "/doctor/patients"))
                    .append(">客户管理</a>");
            sb.append("<a href=\"/doctor/records\"").append(activeClass(activeModule, "/doctor/records"))
                    .append(">病历管理</a>");
        }
        sb.append("<span class=\"user-chip\">")
                .append(user.isAdmin() ? "管理员" : "医生")
                .append(" · ").append(escape(user.displayName)).append("</span>")
                .append("<form method=\"post\" action=\"/logout\" class=\"inline-form\">")
                .append(csrfField(ctx))
                .append("<button type=\"submit\" class=\"link-button\">退出登录</button></form>")
                .append("</nav></div></header>\n")
                .append("<main class=\"container\" id=\"main\">\n")
                .append(flashes(flashes))
                .append(content)
                .append("\n</main>\n<footer class=\"footer\">课程演示系统 · 页面数据均为虚构 · 服务默认仅监听 127.0.0.1</footer>\n")
                .append("<script src=\"/assets/app.js\" defer></script>\n</body>\n</html>\n");
        return sb.toString();
    }

    static String errorPage(String title, String message, String href, String linkLabel) {
        return "<!doctype html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>" + escape(title) + " - 安心个人诊所管理系统</title>\n"
                + "<link rel=\"stylesheet\" href=\"/assets/app.css\">\n</head>\n"
                + "<body class=\"plain-body\">\n<main class=\"message-shell\">\n"
                + "<section class=\"message-card\">\n"
                + "<div class=\"brand-mark large\" aria-hidden=\"true\">安</div>\n"
                + "<h1>" + escape(title) + "</h1>\n"
                + "<p class=\"message-text\">" + escape(message) + "</p>\n"
                + "<p><a class=\"btn btn-primary\" href=\"" + escape(href) + "\">"
                + escape(linkLabel) + "</a></p>\n"
                + "</section>\n</main>\n</body>\n</html>\n";
    }
}
