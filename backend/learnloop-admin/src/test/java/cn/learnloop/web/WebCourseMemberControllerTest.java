package cn.learnloop.web;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.student.CourseMemberEventItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupVO;
import cn.learnloop.system.course.domain.team.vo.TeacherLookupVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberItemVO;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.service.student.ICourseStudentMemberService;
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
 * 课程成员统一入口控制器单测（#72 教师团队 + #73 学生成员与变更记录全分支分发校验）。
 */
class WebCourseMemberControllerTest {

    private ICourseTeacherTeamService teacherTeamService;
    private ICourseStudentMemberService studentMemberService;
    private CourseMemberMapper courseMemberMapper;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        teacherTeamService = mock(ICourseTeacherTeamService.class);
        studentMemberService = mock(ICourseStudentMemberService.class);
        courseMemberMapper = mock(CourseMemberMapper.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new WebCourseMemberController(teacherTeamService, studentMemberService, courseMemberMapper))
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
                cn.learnloop.system.course.domain.student.CourseMemberEventPageQueryBO.class,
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
    void dispatchesTeacherAndStudentBranchesAndSerializesIsOwner() throws Exception {
        TeacherMemberItemVO teacherItem = new TeacherMemberItemVO();
        teacherItem.setUserId("10");
        teacherItem.setUsername("00T10");
        teacherItem.setMemberRole("TEACHER");
        teacherItem.setMemberStatus("ACTIVE");
        teacherItem.setOwner(true);
        when(teacherTeamService.pageTeacherMembers(any(), eq(1L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(teacherItem), 1L));

        mockMvc.perform(get("/api/web/courses/1/members").param("memberRole", "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.list[0].isOwner").value(true))
                .andExpect(jsonPath("$.data.list[0].owner").doesNotExist());

        CourseMemberItemVO studentItem = new CourseMemberItemVO();
        studentItem.setUserId("20");
        studentItem.setUsername("001001");
        studentItem.setMemberRole("STUDENT");
        studentItem.setMemberStatus("ACTIVE");
        studentItem.setOwner(false);
        when(studentMemberService.pageStudentMembers(any(), eq(1L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(studentItem), 1L));

        mockMvc.perform(get("/api/web/courses/1/members").param("memberRole", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.list[0].username").value("001001"))
                .andExpect(jsonPath("$.data.list[0].isOwner").value(false));

        TeacherLookupVO tLookup = new TeacherLookupVO();
        tLookup.setUserId("15");
        tLookup.setUsername("00T15");
        tLookup.setMemberRole("TEACHER");
        when(teacherTeamService.lookupTeacher(any(), eq(1L), any(), any(), any())).thenReturn(tLookup);
        mockMvc.perform(post("/api/web/courses/1/members/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"00T15\",\"memberRole\":\"TEACHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("15"));

        CourseMemberLookupVO sLookup = new CourseMemberLookupVO();
        sLookup.setUserId("20");
        sLookup.setUsername("001001");
        sLookup.setMemberRole("STUDENT");
        when(studentMemberService.lookupStudent(any(), eq(1L), any(), any(), any())).thenReturn(sLookup);
        mockMvc.perform(post("/api/web/courses/1/members/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"001001\",\"memberRole\":\"STUDENT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("001001"));

        // Unknown field rejected
        mockMvc.perform(post("/api/web/courses/1/members/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"001001\",\"memberRole\":\"STUDENT\",\"extra\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        // Add teacher vs student
        when(teacherTeamService.addCollaborator(any(), eq(1L), any(), any(), any())).thenReturn(teacherItem);
        mockMvc.perform(post("/api/web/courses/1/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"10\",\"username\":\"00T10\",\"memberRole\":\"TEACHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("10"));

        when(studentMemberService.addOrRestoreStudent(any(), eq(1L), any(), any(), any())).thenReturn(studentItem);
        mockMvc.perform(post("/api/web/courses/1/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"20\",\"username\":\"001001\",\"memberRole\":\"STUDENT\",\"confirmRestore\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("20"));

        // Delete routes by target member role
        CourseMember teacherRow = new CourseMember();
        teacherRow.setMemberRole("TEACHER");
        when(courseMemberMapper.selectMember(1L, 15L)).thenReturn(teacherRow);
        mockMvc.perform(delete("/api/web/courses/1/members/15"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        verify(teacherTeamService).removeCollaborator(any(), eq(1L), eq(15L), any(), any());

        CourseMember studentRow = new CourseMember();
        studentRow.setMemberRole("STUDENT");
        when(courseMemberMapper.selectMember(1L, 20L)).thenReturn(studentRow);
        mockMvc.perform(delete("/api/web/courses/1/members/20"))
                .andExpect(status().isOk());
        verify(studentMemberService).removeStudent(any(), eq(1L), eq(20L), any(), any());

        // Member events
        CourseMemberEventItemVO evt = new CourseMemberEventItemVO();
        evt.setId("1");
        evt.setEventType("STUDENT_ADDED");
        when(studentMemberService.pageCourseMemberEvents(any(), eq(1L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(evt), 1L));
        mockMvc.perform(get("/api/web/courses/1/member-events"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.list[0].eventType").value("STUDENT_ADDED"));
    }
}
