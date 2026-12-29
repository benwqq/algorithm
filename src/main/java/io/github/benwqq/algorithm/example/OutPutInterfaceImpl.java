package io.github.benwqq.algorithm.example;

import java.util.List;

import io.github.benwqq.algorithm.calculate.JudgeRule;
import io.github.benwqq.algorithm.data.TripleAlarm;
import io.github.benwqq.algorithm.calculate.OutPutInterface;

public class OutPutInterfaceImpl implements OutPutInterface {

    @Override
    public List<TripleAlarm> outputAlarms(List<TripleAlarm> tripleAlarms, JudgeRule judgeRule) {
        for (TripleAlarm temp : tripleAlarms) {
            Object startObj = "null";
            if (temp.getStart() != null && temp.getStart().getData() != null
                    && temp.getStart().getData().getMatchObj() != null)
                startObj = temp.getStart().getData().getMatchObj();
            Object midObj = "null";
            if (temp.getMid() != null && temp.getMid().getData() != null
                    && temp.getMid().getData().getMatchObj() != null)
                midObj = temp.getMid().getData().getMatchObj();
            Object endObj = "null";
            if (temp.getEnd() != null && temp.getEnd().getData() != null
                    && temp.getEnd().getData().getMatchObj() != null)
                endObj = temp.getEnd().getData().getMatchObj();
//            System.out.println(temp.getTermId() + "-" + temp.getAlarmLevel().getName() + ":{start:" + startObj
//                    + "℃,mid:" + midObj + "℃s,end:" + endObj + "℃}");
        }
        return tripleAlarms;
    }

}
