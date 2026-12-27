package clinic.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** 集中式服务端校验与规范化。错误信息为中文，可直接展示。 */
public final class Validators {
    public static final int MAX_SEARCH_LENGTH = 100;
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,30}$");
    private static final Pattern PHONE = Pattern.compile("^1[3-9][0-9]{9}$");
    private static final Pattern PRICE = Pattern.compile("^[0-9]{1,5}(\\.[0-9]{1,2})?$");
    private static final Pattern DATE_SHAPE = Pattern.compile("^[0-9]{4}-[0-9]{2}-[0-9]{2}$");
    public static final LocalDate MIN_BIRTH_DATE = LocalDate.of(1900, 1, 1);

    private Validators() {
    }

    public static String raw(Map<String, String> input, String key) {
        String value = input.get(key);
        return value == null ? "" : value;
    }

    public static String keyword(Map<String, String> input) {
        String q = raw(input, "q").trim();
        return q.length() > MAX_SEARCH_LENGTH ? q.substring(0, MAX_SEARCH_LENGTH) : q;
    }

    public static String required(Map<String, String> input, String key, String label, int maxLength,
                                  Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请输入" + label);
            return "";
        }
        if (value.length() > maxLength) {
            errors.put(key, label + "不能超过" + maxLength + "个字符");
        }
        return value;
    }

    public static String optional(Map<String, String> input, String key, String label, int maxLength,
                                  Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.length() > maxLength) {
            errors.put(key, label + "不能超过" + maxLength + "个字符");
        }
        return value;
    }

    public static String choice(Map<String, String> input, String key, String label, String[] allowed,
                                Map<String, String> errors) {
        String value = raw(input, key).trim();
        for (String option : allowed) {
            if (option.equals(value)) {
                return value;
            }
        }
        errors.put(key, "请选择有效的" + label);
        return "";
    }

    public static String username(Map<String, String> input, String key, String label,
                                  Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请输入" + label);
            return "";
        }
        if (!USERNAME.matcher(value).matches()) {
            errors.put(key, label + "需为3-30位字母、数字或下划线");
            return "";
        }
        return value.toLowerCase(Locale.ROOT);
    }

    public static String password(Map<String, String> input, String key, String label, boolean required,
                                  Map<String, String> errors) {
        String value = raw(input, key);
        if (value.isEmpty()) {
            if (required) {
                errors.put(key, "请输入" + label);
            }
            return "";
        }
        if (value.length() < 8 || value.length() > 64) {
            errors.put(key, label + "长度需为8-64位");
            return "";
        }
        boolean hasLetter = value.chars().anyMatch(ch -> (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z'));
        boolean hasDigit = value.chars().anyMatch(ch -> ch >= '0' && ch <= '9');
        if (!hasLetter || !hasDigit) {
            errors.put(key, label + "需同时包含字母和数字");
            return "";
        }
        return value;
    }

    public static String phone(Map<String, String> input, String key, String label,
                               Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请输入" + label);
            return "";
        }
        if (!PHONE.matcher(value).matches()) {
            errors.put(key, label + "需为11位有效手机号（1开头，第二位3-9）");
            return "";
        }
        return value;
    }

    public static Integer integer(Map<String, String> input, String key, String label, int min, int max,
                                  Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请输入" + label);
            return null;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < min || parsed > max) {
                errors.put(key, label + "需为" + min + "-" + max + "之间的整数");
                return null;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            errors.put(key, label + "需为" + min + "-" + max + "之间的整数");
            return null;
        }
    }

    public static Integer positiveId(Map<String, String> input, String key, String label,
                                     Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请选择" + label);
            return null;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) {
                errors.put(key, "请选择有效的" + label);
                return null;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            errors.put(key, "请选择有效的" + label);
            return null;
        }
    }

    /** 解析人民币金额为分，避免浮点误差；范围 0.00-99999.99。 */
    public static Integer priceCents(Map<String, String> input, String key, String label,
                                     Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请输入" + label);
            return null;
        }
        if (!PRICE.matcher(value).matches()) {
            errors.put(key, label + "需为0-99999.99之间、最多两位小数的金额");
            return null;
        }
        try {
            int cents = new BigDecimal(value).movePointRight(2).intValueExact();
            if (cents < 0 || cents > 9_999_999) {
                errors.put(key, label + "需为0-99999.99之间、最多两位小数的金额");
                return null;
            }
            return cents;
        } catch (ArithmeticException ex) {
            errors.put(key, label + "需为0-99999.99之间、最多两位小数的金额");
            return null;
        }
    }

    /** 严格解析 YYYY-MM-DD 日期，格式或日历非法时写入错误并返回 null。 */
    public static LocalDate date(Map<String, String> input, String key, String label,
                                 Map<String, String> errors) {
        String value = raw(input, key).trim();
        if (value.isEmpty()) {
            errors.put(key, "请输入" + label);
            return null;
        }
        if (!DATE_SHAPE.matcher(value).matches()) {
            errors.put(key, label + "格式需为 YYYY-MM-DD");
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            errors.put(key, "请输入有效的" + label);
            return null;
        }
    }

    public static Map<String, String> newErrors() {
        return new LinkedHashMap<>();
    }
}
