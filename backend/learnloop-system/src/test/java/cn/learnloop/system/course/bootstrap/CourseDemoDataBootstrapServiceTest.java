package cn.learnloop.system.course.bootstrap;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.service.bootstrap.CourseDemoDataBootstrapService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseDemoDataBootstrapServiceTest {

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseMemberMapper courseMemberMapper;
    @Mock
    private CourseMemberEventMapper courseMemberEventMapper;

    @Test
    void seedsFourCoursesIdempotentlyWithoutGrantingT10003AccessToC1() {
        Map<String, SysUser> users = new HashMap<>();
        long uid = 1L;
        for (String name : new String[]{
                "T10001", "T10002", "T10003", "T10004",
                "2023001001", "2023001002", "2023001003", "0020231001", "2023001004"
        }) {
            SysUser u = new SysUser();
            u.setId(uid++);
            u.setUsername(name);
            u.setCreator(name.equals("2023001002") ? "registrar" : "demo-seed");
            u.setUserType(name.startsWith("T") ? "teacher" : "student");
            users.put(name.toLowerCase(), u);
        }
        when(sysUserMapper.selectByNormalizedUsername(any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return users.get(key.toLowerCase());
        });

        Map<String, Course> coursesByNo = new HashMap<>();
        Map<String, CourseMember> members = new HashMap<>();
        AtomicLong courseSeq = new AtomicLong(100);

        // Stub insertCourse
        doAnswer(inv -> {
            Course c = inv.getArgument(0);
            c.setId(courseSeq.getAndIncrement());
            coursesByNo.put(c.getCourseNo(), c);
            return 1;
        }).when(courseMapper).insertCourse(any(Course.class));

        when(courseMemberMapper.selectMember(any(), any())).thenAnswer(inv -> {
            Long cid = inv.getArgument(0);
            Long userId = inv.getArgument(1);
            return members.get(cid + ":" + userId);
        });
        doAnswer(inv -> {
            CourseMember m = inv.getArgument(0);
            members.put(m.getCourseId() + ":" + m.getUserId(), m);
            return 1;
        }).when(courseMemberMapper).insertMember(any(CourseMember.class));
        when(courseMemberEventMapper.insertEvent(any())).thenReturn(1);

        CourseDemoDataBootstrapService service = new CourseDemoDataBootstrapService(
                sysUserMapper,
                courseMapper,
                courseMemberMapper,
                courseMemberEventMapper,
                Clock.fixed(Instant.parse("2026-09-10T08:00:00Z"), ZoneOffset.UTC)
        ) {
            @Override
            protected Course findExistingCourseByNo(String courseNo) {
                return coursesByNo.get(courseNo);
            }
        };

        int first = service.seedDemoCourses();
        int second = service.seedDemoCourses();

        assertEquals(4, first);
        assertEquals(0, second);
        assertEquals(4, coursesByNo.size());

        Course c1 = coursesByNo.get("LL-DEMO-C1");
        Course c2 = coursesByNo.get("LL-DEMO-C2");
        Course c4 = coursesByNo.get("LL-DEMO-C4");

        assertEquals("ONGOING", c1.getStatus());
        assertEquals("数据库原理", c1.getName());
        assertEquals("ONGOING", c2.getStatus());
        assertEquals("数据库原理", c2.getName());
        assertEquals("ARCHIVED", c4.getStatus());

        Long t10003Id = users.get("t10003").getId();
        Long t10004Id = users.get("t10004").getId();
        Long nonMemberId = users.get("2023001004").getId();
        Long realStudentId = users.get("2023001002").getId();
        assertFalse(members.values().stream().anyMatch(m -> realStudentId.equals(m.getUserId())),
                "Matching a demo username must never enroll a real student");
        assertFalse(members.containsKey(c1.getId() + ":" + t10003Id), "T10003 must NOT be member of C1");
        assertTrue(members.containsKey(c1.getId() + ":" + t10004Id), "T10004 must collaborate on C1");
        assertFalse(members.containsKey(c1.getId() + ":" + nonMemberId), "2023001004 must remain non-member");
    }

    @Test
    void doesNotOverwriteRealCourseWithSameCourseNo() {
        Map<String, SysUser> users = new HashMap<>();
        long uid = 1L;
        for (String name : new String[]{
                "T10001", "T10002", "T10003", "T10004",
                "2023001001", "2023001002", "2023001003", "0020231001"
        }) {
            SysUser u = new SysUser();
            u.setId(uid++);
            u.setUsername(name);
            u.setCreator("demo-seed");
            u.setUserType(name.startsWith("T") ? "teacher" : "student");
            users.put(name.toLowerCase(), u);
        }
        when(sysUserMapper.selectByNormalizedUsername(any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return users.get(key.toLowerCase());
        });

        Course realCourse = new Course();
        realCourse.setId(500L);
        realCourse.setCourseNo("LL-DEMO-C1");
        realCourse.setName("真实课程不得覆盖");
        realCourse.setStatus("ONGOING");
        realCourse.setCreator("registrar");
        Map<String, Course> coursesByNo = new HashMap<>();
        coursesByNo.put("LL-DEMO-C1", realCourse);
        Map<String, CourseMember> members = new HashMap<>();
        AtomicLong courseSeq = new AtomicLong(100);
        doAnswer(inv -> {
            Course c = inv.getArgument(0);
            c.setId(courseSeq.getAndIncrement());
            coursesByNo.put(c.getCourseNo(), c);
            return 1;
        }).when(courseMapper).insertCourse(any(Course.class));
        when(courseMemberMapper.selectMember(any(), any())).thenAnswer(inv -> {
            Long cid = inv.getArgument(0);
            Long userId = inv.getArgument(1);
            return members.get(cid + ":" + userId);
        });
        doAnswer(inv -> {
            CourseMember m = inv.getArgument(0);
            members.put(m.getCourseId() + ":" + m.getUserId(), m);
            return 1;
        }).when(courseMemberMapper).insertMember(any(CourseMember.class));
        when(courseMemberEventMapper.insertEvent(any())).thenReturn(1);

        CourseDemoDataBootstrapService service = new CourseDemoDataBootstrapService(
                sysUserMapper,
                courseMapper,
                courseMemberMapper,
                courseMemberEventMapper,
                Clock.fixed(Instant.parse("2026-09-10T08:00:00Z"), ZoneOffset.UTC)
        ) {
            @Override
            protected Course findExistingCourseByNo(String courseNo) {
                return coursesByNo.get(courseNo);
            }
        };

        int created = service.seedDemoCourses();

        assertEquals(3, created);
        assertEquals("真实课程不得覆盖", coursesByNo.get("LL-DEMO-C1").getName());
        assertEquals("registrar", coursesByNo.get("LL-DEMO-C1").getCreator());
        assertTrue(members.values().stream().noneMatch(m -> Long.valueOf(500L).equals(m.getCourseId())),
                "Real course must not receive demo members or events");
    }
}
