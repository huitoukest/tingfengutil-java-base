package com.tingfeng.util.java.base.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * HTTP 头集合（不可变，名称大小写不敏感查找，保留多值）
 *
 * @author huitoukest
 */
public final class HttpHeaders {

    private static final HttpHeaders EMPTY = new HttpHeaders(Collections.<String, List<String>>emptyMap());

    private final Map<String, List<String>> headers;
    private final Map<String, String> lowerIndex;

    private HttpHeaders(Map<String, List<String>> headers) {
        Map<String, List<String>> copy = new LinkedHashMap<String, List<String>>();
        Map<String, String> index = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            String name = entry.getKey();
            if (name == null || name.length() == 0) {
                continue;
            }
            List<String> values = entry.getValue();
            if (values == null) {
                values = Collections.emptyList();
            } else {
                values = Collections.unmodifiableList(new ArrayList<String>(values));
            }
            copy.put(name, values);
            index.put(name, name);
        }
        this.headers = Collections.unmodifiableMap(copy);
        this.lowerIndex = index;
    }

    public static HttpHeaders empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * 从多值 Map 构建（忽略 null key，例如 HttpURLConnection 的状态行）
     */
    public static HttpHeaders fromMap(Map<String, ? extends List<String>> source) {
        Builder builder = builder();
        if (source != null) {
            for (Map.Entry<String, ? extends List<String>> entry : source.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    for (String value : entry.getValue()) {
                        builder.add(entry.getKey(), value);
                    }
                }
            }
        }
        return builder.build();
    }

    /**
     * 获取第一个值，不存在返回 null（名称大小写不敏感）
     */
    public String get(String name) {
        List<String> values = getAll(name);
        return values.isEmpty() ? null : values.get(0);
    }

    /**
     * 获取全部值，不存在返回空集合
     */
    public List<String> getAll(String name) {
        if (name == null) {
            return Collections.emptyList();
        }
        String original = lowerIndex.get(name);
        if (original == null) {
            return Collections.emptyList();
        }
        List<String> values = headers.get(original);
        return values == null ? Collections.<String>emptyList() : values;
    }

    public boolean contains(String name) {
        return name != null && lowerIndex.containsKey(name);
    }

    public int size() {
        return headers.size();
    }

    public boolean isEmpty() {
        return headers.isEmpty();
    }

    /**
     * 返回不可变视图：key 为原始头名，value 为该头全部值
     */
    public Map<String, List<String>> asMap() {
        return headers;
    }

    @Override
    public String toString() {
        return "HttpHeaders" + headers;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof HttpHeaders)) {
            return false;
        }
        return headers.equals(((HttpHeaders) o).headers);
    }

    @Override
    public int hashCode() {
        return headers.hashCode();
    }

    /**
     * 请求/响应头构建器（名称大小写不敏感）
     */
    public static final class Builder {

        private final Map<String, String> names = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        private final Map<String, List<String>> values = new LinkedHashMap<String, List<String>>();

        private Builder() {
        }

        public Builder set(String name, String value) {
            validateName(name);
            validateValue(value);
            String key = name.toLowerCase(java.util.Locale.ROOT);
            String existingName = names.get(key);
            if (existingName != null) {
                values.remove(existingName);
            }
            names.put(key, name);
            List<String> list = new ArrayList<String>(1);
            list.add(value == null ? "" : value);
            values.put(name, list);
            return this;
        }

        public Builder add(String name, String value) {
            validateName(name);
            validateValue(value);
            String key = name.toLowerCase(java.util.Locale.ROOT);
            String existingName = names.get(key);
            if (existingName == null) {
                names.put(key, name);
                existingName = name;
            }
            List<String> list = values.get(existingName);
            if (list == null) {
                list = new ArrayList<String>();
                values.put(existingName, list);
            }
            list.add(value == null ? "" : value);
            return this;
        }

        public Builder setAll(Map<String, String> source) {
            if (source != null) {
                for (Map.Entry<String, String> entry : source.entrySet()) {
                    set(entry.getKey(), entry.getValue());
                }
            }
            return this;
        }

        public Builder addAll(HttpHeaders source) {
            if (source != null) {
                for (Map.Entry<String, List<String>> entry : source.asMap().entrySet()) {
                    for (String value : entry.getValue()) {
                        add(entry.getKey(), value);
                    }
                }
            }
            return this;
        }

        public Builder remove(String name) {
            if (name == null) {
                return this;
            }
            String key = name.toLowerCase(java.util.Locale.ROOT);
            String existingName = names.remove(key);
            if (existingName != null) {
                values.remove(existingName);
            }
            return this;
        }

        public boolean contains(String name) {
            return name != null && names.containsKey(name.toLowerCase(java.util.Locale.ROOT));
        }

        public String get(String name) {
            if (name == null) {
                return null;
            }
            String key = name.toLowerCase(java.util.Locale.ROOT);
            String existingName = names.get(key);
            if (existingName == null) {
                return null;
            }
            List<String> list = values.get(existingName);
            return list == null || list.isEmpty() ? null : list.get(0);
        }

        public Builder copy() {
            Builder copy = new Builder();
            copy.values.putAll(this.values);
            for (Map.Entry<String, List<String>> entry : copy.values.entrySet()) {
                entry.setValue(new ArrayList<String>(entry.getValue()));
            }
            copy.names.putAll(this.names);
            return copy;
        }

        public HttpHeaders build() {
            Map<String, List<String>> copy = new LinkedHashMap<String, List<String>>();
            for (Map.Entry<String, List<String>> entry : values.entrySet()) {
                copy.put(entry.getKey(), new ArrayList<String>(entry.getValue()));
            }
            return new HttpHeaders(copy);
        }

        private static void validateName(String name) {
            if (name == null || name.length() == 0) {
                throw new IllegalArgumentException("header name must not be null or empty");
            }
            for (int i = 0; i < name.length(); i++) {
                char c = name.charAt(i);
                if (c == '\r' || c == '\n' || c == ':') {
                    throw new IllegalArgumentException("illegal header name: " + name);
                }
            }
        }

        private static void validateValue(String value) {
            if (value == null) {
                return;
            }
            if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("illegal header value containing CR/LF");
            }
        }
    }
}
