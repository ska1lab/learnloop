package cn.learnloop.system.agent.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackGenerateBO;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.agent.domain.vo.AgentFeedbackDecisionVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * M4 MVP-02 教师单份作业反馈助手应用服务。
 */
public interface IAgentFeedbackService {

    AgentDraftVO generateFeedbackDraft(LoginUser actor,
                                       Long courseId,
                                       AgentFeedbackGenerateBO bo,
                                       HttpRequestMeta meta,
                                       String requestPath);

    AgentFeedbackDecisionVO confirmFeedbackDraft(LoginUser actor,
                                                 Long courseId,
                                                 Long draftId,
                                                 AgentFeedbackConfirmBO bo,
                                                 HttpRequestMeta meta,
                                                 String requestPath);

    AgentFeedbackDecisionVO rejectFeedbackDraft(LoginUser actor,
                                                Long courseId,
                                                Long draftId,
                                                HttpRequestMeta meta,
                                                String requestPath);

    AgentDraftVO regenerateFeedbackDraft(LoginUser actor,
                                         Long courseId,
                                         Long draftId,
                                         HttpRequestMeta meta,
                                         String requestPath);
}
