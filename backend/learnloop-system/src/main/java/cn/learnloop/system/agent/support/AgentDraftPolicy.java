package cn.learnloop.system.agent.support;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AgentErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 草案内容规范化与修改标记规则。
 */
@Component
public class AgentDraftPolicy {

    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_INSTRUCTIONS_LENGTH = 5000;

    public record FinalContent(String title, String instructions, boolean modified) {
    }

    public FinalContent validateFinal(String title,
                                      String instructions,
                                      String originalTitle,
                                      String originalInstructions) {
        String normalizedTitle = title == null ? "" : title.strip();
        String normalizedInstructions = instructions == null ? "" : instructions.strip();
        if (normalizedTitle.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务标题不能为空");
        }
        if (normalizedTitle.length() > MAX_TITLE_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务标题不能超过 200 个字符");
        }
        if (normalizedInstructions.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务说明不能为空");
        }
        if (normalizedInstructions.length() > MAX_INSTRUCTIONS_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务说明不能超过 5000 个字符");
        }
        boolean modified = !Objects.equals(normalizedTitle, originalTitle)
                || !Objects.equals(normalizedInstructions, originalInstructions);
        return new FinalContent(normalizedTitle, normalizedInstructions, modified);
    }

    public String validateRequirement(String requirement, int maxLength) {
        String normalized = requirement == null ? "" : requirement.strip();
        if (normalized.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请输入任务要求");
        }
        if (normalized.length() > maxLength) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "任务要求不能超过 " + maxLength + " 个字符");
        }
        return normalized;
    }

    public void requirePending(String status) {
        if (!"PENDING".equals(status)) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT);
        }
    }
}
