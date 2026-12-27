package clinic.web;

import clinic.config.AppConfig;
import clinic.model.Doctor;
import clinic.model.MedicalRecord;
import clinic.model.Medicine;
import clinic.model.Patient;
import clinic.service.AuthException;
import clinic.service.AuthService;
import clinic.service.BusinessException;
import clinic.service.DoctorService;
import clinic.service.MedicalRecordService;
import clinic.service.MedicineService;
import clinic.service.NotFoundException;
import clinic.service.PatientService;
import clinic.service.ValidationException;
import clinic.service.Validators;
import clinic.security.Session;
import clinic.security.SessionManager;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JDK 内置 HttpServer 路由入口。集中处理会话、角色前缀校验、CSRF、PRG 提示与 HTML 输出。
 */
public final class WebServer {
    private static final String SESSION_COOKIE = "CLINIC_SESSION";
    private static final String CSP = "default-src 'self'; style-src 'self'; script-src 'self'; "
            + "img-src 'self' data:; form-action 'self'; frame-ancestors 'none'; base-uri 'none'";

    private final int port;
    private final AuthService authService;
    private final DoctorService doctorService;
    private final MedicineService medicineService;
    private final PatientService patientService;
    private final MedicalRecordService recordService;
    private final SessionManager sessions;

    private HttpServer server;
    private ExecutorService executor;

    public WebServer(int port, AuthService authService, DoctorService doctorService,
                     MedicineService medicineService, PatientService patientService,
                     MedicalRecordService recordService, SessionManager sessions) {
        this.port = port;
        this.authService = authService;
        this.doctorService = doctorService;
        this.medicineService = medicineService;
        this.patientService = patientService;
        this.recordService = recordService;
        this.sessions = sessions;
    }

    public void start() throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress(AppConfig.DEFAULT_HOST, port), 0);
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "clinic-http-" + counter.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        };
        ExecutorService pool = Executors.newFixedThreadPool(8, factory);
        httpServer.createContext("/", this::handle);
        httpServer.setExecutor(pool);
        this.server = httpServer;
        this.executor = pool;
        httpServer.start();
    }

    public void stop() {
        HttpServer current = server;
        if (current != null) {
            current.stop(0);
        }
        ExecutorService pool = executor;
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    private void handle(HttpExchange exchange) {
        try {
            applySecurityHeaders(exchange);
            dispatch(exchange);
        } catch (HttpException ex) {
            sendErrorSafe(exchange, ex.status, titleForStatus(ex.status), ex.getMessage(), "/", "返回首页");
        } catch (Exception ex) {
            System.err.println("[请求异常] " + exchange.getRequestMethod() + " "
                    + exchange.getRequestURI().getRawPath() + " -> " + ex);
            ex.printStackTrace(System.err);
            sendErrorSafe(exchange, 500, "服务器内部错误", "处理请求时发生异常，请稍后重试。", "/", "返回首页");
        } finally {
            exchange.close();
        }
    }

    private void applySecurityHeaders(HttpExchange exchange) {
        Headers headers = exchange.getResponseHeaders();
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("X-Frame-Options", "DENY");
        headers.set("Referrer-Policy", "same-origin");
        headers.set("Content-Security-Policy", CSP);
        headers.set("Cache-Control", "no-store");
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }
        String method = exchange.getRequestMethod();

        if ("/health".equals(path)) {
            if ("GET".equals(method)) {
                sendText(exchange, 200, "text/plain; charset=utf-8", "ok");
            } else {
                sendError(exchange, 405, "请求方法不支持", "健康检查仅支持 GET。", "/", "返回首页");
            }
            return;
        }
        if (path.startsWith("/assets/")) {
            handleAsset(exchange, path, method);
            return;
        }

        Map<String, String> query = FormParser.query(exchange);
        String cookie = FormParser.cookie(exchange, SESSION_COOKIE);
        Session session = sessions.getValid(cookie).orElse(null);
        boolean staleAuth = false;
        clinic.model.AuthUser user = null;
        if (session != null && session.isAuthenticated()) {
            Integer accountId = session.accountId();
            Optional<clinic.model.AuthUser> loaded = accountId == null
                    ? Optional.empty() : authService.loadActiveUser(accountId);
            if (loaded.isPresent()) {
                user = loaded.get();
            } else {
                sessions.invalidate(session.id());
                session = null;
                staleAuth = true;
            }
        }
        RequestContext ctx = new RequestContext(session, user, path, query);

        if ("/login".equals(path)) {
            handleLogin(exchange, ctx, method, staleAuth);
            return;
        }
        if ("/".equals(path)) {
            if (user == null) {
                redirectLogin(exchange, ctx, staleAuth
                        ? "账号已停用或登录状态已失效，请重新登录"
                        : "请先登录后再访问", staleAuth ? "error" : "info");
                return;
            }
            if (!"GET".equals(method)) {
                sendError(exchange, 405, "请求方法不支持", "首页仅支持 GET 访问。", user.homePath(), "返回首页");
                return;
            }
            sendRedirect(exchange, user.homePath());
            return;
        }
        if ("/logout".equals(path)) {
            handleLogout(exchange, ctx, method);
            return;
        }
        if (path.equals("/admin") || path.startsWith("/admin/")) {
            if (user == null) {
                redirectLogin(exchange, ctx, staleAuth
                        ? "账号已停用或登录状态已失效，请重新登录"
                        : "请先登录后再访问", staleAuth ? "error" : "info");
                return;
            }
            if (!user.isAdmin()) {
                sendError(exchange, 403, "无权访问", "当前账号为医生角色，无权访问管理员功能。",
                        user.homePath(), "返回医生工作台");
                return;
            }
            handleAdmin(exchange, ctx, method, path);
            return;
        }
        if (path.equals("/doctor") || path.startsWith("/doctor/")) {
            if (user == null) {
                redirectLogin(exchange, ctx, staleAuth
                        ? "账号已停用或登录状态已失效，请重新登录"
                        : "请先登录后再访问", staleAuth ? "error" : "info");
                return;
            }
            if (!user.isDoctor() || user.doctorId == null) {
                sendError(exchange, 403, "无权访问", "当前账号不是有效的医生身份，无权访问医生工作台。",
                        user.homePath(), "返回首页");
                return;
            }
            handleDoctor(exchange, ctx, method, path);
            return;
        }
        sendError(exchange, 404, "页面不存在", "您访问的页面不存在。",
                user == null ? "/login" : user.homePath(), user == null ? "返回登录" : "返回首页");
    }

    private void handleLogin(HttpExchange exchange, RequestContext ctx, String method, boolean staleAuth)
            throws IOException {
        clinic.model.AuthUser user = ctx.user;
        if (user != null) {
            sendRedirect(exchange, user.homePath());
            return;
        }
        if ("GET".equals(method)) {
            RequestContext pageCtx = ctx;
            if (pageCtx.session == null) {
                Session anonymous = sessions.createAnonymous();
                setSessionCookie(exchange, anonymous);
                pageCtx = new RequestContext(anonymous, null, ctx.path, ctx.query);
            }
            if (staleAuth) {
                pageCtx.session.addFlash("error", "账号已停用或登录状态已失效，请重新登录");
            }
            sendHtml(exchange, 200, AuthViews.loginPage(pageCtx, "", null));
            return;
        }
        if (!"POST".equals(method)) {
            sendError(exchange, 405, "请求方法不支持", "登录页仅支持 GET 或 POST。", "/login", "返回登录");
            return;
        }
        Map<String, String> form = FormParser.readForm(exchange);
        if (!csrfValid(ctx, form)) {
            sendError(exchange, 403, "安全校验失败",
                    "登录表单的安全令牌（CSRF）缺失或无效，请返回登录页刷新后重试。", "/login", "返回登录");
            return;
        }
        String username = Validators.raw(form, "username").trim();
        try {
            clinic.model.AuthUser authenticated = authService.login(username, Validators.raw(form, "password"));
            sessions.invalidate(ctx.session == null ? null : ctx.session.id());
            Session fresh = sessions.createAuthenticated(authenticated.accountId);
            fresh.addFlash("success", "登录成功，欢迎 " + authenticated.displayName + "（"
                    + (authenticated.isAdmin() ? "管理员" : "医生") + "）");
            setSessionCookie(exchange, fresh);
            sendRedirect(exchange, authenticated.homePath());
        } catch (AuthException ex) {
            RequestContext pageCtx = ctx;
            if (pageCtx.session == null) {
                Session anonymous = sessions.createAnonymous();
                setSessionCookie(exchange, anonymous);
                pageCtx = new RequestContext(anonymous, null, ctx.path, ctx.query);
            }
            sendHtml(exchange, 401, AuthViews.loginPage(pageCtx, username, ex.getMessage()));
        }
    }

    private void handleLogout(HttpExchange exchange, RequestContext ctx, String method) throws IOException {
        if (!"POST".equals(method)) {
            String href = ctx.user == null ? "/login" : ctx.user.homePath();
            sendError(exchange, 405, "请求方法不支持", "退出登录请使用页面上的“退出登录”按钮（POST）。",
                    href, ctx.user == null ? "返回登录" : "返回首页");
            return;
        }
        if (ctx.user == null || ctx.session == null) {
            redirectLogin(exchange, ctx, "请先登录", "info");
            return;
        }
        Map<String, String> form = FormParser.readForm(exchange);
        if (!csrfValid(ctx, form)) {
            sendCsrfError(exchange, ctx);
            return;
        }
        sessions.invalidate(ctx.session.id());
        Session anonymous = sessions.createAnonymous();
        anonymous.addFlash("success", "您已安全退出");
        setSessionCookie(exchange, anonymous);
        sendRedirect(exchange, "/login");
    }

    private void handleAdmin(HttpExchange exchange, RequestContext ctx, String method, String path)
            throws IOException {
        Map<String, String> form = new LinkedHashMap<>();
        if ("POST".equals(method)) {
            form = FormParser.readForm(exchange);
            if (!csrfValid(ctx, form)) {
                sendCsrfError(exchange, ctx);
                return;
            }
        } else if (!"GET".equals(method)) {
            sendError(exchange, 405, "请求方法不支持", "该功能仅支持 GET 或 POST。", ctx.user.homePath(), "返回首页");
            return;
        }

        String[] seg = path.split("/");
        if (seg.length == 3 && "admin".equals(seg[1]) && "doctors".equals(seg[2])) {
            if (!requireMethod(exchange, method, "GET", ctx)) {
                return;
            }
            String q = Validators.keyword(ctx.query);
            List<Doctor> list = doctorService.list(q);
            sendHtml(exchange, 200, AdminViews.doctorsPage(ctx, list, q));
            return;
        }
        if (seg.length == 4 && "admin".equals(seg[1]) && "doctors".equals(seg[2]) && "new".equals(seg[3])) {
            if ("GET".equals(method)) {
                sendHtml(exchange, 200, AdminViews.doctorFormPage(ctx, false, 0,
                        defaultDoctorValues(), new LinkedHashMap<>()));
            } else {
                try {
                    int id = doctorService.create(form);
                    Doctor created = doctorService.get(id);
                    flashAndRedirect(exchange, ctx, "/admin/doctors", "success",
                            "已新增医生“" + created.name + "”，登录账号：" + created.username);
                } catch (ValidationException ex) {
                    sendHtml(exchange, 422, AdminViews.doctorFormPage(ctx, false, 0,
                            safeDoctorValues(form), ex.errors()));
                }
            }
            return;
        }
        if (seg.length == 5 && "admin".equals(seg[1]) && "doctors".equals(seg[2])) {
            Integer id = parseId(seg[3]);
            if (id == null) {
                sendNotFound(exchange, ctx);
                return;
            }
            String action = seg[4];
            if ("edit".equals(action)) {
                if ("GET".equals(method)) {
                    try {
                        Doctor doctor = doctorService.get(id);
                        sendHtml(exchange, 200, AdminViews.doctorFormPage(ctx, true, id,
                                doctorToValues(doctor), new LinkedHashMap<>()));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                } else {
                    try {
                        doctorService.update(id, form);
                        flashAndRedirect(exchange, ctx, "/admin/doctors", "success", "医生信息已更新");
                    } catch (ValidationException ex) {
                        try {
                            doctorService.get(id);
                        } catch (NotFoundException notFound) {
                            sendNotFound(exchange, ctx);
                            return;
                        }
                        sendHtml(exchange, 422, AdminViews.doctorFormPage(ctx, true, id,
                                safeDoctorValues(form), ex.errors()));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                }
                return;
            }
            if ("toggle-active".equals(action)) {
                if (!requireMethod(exchange, method, "POST", ctx)) {
                    return;
                }
                try {
                    DoctorService.ToggleResult result = doctorService.toggleActive(id);
                    if (!result.active) {
                        sessions.invalidateAccount(result.accountId);
                        flashAndRedirect(exchange, ctx, "/admin/doctors", "success",
                                "已停用医生“" + result.doctorName + "”，该账号无法登录，已有会话已失效，业务记录保留");
                    } else {
                        flashAndRedirect(exchange, ctx, "/admin/doctors", "success",
                                "已启用医生“" + result.doctorName + "”");
                    }
                } catch (NotFoundException ex) {
                    sendNotFound(exchange, ctx);
                }
                return;
            }
            if ("delete".equals(action)) {
                if (!requireMethod(exchange, method, "POST", ctx)) {
                    return;
                }
                try {
                    Doctor removed = doctorService.delete(id);
                    sessions.invalidateAccount(removed.accountId);
                    flashAndRedirect(exchange, ctx, "/admin/doctors", "success",
                            "已删除医生“" + removed.name + "”");
                } catch (BusinessException ex) {
                    flashAndRedirect(exchange, ctx, "/admin/doctors", "error", ex.getMessage());
                } catch (NotFoundException ex) {
                    sendNotFound(exchange, ctx);
                }
                return;
            }
        }
        if (seg.length == 3 && "admin".equals(seg[1]) && "medicines".equals(seg[2])) {
            if (!requireMethod(exchange, method, "GET", ctx)) {
                return;
            }
            String q = Validators.keyword(ctx.query);
            List<Medicine> list = medicineService.list(q);
            sendHtml(exchange, 200, AdminViews.medicinesPage(ctx, list, q));
            return;
        }
        if (seg.length == 4 && "admin".equals(seg[1]) && "medicines".equals(seg[2]) && "new".equals(seg[3])) {
            if ("GET".equals(method)) {
                sendHtml(exchange, 200, AdminViews.medicineFormPage(ctx, false, 0,
                        defaultMedicineValues(), new LinkedHashMap<>()));
            } else {
                try {
                    int id = medicineService.create(form);
                    Medicine created = medicineService.get(id);
                    flashAndRedirect(exchange, ctx, "/admin/medicines", "success",
                            "已新增药品“" + created.name + "（" + created.specification + "）”");
                } catch (ValidationException ex) {
                    sendHtml(exchange, 422, AdminViews.medicineFormPage(ctx, false, 0,
                            new LinkedHashMap<>(form), ex.errors()));
                }
            }
            return;
        }
        if (seg.length == 5 && "admin".equals(seg[1]) && "medicines".equals(seg[2])) {
            Integer id = parseId(seg[3]);
            if (id == null) {
                sendNotFound(exchange, ctx);
                return;
            }
            if ("edit".equals(seg[4])) {
                if ("GET".equals(method)) {
                    try {
                        Medicine medicine = medicineService.get(id);
                        sendHtml(exchange, 200, AdminViews.medicineFormPage(ctx, true, id,
                                medicineToValues(medicine), new LinkedHashMap<>()));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                } else {
                    try {
                        medicineService.update(id, form);
                        flashAndRedirect(exchange, ctx, "/admin/medicines", "success", "药品信息已更新");
                    } catch (ValidationException ex) {
                        try {
                            medicineService.get(id);
                        } catch (NotFoundException notFound) {
                            sendNotFound(exchange, ctx);
                            return;
                        }
                        sendHtml(exchange, 422, AdminViews.medicineFormPage(ctx, true, id,
                                new LinkedHashMap<>(form), ex.errors()));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                }
                return;
            }
            if ("delete".equals(seg[4])) {
                if (!requireMethod(exchange, method, "POST", ctx)) {
                    return;
                }
                try {
                    medicineService.delete(id);
                    flashAndRedirect(exchange, ctx, "/admin/medicines", "success", "药品已删除");
                } catch (NotFoundException ex) {
                    sendNotFound(exchange, ctx);
                }
                return;
            }
        }
        sendNotFound(exchange, ctx);
    }

    private void handleDoctor(HttpExchange exchange, RequestContext ctx, String method, String path)
            throws IOException {
        int doctorId = ctx.user.doctorId;
        Map<String, String> form = new LinkedHashMap<>();
        if ("POST".equals(method)) {
            form = FormParser.readForm(exchange);
            if (!csrfValid(ctx, form)) {
                sendCsrfError(exchange, ctx);
                return;
            }
        } else if (!"GET".equals(method)) {
            sendError(exchange, 405, "请求方法不支持", "该功能仅支持 GET 或 POST。", ctx.user.homePath(), "返回首页");
            return;
        }

        String[] seg = path.split("/");
        if (seg.length == 3 && "doctor".equals(seg[1]) && "patients".equals(seg[2])) {
            if (!requireMethod(exchange, method, "GET", ctx)) {
                return;
            }
            String q = Validators.keyword(ctx.query);
            List<Patient> list = patientService.listByDoctor(doctorId, q);
            sendHtml(exchange, 200, DoctorViews.patientsPage(ctx, list, q));
            return;
        }
        if (seg.length == 4 && "doctor".equals(seg[1]) && "patients".equals(seg[2]) && "new".equals(seg[3])) {
            if ("GET".equals(method)) {
                sendHtml(exchange, 200, DoctorViews.patientFormPage(ctx, false, 0,
                        defaultPatientValues(), new LinkedHashMap<>()));
            } else {
                try {
                    int id = patientService.create(doctorId, form);
                    Patient created = patientService.getOwned(doctorId, id);
                    flashAndRedirect(exchange, ctx, "/doctor/patients", "success",
                            "已新增客户“" + created.name + "”");
                } catch (ValidationException ex) {
                    sendHtml(exchange, 422, DoctorViews.patientFormPage(ctx, false, 0,
                            new LinkedHashMap<>(form), ex.errors()));
                }
            }
            return;
        }
        if (seg.length == 5 && "doctor".equals(seg[1]) && "patients".equals(seg[2])) {
            Integer id = parseId(seg[3]);
            if (id == null) {
                sendNotFound(exchange, ctx);
                return;
            }
            if ("edit".equals(seg[4])) {
                if ("GET".equals(method)) {
                    try {
                        Patient patient = patientService.getOwned(doctorId, id);
                        sendHtml(exchange, 200, DoctorViews.patientFormPage(ctx, true, id,
                                patientToValues(patient), new LinkedHashMap<>()));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                } else {
                    try {
                        patientService.update(doctorId, id, form);
                        flashAndRedirect(exchange, ctx, "/doctor/patients", "success", "客户信息已更新");
                    } catch (ValidationException ex) {
                        try {
                            patientService.getOwned(doctorId, id);
                        } catch (NotFoundException notFound) {
                            sendNotFound(exchange, ctx);
                            return;
                        }
                        sendHtml(exchange, 422, DoctorViews.patientFormPage(ctx, true, id,
                                new LinkedHashMap<>(form), ex.errors()));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                }
                return;
            }
            if ("delete".equals(seg[4])) {
                if (!requireMethod(exchange, method, "POST", ctx)) {
                    return;
                }
                try {
                    Patient removed = patientService.delete(doctorId, id);
                    flashAndRedirect(exchange, ctx, "/doctor/patients", "success",
                            "已删除客户“" + removed.name + "”");
                } catch (BusinessException ex) {
                    flashAndRedirect(exchange, ctx, "/doctor/patients", "error", ex.getMessage());
                } catch (NotFoundException ex) {
                    sendNotFound(exchange, ctx);
                }
                return;
            }
        }
        if (seg.length == 3 && "doctor".equals(seg[1]) && "records".equals(seg[2])) {
            if (!requireMethod(exchange, method, "GET", ctx)) {
                return;
            }
            String q = Validators.keyword(ctx.query);
            List<MedicalRecord> list = recordService.listByDoctor(doctorId, q);
            sendHtml(exchange, 200, DoctorViews.recordsPage(ctx, list, q));
            return;
        }
        if (seg.length == 4 && "doctor".equals(seg[1]) && "records".equals(seg[2]) && "new".equals(seg[3])) {
            if ("GET".equals(method)) {
                Map<String, String> values = defaultRecordValues();
                String prefilled = ctx.query.get("patientId");
                if (prefilled != null) {
                    values.put("patientId", prefilled);
                }
                List<Patient> activePatients = patientService.listActiveByDoctor(doctorId);
                sendHtml(exchange, 200, DoctorViews.recordFormPage(ctx, false, 0, values,
                        new LinkedHashMap<>(), activePatients, false));
            } else {
                try {
                    recordService.create(doctorId, form);
                    flashAndRedirect(exchange, ctx, "/doctor/records", "success", "病历已新增");
                } catch (ValidationException ex) {
                    List<Patient> activePatients = patientService.listActiveByDoctor(doctorId);
                    sendHtml(exchange, 422, DoctorViews.recordFormPage(ctx, false, 0,
                            new LinkedHashMap<>(form), ex.errors(), activePatients, false));
                }
            }
            return;
        }
        if (seg.length == 5 && "doctor".equals(seg[1]) && "records".equals(seg[2])) {
            Integer id = parseId(seg[3]);
            if (id == null) {
                sendNotFound(exchange, ctx);
                return;
            }
            if ("edit".equals(seg[4])) {
                if ("GET".equals(method)) {
                    try {
                        MedicalRecord record = recordService.getOwned(doctorId, id);
                        List<Patient> activePatients = patientService.listActiveByDoctor(doctorId);
                        boolean currentInactive = activePatients.stream()
                                .noneMatch(p -> p.id == record.patientId);
                        sendHtml(exchange, 200, DoctorViews.recordFormPage(ctx, true, id,
                                recordToValues(record), new LinkedHashMap<>(), activePatients, currentInactive));
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                } else {
                    try {
                        recordService.update(doctorId, id, form);
                        flashAndRedirect(exchange, ctx, "/doctor/records", "success", "病历已更新");
                    } catch (ValidationException ex) {
                        try {
                            MedicalRecord original = recordService.getOwned(doctorId, id);
                            List<Patient> activePatients = patientService.listActiveByDoctor(doctorId);
                            boolean currentInactive = activePatients.stream()
                                    .noneMatch(p -> p.id == original.patientId);
                            sendHtml(exchange, 422, DoctorViews.recordFormPage(ctx, true, id,
                                    new LinkedHashMap<>(form), ex.errors(), activePatients, currentInactive));
                        } catch (NotFoundException notFound) {
                            sendNotFound(exchange, ctx);
                        }
                    } catch (NotFoundException ex) {
                        sendNotFound(exchange, ctx);
                    }
                }
                return;
            }
            if ("delete".equals(seg[4])) {
                if (!requireMethod(exchange, method, "POST", ctx)) {
                    return;
                }
                try {
                    recordService.delete(doctorId, id);
                    flashAndRedirect(exchange, ctx, "/doctor/records", "success", "病历已删除");
                } catch (NotFoundException ex) {
                    sendNotFound(exchange, ctx);
                }
                return;
            }
        }
        sendNotFound(exchange, ctx);
    }

    private boolean requireMethod(HttpExchange exchange, String actual, String expected, RequestContext ctx)
            throws IOException {
        if (!expected.equals(actual)) {
            sendError(exchange, 405, "请求方法不支持",
                    "该地址仅支持 " + expected + " 请求。", ctx.user.homePath(), "返回首页");
            return false;
        }
        return true;
    }

    private boolean csrfValid(RequestContext ctx, Map<String, String> form) {
        if (ctx.session == null) {
            return false;
        }
        String submitted = form.get("_csrf");
        if (submitted == null) {
            return false;
        }
        byte[] expected = ctx.session.csrfToken().getBytes(StandardCharsets.UTF_8);
        byte[] actual = submitted.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    private void redirectLogin(HttpExchange exchange, RequestContext ctx, String message, String type)
            throws IOException {
        Session target = ctx.session;
        if (target == null || target.isAuthenticated()) {
            target = sessions.createAnonymous();
            setSessionCookie(exchange, target);
        }
        target.addFlash(type, message);
        sendRedirect(exchange, "/login");
    }

    private void flashAndRedirect(HttpExchange exchange, RequestContext ctx, String location,
                                  String type, String message) throws IOException {
        ctx.session.addFlash(type, message);
        sendRedirect(exchange, location);
    }

    private void sendCsrfError(HttpExchange exchange, RequestContext ctx) throws IOException {
        String href = ctx.user == null ? "/login" : ctx.user.homePath();
        sendError(exchange, 403, "安全校验失败",
                "表单安全令牌（CSRF）缺失或无效，请返回页面刷新后重试，不要重复提交旧表单。",
                href, ctx.user == null ? "返回登录" : "返回首页");
    }

    private void sendNotFound(HttpExchange exchange, RequestContext ctx) throws IOException {
        String href = ctx.user == null ? "/login" : ctx.user.homePath();
        sendError(exchange, 404, "记录不存在",
                "您访问的记录不存在、已被删除，或不属于当前登录账号。",
                href, ctx.user == null ? "返回登录" : "返回首页");
    }

    private void sendError(HttpExchange exchange, int status, String title, String message,
                           String href, String linkLabel) throws IOException {
        sendHtml(exchange, status, Html.errorPage(title, message, href, linkLabel));
    }

    private void sendErrorSafe(HttpExchange exchange, int status, String title, String message,
                               String href, String linkLabel) {
        if (exchange.getResponseCode() != -1) {
            return;
        }
        try {
            sendError(exchange, status, title, message, href, linkLabel);
        } catch (IOException ignored) {
            // 连接可能已断开，忽略二次写入失败。
        }
    }

    private String titleForStatus(int status) {
        switch (status) {
            case 400: return "请求格式错误";
            case 403: return "禁止访问";
            case 404: return "页面不存在";
            case 405: return "请求方法不支持";
            case 413: return "提交内容过大";
            default: return "请求失败";
        }
    }

    private Integer parseId(String text) {
        if (text == null || text.isEmpty() || text.length() > 9) {
            return null;
        }
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') {
                return null;
            }
        }
        try {
            int id = Integer.parseInt(text);
            return id > 0 ? id : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void handleAsset(HttpExchange exchange, String path, String method) throws IOException {
        if (!"GET".equals(method)) {
            sendError(exchange, 405, "请求方法不支持", "静态资源仅支持 GET。", "/", "返回首页");
            return;
        }
        String name = path.substring("/assets/".length());
        String resource;
        String contentType;
        if ("app.css".equals(name)) {
            resource = "/static/app.css";
            contentType = "text/css; charset=utf-8";
        } else if ("app.js".equals(name)) {
            resource = "/static/app.js";
            contentType = "application/javascript; charset=utf-8";
        } else {
            sendError(exchange, 404, "资源不存在", "您请求的静态资源不存在。", "/", "返回首页");
            return;
        }
        try (InputStream in = WebServer.class.getResourceAsStream(resource)) {
            if (in == null) {
                sendError(exchange, 404, "资源不存在", "您请求的静态资源不存在。", "/", "返回首页");
                return;
            }
            byte[] bytes = readAll(in);
            exchange.getResponseHeaders().set("Cache-Control", "public, max-age=3600");
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    private byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private void setSessionCookie(HttpExchange exchange, Session session) {
        String value = SESSION_COOKIE + "=" + session.id()
                + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" + sessions.ttlSeconds();
        exchange.getResponseHeaders().add("Set-Cookie", value);
    }

    private void sendHtml(HttpExchange exchange, int status, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void sendText(HttpExchange exchange, int status, String contentType, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void sendRedirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(303, -1);
    }

    private Map<String, String> defaultDoctorValues() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("username", "");
        values.put("password", "");
        values.put("name", "");
        values.put("gender", "男");
        values.put("title", "");
        values.put("phone", "");
        values.put("specialty", "");
        return values;
    }

    private Map<String, String> safeDoctorValues(Map<String, String> form) {
        Map<String, String> values = new LinkedHashMap<>(form);
        values.put("password", "");
        return values;
    }

    private Map<String, String> doctorToValues(Doctor doctor) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("username", doctor.username);
        values.put("password", "");
        values.put("name", doctor.name);
        values.put("gender", doctor.gender);
        values.put("title", doctor.title);
        values.put("phone", doctor.phone);
        values.put("specialty", doctor.specialty);
        return values;
    }

    private Map<String, String> defaultMedicineValues() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", "");
        values.put("category", "");
        values.put("specification", "");
        values.put("unit", "");
        values.put("stock", "");
        values.put("price", "");
        values.put("manufacturer", "");
        return values;
    }

    private Map<String, String> medicineToValues(Medicine medicine) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", medicine.name);
        values.put("category", medicine.category);
        values.put("specification", medicine.specification);
        values.put("unit", medicine.unit);
        values.put("stock", String.valueOf(medicine.stock));
        values.put("price", medicine.priceInput());
        values.put("manufacturer", medicine.manufacturer);
        return values;
    }

    private Map<String, String> defaultPatientValues() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", "");
        values.put("gender", "男");
        values.put("birthDate", "");
        values.put("phone", "");
        values.put("address", "");
        values.put("active", "1");
        return values;
    }

    private Map<String, String> patientToValues(Patient patient) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", patient.name);
        values.put("gender", patient.gender);
        values.put("birthDate", patient.birthDate);
        values.put("phone", patient.phone);
        values.put("address", patient.address);
        values.put("active", patient.active ? "1" : "0");
        return values;
    }

    private Map<String, String> defaultRecordValues() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("patientId", "");
        values.put("visitDate", LocalDate.now().toString());
        values.put("chiefComplaint", "");
        values.put("diagnosis", "");
        values.put("prescription", "");
        values.put("notes", "");
        return values;
    }

    private Map<String, String> recordToValues(MedicalRecord record) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("patientId", String.valueOf(record.patientId));
        values.put("visitDate", record.visitDate);
        values.put("chiefComplaint", record.chiefComplaint);
        values.put("diagnosis", record.diagnosis);
        values.put("prescription", record.prescription);
        values.put("notes", record.notes);
        return values;
    }
}
