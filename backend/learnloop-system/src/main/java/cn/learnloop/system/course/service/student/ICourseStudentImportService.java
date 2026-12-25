package cn.learnloop.system.course.service.student;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.student.CourseStudentImportResultVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.springframework.web.multipart.MultipartFile;

/**
 * 课程学生 Excel 批量导入服务接口（Issue #73）。
 */
public interface ICourseStudentImportService {

    void assertCanDownloadTemplate(LoginUser actor,
                                   Long courseId,
                                   HttpRequestMeta meta,
                                   String requestPath);

    CourseStudentImportResultVO importStudents(LoginUser actor,
                                               Long courseId,
                                               MultipartFile file,
                                               HttpRequestMeta meta,
                                               String requestPath);
}
