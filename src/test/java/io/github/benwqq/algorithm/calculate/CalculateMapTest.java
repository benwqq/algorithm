package io.github.benwqq.algorithm.calculate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static io.github.benwqq.algorithm.calculate.Fixtures.RecordingOutput;
import static io.github.benwqq.algorithm.calculate.Fixtures.TestJudgeRule;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * 计算器注册表 CalculateMap 的并发安全与注销入口测试
 */
public class CalculateMapTest {

    private static NodeCalculate newCalculate(String key) {
        return new NodeCalculate(key, new TestJudgeRule(), new RecordingOutput());
    }

    /**
     * 构造 NodeCalculate 时自动注册到 CalculateMap，unregister 后应被移除
     */
    @Test
    public void constructor_registersCalculate() {
        NodeCalculate calculate = newCalculate("map-basic");
        try {
            assertSame(calculate, CalculateMap.getNodeCalculate("map-basic"));
        } finally {
            calculate.unregister();
        }
        assertNull(CalculateMap.getNodeCalculate("map-basic"));
    }

    /**
     * 同一 key 重复注册时后者覆盖前者，旧实例的 unregister 不应误删新实例
     */
    @Test
    public void unregister_doesNotRemoveNewerInstanceWithSameKey() {
        NodeCalculate first = newCalculate("map-same-key");
        NodeCalculate second = newCalculate("map-same-key");
        try {
            // 后注册的实例覆盖前者
            assertSame(second, CalculateMap.getNodeCalculate("map-same-key"));

            // 旧实例注销不应影响当前注册的新实例
            first.unregister();
            assertSame(second, CalculateMap.getNodeCalculate("map-same-key"));

            second.unregister();
            assertNull(CalculateMap.getNodeCalculate("map-same-key"));
        } finally {
            CalculateMap.removeNodeCalculate("map-same-key");
        }
    }

    /**
     * 按 key 移除时返回被移除的实例，重复移除返回 null
     */
    @Test
    public void removeNodeCalculateByKey_returnsRemovedInstance() {
        NodeCalculate calculate = newCalculate("map-remove-key");
        NodeCalculate removed = CalculateMap.removeNodeCalculate("map-remove-key");
        assertSame(calculate, removed);
        assertNull(CalculateMap.getNodeCalculate("map-remove-key"));
        assertNull(CalculateMap.removeNodeCalculate("map-remove-key"));
    }

    /**
     * 按实例移除：只有当传入实例与当前注册实例一致时才移除成功
     */
    @Test
    public void removeNodeCalculateByInstance_onlyMatchesSameInstance() {
        NodeCalculate registered = newCalculate("map-remove-instance");
        NodeCalculate other = newCalculate("map-remove-other");
        try {
            assertFalse(CalculateMap.removeNodeCalculate("map-remove-instance", other));
            assertSame(registered, CalculateMap.getNodeCalculate("map-remove-instance"));

            assertTrue(CalculateMap.removeNodeCalculate("map-remove-instance", registered));
            assertNull(CalculateMap.getNodeCalculate("map-remove-instance"));
        } finally {
            other.unregister();
            CalculateMap.removeNodeCalculate("map-remove-instance");
        }
    }

    /**
     * 注册表对 null key / null value 的操作应安全处理，不影响已有条目
     */
    @Test
    public void nullKeyAndValue_areHandledGracefully() {
        NodeCalculate calculate = newCalculate("map-null");
        try {
            assertNull(CalculateMap.getNodeCalculate(null));
            CalculateMap.putNodeCalculate(null, calculate);
            CalculateMap.putNodeCalculate("map-null-value", null);
            assertNull(CalculateMap.getNodeCalculate("map-null-value"));
            assertNull(CalculateMap.removeNodeCalculate(null));
            assertFalse(CalculateMap.removeNodeCalculate(null, calculate));
            assertFalse(CalculateMap.removeNodeCalculate("map-null", null));
            assertSame(calculate, CalculateMap.getNodeCalculate("map-null"));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 多线程并发注册、读取、注销时不产生异常，且注销后无残留条目
     */
    @Test
    public void concurrentRegisterGetAndUnregister_noLostEntries() throws Exception {
        final int threadCount = 8;
        final int keysPerThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch startGate = new CountDownLatch(1);
        final List<String> keys = new ArrayList<>();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threadCount; t++) {
                final int worker = t;
                futures.add(pool.submit(() -> {
                    startGate.await();
                    for (int i = 0; i < keysPerThread; i++) {
                        String key = "concurrent-" + worker + "-" + i;
                        NodeCalculate calculate = newCalculate(key);
                        synchronized (keys) {
                            keys.add(key);
                        }
                        assertSame(calculate, CalculateMap.getNodeCalculate(key));
                    }
                    return null;
                }));
            }
            startGate.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
            futures.clear();

            // 并发注销全部 key，期间不允许出现异常或残留
            final List<String> allKeys = new ArrayList<>(keys);
            for (int t = 0; t < threadCount; t++) {
                final int worker = t;
                futures.add(pool.submit(() -> {
                    for (int i = worker; i < allKeys.size(); i += threadCount) {
                        CalculateMap.removeNodeCalculate(allKeys.get(i));
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
            for (String key : keys) {
                assertNull("注销后不应残留: " + key, CalculateMap.getNodeCalculate(key));
            }
        } finally {
            pool.shutdownNow();
            for (String key : keys) {
                CalculateMap.removeNodeCalculate(key);
            }
        }
    }
}
