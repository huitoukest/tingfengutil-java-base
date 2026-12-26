package com.tingfeng.util.java.base.cache;

public interface KeyAware<K> {
    K getKey();
    KeyAware<K> setKey(K key);
}
