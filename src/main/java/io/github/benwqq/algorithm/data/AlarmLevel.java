package io.github.benwqq.algorithm.data;

/**
 * @Description: 报警等级
 * @ClassName: AlarmLevel
 * @Author: benwq
 * @Date: 2023/7/19 15:21
 * @Version: 1.0
 */
public interface AlarmLevel {
    Integer getId();

    /**
     * 返回报警名称
     *
     * @return
     */
    String getName();

    /**
     * 返回优先级
     *
     * @return
     */
    int getPriority();

    /**
     * 满足条件
     *
     * @return
     */
    boolean isSatisfied(BaseData baseData);

    /**
     * 获取最短持续时间（单位秒）
     *
     * @return
     */
    Long getKeepTime();
}
