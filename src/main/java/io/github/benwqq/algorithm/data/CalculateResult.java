package io.github.benwqq.algorithm.data;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Setter
@Getter
public class CalculateResult {
    private List<TripleAlarm> tripleAlarms;
    private String result;
}
