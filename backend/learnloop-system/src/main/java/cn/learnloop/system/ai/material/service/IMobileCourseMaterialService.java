package cn.learnloop.system.ai.material.service;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.material.domain.bo.MobileMaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.vo.MobileMaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MobileMaterialListItemVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * Mobile H5 学生端课程资料只读查阅服务（M3-E03）：仅未删除、全课可见、当前版本且可向学生开放。
 */
public interface IMobileCourseMaterialService {

    PageResult<MobileMaterialListItemVO> pageMaterials(LoginUser actor,
                                                       Long courseId,
                                                       MobileMaterialPageQueryBO query,
                                                       HttpRequestMeta meta,
                                                       String requestPath);

    MobileMaterialDetailVO getMaterialDetail(LoginUser actor,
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
