package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.invitation.CourseInvitationIssuedVO;
import cn.learnloop.system.course.domain.invitation.CourseInvitationVO;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationJoinVO;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationPreviewVO;
import cn.learnloop.system.course.service.invitation.ICourseInvitationService;
import cn.learnloop.web.controller.mobile.MobileCourseInvitationController;
import cn.learnloop.web.controller.web.WebCourseInvitationController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseInvitationControllerTest {

    private ICourseInvitationService invitationService;
    private MockMvc webMockMvc;
    private MockMvc mobileMockMvc;

    @BeforeEach
    void setUp() {
        invitationService = mock(ICourseInvitationService.class);
        webMockMvc = MockMvcBuilders.standaloneSetup(new WebCourseInvitationController(invitationService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        mobileMockMvc = MockMvcBuilders.standaloneSetup(new MobileCourseInvitationController(invitationService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeAnnotations() throws Exception {
        Method query = WebCourseInvitationController.class.getMethod(
                "getInvitation", Long.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:invitation:query')", query.getAnnotation(PreAuthorize.class).value());

        Method open = WebCourseInvitationController.class.getMethod(
                "openInvitation", Long.class,
                cn.learnloop.system.course.domain.invitation.OpenCourseInvitationBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:invitation:open')", open.getAnnotation(PreAuthorize.class).value());

        Method reset = WebCourseInvitationController.class.getMethod(
                "resetInvitation", Long.class,
                cn.learnloop.system.course.domain.invitation.ResetCourseInvitationBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:invitation:reset')", reset.getAnnotation(PreAuthorize.class).value());

        Method close = WebCourseInvitationController.class.getMethod(
                "closeInvitation", Long.class, Integer.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:invitation:close')", close.getAnnotation(PreAuthorize.class).value());

        Method preview = MobileCourseInvitationController.class.getMethod(
                "preview",
                cn.learnloop.system.course.domain.invitation.MobileInvitationCodeBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:invitation:preview')", preview.getAnnotation(PreAuthorize.class).value());

        Method join = MobileCourseInvitationController.class.getMethod(
                "join",
                cn.learnloop.system.course.domain.invitation.MobileInvitationCodeBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:invitation:join')", join.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void setsNoStoreHeadersAndNeverExposesCodeOnQueryOrClose() throws Exception {
        CourseInvitationVO queryVo = new CourseInvitationVO();
        queryVo.setCourseId("1");
        queryVo.setState("OPEN");
        queryVo.setCodeHint("AB****89");
        queryVo.setVersion(2);
        queryVo.setCanManage(true);
        when(invitationService.getInvitation(any(), eq(1L), any(), any())).thenReturn(queryVo);

        webMockMvc.perform(get("/api/web/courses/1/invitation"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.data.codeHint").value("AB****89"))
                .andExpect(jsonPath("$.data.code").doesNotExist());

        CourseInvitationIssuedVO issuedVo = new CourseInvitationIssuedVO();
        issuedVo.setCourseId("1");
        issuedVo.setState("OPEN");
        issuedVo.setCode("AB23CD89");
        issuedVo.setCodeHint("AB****89");
        issuedVo.setVersion(1);
        issuedVo.setCanManage(true);
        when(invitationService.openInvitation(any(), eq(1L), any(), any(), any())).thenReturn(issuedVo);

        webMockMvc.perform(post("/api/web/courses/1/invitation/open")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"validForSeconds\":604800}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.code").value("AB23CD89"));

        when(invitationService.resetInvitation(any(), eq(1L), any(), any(), any())).thenReturn(issuedVo);
        webMockMvc.perform(post("/api/web/courses/1/invitation/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"validForSeconds\":86400}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.code").value("AB23CD89"));

        CourseInvitationVO closedVo = new CourseInvitationVO();
        closedVo.setCourseId("1");
        closedVo.setState("CLOSED");
        closedVo.setVersion(3);
        closedVo.setCanManage(true);
        when(invitationService.closeInvitation(any(), eq(1L), eq(2), any(), any())).thenReturn(closedVo);

        webMockMvc.perform(delete("/api/web/courses/1/invitation").param("version", "2"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.state").value("CLOSED"))
                .andExpect(jsonPath("$.data.code").doesNotExist());
    }

    @Test
    void mobileEndpointsSetNoStoreAndReturnMinimalPreview() throws Exception {
        when(invitationService.previewInvitation(any(), any(), any(), any()))
                .thenReturn(new MobileCourseInvitationPreviewVO("数据库原理", "软件1班", 2026, "FIRST", "演示教师甲"));

        mobileMockMvc.perform(post("/api/mobile/course-invitations/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"ab23cd89\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.courseName").value("数据库原理"))
                .andExpect(jsonPath("$.data.className").value("软件1班"))
                .andExpect(jsonPath("$.data.ownerName").value("演示教师甲"))
                .andExpect(jsonPath("$.data.courseId").doesNotExist());

        when(invitationService.joinByInvitation(any(), any(), any(), any()))
                .thenReturn(new MobileCourseInvitationJoinVO("1", "数据库原理", "软件1班"));

        mobileMockMvc.perform(post("/api/mobile/course-invitations/join")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"ab23cd89\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.courseId").value("1"));
    }

    @Test
    void rejectsMissingVersionOnCloseAndBlankCodeOnMobile() throws Exception {
        webMockMvc.perform(delete("/api/web/courses/1/invitation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        mobileMockMvc.perform(post("/api/mobile/course-invitations/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
