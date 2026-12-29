package io.github.benwqq.algorithm.example;

import io.github.benwqq.algorithm.calculate.BaseJudgeRuleImpl;
import io.github.benwqq.algorithm.data.AlarmLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * @Description:
 * @ClassName: TempJudgeImpl
 * @Author: benwq
 * @Date: 2023/7/20 13:39
 * @Version: 1.0
 */
@Setter
@Getter
public class TempJudgeImpl extends BaseJudgeRuleImpl {
    private List<AlarmLevel> alarmLevels;
}
