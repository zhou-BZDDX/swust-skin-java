package cn.edu.swust.mc.skin.plugins.mcnews;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 请求体 JSON 的容错读取工具。 */
final class JsonBody {
    private final Map<String, Object> node;

    private JsonBody(Map<String, Object> node) {
        this.node = node == null ? Map.of() : node;
    }

    static JsonBody of(Map<String, Object> body) {
        return new JsonBody(body);
    }

    boolean has(String field) {
        return node.containsKey(field) && node.get(field) != null;
    }

    String text(String field) {
        String value = textOpt(field);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("字段 " + field + " 不能为空");
        }
        return value.trim();
    }

    String textOpt(String field) {
        Object value = node.get(field);
        if (value == null) {
            return null;
        }
        return value instanceof String text ? text : String.valueOf(value);
    }

    String textOr(String field, String fallback) {
        String value = textOpt(field);
        return value == null || value.isBlank() ? fallback : value;
    }

    Boolean boolOpt(String field) {
        Object value = node.get(field);
        if (value instanceof Boolean flag) {
            return flag;
        }
        if (value instanceof String text) {
            if ("true".equalsIgnoreCase(text)) return true;
            if ("false".equalsIgnoreCase(text)) return false;
        }
        return null;
    }

    boolean boolOr(String field, boolean fallback) {
        Boolean value = boolOpt(field);
        return value == null ? fallback : value;
    }

    Integer intOpt(String field) {
        Object value = node.get(field);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            }
            catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    List<String> stringList(String field) {
        List<String> result = new ArrayList<>();
        Object value = node.get(field);
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String text && !text.isBlank()) {
                    result.add(text.trim());
                }
                else if (item != null && !(item instanceof String)) {
                    result.add(String.valueOf(item).trim());
                }
            }
        }
        return result;
    }

    List<NewsTarget.WebhookHeader> headerList(String field) {
        List<NewsTarget.WebhookHeader> result = new ArrayList<>();
        Object value = node.get(field);
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    String key = text(map.get("key"));
                    if (!key.isBlank()) {
                        result.add(new NewsTarget.WebhookHeader(key, text(map.get("value"))));
                    }
                }
            }
        }
        return result;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
