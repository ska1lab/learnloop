package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiRuntimeAlertVO {

    private String severity;
    private String code;
    private String message;
    private String recommendation;
}
