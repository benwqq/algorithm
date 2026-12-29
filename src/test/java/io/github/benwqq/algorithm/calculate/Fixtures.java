package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.BaseData;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.TripleAlarm;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 测试公共夹具，类名不以 Test 开头避免被 Surefire 当作测试类执行
 */
final class Fixtures {

    private Fixtures() {
    }

    /**
     * 测试用原始数据：携带时间与 int 数值（getMatchObj 返回值）
     */
    static class TestBaseData implements BaseData {
        private final LocalDateTime time;
        private final int value;

        TestBaseData(LocalDateTime time, int value) {
            this.time = time;
            this.value = value;
        }

        @Override
        public LocalDateTime getTimeBase() {
            return time;
        }

        @Override
        public String getTimeBaseStr() {
            return time == null ? "" : time.toString();
        }

        @Override
        public Object getMatchObj() {
            return value;
        }
    }

    /**
     * 测试用报警等级：数值达到 threshold 即视为满足条件
     */
    static class TestAlarmLevel implements AlarmLevel {
        private final Integer id;
        private final String name;
        private final int priority;
        private final int threshold;
        private final Long keepTime;

        TestAlarmLevel(Integer id, int priority, int threshold, long keepTime) {
            this.id = id;
            this.name = "level-" + id;
            this.priority = priority;
            this.threshold = threshold;
            this.keepTime = keepTime;
        }

        @Override
        public Integer getId() {
            return id;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public int getPriority() {
            return priority;
        }

        @Override
        public boolean isSatisfied(BaseData baseData) {
            return ((Integer) baseData.getMatchObj()) >= threshold;
        }

        @Override
        public Long getKeepTime() {
            return keepTime;
        }
    }

    /**
     * 测试用判定规则：仅返回外部注入的报警等级列表
     */
    static class TestJudgeRule extends BaseJudgeRuleImpl {
        private List<AlarmLevel> alarmLevels = new ArrayList<>();

        @Override
        public List<AlarmLevel> getAlarmLevels() {
            return alarmLevels;
        }

        @Override
        public void setAlarmLevels(List<AlarmLevel> alarmLevels) {
            this.alarmLevels = alarmLevels;
        }
    }

    /**
     * 记录型输出接口：收集回调产出的报警与异常，并统计调用次数
     */
    static class RecordingOutput implements OutPutInterface {
        final List<TripleAlarm> alarms = new CopyOnWriteArrayList<>();
        final List<Throwable> errors = new CopyOnWriteArrayList<>();
        private final AtomicInteger invocationCount = new AtomicInteger();

        @Override
        public List<TripleAlarm> outputAlarms(List<TripleAlarm> tripleAlarms, JudgeRule judgeRule) {
            invocationCount.incrementAndGet();
            try {
                if (tripleAlarms != null) {
                    alarms.addAll(tripleAlarms);
                }
            } catch (Throwable t) {
                errors.add(t);
            }
            return tripleAlarms;
        }

        int getInvocationCount() {
            return invocationCount.get();
        }
    }

    /**
     * 构造指定时间与数值的单个节点
     */
    static Node node(String termId, LocalDateTime time, int value) {
        Node node = new Node();
        node.setTermId(termId);
        node.setData(new TestBaseData(time, value));
        return node;
    }

    /**
     * 使用固定基准时间构造单个节点
     */
    static Node node(String termId, int value) {
        return node(termId, LocalDateTime.of(2024, 1, 1, 10, 0, 0), value);
    }

    /**
     * 按分钟递增的时间序列构造多个节点，便于模拟连续批次数据
     */
    static List<Node> series(String termId, int... values) {
        List<Node> nodes = new ArrayList<>();
        LocalDateTime base = LocalDateTime.of(2024, 1, 1, 10, 0, 0);
        for (int i = 0; i < values.length; i++) {
            nodes.add(node(termId, base.plusMinutes(i), values[i]));
        }
        return nodes;
    }

    /**
     * 取出节点携带的测试数值
     */
    static Integer value(Node node) {
        return (Integer) node.getData().getMatchObj();
    }
}
