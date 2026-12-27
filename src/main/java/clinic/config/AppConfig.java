package clinic.config;

public final class AppConfig {
    public static final int DEFAULT_PORT = 8080;
    public static final String DEFAULT_DB = "data/clinic.db";
    public static final int DEFAULT_SESSION_SECONDS = 28800;
    public static final int MAX_SESSION_SECONDS = 2_592_000;
    public static final String DEFAULT_HOST = "127.0.0.1";

    public final int port;
    public final String dbPath;
    public final int sessionSeconds;
    public final boolean help;

    private AppConfig(int port, String dbPath, int sessionSeconds, boolean help) {
        this.port = port;
        this.dbPath = dbPath;
        this.sessionSeconds = sessionSeconds;
        this.help = help;
    }

    public static String usage() {
        return "个人诊所管理系统（Java 11 + HttpServer + SQLite）\n"
                + "用法: java -cp ... clinic.Main [选项]\n"
                + "  --port PORT             监听端口，默认 8080（环境变量 CLINIC_PORT）\n"
                + "  --db PATH               SQLite 文件路径，默认 data/clinic.db（环境变量 CLINIC_DB）\n"
                + "  --session-seconds N     会话有效期（秒），默认 28800，范围 1-2592000\n"
                + "                          （环境变量 CLINIC_SESSION_SECONDS）\n"
                + "  -h, --help              显示帮助\n"
                + "提示：推荐使用 bash run.sh 启动，脚本会自动下载依赖并编译。";
    }

    public static AppConfig parse(String[] args) {
        int port = parseEnvInt("CLINIC_PORT", DEFAULT_PORT);
        String dbPath = envOrDefault("CLINIC_DB", DEFAULT_DB);
        int sessionSeconds = parseEnvInt("CLINIC_SESSION_SECONDS", DEFAULT_SESSION_SECONDS);
        boolean help = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("-h".equals(arg) || "--help".equals(arg)) {
                help = true;
            } else if (arg.startsWith("--port=")) {
                port = parseInt(arg.substring("--port=".length()), "--port");
            } else if ("--port".equals(arg)) {
                port = parseInt(nextValue(args, ++i, "--port"), "--port");
            } else if (arg.startsWith("--db=")) {
                dbPath = requireText(arg.substring("--db=".length()), "--db");
            } else if ("--db".equals(arg)) {
                dbPath = requireText(nextValue(args, ++i, "--db"), "--db");
            } else if (arg.startsWith("--session-seconds=")) {
                sessionSeconds = parseInt(arg.substring("--session-seconds=".length()), "--session-seconds");
            } else if ("--session-seconds".equals(arg)) {
                sessionSeconds = parseInt(nextValue(args, ++i, "--session-seconds"), "--session-seconds");
            } else {
                throw new IllegalArgumentException("未知参数: " + arg + "\n" + usage());
            }
        }
        if (help) {
            return new AppConfig(DEFAULT_PORT, DEFAULT_DB, DEFAULT_SESSION_SECONDS, true);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("端口需在 1-65535 之间");
        }
        if (sessionSeconds < 1 || sessionSeconds > MAX_SESSION_SECONDS) {
            throw new IllegalArgumentException("会话有效期需在 1-" + MAX_SESSION_SECONDS + " 秒之间");
        }
        return new AppConfig(port, dbPath, sessionSeconds, false);
    }

    private static String nextValue(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException("参数 " + option + " 缺少取值");
        }
        return args[index];
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static int parseEnvInt(String key, int fallback) {
        String value = System.getenv(key);
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return parseInt(value.trim(), "环境变量 " + key);
    }

    private static int parseInt(String text, String source) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(source + " 需为整数，当前值: " + text);
        }
    }

    private static String requireText(String value, String source) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(source + " 不能为空");
        }
        return value.trim();
    }
}
