package cn.learnloop.web;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.team.vo.TeacherLookupVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberEventItemVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberItemVO;
import cn.learnloop.system.course.service.team.ICourseTeacherTeamService;
import cn.learnloop.web.controller.web.WebCourseMemberController;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 课程成员共用入口控制器单测（#72 教师团队与成员变更记录接线校验）。
 */
class WebCourseMemberControllerTest {

    private ICourseTeacherTeamService teacherTeamService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        teacherTeamService = mock(ICourseTeacherTeamService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseMemberController(teacherTeamService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeOnAllFiveEndpoints() throws Exception {
        Method page = WebCourseMemberController.class.getMethod(
                "pageMembers", Long.class, WebCourseMemberController.CourseMemberPageRequest.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:member:list')", page.getAnnotation(PreAuthorize.class).value());

        Method events = WebCourseMemberController.class.getMethod(
                "pageMemberEvents", Long.class,
                cn.learnloop.system.course.domain.team.bo.TeacherMemberEventPageQueryBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:member:history')", events.getAnnotation(PreAuthorize.class).value());

        Method lookup = WebCourseMemberController.class.getMethod(
                "lookupMember", Long.class, WebCourseMemberController.CourseMemberLookupRequest.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:member:lookup')", lookup.getAnnotation(PreAuthorize.class).value());

        Method add = WebCourseMemberController.class.getMethod(
                "addMember", Long.class, WebCourseMemberController.CourseMemberAddRequest.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:member:add')", add.getAnnotation(PreAuthorize.class).value());

        Method remove = WebCourseMemberController.class.getMethod(
                "removeMember", Long.class, Long.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:member:remove')", remove.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void teacherMembersSerializesIsOwnerFieldAndNoStoreHeader() throws Exception {
        TeacherMemberItemVO item = new TeacherMemberItemVO();
        item.setUserId("10");
        item.setUsername("00T10");
        item.setRealName("张老师");
        item.setUserStatus("ENABLED");
        item.setMemberRole("TEACHER");
        item.setMemberStatus("ACTIVE");
        item.setOwner(true);
        item.setJoinedAt("2026-12-25T12:00:00Z");
        item.setJoinSource("COURSE_CREATE");
        when(teacherTeamService.pageTeacherMembers(any(), eq(1L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(item), 1L));

        mockMvc.perform(get("/api/web/courses/1/members").param("memberRole", "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list[0].isOwner").value(true))
                .andExpect(jsonPath("$.data.list[0].owner").doesNotExist())
                .andExpect(jsonPath("$.data.list[0].username").value("00T10"));
    }

    @Test
    void lookupAddRemoveAndEventsDispatchTeacherBranchAndRejectUnknownFields() throws Exception {
        TeacherLookupVO lookupVO = new TeacherLookupVO();
        lookupVO.setUserId("15");
        lookupVO.setUsername("00T15");
        lookupVO.setRealName("李老师");
        lookupVO.setMemberRole("TEACHER");
        when(teacherTeamService.lookupTeacher(any(), eq(1L), any(), any(), any())).thenReturn(lookupVO);

        mockMvc.perform(post("/api/web/courses/1/members/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"00T15\",\"memberRole\":\"TEACHER\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.userId").value("15"));

        // Unknown field rejected
        mockMvc.perform(post("/api/web/courses/1/members/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"00T15\",\"memberRole\":\"TEACHER\",\"extra\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        TeacherMemberItemVO added = new TeacherMemberItemVO();
        added.setUserId("15");
        added.setUsername("00T15");
        added.setMemberRole("TEACHER");
        added.setMemberStatus("ACTIVE");
        when(teacherTeamService.addCollaborator(any(), eq(1L), any(), any(), any())).thenReturn(added);

        mockMvc.perform(post("/api/web/courses/1/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"15\",\"username\":\"00T15\",\"memberRole\":\"TEACHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("15"));

        mockMvc.perform(delete("/api/web/courses/1/members/15"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
        verify(teacherTeamService).removeCollaborator(any(), eq(1L), eq(15L), any(), any());

        TeacherMemberEventItemVO evt = new TeacherMemberEventItemVO();
        evt.setId("101");
        evt.setCourseId("1");
        evt.setEventType("TEACHER_ADDED");
        when(teacherTeamService.pageMemberEvents(any(), eq(1L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(evt), 1L));

        mockMvc.perform(get("/api/web/courses/1/member-events"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.list[0].eventType").value("TEACHER_ADDED"));
    }
}
