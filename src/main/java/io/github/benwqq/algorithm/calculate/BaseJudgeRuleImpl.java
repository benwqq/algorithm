package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.BaseData;
import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.ResultNode;
import io.github.benwqq.algorithm.data.TripleAlarm;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public abstract class BaseJudgeRuleImpl implements JudgeRule {

    /**
     * 校验报警的持续时间是否达到报警等级要求的最短持续时间。
     * 存在任意一条 start -> mid 的持续时间大于 {@link AlarmLevel#getKeepTime()}（单位：秒）时判定满足。
     */
    @Override
    public ResultNode judgeTime(List<TripleAlarm> tripleAlarms) {
        ResultNode resultNode = new ResultNode();
        resultNode.setNode(false);
        if (tripleAlarms == null || tripleAlarms.isEmpty()) {
            return resultNode;
        }
        Map<Integer, List<TripleAlarm>> collect = tripleAlarms.stream()
                .filter(t -> t != null && t.getAlarmLevel() != null)
                .collect(Collectors.groupingBy(t -> t.getAlarmLevel().getId()));
        for (AlarmLevel alarmLevel : getAlarmLevels()) {
            List<TripleAlarm> levelList = collect.get(alarmLevel.getId());
            if (levelList == null) continue;
            Long configKeepTime = alarmLevel.getKeepTime();
            long keepTime = configKeepTime == null ? 0L : configKeepTime;
            long keepTimeMs = keepTime * 1000L; // getKeepTime 单位为秒，转成毫秒参与比较
            for (TripleAlarm tripleAlarm : levelList) {
                if (tripleAlarm == null) continue;
                Node start = tripleAlarm.getStart();
                Node mid = tripleAlarm.getMid();
                if (start == null || mid == null
                        || start.getData() == null || mid.getData() == null) {
                    continue;
                }
                LocalDateTime startTime = start.getData().getTimeBase();
                LocalDateTime midTime = mid.getData().getTimeBase();
                if (startTime == null || midTime == null) {
                    continue;
                }
                long startTimestamp = startTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                long midTimestamp = midTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                if (midTimestamp - startTimestamp > keepTimeMs) {
                    resultNode.setNode(true);
                    resultNode.setMessage(start.getTermId() + " kept "
                            + (midTimestamp - startTimestamp) / 1000 + "s > " + keepTime + "s");
                    return resultNode;
                }
            }
        }
        return resultNode;
    }

    @Override
    public ResultNode judgeStart(TripleAlarm tripleAlarm, AlarmLevel alarmLevel, Node start) {
        ResultNode resultNode = new ResultNode();
        if (start == null || start.getData() == null) return resultNode;
        BaseData data = start.getData();
        boolean satisfied = alarmLevel.isSatisfied(data);
        Object satisfiedObj = data.getMatchObj();
        if (satisfied) {
            resultNode.setNode(true);
            resultNode.setStatus(1);
            resultNode.setMessage(data.getTimeBaseStr() + " " + start.getTermId() + " set start " + satisfiedObj);
        } else {
            resultNode.setNode(false);
            resultNode.setStatus(0);
        }
        return resultNode;
    }

    @Override
    public ResultNode judgeMid(TripleAlarm tripleAlarm, AlarmLevel alarmLevel, Node mid, boolean isLastNode) {
        ResultNode resultNode = new ResultNode();
        if (mid == null || mid.getData() == null) return resultNode;
        BaseData data = mid.getData();
        boolean satisfied = alarmLevel.isSatisfied(data);
        Object satisfiedObj = data.getMatchObj();
        if (satisfied) {
            resultNode.setNode(true);
            resultNode.setStatus(2);
            if (isLastNode) {
                // 批次末尾仍满足条件：保持报警进行中，由下一批数据继续判定
                resultNode.setMessage(data.getTimeBaseStr() + " " + mid.getTermId()
                        + " keep mid at last node " + satisfiedObj);
            } else {
                resultNode.setMessage(data.getTimeBaseStr() + " " + mid.getTermId()
                        + " set mid " + satisfiedObj);
            }
        } else {
            resultNode.setNode(false);
            resultNode.setStatus(0);
            resultNode.setMessage(data.getTimeBaseStr() + " " + mid.getTermId()
                    + " set end " + satisfiedObj);
        }
        return resultNode;
    }

}
