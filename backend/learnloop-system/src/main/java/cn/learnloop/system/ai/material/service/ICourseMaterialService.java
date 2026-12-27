package cn.learnloop.system.ai.material.service;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.material.domain.bo.MaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.bo.MaterialUpdateBO;
import cn.learnloop.system.ai.material.domain.vo.MaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialListItemVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialQuotaVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Web 教师端课程资料管理、私有原件与授权查阅服务（M3-E03）。
 */
public interface ICourseMaterialService {

    PageResult<MaterialListItemVO> pageMaterials(LoginUser actor,
                                                 Long courseId,
                                                 MaterialPageQueryBO query,
                                                 HttpRequestMeta meta,
                                                 String requestPath);

    MaterialQuotaVO getQuota(LoginUser actor,
                             Long courseId,
                             HttpRequestMeta meta,
                             String requestPath);

    MaterialDetailVO getMaterialDetail(LoginUser actor,
                                       Long courseId,
                                       Long materialId,
                                       HttpRequestMeta meta,
                                       String requestPath);

    MaterialUploadResultVO uploadMaterial(LoginUser actor,
                                          Long courseId,
                                          String name,
                                          String description,
                                          String category,
                                          List<Long> knowledgePointIds,
                                          MultipartFile file,
                                          String idempotencyKey,
                                          HttpRequestMeta meta,
                                          String requestPath);

    MaterialDetailVO updateMaterial(LoginUser actor,
                                    Long courseId,
                                    Long materialId,
                                    MaterialUpdateBO bo,
                                    HttpRequestMeta meta,
                                    String requestPath);

    MaterialUploadResultVO replaceMaterial(LoginUser actor,
                                           Long courseId,
                                           Long materialId,
                                           Integer expectedVersion,
                                           MultipartFile file,
                                           String idempotencyKey,
                                           HttpRequestMeta meta,
                                           String requestPath);

    MaterialDetailVO confirmHiddenContent(LoginUser actor,
                                          Long courseId,
                                          Long materialId,
                                          Long versionId,
                                          HttpRequestMeta meta,
                                          String requestPath);

    MaterialDetailVO deleteMaterial(LoginUser actor,
                                    Long courseId,
                                    Long materialId,
                                    Integer expectedVersion,
                                    HttpRequestMeta meta,
                                    String requestPath);

    MaterialDetailVO restoreMaterial(LoginUser actor,
                                     Long courseId,
                                     Long materialId,
                                     HttpRequestMeta meta,
                                     String requestPath);

    MaterialDownload downloadVersionOriginal(LoginUser actor,
                                             Long courseId,
                                             Long materialId,
                                             Long versionId,
                                             String rangeHeader,
                                             HttpRequestMeta meta,
                                             String requestPath);
}
