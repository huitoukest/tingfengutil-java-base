package com.tingfeng.util.java.base.net;

import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HTTP Content-Type / MediaType 解析结果（不可变）
 *
 * @author huitoukest
 */
public final class MediaType {

    private final String type;
    private final String subtype;
    private final Map<String, String> parameters;

    private MediaType(String type, String subtype, Map<String, String> parameters) {
        this.type = type;
        this.subtype = subtype;
        this.parameters = Collections.unmodifiableMap(parameters);
    }

    /**
     * 解析 Content-Type 字符串；null/空串/非法格式返回 null
     */
    public static MediaType parse(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() == 0) {
            return null;
        }
        String main = trimmed;
        String rest = null;
        boolean inQuote = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '"') {
                inQuote = !inQuote;
            } else if (c == ';' && !inQuote) {
                main = trimmed.substring(0, i);
                rest = trimmed.substring(i + 1);
                break;
            }
        }
        String[] pair = main.trim().split("/", 2);
        if (pair.length != 2) {
            return null;
        }
        String type = pair[0].trim().toLowerCase(java.util.Locale.ROOT);
        String subtype = pair[1].trim().toLowerCase(java.util.Locale.ROOT);
        if (type.length() == 0 || subtype.length() == 0) {
            return null;
        }
        Map<String, String> params = new LinkedHashMap<String, String>();
        if (rest != null) {
            parseParameters(rest, params);
        }
        return new MediaType(type, subtype, params);
    }

    private static void parseParameters(String rest, Map<String, String> params) {
        StringBuilder current = new StringBuilder();
        boolean inQuote = false;
        boolean escape = false;
        java.util.List<String> parts = new java.util.ArrayList<String>();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (escape) {
                current.append(c);
                escape = false;
                continue;
            }
            if (c == '\\' && inQuote) {
                current.append(c);
                escape = true;
                continue;
            }
            if (c == '"') {
                inQuote = !inQuote;
                current.append(c);
            } else if (c == ';' && !inQuote) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        for (String part : parts) {
            String p = part.trim();
            if (p.length() == 0) {
                continue;
            }
            int eq = p.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = p.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT);
            String val = p.substring(eq + 1).trim();
            if (val.length() >= 2 && val.charAt(0) == '"' && val.charAt(val.length() - 1) == '"') {
                val = val.substring(1, val.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
            }
            if (key.length() > 0) {
                params.put(key, val);
            }
        }
    }

    public String getType() {
        return type;
    }

    public String getSubtype() {
        return subtype;
    }

    public String getParameter(String name) {
        if (name == null) {
            return null;
        }
        return parameters.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    public Map<String, String> getParameters() {
        return parameters;
    }

    /**
     * 获取 charset 参数，未指定或非法字符集返回 null
     */
    public Charset getCharset() {
        String charset = getParameter("charset");
        if (charset == null || charset.trim().length() == 0) {
            return null;
        }
        try {
            return Charset.forName(charset.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    public Charset getCharsetOrDefault(Charset defaultCharset) {
        Charset charset = getCharset();
        return charset == null ? defaultCharset : charset;
    }

    public boolean isCompatibleWith(String type, String subtype) {
        return "*".equals(this.type) || "*".equals(this.subtype)
                || (this.type.equalsIgnoreCase(type) && (this.subtype.equalsIgnoreCase(subtype)
                || "*".equals(subtype)));
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(type).append('/').append(subtype);
        for (Map.Entry<String, String> entry : parameters.entrySet()) {
            sb.append(';').append(entry.getKey()).append('=').append(entry.getValue());
        }
        return sb.toString();
    }
}
