package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.team.vo.CourseHandoverResultVO;
import cn.learnloop.system.course.domain.team.vo.CourseTransferResultVO;
import cn.learnloop.system.course.domain.team.vo.HandoverTargetLookupVO;
import cn.learnloop.system.course.domain.team.vo.PendingHandoverCourseVO;
import cn.learnloop.system.course.service.team.ICourseHandoverService;
import cn.learnloop.system.course.service.team.ICourseTeacherTeamService;
import cn.learnloop.web.controller.web.WebCourseHandoverController;
import cn.learnloop.web.controller.web.WebCourseTeacherController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 教师团队与异常交接控制器契约、权限注解与 no-store 响应头单测（无外部依赖）。
 */
class WebCourseHandoverControllerTest {

    private ICourseHandoverService handoverService;
    private ICourseTeacherTeamService teacherTeamService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        handoverService = mock(ICourseHandoverService.class);
        teacherTeamService = mock(ICourseTeacherTeamService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new WebCourseHandoverController(handoverService),
                        new WebCourseTeacherController(teacherTeamService)
                )
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void controllersDeclareExplicitPreAuthorizePermissions() throws Exception {
        Method list = WebCourseHandoverController.class.getMethod(
                "pagePendingHandovers",
                cn.learnloop.system.course.domain.team.bo.HandoverPageQueryBO.class,
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('system:course-handover:list')",
                list.getAnnotation(PreAuthorize.class).value());

        Method lookup = WebCourseHandoverController.class.getMethod(
                "lookupTarget", Long.class,
                cn.learnloop.system.course.domain.team.bo.HandoverLookupBO.class,
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('system:course-handover:transfer')",
                lookup.getAnnotation(PreAuthorize.class).value());

        Method transferHandover = WebCourseHandoverController.class.getMethod(
                "executeHandover", Long.class,
                cn.learnloop.system.course.domain.team.bo.HandoverTransferBO.class,
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('system:course-handover:transfer')",
                transferHandover.getAnnotation(PreAuthorize.class).value());

        Method leave = WebCourseTeacherController.class.getMethod(
                "leaveCourse", Long.class,
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:member:leave')",
                leave.getAnnotation(PreAuthorize.class).value());

        Method transfer = WebCourseTeacherController.class.getMethod(
                "transferOwner", Long.class,
                cn.learnloop.system.course.domain.team.bo.TransferOwnerBO.class,
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        PreAuthorize transferAuth = transfer.getAnnotation(PreAuthorize.class);
        assertNotNull(transferAuth);
        assertEquals("@ss.hasPermission('course:course:transfer')", transferAuth.value());
    }

    @Test
    void handoverListReturnsNoStoreAndMinimalPayload() throws Exception {
        PendingHandoverCourseVO item = new PendingHandoverCourseVO();
        item.setCourseId("9");
        item.setCourseNo("LL-2026ARC001");
        item.setName("数据结构");
        item.setClassName("计科1班");
        item.setAcademicYear(2026);
        item.setTerm("FIRST");
        item.setStatus("ARCHIVED");
        item.setVersion(4);
        item.setOwnerUserId("40");
        item.setOwnerUsername("T00040");
        item.setOwnerRealName("张老师");
        item.setOwnerStatus("DISABLED");
        when(handoverService.pagePendingHandovers(any(), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(item), 1L));

        mockMvc.perform(get("/api/web/system/course-handovers"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].courseId").value("9"))
                .andExpect(jsonPath("$.data.list[0].status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.list[0].studentCount").doesNotExist());
    }

    @Test
    void handoverTransferValidatesReasonAndReturns403WhenDenied() throws Exception {
        mockMvc.perform(post("/api/web/system/course-handovers/9/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":\"15\",\"reason\":\"短\",\"version\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        when(handoverService.executeHandover(any(), eq(9L), any(), any(), any()))
                .thenThrow(new ServiceException(GlobalErrorCodeConstants.FORBIDDEN, "目标账号超出当前管理范围"));

        mockMvc.perform(post("/api/web/system/course-handovers/9/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":\"15\",\"reason\":\"原负责人已离职交接\",\"version\":4}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void handoverLookupAndTransferReturnSuccessContract() throws Exception {
        HandoverTargetLookupVO lookupVO = new HandoverTargetLookupVO();
        lookupVO.setUserId("15");
        lookupVO.setUsername("00T15");
        lookupVO.setRealName("李老师");
        lookupVO.setAlreadyCollaborator(true);
        when(handoverService.lookupHandoverTarget(any(), eq(9L), any(), any(), any())).thenReturn(lookupVO);

        mockMvc.perform(post("/api/web/system/course-handovers/9/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"00T15\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.username").value("00T15"))
                .andExpect(jsonPath("$.data.alreadyCollaborator").value(true));

        CourseHandoverResultVO resultVO = new CourseHandoverResultVO(
                "9", "LL-2026ARC001", "ARCHIVED", "40", "15", "00T15", "李老师", 5, "op-1", "2026-12-25T12:00:00Z");
        when(handoverService.executeHandover(any(), eq(9L), any(), any(), any())).thenReturn(resultVO);

        mockMvc.perform(post("/api/web/system/course-handovers/9/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":\"15\",\"reason\":\"原负责人已离职交接\",\"version\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.newOwnerUserId").value("15"));
    }

    @Test
    void teacherLeaveAndTransferReturnNoStoreAndExpectedEnvelope() throws Exception {
        CourseTransferResultVO transferVO = new CourseTransferResultVO(
                "1", "LL-2026ABC234", "ONGOING", "30", "10", "T00010", "王老师", 3, "op-2", "2026-12-25T12:00:00Z");
        when(teacherTeamService.transferOwner(any(), eq(1L), any(), any(), any())).thenReturn(transferVO);

        mockMvc.perform(post("/api/web/courses/1/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":\"10\",\"version\":2}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.newOwnerUserId").value("10"));

        mockMvc.perform(post("/api/web/courses/1/leave"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
    }
}
