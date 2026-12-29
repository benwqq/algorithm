package io.github.benwqq.algorithm.data;

import lombok.Getter;
import lombok.Setter;

import java.util.Date;
import java.util.Map;

@Setter
@Getter
public class TripleAlarm implements Cloneable {
    private AlarmLevel alarmLevel;                    //优先级
    private Node start;
    private Node mid;
    private Node end;
    private String termId;
    private String model;                            //是否是用于排班的报警模式
    private Date realStart;                        //专门用于匹配排班的报警
    private Date realEnd;                            //专门用于匹配排班的报警
    private Map<String, String> extendsMap;            //其他用途

    @Override
    public TripleAlarm clone() {
        try {
            return (TripleAlarm) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }
}
