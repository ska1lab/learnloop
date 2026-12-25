package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.student.CourseStudentImportResultVO;
import cn.learnloop.system.course.service.student.ICourseStudentImportService;
import cn.learnloop.system.course.service.student.StudentImportWorkbook;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.io.IOException;

/**
 * Web 端课程学生 Excel 批量导入接口（Issue #73 独占）。
 */
@RestController
@RequestMapping("/api/web/courses/{courseId}/members")
@RequiredArgsConstructor
public class WebCourseStudentImportController {

    private final ICourseStudentImportService studentImportService;

    @GetMapping("/import-template")
    @PreAuthorize("@ss.hasPermission('course:member:import')")
    public void downloadTemplate(@PathVariable("courseId") Long courseId,
                                 HttpServletRequest request,
                                 HttpServletResponse response) throws IOException {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        studentImportService.assertCanDownloadTemplate(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=learnloop-course-student-import-template.xlsx");
        StudentImportWorkbook.writeTemplate(response.getOutputStream());
    }

    @PostMapping("/import")
    @PreAuthorize("@ss.hasPermission('course:member:import')")
    public CommonResult<CourseStudentImportResultVO> importStudents(@PathVariable("courseId") Long courseId,
                                                                    HttpServletRequest request,
                                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        MultipartFile file = null;
        if (request instanceof MultipartHttpServletRequest parts
                && parts.getMultiFileMap().size() == 1
                && parts.getFiles("file").size() == 1) {
            file = parts.getFile("file");
        }
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(studentImportService.importStudents(
                actor,
                courseId,
                file,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
