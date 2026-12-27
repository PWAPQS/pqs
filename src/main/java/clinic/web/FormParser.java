package clinic.web;

import com.sun.net.httpserver.HttpExchange;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

final class FormParser {
    static final int MAX_FORM_BYTES = 64 * 1024;
    static final int MAX_QUERY_CHARS = 4096;

    private FormParser() {
    }

    static Map<String, String> query(HttpExchange exchange) {
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return new LinkedHashMap<>();
        }
        if (raw.length() > MAX_QUERY_CHARS) {
            throw new HttpException(400, "查询参数过长");
        }
        return parse(raw);
    }

    static Map<String, String> readForm(HttpExchange exchange) throws IOException {
        String lengthHeader = exchange.getRequestHeaders().getFirst("Content-Length");
        if (lengthHeader != null) {
            try {
                long declared = Long.parseLong(lengthHeader.trim());
                if (declared > MAX_FORM_BYTES) {
                    throw new HttpException(413, "提交内容过大");
                }
            } catch (NumberFormatException ignored) {
                throw new HttpException(400, "Content-Length 格式无效");
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        try (InputStream in = exchange.getRequestBody()) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_FORM_BYTES) {
                    throw new HttpException(413, "提交内容过大");
                }
                out.write(buffer, 0, read);
            }
        }
        String raw = new String(out.toByteArray(), StandardCharsets.UTF_8);
        return parse(raw);
    }

    static String cookie(HttpExchange exchange, String name) {
        String header = exchange.getRequestHeaders().getFirst("Cookie");
        if (header == null || header.isEmpty()) {
            return null;
        }
        for (String part : header.split(";")) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq > 0 && trimmed.substring(0, eq).trim().equals(name)) {
                return trimmed.substring(eq + 1).trim();
            }
        }
        return null;
    }

    private static Map<String, String> parse(String raw) {
        Map<String, String> values = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return values;
        }
        for (String pair : raw.split("&", -1)) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String keyPart = eq >= 0 ? pair.substring(0, eq) : pair;
            String valuePart = eq >= 0 ? pair.substring(eq + 1) : "";
            try {
                String key = URLDecoder.decode(keyPart, StandardCharsets.UTF_8.name());
                String value = URLDecoder.decode(valuePart, StandardCharsets.UTF_8.name());
                if (!key.isEmpty()) {
                    values.put(key, value);
                }
            } catch (IllegalArgumentException ex) {
                throw new HttpException(400, "表单编码无效");
            } catch (java.io.UnsupportedEncodingException ex) {
                throw new IllegalStateException(ex);
            }
        }
        return values;
    }
}
