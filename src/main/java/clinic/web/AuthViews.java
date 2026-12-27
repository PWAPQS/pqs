package clinic.web;

import clinic.security.Session;

import java.util.List;

final class AuthViews {
    private AuthViews() {
    }

    static String loginPage(RequestContext ctx, String username, String errorMessage) {
        List<Session.Flash> flashes = ctx.session == null
                ? java.util.Collections.emptyList() : ctx.session.drainFlashes();
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<!doctype html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>登录 - 安心个人诊所管理系统</title>\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/app.css\">\n</head>\n")
                .append("<body class=\"auth-body\">\n<main class=\"auth-shell\">\n")
                .append("<section class=\"auth-card\">\n")
                .append("<div class=\"auth-brand\"><span class=\"brand-mark large\" aria-hidden=\"true\">安</span>")
                .append("<div><h1>个人诊所管理系统</h1><p class=\"muted\">医生与管理员登录入口</p></div></div>\n")
                .append(Html.flashes(flashes));
        if (errorMessage != null && !errorMessage.isEmpty()) {
            sb.append("<div class=\"alert alert-error\" role=\"alert\">").append(Html.escape(errorMessage))
                    .append("</div>");
        }
        sb.append("<form method=\"post\" action=\"/login\" class=\"stack\" autocomplete=\"on\">\n")
                .append(Html.csrfField(ctx))
                .append("<div class=\"field\"><label for=\"username\">账号 <span class=\"req\">*</span></label>")
                .append("<input id=\"username\" name=\"username\" type=\"text\" value=\"")
                .append(Html.escape(username)).append("\" required maxlength=\"30\" autocomplete=\"username\"")
                .append(" autofocus placeholder=\"请输入登录账号\"></div>\n")
                .append("<div class=\"field\"><label for=\"password\">密码 <span class=\"req\">*</span></label>")
                .append("<input id=\"password\" name=\"password\" type=\"password\" required maxlength=\"64\"")
                .append(" autocomplete=\"current-password\" placeholder=\"请输入密码\"></div>\n")
                .append("<button type=\"submit\" class=\"btn btn-primary btn-block\">登录</button>\n</form>\n")
                .append("<div class=\"demo-note\"><strong>演示账号</strong><br>")
                .append("管理员：<code>admin</code> / <code>Admin@12345</code><br>")
                .append("医生：<code>doctor1</code> ~ <code>doctor10</code> / <code>Doctor@12345</code>")
                .append("</div>\n")
                .append("</section>\n<footer class=\"footer\">课程演示系统 · 所有数据均为虚构</footer>\n")
                .append("</main>\n</body>\n</html>\n");
        return sb.toString();
    }
}
