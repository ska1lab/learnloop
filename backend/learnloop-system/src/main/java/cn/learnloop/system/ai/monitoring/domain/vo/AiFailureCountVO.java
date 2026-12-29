package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiFailureCountVO {

    private String failureCategory;
    private long count;
}
