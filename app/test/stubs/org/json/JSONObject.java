package org.json;

import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal pure-Java stub of {@link org.json.JSONObject} for JVM unit tests. */
public class JSONObject {
    private final Map<String, Object> mValues = new LinkedHashMap<>();

    public JSONObject() {}

    public JSONObject put(String name, Object value) throws JSONException {
        if (name == null) {
            throw new JSONException("Null key");
        }
        mValues.put(name, value);
        return this;
    }

    public JSONObject put(String name, int value) throws JSONException {
        return put(name, Integer.valueOf(value));
    }

    public JSONObject put(String name, long value) throws JSONException {
        return put(name, Long.valueOf(value));
    }

    public JSONObject put(String name, double value) throws JSONException {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new JSONException("Forbidden numeric value: " + value);
        }
        return put(name, Double.valueOf(value));
    }

    public JSONObject put(String name, boolean value) throws JSONException {
        return put(name, Boolean.valueOf(value));
    }

    public boolean has(String name) {
        return mValues.containsKey(name);
    }

    public Object opt(String name) {
        return mValues.get(name);
    }

    public String optString(String name, String fallback) {
        Object value = mValues.get(name);
        if (value == null) {
            return fallback;
        }
        return String.valueOf(value);
    }

    public String optString(String name) {
        return optString(name, "");
    }

    public int optInt(String name, int fallback) {
        Object value = mValues.get(name);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return (int) Double.parseDouble((String) value);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public double optDouble(String name, double fallback) {
        Object value = mValues.get(name);
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value instanceof String) {
            try {
                return Double.parseDouble((String) value);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public boolean optBoolean(String name, boolean fallback) {
        Object value = mValues.get(name);
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof String) {
            String str = (String) value;
            if ("true".equalsIgnoreCase(str)) {
                return true;
            }
            if ("false".equalsIgnoreCase(str)) {
                return false;
            }
        }
        return fallback;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> entry : mValues.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            appendQuoted(sb, entry.getKey());
            sb.append(':');
            Object v = entry.getValue();
            if (v == null) {
                sb.append("null");
            } else if (v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else {
                appendQuoted(sb, String.valueOf(v));
            }
        }
        sb.append('}');
        return sb.toString();
    }

    private static void appendQuoted(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        sb.append('"');
    }
}
