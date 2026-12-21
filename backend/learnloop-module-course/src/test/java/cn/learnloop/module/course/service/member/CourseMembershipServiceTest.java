package cn.learnloop.module.course.service.member;

import cn.learnloop.module.course.dal.dataobject.CourseMemberDO;
import cn.learnloop.module.course.dal.mapper.CourseMemberMapper;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseMembershipServiceTest {

    @Mock
    private CourseMemberMapper memberMapper;
    @Mock
    private AuditLogService auditLogService;

    private CourseMembershipService service;

    @BeforeEach
    void setUp() {
        service = new CourseMembershipService(memberMapper, auditLogService);
    }

    private CourseMemberDO member(Long courseId, Long userId, String role) {
        CourseMemberDO m = new CourseMemberDO();
        m.setCourseId(courseId);
        m.setUserId(userId);
        m.setMemberRole(role);
        return m;
    }

    @Test
    void nonMemberIsDeniedAndAudited() {
        when(memberMapper.selectByCourseAndUser(1L, 99L)).thenReturn(null);

        assertThrows(AccessDeniedException.class, () -> service.requireMember(1L, 99L, "/api/course/1/tasks"));
        verify(auditLogService).record(eq(99L), anyString(), eq("COURSE_ACCESS_DENIED"),
                eq("/api/course/1/tasks"), eq(1L), eq("DENIED"), anyString(), anyString(), anyString());
    }

    @Test
    void studentIsDeniedTeacherOnlyOperationAndVisibility() {
        when(memberMapper.selectByCourseAndUser(1L, 20L)).thenReturn(member(1L, 20L, "student"));

        assertThrows(AccessDeniedException.class, () -> service.requireTeacher(1L, 20L, "/api/course/1/tasks"));
        verify(auditLogService).record(eq(20L), anyString(), eq("COURSE_TEACHER_DENIED"),
                anyString(), eq(1L), eq("DENIED"), anyString(), anyString(), anyString());

        assertTrue(service.canAccessVisibility(1L, 20L, "course"));
        assertFalse(service.canAccessVisibility(1L, 20L, "teacher_only"));
    }

    @Test
    void studentCannotAccessAnotherStudentsPrivateRecord() {
        when(memberMapper.selectByCourseAndUser(1L, 21L)).thenReturn(member(1L, 21L, "student"));

        assertThrows(AccessDeniedException.class, () -> service.requireOwner(1L, 20L, 21L, "/api/course/1/notes/5"));
        verify(auditLogService).record(eq(21L), anyString(), eq("COURSE_OWNER_DENIED"),
                anyString(), eq(1L), eq("DENIED"), anyString(), anyString(), anyString());
    }

    @Test
    void teacherCanAccessOnlyOwnCourse() {
        when(memberMapper.selectByCourseAndUser(1L, 10L)).thenReturn(member(1L, 10L, "teacher"));
        when(memberMapper.selectByCourseAndUser(2L, 10L)).thenReturn(null);

        assertDoesNotThrow(() -> service.requireTeacher(1L, 10L, "/api/course/1/tasks"));
        assertThrows(AccessDeniedException.class, () -> service.requireTeacher(2L, 10L, "/api/course/2/tasks"));
    }
}
