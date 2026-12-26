package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportResultVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.springframework.web.multipart.MultipartFile;

/**
 * 课程知识点 XLSX 导入服务（模板授权、无写入预览、锁内复核确认整批写入）。
 */
public interface IKnowledgePointImportService {

    void assertCanDownloadTemplate(LoginUser actor,
                                   Long courseId,
                                   HttpRequestMeta meta,
                                   String requestPath);

    KnowledgePointImportPreviewVO previewImport(LoginUser actor,
                                                Long courseId,
                                                MultipartFile file,
                                                HttpRequestMeta meta,
                                                String requestPath);

    KnowledgePointImportResultVO confirmImport(LoginUser actor,
                                               Long courseId,
                                               MultipartFile file,
                                               String previewVersion,
                                               HttpRequestMeta meta,
                                               String requestPath);
}
