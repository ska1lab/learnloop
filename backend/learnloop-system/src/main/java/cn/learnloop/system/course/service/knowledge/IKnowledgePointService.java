package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.knowledge.CreateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeQueryBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeVO;
import cn.learnloop.system.course.domain.knowledge.MoveKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointPrerequisitesBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointStatusBO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 课程知识点目录树、前置关系与引用保护服务（Web 教师端，M2.2 T05）。
 */
public interface IKnowledgePointService {

    KnowledgeTreeVO listKnowledgeTree(LoginUser actor,
                                      Long courseId,
                                      KnowledgeTreeQueryBO query,
                                      HttpRequestMeta meta,
                                      String requestPath);

    KnowledgePointDetailVO getKnowledgePointDetail(LoginUser actor,
                                                   Long courseId,
                                                   Long pointId,
                                                   HttpRequestMeta meta,
                                                   String requestPath);

    KnowledgePointDetailVO createKnowledgePoint(LoginUser actor,
                                                Long courseId,
                                                CreateKnowledgePointBO bo,
                                                String idempotencyKey,
                                                HttpRequestMeta meta,
                                                String requestPath);

    KnowledgePointDetailVO updateKnowledgePoint(LoginUser actor,
                                                Long courseId,
                                                Long pointId,
                                                UpdateKnowledgePointBO bo,
                                                HttpRequestMeta meta,
                                                String requestPath);

    KnowledgePointDetailVO moveKnowledgePoint(LoginUser actor,
                                              Long courseId,
                                              Long pointId,
                                              MoveKnowledgePointBO bo,
                                              HttpRequestMeta meta,
                                              String requestPath);

    KnowledgePointDetailVO updatePrerequisites(LoginUser actor,
                                               Long courseId,
                                               Long pointId,
                                               UpdateKnowledgePointPrerequisitesBO bo,
                                               HttpRequestMeta meta,
                                               String requestPath);

    KnowledgePointDetailVO updateStatus(LoginUser actor,
                                        Long courseId,
                                        Long pointId,
                                        UpdateKnowledgePointStatusBO bo,
                                        HttpRequestMeta meta,
                                        String requestPath);

    void deleteKnowledgePoint(LoginUser actor,
                              Long courseId,
                              Long pointId,
                              Integer version,
                              HttpRequestMeta meta,
                              String requestPath);
}
