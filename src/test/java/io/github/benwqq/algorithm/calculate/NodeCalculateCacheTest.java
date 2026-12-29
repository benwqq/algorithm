package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.TripleAlarm;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static io.github.benwqq.algorithm.calculate.Fixtures.RecordingOutput;
import static io.github.benwqq.algorithm.calculate.Fixtures.TestAlarmLevel;
import static io.github.benwqq.algorithm.calculate.Fixtures.TestJudgeRule;
import static io.github.benwqq.algorithm.calculate.Fixtures.series;
import static io.github.benwqq.algorithm.calculate.Fixtures.value;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * PREALARM_MAP 过期清理与容量淘汰相关测试
 */
public class NodeCalculateCacheTest {

    /**
     * 构造单等级规则：阈值 28、keepTime 0 秒（不限制最短持续时间）
     */
    private static TestJudgeRule rule() {
        TestJudgeRule rule = new TestJudgeRule();
        rule.setAlarmLevels(Collections.singletonList(new TestAlarmLevel(2, 0, 28, 0L)));
        return rule;
    }

    /**
     * 可控时钟的计算器，避免测试依赖真实时间
     */
    private static class FakeClockCalculate extends NodeCalculate {
        long now = 1_000_000L;

        FakeClockCalculate(String key, JudgeRule judgeRule, OutPutInterface outputInterface) {
            super(key, judgeRule, outputInterface);
        }

        @Override
        long currentTimeMillis() {
            return now;
        }
    }

    /**
     * 报警结束后（出现不满足条件的节点），缓存中该终端的状态应被清除，无需等待过期清理
     */
    @Test
    public void endedAlarm_removesCachedState() {
        NodeCalculate calculate = new NodeCalculate("cache-ended", rule(), new RecordingOutput());
        try {
            calculate.syncBeginCalculate(series("e1", 29, 30), "e1");
            assertNotNull(calculate.getPreAlarmCopyByTermId("e1"));

            List<TripleAlarm> ended = calculate.syncBeginCalculate(series("e1", 25), "e1");
            assertNotNull(ended);
            assertEquals(1, ended.size());
            assertEquals(Integer.valueOf(25), value(ended.get(0).getEnd()));
            assertNull("报警结束后不应继续缓存该终端状态", calculate.getPreAlarmCopyByTermId("e1"));
            assertEquals(0, calculate.cleanupExpired());
        } finally {
            calculate.unregister();
        }
    }

    /**
     * cleanupExpired 只清理超过过期时间的终端状态，未过期的应保留
     */
    @Test
    public void cleanupExpired_evictsOnlyStaleTerms() {
        FakeClockCalculate calculate = new FakeClockCalculate("cache-stale", rule(), new RecordingOutput());
        try {
            calculate.setPreAlarmExpireMillis(1000L);
            calculate.syncBeginCalculate(series("s1", 29, 30), "s1");
            calculate.now += 600;
            calculate.syncBeginCalculate(series("s2", 29, 30), "s2");

            // 都未过期
            assertEquals(0, calculate.cleanupExpired());
            assertNotNull(calculate.getPreAlarmCopyByTermId("s1"));
            assertNotNull(calculate.getPreAlarmCopyByTermId("s2"));

            // s1 距上次计算 1100ms 已过期，s2 只有 500ms 仍未过期
            calculate.now += 500;
            assertEquals(1, calculate.cleanupExpired());
            assertNull(calculate.getPreAlarmCopyByTermId("s1"));
            assertNotNull(calculate.getPreAlarmCopyByTermId("s2"));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 终端再次参与计算时刷新其活跃时间，过期计时从最近一次计算重新开始
     */
    @Test
    public void recalculating_refreshesExpiry() {
        FakeClockCalculate calculate = new FakeClockCalculate("cache-refresh", rule(), new RecordingOutput());
        try {
            calculate.setPreAlarmExpireMillis(1000L);
            calculate.syncBeginCalculate(series("r1", 29, 30), "r1");

            calculate.now += 800;
            // 再次参与计算，刷新活跃时间（末节点仍满足，报警保持进行中）
            calculate.syncBeginCalculate(series("r1", 30), "r1");

            // 距首次计算 1600ms 已超过过期时间，但距刷新仅 800ms
            calculate.now += 800;
            assertEquals(0, calculate.cleanupExpired());
            assertNotNull(calculate.getPreAlarmCopyByTermId("r1"));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 缓存过期被淘汰后，下一次计算应从头开始判定，不产生历史遗留的收尾报警
     */
    @Test
    public void expiredStateEvicted_startsFreshOnNextCalculation() {
        FakeClockCalculate calculate = new FakeClockCalculate("cache-fresh", rule(), new RecordingOutput());
        try {
            calculate.setPreAlarmExpireMillis(1000L);
            calculate.syncBeginCalculate(series("f1", 29, 30), "f1");

            calculate.now += 1500;
            assertEquals(1, calculate.cleanupExpired());
            assertNull(calculate.getPreAlarmCopyByTermId("f1"));

            // 历史状态已失效，25 不满足条件且无 start 状态，不会产生收尾报警
            List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("f1", 25), "f1");
            assertNotNull(alarms);
            assertEquals(0, alarms.size());
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 计算时会按固定间隔自动触发过期清理，无需外部手动调用 cleanupExpired
     */
    @Test
    public void calculate_triggersAutomaticCleanupPeriodically() {
        FakeClockCalculate calculate = new FakeClockCalculate("cache-auto", rule(), new RecordingOutput());
        try {
            calculate.setPreAlarmExpireMillis(1000L);
            calculate.syncBeginCalculate(series("a1", 29, 30), "a1");
            assertNotNull(calculate.getPreAlarmCopyByTermId("a1"));

            // 推进时间越过自动清理间隔（1 分钟）与过期时间（1 秒）
            calculate.now += TimeUnit.MINUTES.toMillis(1) + 1000;
            calculate.syncBeginCalculate(series("a2", 29, 30), "a2");

            assertNull("计算时应自动清理已过期的终端缓存", calculate.getPreAlarmCopyByTermId("a1"));
            assertNotNull(calculate.getPreAlarmCopyByTermId("a2"));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 超过容量上限时淘汰最久未使用的终端缓存
     */
    @Test
    public void overflow_evictsOldestTerm() {
        NodeCalculate calculate = new NodeCalculate("cache-overflow", rule(), new RecordingOutput());
        try {
            calculate.setMaxPreAlarmTerms(2);
            calculate.syncBeginCalculate(series("o1", 29, 30), "o1");
            calculate.syncBeginCalculate(series("o2", 29, 30), "o2");
            calculate.syncBeginCalculate(series("o3", 29, 30), "o3");

            // 超过上限 2 个，淘汰最久未使用的 o1
            assertEquals(1, calculate.cleanupExpired());
            assertNull(calculate.getPreAlarmCopyByTermId("o1"));
            assertNotNull(calculate.getPreAlarmCopyByTermId("o2"));
            assertNotNull(calculate.getPreAlarmCopyByTermId("o3"));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 并发执行计算与清理不应抛出异常，且回调均正常完成
     */
    @Test
    public void concurrentCalculateAndCleanup_doesNotThrow() throws Exception {
        RecordingOutput output = new RecordingOutput();
        final NodeCalculate calculate = new NodeCalculate("cache-concurrent", rule(), output);
        calculate.setPreAlarmExpireMillis(TimeUnit.HOURS.toMillis(1));

        final int threadCount = 8;
        final int iterations = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch startGate = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threadCount; t++) {
                final int worker = t;
                futures.add(pool.submit(() -> {
                    startGate.await();
                    for (int i = 0; i < iterations; i++) {
                        String termId = "cc-" + (worker % 4);
                        List<Node> nodes = series(termId, 30, 31, 25);
                        if (worker == 0) {
                            calculate.cleanupExpired();
                        }
                        calculate.syncBeginCalculate(nodes, termId);
                        calculate.getPreAlarmCopyByTermId(termId);
                        calculate.asyncBeginCalculate(nodes, termId);
                    }
                    return null;
                }));
            }
            startGate.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
            calculate.unregister();
        }
        assertTrue("output errors: " + output.errors, output.errors.isEmpty());
    }
}
