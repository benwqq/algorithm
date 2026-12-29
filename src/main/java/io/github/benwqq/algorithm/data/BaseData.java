package io.github.benwqq.algorithm.data;

import java.time.LocalDateTime;

/**
 * @Description:
 * @ClassName: BaseData
 * @Author: benwq
 * @Date: 2023/7/19 14:22
 * @Version: 1.0
 */
public interface BaseData {
    /**
     * 获取时间依据
     *
     * @return
     */
    LocalDateTime getTimeBase();

    /**
     * 返回yyyy-MM-dd
     *
     * @return
     */
    String getTimeBaseStr();

    /**
     * 获取对比的值
     *
     * @return
     */
    Object getMatchObj();
}
