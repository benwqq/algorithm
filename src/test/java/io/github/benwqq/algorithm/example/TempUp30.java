package io.github.benwqq.algorithm.example;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.BaseData;

/**
 * @Description: 温度大于30度
 * @ClassName: TempUp30
 * @Author: benwq
 * @Date: 2023/7/19 15:29
 * @Version: 1.0
 */
public class TempUp30 implements AlarmLevel {
    @Override
    public Integer getId() {
        return 1;
    }

    @Override
    public String getName() {
        return "冷却塔回水温度大于30度";
    }

    @Override
    public int getPriority() {
        return 1;
    }

    @Override
    public boolean isSatisfied(BaseData baseData) {
        Object matchObj = baseData.getMatchObj();
        Integer t = (Integer) matchObj;
        return t >= 30;
    }

    @Override
    public Long getKeepTime() {
        return 30 * 60L;
    }
}
