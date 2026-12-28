package cn.learnloop.system.ai.qa.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QaConversationDetailVO {

    private QaConversationSummaryVO conversation;
    private List<QaTurnVO> turns;
}
