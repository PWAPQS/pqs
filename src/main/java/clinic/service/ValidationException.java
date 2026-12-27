package clinic.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 表单校验失败，携带字段级中文错误信息。 */
public class ValidationException extends RuntimeException {
    private final Map<String, String> errors;

    public ValidationException(String field, String message) {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        map.put(field, message);
        this.errors = Collections.unmodifiableMap(map);
    }

    public ValidationException(Map<String, String> errors) {
        this.errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
    }

    public Map<String, String> errors() {
        return errors;
    }

    @Override
    public String getMessage() {
        return errors.values().stream().findFirst().orElse("表单校验失败");
    }
}
