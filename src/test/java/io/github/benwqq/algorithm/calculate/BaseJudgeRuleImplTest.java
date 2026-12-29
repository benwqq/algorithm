package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.ResultNode;
import io.github.benwqq.algorithm.data.TripleAlarm;
import org.junit.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static io.github.benwqq.algorithm.calculate.Fixtures.TestAlarmLevel;
import static io.github.benwqq.algorithm.calculate.Fixtures.TestJudgeRule;
import static io.github.benwqq.algorithm.calculate.Fixtures.node;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * BaseJudgeRuleImpl 判定逻辑测试：覆盖开始/中间/结束判定以及时长判定
 */
public class BaseJudgeRuleImplTest {

    private static final LocalDateTime START = LocalDateTime.of(2024, 1, 1, 10, 0, 0);

    /**
     * 验证 keepTime 单位为秒：报警持续时间大于 keepTime 时判定通过，小于则不通过
     */
    @Test
    public void judgeTime_keepTimeUnitIsSeconds() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L); // 60 秒
        rule.setAlarmLevels(Collections.singletonList(level));

        // 90 秒 > 60 秒 -> 满足
        TripleAlarm longAlarm = new TripleAlarm();
        longAlarm.setTermId("t1");
        longAlarm.setAlarmLevel(level);
        longAlarm.setStart(node("t1", START, 30));
        longAlarm.setMid(node("t1", START.plusSeconds(90), 30));
        ResultNode satisfied = rule.judgeTime(Collections.singletonList(longAlarm));
        assertTrue(satisfied.isNode());

        // 30 秒 < 60 秒 -> 不满足
        TripleAlarm shortAlarm = new TripleAlarm();
        shortAlarm.setTermId("t1");
        shortAlarm.setAlarmLevel(level);
        shortAlarm.setStart(node("t1", START, 30));
        shortAlarm.setMid(node("t1", START.plusSeconds(30), 30));
        ResultNode notSatisfied = rule.judgeTime(Collections.singletonList(shortAlarm));
        assertFalse(notSatisfied.isNode());
    }

    /**
     * 传入的报警中只包含 level2，而规则同时配置了 level1/level2 时，
     * level1 分组为空，应返回 false 而不应抛出 NPE
     */
    @Test
    public void judgeTime_noAlarmOfLevel_returnsFalseWithoutNpe() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level1 = new TestAlarmLevel(1, 0, 28, 60L);
        TestAlarmLevel level2 = new TestAlarmLevel(2, 1, 30, 60L);
        rule.setAlarmLevels(Arrays.asList(level1, level2));

        // 只有 level2 的报警，level1 没有对应的分组（修复前 collect.get 返回 null 会 NPE）
        TripleAlarm alarm = new TripleAlarm();
        alarm.setTermId("t1");
        alarm.setAlarmLevel(level2);
        alarm.setStart(node("t1", START, 31));
        alarm.setMid(node("t1", START.plusSeconds(120), 31));

        ResultNode result = rule.judgeTime(Collections.singletonList(alarm));
        assertTrue(result.isNode());
    }

    /**
     * 输入为 null 或空列表时，judgeTime 应安全返回 false 且不抛异常
     */
    @Test
    public void judgeTime_emptyOrNullInput_returnsFalseWithoutException() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L);
        rule.setAlarmLevels(Collections.singletonList(level));

        assertFalse(rule.judgeTime(null).isNode());
        assertFalse(rule.judgeTime(Collections.<TripleAlarm>emptyList()).isNode());
    }

    /**
     * judgeMid：当前节点不满足条件时应将报警标记为结束（status=0），
     * 且 message 不再硬编码为 "speed" 相关文案
     */
    @Test
    public void judgeMid_notSatisfied_marksEnd() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L);
        TripleAlarm alarm = new TripleAlarm();
        alarm.setAlarmLevel(level);

        ResultNode result = rule.judgeMid(alarm, level, node("t1", START, 20), false);
        assertFalse(result.isNode());
        assertEquals(0, result.getStatus());
        assertTrue(result.getMessage().contains("set end"));
        // 修复前 message 硬编码为 "set end speed..."
        assertFalse(result.getMessage().contains("speed"));
    }

    /**
     * judgeMid：末节点仍满足条件时报警保持开启（status=2），message 应提示 last node
     */
    @Test
    public void judgeMid_lastNodeStillSatisfied_keepsAlarmOpen() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L);
        TripleAlarm alarm = new TripleAlarm();
        alarm.setAlarmLevel(level);

        ResultNode result = rule.judgeMid(alarm, level, node("t1", START, 30), true);
        assertTrue(result.isNode());
        assertEquals(2, result.getStatus());
        assertTrue(result.getMessage().contains("last node"));
    }

    /**
     * judgeMid：中间节点满足条件时状态为进行中（status=2），message 应提示 set mid
     */
    @Test
    public void judgeMid_satisfied_midStatus() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L);

        ResultNode result = rule.judgeMid(new TripleAlarm(), level, node("t1", START, 30), false);
        assertTrue(result.isNode());
        assertEquals(2, result.getStatus());
        assertTrue(result.getMessage().contains("set mid"));
    }

    /**
     * judgeStart：节点满足阈值时开始报警（status=1），不满足时不开始（status=0）
     */
    @Test
    public void judgeStart_satisfiedAndNotSatisfied() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L);

        ResultNode satisfied = rule.judgeStart(new TripleAlarm(), level, node("t1", START, 28));
        assertTrue(satisfied.isNode());
        assertEquals(1, satisfied.getStatus());

        ResultNode notSatisfied = rule.judgeStart(new TripleAlarm(), level, node("t1", START, 27));
        assertFalse(notSatisfied.isNode());
        assertEquals(0, notSatisfied.getStatus());
    }

    /**
     * judgeTime：多个报警中只要有一个满足 keepTime 条件，整体即判定为通过
     */
    @Test
    public void judgeTime_multipleAlarms_returnsTrueWhenAnySatisfies() {
        TestJudgeRule rule = new TestJudgeRule();
        TestAlarmLevel level = new TestAlarmLevel(1, 0, 28, 60L);
        rule.setAlarmLevels(Collections.singletonList(level));

        TripleAlarm shortAlarm = new TripleAlarm();
        shortAlarm.setAlarmLevel(level);
        shortAlarm.setStart(node("t1", START, 30));
        shortAlarm.setMid(node("t1", START.plusSeconds(10), 30));

        TripleAlarm longAlarm = new TripleAlarm();
        longAlarm.setAlarmLevel(level);
        longAlarm.setStart(node("t1", START, 30));
        longAlarm.setMid(node("t1", START.plusSeconds(300), 30));

        List<TripleAlarm> alarms = Arrays.asList(shortAlarm, longAlarm);
        assertTrue(rule.judgeTime(alarms).isNode());
    }

    /**
     * keepTime 为 0 或 null 表示不要求最短持续时间：无 mid 节点、或持续 0 秒均应判定满足
     */
    @Test
    public void judgeTime_noMinimumDuration_acceptsAlarmWithoutMid() {
        TestAlarmLevel zeroKeepTime = new TestAlarmLevel(1, 0, 28, 0L);
        TestAlarmLevel nullKeepTime = new TestAlarmLevel(2, 1, 28, 60L) {
            @Override
            public Long getKeepTime() {
                return null;
            }
        };
        TestJudgeRule rule = new TestJudgeRule();
        rule.setAlarmLevels(Arrays.asList(zeroKeepTime, nullKeepTime));

        // keepTime=0，只有 start 没有 mid：不限制最短时长，应满足
        TripleAlarm startOnly = new TripleAlarm();
        startOnly.setTermId("t1");
        startOnly.setAlarmLevel(zeroKeepTime);
        startOnly.setStart(node("t1", START, 30));
        assertTrue(rule.judgeTime(Collections.singletonList(startOnly)).isNode());

        // keepTime=0，mid 与 start 时间相同（持续 0 秒）：应满足
        TripleAlarm sameTime = new TripleAlarm();
        sameTime.setTermId("t1");
        sameTime.setAlarmLevel(zeroKeepTime);
        sameTime.setStart(node("t1", START, 30));
        sameTime.setMid(node("t1", START, 30));
        assertTrue(rule.judgeTime(Collections.singletonList(sameTime)).isNode());

        // keepTime=null 视为不要求最短持续时间：无 mid 也应满足
        TripleAlarm nullKeep = new TripleAlarm();
        nullKeep.setTermId("t1");
        nullKeep.setAlarmLevel(nullKeepTime);
        nullKeep.setStart(node("t1", START, 30));
        assertTrue(rule.judgeTime(Collections.singletonList(nullKeep)).isNode());
    }
}
