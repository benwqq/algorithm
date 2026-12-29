package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.ResultNode;
import io.github.benwqq.algorithm.data.TripleAlarm;

import java.util.List;

public interface JudgeRule {
    /**
     * 判定报警起点。
     * 返回的 ResultNode：isNode=true 表示进入进行中（status=1）；isNode=false 表示未开始（status=0）。
     */
    ResultNode judgeStart(TripleAlarm tripleAlarm, AlarmLevel alarmLevel, Node start);

    /**
     * 判定报警持续段。
     * 返回的 ResultNode：isNode=true 表示当前节点仍满足条件，调用方记为 mid（status=2）；
     * isNode=false 表示当前节点不再满足条件，调用方将当前节点记为 end 并结束本次报警（status=0）。
     *
     * @param isLastNode 当前节点是否为本次数据批次的最后一个节点。为 true 且仍满足条件时，
     *                   报警保持进行中（不强制结束），由下一批数据继续判定
     */
    ResultNode judgeMid(TripleAlarm tripleAlarm, AlarmLevel alarmLevel, Node mid, boolean isLastNode);

    /**
     * 校验报警的持续时间是否达到 {@link AlarmLevel#getKeepTime()} 要求（单位：秒）。
     * getKeepTime() 为 null 或 <= 0 表示不要求最短持续时间（存在 start 即满足）；
     * 节点序列计算时会对每条报警调用本方法，自定义实现必须按契约返回非 null 的 {@link ResultNode}。
     */
    ResultNode judgeTime(List<TripleAlarm> tripleAlarms);

    List<AlarmLevel> getAlarmLevels();

    void setAlarmLevels(List<AlarmLevel> alarmLevels);
}
