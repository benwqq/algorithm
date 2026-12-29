package io.github.benwqq.algorithm.example;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.BaseData;

/**
 * @Description: 温度大于28度
 * @ClassName: TempUp28
 * @Author: benwq
 * @Date: 2023/7/19 15:28
 * @Version: 1.0
 */
public class TempUp28 implements AlarmLevel {
    @Override
    public Integer getId() {
        return 2;
    }

    @Override
    public String getName() {
        return "冷却塔回水温度大于28度";
    }

    @Override
    public int getPriority() {
        return 0;
    }

    @Override
    public boolean isSatisfied(BaseData baseData) {
        Object matchObj = baseData.getMatchObj();
        Integer t = (Integer) matchObj;
        return t >= 28;
    }

    @Override
    public Long getKeepTime() {
        return 30 * 60L;
    }
}
