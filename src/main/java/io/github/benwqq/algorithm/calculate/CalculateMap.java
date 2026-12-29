package io.github.benwqq.algorithm.calculate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @Description: 计算器集合，供全局按 key 获取 {@link NodeCalculate} 实例，并发安全
 * @ClassName: CalculateMap
 * @Author: benwq
 * @Date: 2024/7/25 13:45
 * @Version: 1.0
 */
public class CalculateMap {

    private static final Map<String, NodeCalculate> NODE_CALCULATE_MAP = new ConcurrentHashMap<>();

    private CalculateMap() {

    }

    public static NodeCalculate getNodeCalculate(String key) {
        if (key == null) return null;
        return NODE_CALCULATE_MAP.get(key);
    }

    protected static void putNodeCalculate(String key, NodeCalculate nodeCalculate) {
        if (key == null || nodeCalculate == null) return;
        NODE_CALCULATE_MAP.put(key, nodeCalculate);
    }

    /**
     * 注销指定 key 的计算器
     *
     * @return 被移除的计算器，不存在时返回 null
     */
    public static NodeCalculate removeNodeCalculate(String key) {
        if (key == null) return null;
        return NODE_CALCULATE_MAP.remove(key);
    }

    /**
     * 仅当 key 当前注册的正是给定实例时才注销，避免误删相同 key 的新实例
     *
     * @return 是否成功移除
     */
    public static boolean removeNodeCalculate(String key, NodeCalculate nodeCalculate) {
        if (key == null || nodeCalculate == null) return false;
        return NODE_CALCULATE_MAP.remove(key, nodeCalculate);
    }
}
