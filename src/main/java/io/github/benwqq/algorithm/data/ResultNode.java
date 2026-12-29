package io.github.benwqq.algorithm.data;

import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
public class ResultNode {
    private boolean isNode = false;
    private String message;
    private int status;                            //控制算法中的状态	0:end或没有 1:存在start，不存在mid 2:存在start，mid
}
