package io.github.benwqq.algorithm.example;

import io.github.benwqq.algorithm.calculate.JudgeRule;
import io.github.benwqq.algorithm.calculate.OutPutInterface;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.TripleAlarm;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 示例输出回调：打印每条报警的终端号、等级名称及 start/mid/end 对应值
 */
@Slf4j
public class OutPutInterfaceImpl implements OutPutInterface {

    @Override
    public List<TripleAlarm> outputAlarms(List<TripleAlarm> tripleAlarms, JudgeRule judgeRule) {
        for (TripleAlarm alarm : tripleAlarms) {
            String levelName = alarm.getAlarmLevel() == null ? "" : alarm.getAlarmLevel().getName();
            log.info("{}-{}: start={}, mid={}, end={}", alarm.getTermId(), levelName,
                    matchObj(alarm.getStart()), matchObj(alarm.getMid()), matchObj(alarm.getEnd()));
        }
        return tripleAlarms;
    }

    private static Object matchObj(Node node) {
        if (node == null || node.getData() == null) return null;
        return node.getData().getMatchObj();
    }
}
