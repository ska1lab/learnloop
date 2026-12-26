package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgeTreeVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * Mobile H5 学生端知识点只读浏览与前置关系查阅服务（Issue #76）。
 */
public interface IMobileKnowledgePointService {

    MobileKnowledgeTreeVO listKnowledgeTree(LoginUser actor,
                                            Long courseId,
                                            String keyword,
                                            HttpRequestMeta meta,
                                            String requestPath);

    MobileKnowledgePointDetailVO getKnowledgePointDetail(LoginUser actor,
                                                         Long courseId,
                                                         Long pointId,
                                                         HttpRequestMeta meta,
                                                         String requestPath);
}
