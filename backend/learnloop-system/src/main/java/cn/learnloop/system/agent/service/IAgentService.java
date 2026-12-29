package cn.learnloop.system.agent.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.domain.bo.AgentDraftConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentTaskGenerateBO;
import cn.learnloop.system.agent.domain.vo.AgentDraftDecisionVO;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * M4 师生智能体应用服务（MVP-01 教师任务生成与人工确认）。
 */
public interface IAgentService {

    AgentDraftVO generateTaskDraft(LoginUser actor,
                                   Long courseId,
                                   AgentTaskGenerateBO bo,
                                   HttpRequestMeta meta,
                                   String requestPath);

    AgentDraftDecisionVO confirmDraft(LoginUser actor,
                                      Long courseId,
                                      Long draftId,
                                      AgentDraftConfirmBO bo,
                                      HttpRequestMeta meta,
                                      String requestPath);

    AgentDraftDecisionVO rejectDraft(LoginUser actor,
                                     Long courseId,
                                     Long draftId,
                                     HttpRequestMeta meta,
                                     String requestPath);

    AgentDraftVO regenerateTaskDraft(LoginUser actor,
                                     Long courseId,
                                     Long draftId,
                                     HttpRequestMeta meta,
                                     String requestPath);
}
