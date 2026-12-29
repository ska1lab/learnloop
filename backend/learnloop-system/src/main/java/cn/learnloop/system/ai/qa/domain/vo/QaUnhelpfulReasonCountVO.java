package cn.learnloop.system.ai.qa.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QaUnhelpfulReasonCountVO {

    private String reasonCode;
    private String label;
    private Long count;
}
