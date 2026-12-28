package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.indexing.domain.bo.RebuildIndexBO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexExcludeResultVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexJobActionVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexOverviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexPreviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagRebuildResultVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 教师端课程 RAG 索引查询、预览、重建、重试、取消、排除与旧版本恢复服务（M3-E06）。
 */
public interface IRagIndexService {

    RagIndexOverviewVO getOverview(LoginUser actor,
                                   Long courseId,
                                   HttpRequestMeta meta,
                                   String requestPath);

    RagIndexPreviewVO getPreview(LoginUser actor,
                                 Long courseId,
                                 Long materialId,
                                 Long versionId,
                                 HttpRequestMeta meta,
                                 String requestPath);

    RagRebuildResultVO rebuild(LoginUser actor,
                               Long courseId,
                               RebuildIndexBO bo,
                               String idempotencyKey,
                               HttpRequestMeta meta,
                               String requestPath);

    RagIndexJobActionVO retryJob(LoginUser actor,
                                 Long courseId,
                                 Long jobId,
                                 HttpRequestMeta meta,
                                 String requestPath);

    RagIndexJobActionVO cancelJob(LoginUser actor,
                                  Long courseId,
                                  Long jobId,
                                  HttpRequestMeta meta,
                                  String requestPath);

    RagIndexExcludeResultVO excludeTarget(LoginUser actor,
                                          Long courseId,
                                          Long targetId,
                                          HttpRequestMeta meta,
                                          String requestPath);

    MaterialUploadResultVO restoreVersion(LoginUser actor,
                                          Long courseId,
                                          Long materialId,
                                          Long versionId,
                                          String idempotencyKey,
                                          HttpRequestMeta meta,
                                          String requestPath);
}
