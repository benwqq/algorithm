package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.ResultNode;
import io.github.benwqq.algorithm.data.TripleAlarm;
import org.junit.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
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
import static io.github.benwqq.algorithm.calculate.Fixtures.node;
import static io.github.benwqq.algorithm.calculate.Fixtures.series;
import static io.github.benwqq.algorithm.calculate.Fixtures.value;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * NodeCalculate 核心计算流程测试：同步/异步入口、跨批次状态、多等级与并发安全
 */
public class NodeCalculateTest {

    /**
     * 单批次内完整的 开始(30) -> 中间(32) -> 结束(25) 报警，应产出 1 条报警
     */
    @Test
    public void sync_startMidEnd_singleAlarm() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("sync-single", rule, new RecordingOutput());

        List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("t1", 30, 32, 25), "t1");
        assertNotNull(alarms);
        assertEquals(1, alarms.size());
        TripleAlarm alarm = alarms.get(0);
        assertEquals(Integer.valueOf(30), value(alarm.getStart()));
        assertEquals(Integer.valueOf(32), value(alarm.getMid()));
        assertEquals(Integer.valueOf(25), value(alarm.getEnd()));
    }

    /**
     * 跨批次状态保持：第一批报警未结束（无 end），第二批的不满足节点作为 end 收尾
     */
    @Test
    public void sync_stateKeptAcrossBatches() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("sync-cross-batch", rule, new RecordingOutput());

        // 第一批：报警未结束（没有 end 节点）
        List<TripleAlarm> first = calculate.syncBeginCalculate(series("t2", 29, 30), "t2");
        assertNotNull(first);
        assertEquals(1, first.size());
        TripleAlarm open = first.get(0);
        assertEquals(Integer.valueOf(29), value(open.getStart()));
        assertEquals(Integer.valueOf(30), value(open.getMid()));
        assertNull(open.getEnd());

        // 第二批：承接上一批的状态，25 不满足条件，作为 end 收尾
        List<TripleAlarm> second = calculate.syncBeginCalculate(series("t2", 25), "t2");
        assertNotNull(second);
        assertEquals(1, second.size());
        TripleAlarm finished = second.get(0);
        assertEquals(Integer.valueOf(29), value(finished.getStart()));
        assertEquals(Integer.valueOf(30), value(finished.getMid()));
        assertEquals(Integer.valueOf(25), value(finished.getEnd()));
    }

    /**
     * 首尾相连场景：一段报警结束后，结束节点回退参与下一段的起点判断
     */
    @Test
    public void sync_linkedAlarmReusesEndNode() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("sync-linked", rule, new RecordingOutput());

        // 首尾相连：第一段 30->31->25 结束后，25 回退复用作为下一段起点判断，不满足则继续后移
        List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("t3", 30, 31, 25, 29, 30, 24), "t3");
        assertNotNull(alarms);
        assertEquals(2, alarms.size());

        TripleAlarm first = alarms.get(0);
        assertEquals(Integer.valueOf(30), value(first.getStart()));
        assertEquals(Integer.valueOf(31), value(first.getMid()));
        assertEquals(Integer.valueOf(25), value(first.getEnd()));

        TripleAlarm second = alarms.get(1);
        assertEquals(Integer.valueOf(29), value(second.getStart()));
        assertEquals(Integer.valueOf(30), value(second.getMid()));
        assertEquals(Integer.valueOf(24), value(second.getEnd()));
    }

    /**
     * 多个报警等级的回退偏移不同，验证索引不会越界且产出报警数量正确（预期 4 条）
     */
    @Test
    public void sync_multipleLevelsWithDifferentOffsets_noIndexError() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level28 = new TestAlarmLevel(2, 0, 28, 0L);
        TestAlarmLevel level30 = new TestAlarmLevel(1, 1, 30, 0L);
        rule.setAlarmLevels(Arrays.asList(level28, level30));
        NodeCalculate calculate = new NodeCalculate("sync-multi-level", rule, new RecordingOutput());

        // 两个等级的回退偏移不同，验证索引不会越界、结果数量正确
        List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("t4", 30, 31, 25, 35, 36, 29), "t4");
        assertNotNull(alarms);
        assertEquals(4, alarms.size());
    }

    /**
     * 非法输入（null / 空列表 / 空 termId）应返回 null 且不抛异常
     */
    @Test
    public void sync_invalidInput_returnsEmptyListWithoutException() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("sync-invalid", rule, new RecordingOutput());

        assertTrue(calculate.syncBeginCalculate(null, "t5").isEmpty());
        assertTrue(calculate.syncBeginCalculate(new ArrayList<>(), "t5").isEmpty());
        assertTrue(calculate.syncBeginCalculate(series("t5", 30), null).isEmpty());
        assertTrue(calculate.syncBeginCalculate(series("t5", 30), "").isEmpty());
        // 异步入口对同样的非法输入也不抛异常
        calculate.asyncBeginCalculate(null, "t5");
        calculate.asyncBeginCalculate(series("t5", 30), null);
    }

    /**
     * clearByTermId 清除缓存状态后，后续不满足条件的节点不会再触发收尾报警
     */
    @Test
    public void clearByTermId_removesKeptState() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("clear-state", rule, new RecordingOutput());

        calculate.syncBeginCalculate(series("t6", 29, 30), "t6");
        assertNotNull(calculate.getPreAlarmCopyByTermId("t6"));

        calculate.clearByTermId("t6");
        assertNull(calculate.getPreAlarmCopyByTermId("t6"));

        List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("t6", 25), "t6");
        assertEquals(0, alarms.size());
    }

    /**
     * 计算线程按 priority 升序对报警等级排序，且排序在副本上进行
     */
    @Test
    @SuppressWarnings("unchecked")
    public void thread_sortsAlarmLevelsByPriority() throws Exception {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel levelA = new TestAlarmLevel(1, 5, 28, 60L);
        TestAlarmLevel levelB = new TestAlarmLevel(2, 1, 30, 60L);
        TestAlarmLevel levelC = new TestAlarmLevel(3, 3, 29, 60L);
        // 故意使用不可变列表，验证排序在副本上进行，不会抛 UnsupportedOperationException
        rule.setAlarmLevels(Collections.unmodifiableList(Arrays.asList(levelA, levelB, levelC)));

        RecordingOutput output = new RecordingOutput();
        NodeCalculate calculate = new NodeCalculate("sort-check", rule, output);

        NodeCalculate.NodeCalculateThread thread =
                calculate.new NodeCalculateThread(rule, output, series("t7", 31), "t7");
        Field field = NodeCalculate.NodeCalculateThread.class.getDeclaredField("alarmLevels");
        field.setAccessible(true);
        List<AlarmLevel> sorted = (List<AlarmLevel>) field.get(thread);

        assertEquals(Arrays.asList(levelB, levelC, levelA), sorted);

        // 排序后的副本能被正常计算
        assertNotNull(calculate.syncBeginCalculate(series("t7", 31), "t7"));
    }

    /**
     * 非首尾相连模式（linked=false）：单批次内完整报警路径与默认模式一致
     */
    @Test
    public void nonLinked_sync_startMidEnd_singleAlarm() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("nonlinked-single", rule, new RecordingOutput(), false);

        List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("n1", 30, 32, 25), "n1");
        assertNotNull(alarms);
        assertEquals(1, alarms.size());
        TripleAlarm alarm = alarms.get(0);
        assertEquals(Integer.valueOf(30), value(alarm.getStart()));
        assertEquals(Integer.valueOf(32), value(alarm.getMid()));
        assertEquals(Integer.valueOf(25), value(alarm.getEnd()));
    }

    /**
     * 非首尾相连模式（linked=false）：跨批次状态同样保持
     */
    @Test
    public void nonLinked_sync_stateKeptAcrossBatches() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("nonlinked-cross-batch", rule, new RecordingOutput(), false);

        List<TripleAlarm> first = calculate.syncBeginCalculate(series("n2", 29, 30), "n2");
        assertNotNull(first);
        assertEquals(1, first.size());
        assertNull(first.get(0).getEnd());

        List<TripleAlarm> second = calculate.syncBeginCalculate(series("n2", 25), "n2");
        assertNotNull(second);
        assertEquals(1, second.size());
        TripleAlarm finished = second.get(0);
        assertEquals(Integer.valueOf(29), value(finished.getStart()));
        assertEquals(Integer.valueOf(30), value(finished.getMid()));
        assertEquals(Integer.valueOf(25), value(finished.getEnd()));
    }

    /**
     * 非首尾相连模式（linked=false）：非法输入应返回 null 且不抛异常
     */
    @Test
    public void nonLinked_sync_invalidInput_returnsEmptyListWithoutException() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("nonlinked-invalid", rule, new RecordingOutput(), false);

        assertTrue(calculate.syncBeginCalculate(null, "n3").isEmpty());
        assertTrue(calculate.syncBeginCalculate(new ArrayList<>(), "n3").isEmpty());
        assertTrue(calculate.syncBeginCalculate(series("n3", 30), null).isEmpty());
        assertTrue(calculate.syncBeginCalculate(series("n3", 30), "").isEmpty());
    }

    /**
     * 并发调用 sync/async 时不应造成状态损坏或抛出并发异常，
     * 且输出回调无错误记录、调用次数不低于 sync 调用次数
     */
    @Test
    public void concurrentSyncAndAsync_doesNotCorruptState() throws Exception {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 0L);
        rule.setAlarmLevels(Collections.singletonList(level));
        RecordingOutput output = new RecordingOutput();
        final NodeCalculate calculate = new NodeCalculate("concurrent", rule, output);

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
                        String termId = "c-" + (worker % 4);
                        List<io.github.benwqq.algorithm.data.Node> nodes = series(termId, 30, 31, 25);
                        calculate.syncBeginCalculate(nodes, termId);
                        calculate.asyncBeginCalculate(nodes, termId);
                    }
                    return null;
                }));
            }
            startGate.countDown();
            for (Future<?> future : futures) {
                // 若并发下出现 ConcurrentModificationException / IndexOutOfBoundsException 等会在此抛出
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        }

        assertTrue("output errors: " + output.errors, output.errors.isEmpty());
        // 每次 sync 调用都会触发一次回调
        assertTrue(output.getInvocationCount() >= threadCount * iterations);
    }

    /**
     * keepTime 未达到时报警不输出；达到后正常输出
     */
    @Test
    public void keepTime_notReached_alarmFilteredOut() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 120L); // 120 秒
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("keep-time-filter", rule, new RecordingOutput());
        try {
            // start 10:00 -> mid 10:02 恰好 120 秒，不满足“大于 120 秒”
            List<TripleAlarm> dropped = calculate.syncBeginCalculate(series("k1", 30, 31, 32, 25), "k1");
            assertNotNull(dropped);
            assertEquals(0, dropped.size());
            // 报警已结束且未达标不输出，缓存应随之清空
            assertNull(calculate.getPreAlarmCopyByTermId("k1"));

            // start 10:00 -> mid 10:03 共 180 秒，满足超过 120 秒
            List<TripleAlarm> kept = calculate.syncBeginCalculate(series("k2", 30, 31, 32, 33, 25), "k2");
            assertNotNull(kept);
            assertEquals(1, kept.size());
            assertEquals(Integer.valueOf(25), value(kept.get(0).getEnd()));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 未达到 keepTime 的进行中报警不输出，但仍缓存以继续累计持续时间（同 termId 跨批次）
     */
    @Test
    public void keepTime_ongoingNotQualified_hiddenButCached() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 120L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("keep-time-ongoing", rule, new RecordingOutput());
        try {
            LocalDateTime base = LocalDateTime.of(2024, 1, 1, 10, 0);
            // 第一批：进行中且仅持续 60 秒，不输出但保留状态
            List<Node> batch1 = Arrays.asList(node("k3", base, 30), node("k3", base.plusMinutes(1), 31));
            List<TripleAlarm> hidden = calculate.syncBeginCalculate(batch1, "k3");
            assertNotNull(hidden);
            assertEquals(0, hidden.size());
            assertNotNull("未达标的进行中报警仍应缓存", calculate.getPreAlarmCopyByTermId("k3"));

            // 第二批：承接上一批的 start/mid，持续 180 秒后输出（start 来自第一批）
            List<TripleAlarm> shown = calculate.syncBeginCalculate(
                    Collections.singletonList(node("k3", base.plusMinutes(3), 32)), "k3");
            assertNotNull(shown);
            assertEquals(1, shown.size());
            TripleAlarm ongoing = shown.get(0);
            assertEquals(Integer.valueOf(30), value(ongoing.getStart()));
            assertEquals(Integer.valueOf(32), value(ongoing.getMid()));
            assertNull(ongoing.getEnd());

            // 第三批：不满足条件收尾，持续时长已达标，输出完整报警并清空缓存
            List<TripleAlarm> finished = calculate.syncBeginCalculate(
                    Collections.singletonList(node("k3", base.plusMinutes(4), 25)), "k3");
            assertNotNull(finished);
            assertEquals(1, finished.size());
            assertEquals(Integer.valueOf(25), value(finished.get(0).getEnd()));
            assertNull(calculate.getPreAlarmCopyByTermId("k3"));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * keepTime 为 0 表示不要求最短持续时间：只有 start 与 end、没有 mid 的报警也应输出
     */
    @Test
    public void keepTime_zero_acceptsAlarmWithoutMid() {
        TestJudgeRule rule = new TestJudgeRule();
        rule.setAlarmLevels(Collections.singletonList(new TestAlarmLevel(2, 0, 28, 0L)));
        NodeCalculate calculate = new NodeCalculate("keep-time-zero-nomid", rule, new RecordingOutput());
        try {
            // 30 满足条件作为 start，紧接着 25 不满足作为 end，全程没有 mid
            List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("k5", 30, 25), "k5");
            assertNotNull(alarms);
            assertEquals(1, alarms.size());
            assertEquals(Integer.valueOf(30), value(alarms.get(0).getStart()));
            assertNull(alarms.get(0).getMid());
            assertEquals(Integer.valueOf(25), value(alarms.get(0).getEnd()));
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 自定义 JudgeRule.judgeTime 返回 null 时按未达标处理，不抛异常
     */
    @Test
    public void judgeTime_returnsNull_treatedAsNotQualified() {
        TestJudgeRule rule = new TestJudgeRule() {
            @Override
            public ResultNode judgeTime(List<TripleAlarm> tripleAlarms) {
                return null;
            }
        };
        rule.setAlarmLevels(Collections.singletonList(new TestAlarmLevel(2, 0, 28, 0L)));
        NodeCalculate calculate = new NodeCalculate("judge-time-null", rule, new RecordingOutput());
        try {
            List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("jn", 30, 31, 25), "jn");
            assertNotNull(alarms);
            assertTrue(alarms.isEmpty());
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 回调返回 null 时，sync 统一返回空列表而不是 null
     */
    @Test
    public void sync_callbackReturnsNull_returnsEmptyList() {
        TestJudgeRule rule = new TestJudgeRule();
        rule.setAlarmLevels(Collections.singletonList(new TestAlarmLevel(2, 0, 28, 0L)));
        NodeCalculate calculate = new NodeCalculate("contract-null-callback", rule,
                (alarms, judgeRule) -> null);
        try {
            List<TripleAlarm> result = calculate.syncBeginCalculate(series("cn", 30, 31, 25), "cn");
            assertNotNull(result);
            assertTrue(result.isEmpty());
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 回调抛出异常时，sync 与 async 行为一致：捕获并记录日志，不向调用方抛出，返回空列表
     */
    @Test
    public void sync_callbackThrows_returnsEmptyList() {
        TestJudgeRule rule = new TestJudgeRule();
        rule.setAlarmLevels(Collections.singletonList(new TestAlarmLevel(2, 0, 28, 0L)));
        NodeCalculate calculate = new NodeCalculate("contract-throw", rule, (alarms, judgeRule) -> {
            throw new IllegalStateException("callback failure");
        });
        try {
            List<TripleAlarm> result = calculate.syncBeginCalculate(series("ct", 30, 31, 25), "ct");
            assertNotNull(result);
            assertTrue(result.isEmpty());

            // 异常不会破坏后续计算
            calculate.asyncBeginCalculate(series("ct", 30, 31, 25), "ct");
        } finally {
            calculate.unregister();
        }
    }

    /**
     * 未设置 judgeRule / outputInterface 时计算入口应抛出 IllegalStateException，配置后可正常工作
     */
    @Test
    public void calculate_withoutRuleOrOutput_throwsIllegalStateException() {
        NodeCalculate calculate = new NodeCalculate("contract-unconfigured");
        try {
            try {
                calculate.syncBeginCalculate(series("cu", 30), "cu");
                fail("未配置 judgeRule/outputInterface 应抛出 IllegalStateException");
            } catch (IllegalStateException expected) {
                // expected
            }
            TestJudgeRule rule = new TestJudgeRule();
            rule.setAlarmLevels(Collections.singletonList(new TestAlarmLevel(2, 0, 28, 0L)));
            calculate.setJudgeRule(rule);
            calculate.setOutputInterface(new RecordingOutput());

            List<TripleAlarm> alarms = calculate.syncBeginCalculate(series("cu", 30, 31, 25), "cu");
            assertEquals(1, alarms.size());
        } finally {
            calculate.unregister();
        }
    }
}
