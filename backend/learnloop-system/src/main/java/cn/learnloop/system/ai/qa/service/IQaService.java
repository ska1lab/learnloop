package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.qa.domain.bo.QaAskBO;
import cn.learnloop.system.ai.qa.domain.bo.QaConversationQueryBO;
import cn.learnloop.system.ai.qa.domain.bo.QaCreateConversationBO;
import cn.learnloop.system.ai.qa.domain.bo.QaFeedbackSubmitBO;
import cn.learnloop.system.ai.qa.domain.bo.QaRenameConversationBO;
import cn.learnloop.system.ai.qa.domain.bo.QaRetrievalTestBO;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationStartVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationSummaryVO;
import cn.learnloop.system.ai.qa.domain.vo.QaFeedbackVO;
import cn.learnloop.system.ai.qa.domain.vo.QaRetrievalTestVO;
import cn.learnloop.system.ai.qa.domain.vo.QaTurnVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public interface IQaService {

    PageResult<QaConversationSummaryVO> listConversations(LoginUser actor,
                                                          Long courseId,
                                                          QaConversationQueryBO query,
                                                          HttpRequestMeta meta,
                                                          String requestPath);

    QaConversationStartVO createConversation(LoginUser actor,
                                             Long courseId,
                                             QaCreateConversationBO bo,
                                             String idempotencyKey,
                                             HttpRequestMeta meta,
                                             String requestPath);

    QaConversationDetailVO getConversation(LoginUser actor,
                                           Long courseId,
                                           Long conversationId,
                                           HttpRequestMeta meta,
                                           String requestPath);

    QaConversationSummaryVO renameConversation(LoginUser actor,
                                               Long courseId,
                                               Long conversationId,
                                               QaRenameConversationBO bo,
                                               HttpRequestMeta meta,
                                               String requestPath);

    void deleteConversation(LoginUser actor,
                            Long courseId,
                            Long conversationId,
                            HttpRequestMeta meta,
                            String requestPath);

    QaTurnVO submitTurn(LoginUser actor,
                        Long courseId,
                        Long conversationId,
                        QaAskBO bo,
                        String idempotencyKey,
                        HttpRequestMeta meta,
                        String requestPath);

    QaTurnVO getTurn(LoginUser actor,
                     Long courseId,
                     Long conversationId,
                     Long turnId,
                     HttpRequestMeta meta,
                     String requestPath);

    QaTurnVO cancelTurn(LoginUser actor,
                        Long courseId,
                        Long conversationId,
                        Long turnId,
                        HttpRequestMeta meta,
                        String requestPath);

    QaCitationDetailVO getCitation(LoginUser actor,
                                   Long courseId,
                                   Long conversationId,
                                   Long turnId,
                                   Long citationId,
                                   String expand,
                                   HttpRequestMeta meta,
                                   String requestPath);

    QaRetrievalTestVO runRetrievalTest(LoginUser actor,
                                       Long courseId,
                                       QaRetrievalTestBO bo,
                                       HttpRequestMeta meta,
                                       String requestPath);

    QaFeedbackVO submitFeedback(LoginUser actor,
                                Long courseId,
                                Long conversationId,
                                Long turnId,
                                QaFeedbackSubmitBO bo,
                                HttpRequestMeta meta,
                                String requestPath);

    void withdrawFeedback(LoginUser actor,
                          Long courseId,
                          Long conversationId,
                          Long turnId,
                          HttpRequestMeta meta,
                          String requestPath);
}
