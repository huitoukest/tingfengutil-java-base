package com.tingfeng.util.java.base.cache;

public interface WeightAware {
    long getWeight();
    WeightAware setWeight(long weight);
}
