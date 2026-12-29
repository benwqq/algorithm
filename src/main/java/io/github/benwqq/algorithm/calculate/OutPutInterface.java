package io.github.benwqq.algorithm.calculate;

import java.util.List;

import io.github.benwqq.algorithm.data.TripleAlarm;

public interface OutPutInterface {
    List<TripleAlarm> outputAlarms(List<TripleAlarm> tripleAlarms, JudgeRule judgeRule);
}
