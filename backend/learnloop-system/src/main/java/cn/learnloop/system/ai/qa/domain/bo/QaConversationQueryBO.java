package cn.learnloop.system.ai.qa.domain.bo;

import lombok.Data;

@Data
public class QaConversationQueryBO {

    private String keyword;
    private Integer pageNo;
    private Integer pageSize;
}
