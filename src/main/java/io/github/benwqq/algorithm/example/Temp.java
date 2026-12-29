package io.github.benwqq.algorithm.example;

import io.github.benwqq.algorithm.data.BaseData;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * @Description: 温度
 * @ClassName: Temp
 * @Author: benwq
 * @Date: 2023/7/19 15:36
 * @Version: 1.0
 */
@Setter
@Getter
public class Temp implements BaseData {

    private LocalDateTime timeBase;
    private int t;

    @Override
    public String getTimeBaseStr() {
        String timeStr = "";
        if (getTimeBase() != null) {
            timeStr = getTimeBase().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        }
        return timeStr;
    }

    @Override
    public Object getMatchObj() {
        return t;
    }
}
