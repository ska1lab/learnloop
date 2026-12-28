package cn.learnloop.system.ai.qa.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QaConversationStartVO {

    private QaConversationSummaryVO conversation;
    private QaTurnVO turn;
}
