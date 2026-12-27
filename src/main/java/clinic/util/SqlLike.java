package clinic.util;

/** 构造参数化 LIKE 的模式，配合 SQL 中的 ESCAPE '!' 使用，避免用户输入 % _ 被当作通配符。 */
public final class SqlLike {
    private SqlLike() {
    }

    public static String pattern(String keyword) {
        String raw = keyword == null ? "" : keyword.trim();
        String escaped = raw.replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }
}
