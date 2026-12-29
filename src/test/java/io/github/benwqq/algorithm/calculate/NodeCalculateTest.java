package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.TripleAlarm;
import org.junit.Test;

import java.lang.reflect.Field;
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
import static io.github.benwqq.algorithm.calculate.Fixtures.series;
import static io.github.benwqq.algorithm.calculate.Fixtures.value;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
        TestAlarmLevel level28 = new TestAlarmLevel(2, 0, 28, 1800L);
        TestAlarmLevel level30 = new TestAlarmLevel(1, 1, 30, 1800L);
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
    public void sync_invalidInput_returnsNullWithoutException() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("sync-invalid", rule, new RecordingOutput());

        assertNull(calculate.syncBeginCalculate(null, "t5"));
        assertNull(calculate.syncBeginCalculate(new ArrayList<>(), "t5"));
        assertNull(calculate.syncBeginCalculate(series("t5", 30), null));
        assertNull(calculate.syncBeginCalculate(series("t5", 30), ""));
    }

    /**
     * clearByTermId 清除缓存状态后，后续不满足条件的节点不会再触发收尾报警
     */
    @Test
    public void clearByTermId_removesKeptState() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
    public void nonLinked_sync_invalidInput_returnsNullWithoutException() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
        rule.setAlarmLevels(Collections.singletonList(level));
        NodeCalculate calculate = new NodeCalculate("nonlinked-invalid", rule, new RecordingOutput(), false);

        assertNull(calculate.syncBeginCalculate(null, "n3"));
        assertNull(calculate.syncBeginCalculate(new ArrayList<>(), "n3"));
        assertNull(calculate.syncBeginCalculate(series("n3", 30), null));
        assertNull(calculate.syncBeginCalculate(series("n3", 30), ""));
    }

    /**
     * 并发调用 sync/async 时不应造成状态损坏或抛出并发异常，
     * 且输出回调无错误记录、调用次数不低于 sync 调用次数
     */
    @Test
    public void concurrentSyncAndAsync_doesNotCorruptState() throws Exception {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(2, 0, 28, 1800L);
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
}
